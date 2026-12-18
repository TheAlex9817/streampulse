package com.iptvplayer.feature.guide

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.iptvplayer.R
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.remote.RemoteState
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.feature.common.FilterPill

/**
 * Session-wide anti-spoiler opt-in for live TV.
 *
 * It only changes what the app draws about a live programme: the guide, the
 * Live home and list, the mini-guide and the player OSD hide programme titles
 * and descriptions while channel identity, times, progress and tuning stay.
 * Stored programmes, VOD, playback, channel locks and the original timing are
 * untouched. The video itself may still show a score: this masks the app's
 * text, not the picture.
 *
 * Off by default and never persisted: it lasts as long as the process.
 */
object SpoilerMode {
    var enabled by mutableStateOf(false)
        private set

    fun toggle() {
        enabled = !enabled
    }

    /** Back to the off default, for tests and a fresh session. */
    fun reset() {
        enabled = false
    }
}

/** A programme title, masked while anti-spoiler is on; VOD titles are not live. */
@Composable
fun spoilerTitle(title: String, isLive: Boolean = true): String =
    if (isLive && SpoilerMode.enabled) stringResource(R.string.spoiler_hidden_programme) else title

/** A live programme description, masked while anti-spoiler is on. */
@Composable
fun spoilerDescription(description: String?): String? =
    if (SpoilerMode.enabled) {
        description?.let { stringResource(R.string.spoiler_hidden_description) }
    } else {
        description
    }

/** The opt-in itself: one pill shared by the live guide and the player. */
@Composable
fun SpoilerModePill() {
    FilterPill(
        label = stringResource(R.string.spoiler_mode),
        selected = SpoilerMode.enabled,
        icon = if (SpoilerMode.enabled) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
        onClick = SpoilerMode::toggle,
    )
}

/** What the mode covers and what it cannot; shown only while it is on. */
@Composable
fun SpoilerModeNotice(modifier: Modifier = Modifier) {
    if (!SpoilerMode.enabled) return
    MonoLabel(
        text = stringResource(R.string.spoiler_mode_scope),
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

/**
 * The state sent to a paired companion with live programme metadata masked
 * while anti-spoiler is on.
 *
 * Only now/next are touched: the channel name in [RemoteState.title], the
 * device, the position and the kind stay, so hand-off and transport keep
 * working, and a VOD session is sent exactly as it is. The wire format does not
 * change; a peer with the mode off simply receives the placeholder.
 */
fun spoilerSafeCompanionState(
    state: RemoteState,
    enabled: Boolean,
    placeholder: String,
): RemoteState {
    if (!enabled || state.kind != StreamKind.LIVE.name) return state
    return state.copy(
        nowTitle = state.nowTitle?.let { placeholder },
        nextTitle = state.nextTitle?.let { placeholder },
    )
}
