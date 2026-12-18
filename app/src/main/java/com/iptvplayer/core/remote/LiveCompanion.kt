package com.iptvplayer.core.remote

import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.playback.TransportState
import com.iptvplayer.core.security.ParentalGate
import com.iptvplayer.core.ui.navigation.TopLevelDestination
import com.iptvplayer.feature.player.permittedLiveChannel
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.withTimeoutOrNull

/** The outcome of a companion action, shown on the phone in its own words. */
enum class CompanionNotice {
    HANDED_OFF,
    CHANNEL_NOT_FOUND,
    CHANNEL_AMBIGUOUS,
    LIVE_ONLY,
    NOTHING_PLAYING,
    NO_DEVICE,
    HANDOFF_FAILED,
    PEER_CHANGED,
}

/** What the phone found for the stream a peer is playing. */
internal sealed interface HandoffMatch {
    data class Found(val stream: Stream) : HandoffMatch
    data object NotFound : HandoffMatch
    data object Ambiguous : HandoffMatch
}

/**
 * The bridge between a paired phone remote and the screens it drives.
 *
 * The server answers on a network thread and the UI consumes on the main one,
 * so requests are values instead of callbacks: a command that arrives while a
 * screen is stopped is still applied when it comes back. Only the newest
 * request is kept; a remote is a person pressing buttons, and the last press
 * wins.
 *
 * Nothing here listens on the network: it is the in-process hand-off between
 * the already PIN-protected server and the app.
 */
object LiveCompanion {

    data class Navigation(
        val id: Long,
        val target: String,
        val streamIds: List<Long> = emptyList(),
    )

    private val ids = AtomicLong()
    private val _navigation = MutableStateFlow<Navigation?>(null)
    val navigation: StateFlow<Navigation?> = _navigation.asStateFlow()

    private val _search = MutableStateFlow<String?>(null)
    val search: StateFlow<String?> = _search.asStateFlow()

    fun navigate(target: String, streamIds: List<Long> = emptyList()) {
        _navigation.value = Navigation(ids.incrementAndGet(), target, streamIds)
    }

    /** Ordinary search text, kept apart so the search screen applies it itself. */
    fun search(text: String) {
        _search.value = text
        navigate(RemoteNavigation.SEARCH)
    }

    fun consumeNavigation(id: Long) {
        if (_navigation.value?.id == id) _navigation.value = null
    }

    fun consumeSearch(text: String) {
        if (_search.value == text) _search.value = null
    }

    /** Tests share one process: a pending request never leaks into the next one. */
    internal fun reset() {
        _navigation.value = null
        _search.value = null
    }
}

/** The shell section a companion destination opens; null for routes the shell owns. */
internal fun companionSection(target: String): TopLevelDestination? = when (target) {
    RemoteNavigation.LIVE -> TopLevelDestination.Live
    RemoteNavigation.GUIDE -> TopLevelDestination.Guide
    RemoteNavigation.MOVIES -> TopLevelDestination.Movies
    RemoteNavigation.SERIES -> TopLevelDestination.Series
    RemoteNavigation.SEARCH -> TopLevelDestination.Search
    RemoteNavigation.SETTINGS -> TopLevelDestination.Settings
    RemoteNavigation.REMOTE -> TopLevelDestination.Remote
    else -> null
}

/** A replay step around the peer's own position, never before the start. */
internal fun seekCommand(positionMs: Long, deltaMs: Long): RemoteCommand =
    RemoteCommand(
        action = RemoteActions.SEEK,
        positionMs = (positionMs + deltaMs).coerceAtLeast(0L),
    )

/** True when the peer plays a live channel this phone could take over. */
internal fun canHandOffToPhone(state: RemoteState?): Boolean =
    state != null &&
        state.playing &&
        state.kind == StreamKind.LIVE.name &&
        state.title.isNotBlank()

/** Longest name search used to find the local twin of a peer channel. */
internal const val HANDOFF_CANDIDATES = 40

/**
 * The local channel that continues what the peer plays.
 *
 * Hand-off travels by name: the peer's row ids are its own and its stream URL
 * is not something the companion protocol carries. Only channels the parental
 * policy permits are considered, and a name that matches none or several is
 * refused instead of guessing.
 */
internal suspend fun handoffChannel(
    title: String,
    catalog: CatalogRepository,
    parentalGate: ParentalGate,
): HandoffMatch {
    val wanted = title.trim()
    if (wanted.isEmpty()) return HandoffMatch.NotFound
    val matches = catalog.search(StreamKind.LIVE, wanted, HANDOFF_CANDIDATES)
        .filter { it.displayName.equals(wanted, ignoreCase = true) }
        .distinctBy { it.id }
    if (matches.isEmpty()) return HandoffMatch.NotFound

    val permitted = matches.filter { isPermittedLiveChannel(it, catalog, parentalGate) }
    return when (permitted.size) {
        0 -> HandoffMatch.NotFound
        1 -> HandoffMatch.Found(permitted.single())
        else -> HandoffMatch.Ambiguous
    }
}

