package com.iptvplayer.feature.player

import com.iptvplayer.core.common.bestEffort
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.model.WatchHistory
import com.iptvplayer.core.data.prefs.FloatingPrefs
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.SeriesRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.WatchHistoryRepository
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlaybackReload
import com.iptvplayer.core.player.PlaybackTuning
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.core.common.CatchupResolver
import com.iptvplayer.core.common.CatchupTemplate
import com.iptvplayer.core.common.RadioDetector
import com.iptvplayer.core.playback.NowPlaying
import com.iptvplayer.core.playback.PlaybackHandle
import com.iptvplayer.core.playback.PlaybackService
import com.iptvplayer.core.ui.navigation.PlayerEpisodeRoute
import com.iptvplayer.core.ui.navigation.PlayerRoute
import com.iptvplayer.core.work.RecordingManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.navigation.toRoute
import javax.inject.Inject

/**
 * Owns the player instance of the playback screen.
 *
 * Zapping happens here and not in the navigation graph: switching channels must
 * feel instant and must not push a new entry on the back stack. The same applies
 * to series: the queue becomes the episode list of the series being watched.
 */
/** A small player floating over the main one. */
data class FloatingSlot(
    val stream: Stream,
    val player: IptvPlayer,
    val corner: Int,
    val widthFraction: Float,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val epg: EpgRepository,
    private val series: SeriesRepository,
    private val recording: RecordingManager,
    private val playerFactory: IptvPlayerFactory,
    private val pipController: PipController,
    private val history: WatchHistoryRepository,
    private val floatingPrefs: FloatingPrefs,
    private val settings: SettingsRepository,
    private val playlists: PlaylistRepository,
    private val reminderSwitcher: com.iptvplayer.core.reminders.ReminderSwitcher,
    private val streamSources: com.iptvplayer.core.data.repo.StreamSourceRepository,
    private val streamStats: com.iptvplayer.core.data.repo.StreamStatsRepository,
    private val accountRefresher: com.iptvplayer.core.account.AccountRefresher,
    @param:ApplicationContext private val context: android.content.Context,
) : ViewModel() {

    private val streamRoute: PlayerRoute? = runCatching { savedStateHandle.toRoute<PlayerRoute>() }
        .getOrNull()
    private val episodeRoute: PlayerEpisodeRoute? =
        runCatching { savedStateHandle.toRoute<PlayerEpisodeRoute>() }.getOrNull()

    private val _stream = MutableStateFlow<Stream?>(null)

    /** Token that lets this player publish to the shared handle, if still current. */
    private val handleOwner: PlaybackHandle.Owner

    init {
        // The media session and the remote target drive whatever player the
        // screen has: the handle lives as long as the ViewModel, not only while
        // background audio runs. The token makes a replaced ViewModel's late
        // updates and onCleared a no-op instead of clobbering the new player.
        handleOwner = PlaybackHandle.install(
            actions = PlaybackHandle.Actions(
                play = { _player.value?.activePlayer?.play() },
                pause = { _player.value?.activePlayer?.pause() },
                next = { next() },
                previous = { previous() },
                seek = { position -> _player.value?.activePlayer?.seekTo(position) },
                stop = { _player.value?.activePlayer?.pause() },
            ),
            positionMs = { _position.value },
        )
        viewModelScope.launch {
            _stream.collect { stream ->
                handleOwner.setNowPlaying(
                    stream?.let {
                        NowPlaying(it.id, it.displayName, it.streamUrl, it.kind)
                    },
                )
            }
        }
    }
    val stream: StateFlow<Stream?> = _stream.asStateFlow()

    private val _episode = MutableStateFlow<Episode?>(null)
    val episode: StateFlow<Episode?> = _episode.asStateFlow()

    /** Name of the series the current episode belongs to; null while playing a stream. */
    private val _seriesTitle = MutableStateFlow<String?>(null)
    val seriesTitle: StateFlow<String?> = _seriesTitle.asStateFlow()

    // No hand-written mirror: the RecordingManager is a singleton that owns the
    // download job, so the overlay shows the real state even when a download
    // dies on its own right after starting.
    val isRecording: StateFlow<Boolean> = recording.isRecording

    /** Category the viewer was browsing when the player opened; null = whole playlist. */
    private val _selectedCategoryId = MutableStateFlow(streamRoute?.categoryId)

    /** Subtitle text scale, applied to the PlayerView's subtitle view. */
    val subtitleScale: StateFlow<Float> = settings.settings
        .map { it.subtitleTextScale }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), 1f)

    val subtitleColor: StateFlow<com.iptvplayer.core.common.SubtitleColor> = settings.settings
        .map { it.subtitleColor }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), com.iptvplayer.core.common.SubtitleColor.White)

    val subtitleEdge: StateFlow<com.iptvplayer.core.common.SubtitleEdge> = settings.settings
        .map { it.subtitleEdge }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), com.iptvplayer.core.common.SubtitleEdge.Outline)

    /** Adds a subtitle file picked by the user and remembers it for the channel. */
    fun addSubtitle(uri: android.net.Uri) {
        // The picker grants a persistable read permission: keep it so the
        // subtitle still works after a restart.
        bestEffort {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val name = uri.lastPathSegment.orEmpty()
        val mime = com.iptvplayer.core.common.SubtitleFile.mimeType(name)
            ?: context.contentResolver.getType(uri)
        val language = com.iptvplayer.core.common.SubtitleFile.languageFrom(name)
        _player.value?.addExternalSubtitle(uri, mime, language)
        _stream.value?.let { stream ->
            viewModelScope.launch { catalog.setStreamPreferences(stream, subtitleUri = uri.toString()) }
        }
    }

    fun toggleRecording() {
        if (recording.isRecording.value) {
            recording.stop()
        } else {
            // `start` hands the file back once the provider has sent bytes; a
            // channel that refuses leaves the flag off instead of showing a
            // recording that aborts a second later.
            _stream.value?.let { stream ->
                viewModelScope.launch { recording.start(stream) }
            }
        }
    }

    /** Every episode of the series being watched: the zap queue. */
    private val _episodeList = MutableStateFlow<List<Episode>>(emptyList())
    val episodeList: StateFlow<List<Episode>> = _episodeList.asStateFlow()

    /** Why the account, not the stream, may be refusing this channel. */
    private val _accountHint = MutableStateFlow<String?>(null)
    val accountHint: StateFlow<String?> = _accountHint.asStateFlow()

    /** Current playback position and the end of the buffered range, for timeshift. */
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()
    private val _bufferedPosition = MutableStateFlow(0L)
    val bufferedPosition: StateFlow<Long> = _bufferedPosition.asStateFlow()

    /** Jump to the live edge of the buffer. */
    fun goLive() {
        _player.value?.seekToLiveEdge()
    }

    fun seekTo(positionMs: Long) {
        _player.value?.activePlayer?.seekTo(positionMs)
    }

    private val _player = MutableStateFlow<IptvPlayer?>(null)
    val player: StateFlow<IptvPlayer?> = _player.asStateFlow()

    private val _playback = MutableStateFlow(PlayerState())
    val playback: StateFlow<PlayerState> = _playback.asStateFlow()

    private val _aspectRatio = MutableStateFlow(AspectRatioMode.Fit)
    val aspectRatio: StateFlow<AspectRatioMode> = _aspectRatio.asStateFlow()

    private val _now = MutableStateFlow<EpgProgram?>(null)
    val now: StateFlow<EpgProgram?> = _now.asStateFlow()

    private val _next = MutableStateFlow<EpgProgram?>(null)
    val next: StateFlow<EpgProgram?> = _next.asStateFlow()

    /** Every channel the user can zap through, in the order the list shows them. */
    private val _channelList = MutableStateFlow<List<Stream>>(emptyList())
    val channelList: StateFlow<List<Stream>> = _channelList.asStateFlow()

    private val switchLock = Mutex()
    private val playerLock = Mutex()
    private var playbackJob: Job? = null
    private var positionJob: Job? = null
    private var epgJob: Job? = null
    private var channelListJob: Job? = null
    @Volatile private var cachedChannelKey: Pair<Long, StreamKind>? = null
    @Volatile private var cachedChannels: List<Stream> = emptyList()
    private var statsJob: Job? = null
    private var seriesMetaJob: Job? = null
    private var hintStreamId: Long? = null
    private var resumeWhenVisible = false

    /** True while the foreground service is keeping background audio alive. */
    private var backgroundStarted = false

    /** The setting as a value, so onBackground can decide without suspending. */
    private val backgroundAudio: StateFlow<Boolean> = settings.settings
        .map { it.backgroundAudio }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** Resume key of the movie/episode on screen; null for live channels. */
    private var watchKey: String? = null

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

    /** Playback state consumed by the activity to build PiP params. */
    val pipState = pipController.state

    private val _floating = MutableStateFlow<List<FloatingSlot>>(emptyList())
    val floating: StateFlow<List<FloatingSlot>> = _floating.asStateFlow()

    private val _pickerQuery = MutableStateFlow("")
    val pickerQuery: StateFlow<String> = _pickerQuery.asStateFlow()

    private val _pickerResults = MutableStateFlow<List<Stream>>(emptyList())
    val pickerResults: StateFlow<List<Stream>> = _pickerResults.asStateFlow()

    private var pickerJob: Job? = null

    init {
        // A switch reminder fires while the viewer is watching something else;
        // this player is the listener that makes it real.
        viewModelScope.launch {
            reminderSwitcher.requests.collect { streamId ->
                val target = catalog.channel(streamId) ?: return@collect
                if (target.id != _stream.value?.id) switchTo(target)
            }
        }
        pickerJob = viewModelScope.launch {
            _pickerQuery
                .debounce(250)
                .distinctUntilChanged()
                .collect { text ->
                    _pickerResults.value = catalog.search(StreamKind.LIVE, text, PICKER_LIMIT)
                }
        }
        // Keep the PiP params in sync with the video, not with the route: a
        // channel can change while the activity is already in PiP.
        viewModelScope.launch {
            _playback.collect { state ->
                pipController.updatePlayback(
                    isPlaying = state.isPlaying,
                    videoWidth = state.videoWidth,
                    videoHeight = state.videoHeight,
                )
                // A stream that ended, failed or was paused must not leave the
                // foreground notification behind. Buffering keeps it: the
                // stream is still meant to play.
                handleOwner.setPlaying(state.isPlaying)
                val terminal = state.status == PlaybackStatus.Paused ||
                    state.status == PlaybackStatus.Ended ||
                    state.status is PlaybackStatus.Failed
                if (backgroundStarted && terminal) stopBackgroundPlayback()
                if (state.status == PlaybackStatus.Ended) {
                    watchKey?.let { history.clear(it) }
                }
                val failed = state.status is PlaybackStatus.Failed
                if (failed && hintStreamId != _stream.value?.id) {
                    hintStreamId = _stream.value?.id
                    viewModelScope.launch { _accountHint.value = buildAccountHint() }
                }
            }
        }
        viewModelScope.launch {
            val episodeId = episodeRoute?.episodeId
            if (episodeId != null) {
                val episode = series.episode(episodeId)
                if (episode == null) {
                    _playback.value = PlayerState(status = PlaybackStatus.Failed(""))
                } else {
                    switchToEpisode(episode)
                }
                return@launch
            }

            val start = streamRoute?.let { catalog.channel(it.streamId) }
            if (start == null) {
                _playback.value = PlayerState(status = PlaybackStatus.Failed(""))
            } else {
                val catchupStart = streamRoute.catchupStartUtc
                val catchupEnd = streamRoute.catchupEndUtc
                if (catchupStart != null && catchupEnd != null) {
                    // Archive playback: same channel, provider catch-up URL.
                    val playlist = playlists.playlist(start.playlistId)
                    val archive = CatchupResolver.resolve(
                        type = start.catchupType,
                        liveUrl = start.streamUrl,
                        source = start.catchupSource,
                        startUtcMs = catchupStart,
                        endUtcMs = catchupEnd,
                        nowUtcMs = System.currentTimeMillis(),
                        channel = start.epgKey ?: start.uid,
                        id = start.remoteId ?: start.uid,
                        login = playlist?.username.orEmpty(),
                        password = playlist?.password.orEmpty(),
                    )
                    if (archive != null) {
                        switchTo(start.copy(streamUrl = CatchupTemplate.absolute(archive, start.streamUrl)))
                    } else {
                        switchTo(start)
                    }
                } else {
                    switchTo(start)
                }
            }
        }
    }

    fun next() = zap(1)

    fun previous() = zap(-1)

    fun zapTo(target: Stream) {
        if (target.id == _stream.value?.id) return
        viewModelScope.launch { switchTo(target) }
    }

    fun zapToEpisode(target: Episode) {
        if (target.id == _episode.value?.id) return
        viewModelScope.launch { switchToEpisode(target) }
    }

    fun togglePlayPause() {
        _player.value?.togglePlayPause()
    }

    fun play() {
        _player.value?.activePlayer?.play()
    }

    fun pause() {
        _player.value?.activePlayer?.pause()
    }

    fun setPickerQuery(value: String) {
        _pickerQuery.value = value
    }

    /**
     * Adds a floating window over the full-screen player. The floating player
     * is capped at 480p and muted: the main channel keeps the audio.
     */
    fun addFloating(stream: Stream) {
        if (_stream.value?.id == stream.id) return
        if (_floating.value.any { it.stream.id == stream.id }) return
        if (_floating.value.size >= MAX_FLOATING) return
        viewModelScope.launch {
            // Full quality by default: a Shield decodes several HD windows.
            // The SD cap is opt-in for weak boxes.
            val sdCap = settings.settings.first().floatingSdCap
            val player = playerFactory.create(enableCast = false)
            if (sdCap) player.setMaxVideoSize(854, 480)
            player.play(stream)
            player.setVolume(0f)
            val slot = FloatingSlot(
                stream = stream,
                player = player,
                corner = floatingPrefs.corner(stream.uid),
                widthFraction = floatingPrefs.widthFraction(stream.uid),
            )
            _floating.value = _floating.value + slot
        }
    }

    fun removeFloating(index: Int) {
        val current = _floating.value.toMutableList()
        if (index !in current.indices) return
        current.removeAt(index).player.release()
        _floating.value = current
    }

    /** The floating channel becomes the main one; the old main drops to a window.
     *
     * Both players are already running the streams they show, so the swap
     * reuses them instead of releasing and reloading (which made the promoted
     * channel stutter and dropped the PiP window's playback position).
     */
    fun promoteFloating(index: Int) {
        val slot = _floating.value.getOrNull(index) ?: return
        val oldMain = _stream.value
        val oldPlayer = _player.value
        if (oldPlayer == null) {
            // No main player yet: fall back to the reloading path. The old main
            // is promoted to a floating window only after the switch, or the
            // add is dropped by the in-flight state change.
            val current = _floating.value.toMutableList()
            current.removeAt(index).player.release()
            _floating.value = current
            viewModelScope.launch {
                switchTo(slot.stream)
                if (oldMain != null && oldMain.id != slot.stream.id) addFloating(oldMain)
            }
            return
        }
        val current = _floating.value.toMutableList()
        current.removeAt(index)

        // Reuse the floating player as the main one.
        viewModelScope.launch { persistProgress() }
        recording.stop()
        _stream.value = slot.stream
        watchKey = if (slot.stream.kind != StreamKind.LIVE) {
            WatchHistory.streamKey(slot.stream.id)
        } else {
            null
        }
        _now.value = null
        _next.value = null

        _player.value = slot.player
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            slot.player.state.collect { _playback.value = it }
        }

        epgJob?.cancel()
        epgJob = viewModelScope.launch {
            val (cur, upcoming) = epg.nowNext(slot.stream)
            if (_stream.value?.id == slot.stream.id) {
                _now.value = cur
                _next.value = upcoming
            }
        }
        channelListJob?.cancel()
        channelListJob = viewModelScope.launch {
            val channels = playlistChannels(slot.stream.playlistId, slot.stream.kind)
            val categoryId = _selectedCategoryId.value
            _channelList.value = if (categoryId == null) channels else channels.filter {
                it.categoryId == categoryId
            }
        }

        // Move the old main player into a floating window without reloading.
        if (oldMain != null && oldMain.id != slot.stream.id) {
            val floatingSlot = FloatingSlot(
                stream = oldMain,
                player = oldPlayer,
                corner = floatingPrefs.corner(oldMain.uid),
                widthFraction = floatingPrefs.widthFraction(oldMain.uid),
            )
            current.add(floatingSlot)
        } else {
            oldPlayer.release()
        }
        _floating.value = current
    }

    fun setFloatingCorner(index: Int, corner: Int) {
        updateFloating(index) { it.copy(corner = corner.coerceIn(0, 3)) }
        _floating.value.getOrNull(index)?.let {
            floatingPrefs.setCorner(it.stream.uid, it.corner)
        }
    }

    fun setFloatingSize(index: Int, fraction: Float) {
        val clamped = fraction.coerceIn(FloatingPrefs.MIN_FRACTION, FloatingPrefs.MAX_FRACTION)
        updateFloating(index) { it.copy(widthFraction = clamped) }
        _floating.value.getOrNull(index)?.let {
            floatingPrefs.setWidthFraction(it.stream.uid, it.widthFraction)
        }
    }

    fun setFloatingPaused(paused: Boolean) {
        _floating.value.forEach { slot ->
            if (paused) slot.player.activePlayer.pause() else slot.player.activePlayer.play()
        }
    }

    private fun updateFloating(index: Int, transform: (FloatingSlot) -> FloatingSlot) {
        val current = _floating.value.toMutableList()
        if (index !in current.indices) return
        current[index] = transform(current[index])
        _floating.value = current
    }

    fun setVolume(value: Float) {
        _player.value?.setVolume(value.coerceIn(0f, 1f))
    }

    /** What the arrows do while the overlay is hidden, from Settings. */
    val arrowAction: StateFlow<com.iptvplayer.core.data.prefs.ArrowAction> = settings.settings
        .map { it.arrowAction }
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.iptvplayer.core.data.prefs.ArrowAction.Zap)

    /** Seeks by [deltaMs], bounded by the buffer while watching live. */
    fun seekBy(deltaMs: Long) {
        val upper = if (_stream.value?.kind == StreamKind.LIVE) {
            bufferedPosition.value.takeIf { it > 0 } ?: Long.MAX_VALUE
        } else {
            Long.MAX_VALUE
        }
        seekTo((position.value + deltaMs).coerceIn(0L, upper))
    }

    /**
     * Channel with this number in the current playlist (all categories, not
     * just the one on screen), for numeric zapping.
     */
    suspend fun findByNumber(number: Int): Stream? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val playlistId = _stream.value?.playlistId ?: return@withContext null
            playlistChannels(playlistId, StreamKind.LIVE)
                .firstOrNull { (it.manualNumber ?: it.channelNumber) == number }
        }

    /**
     * The playlist's channels, loaded once per playlist/kind for the lifetime
     * of the player screen. Every zap used to read all 20k rows again just to
     * rebuild the same list for the picker and next/previous zapping.
     */
    private suspend fun playlistChannels(playlistId: Long, kind: StreamKind): List<Stream> {
        val key = playlistId to kind
        if (cachedChannelKey == key) return cachedChannels
        val loaded = catalog.channelsOf(playlistId, kind)
        cachedChannelKey = key
        cachedChannels = loaded
        return loaded
    }

    /** Switches to one concrete audio track and remembers its language. */
    fun selectAudioTrack(choice: com.iptvplayer.core.player.TrackChoice) {
        _player.value?.selectAudioTrack(choice)
        _stream.value?.let { stream ->
            viewModelScope.launch { catalog.setStreamPreferences(stream, audioLanguage = choice.language) }
        }
    }

    /** Selects one concrete subtitle track, or turns them off with null. */
    fun selectTextTrack(choice: com.iptvplayer.core.player.TrackChoice?) {
        _player.value?.selectTextTrack(choice)
        _stream.value?.let { stream ->
            viewModelScope.launch { catalog.setStreamPreferences(stream, subtitleLanguage = choice?.language) }
        }
    }

    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    fun setSpeed(value: Float) {
        _speed.value = value
        _player.value?.setSpeed(value)
    }

    val audioDelayMs: StateFlow<Int> = settings.settings
        .map { it.audioDelayMs }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val hardwareDecoding: StateFlow<Boolean> = settings.settings
        .map { it.useHardwareDecoding }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val videoSharpening: StateFlow<Boolean> = settings.settings
        .map { it.videoSharpening }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val forceDisplayMode: StateFlow<Boolean> = settings.settings
        .map { it.forceDisplayMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Applies Lanczos upscaling to the running player and remembers it. */
    fun setVideoSharpening(value: Boolean) {
        viewModelScope.launch { settings.setVideoSharpening(value) }
        _player.value?.setVideoSharpening(value)
    }

    /**
     * Applies the audio delay to the stream that is playing by rebuilding the
     * decoding pipeline in place (same screen, same channel, same position).
     */
    fun setAudioDelay(ms: Int) {
        val current = PlaybackTuning(audioDelayMs.value, hardwareDecoding.value)
        if (!PlaybackReload.needsReload(current, current.copy(audioDelayMs = ms))) return
        viewModelScope.launch {
            settings.setAudioDelay(ms)
            reloadPlayer()
        }
    }

    fun setHardwareDecoding(value: Boolean) {
        val current = PlaybackTuning(audioDelayMs.value, hardwareDecoding.value)
        if (!PlaybackReload.needsReload(current, current.copy(hardwareDecoding = value))) return
        viewModelScope.launch {
            settings.setHardwareDecoding(value)
            reloadPlayer()
        }
    }

    /**
     * Rebuilds the player from the latest settings, keeping the channel and the
     * position. The lock is released before switching: switchTo re-enters it.
     */
    private suspend fun reloadPlayer() {
        val target = _stream.value ?: return
        val current = _player.value?.activePlayer
        val captured = current?.currentPosition
        val wasPlaying = current?.isPlaying == true
        playerLock.withLock {
            _player.value?.release()
            _player.value = null
        }
        switchTo(target, startOverride = captured)
        if (!wasPlaying) _player.value?.activePlayer?.pause()
    }

    private val _sleepMinutes = MutableStateFlow<Int?>(null)

    /** Minutes left on the sleep timer, or null when it is off. */
    val sleepMinutes: StateFlow<Int?> = _sleepMinutes.asStateFlow()
    private var sleepJob: Job? = null

    /** Pauses playback after [minutes]; null cancels it. */
    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        sleepJob = null
        _sleepMinutes.value = minutes
        if (minutes == null) return
        sleepJob = viewModelScope.launch {
            kotlinx.coroutines.delay(minutes * 60_000L)
            _player.value?.activePlayer?.pause()
            _sleepMinutes.value = null
        }
    }

    fun retry() {
        _player.value?.retry()
    }

    fun retryNextSource() {
        _player.value?.retryNextSource()
    }

    fun cycleAspectRatio() {
        _aspectRatio.value = _aspectRatio.value.next()
    }

    fun onBackground() {
        viewModelScope.launch { persistProgress() }
        // The foreground service already keeps audio alive: do not pause it.
        if (backgroundStarted) {
            resumeWhenVisible = false
            return
        }
        val player = _player.value ?: return
        resumeWhenVisible = player.activePlayer.isPlaying
        player.activePlayer.pause()
    }

    fun onForeground() {
        if (!resumeWhenVisible) return
        resumeWhenVisible = false
        _player.value?.activePlayer?.play()
    }

    private fun stopBackgroundPlayback() {
        if (!backgroundStarted) return
        backgroundStarted = false
        // A superseded player may not tear down the service a newer player is
        // using; only the current owner stops it.
        val owned = handleOwner.isActive
        releaseHandle()
        if (owned) PlaybackService.stop(context)
    }

    /**
     * Detaches the shared handle from this player. Leaving the player screen
     * releases the player, so anything still holding the actions would drive a
     * dead object and the remote target would keep reporting a channel that is
     * no longer on screen.
     */
    private fun releaseHandle() {
        handleOwner.release()
    }

    override fun onCleared() {
        stopBackgroundPlayback()
        pipController.clearPlayback()
        _floating.value.forEach { it.player.release() }
        _floating.value = emptyList()
        playbackJob?.cancel()
        positionJob?.cancel()
        epgJob?.cancel()
        channelListJob?.cancel()
        statsJob?.cancel()
        seriesMetaJob?.cancel()
        recording.stop()
        _player.value?.release()
        _player.value = null
        releaseHandle()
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
        val index = list.indexOfFirst { it.id == current.id }
        if (index < 0) return
        val target = list[(index + offset + list.size) % list.size]
        viewModelScope.launch { switchTo(target) }
    }

    private fun zapEpisode(episodes: List<Episode>, offset: Int) {
        val current = _episode.value ?: return
        if (episodes.size < 2) return
        val index = episodes.indexOfFirst { it.id == current.id }
        if (index < 0) return
        val target = episodes[(index + offset + episodes.size) % episodes.size]
        viewModelScope.launch { switchToEpisode(target) }
    }

    private suspend fun switchTo(target: Stream, startOverride: Long? = null) = switchLock.withLock {
        // The external engine is a hand-off: another app plays it.
        if (settings.settings.first().playbackEngine == com.iptvplayer.core.data.prefs.PlaybackEngine.External) {
            com.iptvplayer.core.player.ExternalPlayer.open(context, target.streamUrl, target.displayName)
            return@withLock
        }

        // Save the previous movie/episode before the key changes.
        persistProgress()
        // A recording is tied to one channel: zapping stops it instead of
        // leaving a parallel download of the old stream running.
        recording.stop()
        _stream.value = target
        watchKey = if (target.kind != StreamKind.LIVE) {
            WatchHistory.streamKey(target.id)
        } else {
            null
        }
        _now.value = null
        _next.value = null

        // The guide read is bound to this target: cancelled on the next switch,
        // and published only while this channel is still the one on screen.
        epgJob?.cancel()
        epgJob = viewModelScope.launch {
            val (current, upcoming) = epg.nowNext(target)
            if (_stream.value?.id == target.id) {
                _now.value = current
                _next.value = upcoming
            }
        }
        // Same for the zap list: a slower read of the previous target must not
        // overwrite the list of the channel being watched.
        channelListJob?.cancel()
        channelListJob = viewModelScope.launch {
            val channels = playlistChannels(target.playlistId, target.kind)
            // Zapping follows the category the viewer is actually browsing:
            // the whole playlist when none is selected.
            val categoryId = _selectedCategoryId.value
            _channelList.value = if (categoryId == null) channels else channels.filter {
                it.categoryId == categoryId
            }
        }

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
        val active = player()
        active.play(target, startPositionMs = resume, alternatives = alternatives)
        maybeStartBackgroundService(target)
        // One sample after the stream has settled: what the channel really
        // delivers, for the quality badge in the list.
        statsJob?.cancel()
        if (target.kind == StreamKind.LIVE) {
            statsJob = viewModelScope.launch {
                kotlinx.coroutines.delay(QUALITY_SAMPLE_DELAY_MS)
                if (_stream.value?.id != target.id) return@launch
                // Through the timeshift proxy the bytes come from loopback, so a
                // measured throughput would describe the disk, not the channel.
                if (_playback.value.timeshiftEdgeMs > 0) return@launch
                val info = _playback.value.info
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
    }

    /**
     * Starts the foreground service while the app is still in front, which is
     * the only moment Android lets it start. Radio always gets it; video only
     * when the viewer asked for background audio.
     */
    private fun maybeStartBackgroundService(stream: Stream) {
        val radio = RadioDetector.isRadio(stream.name, null, stream.streamUrl)
        if (!backgroundAudio.value && !radio) return
        PlaybackService.start(context, stream.displayName)
        backgroundStarted = true
    }

    private suspend fun switchToEpisode(target: Episode) = switchLock.withLock {
        persistProgress()
        recording.stop()
        // An episode is not a channel: retire the previous channel state and
        // the work that could still publish it, so nothing stale lands later.
        epgJob?.cancel()
        epgJob = null
        channelListJob?.cancel()
        channelListJob = null
        statsJob?.cancel()
        statsJob = null
        _stream.value = null
        _episode.value = target
        watchKey = WatchHistory.episodeKey(target.id)
        _now.value = null
        _next.value = null

        seriesMetaJob?.cancel()
        seriesMetaJob = viewModelScope.launch {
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
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            created.state.collect { _playback.value = it }
        }
        positionJob?.cancel()
        positionJob = viewModelScope.launch {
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
                kotlinx.coroutines.delay(500)
            }
        }
        created
    }

    /**
     * Asks the provider why it refused, then explains it in one sentence.
     * M3U and Stalker playlists have no account API, so they stay silent.
     */
    private suspend fun buildAccountHint(): String? {
        val target = _stream.value ?: return null
        val playlist = playlists.playlist(target.playlistId) ?: return null
        val fresh = accountRefresher.refresh(playlist.id)
        val snapshot = fresh ?: com.iptvplayer.core.account.AccountSnapshot(
            status = playlist.accountStatus,
            expiresAtEpochSeconds = playlist.accountExpiresAt,
            maxConnections = playlist.accountMaxConnections,
            activeConnections = playlist.accountActiveConnections,
            trial = playlist.accountTrial,
        )
        val nowSeconds = System.currentTimeMillis() / 1000
        return com.iptvplayer.core.account.AccountHealth.failureHint(
            state = com.iptvplayer.core.account.AccountHealth.state(snapshot, nowSeconds),
            connections = com.iptvplayer.core.account.AccountHealth.connections(
                snapshot.activeConnections,
                snapshot.maxConnections,
            ),
            daysLeft = com.iptvplayer.core.account.AccountHealth.daysLeft(
                snapshot.expiresAtEpochSeconds,
                nowSeconds,
            ),
            exhausted = com.iptvplayer.core.account.AccountHealth.exhausted(
                snapshot.activeConnections,
                snapshot.maxConnections,
            ),
        )
    }

    private companion object {
        /** Long enough for the bitrate estimate to settle, short enough for a zap. */
        const val QUALITY_SAMPLE_DELAY_MS = 20_000L
        /** Main + three floating windows is the practical decoder budget. */
        const val MAX_FLOATING = 3
        const val PICKER_LIMIT = 40
    }
}
