package com.iptvplayer.core.remote

import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.ui.navigation.LiveRoute
import com.iptvplayer.core.ui.navigation.MultiviewRoute
import com.iptvplayer.core.ui.navigation.TopLevelDestination
import com.iptvplayer.core.ui.navigation.decodeMultiviewStreamIds
import com.iptvplayer.core.ui.navigation.openCompanionMultiview
import com.iptvplayer.testsupport.TestStack
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.toRoute

/**
 * The companion bridge: requests wait for their consumer, destinations are a
 * fixed list, and a hand-off only continues a channel this device may show.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveCompanionTest {

    private lateinit var stack: TestStack
    private var playlistId = 0L
    private var seeded = 0

    @Before
    fun setUp() = runBlocking {
        LiveCompanion.reset()
        stack = TestStack()
        playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
    }

    @After
    fun tearDown() {
        LiveCompanion.reset()
        stack.close()
    }

    private suspend fun seedChannel(
        name: String,
        hidden: Boolean = false,
        categoryId: Long? = null,
    ): Stream {
        stack.db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    categoryId = categoryId,
                    kind = StreamKind.LIVE,
                    uid = "live:${seeded++}",
                    name = name,
                    streamUrl = "http://127.0.0.1:1/$name.ts",
                    hidden = hidden,
                ),
            ),
        )
        return stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
            .last { it.name == name }
    }

    @Test
    fun `a request waits for its consumer and the newest one wins`() {
        LiveCompanion.navigate(RemoteNavigation.GUIDE)
        val first = LiveCompanion.navigation.value!!
        LiveCompanion.navigate(RemoteNavigation.MULTIVIEW, listOf(4L))
        val second = LiveCompanion.navigation.value!!
        assertNotEquals(first.id, second.id)

        // A consumer that handled the older request must not clear the newer one.
        LiveCompanion.consumeNavigation(first.id)
        assertEquals(second, LiveCompanion.navigation.value)

        LiveCompanion.consumeNavigation(second.id)
        assertNull(LiveCompanion.navigation.value)
    }

    @Test
    fun `search carries the text and the search destination`() {
        LiveCompanion.search("la liga")
        assertEquals("la liga", LiveCompanion.search.value)
        assertEquals(RemoteNavigation.SEARCH, LiveCompanion.navigation.value?.target)

        LiveCompanion.consumeSearch("other")
        assertEquals("an unrelated consumer keeps the text", "la liga", LiveCompanion.search.value)

        LiveCompanion.consumeSearch("la liga")
        assertNull(LiveCompanion.search.value)
    }

    @Test
    fun `only allow-listed destinations map to a shell section`() {
        assertEquals(TopLevelDestination.Guide, companionSection(RemoteNavigation.GUIDE))
        assertEquals(TopLevelDestination.Live, companionSection(RemoteNavigation.LIVE))
        assertEquals(TopLevelDestination.Search, companionSection(RemoteNavigation.SEARCH))
        assertNull(companionSection(RemoteNavigation.MULTIVIEW))
        assertNull(companionSection(RemoteNavigation.BACK))
        assertNull(companionSection("http://evil"))

        // The local player shortcut is not something a peer may ask for.
        assertTrue(RemoteNavigation.PLAYER !in RemoteNavigation.ALL)
        assertTrue(RemoteNavigation.GUIDE in RemoteNavigation.ALL)
    }

    @Test
    fun `handoff finds the one permitted channel by name`() = runBlocking {
        val channel = seedChannel("LaLiga")

        assertEquals(
            HandoffMatch.Found(channel),
            handoffChannel("LaLiga", stack.catalog, stack.parentalGate),
        )
        assertEquals(
            HandoffMatch.NotFound,
            handoffChannel("Nothing like it", stack.catalog, stack.parentalGate),
        )
    }

    @Test
    fun `handoff refuses hidden channels and ambiguous names`() = runBlocking {
        seedChannel("Hidden", hidden = true)
        assertEquals(
            HandoffMatch.NotFound,
            handoffChannel("Hidden", stack.catalog, stack.parentalGate),
        )

        seedChannel("Twin")
        seedChannel("Twin")
        assertEquals(
            HandoffMatch.Ambiguous,
            handoffChannel("Twin", stack.catalog, stack.parentalGate),
        )
    }

    @Test
    fun `handoff honours the parental lock until the session unlocks it`() = runBlocking {
        stack.settings.setParentalPin("1234")
        val locked = stack.db.catalogDao().insertCategory(
            Category(playlistId = playlistId, name = "Locked", kind = StreamKind.LIVE, locked = true),
        )
        val channel = seedChannel("Premium", categoryId = locked)

        assertEquals(
            HandoffMatch.NotFound,
            handoffChannel("Premium", stack.catalog, stack.parentalGate),
        )

        stack.parentalGate.revealCategories()
        assertEquals(
            HandoffMatch.Found(channel),
            handoffChannel("Premium", stack.catalog, stack.parentalGate),
        )
    }

    @Test
    fun `multiview resolution prefers the shared name over a colliding local id`() = runBlocking {
        // Ids are rows of one device: the phone's "Other" may be the TV's
        // "Wanted". A supplied name wins, or the TV zaps to the wrong channel.
        val other = seedChannel("Other")
        val wanted = seedChannel("Wanted")

        val command = RemoteCommand(RemoteActions.MULTIVIEW, streamId = other.id, name = "Wanted")
        assertEquals(wanted, resolveMultiviewChannel(command, stack.catalog, stack.parentalGate))
    }

    @Test
    fun `multiview resolution refuses missing, duplicate and locked names`() = runBlocking {
        val other = seedChannel("Other")

        // A name that is not here must not silently fall back to the id hint.
        assertEquals(
            null,
            resolveMultiviewChannel(
                RemoteCommand(RemoteActions.MULTIVIEW, streamId = other.id, name = "Nope"),
                stack.catalog,
                stack.parentalGate,
            ),
        )

        seedChannel("Twin")
        seedChannel("Twin")
        assertEquals(
            null,
            resolveMultiviewChannel(
                RemoteCommand(RemoteActions.MULTIVIEW, name = "Twin"),
                stack.catalog,
                stack.parentalGate,
            ),
        )

        stack.settings.setParentalPin("1234")
        val locked = stack.db.catalogDao().insertCategory(
            Category(playlistId = playlistId, name = "Locked", kind = StreamKind.LIVE, locked = true),
        )
        seedChannel("Premium", categoryId = locked)
        assertEquals(
            null,
            resolveMultiviewChannel(
                RemoteCommand(RemoteActions.MULTIVIEW, streamId = other.id, name = "Premium"),
                stack.catalog,
                stack.parentalGate,
            ),
        )
    }

    @Test
    fun `multiview resolution never reads a raw url`() = runBlocking {
        seedChannel("Wanted")
        val command = RemoteCommand(RemoteActions.MULTIVIEW, url = "http://127.0.0.1:1/Wanted.ts")
        assertEquals(null, resolveMultiviewChannel(command, stack.catalog, stack.parentalGate))
    }

    @Test
    fun `a hand-off is only done when the matching stream actually plays`() {
        val waiting = LocalStartStep(targetSeen = false, outcome = null)

        // The old stream playing before the switch is not stale: it is not the target yet.
        val old = localStartStep(7L, waiting, currentStreamId = 3L, playing = true, failed = false)
        assertFalse(old.targetSeen)
        assertEquals(null, old.outcome)

        // The target stream is here but paused: still nothing.
        val switched = localStartStep(7L, old, currentStreamId = 7L, playing = false, failed = false)
        assertTrue(switched.targetSeen)
        assertEquals(null, switched.outcome)

        // Only real playback is a success.
        assertEquals(
            LocalStart.PLAYING,
            localStartStep(7L, switched, currentStreamId = 7L, playing = true, failed = false).outcome,
        )
        // A player that fails after the switch refuses.
        assertEquals(
            LocalStart.FAILED,
            localStartStep(7L, switched, currentStreamId = 7L, playing = false, failed = true).outcome,
        )
        // The viewer switching away refuses.
        assertEquals(
            LocalStart.STALE,
            localStartStep(7L, switched, currentStreamId = 9L, playing = true, failed = false).outcome,
        )
    }

    @Test
    fun `a hand-off refuses a peer that stopped, zapped or was replaced`() {
        val expected = PeerSession(deviceId = "tv", title = "LaLiga")
        val state = RemoteState(device = "TV", title = "LaLiga", playing = true)

        assertTrue(peerStillPlaying(expected, "tv", state))
        assertFalse("another device is selected", peerStillPlaying(expected, "other", state))
        assertFalse("the peer zapped", peerStillPlaying(expected, "tv", state.copy(title = "News")))
        assertFalse("the peer stopped", peerStillPlaying(expected, "tv", state.copy(playing = false)))
        assertFalse("the peer state is gone", peerStillPlaying(expected, "tv", null))
    }

    @Test
    fun `a second Multiview send replaces the open mosaic instead of stacking it`() {
        val controller = NavHostController(RuntimeEnvironment.getApplication())
        controller.navigatorProvider.addNavigator(ComposeNavigator())
        val graph = controller.createGraph(startDestination = LiveRoute) {
            composable<LiveRoute> { }
            composable<MultiviewRoute> { }
        }
        controller.graph = graph

        controller.openCompanionMultiview(listOf(1L))
        val first = controller.currentBackStack.value.single {
            it.destination.hasRoute(MultiviewRoute::class)
        }
        controller.openCompanionMultiview(listOf(2L))

        val mosaics = controller.currentBackStack.value.filter {
            it.destination.hasRoute(MultiviewRoute::class)
        }
        assertEquals("one mosaic, not a stack of stale sessions", 1, mosaics.size)
        assertNotEquals(
            "the new selection needs a fresh session, not the stale one",
            first.id,
            mosaics.single().id,
        )
        assertEquals(
            listOf(2L),
            decodeMultiviewStreamIds(mosaics.single().toRoute<MultiviewRoute>().streamIds),
        )
    }
}
