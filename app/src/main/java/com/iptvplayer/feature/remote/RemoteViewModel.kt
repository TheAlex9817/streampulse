package com.iptvplayer.feature.remote

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.playback.PlaybackSessionController
import com.iptvplayer.core.remote.CompanionNotice
import com.iptvplayer.core.remote.HandoffMatch
import com.iptvplayer.core.remote.LiveCompanion
import com.iptvplayer.core.remote.LocalStart
import com.iptvplayer.core.remote.PeerSession
import com.iptvplayer.core.remote.RemoteActions
import com.iptvplayer.core.remote.RemoteBrowser
import com.iptvplayer.core.remote.RemoteClient
import com.iptvplayer.core.remote.RemoteCommand
import com.iptvplayer.core.remote.RemoteDevice
import com.iptvplayer.core.remote.RemoteNavigation
import com.iptvplayer.core.remote.RemoteState
import com.iptvplayer.core.remote.awaitLocalPlayback
import com.iptvplayer.core.remote.handoffChannel
import com.iptvplayer.core.remote.isPermittedLiveChannel
import com.iptvplayer.core.remote.peerStillPlaying
import com.iptvplayer.core.security.ParentalGate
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
    private val catalog: CatalogRepository,
    private val parentalGate: ParentalGate,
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

    /** Result of the last companion action, in words the screen owns. */
    private val _notice = MutableStateFlow<CompanionNotice?>(null)
    val notice: StateFlow<CompanionNotice?> = _notice.asStateFlow()

    /** Query and results of the live-channel picker (Multiview). */
    private val _channelQuery = MutableStateFlow("")
    val channelQuery: StateFlow<String> = _channelQuery.asStateFlow()

    private val _channelResults = MutableStateFlow<List<Stream>>(emptyList())
    val channelResults: StateFlow<List<Stream>> = _channelResults.asStateFlow()

    /** What this device is showing, to send it to the peer. */
    val nowPlaying = playbackSession.nowPlaying

    private var browser: RemoteBrowser? = null
    private var poll: Job? = null
    private var searchJob: Job? = null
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
        _notice.value = null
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
        _notice.value = null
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
                action = RemoteActions.PLAY,
                url = now.url,
                name = now.title,
                kind = now.kind.name,
            ),
        )
    }

    /**
     * Continues on this phone what the peer plays.
     *
     * The peer is only stopped once this phone actually plays the matching
     * live channel: a paused or failing local player, a name that is not here
     * (or is here twice) and a peer that changed while the phone started all
     * leave the TV playing.
     */
    fun bringToPhone() {
        val device = _selected.value
        val client = client
        val state = _remoteState.value
        if (device == null || client == null) {
            _notice.value = CompanionNotice.NO_DEVICE
            return
        }
        if (state == null || !state.playing || state.title.isBlank()) {
            _notice.value = CompanionNotice.NOTHING_PLAYING
            return
        }
        if (state.kind != StreamKind.LIVE.name) {
            _notice.value = CompanionNotice.LIVE_ONLY
            return
        }
        val peer = PeerSession(device.id, state.title)
        _notice.value = null
        viewModelScope.launch {
            when (val match = handoffChannel(state.title, catalog, parentalGate)) {
                HandoffMatch.NotFound -> _notice.value = CompanionNotice.CHANNEL_NOT_FOUND
                HandoffMatch.Ambiguous -> _notice.value = CompanionNotice.CHANNEL_AMBIGUOUS
                is HandoffMatch.Found -> {
                    playbackSession.startStream(match.stream.id)
                    val start = awaitLocalPlayback(
                        streamId = match.stream.id,
                        stream = playbackSession.stream,
                        playing = playbackSession.playing,
                        transport = playbackSession.transport,
                        timeoutMs = HANDOFF_TIMEOUT_MS,
                    )
                    if (start != LocalStart.PLAYING) {
                        _notice.value = CompanionNotice.HANDOFF_FAILED
                        return@launch
                    }
                    // The peer may have zapped, stopped or been replaced while
                    // the phone was starting: ask it now and refuse a stale STOP.
                    val fresh = client.state(device.baseUrl)
                    if (!peerStillPlaying(peer, _selected.value?.id, fresh)) {
                        _notice.value = CompanionNotice.PEER_CHANGED
                        return@launch
                    }
                    // The phone owns the stream now; only now may the peer stop.
                    client.send(device.baseUrl, RemoteCommand(RemoteActions.STOP))
                    LiveCompanion.navigate(RemoteNavigation.PLAYER, listOf(match.stream.id))
                    _notice.value = CompanionNotice.HANDED_OFF
                }
            }
        }
    }

    /** Query of the live-channel picker; only permitted channels are listed. */
    fun setChannelQuery(value: String) {
        _channelQuery.value = value
        searchJob?.cancel()
        val query = value.trim()
        if (query.length < MIN_QUERY) {
            _channelResults.value = emptyList()
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            _channelResults.value = permittedChannels(query)
        }
    }

    /** Opens [stream] in the peer's Multiview; the peer resolves and re-checks it. */
    fun sendToMultiview(stream: Stream) {
        _notice.value = null
        send(
            RemoteCommand(
                action = RemoteActions.MULTIVIEW,
                streamId = stream.id,
                name = stream.displayName,
            ),
        )
    }

    private suspend fun permittedChannels(query: String): List<Stream> =
        catalog.search(StreamKind.LIVE, query, CHANNEL_LIMIT)
            .filter { isPermittedLiveChannel(it, catalog, parentalGate) }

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
        searchJob?.cancel()
    }

    private fun <T> MutableStateFlow<T>.update(transform: (T) -> T) {
        value = transform(value)
    }

    private companion object {
        const val POLL_MS = 2_000L
        const val MIN_QUERY = 2
        const val CHANNEL_LIMIT = 20
        const val SEARCH_DEBOUNCE_MS = 250L
        const val HANDOFF_TIMEOUT_MS = 5_000L
    }
}
