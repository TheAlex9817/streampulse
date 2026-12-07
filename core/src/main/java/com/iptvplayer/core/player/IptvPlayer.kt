package com.iptvplayer.core.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.exoplayer.ExoPlayer
import com.google.android.gms.cast.framework.CastContext
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.remote.isUntrustedCertificate
import com.iptvplayer.core.data.remote.sslFailureMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * ExoPlayer wrapper tuned for IPTV.
 *
 * Beyond the plain player this handles the three things that make IPTV streams
 * fail in practice:
 *
 * - **Protocol guessing**: providers serve the same channel as HLS, raw MPEG-TS
 *   or with no file extension at all. Playback starts with a guess and walks a
 *   short ladder of fallbacks when the first attempt errors.
 * - **Buffer tuning** from settings, so slow boxes can trade latency for
 *   stability.
 * - **Software decoding** on request, for the many boxes whose hardware decoder
 *   chokes on certain profiles.
 */
@androidx.annotation.OptIn(UnstableApi::class)
/** The window over which the frame rate is measured. */
private const val FRAME_RATE_WINDOW_NS = 1_000_000_000L

class IptvPlayer(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val userAgent: String,
    private val settings: AppSettings,
    private val trustsUnknownCertificates: Boolean = false,
    /** Multiview does not cast, and four CastPlayers would register four listeners. */
    private val enableCast: Boolean = true,
) {
    private val _state = MutableStateFlow(
        PlayerState(matchDisplayFrameRate = settings.matchDisplayFrameRate),
    )
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    // Track parameters must be in place before the player is built, so the very
    // first playback already honours the preferred audio and subtitle languages.
    private val trackSelector = DefaultTrackSelector(context, buildTrackParameters())

    private val playerListener = object : Player.Listener {

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> _state.update { it.copy(status = PlaybackStatus.Buffering) }
                Player.STATE_READY -> _state.update {
                    it.copy(
                        status = if (activePlayer.isPlaying) PlaybackStatus.Playing else PlaybackStatus.Paused,
                        isLive = activePlayer.isCurrentMediaItemLive,
                    )
                }
                Player.STATE_ENDED -> _state.update { it.copy(status = PlaybackStatus.Ended) }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { current ->
                when {
                    current.status is PlaybackStatus.Failed -> current
                    isPlaying -> current.copy(status = PlaybackStatus.Playing)
                    current.status == PlaybackStatus.Playing -> current.copy(status = PlaybackStatus.Paused)
                    else -> current
                }
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _state.update {
                it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            // The negotiated formats describe what is really being decoded:
            // the resolution, the codecs, the bitrate and the audio channels.
            var video: Format? = null
            var audio: Format? = null
            for (group in tracks.groups) {
                for (index in 0 until group.length) {
                    if (!group.isTrackSelected(index)) continue
                    val format = group.getTrackFormat(index)
                    when (group.type) {
                        C.TRACK_TYPE_VIDEO -> if (video == null) video = format
                        C.TRACK_TYPE_AUDIO -> if (audio == null) audio = format
                        else -> Unit
                    }
                }
            }
            val url = current?.url
            _state.update { state ->
                state.copy(
                    info = state.info.copy(
                        videoWidth = video?.width ?: state.info.videoWidth,
                        videoHeight = video?.height ?: state.info.videoHeight,
                        videoCodec = video?.sampleMimeType?.let { codecName(it) },
                        videoBitrate = video?.averageBitrate?.takeIf { it > 0 } ?: 0,
                        videoPeakBitrate = video?.peakBitrate?.takeIf { it > 0 } ?: 0,
                        audioCodec = audio?.sampleMimeType?.let { codecName(it) },
                        audioChannels = audio?.channelCount ?: 0,
                        audioSampleRate = audio?.sampleRate ?: 0,
                        audioLanguage = audio?.language,
                        audioBitrate = audio?.averageBitrate?.takeIf { it > 0 } ?: 0,
                        container = containerName(url) ?: state.info.container,
                    ),
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (current != null && attemptIndex < attempts.size - 1) {
                // The stream is probably not what the URL suggested: try the next
                // container before giving up.
                attemptIndex++
                prepare(attempts[attemptIndex])
                return
            }
            _state.update {
                it.copy(
                    status = PlaybackStatus.Failed(
                        error.toUserMessage(trustsUnknownCertificates),
                    ),
                    error = error,
                )
            }
        }

        override fun onPlayerErrorChanged(error: PlaybackException?) {
            if (error != null) _state.update { it.copy(error = error) }
        }
    }

    /**
     * The throughput the player measured on the wire. A format does not always
     * carry a bitrate, but the loader always knows how fast the bytes arrive.
     */
    private val castContext: CastContext? = if (enableCast) {
        runCatching { CastContext.getSharedInstance(context) }.getOrNull()
    } else {
        null
    }
    private val castPlayer: CastPlayer? = castContext?.let { CastPlayer(it) }

    private val _isCasting = MutableStateFlow(false)
    val isCasting: StateFlow<Boolean> = _isCasting.asStateFlow()

    /** The player the UI and the controls talk to: the television while casting. */
    val activePlayer: Player
        get() = if (_isCasting.value && castPlayer != null) castPlayer else exoPlayer

    init {
        castPlayer?.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() {
                val item = exoPlayer.currentMediaItem
                if (item != null) {
                    castPlayer.setMediaItem(item)
                    castPlayer.seekTo(exoPlayer.currentPosition)
                    castPlayer.playWhenReady = exoPlayer.playWhenReady
                    castPlayer.prepare()
                }
                // The television now decodes: leaving the local player running
                // played everything twice.
                exoPlayer.pause()
                // The state must follow the player that is actually decoding.
                exoPlayer.removeListener(playerListener)
                castPlayer?.addListener(playerListener)
                _isCasting.value = true
                _state.update { it.copy(isCasting = true) }
            }

            override fun onCastSessionUnavailable() {
                castPlayer?.removeListener(playerListener)
                exoPlayer.addListener(playerListener)
                _isCasting.value = false
                _state.update { it.copy(isCasting = false) }
                exoPlayer.seekTo(castPlayer?.currentPosition ?: 0L)
                exoPlayer.playWhenReady = castPlayer?.playWhenReady ?: false
                exoPlayer.prepare()
            }
        })
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long,
        ) {
            if (bitrateEstimate <= 0) return
            _state.update { it.copy(info = it.info.copy(bitrate = bitrateEstimate)) }
        }
    }

    /**
     * Counts the frames the player renders.
     *
     * The container does not always declare a frame rate, and the viewer needs
     * to know it: a 25 fps stream on a 50 Hz television judders unless the
     * television interpolates, and that is a setting of the television, not of
     * the player.
     */
    private var framesInWindow = 0
    private var windowStartNs = 0L

    private val frameRateListener = VideoFrameMetadataListener { _, _, format, mediaFormat ->
        val now = System.nanoTime()
        if (windowStartNs == 0L) {
            windowStartNs = now
            framesInWindow = 0
            return@VideoFrameMetadataListener
        }
        framesInWindow++
        val elapsedNs = now - windowStartNs
        if (elapsedNs < FRAME_RATE_WINDOW_NS) return@VideoFrameMetadataListener
        val measured = framesInWindow * 1_000_000_000.0 / elapsedNs
        windowStartNs = now
        framesInWindow = 0
        _state.update {
            it.copy(info = it.info.copy(frameRate = measured.toFloat()))
        }
    }

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context, renderersFactory())
        .setTrackSelector(trackSelector)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                OkHttpDataSource.Factory(httpClient)
                    .setDefaultRequestProperties(mapOf("User-Agent" to userAgent)),
            ),
        )
        .setLoadControl(loadControl())
        .setHandleAudioBecomingNoisy(true)
        .build()
        .also { player ->
            player.addListener(playerListener)
            player.addAnalyticsListener(analyticsListener)
            player.setVideoFrameMetadataListener(frameRateListener)
        }

    private var current: Playable? = null
    private var attempts: List<String?> = emptyList()
    private var attemptIndex = 0
    /** Resume point for the next [prepare]; consumed once. */
    private var startPositionMs = 0L

    // Populated during construction and made true by release(): afterwards every
    // public call is a no-op, so a queued switchTo coroutine cannot touch the
    // released ExoPlayer.
    @Volatile
    private var released = false

    fun play(stream: Stream, mimeHint: String? = null, startPositionMs: Long = 0L) =
        play(stream.streamUrl, stream.kind, mimeHint, startPositionMs)

    /**
     * Same as [play] for callers that only hold the pieces: a series episode is
     * not a stream, it is its own row in the database.
     */
    fun play(
        url: String,
        kind: StreamKind,
        mimeHint: String? = null,
        startPositionMs: Long = 0L,
    ) {
        if (released) return
        current = Playable(url, kind)
        attempts = mimeHint?.let { listOf(it) } ?: attemptsFor(url, kind)
        attemptIndex = 0
        this.startPositionMs = startPositionMs.coerceAtLeast(0L)
        prepare(attempts.first())
    }

    fun togglePlayPause() {
        if (released) return
        val player = activePlayer
        if (player.isPlaying) player.pause() else player.play()
    }

    /** Multiview uses 0 for the tiles that are not carrying the audio. */
    fun setVolume(volume: Float) {
        if (released) return
        exoPlayer.volume = volume.coerceIn(0f, 1f)
    }

    /**
     * Caps the video track used by a floating window. Four 1080p decoders do
     * not fit in most boxes; the small windows only need 480p.
     */
    fun setMaxVideoSize(width: Int, height: Int) {
        if (released) return
        val parameters = trackSelector.parameters.buildUpon()
            .setMaxVideoSize(width, height)
            .build()
        trackSelector.parameters = parameters
    }

    /** Manual retry from the error overlay: replay the source that just failed. */
    fun retry() {
        if (released || current == null) return
        prepare(attempts.getOrNull(attemptIndex))
    }

    /**
     * "Try another source" from the error overlay. With the ladder exhausted it
     * wraps around, so the picker always lands on a source different from the
     * one that just failed instead of reloading the first guess again.
     */
    fun retryNextSource() {
        if (released || current == null) return
        attemptIndex = nextAttemptIndex(attempts.size, attemptIndex)
        prepare(attempts.getOrNull(attemptIndex))
    }

    fun release() {
        if (released) return
        released = true
        exoPlayer.removeListener(playerListener)
        exoPlayer.stop()
        exoPlayer.release()
        castPlayer?.removeListener(playerListener)
        castPlayer?.release()
    }

    private fun prepare(mimeHint: String?) {
        val source = current ?: return
        // The new stream starts with a blank slate: resolution and the live flag
        // belong to the previous channel until the player reports otherwise.
        _state.update {
            it.copy(
                status = PlaybackStatus.Buffering,
                attempt = attemptIndex,
                error = null,
                isLive = PlayerState().isLive,
                videoWidth = 0,
                videoHeight = 0,
                // The formats of the previous channel say nothing about this
                // one, so the info starts blank too.
                info = StreamInfo(),
            )
        }
        val item = MediaItem.Builder()
            .setUri(source.url)
            .apply { if (mimeHint != null) setMimeType(mimeHint) }
            .build()
        // A retry of a failed source starts from the beginning; only the first
        // prepare of a newly selected movie/episode consumes the resume point.
        val player = activePlayer
        player.setMediaItem(item, startPositionMs)
        startPositionMs = 0L
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * First guess comes from the URL extension; the rest are the other ways the
     * same stream is commonly served.
     */
    private fun attemptsFor(url: String, kind: StreamKind): List<String?> {
        val path = url.substringBefore('?').lowercase()
        val isMovie = kind != StreamKind.LIVE
        return when {
            path.endsWith(".m3u8") -> listOf(MimeTypes.APPLICATION_M3U8, MimeTypes.VIDEO_MP2T)
            path.endsWith(".ts") -> listOf(MimeTypes.VIDEO_MP2T, MimeTypes.APPLICATION_M3U8)
            isMovie || MOVIE_EXTENSIONS.any { path.endsWith(it) } -> listOf(null, MimeTypes.VIDEO_MP2T)
            else -> listOf(null, MimeTypes.VIDEO_MP2T, MimeTypes.APPLICATION_M3U8)
        }
    }

    /** What the attempt ladder is currently walking: a URL and what kind it is. */
    private data class Playable(val url: String, val kind: StreamKind)

    private fun buildTrackParameters(): TrackSelectionParameters {
        val preferredAudio = settings.preferredAudioLanguage
            .takeIf { it.isNotBlank() }
            ?: Locale.getDefault().language
        return TrackSelectionParameters.Builder(context)
            .setPreferredAudioLanguage(preferredAudio)
            .setPreferredTextLanguage(Locale.getDefault().language)
            // Subtitles stay off unless the stream forces them.
            .setSelectUndeterminedTextLanguage(false)
            .build()
    }

    private fun loadControl(): DefaultLoadControl {
        // TiViMate-style aggressive buffers for fast zapping, or the user's
        // stable profile. Low latency trades rebuffer resilience for startup
        // speed, which is the right call while zapping through a 20k list.
        val profile = bufferProfile(settings.lowLatencyMode, settings.bufferSizeMs)
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ profile.minBufferMs,
                /* maxBufferMs = */ profile.maxBufferMs,
                /* bufferForPlaybackMs = */ profile.playbackMs,
                /* bufferForPlaybackAfterRebufferMs = */ profile.rebufferMs,
            )
            .setBackBuffer(profile.backBufferMs, false)
            .build()
    }

    private fun renderersFactory(): DefaultRenderersFactory {
        val factory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            // The asynchronous queueing of the decoder is what keeps a stream
            // with few frames per second from dropping them: the decoder
            // returns the frame before the display asks for it.
            .forceEnableMediaCodecAsynchronousQueueing()
        if (!settings.useHardwareDecoding) {
            factory.setMediaCodecSelector(softwareOnlySelector())
        }
        return factory
    }

    /**
     * Filters out hardware decoders. If a codec has no software decoder at all the
     * full list is kept, so playback still has a chance.
     */
    private fun softwareOnlySelector(): MediaCodecSelector = MediaCodecSelector { mimeType, secure, tunneling ->
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
        val software = all.filterNot { info -> isHardwareDecoder(info) }
        software.ifEmpty { all }
    }

    private fun isHardwareDecoder(info: MediaCodecInfo): Boolean =
        runCatching { info.hardwareAccelerated }.getOrDefault(false)

    private companion object {
        val MOVIE_EXTENSIONS = listOf(".mp4", ".mkv", ".avi", ".mov", ".webm", ".m4v", ".flv", ".wmv")
    }
}

