package com.iptvplayer.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.ui.modifier.minTouchTarget
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing

/**
 * Category and playlist filters, shared by every browsing screen (movies,
 * series).
 *
 * Televisions get a vertical column — it is the fastest way to move around with
 * a remote — while phones get chips, which need no screen estate. Both use the
 * same pill: a tonal container with a hairline edge, filled with the accent when
 * selected.
 */

/**
 * Chip colours for the Material chips that live outside this file (the settings
 * pickers). They follow the same rule as [AppChip]: tonal when idle, the accent
 * when selected.
 */
@Composable
fun appChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    labelColor = MaterialTheme.colorScheme.onSurface,
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
)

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
                label = category.customName ?: category.name,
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
    val shape = RoundedCornerShape(AppRadius.Md)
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
            .minTouchTarget()
            .clip(shape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.Transparent
                },
            )
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/**
 * The chip of the design system. Kept as one composable so the favourites chip
 * and the category chips cannot drift apart.
 */
@Composable
private fun AppChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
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
            .tvFocusable(AppRadius.PillShape, borderColor = MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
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
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        item(key = "all") {
            AppChip(
                label = allLabel,
                selected = selectedId == null,
                onClick = { onSelect(null) },
            )
        }
        items(categories, key = { it.id }) { category ->
            AppChip(
                label = category.customName ?: category.name,
                selected = category.id == selectedId,
                onClick = { onSelect(category.id) },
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
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        item(key = "all") {
            AppChip(
                label = allLabel,
                selected = selectedId == null,
                onClick = { onSelect(null) },
            )
        }
        items(playlists, key = { it.id }) { playlist ->
            AppChip(
                label = playlist.name,
                selected = playlist.id == selectedId,
                onClick = { onSelect(playlist.id) },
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
    AppChip(
        label = stringResource(R.string.favourite_filter),
        selected = selected,
        icon = if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder,
        onClick = onToggle,
        modifier = modifier,
    )
}
