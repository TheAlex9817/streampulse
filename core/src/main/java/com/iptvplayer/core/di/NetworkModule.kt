package com.iptvplayer.core.di

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.applyCertificatePolicy
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.settingsDataStore

    @Provides
    @Singleton
    fun provideOkHttpClient(
        @ApplicationContext context: Context,
        userAgentInterceptor: UserAgentInterceptor,
        certificatePolicy: CertificatePolicy,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .applyCertificatePolicy(certificatePolicy)
            // Fail fast on zapping: a dead server should surface as an error in
            // ~8s, not leave a black screen for 15s.
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(userAgentInterceptor)
        // Read from the manifest instead of BuildConfig: KSP cannot see the
        // BuildConfig class AGP generates, and referencing it here breaks Hilt.
        if (context.isDebuggable()) {
            builder.addInterceptor(
                HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC },
            )
        }
        return builder.build()
    }

    /**
     * Shares the connection pool and dispatcher with the API client, but does not
     * time out halfway through a 200 MB guide.
     */
    @Provides
    @Singleton
    @DownloadClient
    fun provideDownloadClient(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.MINUTES)
        .build()

    @Provides
    @Singleton
    @PlaybackClient
    fun providePlaybackClient(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .build()
}

private fun Context.isDebuggable(): Boolean =
    applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
