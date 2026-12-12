package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which rows a refresh writes, and which it leaves alone. */
class CatalogWritePlanTest {

    private fun row(
        uid: String,
        name: String = "Channel $uid",
        id: Long = uid.hashCode().toLong(),
    ) = Stream(
        id = id,
        playlistId = 1,
        uid = uid,
        name = name,
        streamUrl = "http://panel/live/$uid.ts",
    )

    @Test
    fun `an unchanged catalogue writes nothing`() {
        val existing = listOf(row("a"), row("b")).associateBy { it.uid }
        val writes = planWrites(existing, listOf(row("a"), row("b")))
        assertTrue("no update for an unchanged row", writes.update.isEmpty())
        assertTrue(writes.insert.isEmpty())
        assertTrue(writes.delete.isEmpty())
    }

    @Test
    fun `a renamed channel is an update, not a delete and an insert`() {
        val existing = listOf(row("a", name = "Old")).associateBy { it.uid }
        val writes = planWrites(existing, listOf(row("a", name = "New")))
        assertEquals(listOf("a"), writes.update.map { it.uid })
        assertTrue(writes.insert.isEmpty())
        assertTrue(writes.delete.isEmpty())
    }

    @Test
    fun `a new channel is an insert and a missing one is a delete`() {
        val existing = listOf(row("a"), row("gone")).associateBy { it.uid }
        val writes = planWrites(existing, listOf(row("a"), row("new")))
        assertEquals(listOf("new"), writes.insert.map { it.uid })
        assertEquals(setOf("gone"), writes.delete)
    }

    @Test
    fun `a reorder is an update, because the order is the zapping order`() {
        val existing = listOf(row("a", id = 1)).associateBy { it.uid }
        val moved = row("a", id = 1).copy(sortIndex = 7)
        assertEquals(listOf("a"), planWrites(existing, listOf(moved)).update.map { it.uid })
    }

    @Test
    fun `an empty answer deletes everything it no longer lists`() {
        val existing = listOf(row("a"), row("b")).associateBy { it.uid }
        val writes = planWrites(existing, emptyList())
        assertTrue(writes.insert.isEmpty())
        assertTrue(writes.update.isEmpty())
        assertEquals(setOf("a", "b"), writes.delete)
    }
}
