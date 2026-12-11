package com.iptvplayer.core.data.recording

import com.iptvplayer.core.data.model.RecordingRecurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.util.TimeZone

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

    @Test
    fun `a window that ends exactly now is missed, not started`() {
        // Starting a capture at the instant it ends records a zero-length file.
        assertEquals(RecordingOutcome.MISSED, RecordingPlan.outcome(5_000L, 1_000L, 5_000L))
    }

    @Test
    fun `a daily window keeps the wall clock across the spring change`() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"))
            // 2026-03-28 20:00 in Madrid is 19:00Z; the next day the clocks move
            // forward, so 20:00 local is 18:00Z: 23 hours later, not 24.
            val start = Instant.parse("2026-03-28T19:00:00Z").toEpochMilli()
            val end = start + 3_600_000L
            val next = RecordingPlan.next(start, end, RecordingRecurrence.DAILY)
            assertEquals(Instant.parse("2026-03-29T18:00:00Z").toEpochMilli(), next?.first)
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun `a weekly window keeps the wall clock across the autumn change`() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"))
            // 2026-10-18 20:00 local is 18:00Z; a week later the clocks went back,
            // so the same wall clock is 19:00Z.
            val start = Instant.parse("2026-10-18T18:00:00Z").toEpochMilli()
            val end = start + 3_600_000L
            val next = RecordingPlan.next(start, end, RecordingRecurrence.WEEKLY)
            assertEquals(Instant.parse("2026-10-25T19:00:00Z").toEpochMilli(), next?.first)
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
