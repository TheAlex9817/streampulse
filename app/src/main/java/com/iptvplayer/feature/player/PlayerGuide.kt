package com.iptvplayer.feature.player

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.common.bestEffort
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.WindowWidth
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.feature.guide.SpoilerModeNotice
import com.iptvplayer.feature.guide.SpoilerModePill
import com.iptvplayer.feature.guide.spoilerTitle
import com.iptvplayer.feature.live.ChannelLogo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Identity of the EPG lookup of one channel; changing any part reloads the row. */
internal data class GuideProgrammeKey(
    val playlistId: Long,
    val streamId: Long,
    val epgKey: String?,
    val epgOffsetMinutes: Int,
)

internal fun guideProgrammeKey(stream: Stream) = GuideProgrammeKey(
    playlistId = stream.playlistId,
    streamId = stream.id,
    epgKey = stream.epgKey,
    epgOffsetMinutes = stream.epgOffsetMinutes,
)

internal sealed interface GuideProgrammeState {
    data object Loading : GuideProgrammeState
    data class Loaded(val now: EpgProgram?, val next: EpgProgram?) : GuideProgrammeState
}

/**
 * Live guide shown over the playing video.
 *
 * On a television and a landscape phone it is a side panel so the picture
 * stays visible; a narrow phone gets the same panel full width. EPG is loaded
 * per composed row, keyed to the channel, so opening a 20k-channel playlist
 * never queries the guide for every channel.
 */
