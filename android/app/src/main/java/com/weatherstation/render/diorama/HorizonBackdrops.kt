package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Scene-independent horizon backdrops selectable on top of any foreground diorama
 * (Garden, Rooftop, or future scenes).
 */
enum class DioramaBackdrop(val id: String, val displayName: String) {
    MOUNTAINS("mountains", "Mountains"),
    VILLAGE("village", "Village"),
    SKYLINE("skyline", "Skyline");

    companion object {
        private val MONTH_ABBREVS = listOf(
            "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
            "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
        )

        fun byId(id: String?): DioramaBackdrop? = values().firstOrNull { it.id == id }

        /**
         * Deterministic once-a-day backdrop keyed on local calendar day.
         * Cycles across all backdrops so midnight ALWAYS switches to a different
         * backdrop (even across month/year boundaries), while staying stable on app restart.
         */
        fun forLocalDay(todayLabel: String?, generatedTsUtc: Long = 0L): DioramaBackdrop {
            val epochDay = resolveLocalEpochDay(todayLabel, generatedTsUtc)
            val all = values()
            val idx = ((epochDay % all.size) + all.size).toInt() % all.size
            return all[idx]
        }

        private fun resolveLocalEpochDay(todayLabel: String?, generatedTsUtc: Long): Long {
            val localCal = Calendar.getInstance()
            if (generatedTsUtc > 0L) localCal.timeInMillis = generatedTsUtc * 1000L
            var year = localCal.get(Calendar.YEAR)
            var month = localCal.get(Calendar.MONTH)
            var day = localCal.get(Calendar.DAY_OF_MONTH)

            val parts = todayLabel?.trim()?.uppercase(Locale.US)?.split(Regex("\\s+"))
            if (parts != null && parts.size >= 2) {
                val mIdx = MONTH_ABBREVS.indexOf(parts[0].take(3))
                val dVal = parts[1].toIntOrNull()
                if (mIdx >= 0 && dVal != null && dVal in 1..31) {
                    month = mIdx
                    day = dVal
                }
            }

            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(year, month, day, 12, 0, 0)
            }
            return utc.timeInMillis / 86_400_000L
        }
    }
}

object HorizonRenderer {

    fun draw(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState,
        backdrop: DioramaBackdrop
    ) {
        when (backdrop) {
            DioramaBackdrop.MOUNTAINS -> drawMountains(buf, palette, layout, state)
            DioramaBackdrop.VILLAGE -> drawVillage(buf, palette, layout, state)
            DioramaBackdrop.SKYLINE -> drawSkyline(buf, palette, layout, state)
        }
    }

    private fun buildMountainProfile(
        w: Int,
        anchors: List<Pair<Int, Int>>,
        seed: Double
    ): IntArray {
        val h = IntArray(w)
        var seg = 0
        for (x in 0 until w) {
            while (seg < anchors.lastIndex - 1 && x > anchors[seg + 1].first) {
                seg++
            }
            val (x0, y0) = anchors[seg]
            val (x1, y1) = anchors[seg + 1]
            val span = (x1 - x0).coerceAtLeast(1)
            val t = ((x - x0).toFloat() / span).coerceIn(0f, 1f)
            val base = y0 + (y1 - y0) * t
            // Subtle multi-frequency crag serration kept restrained near vertex joints
            val env = sin(t * kotlin.math.PI).toFloat().coerceAtLeast(0.18f)
            val crag = (
                sin(x * 0.13 + seed) * 2.1 +
                    sin(x * 0.31 + seed * 1.9) * 1.1 +
                    sin(x * 0.67 + seed * 0.7) * 0.55
                ) * env
            h[x] = (base + crag).roundToInt().coerceAtLeast(8)
        }
        return h
    }

