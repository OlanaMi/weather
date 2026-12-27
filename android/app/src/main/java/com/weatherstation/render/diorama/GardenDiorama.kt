package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Second first-party diorama: rolling 2-layer hills, real glass A-frame greenhouse
 * with brick kneewall/mullions/interior plants/grow-lamp glow/specular glint,
 * wind-swaying serrated pines, temperature-reactive oak (bare winter/autumn/lush summer),
 * irregular grass tufts, stepping stones, birdbath water surface, frost riming & shadows.
 */
class GardenDiorama : DioramaScene {
    override val id: String = "garden"
    override val displayName: String = "Garden"
    override val defaultBackdrop: DioramaBackdrop = DioramaBackdrop.VILLAGE

    override fun createLayout(width: Int, height: Int): DioramaLayout {
        val groundY = height - 24
        val ghRight = 288
        return DioramaLayout(
            width = width,
            height = height,
            groundY = groundY,
            mastAnchor = Point(458, groundY),
            rainGaugeAnchor = Point(502, groundY),
            actorAnchor = Point(368, groundY),
            petAnchor = Point(322, groundY),
            petShelterAnchor = Point(ghRight + 10, groundY),
            shelterBounds = Rect(ghRight - 2, groundY - 44, ghRight + 28, groundY),
            heroHudRect = Rect(14, 12, 270, 96),
            clockHudRect = Rect(width - 210, 12, width - 14, 96),
            actorStyle = ActorStyle.GARDENER,
            actorRoamMinX = 172,
            actorRoamMaxX = 530,
            petRoamMinX = 112,
            petRoamMaxX = 556,
            catPerches = listOf(
                CatPerch(Point(152, groundY - 11), jumpFromX = 172, mugOffsetX = 8, canParkMug = true),
                CatPerch(Point(545, groundY - 9), jumpFromX = 530, mugOffsetX = -2, canParkMug = true)
            ),
            birdPerches = listOf(
                BirdPerch(Point(578, groundY - 53), treeBaseX = 570),
                BirdPerch(Point(118, groundY - 53), treeBaseX = 118),
                BirdPerch(Point(418, groundY - 21), treeBaseX = null),
                BirdPerch(Point(58, groundY - 53), treeBaseX = 58)
            )
        )
    }

    override fun drawHorizon(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        HorizonRenderer.draw(buf, palette, layout, state, defaultBackdrop)
    }

