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

    @Test
    fun `known stable alternatives rank first while unknown and failing sources keep relative order`() {
        val primary = "http://a/live.ts"
        val unknown = "http://b/live"
        val healthy = "http://c/live"
        val failing = "http://d/live"
        val stats = mapOf(
            SourceStability.key(healthy) to SourceStats(plays = 3),
            SourceStability.key(failing) to SourceStats(failures = 2),
        )
        val ladder = PlaybackLadder.build(
            primaryUrl = primary,
            primaryHints = listOf(MimeTypes.VIDEO_MP2T, MimeTypes.APPLICATION_M3U8),
            alternatives = listOf(unknown, healthy, failing),
        ) { url -> stats[SourceStability.key(url)] }
        assertEquals(
            listOf(healthy, primary, unknown, failing),
            ladder.map { it.url }.distinct(),
        )
        // Every container hint still belongs to the primary URL group.
        assertEquals(
            listOf(
                PlaybackAttempt(healthy, null),
                PlaybackAttempt(primary, MimeTypes.VIDEO_MP2T),
                PlaybackAttempt(primary, MimeTypes.APPLICATION_M3U8),
                PlaybackAttempt(unknown, null),
                PlaybackAttempt(failing, null),
            ),
            ladder,
        )
    }

    @Test
    fun `equal stability scores preserve the explicit source order`() {
        val primary = "http://a/live"
        val first = "http://b/live"
        val second = "http://c/live"
        val stats = listOf(primary, first, second).associate {
            SourceStability.key(it) to SourceStats(plays = 1, width = 1280, height = 720)
        }
        val ladder = PlaybackLadder.build(
            primaryUrl = primary,
            primaryHints = listOf(null),
            alternatives = listOf(first, second),
        ) { url -> stats[SourceStability.key(url)] }
        assertEquals(listOf(primary, first, second), ladder.map { it.url })
    }
}
