package com.iptvplayer.feature.multiview

import com.iptvplayer.core.player.PlayerState

/** Outcome of a manual timing-compensation request on one pane. */
enum class TimingAdjustment { Applied, Unsupported, AtLimit }

/** How much one press moves a pane's delay behind live. */
const val SPORTS_TIMING_STEP_MS = 3_000

/** How far behind live a pane may be delayed before it stops being watchable. */
const val SPORTS_TIMING_MAX_MS = 60_000

/**
 * Where to seek so a pane runs [deltaMs] later than now.
 *
 * A live window only lets the player move inside what it already buffered:
 * positive deltas rewind (more delay), negative ones catch up, and the start of
 * the window is the floor.
 */
fun timingTargetMs(currentPositionMs: Long, deltaMs: Int): Long =
    (currentPositionMs - deltaMs).coerceAtLeast(0L)

/** A seek request and the delay it can really add, which the window may bound. */
data class TimingSeek(val targetMs: Long, val appliedDeltaMs: Int)

/**
 * The seek for [deltaMs] plus how much it really moves the pane.
 *
 * A pane at 1.000 ms with 3.000 ms more delay can only rewind 1.000 ms: the
 * window starts there. Reporting the requested 3.000 ms would claim a sync the
 * player never reached.
 */
fun timingSeek(currentPositionMs: Long, deltaMs: Int): TimingSeek {
    val position = currentPositionMs.coerceAtLeast(0L)
    val target = timingTargetMs(position, deltaMs)
    return TimingSeek(target, (position - target).toInt())
}

/** New manual delay after [deltaMs], kept between live (0) and the ceiling. */
fun nextTimingOffsetMs(currentOffsetMs: Int, deltaMs: Int): Int =
    (currentOffsetMs + deltaMs).coerceIn(0, SPORTS_TIMING_MAX_MS)

/**
 * Timing compensation is only honest on a live stream whose player exposes a
 * seekable window. Without one there is nothing to seek into, so the pane
 * reports unavailable instead of pretending to sync.
 */
fun canAdjustTiming(state: PlayerState): Boolean = state.isLive && state.seekable