    override fun drawMidground(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val w = layout.width
        val g = layout.groundY
        val tDk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val tMd = palette.colorAt(WeatherPalettes.NATURE_MID)
        val tLt = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val soil = palette.colorAt(WeatherPalettes.TERRAIN_DARK)
        val path = palette.colorAt(WeatherPalettes.TERRAIN_LIGHT)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val stDk = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val stMd = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val stLt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        val glowCore = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val warmLit = state.isNight || state.sunFrac < 0.10f || state.sunFrac > 0.90f || state.precipKind == PrecipKind.STORM
        val frosty = state.tempC <= 1.0f && state.snowCover <= 0.1f

        // Lawn & earth ground
        buf.fillRect(0, g, w, layout.height - g, soil)
        buf.fillRect(0, g, w, 5, tDk)
        buf.fillRect(0, g, w, 3, tMd)
        buf.fillRect(0, g, w, 1, if (frosty) snow else tLt)

        // Wind-bent irregular grass blade tufts
        val windLean = (state.windX * 0.05f).roundToInt().coerceIn(-2, 2)
        var tx = 6
        while (tx < w) {
            if (tx !in 174..294) {
                val h = 2 + (tx * 7) % 3
                buf.drawLine(tx, g, tx + windLean, g - h, if (frosty) palette.colorAt(WeatherPalettes.WATER_HI) else tLt)
                if (tx % 22 == 0) buf.setPixel(tx + 3, g - 1, tMd)
            }
            tx += 9
        }

        // Textured stepping stones
        var sx = 294
        while (sx < 444) {
            buf.fillRect(sx, g + 2, 16, 4, path)
            buf.fillRect(sx + 1, g + 2, 14, 1, stLt)
            buf.fillRect(sx, g + 5, 16, 1, stDk)
            sx += 26
        }

        // Low picket fence with crossbars
        var fx = 8
        while (fx < w) {
            if (fx !in 174..318) {
                buf.fillRect(fx, g - 13, 4, 13, stMd)
                buf.fillRect(fx + 1, g - 15, 2, 2, if (frosty) snow else stLt)
            }
            fx += 14
        }
        buf.fillRect(8, g - 10, 166, 2, stMd)
        buf.fillRect(320, g - 10, w - 328, 2, stMd)

        // Ground shadows under trees, greenhouse, bench, stump, and birdbath
        buf.blendRect(40, g, 38, 3, outline, 0.28f)
        buf.blendRect(102, g, 34, 3, outline, 0.28f)
        buf.blendRect(138, g, 28, 3, outline, 0.28f)
        buf.blendRect(178, g, 114, 4, outline, 0.30f)
        buf.blendRect(394, g, 28, 3, outline, 0.28f)
        buf.blendRect(537, g, 17, 3, outline, 0.28f)
        buf.blendRect(544, g, 54, 4, outline, 0.28f)

        // Wind-swaying trees
        val sway = ((state.windX * 0.08f) * sin(state.animTimeSec * 1.9f)).roundToInt().coerceIn(-4, 4)
        drawPine(buf, 58, g, sway, palette, state.snowCover > 0.1f, frosty, state.isNight)
        drawPine(buf, 118, g, sway, palette, state.snowCover > 0.1f, frosty, state.isNight)
        drawOak(buf, 570, g, sway, palette, state.month, state.tempC, state.snowCover > 0.1f, frosty, state.isNight)

        // Small flowering shrub cluster near right fence
        buf.fillCircle(526, g - 4, 6, tDk)
        buf.fillCircle(524, g - 5, 4, tMd)
        if (state.month in 4..9 && state.tempC > 6f) {
            buf.setPixel(523, g - 6, palette.colorAt(WeatherPalettes.SUN))
            buf.setPixel(527, g - 4, palette.colorAt(WeatherPalettes.ALERT))
        }

        // Wooden garden bench (cat perch / tea-mug spot, x=138..166, seat top g-11)
        val bark = barkColors(palette, state.isNight)
        buf.fillRect(140, g - 8, 3, 8, bark.dk)
        buf.fillRect(161, g - 8, 3, 8, bark.dk)
        buf.fillRect(138, g - 11, 28, 3, bark.md)
        buf.fillRect(138, g - 11, 28, 1, if (frosty || state.snowCover > 0.1f) snow else bark.hi)
        buf.fillRect(138, g - 9, 28, 1, bark.dk)

        // Cut tree stump next to oak (cat perch / tea-mug spot, x=538..552, top g-9)
        buf.fillRect(538, g - 9, 14, 9, bark.dk)
        buf.fillRect(540, g - 9, 8, 8, bark.md)
        buf.fillRect(537, g - 1, 2, 1, bark.dk)
        buf.fillRect(552, g - 1, 2, 1, bark.dk)
        buf.fillRect(538, g - 9, 14, 2, if (frosty || state.snowCover > 0.1f) snow else bark.hi)
        buf.fillRect(540, g - 9, 10, 1, if (frosty || state.snowCover > 0.1f) snow else palette.colorAt(WeatherPalettes.TEXT))

        // Real glass A-frame greenhouse (x=178..288)
        drawGreenhouse(buf, 178, g, 110, 56, palette, warmLit, state.snowCover > 0.1f, frosty)

        // Birdbath (SurfaceKind.WATER for expanding rain ripples)
        val bx = 408
        buf.fillRect(bx - 3, g - 16, 6, 16, stMd)
        buf.fillRect(bx - 1, g - 16, 2, 16, stLt)
        buf.fillRect(bx - 16, g - 20, 32, 5, stMd)
        buf.fillRect(bx - 15, g - 20, 30, 3, stLt)
        buf.fillRect(bx - 14, g - 20, 28, 2, palette.colorAt(WeatherPalettes.WATER))
        buf.fillRect(bx - 10, g - 20, 8, 1, palette.colorAt(WeatherPalettes.WATER_HI))

        // Snow blanket on ground
        if (state.snowCover > 0.1f) {
            buf.fillRect(0, g - 1, w, 2, snow)
        }
        // Subtle warm greenhouse light spill onto lawn & path at dusk/night/overcast
        if (warmLit) {
            buf.blendRect(180, g, 108, 7, glowCore, if (state.isNight) 0.18f else 0.10f)
            buf.blendRect(192, g + 7, 84, 5, glowCore, if (state.isNight) 0.09f else 0.05f)
        }
    }

