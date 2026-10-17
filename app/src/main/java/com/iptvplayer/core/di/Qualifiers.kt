package com.iptvplayer.core.di

import javax.inject.Qualifier

/** Application-lifetime scope for work that must outlive any screen. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/** OkHttp client configured for long downloads (playlists, guides). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DownloadClient

/**
 * OkHttp client used for media playback: long read timeout, no call timeout
 * (a progressive live stream is a single request that lasts as long as the user
 * watches).
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PlaybackClient
