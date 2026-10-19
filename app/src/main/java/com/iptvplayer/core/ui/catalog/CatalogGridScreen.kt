package com.iptvplayer.core.ui.catalog

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.iptvplayer.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.CategoryChips
import com.iptvplayer.core.ui.components.CategoryRail
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.FavouritesFilterChip
import com.iptvplayer.core.ui.components.HeroBanner
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.PlaylistChips
import com.iptvplayer.core.ui.components.PosterCard
import com.iptvplayer.core.ui.theme.LocalIsTv

/**
 * Browsing screen for a poster catalogue (movies, series).
 *
 * It is shared by both features because they only differ in wording, artwork and
 * what a click does. Televisions get a category column, phones get chips.
 */
@Composable
fun CatalogGridScreen(
    viewModel: CatalogBrowserViewModel,
    emptyIcon: ImageVector,
    @StringRes emptyTitle: Int,
    @StringRes emptyBody: Int,
    @StringRes allCategoriesLabel: Int,
    onAddPlaylist: () -> Unit,
    onOpen: (Stream, Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalIsTv.current
    val overscan = if (isTv) 48.dp else 0.dp
    // Vertical overscan is smaller: the bottom already scrolls, and a full 48 dp
    // inset would push the hero off a 540 dp tall screen.
    val verticalOverscan = if (isTv) 24.dp else 0.dp
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    // The hero follows the focused card, like every TV home screen: moving the
    // D-pad swaps the artwork and the title in the banner.
    var focused by remember { mutableStateOf<Stream?>(null) }
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val count by viewModel.itemCount.collectAsStateWithLifecycle()
    val favouriteUids by viewModel.favouriteUids.collectAsStateWithLifecycle()
    val paged = viewModel.items.collectAsLazyPagingItems()

    // A changed filter invalidates the focused card: the hero would otherwise
    // keep showing a title that is no longer on screen.
    LaunchedEffect(filters) {
        focused = null
    }

    val open: (Stream) -> Unit = { stream -> onOpen(stream, filters.categoryId) }
    val allCategories = stringResource(allCategoriesLabel)

    when {
        count == null -> LoadingBox(modifier.padding(horizontal = overscan, vertical = verticalOverscan))

        playlists.isEmpty() -> EmptyState(
            title = stringResource(R.string.state_no_playlist_title),
            message = stringResource(R.string.state_no_playlist_body),
            icon = emptyIcon,
            actionLabel = stringResource(R.string.action_add_playlist),
            onAction = onAddPlaylist,
            modifier = modifier.padding(horizontal = overscan, vertical = verticalOverscan),
        )

        count == 0 -> EmptyState(
            title = stringResource(emptyTitle),
            message = stringResource(emptyBody),
            icon = emptyIcon,
            modifier = modifier.padding(horizontal = overscan, vertical = verticalOverscan),
        )

        isTv -> Row(modifier = modifier.fillMaxSize().padding(horizontal = overscan, vertical = verticalOverscan)) {
            CategoryRail(
                categories = categories,
                selectedId = filters.categoryId,
                allLabel = allCategories,
                onSelect = viewModel::selectCategory,
                modifier = Modifier
                    .width(RAIL_WIDTH)
                    .fillMaxHeight(),
            )
            VerticalDivider()
            Column(modifier = Modifier.weight(1f)) {
                // peek() throws on an empty snapshot, so the guard is not
                // optional: the grid composes before the first page arrives.
                val heroStream = focused ?: if (paged.itemCount > 0) paged.peek(0) else null
                heroStream?.let { hero: Stream ->
                    // A 1080p TV has 540 dp of height: the phone-sized hero plus
                    // the chip stack would leave no room for a whole card row.
                    HeroBanner(
                        stream = hero,
                        onPlay = { onOpen(hero, filters.categoryId) },
                        modifier = Modifier.padding(12.dp),
                        height = TV_HERO_HEIGHT,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                // Favourites and playlist filters share one row so the header
                // stack stays as short as the TV grid needs it to be.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FavouritesFilterChip(
                        selected = filters.favouritesOnly,
                        onToggle = viewModel::toggleFavouritesOnly,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                    if (playlists.size > 1) {
                        PlaylistChips(
                            playlists = playlists,
                            selectedId = filters.playlistId,
                            allLabel = stringResource(R.string.live_all_playlists),
                            onSelect = viewModel::selectPlaylist,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                PosterGrid(
                    paged = paged,
                    favouriteUids = favouriteUids,
                    onToggleFavourite = viewModel::toggleFavourite,
                    onFocused = { focused = it },
                    minCellWidth = TV_CELL_WIDTH,
                    onOpen = open,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Column(modifier = modifier.fillMaxSize()) {
            // peek() throws on an empty snapshot, so the guard is not optional.
            val heroStream = focused ?: if (paged.itemCount > 0) paged.peek(0) else null
            heroStream?.let { hero: Stream ->
                HeroBanner(
                    stream = hero,
                    onPlay = { onOpen(hero, filters.categoryId) },
                    modifier = Modifier.padding(12.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            FavouritesFilterChip(
                selected = filters.favouritesOnly,
                onToggle = viewModel::toggleFavouritesOnly,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            if (playlists.size > 1) {
                PlaylistChips(
                    playlists = playlists,
                    selectedId = filters.playlistId,
                    allLabel = stringResource(R.string.live_all_playlists),
                    onSelect = viewModel::selectPlaylist,
                )
            }
            CategoryChips(
                categories = categories,
                selectedId = filters.categoryId,
                allLabel = allCategories,
                onSelect = viewModel::selectCategory,
            )
            PosterGrid(
                paged = paged,
                favouriteUids = favouriteUids,
                onToggleFavourite = viewModel::toggleFavourite,
                onFocused = { focused = it },
                minCellWidth = PHONE_CELL_WIDTH,
                onOpen = open,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PosterGrid(
    paged: LazyPagingItems<Stream>,
    favouriteUids: Set<String>,
    onToggleFavourite: (Stream) -> Unit,
    onFocused: (Stream) -> Unit,
    minCellWidth: Dp,
    onOpen: (Stream) -> Unit,
    modifier: Modifier = Modifier,
) {
    val refresh = paged.loadState.refresh
    when {
        refresh is LoadState.Loading -> LoadingBox(modifier)

        refresh is LoadState.Error -> ErrorState(
            message = refresh.error.message ?: stringResource(R.string.state_error),
            onRetry = { paged.retry() },
            retryLabel = stringResource(R.string.action_retry),
            modifier = modifier,
        )

        paged.itemCount == 0 -> EmptyState(
            title = stringResource(R.string.state_empty),
            modifier = modifier,
        )

        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minCellWidth),
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(count = paged.itemCount, key = paged.itemKey { it.id }) { index ->
                val stream = paged[index]
                if (stream != null) {
                    PosterCard(
                        title = stream.displayName,
                        posterUrl = stream.logoUrl,
                        onClick = { onOpen(stream) },
                        isFavourite = stream.favouriteKey in favouriteUids,
                        onToggleFavourite = { onToggleFavourite(stream) },
                        onFocused = { onFocused(stream) },
                    )
                }
            }
        }
    }
}

private val RAIL_WIDTH = 240.dp
/**
 * Cell width on a television.
 *
 * The grid fits as many columns as the width allows, so a wide cell means a
 * tall poster: at 200 dp the artwork alone was 390 dp tall and the title of
 * the first row fell below the fold. At 150 dp the row shows five posters and
 * the title is on screen, which is what the viewer needs to tell them apart.
 */
private val TV_CELL_WIDTH = 150.dp
private val PHONE_CELL_WIDTH = 132.dp
private val TV_HERO_HEIGHT = 150.dp
