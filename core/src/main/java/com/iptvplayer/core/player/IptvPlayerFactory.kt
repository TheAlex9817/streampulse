package com.iptvplayer.core.player

import android.content.Context
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.di.PlaybackClient
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.UserAgentHolder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds [IptvPlayer] instances. Players are per-screen (a live stream or a movie
 * needs its own instance and has to be released with it), so the factory exists
 * just to inject the dependencies and the current settings snapshot.
 */
@Singleton
class IptvPlayerFactory @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:PlaybackClient private val httpClient: OkHttpClient,
    private val userAgentHolder: UserAgentHolder,
    private val settingsRepository: SettingsRepository,
    private val certificatePolicy: CertificatePolicy,
) {

    /**
     * [timeshift] lets a caller opt out of the local ring. The multiview does:
     * four panes would mean four upstream connections and four times the memory
     * or disk budget, which is not what the viewer turned on.
     */
    suspend fun create(enableCast: Boolean = true, timeshift: Boolean = true): IptvPlayer {
        val settings = settingsRepository.settings.first()
        return IptvPlayer(
            context = context,
            httpClient = httpClient,
            userAgent = userAgentHolder.effective(),
            settings = if (timeshift) settings else settings.copy(timeshiftEnabled = false),
            trustsUnknownCertificates = certificatePolicy.trustsEverything(),
            enableCast = enableCast,
        )
    }
}
