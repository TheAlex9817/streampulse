package com.iptvplayer.core.playback

import android.os.Looper
import androidx.room.Room
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.SeriesRepository
import com.iptvplayer.core.data.repo.SettingsActiveProfile
import com.iptvplayer.core.data.repo.StreamSourceRepository
import com.iptvplayer.core.data.repo.StreamStatsRepository
import com.iptvplayer.core.data.repo.WatchHistoryRepository
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Tune ordering under a query executor that runs one query at a time, so the
 * order in which concurrent lookups resume is their submission order instead
 * of thread scheduling.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RapidTuneTest {

    private lateinit var stack: TestStack
    private lateinit var ordered: OrderedSession
    private lateinit var channels: List<Stream>

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        stack.settings.setTimeshiftEnabled(false)
        ordered = OrderedSession(stack)
        val playlistId = ordered.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        ordered.db.catalogDao().insertStreams(
            (1..3).map { index ->
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "live:$index",
                    name = "Channel $index",
                    streamUrl = "http://127.0.0.1:1/$index.ts",
                    sortIndex = index,
                )
            },
        )
        channels = ordered.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
    }

    @After
    fun tearDown() {
        ordered.close()
        stack.close()
    }

    @Test
    fun `an older startStream lookup that resumes later cannot override the newer channel`() {
        val session = ordered.session
        session.startStream(channels[0].id)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == channels[0].id &&
                    session.player.value != null &&
                    session.channelList.value.size == 3
            },
        )

        val start = 1_700_000_000_000L
        // The catch-up tune reads the playlist after its channel row, so on the
        // single query thread it resumes after the plain tune issued later.
        session.startStream(
            channels[1].id,
            catchupStartUtc = start,
            catchupEndUtc = start + 1_800_000L,
        )
        session.startStream(channels[2].id)

        ordered.settle()

        assertEquals(channels[2].id, session.stream.value?.id)
    }

    private class OrderedSession(private val stack: TestStack) {
        private val queryThread: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "rapid-tune-query").apply { isDaemon = true }
        }
        val db: AppDatabase = Room.inMemoryDatabaseBuilder(stack.context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(queryThread)
            .build()
        val session = PlaybackSessionController(
            context = stack.context,
            playerFactory = stack.playerFactory,
            settings = stack.settings,
            catalog = CatalogRepository(db),
            epg = EpgRepository(db, stack.epgImporter),
            series = SeriesRepository(db, stack.xtream),
            playlists = PlaylistRepository(db, stack.importer),
            recording = stack.recording,
            pipController = stack.pip,
            history = WatchHistoryRepository(
                db.watchHistoryDao(),
                SettingsActiveProfile(stack.settings, stack.profiles),
            ),
            streamSources = StreamSourceRepository(db),
            streamStats = StreamStatsRepository(db),
            accountRefresher = stack.accountRefresher,
        )

        /** Runs the session and its query thread until they stay quiet. */
        fun settle(timeoutMs: Long = 3_000) {
            val looper = Shadows.shadowOf(Looper.getMainLooper())
            val deadline = System.currentTimeMillis() + timeoutMs
            var stable = 0
            var last = session.stream.value?.id
            while (stable < 4 && System.currentTimeMillis() < deadline) {
                looper.idle()
                // The single thread runs queued queries in order, so this
                // barrier completes only after everything submitted so far.
                val barrier = CountDownLatch(1)
                queryThread.execute { barrier.countDown() }
                barrier.await(2, TimeUnit.SECONDS)
                Thread.sleep(10)
                val current = session.stream.value?.id
                if (current == last) {
                    stable++
                } else {
                    stable = 0
                    last = current
                }
            }
        }

        fun close() {
            val stop = session.stopTracked()
            awaitCondition(timeoutMs = 5_000) { stop.isCompleted }
            session.cancelScopeForTest()
            db.close()
            queryThread.shutdown()
        }
    }
}
