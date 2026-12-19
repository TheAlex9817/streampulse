@file:Suppress("DEPRECATION")

package com.iptvplayer.core.player

import com.iptvplayer.core.common.bestEffort
import com.iptvplayer.core.common.LiveAudioOptions
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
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
import com.iptvplayer.core.data.prefs.ImagePreset
import com.iptvplayer.core.player.timeshift.InstantReplay
import com.iptvplayer.core.player.timeshift.LiveWindow
import com.iptvplayer.core.player.timeshift.TimeshiftSession
import com.iptvplayer.core.player.timeshift.isRetiredTimeshiftSegment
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
@Suppress("DEPRECATION")
/** The window over which the frame rate is measured. */
private const val FRAME_RATE_WINDOW_NS = 1_000_000_000L

/** How often the frozen-picture watchdog looks at the surface. */
private const val WATCHDOG_INTERVAL_MS = 2_000L

class IptvPlayer(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val userAgent: String,
    private val settings: AppSettings,
    private val trustsUnknownCertificates: Boolean = false,
    /** Multiview does not cast, and four CastPlayers would register four listeners. */
    private val enableCast: Boolean = true,
) : StreamEngine {
    private val _state = MutableStateFlow(
        PlayerState(matchDisplayFrameRate = settings.matchDisplayFrameRate),
    )
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    // Track parameters must be in place before the player is built, so the very
    // first playback already honours the preferred audio and subtitle languages.
    private val trackSelector = DefaultTrackSelector(context, buildTrackParameters()).apply {
        // Hardware tunneled playback: the SoC pipeline handles A/V sync and,
        // on most TVs, deinterlacing. It only engages on a SurfaceView with
        // both audio and video, and the player falls back otherwise.
        if (settings.tunneledPlayback) {
            parameters = parameters.buildUpon().setTunnelingEnabled(true).build()
        }
    }

    private val playerListener = object : Player.Listener {

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.update { it.copy(status = PlaybackStatus.Buffering) }
                    // Buffering before the first frame is startup, not an
                    // interruption; once a source played, a new wait is one.
                    if (attemptPlayed && !attemptBufferingAfterPlay) {
                        attemptBufferingAfterPlay = true
                        reportLiveSource(SourceEvent.INTERRUPTED)
                    }
                }
                Player.STATE_READY -> {
                    // A successful frame means the stream recovered.
                    networkRetries = 0
                    attemptBufferingAfterPlay = false
                    _state.update {
                        it.copy(
                            status = if (activePlayer.isPlaying) PlaybackStatus.Playing else PlaybackStatus.Paused,
                            isLive = activePlayer.isCurrentMediaItemLive,
                            seekable = if (directLiveFallback) false else activePlayer.isCurrentMediaItemSeekable,
                        )
                    }
                    if (activePlayer.isPlaying) reportPlayingOnce()
                }
                Player.STATE_ENDED -> {
                    _state.update { it.copy(status = PlaybackStatus.Ended) }
                    // A live stream only ends when its upstream is gone: the
                    // proxy closes the window and the player drains it. Open a
                    // new connection instead of leaving the viewer at the last
                    // frame, once per cooldown.
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (current?.kind == StreamKind.LIVE && !isCasting.value) {
                        mainHandler.removeCallbacks(reopenEnded)
                        if (StallDetector.canRecover(now, lastStallRecoveryMs)) {
                            lastStallRecoveryMs = now
                            reportLiveSource(SourceEvent.INTERRUPTED)
                            reconnectLive()
                        } else {
                            // The watchdog ignores an ended player, so nothing
                            // else would ever reopen this window: retry when the
                            // cooldown expires instead of staying dead.
                            mainHandler.postDelayed(
                                reopenEnded,
                                endedRetryDelayMs(now, lastStallRecoveryMs),
                            )
                        }
                    }
                }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // A resume after a pause is not a frozen picture: the frame clock
            // starts again from now, so the stall watchdog cannot misfire.
            if (isPlaying) lastFrameRenderMs = android.os.SystemClock.elapsedRealtime()
            _state.update { current ->
                when {
                    current.status is PlaybackStatus.Failed -> current
                    isPlaying -> current.copy(status = PlaybackStatus.Playing)
                    current.status == PlaybackStatus.Playing -> current.copy(status = PlaybackStatus.Paused)
                    else -> current
                }
            }
            if (isPlaying) reportPlayingOnce()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _state.update {
                it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            lastTracks = tracks
            // The negotiated formats describe what is really being decoded:
            // the resolution, the codecs, the bitrate and the audio channels.
            var video: Format? = null
            var audio: Format? = null
            val audioChoices = ArrayList<TrackChoice>()
            val textChoices = ArrayList<TrackChoice>()
            for (group in tracks.groups) {
                for (index in 0 until group.length) {
                    val format = group.getTrackFormat(index)
                    when (group.type) {
                        C.TRACK_TYPE_AUDIO -> audioChoices += format.toChoice(group.mediaTrackGroup.id, index)
                        C.TRACK_TYPE_TEXT -> textChoices += format.toChoice(group.mediaTrackGroup.id, index)
                        else -> Unit
                    }
                    if (!group.isTrackSelected(index)) continue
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
                        bitrate = declaredVideoBitrate(video),
                        videoPeakBitrate = video?.peakBitrate?.takeIf { it > 0 } ?: 0,
                        audioCodec = audio?.sampleMimeType?.let { codecName(it) },
                        audioChannels = audio?.channelCount ?: 0,
                        audioSampleRate = audio?.sampleRate ?: 0,
                        audioLanguage = audio?.language,
                        audioBitrate = audio?.averageBitrate?.takeIf { it > 0 } ?: 0,
                        container = containerName(url) ?: state.info.container,
                        hdr = video?.colorInfo?.let { HdrFormat.label(it) } ?: state.info.hdr,
                    ),
                    audioTracks = audioChoices.distinctBy { it.language to it.label },
                    textTracks = textChoices.distinctBy { it.language to it.label },
                )
            }
            reportMeasuredQuality()
        }

        override fun onPlayerError(error: PlaybackException) {
            // The proxy refused or died before its first segment: leave the
            // loopback URL and let the ladder try the direct upstream and its
            // real alternatives.
            val failedProxy = timeshift
            if (failedProxy != null && failedProxy.state == LiveWindow.Failed &&
                failedProxy.segmentCount == 0
            ) {
                onTimeshiftFailed(failedProxy)
                return
            }
            // A segment an older playlist still named can be retired before
            // the request lands: reload the healthy window instead of
            // treating it as a failed source.
            if (reloadRetiredSegment(error)) return
            // A loopback 503 is the proxy saying "the upstream is still
            // connecting", not a dead source: every ladder attempt would
            // re-open the same playlist URL and exhaust it without ever
            // trying the upstream. It gets the same bounded backoff as a
            // network hiccup, which keeps the one provider connection.
            val http = error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
            val proxyNotReady = ReconnectPolicy.isProxyNotReady(
                errorCode = error.errorCode,
                responseCode = http?.responseCode,
                failedUrl = http?.dataSpec?.uri?.toString(),
                playlistUrl = timeshift?.source()?.takeIf { it.servesProxy }?.playlistUrl,
            )
            // A transient network failure gets its backoff retries before the
            // source is written off: skipping to another line on the first
            // timeout would abandon a provider that was about to recover.
            if (current?.kind == StreamKind.LIVE &&
                (proxyNotReady || ReconnectPolicy.isRetriable(error.errorCode))
            ) {
                val delay = ReconnectPolicy.delayMs(networkRetries + 1)
                if (delay != null) {
                    reportLiveSource(SourceEvent.INTERRUPTED)
                    // The retry enters buffering; count this wait once.
                    attemptBufferingAfterPlay = true
                    networkRetries++
                    _state.update { it.copy(status = PlaybackStatus.Buffering, error = null) }
                    mainHandler.postDelayed(reconnect, delay)
                    return
                }
            }
            // Retries exhausted, or an error no retry fixes (dead URL, wrong
            // container): walk the ladder, which ends in the user's
            // alternative sources.
            reportLiveSource(SourceEvent.FAILED)
            if (current != null && attemptIndex < attempts.size - 1) {
                attemptIndex++
                networkRetries = 0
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

    // Picture filters are changed live from the player menu: each setter keeps
    // the other one and re-applies the combined pass list. Declared before the
    // init block below, which already applies them: Kotlin initialises in
    // textual order, so a later declaration would be read as null here.
    private var imagePreset = settings.imagePreset
    private var sharpening = settings.videoSharpening

    init {
        castPlayer?.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() {
                val playable = current
                val position = exoPlayer.currentPosition
                val playing = exoPlayer.playWhenReady
                // Cast never receives the loopback URL: the television cannot
                // reach this device's 127.0.0.1 proxy. It gets the real upstream.
                val item = playable?.let {
                    buildMediaItem(castSource(attempts.getOrNull(attemptIndex), it.url), it.kind)
                } ?: exoPlayer.currentMediaItem
                if (item != null) {
                    castPlayer.setMediaItem(item)
                    castPlayer.seekTo(position)
                    castPlayer.playWhenReady = playing
                    castPlayer.prepare()
                }
                // The television now decodes: leaving the local player running
                // played everything twice. Closing the local proxy also frees
                // the provider connection for the Cast receiver.
                exoPlayer.pause()
                timeshift?.close()
                timeshift = null
                _state.update { it.copy(timeshiftEdgeMs = 0) }
                // The state must follow the player that is actually decoding.
                exoPlayer.removeListener(playerListener)
                castPlayer.addListener(playerListener)
                _isCasting.value = true
                _state.update { it.copy(isCasting = true) }
            }

            override fun onCastSessionUnavailable() {
                castPlayer.removeListener(playerListener)
                exoPlayer.addListener(playerListener)
                _isCasting.value = false
                _state.update { it.copy(isCasting = false) }
                val position = castPlayer.currentPosition
                val playing = castPlayer.playWhenReady
                val playable = current
                if (playable != null) {
                    // Rebuild the local source (and its proxy window, if this is
                    // a live channel) at the position the television reached.
                    if (!directLiveFallback) {
                        startTimeshift(playable.url, playable.kind)
                    }
                    startPositionMs = position
                    prepare(attempts.getOrNull(attemptIndex))
                    exoPlayer.playWhenReady = playing
                } else {
                    exoPlayer.seekTo(position)
                    exoPlayer.playWhenReady = playing
                    exoPlayer.prepare()
                }
            }
        })
        if (settings.videoSharpening || settings.imagePreset != ImagePreset.Standard) {
            applyVideoEffects()
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        // The bandwidth estimate is how fast the bytes arrive (on the loopback
        // proxy: hundreds of Mbps), not what the channel costs. It is not shown
        // and it is not stored: the bitrate comes from the format, and when the
        // panel does not declare one, the app says nothing instead of a lie.

        // The real numbers behind "it stutters": which decoder is running and
        // how many frames the display never got.
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            _state.update { it.copy(decoderName = decoderName) }
            if (com.iptvplayer.core.BuildConfig.DEBUG) {
                android.util.Log.d("IPTVMetrics", "decoder=$decoderName")
            }
        }

        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long,
        ) {
            _state.update { it.copy(droppedFrames = it.droppedFrames + droppedFrames) }
            if (com.iptvplayer.core.BuildConfig.DEBUG) {
                android.util.Log.d(
                    "IPTVMetrics",
                    "dropped+=$droppedFrames total=${_state.value.droppedFrames}",
                )
            }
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

    /** Wall-clock time of the last rendered frame; 0 until one is rendered. */
    @Volatile
    private var lastFrameRenderMs = 0L

    private val frameRateListener = VideoFrameMetadataListener { _, _, format, mediaFormat ->
        val now = System.nanoTime()
        // The stall watchdog measures this in wall-clock time, which keeps
        // running while the surface is stuck; nanoTime feeds the frame rate.
        lastFrameRenderMs = android.os.SystemClock.elapsedRealtime()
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

    /**
     * Live-only PCM conditioning (leveling, dialogue). Null when both options
     * are off, so the default audio path stays exactly the stock one.
     */
    private val liveAudioProcessor: LiveAudioProcessor? = LiveAudioOptions(
        volumeLeveling = settings.liveVolumeLeveling,
        dialogueEnhancement = settings.liveDialogueEnhancement,
    ).takeIf { it.isActive }?.let { LiveAudioProcessor(it) }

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
        // Keeps the CPU and the Wi-Fi radio awake while playing, which is what
        // lets radio survive the screen turning off. The locks are only held
        // during playback.
        .setWakeMode(C.WAKE_MODE_NETWORK)
        // One owner for the refresh-rate request: ExoPlayer knows the exact
        // frame rate and the live changes. Seamless switching while zapping,
        // or nothing when the viewer opted out.
        .setVideoChangeFrameRateStrategy(
            if (settings.matchDisplayFrameRate) {
                // Measured on a Shield (API 30): neither ONLY_IF_SEAMLESS nor
                // ALWAYS changed the panel mode, because the system never
                // switches it. Keep the seamless default, which avoids a black
                // flash on devices that do honour it.
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            } else {
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            },
        )
        .build()
        .also { player ->
            player.addListener(playerListener)
            player.addAnalyticsListener(analyticsListener)
            player.setVideoFrameMetadataListener(frameRateListener)
        }

    private var current: Playable? = null
    /** The catalogue channel this playback belongs to, when known. */
    private var currentStreamId: Long? = null
    /** Last track list, kept so a menu choice can name one concrete track. */
    private var lastTracks: Tracks? = null
    private var attempts: List<PlaybackAttempt> = emptyList()
    private var attemptIndex = 0
    /** True once the current attempt actually reached Playing. */
    private var attemptPlayed = false
    /** One interruption is counted per wait, not per state callback. */
    private var attemptBufferingAfterPlay = false
    /** Resume point for the next [prepare]; consumed once. */
    private var startPositionMs = 0L

    /**
     * Receives real playback observations for live sources. The session turns
     * them into bounded, URL-free stability history; the player itself keeps
     * no history and never probes another source.
     */
    var onSourceObservation: ((SourceObservation) -> Unit)? = null

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var networkRetries = 0
    private val reconnect = Runnable {
        // Retry the attempt that was running: after a failover, restarting the
        // ladder would walk back into the source that just died.
        prepare(attempts.getOrNull(attemptIndex))
    }

    /** Last position seen by the watchdog, to tell "moving" from "stuck". */
    private var watchdogPositionMs = 0L
    private var bufferingSinceMs = 0L
    private val recoveryBudget = RecoveryBudget()

    /** Last time the watchdog re-prepared the stream, for the cooldown. */
    private var lastStallRecoveryMs = 0L

    /**
     * Re-opens an ended live window once the recovery cooldown expires.
     *
     * STATE_ENDED reconnects immediately when the cooldown allows it, but the
     * watchdog ignores an ended player: it is not playing, not buffering and
     * its position does not move. Without this retry an end inside the cooldown
     * would be final until the viewer zapped, which is the dead picture.
     */
    private val reopenEnded = object : Runnable {
        override fun run() {
            if (released) return
            // A new source, a pause or a zap may have moved on since it was posted.
            if (_state.value.status != PlaybackStatus.Ended) return
            if (current?.kind != StreamKind.LIVE || isCasting.value) return
            val now = android.os.SystemClock.elapsedRealtime()
            val delay = endedRetryDelayMs(now, lastStallRecoveryMs)
            if (delay > 0L) {
                // Another recovery restarted the cooldown: wait the remainder
                // instead of spinning, one pending retry at most.
                mainHandler.postDelayed(this, delay)
                return
            }
            if (!recoveryBudget.canRecover()) {
                // A provider that ends after every reopen must not retry
                // forever: the same exhausted-budget answer as the watchdog.
                failForGood()
                return
            }
            // A retry rebuilds the window; it must not resume what the viewer
            // paused while waiting for it.
            val paused = !exoPlayer.playWhenReady
            lastStallRecoveryMs = now
            reportLiveSource(SourceEvent.INTERRUPTED)
            recoveryBudget.recordRecovery()
            reconnectLive()
            if (paused) exoPlayer.pause()
        }
    }

    /**
     * Looks for the frozen-picture failure every couple of seconds.
     *
     * The recovery is the same re-prepare a manual retry does: it is silent,
     * keeps the channel and lands on the live edge, which is what the viewer
     * was trying to get back to by zapping away and returning.
     */
    private val stallWatchdog = object : Runnable {
        override fun run() {
            if (released) return
            val now = android.os.SystemClock.elapsedRealtime()
            val position = exoPlayer.currentPosition
            val buffering = exoPlayer.playbackState == androidx.media3.common.Player.STATE_BUFFERING
            if (!buffering) {
                bufferingSinceMs = 0L
            } else if (bufferingSinceMs == 0L) {
                bufferingSinceMs = now
            }
            recoveryBudget.onTick(now, exoPlayer.isPlaying, buffering)
            val stuck = !isCasting.value &&
                StallDetector.isStuckBuffering(now, bufferingSinceMs, position, watchdogPositionMs)
            val stalled = !isCasting.value && StallDetector.isStalled(
                nowMs = now,
                lastFrameMs = lastFrameRenderMs,
                positionMs = position,
                previousPositionMs = watchdogPositionMs,
                playing = exoPlayer.isPlaying,
                buffering = exoPlayer.playbackState == androidx.media3.common.Player.STATE_BUFFERING,
                hasVideo = exoPlayer.videoSize.height > 0,
            )
            watchdogPositionMs = position
            if ((stalled || stuck) && StallDetector.canRecover(now, lastStallRecoveryMs) && current != null) {
                lastStallRecoveryMs = now
                // Re-preparing restarts the frame clock; without this the next
                // tick would see the same old timestamp and retry in a loop.
                lastFrameRenderMs = now
                bufferingSinceMs = 0L
                if (com.iptvplayer.core.BuildConfig.DEBUG) {
                    android.util.Log.d(
                        "IPTVMetrics",
                        if (stuck) "buffering stuck: reconnecting" else "picture frozen: re-preparing",
                    )
                }
                if (recoveryBudget.canRecover()) {
                    reportLiveSource(SourceEvent.INTERRUPTED)
                    recoveryBudget.recordRecovery()
                    reconnectLive()
                } else {
                    // Out of attempts: an error the viewer can act on beats a
                    // spinner that never ends.
                    failForGood()
                }
            }
            // A recovery re-prepared the stream, and prepare() already posted
            // the next tick: posting again would fork a second permanent chain.
            mainHandler.removeCallbacks(this)
            mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }

    // Populated during construction and made true by release(): afterwards every
    // public call is a no-op, so a queued switchTo coroutine cannot touch the
    // released ExoPlayer.
    @Volatile
    private var released = false

    /** Per-player decoder choice: this channel's, else the global setting. */
    @Volatile
    private var softwareOnly = !settings.useHardwareDecoding

    fun play(
        stream: Stream,
        mimeHint: String? = null,
        startPositionMs: Long = 0L,
        alternatives: List<String> = emptyList(),
        sourceStats: ((String) -> SourceStats?)? = null,
    ) {
        // A channel can force the software decoder when its hardware one fails.
        val useSoftwareOnly = stream.forceSoftwareDecoder || !settings.useHardwareDecoding
        // The channel's own language choice wins over the global setting. The
        // TrackSelectionParameters overload merges, keeping video-size caps.
        trackSelector.setParameters(buildTrackParameters(stream))
        playInternal(
            stream.streamUrl,
            stream.kind,
            mimeHint,
            startPositionMs,
            alternatives,
            useSoftwareOnly,
            stream.id,
            sourceStats,
        )
        // A subtitle the user picked for this channel comes back with it.
        stream.subtitleUri?.let { raw ->
            val uri = android.net.Uri.parse(raw)
            val name = uri.lastPathSegment.orEmpty()
            addExternalSubtitle(
                uri,
                com.iptvplayer.core.common.SubtitleFile.mimeType(name),
                com.iptvplayer.core.common.SubtitleFile.languageFrom(name),
            )
        }
    }

    /**
     * Same as [play] for callers that only hold the pieces: a series episode is
     * not a stream, it is its own row in the database.
     */
    fun play(
        url: String,
        kind: StreamKind,
        mimeHint: String? = null,
        startPositionMs: Long = 0L,
        alternatives: List<String> = emptyList(),
        sourceStats: ((String) -> SourceStats?)? = null,
    ) {
        // Episodes and bare URLs follow the global decoder setting.
        playInternal(
            url,
            kind,
            mimeHint,
            startPositionMs,
            alternatives,
            !settings.useHardwareDecoding,
            streamId = null,
            sourceStats = sourceStats,
        )
    }

    private fun playInternal(
        url: String,
        kind: StreamKind,
        mimeHint: String?,
        startPositionMs: Long,
        alternatives: List<String>,
        useSoftwareOnly: Boolean,
        streamId: Long? = null,
        sourceStats: ((String) -> SourceStats?)? = null,
    ) {
        if (released) return
        recoveryBudget.reset()
        softwareOnly = useSoftwareOnly
        mainHandler.removeCallbacks(reconnect)
        networkRetries = 0
        directLiveFallback = false
        current = Playable(url, kind)
        // The audio stages are live-only: an episode opened on this same player
        // passes through, and the flush of the new stream resets the DSP.
        liveAudioProcessor?.setLive(kind == StreamKind.LIVE)
        currentStreamId = streamId
        attempts = PlaybackLadder.build(
            primaryUrl = url,
            primaryHints = mimeHint?.let { listOf(it) } ?: hintsFor(url, kind),
            alternatives = alternatives,
            stability = sourceStats ?: { null },
        )
        attemptIndex = 0
        this.startPositionMs = startPositionMs.coerceAtLeast(0L)
        // A new stream gets a new timeshift session with its own directory. The
        // old one is closed: its segments belong to the channel that is gone.
        startTimeshift(url, kind)
        prepare(attempts.first())
    }

    /**
     * Opens the loopback window for [url] and returns the playlist the player
     * should read, or null when timeshift does not apply.
     *
     * The upstream connection belongs to the proxy, which is what makes a panel
     * with a single connection work: the player reads this device, never the
     * provider.
     */
    private fun startTimeshift(url: String, kind: StreamKind): TimeshiftSession? {
        timeshift?.close()
        timeshift = null
        _state.update { it.copy(timeshiftEdgeMs = 0) }
        if (kind != StreamKind.LIVE || !settings.timeshiftEnabled) return null
        val session = TimeshiftSession(
            client = httpClient,
            storage = settings.timeshiftStorage,
            budgetBytes = settings.timeshiftMb.toLong() * 1024L * 1024L,
            cacheDir = context.cacheDir,
        )
        timeshift = session
        val started = runCatching {
            session.start(
                url = url,
                onEdge = { seconds ->
                    mainHandler.post {
                        if (timeshift === session) {
                            _state.update { it.copy(timeshiftEdgeMs = (seconds * 1000).toLong()) }
                        }
                    }
                },
                onState = { state ->
                    mainHandler.post {
                        if (state == LiveWindow.Failed) onTimeshiftFailed(session)
                    }
                },
            )
        }
        if (started.isFailure) {
            if (timeshift === session) timeshift = null
            session.close()
            return null
        }
        return session
    }

    /**
     * The proxy could not open the upstream before publishing a first segment.
     * Drop it and play the real upstream directly (non-seekable), leaving the
     * ladder free to try the user's alternative sources.
     */
    private fun onTimeshiftFailed(session: TimeshiftSession) {
        if (released || timeshift !== session) return
        if (session.segmentCount > 0) return
        if (current?.kind != StreamKind.LIVE) return
        reportLiveSource(SourceEvent.INTERRUPTED)
        timeshift = null
        session.close()
        directLiveFallback = true
        _state.update { it.copy(timeshiftEdgeMs = 0, seekable = false) }
        prepare(attempts.getOrNull(attemptIndex))
    }

    /**
     * Reloads the loopback playlist when the error is a segment the retire
     * queue already deleted. The window is healthy and only the file named by
     * an older playlist is gone, so this stays silent: it is not a provider
     * failure and must not cost an attempt or a stability mark.
     *
     * Rate-limited by the shared recovery cooldown so a store that keeps losing
     * listed segments cannot turn into an endless prepare loop; after that the
     * normal ladder (which also re-opens the window) takes over.
     */
    private fun reloadRetiredSegment(error: PlaybackException): Boolean {
        val window = timeshift ?: return false
        if (directLiveFallback) return false
        val http = error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
            ?: return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (!StallDetector.canRecover(now, lastStallRecoveryMs)) return false
        if (!isRetiredTimeshiftSegment(
                http.responseCode,
                http.dataSpec.uri.toString(),
                window.source()?.playlistUrl,
            )
        ) {
            return false
        }
        lastStallRecoveryMs = now
        prepare(attempts.getOrNull(attemptIndex))
        return true
    }

    /**
     * A live channel that reaches the end of its window has lost its upstream:
     * the proxy closed the playlist instead of serving a frozen edge. Rebuild
     * the window, which opens a new connection, and replay the source.
     *
     * Rate-limited and budgeted by the caller, so a provider that is really
     * gone cannot spin: this must not refill the budget through [retry], which
     * is the viewer's manual path.
     */
    private fun reconnectLive() {
        val playable = current ?: return
        if (playable.kind != StreamKind.LIVE || timeshift == null || directLiveFallback) {
            prepare(attempts.getOrNull(attemptIndex))
            return
        }
        startTimeshift(playable.url, playable.kind)
        prepare(attempts.getOrNull(attemptIndex))
    }

    private var timeshift: TimeshiftSession? = null
    /** True when the proxy failed before its first segment and live plays direct. */
    private var directLiveFallback = false

    /**
     * The local window an instant replay can read right now, or null when the
     * picture is not being served by this device's loopback proxy: direct live,
     * Cast, timeshift off, VOD, or a failed proxy that never published a segment.
     *
     * Only [TimeshiftSource.playlistUrl] is exposed, and only after the player
     * confirms the picture is that same loopback item with a seekable live
     * window: a replay may never reconnect the provider or move the main player.
     * The window duration comes from the player's own timeline, so it stays in
     * the same coordinates as [androidx.media3.common.Player.getCurrentPosition]
     * after a re-prepare on a retained ring.
     */
    fun replayWindow(): InstantReplay.Window? {
        if (_isCasting.value) return null
        val session = timeshift ?: return null
        val source = session.source() ?: return null
        if (!source.servesProxy || !source.hasSegments) return null
        if (!source.playlistUrl.startsWith("http://127.0.0.1:")) return null
        val player = activePlayer
        if (player.currentMediaItem?.localConfiguration?.uri?.toString() != source.playlistUrl) {
            return null
        }
        // An ad has its own position inside the window: the picture cannot be
        // mapped to the channel's ring while one plays.
        if (player.isPlayingAd) return null
        if (!player.isCurrentMediaItemSeekable) return null
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return null
        val window = Timeline.Window()
        timeline.getWindow(player.currentMediaItemIndex, window)
        val durationMs = window.durationMs
        if (durationMs == C.TIME_UNSET || durationMs <= 0) return null
        return InstantReplay.Window(
            playlistUrl = source.playlistUrl,
            windowMs = (session.windowSeconds * 1000).toLong(),
            durationMs = durationMs,
        )
    }

    /** Back to the live edge after pausing or rewinding the buffer. */
    fun seekToLiveEdge() {
        if (released) return
        bestEffort { activePlayer.seekToDefaultPosition() }
    }

    fun togglePlayPause() {
        if (released) return
        val player = activePlayer
        if (player.isPlaying) player.pause() else player.play()
    }

    override fun play() {
        activePlayer.play()
    }

    override fun pause() {
        activePlayer.pause()
    }

    /** Switches the audio track by language, for this playback. */
    fun selectAudio(language: String) = updateTrackPreferences { setPreferredAudioLanguage(language) }

    /** Turns subtitles on for [language]. */
    fun selectText(language: String) = updateTrackPreferences {
        setPreferredTextLanguage(language)
        setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
    }

    fun disableSubtitles() = updateTrackPreferences { setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) }

    /** Selects one concrete audio track, not just its language. */
    fun selectAudioTrack(choice: TrackChoice) {
        val group = lastTracks?.groups?.firstOrNull {
            it.type == C.TRACK_TYPE_AUDIO && it.mediaTrackGroup.id == choice.groupId
        } ?: return
        if (choice.trackIndex !in 0 until group.length) return
        updateTrackPreferences {
            setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(choice.trackIndex)))
        }
    }

    /** Selects one concrete subtitle track, or turns subtitles off with null. */
    fun selectTextTrack(choice: TrackChoice?) {
        if (choice == null) {
            updateTrackPreferences {
                clearOverridesOfType(C.TRACK_TYPE_TEXT)
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            }
            return
        }
        val group = lastTracks?.groups?.firstOrNull {
            it.type == C.TRACK_TYPE_TEXT && it.mediaTrackGroup.id == choice.groupId
        } ?: return
        if (choice.trackIndex !in 0 until group.length) return
        updateTrackPreferences {
            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(choice.trackIndex)))
        }
    }

    /**
     * Adds a subtitle file the user picked to the media item that is playing,
     * keeping its position. The URI grant lives with the process, so it lasts
     * for this playback.
     */
    fun addExternalSubtitle(uri: android.net.Uri, mimeType: String?, language: String?) {
        if (released) return
        val item = exoPlayer.currentMediaItem ?: return
        val configuration = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mimeType ?: MimeTypes.APPLICATION_SUBRIP)
            .setLanguage(language)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val existing = item.localConfiguration?.subtitleConfigurations.orEmpty()
            // Re-picking the same file replaces it instead of adding a twin.
            .filterNot { it.uri == uri }
        val updated = item.buildUpon()
            .setSubtitleConfigurations(existing + configuration)
            .build()
        val position = exoPlayer.currentPosition
        val wasPlaying = exoPlayer.playWhenReady
        exoPlayer.setMediaItem(updated, position)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = wasPlaying
        if (language != null) {
            selectText(language)
        } else {
            updateTrackPreferences {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                setSelectUndeterminedTextLanguage(true)
            }
        }
    }

    private inline fun updateTrackPreferences(block: TrackSelectionParameters.Builder.() -> Unit) {
        val builder = trackSelector.parameters.buildUpon()
        builder.block()
        trackSelector.parameters = builder.build()
    }

    /** Multiview uses 0 for the tiles that are not carrying the audio. */
    fun setVolume(volume: Float) {
        if (released) return
        exoPlayer.volume = volume.coerceIn(0f, 1f)
    }

    /** Playback speed; the audio processor keeps pitch by default. */
    fun setSpeed(speed: Float) {
        if (released) return
        exoPlayer.setPlaybackSpeed(speed.coerceIn(0.25f, 3f))
    }

    /**
     * Lanczos upscaling to the output size. Applied live: it is a GL effect
     * over the decoded frames, and a no-op when the source is already at the
     * output resolution.
     */
    fun setVideoSharpening(enabled: Boolean) {
        if (released) return
        sharpening = enabled
        applyVideoEffects()
    }

    /** Colour preset on top of the sharpening pass, applied live. */
    fun setImagePreset(preset: ImagePreset) {
        if (released) return
        imagePreset = preset
        applyVideoEffects()
    }

    /**
     * Rebuilds the GL pass list. The effects only exist on the GL output path:
     * tunneled playback and surfaces without a GL context ignore them, which
     * is why this stays best-effort instead of failing playback.
     */
    private fun applyVideoEffects() {
        if (released) return
        val metrics = context.resources.displayMetrics
        val effects = videoEffects(imagePreset, sharpening, metrics.widthPixels, metrics.heightPixels)
        bestEffort { exoPlayer.setVideoEffects(effects) }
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
        recoveryBudget.reset()
        prepare(attempts.getOrNull(attemptIndex))
    }

    /**
     * "Try another source" from the error overlay. With the ladder exhausted it
     * wraps around, so the picker always lands on a source different from the
     * one that just failed instead of reloading the first guess again.
     */
    fun retryNextSource() {
        if (released || current == null) return
        recoveryBudget.reset()
        attemptIndex = nextAttemptIndex(attempts.size, attemptIndex)
        prepare(attempts.getOrNull(attemptIndex))
    }

    override fun release() {
        if (released) return
        released = true
        timeshift?.close()
        timeshift = null
        directLiveFallback = false
        mainHandler.removeCallbacks(reconnect)
        mainHandler.removeCallbacks(reopenEnded)
        mainHandler.removeCallbacks(stallWatchdog)
        exoPlayer.removeListener(playerListener)
        exoPlayer.stop()
        exoPlayer.release()
        castPlayer?.removeListener(playerListener)
        castPlayer?.release()
    }

    private fun reportLiveSource(event: SourceEvent) {
        val source = current ?: return
        if (source.kind != StreamKind.LIVE) return
        val url = attempts.getOrNull(attemptIndex)?.url ?: return
        val info = _state.value.info
        val bitrate = if (info.videoBitrate > 0) info.videoBitrate.toLong() else info.bitrate
        onSourceObservation?.invoke(
            SourceObservation(
                url = url,
                event = event,
                width = info.videoWidth,
                height = info.videoHeight,
                bitrateBps = bitrate,
                streamId = currentStreamId,
            ),
        )
    }

    private fun reportPlayingOnce() {
        if (current?.kind != StreamKind.LIVE || attemptPlayed) return
        attemptPlayed = true
        reportLiveSource(SourceEvent.PLAYED)
    }

    private fun reportMeasuredQuality() {
        if (current?.kind != StreamKind.LIVE || !attemptPlayed) return
        reportLiveSource(SourceEvent.QUALITY)
    }

    /** Out of automatic recoveries: surface the error the viewer can act on. */
    private fun failForGood() {
        if (_state.value.status is PlaybackStatus.Failed) return
        reportLiveSource(SourceEvent.FAILED)
        _state.update {
            it.copy(status = PlaybackStatus.Failed(STREAM_STOPPED_MESSAGE), error = null)
        }
    }

    private fun prepare(attempt: PlaybackAttempt?) {
        val source = current ?: return
        attemptPlayed = false
        attemptBufferingAfterPlay = false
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
                droppedFrames = 0,
                decoderName = null,
            )
        }
        // The timeshift session is a source factory: loopback HLS while it can
        // serve a window, the real upstream attempt if it failed before the
        // first segment, and the attempt's own hint otherwise.
        val opening = playbackSource(
            source = timeshift?.source(),
            attempt = attempt,
            fallbackUrl = source.url,
            bypassProxy = directLiveFallback,
        )
        val item = buildMediaItem(opening, source.kind)
        // A retry of a failed source starts from the beginning; only the first
        // prepare of a newly selected movie/episode consumes the resume point.
        val player = activePlayer
        // No frame belongs to this prepare yet: the watchdog must wait for the
        // first one instead of reading the previous channel's timestamp.
        lastFrameRenderMs = 0L
        watchdogPositionMs = 0L
        player.setMediaItem(item, startPositionMs)
        startPositionMs = 0L
        player.prepare()
        player.playWhenReady = true
        // Every prepare supersedes a retry posted for the previous window: a
        // backoff reconnect or an ended-window reopen would otherwise prepare
        // the same attempt a second time.
        mainHandler.removeCallbacks(reconnect)
        mainHandler.removeCallbacks(reopenEnded)
        mainHandler.removeCallbacks(stallWatchdog)
        mainHandler.postDelayed(stallWatchdog, WATCHDOG_INTERVAL_MS)
    }

    private fun buildMediaItem(attempt: PlaybackAttempt, kind: StreamKind): MediaItem =
        MediaItem.Builder()
            .setUri(attempt.url)
            .apply { attempt.mimeHint?.let { setMimeType(it) } }
            .apply {
                if (kind == StreamKind.LIVE && settings.liveTargetOffsetMs > 0) {
                    // Smaller offset: closer to live, more rebuffer risk;
                    // larger: more stable. 0 keeps the player's default.
                    setLiveConfiguration(
                        MediaItem.LiveConfiguration.Builder()
                            .setTargetOffsetMs(settings.liveTargetOffsetMs.toLong())
                            .build(),
                    )
                }
            }
            .build()

    /**
     * First guess comes from the URL extension; the rest are the other ways the
     * same stream is commonly served.
     */
    private fun hintsFor(url: String, kind: StreamKind): List<String?> {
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

    private fun Format.toChoice(groupId: String?, index: Int): TrackChoice = TrackChoice(
        language = language?.takeIf { it.isNotBlank() } ?: "und",
        label = label.orEmpty(),
        groupId = groupId,
        trackIndex = index,
    )

    private fun buildTrackParameters(stream: Stream? = null): TrackSelectionParameters =
        TrackSelectionParameters.Builder(context).applyTrackPreferences(stream).build()

    /**
     * Audio/subtitle preferences: the channel's own language wins over the
     * global one, and subtitles are only enabled when asked for.
     */
    private fun TrackSelectionParameters.Builder.applyTrackPreferences(
        stream: Stream?,
    ): TrackSelectionParameters.Builder {
        val preferredAudio = stream?.audioLanguage?.takeIf { it.isNotBlank() }
            ?: settings.preferredAudioLanguage.takeIf { it.isNotBlank() }
            ?: Locale.getDefault().language
        val preferredText = stream?.subtitleLanguage?.takeIf { it.isNotBlank() }
        val subtitlesOn = settings.subtitlesEnabled || preferredText != null
        setPreferredAudioLanguage(preferredAudio)
        setPreferredTextLanguage(preferredText ?: Locale.getDefault().language)
        setSelectUndeterminedTextLanguage(subtitlesOn)
        setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesOn)
        return this
    }

    private fun loadControl(): LoadControl {
        // TiViMate-style aggressive buffers for fast zapping, or the user's
        // stable profile. Low latency trades rebuffer resilience for startup
        // speed, which is the right call while zapping through a 20k list.
        val profile = bufferProfile(
            lowLatencyMode = settings.lowLatencyMode,
            bufferSizeMs = settings.bufferSizeMs,
            rewindMb = settings.liveRewindMb,
        )
        val delegate = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ profile.minBufferMs,
                /* maxBufferMs = */ profile.maxBufferMs,
                /* bufferForPlaybackMs = */ profile.playbackMs,
                /* bufferForPlaybackAfterRebufferMs = */ profile.rebufferMs,
            )
            .setTargetBufferBytes(profile.targetBytes)
            // Retaining from the keyframe is what makes a rewind land instantly
            // instead of hunting for the previous I-frame.
            .setBackBuffer(profile.backBufferMs, true)
            .build()
        return AdaptiveLoadControl(
            delegate = delegate,
            playbackMs = profile.playbackMs,
            rebufferMs = profile.rebufferMs,
            backBufferUs = profile.backBufferMs * 1_000L,
        )
    }

    private fun renderersFactory(): DefaultRenderersFactory {
        // A delay or the live stages need their own audio sink; with neither
        // the stock path is used. The live stages go first so the lip-sync
        // delay remains the last word on timing.
        val processors = buildList<AudioProcessor> {
            liveAudioProcessor?.let { add(it) }
            if (settings.audioDelayMs > 0) add(AudioDelayProcessor(settings.audioDelayMs))
        }
        val factory = if (processors.isEmpty()) {
            DefaultRenderersFactory(context)
        } else {
            DelayRenderersFactory(context, processors.toTypedArray())
        }
        factory
            .setEnableDecoderFallback(true)
            // The selector reads the per-channel choice, which can change
            // between channels without rebuilding the player.
            .setMediaCodecSelector(dynamicSelector())
            .forceEnableMediaCodecAsynchronousQueueing()
        return factory
    }

    /**
     * Hardware decoders first unless this channel asked for software (or the
     * global setting does). If a codec has no software decoder at all the full
     * list is kept, so playback still has a chance.
     */
    private fun dynamicSelector(): MediaCodecSelector = MediaCodecSelector { mimeType, secure, tunneling ->
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
        if (!softwareOnly) {
            all
        } else {
            all.filterNot { info -> isHardwareDecoder(info) }.ifEmpty { all }
        }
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
    /** Bytes the allocator may hold: the forward buffer and the rewind share it. */
    val targetBytes: Int,
)

