package com.iptvplayer.feature.player

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.player.AspectRatioMode
import com.iptvplayer.core.player.StreamInfo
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import kotlin.math.max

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

    @Test
    fun playPauseFocusLabelMatchesThePauseState() {
        compose.setContentOverlay(playing = true)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pause").assertIsDisplayed()
        compose.onNodeWithText("Pause").assertIsDisplayed()
    }

    @Test
    fun liveOverlayShowsMeasuredQualityAlongsideTheProgramme() {
        compose.setContentOverlay(playing = true, includeProgramme = true)
        compose.waitForIdle()
        compose.onNodeWithText("Noir Marathon").assertIsDisplayed()
        compose.onNodeWithText("Next ${TimeFormat.time(NEXT_START_UTC)} · Midnight News").assertIsDisplayed()
        compose.onNodeWithText("1080p · HEVC · 4.3 Mbps").assertIsDisplayed()
        compose.onNodeWithText("Go live").assertIsDisplayed()
    }

    @Test
    fun transportActionIconsUseAVisibleTintOnTheDarkDock() {
        compose.setContentOverlay(playing = true, includeProgramme = true)
        compose.waitForIdle()
        val bounds = compose.onNodeWithContentDescription("Stream info").fetchSemanticsNode().boundsInRoot
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        var brightest = 0
        val left = bounds.left.toInt().coerceAtLeast(0)
        val top = bounds.top.toInt().coerceAtLeast(0)
        val right = bounds.right.toInt().coerceAtMost(bitmap.width)
        val bottom = bounds.bottom.toInt().coerceAtMost(bitmap.height)
        for (y in top until bottom) {
            for (x in left until right) {
                val pixel = bitmap.getPixel(x, y)
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                brightest = max(brightest, (red + green + blue) / 3)
            }
        }
        assertTrue(
            "Stream info icon is dark-on-dark on the dock (brightest sampled pixel=$brightest)",
            brightest >= 140,
        )
    }

    @Test
    fun zapOsdShowsProgressNextAndFallsBackWithoutGuide() {
        val now = System.currentTimeMillis()
        val programme = EpgProgram(
            playlistId = 1,
            xmltvChannelId = "noir",
            title = "Noir Marathon",
            startUtc = now - 15 * 60_000L,
            endUtc = now + 45 * 60_000L,
        )
        val next = EpgProgram(
            playlistId = 1,
            xmltvChannelId = "noir",
            title = "Midnight News",
            startUtc = programme.endUtc,
            endUtc = programme.endUtc + 30 * 60_000L,
        )
        val stream = Stream(
            playlistId = 1,
            uid = "noir",
            name = "Cinema Noir HD",
            streamUrl = "",
            channelNumber = 3,
        )
        val withGuide = mutableStateOf(true)
        compose.setContent {
            IptvTheme(isTv = true) {
                if (withGuide.value) {
                    ZapOsd(stream = stream, now = programme, next = next)
                } else {
                    ZapOsd(stream = stream, now = null)
                }
            }
        }
        compose.onNodeWithText("Cinema Noir HD").assertIsDisplayed()
        compose.onNodeWithText(
            "Noir Marathon  ·  ${TimeFormat.range(programme.startUtc, programme.endUtc)}",
        ).assertIsDisplayed()
        compose.onNodeWithText(
            "Next ${TimeFormat.time(next.startUtc)} · Midnight News",
        ).assertIsDisplayed()
        assertTrue(
            "zap OSD must expose programme progress",
            compose.onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            ).fetchSemanticsNodes().isNotEmpty(),
        )

        compose.runOnIdle { withGuide.value = false }
        compose.onNodeWithText("No programme information").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.setContentOverlay(
        playing: Boolean,
        includeProgramme: Boolean = false,
    ) {
        val now = mutableStateOf<EpgProgram?>(null)
        val stream = Stream(
            playlistId = 1,
            uid = "noir",
            name = "Cinema Noir HD",
            streamUrl = "",
            channelNumber = 3,
        )
        val position = MutableStateFlow(178_000L)
        val buffered = MutableStateFlow(180_000L)
        val menus = PlayerMenus()
        val focus = FocusRequester()
        if (includeProgramme) {
            now.value = EpgProgram(
                playlistId = 1,
                xmltvChannelId = "noir",
                title = "Noir Marathon",
                startUtc = NOW_START_UTC,
                endUtc = NEXT_START_UTC,
            )
        }
        setContent {
            IptvTheme(isTv = true) {
                PlayerOverlay(
                    menus = menus, stream = stream, episode = null, seriesTitle = null,
                    streamQuality = "1080p · HEVC · 4.3 Mbps", now = now.value,
                    next = if (includeProgramme) {
                        EpgProgram(
                            playlistId = 1,
                            xmltvChannelId = "noir",
                            title = "Midnight News",
                            startUtc = NEXT_START_UTC,
                            endUtc = NEXT_START_UTC + 1_800_000L,
                        )
                    } else {
                        null
                    },
                    playing = playing, aspectRatio = AspectRatioMode.Fit, canZap = true,
                    canPick = true, isRecording = false, onRecord = {},
                    audioTracks = emptyList(), textTracks = emptyList(),
                    onSelectAudio = {}, onSelectText = {}, onAddSubtitle = {},
                    speed = 1f, sleepMinutes = null, onSpeed = {}, onSleep = {},
                    audioDelayMs = 0, hardwareDecoding = true, onAudioDelay = {},
                    onHardwareDecoding = {}, videoSharpening = false,
                    onVideoSharpening = {}, positionFlow = position,
                    bufferedPositionFlow = buffered, onSeek = {}, isLive = true,
                    seekable = true, timeshiftEdgeMs = 180_000L, onGoLive = {},
                    mainControlFocus = focus, onBack = {}, onPrevious = {},
                    onPlayPause = {}, onNext = {}, onChannels = {},
                    onAspectRatio = {}, onInfo = {}, onEnterPip = {},
                    onAddFloating = {},
                )
            }
        }
    }

    private companion object {
        const val NOW_START_UTC = 1_900_000_000_000L
        const val NEXT_START_UTC = NOW_START_UTC + 3_600_000L
    }
}
