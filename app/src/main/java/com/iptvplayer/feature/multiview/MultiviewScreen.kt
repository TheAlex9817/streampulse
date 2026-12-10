package com.iptvplayer.feature.multiview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.feature.live.ChannelLogo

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
    val inPip = LocalIsInPip.current

    var pickerOpen by remember { mutableStateOf(false) }
    var pickerTarget by remember { mutableStateOf<Int?>(null) }
    var swapSource by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(inPip) { viewModel.setPipMode(inPip) }
    LaunchedEffect(Unit) { viewModel.resumeAll() }
    DisposableEffect(Unit) {
        onDispose { viewModel.pauseAll() }
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        if (inPip) {
            slots.getOrNull(active)?.let { slot ->
                PlayerTile(
                    slot = slot,
                    isActive = true,
                    inPip = true,
                    isSwapSource = false,
                    onActivate = {},
                    onSwap = {},
                    onRemove = {},
                    onReplace = {},
                    onFullscreen = {},
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.tvFocusable(
                            CircleShape,
                            borderColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                    Text(
                        text = stringResource(R.string.multiview_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                    )
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MultiviewLayout.entries.forEach { option ->
                            FilterChip(
                                selected = option == layout,
                                onClick = {
                                    swapSource = null
                                    viewModel.setLayout(option)
                                },
                                label = { Text(option.label) },
                                modifier = Modifier.tvFocusable(
                                    RoundedCornerShape(8.dp),
                                    scale = 1f,
                                    borderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }
                    }
                }
                if (providerLimited) {
                    Text(
                        text = stringResource(R.string.multiview_provider_budget, maxPanes),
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
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(4.dp),
                ) {
                    val fullWidth = maxWidth
                    val fullHeight = maxHeight
                    layout.cells.forEachIndexed { index, cell ->
                        Box(
                            modifier = Modifier
                                .offset(x = fullWidth * cell.x, y = fullHeight * cell.y)
                                .size(width = fullWidth * cell.width, height = fullHeight * cell.height)
                                .padding(3.dp),
                        ) {
                            val slot = slots.getOrNull(index)
                            if (slot != null) {
                                PlayerTile(
                                    slot = slot,
                                    isActive = index == active,
                                    inPip = false,
                                    isSwapSource = swapSource == index,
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
                                    onSwap = { swapSource = index },
                                    onRemove = { viewModel.remove(index) },
                                    onReplace = {
                                        pickerTarget = index
                                        pickerOpen = true
                                    },
                                    onFullscreen = { onFullscreen(slot.stream) },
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

        if (pickerOpen) {
            ChannelPickerDialog(
                viewModel = viewModel,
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
    isSwapSource: Boolean,
    onActivate: () -> Unit,
    onSwap: () -> Unit,
    onRemove: () -> Unit,
    onReplace: () -> Unit,
    onFullscreen: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black)
            .tvFocusable(
                RoundedCornerShape(8.dp),
                scale = 1f,
                borderColor = MaterialTheme.colorScheme.primary,
            )
            .then(
                if (isActive) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onActivate),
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
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)),
                    ),
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(
                url = slot.stream.effectiveLogoUrl,
                contentDescription = null,
                size = 26.dp,
                name = slot.stream.displayName,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = slot.stream.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isActive) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(R.string.multiview_audio),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (!inPip) {
            Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TileAction(Icons.Outlined.SwapHoriz, stringResource(R.string.multiview_swap), onSwap)
                TileAction(Icons.Outlined.Edit, stringResource(R.string.multiview_replace), onReplace)
                TileAction(Icons.Outlined.Fullscreen, stringResource(R.string.multiview_fullscreen), onFullscreen)
                TileAction(Icons.Outlined.Close, stringResource(R.string.multiview_remove), onRemove)
            }
        }
        if (isSwapSource) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
            )
        }
    }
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

@Composable
private fun ChannelPickerDialog(
    viewModel: MultiviewViewModel,
    onDismiss: () -> Unit,
    onPick: (Stream) -> Unit,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = Modifier.padding(16.dp).fillMaxWidth().heightIn(max = 560.dp)) {
                Text(
                    text = stringResource(R.string.multiview_pick),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::setQuery,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.multiview_search)) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(results, key = { it.id }) { stream ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(stream) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChannelLogo(
                                url = stream.effectiveLogoUrl,
                                contentDescription = null,
                                size = 34.dp,
                                name = stream.displayName,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stream.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
