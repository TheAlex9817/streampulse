package com.iptvplayer.feature.remote

import android.os.Looper
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.core.remote.CompanionNotice
import com.iptvplayer.core.remote.LiveCompanion
import com.iptvplayer.core.remote.RemoteActions
import com.iptvplayer.core.remote.RemoteCommand
import com.iptvplayer.core.remote.RemoteDevice
import com.iptvplayer.core.remote.RemoteNavigation
import com.iptvplayer.core.remote.RemoteServer
import com.iptvplayer.core.remote.RemoteState
import com.iptvplayer.core.remote.RemoteTarget
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The companion half of the controller screen: a chosen channel goes to the
 * peer's Multiview, and a hand-off only stops the peer once this phone has the
 * stream. The peer is a real PIN-protected server on loopback.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemoteViewModelTest {

    private lateinit var stack: TestStack
    private var server: RemoteServer? = null
    private val controlled = CopyOnWriteArrayList<Pair<String, Long?>>()
    private val companionCommands = CopyOnWriteArrayList<RemoteCommand>()
    private val stoppedWhilePlaying = CopyOnWriteArrayList<Long?>()

    @Before
    fun setUp() {
        LiveCompanion.reset()
        stack = TestStack()
    }

    @After
    fun tearDown() {
        server?.stop()
        LiveCompanion.reset()
        stack.close()
    }

    private fun target(title: String, playing: Boolean = true) = object : RemoteTarget {
        override fun state() = RemoteState(
            device = "Salón",
            title = title,
            playing = playing,
            positionMs = 20_000,
            kind = StreamKind.LIVE.name,
        )

        override fun play(url: String, name: String, kind: String) = true

        override fun control(action: String, positionMs: Long?): Boolean {
            controlled += action to positionMs
            if (action == RemoteActions.STOP) {
                // What the phone was playing when the peer was allowed to stop.
                stoppedWhilePlaying += stack.playbackSession.stream.value?.id
            }
            return true
        }

        override fun companion(command: RemoteCommand): Boolean {
            companionCommands += command
            return true
        }
    }

    private fun startPeer(title: String, playing: Boolean = true): RemoteDevice {
        val started = RemoteServer("127.0.0.1", "1234", target(title, playing))
            .also { server = it }
        val url = started.start()!!
        return RemoteDevice(id = "peer", name = "Salón", baseUrl = url)
    }

    /**
     * Forces the session player's status, like PlaybackServiceTest does: a
     * loopback URL never decodes, and these tests are about the decision, not
     * about the decoder.
     */
    @Suppress("UNCHECKED_CAST")
    private fun publishPlayerStatus(status: PlaybackStatus) {
        val iptv = stack.playbackSession.player.value ?: return
        val field = IptvPlayer::class.java.getDeclaredField("_state")
        field.isAccessible = true
        val flow = field.get(iptv) as MutableStateFlow<PlayerState>
        flow.value = flow.value.copy(status = status)
    }

    private fun viewModel() = RemoteViewModel(
        context = RuntimeEnvironment.getApplication(),
        playbackSession = stack.playbackSession,
        catalog = stack.catalog,
        parentalGate = stack.parentalGate,
    )

    private suspend fun seedChannel(name: String): Stream {
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "live:$name",
                    name = name,
                    streamUrl = "http://127.0.0.1:1/$name.ts",
                ),
            ),
        )
        return stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
            .last { it.name == name }
    }

    private suspend fun connect(viewModel: RemoteViewModel, device: RemoteDevice) {
        viewModel.select(device)
        viewModel.setPin("1234")
        viewModel.connect()
        assertTrue("the loopback peer must answer", awaitCondition { viewModel.connected.value })
    }

    @Test
    fun `bring to phone stops the peer only after matching playback`() = runBlocking {
        val channel = seedChannel("LaLiga")
        val viewModel = viewModel()
        try {
            connect(viewModel, startPeer("LaLiga"))

            viewModel.bringToPhone()
            assertTrue(awaitCondition { stack.playbackSession.stream.value?.id == channel.id })
            assertTrue(awaitCondition { stack.playbackSession.player.value != null })
            assertTrue(
                "publishing the stream id is not playback yet",
                controlled.none { it.first == RemoteActions.STOP },
            )

            // The loopback URL never decodes: report the state a real decoder
            // would, until the hand-off acts on it.
            assertTrue(
                awaitCondition {
                    if (viewModel.notice.value == CompanionNotice.HANDED_OFF) {
                        true
                    } else {
                        publishPlayerStatus(PlaybackStatus.Playing)
                        false
                    }
                },
            )
            assertEquals(listOf(channel.id), stoppedWhilePlaying)
            assertEquals(RemoteNavigation.PLAYER, LiveCompanion.navigation.value?.target)
            assertEquals(listOf(channel.id), LiveCompanion.navigation.value?.streamIds)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a failing local start leaves the peer playing`() = runBlocking {
        val channel = seedChannel("LaLiga")
        val viewModel = viewModel()
        try {
            connect(viewModel, startPeer("LaLiga"))

            viewModel.bringToPhone()
            assertTrue(awaitCondition { stack.playbackSession.stream.value?.id == channel.id })
            assertTrue(awaitCondition { stack.playbackSession.player.value != null })

            assertTrue(
                awaitCondition {
                    if (viewModel.notice.value == CompanionNotice.HANDOFF_FAILED) {
                        true
                    } else {
                        publishPlayerStatus(PlaybackStatus.Failed("no source"))
                        false
                    }
                },
            )
            assertTrue(
                "a failed phone player must not stop the peer",
                controlled.none { it.first == RemoteActions.STOP },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a peer that changed during the hand-off is not stopped`() = runBlocking {
        val channel = seedChannel("LaLiga")
        val viewModel = viewModel()
        try {
            connect(viewModel, startPeer("LaLiga"))

            viewModel.bringToPhone()
            assertTrue(awaitCondition { stack.playbackSession.stream.value?.id == channel.id })
            assertTrue(awaitCondition { stack.playbackSession.player.value != null })

            // The user picks another device while the phone is starting.
            viewModel.select(RemoteDevice(id = "other", name = "Kitchen", baseUrl = "http://127.0.0.1:1"))
            assertTrue(
                awaitCondition {
                    if (viewModel.notice.value == CompanionNotice.PEER_CHANGED) {
                        true
                    } else {
                        publishPlayerStatus(PlaybackStatus.Playing)
                        false
                    }
                },
            )
            assertTrue(
                "a stale hand-off must not stop the peer",
                controlled.none { it.first == RemoteActions.STOP },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `bring to phone leaves the peer playing when the channel is not here`() = runBlocking {
        val viewModel = viewModel()
        try {
            connect(viewModel, startPeer("A channel this phone does not have"))

            viewModel.bringToPhone()

            assertTrue(awaitCondition { viewModel.notice.value == CompanionNotice.CHANNEL_NOT_FOUND })
            assertTrue(
                "a failed hand-off must not stop the peer",
                controlled.none { it.first == RemoteActions.STOP },
            )
            assertEquals(null, LiveCompanion.navigation.value)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a chosen channel is sent to the peer's multiview`() = runBlocking {
        val channel = seedChannel("LaLiga")
        val viewModel = viewModel()
        try {
            connect(viewModel, startPeer("Something else"))

            viewModel.setChannelQuery("LaLiga")
            shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
            assertTrue(
                "the picker lists the permitted channel",
                awaitCondition { viewModel.channelResults.value.any { it.id == channel.id } },
            )

            viewModel.sendToMultiview(channel)

            assertTrue(
                "the peer receives the channel, not a URL",
                awaitCondition {
                    companionCommands.any {
                        it.action == RemoteActions.MULTIVIEW && it.streamId == channel.id
                    }
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    /**
     * Like [awaitCondition], but advances the looper's clock: the hand-off
     * timeout is a coroutine delay, and a paused looper never lets it fire.
     */
    private fun awaitWithClock(timeoutMs: Long = 5_000, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() >= deadline) return false
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        return true
    }

    @Test
    fun `a paused local match is not a hand-off and never stops the peer`() = runBlocking {
        val channel = seedChannel("LaLiga")
        val viewModel = viewModel()
        try {
            // The same channel is already here, but paused: publishing its id
            // again is not "it started".
            stack.playbackSession.startStream(channel.id)
            assertTrue(awaitCondition { stack.playbackSession.stream.value?.id == channel.id })
            assertTrue(awaitCondition { stack.playbackSession.player.value != null })
            publishPlayerStatus(PlaybackStatus.Paused)
            assertTrue(awaitCondition { !stack.playbackSession.playing.value })

            connect(viewModel, startPeer("LaLiga"))

            viewModel.bringToPhone()

            assertTrue(
                "notice=${viewModel.notice.value}",
                awaitWithClock { viewModel.notice.value == CompanionNotice.HANDOFF_FAILED },
            )
            assertTrue(
                "a paused stream is not a hand-off",
                controlled.none { it.first == RemoteActions.STOP },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