    private fun drawGreenhouse(
        buf: PixelBuffer,
        gx: Int,
        g: Int,
        gw: Int,
        gh: Int,
        palette: WeatherPalette,
        warmLit: Boolean,
        snowy: Boolean,
        frosty: Boolean
    ) {
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val stDk = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val stMd = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val stLt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val waterHi = palette.colorAt(WeatherPalettes.WATER_HI)
        val glowCore = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val glowHi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val brick = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val tDk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val tMd = palette.colorAt(WeatherPalettes.NATURE_MID)
        val tLt = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val snow = palette.colorAt(WeatherPalettes.SNOW)

        val wallH = 32
        val kneeH = 12
        val roofH = gh - wallH
        val eaveY = g - wallH
        val peakY = g - gh
        val midX = gx + gw / 2

        // Translucent glazing behind mullions (walls + pitched gable triangle)
        val glassTint = if (warmLit) glowCore else waterHi
        val glassAlpha = if (warmLit) 0.30f else 0.18f
        buf.blendRect(gx + 2, eaveY + 1, gw - 4, wallH - kneeH - 1, glassTint, glassAlpha)
        for (row in 0 until roofH) {
            val halfSpan = (((row + 1).toFloat() / roofH) * (gw / 2 - 2)).roundToInt().coerceAtLeast(1)
            buf.blendRect(midX - halfSpan, peakY + row, halfSpan * 2, 1, glassTint, glassAlpha * 0.85f)
        }

        // Interior silhouettes visible through the glass
        val benchY = g - kneeH - 4
        buf.fillRect(gx + 10, benchY, gw - 20, 2, stDk)
        buf.fillRect(gx + 12, benchY + 2, 2, 3, stDk)
        buf.fillRect(gx + gw - 14, benchY + 2, 2, 3, stDk)
        // Potted plants
        for (px in listOf(gx + 20, gx + 48, gx + 76)) {
            buf.fillRect(px, benchY - 5, 7, 5, brick)
            buf.fillCircle(px + 3, benchY - 8, 4, tDk)
            buf.fillCircle(px + 2, benchY - 9, 3, tMd)
            buf.setPixel(px + 2, benchY - 10, tLt)
        }
        // Hanging grow lamp under roof peak
        if (warmLit) {
            buf.fillRect(midX, peakY + 5, 1, 7, stDk)
            buf.fillRect(midX - 4, peakY + 12, 9, 3, stDk)
            buf.fillRect(midX - 3, peakY + 15, 7, 2, glowHi)
            buf.blendRect(midX - 18, peakY + 16, 37, 16, glowCore, 0.22f)
        }

        // Diagonal specular glass glint streaks
        buf.drawLine(gx + 14, eaveY + 4, gx + 8, eaveY + 18, if (warmLit) glowHi else snow)
        buf.drawLine(gx + 64, eaveY + 3, gx + 58, eaveY + 16, if (warmLit) glowHi else snow)
        buf.drawLine(midX - 12, peakY + 10, midX - 20, eaveY - 2, snow)

        // Low brick kneewall at base
        buf.fillRect(gx, g - kneeH, gw, kneeH, outline)
        buf.fillRect(gx + 1, g - kneeH + 1, gw - 2, kneeH - 1, stDk)
        for (by in (g - kneeH + 2) until g step 4) {
            val offset = if (((by - g) / 4) % 2 == 0) 0 else 4
            var bx = gx + 2 + offset
            while (bx < gx + gw - 3) {
                buf.fillRect(bx, by, 6, 3, stMd)
                bx += 8
            }
        }
        // Sill cap
        buf.fillRect(gx - 1, g - kneeH - 1, gw + 2, 2, stLt)

        // Outer timber frame & thin vertical glazing mullions
        buf.fillRect(gx, eaveY, 2, wallH, stDk)
        buf.fillRect(gx + gw - 2, eaveY, 2, wallH, stDk)
        for (mx in (gx + 18) until (gx + gw - 6) step 18) {
            buf.fillRect(mx, eaveY, 1, wallH - kneeH, stDk)
        }
        // Horizontal transom bar
        buf.fillRect(gx + 1, eaveY + 9, gw - 2, 1, stDk)
        // Pitched rafters & ridge beam
        buf.drawLine(gx - 3, eaveY + 1, midX, peakY, stDk)
        buf.drawLine(gx - 3, eaveY, midX, peakY - 1, stLt)
        buf.drawLine(gx + gw + 2, eaveY + 1, midX, peakY, stDk)
        buf.drawLine(gx + gw + 2, eaveY, midX, peakY - 1, stLt)
        buf.fillRect(gx - 2, eaveY, gw + 4, 2, stMd)
        // Roof vent cap
        buf.fillRect(midX - 5, peakY - 2, 10, 2, stLt)

        // Snow or frost on pitched rafters
        if (snowy || frosty) {
            buf.drawLine(gx - 3, eaveY - 1, midX, peakY - 2, snow)
            buf.drawLine(gx + gw + 2, eaveY - 1, midX, peakY - 2, snow)
        }
    }

