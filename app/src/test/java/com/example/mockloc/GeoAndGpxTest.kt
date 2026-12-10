package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import kotlin.math.PI

class GeoAndGpxTest {

    // ----- GeoMath -----
    @Test fun northOneDegreeIsAbout111km() {
        val p = GeoMath.destination(0.0, 0.0, 0.0, 111_195.0)
        assertEquals(1.0, p.lat, 0.01)
        assertEquals(0.0, p.lon, 1e-6)
    }

    @Test fun eastFollowsTheEquator() {
        val p = GeoMath.destination(0.0, 10.0, PI / 2, 111_195.0)
        assertEquals(0.0, p.lat, 1e-6)
        assertEquals(11.0, p.lon, 0.01)
    }

    @Test fun longitudeWrapsAtTheDateLine() {
        val p = GeoMath.destination(0.0, 179.95, PI / 2, 20_000.0)
        assertTrue("lon ${p.lon}", p.lon < -179.0 && p.lon >= -180.0)
    }

    @Test fun distanceMatchesDestination() {
        val a = LatLon(28.6139, 77.2090)
        val b = GeoMath.destination(a.lat, a.lon, 1.0, 2_500.0)
        assertEquals(2_500.0, GeoMath.distance(a, b), 1.0)
        assertEquals(0.0, GeoMath.distance(a, a), 1e-9)
    }

    // ----- thin -----
    @Test fun thinKeepsShortListsAsTheyAre() {
        val l = (1..10).toList()
        assertEquals(l, thin(l, 10))
        assertEquals(l, thin(l, 50))
    }

    @Test fun thinKeepsFirstLastAndRoughSize() {
        val l = (1..10_000).toList()
        val t = thin(l, 3000)
        assertEquals(1, t.first())
        assertEquals(10_000, t.last())
        assertTrue("size ${t.size}", t.size in 2..3001)
        assertEquals(t.sorted(), t) // still in order
    }

    // ----- Gpx -----
    private val sample = """
        <?xml version="1.0"?>
        <gpx version="1.1" creator="test">
          <wpt lat="1.0" lon="1.0"><name>ignored when a track exists</name></wpt>
          <trk><trkseg>
            <trkpt lat="28.6139" lon="77.2090"><ele>200</ele></trkpt>
            <trkpt lon='77.2100' lat='28.6150'/>
            <trkpt lat="95.0" lon="10.0"/>
            <trkpt lat="28.6200" lon="77.2200"><time>2024-01-01T00:00:00Z</time></trkpt>
          </trkseg></trk>
        </gpx>
    """.trimIndent()

    @Test fun parsesTrackPointsInOrderAndSkipsBadOnes() {
        val pts = Gpx.parse(sample)
        assertEquals(
            listOf(LatLon(28.6139, 77.2090), LatLon(28.6150, 77.2100), LatLon(28.6200, 77.2200)),
            pts
        )
    }

    @Test fun parsesRoutePoints() {
        val pts = Gpx.parse("""<gpx><rte><rtept lat="10" lon="20"/><rtept lat="11" lon="21"/></rte></gpx>""")
        assertEquals(listOf(LatLon(10.0, 20.0), LatLon(11.0, 21.0)), pts)
    }

    @Test fun fallsBackToWaypoints() {
        val pts = Gpx.parse("""<gpx><wpt lat="5" lon="6"></wpt><wpt lat="7" lon="8"></wpt></gpx>""")
        assertEquals(2, pts.size)
    }

    @Test fun nonGpxGivesNothing() {
        assertTrue(Gpx.parse("hello world").isEmpty())
    }

    @Test fun readCappedStopsHugeInput() {
        assertEquals("abc", Gpx.readCapped(StringReader("abc"), 10))
        assertNull(Gpx.readCapped(StringReader("x".repeat(100)), 10))
    }

    // ----- Recents -----
    @Test fun recentsPutNewestFirstAndDedupe() {
        var l = emptyList<Place>()
        l = Recents.add(l, Place("A", 1.0, 1.0))
        l = Recents.add(l, Place("B", 2.0, 2.0))
        l = Recents.add(l, Place("A again", 1.00001, 1.00001)) // same spot as A
        assertEquals(listOf("A again", "B"), l.map { it.name })
    }

    @Test fun recentsAreCapped() {
        var l = emptyList<Place>()
        for (i in 1..20) l = Recents.add(l, Place("P$i", i.toDouble(), 0.0))
        assertEquals(Recents.MAX, l.size)
        assertEquals("P20", l.first().name)
    }
}
