package com.iptvplayer.core.player

/**
 * Detects a frozen picture behind a healthy player.
 *
 * The failure the viewers report is specific: the audio keeps going and the
 * player believes it is playing, but the surface shows one frozen frame. The
 * position keeps advancing, so this is not buffering and the reconnect logic
 * never fires. The only cure users know is changing channel and coming back,
 * which is exactly what a re-prepare of the same source does.
 */
object StallDetector {

    /** How long a picture may stay frozen before it is considered stuck. */
    const val STALL_TIMEOUT_MS = 6_000L

    /** The position must move at least this much for the picture to be "live". */
    const val MIN_POSITION_ADVANCE_MS = 500L

    /** At most one automatic recovery in this window, so a bad channel cannot loop. */
    const val RECOVERY_COOLDOWN_MS = 30_000L

    /**
     * How long the player may sit in buffering without advancing before the
     * source is re-prepared.
     *
     * A provider that is alive but delivering a fraction of the bitrate keeps
     * Media3 in STATE_BUFFERING forever: no error is raised, the stall detector
     * ignores buffering on purpose, and the viewer watches a frozen edge with a
     * spinner. Twenty seconds is long enough for a genuinely slow start.
     */
    const val BUFFER_TIMEOUT_MS = 20_000L

    /** True when buffering has gone on too long with the position standing still. */
    fun isStuckBuffering(
        nowMs: Long,
        bufferingSinceMs: Long,
        positionMs: Long,
        previousPositionMs: Long,
    ): Boolean {
        if (bufferingSinceMs <= 0L) return false
        if (positionMs - previousPositionMs >= MIN_POSITION_ADVANCE_MS) return false
        return nowMs - bufferingSinceMs >= BUFFER_TIMEOUT_MS
    }

    /**
     * True when the surface stopped receiving frames while playback continues.
     *
     * [lastFrameMs] is 0 until the first frame is rendered; an audio-only
     * stream has no video track and must never be treated as frozen.
     */
    fun isStalled(
        nowMs: Long,
        lastFrameMs: Long,
        positionMs: Long,
        previousPositionMs: Long,
        playing: Boolean,
        buffering: Boolean,
        hasVideo: Boolean,
    ): Boolean {
        if (!playing || buffering || !hasVideo) return false
        if (lastFrameMs <= 0L) return false
        if (positionMs - previousPositionMs < MIN_POSITION_ADVANCE_MS) return false
        return nowMs - lastFrameMs >= STALL_TIMEOUT_MS
    }

    /** True when the last automatic recovery is old enough to try again. */
    fun canRecover(nowMs: Long, lastRecoveryMs: Long): Boolean =
        lastRecoveryMs <= 0L || nowMs - lastRecoveryMs >= RECOVERY_COOLDOWN_MS
}
