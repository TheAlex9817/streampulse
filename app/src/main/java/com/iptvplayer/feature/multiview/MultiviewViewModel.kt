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
import com.iptvplayer.core.security.ParentalGate
import com.iptvplayer.core.ui.navigation.MultiviewRoute
import com.iptvplayer.core.ui.navigation.decodeMultiviewStreamIds
import com.iptvplayer.feature.player.permittedLiveChannel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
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
    private val parentalGate: ParentalGate,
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

    /**
     * Bumped every time the mosaic is replaced. A restore opens players across
     * suspensions; when the viewer changed the mosaic meanwhile, the late
     * restore must discard its own players instead of overwriting theirs.
     */
    private var slotsEpoch = 0L

    /** The only writer of [_slots]: every replacement is one atomic step. */
    private fun publishSlots(next: List<MultiviewSlot?>) {
        slotsEpoch++
        _slots.value = next
    }

    private val _active = MutableStateFlow(0)
    val active: StateFlow<Int> = _active.asStateFlow()

    /**
     * Pane that keeps the audio while focus moves elsewhere (stadium mode).
     * Null is the default: audio follows the focused tile.
     */
    private val _audioPin = MutableStateFlow<Int?>(null)
    val audioPin: StateFlow<Int?> = _audioPin.asStateFlow()

    /** Manual delay behind live per pane, in milliseconds; absent means synced. */
    private val _timingOffsets = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val timingOffsets: StateFlow<Map<Int, Int>> = _timingOffsets.asStateFlow()

    /** Channels the last guide selection had to drop as stale or not permitted. */
    private val _selectionDropped = MutableStateFlow(0)
    val selectionDropped: StateFlow<Int> = _selectionDropped.asStateFlow()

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
            // so it caps the mosaic together with the heap. It is resolved
            // before the mosaic is built, or a guide selection could open
            // more connections than the subscription allows.
            providerPanes = com.iptvplayer.core.common.MultiviewCapacity.providerLimit(
                playlists.playlists().map { it.accountMaxConnections },
            )
            _providerPaneCount.value = providerPanes
            _maxPanes.value = capacity()
            restore()
        }
    }

    /**
     * Rebuilds the mosaic. Parental permission is re-read here, not reused from
     * whatever the guide saw when the events were picked: a relock between
     * picking and opening must win.
     */
    private suspend fun restore() {
        val epoch = slotsEpoch
        _selectionDropped.value = 0
        val hasPin = parentalGate.hasPin()
        val unlocked = parentalGate.categoriesUnlocked.value
        val lockedByPlaylist = HashMap<Long, Set<Long>>()

        /** Same policy as live TV; a failed check rejects the channel. */
        suspend fun permits(stream: Stream): Boolean = runCatching {
            val lockedCategoryIds = if (!hasPin || unlocked) {
                emptySet()
            } else {
                lockedByPlaylist.getOrPut(stream.playlistId) {
                    catalog.allCategories(StreamKind.LIVE, stream.playlistId)
                        .first()
                        .filter { it.locked }
                        .map { it.id }
                        .toSet()
                }
            }
            permittedLiveChannel(stream, lockedCategoryIds, hasPin, unlocked)
        }.getOrElse { false }

        val routeIds = decodeMultiviewStreamIds(route?.streamIds)
        if (routeIds.isNotEmpty()) {
            restoreSelection(routeIds, epoch, ::permits)
            return
        }

        val snapshot = settings.settings.first()
        val savedLayout = MultiviewLayout.fromId(snapshot.multiviewLayout)
        // A mosaic saved on a bigger box is trimmed here, not when the box dies.
        val safeLayout = clampToBudget(savedLayout)
        reportLimited(savedLayout.tileCount)
        val playlistId = route?.playlistId
            ?: playlists.playlists().firstOrNull()?.id
            ?: return
        val seed = catalog.firstStreams(
            playlistId = playlistId,
            kind = StreamKind.LIVE,
            categoryId = route?.categoryId,
            limit = maxOf(safeLayout.tileCount, MULTIVIEW_SEED),
        ).filter { permits(it) }

        val hasSaved = snapshot.multiviewChannels.isNotBlank()
        val savedIds = snapshot.multiviewChannels
            .split(',')
            .map { it.trim().toLongOrNull() ?: EMPTY_ID }

        val picked = arrayOfNulls<Stream>(safeLayout.tileCount)
        val missing = BooleanArray(safeLayout.tileCount)
        // Saved but no longer permitted: the tile stays empty instead of being
        // refilled with an unrelated channel.
        val blocked = BooleanArray(safeLayout.tileCount)
        val used = HashSet<Long>()
        for (index in 0 until safeLayout.tileCount) {
            val id = savedIds.getOrNull(index) ?: EMPTY_ID
            if (id <= 0L) continue
            val stream = seed.firstOrNull { it.id == id }
                ?: catalog.channel(id)?.takeIf { it.kind == StreamKind.LIVE }
            when {
                stream == null -> missing[index] = true
                permits(stream) -> {
                    picked[index] = stream
                    used += stream.id
                }
                else -> blocked[index] = true
            }
        }

        // First run: seed the whole mosaic. Later: refill only tiles whose
        // channel disappeared from the playlist, and respect explicit empties.
        var fillIndex = 0
        for (index in 0 until safeLayout.tileCount) {
            if (picked[index] != null) continue
            if (hasSaved && (!missing[index] || blocked[index])) continue
            while (fillIndex < seed.size && seed[fillIndex].id in used) fillIndex++
            if (fillIndex >= seed.size) continue
            picked[index] = seed[fillIndex]
            used += seed[fillIndex].id
            fillIndex++
        }

        val opened = openPanes(picked.toList(), epoch) ?: return
        _layout.value = safeLayout
        publishSlots(opened)
        _active.value = 0
        observeActive()
    }

    /**
     * Opens the mosaic with the events picked in the guide, in selection order.
     *
     * The selection is a snapshot: each channel is rechecked against the
     * current parental policy and dropped when it no longer exists, is hidden
     * or is locked. Nothing unrelated is seeded when every one is rejected.
     * Capacity is sized from the playlists the selection really uses, and one
     * playlist never carries more panes than its own connection allowance.
     */
    private suspend fun restoreSelection(
        ids: List<Long>,
        epoch: Long,
        permits: suspend (Stream) -> Boolean,
    ) {
        val limits = playlists.playlists().associate { it.id to it.accountMaxConnections }
        val candidates = ids.mapNotNull { catalog.channel(it) }
            .filter { it.kind == StreamKind.LIVE }
            .distinctBy { it.id }
        val permitted = candidates.filter { permits(it) }
        _selectionDropped.value = ids.size - permitted.size

        val provider = com.iptvplayer.core.common.MultiviewCapacity.providerLimit(
            permitted.map { it.playlistId }.distinct().map { limits[it] },
        )
        val allowed = com.iptvplayer.core.common.MultiviewCapacity.panes(paneBudget, provider)
        val admitted = admitByPlaylist(permitted, limits).take(allowed)
        reportLimited(ids.size, allowed, provider)

        val layout = MultiviewLayout.entries.firstOrNull { it.tileCount >= admitted.size }
            ?: MultiviewLayout.entries.maxBy { it.tileCount }
        val opened = openPanes(List(layout.tileCount) { admitted.getOrNull(it) }, epoch) ?: return
        _layout.value = layout
        publishSlots(opened)
        _active.value = 0
        observeActive()
        persist()
    }

    /**
     * Keeps the selection in order while no playlist goes over its own
     * declared connection allowance: the summed limit sizes the mosaic, but
     * one line must not carry more panes than it sold.
     */
    private fun admitByPlaylist(streams: List<Stream>, limits: Map<Long, Int?>): List<Stream> {
        val used = HashMap<Long, Int>()
        return streams.filter { stream ->
            val max = limits[stream.playlistId]
            if (max == null || max <= 0) return@filter true
            val count = used[stream.playlistId] ?: 0
            if (count >= max) return@filter false
            used[stream.playlistId] = count + 1
            true
        }
    }

    /**
     * Publishes why the mosaic is smaller than asked. The provider limit is a
     * hard refusal at play time, so it is reported even when the heap cut first.
     */
    private fun reportLimited(
        requestedTiles: Int,
        allowed: Int = capacity(),
        provider: Int? = providerPanes,
    ) {
        val cut = requestedTiles > allowed
        _budgetLimited.value = cut && requestedTiles > paneBudget
        _providerLimited.value = cut && provider != null && requestedTiles > provider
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
        reportLimited(requested.tileCount)
        if (newLayout == _layout.value) return
        val current = _slots.value
        current.drop(newLayout.tileCount).forEach { releasePane(it?.player) }
        _layout.value = newLayout
        publishSlots(List(newLayout.tileCount) { index -> current.getOrNull(index) })
        if (_audioPin.value?.let { it >= newLayout.tileCount } == true) _audioPin.value = null
        _timingOffsets.update { offsets -> offsets.filterKeys { it < newLayout.tileCount } }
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
        _active.value = index
        applyAudio()
        observeActive()
    }

    /**
     * The pin owns the audio when it is set; otherwise the focused tile does.
     * Reapplied after every structural change so a replaced player never opens
     * at the old volume.
     */
    private fun applyAudio() {
        val audible = _audioPin.value ?: _active.value
        _slots.value.forEachIndexed { index, slot ->
            slot?.player?.setVolume(if (index == audible) 1f else 0f)
        }
    }

    /** Stadium mode: keep one pane's audio while focus (and video) moves. */
    fun toggleAudioPin(index: Int) {
        if (_slots.value.getOrNull(index) == null) return
        _audioPin.value = if (_audioPin.value == index) null else index
        applyAudio()
    }

    /**
     * Moves one pane [deltaMs] further behind live (negative catches up) by
     * seeking inside the player's real buffer. A live stream without a
     * seekable window reports [TimingAdjustment.Unsupported] instead of
     * pretending to have synced, and the recorded delay is the one the seek
     * really applied, never the requested one.
     */
    fun adjustTiming(index: Int, deltaMs: Int): TimingAdjustment {
        val slot = _slots.value.getOrNull(index) ?: return TimingAdjustment.Unsupported
        if (!canAdjustTiming(slot.player.state.value)) return TimingAdjustment.Unsupported
        val previous = _timingOffsets.value[index] ?: 0
        // Never seek past the ceiling, nor forward past live.
        val room = if (deltaMs >= 0) SPORTS_TIMING_MAX_MS - previous else previous
        val wanted = deltaMs.coerceIn(-room, room)
        if (wanted == 0) return TimingAdjustment.AtLimit
        val seek = timingSeek(slot.player.activePlayer.currentPosition, wanted)
        if (seek.appliedDeltaMs == 0) return TimingAdjustment.AtLimit
        val next = nextTimingOffsetMs(previous, seek.appliedDeltaMs)
        if (next == 0 && seek.appliedDeltaMs < 0) {
            _timingOffsets.update { it - index }
            slot.player.seekToLiveEdge()
        } else {
            slot.player.activePlayer.seekTo(seek.targetMs)
            _timingOffsets.update { it + (index to next) }
        }
        return TimingAdjustment.Applied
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
            releasePane(current[target]?.player)
            current[target] = createSlot(
                stream,
                muted = target != (_audioPin.value ?: _active.value),
            )
            publishSlots(current)
            holdWhileStopped(current[target])
            _timingOffsets.update { it - target }
            if (target == _active.value || current.getOrNull(_active.value) == null) {
                setActive(target)
            } else {
                applyAudio()
            }
            persist()
        }
    }

    fun remove(index: Int) {
        if (index !in _slots.value.indices) return
        val current = _slots.value.toMutableList()
        releasePane(current[index]?.player)
        current[index] = null
        publishSlots(current)
        if (_audioPin.value == index) _audioPin.value = null
        _timingOffsets.update { it - index }
        val next = current.indexOfFirst { it != null }
        if (next >= 0) {
            setActive(next)
        } else {
            _audioPin.value = null
            pipController.clearPlayback()
        }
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
        publishSlots(mutable)
        // The delay lives in the player, so its label moves with the player.
        _timingOffsets.update { offsets ->
            val firstOffset = offsets[first]
            val secondOffset = offsets[second]
            offsets.toMutableMap().apply {
                if (secondOffset == null) remove(first) else put(first, secondOffset)
                if (firstOffset == null) remove(second) else put(second, firstOffset)
            }
        }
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
        publishSlots(List(_slots.value.size) { null })
        _active.value = 0
        _audioPin.value = null
        _timingOffsets.value = emptyMap()
        pausedForPip.clear()
        pausedForBackground.clear()
        stateJob?.cancel()
        stateJob = null
        handedOff = true
        // The adopted player may have been the muted one of a pinned mosaic:
        // fullscreen is the only stream now, so it owns the audio.
        slot.player.setVolume(1f)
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

    /** Players paused for the PiP window, resumed only when it closes. */
    private val pausedForPip = LinkedHashSet<IptvPlayer>()

    /** Players paused for background or navigation, resumed only when back. */
    private val pausedForBackground = LinkedHashSet<IptvPlayer>()

    /** True between [pauseAll] and [resumeAll]: the screen is not visible. */
    private var stopped = false

    fun setPipMode(inPip: Boolean) {
        if (!inPip) {
            if (stopped) {
                // The PiP window is gone and the screen is stopped: nothing may
                // play. Hand the panes over so resumeAll brings them back once.
                pausedForBackground += pausedForPip
                pausedForPip.clear()
            } else {
                resumePaused(pausedForPip)
            }
            return
        }
        // PiP is a single window: a pinned pane would be paused and silent, so
        // the pin does not survive it.
        if (_audioPin.value != null) {
            _audioPin.value = null
            applyAudio()
        }
        _slots.value.forEachIndexed { i, slot ->
            if (i == _active.value || slot == null) return@forEachIndexed
            val player = slot.player.activePlayer
            // Only the panes this window really pauses come back with it: a
            // viewer's own pause is not undone when PiP ends.
            if (player.playWhenReady) {
                pausedForPip += slot.player
                player.pause()
            }
        }
    }

    /**
     * Pauses the mosaic for the background or for leaving the screen. Panes
     * already paused (by the viewer or by PiP) are not remembered, so
     * [resumeAll] never restarts them behind the viewer's back.
     */
    fun pauseAll() {
        stopped = true
        _slots.value.forEach { slot ->
            val player = slot?.player ?: return@forEach
            if (player.activePlayer.playWhenReady) {
                pausedForBackground += player
                player.activePlayer.pause()
            }
        }
    }

    /** Resumes exactly the panes [pauseAll] paused, if they still exist. */
    fun resumeAll() {
        stopped = false
        resumePaused(pausedForBackground)
    }

    private fun resumePaused(paused: MutableSet<IptvPlayer>) {
        if (paused.isEmpty()) return
        val wanted = paused.toList()
        paused.clear()
        val present = _slots.value.mapNotNull { it?.player }.toSet()
        wanted.forEach { player ->
            if (player in present) player.activePlayer.play()
        }
    }

    /**
     * A pane opened while the screen is stopped (backgrounded or left) must not
     * start decoding hidden: it is paused and remembered for [resumeAll].
     */
    private fun holdWhileStopped(slot: MultiviewSlot?) {
        if (!stopped) return
        val player = slot?.player ?: return
        if (!player.activePlayer.playWhenReady) return
        pausedForBackground += player
        player.activePlayer.pause()
    }

    /** Releases a pane player and forgets it as a resume target. */
    private fun releasePane(player: IptvPlayer?) {
        if (player == null) return
        pausedForPip.remove(player)
        pausedForBackground.remove(player)
        player.release()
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

    /**
     * Opens one player per stream (null keeps an empty pane) and returns them,
     * or null when the mosaic changed while they opened: the viewer's mosaic
     * wins and these players are released instead of leaking. A cancellation
     * on the way out releases the players opened so far.
     */
    private suspend fun openPanes(
        streams: List<Stream?>,
        epoch: Long,
    ): List<MultiviewSlot?>? {
        val opened = ArrayList<MultiviewSlot?>(streams.size)
        var kept = false
        try {
            streams.forEachIndexed { index, stream ->
                opened += stream?.let { createSlot(it, muted = index != 0) }
            }
            if (epoch != slotsEpoch) return null
            opened.forEach { holdWhileStopped(it) }
            kept = true
            return opened
        } finally {
            if (!kept) opened.forEach { it?.player?.release() }
        }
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
        publishSlots(emptyList())
        _audioPin.value = null
        _timingOffsets.value = emptyMap()
        pausedForPip.clear()
        pausedForBackground.clear()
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
