package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * The best picture this channel has been seen delivering on this device.
 *
 * The player measures the stream while it plays: a 1080p channel at 8 Mbps and
 * a 720p one at 2 Mbps look different, and the viewer wants to know before
 * zapping. Only improvements overwrite a row, so one bad night on a weak
 * network does not erase what the channel can do.
 */
@Entity(
    tableName = "stream_stats",
    foreignKeys = [
        ForeignKey(
            entity = Stream::class,
            parentColumns = ["id"],
            childColumns = ["streamId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class StreamStats(
    @PrimaryKey val streamId: Long,
    val width: Int,
    val height: Int,
    val bitrateBps: Long,
    val updatedAt: Long,
)
