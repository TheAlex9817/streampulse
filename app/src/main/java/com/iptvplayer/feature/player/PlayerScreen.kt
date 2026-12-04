package com.iptvplayer.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Tv
import androidx.mediarouter.app.MediaRouteButton
import androidx.mediarouter.media.MediaRouteSelector
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import android.app.Activity
import android.os.Build
import android.view.Surface
import android.view.SurfaceView
import android.content.pm.ActivityInfo
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.cast.DlnaController
import com.iptvplayer.core.cast.DlnaDevice
import com.iptvplayer.core.cast.DlnaDiscovery
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.player.StreamInfo
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.LocalExtraColors
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.feature.live.ChannelLogo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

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
    val inPip = LocalIsInPip.current
    // Force landscape on phones; TVs are already landscape.
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val previous = activity?.requestedOrientation
        val previousBackground = activity?.window?.decorView?.background
        // MediaRouter (Chromecast) crashes when the window background is
        // translucent (#0), which enableEdgeToEdge() produces. Paint an
        // opaque background while the player is on screen so its dialogs
        // can be constructed.
        activity?.window?.decorView?.setBackgroundColor(android.graphics.Color.parseColor("#FF0A0D12"))
        if (!isTv) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        // Immersive: hide system bars while watching.
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            activity?.requestedOrientation = previous ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller?.show(WindowInsetsCompat.Type.systemBars())
            // Restore the translucent window background for the rest of the app.
            if (previousBackground != null) {
                activity?.window?.decorView?.background = previousBackground
            }
        }
    }
    val stream by viewModel.stream.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val aspectRatio by viewModel.aspectRatio.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val next by viewModel.next.collectAsStateWithLifecycle()
    val channels by viewModel.channelList.collectAsStateWithLifecycle()
    val episode by viewModel.episode.collectAsStateWithLifecycle()
    val episodeList by viewModel.episodeList.collectAsStateWithLifecycle()
    val seriesTitle by viewModel.seriesTitle.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    val position by viewModel.position.collectAsStateWithLifecycle()
    val bufferedPosition by viewModel.bufferedPosition.collectAsStateWithLifecycle()
    val floating by viewModel.floating.collectAsStateWithLifecycle()
    val pickerQuery by viewModel.pickerQuery.collectAsStateWithLifecycle()
    val pickerResults by viewModel.pickerResults.collectAsStateWithLifecycle()

    LaunchedEffect(inPip) { viewModel.setFloatingPaused(inPip) }

    var floatingPickerOpen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var channelListOpen by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }

    val failed = playback.hasError
    val playing = playback.isPlaying
    val focusManager = LocalFocusManager.current
    val playerFocus = remember { FocusRequester() }
    // Focus entry point for the overlay: the D-pad lands here when the controls
    // appear, so the viewer never has to hunt for them.
    val mainControlFocus = remember { FocusRequester() }

    // Using any control restarts the auto-hide countdown.
    val keepAlive: () -> Unit = { interaction++ }

    // The picker lists whatever the current queue is: channels while playing a
    // stream, episodes while watching a series. The list is rebuilt only when an
    // input changes, and the resource formats are resolved once instead of once
    // per row: a 5 000-channel playlist would otherwise re-hit the resources on
    // every recomposition, and this screen recomposes on every D-pad press.
    val episodesMode = episode != null || episodeList.isNotEmpty()
    val channelNumberFormat = stringResource(R.string.player_channel_number)
    val seasonFormat = stringResource(R.string.series_episode_label)
    val episodeNumberFormat = stringResource(R.string.series_episode_number)
    val pickerEntries = remember(episodesMode, channels, episodeList, channelNumberFormat, seasonFormat, episodeNumberFormat) {
        if (episodesMode) {
            episodeList.map { item ->
                PickerEntry(
                    id = item.id,
                    title = item.title,
                    subtitle = if (item.season > 0) {
                        seasonFormat.format(item.season, item.episodeNumber)
                    } else {
                        episodeNumberFormat.format(item.episodeNumber)
                    },
                    logoUrl = item.logoUrl,
                )
            }
        } else {
            channels.map { channel ->
                PickerEntry(
                    id = channel.id,
                    title = channel.displayName,
                    subtitle = channel.channelNumber?.let { channelNumberFormat.format(it) },
                    logoUrl = channel.logoUrl,
                )
            }
        }
    }

    // The overlay fades out on its own while playing, so the video is not
    // covered by controls the viewer did not ask for. Every key press restarts
    // the countdown, so it never disappears while it is being navigated, and a
    // television gets a longer window because it is read from further away.
    LaunchedEffect(controlsVisible, interaction, playing, failed, channelListOpen, infoOpen) {
        if (controlsVisible && !failed && playing && !channelListOpen && !infoOpen) {
            delay(if (isTv) CONTROLS_TIMEOUT_MS_TV else CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }

    // Focus returns to the video when the overlay goes away. The forward
    // direction is handled inside PlayerOverlay, which knows when its buttons
    // are actually attached.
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

    // Back peels one layer at a time: the channel list, then the overlay, and
    // only then the player. Leaving the app straight from the overlay is the
    // one-way door a remote makes very easy to fall into.
    BackHandler {
        when {
            infoOpen -> infoOpen = false
            channelListOpen -> channelListOpen = false
            controlsVisible -> controlsVisible = false
            else -> onBack()
        }
    }

    val handleKey: (KeyEvent) -> Boolean = { event ->
        if (event.type != KeyEventType.KeyDown) {
            false
        } else {
            interaction++
            // The channel list owns the D-pad while it is open: arrows must move
            // between channels, not zap.
            if (channelListOpen || infoOpen) {
                when (event.key) {
                    Key.MediaNext, Key.ChannelUp -> { viewModel.next(); true }
                    Key.MediaPrevious, Key.ChannelDown -> { viewModel.previous(); true }
                    else -> false
                }
            } else {
                when (event.key) {
                    Key.MediaPlayPause -> { viewModel.togglePlayPause(); true }
                    Key.MediaPlay -> { viewModel.play(); true }
                    Key.MediaPause -> { viewModel.pause(); true }
                    Key.MediaNext, Key.ChannelUp -> { viewModel.next(); true }
                    Key.MediaPrevious, Key.ChannelDown -> { viewModel.previous(); true }
                    // With the controls on screen the arrows belong to the focus
                    // system, so the D-pad walks the buttons.
                    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> {
                        if (controlsVisible) {
                            false
                        } else {
                            when (event.key) {
                                Key.DirectionUp, Key.DirectionLeft -> { viewModel.previous(); true }
                                else -> { viewModel.next(); true }
                            }
                        }
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (controlsVisible) {
                            false
                        } else {
                            controlsVisible = true
                            true
                        }
                    }
                    else -> false
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocus)
            // The video surface holds the focus while the overlay is hidden, so
            // that OK brings the controls back. It is not focused while they
            // are on screen: the overlay asks for the focus itself.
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
                        // A SurfaceView grabs the focus by itself, which would
                        // swallow every D-pad press before it reaches the
                        // overlay.
                        isFocusable = false
                        isFocusableInTouchMode = false
                    }
                },
                update = { view ->
                    view.player = player?.activePlayer
                    view.resizeMode = aspectRatio.resizeMode
                    // Tell the television how many frames per second the
                    // stream really has. Media3 passes the frame rate the
                    // container declares, and an MPEG-TS stream declares
                    // nothing, so the television never hears about it and
                    // cannot match its refresh to the content.
                    val frameRate = playback.info.frameRate
                    if (playback.matchDisplayFrameRate && frameRate > 0f &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ) {
                        val surface = (view.videoSurfaceView as? SurfaceView)?.holder?.surface
                        if (surface != null && surface.isValid) {
                            // The surface says how many frames per second the
                            // content really has, and the display answers with
                            // an output that is a multiple of it: a 25 fps
                            // stream makes a 50 Hz television switch to 50 Hz
                            // instead of repeating every frame twice and a
                            // half at 60 Hz.
                            surface.setFrameRate(
                                frameRate,
                                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                            )
                        }
                    }
                },
                // Leaving the composition detaches the player: otherwise the
                // view keeps calling into an instance released by the
                // ViewModel during back navigation.
                onRelease = { view -> view.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (!failed) {
            LoadingBox()
        }

        if (playback.isBusy && !failed && !inPip) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }

        // Floating channels over the main video. Hidden in PiP, where only the
        // main player is visible.
        if (!inPip && floating.isNotEmpty()) {
            FloatingWindowLayer(
                slots = floating,
                onPromote = viewModel::promoteFloating,
                onClose = viewModel::removeFloating,
                onSize = viewModel::setFloatingSize,
                onCorner = viewModel::setFloatingCorner,
            )
        }

        AnimatedVisibility(
            visible = !inPip && !failed && (controlsVisible || !playing),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PlayerOverlay(
                stream = stream,
                episode = episode,
                seriesTitle = seriesTitle,
                now = now,
                next = next,
                playing = playing,
                aspectRatio = aspectRatio,
                canZap = pickerEntries.size > 1,
                canPick = pickerEntries.isNotEmpty(),
                isRecording = isRecording,
                onRecord = viewModel::toggleRecording,
                position = position,
                bufferedPosition = bufferedPosition,
                onSeek = viewModel::seekTo,
                mainControlFocus = mainControlFocus,
                onBack = onBack,
                onPrevious = { keepAlive(); viewModel.previous(); channelListOpen = true },
                onPlayPause = { keepAlive(); viewModel.togglePlayPause() },
                onNext = { keepAlive(); viewModel.next(); channelListOpen = true },
                onChannels = {
                    keepAlive()
                    channelListOpen = true
                },
                onAspectRatio = { keepAlive(); viewModel.cycleAspectRatio() },
                onInfo = {
                    keepAlive()
                    infoOpen = true
                },
                onEnterPip = {
                    (context as? com.iptvplayer.MainActivity)?.enterPip()
                },
                onAddFloating = { floatingPickerOpen = true },
            )
        }

        if (failed && !inPip) {
            PlayerErrorOverlay(
                message = playback.status.let { status ->
                    (status as? com.iptvplayer.core.player.PlaybackStatus.Failed)?.message.orEmpty()
                },
                onRetry = viewModel::retry,
                onNextSource = viewModel::retryNextSource,
                onBack = onBack,
            )
        }

        if (infoOpen && !inPip) {
            InfoPanel(
                info = playback.info,
                isLive = playback.isLive,
                onDismiss = { infoOpen = false },
            )
        }

        if (channelListOpen && !inPip) {
            ChannelOverlay(
                entries = pickerEntries,
                currentId = episode?.id ?: stream?.id,
                title = stringResource(
                    if (episodesMode) R.string.player_episode_list else R.string.player_channel_list,
                ),
                isTv = isTv,
                onSelect = { selectedId ->
                    if (episodesMode) {
                        episodeList.firstOrNull { it.id == selectedId }?.let(viewModel::zapToEpisode)
                    } else {
                        channels.firstOrNull { it.id == selectedId }?.let(viewModel::zapTo)
                    }
                    channelListOpen = false
                },
                onDismiss = { channelListOpen = false },
            )
        }

        if (floatingPickerOpen) {
            FloatingPickerDialog(
                query = pickerQuery,
                results = pickerResults,
                onQueryChange = viewModel::setPickerQuery,
                onPick = { picked ->
                    viewModel.addFloating(picked)
                    floatingPickerOpen = false
                },
                onDismiss = { floatingPickerOpen = false },
            )
        }
    }
}

@Composable
private fun PlayerOverlay(
    stream: Stream?,
    episode: Episode?,
    seriesTitle: String?,
    now: EpgProgram?,
    next: EpgProgram?,
    playing: Boolean,
    aspectRatio: com.iptvplayer.core.player.AspectRatioMode,
    canZap: Boolean,
    canPick: Boolean,
    isRecording: Boolean,
    onRecord: () -> Unit,
    position: Long,
    bufferedPosition: Long,
    onSeek: (Long) -> Unit,
    mainControlFocus: FocusRequester,
    onBack: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit,
    onAspectRatio: () -> Unit,
    onInfo: () -> Unit,
    onEnterPip: () -> Unit,
    onAddFloating: () -> Unit,
) {
    // The overlay asks for focus itself: a request from the parent can land
    // before the button is attached, and it would be dropped silently.
    // The focus lands on play/pause, the control a viewer reaches for first.
    // Starting on "back" would make a stray OK leave the player.
    LaunchedEffect(mainControlFocus) {
        withFrameNanos { }
        runCatching { mainControlFocus.requestFocus() }
    }

    // Send to TV: one button, one dialog, both Chromecast and DLNA.
    var tvOpen by remember { mutableStateOf(false) }
    var discovering by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val castRoutes = remember { mutableStateListOf<androidx.mediarouter.media.MediaRouter.RouteInfo>() }
    val dlnaDevices = remember { mutableStateOf<List<DlnaDevice>>(emptyList()) }
    var dlnaTarget by remember { mutableStateOf<DlnaDevice?>(null) }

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
            when {
                stream != null -> {
                    ChannelLogo(
                        url = stream.logoUrl,
                        contentDescription = null,
                        size = 36.dp,
                        name = stream.displayName,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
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
                    // Send to TV: one button opens one dialog with both
                    // Chromecast routes and DLNA devices.
                    IconButton(
                        onClick = {
                            tvOpen = true
                            discovering = true
                            castRoutes.clear()
                            dlnaDevices.value = emptyList()
                            scope.launch {
                                // Chromecast discovery
                                val router = androidx.mediarouter.media.MediaRouter.getInstance(context)
                                val selector = androidx.mediarouter.media.MediaRouteSelector.Builder()
                                    .addControlCategory(
                                        com.google.android.gms.cast.CastMediaControlIntent.categoryForCast(
                                            com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID,
                                        ),
                                    )
                                    .build()
                                val cb = object : androidx.mediarouter.media.MediaRouter.Callback() {
                                    override fun onRouteAdded(router: androidx.mediarouter.media.MediaRouter, route: androidx.mediarouter.media.MediaRouter.RouteInfo) {
                                        if (route.matchesSelector(selector) && !route.isDefault && !route.isDefaultOrBluetooth()
                                            && route.name != "HDMI" && !route.name.contains("Built-in", ignoreCase = true)
                                        ) {
                                            castRoutes.add(route)
                                        }
                                    }
                                }
                                router.addCallback(selector, cb, androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
                                // DLNA discovery in parallel
                                val dlna = DlnaDiscovery().discover()
                                dlnaDevices.value = dlna
                                kotlinx.coroutines.delay(3000)
                                router.removeCallback(cb)
                                discovering = false
                            }
                        },
                        modifier = Modifier.tvFocusable(
                            androidx.compose.foundation.shape.CircleShape,
                            borderColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cast,
                            contentDescription = "Enviar a TV",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = onAddFloating,
                        modifier = Modifier.tvFocusable(
                            androidx.compose.foundation.shape.CircleShape,
                            borderColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PictureInPictureAlt,
                            contentDescription = stringResource(R.string.player_floating),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                episode != null -> Column {
                    seriesTitle?.let { name ->
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${episodeLabel(episode)}  ·  ${episode.title}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!LocalIsTv.current) {
                IconButton(
                    onClick = onEnterPip,
                    modifier = Modifier.tvFocusable(
                        CircleShape,
                        borderColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PictureInPicture,
                        contentDescription = stringResource(R.string.player_pip),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        // On a television the information and the seek bar keep a fixed
        // measure and sit in the middle of the screen; on a phone they take
        // the whole width.
        val wide = LocalWindowWidth.current.isExpanded
        val measure = Modifier
            .align(Alignment.CenterHorizontally)
            .then(if (wide) Modifier.width(TIMESHIFT_WIDTH) else Modifier.fillMaxWidth())

        // Programme information only means something while watching a channel.
        if (stream?.kind == StreamKind.LIVE) {
            NowNextCard(
                now = now,
                next = next,
                modifier = measure,
            )
            Spacer(Modifier.height(14.dp))
            TimeshiftBar(
                position = position,
                bufferedPosition = bufferedPosition,
                onSeek = onSeek,
                modifier = measure,
            )
            Spacer(Modifier.height(14.dp))
        }

        // The controls live in a rounded pill. Round buttons floating on an
        // open screen look unfinished, and every television player puts them
        // in a translucent container: the shape of the container matches the
        // shape of the buttons inside it. It hugs the buttons and sits in the
        // middle of the screen, the way a television player does it.
        Surface(
            // A dark fill would vanish into the black gradient at the bottom
            // of the screen: the pill is a light veil with a thin edge, so it
            // reads as a container over any frame.
            color = OVERLAY_PANEL_COLOR,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .border(1.dp, OVERLAY_PANEL_BORDER, RoundedCornerShape(28.dp)),
        ) {
            PlayerControls(
                playing = playing,
                aspectRatioLabel = stringResource(aspectRatio.labelRes()),
                canZap = canZap,
                canPick = canPick,
                isRecording = isRecording,
                mainControlFocus = mainControlFocus,
                onRecord = onRecord,
                onPrevious = onPrevious,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onChannels = onChannels,
                onAspectRatio = onAspectRatio,
                onInfo = onInfo,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }

    if (tvOpen) {
        AlertDialog(
            onDismissRequest = { tvOpen = false },
            title = { Text("Enviar a TV") },
            text = {
                if (discovering) {
                    Text("Buscando TVs en la red…")
                } else if (castRoutes.isEmpty() && dlnaDevices.value.isEmpty()) {
                    Text("No se encontró ninguna TV. Comprueba que esté encendida y en la misma red.")
                } else {
                    Column {
                        if (castRoutes.isNotEmpty()) {
                            Text("Chromecast", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                            castRoutes.forEach { route ->
                                TextButton(onClick = {
                                    tvOpen = false
                                    androidx.mediarouter.media.MediaRouter.getInstance(context).selectRoute(route)
                                }) {
                                    Text(route.name)
                                }
                            }
                        }
                        if (dlnaDevices.value.isNotEmpty()) {
                            Text("DLNA", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                            dlnaDevices.value.forEach { dev ->
                            TextButton(onClick = {
                                tvOpen = false
                                val url = stream?.streamUrl
                                if (url.isNullOrBlank()) return@TextButton
                                val title = stream?.name ?: "IPTV"
                                scope.launch {
                                    val controller = DlnaController(okhttp3.OkHttpClient())
                                    val ok = controller.setUri(dev, url, title)
                                    if (ok) controller.play(dev)
                                    dlnaTarget = dev
                                }
                            }) {
                                Text(dev.friendlyName)
                            }
                            }  // close forEach
                        }  // close if
                    }
                }
            },
            confirmButton = {
                if (!discovering) {
                    TextButton(onClick = {
                        tvOpen = false
                        discovering = true
                        castRoutes.clear()
                        dlnaDevices.value = emptyList()
                        scope.launch {
                            val router = androidx.mediarouter.media.MediaRouter.getInstance(context)
                            val selector = androidx.mediarouter.media.MediaRouteSelector.Builder()
                                .addControlCategory(
                                    com.google.android.gms.cast.CastMediaControlIntent.categoryForCast(
                                        com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID,
                                    ),
                                )
                                .build()
                            val cb = object : androidx.mediarouter.media.MediaRouter.Callback() {
                                override fun onRouteAdded(router: androidx.mediarouter.media.MediaRouter, route: androidx.mediarouter.media.MediaRouter.RouteInfo) {
                                    if (route.matchesSelector(selector) && !route.isDefault && !route.isDefaultOrBluetooth()
                                        && route.name != "HDMI" && !route.name.contains("Built-in", ignoreCase = true)
                                    ) {
                                        castRoutes.add(route)
                                    }
                                }
                            }
                            router.addCallback(selector, cb, androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
                            dlnaDevices.value = DlnaDiscovery().discover()
                            kotlinx.coroutines.delay(3000)
                            router.removeCallback(cb)
                            discovering = false
                        }
                    }) { Text("Buscar de nuevo") }
                }
            },
            dismissButton = {
                TextButton(onClick = { tvOpen = false }) { Text("Cerrar") }
            },
        )
    }

    dlnaTarget?.let { dev ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Enviando a ${dev.friendlyName}", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = {
                        scope.launch {
                            DlnaController(okhttp3.OkHttpClient()).stop(dev)
                            dlnaTarget = null
                        }
                    }) { Text("Detener") }
                }
            }
        }
    }
}

/** "S2 E5" for a normal season, "E5" for specials. */
@Composable
private fun episodeLabel(episode: Episode): String =
    if (episode.season > 0) {
        stringResource(R.string.series_episode_label, episode.season, episode.episodeNumber)
    } else {
        stringResource(R.string.series_episode_number, episode.episodeNumber)
    }

@Composable
private fun NowNextCard(
    now: EpgProgram?,
    next: EpgProgram?,
    modifier: Modifier = Modifier,
) {
    val extra = LocalExtraColors.current
    Surface(
        // The same veil the control pill uses: two containers of the overlay
        // that do not look like each other read as a mistake.
        color = OVERLAY_PANEL_COLOR,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.border(1.dp, OVERLAY_PANEL_BORDER, RoundedCornerShape(24.dp)),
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
    canZap: Boolean,
    canPick: Boolean,
    isRecording: Boolean,
    mainControlFocus: FocusRequester,
    onRecord: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit,
    onAspectRatio: () -> Unit,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A single-item queue has nothing to skip to: the buttons would be dead.
        if (canZap) {
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = stringResource(R.string.player_previous_channel),
                )
            }
        }
        FilledIconButton(
            onClick = onPlayPause,
            modifier = Modifier
                .size(56.dp)
                .tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary)
                // The requester needs its own focus target: `composed`
                // (inside tvFocusable) breaks the chain lookup, and the
                // request is then silently dropped.
                .focusRequester(mainControlFocus)
                .focusable(),
        ) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(
                    if (playing) R.string.player_pause else R.string.player_play,
                ),
            )
        }
        if (canZap) {
            IconButton(
                onClick = onNext,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = stringResource(R.string.player_next_channel),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        if (canPick) {
            IconButton(
                onClick = onChannels,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    imageVector = Icons.Outlined.LiveTv,
                    contentDescription = stringResource(R.string.player_channel_list),
                )
            }
        }
        IconButton(
            onClick = onRecord,
            modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                contentDescription = stringResource(
                    if (isRecording) R.string.recording_stop else R.string.recording_start,
                ),
                tint = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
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
        IconButton(
            onClick = onInfo,
            modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.player_info),
            )
        }
    }
}

/**
 * What the stream is: the formats the player negotiated, not what the
 * provider claims.
 */
@Composable
private fun InfoPanel(
    info: StreamInfo,
    isLive: Boolean,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .padding(24.dp)
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.player_info),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                val unknown = stringResource(R.string.player_info_unknown)
                InfoRow(
                    label = stringResource(R.string.player_info_resolution),
                    value = info.resolutionLabel ?: unknown,
                )
                InfoRow(
                    label = stringResource(R.string.player_info_codec),
                    value = info.videoCodec ?: unknown,
                )
                InfoRow(
                    label = stringResource(R.string.player_info_bitrate),
                    value = when {
                        info.bitrate > 0 -> "%.2f Mbps".format(info.bitrate / 1_000_000.0)
                        info.videoBitrate > 0 -> "%.2f Mbps".format(info.videoBitrate / 1_000_000.0)
                        else -> unknown
                    },
                )
                InfoRow(
                    label = stringResource(R.string.player_info_channels),
                    value = info.audioChannels.takeIf { it > 0 }
                        ?.let { "$it (${channelLabel(it)})" } ?: unknown,
                )
                InfoRow(
                    label = stringResource(R.string.player_info_sample_rate),
                    value = info.audioSampleRate.takeIf { it > 0 }
                        ?.let { "$it Hz" } ?: unknown,
                )
                InfoRow(
                    label = stringResource(R.string.player_info_language),
                    value = info.audioLanguage?.takeIf { it.isNotBlank() } ?: unknown,
                )
                InfoRow(
                    label = stringResource(R.string.player_info_container),
                    value = info.container ?: unknown,
                )
                val refreshRate = rememberDisplayRefreshRate()
                InfoRow(
                    label = stringResource(R.string.player_info_frame_rate),
                    value = info.frameRate.takeIf { it > 0f }
                        ?.let { "%d fps".format(it.toInt()) } ?: unknown,
                )
                if (refreshRate > 0f) {
                    InfoRow(
                        label = stringResource(R.string.player_info_display),
                        value = "%d Hz".format(refreshRate.toInt()),
                    )
                }
                // A stream with fewer frames than the display refreshes cannot
                // look fluid on its own: the television has to interpolate.
                if (info.frameRate > 0f && refreshRate > 0f &&
                    refreshRate / info.frameRate >= 1.8f
                ) {
                    Text(
                        text = stringResource(
                            R.string.player_info_motion_hint,
                            info.frameRate.toInt(),
                            refreshRate.toInt(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (isLive) {
                    InfoRow(
                        label = stringResource(R.string.player_info_live),
                        value = stringResource(R.string.player_info_yes),
                    )
                }
            }
        }
    }
}

/**
 * The refresh rate of the display.
 *
 * It tells the viewer whether a stream with few frames per second can look
 * fluid: on a 50 Hz television a 25 fps stream judders unless the television
 * interpolates.
 */
@Composable
private fun rememberDisplayRefreshRate(): Float {
    val context = LocalContext.current
    return remember(context) {
        @Suppress("DEPRECATION")
        val display = (context as? Activity)?.windowManager?.defaultDisplay
        display?.refreshRate ?: 0f
    }
}

/** A label and its value, in a row. */
@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** The speaker layout a channel count describes. */
private fun channelLabel(channels: Int): String = when (channels) {
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> ""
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
 * Picker shown over the video, scrolled to the item being watched.
 *
 * It lists channels or episodes depending on what is playing, which is why it
 * takes plain [PickerEntry] values instead of streams or episodes.
 */
@Composable
private fun ChannelOverlay(
    entries: List<PickerEntry>,
    currentId: Long?,
    title: String,
    isTv: Boolean,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState()
    val currentItem = remember { FocusRequester() }
    val currentIndex = remember(entries, currentId) { entries.indexOfFirst { it.id == currentId } }

    // Keyed on the index alone: a fresh entries list on every recomposition
    // restarted this effect and scrolled the picker back to the current
    // channel on every key press, so the viewer could not browse down.
    LaunchedEffect(currentIndex) {
        if (currentIndex < 0) return@LaunchedEffect
        listState.scrollToItem((currentIndex - 2).coerceAtLeast(0))
        withFrameNanos { }
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == currentIndex } }
            .first { it }
        runCatching { currentItem.requestFocus() }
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
                        text = title,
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
                        items = entries,
                        key = { _, entry -> entry.id },
                    ) { index, entry ->
                        PickerRow(
                            entry = entry,
                            highlighted = entry.id == currentId,
                            onClick = { onSelect(entry.id) },
                            focusRequester = if (index == currentIndex) currentItem else null,
                        )
                    }
                }
            }
        }
    }
}

/** One row of the player picker, whatever it is listing. */
@Composable
private fun PickerRow(
    entry: PickerEntry,
    highlighted: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            // After tvFocusable: a requester placed before a `composed` modifier
            // cannot find its focus target.
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .clip(shape)
            .background(
                if (highlighted) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        ChannelLogo(url = entry.logoUrl, contentDescription = null, name = entry.title)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.subtitle != null) {
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * A seek bar over the buffered range of a live stream, so the viewer can rewind
 * within the back buffer (timeshift). Hidden when nothing is buffered yet.
 */
@Composable
private fun TimeshiftBar(
    position: Long,
    bufferedPosition: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (bufferedPosition <= 0L) return
    val max = bufferedPosition.coerceAtLeast(1L).toFloat()
    // While dragging, the thumb follows the finger: the position poll would
    // otherwise fight it and snap it back every 500 ms, and seeking on every
    // drag pixel hammers the player. The seek happens once, on release.
    var draggedValue by remember { mutableStateOf<Float?>(null) }
    Slider(
        value = draggedValue ?: position.coerceIn(0L, bufferedPosition).toFloat(),
        onValueChange = { draggedValue = it },
        onValueChangeFinished = {
            draggedValue?.let { onSeek(it.toLong()) }
            draggedValue = null
        },
        valueRange = 0f..max,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.White,
            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
        ),
        modifier = modifier,
    )
}

/** A row of the player picker: a channel or an episode, already formatted. */
private data class PickerEntry(
    val id: Long,
    val title: String,
    val subtitle: String?,
    val logoUrl: String?,
)

private fun com.iptvplayer.core.player.AspectRatioMode.labelRes(): Int = when (this) {
    com.iptvplayer.core.player.AspectRatioMode.Fit -> R.string.player_aspect_fit
    com.iptvplayer.core.player.AspectRatioMode.Stretch -> R.string.player_aspect_stretch
    com.iptvplayer.core.player.AspectRatioMode.Zoom -> R.string.player_aspect_zoom
}

/**
 * The veil of the panels of the overlay.
 *
 * A dark fill vanishes into the black gradient at the bottom of the screen, so
 * the panels carry a thin light edge that reads as a container over any frame.
 */
private val OVERLAY_PANEL_COLOR = Color.Black.copy(alpha = 0.55f)
private val OVERLAY_PANEL_BORDER = Color.White.copy(alpha = 0.16f)

/** The width of the seek bar, the measure that reads well from a sofa. */
private val TIMESHIFT_WIDTH = 520.dp

private const val CONTROLS_TIMEOUT_MS = 4_500L

/**
 * The television is read from across the room, so the overlay stays a little
 * longer than on a phone, but it still goes away on its own: the viewer wants
 * the video, not a permanent control bar.
 */
private const val CONTROLS_TIMEOUT_MS_TV = 6_000L
