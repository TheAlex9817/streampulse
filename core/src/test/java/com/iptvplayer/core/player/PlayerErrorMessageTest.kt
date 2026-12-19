package com.iptvplayer.core.player

import androidx.media3.common.PlaybackException
import com.iptvplayer.core.data.remote.sslFailureMessage
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PlayerErrorMessageTest {

    @Test
    fun `an untrusted certificate is named instead of a network failure`() {
        val source = IOException(
            SSLHandshakeException("Trust anchor for certification path not found"),
        )

        val message = playbackErrorMessage(
            errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            message = "Source error",
            cause = source,
        )

        assertEquals(sslFailureMessage(), message)
    }

    @Test
    fun `the same failure reads differently once the certificate is trusted`() {
        val source = IOException(
            SSLHandshakeException("Trust anchor for certification path not found"),
        )

        val message = playbackErrorMessage(
            errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            message = "Source error",
            cause = source,
            trustsUnknownCertificates = true,
        )

        assertNotEquals(sslFailureMessage(), message)
        assertEquals("The stream could not be reached. Check the connection or the provider.", message)
    }

    @Test
    fun `a missing channel is not blamed on a certificate`() {
        val message = playbackErrorMessage(
            errorCode = PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            message = "Gone",
            cause = IOException("HTTP 404"),
        )

        assertEquals("The stream address no longer exists.", message)
    }

    @Test
    fun `a decoder failure keeps its own advice`() {
        val message = playbackErrorMessage(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED,
            message = null,
            cause = null,
        )

        assertEquals("The device could not decode this stream. Try software decoding in Settings.", message)
    }

    @Test
    fun `an unsupported decode format points at software decoding`() {
        val message = playbackErrorMessage(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            message = null,
            cause = null,
        )

        assertEquals("The device could not decode this stream. Try software decoding in Settings.", message)
    }

    @Test
    fun `a provider connection limit is named instead of a generic failure`() {
        val message = playbackErrorMessage(
            errorCode = PlaybackException.ERROR_CODE_CONCURRENT_STREAM_LIMIT,
            message = null,
            cause = null,
        )

        assertEquals(
            "The provider's connection limit was reached. Close another player or try later.",
            message,
        )
    }

    @Test
    fun `an untranslated failure keeps its numeric code`() {
        val message = playbackErrorMessage(
            errorCode = PlaybackException.ERROR_CODE_UNSPECIFIED,
            message = null,
            cause = null,
        )

        assertEquals("Playback failed (code ${PlaybackException.ERROR_CODE_UNSPECIFIED}).", message)
    }

    @Test
    fun `http refusals become actionable sentences`() {
        assertEquals(
            "The provider blocks this country or network (HTTP 456).",
            httpFailureHint(456),
        )
        assertEquals(
            "Too many requests at once (HTTP 429). Wait a moment and retry.",
            httpFailureHint(429),
        )
        assertEquals(null, httpFailureHint(500))
    }
}
