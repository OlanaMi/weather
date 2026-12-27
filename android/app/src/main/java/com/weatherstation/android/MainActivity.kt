package com.weatherstation.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.weatherstation.core.AutoDimController
import com.weatherstation.core.FetchResult
import com.weatherstation.core.HistoryWindow
import com.weatherstation.core.WeatherClient
import com.weatherstation.core.WeatherSnapshot
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import com.weatherstation.render.diorama.DioramaRegistry
import java.util.concurrent.Executors

/**
 * Fullscreen desk-appliance Activity with palette-matched auto-hiding control bar,
 * TYPE_LIGHT smooth auto-dim, SharedPreferences snapshot cache, and LAN backend polling.
 */
class MainActivity : Activity(), SensorEventListener {

    private lateinit var stationView: WeatherStationView
    private lateinit var controlBar: LinearLayout
    private lateinit var sceneBtn: Button
    private lateinit var paletteBtn: Button
    private lateinit var dimBtn: Button
    private lateinit var detailsBtn: Button
    private lateinit var serverBtn: Button

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioPool = Executors.newFixedThreadPool(3)
    private val inFlightHistory = java.util.Collections.synchronizedSet(HashSet<HistoryWindow>())
    private var prefetchedOnce = false
    private val autoDimController = AutoDimController()
    private var sensorManager: SensorManager? = null
    private var lightSensor: Sensor? = null

    private var serverUrl: String = ""
    private var autoDimEnabled: Boolean = true
    private var lastGoodSnapMs: Long = 0L

