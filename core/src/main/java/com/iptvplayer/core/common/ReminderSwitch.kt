package com.iptvplayer.core.common

/**
 * Whether a reminder should also take the viewer to the channel.
 *
 * A switch reminder needs the channel it was set on. Reminders saved before
 * that column existed carry id 0, so they stay notifications instead of
 * jumping somewhere unexpected.
 */
object ReminderSwitch {

    fun shouldSwitch(autoSwitch: Boolean, streamId: Long): Boolean =
        autoSwitch && streamId > 0L
}
