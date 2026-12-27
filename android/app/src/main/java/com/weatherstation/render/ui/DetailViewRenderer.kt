package com.weatherstation.render.ui

import com.weatherstation.core.HistoryPayload
import com.weatherstation.core.HistoryWindow
import com.weatherstation.core.WeatherSnapshot
import com.weatherstation.render.BitmapFonts
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import com.weatherstation.render.diorama.Rect
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Rich on-demand Detail view (idle/event-driven, zero continuous animation cost).
 * Every tab surfaces distinct diagnostic/historical data beyond the Split bottom deck.
 */
class DetailViewRenderer {

    data class HitMap(
        val backRect: Rect,
        val pinRect: Rect,
        val tabRects: List<Pair<HistoryWindow, Rect>>
    )

    fun hitMap(width: Int, height: Int): HitMap {
        val backRect = Rect(8, 8, 92, HEADER_HEIGHT - 8)
        val pinRect = Rect(width - 78, 8, width - 8, HEADER_HEIGHT - 8)
        val tabTop = height - TAB_HEIGHT + 2
        val tabW = (width - 16 - 6 * 3) / 4
        val tabs = HistoryWindow.values().mapIndexed { idx, win ->
            val left = 8 + idx * (tabW + 6)
            win to Rect(left, tabTop, left + tabW, height - 3)
        }
        return HitMap(backRect, pinRect, tabs)
    }

    fun render(
        buf: PixelBuffer,
        palette: WeatherPalette,
        snap: WeatherSnapshot,
        window: HistoryWindow,
        history: HistoryPayload?,
        pinned: Boolean
    ) {
        val w = buf.width
        val h = buf.height
        val hits = hitMap(w, h)
        val bodyTop = HEADER_HEIGHT
        val bodyH = (h - HEADER_HEIGHT - TAB_HEIGHT).coerceAtLeast(240)
        val chromeBg = palette.colorAt(WeatherPalettes.SKY_0)
        val bodyBg = palette.colorAt(WeatherPalettes.CARD_BG)
        val seam = palette.colorAt(WeatherPalettes.STRUCT_MID)

        // Header (44px)
        buf.fillRect(0, 0, w, HEADER_HEIGHT, chromeBg)
        buf.fillRect(0, HEADER_HEIGHT - 1, w, 1, seam)
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)

        drawButton(buf, hits.backRect, "← SPLIT", false, palette)
        val headerLabel = "${BitmapFonts.formatOneDecimal(snap.tempC)}°C  ${snap.conditionLabel}"
        BitmapFonts.drawText(buf, headerLabel, hits.backRect.right + 14, 18, hi)
        val srcX = hits.backRect.right + 14 + BitmapFonts.measure(headerLabel) + 12
        BitmapFonts.drawPill(
            buf,
            snap.sourceBadge,
            srcX,
            15,
            palette.colorAt(WeatherPalettes.SKY_1),
            palette.colorAt(if (snap.primarySource == "probe") WeatherPalettes.NATURE_LIGHT else WeatherPalettes.WATER),
            text
        )
        drawButton(buf, hits.pinRect, if (pinned) "PINNED" else "PIN", pinned, palette)

        // Continuous matte Hairline Grid body
        buf.fillRect(0, bodyTop, w, bodyH, bodyBg)
        when (window) {
            HistoryWindow.H24 -> render24hBody(buf, palette, snap, bodyTop, bodyH)
            HistoryWindow.D7 -> render7dOutlookBody(buf, palette, history, bodyTop, bodyH)
            HistoryWindow.D30 -> render30dBody(buf, palette, history, bodyTop, bodyH)
            HistoryWindow.Y1 -> render1yBody(buf, palette, history, bodyTop, bodyH)
        }

