package com.iptvplayer.core.data.recording

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether a capture that stopped stopped because its window closed. */
class RecordingWindowTest {

    @Test
    fun `a stream that dies early is not a completed recording`() {
        // Five minutes into a one-hour window.
        assertFalse(RecordingPlan.reachedWindowEnd(nowUtc = 300_000L, endUtc = 3_600_000L))
    }

    @Test
    fun `the window closing is completion`() {
        assertTrue(RecordingPlan.reachedWindowEnd(nowUtc = 3_600_000L, endUtc = 3_600_000L))
        assertTrue(RecordingPlan.reachedWindowEnd(nowUtc = 3_700_000L, endUtc = 3_600_000L))
    }
}
