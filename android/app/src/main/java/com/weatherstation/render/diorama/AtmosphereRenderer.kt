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
 * Shared atmosphere engine:
 * - Dynamic 4-stop time-of-day & overcast sky ramp on WORKSHOP_DAY (strictly palette-pure on night/phosphor themes)
 *   with Bayer 4x4 dithering.
 * - Twinkling stars with bright cross glints, soft sun halo, phase-accurate moon masked against local sky band.
 * - Two-layer organic stepped cumulus/stratus clouds tucked beneath the HUD band.
 * - Wind-slanted precipitation occluded by shelterBounds, expanding water ripples, roof-edge drips,
 *   wet surface sheen, gust leaves, and warm-night fireflies.
 */
object AtmosphereRenderer {

    private val BAYER_4X4 = intArrayOf(
        0, 8, 2, 10,
        12, 4, 14, 6,
        3, 11, 1, 9,
        15, 7, 13, 5
    )

    private fun rgb(hex: Int): Int = (0xFF shl 24) or (hex and 0xFFFFFF)

    private fun isGoldenHour(state: SceneState): Boolean =
        !state.isNight && (state.sunFrac < 0.16f || state.sunFrac > 0.84f)

    private fun skyStops(palette: WeatherPalette, state: SceneState): IntArray {
        val sky0 = palette.colorAt(WeatherPalettes.SKY_0)
        val sky1 = palette.colorAt(WeatherPalettes.SKY_1)
        val sky2 = palette.colorAt(WeatherPalettes.SKY_2)
        val sky3 = palette.colorAt(WeatherPalettes.SKY_3)

        if (palette.id != WeatherPalettes.WORKSHOP_DAY.id) {
            return when {
                state.isNight -> intArrayOf(sky0, sky0, sky1, sky2)
                state.cloudPct >= 80 -> intArrayOf(sky1, sky1, sky2, sky3)
                else -> intArrayOf(sky0, sky1, sky2, sky3)
            }
        }

        if (state.isNight) {
            return intArrayOf(rgb(0x090E1B), rgb(0x0D1426), rgb(0x121C33), rgb(0x18243E))
        }

        val overcastStops = if (state.precipKind == PrecipKind.STORM) {
            intArrayOf(rgb(0x273242), rgb(0x384558), rgb(0x4C5B70), rgb(0x637388))
        } else {
            intArrayOf(rgb(0x445468), rgb(0x5E7085), rgb(0x7B8EA3), rgb(0x99ABBD))
        }

        val clearDayStops = intArrayOf(rgb(0x234B82), rgb(0x3A6FB0), rgb(0x5F99D4), rgb(0x93C2EA))
        val goldenStops = intArrayOf(rgb(0x232D4E), rgb(0x544B68), rgb(0xA86A5C), rgb(0xE69E5E))

        val baseStops = if (isGoldenHour(state)) {
            val edgeDist = minOf(state.sunFrac, 1f - state.sunFrac)
            val gf = (1f - (edgeDist / 0.16f)).coerceIn(0f, 1f)
            IntArray(4) { i -> PixelBuffer.blendColor(clearDayStops[i], goldenStops[i], gf * 0.85f + 0.15f) }
        } else {
            clearDayStops
        }

        val cloudBlend = ((state.cloudPct - 35) / 55f).coerceIn(0f, 1f)
        if (cloudBlend <= 0.01f) return baseStops
        return IntArray(4) { i -> PixelBuffer.blendColor(baseStops[i], overcastStops[i], cloudBlend) }
    }

