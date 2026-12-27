package com.weatherstation.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.weatherstation.core.AdaptiveScaling
import com.weatherstation.core.DemoWeatherFactory
import com.weatherstation.core.HistoryPayload
import com.weatherstation.core.HistoryWindow
import com.weatherstation.core.ViewportSpec
import com.weatherstation.core.WeatherSnapshot
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import com.weatherstation.render.diorama.DioramaRegistry
import com.weatherstation.render.diorama.DioramaScene
import com.weatherstation.render.ui.DetailViewRenderer
import com.weatherstation.render.ui.SplitViewRenderer

/**
 * Plain android.view.View rendering the 640x[360..480] software PixelBuffer with exact Nx integer scaling.
 * Runs 15fps in ambient Split view and stops the frame timer while in static Detail view.
 */
class WeatherStationView(context: Context) : View(context) {

    enum class Mode { SPLIT, DETAIL }

    private var viewport: ViewportSpec = AdaptiveScaling.computeViewport(1280, 800)
    private var pixelBuffer = PixelBuffer(viewport.virtualWidth, viewport.virtualHeight)
    private var bitmap = Bitmap.createBitmap(viewport.virtualWidth, viewport.virtualHeight, Bitmap.Config.ARGB_8888)
    private val srcRect = Rect(0, 0, viewport.virtualWidth, viewport.virtualHeight)
    private val dstRect = Rect(viewport.dstLeft, viewport.dstTop, viewport.dstRight, viewport.dstBottom)

