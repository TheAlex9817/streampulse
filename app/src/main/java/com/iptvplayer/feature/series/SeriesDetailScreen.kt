package com.iptvplayer.feature.series

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.chipFocusColor
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.components.MonoTag
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.modifier.focusRing
import com.iptvplayer.core.ui.modifier.minTouchTarget
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.core.ui.theme.monoStyle

/**
 * One series: the artwork and its facts on the left, the episodes on the right.
 *
 * The split is the design's 4/8 column layout on a television and a single column
 * on a phone. Flat M3U series have no episode tree, so they degrade to a single
 * play action instead of pretending to have episodes.
 */
@Composable
fun SeriesDetailScreen(
    onPlayEpisode: (Episode) -> Unit,
    onPlayStream: (Stream) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SeriesDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val overscan = if (LocalIsTv.current) 48.dp else 0.dp

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = overscan),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 12.dp),
        ) {
            IconPill(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.action_back),
                onClick = onBack,
            )
        }

        when (val current = state) {
            SeriesDetailState.Loading -> LoadingBox(Modifier.weight(1f))

            SeriesDetailState.Syncing -> EmptyState(
                title = stringResource(R.string.series_loading_episodes),
                icon = Icons.Outlined.VideoLibrary,
                modifier = Modifier.weight(1f),
            )

            is SeriesDetailState.Failed -> ErrorState(
                message = current.message.ifBlank { stringResource(R.string.series_not_found) },
                onRetry = viewModel::refresh,
                retryLabel = stringResource(R.string.action_retry),
                modifier = Modifier.weight(1f),
            )

            is SeriesDetailState.Ready -> SeriesBody(
                state = current,
                onPlayEpisode = onPlayEpisode,
                onPlayStream = onPlayStream,
                onRefresh = viewModel::refresh,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SeriesBody(
    state: SeriesDetailState.Ready,
    onPlayEpisode: (Episode) -> Unit,
    onPlayStream: (Stream) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val seasons = remember(state.episodes) {
        state.episodes.map { it.season }.distinct().sorted()
    }
    var picked by remember(state.stream.id) { mutableStateOf<Int?>(null) }
    val season = picked ?: seasons.firstOrNull()
    val wide = LocalIsTv.current || LocalWindowWidth.current.isExpanded

    when {
        // Flat M3U series: the stream is the series.
        state.episodes.isEmpty() && state.flat -> Column(modifier = modifier) {
            SeriesSummary(
                stream = state.stream,
                episodeCount = 0,
                onPlay = { onPlayStream(state.stream) },
            )
            EmptyState(
                title = stringResource(R.string.series_flat_title),
                message = stringResource(R.string.series_flat_body),
                icon = Icons.Outlined.VideoLibrary,
                actionLabel = stringResource(R.string.action_play),
                onAction = { onPlayStream(state.stream) },
                modifier = Modifier.weight(1f),
            )
        }

        // Xtream series the provider publishes nothing for.
        state.episodes.isEmpty() -> Column(modifier = modifier) {
            SeriesSummary(
                stream = state.stream,
                episodeCount = 0,
                onPlay = { onPlayStream(state.stream) },
            )
            EmptyState(
                title = stringResource(R.string.series_no_episodes_title),
                message = stringResource(R.string.series_no_episodes_body),
                icon = Icons.Outlined.VideoLibrary,
                actionLabel = stringResource(R.string.action_retry),
                onAction = onRefresh,
                modifier = Modifier.weight(1f),
            )
        }

        else -> {
            val visible = state.episodes.filter { it.season == season }
            val first = visible.firstOrNull()
            val summary: @Composable (Modifier) -> Unit = { summaryModifier ->
                SeriesSummary(
                    stream = state.stream,
                    episodeCount = visible.size,
                    season = season,
                    onPlay = first?.let { episode -> { onPlayEpisode(episode) } },
                    modifier = summaryModifier,
                )
            }
            val episodes: @Composable (Modifier) -> Unit = { listModifier ->
                Column(modifier = listModifier) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.series_episodes_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        MonoLabel(text = stringResource(R.string.series_episodes_count, visible.size))
                    }
                    if (seasons.size > 1) {
                        LazyRow(
                            contentPadding = PaddingValues(vertical = AppSpacing.Sm),
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                        ) {
                            items(seasons, key = { it }) { value ->
                                SeasonPill(
                                    label = stringResource(R.string.series_season, value),
                                    selected = value == season,
                                    onClick = { picked = value },
                                )
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = AppSpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                    ) {
                        items(visible, key = { it.id }) { episode ->
                            EpisodeCard(
                                episode = episode,
                                featured = episode.id == first?.id,
                                onClick = { onPlayEpisode(episode) },
                            )
                        }
                    }
                }
            }
            if (wide) {
                Row(modifier = modifier.fillMaxSize()) {
                    summary(Modifier.width(360.dp))
                    Spacer(Modifier.width(AppSpacing.Xl))
                    episodes(Modifier.weight(1f))
                }
            } else {
                Column(modifier = modifier.fillMaxSize()) {
                    summary(Modifier.fillMaxWidth())
                    episodes(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * The left column of the design: artwork, the facts, the plot and one play
 * action. The poster keeps its 2:3 ratio instead of the design's 16:9: provider
 * series artwork is portrait, and cropping it to a video frame cuts the title.
 */
@Composable
private fun SeriesSummary(
    stream: Stream,
    episodeCount: Int,
    onPlay: (() -> Unit)?,
    modifier: Modifier = Modifier,
    season: Int? = null,
) {
    val quality = com.iptvplayer.core.player.ChannelQuality.estimate(stream.displayName)
    val shape = RoundedCornerShape(AppRadius.Xxl)
    Column(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(AppSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .clip(RoundedCornerShape(AppRadius.Lg))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center,
        ) {
            // The icon covers both a blank URL and a dead one: the artwork must
            // never reduce to an empty grey box.
            var artFailed by remember(stream.effectiveLogoUrl) { mutableStateOf(false) }
            if (stream.effectiveLogoUrl.isNullOrBlank() || artFailed) {
                Icon(
                    imageVector = Icons.Outlined.VideoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp),
                )
            } else {
                AsyncImage(
                    model = stream.effectiveLogoUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    onError = { _ -> artFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            quality?.let { MonoTag(text = it) }
            MonoLabel(
                text = if (episodeCount > 0) {
                    listOfNotNull(
                        season?.let { stringResource(R.string.series_season, it) },
                        stringResource(R.string.series_episodes_count, episodeCount),
                    ).joinToString(" · ")
                } else {
                    stringResource(R.string.series_flat_title)
                },
            )
        }
        Text(
            text = stream.displayName,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (onPlay != null) {
            PillButton(
                label = stringResource(R.string.series_play_first),
                icon = Icons.Filled.PlayArrow,
                tone = PillTone.Primary,
                onClick = onPlay,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** One season of the switcher: a pill in the shell's language. */
@Composable
private fun SeasonPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .minTouchTarget()
            .clip(AppRadius.PillShape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            )
            .then(
                if (selected) {
                    Modifier
                } else {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, AppRadius.PillShape)
                },
            )
            .focusRing(AppRadius.PillShape, color = chipFocusColor(selected))
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
        )
    }
}

/**
 * One episode: the S01E01 badge, the name and the duration, the plot, and a play
 * action. The first episode of the season is the loud one, because it is where a
 * viewer starts.
 */
@Composable
private fun EpisodeCard(
    episode: Episode,
    featured: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .minTouchTarget()
            .clip(shape)
            .background(
                if (featured) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .focusRing(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Md, vertical = 12.dp),
    ) {
        Text(
            text = "S%02dE%02d".format(episode.season, episode.episodeNumber),
            style = monoStyle(small = true),
            color = if (featured) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .clip(RoundedCornerShape(AppRadius.Sm))
                .background(
                    if (featured) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                )
                .padding(horizontal = AppSpacing.Sm, vertical = AppSpacing.Xs),
        )
        Spacer(Modifier.width(AppSpacing.Md))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                episode.durationSeconds?.let { seconds ->
                    Spacer(Modifier.width(AppSpacing.Sm))
                    MonoLabel(text = stringResource(R.string.series_minutes, seconds / 60))
                }
            }
            episode.plot?.takeIf { it.isNotBlank() }?.let { plot ->
                Text(
                    text = plot,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(AppSpacing.Sm))
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(
                    if (featured) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                )
                .then(
                    if (featured) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.action_play),
                tint = if (featured) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
