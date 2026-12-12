package com.iptvplayer.core.data.local

import androidx.room.Room
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The harness the importer and the guide needed: a real Room database, in
 * memory, on the JVM. Without it every DAO and migration path was untested.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseHarnessTest {

    private fun database(): AppDatabase =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    @Test
    fun `a programme survives a write and a read`() = runBlocking {
        val db = database()
        try {
            // The guide references the playlist (foreign key, enforced by Room),
            // so the row has to exist first.
            val playlistId = db.playlistDao().insert(
                Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
            )
            db.epgDao().insertPrograms(
                listOf(
                    EpgProgram(
                        playlistId = playlistId,
                        xmltvChannelId = "one.news",
                        title = "News",
                        startUtc = 0,
                        endUtc = 1_000,
                    ),
                ),
            )
            assertEquals(1, db.epgDao().programCount(playlistId))
            assertEquals("News", db.epgDao().currentProgram(playlistId, "one.news", 500)?.title)
        } finally {
            db.close()
        }
    }
}
