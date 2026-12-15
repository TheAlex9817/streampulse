package com.iptvplayer.core.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A single XMLTV programme. EPG data is keyed by the raw XMLTV channel id
 * ([xmltvChannelId]) so it can be imported before, after or independently of the
 * playlist it belongs to, and matched later by [Stream.epgKey].
 *
 * Rows belong to one [generation] of the playlist guide. Only the generation
 * pointed to by `epg_active_generation` is visible to the DAO reads.
 */
@Entity(
    tableName = "epg_programs",
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            value = ["playlistId", "generation", "xmltvChannelId", "startUtc"],
            unique = true,
        ),
        Index(value = ["playlistId", "generation", "startUtc", "endUtc"]),
        // The "now playing" ticker sleeps until MIN(endUtc) ahead: without this
        // index that query walked the whole guide every wake.
        Index(value = ["endUtc"]),
    ],
)
data class EpgProgram(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val xmltvChannelId: String,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val startUtc: Long,
    val endUtc: Long,
    val category: String? = null,
    val rating: String? = null,
    val episodeNumber: String? = null,
    val iconUrl: String? = null,
    val isNew: Boolean = false,
    @ColumnInfo(defaultValue = "1") val generation: Long = 1,
) {
    val durationMs: Long get() = (endUtc - startUtc).coerceAtLeast(0)

    /** Progress of the programme at [now], from 0 to 1. */
    fun progressAt(now: Long): Float {
        if (endUtc <= startUtc) return 0f
        return ((now - startUtc).toFloat() / durationMs).coerceIn(0f, 1f)
    }

    companion object {
        /** Key used to look up EPG data for a stream in in-memory maps. */
        fun mapKey(playlistId: Long, xmltvChannelId: String) = "$playlistId:$xmltvChannelId"
    }
}
