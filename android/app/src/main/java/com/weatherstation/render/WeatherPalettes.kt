package com.weatherstation.render

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Weather-native 32-slot indexed palette (0 = transparent).
 * Every pixel drawn on the 640x[360..480] framebuffer maps strictly through these slots.
 */
data class WeatherPalette(
    val id: String,
    val displayName: String,
    val colors: IntArray
) {
    fun colorAt(slot: Int): Int = if (slot in colors.indices) colors[slot] else 0
}

object WeatherPalettes {
    const val TRANSPARENT = 0
    const val SKY_0 = 1         // zenith darkest
    const val SKY_1 = 2
    const val SKY_2 = 3
    const val SKY_3 = 4         // horizon lightest
    const val HORIZON_FAR = 5   // distant skyline / hills
    const val CLOUD_DARK = 6
    const val CLOUD_LIGHT = 7
    const val STRUCT_DARK = 8   // masonry / steel shadows
    const val STRUCT_MID = 9
    const val STRUCT_LIGHT = 10
    const val NATURE_DARK = 11  // foliage / wood shadows
    const val NATURE_MID = 12
    const val NATURE_LIGHT = 13
    const val TERRAIN_DARK = 14
    const val TERRAIN_LIGHT = 15
    const val WATER = 16
    const val WATER_HI = 17
    const val SNOW = 18
    const val SUN = 19
    const val MOON = 20
    const val GLOW_EDGE = 21    // warm bevelled numerals & window glow
    const val GLOW_CORE = 22
    const val GLOW_HI = 23
    const val OUTLINE = 24
    const val CARD_BG = 25
    const val CARD_BORDER = 26
    const val TEXT = 27
    const val TEXT_DIM = 28
    const val PRECIP = 29
    const val PRECIP_DIM = 30
    const val ALERT = 31

    const val SLOT_COUNT = 32

    private fun rgb(hex: Int): Int = (0xFF shl 24) or (hex and 0xFFFFFF)

    val WORKSHOP_DAY = WeatherPalette(
        id = "day",
        displayName = "Workshop",
        colors = intArrayOf(
            0x00000000,         // 0  TRANSPARENT
            rgb(0x0D1322),      // 1  SKY_0
            rgb(0x131C30),      // 2  SKY_1
            rgb(0x1C2840),      // 3  SKY_2
            rgb(0x283854),      // 4  SKY_3
            rgb(0x171F30),      // 5  HORIZON_FAR
            rgb(0x2A364F),      // 6  CLOUD_DARK
            rgb(0x4E6182),      // 7  CLOUD_LIGHT
            rgb(0x252B3B),      // 8  STRUCT_DARK
            rgb(0x3D465E),      // 9  STRUCT_MID
            rgb(0x616F90),      // 10 STRUCT_LIGHT
            rgb(0x1D3B2A),      // 11 NATURE_DARK
            rgb(0x336346),      // 12 NATURE_MID
            rgb(0x68B878),      // 13 NATURE_LIGHT
            rgb(0x1B202E),      // 14 TERRAIN_DARK
            rgb(0x2D3549),      // 15 TERRAIN_LIGHT
            rgb(0x4FA8C8),      // 16 WATER
            rgb(0xA6DFF0),      // 17 WATER_HI
            rgb(0xDCE9F5),      // 18 SNOW
            rgb(0xFFD86B),      // 19 SUN
            rgb(0xD8E3F2),      // 20 MOON
            rgb(0xE07A16),      // 21 GLOW_EDGE
            rgb(0xFFAE2B),      // 22 GLOW_CORE
            rgb(0xFFF3B0),      // 23 GLOW_HI
            rgb(0x090B10),      // 24 OUTLINE
            rgb(0x141925),      // 25 CARD_BG
            rgb(0x30384D),      // 26 CARD_BORDER
            rgb(0xD6DFEC),      // 27 TEXT
            rgb(0x7A8AA6),      // 28 TEXT_DIM
            rgb(0x52B0D0),      // 29 PRECIP
            rgb(0x1E4C61),      // 30 PRECIP_DIM
            rgb(0xE86A50)       // 31 ALERT
        )
    )

    val NIGHT_AMBER = WeatherPalette(
        id = "night_amber",
        displayName = "Night Amber",
        colors = intArrayOf(
            0x00000000,
            rgb(0x000000), rgb(0x060402), rgb(0x0D0804), rgb(0x160E07),
            rgb(0x0A0603), rgb(0x1C1208), rgb(0x362210),
            rgb(0x1A1108), rgb(0x2E1E0F), rgb(0x4A3018),
            rgb(0x1E1409), rgb(0x362411), rgb(0x5E3F1C),
            rgb(0x100A05), rgb(0x1F140A),
            rgb(0x9E6728), rgb(0xE8A348), rgb(0xCFA063),
            rgb(0xE89B3C), rgb(0xD49446),
            rgb(0x7A3D08), rgb(0xBD6513), rgb(0xF5BE62),
            rgb(0x040201), rgb(0x0C0804), rgb(0x2B1C0E),
            rgb(0xE0A050), rgb(0x805424),
            rgb(0xB87A2E), rgb(0x452A0B), rgb(0xE87028)
        )
    )

