package com.iptvplayer.feature.guide

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.appChipColors
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.LocalExtraColors
import com.iptvplayer.feature.live.ChannelLogo
import com.iptvplayer.core.common.CatchupTemplate
import kotlin.math.roundToInt

@Composable
fun GuideScreen(
    onOpenStream: (Stream) -> Unit,
    onPlayCatchup: (Stream, EpgProgram) -> Unit,
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GuideViewModel = hiltViewModel(),
) {
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val guideTextScale by viewModel.guideTextScale.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Pair<Stream, EpgProgram>?>(null) }

    when {
        state.loading && state.rows.isEmpty() -> LoadingBox(modifier)

        playlists.isEmpty() -> EmptyState(
            title = stringResource(R.string.state_no_playlist_title),
            message = stringResource(R.string.state_no_playlist_body),
            icon = Icons.Outlined.DateRange,
            actionLabel = stringResource(R.string.action_add_playlist),
            onAction = onAddPlaylist,
            modifier = modifier,
        )

        state.rows.isEmpty() -> EmptyState(
            title = stringResource(R.string.guide_empty_title),
            message = state.error ?: stringResource(R.string.guide_empty_body),
            icon = Icons.Outlined.DateRange,
            actionLabel = if (state.syncing) {
                stringResource(R.string.guide_syncing)
            } else {
                stringResource(R.string.guide_sync)
            },
            onAction = if (state.syncing) null else viewModel::syncGuide,
            modifier = modifier,
        )

        else -> Column(modifier = modifier.fillMaxSize()) {
            GuideToolbar(
                playlists = playlists,
                filters = filters,
                syncing = state.syncing,
                onSelectPlaylist = viewModel::selectPlaylist,
                onSelectDay = viewModel::selectDay,
                onSync = viewModel::syncGuide,
            )
            GuideGrid(
                rows = state.rows,
                windowStart = state.windowStart,
                windowEnd = state.windowEnd,
                scale = guideTextScale,
                onProgramClick = { stream, program -> selected = stream to program },
                modifier = Modifier.weight(1f),
            )
        }
    }

    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    val scheduledRecordings by viewModel.scheduledRecordings.collectAsStateWithLifecycle()
    selected?.let { (stream, program) ->
        val isReminded = reminders.any {
            it.playlistId == stream.playlistId && it.uid == stream.uid &&
                it.xmltvChannelId == stream.epgKey && it.startUtc == program.startUtc
        }
        val isScheduled = scheduledRecordings.any {
            it.playlistId == stream.playlistId && it.uid == stream.uid &&
                it.startUtc == program.startUtc
        }
        ProgramDialog(
            stream = stream,
            program = program,
            isReminded = isReminded,
            isScheduled = isScheduled,
            onWatch = {
                selected = null
                onOpenStream(stream)
            },
            onWatchCatchup = if (CatchupTemplate.isAvailable(stream, program, System.currentTimeMillis())) {
                {
                    selected = null
                    onPlayCatchup(stream, program)
                }
            } else {
                null
            },
            onToggleReminder = {
                if (isReminded) viewModel.cancelReminder(stream, program)
                else viewModel.setReminder(stream, program)
            },
            onRemindAndSwitch = { viewModel.setReminder(stream, program, autoSwitch = true) },
            onToggleRecording = {
                if (isScheduled) viewModel.cancelRecording(stream, program)
                else viewModel.scheduleRecording(stream, program)
            },
            onDismiss = { selected = null },
        )
    }
}

@Composable
private fun GuideToolbar(
    playlists: List<Playlist>,
    filters: GuideFilters,
    syncing: Boolean,
    onSelectPlaylist: (Long?) -> Unit,
    onSelectDay: (Int) -> Unit,
    onSync: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(listOf(0 to R.string.guide_today, 1 to R.string.guide_tomorrow)) { (offset, label) ->
                FilterChip(
                    selected = filters.dayOffset == offset,
                    onClick = { onSelectDay(offset) },
                    label = { Text(stringResource(label)) },
                    colors = appChipColors(),
                )
            }
            if (playlists.size > 1) {
                items(playlists, key = { it.id }) { playlist ->
                    FilterChip(
                        selected = playlist.id == filters.playlistId,
                        onClick = { onSelectPlaylist(playlist.id) },
                        label = {
                            Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        colors = appChipColors(),
                    )
                }
            }
        }
        TextButton(onClick = onSync, enabled = !syncing) {
            Text(
                stringResource(if (syncing) R.string.guide_syncing else R.string.guide_sync),
            )
        }
    }
}

/**
 * The grid: a fixed column of channels plus one horizontally scrollable row per
 * channel. Every row shares the same [ScrollState], which is what keeps the time
 * axis aligned while the user scrolls.
 */
