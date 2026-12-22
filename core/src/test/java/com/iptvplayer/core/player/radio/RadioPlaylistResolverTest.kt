package com.iptvplayer.core.player.radio

import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Plain M3U redirect lists, like COPE's official stream address, carry the
 * real stream on a line of their own. The radio engine resolves that line
 * before opening ExoPlayer, which cannot read this playlist format by itself.
 */
class RadioPlaylistResolverTest {

    private lateinit var server: MockWebServer
    private lateinit var resolver: RadioPlaylistResolver

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        resolver = RadioPlaylistResolver(OkHttpClient(), userAgent = "IptvPlayer")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `an m3u playlist resolves to its first stream url`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "audio/x-mpegurl")
                .setBody(
                    "#EXTM3U\n" +
                        "#EXTINF:-1,Flumotion Stream\n" +
                        "https://flucast12-h-cloud.flumotion.com/cope/net2.mp3\n",
                ),
        )

        val stream = resolver.resolve(server.url("/cope/net2.mp3.m3u").toString())

        assertEquals("https://flucast12-h-cloud.flumotion.com/cope/net2.mp3", stream)
        val request = server.takeRequest()
        assertEquals("/cope/net2.mp3.m3u", request.path)
        assertEquals("IptvPlayer", request.getHeader("User-Agent"))
    }

    @Test
    fun `a relative playlist entry resolves against the playlist address`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "audio/x-mpegurl")
                .setBody("#EXTM3U\nstream.mp3\n"),
        )

        val stream = resolver.resolve(server.url("/radio/list.m3u").toString())

        assertEquals(server.url("/radio/stream.mp3").toString(), stream)
    }

    @Test
    fun `a direct stream url is returned without any network request`() {
        val direct = "https://playerservices.streamtheworld.com/api/livestream-redirect/CADENASER_SC.mp3"

        assertEquals(direct, resolver.resolve(direct))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an http error fails with an io error`() {
        server.enqueue(MockResponse().setResponseCode(404))

        val error = runCatching {
            resolver.resolve(server.url("/cope/net2.mp3.m3u").toString())
        }.exceptionOrNull()

        assertTrue(
            "expected an IOException, got ${error?.let { it::class.java.simpleName }}",
            error is IOException,
        )
    }

    @Test
    fun `a playlist without a stream url is rejected`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "audio/x-mpegurl")
                .setBody("#EXTM3U\n# only comments\n"),
        )

        val error = runCatching {
            resolver.resolve(server.url("/cope/empty.m3u").toString())
        }.exceptionOrNull()

        assertTrue(
            "expected an IOException, got ${error?.let { it::class.java.simpleName }}",
            error is IOException,
        )
    }

    @Test
    fun `playlist failures use the player's readable messages`() {
        assertEquals(
            "The server refused the stream.",
            radioPlaylistErrorMessage(RadioPlaylistResolver.HttpStatusException(404)),
        )
        assertEquals(
            "The stream format is not supported.",
            radioPlaylistErrorMessage(
                RadioPlaylistResolver.InvalidPlaylistException("The playlist has no stream address"),
            ),
        )
        assertEquals(
            "The stream could not be reached. Check the connection or the provider.",
            radioPlaylistErrorMessage(IOException("timeout")),
        )
    }
}
