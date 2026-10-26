package com.iptvplayer.feature.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.SeriesRepository
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.core.ui.navigation.PlayerEpisodeRoute
import com.iptvplayer.core.ui.navigation.PlayerRoute
import com.iptvplayer.core.work.RecordingManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val epg: EpgRepository,
    private val series: SeriesRepository,
    private val recording: RecordingManager,
    private val playerFactory: IptvPlayerFactory,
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

    init {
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
        // A recording is tied to one channel: zapping stops it instead of
        // leaving a parallel download of the old stream running.
        recording.stop()
        _stream.value = target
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

        player().play(target)
    }

    private suspend fun switchToEpisode(target: Episode) = switchLock.withLock {
        recording.stop()
        _episode.value = target
        _now.value = null
        _next.value = null

        viewModelScope.launch {
            _seriesTitle.value = catalog.channel(target.streamId)?.displayName
            _episodeList.value = series.episodes(target.streamId).first()
        }

        player().play(target.streamUrl, StreamKind.SERIES)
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
            while (true) {
                val p = _player.value?.activePlayer
                if (p != null) {
                    _position.value = p.currentPosition
                    _bufferedPosition.value = p.bufferedPosition
                }
                kotlinx.coroutines.delay(500)
            }
        }
        created
    }
}