internal fun bufferProfile(
    lowLatencyMode: Boolean,
    bufferSizeMs: Int,
    rewindMb: Int = 0,
): BufferProfile {
    // How much live the television can jump back. The megabytes are the knob the
    // viewer sets; the duration is generous on purpose, so the byte budget is
    // what bounds the buffer (64 MB is about two minutes at 4 Mbps).
    val rewindBytes = (rewindMb.coerceIn(0, 512) * 1024 * 1024)
    val rewindMs = if (rewindMb > 0) 15 * 60_000 else 0
    return if (lowLatencyMode) {
        BufferProfile(
            minBufferMs = 1_000,
            maxBufferMs = 2_500,
            playbackMs = 500,
            rebufferMs = 750,
            // A zero back buffer leaves no cushion for a seek or a hiccup; a few
            // seconds are cheap and keep the recovery path usable.
            backBufferMs = if (rewindMs > 0) rewindMs else 5_000,
            targetBytes = rewindBytes.coerceAtLeast(MIN_BUFFER_BYTES),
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
            backBufferMs = if (rewindMs > 0) rewindMs else 120_000,
            targetBytes = rewindBytes.coerceAtLeast(MIN_BUFFER_BYTES),
        )
    }
}

/** The floor the allocator keeps even with rewinding off: a few seconds of video. */
private const val MIN_BUFFER_BYTES = 16 * 1024 * 1024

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

