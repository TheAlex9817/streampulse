package com.iptvplayer.feature.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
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
import com.iptvplayer.core.account.AccountState
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.components.MonoTag
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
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
    val shape = RoundedCornerShape(AppRadius.Xxl)
    // The account snapshot answers "when does this expire and how many screens
    // are in use", which is what a viewer checks before buying another month.
    val snapshot = com.iptvplayer.core.account.AccountSnapshot(
        status = playlist.accountStatus,
        expiresAtEpochSeconds = playlist.accountExpiresAt,
        maxConnections = playlist.accountMaxConnections,
        activeConnections = playlist.accountActiveConnections,
        trial = playlist.accountTrial,
    )
    val nowSeconds = remember(playlist.accountCheckedAt) { System.currentTimeMillis() / 1000 }
    val state = com.iptvplayer.core.account.AccountHealth.state(snapshot, nowSeconds)
    val connections = com.iptvplayer.core.account.AccountHealth.connections(
        playlist.accountActiveConnections,
        playlist.accountMaxConnections,
    )
    val expiresMillis = playlist.accountExpiresAt?.takeIf { it > 0 }?.times(1000L)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(AppSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(AppSpacing.Sm))
                    MonoTag(text = stringResource(playlist.type.labelRes()))
                }
                MonoLabel(
                    text = stringResource(
                        R.string.playlist_counts,
                        "%,d".format(java.util.Locale.US, playlist.liveCount),
                        "%,d".format(java.util.Locale.US, playlist.movieCount),
                        "%,d".format(java.util.Locale.US, playlist.seriesCount),
                    ),
                )
            }
            if (busy || syncingGuide) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(AppSpacing.Md))
            }
            Switch(
                checked = playlist.enabled,
                onCheckedChange = onToggleEnabled,
            )
        }

        // The facts of the list, in the design's mono grid: four cells on a
        // television, two on a phone.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AppRadius.Lg))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(AppRadius.Lg))
                .padding(AppSpacing.Md),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
        ) {
            StatCell(
                label = stringResource(R.string.playlist_updated),
                value = playlist.lastRefreshedAt
                    ?.let { "${TimeFormat.dayLabel(it, context.resources)} ${TimeFormat.time(it)}" }
                    ?: stringResource(R.string.playlist_never_refreshed),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                label = stringResource(R.string.playlist_connections),
                value = connections ?: "—",
                modifier = Modifier.weight(1f),
            )
            StatCell(
                label = stringResource(R.string.playlist_epg),
                value = playlist.epgProgramCount.toString(),
                modifier = Modifier.weight(1f),
            )
            // The date the account dies, in amber like the reference. It used to
            // live only inside a sentence that appeared when the account was
            // already about to expire, so the viewer could not plan a renewal.
            StatCell(
                label = stringResource(R.string.playlist_expires),
                value = expiresMillis?.let { TimeFormat.date(it) } ?: "—",
                color = when (state) {
                    AccountState.Expired, AccountState.Suspended -> MaterialTheme.colorScheme.error
                    AccountState.Unknown -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.secondary
                },
                modifier = Modifier.weight(1f),
            )
        }

        PlaylistAccountLine(playlist, state)

        playlist.lastError?.takeIf { it.isNotBlank() }?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            PillButton(
                label = stringResource(R.string.playlist_refresh),
                icon = Icons.Filled.Refresh,
                enabled = !busy,
                onClick = onRefresh,
            )
            PillButton(
                label = stringResource(R.string.playlist_sync_guide),
                icon = Icons.Outlined.Sync,
                enabled = !syncingGuide,
                onClick = onSyncGuide,
            )
            Spacer(Modifier.weight(1f))
            PillButton(
                label = stringResource(R.string.action_delete),
                icon = Icons.Outlined.Delete,
                tone = PillTone.Danger,
                onClick = onDelete,
            )
        }
    }
}

/** One cell of the fact grid: a small label over a mono value. */
@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MonoLabel(text = value, color = color)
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
private fun PlaylistAccountLine(playlist: Playlist, state: AccountState) {
    val nowSeconds = remember(playlist.accountCheckedAt) { System.currentTimeMillis() / 1000 }
    val days = com.iptvplayer.core.account.AccountHealth.daysLeft(
        playlist.accountExpiresAt,
        nowSeconds,
    )
    // Only the states the grid cannot say: the expiry is already a cell and the
    // connections a number, so the line speaks up for refusals and trials.
    val text = when (state) {
        AccountState.Expired -> stringResource(R.string.account_expired)
        AccountState.Suspended -> stringResource(R.string.account_suspended)
        AccountState.Trial -> stringResource(R.string.account_trial)
        AccountState.TrialExpiring -> stringResource(R.string.account_trial_ends, days ?: 0)
        AccountState.Unknown, AccountState.Active, AccountState.ExpiringSoon -> null
    }
    if (text != null) {
        val bad = state == AccountState.Expired || state == AccountState.Suspended
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
