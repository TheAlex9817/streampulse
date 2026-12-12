package com.iptvplayer.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.PillTab
import com.iptvplayer.core.ui.theme.IptvTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The UI harness the screens were missing: Compose under Robolectric, with real
 * semantics. It starts with the design-system pieces every screen is built from.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposeHarnessTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `an empty state shows its title and message`() {
        compose.setContent {
            IptvTheme {
                EmptyState(title = "Nothing here", message = "Add a playlist to start")
            }
        }

        compose.onNodeWithText("Nothing here").assertIsDisplayed()
        compose.onNodeWithText("Add a playlist to start").assertIsDisplayed()
    }

    @Test
    fun `a pill tab reports the click and shows its label`() {
        var clicked = false
        compose.setContent {
            IptvTheme {
                PillTab(
                    icon = Icons.Outlined.LiveTv,
                    label = "Guide",
                    selected = false,
                    onClick = { clicked = true },
                )
            }
        }

        compose.onNodeWithText("Guide").assertIsDisplayed().performClick()
        assertTrue(clicked)
    }
}
