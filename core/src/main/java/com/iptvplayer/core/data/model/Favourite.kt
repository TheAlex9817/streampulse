package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A channel, movie or series the user starred.
 *
 * Keyed by (playlistId, uid) rather than by stream id, because a playlist
 * refresh deletes and recreates the stream rows (their ids change) while [uid]
 * stays stable. This way a favourite survives a refresh without any importer
 * cooperation.
 */
@Entity(
    tableName = "favourites",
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
        // The uid is unique per playlist, and the kind is part of the key: a
        // live channel and a movie can share a uid on a panel that numbers them
        // separately, and the old key swallowed the second row.
        Index(value = ["playlistId", "uid", "kind"], unique = true),
    ],
)
data class Favourite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val uid: String,
    val kind: StreamKind,
    val createdAt: Long = System.currentTimeMillis(),
)
