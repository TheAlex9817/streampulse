@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.iptvplayer.feature.player

import com.iptvplayer.core.common.bestEffort
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.mediarouter.media.MediaRouteSelector
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import android.app.Activity
import android.view.Surface
import android.content.pm.ActivityInfo
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.graphics.toColorInt
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.iptvplayer.R as AppR
import com.iptvplayer.core.R
import com.iptvplayer.core.common.DisplayPreferences
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.common.findActivity
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.RadioStation
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.ImagePreset
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.cast.DlnaController
import com.iptvplayer.core.cast.DlnaDevice
import com.iptvplayer.core.cast.DlnaDiscovery
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.player.ExternalPlayer
import com.iptvplayer.core.player.ChannelNumberInput
import com.iptvplayer.core.player.radio.RadioDelayProcessor
import com.iptvplayer.core.player.timeshift.InstantReplay
import kotlin.math.roundToInt
import com.iptvplayer.core.player.StreamInfo
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.LiveBadge
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalExtraColors
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.core.ui.theme.MinimumTouchTarget
import com.iptvplayer.feature.live.ChannelLogo
import com.iptvplayer.feature.guide.SpoilerMode
import com.iptvplayer.feature.guide.SpoilerModeNotice
import com.iptvplayer.feature.guide.spoilerTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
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
    val activity = context as? Activity
    DisposableEffect(Unit) {
        val previous = activity?.requestedOrientation
        val previousBackground = activity?.window?.decorView?.background
        // MediaRouter (Chromecast) crashes when the window background is
        // translucent (#0), which enableEdgeToEdge() produces. Paint an
        // opaque background while the player is on screen so its dialogs
        // can be constructed.
        activity?.window?.decorView?.setBackgroundColor("#FF0A0D12".toColorInt())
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
                activity.window.decorView.background = previousBackground
            }
        }
    }
    // The screen is a view of the app-scoped session. Explicit user entry starts
    // playback; leaving through back stops it. Rotation/navigation never owns it.
    LaunchedEffect(Unit) { viewModel.start() }
    val stream by viewModel.stream.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val transport by viewModel.transport.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val sourceHistory by viewModel.sourceHistory.collectAsStateWithLifecycle()
    val aspectRatio by viewModel.aspectRatio.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val next by viewModel.next.collectAsStateWithLifecycle()
    val channels by viewModel.channelList.collectAsStateWithLifecycle()
    val recentChannels by viewModel.recentChannels.collectAsStateWithLifecycle()
    val episode by viewModel.episode.collectAsStateWithLifecycle()
    val episodeList by viewModel.episodeList.collectAsStateWithLifecycle()
    val seriesTitle by viewModel.seriesTitle.collectAsStateWithLifecycle()
    val subtitleScale by viewModel.subtitleScale.collectAsStateWithLifecycle()
    val subtitleColor by viewModel.subtitleColor.collectAsStateWithLifecycle()
    val subtitleEdge by viewModel.subtitleEdge.collectAsStateWithLifecycle()
    // Picks a local subtitle file for the stream that is playing.
    val subtitleLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.addSubtitle(uri) }
    val speed by viewModel.speed.collectAsStateWithLifecycle()
    val sleepMinutes by viewModel.sleepMinutes.collectAsStateWithLifecycle()
    val audioDelayMs by viewModel.audioDelayMs.collectAsStateWithLifecycle()
    val hardwareDecoding by viewModel.hardwareDecoding.collectAsStateWithLifecycle()
    val videoSharpening by viewModel.videoSharpening.collectAsStateWithLifecycle()
    val imagePreset by viewModel.imagePreset.collectAsStateWithLifecycle()
    val persistedBrightness by viewModel.screenBrightness.collectAsStateWithLifecycle()
    val forceDisplayMode by viewModel.forceDisplayMode.collectAsStateWithLifecycle()
    val radioSync by viewModel.radioSync.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    // Position and buffered position are leaf state: read on demand by gestures
    // and collected only inside the timeline composable, never at the root.
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var seekBuffered by remember { mutableStateOf(0L) }
    var volumePreview by remember { mutableStateOf<Float?>(null) }
    var volume by remember { mutableFloatStateOf(1f) }
    var brightnessPreview by remember { mutableStateOf<Float?>(null) }
    var brightness by remember { mutableFloatStateOf(1f) }
    // The drag is transient: leaving the player puts the window back on the
    // persisted option, System included.
    DisposableEffect(persistedBrightness) {
        onDispose {
            activity?.window?.let { window ->
                window.attributes = window.attributes.apply {
                    screenBrightness = DisplayPreferences.windowBrightness(persistedBrightness)
                }
            }
        }
    }
    val floating by viewModel.floating.collectAsStateWithLifecycle()
    val pickerQuery by viewModel.pickerQuery.collectAsStateWithLifecycle()
    val pickerResults by viewModel.pickerResults.collectAsStateWithLifecycle()
    val replay by viewModel.replay.collectAsStateWithLifecycle()
    val replayNotice by viewModel.replayNotice.collectAsStateWithLifecycle()
    // The window slides as the proxy publishes and evicts: this is the current
    // one, read from the active timeshift session only.
    val replayWindow = player?.replayWindow()
    val replayNoticeText = replayNotice?.let { reason ->
        stringResource(
            when (reason) {
                InstantReplay.Reason.Casting -> AppR.string.instant_replay_unavailable_casting
                InstantReplay.Reason.NoLocalBuffer -> AppR.string.instant_replay_unavailable_buffer
                InstantReplay.Reason.NotStarted -> AppR.string.instant_replay_unavailable_starting
                InstantReplay.Reason.UnknownPosition -> AppR.string.instant_replay_unavailable_position
                InstantReplay.Reason.InsufficientBuffer -> AppR.string.instant_replay_unavailable_short
                InstantReplay.Reason.Failed -> AppR.string.instant_replay_unavailable_failed
            },
        )
    }
    val radioError = radioSync.error

    LaunchedEffect(inPip) { viewModel.setFloatingPaused(inPip) }

    var floatingPickerOpen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var channelListOpen by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    // The radio panel is a layer of its own, like the channel list: it owns the
    // D-pad while it is open and Back closes it before anything else.
    var radioOpen by remember { mutableStateOf(false) }
    // Brief channel banner after a zap, like a television OSD.
    var zapOsd by remember { mutableStateOf(false) }
    // Digits typed on the remote, before they resolve to a channel.
    var channelDigits by remember { mutableStateOf("") }
    val arrowAction by viewModel.arrowAction.collectAsStateWithLifecycle()

    LaunchedEffect(channelDigits) {
        if (channelDigits.isEmpty()) return@LaunchedEffect
        delay(CHANNEL_NUMBER_TIMEOUT_MS)
        val target = ChannelNumberInput.resolve(channelDigits)
        channelDigits = ""
        if (target != null) {
            viewModel.findByNumber(target)?.let(viewModel::zapTo)
        }
    }

    LaunchedEffect(zapOsd, stream?.id) {
        if (zapOsd) {
            delay(ZAP_OSD_MS)
            zapOsd = false
        }
    }
    // An unavailable replay is said once and then clears itself, like the OSD.
    LaunchedEffect(replayNotice) {
        if (replayNotice != null) {
            delay(REPLAY_NOTICE_MS)
            viewModel.dismissReplayNotice()
        }
    }
    // A radio that could not play says why and clears itself after a moment.
    LaunchedEffect(radioError) {
        if (radioError != null) {
            delay(RADIO_ERROR_NOTICE_MS)
            viewModel.clearRadioError()
        }
    }
    LaunchedEffect(controlsVisible) {
        // The full overlay already shows the channel: no banner on top of it.
        if (controlsVisible) zapOsd = false
    }
    var interaction by remember { mutableIntStateOf(0) }

    val failed = transport.hasError
    val accountHint by viewModel.accountHint.collectAsStateWithLifecycle()
    val playing = transport.isPlaying
    val focusManager = LocalFocusManager.current
    val playerFocus = remember { FocusRequester() }
    // Focus entry point for the overlay: the D-pad lands here when the controls
    // appear, so the viewer never has to hunt for them.
    val mainControlFocus = remember { FocusRequester() }
    // Where the D-pad should land when a panel closes: the control that opened
    // it, or the play/pause button when no opener survives.
    val channelsFocus = remember { FocusRequester() }
    val infoFocus = remember { FocusRequester() }
    val optionsFocus = remember { FocusRequester() }

    // Using any control restarts the auto-hide countdown.
    val keepAlive: () -> Unit = { interaction++ }

    // The picker lists whatever the current queue is: channels while playing a
    // stream, episodes while watching a series. The list is rebuilt only when an
    // input changes, and the resource formats are resolved once instead of once
    // per row: a 5 000-channel playlist would otherwise re-hit the resources on
    // every recomposition, and this screen recomposes on every D-pad press.
    val episodesMode = episode != null || episodeList.isNotEmpty()
    val canZap = if (episodesMode) episodeList.size > 1 else channels.size > 1
    val canPick = if (episodesMode) episodeList.isNotEmpty() else channels.isNotEmpty()

    // The overlay fades out on its own while playing, so the video is not
    // covered by controls the viewer did not ask for. Every key press restarts
    // the countdown, so it never disappears while it is being navigated, and a
    // television gets a longer window because it is read from further away.
    val overlayVisible = !inPip && !failed && (controlsVisible || !playing) && !channelListOpen
    val menus = remember(overlayVisible) { PlayerMenus() }
    if (overlayVisible && playing && !channelListOpen && !infoOpen && !floatingPickerOpen && !radioOpen) {
        ControlsTimeout(menus, interaction) { controlsVisible = false }
    }

    // Focus returns to the video when the overlay goes away. The forward
    // direction is handled inside PlayerOverlay, which knows when its buttons
    // are actually attached.
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            focusManager.clearFocus(force = true)
            bestEffort { playerFocus.requestFocus() }
        }
    }

    // Return to the panel opener on TV, or play/pause when controls reappear.
    PlayerPanelFocusRestorer(
        isTv = isTv,
        channelListOpen = channelListOpen,
        infoOpen = infoOpen,
        radioOpen = radioOpen,
        overlayVisible = overlayVisible,
        mainControlFocus = mainControlFocus,
        channelsFocus = channelsFocus,
        infoFocus = infoFocus,
        optionsFocus = optionsFocus,
    )

    // The safe way to match the refresh rate (what Kodi does on start/stop):
    // pause video, change the mode, wait for the system to confirm it, resume.
    // Opt-in, because it blanks the screen for a moment on some TVs.
    var requestedMode by remember { mutableIntStateOf(0) }
    LaunchedEffect(stats.info.frameRate, forceDisplayMode) {
        if (!forceDisplayMode) return@LaunchedEffect
        val fps = stats.info.frameRate
        if (fps <= 0f) return@LaunchedEffect
        val host = context.findActivity() ?: return@LaunchedEffect
        @Suppress("DEPRECATION")
        val display = host.windowManager.defaultDisplay
        val current = display.mode
        val modes = display.supportedModes.map {
            com.iptvplayer.core.common.DisplayMode(
                id = it.modeId,
                width = it.physicalWidth,
                height = it.physicalHeight,
                refreshRate = it.refreshRate,
            )
        }
        val best = com.iptvplayer.core.common.DisplayModeSelector
            .best(fps, current.physicalWidth, current.physicalHeight, modes) ?: return@LaunchedEffect
        if (best.id == requestedMode || best.id == host.window.attributes.preferredDisplayModeId) {
            return@LaunchedEffect
        }
        requestedMode = best.id
        val wasPlaying = transport.isPlaying
        if (wasPlaying) viewModel.pause()
        com.iptvplayer.core.common.switchDisplayMode(host, best.id)
        // Let the panel settle before the first frame goes back.
        kotlinx.coroutines.delay(400)
        if (wasPlaying) viewModel.play()
    }
    DisposableEffect(Unit) {
        onDispose {
            context.findActivity()?.let { host ->
                host.window.attributes = host.window.attributes.apply { preferredDisplayModeId = 0 }
            }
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

    // Leaving the player is an explicit user action: it stops the session and
    // releases its player before popping the route.
    val leavePlayer: () -> Unit = {
        viewModel.stop()
        onBack()
    }
    // Back peels one layer at a time: the channel list, then the overlay, and
    // only then the player. Leaving the app straight from the overlay is the
    // one-way door a remote makes very easy to fall into.
    BackHandler {
        when {
            // The replay window is the newest layer: Back dismisses it first.
            replay != null -> viewModel.closeReplay()
            radioOpen -> radioOpen = false
            infoOpen -> infoOpen = false
            channelListOpen -> channelListOpen = false
            controlsVisible -> controlsVisible = false
            else -> leavePlayer()
        }
    }

    // Custom remote. The mappings come from the shared settings through this
    // screen's own view model; nothing here changes when every button is left
    // on its default.
    val remoteMappings by viewModel.remoteButtons.collectAsStateWithLifecycle()
    val remoteKeyHandler = remember { RemoteKeyHandler() }
    LaunchedEffect(remoteMappings) { remoteKeyHandler.mappings = remoteMappings }
    // Remapping is a live-TV feature: VOD and episodes keep their keys.
    val liveKeys = stream?.kind == StreamKind.LIVE

    val runRemoteAction: (RemoteAction) -> Boolean = action@{ action ->
        when (action) {
            RemoteAction.Default -> false
            RemoteAction.NextChannel -> { if (!controlsVisible) zapOsd = true; viewModel.next(); true }
            RemoteAction.PreviousChannel -> { if (!controlsVisible) zapOsd = true; viewModel.previous(); true }
            RemoteAction.SeekForward -> { viewModel.seekBy(SEEK_STEP_MS); true }
            RemoteAction.SeekBackward -> { viewModel.seekBy(-SEEK_STEP_MS); true }
            RemoteAction.PlayPause -> { viewModel.togglePlayPause(); true }
            RemoteAction.ToggleControls -> { controlsVisible = !controlsVisible; true }
            RemoteAction.OpenChannelList -> { channelListOpen = !channelListOpen; true }
            RemoteAction.ToggleInfo -> { infoOpen = !infoOpen; true }
        }
    }

    // One press of a key, without the held-repeat behaviour: the custom remote
    // replays it when a mapped button leaves a gesture on its default.
    val runDefaultPress: (Key) -> Boolean = press@{ key ->
        when (key) {
            Key.MediaPlayPause -> { viewModel.togglePlayPause(); true }
            Key.MediaPlay -> { viewModel.play(); true }
            Key.MediaPause -> { viewModel.pause(); true }
            Key.MediaNext, Key.ChannelUp -> { if (!controlsVisible) zapOsd = true; viewModel.next(); true }
            Key.MediaPrevious, Key.ChannelDown -> { if (!controlsVisible) zapOsd = true; viewModel.previous(); true }
            // With the controls on screen the arrows belong to the focus
            // system, so the D-pad walks the buttons.
            Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> {
                if (controlsVisible) {
                    false
                } else {
                    val backwards = key == Key.DirectionUp || key == Key.DirectionLeft
                    when (arrowAction) {
                        com.iptvplayer.core.data.prefs.ArrowAction.Zap -> {
                            zapOsd = true
                            if (backwards) viewModel.previous() else viewModel.next()
                        }
                        com.iptvplayer.core.data.prefs.ArrowAction.Seek -> {
                            viewModel.seekBy(if (backwards) -SEEK_STEP_MS else SEEK_STEP_MS)
                        }
                    }
                    true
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

    // The scheduler owns one timer per button and gesture type, so presses do
    // not inherit or cancel each other's timers. It runs on the composition's
    // scope, so leaving the player cancels everything.
    val remoteScope = rememberCoroutineScope()
    val remoteScheduler = remember { RemoteKeyScheduler(remoteKeyHandler, remoteScope) }
    SideEffect {
        remoteScheduler.onAction = { action ->
            runRemoteAction(action)
            Unit
        }
        remoteScheduler.onDefault = { button ->
            runDefaultPress(button.defaultKey())
            Unit
        }
    }
    // A menu (or a failed playback) takes the keys over: drop anything still
    // pending so no action lands late, behind the new screen.
    LaunchedEffect(channelListOpen, infoOpen, radioOpen, failed) {
        if (channelListOpen || infoOpen || radioOpen || failed) remoteScheduler.reset()
    }
    DisposableEffect(Unit) { onDispose { remoteScheduler.reset() } }

    val handleKey: (KeyEvent) -> Boolean = handler@{ event ->
        // The tail of a press already started: resolve it even if a menu opened
        // meanwhile, so the handler never keeps a stuck press. Repeats of an
        // unmapped key are not ours.
        if (event.type == KeyEventType.KeyUp) {
            val button = remoteButtonOf(event.key) ?: return@handler false
            // A menu owns the keys now: drop the pending press instead of
            // letting it resolve behind the new screen.
            if (channelListOpen || infoOpen || radioOpen) {
                remoteScheduler.reset()
                return@handler false
            }
            return@handler remoteScheduler.onKeyUp(button)
        }
        if (event.type != KeyEventType.KeyDown) return@handler false
        // A failed playback puts a dialog on top: the D-pad belongs to its
        // buttons, not to the OSD behind it. Back still falls through.
        if (failed && !inPip && event.key != Key.Back) return@handler false
        keepAlive()
        // Digits feed the channel-number OSD unless a dialog owns the input.
        if (!channelListOpen && !infoOpen && !radioOpen) {
            digitOf(event)?.let { digit ->
                channelDigits = ChannelNumberInput.append(channelDigits, digit)
                return@handler true
            }
        }
        // A live key with a custom mapping: the mapping owns the press. A menu
        // keeps the D-pad, and Back, digits and the system keys never get here.
        if (liveKeys) {
            val button = remoteButtonOf(event.key)
            if (button != null && remoteMappingApplies(button, controlsVisible, channelListOpen || infoOpen || radioOpen)) {
                if (remoteScheduler.onKeyDown(button)) return@handler true
            }
        }
        // The channel list owns the D-pad while it is open: arrows must move
        // between channels, not zap.
        if (channelListOpen || infoOpen) {
            when (event.key) {
                Key.MediaNext, Key.ChannelUp -> { viewModel.next(); true }
                Key.MediaPrevious, Key.ChannelDown -> { viewModel.previous(); true }
                else -> false
            }
        } else {
            runDefaultPress(event.key)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocus)
            // An open picker or info panel owns the D-pad: the surface behind
            // it must not be reachable, or focus escapes to an invisible layer.
            .focusProperties { canFocus = !channelListOpen && !infoOpen && !radioOpen }
            // The video surface holds the focus while the overlay is hidden, so
            // that OK brings the controls back. It is not focused while they
            // are on screen: the overlay asks for the focus itself.
            .focusable()
            .onPreviewKeyEvent(handleKey)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    // On a phone a double tap is the standard play/pause; on a
                    // TV there is no touch, and keeping onTap immediate matters
                    // more than the gesture.
                    onDoubleTap = if (isTv) null else { _ -> viewModel.togglePlayPause() },
                )
            }
            // Swipe sideways to seek inside the buffer. A vertical swipe on the
            // right half changes the volume; on the left half it changes the
            // screen brightness for as long as the player is open.
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        // Nothing buffered: there is no range to seek in.
                        val buffered = viewModel.bufferedPosition.value
                        seekBuffered = buffered
                        seekPreview = viewModel.position.value.takeIf { buffered > 0 }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val current = seekPreview ?: return@detectHorizontalDragGestures
                        val deltaMs = (dragAmount / density * SEEK_MS_PER_DP).toLong()
                        val buffered = viewModel.bufferedPosition.value
                        seekBuffered = buffered
                        seekPreview = (current + deltaMs)
                            .coerceIn(0L, buffered.coerceAtLeast(0L))
                    },
                    onDragEnd = {
                        seekPreview?.let(viewModel::seekTo)
                        seekPreview = null
                    },
                    onDragCancel = { seekPreview = null },
                )
            }
            .pointerInput(Unit) {
                // One detector, two halves: the side the drag starts on picks
                // the control, and it keeps it until the finger lifts.
                var onBrightness = false
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        onBrightness = offset.x < size.width / 2f
                        if (onBrightness) {
                            brightness = DisplayPreferences.playerBrightnessAfterDrag(
                                start = activity?.window?.attributes?.screenBrightness ?: -1f,
                                dragFraction = 0f,
                            )
                            brightnessPreview = brightness
                        } else {
                            volumePreview = volume
                        }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        if (onBrightness) {
                            brightness = DisplayPreferences.playerBrightnessAfterDrag(brightness, dragAmount / size.height)
                            brightnessPreview = brightness
                            activity?.window?.let { window ->
                                window.attributes = window.attributes.apply {
                                    screenBrightness = brightness
                                }
                            }
                        } else {
                            volume = (volume - dragAmount / size.height).coerceIn(0f, 1f)
                            volumePreview = volume
                            viewModel.setVolume(volume)
                        }
                    },
                    onDragEnd = {
                        volumePreview = null
                        brightnessPreview = null
                    },
                    onDragCancel = {
                        volumePreview = null
                        brightnessPreview = null
                    },
                )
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
                    // Assigning the player restarts the surface pipeline, so it
                    // only happens when the session hands over a new player.
                    val target = player?.activePlayer
                    if (view.player !== target) view.player = target
                    view.resizeMode = aspectRatio.resizeMode
                    // Subtitle style follows the viewer's size choice; the
                    // embedded style is kept for colours and fonts.
                    view.subtitleView?.apply {
                        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f * subtitleScale)
                        val edgeType = when (subtitleEdge) {
                            com.iptvplayer.core.common.SubtitleEdge.Outline ->
                                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE
                            com.iptvplayer.core.common.SubtitleEdge.Shadow ->
                                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
                            com.iptvplayer.core.common.SubtitleEdge.None ->
                                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE
                        }
                        setStyle(
                            androidx.media3.ui.CaptionStyleCompat(
                                subtitleColor.argb.toInt(),
                                android.graphics.Color.argb(150, 0, 0, 0),
                                android.graphics.Color.TRANSPARENT,
                                edgeType,
                                android.graphics.Color.BLACK,
                                null,
                            ),
                        )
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

        if (transport.isBusy && !failed && !inPip) {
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

        // The radio badge stays while the controls fade: the viewer must always
        // see that the commentary is on and how far it is delayed.
        if (radioSync.enabled && !inPip) {
            RadioSyncHud(
                station = radioSync.station,
                delayMs = radioSync.delayMs,
                waitingForPicture = radioSync.waitingForPicture,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 24.dp, top = 80.dp),
            )
        }
        if (radioError != null && !inPip && !radioOpen) {
            RadioSyncErrorNotice(
                message = radioError,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 24.dp, top = 80.dp),
            )
        }

        PlayerOverlayLayer(
            visible = overlayVisible,
            focusEnabled = !channelListOpen && !infoOpen && !radioOpen,
        ) {
            val streamQuality = remember(stats.info) {
                val info = stats.info
                listOfNotNull(
                    info.resolutionLabel?.takeIf { it.isNotBlank() },
                    info.videoCodec?.takeIf { it.isNotBlank() },
                    (info.bitrate.takeIf { it > 0 } ?: info.videoBitrate.toLong())
                        .takeIf { it > 0 }
                        // Locale.US: the telemetry uses a dot, like the rest of
                        // the mono labels; a comma reads as a typo on a TV.
                        ?.let { "%.1f Mbps".format(java.util.Locale.US, it / 1_000_000.0) },
                ).joinToString(" · ").ifBlank { null }
            }
            PlayerOverlay(
                menus = menus,
                stream = stream,
                episode = episode,
                seriesTitle = seriesTitle,
                streamQuality = streamQuality,
                now = now,
                next = next,
                playing = playing,
                aspectRatio = aspectRatio,
                canZap = canZap,
                canPick = canPick,
                isRecording = isRecording,
                onRecord = viewModel::toggleRecording,
                audioTracks = tracks.audioTracks,
                textTracks = tracks.textTracks,
                onSelectAudio = viewModel::selectAudioTrack,
                onSelectText = viewModel::selectTextTrack,
                onAddSubtitle = {
                    subtitleLauncher.launch(
                        arrayOf("application/x-subrip", "text/*", "application/octet-stream"),
                    )
                },
                speed = speed,
                sleepMinutes = sleepMinutes,
                onSpeed = viewModel::setSpeed,
                onSleep = viewModel::setSleepTimer,
                audioDelayMs = audioDelayMs,
                hardwareDecoding = hardwareDecoding,
                onAudioDelay = viewModel::setAudioDelay,
                onHardwareDecoding = viewModel::setHardwareDecoding,
                videoSharpening = videoSharpening,
                onVideoSharpening = viewModel::setVideoSharpening,
                imagePreset = imagePreset,
                onImagePreset = viewModel::setImagePreset,
                positionFlow = viewModel.position,
                bufferedPositionFlow = viewModel.bufferedPosition,
                onSeek = viewModel::seekTo,
                isLive = transport.isLive,
                seekable = transport.seekable,
                timeshiftEdgeMs = stats.timeshiftEdgeMs,
                onGoLive = viewModel::goLive,
                mainControlFocus = mainControlFocus,
                channelsFocus = channelsFocus,
                infoFocus = infoFocus,
                optionsFocus = optionsFocus,
                requestInitialFocus = false,
                onBack = leavePlayer,
                onPrevious = { keepAlive(); viewModel.previous() },
                onPlayPause = { keepAlive(); viewModel.togglePlayPause() },
                onNext = { keepAlive(); viewModel.next() },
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
                radioSummary = radioSync.station?.let { station ->
                    stringResource(
                        R.string.player_radio_summary,
                        station.name,
                        radioDelayLabel(radioSync.delayMs),
                    )
                },
                onRadio = {
                    keepAlive()
                    radioOpen = true
                },
                replayWindow = replayWindow,
                casting = stats.isCasting,
                onReplay = viewModel::replay,
                replayNotice = replayNoticeText,
            )
        }

        // The muted replay window. It sits above the overlay so it stays
        // visible while the controls fade, and it is hidden in PiP where only
        // the main player is shown.
        replay?.let { slot ->
            if (!inPip) {
                InstantReplayWindow(
                    seconds = slot.seconds,
                    player = slot.player.activePlayer,
                    positionFlow = slot.position,
                    startMs = slot.startMs,
                    endMs = slot.endMs,
                    onClose = viewModel::closeReplay,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(top = 80.dp, end = 16.dp)
                        .fillMaxWidth(if (isTv) 0.38f else 0.55f)
                        .widthIn(max = 420.dp),
                )
            }
        }

        if (channelDigits.isNotEmpty()) {
            ChannelNumberOsd(
                number = channelDigits,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 24.dp),
            )
        }

        AnimatedVisibility(
            visible = zapOsd && !inPip && !failed,
            enter = fadeIn(animationSpec = androidx.compose.animation.core.tween(150)) +
                androidx.compose.animation.slideInVertically(
                    animationSpec = androidx.compose.animation.core.tween(200),
                ) { -it / 3 },
            exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(300)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 16.dp, end = 16.dp, top = 24.dp),
        ) {
            ZapOsd(stream = stream, now = now, next = next)
        }

        if (failed && !inPip) {
            PlayerErrorOverlay(
                message = transport.status.let { status ->
                    (status as? com.iptvplayer.core.player.PlaybackStatus.Failed)?.message.orEmpty()
                },
                hint = accountHint,
                offline = !com.iptvplayer.core.common.Connectivity.isOnline(context),
                onRetry = viewModel::retry,
                onNextSource = viewModel::retryNextSource,
                onBack = leavePlayer,
            )
        }

        if (infoOpen && !inPip) {
            InfoPanel(
                info = stats.info,
                isLive = transport.isLive,
                decoderName = stats.decoderName,
                droppedFrames = stats.droppedFrames,
                sourceHistory = sourceHistory,
                onDismiss = { infoOpen = false },
            )
        }

        if (channelListOpen && !inPip) {
            val liveStream = stream
            if (!episodesMode && liveStream != null && liveStream.kind == StreamKind.LIVE) {
                PlayerLiveGuide(
                    channels = channels,
                    recentChannels = recentChannels,
                    currentId = liveStream.id,
                    isTv = isTv,
                    onSelect = { selectedId ->
                        // Resolve against the permitted live playlist, not the
                        // category-filtered rows: a recent channel from another
                        // category must still be selectable, while hidden or
                        // locked channels stay rejected by the session.
                        viewModel.zapToChannel(selectedId)
                        channelListOpen = false
                    },
                    onDismiss = { channelListOpen = false },
                    loadProgramme = viewModel::guideNowNext,
                )
            } else {
                // VOD and episodes keep the existing picker. Build its rows only
                // while it is open: mapping a 20k list on every recomposition is
                // wasted work.
                val channelNumberFormat = stringResource(R.string.player_channel_number)
                val seasonFormat = stringResource(R.string.series_episode_label)
                val episodeNumberFormat = stringResource(R.string.series_episode_number)
                val pickerEntries = remember(
                    episodesMode,
                    channels,
                    episodeList,
                    channelNumberFormat,
                    seasonFormat,
                    episodeNumberFormat,
                ) {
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
                                subtitle = null,
                                logoUrl = channel.effectiveLogoUrl,
                                number = channel.channelNumber,
                            )
                        }
                    }
                }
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

        if (radioOpen && !inPip) {
            // The catalog is only read while the picker is open: the player
            // itself never needs it.
            val radioStationsViewModel: PlayerRadioStationsViewModel = hiltViewModel()
            val radioStations by radioStationsViewModel.stations.collectAsStateWithLifecycle()
            RadioSyncDialog(
                stations = radioStations,
                activeStation = radioSync.station,
                delayMs = radioSync.delayMs,
                waitingForPicture = radioSync.waitingForPicture,
                error = radioError,
                onStart = viewModel::startRadio,
                onStop = viewModel::stopRadio,
                onDelay = viewModel::setRadioDelay,
                onDismiss = { radioOpen = false },
            )
        }

        if (seekPreview != null || volumePreview != null || brightnessPreview != null) {
            GestureHud(
                seekPreview = seekPreview,
                volumePreview = volumePreview,
                brightnessPreview = brightnessPreview,
                bufferedPosition = seekBuffered,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
internal fun ControlsTimeout(menus: PlayerMenus, interaction: Int, onTimeout: () -> Unit) {
    if (menus.open) return
    val isTv = LocalIsTv.current
    LaunchedEffect(interaction, isTv) {
        delay(if (isTv) CONTROLS_TIMEOUT_MS_TV else CONTROLS_TIMEOUT_MS)
        onTimeout()
    }
}

internal class PlayerMenus {
    val cast = mutableStateOf(false)
    val overflow = mutableStateOf(false)
    val tracks = mutableStateOf(false)
    val options = mutableStateOf(false)
    val open get() = cast.value || overflow.value || tracks.value || options.value
}

/**
 * Restores TV focus after a player panel closes. Tracks which panel was open
 * and sends focus back to its originating control; falls back to the main
 * control when that request cannot be honoured.
 */
@Composable
internal fun PlayerPanelFocusRestorer(
    isTv: Boolean,
    channelListOpen: Boolean,
    infoOpen: Boolean,
    radioOpen: Boolean,
    overlayVisible: Boolean,
    mainControlFocus: FocusRequester,
    channelsFocus: FocusRequester,
    infoFocus: FocusRequester,
    optionsFocus: FocusRequester,
) {
    var opener by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(isTv, overlayVisible, channelListOpen, infoOpen, radioOpen) {
        if (!isTv) return@LaunchedEffect
        when {
            channelListOpen -> opener = channelsFocus
            infoOpen -> opener = infoFocus
            radioOpen -> opener = optionsFocus
            else -> {
                val target = opener ?: mainControlFocus
                opener = null
                if (!overlayVisible) return@LaunchedEffect
                withFrameNanos { }
                var restored = false
                bestEffort {
                    restored = target.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter)
                }
                if (!restored && target !== mainControlFocus) {
                    bestEffort { mainControlFocus.requestFocus() }
                }
            }
        }
    }
}

/**
 * The player controls layer. An open panel owns the D-pad, so the controls
 * behind it must stop being focus targets: otherwise directional focus
 * search can leave the panel for a control hidden under the scrim.
 */
@Composable
internal fun PlayerOverlayLayer(
    visible: Boolean,
    focusEnabled: Boolean,
    content: @Composable androidx.compose.animation.AnimatedVisibilityScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Only attach the modifier when the layer is blocked: a parent
            // focusProperties would otherwise override a child's own canFocus
            // (for example a disabled control that must stay unreachable).
            .then(
                if (focusEnabled) {
                    Modifier
                } else {
                    Modifier.focusProperties { canFocus = false }
                },
            ),
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = androidx.compose.animation.core.tween(180)) +
                androidx.compose.animation.slideInVertically(
                    animationSpec = androidx.compose.animation.core.tween(220),
                ) { it / 12 },
            exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(120)),
            content = content,
        )
    }
}

