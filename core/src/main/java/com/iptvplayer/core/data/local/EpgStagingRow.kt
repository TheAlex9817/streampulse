package com.iptvplayer.core.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One parsed programme waiting for the swap.
 *
 * An entity, not a bare table created by the migration: Room only creates and
 * validates the tables of declared entities, so a fresh install would otherwise
 * have no staging table at all. Nothing reads this table; the importer writes it
 * and swaps it into [com.iptvplayer.core.data.model.EpgProgram] at the end.
 */
@Entity(tableName = "epg_staging")
data class EpgStagingRow(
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
)
