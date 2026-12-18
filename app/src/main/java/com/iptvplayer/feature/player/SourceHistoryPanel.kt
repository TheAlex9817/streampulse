package com.iptvplayer.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iptvplayer.R
import com.iptvplayer.core.player.ChannelQuality
import com.iptvplayer.core.player.SourceStats

/** One configured live source and its observed stability, if any. */
data class SourceHistoryEntry(
    /** Explicit source position: 0 is the playlist primary, 1+ alternatives. */
    val index: Int,
    val stats: SourceStats?,
)

/**
 * Per-source stability history shown inside the live player's info panel.
 *
 * It only shows observations the player really made while playing this channel:
 * no source URL, credential or speculative scan ever appears here.
 */
@Composable
internal fun SourceHistorySection(
    entries: List<SourceHistoryEntry>,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.source_history_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 8.dp),
        )
        entries.forEach { entry ->
            val label = if (entry.index == 0) {
                stringResource(R.string.source_history_primary)
            } else {
                stringResource(R.string.source_history_alternative, entry.index)
            }
            val details = sourceHistoryDetails(entry.stats)
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun sourceHistoryDetails(stats: SourceStats?): String {
    if (stats == null || !stats.known) {
        return stringResource(R.string.source_history_no_observations)
    }
    val counts = stringResource(
        R.string.source_history_counts,
        stats.plays,
        stats.interruptions,
        stats.failures,
    )
    val quality = ChannelQuality.label(stats.width, stats.height, stats.bitrateBps) ?: return counts
    return "$counts · ${stringResource(R.string.source_history_quality, quality)}"
}
