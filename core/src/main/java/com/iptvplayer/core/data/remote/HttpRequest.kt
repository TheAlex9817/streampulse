package com.iptvplayer.core.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * GET [url] and return its body, mapping every failure to [XtreamException].
 *
 * The Xtream and Stalker clients talk to the same kind of flaky panel, so they
 * share this helper instead of each keeping its own copy of the status,
 * transport and address error handling (and drifting apart over time).
 */
internal suspend fun OkHttpClient.getBody(
    url: String,
    unreachable: String,
    invalidAddress: String,
    configure: Request.Builder.() -> Unit = {},
): String = withContext(Dispatchers.IO) {
    try {
        val request = Request.Builder().url(url).apply(configure).get().build()
        newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw XtreamException("The server answered HTTP ${response.code}")
            }
            response.body?.string().orEmpty()
        }
    } catch (e: XtreamException) {
        throw e
    } catch (e: IOException) {
        throw XtreamException("$unreachable: ${e.message ?: "connection failed"}", e)
    } catch (e: IllegalArgumentException) {
        throw XtreamException(invalidAddress, e)
    }
}
