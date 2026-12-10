package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceFilesTest {

    @Test fun gpxWaypointsWithNames() {
        val gpx = """<gpx><wpt lat="28.6129" lon="77.2295"><name>India Gate</name></wpt>
            <wpt lat='19.0760' lon='72.8777'/>
            <wpt lat="200" lon="1"><name>Bad</name></wpt></gpx>"""
        val p = PlaceFiles.parse(gpx)
        assertEquals(2, p.size)
        assertEquals(Place("India Gate", 28.6129, 77.2295), p[0])
        assertEquals("Pin", p[1].name)
    }

    @Test fun kmlPlacemarksSkipPaths() {
        val kml = """<kml><Document>
            <Placemark><name><![CDATA[Home & Garden]]></name><Point><coordinates>77.2090,28.6139,0</coordinates></Point></Placemark>
            <Placemark><name>Route</name><LineString><coordinates>77.1,28.1 77.2,28.2</coordinates></LineString></Placemark>
            <Placemark><name>Office &amp; Co</name><Point><coordinates> 72.8777 , 19.0760 </coordinates></Point></Placemark>
            </Document></kml>"""
        val p = PlaceFiles.parse(kml)
        assertEquals(2, p.size)
        assertEquals(Place("Home & Garden", 28.6139, 77.209), p[0])
        assertEquals(Place("Office & Co", 19.076, 72.8777), p[1])
    }

    @Test fun exportedGpxReadsBack() {
        val places = listOf(Place("A <b> & c", 28.6139, 77.209), Place("Gym", -33.8688, 151.2093))
        val back = PlaceFiles.parse(PlaceFiles.writeGpx(places))
        assertEquals(2, back.size)
        assertEquals("A <b> & c", back[0].name)
        assertEquals(-33.8688, back[1].lat, 1e-6)
        assertEquals(151.2093, back[1].lon, 1e-6)
    }
}
