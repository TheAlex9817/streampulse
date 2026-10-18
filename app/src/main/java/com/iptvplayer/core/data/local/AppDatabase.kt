package com.iptvplayer.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.local.dao.EpgDao
import com.iptvplayer.core.data.local.dao.PlaylistDao
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream

@Database(
    entities = [Playlist::class, Category::class, Stream::class, Episode::class, EpgProgram::class],
    // v2 adds the `episodes` table. The app has not been released yet, so there
    // is no user data to migrate: DatabaseModule's fallbackToDestructiveMigration
    // wipes and recreates the schema, and no Migration object is needed.
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun playlistDao(): PlaylistDao

    abstract fun catalogDao(): CatalogDao

    abstract fun epgDao(): EpgDao

    companion object {
        const val NAME = "iptv.db"
    }
}
