package com.iptvplayer.feature.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.R
import com.iptvplayer.core.data.model.PlaylistType

@Composable
fun AddPlaylistScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AddPlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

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

        OutlinedTextField(
            value = state.url,
            onValueChange = viewModel::onUrlChange,
            singleLine = true,
            label = { Text(stringResource(R.string.add_playlist_url)) },
            supportingText = state.detected?.let { type ->
                { Text(stringResource(type.detectedLabelRes())) }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )

        val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                viewModel.onUrlChange(uri.toString())
            }
        }
        TextButton(onClick = { fileLauncher.launch(arrayOf("text/*", "application/*", "*/*")) }) {
            Text(stringResource(R.string.add_playlist_pick_file))
        }

        OutlinedTextField(
            value = state.name,
            onValueChange = viewModel::onNameChange,
            singleLine = true,
            label = { Text(stringResource(R.string.add_playlist_name)) },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                singleLine = true,
                label = {
                    Text(
                        stringResource(
                            if (state.detected == PlaylistType.STALKER) R.string.add_playlist_mac
                            else R.string.add_playlist_username
                        ),
                    )
                },
                modifier = Modifier.weight(1f),
            )
            if (state.detected != PlaylistType.STALKER) {
                OutlinedTextField(
                    value = state.password,
                    onValueChange = viewModel::onPasswordChange,
                    singleLine = true,
                    label = { Text(stringResource(R.string.add_playlist_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        OutlinedTextField(
            value = state.epgUrl,
            onValueChange = viewModel::onEpgUrlChange,
            singleLine = true,
            label = { Text(stringResource(R.string.add_playlist_epg_url)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = state.userAgent,
            onValueChange = viewModel::onUserAgentChange,
            singleLine = true,
            label = { Text(stringResource(R.string.add_playlist_user_agent)) },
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
            Button(
                onClick = viewModel::save,
                enabled = state.url.isNotBlank() && !state.importing,
            ) {
                Text(stringResource(R.string.action_save))
            }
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
