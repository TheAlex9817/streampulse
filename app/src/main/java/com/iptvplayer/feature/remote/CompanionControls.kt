package com.iptvplayer.feature.remote

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.iptvplayer.R
import com.iptvplayer.core.R as CoreR
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.remote.CompanionNotice
import com.iptvplayer.core.remote.RemoteActions
import com.iptvplayer.core.remote.RemoteCommand
import com.iptvplayer.core.remote.RemoteNavigation
import com.iptvplayer.core.remote.RemoteState
import com.iptvplayer.core.remote.canHandOffToPhone
import com.iptvplayer.core.remote.seekCommand
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.PillTone
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.feature.guide.spoilerTitle

/** The replay step on a live buffer: small enough to nudge, big enough to skip an ad. */
internal const val REPLAY_STEP_MS = 15_000L

/**
 * What the peer plays and what comes after it. Drawn on the phone only: the
 * television keeps its picture and is never covered by the companion.
 */
@Composable
internal fun CompanionNowNext(state: RemoteState, modifier: Modifier = Modifier) {
    // The peer's channel name is identity, never a spoiler; only live programme
    // titles are masked, and only while this phone opted in too.
    val live = state.kind == StreamKind.LIVE.name
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = state.title.ifBlank { "—" },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        state.nowTitle?.let {
            Text(
                text = stringResource(R.string.live_companion_now, spoilerTitle(it, live)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.nextTitle?.let {
            Text(
                text = stringResource(R.string.live_companion_next, spoilerTitle(it, live)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Transport for the peer's session, plus the replay steps of a live buffer. */
@Composable
internal fun CompanionMediaControls(
    state: RemoteState,
    onCommand: (RemoteCommand) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            PillButton(
                label = stringResource(CoreR.string.remote_previous),
                onClick = { onCommand(RemoteCommand(RemoteActions.PREVIOUS)) },
            )
            PillButton(
                label = stringResource(CoreR.string.remote_pause),
                onClick = { onCommand(RemoteCommand(RemoteActions.PAUSE)) },
            )
            PillButton(
                label = stringResource(CoreR.string.remote_resume),
                onClick = { onCommand(RemoteCommand(RemoteActions.RESUME)) },
            )
            PillButton(
                label = stringResource(CoreR.string.remote_next),
                onClick = { onCommand(RemoteCommand(RemoteActions.NEXT)) },
            )
            PillButton(
                label = stringResource(CoreR.string.remote_stop),
                onClick = { onCommand(RemoteCommand(RemoteActions.STOP)) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            PillButton(
                label = stringResource(R.string.live_companion_seek_back),
                onClick = { onCommand(seekCommand(state.positionMs, -REPLAY_STEP_MS)) },
            )
            PillButton(
                label = stringResource(R.string.live_companion_seek_forward),
                onClick = { onCommand(seekCommand(state.positionMs, REPLAY_STEP_MS)) },
            )
        }
    }
}

/**
 * Moves the live session between the peer and this phone. Sending uses the
 * existing play payload; bringing it back only stops the peer once the phone
 * has the stream, which the view model decides.
 */
@Composable
internal fun CompanionHandoff(
    state: RemoteState?,
    canSendToTv: Boolean,
    onSendToTv: () -> Unit,
    onBringToPhone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        PillButton(
            label = stringResource(CoreR.string.remote_send_current),
            onClick = onSendToTv,
            enabled = canSendToTv,
            tone = PillTone.Primary,
        )
        PillButton(
            label = stringResource(R.string.live_companion_bring_to_phone),
            onClick = onBringToPhone,
            enabled = canHandOffToPhone(state),
        )
    }
}

/**
 * In-app navigation and ordinary search text for the peer. The destinations
 * are a fixed list and the text only ever reaches the search query: this is
 * not a keyboard for another device.
 */
@Composable
internal fun CompanionNavigation(
    onNavigate: (String) -> Unit,
    onSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) {
            onSearch(text)
            text = ""
        }
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            DestinationButton(CoreR.string.nav_live, RemoteNavigation.LIVE, onNavigate)
            DestinationButton(CoreR.string.nav_guide, RemoteNavigation.GUIDE, onNavigate)
            DestinationButton(CoreR.string.nav_movies, RemoteNavigation.MOVIES, onNavigate)
            DestinationButton(CoreR.string.nav_series, RemoteNavigation.SERIES, onNavigate)
            DestinationButton(CoreR.string.nav_search, RemoteNavigation.SEARCH, onNavigate)
            DestinationButton(CoreR.string.multiview_open, RemoteNavigation.MULTIVIEW, onNavigate)
            DestinationButton(CoreR.string.nav_settings, RemoteNavigation.SETTINGS, onNavigate)
            DestinationButton(CoreR.string.action_back, RemoteNavigation.BACK, onNavigate)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.live_companion_search_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                modifier = Modifier.weight(1f),
            )
            PillButton(
                label = stringResource(R.string.live_companion_search_send),
                onClick = submit,
                enabled = text.isNotBlank(),
            )
        }
    }
}

@Composable
private fun DestinationButton(labelRes: Int, target: String, onNavigate: (String) -> Unit) {
    PillButton(label = stringResource(labelRes), onClick = { onNavigate(target) })
}

/** The last companion outcome, said plainly; nothing when there is none. */
@Composable
internal fun CompanionNoticeText(notice: CompanionNotice?, modifier: Modifier = Modifier) {
    val label = notice?.let(::companionNoticeRes) ?: return
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

internal fun companionNoticeRes(notice: CompanionNotice): Int = when (notice) {
    CompanionNotice.HANDED_OFF -> R.string.live_companion_handed_off
    CompanionNotice.CHANNEL_NOT_FOUND -> R.string.live_companion_channel_not_found
    CompanionNotice.CHANNEL_AMBIGUOUS -> R.string.live_companion_channel_ambiguous
    CompanionNotice.LIVE_ONLY -> R.string.live_companion_live_only
    CompanionNotice.NOTHING_PLAYING -> R.string.live_companion_nothing_playing
    CompanionNotice.NO_DEVICE -> R.string.live_companion_no_device
    CompanionNotice.HANDOFF_FAILED -> R.string.live_companion_handoff_failed
    CompanionNotice.PEER_CHANGED -> R.string.live_companion_peer_changed
}
