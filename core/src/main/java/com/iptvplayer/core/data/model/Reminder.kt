package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A reminder set on a programme.
 *
 * Keyed by (playlistId, uid, xmltvChannelId, startUtc) so the same programme
 * cannot be reminded twice. [fireAt] is when the notification should be posted
 * (a few minutes before [startUtc]); [notified] flips once it has been shown.
 */
@Entity(
    tableName = "reminders",
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("playlistId"),
        Index("fireAt"),
        Index(value = ["playlistId", "uid", "xmltvChannelId", "startUtc"], unique = true),
    ],
)
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val uid: String,
    val xmltvChannelId: String,
    val title: String,
    /** The channel that was on screen when the reminder was set. */
    @androidx.room.ColumnInfo(defaultValue = "0") val streamId: Long = 0,
    /** Open the channel when the reminder fires, not just notify. */
    @androidx.room.ColumnInfo(defaultValue = "0") val autoSwitch: Boolean = false,
    val startUtc: Long,
    val fireAt: Long,
    val notified: Boolean = false,
)
