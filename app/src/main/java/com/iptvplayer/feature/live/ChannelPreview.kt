@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.iptvplayer.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.iptvplayer.R as AppR
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.feature.player.permittedLiveChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the preview surface is showing right now, if anything. */
data class ChannelPreviewUiState(
    val channel: Stream? = null,
    val active: Boolean = false,
    val player: IptvPlayer? = null,
)

/** Connection snapshot of one playlist against its provider account. */
data class PlaylistConnectionUsage(
    val maxConnections: Int? = null,
    val activeConnections: Int? = null,
)

/**
 * What the preview must respect right now: what the app-scoped playback session
 * is doing and how many connections the provider reports for each playlist.
 *
 * The guard is published by the view model from the existing
 * PlaybackSessionController state flows and the playlist rows; nothing here
 * asks the provider again.
 */
data class ChannelPreviewGuard(
    val mainPlaybackActive: Boolean = false,
    val mainPlaylistId: Long? = null,
    val playlists: Map<Long, PlaylistConnectionUsage> = emptyMap(),
    val lockedCategoryIds: Set<Long> = emptySet(),
    val hasPin: Boolean = false,
    val categoriesUnlocked: Boolean = false,
) {
    fun usage(playlistId: Long): PlaylistConnectionUsage =
        playlists[playlistId] ?: PlaylistConnectionUsage()

    fun isPermitted(stream: Stream): Boolean =
        permittedLiveChannel(stream, lockedCategoryIds, hasPin, categoriesUnlocked)

    /**
     * Connections currently in use for one playlist, without summing a main
     * stream that the provider already counted in [PlaylistConnectionUsage.activeConnections].
     */
    fun connectionsInUse(playlistId: Long): Int = ChannelPreviewPolicy.connectionsInUse(
        providerActiveConnections = usage(playlistId).activeConnections,
        mainPlaybackActive = mainPlaybackActive,
        mainOnSamePlaylist = mainPlaybackActive && mainPlaylistId == playlistId,
    )

    fun canPreview(stream: Stream): Boolean {
        if (!isPermitted(stream)) return false
        val usage = usage(stream.playlistId)
        return ChannelPreviewPolicy.canOpen(
            providerMaxConnections = usage.maxConnections,
            connectionsInUse = connectionsInUse(stream.playlistId),
            mainPlaybackActive = mainPlaybackActive,
        )
    }
}

/**
 * Limits of the muted preview.
 *
 * A preview is one extra upstream connection, so it is refused when the
 * provider's declared connection cap has no slot left for it or when the main
 * viewing session is active. The resolution is capped as well: the preview only
 * has to identify the channel, not to be the main picture.
 */
object ChannelPreviewPolicy {
    const val FOCUS_DWELL_MS = 1_200L
    const val MAX_VIDEO_WIDTH = 640
    const val MAX_VIDEO_HEIGHT = 360

    /**
     * Active connections without double-counting the app's own main stream.
     *
     * When the provider reports usage it is authoritative for all connections,
     * so an active main stream on the same playlist can only raise that count
     * to at least one. If usage is unavailable, the main stream itself is the
     * fallback.
     */
    fun connectionsInUse(
        providerActiveConnections: Int?,
        mainPlaybackActive: Boolean,
        mainOnSamePlaylist: Boolean,
    ): Int {
        val mainHere = mainPlaybackActive && mainOnSamePlaylist
        val reported = providerActiveConnections?.coerceAtLeast(0)
        return when {
            reported == null -> if (mainHere) 1 else 0
            mainHere -> maxOf(reported, 1)
            else -> reported
        }
    }

    fun canOpen(
        providerMaxConnections: Int?,
        connectionsInUse: Int = 0,
        mainPlaybackActive: Boolean = false,
    ): Boolean {
        // The preview never competes with the main viewing session, even when
        // the provider would allow another connection.
        if (mainPlaybackActive) return false
        val cap = providerMaxConnections?.takeIf { it > 0 } ?: return true
        return connectionsInUse.coerceAtLeast(0) + 1 <= cap
    }
}

/** One preview connection; production uses the existing [IptvPlayer] factory. */
internal interface ChannelPreviewSession {
    val player: IptvPlayer?

    suspend fun start(stream: Stream)

    fun stop()
}

/**
 * Opens a separate muted player for the preview. It never touches the main
 * [com.iptvplayer.core.playback.PlaybackSessionController] and disables both
 * cast and timeshift so the provider sees exactly one plain connection.
 */
internal class PlayerChannelPreviewSession(
    private val createPlayer: suspend () -> IptvPlayer,
) : ChannelPreviewSession {
    private var current: IptvPlayer? = null
    private var stopped = false

    override val player: IptvPlayer?
        get() = current

    override suspend fun start(stream: Stream) {
        stop()
        stopped = false
        val created = createPlayer()
        if (stopped) {
            created.release()
            return
        }
        created.setMaxVideoSize(
            ChannelPreviewPolicy.MAX_VIDEO_WIDTH,
            ChannelPreviewPolicy.MAX_VIDEO_HEIGHT,
        )
        created.setVolume(0f)
        current = created
        created.play(stream)
    }

    override fun stop() {
        stopped = true
        current?.release()
        current = null
    }
}

