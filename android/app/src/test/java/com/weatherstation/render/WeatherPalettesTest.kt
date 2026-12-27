package com.weatherstation.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherPalettesTest {
    @Test
    fun `all palettes have exact slot count and opaque non-transparent slots`() {
        assertEquals(4, WeatherPalettes.ALL.size)
        for (p in WeatherPalettes.ALL) {
            assertEquals("Palette ${p.id} slot count", WeatherPalettes.SLOT_COUNT, p.colors.size)
            assertEquals(0, p.colorAt(WeatherPalettes.TRANSPARENT))
            for (slot in 1 until WeatherPalettes.SLOT_COUNT) {
                assertNotEquals("Slot $slot in ${p.id} must be opaque", 0, p.colorAt(slot) ushr 24)
            }
        }
    }

    @Test
    fun `tempSegColors returns distinct thermal bands on day and stays palette-pure on night themes`() {
        val sampleTemps = listOf(-4.0, 5.0, 12.0, 20.0, 26.0, 34.0)
        val dayCores = sampleTemps.map { BitmapFonts.tempSegColors(WeatherPalettes.WORKSHOP_DAY, it).core }.toSet()
        assertEquals("Expected 6 distinct thermal bands on WORKSHOP_DAY", 6, dayCores.size)

        for (p in WeatherPalettes.ALL.filter { it.id != WeatherPalettes.WORKSHOP_DAY.id }) {
            val allowed = p.colors.toSet()
            for (t in sampleTemps) {
                val sc = BitmapFonts.tempSegColors(p, t)
                assertTrue("Night/phosphor palette ${p.id} must stay palette-pure at $t", sc.outline in allowed)
                assertTrue("Night/phosphor palette ${p.id} must stay palette-pure at $t", sc.edge in allowed)
                assertTrue("Night/phosphor palette ${p.id} must stay palette-pure at $t", sc.core in allowed)
                assertTrue("Night/phosphor palette ${p.id} must stay palette-pure at $t", sc.hi in allowed)
            }
        }
    }
}
