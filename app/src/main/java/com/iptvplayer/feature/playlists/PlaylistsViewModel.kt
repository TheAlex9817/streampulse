package com.iptvplayer.feature.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.work.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlaylistsUiState(
    /** Playlists whose channels are being re-imported right now. */
    val busy: Set<Long> = emptySet(),
    /** Playlists whose guide is being downloaded right now. */
    val syncingGuide: Set<Long> = emptySet(),
    val message: String? = null,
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
                        _state.update { it.copy(message = "${result.total} channels imported") }
                    }
                    .onFailure { failure ->
                        _state.update { it.copy(message = failure.message ?: "Refresh failed") }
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
                        it.copy(message = "${result.programmes} programmes synced for ${result.channels} channels")
                    }
                }
                .onFailure { failure ->
                    _state.update { it.copy(message = failure.message ?: "Guide sync failed") }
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
            _state.update { it.copy(message = "Playlist removed") }
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            syncScheduler.refreshNow()
            _state.update { it.copy(message = "Refreshing every playlist…") }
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
