package com.iptvplayer.core.player

import androidx.media3.common.PlaybackException

/**
 * When a live stream error is worth retrying silently.
 *
 * Network hiccups are transient and a viewer watching a channel does not want
 * an error screen for them; decoders, DRM and malformed media are not retried,
 * because a retry would only fail again.
 */
object ReconnectPolicy {

    const val MAX_ATTEMPTS = 5

    fun isRetriable(errorCode: Int): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT,
        -> true

        else -> false
    }

    /**
     * A 503 from the loopback timeshift proxy is not a dead source: the proxy
     * answers "not ready" while its upstream is still connecting. Retrying it
     * with the same bounded backoff keeps the one provider connection; walking
     * the ladder instead re-opens the same playlist URL for every attempt and
     * exhausts it without ever trying the upstream.
     */
    fun isProxyNotReady(
        errorCode: Int,
        responseCode: Int?,
        failedUrl: String?,
        playlistUrl: String?,
    ): Boolean =
        errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
            responseCode == 503 &&
            failedUrl != null &&
            failedUrl == playlistUrl

    /**
     * Backoff before retry [attempt] (1-based), or null when attempts are
     * exhausted. Exponential with a ceiling, so a dead provider is not hammered.
     */
    fun delayMs(attempt: Int): Long? = when {
        attempt < 1 || attempt > MAX_ATTEMPTS -> null
        else -> (2_000L shl (attempt - 1)).coerceAtMost(10_000L)
    }
}
