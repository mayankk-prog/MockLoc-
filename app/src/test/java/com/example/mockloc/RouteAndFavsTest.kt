package com.example.mockloc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class RouteAndFavsTest {

    @Before
    fun fixLocale() {
        java.util.Locale.setDefault(java.util.Locale.US)
    }

    // A straight north-south line, one point every ~111 m
    private val line = List(11) { LatLon(28.0 + it * 0.001, 77.0) }

    // ----- RouteMath.stopIndices -----
    @Test fun stopsMapToNearestPointInOrder() {
        val stops = listOf(LatLon(28.0031, 77.0), LatLon(28.0079, 77.0001))
        assertArrayEquals(intArrayOf(3, 8), RouteMath.stopIndices(line, stops))
    }

    @Test fun laterStopNeverMapsBeforeEarlierOne() {
        // second stop lies "behind" the first: it must still come at or after it
        val stops = listOf(LatLon(28.006, 77.0), LatLon(28.002, 77.0))
        val idx = RouteMath.stopIndices(line, stops)
        assertEquals(6, idx[0])
        assertEquals(true, idx[1] >= idx[0])
    }

    @Test fun routeThatComesBackWaitsOnFirstPass() {
        // out to the north and back again; the stop at the far end is passed once,
        // a stop on the way is passed twice and should be matched on the way out
        val outAndBack = line + line.reversed().drop(1)
        val idx = RouteMath.stopIndices(outAndBack, listOf(LatLon(28.004, 77.0)))
        assertEquals(4, idx[0])
    }

    @Test fun noStopsOrNoRoute() {
        assertEquals(0, RouteMath.stopIndices(line, emptyList()).size)
        assertArrayEquals(intArrayOf(0), RouteMath.stopIndices(emptyList(), listOf(LatLon(1.0, 1.0))))
    }

    // ----- RouteMath.arriveSpeed -----
    @Test fun arriveSpeedLeavesTimeForWaits() {
        // 6 km in 30 min with 2 stops of 5 min: 20 min of moving = 5 m/s
        assertEquals(5f, RouteMath.arriveSpeed(6000.0, 30, 2, 300), 1e-4f)
        // no waits: 6 km in 30 min = 3.33 m/s
        assertEquals(3.333f, RouteMath.arriveSpeed(6000.0, 30, 0, 300), 1e-3f)
        // waits longer than the trip: still at least a minute of moving
        assertEquals(100f / 60f, RouteMath.arriveSpeed(100.0, 5, 10, 600), 1e-4f)
    }

    // ----- Fmt.waitLabel -----
    @Test fun waitLabels() {
        assertEquals("Off", Fmt.waitLabel(0))
        assertEquals("30 s", Fmt.waitLabel(30))
        assertEquals("2 min", Fmt.waitLabel(120))
        assertEquals("1 min 30 s", Fmt.waitLabel(90))
    }

    // ----- Favs.merge -----
    @Test fun mergeAddsOnlyNewValidPlaces() {
        val home = Place("Home", 28.6139, 77.2090)
        val office = Place("Office", 28.5355, 77.3910)
        val merged = Favs.merge(
            listOf(home),
            listOf(
                Place("Home", 28.6139, 77.2090),  // duplicate
                office,
                Place("Bad", 200.0, 0.0),         // invalid latitude
                Place("  ", 10.0, 10.0)           // blank name
            )
        )
        assertEquals(listOf(home, office), merged)
    }

    @Test fun sameSpotDifferentNameIsKept() {
        val a = Place("Gym", 28.0, 77.0)
        val b = Place("Gym (new)", 28.0, 77.0)
        assertEquals(2, Favs.merge(listOf(a), listOf(b)).size)
    }

    // ----- Wander.points -----
    @Test fun wanderPointsStayInsideTheRadiusAndGoRound() {
        val c = LatLon(28.6139, 77.2090)
        val pts = Wander.points(c, 500.0, 8, java.util.Random(42))
        assertEquals(8, pts.size)
        for (p in pts) {
            val d = GeoMath.distance(c, p)
            assertEquals(true, d in 149.0..501.0)
        }
        // compass bearings from the centre keep increasing: the walk circles round, it doesn't zig-zag
        val angles = pts.map { Math.atan2(it.lon - c.lon, it.lat - c.lat) }
        var turns = 0
        for (k in 1 until angles.size) {
            var d = angles[k] - angles[k - 1]
            while (d < 0) d += 2 * Math.PI
            if (d < Math.PI) turns++
        }
        assertEquals(7, turns)
    }

    @Test fun wanderIsRandomButRepeatableWithASeed() {
        val c = LatLon(19.076, 72.8777)
        assertEquals(Wander.points(c, 300.0, 6, java.util.Random(1)), Wander.points(c, 300.0, 6, java.util.Random(1)))
        assertEquals(false, Wander.points(c, 300.0, 6, java.util.Random(1)) == Wander.points(c, 300.0, 6, java.util.Random(2)))
    }

    // ----- Fmt.compass -----
    @Test fun compassDirections() {
        assertEquals("N", Fmt.compass(0f))
        assertEquals("N", Fmt.compass(359f))
        assertEquals("N", Fmt.compass(22f))
        assertEquals("NE", Fmt.compass(23f))
        assertEquals("E", Fmt.compass(90f))
        assertEquals("SW", Fmt.compass(225f))
        assertEquals("W", Fmt.compass(-90f))
        assertEquals("NW", Fmt.compass(675f))
    }
}
