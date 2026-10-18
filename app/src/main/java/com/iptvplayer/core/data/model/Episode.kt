package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One episode of a series, owned by the [Stream] row that represents the series
 * itself.
 *
 * Episodes are not [Stream]s: they are never part of the paging lists and only
 * exist for providers that publish a series tree (Xtream `get_series_info`).
 * Because that call is per series, rows are fetched lazily when the user opens
 * a series instead of during the playlist import.
 *
 * Both foreign keys cascade: re-importing or deleting a playlist must never
 * leave episodes pointing at rows that are gone.
 */
@Entity(
    tableName = "episodes",
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = Stream::class,
            parentColumns = ["id"],
            childColumns = ["streamId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("playlistId"),
        Index("streamId"),
        Index(value = ["streamId", "season", "episodeNumber"]),
    ],
)
data class Episode(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    /** `streams.id` of the SERIES row this episode belongs to. */
    val streamId: Long,
    val season: Int,
    val episodeNumber: Int,
    /** Provider episode id (Xtream). Empty for imports without one. */
    val remoteId: String = "",
    val title: String,
    val streamUrl: String,
    val durationSeconds: Int? = null,
    val plot: String? = null,
    val logoUrl: String? = null,
)