@Composable
internal fun PlayerOverlay(
    menus: PlayerMenus,
    stream: Stream?,
    episode: Episode?,
    seriesTitle: String?,
    /** "1080p · HEVC · 4.3 Mbps", measured by the player, or null before it reports. */
    streamQuality: String?,
    now: EpgProgram?,
    next: EpgProgram?,
    playing: Boolean,
    aspectRatio: com.iptvplayer.core.player.AspectRatioMode,
    canZap: Boolean,
    canPick: Boolean,
    isRecording: Boolean,
    onRecord: () -> Unit,
    audioTracks: List<com.iptvplayer.core.player.TrackChoice>,
    textTracks: List<com.iptvplayer.core.player.TrackChoice>,
    onSelectAudio: (com.iptvplayer.core.player.TrackChoice) -> Unit,
    onSelectText: (com.iptvplayer.core.player.TrackChoice?) -> Unit,
    onAddSubtitle: () -> Unit,
    speed: Float,
    sleepMinutes: Int?,
    onSpeed: (Float) -> Unit,
    onSleep: (Int?) -> Unit,
    audioDelayMs: Int,
    hardwareDecoding: Boolean,
    onAudioDelay: (Int) -> Unit,
    onHardwareDecoding: (Boolean) -> Unit,
    videoSharpening: Boolean,
    onVideoSharpening: (Boolean) -> Unit,
    positionFlow: StateFlow<Long>,
    bufferedPositionFlow: StateFlow<Long>,
    onSeek: (Long) -> Unit,
    isLive: Boolean,
    seekable: Boolean,
    timeshiftEdgeMs: Long,
    onGoLive: () -> Unit,
    mainControlFocus: FocusRequester,
    channelsFocus: FocusRequester = FocusRequester(),
    infoFocus: FocusRequester = FocusRequester(),
    optionsFocus: FocusRequester = FocusRequester(),
    requestInitialFocus: Boolean = true,
    onBack: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit,
    onAspectRatio: () -> Unit,
    onInfo: () -> Unit,
    onEnterPip: () -> Unit,
    onAddFloating: () -> Unit,
    replayWindow: InstantReplay.Window?,
    casting: Boolean,
    onReplay: (Int) -> Unit,
    replayNotice: String?,
    imagePreset: ImagePreset = ImagePreset.Standard,
    onImagePreset: (ImagePreset) -> Unit = {},
    /** "Cope · 1.5 s" while radio sync is on, null when it is off. */
    radioSummary: String? = null,
    onRadio: () -> Unit = {},
) {
    // The overlay asks for focus itself: a request from the parent can land
    // before the button is attached, and it would be dropped silently. The focus
    // lands on play/pause, the control a viewer reaches for first; starting on
    // "back" would make a stray OK leave the player.
    //
    // Only on a television: with no pointer, the D-pad needs somewhere to start.
    // On a phone the finger picks the button, and that focus grew the control and
    // named it under the dock for no reason.
    val isTv = LocalIsTv.current
    LaunchedEffect(mainControlFocus, isTv, requestInitialFocus) {
        if (!isTv || !requestInitialFocus) return@LaunchedEffect
        withFrameNanos { }
        bestEffort { mainControlFocus.requestFocus() }
    }

    // Send to TV: one button, one dialog, both Chromecast and DLNA.
    var tvOpen by menus.cast
    var discovering by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val castRoutes = remember { mutableStateListOf<androidx.mediarouter.media.MediaRouter.RouteInfo>() }
    val dlnaDevices = remember { mutableStateOf<List<DlnaDevice>>(emptyList()) }
    var dlnaTarget by remember { mutableStateOf<DlnaDevice?>(null) }
    var moreOpen by menus.overflow
    // Phones cannot hold every action as its own icon: the secondary ones move
    // into one menu. A television keeps them visible, one D-pad press away.
    val compact = !LocalIsTv.current

    // One discovery pass shared by the Cast button and the dialog's retry.
    suspend fun discoverTargets() {
        val router = androidx.mediarouter.media.MediaRouter.getInstance(context)
        val selector = androidx.mediarouter.media.MediaRouteSelector.Builder()
            .addControlCategory(
                com.google.android.gms.cast.CastMediaControlIntent.categoryForCast(
                    com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID,
                ),
            )
            .build()
        val callback = object : androidx.mediarouter.media.MediaRouter.Callback() {
            override fun onRouteAdded(
                router: androidx.mediarouter.media.MediaRouter,
                route: androidx.mediarouter.media.MediaRouter.RouteInfo,
            ) {
                if (route.isUsableCastRoute(selector)) {
                    castRoutes.add(route)
                }
            }
        }
        router.addCallback(
            selector,
            callback,
            androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY,
        )
        try {
            dlnaDevices.value = DlnaDiscovery().discover()
            kotlinx.coroutines.delay(3000)
        } finally {
            // Also on cancellation: a callback left registered keeps writing
            // into a composition that no longer exists.
            router.removeCallback(callback)
        }
        discovering = false
    }

    // The scrim is the tonal surface of the app, not pure black: the controls
    // belong to the same palette as the shell they came from. The middle stays
    // open so the picture remains cinematic behind the chrome.
    val scrim = Brush.verticalGradient(
        0f to MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.84f),
        0.28f to Color.Transparent,
        0.72f to Color.Transparent,
        1f to MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.93f),
    )
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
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
            IconPill(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.action_back),
                onClick = onBack,
            )
            Spacer(Modifier.width(AppSpacing.Sm))
            when {
                stream != null && (stream.kind != StreamKind.LIVE || episode == null) -> {
                    Box(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .clip(AppRadius.PillShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    AppRadius.PillShape,
                                )
                                .padding(horizontal = AppSpacing.Md, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChannelLogo(
                                url = stream.effectiveLogoUrl,
                                contentDescription = null,
                                size = 32.dp,
                                name = stream.displayName,
                            )
                            Spacer(Modifier.width(AppSpacing.Sm))
                            Column {
                                Text(
                                    text = stream.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (stream.kind == StreamKind.LIVE) {
                                    stream.channelNumber?.let {
                                        MonoLabel(text = stringResource(R.string.player_channel_number, it))
                                    }
                                } else {
                                    MonoLabel(text = streamQuality.orEmpty())
                                }
                            }
                        }
                    }
                }

                episode != null -> Box(modifier = Modifier.weight(1f)) {
                    Column {
                        seriesTitle?.let { name ->
                            Text(
                                text = name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        MonoLabel(text = "${episodeLabel(episode)}  ·  ${episode.title}")
                    }
                }

                else -> Spacer(Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                if (stream != null) {
                    // Escape hatch for a codec the built-in player cannot read.
                    if (!compact) {
                        IconPill(
                            icon = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = stringResource(R.string.external_player_open),
                            onClick = {
                                stream.let {
                                    ExternalPlayer.open(context, it.streamUrl, it.displayName)
                                }
                            },
                        )
                    }
                    // Send to TV: one button opens one dialog with both
                    // Chromecast routes and DLNA devices.
                    IconPill(
                        icon = Icons.Outlined.Cast,
                        contentDescription = stringResource(R.string.cast_send_to_tv),
                        onClick = {
                            tvOpen = true
                            discovering = true
                            castRoutes.clear()
                            dlnaDevices.value = emptyList()
                            scope.launch { discoverTargets() }
                        },
                    )
                    if (!compact) {
                        IconPill(
                            icon = Icons.Outlined.PictureInPictureAlt,
                            contentDescription = stringResource(R.string.player_floating),
                            onClick = onAddFloating,
                        )
                    }
                }
            }
            if (compact) {
                Box {
                    IconPill(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.player_more),
                        onClick = { moreOpen = true },
                    )
                    DropdownMenu(
                        expanded = moreOpen,
                        onDismissRequest = { moreOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.external_player_open)) },
                            onClick = {
                                moreOpen = false
                                stream?.let { ExternalPlayer.open(context, it.streamUrl, it.displayName) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.player_floating)) },
                            onClick = {
                                moreOpen = false
                                onAddFloating()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        R.string.player_aspect_ratio,
                                        stringResource(aspectRatio.labelRes()),
                                    ),
                                )
                            },
                            onClick = {
                                moreOpen = false
                                onAspectRatio()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.player_info)) },
                            onClick = {
                                moreOpen = false
                                onInfo()
                            },
                        )
                    }
                }
            }
            if (!LocalIsTv.current) {
                IconPill(
                    icon = Icons.Outlined.PictureInPicture,
                    contentDescription = stringResource(R.string.player_pip),
                    onClick = onEnterPip,
                )
            }
        }

        Spacer(Modifier.weight(1f))

        // On a television the information and the seek bar keep a fixed measure
        // and sit in the middle of the screen; on a phone they take the whole
        // width.
        val wide = LocalWindowWidth.current.isExpanded
        val measure = Modifier
            .align(Alignment.CenterHorizontally)
            .then(if (wide) Modifier.width(TIMESHIFT_WIDTH) else Modifier.fillMaxWidth())

        // Programme information only means something while watching a channel.
        // This subtree alone collects the 500 ms position tick.
        if (stream != null && stream.kind == StreamKind.LIVE) {
            LiveTimeline(
                now = now,
                next = next,
                isLive = isLive,
                seekable = seekable,
                timeshiftEdgeMs = timeshiftEdgeMs,
                streamQuality = streamQuality,
                onGoLive = onGoLive,
                onSeek = onSeek,
                positionFlow = positionFlow,
                bufferedPositionFlow = bufferedPositionFlow,
                replayWindow = replayWindow,
                casting = casting,
                onReplay = onReplay,
                replayNotice = replayNotice,
                modifier = measure,
            )
            Spacer(Modifier.height(AppSpacing.Md))
        }

        // The transport dock: one translucent bar shaped like the shell pill, so
        // the player looks built by the same hand as the rest of the app.
        val dockShape = AppRadius.PillShape
        Surface(
            color = LocalExtraColors.current.hud,
            shape = dockShape,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, dockShape),
        ) {
            PlayerControls(
                menus = menus,
                playing = playing,
                aspectRatioLabel = stringResource(aspectRatio.labelRes()),
                canZap = canZap,
                canPick = canPick,
                isRecording = isRecording,
                mainControlFocus = mainControlFocus,
                channelsFocus = channelsFocus,
                infoFocus = infoFocus,
                optionsFocus = optionsFocus,
                onRecord = onRecord,
                audioTracks = audioTracks,
                textTracks = textTracks,
                onSelectAudio = onSelectAudio,
                onSelectText = onSelectText,
                onAddSubtitle = onAddSubtitle,
                speed = speed,
                sleepMinutes = sleepMinutes,
                onSpeed = onSpeed,
                onSleep = onSleep,
                audioDelayMs = audioDelayMs,
                hardwareDecoding = hardwareDecoding,
                onAudioDelay = onAudioDelay,
                onHardwareDecoding = onHardwareDecoding,
                videoSharpening = videoSharpening,
                onVideoSharpening = onVideoSharpening,
                imagePreset = imagePreset,
                onImagePreset = onImagePreset,
                radioSummary = radioSummary,
                onRadio = onRadio,
                showRadio = stream?.kind == StreamKind.LIVE && episode == null,
                onPrevious = onPrevious,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onChannels = onChannels,
                onAspectRatio = onAspectRatio,
                onInfo = onInfo,
                compact = compact,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
    }

    if (tvOpen) {
        AlertDialog(
            onDismissRequest = { tvOpen = false },
            title = { Text(stringResource(R.string.cast_send_to_tv)) },
            text = {
                if (discovering) {
                    Text(stringResource(R.string.cast_searching))
                } else if (castRoutes.isEmpty() && dlnaDevices.value.isEmpty()) {
                    Text(stringResource(R.string.cast_none_found))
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
                                // Non-null: the guard above only passes when the stream exists.
                                val title = stream.name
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
                        scope.launch { discoverTargets() }
                    }) { Text(stringResource(R.string.cast_search_again)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { tvOpen = false }) { Text(stringResource(R.string.action_close)) }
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
                    Text(stringResource(R.string.cast_sending_to, dev.friendlyName), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = {
                        scope.launch {
                            DlnaController(okhttp3.OkHttpClient()).stop(dev)
                            dlnaTarget = null
                        }
                    }) { Text(stringResource(R.string.cast_stop)) }
                }
            }
        }
    }
}

