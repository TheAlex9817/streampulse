package com.iptvplayer.core.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HttpDownloadsTest {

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
