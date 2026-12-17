package com.iptvplayer.feature.playlists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.iptvplayer.core.ui.theme.LocalIsTv
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.noMask
import com.iptvplayer.core.ui.passwordMask
import com.iptvplayer.core.ui.theme.AppRadius

@Composable
fun AddPlaylistScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AddPlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    var fieldFocused by remember { mutableStateOf(false) }

    // With a field focused (and the IME already dismissed), Back must clear the
    // focus instead of popping the screen and losing the form.
    BackHandler(enabled = fieldFocused) {
        focusManager.clearFocus()
        fieldFocused = false
    }

    val summary = state.imported
    if (summary != null) {
        ImportedPanel(
            summary = summary,
            onDone = onFinished,
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.add_playlist_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.add_playlist_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // The design leads with the phone hand-off: on a television, typing is
        // the last resort.
        PillButton(
            label = stringResource(R.string.add_playlist_qr),
            icon = Icons.Outlined.QrCode2,
            onClick = viewModel::startQrImport,
            modifier = Modifier.fillMaxWidth(),
        )

        PlaylistField(
            value = state.url,
            onValueChange = viewModel::onUrlChange,
            label = stringResource(R.string.add_playlist_url),
            keyboardType = KeyboardType.Uri,
            supportingText = state.detected?.let { type ->
                { Text(stringResource(type.detectedLabelRes())) }
            },
            onFocusChanged = { fieldFocused = it },
            modifier = Modifier.fillMaxWidth(),
        )

        val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                viewModel.onUrlChange(uri.toString())
            }
        }
        TextButton(onClick = { fileLauncher.launch(arrayOf("text/*", "application/*", "*/*")) }) {
            Text(
                text = stringResource(R.string.add_playlist_pick_file),
                color = MaterialTheme.colorScheme.primary,
            )
        }

        PlaylistField(
            value = state.name,
            onValueChange = viewModel::onNameChange,
            label = stringResource(R.string.add_playlist_name),
            onFocusChanged = { fieldFocused = it },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PlaylistField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                label = stringResource(
                    if (state.detected == PlaylistType.STALKER) R.string.add_playlist_mac
                    else R.string.add_playlist_username,
                ),
                onFocusChanged = { fieldFocused = it },
                modifier = Modifier.weight(1f),
            )
            if (state.detected != PlaylistType.STALKER) {
                PlaylistField(
                    value = state.password,
                    onValueChange = viewModel::onPasswordChange,
                    label = stringResource(R.string.add_playlist_password),
                    keyboardType = KeyboardType.Password,
                    secure = true,
                    onFocusChanged = { fieldFocused = it },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        PlaylistField(
            value = state.epgUrl,
            onValueChange = viewModel::onEpgUrlChange,
            label = stringResource(R.string.add_playlist_epg_url),
            keyboardType = KeyboardType.Uri,
            onFocusChanged = { fieldFocused = it },
            modifier = Modifier.fillMaxWidth(),
        )

        PlaylistField(
            value = state.userAgent,
            onValueChange = viewModel::onUserAgentChange,
            label = stringResource(R.string.add_playlist_user_agent),
            imeAction = ImeAction.Done,
            onFocusChanged = { fieldFocused = it },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = state.autoRefresh,
                onCheckedChange = viewModel::onAutoRefreshChange,
            )
            Spacer(Modifier.size(12.dp))
            Text(
                text = stringResource(R.string.settings_auto_refresh),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        state.error?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            PillButton(
                label = stringResource(R.string.action_save),
                icon = Icons.Filled.Add,
                tone = PillTone.Primary,
                enabled = state.url.isNotBlank() && !state.importing,
                onClick = viewModel::save,
            )
            if (state.importing) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Text(
                    text = stringResource(R.string.add_playlist_importing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    state.qrUrl?.let { url ->
        QrImportDialog(url = url, onDismiss = viewModel::stopQrImport)
    }
    state.qrError?.let { message ->
        QrErrorDialog(message = message, onDismiss = viewModel::stopQrImport)
    }
}

@Composable
internal fun PlaylistField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    secure: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    MaskedTextField(
        secure = secure,
        value = value,
        onValueChange = onValueChange,
        label = label,
        keyboardType = keyboardType,
        imeAction = imeAction,
        supportingText = supportingText,
        modifier = modifier.bringIntoViewOnFocus(onFocusChanged),
        focusManager = focusManager,
    )
}

/** One outlined field, masked or not. See [passwordMask] for why the mask is indirect. */
@Composable
private fun MaskedTextField(
    secure: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    supportingText: (@Composable () -> Unit)?,
    modifier: Modifier,
    focusManager: FocusManager,
) {
    val isTv = LocalIsTv.current
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    if (isTv && editing) {
        LaunchedEffect(Unit) { keyboard?.show() }
    }
    val editGate = if (!isTv) Modifier else Modifier
        .onFocusChanged {
            if (!it.isFocused && editing) {
                editing = false
                keyboard?.hide()
            }
        }
        .onPreviewKeyEvent { event ->
            val confirm = event.key == Key.Enter || event.key == Key.DirectionCenter ||
                event.key == Key.NumPadEnter
            if (editing || !confirm) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyUp) editing = true
            true
        }
    OutlinedTextField(
        readOnly = isTv && !editing,
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(label) },
        supportingText = supportingText,
        shape = AppRadius.MdShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onNext = { focusManager.moveFocus(FocusDirection.Down) },
            onDone = { focusManager.clearFocus() },
        ),
        visualTransformation = if (secure) passwordMask() else noMask(),
        modifier = modifier.then(editGate),
    )
}

/**
 * Keeps the focused field visible in a scrolling form. Without this, a remote
 * can move focus to a field below the fold and leave it off screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.bringIntoViewOnFocus(onFocusChanged: (Boolean) -> Unit = {}): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    return this
        .bringIntoViewRequester(requester)
        .onFocusChanged { focusState ->
            onFocusChanged(focusState.isFocused)
            if (focusState.isFocused) {
                scope.launch { requester.bringIntoView() }
            }
        }
}

@Composable
private fun QrImportDialog(url: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.add_playlist_qr_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.add_playlist_qr_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                com.iptvplayer.core.ui.QrImage(
                    text = url,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
                TextButton(onClick = onDismiss, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

@Composable
private fun QrErrorDialog(message: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = onDismiss, modifier = Modifier.padding(top = 12.dp)) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}


@Composable
private fun ImportedPanel(
    summary: ImportSummary,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.add_playlist_done_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = pluralStringResource(
                R.plurals.playlist_channels_imported,
                summary.live,
                summary.live,
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        // Movies and series are optional: a live-only playlist has none, and a
        // zero line would only add noise.
        val extras = buildList {
            if (summary.movies > 0) {
                add(
                    pluralStringResource(
                        R.plurals.playlist_movies_imported,
                        summary.movies,
                        summary.movies,
                    ),
                )
            }
            if (summary.series > 0) {
                add(
                    pluralStringResource(
                        R.plurals.playlist_series_imported,
                        summary.series,
                        summary.series,
                    ),
                )
            }
        }
        if (extras.isNotEmpty()) {
            Text(
                text = extras.joinToString("  ·  "),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Button(
            onClick = onDone,
            modifier = Modifier.padding(top = 24.dp),
        ) {
            Text(stringResource(R.string.action_done))
        }
    }
}

private fun PlaylistType.detectedLabelRes(): Int = when (this) {
    PlaylistType.M3U -> R.string.add_playlist_detected_m3u
    PlaylistType.XTREAM -> R.string.add_playlist_detected_xtream
    PlaylistType.STALKER -> R.string.add_playlist_detected_stalker
}
