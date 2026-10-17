package com.iptvplayer.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.iptvplayer.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.LocalExtraColors
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.feature.live.ChannelLogo
import com.iptvplayer.feature.live.ChannelRow
import kotlinx.coroutines.delay

/**
 * Full screen playback with a live TV overlay.
 *
 * Remote control mapping (Android TV):
 * - Up / Down (also Channel +/-) zap through the channel list.
 * - OK reveals the controls; from there the D-pad moves between the buttons.
 * - Back closes the channel list, then leaves the player.
 */
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val isTv = LocalIsTv.current
    val stream by viewModel.stream.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val aspectRatio by viewModel.aspectRatio.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val next by viewModel.next.collectAsStateWithLifecycle()
    val channels by viewModel.channelList.collectAsStateWithLifecycle()

    var controlsVisible by remember { mutableStateOf(true) }
    var channelListOpen by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }

    val failed = playback.hasError
    val playing = playback.isPlaying
    val focusManager = LocalFocusManager.current
    val playerFocus = remember { FocusRequester() }

    // Using any control restarts the auto-hide countdown.
    val keepAlive: () -> Unit = { interaction++ }

    // The overlay fades out on its own while playing, and stays put on errors.
    LaunchedEffect(controlsVisible, interaction, playing, failed) {
        if (controlsVisible && !failed && (isTv || playing)) {
            delay(CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }

    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            focusManager.clearFocus(force = true)
            runCatching { playerFocus.requestFocus() }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onBackground()
                Lifecycle.Event.ON_START -> viewModel.onForeground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler {
        if (channelListOpen) channelListOpen = false else onBack()
    }

    val handleKey: (KeyEvent) -> Boolean = { event ->
        if (event.type == KeyEventType.KeyDown) {
            interaction++
            when (event.key) {
                Key.MediaPlayPause -> { viewModel.togglePlayPause(); true }
                Key.MediaPlay -> { viewModel.play(); true }
                Key.MediaPause -> { viewModel.pause(); true }
                Key.MediaNext, Key.ChannelUp -> { viewModel.next(); true }
                Key.MediaPrevious, Key.ChannelDown -> { viewModel.previous(); true }
                else -> if (!controlsVisible && !channelListOpen) {
                    // Hidden controls turn the arrow keys into shortcuts.
                    when (event.key) {
                        Key.DirectionUp, Key.DirectionLeft -> { viewModel.previous(); true }
                        Key.DirectionDown, Key.DirectionRight -> { viewModel.next(); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            controlsVisible = true
                            true
                        }

                        else -> false
                    }
                } else {
                    false
                }
            }
        } else {
            false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocus)
            .focusable()
            .onPreviewKeyEvent(handleKey)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { controlsVisible = !controlsVisible })
            },
    ) {
        if (player != null) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        keepScreenOn = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    }
                },
                update = { view ->
                    view.player = player?.exoPlayer
                    view.resizeMode = aspectRatio.resizeMode
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (!failed) {
            LoadingBox()
        }

        if (playback.isBusy && !failed) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }

        AnimatedVisibility(
            visible = !failed && (controlsVisible || !playing),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PlayerOverlay(
                stream = stream,
                now = now,
                next = next,
                playing = playing,
                aspectRatio = aspectRatio,
                onBack = onBack,
                onPrevious = { keepAlive(); viewModel.previous() },
                onPlayPause = { keepAlive(); viewModel.togglePlayPause() },
                onNext = { keepAlive(); viewModel.next() },
                onChannels = {
                    keepAlive()
                    channelListOpen = true
                },
                onAspectRatio = { keepAlive(); viewModel.cycleAspectRatio() },
            )
        }

        if (failed) {
            PlayerErrorOverlay(
                message = playback.status.let { status ->
                    (status as? com.iptvplayer.core.player.PlaybackStatus.Failed)?.message.orEmpty()
                },
                onRetry = viewModel::retry,
                onNextSource = viewModel::retryNextSource,
                onBack = onBack,
            )
        }

        if (channelListOpen) {
            ChannelOverlay(
                channels = channels,
                currentId = stream?.id,
                isTv = isTv,
                onSelect = { selected ->
                    viewModel.zapTo(selected)
                    channelListOpen = false
                },
                onDismiss = { channelListOpen = false },
            )
        }
    }
}

