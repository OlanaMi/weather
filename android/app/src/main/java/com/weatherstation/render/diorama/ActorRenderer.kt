package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Stateful, deterministic simulation director coordinating reactive interactions between
 * the gardener/worker, tabby cat, visiting songbird, perches, and parked tea mug.
 */
class DioramaActorDirector {

    private enum class ActorTask {
        IDLE,
        WALK_TO_TARGET,
        WALK_TO_PARK_MUG,
        WALK_TO_PICKUP_MUG,
        SHELTER
    }

    private enum class CatMode {
        SLEEP_GROUND,
        IDLE_GROUND,
        WALK_GROUND,
        JUMP_UP,
        PERCH_IDLE,
        PERCH_SLEEP,
        JUMP_DOWN,
        WALK_TO_TREE,
        STRETCH_TREE,
        WATCH_BIRD,
        FLEE
    }

    private enum class BirdMode {
        ABSENT,
        FLY_IN,
        PERCHED,
        FLY_OUT,
        STARTLED
    }

    private data class FeatherParticle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var age: Float,
        val life: Float
    )

    private val rng = Random(20261227)
    private var lastAnimTimeSec = -1f
    private var sceneKey = ""

    // Gardener / worker state
    private var actorX = 360f
    private var actorY = 200f
    private var actorTargetX = 360f
    private var actorFacingRight = true
    private var actorTask = ActorTask.IDLE
    private var actorTimer = 4f
    private var actorStopIdx = 0
    private var actorTargetPerchIdx = -1
    private var actorHasMug = true
    private var mugCooldown = 14f

    // Parked tea mug state
    private var parkedMugPerchIdx = -1
    private var parkedMugTimer = 0f

    // Cat state
    private var catX = 320f
    private var catY = 200f
    private var catTargetX = 320f
    private var catFacingRight = true
    private var catMode = CatMode.SLEEP_GROUND
    private var catTimer = 5f
    private var catPerchIdx = -1
    private var catJumpStartX = 0f
    private var catJumpStartY = 0f
    private var catJumpEndX = 0f
    private var catJumpEndY = 0f
    private var catJumpDur = 0.45f
    private var catStartleCueTimer = 0f
    private var catTreePerchIdx = -1
    private var catTargetTreeX = 0f

    // Bird & feather particle state
    private var birdMode = BirdMode.ABSENT
    private var birdTimer = 8f
    private var birdPerchIdx = 0
    private var birdX = -14f
    private var birdY = 60f
    private var birdStartX = -14f
    private var birdStartY = 60f
    private var birdFacingRight = true
    private var birdFromLeft = true
    private var birdActiveDur = 14f
    private var birdFlapPhase = 0f
    private val feathers = mutableListOf<FeatherParticle>()

    private fun resetForLayout(layout: DioramaLayout, state: SceneState) {
        val homeA = layout.actorAnchor ?: Point(layout.width / 2, layout.groundY)
        actorX = homeA.x.toFloat()
        actorY = homeA.y.toFloat()
        actorTargetX = actorX
        actorFacingRight = true
        actorTask = ActorTask.IDLE
        actorTimer = 3.5f
        actorStopIdx = 0
        actorTargetPerchIdx = -1
        actorHasMug = canCarryMug(state)
        mugCooldown = 12f
        parkedMugPerchIdx = -1
        parkedMugTimer = 0f

        val homeC = layout.petAnchor ?: Point(homeA.x - 40, layout.groundY)
        catX = homeC.x.toFloat()
        catY = homeC.y.toFloat()
        catTargetX = catX
        catFacingRight = true
        catMode = CatMode.IDLE_GROUND
        catTimer = 3.0f
        catPerchIdx = -1
        catStartleCueTimer = 0f
        catTreePerchIdx = -1

        birdMode = BirdMode.ABSENT
        birdTimer = 6.0f
        birdPerchIdx = 0
        feathers.clear()
        lastAnimTimeSec = state.animTimeSec
    }

    private fun isRaining(state: SceneState): Boolean =
        state.precipKind == PrecipKind.RAIN ||
            state.precipKind == PrecipKind.STORM ||
            state.precipKind == PrecipKind.DRIZZLE

    private fun canCarryMug(state: SceneState): Boolean =
        !state.isNight && !isRaining(state) && state.tempC <= 18.0f

    private fun birdWeatherOk(layout: DioramaLayout, state: SceneState): Boolean =
        layout.birdPerches.isNotEmpty() &&
            !state.isNight &&
            state.precipKind != PrecipKind.STORM &&
            state.precipIntensity < 0.7f &&
            state.windKmh < 42f

    fun draw(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val key = "${layout.actorStyle}:${layout.width}x${layout.height}:${layout.groundY}:${layout.catPerches.size}:${layout.birdPerches.size}"
        if (key != sceneKey || lastAnimTimeSec < 0f || state.animTimeSec < lastAnimTimeSec - 1f) {
            sceneKey = key
            resetForLayout(layout, state)
        }
        val dt = (state.animTimeSec - lastAnimTimeSec).coerceIn(0f, 0.25f)
        lastAnimTimeSec = state.animTimeSec

        if (dt > 0f) {
            stepSimulation(layout, state, dt)
        }

        // Helper to draw cat in the appropriate depth plane (perched behind walker, ground in front)
        fun drawCatSprite() {
            if (layout.petAnchor == null) return
            val walking = catMode == CatMode.WALK_GROUND ||
                catMode == CatMode.WALK_TO_TREE ||
                catMode == CatMode.FLEE
            val sleeping = catMode == CatMode.SLEEP_GROUND || catMode == CatMode.PERCH_SLEEP
            val stretching = catMode == CatMode.STRETCH_TREE
            val jumping = catMode == CatMode.JUMP_UP || catMode == CatMode.JUMP_DOWN
            ActorRenderer.drawCat(
                buf = buf,
                palette = palette,
                x = catX.roundToInt(),
                yBase = catY.roundToInt(),
                groundY = layout.groundY,
                walking = walking,
                facingRight = catFacingRight,
                sleeping = sleeping,
                stretching = stretching,
                jumping = jumping,
                showStartle = catStartleCueTimer > 0f,
                state = state
            )
        }

        val catOnPerch = catMode == CatMode.PERCH_IDLE ||
            catMode == CatMode.PERCH_SLEEP ||
            catMode == CatMode.JUMP_UP ||
            catMode == CatMode.JUMP_DOWN

        // 1. Draw parked steaming tea mug on its perch (midground prop plane)
        if (parkedMugPerchIdx in layout.catPerches.indices) {
            val perch = layout.catPerches[parkedMugPerchIdx]
            ActorRenderer.drawParkedMug(
                buf = buf,
                palette = palette,
                x = perch.point.x + perch.mugOffsetX,
                surfaceY = perch.point.y,
                animTimeSec = state.animTimeSec
            )
        }

        // 2. Draw cat in midground perch plane so walker passes cleanly in front of bench + perched cat
        if (catOnPerch) {
            drawCatSprite()
        }

        // 3. Draw gardener / worker on foreground walking path
        layout.actorAnchor?.let {
            val walking = actorTask == ActorTask.WALK_TO_TARGET ||
                actorTask == ActorTask.WALK_TO_PARK_MUG ||
                actorTask == ActorTask.WALK_TO_PICKUP_MUG ||
                (actorTask == ActorTask.SHELTER && abs(actorTargetX - actorX) > 1.5f)
            ActorRenderer.drawWatcher(
                buf = buf,
                palette = palette,
                layout = layout,
                x = actorX.roundToInt(),
                yBase = layout.groundY,
                walking = walking,
                facingRight = actorFacingRight,
                holdingMug = actorHasMug && parkedMugPerchIdx < 0 && canCarryMug(state),
                state = state
            )
        }

        // 4. Draw ground cat in front of walker's boots
        if (!catOnPerch) {
            drawCatSprite()
        }

        // Draw songbird + feathers
        if (birdMode != BirdMode.ABSENT && birdPerchIdx in layout.birdPerches.indices) {
            when (birdMode) {
                BirdMode.FLY_IN, BirdMode.FLY_OUT, BirdMode.STARTLED -> {
                    val wingUp = ((birdFlapPhase.toInt()) % 2 == 0)
                    ActorRenderer.drawFlyingBird(buf, palette, birdX.roundToInt(), birdY.roundToInt(), birdFacingRight, wingUp)
                }
                BirdMode.PERCHED -> {
                    val lookRight = ((state.animTimeSec * 0.45f).toInt() % 3 != 0)
                    val tailUp = ((state.animTimeSec * 1.4f).toInt() % 5 == 0)
                    ActorRenderer.drawPerchedBird(buf, palette, birdX.roundToInt(), birdY.roundToInt(), lookRight, tailUp)
                }
                BirdMode.ABSENT -> Unit
            }
        }
        for (f in feathers) {
            val alpha = (1f - f.age / f.life).coerceIn(0f, 1f)
            val col = palette.colorAt(if (alpha > 0.5f) WeatherPalettes.SNOW else WeatherPalettes.ALERT)
            buf.blendRect(f.x.roundToInt(), f.y.roundToInt(), 2, 1, col, alpha)
        }
    }

    private fun stepSimulation(layout: DioramaLayout, state: SceneState, dt: Float) {
        if (catStartleCueTimer > 0f) catStartleCueTimer = (catStartleCueTimer - dt).coerceAtLeast(0f)
        updateFeathers(dt)
        updateBird(layout, state, dt)
        updateActor(layout, state, dt)
        updateCat(layout, state, dt)
    }

    private fun updateFeathers(dt: Float) {
        val it = feathers.iterator()
        while (it.hasNext()) {
            val f = it.next()
            f.age += dt
            if (f.age >= f.life) {
                it.remove()
            } else {
                f.x += (f.vx + sin(f.age * 7f) * 8f) * dt
                f.y += f.vy * dt
                f.vy += 6f * dt
            }
        }
    }

    private fun emitFeathers(x: Float, y: Float) {
        repeat(3) { i ->
            feathers.add(
                FeatherParticle(
                    x = x + (i - 1) * 2f,
                    y = y - 2f,
                    vx = (i - 1) * 10f + (rng.nextFloat() - 0.5f) * 8f,
                    vy = -12f - rng.nextFloat() * 10f,
                    age = 0f,
                    life = 1.6f + rng.nextFloat() * 0.6f
                )
            )
        }
    }

    private fun startleBird() {
        if (birdMode != BirdMode.PERCHED && birdMode != BirdMode.FLY_IN) return
        emitFeathers(birdX, birdY)
        birdMode = BirdMode.STARTLED
        birdTimer = 0f
        birdFacingRight = birdX < 320f
    }

    private fun updateBird(layout: DioramaLayout, state: SceneState, dt: Float) {
        birdFlapPhase += dt * (if (birdMode == BirdMode.STARTLED) 13f else 9f)
        if (!birdWeatherOk(layout, state) && birdMode == BirdMode.PERCHED) {
            birdMode = BirdMode.FLY_OUT
            birdTimer = 0f
            birdFacingRight = birdFromLeft
        }
        when (birdMode) {
            BirdMode.ABSENT -> {
                if (!birdWeatherOk(layout, state)) return
                birdTimer -= dt
                if (birdTimer <= 0f) {
                    birdPerchIdx = rng.nextInt(layout.birdPerches.size)
                    val target = layout.birdPerches[birdPerchIdx].point
                    birdFromLeft = rng.nextBoolean()
                    birdStartX = if (birdFromLeft) -12f else (layout.width + 12f)
                    birdStartY = (target.y - 44).toFloat()
                    birdX = birdStartX
                    birdY = birdStartY
                    birdFacingRight = birdFromLeft
                    birdActiveDur = 12f + rng.nextFloat() * 6f
                    birdTimer = 0f
                    birdMode = BirdMode.FLY_IN
                }
            }
            BirdMode.FLY_IN -> {
                val target = layout.birdPerches[birdPerchIdx].point
                birdTimer += dt
                val u = (birdTimer / 2.6f).coerceIn(0f, 1f)
                val ease = 1f - (1f - u) * (1f - u)
                birdX = birdStartX + (target.x - birdStartX) * ease
                birdY = birdStartY + (target.y - birdStartY) * ease - sin(u * PI).toFloat() * 14f
                birdFacingRight = target.x >= birdStartX
                if (u >= 1f) {
                    birdX = target.x.toFloat()
                    birdY = target.y.toFloat()
                    birdTimer = 0f
                    birdMode = BirdMode.PERCHED
                }
            }
            BirdMode.PERCHED -> {
                birdTimer += dt
                val bp = layout.birdPerches[birdPerchIdx]
                // Low-perch startle if gardener or cat walks close
                if (bp.point.y >= layout.groundY - 26) {
                    val actorDist = hypot((actorX - birdX).toDouble(), ((actorY - 12f) - birdY).toDouble())
                    val catDist = hypot((catX - birdX).toDouble(), (catY - birdY).toDouble())
                    if (actorDist < 34.0 || catDist < 34.0) {
                        startleBird()
                        return
                    }
                }
                if (birdTimer >= birdActiveDur) {
                    birdMode = BirdMode.FLY_OUT
                    birdTimer = 0f
                    birdFacingRight = birdFromLeft
                }
            }
            BirdMode.FLY_OUT -> {
                val dir = if (birdFacingRight) 1f else -1f
                birdX += dir * 64f * dt
                birdY -= 24f * dt
                if (birdX < -18f || birdX > layout.width + 18f || birdY < -18f) {
                    birdMode = BirdMode.ABSENT
                    birdTimer = 11f + rng.nextFloat() * 9f
                }
            }
            BirdMode.STARTLED -> {
                val dir = if (birdFacingRight) 1f else -1f
                birdX += dir * 86f * dt
                birdY -= 58f * dt
                if (birdX < -18f || birdX > layout.width + 18f || birdY < -18f) {
                    birdMode = BirdMode.ABSENT
                    birdTimer = 14f + rng.nextFloat() * 10f
                }
            }
        }
    }

    private fun actorStops(layout: DioramaLayout): List<Float> {
        val list = mutableListOf<Float>()
        layout.actorAnchor?.let { list.add(it.x.toFloat()) }
        list.add((layout.mastAnchor.x - 18).toFloat())
        layout.rainGaugeAnchor?.let { list.add((it.x - 10).toFloat()) }
        list.add(layout.actorRoamMinX.toFloat())
        list.add(layout.actorRoamMaxX.toFloat())
        for (p in layout.catPerches) list.add(p.jumpFromX.toFloat())
        return list.distinct().map { it.coerceIn(layout.actorRoamMinX.toFloat(), layout.actorRoamMaxX.toFloat()) }
    }

    private fun updateActor(layout: DioramaLayout, state: SceneState, dt: Float) {
        if (layout.actorAnchor == null) return
        val storming = state.precipKind == PrecipKind.STORM && layout.shelterBounds != null
        val wantMug = canCarryMug(state)
        if (!wantMug && parkedMugPerchIdx < 0) {
            actorHasMug = false
        } else if (wantMug && parkedMugPerchIdx < 0) {
            actorHasMug = true
        }
        if (parkedMugPerchIdx >= 0) {
            parkedMugTimer -= dt
        } else if (mugCooldown > 0f) {
            mugCooldown -= dt
        }

        if (storming) {
            actorTask = ActorTask.SHELTER
            actorTargetX = (layout.shelterBounds!!.left + 14).toFloat()
            moveActorToward(actorTargetX, 18f, dt)
            return
        }
        if (actorTask == ActorTask.SHELTER) {
            actorTask = ActorTask.IDLE
            actorTimer = 2.0f
        }

        when (actorTask) {
            ActorTask.IDLE -> {
                actorTimer -= dt
                if (actorTimer <= 0f) {
                    val mugCapablePerches = layout.catPerches.withIndex().filter { it.value.canParkMug }
                    if (parkedMugPerchIdx >= 0 && (parkedMugTimer <= 0f || isRaining(state) || state.isNight)) {
                        // Walk back to retrieve parked tea mug
                        actorTargetPerchIdx = parkedMugPerchIdx
                        actorTargetX = layout.catPerches[parkedMugPerchIdx].jumpFromX.toFloat()
                            .coerceIn(layout.actorRoamMinX.toFloat(), layout.actorRoamMaxX.toFloat())
                        actorTask = ActorTask.WALK_TO_PICKUP_MUG
                    } else if (actorHasMug && parkedMugPerchIdx < 0 && wantMug && mugCooldown <= 0f && mugCapablePerches.isNotEmpty()) {
                        // Prefer a perch where the cat is currently lounging so the mug startles it!
                        val occupied = mugCapablePerches.firstOrNull { (idx, _) ->
                            catPerchIdx == idx && (catMode == CatMode.PERCH_IDLE || catMode == CatMode.PERCH_SLEEP)
                        }
                        val chosen = occupied ?: mugCapablePerches[rng.nextInt(mugCapablePerches.size)]
                        actorTargetPerchIdx = chosen.index
                        actorTargetX = chosen.value.jumpFromX.toFloat()
                            .coerceIn(layout.actorRoamMinX.toFloat(), layout.actorRoamMaxX.toFloat())
                        actorTask = ActorTask.WALK_TO_PARK_MUG
                    } else {
                        val stops = actorStops(layout)
                        actorStopIdx = (actorStopIdx + 1 + rng.nextInt(maxOf(1, stops.size - 1))) % stops.size
                        actorTargetX = stops[actorStopIdx]
                        actorTask = ActorTask.WALK_TO_TARGET
                    }
                }
            }
            ActorTask.WALK_TO_TARGET -> {
                if (moveActorToward(actorTargetX, 13f, dt)) {
                    actorTask = ActorTask.IDLE
                    actorTimer = 4.0f + rng.nextFloat() * 4.5f
                }
            }
            ActorTask.WALK_TO_PARK_MUG -> {
                if (moveActorToward(actorTargetX, 13.5f, dt)) {
                    if (actorTargetPerchIdx in layout.catPerches.indices) {
                        actorFacingRight = layout.catPerches[actorTargetPerchIdx].point.x >= actorX
                        parkedMugPerchIdx = actorTargetPerchIdx
                        parkedMugTimer = 14f + rng.nextFloat() * 8f
                        actorHasMug = false
                        // Startle cat if it's sitting or sleeping on this perch!
                        if (catPerchIdx == actorTargetPerchIdx &&
                            (catMode == CatMode.PERCH_IDLE || catMode == CatMode.PERCH_SLEEP)
                        ) {
                            startleCatFromPerch(layout)
                        }
                    }
                    mugCooldown = 28f + rng.nextFloat() * 14f
                    actorTask = ActorTask.IDLE
                    actorTimer = 1.6f
                }
            }
            ActorTask.WALK_TO_PICKUP_MUG -> {
                if (moveActorToward(actorTargetX, 14f, dt)) {
                    if (actorTargetPerchIdx in layout.catPerches.indices) {
                        actorFacingRight = layout.catPerches[actorTargetPerchIdx].point.x >= actorX
                    }
                    parkedMugPerchIdx = -1
                    actorHasMug = wantMug
                    actorTargetPerchIdx = -1
                    actorTask = ActorTask.IDLE
                    actorTimer = 2.5f
                }
            }
            ActorTask.SHELTER -> Unit
        }
    }

    private fun moveActorToward(targetX: Float, speed: Float, dt: Float): Boolean {
        val diff = targetX - actorX
        if (abs(diff) <= 1.2f) {
            actorX = targetX
            return true
        }
        actorFacingRight = diff > 0f
        val step = minOf(abs(diff), speed * dt)
        actorX += if (diff > 0f) step else -step
        return false
    }

    private fun startleCatFromPerch(layout: DioramaLayout) {
        catStartleCueTimer = 1.1f
        val awayRight = catX < 320f
        val fleeTarget = (if (awayRight) catX + 95f else catX - 95f)
            .coerceIn(layout.petRoamMinX.toFloat(), layout.petRoamMaxX.toFloat())
        catJumpStartX = catX
        catJumpStartY = catY
        catJumpEndX = (if (awayRight) catX + 20f else catX - 20f)
            .coerceIn(layout.petRoamMinX.toFloat(), layout.petRoamMaxX.toFloat())
        catJumpEndY = layout.groundY.toFloat()
        catFacingRight = awayRight
        catTargetX = fleeTarget
        catPerchIdx = -1
        catTimer = 0f
        catJumpDur = 0.34f
        catMode = CatMode.JUMP_DOWN
    }

    private fun startleCatOnGround(layout: DioramaLayout) {
        catStartleCueTimer = 0.9f
        val awayRight = catX >= actorX
        catTargetX = (if (awayRight) catX + 68f else catX - 68f)
            .coerceIn(layout.petRoamMinX.toFloat(), layout.petRoamMaxX.toFloat())
        catFacingRight = catTargetX >= catX
        catMode = CatMode.FLEE
    }

    private fun updateCat(layout: DioramaLayout, state: SceneState, dt: Float) {
        if (layout.petAnchor == null) return
        val raining = isRaining(state)
        val groundY = layout.groundY.toFloat()

        // Rain shelter overrides playful ground roaming
        if (raining && layout.petShelterAnchor != null) {
            if (catMode == CatMode.PERCH_IDLE || catMode == CatMode.PERCH_SLEEP || catMode == CatMode.STRETCH_TREE) {
                catPerchIdx = -1
                catY = groundY
                catMode = CatMode.WALK_GROUND
                catTargetX = layout.petShelterAnchor.x.toFloat()
            } else if (catMode != CatMode.SLEEP_GROUND && catMode != CatMode.WALK_GROUND) {
                catY = groundY
                catMode = CatMode.WALK_GROUND
                catTargetX = layout.petShelterAnchor.x.toFloat()
            }
            if (catMode == CatMode.WALK_GROUND && moveCatToward(layout.petShelterAnchor.x.toFloat(), 32f, dt)) {
                catMode = CatMode.SLEEP_GROUND
                catFacingRight = true
            }
            return
        }

        // Interaction 1: Notice bird perched in a tree and rush over to stretch up the trunk!
        val canChaseTreeBird = birdMode == BirdMode.PERCHED &&
            birdPerchIdx in layout.birdPerches.indices &&
            layout.birdPerches[birdPerchIdx].treeBaseX != null &&
            catMode in setOf(CatMode.IDLE_GROUND, CatMode.WALK_GROUND, CatMode.SLEEP_GROUND)
        if (canChaseTreeBird && !raining) {
            val treeX = layout.birdPerches[birdPerchIdx].treeBaseX!!
            val approachLeft = catX < treeX
            catTreePerchIdx = birdPerchIdx
            catTargetTreeX = (treeX + if (approachLeft) -8 else 8)
                .coerceIn(layout.petRoamMinX, layout.petRoamMaxX).toFloat()
            catFacingRight = approachLeft
            catMode = CatMode.WALK_TO_TREE
        }

        // Interaction 3: Gardener bumps sleeping ground cat
        if (catMode == CatMode.SLEEP_GROUND &&
            layout.actorAnchor != null &&
            abs(actorX - catX) < 18f &&
            abs(actorY - catY) < 6f
        ) {
            startleCatOnGround(layout)
            return
        }

        when (catMode) {
            CatMode.SLEEP_GROUND, CatMode.IDLE_GROUND -> {
                catY = groundY
                catTimer -= dt
                if (catTimer <= 0f) {
                    val availablePerches = layout.catPerches.withIndex().filter { it.index != parkedMugPerchIdx }
                    if (availablePerches.isNotEmpty() && rng.nextFloat() < 0.45f) {
                        val pick = availablePerches[rng.nextInt(availablePerches.size)]
                        catPerchIdx = pick.index
                        catTargetX = pick.value.jumpFromX.toFloat()
                        catMode = CatMode.WALK_GROUND
                    } else {
                        val span = (layout.petRoamMaxX - layout.petRoamMinX).coerceAtLeast(24)
                        catTargetX = (layout.petRoamMinX + rng.nextInt(span)).toFloat()
                        catPerchIdx = -1
                        catMode = CatMode.WALK_GROUND
                    }
                }
            }
            CatMode.WALK_GROUND -> {
                catY = groundY
                if (moveCatToward(catTargetX, 28f, dt)) {
                    if (catPerchIdx in layout.catPerches.indices && catPerchIdx != parkedMugPerchIdx) {
                        val p = layout.catPerches[catPerchIdx]
                        catJumpStartX = catX
                        catJumpStartY = groundY
                        catJumpEndX = p.point.x.toFloat()
                        catJumpEndY = p.point.y.toFloat()
                        catFacingRight = catJumpEndX >= catJumpStartX
                        catJumpDur = 0.42f
                        catTimer = 0f
                        catMode = CatMode.JUMP_UP
                    } else {
                        catPerchIdx = -1
                        catMode = if (rng.nextFloat() < 0.40f) CatMode.SLEEP_GROUND else CatMode.IDLE_GROUND
                        catTimer = 4.5f + rng.nextFloat() * 5.0f
                    }
                }
            }
            CatMode.JUMP_UP -> {
                catTimer += dt
                val u = (catTimer / catJumpDur).coerceIn(0f, 1f)
                catX = catJumpStartX + (catJumpEndX - catJumpStartX) * u
                catY = catJumpStartY + (catJumpEndY - catJumpStartY) * u - sin(u * PI).toFloat() * 12f
                if (u >= 1f) {
                    catX = catJumpEndX
                    catY = catJumpEndY
                    catMode = if (rng.nextFloat() < 0.55f) CatMode.PERCH_SLEEP else CatMode.PERCH_IDLE
                    catTimer = 9f + rng.nextFloat() * 9f
                }
            }
            CatMode.PERCH_IDLE, CatMode.PERCH_SLEEP -> {
                if (catPerchIdx in layout.catPerches.indices) {
                    val p = layout.catPerches[catPerchIdx]
                    catX = p.point.x.toFloat()
                    catY = p.point.y.toFloat()
                }
                catTimer -= dt
                if (catTimer <= 0f) {
                    val p = layout.catPerches.getOrNull(catPerchIdx)
                    catJumpStartX = catX
                    catJumpStartY = catY
                    catJumpEndX = (p?.jumpFromX ?: catX.roundToInt()).toFloat()
                    catJumpEndY = groundY
                    catFacingRight = catJumpEndX >= catJumpStartX
                    catJumpDur = 0.42f
                    catTimer = 0f
                    catPerchIdx = -1
                    catMode = CatMode.JUMP_DOWN
                }
            }
            CatMode.JUMP_DOWN -> {
                catTimer += dt
                val u = (catTimer / catJumpDur).coerceIn(0f, 1f)
                catX = catJumpStartX + (catJumpEndX - catJumpStartX) * u
                catY = catJumpStartY + (catJumpEndY - catJumpStartY) * u - sin(u * PI).toFloat() * 9f
                if (u >= 1f) {
                    catX = catJumpEndX
                    catY = groundY
                    if (catStartleCueTimer > 0f) {
                        catMode = CatMode.FLEE
                    } else {
                        catMode = CatMode.IDLE_GROUND
                        catTimer = 3.0f + rng.nextFloat() * 3.0f
                    }
                }
            }
            CatMode.WALK_TO_TREE -> {
                catY = groundY
                if (birdMode != BirdMode.PERCHED || birdPerchIdx != catTreePerchIdx) {
                    catMode = CatMode.IDLE_GROUND
                    catTimer = 2.0f
                    return
                }
                if (moveCatToward(catTargetTreeX, 46f, dt)) {
                    val treeX = layout.birdPerches.getOrNull(catTreePerchIdx)?.treeBaseX ?: catX.roundToInt()
                    catFacingRight = treeX >= catX
                    catTimer = 1.15f
                    catMode = CatMode.STRETCH_TREE
                }
            }
            CatMode.STRETCH_TREE -> {
                catY = groundY
                catTimer -= dt
                if (catTimer <= 0f) {
                    if (birdMode == BirdMode.PERCHED && birdPerchIdx == catTreePerchIdx) {
                        startleBird()
                    }
                    catTimer = 1.25f
                    catMode = CatMode.WATCH_BIRD
                }
            }
            CatMode.WATCH_BIRD -> {
                catY = groundY
                catTimer -= dt
                if (catTimer <= 0f) {
                    catMode = CatMode.IDLE_GROUND
                    catTimer = 3.0f + rng.nextFloat() * 2.5f
                }
            }
            CatMode.FLEE -> {
                catY = groundY
                if (moveCatToward(catTargetX, 68f, dt)) {
                    catMode = CatMode.IDLE_GROUND
                    catTimer = 4.0f + rng.nextFloat() * 2.0f
                }
            }
        }
    }

    private fun moveCatToward(targetX: Float, speed: Float, dt: Float): Boolean {
        val diff = targetX - catX
        if (abs(diff) <= 1.2f) {
            catX = targetX
            return true
        }
        catFacingRight = diff > 0f
        val step = minOf(abs(diff), speed * dt)
        catX += if (diff > 0f) step else -step
        return false
    }
}

