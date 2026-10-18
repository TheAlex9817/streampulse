package com.iptvplayer.core.di

import android.content.Context
import androidx.room.Room
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.local.dao.EpgDao
import com.iptvplayer.core.data.local.dao.FavouriteDao
import com.iptvplayer.core.data.local.dao.PlaylistDao
import com.iptvplayer.core.data.local.dao.ProfileDao
import com.iptvplayer.core.data.local.dao.ReminderDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            // Schema v1: no released version to migrate from yet. Proper
            // migrations start with the first public release.
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun providePlaylistDao(db: AppDatabase): PlaylistDao = db.playlistDao()

    @Provides
    fun provideCatalogDao(db: AppDatabase): CatalogDao = db.catalogDao()

    @Provides
    fun provideEpgDao(db: AppDatabase): EpgDao = db.epgDao()

    @Provides
    fun provideFavouriteDao(db: AppDatabase): FavouriteDao = db.favouriteDao()

    @Provides
    fun provideReminderDao(db: AppDatabase): ReminderDao = db.reminderDao()

    @Provides
    fun provideProfileDao(db: AppDatabase): ProfileDao = db.profileDao()
}
