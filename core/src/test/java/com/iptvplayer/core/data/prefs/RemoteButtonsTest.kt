package com.iptvplayer.core.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The custom remote travels as one string: it has to survive a round trip
 * unchanged, read an old (empty) value as the stock remote, and ignore what a
 * newer build wrote instead of crashing a restore.
 */
class RemoteButtonsTest {

    @Test
    fun `a fresh remote has no custom mapping`() {
        val mappings = RemoteButtonMappings.Default
        assertTrue(mappings.isDefault)
        assertEquals("", mappings.encode())
        assertEquals(ButtonMapping(), mappings.mapping(RemoteButton.Ok))
        assertEquals(RemoteAction.Default, mappings.action(RemoteButton.Ok, PressKind.Short))
        assertFalse(mappings.isCustomized(RemoteButton.Ok))
    }

    @Test
    fun `an empty or unknown value reads as the stock remote`() {
        assertEquals(RemoteButtonMappings.Default, RemoteButtonMappings.decode(null))
        assertEquals(RemoteButtonMappings.Default, RemoteButtonMappings.decode(" "))
        assertEquals(RemoteButtonMappings.Default, RemoteButtonMappings.decode("Future=Short:NextChannel"))
        assertEquals(RemoteButtonMappings.Default, RemoteButtonMappings.decode("Ok=Triple:NextChannel"))
        assertEquals(RemoteButtonMappings.Default, RemoteButtonMappings.decode("Ok=Short:FutureAction"))
        assertEquals(RemoteButtonMappings.Default, RemoteButtonMappings.decode("garbage"))
    }

    @Test
    fun `a mapping survives an encode and decode`() {
        val mappings = RemoteButtonMappings.Default
            .with(
                RemoteButton.Ok,
                ButtonMapping(
                    short = RemoteAction.ToggleControls,
                    long = RemoteAction.OpenChannelList,
                    double = RemoteAction.ToggleInfo,
                ),
            )
            .with(RemoteButton.ChannelUp, ButtonMapping(long = RemoteAction.NextChannel))
        assertEquals(mappings, RemoteButtonMappings.decode(mappings.encode()))
    }

    @Test
    fun `the encoding is stable and skips default press kinds`() {
        val mappings = RemoteButtonMappings.Default
            .with(RemoteButton.Down, ButtonMapping(long = RemoteAction.PreviousChannel))
            .with(RemoteButton.Up, ButtonMapping(short = RemoteAction.NextChannel))
        assertEquals("Up=Short:NextChannel;Down=Long:PreviousChannel", mappings.encode())
    }

    @Test
    fun `setting a press back to default drops the button from the encoding`() {
        val mappings = RemoteButtonMappings.Default
            .with(RemoteButton.Ok, ButtonMapping(long = RemoteAction.PlayPause))
        val reverted = mappings.with(
            RemoteButton.Ok,
            mappings.mapping(RemoteButton.Ok).with(PressKind.Long, RemoteAction.Default),
        )
        assertTrue(reverted.isDefault)
        assertEquals("", reverted.encode())
    }

    @Test
    fun `a partial entry keeps only the kinds it carries`() {
        val mappings = RemoteButtonMappings.decode("Ok=Double:SeekForward")
        assertEquals(RemoteAction.Default, mappings.action(RemoteButton.Ok, PressKind.Short))
        assertEquals(RemoteAction.Default, mappings.action(RemoteButton.Ok, PressKind.Long))
        assertEquals(RemoteAction.SeekForward, mappings.action(RemoteButton.Ok, PressKind.Double))
        assertTrue(mappings.isCustomized(RemoteButton.Ok))
        assertFalse(mappings.isCustomized(RemoteButton.Up))
    }
}
