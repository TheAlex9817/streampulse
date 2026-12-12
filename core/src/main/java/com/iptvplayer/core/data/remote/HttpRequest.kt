package com.iptvplayer.core.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream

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
            response.body.string()
        }
    } catch (e: XtreamException) {
        throw e
    } catch (e: java.io.IOException) {
        throw XtreamException("$unreachable: ${e.message ?: "connection failed"}", e)
    } catch (e: IllegalArgumentException) {
        throw XtreamException(invalidAddress, e)
    }
}

/**
 * GET [url] and hand its body to [block] as it arrives, without buffering it.
 *
 * The catalogue calls answer with tens of megabytes; reading them into a String
 * and then into a JSON tree holds three copies of the whole thing at once. Same
 * failure mapping as [getBody], so a panel that answers 500 or hands back a bad
 * address reads the same either way.
 */
internal suspend fun <T> OkHttpClient.withBody(
    url: String,
    unreachable: String,
    invalidAddress: String,
    block: (InputStream) -> T,
): T = withContext(Dispatchers.IO) {
    try {
        val request = Request.Builder().url(url).get().build()
        newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw XtreamException("The server answered HTTP ${response.code}")
            }
            block(response.body.byteStream())
        }
    } catch (e: XtreamException) {
        throw e
    } catch (e: java.io.IOException) {
        throw XtreamException("$unreachable: ${e.message ?: "connection failed"}", e)
    } catch (e: kotlinx.serialization.SerializationException) {
        // A serialization failure is about the body, not about the address; it
        // extends IllegalArgumentException, so it has to be caught before it.
        throw e
    } catch (e: IllegalArgumentException) {
        throw XtreamException(invalidAddress, e)
    }
}
