package com.iptvplayer.core.data.recording

import com.iptvplayer.core.data.model.RecordingRecurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingPlanTest {

    private val start = 1_000_000L
    private val end = start + 30 * 60_000L

    @Test
    fun `a future window waits`() {
        assertEquals(RecordingOutcome.WAITING, RecordingPlan.outcome(start - 1, start, end))
    }

    @Test
    fun `an open window starts`() {
        assertEquals(RecordingOutcome.START, RecordingPlan.outcome(start, start, end))
        assertEquals(RecordingOutcome.START, RecordingPlan.outcome(end - 1, start, end))
    }

    @Test
    fun `a closed window is missed`() {
        assertEquals(RecordingOutcome.MISSED, RecordingPlan.outcome(end + 1, start, end))
    }

    @Test
    fun `recurrence advances from the scheduled time`() {
        assertNull(RecordingPlan.next(start, end, RecordingRecurrence.ONCE))
        assertEquals(
            (start + 86_400_000L) to (end + 86_400_000L),
            RecordingPlan.next(start, end, RecordingRecurrence.DAILY),
        )
        assertEquals(
            (start + 7 * 86_400_000L) to (end + 7 * 86_400_000L),
            RecordingPlan.next(start, end, RecordingRecurrence.WEEKLY),
        )
    }

    @Test
    fun `nextFuture skips occurrences already in the past`() {
        val now = start + 3 * 86_400_000L
        val next = RecordingPlan.nextFuture(start, end, RecordingRecurrence.DAILY, now)
        assertEquals(true, next != null && next.first > now)
        assertNull(RecordingPlan.nextFuture(start, end, RecordingRecurrence.ONCE, now))
    }

    @Test
    fun `the file name is safe and carries the start time`() {
        assertEquals("BBC_News_HD_123.ts", RecordingPlan.fileName("BBC News/HD", 123))
        assertEquals("recording_123.ts", RecordingPlan.fileName("///", 123))
    }
}
