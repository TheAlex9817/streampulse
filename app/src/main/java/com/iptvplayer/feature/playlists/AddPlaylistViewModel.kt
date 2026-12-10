package com.iptvplayer.feature.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.common.EpgSources
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.PlaylistDraft
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.work.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddPlaylistUiState(
    val url: String = "",
    val name: String = "",
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val userAgent: String = "",
    val autoRefresh: Boolean = true,
    /** What the app thinks the pasted link is, updated as the user types. */
    val detected: PlaylistType? = null,
    val importing: Boolean = false,
    /** Set once the import succeeded; the screen switches to its confirmation view. */
    val imported: ImportSummary? = null,
    val error: String? = null,
    /** LAN URL to encode in the QR while the phone handoff is listening. */
    val qrUrl: String? = null,
    val qrError: String? = null,
)

/** What one import brought in, shown on the confirmation panel. */
data class ImportSummary(
    val live: Int,
    val movies: Int,
    val series: Int,
)

@HiltViewModel
class AddPlaylistViewModel @Inject constructor(
    private val playlists: PlaylistRepository,
    private val settings: SettingsRepository,
    private val syncScheduler: SyncScheduler,
    private val qrServer: QrImportServer,
) : ViewModel() {

    private val _state = MutableStateFlow(AddPlaylistUiState())
    val state: StateFlow<AddPlaylistUiState> = _state.asStateFlow()

    fun onUrlChange(value: String) = update { it.copy(url = value) }

    fun onNameChange(value: String) = update { it.copy(name = value) }

    fun onUsernameChange(value: String) = update { it.copy(username = value) }

    fun onPasswordChange(value: String) = update { it.copy(password = value) }

    fun onEpgUrlChange(value: String) = update { it.copy(epgUrl = value) }

    fun onUserAgentChange(value: String) = update { it.copy(userAgent = value) }

    fun onAutoRefreshChange(value: Boolean) = update { it.copy(autoRefresh = value) }

    /**
     * Opens a one-shot LAN server and shows its URL as a QR. Typing a long
     * provider URL with a TV remote is the real problem this solves.
     */
    fun startQrImport() {
        val session = qrServer.start { remote -> saveReceived(remote) }
        if (session == null) {
            _state.update {
                it.copy(
                    qrUrl = null,
                    qrError = "Could not find the TV on the local network. Use the same Wi-Fi or Ethernet.",
                )
            }
        } else {
            _state.update { it.copy(qrUrl = session.url, qrError = null) }
        }
    }

    fun stopQrImport() {
        qrServer.stop()
        _state.update { it.copy(qrUrl = null, qrError = null) }
    }

    override fun onCleared() {
        qrServer.stop()
        super.onCleared()
    }

    fun save() {
        val current = _state.value
        if (current.importing || current.url.isBlank()) return
        val epgSources = EpgSources.parse(current.epgUrl)
        import(
            PlaylistDraft(
                name = current.name,
                type = current.detected ?: PlaylistType.M3U,
                url = current.url,
                username = current.username.takeIf { it.isNotBlank() },
                password = current.password.takeIf { it.isNotBlank() },
                epgUrl = epgSources.firstOrNull(),
                epgUrls = epgSources.drop(1).joinToString("\n").takeIf { it.isNotEmpty() },
                userAgent = current.userAgent.takeIf { it.isNotBlank() },
                autoRefresh = current.autoRefresh,
            ),
        )
    }

    /**
     * The phone already sent the configuration: add it right away instead of
     * parking the values in the form for the viewer to confirm on the TV.
     */
    private fun saveReceived(remote: RemotePlaylist) {
        val url = remote.url.trim()
        if (url.isEmpty()) return
        val username = remote.username.trim().takeIf { it.isNotBlank() }
        val password = remote.password.takeIf { it.isNotBlank() }
        val detected = playlists.detect(url, username, password)?.type
        update {
            it.copy(
                url = url,
                name = remote.name.ifBlank { it.name },
                username = remote.username.ifBlank { it.username },
                password = remote.password.ifBlank { it.password },
                epgUrl = remote.epgUrl.ifBlank { it.epgUrl },
                userAgent = remote.userAgent.ifBlank { it.userAgent },
                qrUrl = null,
                qrError = null,
            )
        }
        val remoteEpg = EpgSources.parse(remote.epgUrl)
        import(
            PlaylistDraft(
                name = remote.name,
                type = detected ?: PlaylistType.M3U,
                url = url,
                username = username,
                password = password,
                epgUrl = remoteEpg.firstOrNull(),
                epgUrls = remoteEpg.drop(1).joinToString("\n").takeIf { it.isNotEmpty() },
                userAgent = remote.userAgent.takeIf { it.isNotBlank() },
                autoRefresh = true,
            ),
        )
    }

    private fun import(draft: PlaylistDraft) {
        if (_state.value.importing) return
        viewModelScope.launch {
            _state.update { it.copy(importing = true, error = null) }
            runCatching { playlists.addAndImport(draft) }
                .onSuccess { id ->
                    val playlist = playlists.playlist(id)
                    settings.setLastPlaylist(id)
                    // The guide is big: it is downloaded in the background.
                    syncScheduler.syncGuideNow(id)
                    _state.update {
                        it.copy(
                            importing = false,
                            imported = ImportSummary(
                                live = playlist?.liveCount ?: 0,
                                movies = playlist?.movieCount ?: 0,
                                series = playlist?.seriesCount ?: 0,
                            ),
                        )
                    }
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            importing = false,
                            error = failure.message ?: "The playlist could not be imported",
                        )
                    }
                }
        }
    }

    /** Detection is pure logic, so it can run on every keystroke. */
    private fun update(transform: (AddPlaylistUiState) -> AddPlaylistUiState) {
        _state.update { current ->
            val next = transform(current)
            val result = playlists.detect(
                url = next.url,
                username = next.username.takeIf { it.isNotBlank() },
                password = next.password.takeIf { it.isNotBlank() },
            )
            next.copy(detected = result?.type, error = null)
        }
    }
}
