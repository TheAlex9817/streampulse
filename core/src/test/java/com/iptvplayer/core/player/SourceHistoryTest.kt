package com.iptvplayer.core.player

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.Executor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceHistoryTest {

    private val directExecutor = Executor { it.run() }

    private class ManualExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        val queuedCount: Int get() = tasks.size
        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }
        fun runNext() {
            tasks.removeFirst().run()
        }
    }

    private fun withTempFile(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("source-history-test").toFile()
        try {
            block(File(dir, "scope.json"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `history persists hashed source stats without raw urls or credentials`() = withTempFile { file ->
        runBlocking {
            val url = "http://alice:hunter2@panel.invalid/live/channel.ts?token=abc123"
            val history = SourceHistory.open(file, executor = directExecutor)
            val saved = history.record(
                streamId = 7L,
                observation = SourceObservation(
                    url = url,
                    event = SourceEvent.PLAYED,
                    width = 1920,
                    height = 1080,
                    bitrateBps = 8_000_000,
                ),
                nowMs = 100L,
            )
            assertEquals(1, saved.plays)

            assertTrue(file.exists())
            val persisted = file.readText()
            assertFalse(persisted.contains("http"))
            assertFalse(persisted.contains("alice"))
            assertFalse(persisted.contains("hunter2"))
            assertFalse(persisted.contains("panel.invalid"))
            assertFalse(persisted.contains("abc123"))
            assertFalse(persisted.contains("channel.ts"))

            val reopened = SourceHistory.open(file, executor = directExecutor)
            val loaded = reopened.stats(7L, url)
            assertNotNull(loaded)
            assertEquals(1, loaded!!.plays)
            assertEquals(1080, loaded.height)
            assertEquals(8_000_000L, loaded.bitrateBps)
            assertNull(reopened.stats(7L, "$url-other"))
        }
    }

    @Test
    fun `history is bounded per scope and keeps the most recently updated rows`() = withTempFile { file ->
        runBlocking {
            val history = SourceHistory.open(
                file,
                maxStreams = 2,
                maxSourcesPerStream = 2,
                executor = directExecutor,
            )
            val now = 1_000L
            // Three sources for one stream: only the two newest survive.
            history.record(1L, SourceObservation("http://s/1", SourceEvent.PLAYED), nowMs = now + 1)
            history.record(1L, SourceObservation("http://s/2", SourceEvent.PLAYED), nowMs = now + 2)
            history.record(1L, SourceObservation("http://s/3", SourceEvent.PLAYED), nowMs = now + 3)
            val streamOne = history.snapshot(1L)
            assertEquals(2, streamOne.size)
            assertNull(history.stats(1L, "http://s/1"))
            assertNotNull(history.stats(1L, "http://s/2"))
            assertNotNull(history.stats(1L, "http://s/3"))

            // Three streams: the oldest stream is evicted.
            history.record(2L, SourceObservation("http://s/4", SourceEvent.PLAYED), nowMs = now + 4)
            history.record(3L, SourceObservation("http://s/5", SourceEvent.PLAYED), nowMs = now + 5)
            assertEquals(2, history.snapshot(1L).size + history.snapshot(2L).size + history.snapshot(3L).size)
            assertNull(history.stats(1L, "http://s/2"))
            assertNotNull(history.stats(2L, "http://s/4"))
            assertNotNull(history.stats(3L, "http://s/5"))

            // The bounded state survives a reopen instead of growing again.
            val reopened = SourceHistory.open(
                file,
                maxStreams = 2,
                maxSourcesPerStream = 2,
                executor = directExecutor,
            )
            assertEquals(1, reopened.snapshot(3L).size)
            assertNotNull(reopened.stats(3L, "http://s/5"))
            assertNull(reopened.stats(1L, "http://s/2"))
        }
    }

    @Test
    fun `a corrupt history file loads empty and a new observation rewrites it`() = withTempFile { file ->
        runBlocking {
            file.parentFile?.mkdirs()
            file.writeText("{not json")
            val history = SourceHistory.open(file, executor = directExecutor)
            assertTrue(history.snapshot(1L).isEmpty())
            history.record(1L, SourceObservation("http://a/1", SourceEvent.PLAYED), nowMs = 5L)
            val reopened = SourceHistory.open(file, executor = directExecutor)
            assertEquals(1, reopened.stats(1L, "http://a/1")?.plays)
        }
    }

    @Test
    fun `a quality-only observation never erases playback counts or worse quality`() = withTempFile { file ->
        runBlocking {
            val history = SourceHistory.open(file, nowMs = { 10L }, executor = directExecutor)
            val url = "http://a/1"
            history.record(
                1L,
                SourceObservation(url, SourceEvent.PLAYED, width = 1280, height = 720, bitrateBps = 3_000_000),
            )
            history.record(
                1L,
                SourceObservation(url, SourceEvent.QUALITY, width = 1920, height = 1080, bitrateBps = 6_000_000),
            )
            history.record(
                1L,
                SourceObservation(url, SourceEvent.QUALITY, width = 640, height = 360, bitrateBps = 500_000),
            )
            val reopened = SourceHistory.open(file, executor = directExecutor)
            val stats = reopened.stats(1L, url)!!
            assertEquals(1, stats.plays)
            assertEquals(1080, stats.height)
            assertEquals(6_000_000L, stats.bitrateBps)
        }
    }

    @Test
    fun `separate scope files never share source history`() = withTempFile { file ->
        runBlocking {
            val first = SourceHistory.open(file, executor = directExecutor)
            val second = SourceHistory.open(File(file.parentFile, "other.json"), executor = directExecutor)
            first.record(1L, SourceObservation("http://a/1", SourceEvent.PLAYED), nowMs = 1L)
            assertNotNull(first.stats(1L, "http://a/1"))
            assertNull(second.stats(1L, "http://a/1"))
        }
    }

    @Test
    fun `the constructor never reads disk until opened`() = withTempFile { file ->
        runBlocking {
            val stored = SourceHistory.open(file, executor = directExecutor)
            stored.record(1L, SourceObservation("http://a/1", SourceEvent.PLAYED), nowMs = 1L)
            assertTrue(file.exists())

            val unopened = SourceHistory(file, executor = directExecutor)
            assertNull(unopened.stats(1L, "http://a/1"))

            val opened = SourceHistory.open(file, executor = directExecutor)
            assertEquals(1, opened.stats(1L, "http://a/1")?.plays)
        }
    }

    @Test
    fun `observations update memory immediately and coalesce one background write in order`() = withTempFile { file ->
        runBlocking {
            val executor = ManualExecutor()
            val history = SourceHistory.open(file, executor = executor)
            val stable = "http://a/1"
            val unknown = "http://b/1"

            assertEquals(
                1,
                history.record(1L, SourceObservation(stable, SourceEvent.PLAYED), nowMs = 1L).plays,
            )
            history.record(1L, SourceObservation(stable, SourceEvent.PLAYED), nowMs = 2L)
            history.record(1L, SourceObservation(stable, SourceEvent.INTERRUPTED), nowMs = 3L)

            // Memory and ranking are current before the writer has run.
            assertEquals(
                listOf(stable, unknown),
                SourceStability.rank(listOf(unknown, stable)) { history.stats(1L, it) },
            )
            assertEquals(2, history.stats(1L, stable)?.plays)
            assertEquals(1, history.stats(1L, stable)?.interruptions)
            // Rapid observations collapse into one pending write.
            assertEquals(1, executor.queuedCount)
            assertFalse(file.exists())

            executor.runNext()
            assertEquals(0, executor.queuedCount)
            val reopened = SourceHistory.open(file, executor = directExecutor)
            val persisted = reopened.stats(1L, stable)!!
            assertEquals(2, persisted.plays)
            assertEquals(1, persisted.interruptions)
            assertEquals(3L, persisted.updatedAt)
        }
    }

    @Test
    fun `storage failure keeps memory and retries with the next observation`() = withTempFile { file ->
        runBlocking {
            var attempts = 0
            val write: (File, String) -> Unit = { target, text ->
                attempts++
                if (attempts == 1) throw IOException("disk full")
                target.parentFile?.mkdirs()
                target.writeText(text)
            }
            val history = SourceHistory.open(
                file,
                executor = directExecutor,
                writeText = write,
            )
            val url = "http://a/1"
            val first = history.record(1L, SourceObservation(url, SourceEvent.PLAYED), nowMs = 1L)
            assertEquals(1, first.plays)
            assertFalse(file.exists())

            val second = history.record(1L, SourceObservation(url, SourceEvent.PLAYED), nowMs = 2L)
            assertEquals(2, second.plays)
            assertEquals(2, attempts)
            val reopened = SourceHistory.open(file, executor = directExecutor)
            assertEquals(2, reopened.stats(1L, url)?.plays)
        }
    }
}
