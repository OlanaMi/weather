package com.weatherstation.render.diorama

import com.weatherstation.core.DemoWeatherFactory
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalettes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DioramaContractTest {
    private val heights = listOf(224, 264, 344) // corresponding to 640x360, 640x400, 640x480 Split views

    @Test
    fun `every registered scene satisfies bounds, shelter, and render invariants`() {
        val compositor = DioramaCompositor()
        val snap = DemoWeatherFactory.snapshot()
        assertTrue(DioramaRegistry.ALL.size >= 2)

        for (scene in DioramaRegistry.ALL) {
            for (h in heights) {
                val layout = scene.createLayout(640, h)
                assertTrue("${scene.id} groundY in bounds", layout.groundY in 100 until h)
                assertTrue("${scene.id} mast in bounds", layout.mastAnchor.x in 20 until 620)
                layout.rainGaugeAnchor?.let { rg ->
                    assertTrue("${scene.id} rainGauge in bounds", rg.x in 10 until 630)
                    layout.shelterBounds?.let { sh ->
                        assertFalse("${scene.id} rainGauge must not be sheltered", sh.contains(rg.x, rg.y - 4))
                    }
                    assertTrue("${scene.id} mast and rainGauge separated", kotlin.math.abs(rg.x - layout.mastAnchor.x) >= 24)
                }
                for (x in 0 until 640 step 8) {
                    val gy = scene.groundYAt(x, layout)
                    assertTrue("${scene.id} groundYAt($x)", gy in 0..h)
                    val hit = scene.rainHitAt(x, layout)
                    assertTrue("${scene.id} rainHitAt($x)", hit.y in 0..h)
                }

                // Render across diverse weather regimes and verify compositor never writes outside diorama height.
                val regimes = listOf(
                    snap,
                    snap.copy(tempC = -4.0, weatherCode = 0, isNight = true, cloudPct = 10, windKmh = 6.0, gustKmh = 10.0),
                    snap.copy(tempC = 18.5, weatherCode = 0, isNight = true, cloudPct = 12, windKmh = 5.0, gustKmh = 8.0),
                    snap.copy(tempC = 14.0, weatherCode = 2, isNight = false, sunFrac = 0.08f, cloudPct = 40, windKmh = 26.0, gustKmh = 38.0),
                    snap.copy(tempC = 6.0, weatherCode = 95, isNight = false, sunFrac = 0.5f, cloudPct = 95, windKmh = 34.0, gustKmh = 52.0)
                )
                for ((idx, reg) in regimes.withIndex()) {
                    val buf = PixelBuffer(640, h + 136)
                    buf.clear(0x11223344)
                    val pal = if (idx == 0) WeatherPalettes.WORKSHOP_DAY else WeatherPalettes.ALL[idx % WeatherPalettes.ALL.size]
                    compositor.render(buf, pal, scene, reg, h, animTimeSec = 1.5f + idx * 12f)
                    assertTrue(
                        "${scene.id} regime $idx must not bleed past clip height $h",
                        buf.getPixel(320, h + 10) == 0x11223344
                    )
                }
            }
        }
    }
}
