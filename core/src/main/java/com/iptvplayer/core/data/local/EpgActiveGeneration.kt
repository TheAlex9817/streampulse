package com.iptvplayer.core.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.iptvplayer.core.data.model.Playlist

/**
 * The single guide generation a playlist currently reads from.
 *
 * A sync builds a new generation of `epg_programs` beside the live one and
 * activates it by replacing this one row. Until that row changes, every read
 * keeps returning the previous guide; a failed or cancelled sync never moves
 * the pointer.
 */
@Entity(
    tableName = "epg_active_generation",
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class EpgActiveGeneration(
    @PrimaryKey val playlistId: Long,
    val generation: Long,
)
