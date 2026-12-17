package com.iptvplayer.feature.profiles

import androidx.compose.foundation.layout.FlowRow
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.modifier.filledButtonFocus
import com.iptvplayer.core.ui.modifier.minTouchTarget
import com.iptvplayer.core.ui.theme.AppRadius

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Profile

@Composable
fun ProfilePickerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfilePickerViewModel = hiltViewModel(),
) {
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var editingPin by remember { mutableStateOf<Profile?>(null) }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = stringResource(R.string.profiles_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(16.dp))
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(profiles, key = { it.id }) { profile ->
                ProfileRow(
                    profile = profile,
                    onUse = { viewModel.setActive(profile.id) },
                    onSetDefault = { viewModel.setDefault(profile.id) },
                    onSetPin = { editingPin = profile },
                    onDelete = { viewModel.delete(profile.id) },
                )
            }
        }
        Button(
            onClick = { showAdd = true },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .filledButtonFocus(),
        ) {
            Text(stringResource(R.string.profiles_add))
        }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().controlFocus()) {
            Text(stringResource(R.string.action_back))
        }
    }

    if (showAdd) {
        AddProfileDialog(
            onConfirm = { name, pin ->
                viewModel.add(name, pin)
                showAdd = false
            },
            onDismiss = { showAdd = false },
        )
    }

    editingPin?.let { profile ->
        SetPinDialog(
            profile = profile,
            onConfirm = { pin ->
                viewModel.setPin(profile.id, pin)
                editingPin = null
            },
            onDismiss = { editingPin = null },
        )
    }
}

@Composable
internal fun ProfileRow(
    profile: Profile,
    onUse: () -> Unit,
    onSetDefault: () -> Unit,
    onSetPin: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        ProfileIdentity(profile)
        FlowRow {
            val action = Modifier.minTouchTarget().controlFocus()
            TextButton(onClick = onUse, modifier = action) {
                Text(stringResource(R.string.profiles_use))
            }
            TextButton(onClick = onSetDefault, modifier = action) {
                Text(stringResource(R.string.profiles_set_default))
            }
            TextButton(onClick = onSetPin, modifier = action) {
                Text(stringResource(R.string.profiles_set_pin))
            }
            TextButton(onClick = onDelete, modifier = action) {
                Text(stringResource(R.string.action_delete))
            }
        }
    }
}

@Composable
private fun ProfileIdentity(profile: Profile) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Filled.Person,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (profile.isDefault) stringResource(R.string.profiles_default)
                else if (profile.pin != null) stringResource(R.string.profiles_pin_set)
                else stringResource(R.string.profiles_no_pin),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AddProfileDialog(
    onConfirm: (String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profiles_add)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.profiles_name)) },
                    modifier = Modifier.fillMaxWidth().controlFocus(AppRadius.MdShape),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pin = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.profiles_pin)) },
                    modifier = Modifier.fillMaxWidth().controlFocus(AppRadius.MdShape),
                )
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.controlFocus(),
                enabled = pin.isEmpty() || pin.length == 4,
                onClick = { onConfirm(name, pin.takeIf { it.length == 4 }) },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.controlFocus()) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun SetPinDialog(
    profile: Profile,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf(profile.pin.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profiles_set_pin)) },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pin = it },
                singleLine = true,
                label = { Text(stringResource(R.string.profiles_pin)) },
                modifier = Modifier.fillMaxWidth().controlFocus(AppRadius.MdShape),
            )
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.controlFocus(),
                enabled = pin.isEmpty() || pin.length == 4,
                onClick = { onConfirm(pin.takeIf { it.length == 4 }) },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.controlFocus()) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
