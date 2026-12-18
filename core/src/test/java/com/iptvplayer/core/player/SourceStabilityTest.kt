package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceStabilityTest {

    @Test
    fun `the history key is opaque stable and never carries the source url`() {
        val url = "http://user:secret@provider.invalid/live/account/password.ts"
        val key = SourceStability.key(url)

        assertEquals(key, SourceStability.key(url))
        assertEquals(64, key.length)
        assertFalse(key.contains("http"))
        assertFalse(key.contains("secret"))
        assertFalse(key.contains("password"))
        assertNotEquals(key, SourceStability.key("${url}?next"))
    }

    @Test
    fun `unknown sources keep their explicit order`() {
        val sources = listOf("http://a/1.ts", "http://b/1.ts", "http://c/1.ts")
        assertEquals(sources, SourceStability.rank(sources) { null })
    }

    @Test
    fun `sources with equal observations keep their explicit order`() {
        val sources = listOf("http://a/1.ts", "http://b/1.ts", "http://c/1.ts")
        val stats = sources.associate { url ->
            SourceStability.key(url) to SourceStats(plays = 2, width = 1280, height = 720, bitrateBps = 2_000_000)
        }
        assertEquals(sources, SourceStability.rank(sources) { stats[SourceStability.key(it)] })
    }

    @Test
    fun `a stable source moves ahead of an unknown one and a failing one moves behind`() {
        val primary = "http://a/1.ts"
        val unknown = "http://b/1.ts"
        val healthy = "http://c/1.ts"
        val failing = "http://d/1.ts"
        val stats = mapOf(
            SourceStability.key(healthy) to SourceStats(plays = 4, interruptions = 1),
            SourceStability.key(failing) to SourceStats(failures = 2, interruptions = 1),
        )
        val ranked = SourceStability.rank(listOf(primary, unknown, healthy, failing)) {
            stats[SourceStability.key(it)]
        }
        assertEquals(listOf(healthy, primary, unknown, failing), ranked)
    }

    @Test
    fun `equal stability uses measured picture quality as the next criterion`() {
        val lower = "http://a/1.ts"
        val higher = "http://b/1.ts"
        val stats = mapOf(
            SourceStability.key(lower) to SourceStats(
                plays = 1, width = 1280, height = 720, bitrateBps = 2_000_000,
            ),
            SourceStability.key(higher) to SourceStats(
                plays = 1, width = 1920, height = 1080, bitrateBps = 6_000_000,
            ),
        )
        assertEquals(
            listOf(higher, lower),
            SourceStability.rank(listOf(lower, higher)) { stats[SourceStability.key(it)] },
        )
    }

    @Test
    fun `applying observations counts actual outcomes and keeps the best measured quality`() {
        val url = "http://a/1.ts"
        var stats = SourceStability.apply(
            SourceStats(),
            SourceObservation(url, SourceEvent.PLAYED, width = 1280, height = 720, bitrateBps = 2_000_000),
        )
        assertEquals(1, stats.plays)
        assertEquals(720, stats.height)

        stats = SourceStability.apply(stats, SourceObservation(url, SourceEvent.INTERRUPTED))
        stats = SourceStability.apply(stats, SourceObservation(url, SourceEvent.FAILED))
        stats = SourceStability.apply(
            stats,
            SourceObservation(url, SourceEvent.QUALITY, width = 1920, height = 1080, bitrateBps = 7_000_000),
        )
        assertEquals(1, stats.plays)
        assertEquals(1, stats.interruptions)
        assertEquals(1, stats.failures)
        assertEquals(1920, stats.width)
        assertEquals(1080, stats.height)
        assertEquals(7_000_000L, stats.bitrateBps)

        // A worse measurement never downgrades the stored quality.
        stats = SourceStability.apply(
            stats,
            SourceObservation(url, SourceEvent.QUALITY, width = 720, height = 480, bitrateBps = 1_000_000),
        )
        assertEquals(1080, stats.height)
        assertEquals(7_000_000L, stats.bitrateBps)
        assertTrue(stats.observations == 3)
    }
}
