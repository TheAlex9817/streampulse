package com.iptvplayer.feature.guide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.RecordingScheduleRepository
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.ReminderRepository
import com.iptvplayer.core.security.ParentalGate
import com.iptvplayer.feature.player.permittedLiveChannel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Which day of the guide is on screen, as an offset from today. */
data class GuideFilters(
    val playlistId: Long? = null,
    val dayOffset: Int = 0,
)

/**
 * One cell of the grid. A null [program] is a gap in the guide: it has to keep
 * its width, otherwise every programme after it would slide out of alignment.
 */
data class GuideSlot(
    val program: EpgProgram?,
    val startUtc: Long,
    val endUtc: Long,
)

data class GuideRow(
    val stream: Stream,
    val slots: List<GuideSlot>,
)

data class GuideUiState(
    val loading: Boolean = true,
    val rows: List<GuideRow> = emptyList(),
    val windowStart: Long = 0L,
    val windowEnd: Long = 0L,
    val syncing: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class GuideViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val playlists: PlaylistRepository,
    private val epg: EpgRepository,
    private val reminderRepo: ReminderRepository,
    private val recordingSchedule: RecordingScheduleRepository,
    private val settings: SettingsRepository,
    private val parentalGate: ParentalGate,
) : ViewModel() {

    /** The viewer's guide text scale; 1 is the normal size. */
    val guideTextScale: StateFlow<Float> = settings.settings
        .map { it.guideTextScale }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), 1f)

    val playlistList: StateFlow<List<Playlist>> = playlists.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    val reminders: StateFlow<List<com.iptvplayer.core.data.model.Reminder>> = reminderRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    val scheduledRecordings: StateFlow<List<com.iptvplayer.core.data.model.ScheduledRecording>> =
        recordingSchedule.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    private val _filters = MutableStateFlow(GuideFilters())
    val filters: StateFlow<GuideFilters> = _filters.asStateFlow()

    private val _state = MutableStateFlow(GuideUiState())
    val state: StateFlow<GuideUiState> = _state.asStateFlow()

    /** Events marked in the guide for the automatic Multiview. */
    private val _multiviewSelection = MutableStateFlow<List<GuideMultiviewSelection>>(emptyList())
    val multiviewSelection: StateFlow<List<GuideMultiviewSelection>> =
        _multiviewSelection.asStateFlow()

    /**
     * Parental policy the visible guide was built under. Selection reuses the
     * same snapshot, so what cannot be seen can never be picked; the mosaic
     * rechecks it again when it opens.
     */
    private var permission = GuidePermission()

    /**
     * False from the moment a PIN or unlock change is seen until the reload
     * publishes the new policy. Toggles are refused meanwhile: the cached
     * permission may still allow what the viewer just locked.
     */
    private var permissionReady = true

    /** Bumped on every permission change so the screen can close its inspector. */
    private val _permissionEpoch = MutableStateFlow(0L)
    val permissionEpoch: StateFlow<Long> = _permissionEpoch.asStateFlow()

    /** Drops the writes of a load that a newer one already superseded. */
    private var loadGeneration = 0L

    private var lastPermissionKey: Pair<Boolean, Boolean>? = null

    private data class GuidePermission(
        val hasPin: Boolean = true,
        val unlocked: Boolean = false,
        val lockedCategoryIds: Set<Long> = emptySet(),
    )

    init {
        viewModelScope.launch {
            // Filters are not the only input of the grid: unlocking categories
            // or setting/clearing the PIN changes what may be shown, and a
            // relock must drop restricted rows and selections immediately,
            // without waiting for the viewer to switch playlist or day.
            combine(
                _filters,
                parentalGate.categoriesUnlocked,
                settings.settings.map { it.parentalPin.isNullOrBlank() }.distinctUntilChanged(),
            ) { filters, unlocked, noPin -> PermissionTrigger(filters, unlocked, noPin) }
                .distinctUntilChanged()
                .collectLatest { trigger ->
                    val key = trigger.categoriesUnlocked to trigger.noPin
                    if (lastPermissionKey != null && lastPermissionKey != key) {
                        failClosedBeforeReload()
                    }
                    lastPermissionKey = key
                    load(trigger.filters)
                }
        }
    }

    /**
     * Runs synchronously on the permission change, before the reload reaches
     * its first suspension: the rows, the pending selection and the open
     * inspector are invalidated, and toggles are refused until the new policy
     * is published.
     */
    private fun failClosedBeforeReload() {
        permissionReady = false
        permission = GuidePermission()
        _permissionEpoch.update { it + 1 }
        _multiviewSelection.value = emptyList()
        _state.update { it.copy(loading = true, rows = emptyList()) }
    }

    private data class PermissionTrigger(
        val filters: GuideFilters,
        val categoriesUnlocked: Boolean,
        val noPin: Boolean,
    )

    fun selectPlaylist(id: Long?) {
        if (_filters.value.playlistId != id) _multiviewSelection.value = emptyList()
        _filters.update { it.copy(playlistId = id) }
    }

    fun selectDay(offset: Int) {
        _filters.update { it.copy(dayOffset = offset) }
    }

    fun toggleMultiviewSelection(stream: Stream, program: EpgProgram) {
        if (!permissionReady) return
        val policy = permission
        if (!permittedLiveChannel(
                stream,
                lockedCategoryIds = policy.lockedCategoryIds,
                hasPin = policy.hasPin,
                categoriesUnlocked = policy.unlocked,
            )
        ) {
            return
        }
        _multiviewSelection.update { toggleGuideMultiviewSelection(it, stream, program) }
    }

    fun clearMultiviewSelection() {
        _multiviewSelection.value = emptyList()
    }

    fun multiviewStreamIds(): List<Long> =
        guideMultiviewStreamIds(_multiviewSelection.value)

    fun setReminder(stream: Stream, program: EpgProgram, autoSwitch: Boolean = false) {
        val key = stream.epgKey ?: return
        viewModelScope.launch {
            reminderRepo.add(
                com.iptvplayer.core.data.model.Reminder(
                    playlistId = stream.playlistId,
                    uid = stream.uid,
                    xmltvChannelId = key,
                    title = program.title,
                    streamId = stream.id,
                    autoSwitch = autoSwitch,
                    startUtc = program.startUtc,
                    fireAt = program.startUtc - REMINDER_LEAD_MS,
                ),
            )
        }
    }

    fun cancelReminder(stream: Stream, program: EpgProgram) {
        val key = stream.epgKey ?: return
        viewModelScope.launch {
            reminderRepo.cancelByKey(stream.playlistId, stream.uid, key, program.startUtc)
        }
    }

    fun scheduleRecording(stream: Stream, program: EpgProgram) {
        viewModelScope.launch { recordingSchedule.schedule(stream, program) }
    }

    fun cancelRecording(stream: Stream, program: EpgProgram) {
        viewModelScope.launch {
            scheduledRecordings.value
                .firstOrNull {
                    it.playlistId == stream.playlistId && it.uid == stream.uid &&
                        it.startUtc == program.startUtc
                }
                ?.let { recordingSchedule.cancel(it.id) }
        }
    }

    fun syncGuide() {
        val selected = _filters.value.playlistId
            ?: playlistList.value.firstOrNull()?.id
            ?: return
        viewModelScope.launch {
            _state.update { it.copy(syncing = true, error = null) }
            runCatching { epg.sync(selected) }
                .onSuccess { _state.update { it.copy(syncing = false) } }
                .onFailure { failure ->
                    _state.update {
                        it.copy(syncing = false, error = failure.message ?: ERROR_MESSAGE)
                    }
                }
            load(_filters.value)
        }
    }

    private suspend fun load(filters: GuideFilters) {
        val generation = ++loadGeneration
        _state.update { it.copy(loading = true, error = null) }
        val playlistId = filters.playlistId ?: playlists.playlists().firstOrNull()?.id
        if (playlistId == null) {
            if (generation == loadGeneration) {
                _state.update {
                    it.copy(loading = false, rows = emptyList(), windowStart = 0L, windowEnd = 0L)
                }
            }
            return
        }

        val windowStart = TimeFormat.startOfDay(System.currentTimeMillis()) + filters.dayOffset * DAY_MS
        val windowEnd = windowStart + DAY_MS
        // Same policy as live TV and the player: hidden channels never show,
        // and a locked category stays out while a PIN is set and this session
        // has not been unlocked. The snapshot is stored: selection uses it.
        val hasPin = parentalGate.hasPin()
        val unlocked = parentalGate.categoriesUnlocked.value
        val lockedCategoryIds = if (hasPin && !unlocked) {
            catalog.allCategories(StreamKind.LIVE, playlistId)
                .first()
                .filter { it.locked }
                .map { it.id }
                .toSet()
        } else {
            emptySet()
        }
        // An obsolete load must not restore the rows or the policy the
        // permission change just invalidated.
        if (generation != loadGeneration) return
        permission = GuidePermission(hasPin, unlocked, lockedCategoryIds)
        permissionReady = true
        _multiviewSelection.update { selection ->
            selection.filter {
                permittedLiveChannel(it.stream, lockedCategoryIds, hasPin, unlocked)
            }
        }
        val channels = catalog.channelsOf(playlistId, StreamKind.LIVE)
            .filter {
                !it.epgKey.isNullOrBlank() &&
                    permittedLiveChannel(it, lockedCategoryIds, hasPin, unlocked)
            }
        // A shifted programme can fall just outside the visible window; widen
        // the query by the largest offset any channel asks for.
        val maxOffsetMs = (channels.maxOfOrNull { kotlin.math.abs(it.epgOffsetMinutes) } ?: 0) *
            com.iptvplayer.core.common.EpgOffset.MINUTE_MS
        val programs = epg.programsInWindow(playlistId, windowStart - maxOffsetMs, windowEnd + maxOffsetMs)

        // Grouping the whole day, shifting every channel and building its cells
        // is pure CPU: on a big guide it is a measurable slice of a frame, so it
        // runs off the main thread. Cancellation (a newer load or a cleared
        // scope) still propagates through withContext; the generation check
        // below keeps a superseded result from being published.
        val rows = withContext(Dispatchers.Default) {
            val byChannel = programs.groupBy { it.xmltvChannelId }

            // Channels the provider publishes no data for are left out: an empty row
            // is noise in a grid that already scrolls sideways.
            channels.mapNotNull { channel ->
                val channelPrograms = com.iptvplayer.core.common.EpgOffset.shift(
                    byChannel[channel.epgKey].orEmpty(),
                    channel.epgOffsetMinutes,
                )
                if (channelPrograms.isEmpty()) {
                    null
                } else {
                    GuideRow(
                        stream = channel,
                        slots = guideSlots(channelPrograms, windowStart, windowEnd),
                    )
                }
            }
        }

        if (generation != loadGeneration) return
        _state.update {
            it.copy(
                loading = false,
                rows = rows,
                windowStart = windowStart,
                windowEnd = windowEnd,
            )
        }
    }

    private companion object {
        const val SUBSCRIPTION_TIMEOUT = 5_000L
        const val DAY_MS = 86_400_000L
        const val ERROR_MESSAGE = "The guide could not be downloaded"
        const val REMINDER_LEAD_MS = 5 * 60 * 1000L
    }
}

