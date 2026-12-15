package com.iptvplayer.core.playback

import android.os.Looper
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bridge between the player (owned by a ViewModel) and the background service
 * that keeps it alive and exposes it to the system media controls.
 *
 * The owner that installs a player receives an [Owner] token. Every write goes
 * through that token, so a player that was already replaced (a stale
 * `onCleared`, for example) can neither clear nor overwrite the newer session's
 * actions, playing state, now-playing metadata or position provider.
 *
 * Mutations are only allowed on the main thread: ExoPlayer only accepts calls
 * on the thread that created it, and the media session, the notification and
 * the remote-control server all reach the player through here. The flows and
 * read-only properties may be read from any thread.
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

    /**
     * Explicit ownership token for one installed player. All mutations check
     * that this token is still the active owner before touching shared state.
     */
    class Owner internal constructor() {

        /** Updates whether audio is playing, if this owner is still current. */
        fun setPlaying(value: Boolean) = PlaybackHandle.setPlaying(this, value)

        /** Publishes what is playing, if this owner is still current. */
        fun setNowPlaying(value: NowPlaying?) = PlaybackHandle.setNowPlaying(this, value)

        /** Replaces the lazy position provider, if this owner is still current. */
        fun setPositionMs(provider: () -> Long) = PlaybackHandle.setPositionMs(this, provider)

        /** Releases the handle, but only when this token still owns it. */
        fun release() = PlaybackHandle.release(this)

        /** Whether this token is still the owner allowed to write the handle. */
        val isActive: Boolean
            get() = synchronized(lock) { activeOwner === this }
    }

    private val lock = Any()
    private var activeOwner: Owner? = null

    @Volatile
    var actions: Actions? = null
        private set

    private val _playing = MutableStateFlow(false)

    /** Whether audio is playing, so the session offers play or pause. */
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)

    /** What the local player is showing; the remote-control target reads it. */
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    @Volatile
    private var positionProvider: () -> Long = { 0L }

    /** Asked on demand by the remote, instead of a flow ticking every second. */
    val positionMs: () -> Long
        get() = positionProvider

    /**
     * Installs a new player session and returns its owner token. A second
     * install always wins: the previous token becomes inert immediately.
     */
    fun install(actions: Actions, positionMs: () -> Long): Owner {
        requireMainThread()
        val owner = Owner()
        synchronized(lock) {
            activeOwner = owner
            this.actions = actions
            positionProvider = positionMs
            _playing.value = false
            _nowPlaying.value = null
        }
        return owner
    }

    private fun setPlaying(owner: Owner, value: Boolean) {
        requireMainThread()
        synchronized(lock) {
            if (activeOwner === owner) _playing.value = value
        }
    }

    private fun setNowPlaying(owner: Owner, value: NowPlaying?) {
        requireMainThread()
        synchronized(lock) {
            if (activeOwner === owner) _nowPlaying.value = value
        }
    }

    private fun setPositionMs(owner: Owner, provider: () -> Long) {
        requireMainThread()
        synchronized(lock) {
            if (activeOwner === owner) positionProvider = provider
        }
    }

    private fun release(owner: Owner) {
        requireMainThread()
        synchronized(lock) {
            if (activeOwner !== owner) return
            activeOwner = null
            actions = null
            positionProvider = { 0L }
            _playing.value = false
            _nowPlaying.value = null
        }
    }

    private fun requireMainThread() {
        check(Looper.getMainLooper().isCurrentThread) {
            "PlaybackHandle can only be changed on the main thread"
        }
    }
}

/** The stream on screen: enough for another device to show and to resume it. */
data class NowPlaying(
    val streamId: Long,
    val title: String,
    val url: String,
    val kind: StreamKind,
)
