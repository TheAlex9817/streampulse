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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.iptvplayer.feature.live.ChannelPickerDialog

/**
 * Control what the other devices on the network play.
 *
 * The device list comes from mDNS; a device is opened with its PIN and then
 * driven with the same commands the protocol carries. Once connected, the
 * phone is also a second screen: it reads the peer's now/next programme,
 * moves the live session between both devices, sends a chosen channel to
 * Multiview, and types into the peer's ordinary search.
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
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val channelQuery by viewModel.channelQuery.collectAsStateWithLifecycle()
    val channelResults by viewModel.channelResults.collectAsStateWithLifecycle()
    var pickChannel by remember { mutableStateOf(false) }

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
                    CompanionNowNext(state)
                    CompanionMediaControls(state = state, onCommand = viewModel::send)
                }
                CompanionHandoff(
                    state = remoteState,
                    canSendToTv = nowPlaying != null,
                    onSendToTv = viewModel::sendCurrent,
                    onBringToPhone = viewModel::bringToPhone,
                )
                if (nowPlaying == null) {
                    Text(
                        text = stringResource(R.string.remote_nothing_here),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PillButton(
                    label = stringResource(com.iptvplayer.R.string.live_companion_send_to_multiview),
                    onClick = { pickChannel = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                CompanionNavigation(
                    onNavigate = { target ->
                        viewModel.send(RemoteCommand(RemoteActions.NAVIGATE, target = target))
                    },
                    onSearch = { text ->
                        viewModel.send(RemoteCommand(RemoteActions.SEARCH, text = text))
                    },
                )
                CompanionNoticeText(notice)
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

    if (pickChannel) {
        ChannelPickerDialog(
            title = stringResource(com.iptvplayer.R.string.live_companion_pick_channel),
            query = channelQuery,
            results = channelResults,
            onQueryChange = viewModel::setChannelQuery,
            onPick = { stream ->
                viewModel.sendToMultiview(stream)
                pickChannel = false
            },
            onDismiss = { pickChannel = false },
        )
    }
}
