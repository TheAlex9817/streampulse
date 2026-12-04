package com.iptvplayer.core.ui.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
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

/** The slice of the catalogue a browsing screen is showing. Null means "everything". */
data class CatalogFilters(
    val playlistId: Long? = null,
    val categoryId: Long? = null,
    val favouritesOnly: Boolean = false,
)

/**
 * Shared behaviour of the movie and series browsers: a paged list of one
 * [StreamKind], filtered by playlist and category.
 *
 * Live TV keeps its own view model because it layers the guide (now/next) and
 * zapping state on top of these same queries.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class CatalogBrowserViewModel(
    private val kind: StreamKind,
    private val catalog: CatalogRepository,
    private val playlists: PlaylistRepository,
    private val favourites: FavouriteRepository,
    settings: SettingsRepository,
) : ViewModel() {

    val playlistList: StateFlow<List<Playlist>> = playlists.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    private val _filters = MutableStateFlow(CatalogFilters())
    val filters: StateFlow<CatalogFilters> = _filters.asStateFlow()

    val categories: StateFlow<List<Category>> = _filters
        .map { it.playlistId }
        .distinctUntilChanged()
        .flatMapLatest { catalog.observeCategories(kind, it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptyList())

    val items: Flow<PagingData<Stream>> = _filters
        .flatMapLatest { catalog.channels(kind, it.playlistId, it.categoryId, favouritesOnly = it.favouritesOnly) }
        .cachedIn(viewModelScope)

    /** Null while the first query runs, so the UI can tell empty apart from loading. */
    val itemCount: StateFlow<Int?> = _filters
        .map { catalog.count(kind, it.playlistId, it.categoryId, favouritesOnly = it.favouritesOnly) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), null)

    /** Favourite keys of the selected playlist, or of every playlist. */
    val favouriteUids: StateFlow<Set<String>> = _filters
        .map { it.playlistId }
        .distinctUntilChanged()
        .flatMapLatest { pid ->
            if (pid == null) favourites.observeAllKeys(kind)
            else favourites.observeKeys(pid, kind)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT), emptySet())

    init {
        // Reopen on the playlist the user was watching last time, when it still exists.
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

    fun toggleFavourite(stream: Stream) {
        viewModelScope.launch { favourites.toggle(stream) }
    }

    fun toggleFavouritesOnly() {
        _filters.update { it.copy(favouritesOnly = !it.favouritesOnly) }
    }

    private companion object {
        const val SUBSCRIPTION_TIMEOUT = 5_000L
    }
}
