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

    /** Accepts "28.6139, 77.2090" (comma, semicolon or space separated). Null if it is not a valid pair. */
    fun parse(text: String): LatLon? {
        val m = PAIR.find(text) ?: return null
        val lat = m.groupValues[1].toDouble()
        val lon = m.groupValues[2].toDouble()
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