    private val blitPaint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
        isDither = false
    }

    private val splitRenderer = SplitViewRenderer()
    private val detailRenderer = DetailViewRenderer()

    var palette: WeatherPalette = WeatherPalettes.WORKSHOP_DAY
        set(value) {
            field = value
            invalidate()
        }

    var scene: DioramaScene = DioramaRegistry.ALL.first()
        set(value) {
            field = value
            invalidate()
        }

    var snapshot: WeatherSnapshot = DemoWeatherFactory.snapshot()
        set(value) {
            if (value.generatedTsUtc != field.generatedTsUtc) {
                if (mode == Mode.DETAIL && !hasFreshHistory(activeWindow)) {
                    onRequestHistory?.invoke(activeWindow)
                }
            }
            field = value
            invalidate()
        }

    private val historyCache = LinkedHashMap<HistoryWindow, HistoryPayload>()
    private val historyFetchedAtMs = HashMap<HistoryWindow, Long>()
    private val historyErrors = HashMap<HistoryWindow, String>()
    var activeWindow: HistoryWindow = HistoryWindow.H24
        private set
    var mode: Mode = Mode.SPLIT
        private set
    var pinnedDetail: Boolean = false
        private set

    var onSkyTap: (() -> Unit)? = null
    var onModeChanged: ((Mode) -> Unit)? = null
    var onRequestHistory: ((HistoryWindow) -> Unit)? = null

    private var running = false
    private val startRealtimeMs = SystemClock.elapsedRealtime()
    private var lastDetailInteractionMs = 0L

    private val frameRunnable = Runnable {
        if (!running) return@Runnable
        if (mode == Mode.SPLIT) {
            invalidate()
        } else if (!pinnedDetail && SystemClock.elapsedRealtime() - lastDetailInteractionMs >= DETAIL_AUTO_RETURN_MS) {
            setMode(Mode.SPLIT)
        }
    }

    fun putHistory(payload: HistoryPayload) {
        historyCache[payload.window] = payload
        historyFetchedAtMs[payload.window] = SystemClock.elapsedRealtime()
        historyErrors.remove(payload.window)
        if (mode == Mode.DETAIL && activeWindow == payload.window) {
            invalidate()
        }
    }

    fun putHistoryError(window: HistoryWindow, message: String) {
        historyErrors[window] = message
        if (mode == Mode.DETAIL && activeWindow == window) {
            invalidate()
        }
    }

    fun setMode(newMode: Mode) {
        mode = newMode
        if (newMode == Mode.DETAIL) {
            lastDetailInteractionMs = SystemClock.elapsedRealtime()
            ensureHistoryRequested(activeWindow)
            for (win in HistoryWindow.values()) {
                if (win != activeWindow && !historyCache.containsKey(win)) {
                    onRequestHistory?.invoke(win)
                }
            }
        }
        onModeChanged?.invoke(newMode)
        removeCallbacks(frameRunnable)
        invalidate()
        scheduleNextTick()
    }

    fun startLoop() {
        if (running) return
        running = true
        invalidate()
        scheduleNextTick()
    }

    fun stopLoop() {
        running = false
        removeCallbacks(frameRunnable)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        viewport = AdaptiveScaling.computeViewport(w, h)
        if (pixelBuffer.width != viewport.virtualWidth || pixelBuffer.height != viewport.virtualHeight) {
            pixelBuffer = PixelBuffer(viewport.virtualWidth, viewport.virtualHeight)
            bitmap.recycle()
            bitmap = Bitmap.createBitmap(viewport.virtualWidth, viewport.virtualHeight, Bitmap.Config.ARGB_8888)
            srcRect.set(0, 0, viewport.virtualWidth, viewport.virtualHeight)
        }
        dstRect.set(viewport.dstLeft, viewport.dstTop, viewport.dstRight, viewport.dstBottom)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        if (mode == Mode.SPLIT) {
            val animSec = (SystemClock.elapsedRealtime() - startRealtimeMs) / 1000f
            splitRenderer.render(pixelBuffer, palette, scene, snapshot, animSec)
        } else {
            val hist = historyCache[activeWindow]
                ?: if (snapshot.primarySource == "demo") DemoWeatherFactory.history(activeWindow) else null
            detailRenderer.render(pixelBuffer, palette, snapshot, activeWindow, hist, pinnedDetail, historyErrors[activeWindow])
        }
        bitmap.setPixels(
            pixelBuffer.pixels,
            0,
            pixelBuffer.width,
            0,
            0,
            pixelBuffer.width,
            pixelBuffer.height
        )
        canvas.drawBitmap(bitmap, srcRect, dstRect, blitPaint)
        scheduleNextTick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        val vx = ((event.x - viewport.dstLeft) / viewport.scale).toInt()
        val vy = ((event.y - viewport.dstTop) / viewport.scale).toInt()
        if (vx !in 0 until viewport.virtualWidth || vy !in 0 until viewport.virtualHeight) {
            return true
        }

        if (mode == Mode.SPLIT) {
            if (splitRenderer.isDeckTap(vy, viewport.virtualHeight)) {
                setMode(Mode.DETAIL)
            } else {
                onSkyTap?.invoke()
            }
            return true
        }

        lastDetailInteractionMs = SystemClock.elapsedRealtime()
        val hits = detailRenderer.hitMap(viewport.virtualWidth, viewport.virtualHeight)
        when {
            hits.backRect.contains(vx, vy) -> setMode(Mode.SPLIT)
            hits.pinRect.contains(vx, vy) -> {
                pinnedDetail = !pinnedDetail
                invalidate()
                scheduleNextTick()
            }
            else -> {
                val tappedTab = hits.tabRects.firstOrNull { it.second.contains(vx, vy) }?.first
                if (tappedTab != null) {
                    activeWindow = tappedTab
                    ensureHistoryRequested(tappedTab)
                    invalidate()
                    scheduleNextTick()
                } else {
                    setMode(Mode.SPLIT)
                }
            }
        }
        return true
    }

    private fun hasFreshHistory(window: HistoryWindow): Boolean {
        if (!historyCache.containsKey(window)) return false
        val fetchedAt = historyFetchedAtMs[window] ?: return false
        return SystemClock.elapsedRealtime() - fetchedAt < HISTORY_TTL_MS
    }

    private fun ensureHistoryRequested(window: HistoryWindow) {
        if (!hasFreshHistory(window)) {
            onRequestHistory?.invoke(window)
        }
    }

    private fun scheduleNextTick() {
        removeCallbacks(frameRunnable)
        if (!running) return
        if (mode == Mode.SPLIT) {
            postDelayed(frameRunnable, FRAME_INTERVAL_MS)
        } else if (!pinnedDetail) {
            val remaining = DETAIL_AUTO_RETURN_MS - (SystemClock.elapsedRealtime() - lastDetailInteractionMs)
            postDelayed(frameRunnable, remaining.coerceAtLeast(250L))
        }
    }

    companion object {
        private const val FRAME_INTERVAL_MS = 66L // ~15 fps
        private const val DETAIL_AUTO_RETURN_MS = 600_000L // 10 min
        private const val HISTORY_TTL_MS = 300_000L // 5 min stale-while-revalidate
    }
}
