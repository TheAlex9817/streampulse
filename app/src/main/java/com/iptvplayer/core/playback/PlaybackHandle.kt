package com.iptvplayer.core.playback

import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Bridge between the player (owned by a ViewModel) and the background service
 * that keeps it alive and exposes it to the system media controls.
 *
 * The ViewModel publishes the actions and the playing state while background
 * playback is active, and clears them when it stops. The actions themselves are
 * only invoked on the main thread: the media session, the notification and the
 * remote-control server all reach the player through here, and ExoPlayer only
 * accepts calls on the thread that created it. The flows may be read from any
 * thread.
 */
object PlaybackHandle {

    /** The player commands the media session and the notification can send. */
    data class Actions(
        val play: () -> Unit,
        val pause: () -> Unit,
        val next: () -> Unit,
        val previous: () -> Unit,
        val seek: (Long) -> Unit = {},
        val stop: () -> Unit = {},
    )

    @Volatile
    var actions: Actions? = null

    /** Whether audio is playing, so the session offers play or pause. */
    val playing = MutableStateFlow(false)

    /** What the local player is showing; the remote-control target reads it. */
    val nowPlaying = MutableStateFlow<NowPlaying?>(null)

    /** Asked on demand by the remote, instead of a flow ticking every second. */
    @Volatile
    var positionMs: () -> Long = { 0L }
}

/** The stream on screen: enough for another device to show and to resume it. */
data class NowPlaying(
    val streamId: Long,
    val title: String,
    val url: String,
    val kind: StreamKind,
)
