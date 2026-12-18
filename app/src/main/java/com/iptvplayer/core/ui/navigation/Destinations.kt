package com.iptvplayer.core.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector
import com.iptvplayer.core.R
import kotlinx.serialization.Serializable

// --------------------------------------------------------------- top level

@Serializable
data object LiveRoute

@Serializable
data object MoviesRoute

@Serializable
data object SeriesRoute

@Serializable
data object GuideRoute

@Serializable
data object SearchRoute

@Serializable
data object PlaylistsRoute

@Serializable
data object SettingsRoute

@Serializable
data object RemoteRoute

@Serializable
data object ProfilesRoute

// ------------------------------------------------------------------ nested

@Serializable
data object AddPlaylistRoute

/**
 * Full screen playback. [categoryId] is the filter the user was browsing, so
 * zapping stays inside the list they were looking at (`null` means "all channels
 * of the playlist").
 */
/**
 * Two to four live channels playing at once. [categoryId] seeds the grid with
 * the category the viewer was browsing; all of them can be swapped.
 */
@Serializable
data class MultiviewRoute(
    val playlistId: Long? = null,
    val categoryId: Long? = null,
    /**
     * Comma-separated live stream ids picked from the guide. Null/blank keeps
     * the persisted mosaic instead of replacing it.
     */
    val streamIds: String? = null,
)

/** Canonical wire form of the guide's selected channels in the route. */
fun encodeMultiviewStreamIds(ids: List<Long>): String =
    ids.asSequence().filter { it > 0L }.distinct().joinToString(",")

/** Reads the selected channel ids from a [MultiviewRoute], dropping bad tokens. */
fun decodeMultiviewStreamIds(raw: String?): List<Long> =
    raw.orEmpty()
        .split(',')
        .mapNotNull { it.trim().toLongOrNull() }
        .filter { it > 0L }
        .distinct()

@Serializable
data class PlayerRoute(
    val streamId: Long,
    val categoryId: Long? = null,
    /** When set, play the provider archive of this programme instead of the live stream. */
    val catchupStartUtc: Long? = null,
    val catchupEndUtc: Long? = null,
)

/**
 * Playback of one episode of a series. Episodes are not streams: they are stored
 * separately and only exist for providers that publish a series tree (Xtream),
 * which is why they get their own route.
 */
@Serializable
data class PlayerEpisodeRoute(
    val episodeId: Long,
)

/** The episode list of one series: seasons, episodes and the play actions. */
@Serializable
data class SeriesDetailRoute(
    val seriesId: Long,
)

/**
 * Destinations that get an entry in the navigation bar / rail.
 *
 * [primary] marks the sections a viewer switches between while watching: they own
 * the bottom bar on phones. The rest are configuration, and live one level up on
 * phones (rail entries on TV, top bar actions otherwise) so the bar never has to
 * squeeze seven items onto a phone screen.
 */
enum class TopLevelDestination(
    val route: Any,
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val primary: Boolean = false,
) {
    Live(LiveRoute, R.string.nav_live, Icons.Outlined.LiveTv, Icons.Filled.LiveTv, primary = true),
    // The order of the primary entries is the order of the shell tabs, and it is
    // the one the design system fixes: Live TV, Guía, Películas, Series, Buscar.
    Guide(GuideRoute, R.string.nav_guide, Icons.Outlined.DateRange, Icons.Filled.DateRange, primary = true),
    Movies(MoviesRoute, R.string.nav_movies, Icons.Outlined.Movie, Icons.Filled.Movie, primary = true),
    Series(SeriesRoute, R.string.nav_series, Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary, primary = true),
    Search(SearchRoute, R.string.nav_search, Icons.Outlined.Search, Icons.Filled.Search, primary = true),
    Playlists(
        PlaylistsRoute,
        R.string.nav_playlists,
        Icons.AutoMirrored.Outlined.PlaylistPlay,
        Icons.AutoMirrored.Filled.PlaylistPlay,
    ),
    Settings(SettingsRoute, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
    Remote(
        RemoteRoute,
        R.string.nav_remote,
        Icons.Outlined.SettingsRemote,
        Icons.Filled.SettingsRemote,
    ),
}
