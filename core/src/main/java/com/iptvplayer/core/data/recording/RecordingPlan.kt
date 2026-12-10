package com.iptvplayer.core.data.recording

import com.iptvplayer.core.data.model.RecordingRecurrence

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

    private const val DAY_MS = 86_400_000L
    private const val WEEK_MS = 7 * DAY_MS
    private const val MAX_SKIP = 3_650

    fun outcome(nowUtc: Long, startUtc: Long, endUtc: Long): RecordingOutcome = when {
        nowUtc > endUtc -> RecordingOutcome.MISSED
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
    ): Pair<Long, Long>? = when (recurrence) {
        RecordingRecurrence.ONCE -> null
        RecordingRecurrence.DAILY -> (startUtc + DAY_MS) to (endUtc + DAY_MS)
        RecordingRecurrence.WEEKLY -> (startUtc + WEEK_MS) to (endUtc + WEEK_MS)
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

    /** A stable, filesystem-safe name for the capture of [channelName] at [startUtc]. */
    fun fileName(channelName: String, startUtc: Long): String {
        val safe = channelName.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').take(40)
            .ifEmpty { "recording" }
        return "${safe}_$startUtc.ts"
    }
}
