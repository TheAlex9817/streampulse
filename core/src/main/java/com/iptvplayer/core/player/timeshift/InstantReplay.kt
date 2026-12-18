package com.iptvplayer.core.player.timeshift

/**
 * Instant replay over the local timeshift window.
 *
 * The replay is a second, muted player that reads the same loopback playlist
 * as the live picture, seeked a few seconds back. It never opens an upstream
 * connection and never moves the main player: everything it shows is already
 * in the ring, so the live picture keeps playing untouched.
 *
 * Every number here is in the main player's own window coordinates. The ring's
 * cumulative published edge is never part of the mapping: a player that
 * re-prepared on a retained ring restarts [androidx.media3.common.Player.getCurrentPosition]
 * at the new window origin, and subtracting it from a cumulative edge would
 * report the whole retained head as "behind live".
 */
object InstantReplay {
    /** The two replay lengths the live player offers. */
    const val SHORT_SECONDS = 15
    const val LONG_SECONDS = 30

    /**
     * One segment of lead between the replay start and the eviction boundary:
     * the ring keeps evicting while the replay reads, so a start exactly on the
     * oldest second would be pulled out from under the reader.
     */
    const val MIN_LEAD_MS = 2_000L

    /**
     * The local window a replay can read.
     *
     * [windowMs] is what the ring keeps right now: the window the secondary
     * player opens. [durationMs] is what the main player reports for its own
     * current window from its seekable live timeline; [InstantReplay.plan]
     * compares it with the picture's position, so both come from the same
     * coordinate system no matter how often the player re-anchored.
     */
    data class Window(
        val playlistUrl: String,
        val windowMs: Long,
        val durationMs: Long,
    )

    sealed interface Plan {
        /** Open [playlistUrl] at [startMs]; the replay is over at [endMs]. */
        data class Play(val playlistUrl: String, val startMs: Long, val endMs: Long) : Plan

        data class Unavailable(val reason: Reason) : Plan
    }

    /** Why a replay cannot start, so the player can say it instead of faking one. */
    enum class Reason {
        /** A Cast receiver owns the picture: the local buffer is not the source. */
        Casting,

        /** No loopback buffer: direct live, timeshift off, VOD or a failed proxy. */
        NoLocalBuffer,

        /** The local window is open but the player reports no duration yet. */
        NotStarted,

        /** The position cannot be mapped into the reported window (ad, stale). */
        UnknownPosition,

        /** The requested second is already evicted from the ring. */
        InsufficientBuffer,

        /** The secondary player could not open or keep the local window. */
        Failed,
    }

    /**
     * Plans a replay of [seconds] ending at [positionMs], the picture's current
     * position inside its own window.
     *
     * [positionMs] is window-relative (Media3 [androidx.media3.common.Player.getCurrentPosition]),
     * so the picture's distance from the live edge is `durationMs - positionMs`,
     * and its second in the ring is `windowMs - that distance`. The start is
     * then simply [seconds] before it: a viewer already behind live replays
     * from where it is, and a second the ring no longer keeps is refused.
     */
    fun plan(
        window: Window?,
        positionMs: Long,
        seconds: Int,
        casting: Boolean = false,
    ): Plan {
        if (casting) return Plan.Unavailable(Reason.Casting)
        if (window == null || window.windowMs <= 0) return Plan.Unavailable(Reason.NoLocalBuffer)
        if (window.durationMs <= 0) return Plan.Unavailable(Reason.NotStarted)
        if (positionMs < 0 || positionMs > window.durationMs) {
            return Plan.Unavailable(Reason.UnknownPosition)
        }
        val liveOffsetMs = window.durationMs - positionMs
        val lengthMs = seconds.coerceAtLeast(1) * 1000L
        val startMs = window.windowMs - liveOffsetMs - lengthMs
        if (startMs < MIN_LEAD_MS) return Plan.Unavailable(Reason.InsufficientBuffer)
        return Plan.Play(window.playlistUrl, startMs, startMs + lengthMs)
    }

    /** Whether [plan] would offer a replay: the live controls use it to enable. */
    fun canReplay(
        window: Window?,
        positionMs: Long,
        seconds: Int,
        casting: Boolean = false,
    ): Boolean = plan(window, positionMs, seconds, casting) is Plan.Play
}

/**
 * Follows one replay window: it is over when the secondary player catches up
 * with where the live picture was, when it reaches the natural end of the
 * retained window, when it fails, or when a stuck read has burned its grace.
 *
 * [update] returns false once it is over and never reopens, so the second
 * decoder is always released exactly once. A natural end is not a failure:
 * [failed] is only set for a real playback failure.
 */
class InstantReplayTracker(
    startMs: Long,
    seconds: Int,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val startMs: Long = startMs
    val endMs: Long = startMs + seconds.coerceAtLeast(1) * 1000L
    private val deadline: Long = now() + (endMs - startMs) + GRACE_MS

    var isOver: Boolean = false
        private set
    var failed: Boolean = false
        private set

    /** True while the window should stay open. */
    fun update(positionMs: Long, failed: Boolean = false, ended: Boolean = false): Boolean {
        if (isOver) return false
        if (failed) {
            this.failed = true
            isOver = true
            return false
        }
        if (ended) {
            // The playlist ended under the replay: it played what was retained.
            isOver = true
            return false
        }
        if (positionMs >= endMs || now() >= deadline) {
            isOver = true
            return false
        }
        return true
    }

    companion object {
        /** How long a replay may keep the second decoder after its own length. */
        const val GRACE_MS = 15_000L
    }
}
