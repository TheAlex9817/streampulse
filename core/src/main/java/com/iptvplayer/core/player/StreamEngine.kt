package com.iptvplayer.core.player

import kotlinx.coroutines.flow.StateFlow

/**
 * What the app needs from any playback engine, so another one can sit behind
 * the same player screen. Media3's [IptvPlayer] is the only implementation
 * today; the mpv engine lived here until it was removed from the APK for its
 * size (see the git history before b481f2c).
 */
interface StreamEngine {
    val state: StateFlow<PlayerState>
    fun play()
    fun pause()
    fun release()
}