/**
 * Pure pixel-art sprite renderers for the watcher/gardener, tabby cat, visiting songbird,
 * and steaming parked tea mug.
 */
object ActorRenderer {

    fun drawParkedMug(
        buf: PixelBuffer,
        palette: WeatherPalette,
        x: Int,
        surfaceY: Int,
        animTimeSec: Float
    ) {
        val mug = palette.colorAt(WeatherPalettes.SNOW)
        val mugShade = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val tea = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        buf.fillRect(x - 1, surfaceY - 4, 4, 4, mug)
        buf.fillRect(x + 2, surfaceY - 4, 1, 4, mugShade)
        buf.fillRect(x - 1, surfaceY - 1, 4, 1, mugShade)
        buf.setPixel(x, surfaceY - 4, tea)
        buf.setPixel(x + 3, surfaceY - 3, mug)
        val steamY = surfaceY - 6 - ((animTimeSec * 2.2f).toInt() % 3)
        buf.setPixel(x - 1, steamY, palette.colorAt(WeatherPalettes.TEXT_DIM))
        buf.setPixel(x + 1, steamY - 2, mug)
    }

    private val HAT_WORKER = listOf(
        "................",
        ".....kkkkkk.....",
        "....khhhhHhk....",
        "...khhhhhhHhk...",
        "...khhhhhhhhkkk.",
        "...kkkkkkkkkkkk."
    )

