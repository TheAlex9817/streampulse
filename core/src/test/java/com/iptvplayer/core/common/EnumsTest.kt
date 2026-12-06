package com.iptvplayer.core.common

import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Test

class EnumsTest {

    @Test
    fun `a known name resolves to its entry`() {
        assertEquals(StreamKind.MOVIE, enumOrDefault("MOVIE", StreamKind.LIVE))
        assertEquals(PlaylistType.STALKER, enumOrDefault("STALKER", PlaylistType.M3U))
    }

    @Test
    fun `an unknown or missing name falls back to the default`() {
        assertEquals(StreamKind.LIVE, enumOrDefault("PODCAST", StreamKind.LIVE))
        assertEquals(PlaylistType.M3U, enumOrDefault(null, PlaylistType.M3U))
    }

    @Test
    fun `the match is exact, not case-insensitive`() {
        assertEquals(StreamKind.LIVE, enumOrDefault("movie", StreamKind.LIVE))
    }
}
