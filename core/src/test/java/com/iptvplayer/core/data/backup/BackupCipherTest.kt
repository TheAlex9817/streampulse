package com.iptvplayer.core.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCipherTest {

    private val json = """{"version":1,"settings":{"themeMode":"Dark"}}"""

    @Test
    fun `a backup round-trips with its password`() {
        val encrypted = BackupCipher.encrypt(json, "correct horse")
        assertTrue(BackupCipher.isEncrypted(encrypted))
        assertNotEquals(json, encrypted)
        assertEquals(json, BackupCipher.decrypt(encrypted, "correct horse"))
    }

    @Test
    fun `a wrong password returns nothing`() {
        val encrypted = BackupCipher.encrypt(json, "right")
        assertNull(BackupCipher.decrypt(encrypted, "wrong"))
    }

    @Test
    fun `a plain backup is not encrypted`() {
        assertFalse(BackupCipher.isEncrypted(json))
    }

    @Test
    fun `the same plaintext encrypts differently each time`() {
        // A random salt and IV per file: no equality leak between backups.
        assertNotEquals(
            BackupCipher.encrypt(json, "pw"),
            BackupCipher.encrypt(json, "pw"),
        )
    }
}
