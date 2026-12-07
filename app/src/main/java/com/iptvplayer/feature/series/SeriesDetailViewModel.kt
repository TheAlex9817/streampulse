package com.iptvplayer.feature.series

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpisodeSyncResult
import com.iptvplayer.core.data.repo.SeriesRepository
import com.iptvplayer.core.ui.navigation.SeriesDetailRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SeriesDetailState {
    /** Reading the local database; nothing worth showing yet. */
    data object Loading : SeriesDetailState

    /** Asking the provider for the episode list. */
    data object Syncing : SeriesDetailState

    data class Failed(val message: String) : SeriesDetailState

    /**
     * [flat] marks a series that is really a single playable stream (M3U imports
     * carry no season tree): there are no episodes, the row itself plays.
     */
    data class Ready(
        val stream: Stream,
        val episodes: List<Episode>,
        val flat: Boolean,
    ) : SeriesDetailState
}

/**
 * Episode list of one series.
 *
 * The episode tree is fetched lazily — one `get_series_info` call per series would
 * turn a big panel import into thousands of requests — and cached, so this screen
 * only talks to the provider the first time (or on an explicit refresh).
 */
@HiltViewModel
class SeriesDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val series: SeriesRepository,
) : ViewModel() {

    private val route: SeriesDetailRoute = savedStateHandle.toRoute()

    private val _state = MutableStateFlow<SeriesDetailState>(SeriesDetailState.Loading)
    val state: StateFlow<SeriesDetailState> = _state.asStateFlow()

    private var loaded: Stream? = null
    private var cached: List<Episode> = emptyList()

    init {
        viewModelScope.launch {
            val stream = catalog.channel(route.seriesId)
            if (stream == null) {
                _state.value = SeriesDetailState.Failed("")
                return@launch
            }
            loaded = stream

            // A blank URL means the provider publishes a season tree (Xtream):
            // nothing can play until the episodes are fetched.
            val needsEpisodes = stream.streamUrl.isBlank()
            if (needsEpisodes && !series.hasEpisodes(stream.id)) {
                _state.value = SeriesDetailState.Syncing
            }

            launch {
                series.episodes(stream.id).collect { list ->
                    cached = list
                    val syncing = _state.value is SeriesDetailState.Syncing
                    // While a fetch is in flight, an empty database is not an
                    // answer: wait for the sync to finish.
                    if (syncing && list.isEmpty()) return@collect
                    publish(stream)
                }
            }

            if (needsEpisodes && !series.hasEpisodes(stream.id)) {
                sync(stream)
            }
        }
    }

    /** Manual retry from the empty or error state. */
    fun refresh() {
        val stream = loaded ?: return
        viewModelScope.launch {
            _state.value = SeriesDetailState.Syncing
            sync(stream)
        }
    }

    private suspend fun sync(stream: Stream) {
        when (val result = series.sync(stream)) {
            // A failed refresh must not hide episodes that are already cached:
            // the error is only the answer when there is nothing to show.
            is EpisodeSyncResult.Failed ->
                if (cached.isEmpty()) _state.value = SeriesDetailState.Failed(result.message) else publish(stream)
            is EpisodeSyncResult.Imported, EpisodeSyncResult.NotApplicable -> publish(stream)
        }
    }

    private fun publish(stream: Stream) {
        _state.value = SeriesDetailState.Ready(
            stream = stream,
            episodes = cached,
            flat = cached.isEmpty() && stream.streamUrl.isNotBlank(),
        )
    }
}
