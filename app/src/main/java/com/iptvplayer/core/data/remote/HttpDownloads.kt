package com.iptvplayer.core.data.remote

import com.iptvplayer.core.di.DownloadClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opens remote files (playlists and guides) as streams.
 *
 * Playlists can be tens of megabytes, so they are never buffered: the parser
 * consumes the response body as it arrives.
 */
@Singleton
class HttpDownloads @Inject constructor(
    @DownloadClient private val client: OkHttpClient,
) {

    suspend fun <T> open(
        url: String,
        referrer: String? = null,
        block: (InputStream) -> T,
    ): T = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).get()
        if (!referrer.isNullOrBlank()) builder.header("Referer", referrer)
        val request = try {
            builder.build()
        } catch (e: IllegalArgumentException) {
            throw IOException("The address is not a valid URL: $url", e)
        }
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("The server answered HTTP ${response.code} for $url")
                }
                val body = response.body ?: throw IOException("The server returned an empty response")
                body.byteStream().use { stream -> block(stream) }
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Could not read $url: ${e.message ?: "unknown error"}", e)
        }
    }
}
