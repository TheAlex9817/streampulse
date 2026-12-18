package com.iptvplayer.core.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.iptvplayer.feature.guide.GuideScreen
import com.iptvplayer.feature.live.LiveTvScreen
import com.iptvplayer.feature.movies.MoviesScreen
import com.iptvplayer.feature.multiview.MultiviewScreen
import com.iptvplayer.feature.player.PlayerScreen
import com.iptvplayer.feature.playlists.AddPlaylistScreen
import com.iptvplayer.feature.playlists.PlaylistsScreen
import com.iptvplayer.feature.profiles.ProfilePickerScreen
import com.iptvplayer.feature.search.SearchScreen
import com.iptvplayer.feature.series.SeriesDetailScreen
import com.iptvplayer.feature.series.SeriesScreen
import com.iptvplayer.feature.settings.SettingsScreen

@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startStreamId: Long? = null,
    onStartConsumed: () -> Unit = {},
) {
    // A card on the TV home row deep-links to one channel.
    LaunchedEffect(startStreamId) {
        if (startStreamId != null) {
            navController.navigate(PlayerRoute(startStreamId))
            onStartConsumed()
        }
    }
    NavHost(
        navController = navController,
        startDestination = LiveRoute,
        modifier = modifier,
        enterTransition = { fadeIn(tween(250)) },
        exitTransition = { fadeOut(tween(200)) },
        popEnterTransition = { fadeIn(tween(250)) },
        popExitTransition = { fadeOut(tween(200)) },
    ) {
        composable<LiveRoute> {
            LiveTvScreen(
                onOpenStream = { stream, categoryId ->
                    navController.navigate(PlayerRoute(stream.id, categoryId))
                },
                onOpenMultiview = { playlistId, categoryId ->
                    navController.navigate(MultiviewRoute(playlistId, categoryId))
                },
                onAddPlaylist = { navController.navigate(AddPlaylistRoute) },
            )
        }

        composable<MultiviewRoute> { entry ->
            val route = entry.toRoute<MultiviewRoute>()
            MultiviewScreen(
                onFullscreen = { stream ->
                    navController.navigate(PlayerRoute(stream.id, route.categoryId))
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable<MoviesRoute> {
            MoviesScreen(
                onOpenStream = { stream, categoryId ->
                    navController.navigate(PlayerRoute(stream.id, categoryId))
                },
                onAddPlaylist = { navController.navigate(AddPlaylistRoute) },
            )
        }

        composable<SeriesRoute> {
            SeriesScreen(
                onOpenSeries = { series -> navController.navigate(SeriesDetailRoute(series.id)) },
                onAddPlaylist = { navController.navigate(AddPlaylistRoute) },
            )
        }

        composable<SeriesDetailRoute> {
            SeriesDetailScreen(
                onPlayEpisode = { episode -> navController.navigate(PlayerEpisodeRoute(episode.id)) },
                onPlayStream = { stream -> navController.navigate(PlayerRoute(stream.id)) },
                onBack = { navController.popBackStack() },
            )
        }

        composable<GuideRoute> {
            GuideScreen(
                onOpenStream = { stream ->
                    navController.navigate(PlayerRoute(stream.id, stream.categoryId))
                },
                onPlayCatchup = { stream, program ->
                    navController.navigate(
                        PlayerRoute(
                            streamId = stream.id,
                            categoryId = stream.categoryId,
                            catchupStartUtc = program.startUtc,
                            catchupEndUtc = program.endUtc,
                        ),
                    )
                },
                onAddPlaylist = { navController.navigate(AddPlaylistRoute) },
                onOpenMultiview = { playlistId, streamIds ->
                    navController.navigate(
                        MultiviewRoute(
                            playlistId = playlistId,
                            categoryId = null,
                            streamIds = encodeMultiviewStreamIds(streamIds),
                        ),
                    )
                },
            )
        }

        composable<SearchRoute> {
            SearchScreen(
                onOpenStream = { streamId -> navController.navigate(PlayerRoute(streamId)) },
                onOpenSeries = { seriesId -> navController.navigate(SeriesDetailRoute(seriesId)) },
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
            SettingsScreen(
                onOpenProfiles = { navController.navigate(ProfilesRoute) },
            )
        }

        composable<RemoteRoute> {
            com.iptvplayer.feature.remote.RemoteScreen()
        }

        composable<ProfilesRoute> {
            ProfilePickerScreen(onBack = { navController.popBackStack() })
        }

        composable<PlayerRoute> {
            PlayerScreen(onBack = { navController.popBackStack() })
        }

        composable<PlayerEpisodeRoute> {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
    }
}