/**
 * Buffer windows for one playback profile, in milliseconds.
 *
 * Invariant: the rebuffer threshold must stay strictly below the minimum buffer,
 * otherwise a single starvation forces a full extra buffer fill before playback
 * resumes.
 */
internal data class BufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val playbackMs: Int,
    val rebufferMs: Int,
    val backBufferMs: Int,
)

internal fun bufferProfile(lowLatencyMode: Boolean, bufferSizeMs: Int): BufferProfile =
    if (lowLatencyMode) {
        BufferProfile(
            minBufferMs = 1_000,
            maxBufferMs = 2_500,
            playbackMs = 500,
            rebufferMs = 750,
            // A zero back buffer leaves no cushion for a seek or a hiccup; a few
            // seconds are cheap and keep the recovery path usable.
            backBufferMs = 5_000,
        )
    } else {
        val buffer = bufferSizeMs.coerceIn(500, 10_000)
        BufferProfile(
            minBufferMs = buffer,
            maxBufferMs = maxOf(buffer * 4, 20_000),
            playbackMs = maxOf(buffer / 3, 300),
            // Roughly half the minimum buffer, clamped strictly below it so
            // short buffers keep some resilience instead of needing a full refill.
            rebufferMs = minOf(maxOf(buffer / 2, 250), buffer - 1),
            backBufferMs = 120_000,
        )
    }

