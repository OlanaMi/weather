package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared weather-watcher character (scene-matched WORKER / GARDENER attire) and tabby cat.
 * Driven by pure deterministic phase loops over animTimeSec so rendering remains stateless.
 */
object ActorRenderer {

    fun draw(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        layout.actorAnchor?.let { anchor ->
            drawWatcher(buf, palette, layout, anchor, state)
        }
        drawCat(buf, palette, layout, state)
    }

    private fun drawWatcher(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        home: Point,
        state: SceneState
    ) {
        val raining = state.precipKind == PrecipKind.RAIN ||
            state.precipKind == PrecipKind.STORM ||
            state.precipKind == PrecipKind.DRIZZLE

        // Deterministic ~28s patrol between home anchor and weather mast (or shelter in heavy storm)
        val inspectTargetX = (layout.mastAnchor.x - 22).coerceIn(home.x, layout.mastAnchor.x - 12)
        val shelterTargetX = layout.shelterBounds?.let { it.left + 14 } ?: home.x
        val (wx, walking, facingRight) = if (state.precipKind == PrecipKind.STORM && layout.shelterBounds != null) {
            Triple(shelterTargetX, false, true)
        } else {
            val cyc = state.animTimeSec % 28f
            when {
                cyc < 10f -> Triple(home.x, false, true)
                cyc < 14f -> {
                    val t = (cyc - 10f) / 4f
                    Triple((home.x + (inspectTargetX - home.x) * t).roundToInt(), true, true)
                }
                cyc < 20f -> Triple(inspectTargetX, false, true)
                cyc < 24f -> {
                    val t = (cyc - 20f) / 4f
                    Triple((inspectTargetX + (home.x - inspectTargetX) * t).roundToInt(), true, false)
                }
                else -> Triple(home.x, false, false)
            }
        }

        val yBase = home.y
        val isGardener = layout.actorStyle == ActorStyle.GARDENER
        val hasOtherIdleAnim = raining ||
            state.isNight ||
            state.tempC <= 8.0f ||
            (isGardener && kotlin.math.abs(state.windX) >= 3f)
        val stepPhase = if (walking) (state.animTimeSec * 7f).toInt() % 2 else 0
        val bob = if (!walking && !hasOtherIdleAnim && (state.animTimeSec * 0.5f).toInt() % 4 == 0) -1 else 0
        val y = yBase - 32 + bob

        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val boots = palette.colorAt(WeatherPalettes.TERRAIN_DARK)
        val pants = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val skin = palette.colorAt(WeatherPalettes.TEXT)
        val stripe = palette.colorAt(WeatherPalettes.GLOW_HI)
        val pole = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)

        val coat = if (isGardener) palette.colorAt(WeatherPalettes.NATURE_MID) else palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val coatHi = if (isGardener) palette.colorAt(WeatherPalettes.NATURE_LIGHT) else stripe
        val hat = if (isGardener) palette.colorAt(WeatherPalettes.ALERT) else palette.colorAt(WeatherPalettes.SUN)

        // Subtle ground shadow
        buf.blendRect(wx - 7, yBase, 14, 3, outline, 0.30f)

        // Boots & animated stride legs
        val stride = if (walking) (if (stepPhase == 0) 2 else -2) else 0
        buf.fillRect(wx - 5 + stride, yBase - 5, 4, 5, boots)
        buf.fillRect(wx + 1 - stride, yBase - 5, 4, 5, boots)
        buf.fillRect(wx - 5, y + 19, 10, 9, pants)

