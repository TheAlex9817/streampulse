package com.iptvplayer.core.security

import com.iptvplayer.core.data.prefs.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Unlocks what the parental PIN protects, for the running session only.
 *
 * The PIN is stored in settings; this gate answers "was it typed already" so a
 * viewer does not type it again on every screen. A process restart locks
 * everything again, which is what a parent expects from turning the TV off.
 */
@Singleton
class ParentalGate @Inject constructor(
    private val settings: SettingsRepository,
) {

    private val _categoriesUnlocked = MutableStateFlow(false)
    val categoriesUnlocked: StateFlow<Boolean> = _categoriesUnlocked.asStateFlow()

    private val _settingsUnlocked = MutableStateFlow(false)
    val settingsUnlocked: StateFlow<Boolean> = _settingsUnlocked.asStateFlow()

    suspend fun hasPin(): Boolean = !settings.settings.first().parentalPin.isNullOrBlank()

    suspend fun verify(pin: String): Boolean {
        val expected = settings.settings.first().parentalPin ?: return false
        return expected.isNotBlank() && expected == pin
    }

    fun revealCategories() {
        _categoriesUnlocked.value = true
    }

    fun unlockSettings() {
        _settingsUnlocked.value = true
    }
}
