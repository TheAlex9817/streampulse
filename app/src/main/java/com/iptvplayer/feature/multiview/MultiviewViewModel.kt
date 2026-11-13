package com.iptvplayer.feature.multiview

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.ui.navigation.MultiviewRoute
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
import javax.inject.Inject

/** One tile: the channel and the ExoPlayer instance decoding it. */
data class MultiviewSlot(
    val stream: Stream,
    val player: IptvPlayer,
)

/**
 * Two to four channels playing at once.
 *
 * Android's PiP is one window per app, so "several PiP windows" is not a thing
 * the OS offers. The multiview is the in-app equivalent: every tile has its own
 * player and only the focused tile carries audio. When the activity enters PiP,
 * the screen shows the focused tile alone and pauses the rest.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class MultiviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val playlists: PlaylistRepository,
    private val playerFactory: IptvPlayerFactory,
    private val pipController: PipController,
) : ViewModel() {

    private val route: MultiviewRoute? = runCatching {
        savedStateHandle.toRoute<MultiviewRoute>()
    }.getOrNull()

    private val _slots = MutableStateFlow<List<MultiviewSlot>>(emptyList())
    val slots: StateFlow<List<MultiviewSlot>> = _slots.asStateFlow()

    private val _active = MutableStateFlow(0)
    val active: StateFlow<Int> = _active.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _results = MutableStateFlow<List<Stream>>(emptyList())
    val results: StateFlow<List<Stream>> = _results.asStateFlow()

    private var searchJob: Job? = null
    private var stateJob: Job? = null

    init {
        launchSearch()
        viewModelScope.launch {
            val playlistId = route?.playlistId
                ?: playlists.playlists().firstOrNull()?.id
                ?: return@launch
            val picked = catalog.firstStreams(
                playlistId = playlistId,
                kind = StreamKind.LIVE,
                categoryId = route?.categoryId,
                limit = MAX_TILES,
            )
            val created = ArrayList<MultiviewSlot>(picked.size)
            picked.forEachIndexed { index, stream ->
                created += MultiviewSlot(stream, createPlayer(stream, muted = index != 0))
            }
            _slots.value = created
            observeActive()
        }
    }

    fun setActive(index: Int) {
        val current = _slots.value
        if (index !in current.indices) return
        current.forEachIndexed { i, slot ->
            slot.player.setVolume(if (i == index) 1f else 0f)
        }
        _active.value = index
        observeActive()
    }

    fun add(stream: Stream) {
        if (_slots.value.size >= MAX_TILES) return
        viewModelScope.launch {
            val slot = MultiviewSlot(
                stream,
                createPlayer(stream, muted = _slots.value.isNotEmpty()),
            )
            _slots.value = _slots.value + slot
            if (_slots.value.size == 1) setActive(0)
        }
    }

    fun replace(index: Int, stream: Stream) {
        if (index !in _slots.value.indices) return
        viewModelScope.launch {
            val current = _slots.value.toMutableList()
            if (index !in current.indices) return@launch
            current[index].player.release()
            current[index] = MultiviewSlot(
                stream,
                createPlayer(stream, muted = index != _active.value),
            )
            _slots.value = current
            if (index == _active.value) observeActive()
        }
    }

    fun remove(index: Int) {
        val current = _slots.value.toMutableList()
        if (index !in current.indices) return
        current.removeAt(index).player.release()
        _slots.value = current
        if (current.isEmpty()) {
            pipController.clearPlayback()
            return
        }
        setActive(_active.value.coerceAtMost(current.lastIndex))
    }

    fun setPipMode(inPip: Boolean) {
        _slots.value.forEachIndexed { i, slot ->
            if (i == _active.value) return@forEachIndexed
            if (inPip) slot.player.activePlayer.pause() else slot.player.activePlayer.play()
        }
    }

    /** Leaving the mosaic (e.g. opening one tile full-screen) stops every tile. */
    fun pauseAll() {
        _slots.value.forEach { it.player.activePlayer.pause() }
    }

    fun resumeAll() {
        _slots.value.forEach { it.player.activePlayer.play() }
    }

    fun setQuery(value: String) {
        _query.value = value
    }

    private fun launchSearch() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _query
                .debounce(250)
                .distinctUntilChanged()
                .collect { text ->
                    _results.value = catalog.search(StreamKind.LIVE, text, SEARCH_LIMIT)
                }
        }
    }

    private fun observeActive() {
        stateJob?.cancel()
        val slot = _slots.value.getOrNull(_active.value) ?: return
        stateJob = viewModelScope.launch {
            slot.player.state.collect { state ->
                pipController.updatePlayback(
                    isPlaying = state.isPlaying,
                    videoWidth = state.videoWidth,
                    videoHeight = state.videoHeight,
                )
            }
        }
    }

    private suspend fun createPlayer(stream: Stream, muted: Boolean): IptvPlayer {
        val player = playerFactory.create(enableCast = false)
        player.play(stream)
        player.setVolume(if (muted) 0f else 1f)
        return player
    }

    override fun onCleared() {
        pipController.clearPlayback()
        _slots.value.forEach { it.player.release() }
        _slots.value = emptyList()
        super.onCleared()
    }

    private companion object {
        const val MAX_TILES = 4
        const val SEARCH_LIMIT = 40
    }
}
