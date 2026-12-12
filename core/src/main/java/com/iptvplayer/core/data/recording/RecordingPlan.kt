package com.iptvplayer.core.data.recording

import com.iptvplayer.core.data.model.RecordingRecurrence
import java.time.Instant
import java.time.ZoneId

/** What a scheduled recording window means at a given instant. */
enum class RecordingOutcome {
    /** The window has not opened yet. */
    WAITING,

    /** The window is open: record from now to its end. */
    START,

    /** The window closed without recording. */
    MISSED,
}

/**
 * Pure decisions of the scheduled recorder: when a window opens and what the
 * next occurrence of a recurrent recording is. Kept out of the worker so they
 * can be tested without WorkManager or a device.
 */
object RecordingPlan {

    private const val MAX_SKIP = 3_650

    fun outcome(nowUtc: Long, startUtc: Long, endUtc: Long): RecordingOutcome = when {
        // At the end instant there is nothing left to capture: starting there
        // records a zero-length file.
        nowUtc >= endUtc -> RecordingOutcome.MISSED
        nowUtc >= startUtc -> RecordingOutcome.START
        else -> RecordingOutcome.WAITING
    }

    /**
     * The next window of a recurrent recording, or null for [RecordingRecurrence.ONCE].
     * It is anchored to the scheduled programme time, not to "now", so a late
     * run does not drift the whole series.
     */
    fun next(
        startUtc: Long,
        endUtc: Long,
        recurrence: RecordingRecurrence,
    ): Pair<Long, Long>? {
        // "Daily" means the same wall clock, not the same number of milliseconds:
        // adding 24 h drifts the whole series by an hour across a DST change.
        val days = when (recurrence) {
            RecordingRecurrence.ONCE -> return null
            RecordingRecurrence.DAILY -> 1L
            RecordingRecurrence.WEEKLY -> 7L
        }
        val zone = ZoneId.systemDefault()
        fun shift(epoch: Long) =
            Instant.ofEpochMilli(epoch).atZone(zone).plusDays(days).toInstant().toEpochMilli()
        return shift(startUtc) to shift(endUtc)
    }

    /**
     * The first occurrence still ahead of [nowUtc]. After a long time with the
     * app closed, walking one occurrence at a time would queue a chain of
     * already-missed windows; this skips straight to the next useful one.
     */
    fun nextFuture(
        startUtc: Long,
        endUtc: Long,
        recurrence: RecordingRecurrence,
        nowUtc: Long,
    ): Pair<Long, Long>? {
        var next = next(startUtc, endUtc, recurrence) ?: return null
        // Bounded: a corrupt row with a huge span must not spin forever.
        var guard = 0
        while (next.first <= nowUtc && guard < MAX_SKIP) {
            next = next(next.first, next.second, recurrence) ?: return null
            guard++
        }
        return next
    }

    /**
     * Whether a capture that stopped now stopped because its window closed.
     *
     * A stream that dies five minutes into a one-hour window is not a completed
     * recording: the guide would show a full episode that is not there.
     */
    fun reachedWindowEnd(nowUtc: Long, endUtc: Long): Boolean = nowUtc >= endUtc

    /** A stable, filesystem-safe name for the capture of [channelName] at [startUtc]. */
    fun fileName(channelName: String, startUtc: Long): String {
        val safe = channelName.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').take(40)
            .ifEmpty { "recording" }
        return "${safe}_$startUtc.ts"
    }
}
