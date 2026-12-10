package com.iptvplayer.core.player

/**
 * The digits typed on the remote while watching, before they resolve to a
 * channel. Kept pure so the "type 12, wait, zap to channel 12" rule can be
 * tested without a player.
 */
object ChannelNumberInput {

    const val MAX_DIGITS = 4

    /** Appends one digit, keeping only the last [MAX_DIGITS]. */
    fun append(current: String, digit: Int): String =
        (current + digit.coerceIn(0, 9)).takeLast(MAX_DIGITS)

    /** The channel number the typed text asks for, or null while it is empty. */
    fun resolve(typed: String): Int? = typed.trim().toIntOrNull()?.takeIf { it > 0 }
}