    private val HAT_GARDENER = listOf(
        "......kHHk......",
        ".....khhhhk.....",
        "....khhhhhhk....",
        "....khhhhhhk....",
        "...krrrrrrrrk...",
        "...kkkkkkkkkk..."
    )

    private val BODY_IDLE = listOf(
        "....kssssssk....",
        "....kssssesk....",
        "....kssssssk....",
        ".....knnnnk.....",
        "...kknnnnnnkk...",
        "..kccvvzzvvcck..",
        "..kccyyxxyycck..",
        "..kccvvzzvvcck..",
        "..kscvvzzvvssk..",
        "...kkttllttkk...",
        "....koooooook...",
        "....koooooook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kbbOkbbbk...",
        "....kBBbkBBbk...",
        "...kbbbbkbbbbk..",
        "...kkkkkkkkkkk.."
    )

    private val BODY_COFFEE_0 = listOf(
        "....kssssssk....",
        "....kssssesk....",
        "....kssssssk....",
        ".....knnnnk.....",
        "...kknnnnnnkk...",
        "..kccvvzzvvcck..",
        "..kccyyxxyyckmMk",
        "..kccvvzzvvskmmk",
        "..kscvvzzvvskkk.",
        "...kkttllttkk...",
        "....koooooook...",
        "....koooooook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kbbOkbbbk...",
        "....kBBbkBBbk...",
        "...kbbbbkbbbbk..",
        "...kkkkkkkkkkk.."
    )

