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
    @ApplicationContext private val context: Context,
    @PlaybackClient private val httpClient: OkHttpClient,
    private val userAgentHolder: UserAgentHolder,
    private val settingsRepository: SettingsRepository,
    private val certificatePolicy: CertificatePolicy,
) {

    suspend fun create(enableCast: Boolean = true): IptvPlayer {
        val settings = settingsRepository.settings.first()
        return IptvPlayer(
            context = context,
            httpClient = httpClient,
            userAgent = userAgentHolder.effective(),
            settings = settings,
            trustsUnknownCertificates = certificatePolicy.trustsEverything(),
            enableCast = enableCast,
        )
    }
}