    private fun drawMountainRange(
        buf: PixelBuffer,
        w: Int,
        g: Int,
        heights: IntArray,
        rockLit: Int,
        rockMid: Int,
        rockShade: Int,
        snowLit: Int,
        snowShade: Int,
        snowBaseAlt: Double,
        seed: Double,
        snowSparse: Boolean
    ) {
        for (x in 0 until w) {
            val colH = heights[x]
            val topY = g - colH
            val xL = (x - 2).coerceAtLeast(0)
            val xR = (x + 2).coerceAtMost(w - 1)
            val dh = heights[xR] - heights[xL]
            val dhWide = heights[(x + 5).coerceAtMost(w - 1)] - heights[(x - 5).coerceAtLeast(0)]

            // Sunlit left faces (dh < 0) vs shaded right faces (dh > 0)
            val isLitFace = dh < -1 || (dh in -1..1 && dhWide < 0)
            val baseRock = when {
                isLitFace -> rockLit
                dh > 2 || dhWide > 4 -> rockShade
                else -> rockMid
            }

            // Gully-following snowline height (no flat horizontal bands)
            val snowLineAlt = snowBaseAlt +
                sin(x * 0.075 + seed * 0.4) * 9.0 +
                sin(x * 0.19 + seed * 1.3) * 5.0

            val slopeSign = if (isLitFace) 1.0 else -1.0
            for (y in topY until g) {
                val dy = y - topY
                val alt = g - y
                // Coordinate flowing diagonally down-slope away from the crest
                val diag = x + slopeSign * dy * 0.55
                val gully = sin(diag * 0.095 + seed) * 6.5 + sin(diag * 0.21 + seed * 2.1) * 3.0
                val rib = sin(diag * 0.14 + seed * 1.7) + 0.5 * sin(diag * 0.29 - dy * 0.035)

                val altThreshold = snowLineAlt - gully
                val isCrestSnow = dy <= 1 && alt > snowLineAlt - 12.0 && !snowSparse
                val inSnowField = if (snowSparse) {
                    alt >= altThreshold + 3.0 && gully > 1.2
                } else {
                    alt >= altThreshold && !(rib > 1.12 && alt < snowLineAlt + 12.0 && dy > 2)
                }

                val col = when {
                    isCrestSnow || inSnowField -> {
                        // Subtle shadow tongues in deep couloirs on sunlit snow, bright edge on ribs
                        val shadedCouloir = !isLitFace || (rib < -0.95 && dy > 3)
                        if (shadedCouloir) snowShade else snowLit
                    }
                    isLitFace && rib > 0.72 -> PixelBuffer.blendColor(baseRock, snowShade, 0.12f)
                    isLitFace && rib < -0.78 -> rockMid
                    !isLitFace && rib > 0.85 -> rockMid
                    !isLitFace && rib < -0.72 -> PixelBuffer.blendColor(rockShade, 0xFF101824.toInt(), 0.16f)
                    else -> baseRock
                }
                buf.setPixel(x, y, col)
            }
        }
    }

