package com.iptvplayer.core.player

import com.iptvplayer.core.data.model.StreamKind

/** The player settings that only take effect when the player is rebuilt. */
data class PlaybackTuning(
    val audioDelayMs: Int,
    val hardwareDecoding: Boolean,
)

/**
 * Decisions of an in-place player reload: whether a settings change needs one,
 * and where to resume afterwards. The screen and the channel stay; only the
 * decoding pipeline is rebuilt.
 */
object PlaybackReload {

    fun needsReload(old: PlaybackTuning, new: PlaybackTuning): Boolean =
        old.audioDelayMs != new.audioDelayMs || old.hardwareDecoding != new.hardwareDecoding

    /**
     * Resume position after the rebuild. A captured position always wins (0 is
     * a real position for a movie); without one, live starts at the edge and
     * on-demand goes back to the stored history.
     */
    fun resumePosition(
        kind: StreamKind,
        capturedPositionMs: Long?,
        storedPositionMs: Long,
    ): Long = when {
        capturedPositionMs != null -> capturedPositionMs.coerceAtLeast(0L)
        kind == StreamKind.LIVE -> 0L
        else -> storedPositionMs.coerceAtLeast(0L)
    }
}
