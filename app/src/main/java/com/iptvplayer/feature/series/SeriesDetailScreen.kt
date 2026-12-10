package com.iptvplayer.feature.series

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.ErrorState
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.core.ui.modifier.tvFocusable

/**
 * One series: artwork, then seasons and episodes.
 *
 * Flat M3U series have no episode tree, so they degrade to a single play action
 * instead of pretending to have episodes.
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

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.tvFocusable(
                    CircleShape,
                    borderColor = MaterialTheme.colorScheme.primary,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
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

    Column(modifier = modifier.fillMaxSize()) {
        SeriesHeader(stream = state.stream, episodeCount = state.episodes.size)

        when {
            // Flat M3U series: the stream is the series.
            state.episodes.isEmpty() && state.flat -> EmptyState(
                title = stringResource(R.string.series_flat_title),
                message = stringResource(R.string.series_flat_body),
                icon = Icons.Outlined.VideoLibrary,
                actionLabel = stringResource(R.string.action_play),
                onAction = { onPlayStream(state.stream) },
                modifier = Modifier.weight(1f),
            )

            // Xtream series the provider publishes nothing for.
            state.episodes.isEmpty() -> EmptyState(
                title = stringResource(R.string.series_no_episodes_title),
                message = stringResource(R.string.series_no_episodes_body),
                icon = Icons.Outlined.VideoLibrary,
                actionLabel = stringResource(R.string.action_retry),
                onAction = onRefresh,
                modifier = Modifier.weight(1f),
            )

            else -> {
                if (seasons.size > 1) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(seasons, key = { it }) { value ->
                            FilterChip(
                                selected = value == season,
                                onClick = { picked = value },
                                label = { Text(stringResource(R.string.series_season, value)) },
                            )
                        }
                    }
                }
                val visible = state.episodes.filter { it.season == season }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(visible, key = { it.id }) { episode ->
                        EpisodeRow(episode = episode, onClick = { onPlayEpisode(episode) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesHeader(
    stream: Stream,
    episodeCount: Int,
) {
    Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Box(
            modifier = Modifier
                .width(132.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
            contentAlignment = Alignment.Center,
        ) {
            // The icon covers both a blank URL and a dead one: the artwork
            // must never reduce to an empty grey box.
            var artFailed by remember(stream.effectiveLogoUrl) { mutableStateOf(false) }
            if (stream.effectiveLogoUrl.isNullOrBlank() || artFailed) {
                Icon(
                    imageVector = Icons.Outlined.VideoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp),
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
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stream.displayName,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (episodeCount > 0) {
                Text(
                    text = stringResource(R.string.series_episodes_count, episodeCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: Episode,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.series_episode_number, episode.episodeNumber) +
                    "  ·  " + episode.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = episode.plot
                ?: episode.durationSeconds?.let { stringResource(R.string.series_minutes, it / 60) }
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = stringResource(R.string.action_play),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
