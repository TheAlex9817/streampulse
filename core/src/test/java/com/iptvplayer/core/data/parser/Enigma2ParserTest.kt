package com.iptvplayer.core.data.parser

import org.junit.Assert.assertEquals
import org.junit.Test

/** The `#SERVICE` line of an Enigma2 bouquet. */
class Enigma2ParserTest {

    @Test
    fun `a percent-encoded url is decoded as utf-8, not byte by byte`() {
        // %C3%A9 is "é". Decoding each escape to a Char produced "Ã©".
        val entry = Enigma2Parser.service(
            "1:0:0:0:0:0:0:0:0:0:http%3a//host/caf%C3%A9.ts:Café",
        )
        assertEquals("http://host/café.ts" to "Café", entry)
    }

    @Test
    fun `a plain url keeps its colons`() {
        val entry = Enigma2Parser.service("1:0:0:0:0:0:0:0:0:0:http://host:8001/live:News")
        assertEquals("http://host:8001/live" to "News", entry)
    }
}