@Composable
private fun GuideGrid(
    rows: List<GuideRow>,
    windowStart: Long,
    windowEnd: Long,
    scale: Float,
    onProgramClick: (Stream, EpgProgram) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // The populated column and the axis grow with the type; the programme
    // blocks keep their minute width, so the timeline still lines up.
    val channelWidth = ChannelColumnWidth * scale.coerceIn(1f, 1.4f)
    val timeAxisHeight = TimeAxisHeight * scale

    // Open the guide on the current time instead of midnight.
    LaunchedEffect(windowStart) {
        val minutes = ((System.currentTimeMillis() - windowStart) / 60_000f).coerceAtLeast(0f)
        val target = with(density) { (MinuteWidth * minutes).toPx() - channelWidth.toPx() }
        scroll.scrollTo(target.roundToInt().coerceIn(0, scroll.maxValue))
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(timeAxisHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.width(channelWidth))
            Row(modifier = Modifier.horizontalScroll(scroll)) {
                var tick = windowStart
                while (tick < windowEnd) {
                    Text(
                        text = TimeFormat.time(tick),
                        style = MaterialTheme.typography.labelMedium.scaled(scale),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // The label starts where a programme block starts; the
                        // 2 dp matches the block gutter so edges and labels
                        // share the same origin.
                        modifier = Modifier
                            .width(MinuteWidth * 60f)
                            .padding(start = 2.dp),
                    )
                    tick += 3_600_000L
                }
            }
        }
        HorizontalDivider()

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(rows, key = { it.stream.id }) { row ->
                GuideChannelRow(
                    row = row,
                    scroll = scroll,
                    scale = scale,
                    onProgramClick = onProgramClick,
                )
            }
        }
    }
}

@Composable
private fun GuideChannelRow(
    row: GuideRow,
    scroll: ScrollState,
    scale: Float,
    onProgramClick: (Stream, EpgProgram) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(RowHeight * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .width(ChannelColumnWidth * scale.coerceIn(1f, 1.4f))
                .fillMaxHeight()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(
                url = row.stream.effectiveLogoUrl,
                contentDescription = null,
                size = 34.dp,
                name = row.stream.displayName,
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = row.stream.displayName,
                    style = MaterialTheme.typography.bodySmall.scaled(scale),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                row.stream.channelNumber?.let { number ->
                    Text(
                        text = number.toString(),
                        style = MaterialTheme.typography.labelSmall.scaled(scale),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        VerticalDivider()
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .horizontalScroll(scroll),
        ) {
            row.slots.forEach { slot ->
                val width = MinuteWidth * ((slot.endUtc - slot.startUtc) / 60_000f)
                val program = slot.program
                if (program == null) {
                    Spacer(
                        modifier = Modifier
                            .width(width)
                            .fillMaxHeight(),
                    )
                } else {
                    ProgramCell(
                        program = program,
                        width = width,
                        scale = scale,
                        onClick = { onProgramClick(row.stream, program) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgramCell(
    program: EpgProgram,
    width: Dp,
    scale: Float,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val extra = LocalExtraColors.current
    val now = System.currentTimeMillis()
    val live = now >= program.startUtc && now < program.endUtc

    Column(
        modifier = Modifier
            .width(width)
            .padding(2.dp)
            .fillMaxHeight()
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            .clip(shape)
            .background(
                if (live) {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
            )
            // The accent marks the on-air block with a thin border instead of a
            // saturated slab, so the timeline stays readable.
            .border(
                width = if (live) 1.dp else 0.dp,
                color = MaterialTheme.colorScheme.primary,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text = program.title,
            style = MaterialTheme.typography.bodySmall.scaled(scale),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = TimeFormat.time(program.startUtc),
            style = MaterialTheme.typography.labelSmall.scaled(scale),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (live) {
            Spacer(Modifier.weight(1f))
            LinearProgressIndicator(
                progress = { program.progressAt(now) },
                color = extra.live,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }
    }
}

@Composable
private fun ProgramDialog(
    stream: Stream,
    program: EpgProgram,
    isReminded: Boolean,
    isScheduled: Boolean,
    onWatch: () -> Unit,
    onWatchCatchup: (() -> Unit)?,
    onToggleReminder: () -> Unit,
    onRemindAndSwitch: () -> Unit,
    onToggleRecording: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(program.title) },
        text = {
            Column {
                Text(
                    text = "${TimeFormat.dayLabel(program.startUtc)} · " +
                        "${TimeFormat.range(program.startUtc, program.endUtc)} · " +
                        TimeFormat.duration(program.startUtc, program.endUtc),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stream.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                program.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onWatchCatchup?.let { watchCatchup ->
                    TextButton(onClick = watchCatchup) {
                        Text(stringResource(R.string.guide_watch_catchup))
                    }
                }
                TextButton(onClick = onWatch) {
                    Text(stringResource(R.string.guide_watch))
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onToggleRecording) {
                    Text(
                        stringResource(
                            if (isScheduled) R.string.guide_cancel_recording else R.string.guide_record,
                        ),
                    )
                }
                if (isReminded) {
                    TextButton(onClick = onToggleReminder) {
                        Text(stringResource(R.string.reminder_cancel))
                    }
                } else {
                    TextButton(onClick = onToggleReminder) {
                        Text(stringResource(R.string.reminder_set))
                    }
                    // The second action is the whole point of the pair: it takes
                    // the viewer to the channel when the programme starts.
                    TextButton(onClick = onRemindAndSwitch) {
                        Text(stringResource(R.string.reminder_set_switch))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close))
                }
            }
        },
    )
}

/**
 * The guide's type at [scale], so 1.5x is really 1.5x in the measured pixels.
 * A style without a size keeps whatever the theme gives it.
 */
private fun androidx.compose.ui.text.TextStyle.scaled(scale: Float): androidx.compose.ui.text.TextStyle {
    if (scale == 1f) return this
    val size = if (fontSize.isSp) fontSize * scale else fontSize
    val line = if (lineHeight.isSp) lineHeight * scale else lineHeight
    return copy(fontSize = size, lineHeight = line)
}

private val ChannelColumnWidth = 150.dp
// A bit denser: more channels visible without shrinking the type.
private val RowHeight = 64.dp
private val TimeAxisHeight = 28.dp

/** Horizontal space given to one minute of guide; 60 dp per half hour. */
private val MinuteWidth = 2.2.dp
