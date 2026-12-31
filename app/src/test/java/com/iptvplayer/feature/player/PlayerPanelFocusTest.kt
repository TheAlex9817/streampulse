package com.iptvplayer.feature.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.StreamInfo
import com.iptvplayer.core.data.model.RadioStation
import com.iptvplayer.core.ui.theme.IptvTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerPanelFocusTest {

    @get:Rule
    val compose = createComposeRule()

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

    private val stream = Stream(
        playlistId = 1,
        uid = "noir",
        name = "Cinema Noir HD",
        streamUrl = "",
        channelNumber = 3,
        kind = StreamKind.LIVE,
    )

    private val radioStations = listOf(
        RadioStation(id = "cope", name = "Cope", streamUrl = "https://cope.test/live.mp3"),
    )

    @Test
    fun `initial focus lands on the main control on tv`() {
        var visible by mutableStateOf(true)
        val mainControlFocus = FocusRequester()
        val channelsFocus = FocusRequester()
        val infoFocus = FocusRequester()
        val optionsFocus = FocusRequester()
        val position = MutableStateFlow(0L)
        compose.setContent {
            TvContent {
                Box(Modifier.fillMaxSize()) {
                    PlayerOverlayLayer(visible = visible, focusEnabled = true) {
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
                            mainControlFocus = mainControlFocus, channelsFocus = channelsFocus,
                            infoFocus = infoFocus, optionsFocus = optionsFocus,
                            requestInitialFocus = false, onBack = {}, onPrevious = {},
                            onPlayPause = {}, onNext = {}, onChannels = {}, onAspectRatio = {},
                            onInfo = {}, onEnterPip = {}, onAddFloating = {}, replayWindow = null,
                            casting = false, onReplay = {}, replayNotice = null,
                        )
                    }
                    PlayerPanelFocusRestorer(
                        isTv = true, channelListOpen = false, infoOpen = false, radioOpen = false,
                        overlayVisible = visible, mainControlFocus = mainControlFocus,
                        channelsFocus = channelsFocus, infoFocus = infoFocus, optionsFocus = optionsFocus,
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pause").assertIsFocused()
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        compose.runOnIdle { visible = true }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pause").assertIsFocused()
    }

    @Test
    fun `dismissing the channel list restores focus to the channels button`() {
        var channelListOpen by mutableStateOf(false)
        val mainControlFocus = FocusRequester()
        val channelsFocus = FocusRequester()
        val infoFocus = FocusRequester()
        val optionsFocus = FocusRequester()
        val position = MutableStateFlow(0L)
        compose.setContent {
            TvContent {
                Box(Modifier.fillMaxSize()) {
                    PlayerOverlayLayer(visible = !channelListOpen, focusEnabled = !channelListOpen) {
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
                            mainControlFocus = mainControlFocus, channelsFocus = channelsFocus,
                            infoFocus = infoFocus, optionsFocus = optionsFocus,
                            requestInitialFocus = false, onBack = {}, onPrevious = {},
                            onPlayPause = {}, onNext = {},
                            onChannels = { channelListOpen = true }, onAspectRatio = {},
                            onInfo = {}, onEnterPip = {}, onAddFloating = {}, replayWindow = null,
                            casting = false, onReplay = {}, replayNotice = null,
                        )
                    }
                    if (channelListOpen) {
                        ChannelOverlay(
                            entries = emptyList(), currentId = null, title = "Channels",
                            isTv = true, onSelect = {}, onDismiss = { channelListOpen = false },
                        )
                    }
                    PlayerPanelFocusRestorer(
                        isTv = true, channelListOpen = channelListOpen, infoOpen = false,
                        radioOpen = false, overlayVisible = !channelListOpen,
                        mainControlFocus = mainControlFocus, channelsFocus = channelsFocus,
                        infoFocus = infoFocus, optionsFocus = optionsFocus,
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pause").assertIsFocused()
        compose.onNodeWithContentDescription("Channels").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Close").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Channels").assertIsFocused()
    }

    @Test
    fun `dismissing info restores focus to the info button`() {
        var infoOpen by mutableStateOf(false)
        val mainControlFocus = FocusRequester()
        val channelsFocus = FocusRequester()
        val infoFocus = FocusRequester()
        val optionsFocus = FocusRequester()
        val position = MutableStateFlow(0L)
        compose.setContent {
            TvContent {
                Box(Modifier.fillMaxSize()) {
                    PlayerOverlayLayer(visible = true, focusEnabled = !infoOpen) {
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
                            mainControlFocus = mainControlFocus, channelsFocus = channelsFocus,
                            infoFocus = infoFocus, optionsFocus = optionsFocus,
                            requestInitialFocus = false, onBack = {}, onPrevious = {},
                            onPlayPause = {}, onNext = {}, onChannels = {}, onAspectRatio = {},
                            onInfo = { infoOpen = true }, onEnterPip = {}, onAddFloating = {},
                            replayWindow = null, casting = false, onReplay = {}, replayNotice = null,
                        )
                    }
                    if (infoOpen) {
                        InfoPanel(info = StreamInfo(), isLive = true, decoderName = null,
                            droppedFrames = 0, onDismiss = { infoOpen = false })
                    }
                    PlayerPanelFocusRestorer(
                        isTv = true, channelListOpen = false, infoOpen = infoOpen, radioOpen = false,
                        overlayVisible = true, mainControlFocus = mainControlFocus,
                        channelsFocus = channelsFocus, infoFocus = infoFocus, optionsFocus = optionsFocus,
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pause").assertIsFocused()
        compose.onNodeWithContentDescription("Stream info").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Close").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Stream info").assertIsFocused()
    }

    @Test
    fun `dismissing radio restores focus to the options button`() {
        var radioOpen by mutableStateOf(false)
        val mainControlFocus = FocusRequester()
        val channelsFocus = FocusRequester()
        val infoFocus = FocusRequester()
        val optionsFocus = FocusRequester()
        val position = MutableStateFlow(0L)
        compose.setContent {
            TvContent {
                Box(Modifier.fillMaxSize()) {
                    PlayerOverlayLayer(visible = true, focusEnabled = !radioOpen) {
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
                            mainControlFocus = mainControlFocus, channelsFocus = channelsFocus,
                            infoFocus = infoFocus, optionsFocus = optionsFocus,
                            requestInitialFocus = false, onBack = {}, onPrevious = {},
                            onPlayPause = {}, onNext = {}, onChannels = {}, onAspectRatio = {},
                            onInfo = {}, onEnterPip = {}, onAddFloating = {}, replayWindow = null,
                            casting = false, onReplay = {}, replayNotice = null,
                            radioSummary = null, onRadio = { radioOpen = true },
                        )
                    }
                    if (radioOpen) {
                        RadioSyncDialog(
                            stations = radioStations, activeStation = null, delayMs = 0,
                            waitingForPicture = false, onStart = {}, onStop = {}, onDelay = {},
                            onDismiss = { radioOpen = false },
                        )
                    }
                    PlayerPanelFocusRestorer(
                        isTv = true, channelListOpen = false, infoOpen = false, radioOpen = radioOpen,
                        overlayVisible = true, mainControlFocus = mainControlFocus,
                        channelsFocus = channelsFocus, infoFocus = infoFocus, optionsFocus = optionsFocus,
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pause").assertIsFocused()
        // Open the options menu and choose Radio.
        compose.onNodeWithContentDescription("Speed").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sync a radio station").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Close").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Speed").assertIsFocused()
    }
}
