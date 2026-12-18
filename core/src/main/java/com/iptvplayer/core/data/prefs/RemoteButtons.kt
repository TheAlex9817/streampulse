package com.iptvplayer.core.data.prefs

/**
 * The physical buttons the player already acts on and a custom mapping may
 * therefore take over.
 *
 * Deliberately absent, and never mappable:
 * - Back: it peels one layer at a time (list, overlay, player) and leaving the
 *   app is a one-way door a mis-mapped remote makes very easy to fall into.
 * - Digits: they feed the channel-number OSD, which is text entry.
 * - Volume, power and the home keys: the system owns them.
 */
enum class RemoteButton {
    Up,
    Down,
    Left,
    Right,
    Ok,
    ChannelUp,
    ChannelDown,
    PlayPause,
    Next,
    Previous,
    Rewind,
    FastForward;

    /** The D-pad and OK belong to a menu while one is open. */
    val isNavigation: Boolean
        get() = when (this) {
            Up, Down, Left, Right, Ok -> true
            else -> false
        }
}

/** How the button was pressed: a tap, held down, or pressed twice quickly. */
enum class PressKind { Short, Long, Double }

/**
 * What a configured press does. [Default] keeps the built-in behaviour, so a
 * mapping that never touches a kind behaves exactly like the stock remote.
 */
enum class RemoteAction {
    Default,
    NextChannel,
    PreviousChannel,
    SeekForward,
    SeekBackward,
    PlayPause,
    ToggleControls,
    OpenChannelList,
    ToggleInfo,
}

/** One button's mapping: each press kind independently, all Default at first. */
data class ButtonMapping(
    val short: RemoteAction = RemoteAction.Default,
    val long: RemoteAction = RemoteAction.Default,
    val double: RemoteAction = RemoteAction.Default,
) {
    val isDefault: Boolean
        get() = short == RemoteAction.Default &&
            long == RemoteAction.Default &&
            double == RemoteAction.Default

    fun action(kind: PressKind): RemoteAction = when (kind) {
        PressKind.Short -> short
        PressKind.Long -> long
        PressKind.Double -> double
    }

    fun with(kind: PressKind, action: RemoteAction): ButtonMapping = when (kind) {
        PressKind.Short -> copy(short = action)
        PressKind.Long -> copy(long = action)
        PressKind.Double -> copy(double = action)
    }
}

/**
 * The whole custom remote.
 *
 * Stored as one compact string ("Up=Short:NextChannel,Long:SeekForward;Ok=…")
 * so it travels as a single preference and a single backup field. Default
 * entries are omitted: an empty string is the stock remote, which keeps old
 * backups and fresh installs on the built-in keys.
 */
data class RemoteButtonMappings(
    private val buttons: Map<RemoteButton, ButtonMapping> = emptyMap(),
) {
    fun mapping(button: RemoteButton): ButtonMapping = buttons[button] ?: ButtonMapping()

    fun action(button: RemoteButton, kind: PressKind): RemoteAction = mapping(button).action(kind)

    fun isCustomized(button: RemoteButton): Boolean = !mapping(button).isDefault

    val isDefault: Boolean get() = buttons.isEmpty()

    /** Stores [mapping], or drops the button when it is back to all Default. */
    fun with(button: RemoteButton, mapping: ButtonMapping): RemoteButtonMappings =
        if (mapping.isDefault) {
            RemoteButtonMappings(buttons - button)
        } else {
            RemoteButtonMappings(buttons + (button to mapping))
        }

    fun encode(): String = RemoteButton.entries.mapNotNull { button ->
        val mapping = buttons[button] ?: return@mapNotNull null
        val kinds = PressKind.entries.mapNotNull { kind ->
            val action = mapping.action(kind)
            if (action == RemoteAction.Default) null else "${kind.name}:${action.name}"
        }
        if (kinds.isEmpty()) null else "${button.name}=${kinds.joinToString(",")}"
    }.joinToString(";")

    companion object {
        val Default = RemoteButtonMappings()

        /** Unknown buttons, kinds or actions are skipped: a newer build's file still loads. */
        fun decode(value: String?): RemoteButtonMappings {
            if (value.isNullOrBlank()) return Default
            var result = Default
            for (entry in value.split(';')) {
                val parts = entry.split('=', limit = 2)
                if (parts.size != 2) continue
                val button = RemoteButton.entries.firstOrNull { it.name == parts[0].trim() } ?: continue
                var mapping = result.mapping(button)
                for (pair in parts[1].split(',')) {
                    val tokens = pair.split(':', limit = 2)
                    if (tokens.size != 2) continue
                    val kind = PressKind.entries.firstOrNull { it.name == tokens[0].trim() } ?: continue
                    val action = RemoteAction.entries.firstOrNull { it.name == tokens[1].trim() } ?: continue
                    mapping = mapping.with(kind, action)
                }
                result = result.with(button, mapping)
            }
            return result
        }
    }
}
