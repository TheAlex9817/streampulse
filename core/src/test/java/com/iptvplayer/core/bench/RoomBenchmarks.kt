package com.iptvplayer.core.bench

import androidx.paging.PagingSource
import androidx.room.Room
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.local.EpgStaging
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Room/JVM benchmarks for the catalogue and our room queries that dominate
 * zapping and guide sync. Real SQLite through Robolectric, in memory, with
 * the same fixtures as a 20k-channel panel.
 *
 * Run with: `./gradlew :core:testDebugUnitTest --tests '*RoomBenchmarks*' -i`
 * Keep the fixtures fixed: changing them invalidates before/after history.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomBenchmarks {

    private fun database(): AppDatabase =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun seedPlaylist(db: AppDatabase): Long = runBlocking {
        db.playlistDao().insert(
            Playlist(name = "bench", type = PlaylistType.M3U, url = "http://127.0.0.1/list.m3u"),
        )
    }

    private fun streams(playlistId: Long, categoryIds: List<Long>, count: Int): List<Stream> =
        (0 until count).map { index ->
            val quality = when (index % 10) {
                0 -> "4K"
                1 -> "FHD"
                2, 3 -> "HD"
                else -> "SD"
            }
            Stream(
                playlistId = playlistId,
                categoryId = categoryIds[index % categoryIds.size],
                kind = StreamKind.LIVE,
                uid = "http://127.0.0.1:8080/live/user/pass/$index.ts",
                remoteId = index.toString(),
                name = "Channel $index $quality",
                streamUrl = "http://127.0.0.1:8080/live/user/pass/$index.ts",
                logoUrl = "http://127.0.0.1:8000/logo/$index.png",
                epgKey = "ch${index % 200}",
                channelNumber = index + 1,
                sortIndex = index,
            )
        }

    @Test
    fun `catalog and zapping benchmarks on 20k channels`() {
        val db = database()
        try {
            val playlistId = seedPlaylist(db)
            val seeded = runBlocking {
                val categoryIds = (0 until 40).map { index ->
                    db.catalogDao().insertCategory(
                        Category(
                            playlistId = playlistId,
                            name = "Group $index",
                            kind = StreamKind.LIVE,
                            sortIndex = index,
                        ),
                    )
                }
                val streams = streams(playlistId, categoryIds, 20_000)
                db.catalogDao().insertStreams(streams)
                assertEquals(20_000, db.catalogDao().streamsOfKind(StreamKind.LIVE).size)
                streams
            }
            val channels = runBlocking { db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE) }
            val middle = channels[10_000]

            Bench.measure("catalog streamsOfPlaylist 20k") {
                runBlocking { db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).size }
            }

            Bench.measure("catalog paging first page 20k") {
                runBlocking {
                    val page = db.catalogDao().pagingSource(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "",
                        qualitySort = false,
                        hideLocked = false,
                    ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 60, placeholdersEnabled = false))
                    val data = (page as PagingSource.LoadResult.Page).data.size
                    assertTrue(data > 0)
                    data
                }
            }

            Bench.measure("catalog paging quality 20k") {
                runBlocking {
                    val page = db.catalogDao().pagingSource(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "",
                        qualitySort = true,
                        hideLocked = false,
                    ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 60, placeholdersEnabled = false))
                    (page as PagingSource.LoadResult.Page).data.size
                }
            }

            Bench.measure("catalog paging search HD 20k") {
                runBlocking {
                    val page = db.catalogDao().pagingSource(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "HD",
                        qualitySort = false,
                        hideLocked = false,
                    ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 60, placeholdersEnabled = false))
                    (page as PagingSource.LoadResult.Page).data.size
                }
            }

            Bench.measure("zapping streamsOfPlaylist+scan 20k") {
                runBlocking {
                    db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
                        .firstOrNull { (it.manualNumber ?: it.channelNumber) == 19_999 }?.id
                }
            }

            Bench.measure("zapping findByNumber scan 20k") {
                channels.firstOrNull { (it.manualNumber ?: it.channelNumber) == 19_999 }?.id
            }

            Bench.measure("zapping next indexOfFirst 20k") {
                val index = channels.indexOfFirst { it.id == middle.id }
                channels[(index + 1 + channels.size) % channels.size].id
            }

            Bench.measure("zapping neighbours DAO 20k") {
                runBlocking {
                    val previous = db.catalogDao().previousStream(StreamKind.LIVE, playlistId, null, middle.sortIndex)
                    val next = db.catalogDao().nextStream(StreamKind.LIVE, playlistId, null, middle.sortIndex)
                    (previous?.id ?: 0L) to (next?.id ?: 0L)
                }
            }

            Bench.measure(
                name = "catalog import 20k streams",
                prepare = { runBlocking { db.catalogDao().deleteStreamsOfKind(playlistId, StreamKind.LIVE) } },
            ) {
                runBlocking { db.catalogDao().insertStreams(seeded) }
                20_000
            }
        } finally {
            db.close()
        }
    }

    private val programmeBase = 1_790_000_000_000L
    private val programmeStep = 30 * 60_000L
    private val channelCount = 200
    private val programmesPerChannel = 100
    private val programmeWindow = programmeStep * programmesPerChannel

    private fun programmes(playlistId: Long): List<EpgProgram> = buildList {
        for (index in 0 until channelCount * programmesPerChannel) {
            val channel = index % channelCount
            val slot = index / channelCount
            val start = programmeBase + slot * programmeStep
            add(
                EpgProgram(
                    playlistId = playlistId,
                    xmltvChannelId = "ch$channel",
                    title = if (index % 7 == 0) "News $index" else "Programme $index",
                    description = "A synthetic description for benchmark $index",
                    startUtc = start,
                    endUtc = start + programmeStep,
                ),
            )
        }
    }

    @Test
    fun `epg benchmarks on 20k programmes`() {
        val db = database()
        try {
            val playlistId = seedPlaylist(db)
            val seeded = programmes(playlistId)
            runBlocking {
                db.epgDao().insertPrograms(seeded)
                assertEquals(20_000, db.epgDao().programCount(playlistId))
            }

            val now = programmeBase + 10 * 60_000L
            val windowStart = programmeBase
            val windowEnd = programmeBase + programmeWindow

            Bench.measure("epg observeNowPlaying 20k") {
                runBlocking { db.epgDao().observeNowPlaying(now).first().size }
            }

            Bench.measure("epg upcoming nowNext 20k") {
                runBlocking { db.epgDao().upcoming(playlistId, "ch0", now, limit = 3).size }
            }

            Bench.measure("epg currentProgram 20k") {
                runBlocking { db.epgDao().currentProgram(playlistId, "ch199", now)?.title }
            }

            val staging = EpgStaging(db)
            val batches = seeded.chunked(1_000)
            Bench.measure(
                name = "epg import 20k append+swap",
                runs = 5,
                warmup = 1,
            ) {
                runBlocking {
                    staging.clear(playlistId)
                    batches.forEach { staging.append(it) }
                    staging.swap(playlistId, windowStart, windowEnd)
                    db.epgDao().programCount(playlistId)
                }
            }
        } finally {
            db.close()
        }
    }
}
