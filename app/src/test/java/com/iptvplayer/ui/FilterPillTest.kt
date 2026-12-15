package com.iptvplayer.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.feature.common.FilterPill
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared filter pill on the design system: label, optional icon, click. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilterPillTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a filter pill shows its label and reports clicks`() {
        var clicked = 0
        compose.setContent {
            IptvTheme {
                FilterPill(
                    label = "News",
                    selected = true,
                    onClick = { clicked++ },
                )
            }
        }

        compose.onNodeWithText("News").assertIsDisplayed().performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun `an icon pill keeps the same label and click contract`() {
        var clicked = false
        compose.setContent {
            IptvTheme {
                FilterPill(
                    label = "Favourites",
                    selected = false,
                    icon = Icons.Outlined.StarBorder,
                    onClick = { clicked = true },
                )
            }
        }

        compose.onNodeWithText("Favourites").assertIsDisplayed().performClick()
        assertEquals(true, clicked)
    }
}
