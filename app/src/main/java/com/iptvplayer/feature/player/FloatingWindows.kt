@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.iptvplayer.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.prefs.FloatingPrefs
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.feature.live.ChannelLogo
import kotlin.math.roundToInt

/**
 * Floating mini-players over the full-screen main player.
 *
 * Touch: drag to move (snaps to the nearest corner), drag the bottom-right
 * handle to resize, tap to promote, double-tap to cycle S/M/L, long-press for
 * the menu. TV: the window is focusable; OK opens the menu with promote, size,
 * corner and close.
 */
@Composable
fun FloatingWindowLayer(
    slots: List<FloatingSlot>,
    onPromote: (Int) -> Unit,
    onClose: (Int) -> Unit,
    onSize: (Int, Float) -> Unit,
    onCorner: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight
        slots.forEachIndexed { index, slot ->
            FloatingWindow(
                slot = slot,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                onPromote = { onPromote(index) },
                onClose = { onClose(index) },
                onSize = { onSize(index, it) },
                onCorner = { onCorner(index, it) },
            )
        }
    }
}

@Composable
private fun FloatingWindow(
    slot: FloatingSlot,
    screenWidth: Dp,
    screenHeight: Dp,
    onPromote: () -> Unit,
    onClose: () -> Unit,
    onSize: (Float) -> Unit,
    onCorner: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val margin = 12.dp
    var previewFraction by remember(slot.stream.uid) { mutableFloatStateOf(slot.widthFraction) }
    LaunchedEffect(slot.widthFraction) { previewFraction = slot.widthFraction }
    val width = screenWidth * previewFraction
    val height = width * 9f / 16f
    val baseX = when (slot.corner) {
        0, 2 -> margin
        else -> (screenWidth - width - margin).coerceAtLeast(0.dp)
    }
    val baseY = when (slot.corner) {
        0, 1 -> margin
        else -> (screenHeight - height - margin).coerceAtLeast(0.dp)
    }
    var dragX by remember(slot.stream.uid) { mutableStateOf(0.dp) }
    var dragY by remember(slot.stream.uid) { mutableStateOf(0.dp) }
    var menuOpen by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .offset {
                // Lambda overload: read in the layout phase, so a drag does not
                // recompose the whole window on every pixel.
                IntOffset(
                    x = (baseX + dragX).coerceIn(0.dp, (screenWidth - width).coerceAtLeast(0.dp)).roundToPx(),
                    y = (baseY + dragY).coerceIn(0.dp, (screenHeight - height).coerceAtLeast(0.dp)).roundToPx(),
                )
            }
            .size(width = width, height = height)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
            )
            .tvFocusable(
                RoundedCornerShape(10.dp),
                scale = 1f,
                borderColor = MaterialTheme.colorScheme.primary,
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter)
                ) {
                    menuOpen = true
                    true
                } else {
                    false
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

        // Gesture surface: drag to move, tap to promote, double-tap to resize.
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(slot.stream.uid) {
                    detectDragGestures(
                        onDragEnd = {
                            val centerX = baseX + dragX + width / 2
                            val centerY = baseY + dragY + height / 2
                            val corner = if (centerX < screenWidth / 2) {
                                if (centerY < screenHeight / 2) 0 else 2
                            } else {
                                if (centerY < screenHeight / 2) 1 else 3
                            }
                            onCorner(corner)
                            dragX = 0.dp
                            dragY = 0.dp
                        },
                    ) { change, amount ->
                        change.consume()
                        dragX += (amount.x / density.density).dp
                        dragY += (amount.y / density.density).dp
                    }
                }
                .pointerInput(slot.stream.uid) {
                    detectTapGestures(
                        onTap = { onPromote() },
                        onDoubleTap = { onSize(nextPreset(previewFraction)) },
                        onLongPress = { menuOpen = true },
                    )
                },
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                    ),
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(
                url = slot.stream.effectiveLogoUrl,
                contentDescription = null,
                size = 22.dp,
                name = slot.stream.displayName,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = slot.stream.displayName,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        IconButton(
            onClick = { menuOpen = true },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = stringResource(R.string.multiview_options),
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }

        // Bottom-right resize handle.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(28.dp)
                .padding(4.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.35f))
                .pointerInput(slot.stream.uid) {
                    detectDragGestures(
                        onDragEnd = { onSize(previewFraction) },
                    ) { change, amount ->
                        change.consume()
                        previewFraction = (previewFraction + amount.x / screenWidth.toPx())
                            .coerceIn(FloatingPrefs.MIN_FRACTION, FloatingPrefs.MAX_FRACTION)
                    }
                },
        )

        if (menuOpen) {
            FloatingMenu(
                slot = slot,
                onDismiss = { menuOpen = false },
                onPromote = { menuOpen = false; onPromote() },
                onSize = { menuOpen = false; onSize(it) },
                onCorner = { menuOpen = false; onCorner(it) },
                onClose = { menuOpen = false; onClose() },
            )
        }
    }
}

@Composable
private fun FloatingMenu(
    slot: FloatingSlot,
    onDismiss: () -> Unit,
    onPromote: () -> Unit,
    onSize: (Float) -> Unit,
    onCorner: (Int) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = slot.stream.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onPromote) {
                    Text(stringResource(R.string.multiview_make_main))
                }
                Text(
                    text = stringResource(R.string.multiview_size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FloatingPrefs.PRESET_NAMES.forEachIndexed { index, name ->
                        TextButton(onClick = { onSize(FloatingPrefs.PRESETS[index]) }) {
                            Text(name)
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.multiview_corner),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(R.string.multiview_corner_tl, R.string.multiview_corner_tr,
                        R.string.multiview_corner_bl, R.string.multiview_corner_br)
                        .forEachIndexed { index, label ->
                            TextButton(onClick = { onCorner(index) }) {
                                Text(stringResource(label))
                            }
                        }
                }
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.multiview_remove))
                }
            }
        }
    }
}

/** Cycle S → M → L → S from the current width. */
private fun nextPreset(current: Float): Float {
    val presets = FloatingPrefs.PRESETS
    val next = presets.firstOrNull { it > current + 0.01f } ?: presets.first()
    return next
}

@Composable
fun FloatingPickerDialog(
    query: String,
    results: List<Stream>,
    onQueryChange: (String) -> Unit,
    onPick: (Stream) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = Modifier.padding(16.dp).fillMaxWidth().heightIn(max = 560.dp)) {
                Text(
                    text = stringResource(R.string.multiview_add),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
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
