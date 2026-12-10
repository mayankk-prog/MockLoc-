package com.example.mockloc

import java.io.Reader
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure Kotlin helpers (no Android classes) so they can be unit-tested on the JVM.
 * They used to live inside MainActivity.
 */

/** Text shown in the UI for speeds, distances and durations. */
object Fmt {
    fun kmh(k: Float): String = when {
        k < 1f -> "%.2f km/h".format(k)
        k < 10f -> "%.1f km/h".format(k)
        else -> "%.0f km/h".format(k)
    }

    /** m:ss, or h:mm:ss once it passes an hour. */
    fun eta(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun duration(min: Int): String = when {
        min < 1 -> "<1 min"
        min < 120 -> "$min min"
        else -> "%d h %d min".format(min / 60, min % 60)
    }

    fun dist(m: Double): String =
        if (m >= 1000) "%.1f km".format(m / 1000.0) else "%.0f m".format(m)

    /** 28°36'50.0"N 77°12'32.4"E, the way Google Maps shows coordinates. */
    fun dms(lat: Double, lon: Double): String = dmsPart(lat, 'N', 'S') + " " + dmsPart(lon, 'E', 'W')

    private fun dmsPart(v: Double, pos: Char, neg: Char): String {
        var tenths = Math.round(Math.abs(v) * 36000.0) // whole value in tenths of a second
        val d = tenths / 36000
        tenths %= 36000
        val m = tenths / 600
        tenths %= 600
        return String.format(
            java.util.Locale.US, "%d°%02d'%04.1f\"%c", d, m, tenths / 10.0, if (v < 0) neg else pos
        )
    }

    /** Compass direction for a bearing in degrees (0 = north): N, NE, E, SE, S, SW, W, NW. */
    fun compass(deg: Float): String {
        val d = ((deg % 360f) + 360f) % 360f
        return arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[((d + 22.5f) / 45f).toInt() % 8]
    }

    /** "Off", "30 s", "1 min", "1 min 30 s"... for the wait-at-stops setting. */
    fun waitLabel(sec: Int): String = when {
        sec <= 0 -> "Off"
        sec < 60 -> "$sec s"
        sec % 60 == 0 -> "${sec / 60} min"
        else -> "${sec / 60} min ${sec % 60} s"
    }
}

object RouteMath {
    /** Extra slack (metres) so a stop is matched on the first pass of the route, not a later, slightly closer one. */
    private const val SLACK_M = 30.0

    /**
     * For each stop (in travel order) the index of the route point where it is reached.
     * Each search starts where the previous stop was found, and takes the earliest point that is
     * within [SLACK_M] of the closest one, so a route that comes back past a stop still waits the first time.
     */
    fun stopIndices(route: List<LatLon>, stops: List<LatLon>): IntArray {
        val out = IntArray(stops.size)
        if (route.isEmpty()) return out
        var from = 0
        for ((k, s) in stops.withIndex()) {
            var best = Double.MAX_VALUE
            for (i in from until route.size) best = minOf(best, GeoMath.distance(route[i], s))
            var idx = from
            for (i in from until route.size) {
                if (GeoMath.distance(route[i], s) <= best + SLACK_M) {
                    idx = i
                    break
                }
            }
            out[k] = idx
            from = idx
        }
        return out
    }

    /**
     * Speed (m/s) to finish [meters] in [arriveMin] minutes when [waits] stops of [waitSec] seconds
     * are part of the trip. Always leaves at least a minute of moving time.
     */
    fun arriveSpeed(meters: Double, arriveMin: Int, waits: Int, waitSec: Int): Float {
        val moveSec = (arriveMin * 60.0 - waits * waitSec).coerceAtLeast(60.0)
        return (meters / moveSec).toFloat().coerceIn(0.005f, 45f)
    }
}

/** Favorites backup: merging an imported list into the saved one. */
object Favs {
    /** [existing] plus every valid place from [incoming] that isn't already saved (same name and spot). */
    fun merge(existing: List<Place>, incoming: List<Place>): List<Place> {
        val out = existing.toMutableList()
        for (p in incoming) {
            if (p.lat !in -90.0..90.0 || p.lon !in -180.0..180.0 || p.name.isBlank()) continue
            val dup = out.any {
                it.name == p.name && abs(it.lat - p.lat) < 1e-6 && abs(it.lon - p.lon) < 1e-6
            }
            if (!dup) out.add(p)
        }
        return out
    }
}

/** The speed slider is logarithmic: lots of precision at walking pace, still reaches 120 km/h. */
object SpeedScale {
    const val MIN_KMH = 0.1f
    const val MAX_KMH = 120f
    private const val STEPS = 100.0