    private val BODY_COFFEE_1 = listOf(
        "....kssssssk....",
        "....kssssesk....",
        "....ksssssskmMk.",
        ".....knnnnksmmk.",
        "...kknnnnnkskk..",
        "..kccvvzzvvck...",
        "..kccyyxxyyck...",
        "..kccvvzzvvck...",
        "..kscvvzzvvck...",
        "...kkttllttkk...",
        "....koooooook...",
        "....koooooook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kooOkoook...",
        "....kbbOkbbbk...",
        "....kBBbkBBbk...",
        "...kbbbbkbbbbk..",
        "...kkkkkkkkkkk.."
    )

    private val BODY_WALK_0 = listOf(
        "....kssssssk....",
        "....kssssesk....",
        "....kssssssk....",
        ".....knnnnk.....",
        "...kknnnnnnkk...",
        "..kccvvzzvvcck..",
        "..kccyyxxyycck..",
        ".ksckvvzzvvkcsk.",
        "..kk.vvzzvv.kk..",
        "...kkttllttkk...",
        "....koooooook...",
        "....koooooook...",
        "....koooOkoook..",
        "...kook..kook...",
        "...kook..kook...",
        "...kook..kook...",
        "...kook..kook...",
        "...kbbk..kbbk...",
        "...kBBk..kBBk...",
        "..kbbbk..kbbbk..",
        "..kkkkk..kkkkk..",
        "................"
    )

