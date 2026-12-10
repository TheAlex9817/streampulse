package com.iptvplayer.feature.search

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.EpgSearchResult
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.WindowWidth
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.modifier.readableWidth
import com.iptvplayer.feature.live.ChannelRow

/**
 * One search box, four result groups: live channels, movies, series and guide
 * programmes. Each group is a section and only appears when it has something to
 * show, so a short query never floods the list with empty headers.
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

    val tooShort = query.trim().length < SearchViewModel.MIN_LENGTH
    val anyLoading = channels.loadState.refresh is LoadState.Loading ||
        movies.loadState.refresh is LoadState.Loading ||
        series.loadState.refresh is LoadState.Loading
    val anyResults = channels.itemCount > 0 || movies.itemCount > 0 ||
        series.itemCount > 0 || programmes.isNotEmpty()
    // The results lag the keystrokes by the debounce window; "settled" makes
    // sure the message only speaks for the query that was actually searched.
    val nothingFound = searching &&
        !anyLoading &&
        !anyResults &&
        settledTerm == query.trim()

    Column(modifier = modifier.fillMaxSize()) {
        // Field and results share one readable measure, centred: a television
        // must not stretch a single search row across the whole room.
        Column(
            modifier = Modifier
                .readableWidth()
                .align(Alignment.CenterHorizontally),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onQueryChange,
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = viewModel::clear) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.action_close),
                            )
                        }
                    }
                },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )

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

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    if (channels.itemCount > 0) {
                        item(key = "channels_header") {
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
                    if (movies.itemCount > 0) {
                        item(key = "movies_header") {
                            SectionHeader(stringResource(R.string.search_movies))
                        }
                        items(
                            count = movies.itemCount,
                            key = movies.itemKey { it.id },
                        ) { index ->
                            val stream = movies[index]
                            if (stream != null) {
                                StreamResult(
                                    stream = stream,
                                    kindLabel = stringResource(R.string.search_kind_movie),
                                    placeholderIcon = Icons.Outlined.Movie,
                                    onClick = { onOpenStream(stream.id) },
                                )
                            }
                        }
                    }
                    if (series.itemCount > 0) {
                        item(key = "series_header") {
                            SectionHeader(stringResource(R.string.search_series))
                        }
                        items(
                            count = series.itemCount,
                            key = series.itemKey { it.id },
                        ) { index ->
                            val stream = series[index]
                            if (stream != null) {
                                StreamResult(
                                    stream = stream,
                                    kindLabel = stringResource(R.string.search_kind_series),
                                    placeholderIcon = Icons.Outlined.VideoLibrary,
                                    onClick = { onOpenSeries(stream.id) },
                                )
                            }
                        }
                    }
                    if (programmes.isNotEmpty()) {
                        item(key = "programmes_header") {
                            SectionHeader(stringResource(R.string.search_programmes))
                        }
                        items(programmes, key = { "programme-${it.program.id}" }) { result ->
                            ProgrammeResult(
                                result = result,
                                onClick = { onOpenStream(result.streamId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    // The width class, not the isTv flag: a wide tablet reads better with the
    // same slightly larger header as a television.
    val wide = LocalWindowWidth.current != WindowWidth.Compact
    Text(
        text = title,
        style = if (wide) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun StreamResult(
    stream: Stream,
    kindLabel: String,
    placeholderIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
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
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = kindLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ProgrammeResult(
    result: EpgSearchResult,
    onClick: () -> Unit,
) {
    ChannelRow(
        name = result.channelName,
        logoUrl = result.channelLogoUrl,
        channelNumber = null,
        program = result.program,
        onClick = onClick,
        showProgress = false,
    )
}