    fun kmhFromProgress(p: Int): Float =
        (MIN_KMH * (MAX_KMH / MIN_KMH).toDouble().pow(p.coerceIn(0, 100) / STEPS)).toFloat()

    fun progressFromKmh(k: Float): Int =
        (STEPS * ln((k / MIN_KMH).toDouble()) / ln((MAX_KMH / MIN_KMH).toDouble()))
            .roundToInt().coerceIn(0, 100)
}

data class LatLon(val lat: Double, val lon: Double)

object Coords {
    private val PAIR = Regex("^\\s*([-+]?\\d+(?:\\.\\d+)?)\\s*[,; ]\\s*([-+]?\\d+(?:\\.\\d+)?)\\s*$")

    // one coordinate: degrees with optional minutes / seconds; the N S E W letter goes either
    // before all numbers (N 28° 36') or after them (28°36'N), never both
    private const val NUMS =
        "(\\d{1,3}(?:\\.\\d+)?)\\s*(°|º|d|deg)?\\s*" +
            "(?:(\\d{1,2}(?:\\.\\d+)?)\\s*')?\\s*(?:(\\d{1,2}(?:\\.\\d+)?)\\s*\")?"
    private const val SEP = "\\s*[,;/]?\\s*"
    private val DMS_PRE = Regex("^\\s*([NSEW])\\s*$NUMS$SEP([NSEW])\\s*$NUMS\\s*$", RegexOption.IGNORE_CASE)
    private val DMS_POST = Regex("^\\s*$NUMS\\s*([NSEW])?$SEP$NUMS\\s*([NSEW])?\\s*$", RegexOption.IGNORE_CASE)

    /**
     * Accepts "28.6139, 77.2090" (comma, semicolon or space separated) and degree formats such as
     * 28°36'50.0"N 77°12'32.4"E, 28.6139° N, 77.2090° E, or N 28° 36.833' E 77° 12.533'.
     * Null if it is not a valid pair.
     */
    fun parse(text: String): LatLon? {
        PAIR.find(text)?.let { m ->
            val lat = m.groupValues[1].toDouble()
            val lon = m.groupValues[2].toDouble()
            return if (lat !in -90.0..90.0 || lon !in -180.0..180.0) null else LatLon(lat, lon)
        }
        return parseDms(text)
    }

    private fun parseDms(text: String): LatLon? {
        val t = text.replace('′', '\'').replace('’', '\'').replace('″', '"').replace("''", "\"")
            .replace('”', '"')
        // each part: hemisphere letter, degrees, degree sign, minutes, seconds
        class Part(val h: Char?, val deg: String, val sign: String, val min: String, val sec: String)
        val parts: List<Part> = DMS_PRE.find(t)?.groupValues?.let { g ->
            listOf(Part(g[1].uppercase()[0], g[2], g[3], g[4], g[5]), Part(g[6].uppercase()[0], g[7], g[8], g[9], g[10]))
        } ?: DMS_POST.find(t)?.groupValues?.let { g ->
            listOf(
                Part(g[5].uppercase().firstOrNull(), g[1], g[2], g[3], g[4]),
                Part(g[10].uppercase().firstOrNull(), g[6], g[7], g[8], g[9])
            )
        } ?: return null

        // only accept this path when it really is a degree format (not two plain numbers)
        if (parts.none { it.h != null || it.sign.isNotEmpty() || it.min.isNotEmpty() }) return null
        val values = parts.map { p ->
            val deg = p.deg.toDoubleOrNull() ?: return null
            val min = p.min.toDoubleOrNull() ?: 0.0
            val sec = p.sec.toDoubleOrNull() ?: 0.0
            if (min >= 60 || sec >= 60) return null
            deg + min / 60 + sec / 3600
        }
        var latV = values[0]
        var lonV = values[1]
        var latH = parts[0].h
        var lonH = parts[1].h
        if ((latH == 'E' || latH == 'W') && (lonH == 'N' || lonH == 'S' || lonH == null)) { // longitude first
            latV = values[1]; lonV = values[0]
            latH = parts[1].h; lonH = parts[0].h
        }
        if (latH == 'E' || latH == 'W' || lonH == 'N' || lonH == 'S') return null
        val lat = if (latH == 'S') -latV else latV
        val lon = if (lonH == 'W') -lonV else lonV
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return LatLon(lat, lon)
    }
}

object GeoMath {
    private const val EARTH_RADIUS_M = 6371000.0