/**
 * How long an ended live window waits before its next automatic reopen.
 *
 * Zero means the recovery cooldown already expired and the retry may run now;
 * otherwise it is the exact remainder, so the retry never fires early and never
 * spins. It shares [StallDetector.RECOVERY_COOLDOWN_MS] with the watchdog: one
 * automatic recovery per cooldown, whichever path notices first.
 */
internal fun endedRetryDelayMs(nowMs: Long, lastRecoveryMs: Long): Long =
    if (StallDetector.canRecover(nowMs, lastRecoveryMs)) {
        0L
    } else {
        StallDetector.RECOVERY_COOLDOWN_MS - (nowMs - lastRecoveryMs)
    }

/**
 * What an HTTP refusal means for an IPTV provider: 401/403 is the connection
 * limit or bad credentials, 456 a country/ISP block, 458/461 a dead account.
 */
internal fun httpFailureHint(responseCode: Int): String? = when (responseCode) {
    401, 403 -> "The provider refused the stream (HTTP $responseCode). Wrong credentials, an expired account or every connection in use."
    456 -> "The provider blocks this country or network (HTTP 456)."
    458, 461 -> "The provider rejected the account (HTTP $responseCode). Refresh the playlist or contact the provider."
    429 -> "Too many requests at once (HTTP 429). Wait a moment and retry."
    else -> null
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
/** The provider went quiet for longer than the recovery budget allows. */
internal const val STREAM_STOPPED_MESSAGE =
    "The provider stopped sending video. Try again or pick another source."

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
    // Panels refuse with HTTP codes that all look the same in the player. The
    // number is the only clue, so it is turned into an actionable sentence.
    val httpCode = (cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
        ?.responseCode
    httpCode?.let { code -> httpFailureHint(code)?.let { return it } }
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
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        -> "The device could not decode this stream. Try software decoding in Settings."

        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        -> "The device could not play this stream's audio. Try software decoding in Settings."

        PlaybackException.ERROR_CODE_CONCURRENT_STREAM_LIMIT ->
            "The provider's connection limit was reached. Close another player or try later."

        PlaybackException.ERROR_CODE_TIMEOUT ->
            "The stream took too long to answer. Check the connection or the provider."

        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ->
            "The stream fell behind the live window and had to restart."

        // The generic sentence keeps the numeric code so a report can be
        // diagnosed without a logcat.
        else -> message?.takeIf { it.isNotBlank() } ?: "Playback failed (code $errorCode)."
    }
}
