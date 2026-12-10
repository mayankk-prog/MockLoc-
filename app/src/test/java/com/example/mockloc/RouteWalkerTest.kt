package com.example.mockloc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Simulates whole trips, one-second ticks, like the service does. */
class RouteWalkerTest {

    // 1 km straight north in 10 legs of ~100 m
    private val lats = DoubleArray(11) { 28.0 + it * 0.0009 }
    private val lons = DoubleArray(11) { 77.0 }

    private fun walker(waits: IntArray = IntArray(0), waitSec: Int = 0) = RouteWalker().apply {
        lat = lats[0]; lon = lons[0]
        setRoute(lats, lons, waits, waitSec)
    }

    /** Runs until [stopAt] happens (or a time limit); returns the seconds taken and all events seen. */
    private fun run(w: RouteWalker, target: Float, loop: Boolean = false, maxSec: Int = 10_000,
                    stopAt: RouteWalker.Event = RouteWalker.Event.ARRIVED): Pair<Int, List<RouteWalker.Event>> {
        val events = ArrayList<RouteWalker.Event>()
        for (t in 1..maxSec) {
            val e = w.step(1f, t * 1000L, target, loop)
            if (e != RouteWalker.Event.NONE) events.add(e)
            if (e == stopAt) return Pair(t, events)
        }
        return Pair(maxSec, events)
    }

    @Test fun bearingHelper() {
        assertEquals(0.0, GeoMath.bearing(LatLon(28.0, 77.0), LatLon(28.1, 77.0)), 0.01)
        assertEquals(90.0, GeoMath.bearing(LatLon(0.0, 77.0), LatLon(0.0, 77.1)), 0.01)
        assertEquals(180.0, GeoMath.bearing(LatLon(28.1, 77.0), LatLon(28.0, 77.0)), 0.01)
        assertEquals(270.0, GeoMath.bearing(LatLon(0.0, 77.1), LatLon(0.0, 77.0)), 0.01)
    }

    @Test fun arrivesExactlyOnTheLastPointInAboutTheRightTime() {
        val w = walker()
        val total = w.remaining()
        assertEquals(1000.0, total, 5.0)
        val (sec, _) = run(w, 5f) // 18 km/h
        assertEquals(lats.last(), w.lat, 1e-9)
        assertEquals(lons.last(), w.lon, 1e-9)
        assertEquals(0f, w.speed)
        // 1000 m at 5 m/s = 200 s, plus a few seconds speeding up and braking
        assertTrue("took $sec s", sec in 200..215)
        assertEquals(0.0, w.bearing.toDouble(), 0.5) // headed north
    }

    @Test fun slowSpeedsAreNotRoundedUp() {
        // 1 km/h must really be 1 km/h (an old bug made it ~2.9 km/h)
        val w = walker()
        for (t in 1..60) w.step(1f, t * 1000L, 1f / 3.6f, false)
        val moved = 1000.0 - w.remaining()
        assertEquals(60 / 3.6, moved, 1.0) // ~16.7 m in a minute
    }

    @Test fun neverOvershootsAndSpeedChangesGently() {
        val w = walker()
        var prev = 0f
        for (t in 1..400) {
            val e = w.step(1f, t * 1000L, 10f, false)
            assertTrue(w.speed - prev <= 1.2f + 1e-4f)          // accelerates at most 1.2 m/s each second
            assertTrue(w.lat <= lats.last() + 1e-9)            // never past the end
            prev = w.speed
            if (e == RouteWalker.Event.ARRIVED) return
        }
        throw AssertionError("did not arrive")
    }

    @Test fun waitsAtStopsForTheSetTime() {
        val w = walker(waits = intArrayOf(5), waitSec = 60)
        val (sec, events) = run(w, 5f)
        assertEquals(listOf(RouteWalker.Event.WAIT_STARTED, RouteWalker.Event.WAIT_ENDED, RouteWalker.Event.ARRIVED), events)
        assertTrue("took $sec s", sec in 260..280) // ~205 s moving + 60 s waiting
    }

    @Test fun waitStandsStillAtTheStopAndCountsDown() {
        val w = walker(waits = intArrayOf(5), waitSec = 30)
        val (t0, _) = run(w, 5f, stopAt = RouteWalker.Event.WAIT_STARTED)
        val stopLat = w.lat
        assertEquals(lats[5], stopLat, 1e-9)
        assertEquals(30, w.waitLeftSec(t0 * 1000L))
        for (t in t0 + 1..t0 + 20) w.step(1f, t * 1000L, 5f, false)
        assertEquals(stopLat, w.lat, 1e-12)              // didn't move while waiting
        assertEquals(10, w.waitLeftSec((t0 + 20) * 1000L))
    }

    @Test fun pausingDoesNotUseUpTheWait() {
        val w = walker(waits = intArrayOf(5), waitSec = 30)
        val (t0, _) = run(w, 5f, stopAt = RouteWalker.Event.WAIT_STARTED)
        w.pauseFor(100_000) // paused for 100 s during the wait
        assertEquals(30, w.waitLeftSec((t0 + 100) * 1000L))
    }

    @Test fun noWaitWhenWaitTimeIsOff() {
        val w = walker(waits = intArrayOf(5), waitSec = 0)
        val (_, events) = run(w, 5f)
        assertEquals(listOf(RouteWalker.Event.ARRIVED), events)
    }

    @Test fun loopTurnsRoundAndWaitsAtTheSameStopOnTheWayBack() {
        val w = walker(waits = intArrayOf(3), waitSec = 10)
        val events = ArrayList<RouteWalker.Event>()
        var t = 0
        while (events.count { it == RouteWalker.Event.TURNED } < 2 && t < 5000) {
            t++
            val e = w.step(1f, t * 1000L, 5f, true)
            if (e != RouteWalker.Event.NONE) events.add(e)
            if (e == RouteWalker.Event.WAIT_STARTED) assertEquals(lats[3], w.lat, 1e-9)
        }
        assertTrue(RouteWalker.Event.ARRIVED !in events)
        // there and back: the stop is passed twice per round trip
        assertEquals(2, events.count { it == RouteWalker.Event.WAIT_STARTED })
        assertEquals(false, w.reversed) // turned twice = facing the original way again
    }

    @Test fun returnTripEndsBackAtTheStart() {
        val w = walker(waits = intArrayOf(3), waitSec = 10)
        val (t1, first) = run(w, 5f)
        assertEquals(RouteWalker.Event.ARRIVED, first.last())
        w.turnAround() // "come back the same way"
        assertEquals(true, w.reversed)
        assertEquals(1000.0, w.remaining(), 5.0)
        val events = ArrayList<RouteWalker.Event>()
        for (t in t1 + 1..t1 + 1000) {
            val e = w.step(1f, t * 1000L, 5f, false)
            if (e != RouteWalker.Event.NONE) events.add(e)
            if (e == RouteWalker.Event.WAIT_STARTED) assertEquals(lats[3], w.lat, 1e-9) // same stop on the way back
            if (e == RouteWalker.Event.ARRIVED) break
        }
        assertEquals(RouteWalker.Event.ARRIVED, events.last())
        assertTrue(RouteWalker.Event.WAIT_STARTED in events)
        assertEquals(lats[0], w.lat, 1e-9)
        assertEquals(lons[0], w.lon, 1e-9)
    }
}
