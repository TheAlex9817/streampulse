package com.iptvplayer.core.data.backup

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Optional password encryption of a backup file.
 *
 * The backup carries provider credentials, so writing it in clear text is a
 * privacy problem. AES-GCM gives confidentiality and integrity; the key is
 * derived from the password with PBKDF2 and a random per-file salt. A plain
 * JSON backup stays readable and importable.
 */
object BackupCipher {

    private const val HEADER = "IPTVBACKUP1:"
    private const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128

    fun isEncrypted(text: String): Boolean = text.trimStart().startsWith(HEADER)

    fun encrypt(plain: String, password: String): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(deriveKey(password, salt), "AES"),
            GCMParameterSpec(TAG_BITS, iv),
        )
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val payload = ByteBuffer.allocate(salt.size + iv.size + encrypted.size)
            .put(salt)
            .put(iv)
            .put(encrypted)
            .array()
        return HEADER + Base64.getEncoder().encodeToString(payload)
    }

    /** The decrypted backup, or null for a wrong password or corrupt input. */
    fun decrypt(text: String, password: String): String? = runCatching {
        val payload = Base64.getDecoder().decode(text.trim().removePrefix(HEADER))
        val salt = payload.copyOfRange(0, SALT_BYTES)
        val iv = payload.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val data = payload.copyOfRange(SALT_BYTES + IV_BYTES, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(deriveKey(password, salt), "AES"),
            GCMParameterSpec(TAG_BITS, iv),
        )
        String(cipher.doFinal(data), Charsets.UTF_8)
    }.getOrNull()

    private fun deriveKey(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
    }
}