    private data class BarkPalette(val dk: Int, val md: Int, val hi: Int)

    private fun barkColors(palette: WeatherPalette, isNight: Boolean): BarkPalette {
        if (palette.id != WeatherPalettes.WORKSHOP_DAY.id) {
            return BarkPalette(
                dk = palette.colorAt(WeatherPalettes.TERRAIN_DARK),
                md = palette.colorAt(WeatherPalettes.STRUCT_MID),
                hi = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
            )
        }
        return if (isNight) {
            BarkPalette(
                dk = 0xFF2B2018.toInt(),
                md = 0xFF3E2E23.toInt(),
                hi = 0xFF523D2F.toInt()
            )
        } else {
            BarkPalette(
                dk = 0xFF543F31.toInt(),
                md = 0xFF745A47.toInt(),
                hi = 0xFF93765F.toInt()
            )
        }
    }

    private fun drawLimb2px(
        buf: PixelBuffer,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        bark: BarkPalette,
        snow: Int,
        dustSnow: Boolean
    ) {
        buf.drawLine(x0, y0, x1, y1, bark.dk)
        buf.drawLine(x0, y0 - 1, x1, y1 - 1, bark.md)
        if (dustSnow && y1 <= y0) buf.drawLine(x0, y0 - 2, x1, y1 - 2, snow)
    }

    private fun drawPine(
        buf: PixelBuffer,
        cx: Int,
        groundY: Int,
        sway: Int,
        palette: WeatherPalette,
        snowy: Boolean,
        frosty: Boolean,
        isNight: Boolean
    ) {
        val dk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val md = palette.colorAt(WeatherPalettes.NATURE_MID)
        val lt = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val bark = barkColors(palette, isNight)
        val snow = palette.colorAt(WeatherPalettes.SNOW)

        buf.fillRect(cx - 3, groundY - 14, 6, 14, bark.dk)
        buf.fillRect(cx - 2, groundY - 14, 2, 13, bark.md)
        buf.setPixel(cx - 4, groundY - 1, bark.dk)
        buf.setPixel(cx + 3, groundY - 1, bark.dk)
        for (tier in 0..3) {
            val baseY = groundY - 11 - tier * 10
            val maxW = 34 - tier * 6
            val tx = cx + (sway * (tier + 1) / 4)
            for (r in 0 until 13) {
                val rw = (((13 - r) / 13f) * maxW).roundToInt().coerceAtLeast(2)
                val jagged = if (r % 3 == 0 && r < 10) 2 else 0
                val col = when {
                    r < 3 -> dk
                    r < 9 -> md
                    else -> lt
                }
                buf.fillRect(tx - rw / 2 - jagged, baseY - r, rw + jagged * 2, 1, col)
                if ((snowy || frosty) && r == 12) {
                    buf.fillRect(tx - rw / 2, baseY - r - 1, rw, 1, snow)
                }
            }
            if (snowy) {
                buf.fillRect(tx - maxW / 2 + 4, baseY - 2, maxW - 8, 2, snow)
            }
        }
    }

