package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayModeSelectorTest {

    // The modes the Shield actually reports, abbreviated to the 4K family.
    private val modes = listOf(
        DisplayMode(102, 3840, 2160, 29.97f),
        DisplayMode(103, 3840, 2160, 23.976f),
        DisplayMode(110, 3840, 2160, 25f),
        DisplayMode(118, 3840, 2160, 50f),
        DisplayMode(120, 3840, 2160, 60f),
        DisplayMode(121, 3840, 2160, 59.94f),
    )

    @Test
    fun `25 fps goes to the exact 25 Hz mode`() {
        assertEquals(110, DisplayModeSelector.best(25f, 3840, 2160, modes)?.id)
    }

    @Test
    fun `23_976 keeps its exact mode`() {
        assertEquals(103, DisplayModeSelector.best(23.976f, 3840, 2160, modes)?.id)
    }

    @Test
    fun `30 fps goes to 30`() {
        assertEquals(102, DisplayModeSelector.best(30f, 3840, 2160, modes)?.id)
    }

    @Test
    fun `50 fps goes to 50`() {
        assertEquals(118, DisplayModeSelector.best(50f, 3840, 2160, modes)?.id)
    }

    @Test
    fun `a noisy measurement is snapped before matching`() {
        assertEquals(29.97f, DisplayModeSelector.snap(29.8f))
        assertEquals(25f, DisplayModeSelector.snap(24.9f))
        assertEquals(102, DisplayModeSelector.best(29.8f, 3840, 2160, modes)?.id)
        // Far from every standard rate: kept as measured.
        assertEquals(37f, DisplayModeSelector.snap(37f))
    }

    @Test
    fun `keeps the resolution family when it exists`() {
        val mixed = modes + DisplayMode(117, 1920, 1080, 50f)
        assertEquals(110, DisplayModeSelector.best(25f, 3840, 2160, mixed)?.id)
    }

    @Test
    fun `no frame rate or no modes means no request`() {
        assertNull(DisplayModeSelector.best(0f, 3840, 2160, modes))
        assertNull(DisplayModeSelector.best(25f, 3840, 2160, emptyList()))
    }
}
