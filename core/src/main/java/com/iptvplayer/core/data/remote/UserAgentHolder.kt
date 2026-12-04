package com.iptvplayer.core.data.remote

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the User-Agent used for every request, including playback.
 *
 * Many providers reject the default OkHttp/ExoPlayer agent, so this is a user
 * setting. It lives here (and not in the request builders) because both the API
 * client and the player data sources need the current value.
 */
@Singleton
class UserAgentHolder @Inject constructor() {

    @Volatile
    private var custom: String? = null

    fun set(value: String?) {
        custom = value?.takeIf { it.isNotBlank() }
    }

    fun effective(): String = custom ?: DEFAULT

    companion object {
        const val DEFAULT = "IPTVPlayer/0.1 (Android)"
    }
}
