package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

class HelpersTest {

    @Before
    fun fixLocale() {
        // Fmt uses the default locale on purpose (it is UI text); pin it so the tests are stable.
        java.util.Locale.setDefault(java.util.Locale.US)
    }

    // ----- Fmt -----
    @Test fun speedUsesMorePrecisionWhenSlow() {
        assertEquals("0.50 km/h", Fmt.kmh(0.5f))
        assertEquals("5.0 km/h", Fmt.kmh(5f))
        assertEquals("40 km/h", Fmt.kmh(40f))
    }

    @Test fun etaSwitchesToHours() {
        assertEquals("0:09", Fmt.eta(9))
        assertEquals("12:05", Fmt.eta(725))
        assertEquals("1:01:01", Fmt.eta(3661))
    }

    @Test fun durationWording() {
        assertEquals("<1 min", Fmt.duration(0))
        assertEquals("45 min", Fmt.duration(45))
        assertEquals("2 h 5 min", Fmt.duration(125))
    }

    @Test fun distanceSwitchesToKm() {
        assertEquals("950 m", Fmt.dist(950.0))
        assertEquals("1.5 km", Fmt.dist(1500.0))
    }

    // ----- SpeedScale -----
    @Test fun sliderEndsMatchTheLimits() {
        assertEquals(SpeedScale.MIN_KMH, SpeedScale.kmhFromProgress(0), 1e-4f)
        assertEquals(SpeedScale.MAX_KMH, SpeedScale.kmhFromProgress(100), 1e-2f)
    }

    @Test fun sliderIsMonotonic() {
        var prev = 0f
        for (p in 0..100) {
            val k = SpeedScale.kmhFromProgress(p)
            assertTrue("progress $p", k > prev)
            prev = k
        }
    }

    @Test fun sliderRoundTripStaysClose() {
        for (kmh in listOf(0.1f, 1f, 5f, 10f, 18f, 40f, 120f)) {
            val back = SpeedScale.kmhFromProgress(SpeedScale.progressFromKmh(kmh))
            // one slider step is about 7 % of the speed on this scale
            assertTrue("$kmh -> $back", abs(back - kmh) / kmh < 0.07f)
        }
    }

    @Test fun outOfRangeSpeedsAreClamped() {
        assertEquals(0, SpeedScale.progressFromKmh(0.001f))
        assertEquals(100, SpeedScale.progressFromKmh(500f))
    }

    // ----- Coords -----
    @Test fun parsesCommaSpaceAndSemicolon() {
        assertEquals(LatLon(28.6139, 77.2090), Coords.parse("28.6139, 77.2090"))
        assertEquals(LatLon(28.6139, 77.2090), Coords.parse("28.6139,77.2090"))
        assertEquals(LatLon(28.6139, 77.2090), Coords.parse(" 28.6139 77.2090 "))
        assertEquals(LatLon(-33.86, 151.21), Coords.parse("-33.86; 151.21"))
    }

    @Test fun rejectsBadInput() {
        assertNull(Coords.parse("Connaught Place"))
        assertNull(Coords.parse("91.0, 10.0"))   // latitude out of range
        assertNull(Coords.parse("10.0, 181.0"))  // longitude out of range
        assertNull(Coords.parse("28.6139"))
        assertNotNull(Coords.parse("90, 180"))
    }

    // ----- OsmApi -----
    @Test fun routingProfileFollowsSpeed() {
        assertEquals("routed-foot", OsmApi.profileFor(5f))
        assertEquals("routed-bike", OsmApi.profileFor(18f))
        assertEquals("routed-car", OsmApi.profileFor(40f))
    }
}
