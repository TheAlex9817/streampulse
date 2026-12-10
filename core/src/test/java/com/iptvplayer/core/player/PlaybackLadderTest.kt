package com.iptvplayer.core.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackLadderTest {

    @Test
    fun `the primary url is tried with every hint first`() {
        val ladder = PlaybackLadder.build(
            primaryUrl = "http://a/live.ts",
            primaryHints = listOf(MimeTypes.VIDEO_MP2T, MimeTypes.APPLICATION_M3U8),
            alternatives = listOf("http://b/live"),
        )
        assertEquals(
            listOf(
                PlaybackAttempt("http://a/live.ts", MimeTypes.VIDEO_MP2T),
                PlaybackAttempt("http://a/live.ts", MimeTypes.APPLICATION_M3U8),
                PlaybackAttempt("http://b/live", null),
            ),
            ladder,
        )
    }

    @Test
    fun `an empty hint list still tries the primary once`() {
        val ladder = PlaybackLadder.build("http://a/live", emptyList(), emptyList())
        assertEquals(listOf(PlaybackAttempt("http://a/live", null)), ladder)
    }

    @Test
    fun `blank and duplicate alternatives never enter the ladder`() {
        val ladder = PlaybackLadder.build(
            primaryUrl = "http://a/live",
            primaryHints = listOf(null),
            alternatives = listOf("  ", "http://a/live", "http://b/live", "http://b/live"),
        )
        assertEquals(
            listOf(
                PlaybackAttempt("http://a/live", null),
                PlaybackAttempt("http://b/live", null),
            ),
            ladder,
        )
    }

    @Test
    fun `alternatives keep the order the user added them`() {
        val ladder = PlaybackLadder.build(
            primaryUrl = "http://a/live",
            primaryHints = listOf(null),
            alternatives = listOf("http://b/live", "http://c/live"),
        )
        assertEquals(
            listOf("http://a/live", "http://b/live", "http://c/live"),
            ladder.map { it.url },
        )
    }
}
