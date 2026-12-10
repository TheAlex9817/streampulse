package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Where the viewer stopped watching a movie or an episode.
 *
 * Live channels are not stored: there is no "position" to resume and the list
 * would grow without bound. [key] is `stream:<id>` or `episode:<id>`, so the
 * same row is updated on every playback instead of accumulating duplicates.
 */
@Entity(
    tableName = "watch_history",
    indices = [
        // One resume point per profile and item.
        Index(value = ["profileId", "key"], unique = true),
        Index("updatedAt"),
    ],
)
data class WatchHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Profile that watched it; 0 means "no profile" (legacy rows). */
    val profileId: Long = 0,
    val key: String,
    val playlistId: Long,
    val streamId: Long? = null,
    val episodeId: Long? = null,
    val kind: StreamKind,
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val progress: Float
        get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    val isFinished: Boolean
        get() = durationMs > 0 &&
            positionMs >= durationMs - FINISH_MARGIN_MS.coerceAtMost(durationMs / 2)

    companion object {
        private const val FINISH_MARGIN_MS = 30_000L
        fun streamKey(streamId: Long) = "stream:$streamId"
        fun episodeKey(episodeId: Long) = "episode:$episodeId"
    }
}
