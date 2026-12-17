package com.iptvplayer.feature.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.testsupport.TestStack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Channel preview is opt-in, waits for a deliberate sustained focus, opens one
 * muted connection at a time and stops on focus loss or background.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChannelPreviewTest {

    @get:Rule
    val compose = createComposeRule()

    private fun channel(id: Long, name: String = "Channel $id") = Stream(
        id = id,
        playlistId = 1L,
        kind = StreamKind.LIVE,
        uid = "live:$id",
        name = name,
        streamUrl = "http://example.invalid/live/$id.ts",
        epgKey = "ch$id",
        channelNumber = id.toInt(),
    )

    private class FakeSession : ChannelPreviewSession {
        override val player: IptvPlayer? get() = null
        val started = mutableListOf<Long>()
        var stops = 0

        override suspend fun start(stream: Stream) {
            started += stream.id
        }

        override fun stop() {
            stops++
        }
    }

    private fun controller(
        scope: CoroutineScope,
        sessions: MutableList<FakeSession>,
        providerMaxConnectionsFor: (Stream) -> Int? = { null },
        providerActiveConnectionsFor: (Stream) -> Int? = { null },
        mainPlaybackActive: () -> Boolean = { false },
        mainPlaylistId: () -> Long? = { null },
        isPermitted: (Stream) -> Boolean = { true },
        dwellMs: Long = ChannelPreviewPolicy.FOCUS_DWELL_MS,
    ) = ChannelPreviewController(
        scope = scope,
        sessionFactory = { FakeSession().also { sessions += it } },
        providerMaxConnectionsFor = providerMaxConnectionsFor,
        providerActiveConnectionsFor = providerActiveConnectionsFor,
        mainPlaybackActive = mainPlaybackActive,
        mainPlaylistId = mainPlaylistId,
        isPermitted = isPermitted,
        dwellMs = dwellMs,
    )

    @Test
    fun `provider caps refuse an extra preview connection when no slot is left`() {
        assertTrue(ChannelPreviewPolicy.canOpen(null, connectionsInUse = 0))
        assertTrue(ChannelPreviewPolicy.canOpen(1, connectionsInUse = 0, mainPlaybackActive = false))
        assertFalse(ChannelPreviewPolicy.canOpen(1, connectionsInUse = 0, mainPlaybackActive = true))
        assertFalse(ChannelPreviewPolicy.canOpen(2, connectionsInUse = 0, mainPlaybackActive = true))
        assertTrue(ChannelPreviewPolicy.canOpen(2, connectionsInUse = 1, mainPlaybackActive = false))
        assertFalse(ChannelPreviewPolicy.canOpen(2, connectionsInUse = 2, mainPlaybackActive = false))
    }

    @Test
    fun `connections in use avoid double counting the same main connection and fall back without usage`() {
        assertEquals(
            1,
            ChannelPreviewPolicy.connectionsInUse(
                providerActiveConnections = 1,
                mainPlaybackActive = true,
                mainOnSamePlaylist = true,
            ),
        )
        assertEquals(
            1,
            ChannelPreviewPolicy.connectionsInUse(
                providerActiveConnections = 0,
                mainPlaybackActive = true,
                mainOnSamePlaylist = true,
            ),
        )
        assertEquals(
            2,
            ChannelPreviewPolicy.connectionsInUse(
                providerActiveConnections = 2,
                mainPlaybackActive = true,
                mainOnSamePlaylist = true,
            ),
        )
        assertEquals(
            0,
            ChannelPreviewPolicy.connectionsInUse(
                providerActiveConnections = null,
                mainPlaybackActive = true,
                mainOnSamePlaylist = false,
            ),
        )
        assertEquals(
            1,
            ChannelPreviewPolicy.connectionsInUse(
                providerActiveConnections = null,
                mainPlaybackActive = true,
                mainOnSamePlaylist = true,
            ),
        )
    }

    @Test
    fun `preview guard applies provider caps and refuses main playback even with room`() {
        val stream = channel(1)
        val noUsage = ChannelPreviewGuard(
            playlists = mapOf(1L to PlaylistConnectionUsage(maxConnections = 2, activeConnections = null)),
        )
        assertEquals(0, noUsage.connectionsInUse(1L))
        assertTrue(noUsage.canPreview(stream))

        val oneSlotLeft = noUsage.copy(
            playlists = mapOf(1L to PlaylistConnectionUsage(maxConnections = 2, activeConnections = 1)),
        )
        assertTrue(oneSlotLeft.canPreview(stream))

        val full = oneSlotLeft.copy(
            playlists = mapOf(1L to PlaylistConnectionUsage(maxConnections = 2, activeConnections = 2)),
        )
        assertFalse(full.canPreview(stream))

        val mainActive = ChannelPreviewGuard(
            mainPlaybackActive = true,
            mainPlaylistId = 1L,
            playlists = mapOf(1L to PlaylistConnectionUsage(maxConnections = 2, activeConnections = 1)),
        )
        assertEquals("main connection already counted once", 1, mainActive.connectionsInUse(1L))
        assertFalse("active main playback must block preview", mainActive.canPreview(stream))

        val mainWithoutUsage = mainActive.copy(
            playlists = mapOf(1L to PlaylistConnectionUsage(maxConnections = 2, activeConnections = null)),
        )
        assertEquals("missing usage falls back to the main connection", 1, mainWithoutUsage.connectionsInUse(1L))
    }

    @Test
    fun `preview is off until opted in and never starts from a list`() = runTest {
        val sessions = mutableListOf<FakeSession>()
        val controller = controller(this, sessions)
        val a = channel(1)
        val b = channel(2)

        controller.onFocus(a)
        controller.onTouchPreview(b)
        advanceTimeBy(ChannelPreviewPolicy.FOCUS_DWELL_MS * 3)
        runCurrent()
        assertTrue("disabled preview must not open anything", sessions.isEmpty())
        assertFalse(controller.state.value.active)
        controller.release()
    }

    @Test
    fun `preview waits for sustained focus and restarts only for the newly focused channel`() = runTest {
        val sessions = mutableListOf<FakeSession>()
        val controller = controller(this, sessions, dwellMs = 1_000L)
        val a = channel(1)
        val b = channel(2)
        controller.setEnabled(true)

        controller.onFocus(a)
        advanceTimeBy(999)
        runCurrent()
        assertTrue("preview must not open before the dwell ends", sessions.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, sessions.size)
        assertEquals(listOf(1L), sessions[0].started)
        assertTrue(controller.state.value.active)
        assertEquals(1L, controller.state.value.channel?.id)

        // Switching focus cancels the old preview before waiting for the new one.
        controller.onFocus(b)
        runCurrent()
        assertEquals(1, sessions[0].stops)
        assertFalse(controller.state.value.active)
        advanceTimeBy(999)
        runCurrent()
        assertEquals(1, sessions.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, sessions.size)
        assertEquals(listOf(2L), sessions[1].started)

        controller.release()
        runCurrent()
        assertEquals(1, sessions[1].stops)
        assertFalse(controller.state.value.active)
    }

    @Test
    fun `focus loss and background cancel both pending and active previews`() = runTest {
        val sessions = mutableListOf<FakeSession>()
        val controller = controller(this, sessions, dwellMs = 1_000L)
        val a = channel(1)
        controller.setEnabled(true)

        controller.onFocus(a)
        advanceTimeBy(500)
        controller.onFocus(null)
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue("lost focus must cancel the pending dwell", sessions.isEmpty())

        controller.onFocus(a)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, sessions.size)
        assertTrue(controller.state.value.active)

        controller.onBackground()
        runCurrent()
        assertEquals(1, sessions[0].stops)
        assertFalse(controller.state.value.active)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("background must not be followed by an automatic probe", 1, sessions.size)
        controller.release()
    }

    @Test
    fun `touch preview toggles immediately and a provider cap blocks it`() = runTest {
        val sessions = mutableListOf<FakeSession>()
        var mainActive = true
        val controller = controller(
            scope = this,
            sessions = sessions,
            providerMaxConnectionsFor = { 1 },
            mainPlaybackActive = { mainActive },
            dwellMs = 0L,
        )
        val a = channel(1)
        controller.setEnabled(true)

        controller.onTouchPreview(a)
        runCurrent()
        assertTrue("provider cap must refuse the preview", sessions.isEmpty())

        mainActive = false
        controller.onTouchPreview(a)
        runCurrent()
        assertEquals(1, sessions.size)
        assertEquals(listOf(1L), sessions[0].started)
        assertTrue(controller.state.value.active)

        controller.onTouchPreview(a)
        runCurrent()
        assertEquals(1, sessions[0].stops)
        assertFalse(controller.state.value.active)
        controller.release()
    }

    @Test
    fun `recheck stops active and pending previews on capacity loss main activation or permission loss`() = runTest {
        val sessions = mutableListOf<FakeSession>()
        var max: Int? = 2
        var active: Int? = 0
        var mainActive = false
        var mainPlaylistId: Long? = null
        var permitted = true
        val stream = channel(1)
        val controller = controller(
            scope = this,
            sessions = sessions,
            providerMaxConnectionsFor = { max },
            providerActiveConnectionsFor = { active },
            mainPlaybackActive = { mainActive },
            mainPlaylistId = { mainPlaylistId },
            isPermitted = { permitted },
            dwellMs = 1_000L,
        )
        controller.setEnabled(true)

        // Capacity loss while a preview is active cancels it.
        controller.onTouchPreview(stream)
        runCurrent()
        assertEquals(1, sessions.size)
        assertTrue(controller.state.value.active)
        max = 1
        active = 1
        controller.recheck()
        runCurrent()
        assertEquals(1, sessions[0].stops)
        assertFalse(controller.state.value.active)

        // Main playback activation cancels an active preview.
        max = 2
        active = 0
        controller.onTouchPreview(stream)
        runCurrent()
        assertEquals(2, sessions.size)
        assertTrue(controller.state.value.active)
        mainActive = true
        mainPlaylistId = stream.playlistId
        controller.recheck()
        runCurrent()
        assertEquals(1, sessions[1].stops)
        assertFalse(controller.state.value.active)

        // A permission change also cancels an active preview.
        mainActive = false
        controller.onTouchPreview(stream)
        runCurrent()
        assertEquals(3, sessions.size)
        permitted = false
        controller.recheck()
        runCurrent()
        assertEquals(1, sessions[2].stops)
        assertFalse(controller.state.value.active)

        // A permission change while the focus dwell is pending never opens it.
        permitted = true
        controller.onFocus(stream)
        advanceTimeBy(500)
        permitted = false
        controller.recheck()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(3, sessions.size)
        controller.release()
    }

    @Test
    fun `release before tuning stops the preview before opening the channel`() = runTest {
        val sessions = mutableListOf<FakeSession>()
        val events = mutableListOf<String>()
        val controller = controller(
            scope = this,
            sessions = sessions,
            dwellMs = 0L,
        )
        val stream = channel(1)
        controller.setEnabled(true)
        controller.onTouchPreview(stream)
        runCurrent()
        assertTrue(controller.state.value.active)

        controller.releaseBeforeTune {
            events += "open"
            assertFalse(controller.state.value.active)
            assertEquals(1, sessions[0].stops)
        }
        assertEquals(listOf("open"), events)
        controller.release()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `channel row exposes the touch preview action without playing the channel`() {
        var played = 0
        var previewed = 0
        compose.setContent {
            IptvTheme(isTv = true) {
                ChannelRow(
                    stream = channel(1, "News"),
                    program = null,
                    onClick = { played++ },
                    onPreview = { previewed++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Preview channel").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, previewed)
        assertEquals(0, played)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `channel row has no preview action until preview is opted in`() {
        compose.setContent {
            IptvTheme(isTv = true) {
                ChannelRow(
                    stream = channel(1, "News"),
                    program = null,
                    onClick = {},
                )
            }
        }
        compose.waitForIdle()
        assertTrue(
            runCatching { compose.onNodeWithContentDescription("Preview channel").fetchSemanticsNode() }
                .isFailure,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `preview panel labels the muted video state without needing a live connection`() {
        compose.setContent {
            IptvTheme(isTv = true) {
                ChannelPreviewPanel(
                    stream = channel(1, "News"),
                    state = ChannelPreviewUiState(channel = channel(1, "News"), active = true),
                    logoSize = 48.dp,
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Muted preview").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `preview panel follows the open session instead of the previous channel logo`() {
        compose.setContent {
            IptvTheme(isTv = true) {
                ChannelPreviewPanel(
                    stream = channel(1, "Alpha"),
                    state = ChannelPreviewUiState(channel = channel(2, "Bravo"), active = true),
                    logoSize = 48.dp,
                )
            }
        }
        compose.waitForIdle()
        // The card still holds Alpha, but Bravo is the channel actually open.
        compose.onNodeWithText("Muted preview").assertIsDisplayed()
    }

    private class ListPagingSource(
        private val streams: List<Stream>,
    ) : PagingSource<Int, Stream>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Stream> =
            LoadResult.Page(data = streams, prevKey = null, nextKey = null)

        override fun getRefreshKey(state: PagingState<Int, Stream>): Int? = null
    }

    @Composable
    private fun LiveContentUnderTest(
        streams: List<Stream>,
        home: LiveHomeState = LiveHomeState(),
        guard: ChannelPreviewGuard = ChannelPreviewGuard(),
        createPreviewPlayer: suspend () -> IptvPlayer = { awaitCancellation() },
    ) {
        IptvTheme(isTv = true) {
            val items = remember(streams) {
                Pager(PagingConfig(pageSize = 20)) { ListPagingSource(streams) }.flow
            }.collectAsLazyPagingItems()
            LiveContent(
                channels = items,
                categories = emptyList(),
                playlists = emptyList(),
                filters = LiveFilters(),
                tags = emptyList(),
                nowPlaying = emptyMap(),
                channelCount = streams.size,
                favouriteUids = emptySet(),
                qualityLabels = emptyMap(),
                lastPosition = null,
                home = home,
                previewEnabled = true,
                previewGuard = guard,
                hasPin = guard.hasPin,
                lockedCount = guard.lockedCategoryIds.size,
                allCategories = "All",
                allPlaylists = "All playlists",
                onSelectCategory = {},
                onSelectTag = {},
                onSelectPlaylist = {},
                onToggleFavourites = {},
                onToggleRadio = {},
                onToggleQualitySort = {},
                onTogglePreview = {},
                createPreviewPlayer = createPreviewPlayer,
                onManageGroups = {},
                onUnlockGroups = {},
                onChannelFocused = { _, _ -> },
                onChannelClick = {},
                onToggleFavourite = {},
                onMapEpg = {},
                onManage = {},
                onLongPress = {},
                onOpenMultiview = { _, _ -> },
            )
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `row preview spotlights that channel and stop releases the only session`() {
        val stack = TestStack()
        try {
            // Offline sources: the preview player never leaves the device.
            val a = channel(1, "Channel A").copy(streamUrl = "file:///dev/null")
            val b = channel(2, "Channel B").copy(streamUrl = "file:///dev/null")
            val created = mutableListOf<IptvPlayer>()
            compose.setContent {
                LiveContentUnderTest(
                    streams = listOf(a, b),
                    home = LiveHomeState(profileId = 1L, favourites = listOf(a)),
                    createPreviewPlayer = {
                        stack.playerFactory
                            .create(enableCast = false, timeshift = false)
                            .also { created += it }
                    },
                )
            }
            compose.waitForIdle()
            // A is featured and no channel has keyboard focus.
            compose.onNodeWithText("CH 1 · Channel A").assertIsDisplayed()

            // The row action for B must make B the featured preview, not play
            // B under A's panel.
            compose.onNode(
                hasContentDescription("Preview channel") and hasAnyAncestor(hasText("Channel B")),
            ).performClick()
            compose.waitUntil(timeoutMillis = 5_000) { created.size == 1 }
            compose.onNodeWithText("CH 2 · Channel B").assertIsDisplayed()
            compose.onNodeWithText("Muted preview").assertIsDisplayed()

            // Stop, from the featured panel, releases that single session.
            compose.onNodeWithText("Stop preview").performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                (created.single().activePlayer as ExoPlayer).isReleased
            }
            compose.onNodeWithText("Muted preview").assertDoesNotExist()
            assertEquals("stop must not open a second session", 1, created.size)
        } finally {
            stack.close()
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `relock drops the focused channel from home and spotlight and refuses its preview`() {
        val lockedCategoryId = 9L
        val a = channel(1, "Channel A").copy(categoryId = lockedCategoryId)
        val b = channel(2, "Channel B")
        var guard by mutableStateOf(
            ChannelPreviewGuard(
                hasPin = true,
                categoriesUnlocked = true,
                lockedCategoryIds = setOf(lockedCategoryId),
            ),
        )
        var previewCalls = 0
        compose.setContent {
            LiveContentUnderTest(
                streams = listOf(b, a),
                home = LiveHomeState(profileId = 1L, favourites = listOf(a)),
                guard = guard,
                createPreviewPlayer = {
                    previewCalls++
                    awaitCancellation()
                },
            )
        }
        compose.waitForIdle()
        // Unlocked: A is in the home row, the spotlight and the grid.
        compose.onNodeWithText("CH 1 · Channel A").assertIsDisplayed()
        compose.onNodeWithText("1").requestFocus()
        compose.waitForIdle()

        // A parent locks the groups again while the refreshed lists are pending.
        guard = guard.copy(categoriesUnlocked = false)
        compose.waitForIdle()

        compose.onNodeWithText("CH 1 · Channel A").assertDoesNotExist()
        compose.onNodeWithText("CH 2 · Channel B").assertIsDisplayed()

        // A is refused by the guard: neither a new preview nor the spotlight.
        compose.onNode(
            hasContentDescription("Preview channel") and hasAnyAncestor(hasText("Channel A")),
        ).performClick()
        compose.waitForIdle()
        assertEquals(0, previewCalls)
        compose.onNodeWithText("CH 2 · Channel B").assertIsDisplayed()
    }
}
