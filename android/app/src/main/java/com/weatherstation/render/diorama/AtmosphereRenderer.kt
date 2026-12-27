package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared palette-pure atmosphere engine:
 * - Discrete palette-indexed sky bands with Bayer 4x4 dithering (zero RGB blending).
 * - Stars, sun/moon arc (waxing/waning crescent from moonPhase), wind-driven clouds.
 * - Wind-slanted rain/snow occluded by shelterBounds, terminating with splashes/ripples at rainHitAt(x).
 */
object AtmosphereRenderer {

    private val BAYER_4X4 = intArrayOf(
        0, 8, 2, 10,
        12, 4, 14, 6,
        3, 11, 1, 9,
        15, 7, 13, 5
    )

    fun drawSkyAndCelestials(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val w = layout.width
        val h = layout.height
        val sky0 = palette.colorAt(WeatherPalettes.SKY_0)
        val sky1 = palette.colorAt(WeatherPalettes.SKY_1)
        val sky2 = palette.colorAt(WeatherPalettes.SKY_2)
        val sky3 = palette.colorAt(WeatherPalettes.SKY_3)

        // Lightning flash uses brightest sky band (still strictly palette-indexed).
        val flash = state.flashIntensity > 0.35f
        if (flash) {
            buf.fillRect(0, 0, w, h, palette.colorAt(WeatherPalettes.CLOUD_LIGHT))
            return
        }

        // Shift band stops discretely for night / overcast while staying 100% palette-pure.
        val bandColors = if (state.isNight) {
            intArrayOf(sky0, sky0, sky1, sky2)
        } else if (state.cloudPct >= 80) {
            intArrayOf(sky1, sky1, sky2, sky3)
        } else {
            intArrayOf(sky0, sky1, sky2, sky3)
        }

        val bandH = (layout.groundY / 4).coerceAtLeast(16)
        val ditherH = 12
        for (y in 0 until h) {
            val rowOff = y * w
            val band = (y / bandH).coerceIn(0, 3)
            val posInBand = y - band * bandH
            val cMain = bandColors[band]
            val cNext = bandColors[(band + 1).coerceAtMost(3)]
            val rowDistFromEnd = bandH - posInBand
            if (band < 3 && rowDistFromEnd <= ditherH) {
                val threshold = ((ditherH - rowDistFromEnd) * 16) / ditherH
                val bayerRow = (y and 3) shl 2
                for (x in 0 until w) {
                    val b = BAYER_4X4[bayerRow + (x and 3)]
                    buf.pixels[rowOff + x] = if (b < threshold) cNext else cMain
                }
            } else {
                buf.pixels.fill(cMain, rowOff, rowOff + w)
            }
        }

        // Twinkling stars on night or clear sky
        if (state.isNight || state.cloudPct < 45) {
            val starCount = if (state.precipKind == PrecipKind.STORM) 8 else if (state.isNight) 54 else 14
            val starCol = palette.colorAt(WeatherPalettes.TEXT)
            val dimCol = palette.colorAt(WeatherPalettes.TEXT_DIM)
            for (i in 0 until starCount) {
                val sx = hash(i * 17 + 3) % w
                val sy = hash(i * 31 + 11) % (layout.groundY * 2 / 3).coerceAtLeast(1)
                val phase = ((state.animTimeSec * 2.0f).toInt() + i * 7) % 37
                val col = if (phase < 4) dimCol else starCol
                if (i % 7 == 0 && state.isNight) {
                    buf.fillRect(sx, sy, 2, 2, col)
                } else {
                    buf.setPixel(sx, sy, col)
                }
            }
        }

        // Sun / Moon arc anchored proportionally to groundY
        val arcCx = (w * 0.68).roundToInt()
        val arcCy = (layout.groundY * 0.72).roundToInt()
        val arcRx = (w * 0.22).roundToInt()
        val arcRy = (layout.groundY * 0.50).roundToInt()
        val refCol = palette.colorAt(WeatherPalettes.CARD_BORDER)
        for (i in 0..24) {
            val a = PI + (i.toDouble() / 24.0) * PI
            buf.setPixel(
                arcCx + (cos(a) * arcRx).roundToInt(),
                arcCy + (sin(a) * arcRy).roundToInt(),
                refCol
            )
        }
        val bodyAngle = PI + state.sunFrac * PI
        val bx = arcCx + (cos(bodyAngle) * arcRx).roundToInt()
        val by = arcCy + (sin(bodyAngle) * arcRy).roundToInt()
        if (state.isNight) {
            drawMoon(buf, bx, by, 10, state.moonPhase, palette, bandColors[0])
        } else {
            val sunOuter = palette.colorAt(WeatherPalettes.SUN)
            val sunCore = palette.colorAt(WeatherPalettes.GLOW_HI)
            buf.fillCircle(bx, by, 10, sunOuter)
            buf.fillCircle(bx, by, 7, sunCore)
            if (state.cloudPct < 60) {
                for (k in 0 until 8) {
                    val a = k * PI / 4.0 + state.animTimeSec * 0.12
                    val rx0 = bx + (cos(a) * 13).roundToInt()
                    val ry0 = by + (sin(a) * 13).roundToInt()
                    val rx1 = bx + (cos(a) * 17).roundToInt()
                    val ry1 = by + (sin(a) * 17).roundToInt()
                    buf.drawLine(rx0, ry0, rx1, ry1, sunOuter)
                }
            }
        }
    }

