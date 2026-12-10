package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {

    private fun near(expectLat: Double, expectLon: Double, got: LatLon?) {
        requireNotNull(got) { "no coordinates found" }
        assertEquals(expectLat, got.lat, 1e-6)
        assertEquals(expectLon, got.lon, 1e-6)
    }

    @Test fun geoUri() {
        near(28.6139, 77.209, Links.find("geo:28.6139,77.2090"))
        near(28.6139, 77.209, Links.find("geo:28.6139,77.2090?z=15"))
        near(19.076, 72.8777, Links.find("geo:0,0?q=19.0760,72.8777(Mumbai)"))
    }

    @Test fun geoWithOnlyAPlaceName() {
        assertNull(Links.find("geo:0,0?q=India+Gate,+New+Delhi"))
        assertEquals("India Gate, New Delhi", Links.searchText("geo:0,0?q=India+Gate,+New+Delhi"))
    }

    @Test fun googleMapsLinks() {
        near(28.6129, 77.2295, Links.find("https://maps.google.com/?q=28.6129,77.2295"))
        near(28.6129, 77.2295, Links.find("https://www.google.com/maps/search/?api=1&query=28.6129%2C77.2295"))
        near(28.6129, 77.2295, Links.find("https://www.google.com/maps/@28.6129,77.2295,15z"))
        // place pages: the exact pin (!3d!4d) wins over the map centre (@)
        near(28.612912, 77.229510, Links.find(
            "https://www.google.com/maps/place/India+Gate/@28.6100,77.2200,15z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d28.612912!4d77.22951"
        ))
        near(12.9716, 77.5946, Links.find("https://www.google.com/maps/dir/?api=1&destination=12.9716,77.5946"))
    }

    @Test fun osmLinks() {
        near(28.6139, 77.209, Links.find("https://www.openstreetmap.org/?mlat=28.6139&mlon=77.2090#map=17/28.6139/77.2090"))
        near(26.9124, 75.7873, Links.find("https://www.openstreetmap.org/#map=16/26.9124/75.7873"))
    }

    @Test fun plainTextAndMessages() {
        near(28.6139, 77.209, Links.find("28.6139, 77.2090"))
        near(28.6139, 77.209, Links.find("Meet me here: 28.6139,77.2090 at 5"))
        assertNull(Links.find("Call me at 5, 6 or 7"))   // whole numbers are not coordinates
        assertNull(Links.find("hello"))
        assertNull(Links.find("geo:95.0,10.0"))           // impossible latitude
    }

    @Test fun shortLinksAndUrls() {
        assertTrue(Links.isShortLink("https://maps.app.goo.gl/AbCdEf123"))
        assertFalse(Links.isShortLink("https://www.google.com/maps/@28.6,77.2,15z"))
        assertEquals(
            "https://maps.app.goo.gl/AbCdEf123",
            Links.firstUrl("Check this place: https://maps.app.goo.gl/AbCdEf123.")
        )
        assertNull(Links.firstUrl("no link here"))
    }
}
