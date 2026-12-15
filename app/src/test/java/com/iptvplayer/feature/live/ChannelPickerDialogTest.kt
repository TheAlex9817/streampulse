package com.iptvplayer.feature.live

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.ui.theme.IptvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared picker dialog shown by Multiview and the floating windows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChannelPickerDialogTest {

    @get:Rule
    val compose = createComposeRule()

    private val stream = Stream(
        id = 1L,
        playlistId = 1L,
        kind = StreamKind.LIVE,
        uid = "live:1",
        name = "News",
        streamUrl = "http://host/1.ts",
    )

    @Test
    fun `the dialog shows its title and picks a result`() {
        var picked: Stream? = null
        compose.setContent {
            IptvTheme {
                ChannelPickerDialog(
                    title = "Pick a channel",
                    query = "",
                    results = listOf(stream),
                    onQueryChange = {},
                    onPick = { picked = it },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("Pick a channel").assertIsDisplayed()
        compose.onNodeWithText("News").assertIsDisplayed().performClick()
        assertEquals("live:1", picked?.uid)
    }
}
