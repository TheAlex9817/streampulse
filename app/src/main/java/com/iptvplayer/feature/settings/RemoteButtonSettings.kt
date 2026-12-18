package com.iptvplayer.feature.settings

import com.iptvplayer.R
import com.iptvplayer.core.data.prefs.PressKind
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.data.prefs.RemoteButton

/**
 * What the custom-remote editor offers.
 *
 * Kept free of Compose so the lists can be checked without a device: every
 * mappable button and action is offered exactly once, and nothing reserved by
 * the system (Back, digits, volume) can ever appear here.
 */
val configurableButtons: List<RemoteButton> = listOf(
    RemoteButton.Up,
    RemoteButton.Down,
    RemoteButton.Left,
    RemoteButton.Right,
    RemoteButton.Ok,
    RemoteButton.ChannelUp,
    RemoteButton.ChannelDown,
    RemoteButton.PlayPause,
    RemoteButton.Next,
    RemoteButton.Previous,
    RemoteButton.Rewind,
    RemoteButton.FastForward,
)

val configurablePressKinds: List<PressKind> = PressKind.entries

val mappableActions: List<RemoteAction> = listOf(
    RemoteAction.Default,
    RemoteAction.NextChannel,
    RemoteAction.PreviousChannel,
    RemoteAction.SeekForward,
    RemoteAction.SeekBackward,
    RemoteAction.PlayPause,
    RemoteAction.ToggleControls,
    RemoteAction.OpenChannelList,
    RemoteAction.ToggleInfo,
)

fun remoteButtonLabelRes(button: RemoteButton): Int = when (button) {
    RemoteButton.Up -> R.string.remote_button_up
    RemoteButton.Down -> R.string.remote_button_down
    RemoteButton.Left -> R.string.remote_button_left
    RemoteButton.Right -> R.string.remote_button_right
    RemoteButton.Ok -> R.string.remote_button_ok
    RemoteButton.ChannelUp -> R.string.remote_button_channel_up
    RemoteButton.ChannelDown -> R.string.remote_button_channel_down
    RemoteButton.PlayPause -> R.string.remote_button_play_pause
    RemoteButton.Next -> R.string.remote_button_next
    RemoteButton.Previous -> R.string.remote_button_previous
    RemoteButton.Rewind -> R.string.remote_button_rewind
    RemoteButton.FastForward -> R.string.remote_button_fast_forward
}

fun pressKindLabelRes(kind: PressKind): Int = when (kind) {
    PressKind.Short -> R.string.remote_press_short
    PressKind.Long -> R.string.remote_press_long
    PressKind.Double -> R.string.remote_press_double
}

fun remoteActionLabelRes(action: RemoteAction): Int = when (action) {
    RemoteAction.Default -> R.string.remote_action_default
    RemoteAction.NextChannel -> R.string.remote_action_next_channel
    RemoteAction.PreviousChannel -> R.string.remote_action_previous_channel
    RemoteAction.SeekForward -> R.string.remote_action_seek_forward
    RemoteAction.SeekBackward -> R.string.remote_action_seek_backward
    RemoteAction.PlayPause -> R.string.remote_action_play_pause
    RemoteAction.ToggleControls -> R.string.remote_action_toggle_controls
    RemoteAction.OpenChannelList -> R.string.remote_action_open_channel_list
    RemoteAction.ToggleInfo -> R.string.remote_action_toggle_info
}