    private val BODY_WALK_2 = listOf(
        "....kssssssk....",
        "....kssssesk....",
        "....kssssssk....",
        ".....knnnnk.....",
        "...kknnnnnnkk...",
        "..kccvvzzvvcck..",
        "..kccyyxxyycck..",
        "..kccvvzzvvcck..",
        "...ksvvzzvvsk...",
        "...kkttllttkk...",
        "....koooooook...",
        "....koooooook...",
        "....kookkoook...",
        "....kook.kook...",
        "....kook.kook...",
        "....kook.kook...",
        "....kook.kbbk...",
        "....kbbk.kBBk...",
        "....kBBk.kbbbk..",
        "...kbbbk.kkkkk..",
        "...kkkkk........",
        "................"
    )

    fun drawWatcher(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        x: Int,
        yBase: Int,
        walking: Boolean,
        facingRight: Boolean,
        holdingMug: Boolean,
        state: SceneState
    ) {
        val wx = x
        val dir = if (facingRight) 1 else -1
        val raining = state.precipKind == PrecipKind.RAIN ||
            state.precipKind == PrecipKind.STORM ||
            state.precipKind == PrecipKind.DRIZZLE
        val isGardener = layout.actorStyle == ActorStyle.GARDENER
        val isDayWorkshop = palette.id == WeatherPalettes.WORKSHOP_DAY.id && !state.isNight

        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val contour = PixelBuffer.blendColor(palette.colorAt(WeatherPalettes.STRUCT_DARK), outline, 0.56f)
        val skin = if (isDayWorkshop) 0xFFE6C8B0.toInt() else palette.colorAt(WeatherPalettes.TEXT)
        val coat = if (isGardener) palette.colorAt(WeatherPalettes.NATURE_MID) else palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val coatHi = if (isGardener) palette.colorAt(WeatherPalettes.NATURE_LIGHT) else palette.colorAt(WeatherPalettes.GLOW_HI)
        val sleeve = PixelBuffer.blendColor(coat, outline, 0.22f)
        val stripe = palette.colorAt(WeatherPalettes.GLOW_HI)
        val hat = if (isGardener) palette.colorAt(WeatherPalettes.ALERT) else palette.colorAt(WeatherPalettes.SUN)
        val hatHi = if (isGardener) palette.colorAt(WeatherPalettes.SNOW) else stripe
        val hatRim = PixelBuffer.blendColor(hat, outline, 0.28f)
        val scarfCol = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val boots = palette.colorAt(WeatherPalettes.TERRAIN_DARK)
        val pants = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val pantsShade = PixelBuffer.blendColor(pants, outline, 0.36f)
        val buckle = if (isGardener) palette.colorAt(WeatherPalettes.STRUCT_LIGHT) else stripe
        val bootHi = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val mug = palette.colorAt(WeatherPalettes.SNOW)
        val tea = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val pole = palette.colorAt(WeatherPalettes.STRUCT_LIGHT)

        buf.blendRect(wx - 7, yBase, 14, 3, outline, 0.30f)

        val showMugIdle = !walking && holdingMug && !raining && !state.isNight
        val sipping = showMugIdle && (state.animTimeSec % 6.0f) > 4.8f
        val hasOtherIdleAnim = raining ||
            state.isNight ||
            showMugIdle ||
            (isGardener && abs(state.windX) >= 3f)
        val bob = if (!walking && !hasOtherIdleAnim && (state.animTimeSec * 0.5f).toInt() % 4 == 0) -1 else 0

        val bodyRows: List<String>
        val yPad: Int
        if (walking) {
            val step = (state.animTimeSec * 4.0f).toInt() % 4
            when (step) {
                0 -> { bodyRows = BODY_WALK_0; yPad = 1 }
                2 -> { bodyRows = BODY_WALK_2; yPad = 1 }
                else -> { bodyRows = BODY_IDLE; yPad = 0 }
            }
        } else if (showMugIdle) {
            bodyRows = if (sipping) BODY_COFFEE_1 else BODY_COFFEE_0
            yPad = 0
        } else {
            bodyRows = BODY_IDLE
            yPad = bob
        }

        val hatRows = if (isGardener) HAT_GARDENER else HAT_WORKER
        drawAsciiSprite(buf, hatRows + bodyRows, wx, yBase, yPad, flipX = !facingRight) { ch ->
            when (ch) {
                'k' -> contour
                'e' -> outline
                's' -> skin
                'h' -> hat
                'H' -> hatHi
                'r' -> hatRim
                'v' -> coat
                'c' -> sleeve
                'y' -> if (isGardener) coat else stripe
                'x' -> if (isGardener) coatHi else stripe
                'z' -> if (isGardener) coatHi else coat
                'n' -> if (isGardener) scarfCol else skin
                't' -> boots
                'l' -> buckle
                'o' -> pants
                'O' -> pantsShade
                'b' -> boots
                'B' -> bootHi
                'm' -> mug
                'M' -> tea
                else -> 0
            }
        }

        // Gardener wind-reactive scarf tail
        if (isGardener) {
            val scarfDir = if (state.windX >= 0f) 1 else -1
            val wave = if ((state.animTimeSec * 4f).toInt() % 2 == 0) 0 else 1
            val sx = if (scarfDir > 0) wx + 3 else wx - 7
            buf.fillRect(sx, yBase - 18 + yPad + wave, 4, 2, scarfCol)
        }

        // Cold breath puff
        if (state.tempC <= 2.0f) {
            val bCycle = state.animTimeSec % 4.0f
            if (bCycle < 1.3f) {
                val frac = bCycle / 1.3f
                val bx = wx + dir * (5 + (frac * 5f).roundToInt())
                val by = yBase - 20 - (frac * 4f).roundToInt()
                buf.blendRect(bx, by, 3, 2, mug, (1f - frac) * 0.55f)
            }
        }

        // Scene-appropriate weather/time props
        if (raining) {
            val tilt = (state.windX * 0.04f).roundToInt().coerceIn(-3, 3)
            val ux = wx + tilt
            val water = palette.colorAt(WeatherPalettes.WATER)
            val waterRim = PixelBuffer.blendColor(water, outline, 0.45f)
            buf.drawLine(wx + dir * 5, yBase - 14, ux + dir * 5, yBase - 32, pole)
            buf.fillRect(ux - 10 + dir * 3, yBase - 33, 26, 2, waterRim)
            buf.fillRect(ux - 9 + dir * 3, yBase - 34, 24, 2, water)
            buf.fillRect(ux - 6 + dir * 3, yBase - 37, 18, 4, water)
            buf.fillRect(ux - 3 + dir * 3, yBase - 36, 12, 2, palette.colorAt(WeatherPalettes.WATER_HI))
        } else if (state.isNight) {
            val lx = if (facingRight) wx + 7 else wx - 13
            buf.fillRect(lx, yBase - 16, 6, 8, palette.colorAt(WeatherPalettes.STRUCT_DARK))
            buf.fillRect(lx + 1, yBase - 15, 4, 6, scarfCol)
            buf.fillRect(lx + 2, yBase - 14, 2, 3, stripe)
            buf.blendRect(lx - 10, yBase - 23, 26, 26, scarfCol, 0.14f)
            buf.blendRect(lx - 6, yBase - 1, 18, 5, scarfCol, 0.16f)
        } else if (showMugIdle) {
            val mx = wx + dir * 6
            val steamBaseY = if (sipping) yBase - 21 else yBase - 17
            val steamY = steamBaseY - ((state.animTimeSec * 2f).toInt() % 3)
            buf.setPixel(mx, steamY, palette.colorAt(WeatherPalettes.TEXT_DIM))
            buf.setPixel(mx + dir, steamY - 2, mug)
        } else if (walking && holdingMug) {
            val mx = if (facingRight) wx + 5 else wx - 8
            buf.fillRect(mx, yBase - 16, 3, 3, mug)
            buf.setPixel(mx + 1, yBase - 16, tea)
            val steamY = yBase - 18 - ((state.animTimeSec * 2f).toInt() % 3)
            buf.setPixel(mx + 1, steamY, palette.colorAt(WeatherPalettes.TEXT_DIM))
            buf.setPixel(mx + 2, steamY - 2, mug)
        }
    }