    private fun drawMountains(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val w = layout.width
        val g = layout.groundY
        val isDayWorkshop = palette.id == WeatherPalettes.WORKSHOP_DAY.id && !state.isNight
        val farBase = palette.colorAt(WeatherPalettes.HORIZON_FAR)
        val skyHaze = palette.colorAt(WeatherPalettes.SKY_3)
        val cloudLt = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
        val cloudDk = palette.colorAt(WeatherPalettes.CLOUD_DARK)
        val structDk = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val rawSnow = palette.colorAt(WeatherPalettes.SNOW)
        val pine = palette.colorAt(WeatherPalettes.NATURE_DARK)

        val golden = isDayWorkshop &&
            (state.sunFrac < 0.16f || state.sunFrac > 0.84f) &&
            state.cloudPct < 70

        // Far range: pushed back with aerial perspective toward SKY_3 in daytime
        val farMid = if (isDayWorkshop) PixelBuffer.blendColor(farBase, skyHaze, 0.34f) else farBase
        val farLit = PixelBuffer.blendColor(farMid, cloudLt, if (isDayWorkshop) 0.24f else 0.16f)
        val farShade = PixelBuffer.blendColor(farMid, structDk, if (isDayWorkshop) 0.26f else 0.34f)

        val baseSnowLit = if (golden) PixelBuffer.blendColor(rawSnow, 0xFFFFB88C.toInt(), 0.36f) else rawSnow
        val baseSnowShade = PixelBuffer.blendColor(cloudDk, rawSnow, 0.38f)
        val farSnowLit = if (isDayWorkshop) PixelBuffer.blendColor(baseSnowLit, skyHaze, 0.16f) else baseSnowLit
        val farSnowShade = if (isDayWorkshop) PixelBuffer.blendColor(baseSnowShade, skyHaze, 0.24f) else baseSnowShade

        // Mid range: darker, craggier rock ridges overlapping the far saddles
        val midMid = PixelBuffer.blendColor(farBase, structDk, 0.24f)
        val midLit = PixelBuffer.blendColor(midMid, cloudLt, 0.18f)
        val midShade = PixelBuffer.blendColor(midMid, structDk, 0.44f)

        // Asymmetric alpine skyline vertices (peaks, shoulders, crags, wide passes)
        val farAnchors = listOf(
            0 to 40, 28 to 52, 62 to 42, 98 to 72, 118 to 60,
            148 to 86, 168 to 74, 192 to 54, 224 to 38, 256 to 52,
            282 to 45, 316 to 76, 342 to 68, 366 to 92, 390 to 72,
            414 to 80, 438 to 56, 468 to 36, 506 to 62, 528 to 54,
            554 to 75, 586 to 48, 616 to 56, 640 to 38
        )
        val midAnchors = listOf(
            0 to 26, 38 to 44, 66 to 34, 92 to 27, 124 to 37,
            168 to 24, 206 to 48, 228 to 59, 254 to 42, 288 to 30,
            324 to 24, 362 to 33, 398 to 26, 444 to 50, 472 to 62,
            498 to 44, 536 to 28, 574 to 38, 608 to 52, 640 to 32
        )

        val farScale = w / 640f
        val farPts = farAnchors.map { (x, y) -> (x * farScale).roundToInt() to y }
        val midPts = midAnchors.map { (x, y) -> (x * farScale).roundToInt() to y }

        val farH = buildMountainProfile(w, farPts, seed = 0.6)
        val midH = buildMountainProfile(w, midPts, seed = 2.4)

        // Draw far snow-capped massif first
        drawMountainRange(
            buf = buf, w = w, g = g, heights = farH,
            rockLit = farLit, rockMid = farMid, rockShade = farShade,
            snowLit = farSnowLit, snowShade = farSnowShade,
            snowBaseAlt = 55.0, seed = 0.9, snowSparse = false
        )

        // Draw closer dark rocky ridge offset into the far saddles
        drawMountainRange(
            buf = buf, w = w, g = g, heights = midH,
            rockLit = midLit, rockMid = midMid, rockShade = midShade,
            snowLit = baseSnowLit, snowShade = baseSnowShade,
            snowBaseAlt = 46.0, seed = 2.7, snowSparse = true
        )

        // Low dark pine-foothill silhouette grounding the alpine range
        for (x in 0 until w) {
            val trees = 13 + (sin(x * 0.065 + 0.8) * 3.0 + sin(x * 0.19) * 2.0 + sin(x * 0.52) * 1.1).roundToInt()
            buf.fillRect(x, g - trees, 1, trees, pine)
        }
    }

    private data class HillColors(
        val farFill: Int,
        val farRim: Int,
        val midBase: Int,
        val midRim: Int
    )

    private fun resolveHillColors(palette: WeatherPalette, state: SceneState): HillColors {
        val isDayWorkshop = palette.id == WeatherPalettes.WORKSHOP_DAY.id && !state.isNight
        val golden = isDayWorkshop &&
            (state.sunFrac < 0.16f || state.sunFrac > 0.84f) &&
            state.cloudPct < 70
        val snowy = state.snowCover > 0.1f
        val far = palette.colorAt(WeatherPalettes.HORIZON_FAR)
        val sky3 = palette.colorAt(WeatherPalettes.SKY_3)
        val nDk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val nMd = palette.colorAt(WeatherPalettes.NATURE_MID)
        val nLt = palette.colorAt(WeatherPalettes.NATURE_LIGHT)
        val snow = palette.colorAt(WeatherPalettes.SNOW)

        if (!isDayWorkshop) {
            val farFill = PixelBuffer.blendColor(far, nDk, 0.35f)
            val midBase = PixelBuffer.blendColor(far, nDk, 0.55f)
            return HillColors(
                farFill = farFill,
                farRim = if (snowy) snow else PixelBuffer.blendColor(farFill, nMd, 0.25f),
                midBase = midBase,
                midRim = if (snowy) snow else PixelBuffer.blendColor(midBase, nMd, 0.35f)
            )
        }

        val farGreen = PixelBuffer.blendColor(nDk, nMd, 0.55f)
        val farFill = PixelBuffer.blendColor(farGreen, sky3, 0.44f)
        val farRimBase = PixelBuffer.blendColor(nLt, sky3, 0.52f)
        val farRim = when {
            snowy -> PixelBuffer.blendColor(snow, sky3, 0.25f)
            golden -> PixelBuffer.blendColor(farRimBase, 0xFFE8B46E.toInt(), 0.32f)
            else -> farRimBase
        }

        val seasonBase = when {
            state.month in 10..11 -> PixelBuffer.blendColor(nMd, 0xFF8C7B42.toInt(), 0.34f)
            state.month == 12 || state.month in 1..2 -> PixelBuffer.blendColor(nMd, nDk, 0.40f)
            else -> PixelBuffer.blendColor(nMd, nDk, 0.25f)
        }
        val midBase = PixelBuffer.blendColor(seasonBase, sky3, 0.14f)
        val midLit = PixelBuffer.blendColor(midBase, nLt, if (state.month in 10..11) 0.16f else 0.22f)
        val midRim = when {
            snowy -> snow
            golden -> PixelBuffer.blendColor(midLit, 0xFFE8B46E.toInt(), 0.38f)
            else -> PixelBuffer.blendColor(midLit, nLt, 0.28f)
        }
        return HillColors(
            farFill = farFill,
            farRim = farRim,
            midBase = midBase,
            midRim = midRim
        )
    }

