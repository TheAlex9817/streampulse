package com.iptvplayer.core.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HttpDownloadsTest {

    @Test
    fun `cancellation is propagated instead of wrapped in an IO error`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("hello"))
        server.start()
        try {
            val downloads = HttpDownloads(OkHttpClient())

            val error = runCatching {
                downloads.open(server.url("/playlist.m3u").toString()) {
                    throw CancellationException("the import was cancelled")
                }
            }.exceptionOrNull()

            assertTrue(
                "expected the CancellationException to survive, got ${error?.let { it::class.java.simpleName }}",
                error is CancellationException,
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `an invalid address is reported as an IO error`() = runTest {
        val downloads = HttpDownloads(OkHttpClient())

        val error = runCatching {
            downloads.open("not a url") { it.readBytes() }
        }.exceptionOrNull()

        assertTrue(
            "expected an IOException, got ${error?.let { it::class.java.simpleName }}",
            error is IOException,
        )
        assertTrue(
            "the message should name the address, was: ${error?.message}",
            error?.message.orEmpty().contains("not a valid URL"),
        )
    }
}