/**
 * A route worth offering as a cast target: it matches the Cast selector, is not
 * the default or the Bluetooth route, and is not the television's own HDMI input.
 */
@androidx.annotation.VisibleForTesting
@android.annotation.SuppressLint("RestrictedApi")
private fun androidx.mediarouter.media.MediaRouter.RouteInfo.isUsableCastRoute(
    selector: androidx.mediarouter.media.MediaRouteSelector,
): Boolean = matchesSelector(selector) && !isDefault && !isDefaultOrBluetooth() &&
    name != "HDMI" && !name.contains("Built-in", ignoreCase = true)

/** "S2 E5" for a normal season, "E5" for specials. */
@Composable
private fun episodeLabel(episode: Episode): String =
    if (episode.season > 0) {
        stringResource(R.string.series_episode_label, episode.season, episode.episodeNumber)
    } else {
        stringResource(R.string.series_episode_number, episode.episodeNumber)
    }

/**
 * The programme panel of the design: what is on air, when it ends, what comes
 * next and the measured picture quality, in one translucent panel over the
 * video. Timeshift controls live in their own bar below it.
 */
@Composable
private fun ProgrammePanel(
    now: EpgProgram?,
    next: EpgProgram?,
    streamQuality: String?,
    modifier: Modifier = Modifier,
) {
    val extra = LocalExtraColors.current
    val shape = RoundedCornerShape(AppRadius.Xl)
    Surface(
        color = extra.hud,
        shape = shape,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = AppSpacing.Md, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (now != null) {
                    LiveBadge(label = stringResource(R.string.live_on_air))
                    Spacer(Modifier.width(AppSpacing.Sm))
                }
                Text(
                    text = now?.let { spoilerTitle(it.title) }
                        ?: stringResource(R.string.player_no_guide),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { SpoilerMode.toggle() },
                    modifier = Modifier.tvFocusable(
                        CircleShape,
                        borderColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        imageVector = if (SpoilerMode.enabled) {
                            Icons.Outlined.VisibilityOff
                        } else {
                            Icons.Outlined.Visibility
                        },
                        contentDescription = stringResource(
                            if (SpoilerMode.enabled) {
                                AppR.string.spoiler_mode_disable
                            } else {
                                AppR.string.spoiler_mode_enable
                            },
                        ),
                        tint = if (SpoilerMode.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            if (now != null || streamQuality != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (now != null) {
                        // One fact per slot: times and time left. The number is
                        // what is left of the programme, not its total length.
                        MonoLabel(
                            text = "${TimeFormat.range(now.startUtc, now.endUtc)}  ·  " +
                                stringResource(
                                    R.string.player_remaining,
                                    TimeFormat.duration(System.currentTimeMillis(), now.endUtc),
                                ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (streamQuality != null) {
                        if (now != null) Spacer(Modifier.width(AppSpacing.Sm))
                        MonoLabel(text = streamQuality, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            // Its own line: sharing the row with the times left "Next …" on a
            // 960 dp television, which says nothing at all.
            next?.let { upcoming ->
                val nextTitle = spoilerTitle(upcoming.title)
                MonoLabel(
                    text = stringResource(
                        R.string.player_next_programme,
                        TimeFormat.time(upcoming.startUtc),
                        nextTitle,
                    ),
                )
            }
            if (now != null) {
                val progress = now.progressAt(System.currentTimeMillis())
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(AppRadius.PillShape)
                        .semantics {
                            progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                        },
                )
            }
            SpoilerModeNotice()
        }
    }
}

@Composable
private fun PlayerControls(
    menus: PlayerMenus,
    playing: Boolean,
    aspectRatioLabel: String,
    canZap: Boolean,
    canPick: Boolean,
    isRecording: Boolean,
    mainControlFocus: FocusRequester,
    channelsFocus: FocusRequester = FocusRequester(),
    infoFocus: FocusRequester = FocusRequester(),
    optionsFocus: FocusRequester = FocusRequester(),
    onRecord: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit,
    onAspectRatio: () -> Unit,
    onInfo: () -> Unit,
    audioTracks: List<com.iptvplayer.core.player.TrackChoice>,
    textTracks: List<com.iptvplayer.core.player.TrackChoice>,
    onSelectAudio: (com.iptvplayer.core.player.TrackChoice) -> Unit,
    onSelectText: (com.iptvplayer.core.player.TrackChoice?) -> Unit,
    onAddSubtitle: () -> Unit,
    speed: Float,
    sleepMinutes: Int?,
    onSpeed: (Float) -> Unit,
    onSleep: (Int?) -> Unit,
    audioDelayMs: Int,
    hardwareDecoding: Boolean,
    onAudioDelay: (Int) -> Unit,
    onHardwareDecoding: (Boolean) -> Unit,
    videoSharpening: Boolean,
    onVideoSharpening: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    imagePreset: ImagePreset = ImagePreset.Standard,
    onImagePreset: (ImagePreset) -> Unit = {},
    /** "Cope · 1.5 s" while radio sync is on, null when it is off. */
    radioSummary: String? = null,
    onRadio: () -> Unit = {},
    showRadio: Boolean = false,
) {
    var tracksOpen by menus.tracks
    var optionsOpen by menus.options
    var focusedLabel by remember { mutableStateOf<String?>(null) }
    // A TV viewer cannot hover, so the focused control names itself under the
    // pill. A phone has the icon under the thumb and the name is noise: it stays
    // off there, and `compact` is what the rest of this file already uses to mean
    // "not a television".
    val labelFor: (String) -> Modifier = { text ->
        if (compact) {
            Modifier
        } else {
            Modifier.onFocusChanged { state ->
                when {
                    state.isFocused -> focusedLabel = text
                    focusedLabel == text -> focusedLabel = null
                }
            }
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        // A single-item queue has nothing to skip to: the buttons would be dead.
        if (canZap) {
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_previous_channel))),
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
                .then(labelFor(stringResource(if (playing) R.string.player_pause else R.string.player_play)))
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
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_next_channel))),
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = stringResource(R.string.player_next_channel),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // Transport and actions are different jobs: a hairline keeps them
        // apart without adding another container.
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)),
        )
        Spacer(Modifier.width(8.dp))
        if (canPick) {
            IconButton(
                onClick = onChannels,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_channel_list))).focusRequester(channelsFocus),
            ) {
                Icon(
                    imageVector = Icons.Outlined.LiveTv,
                    contentDescription = stringResource(R.string.player_channel_list),
                )
            }
        }
        IconButton(
            onClick = onRecord,
            modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_record))),
        ) {
            Icon(
                imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                contentDescription = stringResource(
                    if (isRecording) R.string.recording_stop else R.string.recording_start,
                ),
                tint = if (isRecording) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.tertiary
                },
            )
        }
        // The stream's own tracks, not a guess: the list is what the decoder
        // negotiated.
        run {
            Box {
                IconButton(
                    onClick = { tracksOpen = true },
                    modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_tracks))),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Subtitles,
                        contentDescription = stringResource(R.string.player_tracks),
                    )
                }
                DropdownMenu(expanded = tracksOpen, onDismissRequest = { tracksOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.player_add_subtitle)) },
                        onClick = {
                            tracksOpen = false
                            onAddSubtitle()
                        },
                    )
                    if (audioTracks.size > 1) {
                        Text(
                            text = stringResource(R.string.player_audio_tracks),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        audioTracks.forEach { track ->
                            DropdownMenuItem(
                                text = { Text(track.display) },
                                onClick = {
                                    tracksOpen = false
                                    onSelectAudio(track)
                                },
                            )
                        }
                    }
                    if (textTracks.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.player_subtitles),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.player_subtitles_off)) },
                            onClick = {
                                tracksOpen = false
                                onSelectText(null)
                            },
                        )
                        textTracks.forEach { track ->
                            DropdownMenuItem(
                                text = { Text(track.display) },
                                onClick = {
                                    tracksOpen = false
                                    onSelectText(track)
                                },
                            )
                        }
                    }
                }
            }
        }
        Box {
            IconButton(
                onClick = { optionsOpen = true },
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_speed))).focusRequester(optionsFocus),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Speed,
                    contentDescription = stringResource(R.string.player_speed),
                )
            }
            DropdownMenu(expanded = optionsOpen, onDismissRequest = { optionsOpen = false }) {
                // First: the menu is longer than a television screen, and radio
                // is the control a sports viewer reaches for.
                if (showRadio) {
                    Text(
                        text = stringResource(R.string.player_radio),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    DropdownMenuItem(
                        text = {
                            Text(radioSummary ?: stringResource(R.string.player_radio_sync))
                        },
                        onClick = {
                            optionsOpen = false
                            onRadio()
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.player_speed),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                SPEEDS.forEach { value ->
                    DropdownMenuItem(
                        text = { Text((if (value == speed) "• " else "") + "${value}×") },
                        onClick = {
                            optionsOpen = false
                            onSpeed(value)
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.player_sleep_timer),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                DropdownMenuItem(
                    text = { Text((if (sleepMinutes == null) "• " else "") + stringResource(R.string.player_sleep_off)) },
                    onClick = {
                        optionsOpen = false
                        onSleep(null)
                    },
                )
                SLEEP_MINUTES.forEach { minutes ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                (if (minutes == sleepMinutes) "• " else "") +
                                    stringResource(R.string.player_sleep_minutes, minutes),
                            )
                        },
                        onClick = {
                            optionsOpen = false
                            onSleep(minutes)
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.player_audio_delay),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                AUDIO_DELAYS.forEach { ms ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                (if (ms == audioDelayMs) "• " else "") +
                                    if (ms == 0) stringResource(R.string.settings_audio_delay_off) else "$ms ms",
                            )
                        },
                        onClick = {
                            optionsOpen = false
                            onAudioDelay(ms)
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.player_decoder),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (hardwareDecoding) "• " else "") +
                                stringResource(R.string.player_decoder_hardware),
                        )
                    },
                    onClick = {
                        optionsOpen = false
                        onHardwareDecoding(true)
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (!hardwareDecoding) "• " else "") +
                                stringResource(R.string.player_decoder_software),
                        )
                    },
                    onClick = {
                        optionsOpen = false
                        onHardwareDecoding(false)
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (videoSharpening) "• " else "") +
                                stringResource(R.string.player_sharpening),
                        )
                    },
                    onClick = {
                        optionsOpen = false
                        onVideoSharpening(!videoSharpening)
                    },
                )
                DropdownMenuItem(
                    text = { Text("Image preset: ${imagePreset.name}") },
                    onClick = {
                        optionsOpen = false
                        val next = ImagePreset.entries[
                            (imagePreset.ordinal + 1) % ImagePreset.entries.size
                        ]
                        onImagePreset(next)
                    },
                )
            }
        }
        // On a phone these live in the header's overflow menu.
        if (!compact) {
            IconButton(
                onClick = onAspectRatio,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_aspect_ratio_short))),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AspectRatio,
                    contentDescription = stringResource(R.string.player_aspect_ratio, aspectRatioLabel),
                )
            }
            IconButton(
                onClick = onInfo,
                modifier = Modifier.tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary).then(labelFor(stringResource(R.string.player_info))).focusRequester(infoFocus),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.player_info),
                )
            }
        }
        }
        if (!compact) focusedLabel?.let { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                // Fixed height: the pill must not jump when the label appears.
                modifier = Modifier
                    .padding(top = 6.dp)
                    .height(16.dp),
            )
        }
    }
}

