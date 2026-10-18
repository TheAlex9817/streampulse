package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.dao.ProfileDao
import com.iptvplayer.core.data.model.Profile
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepository @Inject constructor(
    private val dao: ProfileDao,
) {
    fun observeAll(): Flow<List<Profile>> = dao.observeAll()

    suspend fun byId(id: Long): Profile? = dao.byId(id)

    suspend fun count(): Int = dao.count()

    suspend fun add(profile: Profile): Long {
        if (profile.isDefault) dao.clearDefault()
        return dao.insert(profile)
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun setDefault(id: Long) {
        dao.clearDefault()
        dao.setDefault(id)
    }
}
