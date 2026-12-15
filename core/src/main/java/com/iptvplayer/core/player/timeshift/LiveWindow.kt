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

    @Volatile
    var state: LiveWindow = LiveWindow.Connecting
        private set

    /** True once the window can no longer grow. */
    val isClosed: Boolean
        get() = state == LiveWindow.Ended || state == LiveWindow.Failed

    /** A new session starts connecting; only an explicit restart resets Stopped. */
    fun onStarted() {
        state = LiveWindow.Connecting
    }

    fun onSegmentPublished() {
        if (state == LiveWindow.Connecting) state = LiveWindow.Live
    }

    fun onUpstreamClosed() {
        if (state == LiveWindow.Connecting || state == LiveWindow.Live) state = LiveWindow.Ended
    }

    fun onUpstreamFailed() {
        if (state == LiveWindow.Connecting || state == LiveWindow.Live) state = LiveWindow.Failed
    }

    fun onStopped() {
        state = LiveWindow.Stopped
    }
}
