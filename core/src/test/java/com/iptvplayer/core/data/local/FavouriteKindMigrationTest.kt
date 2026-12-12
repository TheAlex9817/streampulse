package com.iptvplayer.core.data.local

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A live channel and a movie may share a uid; the star of the second must not
 * be swallowed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FavouriteKindMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private val database by lazy {
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `27 to 28 rebuilds the unique key and validates the schema`() {
        helper.createDatabase(DB_NAME, 27).close()

        helper.runMigrationsAndValidate(DB_NAME, 28, true, AppDatabase.MIGRATION_27_28).use { db ->
            db.query("PRAGMA index_list(favourites)").use { cursor ->
                val names = buildList {
                    while (cursor.moveToNext()) add(cursor.getString(1))
                }
                assertEquals(true, names.contains("index_favourites_playlistId_uid_kind"))
            }
        }
    }

    @Test
    fun `the same uid can be a favourite of two kinds`() = runBlocking {
        val playlistId = database.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.XTREAM, url = "http://host"),
        )
        database.favouriteDao().insert(Favourite(playlistId = playlistId, uid = "1", kind = StreamKind.LIVE))
        database.favouriteDao().insert(Favourite(playlistId = playlistId, uid = "1", kind = StreamKind.MOVIE))

        assertEquals(2, database.favouriteDao().all().size)
    }

    private companion object {
        const val DB_NAME = "favourites-migration"
    }
}
