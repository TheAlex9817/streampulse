package com.iptvplayer.core.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.iptvplayer.core.ui.theme.LocalIsTv

/** Above this width the navigation bar becomes a side rail. */
private const val RAIL_MIN_WIDTH_DP = 720

/**
 * App chrome: navigation bar on phones, side rail on tablets and televisions.
 *
 * The layout is deliberately fixed (rail, then the nav host, then the bar) so the
 * navigation state survives when the chrome appears or disappears — notably when
 * the player takes over the whole screen.
 */
@Composable
fun AppShell(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val useRail = LocalIsTv.current || LocalConfiguration.current.screenWidthDp >= RAIL_MIN_WIDTH_DP
    val inPlayer = currentDestination?.hasRoute(PlayerRoute::class) == true

    val onSelect: (TopLevelDestination) -> Unit = { destination ->
        navController.navigateTopLevel(destination)
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .then(if (inPlayer) Modifier else Modifier.safeDrawingPadding()),
    ) {
        if (useRail && !inPlayer) {
            AppNavigationRail(
                currentDestination = currentDestination,
                onSelect = onSelect,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            AppNavHost(
                navController = navController,
                modifier = Modifier.weight(1f),
            )
            if (!useRail && !inPlayer) {
                AppNavigationBar(
                    currentDestination = currentDestination,
                    onSelect = onSelect,
                )
            }
        }
    }
}

@Composable
private fun AppNavigationRail(
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    NavigationRail {
        TopLevelDestination.entries.forEach { destination ->
            val selected = currentDestination.isOn(destination)
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.icon,
                        contentDescription = null,
                    )
                },
                label = { Text(stringResource(destination.labelRes)) },
                alwaysShowLabel = true,
            )
        }
    }
}

@Composable
private fun AppNavigationBar(
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    NavigationBar {
        TopLevelDestination.entries.forEach { destination ->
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
