package com.iptvplayer

import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.lifecycle.Lifecycle
import androidx.media3.common.MediaItem
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvplayer.core.data.prefs.PlaybackEngine
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.playback.NowPlaying
import com.iptvplayer.core.playback.PlaybackHandle
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.PlaybackAttempt
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.castSource
import com.iptvplayer.core.player.timeshift.TimeshiftSession
import com.iptvplayer.core.remote.RemoteActions
import com.iptvplayer.core.remote.RemoteCommand
import com.iptvplayer.core.remote.RemoteProtocol
import com.iptvplayer.core.sync.LanAddress
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * G5/G6 on-device verification of app-scoped playback ownership: background
 * audio through [PlaybackService]/MediaSession, remote control through
 * [com.iptvplayer.core.remote.RemoteControlManager] and the owner token,
 * Cast using the original upstream URL while the timeshift proxy is active,
 * PiP on the player route, and the player route surviving activity recreation.
 */
@RunWith(AndroidJUnit4::class)
class PlaybackSessionDeviceTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val playlistIds = ArrayList<Long>()
    private var upstream: LocalTsServer? = null
    private var scenario: ActivityScenario<MainActivity>? = null
    private var activity: MainActivity? = null

    private val app: IptvApplication get() = DeviceSupport.app()
    private val session get() = DeviceSupport.session()

    @Before
    fun setUp() {
        DeviceSupport.stopSessionAndClearHandle()
        DeviceSupport.onMain { DeviceSupport.pipController().setInPip(false) }
        runBlocking {
            app.settings.setBackgroundAudio(false)
            app.settings.setTimeshiftEnabled(true)
            app.settings.setTimeshiftStorage(TimeshiftStorage.Disk)
            app.settings.setTimeshiftMb(128)
            app.settings.setPlaybackEngine(PlaybackEngine.Media3)
            app.remoteControl.setEnabled(false)
        }
    }

    @After
    fun tearDown() {
        runBlocking { runCatching { app.remoteControl.setEnabled(false) } }
        DeviceSupport.await(5_000) {
            !app.remoteControl.status.value.enabled && app.remoteControl.status.value.url == null
        }
        DeviceSupport.stopSessionAndClearHandle()
        val activeScenario = scenario
        scenario = null
        activity = null
        activeScenario?.close()
        DeviceSupport.onMain { DeviceSupport.pipController().setInPip(false) }
        upstream?.stop()
        upstream = null
        playlistIds.forEach { id -> runCatching { DeviceSupport.deletePlaylist(id) } }
        playlistIds.clear()
        runBlocking {
            app.settings.setBackgroundAudio(false)
            app.settings.setTimeshiftEnabled(true)
            app.settings.setPlaybackEngine(PlaybackEngine.Media3)
        }
    }

    private fun fixtureAsset(): ByteArray =
        InstrumentationRegistry.getInstrumentation().context.assets.open("timeshift.ts")
            .use { it.readBytes() }

    private fun launchPlayerRoute(streamId: Long) {
        val context = DeviceSupport.targetContext()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("iptvplayer://play/$streamId")).apply {
            setClass(context, MainActivity::class.java)
        }
        val launched = ActivityScenario.launch<MainActivity>(intent)
        scenario = launched
        launched.onActivity { activity = it }
    }

    private fun currentActivity(): MainActivity =
        requireNotNull(activity) { "activity was not launched" }

    private fun playWhenReady(): Boolean =
        DeviceSupport.onMainResult { session.player.value?.activePlayer?.playWhenReady == true }

    private fun awaitPlayerRoute(streamId: Long) {
        // Drive the Compose test clock while waiting: the nav-host LaunchedEffect
        // and the player screen start only advance when the rule is idling.
        compose.waitUntil(timeoutMillis = 20_000) {
            session.stream.value?.id == streamId && session.player.value != null
        }
    }

    /**
     * A route check that survives the overlay's auto-hide timer: pausing keeps
     * the controls (and their Back affordance) on screen.
     */
    private fun awaitPlayerOverlay() {
        DeviceSupport.onMain { session.pause() }
        compose.waitUntil(timeoutMillis = 15_000) {
            runCatching {
                compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
    }

    @Test
    fun backgroundAudioKeepsServiceMediaSessionAndOwnerWhileActivityIsBackgrounded() {
        val server = LocalTsServer(fixtureAsset(), continuous = true).also {
            upstream = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(2) { index ->
            server.url("/background-${index + 1}.ts")
        }
        playlistIds.add(playlistId)
        runBlocking {
            app.settings.setBackgroundAudio(true)
            app.settings.setTimeshiftEnabled(false)
        }

        launchPlayerRoute(channels[0].id)
        awaitPlayerRoute(channels[0].id)
        val player = session.player.value!!
        DeviceSupport.awaitOrFail("session did not load its zap list") {
            session.channelList.value.size >= 2
        }
        DeviceSupport.awaitOrFail("PlaybackService did not become foreground") {
            DeviceSupport.playbackServiceRunningForeground()
        }
        DeviceSupport.awaitOrFail("playback notification did not appear") {
            DeviceSupport.playbackNotification() != null
        }
        val notification = DeviceSupport.playbackNotification()!!
        @Suppress("DEPRECATION")
        val token = notification.extras
            ?.getParcelable<MediaSession.Token>(DeviceSupport.MEDIA_SESSION_EXTRA)
        assertNotNull("notification must expose the active MediaSession token", token)
        val mediaToken = token!!

        val ownerActions = PlaybackHandle.actions
        assertNotNull("session must own the playback handle", ownerActions)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)

        val controller = MediaController(app, mediaToken)
        DeviceSupport.awaitOrFail("MediaSession never published its state") {
            controller.playbackState != null
        }
        val state = controller.playbackState!!
        assertTrue(
            "media session must expose transport actions",
            state.actions and PlaybackState.ACTION_PLAY != 0L &&
                state.actions and PlaybackState.ACTION_PAUSE != 0L &&
                state.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
        )
        assertEquals(
            channels[0].displayName,
            controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
        )
        DeviceSupport.awaitOrFail("player never started playing before backgrounding", 20_000) {
            session.transport.value.isPlaying
        }

        // Leave the app: the foreground service and media session must keep the
        // same session-owned player alive instead of pausing or releasing it.
        DeviceSupport.onMain { currentActivity().moveTaskToBack(true) }
        DeviceSupport.awaitOrFail("activity did not leave the foreground") {
            DeviceSupport.onMainResult { currentActivity().lifecycle.currentState } !=
                Lifecycle.State.RESUMED
        }
        DeviceSupport.awaitOrFail("background playback stopped") {
            session.transport.value.isPlaying &&
                session.player.value === player &&
                PlaybackHandle.playing.value
        }
        assertSame("same session player after backgrounding", player, session.player.value)
        assertSame("same handle owner after backgrounding", ownerActions, PlaybackHandle.actions)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)
        assertTrue(
            "foreground service stopped in background",
            DeviceSupport.playbackServiceRunningForeground(),
        )
        assertNotNull("media notification disappeared in background", DeviceSupport.playbackNotification())

        // MediaSession transport commands go through the active session owner.
        controller.transportControls.pause()
        DeviceSupport.awaitOrFail("MediaSession pause did not reach the session") {
            !playWhenReady() &&
                !session.transport.value.isPlaying &&
                !PlaybackHandle.playing.value
        }
        assertSame(ownerActions, PlaybackHandle.actions)

        controller.transportControls.play()
        DeviceSupport.awaitOrFail("MediaSession play did not resume the session") {
            playWhenReady() &&
                session.transport.value.isPlaying &&
                PlaybackHandle.playing.value
        }
        assertSame(ownerActions, PlaybackHandle.actions)

        controller.transportControls.skipToNext()
        DeviceSupport.awaitOrFail("MediaSession skipToNext did not zap the session") {
            session.stream.value?.id == channels[1].id &&
                PlaybackHandle.nowPlaying.value?.streamId == channels[1].id
        }
        assertSame("zapping must keep the active owner token", ownerActions, PlaybackHandle.actions)
        assertSame("zapping must keep the session player", player, session.player.value)
        DeviceSupport.awaitOrFail("PlaybackService did not return after zapping") {
            DeviceSupport.playbackServiceRunningForeground()
        }
        // Pausing stopped the old service, so the zap started a fresh one with
        // its own MediaSession; wait for the replacement token before reading it.
        var restartedToken: MediaSession.Token? = null
        DeviceSupport.awaitOrFail("notification did not expose a restarted MediaSession token") {
            @Suppress("DEPRECATION")
            val token = DeviceSupport.playbackNotification()?.extras
                ?.getParcelable<MediaSession.Token>(DeviceSupport.MEDIA_SESSION_EXTRA)
            restartedToken = token
            token != null && token != mediaToken
        }
        val newController = MediaController(app, restartedToken!!)
        DeviceSupport.awaitOrFail("PlaybackService did not receive the new title") {
            newController.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ==
                channels[1].displayName
        }
    }

    @Test
    fun remoteControlHitsActiveOwnerAndStaleOwnerCannotClobber() {
        val server = LocalTsServer(fixtureAsset(), continuous = true).also {
            upstream = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(2) { index ->
            server.url("/remote-${index + 1}.ts")
        }
        playlistIds.add(playlistId)
        runBlocking {
            app.settings.setBackgroundAudio(false)
            app.settings.setTimeshiftEnabled(false)
        }

        // An older owner token installed before the session starts must become
        // inert when the session installs its own token.
        val staleNow = NowPlaying(9_999L, "Stale owner", "http://stale.invalid/live.ts", channels[0].kind)
        val staleOwner = DeviceSupport.onMainResult {
            PlaybackHandle.install(
                PlaybackHandle.Actions(play = {}, pause = {}, next = {}, previous = {}),
            ) { 987_654L }
        }
        assertTrue("stale token should start active", staleOwner.isActive)

        DeviceSupport.onMain { session.startStream(channels[0].id) }
        DeviceSupport.awaitOrFail("session did not start its player") {
            session.stream.value?.id == channels[0].id &&
                session.player.value != null &&
                session.channelList.value.size >= 2
        }
        assertFalse("older owner must be inactive after session install", staleOwner.isActive)
        val ownerActions = PlaybackHandle.actions
        assertNotNull("session must install the active owner token", ownerActions)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)

        DeviceSupport.awaitOrFail("player never reached playing", 20_000) {
            session.transport.value.isPlaying && PlaybackHandle.playing.value
        }

        runBlocking { app.remoteControl.setEnabled(true) }
        DeviceSupport.awaitOrFail("RemoteControlManager did not start its server", 15_000) {
            val status = app.remoteControl.status.value
            status.enabled && status.url != null
        }
        val remote = app.remoteControl.status.value
        val url = remote.url!!
        val pin = remote.pin
        assertTrue("remote PIN must be present", pin.length == 4)

        val (stateCode, stateBody) = remoteRequest(url, pin, RemoteProtocol.PATH_STATE)
        assertEquals(200, stateCode)
        val state = RemoteProtocol.decodeState(stateBody)
        assertNotNull("remote state body must decode: $stateBody", state)
        assertEquals(channels[0].displayName, state!!.title)
        assertTrue("remote state should report playing", state.playing)

        val (pauseCode, pauseBody) = remoteCommand(url, pin, RemoteCommand(action = RemoteActions.PAUSE))
        assertEquals(200, pauseCode)
        assertTrue("pause rejected: $pauseBody", RemoteProtocol.decodeReply(pauseBody)?.ok == true)
        DeviceSupport.awaitOrFail("remote pause did not reach the session player") {
            !playWhenReady() &&
                !session.transport.value.isPlaying &&
                !PlaybackHandle.playing.value
        }

        // Every mutation from the older token is a no-op against the session's
        // active owner token, including a late release.
        DeviceSupport.onMain {
            staleOwner.setPlaying(true)
            staleOwner.setNowPlaying(staleNow)
            staleOwner.setPositionMs { 987_654L }
            staleOwner.release()
        }
        assertFalse(staleOwner.isActive)
        assertSame("stale owner changed the active handle", ownerActions, PlaybackHandle.actions)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)
        assertNotEquals(staleNow, PlaybackHandle.nowPlaying.value)
        assertFalse("stale owner changed playing state", PlaybackHandle.playing.value)
        assertFalse("stale owner changed the position provider", PlaybackHandle.positionMs() == 987_654L)

        val (resumeCode, resumeBody) = remoteCommand(url, pin, RemoteCommand(action = RemoteActions.RESUME))
        assertEquals(200, resumeCode)
        assertTrue("resume rejected: $resumeBody", RemoteProtocol.decodeReply(resumeBody)?.ok == true)
        DeviceSupport.awaitOrFail("remote resume did not reach the session player") {
            playWhenReady() &&
                session.transport.value.isPlaying &&
                PlaybackHandle.playing.value
        }
        assertSame(ownerActions, PlaybackHandle.actions)

        val (nextCode, nextBody) = remoteCommand(url, pin, RemoteCommand(action = RemoteActions.NEXT))
        assertEquals(200, nextCode)
        assertTrue("next rejected: $nextBody", RemoteProtocol.decodeReply(nextBody)?.ok == true)
        DeviceSupport.awaitOrFail("remote next did not zap the session") {
            session.stream.value?.id == channels[1].id &&
                PlaybackHandle.nowPlaying.value?.streamId == channels[1].id
        }
        assertSame("remote command must keep the active owner", ownerActions, PlaybackHandle.actions)
        assertNotEquals(staleNow, PlaybackHandle.nowPlaying.value)

        val (nextStateCode, nextStateBody) = remoteRequest(url, pin, RemoteProtocol.PATH_STATE)
        assertEquals(200, nextStateCode)
        val nextState = RemoteProtocol.decodeState(nextStateBody)
        assertNotNull("remote state after zapping must decode: $nextStateBody", nextState)
        assertEquals(channels[1].displayName, nextState!!.title)

        val (previousCode, previousBody) =
            remoteCommand(url, pin, RemoteCommand(action = RemoteActions.PREVIOUS))
        assertEquals(200, previousCode)
        assertTrue("previous rejected: $previousBody", RemoteProtocol.decodeReply(previousBody)?.ok == true)
        DeviceSupport.awaitOrFail("remote previous did not zap back") {
            session.stream.value?.id == channels[0].id &&
                PlaybackHandle.nowPlaying.value?.streamId == channels[0].id
        }
        assertSame(ownerActions, PlaybackHandle.actions)
    }

    @Test
    fun castMediaItemUsesOriginalUpstreamWhenTimeshiftProxyIsActive() {
        val lanIp = LanAddress.localIpv4()
        assertNotNull("a non-loopback LAN address is required for the cast-source assertion", lanIp)
        val server = LocalTsServer(fixtureAsset(), host = lanIp!!, continuous = false).also {
            upstream = it
            it.start()
        }
        val upstreamUrl = server.url("/cast-channel.ts")
        assertFalse("test upstream must not be loopback", isLoopbackUrl(upstreamUrl))
        val (playlistId, channels) = DeviceSupport.seedChannels(1) { upstreamUrl }
        playlistIds.add(playlistId)
        runBlocking {
            app.settings.setBackgroundAudio(false)
            app.settings.setTimeshiftEnabled(true)
            app.settings.setTimeshiftStorage(TimeshiftStorage.Disk)
            app.settings.setTimeshiftMb(128)
        }

        DeviceSupport.onMain { session.startStream(channels[0].id) }
        DeviceSupport.awaitOrFail("session did not create the timeshift player") {
            session.stream.value?.id == channels[0].id && session.player.value != null
        }
        val player = session.player.value!!
        DeviceSupport.awaitOrFail("timeshift proxy never published a segment", 25_000) {
            val state = player.state.value
            state.timeshiftEdgeMs > 0 &&
                (state.status == PlaybackStatus.Playing || state.status == PlaybackStatus.Ended)
        }

        val timeshift = DeviceSupport.onMainResult {
            player.privateField<TimeshiftSession?>("timeshift")
        }
        assertNotNull("timeshift session must be active", timeshift)
        val source = timeshift!!.source()
        assertNotNull("timeshift source must be published", source)
        assertTrue("timeshift proxy should serve its window", source!!.servesProxy)
        assertEquals("proxy must remember the original upstream", upstreamUrl, source.upstreamUrl)
        assertTrue("proxy playlist is loopback: ${source.playlistUrl}", isLoopbackUrl(source.playlistUrl))

        val localUri = DeviceSupport.onMainResult {
            player.exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString()
        }
        assertNotNull("local player should have a media item", localUri)
        assertTrue("local player should read the loopback proxy, was $localUri", isLoopbackUrl(localUri!!))
        assertNotEquals(upstreamUrl, localUri)

        val attempt = DeviceSupport.onMainResult {
            val attempts = player.privateField<List<*>>("attempts")
            val index = player.privateField<Int>("attemptIndex")
            attempts[index] as PlaybackAttempt
        }
        assertEquals("ladder attempt must keep the upstream URL", upstreamUrl, attempt.url)

        val currentUrl = DeviceSupport.onMainResult {
            val current = player.privateField<Any>("current")
            current.privateField<String>("url")
        }
        assertEquals(upstreamUrl, currentUrl)

        val castAttempt = castSource(attempt, currentUrl)
        assertEquals("cast must use the original upstream URL", upstreamUrl, castAttempt.url)
        assertFalse("cast must never use loopback: ${castAttempt.url}", isLoopbackUrl(castAttempt.url))

        // Build the exact media item the Cast session-available callback builds.
        val castUri = DeviceSupport.onMainResult {
            val method = IptvPlayer::class.java.getDeclaredMethod(
                "buildMediaItem",
                PlaybackAttempt::class.java,
                com.iptvplayer.core.data.model.StreamKind::class.java,
            ).apply { isAccessible = true }
            val item = method.invoke(player, castAttempt, channels[0].kind) as MediaItem
            item.localConfiguration?.uri?.toString()
        }
        assertNotNull("cast media item has no URI", castUri)
        assertEquals("cast media item must point at the original upstream", upstreamUrl, castUri)
        assertFalse("cast media item must not be loopback: $castUri", isLoopbackUrl(castUri!!))
        assertEquals(Uri.parse(upstreamUrl).host, Uri.parse(castUri).host)
    }

    @Test
    fun playerRouteEntersPipWithSessionOwnedPlayer() {
        val server = LocalTsServer(fixtureAsset(), continuous = true).also {
            upstream = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(1) { index ->
            server.url("/pip-${index + 1}.ts")
        }
        playlistIds.add(playlistId)
        runBlocking {
            app.settings.setBackgroundAudio(false)
            app.settings.setTimeshiftEnabled(false)
        }

        launchPlayerRoute(channels[0].id)
        awaitPlayerRoute(channels[0].id)
        awaitPlayerOverlay()
        val player = session.player.value!!
        val ownerActions = PlaybackHandle.actions
        assertNotNull("player route must use the app-scoped owner", ownerActions)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)

        DeviceSupport.awaitOrFail("PiP parameters were not prepared", 15_000) {
            DeviceSupport.onMainResult {
                currentActivity().privateField<Any?>("pipParams") != null
            }
        }
        DeviceSupport.onMain { currentActivity().enterPip() }
        DeviceSupport.awaitOrFail("activity did not enter Picture-in-Picture", 10_000) {
            DeviceSupport.onMainResult { currentActivity().isInPictureInPictureMode }
        }
        val pipController = session.privateField<PipController>("pipController")
        DeviceSupport.awaitOrFail("PipController did not observe PiP entry") {
            pipController.state.value.inPip
        }

        assertSame("PiP must keep the session-owned player", player, session.player.value)
        assertEquals(channels[0].id, session.stream.value?.id)
        assertTrue("PiP must keep the session active", session.isActive)
        assertSame("PiP must keep the active owner token", ownerActions, PlaybackHandle.actions)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)
    }

    @Test
    fun playerRouteAndSessionOwnershipSurviveActivityRecreation() {
        val server = LocalTsServer(fixtureAsset(), continuous = true).also {
            upstream = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(1) { index ->
            server.url("/backstack-${index + 1}.ts")
        }
        playlistIds.add(playlistId)
        runBlocking {
            app.settings.setBackgroundAudio(false)
            app.settings.setTimeshiftEnabled(false)
        }

        launchPlayerRoute(channels[0].id)
        awaitPlayerRoute(channels[0].id)
        awaitPlayerOverlay()
        val player = session.player.value!!
        val ownerActions = PlaybackHandle.actions
        assertNotNull(ownerActions)

        scenario!!.recreate()
        scenario!!.onActivity { activity = it }

        awaitPlayerRoute(channels[0].id)
        awaitPlayerOverlay()
        assertSame("recreation must keep the session-owned player", player, session.player.value)
        assertEquals(channels[0].id, session.stream.value?.id)
        assertSame("recreation must keep the handle owner", ownerActions, PlaybackHandle.actions)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)
    }

    private fun remoteRequest(
        baseUrl: String,
        pin: String,
        path: String,
        body: String? = null,
    ): Pair<Int, String> {
        val connection = URL("$baseUrl$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 3_000
        connection.readTimeout = 5_000
        connection.setRequestProperty(RemoteProtocol.HEADER_PIN, pin)
        if (body != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        } else {
            connection.requestMethod = "GET"
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            code to text
        } finally {
            connection.disconnect()
        }
    }

    private fun remoteCommand(baseUrl: String, pin: String, command: RemoteCommand): Pair<Int, String> =
        remoteRequest(
            baseUrl = baseUrl,
            pin = pin,
            path = RemoteProtocol.PATH_COMMAND,
            body = RemoteProtocol.commandBody(command),
        )

    private fun isLoopbackUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host }.getOrNull()
            ?: runCatching { URL(url).host }.getOrNull()
            ?: return false
        return host == "localhost" ||
            host == "::1" ||
            host == "127.0.0.1" ||
            host.startsWith("127.")
    }
}