    val NIGHT_RED = WeatherPalette(
        id = "night_red",
        displayName = "Night Red",
        colors = intArrayOf(
            0x00000000,
            rgb(0x000000), rgb(0x070202), rgb(0x100404), rgb(0x1A0707),
            rgb(0x0C0303), rgb(0x210808), rgb(0x3B1111),
            rgb(0x1C0808), rgb(0x330E0E), rgb(0x521818),
            rgb(0x210909), rgb(0x3A1111), rgb(0x631F1F),
            rgb(0x110505), rgb(0x220A0A),
            rgb(0x9E3636), rgb(0xE86A6A), rgb(0xD98484),
            rgb(0xE64949), rgb(0xCC5A5A),
            rgb(0x781414), rgb(0xB82020), rgb(0xFF7A7A),
            rgb(0x040101), rgb(0x0D0303), rgb(0x2E0D0D),
            rgb(0xE06E6E), rgb(0x7A3030),
            rgb(0xBF4343), rgb(0x471212), rgb(0xFF6B5B)
        )
    )

    val RETRO_PHOSPHOR = WeatherPalette(
        id = "phosphor",
        displayName = "Phosphor",
        colors = intArrayOf(
            0x00000000,
            rgb(0x020603), rgb(0x040D07), rgb(0x07170C), rgb(0x0C2614),
            rgb(0x06120A), rgb(0x102E1A), rgb(0x1F5731),
            rgb(0x0F2617), rgb(0x1B4528), rgb(0x2F7544),
            rgb(0x0E2B17), rgb(0x1B542E), rgb(0x389E59),
            rgb(0x0A1C10), rgb(0x153620),
            rgb(0x3AD9B4), rgb(0xA6FFE9), rgb(0xC2FFD6),
            rgb(0x8CF5AE), rgb(0xB8FFCC),
            rgb(0x28994E), rgb(0x4CE07A), rgb(0xB8FFCC),
            rgb(0x010402), rgb(0x07140B), rgb(0x1A4226),
            rgb(0x9BF0B4), rgb(0x458A59),
            rgb(0x5CE6C6), rgb(0x104237), rgb(0xB2FF8F)
        )
    )

    val ALL: List<WeatherPalette> = listOf(WORKSHOP_DAY, NIGHT_AMBER, NIGHT_RED, RETRO_PHOSPHOR)

    fun byId(id: String): WeatherPalette = ALL.firstOrNull { it.id == id } ?: WORKSHOP_DAY
}

/**
 * Pure-Kotlin integer pixel framebuffer with clipping rectangle and fast IntArray row fills.
 */
class PixelBuffer(val width: Int, val height: Int) {
    val pixels: IntArray = IntArray(width * height)

    private var clipLeft = 0
    private var clipTop = 0
    private var clipRight = width
    private var clipBottom = height

    fun setClip(left: Int, top: Int, right: Int, bottom: Int) {
        clipLeft = left.coerceIn(0, width)
        clipTop = top.coerceIn(0, height)
        clipRight = right.coerceIn(clipLeft, width)
        clipBottom = bottom.coerceIn(clipTop, height)
    }

    fun resetClip() {
        clipLeft = 0
        clipTop = 0
        clipRight = width
        clipBottom = height
    }

    fun clear(argb: Int) {
        pixels.fill(argb)
    }

    fun setPixel(x: Int, y: Int, argb: Int) {
        if (x < clipLeft || x >= clipRight || y < clipTop || y >= clipBottom) return
        if ((argb ushr 24) == 0) return
        pixels[y * width + x] = argb
    }

    fun blendPixel(x: Int, y: Int, tintArgb: Int, alpha: Float) {
        if (x < clipLeft || x >= clipRight || y < clipTop || y >= clipBottom) return
        if ((tintArgb ushr 24) == 0 || alpha <= 0f) return
        val idx = y * width + x
        pixels[idx] = blendColor(pixels[idx], tintArgb, alpha)
    }

