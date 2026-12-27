package com.weatherstation.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import com.weatherstation.core.FetchResult
import com.weatherstation.core.HistoryWindow
import com.weatherstation.core.WeatherClient
import com.weatherstation.core.WeatherSnapshot
import com.weatherstation.render.WeatherPalettes
import com.weatherstation.render.diorama.DioramaRegistry
import java.util.concurrent.Executors

/**
 * Interactive Android Screensaver (DreamService).
 * Sets `isInteractive = true` so tapping the bottom deck opens Detail View instead of dismissing.
 */
class WeatherDreamService : DreamService() {

    private var stationView: WeatherStationView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioPool = Executors.newFixedThreadPool(3)
    private val inFlightHistory = java.util.Collections.synchronizedSet(HashSet<HistoryWindow>())
    private var serverUrl: String = ""

    private val pollRunnable = object : Runnable {
        override fun run() {
            val url = serverUrl
            if (url.isNotBlank()) {
                ioPool.execute {
                    val res = WeatherClient.fetchSnapshot(url)
                    if (res is FetchResult.Ok) {
                        mainHandler.post { stationView?.snapshot = res.value }
                    }
                }
            }
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = true

        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        serverUrl = prefs.getString(MainActivity.KEY_SERVER_URL, "") ?: ""
        val paletteId = prefs.getString(MainActivity.KEY_PALETTE, WeatherPalettes.WORKSHOP_DAY.id)
            ?: WeatherPalettes.WORKSHOP_DAY.id
        val sceneId = prefs.getString(MainActivity.KEY_SCENE, DioramaRegistry.ALL.first().id)
            ?: DioramaRegistry.ALL.first().id

        val view = WeatherStationView(this).apply {
            palette = WeatherPalettes.byId(paletteId)
            scene = DioramaRegistry.byId(sceneId)
            onRequestHistory = { win -> fetchHistory(win) }
        }
        prefs.getString(MainActivity.KEY_CACHED_SNAPSHOT, null)?.let { cached ->
            runCatching { WeatherSnapshot.fromJson(cached) }.getOrNull()?.let { view.snapshot = it }
        }
        stationView = view
        setContentView(view)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        stationView?.startLoop()
        mainHandler.post(pollRunnable)
    }

    override fun onDreamingStopped() {
        stationView?.stopLoop()
        mainHandler.removeCallbacks(pollRunnable)
        super.onDreamingStopped()
    }

    override fun onDestroy() {
        ioPool.shutdownNow()
        super.onDestroy()
    }

    private fun fetchHistory(window: HistoryWindow) {
        val url = serverUrl
        if (url.isBlank()) return
        if (!inFlightHistory.add(window)) return
        ioPool.execute {
            try {
                val res = WeatherClient.fetchHistory(url, window)
                if (res is FetchResult.Ok) {
                    mainHandler.post { stationView?.putHistory(res.value) }
                }
            } finally {
                inFlightHistory.remove(window)
            }
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 120_000L
    }
}