    private fun drawMoon(
        buf: PixelBuffer,
        cx: Int,
        cy: Int,
        r: Int,
        phase: Float,
        palette: WeatherPalette,
        skyBg: Int
    ) {
        val moonCol = palette.colorAt(WeatherPalettes.MOON)
        buf.fillCircle(cx, cy, r, moonCol)
        // Waxing/waning crescent mask using moonPhase in [0, 1): 0.5 = full.
        val illum = (1.0 - abs(phase - 0.5) * 2.0).toFloat()
        val offsetSign = if (phase < 0.5f) -1f else 1f
        val cutX = cx + (offsetSign * illum * r * 1.45f).roundToInt()
        if (illum < 0.92f) {
            buf.fillCircle(cutX, cy - 1, r, skyBg)
        }
    }

    fun drawBackClouds(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val count = when {
            state.cloudPct < 15 -> 1
            state.cloudPct < 45 -> 3
            state.cloudPct < 75 -> 5
            else -> 7
        }
        val dark = palette.colorAt(WeatherPalettes.CLOUD_DARK)
        val light = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
        val shadow = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val span = layout.width + 180
        val driftPx = state.windX * state.animTimeSec * 0.22f

        for (i in 0 until count) {
            val cw = 72 + (i % 3) * 34
            val ch = 18 + (i % 2) * 8
            val speedFactor = 0.65f + (i % 3) * 0.28f
            val baseX = (i * (span / count.toFloat()) + driftPx * speedFactor)
            val wrapped = ((baseX % span) + span) % span - 90f
            val cx = wrapped.roundToInt()
            val cy = 14 + (i % 3) * 20

            buf.fillRect(cx + 12, cy, cw - 24, ch, dark)
            buf.fillRect(cx, cy + 6, cw, ch - 6, dark)
            buf.fillRect(cx + 18, cy - 5, cw / 3, 7, dark)
            buf.fillRect(cx + cw / 2, cy - 3, cw / 3, 5, dark)
            // Rim highlights
            buf.fillRect(cx + 18, cy - 4, cw / 3 - 4, 2, light)
            buf.fillRect(cx + 6, cy + 6, cw - 24, 2, light)
            buf.fillRect(cx + 4, cy + ch - 3, cw - 8, 3, shadow)
        }
    }

    fun drawBackParticles(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        if (state.precipKind == PrecipKind.NONE || state.precipIntensity <= 0f) return
        drawPrecipLayer(buf, palette, layout, state, isFront = false)
    }