    private val CAT_WALK_0 = listOf(
        ".kk.............",
        "k.ek......k..k..",
        "k.ek.....keekek.",
        ".k.k.kkkkkewkek.",
        ".k.kkmekemeeeesk",
        "..kkeeeeeeeeskk.",
        "...keeeeeeesk...",
        "...kekk..kekk...",
        "..keek....keek..",
        "..kssk....kssk..",
        "..kkkk....kkkk.."
    )

    private val CAT_WALK_1 = listOf(
        "..kk............",
        ".k.ek.....k..k..",
        ".k.ek....keekek.",
        "..kk.kkkkkewkek.",
        "..kkkmekemeeeesk",
        "...keeeeeeeeskk.",
        "...keeeeeeesk...",
        "....kekk.kekk...",
        "....keek.keek...",
        "....kssk.kssk...",
        "....kkkk.kkkk..."
    )

    private val CAT_SIT_0 = listOf(
        ".........k..k...",
        "........keekek..",
        "........kewkek..",
        ".......keeeeesk.",
        "..kk...keeeek...",
        ".k.ek.kkemeeek..",
        ".k.ekkeemeeeeek.",
        "..kk.keeeeeessk.",
        "....kkeeeeeessk.",
        ".....kkkkkkkkkk.",
        "................"
    )

