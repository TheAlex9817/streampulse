package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A user profile. Profiles share the same catalogue (playlists are global) but
 * each one can carry its own parental PIN and, later, its own settings.
 */
@Entity(tableName = "profiles")
data class Profile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Index into the avatar palette; the UI maps it to a colour + icon. */
    val avatarIndex: Int = 0,
    /** Four-digit PIN, or null when the profile is unlocked. */
    val pin: String? = null,
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)