        // Bottom tab bar (28px)
        buf.fillRect(0, h - TAB_HEIGHT, w, TAB_HEIGHT, chromeBg)
        buf.fillRect(0, h - TAB_HEIGHT, w, 1, seam)
        for ((win, rect) in hits.tabRects) {
            drawButton(buf, rect, win.label, win == window, palette)
        }
    }

    private fun render24hBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        snap: WeatherSnapshot,
        top: Int,
        bodyH: Int
    ) {
        val w = buf.width
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val gridH = if (bodyH >= 310) 156 else 140
        val tempH = (bodyH - gridH - 1).coerceAtLeast(118)
        val r1y = top + tempH + 1
        val rowH = (gridH - 1) / 2
        val r2y = r1y + rowH + 1
        val r2h = (top + bodyH - r2y).coerceAtLeast(48)
        val halfW = w / 2
        val rightX = halfW + 1
        val rightW = w - rightX

        // Internal 1px Hairline Grid dividers
        buf.fillRect(0, top + tempH, w, 1, hairline)
        buf.fillRect(halfW, r1y, 1, gridH, hairline)
        buf.fillRect(0, r1y + rowH, w, 1, hairline)

        // Top: 24h Temp + Dew Point + Yesterday + Precip
        ChartRenderer.draw24hMeteogram(
            buf, 2, top + 2, w - 4, tempH - 3, snap.curve24h, palette,
            title = "24H TEMP + DEW POINT",
            showDewPoint = true,
            showYesterday = true
        )

        // Row 1 Left: 24h Wind & Gust profile
        ChartRenderer.drawWindGustChart(buf, 2, r1y + 1, halfW - 3, rowH - 2, snap.curve24h, palette, snap.windDir)

        // Row 1 Right: 24h Humidity & Cloud Cover
        ChartRenderer.drawHumidityCloudChart(buf, rightX + 1, r1y + 1, rightW - 3, rowH - 2, snap.curve24h, palette)

        // Row 2 Left: Barometer MSL with labeled axis + d3h + d24h + trend label
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val alert = palette.colorAt(WeatherPalettes.ALERT)
        val d3 = snap.baroDelta3h
        val d24 = snap.baroDelta24h ?: snap.summary24h.baroDelta24h
        BitmapFonts.drawText(buf, "BARO ${snap.pressureHpa.roundToInt()} HPA", 8, r2y + 5, text)
        BitmapFonts.drawText(
            buf,
            snap.baroTrendLabel,
            halfW - 8,
            r2y + 5,
            if ((d3 ?: 0.0) <= -2.0) alert else hi,
            align = BitmapFonts.Align.RIGHT
        )
        val baros = snap.curve24h.mapNotNull { it.pressureHpa }
        val minP = baros.minOrNull()?.roundToInt()
        val maxP = baros.maxOrNull()?.roundToInt()
        ChartRenderer.drawSparkline(
            buf, 34, r2y + 18, halfW - 42, (r2h - 32).coerceAtLeast(18), baros,
            palette.colorAt(WeatherPalettes.GLOW_CORE),
            palette.colorAt(WeatherPalettes.CARD_BORDER),
            hi,
            refValue = 1013.25
        )
        if (maxP != null) BitmapFonts.drawText(buf, "$maxP", 30, r2y + 17, dim, align = BitmapFonts.Align.RIGHT)
        if (minP != null) BitmapFonts.drawText(buf, "$minP", 30, r2y + r2h - 20, dim, align = BitmapFonts.Align.RIGHT)
        val d3Str = d3?.let { "3H:${BitmapFonts.formatSignedOneDecimal(it)}" } ?: "3H:--"
        val d24Str = d24?.let { "24H:${BitmapFonts.formatSignedOneDecimal(it)}" } ?: "24H:--"
        BitmapFonts.drawText(buf, "$d3Str  $d24Str", 8, r2y + r2h - 11, dim)

        // Row 2 Right: Astro & Station diagnostic cell
        BitmapFonts.drawText(buf, "ASTRO & STATION", rightX + 8, r2y + 5, text)
        val biasStr = snap.probeBiasC?.let { "BIAS ${BitmapFonts.formatSignedOneDecimal(it)}°" } ?: snap.sourceBadge
        BitmapFonts.drawText(
            buf,
            biasStr,
            w - 8,
            r2y + 5,
            if (snap.primarySource == "probe") palette.colorAt(WeatherPalettes.NATURE_LIGHT) else dim,
            align = BitmapFonts.Align.RIGHT
        )
        val dlDeltaStr = snap.daylightDeltaSec?.let { formatDaylightDelta(it) } ?: ""
        BitmapFonts.drawText(buf, "SUN ${snap.sunrise}-${snap.sunset}", rightX + 8, r2y + 19, text)
        if (dlDeltaStr.isNotEmpty()) {
            BitmapFonts.drawText(
                buf,
                dlDeltaStr,
                w - 8,
                r2y + 19,
                if ((snap.daylightDeltaSec ?: 0) >= 0) palette.colorAt(WeatherPalettes.NATURE_LIGHT) else palette.colorAt(WeatherPalettes.WATER_HI),
                align = BitmapFonts.Align.RIGHT
            )
        }
        ChartRenderer.drawMiniMoon(buf, rightX + 15, r2y + 37, 6, snap.moonPhase, palette)
        BitmapFonts.drawText(buf, "${snap.moonName} ${snap.moonIllumPct}%", rightX + 27, r2y + 34, dim)
        val rainCol = if (snap.radar6hTotalMm >= 0.1) palette.colorAt(WeatherPalettes.WATER_HI) else palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        BitmapFonts.drawText(buf, "6H ${BitmapFonts.formatOneDecimal(snap.radar6hTotalMm)}MM", rightX + 8, r2y + r2h - 11, rainCol)
        BitmapFonts.drawText(buf, snap.rainWindowText, w - 8, r2y + r2h - 11, rainCol, align = BitmapFonts.Align.RIGHT)
    }

    private fun render7dOutlookBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        history: HistoryPayload?,
        top: Int,
        bodyH: Int
    ) {
        val w = buf.width
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val statsH = 54
        val colAreaH = (bodyH - statsH - 1).coerceAtLeast(180)
        val sy = top + colAreaH + 1
        val fDays = history?.forecastDays ?: emptyList()

        buf.fillRect(0, top + colAreaH, w, 1, hairline)

        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val core = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val edge = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val water = palette.colorAt(WeatherPalettes.WATER_HI)
        val alert = palette.colorAt(WeatherPalettes.ALERT)

        if (fDays.isEmpty()) {
            BitmapFonts.drawText(buf, "LOADING 7D...", w / 2, top + colAreaH / 2 - 3, dim, align = BitmapFonts.Align.CENTER)
        } else {
            val colCount = fDays.size.coerceAtMost(7)
            val allT = fDays.flatMap { listOfNotNull(it.tempMin, it.tempMax) }
            val minT = (allT.minOrNull() ?: 0.0) - 1.0
            val maxT = (allT.maxOrNull() ?: 10.0) + 1.0
            val spanT = (maxT - minT).coerceAtLeast(2.0)

            for (i in 0 until colCount) {
                val d = fDays[i]
                val x0 = i * w / colCount
                val x1 = (i + 1) * w / colCount
                if (i > 0) buf.fillRect(x0, top, 1, colAreaH, hairline)
                val midX = (x0 + x1) / 2
                BitmapFonts.drawText(buf, d.label, midX, top + 10, if (i == 0) hi else text, align = BitmapFonts.Align.CENTER)
                ChartRenderer.drawMiniWeatherIcon(buf, midX, top + 32, d.weatherCode, palette)
                val shortCond = d.conditionLabel.take(9)
                BitmapFonts.drawText(buf, shortCond, midX, top + 49, dim, align = BitmapFonts.Align.CENTER)

                // Scaled vertical thermal bar
                val barTop = top + 74
                val barBot = top + colAreaH - 46
                val barSpan = (barBot - barTop).coerceAtLeast(36)
                val loV = d.tempMin ?: minT
                val hiV = d.tempMax ?: maxT
                val yHi = barTop + ((maxT - hiV) / spanT * barSpan).roundToInt()
                val yLo = barTop + ((maxT - loV) / spanT * barSpan).roundToInt()
                val bh = (yLo - yHi).coerceAtLeast(6)
                buf.fillRect(midX - 7, yHi, 14, bh, edge)
                buf.fillRect(midX - 5, yHi + 2, 10, (bh - 4).coerceAtLeast(2), core)
                buf.fillRect(midX - 7, yHi, 14, 2, hi)
                BitmapFonts.drawText(buf, "${hiV.roundToInt()}°", midX, yHi - 10, hi, align = BitmapFonts.Align.CENTER)
                BitmapFonts.drawText(buf, "${loV.roundToInt()}°", midX, yLo + 3, water, align = BitmapFonts.Align.CENTER)

                val pStr = if (d.precipMm >= 0.1) "${BitmapFonts.formatOneDecimal(d.precipMm)}M ${d.precipProbPct}%" else "DRY ${d.precipProbPct}%"
                BitmapFonts.drawText(buf, pStr, midX, top + colAreaH - 26, if (d.precipMm >= 0.1) water else dim, align = BitmapFonts.Align.CENTER)
                val gStr = d.gustMaxKmh?.let { "G${it.roundToInt()} KMH" } ?: "--"
                BitmapFonts.drawText(buf, gStr, midX, top + colAreaH - 14, dim, align = BitmapFonts.Align.CENTER)
            }
        }

        // Bottom 7-day highlights strip
        val s = history?.summary
        val items = listOf(
            Triple("WARMEST", s?.hiC?.let { "${it.roundToInt()}° ${s.hiLabel ?: ""}" } ?: "--", hi),
            Triple("COLDEST", s?.loC?.let { "${it.roundToInt()}° ${s.loLabel ?: ""}" } ?: "--", water),
            Triple("7D RAIN", s?.let { "${BitmapFonts.formatOneDecimal(it.precipSumMm)}MM" } ?: "--", water),
            Triple("WETTEST", s?.wettestLabel?.let { "$it ${BitmapFonts.formatOneDecimal(s.wettestMm)}" } ?: "NONE", water),
            Triple("PEAK GUST", s?.gustMaxKmh?.let { "${it.roundToInt()} ${s.windiestLabel ?: ""}" } ?: "--", alert)
        )
        val cw = (w - 16) / items.size
        items.forEachIndexed { idx, (lbl, valStr, col) ->
            val ix = 12 + idx * cw
            BitmapFonts.drawText(buf, lbl, ix, sy + 13, dim)
            BitmapFonts.drawText(buf, valStr, ix, sy + 29, col)
        }
    }

    private fun render30dBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        history: HistoryPayload?,
        top: Int,
        bodyH: Int
    ) {
        val w = buf.width
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val bottomH = if (bodyH >= 310) 122 else 112
        val topH = (bodyH - bottomH - 1).coerceAtLeast(140)
        val by = top + topH + 1
        val leftW = 372
        val rightX = leftW + 1
        val rightW = w - rightX

        buf.fillRect(0, top + topH, w, 1, hairline)
        buf.fillRect(leftW, by, 1, bottomH, hairline)

        ChartRenderer.drawDailyBars(
            buf, 2, top + 2, w - 4, topH - 3,
            history?.bars ?: emptyList(),
            history?.summary?.meanC,
            palette,
            "30-DAY RANGE VS WINDOW MEAN"
        )

        ChartRenderer.drawDiurnalBandChart(buf, 2, by + 1, leftW - 3, bottomH - 2, history?.diurnal30d ?: emptyList(), palette)

        val s = history?.summary
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val water = palette.colorAt(WeatherPalettes.WATER_HI)
        BitmapFonts.drawText(buf, "30D EXTREMES", rightX + 8, by + 6, text)

        val rows = listOf(
            Triple("HI", s?.hiC?.let { "${BitmapFonts.formatOneDecimal(it)}°  ${s.hiDate ?: ""}" } ?: "--", hi),
            Triple("LO", s?.loC?.let { "${BitmapFonts.formatOneDecimal(it)}°  ${s.loDate ?: ""}" } ?: "--", water),
            Triple("MEAN", s?.meanC?.let { "${BitmapFonts.formatOneDecimal(it)}°C" } ?: "--", text),
            Triple("RAIN", s?.let { "${BitmapFonts.formatOneDecimal(it.precipSumMm)}MM (${it.wetDays}D)" } ?: "--", water),
            Triple("BARO", if (s?.pressureMin != null && s.pressureMax != null) "${s.pressureMin.roundToInt()}-${s.pressureMax.roundToInt()}" else "--", text),
            Triple("HDD/FR", s?.let { "${it.hdd18} / ${it.frostDays}D" } ?: "--", dim)
        )
        val stepY = ((bottomH - 22) / rows.size).coerceAtLeast(13)
        rows.forEachIndexed { idx, (lbl, valStr, col) ->
            val ry = by + 20 + idx * stepY
            BitmapFonts.drawText(buf, lbl, rightX + 8, ry, dim)
            BitmapFonts.drawText(buf, valStr, rightX + rightW - 8, ry, col, align = BitmapFonts.Align.RIGHT)
        }
    }

    private fun render1yBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        history: HistoryPayload?,
        top: Int,
        bodyH: Int
    ) {
        val w = buf.width
        val hairline = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val precipH = if (bodyH >= 310) 90 else 80
        val statsH = 52
        val envH = (bodyH - precipH - statsH - 2).coerceAtLeast(120)
        val py = top + envH + 1
        val sy = py + precipH + 1

        buf.fillRect(0, top + envH, w, 1, hairline)
        buf.fillRect(0, py + precipH, w, 1, hairline)

        ChartRenderer.drawDailyBars(
            buf, 2, top + 2, w - 4, envH - 3,
            history?.bars ?: emptyList(),
            history?.summary?.meanC,
            palette,
            "1-YEAR THERMAL ENVELOPE"
        )

        ChartRenderer.drawMonthlyPrecipChart(buf, 2, py + 1, w - 4, precipH - 2, history?.monthlyPrecip ?: emptyList(), palette)

        val s = history?.summary
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val water = palette.colorAt(WeatherPalettes.WATER_HI)
        val cols = listOf(
            Triple("HOTTEST", s?.hiC?.let { "${it.roundToInt()}° ${s.hiDate ?: ""}" } ?: "--", hi),
            Triple("COLDEST", s?.loC?.let { "${it.roundToInt()}° ${s.loDate ?: ""}" } ?: "--", water),
            Triple("ANNUAL", s?.let { "${it.precipSumMm.roundToInt()}MM" } ?: "--", water),
            Triple("WET MO", s?.wettestLabel?.let { "$it ${s.wettestMm.roundToInt()}" } ?: "--", water),
            Triple("HDD 18", s?.hdd18?.toString() ?: "--", text),
            Triple("FROST", s?.let { "${it.frostDays}D" } ?: "--", text)
        )
        val cw = (w - 16) / cols.size
        cols.forEachIndexed { idx, (lbl, valStr, col) ->
            val ix = 12 + idx * cw
            BitmapFonts.drawText(buf, lbl, ix, sy + 12, dim)
            BitmapFonts.drawText(buf, valStr, ix, sy + 28, col)
        }
    }

    private fun formatDaylightDelta(deltaSec: Int): String {
        val sign = if (deltaSec >= 0) "+" else "-"
        val absSec = abs(deltaSec)
        val m = absSec / 60
        val s = absSec % 60
        return if (m > 0) "${sign}${m}M${s.toString().padStart(2, '0')}S" else "${sign}${s}S"
    }

    private fun drawButton(
        buf: PixelBuffer,
        r: Rect,
        label: String,
        active: Boolean,
        palette: WeatherPalette
    ) {
        val bg = palette.colorAt(if (active) WeatherPalettes.STRUCT_MID else WeatherPalettes.CARD_BG)
        val border = palette.colorAt(if (active) WeatherPalettes.GLOW_CORE else WeatherPalettes.CARD_BORDER)
        val fg = palette.colorAt(if (active) WeatherPalettes.GLOW_HI else WeatherPalettes.TEXT)
        buf.fillRect(r.left, r.top, r.width(), r.height(), border)
        buf.fillRect(r.left + 2, r.top + 2, (r.width() - 4).coerceAtLeast(1), (r.height() - 4).coerceAtLeast(1), bg)
        BitmapFonts.drawText(
            buf,
            label,
            r.left + r.width() / 2,
            r.top + (r.height() - 7) / 2,
            fg,
            align = BitmapFonts.Align.CENTER
        )
    }

    companion object {
        const val HEADER_HEIGHT = 44
        const val TAB_HEIGHT = 28
    }
}
