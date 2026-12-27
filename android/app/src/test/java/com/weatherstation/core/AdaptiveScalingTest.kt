package com.weatherstation.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveScalingTest {
    @Test
    fun `16x10 and 16x9 and 4x3 tablets scale cleanly with integer multipliers`() {
        val tab1280 = AdaptiveScaling.computeViewport(1280, 800)
        assertEquals(2, tab1280.scale)
        assertEquals(640, tab1280.virtualWidth)
        assertEquals(400, tab1280.virtualHeight)
        assertEquals(0, tab1280.dstLeft)
        assertEquals(0, tab1280.dstTop)

        val tab1920x1200 = AdaptiveScaling.computeViewport(1920, 1200)
        assertEquals(3, tab1920x1200.scale)
        assertEquals(400, tab1920x1200.virtualHeight)

        val tab2560 = AdaptiveScaling.computeViewport(2560, 1600)
        assertEquals(4, tab2560.scale)
        assertEquals(400, tab2560.virtualHeight)

        val tab4x3 = AdaptiveScaling.computeViewport(2048, 1536)
        assertEquals(3, tab4x3.scale)
        assertEquals(480, tab4x3.virtualHeight)
        assertEquals(64, tab4x3.dstLeft)

        val tab1080 = AdaptiveScaling.computeViewport(1920, 1080)
        assertEquals(3, tab1080.scale)
        assertEquals(360, tab1080.virtualHeight)
    }

    @Test
    fun `small 1024x600 fallback clamps safely to scale 1`() {
        val small = AdaptiveScaling.computeViewport(1024, 600)
        assertEquals(1, small.scale)
        assertEquals(640, small.virtualWidth)
        assertEquals(480, small.virtualHeight)
    }
}
