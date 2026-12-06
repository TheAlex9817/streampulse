package com.iptvplayer.core.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.R

/**
 * A simple four-digit PIN entry dialog. [onConfirm] receives the entered PIN
 * (or null if the user cleared it); [onCancel] dismisses without changes.
 */
@Composable
fun PinDialog(
    title: String,
    onConfirm: (String?) -> Unit,
    onCancel: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pin = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            // An empty field means "no PIN" (an explicit clear); a partial one
            // must never be saved, because null would silently wipe the stored
            // PIN.
            TextButton(
                enabled = pin.isEmpty() || pin.length == 4,
                onClick = { onConfirm(pin.takeIf { it.length == 4 }) },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