    private fun drawOak(
        buf: PixelBuffer,
        cx: Int,
        groundY: Int,
        sway: Int,
        palette: WeatherPalette,
        month: Int,
        tempC: Float,
        snowy: Boolean,
        frosty: Boolean,
        isNight: Boolean
    ) {
        val bark = barkColors(palette, isNight)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        val dustSnow = snowy || frosty

        // Clean gently flared trunk (warm chestnut mid-tone, light left edge, narrow right shadow)
        for (dy in 0..27) {
            val y = groundY - 1 - dy
            val halfW = when {
                dy == 0 -> 6
                dy == 1 -> 5
                dy in 2..3 -> 4
                dy in 4..17 -> 3
                else -> 2
            }
            val left = cx - halfW
            val width = halfW * 2
            buf.fillRect(left, y, width, 1, bark.md)
            buf.setPixel(left, y, bark.hi)
            if (halfW >= 3) buf.setPixel(left + width - 1, y, bark.dk)
            if (halfW >= 4) buf.setPixel(left + width - 2, y, bark.dk)
        }
        buf.setPixel(cx - 7, groundY - 1, bark.md)
        buf.setPixel(cx + 6, groundY - 1, bark.dk)

        val s1 = sway / 3
        val s2 = (sway * 2) / 3

        // Calendar-month seasonal canopy (cold March holds off leaf-out)
        val isBare = month == 12 || month == 1 || month == 2 || (month == 3 && tempC <= 4.0f)
        if (isBare) {
            // Three gentle upward Y-limbs forming a light, rounded winter dome
            drawLimb2px(buf, cx - 1, groundY - 26, cx - 11 + s1, groundY - 37, bark, snow, dustSnow)
            drawLimb2px(buf, cx - 11 + s1, groundY - 37, cx - 19 + s2, groundY - 46, bark, snow, dustSnow)

            drawLimb2px(buf, cx, groundY - 27, cx + 1 + s1, groundY - 41, bark, snow, dustSnow)
            drawLimb2px(buf, cx + 1 + s1, groundY - 41, cx - 4 + s2, groundY - 54, bark, snow, dustSnow)

            drawLimb2px(buf, cx + 1, groundY - 26, cx + 12 + s1, groundY - 36, bark, snow, dustSnow)
            drawLimb2px(buf, cx + 12 + s1, groundY - 36, cx + 20 + s2, groundY - 45, bark, snow, dustSnow)

            // Crisp 1px upward-forking secondary twigs inside a friendly rounded outline
            val twM = bark.md
            val twD = bark.dk
            buf.drawLine(cx - 11 + s1, groundY - 38, cx - 13 + s2, groundY - 48, twM)
            buf.drawLine(cx - 19 + s2, groundY - 47, cx - 22 + s2, groundY - 51, twD)
            buf.drawLine(cx - 19 + s2, groundY - 47, cx - 15 + s2, groundY - 52, twM)

            buf.drawLine(cx - 6 + s1, groundY - 33, cx - 7 + s2, groundY - 44, twM)
            buf.drawLine(cx + 1 + s1, groundY - 42, cx + 8 + s2, groundY - 53, twM)
            buf.drawLine(cx - 4 + s2, groundY - 55, cx - 9 + s2, groundY - 60, twD)
            buf.drawLine(cx - 4 + s2, groundY - 55, cx + 1 + s2, groundY - 61, twM)
            buf.drawLine(cx + 8 + s2, groundY - 53, cx + 12 + s2, groundY - 58, twD)

            buf.drawLine(cx + 12 + s1, groundY - 37, cx + 14 + s2, groundY - 47, twM)
            buf.drawLine(cx + 20 + s2, groundY - 46, cx + 22 + s2, groundY - 51, twD)
            buf.drawLine(cx + 20 + s2, groundY - 46, cx + 17 + s2, groundY - 52, twM)

            if (dustSnow) {
                buf.setPixel(cx - 15 + s2, groundY - 53, snow)
                buf.setPixel(cx - 9 + s2, groundY - 61, snow)
                buf.setPixel(cx + 1 + s2, groundY - 62, snow)
                buf.setPixel(cx + 12 + s2, groundY - 59, snow)
                buf.setPixel(cx + 17 + s2, groundY - 53, snow)
            }
            return
        }

        // Primary limb stubs tucked behind the leafy crown for natural structure
        drawLimb2px(buf, cx - 1, groundY - 26, cx - 10 + s1, groundY - 36, bark, snow, false)
        drawLimb2px(buf, cx, groundY - 27, cx + 1 + s1, groundY - 38, bark, snow, false)
        drawLimb2px(buf, cx + 1, groundY - 26, cx + 11 + s1, groundY - 35, bark, snow, false)

        val isAutumn = (month == 10 || month == 11) && palette.id == WeatherPalettes.WORKSHOP_DAY.id
        val dk = if (isAutumn) (if (isNight) 0xFF362D1D.toInt() else 0xFF56472B.toInt()) else palette.colorAt(WeatherPalettes.NATURE_DARK)
        val md = if (isAutumn) (if (isNight) 0xFF5C4624.toInt() else 0xFF8C6B38.toInt()) else palette.colorAt(WeatherPalettes.NATURE_MID)
        val lt = if (isAutumn) (if (isNight) 0xFF8F6530.toInt() else 0xFFC89448.toInt()) else palette.colorAt(WeatherPalettes.NATURE_LIGHT)

        buf.fillCircle(cx + sway, groundY - 46, 25, dk)
        buf.fillCircle(cx + sway - 10, groundY - 49, 17, md)
        buf.fillCircle(cx + sway + 10, groundY - 47, 15, md)
        buf.fillCircle(cx + sway - 4, groundY - 58, 13, md)
        buf.fillCircle(cx + sway - 8, groundY - 61, 8, lt)
        buf.fillCircle(cx + sway + 7, groundY - 55, 6, lt)
        if (snowy) buf.fillRect(cx + sway - 18, groundY - 68, 36, 3, snow)
    }

