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
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.R as AppR
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.chipFocusColor
import com.iptvplayer.core.ui.components.AppPill
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.LiveBadge
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.modifier.focusRing
import com.iptvplayer.core.ui.modifier.minTouchTarget
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.core.ui.theme.monoStyle
import com.iptvplayer.feature.live.ChannelLogo
import com.iptvplayer.core.common.CatchupTemplate
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun GuideScreen(
    onOpenStream: (Stream) -> Unit,
    onPlayCatchup: (Stream, EpgProgram) -> Unit,
    onAddPlaylist: () -> Unit,
    onOpenMultiview: (Long?, List<Long>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    viewModel: GuideViewModel = hiltViewModel(),
) {
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val guideTextScale by viewModel.guideTextScale.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    val scheduledRecordings by viewModel.scheduledRecordings.collectAsStateWithLifecycle()
    val multiviewSelection by viewModel.multiviewSelection.collectAsStateWithLifecycle()
    val permissionEpoch by viewModel.permissionEpoch.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Pair<Stream, EpgProgram>?>(null) }
    // A relock invalidates the inspector: its programme may no longer be visible.
    LaunchedEffect(permissionEpoch) { selected = null }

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

        else -> Column(
            modifier = modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (LocalIsTv.current) 48.dp else 0.dp,
                    vertical = if (LocalIsTv.current) 16.dp else 0.dp,
                ),
        ) {
            GuideToolbar(
                playlists = playlists,
                filters = filters,
                syncing = state.syncing,
                onSelectPlaylist = viewModel::selectPlaylist,
                onSelectDay = viewModel::selectDay,
                onSync = viewModel::syncGuide,
            )
            SpoilerModeNotice(
                modifier = Modifier.padding(horizontal = if (LocalIsTv.current) 0.dp else 12.dp),
            )
            if (multiviewSelection.isNotEmpty()) {
                GuideMultiviewBar(
                    count = multiviewSelection.size,
                    onOpen = {
                        val ids = viewModel.multiviewStreamIds()
                        if (ids.isNotEmpty()) {
                            onOpenMultiview(
                                multiviewSelection.firstOrNull()?.stream?.playlistId,
                                ids,
                            )
                        }
                    },
                    onClear = viewModel::clearMultiviewSelection,
                )
            }
            GuideGrid(
                rows = state.rows,
                windowStart = state.windowStart,
                windowEnd = state.windowEnd,
                scale = guideTextScale,
                multiviewSelection = multiviewSelection,
                onProgramClick = { stream, program -> selected = stream to program },
                modifier = Modifier.weight(1f),
            )
            selected?.let { (stream, program) ->
                ProgramInspector(
                    stream = stream,
                    program = program,
                    isReminded = reminders.any {
                        it.playlistId == stream.playlistId && it.uid == stream.uid &&
                            it.xmltvChannelId == stream.epgKey && it.startUtc == program.startUtc
                    },
                    isScheduled = scheduledRecordings.any {
                        it.playlistId == stream.playlistId && it.uid == stream.uid &&
                            it.startUtc == program.startUtc
                    },
                    onWatch = {
                        selected = null
                        onOpenStream(stream)
                    },
                    onWatchCatchup = if (
                        CatchupTemplate.isAvailable(stream, program, System.currentTimeMillis())
                    ) {
                        {
                            selected = null
                            onPlayCatchup(stream, program)
                        }
                    } else {
                        null
                    },
                    isInMultiview = multiviewSelection.any {
                        it.matches(stream, program)
                    },
                    onToggleMultiview = { viewModel.toggleMultiviewSelection(stream, program) },
                    onToggleReminder = {
                        if (reminders.any {
                                it.playlistId == stream.playlistId && it.uid == stream.uid &&
                                    it.xmltvChannelId == stream.epgKey &&
                                    it.startUtc == program.startUtc
                            }
                        ) {
                            viewModel.cancelReminder(stream, program)
                        } else {
                            viewModel.setReminder(stream, program)
                        }
                    },
                    onRemindAndSwitch = { viewModel.setReminder(stream, program, autoSwitch = true) },
                    onToggleRecording = {
                        if (scheduledRecordings.any {
                                it.playlistId == stream.playlistId && it.uid == stream.uid &&
                                    it.startUtc == program.startUtc
                            }
                        ) {
                            viewModel.cancelRecording(stream, program)
                        } else {
                            viewModel.scheduleRecording(stream, program)
                        }
                    },
                    onDismiss = { selected = null },
                )
            }
        }
    }

}

