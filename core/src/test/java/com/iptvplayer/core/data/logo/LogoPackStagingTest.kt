package com.iptvplayer.core.data.logo

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pack swap: a corrupt file must not leave the viewer without logos.
 *
 * Runs over real directories in the system temp folder, never the worktree.
 */
class LogoPackStagingTest {

    private val roots = ArrayList<File>()

    private fun temp(): File =
        Files.createTempDirectory("logo-pack-test").toFile().also { roots.add(it) }

    private fun file(dir: File, name: String, bytes: Int = 8) {
        dir.mkdirs()
        File(dir, name).writeBytes(ByteArray(bytes))
    }

    private fun names(dir: File): Set<String> =
        dir.listFiles()?.filter { it.isFile }?.map { it.name }?.toSet().orEmpty()

    @After
    fun clean() {
        roots.forEach { it.deleteRecursively() }
    }

    @Test
    fun `a pack with no usable image leaves the current one untouched`() {
        val root = temp()
        val live = File(root, "logo-pack").also { file(it, "old.png") }
        val staging = File(root, "logo-pack.staging").also { it.mkdirs() }

        assertFalse(installPack(staging, live))

        assertEquals(setOf("old.png"), names(live))
    }

    @Test
    fun `a valid pack replaces the previous files`() {
        val root = temp()
        val live = File(root, "logo-pack").also { file(it, "old.png") }
        val staging = File(root, "logo-pack.staging").also { file(it, "new.png") }

        assertTrue(installPack(staging, live))

        assertEquals(setOf("new.png"), names(live))
    }

    @Test
    fun `an empty file is not a pack`() {
        val root = temp()
        val live = File(root, "logo-pack").also { file(it, "old.png") }
        val staging = File(root, "logo-pack.staging").also { file(it, "empty.png", bytes = 0) }

        assertFalse(installPack(staging, live))

        assertEquals(setOf("old.png"), names(live))
    }
}
