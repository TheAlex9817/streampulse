package com.iptvplayer.core.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.iptvplayer.feature.guide.GuideScreen
import com.iptvplayer.feature.live.LiveTvScreen
import com.iptvplayer.feature.player.PlayerScreen
import com.iptvplayer.feature.playlists.AddPlaylistScreen
import com.iptvplayer.feature.playlists.PlaylistsScreen
import com.iptvplayer.feature.search.SearchScreen
import com.iptvplayer.feature.settings.SettingsScreen

@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = LiveRoute,
        modifier = modifier,
    ) {
        composable<LiveRoute> {
            LiveTvScreen(
                onOpenStream = { stream, categoryId ->
                    navController.navigate(PlayerRoute(stream.id, categoryId))
                },
                onAddPlaylist = { navController.navigate(AddPlaylistRoute) },
            )
        }

        composable<GuideRoute> {
            GuideScreen(
                onOpenStream = { stream ->
                    navController.navigate(PlayerRoute(stream.id, stream.categoryId))
                },
                onAddPlaylist = { navController.navigate(AddPlaylistRoute) },
            )
        }

        composable<SearchRoute> {
            SearchScreen(
                // Search results do not belong to a browsed category, so zapping
                // walks the whole playlist.
                onOpenStream = { streamId -> navController.navigate(PlayerRoute(streamId)) },
            )
        }

        composable<PlaylistsRoute> {
            PlaylistsScreen(
                onAddPlaylist = { navController.navigate(AddPlaylistRoute) },
            )
        }

        composable<AddPlaylistRoute> {
            AddPlaylistScreen(onFinished = { navController.popBackStack() })
        }

        composable<SettingsRoute> {
            SettingsScreen()
        }

        composable<PlayerRoute> {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
    }
}
