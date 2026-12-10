package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveBufferPolicyTest {

    @Test
    fun `no rebuffers means no extra buffer`() {
        assertEquals(0L, AdaptiveBufferPolicy.extraUs(0))
        assertEquals(0L, AdaptiveBufferPolicy.extraUs(-3))
    }

    @Test
    fun `each rebuffer adds a step, capped`() {
        assertEquals(2_000_000L, AdaptiveBufferPolicy.extraUs(1))
        assertEquals(6_000_000L, AdaptiveBufferPolicy.extraUs(3))
        assertEquals(10_000_000L, AdaptiveBufferPolicy.extraUs(5))
        assertEquals(10_000_000L, AdaptiveBufferPolicy.extraUs(50))
    }

    @Test
    fun `a stream that rebuffered must fill more before restarting`() {
        val playback = 2_000_000L
        assertTrue(AdaptiveBufferPolicy.shouldStart(2_000_000L, playback, rebuffers = 0))
        assertFalse(AdaptiveBufferPolicy.shouldStart(2_000_000L, playback, rebuffers = 1))
        assertTrue(AdaptiveBufferPolicy.shouldStart(4_000_000L, playback, rebuffers = 1))
    }
}
