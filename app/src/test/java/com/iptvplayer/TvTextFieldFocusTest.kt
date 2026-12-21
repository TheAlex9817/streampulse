package com.iptvplayer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.ui.PinInputField
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.feature.playlists.PlaylistField
import com.iptvplayer.feature.search.SearchField
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * D-pad focus across text fields on Android TV.
 *
 * Compose text fields consume directional keys for the caret, even when
 * read-only, so a television viewer who lands on a field has no way out unless
 * the field hands navigation back and offers a way to finish editing.
 *
 * A television is driven by a remote, but Robolectric starts in touch input
 * mode, where clickable focus targets are not focusable. The TV content
 * therefore runs in keyboard input mode, as the app's other TV tests do; no
 * production behaviour is involved.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvTextFieldFocusTest {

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

    private fun editable(expected: Boolean) =
        SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, expected)

    private fun setSandwich() {
        compose.setContent {
            TvContent {
                Column {
                    Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Above") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Left") }
                        PlaylistField("List", {}, "Name", modifier = Modifier.width(180.dp))
                        Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Right") }
                    }
                    Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Below") }
                }
            }
        }
    }

    @Test
    fun `tv text field leaves with the d-pad when it is not editing`() {
        setSandwich()
        val field = compose.onNodeWithText("List")
        field.requestFocus()
        field.assertIsFocused()

        field.performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Below").assertIsFocused()

        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithText("Above").assertIsFocused()

        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText("Left").assertIsFocused()

        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Right").assertIsFocused()
    }

    @Test
    fun `tv text field enters with OK and leaves editing with a direction`() {
        setSandwich()
        val field = compose.onNodeWithText("List")
        field.requestFocus()
        field.assert(editable(false))

        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(editable(true))

        field.performKeyInput { pressKey(Key.DirectionDown) }
        field.assert(editable(false))
        compose.onNodeWithText("Below").assertIsFocused()
    }

    @Test
    fun `tv text field leaves editing with back and keeps focus`() {
        setSandwich()
        val field = compose.onNodeWithText("List")
        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(editable(true))

        field.performKeyInput { pressKey(Key.Back) }
        field.assert(editable(false))
        field.assertIsFocused()
    }

    @Test
    fun `tv text field keeps caret keys while editing`() {
        setSandwich()
        val field = compose.onNodeWithText("List")
        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(editable(true))

        field.performKeyInput { pressKey(Key.DirectionLeft) }
        field.assertIsFocused()
        field.assert(editable(true))

        field.performKeyInput { pressKey(Key.DirectionRight) }
        field.assertIsFocused()
        field.assert(editable(true))
    }

    @Test
    fun `tv pin field does not open for typing just on focus`() {
        compose.setContent {
            TvContent {
                Column {
                    PinInputField("", {}, false, Modifier.testTag("pin"))
                    Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Below") }
                }
            }
        }
        val field = compose.onNodeWithTag("pin")
        field.requestFocus()
        field.assert(editable(false))

        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(editable(true))

        field.performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Below").assertIsFocused()
    }

    @Test
    fun `tv search field does not open for typing just on focus`() {
        compose.setContent {
            TvContent {
                Column {
                    SearchField("News", {}, {})
                    Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Below") }
                }
            }
        }
        val field = compose.onNodeWithText("News")
        field.requestFocus()
        field.assert(editable(false))

        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(editable(true))

        field.performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Below").assertIsFocused()
    }

    @Test
    fun `tv search clear icon keeps its OK action`() {
        var cleared = 0
        compose.setContent {
            TvContent {
                Column {
                    SearchField("News", {}, { cleared++ })
                    Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Below") }
                }
            }
        }
        val clear = compose.onNodeWithContentDescription("Close")
        clear.requestFocus()
        clear.assertIsFocused()
        clear.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, cleared) }
    }

    @Test
    fun `phone pin field stays editable immediately`() {
        compose.setContent {
            IptvTheme(isTv = false) {
                PinInputField("", {}, false, Modifier.testTag("pin"))
            }
        }
        compose.onNodeWithTag("pin").assert(editable(true))
    }
}
