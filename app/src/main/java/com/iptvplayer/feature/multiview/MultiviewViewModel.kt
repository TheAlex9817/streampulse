package com.iptvplayer.feature.multiview

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.playback.PlaybackSessionController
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
 * A fully configurable mosaic of live channels.
 *
 * The layout (1, 2, 1+2, 1+3, 2x2, 3x2, 2x3, 3x3) and the channel in every
 * tile are persisted, so the mosaic the viewer built survives a restart. Audio
 * follows the focused tile; the rest keep decoding muted. Android's PiP is a
 * single window per app, so entering PiP narrows the mosaic to the focused
 * tile and pauses the others.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class MultiviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val playlists: PlaylistRepository,
    private val playerFactory: IptvPlayerFactory,
    private val pipController: PipController,
    private val playbackSession: PlaybackSessionController,
    private val settings: SettingsRepository,
    @param:dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {

    /** Panes this device can decode without the platform killing the app. */
    private val paneBudget: Int = run {
        val manager = context.getSystemService(android.app.ActivityManager::class.java)
        com.iptvplayer.core.common.DeviceMemoryBudget.maxPanes(
            memoryClassMb = manager?.memoryClass ?: 256,
            isLowRam = manager?.isLowRamDevice == true,
        )
    }

    private val _maxPanes = MutableStateFlow(paneBudget)
    val maxPanes: StateFlow<Int> = _maxPanes.asStateFlow()

    /** True when the last pick was larger than the budget and had to shrink. */
    private val _budgetLimited = MutableStateFlow(false)
    val budgetLimited: StateFlow<Boolean> = _budgetLimited.asStateFlow()

    /** Panes the provider's connection count allows, once known. */
    private var providerPanes: Int? = null

    /** True when the mosaic was cut by the provider's connection limit. */
    private val _providerLimited = MutableStateFlow(false)
    val providerLimited: StateFlow<Boolean> = _providerLimited.asStateFlow()

    private val _providerPaneCount = MutableStateFlow<Int?>(null)
    val providerPaneCount: StateFlow<Int?> = _providerPaneCount.asStateFlow()

    private fun capacity(): Int =
        com.iptvplayer.core.common.MultiviewCapacity.panes(paneBudget, providerPanes)

    private val route: MultiviewRoute? = runCatching {
        savedStateHandle.toRoute<MultiviewRoute>()
    }.getOrNull()

    private val _layout = MutableStateFlow(MultiviewLayout.Grid2x2)
    val layout: StateFlow<MultiviewLayout> = _layout.asStateFlow()

    /** Always [MultiviewLayout.tileCount] entries; null means an empty tile. */
    private val _slots = MutableStateFlow<List<MultiviewSlot?>>(emptyList())
    val slots: StateFlow<List<MultiviewSlot?>> = _slots.asStateFlow()

    private val _active = MutableStateFlow(0)
    val active: StateFlow<Int> = _active.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _results = MutableStateFlow<List<Stream>>(emptyList())
    val results: StateFlow<List<Stream>> = _results.asStateFlow()

    private var searchJob: Job? = null
    private var stateJob: Job? = null
    private var handedOff = false

    init {
        launchSearch()
        viewModelScope.launch {
            // The provider's stream allowance is a hard refusal at play time,
            // so it caps the mosaic together with the heap.
            providerPanes = com.iptvplayer.core.common.MultiviewCapacity.providerLimit(
                playlists.playlists().map { it.accountMaxConnections },
            )
            _providerPaneCount.value = providerPanes
            _maxPanes.value = capacity()
            val current = _layout.value
            if (current.tileCount > capacity()) setLayout(current)
        }
        viewModelScope.launch { restore() }
    }

    private suspend fun restore() {
        val snapshot = settings.settings.first()
        val savedLayout = MultiviewLayout.fromId(snapshot.multiviewLayout)
        // A mosaic saved on a bigger box is trimmed here, not when the box dies.
        val safeLayout = clampToBudget(savedLayout)
        _budgetLimited.value = safeLayout != savedLayout && savedLayout.tileCount > paneBudget
        _providerLimited.value = safeLayout != savedLayout &&
            savedLayout.tileCount <= paneBudget && providerPanes != null
        val playlistId = route?.playlistId
            ?: playlists.playlists().firstOrNull()?.id
            ?: return
        val seed = catalog.firstStreams(
            playlistId = playlistId,
            kind = StreamKind.LIVE,
            categoryId = route?.categoryId,
            limit = maxOf(safeLayout.tileCount, MULTIVIEW_SEED),
        )

        val hasSaved = snapshot.multiviewChannels.isNotBlank()
        val savedIds = snapshot.multiviewChannels
            .split(',')
            .map { it.trim().toLongOrNull() ?: EMPTY_ID }

        val picked = arrayOfNulls<Stream>(safeLayout.tileCount)
        val missing = BooleanArray(safeLayout.tileCount)
        val used = HashSet<Long>()
        for (index in 0 until safeLayout.tileCount) {
            val id = savedIds.getOrNull(index) ?: EMPTY_ID
            if (id <= 0L) continue
            val stream = seed.firstOrNull { it.id == id }
                ?: catalog.channel(id)?.takeIf { it.kind == StreamKind.LIVE }
            if (stream != null) {
                picked[index] = stream
                used += stream.id
            } else {
                missing[index] = true
            }
        }

        // First run: seed the whole mosaic. Later: refill only tiles whose
        // channel disappeared from the playlist, and respect explicit empties.
        var fillIndex = 0
        for (index in 0 until safeLayout.tileCount) {
            if (picked[index] != null) continue
            if (hasSaved && !missing[index]) continue
            while (fillIndex < seed.size && seed[fillIndex].id in used) fillIndex++
            if (fillIndex >= seed.size) continue
            picked[index] = seed[fillIndex]
            used += seed[fillIndex].id
            fillIndex++
        }

        val built = ArrayList<MultiviewSlot?>(safeLayout.tileCount)
        picked.forEachIndexed { index, stream ->
            built += stream?.let { createSlot(it, muted = index != 0) }
        }
        _layout.value = safeLayout
        _slots.value = built
        _active.value = 0
        observeActive()
    }

    /** The largest preset that fits, used when the picked one does not. */
    private fun clampToBudget(layout: MultiviewLayout): MultiviewLayout =
        if (layout.tileCount <= capacity()) {
            layout
        } else {
            MultiviewLayout.entries
                .filter { it.tileCount <= capacity() }
                .maxByOrNull { it.tileCount }
                ?: MultiviewLayout.Single
        }

    fun setLayout(requested: MultiviewLayout) {
        val newLayout = clampToBudget(requested)
        val cut = newLayout != requested
        _budgetLimited.value = cut && requested.tileCount > paneBudget
        _providerLimited.value = cut && requested.tileCount <= paneBudget &&
            providerPanes != null && requested.tileCount > capacity()
        if (newLayout == _layout.value) return
        val current = _slots.value
        current.drop(newLayout.tileCount).forEach { it?.player?.release() }
        _layout.value = newLayout
        _slots.value = List(newLayout.tileCount) { index -> current.getOrNull(index) }
        val preferred = _active.value.coerceIn(0, newLayout.tileCount - 1)
        val target = resolveActiveIndex(_slots.value.map { it != null }, preferred)
        if (target >= 0) {
            setActive(target)
        } else {
            // Every tile is empty: leaving the old index behind would make the
            // next put() index a list that no longer has it.
            _active.value = 0
            pipController.clearPlayback()
        }
        persist()
    }

    fun setActive(index: Int) {
        val current = _slots.value
        if (index !in current.indices || current[index] == null) return
        current.forEachIndexed { i, slot ->
            slot?.player?.setVolume(if (i == index) 1f else 0f)
        }
        _active.value = index
        observeActive()
    }

    /** Puts [stream] in [index]; a null index fills the first empty tile. */
    fun put(stream: Stream, index: Int? = null) {
        val target = index ?: _slots.value.indexOfFirst { it == null }
        if (target < 0 || target >= _slots.value.size) {
            // No empty tile: replace the focused one.
            if (_slots.value.isEmpty()) return
            put(stream, _active.value)
            return
        }
        viewModelScope.launch {
            val current = _slots.value.toMutableList()
            current[target]?.player?.release()
            current[target] = createSlot(stream, muted = target != _active.value)
            _slots.value = current
            if (target == _active.value || current.getOrNull(_active.value) == null) {
                setActive(target)
            }
            persist()
        }
    }

    fun remove(index: Int) {
        if (index !in _slots.value.indices) return
        val current = _slots.value.toMutableList()
        current[index]?.player?.release()
        current[index] = null
        _slots.value = current
        val next = current.indexOfFirst { it != null }
        if (next >= 0) setActive(next) else pipController.clearPlayback()
        persist()
    }

    /** Exchanges two tiles without restarting their players. */
    fun swap(first: Int, second: Int) {
        val current = _slots.value
        if (first !in current.indices || second !in current.indices || first == second) return
        val mutable = current.toMutableList()
        val tmp = mutable[first]
        mutable[first] = mutable[second]
        mutable[second] = tmp
        _slots.value = mutable
        setActive(_active.value)
        persist()
    }

    /**
     * Fullscreen hands the focused tile's session to the app-scoped
     * [PlaybackSessionController] instead of letting the player route create a
     * second owner. The other tiles are released first: nine decoders must not
     * stay alive behind the fullscreen player.
     */
    fun handoffFullscreen(index: Int): Stream? {
        val slot = _slots.value.getOrNull(index) ?: return null
        _slots.value.forEachIndexed { i, other ->
            if (i != index && other != null) other.player.release()
        }
        _slots.value = List(_slots.value.size) { null }
        _active.value = 0
        stateJob?.cancel()
        stateJob = null
        handedOff = true
        playbackSession.adopt(slot.stream, slot.player)
        return slot.stream
    }

    /** Rebuilds the mosaic after coming back from a fullscreen handoff. */
    fun restoreAfterHandoff() {
        if (!handedOff) return
        handedOff = false
        if (_slots.value.all { it == null }) {
            viewModelScope.launch { restore() }
        }
    }

    fun setPipMode(inPip: Boolean) {
        _slots.value.forEachIndexed { i, slot ->
            if (i == _active.value || slot == null) return@forEachIndexed
            if (inPip) slot.player.activePlayer.pause() else slot.player.activePlayer.play()
        }
    }

    fun pauseAll() {
        _slots.value.forEach { it?.player?.activePlayer?.pause() }
    }

    fun resumeAll() {
        _slots.value.forEach { it?.player?.activePlayer?.play() }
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

    private suspend fun createSlot(stream: Stream, muted: Boolean): MultiviewSlot {
        // No ring per pane: four streams with four buffers is not the deal.
        val player = playerFactory.create(enableCast = false, timeshift = false)
        player.play(stream)
        player.setVolume(if (muted) 0f else 1f)
        return MultiviewSlot(stream, player)
    }

    private fun persist() {
        viewModelScope.launch {
            settings.setMultiviewLayout(_layout.value.id)
            settings.setMultiviewChannels(
                _slots.value.joinToString(",") { it?.stream?.id?.toString() ?: EMPTY_ID.toString() },
            )
        }
    }

    override fun onCleared() {
        pipController.clearPlayback()
        _slots.value.forEach { it?.player?.release() }
        _slots.value = emptyList()
    }

    private companion object {
        const val MULTIVIEW_SEED = 9
        const val SEARCH_LIMIT = 40
        const val EMPTY_ID = -1L
    }
}

/**
 * Keeps the focused tile valid when the mosaic changes: the current tile when
 * it still holds a channel, otherwise the first occupied one, otherwise -1.
 */
internal fun resolveActiveIndex(occupied: List<Boolean>, current: Int): Int {
    if (occupied.getOrNull(current) == true) return current
    return occupied.indexOfFirst { it }
}
