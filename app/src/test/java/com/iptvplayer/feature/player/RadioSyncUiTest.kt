package com.iptvplayer.feature.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.data.model.RadioStation
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.ui.theme.IptvTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The radio panel on a television: a catalog picker with a real focus order,
 * 48 dp targets, and the half-second delay controls with their bounds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RadioSyncUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val stations = listOf(
        RadioStation(id = "cope", name = "Cope", streamUrl = "https://cope.test/live.mp3"),
        RadioStation(id = "marca", name = "Radio Marca", streamUrl = "https://marca.test/live.mp3"),
        RadioStation(id = "sevilla", name = "Radio Sevilla", streamUrl = "https://sevilla.test/live.mp3"),
    )

    /**
     * Robolectric starts in touch input mode, where clickable focus targets are
     * not focusable. A television is driven by a remote, so the test provides a
     * keyboard input mode instead of changing any production behaviour.
     */
    private val keyboardInput = object : InputModeManager {
        override val inputMode: InputMode get() = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode): Boolean = true
    }

    @Composable
    private fun TvContent(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalInputModeManager provides keyboardInput) {
            IptvTheme(isTv = true) { content() }
        }
    }

    private fun setDialog(
        active: RadioStation? = null,
        delayMs: Int = 0,
        waitingForPicture: Boolean = false,
        error: String? = null,
        onStart: (RadioStation) -> Unit = {},
        onStop: () -> Unit = {},
        onDelay: (Int) -> Unit = {},
        onDismiss: () -> Unit = {},
    ) {
        compose.setContent {
            TvContent {
                RadioSyncDialog(
                    stations = stations,
                    activeStation = active,
                    delayMs = delayMs,
                    waitingForPicture = waitingForPicture,
                    error = error,
                    onStart = onStart,
                    onStop = onStop,
                    onDelay = onDelay,
                    onDismiss = onDismiss,
                )
            }
        }
    }

    @Test
    fun `the picker lists the catalog and starts the chosen station`() {
        var started: RadioStation? = null
        setDialog(onStart = { started = it })

        stations.forEach { compose.onNodeWithText(it.name).assertIsDisplayed() }
        compose.onNodeWithText("Radio Marca").performClick()

        assertEquals("marca", started?.id)
    }

    @Test
    fun `the station list takes the TV focus and moves with the D-pad`() {
        setDialog()
        compose.waitForIdle()

        compose.onNodeWithText("Cope").assertIsFocused()
        compose.onNodeWithText("Cope").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        compose.onNodeWithText("Radio Marca").assertIsFocused()
    }

    @Test
    fun `station rows and delay controls keep 48 dp targets`() {
        setDialog(active = stations[0], delayMs = 1_000)
        compose.waitForIdle()

        compose.onNodeWithText("Cope").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Decrease delay").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Increase delay").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `the delay steps by half seconds and stops at the shortest`() {
        var requested: Int? = null
        setDialog(active = stations[0], delayMs = 0, onDelay = { requested = it })
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Decrease delay").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Increase delay").assertIsEnabled().performClick()

        assertEquals(500, requested)
    }

    @Test
    fun `the delay stops at the longest`() {
        var requested: Int? = null
        setDialog(active = stations[0], delayMs = 30_000, onDelay = { requested = it })
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Increase delay").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Decrease delay").assertIsEnabled().performClick()

        assertEquals(29_500, requested)
    }

    @Test
    fun `the delay controls are disabled until a station is on`() {
        setDialog()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Decrease delay").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Increase delay").assertIsNotEnabled()
    }

    @Test
    fun `the active station is marked and can be stopped`() {
        var stopped = false
        setDialog(active = stations[1], delayMs = 1_000, onStop = { stopped = true })
        compose.waitForIdle()

        compose.onNodeWithText("Now").assertIsDisplayed()
        compose.onNodeWithText("Stop radio").performClick()

        assertTrue(stopped)
    }

    @Test
    fun `the panel explains why a station could not play`() {
        setDialog(active = null, error = "The stream could not be reached.")
        compose.waitForIdle()

        compose.onNodeWithText("The stream could not be reached.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Increase delay").assertIsNotEnabled()
    }

    @Test
    fun `the error notice repeats the failure over the video`() {
        compose.setContent {
            TvContent {
                RadioSyncErrorNotice("The stream format is not supported.")
            }
        }

        compose.onNodeWithText("The stream format is not supported.").assertIsDisplayed()
    }

    @Test
    fun `the hud shows the station, the delay and the hold`() {
        compose.setContent {
            TvContent {
                RadioSyncHud(station = stations[0], delayMs = 1_500, waitingForPicture = true)
            }
        }

        compose.onNodeWithText("Cope").assertIsDisplayed()
        compose.onNodeWithText("1.5 s").assertIsDisplayed()
        compose.onNodeWithText("paused").assertIsDisplayed()
    }

    /** The existing player menu keeps its shape: the radio entry is live-only. */
    @Test
    fun `the radio entry of the player menu follows the stream kind`() {
        val kind = mutableStateOf(StreamKind.LIVE)
        val stream = Stream(
            playlistId = 1,
            uid = "noir",
            name = "Cinema Noir HD",
            streamUrl = "",
            channelNumber = 3,
        )
        val position = MutableStateFlow(0L)
        compose.setContent {
            TvContent {
                PlayerOverlay(
                    menus = PlayerMenus(), stream = stream.copy(kind = kind.value),
                    episode = null, seriesTitle = null, streamQuality = null, now = null,
                    next = null, playing = true, aspectRatio = AspectRatioMode.Fit,
                    canZap = true, canPick = true, isRecording = false, onRecord = {},
                    audioTracks = emptyList(), textTracks = emptyList(),
                    onSelectAudio = {}, onSelectText = {}, onAddSubtitle = {},
                    speed = 1f, sleepMinutes = null, onSpeed = {}, onSleep = {},
                    audioDelayMs = 0, hardwareDecoding = true, onAudioDelay = {},
                    onHardwareDecoding = {}, videoSharpening = false,
                    onVideoSharpening = {}, positionFlow = position,
                    bufferedPositionFlow = position, onSeek = {}, isLive = true,
                    seekable = false, timeshiftEdgeMs = 0, onGoLive = {},
                    mainControlFocus = FocusRequester(), onBack = {}, onPrevious = {},
                    onPlayPause = {}, onNext = {}, onChannels = {}, onAspectRatio = {},
                    onInfo = {}, onEnterPip = {}, onAddFloating = {}, replayWindow = null,
                    casting = false, onReplay = {}, replayNotice = null,
                )
            }
        }

        compose.onNodeWithContentDescription("Speed").performClick()
        compose.onNodeWithText("Radio").assertIsDisplayed()
        compose.runOnIdle { kind.value = StreamKind.MOVIE }
        compose.onNodeWithText("Radio").assertDoesNotExist()
    }

    @Test
    fun `the radio panel keeps focus on its delay controls over the player overlay`() {
        val stream = Stream(
            playlistId = 1,
            uid = "noir",
            name = "Cinema Noir HD",
            streamUrl = "",
            channelNumber = 3,
        )
        val position = MutableStateFlow(0L)
        val catalog = listOf(
            RadioStation(id = "cope", name = "COPE", streamUrl = "https://cope.test/live.mp3"),
            RadioStation(id = "ser", name = "Cadena SER", streamUrl = "https://ser.test/live.mp3"),
            RadioStation(id = "marca", name = "Radio Marca", streamUrl = "https://marca.test/live.mp3"),
            RadioStation(id = "sevilla", name = "Radio Sevilla", streamUrl = "https://sevilla.test/live.mp3"),
        )
        compose.setContent {
            TvContent {
                Box(Modifier.fillMaxSize()) {
                    PlayerOverlayLayer(visible = true, focusEnabled = false) {
                        PlayerOverlay(
                            menus = PlayerMenus(), stream = stream, episode = null, seriesTitle = null,
                            streamQuality = null, now = null, next = null, playing = true,
                            aspectRatio = AspectRatioMode.Fit, canZap = true, canPick = true,
                            isRecording = false, onRecord = {}, audioTracks = emptyList(),
                            textTracks = emptyList(), onSelectAudio = {}, onSelectText = {},
                            onAddSubtitle = {}, speed = 1f, sleepMinutes = null, onSpeed = {},
                            onSleep = {}, audioDelayMs = 0, hardwareDecoding = true, onAudioDelay = {},
                            onHardwareDecoding = {}, videoSharpening = false, onVideoSharpening = {},
                            positionFlow = position, bufferedPositionFlow = position, onSeek = {},
                            isLive = true, seekable = false, timeshiftEdgeMs = 0, onGoLive = {},
                            mainControlFocus = FocusRequester(), onBack = {}, onPrevious = {},
                            onPlayPause = {}, onNext = {}, onChannels = {}, onAspectRatio = {},
                            onInfo = {}, onEnterPip = {}, onAddFloating = {}, replayWindow = null,
                            casting = false, onReplay = {}, replayNotice = null,
                        )
                    }
                    RadioSyncDialog(
                        stations = catalog,
                        activeStation = catalog[1],
                        delayMs = 0,
                        waitingForPicture = false,
                        onStart = {},
                        onStop = {},
                        onDelay = {},
                        onDismiss = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Cadena SER").assertIsFocused()
        repeat(2) {
            compose.onNodeWithText(if (it == 0) "Cadena SER" else "Radio Marca")
                .performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitForIdle()
        }
        compose.onNodeWithText("Radio Sevilla").assertIsFocused()
        compose.onNodeWithText("Radio Sevilla").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Increase delay").assertIsFocused()
    }
}
