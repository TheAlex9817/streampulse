package com.iptvplayer.core.sync

import org.junit.Assert.assertTrue
import org.junit.Test

/** The LAN helpers shared by the QR, editor and sync servers. */
class LanHttpTest {

    @Test
    fun `a LAN token is 32 lowercase hex characters`() {
        val token = lanToken()
        assertTrue(token.matches(Regex("[0-9a-f]{32}")))
    }

    @Test
    fun `LAN tokens are random`() {
        val tokens = (1..50).map { lanToken() }.toSet()
        assertTrue("tokens must not repeat", tokens.size == 50)
    }

    @Test
    fun `a LAN socket binds an ephemeral port`() {
        val socket = bindLanSocket("127.0.0.1", 1)
        try {
            assertTrue(socket != null && socket.localPort > 0)
        } finally {
            socket?.close()
        }
    }
}