/**
 * Wall clock that ticks every half minute.
 *
 * The "now" line and the toolbar label read the system clock once per
 * composition; without a tick they froze at whatever time the screen opened,
 * which made the guide look up to a minute behind reality.
 */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return now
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
            .padding(horizontal = if (LocalIsTv.current) 0.dp else 12.dp, vertical = AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The day switch is one pill, like the grid switcher of Multiview.
            item(key = "days") {
                AppPill {
                    listOf(0 to R.string.guide_today, 1 to R.string.guide_tomorrow).forEach {
                            (offset, label) ->
                        GuidePill(
                            label = stringResource(label),
                            selected = filters.dayOffset == offset,
                            onClick = { onSelectDay(offset) },
                        )
                    }
                }
            }
            item(key = "now") {
                // The clock the grid is anchored to, in the same mono the guide
                // uses for every other time.
                MonoLabel(
                    text = stringResource(
                        R.string.guide_now_indicator,
                        TimeFormat.time(rememberNow()),
                    ),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            item(key = "spoiler") { SpoilerModePill() }
            if (playlists.size > 1) {
                items(playlists, key = { it.id }) { playlist ->
                    GuidePill(
                        label = playlist.name,
                        selected = playlist.id == filters.playlistId,
                        onClick = { onSelectPlaylist(playlist.id) },
                    )
                }
            }
        }
        PillButton(
            label = stringResource(if (syncing) R.string.guide_syncing else R.string.guide_sync),
            icon = Icons.Outlined.Sync,
            enabled = !syncing,
            onClick = onSync,
        )
    }
}

