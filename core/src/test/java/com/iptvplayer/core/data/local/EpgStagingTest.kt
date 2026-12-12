package com.iptvplayer.core.data.local

import androidx.room.Room
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The guide swap: the stored guide survives a failed sync and is replaced only
 * when a sync finishes. Real Room, in memory, on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpgStagingTest {

    private lateinit var db: AppDatabase
    private var playlistId = 0L

    private fun program(title: String, start: Long, end: Long) = EpgProgram(
        playlistId = playlistId,
        xmltvChannelId = "one.news",
        title = title,
        startUtc = start,
        endUtc = end,
    )

    private fun titles(): List<String> =
        db.openHelper.readableDatabase
            .query("SELECT title FROM epg_programs ORDER BY startUtc")
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }

    private fun stagedRows(): Int =
        db.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM epg_staging")
            .use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        playlistId = db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        db.epgDao().insertPrograms(
            listOf(
                program("old-morning", 0, 1_000),
                program("old-afternoon", 2_000, 3_000),
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `a failed sync leaves the stored guide exactly as it was`() = runBlocking {
        val staging = EpgStaging(db)
        staging.clear(playlistId)
        staging.append(listOf(program("new-batch", 500, 600)))

        // The sync dies here: the importer discards the staged rows.
        staging.clear(playlistId)

        assertEquals(listOf("old-morning", "old-afternoon"), titles())
        assertEquals(0, stagedRows())
    }

    @Test
    fun `a finished sync replaces the window and keeps history outside it`() = runBlocking {
        // A programme kept for the history lives before the window.
        db.epgDao().insertPrograms(listOf(program("old-history", -10_000, -9_000)))
        val staging = EpgStaging(db)
        staging.clear(playlistId)
        staging.append(listOf(program("new-morning", 0, 1_000)))

        staging.swap(playlistId, windowStart = 0, windowEnd = 5_000)

        // The window is the new guide; the history row outside it survives.
        assertEquals(listOf("old-history", "new-morning"), titles())
        assertEquals(0, stagedRows())
    }

    @Test
    fun `an empty staging set leaves the guide alone`() = runBlocking {
        val staging = EpgStaging(db)
        staging.clear(playlistId)
        // No append: the parser produced nothing, so nothing must be swapped.
        assertEquals(listOf("old-morning", "old-afternoon"), titles())
    }
}
