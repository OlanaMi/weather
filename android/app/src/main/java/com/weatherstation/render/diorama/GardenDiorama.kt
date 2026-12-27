package com.weatherstation.render.diorama

import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Second first-party diorama proving pluggability: rolling hills, wooden greenhouse
 * with porch overhang (shelterBounds), wind-swaying oak/pine trees, stone path, and birdbath water ripples.
 */
class GardenDiorama : DioramaScene {
    override val id: String = "garden"
    override val displayName: String = "Garden"

    override fun createLayout(width: Int, height: Int): DioramaLayout {
        val groundY = height - 24
        val ghRight = 286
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
            clockHudRect = Rect(width - 210, 12, width - 14, 96)
        )
    }

    override fun drawHorizon(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val far = palette.colorAt(WeatherPalettes.HORIZON_FAR)
        val nDk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val g = layout.groundY
        for (x in 0 until layout.width) {
            val hill1 = 22 + (sin(x * 0.011) * 14.0 + sin(x * 0.023 + 1.2) * 8.0).roundToInt()
            buf.fillRect(x, g - hill1, 1, hill1, far)
            val hedge = 11 + (sin(x * 0.045) * 3.0).roundToInt()
            buf.fillRect(x, g - hedge, 1, hedge, nDk)
        }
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
        val stLt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val stMd = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val glowCore = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val glowEdge = palette.colorAt(WeatherPalettes.GLOW_EDGE)

        // Lawn & earth ground
        buf.fillRect(0, g, w, layout.height - g, soil)
        buf.fillRect(0, g, w, 4, tMd)
        buf.fillRect(0, g, w, 2, tLt)

        // Stepping stones
        var sx = 290
        while (sx < 440) {
            buf.fillRect(sx, g + 2, 16, 4, path)
            sx += 26
        }

        // Low picket fence
        var fx = 8
        while (fx < w) {
            if (fx !in 180..318) {
                buf.fillRect(fx, g - 14, 4, 14, stMd)
                buf.fillRect(fx + 1, g - 16, 2, 2, stLt)
            }
            fx += 14
        }
        buf.fillRect(8, g - 10, 172, 2, stMd)
        buf.fillRect(320, g - 10, w - 328, 2, stMd)

        // Wind-swaying pine/oak trees
        val sway = ((state.windX * 0.08f) * sin(state.animTimeSec * 1.9f)).roundToInt().coerceIn(-4, 4)
        drawPine(buf, 58, g, sway, palette, state.snowCover > 0.1f)
        drawPine(buf, 118, g, sway, palette, state.snowCover > 0.1f)
        drawOak(buf, 570, g, sway, palette, state.snowCover > 0.1f)

        // Wooden greenhouse with warm lantern interior (x=186..286)
        val gx = 186
        val gw = 100
        val gh = 54
        val gy = g - gh
        buf.fillRect(gx, gy + 12, gw, gh - 12, outline)
        buf.fillRect(gx + 2, gy + 14, gw - 4, gh - 14, palette.colorAt(WeatherPalettes.STRUCT_DARK))
        // Glowing glass panes
        for (pane in 0..3) {
            val px = gx + 6 + pane * 22
            buf.fillRect(px, gy + 18, 18, 24, glowEdge)
            buf.fillRect(px + 2, gy + 20, 14, 20, glowCore)
        }
        // Gabled roof
        buf.fillRect(gx - 4, gy + 10, gw + 8, 4, stMd)
        buf.fillRect(gx + 10, gy + 4, gw - 20, 6, stMd)
        buf.fillRect(gx + 24, gy, gw - 48, 4, stLt)

        // Birdbath (SurfaceKind.WATER for rain ripples!)
        val bx = 408
        buf.fillRect(bx - 3, g - 16, 6, 16, stMd)
        buf.fillRect(bx - 16, g - 20, 32, 5, stLt)
        buf.fillRect(bx - 14, g - 20, 28, 2, palette.colorAt(WeatherPalettes.WATER))

        if (state.snowCover > 0.1f) {
            val snow = palette.colorAt(WeatherPalettes.SNOW)
            buf.fillRect(gx - 4, gy + 8, gw + 8, 2, snow)
            buf.fillRect(gx + 10, gy + 2, gw - 20, 2, snow)
            buf.fillRect(gx + 24, gy - 2, gw - 48, 2, snow)
            buf.fillRect(0, g - 1, w, 2, snow)
        }
        // Unused guard
        buf.setPixel(bx, g - 20, palette.colorAt(WeatherPalettes.WATER_HI))
        if (tDk == 0) return
    }

    private fun drawPine(
        buf: PixelBuffer,
        cx: Int,
        groundY: Int,
        sway: Int,
        palette: WeatherPalette,
        snowy: Boolean
    ) {
        val dk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val md = palette.colorAt(WeatherPalettes.NATURE_MID)
        val lt = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val trunk = palette.colorAt(WeatherPalettes.TERRAIN_DARK)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        buf.fillRect(cx - 3, groundY - 14, 6, 14, trunk)
        for (tier in 0..2) {
            val ty = groundY - 14 - tier * 12
            val tw = 34 - tier * 8
            val tx = cx + (sway * (tier + 1) / 3)
            buf.fillRect(tx - tw / 2, ty - 10, tw, 12, dk)
            buf.fillRect(tx - tw / 2 + 4, ty - 12, tw - 8, 10, md)
            buf.fillRect(tx - tw / 2 + 8, ty - 12, tw - 16, 2, lt)
            if (snowy) buf.fillRect(tx - tw / 2 + 4, ty - 13, tw - 8, 2, snow)
        }
    }

    private fun drawOak(
        buf: PixelBuffer,
        cx: Int,
        groundY: Int,
        sway: Int,
        palette: WeatherPalette,
        snowy: Boolean
    ) {
        val dk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val md = palette.colorAt(WeatherPalettes.NATURE_MID)
        val lt = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val trunk = palette.colorAt(WeatherPalettes.TERRAIN_DARK)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        buf.fillRect(cx - 5, groundY - 30, 10, 30, trunk)
        buf.fillCircle(cx + sway, groundY - 46, 26, dk)
        buf.fillCircle(cx + sway - 6, groundY - 52, 20, md)
        buf.fillCircle(cx + sway + 8, groundY - 48, 16, md)
        buf.fillCircle(cx + sway - 8, groundY - 60, 10, lt)
        if (snowy) buf.fillRect(cx + sway - 20, groundY - 68, 40, 4, snow)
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
        if (state.snowCover > 0.1f) {
            buf.fillRect(shelter.left, shelter.top - 2, shelter.width(), 2, palette.colorAt(WeatherPalettes.SNOW))
        }
    }

    override fun groundYAt(x: Int, layout: DioramaLayout): Int = layout.groundY

    override fun rainHitAt(x: Int, layout: DioramaLayout): SurfaceHit {
        val g = layout.groundY
        if (x in 182..290) return SurfaceHit(g - 54, SurfaceKind.ROOF)
        if (x in 394..422) return SurfaceHit(g - 20, SurfaceKind.WATER)
        val shelter = layout.shelterBounds
        if (shelter != null && x in shelter.left until shelter.right) {
            return SurfaceHit(shelter.top, SurfaceKind.ROOF)
        }
        return SurfaceHit(g, SurfaceKind.SOLID)
    }
}
