package com.iptvplayer.core.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.PlaybackException
import com.iptvplayer.core.account.AccountHealth
import com.iptvplayer.core.account.AccountRefresher
import com.iptvplayer.core.account.AccountSnapshot
import com.iptvplayer.core.common.CatchupResolver
import com.iptvplayer.core.common.CatchupTemplate
import com.iptvplayer.core.common.RadioDetector
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.RadioStation
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.model.WatchHistory
import com.iptvplayer.core.data.prefs.ImagePreset
import com.iptvplayer.core.data.prefs.PlaybackEngine
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.SeriesRepository
import com.iptvplayer.core.data.repo.StreamSourceRepository
import com.iptvplayer.core.data.repo.StreamStatsRepository
import com.iptvplayer.core.data.repo.WatchHistoryRepository
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.security.ParentalGate
import com.iptvplayer.core.player.ExternalPlayer
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.player.PlaybackLadder
import com.iptvplayer.core.player.PlaybackReload
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlaybackTuning
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.core.player.SourceHistory
import com.iptvplayer.core.player.SourceObservation
import com.iptvplayer.core.player.SourceStats
import com.iptvplayer.core.player.StreamInfo
import com.iptvplayer.core.player.TrackChoice
import com.iptvplayer.core.player.radio.RadioAudioEngine
import com.iptvplayer.core.player.radio.RadioDelayProcessor
import com.iptvplayer.core.work.RecordingManager
import com.iptvplayer.feature.player.RecentChannels
import com.iptvplayer.feature.player.SourceHistoryEntry
import com.iptvplayer.feature.player.permittedLiveChannel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Transport-level state: changes only on real playback events. */
data class TransportState(
    val status: PlaybackStatus = PlaybackStatus.Idle,
    val isLive: Boolean = true,
    /** False for a live stream with no DVR window: nothing to rewind into. */
    val seekable: Boolean = false,
) {
    val isPlaying: Boolean get() = status == PlaybackStatus.Playing
    val isBusy: Boolean get() = status == PlaybackStatus.Buffering
    val hasError: Boolean get() = status is PlaybackStatus.Failed
}

/** Slow telemetry: roughly 1 Hz, read only by the info panel. */
data class MediaStats(
    val timeshiftEdgeMs: Long = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val attempt: Int = 0,
    val error: PlaybackException? = null,
    val isCasting: Boolean = false,
    val info: StreamInfo = StreamInfo(),
    val droppedFrames: Int = 0,
    val decoderName: String? = null,
    val matchDisplayFrameRate: Boolean = true,
)

/** Audio/subtitle choices, updated when the player reports its tracks. */
data class TrackState(
    val audioTracks: List<TrackChoice> = emptyList(),
    val textTracks: List<TrackChoice> = emptyList(),
)

/** Inputs that decide which live channels and recents a profile may see. */
private data class SessionConstraints(
    val profileId: Long,
    val hasPin: Boolean,
    val categoriesUnlocked: Boolean,
    val lockedCategoryIds: Set<Long>,
)

/**
 * The app-scoped owner of playback.
 *
 * One instance lives for the whole process and owns the single active
 * [IptvPlayer], its timeshift session and the [PlaybackHandle] owner token that
 * projects it to the media controls. Screens are views of this session:
 * leaving a player screen does not release the player, and starting a new
 * stream reuses or replaces it under one owner instead of letting two
 * ViewModels fight over global state.
 *
 * Commands are validated on the main thread because ExoPlayer only accepts
 * calls on the thread that created it. The state flows are safe to read from
 * any thread.
 */