    private data class Cottage(val x: Int, val w: Int, val h: Int, val roofH: Int, val chimney: Boolean)

    private fun drawVillage(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val w = layout.width
        val g = layout.groundY
        val isDayWorkshop = palette.id == WeatherPalettes.WORKSHOP_DAY.id && !state.isNight
        val snowy = state.snowCover > 0.1f
        val sky3 = palette.colorAt(WeatherPalettes.SKY_3)
        val far = palette.colorAt(WeatherPalettes.HORIZON_FAR)
        val nDk = palette.colorAt(WeatherPalettes.NATURE_DARK)
        val nMd = palette.colorAt(WeatherPalettes.NATURE_MID)
        val snow = palette.colorAt(WeatherPalettes.SNOW)
        val hc = resolveHillColors(palette, state)

        val wallLit = if (isDayWorkshop) {
            PixelBuffer.blendColor(0xFFDAD0C0.toInt(), sky3, 0.16f)
        } else {
            PixelBuffer.blendColor(far, palette.colorAt(WeatherPalettes.STRUCT_MID), 0.38f)
        }
        val wallShade = if (isDayWorkshop) {
            PixelBuffer.blendColor(0xFFB5ABA0.toInt(), sky3, 0.20f)
        } else {
            PixelBuffer.blendColor(far, palette.colorAt(WeatherPalettes.STRUCT_DARK), 0.42f)
        }
        val roofLit = if (isDayWorkshop) {
            PixelBuffer.blendColor(0xFFAE5B45.toInt(), sky3, 0.14f)
        } else {
            PixelBuffer.blendColor(far, palette.colorAt(WeatherPalettes.STRUCT_DARK), 0.58f)
        }
        val roofShade = if (isDayWorkshop) {
            PixelBuffer.blendColor(0xFF823F31.toInt(), sky3, 0.18f)
        } else {
            PixelBuffer.blendColor(far, palette.colorAt(WeatherPalettes.STRUCT_DARK), 0.68f)
        }
        val spireLit = if (isDayWorkshop) {
            PixelBuffer.blendColor(0xFF5D6C7C.toInt(), sky3, 0.18f)
        } else {
            roofLit
        }
        val spireShade = if (isDayWorkshop) {
            PixelBuffer.blendColor(0xFF43505F.toInt(), sky3, 0.22f)
        } else {
            roofShade
        }
        val lit = palette.colorAt(WeatherPalettes.GLOW_CORE)
        val litEdge = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val winDim = if (isDayWorkshop) {
            PixelBuffer.blendColor(0xFF4A586B.toInt(), sky3, 0.18f)
        } else {
            palette.colorAt(WeatherPalettes.STRUCT_DARK)
        }
        val warmLit = state.isNight || state.sunFrac < 0.12f || state.sunFrac > 0.88f || state.precipKind == PrecipKind.STORM

        // Two-depth green valley backdrop hills (replaces flat grey HORIZON_FAR)
        for (x in 0 until w) {
            val farHill = (48 + sin(x * 0.007 + 0.5) * 6.0 + sin(x * 0.015 + 1.8) * 3.0).roundToInt()
            buf.fillRect(x, g - farHill, 1, farHill, hc.farFill)
            if (snowy) buf.fillRect(x, g - farHill, 1, 2, hc.farRim)

            val midHill = (30 + sin(x * 0.009 + 2.2) * 6.0 + sin(x * 0.021) * 3.0).roundToInt()
            buf.fillRect(x, g - midHill, 1, midHill, hc.midBase)
            buf.fillRect(x, g - midHill, 1, if (snowy) 3 else 1, hc.midRim)
        }

        // Distant church with taller stone tower, slate spire, and cross around x=345
        val cx = 345
        // Nave
        buf.fillRect(cx - 24, g - 25, 16, 25, wallLit)
        buf.fillRect(cx - 26, g - 28, 18, 4, roofLit)
        if (snowy) buf.fillRect(cx - 26, g - 29, 18, 1, snow)
        // Tower (left-lit / right-shaded)
        buf.fillRect(cx - 8, g - 42, 9, 42, wallLit)
        buf.fillRect(cx + 1, g - 42, 7, 42, wallShade)
        buf.fillRect(cx - 9, g - 43, 18, 2, roofShade)
        // Pointed slate spire (22px tall -> g-64)
        for (row in 0 until 22) {
            val hw = (((22 - row) / 22f) * 8f).roundToInt().coerceAtLeast(1)
            buf.fillRect(cx - hw, g - 43 - row, hw, 1, spireLit)
            buf.fillRect(cx, g - 43 - row, hw, 1, spireShade)
            if (snowy && row % 2 == 0) buf.setPixel(cx - hw, g - 43 - row, snow)
        }
        // Tiny 3px spire cross
        buf.fillRect(cx, g - 68, 1, 4, spireShade)
        buf.fillRect(cx - 1, g - 67, 3, 1, spireShade)
        // Warm arched tower window
        if (warmLit) {
            buf.fillRect(cx - 2, g - 35, 4, 6, litEdge)
            buf.fillRect(cx - 1, g - 34, 2, 4, lit)
        } else {
            buf.fillRect(cx - 2, g - 35, 4, 6, winDim)
            buf.setPixel(cx - 1, g - 36, winDim)
            buf.setPixel(cx, g - 36, winDim)
        }

        // Small village tree clusters & cypresses tucked behind cottages
        val villageTrees = listOf(22, 92, 118, 166, 204, 274, 310, 374, 444, 484, 566, 616)
        for ((ti, tx) in villageTrees.withIndex()) {
            if (ti % 3 == 0) {
                // Slender cypress
                buf.fillRect(tx - 1, g - 24, 3, 16, nDk)
                buf.fillRect(tx - 1, g - 24, 1, 14, nMd)
                buf.setPixel(tx, g - 26, nDk)
            } else {
                buf.fillCircle(tx, g - 16, 5, nDk)
                buf.fillCircle(tx - 1, g - 18, 3, nMd)
            }
        }

        // Clustered European pitched-roof cottages (elevated cleanly above 15px fence / 12px guardrail)
        val cottages = listOf(
            Cottage(36, 22, 20, 9, true),
            Cottage(64, 18, 18, 8, false),
            Cottage(132, 24, 22, 10, true),
            Cottage(214, 20, 19, 8, false),
            Cottage(242, 24, 23, 10, true),
            Cottage(284, 18, 18, 8, false),
            Cottage(382, 22, 21, 9, true),
            Cottage(414, 20, 19, 8, false),
            Cottage(498, 24, 21, 9, true),
            Cottage(532, 20, 18, 8, false),
            Cottage(588, 22, 20, 9, false)
        )
        for (c in cottages) {
            val top = g - c.h
            val splitW = (c.w * 2) / 3
            buf.fillRect(c.x, top, splitW, c.h, wallLit)
            buf.fillRect(c.x + splitW, top, c.w - splitW, c.h, wallShade)
            // Subtle eave shadow
            buf.fillRect(c.x, top, c.w, 1, roofShade)
            // Pitched terracotta gable roof (left-lit / right-shaded)
            for (r in 0 until c.roofH) {
                val inset = (r * (c.w / 2 + 1)) / c.roofH
                val rx = (c.x - 2 + inset).coerceAtLeast(0)
                val rw = (c.w + 4 - inset * 2).coerceAtLeast(2)
                val halfRw = (rw + 1) / 2
                buf.fillRect(rx, top - r, halfRw, 1, roofLit)
                if (rw > halfRw) buf.fillRect(rx + halfRw, top - r, rw - halfRw, 1, roofShade)
                if (snowy && r >= c.roofH - 2) {
                    buf.fillRect(rx, top - r - 1, rw, 1, snow)
                }
            }
            if (c.chimney) {
                val chx = c.x + c.w - 6
                val chy = top - c.roofH - 2
                buf.fillRect(chx, chy, 3, 5, roofShade)
                buf.fillRect(chx, chy, 1, 5, roofLit)
                if (state.tempC < 12f) {
                    val puffCol = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
                    val ph = (state.animTimeSec * 0.45f + c.x * 0.03f) % 1f
                    val px = chx + 1 + (ph * state.windX * 0.25f).roundToInt()
                    val py = chy - 2 - (ph * 10f).roundToInt()
                    buf.blendRect(px, py, 2, 2, puffCol, (1f - ph) * 0.32f)
                }
            }
            // Crisp cottage windows
            val wy = top + 5
            val wCol = if (warmLit) litEdge else winDim
            var wx = c.x + 3
            while (wx < c.x + c.w - 4) {
                buf.fillRect(wx, wy, 3, 3, wCol)
                if (warmLit) buf.setPixel(wx + 1, wy + 1, lit)
                wx += 6
            }
        }

        // Low hedgerow at base so cottages tuck cleanly behind the foreground fence/parapet
        for (x in 0 until w) {
            val h = 7 + (sin(x * 0.09 + 0.5) * 2.5 + sin(x * 0.23) * 1.5).roundToInt()
            buf.fillRect(x, g - h, 1, h, nDk)
        }
    }