    /** Where you end up after travelling [meters] from ([lat], [lon]) on a compass [bearingRad] (0 = north). */
    fun destination(lat: Double, lon: Double, bearingRad: Double, meters: Double): LatLon {
        val d = meters / EARTH_RADIUS_M
        val la1 = Math.toRadians(lat)
        val lo1 = Math.toRadians(lon)
        val la2 = asin(sin(la1) * cos(d) + cos(la1) * sin(d) * cos(bearingRad))
        val lo2 = lo1 + atan2(
            sin(bearingRad) * sin(d) * cos(la1),
            cos(d) - sin(la1) * sin(la2)
        )
        // keep longitude inside -180..180 when crossing the date line
        return LatLon(Math.toDegrees(la2), ((Math.toDegrees(lo2) + 540.0) % 360.0) - 180.0)
    }

    /** Compass direction (degrees, 0 = north, clockwise) to set off in from [a] towards [b]. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val dLo = Math.toRadians(b.lon - a.lon)
        val y = sin(dLo) * cos(la2)
        val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dLo)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Great-circle distance in metres. */
    fun distance(a: LatLon, b: LatLon): Double {
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val dLa = la2 - la1
        val dLo = Math.toRadians(b.lon - a.lon)
        val h = sin(dLa / 2).pow(2) + cos(la1) * cos(la2) * sin(dLo / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h))
    }
}

/** Keeps at most about [max] items (evenly spread), always including the first and the last. */
fun <T> thin(list: List<T>, max: Int): List<T> {
    if (max < 2 || list.size <= max) return list
    val stride = (list.size + max - 1) / max
    val out = ArrayList<T>(max + 1)
    var i = 0
    while (i < list.size) {
        out.add(list[i])
        i += stride
    }
    if ((list.size - 1) % stride != 0) out.add(list.last())
    return out
}

/** Reads a GPX file (recorded track or planned route) into a list of points. */
object Gpx {
    const val MAX_CHARS = 8_000_000