/**
 * What the stream is: the formats the player negotiated, not what the
 * provider claims.
 */
@Composable
internal fun InfoPanel(
    info: StreamInfo,
    isLive: Boolean,
    decoderName: String?,
    droppedFrames: Int,
    sourceHistory: List<SourceHistoryEntry> = emptyList(),
    onDismiss: () -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 48.dp.roundToPx() }
    val isTv = LocalIsTv.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.player_info)) },
        confirmButton = {
            val closeFocus = remember { FocusRequester() }
            LaunchedEffect(isTv) {
                if (isTv) {
                    withFrameNanos { }
                    bestEffort { closeFocus.requestFocus() }
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .tvFocusable(AppRadius.PillShape, borderColor = MaterialTheme.colorScheme.primary)
                    .focusRequester(closeFocus)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val delta = when (event.key) {
                            Key.DirectionUp -> -step
                            Key.DirectionDown -> step
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                onDismiss()
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        scope.launch { scroll.scrollTo((scroll.value + delta).coerceIn(0, scroll.maxValue)) }
                        true
                    }
                    .focusable(enabled = isTv),
            ) {
                Text(stringResource(R.string.action_close))
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                        info.bitrate > 0 -> "%.2f Mbps".format(java.util.Locale.US, info.bitrate / 1_000_000.0)
                        info.videoBitrate > 0 -> "%.2f Mbps".format(java.util.Locale.US, info.videoBitrate / 1_000_000.0)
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
                InfoRow(
                    label = stringResource(R.string.player_info_decoder),
                    value = decoderName ?: unknown,
                )
                InfoRow(
                    label = stringResource(R.string.player_info_dropped),
                    value = droppedFrames.toString(),
                )
                InfoRow(
                    label = stringResource(R.string.player_info_hdr),
                    value = info.hdr ?: com.iptvplayer.core.player.HdrFormat.SDR,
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
                if (isLive && sourceHistory.isNotEmpty()) {
                    SourceHistorySection(entries = sourceHistory)
                }
            }
        },
    )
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
    hint: String?,
    offline: Boolean,
    onRetry: () -> Unit,
    onNextSource: () -> Unit,
    onBack: () -> Unit,
) {
    val text = if (offline) {
        stringResource(R.string.player_no_network_body)
    } else {
        message.ifBlank { stringResource(R.string.state_error) }
    }
    // The D-pad must land here, or a remote user is stuck on a dead screen.
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(offline) {
        withFrameNanos { }
        bestEffort { retryFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.7f))
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(AppRadius.Xxl),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(AppSpacing.Lg),
        ) {
            Column(modifier = Modifier.padding(AppSpacing.Lg)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                ) {
                    Icon(
                        imageVector = if (offline) Icons.Outlined.WifiOff else Icons.Outlined.Warning,
                        contentDescription = null,
                        tint = if (offline) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    Text(
                        text = if (offline) {
                            stringResource(R.string.player_no_network_title)
                        } else {
                            stringResource(R.string.player_error_title)
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = AppSpacing.Sm),
                )
                if (hint != null && !offline) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = AppSpacing.Sm),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = AppSpacing.Lg),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                ) {
                    PillButton(
                        label = stringResource(R.string.action_retry),
                        icon = Icons.Outlined.Refresh,
                        tone = PillTone.Primary,
                        focusRequester = retryFocus,
                        onClick = onRetry,
                    )
                    // Another source only helps when the network is there.
                    if (!offline) {
                        PillButton(
                            label = stringResource(R.string.player_other_source),
                            icon = Icons.Outlined.SwapHoriz,
                            onClick = onNextSource,
                        )
                    }
                    PillButton(
                        label = stringResource(R.string.action_back),
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        onClick = onBack,
                    )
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
internal fun ChannelOverlay(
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
        bestEffort { currentItem.requestFocus() }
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
                        text = stringResource(R.string.player_picker_count, title, entries.size),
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
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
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
        if (highlighted) {
            Text(
                text = stringResource(R.string.player_now),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        entry.number?.let { number ->
            Spacer(Modifier.width(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** The digits typed on the remote, big enough to read from a sofa. */
@Composable
private fun ChannelNumberOsd(number: String, modifier: Modifier = Modifier) {
    Surface(
        color = OVERLAY_PANEL_COLOR,
        shape = OVERLAY_PANEL_SHAPE,
        modifier = modifier.border(1.dp, OVERLAY_PANEL_BORDER, OVERLAY_PANEL_SHAPE),
    ) {
        Text(
            text = number,
            style = MaterialTheme.typography.displaySmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 10.dp),
        )
    }
}

/** The digit a key press represents, from the main or the numeric keypad. */
private fun digitOf(event: KeyEvent): Int? {
    val code = event.nativeKeyEvent.keyCode
    return when (code) {
        in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 ->
            code - android.view.KeyEvent.KEYCODE_0

        in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 ->
            code - android.view.KeyEvent.KEYCODE_NUMPAD_0

        else -> null
    }
}

/** The compact channel banner a television shows after a zap. */
@Composable
internal fun ZapOsd(
    stream: Stream?,
    now: EpgProgram?,
    next: EpgProgram? = null,
    modifier: Modifier = Modifier,
) {
    if (stream == null) return
    Surface(
        color = OVERLAY_PANEL_COLOR,
        shape = OVERLAY_PANEL_SHAPE,
        modifier = modifier.border(1.dp, OVERLAY_PANEL_BORDER, OVERLAY_PANEL_SHAPE),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            ChannelLogo(
                url = stream.effectiveLogoUrl,
                contentDescription = null,
                size = 36.dp,
                name = stream.displayName,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.widthIn(max = 250.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    (stream.manualNumber ?: stream.channelNumber)?.let { number ->
                        Surface(
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.player_channel_number, number),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = stream.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(2.dp))
                if (now != null) {
                    val nowTitle = spoilerTitle(now.title)
                    Text(
                        text = "$nowTitle  ·  ${TimeFormat.range(now.startUtc, now.endUtc)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    val progress = now.progressAt(System.currentTimeMillis())
                    LinearProgressIndicator(
                        progress = { progress },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.18f),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(AppRadius.PillShape)
                            .semantics {
                                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                            },
                    )
                } else {
                    Text(
                        text = stringResource(R.string.player_no_guide),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                next?.let { upcoming ->
                    Spacer(Modifier.height(2.dp))
                    val nextTitle = spoilerTitle(upcoming.title)
                    Text(
                        text = stringResource(
                            R.string.player_next_programme,
                            TimeFormat.time(upcoming.startUtc),
                            nextTitle,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Feedback for a drag gesture: the seek target inside the buffer, the new
 * volume, or the new screen brightness. It disappears as soon as the finger
 * lifts.
 */
@Composable
private fun GestureHud(
    seekPreview: Long?,
    volumePreview: Float?,
    brightnessPreview: Float?,
    bufferedPosition: Long,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = OVERLAY_PANEL_COLOR,
        shape = OVERLAY_PANEL_SHAPE,
        modifier = modifier.border(1.dp, OVERLAY_PANEL_BORDER, OVERLAY_PANEL_SHAPE),
    ) {
        val text = when {
            seekPreview != null -> "${TimeFormat.clock(seekPreview)} / ${TimeFormat.clock(bufferedPosition)}"
            volumePreview != null -> stringResource(
                R.string.player_volume_percent,
                (volumePreview * 100).roundToInt(),
            )
            brightnessPreview != null ->
                "${stringResource(R.string.settings_brightness)} ${(brightnessPreview * 100).roundToInt()}%"
            else -> ""
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

/**
 * Leaf consumer of the position flows: only the programme panel and the
 * timeshift bar recompose on each 500 ms tick instead of the whole player.
 */
@Composable
private fun LiveTimeline(
    now: EpgProgram?,
    next: EpgProgram?,
    isLive: Boolean,
    seekable: Boolean,
    timeshiftEdgeMs: Long,
    streamQuality: String?,
    onGoLive: () -> Unit,
    onSeek: (Long) -> Unit,
    positionFlow: StateFlow<Long>,
    bufferedPositionFlow: StateFlow<Long>,
    replayWindow: InstantReplay.Window?,
    casting: Boolean,
    onReplay: (Int) -> Unit,
    replayNotice: String?,
    modifier: Modifier = Modifier,
) {
    val position by positionFlow.collectAsStateWithLifecycle()
    val bufferedPosition by bufferedPositionFlow.collectAsStateWithLifecycle()
    ProgrammePanel(
        now = now,
        next = next,
        streamQuality = streamQuality,
        modifier = modifier,
    )
    // No DVR window, no scrub bar: a live MPEG-TS stream cannot be
    // moved in time, and a bar that snaps back is a lie.
    if (seekable) {
        Spacer(Modifier.height(AppSpacing.Sm))
        TimeshiftBar(
            position = position,
            bufferedPosition = bufferedPosition,
            behindMs = if (bufferedPosition > 0L && timeshiftEdgeMs > 0) {
                (timeshiftEdgeMs - position).coerceAtLeast(0L)
            } else {
                null
            },
            isLive = isLive,
            behind = isLive && bufferedPosition > 0L && bufferedPosition - position > LIVE_EDGE_MS,
            onGoLive = onGoLive,
            onSeek = onSeek,
            replayWindow = replayWindow,
            casting = casting,
            onReplay = onReplay,
            replayNotice = replayNotice,
            modifier = modifier,
        )
    }
}

/**
 * Timeshift controls in their own translucent bar below the programme panel,
 * distinct from the programme information and from the transport dock.
 */
@Composable
private fun TimeshiftBar(
    position: Long,
    bufferedPosition: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** How far the picture is from the newest second kept locally; null without a ring. */
    behindMs: Long? = null,
    isLive: Boolean = true,
    behind: Boolean = false,
    onGoLive: () -> Unit = {},
    replayWindow: InstantReplay.Window? = null,
    casting: Boolean = false,
    onReplay: (Int) -> Unit = {},
    replayNotice: String? = null,
) {
    if (bufferedPosition <= 0L && !isLive) return
    val max = bufferedPosition.coerceAtLeast(1L).toFloat()
    // While dragging, the thumb follows the finger: the position poll would
    // otherwise fight it and snap it back every 500 ms, and seeking on every
    // drag pixel hammers the player. The seek happens once, on release.
    var draggedValue by remember { mutableStateOf<Float?>(null) }
    // The state-based slider works in 0..1 and the label keeps the real time.
    val sliderState = remember { SliderState(value = 0f, steps = 0, trackRange = 0f..1f) }
    sliderState.value =
        ((draggedValue ?: position.coerceIn(0L, bufferedPosition).toFloat()) / max)
            .coerceIn(0f, 1f)
    val shape = RoundedCornerShape(AppRadius.Xl)
    val extra = LocalExtraColors.current
    Surface(
        color = extra.hud,
        shape = shape,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (bufferedPosition > 0L) {
                    Slider(
                        state = sliderState,
                        onValueChange = { fraction -> draggedValue = fraction * max },
                        onValueChangeFinished = {
                            draggedValue?.let { onSeek(it.toLong()) }
                            draggedValue = null
                        },
                        // The design's scrub bar: emerald for what has played, a tonal
                        // track for what is buffered.
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (behindMs != null) {
                    // The "-02:14" of the design: how far the picture is from the
                    // newest second this device has already received.
                    Spacer(Modifier.width(AppSpacing.Md))
                    MonoLabel(
                        text = "-" + TimeFormat.clock(behindMs),
                        color = if (behindMs < 10_000) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                    )
                }
                if (isLive) {
                    Spacer(Modifier.width(AppSpacing.Md))
                    ReplayPill(
                        label = stringResource(AppR.string.instant_replay_15),
                        enabled = InstantReplay.canReplay(
                            replayWindow,
                            position,
                            InstantReplay.SHORT_SECONDS,
                            casting,
                        ),
                        onClick = { onReplay(InstantReplay.SHORT_SECONDS) },
                    )
                    Spacer(Modifier.width(AppSpacing.Xs))
                    ReplayPill(
                        label = stringResource(AppR.string.instant_replay_30),
                        enabled = InstantReplay.canReplay(
                            replayWindow,
                            position,
                            InstantReplay.LONG_SECONDS,
                            casting,
                        ),
                        onClick = { onReplay(InstantReplay.LONG_SECONDS) },
                    )
                    Spacer(Modifier.width(AppSpacing.Md))
                    PillButton(
                        label = stringResource(R.string.player_go_live),
                        tone = if (behind) PillTone.Primary else PillTone.Tonal,
                        onClick = onGoLive,
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            // Why a replay did not start, said once under the controls.
            if (replayNotice != null) {
                MonoLabel(
                    text = replayNotice,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Xs),
                )
            }
        }
    }
}

/** One instant-replay length; disabled while the local ring cannot cover it. */
@Composable
private fun ReplayPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    PillButton(
        label = label,
        enabled = enabled,
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

/** "1.5 s": the radio delay as the viewer reads it, always one decimal. */
internal fun radioDelayLabel(ms: Int): String =
    "%.1f s".format(java.util.Locale.US, ms / 1000f)

/**
 * The radio badge over the video: on, which station, how delayed.
 *
 * It stays while the controls fade, so the viewer always knows the commentary
 * is the audio they hear and how far behind the picture it is.
 */
@Composable
internal fun RadioSyncHud(
    station: RadioStation?,
    delayMs: Int,
    waitingForPicture: Boolean,
    modifier: Modifier = Modifier,
) {
    if (station == null) return
    Surface(
        color = OVERLAY_PANEL_COLOR,
        shape = OVERLAY_PANEL_SHAPE,
        modifier = modifier.border(1.dp, OVERLAY_PANEL_BORDER, OVERLAY_PANEL_SHAPE),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Radio,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(AppSpacing.Sm))
            Text(
                text = station.name,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(AppSpacing.Sm))
            MonoLabel(text = radioDelayLabel(delayMs), color = MaterialTheme.colorScheme.primary)
            if (waitingForPicture) {
                Spacer(Modifier.width(AppSpacing.Sm))
                MonoLabel(
                    text = stringResource(R.string.player_radio_paused),
                    color = Color.White.copy(alpha = 0.62f),
                )
            }
        }
    }
}

/**
 * The radio error badge over the video: why a station could not play.
 * It uses the HUD's corner so the message is read where the radio would be.
 */
@Composable
internal fun RadioSyncErrorNotice(message: String, modifier: Modifier = Modifier) {
    Surface(
        color = OVERLAY_PANEL_COLOR,
        shape = OVERLAY_PANEL_SHAPE,
        modifier = modifier.border(
            1.dp,
            MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
            OVERLAY_PANEL_SHAPE,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(AppSpacing.Sm))
            Text(
                text = message,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Radio sync over the video: the station catalog and the manual delay.
 *
 * It follows the player picker: a side panel on a television, full screen on a
 * phone. Every row and control is a 48 dp target, and the list takes the focus
 * first so a remote lands on a station instead of hunting for it.
 */
@Composable
internal fun RadioSyncDialog(
    stations: List<RadioStation>,
    activeStation: RadioStation?,
    delayMs: Int,
    waitingForPicture: Boolean,
    error: String? = null,
    onStart: (RadioStation) -> Unit,
    onStop: () -> Unit,
    onDelay: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val listState = rememberLazyListState()
    // Captured once per catalog: starting a station updates the active one,
    // and the list must not jump back to it on every click.
    val initialIndex = remember(stations) {
        stations.indexOfFirst { it.id == activeStation?.id }.coerceAtLeast(0)
    }
    val initialFocus = remember { FocusRequester() }

    LaunchedEffect(stations) {
        if (stations.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(initialIndex)
        withFrameNanos { }
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == initialIndex } }
            .first { it }
        bestEffort { initialFocus.requestFocus() }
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
                .align(if (isTv) Alignment.CenterEnd else Alignment.Center)
                .then(
                    if (isTv) {
                        Modifier.fillMaxHeight().width(420.dp)
                    } else {
                        Modifier.fillMaxSize()
                    },
                ),
        ) {
            Column(modifier = Modifier.fillMaxHeight().padding(vertical = 12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.player_radio_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
                Text(
                    text = stringResource(R.string.player_radio_stations),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                if (stations.isEmpty()) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            text = stringResource(R.string.player_radio_empty),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.player_radio_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = AppSpacing.Xs),
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = 4.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        itemsIndexed(items = stations, key = { _, station -> station.id }) { index, station ->
                            RadioStationRow(
                                station = station,
                                selected = station.id == activeStation?.id,
                                onClick = { onStart(station) },
                                focusRequester = if (index == initialIndex) initialFocus else null,
                            )
                        }
                    }
                }
                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.player_radio_delay),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (waitingForPicture) {
                        Spacer(Modifier.width(AppSpacing.Sm))
                        MonoLabel(
                            text = stringResource(R.string.player_radio_paused),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { onDelay(delayMs - RadioDelayProcessor.DELAY_STEP_MS) },
                        enabled = activeStation != null && delayMs > 0,
                        modifier = Modifier.size(MinimumTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = stringResource(R.string.player_radio_decrease),
                        )
                    }
                    Text(
                        text = radioDelayLabel(delayMs),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 64.dp),
                    )
                    IconButton(
                        onClick = { onDelay(delayMs + RadioDelayProcessor.DELAY_STEP_MS) },
                        enabled = activeStation != null && delayMs < RadioDelayProcessor.MAX_DELAY_MS,
                        modifier = Modifier.size(MinimumTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.player_radio_increase),
                        )
                    }
                }
                if (activeStation != null) {
                    TextButton(
                        onClick = onStop,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .heightIn(min = MinimumTouchTarget),
                    ) {
                        Text(stringResource(R.string.player_radio_stop))
                    }
                }
            }
        }
    }
}

/** One station of the radio picker: a 48 dp focusable row, active one marked. */
@Composable
private fun RadioStationRow(
    station: RadioStation,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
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
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
            )
            .clickable(onClick = onClick)
            .heightIn(min = MinimumTouchTarget)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = station.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Text(
                text = stringResource(R.string.player_radio_now),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** A row of the player picker: a channel or an episode, already formatted. */
internal data class PickerEntry(
    val id: Long,
    val title: String,
    val subtitle: String?,
    val logoUrl: String?,
    /** Channel number, shown as a trailing badge. */
    val number: Int? = null,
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
private val OVERLAY_PANEL_COLOR = Color(0xFF10141A).copy(alpha = 0.88f)
private val OVERLAY_PANEL_BORDER = Color(0xFF3C4A42)

/** One radius for every floating panel of the overlay. */
private val OVERLAY_PANEL_SHAPE = RoundedCornerShape(AppRadius.Xxl)

/** The width of the seek bar, the measure that reads well from a sofa. */
private val TIMESHIFT_WIDTH = 520.dp

/** How far from the edge counts as "watching behind the live signal". */
private const val LIVE_EDGE_MS = 10_000L

/** How many milliseconds of playback one dp of a horizontal swipe seeks. */
private const val SEEK_MS_PER_DP = 200f

/** How long the zap banner stays on screen. */
private const val ZAP_OSD_MS = 2_500L

/** How long an unavailable-replay notice stays under the controls. */
private const val REPLAY_NOTICE_MS = 3_000L

/** How long a radio failure notice stays on screen. */
private const val RADIO_ERROR_NOTICE_MS = 6_000L

/** How long typed digits wait before resolving to a channel. */
private const val CHANNEL_NUMBER_TIMEOUT_MS = 1_500L

/** How far one arrow press seeks when the arrows are set to Seek. */
private const val SEEK_STEP_MS = 30_000L

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)
private val AUDIO_DELAYS = listOf(0, 200, 500, 1000)

private const val CONTROLS_TIMEOUT_MS = 4_500L

/**
 * The television is read from across the room, so the overlay stays a little
 * longer than on a phone, but it still goes away on its own: the viewer wants
 * the video, not a permanent control bar.
 */
private const val CONTROLS_TIMEOUT_MS_TV = 6_000L
