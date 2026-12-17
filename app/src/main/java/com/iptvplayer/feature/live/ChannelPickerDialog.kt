package com.iptvplayer.feature.live

import androidx.compose.foundation.clickable
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.modifier.focusRing
import com.iptvplayer.core.ui.theme.AppRadius
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import androidx.compose.foundation.shape.RoundedCornerShape

/** The shared live-channel picker used by Multiview and the floating windows. */
@Composable
internal fun ChannelPickerDialog(
    title: String,
    query: String,
    results: List<Stream>,
    onQueryChange: (String) -> Unit,
    onPick: (Stream) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = Modifier.padding(16.dp).fillMaxWidth().heightIn(max = 560.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.multiview_search)) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).controlFocus(AppRadius.MdShape),
                )
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(results, key = { it.id }) { stream ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRing(AppRadius.MdShape)
                                .clickable { onPick(stream) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChannelLogo(
                                url = stream.effectiveLogoUrl,
                                contentDescription = null,
                                size = 34.dp,
                                name = stream.displayName,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stream.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
