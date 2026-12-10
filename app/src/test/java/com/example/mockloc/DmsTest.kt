package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DmsTest {

    private fun near(lat: Double, lon: Double, got: LatLon?) {
        requireNotNull(got) { "not parsed" }
        assertEquals(lat, got.lat, 1e-5)
        assertEquals(lon, got.lon, 1e-5)
    }

    @Test fun googleMapsDegreesMinutesSeconds() {
        // what Google Maps shows when you tap a dropped pin
        near(28.6138889, 77.2090000, Coords.parse("28°36'50.0\"N 77°12'32.4\"E"))
        near(28.6138889, 77.2090000, Coords.parse("28°36′50″N, 77°12′32.4″E"))
    }

    @Test fun southAndWest() {
        near(-33.8688, 151.2093, Coords.parse("33°52'7.68\"S 151°12'33.48\"E"))
        near(40.7128, -74.0060, Coords.parse("40°42'46.08\"N 74°0'21.6\"W"))
    }

    @Test fun decimalDegreesWithLetters() {
        near(28.6139, 77.209, Coords.parse("28.6139° N, 77.2090° E"))
        near(28.6139, 77.209, Coords.parse("28.6139N 77.2090E"))
        near(28.6139, 77.209, Coords.parse("N 28.6139 E 77.2090"))
    }

    @Test fun degreesAndDecimalMinutes() {
        near(28.613883, 77.20888, Coords.parse("N 28° 36.833' E 77° 12.533'"))
    }

    @Test fun longitudeWrittenFirstIsSwapped() {
        near(28.6139, 77.209, Coords.parse("77.2090E 28.6139N"))
    }

    @Test fun plainPairsStillWorkAndBadInputIsRejected() {
        near(28.6139, 77.209, Coords.parse("28.6139, 77.2090"))
        near(-33.8688, 151.2093, Coords.parse("-33.8688, 151.2093"))
        assertNull(Coords.parse("28°75'0\"N 77°0'0\"E"))      // 75 minutes is impossible
        assertNull(Coords.parse("28.6N 77.2N"))                // two latitudes
        assertNull(Coords.parse("India Gate"))
        assertNull(Coords.parse("95°0'0\"N 10°0'0\"E"))        // latitude over 90
    }

    @Test fun formatsLikeGoogleMapsAndReadsBack() {
        assertEquals("28°36'50.0\"N 77°12'32.4\"E", Fmt.dms(28.6138889, 77.209))
        assertEquals("33°52'07.7\"S 151°12'33.5\"E", Fmt.dms(-33.8688, 151.2093))
        assertEquals("0°00'00.0\"N 0°00'00.0\"E", Fmt.dms(0.0, 0.0))
        // 59.97 seconds rounds to 60.0, which must roll over to the next minute
        assertEquals("10°01'00.0\"N 20°00'00.0\"W", Fmt.dms(10.0 + 59.97 / 3600, -20.0))
        // a tenth of a second is about 3 m, so a round trip is accurate to that
        for ((la, lo) in listOf(28.6139 to 77.209, -33.8688 to 151.2093, 40.7128 to -74.006)) {
            val back = Coords.parse(Fmt.dms(la, lo))!!
            assertEquals(la, back.lat, 3e-5)
            assertEquals(lo, back.lon, 3e-5)
        }
    }
}
