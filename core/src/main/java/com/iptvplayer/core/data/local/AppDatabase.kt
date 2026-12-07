package com.iptvplayer.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.local.dao.EpgDao
import com.iptvplayer.core.data.local.dao.EpgOverrideDao
import com.iptvplayer.core.data.local.dao.FavouriteDao
import com.iptvplayer.core.data.local.dao.PlaylistDao
import com.iptvplayer.core.data.local.dao.ProfileDao
import com.iptvplayer.core.data.local.dao.ReminderDao
import com.iptvplayer.core.data.local.dao.WatchHistoryDao
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgOverride
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Profile
import com.iptvplayer.core.data.model.Reminder
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.WatchHistory

@Database(
    entities = [
        Playlist::class,
        Category::class,
        Stream::class,
        Episode::class,
        EpgProgram::class,
        Favourite::class,
        Reminder::class,
        Profile::class,
        EpgOverride::class,
        WatchHistory::class,
    ],
    // v6 adds HTTP validators, manual EPG overrides and watch history. The
    // migration below is the only path: the app now ships to users, so a
    // destructive fallback would wipe their 20k-channel catalogue.
    // v8 only adds indices (guide boundary + search join); no table changes.
    version = 8,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun playlistDao(): PlaylistDao

    abstract fun catalogDao(): CatalogDao

    abstract fun epgDao(): EpgDao

    abstract fun favouriteDao(): FavouriteDao

    abstract fun reminderDao(): ReminderDao

    abstract fun profileDao(): ProfileDao

    abstract fun epgOverrideDao(): EpgOverrideDao

    abstract fun watchHistoryDao(): WatchHistoryDao

    companion object {
        const val NAME = "iptv.db"

        /**
         * v7 makes the stream identity kind-aware: the unique index includes
         * `kind`, so the same provider id can be a live channel and a movie.
         * Only the index changes, so the table is not recreated (no FK risk).
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS index_streams_playlistId_uid")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_streams_playlistId_uid_kind " +
                        "ON streams(playlistId, uid, kind)",
                )
            }
        }

        /**
         * v8 adds two indices and nothing else: `streams(playlistId, epgKey)`
         * for the guide search join and `epg_programs(endUtc)` for the
         * now-playing ticker. The names must match what Room generates from
         * the entity annotations, or it refuses to open the database.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_streams_playlistId_epgKey " +
                        "ON streams(playlistId, epgKey)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_epg_programs_endUtc " +
                        "ON epg_programs(endUtc)",
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN etag TEXT")
                db.execSQL("ALTER TABLE playlists ADD COLUMN lastModified TEXT")
                db.execSQL("ALTER TABLE playlists ADD COLUMN epgEtag TEXT")
                db.execSQL("ALTER TABLE playlists ADD COLUMN epgLastModified TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS epg_overrides (
                        playlistId INTEGER NOT NULL,
                        uid TEXT NOT NULL,
                        epgKey TEXT NOT NULL,
                        PRIMARY KEY(playlistId, uid),
                        FOREIGN KEY(playlistId) REFERENCES playlists(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_epg_overrides_playlistId ON epg_overrides(playlistId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS watch_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `key` TEXT NOT NULL,
                        playlistId INTEGER NOT NULL,
                        streamId INTEGER,
                        episodeId INTEGER,
                        kind TEXT NOT NULL,
                        title TEXT NOT NULL,
                        subtitle TEXT,
                        artworkUrl TEXT,
                        positionMs INTEGER NOT NULL,
                        durationMs INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_watch_history_key ON watch_history(`key`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_watch_history_updatedAt ON watch_history(updatedAt)")
            }
        }
    }
}
