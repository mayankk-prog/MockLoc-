package com.example.mockloc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.LocationServices
import kotlin.math.atan2
import kotlin.math.hypot

class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.example.mockloc.START"
        const val ACTION_STOP = "com.example.mockloc.STOP"
        const val ACTION_MOVE = "com.example.mockloc.MOVE"
        const val ACTION_TOGGLE_PAUSE = "com.example.mockloc.TOGGLE_PAUSE"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val EXTRA_DEST_LAT = "dlat"
        const val EXTRA_DEST_LON = "dlon"
        const val EXTRA_ROUTE_LAT = "rlat"
        const val EXTRA_ROUTE_LON = "rlon"
        const val EXTRA_WAIT_IDX = "widx"   // route point indices where the trip pauses (the stops)
        const val EXTRA_WAIT_SEC = "wsec"   // how long to wait at each of them
        private const val CHANNEL_ID = "mockloc"
        private const val NOTIF_ID = 1

        // Live state shared with the UI (same process)
        @Volatile var running = false
        @Volatile var curLat = 0.0
        @Volatile var curLon = 0.0
        @Volatile var moving = false
        @Volatile var paused = false
        @Volatile var remaining = 0.0
        @Volatile var speedNow = 0f
        @Volatile var targetSpeedMs = 1.4f // can be changed any time, even while moving
        @Volatile var loop = false         // go back and forth along the route
        @Volatile var joyActive = false    // manual joystick steering
        @Volatile var joyX = 0f            // -1..1, right is positive
        @Volatile var joyY = 0f            // -1..1, up (north) is negative
        @Volatile var stopRequested = false // set by the Quick Settings tile
        @Volatile var stopAtMs = 0L         // auto-stop time (SystemClock.elapsedRealtime), 0 = off
        @Volatile var waitLeftSec = 0       // > 0 while waiting at a stop
        @Volatile var bearingNow = 0f       // direction of travel, degrees from north
        @Volatile var routeTotal = 0.0      // length of the current route leg, for the progress bar
        @Volatile var routeIdx = 0          // next route point to reach (the map greys out the part before it)
        @Volatile var routeReversed = false // true while Loop walks the route backwards
        @Volatile var stopOnArrival = false // switch mocking off when a (non-loop) route ends
        @Volatile var returnTrip = false    // walk the route back once when it ends

        private val PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        )

        /** True if this app is currently selected as the mock location app. */
        fun isMockAllowed(context: Context): Boolean {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            return try {
                val p = LocationManager.GPS_PROVIDER
                try { lm.removeTestProvider(p) } catch (_: Exception) {}
                addProvider(lm, p)
                lm.removeTestProvider(p)
                true
            } catch (e: SecurityException) {
                false
            }
        }

        @Suppress("DEPRECATION")
        private fun addProvider(lm: LocationManager, name: String) {
            lm.addTestProvider(
                name,
                false, false, false, false,
                true, true, true,
                Criteria.POWER_LOW,
                Criteria.ACCURACY_FINE
            )
            lm.setTestProviderEnabled(name, true)
        }
    }

    private lateinit var lm: LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var fusedOn = false

    // Route being followed (all the movement maths is in RouteWalker, which is unit-tested)
    private val walker = RouteWalker()
    private var returned = false // the return leg of a return trip has started

    private var curSpeed = 0f
    private var curBearing = 0f
    private var tickDt = 1f // seconds that passed since the previous tick
    private var notifTick = 0

    private val tick = object : Runnable {
        override fun run() {
            val timedOut = stopAtMs > 0L && SystemClock.elapsedRealtime() >= stopAtMs
            if (stopRequested || timedOut) {
                stopRequested = false
                stopAtMs = 0L
                if (timedOut) {
                    Toast.makeText(applicationContext, "Mock Loc stopped (timer)", Toast.LENGTH_LONG).show()
                }
                shutdown()
                return
            }
            step(tickDt)
            bearingNow = curBearing
            routeIdx = walker.idx
            pushLocation()
            // keep the notification's speed / distance-left text fresh (about every 5 seconds)
            if (moving && ++notifTick % 5 == 0) updateNotification()
            // joystick updates 4x a second for a responsive feel, everything else once a second
            val next = if (joyActive) 250L else 1000L
            tickDt = next / 1000f
            handler.postDelayed(this, next)
        }
    }

    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutdown()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                stopRequested = false
                curLat = intent.getDoubleExtra(EXTRA_LAT, 0.0)
                curLon = intent.getDoubleExtra(EXTRA_LON, 0.0)
                moving = false
                paused = false
                remaining = 0.0
                curSpeed = 0f
                speedNow = 0f
                waitLeftSec = 0
                val notification = buildNotification()
                if (!running) {
                    goForeground(notification)
                    try {
                        PROVIDERS.forEach {
                            try { lm.removeTestProvider(it) } catch (_: Exception) {}
                            addProvider(lm, it)
                        }
                    } catch (e: SecurityException) {
                        Toast.makeText(
                            this,
                            "Select Mock Loc as the mock location app in Developer options",
                            Toast.LENGTH_LONG
                        ).show()
                        shutdown()
                        return START_NOT_STICKY
                    }
                    enableFused()
                    acquireWakeLock()
                    running = true
                    handler.post(tick)
                } else {
                    updateNotification()
                    pushLocation()
                }
            }

            ACTION_MOVE -> {
                if (running) {
                    val lats = intent.getDoubleArrayExtra(EXTRA_ROUTE_LAT)
                    val lons = intent.getDoubleArrayExtra(EXTRA_ROUTE_LON)
                    val waitSec = intent.getIntExtra(EXTRA_WAIT_SEC, 0)
                    waitLeftSec = 0
                    walker.lat = curLat
                    walker.lon = curLon
                    walker.speed = curSpeed // carry on smoothly if already moving
                    walker.bearing = curBearing
                    if (lats != null && lons != null && lats.isNotEmpty() && lats.size == lons.size) {
                        walker.setRoute(lats, lons, intent.getIntArrayExtra(EXTRA_WAIT_IDX) ?: IntArray(0), waitSec)
                    } else {
                        walker.setRoute(
                            doubleArrayOf(intent.getDoubleExtra(EXTRA_DEST_LAT, curLat)),
                            doubleArrayOf(intent.getDoubleExtra(EXTRA_DEST_LON, curLon)),
                            IntArray(0), 0
                        )
                    }
                    paused = false
                    moving = true
                    returned = false
                    remaining = walker.remaining()
                    routeTotal = remaining
                    routeReversed = false
                    updateNotification()
                }
            }

            ACTION_TOGGLE_PAUSE -> {
                if (running && moving) {
                    paused = !paused
                    updateNotification()
                }
            }
        }
        return START_NOT_STICKY
    }

    // ---------- Movement along a route ----------
    private fun advance(bearingRad: Double, meters: Double) {
        val p = GeoMath.destination(curLat, curLon, bearingRad, meters)
        curLat = p.lat
        curLon = p.lon
    }

    /** Manual steering: stick direction = compass bearing (up = north), stick size = speed. */
    private fun joystickStep(dt: Float) {
        val m = Joystick.step(curSpeed, curBearing, joyX, joyY, targetSpeedMs, dt)
        curSpeed = m.speed
        curBearing = m.bearing
        speedNow = curSpeed
        remaining = 0.0
        if (m.meters > 0.0) advance(Math.toRadians(curBearing.toDouble()), m.meters)
    }

    /** Advance one second along the route, with gentle acceleration and braking. */
    private fun step(dt: Float) {
        if (joyActive) {
            moving = false
            paused = false
            joystickStep(dt)
            return
        }
        if (!moving) return
        val now = SystemClock.elapsedRealtime()
        if (paused) {
            curSpeed = 0f
            speedNow = 0f
            walker.pauseFor((dt * 1000).toLong()) // a pause doesn't eat into a stop's wait
            return
        }
        walker.lat = curLat
        walker.lon = curLon
        val event = walker.step(dt, now, targetSpeedMs, loop)
        curLat = walker.lat
        curLon = walker.lon
        curSpeed = walker.speed
        curBearing = walker.bearing
        speedNow = curSpeed
        waitLeftSec = walker.waitLeftSec(now)
        remaining = walker.remaining()
        when (event) {
            RouteWalker.Event.WAIT_STARTED, RouteWalker.Event.WAIT_ENDED -> updateNotification()
            RouteWalker.Event.TURNED -> {
                routeTotal = remaining
                routeReversed = walker.reversed
            }
            RouteWalker.Event.ARRIVED -> if (returnTrip && !returned && walker.size > 1) {
                // there: now come back the same way (stops and waits included)
                returned = true
                walker.turnAround()
                remaining = walker.remaining()
                routeTotal = remaining
                routeReversed = walker.reversed
                updateNotification()
            } else {
                moving = false
                remaining = 0.0
                curSpeed = 0f
                speedNow = 0f
                if (stopOnArrival) {
                    // back to the real location; the next tick shuts down cleanly
                    Toast.makeText(applicationContext, "Arrived: mock location switched off", Toast.LENGTH_LONG).show()
                    stopRequested = true
                }
                updateNotification()
            }
            RouteWalker.Event.NONE -> {}
        }
    }

    // ---------- Providers ----------
    /** Many apps (WhatsApp, Maps...) read Google's Fused provider, so mock it as well. */
    private fun enableFused() {
        try {
            LocationServices.getFusedLocationProviderClient(this)
                .setMockMode(true)
                .addOnSuccessListener { fusedOn = true }
                .addOnFailureListener { fusedOn = false }
        } catch (_: Throwable) {
            fusedOn = false
        }
    }

    private fun disableFused() {
        try {
            if (fusedOn) {
                LocationServices.getFusedLocationProviderClient(this).setMockMode(false)
            }
        } catch (_: Throwable) {
        }
        fusedOn = false
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mockloc:service").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun makeLocation(provider: String) = Location(provider).apply {
        latitude = curLat
        longitude = curLon
        altitude = 0.0
        accuracy = 3f
        speed = curSpeed
        bearing = curBearing
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    private fun pushLocation() {
        var revoked = false
        PROVIDERS.forEach { name ->
            try {
                lm.setTestProviderLocation(name, makeLocation(name))
            } catch (e: SecurityException) {
                revoked = true // Mock Loc was unselected as the mock location app
            } catch (_: Exception) {
            }
        }
        if (revoked && !stopRequested) {
            // Without this the phone would silently go back to the real location while the
            // notification still says "active".
            Toast.makeText(
                applicationContext,
                "Mock Loc is no longer the mock location app (Developer options), so it stopped",
                Toast.LENGTH_LONG
            ).show()
            stopRequested = true
            return
        }
        if (fusedOn) {
            try {
                LocationServices.getFusedLocationProviderClient(this)
                    .setMockLocation(makeLocation("fused"))
            } catch (_: Throwable) {
            }
        }
    }

    // ---------- Notification / lifecycle ----------
    private fun goForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun updateNotification() {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Mock location", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, MockLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pin)
            .setContentTitle(if (paused) "Mock location paused" else "Mock location active")
            .setContentText(
                if (moving && !paused && waitLeftSec > 0) {
                    "Waiting at stop (${Fmt.waitLabel(waitLeftSec)}) \u00B7 ${Fmt.dist(remaining)} left"
                } else if (moving && !paused) {
                    val sec = (remaining / targetSpeedMs.coerceAtLeast(0.005f)).toLong()
                    "${Fmt.kmh(curSpeed * 3.6f)} \u00B7 ${Fmt.dist(remaining)} left \u00B7 ETA ${Fmt.eta(sec)}"
                } else {
                    "%.6f, %.6f".format(curLat, curLon)
                }
            )
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (moving) {
            val toggle = PendingIntent.getService(
                this, 2,
                Intent(this, MockLocationService::class.java).setAction(ACTION_TOGGLE_PAUSE),
                PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, if (paused) "Resume" else "Pause", toggle)
        }
        return builder
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
    }

    private fun cleanup() {
        handler.removeCallbacks(tick)
        PROVIDERS.forEach {
            try { lm.removeTestProvider(it) } catch (_: Exception) {}
        }
        disableFused()
        releaseWakeLock()
        moving = false
        paused = false
        joyActive = false
        joyX = 0f
        joyY = 0f
        stopAtMs = 0L
        remaining = 0.0
        speedNow = 0f
        waitLeftSec = 0
        routeTotal = 0.0
        running = false
    }

    private fun shutdown() {
        cleanup()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (running) cleanup()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
