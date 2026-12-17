package com.iptvplayer.feature.player

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.StreamInfo
import com.iptvplayer.core.ui.theme.IptvTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h400dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun eachMenuSuspendsTheCountdownAndDismissalStartsAFreshOne() {
        val menus = PlayerMenus()
        var timeouts = 0
        compose.setContent { ControlsTimeout(menus, 0) { timeouts++ } }
        for (menu in listOf(menus.cast, menus.tracks, menus.options, menus.overflow)) {
            compose.runOnIdle { menu.value = true }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(7_000)
            compose.runOnIdle { assertEquals(0, timeouts) }
            compose.runOnIdle { menu.value = false }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(4_000)
            compose.runOnIdle { assertEquals(0, timeouts) }
        }
        compose.mainClock.advanceTimeBy(600)
        compose.runOnIdle { assertEquals(1, timeouts) }
    }

    @Test
    fun channelIdentitySurvivesGuideUpdates() {
        val now = mutableStateOf<EpgProgram?>(null)
        val stream = Stream(playlistId = 1, uid = "news", name = "News", streamUrl = "", channelNumber = 7)
        val position = MutableStateFlow(0L)
        val menus = PlayerMenus()
        val focus = FocusRequester()
        compose.setContent {
            IptvTheme {
                PlayerOverlay(
                    menus = menus, stream = stream, episode = null, seriesTitle = null,
                    streamQuality = "1080p", now = now.value, next = null, playing = true,
                    aspectRatio = AspectRatioMode.Fit, canZap = true, canPick = true,
                    isRecording = false, onRecord = {}, audioTracks = emptyList(),
                    textTracks = emptyList(), onSelectAudio = {}, onSelectText = {},
                    onAddSubtitle = {}, speed = 1f, sleepMinutes = null, onSpeed = {},
                    onSleep = {}, audioDelayMs = 0, hardwareDecoding = true, onAudioDelay = {},
                    onHardwareDecoding = {}, videoSharpening = false, onVideoSharpening = {},
                    positionFlow = position, bufferedPositionFlow = position, onSeek = {},
                    isLive = true, seekable = false, timeshiftEdgeMs = 0, onGoLive = {},
                    mainControlFocus = focus, onBack = {}, onPrevious = {}, onPlayPause = {},
                    onNext = {}, onChannels = {}, onAspectRatio = {}, onInfo = {},
                    onEnterPip = {}, onAddFloating = {},
                )
            }
        }
        fun assertIdentity() {
            compose.onNodeWithText("News").assertIsDisplayed()
            compose.onNodeWithText("Channel 7", substring = true).assertIsDisplayed()
        }
        assertIdentity()
        compose.onNodeWithText("1080p").assertIsDisplayed()
        compose.runOnIdle {
            now.value = EpgProgram(playlistId = 1, xmltvChannelId = "news", title = "Headlines",
                startUtc = 0, endUtc = 3600000)
        }
        assertIdentity()
        compose.onNodeWithText("Headlines").assertIsDisplayed()
    }

    @Test
    fun infoKeepsCloseFocusedWhileScrollingAndDismissesOnOk() {
        val open = mutableStateOf(true)
        compose.setContent {
            IptvTheme(isTv = true) {
                if (open.value) InfoPanel(StreamInfo(), true, null, 0) { open.value = false }
            }
        }
        compose.onNode(isDialog()).assertExists()
        val close = compose.onNodeWithText("Close")
        close.assertIsFocused()
        compose.onNodeWithText("Live stream").assertIsNotDisplayed()
        close.performKeyInput { repeat(14) { pressKey(Key.DirectionDown) } }
        compose.onNodeWithText("Live stream").assertIsDisplayed()
        close.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNode(isDialog()).assertDoesNotExist()
    }
}
