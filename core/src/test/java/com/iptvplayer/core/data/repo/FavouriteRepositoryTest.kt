package com.iptvplayer.core.data.repo

import androidx.room.Room
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A live channel and a movie can share a uid. Runtime star operations must
 * address the kind too, or starring one silently deletes the other.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FavouriteRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var favourites: FavouriteRepository
    private var playlistId = 0L

    private fun stream(uid: String, kind: StreamKind) = Stream(
        playlistId = playlistId,
        kind = kind,
        uid = uid,
        name = "$kind $uid",
        streamUrl = "http://host/$kind/$uid",
    )

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        favourites = FavouriteRepository(db.favouriteDao())
        playlistId = db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.XTREAM, url = "http://host"),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `toggling a movie leaves the live favourite with the same uid`() = runBlocking {
        favourites.setFavourite(stream("7", StreamKind.LIVE), true)

        favourites.toggle(stream("7", StreamKind.MOVIE))

        val all = db.favouriteDao().all()
        assertEquals(2, all.size)
        assertTrue(all.any { it.kind == StreamKind.LIVE && it.uid == "7" })
        assertTrue(all.any { it.kind == StreamKind.MOVIE && it.uid == "7" })
    }

    @Test
    fun `toggling the live favourite does not delete the movie one`() = runBlocking {
        favourites.setFavourite(stream("7", StreamKind.LIVE), true)
        favourites.setFavourite(stream("7", StreamKind.MOVIE), true)

        favourites.toggle(stream("7", StreamKind.LIVE))

        val all = db.favouriteDao().all()
        assertEquals(1, all.size)
        assertEquals(StreamKind.MOVIE, all.single().kind)
    }

    @Test
    fun `removing a movie favourite keeps the live one`() = runBlocking {
        favourites.setFavourite(stream("7", StreamKind.LIVE), true)
        favourites.setFavourite(stream("7", StreamKind.MOVIE), true)

        favourites.setFavourite(stream("7", StreamKind.MOVIE), false)

        val all = db.favouriteDao().all()
        assertEquals(1, all.size)
        assertEquals(StreamKind.LIVE, all.single().kind)
    }

    @Test
    fun `kind-aware observe keeps the two rows apart`() = runBlocking {
        favourites.setFavourite(stream("7", StreamKind.LIVE), true)
        favourites.setFavourite(stream("7", StreamKind.MOVIE), true)

        assertEquals(setOf("7"), favourites.observeUids(playlistId, StreamKind.LIVE).first())
        assertEquals(setOf("7"), favourites.observeUids(playlistId, StreamKind.MOVIE).first())
    }
}
