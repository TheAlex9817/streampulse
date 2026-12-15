package com.iptvplayer.core.player.timeshift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The proxy's state, without its threads: what the server and the player act on.
 */
class LiveWindowMachineTest {

    @Test
    fun `a session starts connecting and goes live with its first segment`() {
        val machine = LiveWindowMachine()
        assertEquals(LiveWindow.Connecting, machine.state)
        assertFalse(machine.isClosed)
        machine.onSegmentPublished()
        assertEquals(LiveWindow.Live, machine.state)
    }

    @Test
    fun `a stream the provider closes ends the window`() {
        val machine = LiveWindowMachine()
        machine.onSegmentPublished()
        machine.onUpstreamClosed()
        assertEquals(LiveWindow.Ended, machine.state)
        assertTrue(machine.isClosed)
    }

    @Test
    fun `a refused upstream fails instead of ending`() {
        val machine = LiveWindowMachine()
        machine.onUpstreamFailed()
        assertEquals(LiveWindow.Failed, machine.state)
        assertTrue(machine.isClosed)
    }

    @Test
    fun `the end of a stream cannot be turned into a failure`() {
        // The call can throw after a clean EOF; that is noise, not a new state.
        val machine = LiveWindowMachine()
        machine.onUpstreamClosed()
        machine.onUpstreamFailed()
        assertEquals(LiveWindow.Ended, machine.state)
    }

    @Test
    fun `transitions notify the player once and stop is final`() {
        val machine = LiveWindowMachine()
        val seen = ArrayList<LiveWindow>()
        machine.listener = { seen += it }
        machine.onStarted()
        machine.onSegmentPublished()
        machine.onSegmentPublished()
        machine.onUpstreamFailed()
        machine.onUpstreamFailed()
        machine.onStopped()
        machine.onSegmentPublished()
        assertEquals(listOf(LiveWindow.Live, LiveWindow.Failed, LiveWindow.Stopped), seen)
    }

    @Test
    fun `a stopped session cannot be revived by a late callback`() {
        val machine = LiveWindowMachine()
        machine.onSegmentPublished()
        machine.onStopped()
        machine.onSegmentPublished()
        machine.onUpstreamClosed()
        machine.onUpstreamFailed()
        assertEquals(LiveWindow.Stopped, machine.state)
        assertFalse("a stopped window is not a closed one", machine.isClosed)
    }
}
