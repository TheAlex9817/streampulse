package com.iptvplayer.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.BuildConfig
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.Reminder
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.ThemeMode
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.WindowWidth
import com.iptvplayer.core.ui.components.appChipColors
import com.iptvplayer.core.ui.modifier.readableWidth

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

    // The form lives in a capped column inside a box that centres it: a
    // scrolling column sizes itself to its widest child, so the cap and the
    // centring have to live on two different nodes.
    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        // The form has a fixed measure on a television and fills the screen on
        // a phone. A width cap alone is not enough: a column that sizes itself
        // to its children has no room to centre them against, and the form
        // ends up glued to the left edge.
        val wide = LocalWindowWidth.current.isExpanded
        Column(
            modifier = if (wide) Modifier.width(640.dp) else Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
        SettingsSection(stringResource(R.string.settings_profiles)) {
            TextButton(onClick = onOpenProfiles) {
                Text(stringResource(R.string.settings_profiles_open))
            }
        }

        SettingsSection(stringResource(R.string.settings_parental_pin)) {
            SettingTextField(
                value = displayedSetting(pin, settings.parentalPin),
                onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pin = it },
                label = stringResource(R.string.settings_parental_pin_value),
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
            )
            TextButton(onClick = {
                when (val action = pinSaveAction(pin)) {
                    PinSave.NoChange -> Unit
                    PinSave.Clear -> viewModel.setParentalPin(null)
                    is PinSave.Set -> viewModel.setParentalPin(action.pin)
                }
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
            SwitchRow(
                title = stringResource(R.string.settings_floating_sd),
                summary = stringResource(R.string.settings_floating_sd_summary),
                checked = settings.floatingSdCap,
                onCheckedChange = viewModel::setFloatingSdCap,
            )
            SwitchRow(
                title = stringResource(R.string.settings_match_frame_rate),
                summary = stringResource(R.string.settings_match_frame_rate_summary),
                checked = settings.matchDisplayFrameRate,
                onCheckedChange = viewModel::setMatchDisplayFrameRate,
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
            SettingTextField(
                value = audioLanguage ?: settings.preferredAudioLanguage,
                onValueChange = {
                    audioLanguage = it
                    viewModel.setPreferredAudioLanguage(it)
                },
                label = stringResource(R.string.settings_audio_language),
                supportingText = stringResource(R.string.settings_audio_language_summary),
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
            SwitchRow(
                title = stringResource(R.string.settings_sync_wifi_only),
                summary = stringResource(R.string.settings_sync_wifi_only_summary),
                checked = settings.syncOnWifiOnly,
                onCheckedChange = viewModel::setSyncOnWifiOnly,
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
            SettingTextField(
                value = userAgent ?: settings.userAgent,
                onValueChange = {
                    userAgent = it
                    viewModel.setUserAgent(it)
                },
                label = stringResource(R.string.settings_user_agent),
                supportingText = stringResource(R.string.settings_user_agent_summary),
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                title = stringResource(R.string.settings_trust_certs),
                summary = stringResource(R.string.settings_trust_certs_summary),
                checked = settings.trustUnknownCertificates,
                onCheckedChange = viewModel::setTrustUnknownCertificates,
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

/** What Save does with the parental PIN field. */
internal sealed interface PinSave {
    /** The field was not touched, or holds a partial PIN: write nothing. */
    data object NoChange : PinSave

    /** The field is empty: remove the stored PIN. */
    data object Clear : PinSave

    /** Four digits: store this PIN. */
    data class Set(val pin: String) : PinSave
}

/**
 * A partial PIN is not a decision: typing one or two digits and pressing Save
 * must never delete the stored PIN. Only an empty field clears it.
 */
internal fun pinSaveAction(edited: String?): PinSave = when {
    edited == null -> PinSave.NoChange
    edited.isEmpty() -> PinSave.Clear
    edited.length == 4 -> PinSave.Set(edited)
    else -> PinSave.NoChange
}

/**
 * A settings field that stays the size of a field.
 *
 * Left to the television type scale, the label and the value inflate until the
 * field is a hundred dp tall; a fixed height and medium roles keep it a
 * field. The label floats inside the frame as Material intends.
 */
@Composable
private fun SettingTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        visualTransformation = visualTransformation,
        label = { Text(text = label, style = MaterialTheme.typography.bodyMedium) },
        supportingText = supportingText?.let { text ->
            { Text(text = text, style = MaterialTheme.typography.bodySmall) }
        },
        // A supporting line rides below the input, so it reserves one more row.
        modifier = modifier.height(if (supportingText == null) 64.dp else 88.dp),
    )
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.readableWidth()) {
        Text(
            text = title,
            // A small muted label, not a primary-coloured headline: the section
            // heading is a signpost, the accent belongs to the controls.
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    if (LocalWindowWidth.current != WindowWidth.Compact) {
        // On a wide screen the label and its chips sit in one row, so the
        // control does not chase the label down the scroll.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp),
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
            Row(
                modifier = Modifier.padding(start = 16.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OptionChips(options, selected, onSelect)
            }
        }
    } else {
        // A phone is too narrow for label and chips side by side.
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
                OptionChips(options, selected, onSelect)
            }
        }
    }
}

@Composable
private fun <T> OptionChips(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    options.forEach { (value, label) ->
        FilterChip(
            selected = value == selected,
            onClick = { onSelect(value) },
                    colors = appChipColors(),
            label = { Text(label) },
        )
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
