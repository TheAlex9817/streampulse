package com.iptvplayer.feature.settings

import com.iptvplayer.core.common.bestEffort
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.iptvplayer.core.data.prefs.AccentColor
import com.iptvplayer.core.ui.modifier.controlFocus
import com.iptvplayer.core.ui.modifier.filledButtonFocus
import com.iptvplayer.core.ui.theme.MinimumTouchTarget
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import com.iptvplayer.core.ui.theme.LocalIsTv
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import kotlin.math.roundToInt
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.BuildConfig
import com.iptvplayer.core.R
import com.iptvplayer.R as AppR
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.common.RecordingStorage
import com.iptvplayer.core.data.model.RecordingStatus
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.RemoteButton
import com.iptvplayer.core.data.prefs.ThemeMode
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.WindowWidth
import com.iptvplayer.core.ui.components.PillButton
import com.iptvplayer.core.ui.components.appChipColors
import com.iptvplayer.core.ui.PinInputField
import com.iptvplayer.core.ui.noMask
import com.iptvplayer.core.ui.passwordMask
import com.iptvplayer.core.ui.QrImage
import com.iptvplayer.core.ui.modifier.readableWidth
import com.iptvplayer.core.ui.modifier.focusHighlight
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onOpenProfiles: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsUnlocked by viewModel.settingsUnlocked.collectAsStateWithLifecycle()
    var settingsPinWrong by remember { mutableStateOf(false) }
    val requiresPin = !settings.parentalPin.isNullOrBlank() && settings.lockSettings && !settingsUnlocked
    if (requiresPin) {
        // An inline lock, not a dialog: a dialog that refuses to dismiss also
        // swallows Back, and a parent without the PIN could not leave Settings.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.settings_lock_settings),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.settings_lock_settings_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            var lockedPin by remember { mutableStateOf("") }
            PinInputField(
                value = lockedPin,
                onValueChange = { lockedPin = it },
                isError = settingsPinWrong,
                modifier = Modifier.padding(top = 16.dp),
            )
            if (settingsPinWrong) {
                Text(
                    text = stringResource(R.string.parental_wrong_pin),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    scope.launch {
                        settingsPinWrong = !viewModel.unlockSettings(lockedPin)
                    }
                },
                modifier = Modifier.padding(top = 12.dp).filledButtonFocus(),
            ) {
                Text(stringResource(R.string.parental_unlock))
            }
        }
        return
    }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                bestEffort {
                    val json = viewModel.exportBackupEncrypted()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                }
            }
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                bestEffort {
                    val json = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@launch
                    viewModel.importBackupMaybeEncrypted(json)
                }
            }
        }
    }
    val logoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importLogoPack(uri)
    }
    val reminderPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Local edit state must stay null until the user touches a field, and the
    // UI falls back to the stored value at read time: seeding a local from
    // `settings` captures the DataStore placeholder instead of the stored value.
    var pin by remember { mutableStateOf<String?>(null) }
    var bufferSeconds by remember { mutableStateOf<Float?>(null) }
    var userAgent by remember { mutableStateOf<String?>(null) }
    var tmdbKey by remember { mutableStateOf<String?>(null) }
    var audioLanguage by remember { mutableStateOf<String?>(null) }

    // The form lives in a capped column inside a box that centres it: a
    // scrolling column sizes itself to its widest child, so the cap and the
    // centring have to live on two different nodes.
    val wide = LocalWindowWidth.current.isExpanded
    val scroll = rememberScrollState()

    // The search filters sections by their title and by the rows they hold. A
    // match opens its section while the query is there; clearing the field
    // hands the screen back to the viewer's own expansions.
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val matchedSections = if (searching) {
        settingsSearchIndex.map { (titleRes, termRes) ->
            stringResource(titleRes) to termRes.map { stringResource(it) }
        }.filter { (title, terms) ->
            matchesSettingsQuery(query, title, terms)
        }.map { it.first }.toSet()
    } else {
        emptySet()
    }

    CompositionLocalProvider(
        LocalSettingsSearch provides SettingsSearchState(searching, matchedSections),
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            // The form has a fixed measure on a television and fills the
            // screen on a phone.
            Column(
                modifier = if (wide) Modifier.width(680.dp) else Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
            ) {
                SettingsSearchField(query = query, onQueryChange = { query = it })
                if (searching && matchedSections.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_no_results, query),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
        SettingsSection(stringResource(R.string.settings_profiles)) {
            TextButton(modifier = Modifier.controlFocus(), onClick = onOpenProfiles) {
                Text(stringResource(R.string.settings_profiles_open))
            }
        }

        SettingsSection(stringResource(R.string.settings_parental_pin)) {
            SettingTextField(
                value = displayedSetting(pin, settings.parentalPin),
                onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pin = it },
                label = stringResource(R.string.settings_parental_pin_value),
                modifier = Modifier.fillMaxWidth(),
                secure = true,
            )
            TextButton(modifier = Modifier.controlFocus(), onClick = {
                when (val action = pinSaveAction(pin)) {
                    PinSave.NoChange -> Unit
                    PinSave.Clear -> viewModel.setParentalPin(null)
                    is PinSave.Set -> viewModel.setParentalPin(action.pin)
                }
            }) {
                Text(stringResource(R.string.action_save))
            }
            SwitchRow(
                title = stringResource(R.string.settings_lock_settings),
                summary = stringResource(R.string.settings_lock_settings_summary),
                checked = settings.lockSettings,
                onCheckedChange = viewModel::setLockSettings,
            )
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
            val darkTheme = when (settings.themeMode) {
                com.iptvplayer.core.data.prefs.ThemeMode.Dark -> true
                com.iptvplayer.core.data.prefs.ThemeMode.Light -> false
                com.iptvplayer.core.data.prefs.ThemeMode.System -> isSystemInDarkTheme()
            }
            AccentRow(
                title = stringResource(R.string.settings_primary_color),
                selected = settings.primaryAccent,
                dark = darkTheme,
                onSelect = viewModel::setPrimaryAccent,
            )
            AccentRow(
                title = stringResource(R.string.settings_secondary_color),
                selected = settings.secondaryAccent,
                dark = darkTheme,
                onSelect = viewModel::setSecondaryAccent,
            )
            SwitchRow(
                title = stringResource(R.string.settings_night_mode),
                summary = stringResource(R.string.settings_night_mode_summary),
                checked = settings.nightMode,
                onCheckedChange = viewModel::setNightMode,
            )
            OptionRow(
                title = stringResource(R.string.settings_guide_text),
                options = listOf(
                    1f to stringResource(R.string.settings_guide_text_normal),
                    1.25f to stringResource(R.string.settings_guide_text_large),
                    1.5f to stringResource(R.string.settings_guide_text_huge),
                ),
                selected = settings.guideTextScale,
                onSelect = viewModel::setGuideTextScale,
            )
            OptionRow(
                title = stringResource(R.string.settings_brightness),
                options = listOf(
                    com.iptvplayer.core.common.ScreenBrightness.System to stringResource(R.string.settings_brightness_system),
                    com.iptvplayer.core.common.ScreenBrightness.Low to stringResource(R.string.settings_brightness_low),
                    com.iptvplayer.core.common.ScreenBrightness.Medium to stringResource(R.string.settings_brightness_medium),
                    com.iptvplayer.core.common.ScreenBrightness.High to stringResource(R.string.settings_brightness_high),
                ),
                selected = settings.screenBrightness,
                onSelect = viewModel::setScreenBrightness,
            )
        }

        SettingsSection(stringResource(R.string.settings_artwork)) {
            // Optional: without a key the provider artwork stays, and the
            // generated initials fill whatever is missing.
            SettingTextField(
                value = tmdbKey ?: settings.tmdbApiKey,
                onValueChange = {
                    tmdbKey = it
                    viewModel.setTmdbKey(it)
                },
                label = stringResource(R.string.settings_tmdb_key),
                supportingText = stringResource(R.string.settings_tmdb_key_summary),
                modifier = Modifier.fillMaxWidth(),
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
                title = stringResource(R.string.settings_tunneled),
                summary = stringResource(R.string.settings_tunneled_summary),
                checked = settings.tunneledPlayback,
                onCheckedChange = viewModel::setTunneledPlayback,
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
            SwitchRow(
                title = stringResource(R.string.settings_force_display_mode),
                summary = stringResource(R.string.settings_force_display_mode_summary),
                checked = settings.forceDisplayMode,
                onCheckedChange = viewModel::setForceDisplayMode,
            )
            OptionRow(
                title = stringResource(R.string.settings_subtitle_size),
                options = listOf(
                    0.8f to stringResource(R.string.settings_subtitle_size_small),
                    1f to stringResource(R.string.settings_subtitle_size_normal),
                    1.3f to stringResource(R.string.settings_subtitle_size_large),
                ),
                selected = settings.subtitleTextScale,
                onSelect = viewModel::setSubtitleTextScale,
            )
            SwitchRow(
                title = stringResource(R.string.settings_subtitles),
                summary = stringResource(R.string.settings_subtitles_summary),
                checked = settings.subtitlesEnabled,
                onCheckedChange = viewModel::setSubtitlesEnabled,
            )
            OptionRow(
                title = stringResource(R.string.settings_subtitle_color),
                options = listOf(
                    com.iptvplayer.core.common.SubtitleColor.White to stringResource(R.string.settings_subtitle_color_white),
                    com.iptvplayer.core.common.SubtitleColor.Yellow to stringResource(R.string.settings_subtitle_color_yellow),
                    com.iptvplayer.core.common.SubtitleColor.Cyan to stringResource(R.string.settings_subtitle_color_cyan),
                    com.iptvplayer.core.common.SubtitleColor.Green to stringResource(R.string.settings_subtitle_color_green),
                ),
                selected = settings.subtitleColor,
                onSelect = viewModel::setSubtitleColor,
            )
            OptionRow(
                title = stringResource(R.string.settings_subtitle_edge),
                options = listOf(
                    com.iptvplayer.core.common.SubtitleEdge.Outline to stringResource(R.string.settings_subtitle_edge_outline),
                    com.iptvplayer.core.common.SubtitleEdge.Shadow to stringResource(R.string.settings_subtitle_edge_shadow),
                    com.iptvplayer.core.common.SubtitleEdge.None to stringResource(R.string.settings_subtitle_edge_none),
                ),
                selected = settings.subtitleEdge,
                onSelect = viewModel::setSubtitleEdge,
            )
            OptionRow(
                title = stringResource(R.string.settings_audio_delay),
                summary = stringResource(R.string.settings_audio_delay_summary),
                options = listOf(
                    0 to stringResource(R.string.settings_audio_delay_off),
                    200 to "200 ms",
                    500 to "500 ms",
                    1000 to "1 s",
                ),
                selected = settings.audioDelayMs,
                onSelect = viewModel::setAudioDelay,
            )
            SwitchRow(
                title = stringResource(AppR.string.live_audio_volume_leveling),
                summary = stringResource(AppR.string.live_audio_volume_leveling_summary),
                checked = settings.liveVolumeLeveling,
                onCheckedChange = viewModel::setLiveVolumeLeveling,
            )
            SwitchRow(
                title = stringResource(AppR.string.live_audio_dialogue),
                summary = stringResource(AppR.string.live_audio_dialogue_summary),
                checked = settings.liveDialogueEnhancement,
                onCheckedChange = viewModel::setLiveDialogueEnhancement,
            )
            if (settings.liveVolumeLeveling || settings.liveDialogueEnhancement) {
                // Says plainly when the choice lands and where it cannot help.
                Text(
                    text = stringResource(AppR.string.live_audio_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = SettingsRowVerticalPadding),
                )
            }
            SwitchRow(
                title = stringResource(R.string.settings_resume_last_channel),
                summary = stringResource(R.string.settings_resume_last_channel_summary),
                checked = settings.resumeLastChannel,
                onCheckedChange = viewModel::setResumeLastChannel,
            )
            SwitchRow(
                title = stringResource(R.string.settings_background_audio),
                summary = stringResource(R.string.settings_background_audio_summary),
                checked = settings.backgroundAudio,
                onCheckedChange = viewModel::setBackgroundAudio,
            )
            OptionRow(
                title = stringResource(R.string.settings_arrow_action),
                options = listOf(
                    com.iptvplayer.core.data.prefs.ArrowAction.Zap to stringResource(R.string.settings_arrow_zap),
                    com.iptvplayer.core.data.prefs.ArrowAction.Seek to stringResource(R.string.settings_arrow_seek),
                ),
                selected = settings.arrowAction,
                onSelect = viewModel::setArrowAction,
            )
            OptionRow(
                title = stringResource(R.string.settings_playback_engine),
                summary = stringResource(R.string.settings_playback_engine_summary),
                options = listOf(
                    com.iptvplayer.core.data.prefs.PlaybackEngine.Media3 to stringResource(R.string.settings_engine_media3),
                    com.iptvplayer.core.data.prefs.PlaybackEngine.External to stringResource(R.string.settings_engine_external),
                ),
                selected = settings.playbackEngine,
                onSelect = viewModel::setPlaybackEngine,
            )
            SwitchRow(
                title = stringResource(R.string.settings_sharpening),
                summary = stringResource(R.string.settings_sharpening_summary),
                checked = settings.videoSharpening,
                onCheckedChange = viewModel::setVideoSharpening,
            )
            OptionRow(
                title = stringResource(R.string.settings_image_preset),
                summary = stringResource(R.string.settings_image_preset_summary),
                options = listOf(
                    com.iptvplayer.core.data.prefs.ImagePreset.Standard to stringResource(R.string.settings_image_preset_standard),
                    com.iptvplayer.core.data.prefs.ImagePreset.Sports to stringResource(R.string.settings_image_preset_sports),
                    com.iptvplayer.core.data.prefs.ImagePreset.Vivid to stringResource(R.string.settings_image_preset_vivid),
                    com.iptvplayer.core.data.prefs.ImagePreset.Soft to stringResource(R.string.settings_image_preset_soft),
                ),
                selected = settings.imagePreset,
                onSelect = viewModel::setImagePreset,
            )
            OptionRow(
                title = stringResource(R.string.settings_live_offset),
                summary = stringResource(R.string.settings_live_offset_summary),
                options = listOf(
                    0 to stringResource(R.string.settings_live_offset_auto),
                    6000 to "6 s",
                    12000 to "12 s",
                    24000 to "24 s",
                ),
                selected = settings.liveTargetOffsetMs,
                onSelect = viewModel::setLiveTargetOffset,
            )
            OptionRow(
                title = stringResource(R.string.settings_recording_storage),
                summary = stringResource(R.string.settings_recording_storage_summary),
                options = listOf(
                    RecordingStorage.INTERNAL to stringResource(R.string.settings_recording_storage_internal),
                    RecordingStorage.EXTERNAL to stringResource(R.string.settings_recording_storage_external),
                ),
                selected = settings.recordingStorage,
                onSelect = viewModel::setRecordingStorage,
            )
            val bufferValue = displayedBufferSeconds(bufferSeconds, settings.bufferSizeMs)
            SliderRow(
                title = stringResource(R.string.settings_buffer),
                summary = stringResource(R.string.settings_buffer_summary),
                value = bufferValue,
                valueLabel = stringResource(
                    R.string.settings_buffer_value,
                    String.format(java.util.Locale.US, "%.1f", bufferValue),
                ),
                onValueChange = { bufferSeconds = it },
                onValueChangeFinished = {
                    // Only a moved slider writes, so the stored value survives the release tap.
                    bufferSeconds?.let(viewModel::setBufferSeconds)
                },
            )
            SwitchRow(
                title = stringResource(R.string.settings_timeshift),
                summary = stringResource(R.string.settings_timeshift_summary),
                checked = settings.timeshiftEnabled,
                onCheckedChange = viewModel::setTimeshiftEnabled,
            )
            if (settings.timeshiftEnabled) {
                OptionRow(
                    title = stringResource(R.string.settings_timeshift_storage),
                    summary = stringResource(R.string.settings_timeshift_storage_summary),
                    options = listOf(
                        com.iptvplayer.core.data.prefs.TimeshiftStorage.Disk to
                            stringResource(R.string.settings_timeshift_disk),
                        com.iptvplayer.core.data.prefs.TimeshiftStorage.Ram to
                            stringResource(R.string.settings_timeshift_ram),
                    ),
                    selected = settings.timeshiftStorage,
                    onSelect = viewModel::setTimeshiftStorage,
                )
                OptionRow(
                    title = stringResource(R.string.settings_timeshift_size),
                    summary = stringResource(R.string.settings_timeshift_size_summary),
                    options = listOf(
                        128 to stringResource(R.string.settings_megabytes, 128),
                        256 to stringResource(R.string.settings_megabytes, 256),
                        512 to stringResource(R.string.settings_megabytes, 512),
                        1024 to stringResource(R.string.settings_megabytes, 1024),
                    ),
                    selected = settings.timeshiftMb,
                    onSelect = viewModel::setTimeshiftMb,
                )
            }
            OptionRow(
                title = stringResource(R.string.settings_live_rewind),
                summary = stringResource(R.string.settings_live_rewind_summary),
                options = listOf(
                    0 to stringResource(R.string.settings_live_rewind_off),
                    32 to stringResource(R.string.settings_megabytes, 32),
                    64 to stringResource(R.string.settings_megabytes, 64),
                    128 to stringResource(R.string.settings_megabytes, 128),
                    256 to stringResource(R.string.settings_megabytes, 256),
                ),
                selected = settings.liveRewindMb.coerceIn(0, 512),
                onSelect = viewModel::setLiveRewind,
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

        val remindersHeaderFocus = remember { FocusRequester() }
        SettingsSection(stringResource(R.string.settings_reminders), remindersHeaderFocus) {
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
            // Cancelling the last reminder removes the focused button; without
            // this the D-pad jumped out of Settings to the shell.
            var hadReminders by remember { mutableStateOf(false) }
            LaunchedEffect(reminders) {
                if (reminders.isNotEmpty()) {
                    hadReminders = true
                } else if (hadReminders) {
                    hadReminders = false
                    bestEffort { remindersHeaderFocus.requestFocus() }
                }
            }
            if (reminders.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_reminders_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // Focusable on purpose: cancelling the last reminder removes
                    // the focused button, and without a target here the D-pad
                    // jumps back to the shell.
                    modifier = Modifier.controlFocus(AppRadius.MdShape).focusable(),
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
                                    text = TimeFormat.dayLabel(reminder.startUtc) + " · " +
                                        TimeFormat.time(reminder.startUtc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(modifier = Modifier.controlFocus(), onClick = { viewModel.cancelReminder(reminder.id) }) {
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

        val remoteStatus by viewModel.remoteControlStatus.collectAsStateWithLifecycle()
        SettingsSection(stringResource(R.string.settings_remote)) {
            SwitchRow(
                title = stringResource(R.string.settings_remote_enable),
                summary = stringResource(R.string.settings_remote_enable_summary),
                checked = remoteStatus.enabled,
                onCheckedChange = viewModel::setRemoteControl,
            )
            if (remoteStatus.enabled) {
                Text(
                    text = stringResource(R.string.settings_remote_pin, remoteStatus.pin),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                PillButton(
                    label = stringResource(R.string.settings_remote_new_pin),
                    onClick = viewModel::regenerateRemotePin,
                )
                val url = remoteStatus.url
                if (url == null) {
                    Text(
                        text = stringResource(R.string.settings_remote_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Custom remote: one button at a time keeps this an index instead of a
        // wall of every button times every press kind.
        var remoteButton by rememberSaveable { mutableStateOf(RemoteButton.Ok) }
        SettingsSection(stringResource(AppR.string.remote_buttons_title)) {
            Text(
                text = stringResource(AppR.string.remote_buttons_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OptionRow(
                title = stringResource(AppR.string.remote_buttons_key),
                options = configurableButtons.map { it to stringResource(remoteButtonLabelRes(it)) },
                selected = remoteButton,
                onSelect = { remoteButton = it },
            )
            configurablePressKinds.forEach { kind ->
                OptionRow(
                    title = stringResource(pressKindLabelRes(kind)),
                    options = mappableActions.map { it to stringResource(remoteActionLabelRes(it)) },
                    selected = settings.remoteButtons.action(remoteButton, kind),
                    onSelect = { viewModel.setRemoteButton(remoteButton, kind, it) },
                )
            }
            PillButton(
                label = stringResource(AppR.string.remote_buttons_reset),
                onClick = viewModel::resetRemoteButtons,
            )
        }

        val recordingsHeaderFocus = remember { FocusRequester() }
        SettingsSection(stringResource(R.string.settings_recordings), recordingsHeaderFocus) {
            val scheduled by viewModel.scheduledRecordings.collectAsStateWithLifecycle()
            var hadScheduled by remember { mutableStateOf(false) }
            LaunchedEffect(scheduled) {
                if (scheduled.isNotEmpty()) {
                    hadScheduled = true
                } else if (hadScheduled) {
                    hadScheduled = false
                    bestEffort { recordingsHeaderFocus.requestFocus() }
                }
            }
            if (scheduled.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.settings_scheduled_recordings),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    scheduled.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${item.channelName} · ${TimeFormat.range(item.startUtc, item.endUtc)} · " +
                                        recordingStatusLabel(item.status),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            // A missed or interrupted window used to sit there for
                            // ever: only a pending one could be cancelled. Every
                            // row can be removed now, with the verb that fits.
                            TextButton(modifier = Modifier.controlFocus(), onClick = { viewModel.cancelScheduledRecording(item.id) }) {
                                Text(
                                    stringResource(
                                        if (item.status == RecordingStatus.PENDING ||
                                            item.status == RecordingStatus.RECORDING
                                        ) {
                                            R.string.recording_cancel
                                        } else {
                                            R.string.action_delete
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            val recordings by viewModel.recordings.collectAsStateWithLifecycle()
            if (recordings.isEmpty() && scheduled.isEmpty()) {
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
                            TextButton(modifier = Modifier.controlFocus(), onClick = { viewModel.deleteRecording(file) }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }
        }

        SettingsSection(stringResource(R.string.settings_channels)) {
            val folded by viewModel.folded.collectAsStateWithLifecycle()
            var editorOpen by remember { mutableStateOf(false) }
            val editorUrl by viewModel.channelEditorUrl.collectAsStateWithLifecycle()
            TextButton(modifier = Modifier.controlFocus(), onClick = {
                editorOpen = true
                viewModel.startChannelEditor()
            }) {
                Text(stringResource(R.string.settings_channel_editor))
            }
            if (editorOpen) {
                // Leaving the screen must not leave a server listening: the
                // dialog owns it, so its disposal stops it.
                DisposableEffect(Unit) { onDispose { viewModel.stopChannelEditor() } }
                ChannelEditorDialog(
                    url = editorUrl,
                    onDismiss = {
                        viewModel.stopChannelEditor()
                        editorOpen = false
                    },
                )
            }
            val logoResult by viewModel.logoResult.collectAsStateWithLifecycle()
            TextButton(modifier = Modifier.controlFocus(), onClick = viewModel::foldSdHdDuplicates) {
                Text(stringResource(R.string.settings_fold_sd_hd))
            }
            folded?.let { count ->
                Text(
                    text = stringResource(R.string.settings_fold_sd_hd_done, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                modifier = Modifier.controlFocus(),
                onClick = { logoLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
            ) {
                Text(stringResource(R.string.settings_logo_pack))
            }
            logoResult?.let { result ->
                Text(
                    text = stringResource(R.string.settings_logo_pack_done, result.matched, result.files),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsSection(stringResource(R.string.settings_backup)) {
            val backupPassword by viewModel.backupPassword.collectAsStateWithLifecycle()
            val backupError by viewModel.backupError.collectAsStateWithLifecycle()
            SettingTextField(
                value = backupPassword,
                onValueChange = viewModel::setBackupPassword,
                label = stringResource(R.string.settings_backup_password),
                modifier = Modifier.fillMaxWidth(),
                secure = true,
            )
            backupError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(modifier = Modifier.filledButtonFocus(), onClick = { backupLauncher.launch("iptv-backup.json") }) {
                    Text(stringResource(R.string.settings_backup_export))
                }
                Button(
                    modifier = Modifier.filledButtonFocus(),
                    onClick = { restoreLauncher.launch(arrayOf("application/json", "*/*")) },
                ) {
                    Text(stringResource(R.string.settings_backup_import))
                }
            }
            val syncUrl by viewModel.syncUrl.collectAsStateWithLifecycle()
            val syncError by viewModel.syncError.collectAsStateWithLifecycle()
            val syncDone by viewModel.syncDone.collectAsStateWithLifecycle()
            var syncInput by remember { mutableStateOf("") }
            TextButton(modifier = Modifier.controlFocus(), onClick = viewModel::startSyncHost) {
                Text(stringResource(R.string.settings_sync_send))
            }
            syncUrl?.let { url ->
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(modifier = Modifier.controlFocus(), onClick = viewModel::stopSyncHost) {
                    Text(stringResource(R.string.settings_sync_stop))
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingTextField(
                    value = syncInput,
                    onValueChange = { syncInput = it },
                    label = stringResource(R.string.settings_sync_url),
                    modifier = Modifier.weight(1f),
                )
                Button(modifier = Modifier.filledButtonFocus(), onClick = { viewModel.receiveSync(syncInput) }) {
                    Text(stringResource(R.string.settings_sync_receive))
                }
            }
            if (syncDone) {
                Text(
                    text = stringResource(R.string.settings_sync_done),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            syncError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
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
                TextButton(modifier = Modifier.controlFocus(), onClick = viewModel::refreshAll) {
                    Text(stringResource(R.string.settings_refresh_now))
                }
                TextButton(modifier = Modifier.controlFocus(), onClick = viewModel::syncGuide) {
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
}

/**
 * Text shown for an optional settings field: what the user typed wins, an
 * untouched field falls back to the value already stored in the DataStore.
 */
internal fun displayedSetting(edited: String?, stored: String?): String =
    edited ?: stored.orEmpty()

@Composable
private fun recordingStatusLabel(status: RecordingStatus): String = stringResource(
    when (status) {
        RecordingStatus.PENDING -> R.string.recording_status_pending
        RecordingStatus.RECORDING -> R.string.recording_status_recording
        RecordingStatus.COMPLETED -> R.string.recording_status_completed
        RecordingStatus.MISSED -> R.string.recording_status_missed
        RecordingStatus.INTERRUPTED -> R.string.recording_status_interrupted
        RecordingStatus.CANCELLED -> R.string.recording_status_cancelled
    },
)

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

/** Combining marks left after an NFD decomposition, i.e. the accents. */
private val CombiningMarks = Regex("\\p{Mn}+")

/**
 * Lowercase without diacritics, so "subtitulos" finds "Subtítulos". The
 * catalogue search has no shared helper to reuse, so Settings keeps its own.
 */
internal fun normalizeSettingsText(value: String): String =
    Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD).replace(CombiningMarks, "")

/** Case- and accent-insensitive match of a query against a title and its rows. */
internal fun matchesSettingsQuery(query: String, title: String, terms: List<String>): Boolean {
    val needle = normalizeSettingsText(query)
    if (needle.isEmpty()) return true
    return (listOf(title) + terms).any { normalizeSettingsText(it).contains(needle) }
}

/**
 * What Settings search can match: each section's title and the labels of the
 * rows and actions it holds. It mirrors the form above; when a row is added,
 * add its label here so search still finds it.
 */
private val settingsSearchIndex: List<Pair<Int, List<Int>>> = listOf(
    R.string.settings_profiles to listOf(
        R.string.settings_profiles_open,
    ),
    R.string.settings_parental_pin to listOf(
        R.string.settings_parental_pin_value,
        R.string.action_save,
        R.string.settings_lock_settings,
    ),
    R.string.settings_appearance to listOf(
        R.string.settings_theme,
        R.string.settings_primary_color,
        R.string.settings_secondary_color,
        R.string.settings_night_mode,
        R.string.settings_guide_text,
        R.string.settings_brightness,
    ),
    R.string.settings_artwork to listOf(
        R.string.settings_tmdb_key,
    ),
    R.string.settings_playback to listOf(
        R.string.settings_hardware_decoding,
        R.string.settings_tunneled,
        R.string.settings_low_latency,
        R.string.settings_floating_sd,
        R.string.settings_match_frame_rate,
        R.string.settings_force_display_mode,
        R.string.settings_subtitle_size,
        R.string.settings_subtitles,
        R.string.settings_subtitle_color,
        R.string.settings_subtitle_edge,
        R.string.settings_audio_delay,
        AppR.string.live_audio_volume_leveling,
        AppR.string.live_audio_dialogue,
        R.string.settings_resume_last_channel,
        R.string.settings_background_audio,
        R.string.settings_arrow_action,
        R.string.settings_playback_engine,
        R.string.settings_sharpening,
        R.string.settings_image_preset,
        R.string.settings_live_offset,
        R.string.settings_recording_storage,
        R.string.settings_buffer,
        R.string.settings_timeshift,
        R.string.settings_timeshift_storage,
        R.string.settings_timeshift_size,
        R.string.settings_live_rewind,
        R.string.settings_audio_language,
        R.string.settings_output_format,
    ),
    R.string.settings_sync to listOf(
        R.string.settings_auto_refresh,
        R.string.settings_sync_wifi_only,
        R.string.settings_refresh_interval,
        R.string.settings_epg_sync,
        R.string.settings_epg_days,
        R.string.settings_epg_history,
    ),
    R.string.settings_reminders to listOf(
        R.string.settings_reminders_empty,
        R.string.reminder_cancel,
    ),
    R.string.settings_network to listOf(
        R.string.settings_user_agent,
        R.string.settings_trust_certs,
    ),
    R.string.settings_remote to listOf(
        R.string.settings_remote_enable,
        R.string.settings_remote_new_pin,
    ),
    AppR.string.remote_buttons_title to listOf(
        AppR.string.remote_buttons_key,
        AppR.string.remote_buttons_reset,
    ),
    R.string.settings_recordings to listOf(
        R.string.settings_scheduled_recordings,
        R.string.settings_recordings_empty,
    ),
    R.string.settings_channels to listOf(
        R.string.settings_channel_editor,
        R.string.settings_fold_sd_hd,
        R.string.settings_logo_pack,
    ),
    R.string.settings_backup to listOf(
        R.string.settings_backup_password,
        R.string.settings_backup_export,
        R.string.settings_backup_import,
        R.string.settings_sync_send,
        R.string.settings_sync_receive,
    ),
    R.string.settings_vpn to emptyList(),
    R.string.settings_maintenance to listOf(
        R.string.settings_refresh_now,
        R.string.settings_sync_guide_now,
    ),
    R.string.settings_about to listOf(
        R.string.settings_version,
    ),
)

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
    secure: Boolean = false,
) {
    // A television should not pop the keyboard just because the D-pad landed
    // on a field: the viewer confirms first (OK). Phones keep the normal flow.
    val isTv = LocalIsTv.current
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(editing) { if (editing) keyboard?.show() else keyboard?.hide() }
    SettingFieldBody(
        value = value,
        onValueChange = onValueChange,
        label = label,
        secure = secure,
        supportingText = supportingText,
        isTv = isTv,
        editing = editing,
        modifier = modifier
            .height(if (supportingText == null) 64.dp else 88.dp)
            .controlFocus(AppRadius.MdShape)
            .onFocusChanged { state ->
                if (!state.isFocused) editing = false else if (!editing) keyboard?.hide()
            }
            .then(
                if (!isTv) {
                    Modifier
                } else {
                    Modifier.onPreviewKeyEvent { event ->
                        val confirm = event.type == KeyEventType.KeyUp &&
                            (event.key == Key.Enter || event.key == Key.DirectionCenter ||
                                event.key == Key.NumPadEnter)
                        if (confirm && !editing) {
                            editing = true
                            true
                        } else {
                            false
                        }
                    }
                },
            ),
    )
}

@Composable
private fun SettingFieldBody(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    secure: Boolean,
    supportingText: String?,
    isTv: Boolean,
    editing: Boolean,
    modifier: Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        readOnly = isTv && !editing,
        textStyle = MaterialTheme.typography.bodyLarge,
        visualTransformation = if (secure) passwordMask() else noMask(),
        label = { Text(text = label, style = MaterialTheme.typography.bodyMedium) },
        supportingText = supportingText?.let { text ->
            { Text(text = text, style = MaterialTheme.typography.bodySmall) }
        },
        // A supporting line rides below the input, so it reserves one more row.
        modifier = modifier,
    )
}

/** The running Settings search: whether it is on, and which titles match. */
private data class SettingsSearchState(val searching: Boolean, val matched: Set<String>)

private val LocalSettingsSearch = compositionLocalOf { SettingsSearchState(false, emptySet()) }

/**
 * The compact search of Settings. On a television OK opens the keyboard first,
 * like every other text field on the screen.
 */
@Composable
private fun SettingsSearchField(query: String, onQueryChange: (String) -> Unit) {
    val isTv = LocalIsTv.current
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val clearLabel = stringResource(R.string.action_close)
    LaunchedEffect(editing) { if (editing) keyboard?.show() else keyboard?.hide() }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        readOnly = isTv && !editing,
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                Box(
                    modifier = Modifier
                        .size(MinimumTouchTarget)
                        .clip(AppRadius.PillShape)
                        .semantics { contentDescription = clearLabel }
                        .clickable { onQueryChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        placeholder = {
            Text(
                text = "Search settings",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        textStyle = MaterialTheme.typography.bodyMedium,
        shape = AppRadius.PillShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_search")
            .onFocusChanged { state ->
                if (!state.isFocused) editing = false else if (!editing) keyboard?.hide()
            }
            .then(
                if (!isTv) {
                    Modifier
                } else {
                    Modifier.onPreviewKeyEvent { event ->
                        val confirm = event.type == KeyEventType.KeyUp &&
                            (event.key == Key.Enter || event.key == Key.DirectionCenter ||
                                event.key == Key.NumPadEnter)
                        if (confirm && !editing) {
                            editing = true
                            true
                        } else {
                            false
                        }
                    }
                },
            ),
    )
}

@Composable
private fun SettingsSection(
    title: String,
    headerFocus: FocusRequester? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Each section is one card of the design: a header the D-pad can open and
    // the controls behind it, so the screen reads as an index instead of one
    // long wall of unrelated switches.
    var expanded by rememberSaveable { mutableStateOf(false) }
    // While a search runs only matching sections exist, already open: the
    // query is the viewer's intent, not a toggle. The saved expansion stays
    // untouched so clearing the field restores it.
    val search = LocalSettingsSearch.current
    if (search.searching && title !in search.matched) return
    val isExpanded = expanded || search.searching
    val shape = RoundedCornerShape(AppRadius.Xxl)
    Column(modifier = Modifier.readableWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusHighlight(shape = shape)
                    .then(if (headerFocus == null) Modifier else Modifier.focusRequester(headerFocus))
                    .clickable { if (!search.searching) expanded = !expanded }
                    .padding(horizontal = AppSpacing.Md, vertical = 12.dp),
            ) {
                Text(
                    text = title,
                    style = if (isExpanded) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = if (isExpanded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = AppSpacing.Md, end = AppSpacing.Md, bottom = AppSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
                    content = content,
                )
            }
        }
    }
}

/**
 * One rhythm for every Settings row: the section already insets its content, so
 * a row adds no horizontal inset of its own and every label starts on the same
 * line.
 */
private val SettingsRowVerticalPadding = 4.dp

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            // Lights the whole row while any control inside has D-pad focus.
            .focusHighlight()
            .padding(vertical = SettingsRowVerticalPadding),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            summary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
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
            modifier = Modifier
                .fillMaxWidth()
                .focusHighlight()
                .padding(vertical = SettingsRowVerticalPadding),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                summary?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .focusHighlight()
                .padding(vertical = SettingsRowVerticalPadding),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            summary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = SettingsRowVerticalPadding),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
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
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val sliderState = remember {
            SliderState(value = value, steps = 18, trackRange = 0.5f..10f)
        }
        sliderState.value = value
        Slider(
            state = sliderState,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier.fillMaxWidth().controlFocus(AppRadius.MdShape),
        )
    }
}


/**
 * The phone editor: a QR big enough to scan from the sofa and the same URL in
 * text for anyone typing it. Closing the dialog stops the server.
 */
@Composable
private fun ChannelEditorDialog(url: String?, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.channel_editor_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.channel_editor_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (url == null) {
                    Text(
                        text = stringResource(R.string.channel_editor_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                } else {
                    QrImage(text = url, modifier = Modifier.padding(top = 16.dp))
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                TextButton(onClick = onDismiss, modifier = Modifier.padding(top = 8.dp).controlFocus()) {
                    Text(stringResource(R.string.action_close))
                }
            }
        }
    }
}


/**
 * The accent picker: one swatch per colour, the selected one ringed. Focus is
 * the ring around the swatch, so the D-pad can tell where it is before OK.
 */
@Composable
internal fun AccentRow(
    title: String,
    selected: com.iptvplayer.core.data.prefs.AccentColor,
    dark: Boolean,
    onSelect: (com.iptvplayer.core.data.prefs.AccentColor) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = SettingsRowVerticalPadding),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AccentColor.entries.forEach { accent ->
                val color = com.iptvplayer.core.ui.theme.AccentColors.color(accent, dark)
                val isSelected = accent == selected
                val label = stringResource(
                    when (accent) {
                        AccentColor.Emerald -> R.string.accent_emerald
                        AccentColor.Azure -> R.string.accent_azure
                        AccentColor.Teal -> R.string.accent_teal
                        AccentColor.Mint -> R.string.accent_mint
                        AccentColor.Amber -> R.string.accent_amber
                        AccentColor.Orange -> R.string.accent_orange
                        AccentColor.Rose -> R.string.accent_rose
                        AccentColor.Red -> R.string.accent_red
                        AccentColor.Violet -> R.string.accent_violet
                        AccentColor.Sand -> R.string.accent_sand
                        AccentColor.Mono -> R.string.accent_mono
                    },
                )
                Box(
                    modifier = Modifier
                        .size(MinimumTouchTarget)
                        .controlFocus(CircleShape)
                        .semantics { contentDescription = label }
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(accent) }
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (isSelected) 3.dp else 0.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = com.iptvplayer.core.ui.theme.AccentColors.onColor(color),
                        )
                    }
                }
            }
        }
    }
}