    private val hideBarRunnable = Runnable { controlBar.visibility = View.GONE }
    private val dimStepRunnable = object : Runnable {
        override fun run() {
            if (!autoDimEnabled) return
            val b = autoDimController.step(SystemClock.elapsedRealtime())
            if (b != null) applyWindowBrightness(b)
            if (!autoDimController.isSettled()) mainHandler.postDelayed(this, DIM_STEP_MS)
        }
    }
    private val pollRunnable = object : Runnable {
        override fun run() {
            pollSnapshot()
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        serverUrl = prefs.getString(KEY_SERVER_URL, "") ?: ""
        autoDimEnabled = prefs.getBoolean(KEY_AUTO_DIM, true)
        val paletteId = prefs.getString(KEY_PALETTE, WeatherPalettes.WORKSHOP_DAY.id) ?: WeatherPalettes.WORKSHOP_DAY.id
        val sceneId = prefs.getString(KEY_SCENE, DioramaRegistry.ALL.first().id) ?: DioramaRegistry.ALL.first().id

        val root = FrameLayout(this)
        stationView = WeatherStationView(this).apply {
            palette = WeatherPalettes.byId(paletteId)
            scene = DioramaRegistry.byId(sceneId)
            onSkyTap = { toggleControlBar() }
            onModeChanged = { m ->
                if (m == WeatherStationView.Mode.DETAIL) {
                    mainHandler.removeCallbacks(hideBarRunnable)
                    controlBar.visibility = View.GONE
                }
            }
            onRequestHistory = { win -> fetchHistory(win) }
        }

        // Restore cached last-good snapshot for instant startup offline.
        prefs.getString(KEY_CACHED_SNAPSHOT, null)?.let { cachedJson ->
            runCatching { WeatherSnapshot.fromJson(cachedJson) }.getOrNull()?.let { snap ->
                stationView.snapshot = snap
            }
        }

        root.addView(
            stationView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        controlBar = buildControlBar()
        val barLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply {
            topMargin = dp(12)
        }
        root.addView(controlBar, barLp)
        applyControlBarTheme(stationView.palette)
        setContentView(root)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        stationView.startLoop()
        if (autoDimEnabled && lightSensor != null) {
            sensorManager?.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
        mainHandler.post(pollRunnable)
    }

    override fun onPause() {
        stationView.stopLoop()
        sensorManager?.unregisterListener(this)
        mainHandler.removeCallbacks(pollRunnable)
        mainHandler.removeCallbacks(dimStepRunnable)
        mainHandler.removeCallbacks(hideBarRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        ioPool.shutdownNow()
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!autoDimEnabled || event.sensor.type != Sensor.TYPE_LIGHT) return
        val lux = event.values.firstOrNull() ?: return
        val next = autoDimController.onLuxSample(lux, SystemClock.elapsedRealtime())
        if (next != null) applyWindowBrightness(next)
        if (!autoDimController.isSettled()) {
            mainHandler.removeCallbacks(dimStepRunnable)
            mainHandler.postDelayed(dimStepRunnable, DIM_STEP_MS)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun buildControlBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        sceneBtn = makeBarButton("Scene: ${stationView.scene.displayName}") {
            val idx = DioramaRegistry.ALL.indexOfFirst { it.id == stationView.scene.id }
            val next = DioramaRegistry.ALL[(idx + 1) % DioramaRegistry.ALL.size]
            stationView.scene = next
            sceneBtn.text = "Scene: ${next.displayName}"
            savePref(KEY_SCENE, next.id)
            resetHideTimer()
        }
        paletteBtn = makeBarButton("Theme: ${stationView.palette.displayName}") {
            val idx = WeatherPalettes.ALL.indexOfFirst { it.id == stationView.palette.id }
            val next = WeatherPalettes.ALL[(idx + 1) % WeatherPalettes.ALL.size]
            stationView.palette = next
            paletteBtn.text = "Theme: ${next.displayName}"
            applyControlBarTheme(next)
            savePref(KEY_PALETTE, next.id)
            resetHideTimer()
        }
        dimBtn = makeBarButton(if (autoDimEnabled) "Auto-Dim: ON" else "Auto-Dim: OFF") {
            autoDimEnabled = !autoDimEnabled
            dimBtn.text = if (autoDimEnabled) "Auto-Dim: ON" else "Auto-Dim: OFF"
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_DIM, autoDimEnabled).apply()
            if (autoDimEnabled) {
                autoDimController.reset()
                lightSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            } else {
                sensorManager?.unregisterListener(this)
                mainHandler.removeCallbacks(dimStepRunnable)
                applyWindowBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
            }
            resetHideTimer()
        }
        detailsBtn = makeBarButton("Details") {
            val next = if (stationView.mode == WeatherStationView.Mode.SPLIT) {
                WeatherStationView.Mode.DETAIL
            } else {
                WeatherStationView.Mode.SPLIT
            }
            stationView.setMode(next)
            controlBar.visibility = View.GONE
        }
        serverBtn = makeBarButton("Server") {
            controlBar.visibility = View.GONE
            promptServerUrl()
        }
        listOf(sceneBtn, paletteBtn, dimBtn, detailsBtn, serverBtn).forEach { btn ->
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
            bar.addView(btn, lp)
        }
        return bar
    }

    private fun makeBarButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setPadding(dp(10), dp(6), dp(10), dp(6))
        minHeight = 0
        minimumHeight = 0
        setOnClickListener { onClick() }
    }

    private fun applyControlBarTheme(p: WeatherPalette) {
        val trayBg = p.colorAt(WeatherPalettes.CARD_BG)
        val trayBorder = p.colorAt(WeatherPalettes.CARD_BORDER)
        val btnBg = p.colorAt(WeatherPalettes.STRUCT_DARK)
        val btnBorder = p.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val textCol = p.colorAt(WeatherPalettes.TEXT)
        controlBar.background = GradientDrawable().apply {
            setColor((0xE6 shl 24) or (trayBg and 0xFFFFFF))
            setStroke(dp(1), trayBorder)
            cornerRadius = dp(8).toFloat()
        }
        listOf(sceneBtn, paletteBtn, dimBtn, detailsBtn, serverBtn).forEach { btn ->
            btn.setTextColor(textCol)
            btn.background = GradientDrawable().apply {
                setColor(btnBg)
                setStroke(dp(1), btnBorder)
                cornerRadius = dp(6).toFloat()
            }
        }
    }

    private fun toggleControlBar() {
        if (stationView.mode != WeatherStationView.Mode.SPLIT) {
            mainHandler.removeCallbacks(hideBarRunnable)
            controlBar.visibility = View.GONE
            return
        }
        if (controlBar.visibility == View.VISIBLE) {
            controlBar.visibility = View.GONE
            mainHandler.removeCallbacks(hideBarRunnable)
        } else {
            controlBar.visibility = View.VISIBLE
            resetHideTimer()
        }
    }

    private fun resetHideTimer() {
        mainHandler.removeCallbacks(hideBarRunnable)
        mainHandler.postDelayed(hideBarRunnable, BAR_HIDE_MS)
    }

    private fun promptServerUrl() {
        val input = EditText(this).apply {
            hint = "http://192.168.1.42:8080"
            setText(serverUrl)
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Termux Backend URL")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                serverUrl = WeatherClient.normalizeBaseUrl(input.text.toString())
                savePref(KEY_SERVER_URL, serverUrl)
                prefetchedOnce = false
                pollSnapshot()
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { hideSystemUi() }
            .show()
    }

    private fun pollSnapshot() {
        val url = serverUrl
        if (url.isBlank()) return
        ioPool.execute {
            try {
                val result = WeatherClient.fetchSnapshot(url)
                mainHandler.post {
                    when (result) {
                        is FetchResult.Ok -> {
                            Log.d(TAG, "pollSnapshot ok: ${result.value.localTime}")
                            lastGoodSnapMs = SystemClock.elapsedRealtime()
                            stationView.snapshot = result.value
                            savePref(KEY_CACHED_SNAPSHOT, result.rawJson)
                            if (!prefetchedOnce) {
                                prefetchedOnce = true
                                for (win in HistoryWindow.values()) {
                                    fetchHistory(win)
                                }
                            }
                        }
                        is FetchResult.SchemaMismatch, is FetchResult.Error -> {
                            Log.w(TAG, "pollSnapshot failed: $result")
                            if (lastGoodSnapMs > 0L && SystemClock.elapsedRealtime() - lastGoodSnapMs > STALE_MS) {
                                stationView.snapshot = stationView.snapshot.copy(staleOverride = true)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "pollSnapshot crash", t)
            }
        }
    }

    private fun fetchHistory(window: HistoryWindow, attempt: Int = 0) {
        val url = serverUrl
        if (url.isBlank()) return
        if (!inFlightHistory.add(window)) return
        ioPool.execute {
            try {
                val res = WeatherClient.fetchHistory(url, window)
                when (res) {
                    is FetchResult.Ok -> {
                        Log.d(TAG, "fetchHistory($window) ok")
                        mainHandler.post { stationView.putHistory(res.value) }
                    }
                    is FetchResult.Error -> {
                        Log.w(TAG, "fetchHistory($window) attempt=$attempt failed: $res")
                        mainHandler.post { stationView.putHistoryError(window, res.message) }
                        if (attempt < 2) {
                            val delayMs = if (attempt == 0) 1_500L else 4_000L
                            mainHandler.postDelayed({ fetchHistory(window, attempt + 1) }, delayMs)
                        }
                    }
                    is FetchResult.SchemaMismatch -> {
                        Log.w(TAG, "fetchHistory($window) attempt=$attempt failed: $res")
                        mainHandler.post {
                            stationView.putHistoryError(window, "SCHEMA MISMATCH V${res.foundVersion}")
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "fetchHistory($window) crash", t)
                mainHandler.post { stationView.putHistoryError(window, "${t.javaClass.simpleName}: ${t.message}") }
            } finally {
                inFlightHistory.remove(window)
            }
        }
    }

    private fun applyWindowBrightness(b: Float) {
        val lp = window.attributes
        lp.screenBrightness = b
        window.attributes = lp
    }

    private fun savePref(key: String, value: String) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(key, value).apply()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "WeatherStation"
        const val PREFS_NAME = "weather_station_prefs"
        const val KEY_SERVER_URL = "server_url"
        const val KEY_PALETTE = "palette"
        const val KEY_SCENE = "scene"
        const val KEY_AUTO_DIM = "auto_dim"
        const val KEY_CACHED_SNAPSHOT = "cached_snapshot"
        private const val BAR_HIDE_MS = 6_000L
        private const val DIM_STEP_MS = 100L
        private const val POLL_INTERVAL_MS = 60_000L
        private const val STALE_MS = 600_000L
    }
}
