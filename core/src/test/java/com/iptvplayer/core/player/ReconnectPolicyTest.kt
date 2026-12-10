package com.iptvplayer.core.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {

    @Test
    fun `network errors are retriable`() {
        assertTrue(ReconnectPolicy.isRetriable(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(ReconnectPolicy.isRetriable(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertTrue(ReconnectPolicy.isRetriable(PlaybackException.ERROR_CODE_TIMEOUT))
    }

    @Test
    fun `decoder and parsing errors are not`() {
        assertFalse(ReconnectPolicy.isRetriable(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertFalse(ReconnectPolicy.isRetriable(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
    }

    @Test
    fun `the backoff grows and is capped`() {
        assertEquals(2_000L, ReconnectPolicy.delayMs(1))
        assertEquals(4_000L, ReconnectPolicy.delayMs(2))
        assertEquals(8_000L, ReconnectPolicy.delayMs(3))
        assertEquals(10_000L, ReconnectPolicy.delayMs(4))
        assertEquals(10_000L, ReconnectPolicy.delayMs(5))
    }

    @Test
    fun `attempts are bounded`() {
        assertNull(ReconnectPolicy.delayMs(0))
        assertNull(ReconnectPolicy.delayMs(ReconnectPolicy.MAX_ATTEMPTS + 1))
    }
}