/**
 * Next index in a MIME-type attempt ladder, wrapping around: "try another
 * source" must always move to a source different from the one that just failed,
 * even after every entry has been tried once.
 */
internal fun nextAttemptIndex(ladderSize: Int, currentIndex: Int): Int = when {
    ladderSize <= 1 -> 0
    currentIndex < ladderSize - 1 -> currentIndex + 1
    else -> 0
}

internal fun PlaybackException.toUserMessage(trustsUnknownCertificates: Boolean = false): String =
    playbackErrorMessage(
        errorCode = errorCode,
        message = message,
        cause = cause,
        trustsUnknownCertificates = trustsUnknownCertificates,
    )

/**
 * The sentence of a failure, out of the exception so it can be tested: the
 * exception itself reaches for the clock of the system when it is built.
 */
internal fun playbackErrorMessage(
    errorCode: Int,
    message: String?,
    cause: Throwable?,
    trustsUnknownCertificates: Boolean = false,
): String {
    // A panel behind a certificate nobody signed fails deep inside the source,
    // and "the stream could not be reached" would send the viewer looking in
    // the wrong place.
    if (!trustsUnknownCertificates && cause?.isUntrustedCertificate() == true) {
        return sslFailureMessage()
    }
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "The stream could not be reached. Check the connection or the provider."

        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            message?.takeIf { it.isNotBlank() } ?: "The server refused the stream."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The stream address no longer exists."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        -> "The stream format is not supported."

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        -> "The device could not decode this stream. Try software decoding in Settings."

        else -> message?.takeIf { it.isNotBlank() } ?: "Playback failed."
    }
}
