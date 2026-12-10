package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** How often a scheduled recording repeats. */
enum class RecordingRecurrence {
    ONCE,
    DAILY,
    WEEKLY,
}

/**
 * Lifecycle of a scheduled recording.
 *
 * [MISSED] is a recording whose window passed before it could start (the device
 * was off, or the stream never resolved); [INTERRUPTED] is one that started but
 * could not finish cleanly.
 */
enum class RecordingStatus {
    PENDING,
    RECORDING,
    COMPLETED,
    MISSED,
    INTERRUPTED,
    CANCELLED,
}

/**
 * A recording the user programmed from the guide.
 *
 * The stream is stored by [streamId] and by ([playlistId], [uid]) so a playlist
 * refresh that changes row ids still resolves the channel by its stable uid.
 */
@Entity(
    tableName = "scheduled_recordings",
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["startUtc"]),
        Index(value = ["playlistId", "uid", "startUtc"]),
    ],
)
data class ScheduledRecording(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val uid: String,
    val streamId: Long?,
    val channelName: String,
    val title: String,
    val startUtc: Long,
    val endUtc: Long,
    val recurrence: RecordingRecurrence = RecordingRecurrence.ONCE,
    val status: RecordingStatus = RecordingStatus.PENDING,
    val filePath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val durationMs: Long get() = (endUtc - startUtc).coerceAtLeast(0)
}