    fun drawFrontParticlesAndFog(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState,
        scene: DioramaScene
    ) {
        if (state.precipKind == PrecipKind.STORM && state.flashIntensity > 0.2f) {
            val boltCol = palette.colorAt(WeatherPalettes.GLOW_HI)
            val bx = (layout.width * 0.62).roundToInt()
            buf.drawLine(bx, 10, bx - 14, 52, boltCol)
            buf.drawLine(bx - 14, 52, bx + 4, 52, boltCol)
            buf.drawLine(bx + 4, 52, bx - 10, layout.groundY - 12, boltCol)
            buf.drawLine(bx + 1, 10, bx - 13, 52, palette.colorAt(WeatherPalettes.SUN))
        }

        if (state.precipKind != PrecipKind.NONE && state.precipIntensity > 0f) {
            drawPrecipLayer(buf, palette, layout, state, isFront = true, scene = scene)
        }

        // Subtle palette-pure dithered fog veil
        if (state.fogDensity > 0.05f) {
            val fogCol = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
            val fogTop = (layout.groundY - (layout.height * 0.35f * state.fogDensity).roundToInt()).coerceAtLeast(0)
            for (y in fogTop until layout.groundY) {
                val frac = (y - fogTop).toFloat() / (layout.groundY - fogTop).coerceAtLeast(1)
                val step = if (frac > 0.6f) 2 else 4
                for (x in (y and 1) until layout.width step step) {
                    buf.setPixel(x, y, fogCol)
                }
            }
        }
    }

    private fun drawPrecipLayer(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState,
        isFront: Boolean,
        scene: DioramaScene? = null
    ) {
        val isSnow = state.precipKind == PrecipKind.SNOW
        val baseCount = if (isSnow) 70 else (if (state.precipKind == PrecipKind.STORM) 150 else 95)
        val count = ((baseCount * state.precipIntensity).roundToInt() / (if (isFront) 1 else 2)).coerceAtLeast(10)
        val speedY = if (isSnow) 28f else if (state.precipKind == PrecipKind.STORM) 230f else 170f
        val slantX = ((state.windX * 0.16f).roundToInt()).coerceIn(-12, 12)
        val streakLen = if (state.precipKind == PrecipKind.STORM) 10 else if (state.precipKind == PrecipKind.DRIZZLE) 4 else 7
        val w = layout.width
        val h = layout.height
        val shelter = layout.shelterBounds

        val mainCol = if (isSnow) palette.colorAt(WeatherPalettes.SNOW)
            else palette.colorAt(if (isFront) WeatherPalettes.PRECIP else WeatherPalettes.PRECIP_DIM)
        val splashCol = palette.colorAt(WeatherPalettes.WATER_HI)

        val seedOffset = if (isFront) 509 else 131
        for (i in 0 until count) {
            val h1 = hash(i * 41 + seedOffset)
            val h2 = hash(i * 73 + seedOffset)
            val rawX = h1 % w + state.windX * state.animTimeSec * (if (isFront) 0.55f else 0.35f)
            val rawY = h2 % h + speedY * state.animTimeSec * (0.85f + (i % 4) * 0.12f)
            val x = (((rawX % w) + w) % w).roundToInt()
            val y = (((rawY % h) + h) % h).roundToInt()

            // Occlude precipitation inside shelter dry-zone overhang.
            if (shelter != null && shelter.contains(x, y)) continue

            val hit = scene?.rainHitAt(x, layout)
            if (hit != null && hit.kind != SurfaceKind.NONE && y >= hit.y) {
                if (isFront && !isSnow && (i + (state.animTimeSec * 12).toInt()) % 5 == 0) {
                    if (hit.kind == SurfaceKind.WATER) {
                        buf.fillRect(x - 3, hit.y, 7, 1, splashCol)
                    } else {
                        buf.setPixel(x - 1, hit.y - 1, splashCol)
                        buf.setPixel(x + 1, hit.y - 1, splashCol)
                    }
                }
                continue
            }

            if (isSnow) {
                val sz = if (isFront && i % 4 == 0) 3 else if (isFront) 2 else 1
                val sway = (sin(state.animTimeSec * 1.8f + i) * 3f).roundToInt()
                buf.fillRect(x + sway, y, sz, sz, mainCol)
            } else {
                buf.drawLine(x, y, x + slantX / 2, y + streakLen, mainCol)
            }
        }
    }

    private fun hash(n: Int): Int {
        var x = n xor (n ushr 16)
        x *= 0x45D9F3B
        x = x xor (x ushr 16)
        x *= 0x45D9F3B
        x = x xor (x ushr 16)
        return x and 0x7FFFFFFF
    }
}
