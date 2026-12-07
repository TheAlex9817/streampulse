package com.iptvplayer.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Guards the field fallback in SettingsScreen: the unkeyed locals used to be
 * seeded from `settings` at first composition, which captures the DataStore
 * placeholder, so Save could wipe a stored PIN before the real value arrived.
 */
class SettingsFieldResolutionTest {

    @Test
    fun `untouched optional field shows the stored value`() {
        assertEquals("1234", displayedSetting(edited = null, stored = "1234"))
    }

    @Test
    fun `untouched field with no stored value shows empty text`() {
        assertEquals("", displayedSetting(edited = null, stored = null))
    }

    @Test
    fun `edited value wins over the stored one`() {
        assertEquals("9999", displayedSetting(edited = "9999", stored = "1234"))
    }

    @Test
    fun `untouched buffer slider shows the stored seconds`() {
        assertEquals(1.5f, displayedBufferSeconds(edited = null, storedMs = 1500))
    }

    @Test
    fun `edited buffer value wins over the stored one`() {
        assertEquals(4f, displayedBufferSeconds(edited = 4f, storedMs = 1500))
    }

    @Test
    fun `a partial PIN is not a decision to clear the stored one`() {
        assertEquals(PinSave.NoChange, pinSaveAction("12"))
    }

    @Test
    fun `an empty PIN field clears the stored one`() {
        assertEquals(PinSave.Clear, pinSaveAction(""))
    }

    @Test
    fun `four digits save the PIN`() {
        assertEquals(PinSave.Set("1234"), pinSaveAction("1234"))
    }

    @Test
    fun `an untouched PIN field writes nothing`() {
        assertEquals(PinSave.NoChange, pinSaveAction(null))
    }
}
