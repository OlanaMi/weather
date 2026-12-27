package com.weatherstation.render.diorama

import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes

/**
 * First-party rooftop workshop diorama: distant skyline, concrete parapet,
 * warm-lit workshop shed with protective roof overhang (shelterBounds), and snow caps.
 */
class RooftopDiorama : DioramaScene {
    override val id: String = "rooftop"
    override val displayName: String = "Rooftop"

    override fun createLayout(width: Int, height: Int): DioramaLayout {
        val groundY = height - 26
        val shedLeft = 178
        val shedW = 112
        val shedRight = shedLeft + shedW
        return DioramaLayout(
            width = width,
            height = height,
            groundY = groundY,
            mastAnchor = Point(436, groundY),
            rainGaugeAnchor = Point(478, groundY),
            actorAnchor = Point(362, groundY),
            petAnchor = Point(308, groundY),
            petShelterAnchor = Point(shedRight + 10, groundY),
            shelterBounds = Rect(shedRight - 2, groundY - 46, shedRight + 28, groundY),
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
        val win = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val lit = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val g = layout.groundY
        var x = 0
        var idx = 0
        while (x < layout.width) {
            val bw = 26 + (idx * 17) % 28
            val bh = 24 + (idx * 23) % 52
            buf.fillRect(x, g - bh, bw - 2, bh, far)
            // Subtle distant office lights at night
            if (state.isNight && idx % 2 == 0) {
                var wy = g - bh + 6
                while (wy < g - 8) {
                    var wx = x + 4
                    while (wx < x + bw - 8) {
                        if ((wx + wy + idx) % 5 == 0) buf.fillRect(wx, wy, 2, 2, lit)
                        else if ((wx + wy) % 3 == 0) buf.fillRect(wx, wy, 2, 2, win)
                        wx += 6
                    }
                    wy += 8
                }
            }
            x += bw
            idx++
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
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val floor = palette.colorAt(WeatherPalettes.TERRAIN_DARK)
        val floorLt = palette.colorAt(WeatherPalettes.TERRAIN_LIGHT)
        val stDk = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val stMd = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val stLt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val glowEdge = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val glowCore = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val glowHi = palette.colorAt(WeatherPalettes.GLOW_HI)

        // Rooftop concrete parapet & expansion joints
        buf.fillRect(0, g, w, layout.height - g, floor)
        buf.fillRect(0, g, w, 3, stLt)
        buf.fillRect(0, g + 3, w, 4, floorLt)
        var jx = 0
        while (jx < w) {
            buf.fillRect(jx, g + 3, 2, layout.height - g, outline)
            jx += 40
        }

        // Low guardrail along back edge
        buf.fillRect(0, g - 12, w, 2, stMd)
        var rx = 16
        while (rx < w) {
            buf.fillRect(rx, g - 12, 2, 12, stDk)
            rx += 32
        }

        // Workshop rooftop shed (x=178..290)
        val sx = 178
        val sw = 112
        val sh = 56
        val sy = g - sh
        buf.fillRect(sx, sy + 6, sw, sh - 6, outline)
        buf.fillRect(sx + 2, sy + 8, sw - 4, sh - 8, stDk)
        buf.fillRect(sx + 2, sy + 8, sw - 4, 4, stMd)

        // Sloped steel roof
        buf.fillRect(sx - 6, sy + 4, sw + 12, 6, stMd)
        buf.fillRect(sx, sy, sw, 4, stLt)

        // Warm illuminated window
        buf.fillRect(sx + 14, sy + 18, 30, 20, outline)
        buf.fillRect(sx + 16, sy + 20, 26, 16, glowEdge)
        buf.fillRect(sx + 18, sy + 22, 22, 12, glowCore)
        buf.fillRect(sx + 28, sy + 20, 2, 16, stDk)
        buf.fillRect(sx + 16, sy + 27, 26, 2, stDk)
        buf.fillRect(sx + 19, sy + 23, 5, 2, glowHi)

        // Timber door
        buf.fillRect(sx + 68, sy + 16, 24, sh - 16, outline)
        buf.fillRect(sx + 70, sy + 18, 20, sh - 18, palette.colorAt(WeatherPalettes.NATURE_MID))
        buf.fillRect(sx + 74, sy + 36, 3, 3, glowHi)

        // Snow accumulation caps when snowing
        if (state.snowCover > 0.1f) {
            val snow = palette.colorAt(WeatherPalettes.SNOW)
            buf.fillRect(sx - 6, sy + 1, sw + 12, 3, snow)
            buf.fillRect(sx, sy - 3, sw, 3, snow)
            buf.fillRect(0, g - 2, sx, 2, snow)
            buf.fillRect(sx + sw + 28, g - 2, w - (sx + sw + 28), 2, snow)
        }
    }

    override fun drawForeground(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        // Side awning overhang protecting shelterBounds (drawn AFTER ActorRenderer so rain stays outside).
        val shelter = layout.shelterBounds ?: return
        val stMd = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val stLt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        buf.fillRect(shelter.left, shelter.top, shelter.width(), 5, outline)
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
        val shedTop = g - 56
        if (x in 172..296) return SurfaceHit(shedTop, SurfaceKind.ROOF)
        val shelter = layout.shelterBounds
        if (shelter != null && x in shelter.left until shelter.right) {
            return SurfaceHit(shelter.top, SurfaceKind.ROOF)
        }
        return SurfaceHit(g, SurfaceKind.SOLID)
    }
}
