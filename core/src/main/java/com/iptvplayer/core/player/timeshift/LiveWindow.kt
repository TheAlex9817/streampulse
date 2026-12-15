package com.iptvplayer.core.player.timeshift

/** What the loopback window is doing, as the player needs to know it. */
enum class LiveWindow {
    /** The upstream call is open; no segment published yet. */
    Connecting,

    /** Segments are flowing and the window can be rewound. */
    Live,

    /** The provider closed the stream: the window drains and ends. */
    Ended,

    /** The upstream could not be opened at all. */
    Failed,

    /** The caller stopped the session. */
    Stopped,
}

/**
 * The proxy's state, without the threads that produce it.
 *
 * It replaces a boolean that could not tell "the provider closed the stream"
 * from "the provider refused it", and the two need different answers: an ended
 * stream closes the playlist and is retried, a refused one hands the player the
 * real address. Ended and Failed are terminal for the session; only Stopped
 * overrides them.
 */
class LiveWindowMachine {

    private val lock = Any()
    private var current: LiveWindow = LiveWindow.Connecting

    @Volatile
    var state: LiveWindow = LiveWindow.Connecting
        private set

    /**
     * Called after every real transition, outside the state lock. The player
     * listens here to learn that the proxy failed before its first segment and
     * that it has to fall back to the direct upstream.
     */
    @Volatile
    var listener: ((LiveWindow) -> Unit)? = null

    /** True once the window can no longer grow. */
    val isClosed: Boolean
        get() = state == LiveWindow.Ended || state == LiveWindow.Failed

    /** A new session starts connecting; only an explicit restart resets Stopped. */
    fun onStarted() = transition(LiveWindow.Connecting, force = true)

    fun onSegmentPublished() {
        transition(LiveWindow.Live, onlyFrom = setOf(LiveWindow.Connecting))
    }

    fun onUpstreamClosed() {
        transition(LiveWindow.Ended, onlyFrom = setOf(LiveWindow.Connecting, LiveWindow.Live))
    }

    fun onUpstreamFailed() {
        transition(LiveWindow.Failed, onlyFrom = setOf(LiveWindow.Connecting, LiveWindow.Live))
    }

    fun onStopped() = transition(LiveWindow.Stopped, force = true)

    private fun transition(
        next: LiveWindow,
        onlyFrom: Set<LiveWindow> = emptySet(),
        force: Boolean = false,
    ) {
        var changed = false
        synchronized(lock) {
            val previous = current
            val allowed = when {
                force -> true
                previous in onlyFrom -> true
                else -> false
            }
            if (allowed && previous != next) {
                current = next
                state = next
                changed = true
            }
        }
        if (changed) listener?.invoke(next)
    }
}
