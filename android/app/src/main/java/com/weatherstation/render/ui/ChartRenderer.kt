package com.weatherstation.render.ui

import com.weatherstation.core.DailyBar
import com.weatherstation.core.DiurnalHour
import com.weatherstation.core.HourlyPoint
import com.weatherstation.core.MonthlyPrecip
import com.weatherstation.core.PrecipKind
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
 * Reusable pixel-art charting primitives for Split & Detail views.
 * Enforces 5x7 readable axis labels and strict palette indexing.
 */
object ChartRenderer {

    private fun blendColor(base: Int, tint: Int, alpha: Float): Int {
        val a = alpha.coerceIn(0f, 1f)
        val inv = 1f - a
        val r = (((base ushr 16) and 0xFF) * inv + ((tint ushr 16) and 0xFF) * a).roundToInt().coerceIn(0, 255)
        val g = (((base ushr 8) and 0xFF) * inv + ((tint ushr 8) and 0xFF) * a).roundToInt().coerceIn(0, 255)
        val b = ((base and 0xFF) * inv + (tint and 0xFF) * a).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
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

        // Unified thermal-tinted area fill under temperature curve (identical tone before & after NOW)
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

        // Faint hourly vertical ribs inside the thermal fill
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

        // Quiet dashed horizontal guides + solid baseline (drawn after fill so midpoint reads gently through)
        buf.drawDashedHLine(px0, px0 + pw, py0, gridCol, dash = 2, step = 5)
        buf.drawDashedHLine(px0, px0 + pw, midY, gridCol, dash = 2, step = 5)
        buf.fillRect(px0, py1, pw + 1, 1, gridCol)

        // Y-axis labels
        BitmapFonts.drawText(buf, "${maxT.roundToInt()}°", px0 - 4, py0 - 2, textDim, align = BitmapFonts.Align.RIGHT)
        if (ph >= 95) {
            val midT = ((minT + maxT) * 0.5).roundToInt()
            BitmapFonts.drawText(buf, "${midT}°", px0 - 4, midY - 3, textDim, align = BitmapFonts.Align.RIGHT)
        }
        BitmapFonts.drawText(buf, "${minT.roundToInt()}°", px0 - 4, py1 - 5, textDim, align = BitmapFonts.Align.RIGHT)

        // Precipitation bars (drawn over tinted fill, under curves)
        val bw = (pw / points.size - 4).coerceIn(4, 7)
        for (i in points.indices) {
            val pr = points[i].precipMm
            if (pr <= 0.0) continue
            val bx = (xs[i] - bw / 2).coerceIn(px0, px0 + pw - bw + 1)
            val bh = ((pr / maxP) * ph * 0.38).roundToInt().coerceAtLeast(3)
            buf.fillRect(bx, py1 - bh, bw, bh, precipDim)
            buf.fillRect(bx, py1 - bh, bw, 1, precipCol)
        }

        // Optional yesterday dashed reference curve
        if (showYesterday) {
            for (i in 0 until points.lastIndex) {
                val y1v = points[i].yestC ?: continue
                val y2v = points[i + 1].yestC ?: continue
                if (i % 2 == 0) buf.drawLine(xs[i], tempY(y1v), xs[i + 1], tempY(y2v), textDim)
            }
        }

        // Optional dew-point curve (neutral SNOW hue distinct from every thermal band)
        if (showDewPoint) {
            for (i in 0 until points.lastIndex) {
                val d1 = points[i].dewPointC ?: continue
                val d2 = points[i + 1].dewPointC ?: continue
                buf.drawLine(xs[i], tempY(d1), xs[i + 1], tempY(d2), dpCol)
            }
        }

        // Fine dotted NOW vertical marker
        buf.drawDashedVLine(nowX, py0, py1 - 1, palette.colorAt(WeatherPalettes.STRUCT_LIGHT), dash = 1, step = 3)

        // Crisp 2px thermal temperature curve (identical semantics before & after NOW)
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

        // Clean X-axis labels with neutral bright NOW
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

    fun drawWindGustChart(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        points: List<HourlyPoint>,
        palette: WeatherPalette,
        windDir: String
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val border = palette.colorAt(WeatherPalettes.CARD_BORDER)
        val meanCol = palette.colorAt(WeatherPalettes.WATER_HI)
        val gustCol = palette.colorAt(WeatherPalettes.ALERT)
        val barCol = palette.colorAt(WeatherPalettes.PRECIP_DIM)

        val peak = points.mapNotNull { it.gustKmh }.maxOrNull()
        BitmapFonts.drawText(buf, "WIND & GUST 24H", x + 8, y + 5, text)
        BitmapFonts.drawText(
            buf,
            "${peak?.let { "PK ${it.roundToInt()}" } ?: "--"} $windDir",
            x + w - 8,
            y + 5,
            gustCol,
            align = BitmapFonts.Align.RIGHT
        )

        val px0 = x + 28
        val py0 = y + 17
        val pw = (w - 36).coerceAtLeast(10)
        val ph = (h - 30).coerceAtLeast(14)
        val vals = points.flatMap { listOfNotNull(it.windKmh, it.gustKmh) }
        if (vals.isEmpty() || points.size < 2) {
            BitmapFonts.drawText(buf, "NO WIND DATA", px0 + pw / 2, py0 + ph / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            return
        }
        val maxV = (vals.maxOrNull() ?: 30.0).coerceAtLeast(15.0)
        buf.drawDashedHLine(px0, px0 + pw, py0, border, dash = 2, step = 6)
        buf.drawDashedHLine(px0, px0 + pw, py0 + ph / 2, border, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "${maxV.roundToInt()}", px0 - 4, py0 - 2, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "0", px0 - 4, py0 + ph - 5, dim, align = BitmapFonts.Align.RIGHT)

        val bw = (pw / points.size - 2).coerceAtLeast(3)
        for (i in points.indices) {
            val wv = points[i].windKmh ?: 0.0
            val gv = points[i].gustKmh ?: wv
            val bx = px0 + (i.toDouble() / (points.size - 1) * (pw - bw)).roundToInt()
            val wh = ((wv / maxV) * ph).roundToInt().coerceIn(0, ph)
            val gh = ((gv / maxV) * ph).roundToInt().coerceIn(0, ph)
            if (gh > wh) buf.fillRect(bx + 1, py0 + ph - gh, (bw - 2).coerceAtLeast(1), gh - wh, border)
            if (wh > 0) buf.fillRect(bx, py0 + ph - wh, bw, wh, barCol)
            buf.fillRect(bx, py0 + ph - wh, bw, 1, meanCol)
            if (gv > wv) buf.fillRect(bx, py0 + ph - gh, bw, 2, gustCol)
        }
        buf.fillRect(px0, py0 + ph, pw + 1, 1, palette.colorAt(WeatherPalettes.STRUCT_MID))
        BitmapFonts.drawText(buf, points.first().label, px0, py0 + ph + 3, dim)
        BitmapFonts.drawText(buf, points.last().label, px0 + pw, py0 + ph + 3, dim, align = BitmapFonts.Align.RIGHT)
    }

    fun drawHumidityCloudChart(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        points: List<HourlyPoint>,
        palette: WeatherPalette
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val border = palette.colorAt(WeatherPalettes.CARD_BORDER)
        val rhCol = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val cloudCol = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)

        val rhs = points.mapNotNull { it.rhPct }
        BitmapFonts.drawText(buf, "HUMIDITY & CLOUD", x + 8, y + 5, text)
        if (rhs.isNotEmpty()) {
            BitmapFonts.drawText(
                buf,
                "${rhs.minOrNull()!!.roundToInt()}-${rhs.maxOrNull()!!.roundToInt()}%",
                x + w - 8,
                y + 5,
                rhCol,
                align = BitmapFonts.Align.RIGHT
            )
        }

        val px0 = x + 28
        val py0 = y + 17
        val pw = (w - 36).coerceAtLeast(10)
        val ph = (h - 30).coerceAtLeast(14)
        if (rhs.size < 2) {
            BitmapFonts.drawText(buf, "NO RH DATA", px0 + pw / 2, py0 + ph / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            return
        }

        // Top cloud cover strip (6px)
        val stripH = 6
        val bw = (pw / points.size).coerceAtLeast(3)
        for (i in points.indices) {
            val c = points[i].cloudPct ?: continue
            val bx = px0 + (i.toDouble() / (points.size - 1) * (pw - bw)).roundToInt()
            val fill = if (c >= 75) cloudCol else if (c >= 35) palette.colorAt(WeatherPalettes.CLOUD_DARK) else border
            buf.fillRect(bx, py0, bw - 1, stripH, fill)
        }

        val chartY = py0 + stripH + 4
        val chartH = (ph - stripH - 4).coerceAtLeast(10)
        buf.drawDashedHLine(px0, px0 + pw, chartY, border, dash = 2, step = 6)
        buf.drawDashedHLine(px0, px0 + pw, chartY + chartH, border, dash = 2, step = 6)
        BitmapFonts.drawText(buf, "100", px0 - 4, chartY - 2, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "0", px0 - 4, chartY + chartH - 5, dim, align = BitmapFonts.Align.RIGHT)

        var prevX = 0
        var prevY = 0
        var started = false
        for (i in points.indices) {
            val rh = points[i].rhPct ?: continue
            val px = px0 + (i.toDouble() / (points.size - 1) * pw).roundToInt()
            val py = chartY + chartH - 1 - ((rh.coerceIn(0.0, 100.0) / 100.0) * (chartH - 2)).roundToInt()
            if (started) buf.drawLine(prevX, prevY, px, py, rhCol)
            prevX = px
            prevY = py
            started = true
        }
        buf.fillRect(px0, py0 + ph, pw + 1, 1, palette.colorAt(WeatherPalettes.STRUCT_MID))
        BitmapFonts.drawText(buf, "CLD TOP", px0, py0 + ph + 3, dim)
        BitmapFonts.drawText(buf, "RH %", px0 + pw, py0 + ph + 3, rhCol, align = BitmapFonts.Align.RIGHT)
    }

    fun drawDiurnalBandChart(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        diurnal: List<DiurnalHour>,
        palette: WeatherPalette
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val border = palette.colorAt(WeatherPalettes.CARD_BORDER)
        val bandCol = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val meanCol = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val todayCol = palette.colorAt(WeatherPalettes.GLOW_CORE)

        BitmapFonts.drawText(buf, "30D DIURNAL (P10-P90)", x + 8, y + 6, text)
        BitmapFonts.drawText(buf, "TODAY", x + w - 8, y + 6, todayCol, align = BitmapFonts.Align.RIGHT)

        val px0 = x + 32
        val py0 = y + 20
        val pw = (w - 42).coerceAtLeast(10)
        val ph = (h - 36).coerceAtLeast(18)
        if (diurnal.size < 2) {
            BitmapFonts.drawText(buf, "COLLECTING HOURLY DATA", px0 + pw / 2, py0 + ph / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            return
        }

        val allT = diurnal.flatMap { listOfNotNull(it.p10C, it.p90C, it.todayC) }
        val minT = ((allT.minOrNull() ?: 0.0) - 1.0).toInt().toDouble()
        val maxT = ((allT.maxOrNull() ?: 10.0) + 1.0).toInt().toDouble()
        val span = (maxT - minT).coerceAtLeast(2.0)

        for (s in 0..2) {
            val f = s / 2.0
            val gy = py0 + ((1.0 - f) * (ph - 1)).roundToInt()
            buf.drawDashedHLine(px0, px0 + pw, gy, border, dash = 2, step = 6)
            BitmapFonts.drawText(buf, "${(minT + f * span).roundToInt()}°", px0 - 5, gy - 3, dim, align = BitmapFonts.Align.RIGHT)
        }

        // Empirical P10-P90 vertical band
        val bw = (pw / diurnal.size - 1).coerceAtLeast(4)
        for (i in diurnal.indices) {
            val d = diurnal[i]
            val bx = px0 + (d.hour / 23.0 * (pw - bw)).roundToInt()
            val y90 = py0 + ph - 1 - (((d.p90C - minT) / span) * (ph - 2)).roundToInt()
            val y10 = py0 + ph - 1 - (((d.p10C - minT) / span) * (ph - 2)).roundToInt()
            buf.fillRect(bx, y90, bw, (y10 - y90).coerceAtLeast(2), bandCol)
            val ym = py0 + ph - 1 - (((d.meanC - minT) / span) * (ph - 2)).roundToInt()
            buf.fillRect(bx, ym, bw, 1, meanCol)
        }

        // Today overlay curve
        var prevX = 0
        var prevY = 0
        var started = false
        for (d in diurnal) {
            val tv = d.todayC ?: continue
            val tx = px0 + (d.hour / 23.0 * (pw - bw)).roundToInt() + bw / 2
            val ty = py0 + ph - 1 - (((tv - minT) / span) * (ph - 2)).roundToInt()
            if (started) {
                buf.drawLine(prevX, prevY, tx, ty, todayCol)
                buf.drawLine(prevX, prevY + 1, tx, ty + 1, todayCol)
            }
            prevX = tx
            prevY = ty
            started = true
        }

        buf.fillRect(px0, py0 + ph, pw + 1, 1, palette.colorAt(WeatherPalettes.STRUCT_MID))
        for (hr in listOf(0, 6, 12, 18, 23)) {
            val tx = px0 + (hr / 23.0 * pw).roundToInt()
            val align = when (hr) { 0 -> BitmapFonts.Align.LEFT; 23 -> BitmapFonts.Align.RIGHT; else -> BitmapFonts.Align.CENTER }
            BitmapFonts.drawText(buf, "${hr.toString().padStart(2, '0')}H", tx, py0 + ph + 4, dim, align = align)
        }
    }

    fun drawMonthlyPrecipChart(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        months: List<MonthlyPrecip>,
        palette: WeatherPalette
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val pCol = palette.colorAt(WeatherPalettes.PRECIP)
        val pDim = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val pHi = palette.colorAt(WeatherPalettes.WATER_HI)

        BitmapFonts.drawText(buf, "MONTHLY PRECIPITATION (MM)", x + 8, y + 5, text)
        val px0 = x + 36
        val py0 = y + 17
        val pw = (w - 46).coerceAtLeast(10)
        val ph = (h - 31).coerceAtLeast(14)
        if (months.isEmpty()) {
            BitmapFonts.drawText(buf, "NO MONTHLY DATA", px0 + pw / 2, py0 + ph / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
            return
        }
        val maxMm = (months.maxOfOrNull { it.precipMm } ?: 10.0).coerceAtLeast(10.0)
        BitmapFonts.drawText(buf, "${maxMm.roundToInt()}", px0 - 5, py0 - 1, dim, align = BitmapFonts.Align.RIGHT)
        BitmapFonts.drawText(buf, "0", px0 - 5, py0 + ph - 5, dim, align = BitmapFonts.Align.RIGHT)

        val slotW = pw.toDouble() / months.size
        val bw = (slotW - 8.0).roundToInt().coerceIn(8, 34)
        for (i in months.indices) {
            val m = months[i]
            val cx = px0 + ((i + 0.5) * slotW).roundToInt()
            val bh = ((m.precipMm / maxMm) * ph).roundToInt().coerceAtLeast(if (m.precipMm > 0) 3 else 1)
            val isMax = m.precipMm >= maxMm - 0.01 && maxMm > 0.0
            buf.fillRect(cx - bw / 2, py0 + ph - bh, bw, bh, if (isMax) pCol else pDim)
            buf.fillRect(cx - bw / 2, py0 + ph - bh, bw, 2, if (isMax) pHi else pCol)
            BitmapFonts.drawText(buf, m.label, cx, py0 + ph + 4, if (isMax) pHi else dim, align = BitmapFonts.Align.CENTER)
        }
        buf.fillRect(px0, py0 + ph, pw + 1, 1, palette.colorAt(WeatherPalettes.STRUCT_MID))
    }

    fun drawDailyBars(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        bars: List<DailyBar>,
        windowMeanC: Double?,
        palette: WeatherPalette,
        title: String
    ) {
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val textDim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val border = palette.colorAt(WeatherPalettes.CARD_BORDER)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val edge = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val precipCol = palette.colorAt(WeatherPalettes.PRECIP)
        val precipDim = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val meanCol = palette.colorAt(WeatherPalettes.NATURE_LIGHT)

        BitmapFonts.drawText(buf, title, x + 8, y + 6, text)
        if (windowMeanC != null) {
            BitmapFonts.drawText(
                buf,
                "MEAN ${BitmapFonts.formatOneDecimal(windowMeanC)}°",
                x + w - 8,
                y + 6,
                meanCol,
                align = BitmapFonts.Align.RIGHT
            )
        }

        val padL = 36
        val padR = 10
        val padT = 20
        val padB = 16
        val px0 = x + padL
        val py0 = y + padT
        val pw = (w - padL - padR).coerceAtLeast(10)
        val ph = (h - padT - padB).coerceAtLeast(16)

        if (bars.isEmpty()) {
            BitmapFonts.drawText(buf, "NO HISTORY DATA", px0 + pw / 2, py0 + ph / 2 - 3, textDim, align = BitmapFonts.Align.CENTER)
            return
        }

        val allT = bars.flatMap { listOfNotNull(it.tempMin, it.tempMax) } + listOfNotNull(windowMeanC)
        val minT = ((allT.minOrNull() ?: 0.0) - 1.5).toInt().toDouble()
        val maxT = ((allT.maxOrNull() ?: 10.0) + 1.5).toInt().toDouble()
        val spanT = (maxT - minT).coerceAtLeast(2.0)
        val maxP = (bars.maxOfOrNull { it.precipMm } ?: 0.0).coerceAtLeast(1.0)

        for (s in 0..2) {
            val frac = s.toDouble() / 2.0
            val gy = py0 + ((1.0 - frac) * (ph - 1)).roundToInt()
            buf.drawDashedHLine(px0, px0 + pw, gy, border, dash = 2, step = 6)
            BitmapFonts.drawText(buf, "${(minT + frac * spanT).roundToInt()}°", px0 - 6, gy - 3, textDim, align = BitmapFonts.Align.RIGHT)
        }

        val slotW = pw.toDouble() / bars.size
        val barW = (slotW - if (bars.size <= 10) 14.0 else 3.0).roundToInt().coerceIn(4, 34)
        for (i in bars.indices) {
            val b = bars[i]
            val cx = px0 + ((i + 0.5) * slotW).roundToInt()
            if (b.precipMm > 0.0) {
                val pbh = ((b.precipMm / maxP) * ph * 0.28).roundToInt().coerceAtLeast(2)
                buf.fillRect(cx - barW / 2 - 1, py0 + ph - pbh, barW + 2, pbh, precipDim)
                buf.fillRect(cx - barW / 2 - 1, py0 + ph - pbh, barW + 2, 1, precipCol)
            }
            val lo = b.tempMin ?: continue
            val hiVal = b.tempMax ?: continue
            val yHi = py0 + ph - 1 - (((hiVal - minT) / spanT) * (ph - 4)).roundToInt()
            val yLo = py0 + ph - 1 - (((lo - minT) / spanT) * (ph - 4)).roundToInt()
            val bh = (yLo - yHi).coerceAtLeast(4)
            val aboveMean = windowMeanC == null || (b.tempMean ?: hiVal) >= windowMeanC
            buf.fillRect(cx - barW / 2, yHi, barW, bh, if (aboveMean) edge else precipDim)
            if (barW > 4) {
                buf.fillRect(cx - barW / 2 + 1, yHi + 1, barW - 2, (bh - 2).coerceAtLeast(1), if (aboveMean) core else precipCol)
            }
            buf.fillRect(cx - barW / 2, yHi, barW, 2, if (aboveMean) hi else palette.colorAt(WeatherPalettes.WATER_HI))

            val showLabel = bars.size <= 10 || i == 0 || i == bars.lastIndex || i % (bars.size / 6).coerceAtLeast(1) == 0
            if (showLabel) {
                BitmapFonts.drawText(buf, b.label, cx, py0 + ph + 4, textDim, align = BitmapFonts.Align.CENTER)
            }
        }

        if (windowMeanC != null) {
            val my = py0 + ph - 1 - (((windowMeanC - minT) / spanT) * (ph - 4)).roundToInt()
            buf.drawDashedHLine(px0, px0 + pw, my, meanCol, dash = 4, step = 7)
        }
        buf.fillRect(px0, py0 + ph, pw + 1, 1, palette.colorAt(WeatherPalettes.STRUCT_MID))
    }

    fun drawSparkline(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        values: List<Double>,
        lineColor: Int,
        refColor: Int,
        dotColor: Int,
        refValue: Double? = null
    ) {
        if (values.size < 2) return
        var minV = values.minOrNull() ?: return
        var maxV = values.maxOrNull() ?: return
        if (refValue != null) {
            minV = minOf(minV, refValue)
            maxV = maxOf(maxV, refValue)
        }
        val span = (maxV - minV).coerceAtLeast(1.0)
        if (refValue != null) {
            val ry = y + h - 1 - (((refValue - minV) / span) * (h - 2)).roundToInt()
            buf.drawDashedHLine(x, x + w - 1, ry, refColor, dash = 2, step = 5)
        }
        var pxPrev = 0
        var pyPrev = 0
        for (i in values.indices) {
            val px = x + (i.toDouble() / values.lastIndex * (w - 1)).roundToInt()
            val py = y + h - 1 - (((values[i] - minV) / span) * (h - 2)).roundToInt()
            if (i > 0) buf.drawLine(pxPrev, pyPrev, px, py, lineColor)
            pxPrev = px
            pyPrev = py
        }
        buf.fillRect(pxPrev - 1, pyPrev - 1, 3, 3, dotColor)
    }

    fun drawRadarBars(
        buf: PixelBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        radarMm: List<Double>,
        palette: WeatherPalette
    ) {
        val bins = if (radarMm.isEmpty()) List(24) { 0.0 } else radarMm.take(24)
        val count = bins.size
        val step = w.toDouble() / count
        val bw = (step - 2.0).roundToInt().coerceAtLeast(2)
        val baseCol = palette.colorAt(WeatherPalettes.CARD_BORDER)
        val dimCol = palette.colorAt(WeatherPalettes.PRECIP_DIM)
        val midCol = palette.colorAt(WeatherPalettes.PRECIP)
        val hiCol = palette.colorAt(WeatherPalettes.WATER_HI)
        val maxMm = (bins.maxOrNull() ?: 0.0).coerceAtLeast(1.2)
        for (i in 0 until count) {
            val bx = x + (i * step).roundToInt()
            val v = bins[i]
            if (v <= 0.02) {
                buf.fillRect(bx, y + h - 2, bw, 2, baseCol)
            } else {
                val bh = ((v / maxMm) * h).roundToInt().coerceIn(3, h)
                val col = when {
                    v >= 0.8 -> hiCol
                    v >= 0.3 -> midCol
                    else -> dimCol
                }
                buf.fillRect(bx, y + h - bh, bw, bh, col)
            }
        }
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
