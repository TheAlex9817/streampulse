package com.iptvplayer.feature.playlists

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.work.SyncScheduler
import com.iptvplayer.core.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A snackbar message to show once: string resource plus its format arguments. */
data class UiMessage(
    @param:StringRes val id: Int,
    val args: List<Any> = emptyList(),
)

data class PlaylistsUiState(
    /** Playlists whose channels are being re-imported right now. */
    val busy: Set<Long> = emptySet(),
    /** Playlists whose guide is being downloaded right now. */
    val syncingGuide: Set<Long> = emptySet(),
    /** Valid only until it is consumed: view models cannot reach the localised text. */
    val message: UiMessage? = null,
)

@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val playlists: PlaylistRepository,
    private val epg: EpgRepository,
    private val syncScheduler: SyncScheduler,
) : ViewModel() {

    val playlistList: StateFlow<List<Playlist>> = playlists.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(TIMEOUT_MS), emptyList())

    private val _state = MutableStateFlow(PlaylistsUiState())
    val state: StateFlow<PlaylistsUiState> = _state.asStateFlow()

    fun refresh(id: Long) {
        viewModelScope.launch {
            busy(id) {
                runCatching { playlists.refresh(id) }
                    .onSuccess { result ->
                        _state.update {
                            it.copy(
                                message = UiMessage(
                                    R.string.playlist_imported_counts,
                                    listOf(result.live, result.movies, result.series),
                                ),
                            )
                        }
                    }
                    .onFailure { failure ->
                        failure.message
                            ?.let { detail ->
                                _state.update {
                                    it.copy(message = UiMessage(R.string.playlist_refresh_failed_detail, listOf(detail)))
                                }
                            }
                            ?: _state.update { it.copy(message = UiMessage(R.string.playlist_refresh_failed)) }
                    }
            }
        }
    }

    fun syncGuide(id: Long) {
        viewModelScope.launch {
            _state.update { it.copy(syncingGuide = it.syncingGuide + id) }
            runCatching { epg.sync(id) }
                .onSuccess { result ->
                    _state.update {
                        it.copy(
                            message = UiMessage(
                                R.string.playlist_guide_synced,
                                listOf(result.programmes, result.channels),
                            ),
                        )
                    }
                }
                .onFailure { failure ->
                    failure.message
                        ?.let { detail ->
                            _state.update {
                                it.copy(message = UiMessage(R.string.playlist_guide_sync_failed_detail, listOf(detail)))
                            }
                        }
                        ?: _state.update { it.copy(message = UiMessage(R.string.playlist_guide_sync_failed)) }
                }
            _state.update { it.copy(syncingGuide = it.syncingGuide - id) }
        }
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { playlists.setEnabled(id, enabled) }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            playlists.delete(id)
            _state.update { it.copy(message = UiMessage(R.string.playlist_removed)) }
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            syncScheduler.refreshNow()
            _state.update { it.copy(message = UiMessage(R.string.playlist_refreshing_all)) }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    private suspend fun busy(id: Long, block: suspend () -> Unit) {
        _state.update { it.copy(busy = it.busy + id) }
        try {
            block()
        } finally {
            _state.update { it.copy(busy = it.busy - id) }
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
