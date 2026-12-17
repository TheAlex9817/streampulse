package com.iptvplayer.feature.player

import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentChannelsTest {

    @Test
    fun `previous channels are unique most recent first and never the current one`() {
        val recent = RecentChannels()
        recent.record(profileId = 1, playlistId = 10, streamId = 1)
        assertEquals(emptyList<Long>(), recent.previous(1, 10, excluding = 1))

        recent.record(1, 10, 2)
        recent.record(1, 10, 3)
        assertEquals(listOf(2L, 1L), recent.previous(1, 10, excluding = 3))

        // Tuning back to 1 moves it out of previous; 3 is now the recent one.
        recent.record(1, 10, 1)
        assertEquals(listOf(3L, 2L), recent.previous(1, 10, excluding = 1))
        assertEquals(2, recent.previous(1, 10, excluding = 1).distinct().size)
    }

    @Test
    fun `previous channels are bounded`() {
        val recent = RecentChannels(limit = 3)
        for (id in 1L..6L) recent.record(1, 10, id)
        assertEquals(listOf(5L, 4L, 3L), recent.previous(1, 10, excluding = 6))
    }

    @Test
    fun `previous channels are isolated by profile and playlist`() {
        val recent = RecentChannels()
        recent.record(profileId = 1, playlistId = 10, streamId = 1)
        recent.record(profileId = 1, playlistId = 10, streamId = 2)
        recent.record(profileId = 2, playlistId = 10, streamId = 3)
        recent.record(profileId = 1, playlistId = 20, streamId = 4)

        assertEquals(listOf(1L), recent.previous(1, 10, excluding = 2))
        assertEquals(emptyList<Long>(), recent.previous(2, 10, excluding = 3))
        assertEquals(emptyList<Long>(), recent.previous(1, 20, excluding = 4))
        recent.record(profileId = 2, playlistId = 10, streamId = 5)
        assertEquals(listOf(3L), recent.previous(2, 10, excluding = 5))
        assertEquals(listOf(1L), recent.previous(1, 10, excluding = 2))
    }

    @Test
    fun `permitted live channel follows hidden and parental locked policies`() {
        val stream = Stream(
            id = 1,
            playlistId = 1,
            categoryId = 7,
            kind = StreamKind.LIVE,
            uid = "live:1",
            name = "News",
            streamUrl = "http://example.invalid/1.ts",
        )
        val locked = setOf(7L)
        assertTrue(permittedLiveChannel(stream, emptySet(), hasPin = true, categoriesUnlocked = false))
        assertFalse(permittedLiveChannel(stream.copy(hidden = true), emptySet(), hasPin = false, categoriesUnlocked = false))
        assertFalse(permittedLiveChannel(stream, locked, hasPin = true, categoriesUnlocked = false))
        assertTrue(permittedLiveChannel(stream, locked, hasPin = true, categoriesUnlocked = true))
        assertTrue(permittedLiveChannel(stream, locked, hasPin = false, categoriesUnlocked = false))
        assertTrue(permittedLiveChannel(stream.copy(categoryId = null), locked, hasPin = true, categoriesUnlocked = false))
        assertFalse(permittedLiveChannel(stream.copy(kind = StreamKind.MOVIE), emptySet(), hasPin = true, categoriesUnlocked = false))
    }
}
