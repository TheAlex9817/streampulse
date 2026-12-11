package com.iptvplayer.core.player

/**
 * How many automatic recoveries a source gets before the viewer is told.
 *
 * A frozen picture usually heals with one re-prepare. A provider that is really
 * gone does not, and an unbounded recovery turns into an infinite retry loop
 * with a flickering spinner: worse than an honest error, because the viewer has
 * no way out. Continuous playback resets the budget — the stream proved it can
 * run, so a later stall deserves its own attempts.
 */
class RecoveryBudget(
    private val maxAttempts: Int = 2,
    private val healthyMs: Long = 10_000L,
) {

    private var attempts = 0
    private var healthySinceMs = 0L

    /** True while another automatic recovery is allowed. */
    fun canRecover(): Boolean = attempts < maxAttempts

    /** Records one recovery against the budget. */
    fun recordRecovery() {
        attempts++
    }

    /**
     * Watches playback health. [healthyMs] of continuous playing resets the
     * budget; buffering or a pause stops the clock, so a stream that only
     * flickers between buffering and ready never earns a reset.
     */
    fun onTick(nowMs: Long, playing: Boolean, buffering: Boolean) {
        if (!playing || buffering) {
            healthySinceMs = 0L
            return
        }
        if (healthySinceMs == 0L) {
            healthySinceMs = nowMs
        } else if (nowMs - healthySinceMs >= healthyMs) {
            attempts = 0
        }
    }

    /** A new source starts with a full budget. */
    fun reset() {
        attempts = 0
        healthySinceMs = 0L
    }
}
