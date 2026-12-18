package com.iptvplayer.feature.player

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import com.iptvplayer.core.ui.theme.IptvTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The replay window is presentation only, but it must show the right second
 * and always offer a way out: a second decoder with no visible close action is
 * a window the viewer cannot dismiss.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h400dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InstantReplayWindowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theWindowNamesItsLengthAndClosesOnDemand() {
        val context = RuntimeEnvironment.getApplication()
        val exo = ExoPlayer.Builder(context).build()
        val shown = mutableStateOf(true)
        var closed = 0
        try {
            compose.setContent {
                IptvTheme(isTv = true) {
                    if (shown.value) {
                        InstantReplayWindow(
                            seconds = 15,
                            player = exo,
                            positionFlow = MutableStateFlow(12_000L),
                            startMs = 10_000L,
                            endMs = 25_000L,
                            onClose = { closed++ },
                            // The player sizes the window like a floating one;
                            // full width would be taller than a TV screen.
                            modifier = Modifier.width(320.dp),
                        )
                    }
                }
            }
            compose.onNodeWithText("Replay 15 s").assertIsDisplayed()
            compose.onNodeWithContentDescription("Close replay")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            compose.runOnIdle { assertEquals(1, closed) }
        } finally {
            compose.runOnIdle { shown.value = false }
            compose.waitForIdle()
            exo.release()
        }
    }

    @Test
    fun theProgressFollowsTheReplayPosition() {
        val context = RuntimeEnvironment.getApplication()
        val exo = ExoPlayer.Builder(context).build()
        val position = MutableStateFlow(10_000L)
        val shown = mutableStateOf(true)
        try {
            compose.setContent {
                IptvTheme(isTv = true) {
                    if (shown.value) {
                        InstantReplayWindow(
                            seconds = 15,
                            player = exo,
                            positionFlow = position,
                            startMs = 10_000L,
                            endMs = 25_000L,
                            onClose = {},
                            modifier = Modifier.width(320.dp),
                        )
                    }
                }
            }
            fun progress(): Float = compose
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
                .onFirst()
                .fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo]
                .current

            compose.runOnIdle { assertEquals(0f, progress(), 0.001f) }
            compose.runOnIdle { position.value = 17_500L }
            compose.waitForIdle()
            compose.runOnIdle { assertEquals(0.5f, progress(), 0.001f) }
        } finally {
            compose.runOnIdle { shown.value = false }
            compose.waitForIdle()
            exo.release()
        }
    }
}
