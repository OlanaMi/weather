package com.weatherstation.render.ui

import com.weatherstation.core.CloudDot
import com.weatherstation.core.DailyBar
import com.weatherstation.core.ForecastDay
import com.weatherstation.core.HourlyPoint
import com.weatherstation.core.MonthlyPrecip
import com.weatherstation.core.PhasePoint
import com.weatherstation.core.PrecipKind
import com.weatherstation.core.ProbeHealth
import com.weatherstation.core.RegimeStats
import com.weatherstation.core.RibbonPoint
import com.weatherstation.core.WeatherSnapshot
import com.weatherstation.render.BitmapFonts
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pixel-art charting primitives for Split & Hybrid Details views.
 * Enforces 5x7 readable axes, uniform thermal semantics, and night-palette legibility.
 */
object ChartRenderer {

    private fun blendColor(base: Int, tint: Int, alpha: Float): Int =
        PixelBuffer.blendColor(base, tint, alpha)

    fun drawPanelFrame(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        palette: WeatherPalette,
        fillSlot: Int = WeatherPalettes.CARD_BG
    ) {
        buf.fillRect(x, y, w, h, palette.colorAt(fillSlot))
        buf.strokeRect(x, y, w, h, palette.colorAt(WeatherPalettes.STRUCT_MID))
    }

    private fun quietRefColor(palette: WeatherPalette): Int =
        blendColor(
            palette.colorAt(WeatherPalettes.CARD_BG),
            palette.colorAt(WeatherPalettes.STRUCT_MID),
            0.48f
        )

    private fun nowSpineColor(palette: WeatherPalette): Int =
        blendColor(
            palette.colorAt(WeatherPalettes.CARD_BG),
            palette.colorAt(WeatherPalettes.STRUCT_LIGHT),
            0.45f
        )

    private fun subDividerColor(palette: WeatherPalette): Int =
        palette.colorAt(WeatherPalettes.CARD_BORDER)

