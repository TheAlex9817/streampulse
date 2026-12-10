package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * An extra URL for a channel, tried when the playlist one fails.
 *
 * The same channel is often carried by several provider lines, and one of them
 * dies mid-match. Keeping the alternatives here means a dead line costs a
 * re-prepare instead of the viewer hunting a duplicate channel by hand.
 */
@Entity(
    tableName = "stream_sources",
    foreignKeys = [
        ForeignKey(
            entity = Stream::class,
            parentColumns = ["id"],
            childColumns = ["streamId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("streamId"),
        Index(value = ["streamId", "position"], unique = true),
    ],
)
data class StreamSource(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val streamId: Long,
    val url: String,
    /** Where it sits in the failover order, 0 first. */
    val position: Int = 0,
)
