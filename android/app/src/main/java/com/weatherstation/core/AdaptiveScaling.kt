package com.weatherstation.core

data class ViewportSpec(
    val virtualWidth: Int,
    val virtualHeight: Int,
    val scale: Int,
    val dstLeft: Int,
    val dstTop: Int,
    val dstRight: Int,
    val dstBottom: Int
)

/**
 * Fixed 640px logical width with adaptive integer height in [360, 480].
 * Guarantees crisp nearest-neighbor scaling with zero blur across 16:9, 16:10, and 4:3 tablets.
 */
object AdaptiveScaling {
    const val BASE_WIDTH = 640
    const val MIN_HEIGHT = 360
    const val MAX_HEIGHT = 480

    fun computeViewport(screenWidth: Int, screenHeight: Int): ViewportSpec {
        val sw = screenWidth.coerceAtLeast(1)
        val sh = screenHeight.coerceAtLeast(1)
        val scale = maxOf(1, minOf(sw / BASE_WIDTH, sh / MIN_HEIGHT))
        val virtualW = BASE_WIDTH
        val virtualH = (sh / scale).coerceIn(MIN_HEIGHT, MAX_HEIGHT)
        val dstW = virtualW * scale
        val dstH = virtualH * scale
        val left = (sw - dstW) / 2
        val top = (sh - dstH) / 2
        return ViewportSpec(
            virtualWidth = virtualW,
            virtualHeight = virtualH,
            scale = scale,
            dstLeft = left,
            dstTop = top,
            dstRight = left + dstW,
            dstBottom = top + dstH
        )
    }
}
