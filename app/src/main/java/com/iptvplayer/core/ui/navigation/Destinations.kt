package com.iptvplayer.core.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.iptvplayer.R
import kotlinx.serialization.Serializable

// --------------------------------------------------------------- top level

@Serializable
data object LiveRoute

@Serializable
data object GuideRoute

@Serializable
data object SearchRoute

@Serializable
data object PlaylistsRoute

@Serializable
data object SettingsRoute

// ------------------------------------------------------------------ nested

@Serializable
data object AddPlaylistRoute

/**
 * Full screen playback. [categoryId] is the filter the user was browsing, so
 * zapping stays inside the list they were looking at (`null` means "all channels
 * of the playlist").
 */
@Serializable
data class PlayerRoute(
    val streamId: Long,
    val categoryId: Long? = null,
)

/** Destinations that get an entry in the navigation bar / rail. */
enum class TopLevelDestination(
    val route: Any,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Live(LiveRoute, R.string.nav_live, Icons.Outlined.LiveTv, Icons.Filled.LiveTv),
    Guide(GuideRoute, R.string.nav_guide, Icons.Outlined.DateRange, Icons.Filled.DateRange),
    Search(SearchRoute, R.string.nav_search, Icons.Outlined.Search, Icons.Filled.Search),
    Playlists(
        PlaylistsRoute,
        R.string.nav_playlists,
        Icons.AutoMirrored.Outlined.PlaylistPlay,
        Icons.AutoMirrored.Filled.PlaylistPlay,
    ),
    Settings(SettingsRoute, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
}
