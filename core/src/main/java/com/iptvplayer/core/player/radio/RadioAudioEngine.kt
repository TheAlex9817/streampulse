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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private val resolver = RadioPlaylistResolver(httpClient, userAgent)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var resolveJob: Job? = null
    private var startGeneration = 0L
    private var onError: ((String) -> Unit)? = null
    private var playWhenReady = true
    private var active = false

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

    /**
     * Opens [url] (following a plain M3U redirect list when it is one) and
     * starts playing it at the current delay. [onError] is told on the main
     * thread if the station cannot be started or fails later.
     */
    fun start(url: String, onError: (String) -> Unit) {
        startGeneration++
        val generation = startGeneration
        this.onError = onError
        active = true
        playWhenReady = true
        resolveJob?.cancel()
        resolveJob = null
        _state.value = State.Buffering
        if (!resolver.isPlaylistUrl(url)) {
            open(url, generation)
            return
        }
        resolveJob = scope.launch {
            val streamUrl = try {
                withContext(Dispatchers.IO) { resolver.resolve(url) }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                if (generation == startGeneration) {
                    fail(radioPlaylistErrorMessage(failure), generation)
                }
                return@launch
            }
            if (generation == startGeneration) open(streamUrl, generation)
        }
    }

    private fun open(url: String, generation: Long) {
        if (generation != startGeneration) return
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        // The picture may have paused while the playlist was resolving: keep
        // the latest play/pause intent instead of always starting audio.
        player.playWhenReady = playWhenReady
        _state.value = State.Buffering
    }

    private fun fail(message: String, generation: Long) {
        if (generation != startGeneration) return
        _state.value = State.Failed(message)
        onError?.invoke(message)
    }

    /** Moves the delay; a change lands on the next audio buffer. */
    fun setDelayMs(ms: Int) {
        delayProcessor.setDelayMs(ms)
    }

    fun pause() {
        playWhenReady = false
        player.pause()
    }

    fun resume() {
        playWhenReady = true
        if (player.playbackState != Player.STATE_IDLE) player.play()
    }

    /** Stops the stream and releases the delay buffer (the sink flush clears it). */
    fun stop() {
        startGeneration++
        resolveJob?.cancel()
        resolveJob = null
        onError = null
        active = false
        player.stop()
        _state.value = State.Idle
    }

    fun release() {
        startGeneration++
        resolveJob?.cancel()
        resolveJob = null
        onError = null
        active = false
        player.release()
        scope.cancel()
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
            if (!active) return
            val message = playbackErrorMessage(error.errorCode, error.message, error.cause)
            _state.value = State.Failed(message)
            onError?.invoke(message)
        }
    }
}

/** A playlist resolution failure in the words the radio panel shows. */
internal fun radioPlaylistErrorMessage(failure: Throwable): String = when (failure) {
    is RadioPlaylistResolver.HttpStatusException -> playbackErrorMessage(
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        null,
        failure,
    )

    is RadioPlaylistResolver.InvalidPlaylistException -> playbackErrorMessage(
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        failure.message,
        failure,
    )

    else -> playbackErrorMessage(
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        null,
        failure,
    )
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
