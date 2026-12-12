package com.iptvplayer.core.ui.catalog

import com.iptvplayer.core.data.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The paging filter that stops the catalogue re-scanning what it already saw. */
class ArtworkQueueTest {

    private fun row(id: Long) = Stream(
        id = id,
        playlistId = 1,
        uid = "series:$id",
        name = "Series $id",
        streamUrl = "http://panel/series/$id",
    )

    @Test
    fun `the second page only claims what the first did not`() {
        val queue = ArtworkQueue()
        assertEquals(listOf(1L, 2L), queue.claim(listOf(row(1), row(2))).map { it.id })
        // A page that repeats the same items plus new ones must not re-query them.
        assertEquals(listOf(3L), queue.claim(listOf(row(1), row(2), row(3))).map { it.id })
    }

    @Test
    fun `an empty list claims nothing`() {
        assertTrue(ArtworkQueue().claim(emptyList()).isEmpty())
    }

    @Test
    fun `the queue is bounded and starts again instead of growing forever`() {
        val queue = ArtworkQueue(limit = 10)
        queue.claim((1L..8L).map(::row))
        // Crossing the bound forgets the history; the next page is claimed again.
        assertEquals(2, queue.claim((9L..10L).map(::row)).size)
        assertEquals(1, queue.claim(listOf(row(1))).size)
    }
}
