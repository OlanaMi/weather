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
 * Hybrid + Lab Baro×Temp Phase-Space Details View (Hairline Grid).
 * Tabs:
 * - FRONT: synoptic headline + shared-X (-12h..+48h) stack + Baro×Temp phase plot + astro/saturation cell.
 * - WEEK: 7 aligned day headers over continuous 3h Temp/Rain vs 30D P10-P90 + 9D MSLP/gust wave.
 * - REGIME: 30D harmonic bars + anomaly stripe + 30D×24H thermal fingerprint + adaptive Probe/Hydro panel.
 * - CLIMATE: full-res 365D Tufte envelope + ±1σ band + anomaly stripe + monthly/cumulative precip + almanac.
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
        pinned: Boolean,
        historyError: String? = null
    ) {
        val w = buf.width
        val h = buf.height
        val hits = hitMap(w, h)
        val bodyTop = HEADER_HEIGHT
        val bodyH = (h - HEADER_HEIGHT - TAB_HEIGHT).coerceAtLeast(240)
        val chromeBg = palette.colorAt(WeatherPalettes.SKY_0)
        val bodyBg = palette.colorAt(WeatherPalettes.OUTLINE)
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

        // Continuous dark gutter trough hosting framed cards
        buf.fillRect(0, bodyTop, w, bodyH, bodyBg)
        when (window) {
            HistoryWindow.H24 -> renderFrontBody(buf, palette, snap, history, bodyTop, bodyH, historyError)
            HistoryWindow.D7 -> renderWeekBody(buf, palette, history, bodyTop, bodyH, historyError)
            HistoryWindow.D30 -> renderRegimeBody(buf, palette, history, bodyTop, bodyH, historyError)
            HistoryWindow.Y1 -> renderClimateBody(buf, palette, snap, history, bodyTop, bodyH)
        }

        // Bottom tab bar (28px)
        buf.fillRect(0, h - TAB_HEIGHT, w, TAB_HEIGHT, chromeBg)
        buf.fillRect(0, h - TAB_HEIGHT, w, 1, seam)
        for ((win, rect) in hits.tabRects) {
            drawButton(buf, rect, win.label, win == window, palette)
        }
    }

    private fun renderFrontBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        snap: WeatherSnapshot,
        history: HistoryPayload?,
        top: Int,
        bodyH: Int,
        historyError: String? = null
    ) {
        val w = buf.width
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val alert = palette.colorAt(WeatherPalettes.ALERT)
        val warn = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val ok = palette.colorAt(WeatherPalettes.NATURE_LIGHT)

        // 20px Synoptic headline banner card
        val bx = PAD
        val by = top + PAD
        val bw = w - PAD * 2
        val bh = 20
        ChartRenderer.drawPanelFrame(buf, bx, by, bw, bh, palette, fillSlot = WeatherPalettes.SKY_1)
        val bannerTone = when (history?.synopticBannerTone) {
            "alert" -> alert
            "warn" -> warn
            else -> ok
        }
        buf.fillRect(bx + 6, by + 6, 4, 8, bannerTone)
        val bannerTxt = history?.synopticBannerText ?: "BARO ${snap.pressureHpa.roundToInt()} HPA · ${snap.baroTrendLabel} · ${snap.rainWindowText}"
        BitmapFonts.drawText(buf, bannerTxt, bx + 15, by + 7, text)
        BitmapFonts.drawText(buf, "SYNOPTIC", bx + bw - 8, by + 7, dim, align = BitmapFonts.Align.RIGHT)

        val contentTop = by + bh + GAP
        val contentH = (top + bodyH - PAD - contentTop).coerceAtLeast(180)
        val leftX = PAD
        val leftW = 408
        val rightX = leftX + leftW + GAP
        val rightW = w - rightX - PAD
        val phaseH = ((contentH - GAP) * 0.61).roundToInt().coerceAtLeast(130)
        val astroY = contentTop + phaseH + GAP
        val astroH = (top + bodyH - PAD - astroY).coerceAtLeast(68)

        ChartRenderer.drawPanelFrame(buf, leftX, contentTop, leftW, contentH, palette)
        val frontPts = history?.frontPoints?.takeIf { it.size >= 2 } ?: snap.curve24h
        ChartRenderer.drawSharedXFrontStack(buf, leftX + 1, contentTop + 1, leftW - 2, contentH - 2, frontPts, palette, historyError)

        ChartRenderer.drawPanelFrame(buf, rightX, contentTop, rightW, phaseH, palette)
        val refT = history?.summary?.phaseRefTempC ?: snap.summary24h.meanC ?: snap.tempC
        val refP = history?.summary?.phaseRefPresHpa ?: 1013.25
        ChartRenderer.drawBaroTempPhasePlot(
            buf = buf,
            x = rightX + 1,
            y = contentTop + 1,
            w = rightW - 2,
            h = phaseH - 2,
            phasePoints = history?.phasePoints ?: emptyList(),
            phaseCloud = history?.phaseCloud ?: emptyList(),
            refTempC = refT,
            refPresHpa = refP,
            palette = palette
        )

        // Compact Astro & Saturation Margin card (bottom-right)
        ChartRenderer.drawPanelFrame(buf, rightX, astroY, rightW, astroH, palette)
        val padX = rightX + 8
        val rightPadX = rightX + rightW - 8
        BitmapFonts.drawText(buf, "ASTRO & SATURATION", padX, astroY + 6, text)
        val dlDeltaStr = snap.daylightDeltaSec?.let { formatDaylightDelta(it) } ?: ""
        BitmapFonts.drawText(buf, "SUN ${snap.sunrise}-${snap.sunset}", padX, astroY + 21, text)
        if (dlDeltaStr.isNotEmpty()) {
            BitmapFonts.drawText(
                buf,
                dlDeltaStr,
                rightPadX,
                astroY + 21,
                if ((snap.daylightDeltaSec ?: 0) >= 0) ok else palette.colorAt(WeatherPalettes.WATER_HI),
                align = BitmapFonts.Align.RIGHT
            )
        }
        ChartRenderer.drawMiniMoon(buf, rightX + 15, astroY + 41, 6, snap.moonPhase, palette)
        BitmapFonts.drawText(buf, "${snap.moonName} ${snap.moonIllumPct}%", rightX + 27, astroY + 38, dim)

        val spread = (snap.tempC - snap.dewPointC).coerceAtLeast(0.0)
        val spreadCol = if (spread <= 2.0) warn else text
        BitmapFonts.drawText(buf, "T−TD ${BitmapFonts.formatOneDecimal(spread)}°", padX, astroY + 57, spreadCol)
        val rainCol = if (snap.radar6hTotalMm >= 0.1) palette.colorAt(WeatherPalettes.WATER_HI) else ok
        BitmapFonts.drawText(buf, "6H ${BitmapFonts.formatOneDecimal(snap.radar6hTotalMm)}MM", rightPadX, astroY + 57, rainCol, align = BitmapFonts.Align.RIGHT)
        if (astroH >= 78) {
            BitmapFonts.drawText(buf, snap.rainWindowText, padX, astroY + astroH - 13, rainCol)
        }
    }

    private fun renderWeekBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        history: HistoryPayload?,
        top: Int,
        bodyH: Int,
        historyError: String? = null
    ) {
        ChartRenderer.drawWeekRibbon(
            buf = buf,
            x = PAD,
            y = top + PAD,
            w = buf.width - PAD * 2,
            h = bodyH - PAD * 2,
            forecastDays = history?.forecastDays ?: emptyList(),
            ribbon = history?.ribbon3h ?: emptyList(),
            refP10 = history?.summary?.ref30dP10C,
            refP90 = history?.summary?.ref30dP90C,
            palette = palette,
            historyError = historyError
        )
    }

    private fun renderRegimeBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        history: HistoryPayload?,
        top: Int,
        bodyH: Int,
        historyError: String? = null
    ) {
        val w = buf.width
        val innerW = w - PAD * 2
        val innerH = bodyH - PAD * 2
        val topH = ((innerH - GAP) * 0.46).roundToInt().coerceAtLeast(122)
        val by = top + PAD + topH + GAP
        val botH = (top + bodyH - PAD - by).coerceAtLeast(116)
        val leftX = PAD
        val leftW = 362
        val rightX = leftX + leftW + GAP
        val rightW = w - rightX - PAD

        ChartRenderer.drawPanelFrame(buf, PAD, top + PAD, innerW, topH, palette)
        ChartRenderer.drawHarmonicBarsWithStripe(
            buf = buf,
            x = PAD + 1,
            y = top + PAD + 1,
            w = innerW - 2,
            h = topH - 2,
            bars = history?.bars ?: emptyList(),
            summary = history?.summary,
            palette = palette,
            title = "30D RANGE VS 1ST-HARMONIC NORMAL",
            showStripe = true,
            showSigmaBand = false
        )

        ChartRenderer.drawPanelFrame(buf, leftX, by, leftW, botH, palette)
        ChartRenderer.drawThermalHeatmap30x24(
            buf = buf,
            x = leftX + 1,
            y = by + 1,
            w = leftW - 2,
            h = botH - 2,
            matrix = history?.matrix30x24 ?: emptyList(),
            palette = palette,
            historyError = historyError
        )

        ChartRenderer.drawPanelFrame(buf, rightX, by, rightW, botH, palette)
        val biasList = history?.probeBias24h ?: emptyList()
        if (biasList.any { it != null }) {
            ChartRenderer.drawProbeBiasPanel(
                buf = buf,
                x = rightX + 1,
                y = by + 1,
                w = rightW - 2,
                h = botH - 2,
                bias24h = biasList,
                health = history?.probeHealth,
                palette = palette
            )
        } else {
            ChartRenderer.drawHydroPanel(
                buf = buf,
                x = rightX + 1,
                y = by + 1,
                w = rightW - 2,
                h = botH - 2,
                bars = history?.bars ?: emptyList(),
                stats = history?.regimeStats,
                palette = palette
            )
        }
    }

    private fun renderClimateBody(
        buf: PixelBuffer,
        palette: WeatherPalette,
        snap: WeatherSnapshot,
        history: HistoryPayload?,
        top: Int,
        bodyH: Int
    ) {
        val w = buf.width
        val innerW = w - PAD * 2
        val innerH = bodyH - PAD * 2
        val footH = 26
        val envH = ((innerH - footH - GAP * 2) * 0.58).roundToInt().coerceAtLeast(128)
        val py = top + PAD + envH + GAP
        val prcpH = (innerH - envH - footH - GAP * 2).coerceAtLeast(78)
        val fy = py + prcpH + GAP

        ChartRenderer.drawPanelFrame(buf, PAD, top + PAD, innerW, envH, palette)
        ChartRenderer.drawHarmonicBarsWithStripe(
            buf = buf,
            x = PAD + 1,
            y = top + PAD + 1,
            w = innerW - 2,
            h = envH - 2,
            bars = history?.bars ?: emptyList(),
            summary = history?.summary,
            palette = palette,
            title = "365D THERMAL ENVELOPE VS ±1σ NORMAL",
            showStripe = true,
            showSigmaBand = true
        )

        ChartRenderer.drawPanelFrame(buf, PAD, py, innerW, prcpH, palette)
        ChartRenderer.drawMonthlyPrecipWithMass(
            buf = buf,
            x = PAD + 1,
            y = py + 1,
            w = innerW - 2,
            h = prcpH - 2,
            months = history?.monthlyPrecip ?: emptyList(),
            bars = history?.bars ?: emptyList(),
            palette = palette
        )

        ChartRenderer.drawPanelFrame(buf, PAD, fy, innerW, footH, palette, fillSlot = WeatherPalettes.SKY_1)
        val s = history?.summary
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val dim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val dlH = snap.dayLengthMin / 60
        val dlM = snap.dayLengthMin % 60
        val deltaTxt = snap.daylightDeltaSec?.let { " (${formatDaylightDelta(it)}/D)" } ?: ""
        val leftInfo = "DAYLEN ${dlH}H${dlM.toString().padStart(2, '0')}M$deltaTxt · FROST ${s?.frostDays ?: 0}D · HDD ${s?.hdd18 ?: 0}"
        val footTextY = fy + (footH - 7) / 2
        BitmapFonts.drawText(buf, leftInfo, PAD + 9, footTextY, text)
        val rightInfo = if (s?.wettestLabel != null) "WET ${s.wettestLabel} ${s.wettestMm.roundToInt()}MM" else snap.sourceBadge
        BitmapFonts.drawText(buf, rightInfo, w - PAD - 9, footTextY, dim, align = BitmapFonts.Align.RIGHT)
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
        const val PAD = 6
        const val GAP = 6
    }
}
