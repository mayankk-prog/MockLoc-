package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KmlTest {

    @Test fun readsTheLongestPathInLonLatOrder() {
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Placemark><name>Start</name><Point><coordinates>77.2090,28.6139,0</coordinates></Point></Placemark>
              <Placemark><name>Walk</name><LineString><tessellate>1</tessellate>
                <coordinates>
                  77.2090,28.6139,0 77.2100,28.6150,0
                  77.2110,28.6160,0
                </coordinates></LineString></Placemark>
            </Document></kml>
        """.trimIndent()
        assertTrue(Kml.looksLikeKml(kml))
        val pts = Kml.parse(kml)
        assertEquals(3, pts.size)
        assertEquals(28.6139, pts[0].lat, 1e-9)   // latitude is the SECOND number in KML
        assertEquals(77.2090, pts[0].lon, 1e-9)
        assertEquals(28.6160, pts[2].lat, 1e-9)
    }

    @Test fun onlyPinsAreUsedInOrder() {
        val kml = "<kml><Placemark><Point><coordinates>72.8777,19.0760</coordinates></Point></Placemark>" +
            "<Placemark><Point><coordinates>73.8567,18.5204</coordinates></Point></Placemark></kml>"
        val pts = Kml.parse(kml)
        assertEquals(2, pts.size)
        assertEquals(19.0760, pts[0].lat, 1e-9)
        assertEquals(18.5204, pts[1].lat, 1e-9)
    }

    @Test fun ignoresJunkAndNonKml() {
        assertEquals(0, Kml.parse("<kml><coordinates>abc def</coordinates></kml>").size)
        assertEquals(false, Kml.looksLikeKml("<gpx><trkpt lat=\"1\" lon=\"2\"/></gpx>"))
    }
}
