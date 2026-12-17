package com.iptvplayer.feature.live

import androidx.compose.foundation.clickable
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.modifier.focusRing
import com.iptvplayer.core.ui.theme.AppRadius
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream

/**
 * Lets the user bind a channel to one of the XMLTV ids present in the imported
 * guide. Matching is normally automatic (M3U `tvg-id` / Xtream `epg_channel_id`),
 * but a provider's id rarely matches the guide's, so a manual fallback is needed.
 */
@Composable
fun EpgMappingDialog(
    stream: Stream,
    availableChannels: List<String>,
    currentProgram: (String) -> EpgProgram?,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val filtered = remember(availableChannels, filter) {
        val clean = filter.trim()
        if (clean.isEmpty()) availableChannels
        else availableChannels.filter { it.contains(clean, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.epg_map_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.epg_map_body, stream.displayName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (availableChannels.isEmpty()) {
                    Text(
                        text = stringResource(R.string.epg_map_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.epg_map_filter)) },
                        modifier = Modifier.fillMaxWidth().controlFocus(AppRadius.MdShape),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                        items(filtered, key = { it }) { id ->
                            EpgChannelRow(
                                id = id,
                                program = currentProgram(id),
                                selected = id == stream.epgKey,
                                onClick = { onPick(id) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (stream.epgKey != null) {
                TextButton(modifier = Modifier.controlFocus(), onClick = onClear) {
                    Text(stringResource(R.string.epg_map_clear))
                }
            }
        },
        dismissButton = {
            TextButton(modifier = Modifier.controlFocus(), onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun EpgChannelRow(
    id: String,
    program: EpgProgram?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusRing(AppRadius.MdShape)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = id,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (program != null) {
            Text(
                text = program.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
