package com.iptvplayer.feature.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.core.R
import com.iptvplayer.core.remote.RemoteActions
import com.iptvplayer.core.remote.RemoteCommand
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.components.SectionHeader
import com.iptvplayer.core.ui.theme.AppSpacing

/**
 * Control what the other devices on the network play.
 *
 * The device list comes from mDNS; a device is opened with its PIN and then
 * driven with the same commands the protocol carries.
 */
@Composable
fun RemoteScreen(viewModel: RemoteViewModel = hiltViewModel()) {
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val pin by viewModel.pin.collectAsStateWithLifecycle()
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val remoteState by viewModel.remoteState.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val refused by viewModel.refused.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(AppSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
    ) {
        SectionHeader(stringResource(R.string.remote_title))

        if (peers.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.remote_none),
                message = stringResource(R.string.remote_none_hint),
            )
        } else {
            Text(
                text = stringResource(R.string.remote_devices),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            peers.forEach { peer ->
                PillButton(
                    label = peer.device.name,
                    onClick = { viewModel.select(peer.device) },
                    tone = if (selected?.id == peer.device.id) PillTone.Primary else PillTone.Tonal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        val device = selected
        if (device != null) {
            Text(
                text = device.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!connected) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = viewModel::setPin,
                    singleLine = true,
                    label = { Text(stringResource(R.string.remote_pin_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(0.5f),
                )
                PillButton(
                    label = stringResource(R.string.remote_connect),
                    onClick = viewModel::connect,
                    tone = PillTone.Primary,
                    enabled = pin.length == 4,
                )
            } else {
                Text(
                    text = stringResource(R.string.remote_connected, device.name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                remoteState?.let { state ->
                    Text(
                        text = state.title.ifBlank { "—" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                PillButton(
                    label = stringResource(R.string.remote_send_current),
                    onClick = viewModel::sendCurrent,
                    tone = PillTone.Primary,
                    enabled = nowPlaying != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (nowPlaying == null) {
                    Text(
                        text = stringResource(R.string.remote_nothing_here),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                ) {
                    PillButton(stringResource(R.string.remote_previous), { viewModel.send(RemoteCommand(RemoteActions.PREVIOUS)) })
                    PillButton(stringResource(R.string.remote_pause), { viewModel.send(RemoteCommand(RemoteActions.PAUSE)) })
                    PillButton(stringResource(R.string.remote_resume), { viewModel.send(RemoteCommand(RemoteActions.RESUME)) })
                    PillButton(stringResource(R.string.remote_next), { viewModel.send(RemoteCommand(RemoteActions.NEXT)) })
                    PillButton(stringResource(R.string.remote_stop), { viewModel.send(RemoteCommand(RemoteActions.STOP)) })
                }
                PillButton(
                    label = stringResource(R.string.remote_disconnect),
                    onClick = viewModel::disconnect,
                )
            }
            if (refused) {
                Text(
                    text = stringResource(R.string.remote_refused),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (error) {
                Text(
                    text = stringResource(R.string.remote_wrong_pin),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
