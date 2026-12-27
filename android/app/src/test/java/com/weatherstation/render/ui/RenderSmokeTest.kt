package com.weatherstation.render.ui

import com.weatherstation.core.DemoWeatherFactory
import com.weatherstation.core.HistoryWindow
import com.weatherstation.render.PixelBuffer
import com.weatherstation.render.WeatherPalettes
import com.weatherstation.render.diorama.DioramaRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderSmokeTest {
    @Test
    fun `split and rich detail views render across all palettes, heights, and windows`() {
        val split = SplitViewRenderer()
        val detail = DetailViewRenderer()
        val snap = DemoWeatherFactory.snapshot()
        val heights = listOf(360, 400, 480)

        for (h in heights) {
            val buf = PixelBuffer(640, h)
            for (palette in WeatherPalettes.ALL) {
                for (scene in DioramaRegistry.ALL) {
                    split.render(buf, palette, scene, snap, animTimeSec = 2.0f)
                    split.render(buf, palette, scene, snap, animTimeSec = 19.5f)
                    split.render(buf, palette, scene, snap, animTimeSec = 24.0f)
                    assertTrue(buf.getPixel(10, h - 10) != 0)
                }
                for (win in HistoryWindow.values()) {
                    detail.render(buf, palette, snap, win, DemoWeatherFactory.history(win), pinned = win == HistoryWindow.D30)
                    assertTrue(buf.getPixel(10, 10) != 0)
                }
            }
        }
    }
}
