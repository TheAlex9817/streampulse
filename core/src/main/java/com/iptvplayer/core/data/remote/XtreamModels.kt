package com.iptvplayer.core.data.remote

import com.iptvplayer.core.data.model.StreamKind
import java.io.IOException

/** Account + server details returned by `player_api.php`. */
data class XtreamAccount(
    val username: String,
    val status: String?,
    val isTrial: Boolean = false,
    val expiresAtEpochSeconds: Long? = null,
    val maxConnections: Int? = null,
    val activeConnections: Int? = null,
    val allowedOutputFormats: List<String> = emptyList(),
    val serverTimezone: String? = null,
    val serverProtocol: String? = null,
) {
    val isActive: Boolean
        get() = status.isNullOrBlank() || status.equals("Active", ignoreCase = true) ||
            status.equals("Trial", ignoreCase = true)

    val isTrialAccount: Boolean
        get() = isTrial || status.equals("Trial", ignoreCase = true)
}

data class XtreamCategory(
    val id: String,
    val name: String,
    val parentId: Int? = null,
)

data class XtreamStreamInfo(
    val id: String,
    val name: String,
    val kind: StreamKind,
    val categoryId: String? = null,
    val iconUrl: String? = null,
    val epgChannelId: String? = null,
    val channelNumber: Int? = null,
    val containerExtension: String? = null,
    val supportsArchive: Boolean = false,
    /** Days of archive the panel keeps (`tv_archive_duration`). */
    val archiveDays: Int = 0,
    val directSource: String? = null,
)

/**
 * One episode of a series, as published by `get_series_info`.
 *
 * [containerExtension] is not nullable: by the time an episode reaches the
 * repository the panel default (`mp4`) has already been applied, so building the
 * playback URL never has to guess.
 */
data class XtreamEpisodeInfo(
    val id: String,
    val season: Int,
    val episodeNumber: Int,
    val title: String,
    val containerExtension: String,
    val durationSeconds: Int? = null,
    val plot: String? = null,
    val iconUrl: String? = null,
)

/** Raised for every panel-side problem so the UI can show a readable message. */
class XtreamException(message: String, cause: Throwable? = null) : IOException(message, cause)

data class XtreamShortEpgEntry(
    val title: String,
    val description: String?,
    val startUtc: Long,
    val endUtc: Long,
    val channelId: String?,
)