    private val CAT_SIT_1 = listOf(
        ".........k..k...",
        "........keekek..",
        "........kewkek..",
        ".......keeeeesk.",
        "........keeeek..",
        "k.....kkemeeek..",
        "kek..keemeeeeek.",
        ".kkk.keeeeeessk.",
        "....kkeeeeeessk.",
        ".....kkkkkkkkkk.",
        "................"
    )

    private val CAT_CURL_0 = listOf(
        "................",
        "................",
        "................",
        "....kkkkkkkk....",
        "..kkeemeeeekkk..",
        ".keemeeeeekekek.",
        ".keeeeeeeemkekek",
        ".kesskeeeemeeek.",
        ".kksskkeeeeeeek.",
        "..kkkkkkkkkkkk..",
        "................"
    )

    private val CAT_CURL_1 = listOf(
        "................",
        "................",
        "................",
        "................",
        "...kkkkkkkkkk...",
        ".kkeemeeeeekkk..",
        ".keemeeeeekekek.",
        ".kesskeeeemeeek.",
        ".kksskkeeeeeeek.",
        "..kkkkkkkkkkkk..",
        "................"
    )

    private val CAT_JUMP = listOf(
        "..........k..k..",
        ".........keekek.",
        "......kkkkewkek.",
        "kk..kkemeeeeeesk",
        ".kkkeemeeeeeskk.",
        "...keeeeeeesk...",
        "..kekk....keek..",
        ".kssk......kssk.",
        ".kkkk......kkkk.",
        "................",
        "................"
    )

