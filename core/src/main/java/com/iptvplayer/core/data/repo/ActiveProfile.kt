package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.prefs.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which profile's data is being read and written.
 *
 * The setting can be unset, in which case the default profile (or the first
 * one) is the active one. An interface keeps callers testable without a
 * DataStore.
 */
interface ActiveProfileProvider {
    fun profile(): Flow<Long>
    suspend fun profileId(): Long
}

@Singleton
class SettingsActiveProfile @Inject constructor(
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository,
) : ActiveProfileProvider {

    override fun profile(): Flow<Long> = combine(
        settings.settings.map { it.activeProfileId }.distinctUntilChanged(),
        profiles.observeAll(),
    ) { active, all ->
        active ?: all.firstOrNull { it.isDefault }?.id ?: all.firstOrNull()?.id ?: 0L
    }.distinctUntilChanged()

    override suspend fun profileId(): Long = profile().first()
}