    fun blendRect(x: Int, y: Int, w: Int, h: Int, tintArgb: Int, alpha: Float) {
        if (w <= 0 || h <= 0 || (tintArgb ushr 24) == 0 || alpha <= 0f) return
        val x0 = x.coerceAtLeast(clipLeft)
        val y0 = y.coerceAtLeast(clipTop)
        val x1 = (x + w).coerceAtMost(clipRight)
        val y1 = (y + h).coerceAtMost(clipBottom)
        if (x0 >= x1 || y0 >= y1) return
        val a = alpha.coerceIn(0f, 1f)
        val inv = 1f - a
        val tr = ((tintArgb ushr 16) and 0xFF) * a
        val tg = ((tintArgb ushr 8) and 0xFF) * a
        val tb = (tintArgb and 0xFF) * a
        for (row in y0 until y1) {
            val rowStart = row * width
            for (col in x0 until x1) {
                val base = pixels[rowStart + col]
                val r = (((base ushr 16) and 0xFF) * inv + tr).roundToInt().coerceIn(0, 255)
                val g = (((base ushr 8) and 0xFF) * inv + tg).roundToInt().coerceIn(0, 255)
                val b = ((base and 0xFF) * inv + tb).roundToInt().coerceIn(0, 255)
                pixels[rowStart + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    fun getPixel(x: Int, y: Int): Int {
        if (x < 0 || x >= width || y < 0 || y >= height) return 0
        return pixels[y * width + x]
    }

    fun fillRect(x: Int, y: Int, w: Int, h: Int, argb: Int) {
        if (w <= 0 || h <= 0 || (argb ushr 24) == 0) return
        val x0 = x.coerceAtLeast(clipLeft)
        val y0 = y.coerceAtLeast(clipTop)
        val x1 = (x + w).coerceAtMost(clipRight)
        val y1 = (y + h).coerceAtMost(clipBottom)
        if (x0 >= x1 || y0 >= y1) return
        for (row in y0 until y1) {
            val rowStart = row * width
            pixels.fill(argb, rowStart + x0, rowStart + x1)
        }
    }

    fun strokeRect(x: Int, y: Int, w: Int, h: Int, argb: Int) {
        if (w <= 0 || h <= 0) return
        fillRect(x, y, w, 1, argb)
        fillRect(x, y + h - 1, w, 1, argb)
        fillRect(x, y, 1, h, argb)
        fillRect(x + w - 1, y, 1, h, argb)
    }

    fun drawLine(x0: Int, y0: Int, x1: Int, y1: Int, argb: Int) {
        var cx = x0
        var cy = y0
        val dx = abs(x1 - x0)
        val sx = if (x0 < x1) 1 else -1
        val dy = -abs(y1 - y0)
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        while (true) {
            setPixel(cx, cy, argb)
            if (cx == x1 && cy == y1) break
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; cx += sx }
            if (e2 <= dx) { err += dx; cy += sy }
        }
    }

    fun drawDashedHLine(x0: Int, x1: Int, y: Int, argb: Int, dash: Int = 2, step: Int = 5) {
        val lo = minOf(x0, x1)
        val hi = maxOf(x0, x1)
        var x = lo
        while (x <= hi) {
            fillRect(x, y, minOf(dash, hi - x + 1), 1, argb)
            x += step
        }
    }

    fun drawDashedVLine(x: Int, y0: Int, y1: Int, argb: Int, dash: Int = 2, step: Int = 5) {
        val lo = minOf(y0, y1)
        val hi = maxOf(y0, y1)
        var y = lo
        while (y <= hi) {
            fillRect(x, y, 1, minOf(dash, hi - y + 1), argb)
            y += step
        }
    }

    fun drawCircleOutline(cx: Int, cy: Int, r: Int, argb: Int, steps: Int = 36) {
        for (i in 0 until steps) {
            val a = (i.toDouble() / steps) * (Math.PI * 2.0)
            val px = cx + (cos(a) * r).roundToInt()
            val py = cy + (sin(a) * r).roundToInt()
            setPixel(px, py, argb)
        }
    }

    fun fillCircle(cx: Int, cy: Int, r: Int, argb: Int) {
        val r2 = r * r
        for (dy in -r..r) {
            val y = cy + dy
            if (y < clipTop || y >= clipBottom) continue
            for (dx in -r..r) {
                if (dx * dx + dy * dy <= r2) {
                    setPixel(cx + dx, y, argb)
                }
            }
        }
    }

    companion object {
        fun blendColor(base: Int, tint: Int, alpha: Float): Int {
            val a = alpha.coerceIn(0f, 1f)
            val inv = 1f - a
            val r = (((base ushr 16) and 0xFF) * inv + ((tint ushr 16) and 0xFF) * a).roundToInt().coerceIn(0, 255)
            val g = (((base ushr 8) and 0xFF) * inv + ((tint ushr 8) and 0xFF) * a).roundToInt().coerceIn(0, 255)
            val b = ((base and 0xFF) * inv + (tint and 0xFF) * a).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