/**
 * True when [stream] is a live channel the current parental policy permits.
 * The same policy as live TV; a failed check rejects the channel.
 */
internal suspend fun isPermittedLiveChannel(
    stream: Stream,
    catalog: CatalogRepository,
    parentalGate: ParentalGate,
): Boolean = runCatching {
    if (stream.kind != StreamKind.LIVE) return@runCatching false
    val hasPin = parentalGate.hasPin()
    val unlocked = parentalGate.categoriesUnlocked.value
    val locked = if (hasPin && !unlocked) {
        catalog.allCategories(StreamKind.LIVE, stream.playlistId).first()
            .filter { it.locked }
            .map { it.id }
            .toSet()
    } else {
        emptySet()
    }
    permittedLiveChannel(stream, locked, hasPin, unlocked)
}.getOrElse { false }

/**
 * The channel a paired controller means, resolved on this device.
 *
 * The id or the name the phone sent is a hint; this device's catalogue and
 * parental policy decide. A raw URL is never read: a companion command cannot
 * start an arbitrary stream.
 *
 * A supplied name wins alone: ids are rows of one device, so falling back to
 * the id when the name is missing, ambiguous or denied would open an unrelated
 * channel whose row happens to share the number.
 */
internal suspend fun resolveMultiviewChannel(
    command: RemoteCommand,
    catalog: CatalogRepository,
    parentalGate: ParentalGate,
): Stream? {
    val name = command.name?.trim()?.takeIf { it.isNotEmpty() }
    if (name != null) {
        return catalog.search(StreamKind.LIVE, name)
            .filter { it.displayName.equals(name, ignoreCase = true) }
            .distinctBy { it.id }
            .filter { isPermittedLiveChannel(it, catalog, parentalGate) }
            .singleOrNull()
    }
    val id = command.streamId?.takeIf { it > 0L } ?: return null
    val stream = catalog.channel(id)?.takeIf { it.kind == StreamKind.LIVE } ?: return null
    return stream.takeIf { isPermittedLiveChannel(it, catalog, parentalGate) }
}

/** What the phone's own player is doing while a hand-off waits for it. */
internal enum class LocalStart { PLAYING, FAILED, STALE }

/** One step of waiting for the phone to take the handed-off channel. */
internal data class LocalStartStep(val targetSeen: Boolean, val outcome: LocalStart?)

/**
 * Folds one observation of the phone session.
 *
 * Only [LocalStart.PLAYING] may stop the peer: a paused or failing local
 * player keeps the TV running. [LocalStart.STALE] means the viewer moved to
 * another channel after the hand-off began. An old stream that is still
 * playing before the switch is not stale; it is just not the target yet.
 */
internal fun localStartStep(
    streamId: Long,
    previous: LocalStartStep,
    currentStreamId: Long?,
    playing: Boolean,
    failed: Boolean,
): LocalStartStep {
    val seen = previous.targetSeen || currentStreamId == streamId
    val outcome = when {
        !seen -> null
        failed -> LocalStart.FAILED
        currentStreamId != streamId -> LocalStart.STALE
        playing -> LocalStart.PLAYING
        else -> null
    }
    return LocalStartStep(seen, outcome)
}

/**
 * Waits until [streamId] is the session stream and actually playing. Null when
 * nothing settled in time, which is also a refusal to stop the peer.
 */
internal suspend fun awaitLocalPlayback(
    streamId: Long,
    stream: StateFlow<Stream?>,
    playing: StateFlow<Boolean>,
    transport: StateFlow<TransportState>,
    timeoutMs: Long,
): LocalStart? = withTimeoutOrNull(timeoutMs) {
    combine(stream, playing, transport) { current, isPlaying, state ->
        Triple(current?.id, isPlaying, state.hasError)
    }
        .scan(LocalStartStep(targetSeen = false, outcome = null)) { step, (id, isPlaying, failed) ->
            localStartStep(streamId, step, id, isPlaying, failed)
        }
        .first { it.outcome != null }
        .outcome
}

/** The peer session a hand-off is taking over. */
internal data class PeerSession(val deviceId: String, val title: String)

/**
 * True when the peer is still the selected device and still playing the same
 * channel: a stale hand-off must not stop what it no longer knows.
 */
internal fun peerStillPlaying(
    expected: PeerSession,
    selectedId: String?,
    state: RemoteState?,
): Boolean = selectedId == expected.deviceId &&
    state != null &&
    state.playing &&
    state.title == expected.title
