package com.iptvplayer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.input.ImeAction
import com.iptvplayer.core.ui.TvTextField
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.theme.IptvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Edge paths of the shared television text field: OK release handling, IME
 * actions, keyboard visibility, Escape, multiline and focus loss.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvTextFieldDpadProbeTest {

    @get:Rule
    val compose = createComposeRule()

    private val keyboardInput = object : InputModeManager {
        override val inputMode: InputMode get() = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode): Boolean = true
    }

    @Composable
    private fun Tv(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalInputModeManager provides keyboardInput) {
            IptvTheme(isTv = true) { content() }
        }
    }

    private fun editable(expected: Boolean) =
        SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, expected)

    private class FakeKeyboard : SoftwareKeyboardController {
        var shows = 0
        var hides = 0
        override fun show() {
            shows++
        }
        override fun hide() {
            hides++
        }
    }

    @Test
    fun `enter starts editing and its release does not fire the ime action`() {
        var actions = 0
        compose.setContent {
            Tv {
                TvTextField(
                    "x",
                    {},
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { actions++ }),
                    modifier = Modifier.controlFocus().testTag("f"),
                )
            }
        }
        val field = compose.onNodeWithTag("f")
        field.requestFocus()
        field.performKeyInput { pressKey(Key.Enter) }
        field.assert(editable(true))
        compose.runOnIdle { assertEquals(0, actions) }
        field.performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(1, actions) }
    }

    @Test
    fun `escape and up finish editing`() {
        compose.setContent {
            Tv {
                Column {
                    Button(onClick = {}, modifier = Modifier.controlFocus()) { Text("Above") }
                    TvTextField(
                        "x",
                        {},
                        singleLine = true,
                        modifier = Modifier.controlFocus().testTag("f"),
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("f")
        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.performKeyInput { pressKey(Key.Escape) }
        field.assert(editable(false))
        field.assertIsFocused()
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.performKeyInput { pressKey(Key.DirectionUp) }
        field.assert(editable(false))
        compose.onNodeWithText("Above").assertIsFocused()
    }

    @Test
    fun `multiline keeps down for the caret`() {
        compose.setContent {
            Tv {
                TvTextField(
                    "one\ntwo",
                    {},
                    singleLine = false,
                    modifier = Modifier.controlFocus().testTag("f"),
                )
            }
        }
        val field = compose.onNodeWithTag("f")
        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.performKeyInput { pressKey(Key.DirectionDown) }
        field.assert(editable(true))
        field.assertIsFocused()
    }

    @Test
    fun `losing focus finishes editing`() {
        compose.setContent {
            Tv {
                Column {
                    TvTextField(
                        "x",
                        {},
                        singleLine = true,
                        modifier = Modifier.controlFocus().testTag("a"),
                    )
                    Button(onClick = {}, modifier = Modifier.controlFocus().testTag("b")) {
                        Text("B")
                    }
                }
            }
        }
        val field = compose.onNodeWithTag("a")
        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        field.assert(editable(true))
        compose.onNodeWithTag("b").requestFocus()
        field.assert(editable(false))
    }

    @Test
    fun `keyboard is not hidden on composition or focus`() {
        val keyboard = FakeKeyboard()
        compose.setContent {
            Tv {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    TvTextField(
                        "x",
                        {},
                        singleLine = true,
                        modifier = Modifier.controlFocus().testTag("f"),
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("f")
        compose.runOnIdle { assertEquals(0, keyboard.hides) }
        field.requestFocus()
        compose.runOnIdle { assertEquals(0, keyboard.hides) }
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, keyboard.shows) }
        field.performKeyInput { pressKey(Key.DirectionDown) }
        compose.runOnIdle { assertEquals(1, keyboard.hides) }
    }

    @Test
    fun `back is consumed while editing and bubbles after`() {
        val bubbled = mutableListOf<Key>()
        compose.setContent {
            Tv {
                Column(Modifier.onKeyEvent {
                    bubbled += it.key
                    false
                }) {
                    TvTextField(
                        "x",
                        {},
                        singleLine = true,
                        modifier = Modifier.controlFocus().testTag("f"),
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("f")
        field.requestFocus()
        bubbled.clear()
        field.performKeyInput { pressKey(Key.Back) }
        compose.runOnIdle { assertTrue(bubbled.contains(Key.Back)) }
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        bubbled.clear()
        field.performKeyInput { pressKey(Key.Back) }
        field.assert(editable(false))
        compose.runOnIdle { assertTrue(bubbled.isEmpty()) }
    }
}