        // Coat / jacket
        buf.fillRect(wx - 7, y + 9, 14, 11, outline)
        buf.fillRect(wx - 6, y + 10, 12, 9, coat)
        if (isGardener) {
            // Cozy buttoned coat front + fluttering wind-driven scarf
            buf.fillRect(wx - 1, y + 10, 2, 9, coatHi)
            val scarfDir = if (state.windX >= 0f) 1 else -1
            val scarfCol = palette.colorAt(WeatherPalettes.GLOW_CORE)
            buf.fillRect(wx - 5, y + 8, 10, 2, scarfCol)
            val wave = if ((state.animTimeSec * 4f).toInt() % 2 == 0) 0 else 1
            if (scarfDir > 0) {
                buf.fillRect(wx + 4, y + 9 + wave, 4, 2, scarfCol)
            } else {
                buf.fillRect(wx - 8, y + 9 + wave, 4, 2, scarfCol)
            }
        } else {
            buf.fillRect(wx - 6, y + 14, 12, 2, stripe)
        }

        // Head & beanie / hard hat
        buf.fillRect(wx - 5, y + 2, 10, 7, outline)
        buf.fillRect(wx - 4, y + 3, 8, 5, skin)
        buf.setPixel(if (facingRight) wx + 2 else wx - 3, y + 5, outline)
        if (isGardener) {
            buf.fillRect(wx - 5, y - 1, 10, 4, hat)
            buf.fillRect(wx - 4, y - 3, 8, 2, hat)
            buf.fillRect(wx - 1, y - 5, 2, 2, palette.colorAt(WeatherPalettes.SNOW))
        } else {
            buf.fillRect(wx - 6, y, 12, 3, hat)
            buf.fillRect(wx - 4, y - 2, 8, 2, hat)
            buf.fillRect(wx - 2, y - 1, 3, 1, stripe)
        }

        // Cold breath puffs when freezing/near-freezing
        if (state.tempC <= 2.0f) {
            val bCycle = state.animTimeSec % 4.0f
            if (bCycle < 1.3f) {
                val frac = bCycle / 1.3f
                val bDir = if (facingRight) 1 else -1
                val bx = wx + bDir * (5 + (frac * 5f).roundToInt())
                val by = y + 5 - (frac * 4f).roundToInt()
                buf.blendRect(bx, by, 3, 2, palette.colorAt(WeatherPalettes.SNOW), (1f - frac) * 0.55f)
            }
        }

