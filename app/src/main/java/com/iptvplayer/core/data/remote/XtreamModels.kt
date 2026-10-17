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
    val directSource: String? = null,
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
