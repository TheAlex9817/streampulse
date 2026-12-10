package com.iptvplayer.core.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.iptvplayer.core.R
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.ui.theme.LocalIsTv

/** Above this width the navigation bar becomes a side rail. */
private const val RAIL_MIN_WIDTH_DP = 720

/**
 * App chrome: navigation bar on phones, side rail on tablets and televisions.
 *
 * The layout is deliberately fixed (rail, then the nav host, then the bar) so the
 * navigation state survives when the chrome appears or disappears — notably when
 * the player takes over the whole screen.
 *
 * Phones only get the viewing sections in the bar; playlists and settings are
 * configuration, so they move to the top bar instead of squeezing seven items
 * onto a phone screen. Televisions get everything in the rail.
 */
@Composable
fun AppShell(
    modifier: Modifier = Modifier,
    startStreamId: Long? = null,
    onStartConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val useRail = LocalIsTv.current || LocalConfiguration.current.screenWidthDp >= RAIL_MIN_WIDTH_DP
    // Playback and the multiview own the whole screen; in PiP the rail and the
    // system bars would eat the tiny window.
    val chromeHidden = currentDestination.isFullScreen() || LocalIsInPip.current

    val onSelect: (TopLevelDestination) -> Unit = { destination ->
        navController.navigateTopLevel(destination)
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .then(if (chromeHidden) Modifier else Modifier.safeDrawingPadding()),
    ) {
        if (useRail && !chromeHidden) {
            AppNavigationRail(
                destinations = TopLevelDestination.entries,
                currentDestination = currentDestination,
                onSelect = onSelect,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            if (!useRail && !chromeHidden) {
                AppTopBar(
                    currentDestination = currentDestination,
                    onSelect = onSelect,
                )
            }
            AppNavHost(
                navController = navController,
                modifier = Modifier.weight(1f),
                startStreamId = startStreamId,
                onStartConsumed = onStartConsumed,
            )
            if (!useRail && !chromeHidden) {
                AppNavigationBar(
                    destinations = TopLevelDestination.entries.filter { it.primary },
                    currentDestination = currentDestination,
                    onSelect = onSelect,
                )
            }
        }
    }
}

/**
 * Phone header: the section being viewed, plus the configuration screens that do
 * not fit in the bottom bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppTopBar(
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    val section = TopLevelDestination.entries.firstOrNull { currentDestination.isOn(it) }
    TopAppBar(
        title = {
            Text(
                text = section?.let { stringResource(it.labelRes) } ?: stringResource(R.string.app_name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        actions = {
            TopLevelDestination.entries.filterNot { it.primary }.forEach { destination ->
                val selected = currentDestination.isOn(destination)
                IconButton(onClick = { onSelect(destination) }) {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.icon,
                        contentDescription = stringResource(destination.labelRes),
                        tint = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            LocalContentColor.current
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun AppNavigationRail(
    destinations: List<TopLevelDestination>,
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        // The destinations sit in the middle of the rail: the same breathing
        // space above and below, instead of a column glued to the top edge.
        Spacer(Modifier.weight(1f))
        destinations.forEach { destination ->
            val selected = currentDestination.isOn(destination)
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.icon,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                    )
                },
                label = { Text(stringResource(destination.labelRes), maxLines = 1) },
                // The label of every destination stays on screen: a rail that
                // only names the selected section reads as an empty column.
                alwaysShowLabel = true,
                colors = NavigationRailItemDefaults.colors(
                    // The app accent is blue; Material would pick the amber
                    // secondary for the indicator and clash with it.
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun AppNavigationBar(
    destinations: List<TopLevelDestination>,
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    NavigationBar {
        destinations.forEach { destination ->
            val selected = currentDestination.isOn(destination)
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.icon,
                        contentDescription = null,
                    )
                },
                label = { Text(stringResource(destination.labelRes)) },
            )
        }
    }
}

/** Switching tabs replaces the current tab instead of stacking one on top. */
private fun NavHostController.navigateTopLevel(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun NavDestination?.isOn(destination: TopLevelDestination): Boolean =
    this?.hierarchy?.any { it.hasRoute(destination.route::class) } == true

/** Both playback routes take over the screen: live channels and series episodes. */
private fun NavDestination?.isPlayer(): Boolean =
    this?.hasRoute(PlayerRoute::class) == true || this?.hasRoute(PlayerEpisodeRoute::class) == true

/** The player and the multiview use every pixel; the navigation chrome hides. */
private fun NavDestination?.isFullScreen(): Boolean =
    isPlayer() || this?.hasRoute(MultiviewRoute::class) == true
