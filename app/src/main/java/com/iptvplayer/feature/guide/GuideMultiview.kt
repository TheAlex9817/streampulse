package com.iptvplayer.feature.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.iptvplayer.R as AppR
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.theme.AppSpacing

/** One EPG event the viewer marked for the automatic mosaic. */
data class GuideMultiviewSelection(
    val stream: Stream,
    val program: EpgProgram,
)

/**
 * A channel has at most one selected event: picking another programme on the
 * same channel replaces it, and picking the same one again unselects it.
 */
internal fun toggleGuideMultiviewSelection(
    current: List<GuideMultiviewSelection>,
    stream: Stream,
    program: EpgProgram,
): List<GuideMultiviewSelection> {
    val index = current.indexOfFirst { it.stream.id == stream.id }
    if (index < 0) return current + GuideMultiviewSelection(stream, program)
    val existing = current[index]
    if (existing.program.startUtc == program.startUtc) {
        return current.filterIndexed { position, _ -> position != index }
    }
    return current.toMutableList().also {
        it[index] = GuideMultiviewSelection(stream, program)
    }
}

/** Channels in selection order, one entry per pane the mosaic will open. */
internal fun guideMultiviewStreamIds(selection: List<GuideMultiviewSelection>): List<Long> =
    selection.map { it.stream.id }.distinct()

internal fun GuideMultiviewSelection.matches(stream: Stream, program: EpgProgram): Boolean =
    this.stream.id == stream.id && this.program.startUtc == program.startUtc

/** Bar shown while there is a multi-event selection waiting to open Multiview. */
@Composable
internal fun GuideMultiviewBar(
    count: Int,
    onOpen: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (com.iptvplayer.core.ui.theme.LocalIsTv.current) 0.dp else 12.dp)
            .padding(vertical = AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        Text(
            text = stringResource(AppR.string.guide_multiview_selected, count),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        PillButton(
            label = stringResource(AppR.string.guide_multiview_open),
            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
            tone = PillTone.Primary,
            onClick = onOpen,
        )
        IconPill(
            icon = Icons.Outlined.Close,
            contentDescription = stringResource(AppR.string.guide_multiview_clear),
            onClick = onClear,
        )
    }
}