    private val CAT_REACH_0 = listOf(
        ".......k..k.....",
        "......keekek..kk",
        "......kewkek.ksk",
        ".....keeeeeskek.",
        ".....keeeeekek..",
        "....kkemeeekk.kk",
        "....keemeeeeeksk",
        "...keeeeeeesekk.",
        ".kk.keeeeeekk...",
        "k.ekkeeeeek.....",
        "k.ekkeemeeek....",
        ".kk..keeeeek....",
        ".....keekek.....",
        ".....kssksk.....",
        ".....kkkkkk....."
    )

    private val CAT_REACH_1 = listOf(
        ".......k..k.....",
        "......keekek....",
        "......kewkek..kk",
        ".....keeeeesksk.",
        ".....keeeeekek..",
        "....kkemeeekk...",
        "....keemeeeeekk.",
        "...keeeeeeeseksk",
        ".kk.keeeeeekkk..",
        "k.ekkeeeeek.....",
        "k.ekkeemeeek....",
        ".kk..keeeeek....",
        ".....keekek.....",
        ".....kssksk.....",
        ".....kkkkkk....."
    )

    private fun drawAsciiSprite(
        buf: PixelBuffer,
        rows: List<String>,
        cx: Int,
        yBase: Int,
        yPad: Int,
        flipX: Boolean,
        colorForChar: (Char) -> Int
    ) {
        if (rows.isEmpty()) return
        val w = rows[0].length
        val h = rows.size
        val drawX = cx - w / 2
        val drawY = yBase - h + yPad
        for (row in 0 until h) {
            val line = rows[row]
            val py = drawY + row
            for (col in 0 until line.length) {
                val ch = line[col]
                if (ch == '.') continue
                val color = colorForChar(ch)
                if (color == 0) continue
                val px = drawX + if (flipX) (w - 1 - col) else col
                buf.setPixel(px, py, color)
            }
        }
    }

    fun drawCat(
        buf: PixelBuffer,
        palette: WeatherPalette,
        x: Int,
        yBase: Int,
        groundY: Int,
        walking: Boolean,
        facingRight: Boolean,
        sleeping: Boolean,
        stretching: Boolean,
        jumping: Boolean,
        showStartle: Boolean,
        state: SceneState
    ) {
        val fur = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val stripe = PixelBuffer.blendColor(fur, outline, 0.44f)
        val contour = PixelBuffer.blendColor(fur, outline, 0.64f)
        val cream = PixelBuffer.blendColor(
            palette.colorAt(WeatherPalettes.TEXT),
            palette.colorAt(WeatherPalettes.GLOW_HI),
            0.35f
        )
        val eyeGlint = palette.colorAt(WeatherPalettes.GLOW_HI)

        // Ground shadow stays soft directly beneath cat when near a surface
        if (!jumping && yBase >= groundY - 1) {
            buf.blendRect(x - 7, yBase, 14, 2, outline, 0.28f)
        }

        if (showStartle) {
            val ex = x
            val ey = yBase - (if (stretching) 21 else 17)
            buf.fillRect(ex - 1, ey, 2, 4, palette.colorAt(WeatherPalettes.ALERT))
            buf.setPixel(ex - 1, ey + 5, palette.colorAt(WeatherPalettes.ALERT))
            buf.setPixel(ex, ey + 5, palette.colorAt(WeatherPalettes.ALERT))
        }

        val rows: List<String>
        val yPad: Int
        when {
            sleeping -> {
                rows = if ((state.animTimeSec / 1.3f).toInt() % 2 == 0) CAT_CURL_0 else CAT_CURL_1
                yPad = 1
            }
            stretching -> {
                rows = if ((state.animTimeSec * 4.5f).toInt() % 2 == 0) CAT_REACH_0 else CAT_REACH_1
                yPad = 0
            }
            jumping -> {
                rows = CAT_JUMP
                yPad = 2
            }
            walking -> {
                rows = if ((state.animTimeSec * 6.5f).toInt() % 2 == 0) CAT_WALK_0 else CAT_WALK_1
                yPad = 0
            }
            else -> {
                rows = if ((state.animTimeSec / 0.75f).toInt() % 2 == 0) CAT_SIT_0 else CAT_SIT_1
                yPad = 1
            }
        }

        drawAsciiSprite(buf, rows, x, yBase, yPad, flipX = !facingRight) { ch ->
            when (ch) {
                'e' -> fur
                'm' -> stripe
                'k' -> contour
                's' -> cream
                'w' -> eyeGlint
                else -> 0
            }
        }
    }

    fun drawFlyingBird(
        buf: PixelBuffer,
        palette: WeatherPalette,
        bx: Int,
        by: Int,
        facingRight: Boolean,
        wingUp: Boolean
    ) {
        val isDay = palette.id == WeatherPalettes.WORKSHOP_DAY.id
        val backCol = if (isDay) 0xFF5A4E46.toInt() else palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val breastCol = if (isDay) palette.colorAt(WeatherPalettes.ALERT) else palette.colorAt(WeatherPalettes.GLOW_CORE)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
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

    fun drawPerchedBird(
        buf: PixelBuffer,
        palette: WeatherPalette,
        px: Int,
        py: Int,
        facingRight: Boolean,
        tailUp: Boolean
    ) {
        val isDay = palette.id == WeatherPalettes.WORKSHOP_DAY.id
        val backCol = if (isDay) 0xFF5A4E46.toInt() else palette.colorAt(WeatherPalettes.STRUCT_LIGHT)
        val breastCol = if (isDay) palette.colorAt(WeatherPalettes.ALERT) else palette.colorAt(WeatherPalettes.GLOW_CORE)
        val bellyCol = if (isDay) palette.colorAt(WeatherPalettes.SNOW) else palette.colorAt(WeatherPalettes.TEXT)
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)

        buf.setPixel(px - 1, py - 1, outline)
        buf.setPixel(px + 1, py - 1, outline)
        val dir = if (facingRight) 1 else -1
        buf.fillRect(px - 2, py - 4, 5, 3, backCol)
        buf.fillRect(px - 1 + dir, py - 3, 2, 2, breastCol)
        buf.setPixel(px, py - 2, bellyCol)
        buf.fillRect(px + (if (facingRight) 1 else -2), py - 6, 3, 3, backCol)
        buf.setPixel(px + (if (facingRight) 2 else -2), py - 5, outline)
        buf.setPixel(px + (if (facingRight) 4 else -3), py - 5, outline)
        val ty = if (tailUp) py - 5 else py - 4
        buf.setPixel(px - dir * 3, ty, backCol)
        buf.setPixel(px - dir * 4, ty - 1, backCol)
    }
}
