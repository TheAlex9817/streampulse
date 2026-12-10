package com.iptvplayer.feature.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvplayer.core.data.model.Profile
import com.iptvplayer.core.data.repo.ProfileRepository
import com.iptvplayer.core.data.prefs.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProfilePickerViewModel @Inject constructor(
    private val profileRepo: ProfileRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val profiles: StateFlow<List<Profile>> = profileRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    fun add(name: String, pin: String?) {
        viewModelScope.launch {
            profileRepo.add(Profile(name = name.trim().ifBlank { "Profile" }, pin = pin?.takeIf { it.length == 4 }))
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch { profileRepo.delete(id) }
    }

    fun setDefault(id: Long) {
        viewModelScope.launch { profileRepo.setDefault(id) }
    }

    /** Makes this the profile whose history and settings are used. */
    fun setActive(id: Long) {
        viewModelScope.launch { settings.setActiveProfile(id) }
    }

    fun setPin(id: Long, pin: String?) {
        viewModelScope.launch {
            val current = profileRepo.byId(id) ?: return@launch
            profileRepo.add(current.copy(pin = pin?.takeIf { it.length == 4 }))
        }
    }
}
