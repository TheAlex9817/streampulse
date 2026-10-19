package com.iptvplayer.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.BuildConfig
import com.iptvplayer.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.Reminder
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.ThemeMode

@Composable
fun SettingsScreen(
    onOpenProfiles: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val scope = rememberCoroutineScope()
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = viewModel.exportBackup()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                }
            }
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@launch
                    viewModel.importBackup(json)
                }
            }
        }
    }
    val reminderPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Local edit state must stay null until the user touches a field, and the
    // UI falls back to the stored value at read time: seeding a local from
    // `settings` captures the DataStore placeholder instead of the stored value.
    var pin by remember { mutableStateOf<String?>(null) }
    var bufferSeconds by remember { mutableStateOf<Float?>(null) }
    var userAgent by remember { mutableStateOf<String?>(null) }
    var audioLanguage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SettingsSection(stringResource(R.string.settings_profiles)) {
            TextButton(onClick = onOpenProfiles) {
                Text(stringResource(R.string.settings_profiles_open))
            }
        }

        SettingsSection(stringResource(R.string.settings_parental_pin)) {
            OutlinedTextField(
                value = displayedSetting(pin, settings.parentalPin),
                onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pin = it },
                singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                label = { Text(stringResource(R.string.settings_parental_pin_value)) },
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                // Skip the write when the field was not touched: Save on a
                // fresh screen must never delete the stored PIN.
                pin?.let { edited -> viewModel.setParentalPin(edited.takeIf { it.length == 4 }) }
            }) {
                Text(stringResource(R.string.action_save))
            }
        }

        SettingsSection(stringResource(R.string.settings_appearance)) {
            OptionRow(
                title = stringResource(R.string.settings_theme),
                options = listOf(
                    ThemeMode.Dark to stringResource(R.string.settings_theme_dark),
                    ThemeMode.Light to stringResource(R.string.settings_theme_light),
                    ThemeMode.System to stringResource(R.string.settings_theme_system),
                ),
                selected = settings.themeMode,
                onSelect = viewModel::setThemeMode,
            )
        }

        SettingsSection(stringResource(R.string.settings_playback)) {
            SwitchRow(
                title = stringResource(R.string.settings_hardware_decoding),
                summary = stringResource(R.string.settings_hardware_decoding_summary),
                checked = settings.useHardwareDecoding,
                onCheckedChange = viewModel::setHardwareDecoding,
            )
            SwitchRow(
                title = stringResource(R.string.settings_low_latency),
                summary = stringResource(R.string.settings_low_latency_summary),
                checked = settings.lowLatencyMode,
                onCheckedChange = viewModel::setLowLatencyMode,
            )
            val bufferValue = displayedBufferSeconds(bufferSeconds, settings.bufferSizeMs)
            SliderRow(
                title = stringResource(R.string.settings_buffer),
                summary = stringResource(R.string.settings_buffer_summary),
                value = bufferValue,
                valueLabel = stringResource(
                    R.string.settings_buffer_value,
                    String.format("%.1f", bufferValue),
                ),
                onValueChange = { bufferSeconds = it },
                onValueChangeFinished = {
                    // Only a moved slider writes, so the stored value survives the release tap.
                    bufferSeconds?.let(viewModel::setBufferSeconds)
                },
            )
            OutlinedTextField(
                value = audioLanguage ?: settings.preferredAudioLanguage,
                onValueChange = {
                    audioLanguage = it
                    viewModel.setPreferredAudioLanguage(it)
                },
                singleLine = true,
                label = { Text(stringResource(R.string.settings_audio_language)) },
                supportingText = { Text(stringResource(R.string.settings_audio_language_summary)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            OptionRow(
                title = stringResource(R.string.settings_output_format),
                options = listOf(
                    OutputFormat.TS to stringResource(R.string.settings_output_ts),
                    OutputFormat.HLS to stringResource(R.string.settings_output_hls),
                ),
                selected = settings.outputFormat,
                onSelect = viewModel::setOutputFormat,
                summary = stringResource(R.string.settings_output_summary),
            )
        }

        SettingsSection(stringResource(R.string.settings_sync)) {
            SwitchRow(
                title = stringResource(R.string.settings_auto_refresh),
                checked = settings.autoRefreshEnabled,
                onCheckedChange = viewModel::setAutoRefresh,
            )
            OptionRow(
                title = stringResource(R.string.settings_refresh_interval),
                options = listOf(2, 4, 6, 12, 24).map {
                    it to stringResource(R.string.settings_interval_hours, it)
                },
                selected = settings.refreshIntervalHours,
                onSelect = viewModel::setRefreshIntervalHours,
            )
            SwitchRow(
                title = stringResource(R.string.settings_epg_sync),
                checked = settings.epgSyncEnabled,
                onCheckedChange = viewModel::setEpgSync,
            )
            OptionRow(
                title = stringResource(R.string.settings_epg_days),
                options = listOf(1, 3, 5, 7, 14).map { it to it.toString() },
                selected = settings.epgDaysToKeep,
                onSelect = viewModel::setEpgDaysToKeep,
            )
            OptionRow(
                title = stringResource(R.string.settings_epg_history),
                options = listOf(0, 6, 12, 24, 48).map { it to it.toString() },
                selected = settings.keepEpgHistoryHours,
                onSelect = viewModel::setKeepEpgHistoryHours,
            )
        }

        SettingsSection(stringResource(R.string.settings_reminders)) {
            // Reminder notifications need the POST_NOTIFICATIONS runtime grant
            // from API 33 up; ask once per screen visit, when the user reaches
            // the reminders section, not on the app's first frame.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                LaunchedEffect(Unit) {
                    reminderPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            val reminders by viewModel.reminders.collectAsStateWithLifecycle()
            if (reminders.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_reminders_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    reminders.forEach { reminder ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = reminder.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = TimeFormat.dayLabel(reminder.startUtc, context.resources) + " · " +
                                        TimeFormat.time(reminder.startUtc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { viewModel.cancelReminder(reminder.id) }) {
                                Text(stringResource(R.string.reminder_cancel))
                            }
                        }
                    }
                }
            }
        }

        SettingsSection(stringResource(R.string.settings_network)) {
            OutlinedTextField(
                value = userAgent ?: settings.userAgent,
                onValueChange = {
                    userAgent = it
                    viewModel.setUserAgent(it)
                },
                singleLine = true,
                label = { Text(stringResource(R.string.settings_user_agent)) },
                supportingText = { Text(stringResource(R.string.settings_user_agent_summary)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SettingsSection(stringResource(R.string.settings_recordings)) {
            val recordings by viewModel.recordings.collectAsStateWithLifecycle()
            if (recordings.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_recordings_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recordings.forEach { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${file.length() / 1024} KB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { viewModel.deleteRecording(file) }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }
        }

        SettingsSection(stringResource(R.string.settings_backup)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { backupLauncher.launch("iptv-backup.json") }) {
                    Text(stringResource(R.string.settings_backup_export))
                }
                Button(onClick = { restoreLauncher.launch(arrayOf("application/json", "*/*")) }) {
                    Text(stringResource(R.string.settings_backup_import))
                }
            }
        }

        SettingsSection(stringResource(R.string.settings_vpn)) {
            val context = LocalContext.current
            val vpnActive = com.iptvplayer.core.common.VpnDetector.isActive(context)
            Text(
                text = stringResource(
                    if (vpnActive) R.string.settings_vpn_active else R.string.settings_vpn_inactive,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSection(stringResource(R.string.settings_maintenance)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = viewModel::refreshAll) {
                    Text(stringResource(R.string.settings_refresh_now))
                }
                TextButton(onClick = viewModel::syncGuide) {
                    Text(stringResource(R.string.settings_sync_guide_now))
                }
            }
        }

        SettingsSection(stringResource(R.string.settings_about)) {
            Text(
                text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))
    }
}

/**
 * Text shown for an optional settings field: what the user typed wins, an
 * untouched field falls back to the value already stored in the DataStore.
 */
internal fun displayedSetting(edited: String?, stored: String?): String =
    edited ?: stored.orEmpty()

/**
 * Seconds shown by the buffer slider: a user edit wins, otherwise the stored
 * delay, so a late DataStore arrival is never mistaken for the default.
 */
internal fun displayedBufferSeconds(edited: Float?, storedMs: Int): Float =
    edited ?: storedMs / 1000f

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            summary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun <T> OptionRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    summary: String? = null,
) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        summary?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, label) ->
                FilterChip(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
private fun SliderRow(
    title: String,
    summary: String,
    value: Float,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0.5f..10f,
            steps = 18,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
