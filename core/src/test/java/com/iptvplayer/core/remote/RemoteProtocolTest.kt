package com.iptvplayer.core.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The wire format both ends share. */
class RemoteProtocolTest {

    @Test
    fun `a play command round-trips with its url and name`() {
        val command = RemoteCommand(
            action = RemoteActions.PLAY,
            url = "http://panel/live/1.ts",
            name = "LaLiga",
            kind = "LIVE",
        )
        assertEquals(command, RemoteProtocol.decodeCommand(RemoteProtocol.commandBody(command)))
    }

    @Test
    fun `a seek command carries its position`() {
        val command = RemoteCommand(action = RemoteActions.SEEK, positionMs = 12_000)
        assertEquals(12_000L, RemoteProtocol.decodeCommand(RemoteProtocol.commandBody(command))?.positionMs)
    }

    @Test
    fun `a state round-trips`() {
        val state = RemoteState(device = "Salón", title = "News", playing = true, positionMs = 900)
        assertEquals(state, RemoteProtocol.decodeState(RemoteProtocol.stateBody(state)))
    }

    @Test
    fun `rubbish is not a command`() {
        assertNull(RemoteProtocol.decodeCommand("not json"))
        assertNull(RemoteProtocol.decodeCommand("""{"nothing":true}"""))
    }

    @Test
    fun `a companion command keeps its destination, text and channel`() {
        val navigate = RemoteCommand(RemoteActions.NAVIGATE, target = RemoteNavigation.GUIDE)
        assertEquals(
            RemoteNavigation.GUIDE,
            RemoteProtocol.decodeCommand(RemoteProtocol.commandBody(navigate))?.target,
        )

        val search = RemoteCommand(RemoteActions.SEARCH, text = "la liga")
        assertEquals("la liga", RemoteProtocol.decodeCommand(RemoteProtocol.commandBody(search))?.text)

        val multiview = RemoteCommand(RemoteActions.MULTIVIEW, streamId = 7L, name = "News")
        val decoded = RemoteProtocol.decodeCommand(RemoteProtocol.commandBody(multiview))
        assertEquals(7L, decoded?.streamId)
        // A companion payload names things; it never carries a stream URL.
        assertNull(decoded?.url)
    }

    @Test
    fun `ordinary search text is bounded and stripped of control characters`() {
        assertEquals("la liga", RemoteProtocol.cleanSearchText("  la liga\n"))
        assertNull(RemoteProtocol.cleanSearchText(" \n "))
        assertNull(RemoteProtocol.cleanSearchText(null))
        assertEquals(
            RemoteProtocol.MAX_SEARCH_TEXT,
            RemoteProtocol.cleanSearchText("x".repeat(500))?.length,
        )
        assertEquals("ab", RemoteProtocol.cleanSearchText("a\u0000b"))
    }

    @Test
    fun `a state from an older peer carries no programme info`() {
        val state = RemoteProtocol.decodeState("""{"device":"Salón","title":"News","playing":true}""")
        assertEquals("News", state?.title)
        assertNull(state?.nowTitle)
        assertNull(state?.nextTitle)
    }

    @Test
    fun `programme info round-trips in the state`() {
        val state = RemoteState(device = "Salón", nowTitle = "News", nextTitle = "Weather")
        assertEquals(state, RemoteProtocol.decodeState(RemoteProtocol.stateBody(state)))
    }
}
