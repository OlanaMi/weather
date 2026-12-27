package com.weatherstation.render.ui

import com.weatherstation.core.WeatherSnapshot
import com.weatherstation.render.BitmapFonts
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import com.weatherstation.render.diorama.DioramaCompositor
import com.weatherstation.render.diorama.DioramaScene
import kotlin.math.roundToInt

/**
 * Ambient Split view: adaptive-height living diorama on top + fixed 136px steel telemetry deck.
 * Supports dirty-flag caching of the bottom deck so 15fps animation doesn't redraw static charts.
 */
class SplitViewRenderer(
    private val compositor: DioramaCompositor = DioramaCompositor()
) {
    private var lastDeckKey: Int = 0
    private var lastDeckHeight: Int = -1
    private var deckCache: IntArray? = null

    fun render(
        buf: PixelBuffer,
        palette: WeatherPalette,
        scene: DioramaScene,
        snap: WeatherSnapshot,
        animTimeSec: Float
    ) {
        val deckY = (buf.height - DECK_HEIGHT).coerceAtLeast(160)
        // 1. Live diorama (top portion absorbs extra 16:10 / 4:3 vertical pixels)
        compositor.render(buf, palette, scene, snap, deckY, animTimeSec)

        // 2. Fixed 136px bottom telemetry deck (cached unless data or palette changed)
        val deckH = buf.height - deckY
        val key = computeDeckKey(palette, snap, buf.width, deckH)
        var cache = deckCache
        if (cache == null || lastDeckKey != key || lastDeckHeight != deckH || cache.size != buf.width * deckH) {
            renderDeck(buf, deckY, deckH, palette, snap)
            cache = IntArray(buf.width * deckH)
            System.arraycopy(buf.pixels, deckY * buf.width, cache, 0, cache.size)
            deckCache = cache
            lastDeckKey = key
            lastDeckHeight = deckH
        } else {
            System.arraycopy(cache, 0, buf.pixels, deckY * buf.width, cache.size)
        }
    }

    fun isDeckTap(virtualY: Int, virtualHeight: Int): Boolean =
        virtualY >= (virtualHeight - DECK_HEIGHT).coerceAtLeast(160)

    private fun renderDeck(
        buf: PixelBuffer,
        deckY: Int,
        deckH: Int,
        palette: WeatherPalette,
        snap: WeatherSnapshot
    ) {
        val w = buf.width
        val cardBg = palette.colorAt(WeatherPalettes.CARD_BG)
        val seam = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)

        // Hairline Grid: single matte surface under 1px top seam with thin internal dividers.
        buf.fillRect(0, deckY, w, deckH, cardBg)
        buf.fillRect(0, deckY, w, 1, seam)

        val splitX = 408
        val dlH = 24
        val dlLineY = deckY + deckH - dlH - 1
        val rx = splitX + 1
        val rightW = w - rx
        val midRx = rx + rightW / 2
        val midRy = deckY + 1 + (deckH - 1) / 2

        buf.fillRect(splitX, deckY + 1, 1, deckH - 1, hairline)
        buf.fillRect(0, dlLineY, splitX, 1, hairline)
        buf.fillRect(midRx, deckY + 1, 1, deckH - 1, hairline)
        buf.fillRect(rx, midRy, rightW, 1, hairline)

        // Left top: 24h meteogram (no YEST curve on Split view)
        ChartRenderer.draw24hMeteogram(
            buf,
            2,
            deckY + 2,
            splitX - 4,
            (dlLineY - deckY - 3).coerceAtLeast(64),
            snap.curve24h,
            palette,
            showYesterday = false
        )

        // Left bottom: Daylight length & progress bar
        val dlTop = dlLineY + 1
        val dlLenH = snap.dayLengthMin / 60
        val dlLenM = snap.dayLengthMin % 60
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val textDim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val alert = palette.colorAt(WeatherPalettes.ALERT)
        val dlTextY = dlTop + (dlH - 7) / 2
        BitmapFonts.drawText(
            buf,
            "DAYLIGHT ${dlLenH}H${dlLenM.toString().padStart(2, '0')}M",
            10,
            dlTextY,
            text
        )
        val barLeft = 118
        val barRight = 318
        val barW = barRight - barLeft
        val barTop = dlTop + (dlH - 6) / 2
        buf.fillRect(barLeft, barTop, barW, 6, hairline)
        val fillW = (barW * snap.sunFrac.coerceIn(0f, 1f)).roundToInt()
        if (fillW > 0) {
            buf.fillRect(barLeft, barTop, fillW, 6, palette.colorAt(WeatherPalettes.GLOW_CORE))
            buf.fillRect(barLeft, barTop, fillW, 2, palette.colorAt(WeatherPalettes.SUN))
        }
        val markerX = (barLeft + fillW - 1).coerceIn(barLeft, barRight - 2)
        buf.fillRect(markerX, barTop - 1, 2, 8, hi)
        val rightLabel = if (!snap.isNight) {
            val lh = snap.daylightLeftMin / 60
            val lm = snap.daylightLeftMin % 60
            "${lh}H${lm.toString().padStart(2, '0')}M LEFT"
        } else if (snap.daylightDeltaSec != null) {
            val sign = if (snap.daylightDeltaSec >= 0) "+" else "-"
            val absSec = kotlin.math.abs(snap.daylightDeltaSec)
            val m = absSec / 60
            val s = absSec % 60
            if (m > 0) "$sign${m}M${s.toString().padStart(2, '0')}S" else "$sign${s}S"
        } else {
            "NIGHT"
        }
        BitmapFonts.drawText(
            buf,
            rightLabel,
            splitX - 8,
            dlTextY,
            if (!snap.isNight) hi else textDim,
            align = BitmapFonts.Align.RIGHT
        )

        // Right 2x2 flush cells separated by hairlines
        val cellW1 = midRx - rx
        val rx2 = midRx + 1
        val cellW2 = w - rx2
        val ry1 = deckY + 1
        val cellH1 = midRy - ry1
        val ry2 = midRy + 1
        val cellH2 = deckY + deckH - ry2

        // Snapshot 1 (top-left): Yesterday range + delta vs now
        BitmapFonts.drawText(buf, snap.yestLabel ?: "YEST", rx + 8, ry1 + 7, textDim)
        val yLo = snap.yestMinC
        val yHi = snap.yestMaxC
        if (yLo != null && yHi != null) {
            val rStr = "${yLo.roundToInt()}°..${yHi.roundToInt()}°"
            val rScale = if (BitmapFonts.measure(rStr, 2) <= cellW1 - 14) 2 else 1
            BitmapFonts.drawText(
                buf,
                rStr,
                rx + cellW1 / 2,
                ry1 + (if (rScale == 2) 25 else 28),
                text,
                scale = rScale,
                align = BitmapFonts.Align.CENTER
            )
        } else {
            BitmapFonts.drawText(buf, "--", rx + cellW1 / 2, ry1 + 27, textDim, align = BitmapFonts.Align.CENTER)
        }
        val ydStr = snap.yestDeltaC?.let { "Δ ${BitmapFonts.formatSignedOneDecimal(it)}° NOW" } ?: "PREV DAY"
        BitmapFonts.drawText(buf, ydStr, rx + 8, ry1 + cellH1 - 13, textDim)

        // Snapshot 2 (top-right): Wind compass + speed + gust
        BitmapFonts.drawText(buf, "WIND", rx2 + 8, ry1 + 7, textDim)
        BitmapFonts.drawText(buf, snap.windDir, rx2 + cellW2 - 8, ry1 + 7, hi, align = BitmapFonts.Align.RIGHT)
        ChartRenderer.drawWindCompass(buf, rx2 + 22, ry1 + 36, 12, snap.windDeg, palette)
        BitmapFonts.drawText(buf, "${snap.windKmh.roundToInt()}", rx2 + 42, ry1 + 23, text, scale = 2)
        BitmapFonts.drawText(buf, "KM/H", rx2 + 42, ry1 + 39, textDim)
        BitmapFonts.drawText(buf, "GUST ${snap.gustKmh.roundToInt()}", rx2 + 42, ry1 + 49, textDim)

        // Snapshot 3 (bottom-left): Barometer Option C (Trend + Meaning)
        val d3 = snap.baroDelta3h
        val d24 = snap.baroDelta24h ?: snap.summary24h.baroDelta24h
        val p = snap.pressureHpa
        val (headline, sub, arrowKind, tone) = when {
            d3 != null && d3 <= -3.0 -> BaroCue("STORM IN", "WIND+RAIN", "down_fast", alert)
            d3 != null && d3 <= -1.5 -> BaroCue("FALLING", "FRONT IN", "down_fast", alert)
            d24 != null && d24 <= -6.0 -> BaroCue(
                "BIG DROP",
                if ((d3 ?: 0.0) >= 0.3) "LEVELING" else "UNSETTLED",
                "flat_warn",
                palette.colorAt(WeatherPalettes.GLOW_CORE)
            )
            d3 != null && d3 >= 2.5 -> BaroCue("CLEARING", "SKIES UP", "up_fast", palette.colorAt(WeatherPalettes.WATER_HI))
            (d3 != null && d3 >= 1.2) || (d24 != null && d24 >= 6.0) -> BaroCue(
                "RISING",
                "IMPROVING",
                "up_fast",
                palette.colorAt(WeatherPalettes.WATER_HI)
            )
            p >= 1020.0 -> BaroCue("HIGH CALM", "STABLE", "flat", palette.colorAt(WeatherPalettes.NATURE_LIGHT))
            p <= 1002.0 -> BaroCue("LOW AREA", "UNSETTLED", "flat", palette.colorAt(WeatherPalettes.GLOW_CORE))
            else -> BaroCue("STEADY", "NO SHIFT", "flat", palette.colorAt(WeatherPalettes.NATURE_LIGHT))
        }
        BitmapFonts.drawText(buf, "BARO", rx + 8, ry2 + 7, textDim)
        BitmapFonts.drawText(buf, "${p.roundToInt()}", rx + cellW1 - 8, ry2 + 7, textDim, align = BitmapFonts.Align.RIGHT)
        drawBaroArrow(buf, rx + 9, ry2 + 23, arrowKind, tone, palette)
        BitmapFonts.drawText(buf, headline, rx + 34, ry2 + 25, tone)
        BitmapFonts.drawText(buf, sub, rx + 34, ry2 + 36, text)
        val d24Str = d24?.let { "24:${formatSignedInt(it)}" } ?: "24:--"
        val d24Col = when {
            d24 != null && d24 <= -6.0 -> alert
            d24 != null && d24 >= 6.0 -> palette.colorAt(WeatherPalettes.WATER_HI)
            else -> textDim
        }
        val d3Str = d3?.let { "3:${BitmapFonts.formatSignedOneDecimal(it)}" } ?: "3:--"
        val d3Col = when {
            d3 != null && d3 <= -2.0 -> alert
            d3 != null && d3 >= 2.0 -> palette.colorAt(WeatherPalettes.WATER_HI)
            else -> textDim
        }
        BitmapFonts.drawText(buf, d24Str, rx + 8, ry2 + cellH2 - 13, d24Col)
        BitmapFonts.drawText(buf, d3Str, rx + cellW1 - 8, ry2 + cellH2 - 13, d3Col, align = BitmapFonts.Align.RIGHT)

        // Snapshot 4 (bottom-right): Humidity + Dew Point + Rain onset cue
        BitmapFonts.drawText(buf, "HUMIDITY", rx2 + 8, ry2 + 7, textDim)
        BitmapFonts.drawText(buf, "${snap.rhPct}%", rx2 + 8, ry2 + 25, text, scale = 2)
        BitmapFonts.drawText(
            buf,
            "DP ${snap.dewPointC.roundToInt()}°",
            rx2 + cellW2 - 8,
            ry2 + 32,
            textDim,
            align = BitmapFonts.Align.RIGHT
        )
        val cueCol = if (snap.rainCue.startsWith("DRY")) palette.colorAt(WeatherPalettes.NATURE_LIGHT) else palette.colorAt(WeatherPalettes.WATER_HI)
        BitmapFonts.drawText(buf, snap.rainCue, rx2 + 8, ry2 + cellH2 - 13, cueCol)
    }

    private data class BaroCue(val headline: String, val sub: String, val arrowKind: String, val tone: Int)

    private fun formatSignedInt(value: Double): String {
        val r = value.roundToInt()
        return if (r > 0) "+$r" else "$r"
    }

    private fun drawBaroArrow(buf: PixelBuffer, x: Int, y: Int, kind: String, tone: Int, palette: WeatherPalette) {
        when (kind) {
            "down_fast" -> {
                buf.fillRect(x + 7, y + 1, 4, 9, tone)
                buf.fillRect(x + 2, y + 8, 14, 3, tone)
                buf.fillRect(x + 4, y + 11, 10, 3, tone)
                buf.fillRect(x + 6, y + 14, 6, 3, tone)
                buf.fillRect(x + 8, y + 17, 2, 2, tone)
            }
            "up_fast" -> {
                buf.fillRect(x + 8, y + 1, 2, 2, tone)
                buf.fillRect(x + 6, y + 3, 6, 3, tone)
                buf.fillRect(x + 4, y + 6, 10, 3, tone)
                buf.fillRect(x + 2, y + 9, 14, 3, tone)
                buf.fillRect(x + 7, y + 12, 4, 7, tone)
            }
            "flat_warn" -> {
                val dropCol = palette.colorAt(WeatherPalettes.ALERT)
                buf.fillRect(x + 1, y + 3, 4, 3, dropCol)
                buf.fillRect(x + 3, y + 6, 4, 3, dropCol)
                buf.fillRect(x + 5, y + 9, 10, 3, tone)
                buf.fillRect(x + 12, y + 7, 3, 7, tone)
                buf.fillRect(x + 15, y + 9, 2, 3, tone)
            }
            else -> {
                buf.fillRect(x + 2, y + 9, 11, 3, tone)
                buf.fillRect(x + 11, y + 6, 3, 9, tone)
                buf.fillRect(x + 14, y + 8, 2, 5, tone)
                buf.fillRect(x + 16, y + 10, 1, 1, tone)
            }
        }
    }

    private fun computeDeckKey(palette: WeatherPalette, snap: WeatherSnapshot, w: Int, h: Int): Int {
        var k = palette.id.hashCode()
        k = 31 * k + w
        k = 31 * k + h
        k = 31 * k + snap.generatedTsUtc.hashCode()
        k = 31 * k + snap.pressureHpa.hashCode()
        k = 31 * k + (snap.baroDelta3h ?: 0.0).hashCode()
        k = 31 * k + (snap.baroDelta24h ?: snap.summary24h.baroDelta24h ?: 0.0).hashCode()
        k = 31 * k + snap.baroArrow.hashCode()
        k = 31 * k + snap.windKmh.hashCode()
        k = 31 * k + snap.gustKmh.hashCode()
        k = 31 * k + snap.windDir.hashCode()
        k = 31 * k + snap.rhPct
        k = 31 * k + snap.dewPointC.hashCode()
        k = 31 * k + snap.curve24h.size
        k = 31 * k + snap.rainCue.hashCode()
        k = 31 * k + (snap.yestMinC ?: 0.0).hashCode()
        k = 31 * k + (snap.yestMaxC ?: 0.0).hashCode()
        k = 31 * k + (snap.yestDeltaC ?: 0.0).hashCode()
        k = 31 * k + snap.dayLengthMin
        k = 31 * k + snap.daylightLeftMin
        k = 31 * k + (snap.daylightDeltaSec ?: 0)
        k = 31 * k + (snap.sunFrac * 100f).roundToInt()
        return k
    }

    companion object {
        const val DECK_HEIGHT = 136
    }
}
