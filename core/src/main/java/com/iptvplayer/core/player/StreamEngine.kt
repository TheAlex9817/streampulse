package com.iptvplayer.core.player

import kotlinx.coroutines.flow.StateFlow

/**
 * What the app needs from any playback engine, so a second one (mpv/VLC) can
 * sit behind the same player screen. Media3's [IptvPlayer] is the default.
 */
interface StreamEngine {
    val state: StateFlow<PlayerState>
    fun play()
    fun pause()
    fun release()
}