    private fun drawDashedLine(
        buf: PixelBuffer,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        argb: Int,
        dash: Int = 3,
        step: Int = 6
    ) {
        var cx = x0
        var cy = y0
        val dx = abs(x1 - x0)
        val sx = if (x0 < x1) 1 else -1
        val dy = -abs(y1 - y0)
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        var count = 0
        while (true) {
            if (count % step < dash) buf.setPixel(cx, cy, argb)
            if (cx == x1 && cy == y1) break
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; cx += sx }
            if (e2 <= dx) { err += dx; cy += sy }
            count++
        }
    }

    private data class ThermalStop(val tempC: Double, val core: Int, val hi: Int)

    private val thermalStops = listOf(
        ThermalStop(-2.0, 0xFF4D96E6.toInt(), 0xFFC2E0FF.toInt()),  // Freezing: icy blue
        ThermalStop(4.0, 0xFF4FA8C8.toInt(), 0xFFA6DFF0.toInt()),   // Cold: steel blue-teal
        ThermalStop(11.5, 0xFF4AB5A8.toInt(), 0xFFA8EBE2.toInt()),  // Cool: sea teal
        ThermalStop(19.0, 0xFF68B878.toInt(), 0xFFB8ECC2.toInt()),  // Comfortable: sage green
        ThermalStop(26.0, 0xFFF2992E.toInt(), 0xFFFFE4A3.toInt()),  // Warm: amber orange
        ThermalStop(32.0, 0xFFE35646.toInt(), 0xFFFFB5AB.toInt())   // Hot: coral red
    )

    private fun thermalCurveColors(palette: WeatherPalette, tempC: Double): Pair<Int, Int> {
        if (palette.id != WeatherPalettes.WORKSHOP_DAY.id) {
            val sc = BitmapFonts.tempSegColors(palette, tempC)
            return sc.core to sc.hi
        }
        val first = thermalStops.first()
        if (tempC <= first.tempC) return first.core to first.hi
        val last = thermalStops.last()
        if (tempC >= last.tempC) return last.core to last.hi
        for (i in 0 until thermalStops.lastIndex) {
            val a = thermalStops[i]
            val b = thermalStops[i + 1]
            if (tempC in a.tempC..b.tempC) {
                val frac = ((tempC - a.tempC) / (b.tempC - a.tempC)).toFloat()
                return blendColor(a.core, b.core, frac) to blendColor(a.hi, b.hi, frac)
            }
        }
        return last.core to last.hi
    }

    private fun heatBinColor(palette: WeatherPalette, tempC: Double): Int {
        if (palette.id != WeatherPalettes.WORKSHOP_DAY.id) {
            return when {
                tempC <= 0.0 -> palette.colorAt(WeatherPalettes.STRUCT_DARK)
                tempC <= 4.0 -> palette.colorAt(WeatherPalettes.PRECIP_DIM)
                tempC <= 8.0 -> palette.colorAt(WeatherPalettes.GLOW_EDGE)
                tempC <= 12.0 -> palette.colorAt(WeatherPalettes.WATER)
                tempC <= 16.0 -> palette.colorAt(WeatherPalettes.GLOW_CORE)
                else -> palette.colorAt(WeatherPalettes.GLOW_HI)
            }
        }
        return when {
            tempC <= 0.0 -> 0xFF1B4270.toInt()
            tempC <= 4.0 -> 0xFF2E6FA3.toInt()
            tempC <= 8.0 -> 0xFF4AB5A8.toInt()
            tempC <= 12.0 -> 0xFF68B878.toInt()
            tempC <= 16.0 -> 0xFFF2992E.toInt()
            else -> 0xFFE35646.toInt()
        }
    }

    fun draw24hMeteogram(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        points: List<HourlyPoint>,
        palette: WeatherPalette,
        title: String = "24H TEMP + PRECIP",
        showDewPoint: Boolean = false,
        showYesterday: Boolean = true
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val textDim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val gridCol = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val cardBg = palette.colorAt(WeatherPalettes.CARD_BG)
        val precipCol = palette.colorAt(WeatherPalettes.PRECIP)
        val precipDim = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val dpCol = palette.colorAt(WeatherPalettes.SNOW)

        val padL = 28
        val padR = 10
        val padT = 18
        val padB = 15
        val px0 = x + padL
        val py0 = y + padT
        val pw = (w - padL - padR).coerceAtLeast(10)
        val ph = (h - padT - padB).coerceAtLeast(16)
        val py1 = py0 + ph
        val midY = py0 + ph / 2

        val nowIdx = if (points.isNotEmpty()) {
            points.indexOfLast { !it.isForecast }.coerceIn(0, points.lastIndex)
        } else 0
        val nowTemp = points.getOrNull(nowIdx)?.tempC ?: points.mapNotNull { it.tempC }.firstOrNull() ?: 12.0
        val (nowCore, nowHi) = thermalCurveColors(palette, nowTemp)

        BitmapFonts.drawText(buf, title, x + 8, y + 6, textDim)
        if (showDewPoint) {
            val rx = x + w - 8
            if (showYesterday) {
                BitmapFonts.drawText(buf, "YEST", rx, y + 6, textDim, align = BitmapFonts.Align.RIGHT)
                buf.drawDashedHLine(rx - 44, rx - 30, y + 9, textDim, dash = 2, step = 4)
            }
            val dpRight = if (showYesterday) rx - 54 else rx
            BitmapFonts.drawText(buf, "DP", dpRight, y + 6, dpCol, align = BitmapFonts.Align.RIGHT)
            buf.fillRect(dpRight - 24, y + 9, 10, 2, dpCol)
            val tRight = dpRight - 32
            BitmapFonts.drawText(buf, "T", tRight, y + 6, nowHi, align = BitmapFonts.Align.RIGHT)
            buf.fillRect(tRight - 18, y + 9, 10, 2, nowCore)
        } else if (showYesterday) {
            buf.drawDashedHLine(x + w - 70, x + w - 50, y + 9, textDim, dash = 2, step = 4)
            BitmapFonts.drawText(buf, "YEST", x + w - 8, y + 6, textDim, align = BitmapFonts.Align.RIGHT)
        } else {
            BitmapFonts.drawText(buf, "MM", x + w - 8, y + 6, precipCol, align = BitmapFonts.Align.RIGHT)
        }

        if (points.size < 2) {
            BitmapFonts.drawText(buf, "NO 24H DATA", px0 + pw / 2, py0 + ph / 2 - 3, textDim, align = BitmapFonts.Align.CENTER)
            return
        }

        val temps = points.flatMap {
            listOfNotNull(
                it.tempC,
                if (showYesterday) it.yestC else null,
                if (showDewPoint) it.dewPointC else null
            )
        }
        val minT = ((temps.minOrNull() ?: 0.0) - 1.0).toInt().toDouble()
        val maxT = ((temps.maxOrNull() ?: 10.0) + 1.0).toInt().toDouble()
        val spanT = (maxT - minT).coerceAtLeast(2.0)
        val maxP = (points.maxOfOrNull { it.precipMm } ?: 0.0).coerceAtLeast(1.0)

        fun pointX(i: Int): Int = px0 + (i.toDouble() / (points.size - 1) * pw).roundToInt()
        fun tempY(v: Double): Int = py1 - (((v - minT) / spanT) * (ph - 1)).roundToInt().coerceIn(0, ph - 1)

        val nowX = pointX(nowIdx)
        val xs = IntArray(points.size) { pointX(it) }
        val ys = IntArray(points.size) { i -> points[i].tempC?.let { tempY(it) } ?: -1 }

        for (i in 0 until points.lastIndex) {
            val t1 = points[i].tempC ?: continue
            val t2 = points[i + 1].tempC ?: continue
            val y1 = ys[i]
            val y2 = ys[i + 1]
            if (y1 < 0 || y2 < 0) continue
            val x1 = xs[i]
            val x2 = xs[i + 1]
            val spanX = (x2 - x1).coerceAtLeast(1)
            val endX = if (i == points.lastIndex - 1) x2 else x2 - 1
            for (ix in x1..endX) {
                val frac = (ix - x1).toFloat() / spanX
                val tAtX = t1 + (t2 - t1) * frac
                val iy = y1 + ((y2 - y1) * frac).roundToInt()
                val fillH = (py1 - iy - 1).coerceAtLeast(0)
                if (fillH > 0) {
                    val (segCore, _) = thermalCurveColors(palette, tAtX)
                    buf.fillRect(ix, iy + 1, 1, fillH, blendColor(cardBg, segCore, 0.12f))
                }
            }
        }

        for (i in 1 until points.lastIndex) {
            if (i == nowIdx) continue
            val t = points[i].tempC ?: continue
            val py = ys[i]
            if (py < 0) continue
            val ribH = (py1 - py - 2).coerceAtLeast(0)
            if (ribH > 0) {
                val (ptCore, _) = thermalCurveColors(palette, t)
                buf.fillRect(xs[i], py + 2, 1, ribH, blendColor(cardBg, ptCore, 0.21f))
            }
        }

        buf.drawDashedHLine(px0, px0 + pw, py0, gridCol, dash = 2, step = 5)
        buf.drawDashedHLine(px0, px0 + pw, midY, gridCol, dash = 2, step = 5)
        buf.fillRect(px0, py1, pw + 1, 1, gridCol)

        BitmapFonts.drawText(buf, "${maxT.roundToInt()}°", px0 - 4, py0 - 2, textDim, align = BitmapFonts.Align.RIGHT)
        if (ph >= 95) {
            val midT = ((minT + maxT) * 0.5).roundToInt()
            BitmapFonts.drawText(buf, "${midT}°", px0 - 4, midY - 3, textDim, align = BitmapFonts.Align.RIGHT)
        }
        BitmapFonts.drawText(buf, "${minT.roundToInt()}°", px0 - 4, py1 - 5, textDim, align = BitmapFonts.Align.RIGHT)

        val bw = (pw / points.size - 4).coerceIn(4, 7)
        for (i in points.indices) {
            val pr = points[i].precipMm
            if (pr <= 0.0) continue
            val bx = (xs[i] - bw / 2).coerceIn(px0, px0 + pw - bw + 1)
            val bh = ((pr / maxP) * ph * 0.38).roundToInt().coerceAtLeast(3)
            buf.fillRect(bx, py1 - bh, bw, bh, precipDim)
            buf.fillRect(bx, py1 - bh, bw, 1, precipCol)
        }

        if (showYesterday) {
            for (i in 0 until points.lastIndex) {
                val y1v = points[i].yestC ?: continue
                val y2v = points[i + 1].yestC ?: continue
                if (i % 2 == 0) buf.drawLine(xs[i], tempY(y1v), xs[i + 1], tempY(y2v), textDim)
            }
        }

        if (showDewPoint) {
            for (i in 0 until points.lastIndex) {
                val d1 = points[i].dewPointC ?: continue
                val d2 = points[i + 1].dewPointC ?: continue
                buf.drawLine(xs[i], tempY(d1), xs[i + 1], tempY(d2), dpCol)
            }
        }

        buf.drawDashedVLine(nowX, py0, py1 - 1, palette.colorAt(WeatherPalettes.STRUCT_LIGHT), dash = 1, step = 3)

        for (i in 0 until points.lastIndex) {
            val t1 = points[i].tempC ?: continue
            val t2 = points[i + 1].tempC ?: continue
            val y1 = ys[i]
            val y2 = ys[i + 1]
            if (y1 < 0 || y2 < 0) continue
            val (segCore, segHi) = thermalCurveColors(palette, (t1 + t2) * 0.5)
            val lineCol = blendColor(segCore, segHi, 0.28f)
            buf.drawLine(xs[i], y1, xs[i + 1], y2, lineCol)
            buf.drawLine(xs[i], y1 + 1, xs[i + 1], y2 + 1, lineCol)
        }
        val nowY = ys[nowIdx]
        if (nowY >= 0) {
            buf.fillRect(nowX - 2, nowY - 2, 5, 5, palette.colorAt(WeatherPalettes.OUTLINE))
            buf.fillRect(nowX - 1, nowY - 1, 3, 3, nowHi)
        }

        val labelY = py1 + 4
        BitmapFonts.drawText(buf, "NOW", nowX, labelY, text, align = BitmapFonts.Align.CENTER)
        if (nowX - px0 >= 28) {
            BitmapFonts.drawText(buf, "${points.first().label}H", px0, labelY, textDim, align = BitmapFonts.Align.LEFT)
        }
        if ((px0 + pw) - nowX >= 28) {
            BitmapFonts.drawText(buf, "${points.last().label}H", px0 + pw, labelY, textDim, align = BitmapFonts.Align.RIGHT)
        }
        val step = maxOf(1, points.size / 4)
        var ti = step
        while (ti < points.lastIndex) {
            val tx = xs[ti]
            if (abs(tx - nowX) >= 26 && tx - px0 >= 28 && (px0 + pw) - tx >= 28) {
                BitmapFonts.drawText(buf, "${points[ti].label}H", tx, labelY, textDim, align = BitmapFonts.Align.CENTER)
            }
            ti += step
        }
    }

    /** Vertically stacked, shared-X synoptic microscope (Cloud+Temp/DP/Rain | MSLP | Wind/Gust). */
    fun drawSharedXFrontStack(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        points: List<HourlyPoint>,
        palette: WeatherPalette,
        historyError: String? = null
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val subDiv = subDividerColor(palette)
        val quietRef = quietRefColor(palette)
        val nowCol = nowSpineColor(palette)
        val refCol = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val cardBg = palette.colorAt(WeatherPalettes.CARD_BG)
        val dpCol = palette.colorAt(WeatherPalettes.SNOW)
        val precipCol = palette.colorAt(WeatherPalettes.PRECIP)
        val precipDim = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val alert = palette.colorAt(WeatherPalettes.ALERT)
        val nightBg = blendColor(cardBg, palette.colorAt(WeatherPalettes.OUTLINE), 0.38f)

        val padL = 30
        val padR = 8
        val px0 = x + padL
        val pw = (w - padL - padR).coerceAtLeast(16)
        if (points.size < 2) {
            BitmapFonts.drawText(buf, "LOADING FRONT...", x + w / 2, y + h / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            if (!historyError.isNullOrBlank()) {
                BitmapFonts.drawText(
                    buf,
                    historyError.uppercase().take(48),
                    x + w / 2,
                    y + h / 2 + 10,
                    alert,
                    align = BitmapFonts.Align.CENTER
                )
            }
            return
        }
        val xs = IntArray(points.size) { i -> px0 + (i.toDouble() / (points.size - 1) * pw).roundToInt() }
        val nowIdx = points.indexOfLast { !it.isForecast }.coerceIn(0, points.lastIndex)
        val nowX = xs[nowIdx]

        val h1 = (h * 0.45).roundToInt()
        val h2 = (h * 0.27).roundToInt()
        val b1Y = y
        val b2Y = b1Y + h1 + 1
        val b3Y = b2Y + h2 + 1
        val h3 = (y + h - b3Y).coerceAtLeast(36)

        val cStripY = b1Y + 14
        val tPy0 = cStripY + 8
        val tPy1 = b1Y + h1 - 5
        val tPh = (tPy1 - tPy0).coerceAtLeast(16)

        val pPy0 = b2Y + 14
        val pPy1 = b2Y + h2 - 5
        val pPh = (pPy1 - pPy0).coerceAtLeast(12)

        val wPy0 = b3Y + 14
        val wPy1 = b3Y + h3 - 15
        val wPh = (wPy1 - wPy0).coerceAtLeast(12)

        // Day/night subtle background shading strictly inside each band's plot vertical bounds
        for (i in 0 until points.lastIndex) {
            val hr = points[i].label.toIntOrNull() ?: 12
            if (hr >= 18 || hr < 7) {
                val sx = xs[i].coerceAtLeast(px0)
                val ex = xs[i + 1].coerceAtMost(px0 + pw)
                val sw = (ex - sx).coerceAtLeast(1)
                buf.fillRect(sx, tPy0, sw, (tPy1 - tPy0).coerceAtLeast(1), nightBg)
                buf.fillRect(sx, pPy0, sw, (pPy1 - pPy0).coerceAtLeast(1), nightBg)
                buf.fillRect(sx, wPy0, sw, (wPy1 - wPy0).coerceAtLeast(1), nightBg)
            }
        }
        buf.fillRect(x + 6, b1Y + h1, w - 12, 1, subDiv)
        buf.fillRect(x + 6, b2Y + h2, w - 12, 1, subDiv)

        // --- BAND 1: Cloud strip + Temp + DP + 0°C line + Rain bars ---
        BitmapFonts.drawText(buf, "TEMP/DP/CLD/RAIN", x + 7, b1Y + 5, text)
        BitmapFonts.drawText(buf, "DP", x + w - 7, b1Y + 5, dpCol, align = BitmapFonts.Align.RIGHT)
        for (i in 0 until points.lastIndex) {
            val c = (points[i].cloudPct ?: 0).coerceIn(0, 100) / 100f
            val cc = blendColor(cardBg, refCol, c * 0.65f)
            buf.fillRect(xs[i], cStripY, (xs[i + 1] - xs[i]).coerceAtLeast(1), 5, cc)
        }
        val allT = points.flatMap { listOfNotNull(it.tempC, it.dewPointC) } + 0.0
        val minT = ((allT.minOrNull() ?: -2.0) - 1.0).toInt().toDouble()
        val maxT = ((allT.maxOrNull() ?: 10.0) + 1.0).toInt().toDouble()
        val spanT = (maxT - minT).coerceAtLeast(2.0)
        fun tY(v: Double): Int = tPy1 - (((v - minT) / spanT) * tPh).roundToInt().coerceIn(0, tPh)
        val maxP = (points.maxOfOrNull { it.precipMm } ?: 0.0).coerceAtLeast(1.0)

        if (0.0 in minT..maxT) buf.drawDashedHLine(px0, px0 + pw, tY(0.0), quietRef, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "${maxT.roundToInt()}°", px0 - 3, tPy0 - 2, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${minT.roundToInt()}°", px0 - 3, tPy1 - 6, dim, align = BitmapFonts.Align.RIGHT)

        val rainBw = (pw / points.size - 1).coerceIn(2, 5)
        for (i in points.indices) {
            val pr = points[i].precipMm
            if (pr <= 0.05) continue
            val bh = ((pr / maxP) * tPh * 0.42).roundToInt().coerceAtLeast(2)
            buf.fillRect(xs[i] - rainBw / 2, tPy1 - bh, rainBw, bh, precipDim)
            buf.fillRect(xs[i] - rainBw / 2, tPy1 - bh, rainBw, 1, precipCol)
        }
        for (i in 0 until points.lastIndex) {
            val d1 = points[i].dewPointC ?: continue
            val d2 = points[i + 1].dewPointC ?: continue
            buf.drawLine(xs[i], tY(d1), xs[i + 1], tY(d2), dpCol)
        }
        for (i in 0 until points.lastIndex) {
            val t1 = points[i].tempC ?: continue
            val t2 = points[i + 1].tempC ?: continue
            val (cCore, cHi) = thermalCurveColors(palette, (t1 + t2) * 0.5)
            val lCol = blendColor(cCore, cHi, 0.25f)
            buf.drawLine(xs[i], tY(t1), xs[i + 1], tY(t2), lCol)
            buf.drawLine(xs[i], tY(t1) + 1, xs[i + 1], tY(t2) + 1, lCol)
        }

        // --- BAND 2: MSLP Barograph ---
        val pVals = points.mapNotNull { it.pressureHpa }
        val minP = ((pVals.minOrNull() ?: 1005.0) - 2.0).coerceAtMost(1010.0)
        val maxPBaro = ((pVals.maxOrNull() ?: 1020.0) + 2.0).coerceAtLeast(1016.0)
        val spanP = (maxPBaro - minP).coerceAtLeast(4.0)
        fun pY(v: Double): Int = pPy1 - (((v - minP) / spanP) * pPh).roundToInt().coerceIn(0, pPh)

        BitmapFonts.drawText(buf, "MSLP (1013 REF)", x + 7, b2Y + 5, text)
        val minPt = points.withIndex().filter { it.value.pressureHpa != null }.minByOrNull { it.value.pressureHpa!! }
        if (minPt != null) {
            val relStr = minPt.value.relH?.let { if (it >= 0) "+${it}H" else "${it}H" } ?: ""
            BitmapFonts.drawText(buf, "MIN ${minPt.value.pressureHpa!!.roundToInt()} $relStr", x + w - 7, b2Y + 5, alert, align = BitmapFonts.Align.RIGHT)
        }
        buf.drawDashedHLine(px0, px0 + pw, pY(1013.25), quietRef, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "${maxPBaro.roundToInt()}", px0 - 3, pPy0 - 2, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${minP.roundToInt()}", px0 - 3, pPy1 - 6, dim, align = BitmapFonts.Align.RIGHT)
        for (i in 0 until points.lastIndex) {
            val p1 = points[i].pressureHpa ?: continue
            val p2 = points[i + 1].pressureHpa ?: continue
            buf.drawLine(xs[i], pY(p1), xs[i + 1], pY(p2), core)
            buf.drawLine(xs[i], pY(p1) + 1, xs[i + 1], pY(p2) + 1, core)
        }
        if (minPt != null) {
            val mx = xs[minPt.index]
            val my = pY(minPt.value.pressureHpa!!)
            buf.fillRect(mx - 2, my - 2, 5, 5, palette.colorAt(WeatherPalettes.OUTLINE))
            buf.fillRect(mx - 1, my - 1, 3, 3, alert)
        }

        // --- BAND 3: Wind & Gust ---
        val peakG = points.mapNotNull { it.gustKmh }.maxOrNull() ?: 0.0
        val maxW = maxOf(35.0, peakG + 5.0)
        fun wY(v: Double): Int = wPy1 - ((v.coerceIn(0.0, maxW) / maxW) * wPh).roundToInt()

        BitmapFonts.drawText(buf, "WIND & GUST", x + 7, b3Y + 5, text)
        BitmapFonts.drawText(buf, "PK ${peakG.roundToInt()} KMH", x + w - 7, b3Y + 5, if (peakG >= 40.0) alert else dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${maxW.roundToInt()}", px0 - 3, wPy0 - 2, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "0", px0 - 3, wPy1 - 6, dim, align = BitmapFonts.Align.RIGHT)
        val wBw = (pw / points.size - 1).coerceIn(2, 4)
        for (i in points.indices) {
            val wv = points[i].windKmh ?: 0.0
            val gv = points[i].gustKmh ?: wv
            val wy = wY(wv)
            val gy = wY(gv)
            buf.fillRect(xs[i] - wBw / 2, wy, wBw, (wPy1 - wy).coerceAtLeast(1), precipDim)
            if (gy < wy) buf.fillRect(xs[i], gy, 1, wy - gy, alert)
            buf.fillRect(xs[i] - 1, gy, 3, 1, alert)
        }
        buf.fillRect(px0, wPy1, pw + 1, 1, hairline)

        // Single causal NOW vertical dotted spine across the three plot spans (skipping headers)
        val axisY = y + h - 11
        buf.drawDashedVLine(nowX, tPy0, tPy1, nowCol, dash = 1, step = 4)
        buf.drawDashedVLine(nowX, pPy0, pPy1, nowCol, dash = 1, step = 4)
        buf.drawDashedVLine(nowX, wPy0, wPy1, nowCol, dash = 1, step = 4)
        points[nowIdx].tempC?.let { nt ->
            val (_, nHi) = thermalCurveColors(palette, nt)
            buf.fillRect(nowX - 2, tY(nt) - 2, 5, 5, palette.colorAt(WeatherPalettes.OUTLINE))
            buf.fillRect(nowX - 1, tY(nt) - 1, 3, 3, nHi)
        }
        BitmapFonts.drawText(buf, "NOW", nowX, axisY, text, align = BitmapFonts.Align.CENTER)
        val firstRel = points.first().relH?.let { "${it}H" } ?: "${points.first().label}H"
        val lastRel = points.last().relH?.let { "+${it}H" } ?: "${points.last().label}H"
        if (nowX - px0 >= 24) BitmapFonts.drawText(buf, firstRel, px0, axisY, dim)
        if ((px0 + pw) - nowX >= 24) BitmapFonts.drawText(buf, lastRel, px0 + pw, axisY, dim, align = BitmapFonts.Align.RIGHT)
        val step = maxOf(1, points.size / 5)
        var ti = step
        while (ti < points.lastIndex) {
            val tx = xs[ti]
            if (abs(tx - nowX) >= 24 && tx - px0 >= 26 && (px0 + pw) - tx >= 26) {
                BitmapFonts.drawText(buf, "${points[ti].label}H", tx, axisY, dim, align = BitmapFonts.Align.CENTER)
            }
            ti += step
        }
        if (hi == 0) return
    }

    /** Lab DYNAMICS 4-quadrant Baro x Temp phase-space trajectory over 30D density cloud. */
    fun drawBaroTempPhasePlot(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        phasePoints: List<PhasePoint>,
        phaseCloud: List<CloudDot>,
        refTempC: Double,
        refPresHpa: Double,
        palette: WeatherPalette
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val quietRef = quietRefColor(palette)
        val cardBg = palette.colorAt(WeatherPalettes.CARD_BG)
        val softDim = blendColor(cardBg, dim, 0.78f)
        val dotCol = blendColor(cardBg, palette.colorAt(WeatherPalettes.STRUCT_MID), 0.60f)
        val pastCol = palette.colorAt(WeatherPalettes.WATER_HI)
        val fcCol = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val alert = palette.colorAt(WeatherPalettes.ALERT)
        val softAlert = blendColor(cardBg, alert, 0.78f)

        BitmapFonts.drawText(buf, "BARO/TEMP", x + 7, y + 5, text)
        val fcLbl = "+48H"
        val pastLbl = "-48H"
        val fcLblW = BitmapFonts.measure(fcLbl)
        val pastLblW = BitmapFonts.measure(pastLbl)
        val fcTextRight = x + w - 7
        val fcSwatchX = fcTextRight - fcLblW - 7
        val pastTextRight = fcSwatchX - 6
        val pastSwatchX = pastTextRight - pastLblW - 7
        buf.fillRect(pastSwatchX, y + 7, 5, 2, pastCol)
        BitmapFonts.drawText(buf, pastLbl, pastTextRight, y + 5, dim, align = BitmapFonts.Align.RIGHT)
        buf.fillRect(fcSwatchX, y + 7, 5, 2, fcCol)
        BitmapFonts.drawText(buf, fcLbl, fcTextRight, y + 5, dim, align = BitmapFonts.Align.RIGHT)
        val qx0 = x + 27
        val qy0 = y + 19
        val qw = (w - 36).coerceAtLeast(40)
        val qh = (h - 34).coerceAtLeast(40)
        val qx1 = qx0 + qw
        val qy1 = qy0 + qh

        val allT = phasePoints.map { it.tempC } + phaseCloud.map { it.tempC } + refTempC
        val allP = phasePoints.map { it.pressureHpa } + phaseCloud.map { it.pressureHpa } + refPresHpa
        val minT = (allT.minOrNull() ?: (refTempC - 6.0)) - 1.0
        val maxT = (allT.maxOrNull() ?: (refTempC + 6.0)) + 1.0
        val spanT = (maxT - minT).coerceAtLeast(4.0)
        val minP = (allP.minOrNull() ?: 996.0) - 2.0
        val maxP = (allP.maxOrNull() ?: 1028.0) + 2.0
        val spanP = (maxP - minP).coerceAtLeast(10.0)

        fun tX(t: Double): Int = qx0 + (((t - minT) / spanT) * qw).roundToInt().coerceIn(0, qw)
        fun pY(p: Double): Int = qy1 - (((p - minP) / spanP) * qh).roundToInt().coerceIn(0, qh)

        val cx = tX(refTempC)
        val cy = pY(refPresHpa)
        buf.strokeRect(qx0, qy0, qw + 1, qh + 1, hairline)
        buf.drawDashedHLine(qx0 + 1, qx1 - 1, cy, quietRef, dash = 2, step = 5)
        buf.drawDashedVLine(cx, qy0 + 1, qy1 - 1, quietRef, dash = 2, step = 5)

        BitmapFonts.drawText(buf, "COLD HI", qx0 + 3, qy0 + 3, softDim)
        BitmapFonts.drawText(buf, "WARM HI", qx1 - 2, qy0 + 3, softDim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "STORM LO", qx0 + 3, qy1 - 9, softAlert)
        BitmapFonts.drawText(buf, "HUMID LO", qx1 - 2, qy1 - 9, softDim, align = BitmapFonts.Align.RIGHT)

        BitmapFonts.drawText(buf, "${maxP.roundToInt()}", qx0 - 3, qy0, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${minP.roundToInt()}", qx0 - 3, qy1 - 6, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${minT.roundToInt()}°", qx0, qy1 + 4, dim)
        BitmapFonts.drawText(buf, "${maxT.roundToInt()}°", qx1, qy1 + 4, dim, align = BitmapFonts.Align.RIGHT)

        // Empirical 30D density dots
        for (dot in phaseCloud) {
            buf.fillRect(tX(dot.tempC), pY(dot.pressureHpa), 2, 2, dotCol)
        }

        if (phasePoints.size >= 2) {
            val pastSegIndices = mutableListOf<Int>()
            val fcSegIndices = mutableListOf<Int>()
            for (i in 0 until phasePoints.lastIndex) {
                if (!phasePoints[i + 1].isForecast) pastSegIndices.add(i) else fcSegIndices.add(i)
            }

            // Pass 1: Continuous age-graded past trail (-48h -> NOW)
            val pastDenom = (pastSegIndices.size - 1).coerceAtLeast(1).toFloat()
            for ((k, i) in pastSegIndices.withIndex()) {
                val frac = k.toFloat() / pastDenom
                val col = blendColor(cardBg, pastCol, 0.42f + 0.58f * frac)
                val a = phasePoints[i]
                val b = phasePoints[i + 1]
                val ax = tX(a.tempC)
                val ay = pY(a.pressureHpa)
                val bx = tX(b.tempC)
                val by = pY(b.pressureHpa)
                buf.drawLine(ax, ay, bx, by, col)
                if (frac >= 0.5f) {
                    buf.drawLine(ax, ay + 1, bx, by + 1, col)
                }
            }

            // Pass 2: Continuous 1px forecast polyline (NOW -> +48h)
            val fcDenom = (fcSegIndices.size - 1).coerceAtLeast(1).toFloat()
            for ((k, i) in fcSegIndices.withIndex()) {
                val frac = k.toFloat() / fcDenom
                val col = blendColor(cardBg, fcCol, 1.0f - 0.28f * frac)
                val a = phasePoints[i]
                val b = phasePoints[i + 1]
                buf.drawLine(tX(a.tempC), pY(a.pressureHpa), tX(b.tempC), pY(b.pressureHpa), col)
            }

            // +48h endpoint marker
            val lastPt = phasePoints.last()
            if (lastPt.isForecast) {
                val ex = tX(lastPt.tempC)
                val ey = pY(lastPt.pressureHpa)
                buf.fillRect(ex - 2, ey - 2, 5, 5, palette.colorAt(WeatherPalettes.OUTLINE))
                buf.fillRect(ex - 1, ey - 1, 3, 3, fcCol)
            }

            // NOW marker drawn last so it always sits cleanly on top
            val nowPt = phasePoints.minByOrNull { abs(it.relH) }
            if (nowPt != null) {
                val nx = tX(nowPt.tempC)
                val ny = pY(nowPt.pressureHpa)
                buf.fillRect(nx - 3, ny - 3, 7, 7, palette.colorAt(WeatherPalettes.OUTLINE))
                buf.fillRect(nx - 2, ny - 2, 5, 5, hi)
            }
        } else {
            BitmapFonts.drawText(buf, "NO PHASE DATA", qx0 + qw / 2, qy0 + qh / 2 - 3, text, align = BitmapFonts.Align.CENTER)
        }
        // Label vertical dashed crosshair with 30D median temperature
        BitmapFonts.drawText(buf, "MED ${refTempC.roundToInt()}°", (qx0 + qx1) / 2, qy1 + 4, dim, align = BitmapFonts.Align.CENTER)
    }

    /** Hybrid WEEK ribbon: 7 aligned day headers over continuous 3h Temp/Rain + 30D P10-P90 + MSLP/Gust wave. */
    fun drawWeekRibbon(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        forecastDays: List<ForecastDay>,
        ribbon: List<RibbonPoint>,
        refP10: Double?,
        refP90: Double?,
        palette: WeatherPalette,
        historyError: String? = null
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val subDiv = subDividerColor(palette)
        val quietRef = quietRefColor(palette)
        val nowCol = nowSpineColor(palette)
        val structMid = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val cardBg = palette.colorAt(WeatherPalettes.CARD_BG)
        val precipCol = palette.colorAt(WeatherPalettes.PRECIP)
        val precipDim = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val alert = palette.colorAt(WeatherPalettes.ALERT)

        if (ribbon.size < 2) {
            drawPanelFrame(buf, x, y, w, h, palette)
            BitmapFonts.drawText(buf, "LOADING 7D RIBBON...", x + w / 2, y + h / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            if (!historyError.isNullOrBlank()) {
                BitmapFonts.drawText(
                    buf,
                    historyError.uppercase().take(48),
                    x + w / 2,
                    y + h / 2 + 10,
                    alert,
                    align = BitmapFonts.Align.CENTER
                )
            }
            return
        }

        val gap = 6
        val hTop = ((h - gap) * 0.65).roundToInt().coerceAtLeast(140)
        val bCardY = y + hTop + gap
        val bCardH = (y + h - bCardY).coerceAtLeast(64)

        val px0 = x + 33
        val pw = (w - 43).coerceAtLeast(20)
        val xs = IntArray(ribbon.size) { i -> px0 + (i.toDouble() / (ribbon.size - 1) * pw).roundToInt() }
        val nowIdx = ribbon.indexOfLast { !it.isForecast }.coerceIn(0, ribbon.lastIndex)
        val nowX = xs[nowIdx]

        // --- TOP CARD: 7 aligned day headers + 3h Temp/Rain vs 30D P10-P90 ---
        drawPanelFrame(buf, x, y, w, hTop, palette)
        val hdrH = 46
        val hdrBot = y + hdrH
        val cols = forecastDays.take(7)
        if (cols.isNotEmpty()) {
            val colSpan = (px0 + pw - nowX).coerceAtLeast(cols.size * 20)
            for (d in cols.indices) {
                val cx0 = nowX + (d * colSpan) / cols.size
                val cx1 = nowX + ((d + 1) * colSpan) / cols.size
                if (d > 0) buf.fillRect(cx0, y + 3, 1, hdrH - 6, hairline)
                val midX = (cx0 + cx1) / 2
                val fd = cols[d]
                BitmapFonts.drawText(buf, fd.label, midX, y + 6, if (d == 0) hi else text, align = BitmapFonts.Align.CENTER)
                drawMiniWeatherIcon(buf, midX, y + 23, fd.weatherCode, palette)
                val hiStr = fd.tempMax?.roundToInt()?.toString() ?: "--"
                val loStr = fd.tempMin?.roundToInt()?.toString() ?: "--"
                BitmapFonts.drawText(buf, "$hiStr°/$loStr°", midX, y + 36, dim, align = BitmapFonts.Align.CENTER)
            }
        }
        if (nowX - px0 >= 32) {
            val midPast = (px0 + nowX) / 2
            BitmapFonts.drawText(buf, "-2D", midPast, y + 17, dim, align = BitmapFonts.Align.CENTER)
            BitmapFonts.drawText(buf, "PAST", midPast, y + 27, dim, align = BitmapFonts.Align.CENTER)
        }
        buf.fillRect(x + 6, hdrBot, w - 12, 1, subDiv)

        val mTop = hdrBot + 1
        val mBot = y + hTop - 1
        val py0 = mTop + 17
        val py1 = mBot - 8
        val ph = (py1 - py0).coerceAtLeast(24)
        val allT = ribbon.mapNotNull { it.tempC } + listOfNotNull(refP10, refP90, 0.0)
        val minT = ((allT.minOrNull() ?: -4.0) - 1.5).toInt().toDouble()
        val maxT = ((allT.maxOrNull() ?: 12.0) + 1.5).toInt().toDouble()
        val spanT = (maxT - minT).coerceAtLeast(4.0)
        fun tY(v: Double): Int = py1 - (((v - minT) / spanT) * ph).roundToInt().coerceIn(0, ph)

        BitmapFonts.drawText(buf, "3H TEMP + RAIN VS 30D P10-P90", x + 8, mTop + 4, text)
        if (refP10 != null && refP90 != null) {
            val y90 = tY(refP90)
            val y10 = tY(refP10)
            buf.fillRect(px0, y90, pw, (y10 - y90).coerceAtLeast(2), blendColor(cardBg, structMid, 0.24f))
        }
        if (0.0 in minT..maxT) buf.drawDashedHLine(px0, px0 + pw, tY(0.0), quietRef, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "${maxT.roundToInt()}°", px0 - 4, py0 - 2, dim, align = BitmapFonts.Align.RIGHT)
        if (0.0 in minT..maxT) BitmapFonts.drawText(buf, "0°", px0 - 4, tY(0.0) - 3, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${minT.roundToInt()}°", px0 - 4, py1 - 6, dim, align = BitmapFonts.Align.RIGHT)

        val maxP = (ribbon.maxOfOrNull { it.precipMm } ?: 0.0).coerceAtLeast(1.5)
        for (i in ribbon.indices) {
            val pr = ribbon[i].precipMm
            if (pr <= 0.1) continue
            val bh = ((pr / maxP) * ph * 0.42).roundToInt().coerceAtLeast(2)
            buf.fillRect(xs[i] - 2, py1 - bh, 4, bh, precipDim)
            buf.fillRect(xs[i] - 2, py1 - bh, 4, 1, precipCol)
        }
        for (i in 0 until ribbon.lastIndex) {
            val t1 = ribbon[i].tempC ?: continue
            val t2 = ribbon[i + 1].tempC ?: continue
            val (cCore, cHi) = thermalCurveColors(palette, (t1 + t2) * 0.5)
            val lCol = blendColor(cCore, cHi, 0.25f)
            buf.drawLine(xs[i], tY(t1), xs[i + 1], tY(t2), lCol)
            buf.drawLine(xs[i], tY(t1) + 1, xs[i + 1], tY(t2) + 1, lCol)
        }
        buf.drawDashedVLine(nowX, y + 2, py1, nowCol, dash = 1, step = 4)

        // --- BOTTOM CARD: Continuous 9D MSLP wave & gust peaks ---
        drawPanelFrame(buf, x, bCardY, w, bCardH, palette)
        val bpy0 = bCardY + 17
        val bpy1 = bCardY + bCardH - 16
        val bph = (bpy1 - bpy0).coerceAtLeast(18)
        val pVals = ribbon.mapNotNull { it.pressureHpa }
        val minP = ((pVals.minOrNull() ?: 996.0) - 2.0).coerceAtMost(1008.0)
        val maxPBaro = ((pVals.maxOrNull() ?: 1024.0) + 2.0).coerceAtLeast(1018.0)
        val spanP = (maxPBaro - minP).coerceAtLeast(6.0)
        fun pY(v: Double): Int = bpy1 - (((v - minP) / spanP) * bph).roundToInt().coerceIn(0, bph)

        BitmapFonts.drawText(buf, "9-DAY MSLP WAVE & GUSTS", x + 8, bCardY + 5, text)
        BitmapFonts.drawText(buf, "GUSTS >40", x + w - 8, bCardY + 5, alert, align = BitmapFonts.Align.RIGHT)
        buf.drawDashedHLine(px0, px0 + pw, pY(1013.25), quietRef, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "${maxPBaro.roundToInt()}", px0 - 4, bpy0 - 2, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${minP.roundToInt()}", px0 - 4, bpy1 - 5, dim, align = BitmapFonts.Align.RIGHT)

        for (i in ribbon.indices) {
            val g = ribbon[i].gustKmh ?: 0.0
            if (g <= 25.0) continue
            val gh = (((g - 18.0) / 48.0) * bph).roundToInt().coerceIn(2, bph)
            buf.fillRect(xs[i] - 1, bpy1 - gh, 2, gh, if (g >= 40.0) alert else precipDim)
        }
        for (i in 0 until ribbon.lastIndex) {
            val p1 = ribbon[i].pressureHpa ?: continue
            val p2 = ribbon[i + 1].pressureHpa ?: continue
            buf.drawLine(xs[i], pY(p1), xs[i + 1], pY(p2), core)
            buf.drawLine(xs[i], pY(p1) + 1, xs[i + 1], pY(p2) + 1, core)
        }
        buf.fillRect(px0, bpy1, pw + 1, 1, hairline)
        buf.drawDashedVLine(nowX, bpy0, bpy1, nowCol, dash = 1, step = 4)

        BitmapFonts.drawText(buf, "NOW", nowX, bpy1 + 4, text, align = BitmapFonts.Align.CENTER)
        BitmapFonts.drawText(buf, "-2D", px0, bpy1 + 4, dim)
        BitmapFonts.drawText(buf, "+7D", px0 + pw, bpy1 + 4, dim, align = BitmapFonts.Align.RIGHT)
    }

    /** 30D daily bars or full-res 365D Tufte whiskers over 1st-harmonic seasonal normal + anomaly stripe. */
    fun drawHarmonicBarsWithStripe(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        bars: List<DailyBar>,
        summary: com.weatherstation.core.HistorySummary?,
        palette: WeatherPalette,
        title: String,
        showStripe: Boolean = true,
        showSigmaBand: Boolean = false
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val quietRef = quietRefColor(palette)
        val structMid = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val refCol = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val cardBg = palette.colorAt(WeatherPalettes.CARD_BG)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val water = palette.colorAt(WeatherPalettes.WATER)
        val precipDim = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val alert = palette.colorAt(WeatherPalettes.ALERT)
        val warmCol = if (palette.id == WeatherPalettes.WORKSHOP_DAY.id) core else hi

        BitmapFonts.drawText(buf, title, x + 8, y + 5, text)
        val hiLbl = summary?.hiC?.let { "HI ${it.roundToInt()}° ${summary.hiDate ?: ""}" } ?: ""
        val loLbl = summary?.loC?.let { "LO ${it.roundToInt()}° ${summary.loDate ?: ""}" } ?: ""
        val extStr = "$hiLbl  $loLbl".trim()
        val extW = if (extStr.isNotEmpty()) BitmapFonts.measure(extStr) else 0
        if (extStr.isNotEmpty()) {
            BitmapFonts.drawText(buf, extStr, x + w - 8, y + 5, dim, align = BitmapFonts.Align.RIGHT)
        }

        // Inline header key (NORM line / WARM bar / COLD bar)
        val extLeft = if (extStr.isNotEmpty()) x + w - 8 - extW else x + w - 8
        if (w >= 460) {
            var lx = x + 8 + BitmapFonts.measure(title) + 12
            val legEnd = lx + 120
            if (legEnd < extLeft - 6) {
                buf.fillRect(lx, y + 8, 7, 1, snow)
                lx += 9
                BitmapFonts.drawText(buf, "NORM", lx, y + 5, dim)
                lx += BitmapFonts.measure("NORM") + 8

                buf.fillRect(lx, y + 6, 5, 5, warmCol)
                lx += 7
                BitmapFonts.drawText(buf, "WARM", lx, y + 5, dim)
                lx += BitmapFonts.measure("WARM") + 8

                buf.fillRect(lx, y + 6, 5, 5, water)
                lx += 7
                BitmapFonts.drawText(buf, "COLD", lx, y + 5, dim)
            }
        }

        val padL = 32
        val padR = 10
        val stripeH = if (showStripe) 7 else 0
        val dateH = 11
        val px0 = x + padL
        val py0 = y + 18
        val pw = (w - padL - padR).coerceAtLeast(16)
        val py1 = y + h - stripeH - dateH - 3
        val ph = (py1 - py0).coerceAtLeast(24)

        if (bars.isEmpty()) {
            BitmapFonts.drawText(buf, "NO ARCHIVE DATA", px0 + pw / 2, py0 + ph / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            return
        }

        val allT = bars.flatMap { listOfNotNull(it.tempMin, it.tempMax, it.normC) } + 0.0
        val minT = ((allT.minOrNull() ?: -4.0) - 1.5).toInt().toDouble()
        val maxT = ((allT.maxOrNull() ?: 16.0) + 1.5).toInt().toDouble()
        val spanT = (maxT - minT).coerceAtLeast(4.0)
        fun tY(v: Double): Int = py1 - (((v - minT) / spanT) * ph).roundToInt().coerceIn(0, ph)

        if (0.0 in minT..maxT) buf.drawDashedHLine(px0, px0 + pw, tY(0.0), quietRef, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "${maxT.roundToInt()}°", px0 - 4, py0 - 2, dim, align = BitmapFonts.Align.RIGHT)
        if (0.0 in minT..maxT) BitmapFonts.drawText(buf, "0°", px0 - 4, tY(0.0) - 3, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "${minT.roundToInt()}°", px0 - 4, py1 - 6, dim, align = BitmapFonts.Align.RIGHT)

        val isDense = bars.size > 60
        val bw = if (isDense) 1 else (pw / bars.size - 3).coerceIn(3, 14)
        val sigma = summary?.normSigmaC ?: 3.0

        // Optional ±1σ harmonic normal band behind whiskers
        if (showSigmaBand) {
            val bandCol = blendColor(cardBg, structMid, 0.30f)
            for (i in bars.indices) {
                val nm = bars[i].normC ?: continue
                val sx = px0 + (i.toDouble() / maxOf(1, bars.lastIndex) * pw).roundToInt()
                val yTop = tY(nm + sigma)
                val yBot = tY(nm - sigma)
                buf.fillRect(sx, yTop, 2, (yBot - yTop).coerceAtLeast(2), bandCol)
            }
        }

        // Daily bars / whiskers + normal line + compact anomaly stripe (no precip bars)
        var prevNx = 0
        var prevNy = 0
        var normStarted = false
        for (i in bars.indices) {
            val b = bars[i]
            val sx = px0 + (i.toDouble() / maxOf(1, bars.lastIndex) * (pw - bw)).roundToInt()
            val lo = b.tempMin
            val hiVal = b.tempMax
            val anom = b.anomC ?: ((b.tempMean ?: 0.0) - (b.normC ?: 0.0))

            if (lo != null && hiVal != null) {
                val yH = tY(hiVal)
                val yL = tY(lo)
                val barCol = when {
                    anom >= 0.5 -> warmCol
                    anom <= -0.5 -> water
                    else -> refCol
                }
                buf.fillRect(sx, yH, bw, (yL - yH).coerceAtLeast(2), barCol)
            }
            val nm = b.normC
            if (nm != null) {
                val nx = sx + bw / 2
                val ny = tY(nm)
                if (normStarted) buf.drawLine(prevNx, prevNy, nx, ny, snow)
                prevNx = nx
                prevNy = ny
                normStarted = true
            }
            if (showStripe) {
                val sy = py1 + 2
                val sc = when {
                    anom >= 2.2 -> alert
                    anom >= 0.6 -> core
                    anom <= -2.2 -> water
                    anom <= -0.6 -> precipDim
                    else -> hairline
                }
                val sw = if (isDense) 2 else (bw + 2)
                buf.fillRect(sx, sy, sw, 5, sc)
            }
        }
        buf.fillRect(px0, py1, pw + 1, 1, hairline)

        // Explicit X-axis date ticks
        val labelY = py1 + stripeH + 4
        if (!isDense) {
            val n = bars.size
            val indices = linkedSetOf(0, n / 4, n / 2, (n * 3) / 4, n - 1).filter { it in bars.indices }
            for ((pos, idx) in indices.withIndex()) {
                val b = bars[idx]
                val sx = px0 + (idx.toDouble() / maxOf(1, bars.lastIndex) * (pw - bw)).roundToInt()
                val tx = sx + bw / 2
                buf.fillRect(tx, py1 + 1, 1, 2, hairline)
                val lbl = formatDayKeyShort(b.dayKey, b.label)
                when (pos) {
                    0 -> BitmapFonts.drawText(buf, lbl, px0, labelY, dim, align = BitmapFonts.Align.LEFT)
                    indices.lastIndex -> BitmapFonts.drawText(buf, lbl, px0 + pw, labelY, dim, align = BitmapFonts.Align.RIGHT)
                    else -> BitmapFonts.drawText(buf, lbl, tx, labelY, dim, align = BitmapFonts.Align.CENTER)
                }
            }
        } else {
            var lastMonth = ""
            var lastLabelX = -100
            for (i in bars.indices) {
                val dk = bars[i].dayKey
                val mm = if (dk.length >= 7) dk.substring(5, 7) else continue
                if (i == 0 || mm != lastMonth) {
                    lastMonth = mm
                    val sx = px0 + (i.toDouble() / maxOf(1, bars.lastIndex) * (pw - bw)).roundToInt()
                    val mLbl = monthAbbrev(dk) ?: continue
                    if (sx - lastLabelX >= 26 && sx + BitmapFonts.measure(mLbl) <= px0 + pw + 2) {
                        buf.fillRect(sx, py1 + 1, 1, 2, hairline)
                        BitmapFonts.drawText(buf, mLbl, sx, labelY, dim, align = BitmapFonts.Align.LEFT)
                        lastLabelX = sx
                    }
                }
            }
        }
    }

    private fun monthAbbrev(dayKey: String): String? {
        if (dayKey.length < 7) return null
        val m = dayKey.substring(5, 7).toIntOrNull() ?: return null
        val months = arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
        return months.getOrNull(m - 1)
    }

    private fun formatDayKeyShort(dayKey: String, fallback: String): String {
        val mLbl = monthAbbrev(dayKey)
        val dd = if (dayKey.length >= 10) dayKey.substring(8, 10) else ""
        return if (mLbl != null && dd.isNotEmpty()) "$mLbl $dd" else fallback
    }

    /** 30D x 24H Diurnal Thermal Fingerprint with crisp 0°C pixel contour. */
    fun drawThermalHeatmap30x24(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        matrix: List<List<Double?>>,
        palette: WeatherPalette,
        historyError: String? = null
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        val alert = palette.colorAt(WeatherPalettes.ALERT)
        BitmapFonts.drawText(buf, "30D × 24H THERMAL (0°C CONTOUR)", x + 8, y + 5, text)

        val mx0 = x + 28
        val my0 = y + 18
        val mw = (w - 36).coerceAtLeast(30)
        val mh = (h - 32).coerceAtLeast(24)
        if (matrix.isEmpty()) {
            BitmapFonts.drawText(buf, "COLLECTING HOURLY MATRIX", mx0 + mw / 2, my0 + mh / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            if (!historyError.isNullOrBlank()) {
                BitmapFonts.drawText(
                    buf,
                    historyError.uppercase().take(48),
                    mx0 + mw / 2,
                    my0 + mh / 2 + 10,
                    alert,
                    align = BitmapFonts.Align.CENTER
                )
            }
            return
        }
        val days = matrix.size
        val cw = (mw / days).coerceAtLeast(2)
        val ch = (mh / 24).coerceAtLeast(2)
        val usedW = cw * days
        val usedH = ch * 24

        for (d in 0 until days) {
            val row = matrix[d]
            for (hr in 0 until minOf(24, row.size)) {
                val t = row[hr] ?: continue
                val cx = mx0 + d * cw
                val cy = my0 + (23 - hr) * ch
                buf.fillRect(cx, cy, cw, ch, heatBinColor(palette, t))
                if (t <= 0.0) {
                    val above = if (hr < row.lastIndex) row[hr + 1] else null
                    val left = if (d > 0 && hr < matrix[d - 1].size) matrix[d - 1][hr] else null
                    if (above != null && above > 0.0) buf.fillRect(cx, cy, cw, 1, snow)
                    if (left != null && left > 0.0) buf.fillRect(cx, cy, 1, ch, snow)
                }
            }
        }
        buf.strokeRect(mx0 - 1, my0 - 1, usedW + 2, usedH + 2, hairline)
        BitmapFonts.drawText(buf, "24H", mx0 - 4, my0, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "12H", mx0 - 4, my0 + usedH / 2 - 3, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "00H", mx0 - 4, my0 + usedH - 6, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "-30D", mx0, my0 + usedH + 3, dim)
        BitmapFonts.drawText(buf, "TODAY", mx0 + usedW, my0 + usedH + 3, text, align = BitmapFonts.Align.RIGHT)
    }

    /** 30D Hydrology & Air-Mass panel: cumulative rain vs linear pace + streaks + DP comfort. */
    fun drawHydroPanel(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        bars: List<DailyBar>,
        stats: RegimeStats?,
        palette: WeatherPalette
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val subDiv = subDividerColor(palette)
        val quietRef = quietRefColor(palette)
        val precipCol = palette.colorAt(WeatherPalettes.PRECIP)
        val water = palette.colorAt(WeatherPalettes.WATER)
        val waterHi = palette.colorAt(WeatherPalettes.WATER_HI)
        val nature = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val alert = palette.colorAt(WeatherPalettes.ALERT)

        BitmapFonts.drawText(buf, "HYDROLOGY & AIR MASS", x + 8, y + 5, text)
        val cx0 = x + 10
        val cy0 = y + 20
        val cw = (w - 20).coerceAtLeast(30)
        val ch = (h - 88).coerceAtLeast(34)
        val cy1 = cy0 + ch

        val cums = bars.mapNotNull { it.cumPrecipMm }
        val maxC = (cums.maxOrNull() ?: 20.0).coerceAtLeast(10.0) * 1.15
        drawDashedLine(buf, cx0, cy1, cx0 + cw, cy0 + 4, quietRef, dash = 3, step = 6)
        if (cums.size >= 2) {
            for (i in 0 until cums.lastIndex) {
                val x1 = cx0 + (i.toDouble() / cums.lastIndex * cw).roundToInt()
                val x2 = cx0 + ((i + 1).toDouble() / cums.lastIndex * cw).roundToInt()
                val y1 = cy1 - ((cums[i] / maxC) * ch).roundToInt()
                val y2 = cy1 - ((cums[i + 1] / maxC) * ch).roundToInt()
                buf.drawLine(x1, y1, x2, y2, precipCol)
                buf.drawLine(x1, y1 + 1, x2, y2 + 1, precipCol)
            }
        }
        buf.fillRect(cx0, cy1, cw + 1, 1, hairline)
        BitmapFonts.drawText(buf, "CUM 30D", cx0, cy0 - 1, dim)
        BitmapFonts.drawText(buf, "${(cums.lastOrNull() ?: 0.0).roundToInt()}MM", cx0 + cw, cy0 - 1, waterHi, align = BitmapFonts.Align.RIGHT)

        val dryStr = if ((stats?.wetStreakDays ?: 0) > 0) "WET STREAK: ${stats!!.wetStreakDays}D" else "DRY STREAK: ${stats?.dryStreakDays ?: 0}D"
        val wetDays = bars.count { it.precipMm >= 0.5 }
        BitmapFonts.drawText(buf, dryStr, cx0, cy1 + 7, if ((stats?.wetStreakDays ?: 0) > 0) waterHi else core)
        BitmapFonts.drawText(buf, "WET: ${wetDays}D", x + w - 10, cy1 + 7, precipCol, align = BitmapFonts.Align.RIGHT)

        buf.fillRect(cx0, cy1 + 17, cw, 1, subDiv)
        val by = cy1 + 21
        val dryP = stats?.dpDryPct ?: 0
        val comfP = stats?.dpComfPct ?: 0
        val mugP = stats?.dpMuggyPct ?: 0
        BitmapFonts.drawText(buf, "DEW-POINT COMFORT", cx0, by, dim)
        val wDry = ((dryP / 100.0) * cw).roundToInt()
        val wComf = ((comfP / 100.0) * cw).roundToInt()
        buf.fillRect(cx0, cy1 + 31, wDry, 7, water)
        buf.fillRect(cx0 + wDry, cy1 + 31, wComf, 7, nature)
        buf.fillRect(cx0 + wDry + wComf, cy1 + 31, (cw - wDry - wComf).coerceAtLeast(0), 7, alert)
        BitmapFonts.drawText(buf, "DRY $dryP%", cx0, cy1 + 41, waterHi)
        BitmapFonts.drawText(buf, "COMF $comfP%", x + w / 2, cy1 + 41, nature, align = BitmapFonts.Align.CENTER)
        BitmapFonts.drawText(buf, "MUG $mugP%", x + w - 10, cy1 + 41, alert, align = BitmapFonts.Align.RIGHT)

        val dtrStr = stats?.medianDtrC?.let { "MED DTR ${BitmapFonts.formatOneDecimal(it)}°C" } ?: "MED DTR --"
        BitmapFonts.drawText(buf, dtrStr, cx0, y + h - 12, dim)
    }

    /** Adaptive 24H Probe-vs-API diurnal microclimate bias chart + battery/RSSI health. */
    fun drawProbeBiasPanel(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        bias24h: List<Double?>,
        health: ProbeHealth?,
        palette: WeatherPalette
    ) {
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val subDiv = subDividerColor(palette)
        val quietRef = quietRefColor(palette)
        val nature = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val water = palette.colorAt(WeatherPalettes.WATER)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)

        BitmapFonts.drawText(buf, "PROBE − API BIAS", x + 8, y + 5, nature)
        BitmapFonts.drawText(buf, "LIVE", x + w - 8, y + 5, hi, align = BitmapFonts.Align.RIGHT)

        val bx0 = x + 26
        val by0 = y + 22
        val bw = (w - 34).coerceAtLeast(24)
        val bh = (h - 68).coerceAtLeast(32)
        val midY = by0 + bh / 2
        buf.drawDashedHLine(bx0, bx0 + bw, midY, quietRef, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "+2°", bx0 - 4, by0, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "0°", bx0 - 4, midY - 3, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "-2°", bx0 - 4, by0 + bh - 6, dim, align = BitmapFonts.Align.RIGHT)

        val barW = (bw / 24 - 2).coerceAtLeast(3)
        for (hr in 0 until minOf(24, bias24h.size)) {
            val v = bias24h[hr] ?: continue
            val px = bx0 + (hr.toDouble() / 24.0 * bw).roundToInt() + 1
            val len = ((abs(v).coerceAtMost(2.5) / 2.5) * (bh / 2)).roundToInt().coerceAtLeast(2)
            buf.fillRect(px, if (v >= 0) midY - len else midY, barW, len, if (v >= 0) core else water)
        }
        BitmapFonts.drawText(buf, "00H", bx0, by0 + bh + 4, dim)
        BitmapFonts.drawText(buf, "12H", bx0 + bw / 2, by0 + bh + 4, dim, align = BitmapFonts.Align.CENTER)
        BitmapFonts.drawText(buf, "23H", bx0 + bw, by0 + bh + 4, dim, align = BitmapFonts.Align.RIGHT)

        buf.fillRect(x + 8, y + h - 26, w - 16, 1, subDiv)
        val batStr = health?.batteryV?.let { "${BitmapFonts.formatOneDecimal(it)}V" } ?: "--V"
        val rssiStr = health?.rssiDbm?.let { "${it}DBM" } ?: "--"
        val covStr = health?.let { "${it.coveragePct.roundToInt()}% OK" } ?: "--"
        BitmapFonts.drawText(buf, "BAT $batStr  $rssiStr", x + 8, y + h - 16, nature)
        BitmapFonts.drawText(buf, covStr, x + w - 8, y + h - 16, dim, align = BitmapFonts.Align.RIGHT)
    }

    /** 12-month precip bars + overlaid cumulative annual rain mass curve. */
    fun drawMonthlyPrecipWithMass(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        months: List<MonthlyPrecip>,
        bars: List<DailyBar>,
        palette: WeatherPalette
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val pCol = palette.colorAt(WeatherPalettes.PRECIP)
        val pDim = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val pHi = palette.colorAt(WeatherPalettes.WATER_HI)
        val snow = palette.colorAt(WeatherPalettes.SNOW)

        BitmapFonts.drawText(buf, "MONTHLY PRECIP + CUMULATIVE MASS", x + 8, y + 5, text)
        val total = bars.lastOrNull()?.cumPrecipMm ?: months.sumOf { it.precipMm }
        BitmapFonts.drawText(buf, "${total.roundToInt()}MM", x + w - 8, y + 4, pHi, align = BitmapFonts.Align.RIGHT)

        val px0 = x + 32
        val py0 = y + 17
        val pw = (w - 42).coerceAtLeast(16)
        val py1 = y + h - 14
        val ph = (py1 - py0).coerceAtLeast(18)
        if (months.isEmpty()) {
            BitmapFonts.drawText(buf, "NO MONTHLY DATA", px0 + pw / 2, py0 + ph / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            return
        }
        val maxMm = (months.maxOfOrNull { it.precipMm } ?: 20.0).coerceAtLeast(10.0)
        BitmapFonts.drawText(buf, "${maxMm.roundToInt()}", px0 - 4, py0 - 1, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "0", px0 - 4, py1 - 6, dim, align = BitmapFonts.Align.RIGHT)

        val slotW = pw.toDouble() / months.size
        val bw = (slotW - 8.0).roundToInt().coerceIn(8, 34)
        for (i in months.indices) {
            val m = months[i]
            val cx = px0 + ((i + 0.5) * slotW).roundToInt()
            val bh = ((m.precipMm / maxMm) * ph).roundToInt().coerceAtLeast(if (m.precipMm > 0) 3 else 1)
            val isMax = m.precipMm >= maxMm - 0.01 && maxMm > 0.0
            buf.fillRect(cx - bw / 2, py1 - bh, bw, bh, if (isMax) pCol else pDim)
            buf.fillRect(cx - bw / 2, py1 - bh, bw, 2, if (isMax) pHi else pCol)
            BitmapFonts.drawText(buf, m.label.take(1), cx, py1 + 3, if (isMax) pHi else dim, align = BitmapFonts.Align.CENTER)
        }

        // Cumulative mass curve overlay (right-normalized)
        val cums = bars.mapNotNull { it.cumPrecipMm }
        if (cums.size >= 2) {
            val maxCum = cums.last().coerceAtLeast(1.0) * 1.05
            val step = maxOf(1, cums.size / 120)
            var i = 0
            while (i + step < cums.size) {
                val x1 = px0 + (i.toDouble() / cums.lastIndex * pw).roundToInt()
                val x2 = px0 + ((i + step).toDouble() / cums.lastIndex * pw).roundToInt()
                val y1 = py1 - ((cums[i] / maxCum) * ph).roundToInt()
                val y2 = py1 - ((cums[i + step] / maxCum) * ph).roundToInt()
                buf.drawLine(x1, y1, x2, y2, snow)
                i += step
            }
        }
        buf.fillRect(px0, py1, pw + 1, 1, hairline)
    }

    fun drawWindCompass(
        buf: PixelBuffer,
        cx: Int,
        cy: Int,
        r: Int,
        windDeg: Int,
        palette: WeatherPalette
    ) {
        val ring = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        buf.drawCircleOutline(cx, cy, r, ring, steps = 28)
        buf.fillRect(cx - 1, cy - r - 1, 3, 2, dim)
        val rad = ((windDeg - 90.0) * PI) / 180.0
        val tipX = cx + (cos(rad) * (r - 2)).roundToInt()
        val tipY = cy + (sin(rad) * (r - 2)).roundToInt()
        val tailX = cx - (cos(rad) * (r * 0.45)).roundToInt()
        val tailY = cy - (sin(rad) * (r * 0.45)).roundToInt()
        buf.drawLine(tailX, tailY, tipX, tipY, core)
        buf.fillRect(tipX - 1, tipY - 1, 3, 3, hi)
        buf.setPixel(cx, cy, palette.colorAt(WeatherPalettes.TEXT))
    }

    fun drawMiniMoon(
        buf: PixelBuffer,
        cx: Int,
        cy: Int,
        r: Int,
        phase: Float,
        palette: WeatherPalette
    ) {
        val moonCol = palette.colorAt(WeatherPalettes.MOON)
        val bg = palette.colorAt(WeatherPalettes.CARD_BG)
        buf.fillCircle(cx, cy, r, moonCol)
        val illum = (1.0 - abs(phase - 0.5) * 2.0).toFloat()
        if (illum < 0.92f) {
            val offsetSign = if (phase < 0.5f) -1f else 1f
            val cutX = cx + (offsetSign * illum * r * 1.45f).roundToInt()
            buf.fillCircle(cutX, cy, r, bg)
        }
        buf.drawCircleOutline(cx, cy, r, palette.colorAt(WeatherPalettes.STRUCT_LIGHT), steps = 20)
    }

    fun drawMiniWeatherIcon(
        buf: PixelBuffer,
        cx: Int,
        cy: Int,
        weatherCode: Int,
        palette: WeatherPalette
    ) {
        val sun = palette.colorAt(WeatherPalettes.SUN)
        val cloudDk = palette.colorAt(WeatherPalettes.CLOUD_DARK)
        val cloudLt = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
        val rain = palette.colorAt(WeatherPalettes.PRECIP)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)

        val kind = WeatherSnapshot.precipKindForWmo(weatherCode)
        val hasCloud = weatherCode >= 2
        if (weatherCode in 0..2) {
            val sx = if (weatherCode == 0) cx else cx - 4
            val sy = if (weatherCode == 0) cy else cy - 3
            buf.fillCircle(sx, sy, 5, sun)
            buf.fillCircle(sx, sy, 3, hi)
        }
        if (hasCloud) {
            buf.fillRect(cx - 8, cy - 3, 18, 7, cloudDk)
            buf.fillRect(cx - 5, cy - 7, 10, 5, cloudDk)
            buf.fillRect(cx - 4, cy - 6, 8, 2, cloudLt)
        }
        when (kind) {
            PrecipKind.DRIZZLE, PrecipKind.RAIN -> {
                buf.drawLine(cx - 5, cy + 5, cx - 7, cy + 9, rain)
                buf.drawLine(cx, cy + 5, cx - 2, cy + 9, rain)
                buf.drawLine(cx + 5, cy + 5, cx + 3, cy + 9, rain)
            }
            PrecipKind.SNOW -> {
                buf.fillRect(cx - 6, cy + 6, 2, 2, snow)
                buf.fillRect(cx, cy + 7, 2, 2, snow)
                buf.fillRect(cx + 5, cy + 6, 2, 2, snow)
            }
            PrecipKind.STORM -> {
                buf.drawLine(cx + 1, cy + 4, cx - 2, cy + 8, hi)
                buf.drawLine(cx - 2, cy + 8, cx + 2, cy + 8, hi)
                buf.drawLine(cx + 2, cy + 8, cx - 1, cy + 12, sun)
            }
            PrecipKind.NONE -> Unit
        }
    }
}
