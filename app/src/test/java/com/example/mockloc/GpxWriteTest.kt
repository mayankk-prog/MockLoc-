package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxWriteTest {

    @Test fun writtenFileReadsBackTheSamePoints() {
        val pts = listOf(LatLon(28.6139, 77.209), LatLon(28.6150123, 77.2100456), LatLon(-33.8688, 151.2093))
        val back = Gpx.parse(Gpx.write("Test", pts))
        assertEquals(pts.size, back.size)
        for (i in pts.indices) {
            assertEquals(pts[i].lat, back[i].lat, 1e-6)
            assertEquals(pts[i].lon, back[i].lon, 1e-6)
        }
    }

    @Test fun namesAreEscapedAndFileNamesAreSafe() {
        val xml = Gpx.write("Home <> \"Office\" & back", listOf(LatLon(1.0, 2.0)))
        assertTrue(xml.contains("Home &lt;&gt; &quot;Office&quot; &amp; back"))
        assertEquals("Home - Office.gpx", Gpx.fileName("Home - Office"))
        assertEquals("Home Office.gpx", Gpx.fileName("Home → Office"))
        assertEquals("route.gpx", Gpx.fileName("///"))
    }
}
