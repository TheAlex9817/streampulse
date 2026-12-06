package com.iptvplayer.feature.player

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
import com.iptvplayer.core.data.repo.WatchHistoryRepository
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.core.ui.navigation.PlayerEpisodeRoute
import com.iptvplayer.core.ui.navigation.PlayerRoute
import com.iptvplayer.core.work.RecordingManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
) : ViewModel() {

    private val streamRoute: PlayerRoute? = runCatching { savedStateHandle.toRoute<PlayerRoute>() }
        .getOrNull()
    private val episodeRoute: PlayerEpisodeRoute? =
        runCatching { savedStateHandle.toRoute<PlayerEpisodeRoute>() }.getOrNull()

    private val _stream = MutableStateFlow<Stream?>(null)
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

    fun toggleRecording() {
        if (recording.isRecording.value) {
            recording.stop()
        } else {
            _stream.value?.let(recording::start)
        }
    }

    /** Every episode of the series being watched: the zap queue. */
    private val _episodeList = MutableStateFlow<List<Episode>>(emptyList())
    val episodeList: StateFlow<List<Episode>> = _episodeList.asStateFlow()

    /** Current playback position and the end of the buffered range, for timeshift. */
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()
    private val _bufferedPosition = MutableStateFlow(0L)
    val bufferedPosition: StateFlow<Long> = _bufferedPosition.asStateFlow()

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
    private var resumeWhenVisible = false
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
                    artworkUrl = stream.logoUrl,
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
                if (state.status == PlaybackStatus.Ended) {
                    watchKey?.let { history.clear(it) }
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
                switchTo(start)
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
            val channels = catalog.channelsOf(slot.stream.playlistId, slot.stream.kind)
            val categoryId = _selectedCategoryId.value
            _channelList.value = channels.filter {
                categoryId == null || it.categoryId == categoryId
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
        val player = _player.value ?: return
        resumeWhenVisible = player.activePlayer.isPlaying
        player.activePlayer.pause()
    }

    fun onForeground() {
        if (!resumeWhenVisible) return
        resumeWhenVisible = false
        _player.value?.activePlayer?.play()
    }

    override fun onCleared() {
        pipController.clearPlayback()
        _floating.value.forEach { it.player.release() }
        _floating.value = emptyList()
        playbackJob?.cancel()
        positionJob?.cancel()
        epgJob?.cancel()
        channelListJob?.cancel()
        recording.stop()
        _player.value?.release()
        _player.value = null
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

    private suspend fun switchTo(target: Stream) = switchLock.withLock {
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
            val channels = catalog.channelsOf(target.playlistId, target.kind)
            // Zapping follows the category the viewer is actually browsing:
            // the whole playlist when none is selected.
            val categoryId = _selectedCategoryId.value
            _channelList.value = channels.filter {
                categoryId == null || it.categoryId == categoryId
            }
        }

        val resume = if (target.kind != StreamKind.LIVE) {
            history.position(WatchHistory.streamKey(target.id))
        } else {
            0L
        }
        player().play(target, startPositionMs = resume)
    }

    private suspend fun switchToEpisode(target: Episode) = switchLock.withLock {
        persistProgress()
        recording.stop()
        _episode.value = target
        watchKey = WatchHistory.episodeKey(target.id)
        _now.value = null
        _next.value = null

        viewModelScope.launch {
            _seriesTitle.value = catalog.channel(target.streamId)?.displayName
            _episodeList.value = series.episodes(target.streamId).first()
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

    private companion object {
        /** Main + three floating windows is the practical decoder budget. */
        const val MAX_FLOATING = 3
        const val PICKER_LIMIT = 40
    }
}
