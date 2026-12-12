package com.iptvplayer.core.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StallDetectorTest {

    private val now = 100_000L

    private fun stalled(
        lastFrameMs: Long = now - 7_000L,
        positionMs: Long = 42_000L,
        previousPositionMs: Long = 40_000L,
        playing: Boolean = true,
        buffering: Boolean = false,
        hasVideo: Boolean = true,
    ) = StallDetector.isStalled(
        nowMs = now,
        lastFrameMs = lastFrameMs,
        positionMs = positionMs,
        previousPositionMs = previousPositionMs,
        playing = playing,
        buffering = buffering,
        hasVideo = hasVideo,
    )

    @Test
    fun `a picture frozen while the position advances is a stall`() {
        assertTrue(stalled())
    }

    @Test
    fun `frames still arriving is not a stall`() {
        assertFalse(stalled(lastFrameMs = now - 500L))
    }

    @Test
    fun `audio only never stalls the picture`() {
        assertFalse(stalled(hasVideo = false))
    }

    @Test
    fun `paused or buffering is not a stall`() {
        assertFalse(stalled(playing = false))
        assertFalse(stalled(buffering = true))
    }

    @Test
    fun `a position that does not advance is not a stall`() {
        assertFalse(stalled(previousPositionMs = 42_000L))
    }

    @Test
    fun `no frame rendered yet is not a stall`() {
        assertFalse(stalled(lastFrameMs = 0L))
    }

    @Test
    fun `recovery is rate limited`() {
        assertTrue(StallDetector.canRecover(now, lastRecoveryMs = 0L))
        assertFalse(StallDetector.canRecover(now, lastRecoveryMs = now - 1_000L))
        assertTrue(StallDetector.canRecover(now, lastRecoveryMs = now - 30_000L))
    }

    @Test
    fun `buffering with the position standing still is stuck after the timeout`() {
        assertTrue(
            StallDetector.isStuckBuffering(
                nowMs = now,
                bufferingSinceMs = now - StallDetector.BUFFER_TIMEOUT_MS,
                positionMs = 42_000L,
                previousPositionMs = 42_000L,
            ),
        )
    }

    @Test
    fun `a slow start inside the timeout is not stuck`() {
        assertFalse(
            StallDetector.isStuckBuffering(
                nowMs = now,
                bufferingSinceMs = now - 3_000L,
                positionMs = 42_000L,
                previousPositionMs = 42_000L,
            ),
        )
    }

    @Test
    fun `buffering that is still advancing is not stuck`() {
        assertFalse(
            StallDetector.isStuckBuffering(
                nowMs = now,
                bufferingSinceMs = now - StallDetector.BUFFER_TIMEOUT_MS,
                positionMs = 43_000L,
                previousPositionMs = 42_000L,
            ),
        )
    }

    @Test
    fun `not buffering is never stuck`() {
        assertFalse(StallDetector.isStuckBuffering(now, 0L, 42_000L, 42_000L))
    }
}