    private val TRACK_POINT = Regex("<(?:trkpt|rtept)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val WAYPOINT = Regex("<wpt\\b[^>]*>", RegexOption.IGNORE_CASE)
    private const val NUM = "([-+]?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)"
    private val LAT = Regex("\\blat\\s*=\\s*[\"']\\s*$NUM\\s*[\"']", RegexOption.IGNORE_CASE)
    private val LON = Regex("\\blon\\s*=\\s*[\"']\\s*$NUM\\s*[\"']", RegexOption.IGNORE_CASE)

    /** Track/route points in order. If the file only has waypoints (<wpt>), those are used instead. */
    fun parse(xml: String): List<LatLon> {
        val pts = extract(xml, TRACK_POINT)
        return if (pts.isNotEmpty()) pts else extract(xml, WAYPOINT)
    }

    private fun extract(xml: String, tag: Regex): List<LatLon> {
        val out = ArrayList<LatLon>()
        for (m in tag.findAll(xml)) {
            val t = m.value
            val lat = LAT.find(t)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = LON.find(t)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            if (lat in -90.0..90.0 && lon in -180.0..180.0) out.add(LatLon(lat, lon))
        }
        return out
    }

    /** A GPX track file for [points] (opens in Google Earth, Strava, OsmAnd, and back in Mock Loc). */
    fun write(name: String, points: List<LatLon>): String {
        val n = xmlEscape(name)
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Mock Loc\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("  <metadata><name>").append(n).append("</name></metadata>\n")
        sb.append("  <trk><name>").append(n).append("</name><trkseg>\n")
        for (p in points) {
            sb.append(String.format(java.util.Locale.US, "    <trkpt lat=\"%.7f\" lon=\"%.7f\"/>\n", p.lat, p.lon))
        }
        sb.append("  </trkseg></trk>\n</gpx>\n")
        return sb.toString()
    }

    private fun xmlEscape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** A safe file name from a route name ("Home → Office" -> "Home - Office"). */
    fun fileName(name: String): String {
        val clean = name.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' || it == '.') it else ' ' }
            .joinToString("").replace(Regex("\\s+"), " ").trim().take(60)
        return (clean.ifEmpty { "route" }) + ".gpx"
    }

    /** The whole text of [r], or null if it is longer than [max] characters (protects against huge files). */
    fun readCapped(r: Reader, max: Int = MAX_CHARS): String? {
        val sb = StringBuilder()
        val buf = CharArray(8192)
        while (true) {
            val n = r.read(buf)
            if (n < 0) break
            sb.append(buf, 0, n)
            if (sb.length > max) return null
        }
        return sb.toString()
    }
}

/** The last few places you jumped to, newest first. */
object Recents {
    const val MAX = 8

    fun add(list: List<Place>, p: Place, max: Int = MAX): List<Place> {
        // the same spot (within about 10 m) is moved to the top instead of being listed twice
        val rest = list.filter { abs(it.lat - p.lat) > 1e-4 || abs(it.lon - p.lon) > 1e-4 }
        return (listOf(p) + rest).take(max)
    }
}

/**
 * Finds a place in text or a link shared from another app (Google Maps, OpenStreetMap, WhatsApp
 * location links, geo: links, or plain "lat, lon"). Short links like maps.app.goo.gl have to be
 * expanded first (see [isShortLink]).
 */
object Links {
    private const val N = "([-+]?\\d{1,3}(?:\\.\\d+)?)"
    private val GEO = Regex("^geo:\\s*$N\\s*,\\s*$N", RegexOption.IGNORE_CASE)
    // Google's exact place position (more precise than the map centre after '@')
    private val BANG = Regex("!3d$N!4d$N")
    private val MLAT = Regex("[?&;]mlat=$N.*?[&;]mlon=$N", RegexOption.IGNORE_CASE)
    private val PARAM = Regex(
        "[?&](?:q|ll|query|destination|center|daddr|sll|saddr|location)=" +
            "(?:loc:)?\\s*$N\\s*(?:,|%2C)\\s*(?:\\+|%20)?$N",
        RegexOption.IGNORE_CASE
    )
    private val AT = Regex("@$N,$N")
    private val MAP_HASH = Regex("#map=\\d+(?:\\.\\d+)?/$N/$N")
    private val PAIR = Regex("$N\\s*,\\s*$N")
    private val URL = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val Q_TEXT = Regex("[?&]q=([^&#]+)", RegexOption.IGNORE_CASE)

    private fun ok(lat: Double?, lon: Double?): LatLon? {
        if (lat == null || lon == null) return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        if (lat == 0.0 && lon == 0.0) return null // geo:0,0?q=... means "no position, search the q text"
        return LatLon(lat, lon)
    }

    private fun first(r: Regex, s: String): LatLon? =
        r.find(s)?.let { ok(it.groupValues[1].toDoubleOrNull(), it.groupValues[2].toDoubleOrNull()) }

    /** The coordinates in [text], or null if there are none. */
    fun find(text: String): LatLon? {
        val s = text.trim()
        if (s.isEmpty()) return null
        Coords.parse(s)?.let { return it }
        first(GEO, s)?.let { return it }
        for (r in listOf(BANG, MLAT, PARAM, AT, MAP_HASH)) first(r, s)?.let { return it }
        // last resort: a decimal pair anywhere in the message ("I'm here: 28.6139, 77.2090")
        for (m in PAIR.findAll(s)) {
            val a = m.groupValues[1]
            val b = m.groupValues[2]
            if (a.contains('.') && b.contains('.')) ok(a.toDoubleOrNull(), b.toDoubleOrNull())?.let { return it }
        }
        return null
    }

