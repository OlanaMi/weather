package com.weatherstation.render.diorama

import com.weatherstation.core.PrecipKind
import com.weatherstation.core.WeatherSnapshot
import com.weatherstation.render.BitmapFonts
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalette
import com.weatherstation.render.WeatherPalettes
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Orchestrates the fixed 10-step diorama render pipeline with layout caching and hard viewport clipping.
 */
class DioramaCompositor(private val viewBearingDeg: Float = 0f) {

    private var cachedSceneId: String = ""
    private var cachedW: Int = -1
    private var cachedH: Int = -1
    private var cachedLayout: DioramaLayout? = null
    private val litColors = IntArray(WeatherPalettes.SLOT_COUNT)
    private val actorDirector = DioramaActorDirector()

    private fun illuminatePalette(palette: WeatherPalette, state: SceneState): WeatherPalette {
        if (palette.id != WeatherPalettes.WORKSHOP_DAY.id || state.isNight) return palette
        val elev = (0.55f + 0.45f * sin(state.sunFrac.coerceIn(0f, 1f) * PI).toFloat()).coerceIn(0.45f, 1f)
        val cloudFactor = if (state.precipKind == PrecipKind.STORM) 0.52f else (1f - (state.cloudPct / 100f) * 0.26f)
        val daylight = (elev * cloudFactor).coerceIn(0f, 1f)

        System.arraycopy(palette.colors, 0, litColors, 0, WeatherPalettes.SLOT_COUNT)
        fun lift(slot: Int, dayHex: Int) {
            litColors[slot] = PixelBuffer.blendColor(palette.colors[slot], dayHex, daylight)
        }
        lift(WeatherPalettes.HORIZON_FAR, 0xFF5E738E.toInt())
        lift(WeatherPalettes.CLOUD_DARK, 0xFF8FA0B4.toInt())
        lift(WeatherPalettes.CLOUD_LIGHT, 0xFFDCE6F0.toInt())
        lift(WeatherPalettes.STRUCT_DARK, 0xFF535E73.toInt())
        lift(WeatherPalettes.STRUCT_MID, 0xFF76839B.toInt())
        lift(WeatherPalettes.STRUCT_LIGHT, 0xFFA8B5CA.toInt())
        lift(WeatherPalettes.NATURE_DARK, 0xFF2F5E3F.toInt())
        lift(WeatherPalettes.NATURE_MID, 0xFF4E8C5B.toInt())
        lift(WeatherPalettes.NATURE_LIGHT, 0xFF8ED48A.toInt())
        lift(WeatherPalettes.TERRAIN_DARK, 0xFF495264.toInt())
        lift(WeatherPalettes.TERRAIN_LIGHT, 0xFF6E798E.toInt())
        lift(WeatherPalettes.WATER, 0xFF5ABAE0.toInt())
        lift(WeatherPalettes.WATER_HI, 0xFFD4F2FC.toInt())

        if ((state.sunFrac < 0.14f || state.sunFrac > 0.86f) && state.cloudPct < 70) {
            val gold = 0xFFE89E68.toInt()
            litColors[WeatherPalettes.CLOUD_LIGHT] = PixelBuffer.blendColor(litColors[WeatherPalettes.CLOUD_LIGHT], gold, 0.26f)
            litColors[WeatherPalettes.STRUCT_LIGHT] = PixelBuffer.blendColor(litColors[WeatherPalettes.STRUCT_LIGHT], gold, 0.26f)
            litColors[WeatherPalettes.HORIZON_FAR] = PixelBuffer.blendColor(litColors[WeatherPalettes.HORIZON_FAR], gold, 0.26f)
        }
        return WeatherPalette(palette.id, palette.displayName, litColors)
    }

    fun layoutFor(scene: DioramaScene, width: Int, height: Int): DioramaLayout {
        val cur = cachedLayout
        if (cur != null && cachedSceneId == scene.id && cachedW == width && cachedH == height) {
            return cur
        }
        val built = scene.createLayout(width, height)
        cachedSceneId = scene.id
        cachedW = width
        cachedH = height
        cachedLayout = built
        return built
    }

    fun buildSceneState(snap: WeatherSnapshot, animTimeSec: Float): SceneState {
        // Project wind direction onto screen X axis so clouds, rain slant, and foliage sway agree.
        val rad = ((snap.windDeg - viewBearingDeg) * PI) / 180.0
        val dirSign = cos(rad - PI / 2.0).toFloat()
        val windX = (snap.windKmh.toFloat() * 1.6f * (if (dirSign >= 0f) 1f else -1f)).coerceIn(-90f, 90f)
        val flash = if (snap.precipKind == PrecipKind.STORM) {
            val slot = (animTimeSec * 20f).toInt() % 110
            if (slot in 0..2) 1.0f else if (slot in 3..5) 0.4f else 0f
        } else 0f
        return SceneState(
            animTimeSec = animTimeSec,
            windX = windX,
            windKmh = snap.windKmh.toFloat(),
            precipKind = snap.precipKind,
            precipIntensity = snap.precipIntensity,
            sunFrac = snap.sunFrac,
            isNight = snap.isNight,
            moonPhase = snap.moonPhase,
            cloudPct = snap.cloudPct,
            fogDensity = if (snap.isFoggy) 0.8f else 0f,
            flashIntensity = flash,
            snowCover = snap.snowCover,
            probeLive = snap.primarySource == "probe" && !snap.staleOverride,
            stale = snap.staleOverride,
            tempC = snap.tempC.toFloat(),
            gustKmh = snap.gustKmh.toFloat(),
            windDeg = snap.windDeg,
            month = snap.localMonth
        )
    }

