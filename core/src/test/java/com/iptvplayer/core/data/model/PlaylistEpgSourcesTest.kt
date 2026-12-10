package com.iptvplayer.core.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEpgSourcesTest {

    private fun playlist(primary: String?, extra: String?) = Playlist(
        name = "p",
        type = PlaylistType.M3U,
        url = "http://host/list.m3u",
        epgUrl = primary,
        epgUrls = extra,
    )

    @Test
    fun `merges primary and extra sources without duplicates`() {
        assertEquals(listOf("a", "b", "c"), playlist("a", "b\nc\na").epgSources())
    }

    @Test
    fun `blank means no sources`() {
        assertTrue(playlist(null, " \n, ").epgSources().isEmpty())
    }
}
