package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure profile helpers of [IptvPlayer]: the buffer windows and the attempt
 * ladder index. Both run without touching the player itself, so they can be
 * unit tested without Robolectric or Media3 runtime.
 */
class IptvPlayerProfileTest {

    @Test
    fun `rebuffer threshold stays strictly below the minimum buffer`() {
        val lowLatency = bufferProfile(lowLatencyMode = true, bufferSizeMs = 5_000, rewindMb = 0)
        assertTrue(lowLatency.rebufferMs < lowLatency.minBufferMs)
        assertTrue(lowLatency.backBufferMs > 0)

        // Walk the whole settings range of the stable profile.
        for (buffer in 500..10_000 step 137) {
            val stable = bufferProfile(lowLatencyMode = false, bufferSizeMs = buffer, rewindMb = 64)
            assertTrue("min=$buffer rebuffer=${stable.rebufferMs}", stable.rebufferMs < stable.minBufferMs)
        }
    }

    @Test
    fun `stable profile keeps the documented window relationships`() {
        val stable = bufferProfile(lowLatencyMode = false, bufferSizeMs = 4_000, rewindMb = 64)
        assertEquals(4_000, stable.minBufferMs)
        assertEquals(20_000, stable.maxBufferMs)
        // 4000/3 floor.
        assertEquals(1_333, stable.playbackMs)
        assertEquals(2_000, stable.rebufferMs)
        // 15 minutes asked for; the byte budget (64 MB by default) is what
        // actually bounds it.
        assertEquals(900_000, stable.backBufferMs)
        assertEquals(64 * 1024 * 1024, stable.targetBytes)
    }

    @Test
    fun `rewind budget sets the allocator and can be turned off`() {
        val sixtyFour = bufferProfile(lowLatencyMode = false, bufferSizeMs = 4_000, rewindMb = 64)
        assertEquals(64 * 1024 * 1024, sixtyFour.targetBytes)
        assertEquals(900_000, sixtyFour.backBufferMs)

        val off = bufferProfile(lowLatencyMode = false, bufferSizeMs = 4_000, rewindMb = 0)
        // Off keeps the small cushion and never below the floor.
        assertEquals(120_000, off.backBufferMs)
        assertEquals(16 * 1024 * 1024, off.targetBytes)
    }

    @Test
    fun `stable profile clamps the settings value into range`() {
        val small = bufferProfile(lowLatencyMode = false, bufferSizeMs = 100, rewindMb = 64)
        assertEquals(500, small.minBufferMs)
        val big = bufferProfile(lowLatencyMode = false, bufferSizeMs = 50_000, rewindMb = 64)
        assertEquals(10_000, big.minBufferMs)
    }

    @Test
    fun `next attempt advances while the ladder has entries left`() {
        assertEquals(1, nextAttemptIndex(3, 0))
        assertEquals(2, nextAttemptIndex(3, 1))
    }

    @Test
    fun `exhausted ladder wraps to the first source, not the failing one`() {
        // Index 2 was just reported as failed: the wrap must point elsewhere.
        assertEquals(0, nextAttemptIndex(3, 2))
        // A single-source ladder has nowhere else to go.
        assertEquals(0, nextAttemptIndex(1, 0))
    }
}
