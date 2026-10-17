package com.iptvplayer.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.local.dao.EpgDao
import com.iptvplayer.core.data.local.dao.PlaylistDao
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Stream

@Database(
    entities = [Playlist::class, Category::class, Stream::class, EpgProgram::class],
    version = 1,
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
