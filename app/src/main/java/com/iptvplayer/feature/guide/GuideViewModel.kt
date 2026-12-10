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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

    init {
        viewModelScope.launch {
            _filters.collectLatest { load(it) }
        }
    }

    fun selectPlaylist(id: Long?) {
        _filters.update { it.copy(playlistId = id) }
    }

    fun selectDay(offset: Int) {
        _filters.update { it.copy(dayOffset = offset) }
    }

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
        _state.update { it.copy(loading = true, error = null) }
        val playlistId = filters.playlistId ?: playlists.playlists().firstOrNull()?.id
        if (playlistId == null) {
            _state.update {
                it.copy(loading = false, rows = emptyList(), windowStart = 0L, windowEnd = 0L)
            }
            return
        }

        val windowStart = TimeFormat.startOfDay(System.currentTimeMillis()) + filters.dayOffset * DAY_MS
        val windowEnd = windowStart + DAY_MS
        val channels = catalog.channelsOf(playlistId, StreamKind.LIVE)
            .filter { !it.epgKey.isNullOrBlank() }
        // A shifted programme can fall just outside the visible window; widen
        // the query by the largest offset any channel asks for.
        val maxOffsetMs = (channels.maxOfOrNull { kotlin.math.abs(it.epgOffsetMinutes) } ?: 0) *
            com.iptvplayer.core.common.EpgOffset.MINUTE_MS
        val byChannel = epg.programsInWindow(playlistId, windowStart - maxOffsetMs, windowEnd + maxOffsetMs)
            .groupBy { it.xmltvChannelId }

        // Channels the provider publishes no data for are left out: an empty row
        // is noise in a grid that already scrolls sideways.
        val rows = channels.mapNotNull { channel ->
            val programs = com.iptvplayer.core.common.EpgOffset.shift(
                byChannel[channel.epgKey].orEmpty(),
                channel.epgOffsetMinutes,
            )
            if (programs.isEmpty()) {
                null
            } else {
                GuideRow(stream = channel, slots = guideSlots(programs, windowStart, windowEnd))
            }
        }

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
