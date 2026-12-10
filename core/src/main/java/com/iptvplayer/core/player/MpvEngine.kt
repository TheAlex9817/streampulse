package com.iptvplayer.core.player

import android.content.Context
import android.view.Surface
import com.iptvplayer.core.data.model.Stream
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The second playback engine, backed by libmpv. Media3 stays the default; this
 * one is chosen from the PlaybackEngine setting.
 *
 * mpv renders to a Surface the screen owns, so [attachSurface] is called from
 * the SurfaceView lifecycle, not from the engine's constructor.
 */
class MpvEngine(context: Context) : StreamEngine {

    private val mpv: MPVLib =
        MPVLib.create(context.applicationContext) ?: error("libmpv is not available on this device")

    init {
        mpv.init()
    }

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Player surface, when the screen has one attached. */
    fun attachSurface(surface: Surface) {
        mpv.attachSurface(surface)
    }

    fun detachSurface() {
        mpv.detachSurface()
    }

    /** Loads and starts [stream], replacing whatever was playing. */
    fun play(stream: Stream) {
        mpv.command(arrayOf("loadfile", stream.streamUrl, "replace"))
        _state.value = PlayerState(status = PlaybackStatus.Buffering)
    }

    override fun play() {
        mpv.setPropertyBoolean("pause", false)
    }

    override fun pause() {
        mpv.setPropertyBoolean("pause", true)
    }

    override fun release() {
        mpv.destroy()
        _state.value = PlayerState(status = PlaybackStatus.Idle)
    }
}
