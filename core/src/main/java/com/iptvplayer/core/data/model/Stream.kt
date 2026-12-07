package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@kotlinx.serialization.Serializable
enum class StreamKind {
    LIVE,
    MOVIE,
    SERIES,
}

/**
 * A group of streams (M3U `group-title` or an Xtream category).
 *
 * Categories are matched by name during import so their ids stay stable across
 * refreshes — streams keep pointing at the same row.
 */
@Entity(
    tableName = "categories",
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
        Index(value = ["playlistId", "kind", "name"], unique = true),
    ],
)
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    /** Xtream `category_id`. Null for M3U playlists. */
    val remoteId: String? = null,
    val name: String,
    val kind: StreamKind,
    val sortIndex: Int = 0,
)

/**
 * A playable item: live channel, movie or series entry.
 *
 * [uid] is the stable identity of the item inside its playlist (the URL for M3U
 * imports, `kind:remoteId` for Xtream ones). Anything that needs to survive a
 * playlist refresh must reference [uid], never [id].
 *
 * [epgKey] is the XMLTV channel id this stream is matched against, either from
 * the M3U `tvg-id` attribute or the Xtream `epg_channel_id` field.
 */
@Entity(
    tableName = "streams",
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("playlistId"),
        Index("categoryId"),
        Index("kind"),
        // The same provider id can appear as a live channel and as a movie;
        // the kind is part of the identity so one never REPLACEs the other.
        Index(value = ["playlistId", "uid", "kind"], unique = true),
        Index(value = ["playlistId", "kind", "sortIndex"]),
        // The guide search joins a programme to its channel on
        // (playlistId, epgKey); without this the join scanned every stream.
        Index(value = ["playlistId", "epgKey"]),
    ],
)
data class Stream(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val categoryId: Long? = null,
    val kind: StreamKind = StreamKind.LIVE,
    val uid: String,
    /** Xtream `stream_id` / `vod_id` / `series_id`. Null for M3U imports. */
    val remoteId: String? = null,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val epgKey: String? = null,
    val tvgName: String? = null,
    val channelNumber: Int? = null,
    /** Position in the playlist order. Keeps list order and zapping consistent. */
    val sortIndex: Int = 0,
) {
    val displayName: String get() = name.ifBlank { channelNumber?.toString() ?: uid }

    /**
     * Identity of the favourite of this item.
     *
     * The uid is only unique inside its playlist, so a favourite looked up
     * across every playlist needs the playlist id with it: two panels can
     * both have a stream with the same remote id.
     */
    val favouriteKey: String get() = "$playlistId:$uid"
}
