package com.iptvplayer.feature.live

import com.iptvplayer.core.common.bestEffort
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.iptvplayer.R as AppR
import com.iptvplayer.core.R
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.PinDialog
import com.iptvplayer.core.ui.TvTextField
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.LiveBadge
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.components.MonoTag
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.components.PlaylistChips
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.theme.MinimumTouchTarget
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalIsTv
import kotlinx.coroutines.launch
import com.iptvplayer.feature.common.FilterPill
import com.iptvplayer.feature.guide.spoilerDescription
import com.iptvplayer.feature.guide.spoilerTitle

/**
 * Live TV: a featured channel on top, the filters as one scrollable chip row, and
 * the channels as a two-column grid of cards.
 *
 * The featured card follows the D-pad: whichever card has focus becomes the
 * spotlight, the way a television home screen behaves. Nothing here decides what
 * plays, which channel is on air, or how EPG is matched; the screen only renders
 * the state the view model already publishes.
 */
@Composable
fun LiveTvScreen(
    onOpenStream: (Stream, Long?) -> Unit,
    onOpenMultiview: (Long?, Long?) -> Unit,
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val isTv = LocalIsTv.current
    val overscan = if (isTv) 48.dp else 12.dp
    // A smaller vertical inset: only the top of the chip stack would ever be
    // clipped, and the grid already scrolls past the bottom.
    val verticalOverscan = if (isTv) AppSpacing.Md else 0.dp
    val playlists by viewModel.playlistList.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val channelCount by viewModel.channelCount.collectAsStateWithLifecycle()
    val favouriteUids by viewModel.favouriteUids.collectAsStateWithLifecycle()
    val qualityLabels by viewModel.qualityLabels.collectAsStateWithLifecycle()
    val lastPosition by viewModel.lastPosition.collectAsStateWithLifecycle()
    val home by viewModel.home.collectAsStateWithLifecycle()
    val previewEnabled by viewModel.previewEnabled.collectAsStateWithLifecycle()
    val previewGuard by viewModel.previewGuard.collectAsStateWithLifecycle()
    val hasPin by viewModel.hasPin.collectAsStateWithLifecycle()
    val lockedCategories by viewModel.lockedCategories.collectAsStateWithLifecycle()
    var pinPrompt by remember { mutableStateOf(false) }
    var pinWrong by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val managedCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()

    val openChannel: (Stream) -> Unit = { stream -> onOpenStream(stream, filters.categoryId) }

    // The single resume path: the ViewModel answers at most once per instance.
    LaunchedEffect(Unit) {
        viewModel.channelToResume()?.let(openChannel)
    }
    val allCategories = stringResource(R.string.live_all_categories)
    val allPlaylists = stringResource(R.string.live_all_playlists)

    var mappingStream by remember { mutableStateOf<Stream?>(null) }
    var managingStream by remember { mutableStateOf<Stream?>(null) }
    var sourcesStream by remember { mutableStateOf<Stream?>(null) }
    var managingGroups by remember { mutableStateOf(false) }
    var longPressed by remember { mutableStateOf<Stream?>(null) }
    var availableChannels by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(mappingStream) {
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
                    TextButton(modifier = Modifier.controlFocus(), onClick = {
                        longPressed = null
                        openChannel(stream)
                    }) { Text(stringResource(R.string.channel_action_play)) }
                    TextButton(modifier = Modifier.controlFocus(), onClick = { viewModel.toggleFavourite(stream) }) {
                        Text(stringResource(R.string.channel_action_favourite))
                    }
                    TextButton(modifier = Modifier.controlFocus(), onClick = {
                        longPressed = null
                        managingStream = stream
                    }) { Text(stringResource(R.string.channel_action_options)) }
                    TextButton(modifier = Modifier.controlFocus(), onClick = {
                        longPressed = null
                        sourcesStream = stream
                    }) { Text(stringResource(R.string.channel_action_sources)) }
                    TextButton(modifier = Modifier.controlFocus(), onClick = {
                        longPressed = null
                        mappingStream = stream
                    }) { Text(stringResource(R.string.channel_action_map)) }
                    TextButton(modifier = Modifier.controlFocus(), onClick = { viewModel.toggleTvHome(stream) }) {
                        Text(stringResource(R.string.channel_action_tv_home))
                    }
                    TextButton(modifier = Modifier.controlFocus(), onClick = {
                        viewModel.hideChannel(stream)
                        longPressed = null
                    }) { Text(stringResource(R.string.manage_channel_hide)) }
                }
            },
            confirmButton = {
                TextButton(modifier = Modifier.controlFocus(), onClick = { longPressed = null }) {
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

        else -> LiveContent(
            channels = channels,
            categories = categories,
            playlists = playlists,
            filters = filters,
            tags = tags,
            nowPlaying = nowPlaying,
            channelCount = channelCount ?: 0,
            favouriteUids = favouriteUids,
            qualityLabels = qualityLabels,
            lastPosition = lastPosition,
            home = home,
            previewEnabled = previewEnabled,
            previewGuard = previewGuard,
            hasPin = hasPin,
            lockedCount = lockedCategories,
            allCategories = allCategories,
            allPlaylists = allPlaylists,
            onTogglePreview = viewModel::togglePreview,
            createPreviewPlayer = viewModel::createPreviewPlayer,
            onSelectCategory = viewModel::selectCategory,
            onSelectTag = viewModel::selectTag,
            onSelectPlaylist = viewModel::selectPlaylist,
            onToggleFavourites = viewModel::toggleFavouritesOnly,
            onToggleRadio = viewModel::toggleRadioOnly,
            onToggleQualitySort = viewModel::toggleQualitySort,
            onManageGroups = { managingGroups = true },
            onUnlockGroups = {
                pinWrong = false
                pinPrompt = true
            },
            onChannelFocused = viewModel::onChannelFocused,
            onChannelClick = openChannel,
            onToggleFavourite = viewModel::toggleFavourite,
            onMapEpg = { stream -> mappingStream = stream },
            onManage = { stream -> managingStream = stream },
            onLongPress = { stream -> longPressed = stream },
            onOpenMultiview = onOpenMultiview,
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = overscan, vertical = verticalOverscan),
        )
    }
}

