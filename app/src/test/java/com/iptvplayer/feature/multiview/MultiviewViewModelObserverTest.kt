package com.iptvplayer.feature.multiview

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.core.ui.navigation.encodeMultiviewStreamIds
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Replacing the focused tile swaps its player; the PiP observer must follow
 * the new player instead of listening to the released one forever.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiviewViewModelObserverTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var stack: TestStack
    private var playlistId: Long = 0L
    private lateinit var first: Stream
    private lateinit var second: Stream
    private lateinit var third: Stream

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        stack.settings.setTimeshiftEnabled(false)
        playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "u1",
                    name = "One",
                    streamUrl = "http://127.0.0.1:1/one.ts",
                    sortIndex = 0,
                ),
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "u2",
                    name = "Two",
                    streamUrl = "http://127.0.0.1:1/two.ts",
                    sortIndex = 1,
                ),
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "u3",
                    name = "Three",
                    streamUrl = "http://127.0.0.1:1/three.ts",
                    sortIndex = 2,
                ),
            ),
        )
        val streams = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
        first = streams[0]
        second = streams[1]
        third = streams[2]
        stack.settings.setMultiviewLayout("1x1")
        stack.settings.setMultiviewChannels(first.id.toString())
    }

    private fun viewModel(
        handle: SavedStateHandle = SavedStateHandle(),
        parentalGate: com.iptvplayer.core.security.ParentalGate = stack.parentalGate,
    ) = MultiviewViewModel(
        savedStateHandle = handle,
        catalog = stack.catalog,
        playlists = stack.playlists,
        playerFactory = stack.playerFactory,
        pipController = stack.pip,
        playbackSession = stack.playbackSession,
        settings = stack.settings,
        parentalGate = parentalGate,
        context = stack.context,
    )

    private fun routeHandle(vararg ids: Long) = SavedStateHandle(
        mapOf(
            "playlistId" to playlistId,
            "streamIds" to encodeMultiviewStreamIds(ids.toList()),
        ),
    )

    @After
    fun tearDown() {
        stack.close()
    }

    @Suppress("UNCHECKED_CAST")
    private fun setPlayerState(player: IptvPlayer, state: PlayerState) {
        val field = IptvPlayer::class.java.getDeclaredField("_state")
        field.isAccessible = true
        (field.get(player) as MutableStateFlow<PlayerState>).value = state
    }

    @Test
    fun `replacing the active tile observes the new player`() = runBlocking {
        val viewModel = MultiviewViewModel(
            savedStateHandle = SavedStateHandle(),
            catalog = stack.catalog,
            playlists = stack.playlists,
            playerFactory = stack.playerFactory,
            pipController = stack.pip,
            playbackSession = stack.playbackSession,
            settings = stack.settings,
            parentalGate = stack.parentalGate,
            context = stack.context,
        )
        try {
            assertTrue(
                "mosaic did not restore",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == first.id },
            )
            val oldPlayer = viewModel.slots.value[0]!!.player
            setPlayerState(oldPlayer, PlayerState(status = PlaybackStatus.Playing, videoWidth = 640, videoHeight = 480))
            assertTrue(
                "old player state was not observed",
                awaitCondition {
                    val ratio = stack.pip.state.value.aspectRatio
                    kotlin.math.abs(ratio.numerator.toFloat() / ratio.denominator - 4f / 3f) < 0.02f
                },
            )

            viewModel.put(second, 0)
            assertTrue(
                "tile was not replaced",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == second.id },
            )
            val newPlayer = viewModel.slots.value[0]!!.player
            setPlayerState(newPlayer, PlayerState(status = PlaybackStatus.Playing, videoWidth = 1280, videoHeight = 720))

            assertTrue(
                "the PiP observer stayed attached to the released player",
                awaitCondition(timeoutMs = 2_000) {
                    val ratio = stack.pip.state.value.aspectRatio
                    kotlin.math.abs(ratio.numerator.toFloat() / ratio.denominator - 16f / 9f) < 0.02f
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `fullscreen hands the tile player to the app session and restores on return`() = runBlocking {
        val viewModel = MultiviewViewModel(
            savedStateHandle = SavedStateHandle(),
            catalog = stack.catalog,
            playlists = stack.playlists,
            playerFactory = stack.playerFactory,
            pipController = stack.pip,
            playbackSession = stack.playbackSession,
            settings = stack.settings,
            parentalGate = stack.parentalGate,
            context = stack.context,
        )
        try {
            assertTrue(
                "mosaic did not restore",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == first.id },
            )
            val tilePlayer = viewModel.slots.value[0]!!.player

            val handed = viewModel.handoffFullscreen(0)

            assertEquals(first.id, handed?.id)
            assertTrue(
                "the session did not take the handed-off stream",
                awaitCondition { stack.playbackSession.stream.value?.id == first.id },
            )
            org.junit.Assert.assertSame(
                "fullscreen must reuse the tile player instead of a second owner",
                tilePlayer,
                stack.playbackSession.player.value,
            )
            assertTrue("handoff must release the mosaic slots", viewModel.slots.value.all { it == null })

            viewModel.restoreAfterHandoff()
            assertTrue(
                "mosaic did not rebuild after returning from fullscreen",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == first.id },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `guide selection route populates the mosaic in chosen order and persists it`() = runBlocking {
        val viewModel = viewModel(routeHandle(third.id, first.id))
        try {
            assertTrue(
                "route selection did not populate the mosaic",
                awaitCondition {
                    viewModel.slots.value.map { it?.stream?.id } == listOf(third.id, first.id)
                },
            )
            assertEquals(MultiviewLayout.TwoHorizontal, viewModel.layout.value)
            assertEquals(0, viewModel.active.value)
            val persisted = awaitCondition {
                // awaitCondition polls on this thread, so read the flow here.
                val settings = runBlocking { stack.settings.settings.first() }
                settings.multiviewLayout == MultiviewLayout.TwoHorizontal.id &&
                    settings.multiviewChannels == "${third.id},${first.id}"
            }
            assertTrue("automatic selection was not persisted", persisted)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `guide selection respects provider capacity and drops hidden channels`() = runBlocking {
        val limitedPlaylist = stack.db.playlistDao().insert(
            Playlist(
                name = "limited",
                type = PlaylistType.M3U,
                url = "http://host/limited.m3u",
                accountMaxConnections = 2,
            ),
        )
        stack.db.catalogDao().insertStreams(
            listOf("a", "b", "c").mapIndexed { index, uid ->
                Stream(
                    playlistId = limitedPlaylist,
                    kind = StreamKind.LIVE,
                    uid = "limited-$uid",
                    name = "Limited ${index + 1}",
                    streamUrl = "http://127.0.0.1:1/limited-$uid.ts",
                    sortIndex = index,
                )
            },
        )
        val candidates = stack.db.catalogDao().streamsOfPlaylist(limitedPlaylist, StreamKind.LIVE)
        stack.catalog.setStreamPreferences(candidates[1], hidden = true)
        val handle = SavedStateHandle(
            mapOf(
                "playlistId" to limitedPlaylist,
                "streamIds" to encodeMultiviewStreamIds(listOf(candidates[0].id, candidates[1].id, candidates[2].id)),
            ),
        )
        val viewModel = viewModel(handle)
        try {
            assertTrue(
                "mosaic was not capped to the provider limit",
                awaitCondition {
                    viewModel.slots.value.map { it?.stream?.id } ==
                        listOf(candidates[0].id, candidates[2].id)
                },
            )
            assertEquals(2, viewModel.slots.value.size)
            assertTrue("provider cutoff must be reported", viewModel.providerLimited.value)
            assertFalse("hidden channel must not be populated", viewModel.slots.value.any {
                it?.stream?.id == candidates[1].id
            })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `audio pin stays on one pane while focus moves and unpin follows focus again`() = runBlocking {
        stack.settings.setMultiviewLayout("1x2")
        stack.settings.setMultiviewChannels("${first.id},${second.id}")
        val viewModel = viewModel()
        try {
            assertTrue(
                "two-pane mosaic did not restore",
                awaitCondition { viewModel.slots.value.size == 2 && viewModel.slots.value.all { it != null } },
            )
            val firstPlayer = viewModel.slots.value[0]!!.player
            val secondPlayer = viewModel.slots.value[1]!!.player

            assertEquals(1f, firstPlayer.exoPlayer.volume, 0f)
            assertEquals(0f, secondPlayer.exoPlayer.volume, 0f)
            assertNull("audio must follow focus by default", viewModel.audioPin.value)

            viewModel.setActive(1)
            assertEquals(0f, firstPlayer.exoPlayer.volume, 0f)
            assertEquals(1f, secondPlayer.exoPlayer.volume, 0f)

            viewModel.toggleAudioPin(0)
            assertEquals(0, viewModel.audioPin.value)
            assertEquals(1, viewModel.active.value)
            assertEquals("pinned pane must carry audio", 1f, firstPlayer.exoPlayer.volume, 0f)
            assertEquals("focused pane must stay muted", 0f, secondPlayer.exoPlayer.volume, 0f)

            viewModel.setActive(1)
            assertEquals("focus move must not steal pinned audio", 1f, firstPlayer.exoPlayer.volume, 0f)
            assertEquals(0f, secondPlayer.exoPlayer.volume, 0f)

            viewModel.toggleAudioPin(0)
            assertNull("unpin must restore follow-focus", viewModel.audioPin.value)
            assertEquals(0f, firstPlayer.exoPlayer.volume, 0f)
            assertEquals(1f, secondPlayer.exoPlayer.volume, 0f)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `timing compensation is honest when unsupported and applies as manual delay when seekable`() = runBlocking {
        stack.settings.setMultiviewLayout("1x2")
        stack.settings.setMultiviewChannels("${first.id},${second.id}")
        val viewModel = viewModel()
        try {
            assertTrue(
                "two-pane mosaic did not restore",
                awaitCondition { viewModel.slots.value.size == 2 && viewModel.slots.value.all { it != null } },
            )
            assertEquals(
                TimingAdjustment.Unsupported,
                viewModel.adjustTiming(0, SPORTS_TIMING_STEP_MS),
            )
            assertTrue(
                "unsupported stream must not claim an applied offset",
                viewModel.timingOffsets.value.isEmpty(),
            )

            val player = viewModel.slots.value[0]!!.player
            setPlayerState(player, PlayerState(isLive = true, seekable = true))
            // Nothing buffered yet: the window cannot rewind, so nothing is claimed.
            assertEquals(
                TimingAdjustment.AtLimit,
                viewModel.adjustTiming(0, SPORTS_TIMING_STEP_MS),
            )
            assertTrue(
                "a bounded seek must not record the requested delay",
                viewModel.timingOffsets.value.isEmpty(),
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `timing records the delay the seek really applied`() = runBlocking {
        stack.settings.setMultiviewLayout("1x2")
        stack.settings.setMultiviewChannels("${first.id},${second.id}")
        val viewModel = viewModel()
        try {
            assertTrue(
                "two-pane mosaic did not restore",
                awaitCondition { viewModel.slots.value.size == 2 && viewModel.slots.value.all { it != null } },
            )
            val player = viewModel.slots.value[0]!!.player
            setPlayerState(player, PlayerState(isLive = true, seekable = true))
            player.activePlayer.seekTo(1_000L)
            assertEquals(
                "the probe needs a real position in the window",
                1_000L,
                player.activePlayer.currentPosition,
            )

            assertEquals(
                TimingAdjustment.Applied,
                viewModel.adjustTiming(0, SPORTS_TIMING_STEP_MS),
            )
            // Only 1.000 ms were buffered: the pane is 1.000 ms behind, not 3.000.
            assertEquals(1_000, viewModel.timingOffsets.value[0])

            // Reverse stays bounded by what was recorded.
            assertEquals(
                TimingAdjustment.Applied,
                viewModel.adjustTiming(0, -SPORTS_TIMING_STEP_MS),
            )
            assertNull(viewModel.timingOffsets.value[0])
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `fullscreen of a muted pane restores its volume`() = runBlocking {
        stack.settings.setMultiviewLayout("1x2")
        stack.settings.setMultiviewChannels("${first.id},${second.id}")
        val viewModel = viewModel()
        try {
            assertTrue(
                "two-pane mosaic did not restore",
                awaitCondition { viewModel.slots.value.size == 2 && viewModel.slots.value.all { it != null } },
            )
            viewModel.toggleAudioPin(0)
            viewModel.setActive(1)
            val secondPlayer = viewModel.slots.value[1]!!.player
            assertEquals("focused pane must be muted under a pin", 0f, secondPlayer.exoPlayer.volume, 0f)

            assertEquals(second.id, viewModel.handoffFullscreen(1)?.id)
            assertTrue(
                "session did not adopt the handed player",
                awaitCondition { stack.playbackSession.player.value != null },
            )
            assertEquals(second.id, stack.playbackSession.stream.value?.id)
            assertEquals(
                "fullscreen must own the audio",
                1f,
                stack.playbackSession.player.value!!.exoPlayer.volume,
                0f,
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `route selection rechecks parental locks at open and leaves rejected tiles empty`() =
        runBlocking {
            stack.settings.setParentalPin("1234")
            val lockedCategory = stack.db.catalogDao().insertCategory(
                Category(
                    playlistId = playlistId,
                    name = "Locked",
                    kind = StreamKind.LIVE,
                    locked = true,
                ),
            )
            stack.db.catalogDao().insertStreams(
                listOf("l1", "l2").mapIndexed { index, uid ->
                    Stream(
                        playlistId = playlistId,
                        categoryId = lockedCategory,
                        kind = StreamKind.LIVE,
                        uid = "locked-$uid",
                        name = "Locked $uid",
                        streamUrl = "http://127.0.0.1:1/$uid.ts",
                        sortIndex = 10 + index,
                    )
                },
            )
            val locked = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
                .filter { it.categoryId == lockedCategory }
            val handle = SavedStateHandle(
                mapOf(
                    "playlistId" to playlistId,
                    "streamIds" to encodeMultiviewStreamIds(locked.map { it.id }),
                ),
            )
            // Picked while the session was unlocked; opened with a fresh gate,
            // so the relock between both moments must win.
            stack.parentalGate.revealCategories()
            val viewModel = viewModel(
                handle,
                parentalGate = com.iptvplayer.core.security.ParentalGate(stack.settings),
            )
            try {
                assertTrue(awaitCondition { viewModel.slots.value.isNotEmpty() })
                assertTrue(
                    "locked selection must not open",
                    viewModel.slots.value.all { it == null },
                )
                assertFalse(
                    "the persisted mosaic leaked into a rejected selection",
                    viewModel.slots.value.any { it?.stream?.id == first.id },
                )
                assertEquals(2, viewModel.selectionDropped.value)
            } finally {
                viewModel.callOnClearedForTest()
            }
        }

    @Test
    fun `route selection opens locked channels when the session is unlocked`() = runBlocking {
        stack.settings.setParentalPin("1234")
        stack.parentalGate.revealCategories()
        val lockedCategory = stack.db.catalogDao().insertCategory(
            Category(
                playlistId = playlistId,
                name = "Locked",
                kind = StreamKind.LIVE,
                locked = true,
            ),
        )
        stack.db.catalogDao().insertStreams(
            listOf("u1", "u2").mapIndexed { index, uid ->
                Stream(
                    playlistId = playlistId,
                    categoryId = lockedCategory,
                    kind = StreamKind.LIVE,
                    uid = "open-$uid",
                    name = "Open $uid",
                    streamUrl = "http://127.0.0.1:1/open-$uid.ts",
                    sortIndex = 10 + index,
                )
            },
        )
        val channels = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
            .filter { it.categoryId == lockedCategory }
        val handle = SavedStateHandle(
            mapOf(
                "playlistId" to playlistId,
                "streamIds" to encodeMultiviewStreamIds(channels.map { it.id }),
            ),
        )
        val viewModel = viewModel(handle)
        try {
            assertTrue(
                "unlocked session must open the locked channels",
                awaitCondition {
                    viewModel.slots.value.filterNotNull().map { it.stream.id } ==
                        channels.map { it.id }
                },
            )
            assertEquals(0, viewModel.selectionDropped.value)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `route selection respects each playlist connection limit across playlists`() = runBlocking {
        val lineA = stack.db.playlistDao().insert(
            Playlist(
                name = "A",
                type = PlaylistType.M3U,
                url = "http://host/a.m3u",
                accountMaxConnections = 1,
            ),
        )
        val lineB = stack.db.playlistDao().insert(
            Playlist(
                name = "B",
                type = PlaylistType.M3U,
                url = "http://host/b.m3u",
                accountMaxConnections = 2,
            ),
        )
        // An unrelated line must not raise the selection's allowance.
        stack.db.playlistDao().insert(
            Playlist(
                name = "C",
                type = PlaylistType.M3U,
                url = "http://host/c.m3u",
                accountMaxConnections = 10,
            ),
        )
        listOf(lineA to 2, lineB to 2).forEach { (line, count) ->
            stack.db.catalogDao().insertStreams(
                (0 until count).map { index ->
                    Stream(
                        playlistId = line,
                        kind = StreamKind.LIVE,
                        uid = "line-$line-$index",
                        name = "Line $line $index",
                        streamUrl = "http://127.0.0.1:1/$line-$index.ts",
                        sortIndex = index,
                    )
                },
            )
        }
        val a = stack.db.catalogDao().streamsOfPlaylist(lineA, StreamKind.LIVE)
        val b = stack.db.catalogDao().streamsOfPlaylist(lineB, StreamKind.LIVE)
        val handle = SavedStateHandle(
            mapOf(
                "playlistId" to lineA,
                "streamIds" to encodeMultiviewStreamIds(
                    listOf(a[0].id, a[1].id, b[0].id, b[1].id),
                ),
            ),
        )
        val viewModel = viewModel(handle)
        try {
            assertTrue(
                "selection was not capped by the involved lines",
                awaitCondition { viewModel.slots.value.filterNotNull().size == 3 },
            )
            assertEquals(
                listOf(a[0].id, b[0].id, b[1].id),
                viewModel.slots.value.filterNotNull().map { it.stream.id },
            )
            assertTrue("provider cutoff must be reported", viewModel.providerLimited.value)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    /**
     * Leaving PiP is not "play everything again": the panes PiP paused come
     * back, a pane the viewer had paused stays paused.
     */
    @Test
    fun `leaving pip resumes only the panes pip paused`() = runBlocking {
        stack.settings.setMultiviewLayout("1+2")
        stack.settings.setMultiviewChannels("${first.id},${second.id},${third.id}")
        val viewModel = viewModel()
        try {
            assertTrue(
                "three-pane mosaic did not restore",
                awaitCondition { viewModel.slots.value.size == 3 && viewModel.slots.value.all { it != null } },
            )
            val activePlayer = viewModel.slots.value[0]!!.player
            val pinnedPlayer = viewModel.slots.value[1]!!.player
            val pausedPlayer = viewModel.slots.value[2]!!.player
            // The viewer paused one pane and pinned the audio on another.
            pausedPlayer.activePlayer.pause()
            viewModel.toggleAudioPin(1)
            assertEquals(1, viewModel.audioPin.value)

            viewModel.setPipMode(true)
            assertNull("the audio pin cannot survive PiP", viewModel.audioPin.value)
            assertTrue(
                "the pane shown in PiP must keep playing",
                activePlayer.activePlayer.playWhenReady,
            )
            assertFalse(
                "PiP must pause the other panes",
                pinnedPlayer.activePlayer.playWhenReady,
            )

            viewModel.setPipMode(false)
            assertTrue(
                "PiP must give back the pane it paused",
                pinnedPlayer.activePlayer.playWhenReady,
            )
            assertFalse(
                "a pane the viewer paused must not resume when PiP ends",
                pausedPlayer.activePlayer.playWhenReady,
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    /** Resuming the mosaic restores what was playing, not what the viewer paused. */
    @Test
    fun `resuming the mosaic does not restart a pane the viewer paused`() = runBlocking {
        stack.settings.setMultiviewLayout("1x2")
        stack.settings.setMultiviewChannels("${first.id},${second.id}")
        val viewModel = viewModel()
        try {
            assertTrue(
                "two-pane mosaic did not restore",
                awaitCondition { viewModel.slots.value.size == 2 && viewModel.slots.value.all { it != null } },
            )
            val firstPlayer = viewModel.slots.value[0]!!.player
            val secondPlayer = viewModel.slots.value[1]!!.player
            secondPlayer.activePlayer.pause()

            viewModel.pauseAll()
            viewModel.resumeAll()

            assertTrue(firstPlayer.activePlayer.playWhenReady)
            assertFalse(
                "a pane the viewer paused must stay paused after a resume",
                secondPlayer.activePlayer.playWhenReady,
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    /**
     * ON_STOP used to reach no multiview code at all: the mosaic kept decoding
     * in the background. Stopping the screen must pause it and returning must
     * resume only the panes that were playing.
     */
    @Test
    fun `stopping the screen pauses the mosaic and starting resumes only playing panes`() {
        lateinit var viewModel: MultiviewViewModel
        lateinit var firstPlayer: IptvPlayer
        lateinit var secondPlayer: IptvPlayer
        try {
            runBlocking {
                stack.settings.setMultiviewLayout("1x2")
                stack.settings.setMultiviewChannels("${first.id},${second.id}")
                viewModel = viewModel()
                assertTrue(
                    "two-pane mosaic did not restore",
                    awaitCondition {
                        viewModel.slots.value.size == 2 && viewModel.slots.value.all { it != null }
                    },
                )
                firstPlayer = viewModel.slots.value[0]!!.player
                secondPlayer = viewModel.slots.value[1]!!.player
            }
            val owner = TestLifecycleOwner()

            compose.setContent {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides owner,
                    LocalIsInPip provides false,
                ) {
                    IptvTheme {
                        MultiviewScreen(onFullscreen = {}, onBack = {}, viewModel = viewModel)
                    }
                }
            }
            compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
            compose.waitForIdle()
            // The viewer pauses one pane while the screen is visible.
            compose.runOnUiThread { secondPlayer.activePlayer.pause() }

            compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.CREATED }
            compose.waitForIdle()
            assertFalse(
                "ON_STOP must pause the mosaic instead of leaving it running",
                firstPlayer.activePlayer.playWhenReady,
            )

            compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
            compose.waitForIdle()
            assertTrue(
                "ON_START must resume the pane that was playing",
                firstPlayer.activePlayer.playWhenReady,
            )
            assertFalse(
                "ON_START must respect a viewer pause",
                secondPlayer.activePlayer.playWhenReady,
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
