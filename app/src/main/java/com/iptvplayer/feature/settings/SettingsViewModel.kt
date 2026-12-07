package com.iptvplayer.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.backup.BackupManager
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.prefs.ThemeMode
import com.iptvplayer.core.data.repo.ReminderRepository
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
    private val backup: BackupManager,
) : ViewModel() {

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

    suspend fun exportBackup(): String = backup.export()

    suspend fun importBackup(raw: String) = backup.import(raw)

    fun cancelReminder(id: Long) {
        viewModelScope.launch { reminderRepo.cancel(id) }
    }

    fun setParentalPin(pin: String?) {
        viewModelScope.launch { settingsRepository.setParentalPin(pin) }
    }

    fun setThemeMode(value: ThemeMode) = update { settingsRepository.setThemeMode(value) }

    fun setHardwareDecoding(value: Boolean) =
        update { settingsRepository.setHardwareDecoding(value) }

    fun setTrustUnknownCertificates(value: Boolean) =
        viewModelScope.launch { settingsRepository.setTrustUnknownCertificates(value) }

    fun setMatchDisplayFrameRate(value: Boolean) =
        viewModelScope.launch { settingsRepository.setMatchDisplayFrameRate(value) }

    fun setLowLatencyMode(value: Boolean) =
        update { settingsRepository.setLowLatencyMode(value) }

    fun setBufferSeconds(value: Float) =
        update { settingsRepository.setBufferSize((value * 1000).toInt()) }

    fun setPreferredAudioLanguage(value: String) =
        update { settingsRepository.setPreferredAudioLanguage(value) }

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

    private fun update(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
