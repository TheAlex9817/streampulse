@file:Suppress("DEPRECATION")

package com.iptvplayer.core.player.radio

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.iptvplayer.core.player.playbackErrorMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

/**
 * The audio-only player behind radio sync: one radio stream, played through
 * [RadioDelayProcessor] so the commentary can be held back to match the
 * picture.
 *
 * It is a player of its own, not a mode of [com.iptvplayer.core.player.IptvPlayer]:
 * the video keeps decoding in the main player and this one only ever renders
 * audio, so a radio never costs a second video decoder. The owner starts a
 * station, moves the delay and pauses/resumes it with the video.
 */
@OptIn(UnstableApi::class)
class RadioAudioEngine(
    context: Context,
    httpClient: OkHttpClient = OkHttpClient(),
    userAgent: String = "IptvPlayer",
) {

    /** What the radio player is doing, for the overlay and the sync controller. */
    sealed interface State {
        data object Idle : State
        data object Buffering : State
        data object Playing : State
        data object Paused : State
        data class Failed(val message: String) : State
    }

    private val delayProcessor = RadioDelayProcessor()

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val player: ExoPlayer =
        ExoPlayer.Builder(context, RadioRenderersFactory(context, delayProcessor))
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    OkHttpDataSource.Factory(httpClient)
                        .setDefaultRequestProperties(mapOf("User-Agent" to userAgent)),
                ),
            )
            .setHandleAudioBecomingNoisy(true)
            // Keeps the CPU and the Wi-Fi radio awake while playing, so the
            // radio survives the screen turning off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { it.addListener(Listener()) }

    /** Opens [url] and starts playing it at the current delay. */
    fun start(url: String) {
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = true
        _state.value = State.Buffering
    }

    /** Moves the delay; a change lands on the next audio buffer. */
    fun setDelayMs(ms: Int) {
        delayProcessor.setDelayMs(ms)
    }

    fun pause() {
        player.pause()
    }

    fun resume() {
        if (player.playbackState != Player.STATE_IDLE) player.play()
    }

    /** Stops the stream and releases the delay buffer (the sink flush clears it). */
    fun stop() {
        player.stop()
        _state.value = State.Idle
    }

    fun release() {
        player.release()
        _state.value = State.Idle
    }

    private inner class Listener : Player.Listener {

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.value = when (playbackState) {
                Player.STATE_BUFFERING -> State.Buffering
                Player.STATE_READY -> if (player.isPlaying) State.Playing else State.Paused
                Player.STATE_ENDED -> State.Idle
                else -> _state.value
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (player.playbackState != Player.STATE_READY) return
            _state.value = if (isPlaying) State.Playing else State.Paused
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.value = State.Failed(
                playbackErrorMessage(error.errorCode, error.message, error.cause),
            )
        }
    }
}

/**
 * Renderers for the radio: the delay in the audio sink, and no video renderer
 * at all, so a radio stream can never open a second video decoder.
 */
@OptIn(UnstableApi::class)
private class RadioRenderersFactory(
    context: Context,
    private val delayProcessor: AudioProcessor,
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(delayProcessor))
        .build()

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        // Audio-only on purpose: nothing is added here.
    }
}
