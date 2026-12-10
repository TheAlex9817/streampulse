package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayPreferencesTest {

    @Test
    fun `brightness options map to window values`() {
        assertEquals(-1f, DisplayPreferences.windowBrightness(ScreenBrightness.System))
        assertEquals(0.3f, DisplayPreferences.windowBrightness(ScreenBrightness.Low))
        assertEquals(0.6f, DisplayPreferences.windowBrightness(ScreenBrightness.Medium))
        assertEquals(1f, DisplayPreferences.windowBrightness(ScreenBrightness.High))
    }

    @Test
    fun `the night overlay is warm and translucent`() {
        val argb = DisplayPreferences.nightOverlayArgb()
        val alpha = (argb shr 24) and 0xFF
        val red = (argb shr 16) and 0xFF
        val green = (argb shr 8) and 0xFF
        val blue = argb and 0xFF
        assertTrue("must be translucent", alpha in 1..0x40)
        assertTrue("must be warm", red > green && green > blue)
    }
}