    fun drawSkyAndCelestials(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val w = layout.width
        val h = layout.height

        // Lightning flash uses brightest cloud slot.
        if (state.flashIntensity > 0.35f) {
            buf.fillRect(0, 0, w, h, palette.colorAt(WeatherPalettes.CLOUD_LIGHT))
            return
        }

        val bandColors = skyStops(palette, state)
        val bandH = (layout.groundY / 4).coerceAtLeast(16)
        val ditherH = 14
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

        // Twinkling stars only when sky isn't heavily overcast or precipitating
        val showStars = state.cloudPct < 75 &&
            state.precipKind == PrecipKind.NONE &&
            (state.isNight || (isGoldenHour(state) && state.cloudPct < 30))
        if (showStars) {
            val starCount = when {
                state.isNight && state.cloudPct < 50 -> 58
                state.isNight -> 24
                else -> 12
            }
            val starCol = palette.colorAt(WeatherPalettes.TEXT)
            val dimCol = palette.colorAt(WeatherPalettes.TEXT_DIM)
            val hiCol = palette.colorAt(WeatherPalettes.SNOW)
            val maxStarY = (layout.groundY * 0.68).roundToInt().coerceAtLeast(1)
            for (i in 0 until starCount) {
                val sx = hash(i * 17 + 3) % w
                val sy = hash(i * 31 + 11) % maxStarY
                val phase = ((state.animTimeSec * 2.0f).toInt() + i * 7) % 37
                val col = if (phase < 4) dimCol else if (phase > 33) hiCol else starCol
                if (state.isNight && i % 11 == 0 && phase > 16) {
                    buf.setPixel(sx, sy, hiCol)
                    buf.setPixel(sx - 1, sy, starCol)
                    buf.setPixel(sx + 1, sy, starCol)
                    buf.setPixel(sx, sy - 1, starCol)
                    buf.setPixel(sx, sy + 1, starCol)
                } else if (i % 7 == 0 && state.isNight) {
                    buf.fillRect(sx, sy, 2, 2, col)
                } else {
                    buf.setPixel(sx, sy, col)
                }
            }
        }

        // Sun / Moon arc respecting cloud cover & precipitation (DAYLIGHT bar handles solar progress)
        val arcCx = (w * 0.56).roundToInt()
        val arcCy = (layout.groundY * 0.88).roundToInt()
        val arcRx = (w * 0.28).roundToInt()
        val arcRy = (layout.groundY * 0.58).roundToInt()
        val bodyAngle = PI + state.sunFrac * PI
        val bx = arcCx + (cos(bodyAngle) * arcRx).roundToInt()
        val by = arcCy + (sin(bodyAngle) * arcRy).roundToInt()
        val localBand = (by / bandH).coerceIn(0, 3)
        val localSky = bandColors[localBand]
        if (state.isNight) {
            if (state.cloudPct < 80 && state.precipKind == PrecipKind.NONE) {
                val veiled = state.cloudPct >= 55
                drawMoon(buf, bx, by, 10, state.moonPhase, palette, localSky, showHalo = !veiled, veiled = veiled)
            }
        } else if (state.cloudPct < 75 && state.precipKind == PrecipKind.NONE) {
            val sunOuter = palette.colorAt(WeatherPalettes.SUN)
            val sunCore = palette.colorAt(WeatherPalettes.GLOW_HI)
            if (state.cloudPct >= 50) {
                val muted = PixelBuffer.blendColor(localSky, sunOuter, 0.55f)
                buf.blendRect(bx - 12, by - 12, 24, 24, muted, 0.12f)
                buf.fillCircle(bx, by, 9, muted)
            } else {
                buf.blendRect(bx - 16, by - 16, 32, 32, sunOuter, 0.09f)
                buf.blendRect(bx - 12, by - 12, 24, 24, sunOuter, 0.18f)
                buf.fillCircle(bx, by, 9, sunOuter)
                buf.fillCircle(bx, by, 6, sunCore)
                for (k in 0 until 8) {
                    val a = k * PI / 4.0 + state.animTimeSec * 0.10
                    val rx0 = bx + (cos(a) * 12).roundToInt()
                    val ry0 = by + (sin(a) * 12).roundToInt()
                    val rx1 = bx + (cos(a) * 16).roundToInt()
                    val ry1 = by + (sin(a) * 16).roundToInt()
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
        skyBg: Int,
        showHalo: Boolean,
        veiled: Boolean = false
    ) {
        val rawMoonCol = palette.colorAt(WeatherPalettes.MOON)
        val moonCol = if (veiled) PixelBuffer.blendColor(skyBg, rawMoonCol, 0.55f) else rawMoonCol
        if (showHalo) {
            buf.blendRect(cx - r - 6, cy - r - 6, (r + 6) * 2, (r + 6) * 2, moonCol, 0.07f)
            buf.blendRect(cx - r - 3, cy - r - 3, (r + 3) * 2, (r + 3) * 2, moonCol, 0.10f)
        }
        buf.fillCircle(cx, cy, r, moonCol)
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
        val isDayPal = palette.id == WeatherPalettes.WORKSHOP_DAY.id
        val golden = isDayPal && isGoldenHour(state)
        val countMid = when {
            state.cloudPct < 15 -> 1
            state.cloudPct < 45 -> 3
            state.cloudPct < 75 -> 4
            else -> 6
        }
        val countFar = if (state.cloudPct >= 30) countMid else 0

        val baseDark = palette.colorAt(WeatherPalettes.CLOUD_DARK)
        val baseLight = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
        val shadowCol = PixelBuffer.blendColor(baseDark, palette.colorAt(WeatherPalettes.STRUCT_DARK), 0.35f)

        val farBody = if (isDayPal && !state.isNight) PixelBuffer.blendColor(baseDark, shadowCol, 0.25f) else baseDark
        val midRim = if (golden) PixelBuffer.blendColor(baseLight, rgb(0xE89E68), 0.55f) else baseLight
        val span = layout.width + 200
        val driftPx = state.windX * state.animTimeSec * 0.20f
        val bandMaxY = (layout.groundY * 0.54).roundToInt().coerceAtLeast(48)

        // Far low cloud deck (slower, smaller, dimmer)
        for (i in 0 until countFar) {
            val cw = 64 + (i % 3) * 26
            val ch = 12 + (i % 2) * 5
            val baseX = i * (span / countFar.toFloat()) + driftPx * 0.42f + 45f
            val cx = (((baseX % span) + span) % span - 100f).roundToInt()
            val cy = (bandMaxY - 12 + (i % 2) * 10).coerceAtLeast(40)
            drawCloudPuff(buf, cx, cy, cw, ch, farBody, baseDark, shadowCol)
        }

        // Mid cumulus layer (richer puffs kept clear of top HUD text band)
        for (i in 0 until countMid) {
            val cw = 72 + (i % 3) * 32
            val ch = 16 + (i % 2) * 7
            val speedFactor = 0.72f + (i % 3) * 0.24f
            val baseX = i * (span / countMid.toFloat()) + driftPx * speedFactor
            val cx = (((baseX % span) + span) % span - 100f).roundToInt()
            val cy = 32 + (i % 3) * ((bandMaxY - 34).coerceAtLeast(18) / 3)
            drawCloudPuff(buf, cx, cy, cw, ch, baseDark, midRim, shadowCol)
        }
    }

    private fun drawCloudPuff(
        buf: PixelBuffer,
        cx: Int,
        cy: Int,
        cw: Int,
        ch: Int,
        bodyCol: Int,
        rimCol: Int,
        underCol: Int
    ) {
        val r1 = (ch * 0.65).roundToInt().coerceAtLeast(6)
        val r2 = (ch * 0.85).roundToInt().coerceAtLeast(8)
        val r3 = (ch * 0.58).roundToInt().coerceAtLeast(6)
        val baseY = cy + r2 / 2

        // Rounded overlapping domes + flat base
        buf.fillCircle(cx + cw / 4, baseY - r1 / 2, r1, rimCol)
        buf.fillCircle(cx + cw / 2, baseY - r2 / 2 - 2, r2, rimCol)
        buf.fillCircle(cx + (cw * 3) / 4, baseY - r3 / 2, r3, rimCol)

        buf.fillCircle(cx + cw / 4, baseY - r1 / 2 + 2, r1, bodyCol)
        buf.fillCircle(cx + cw / 2, baseY - r2 / 2, r2, bodyCol)
        buf.fillCircle(cx + (cw * 3) / 4, baseY - r3 / 2 + 2, r3, bodyCol)
        buf.fillRect(cx + 8, baseY - 2, cw - 16, ch / 2 + 4, bodyCol)
        buf.fillCircle(cx + 10, baseY + ch / 4, (ch / 3).coerceAtLeast(4), bodyCol)
        buf.fillCircle(cx + cw - 10, baseY + ch / 4, (ch / 3).coerceAtLeast(4), bodyCol)

        // Flat shaded underside
        buf.fillRect(cx + 10, baseY + ch / 2, cw - 20, 3, underCol)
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

        val isRaining = state.precipKind == PrecipKind.RAIN ||
            state.precipKind == PrecipKind.DRIZZLE ||
            state.precipKind == PrecipKind.STORM

        // Wet surface sheen on exposed ground during rain
        if (isRaining && state.precipIntensity >= 0.35f) {
            val sheenCol = palette.colorAt(WeatherPalettes.WATER_HI)
            val shelter = layout.shelterBounds
            if (shelter != null) {
                buf.blendRect(0, layout.groundY, shelter.left, 2, sheenCol, 0.14f)
                buf.blendRect(shelter.right, layout.groundY, layout.width - shelter.right, 2, sheenCol, 0.14f)
            } else {
                buf.blendRect(0, layout.groundY, layout.width, 2, sheenCol, 0.14f)
            }
            // Roof-edge drip beads falling off shelter overhang
            if (shelter != null) {
                val dripCol = palette.colorAt(WeatherPalettes.PRECIP)
                for (d in 0..2) {
                    val phase = (state.animTimeSec * (1.8f + d * 0.4f) + d * 0.37f) % 1f
                    val dy = shelter.top + 4 + (phase * (layout.groundY - shelter.top - 5)).roundToInt()
                    val dx = shelter.right - 2 + (d - 1) * 3
                    buf.fillRect(dx, dy, 1, 3, dripCol)
                }
            }
        }

        if (state.precipKind != PrecipKind.NONE && state.precipIntensity > 0f) {
            drawPrecipLayer(buf, palette, layout, state, isFront = true, scene = scene)
        }

        // Gust-driven fluttering leaves (Apr-Nov only so winter has no "butterflies")
        if (state.month in 4..11 &&
            (state.gustKmh >= 26f || abs(state.windX) >= 28f) &&
            state.precipKind != PrecipKind.SNOW
        ) {
            val isAutumn = state.month in 10..11
            val isDayPal = palette.id == WeatherPalettes.WORKSHOP_DAY.id
            val leafCol1 = if (isAutumn) palette.colorAt(WeatherPalettes.GLOW_EDGE) else palette.colorAt(WeatherPalettes.NATURE_MID)
            val leafCol2 = if (isAutumn) {
                if (isDayPal && !state.isNight) rgb(0xC89448) else palette.colorAt(WeatherPalettes.GLOW_CORE)
            } else {
                palette.colorAt(WeatherPalettes.NATURE_LIGHT)
            }
            val w = layout.width
            val h = layout.groundY
            val speed = if (abs(state.windX) >= 10f) state.windX * 1.1f else 32f
            for (i in 0 until 8) {
                val lx = ((((hash(i * 53 + 7) % w) + speed * state.animTimeSec * (0.75f + (i % 3) * 0.2f)) % w + w) % w).roundToInt()
                val baseY = (hash(i * 29 + 19) % (h - 24).coerceAtLeast(1)) + 16
                val ly = (baseY + sin(state.animTimeSec * 4.2f + i * 1.7f) * 6f).roundToInt().coerceIn(8, h - 2)
                buf.fillRect(lx, ly, 2, 1, if (i % 2 == 0) leafCol1 else leafCol2)
                if ((state.animTimeSec * 6f + i).toInt() % 2 == 0) buf.setPixel(lx + 1, ly + 1, if (i % 2 == 0) leafCol1 else leafCol2)
            }
        }

        // Warm calm-night fireflies
        if (state.isNight && state.tempC >= 15f && state.precipKind == PrecipKind.NONE && state.windKmh < 18f) {
            val moteCol = palette.colorAt(WeatherPalettes.GLOW_HI)
            val glowCol = palette.colorAt(WeatherPalettes.GLOW_CORE)
            val w = layout.width
            val g = layout.groundY
            for (i in 0 until 9) {
                val pulse = sin(state.animTimeSec * 2.2f + i * 1.9f)
                if (pulse < 0.05f) continue
                val fx = ((hash(i * 61 + 13) % (w - 40)) + 20 + (sin(state.animTimeSec * 0.7f + i * 2.3f) * 10f).roundToInt())
                val fy = g - 8 - (hash(i * 37 + 29) % 30) + (cos(state.animTimeSec * 0.9f + i * 1.4f) * 5f).roundToInt()
                buf.blendRect(fx - 1, fy - 1, 3, 3, glowCol, 0.28f * pulse)
                buf.setPixel(fx, fy, moteCol)
            }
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
        val baseCount = if (isSnow) 72 else (if (state.precipKind == PrecipKind.STORM) 150 else 95)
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

            if (shelter != null && shelter.contains(x, y)) continue

            val hit = scene?.rainHitAt(x, layout)
            if (hit != null && hit.kind != SurfaceKind.NONE && y >= hit.y) {
                if (isFront && !isSnow) {
                    val phase = (i + (state.animTimeSec * 12).toInt()) % 6
                    if (hit.kind == SurfaceKind.WATER) {
                        val rw = when (phase) {
                            0 -> 3
                            1 -> 7
                            2 -> 11
                            else -> 0
                        }
                        if (rw > 0) buf.fillRect(x - rw / 2, hit.y, rw, 1, splashCol)
                    } else if (phase == 0) {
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
