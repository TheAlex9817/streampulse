package com.iptvplayer.feature.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.cachedIn
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.playback.PlaybackSessionController
import com.iptvplayer.core.tvhome.TvHomePublisher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The slice of the catalogue the channel list is showing. Null means "everything". */
data class LiveFilters(
    val playlistId: Long? = null,
    val categoryId: Long? = null,
    val favouritesOnly: Boolean = false,
    /** Only channels the user tagged with this value. */
    val tag: String? = null,
    /** Only audio-only (radio) channels. */
    val radioOnly: Boolean = false,
    /** Best picture first: measured channels, then the name's own tag, rest last. */
    val sortByQuality: Boolean = false,
)

private data class LiveHomeScope(
    val profileId: Long,
    val resumeLastChannel: Boolean,
    val lastChannelId: Long?,
    val playlistId: Long?,
    val categoriesUnlocked: Boolean,
    val hasPin: Boolean,
    val lockedCategoryIds: Set<Long>,
)

private data class MainPlaybackSnapshot(
    val active: Boolean,
    val playlistId: Long?,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LiveTvViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val playlists: PlaylistRepository,
    private val epg: EpgRepository,
    private val favourites: FavouriteRepository,
    private val streamSources: com.iptvplayer.core.data.repo.StreamSourceRepository,
    private val streamStats: com.iptvplayer.core.data.repo.StreamStatsRepository,
    private val parentalGate: com.iptvplayer.core.security.ParentalGate,
    private val tvHome: TvHomePublisher,
    private val settings: SettingsRepository,
    private val catalogDao: CatalogDao,
    private val playerFactory: IptvPlayerFactory,
    private val playbackSession: PlaybackSessionController,
) : ViewModel() {

    val playlistList: StateFlow<List<Playlist>> = playlists.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    private val _filters = MutableStateFlow(LiveFilters())
    val filters: StateFlow<LiveFilters> = _filters.asStateFlow()

    /** Whether the viewer opted into the muted channel preview. Off by default. */
    private val _previewEnabled = MutableStateFlow(false)
    val previewEnabled: StateFlow<Boolean> = _previewEnabled.asStateFlow()

    fun togglePreview() {
        _previewEnabled.value = !_previewEnabled.value
    }

    /** Dedicated preview player: never cast, never timeshift, never the main session. */
    suspend fun createPreviewPlayer(): IptvPlayer =
        playerFactory.create(enableCast = false, timeshift = false)

    // True until the real check lands: a locked group is never shown for a frame.
    private val _hasPin = MutableStateFlow(true)
    val hasPin: StateFlow<Boolean> = _hasPin

    init {
        viewModelScope.launch { _hasPin.value = parentalGate.hasPin() }
    }

    val categories: StateFlow<List<Category>> = _filters
        .map { it.playlistId }
        .distinctUntilChanged()
        .flatMapLatest { catalog.observeCategories(StreamKind.LIVE, it) }
        .combine(parentalGate.categoriesUnlocked) { list, unlocked -> list to unlocked }
        .combine(_hasPin) { (list, unlocked), pin ->
            if (!pin || unlocked) list else list.filter { !it.locked }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    /** Reveals the locked groups for this session; false means a wrong PIN. */
    suspend fun unlockCategories(pin: String): Boolean {
        if (!parentalGate.verify(pin)) return false
        parentalGate.revealCategories()
        return true
    }

    fun setCategoryLocked(category: Category, locked: Boolean) = viewModelScope.launch {
        catalog.setCategoryLocked(category.id, locked)
    }

    /** Every category, hidden ones included, for the group manager. */
    val allCategories: StateFlow<List<Category>> = _filters
        .map { it.playlistId }
        .distinctUntilChanged()
        .flatMapLatest { catalog.allCategories(StreamKind.LIVE, it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    /** Locked groups waiting behind the PIN, for the unlock chip. */
    val lockedCategories: StateFlow<Int> = allCategories
        .map { list -> list.count { it.locked } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), 0)

    val channels: Flow<PagingData<Stream>> = _filters
        .combine(parentalGate.categoriesUnlocked) { filters, unlocked -> filters to unlocked }
        .combine(_hasPin) { (filters, unlocked), pin -> Triple(filters, unlocked, pin) }
        .flatMapLatest { (it, unlocked, pin) ->
            catalog.channels(
                StreamKind.LIVE,
                it.playlistId,
                it.categoryId,
                favouritesOnly = it.favouritesOnly,
                tag = it.tag,
                radioOnly = it.radioOnly,
                sortByQuality = it.sortByQuality,
                hideLocked = pin && !unlocked,
            )
        }
        .cachedIn(viewModelScope)

    /**
     * The fields the channel count depends on. Sort order is deliberately
     * excluded: it only reorders the list, so toggling it must not run COUNT(*).
     */
    private data class ChannelCountQuery(
        val playlistId: Long?,
        val categoryId: Long?,
        val favouritesOnly: Boolean,
        val tag: String?,
        val radioOnly: Boolean,
        val hideLocked: Boolean,
    )

    /** Null while the first query is still running, so the UI can tell empty apart from loading. */
    val channelCount: StateFlow<Int?> = _filters
        .combine(parentalGate.categoriesUnlocked) { filters, unlocked -> filters to unlocked }
        .combine(_hasPin) { (filters, unlocked), pin ->
            ChannelCountQuery(
                playlistId = filters.playlistId,
                categoryId = filters.categoryId,
                favouritesOnly = filters.favouritesOnly,
                tag = filters.tag,
                radioOnly = filters.radioOnly,
                hideLocked = pin && !unlocked,
            )
        }
        .distinctUntilChanged()
        .map { query ->
            catalog.count(
                StreamKind.LIVE,
                query.playlistId,
                query.categoryId,
                favouritesOnly = query.favouritesOnly,
                tag = query.tag,
                radioOnly = query.radioOnly,
                hideLocked = query.hideLocked,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), null)

    /** Tags the user attached to channels, for the filter chips. */
    val tags: StateFlow<List<String>> = catalog.observeTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    /** Current programme of every channel, keyed by [EpgProgram.mapKey]. */
    val nowPlaying: StateFlow<Map<String, EpgProgram>> = epg.observeNowPlaying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyMap())

    private val homeProfile = settings.settings
        .map { Triple(it.activeProfileId ?: 0L, it.resumeLastChannel, it.lastChannelId) }
        .distinctUntilChanged()

    private val homeFilters = combine(
        _filters.map { it.playlistId }.distinctUntilChanged(),
        parentalGate.categoriesUnlocked,
        _hasPin,
    ) { playlistId, unlocked, pin -> Triple(playlistId, unlocked, pin) }
        .distinctUntilChanged()

    private val allLockedCategoryIds = catalog.allCategories(StreamKind.LIVE, null)
        .map { list -> list.filter { it.locked }.map { it.id }.toSet() }
        .distinctUntilChanged()

    private val mainPlayback = combine(
        playbackSession.nowPlaying,
        playbackSession.player,
        playbackSession.stream,
        playbackSession.episode,
    ) { nowPlaying, player, stream, episode ->
        MainPlaybackSnapshot(
            active = nowPlaying != null || player != null || stream != null || episode != null,
            playlistId = stream?.playlistId ?: episode?.playlistId,
        )
    }

    private val playlistUsage = playlists.observePlaylists()
        .map { list ->
            list.associate { playlist ->
                playlist.id to PlaylistConnectionUsage(
                    maxConnections = playlist.accountMaxConnections,
                    activeConnections = playlist.accountActiveConnections,
                )
            }
        }
        .distinctUntilChanged()

    /**
     * Current state the preview must honour, derived from the real app-scoped
     * PlaybackSessionController (now playing, active player and stream/episode),
     * the playlist rows' provider snapshots and the parental permission state.
     * No provider query is made here.
     */
    val previewGuard: StateFlow<ChannelPreviewGuard> = combine(
        mainPlayback,
        playlistUsage,
        allLockedCategoryIds,
        _hasPin,
        parentalGate.categoriesUnlocked,
    ) { main, usage, locked, hasPin, unlocked ->
        ChannelPreviewGuard(
            mainPlaybackActive = main.active,
            mainPlaylistId = main.playlistId,
            playlists = usage,
            lockedCategoryIds = locked,
            hasPin = hasPin,
            categoriesUnlocked = unlocked,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT),
        initialPreviewGuard(),
    )

    private fun initialPreviewGuard(): ChannelPreviewGuard {
        val stream = playbackSession.stream.value
        val episode = playbackSession.episode.value
        val active = playbackSession.nowPlaying.value != null ||
            playbackSession.player.value != null ||
            stream != null ||
            episode != null
        return ChannelPreviewGuard(
            mainPlaybackActive = active,
            mainPlaylistId = stream?.playlistId ?: episode?.playlistId,
            playlists = playlistList.value.associate { playlist ->
                playlist.id to PlaylistConnectionUsage(
                    maxConnections = playlist.accountMaxConnections,
                    activeConnections = playlist.accountActiveConnections,
                )
            },
            // Fail closed for protected groups until the permission flow lands.
            hasPin = true,
            categoriesUnlocked = parentalGate.categoriesUnlocked.value,
        )
    }

    private var lastHomeTrigger: LiveHomeScope? = null

    /** Channels the home shows, without their time-dependent upcoming EPG. */
    private data class LiveHomeBase(
        val trigger: LiveHomeScope,
        val resume: Stream?,
        val favourites: List<Stream>,
    )

    /**
     * Personalised entry of the Live tab: continue channel and permitted
     * favourites.
     *
     * Every input is re-evaluated for the active profile and parental state. A
     * profile or playlist switch clears the old state before the next load, so
     * another profile's home can never flash through.
     *
     * The guide is deliberately not an input: [nowPlaying] only recomputes the
     * upcoming programmes of this base, so an EPG tick keeps its timing
     * trigger without repeating the resume lookup or the favourite paging.
     */
    private val homeBase: Flow<LiveHomeBase> = combine(
        homeProfile,
        homeFilters,
        allLockedCategoryIds,
        favourites.observeAllKeys(StreamKind.LIVE),
        catalog.catalogueChanges(),
    ) { profile, filter, locked, _, _ ->
        LiveHomeScope(
            profileId = profile.first,
            resumeLastChannel = profile.second,
            lastChannelId = profile.third,
            playlistId = filter.first,
            categoriesUnlocked = filter.second,
            hasPin = filter.third,
            lockedCategoryIds = locked,
        )
    }
        .flatMapLatest { trigger ->
            flow {
                // Any change of profile, playlist, resume target or parental
                // permission invalidates the previous home. Clear it before
                // the next (possibly slow) load so locked content disappears
                // immediately instead of staying on screen.
                if (trigger != lastHomeTrigger) {
                    lastHomeTrigger = trigger
                    emit(LiveHomeBase(trigger, resume = null, favourites = emptyList()))
                }
                emit(loadHomeBase(trigger))
            }
        }

    val home: StateFlow<LiveHomeState> = combine(homeBase, nowPlaying) { base, _ -> base }
        .mapLatest { base -> loadUpcoming(base) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), LiveHomeState())

    private suspend fun loadHomeBase(trigger: LiveHomeScope): LiveHomeBase {
        fun allowed(streams: List<Stream>): List<Stream> = LiveHomePolicy.permitted(
            streams,
            trigger.lockedCategoryIds,
            trigger.hasPin,
            trigger.categoriesUnlocked,
        )

        val resume = if (trigger.resumeLastChannel) {
            trigger.lastChannelId
                ?.let { catalog.channel(it) }
                ?.takeIf { it.kind == StreamKind.LIVE }
                ?.let { allowed(listOf(it)).firstOrNull() }
        } else {
            null
        }
        return LiveHomeBase(
            trigger = trigger,
            resume = resume,
            favourites = allowed(loadFavouriteChannels(trigger)),
        )
    }

    private suspend fun loadUpcoming(base: LiveHomeBase): LiveHomeState {
        val relevantChannels = (listOfNotNull(base.resume) + base.favourites)
            .distinctBy { it.id }
            .take(LiveHomePolicy.MAX_UPCOMING_CHANNELS)
        val programmes = relevantChannels.associate { stream ->
            stream.id to epg.upcoming(stream, limit = 3)
        }
        return LiveHomeState(
            profileId = base.trigger.profileId,
            resume = base.resume,
            favourites = base.favourites,
            upcoming = LiveHomePolicy.upcoming(relevantChannels, programmes, System.currentTimeMillis()),
        )
    }

    private suspend fun loadFavouriteChannels(trigger: LiveHomeScope): List<Stream> {
        val hideLocked = trigger.hasPin && !trigger.categoriesUnlocked
        val playlistIds = if (trigger.playlistId != null) {
            listOf(trigger.playlistId)
        } else {
            playlists.playlists().map { it.id }
        }
        val result = ArrayList<Stream>()
        for (playlistId in playlistIds) {
            if (result.size >= LiveHomePolicy.MAX_FAVOURITES) break
            val source = catalogDao.pagingSourceFavourites(
                kind = StreamKind.LIVE,
                playlistId = playlistId,
                categoryId = null,
                tag = null,
                radioOnly = false,
                query = "",
                qualitySort = false,
                hideLocked = hideLocked,
            )
            result += loadFirstPage(source, LiveHomePolicy.MAX_FAVOURITES - result.size)
        }
        return result.distinctBy { it.id }
    }

    private suspend fun loadFirstPage(
        source: PagingSource<Int, Stream>,
        limit: Int,
    ): List<Stream> {
        if (limit <= 0) return emptyList()
        val result = source.load(
            PagingSource.LoadParams.Refresh(
                key = null,
                loadSize = limit,
                placeholdersEnabled = false,
            ),
        )
        return (result as? PagingSource.LoadResult.Page)?.data.orEmpty().take(limit)
    }

    /** Favourite keys of the selected playlist, or of every playlist. */
    val favouriteUids: StateFlow<Set<String>> = _filters
        .map { it.playlistId to it.favouritesOnly }
        .distinctUntilChanged()
        .flatMapLatest { (pid, favouritesOnly) ->
            if (pid == null || favouritesOnly) favourites.observeAllKeys(StreamKind.LIVE)
            else favourites.observeKeys(pid, StreamKind.LIVE)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptySet())

    /**
     * Compatibility alias for [channelToResume]: both entry points share the
     * same once-per-ViewModel gate, so a second resume path cannot reopen the
     * channel after the player returns.
     */
    suspend fun streamToResume(): Stream? = channelToResume()

    private var resumeHandled = false

    /**
     * The channel to reopen when the app starts, if the viewer opted in. Only
     * answered once per ViewModel, so coming back from the player does not
     * reopen it in a loop.
     */
    suspend fun channelToResume(): Stream? {
        if (resumeHandled) return null
        resumeHandled = true
        val snapshot = settings.settings.first()
        if (!snapshot.resumeLastChannel) return null
        return snapshot.lastChannelId?.let { catalog.channel(it) }
    }

    init {
        // Reopen where the user was watching last time, when the playlist still exists.
        viewModelScope.launch {
            val last = settings.settings.first().lastPlaylistId ?: return@launch
            if (playlists.playlist(last) != null) _filters.update { it.copy(playlistId = last) }
        }
    }

    fun selectPlaylist(id: Long?) {
        _filters.update { it.copy(playlistId = id, categoryId = null) }
    }

    fun selectCategory(id: Long?) {
        _filters.update { it.copy(categoryId = id) }
    }

    fun toggleFavouritesOnly() {
        _filters.update { it.copy(favouritesOnly = !it.favouritesOnly) }
    }

    fun selectTag(tag: String?) {
        _filters.update { it.copy(tag = if (it.tag == tag) null else tag) }
    }

    fun toggleQualitySort() {
        _filters.update { it.copy(sortByQuality = !it.sortByQuality) }
    }

    fun toggleRadioOnly() {
        _filters.update { it.copy(radioOnly = !it.radioOnly) }
    }

    fun hideChannel(stream: Stream) = viewModelScope.launch {
        catalog.setStreamPreferences(stream, hidden = true)
    }

    fun saveChannelPreferences(stream: Stream, edit: ChannelEdit) = viewModelScope.launch {
        // One write for the whole dialog instead of one per field.
        catalog.setStreamPreferences(
            stream,
            customName = edit.name.trim().takeIf { it.isNotEmpty() },
            manualNumber = edit.number,
            tag = edit.tag.trim().takeIf { it.isNotEmpty() },
            epgOffsetMinutes = edit.offsetMinutes,
            audioLanguage = edit.audioLanguage.trim().takeIf { it.isNotEmpty() },
            subtitleLanguage = edit.subtitleLanguage.trim().takeIf { it.isNotEmpty() },
            showOnTvHome = edit.showOnTvHome,
            forceSoftwareDecoder = edit.forceSoftwareDecoder,
        )
        // Keep the Android TV home row in sync with the choice.
        tvHome.publish()
    }

    /** Adds or removes a channel from the Android TV home row. */
    fun toggleTvHome(stream: Stream) = viewModelScope.launch {
        catalog.setStreamPreferences(stream, showOnTvHome = !stream.showOnTvHome)
        tvHome.publish()
    }

    fun toggleCategoryHidden(category: Category) = viewModelScope.launch {
        catalog.setCategoryPreferences(category, hidden = !category.hidden)
    }

    fun renameCategory(category: Category, name: String) = viewModelScope.launch {
        catalog.setCategoryPreferences(category, customName = name.trim().takeIf { it.isNotEmpty() })
    }

    /** Moves a category one slot up or down by swapping its display order. */
    fun moveCategory(category: Category, delta: Int) = viewModelScope.launch {
        // The full list: hidden groups still occupy an order slot.
        val list = allCategories.value
        val index = list.indexOfFirst { it.id == category.id }
        val target = index + delta
        if (index < 0 || target !in list.indices) return@launch
        val other = list[target]
        // Write the target positions directly: swapping the two stored values
        // is a no-op when both categories share the same sortIndex.
        catalog.setCategorySortIndex(category.id, target)
        catalog.setCategorySortIndex(other.id, index)
    }

    /** Where the viewer was in the list, so coming back does not start at the top. */
    data class ChannelPosition(val index: Int, val id: Long)

    private val _lastPosition = MutableStateFlow<ChannelPosition?>(null)
    val lastPosition: StateFlow<ChannelPosition?> = _lastPosition

    fun onChannelFocused(index: Int, id: Long) {
        if (_lastPosition.value?.id == id) return
        _lastPosition.value = ChannelPosition(index.coerceAtLeast(0), id)
    }

    /** Quality badge per channel id: "1080p · 8.2 Mbps", once it has played. */
    val qualityLabels: StateFlow<Map<Long, String>> = streamStats.observeAll()
        .map { rows ->
            rows.mapNotNull { row ->
                com.iptvplayer.core.player.ChannelQuality
                    .label(row.width, row.height, row.bitrateBps)
                    ?.let { row.streamId to it }
            }.toMap()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyMap())

    /** Alternative URLs of one channel, in failover order. */
    fun sources(streamId: Long): kotlinx.coroutines.flow.Flow<List<com.iptvplayer.core.data.model.StreamSource>> =
        streamSources.observe(streamId)

    /** Returns false when the URL is blank, duplicated or the playlist one. */
    suspend fun addSource(stream: Stream, url: String): Boolean =
        streamSources.add(stream.id, url, stream.streamUrl)

    fun removeSource(id: Long) = viewModelScope.launch { streamSources.remove(id) }

    fun toggleFavourite(stream: Stream) {
        viewModelScope.launch { favourites.toggle(stream) }
    }

    /** Replaces the XMLTV id a channel is matched against (manual EPG mapping). */
    fun mapEpg(streamId: Long, epgKey: String?) {
        viewModelScope.launch { catalog.setEpgKey(streamId, epgKey) }
    }

    /** Distinct XMLTV channel ids present in the imported guide of a playlist. */
    suspend fun availableEpgChannels(playlistId: Long): List<String> =
        epg.availableChannels(playlistId)

    private companion object {
        const val SUBSCRIPTION_TIMEOUT = 5_000L
    }
}
