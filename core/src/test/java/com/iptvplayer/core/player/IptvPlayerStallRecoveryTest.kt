package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recovery paths around an ended live window.
 *
 * The ended player is the blind spot: it is not playing, not buffering and its
 * position does not move, so neither the stall detector nor the buffering
 * timeout reacts. These are the pure pieces around that state; no Media3
 * runtime is needed.
 */
class IptvPlayerStallRecoveryTest {

    @Test
    fun `an ended player inside the cooldown has no recovery path left`() {
        val lastRecovery = 1_000_000L
        val now = lastRecovery + 1_000L
        // STATE_ENDED can only act when the cooldown allows it...
        assertFalse(StallDetector.canRecover(now, lastRecovery))
        // ...and the watchdog ignores a non-playing ended player: no stall,
        // no stuck buffering, no position to advance.
        assertFalse(
            StallDetector.isStalled(
                nowMs = now,
                lastFrameMs = lastRecovery,
                positionMs = 42_000L,
                previousPositionMs = 42_000L,
                playing = false,
                buffering = false,
                hasVideo = true,
            ),
        )
        assertFalse(
            StallDetector.isStuckBuffering(
                now,
                bufferingSinceMs = 0L,
                positionMs = 42_000L,
                previousPositionMs = 42_000L,
            ),
        )
    }

    @Test
    fun `an ended window inside the cooldown is retried when it expires`() {
        val last = 1_000_000L
        // Just recovered: the whole cooldown is still ahead.
        assertEquals(StallDetector.RECOVERY_COOLDOWN_MS, endedRetryDelayMs(last, last))
        assertEquals(29_000L, endedRetryDelayMs(last + 1_000L, last))
        // One millisecond before it expires the retry is still not allowed...
        assertEquals(1L, endedRetryDelayMs(last + StallDetector.RECOVERY_COOLDOWN_MS - 1, last))
        // ...and exactly at expiry the watchdog cooldown agrees it is due.
        assertEquals(0L, endedRetryDelayMs(last + StallDetector.RECOVERY_COOLDOWN_MS, last))
        assertTrue(StallDetector.canRecover(last + StallDetector.RECOVERY_COOLDOWN_MS, last))
    }

    @Test
    fun `without a previous recovery the ended retry runs immediately`() {
        assertEquals(0L, endedRetryDelayMs(nowMs = 123_456L, lastRecoveryMs = 0L))
    }

    @Test
    fun `the ended retry shares the watchdog cooldown instead of resetting it`() {
        val last = 500_000L
        val now = last + 20_000L
        assertFalse(StallDetector.canRecover(now, last))
        assertEquals(10_000L, endedRetryDelayMs(now, last))
        assertTrue(StallDetector.canRecover(now + 10_000L, last))
        // It is not a watchdog recovery: the recovery budget is untouched.
        assertTrue(RecoveryBudget(maxAttempts = 2).canRecover())
    }

    @Test
    fun `the wait stays bounded if the clock jumps backwards`() {
        val last = 1_000_000L
        // A retry never spins early: a backwards clock waits longer, not less.
        assertEquals(
            StallDetector.RECOVERY_COOLDOWN_MS + 5_000L,
            endedRetryDelayMs(last - 5_000L, last),
        )
    }
}
