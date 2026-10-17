package com.iptvplayer.feature.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.core.ui.navigation.PlayerRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.navigation.toRoute
import javax.inject.Inject

/**
 * Owns the player instance of the playback screen.
 *
 * Zapping happens here and not in the navigation graph: switching channels must
 * feel instant and must not push a new entry on the back stack.
 */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val epg: EpgRepository,
    private val playerFactory: IptvPlayerFactory,
) : ViewModel() {

    private val route: PlayerRoute = savedStateHandle.toRoute()

    private val _stream = MutableStateFlow<Stream?>(null)
    val stream: StateFlow<Stream?> = _stream.asStateFlow()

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
    private var resumeWhenVisible = false

    init {
        viewModelScope.launch {
            val start = catalog.channel(route.streamId)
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

    fun togglePlayPause() {
        _player.value?.togglePlayPause()
    }

    fun play() {
        _player.value?.exoPlayer?.play()
    }

    fun pause() {
        _player.value?.exoPlayer?.pause()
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
        resumeWhenVisible = player.exoPlayer.isPlaying
        player.exoPlayer.pause()
    }

    fun onForeground() {
        if (!resumeWhenVisible) return
        resumeWhenVisible = false
        _player.value?.exoPlayer?.play()
    }

    override fun onCleared() {
        playbackJob?.cancel()
        _player.value?.release()
        _player.value = null
    }

    private fun zap(offset: Int) {
        val list = _channelList.value
        val current = _stream.value ?: return
        if (list.size < 2) return
        val index = list.indexOfFirst { it.id == current.id }
        if (index < 0) return
        val target = list[(index + offset + list.size) % list.size]
        viewModelScope.launch { switchTo(target) }
    }

    private suspend fun switchTo(target: Stream) = switchLock.withLock {
        _stream.value = target
        _now.value = null
        _next.value = null

        viewModelScope.launch {
            val (current, upcoming) = epg.nowNext(target)
            _now.value = current
            _next.value = upcoming
        }
        viewModelScope.launch {
            val channels = catalog.channelsOf(target.playlistId, StreamKind.LIVE)
            // Zapping follows the list the user was browsing: the whole playlist
            // when no category is selected, otherwise just that category.
            _channelList.value = channels.filter {
                route.categoryId == null || it.categoryId == route.categoryId
            }
        }

        player().play(target)
    }

    private suspend fun player(): IptvPlayer = playerLock.withLock {
        _player.value?.let { return it }
        val created = playerFactory.create()
        _player.value = created
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            created.state.collect { _playback.value = it }
        }
        created
    }
}
