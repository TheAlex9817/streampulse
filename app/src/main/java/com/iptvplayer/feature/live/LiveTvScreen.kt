package com.iptvplayer.feature.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.iptvplayer.R
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.LocalIsTv

@Composable
fun LiveTvScreen(
    onOpenStream: (Stream, Long?) -> Unit,
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val isTv = LocalIsTv.current
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val channelCount by viewModel.channelCount.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()

    val openChannel: (Stream) -> Unit = { stream -> onOpenStream(stream, filters.categoryId) }

    when {
        channelCount == null -> LoadingBox(modifier)

        playlists.isEmpty() -> EmptyState(
            title = stringResource(R.string.state_no_playlist_title),
            message = stringResource(R.string.state_no_playlist_body),
            icon = Icons.Outlined.LiveTv,
            actionLabel = stringResource(R.string.action_add_playlist),
            onAction = onAddPlaylist,
            modifier = modifier,
        )

        channelCount == 0 -> EmptyState(
            title = stringResource(R.string.state_no_channels),
            message = stringResource(R.string.state_no_channels_body),
            modifier = modifier,
        )

        isTv -> Row(modifier = modifier.fillMaxSize()) {
            CategoryRail(
                categories = categories,
                selectedId = filters.categoryId,
                onSelect = viewModel::selectCategory,
                modifier = Modifier
                    .width(RAIL_WIDTH)
                    .fillMaxHeight(),
            )
            VerticalDivider()
            Column(modifier = Modifier.weight(1f)) {
                if (playlists.size > 1) {
                    PlaylistChips(
                        playlists = playlists,
                        selectedId = filters.playlistId,
                        onSelect = viewModel::selectPlaylist,
                    )
                }
                ChannelList(
                    items = channels,
                    nowPlaying = nowPlaying,
                    onChannelClick = openChannel,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Column(modifier = modifier.fillMaxSize()) {
            if (playlists.size > 1) {
                PlaylistChips(
                    playlists = playlists,
                    selectedId = filters.playlistId,
                    onSelect = viewModel::selectPlaylist,
                )
            }
            CategoryChips(
                categories = categories,
                selectedId = filters.categoryId,
                onSelect = viewModel::selectCategory,
            )
            ChannelList(
                items = channels,
                nowPlaying = nowPlaying,
                onChannelClick = openChannel,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChannelList(
    items: LazyPagingItems<Stream>,
    nowPlaying: Map<String, EpgProgram>,
    onChannelClick: (Stream) -> Unit,
    modifier: Modifier = Modifier,
) {
    val refresh = items.loadState.refresh
    when {
        refresh is LoadState.Loading -> LoadingBox(modifier)

        refresh is LoadState.Error -> ErrorState(
            message = refresh.error.message ?: stringResource(R.string.state_error),
            onRetry = { items.retry() },
            retryLabel = stringResource(R.string.action_retry),
            modifier = modifier,
        )

        items.itemCount == 0 -> EmptyState(
            title = stringResource(R.string.state_no_channels),
            modifier = modifier,
        )

        else -> LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(count = items.itemCount, key = { index -> items.peek(index)?.id ?: index }) { index ->
                val stream = items[index]
                if (stream != null) {
                    ChannelRow(
                        stream = stream,
                        program = stream.nowPlayingIn(nowPlaying),
                        onClick = { onChannelClick(stream) },
                    )
                }
            }
        }
    }
}

/** Televisions get a category column: it is the fastest way to move around with a remote. */
@Composable
private fun CategoryRail(
    categories: List<Category>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "all") {
            RailItem(
                label = stringResource(R.string.live_all_categories),
                selected = selectedId == null,
                onClick = { onSelect(null) },
            )
        }
        items(categories, key = { it.id }) { category ->
            RailItem(
                label = category.name,
                selected = category.id == selectedId,
                onClick = { onSelect(category.id) },
            )
        }
    }
}

@Composable
private fun RailItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            .clip(shape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/** Phones and tablets get chips instead: they are one swipe away and need no screen estate. */
@Composable
private fun CategoryChips(
    categories: List<Category>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = selectedId == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(R.string.live_all_categories)) },
            )
        }
        items(categories, key = { it.id }) { category ->
            FilterChip(
                selected = category.id == selectedId,
                onClick = { onSelect(category.id) },
                label = { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun PlaylistChips(
    playlists: List<Playlist>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = selectedId == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(R.string.live_all_playlists)) },
            )
        }
        items(playlists, key = { it.id }) { playlist ->
            FilterChip(
                selected = playlist.id == selectedId,
                onClick = { onSelect(playlist.id) },
                label = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

private val RAIL_WIDTH = 240.dp