@Composable
private fun PlayerOverlay(
    stream: Stream?,
    now: EpgProgram?,
    next: EpgProgram?,
    playing: Boolean,
    aspectRatio: com.iptvplayer.core.player.AspectRatioMode,
    onBack: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit,
    onAspectRatio: () -> Unit,
) {
    val scrim = Brush.verticalGradient(
        colors = listOf(
            Color.Black.copy(alpha = 0.72f),
            Color.Transparent,
            Color.Black.copy(alpha = 0.85f),
        ),
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scrim)
            // The video goes edge to edge, the controls stay clear of the system
            // bars.
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
            Spacer(Modifier.width(8.dp))
            if (stream != null) {
                ChannelLogo(url = stream.logoUrl, contentDescription = null, size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = stream.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    stream.channelNumber?.let { number ->
                        Text(
                            text = stringResource(R.string.player_channel_number, number),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        NowNextCard(now = now, next = next)

        Spacer(Modifier.height(12.dp))

        PlayerControls(
            playing = playing,
            aspectRatioLabel = stringResource(aspectRatio.labelRes()),
            onPrevious = onPrevious,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onChannels = onChannels,
            onAspectRatio = onAspectRatio,
        )
    }
}

@Composable
private fun NowNextCard(
    now: EpgProgram?,
    next: EpgProgram?,
) {
    val extra = LocalExtraColors.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.player_now),
                    style = MaterialTheme.typography.labelMedium,
                    color = extra.live,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = now?.title ?: stringResource(R.string.player_no_guide),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (now != null) {
                Text(
                    text = "${TimeFormat.range(now.startUtc, now.endUtc)}  ·  ${TimeFormat.duration(now.startUtc, now.endUtc)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { now.progressAt(System.currentTimeMillis()) },
                    color = extra.live,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
            next?.let { upcoming ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(
                        R.string.player_next_programme,
                        TimeFormat.time(upcoming.startUtc),
                        upcoming.title,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PlayerControls(
    playing: Boolean,
    aspectRatioLabel: String,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit,
    onAspectRatio: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(
            onClick = onPrevious,
            modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = Icons.Filled.SkipPrevious,
                contentDescription = stringResource(R.string.player_previous_channel),
            )
        }
        FilledIconButton(
            onClick = onPlayPause,
            modifier = Modifier
                .size(56.dp)
                .tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(
                    if (playing) R.string.player_pause else R.string.player_play,
                ),
            )
        }
        IconButton(
            onClick = onNext,
            modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = Icons.Filled.SkipNext,
                contentDescription = stringResource(R.string.player_next_channel),
            )
        }
        Spacer(Modifier.width(16.dp))
        IconButton(
            onClick = onChannels,
            modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = Icons.Outlined.LiveTv,
                contentDescription = stringResource(R.string.player_channel_list),
            )
        }
        IconButton(
            onClick = onAspectRatio,
            modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = Icons.Outlined.AspectRatio,
                contentDescription = stringResource(R.string.player_aspect_ratio, aspectRatioLabel),
            )
        }
    }
}

@Composable
private fun PlayerErrorOverlay(
    message: String,
    onRetry: () -> Unit,
    onNextSource: () -> Unit,
    onBack: () -> Unit,
) {
    val text = message.ifBlank { stringResource(R.string.state_error) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.player_error_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(
                    modifier = Modifier.padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.tvFocusable(RoundedCornerShape(20.dp), borderColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text(stringResource(R.string.action_retry))
                    }
                    TextButton(
                        onClick = onNextSource,
                        modifier = Modifier.tvFocusable(RoundedCornerShape(20.dp), borderColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text(stringResource(R.string.player_other_source))
                    }
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.tvFocusable(RoundedCornerShape(20.dp), borderColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text(stringResource(R.string.action_back))
                    }
                }
            }
        }
    }
}

/**
 * Channel picker shown over the video, scrolled to the channel being watched.
 */
@Composable
private fun ChannelOverlay(
    channels: List<Stream>,
    currentId: Long?,
    isTv: Boolean,
    onSelect: (Stream) -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState()
    val currentItem = remember { FocusRequester() }
    val currentIndex = remember(channels, currentId) { channels.indexOfFirst { it.id == currentId } }

    LaunchedEffect(channels, currentIndex) {
        if (currentIndex >= 0) {
            listState.scrollToItem((currentIndex - 2).coerceAtLeast(0))
            withFrameNanos { }
            runCatching { currentItem.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) },
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(
                    if (isTv) {
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(420.dp)
                    } else {
                        Modifier.fillMaxSize()
                    },
                ),
        ) {
            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.player_channel_list),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(
                        items = channels,
                        key = { _, channel -> channel.id },
                    ) { index, channel ->
                        ChannelRow(
                            stream = channel,
                            program = null,
                            onClick = { onSelect(channel) },
                            highlighted = channel.id == currentId,
                            showProgress = false,
                            modifier = if (index == currentIndex) {
                                Modifier.focusRequester(currentItem)
                            } else {
                                Modifier
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun com.iptvplayer.core.player.AspectRatioMode.labelRes(): Int = when (this) {
    com.iptvplayer.core.player.AspectRatioMode.Fit -> R.string.player_aspect_fit
    com.iptvplayer.core.player.AspectRatioMode.Stretch -> R.string.player_aspect_stretch
    com.iptvplayer.core.player.AspectRatioMode.Zoom -> R.string.player_aspect_zoom
}

private const val CONTROLS_TIMEOUT_MS = 4_500L
