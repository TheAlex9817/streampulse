package com.iptvplayer.feature.player

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.iptvplayer.core.player.SourceStats
import com.iptvplayer.core.player.StreamInfo
import com.iptvplayer.core.ui.theme.IptvTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SourceHistoryPanelTest {

    @get:Rule
    val compose = createComposeRule()

    private val entries = listOf(
        SourceHistoryEntry(
            index = 0,
            stats = SourceStats(
                plays = 3,
                interruptions = 1,
                failures = 0,
                width = 1920,
                height = 1080,
                bitrateBps = 8_000_000,
            ),
        ),
        SourceHistoryEntry(index = 1, stats = null),
    )

    @Test
    fun `live info exposes per-source stability`() {
        val open = mutableStateOf(true)
        compose.setContent {
            IptvTheme(isTv = true) {
                if (open.value) {
                    InfoPanel(
                        info = StreamInfo(),
                        isLive = true,
                        decoderName = null,
                        droppedFrames = 0,
                        sourceHistory = entries,
                    ) { open.value = false }
                }
            }
        }
        compose.onNodeWithText("Close").performKeyInput {
            repeat(30) { pressKey(Key.DirectionDown) }
        }
        compose.onNodeWithText("Source stability").assertIsDisplayed()
    }

    @Test
    fun `source history shows counts quality and empty state per source`() {
        compose.setContent {
            IptvTheme(isTv = true) {
                SourceHistorySection(entries = entries)
            }
        }
        compose.onNodeWithText("Source stability").assertIsDisplayed()
        compose.onNodeWithText("Primary").assertIsDisplayed()
        compose.onNodeWithText("Alternative 1").assertIsDisplayed()
        compose.onNodeWithText(
            "Plays 3 · Interruptions 1 · Failures 0 · Quality 1080p · 8.0 Mbps",
        ).assertIsDisplayed()
        compose.onNodeWithText("No playback observations yet").assertIsDisplayed()
    }

    @Test
    fun `vod info never shows live source stability`() {
        val open = mutableStateOf(true)
        compose.setContent {
            IptvTheme(isTv = true) {
                if (open.value) {
                    InfoPanel(
                        info = StreamInfo(),
                        isLive = false,
                        decoderName = null,
                        droppedFrames = 0,
                        sourceHistory = listOf(SourceHistoryEntry(0, SourceStats(plays = 1))),
                    ) { open.value = false }
                }
            }
        }
        compose.onNodeWithText("Source stability").assertDoesNotExist()
    }
}
