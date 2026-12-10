package com.iptvplayer.feature.live

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import com.iptvplayer.core.ui.PinDialog
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.CategoryChips
import com.iptvplayer.core.ui.components.CategoryRail
import com.iptvplayer.core.ui.components.CategoryRailWidth
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.FavouritesFilterChip
import com.iptvplayer.core.ui.components.HeroBanner
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.PlaylistChips
import com.iptvplayer.core.ui.theme.LocalIsTv

@Composable
fun LiveTvScreen(
    onOpenStream: (Stream, Long?) -> Unit,
    onOpenMultiview: (Long?, Long?) -> Unit,
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val isTv = LocalIsTv.current
    val overscan = if (isTv) 48.dp else 0.dp
    // A smaller vertical inset: only the top of the rail and of the chip stack
    // would ever be clipped, and the list already scrolls past the bottom.
    val verticalOverscan = if (isTv) 24.dp else 0.dp
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val channelCount by viewModel.channelCount.collectAsStateWithLifecycle()
    val favouriteUids by viewModel.favouriteUids.collectAsStateWithLifecycle()
    val qualityLabels by viewModel.qualityLabels.collectAsStateWithLifecycle()
    val lastPosition by viewModel.lastPosition.collectAsStateWithLifecycle()
    val hasPin by viewModel.hasPin.collectAsStateWithLifecycle()
    val lockedCategories by viewModel.lockedCategories.collectAsStateWithLifecycle()
    var pinPrompt by remember { mutableStateOf(false) }
    var pinWrong by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val managedCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()

    val openChannel: (Stream) -> Unit = { stream -> onOpenStream(stream, filters.categoryId) }

    // Opt-in: reopen the last channel once.
    LaunchedEffect(Unit) {
        viewModel.channelToResume()?.let(openChannel)
    }

    // Reopen the last channel once per screen instance, if the viewer chose it.
    LaunchedEffect(Unit) {
        viewModel.streamToResume()?.let(openChannel)
    }
    val allCategories = stringResource(R.string.live_all_categories)
    val allPlaylists = stringResource(R.string.live_all_playlists)

    var mappingStream by remember { mutableStateOf<Stream?>(null) }
    var managingStream by remember { mutableStateOf<Stream?>(null) }
    var sourcesStream by remember { mutableStateOf<Stream?>(null) }
    var managingGroups by remember { mutableStateOf(false) }
    var longPressed by remember { mutableStateOf<Stream?>(null) }
    var availableChannels by remember { mutableStateOf<List<String>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(mappingStream) {
        availableChannels = mappingStream?.let { viewModel.availableEpgChannels(it.playlistId) } ?: emptyList()
    }

    mappingStream?.let { stream ->
        EpgMappingDialog(
            stream = stream,
            availableChannels = availableChannels,
            // Reuse the now-playing map: one DAO query per guide channel is
            // wasted work, the map is already keyed the same way.
            currentProgram = { id -> nowPlaying[EpgProgram.mapKey(stream.playlistId, id)] },
            onPick = { key -> viewModel.mapEpg(stream.id, key); mappingStream = null },
            onClear = { viewModel.mapEpg(stream.id, null); mappingStream = null },
            onDismiss = { mappingStream = null },
        )
    }

    managingStream?.let { stream ->
        ChannelManageDialog(
            stream = stream,
            onSave = { edit -> viewModel.saveChannelPreferences(stream, edit) },
            onHide = { viewModel.hideChannel(stream) },
            onDismiss = { managingStream = null },
        )
    }

    if (pinPrompt) {
        PinDialog(
            title = stringResource(R.string.parental_locked_groups),
            wrong = pinWrong,
            onSubmit = { pin ->
                scope.launch {
                    if (viewModel.unlockCategories(pin)) {
                        pinPrompt = false
                    } else {
                        pinWrong = true
                    }
                }
            },
            onDismiss = { pinPrompt = false },
        )
    }

    sourcesStream?.let { stream ->
        val sources by viewModel.sources(stream.id)
            .collectAsStateWithLifecycle(initialValue = emptyList())
        ChannelSourcesDialog(
            sources = sources,
            onAdd = { url -> viewModel.addSource(stream, url) },
            onRemove = viewModel::removeSource,
            onDismiss = { sourcesStream = null },
        )
    }

    if (managingGroups) {
        GroupManageDialog(
            categories = managedCategories,
            onRename = viewModel::renameCategory,
            onMove = viewModel::moveCategory,
            onToggleHidden = viewModel::toggleCategoryHidden,
            onToggleLocked = { viewModel.setCategoryLocked(it, !it.locked) },
            onDismiss = { managingGroups = false },
        )
    }

    longPressed?.let { stream ->
        AlertDialog(
            onDismissRequest = { longPressed = null },
            title = { Text(stream.displayName) },
            text = {
                Column {
                    TextButton(onClick = {
                        longPressed = null
                        openChannel(stream)
                    }) { Text(stringResource(R.string.channel_action_play)) }
                    TextButton(onClick = { viewModel.toggleFavourite(stream) }) {
                        Text(stringResource(R.string.channel_action_favourite))
                    }
                    TextButton(onClick = {
                        longPressed = null
                        managingStream = stream
                    }) { Text(stringResource(R.string.channel_action_options)) }
                    TextButton(onClick = {
                        longPressed = null
                        sourcesStream = stream
                    }) { Text(stringResource(R.string.channel_action_sources)) }
                    TextButton(onClick = {
                        longPressed = null
                        mappingStream = stream
                    }) { Text(stringResource(R.string.channel_action_map)) }
                    TextButton(onClick = { viewModel.toggleTvHome(stream) }) {
                        Text(stringResource(R.string.channel_action_tv_home))
                    }
                    TextButton(onClick = {
                        viewModel.hideChannel(stream)
                        longPressed = null
                    }) { Text(stringResource(R.string.manage_channel_hide)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { longPressed = null }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    when {
        channelCount == null -> LoadingBox(modifier.padding(horizontal = overscan, vertical = verticalOverscan))

        playlists.isEmpty() -> EmptyState(
            title = stringResource(R.string.state_no_playlist_title),
            message = stringResource(R.string.state_no_playlist_body),
            icon = Icons.Outlined.LiveTv,
            actionLabel = stringResource(R.string.action_add_playlist),
            onAction = onAddPlaylist,
            modifier = modifier.padding(horizontal = overscan, vertical = verticalOverscan),
        )

        channelCount == 0 -> EmptyState(
            title = stringResource(R.string.state_no_channels),
            message = stringResource(R.string.state_no_channels_body),
            modifier = modifier.padding(horizontal = overscan, vertical = verticalOverscan),
        )

        isTv -> Row(modifier = modifier.fillMaxSize().padding(horizontal = overscan, vertical = verticalOverscan)) {
            CategoryRail(
                categories = categories,
                selectedId = filters.categoryId,
                allLabel = allCategories,
                onSelect = viewModel::selectCategory,
                modifier = Modifier
                    .width(CategoryRailWidth)
                    .fillMaxHeight(),
            )
            VerticalDivider(modifier = Modifier.fillMaxHeight())
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    FavouritesFilterChip(
                        selected = filters.favouritesOnly,
                        onToggle = viewModel::toggleFavouritesOnly,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    FilterChip(
                        selected = filters.radioOnly,
                        onClick = viewModel::toggleRadioOnly,
                        label = { Text(stringResource(R.string.live_radio)) },
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    FilterChip(
                        selected = filters.sortByQuality,
                        onClick = viewModel::toggleQualitySort,
                        label = { Text(stringResource(R.string.live_sort_quality)) },
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    if (hasPin && lockedCategories > 0 && categories.none { it.locked }) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                pinWrong = false
                                pinPrompt = true
                            },
                            label = { Text(stringResource(R.string.parental_locked_groups)) },
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    MultiviewButton {
                        onOpenMultiview(filters.playlistId, filters.categoryId)
                    }
                    IconButton(onClick = { managingGroups = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.manage_groups_open),
                        )
                    }
                }
                TagChips(tags = tags, selected = filters.tag, onSelect = viewModel::selectTag)
                if (playlists.size > 1) {
                    PlaylistChips(
                        playlists = playlists,
                        selectedId = filters.playlistId,
                        allLabel = allPlaylists,
                        onSelect = viewModel::selectPlaylist,
                    )
                }
                ChannelList(
                    items = channels,
                    nowPlaying = nowPlaying,
                    favouriteUids = favouriteUids,
                    qualityLabels = qualityLabels,
                    lastPosition = lastPosition,
                    onChannelFocused = viewModel::onChannelFocused,
                    onChannelClick = openChannel,
                    onToggleFavourite = viewModel::toggleFavourite,
                    onMapEpg = { stream -> mappingStream = stream },
                    onManage = { stream -> managingStream = stream },
                    onLongPress = { stream -> longPressed = stream },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                FavouritesFilterChip(
                    selected = filters.favouritesOnly,
                    onToggle = viewModel::toggleFavouritesOnly,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                FilterChip(
                    selected = filters.radioOnly,
                    onClick = viewModel::toggleRadioOnly,
                    label = { Text(stringResource(R.string.live_radio)) },
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                MultiviewButton {
                    onOpenMultiview(filters.playlistId, filters.categoryId)
                }
                IconButton(onClick = { managingGroups = true }) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.manage_groups_open),
                    )
                }
            }
            TagChips(tags = tags, selected = filters.tag, onSelect = viewModel::selectTag)
            if (playlists.size > 1) {
                PlaylistChips(
                    playlists = playlists,
                    selectedId = filters.playlistId,
                    allLabel = allPlaylists,
                    onSelect = viewModel::selectPlaylist,
                )
            }
            CategoryChips(
                categories = categories,
                selectedId = filters.categoryId,
                allLabel = allCategories,
                onSelect = viewModel::selectCategory,
            )
            ChannelList(
                items = channels,
                nowPlaying = nowPlaying,
                favouriteUids = favouriteUids,
                qualityLabels = qualityLabels,
                lastPosition = lastPosition,
                onChannelFocused = viewModel::onChannelFocused,
                onChannelClick = openChannel,
                onToggleFavourite = viewModel::toggleFavourite,
                onMapEpg = { stream -> mappingStream = stream },
                onManage = { stream -> managingStream = stream },
                onLongPress = { stream -> longPressed = stream },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChannelList(
    items: LazyPagingItems<Stream>,
    nowPlaying: Map<String, EpgProgram>,
    favouriteUids: Set<String>,
    qualityLabels: Map<Long, String>,
    lastPosition: LiveTvViewModel.ChannelPosition?,
    onChannelFocused: (Int, Long) -> Unit,
    onChannelClick: (Stream) -> Unit,
    onToggleFavourite: (Stream) -> Unit,
    onMapEpg: (Stream) -> Unit,
    onManage: (Stream) -> Unit,
    onLongPress: (Stream) -> Unit,
    modifier: Modifier = Modifier,
) {
    val refresh = items.loadState.refresh
    when {
        refresh is LoadState.Loading -> LoadingBox(modifier)

        refresh is LoadState.Error -> ErrorState(
            message = refresh.error.message ?: stringResource(R.string.state_error),
            onRetry = { items.retry() },
            retryLabel = stringResource(R.string.action_retry),
            modifier = modifier,
        )

        items.itemCount == 0 -> EmptyState(
            title = stringResource(R.string.state_no_channels),
            modifier = modifier,
        )

        else -> {
            val listState = rememberLazyListState()
            val target = remember { FocusRequester() }
            var restored by remember { mutableStateOf(false) }
            // Coming back from the player must land on the channel that was
            // playing, not on whatever happens to be first. The scroll and the
            // id live in the ViewModel because this screen is disposed while
            // the player is on top.
            LaunchedEffect(items.itemCount, lastPosition?.id) {
                val saved = lastPosition ?: return@LaunchedEffect
                if (restored) return@LaunchedEffect
                val loaded = items.itemSnapshotList.items.any { it?.id == saved.id }
                if (!loaded) return@LaunchedEffect
                runCatching { listState.scrollToItem(saved.index) }
                withFrameNanos { }
                if (runCatching { target.requestFocus() }.isSuccess) restored = true
            }
            LazyColumn(
                state = listState,
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(count = items.itemCount, key = items.itemKey { it.id }) { index ->
                    val stream = items[index]
                    if (stream != null) {
                        ChannelRow(
                            stream = stream,
                            program = stream.nowPlayingIn(nowPlaying),
                            onClick = { onChannelClick(stream) },
                            onMapEpg = if (stream.nowPlayingIn(nowPlaying) == null) onMapEpg else null,
                            isFavourite = stream.favouriteKey in favouriteUids,
                            onToggleFavourite = { onToggleFavourite(stream) },
                            onManage = { onManage(stream) },
                            onLongPress = { onLongPress(stream) },
                            quality = qualityLabels[stream.id]
                                ?: com.iptvplayer.core.player.ChannelQuality
                                    .estimate(stream.displayName)
                                    ?.let { "≈ $it" },
                            focusRequester = if (lastPosition?.id == stream.id) target else null,
                            onFocused = { onChannelFocused(index, stream.id) },
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun MultiviewButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Outlined.GridView,
            contentDescription = stringResource(R.string.multiview_open),
        )
    }
}

/** Chips of the user's own tags; empty until a channel is tagged. */
@Composable
private fun TagChips(tags: List<String>, selected: String?, onSelect: (String) -> Unit) {
    if (tags.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tags.forEach { tag ->
            FilterChip(
                selected = tag == selected,
                onClick = { onSelect(tag) },
                label = { Text("#$tag") },
            )
        }
    }
}


/**
 * The user's extra URLs for a channel: what the player tries after the
 * playlist one fails. Adding is deliberately plain text, because the list is
 * usually pasted from the provider's line.
 */
@Composable
private fun ChannelSourcesDialog(
    sources: List<com.iptvplayer.core.data.model.StreamSource>,
    onAdd: suspend (String) -> Boolean,
    onRemove: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sources_title)) },
        text = {
            Column {
                if (sources.isEmpty()) {
                    Text(
                        text = stringResource(R.string.sources_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    sources.forEach { source ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = source.url,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onRemove(source.id) }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        invalid = false
                    },
                    singleLine = true,
                    isError = invalid,
                    label = { Text(stringResource(R.string.sources_add_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (invalid) {
                    Text(
                        text = stringResource(R.string.sources_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    if (onAdd(text)) {
                        text = ""
                    } else {
                        invalid = true
                    }
                }
            }) { Text(stringResource(R.string.sources_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}