    /** The first web link in [text], if any. */
    fun firstUrl(text: String): String? = URL.find(text)?.value?.trimEnd('.', ',', ')', '"', '\'')

    /** Links that only redirect to the real map link and need to be expanded online. */
    fun isShortLink(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("maps.app.goo.gl") || u.contains("goo.gl/maps") || u.contains("g.co/kgs")
    }

    /**
     * A place name to search for when the link has no coordinates
     * (e.g. geo:0,0?q=India+Gate or maps.google.com/?q=India+Gate).
     */
    fun searchText(text: String): String? {
        val m = Q_TEXT.find(text) ?: return null
        val q = try {
            java.net.URLDecoder.decode(m.groupValues[1], "UTF-8")
        } catch (e: Exception) {
            return null
        }.trim()
        return q.takeIf { it.isNotEmpty() && find(it) == null }
    }
}

/** Random places around a centre, for "Wander around pin". */
object Wander {
    /**
     * [n] points between 30 % and 100 % of [radiusM] from [center], going round it in order
     * (so the route loops around instead of zig-zagging back and forth across the centre).
     */
    fun points(center: LatLon, radiusM: Double, n: Int, random: java.util.Random = java.util.Random()): List<LatLon> {
        val start = random.nextDouble() * 2 * Math.PI
        return List(n) { i ->
            val angle = start + i * 2 * Math.PI / n + (random.nextDouble() - 0.5) * (Math.PI / n)
            val dist = radiusM * (0.3 + 0.7 * random.nextDouble())
            GeoMath.destination(center.lat, center.lon, angle, dist)
        }
    }
}

/** Reads a KML file (Google My Maps / Google Earth export) into a list of points. */
object Kml {
    private val COORDS = Regex("<coordinates>([\\s\\S]*?)</coordinates>", RegexOption.IGNORE_CASE)

    fun looksLikeKml(text: String): Boolean = text.contains("<kml", ignoreCase = true)

