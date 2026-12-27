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
        drawBird(buf, palette, layout, state)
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

        // Deterministic 76s multi-stop stroll across the full scene when dry, or shelter nap in rain
        val cyc = state.animTimeSec % 76f
        val leftSpot = layout.petRoamMinX.coerceAtMost(home.x)
        val rightSpot = layout.petRoamMaxX.coerceAtLeast(home.x + 24)
        val midSpot = (home.x + rightSpot) / 2
        val pose = if (raining || layout.petShelterAnchor == null) {
            CatPose(target.x, walking = false, facingRight = true, sleeping = state.windKmh < 20f && (cyc % 22f) > 8f)
        } else {
            fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t.coerceIn(0f, 1f)).roundToInt()
            when {
                cyc < 11f -> CatPose(home.x, walking = false, facingRight = true, sleeping = true)
                cyc < 20f -> CatPose(lerp(home.x, rightSpot, (cyc - 11f) / 9f), walking = true, facingRight = true, sleeping = false)
                cyc < 29f -> CatPose(rightSpot, walking = false, facingRight = true, sleeping = false)
                cyc < 42f -> CatPose(lerp(rightSpot, leftSpot, (cyc - 29f) / 13f), walking = true, facingRight = false, sleeping = false)
                cyc < 50f -> CatPose(leftSpot, walking = false, facingRight = true, sleeping = false)
                cyc < 58f -> CatPose(lerp(leftSpot, midSpot, (cyc - 50f) / 8f), walking = true, facingRight = true, sleeping = false)
                cyc < 66f -> CatPose(midSpot, walking = false, facingRight = true, sleeping = false)
                cyc < 71f -> CatPose(lerp(midSpot, home.x, (cyc - 66f) / 5f), walking = true, facingRight = false, sleeping = false)
                else -> CatPose(home.x, walking = false, facingRight = true, sleeping = true)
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

    /** Intermittent visiting songbird (robin) that flies in, perches on trees/props, and takes off. */
    private fun drawBird(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        if (layout.birdPerches.isEmpty()) return
        if (state.isNight || state.precipKind == PrecipKind.STORM || state.precipIntensity >= 0.7f || state.windKmh >= 42f) {
            return
        }
        val cycleSec = 44f
        val cycleIdx = (state.animTimeSec / cycleSec).toInt()
        val t = state.animTimeSec % cycleSec
        if (t < 18f || t >= 40f) return

        val perch = layout.birdPerches[cycleIdx % layout.birdPerches.size]
        val fromLeft = (cycleIdx % 2 == 0)
        val isDay = palette.id == WeatherPalettes.WORKSHOP_DAY.id
        val backCol = if (isDay) 0xFF5A4E46.toInt() else palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val breastCol = if (isDay) palette.colorAt(WeatherPalettes.ALERT) else palette.colorAt(WeatherPalettes.GLOW_CORE)
        val bellyCol = if (isDay) palette.colorAt(WeatherPalettes.SNOW) else palette.colorAt(WeatherPalettes.TEXT)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)

        when {
            t < 21.5f -> {
                val u = (t - 18f) / 3.5f
                val ease = 1f - (1f - u) * (1f - u)
                val startX = if (fromLeft) -12f else (layout.width + 12f)
                val startY = (perch.y - 42).toFloat()
                val bx = (startX + (perch.x - startX) * ease).roundToInt()
                val by = (startY + (perch.y - startY) * ease - sin(u * Math.PI).toFloat() * 14f).roundToInt()
                val wingUp = ((state.animTimeSec * 9f).toInt() % 2 == 0)
                drawFlyingBird(buf, bx, by, fromLeft, wingUp, backCol, breastCol, outline)
            }
            t < 36.5f -> {
                val lookRight = ((t * 0.45f).toInt() % 3 != 0)
                val tailUp = ((t * 1.4f).toInt() % 5 == 0)
                drawPerchedBird(buf, perch.x, perch.y, lookRight, tailUp, backCol, breastCol, bellyCol, outline)
            }
            else -> {
                val u = (t - 36.5f) / 3.5f
                val ease = u * u
                val goRight = fromLeft
                val endX = if (goRight) (layout.width + 14f) else -14f
                val endY = (perch.y - 48).toFloat()
                val bx = (perch.x + (endX - perch.x) * ease).roundToInt()
                val by = (perch.y + (endY - perch.y) * u - sin(u * Math.PI).toFloat() * 10f).roundToInt()
                val wingUp = ((state.animTimeSec * 9f).toInt() % 2 == 0)
                drawFlyingBird(buf, bx, by, goRight, wingUp, backCol, breastCol, outline)
            }
        }
    }

    private fun drawFlyingBird(
        buf: PixelBuffer,
        bx: Int,
        by: Int,
        facingRight: Boolean,
        wingUp: Boolean,
        backCol: Int,
        breastCol: Int,
        outline: Int
    ) {
        val dir = if (facingRight) 1 else -1
        buf.fillRect(bx - 2, by - 1, 5, 3, backCol)
        buf.setPixel(bx + dir * 2, by, breastCol)
        buf.setPixel(bx + dir * 3, by - 1, outline)
        buf.setPixel(bx - dir * 3, by, backCol)
        if (wingUp) {
            buf.fillRect(bx - 1, by - 4, 2, 3, backCol)
            buf.setPixel(bx - dir, by - 5, backCol)
        } else {
            buf.fillRect(bx - 1, by + 2, 2, 2, backCol)
        }
    }

    private fun drawPerchedBird(
        buf: PixelBuffer,
        px: Int,
        py: Int,
        facingRight: Boolean,
        tailUp: Boolean,
        backCol: Int,
        breastCol: Int,
        bellyCol: Int,
        outline: Int
    ) {
        // Tiny legs resting directly on perch (py)
        buf.setPixel(px - 1, py - 1, outline)
        buf.setPixel(px + 1, py - 1, outline)
        val dir = if (facingRight) 1 else -1
        // Plump ~6x4 robin body
        buf.fillRect(px - 2, py - 4, 5, 3, backCol)
        buf.fillRect(px - 1 + dir, py - 3, 2, 2, breastCol)
        buf.setPixel(px, py - 2, bellyCol)
        // Head + eye + tiny beak
        buf.fillRect(px + (if (facingRight) 1 else -2), py - 6, 3, 3, backCol)
        buf.setPixel(px + (if (facingRight) 2 else -2), py - 5, outline)
        buf.setPixel(px + (if (facingRight) 4 else -3), py - 5, outline)
        // Tail flick
        val ty = if (tailUp) py - 5 else py - 4
        buf.setPixel(px - dir * 3, ty, backCol)
        buf.setPixel(px - dir * 4, ty - 1, backCol)
    }
}
