package com.iptvplayer.core.data.model

import androidx.room.Entity

/**
 * Artwork fetched from TMDB for one catalogue item, keyed like favourites so it
 * survives a playlist refresh (stream ids change, `uid` does not).
 */
@Entity(tableName = "artwork_cache", primaryKeys = ["playlistId", "uid"])
data class ArtworkCache(
    val playlistId: Long,
    val uid: String,
    val posterUrl: String,
    val updatedAt: Long = System.currentTimeMillis(),
)
