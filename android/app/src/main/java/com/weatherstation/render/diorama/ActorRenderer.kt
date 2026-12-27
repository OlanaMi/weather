package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes

/**
 * Shared weather-watcher character and sheltered tabby cat.
 * Reacts to precipKind and isNight using strictly palette-indexed slots.
 */
object ActorRenderer {

    fun draw(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        layout.actorAnchor?.let { drawWatcher(buf, palette, it, state) }
        val petPos = if (state.precipKind != PrecipKind.NONE && layout.petShelterAnchor != null) {
            layout.petShelterAnchor
        } else {
            layout.petAnchor
        }
        petPos?.let { drawCat(buf, palette, it, state) }
    }

    private fun drawWatcher(
        buf: PixelBuffer,
        palette: WeatherPalette,
        anchor: Point,
        state: SceneState
    ) {
        val x = anchor.x
        val bob = if ((state.animTimeSec * 1.6f).toInt() % 2 == 0) 0 else -1
        val y = anchor.y - 32 + bob

        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val boots = palette.colorAt(WeatherPalettes.TERRAIN_DARK)
        val pants = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val vest = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val stripe = palette.colorAt(WeatherPalettes.GLOW_HI)
        val helmet = palette.colorAt(WeatherPalettes.SUN)
        val skin = palette.colorAt(WeatherPalettes.TEXT)
        val umbrella = palette.colorAt(WeatherPalettes.WATER)
        val umbrellaHi = palette.colorAt(WeatherPalettes.WATER_HI)
        val pole = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)

        // Boots & legs
        buf.fillRect(x - 5, anchor.y - 5, 4, 5, boots)
        buf.fillRect(x + 1, anchor.y - 5, 4, 5, boots)
        buf.fillRect(x - 5, y + 19, 10, 9, pants)

        // High-vis weather jacket
        buf.fillRect(x - 7, y + 9, 14, 11, outline)
        buf.fillRect(x - 6, y + 10, 12, 9, vest)
        buf.fillRect(x - 6, y + 14, 12, 2, stripe)

        // Head & helmet
        buf.fillRect(x - 5, y + 2, 10, 7, outline)
        buf.fillRect(x - 4, y + 3, 8, 5, skin)
        buf.setPixel(x + 2, y + 5, outline)
        buf.fillRect(x - 6, y, 12, 3, helmet)
        buf.fillRect(x - 4, y - 2, 8, 2, helmet)
        buf.fillRect(x - 2, y - 1, 3, 1, stripe)

        // Reaction prop: umbrella in rain/storm, warm lantern at night
        if (state.precipKind == PrecipKind.RAIN || state.precipKind == PrecipKind.STORM || state.precipKind == PrecipKind.DRIZZLE) {
            buf.fillRect(x + 7, y - 7, 2, 21, pole)
            buf.fillRect(x - 5, y - 10, 26, 4, outline)
            buf.fillRect(x - 4, y - 9, 24, 2, umbrella)
            buf.fillRect(x - 1, y - 13, 18, 4, umbrella)
            buf.fillRect(x + 2, y - 12, 12, 2, umbrellaHi)
        } else if (state.isNight) {
            buf.fillRect(x + 8, y + 11, 6, 8, outline)
            buf.fillRect(x + 9, y + 12, 4, 6, palette.colorAt(WeatherPalettes.GLOW_CORE))
            buf.fillRect(x + 10, y + 13, 2, 3, stripe)
        }
    }

    private fun drawCat(
        buf: PixelBuffer,
        palette: WeatherPalette,
        anchor: Point,
        state: SceneState
    ) {
        val x = anchor.x
        val y = anchor.y
        val fur = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val tailWag = if ((state.animTimeSec * 1.3f).toInt() % 2 == 0) 0 else -2

        // Body
        buf.fillRect(x - 6, y - 8, 12, 8, outline)
        buf.fillRect(x - 5, y - 7, 10, 6, fur)
        buf.fillRect(x - 3, y - 7, 2, 3, outline)
        buf.fillRect(x + 1, y - 7, 2, 3, outline)
        // Head + ears
        buf.fillRect(x + 3, y - 12, 7, 6, outline)
        buf.fillRect(x + 4, y - 11, 5, 4, hi)
        buf.fillRect(x + 4, y - 14, 2, 2, fur)
        buf.fillRect(x + 7, y - 14, 2, 2, fur)
        buf.setPixel(x + 7, y - 10, outline)
        // Tail
        buf.fillRect(x - 9, y - 5 + tailWag, 3, 2, fur)
        buf.fillRect(x - 10, y - 8 + tailWag, 2, 4, fur)
    }
}
