package com.iptvplayer.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.ui.modifier.tvFocusable

/**
 * Chip colours that keep the app accent.
 *
 * Material picks the secondary container for a selected chip, and the secondary
 * of this palette is amber: the selection of a filter ended up in a different
 * colour than the selection of the navigation.
 */
@Composable
fun appChipColors(): androidx.compose.material3.SelectableChipColors = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
)

/**
 * Category and playlist filters, shared by every browsing screen (live TV,
 * movies, series).
 *
 * Televisions get a vertical column — it is the fastest way to move around with
 * a remote — while phones get chips, which need no screen estate.
 */

/**
 * Width of the vertical filter column on a television.
 *
 * The column used to take 240 dp, a third of a 1920 dp screen, and the items
 * wrapped over two lines. 176 dp keeps the names on one line and gives the
 * content back the room.
 */
val CategoryRailWidth = 176.dp

@Composable
fun CategoryRail(
    categories: List<Category>,
    selectedId: Long?,
    allLabel: String,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "all") {
            CategoryRailItem(
                label = allLabel,
                selected = selectedId == null,
                onClick = { onSelect(null) },
            )
        }
        items(categories, key = { it.id }) { category ->
            CategoryRailItem(
                label = category.name,
                selected = category.id == selectedId,
                onClick = { onSelect(category.id) },
            )
        }
    }
}

@Composable
private fun CategoryRailItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text = label,
        style = MaterialTheme.typography.bodyLarge,
        color = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            .clip(shape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    androidx.compose.ui.graphics.Color.Transparent
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

@Composable
fun CategoryChips(
    categories: List<Category>,
    selectedId: Long?,
    allLabel: String,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = selectedId == null,
                onClick = { onSelect(null) },
                label = { Text(allLabel) },
                colors = appChipColors(),
            )
        }
        items(categories, key = { it.id }) { category ->
            FilterChip(
                selected = category.id == selectedId,
                onClick = { onSelect(category.id) },
                label = { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = appChipColors(),
            )
        }
    }
}

/** Only shown when a second playlist exists: with one playlist the filter is noise. */
@Composable
fun PlaylistChips(
    playlists: List<Playlist>,
    selectedId: Long?,
    allLabel: String,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = selectedId == null,
                onClick = { onSelect(null) },
                label = { Text(allLabel) },
                colors = appChipColors(),
            )
        }
        items(playlists, key = { it.id }) { playlist ->
            FilterChip(
                selected = playlist.id == selectedId,
                onClick = { onSelect(playlist.id) },
                label = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = appChipColors(),
            )
        }
    }
}

/**
 * A single chip that toggles "favourites only" filtering. Shown above the
 * category filter so it applies to whatever category is selected.
 */
@Composable
fun FavouritesFilterChip(
    selected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onToggle,
        label = { Text(stringResource(R.string.favourite_filter)) },
        colors = appChipColors(),
        leadingIcon = {
            Icon(
                imageVector = if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        },
        modifier = modifier,
    )
}
