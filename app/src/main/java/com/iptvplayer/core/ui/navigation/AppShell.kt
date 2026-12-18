package com.iptvplayer.core.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.iptvplayer.core.R
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.remote.LiveCompanion
import com.iptvplayer.core.remote.RemoteNavigation
import com.iptvplayer.core.remote.companionSection
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.WindowWidth
import com.iptvplayer.core.ui.components.AppPill
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTab
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalIsTv

/**
 * App chrome: bottom bar on phones, floating pill header on tablets and
 * televisions.
 *
 * The header is one pill of tabs over the content (Live TV, Guía, Películas,
 * Series, Buscar) plus the quick actions that used to live inside each screen
 * (Multiview, playlists, settings). It is drawn here, not per screen, so the same
 * shell appears everywhere and a viewer never has to relearn the top of the
 * screen.
 *
 * The layout keeps the chrome outside the nav host: navigation state survives when
 * it appears or disappears for the player.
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
    val isTv = LocalIsTv.current
    // The app's own width class, not Configuration.screenWidthDp: one source of
    // truth for "is this a wide screen", shared with every other screen.
    val useDock = isTv || LocalWindowWidth.current != WindowWidth.Compact
    // Playback and the multiview own the whole screen; in PiP the rail and the
    // system bars would eat the tiny window.
    val chromeHidden = currentDestination.isFullScreen() || LocalIsInPip.current

    // A paired phone remote asks for a section, a Multiview or a search. The
    // request is a value that waits here: a command that arrives while the app
    // is stopped is applied when it comes back, not lost.
    val companionRequest by LiveCompanion.navigation.collectAsStateWithLifecycle()
    LaunchedEffect(companionRequest?.id) {
        val request = companionRequest ?: return@LaunchedEffect
        when (request.target) {
            RemoteNavigation.BACK -> navController.popBackStack()
            RemoteNavigation.MULTIVIEW -> navController.openCompanionMultiview(request.streamIds)
            // Local only: the phone continues a hand-off in its own player.
            RemoteNavigation.PLAYER -> request.streamIds.firstOrNull()?.let {
                navController.navigate(PlayerRoute(streamId = it))
            }
            else -> companionSection(request.target)?.let { navController.navigateTopLevel(it) }
        }
        LiveCompanion.consumeNavigation(request.id)
    }

    val onSelect: (TopLevelDestination) -> Unit = { destination ->
        navController.navigateTopLevel(destination)
    }
    val onOpenMultiview: () -> Unit = {
        navController.navigate(MultiviewRoute(null, null))
    }

    AppShellLayout(
        useDock = useDock,
        chromeHidden = chromeHidden,
        isTv = isTv,
        currentDestination = currentDestination,
        onSelect = onSelect,
        onOpenMultiview = onOpenMultiview,
        modifier = modifier,
    ) { navModifier ->
        // One NavHost for both layouts: switching between phone and dock only
        // swaps the chrome around it, so the back stack survives the change.
        AppNavHost(
            navController = navController,
            modifier = navModifier,
            startStreamId = startStreamId,
            onStartConsumed = onStartConsumed,
        )
    }
}

/**
 * Draws the shell chrome around a single nav-host slot. The compact/dock
 * decision only changes the header and bottom bar; the content slot stays at
 * the same composition position in both layouts.
 */
