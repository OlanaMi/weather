package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette

enum class SurfaceKind { SOLID, ROOF, WATER, NONE }

enum class ActorStyle { WORKER, GARDENER }

data class SurfaceHit(val y: Int, val kind: SurfaceKind)

data class Point(val x: Int, val y: Int)

data class BirdPerch(val point: Point, val treeBaseX: Int? = null)

data class CatPerch(
    val point: Point,
    val jumpFromX: Int,
    val mugOffsetX: Int = 8,
    val canParkMug: Boolean = true
)

data class Rect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun contains(x: Int, y: Int): Boolean = x in left until right && y in top until bottom
    fun width(): Int = (right - left).coerceAtLeast(0)
    fun height(): Int = (bottom - top).coerceAtLeast(0)
}

/**
 * Immutable weather & animation snapshot passed into pure/stateless DioramaScene renderers.
 * Signed [windX] unifies cloud drift, rain slant, and foliage sway into one shared direction.
 */
data class SceneState(
    val animTimeSec: Float,
    val windX: Float,           // signed pixels/sec (positive = blowing left->right)
    val windKmh: Float,
    val precipKind: PrecipKind,
    val precipIntensity: Float, // 0f..1f
    val sunFrac: Float,         // 0f..1f
    val isNight: Boolean,
    val moonPhase: Float,       // 0f..1f
    val cloudPct: Int,          // 0..100
    val fogDensity: Float,      // 0f..1f
    val flashIntensity: Float,  // 0f..1f
    val snowCover: Float,       // 0f..1f
    val probeLive: Boolean,
    val stale: Boolean,
    val tempC: Float = 12f,
    val gustKmh: Float = 0f,
    val windDeg: Int = 0,
    val month: Int = 6
)

/**
 * Anchor & safe-zone geometry produced once per (sceneId, width, height) and cached.
 */
data class DioramaLayout(
    val width: Int,
    val height: Int,
    val groundY: Int,
    val mastAnchor: Point,
    val rainGaugeAnchor: Point?,
    val actorAnchor: Point?,
    val petAnchor: Point?,
    val petShelterAnchor: Point?,
    val shelterBounds: Rect?,
    val heroHudRect: Rect,
    val clockHudRect: Rect,
    val actorStyle: ActorStyle = ActorStyle.WORKER,
    val actorRoamMinX: Int = 140,
    val actorRoamMaxX: Int = 520,
    val petRoamMinX: Int = 96,
    val petRoamMaxX: Int = 544,
    val birdPerches: List<BirdPerch> = emptyList(),
    val catPerches: List<CatPerch> = emptyList()
)

/**
 * Plugin interface for living weather dioramas.
 * Implement one class + add to [DioramaRegistry] with zero changes to physics, HUD, charts, or palettes.
 */
interface DioramaScene {
    val id: String
    val displayName: String
    val defaultBackdrop: DioramaBackdrop

    fun createLayout(width: Int, height: Int): DioramaLayout
    fun drawHorizon(buf: PixelBuffer, palette: WeatherPalette, layout: DioramaLayout, state: SceneState)
    fun drawMidground(buf: PixelBuffer, palette: WeatherPalette, layout: DioramaLayout, state: SceneState)
    fun drawForeground(buf: PixelBuffer, palette: WeatherPalette, layout: DioramaLayout, state: SceneState)
    fun groundYAt(x: Int, layout: DioramaLayout): Int
    fun rainHitAt(x: Int, layout: DioramaLayout): SurfaceHit
}

object DioramaRegistry {
    val ALL: List<DioramaScene> = listOf(
        RooftopDiorama(),
        GardenDiorama()
    )

    fun byId(id: String): DioramaScene = ALL.firstOrNull { it.id == id } ?: ALL.first()
}
