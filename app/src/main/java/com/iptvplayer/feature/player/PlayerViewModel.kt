package com.iptvplayer.feature.player

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.iptvplayer.core.common.bestEffort
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.RadioStation
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.FloatingPrefs
import com.iptvplayer.core.data.prefs.ImagePreset
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.common.ScreenBrightness
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.RadioStationRepository
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.TrackChoice
import com.iptvplayer.core.player.timeshift.InstantReplay
import com.iptvplayer.core.player.timeshift.InstantReplayTracker
import com.iptvplayer.core.playback.MediaStats
import com.iptvplayer.core.playback.NowPlaying
import com.iptvplayer.core.playback.PlaybackSessionController
import com.iptvplayer.core.playback.RadioSyncState
import com.iptvplayer.core.playback.TrackState
import com.iptvplayer.core.playback.TransportState
import com.iptvplayer.core.reminders.ReminderSwitcher
import com.iptvplayer.core.ui.navigation.PlayerEpisodeRoute
import com.iptvplayer.core.ui.navigation.PlayerRoute
import com.iptvplayer.core.work.RecordingManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A small player floating over the main one. */
data class FloatingSlot(
    val stream: Stream,
    val player: IptvPlayer,
    val corner: Int,
    val widthFraction: Float,
)

/**
 * The muted secondary window of an instant replay: its own player over the
 * loopback playlist, the seconds it covers and how far it has run.
 */
data class InstantReplaySlot(
    val player: IptvPlayer,
    val seconds: Int,
    val startMs: Long,
    val endMs: Long,
    val position: MutableStateFlow<Long>,
)

