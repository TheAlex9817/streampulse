package com.iptvplayer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.data.prefs.AccentColor
import com.iptvplayer.core.data.model.Profile
import com.iptvplayer.feature.profiles.ProfileRow
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.components.PosterCard
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.feature.live.ChannelRow
import com.iptvplayer.feature.playlists.PlaylistField
import com.iptvplayer.feature.search.FilterPills
import com.iptvplayer.feature.search.SearchField
import com.iptvplayer.feature.search.SearchFilter
import com.iptvplayer.feature.settings.AccentRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ControlsAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    private fun target(label: String) = compose.onNodeWithContentDescription(label)
        .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    @Test fun iconPill() {
        var taps = 0
        compose.setContent { IptvTheme { IconPill(Icons.Outlined.StarBorder, "Star", { taps++ }) } }
        target("Star").performClick()
        assertEquals(1, taps)
    }

    @Test fun posterFavourite() {
        var taps = 0
        compose.setContent {
            IptvTheme { PosterCard("Film", null, { error("Opened poster") }, onToggleFavourite = { taps++ }) }
        }
        target("Favourite").performClick()
        assertEquals(1, taps)
    }

    @Test fun channelFavourite() {
        var taps = 0
        compose.setContent {
            IptvTheme {
                ChannelRow("News", null, 1, null, { error("Tuned channel") }, onToggleFavourite = { taps++ })
            }
        }
        target("Favourite").performClick()
        assertEquals(1, taps)
    }

    @Test fun searchClear() {
        var taps = 0
        compose.setContent { IptvTheme { SearchField("News", {}, { taps++ }) } }
        target("Close").performClick()
        assertEquals(1, taps)
    }

    @Test fun narrowFilters() {
        var selected = SearchFilter.All
        compose.setContent {
            IptvTheme {
                Box(Modifier.width(220.dp)) { FilterPills(selected, { selected = it }, 1, 2, 3) }
            }
        }
        compose.onNodeWithText("Movies and series (3)").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(SearchFilter.Media, selected)
    }

    @Test fun accentChoices() {
        var selected = AccentColor.Emerald
        compose.setContent { IptvTheme { AccentRow("Accent", selected, true) { selected = it } } }
        target("Emerald").assertIsSelected()
        target("Monochrome").assertIsNotSelected().performClick()
        assertEquals(AccentColor.Mono, selected)
    }

    @Test fun tvEditingRequiresOk() {
        compose.setContent { IptvTheme(isTv = true) { PlaylistField("List", {}, "Name") } }
        val field = compose.onNodeWithText("List")
        field.requestFocus().assertIsFocused().assert(SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, false))
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, true))
    }

    @Test fun phoneEditingIsImmediate() {
        compose.setContent { IptvTheme(isTv = false) { PlaylistField("List", {}, "Name") } }
        compose.onNodeWithText("List").assert(SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, true))
    }

    @Test fun narrowProfileActions() {
        val actions = mutableListOf<String>()
        compose.setContent {
            IptvTheme {
                Box(Modifier.width(240.dp)) {
                    ProfileRow(
                        Profile(name = "Alex"),
                        { actions += "Use" },
                        { actions += "Set default" },
                        { actions += "Set PIN" },
                        { actions += "Delete" },
                    )
                }
            }
        }
        compose.onNodeWithText("Alex").assertIsDisplayed()
        val labels = listOf("Use", "Set default", "Set PIN", "Delete")
        labels.forEach {
            compose.onNodeWithText(it).assertIsDisplayed().assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp).performClick()
        }
        assertEquals(labels, actions)
    }
}