@Composable
internal fun PlayerLiveGuide(
    channels: List<Stream>,
    recentChannels: List<Stream>,
    currentId: Long?,
    isTv: Boolean,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
    loadProgramme: suspend (Stream) -> Pair<EpgProgram?, EpgProgram?>,
    modifier: Modifier = Modifier,
    nowMillis: Long? = null,
) {
    // Tests and callers can drive the clock explicitly; the open guide otherwise
    // follows the wall clock so programme boundaries and clock changes refresh.
    val clockNow = nowMillis ?: rememberLiveGuideClock()
    val sidePanel = isTv || LocalWindowWidth.current != WindowWidth.Compact
    val panelWidth = if (isTv) 420.dp else 360.dp
    val shape = if (sidePanel) {
        RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
    } else {
        RoundedCornerShape(0.dp)
    }
    val currentItem = remember { FocusRequester() }
    val currentIndex = remember(channels, currentId) {
        channels.indexOfFirst { it.id == currentId }
    }
    val firstVisible = (currentIndex - 2).coerceAtLeast(0)
    // Start the list at the current channel, not at the top: rows are composed
    // only when visible, so starting at row 0 would load EPG for channels the
    // viewer never sees before skipping to the current one.
    val listState = remember(currentIndex) {
        LazyListState(firstVisibleItemIndex = firstVisible)
    }

    // Same focus entry as the old channel overlay: focus the current channel.
    // Left/right/up/down only move focus; nothing tunes until the viewer presses
    // OK or taps a row.
    LaunchedEffect(currentIndex) {
        if (currentIndex < 0) return@LaunchedEffect
        if (listState.firstVisibleItemIndex != firstVisible) {
            listState.scrollToItem(firstVisible)
        }
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.any { it.index == currentIndex }
        }.first { it }
        bestEffort { currentItem.requestFocus() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (sidePanel) Color.Black.copy(alpha = 0.28f) else Color.Black)
            .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) },
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = shape,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(
                    if (sidePanel) {
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(panelWidth)
                    } else {
                        Modifier.fillMaxSize()
                    },
                )
                .pointerInput(Unit) { detectTapGestures(onTap = { }) },
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(vertical = 12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.player_picker_count,
                            stringResource(R.string.player_live_guide),
                            channels.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    SpoilerModePill()
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
                SpoilerModeNotice(Modifier.padding(horizontal = 16.dp))
                if (recentChannels.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.player_recent_channels),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                    ) {
                        items(recentChannels, key = { it.id }) { channel ->
                            RecentChannelCard(channel = channel, onClick = { onSelect(channel.id) })
                        }
                    }
                    Spacer(Modifier.height(AppSpacing.Sm))
                }
                Text(
                    text = stringResource(R.string.player_all_channels),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    itemsIndexed(
                        items = channels,
                        key = { _, channel -> channel.id },
                    ) { index, channel ->
                        GuideChannelRow(
                            stream = channel,
                            highlighted = channel.id == currentId,
                            nowMillis = clockNow,
                            onClick = { onSelect(channel.id) },
                            loadProgramme = loadProgramme,
                            focusRequester = if (index == currentIndex) currentItem else null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentChannelCard(
    channel: Stream,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    Row(
        modifier = Modifier
            .heightIn(min = 56.dp)
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            .selectOnCenterKey(onClick)
            .focusable()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(
            url = channel.effectiveLogoUrl,
            contentDescription = null,
            size = 36.dp,
            name = channel.displayName,
        )
        Spacer(Modifier.width(AppSpacing.Sm))
        Column(modifier = Modifier.widthIn(max = 150.dp)) {
            Text(
                text = channel.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            (channel.manualNumber ?: channel.channelNumber)?.let { number ->
                MonoLabel(text = number.toString())
            }
        }
    }
}

/** TV remote OK, Enter or numpad Enter selects; focus movement alone never tunes. */
private fun Modifier.selectOnCenterKey(onClick: () -> Unit): Modifier = onKeyEvent { event ->
    val center = event.key == Key.DirectionCenter ||
        event.key == Key.Enter || event.key == Key.NumPadEnter
    if (!center) return@onKeyEvent false
    when (event.type) {
        KeyEventType.KeyDown -> true
        KeyEventType.KeyUp -> {
            onClick()
            true
        }
        else -> false
    }
}

@Composable
private fun GuideChannelRow(
    stream: Stream,
    highlighted: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
    loadProgramme: suspend (Stream) -> Pair<EpgProgram?, EpgProgram?>,
    focusRequester: FocusRequester?,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .selectOnCenterKey(onClick)
            .focusable()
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
        ChannelLogo(
            url = stream.effectiveLogoUrl,
            contentDescription = null,
            size = 40.dp,
            name = stream.displayName,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stream.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (highlighted) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.player_now),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                (stream.manualNumber ?: stream.channelNumber)?.let { number ->
                    Spacer(Modifier.width(6.dp))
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
            Spacer(Modifier.height(2.dp))
            GuideProgramme(
                stream = stream,
                nowMillis = nowMillis,
                loadProgramme = loadProgramme,
            )
        }
    }
}

/** Wakes the guide clock often enough to notice wall-clock changes while open. */
@Composable
private fun rememberLiveGuideClock(): Long {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(GUIDE_CLOCK_TICK_MS)
            now.value = System.currentTimeMillis()
        }
    }
    return now.value
}

/**
 * One row's now/next. `produceState` is keyed by the channel identity, so a
 * row that scrolls away cancels its load and a roster/EPG-key change cannot
 * publish the previous channel's data. The beam also reloads at the programme
 * boundary (or when the clock jumps out of the loaded window), so an open
 * guide never keeps showing a programme that already ended. Compose only runs
 * this for visible rows.
 */
@Composable
private fun GuideProgramme(
    stream: Stream,
    nowMillis: Long,
    loadProgramme: suspend (Stream) -> Pair<EpgProgram?, EpgProgram?>,
) {
    val currentLoad by rememberUpdatedState(loadProgramme)
    val key = guideProgrammeKey(stream)
    var refreshToken by remember(key) { mutableIntStateOf(0) }
    var lastRefreshAt by remember(key) { mutableLongStateOf(Long.MIN_VALUE) }
    val state by produceState<GuideProgrammeState>(
        initialValue = GuideProgrammeState.Loading,
        key1 = key,
        key2 = refreshToken,
    ) {
        value = GuideProgrammeState.Loading
        value = runCatching { currentLoad(stream) }.fold(
            onSuccess = { GuideProgrammeState.Loaded(it.first, it.second) },
            onFailure = { GuideProgrammeState.Loaded(null, null) },
        )
    }
    // Only the rows composed by the lazy column run this effect: at most the
    // visible window, never a 20k-channel playlist.
    LaunchedEffect(key, state, nowMillis) {
        val loaded = state as? GuideProgrammeState.Loaded ?: return@LaunchedEffect
        val current = loaded.now
        val boundary = current?.endUtc ?: loaded.next?.startUtc ?: return@LaunchedEffect
        val outside = if (current != null) {
            nowMillis < current.startUtc || nowMillis >= current.endUtc
        } else {
            nowMillis >= boundary
        }
        if (outside) {
            // Guarded by the clock value so a stale guide row cannot reload in
            // a tight loop when its programme has already ended.
            if (lastRefreshAt != nowMillis) {
                lastRefreshAt = nowMillis
                refreshToken++
            }
        } else {
            delay((boundary - nowMillis).coerceAtLeast(0L))
            if (lastRefreshAt != boundary) {
                lastRefreshAt = boundary
                refreshToken++
            }
        }
    }
    when (val current = state) {
        GuideProgrammeState.Loading -> MonoLabel(text = "…")
        is GuideProgrammeState.Loaded -> {
            val now = current.now
            if (now != null) {
                Text(
                    text = spoilerTitle(now.title),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MonoLabel(
                    text = "${TimeFormat.range(now.startUtc, now.endUtc)}  ·  " +
                        stringResource(
                            R.string.player_remaining,
                            TimeFormat.duration(nowMillis, now.endUtc),
                        ),
                )
                Spacer(Modifier.height(3.dp))
                val progress = now.progressAt(nowMillis)
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            current.next?.let { next ->
                Spacer(Modifier.height(2.dp))
                val nextTitle = spoilerTitle(next.title)
                MonoLabel(
                    text = stringResource(
                        R.string.player_next_programme,
                        TimeFormat.time(next.startUtc),
                        nextTitle,
                    ),
                )
            }
        }
    }
}

/** How often the open guide refreshes its wall clock between programme boundaries. */
private const val GUIDE_CLOCK_TICK_MS = 30_000L
