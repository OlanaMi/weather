package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared weather station hardware props (consistent visual semantics across every diorama):
 * - Mast with Stevenson gill shield, heartbeat LED, spinning 3-cup anemometer, and wind/gust-driven striped windsock.
 * - Rain gauge with live precipitation fill level.
 */
object InstrumentProps {
    fun draw(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        drawProbeMast(buf, palette, layout.mastAnchor, state)
        layout.rainGaugeAnchor?.let { drawRainGauge(buf, palette, it, state) }
    }

    private fun drawProbeMast(
        buf: PixelBuffer,
        palette: WeatherPalette,
        anchor: Point,
        state: SceneState
    ) {
        val x = anchor.x
        val baseY = anchor.y
        val mastH = 74
        val topY = baseY - mastH

        val dk = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val md = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val lt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val shield = palette.colorAt(WeatherPalettes.SNOW)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)

        // Ground shadow, base flange & vertical pole
        buf.blendRect(x - 10, baseY, 22, 3, outline, 0.28f)
        buf.fillRect(x - 6, baseY - 3, 14, 3, md)
        buf.fillRect(x - 8, baseY - 1, 18, 1, dk)
        buf.fillRect(x, topY, 3, mastH, lt)
        buf.fillRect(x + 2, topY, 1, mastH, md)

        // Stevenson gill radiation shield
        val sy = baseY - 46
        for (plate in 0..3) {
            val py = sy + plate * 5
            val pw = if (plate == 0 || plate == 3) 18 else 16
            val px = x - pw / 2 + 1
            buf.fillRect(px - 1, py - 1, pw + 2, 4, outline)
            buf.fillRect(px, py, pw, 2, shield)
            buf.fillRect(px, py + 2, pw, 1, md)
        }

        // Probe telemetry heartbeat LED
        val pulseOn = (state.animTimeSec * 1.4f).toInt() % 3 == 0
        val ledColor = when {
            state.stale -> palette.colorAt(WeatherPalettes.ALERT)
            state.probeLive && pulseOn -> palette.colorAt(WeatherPalettes.GLOW_HI)
            state.probeLive -> palette.colorAt(WeatherPalettes.NATURE_LIGHT)
            pulseOn -> palette.colorAt(WeatherPalettes.WATER_HI)
            else -> palette.colorAt(WeatherPalettes.WATER)
        }
        buf.fillRect(x, sy + 7, 3, 3, ledColor)

        // Cross-arm + striped windsock driven by windX, windKmh, and gustKmh
        val sockY = topY + 14
        val dir = if (state.windX >= 0f) 1 else -1
        val armX0 = if (dir > 0) x + 3 else x - 9
        buf.fillRect(armX0, sockY, 6, 2, md)
        val sockStartX = if (dir > 0) x + 9 else x - 9
        val strength = (state.windKmh / 35f).coerceIn(0f, 1f)
        val gustFlutter = if (state.gustKmh >= 18f) 1.5f else 0.7f
        val alertCol = palette.colorAt(WeatherPalettes.ALERT)
        val stripeCol = palette.colorAt(WeatherPalettes.SNOW)
        val sockLen = 14
        for (i in 0 until sockLen) {
            val frac = i.toFloat() / sockLen
            val sx = sockStartX + dir * i
            val droop = ((1f - strength) * frac * frac * 9f).roundToInt()
            val wave = (sin(state.animTimeSec * (3.5f + strength * 7f) - i * 0.55f) * (frac * gustFlutter)).roundToInt()
            val h = ((5 - (frac * 3f).roundToInt())).coerceAtLeast(2)
            val cy = sockY + droop + wave
            val col = if ((i / 3) % 2 == 0) alertCol else stripeCol
            buf.fillRect(sx, cy, 1, h, col)
        }

        // Spinning 3-cup anemometer driven by windKmh
        val spinSpeed = (0.8f + state.windKmh * 0.25f).coerceAtMost(14f)
        val angle = state.animTimeSec * spinSpeed
        val arm = (abs(cos(angle.toDouble())) * 13.0).roundToInt().coerceAtLeast(3)
        buf.fillRect(x - arm, topY, arm * 2 + 3, 2, lt)
        val leftCupY = topY - 2
        val rightCupY = topY - 2
        val frontCol = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val backCol = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val leftIsFront = cos(angle.toDouble()) >= 0.0
        buf.fillRect(x - arm - 3, leftCupY, 4, 6, outline)
        buf.fillRect(x - arm - 2, leftCupY + 1, 2, 4, if (leftIsFront) frontCol else backCol)
        buf.fillRect(x + arm + 2, rightCupY, 4, 6, outline)
        buf.fillRect(x + arm + 3, rightCupY + 1, 2, 4, if (leftIsFront) backCol else frontCol)
        // Top cap
        buf.fillRect(x - 1, topY - 3, 5, 3, md)
        buf.fillRect(x, topY - 2, 3, 1, lt)
    }

    private fun drawRainGauge(
        buf: PixelBuffer,
        palette: WeatherPalette,
        anchor: Point,
        state: SceneState
    ) {
        val x = anchor.x
        val baseY = anchor.y
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val md = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val lt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val water = palette.colorAt(WeatherPalettes.WATER)

        // Ground shadow, pedestal & funnel cylinder
        buf.blendRect(x - 6, baseY, 12, 2, outline, 0.26f)
        buf.fillRect(x - 5, baseY - 14, 10, 14, outline)
        buf.fillRect(x - 4, baseY - 13, 8, 12, md)
        buf.fillRect(x - 6, baseY - 16, 12, 3, lt)
        if (state.precipKind == PrecipKind.RAIN || state.precipKind == PrecipKind.STORM || state.precipKind == PrecipKind.DRIZZLE) {
            val fillH = (3 + (state.precipIntensity * 5f).roundToInt()).coerceIn(2, 8)
            buf.fillRect(x - 2, baseY - 2 - fillH, 4, fillH, water)
        }
    }
}
