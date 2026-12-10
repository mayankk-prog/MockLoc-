package com.example.mockloc

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    companion object {
        // Home-screen shortcuts (long-press the app icon), see res/xml/shortcuts.xml
        const val ACTION_SHORTCUT_STOP = "com.example.mockloc.SHORTCUT_STOP"
        const val ACTION_SHORTCUT_REPEAT = "com.example.mockloc.SHORTCUT_REPEAT"
        private const val WHATS_NEW_ID = "2026-12-redesign"
        private val MAP_STYLES = arrayOf("Standard", "Topographic (hills, contours)", "Humanitarian (clear roads)")
    }

    private lateinit var map: MapView
    private lateinit var status: TextView
    private lateinit var selectedText: TextView
    private lateinit var searchBox: EditText
    private lateinit var speedGroup: MaterialButtonToggleGroup
    private lateinit var statusDot: View
    private lateinit var routeProgress: LinearProgressIndicator
    private lateinit var btnSearch: Button
    private lateinit var btnStartB: Button
    private lateinit var btnStopB: Button
    private var liveArrow = false // live marker currently shows the direction arrow
    private lateinit var speedBar: SeekBar
    private lateinit var speedLabel: TextView
    private lateinit var btnPause: Button
    private lateinit var chipLoop: Chip
    private lateinit var chipJoy: Chip
    private lateinit var chipStop: Chip
    private lateinit var chipTimer: Chip
    private lateinit var chipArrive: Chip
    private lateinit var chipMenu: Chip
    private lateinit var btnMore: Button
    private lateinit var extraTop: View
    private lateinit var extraBottom: View
    private lateinit var joystick: JoystickView
    private val prefs by lazy { getSharedPreferences("mockloc", MODE_PRIVATE) }

    /** OpenStreetMap requires a specific, identifying User-Agent (generic ones like com.example.* are blocked). */
    private val appVersion: String by lazy {
        try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1"
        } catch (e: Exception) {
            "1"
        }
    }
    private val ua: String by lazy {
        "MockLoc-mayankk/$appVersion (Android personal app; +https://github.com/mayankk-prog)"
    }

    private var marker: Marker? = null      // the pin you tapped (destination)
    private var liveMarker: Marker? = null  // where the mock location currently is
    private var routeLine: Polyline? = null
    private var passedLine: Polyline? = null       // the part already travelled, drawn grey on top
    private var routePts: List<GeoPoint> = emptyList()
    private var passedIdx = -1
    private val stops = mutableListOf<GeoPoint>()
    private val stopMarkers = mutableListOf<Marker>()
    private var sawMoving = false
    private var previewing = false // a route preview is on the map (not being walked yet)

    // Smooth marker animation between the 1-second location updates
    private var hasDisp = false
    private var dLat = 0.0
    private var dLon = 0.0
    private var aLat = 0.0
    private var aLon = 0.0
    private var tLat = 0.0
    private var tLon = 0.0
    private var aStart = 0L
    private var wasMoving = false
    private var suppressArrivalUntil = 0L
    private var follow = false
    private var selected: GeoPoint? = null
    private var pending: GeoPoint? = null

    private val speedIds = listOf(R.id.rbWalk, R.id.rbJog, R.id.rbBike, R.id.rbCar)
    private val presetNames = listOf("Walk", "Jog", "Bike", "Car")
    private val presetDefaults = floatArrayOf(5f, 10f, 18f, 40f)
    // long-press a preset button to change its speed; saved as preset0..preset3
    private val presetsKmh = FloatArray(4)
    private var speedOverride = false // true while "Arrive in N min" has set the speed
    private var arriveMin = 0

    private val ui = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            refreshLive()
            // ~30 fps while mocking (smooth marker); no need to spin that fast while stopped
            ui.postDelayed(this, if (MockLocationService.running) 33L else 250L)
        }
    }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasFineLocation()) {
                pending?.let { startMock(it.latitude, it.longitude) }
            } else {
                Toast.makeText(this, "Location permission is required", Toast.LENGTH_LONG).show()
            }
            pending = null
        }

    private val gpxPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importGpx(uri)
        }

    private val favExporter =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportFavs(uri)
        }

    private var pendingGpx: String? = null // text waiting for the user to pick where to save it

    private val gpxExporter =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
            val text = pendingGpx
            pendingGpx = null
            if (uri != null && text != null) writeExport(uri, text, "Saved as GPX")
        }

    private val favImporter =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importFavs(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // filesDir (not cacheDir): Android never auto-clears it, so seen tiles stay cached
        val osmBase = File(filesDir, "osmdroid")
        if (prefs.getInt("tileCacheVer", 0) < 4) {
            // one-time clean start: drop tiles cached by older versions (slow hosts / blocked tiles)
            File(cacheDir, "osmdroid").deleteRecursively()
            osmBase.deleteRecursively()
            prefs.edit().putInt("tileCacheVer", 4).apply()
        }
        val osmTiles = File(osmBase, "tiles")
        osmTiles.mkdirs()
        Configuration.getInstance().apply {
            userAgentValue = ua
            osmdroidBasePath = osmBase
            osmdroidTileCache = osmTiles
            tileDownloadThreads = 4.toShort()
            cacheMapTileCount = 40.toShort()
            tileFileSystemCacheMaxBytes = 500L * 1024 * 1024
            tileFileSystemCacheTrimBytes = 400L * 1024 * 1024
        }

        setContentView(R.layout.activity_main)

        map = findViewById(R.id.map)
        status = findViewById(R.id.status)
        selectedText = findViewById(R.id.selected)
        searchBox = findViewById(R.id.search)
        speedGroup = findViewById(R.id.speedGroup)
        statusDot = findViewById(R.id.statusDot)
        routeProgress = findViewById(R.id.routeProgress)
        btnSearch = findViewById(R.id.btnSearch)
        btnStartB = findViewById(R.id.btnStart)
        btnStopB = findViewById(R.id.btnStop)
        speedBar = findViewById(R.id.speedBar)
        speedLabel = findViewById(R.id.speedLabel)
        btnPause = findViewById(R.id.btnPause)
        chipLoop = findViewById(R.id.chipLoop)
        chipJoy = findViewById(R.id.chipJoy)
        chipStop = findViewById(R.id.chipStop)
        chipTimer = findViewById(R.id.chipTimer)
        chipArrive = findViewById(R.id.chipArrive)
        chipMenu = findViewById(R.id.chipMenu)
        chipMenu.setOnClickListener { showMenu() }
        findViewById<TextView>(R.id.attribution).setOnClickListener {
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))
                )
            } catch (_: Exception) {
            }
        }
        btnMore = findViewById(R.id.btnMore)
        extraTop = findViewById(R.id.extraTop)
        extraBottom = findViewById(R.id.extraBottom)
        joystick = findViewById(R.id.joystick)

        // OSM asks apps to use exactly https://tile.openstreetmap.org/ (single host = faster with HTTP/2;
        // the library's default a/b/c subdomains are slower). Zoom 0..19 is what the server provides.
        applyMapStyle(prefs.getInt("mapStyle", 0))
        // Bigger tiles on high-density screens = far fewer tiles to download for the same view
        map.setTilesScaledToDpi(true)
        map.setMinZoomLevel(3.0)
        map.setMultiTouchControls(true)
        // Calm grey placeholder instead of a busy grid while tiles arrive
        map.overlayManager.tilesOverlay.setLoadingBackgroundColor(0xFFE8E8E8.toInt())
        map.overlayManager.tilesOverlay.setLoadingLineColor(Color.TRANSPARENT)
        // Dark map when the phone is in dark mode
        val night = resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
        if (night == android.content.res.Configuration.UI_MODE_NIGHT_YES) {
            map.overlayManager.tilesOverlay.setColorFilter(nightFilter())
            map.overlayManager.tilesOverlay.setLoadingBackgroundColor(0xFF1E1E1E.toInt())
        }
        // Touching the map stops auto-follow so you can look around freely
        map.setOnTouchListener { _, ev ->
            if (ev.action == MotionEvent.ACTION_MOVE) follow = false
            false
        }

        map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                select(p)
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                map.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                select(p)
                placeActions(p)
                return true
            }
        }))

        // Restore last pin
        val sLat = prefs.getString("lat", null)?.toDoubleOrNull()
        val sLon = prefs.getString("lon", null)?.toDoubleOrNull()
        if (sLat != null && sLon != null) {
            val p = GeoPoint(sLat, sLon)
            map.controller.setZoom(15.0)
            map.controller.setCenter(p)
            select(p)
        } else {
            map.controller.setZoom(4.5)
            map.controller.setCenter(GeoPoint(20.5937, 78.9629))
        }
        val vLat = prefs.getString("viewLat", null)?.toDoubleOrNull()
        val vLon = prefs.getString("viewLon", null)?.toDoubleOrNull()
        val vZoom = prefs.getString("viewZoom", null)?.toDoubleOrNull()
        if (vLat != null && vLon != null && vZoom != null) {
            map.controller.setZoom(vZoom.coerceIn(3.0, 19.0))
            map.controller.setCenter(GeoPoint(vLat, vLon))
        }

        // Restore speed (before listeners are attached). Slider is logarithmic: 0.1 .. 120 km/h
        val kmh = prefs.getFloat("speedKmhF", prefs.getInt("speedKmh", 5).toFloat())
            .coerceIn(SpeedScale.MIN_KMH, SpeedScale.MAX_KMH)
        speedBar.max = 100
        speedBar.progress = SpeedScale.progressFromKmh(kmh)
        applySpeed(kmh)
        for (i in 0 until 4) {
            presetsKmh[i] = prefs.getFloat("preset$i", presetDefaults[i])
                .coerceIn(SpeedScale.MIN_KMH, SpeedScale.MAX_KMH)
            val b = findViewById<Button>(speedIds[i])
            b.setOnLongClickListener {
                editPreset(i)
                true
            }
        }
        updatePresetLabels()
        val presetIdx = presetsKmh.indexOfFirst { abs(it - kmh) < 0.01f }
        if (presetIdx >= 0) speedGroup.check(speedIds[presetIdx]) else speedGroup.clearChecked()

        speedGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            val idx = speedIds.indexOf(checkedId)
            if (isChecked && idx >= 0) {
                speedBar.progress = SpeedScale.progressFromKmh(presetsKmh[idx])
                applySpeed(presetsKmh[idx])
            }
        }
        speedBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val k = SpeedScale.kmhFromProgress(progress)
                    applySpeed(k)
                    val idx = presetsKmh.indexOfFirst { abs(it - k) / it < 0.04f }
                    if (idx >= 0) {
                        if (speedGroup.checkedButtonId != speedIds[idx]) speedGroup.check(speedIds[idx])
                    } else if (speedGroup.checkedButtonId != View.NO_ID) {
                        speedGroup.clearChecked()
                    }
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        // Pin coordinates: tap = switch decimal / degree format, long-press = copy
        selectedText.setOnClickListener {
            val p = selected ?: return@setOnClickListener
            prefs.edit().putBoolean("pinDms", !prefs.getBoolean("pinDms", false)).apply()
            showPinText(p)
        }
        selectedText.setOnLongClickListener {
            val p = selected ?: return@setOnLongClickListener false
            val text = if (prefs.getBoolean("pinDms", false)) Fmt.dms(p.latitude, p.longitude)
            else String.format(java.util.Locale.US, "%.6f, %.6f", p.latitude, p.longitude)
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("coordinates", text))
            Toast.makeText(this, "Copied: $text", Toast.LENGTH_SHORT).show()
            true
        }

        // Tap the speed to type an exact value
        speedLabel.setOnClickListener { typeSpeed() }

        // "Arrive in N minutes": the trip takes that long however far it is
        arriveMin = prefs.getInt("arriveMin", 0)
        chipArrive.text = arriveChipText()
        chipArrive.setOnClickListener {
            val labels = arrayOf(
                "Auto (use the speed slider)", "5 minutes", "10 minutes", "20 minutes",
                "30 minutes", "1 hour", "2 hours", "4 hours", "Custom..."
            )
            val mins = intArrayOf(0, 5, 10, 20, 30, 60, 120, 240)
            AlertDialog.Builder(this)
                .setTitle("Arrive in")
                .setItems(labels) { _, i ->
                    if (i < mins.size) setArrive(mins[i])
                    else askMinutes("Arrive in how many minutes?", arriveMin) { setArrive(it) }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Loop toggle (go back and forth along the route)
        val loopOn = prefs.getBoolean("loop", false)
        MockLocationService.loop = loopOn
        chipLoop.isChecked = loopOn
        chipLoop.setOnCheckedChangeListener { _, checked ->
            MockLocationService.loop = checked
            prefs.edit().putBoolean("loop", checked).apply()
        }

        applyArrivalMode(arrivalMode())

        // Joystick (manual steering, up = north, max speed = the speed slider)
        joystick.onChange = { x, y ->
            MockLocationService.joyX = x
            MockLocationService.joyY = y
        }
        chipJoy.setOnCheckedChangeListener { _, checked ->
            if (checked && !MockLocationService.running) {
                Toast.makeText(
                    this,
                    "Tap Start here first, then turn the joystick on",
                    Toast.LENGTH_LONG
                ).show()
                chipJoy.isChecked = false
            } else {
                MockLocationService.joyX = 0f
                MockLocationService.joyY = 0f
                MockLocationService.joyActive = checked
                joystick.visibility = if (checked) View.VISIBLE else View.GONE
                if (checked) follow = true
            }
        }

        // Multi-stop routes: tap to add the current pin as a stop, long-press to clear
        chipStop.setOnClickListener { addStop() }
        chipStop.setOnLongClickListener {
            showStops()
            true
        }

        // Auto-stop timer
        chipTimer.setOnClickListener {
            val labels = arrayOf("Off", "15 minutes", "30 minutes", "1 hour", "2 hours", "Custom...")
            val mins = intArrayOf(0, 15, 30, 60, 120)
            AlertDialog.Builder(this)
                .setTitle("Auto-stop after")
                .setItems(labels) { _, i ->
                    if (i < mins.size) setTimer(mins[i])
                    else askMinutes("Stop after how many minutes?", prefs.getInt("timerMin", 0)) { setTimer(it) }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Collapsible controls (more room for the map)
        btnMore.setOnClickListener { applyPanel(extraTop.visibility != View.VISIBLE) }
        applyPanel(prefs.getBoolean("panelOpen", true))

        showLastCrash()
        showWhatsNew()

        btnSearch.setOnClickListener { doSearch() }
        val btnClear = findViewById<View>(R.id.btnClear)
        btnClear.setOnClickListener {
            searchBox.setText("")
            searchBox.requestFocus()
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                btnClear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
        })
        searchBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }
        findViewById<Button>(R.id.btnStart).setOnClickListener { onStartClicked() }
        findViewById<Button>(R.id.btnMove).setOnClickListener { onMoveClicked() }
        btnPause.setOnClickListener {
            if (!MockLocationService.moving) {
                Toast.makeText(this, "Not moving right now", Toast.LENGTH_SHORT).show()
            } else {
                startService(
                    Intent(this, MockLocationService::class.java)
                        .setAction(MockLocationService.ACTION_TOGGLE_PAUSE)
                )
            }
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            saveView()
            startService(
                Intent(this, MockLocationService::class.java)
                    .setAction(MockLocationService.ACTION_STOP)
            )
            ui.postDelayed({ refreshLive() }, 300)
        }
        findViewById<Button>(R.id.btnDev).setOnClickListener { openDevOptions() }
        findViewById<Button>(R.id.btnSave).setOnClickListener { saveFavorite() }
        findViewById<Button>(R.id.btnFavs).setOnClickListener { showFavorites() }
        // Target button: while mocking = follow the mock position; otherwise = your real location
        // (if the phone knows it), else the pin
        findViewById<View>(R.id.btnCenter).setOnClickListener {
            if (MockLocationService.running) {
                follow = true
                map.controller.setCenter(GeoPoint(MockLocationService.curLat, MockLocationService.curLon))
                return@setOnClickListener
            }
            val real = realLocation()
            val p = real ?: selected
            if (p != null) {
                follow = false
                map.controller.setCenter(p)
                if (map.getZoomLevelDouble() < 14.0) map.controller.setZoom(16.0)
                Toast.makeText(
                    this,
                    if (real != null) "Your real location (tap the map to put the pin here)" else "Pin",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(this, "Nothing to center on yet", Toast.LENGTH_SHORT).show()
            }
        }

        restoreStops()

        // The app was closed while a trip carried on in the background: show its route again
        if (MockLocationService.running && MockLocationService.moving && !MockLocationService.routeReversed) {
            readLastRoute()?.let { (full, _) ->
                drawRoute(full)
                sawMoving = true
                follow = true
            }
        }

        // A link or place shared from another app, or a home-screen shortcut.
        // (Not again after a screen rotation: that intent was already handled.)
        if (savedInstanceState == null) ui.post { handleIntent(intent) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    // ---------- Shared links / shortcuts ----------
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        when (i.action) {
            ACTION_SHORTCUT_STOP -> {
                if (MockLocationService.running) {
                    startService(
                        Intent(this, MockLocationService::class.java)
                            .setAction(MockLocationService.ACTION_STOP)
                    )
                    Toast.makeText(this, "Mock location stopped", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Mock location is not running", Toast.LENGTH_SHORT).show()
                }
            }
            ACTION_SHORTCUT_REPEAT -> repeatLastRoute()
            Intent.ACTION_VIEW -> i.dataString?.let { openShared(it) }
            Intent.ACTION_SEND -> {
                val text = listOfNotNull(
                    i.getStringExtra(Intent.EXTRA_SUBJECT),
                    i.getStringExtra(Intent.EXTRA_TEXT)
                ).joinToString("\n")
                if (text.isNotBlank()) openShared(text)
            }
            else -> return
        }
        // handled: don't repeat it if the activity is recreated from this intent
        i.action = null
    }

    /** Drops the pin on a place from a shared link / text: coordinates, short link, or a name to search. */
    private fun openShared(text: String) {
        Links.find(text)?.let {
            pinShared(it)
            return
        }
        // Google Maps shares a named place as "Name\nhttps://maps.app.goo.gl/..."; the name is the fallback
        val nameInText = Links.searchText(text)
            ?: text.lines().firstOrNull { it.isNotBlank() && Links.firstUrl(it) == null }?.trim()?.take(120)
        val url = Links.firstUrl(text)
        if (url != null && Links.isShortLink(url)) {
            Toast.makeText(this, "Opening shared link...", Toast.LENGTH_SHORT).show()
            Thread {
                val full = OsmApi.expandShortLink(url, ua)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val p = full?.let { Links.find(it) }
                    val name = full?.let { Links.searchText(it) } ?: nameInText
                    when {
                        p != null -> pinShared(p)
                        !name.isNullOrBlank() -> searchFor(name)
                        else -> Toast.makeText(
                            this,
                            "Couldn't read a place from that link. In Google Maps, share the dropped pin instead.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }.start()
            return
        }
        val name = nameInText
        if (!name.isNullOrBlank()) searchFor(name)
        else Toast.makeText(this, "No place found in what was shared", Toast.LENGTH_SHORT).show()
    }

    private fun pinShared(p: LatLon) {
        goTo(GeoPoint(p.lat, p.lon), "Shared place")
        Toast.makeText(
            this,
            "Pin set from the shared place. Tap Start here or Move to pin.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun searchFor(name: String) {
        searchBox.setText(name)
        doSearch()
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        ui.post(poll)
    }

    override fun onPause() {
        ui.removeCallbacks(poll)
        saveView()
        map.onPause()
        super.onPause()
    }

    private fun saveView() {
        try {
            if (MockLocationService.running) {
                prefs.edit()
                    .putString("lastMockLat", MockLocationService.curLat.toString())
                    .putString("lastMockLon", MockLocationService.curLon.toString())
                    .apply()
            }
            val c = map.getMapCenter()
            prefs.edit()
                .putString("viewLat", c.latitude.toString())
                .putString("viewLon", c.longitude.toString())
                .putString("viewZoom", map.getZoomLevelDouble().toString())
                .apply()
        } catch (_: Exception) {
        }
    }

    // ---------- Speed ----------
    private fun applySpeed(kmh: Float) {
        val k = kmh.coerceIn(SpeedScale.MIN_KMH, SpeedScale.MAX_KMH)
        speedOverride = false
        MockLocationService.targetSpeedMs = k / 3.6f
        speedLabel.text = Fmt.kmh(k)
        prefs.edit().putFloat("speedKmhF", k).apply()
    }

    /** "Walk 5", "Bike 18": the buttons show the speed each one sets (km/h). */
    private fun updatePresetLabels() {
        for (i in 0 until 4) {
            val v = presetsKmh[i]
            val num = if (v < 10f && Math.abs(v - Math.round(v)) > 0.05f) String.format(java.util.Locale.US, "%.1f", v)
            else Math.round(v).toString()
            findViewById<Button>(speedIds[i]).text = "${presetNames[i]} $num"
        }
    }

    private fun editPreset(i: Int) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "km/h"
            setText(String.format(java.util.Locale.US, "%.1f", presetsKmh[i]))
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("${presetNames[i]} speed (km/h)")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().replace(',', '.').trim().toFloatOrNull()
                if (v == null || v <= 0f) {
                    Toast.makeText(this, "Type a number, e.g. 6", Toast.LENGTH_SHORT).show()
                } else {
                    setPreset(i, v.coerceIn(SpeedScale.MIN_KMH, SpeedScale.MAX_KMH))
                }
            }
            .setNeutralButton("Default (${presetDefaults[i].toInt()})") { _, _ -> setPreset(i, presetDefaults[i]) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setPreset(i: Int, v: Float) {
        presetsKmh[i] = v
        prefs.edit().putFloat("preset$i", v).apply()
        updatePresetLabels()
        // use it straight away, as if the button had been tapped
        speedBar.progress = SpeedScale.progressFromKmh(v)
        applySpeed(v)
        if (speedGroup.checkedButtonId != speedIds[i]) speedGroup.check(speedIds[i])
    }

    private fun typeSpeed() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "km/h (0.1 to 120)"
            setText(String.format(java.util.Locale.US, "%.1f", prefs.getFloat("speedKmhF", 5f)))
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Speed in km/h")
            .setView(input)
            .setPositiveButton("Set") { _, _ ->
                val k = input.text.toString().replace(',', '.').trim().toFloatOrNull()
                if (k == null || k <= 0f) {
                    Toast.makeText(this, "Type a number, e.g. 4.5", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val v = k.coerceIn(SpeedScale.MIN_KMH, SpeedScale.MAX_KMH)
                speedBar.progress = SpeedScale.progressFromKmh(v)
                applySpeed(v)
                val idx = presetsKmh.indexOfFirst { abs(it - v) < 0.01f }
                if (idx >= 0) speedGroup.check(speedIds[idx]) else speedGroup.clearChecked()
                applySpeed(v) // a preset button's listener may have run; keep the typed value
                if (arriveMin > 0) {
                    Toast.makeText(this, "Note: Arrive is set, so trips use the speed it works out", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun restoreSpeed() {
        applySpeed(prefs.getFloat("speedKmhF", 5f))
    }

    private fun arriveChipText(): String = when {
        arriveMin == 0 -> "Arrive: auto"
        arriveMin < 60 -> "Arrive: ${arriveMin}m"
        arriveMin % 60 == 0 -> "Arrive: ${arriveMin / 60}h"
        else -> "Arrive: ${arriveMin / 60}h ${arriveMin % 60}m"
    }

    /** A whole number of minutes, 1 to 24 hours. */
    private fun askMinutes(title: String, current: Int, done: (Int) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "minutes"
            if (current > 0) setText(current.toString())
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("Set") { _, _ ->
                val m = input.text.toString().trim().toIntOrNull()
                if (m == null || m < 1 || m > 1440) {
                    Toast.makeText(this, "Enter 1 to 1440 minutes", Toast.LENGTH_SHORT).show()
                } else {
                    done(m)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setArrive(min: Int) {
        arriveMin = min
        prefs.edit().putInt("arriveMin", min).apply()
        chipArrive.text = arriveChipText()
        if (min == 0 && speedOverride) restoreSpeed()
    }

    // ---------- Live status / markers ----------
    private fun setStatus(t: String) {
        if (status.text.toString() != t) status.text = t
    }

    private var frame = 0
    private var lastTargetAt = 0L
    private var aDur = 1000L

    /** Called ~30 times a second: glides the marker (and camera) between location updates. */
    private fun refreshLive() {
        val slow = (frame++ % 8 == 0) // text, timer and button labels only ~4 times a second
        if (MockLocationService.running) {
            val now = SystemClock.uptimeMillis()
            val cLat = MockLocationService.curLat
            val cLon = MockLocationService.curLon
            if (!hasDisp || abs(cLat - dLat) + abs(cLon - dLon) > 0.01) {
                // first frame or a big jump: snap
                dLat = cLat; dLon = cLon
                aLat = cLat; aLon = cLon
                tLat = cLat; tLon = cLon
                aStart = now
                lastTargetAt = now
                aDur = 1000L
                hasDisp = true
            } else if (cLat != tLat || cLon != tLon) {
                aLat = dLat; aLon = dLon
                tLat = cLat; tLon = cLon
                aDur = (now - lastTargetAt).coerceIn(120L, 1200L) // follows the real update rate
                lastTargetAt = now
                aStart = now
            }
            val f = ((now - aStart).toDouble() / aDur).coerceIn(0.0, 1.0)
            val nLat = aLat + (tLat - aLat) * f
            val nLon = aLon + (tLon - aLon) * f
            val changed = nLat != dLat || nLon != dLon
            dLat = nLat
            dLon = nLon
            val p = GeoPoint(nLat, nLon)

            var created = false
            if (liveMarker == null) {
                liveMarker = Marker(map).apply {
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setIcon(ContextCompat.getDrawable(this@MainActivity, R.drawable.ic_live))
                    setOnMarkerClickListener { _, _ -> true }
                }
                liveArrow = false
                map.overlays.add(liveMarker)
                created = true
            }
            liveMarker!!.position = p

            val moving = MockLocationService.moving
            val joy = MockLocationService.joyActive
            val showArrow = MockLocationService.speedNow > 0.05f
            if (showArrow != liveArrow) {
                liveArrow = showArrow
                liveMarker!!.setIcon(
                    ContextCompat.getDrawable(
                        this, if (showArrow) R.drawable.ic_live_arrow else R.drawable.ic_live
                    )
                )
                created = true
            }
            if (showArrow) {
                // osmdroid turns the icon the other way round, so negate the compass bearing
                val rot = -MockLocationService.bearingNow
                if (liveMarker!!.rotation != rot) {
                    liveMarker!!.rotation = rot
                    created = true
                }
            }
            if (follow && (moving || joy)) map.controller.setCenter(p)

            if (moving) {
                sawMoving = true
            } else if (sawMoving && !previewing) {
                clearRoute()
                created = true
            }
            if (wasMoving && !moving && !joy && now > suppressArrivalUntil) {
                Toast.makeText(this, "Arrived", Toast.LENGTH_SHORT).show()
            }
            if (wasMoving && !moving && speedOverride) restoreSpeed()
            wasMoving = moving
            if (changed || created) map.invalidate()

            if (slow) {
                setStatus(
                    when {
                        joy -> "Joystick: %.1f km/h, heading %s".format(
                            MockLocationService.speedNow * 3.6f, Fmt.compass(MockLocationService.bearingNow)
                        )
                        moving && MockLocationService.paused ->
                            "Paused: ${Fmt.dist(MockLocationService.remaining)} left"
                        moving && MockLocationService.waitLeftSec > 0 ->
                            "Waiting at stop: ${Fmt.eta(MockLocationService.waitLeftSec.toLong())}, " +
                                "then ${Fmt.dist(MockLocationService.remaining)} to go"
                        moving -> {
                            val sec = (MockLocationService.remaining /
                                MockLocationService.targetSpeedMs.coerceAtLeast(0.005f)).toLong()
                            "${if (MockLocationService.loop) "Looping" else "Moving"} " +
                                "${Fmt.kmh(MockLocationService.speedNow * 3.6f)}: " +
                                "${Fmt.dist(MockLocationService.remaining)} left, ETA ${Fmt.eta(sec)}"
                        }
                        else -> "Holding at %.5f, %.5f".format(nLat, nLon)
                    }
                )
                setDot(
                    when {
                        moving && (MockLocationService.paused || MockLocationService.waitLeftSec > 0) ->
                            R.color.status_paused
                        else -> R.color.status_on
                    }
                )
                updatePassed(moving, p)
                val total = MockLocationService.routeTotal
                if (moving && total > 1.0) {
                    val prog = ((1.0 - MockLocationService.remaining / total) * 1000).toInt().coerceIn(0, 1000)
                    if (routeProgress.visibility != View.VISIBLE) routeProgress.visibility = View.VISIBLE
                    if (routeProgress.progress != prog) routeProgress.setProgressCompat(prog, true)
                } else if (routeProgress.visibility != View.GONE) {
                    routeProgress.visibility = View.GONE
                }
            }
        } else {
            var dirty = false
            liveMarker?.let {
                map.overlays.remove(it)
                liveMarker = null
                dirty = true
            }
            if (routeLine != null && !previewing) {
                clearRoute()
                dirty = true
            }
            if (dirty) map.invalidate()
            hasDisp = false
            wasMoving = false
            if (speedOverride) restoreSpeed()
            if (slow) {
                setStatus("Stopped: showing your real location")
                setDot(R.color.status_off)
                if (routeProgress.visibility != View.GONE) routeProgress.visibility = View.GONE
            }
            if (chipJoy.isChecked) chipJoy.isChecked = false
        }
        if (slow) {
            applyKeepOn()
            val timerText = timerChipText()
            if (chipTimer.text.toString() != timerText) chipTimer.text = timerText
            val pauseText = if (MockLocationService.paused) "Resume" else "Pause"
            if (btnPause.text.toString() != pauseText) {
                btnPause.text = pauseText
                (btnPause as? com.google.android.material.button.MaterialButton)?.setIconResource(
                    if (MockLocationService.paused) R.drawable.ic_play else R.drawable.ic_pause
                )
            }
            // buttons that can't do anything right now are greyed out
            val running = MockLocationService.running
            setEnabledIfChanged(btnPause, running && MockLocationService.moving)
            setEnabledIfChanged(btnStopB, running)
            val startText = if (running) "Jump here" else "Start here"
            if (btnStartB.text.toString() != startText) btnStartB.text = startText
        }
    }

    // ---------- Map style ----------
    /**
     * Free OpenStreetMap-based maps. Each has its own tile cache and credit line
     * (the credit is required by their usage terms).
     */
    private fun applyMapStyle(style: Int) {
        val (source, maxZoom, credit) = when (style) {
            1 -> Triple(
                XYTileSource(
                    "OpenTopoMap", 0, 17, 256, ".png",
                    arrayOf(
                        "https://a.tile.opentopomap.org/",
                        "https://b.tile.opentopomap.org/",
                        "https://c.tile.opentopomap.org/"
                    ),
                    "© OpenStreetMap contributors, SRTM | © OpenTopoMap (CC-BY-SA)"
                ),
                17.0,
                "© OpenStreetMap contributors, SRTM | style © OpenTopoMap (CC-BY-SA)"
            )
            2 -> Triple(
                XYTileSource(
                    "OsmHot", 0, 19, 256, ".png",
                    arrayOf(
                        "https://a.tile.openstreetmap.fr/hot/",
                        "https://b.tile.openstreetmap.fr/hot/"
                    ),
                    "© OpenStreetMap contributors, HOT, OSM France"
                ),
                19.0,
                "© OpenStreetMap contributors | tiles HOT, OSM France"
            )
            // OSM asks apps to use exactly https://tile.openstreetmap.org/ (one host is faster with HTTP/2)
            else -> Triple(
                XYTileSource(
                    "OsmStandard", 0, 19, 256, ".png",
                    arrayOf("https://tile.openstreetmap.org/"),
                    "© OpenStreetMap contributors"
                ),
                19.0,
                "© OpenStreetMap contributors"
            )
        }
        map.setTileSource(source)
        map.setMaxZoomLevel(maxZoom)
        if (map.getZoomLevelDouble() > maxZoom) map.controller.setZoom(maxZoom)
        findViewById<TextView>(R.id.attribution).text = credit
        map.invalidate()
    }

    private fun chooseMapStyle() {
        AlertDialog.Builder(this)
            .setTitle("Map style")
            .setSingleChoiceItems(MAP_STYLES, prefs.getInt("mapStyle", 0)) { d, i ->
                prefs.edit().putInt("mapStyle", i).apply()
                applyMapStyle(i)
                d.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private var dotColor = 0

    private fun setDot(colorRes: Int) {
        if (dotColor == colorRes) return
        dotColor = colorRes
        statusDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
    }

    private fun setEnabledIfChanged(v: View, enabled: Boolean) {
        if (v.isEnabled != enabled) v.isEnabled = enabled
    }

    /**
     * Dark map: invert the tiles, then turn the hues back round (180 degrees) so water stays blue and
     * parks stay green, and dim a little. Plain inversion makes water orange.
     */
    private fun nightFilter(): ColorMatrixColorFilter {
        val invert = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        // hue rotation by 180 degrees (luminance weights 0.213 / 0.715 / 0.072)
        val hue = ColorMatrix(
            floatArrayOf(
                -0.574f, 1.430f, 0.144f, 0f, 0f,
                0.426f, 0.430f, 0.144f, 0f, 0f,
                0.426f, 1.430f, -0.856f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val dim = ColorMatrix().apply { setScale(0.85f, 0.85f, 0.85f, 1f) }
        invert.postConcat(hue)
        invert.postConcat(dim)
        return ColorMatrixColorFilter(invert)
    }

    // ---------- Timer / panel ----------
    private fun setTimer(minutes: Int) {
        prefs.edit().putInt("timerMin", minutes).apply()
        if (MockLocationService.running) {
            MockLocationService.stopAtMs =
                if (minutes == 0) 0L else SystemClock.elapsedRealtime() + minutes * 60_000L
        }
    }

    private fun timerChipText(): String {
        val at = MockLocationService.stopAtMs
        if (MockLocationService.running && at > 0L) {
            val m = ((at - SystemClock.elapsedRealtime()) / 60_000L + 1).toInt()
            return "Timer: ${m}m left"
        }
        val pm = prefs.getInt("timerMin", 0)
        return if (pm == 0) "Timer: off" else "Timer: ${pm}m"
    }

    private fun applyPanel(expanded: Boolean) {
        val v = if (expanded) View.VISIBLE else View.GONE
        extraTop.visibility = v
        extraBottom.visibility = v
        btnMore.text = if (expanded) "Less" else "More"
        prefs.edit().putBoolean("panelOpen", expanded).apply()
    }

    private fun routeMeters(pts: List<GeoPoint>): Double {
        var total = 0.0
        val r = FloatArray(1)
        for (i in 0 until pts.size - 1) {
            Location.distanceBetween(
                pts[i].latitude, pts[i].longitude,
                pts[i + 1].latitude, pts[i + 1].longitude, r
            )
            total += r[0]
        }
        return total
    }

    // ---------- Stops ----------
    private fun updateStopChip() {
        chipStop.text = if (stops.isEmpty()) "Add stop" else "Stops: ${stops.size}"
    }

    private fun waitSec(): Int = prefs.getInt("stopWaitSec", 0)

    /** 0 = stay, 1 = switch off, 2 = come back the same way (older versions saved only stopOnArrival). */
    private fun arrivalMode(): Int =
        prefs.getInt("arrivalMode", if (prefs.getBoolean("stopOnArrival", false)) 1 else 0)

    private fun applyArrivalMode(mode: Int) {
        MockLocationService.stopOnArrival = mode == 1
        MockLocationService.returnTrip = mode == 2
    }

    private fun chooseOnArrival() {
        val options = arrayOf(
            "Stay at the destination (keep mocking)",
            "Switch mock location off (back to real location)",
            "Come back the same way, then stay"
        )
        AlertDialog.Builder(this)
            .setTitle("When a route ends")
            .setSingleChoiceItems(options, arrivalMode()) { d, i ->
                prefs.edit().putInt("arrivalMode", i).apply()
                applyArrivalMode(i)
                d.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseStopWait() {
        val secs = intArrayOf(0, 30, 60, 120, 300, 600)
        val labels = Array(secs.size) { Fmt.waitLabel(secs[it]) }
        AlertDialog.Builder(this)
            .setTitle("Wait at each stop")
            .setItems(labels) { _, i ->
                prefs.edit().putInt("stopWaitSec", secs[i]).apply()
                Toast.makeText(
                    this,
                    if (secs[i] == 0) "No waiting at stops" else "Waits ${labels[i]} at each stop",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addStop(quiet: Boolean = false) {
        val p = selected
        if (p == null) {
            Toast.makeText(this, "Tap the map to choose a spot first", Toast.LENGTH_SHORT).show()
            return
        }
        if (stops.size >= 8) {
            Toast.makeText(this, "Maximum 8 stops", Toast.LENGTH_SHORT).show()
            return
        }
        stops.add(p)
        saveStops()
        val m = Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setIcon(stopIcon(stops.size))
            setOnMarkerClickListener { _, _ -> true }
            position = p
        }
        map.overlays.add(m)
        stopMarkers.add(m)
        map.invalidate()
        updateStopChip()
        if (stops.size == 1 && !quiet) {
            Toast.makeText(
                this,
                "Stop added. Pick the next spot or the final pin, then Move. Long-press this chip to see or remove stops.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** List of stops in travel order: show one on the map, remove one, or clear them all. */
    private fun showStops() {
        if (stops.isEmpty()) {
            Toast.makeText(this, "No stops yet. Drop a pin and tap Add stop.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = Array(stops.size) { k ->
            val p = stops[k]
            val prev = if (k > 0) stops[k - 1] else null
            val gap = prev?.let {
                "  \u00B7  " + Fmt.dist(GeoMath.distance(LatLon(it.latitude, it.longitude), LatLon(p.latitude, p.longitude))) +
                    " from stop $k"
            } ?: ""
            String.format(java.util.Locale.US, "%d.  %.5f, %.5f", k + 1, p.latitude, p.longitude) + gap
        }
        AlertDialog.Builder(this)
            .setTitle("Stops (${stops.size}, in travel order)")
            .setItems(labels) { _, k ->
                AlertDialog.Builder(this)
                    .setTitle("Stop ${k + 1}")
                    .setItems(arrayOf("Show on map", "Remove this stop")) { _, which ->
                        if (which == 0) {
                            follow = false
                            map.controller.setCenter(stops[k])
                        } else {
                            removeStopAt(k)
                            Toast.makeText(this, "Stop ${k + 1} removed", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNeutralButton("Clear all") { _, _ ->
                clearStops()
                Toast.makeText(this, "Stops cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    /** Orange circle with the stop's number, so the map matches the stops list. */
    private fun stopIcon(n: Int): Drawable {
        val d = resources.displayMetrics.density
        val size = (26 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        c.drawCircle(r, r, r, paint)
        paint.color = Color.parseColor("#FB8C00")
        c.drawCircle(r, r, r - 2.5f * d, paint)
        paint.color = Color.WHITE
        paint.textSize = 13 * d
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        c.drawText(n.toString(), r, r - (paint.descent() + paint.ascent()) / 2, paint)
        return BitmapDrawable(resources, bmp)
    }

    private fun removeStopAt(k: Int) {
        if (k !in stops.indices) return
        stops.removeAt(k)
        saveStops()
        if (k in stopMarkers.indices) map.overlays.remove(stopMarkers.removeAt(k))
        stopMarkers.forEachIndexed { i, m -> m.setIcon(stopIcon(i + 1)) } // renumber
        updateStopChip()
        map.invalidate()
    }

    private fun saveStops() {
        val arr = JSONArray()
        stops.forEach { arr.put(JSONObject().put("lat", it.latitude).put("lon", it.longitude)) }
        prefs.edit().putString("stops", arr.toString()).apply()
    }

    /** Stops planned before the app was closed come back (markers included). */
    private fun restoreStops() {
        val saved = try {
            val arr = JSONArray(prefs.getString("stops", "[]"))
            List(arr.length()) { GeoPoint(arr.getJSONObject(it).getDouble("lat"), arr.getJSONObject(it).getDouble("lon")) }
        } catch (e: Exception) {
            emptyList()
        }
        if (saved.isEmpty()) return
        val keepSelected = selected
        for (p in saved.take(8)) {
            selected = p
            addStop(quiet = true)
        }
        selected = keepSelected
        keepSelected?.let { showPinText(it) }
    }

    private fun clearStops() {
        stopMarkers.forEach { map.overlays.remove(it) }
        stopMarkers.clear()
        stops.clear()
        saveStops()
        updateStopChip()
        map.invalidate()
    }

    // ---------- Last crash ----------
    private fun showLastCrash() {
        val crash = prefs.getString("lastCrash", null) ?: return
        prefs.edit().remove("lastCrash").apply()
        val tv = TextView(this).apply {
            text = crash
            textSize = 11f
            setPadding(32, 16, 32, 16)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("Mock Loc crashed last time")
            .setView(scroll)
            .setPositiveButton("Copy") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("crash", crash))
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Dismiss", null)
            .show()
    }

    /** Greys out the part of the route that has been travelled (one-way trips only, not Loop). */
    private fun updatePassed(moving: Boolean, here: GeoPoint) {
        val line = passedLine ?: return
        if (!moving || previewing || routePts.isEmpty() ||
            MockLocationService.loop || MockLocationService.routeReversed
        ) return
        val idx = MockLocationService.routeIdx.coerceIn(0, routePts.size)
        if (idx == passedIdx && !MockLocationService.moving) return
        passedIdx = idx
        line.setPoints(routePts.subList(0, idx) + here)
        map.invalidate()
    }

    private fun clearRoute() {
        routeLine?.let { map.overlays.remove(it) }
        routeLine = null
        passedLine?.let { map.overlays.remove(it) }
        passedLine = null
        routePts = emptyList()
        passedIdx = -1
        sawMoving = false
        previewing = false
    }

    /** Zooms so the whole route is on screen. */
    private fun fitTo(pts: List<GeoPoint>) {
        try {
            val box = BoundingBox.fromGeoPoints(pts)
            if (box.latitudeSpan < 1e-5 && box.longitudeSpan < 1e-5) {
                map.controller.setCenter(pts[0])
                return
            }
            // no animation: sliding across the map would download tiles nobody looks at
            map.zoomToBoundingBox(box.increaseByScale(1.25f), false)
        } catch (_: Exception) {
            map.controller.setCenter(pts[0])
        }
    }

    private fun drawRoute(points: List<GeoPoint>) {
        clearRoute()
        val line = Polyline().apply {
            setPoints(points)
            outlinePaint.color = Color.parseColor("#E61E88E5")
            outlinePaint.strokeWidth = 6f * resources.displayMetrics.density
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.strokeJoin = Paint.Join.ROUND
        }
        routeLine = line
        routePts = points
        val passed = Polyline().apply {
            outlinePaint.color = Color.parseColor("#B39E9E9E")
            outlinePaint.strokeWidth = 6f * resources.displayMetrics.density
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.strokeJoin = Paint.Join.ROUND
        }
        passedLine = passed
        // index 0 is the tap handler; keep the route under the markers, travelled part on top of it
        map.overlays.add(1.coerceAtMost(map.overlays.size), line)
        map.overlays.add(2.coerceAtMost(map.overlays.size), passed)
        map.invalidate()
    }

    // ---------- Map selection ----------
    private fun select(p: GeoPoint) {
        selected = p
        if (marker == null) {
            marker = Marker(map).apply {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setIcon(ContextCompat.getDrawable(this@MainActivity, R.drawable.ic_pin_drop))
                setOnMarkerClickListener { _, _ -> true }
            }
            map.overlays.add(marker)
        }
        marker!!.position = p
        map.invalidate()
        showPinText(p)
        prefs.edit()
            .putString("lat", p.latitude.toString())
            .putString("lon", p.longitude.toString())
            .apply()
    }

    private fun showPinText(p: GeoPoint) {
        selectedText.text = if (prefs.getBoolean("pinDms", false)) {
            "Pin: " + Fmt.dms(p.latitude, p.longitude)
        } else {
            "Pin: " + String.format(java.util.Locale.US, "%.6f, %.6f", p.latitude, p.longitude)
        }
    }

    private fun goTo(p: GeoPoint, name: String? = null) {
        // Jump straight there: zooming first at the OLD spot and then sliding across the map
        // downloads tiles for places you never look at.
        map.controller.setCenter(p)
        map.controller.setZoom(15.0)
        select(p)
        addRecent(Place(name ?: "%.5f, %.5f".format(p.latitude, p.longitude), p.latitude, p.longitude))
    }

    private var searching = false // one request at a time (Nominatim allows about 1 per second)

    private fun doSearch() {
        val q = searchBox.text.toString().trim()
        if (q.isEmpty()) return
        Coords.parse(q)?.let {
            goTo(GeoPoint(it.lat, it.lon))
            return
        }
        if (searching) return
        searching = true
        btnSearch.isEnabled = false
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(searchBox.windowToken, 0)

        // prefer places near what's on screen (only when zoomed in enough for that to mean something)
        val viewbox = try {
            if (map.getZoomLevelDouble() >= 8.0) {
                val b = map.boundingBox
                String.format(
                    java.util.Locale.US, "%.5f,%.5f,%.5f,%.5f",
                    b.lonWest, b.latNorth, b.lonEast, b.latSouth
                )
            } else null
        } catch (e: Exception) {
            null
        }
        val center = try {
            map.mapCenter.let { LatLon(it.latitude, it.longitude) }
        } catch (e: Exception) {
            null
        }
        Thread {
            val places = OsmApi.search(q, ua, viewbox)
            runOnUiThread {
                searching = false
                btnSearch.isEnabled = true
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    places == null ->
                        Toast.makeText(this, "Search failed. Check your internet.", Toast.LENGTH_SHORT).show()
                    places.isEmpty() ->
                        Toast.makeText(this, "Place not found", Toast.LENGTH_SHORT).show()
                    places.size == 1 -> goTo(GeoPoint(places[0].lat, places[0].lon), places[0].name)
                    else -> AlertDialog.Builder(this)
                        .setTitle("Choose a result")
                        .setItems(Array(places.size) { k ->
                            val d = center?.let { GeoMath.distance(it, LatLon(places[k].lat, places[k].lon)) }
                            if (d == null) places[k].name else "${places[k].name}  \u00B7  ${Fmt.dist(d)} away"
                        }) { _, i ->
                            goTo(GeoPoint(places[i].lat, places[i].lon), places[i].name)
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
        }.start()
    }

    // ---------- Menu, GPX import, recents ----------
    private fun showMenu() {
        val keepOn = prefs.getBoolean("keepOn", false)
        // routes first, then places, then settings
        val items = listOf<Pair<String, () -> Unit>>(
            "Preview route to pin" to { previewRoute() },
            "Repeat last route" to { repeatLastRoute() },
            "Saved routes" to { showSavedRoutes() },
            "Wander around pin" to { wanderAroundPin() },
            "Import GPX / KML route" to { gpxPicker.launch(arrayOf("*/*")) },
            "Wait at each stop: ${Fmt.waitLabel(waitSec())}" to { chooseStopWait() },
            "On arrival: " + arrayOf("stay there", "switch off", "come back")[arrivalMode().coerceIn(0, 2)] to {
                chooseOnArrival()
            },
            "Recent places" to { showRecents() },
            "Share pin" to {
                val p = selected
                if (p == null) Toast.makeText(this, "Drop a pin first", Toast.LENGTH_SHORT).show()
                else sharePlace(p)
            },
            "Export favorites" to { exportFavsStart() },
            "Import favorites (backup, Google, GPX, KML)" to { favImporter.launch(arrayOf("*/*")) },
            "Map style: ${MAP_STYLES[prefs.getInt("mapStyle", 0).coerceIn(0, MAP_STYLES.size - 1)]}" to {
                chooseMapStyle()
            },
            (if (keepOn) "Keep screen on while mocking: ON" else "Keep screen on while mocking: off") to {
                prefs.edit().putBoolean("keepOn", !keepOn).apply()
                applyKeepOn()
                Toast.makeText(
                    this,
                    if (!keepOn) "Screen stays on while mocking" else "Screen can turn off again",
                    Toast.LENGTH_SHORT
                ).show()
            },
            "Setup check" to { showSetupCheck() },
            "About" to { showAbout() }
        )
        AlertDialog.Builder(this)
            .setTitle("Menu")
            .setItems(Array(items.size) { items[it].first }) { _, i -> items[i].second() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle("Mock Loc $appVersion")
            .setMessage(
                "Mock location with an OpenStreetMap picker.\n\n" +
                    "Map data \u00A9 OpenStreetMap contributors.\n" +
                    "Source: github.com/mayankk-prog/MockLoc-"
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private var keepOnApplied = false

    /** Keeps the screen awake while mocking, if that is switched on in the menu. */
    private fun applyKeepOn() {
        val want = prefs.getBoolean("keepOn", false) && MockLocationService.running
        if (want == keepOnApplied) return
        keepOnApplied = want
        if (want) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Long-press on the map: what to do with this spot. */
    private fun placeActions(p: GeoPoint) {
        val running = MockLocationService.running
        val items = listOf<Pair<String, () -> Unit>>(
            "Move here (along roads)" to { onMoveClicked() },
            (if (running) "Jump here now" else "Start mocking here") to { onStartClicked() },
            "Add as a stop" to { addStop() },
            "Save as favorite" to { saveFavorite() },
            "Share this place" to { sharePlace(p) },
            "Copy coordinates" to { copyCoords(p) }
        )
        AlertDialog.Builder(this)
            .setTitle(String.format(java.util.Locale.US, "%.5f, %.5f", p.latitude, p.longitude))
            .setItems(Array(items.size) { items[it].first }) { _, i -> items[i].second() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun copyCoords(p: GeoPoint) {
        val text = String.format(java.util.Locale.US, "%.6f, %.6f", p.latitude, p.longitude)
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("coordinates", text))
        Toast.makeText(this, "Coordinates copied: $text", Toast.LENGTH_SHORT).show()
    }

    private fun loadRecents(): List<Place> = try {
        val arr = JSONArray(prefs.getString("recents", "[]"))
        List(arr.length()) {
            val o = arr.getJSONObject(it)
            Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun addRecent(p: Place) {
        val arr = JSONArray()
        Recents.add(loadRecents(), p).forEach {
            arr.put(JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon))
        }
        prefs.edit().putString("recents", arr.toString()).apply()
    }

    private fun showRecents() {
        val list = loadRecents()
        if (list.isEmpty()) {
            Toast.makeText(this, "No recent places yet", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Recent places")
            .setItems(Array(list.size) { list[it].name.take(80) }) { _, i ->
                goTo(GeoPoint(list[i].lat, list[i].lon), list[i].name)
            }
            .setNeutralButton("Clear") { _, _ -> prefs.edit().remove("recents").apply() }
            .setNegativeButton("Close", null)
            .show()
    }

    /** Reads a GPX file the user picked and walks along its track. */
    private fun importGpx(uri: Uri) {
        Toast.makeText(this, "Reading GPX file...", Toast.LENGTH_SHORT).show()
        Thread {
            val pts: List<LatLon>? = try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { r ->
                    Gpx.readCapped(r)?.let { if (Kml.looksLikeKml(it)) Kml.parse(it) else Gpx.parse(it) }
                }
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    pts == null -> Toast.makeText(
                        this, "Could not read that file (needs a GPX or KML file under about 8 MB)",
                        Toast.LENGTH_LONG
                    ).show()
                    pts.size < 2 -> Toast.makeText(
                        this, "No track or route found in that file", Toast.LENGTH_LONG
                    ).show()
                    else -> followTrack(thin(pts, 3000).map { GeoPoint(it.lat, it.lon) })
                }
            }
        }.start()
    }

    /** Starts at the first point of [track] (or walks to it from here if already running). */
    private fun followTrack(track: List<GeoPoint>) {
        select(track.last())
        if (MockLocationService.running) {
            // keep the track's own first point: walk from here to it, then along the track
            val here = GeoPoint(MockLocationService.curLat, MockLocationService.curLon)
            runRoute(listOf(here) + track, IntArray(0))
        } else {
            runRoute(track, IntArray(0))
        }
    }

    /**
     * Walks [full] with waits at the route indices in [waits]. If mocking is off it starts at the
     * first point; if it is on, the first point is replaced by where the mock location is now.
     */
    private fun runRoute(full: List<GeoPoint>, waits: IntArray) {
        if (full.size < 2) return
        if (chipJoy.isChecked) chipJoy.isChecked = false
        if (!MockLocationService.running) {
            if (!hasFineLocation()) {
                Toast.makeText(
                    this,
                    "Tap Start here once first (it asks for location permission), then try again",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            startMock(full[0].latitude, full[0].longitude)
            ui.postDelayed({ if (MockLocationService.running) beginRoute(full, waits) }, 900)
            return
        }
        val here = GeoPoint(MockLocationService.curLat, MockLocationService.curLon)
        beginRoute(listOf(here) + full.drop(1), waits)
    }

    // ---------- Setup check ----------
    /** The four things that make mocking work reliably, each with a one-tap fix. */
    private fun showSetupCheck() {
        val mockOk = MockLocationService.running || MockLocationService.isMockAllowed(this)
        val locOk = hasFineLocation()
        val notifOk = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val battOk = try {
            (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)
        } catch (e: Exception) {
            false
        }
        fun mark(ok: Boolean) = if (ok) "\u2705 " else "\u274C "
        val items = arrayOf(
            mark(mockOk) + "Selected as mock location app" + if (mockOk) "" else " (tap to fix)",
            mark(locOk) + "Location permission" + if (locOk) "" else " (tap to allow)",
            mark(notifOk) + "Notifications (Stop button, live status)" + if (notifOk) "" else " (tap to allow)",
            mark(battOk) + "Battery: Unrestricted, so it keeps running" + if (battOk) "" else " (tap to fix)"
        )
        val allOk = mockOk && locOk && notifOk && battOk
        AlertDialog.Builder(this)
            .setTitle(if (allOk) "Setup check: all good" else "Setup check")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> if (!mockOk) openDevOptions()
                    1 -> if (!locOk) permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                    2 -> if (!notifOk) openAppSettings(true)
                    3 -> if (!battOk) {
                        Toast.makeText(this, "Battery > Unrestricted", Toast.LENGTH_LONG).show()
                        openAppSettings(false)
                    }
                }
            }
            .setPositiveButton("OK", null)
            .show()
    }

    private fun openAppSettings(notifications: Boolean) {
        try {
            val i = if (notifications && Build.VERSION.SDK_INT >= 26) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            }
            startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(this, "Open Settings > Apps > Mock Loc", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- Wander ----------
    /** Walks a random loop of real roads/paths around the pin and keeps going (Loop on). */
    private fun wanderAroundPin() {
        val c = selected
        if (c == null) {
            Toast.makeText(this, "Drop a pin first: the walk goes round it", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = arrayOf("200 m", "500 m", "1 km", "3 km")
        val radii = doubleArrayOf(200.0, 500.0, 1000.0, 3000.0)
        AlertDialog.Builder(this)
            .setTitle("Wander how far from the pin?")
            .setItems(labels) { _, i -> startWander(c, radii[i]) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startWander(center: GeoPoint, radiusM: Double) {
        val around = Wander.points(LatLon(center.latitude, center.longitude), radiusM, 8)
            .map { GeoPoint(it.lat, it.lon) }
        val circuit = around + around[0] // back to where it began, so looping is seamless
        val kmh = prefs.getFloat("speedKmhF", 5f)
        Toast.makeText(this, "Finding a wander route...", Toast.LENGTH_SHORT).show()
        Thread {
            val route = OsmApi.route(circuit, kmh, ua) ?: circuit
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                clearStops()
                if (!chipLoop.isChecked) chipLoop.isChecked = true // keeps wandering until you press Stop
                runRoute(route, IntArray(0))
                Toast.makeText(
                    this,
                    "Wandering around the pin. Press Stop or turn Loop off to end it.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    // ---------- What's new ----------
    /**
     * Shown once after an update that brings these notes (not on a fresh install).
     * Change WHATS_NEW_ID together with the text when there is something new to tell.
     */
    private fun showWhatsNew() {
        val seen = prefs.getString("seenNotes", null)
        val usedBefore = seen != null || prefs.contains("lat") || prefs.contains("speedKmhF")
        prefs.edit().putString("seenNotes", WHATS_NEW_ID).apply()
        if (!usedBefore || seen == WHATS_NEW_ID) return
        if (prefs.getString("lastCrash", null) != null) return // the crash report is more important
        AlertDialog.Builder(this)
            .setTitle("What's new in Mock Loc $appVersion")
            .setMessage(
                "\u2022 Fresh look: floating search, rounded panel, direction arrow while moving\n" +
                    "\u2022 Share a place from Google Maps, WhatsApp or any app to Mock Loc to drop the pin there\n" +
                    "\u2022 Menu: Preview route, Repeat last route, Saved routes (export as GPX), Wander around pin, Share pin, KML import\n" +
                    "\u2022 Tap the speed to type an exact km/h; long-press Walk/Jog/Bike/Car to set your own\n" +
                    "\u2022 Travelled part of the route turns grey; stops are numbered\n" +
                    "\u2022 Wait at each stop (Menu), included in Arrive-in time\n" +
                    "\u2022 Favorites: long-press for Add as stop, Share, Rename; backup to a file\n" +
                    "\u2022 Long-press the app icon: Stop or Repeat route\n" +
                    "\u2022 Menu > Setup check: see and fix what stops mocking from working\n" +
                    "\u2022 Search finds places near the map first, and reads Google's 28\u00B036'50\"N 77\u00B012'32\"E format\n" +
                    "\u2022 Map style (Menu): Standard, Topographic or Humanitarian"
            )
            .setPositiveButton("OK", null)
            .show()
    }

    // ---------- Last route (repeat) ----------
    private val lastRouteFile by lazy { File(filesDir, "last_route.json") }
    private val routesDir by lazy { File(filesDir, "routes").apply { mkdirs() } }

    private fun routeJson(name: String?, full: List<GeoPoint>, waits: IntArray): JSONObject {
        val lat = JSONArray()
        val lon = JSONArray()
        full.forEach {
            lat.put(it.latitude)
            lon.put(it.longitude)
        }
        val w = JSONArray()
        waits.forEach { w.put(it) }
        val o = JSONObject().put("lat", lat).put("lon", lon).put("waits", w)
        if (name != null) o.put("name", name)
        return o
    }

    /** Route points and stop indices from a saved route; null if the file is damaged. */
    private fun parseRoute(o: JSONObject): Pair<List<GeoPoint>, IntArray>? = try {
        val lat = o.getJSONArray("lat")
        val lon = o.getJSONArray("lon")
        val full = List(minOf(lat.length(), lon.length())) { GeoPoint(lat.getDouble(it), lon.getDouble(it)) }
        val w = o.optJSONArray("waits") ?: JSONArray()
        if (full.size < 2) null else Pair(full, IntArray(w.length()) { w.getInt(it) })
    } catch (e: Exception) {
        null
    }

    private fun saveLastRoute(full: List<GeoPoint>, waits: IntArray) {
        try {
            lastRouteFile.writeText(routeJson(null, full, waits).toString())
        } catch (_: Exception) {
        }
    }

    private fun readLastRoute(): Pair<List<GeoPoint>, IntArray>? = try {
        parseRoute(JSONObject(lastRouteFile.readText()))
    } catch (e: Exception) {
        null
    }

    /** Walks a stored route: from its start if mocking is off, otherwise from here to its start first. */
    private fun walkRoute(full: List<GeoPoint>, waits: IntArray) {
        clearStops()
        select(full.last())
        if (MockLocationService.running) {
            // walk from here to the route's start first; stop positions move one place along
            val here = GeoPoint(MockLocationService.curLat, MockLocationService.curLon)
            runRoute(listOf(here) + full, IntArray(waits.size) { waits[it] + 1 })
        } else {
            runRoute(full, waits)
        }
    }

    private fun repeatLastRoute() {
        val r = readLastRoute()
        if (r == null) {
            Toast.makeText(this, "No route yet. Use Move to pin or Import GPX first.", Toast.LENGTH_LONG).show()
            return
        }
        walkRoute(r.first, r.second)
    }

    // ---------- Saved routes ----------
    private class SavedRoute(val file: File, val name: String, val full: List<GeoPoint>, val waits: IntArray)

    private fun loadSavedRoutes(): List<SavedRoute> =
        (routesDir.listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".json") }
            .sortedByDescending { it.lastModified() }
            .mapNotNull { f ->
                try {
                    val o = JSONObject(f.readText())
                    parseRoute(o)?.let { SavedRoute(f, o.optString("name", "Route"), it.first, it.second) }
                } catch (e: Exception) {
                    null
                }
            }

    private fun showSavedRoutes() {
        val list = loadSavedRoutes()
        val labels = arrayOf("+ Save the last route") +
            list.map { "${it.name}  \u00B7  ${Fmt.dist(routeMeters(it.full))}" }
        val dlg = AlertDialog.Builder(this)
            .setTitle(if (list.isEmpty()) "Saved routes" else "Saved routes (long-press for more)")
            .setItems(labels) { _, i -> if (i == 0) saveLastRouteAs() else walkRoute(list[i - 1].full, list[i - 1].waits) }
            .setNegativeButton("Close", null)
            .create()
        dlg.show()
        dlg.listView.setOnItemLongClickListener { _, _, pos, _ ->
            if (pos == 0) return@setOnItemLongClickListener false
            savedRouteOptions(list[pos - 1], dlg)
            true
        }
    }

    private fun saveLastRouteAs() {
        val r = readLastRoute()
        if (r == null) {
            Toast.makeText(this, "No route yet. Walk one first (Move to pin, preview or GPX).", Toast.LENGTH_LONG).show()
            return
        }
        val input = EditText(this).apply {
            hint = "Name (e.g. Morning walk)"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Save route (${Fmt.dist(routeMeters(r.first))})")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "Route" }.take(60)
                try {
                    File(routesDir, "r${System.currentTimeMillis()}.json")
                        .writeText(routeJson(name, r.first, r.second).toString())
                    Toast.makeText(this, "Saved \"$name\"", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Could not save the route", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun savedRouteOptions(r: SavedRoute, list: AlertDialog) {
        AlertDialog.Builder(this)
            .setTitle(r.name)
            .setItems(arrayOf("Walk it", "Preview", "Rename", "Export as GPX file", "Delete")) { _, which ->
                when (which) {
                    0 -> {
                        list.dismiss()
                        walkRoute(r.full, r.waits)
                    }
                    1 -> {
                        list.dismiss()
                        drawRoute(r.full)
                        previewing = true
                        follow = false
                        fitTo(r.full)
                        showPreview(r.full, r.waits, r.name, null) { walkRoute(r.full, r.waits) }
                    }
                    2 -> {
                        val input = EditText(this).apply {
                            setText(r.name)
                            setSingleLine()
                            setSelection(text.length)
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Rename")
                            .setView(input)
                            .setPositiveButton("Save") { _, _ ->
                                try {
                                    val o = JSONObject(r.file.readText())
                                    o.put("name", input.text.toString().trim().ifEmpty { "Route" }.take(60))
                                    r.file.writeText(o.toString())
                                } catch (_: Exception) {
                                }
                                list.dismiss()
                                showSavedRoutes()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                    3 -> {
                        pendingGpx = Gpx.write(r.name, r.full.map { LatLon(it.latitude, it.longitude) })
                        gpxExporter.launch(Gpx.fileName(r.name))
                    }
                    4 -> AlertDialog.Builder(this)
                        .setTitle("Delete \"${r.name}\"?")
                        .setPositiveButton("Delete") { _, _ ->
                            r.file.delete()
                            list.dismiss()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun writeExport(uri: Uri, text: String, done: String) {
        try {
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(text) }
                ?: throw IllegalStateException("no stream")
            Toast.makeText(this, done, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Favorites ----------
    private fun loadFavs(): JSONArray =
        try { JSONArray(prefs.getString("favs", "[]")) } catch (e: Exception) { JSONArray() }

    private fun saveFavorite() {
        val p = selected
        if (p == null) {
            Toast.makeText(this, "Choose a location on the map first", Toast.LENGTH_SHORT).show()
            return
        }
        val input = EditText(this).apply {
            hint = "Name (e.g. Home, Office)"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Save this pin")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "Pin" }
                val arr = loadFavs()
                arr.put(
                    JSONObject().put("name", name)
                        .put("lat", p.latitude).put("lon", p.longitude)
                )
                prefs.edit().putString("favs", arr.toString()).apply()
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showFavorites() {
        val arr = loadFavs()
        if (arr.length() == 0) {
            Toast.makeText(this, "No favorites yet. Use Save pin.", Toast.LENGTH_SHORT).show()
            return
        }
        val names = Array(arr.length()) { arr.getJSONObject(it).getString("name") }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Favorites (tap = go, long-press = more)")
            .setItems(names) { _, i ->
                val o = arr.getJSONObject(i)
                goTo(GeoPoint(o.getDouble("lat"), o.getDouble("lon")), o.getString("name"))
            }
            .setNegativeButton("Close", null)
            .create()
        dlg.show()
        dlg.listView.setOnItemLongClickListener { _, _, pos, _ ->
            val o = arr.getJSONObject(pos)
            val p = GeoPoint(o.getDouble("lat"), o.getDouble("lon"))
            AlertDialog.Builder(this)
                .setTitle(names[pos])
                .setItems(arrayOf("Go here", "Add as stop", "Share", "Rename", "Delete")) { _, which ->
                    when (which) {
                        0 -> {
                            goTo(p, names[pos])
                            dlg.dismiss()
                        }
                        1 -> {
                            select(p)
                            addStop()
                            dlg.dismiss()
                        }
                        2 -> sharePlace(p, names[pos])
                        3 -> renameFavorite(arr, pos, dlg)
                        4 -> AlertDialog.Builder(this)
                            .setTitle("Delete \"${names[pos]}\"?")
                            .setPositiveButton("Delete") { _, _ ->
                                val keep = JSONArray()
                                for (k in 0 until arr.length()) if (k != pos) keep.put(arr.getJSONObject(k))
                                prefs.edit().putString("favs", keep.toString()).apply()
                                dlg.dismiss()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }
    }

    private fun renameFavorite(arr: JSONArray, pos: Int, list: AlertDialog) {
        val o = arr.getJSONObject(pos)
        val input = EditText(this).apply {
            setText(o.optString("name"))
            setSingleLine()
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Rename")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "Pin" }.take(80)
                o.put("name", name)
                prefs.edit().putString("favs", arr.toString()).apply()
                list.dismiss()
                showFavorites() // reopen with the new name
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Sends a place to another app (WhatsApp, Maps...) as coordinates plus an OpenStreetMap link. */
    private fun sharePlace(p: GeoPoint, name: String? = null) {
        val c = String.format(java.util.Locale.US, "%.6f, %.6f", p.latitude, p.longitude)
        val link = String.format(
            java.util.Locale.US,
            "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=17/%.6f/%.6f",
            p.latitude, p.longitude, p.latitude, p.longitude
        )
        val text = listOfNotNull(name, c, link).joinToString("\n")
        try {
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                    "Share place"
                )
            )
        } catch (e: Exception) {
            Toast.makeText(this, "No app to share with", Toast.LENGTH_SHORT).show()
        }
    }

    private fun favPlaces(): List<Place> {
        val arr = loadFavs()
        val out = ArrayList<Place>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            try {
                out.add(Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon")))
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun exportFavsStart() {
        if (loadFavs().length() == 0) {
            Toast.makeText(this, "No favorites to export yet", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Export favorites as")
            .setItems(
                arrayOf(
                    "Mock Loc backup (.json) \u2013 to restore later",
                    "GPX waypoints (.gpx) \u2013 for OsmAnd, Google My Maps..."
                )
            ) { _, i ->
                if (i == 0) {
                    favExporter.launch("mockloc-favorites.json")
                } else {
                    pendingGpx = PlaceFiles.writeGpx(favPlaces())
                    gpxExporter.launch("mockloc-favorites.gpx")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun exportFavs(uri: Uri) {
        try {
            val body = JSONObject()
                .put("app", "MockLoc")
                .put("version", 1)
                .put("favorites", loadFavs())
                .toString(2)
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(body) }
                ?: throw IllegalStateException("no stream")
            Toast.makeText(this, "Exported ${loadFavs().length()} favorites", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Places from: a Mock Loc backup, a plain JSON list of {name, lat, lon}, Google Takeout
     * "Saved Places.json" (GeoJSON), or GPX / KML files with named places. Null if none found.
     */
    private fun parsePlacesFile(t: String): List<Place>? {
        if (t.startsWith("<")) return PlaceFiles.parse(t).ifEmpty { null }
        val root: Any = if (t.startsWith("[")) JSONArray(t) else JSONObject(t)
        val out = ArrayList<Place>()
        if (root is JSONObject && root.has("features")) {
            // GeoJSON, e.g. Google Takeout > Maps (your places) > Saved Places.json
            val feats = root.getJSONArray("features")
            for (i in 0 until feats.length()) {
                val f = feats.optJSONObject(i) ?: continue
                val props = f.optJSONObject("properties") ?: JSONObject()
                val loc = props.optJSONObject("location") ?: props.optJSONObject("Location")
                val name = listOf(
                    props.optString("Title"), props.optString("name"),
                    loc?.optString("name"), loc?.optString("Business Name"), loc?.optString("address"),
                    loc?.optString("Address")
                ).firstOrNull { !it.isNullOrBlank() } ?: "Pin"
                var p: LatLon? = null
                val c = f.optJSONObject("geometry")?.optJSONArray("coordinates")
                if (c != null && c.length() >= 2) {
                    val lon = c.optDouble(0, Double.NaN)
                    val lat = c.optDouble(1, Double.NaN)
                    if (!lat.isNaN() && !lon.isNaN() && !(lat == 0.0 && lon == 0.0)) p = LatLon(lat, lon)
                }
                if (p == null) { // some exports only have the position inside the Google Maps link
                    val url = props.optString("google_maps_url").ifEmpty { props.optString("Google Maps URL") }
                    p = Links.find(url)
                }
                if (p != null) out.add(Place(name.trim().take(80), p.lat, p.lon))
            }
        } else {
            val arr = if (root is JSONArray) root else (root as JSONObject).getJSONArray("favorites")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", Double.NaN)
                val lon = o.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue
                out.add(Place(o.optString("name", "Pin").trim().ifEmpty { "Pin" }.take(80), lat, lon))
            }
        }
        return out.ifEmpty { null }
    }

    /** Accepts a file from Export favorites (or a plain JSON list of {name, lat, lon}) and adds new places. */
    private fun importFavs(uri: Uri) {
        val incoming: List<Place>? = try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                Gpx.readCapped(it, 2_000_000)
            }
            if (text == null) null else parsePlacesFile(text.trim())
        } catch (e: Exception) {
            null
        }
        if (incoming == null) {
            Toast.makeText(
                this,
                "No places found. Use a Mock Loc backup, Google Takeout Saved Places, or a GPX / KML file.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val before = favPlaces()
        val merged = Favs.merge(before, incoming)
        val arr = JSONArray()
        merged.forEach { arr.put(JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon)) }
        prefs.edit().putString("favs", arr.toString()).apply()
        val added = merged.size - before.size
        Toast.makeText(
            this,
            if (added == 0) "Nothing new: all those favorites are already saved" else "Added $added favorites",
            Toast.LENGTH_SHORT
        ).show()
    }

    // ---------- Start / Move ----------
    private fun onStartClicked() {
        val p = selected
        if (p == null) {
            Toast.makeText(this, "Tap the map to choose a location first", Toast.LENGTH_LONG).show()
            return
        }

        val needed = mutableListOf<String>()
        if (!hasFineLocation()) needed += Manifest.permission.ACCESS_FINE_LOCATION
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) needed += Manifest.permission.POST_NOTIFICATIONS

        if (needed.isNotEmpty()) {
            pending = p
            permLauncher.launch(needed.toTypedArray())
        } else {
            startMock(p.latitude, p.longitude)
        }
    }

    /** The phone's last known real position (only while not mocking, so it isn't our own fake one). */
    @Suppress("MissingPermission")
    private fun realLocation(): GeoPoint? {
        if (MockLocationService.running || !hasFineLocation()) return null
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        val fixes = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { name ->
                try {
                    lm.getLastKnownLocation(name)
                } catch (e: Exception) {
                    null
                }
            }
        // the most recent fix wins
        return fixes.maxByOrNull { it.time }?.let { GeoPoint(it.latitude, it.longitude) }
    }

    /** Where to begin when Move is tapped before Start: last known real/mock position, else last mock spot. */
    @Suppress("MissingPermission")
    private fun startPoint(): GeoPoint? {
        if (hasFineLocation()) {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            for (name in listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )) {
                try {
                    lm.getLastKnownLocation(name)?.let { return GeoPoint(it.latitude, it.longitude) }
                } catch (_: Exception) {
                }
            }
        }
        val la = prefs.getString("lastMockLat", null)?.toDoubleOrNull()
        val lo = prefs.getString("lastMockLon", null)?.toDoubleOrNull()
        return if (la != null && lo != null) GeoPoint(la, lo) else null
    }

    private fun onMoveClicked() {
        val dest = selected
        if (dest == null) {
            Toast.makeText(this, "Tap the map to choose a destination first", Toast.LENGTH_LONG).show()
            return
        }
        if (!MockLocationService.running) {
            // Not started yet: begin at the last known position, then walk to the pin
            val begin = startPoint()
            if (begin == null || !hasFineLocation()) {
                Toast.makeText(
                    this,
                    "Tap Start here first (it asks for location permission), then Move to pin",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            startMock(begin.latitude, begin.longitude)
            ui.postDelayed({ if (MockLocationService.running) onMoveClicked() }, 900)
            return
        }
        if (chipJoy.isChecked) chipJoy.isChecked = false
        val from = GeoPoint(MockLocationService.curLat, MockLocationService.curLon)
        planRoute(from, dest) { full, waits -> beginRoute(full, waits) }
    }

    /**
     * Finds the road/path route from [from] through the stops to [dest] (straight line if routing fails)
     * and hands it to [done] with the route indices of the stops.
     */
    private fun planRoute(from: GeoPoint, dest: GeoPoint, done: (List<GeoPoint>, IntArray) -> Unit) {
        val stopList = stops.toList()
        val waypoints = listOf(from) + stopList + dest
        // Which kind of path to ask for (footpath / bike / road) follows the speed that will be used
        val straight = routeMeters(waypoints)
        val kmh = if (arriveMin > 0) (straight / (arriveMin * 60.0) * 3.6).toFloat()
        else prefs.getFloat("speedKmhF", 5f)
        Toast.makeText(this, "Finding route...", Toast.LENGTH_SHORT).show()

        Thread {
            val route = OsmApi.route(waypoints, kmh, ua)
            val full = listOf(from) + (route ?: waypoints.drop(1))
            val waits = RouteMath.stopIndices(
                full.map { LatLon(it.latitude, it.longitude) },
                stopList.map { LatLon(it.latitude, it.longitude) }
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (route == null) {
                    Toast.makeText(
                        this,
                        "Road route not available, using a straight line",
                        Toast.LENGTH_LONG
                    ).show()
                }
                done(full, waits)
            }
        }.start()
    }

    /** Speed (m/s) the trip will use: from "Arrive in" if set, otherwise the slider. */
    private fun tripSpeed(meters: Double, waits: Int): Float =
        if (arriveMin > 0) RouteMath.arriveSpeed(meters, arriveMin, waits, waitSec())
        else prefs.getFloat("speedKmhF", 5f) / 3.6f

    /** Shows the route to the pin (through any stops) with its length and time, then Go or Close. */
    private fun previewRoute() {
        val dest = selected
        if (dest == null) {
            Toast.makeText(this, "Tap the map to choose a destination first", Toast.LENGTH_LONG).show()
            return
        }
        val from = if (MockLocationService.running)
            GeoPoint(MockLocationService.curLat, MockLocationService.curLon)
        else startPoint()
        if (from == null) {
            Toast.makeText(
                this,
                "No starting point yet. Tap Start here first, then preview.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        planRoute(from, dest) { full, waits ->
            drawRoute(full)
            previewing = true
            follow = false
            fitTo(full)
            showPreview(
                full, waits, "Route preview",
                if (MockLocationService.running) null else "Starts from your last known position."
            ) { runRoute(full, waits) }
        }
    }

    /** The preview dialog: length, time and stops of [full] (already drawn on the map), then Go or Close. */
    private fun showPreview(full: List<GeoPoint>, waits: IntArray, title: String, note: String?, go: () -> Unit) {
        val meters = routeMeters(full)
        val ms = tripSpeed(meters, waits.size).coerceAtLeast(0.005f)
        val waitTotal = if (waitSec() > 0) waits.size * waitSec() else 0
        val mins = ((meters / ms + waitTotal) / 60.0).toInt()
        val msg = StringBuilder()
            .append("${Fmt.dist(meters)}, about ${Fmt.duration(mins)} at ${Fmt.kmh(ms * 3.6f)}")
        if (waits.isNotEmpty()) {
            msg.append("\n${waits.size} stop(s)")
            if (waitSec() > 0) msg.append(", waiting ${Fmt.waitLabel(waitSec())} at each")
        }
        if (note != null) msg.append("\n\n").append(note)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg.toString())
            .setPositiveButton("Go") { _, _ -> go() }
            .setNegativeButton("Close") { _, _ -> closePreview() }
            .setOnCancelListener { closePreview() }
            .show()
    }

    private fun closePreview() {
        if (previewing) {
            clearRoute()
            map.invalidate()
        }
    }

    /** Draws [full] (first point = where we are now) and tells the service to walk it. */
    private fun beginRoute(full: List<GeoPoint>, waits: IntArray = IntArray(0)) {
        drawRoute(full)
        saveLastRoute(full, waits)
        val meters = routeMeters(full)
        val wait = waitSec()
        if (arriveMin > 0) {
            // speed needed to cover the real route length (plus stop waits) in exactly the chosen time
            val ms = RouteMath.arriveSpeed(meters, arriveMin, waits.size, wait)
            MockLocationService.targetSpeedMs = ms
            speedOverride = true
            speedLabel.text = "~" + Fmt.kmh(ms * 3.6f)
        }
        val waitTotal = if (wait > 0) waits.size * wait else 0
        val mins = ((meters / MockLocationService.targetSpeedMs.coerceAtLeast(0.005f) + waitTotal) / 60.0).toInt()
        Toast.makeText(
            this,
            "Route ${Fmt.dist(meters)}, about ${Fmt.duration(mins)}",
            Toast.LENGTH_SHORT
        ).show()
        val lats = DoubleArray(full.size) { full[it].latitude }
        val lons = DoubleArray(full.size) { full[it].longitude }
        startService(
            Intent(this, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_MOVE)
                .putExtra(MockLocationService.EXTRA_ROUTE_LAT, lats)
                .putExtra(MockLocationService.EXTRA_ROUTE_LON, lons)
                .putExtra(MockLocationService.EXTRA_WAIT_IDX, waits)
                .putExtra(MockLocationService.EXTRA_WAIT_SEC, wait)
        )
        clearStops()
        follow = true
        if (map.getZoomLevelDouble() < 14.0) map.controller.setZoom(16.0)
        map.controller.setCenter(full[0])
        ui.postDelayed({ refreshLive() }, 400)
    }

    private fun startMock(lat: Double, lon: Double) {
        if (!MockLocationService.running && !MockLocationService.isMockAllowed(this)) {
            AlertDialog.Builder(this)
                .setTitle("Set mock location app")
                .setMessage(
                    "Go to Developer options > Select mock location app, and choose Mock Loc. " +
                        "Then come back and tap Start again."
                )
                .setPositiveButton("Open Developer options") { _, _ -> openDevOptions() }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        if (!MockLocationService.running) {
            val tm = prefs.getInt("timerMin", 0)
            MockLocationService.stopAtMs =
                if (tm == 0) 0L else SystemClock.elapsedRealtime() + tm * 60_000L
        }
        val i = Intent(this, MockLocationService::class.java)
            .setAction(MockLocationService.ACTION_START)
            .putExtra(MockLocationService.EXTRA_LAT, lat)
            .putExtra(MockLocationService.EXTRA_LON, lon)
        try {
            ContextCompat.startForegroundService(this, i)
        } catch (e: Exception) {
            // Android can refuse to start a location service (e.g. battery saver rules); don't crash
            Toast.makeText(
                this,
                "Android didn't allow Mock Loc to start: ${e.javaClass.simpleName}. Check Menu > Setup check.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        follow = false
        clearRoute()
        suppressArrivalUntil = SystemClock.uptimeMillis() + 2000
        status.text = "Starting..."
        ui.postDelayed({ refreshLive() }, 400)
        maybeAskBattery()
    }

    private fun maybeAskBattery() {
        if (prefs.getBoolean("batteryAsked", false)) return
        prefs.edit().putBoolean("batteryAsked", true).apply()
        AlertDialog.Builder(this)
            .setTitle("Keep it running")
            .setMessage(
                "For stable mocking, open App info > Battery and choose Unrestricted, " +
                    "so Android doesn't stop Mock Loc in the background."
            )
            .setPositiveButton("Open App info") { _, _ ->
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun hasFineLocation() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun openDevOptions() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Enable Developer options first: Settings > About phone > tap Build number 7 times",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
