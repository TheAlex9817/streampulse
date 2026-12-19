package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    @Test
    fun `a player brightness drag starts from the current window value`() {
        assertEquals(0.7f, DisplayPreferences.playerBrightnessAfterDrag(start = 0.7f, dragFraction = 0f), 0.0001f)
    }

    @Test
    fun `the system sentinel is not a drag start`() {
        // -1 means "leave it to the system": a drag falls back to Medium.
        assertEquals(
            DisplayPreferences.windowBrightness(ScreenBrightness.Medium),
            DisplayPreferences.playerBrightnessAfterDrag(DisplayPreferences.SYSTEM_BRIGHTNESS, dragFraction = 0f),
            0.0001f,
        )
    }

    @Test
    fun `a drag is clamped to the visible range`() {
        assertEquals(1f, DisplayPreferences.playerBrightnessAfterDrag(0.5f, dragFraction = -10f), 0.0001f)
        assertEquals(DisplayPreferences.MIN_PLAYER_BRIGHTNESS, DisplayPreferences.playerBrightnessAfterDrag(0.5f, dragFraction = 10f), 0.0001f)
        // Dragging down darkens by the fraction of the screen height.
        assertEquals(0.4f, DisplayPreferences.playerBrightnessAfterDrag(0.5f, dragFraction = 0.1f), 0.0001f)
    }

    @Test
    fun `a transient drag never replaces the persisted option`() {
        val persisted = ScreenBrightness.Medium
        val dragged = DisplayPreferences.playerBrightnessAfterDrag(
            start = DisplayPreferences.windowBrightness(persisted),
            dragFraction = -0.3f,
        )
        assertNotEquals(DisplayPreferences.windowBrightness(persisted), dragged)
        // Leaving the player restores this mapped value, not the dragged one.
        assertEquals(0.6f, DisplayPreferences.windowBrightness(persisted), 0.0001f)
    }
}
