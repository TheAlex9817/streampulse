package com.iptvplayer.feature.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The slice of the catalogue the channel list is showing. Null means "everything". */
data class LiveFilters(
    val playlistId: Long? = null,
    val categoryId: Long? = null,
    val favouritesOnly: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LiveTvViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val playlists: PlaylistRepository,
    private val epg: EpgRepository,
    private val favourites: FavouriteRepository,
    settings: SettingsRepository,
) : ViewModel() {

    val playlistList: StateFlow<List<Playlist>> = playlists.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    private val _filters = MutableStateFlow(LiveFilters())
    val filters: StateFlow<LiveFilters> = _filters.asStateFlow()

    val categories: StateFlow<List<Category>> = _filters
        .map { it.playlistId }
        .distinctUntilChanged()
        .flatMapLatest { catalog.observeCategories(StreamKind.LIVE, it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    val channels: Flow<PagingData<Stream>> = _filters
        .flatMapLatest { catalog.channels(StreamKind.LIVE, it.playlistId, it.categoryId, favouritesOnly = it.favouritesOnly) }
        .cachedIn(viewModelScope)

    /** Null while the first query is still running, so the UI can tell empty apart from loading. */
    val channelCount: StateFlow<Int?> = _filters
        .map { catalog.count(StreamKind.LIVE, it.playlistId, it.categoryId, favouritesOnly = it.favouritesOnly) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), null)

    /** Current programme of every channel, keyed by [EpgProgram.mapKey]. */
    val nowPlaying: StateFlow<Map<String, EpgProgram>> = epg.observeNowPlaying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyMap())

    /** Favourite keys of the selected playlist, or of every playlist. */
    val favouriteUids: StateFlow<Set<String>> = _filters
        .map { it.playlistId }
        .distinctUntilChanged()
        .flatMapLatest { pid ->
            if (pid == null) favourites.observeAllKeys(StreamKind.LIVE)
            else favourites.observeKeys(pid, StreamKind.LIVE)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptySet())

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

    /** The programme on air right now for one XMLTV channel id, if any. */
    suspend fun currentProgram(playlistId: Long, xmltvChannelId: String): com.iptvplayer.core.data.model.EpgProgram? =
        epg.currentProgram(playlistId, xmltvChannelId)

    private companion object {
        const val SUBSCRIPTION_TIMEOUT = 5_000L
    }
}
