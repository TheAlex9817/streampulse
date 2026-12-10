package com.iptvplayer.core.playback

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Bridge between the player (owned by a ViewModel) and the background service
 * that keeps it alive and exposes it to the system media controls.
 *
 * The ViewModel publishes the actions and the playing state while background
 * playback is active, and clears them when it stops. Only touched on the main
 * thread.
 */
object PlaybackHandle {

    /** The player commands the media session and the notification can send. */
    data class Actions(
        val play: () -> Unit,
        val pause: () -> Unit,
        val next: () -> Unit,
        val previous: () -> Unit,
    )

    @Volatile
    var actions: Actions? = null

    /** Whether audio is playing, so the session offers play or pause. */
    val playing = MutableStateFlow(false)
}