        // Weather-reactive handheld props
        if (raining) {
            val tilt = (state.windX * 0.04f).roundToInt().coerceIn(-3, 3)
            val ux = wx + tilt
            buf.drawLine(wx + 6, y + 14, ux + 7, y - 7, pole)
            buf.fillRect(ux - 5, y - 10, 26, 4, outline)
            buf.fillRect(ux - 4, y - 9, 24, 2, palette.colorAt(WeatherPalettes.WATER))
            buf.fillRect(ux - 1, y - 13, 18, 4, palette.colorAt(WeatherPalettes.WATER))
            buf.fillRect(ux + 2, y - 12, 12, 2, palette.colorAt(WeatherPalettes.WATER_HI))
        } else if (state.isNight) {
            val lx = if (facingRight) wx + 8 else wx - 14
            buf.fillRect(lx, y + 11, 6, 8, outline)
            buf.fillRect(lx + 1, y + 12, 4, 6, palette.colorAt(WeatherPalettes.GLOW_CORE))
            buf.fillRect(lx + 2, y + 13, 2, 3, stripe)
            buf.blendRect(lx - 10, y + 4, 26, 26, palette.colorAt(WeatherPalettes.GLOW_CORE), 0.14f)
            buf.blendRect(lx - 6, yBase - 1, 18, 5, palette.colorAt(WeatherPalettes.GLOW_CORE), 0.16f)
        } else if (state.tempC <= 8.0f) {
            // Steaming warm mug on chilly dry days
            val mx = if (facingRight) wx + 7 else wx - 11
            buf.fillRect(mx, y + 12, 4, 4, palette.colorAt(WeatherPalettes.SNOW))
            val steamY = y + 10 - ((state.animTimeSec * 2f).toInt() % 3)
            buf.setPixel(mx + 1, steamY, palette.colorAt(WeatherPalettes.TEXT_DIM))
            buf.setPixel(mx + 2, steamY - 2, palette.colorAt(WeatherPalettes.SNOW))
        }
    }

    private data class CatPose(val x: Int, val walking: Boolean, val facingRight: Boolean, val sleeping: Boolean)

    private fun drawCat(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val home = layout.petAnchor ?: return
        val raining = state.precipKind != PrecipKind.NONE && state.precipKind != PrecipKind.SNOW
        val target = if (raining && layout.petShelterAnchor != null) layout.petShelterAnchor else home

        // Gentle deterministic stroll when dry, or curled sleeping nap
        val cyc = state.animTimeSec % 22f
        val pose = if (raining || layout.petShelterAnchor == null) {
            CatPose(target.x, walking = false, facingRight = true, sleeping = state.windKmh < 20f && cyc > 8f)
        } else {
            when {
                cyc < 9f -> CatPose(target.x, walking = false, facingRight = true, sleeping = true)
                cyc < 12f -> CatPose(target.x + ((cyc - 9f) / 3f * 16f).roundToInt(), walking = true, facingRight = true, sleeping = false)
                cyc < 18f -> CatPose(target.x + 16, walking = false, facingRight = true, sleeping = false)
                else -> CatPose(target.x + 16 - ((cyc - 18f) / 4f * 16f).roundToInt(), walking = true, facingRight = false, sleeping = false)
            }
        }
        val cx = pose.x
        val y = target.y
        val fur = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val hi = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)

        buf.blendRect(cx - 7, y, 14, 2, outline, 0.28f)

        if (pose.sleeping) {
            val breath = if ((state.animTimeSec * 0.4f).toInt() % 5 == 0) 1 else 0
            buf.fillRect(cx - 6, y - 6 - breath, 12, 6 + breath, outline)
            buf.fillRect(cx - 5, y - 5 - breath, 10, 4 + breath, fur)
            buf.fillRect(cx - 2, y - 5 - breath, 2, 2, outline)
            buf.fillRect(cx + 2, y - 6 - breath, 3, 2, hi)
            return
        }

        val tailWag = (sin(state.animTimeSec * 2.4f) * 2f).roundToInt()
        val headLift = if (state.precipKind == PrecipKind.SNOW) -1 else 0

        // Body
        buf.fillRect(cx - 6, y - 8, 12, 8, outline)
        buf.fillRect(cx - 5, y - 7, 10, 6, fur)
        buf.fillRect(cx - 3, y - 7, 2, 3, outline)
        buf.fillRect(cx + 1, y - 7, 2, 3, outline)

        // Subtle alternating paws while walking
        if (pose.walking) {
            val step = if ((state.animTimeSec * 8f).toInt() % 2 == 0) 0 else 1
            buf.fillRect(cx - 5 + step, y - 1, 2, 1, outline)
            buf.fillRect(cx + 3 - step, y - 1, 2, 1, outline)
        }

        // Mirrored head, ears, eye & tail matching movement direction
        if (pose.facingRight) {
            buf.fillRect(cx + 3, y - 12 + headLift, 7, 6, outline)
            buf.fillRect(cx + 4, y - 11 + headLift, 5, 4, hi)
            buf.fillRect(cx + 4, y - 14 + headLift, 2, 2, fur)
            buf.fillRect(cx + 7, y - 14 + headLift, 2, 2, fur)
            buf.setPixel(cx + 7, y - 10 + headLift, outline)
            buf.fillRect(cx - 9, y - 5 + tailWag, 3, 2, fur)
            buf.fillRect(cx - 10, y - 8 + tailWag, 2, 4, fur)
        } else {
            buf.fillRect(cx - 10, y - 12 + headLift, 7, 6, outline)
            buf.fillRect(cx - 9, y - 11 + headLift, 5, 4, hi)
            buf.fillRect(cx - 9, y - 14 + headLift, 2, 2, fur)
            buf.fillRect(cx - 6, y - 14 + headLift, 2, 2, fur)
            buf.setPixel(cx - 8, y - 10 + headLift, outline)
            buf.fillRect(cx + 6, y - 5 + tailWag, 3, 2, fur)
            buf.fillRect(cx + 8, y - 8 + tailWag, 2, 4, fur)
        }
    }
}