@Composable
internal fun LiveContent(
    channels: LazyPagingItems<Stream>,
    categories: List<Category>,
    playlists: List<com.iptvplayer.core.data.model.Playlist>,
    filters: LiveFilters,
    tags: List<String>,
    nowPlaying: Map<String, EpgProgram>,
    channelCount: Int,
    favouriteUids: Set<String>,
    qualityLabels: Map<Long, String>,
    lastPosition: LiveTvViewModel.ChannelPosition?,
    home: LiveHomeState,
    previewEnabled: Boolean,
    previewGuard: ChannelPreviewGuard,
    hasPin: Boolean,
    lockedCount: Int,
    allCategories: String,
    allPlaylists: String,
    onSelectCategory: (Long?) -> Unit,
    onSelectTag: (String?) -> Unit,
    onSelectPlaylist: (Long?) -> Unit,
    onToggleFavourites: () -> Unit,
    onToggleRadio: () -> Unit,
    onToggleQualitySort: () -> Unit,
    onTogglePreview: () -> Unit,
    createPreviewPlayer: suspend () -> IptvPlayer,
    onManageGroups: () -> Unit,
    onUnlockGroups: () -> Unit,
    onChannelFocused: (Int, Long) -> Unit,
    onChannelClick: (Stream) -> Unit,
    onToggleFavourite: (Stream) -> Unit,
    onMapEpg: (Stream) -> Unit,
    onManage: (Stream) -> Unit,
    onLongPress: (Stream) -> Unit,
    onOpenMultiview: (Long?, Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The spotlight follows focus, so it is held as state read by one composable:
    // a D-pad move recomposes the banner, not the grid.
    val focused = remember { mutableStateOf<Stream?>(null) }
    val previewFocus = remember { mutableStateOf<Stream?>(null) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentCreatePreviewPlayer by rememberUpdatedState(createPreviewPlayer)
    val currentGuard by rememberUpdatedState(previewGuard)
    val previewController = remember {
        ChannelPreviewController(
            scope = scope,
            sessionFactory = { PlayerChannelPreviewSession { currentCreatePreviewPlayer() } },
            providerMaxConnectionsFor = { stream ->
                currentGuard.usage(stream.playlistId).maxConnections
            },
            providerActiveConnectionsFor = { stream ->
                currentGuard.usage(stream.playlistId).activeConnections
            },
            mainPlaybackActive = { currentGuard.mainPlaybackActive },
            mainPlaylistId = { currentGuard.mainPlaylistId },
            isPermitted = { stream -> currentGuard.isPermitted(stream) },
        )
    }
    val previewState by previewController.state.collectAsStateWithLifecycle()
    LaunchedEffect(previewEnabled) {
        previewController.setEnabled(previewEnabled)
        if (!previewEnabled) previewFocus.value = null
    }
    LaunchedEffect(previewGuard) {
        // Capacity loss, main playback activation and permission changes all
        // stop an ongoing or pending preview without starting a new probe.
        previewController.recheck()
        // A relock can arrive before the paged list or the home refresh do:
        // drop the spotlight now so the featured panel never shows a channel
        // the guard already forbids.
        val spotlight = focused.value
        if (spotlight != null && !previewGuard.isPermitted(spotlight)) {
            focused.value = null
            previewFocus.value = null
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) previewController.onBackground()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            previewController.release()
        }
    }

    // Opening a channel releases the preview connection before the main player
    // starts: a one-connection provider must not see both overlapping.
    val open: (Stream) -> Unit = { stream ->
        previewFocus.value = null
        previewController.releaseBeforeTune { onChannelClick(stream) }
    }

    // The guard is the current permission: a relock may reach the screen
    // before every producer refreshed, so the spotlight and the home row only
    // render channels it still permits.
    val permittedHome = home.filtered(previewGuard::isPermitted)

    // A viewer who already pressed a direction or OK owns the focus: a list
    // that finishes loading later must not take it back. Only the untouched
    // screen (coming back from the player) gets the automatic restore.
    var viewerNavigated by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key.isViewerNavigation()) {
                viewerNavigated = true
            }
            false
        },
    ) {
        FeaturedSection(
            paged = channels,
            focused = focused,
            home = permittedHome,
            nowPlaying = nowPlaying,
            qualityLabels = qualityLabels,
            previewState = previewState,
            previewEnabled = previewEnabled,
            isPermitted = previewGuard::isPermitted,
            onTogglePreview = { stream -> previewController.onTouchPreview(stream) },
            onPlay = open,
            onAddToMultiview = { stream -> onOpenMultiview(stream.playlistId, stream.categoryId) },
        )
        LiveHomeRow(
            home = permittedHome,
            nowPlaying = nowPlaying,
            onOpen = open,
            modifier = Modifier.padding(top = AppSpacing.Xs),
        )
        LiveFilterRow(
            categories = categories,
            filters = filters,
            tags = tags,
            allCategories = allCategories,
            count = channelCount,
            hasPin = hasPin,
            lockedCount = lockedCount,
            previewEnabled = previewEnabled,
            onSelectCategory = onSelectCategory,
            onSelectTag = onSelectTag,
            onToggleFavourites = onToggleFavourites,
            onToggleRadio = onToggleRadio,
            onToggleQualitySort = onToggleQualitySort,
            onTogglePreview = onTogglePreview,
            onUnlockGroups = onUnlockGroups,
            onManageGroups = onManageGroups,
            modifier = Modifier.padding(vertical = if (LocalIsTv.current) AppSpacing.Xs else AppSpacing.Sm),
        )
        if (playlists.size > 1) {
            PlaylistChips(
                playlists = playlists,
                selectedId = filters.playlistId,
                allLabel = allPlaylists,
                onSelect = onSelectPlaylist,
            )
        }
        ChannelGrid(
            items = channels,
            nowPlaying = nowPlaying,
            favouriteUids = favouriteUids,
            qualityLabels = qualityLabels,
            lastPosition = lastPosition,
            previewState = previewState,
            previewEnabled = previewEnabled,
            onChannelFocused = onChannelFocused,
            onChannelClick = open,
            onToggleFavourite = onToggleFavourite,
            onMapEpg = onMapEpg,
            onManage = onManage,
            onLongPress = onLongPress,
            onPreview = { stream ->
                // The row action is about that channel: move the spotlight
                // first so the featured panel shows the preview the
                // controller is about to open. A channel the guard forbids is
                // never selected.
                if (previewGuard.isPermitted(stream)) {
                    focused.value = stream
                    previewFocus.value = stream
                }
                previewController.onTouchPreview(stream)
            },
            onFocused = { stream ->
                focused.value = stream
                previewFocus.value = stream
                previewController.onFocus(stream)
            },
            onBlurred = { stream ->
                if (previewFocus.value?.id == stream.id) {
                    previewFocus.value = null
                    previewController.onFocus(null)
                }
            },
            viewerNavigated = viewerNavigated,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * The channel on top of the screen: what is on air right now on the channel the
 * viewer is pointing at, with the two actions that matter from a sofa.
 *
 * Only the left panel is artwork: the panel is tonal, because a live channel does
 * not ship a poster, and the logo on top of it is the real identifying asset.
 */
@Composable
private fun FeaturedSection(
    paged: LazyPagingItems<Stream>,
    focused: androidx.compose.runtime.MutableState<Stream?>,
    home: LiveHomeState,
    nowPlaying: Map<String, EpgProgram>,
    qualityLabels: Map<Long, String>,
    previewState: ChannelPreviewUiState,
    previewEnabled: Boolean,
    isPermitted: (Stream) -> Boolean,
    onTogglePreview: (Stream) -> Unit,
    onPlay: (Stream) -> Unit,
    onAddToMultiview: (Stream) -> Unit,
) {
    // peek() throws on an empty snapshot, so the guard is not optional: the grid
    // composes before the first page arrives. The static first channel stays the
    // fallback whenever the personalised home has nothing to suggest.
    val personalized = home.resume ?: home.favourites.firstOrNull()
    // Fail closed: a stale spotlight or first page must not outlive a relock,
    // even for the frame before the paged list and the home refresh catch up.
    val channel = focused.value?.takeIf(isPermitted)
        ?: personalized
        ?: if (paged.itemCount > 0) paged.peek(0)?.takeIf(isPermitted) else null
    channel ?: return
    val program = channel.nowPlayingIn(nowPlaying)
    val quality = qualityLabels[channel.id]
        ?: com.iptvplayer.core.player.ChannelQuality.estimate(channel.displayName)?.let { "≈ $it" }
    FeaturedChannelCard(
        channel = channel,
        program = program,
        quality = quality,
        previewState = previewState,
        previewEnabled = previewEnabled,
        onTogglePreview = { onTogglePreview(channel) },
        onPlay = { onPlay(channel) },
        onAddToMultiview = { onAddToMultiview(channel) },
        modifier = Modifier.padding(top = if (LocalIsTv.current) 0.dp else AppSpacing.Sm),
    )
}

@Composable
private fun FeaturedChannelCard(
    channel: Stream,
    program: EpgProgram?,
    quality: String?,
    previewState: ChannelPreviewUiState,
    previewEnabled: Boolean,
    onTogglePreview: () -> Unit,
    onPlay: () -> Unit,
    onAddToMultiview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalIsTv.current
    val shape = RoundedCornerShape(AppRadius.Xxl)
    val now = System.currentTimeMillis()
    val panelWidth = if (isTv) 220.dp else 88.dp
    val logoSize = if (isTv) 96.dp else 48.dp
    val panelStart = MaterialTheme.colorScheme.surfaceContainerHighest
    val panelEnd = MaterialTheme.colorScheme.surfaceContainerLow
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            // The artwork panel is painted, not laid out: a live channel has no
            // poster, and drawing it lets the card take the height its text
            // needs instead of reserving a fixed image box.
            .drawBehind {
                val width = panelWidth.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(panelStart, panelEnd),
                        endX = width,
                    ),
                    size = androidx.compose.ui.geometry.Size(width, size.height),
                )
            }
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(panelWidth)
                .padding(if (isTv) AppSpacing.Md else AppSpacing.Sm),
            contentAlignment = Alignment.Center,
        ) {
            ChannelPreviewPanel(
                stream = channel,
                state = previewState,
                logoSize = logoSize,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(
                    horizontal = if (isTv) AppSpacing.Lg else AppSpacing.Md,
                    vertical = AppSpacing.Sm,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                // "On air" is a claim about a programme: without one, the badge
                // would be lying about the channel.
                if (program != null) {
                    LiveBadge(label = stringResource(R.string.live_on_air))
                }
                quality?.let { MonoTag(text = it) }
            }
            val number = channel.manualNumber ?: channel.channelNumber
            MonoLabel(
                text = if (number != null) {
                    stringResource(R.string.live_channel_line, number, channel.displayName)
                } else {
                    channel.displayName
                },
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = program?.let { spoilerTitle(it.title) }
                    ?: stringResource(R.string.live_no_guide),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            program?.description?.takeIf { it.isNotBlank() }?.let { description ->
                spoilerDescription(description)?.let { shown ->
                    Text(
                        text = shown,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (program != null) {
                val progress = program.progressAt(now)
                val progressLabel = stringResource(
                    R.string.live_programme_progress,
                    (progress * 100).toInt(),
                    TimeFormat.duration(now, program.endUtc),
                )
                val rangeLabel = TimeFormat.range(program.startUtc, program.endUtc)
                if (isTv) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MonoLabel(text = rangeLabel)
                        MonoLabel(text = progressLabel, color = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MonoLabel(text = rangeLabel)
                        MonoLabel(text = progressLabel, color = MaterialTheme.colorScheme.primary)
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(AppRadius.PillShape),
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                PillButton(
                    label = stringResource(R.string.live_watch_now),
                    icon = Icons.Outlined.LiveTv,
                    tone = PillTone.Primary,
                    onClick = onPlay,
                )
                if (isTv) {
                    PillButton(
                        label = stringResource(R.string.live_add_multiview),
                        icon = Icons.Outlined.GridView,
                        onClick = onAddToMultiview,
                    )
                } else {
                    // Phones keep the secondary action beside the primary one;
                    // the icon-only target keeps the programme time and a full
                    // channel row instead of wrapping a second button row.
                    IconPill(
                        icon = Icons.Outlined.GridView,
                        contentDescription = stringResource(R.string.live_add_multiview),
                        onClick = onAddToMultiview,
                    )
                }
                if (previewEnabled) {
                    val previewing = previewState.active && previewState.channel?.id == channel.id
                    val label = stringResource(
                        if (previewing) {
                            AppR.string.live_home_preview_stop
                        } else {
                            AppR.string.live_home_preview
                        }
                    )
                    if (isTv) {
                        PillButton(
                            label = label,
                            icon = if (previewing) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            onClick = onTogglePreview,
                        )
                    } else {
                        IconPill(
                            icon = if (previewing) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = label,
                            onClick = onTogglePreview,
                        )
                    }
                }
            }
        }
    }
}

/**
 * One scrollable row of filters: favourites, radio, best picture, the locked
 * groups and every category, with the size of the list at the end.
 */
@Composable
private fun LiveFilterRow(
    categories: List<Category>,
    filters: LiveFilters,
    tags: List<String>,
    allCategories: String,
    count: Int,
    hasPin: Boolean,
    lockedCount: Int,
    previewEnabled: Boolean,
    onSelectCategory: (Long?) -> Unit,
    onSelectTag: (String?) -> Unit,
    onToggleFavourites: () -> Unit,
    onToggleRadio: () -> Unit,
    onToggleQualitySort: () -> Unit,
    onTogglePreview: () -> Unit,
    onUnlockGroups: () -> Unit,
    onManageGroups: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalIsTv.current
    val countLabel = stringResource(R.string.live_channels_count, "%,d".format(java.util.Locale.US, count))
    Column(modifier = modifier.fillMaxWidth()) {
        // On a phone the size of the list gets its own line; on a television it
        // rides beside the filters so the grid starts a row higher.
        if (!isTv) {
            MonoLabel(
                text = countLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentWidth(Alignment.End)
                    .padding(bottom = AppSpacing.Xs),
            )
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            contentPadding = PaddingValues(end = AppSpacing.Md),
        ) {
            item(key = "all") {
                FilterPill(
                    label = allCategories,
                    selected = filters.categoryId == null && !filters.favouritesOnly && filters.tag == null,
                    onClick = { onSelectCategory(null) },
                )
            }
            item(key = "favourites") {
                FilterPill(
                    label = stringResource(R.string.favourite_filter),
                    selected = filters.favouritesOnly,
                    icon = Icons.Outlined.StarBorder,
                    onClick = onToggleFavourites,
                )
            }
            item(key = "radio") {
                FilterPill(
                    label = stringResource(R.string.live_radio),
                    selected = filters.radioOnly,
                    onClick = onToggleRadio,
                )
            }
            item(key = "quality") {
                FilterPill(
                    label = stringResource(R.string.live_sort_quality),
                    selected = filters.sortByQuality,
                    onClick = onToggleQualitySort,
                )
            }
            item(key = "preview") {
                FilterPill(
                    label = stringResource(AppR.string.live_home_preview),
                    selected = previewEnabled,
                    icon = if (previewEnabled) {
                        Icons.Outlined.VisibilityOff
                    } else {
                        Icons.Outlined.Visibility
                    },
                    onClick = onTogglePreview,
                )
            }
            // The parental gate is a real action, not a filter: it belongs beside
            // the list it unlocks.
            if (hasPin && lockedCount > 0 && categories.none { it.locked }) {
                item(key = "locked") {
                    FilterPill(
                        label = stringResource(R.string.parental_locked_groups),
                        selected = false,
                        onClick = onUnlockGroups,
                    )
                }
            }
            items(tags, key = { "tag-$it" }) { tag ->
                FilterPill(
                    label = "#$tag",
                    selected = tag == filters.tag,
                    onClick = { onSelectTag(if (tag == filters.tag) null else tag) },
                )
            }
            items(categories, key = { "cat-${it.id}" }) { category ->
                FilterPill(
                    label = category.customName ?: category.name,
                    selected = category.id == filters.categoryId,
                    onClick = { onSelectCategory(category.id) },
                )
            }
        }
        if (isTv) {
            MonoLabel(
                text = countLabel,
                modifier = Modifier.padding(start = AppSpacing.Sm),
            )
        }
        Spacer(Modifier.width(if (isTv) AppSpacing.Xs else AppSpacing.Sm))
        Box(
            modifier = Modifier
                .size(MinimumTouchTarget)
                .clip(AppRadius.PillShape)
                .tvFocusable(AppRadius.PillShape, borderColor = MaterialTheme.colorScheme.primary)
                .clickable(onClick = onManageGroups),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = stringResource(R.string.manage_groups_open),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    }
}

@Composable
private fun ChannelGrid(
    items: LazyPagingItems<Stream>,
    nowPlaying: Map<String, EpgProgram>,
    favouriteUids: Set<String>,
    qualityLabels: Map<Long, String>,
    lastPosition: LiveTvViewModel.ChannelPosition?,
    previewState: ChannelPreviewUiState,
    previewEnabled: Boolean,
    onChannelFocused: (Int, Long) -> Unit,
    onChannelClick: (Stream) -> Unit,
    onToggleFavourite: (Stream) -> Unit,
    onMapEpg: (Stream) -> Unit,
    onManage: (Stream) -> Unit,
    onLongPress: (Stream) -> Unit,
    onPreview: (Stream) -> Unit,
    onFocused: (Stream) -> Unit,
    onBlurred: (Stream) -> Unit,
    viewerNavigated: Boolean,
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
            // The design is a two-column grid for the 10-foot layout; a phone
            // keeps one column, where the same card has room for its telemetry.
            val wide = LocalIsTv.current || LocalWindowWidth.current.isExpanded
            val columns = if (wide) 2 else 1
            val gridState = rememberLazyGridState()
            val target = remember { FocusRequester() }
            // Reset the "already restored" latch whenever the saved channel changes,
            // so a different return target is not skipped on the stale latch.
            var restored by remember(lastPosition?.id) { mutableStateOf(false) }
            // Coming back from the player must land on the channel that was
            // playing, not on whatever happens to be first. The scroll and the
            // id live in the ViewModel because this screen is disposed while the
            // player is on top. A viewer who already pressed a key chose the
            // focus: the late load only restores an untouched screen.
            // The target's grid index (including paging placeholders) is the real
            // trigger: when the saved channel arrives in a later page, this changes
            // from -1 and the restore runs once, without polling or delays.
            val targetIndex = if (lastPosition == null || viewerNavigated || restored) -1 else items.itemSnapshotList.let { snapshot ->
                val pos = snapshot.items.indexOfFirst { it.id == lastPosition.id }
                if (pos < 0) -1 else snapshot.placeholdersBefore + pos
            }
            LaunchedEffect(targetIndex, lastPosition?.id, viewerNavigated) {
                if (targetIndex < 0) return@LaunchedEffect
                bestEffort { gridState.scrollToItem(targetIndex) }
                withFrameNanos { }
                if (!viewerNavigated) {
                    bestEffort { target.requestFocus() }
                }
            }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columns),
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = AppSpacing.Xs, bottom = AppSpacing.Lg),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                items(count = items.itemCount, key = items.itemKey { it.id }) { index ->
                    val stream = items[index]
                    if (stream != null) {
                        val program = stream.nowPlayingIn(nowPlaying)
                        ChannelRow(
                            stream = stream,
                            program = program,
                            onClick = { onChannelClick(stream) },
                            onMapEpg = if (program == null) onMapEpg else null,
                            isFavourite = stream.favouriteKey in favouriteUids,
                            onToggleFavourite = { onToggleFavourite(stream) },
                            onManage = { onManage(stream) },
                            onLongPress = { onLongPress(stream) },
                            quality = qualityLabels[stream.id]
                                ?: com.iptvplayer.core.player.ChannelQuality
                                    .estimate(stream.displayName)
                                    ?.let { "≈ $it" },
                            focusRequester = if (lastPosition?.id == stream.id) target else null,
                            onFocused = {
                                onChannelFocused(index, stream.id)
                                onFocused(stream)
                                if (!viewerNavigated && !restored && stream.id == lastPosition?.id) {
                                    restored = true
                                }
                            },
                            onBlur = { onBlurred(stream) },
                            previewActive = previewState.active && previewState.channel?.id == stream.id,
                            onPreview = if (previewEnabled) {
                                { onPreview(stream) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

/** The keys a viewer uses to move and confirm: they mean the viewer chose the focus. */
private fun Key.isViewerNavigation(): Boolean = when (this) {
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter,
    -> true
    else -> false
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
                            TextButton(modifier = Modifier.controlFocus(), onClick = { onRemove(source.id) }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
                TvTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        invalid = false
                    },
                    singleLine = true,
                    isError = invalid,
                    label = { Text(stringResource(R.string.sources_add_hint)) },
                    modifier = Modifier.fillMaxWidth().controlFocus(AppRadius.MdShape),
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
            TextButton(modifier = Modifier.controlFocus(), onClick = {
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
            TextButton(modifier = Modifier.controlFocus(), onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