/**
 * Presenter of the player screen over the app-scoped [PlaybackSessionController].
 *
 * The session owns the player, the media controls, the timeshift buffer and the
 * transport state, and keeps playing across navigation and configuration
 * changes. This ViewModel only holds screen-local UI state (overlay choices,
 * floating windows, picker search, sleep timer) and delegates every playback
 * command to the session's main-thread-validated API.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val session: PlaybackSessionController,
    private val catalog: CatalogRepository,
    private val recording: RecordingManager,
    private val playerFactory: IptvPlayerFactory,
    private val floatingPrefs: FloatingPrefs,
    private val settings: SettingsRepository,
    private val reminderSwitcher: ReminderSwitcher,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {

    private val streamRoute: PlayerRoute? = runCatching { savedStateHandle.toRoute<PlayerRoute>() }
        .getOrNull()
    private val episodeRoute: PlayerEpisodeRoute? =
        runCatching { savedStateHandle.toRoute<PlayerEpisodeRoute>() }.getOrNull()

    private var started = false

    /**
     * Explicit start, called by the screen when the user opens the player.
     * Constructing the ViewModel (rotation, back-stack restoration) must never
     * start playback on its own.
     */
    fun start() {
        if (started) return
        started = true
        val episodeId = episodeRoute?.episodeId
        if (episodeId != null) {
            session.startEpisode(episodeId)
            return
        }
        val route = streamRoute
        if (route == null) {
            session.markFailed()
        } else {
            session.startStream(
                streamId = route.streamId,
                categoryId = route.categoryId,
                catchupStartUtc = route.catchupStartUtc,
                catchupEndUtc = route.catchupEndUtc,
            )
        }
    }

    // ---------------------------------------------------- session projections

    val stream: StateFlow<Stream?> = session.stream
    val episode: StateFlow<Episode?> = session.episode
    val seriesTitle: StateFlow<String?> = session.seriesTitle
    val episodeList: StateFlow<List<Episode>> = session.episodeList
    val channelList: StateFlow<List<Stream>> = session.channelList
    val recentChannels: StateFlow<List<Stream>> = session.recentChannels
    val now: StateFlow<EpgProgram?> = session.now
    val next: StateFlow<EpgProgram?> = session.next
    val accountHint: StateFlow<String?> = session.accountHint
    val player: StateFlow<IptvPlayer?> = session.player
    val transport: StateFlow<TransportState> = session.transport
    val stats: StateFlow<MediaStats> = session.stats
    val tracks: StateFlow<TrackState> = session.tracks
    val sourceHistory: StateFlow<List<SourceHistoryEntry>> = session.sourceHistory
    val position: StateFlow<Long> = session.position
    val bufferedPosition: StateFlow<Long> = session.bufferedPosition
    val speed: StateFlow<Float> = session.speed
    val playing: StateFlow<Boolean> = session.playing
    val nowPlaying: StateFlow<NowPlaying?> = session.nowPlaying

    /** Radio sync of the live player: off, or the station, its delay and its hold. */
    val radioSync: StateFlow<RadioSyncState> = session.radioSync

    // ---------------------------------------------------- screen-local state

    val isRecording: StateFlow<Boolean> = recording.isRecording

    private val _aspectRatio = MutableStateFlow(AspectRatioMode.Fit)
    val aspectRatio: StateFlow<AspectRatioMode> = _aspectRatio.asStateFlow()

    val subtitleScale: StateFlow<Float> = settings.settings
        .map { it.subtitleTextScale }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), 1f)

    val subtitleColor: StateFlow<com.iptvplayer.core.common.SubtitleColor> = settings.settings
        .map { it.subtitleColor }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), com.iptvplayer.core.common.SubtitleColor.White)

    val subtitleEdge: StateFlow<com.iptvplayer.core.common.SubtitleEdge> = settings.settings
        .map { it.subtitleEdge }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), com.iptvplayer.core.common.SubtitleEdge.Outline)

    /** What the arrows do while the overlay is hidden, from Settings. */
    val arrowAction: StateFlow<com.iptvplayer.core.data.prefs.ArrowAction> = settings.settings
        .map { it.arrowAction }
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.iptvplayer.core.data.prefs.ArrowAction.Zap)

    /** Custom remote button mappings, from Settings. */
    val remoteButtons: StateFlow<com.iptvplayer.core.data.prefs.RemoteButtonMappings> = settings.settings
        .map { it.remoteButtons }
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.iptvplayer.core.data.prefs.RemoteButtonMappings.Default)

    val audioDelayMs: StateFlow<Int> = settings.settings
        .map { it.audioDelayMs }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val hardwareDecoding: StateFlow<Boolean> = settings.settings
        .map { it.useHardwareDecoding }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val videoSharpening: StateFlow<Boolean> = settings.settings
        .map { it.videoSharpening }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val imagePreset: StateFlow<ImagePreset> = settings.settings
        .map { it.imagePreset }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ImagePreset.Standard)

    /** Persisted brightness, restored when the player's transient drag ends. */
    val screenBrightness: StateFlow<ScreenBrightness> = settings.settings
        .map { it.screenBrightness }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ScreenBrightness.System)

    val forceDisplayMode: StateFlow<Boolean> = settings.settings
        .map { it.forceDisplayMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _floating = MutableStateFlow<List<FloatingSlot>>(emptyList())
    val floating: StateFlow<List<FloatingSlot>> = _floating.asStateFlow()

    // Secondary windows only decode while their picture can be seen: not
    // while the app is backgrounded (ON_STOP) and not while the player is in
    // PiP, where only the main picture is shown.
    private var inPip = false
    private var backgrounded = false
    private var floatingSuspended = false

    /** Windows that were playing when they were suspended: resumed when visible. */
    private val floatingResume = mutableSetOf<IptvPlayer>()

    /** Windows requested while suspended: started when visible. */
    private val floatingPending = mutableSetOf<IptvPlayer>()

    private val _replay = MutableStateFlow<InstantReplaySlot?>(null)
    val replay: StateFlow<InstantReplaySlot?> = _replay.asStateFlow()

    /** Why the last replay request could not start (or could not play), if any. */
    private val _replayNotice = MutableStateFlow<InstantReplay.Reason?>(null)
    val replayNotice: StateFlow<InstantReplay.Reason?> = _replayNotice.asStateFlow()

    private var replayJob: Job? = null
    private var replayGeneration = 0L

    private val _pickerQuery = MutableStateFlow("")
    val pickerQuery: StateFlow<String> = _pickerQuery.asStateFlow()

    private val _pickerResults = MutableStateFlow<List<Stream>>(emptyList())
    val pickerResults: StateFlow<List<Stream>> = _pickerResults.asStateFlow()

    private var pickerJob: Job? = null

    private val _sleepMinutes = MutableStateFlow<Int?>(null)

    /** Minutes left on the sleep timer, or null when it is off. */
    val sleepMinutes: StateFlow<Int?> = _sleepMinutes.asStateFlow()
    private var sleepJob: Job? = null

    init {
        // A switch reminder fires while the viewer is watching something else;
        // this presenter forwards it to the session only while the player is open.
        viewModelScope.launch {
            reminderSwitcher.requests.collect { streamId ->
                val target = catalog.channel(streamId) ?: return@collect
                if (target.id != session.stream.value?.id) zapTo(target)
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
        // A tune replaces the buffer the replay reads: the window closes with it.
        viewModelScope.launch {
            session.stream
                .map { it?.id }
                .distinctUntilChanged()
                .drop(1)
                .collect { closeReplay() }
        }
        // Casting hands the picture to the receiver: the local replay player
        // has no source left and must release its decoder at once.
        viewModelScope.launch {
            session.stats
                .map { it.isCasting }
                .distinctUntilChanged()
                .collect { casting -> if (casting) closeReplay() }
        }
    }

    // ---------------------------------------------------- playback commands

    fun next() = session.next()

    fun previous() = session.previous()

    fun zapTo(target: Stream) = session.zapTo(target)

    /** Selects a live channel by id through the session's permitted playlist. */
    fun zapToChannel(channelId: Long) = session.zapToChannel(channelId)

    fun zapToEpisode(target: Episode) = session.zapToEpisode(target)

    fun togglePlayPause() = session.togglePlayPause()

    fun play() = session.play()

    fun pause() = session.pause()

    fun seekTo(positionMs: Long) = session.seekTo(positionMs)

    fun seekBy(deltaMs: Long) = session.seekBy(deltaMs)

    fun goLive() = session.goLive()

    fun setVolume(value: Float) = session.setVolume(value)

    fun retry() = session.retry()

    fun retryNextSource() = session.retryNextSource()

    fun selectAudioTrack(choice: TrackChoice) = session.selectAudioTrack(choice)

    fun selectTextTrack(choice: TrackChoice?) = session.selectTextTrack(choice)

    fun setSpeed(value: Float) = session.setSpeed(value)

    fun setVideoSharpening(value: Boolean) = session.setVideoSharpening(value)

    fun setImagePreset(value: ImagePreset) = session.setImagePreset(value)

    fun setAudioDelay(ms: Int) = session.setAudioDelay(ms)

    fun startRadio(station: RadioStation) = session.startRadio(station)

    fun clearRadioError() = session.clearRadioError()

    fun stopRadio() = session.stopRadio()

    fun setRadioDelay(ms: Int) = session.setRadioDelay(ms)

    fun setHardwareDecoding(value: Boolean) = session.setHardwareDecoding(value)

    fun onBackground() {
        // The secondary window never survives the player leaving the screen.
        closeReplay()
        backgrounded = true
        syncFloatingPlayback()
        session.onBackground()
    }

    fun onForeground() {
        backgrounded = false
        syncFloatingPlayback()
        session.onForeground()
    }

    /** Explicit user action: leaves playback and releases the session's player. */
    fun stop() {
        closeReplay()
        releaseFloating()
        setSleepTimer(null)
        session.stop()
    }

    fun cycleAspectRatio() {
        _aspectRatio.value = _aspectRatio.value.next()
    }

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
        session.addExternalSubtitle(uri, mime, language)
        session.stream.value?.let { stream ->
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
            session.stream.value?.let { stream ->
                viewModelScope.launch { recording.start(stream) }
            }
        }
    }

    fun setPickerQuery(value: String) {
        _pickerQuery.value = value
    }

    /** Channel number lookup inside the current playlist, for numeric zapping. */
    suspend fun findByNumber(number: Int): Stream? = session.findByNumber(number)

    /** Now/next for one guide row, resolved against the channel's EPG key and offset. */
    suspend fun guideNowNext(stream: Stream): Pair<EpgProgram?, EpgProgram?> =
        session.guideNowNext(stream)

    /** Pauses playback after [minutes]; null cancels it. */
    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        sleepJob = null
        _sleepMinutes.value = minutes
        if (minutes == null) return
        sleepJob = viewModelScope.launch {
            kotlinx.coroutines.delay(minutes * 60_000L)
            session.pause()
            _sleepMinutes.value = null
        }
    }

    // ---------------------------------------------------- floating windows

    /**
     * Adds a floating window over the full-screen player. The floating player
     * is muted and optionally capped at 480p: the main channel keeps the audio.
     */
    fun addFloating(stream: Stream) {
        if (session.stream.value?.id == stream.id) return
        if (_floating.value.any { it.stream.id == stream.id }) return
        if (_floating.value.size >= MAX_FLOATING) return
        viewModelScope.launch {
            // Full quality by default: a Shield decodes several HD windows.
            // The SD cap is opt-in for weak boxes.
            val sdCap = settings.settings.first().floatingSdCap
            val player = playerFactory.create(enableCast = false)
            if (sdCap) player.setMaxVideoSize(854, 480)
            player.setVolume(0f)
            // Requested while hidden (PiP, ON_STOP, or a race with either):
            // the window is listed and starts when the picture is back,
            // instead of opening a stream nobody can see.
            if (floatingSuspended) floatingPending += player else player.play(stream)
            _floating.value = _floating.value + floatingSlot(stream, player)
        }
    }

    private fun floatingSlot(stream: Stream, player: IptvPlayer) = FloatingSlot(
        stream = stream,
        player = player,
        corner = floatingPrefs.corner(stream.uid),
        widthFraction = floatingPrefs.widthFraction(stream.uid),
    )

    fun removeFloating(index: Int) {
        val current = _floating.value.toMutableList()
        if (index !in current.indices) return
        val removed = current.removeAt(index)
        forgetFloating(removed.player)
        removed.player.release()
        _floating.value = current
    }

    /**
     * The floating channel becomes the main one; the old main drops to a window.
     *
     * Both players are already running the streams they show, so the swap
     * reuses them instead of releasing and reloading (which made the promoted
     * channel stutter and dropped the PiP window's playback position).
     */
    fun promoteFloating(index: Int) {
        val slot = _floating.value.getOrNull(index) ?: return
        val oldMain = session.stream.value
        val oldPlayer = session.player.value
        if (oldPlayer == null) {
            // No main player yet: fall back to the reloading path.
            val current = _floating.value.toMutableList()
            val removed = current.removeAt(index)
            forgetFloating(removed.player)
            removed.player.release()
            _floating.value = current
            viewModelScope.launch {
                session.zapTo(slot.stream)
                if (oldMain != null && oldMain.id != slot.stream.id) addFloating(oldMain)
            }
            return
        }
        val mainVolume = oldPlayer.activePlayer.volume
        val current = _floating.value.toMutableList()
        current.removeAt(index)
        forgetFloating(slot.player)

        // Reuse the floating player as the main one.
        recording.stop()
        _floating.value = current
        if (oldMain != null && oldMain.id != slot.stream.id) {
            session.adopt(slot.stream, slot.player, releasePrevious = false)
            slot.player.setVolume(mainVolume)
            oldPlayer.setVolume(0f)
            _floating.value = _floating.value + floatingSlot(oldMain, oldPlayer)
            // The demoted channel is a secondary window now: if the screen is
            // already hidden it must not keep decoding.
            syncFloatingPlayback()
        } else {
            oldPlayer.release()
            session.adopt(slot.stream, slot.player, releasePrevious = false)
            slot.player.setVolume(mainVolume)
        }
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

    /** The picture went to PiP or came back: hidden windows follow it. */
    fun setFloatingPaused(paused: Boolean) {
        inPip = paused
        syncFloatingPlayback()
    }

    private fun syncFloatingPlayback() {
        if (backgrounded || inPip) suspendFloating() else resumeFloating()
    }

    /**
     * Pauses every floating window, remembering which ones were playing: only
     * those come back. Repeated calls keep the first record, so a PiP detour
     * inside a background detour cannot lose it.
     */
    private fun suspendFloating() {
        floatingSuspended = true
        _floating.value.forEach { slot ->
            if (slot.player.activePlayer.playWhenReady) floatingResume += slot.player
            slot.player.activePlayer.pause()
        }
    }

    private fun resumeFloating() {
        if (!floatingSuspended) return
        floatingSuspended = false
        val resume = floatingResume.toSet()
        val pending = floatingPending.toSet()
        floatingResume.clear()
        floatingPending.clear()
        _floating.value.forEach { slot ->
            when {
                // Requested while hidden: it never started, so start it now.
                slot.player in pending -> slot.player.play(slot.stream)
                slot.player in resume -> slot.player.activePlayer.play()
            }
        }
    }

    /** A player that left the floating list must never be resumed later. */
    private fun forgetFloating(player: IptvPlayer) {
        floatingResume -= player
        floatingPending -= player
    }

    private fun updateFloating(index: Int, transform: (FloatingSlot) -> FloatingSlot) {
        val current = _floating.value.toMutableList()
        if (index !in current.indices) return
        current[index] = transform(current[index])
        _floating.value = current
    }

    private fun releaseFloating() {
        _floating.value.forEach { it.player.release() }
        _floating.value = emptyList()
        floatingResume.clear()
        floatingPending.clear()
    }

    // ---------------------------------------------------- instant replay

    /**
     * Starts a muted 15/30 s replay of the local timeshift window in a
     * secondary window.
     *
     * Only the loopback buffer is read: no upstream connection is opened, the
     * provider is never a fallback and the live picture is never seeked. When
     * the buffer cannot cover the request, [replayNotice] says why instead of
     * starting a window that would show the wrong second.
     */
    fun replay(seconds: Int) {
        val main = session.player.value
        val plan = InstantReplay.plan(
            window = main?.replayWindow(),
            // Read the position now instead of the 500 ms flow: right after a
            // re-prepare the flow can still hold the previous window's second.
            positionMs = main?.activePlayer?.currentPosition ?: 0L,
            seconds = seconds,
            casting = session.stats.value.isCasting,
        )
        when (plan) {
            is InstantReplay.Plan.Unavailable -> _replayNotice.value = plan.reason
            is InstantReplay.Plan.Play -> startReplay(seconds)
        }
    }

    /** Closes the replay window and releases its player right away. */
    fun closeReplay() {
        replayGeneration++
        replayJob?.cancel()
        replayJob = null
        _replay.value?.player?.release()
        _replay.value = null
    }

    fun dismissReplayNotice() {
        _replayNotice.value = null
    }

    private fun startReplay(seconds: Int) {
        closeReplay()
        _replayNotice.value = null
        val generation = ++replayGeneration
        replayJob = viewModelScope.launch {
            // The replay player gets no timeshift of its own: it reads the
            // main session's loopback playlist and can never touch the provider.
            val replayPlayer = try {
                playerFactory.create(enableCast = false, timeshift = false)
            } catch (cancelled: CancellationException) {
                // A newer replay or a tune superseded this one: not a failure.
                throw cancelled
            } catch (_: Exception) {
                _replayNotice.value = InstantReplay.Reason.Failed
                return@launch
            }
            if (generation != replayGeneration) {
                // A newer replay, a tune or a dismiss won while it was created.
                replayPlayer.release()
                return@launch
            }
            // The ring kept sliding while the player was created: plan again on
            // the window as it is right before opening, never on a stale one.
            val main = session.player.value
            val fresh = InstantReplay.plan(
                window = main?.replayWindow(),
                positionMs = main?.activePlayer?.currentPosition ?: 0L,
                seconds = seconds,
                casting = session.stats.value.isCasting,
            )
            if (fresh !is InstantReplay.Plan.Play) {
                replayPlayer.release()
                _replayNotice.value = (fresh as InstantReplay.Plan.Unavailable).reason
                return@launch
            }
            replayPlayer.setVolume(0f)
            replayPlayer.play(fresh.playlistUrl, StreamKind.LIVE, startPositionMs = fresh.startMs)
            val position = MutableStateFlow(fresh.startMs)
            _replay.value = InstantReplaySlot(replayPlayer, seconds, fresh.startMs, fresh.endMs, position)
            val tracker = InstantReplayTracker(fresh.startMs, seconds)
            while (generation == replayGeneration) {
                val current = replayPlayer.activePlayer.currentPosition
                position.value = current
                val status = replayPlayer.state.value.status
                val running = tracker.update(
                    positionMs = current,
                    failed = status is PlaybackStatus.Failed,
                    ended = status == PlaybackStatus.Ended,
                )
                if (!running) break
                delay(REPLAY_POLL_MS)
            }
            if (generation != replayGeneration) return@launch
            if (tracker.failed) _replayNotice.value = InstantReplay.Reason.Failed
            closeReplay()
        }
    }

    override fun onCleared() {
        // The presenter may leave the back stack (rotation, navigation): the
        // app-scoped session keeps its player and media session alive. Only
        // screen-local resources belong to this ViewModel.
        closeReplay()
        releaseFloating()
        pickerJob?.cancel()
        sleepJob?.cancel()
    }

    private companion object {
        /** Main + three floating windows is the practical decoder budget. */
        const val MAX_FLOATING = 3
        const val PICKER_LIMIT = 40

        /** How often the replay window checks whether it caught up. */
        const val REPLAY_POLL_MS = 250L
    }
}

/**
 * The station catalog for the player's radio picker.
 *
 * A view model of its own because the player never needs the catalog, only the
 * picker does: it is created when the picker opens, and the catalog's DataStore
 * is read only while the picker is subscribed.
 */
@HiltViewModel
class PlayerRadioStationsViewModel @Inject constructor(
    radioStations: RadioStationRepository,
) : ViewModel() {

    val stations: StateFlow<List<RadioStation>> = radioStations.stations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())
}
