package com.iptvplayer.core.data.remote

import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Parsing of the VOD and series endpoints.
 *
 * Every fixture is a shape real panels send: object-keyed episodes, the same
 * objects wrapped in an array, base64 titles, numeric fields delivered as
 * strings. That is exactly where a strict deserialiser breaks.
 */
class XtreamClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: XtreamClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        // In a test both roles share one client: the timeout difference is the
        // only thing that separates them in production.
        val http = OkHttpClient()
        client = XtreamClient(http, http)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val endpoint: XtreamEndpoint
        get() = XtreamEndpoint(
            baseUrl = server.url("/").toString().trimEnd('/'),
            username = "user",
            password = "pass",
        )

    private fun enqueue(body: String) {
        server.enqueue(MockResponse().setBody(body))
    }

    // ------------------------------------------------------------------ streams

    @Test
    fun `a large catalogue is streamed over http and parsed`() = runTest {
        val rows = buildString {
            append('[')
            for (index in 1..15_000) {
                if (index > 1) append(',')
                append("{\"stream_id\":$index,\"name\":\"Channel $index\"}")
            }
            append(']')
        }
        enqueue(rows)

        val streams = client.streams(endpoint, StreamKind.LIVE)

        assertEquals(15_000, streams.size)
        assertEquals("Channel 15000", streams.last().name)
    }

    @Test
    fun `an error object instead of an array is a failure, not an empty catalogue`() = runTest {
        // Treating it as empty would make the importer delete every stored stream.
        enqueue("""{"user_info":{"auth":0}}""")
        try {
            client.streams(endpoint, StreamKind.LIVE)
            throw AssertionError("an object is not a stream list")
        } catch (expected: XtreamException) {
            assertTrue(expected.message.orEmpty().contains("unexpected stream list"))
        }
    }

    // -------------------------------------------------------------- seriesInfo

    @Test
    fun `seriesInfo parses the season-keyed shape and sorts the episodes`() = runTest {
        enqueue(
            """
            {
              "seasons": [ { "season_number": 1, "name": "Season 1" } ],
              "info": { "name": "Show" },
              "episodes": {
                "2": [
                  { "id": "7003", "episode_num": 2, "title": "Finale" },
                  { "id": "7004", "episode_num": "4" }
                ],
                "1": [
                  { "id": "7001", "episode_num": 1, "title": "Pilot",
                    "info": { "duration": "00:42:30" } },
                  { "id": "7002", "episode_num": "2", "title": "SGlkZGVuIFRocmVhdA==",
                    "container_extension": "mkv",
                    "info": { "duration": "00:45:00", "plot": "Plot two", "movie_image": "http://img/2.jpg" } },
                  { "episode_num": 3, "title": "Orphan" }
                ]
              }
            }
            """.trimIndent(),
        )

        val episodes = client.seriesInfo(endpoint, "12")

        // The entry without an id is dropped, and the rest is sorted by season
        // then episode even though the panel wrote season 2 first.
        assertEquals(listOf("7001", "7002", "7003", "7004"), episodes.map { it.id })
        assertEquals(listOf(1, 1, 2, 2), episodes.map { it.season })

        val pilot = episodes[0]
        assertEquals(1, pilot.episodeNumber)
        assertEquals("Pilot", pilot.title)
        // No container_extension: the panel default applies.
        assertEquals("mp4", pilot.containerExtension)
        assertEquals(2550, pilot.durationSeconds)
        assertNull(pilot.plot)
        assertNull(pilot.iconUrl)

        val second = episodes[1]
        assertEquals(2, second.episodeNumber)
        // Base64 titles arrive encoded on most panels.
        assertEquals("Hidden Threat", second.title)
        assertEquals("mkv", second.containerExtension)
        assertEquals(2700, second.durationSeconds)
        assertEquals("Plot two", second.plot)
        assertEquals("http://img/2.jpg", second.iconUrl)

        // Neither episode carries a season field: the JSON key decides.
        assertEquals(2, episodes[2].season)
        assertEquals("Finale", episodes[2].title)
        // No title at all: the episode number keeps the row readable.
        assertEquals("Episode 4", episodes[3].title)

        assertEquals(
            "/player_api.php?username=user&password=pass&action=get_series_info&series_id=12",
            server.takeRequest().path,
        )
    }

    @Test
    fun `seriesInfo accepts the season objects wrapped in an array`() = runTest {
        enqueue(
            """
            {
              "episodes": [
                { "1": [ { "id": "9001", "episode_num": 1, "title": "Nested" } ] },
                { "2": [ { "id": "9002", "episode_num": "3", "title": "Later" } ] }
              ]
            }
            """.trimIndent(),
        )

        val episodes = client.seriesInfo(endpoint, "12")

        assertEquals(listOf(1 to 1, 2 to 3), episodes.map { it.season to it.episodeNumber })
        assertEquals("Nested", episodes[0].title)
        assertEquals("mp4", episodes[1].containerExtension)
    }

    @Test
    fun `seriesInfo returns an empty list when there is no episode tree`() = runTest {
        enqueue("""{ "seasons": [], "info": { "name": "Show" }, "episodes": [] }""")
        assertTrue(client.seriesInfo(endpoint, "12").isEmpty())

        // Some panels put a string where the object is expected.
        enqueue("""{ "episodes": "none" }""")
        assertTrue(client.seriesInfo(endpoint, "12").isEmpty())
    }

    // ----------------------------------------------------------------- streams

    @Test
    fun `streams parses the vod listing`() = runTest {
        enqueue(
            """
            [
              { "num": 1, "name": "Movie One", "stream_type": "movie", "stream_id": 55,
                "stream_icon": "http://img/55.jpg", "category_id": "3", "container_extension": "mp4" },
              { "name": "Movie Two", "vod_id": "56", "stream_icon": "http://img/56.jpg" }
            ]
            """.trimIndent(),
        )

        val movies = client.streams(endpoint, StreamKind.MOVIE)

        assertEquals(2, movies.size)
        assertEquals("55", movies[0].id)
        assertEquals("Movie One", movies[0].name)
        assertEquals(StreamKind.MOVIE, movies[0].kind)
        assertEquals("http://img/55.jpg", movies[0].iconUrl)
        assertEquals("3", movies[0].categoryId)
        assertEquals("mp4", movies[0].containerExtension)
        // Old panels only publish vod_id.
        assertEquals("56", movies[1].id)
        assertEquals("http://img/56.jpg", movies[1].iconUrl)
        assertEquals(
            "/player_api.php?username=user&password=pass&action=get_vod_streams",
            server.takeRequest().path,
        )
    }

    @Test
    fun `streams parses the series listing`() = runTest {
        enqueue(
            """
            [
              { "num": 1, "name": "Show One", "series_id": "77",
                "cover": "http://img/77.jpg", "category_id": "5" }
            ]
            """.trimIndent(),
        )

        val series = client.streams(endpoint, StreamKind.SERIES)

        assertEquals(1, series.size)
        assertEquals("77", series.single().id)
        assertEquals("Show One", series.single().name)
        assertEquals(StreamKind.SERIES, series.single().kind)
        assertEquals("http://img/77.jpg", series.single().iconUrl)
        assertEquals("5", series.single().categoryId)
        assertEquals(
            "/player_api.php?username=user&password=pass&action=get_series",
            server.takeRequest().path,
        )
    }

    @Test
    fun `streams refuses a non-array answer instead of reporting zero channels`() = runTest {
        // A panel that answers with an error object must not look like an
        // empty catalogue: the importer would delete every stored channel.
        enqueue("""{ "user_info": { "auth": 0 }, "error": "blocked" }""")

        val failure = runCatching { client.streams(endpoint, StreamKind.LIVE) }.exceptionOrNull()

        assertTrue(failure is XtreamException)
    }

    @Test
    fun `streams keeps the empty array meaning the provider has no channels`() = runTest {
        enqueue("[]")

        assertTrue(client.streams(endpoint, StreamKind.LIVE).isEmpty())
    }
}
