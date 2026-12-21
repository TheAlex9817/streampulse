package com.iptvplayer.core.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import com.iptvplayer.core.ui.theme.LocalIsTv

/**
 * One text field for both form factors.
 *
 * A phone gets an ordinary [OutlinedTextField]. A television gets a field that
 * is read-only until the viewer presses OK: the D-pad then navigates between
 * fields instead of being eaten by the caret, and Up, Down or Back finish
 * editing and hand focus back. Without this a remote cannot leave a field,
 * because Compose text fields consume directional keys even when read-only.
 */
@Composable
internal fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
) {
    if (!LocalIsTv.current) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            textStyle = textStyle,
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            supportingText = supportingText,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            shape = shape,
            colors = colors,
        )
        return
    }

    var editing by remember { mutableStateOf(false) }
    // This field's own focus only, not hasFocus: a focused trailing icon keeps
    // its own OK handling.
    var focused by remember { mutableStateOf(false) }
    // The release of the key that started editing must not reach the now
    // editable field, or its ImeAction (Next, Done) fires immediately.
    var swallowEnterRelease by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val stopEditing = {
        editing = false
        swallowEnterRelease = false
        keyboard?.hide()
    }

    // Only show: hiding on first composition would dismiss the keyboard of
    // another field on the same screen.
    LaunchedEffect(editing) {
        if (editing) keyboard?.show()
    }

    // A television IME closes itself on its own Back or Done, so the app may
    // never see that key. Only a close after the IME was actually seen counts:
    // on first composition, and in tests with no IME, it is never visible and
    // editing must not cancel itself.
    val imeVisible = WindowInsets.isImeVisible
    var imeSeen by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible, editing) {
        if (!editing) {
            imeSeen = false
        } else if (imeVisible) {
            imeSeen = true
        } else if (imeSeen) {
            stopEditing()
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .onFocusChanged { state ->
                focused = state.isFocused
                if (!state.isFocused && editing) stopEditing()
            }
            .onPreviewKeyEvent { event ->
                if (!focused) return@onPreviewKeyEvent false
                val down = event.type == KeyEventType.KeyDown
                val confirm = event.key == Key.Enter ||
                    event.key == Key.NumPadEnter ||
                    event.key == Key.DirectionCenter
                val direction = when (event.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionLeft -> FocusDirection.Left
                    Key.DirectionRight -> FocusDirection.Right
                    else -> null
                }
                val exit = event.key == Key.Back || event.key == Key.Escape
                if (!editing) {
                    when {
                        // Consume both edges so the caret never eats navigation.
                        direction != null -> {
                            if (down) focusManager.moveFocus(direction)
                            true
                        }
                        // Consume both edges so a read-only field cannot fire
                        // its ImeAction before editing starts.
                        confirm -> {
                            if (down) {
                                editing = true
                                swallowEnterRelease = true
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    when {
                        // Consume the release too: Back must not dismiss the
                        // dialog underneath. A second Back passes through.
                        exit -> {
                            if (!down) stopEditing()
                            true
                        }
                        // Single-line: a direction finishes editing and moves
                        // on. Multiline keeps Up/Down for the caret.
                        direction != null && singleLine &&
                            event.key != Key.DirectionLeft && event.key != Key.DirectionRight -> {
                            if (down) {
                                stopEditing()
                                focusManager.moveFocus(direction)
                            }
                            true
                        }
                        confirm && down -> {
                            // A lost KeyUp (the IME took focus) must not
                            // swallow a later ImeAction.
                            swallowEnterRelease = false
                            false
                        }
                        confirm && !down && swallowEnterRelease -> {
                            swallowEnterRelease = false
                            true
                        }
                        // Left/right move the caret and Enter runs the
                        // ImeAction: both belong to the field while editing.
                        else -> false
                    }
                }
            },
        enabled = enabled,
        readOnly = !editing,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        shape = shape,
        colors = colors,
    )
}
