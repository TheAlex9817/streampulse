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
}