    fun render(
        buf: PixelBuffer,
        palette: WeatherPalette,
        scene: DioramaScene,
        snap: WeatherSnapshot,
        height: Int,
        animTimeSec: Float,
        backdrop: DioramaBackdrop? = null
    ) {
        val layout = layoutFor(scene, buf.width, height)
        val state = buildSceneState(snap, animTimeSec)
        val litPalette = illuminatePalette(palette, state)

        buf.setClip(0, 0, layout.width, layout.height)
        try {
            // 1. Sky & celestials
            AtmosphereRenderer.drawSkyAndCelestials(buf, litPalette, layout, state)
            // 2. Back clouds
            AtmosphereRenderer.drawBackClouds(buf, litPalette, layout, state)
            // 3. Horizon backdrop (daily midnight rotation unless explicitly overridden)
            HorizonRenderer.draw(
                buf,
                litPalette,
                layout,
                state,
                backdrop ?: DioramaBackdrop.forLocalDay(snap.todayLabel, snap.generatedTsUtc)
            )
            // 4. Back precipitation layer
            AtmosphereRenderer.drawBackParticles(buf, litPalette, layout, state)
            // 5. Primary midground
            scene.drawMidground(buf, litPalette, layout, state)
            // 6. Shared station hardware props
            InstrumentProps.draw(buf, litPalette, layout, state)
            // 7. Shared reactive actors & cross-entity interactions
            actorDirector.draw(buf, litPalette, layout, state)
            // 8. Foreground shelter/overhang mask
            scene.drawForeground(buf, litPalette, layout, state)
            // 9. Front precipitation + splashes + fog
            AtmosphereRenderer.drawFrontParticlesAndFog(buf, litPalette, layout, state, scene)
            // 10. High-contrast outlined HUD overlays (uses unshifted base palette for crisp legibility)
            drawHud(buf, palette, layout, snap)
        } finally {
            buf.resetClip()
        }
    }

    private fun drawHud(
        buf: PixelBuffer,
        palette: WeatherPalette,
        layout: DioramaLayout,
        snap: WeatherSnapshot
    ) {
        val outline = palette.colorAt(WeatherPalettes.OUTLINE)
        val text = palette.colorAt(WeatherPalettes.TEXT)
        val textDim = palette.colorAt(WeatherPalettes.TEXT_DIM)
        val hero = layout.heroHudRect

        val endX = BitmapFonts.drawHeroTemp(
            buf = buf,
            tempC = snap.tempC,
            x = hero.left,
            y = hero.top + 2,
            palette = palette,
            showUnit = true,
            segColors = BitmapFonts.tempSegColors(palette, snap.tempC)
        )

        val tLo = snap.tomMinC
        val tHi = snap.tomMaxC
        if (tLo != null && tHi != null) {
            val divX = endX + 6
            buf.fillRect(divX, hero.top + 6, 1, 30, palette.colorAt(WeatherPalettes.STRUCT_LIGHT))
            BitmapFonts.drawText(
                buf,
                snap.tomLabel ?: "TOM",
                divX + 7,
                hero.top + 7,
                textDim,
                scale = 1,
                outlineColor = outline
            )
            val rangeStr = "${tLo.roundToInt()}°..${tHi.roundToInt()}°"
            BitmapFonts.drawSegString(
                buf = buf,
                str = rangeStr,
                x = divX + 7,
                y = hero.top + 19,
                color = text,
                digitW = 7,
                digitH = 14,
                thick = 2,
                gap = 2,
                outlineColor = outline
            )
        }

        BitmapFonts.drawText(
            buf,
            "FEELS LIKE ${BitmapFonts.formatOneDecimal(snap.feelsLikeC)}°",
            hero.left,
            hero.top + 48,
            text,
            scale = 1,
            outlineColor = outline
        )

        BitmapFonts.drawText(
            buf,
            snap.conditionLabel,
            hero.left,
            hero.top + 61,
            text,
            scale = 1,
            outlineColor = outline
        )

        // Subtle unboxed source indicator tucked in bottom-right of the diorama ground/parapet.
        val badgeColor = when {
            snap.staleOverride || snap.sourceBadge.startsWith("STALE") -> palette.colorAt(WeatherPalettes.ALERT)
            snap.primarySource == "probe" -> palette.colorAt(WeatherPalettes.NATURE_LIGHT)
            else -> textDim
        }
        BitmapFonts.drawText(
            buf,
            snap.sourceBadge,
            layout.width - 8,
            layout.height - 12,
            badgeColor,
            scale = 1,
            align = BitmapFonts.Align.RIGHT,
            outlineColor = outline
        )

        // Top-right HUD: native 11x19 industrial pixel date above crisp solid-core amber HH:MM.
        val clk = layout.clockHudRect
        val dateText = snap.todayLabel ?: ""
        if (dateText.isNotEmpty()) {
            BitmapFonts.drawDisplayText(
                buf = buf,
                text = dateText,
                rightX = clk.right,
                y = clk.top + 3,
                color = text,
                hiColor = palette.colorAt(WeatherPalettes.SNOW),
                outlineColor = outline
            )
        }
        BitmapFonts.drawSegTime(
            buf = buf,
            timeStr = snap.localTime,
            rightX = clk.right,
            y = clk.top + 27,
            palette = palette,
            digitW = 10,
            digitH = 16,
            thick = 2,
            segColors = BitmapFonts.amberSegColors(palette)
        )
    }
}
