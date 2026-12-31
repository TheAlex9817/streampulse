@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.iptvplayer.feature.multiview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.iptvplayer.R as AppR
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.ui.components.chipFocusColor
import com.iptvplayer.core.ui.components.AppPill
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.LiveBadge
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.modifier.minTouchTarget
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalExtraColors
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.core.ui.theme.monoStyle
import com.iptvplayer.feature.live.ChannelLogo
import com.iptvplayer.feature.live.ChannelPickerDialog

/**
 * A mosaic of live channels with a user-chosen layout and channel per tile.
 *
 * Audio follows the focused tile; the others decode muted. Android PiP is a
 * single window per app, so PiP narrows the mosaic to the focused tile and
 * pauses the rest.
 */
@Composable
fun MultiviewScreen(
    onFullscreen: (Stream) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MultiviewViewModel = hiltViewModel(),
) {
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val budgetLimited by viewModel.budgetLimited.collectAsStateWithLifecycle()
    val maxPanes by viewModel.maxPanes.collectAsStateWithLifecycle()
    val providerLimited by viewModel.providerLimited.collectAsStateWithLifecycle()
    val slots by viewModel.slots.collectAsStateWithLifecycle()
    val active by viewModel.active.collectAsStateWithLifecycle()
    val audioPin by viewModel.audioPin.collectAsStateWithLifecycle()
    val timingOffsets by viewModel.timingOffsets.collectAsStateWithLifecycle()
    val selectionDropped by viewModel.selectionDropped.collectAsStateWithLifecycle()
    val inPip = LocalIsInPip.current

    var pickerOpen by remember { mutableStateOf(false) }
    var pickerTarget by remember { mutableStateOf<Int?>(null) }
    var swapSource by remember { mutableStateOf<Int?>(null) }
    // Edge-to-edge mosaic: no gutters, no rounded corners, no header. UP brings
    // the bar back, which is the way out without leaving the screen.
    var seamless by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(inPip) { viewModel.setPipMode(inPip) }
    LaunchedEffect(Unit) {
        viewModel.restoreAfterHandoff()
        viewModel.resumeAll()
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.pauseAll() }
    }
    // ON_STOP must not leave the mosaic decoding in the background, and coming
    // back resumes only the panes that were playing. In PiP the window is still
    // visible, so its single pane keeps playing and the pause is skipped.
    val lifecycleOwner = LocalLifecycleOwner.current
    val pipNow by rememberUpdatedState(inPip)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (!pipNow) viewModel.pauseAll()
                Lifecycle.Event.ON_START -> if (!pipNow) viewModel.resumeAll()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (inPip) {
            slots.getOrNull(active)?.let { slot ->
                PlayerTile(
                    slot = slot,
                    isActive = true,
                    inPip = true,
                    seamless = false,
                    isSwapSource = false,
                    onSwap = {},
                    onRemove = {},
                    onReplace = {},
                    onFullscreen = {},
                    onActivate = {},
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top bar: how many signals are running, and the grid presets as
                // one pill so the switcher reads as a single control.
                if (!seamless) Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (LocalIsTv.current) 48.dp else 12.dp,
                            vertical = 12.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconPill(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        onClick = onBack,
                    )
                    Spacer(Modifier.width(AppSpacing.Md))
                    Column {
                        Text(
                            text = stringResource(R.string.multiview_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                        )
                        MonoLabel(
                            text = stringResource(R.string.multiview_signals, slots.size),
                            color = Color.White.copy(alpha = 0.7f),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // Eleven presets do not fit 960 dp: the switcher scrolls
                    // instead of wrapping a label onto two lines, and it takes
                    // only the room the actions leave so they stay reachable.
                    AppPill(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        MultiviewLayout.entries.forEach { option ->
                            LayoutPill(
                                label = option.label,
                                selected = option == layout,
                                onClick = {
                                    swapSource = null
                                    viewModel.setLayout(option)
                                },
                            )
                        }
                    }
                    Spacer(Modifier.width(AppSpacing.Sm))
                    IconPill(
                        icon = Icons.Outlined.Fullscreen,
                        contentDescription = stringResource(R.string.multiview_seamless),
                        onClick = { seamless = true },
                    )
                }
                if (providerLimited) {
                    Text(
                        text = stringResource(R.string.multiview_provider_budget, maxPanes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                if (selectionDropped > 0) {
                    Text(
                        text = stringResource(AppR.string.sports_selection_dropped, selectionDropped),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                if (budgetLimited) {
                    Text(
                        text = stringResource(R.string.multiview_budget, maxPanes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                if (layout.heavy) {
                    Text(
                        text = stringResource(R.string.multiview_heavy),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                if (swapSource != null) {
                    SwapBanner(onCancel = { swapSource = null })
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(if (seamless) 0.dp else 4.dp),
                ) {
                    val fullWidth = maxWidth
                    val fullHeight = maxHeight
                    layout.cells.forEachIndexed { index, cell ->
                        Box(
                            modifier = Modifier
                                .seamlessUp(cell, seamless, LocalIsTv.current) { seamless = false }
                                .offset(x = fullWidth * cell.x, y = fullHeight * cell.y)
                                .size(width = fullWidth * cell.width, height = fullHeight * cell.height)
                                .padding(if (seamless) 0.dp else 3.dp),
                        ) {
                            val slot = slots.getOrNull(index)
                            if (slot != null) {
                                PlayerTile(
                                    slot = slot,
                                    isActive = index == active,
                                    inPip = false,
                                    seamless = seamless,
                                    isSwapSource = swapSource == index,
                                    audioPinned = audioPin == index,
                                    isAudible = index == (audioPin ?: active),
                                    timingOffsetMs = timingOffsets[index],
                                    onTogglePin = { viewModel.toggleAudioPin(index) },
                                    // Only on gain: clearing on loss raced the next
                                    // tile's gain and hid the bar for a frame.
                                    onSwap = { swapSource = index },
                                    onRemove = { viewModel.remove(index) },
                                    onReplace = {
                                        pickerTarget = index
                                        pickerOpen = true
                                    },
                                    onFullscreen = {
                                        viewModel.handoffFullscreen(index)
                                        onFullscreen(slot.stream)
                                    },
                                    onLongPress = { actionsFor = index },
                                    onActivate = {
                                        if (swapSource != null && swapSource != index) {
                                            viewModel.swap(swapSource!!, index)
                                            swapSource = null
                                        } else if (swapSource == index) {
                                            swapSource = null
                                        } else {
                                            viewModel.setActive(index)
                                        }
                                    },
                                )
                            } else {
                                AddTile {
                                    pickerTarget = index
                                    pickerOpen = true
                                }
                            }
                        }
                    }
                }
            }
        }

        actionsFor?.let { index ->
            val slot = slots.getOrNull(index)
            if (slot != null) {
                AlertDialog(
                    onDismissRequest = { actionsFor = null },
                    title = { Text(slot.stream.displayName) },
                    text = {
                        Column {
                            TextButton(onClick = {
                                actionsFor = null
                                swapSource = index
                            }) { Text(stringResource(R.string.multiview_swap)) }
                            TextButton(onClick = {
                                actionsFor = null
                                pickerTarget = index
                                pickerOpen = true
                            }) { Text(stringResource(R.string.multiview_replace)) }
                            TextButton(onClick = {
                                actionsFor = null
                                viewModel.handoffFullscreen(index)
                                onFullscreen(slot.stream)
                            }) { Text(stringResource(R.string.multiview_fullscreen)) }
                            TextButton(onClick = {
                                actionsFor = null
                                viewModel.remove(index)
                            }) { Text(stringResource(R.string.multiview_remove)) }
                            HorizontalDivider(Modifier.padding(vertical = AppSpacing.Xs))
                            val playerState by slot.player.state.collectAsStateWithLifecycle()
                            val offset = timingOffsets[index] ?: 0
                            Text(
                                text = stringResource(AppR.string.sports_timing_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (canAdjustTiming(playerState)) {
                                Text(
                                    text = stringResource(
                                        AppR.string.sports_timing_offset,
                                        offset / 1_000,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
                                    TextButton(onClick = {
                                        viewModel.adjustTiming(index, -SPORTS_TIMING_STEP_MS)
                                    }) {
                                        Text(
                                            stringResource(
                                                AppR.string.sports_timing_advance,
                                                SPORTS_TIMING_STEP_MS / 1_000,
                                            ),
                                        )
                                    }
                                    TextButton(onClick = {
                                        viewModel.adjustTiming(index, SPORTS_TIMING_STEP_MS)
                                    }) {
                                        Text(
                                            stringResource(
                                                AppR.string.sports_timing_delay,
                                                SPORTS_TIMING_STEP_MS / 1_000,
                                            ),
                                        )
                                    }
                                    if (offset > 0) {
                                        TextButton(onClick = {
                                            viewModel.adjustTiming(index, -offset)
                                        }) {
                                            Text(stringResource(AppR.string.sports_timing_reset))
                                        }
                                    }
                                }
                            } else {
                                // Honest fallback: no seekable window, no sync.
                                Text(
                                    text = stringResource(AppR.string.sports_timing_unavailable),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { actionsFor = null }) {
                            Text(stringResource(R.string.action_close))
                        }
                    },
                )
            } else {
                actionsFor = null
            }
        }

        if (pickerOpen) {
            val query by viewModel.query.collectAsStateWithLifecycle()
            val results by viewModel.results.collectAsStateWithLifecycle()
            ChannelPickerDialog(
                title = stringResource(R.string.multiview_pick),
                query = query,
                results = results,
                onQueryChange = viewModel::setQuery,
                onDismiss = { pickerOpen = false },
                onPick = { stream ->
                    viewModel.put(stream, pickerTarget)
                    pickerOpen = false
                },
            )
        }
    }
}

@Composable
private fun SwapBanner(onCancel: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.multiview_swap_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCancel) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@Composable
private fun PlayerTile(
    slot: MultiviewSlot,
    isActive: Boolean,
    inPip: Boolean,
    seamless: Boolean,
    isSwapSource: Boolean,
    audioPinned: Boolean = false,
    isAudible: Boolean = isActive,
    timingOffsetMs: Int? = null,
    onActivate: () -> Unit,
    onSwap: () -> Unit,
    onRemove: () -> Unit,
    onReplace: () -> Unit,
    onFullscreen: () -> Unit,
    onTogglePin: () -> Unit = {},
    onLongPress: () -> Unit = {},
) {
    val shape = if (seamless) RoundedCornerShape(0.dp) else RoundedCornerShape(AppRadius.Lg)
    val hud = LocalExtraColors.current.hud
    // The quick actions belong to the signal being pointed at.
    var focused by remember { mutableStateOf(false) }
    // Shared between the key-down and key-up halves of one press.
    var longPressFired by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .then(
                if (isActive) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                },
            )
            .tvFocusable(shape, scale = 1f, borderColor = MaterialTheme.colorScheme.primary)
            .onFocusChanged { focused = it.hasFocus }
            // Holding OK opens the tile's actions. Compose's combinedClickable
            // long click is pointer-only, so the remote path is the same key
            // down/up handling the channel list uses; touch uses the long click.
            .combinedClickable(onClick = onActivate, onLongClick = onLongPress)
            .onKeyEvent { event ->
                val center = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!center) return@onKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        val held = event.nativeKeyEvent.repeatCount >= 1 ||
                            event.nativeKeyEvent.flags and
                            android.view.KeyEvent.FLAG_LONG_PRESS != 0
                        if (!held) {
                            longPressFired = false
                        } else if (!longPressFired) {
                            longPressFired = true
                            onLongPress()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        val wasLong = longPressFired
                        longPressFired = false
                        if (!wasLong) onActivate()
                        true
                    }
                    else -> false
                }
            },
    ) {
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
                view.player = slot.player.activePlayer
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            onRelease = { view -> view.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        // Top veil: the badges have to read over any frame.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(80.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                    ),
                ),
        )

        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(AppSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            when {
                // Amber: the signal the room is listening to.
                audioPinned -> LiveBadge(label = stringResource(AppR.string.sports_audio_pinned))
                isAudible -> LiveBadge(label = stringResource(R.string.multiview_audio_active))
                else -> MutedBadge()
            }
        }

        if (!inPip && (focused || isActive)) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(AppSpacing.Sm)
                    .clip(AppRadius.PillShape)
                    .background(hud)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, AppRadius.PillShape)
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                TileAction(Icons.Outlined.SwapHoriz, stringResource(R.string.multiview_swap), onSwap)
                TileAction(Icons.Outlined.Edit, stringResource(R.string.multiview_replace), onReplace)
                TileAction(
                    Icons.Outlined.Fullscreen,
                    stringResource(R.string.multiview_fullscreen),
                    onFullscreen,
                )
                TileAction(Icons.Outlined.Close, stringResource(R.string.multiview_remove), onRemove)
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)),
                    ),
                )
                .padding(horizontal = AppSpacing.Md, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(
                url = slot.stream.effectiveLogoUrl,
                contentDescription = null,
                size = 28.dp,
                name = slot.stream.displayName,
            )
            Spacer(Modifier.width(AppSpacing.Sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = slot.stream.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MonoLabel(
                    text = slot.stream.channelNumber?.let {
                        stringResource(R.string.player_channel_number, it)
                    } ?: stringResource(R.string.live_on_air),
                    color = Color.White.copy(alpha = 0.72f),
                )
                timingOffsetMs?.takeIf { it > 0 }?.let { offset ->
                    MonoLabel(
                        text = stringResource(AppR.string.sports_timing_badge, offset / 1_000),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            if (isAudible) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(R.string.multiview_audio),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (!inPip) {
                IconButton(onClick = onTogglePin) {
                    Icon(
                        imageVector = if (audioPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = stringResource(
                            if (audioPinned) {
                                AppR.string.sports_audio_unpin
                            } else {
                                AppR.string.sports_audio_pin
                            },
                        ),
                        tint = if (audioPinned) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            Color.White.copy(alpha = 0.8f)
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (isSwapSource) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(3.dp, MaterialTheme.colorScheme.primary, shape),
            )
        }
    }
}

/** "Muted" in the tonal surface: the opposite of the amber audio badge. */
@Composable
private fun MutedBadge() {
    Row(
        modifier = Modifier
            .clip(AppRadius.PillShape)
            .background(LocalExtraColors.current.hud)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, AppRadius.PillShape)
            .padding(horizontal = AppSpacing.Sm, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.VolumeOff,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.8f),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = stringResource(R.string.multiview_muted),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.8f),
        )
    }
}

/** One preset of the grid switcher: mono, rounded, emerald when selected. */
@Composable
private fun LayoutPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        style = monoStyle(small = true),
        maxLines = 1,
        color = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier
            .minTouchTarget()
            .clip(AppRadius.PillShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
            )
            .tvFocusable(AppRadius.PillShape, borderColor = chipFocusColor(selected))
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm),
    )
}

@Composable
private fun TileAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.tvFocusable(
            CircleShape,
            borderColor = MaterialTheme.colorScheme.primary,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .tvFocusable(
                RoundedCornerShape(8.dp),
                scale = 1f,
                borderColor = MaterialTheme.colorScheme.primary,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = stringResource(R.string.multiview_add),
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(R.string.multiview_add),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}

internal fun Modifier.seamlessUp(
    cell: MultiviewCell,
    seamless: Boolean,
    isTv: Boolean,
    reveal: () -> Unit,
): Modifier = onPreviewKeyEvent { event ->
    val atEdge = !isTv || cell.y == 0f
    if (seamless && atEdge && event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
        reveal()
        true
    } else {
        false
    }
}
