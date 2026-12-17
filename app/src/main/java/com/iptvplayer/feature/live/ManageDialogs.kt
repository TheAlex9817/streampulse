package com.iptvplayer.feature.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.theme.AppRadius

/**
 * Everything the channel dialog can change, in one value.
 */
data class ChannelEdit(
    val name: String,
    val number: Int?,
    val tag: String,
    val offsetMinutes: Int,
    val audioLanguage: String,
    val subtitleLanguage: String,
    val showOnTvHome: Boolean,
    val forceSoftwareDecoder: Boolean,
)

/**
 * Per-channel preferences: a display name, a manual number, a tag, a guide
 * offset, audio/subtitle languages and hiding. The provider's own values are
 * never overwritten in the database.
 */
@Composable
fun ChannelManageDialog(
    stream: Stream,
    onSave: (ChannelEdit) -> Unit,
    onHide: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(stream.id) { mutableStateOf(stream.customName.orEmpty()) }
    var number by remember(stream.id) { mutableStateOf(stream.manualNumber?.toString().orEmpty()) }
    var tag by remember(stream.id) { mutableStateOf(stream.tag.orEmpty()) }
    var offset by remember(stream.id) { mutableStateOf(stream.epgOffsetMinutes.toString()) }
    var audioLanguage by remember(stream.id) { mutableStateOf(stream.audioLanguage.orEmpty()) }
    var subtitleLanguage by remember(stream.id) { mutableStateOf(stream.subtitleLanguage.orEmpty()) }
    var showOnTvHome by remember(stream.id) { mutableStateOf(stream.showOnTvHome) }
    var forceSoftware by remember(stream.id) { mutableStateOf(stream.forceSoftwareDecoder) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stream.name) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                // The dialog now holds several fields and switches: on a TV
                // they do not fit at once, so the content scrolls.
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                TvTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.manage_channel_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TvTextField(
                    value = number,
                    onValueChange = { text -> if (text.length <= 5 && text.all { it.isDigit() }) number = text },
                    singleLine = true,
                    label = { Text(stringResource(R.string.manage_channel_number)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TvTextField(
                    value = tag,
                    onValueChange = { tag = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.manage_channel_tag)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TvTextField(
                    value = offset,
                    onValueChange = { text ->
                        if (text.length <= 4 && (text == "-" || text.toIntOrNull() != null)) offset = text
                    },
                    singleLine = true,
                    label = { Text(stringResource(R.string.manage_channel_epg_offset)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TvTextField(
                    value = audioLanguage,
                    onValueChange = { audioLanguage = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.manage_channel_audio_language)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TvTextField(
                    value = subtitleLanguage,
                    onValueChange = { subtitleLanguage = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.manage_channel_subtitle_language)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.manage_channel_tv_home),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(modifier = Modifier.controlFocus(), checked = showOnTvHome, onCheckedChange = { showOnTvHome = it })
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.manage_channel_software_decoder),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(modifier = Modifier.controlFocus(), checked = forceSoftware, onCheckedChange = { forceSoftware = it })
                }
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.controlFocus(), onClick = {
                onSave(
                    ChannelEdit(
                        name = name,
                        number = number.toIntOrNull(),
                        tag = tag,
                        offsetMinutes = offset.toIntOrNull() ?: 0,
                        audioLanguage = audioLanguage,
                        subtitleLanguage = subtitleLanguage,
                        showOnTvHome = showOnTvHome,
                        forceSoftwareDecoder = forceSoftware,
                    ),
                )
                onDismiss()
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(modifier = Modifier.controlFocus(), onClick = {
                    onHide()
                    onDismiss()
                }) { Text(stringResource(R.string.manage_channel_hide)) }
                TextButton(modifier = Modifier.controlFocus(), onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
            }
        },
    )
}

/**
 * Group management: rename, reorder or hide the categories of the current
 * playlist. The dialog lists every category, hidden ones included, so hiding is
 * reversible.
 */
@Composable
fun GroupManageDialog(
    categories: List<Category>,
    onRename: (Category, String) -> Unit,
    onMove: (Category, Int) -> Unit,
    onToggleHidden: (Category) -> Unit,
    onToggleLocked: (Category) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<Category?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manage_groups_title)) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(categories, key = { it.id }) { category ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = category.customName?.takeIf { it.isNotBlank() } ?: category.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (category.hidden) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(modifier = Modifier.controlFocus(), onClick = { onMove(category, -1) }) {
                            Icon(Icons.Outlined.ArrowUpward, contentDescription = stringResource(R.string.manage_group_up))
                        }
                        IconButton(modifier = Modifier.controlFocus(), onClick = { onMove(category, 1) }) {
                            Icon(Icons.Outlined.ArrowDownward, contentDescription = stringResource(R.string.manage_group_down))
                        }
                        IconButton(modifier = Modifier.controlFocus(), onClick = { editing = category }) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.manage_group_rename))
                        }
                        IconButton(modifier = Modifier.controlFocus(), onClick = { onToggleHidden(category) }) {
                            Icon(
                                imageVector = if (category.hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(
                                    if (category.hidden) R.string.manage_group_show else R.string.manage_group_hide,
                                ),
                            )
                        }
                        IconButton(modifier = Modifier.controlFocus(), onClick = { onToggleLocked(category) }) {
                            Icon(
                                imageVector = if (category.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                contentDescription = stringResource(R.string.parental_lock_group),
                                tint = if (category.locked) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.controlFocus(), onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )

    editing?.let { category ->
        var text by remember(category.id) { mutableStateOf(category.customName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.manage_group_rename)) },
            text = {
                TvTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text(category.name) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(modifier = Modifier.controlFocus(), onClick = {
                    onRename(category, text)
                    editing = null
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(modifier = Modifier.controlFocus(), onClick = { editing = null }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}

/**
 * Text field that does not pop the keyboard just because the D-pad landed on
 * it: on a television the viewer confirms first (OK or a tap). Phones keep the
 * normal behaviour.
 */
@Composable
private fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
) {
    if (!LocalIsTv.current) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            label = label,
            modifier = modifier,
        )
        return
    }
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(editing) {
        if (editing) keyboard?.show() else keyboard?.hide()
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        readOnly = !editing,
        label = label,
        modifier = modifier
            .controlFocus(AppRadius.MdShape)
            .onFocusChanged { state ->
                if (!state.isFocused) editing = false
            }
            .onPreviewKeyEvent { event ->
                val confirm = event.type == KeyEventType.KeyUp &&
                    (event.key == Key.Enter || event.key == Key.DirectionCenter || event.key == Key.NumPadEnter)
                if (confirm && !editing) {
                    editing = true
                    true
                } else {
                    false
                }
            },
    )
}
