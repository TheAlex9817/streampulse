package com.iptvplayer.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.iptvplayer.core.data.local.dao.ArtworkCacheDao
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.local.dao.EpgDao
import com.iptvplayer.core.data.local.dao.EpgOverrideDao
import com.iptvplayer.core.data.local.dao.FavouriteDao
import com.iptvplayer.core.data.local.dao.PlaylistDao
import com.iptvplayer.core.data.local.dao.ProfileDao
import com.iptvplayer.core.data.local.dao.ReminderDao
import com.iptvplayer.core.data.local.dao.ScheduledRecordingDao
import com.iptvplayer.core.data.local.dao.StreamSourceDao
import com.iptvplayer.core.data.local.dao.StreamStatsDao
import com.iptvplayer.core.data.local.dao.WatchHistoryDao
import com.iptvplayer.core.data.model.ArtworkCache
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgOverride
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.Profile
import com.iptvplayer.core.data.model.Reminder
import com.iptvplayer.core.data.model.ScheduledRecording
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamSource
import com.iptvplayer.core.data.model.StreamStats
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
        ScheduledRecording::class,
        StreamSource::class,
        StreamStats::class,
        ArtworkCache::class,
        EpgStagingRow::class,
        EpgActiveGeneration::class,
    ],
    // v6 adds HTTP validators, manual EPG overrides and watch history. The
    // migration below is the only path: the app now ships to users, so a
    // destructive fallback would wipe their 20k-channel catalogue.
    // v8 only adds indices (guide boundary + search join); no table changes.
    // v9 adds the catch-up template and archive days to streams.
    // v10 adds scheduled recordings.
    // v11 adds the user's channel/category overrides.
    // v12 adds the per-channel guide time offset.
    // v13 adds per-channel audio and subtitle language preferences.
    // v14 adds the radio flag.
    // v15 adds the "show on Android TV home" flag.
    // v16 adds the custom logo path.
    // v17 adds the provider's archive type.
    // v18 adds the per-channel decoder preference.
    // v19 adds the persisted external subtitle.
    // v20 keys the watch history by profile.
    // v21 lets a reminder carry its channel and switch to it.
    // v22 adds the alternative sources of a channel.
    // v23 remembers the best picture each channel has delivered.
    // v24 keeps the provider account snapshot (expiry, connections, trial).
    // v25 lets a category require the parental PIN.
    // v26 caches TMDB artwork per catalogue item.
    // v27 stages the guide before replacing the live one.
    // v28 makes favourites unique per (playlist, uid, kind).
    // v29 adds the EPG generation pointer, the staging index and stable
    // provider order.
    version = 29,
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

    abstract fun scheduledRecordingDao(): ScheduledRecordingDao

    abstract fun streamSourceDao(): StreamSourceDao

    abstract fun streamStatsDao(): StreamStatsDao

    abstract fun artworkCacheDao(): ArtworkCacheDao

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

        /** v9 adds catch-up playback metadata to streams; existing rows keep none. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN catchupSource TEXT")
                db.execSQL("ALTER TABLE streams ADD COLUMN catchupDays INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v10 adds the table that holds programmed recordings. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scheduled_recordings` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `playlistId` INTEGER NOT NULL,
                        `uid` TEXT NOT NULL,
                        `streamId` INTEGER,
                        `channelName` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `startUtc` INTEGER NOT NULL,
                        `endUtc` INTEGER NOT NULL,
                        `recurrence` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `filePath` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_scheduled_recordings_startUtc ON scheduled_recordings(startUtc)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_scheduled_recordings_playlistId_uid_startUtc " +
                        "ON scheduled_recordings(playlistId, uid, startUtc)",
                )
            }
        }

        /** v11 adds the user's own channel and category preferences. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE streams ADD COLUMN customName TEXT")
                db.execSQL("ALTER TABLE streams ADD COLUMN manualNumber INTEGER")
                db.execSQL("ALTER TABLE streams ADD COLUMN tag TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_streams_tag ON streams(tag)")
                db.execSQL("ALTER TABLE categories ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE categories ADD COLUMN customName TEXT")
            }
        }

        /** v12 adds the per-channel EPG offset (minutes) and extra guide sources. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN epgOffsetMinutes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE playlists ADD COLUMN epgUrls TEXT")
            }
        }

        /** v13 adds the per-channel audio and subtitle language. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN audioLanguage TEXT")
                db.execSQL("ALTER TABLE streams ADD COLUMN subtitleLanguage TEXT")
            }
        }

        /** v14 adds the radio flag. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN isRadio INTEGER NOT NULL DEFAULT 0")
                // The flag is normally set by the importer; existing rows get a
                // one-time best-effort fill so the Radio filter works before
                // the next playlist refresh.
                db.execSQL(
                    """
                    UPDATE streams SET isRadio = 1
                    WHERE lower(streamUrl) LIKE '%.mp3%'
                       OR lower(streamUrl) LIKE '%.aac%'
                       OR lower(streamUrl) LIKE '%.ogg%'
                       OR lower(streamUrl) LIKE '%.opus%'
                       OR lower(streamUrl) LIKE '%.m4a%'
                       OR lower(streamUrl) LIKE '%.flac%'
                       OR lower(streamUrl) LIKE '%.wav%'
                       OR lower(name) LIKE '%radio%'
                    """.trimIndent(),
                )
            }
        }

        /** v15 adds the "show on Android TV home" flag. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN showOnTvHome INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v16 adds the logo chosen from the user's pack. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN customLogoPath TEXT")
            }
        }

        /** v17 adds the provider's archive type. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN catchupType TEXT")
            }
        }

        /** v18 adds the per-channel decoder preference. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN forceSoftwareDecoder INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v19 adds the persisted external subtitle URI. */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN subtitleUri TEXT")
            }
        }

        /**
         * v20 keys the watch history by profile. Existing rows go to the
         * default profile, so nobody loses their resume points.
         */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE watch_history ADD COLUMN profileId INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE watch_history SET profileId = COALESCE(
                        (SELECT id FROM profiles WHERE isDefault = 1 LIMIT 1),
                        (SELECT id FROM profiles ORDER BY id LIMIT 1),
                        0
                    )
                    """.trimIndent(),
                )
                db.execSQL("DROP INDEX IF EXISTS index_watch_history_key")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_watch_history_profileId_key " +
                        "ON watch_history(profileId, key)",
                )
            }
        }

        /**
         * v21 lets a reminder carry the channel it was set on and whether it
         * should open it. Old rows keep 0/false, so they stay notifications.
         */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN streamId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE reminders ADD COLUMN autoSwitch INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v22: extra URLs a channel can fail over to. */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS stream_sources (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        streamId INTEGER NOT NULL,
                        url TEXT NOT NULL,
                        position INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(streamId) REFERENCES streams(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_stream_sources_streamId ON stream_sources(streamId)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_stream_sources_streamId_position " +
                        "ON stream_sources(streamId, position)",
                )
            }
        }

        /** v23: the best resolution and bitrate seen per channel. */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS stream_stats (
                        streamId INTEGER PRIMARY KEY NOT NULL,
                        width INTEGER NOT NULL,
                        height INTEGER NOT NULL,
                        bitrateBps INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(streamId) REFERENCES streams(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
            }
        }

        /** v24: the last account snapshot of an Xtream playlist. */
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN accountStatus TEXT")
                db.execSQL("ALTER TABLE playlists ADD COLUMN accountExpiresAt INTEGER")
                db.execSQL("ALTER TABLE playlists ADD COLUMN accountMaxConnections INTEGER")
                db.execSQL("ALTER TABLE playlists ADD COLUMN accountActiveConnections INTEGER")
                db.execSQL("ALTER TABLE playlists ADD COLUMN accountTrial INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE playlists ADD COLUMN accountCheckedAt INTEGER")
            }
        }

        /** v25: locked (parental) channel groups. */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v28: favourites are unique per (playlist, uid, kind).
         *
         * The old key left the kind out, so a live channel and a movie that
         * happened to share a uid collided and the second star was dropped. The
         * new index only adds a column, so no existing row can violate it: no
         * dedupe is needed before it is created.
         */
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS index_favourites_playlistId_uid")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_favourites_playlistId_uid_kind " +
                        "ON favourites (playlistId, uid, kind)",
                )
            }
        }

        /**
         * v29: the guide becomes generation-based and provider order is stored
         * separately from display order.
         *
         * Existing guide rows become generation 1 and the playlist pointer is
         * set to it, so the upgrade keeps the current guide visible. The old
         * guide indices are widened with the generation; the staging table gets
         * its missing playlist index. Existing streams keep their exact order
         * because providerOrder is backfilled from sortIndex.
         */
        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE epg_programs ADD COLUMN generation INTEGER NOT NULL DEFAULT 1",
                )
                db.execSQL("DROP INDEX IF EXISTS index_epg_programs_playlistId_xmltvChannelId_startUtc")
                db.execSQL("DROP INDEX IF EXISTS index_epg_programs_playlistId_startUtc_endUtc")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "index_epg_programs_playlistId_generation_xmltvChannelId_startUtc " +
                        "ON epg_programs (playlistId, generation, xmltvChannelId, startUtc)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "index_epg_programs_playlistId_generation_startUtc_endUtc " +
                        "ON epg_programs (playlistId, generation, startUtc, endUtc)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS epg_active_generation (
                        playlistId INTEGER NOT NULL,
                        generation INTEGER NOT NULL,
                        PRIMARY KEY(playlistId),
                        FOREIGN KEY(playlistId) REFERENCES playlists(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO epg_active_generation (playlistId, generation)
                    SELECT DISTINCT playlistId, 1 FROM epg_programs
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_epg_staging_playlistId " +
                        "ON epg_staging (playlistId)",
                )
                db.execSQL(
                    "ALTER TABLE streams ADD COLUMN providerOrder INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL("UPDATE streams SET providerOrder = sortIndex")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_streams_playlistId_kind_providerOrder " +
                        "ON streams (playlistId, kind, providerOrder)",
                )
            }
        }

        /**
         * v27: the guide is staged before it replaces the stored one.
         *
         * The importer used to delete the live window before reading it, so a
         * cancelled or failed sync left the viewer without a guide. New rows land
         * in `epg_staging` and are swapped in only when the parse finishes; the
         * reads never see the table, so the old guide stays visible meanwhile.
         */
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS epg_staging (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        playlistId INTEGER NOT NULL,
                        xmltvChannelId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        subtitle TEXT,
                        description TEXT,
                        startUtc INTEGER NOT NULL,
                        endUtc INTEGER NOT NULL,
                        category TEXT,
                        rating TEXT,
                        episodeNumber TEXT,
                        iconUrl TEXT,
                        isNew INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        /** v26: TMDB posters cached by stable catalogue identity. */
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS artwork_cache (
                        playlistId INTEGER NOT NULL,
                        uid TEXT NOT NULL,
                        posterUrl TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(playlistId, uid)
                    )
                    """.trimIndent(),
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
