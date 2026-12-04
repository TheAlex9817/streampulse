package com.iptvplayer.feature.live

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.CategoryChips
import com.iptvplayer.core.ui.components.CategoryRail
import com.iptvplayer.core.ui.components.CategoryRailWidth
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.FavouritesFilterChip
import com.iptvplayer.core.ui.components.HeroBanner
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.PlaylistChips
import com.iptvplayer.core.ui.theme.LocalIsTv

@Composable
fun LiveTvScreen(
    onOpenStream: (Stream, Long?) -> Unit,
    onOpenMultiview: (Long?, Long?) -> Unit,
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val isTv = LocalIsTv.current
    val overscan = if (isTv) 48.dp else 0.dp
    // A smaller vertical inset: only the top of the rail and of the chip stack
    // would ever be clipped, and the list already scrolls past the bottom.
    val verticalOverscan = if (isTv) 24.dp else 0.dp
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val channelCount by viewModel.channelCount.collectAsStateWithLifecycle()
    val favouriteUids by viewModel.favouriteUids.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()

    val openChannel: (Stream) -> Unit = { stream -> onOpenStream(stream, filters.categoryId) }
    val allCategories = stringResource(R.string.live_all_categories)
    val allPlaylists = stringResource(R.string.live_all_playlists)

    var mappingStream by remember { mutableStateOf<Stream?>(null) }
    var availableChannels by remember { mutableStateOf<List<String>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(mappingStream) {
        availableChannels = mappingStream?.let { viewModel.availableEpgChannels(it.playlistId) } ?: emptyList()
    }

    mappingStream?.let { stream ->
        EpgMappingDialog(
            stream = stream,
            availableChannels = availableChannels,
            // Reuse the now-playing map: one DAO query per guide channel is
            // wasted work, the map is already keyed the same way.
            currentProgram = { id -> nowPlaying[EpgProgram.mapKey(stream.playlistId, id)] },
            onPick = { key -> viewModel.mapEpg(stream.id, key); mappingStream = null },
            onClear = { viewModel.mapEpg(stream.id, null); mappingStream = null },
            onDismiss = { mappingStream = null },
        )
    }

    when {
        channelCount == null -> LoadingBox(modifier.padding(horizontal = overscan, vertical = verticalOverscan))

        playlists.isEmpty() -> EmptyState(
            title = stringResource(R.string.state_no_playlist_title),
            message = stringResource(R.string.state_no_playlist_body),
            icon = Icons.Outlined.LiveTv,
            actionLabel = stringResource(R.string.action_add_playlist),
            onAction = onAddPlaylist,
            modifier = modifier.padding(horizontal = overscan, vertical = verticalOverscan),
        )

        channelCount == 0 -> EmptyState(
            title = stringResource(R.string.state_no_channels),
            message = stringResource(R.string.state_no_channels_body),
            modifier = modifier.padding(horizontal = overscan, vertical = verticalOverscan),
        )

        isTv -> Row(modifier = modifier.fillMaxSize().padding(horizontal = overscan, vertical = verticalOverscan)) {
            CategoryRail(
                categories = categories,
                selectedId = filters.categoryId,
                allLabel = allCategories,
                onSelect = viewModel::selectCategory,
                modifier = Modifier
                    .width(CategoryRailWidth)
                    .fillMaxHeight(),
            )
            VerticalDivider(modifier = Modifier.fillMaxHeight())
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    FavouritesFilterChip(
                        selected = filters.favouritesOnly,
                        onToggle = viewModel::toggleFavouritesOnly,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    MultiviewButton {
                        onOpenMultiview(filters.playlistId, filters.categoryId)
                    }
                }
                if (playlists.size > 1) {
                    PlaylistChips(
                        playlists = playlists,
                        selectedId = filters.playlistId,
                        allLabel = allPlaylists,
                        onSelect = viewModel::selectPlaylist,
                    )
                }
                ChannelList(
                    items = channels,
                    nowPlaying = nowPlaying,
                    favouriteUids = favouriteUids,
                    onChannelClick = openChannel,
                    onToggleFavourite = viewModel::toggleFavourite,
                    onMapEpg = { stream -> mappingStream = stream },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                FavouritesFilterChip(
                    selected = filters.favouritesOnly,
                    onToggle = viewModel::toggleFavouritesOnly,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                MultiviewButton {
                    onOpenMultiview(filters.playlistId, filters.categoryId)
                }
            }
            if (playlists.size > 1) {
                PlaylistChips(
                    playlists = playlists,
                    selectedId = filters.playlistId,
                    allLabel = allPlaylists,
                    onSelect = viewModel::selectPlaylist,
                )
            }
            CategoryChips(
                categories = categories,
                selectedId = filters.categoryId,
                allLabel = allCategories,
                onSelect = viewModel::selectCategory,
            )
            ChannelList(
                items = channels,
                nowPlaying = nowPlaying,
                favouriteUids = favouriteUids,
                onChannelClick = openChannel,
                onToggleFavourite = viewModel::toggleFavourite,
                onMapEpg = { stream -> mappingStream = stream },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChannelList(
    items: LazyPagingItems<Stream>,
    nowPlaying: Map<String, EpgProgram>,
    favouriteUids: Set<String>,
    onChannelClick: (Stream) -> Unit,
    onToggleFavourite: (Stream) -> Unit,
    onMapEpg: (Stream) -> Unit,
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
            items(count = items.itemCount, key = items.itemKey { it.id }) { index ->
                val stream = items[index]
                if (stream != null) {
                    ChannelRow(
                        stream = stream,
                        program = stream.nowPlayingIn(nowPlaying),
                        onClick = { onChannelClick(stream) },
                        onMapEpg = if (stream.nowPlayingIn(nowPlaying) == null) onMapEpg else null,
                        isFavourite = stream.favouriteKey in favouriteUids,
                        onToggleFavourite = { onToggleFavourite(stream) },
                    )
                }
            }
        }
    }
}


@Composable
private fun MultiviewButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Outlined.GridView,
            contentDescription = stringResource(R.string.multiview_open),
        )
    }
}
