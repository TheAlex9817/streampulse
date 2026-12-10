package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelQualityTest {

    @Test
    fun `a taller picture always wins`() {
        assertTrue(ChannelQuality.better(1920, 1080, 2_000_000, 1280, 720, 9_000_000))
        assertFalse(ChannelQuality.better(1280, 720, 9_000_000, 1920, 1080, 2_000_000))
    }

    @Test
    fun `at the same height more bits win`() {
        assertTrue(ChannelQuality.better(1920, 1080, 9_000_000, 1920, 1080, 4_000_000))
        assertFalse(ChannelQuality.better(1920, 1080, 4_000_000, 1920, 1080, 9_000_000))
    }

    @Test
    fun `the label names the resolution the viewer would use`() {
        assertEquals("1080p · 8.2 Mbps", ChannelQuality.label(1920, 1080, 8_200_000))
        assertEquals("4K · 25.0 Mbps", ChannelQuality.label(3840, 2160, 25_000_000))
        assertEquals("576p", ChannelQuality.label(720, 576, 0))
    }

    @Test
    fun `no resolution means no badge`() {
        assertNull(ChannelQuality.label(0, 0, 5_000_000))
        assertNull(ChannelQuality.label(1920, 0, 5_000_000))
    }
}