/**
 * Coordinates the single opt-in channel preview.
 *
 * Focus is only a request: the preview starts after the focus stays on one
 * channel for the dwell time. Changing focus, losing it or going to the
 * background cancels both the pending dwell and the active player, and there is
 * no list API here, so a scroll can never probe channels in bulk.
 */
internal class ChannelPreviewController(
    private val scope: CoroutineScope,
    private val sessionFactory: () -> ChannelPreviewSession,
    private val providerMaxConnectionsFor: (Stream) -> Int? = { null },
    private val providerActiveConnectionsFor: (Stream) -> Int? = { null },
    private val mainPlaybackActive: () -> Boolean = { false },
    private val mainPlaylistId: () -> Long? = { null },
    private val isPermitted: (Stream) -> Boolean = { true },
    private val dwellMs: Long = ChannelPreviewPolicy.FOCUS_DWELL_MS,
) {
    private val _state = MutableStateFlow(ChannelPreviewUiState())
    val state: StateFlow<ChannelPreviewUiState> = _state.asStateFlow()

    private var enabled = false
    private var focused: Stream? = null
    private var job: Job? = null
    private var session: ChannelPreviewSession? = null

    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value
        if (!value) {
            focused = null
            cancel()
        }
    }

    fun onFocus(stream: Stream?) {
        if (focused?.id == stream?.id) return
        focused = stream
        cancel()
        if (!enabled || stream == null) return
        if (!allowed(stream)) return
        job = scope.launch {
            delay(dwellMs)
            startSession(stream)
        }
    }

    /** Touch has no sustained focus: an explicit tap starts or stops the preview. */
    fun onTouchPreview(stream: Stream) {
        if (!enabled) return
        val current = _state.value
        if (current.active && current.channel?.id == stream.id) {
            cancel()
            return
        }
        cancel()
        if (!allowed(stream)) return
        job = scope.launch { startSession(stream) }
    }

    fun onBackground() {
        focused = null
        cancel()
    }

    /** Re-evaluates the current preview against updated capacity, main playback or permissions. */
    fun recheck() {
        val active = _state.value.channel
        if (active != null && !allowed(active)) {
            cancel()
            return
        }
        val pending = focused
        if (pending != null && job != null && !allowed(pending)) {
            cancel()
        }
    }

    fun release() {
        focused = null
        cancel()
    }

    private fun allowed(stream: Stream): Boolean {
        if (!isPermitted(stream)) return false
        val mainActive = mainPlaybackActive()
        val used = ChannelPreviewPolicy.connectionsInUse(
            providerActiveConnections = providerActiveConnectionsFor(stream),
            mainPlaybackActive = mainActive,
            mainOnSamePlaylist = mainActive && mainPlaylistId() == stream.playlistId,
        )
        return ChannelPreviewPolicy.canOpen(
            providerMaxConnections = providerMaxConnectionsFor(stream),
            connectionsInUse = used,
            mainPlaybackActive = mainActive,
        )
    }

    private fun cancel() {
        job?.cancel()
        job = null
        val current = session
        session = null
        current?.stop()
        if (_state.value != ChannelPreviewUiState()) {
            _state.value = ChannelPreviewUiState()
        }
    }

    private suspend fun startSession(stream: Stream) {
        val newSession = sessionFactory()
        session = newSession
        _state.value = ChannelPreviewUiState(channel = stream, active = true)
        try {
            newSession.start(stream)
            if (currentCoroutineContext().isActive && session === newSession) {
                _state.value = ChannelPreviewUiState(
                    channel = stream,
                    active = true,
                    player = newSession.player,
                )
            } else if (session === newSession) {
                session = null
                newSession.stop()
                _state.value = ChannelPreviewUiState()
            }
        } catch (cancelled: CancellationException) {
            if (session === newSession) {
                session = null
                newSession.stop()
            }
            throw cancelled
        } catch (_: Throwable) {
            if (session === newSession) {
                session = null
                newSession.stop()
                _state.value = ChannelPreviewUiState()
            }
        }
    }
}

/** Stops the preview synchronously before the main player tunes a channel. */
internal inline fun ChannelPreviewController.releaseBeforeTune(open: () -> Unit) {
    onBackground()
    open()
}

/**
 * Artwork panel of the spotlight: the channel logo at rest, the muted preview
 * surface while one is active. The same measured panel keeps the card layout
 * stable in both states.
 */
@Composable
internal fun ChannelPreviewPanel(
    stream: Stream,
    state: ChannelPreviewUiState,
    modifier: Modifier = Modifier,
    logoSize: Dp = 44.dp,
) {
    // There is at most one preview: the panel follows the session that is
    // actually open, not the channel the surrounding card still holds from
    // before a focus or permission change, so it can never play B under A's
    // logo.
    val active = state.active && state.channel != null
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!active) {
            ChannelLogo(
                url = stream.effectiveLogoUrl,
                contentDescription = stream.displayName,
                name = stream.displayName,
                size = logoSize,
            )
            return@Box
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(AppRadius.Md))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            val player = state.player
            if (player != null) {
                AndroidView(
                    factory = { context ->
                        PlayerView(context).apply {
                            useController = false
                            keepScreenOn = true
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            isFocusable = false
                            isFocusableInTouchMode = false
                        }
                    },
                    update = { view ->
                        view.player = player.activePlayer
                        view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    },
                    onRelease = { view -> view.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                text = stringResource(AppR.string.live_home_preview_muted),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = AppSpacing.Xs, vertical = 2.dp),
            )
        }
    }
}
