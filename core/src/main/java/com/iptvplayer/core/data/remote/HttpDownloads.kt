package com.iptvplayer.core.data.remote

import com.iptvplayer.core.di.DownloadClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Validators returned by a server, to send back on the next request. */
data class DownloadMeta(val etag: String?, val lastModified: String?)

/** Result of a conditional download. */
sealed interface DownloadOutcome<out T> {
    data class Loaded<T>(val value: T, val meta: DownloadMeta) : DownloadOutcome<T>

    /** The server confirmed the cached copy is still valid (HTTP 304). */
    data object NotModified : DownloadOutcome<Nothing>
}

/**
 * Opens remote files (playlists and guides) as streams.
 *
 * Playlists can be tens of megabytes, so they are never buffered: the parser
 * consumes the response body as it arrives. When the caller has a previous
 * `ETag`/`Last-Modified`, the request is conditional and a 304 short-circuits
 * the download, which is what keeps a 15k-channel install from re-downloading
 * the full catalogue and guide every few hours.
 */
@Singleton
class HttpDownloads @Inject constructor(
    @param:DownloadClient private val client: OkHttpClient,
) {

    suspend fun <T> open(
        url: String,
        referrer: String? = null,
        etag: String? = null,
        lastModified: String? = null,
        block: (InputStream) -> T,
    ): DownloadOutcome<T> = withContext(Dispatchers.IO) {
        val request = try {
            Request.Builder().url(url).get().apply {
                if (!referrer.isNullOrBlank()) header("Referer", referrer)
                if (!etag.isNullOrBlank()) header("If-None-Match", etag)
                if (!lastModified.isNullOrBlank()) header("If-Modified-Since", lastModified)
            }.build()
        } catch (e: IllegalArgumentException) {
            throw IOException("The address is not a valid URL: $url", e)
        }
        try {
            client.newCall(request).execute().use { response ->
                if (response.code == 304) return@withContext DownloadOutcome.NotModified
                if (!response.isSuccessful) {
                    throw IOException("The server answered HTTP ${response.code} for $url")
                }
                // OkHttp 5 never hands a null body to a successful response.
                val body = response.body
                val meta = DownloadMeta(
                    etag = response.header("ETag"),
                    lastModified = response.header("Last-Modified"),
                )
                val value = body.byteStream().use { stream -> block(stream) }
                DownloadOutcome.Loaded(value, meta)
            }
        } catch (e: IOException) {
            throw e
        } catch (e: CancellationException) {
            // A cancelled import must propagate as cancellation, not be
            // recorded as a failed download the caller can no longer recognise.
            throw e
        } catch (e: Exception) {
            throw IOException("Could not read $url: ${e.message ?: "unknown error"}", e)
        }
    }
}
