package com.iptvplayer.feature.live

import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import com.iptvplayer.testsupport.concealCategoriesForTest
import java.time.Duration
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The personalised Live home is fed only by permitted channels of the active
 * profile and keeps the existing Live screen when it has nothing to show.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveHomeTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var stack: TestStack
    private val scopes = mutableListOf<CoroutineScope>()

    @Before
    fun setUp() {
        stack = TestStack()
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        stack.close()
    }

    private fun channel(
        id: Long,
        name: String = "Channel $id",
        playlistId: Long = 1L,
        categoryId: Long? = null,
        epgKey: String? = "ch$id",
        hidden: Boolean = false,
        uid: String = "live:$id",
    ) = Stream(
        id = id,
        playlistId = playlistId,
        categoryId = categoryId,
        kind = StreamKind.LIVE,
        uid = uid,
        name = name,
        streamUrl = "http://example.invalid/live/$id.ts",
        epgKey = epgKey,
        hidden = hidden,
        channelNumber = id.toInt(),
    )

    private fun programme(
        playlistId: Long = 1L,
        key: String,
        title: String,
        start: Long,
        end: Long = start + 30 * 60_000L,
    ) = EpgProgram(
        playlistId = playlistId,
        xmltvChannelId = key,
        title = title,
        startUtc = start,
        endUtc = end,
    )

    private fun collectHome(viewModel: LiveTvViewModel) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        scope.launch { viewModel.home.collect {} }
    }

    private fun collectChannelCount(viewModel: LiveTvViewModel) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        scope.launch { viewModel.channelCount.collect {} }
    }

    private fun collectPreviewGuard(viewModel: LiveTvViewModel) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        scope.launch { viewModel.previewGuard.collect {} }
    }

    private fun viewModel() = LiveTvViewModel(
        catalog = stack.catalog,
        playlists = stack.playlists,
        epg = stack.epg,
        favourites = stack.favourites,
        streamSources = stack.streamSources,
        streamStats = stack.streamStats,
        parentalGate = stack.parentalGate,
        tvHome = stack.tvHome,
        settings = stack.settings,
        catalogDao = stack.catalogDao,
        playerFactory = stack.playerFactory,
        playbackSession = stack.playbackSession,
    )

    @Test
    fun `home policy removes hidden and locked channels and respects the unlock state`() {
        val hidden = channel(1, hidden = true)
        val locked = channel(2, categoryId = 9L)
        val allowed = channel(3)
        val lockedCategories = setOf(9L)

        assertEquals(
            listOf(3L),
            LiveHomePolicy.permitted(
                listOf(hidden, locked, allowed),
                lockedCategories,
                hasPin = true,
                categoriesUnlocked = false,
            ).map { it.id },
        )
        assertEquals(
            listOf(2L, 3L),
            LiveHomePolicy.permitted(
                listOf(hidden, locked, allowed),
                lockedCategories,
                hasPin = true,
                categoriesUnlocked = true,
            ).map { it.id },
        )
        // Hidden is a user choice and stays out even without a parental PIN.
        assertEquals(
            listOf(2L, 3L),
            LiveHomePolicy.permitted(
                listOf(hidden, locked, allowed),
                lockedCategories,
                hasPin = false,
                categoriesUnlocked = false,
            ).map { it.id },
        )
    }

    @Test
    fun `upcoming home programmes are future only inside the window sorted and capped`() {
        val now = 1_000_000L
        val a = channel(1, "Alpha")
        val b = channel(2, "Beta")
        val c = channel(3, "Gamma")
        val d = channel(4, "Delta")
        val e = channel(5, "Epsilon")
        val programs = mapOf(
            a.id to listOf(
                programme(key = "ch1", title = "On now", start = now - 60_000L, end = now + 60_000L),
                programme(key = "ch1", title = "Alpha next", start = now + 2_000L),
                programme(key = "ch1", title = "Too far", start = now + 10_000L),
            ),
            b.id to listOf(programme(key = "ch2", title = "Beta next", start = now + 1_000L)),
            c.id to listOf(programme(key = "ch3", title = "Gamma next", start = now + 500L)),
            d.id to listOf(programme(key = "ch4", title = "Delta next", start = now + 600L)),
            e.id to listOf(programme(key = "ch5", title = "Epsilon next", start = now + 100L)),
        )

        val upcoming = LiveHomePolicy.upcoming(
            channels = listOf(a, b, c, d, e),
            programs = programs,
            nowUtc = now,
            windowMs = 8_000L,
            limit = 10,
        )

        // Only the first four relevant channels are queried and the earliest come first.
        assertEquals(
            listOf("Gamma next", "Delta next", "Beta next", "Alpha next"),
            upcoming.map { it.program.title },
        )
        assertTrue(upcoming.all { it.program.startUtc > now && it.program.startUtc < now + 8_000L })

        val capped = LiveHomePolicy.upcoming(
            channels = listOf(a, b),
            programs = programs,
            nowUtc = now,
            windowMs = 8_000L,
            limit = 1,
        )
        assertEquals(listOf("Beta next"), capped.map { it.program.title })
    }

    @Test
    fun `upcoming excludes programmes starting exactly at now or exactly at the window end`() {
        val now = 1_000_000L
        val window = 8_000L
        val alpha = channel(1, "Alpha")
        val programs = mapOf(
            alpha.id to listOf(
                programme(key = "ch1", title = "Started exactly now", start = now, end = now + 60_000L),
                programme(key = "ch1", title = "Finished exactly now", start = now - 60_000L, end = now),
                programme(key = "ch1", title = "Starts exactly at the window end", start = now + window),
                programme(key = "ch1", title = "Just after now", start = now + 1L),
                programme(key = "ch1", title = "Just inside the window", start = now + window - 1L),
            ),
        )

        val upcoming = LiveHomePolicy.upcoming(
            channels = listOf(alpha),
            programs = programs,
            nowUtc = now,
            windowMs = window,
        )

        // The start must be strictly after now and strictly before the window end.
        assertEquals(
            listOf("Just after now", "Just inside the window"),
            upcoming.map { it.program.title },
        )
    }

    @Test
    fun `live home offers permitted favourites resume and relevant upcoming epg`() = runBlocking {
        val now = System.currentTimeMillis()
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        val lockedCategoryId = stack.db.catalogDao().insertCategory(
            Category(playlistId = playlistId, name = "Adults", kind = StreamKind.LIVE, locked = true),
        )
        val resume = channel(10, "Resume One", playlistId = playlistId, epgKey = "resume")
        val favourite = channel(11, "Favourite Two", playlistId = playlistId, epgKey = "fav")
        val locked = channel(12, "Locked Three", playlistId = playlistId, categoryId = lockedCategoryId, epgKey = "locked")
        val hidden = channel(13, "Hidden Four", playlistId = playlistId, epgKey = "hidden", hidden = true)
        val other = channel(14, "Other Five", playlistId = playlistId, epgKey = "other")
        stack.db.catalogDao().insertStreams(listOf(resume, favourite, locked, hidden, other))
        val inserted = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).associateBy { it.uid }
        val resumeStream = inserted.getValue(resume.uid)
        val favouriteStream = inserted.getValue(favourite.uid)
        val lockedStream = inserted.getValue(locked.uid)
        val hiddenStream = inserted.getValue(hidden.uid)

        stack.db.favouriteDao().insert(
            Favourite(playlistId = playlistId, uid = favouriteStream.uid, kind = StreamKind.LIVE),
        )
        stack.db.favouriteDao().insert(
            Favourite(playlistId = playlistId, uid = lockedStream.uid, kind = StreamKind.LIVE),
        )
        stack.db.favouriteDao().insert(
            Favourite(playlistId = playlistId, uid = hiddenStream.uid, kind = StreamKind.LIVE),
        )
        stack.db.epgDao().insertPrograms(
            listOf(
                programme(playlistId, "resume", "Resume Next", now + 60_000L),
                programme(playlistId, "fav", "Favourite Next", now + 30_000L),
                programme(playlistId, "locked", "Locked Next", now + 10_000L),
                programme(playlistId, "other", "Other Next", now + 20_000L),
                programme(playlistId, "fav", "Too far", now + 5 * 60 * 60_000L),
            ),
        )
        stack.settings.setResumeLastChannel(true)
        stack.settings.setLastChannel(resumeStream.id)
        stack.settings.setActiveProfile(42L)
        stack.settings.setParentalPin("1234")

        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(
                "home did not load",
                awaitCondition {
                    val state = viewModel.home.value
                    state.profileId == 42L &&
                        state.resume?.id == resumeStream.id &&
                        state.favourites.map { it.id } == listOf(favouriteStream.id)
                },
            )
            val state = viewModel.home.value
            assertEquals(42L, state.profileId)
            assertEquals(
                listOf("Favourite Next", "Resume Next"),
                state.upcoming.map { it.program.title },
            )
            assertEquals(
                listOf(favouriteStream.id, resumeStream.id),
                state.upcoming.map { it.channel.id },
            )
            assertFalse(state.isEmpty)

            assertTrue("unlock did not refresh home", viewModel.unlockCategories("1234"))
            assertTrue(
                "unlocked favourite should appear",
                awaitCondition {
                    viewModel.home.value.favourites.map { it.id }.contains(lockedStream.id)
                },
            )
            assertFalse(
                "hidden channel must never be in home",
                viewModel.home.value.favourites.any { it.id == hiddenStream.id },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `relocking while the next home load is suspended clears protected content immediately`() = runBlocking {
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        val lockedCategoryId = stack.db.catalogDao().insertCategory(
            Category(playlistId = playlistId, name = "Adults", kind = StreamKind.LIVE, locked = true),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                channel(21, "Protected", playlistId = playlistId, categoryId = lockedCategoryId, uid = "protected"),
            ),
        )
        val protectedStream = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).single()
        stack.db.favouriteDao().insert(
            Favourite(playlistId = playlistId, uid = protectedStream.uid, kind = StreamKind.LIVE),
        )
        stack.settings.setParentalPin("1234")

        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            collectPreviewGuard(viewModel)
            assertTrue(viewModel.unlockCategories("1234"))
            assertTrue(
                "unlocked channel should reach home",
                awaitCondition { viewModel.home.value.favourites.any { it.id == protectedStream.id } },
            )
            assertTrue(awaitCondition { viewModel.previewGuard.value.canPreview(protectedStream) })

            // The next load is held open while the parental session locks again:
            // the old home must not survive until that load finishes.
            stack.loadGate.close()
            stack.parentalGate.concealCategoriesForTest()

            assertTrue(
                "protected content must disappear before the reload completes",
                awaitCondition { viewModel.home.value.favourites.none { it.id == protectedStream.id } },
            )
            assertTrue(
                "protected channel must stop being previewable",
                awaitCondition { !viewModel.previewGuard.value.canPreview(protectedStream) },
            )

            stack.loadGate.open()
            assertTrue(
                "reloaded home must stay free of the protected channel",
                awaitCondition { viewModel.home.value.favourites.none { it.id == protectedStream.id } },
            )
        } finally {
            stack.loadGate.open()
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `existing live channel count still hides hidden and parental locked channels until unlocked`() = runBlocking {
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        val lockedCategoryId = stack.db.catalogDao().insertCategory(
            Category(playlistId = playlistId, name = "Adults", kind = StreamKind.LIVE, locked = true),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                channel(1, "Open", playlistId = playlistId, uid = "open"),
                channel(2, "Locked", playlistId = playlistId, categoryId = lockedCategoryId, uid = "locked"),
                channel(3, "Hidden", playlistId = playlistId, uid = "hidden", hidden = true),
            ),
        )
        stack.settings.setParentalPin("1234")
        val viewModel = viewModel()
        try {
            collectChannelCount(viewModel)
            assertTrue(awaitCondition { viewModel.channelCount.value == 1 })

            assertTrue(viewModel.unlockCategories("1234"))
            assertTrue(awaitCondition { viewModel.channelCount.value == 2 })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `quality sort re-sorts the list without requerying the channel count`() = runBlocking {
        // This probe needs SQL counters, which the shared stack does not install.
        stack.close()
        stack = TestStack(countQueries = true)
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        val comedy = stack.db.catalogDao().insertCategory(
            Category(playlistId = playlistId, name = "Comedy", kind = StreamKind.LIVE),
        )
        val drama = stack.db.catalogDao().insertCategory(
            Category(playlistId = playlistId, name = "Drama", kind = StreamKind.LIVE),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                channel(1, "One", playlistId = playlistId, categoryId = comedy, uid = "one"),
                channel(2, "Two", playlistId = playlistId, categoryId = comedy, uid = "two"),
                channel(3, "Three", playlistId = playlistId, categoryId = drama, uid = "three"),
            ),
        )
        // A PIN keeps the initial hideLocked state stable, so the baseline is one count.
        stack.settings.setParentalPin("1234")
        val viewModel = viewModel()
        try {
            collectChannelCount(viewModel)
            assertTrue(awaitCondition { viewModel.channelCount.value == 3 })
            val baseline = stack.queryCounts.channelCounts.get()

            // Quality sort only reorders the list; it is not a count parameter.
            viewModel.toggleQualitySort()
            assertTrue(viewModel.filters.value.sortByQuality)

            // A real count parameter still updates the count.
            viewModel.selectCategory(comedy)
            assertTrue(awaitCondition { viewModel.channelCount.value == 2 })
            assertEquals(
                "the quality sort must not run the count query; only the category change does",
                baseline + 1,
                stack.queryCounts.channelCounts.get(),
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `preview guard wires main playback and provider caps without double counting the main connection`() {
        val playlistId = runBlocking {
            stack.db.playlistDao().insert(
                Playlist(
                    name = "p",
                    type = PlaylistType.M3U,
                    url = "http://host/list.m3u",
                    accountMaxConnections = 2,
                    accountActiveConnections = 1,
                ),
            )
        }
        runBlocking {
            stack.db.catalogDao().insertStreams(
                listOf(channel(1, "Main One", playlistId = playlistId, uid = "main")),
            )
        }
        val stream = runBlocking {
            stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).single()
        }
        val viewModel = viewModel()
        var existing: com.iptvplayer.core.player.IptvPlayer? = null
        try {
            collectPreviewGuard(viewModel)
            assertTrue(
                "guard did not load playlist usage",
                awaitCondition {
                    val guard = viewModel.previewGuard.value
                    !guard.mainPlaybackActive &&
                        guard.usage(playlistId).maxConnections == 2 &&
                        guard.usage(playlistId).activeConnections == 1
                },
            )
            assertTrue(viewModel.previewGuard.value.canPreview(stream))

            // Provider capacity loss stops the preview permission.
            runBlocking {
                stack.db.playlistDao().setAccountSnapshot(
                    id = playlistId,
                    status = null,
                    expiresAt = null,
                    maxConnections = 2,
                    activeConnections = 2,
                    trial = false,
                    checkedAt = 0L,
                )
            }
            assertTrue(
                awaitCondition { viewModel.previewGuard.value.usage(playlistId).activeConnections == 2 },
            )
            assertFalse(viewModel.previewGuard.value.canPreview(stream))

            // Usage unavailable falls back instead of failing closed for an unknown count.
            runBlocking {
                stack.db.playlistDao().setAccountSnapshot(
                    id = playlistId,
                    status = null,
                    expiresAt = null,
                    maxConnections = 2,
                    activeConnections = null,
                    trial = false,
                    checkedAt = 0L,
                )
            }
            assertTrue(
                awaitCondition { viewModel.previewGuard.value.usage(playlistId).activeConnections == null },
            )
            assertTrue(viewModel.previewGuard.value.canPreview(stream))

            // A real PlaybackSessionController main activation blocks the preview
            // even when the provider cap still has room, and the same main
            // connection is counted once, not twice.
            runBlocking {
                stack.db.playlistDao().setAccountSnapshot(
                    id = playlistId,
                    status = null,
                    expiresAt = null,
                    maxConnections = 2,
                    activeConnections = 1,
                    trial = false,
                    checkedAt = 0L,
                )
            }
            assertTrue(
                awaitCondition { viewModel.previewGuard.value.usage(playlistId).activeConnections == 1 },
            )
            val mainPlayer = runBlocking { stack.playerFactory.create(enableCast = false, timeshift = false) }
            existing = mainPlayer
            stack.playbackSession.adopt(stream, mainPlayer)
            assertTrue(
                "main playback was not observed by the preview guard",
                awaitCondition {
                    val guard = viewModel.previewGuard.value
                    guard.mainPlaybackActive && guard.mainPlaylistId == playlistId
                },
            )
            assertEquals(
                "provider-reported main connection must not be counted twice",
                1,
                viewModel.previewGuard.value.connectionsInUse(playlistId),
            )
            assertFalse(
                "active main playback must block preview even with provider room",
                viewModel.previewGuard.value.canPreview(stream),
            )
            assertEquals(1L, stack.playbackSession.nowPlaying.value?.streamId)
        } finally {
            stack.playbackSession.stop()
            existing?.release()
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `preview guard follows permission changes and unlock state`() {
        val playlistId = runBlocking {
            stack.db.playlistDao().insert(
                Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
            )
        }
        val (lockedCategoryId, normalCategoryId) = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "Adults", kind = StreamKind.LIVE, locked = true),
            ) to stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "News", kind = StreamKind.LIVE),
            )
        }
        runBlocking {
            stack.db.catalogDao().insertStreams(
                listOf(
                    channel(1, "Locked", playlistId = playlistId, categoryId = lockedCategoryId, uid = "locked"),
                    channel(2, "News", playlistId = playlistId, categoryId = normalCategoryId, uid = "news"),
                ),
            )
            stack.settings.setParentalPin("1234")
        }
        val streams = runBlocking {
            stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).associateBy { it.uid }
        }
        val lockedStream = streams.getValue("locked")
        val newsStream = streams.getValue("news")
        val viewModel = viewModel()
        try {
            collectPreviewGuard(viewModel)
            assertTrue(
                awaitCondition {
                    val guard = viewModel.previewGuard.value
                    guard.hasPin && lockedCategoryId in guard.lockedCategoryIds &&
                        !guard.canPreview(lockedStream) && guard.canPreview(newsStream)
                },
            )

            runBlocking { stack.catalog.setCategoryLocked(normalCategoryId, true) }
            assertTrue(
                awaitCondition {
                    val guard = viewModel.previewGuard.value
                    normalCategoryId in guard.lockedCategoryIds && !guard.canPreview(newsStream)
                },
            )

            assertTrue(runBlocking { viewModel.unlockCategories("1234") })
            assertTrue(
                awaitCondition {
                    val guard = viewModel.previewGuard.value
                    guard.categoriesUnlocked && guard.canPreview(lockedStream) &&
                        guard.canPreview(newsStream)
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `live home preview is opt in and disabled by default`() {
        val viewModel = viewModel()
        try {
            assertFalse(viewModel.previewEnabled.value)
            viewModel.togglePreview()
            assertTrue(viewModel.previewEnabled.value)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `live home row shows personalised cards and opens the clicked channel`() {
        val opened = Collections.synchronizedList(mutableListOf<Long>())
        val resume = channel(1, "News One").copy(id = 1L)
        val favourite = channel(2, "Sport Two").copy(id = 2L)
        val upcomingChannel = channel(3, "Cinema Three").copy(id = 3L)
        val start = 1_900_000_000_000L
        val home = LiveHomeState(
            profileId = 7L,
            resume = resume,
            favourites = listOf(favourite),
            upcoming = listOf(
                LiveHomeUpcoming(
                    upcomingChannel,
                    programme(key = "ch3", title = "Late Film", start = start),
                ),
            ),
        )
        compose.setContent {
            IptvTheme(isTv = true) {
                LiveHomeRow(home = home, onOpen = { opened += it.id })
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Live home").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsDisplayed()
        compose.onNodeWithText("Favourite").assertIsDisplayed()
        compose.onNodeWithText("Late Film").assertIsDisplayed()

        compose.onNodeWithText("News One").performClick()
        compose.onNodeWithText("Late Film").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1L, 3L), opened.toList())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `empty live home renders nothing so the existing live screen stays untouched`() {
        compose.setContent {
            IptvTheme(isTv = true) {
                LiveHomeRow(home = LiveHomeState(), onOpen = {})
            }
        }
        compose.waitForIdle()
        assertTrue(compose.onNodeWithText("Live home").let { runCatching { it.fetchSemanticsNode() }.isFailure })
    }

    // --- Home refresh characterisation (EPG tick vs base reload) ------------

    private var tick = 0

    /** One guide change that does not touch profile, filters, favourites or locks. */
    private fun triggerEpgTick(playlistId: Long) {
        tick += 1
        val now = System.currentTimeMillis()
        runBlocking {
            stack.db.epgDao().insertPrograms(
                listOf(
                    EpgProgram(
                        playlistId = playlistId,
                        xmltvChannelId = "unrelated-$tick",
                        title = "Unrelated $tick",
                        startUtc = now - 60_000L,
                        endUtc = now + 60 * 60_000L,
                    ),
                ),
            )
        }
    }

    private fun seedPlaylist(count: Int): Pair<Long, List<Stream>> = runBlocking {
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        stack.db.catalogDao().insertStreams(
            (1..count).map {
                channel(0L, "Channel $it", playlistId = playlistId, epgKey = "ch$it", uid = "live:$it")
            },
        )
        val streams = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
        streams.forEach {
            stack.db.favouriteDao().insert(
                Favourite(playlistId = playlistId, uid = it.uid, kind = StreamKind.LIVE),
            )
        }
        playlistId to streams
    }

    @Test
    fun `removing a favourite refreshes the home row`() = runBlocking {
        val (playlistId, streams) = seedPlaylist(2)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.favourites.size == 2 })
            stack.db.favouriteDao().delete(playlistId, streams.first().uid, StreamKind.LIVE)
            assertTrue(
                "home kept a removed favourite",
                awaitCondition { viewModel.home.value.favourites.none { it.id == streams.first().id } },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a removed playlist drops its channels from the home row`() = runBlocking {
        val (removed, _) = seedPlaylist(2)
        seedPlaylist(1)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.favourites.size == 3 })
            stack.db.playlistDao().deleteById(removed)
            assertTrue(
                "home kept channels of a removed playlist",
                awaitCondition { viewModel.home.value.favourites.size == 1 },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `an external hide refreshes the home row`() = runBlocking {
        seedPlaylist(2)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.favourites.size == 2 })
            val target = viewModel.home.value.favourites.first()
            // Outside the view model, straight through the real DAO: no
            // favourite key changes, so only the streams table invalidates.
            stack.db.catalogDao().updateStreamPreferences(
                id = target.id,
                hidden = true,
                customName = target.customName,
                manualNumber = target.manualNumber,
                tag = target.tag,
                epgOffsetMinutes = target.epgOffsetMinutes,
                audioLanguage = target.audioLanguage,
                subtitleLanguage = target.subtitleLanguage,
                showOnTvHome = target.showOnTvHome,
                forceSoftwareDecoder = target.forceSoftwareDecoder,
                subtitleUri = target.subtitleUri,
            )
            assertTrue(
                "home kept an externally hidden channel",
                awaitCondition { viewModel.home.value.favourites.none { it.id == target.id } },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `an external rename refreshes the home row`() = runBlocking {
        seedPlaylist(1)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.favourites.size == 1 })
            val target = viewModel.home.value.favourites.first()
            stack.db.catalogDao().updateStreamPreferences(
                id = target.id,
                hidden = target.hidden,
                customName = "External Name",
                manualNumber = target.manualNumber,
                tag = target.tag,
                epgOffsetMinutes = target.epgOffsetMinutes,
                audioLanguage = target.audioLanguage,
                subtitleLanguage = target.subtitleLanguage,
                showOnTvHome = target.showOnTvHome,
                forceSoftwareDecoder = target.forceSoftwareDecoder,
                subtitleUri = target.subtitleUri,
            )
            assertTrue(
                "home kept the old name after an external rename",
                awaitCondition { viewModel.home.value.favourites.any { it.id == target.id && it.displayName == "External Name" } },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `an external removal of the resume channel clears it`() = runBlocking {
        val (playlistId, streams) = seedPlaylist(2)
        val resume = streams.first()
        stack.settings.setResumeLastChannel(true)
        stack.settings.setLastChannel(resume.id)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.resume?.id == resume.id })
            // The favourite row stays: only the channel row is removed.
            stack.db.catalogDao().deleteStreamsByUid(playlistId, StreamKind.LIVE, listOf(resume.uid))
            assertTrue(
                "home kept an externally removed resume channel",
                awaitCondition { viewModel.home.value.resume == null },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `hiding a favourite channel drops it from the next home update`() = runBlocking {
        val (playlistId, _) = seedPlaylist(2)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.favourites.size == 2 })
            val target = viewModel.home.value.favourites.first()
            viewModel.hideChannel(target)
            assertTrue(
                awaitCondition { runBlocking { stack.db.catalogDao().streamById(target.id)?.hidden == true } },
            )
            triggerEpgTick(playlistId)
            assertTrue(
                "hidden channel stayed in home",
                awaitCondition { viewModel.home.value.favourites.none { it.id == target.id } },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `renaming a favourite channel shows on the next home update`() = runBlocking {
        val (playlistId, _) = seedPlaylist(1)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.favourites.size == 1 })
            val target = viewModel.home.value.favourites.first()
            viewModel.saveChannelPreferences(
                target,
                ChannelEdit(
                    name = "Renamed",
                    number = null,
                    tag = "",
                    offsetMinutes = 0,
                    audioLanguage = "",
                    subtitleLanguage = "",
                    showOnTvHome = false,
                    forceSoftwareDecoder = false,
                ),
            )
            assertTrue(
                awaitCondition {
                    runBlocking { stack.db.catalogDao().streamById(target.id)?.customName } == "Renamed"
                },
            )
            triggerEpgTick(playlistId)
            assertTrue(
                "home kept the old channel name",
                awaitCondition {
                    viewModel.home.value.favourites.any { it.id == target.id && it.displayName == "Renamed" }
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a programme that already started leaves the upcoming list on the next tick`() = runBlocking {
        val (playlistId, _) = seedPlaylist(1)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(awaitCondition { viewModel.home.value.favourites.isNotEmpty() })
            val soonStart = System.currentTimeMillis() + 2_500L
            stack.db.epgDao().insertPrograms(
                listOf(programme(playlistId, "ch1", "Soon Show", soonStart, soonStart + 30 * 60_000L)),
            )
            triggerEpgTick(playlistId)
            assertTrue(
                "future programme did not reach upcoming",
                awaitCondition { viewModel.home.value.upcoming.any { it.program.title == "Soon Show" } },
            )
            Thread.sleep(2_800L)
            triggerEpgTick(playlistId)
            assertTrue(
                "started programme stayed in upcoming",
                awaitCondition { viewModel.home.value.upcoming.none { it.program.title == "Soon Show" } },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `profile switch clears the previous home while the next load is suspended`() = runBlocking {
        val (_, streams) = seedPlaylist(2)
        stack.settings.setResumeLastChannel(true)
        stack.settings.setLastChannel(streams.first().id)
        val viewModel = viewModel()
        try {
            collectHome(viewModel)
            assertTrue(
                awaitCondition {
                    val home = viewModel.home.value
                    home.favourites.size == 2 && home.resume?.id == streams.first().id
                },
            )
            stack.loadGate.close()
            stack.settings.setActiveProfile(43L)
            assertTrue(
                "previous profile home must clear before the suspended load finishes",
                awaitCondition {
                    val home = viewModel.home.value
                    home.profileId == 43L && home.favourites.isEmpty() && home.resume == null
                },
            )
            stack.loadGate.open()
            assertTrue(awaitCondition { viewModel.home.value.favourites.size == 2 })
        } finally {
            stack.loadGate.open()
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `no home cache survives the subscription timeout`() = runBlocking {
        val (_, streams) = seedPlaylist(1)
        val viewModel = viewModel()
        val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += first
        try {
            val job: Job = first.launch { viewModel.home.collect {} }
            assertTrue(awaitCondition { viewModel.home.value.favourites.isNotEmpty() })
            job.cancelAndJoin()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(6_000))
            // Written while nothing is subscribed: it can only show up if the
            // pipeline is rebuilt instead of served from a surviving cache.
            val target = streams.first()
            stack.db.catalogDao().updateStreamPreferences(
                id = target.id,
                hidden = true,
                customName = target.customName,
                manualNumber = target.manualNumber,
                tag = target.tag,
                epgOffsetMinutes = target.epgOffsetMinutes,
                audioLanguage = target.audioLanguage,
                subtitleLanguage = target.subtitleLanguage,
                showOnTvHome = target.showOnTvHome,
                forceSoftwareDecoder = target.forceSoftwareDecoder,
                subtitleUri = target.subtitleUri,
            )
            val second = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scopes += second
            second.launch { viewModel.home.collect {} }
            assertTrue(
                "a cached home survived unsubscribing: the channel hidden while unsubscribed is still shown",
                awaitCondition { viewModel.home.value.favourites.none { it.id == target.id } },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `profile switch while unsubscribed replaces the home on resubscribe`() = runBlocking {
        val (playlistId, streams) = seedPlaylist(2)
        stack.settings.setActiveProfile(42L)
        val viewModel = viewModel()
        val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += first
        try {
            val job: Job = first.launch { viewModel.home.collect {} }
            assertTrue(
                awaitCondition {
                    val home = viewModel.home.value
                    home.profileId == 42L && home.favourites.size == 2
                },
            )
            job.cancelAndJoin()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(6_000))
            // Both inputs change while nothing is subscribed: resubscribing
            // must rebuild the home for the new profile instead of replaying
            // the cached one.
            stack.settings.setActiveProfile(43L)
            stack.db.favouriteDao().delete(playlistId, streams.first().uid, StreamKind.LIVE)
            val second = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scopes += second
            second.launch { viewModel.home.collect {} }
            assertTrue(
                "the cached home of the previous profile survived resubscribing",
                awaitCondition {
                    val home = viewModel.home.value
                    home.profileId == 43L && home.favourites.map { it.id } == listOf(streams.last().id)
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
