package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * First-party rooftop workshop diorama: 2-depth city skyline with water tower & blinking beacon,
 * weathered concrete parapet, corrugated-roof workshop shed with stovepipe smoke bent by wind,
 * glowing multipane window + light spill, HVAC unit, frost riming & snow caps.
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
            clockHudRect = Rect(width - 210, 12, width - 14, 96),
            actorStyle = ActorStyle.WORKER,
            petRoamMinX = 104,
            petRoamMaxX = 548,
            birdPerches = listOf(
                Point(186, groundY - 56),
                Point(74, groundY - 20),
                Point(540, groundY - 12)
            )
        )
    }

    override fun drawHorizon(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val far = palette.colorAt(WeatherPalettes.HORIZON_FAR)
        val mid = PixelBuffer.blendColor(far, palette.colorAt(WeatherPalettes.STRUCT_DARK), 0.45f)
        val win = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val lit = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val g = layout.groundY
        val duskOrNight = state.isNight || state.sunFrac < 0.10f || state.sunFrac > 0.90f

        // Far background tower silhouettes
        var bx = 12
        var bi = 0
        while (bx < layout.width) {
            val bw = 34 + (bi * 19) % 26
            val bh = 36 + (bi * 29) % 58
            buf.fillRect(bx, g - bh, bw - 3, bh, far)
            if (bi == 2) {
                // Radio mast + blinking aviation beacon
                val mx = bx + bw / 2
                buf.fillRect(mx, g - bh - 24, 1, 24, far)
                if ((state.animTimeSec * 1.1f).toInt() % 2 == 0) {
                    buf.fillRect(mx - 1, g - bh - 25, 3, 3, palette.colorAt(WeatherPalettes.ALERT))
                }
            }
            bx += bw + 14
            bi++
        }

        // Closer mid skyline with water tower & warm window grids
        var x = 0
        var idx = 0
        while (x < layout.width) {
            val bw = 28 + (idx * 17) % 24
            val bh = 22 + (idx * 23) % 44
            buf.fillRect(x, g - bh, bw - 2, bh, mid)
            if (idx == 9) {
                // Classic rooftop water tower silhouette
                val wx = x + 6
                val wy = g - bh - 16
                buf.fillRect(wx + 2, wy + 10, 2, 6, mid)
                buf.fillRect(wx + 12, wy + 10, 2, 6, mid)
                buf.fillRect(wx, wy + 2, 16, 8, mid)
                buf.fillRect(wx + 3, wy - 2, 10, 4, mid)
            }
            if (duskOrNight && idx % 2 == 0) {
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
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        val glowEdge = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val glowCore = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val glowHi = palette.colorAt(WeatherPalettes.GLOW_HI)
        val warmLit = state.isNight || state.sunFrac < 0.10f || state.sunFrac > 0.90f || state.precipKind == PrecipKind.STORM
        val frosty = state.tempC <= 1.0f && state.snowCover <= 0.1f

        // Rooftop concrete parapet & expansion joints
        buf.fillRect(0, g, w, layout.height - g, floor)
        buf.fillRect(0, g, w, 3, if (frosty) snow else stLt)
        buf.fillRect(0, g + 3, w, 4, floorLt)
        var jx = 0
        while (jx < w) {
            buf.fillRect(jx, g + 3, 2, layout.height - g, outline)
            if (jx + 14 < w) buf.setPixel(jx + 14, g + 9, stMd)
            jx += 40
        }

        // Low guardrail along back edge
        buf.fillRect(0, g - 12, w, 2, stMd)
        var rx = 16
        while (rx < w) {
            buf.fillRect(rx, g - 12, 2, 12, stDk)
            rx += 32
        }

        // Left-side rooftop HVAC vent box
        buf.fillRect(58, g - 20, 32, 20, outline)
        buf.fillRect(60, g - 18, 28, 18, stDk)
        buf.fillRect(58, g - 20, 32, 2, if (frosty) snow else stLt)
        for (ly in (g - 14) until (g - 4) step 3) {
            buf.fillRect(64, ly, 20, 1, stMd)
        }
        buf.blendRect(56, g, 36, 3, outline, 0.28f)

        // Workshop rooftop shed (x=178..290)
        val sx = 178
        val sw = 112
        val sh = 56
        val sy = g - sh
        buf.blendRect(sx - 2, g, sw + 14, 4, outline, 0.30f)

        // Stovepipe chimney + wind-bent smoke puffs when chilly
        val chX = sx + 88
        buf.fillRect(chX, sy - 16, 6, 16, stDk)
        buf.fillRect(chX - 2, sy - 18, 10, 3, stLt)
        if (state.tempC < 12f) {
            val smokeCol = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
            for (p in 0..4) {
                val ph = (state.animTimeSec * 0.55f + p * 0.20f) % 1f
                val px_ = chX + 3 + (ph * state.windX * 0.55f + sin(state.animTimeSec * 2f + p) * 2f).roundToInt()
                val py_ = sy - 20 - (ph * 26f).roundToInt()
                val sz = 3 + (ph * 4f).roundToInt()
                buf.blendRect(px_ - sz / 2, py_ - sz / 2, sz, sz, smokeCol, (1f - ph) * 0.36f)
            }
        }

        buf.fillRect(sx, sy + 6, sw, sh - 6, outline)
        buf.fillRect(sx + 2, sy + 8, sw - 4, sh - 8, stDk)
        // Subtle vertical siding planks
        for (px in (sx + 10) until (sx + sw - 4) step 10) {
            buf.fillRect(px, sy + 8, 1, sh - 8, outline)
        }
        buf.fillRect(sx + 2, sy + 8, sw - 4, 4, stMd)

        // Corrugated sloped steel roof
        buf.fillRect(sx - 6, sy + 4, sw + 12, 6, stMd)
        buf.fillRect(sx, sy, sw, 4, stLt)
        for (rx2 in (sx + 6) until (sx + sw - 4) step 12) {
            buf.fillRect(rx2, sy, 2, 10, stDk)
        }

        // Warm illuminated multipane window + interior silhouette
        buf.fillRect(sx + 14, sy + 18, 30, 20, outline)
        if (warmLit) {
            buf.fillRect(sx + 16, sy + 20, 26, 16, glowEdge)
            buf.fillRect(sx + 18, sy + 22, 22, 12, glowCore)
            buf.fillRect(sx + 19, sy + 23, 5, 2, glowHi)
        } else {
            buf.fillRect(sx + 16, sy + 20, 26, 16, palette.colorAt(WeatherPalettes.SKY_2))
            buf.drawLine(sx + 18, sy + 22, sx + 24, sy + 32, palette.colorAt(WeatherPalettes.WATER_HI))
        }
        buf.fillRect(sx + 28, sy + 20, 2, 16, stDk)
        buf.fillRect(sx + 16, sy + 27, 26, 2, stDk)

        // Timber door
        buf.fillRect(sx + 68, sy + 16, 24, sh - 16, outline)
        buf.fillRect(sx + 70, sy + 18, 20, sh - 18, palette.colorAt(WeatherPalettes.NATURE_MID))
        buf.fillRect(sx + 74, sy + 36, 3, 3, glowHi)

        // Warm window light spill on concrete parapet at dusk/night/overcast
        if (warmLit) {
            buf.blendRect(sx + 12, g, 34, 6, glowCore, if (state.isNight) 0.18f else 0.10f)
        }

        // Snow accumulation caps when snowing
        if (state.snowCover > 0.1f) {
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
        val shelter = layout.shelterBounds ?: return
        val stMd = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val stLt = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        buf.fillRect(shelter.left, shelter.top, shelter.width(), 5, outline)
        buf.fillRect(shelter.left, shelter.top, shelter.width(), 3, stMd)
        buf.fillRect(shelter.left, shelter.top, shelter.width(), 1, stLt)
        buf.fillRect(shelter.right - 2, shelter.top + 3, 2, shelter.height() - 3, stMd)
        if (state.snowCover > 0.1f || state.tempC <= 1f) {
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
