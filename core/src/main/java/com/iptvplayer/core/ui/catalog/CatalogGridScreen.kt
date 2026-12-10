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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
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
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.WindowWidth
import com.iptvplayer.core.ui.components.CategoryChips
import com.iptvplayer.core.ui.components.CategoryRail
import com.iptvplayer.core.ui.components.CategoryRailWidth
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.FavouritesFilterChip
import com.iptvplayer.core.ui.components.HeroBanner
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.PlaylistChips
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.components.PosterCard
import com.iptvplayer.core.ui.theme.AppSpacing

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
    val window = LocalWindowWidth.current
    val overscan = if (window.isExpanded) 48.dp else 0.dp
    // Vertical overscan is smaller: the bottom already scrolls, and a full 48 dp
    // inset would push the hero off a 540 dp tall screen.
    val verticalOverscan = if (window.isExpanded) 24.dp else 0.dp
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    // The hero follows the focused card, like every TV home screen: moving the
    // D-pad swaps the artwork and the title in the banner.
    // Held as a raw state and read only inside HeroSection: a focus move then
    // recomposes the banner, not this whole screen (rail, chips, grid).
    val focused = remember { mutableStateOf<Stream?>(null) }
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val count by viewModel.itemCount.collectAsStateWithLifecycle()
    val favouriteUids by viewModel.favouriteUids.collectAsStateWithLifecycle()
    val artworkPosters by viewModel.artworkPosters.collectAsStateWithLifecycle()
    val paged = viewModel.items.collectAsLazyPagingItems()

    // The grid asks for the posters of the items it has loaded; without a TMDB
    // key in Settings the view model answers nothing.
    LaunchedEffect(paged) {
        snapshotFlow { paged.itemSnapshotList.items }
            .collect { items -> viewModel.ensureArtwork(items.filterNotNull()) }
    }

    // A changed filter invalidates the focused card: the hero would otherwise
    // keep showing a title that is no longer on screen.
    LaunchedEffect(filters) {
        focused.value = null
    }

    val open: (Stream) -> Unit = { stream -> onOpen(stream, filters.categoryId) }
    val allCategories = stringResource(allCategoriesLabel)
    // A poster carries two facts and nothing else: the picture the channel name
    // promises and the genre the provider filed it under.
    val categoryNames = remember(categories) {
        categories.associate { it.id to (it.customName ?: it.name) }
    }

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

        // Only the expanded class is television-sized; a tablet keeps the
        // chip layout, whose filter rows scroll instead of pinning a column.
        window.isExpanded -> Row(modifier = modifier.fillMaxSize().padding(horizontal = overscan, vertical = verticalOverscan)) {
            CategoryRail(
                categories = categories,
                selectedId = filters.categoryId,
                allLabel = allCategories,
                onSelect = viewModel::selectCategory,
                modifier = Modifier
                    .width(CategoryRailWidth)
                    .fillMaxHeight(),
            )
            // Fill the rail's height explicitly: without it the divider stops
            // wherever the platform default leaves it.
            VerticalDivider(modifier = Modifier.fillMaxHeight())
            Column(modifier = Modifier.weight(1f)) {
                HeroSection(
                    paged = paged,
                    focused = focused,
                    window = window,
                    categoryId = filters.categoryId,
                    artwork = artworkPosters,
                    categoryNames = categoryNames,
                    onOpen = onOpen,
                )
                // Favourites, playlist and poster filters share one row so the
                // header stack stays as short as the TV grid needs it to be.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FavouritesFilterChip(
                        selected = filters.favouritesOnly,
                        onToggle = viewModel::toggleFavouritesOnly,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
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
                    count?.let {
                        MonoLabel(
                            text = stringResource(R.string.catalog_item_count, "%,d".format(it)),
                            modifier = Modifier.padding(horizontal = AppSpacing.Md),
                        )
                    }
                }
                PosterGrid(
                    paged = paged,
                    favouriteUids = favouriteUids,
                    artwork = artworkPosters,
                    onToggleFavourite = viewModel::toggleFavourite,
                    onFocused = { focused.value = it },
                    minCellWidth = posterCellWidthOf(window),
                    categoryNames = categoryNames,
                    onOpen = open,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Column(modifier = modifier.fillMaxSize()) {
            HeroSection(
                paged = paged,
                focused = focused,
                window = window,
                categoryId = filters.categoryId,
                artwork = artworkPosters,
                categoryNames = categoryNames,
                onOpen = onOpen,
            )
            if (playlists.size > 1) {
                PlaylistChips(
                    playlists = playlists,
                    selectedId = filters.playlistId,
                    allLabel = stringResource(R.string.live_all_playlists),
                    onSelect = viewModel::selectPlaylist,
                )
            }
            // The favourites toggle is one of the chips, not a floating row:
            // it sits first in the scroll and the categories flow beside it.
            if (categories.isEmpty()) {
                FavouritesFilterChip(
                    selected = filters.favouritesOnly,
                    onToggle = viewModel::toggleFavouritesOnly,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FavouritesFilterChip(
                        selected = filters.favouritesOnly,
                        onToggle = viewModel::toggleFavouritesOnly,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                    )
                    CategoryChips(
                        categories = categories,
                        selectedId = filters.categoryId,
                        allLabel = allCategories,
                        onSelect = viewModel::selectCategory,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            PosterGrid(
                paged = paged,
                favouriteUids = favouriteUids,
                artwork = artworkPosters,
                onToggleFavourite = viewModel::toggleFavourite,
                onFocused = { focused.value = it },
                minCellWidth = posterCellWidthOf(window),
                categoryNames = categoryNames,
                onOpen = open,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * The banner above the grid. It is the only composable that reads [focused], so
 * a D-pad move recomposes this section alone instead of the whole screen.
 */
@Composable
private fun HeroSection(
    paged: LazyPagingItems<Stream>,
    focused: MutableState<Stream?>,
    window: WindowWidth,
    categoryId: Long?,
    artwork: Map<Long, String>,
    categoryNames: Map<Long, String>,
    onOpen: (Stream, Long?) -> Unit,
) {
    // peek() throws on an empty snapshot, so the guard is not optional: the
    // grid composes before the first page arrives.
    val heroStream = focused.value ?: if (paged.itemCount > 0) paged.peek(0) else null
    heroStream?.let { hero: Stream ->
        // A 1080p TV has 540 dp of height: the phone-sized hero plus the chip
        // stack would leave no room for a whole card row.
        HeroBanner(
            stream = hero,
            onPlay = { onOpen(hero, categoryId) },
            modifier = Modifier.padding(12.dp),
            height = heroHeightOf(window),
            posterUrl = artwork[hero.id],
            subtitle = hero.categoryId?.let { categoryNames[it] },
            quality = com.iptvplayer.core.player.ChannelQuality.estimate(hero.displayName),
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PosterGrid(
    paged: LazyPagingItems<Stream>,
    favouriteUids: Set<String>,
    artwork: Map<Long, String>,
    onToggleFavourite: (Stream) -> Unit,
    onFocused: (Stream) -> Unit,
    minCellWidth: Dp,
    categoryNames: Map<Long, String>,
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
                        posterUrl = artwork[stream.id] ?: stream.effectiveLogoUrl,
                        subtitle = factsOf(stream, categoryNames),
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

/**
 * Cell width of a poster card for a window width class.
 *
 * The card height drives this: artwork keeps the poster 2:3 ratio, and the
 * title below it must be fully visible on the first row, not clipped by the
 * fold. The header stack above the grid is fixed per class, so the widest
 * legal cell follows from plain arithmetic.
 *
 * Expanded (a 1080p television is 540 dp tall at 2x density):
 *   540 − 48 overscan − 174 hero (150 + 2 × 12) − 8 spacer − 34 filter row
 *   = 276 dp for the grid; minus its 12 dp top padding = 264 dp for the card.
 *   A card is 12 vertical padding + (w − 12) artwork + 8 + 2 title lines
 *   (titleSmall 20sp × 1.2 tv scale = 24 per line):
 *     20 + (w − 12) × 1.5 + 48.
 *   w = 150 → 275 dp card: 13 dp past the fold, so the title was clipped.
 *   w = 128 → 242 dp card, 20 dp of margin, and 5 × 128 + 4 × 12 = 688 dp of
 *   columns still fit the ~712 dp of content width: five posters as before.
 *
 * Compact and Medium are narrower so a phone stays at 2–4 columns and the
 * titles are not the widest thing on the row.
 */
fun posterCellWidthOf(window: WindowWidth): Dp = when (window) {
    WindowWidth.Compact -> 108.dp
    WindowWidth.Medium -> 132.dp
    WindowWidth.Expanded -> 128.dp
}

/**
 * The one line of facts under a poster: the picture its name promises and the
 * genre the provider filed it under. Nothing is invented; a stream without either
 * keeps the line empty.
 */
private fun factsOf(stream: Stream, categoryNames: Map<Long, String>): String? = listOfNotNull(
    com.iptvplayer.core.player.ChannelQuality.estimate(stream.displayName)?.let { "≈ $it" },
    stream.categoryId?.let { categoryNames[it] },
).joinToString(" · ").ifBlank { null }

/**
 * Hero height per window width class: a wide short banner on a television,
 * a compact block on a phone or tablet.
 */
fun heroHeightOf(window: WindowWidth): Dp = when (window) {
    WindowWidth.Compact, WindowWidth.Medium -> 180.dp
    WindowWidth.Expanded -> 150.dp
}
