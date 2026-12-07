package com.iptvplayer.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.iptvplayer.core.data.model.EpgSearchResult
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Searches the whole catalogue at once: live channels, movies, series and guide
 * programmes.
 *
 * Channels are paged (a subscription can match thousands) while programmes are a
 * plain capped list, so one screen can host both without holding the catalogue in
 * memory. Movies and series share the paged path because the panel can carry as
 * many of them as of channels.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val epg: EpgRepository,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    // One shared debounce pipeline: as a cold Flow, each of the five consumers
    // below re-ran the debounce on every keystroke.
    private val terms: StateFlow<String> = _query
        .debounce(DEBOUNCE_MS)
        .map { it.trim() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val channels: Flow<PagingData<Stream>> = terms
        .flatMapLatest { text ->
            if (text.length < MIN_LENGTH) {
                flowOf(PagingData.empty<Stream>())
            } else {
                catalog.channels(kind = StreamKind.LIVE, query = text)
            }
        }
        .cachedIn(viewModelScope)

    val movies: Flow<PagingData<Stream>> = terms
        .flatMapLatest { text ->
            if (text.length < MIN_LENGTH) {
                flowOf(PagingData.empty<Stream>())
            } else {
                catalog.channels(kind = StreamKind.MOVIE, query = text)
            }
        }
        .cachedIn(viewModelScope)

    val series: Flow<PagingData<Stream>> = terms
        .flatMapLatest { text ->
            if (text.length < MIN_LENGTH) {
                flowOf(PagingData.empty<Stream>())
            } else {
                catalog.channels(kind = StreamKind.SERIES, query = text)
            }
        }
        .cachedIn(viewModelScope)

    val programmes: StateFlow<List<EpgSearchResult>> = terms
        .flatMapLatest { text ->
            flow { emit(if (text.length < MIN_LENGTH) emptyList() else epg.search(text)) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(TIMEOUT_MS), emptyList())

    val searching: StateFlow<Boolean> = _query
        .map { it.trim().length >= MIN_LENGTH }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(TIMEOUT_MS), false)

    /**
     * The term the data flows actually reflect: the raw query after the debounce
     * delay. A screen must not declare "no results" before this catches up with
     * [query], or the stale empty state flashes while the keystrokes are pending.
     */
    val settledTerm: StateFlow<String> = terms

    fun onQueryChange(value: String) {
        _query.value = value
    }

    fun clear() {
        _query.value = ""
    }

    companion object {
        const val MIN_LENGTH = 2
        private const val DEBOUNCE_MS = 300L
        private const val TIMEOUT_MS = 5_000L
    }
}
