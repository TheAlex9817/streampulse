package com.iptvplayer.feature.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.modifier.readableWidth
import com.iptvplayer.core.ui.modifier.tvFocusable
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlaylistsViewModel = hiltViewModel(),
) {
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingDelete by remember { mutableStateOf<Playlist?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val widthClass = LocalWindowWidth.current

    // The view model carries a string resource, not the text: it has no access
    // to the localised strings, so the screen resolves the message here.
    val messageText = state.message?.let { context.getString(it.id, *it.args.toTypedArray()) }

    LaunchedEffect(messageText) {
        if (messageText == null) return@LaunchedEffect
        // Consume before showing: leaving the screen mid-snackbar must not
        // replay the message. The snackbar itself runs in the screen-lifetime
        // scope, so clearing the consumed state cannot cancel it mid-display.
        viewModel.consumeMessage()
        scope.launch { snackbarHostState.showSnackbar(messageText) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            // A corner button is roomy on a phone but a thousand dp from the
            // list on a television, where the button lives in the column.
            if (widthClass.isCompact) {
                ExtendedFloatingActionButton(
                    onClick = onAddPlaylist,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.action_add_playlist)) },
                )
            }
        },
    ) { padding ->
        if (playlists.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.playlists_empty_title),
                message = stringResource(R.string.playlists_empty_body),
                icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                actionLabel = stringResource(R.string.action_add_playlist),
                onAction = onAddPlaylist,
                modifier = Modifier.padding(padding),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier.readableWidth(720.dp),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        PlaylistCard(
                            playlist = playlist,
                            busy = playlist.id in state.busy,
                            syncingGuide = playlist.id in state.syncingGuide,
                            onRefresh = { viewModel.refresh(playlist.id) },
                            onSyncGuide = { viewModel.syncGuide(playlist.id) },
                            onToggleEnabled = { enabled -> viewModel.setEnabled(playlist.id, enabled) },
                            onDelete = { pendingDelete = playlist },
                        )
                    }
                    if (!widthClass.isCompact) {
                        item(key = "add_playlist") {
                            AddPlaylistButton(
                                onClick = onAddPlaylist,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { playlist ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.playlist_delete_title)) },
            text = { Text(stringResource(R.string.playlist_delete_body, playlist.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(playlist.id)
                        pendingDelete = null
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun PlaylistCard(
    playlist: Playlist,
    busy: Boolean,
    syncingGuide: Boolean,
    onRefresh: () -> Unit,
    onSyncGuide: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(playlist.type.labelRes()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.playlist_counts,
                            playlist.liveCount,
                            playlist.movieCount,
                            playlist.seriesCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(
                            R.string.playlist_last_refresh,
                            playlist.lastRefreshedAt
                                ?.let { "${TimeFormat.dayLabel(it, context.resources)} ${TimeFormat.time(it)}" }
                                ?: stringResource(R.string.playlist_never_refreshed),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PlaylistAccountLine(playlist)
                    if (playlist.epgProgramCount > 0) {
                        Text(
                            text = stringResource(
                                R.string.playlist_epg_count,
                                playlist.epgProgramCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    playlist.lastError?.takeIf { it.isNotBlank() }?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                if (busy || syncingGuide) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                }
                Switch(
                    checked = playlist.enabled,
                    onCheckedChange = onToggleEnabled,
                )
            }

            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = onRefresh,
                    enabled = !busy,
                    modifier = Modifier.tvFocusable(
                        RoundedCornerShape(20.dp),
                        borderColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Text(stringResource(R.string.playlist_refresh))
                }
                TextButton(
                    onClick = onSyncGuide,
                    enabled = !syncingGuide,
                    modifier = Modifier.tvFocusable(
                        RoundedCornerShape(20.dp),
                        borderColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Text(stringResource(R.string.playlist_sync_guide))
                }
                Box(modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.tvFocusable(
                        RoundedCornerShape(20.dp),
                        borderColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            }
        }
    }
}

/**
 * The add affordance on a wide screen: it lives at the end of the list it
 * creates into, so a D-pad pass reaches it right after the last card.
 */
@Composable
private fun AddPlaylistButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.tvFocusable(RoundedCornerShape(24.dp)),
    ) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.action_add_playlist))
    }
}

private fun PlaylistType.labelRes(): Int = when (this) {
    PlaylistType.M3U -> R.string.playlist_type_m3u
    PlaylistType.XTREAM -> R.string.playlist_type_xtream
    PlaylistType.STALKER -> R.string.playlist_type_stalker
}


/**
 * One line about the provider account, when the panel told us anything.
 *
 * Expiry and connection usage are the two things every support thread asks
 * about, and the playlist card is where the viewer looks when a channel dies.
 */
@Composable
private fun PlaylistAccountLine(playlist: Playlist) {
    val snapshot = com.iptvplayer.core.account.AccountSnapshot(
        status = playlist.accountStatus,
        expiresAtEpochSeconds = playlist.accountExpiresAt,
        maxConnections = playlist.accountMaxConnections,
        activeConnections = playlist.accountActiveConnections,
        trial = playlist.accountTrial,
    )
    val nowSeconds = remember(playlist.accountCheckedAt) { System.currentTimeMillis() / 1000 }
    val state = com.iptvplayer.core.account.AccountHealth.state(snapshot, nowSeconds)
    val days = com.iptvplayer.core.account.AccountHealth.daysLeft(
        playlist.accountExpiresAt,
        nowSeconds,
    )
    val connections = com.iptvplayer.core.account.AccountHealth.connections(
        playlist.accountActiveConnections,
        playlist.accountMaxConnections,
    )
    val text = when (state) {
        com.iptvplayer.core.account.AccountState.Unknown -> null
        com.iptvplayer.core.account.AccountState.Expired ->
            stringResource(R.string.account_expired)
        com.iptvplayer.core.account.AccountState.Suspended ->
            stringResource(R.string.account_suspended)
        com.iptvplayer.core.account.AccountState.ExpiringSoon ->
            stringResource(R.string.account_expires_in, days ?: 0)
        com.iptvplayer.core.account.AccountState.Trial ->
            stringResource(R.string.account_trial)
        com.iptvplayer.core.account.AccountState.TrialExpiring ->
            stringResource(R.string.account_trial_ends, days ?: 0)
        com.iptvplayer.core.account.AccountState.Active ->
            connections?.let { stringResource(R.string.account_connections, it) }
    }
    if (text != null) {
        val bad = state == com.iptvplayer.core.account.AccountState.Expired ||
            state == com.iptvplayer.core.account.AccountState.Suspended
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
