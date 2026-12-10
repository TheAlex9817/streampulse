package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.StreamStats
import com.iptvplayer.core.player.ChannelQuality
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class StreamStatsRepository @Inject constructor(
    private val db: AppDatabase,
) {

    fun observeAll(): Flow<List<StreamStats>> = db.streamStatsDao().observeAll()

    /**
     * Keeps the best picture seen for a channel.
     *
     * Writes only when the sample improves on what is stored, so a bad night
     * on a weak network does not downgrade the badge the viewer already trusts.
     */
    suspend fun record(streamId: Long, width: Int, height: Int, bitrateBps: Long) {
        if (width <= 0 || height <= 0) return
        val old = db.streamStatsDao().byId(streamId)
        val better = old == null || ChannelQuality.better(
            newWidth = width,
            newHeight = height,
            newBitrate = bitrateBps,
            oldWidth = old.width,
            oldHeight = old.height,
            oldBitrate = old.bitrateBps,
        )
        if (!better) return
        db.streamStatsDao().upsert(
            StreamStats(
                streamId = streamId,
                width = width,
                height = height,
                bitrateBps = bitrateBps,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }
}