    /**
     * The longest path in the file (a LineString drawn in My Maps). If the file only has
     * single places (pins), those are used in order instead.
     */
    fun parse(xml: String): List<LatLon> {
        val blocks = COORDS.findAll(xml).map { m ->
            m.groupValues[1].trim().split(Regex("\\s+")).mapNotNull { tuple ->
                // KML order is lon,lat[,altitude]
                val parts = tuple.split(',')
                if (parts.size < 2) return@mapNotNull null
                val lon = parts[0].toDoubleOrNull() ?: return@mapNotNull null
                val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
                if (lat in -90.0..90.0 && lon in -180.0..180.0) LatLon(lat, lon) else null
            }
        }.filter { it.isNotEmpty() }.toList()
        if (blocks.isEmpty()) return emptyList()
        val longest = blocks.maxByOrNull { it.size }!!
        return if (longest.size >= 2) longest else blocks.map { it[0] }
    }
}

/** Named places from GPX (<wpt>) and KML (<Placemark>) files, for importing favorites. */
object PlaceFiles {
    // short form <wpt .../> first, so it can't swallow the waypoint after it
    private val WPT = Regex("<wpt\\b([^>]*)/>|<wpt\\b([^>]*)>([\\s\\S]*?)</wpt>", RegexOption.IGNORE_CASE)
    private val PLACEMARK = Regex("<Placemark\\b[^>]*>([\\s\\S]*?)</Placemark>", RegexOption.IGNORE_CASE)
    private val NAME = Regex("<name>\\s*(?:<!\\[CDATA\\[)?([\\s\\S]*?)(?:]]>)?\\s*</name>", RegexOption.IGNORE_CASE)
    private val POINT = Regex("<Point\\b[^>]*>[\\s\\S]*?<coordinates>\\s*([^<]+?)\\s*</coordinates>", RegexOption.IGNORE_CASE)
    private val LAT = Regex("\\blat\\s*=\\s*[\"']\\s*([-+]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
    private val LON = Regex("\\blon\\s*=\\s*[\"']\\s*([-+]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&").trim()

    private fun ok(lat: Double?, lon: Double?) =
        lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0

    /** Places in a GPX or KML file; empty if there are none. Unnamed places get "Pin". */
    fun parse(text: String): List<Place> {
        val out = ArrayList<Place>()
        for (m in WPT.findAll(text)) {
            val attrs = m.groupValues[1].ifEmpty { m.groupValues[2] }
            val lat = LAT.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull()
            val lon = LON.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull()
            if (!ok(lat, lon)) continue
            val name = NAME.find(m.groupValues[3])?.groupValues?.get(1)?.let { unescape(it) }
            out.add(Place(name?.ifEmpty { null }?.take(80) ?: "Pin", lat!!, lon!!))
        }
        for (m in PLACEMARK.findAll(text)) {
            val body = m.groupValues[1]
            val c = POINT.find(body)?.groupValues?.get(1)?.split(',') ?: continue // paths are not places
            val lon = c.getOrNull(0)?.trim()?.toDoubleOrNull()
            val lat = c.getOrNull(1)?.trim()?.toDoubleOrNull()
            if (!ok(lat, lon)) continue
            val name = NAME.find(body)?.groupValues?.get(1)?.let { unescape(it) }
            out.add(Place(name?.ifEmpty { null }?.take(80) ?: "Pin", lat!!, lon!!))
        }
        return out
    }

    /** Favorites as a GPX file of named waypoints (OsmAnd, Google My Maps, Garmin...). */
    fun writeGpx(places: List<Place>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Mock Loc\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (p in places) {
            val n = p.name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            sb.append(String.format(java.util.Locale.US, "  <wpt lat=\"%.7f\" lon=\"%.7f\"><name>", p.lat, p.lon))
                .append(n).append("</name></wpt>\n")
        }
        sb.append("</gpx>\n")
        return sb.toString()
    }
}


/**
 * Moves a position along a route one tick at a time: gentle acceleration and braking, standing still
 * at stops, turning round for Loop, and arriving. This is the movement of MockLocationService, kept
 * free of Android classes so whole trips can be simulated in unit tests.
 */
class RouteWalker {
    enum class Event { NONE, WAIT_STARTED, WAIT_ENDED, TURNED, ARRIVED }

    var lat = 0.0
    var lon = 0.0
    var speed = 0f        // m/s right now
    var bearing = 0f      // degrees from north
    var idx = 0           // next route point to reach
        private set
    var reversed = false  // walking the route backwards (Loop)
        private set
    var waitUntilMs = 0L  // clock time when the current stop wait ends; 0 = not waiting
        private set

    private var wpLat = DoubleArray(0)
    private var wpLon = DoubleArray(0)
    private var suffix = DoubleArray(0) // suffix[i] = metres from point i to the end
    private var waits = IntArray(0)
    private var waitSec = 0

    val size: Int get() = wpLat.size

    fun setRoute(lats: DoubleArray, lons: DoubleArray, waitIdx: IntArray, waitSeconds: Int) {
        load(lats, lons, waitIdx)
        waitSec = waitSeconds.coerceAtLeast(0)
        waitUntilMs = 0L
        reversed = false
    }

    private fun load(lats: DoubleArray, lons: DoubleArray, waitIdx: IntArray) {
        wpLat = lats
        wpLon = lons
        idx = 0
        val n = lats.size
        waits = waitIdx.filter { it in 0 until n }.toIntArray()
        suffix = DoubleArray(n)
        for (i in n - 2 downTo 0) {
            suffix[i] = suffix[i + 1] + GeoMath.distance(LatLon(lats[i], lons[i]), LatLon(lats[i + 1], lons[i + 1]))
        }
    }

    /** Walk the same route back the other way (Loop, or a return trip), stops included. */
    fun turnAround() {
        if (wpLat.size < 2) return
        val last = wpLat.size - 1
        load(wpLat.reversedArray(), wpLon.reversedArray(), IntArray(waits.size) { last - waits[it] })
        reversed = !reversed
    }

