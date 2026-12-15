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
    /** Hidden by the user from the category rail and chips. */
    @androidx.room.ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    /** Renamed by the user; the provider name stays in [name]. */
    val customName: String? = null,
    /** Needs the parental PIN to be shown. */
    @androidx.room.ColumnInfo(defaultValue = "0") val locked: Boolean = false,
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
        Index(value = ["playlistId", "kind", "providerOrder"]),
        // The guide search joins a programme to its channel on
        // (playlistId, epgKey); without this the join scanned every stream.
        Index(value = ["playlistId", "epgKey"]),
        // User tags filter the channel list by equality.
        Index("tag"),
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
    /** Catch-up URL template from the provider; null when it has no archive. */
    val catchupSource: String? = null,
    /** Days of catch-up the provider keeps (0 = unknown or none). */
    @androidx.room.ColumnInfo(defaultValue = "0") val catchupDays: Int = 0,
    /** Hidden by the user from the channel list. */
    @androidx.room.ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    /** Renamed by the user; the provider name stays in [name]. */
    val customName: String? = null,
    /** Channel number the user typed, used for display and order. */
    val manualNumber: Int? = null,
    /** Free tag the user attached, used as a filter. */
    val tag: String? = null,
    /** Minutes to add to this channel's guide times when the provider's clock is off. */
    @androidx.room.ColumnInfo(defaultValue = "0") val epgOffsetMinutes: Int = 0,
    /** Audio-only channel (radio): it has no picture worth keeping awake for. */
    @androidx.room.ColumnInfo(defaultValue = "0") val isRadio: Boolean = false,
    /** Publish this channel to the Android TV home row. */
    @androidx.room.ColumnInfo(defaultValue = "0") val showOnTvHome: Boolean = false,
    /** Preferred audio language for this channel; null follows the global setting. */
    val audioLanguage: String? = null,
    /** Preferred subtitle language for this channel; null follows the global setting. */
    val subtitleLanguage: String? = null,
    /** Local `file://` URI of a logo from the user's pack; wins over [logoUrl]. */
    val customLogoPath: String? = null,
    /** Force the software video decoder for this channel (a broken hardware one). */
    @androidx.room.ColumnInfo(defaultValue = "0") val forceSoftwareDecoder: Boolean = false,
    /** Archive type declared by the provider (`shift`, `flussonic`, `xc`, ...). */
    val catchupType: String? = null,
    /** Persisted SAF URI of a subtitle file the user picked for this channel. */
    val subtitleUri: String? = null,
    /**
     * Stable provider order, independent from the user's display numbering.
     * Existing rows keep their value when a channel is inserted; only the new
     * row receives a key in the gap around its neighbours.
     */
    @androidx.room.ColumnInfo(defaultValue = "0") val providerOrder: Long = sortIndex.toLong(),
) {
    val displayName: String
        get() = customName?.takeIf { it.isNotBlank() }
            ?: name.ifBlank { channelNumber?.toString() ?: uid }

    /** The logo to show: the user's pack first, the provider's second. */
    val effectiveLogoUrl: String?
        get() = customLogoPath ?: logoUrl

    /**
     * Identity of the favourite of this item.
     *
     * The uid is only unique inside its playlist, so a favourite looked up
     * across every playlist needs the playlist id with it: two panels can
     * both have a stream with the same remote id.
     */
    val favouriteKey: String get() = "$playlistId:$uid"
}
