package com.iptvplayer.feature.remote

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.playback.PlaybackSessionController
import com.iptvplayer.core.remote.RemoteBrowser
import com.iptvplayer.core.remote.RemoteClient
import com.iptvplayer.core.remote.RemoteCommand
import com.iptvplayer.core.remote.RemoteDevice
import com.iptvplayer.core.remote.RemoteState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The controller screen: list the peers, connect to one with its PIN, drive it. */
@HiltViewModel
class RemoteViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val playbackSession: PlaybackSessionController,
) : ViewModel() {

    data class Peer(val device: RemoteDevice, val state: RemoteState?)

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _selected = MutableStateFlow<RemoteDevice?>(null)
    val selected: StateFlow<RemoteDevice?> = _selected.asStateFlow()

    private val _pin = MutableStateFlow("")
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _remoteState = MutableStateFlow<RemoteState?>(null)
    val remoteState: StateFlow<RemoteState?> = _remoteState.asStateFlow()

    private val _error = MutableStateFlow(false)
    val error: StateFlow<Boolean> = _error.asStateFlow()

    /** The target understood and said no: it does not have that channel. */
    private val _refused = MutableStateFlow(false)
    val refused: StateFlow<Boolean> = _refused.asStateFlow()

    /** What this device is showing, to send it to the peer. */
    val nowPlaying = playbackSession.nowPlaying

    private var browser: RemoteBrowser? = null
    private var poll: Job? = null
    private var client: RemoteClient? = null

    init {
        browser = RemoteBrowser(context).also { it.start(::onFound, ::onLost) }
    }

    private fun onFound(device: RemoteDevice) {
        _peers.update { peers ->
            // The same install can be announced twice (a record that outlived a
            // restart); it is one device, and the freshest address wins. The
            // known state survives when the address did not change.
            val previous = peers.firstOrNull { it.device.id == device.id }
            val state = if (previous?.device?.baseUrl == device.baseUrl) previous.state else null
            peers.filterNot { it.device.id == device.id } + Peer(device, state)
        }
    }

    private fun onLost(id: String) {
        _peers.update { peers -> peers.filterNot { it.device.id == id } }
        if (_selected.value?.id == id) {
            disconnect()
        }
    }

    fun select(device: RemoteDevice) {
        _selected.value = device
        _connected.value = false
        _remoteState.value = null
        _error.value = false
    }

    fun setPin(value: String) {
        _pin.value = value.filter { it.isDigit() }.take(4)
    }

    fun connect() {
        val device = _selected.value ?: return
        val pin = _pin.value
        if (pin.length != 4) return
        viewModelScope.launch {
            val candidate = RemoteClient(pin)
            val state = candidate.state(device.baseUrl)
            if (state == null) {
                _error.value = true
                return@launch
            }
            client = candidate
            _connected.value = true
            _error.value = false
            _remoteState.value = state
            startPolling(device, candidate)
        }
    }

    fun disconnect() {
        poll?.cancel()
        poll = null
        client = null
        _connected.value = false
        _remoteState.value = null
        _error.value = false
        _refused.value = false
    }

    fun send(command: RemoteCommand) {
        val device = _selected.value ?: return
        val client = client ?: return
        _refused.value = false
        viewModelScope.launch {
            when (val reply = client.send(device.baseUrl, command)) {
                null -> {
                    _connected.value = false
                    _error.value = true
                }
                else -> _refused.value = !reply.ok
            }
        }
    }

    /** Sends whatever this device is playing right now. */
    fun sendCurrent() {
        val now = playbackSession.nowPlaying.value ?: return
        send(
            RemoteCommand(
                action = com.iptvplayer.core.remote.RemoteActions.PLAY,
                url = now.url,
                name = now.title,
                kind = now.kind.name,
            ),
        )
    }

    private fun startPolling(device: RemoteDevice, client: RemoteClient) {
        poll?.cancel()
        poll = viewModelScope.launch {
            while (isActive) {
                delay(POLL_MS)
                val state = client.state(device.baseUrl)
                if (state == null) {
                    _connected.value = false
                    _error.value = true
                    break
                }
                _remoteState.value = state
            }
        }
    }

    override fun onCleared() {
        browser?.stop()
        browser = null
        poll?.cancel()
    }

    private fun <T> MutableStateFlow<T>.update(transform: (T) -> T) {
        value = transform(value)
    }

    private companion object {
        const val POLL_MS = 2_000L
    }
}
