package com.iptvplayer.core.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class M3uParseCacheTest {

    @Test
    fun `round trips entries`() {
        val dir = createTempDirectory().toFile()
        val cache = M3uParseCache(dir)
        val entries = listOf(
            M3uEntry(name = "Ch1", url = "http://x/1.ts", group = "G"),
        )
        cache.write("key1", entries)
        assertEquals(entries, cache.read("key1"))
    }

    @Test
    fun `returns null for missing key`() {
        val dir = createTempDirectory().toFile()
        val cache = M3uParseCache(dir)
        assertNull(cache.read("nope"))
    }

    @Test
    fun `invalidate removes cached entry`() {
        val dir = createTempDirectory().toFile()
        val cache = M3uParseCache(dir)
        cache.write("k", listOf(M3uEntry(name = "a", url = "u")))
        cache.invalidate("k")
        assertNull(cache.read("k"))
    }

    @Test
    fun `a write leaves no temporary file behind`() {
        val dir = createTempDirectory().toFile()
        val cache = M3uParseCache(dir)
        cache.write("k", listOf(M3uEntry(name = "a", url = "u")))
        assertEquals(emptyList<String>(), dir.listFiles()!!.map { it.name }.filter { it.endsWith(".tmp") })
    }

    @Test
    fun `different keys use different files`() {
        val dir = createTempDirectory().toFile()
        val cache = M3uParseCache(dir)
        cache.write("a", listOf(M3uEntry(name = "A", url = "u")))
        cache.write("b", listOf(M3uEntry(name = "B", url = "u")))
        assertEquals("A", cache.read("a")?.first()?.name)
        assertEquals("B", cache.read("b")?.first()?.name)
    }
}