    private fun drawSkyline(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        state: SceneState
    ) {
        val isDayWorkshop = palette.id == WeatherPalettes.WORKSHOP_DAY.id && !state.isNight
        val golden = isDayWorkshop &&
            (state.sunFrac < 0.16f || state.sunFrac > 0.84f) &&
            state.cloudPct < 70
        val sky3 = palette.colorAt(WeatherPalettes.SKY_3)
        val cloudLt = palette.colorAt(WeatherPalettes.CLOUD_LIGHT)
        val structDk = palette.colorAt(WeatherPalettes.STRUCT_DARK)
        val waterHi = palette.colorAt(WeatherPalettes.WATER_HI)
        val far = palette.colorAt(WeatherPalettes.HORIZON_FAR)
        val midFallback = PixelBuffer.blendColor(far, structDk, 0.45f)
        val win = palette.colorAt(WeatherPalettes.STRUCT_MID)
        val lit = palette.colorAt(WeatherPalettes.GLOW_EDGE)
        val g = layout.groundY
        val duskOrNight = state.isNight || state.sunFrac < 0.10f || state.sunFrac > 0.90f

        val farTowerBase = if (isDayWorkshop) PixelBuffer.blendColor(0xFF6A82A2.toInt(), sky3, 0.40f) else far
        val farTowerEdge = if (isDayWorkshop) {
            val baseEdge = PixelBuffer.blendColor(farTowerBase, cloudLt, 0.36f)
            if (golden) PixelBuffer.blendColor(baseEdge, 0xFFE8B46E.toInt(), 0.34f) else baseEdge
        } else {
            far
        }
        val farBand = if (isDayWorkshop) PixelBuffer.blendColor(farTowerBase, sky3, 0.18f) else far

        // Far background tower silhouettes with sunlit edges & faint floor bands
        var bx = 12
        var bi = 0
        while (bx < layout.width) {
            val bw = 34 + (bi * 19) % 26
            val tw = bw - 3
            val bh = 36 + (bi * 29) % 58
            val top = g - bh
            buf.fillRect(bx, top, tw, bh, farTowerBase)
            if (isDayWorkshop) {
                buf.fillRect(bx, top, 2, bh, farTowerEdge)
                var fy = top + 6
                while (fy < g - 6) {
                    buf.fillRect(bx + 3, fy, (tw - 5).coerceAtLeast(1), 1, farBand)
                    fy += 7
                }
            }
            if (bi == 2) {
                val mx = bx + bw / 2
                buf.fillRect(mx, top - 24, 1, 24, farTowerBase)
                if ((state.animTimeSec * 1.1f).toInt() % 2 == 0) {
                    buf.fillRect(mx - 1, top - 25, 3, 3, palette.colorAt(WeatherPalettes.ALERT))
                }
            }
            bx += bw + 14
            bi++
        }

        val dayFacades = intArrayOf(
            PixelBuffer.blendColor(0xFF8E96A4.toInt(), sky3, 0.22f), // concrete/steel
            PixelBuffer.blendColor(0xFF94837A.toInt(), sky3, 0.22f), // warm brick-taupe
            PixelBuffer.blendColor(0xFF66809E.toInt(), sky3, 0.22f)  // blue-glass tower
        )

        // Closer mid skyline with varied silhouettes, architectural facade tones & window grids
        var x = 0
        var idx = 0
        while (x < layout.width) {
            val bw = 28 + (idx * 17) % 24
            val tw = bw - 2
            val bh = 26 + (idx * 23) % 40
            val top = g - bh
            val facade = if (isDayWorkshop) dayFacades[idx % dayFacades.size] else midFallback
            val edgeLit = if (isDayWorkshop) {
                val baseEdge = PixelBuffer.blendColor(facade, cloudLt, 0.34f)
                if (golden) PixelBuffer.blendColor(baseEdge, 0xFFE8B46E.toInt(), 0.30f) else baseEdge
            } else {
                facade
            }
            val rightReturn = if (isDayWorkshop) PixelBuffer.blendColor(facade, structDk, 0.28f) else facade
            val parapetRim = if (isDayWorkshop) PixelBuffer.blendColor(facade, cloudLt, 0.46f) else facade

            buf.fillRect(x, top, tw, bh, facade)
            if (isDayWorkshop) {
                buf.fillRect(x, top, 3, bh, edgeLit)
                buf.fillRect(x + tw - 2, top, 2, bh, rightReturn)
                buf.fillRect(x, top, tw, 1, parapetRim)
            }

            // Stepped setback crown on every 3rd building, mechanical penthouse on odd mid-size roofs
            if (idx % 3 == 0 && tw >= 22) {
                val cw = tw - 10
                val cx = x + 5
                buf.fillRect(cx, top - 8, cw, 8, facade)
                if (isDayWorkshop) {
                    buf.fillRect(cx, top - 8, 2, 8, edgeLit)
                    buf.fillRect(cx + cw - 2, top - 8, 2, 8, rightReturn)
                    buf.fillRect(cx, top - 8, cw, 1, parapetRim)
                }
            } else if (idx != 9 && idx % 4 == 1 && tw >= 24) {
                val px = x + tw / 2 - 4
                buf.fillRect(px, top - 5, 8, 5, rightReturn)
                if (isDayWorkshop) buf.fillRect(px, top - 5, 8, 1, parapetRim)
            }

            // Rooftop water tower
            if (idx == 9) {
                val wx = x + 6
                val wy = top - 16
                buf.fillRect(wx + 2, wy + 10, 2, 6, rightReturn)
                buf.fillRect(wx + 12, wy + 10, 2, 6, rightReturn)
                buf.fillRect(wx, wy + 2, 16, 8, facade)
                if (isDayWorkshop) buf.fillRect(wx, wy + 2, 3, 8, edgeLit)
                buf.fillRect(wx + 3, wy - 2, 10, 4, rightReturn)
            }

            if (duskOrNight && idx % 2 == 0) {
                var wy = top + 6
                while (wy < g - 8) {
                    var wx = x + 4
                    while (wx < x + bw - 8) {
                        if ((wx + wy + idx) % 5 == 0) buf.fillRect(wx, wy, 2, 2, lit)
                        else if ((wx + wy) % 3 == 0) buf.fillRect(wx, wy, 2, 2, win)
                        wx += 6
                    }
                    wy += 8
                }
            } else if (isDayWorkshop) {
                val paneGlint = PixelBuffer.blendColor(facade, waterHi, 0.34f)
                val paneShade = PixelBuffer.blendColor(facade, structDk, 0.25f)
                var wy = top + 5
                while (wy < g - 10) {
                    var wx = x + 5
                    while (wx < x + tw - 5) {
                        val pCol = if ((wx + wy + idx) % 3 == 0) paneGlint else paneShade
                        buf.fillRect(wx, wy, 2, 2, pCol)
                        wx += 5
                    }
                    wy += 6
                }
            }
            x += bw
            idx++
        }
    }
}
