package com.iptvplayer.core.data.local

import androidx.room.Room
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Guide generations: only the active generation is readable, a failed build
 * never moves the pointer, and old generations are cleaned lazily.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpgGenerationTest {

    private lateinit var db: AppDatabase
    private var playlistId = 0L

    private fun program(
        title: String,
        start: Long,
        end: Long,
        channel: String = "ch1",
        generation: Long = 1,
    ) = EpgProgram(
        playlistId = playlistId,
        xmltvChannelId = channel,
        title = title,
        startUtc = start,
        endUtc = end,
        generation = generation,
    )

    private fun count(sql: String, vararg args: Any?): Int =
        db.openHelper.readableDatabase.query(sql, args).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

    private fun setActive(generation: Long) {
        db.openHelper.writableDatabase.execSQL(
            "INSERT OR REPLACE INTO epg_active_generation (playlistId, generation) VALUES (?, ?)",
            arrayOf(playlistId, generation),
        )
    }

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        playlistId = db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `every read filters by the active generation`() = runBlocking {
        db.epgDao().insertPrograms(
            listOf(
                program("Gen1 Now", 0, 1_000),
                program("Gen1 Next", 1_000, 2_000),
            ),
        )
        db.epgDao().insertProgramsRaw(
            listOf(
                program("Gen2 Now", 0, 1_000, generation = 2),
                program("Gen2 Later", 2_000, 3_000, generation = 2),
            ),
        )

        assertEquals(1L, db.epgDao().activeGeneration(playlistId))
        assertEquals("Gen1 Now", db.epgDao().currentProgram(playlistId, "ch1", 500)?.title)
        assertEquals(2, db.epgDao().programCount(playlistId))
        assertEquals(1, db.epgDao().epgChannelCount(playlistId, 1_500))
        assertEquals(listOf("ch1"), db.epgDao().distinctChannelIds(playlistId))
        assertEquals(
            listOf("Gen1 Now", "Gen1 Next"),
            db.epgDao().upcoming(playlistId, "ch1", 0, limit = 5).map { it.title },
        )
        assertEquals(
            listOf("Gen1 Now", "Gen1 Next"),
            db.epgDao().programsInWindow(playlistId, "ch1", 0, 2_000).map { it.title },
        )
        assertEquals(
            listOf("Gen1 Now", "Gen1 Next"),
            db.epgDao().allProgramsInWindow(playlistId, 0, 2_000).map { it.title },
        )
        assertEquals(1_000L, db.epgDao().nextBoundary(0))
        assertEquals(
            listOf("Gen1 Now"),
            db.epgDao().observeNowPlaying(500).first().map { it.title },
        )

        setActive(2)

        assertEquals("Gen2 Now", db.epgDao().currentProgram(playlistId, "ch1", 500)?.title)
        assertEquals(2, db.epgDao().programCount(playlistId))
        assertEquals(
            listOf("Gen2 Now", "Gen2 Later"),
            db.epgDao().allProgramsInWindow(playlistId, 0, 3_000).map { it.title },
        )
        assertNull(db.epgDao().currentProgram(playlistId, "ch1", 1_500))
    }

    @Test
    fun `a failed build leaves the active pointer and guide untouched`() = runBlocking {
        db.epgDao().insertPrograms(listOf(program("Old Guide", 0, 1_000)))
        val staging = EpgStaging(db)
        staging.clear(playlistId)
        staging.append(listOf(program("Partial", 0, 1_000)))
        // Invisible while it is being built.
        assertEquals("Old Guide", db.epgDao().currentProgram(playlistId, "ch1", 500)?.title)
        assertEquals(1L, db.epgDao().activeGeneration(playlistId))

        // Failed / cancelled sync discards the build generation.
        staging.clear(playlistId)

        assertEquals(1L, db.epgDao().activeGeneration(playlistId))
        assertEquals("Old Guide", db.epgDao().currentProgram(playlistId, "ch1", 500)?.title)
        assertEquals(1, count("SELECT COUNT(*) FROM epg_programs WHERE playlistId = ?", playlistId))
    }

    @Test
    fun `swap activates the new generation and retires the old one`() = runBlocking {
        db.epgDao().insertPrograms(listOf(program("Old Guide", 0, 1_000)))
        val staging = EpgStaging(db)
        staging.clear(playlistId)
        staging.append(listOf(program("New Guide", 0, 1_000)))

        staging.swap(playlistId, windowStart = 0, windowEnd = 5_000)

        val generation = db.epgDao().activeGeneration(playlistId)
        assertTrue("activation must advance the pointer", generation != null && generation > 1L)
        assertEquals("New Guide", db.epgDao().currentProgram(playlistId, "ch1", 500)?.title)
        assertEquals(1, count("SELECT COUNT(*) FROM epg_programs WHERE playlistId = ?", playlistId))
        assertEquals(
            generation,
            db.openHelper.readableDatabase
                .query("SELECT generation FROM epg_programs WHERE playlistId = ?", arrayOf(playlistId))
                .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null },
        )
    }

    @Test
    fun `clear lazily removes leftover inactive generations but keeps the active one`() = runBlocking {
        db.epgDao().insertPrograms(listOf(program("Active", 0, 1_000)))
        db.epgDao().insertProgramsRaw(listOf(program("Leftover", 0, 1_000, generation = 99)))

        // A leftover generation is invisible while it waits for cleanup.
        assertEquals("Active", db.epgDao().currentProgram(playlistId, "ch1", 500)?.title)
        assertEquals(1, db.epgDao().programCount(playlistId))

        EpgStaging(db).clear(playlistId)

        assertEquals(0, count("SELECT COUNT(*) FROM epg_programs WHERE generation = 99"))
        assertEquals(1, count("SELECT COUNT(*) FROM epg_programs WHERE playlistId = ?", playlistId))
        assertEquals("Active", db.epgDao().currentProgram(playlistId, "ch1", 500)?.title)
    }
}