    override fun drawForeground(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val shelter = layout.shelterBounds ?: return
        val stMd = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val stLt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        buf.fillRect(shelter.left, shelter.top, shelter.width(), 3, stMd)
        buf.fillRect(shelter.left, shelter.top, shelter.width(), 1, stLt)
        buf.fillRect(shelter.right - 2, shelter.top + 3, 2, shelter.height() - 3, stMd)
        if (state.snowCover > 0.1f || state.tempC <= 1f) {
            buf.fillRect(shelter.left, shelter.top - 1, shelter.width(), 2, palette.colorAt(WeatherPalettes.SNOW))
        }
    }

    override fun groundYAt(x: Int, layout: DioramaLayout): Int = layout.groundY

    override fun rainHitAt(x: Int, layout: DioramaLayout): SurfaceHit {
        val g = layout.groundY
        if (x in 176..292) return SurfaceHit(g - 56, SurfaceKind.ROOF)
        if (x in 394..422) return SurfaceHit(g - 20, SurfaceKind.WATER)
        val shelter = layout.shelterBounds
        if (shelter != null && x in shelter.left until shelter.right) {
            return SurfaceHit(shelter.top, SurfaceKind.ROOF)
        }
        return SurfaceHit(g, SurfaceKind.SOLID)
    }
}