/** A pill of the guide bar: tonal, emerald when it is the current choice. */
@Composable
private fun GuidePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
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
    multiviewSelection: List<GuideMultiviewSelection>,
    onProgramClick: (Stream, EpgProgram) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val now = rememberNow()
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
            Text(
                text = stringResource(R.string.guide_channel_column),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(channelWidth).padding(start = 8.dp),
            )
            Row(modifier = Modifier.horizontalScroll(scroll)) {
                var tick = windowStart
                while (tick < windowEnd) {
                    // The hour we are in is emerald: it is the anchor of the whole
                    // grid, and the only red-free way to mark "now" on a ruler.
                    val current = now >= tick && now < tick + 3_600_000L
                    Text(
                        text = TimeFormat.time(tick),
                        style = monoStyle(small = true),
                        color = if (current) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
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
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(rows, key = { it.stream.id }) { row ->
                    GuideChannelRow(
                        row = row,
                        scroll = scroll,
                        scale = scale,
                        multiviewSelection = multiviewSelection,
                        onProgramClick = onProgramClick,
                    )
                }
            }
            // The "now" bar: one emerald line across every row, moving with the
            // shared horizontal scroll, so the viewer can see how far into the
            // hour every programme is.
            val nowMinutes = (now - windowStart) / 60_000f
            val windowMinutes = (windowEnd - windowStart) / 60_000f
            if (nowMinutes in 0f..windowMinutes) {
                Box(
                    modifier = Modifier
                        // The scroll value is read in the layout phase: the bar
                        // follows the grid without recomposing on every pixel.
                        .offset {
                            IntOffset(
                                x = channelWidth.roundToPx() +
                                    (MinuteWidth * nowMinutes).roundToPx() - scroll.value,
                                y = 0,
                            )
                        }
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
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
    multiviewSelection: List<GuideMultiviewSelection>,
    onProgramClick: (Stream, EpgProgram) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(RowHeight * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The channel column stays put while the timeline scrolls under it.
        Row(
            modifier = Modifier
                .width(ChannelColumnWidth * scale.coerceIn(1f, 1.4f))
                .fillMaxHeight()
                .padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(
                url = row.stream.effectiveLogoUrl,
                contentDescription = null,
                size = 36.dp,
                name = row.stream.displayName,
            )
            Spacer(Modifier.width(AppSpacing.Sm))
            Column {
                Text(
                    text = row.stream.displayName,
                    style = MaterialTheme.typography.titleSmall.scaled(scale),
                    color = MaterialTheme.colorScheme.onSurface,
                    // One line: a wrapped name pushed the channel number out of
                    // the row and the grid lost its rhythm. The inspector below
                    // carries the full name.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                row.stream.channelNumber?.let { number ->
                    MonoLabel(text = number.toString())
                }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .horizontalScroll(scroll),
        ) {
            var startOffset = 0.dp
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
                        scroll = scroll,
                        startOffset = startOffset,
                        selected = multiviewSelection.any {
                            it.matches(row.stream, program)
                        },
                        onClick = { onProgramClick(row.stream, program) },
                    )
                }
                startOffset += width
            }
        }
    }
}

@Composable
private fun ProgramCell(
    program: EpgProgram,
    width: Dp,
    scale: Float,
    scroll: ScrollState,
    startOffset: Dp,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    val now = System.currentTimeMillis()
    val live = now >= program.startUtc && now < program.endUtc

    Column(
        modifier = Modifier
            .width(width)
            .padding(2.dp)
            .fillMaxHeight()
            // A guide block must not grow: it would cover the next programme.
            .focusRing(shape = shape)
            .background(
                if (live) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = when {
                    selected -> MaterialTheme.colorScheme.secondary
                    live -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Sm, vertical = 6.dp),
    ) {
        Column(modifier = Modifier.pinToViewport(scroll, startOffset).fillMaxHeight()) {
        Text(
            text = spoilerTitle(program.title),
            style = MaterialTheme.typography.titleSmall.scaled(scale),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MonoLabel(
            text = "${TimeFormat.time(program.startUtc)} – ${TimeFormat.time(program.endUtc)}",
            color = if (live) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (live) {
            Spacer(Modifier.weight(1f))
            LinearProgressIndicator(
                progress = { program.progressAt(now) },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(AppRadius.PillShape),
            )
        }
        }
    }
}

/**
 * Keeps the text of a programme block at its visible left edge when the block
 * started before the viewport.
 *
 * A guide scrolled to the current time shows the middle of every long
 * programme, and the title lives at the block's start: off-screen, so the block
 * read as an empty box. The scroll position is read in the layout phase, which
 * moves the text without recomposing the grid on every pixel.
 *
 * The measure is cached for the last child constraints: a scroll delta only
 * changes the pin for the cell crossing the viewport edge, so every other cell
 * reuses its placeable and only updates its placement. The cache lives in this
 * modifier's closure, so a recomposition of the owner installs a fresh cache:
 * changed content is never served from it. It is also keyed on the measurable
 * identity, the full child constraints, the density, the font scale and the
 * layout direction, so a structural, configuration or density change re-measures
 * even without a recomposition.
 */
internal fun Modifier.pinToViewport(scroll: ScrollState, startOffset: Dp): Modifier {
    var cachedMeasurable: Measurable? = null
    var cachedConstraints: Constraints? = null
    var cachedDensity = Float.NaN
    var cachedFontScale = Float.NaN
    var cachedDirection: LayoutDirection? = null
    var cachedPlaceable: Placeable? = null
    return this.layout { measurable, constraints ->
        val shift = (scroll.value - startOffset.roundToPx()).coerceAtLeast(0)
        val cap = (constraints.maxWidth - TitleKeepVisible.roundToPx()).coerceAtLeast(0)
        val pinned = shift.coerceAtMost(cap)
        val childConstraints = constraints.copy(
            maxWidth = (constraints.maxWidth - pinned).coerceAtLeast(0),
        )
        val cached = cachedPlaceable
        val placeable = if (
            cached != null &&
            cachedMeasurable === measurable &&
            cachedConstraints == childConstraints &&
            cachedDensity == density &&
            cachedFontScale == fontScale &&
            cachedDirection == layoutDirection
        ) {
            cached
        } else {
            measurable.measure(childConstraints).also {
                cachedMeasurable = measurable
                cachedConstraints = childConstraints
                cachedDensity = density
                cachedFontScale = fontScale
                cachedDirection = layoutDirection
                cachedPlaceable = it
            }
        }
        layout(constraints.maxWidth, placeable.height) { placeable.place(pinned, 0) }
    }
}

/** How much of the title has to stay inside the block for the pin to make sense. */
internal val TitleKeepVisible = 56.dp

/**
 * The inspector at the bottom of the screen: the programme the viewer selected,
 * with the actions that belong to it. It replaces the modal dialog, so the grid
 * stays visible and the times keep their context.
 */
@Composable
private fun ProgramInspector(
    stream: Stream,
    program: EpgProgram,
    isReminded: Boolean,
    isScheduled: Boolean,
    onWatch: () -> Unit,
    onWatchCatchup: (() -> Unit)?,
    isInMultiview: Boolean,
    onToggleMultiview: () -> Unit,
    onToggleReminder: () -> Unit,
    onRemindAndSwitch: () -> Unit,
    onToggleRecording: () -> Unit,
    onDismiss: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val live = now >= program.startUtc && now < program.endUtc
    val shape = RoundedCornerShape(AppRadius.Xxl)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AppSpacing.Sm)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                if (live) {
                    LiveBadge(label = stringResource(R.string.guide_on_air))
                }
                MonoLabel(
                    text = "${TimeFormat.dayLabel(program.startUtc)} · " +
                        "${TimeFormat.range(program.startUtc, program.endUtc)} · " +
                        "${TimeFormat.duration(program.startUtc, program.endUtc)} · " +
                        stream.displayName,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = spoilerTitle(program.title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            program.description?.takeIf { it.isNotBlank() }?.let { description ->
                spoilerDescription(description)?.let { shown ->
                    Text(
                        text = shown,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.width(AppSpacing.Lg))
        // A narrow phone cannot hold five actions on one row: they scroll
        // instead of shrinking below a comfortable touch target.
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            PillButton(
                label = stringResource(R.string.guide_watch),
                icon = Icons.Filled.PlayArrow,
                tone = PillTone.Primary,
                onClick = onWatch,
            )
            onWatchCatchup?.let { catchup ->
                PillButton(
                    label = stringResource(R.string.guide_watch_catchup),
                    icon = Icons.Outlined.History,
                    onClick = catchup,
                )
            }
            PillButton(
                label = stringResource(
                    if (isInMultiview) {
                        AppR.string.guide_multiview_toggle_on
                    } else {
                        AppR.string.guide_multiview_toggle
                    },
                ),
                icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                onClick = onToggleMultiview,
            )
            PillButton(
                label = stringResource(
                    if (isScheduled) R.string.guide_cancel_recording else R.string.guide_record,
                ),
                icon = Icons.Filled.FiberManualRecord,
                onClick = onToggleRecording,
            )
            PillButton(
                label = stringResource(
                    if (isReminded) R.string.reminder_cancel else R.string.reminder_set,
                ),
                icon = Icons.Outlined.Notifications,
                onClick = onToggleReminder,
            )
            if (!isReminded) {
                // The second action is the whole point of the pair: it takes the
                // viewer to the channel when the programme starts.
                PillButton(
                    label = stringResource(R.string.reminder_set_switch),
                    onClick = onRemindAndSwitch,
                )
            }
            IconPill(
                icon = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.action_close),
                onClick = onDismiss,
            )
        }
    }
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

private val ChannelColumnWidth = 168.dp
// A bit denser: more channels visible without shrinking the type.
private val RowHeight = 64.dp
private val TimeAxisHeight = 28.dp

/**
 * Horizontal space given to one minute of guide.
 *
 * 2.2 dp showed six hours at once on a 960 dp television, which left a 30-minute
 * programme 66 dp wide: the title, the times and the bar did not fit and the
 * grid read as a wall of ellipses. 3.2 dp shows the four hours of the reference
 * and gives a half-hour block 96 dp.
 */
private val MinuteWidth = 3.2.dp
