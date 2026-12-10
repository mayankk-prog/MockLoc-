package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JoystickTest {

    @Test fun stickDirectionIsCompassDirection() {
        assertEquals(0f, Joystick.step(0f, 123f, 0f, -1f, 5f, 0.25f).bearing, 0.01f)    // up = north
        assertEquals(90f, Joystick.step(0f, 0f, 1f, 0f, 5f, 0.25f).bearing, 0.01f)      // right = east
        assertEquals(180f, Joystick.step(0f, 0f, 0f, 1f, 5f, 0.25f).bearing, 0.01f)     // down = south
        assertEquals(270f, Joystick.step(0f, 0f, -1f, 0f, 5f, 0.25f).bearing, 0.01f)    // left = west
        assertEquals(45f, Joystick.step(0f, 0f, 0.7f, -0.7f, 5f, 0.25f).bearing, 0.01f) // north-east
    }

    @Test fun deadZoneKeepsHeadingAndSlowsDown() {
        val m = Joystick.step(3f, 77f, 0.05f, 0.05f, 5f, 0.25f)
        assertEquals(77f, m.bearing)          // a tiny touch doesn't spin you round
        assertEquals(2.5f, m.speed, 1e-4f)    // braking at 2 m/s² for 0.25 s
    }

    @Test fun speedsUpGentlyToTheStickSpeed() {
        var s = 0f
        var b = 0f
        var meters = 0.0
        for (i in 1..40) { // 10 s at 4 ticks a second, stick half way up
            val m = Joystick.step(s, b, 0f, -0.5f, 6f, 0.25f)
            assertTrue(m.speed - s <= 1.5f * 0.25f + 1e-4f)
            s = m.speed; b = m.bearing; meters += m.meters
        }
        assertEquals(3f, s, 1e-3f) // half of 6 m/s
        assertTrue(meters in 24.0..30.0) // ~2 s to reach 3 m/s, then 3 m/s
    }

    @Test fun lettingGoComesToAFullStop() {
        var s = 5f
        var n = 0
        while (s > 0f && n < 100) {
            s = Joystick.step(s, 0f, 0f, 0f, 5f, 0.25f).speed
            n++
        }
        assertEquals(0f, s)
        assertEquals(10, n) // 5 m/s at 2 m/s² = 2.5 s = 10 ticks
    }
}
