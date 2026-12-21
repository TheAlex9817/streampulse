package com.iptvplayer.feature.settings

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.iptvplayer.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Guards the Settings feedback: no left rail on a wide screen, a search that
 * filters and opens sections, and one horizontal rhythm across the row types.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openSettings() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
    }

    // positionInRoot, not boundsInRoot: a row below the fold is clipped to an
    // empty bounds, but its real start is still reported.
    private fun leftOf(text: String): Float =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `wide settings has no section rail and keeps the capped centred form`() {
        openSettings()
        // The rail repeated every section title; a header must now be the only
        // node with that text.
        listOf("Appearance", "Playback", "Backup & restore", "Maintenance").forEach { title ->
            assertEquals(
                "$title must be one section header, not a rail entry too",
                1,
                compose.onAllNodesWithText(title).fetchSemanticsNodes().size,
            )
        }
        val density = compose.activity.resources.displayMetrics.density
        val field = compose.onNodeWithTag("settings_search").fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "search must stay inside the 680 dp form, bounds=$field",
            field.width <= 680f * density + 1f,
        )
        assertEquals("the form must stay centred", root.center.x, field.center.x, 1f)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `tv search field edits only after OK and leaves editing with a direction`() {
        openSettings()
        val notEditable = SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, false)
        val field = compose.onNodeWithTag("settings_search")
        field.requestFocus()
        field.assert(notEditable)

        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, true))

        field.performKeyInput { pressKey(Key.DirectionDown) }
        field.assert(notEditable)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
    fun `search filters and opens matching sections and clearing restores them`() {
        openSettings()
        compose.onNodeWithText("Appearance").assertExists()
        compose.onNodeWithTag("settings_search").performTextInput("subtitle")
        compose.waitForIdle()
        compose.onNodeWithText("Playback").assertIsDisplayed()
        compose.onNodeWithText("Appearance").assertDoesNotExist()
        // A matching section opens itself while the query is there.
        compose.onNodeWithText("Subtitles").assertExists()
        compose.onNodeWithTag("settings_search").performTextClearance()
        compose.waitForIdle()
        compose.onNodeWithText("Appearance").assertExists()
        compose.onNodeWithText("Subtitles").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
    fun `search with no match says so`() {
        openSettings()
        compose.onNodeWithTag("settings_search").performTextInput("zzzz")
        compose.waitForIdle()
        compose.onNodeWithText("No results", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Playback").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `wide rows share one horizontal start`() {
        openSettings()
        compose.onNodeWithText("Playback").performClick()
        compose.onNodeWithText("Appearance").performClick()
        compose.waitForIdle()
        // One switch, option, slider and accent row, all in expanded sections.
        val start = leftOf("Theme")
        assertEquals("option row", start, leftOf("Primary colour"), 0.5f)
        assertEquals("switch row", start, leftOf("Night mode"), 0.5f)
        assertEquals("slider row", start, leftOf("Buffer"), 0.5f)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
    fun `phone rows share one horizontal start`() {
        openSettings()
        compose.onNodeWithText("Appearance").performClick()
        compose.waitForIdle()
        val start = leftOf("Theme")
        assertEquals("option row", start, leftOf("Primary colour"), 0.5f)
        assertEquals("switch row", start, leftOf("Night mode"), 0.5f)
    }

    @Test
    fun `matching ignores case and accents`() {
        assertTrue(matchesSettingsQuery("CAFE", "Café", emptyList()))
        assertTrue(matchesSettingsQuery("subtitulos", "Playback", listOf("Subtítulos")))
        assertFalse(matchesSettingsQuery("vpn", "Playback", listOf("Subtitles")))
    }

    @Test
    fun `matching finds a row label inside its section`() {
        assertTrue(matchesSettingsQuery("night", "Appearance", listOf("Night mode")))
        assertTrue(matchesSettingsQuery("appearance", "Appearance", emptyList()))
    }
}