@Singleton
class PlaybackSessionController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val playerFactory: IptvPlayerFactory,
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository,
    private val epg: EpgRepository,
    private val series: SeriesRepository,
    private val playlists: PlaylistRepository,
    private val recording: RecordingManager,
    private val pipController: PipController,
    private val history: WatchHistoryRepository,
    private val streamSources: StreamSourceRepository,
    private val streamStats: StreamStatsRepository,
    private val accountRefresher: AccountRefresher,
    private val parentalGate: ParentalGate = ParentalGate(settings),
) {

    /** App-scoped work: the session outlives every screen that observes it. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _stream = MutableStateFlow<Stream?>(null)
    val stream: StateFlow<Stream?> = _stream.asStateFlow()

    private val _episode = MutableStateFlow<Episode?>(null)
    val episode: StateFlow<Episode?> = _episode.asStateFlow()

    private val _seriesTitle = MutableStateFlow<String?>(null)
    val seriesTitle: StateFlow<String?> = _seriesTitle.asStateFlow()

    private val _episodeList = MutableStateFlow<List<Episode>>(emptyList())
    val episodeList: StateFlow<List<Episode>> = _episodeList.asStateFlow()

    private val _channelList = MutableStateFlow<List<Stream>>(emptyList())
    val channelList: StateFlow<List<Stream>> = _channelList.asStateFlow()

    private val recentTracker = RecentChannels()
    private val _recentChannels = MutableStateFlow<List<Stream>>(emptyList())
    val recentChannels: StateFlow<List<Stream>> = _recentChannels.asStateFlow()
    @Volatile private var activeProfileId: Long = 0L

    private val _now = MutableStateFlow<EpgProgram?>(null)
    val now: StateFlow<EpgProgram?> = _now.asStateFlow()

    private val _next = MutableStateFlow<EpgProgram?>(null)
    val next: StateFlow<EpgProgram?> = _next.asStateFlow()

    private val _accountHint = MutableStateFlow<String?>(null)
    val accountHint: StateFlow<String?> = _accountHint.asStateFlow()

    private val _player = MutableStateFlow<IptvPlayer?>(null)
    val player: StateFlow<IptvPlayer?> = _player.asStateFlow()

    private val _transport = MutableStateFlow(TransportState())
    val transport: StateFlow<TransportState> = _transport.asStateFlow()

    private val _stats = MutableStateFlow(MediaStats())
    val stats: StateFlow<MediaStats> = _stats.asStateFlow()

    private val _tracks = MutableStateFlow(TrackState())
    val tracks: StateFlow<TrackState> = _tracks.asStateFlow()

    private val _sourceHistory = MutableStateFlow<List<SourceHistoryEntry>>(emptyList())
    val sourceHistory: StateFlow<List<SourceHistoryEntry>> = _sourceHistory.asStateFlow()

    /** Leaf state: ticks every 500 ms while a stream plays. */
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()

    private val _bufferedPosition = MutableStateFlow(0L)
    val bufferedPosition: StateFlow<Long> = _bufferedPosition.asStateFlow()

    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    // ------------------------------------------------------- radio sync state

    /** The picture volume the radio muted, or null while the picture has its audio. */
    private var radioSavedVolume: Float? = null

    private val radioVideoAudio = object : RadioVideoAudio {
        override fun mute() {
            val player = _player.value ?: return
            // Only the first mute remembers the volume: a player rebuilt under
            // an active radio must not save its own 0 as the one to restore.
            if (radioSavedVolume == null) radioSavedVolume = player.activePlayer.volume
            player.setVolume(0f)
        }

        override fun restore() {
            val volume = radioSavedVolume ?: return
            radioSavedVolume = null
            _player.value?.setVolume(volume)
        }
    }

    private val radioController = RadioSyncController(
        // The engine is audio-only and created only when radio sync starts: a
        // viewer who never turns it on pays nothing for it.
        engineFactory = { RadioEngineAdapter(RadioAudioEngine(context)) },
        videoAudio = radioVideoAudio,
        persistDelay = { channelId, delayMs ->
            scope.launch { settings.setRadioDelayMs(channelId, delayMs) }
        },
    )

    /** Radio sync for the overlay: off, or the station, its delay and its hold. */
    val radioSync: StateFlow<RadioSyncState> = radioController.state

    /** True while there is a stream or episode loaded in the session. */
    val isActive: Boolean get() = _stream.value != null || _episode.value != null

    /** Position read on demand by remote control, instead of a ticking flow. */
    fun positionMs(): Long = _position.value

    private var handleOwner: PlaybackHandle.Owner? = null
    private val switchLock = Mutex()
    private val playerLock = Mutex()
    // Main-thread ordering of live tunes. Every user tune takes a new
    // generation and names its target; slower work from an older tune is
    // dropped, and stop retires everything still in flight. pendingTuneId is
    // the target the viewer last asked for, even before its lookup finishes,
    // so next/previous advance from it instead of replaying the same channel.
    // Volatile because channel list publications run off-main too.
    private var tuneGeneration = 0L
    @Volatile private var pendingTuneId: Long? = null
    private var playbackJob: Job? = null
    private var positionJob: Job? = null
    private var epgJob: Job? = null
    private var channelListJob: Job? = null
    private var channelCatalogJob: Job? = null
    private var statsJob: Job? = null
    private var seriesMetaJob: Job? = null
    private var sessionObserverJob: Job? = null
    private var observedPlaylistId: Long? = null
    private val channelStateLock = Any()
    private val sourceHistoryMutex = Mutex()
    private val sourceHistoryStores = mutableMapOf<Pair<Long, Long>, SourceHistory>()
    @Volatile private var activeSourceHistory: ActiveSourceHistory? = null
    @Volatile private var currentSourceUrls: List<String> = emptyList()

    private data class ActiveSourceHistory(
        val profileId: Long,
        val playlistId: Long,
        val store: SourceHistory,
    )

    // Category of the channel on screen, accepted only when a tune really
    // becomes the playing one. A tune's own category travels with it in the
    // meantime, so a failed or superseded tune never re-filters the current
    // channel's zapping list. Volatile because publications run off-main too.
    @Volatile private var selectedCategoryId: Long? = null
    @Volatile private var cachedChannelKey: Pair<Long, StreamKind>? = null
    @Volatile private var cachedChannels: List<Stream> = emptyList()
    // Live channels of the current playlist that passed visibility and parental
    // checks, before any browsed-category filter. Recents are not scoped to the
    // category the viewer happens to be browsing.
    @Volatile private var permittedChannelsCache: List<Stream> = emptyList()
    private var channelCacheGeneration = 0L
    private var hintStreamId: Long? = null
    private var resumeWhenVisible = false
    private var backgrounded = false
    private var backgroundStarted = false
    private var watchKey: String? = null

    // ------------------------------------------------------------ commands

    /** Starts the channel/movie of a player route. Explicit user navigation. */
    fun startStream(
        streamId: Long,
        categoryId: Long? = null,
        catchupStartUtc: Long? = null,
        catchupEndUtc: Long? = null,
    ) {
        requireMainThread()
        val generation = beginTune(streamId)
        scope.launch {
            val start = catalog.channel(streamId)
            if (start == null) {
                if (isCurrentTune(generation)) {
                    pendingTuneId = null
                    markFailed()
                }
                return@launch
            }
            val target = if (catchupStartUtc != null && catchupEndUtc != null) {
                val playlist = playlists.playlist(start.playlistId)
                val archive = CatchupResolver.resolve(
                    type = start.catchupType,
                    liveUrl = start.streamUrl,
                    source = start.catchupSource,
                    startUtcMs = catchupStartUtc,
                    endUtcMs = catchupEndUtc,
                    nowUtcMs = System.currentTimeMillis(),
                    channel = start.epgKey ?: start.uid,
                    id = start.remoteId ?: start.uid,
                    login = playlist?.username.orEmpty(),
                    password = playlist?.password.orEmpty(),
                )
                if (archive != null) {
                    start.copy(streamUrl = CatchupTemplate.absolute(archive, start.streamUrl))
                } else {
                    start
                }
            } else {
                start
            }
            // An adopted multiview tile is already playing this exact source:
            // finishing its handoff must not restart it. A different catch-up
            // window, or live versus archive, is a different target.
            if (
                _stream.value?.id == target.id &&
                _stream.value?.streamUrl == target.streamUrl &&
                _episode.value == null
            ) {
                // No switch follows: the channel is already the playing one,
                // so its category is accepted now unless a newer tune won.
                if (isCurrentTune(generation)) acceptCategory(categoryId)
                return@launch
            }
            if (!isCurrentTune(generation)) return@launch
            switchTo(target, generation = generation, categoryId = categoryId, applyCategory = true)
        }
    }

    /** Starts one episode of a series. Explicit user navigation. */
    fun startEpisode(episodeId: Long) {
        requireMainThread()
        scope.launch {
            val target = series.episode(episodeId)
            if (target == null) {
                markFailed()
                return@launch
            }
            if (_episode.value?.id == episodeId && _stream.value == null) return@launch
            switchToEpisode(target)
        }
    }

    /** Route with no playable content: reports the same error the UI expects. */
    fun markFailed(message: String = "") {
        requireMainThread()
        _transport.value = TransportState(status = PlaybackStatus.Failed(message))
    }

    /**
     * Takes over a player that another owner (Multiview) was already decoding,
     * so fullscreen keeps the same player instead of creating a second one.
     */
    fun adopt(stream: Stream, existing: IptvPlayer, releasePrevious: Boolean = true) {
        requireMainThread()
        if (_player.value === existing && _stream.value?.id == stream.id) return
        // Reserved now, like stop: a tune issued while adoption waits for the
        // switch lock is newer, and the handoff must not drop it.
        beginTune(stream.id)
        scope.launch {
            switchLock.withLock {
                if (_player.value === existing && _stream.value?.id == stream.id) return@withLock
                // Adopting another channel's player ends radio sync on the old one.
                radioController.onChannelChanged(stream.id)
                persistProgress()
                ensureHandle()
                recording.stop()
                if (_player.value !== existing) {
                    cancelPlayerJobs()
                    if (releasePrevious) _player.value?.release()
                }
                loadContext(stream)
                _stream.value = stream
                _episode.value = null
                watchKey = if (stream.kind != StreamKind.LIVE) {
                    WatchHistory.streamKey(stream.id)
                } else {
                    null
                }
                publishStream(stream)
                recordRecentTune(stream)
                _player.value = existing
                attachPlayer(existing)
                loadSourceHistoryFor(stream)
                val wasPlaying = existing.activePlayer.playWhenReady
                maybeStartBackgroundService(stream)
                enforceBackgroundPlayback(wasPlaying)
                sampleQuality(stream)
            }
        }
    }

    fun play() {
        requireMainThread()
        _player.value?.activePlayer?.play()
    }

    fun pause() {
        requireMainThread()
        _player.value?.activePlayer?.pause()
    }

    fun togglePlayPause() {
        requireMainThread()
        val player = _player.value?.activePlayer ?: return
        // Follow the session's own transport state, not the raw Media3 flag:
        // it is the same state the notification and the remote read.
        if (_playing.value) player.pause() else player.play()
    }

    fun next() {
        requireMainThread()
        zap(1)
    }

    fun previous() {
        requireMainThread()
        zap(-1)
    }

    fun zapTo(target: Stream) {
        requireMainThread()
        if (target.id == _stream.value?.id) {
            // Re-selecting what is already on screen retires a pending tune:
            // the viewer's last choice is this channel, with no restart.
            tuneGeneration++
            pendingTuneId = null
            return
        }
        val generation = beginTune(target.id)
        scope.launch { switchTo(target, generation = generation) }
    }

    /**
     * Selects a live channel by id from the playlist's permitted channels,
     * including categories hidden by the current browse filter. Re-resolving
     * against the live policy prevents a stale row or recent card from tuning
     * a hidden, locked or other-playlist channel.
     */
    fun zapToChannel(streamId: Long) {
        requireMainThread()
        scope.launch {
            val current = _stream.value ?: return@launch
            if (current.kind != StreamKind.LIVE) return@launch
            val generation = beginTune(streamId)
            val live = playlistChannels(current.playlistId, StreamKind.LIVE)
            val target = permittedChannels(current.playlistId, StreamKind.LIVE, live)
                .firstOrNull { it.id == streamId }
            if (target == null) {
                if (isCurrentTune(generation)) pendingTuneId = null
                return@launch
            }
            // A newer tune while the permission lookup was in flight wins.
            if (!isCurrentTune(generation)) return@launch
            if (_stream.value?.id != current.id) return@launch
            if (target.id == current.id) return@launch
            switchTo(target, generation = generation)
        }
    }

    fun zapToEpisode(target: Episode) {
        requireMainThread()
        if (target.id == _episode.value?.id) return
        scope.launch { switchToEpisode(target) }
    }

    fun seekTo(positionMs: Long) {
        requireMainThread()
        _player.value?.activePlayer?.seekTo(positionMs)
    }

    /** Seeks by [deltaMs], bounded by the buffer while watching live. */
    fun seekBy(deltaMs: Long) {
        requireMainThread()
        val upper = if (_stream.value?.kind == StreamKind.LIVE) {
            _bufferedPosition.value.takeIf { it > 0 } ?: Long.MAX_VALUE
        } else {
            Long.MAX_VALUE
        }
        seekTo((_position.value + deltaMs).coerceIn(0L, upper))
    }

    fun goLive() {
        requireMainThread()
        _player.value?.seekToLiveEdge()
    }

    fun setVolume(value: Float) {
        requireMainThread()
        _player.value?.setVolume(value.coerceIn(0f, 1f))
    }

    fun retry() {
        requireMainThread()
        _player.value?.retry()
    }

    fun retryNextSource() {
        requireMainThread()
        _player.value?.retryNextSource()
    }

    fun selectAudioTrack(choice: TrackChoice) {
        requireMainThread()
        _player.value?.selectAudioTrack(choice)
        _stream.value?.let { stream ->
            scope.launch { catalog.setStreamPreferences(stream, audioLanguage = choice.language) }
        }
    }

    fun selectTextTrack(choice: TrackChoice?) {
        requireMainThread()
        _player.value?.selectTextTrack(choice)
        _stream.value?.let { stream ->
            scope.launch { catalog.setStreamPreferences(stream, subtitleLanguage = choice?.language) }
        }
    }

    fun addExternalSubtitle(uri: android.net.Uri, mime: String?, language: String?) {
        requireMainThread()
        _player.value?.addExternalSubtitle(uri, mime, language)
    }

    fun setSpeed(value: Float) {
        requireMainThread()
        _speed.value = value
        _player.value?.setSpeed(value)
    }

    fun setVideoSharpening(value: Boolean) {
        requireMainThread()
        scope.launch { settings.setVideoSharpening(value) }
        _player.value?.setVideoSharpening(value)
    }

    fun setImagePreset(value: ImagePreset) {
        requireMainThread()
        scope.launch { settings.setImagePreset(value) }
        _player.value?.setImagePreset(value)
    }

    /** Rebuilds the pipeline in place when audio delay changes. */
    fun setAudioDelay(ms: Int) {
        requireMainThread()
        scope.launch {
            val snapshot = settings.settings.first()
            val current = PlaybackTuning(snapshot.audioDelayMs, snapshot.useHardwareDecoding)
            if (!PlaybackReload.needsReload(current, current.copy(audioDelayMs = ms))) return@launch
            settings.setAudioDelay(ms)
            reloadPlayer()
        }
    }

    // ------------------------------------------------------------ radio sync

    /**
     * Starts [station] as the radio of the live channel on screen, muting the
     * picture. The delay saved for the channel is loaded first; asking again
     * for the station that is already on is a no-op.
     */
    fun startRadio(station: RadioStation) {
        requireMainThread()
        val stream = _stream.value ?: return
        if (stream.kind != StreamKind.LIVE) return
        if (radioController.state.value.station?.id == station.id) return
        scope.launch {
            val delayMs = settings.radioDelayMs(stream.id)
            // The viewer tuned away while the saved delay was loading.
            if (_stream.value?.id != stream.id) return@launch
            radioController.start(station, stream.id, delayMs)
            radioController.onPicturePlaying(_playing.value)
        }
    }

    /** Stops radio sync and gives the picture its audio back. */
    fun stopRadio() {
        requireMainThread()
        radioController.stop()
    }

    /** Moves the radio delay on the engine's half-second grid, saving it. */
    fun setRadioDelay(ms: Int) {
        requireMainThread()
        radioController.setDelayMs(ms)
    }

    /** Dismisses the radio failure notice once it has been read. */
    fun clearRadioError() {
        requireMainThread()
        radioController.clearError()
    }

    /** Rebuilds the pipeline in place when hardware decoding changes. */
    fun setHardwareDecoding(value: Boolean) {
        requireMainThread()
        scope.launch {
            val snapshot = settings.settings.first()
            val current = PlaybackTuning(snapshot.audioDelayMs, snapshot.useHardwareDecoding)
            if (!PlaybackReload.needsReload(current, current.copy(hardwareDecoding = value))) return@launch
            settings.setHardwareDecoding(value)
            reloadPlayer()
        }
    }

    /**
     * Called when the player screen leaves the foreground. Background audio
     * keeps running when its foreground service was started; otherwise the
     * stream pauses and [onForeground] resumes it.
     */
    fun onBackground() {
        requireMainThread()
        backgrounded = true
        scope.launch { persistProgress() }
        if (backgroundStarted) {
            resumeWhenVisible = false
            return
        }
        val active = _player.value ?: return
        resumeWhenVisible = active.activePlayer.playWhenReady
        active.activePlayer.pause()
    }

    fun onForeground() {
        requireMainThread()
        backgrounded = false
        if (!resumeWhenVisible) return
        resumeWhenVisible = false
        _player.value?.activePlayer?.play()
    }

    /** Stops playback for good. Only an explicit user action (or handoff) calls this. */
    fun stop() {
        stopTracked()
    }

    /**
     * Test-only handle on [stop]'s work. Teardown awaits the real completion of
     * a stop queued behind an in-flight switch instead of guessing with idles.
     */
    @androidx.annotation.VisibleForTesting
    internal fun stopTracked(): Job {
        requireMainThread()
        // Retire every tune still in flight: a lookup that resumes after the
        // stop must not start playback again.
        tuneGeneration++
        pendingTuneId = null
        return scope.launch {
            switchLock.withLock {
                stopInternal()
            }
        }
    }

    /** Test-only: ends the app-scoped session scope so teardown can drain it. */
    @androidx.annotation.VisibleForTesting
    internal fun cancelScopeForTest() {
        scope.cancel()
    }

    suspend fun findByNumber(number: Int): Stream? {
        val playlistId = _stream.value?.playlistId ?: return null
        val live = playlistChannels(playlistId, StreamKind.LIVE)
        return permittedChannels(playlistId, StreamKind.LIVE, live)
            .firstOrNull { (it.manualNumber ?: it.channelNumber) == number }
    }

    /** Now/next for one channel, through the existing guide read with offsets. */
    suspend fun guideNowNext(stream: Stream): Pair<EpgProgram?, EpgProgram?> = epg.nowNext(stream)

    // ------------------------------------------------------------ session internals

    private fun requireMainThread() {
        check(Looper.getMainLooper().isCurrentThread) {
            "PlaybackSessionController commands must run on the main thread"
        }
    }

    /** Takes the next tune generation and remembers the target it is for. */
    private fun beginTune(targetId: Long): Long = synchronized(channelStateLock) {
        // The target and the generation change together, so a concurrent
        // publication never sees one without the other.
        pendingTuneId = targetId
        ++tuneGeneration
    }

    private fun isCurrentTune(generation: Long): Boolean = generation == tuneGeneration

    /**
     * The tune reached the playing channel: its category replaces the accepted
     * one. Until then it stays a pending intent, so a tune that fails or is
     * superseded never changes the category of the channel on screen.
     */
    private fun acceptCategory(categoryId: Long?) {
        synchronized(channelStateLock) { selectedCategoryId = categoryId }
    }

    private fun ensureHandle() {
        if (handleOwner?.isActive == true) return
        handleOwner = PlaybackHandle.install(
            actions = PlaybackHandle.Actions(
                play = { play() },
                pause = { pause() },
                next = { next() },
                previous = { previous() },
                seek = { position -> seekTo(position) },
                stop = { pause() },
            ),
            positionMs = { _position.value },
        )
    }

    private fun publishStream(stream: Stream?) {
        _stream.value = stream
        // Clear the old programme with the new identity, before any suspension:
        // recordRecentTune below reads settings and must not leave the previous
        // channel's now/next visible over the new one.
        _now.value = null
        _next.value = null
        if (stream == null || stream.kind != StreamKind.LIVE) {
            stopSessionObserver()
            synchronized(channelStateLock) { _recentChannels.value = emptyList() }
        } else {
            observeLiveSession(stream)
        }
        val nowPlaying = stream?.let {
            NowPlaying(it.id, it.displayName, it.streamUrl, it.kind)
        }
        _nowPlaying.value = nowPlaying
        handleOwner?.setNowPlaying(nowPlaying)
    }

    private fun observeLiveSession(target: Stream) {
        if (sessionObserverJob?.isActive == true && observedPlaylistId == target.playlistId) return
        sessionObserverJob?.cancel()
        observedPlaylistId = target.playlistId
        val playlistId = target.playlistId
        // Bound to the active live session, and started off-main so test setup
        // using runBlocking never waits on a DataStore collection launched from
        // the constructor.
        sessionObserverJob = scope.launch(Dispatchers.IO) {
            try {
                combine(
                    settings.settings.map { value ->
                        (value.activeProfileId ?: 0L) to !value.parentalPin.isNullOrBlank()
                    },
                    parentalGate.categoriesUnlocked,
                    catalog.allCategories(StreamKind.LIVE, playlistId),
                ) { profile, unlocked, categories ->
                    val (profileId, hasPin) = profile
                    SessionConstraints(
                        profileId = profileId,
                        hasPin = hasPin,
                        categoriesUnlocked = unlocked,
                        lockedCategoryIds = categories.filter { it.locked }.map { it.id }.toSet(),
                    )
                }
                    .distinctUntilChanged()
                    .collect { constraints -> applySessionConstraints(playlistId, constraints) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Keep the last safe permission snapshot if an observation fails.
            }
        }
    }

    private fun stopSessionObserver() {
        sessionObserverJob?.cancel()
        sessionObserverJob = null
        observedPlaylistId = null
    }

    private suspend fun applySessionConstraints(playlistId: Long, constraints: SessionConstraints) {
        var profileChanged = false
        synchronized(channelStateLock) {
            if (activeProfileId != constraints.profileId) {
                activeProfileId = constraints.profileId
                profileChanged = true
                // Old-profile history must vanish at once, without another tune.
                refreshRecentChannelsLocked()
            }
        }
        if (profileChanged) {
            val live = _stream.value
            if (live != null && live.kind == StreamKind.LIVE && live.playlistId == playlistId) {
                // Never show or record the previous profile while its
                // replacement history loads on the IO dispatcher.
                activeSourceHistory = null
                _sourceHistory.value = emptyList()
                reloadSourceHistory(live)
            } else if (live == null || live.kind != StreamKind.LIVE) {
                activeSourceHistory = null
                _sourceHistory.value = emptyList()
            }
        }
        val current = _stream.value
        if (current == null || current.kind != StreamKind.LIVE || current.playlistId != playlistId) {
            return
        }
        if (cachedChannelKey != (playlistId to StreamKind.LIVE)) return
        val permitted = runCatching {
            cachedChannels.filter {
                permittedLiveChannel(
                    it,
                    constraints.lockedCategoryIds,
                    constraints.hasPin,
                    constraints.categoriesUnlocked,
                )
            }
        }.getOrElse { emptyList() }
        synchronized(channelStateLock) {
            val stillCurrent = _stream.value
            if (stillCurrent != null &&
                stillCurrent.kind == StreamKind.LIVE &&
                stillCurrent.playlistId == playlistId
            ) {
                publishChannelList(stillCurrent, permitted)
            }
        }
    }

    private suspend fun recordRecentTune(target: Stream) {
        if (target.kind != StreamKind.LIVE) {
            synchronized(channelStateLock) { _recentChannels.value = emptyList() }
            return
        }
        val profileId = runCatching { settings.settings.first().activeProfileId ?: 0L }.getOrNull()
        if (profileId == null) {
            synchronized(channelStateLock) { _recentChannels.value = emptyList() }
            return
        }
        synchronized(channelStateLock) {
            activeProfileId = profileId
            recentTracker.record(profileId, target.playlistId, target.id)
            refreshRecentChannelsLocked()
        }
    }

    private fun refreshRecentChannelsLocked() {
        val current = _stream.value
        if (current == null || current.kind != StreamKind.LIVE) {
            _recentChannels.value = emptyList()
            return
        }
        val permitted = permittedChannelsCache
            .filter { it.playlistId == current.playlistId && it.kind == StreamKind.LIVE }
            .associateBy { it.id }
        val previous = recentTracker.previous(activeProfileId, current.playlistId, excluding = current.id)
        _recentChannels.value = previous.mapNotNull { permitted[it] }.distinctBy { it.id }
    }

    private suspend fun permittedChannels(
        playlistId: Long,
        kind: StreamKind,
        channels: List<Stream>,
    ): List<Stream> {
        if (kind != StreamKind.LIVE) return channels
        return runCatching {
            val hasPin = parentalGate.hasPin()
            val unlocked = parentalGate.categoriesUnlocked.value
            val locked = if (hasPin && !unlocked) {
                catalog.allCategories(StreamKind.LIVE, playlistId)
                    .first()
                    .filter { it.locked }
                    .map { it.id }
                    .toSet()
            } else {
                emptySet()
            }
            channels.filter { permittedLiveChannel(it, locked, hasPin, unlocked) }
        }.getOrElse { emptyList() }
    }

    private fun attachPlayer(created: IptvPlayer) {
        created.onSourceObservation = { observation -> onSourceObservation(observation) }
        playbackJob?.cancel()
        playbackJob = scope.launch {
            created.state.collect { state -> publishState(state) }
        }
        positionJob?.cancel()
        positionJob = scope.launch {
            var ticks = 0
            while (true) {
                val p = _player.value?.activePlayer
                if (p != null) {
                    _position.value = p.currentPosition
                    _bufferedPosition.value = p.bufferedPosition
                }
                // Persist every 10 s: often enough to survive a process death,
                // rare enough to stay off the write path during playback.
                ticks++
                if (ticks % 20 == 0) persistProgress()
                delay(500)
            }
        }
    }

    private fun cancelPlayerJobs() {
        playbackJob?.cancel()
        playbackJob = null
        positionJob?.cancel()
        positionJob = null
    }

    private fun cancelContextJobs() {
        epgJob?.cancel()
        epgJob = null
        channelListJob?.cancel()
        channelListJob = null
        channelCatalogJob?.cancel()
        channelCatalogJob = null
        statsJob?.cancel()
        statsJob = null
        seriesMetaJob?.cancel()
        seriesMetaJob = null
    }

    private fun publishState(state: PlayerState) {
        _transport.value = TransportState(
            status = state.status,
            isLive = state.isLive,
            seekable = state.seekable,
        )
        _stats.value = MediaStats(
            timeshiftEdgeMs = state.timeshiftEdgeMs,
            videoWidth = state.videoWidth,
            videoHeight = state.videoHeight,
            attempt = state.attempt,
            error = state.error,
            isCasting = state.isCasting,
            info = state.info,
            droppedFrames = state.droppedFrames,
            decoderName = state.decoderName,
            matchDisplayFrameRate = state.matchDisplayFrameRate,
        )
        _tracks.value = TrackState(
            audioTracks = state.audioTracks,
            textTracks = state.textTracks,
        )
        _playing.value = state.isPlaying
        // The radio follows the picture: it holds while the video pauses,
        // rebuffers or loses its window, and comes back when it plays again.
        radioController.onPicturePlaying(state.isPlaying)
        handleOwner?.setPlaying(state.isPlaying)

        pipController.updatePlayback(
            isPlaying = state.isPlaying,
            videoWidth = state.videoWidth,
            videoHeight = state.videoHeight,
        )
        val terminal = state.status == PlaybackStatus.Paused ||
            state.status == PlaybackStatus.Ended ||
            state.status is PlaybackStatus.Failed
        if (backgroundStarted && terminal) stopBackgroundService()
        if (state.status == PlaybackStatus.Ended) {
            watchKey?.let { key ->
                scope.launch { history.clear(key) }
            }
        }
        val failed = state.status is PlaybackStatus.Failed
        val stream = _stream.value
        if (failed && stream != null && hintStreamId != stream.id) {
            hintStreamId = stream.id
            scope.launch { _accountHint.value = buildAccountHint(stream) }
        }
    }

    private fun stopBackgroundService() {
        if (!backgroundStarted) return
        backgroundStarted = false
        PlaybackService.stop(context)
    }

    private fun stopInternal() {
        // Before the player goes: the radio gives the picture its volume back
        // and releases its own engine, so nothing is left holding audio.
        radioController.release()
        stopSessionObserver()
        cancelContextJobs()
        cancelPlayerJobs()
        recording.stop()
        _player.value?.release()
        _player.value = null
        stopBackgroundService()
        handleOwner?.release()
        handleOwner = null
        pipController.clearPlayback()
        hintStreamId = null
        resumeWhenVisible = false
        backgrounded = false
        watchKey = null
        selectedCategoryId = null
        channelCacheGeneration++
        cachedChannelKey = null
        cachedChannels = emptyList()
        synchronized(channelStateLock) {
            _stream.value = null
            _episode.value = null
            _seriesTitle.value = null
            _episodeList.value = emptyList()
            permittedChannelsCache = emptyList()
            _channelList.value = emptyList()
            _recentChannels.value = emptyList()
            _now.value = null
            _next.value = null
        }
        _accountHint.value = null
        _transport.value = TransportState()
        _stats.value = MediaStats()
        _tracks.value = TrackState()
        _sourceHistory.value = emptyList()
        currentSourceUrls = emptyList()
        activeSourceHistory = null
        _position.value = 0L
        _bufferedPosition.value = 0L
        _speed.value = 1f
        _playing.value = false
        _nowPlaying.value = null
    }

    private fun zap(offset: Int) {
        val episodes = _episodeList.value
        if (episodes.isNotEmpty()) {
            zapEpisode(episodes, offset)
            return
        }
        val list = _channelList.value
        val current = _stream.value ?: return
        if (list.size < 2) return
        // Advance from the channel the viewer last asked for, not only the one
        // already playing: a second press during a pending tune must move on.
        val index = list.indexOfFirst { it.id == (pendingTuneId ?: current.id) }
            .takeIf { it >= 0 }
            ?: list.indexOfFirst { it.id == current.id }
        if (index < 0) return
        val target = list[(index + offset + list.size) % list.size]
        val generation = beginTune(target.id)
        scope.launch { switchTo(target, generation = generation) }
    }

    private fun zapEpisode(episodes: List<Episode>, offset: Int) {
        val current = _episode.value ?: return
        if (episodes.size < 2) return
        val index = episodes.indexOfFirst { it.id == current.id }
        if (index < 0) return
        val target = episodes[(index + offset + episodes.size) % episodes.size]
        scope.launch { switchToEpisode(target) }
    }

    private suspend fun switchTo(
        target: Stream,
        startOverride: Long? = null,
        generation: Long? = null,
        categoryId: Long? = null,
        applyCategory: Boolean = false,
        ifCurrent: Boolean = false,
    ): Boolean = switchLock.withLock {
        // A newer tune, a handoff or a stop owns the session: this one is stale.
        if (generation != null && !isCurrentTune(generation)) return@withLock false
        // A rebuild planned for the channel that was playing must not restart
        // it after a newer switch already replaced it.
        if (ifCurrent && _stream.value != target) return@withLock false
        // Radio sync belongs to one channel: a new target ends it first, while
        // the old picture still has the player whose audio it muted.
        radioController.onChannelChanged(target.id)
        // This tune owns the session now: only here does its category become
        // the accepted one that filters the playing channel's list.
        if (applyCategory) acceptCategory(categoryId)
        // The external engine is a hand-off: another app plays it.
        if (settings.settings.first().playbackEngine == PlaybackEngine.External) {
            ExternalPlayer.open(context, target.streamUrl, target.displayName)
            // The handoff finished this tune: do not leave its target pending
            // for a later next/previous, unless a newer tune replaced it.
            if (generation != null && isCurrentTune(generation)) pendingTuneId = null
            return@withLock true
        }

        // Save the previous movie/episode before the key changes.
        persistProgress()
        // A recording is tied to one channel: zapping stops it instead of
        // leaving a parallel download of the old stream running.
        recording.stop()
        ensureHandle()
        publishStream(target)
        recordRecentTune(target)
        _episode.value = null
        _seriesTitle.value = null
        _episodeList.value = emptyList()
        watchKey = if (target.kind != StreamKind.LIVE) {
            WatchHistory.streamKey(target.id)
        } else {
            null
        }
        loadContext(target)

        val stored = if (target.kind != StreamKind.LIVE) {
            history.position(WatchHistory.streamKey(target.id))
        } else {
            0L
        }
        _accountHint.value = null
        hintStreamId = null
        val resume = PlaybackReload.resumePosition(target.kind, startOverride, stored)
        // The user's extra URLs for this channel ride after the playlist one.
        val alternatives = if (target.kind == StreamKind.LIVE) {
            streamSources.forStream(target.id).map { it.url }
        } else {
            emptyList()
        }
        val stability: ((String) -> SourceStats?)? = if (target.kind == StreamKind.LIVE) {
            val profileId = currentProfileId()
            val store = useSourceHistory(profileId, target.playlistId)
            val urls = PlaybackLadder.sources(target.streamUrl, alternatives)
            currentSourceUrls = urls
            publishSourceHistory(target.id, store, urls)
            val statsFor: (String) -> SourceStats? = { url -> store.stats(target.id, url) }
            statsFor
        } else {
            currentSourceUrls = emptyList()
            _sourceHistory.value = emptyList()
            null
        }
        val active = player()
        val wasPlaying = active.activePlayer.playWhenReady
        active.play(
            target,
            startPositionMs = resume,
            alternatives = alternatives,
            sourceStats = stability,
        )
        // The radio muted the previous pipeline; a rebuilt player starts at
        // full volume, which would put the picture's audio over the commentary.
        if (radioController.state.value.enabled) radioVideoAudio.mute()
        maybeStartBackgroundService(target)
        enforceBackgroundPlayback(wasPlaying)
        sampleQuality(target)
        true
    }

    /** Bookkeeping shared by every way of starting a stream. */
    private fun loadContext(target: Stream) {
        _now.value = null
        _next.value = null
        // The guide read is bound to this target: cancelled on the next switch,
        // and published only while this channel is still the one on screen.
        epgJob?.cancel()
        epgJob = scope.launch {
            val (current, upcoming) = epg.nowNext(target)
            if (_stream.value?.id == target.id) {
                _now.value = current
                _next.value = upcoming
            }
        }
        // Same for the zap list: a slower read of the previous target must not
        // overwrite the list of the channel being watched.
        channelListJob?.cancel()
        channelListJob = scope.launch {
            val channels = playlistChannels(target.playlistId, target.kind)
            publishChannelList(target, permittedChannels(target.playlistId, target.kind, channels))
            observeChannelCatalog()
        }
    }

    /** Zapping list for the current target, filtered to its browsed category. */
    private fun publishChannelList(target: Stream, channels: List<Stream>) =
        synchronized(channelStateLock) {
            val current = _stream.value ?: return@synchronized
            // An abandoned channel's publication must not touch the list, the
            // permitted cache or recents of the one on screen. A refresh of the
            // current channel keeps applying even while a newer tune is pending,
            // so a new lock cannot leave a no-longer-permitted channel behind.
            if (target.id != current.id) return@synchronized
            permittedChannelsCache = if (
                target.kind == StreamKind.LIVE && target.playlistId == current.playlistId
            ) {
                channels
            } else {
                emptyList()
            }
            val categoryId = selectedCategoryId
            val filtered = if (categoryId == null) channels else channels.filter {
                it.categoryId == categoryId
            }
            // The accepted category belongs to the channel on screen, so its
            // refresh must not clear it while a newer tune is pending. A
            // publication for the tune's own target may clear it: that target
            // left the category and zapping continues over the full playlist.
            if (categoryId != null && filtered.none { it.id == target.id } &&
                target.id == (pendingTuneId ?: current.id)
            ) {
                // A numeric jump or a catalog refresh left the category: zap over
                // the full playlist instead of a list without the current channel.
                selectedCategoryId = null
                _channelList.value = channels
            } else {
                _channelList.value = filtered
            }
            refreshRecentChannelsLocked()
        }

    /**
     * Room invalidates this streams query whenever the catalog or a channel
     * preference changes. Reloading only on invalidation keeps zapping off the
     * full-table read path while the cached list stays fresh.
     */
    private fun observeChannelCatalog() {
        if (channelCatalogJob?.isActive == true) return
        channelCatalogJob = scope.launch {
            catalog.observeTags().collect {
                refreshCachedChannels()
            }
        }
    }

    private suspend fun refreshCachedChannels() {
        val key = cachedChannelKey ?: return
        val loaded = catalog.channelsOf(key.first, key.second)
        if (cachedChannelKey != key) return
        cachedChannels = loaded
        val current = _stream.value ?: return
        if (current.playlistId == key.first && current.kind == key.second) {
            publishChannelList(current, permittedChannels(key.first, key.second, loaded))
        }
    }

    private fun enforceBackgroundPlayback(wasPlaying: Boolean) {
        if (!backgrounded || backgroundStarted) return
        val active = _player.value?.activePlayer ?: return
        resumeWhenVisible = wasPlaying
        active.pause()
    }

    private suspend fun currentProfileId(): Long =
        runCatching { settings.settings.first().activeProfileId ?: 0L }
            .getOrElse { activeProfileId }

    private fun sourceHistoryFile(profileId: Long, playlistId: Long): File =
        File(
            File(context.filesDir, SOURCE_HISTORY_DIR),
            "profile_${profileId}_playlist_${playlistId}.json",
        )

    private suspend fun useSourceHistory(profileId: Long, playlistId: Long): SourceHistory =
        sourceHistoryMutex.withLock {
            val scope = profileId to playlistId
            val store = sourceHistoryStores[scope] ?: SourceHistory.open(
                sourceHistoryFile(profileId, playlistId),
            ).also { sourceHistoryStores[scope] = it }
            activeSourceHistory = ActiveSourceHistory(profileId, playlistId, store)
            store
        }

    private fun publishSourceHistory(streamId: Long, store: SourceHistory, urls: List<String>) {
        _sourceHistory.value = urls.mapIndexed { index, url ->
            SourceHistoryEntry(index, store.stats(streamId, url))
        }
    }

    private suspend fun loadSourceHistoryFor(stream: Stream) {
        if (stream.kind != StreamKind.LIVE) {
            currentSourceUrls = emptyList()
            _sourceHistory.value = emptyList()
            return
        }
        val profileId = currentProfileId()
        val alternatives = streamSources.forStream(stream.id).map { it.url }
        val urls = PlaybackLadder.sources(stream.streamUrl, alternatives)
        val store = useSourceHistory(profileId, stream.playlistId)
        currentSourceUrls = urls
        publishSourceHistory(stream.id, store, urls)
    }

    private suspend fun reloadSourceHistory(stream: Stream) {
        val store = useSourceHistory(activeProfileId, stream.playlistId)
        val urls = currentSourceUrls.ifEmpty { listOf(stream.streamUrl) }
        publishSourceHistory(stream.id, store, urls)
    }

    private fun onSourceObservation(observation: SourceObservation) {
        val target = _stream.value ?: return
        if (target.kind != StreamKind.LIVE) return
        if (observation.streamId != null && observation.streamId != target.id) return
        val active = activeSourceHistory ?: return
        if (active.profileId != activeProfileId || active.playlistId != target.playlistId) return
        active.store.record(target.id, observation)
        val urls = currentSourceUrls.ifEmpty { listOf(target.streamUrl) }
        publishSourceHistory(target.id, active.store, urls)
    }

    private fun sampleQuality(target: Stream) {
        // One sample after the stream has settled: what the channel really
        // delivers, for the quality badge in the list.
        statsJob?.cancel()
        if (target.kind != StreamKind.LIVE) return
        statsJob = scope.launch {
            delay(QUALITY_SAMPLE_DELAY_MS)
            if (_stream.value?.id != target.id) return@launch
            // Through the timeshift proxy the bytes come from loopback, so a
            // measured throughput would describe the disk, not the channel.
            if (_stats.value.timeshiftEdgeMs > 0) return@launch
            val info = _stats.value.info
            val bitrate = if (info.videoBitrate > 0) {
                info.videoBitrate.toLong()
            } else {
                info.bitrate
            }
            streamStats.record(
                streamId = target.id,
                width = info.videoWidth,
                height = info.videoHeight,
                bitrateBps = bitrate,
            )
        }
    }

    /**
     * Starts the foreground service while the app is still in front, which is
     * the only moment Android lets it start. Radio always gets it; video only
     * when the viewer asked for background audio.
     */
    private suspend fun maybeStartBackgroundService(stream: Stream) {
        val radio = RadioDetector.isRadio(stream.name, null, stream.streamUrl)
        if (!radio && !settings.settings.first().backgroundAudio) {
            stopBackgroundService()
            return
        }
        PlaybackService.start(context, stream.displayName)
        backgroundStarted = true
    }

    private suspend fun switchToEpisode(target: Episode) = switchLock.withLock {
        // An episode is not a channel: radio sync never follows it.
        radioController.onChannelChanged(null)
        persistProgress()
        recording.stop()
        ensureHandle()
        // An episode is not a channel: retire the previous channel state and
        // the work that could still publish it, so nothing stale lands later.
        epgJob?.cancel()
        epgJob = null
        channelListJob?.cancel()
        channelListJob = null
        statsJob?.cancel()
        statsJob = null
        publishStream(null)
        _episode.value = target
        watchKey = WatchHistory.episodeKey(target.id)
        _now.value = null
        _next.value = null
        currentSourceUrls = emptyList()
        _sourceHistory.value = emptyList()

        seriesMetaJob?.cancel()
        seriesMetaJob = scope.launch {
            val title = catalog.channel(target.streamId)?.displayName
            val episodes = series.episodes(target.streamId).first()
            if (_episode.value?.id == target.id) {
                _seriesTitle.value = title
                _episodeList.value = episodes
            }
        }

        val resume = history.position(WatchHistory.episodeKey(target.id))
        player().play(target.streamUrl, StreamKind.SERIES, startPositionMs = resume)
    }

    private suspend fun player(): IptvPlayer = playerLock.withLock {
        _player.value?.let { return it }
        val created = playerFactory.create()
        _player.value = created
        attachPlayer(created)
        created
    }

    private suspend fun reloadPlayer() {
        val target = _stream.value ?: return
        val current = _player.value?.activePlayer
        val captured = current?.currentPosition
        val wasPlaying = current?.isPlaying == true
        playerLock.withLock {
            _player.value?.release()
            _player.value = null
        }
        cancelPlayerJobs()
        // The session may have switched to a newer channel while the old
        // player was rebuilt: restarting it then would replay over that tune.
        val reloaded = switchTo(target, startOverride = captured, ifCurrent = true)
        if (reloaded && !wasPlaying) _player.value?.activePlayer?.pause()
    }

    private suspend fun persistProgress() {
        val key = watchKey ?: return
        val player = _player.value?.activePlayer ?: return
        val position = player.currentPosition
        val duration = player.duration
        if (duration <= 0 || position <= 0) return
        val episode = _episode.value
        val stream = _stream.value
        if (episode != null) {
            history.save(
                WatchHistory(
                    key = key,
                    playlistId = episode.playlistId,
                    streamId = episode.streamId,
                    episodeId = episode.id,
                    kind = StreamKind.SERIES,
                    title = episode.title,
                    subtitle = _seriesTitle.value,
                    artworkUrl = episode.logoUrl,
                    positionMs = position,
                    durationMs = duration,
                ),
            )
        } else if (stream != null && stream.kind != StreamKind.LIVE) {
            history.save(
                WatchHistory(
                    key = key,
                    playlistId = stream.playlistId,
                    streamId = stream.id,
                    kind = stream.kind,
                    title = stream.displayName,
                    artworkUrl = stream.effectiveLogoUrl,
                    positionMs = position,
                    durationMs = duration,
                ),
            )
        }
    }

    /**
     * The playlist's channels, loaded once per playlist/kind for the lifetime
     * of the session. Every zap used to read all 20k rows again.
     */
    private suspend fun playlistChannels(playlistId: Long, kind: StreamKind): List<Stream> {
        val key = playlistId to kind
        if (cachedChannelKey == key) return cachedChannels
        val generation = ++channelCacheGeneration
        val loaded = catalog.channelsOf(playlistId, kind)
        if (generation == channelCacheGeneration) {
            cachedChannelKey = key
            cachedChannels = loaded
        }
        return loaded
    }

    /**
     * Asks the provider why it refused, then explains it in one sentence.
     * M3U and Stalker playlists have no account API, so they stay silent.
     */
    private suspend fun buildAccountHint(target: Stream): String? {
        val playlist = playlists.playlist(target.playlistId) ?: return null
        val fresh = accountRefresher.refresh(playlist.id)
        val snapshot = fresh ?: AccountSnapshot(
            status = playlist.accountStatus,
            expiresAtEpochSeconds = playlist.accountExpiresAt,
            maxConnections = playlist.accountMaxConnections,
            activeConnections = playlist.accountActiveConnections,
            trial = playlist.accountTrial,
        )
        val nowSeconds = System.currentTimeMillis() / 1000
        return AccountHealth.failureHint(
            state = AccountHealth.state(snapshot, nowSeconds),
            connections = AccountHealth.connections(
                snapshot.activeConnections,
                snapshot.maxConnections,
            ),
            daysLeft = AccountHealth.daysLeft(
                snapshot.expiresAtEpochSeconds,
                nowSeconds,
            ),
            exhausted = AccountHealth.exhausted(
                snapshot.activeConnections,
                snapshot.maxConnections,
            ),
        )
    }

    private companion object {
        /** Long enough for the bitrate estimate to settle, short enough for a zap. */
        const val QUALITY_SAMPLE_DELAY_MS = 20_000L
        /** Local, profile/playlist-scoped source stability history directory. */
        const val SOURCE_HISTORY_DIR = "source_stability"
    }
}

/** What radio sync is doing: off while [station] is null. */
data class RadioSyncState(
    val station: RadioStation? = null,
    val channelId: Long? = null,
    val delayMs: Int = 0,
    /** True while the picture is paused, buffering or reconnecting. */
    val waitingForPicture: Boolean = false,
    /** Why the last station could not play, when it failed. */
    val error: String? = null,
) {
    val enabled: Boolean get() = station != null
}

/** The audio-only engine radio sync drives, as the controller needs it. */
interface RadioSyncEngine {
    fun start(url: String, onError: (String) -> Unit)
    fun setDelayMs(ms: Int)
    fun pause()
    fun resume()
    fun stop()
    fun release()
}

/** The picture's audio: muted while the radio plays and restored after. */
interface RadioVideoAudio {
    fun mute()
    fun restore()
}

/**
 * The radio-sync state machine of the live player.
 *
 * One radio engine at a time plays the commentary while the picture keeps
 * playing with its audio muted. The radio mirrors the picture: it only runs
 * while the video really plays, so a pause, a rebuffer or a lost live window
 * holds it instead of letting it run ahead. The manual delay is the alignment
 * knob, kept on the engine's half-second grid and handed to [persistDelay] so
 * the next tune of the channel starts where the viewer left it.
 *
 * It owns no Android object, only ports: the state machine is tested with a
 * fake engine and the production wiring lives in the session.
 */
class RadioSyncController(
    private val engineFactory: () -> RadioSyncEngine,
    private val videoAudio: RadioVideoAudio,
    private val persistDelay: (channelId: Long?, delayMs: Int) -> Unit = { _, _ -> },
) {

    private val _state = MutableStateFlow(RadioSyncState())
    val state: StateFlow<RadioSyncState> = _state.asStateFlow()

    private var engine: RadioSyncEngine? = null
    private var picturePlaying = true
    private var radioPaused = false

    /**
     * Starts [station] on [channelId] with [initialDelayMs], or switches to it.
     * Asking again for the station already on is a no-op: the engine is never
     * started twice.
     */
    fun start(station: RadioStation, channelId: Long?, initialDelayMs: Int) {
        if (engine != null && _state.value.station?.id == station.id) return
        stop()
        val delayMs = clampDelay(initialDelayMs)
        val created = engineFactory()
        engine = created
        try {
            created.setDelayMs(delayMs)
            created.start(station.streamUrl) { message ->
                onEngineError(created, channelId, message)
            }
        } catch (failure: Throwable) {
            // A station that could not open must not keep the picture muted.
            stop()
            throw failure
        }
        // A failure delivered during start() already cleaned everything up.
        if (engine !== created) return
        videoAudio.mute()
        radioPaused = false
        _state.value = RadioSyncState(
            station = station,
            channelId = channelId,
            delayMs = delayMs,
            waitingForPicture = !picturePlaying,
        )
        if (!picturePlaying) {
            created.pause()
            radioPaused = true
        }
    }

    private fun onEngineError(source: RadioSyncEngine, channelId: Long?, message: String) {
        if (engine !== source) return
        // A failed station must not leave the picture muted or the mode on.
        stop()
        _state.value = RadioSyncState(channelId = channelId, error = message)
    }

    /** Stops the radio, releases its engine and gives the picture its audio back. */
    fun stop() {
        val created = engine
        if (created != null) {
            engine = null
            created.stop()
            created.release()
            videoAudio.restore()
            radioPaused = false
        }
        _state.value = RadioSyncState()
    }

    /** Clears the failure notice after the viewer has had time to read it. */
    fun clearError() {
        if (_state.value.error != null) _state.value = RadioSyncState()
    }

    /** Leaving the player: the mode ends with everything it holds. */
    fun release() = stop()

    /** A tune moves to another channel: the mode ends on the old one. */
    fun onChannelChanged(streamId: Long?) {
        val state = _state.value
        if ((engine != null || state.error != null) && streamId != state.channelId) stop()
    }

    /**
     * Mirrors the picture: the radio runs while the video really plays and is
     * held while it pauses, buffers or reconnects. Repeated reports of the same
     * state never pause or resume twice.
     */
    fun onPicturePlaying(playing: Boolean) {
        picturePlaying = playing
        val created = engine ?: return
        if (playing) {
            if (radioPaused) {
                created.resume()
                radioPaused = false
            }
        } else if (!radioPaused) {
            created.pause()
            radioPaused = true
        }
        _state.value = _state.value.copy(waitingForPicture = !playing)
    }

    /** Moves the delay in half-second steps, clamped to 0..30 s, and saves it. */
    fun setDelayMs(ms: Int) {
        val created = engine ?: return
        val delayMs = clampDelay(ms)
        if (delayMs == _state.value.delayMs) return
        created.setDelayMs(delayMs)
        _state.value = _state.value.copy(delayMs = delayMs)
        persistDelay(_state.value.channelId, delayMs)
    }

    /** One press of a +/- control: a whole number of half-second steps. */
    fun stepDelay(steps: Int) {
        setDelayMs(_state.value.delayMs + steps * RadioDelayProcessor.DELAY_STEP_MS)
    }

    companion object {
        /** [ms] on the engine's 500 ms grid, inside 0..30 s. */
        fun clampDelay(ms: Int): Int {
            val step = RadioDelayProcessor.DELAY_STEP_MS
            return (ms.coerceIn(0, RadioDelayProcessor.MAX_DELAY_MS) + step / 2) / step * step
        }
    }
}

/** The real radio engine behind the controller's port. */
private class RadioEngineAdapter(private val engine: RadioAudioEngine) : RadioSyncEngine {
    override fun start(url: String, onError: (String) -> Unit) = engine.start(url, onError)
    override fun setDelayMs(ms: Int) = engine.setDelayMs(ms)
    override fun pause() = engine.pause()
    override fun resume() = engine.resume()
    override fun stop() = engine.stop()
    override fun release() = engine.release()
}
