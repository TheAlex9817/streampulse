package com.iptvplayer.core.data.model

import androidx.room.Embedded

/**
 * A guide search hit with the channel it belongs to.
 *
 * The join lives in SQL instead of Kotlin because the alternative would be
 * loading the whole `epgKey → channel` map in memory just to label results.
 */
data class EpgSearchResult(
    @Embedded val program: EpgProgram,
    val channelName: String,
    val streamId: Long,
    /** Channel logo from the joined stream row; search results show this one. */
    val channelLogoUrl: String?,
)