@Composable
internal fun AppShellLayout(
    useDock: Boolean,
    chromeHidden: Boolean,
    isTv: Boolean,
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
    onOpenMultiview: () -> Unit,
    modifier: Modifier = Modifier,
    navHost: @Composable (Modifier) -> Unit,
) {
    val root = modifier
        .fillMaxSize()
        .then(if (chromeHidden) Modifier else Modifier.safeDrawingPadding())

    Column(modifier = root) {
        if (!chromeHidden) {
            if (useDock) {
                AppTopDock(
                    destinations = TopLevelDestination.entries,
                    currentDestination = currentDestination,
                    showLabels = isTv,
                    onSelect = onSelect,
                    onOpenMultiview = onOpenMultiview,
                )
            } else {
                AppTopBar(
                    currentDestination = currentDestination,
                    onSelect = onSelect,
                    onOpenMultiview = onOpenMultiview,
                )
            }
        }
        navHost(Modifier.weight(1f))
        if (!chromeHidden && !useDock) {
            AppNavigationBar(
                destinations = TopLevelDestination.entries.filter { it.primary },
                currentDestination = currentDestination,
                onSelect = onSelect,
            )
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
    onOpenMultiview: () -> Unit,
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
            IconButton(onClick = onOpenMultiview) {
                Icon(
                    imageVector = Icons.Outlined.GridView,
                    contentDescription = stringResource(R.string.multiview_open),
                )
            }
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
 * The floating pill header.
 *
 * Left: the brand block. Centre: the tabs, the only place the sections live.
 * Right: Multiview plus the two configuration screens. On a tablet the tab labels
 * give way to icons so seven destinations still fit without scrolling; a
 * television always has the room for the words.
 */
@Composable
private fun AppTopDock(
    destinations: List<TopLevelDestination>,
    currentDestination: NavDestination?,
    showLabels: Boolean,
    onSelect: (TopLevelDestination) -> Unit,
    onOpenMultiview: () -> Unit,
) {
    // A 1080p television reports 960 dp of width, not the 1440 of the design
    // canvas, and the type is already 1.2x for viewing distance. Below 1100 dp
    // the header gives up the brand name and the Multiview label instead of
    // clipping a tab: the five sections are the part a viewer must never lose.
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compact = maxWidth < 1100.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (showLabels) AppSpacing.Page else AppSpacing.Md,
                    vertical = 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(showName = showLabels && !compact)
            Spacer(Modifier.width(AppSpacing.Md))
            AppPill {
                destinations.filter { it.primary }.forEach { destination ->
                    PillTab(
                        icon = if (currentDestination.isOn(destination)) {
                            destination.selectedIcon
                        } else {
                            destination.icon
                        },
                        label = stringResource(destination.labelRes),
                        selected = currentDestination.isOn(destination),
                        onClick = { onSelect(destination) },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                if (compact) {
                    IconPill(
                        icon = Icons.Outlined.GridView,
                        contentDescription = stringResource(R.string.multiview_open),
                        onClick = onOpenMultiview,
                    )
                } else {
                    PillButton(
                        label = stringResource(R.string.multiview_open),
                        icon = Icons.Outlined.GridView,
                        tone = PillTone.Tonal,
                        onClick = onOpenMultiview,
                    )
                }
                TopLevelDestination.entries.filterNot { it.primary }.forEach { destination ->
                    IconPill(
                        icon = if (currentDestination.isOn(destination)) {
                            destination.selectedIcon
                        } else {
                            destination.icon
                        },
                        contentDescription = stringResource(destination.labelRes),
                        onClick = { onSelect(destination) },
                    )
                }
            }
        }
    }
}

/** The emerald tile and the product name. */
@Composable
private fun BrandMark(showName: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .then(
                    Modifier.background(MaterialTheme.colorScheme.primary),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.LiveTv,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
        if (showName) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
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

/**
 * Opens Multiview from a paired remote.
 *
 * Kept here, next to the shell, so the back-stack rule is one function: a
 * Multiview that is already open is replaced by the new selection instead of
 * kept under it. Every Multiview entry owns its players and reads its route
 * once, so leaving the old entry alive would keep a stale mosaic decoding and
 * the new channel would never appear.
 */
internal fun NavHostController.openCompanionMultiview(streamIds: List<Long>) {
    val open = currentBackStack.value
        .firstOrNull { it.destination.hasRoute(MultiviewRoute::class) }
        ?.destination?.id
    navigate(MultiviewRoute(streamIds = encodeMultiviewStreamIds(streamIds))) {
        if (open != null) popUpTo(open) { inclusive = true }
        launchSingleTop = true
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
