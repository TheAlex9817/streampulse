package com.iptvplayer.core.player.radio

import java.io.IOException
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Resolves plain M3U redirect lists to the stream they point at.
 *
 * Official station pages often publish an `.m3u` wrapper instead of the audio
 * URL itself. It is not an HLS manifest: Media3 cannot open it as a stream,
 * so the first non-comment line is followed before ExoPlayer gets the URL.
 */
internal class RadioPlaylistResolver(
    private val httpClient: OkHttpClient,
    private val userAgent: String = "IptvPlayer",
) {

    /** The playlist had no stream address or the address was unusable. */
    class InvalidPlaylistException(message: String) : IOException(message)

    /** The playlist server answered with a non-successful HTTP status. */
    class HttpStatusException(val code: Int) : IOException("HTTP $code")

    /** True for a plain M3U redirect list; HLS `.m3u8` is played as it arrives. */
    fun isPlaylistUrl(url: String): Boolean {
        val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase(Locale.US) ?: return false
        return path.endsWith(".m3u")
    }

    /**
     * Returns [url] unchanged when it is already a direct stream. For an M3U
     * playlist it follows the first stream line, resolved against the playlist
     * address so relative entries work.
     */
    fun resolve(url: String): String {
        if (!isPlaylistUrl(url)) return url
        val playlistUrl = url.toHttpUrlOrNull()
            ?: throw InvalidPlaylistException("The playlist address is not valid")
        val request = Request.Builder()
            .url(playlistUrl)
            .header("User-Agent", userAgent)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            val body = response.peekBody(MAX_PLAYLIST_BYTES).string()
            val stream = body.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: throw InvalidPlaylistException("The playlist has no stream address")
            return response.request.url.resolve(stream)?.toString()
                ?: throw InvalidPlaylistException("The playlist stream address is not valid")
        }
    }

    private companion object {
        /** A redirect playlist is a handful of lines; bound what is read. */
        const val MAX_PLAYLIST_BYTES = 64L * 1024L
    }
}
