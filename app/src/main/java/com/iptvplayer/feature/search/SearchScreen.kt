package com.iptvplayer.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.EpgSearchResult
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.components.chipFocusColor
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.components.SectionHeader
import com.iptvplayer.core.ui.modifier.minTouchTarget
import com.iptvplayer.core.ui.modifier.readableWidth
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.feature.live.ChannelRow

/** Which group of results the viewer is looking at. */
private enum class SearchFilter { All, Channels, Programmes, Media }

/**
 * One search box, four result groups: live channels, movies, series and guide
 * programmes.
 *
 * The screen follows the design's hierarchy: a pill search field, one row of
 * filter pills carrying the number of hits per group, and the results as cards —
 * two per row on a television, one on a phone. A group that has nothing to show
 * is not rendered, so a short query never floods the list with empty headers.
 */
@Composable
fun SearchScreen(
    onOpenStream: (Long) -> Unit,
    onOpenSeries: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searching by viewModel.searching.collectAsStateWithLifecycle()
    val settledTerm by viewModel.settledTerm.collectAsStateWithLifecycle()
    val programmes by viewModel.programmes.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()
    val movies = viewModel.movies.collectAsLazyPagingItems()
    val series = viewModel.series.collectAsLazyPagingItems()

    var filter by remember { mutableStateOf(SearchFilter.All) }

    val tooShort = query.trim().length < SearchViewModel.MIN_LENGTH
    val anyLoading = channels.loadState.refresh is LoadState.Loading ||
        movies.loadState.refresh is LoadState.Loading ||
        series.loadState.refresh is LoadState.Loading
    val mediaCount = movies.itemCount + series.itemCount
    val anyResults = channels.itemCount > 0 || mediaCount > 0 || programmes.isNotEmpty()
    // The results lag the keystrokes by the debounce window; "settled" makes
    // sure the message only speaks for the query that was actually searched.
    val nothingFound = searching &&
        !anyLoading &&
        !anyResults &&
        settledTerm == query.trim()
    val wide = LocalWindowWidth.current.isExpanded

    Column(modifier = modifier.fillMaxSize()) {
        // Field and results share one readable measure, centred: a television
        // must not stretch a single search row across the whole room.
        Column(
            modifier = Modifier
                .readableWidth(980.dp)
                .padding(horizontal = AppSpacing.Md)
                .align(Alignment.CenterHorizontally),
        ) {
            SearchField(
                query = query,
                onQueryChange = viewModel::onQueryChange,
                onClear = viewModel::clear,
            )
            if (!tooShort && anyResults) {
                FilterPills(
                    selected = filter,
                    onSelect = { filter = it },
                    channelCount = channels.itemCount,
                    programmeCount = programmes.size,
                    mediaCount = mediaCount,
                )
            }

            when {
                tooShort -> EmptyState(
                    title = stringResource(R.string.search_prompt),
                    icon = Icons.Outlined.Search,
                )

                nothingFound -> EmptyState(
                    title = stringResource(R.string.search_no_results, query.trim()),
                    icon = Icons.Outlined.Search,
                )

                !anyResults && anyLoading -> LoadingBox()

                // A section must not depend on when the pager delivers its
                // first page: keyed on the counts, the grid is rebuilt when a
                // group appears instead of keeping the first empty layout.
                else -> key(channels.itemCount, programmes.size, mediaCount) {
                    LazyVerticalGrid(
                    columns = GridCells.Fixed(if (wide) 2 else 1),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AppSpacing.Lg),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                ) {
                    val showChannels = channels.itemCount > 0 &&
                        (filter == SearchFilter.All || filter == SearchFilter.Channels)
                    if (showChannels) {
                        item(key = "channels_header", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(stringResource(R.string.search_channels))
                        }
                        items(
                            count = channels.itemCount,
                            key = channels.itemKey { it.id },
                        ) { index ->
                            val stream = channels[index]
                            if (stream != null) {
                                ChannelRow(
                                    stream = stream,
                                    program = null,
                                    showProgress = false,
                                    onClick = { onOpenStream(stream.id) },
                                )
                            }
                        }
                    }
                    if (programmes.isNotEmpty() &&
                        (filter == SearchFilter.All || filter == SearchFilter.Programmes)
                    ) {
                        item(key = "programmes_header", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(stringResource(R.string.search_programmes))
                        }
                        items(
                            items = programmes,
                            key = { "programme-${it.program.id}" },
                            span = { GridItemSpan(maxLineSpan) },
                        ) { result ->
                            ProgrammeResult(
                                result = result,
                                onClick = { onOpenStream(result.streamId) },
                            )
                        }
                    }
                    val showMovies = movies.itemCount > 0 &&
                        (filter == SearchFilter.All || filter == SearchFilter.Media)
                    if (showMovies) {
                        item(key = "movies_header", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(stringResource(R.string.search_movies))
                        }
                        items(
                            count = movies.itemCount,
                            key = movies.itemKey { it.id },
                        ) { index ->
                            val stream = movies[index]
                            if (stream != null) {
                                MediaResult(
                                    stream = stream,
                                    kindLabel = stringResource(R.string.search_kind_movie),
                                    placeholderIcon = Icons.Outlined.Movie,
                                    onClick = { onOpenStream(stream.id) },
                                )
                            }
                        }
                    }
                    val showSeries = series.itemCount > 0 &&
                        (filter == SearchFilter.All || filter == SearchFilter.Media)
                    if (showSeries) {
                        item(key = "series_header", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(stringResource(R.string.search_series))
                        }
                        items(
                            count = series.itemCount,
                            key = series.itemKey { it.id },
                        ) { index ->
                            val stream = series[index]
                            if (stream != null) {
                                MediaResult(
                                    stream = stream,
                                    kindLabel = stringResource(R.string.search_kind_series),
                                    placeholderIcon = Icons.Outlined.VideoLibrary,
                                    onClick = { onOpenSeries(stream.id) },
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

/**
 * The search field of the design: a pill of surface-container with an accent
 * icon, not a boxed Material field. It keeps the D-pad story intact; on a
 * television OK opens the keyboard, as it did before.
 */
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(AppRadius.PillShape)
                        .tvFocusable(AppRadius.PillShape, borderColor = MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onClear),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        placeholder = {
            Text(
                text = stringResource(R.string.search_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = AppRadius.PillShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm)
            // A text field eats the arrow keys for the caret, so on a television
            // the viewer would be stuck between the tabs and the results: Up
            // hands focus back to the shell, Down to the first result. Left and
            // right stay with the caret, which is what they are for while typing.
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> {
                        focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                        true
                    }
                    Key.DirectionDown -> {
                        focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                        true
                    }
                    else -> false
                }
            },
    )
}

/** One pill per result group, with the number of hits it would show. */
@Composable
private fun FilterPills(
    selected: SearchFilter,
    onSelect: (SearchFilter) -> Unit,
    channelCount: Int,
    programmeCount: Int,
    mediaCount: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Xs),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        FilterPill(
            label = stringResource(R.string.search_filter_all, channelCount + programmeCount + mediaCount),
            selected = selected == SearchFilter.All,
            onClick = { onSelect(SearchFilter.All) },
        )
        if (channelCount > 0) {
            FilterPill(
                label = stringResource(R.string.search_channels) + " ($channelCount)",
                selected = selected == SearchFilter.Channels,
                onClick = { onSelect(SearchFilter.Channels) },
            )
        }
        if (programmeCount > 0) {
            FilterPill(
                label = stringResource(R.string.search_programmes) + " ($programmeCount)",
                selected = selected == SearchFilter.Programmes,
                onClick = { onSelect(SearchFilter.Programmes) },
            )
        }
        if (mediaCount > 0) {
            FilterPill(
                label = stringResource(R.string.search_filter_media) + " ($mediaCount)",
                selected = selected == SearchFilter.Media,
                onClick = { onSelect(SearchFilter.Media) },
            )
        }
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .minTouchTarget()
            .clip(AppRadius.PillShape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            )
            .then(
                if (selected) {
                    Modifier
                } else {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, AppRadius.PillShape)
                },
            )
            .tvFocusable(AppRadius.PillShape, borderColor = chipFocusColor(selected))
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
        )
    }
}

/**
 * A movie or a series in the results: artwork, name and what kind of thing it is.
 * It is a card so it sits beside a channel card in the same two-column grid.
 */
@Composable
private fun MediaResult(
    stream: Stream,
    kindLabel: String,
    placeholderIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .minTouchTarget()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .tvFocusable(shape, scale = 1f, borderColor = MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Md, vertical = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(AppRadius.Md))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(AppRadius.Md)),
            contentAlignment = Alignment.Center,
        ) {
            if (stream.effectiveLogoUrl.isNullOrBlank()) {
                Icon(
                    imageVector = placeholderIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            } else {
                AsyncImage(
                    model = stream.effectiveLogoUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stream.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MonoLabel(text = kindLabel)
        }
    }
}

/**
 * A guide hit: the programme, when it airs and on which channel. The design's
 * "remind me" button is not here because searching does not own the reminders;
 * opening the programme still takes the viewer to its channel.
 */
@Composable
private fun ProgrammeResult(
    result: EpgSearchResult,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .tvFocusable(shape, scale = 1f, borderColor = MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Md, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = result.program.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MonoLabel(
                text = "${com.iptvplayer.core.common.TimeFormat.range(result.program.startUtc, result.program.endUtc)}" +
                    "  ·  " + result.channelName,
            )
        }
        Spacer(Modifier.width(AppSpacing.Sm))
        MonoLabel(
            text = stringResource(R.string.search_kind_programme),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
