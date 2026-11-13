package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * A manual EPG mapping the viewer made on a channel.
 *
 * It lives outside the `streams` row on purpose: a playlist refresh deletes
 * and re-inserts the channels, and a mapping stored on the row would be lost
 * every time. The importer re-applies these rows after the refresh.
 */
@Entity(
    tableName = "epg_overrides",
    primaryKeys = ["playlistId", "uid"],
    indices = [Index("playlistId")],
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class EpgOverride(
    val playlistId: Long,
    /** Stable stream identity inside the playlist (see [Stream.uid]). */
    val uid: String,
    val epgKey: String,
)