    /** Metres still to go along the route. */
    fun remaining(): Double =
        if (idx >= wpLat.size) 0.0
        else GeoMath.distance(LatLon(lat, lon), LatLon(wpLat[idx], wpLon[idx])) + suffix[idx]

    /** Whole seconds left of the current stop wait (0 when not waiting). */
    fun waitLeftSec(nowMs: Long): Int =
        if (waitUntilMs <= 0L) 0 else (((waitUntilMs - nowMs).coerceAtLeast(0L) + 999) / 1000).toInt()

    /** While paused the wait clock stops too, so a pause doesn't use up time at a stop. */
    fun pauseFor(ms: Long) {
        speed = 0f
        if (waitUntilMs > 0L) waitUntilMs += ms
    }

    /** Moves on by [dt] seconds at up to [target] m/s. [nowMs] is the clock used for stop waits. */
    fun step(dt: Float, nowMs: Long, target: Float, loop: Boolean): Event {
        var event = Event.NONE
        if (waitUntilMs > 0L) {
            if (nowMs < waitUntilMs) {
                speed = 0f
                return Event.NONE
            }
            waitUntilMs = 0L
            event = Event.WAIT_ENDED
        }

        var goal = target
        if (remaining() <= speed * speed / 3.0) goal = minOf(goal, 1.0f) // brake for the end
        val delta = (goal - speed).coerceIn(-1.5f * dt, 1.2f * dt)
        // never slower than a crawl, but never faster than asked (1 km/h must stay 1 km/h)
        speed = (speed + delta).coerceAtLeast(minOf(0.8f, target))

        var budget = speed.toDouble() * dt
        while (budget > 0.0 && idx < wpLat.size) {
            val here = LatLon(lat, lon)
            val next = LatLon(wpLat[idx], wpLon[idx])
            val d = GeoMath.distance(here, next)
            if (d > 0.5) bearing = GeoMath.bearing(here, next).toFloat()
            if (d <= budget) {
                lat = next.lat
                lon = next.lon
                budget -= d
                idx++
                if (waitSec > 0 && idx < wpLat.size && (idx - 1) in waits) {
                    waitUntilMs = nowMs + waitSec * 1000L // reached a stop: stand still for a while
                    speed = 0f
                    return Event.WAIT_STARTED
                }
            } else {
                val p = GeoMath.destination(lat, lon, Math.toRadians(bearing.toDouble()), budget)
                lat = p.lat
                lon = p.lon
                budget = 0.0
            }
        }

        if (idx >= wpLat.size && loop && wpLat.size > 1) {
            turnAround()
            return Event.TURNED
        }
        if (idx >= wpLat.size) {
            speed = 0f
            return Event.ARRIVED
        }
        return event
    }
}

/** Joystick steering maths (used by MockLocationService), kept free of Android so it can be tested. */
object Joystick {
    /** Stick pushes smaller than this (fraction of the full radius) count as "let go". */
    const val DEAD_ZONE = 0.12f

    /** Result of one tick: new speed (m/s), new compass bearing, and metres to move this tick. */
    data class Move(val speed: Float, val bearing: Float, val meters: Double)

    /**
     * [x], [y] are the stick position in -1..1 (right = +x, up on screen = -y = north).
     * Pushing further means faster, up to [maxMs]; speed changes gently (up 1.5 m/s², down 2 m/s²).
     */
    fun step(speed: Float, bearing: Float, x: Float, y: Float, maxMs: Float, dt: Float): Move {
        val m = minOf(1f, kotlin.math.hypot(x.toDouble(), y.toDouble()).toFloat())
        val active = m >= DEAD_ZONE
        val target = if (active) maxMs * m else 0f
        var s = (speed + (target - speed).coerceIn(-2.0f * dt, 1.5f * dt)).coerceAtLeast(0f)
        if (s < 0.05f) s = 0f
        var b = bearing
        if (active) {
            b = Math.toDegrees(atan2(x.toDouble(), -y.toDouble())).toFloat()
            if (b < 0f) b += 360f
        }
        return Move(s, b, s.toDouble() * dt)
    }
}
