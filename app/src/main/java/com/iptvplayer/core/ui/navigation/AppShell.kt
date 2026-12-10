package com.iptvplayer.core.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.LocalIsTv

/** Above this width the dock replaces the phone bars. */
private const val DOCK_MIN_WIDTH_DP = 720

/**
 * App chrome: bottom bar on phones, floating top dock on tablets and televisions.
 *
 * The dock is a pill that keeps the icons of every section visible and expands
 * the label of the focused or selected one, so the bar does not read as a
 * permanent column of text. The layout keeps the chrome outside the nav host:
 * navigation state survives when it appears or disappears for the player.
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
    val useDock = LocalIsTv.current || LocalConfiguration.current.screenWidthDp >= DOCK_MIN_WIDTH_DP
    // Playback and the multiview own the whole screen; in PiP the rail and the
    // system bars would eat the tiny window.
    val chromeHidden = currentDestination.isFullScreen() || LocalIsInPip.current

    val onSelect: (TopLevelDestination) -> Unit = { destination ->
        navController.navigateTopLevel(destination)
    }

    val root = modifier
        .fillMaxSize()
        .then(if (chromeHidden) Modifier else Modifier.safeDrawingPadding())

    if (useDock) {
        Column(modifier = root) {
            if (!chromeHidden) {
                AppTopDock(
                    destinations = TopLevelDestination.entries,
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
        }
    } else {
        Column(modifier = root) {
            if (!chromeHidden) {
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
            if (!chromeHidden) {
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

/**
 * The floating dock: a pill over the content with one icon per section. The
 * selected section and the focused one show their label; the rest stay as
 * icons, which keeps seven destinations inside a television width.
 */
@Composable
private fun AppTopDock(
    destinations: List<TopLevelDestination>,
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.94f),
            tonalElevation = 3.dp,
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEach { destination ->
                    val selected = currentDestination.isOn(destination)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    Color.Transparent
                                },
                            )
                            .tvFocusable(
                                shape = RoundedCornerShape(20.dp),
                                scale = 1f,
                                borderColor = MaterialTheme.colorScheme.primary,
                            )
                            .clickable { onSelect(destination) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.icon,
                            contentDescription = stringResource(destination.labelRes),
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(destination.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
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
