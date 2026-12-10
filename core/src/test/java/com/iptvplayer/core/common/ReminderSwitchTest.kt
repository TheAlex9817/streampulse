package com.iptvplayer.core.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderSwitchTest {

    @Test
    fun `a switch reminder with a channel switches`() {
        assertTrue(ReminderSwitch.shouldSwitch(autoSwitch = true, streamId = 42L))
    }

    @Test
    fun `a notify only reminder never switches`() {
        assertFalse(ReminderSwitch.shouldSwitch(autoSwitch = false, streamId = 42L))
    }

    @Test
    fun `a reminder saved before the channel was stored cannot switch`() {
        assertFalse(ReminderSwitch.shouldSwitch(autoSwitch = true, streamId = 0L))
    }
}
