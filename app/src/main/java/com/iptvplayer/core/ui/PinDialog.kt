package com.iptvplayer.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.iptvplayer.core.R
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.theme.AppRadius

/**
 * The parental PIN prompt, used wherever a locked surface is opened.
 *
 * The check stays with the caller: this dialog only collects and clears the
 * field, so the same prompt serves the channel list and the settings screen.
 */
@Composable
fun PinDialog(
    title: String,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
    wrong: Boolean = false,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                PinInputField(
                    value = pin,
                    onValueChange = { pin = it },
                    isError = wrong,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (wrong) {
                    Text(
                        text = stringResource(R.string.parental_wrong_pin),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(modifier = Modifier.controlFocus(), onClick = { onSubmit(pin) }) {
                    Text(stringResource(R.string.parental_unlock))
                }
                TextButton(modifier = Modifier.controlFocus(), onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        },
    )
}

/** The masked PIN field shared by the dialog and the Settings screen. */
@Composable
internal fun PinInputField(
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean,
    modifier: Modifier = Modifier,
    maxLength: Int = 8,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { next ->
            if (next.length <= maxLength && next.all { it.isDigit() }) onValueChange(next)
        },
        singleLine = true,
        isError = isError,
        visualTransformation = passwordMask(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = modifier.controlFocus(AppRadius.MdShape),
    )
}