/**
 * Turns the programmes of one channel into a gapless sequence of cells.
 *
 * Providers deliver overlapping, zero-length and out-of-window programmes, all
 * of which would break the alignment of a grid where every row has to line up
 * with the shared time axis: a cell whose end precedes its start gets a negative
 * width, which Compose rejects at measure time.
 */
internal fun guideSlots(
    programs: List<EpgProgram>,
    windowStart: Long,
    windowEnd: Long,
): List<GuideSlot> {
    if (windowEnd <= windowStart) return emptyList()
    val slots = ArrayList<GuideSlot>(programs.size + 2)
    var cursor = windowStart
    programs.sortedBy { it.startUtc }.forEach { program ->
        // Clamp both edges before anything else: a programme that ends before
        // it starts (bad XMLTV data) or that lies outside the window would
        // otherwise produce a cell wider than its own programme.
        val start = program.startUtc.coerceIn(windowStart, windowEnd)
        val end = program.endUtc.coerceIn(windowStart, windowEnd)
        if (end <= start || end <= cursor) return@forEach
        if (start > cursor) slots += GuideSlot(null, cursor, start)
        val cellStart = maxOf(start, cursor)
        slots += GuideSlot(program, cellStart, end)
        cursor = end
    }
    if (cursor < windowEnd) slots += GuideSlot(null, cursor, windowEnd)
    return slots
}
