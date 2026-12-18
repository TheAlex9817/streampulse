package com.iptvplayer.feature.multiview

import com.iptvplayer.core.player.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Manual per-pane timing compensation: the offset is a delay behind live,
 * applied by seeking inside the player's real buffer; a live stream without a
 * seekable window must report unavailable instead of pretending to sync.
 */
class SportsControlsTest {

    @Test
    fun `more delay seeks back and less delay seeks forward`() {
        assertEquals(7_000L, timingTargetMs(currentPositionMs = 10_000L, deltaMs = 3_000))
        assertEquals(13_000L, timingTargetMs(currentPositionMs = 10_000L, deltaMs = -3_000))
        assertEquals(0L, timingTargetMs(currentPositionMs = 1_000L, deltaMs = 5_000))
        assertEquals(0L, timingTargetMs(currentPositionMs = -1L, deltaMs = 1_000))
    }

    @Test
    fun `applied delay is bounded by what the window really holds`() {
        assertEquals(
            TimingSeek(targetMs = 0L, appliedDeltaMs = 1_000),
            timingSeek(currentPositionMs = 1_000L, deltaMs = 3_000),
        )
        assertEquals(
            TimingSeek(targetMs = 4_000L, appliedDeltaMs = -3_000),
            timingSeek(currentPositionMs = 1_000L, deltaMs = -3_000),
        )
        assertEquals(
            TimingSeek(targetMs = 7_000L, appliedDeltaMs = 3_000),
            timingSeek(currentPositionMs = 10_000L, deltaMs = 3_000),
        )
    }

    @Test
    fun `manual timing offset stays between live and the configured ceiling`() {
        assertEquals(0, nextTimingOffsetMs(currentOffsetMs = 0, deltaMs = -1_000))
        assertEquals(1_000, nextTimingOffsetMs(currentOffsetMs = 0, deltaMs = 1_000))
        assertEquals(
            SPORTS_TIMING_MAX_MS,
            nextTimingOffsetMs(currentOffsetMs = SPORTS_TIMING_MAX_MS - 1_000, deltaMs = 5_000),
        )
    }

    @Test
    fun `timing is only available on a seekable live stream`() {
        assertTrue(canAdjustTiming(PlayerState(isLive = true, seekable = true)))
        assertFalse(canAdjustTiming(PlayerState(isLive = true, seekable = false)))
        assertFalse(canAdjustTiming(PlayerState(isLive = false, seekable = true)))
    }
}
