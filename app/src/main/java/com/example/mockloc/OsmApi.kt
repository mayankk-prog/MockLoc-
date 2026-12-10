package com.example.mockloc

import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class Place(val name: String, val lat: Double, val lon: Double)

/**
 * The two OpenStreetMap web services the app uses (place search and routing).
 * Both calls block, so run them off the main thread. They return null on any failure.
 */
object OsmApi {
    private const val MAX_ROUTE_POINTS = 3000

    /** Which routing profile to ask for, based on the speed the trip will use. */
    fun profileFor(kmh: Float): String = when {
        kmh < 8f -> "routed-foot"
        kmh < 25f -> "routed-bike"
        else -> "routed-car"
    }

    private fun httpGet(url: String, userAgent: String, connectMs: Int, readMs: Int): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", userAgent)
            conn.connectTimeout = connectMs
            conn.readTimeout = readMs
            // Without this check an error page (429 rate limit, 5xx) would be parsed as if it were JSON.
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Up to 5 matches for [query] (Nominatim). Empty list = nothing found, null = request failed.
     * [viewbox] ("west,north,east,south") makes places near the visible map come first; places
     * elsewhere are still found.
     */
    fun search(query: String, userAgent: String, viewbox: String? = null): List<Place>? {
        return try {
            val lang = Locale.getDefault().language.ifEmpty { "en" }
            val box = if (viewbox != null) "&viewbox=" + URLEncoder.encode(viewbox, "UTF-8") else ""
            val body = httpGet(
                "https://nominatim.openstreetmap.org/search?format=json&limit=5" +
                    "&accept-language=" + URLEncoder.encode("$lang,en", "UTF-8") + box +
                    "&q=" + URLEncoder.encode(query, "UTF-8"),
                userAgent, 10_000, 10_000
            )
            val arr = JSONArray(body)
            List(arr.length()) { i ->
                val o: JSONObject = arr.getJSONObject(i)
                Place(
                    o.optString("display_name", "Result").take(90),
                    o.getString("lat").toDouble(),
                    o.getString("lon").toDouble()
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Follows a short link (maps.app.goo.gl/...) to the full map link it points to, without
     * downloading the page. Returns the final link, or null if it could not be expanded.
     */
    fun expandShortLink(url: String, userAgent: String): String? {
        var current = url
        repeat(5) {
            if (!current.startsWith("https://", ignoreCase = true)) return null
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                // a normal GET (some link services refuse HEAD); the page itself is never read
                conn.setRequestProperty("User-Agent", userAgent)
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                val code = conn.responseCode
                val next = conn.getHeaderField("Location")
                if (code !in 300..399 || next.isNullOrBlank()) {
                    return if (current == url) null else current
                }
                current = URL(URL(current), next).toString() // handles relative redirects
                if (Links.find(current) != null) return current
            } catch (e: Exception) {
                return if (current == url) null else current
            } finally {
                conn.disconnect()
            }
        }
        return current
    }

    /** Road/footpath route through all [points] (OSM routing servers). Null on failure. */
    fun route(points: List<GeoPoint>, kmh: Float, userAgent: String): List<GeoPoint>? {
        return try {
            val coords = points.joinToString(";") {
                String.format(Locale.US, "%.6f,%.6f", it.longitude, it.latitude)
            }
            val body = httpGet(
                "https://routing.openstreetmap.de/${profileFor(kmh)}/route/v1/driving/$coords" +
                    "?overview=full&geometries=geojson",
                userAgent, 12_000, 15_000
            )
            val o = JSONObject(body)
            if (o.optString("code") != "Ok") return null
            val line = o.getJSONArray("routes").getJSONObject(0)
                .getJSONObject("geometry").getJSONArray("coordinates")

            // Keep the intent small: thin out very long routes
            val n = line.length()
            val stride = if (n > MAX_ROUTE_POINTS) n / MAX_ROUTE_POINTS + 1 else 1
            val out = ArrayList<GeoPoint>()
            var i = 0
            while (i < n) {
                val c = line.getJSONArray(i)
                out.add(GeoPoint(c.getDouble(1), c.getDouble(0)))
                i += stride
            }
            out.add(points.last()) // finish exactly on the pin
            out
        } catch (e: Exception) {
            null
        }
    }
}
