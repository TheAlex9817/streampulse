package com.iptvplayer.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.PressKind
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.data.prefs.RemoteButton
import com.iptvplayer.core.data.backup.BackupManager
import com.iptvplayer.core.data.backup.BackupCipher
import com.iptvplayer.core.sync.LanSyncClient
import com.iptvplayer.core.sync.LanSyncServer
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.prefs.ThemeMode
import com.iptvplayer.core.data.repo.ReminderRepository
import com.iptvplayer.core.data.repo.RecordingScheduleRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.logo.LogoPackManager
import com.iptvplayer.core.data.logo.LogoPackResult
import com.iptvplayer.core.work.RecordingManager
import com.iptvplayer.core.work.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val syncScheduler: SyncScheduler,
    private val reminderRepo: ReminderRepository,
    private val recording: RecordingManager,
    private val recordingSchedule: RecordingScheduleRepository,
    private val catalog: CatalogRepository,
    private val logoPacks: LogoPackManager,
    private val backup: BackupManager,
    private val lanSync: LanSyncServer,
    private val channelEditor: com.iptvplayer.core.editor.ChannelEditorServer,
    private val parentalGate: com.iptvplayer.core.security.ParentalGate,
    private val remoteControl: com.iptvplayer.core.remote.RemoteControlManager,
) : ViewModel() {

    /** Whether this device accepts remote control, with the PIN to show. */
    val remoteControlStatus: StateFlow<com.iptvplayer.core.remote.RemoteControlManager.Status> =
        remoteControl.status

    fun setRemoteControl(enabled: Boolean) = update { remoteControl.setEnabled(enabled) }

    fun regenerateRemotePin() = update { remoteControl.regeneratePin() }

    /** URL of the phone editor while it is listening; null when closed. */
    private val _channelEditorUrl = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val channelEditorUrl: StateFlow<String?> = _channelEditorUrl

    /** False until the PIN is typed; Settings is locked when the viewer asked. */
    val settingsUnlocked: StateFlow<Boolean> = parentalGate.settingsUnlocked

    suspend fun unlockSettings(pin: String): Boolean {
        if (!parentalGate.verify(pin)) return false
        parentalGate.unlockSettings()
        return true
    }

    fun setLockSettings(value: Boolean) = update { settingsRepository.setLockSettings(value) }

    fun startChannelEditor() {
        _channelEditorUrl.value = channelEditor.start()
    }

    fun stopChannelEditor() {
        channelEditor.stop()
        _channelEditorUrl.value = null
    }

    override fun onCleared() {
        channelEditor.stop()
    }

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val reminders: StateFlow<List<com.iptvplayer.core.data.model.Reminder>> = reminderRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val recordings: StateFlow<List<java.io.File>> = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(recording.recordings())
            kotlinx.coroutines.delay(2_000L)
        }
        // The list is a directory scan: never on the main thread.
    }.flowOn(kotlinx.coroutines.Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    fun deleteRecording(file: java.io.File) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { recording.delete(file) }
    }

    val scheduledRecordings: StateFlow<List<com.iptvplayer.core.data.model.ScheduledRecording>> =
        recordingSchedule.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    fun cancelScheduledRecording(id: Long) {
        viewModelScope.launch { recordingSchedule.cancel(id) }
    }

    fun setRecordingStorage(value: com.iptvplayer.core.common.RecordingStorage) =
        update { settingsRepository.setRecordingStorage(value) }

    /** How many SD twins the last fold hid; null until the user runs it. */
    private val _folded = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    val folded: StateFlow<Int?> = _folded

    fun foldSdHdDuplicates() {
        viewModelScope.launch { _folded.value = catalog.foldSdHdDuplicates() }
    }

    private val _logoResult = kotlinx.coroutines.flow.MutableStateFlow<LogoPackResult?>(null)
    val logoResult: StateFlow<LogoPackResult?> = _logoResult

    fun importLogoPack(uri: android.net.Uri) {
        viewModelScope.launch { _logoResult.value = logoPacks.import(uri) }
    }

    suspend fun exportBackup(): String = backup.export()

    suspend fun importBackup(raw: String) = backup.import(raw)

    /** Optional password for the backup file; empty means plain JSON. */
    private val _backupPassword = kotlinx.coroutines.flow.MutableStateFlow("")
    val backupPassword: StateFlow<String> = _backupPassword

    private val _backupError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val backupError: StateFlow<String?> = _backupError

    fun setBackupPassword(value: String) {
        _backupPassword.value = value
        _backupError.value = null
    }

    /** Serialises the backup, encrypted when a password is set. */
    suspend fun exportBackupEncrypted(): String {
        val plain = backup.export()
        val password = _backupPassword.value
        return if (password.isBlank()) plain else BackupCipher.encrypt(plain, password)
    }

    /** Imports a plain or encrypted backup, reporting a readable error. */
    suspend fun importBackupMaybeEncrypted(raw: String) {
        _backupError.value = null
        try {
            val plain = if (BackupCipher.isEncrypted(raw)) {
                val password = _backupPassword.value
                if (password.isBlank()) throw java.io.IOException("This backup is encrypted: enter its password")
                BackupCipher.decrypt(raw, password) ?: throw java.io.IOException("Wrong backup password")
            } else {
                raw
            }
            backup.import(plain)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _backupError.value = e.message ?: "The backup could not be restored"
        }
    }

    fun cancelReminder(id: Long) {
        viewModelScope.launch { reminderRepo.cancel(id) }
    }

    fun setParentalPin(pin: String?) {
        viewModelScope.launch { settingsRepository.setParentalPin(pin) }
    }

    fun setThemeMode(value: ThemeMode) = update { settingsRepository.setThemeMode(value) }

    fun setScreenBrightness(value: com.iptvplayer.core.common.ScreenBrightness) =
        update { settingsRepository.setScreenBrightness(value) }

    fun setNightMode(value: Boolean) = update { settingsRepository.setNightMode(value) }

    fun setGuideTextScale(value: Float) = update { settingsRepository.setGuideTextScale(value) }

    fun setTmdbKey(value: String) = update { settingsRepository.setTmdbApiKey(value) }

    fun setPrimaryAccent(value: com.iptvplayer.core.data.prefs.AccentColor) =
        update { settingsRepository.setPrimaryAccent(value) }

    fun setSecondaryAccent(value: com.iptvplayer.core.data.prefs.AccentColor) =
        update { settingsRepository.setSecondaryAccent(value) }

    fun setHardwareDecoding(value: Boolean) =
        update { settingsRepository.setHardwareDecoding(value) }

    fun setTunneledPlayback(value: Boolean) =
        update { settingsRepository.setTunneledPlayback(value) }

    fun setForceDisplayMode(value: Boolean) =
        update { settingsRepository.setForceDisplayMode(value) }

    fun setVideoSharpening(value: Boolean) =
        update { settingsRepository.setVideoSharpening(value) }

    fun setImagePreset(value: com.iptvplayer.core.data.prefs.ImagePreset) =
        update { settingsRepository.setImagePreset(value) }

    fun setLiveTargetOffset(ms: Int) =
        update { settingsRepository.setLiveTargetOffset(ms) }

    fun setTrustUnknownCertificates(value: Boolean) =
        viewModelScope.launch { settingsRepository.setTrustUnknownCertificates(value) }

    fun setMatchDisplayFrameRate(value: Boolean) =
        viewModelScope.launch { settingsRepository.setMatchDisplayFrameRate(value) }

    fun setLowLatencyMode(value: Boolean) =
        update { settingsRepository.setLowLatencyMode(value) }

    fun setBufferSeconds(value: Float) =
        update { settingsRepository.setBufferSize((value * 1000).toInt()) }

    /** Live rewind budget in megabytes; the player picks it up when it is built. */
    fun setLiveRewind(mb: Int) =
        update { settingsRepository.setLiveRewind(mb) }

    fun setTimeshiftEnabled(enabled: Boolean) =
        update { settingsRepository.setTimeshiftEnabled(enabled) }

    fun setTimeshiftStorage(storage: com.iptvplayer.core.data.prefs.TimeshiftStorage) =
        update { settingsRepository.setTimeshiftStorage(storage) }

    fun setTimeshiftMb(mb: Int) =
        update { settingsRepository.setTimeshiftMb(mb) }

    fun setPreferredAudioLanguage(value: String) =
        update { settingsRepository.setPreferredAudioLanguage(value) }

    fun setSubtitlesEnabled(value: Boolean) =
        update { settingsRepository.setSubtitlesEnabled(value) }

    fun setSubtitleTextScale(value: Float) =
        update { settingsRepository.setSubtitleTextScale(value) }

    fun setSubtitleColor(value: com.iptvplayer.core.common.SubtitleColor) =
        update { settingsRepository.setSubtitleColor(value) }

    fun setSubtitleEdge(value: com.iptvplayer.core.common.SubtitleEdge) =
        update { settingsRepository.setSubtitleEdge(value) }

    fun setAudioDelay(ms: Int) = update { settingsRepository.setAudioDelay(ms) }

    fun setLiveVolumeLeveling(value: Boolean) =
        update { settingsRepository.setLiveVolumeLeveling(value) }

    fun setLiveDialogueEnhancement(value: Boolean) =
        update { settingsRepository.setLiveDialogueEnhancement(value) }

    fun setBackgroundAudio(value: Boolean) =
        update { settingsRepository.setBackgroundAudio(value) }

    fun setArrowAction(value: com.iptvplayer.core.data.prefs.ArrowAction) =
        update { settingsRepository.setArrowAction(value) }

    /** Remaps one press kind of one remote button. */
    fun setRemoteButton(button: RemoteButton, kind: PressKind, action: RemoteAction) =
        update { settingsRepository.setRemoteButton(button, kind, action) }

    /** Back to the stock remote: every press keeps its built-in behaviour. */
    fun resetRemoteButtons() = update { settingsRepository.resetRemoteButtons() }

    fun setResumeLastChannel(value: Boolean) =
        update { settingsRepository.setResumeLastChannel(value) }

    fun setPlaybackEngine(value: com.iptvplayer.core.data.prefs.PlaybackEngine) =
        update { settingsRepository.setPlaybackEngine(value) }

    fun setOutputFormat(value: OutputFormat) = update { settingsRepository.setOutputFormat(value) }

    fun setAutoRefresh(value: Boolean) = update { settingsRepository.setAutoRefresh(value) }

    fun setSyncOnWifiOnly(value: Boolean) = update { settingsRepository.setSyncOnWifiOnly(value) }

    fun setFloatingSdCap(value: Boolean) = update { settingsRepository.setFloatingSdCap(value) }

    fun setRefreshIntervalHours(value: Int) =
        update { settingsRepository.setRefreshIntervalHours(value) }

    fun setEpgSync(value: Boolean) = update { settingsRepository.setEpgSync(value) }

    fun setEpgDaysToKeep(value: Int) = update { settingsRepository.setEpgDaysToKeep(value) }

    fun setKeepEpgHistoryHours(value: Int) =
        update { settingsRepository.setKeepEpgHistoryHours(value) }

    fun setUserAgent(value: String) = update { settingsRepository.setUserAgent(value) }

    fun refreshAll() {
        syncScheduler.refreshNow()
    }

    fun syncGuide() {
        syncScheduler.syncGuideNow()
    }

    private val _syncUrl = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val syncUrl: StateFlow<String?> = _syncUrl

    private val _syncError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError

    private val _syncDone = kotlinx.coroutines.flow.MutableStateFlow(false)
    val syncDone: StateFlow<Boolean> = _syncDone

    /** Serves this device's backup once and publishes the LAN link. */
    fun startSyncHost() {
        _syncDone.value = false
        _syncError.value = null
        viewModelScope.launch {
            val payload = exportBackupEncrypted()
            _syncUrl.value = lanSync.start { payload }
        }
    }

    fun stopSyncHost() {
        lanSync.stop()
        _syncUrl.value = null
    }

    /** Pulls the other device's backup and restores it here. */
    fun receiveSync(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _syncDone.value = false
            _syncError.value = null
            runCatching {
                val raw = LanSyncClient.fetch(url)
                importBackupMaybeEncrypted(raw)
                if (_backupError.value != null) throw java.io.IOException(_backupError.value)
            }.onSuccess {
                _syncDone.value = true
            }.onFailure { error ->
                _syncError.value = error.message ?: "Sync failed"
            }
            _syncUrl.value = null
        }
    }

    private fun update(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
