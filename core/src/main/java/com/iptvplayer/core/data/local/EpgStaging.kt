package com.iptvplayer.core.data.local

import androidx.room.withTransaction
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.remote.DownloadMeta

/**
 * The guide is written here first and swapped in only when the parse finishes.
 *
 * The live table used to be cleared at the first batch, so a cancelled or failed
 * sync destroyed the guide the viewer already had. This table is invisible to
 * every read query: the old guide stays on screen while the new one is built,
 * and the swap at the end is one transaction.
 */
internal class EpgStaging(private val db: AppDatabase) {

    /** Drops a previous run's leftovers for this playlist. */
    suspend fun clear(playlistId: Long) {
        db.withTransaction {
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM epg_staging WHERE playlistId = ?",
                arrayOf(playlistId),
            )
        }
    }

    /**
     * Row id watermark before a source is parsed, so rows parsed from a source
     * that later fails can be dropped without touching the other sources.
     */
    suspend fun mark(playlistId: Long): Long = db.withTransaction {
        db.openHelper.readableDatabase
            .query(
                "SELECT COALESCE(MAX(id), 0) FROM epg_staging WHERE playlistId = ?",
                arrayOf(playlistId),
            )
            .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
    }

    /** Drops only the rows appended after [mark]. */
    suspend fun discardAfter(playlistId: Long, mark: Long) {
        db.withTransaction {
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM epg_staging WHERE playlistId = ? AND id > ?",
                arrayOf(playlistId, mark),
            )
        }
    }

    /** Appends one parsed batch. */
    suspend fun append(programmes: List<EpgProgram>) {
        if (programmes.isEmpty()) return
        db.withTransaction {
            val statement = db.openHelper.writableDatabase.compileStatement(
                """
                INSERT INTO epg_staging
                    (playlistId, xmltvChannelId, title, subtitle, description, startUtc,
                     endUtc, category, rating, episodeNumber, iconUrl, isNew)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            )
            try {
                programmes.forEach { program ->
                    statement.clearBindings()
                    statement.bindLong(1, program.playlistId)
                    statement.bindString(2, program.xmltvChannelId)
                    statement.bindString(3, program.title)
                    statement.bindNullable(4, program.subtitle)
                    statement.bindNullable(5, program.description)
                    statement.bindLong(6, program.startUtc)
                    statement.bindLong(7, program.endUtc)
                    statement.bindNullable(8, program.category)
                    statement.bindNullable(9, program.rating)
                    statement.bindNullable(10, program.episodeNumber)
                    statement.bindNullable(11, program.iconUrl)
                    statement.bindLong(12, if (program.isNew) 1 else 0)
                    statement.executeInsert()
                }
            } finally {
                statement.close()
            }
        }
    }

    /**
     * Replaces only the stored windows of the channels the new guide covers,
     * then inserts the staged rows, prunes this playlist's history, refreshes
     * its count and validators and clears staging — all in one transaction.
     *
     * Channels absent from the staged guide are left untouched; expired
     * history is pruned only for this playlist.
     */
    suspend fun swap(
        playlistId: Long,
        windowStart: Long,
        windowEnd: Long,
        validators: DownloadMeta? = null,
    ): Int = db.withTransaction {
        val database = db.openHelper.writableDatabase
        database.execSQL(
            """
            DELETE FROM epg_programs
            WHERE playlistId = ? AND xmltvChannelId IN (
                SELECT DISTINCT xmltvChannelId FROM epg_staging WHERE playlistId = ?
            ) AND endUtc > ? AND startUtc < ?
            """.trimIndent(),
            arrayOf(playlistId, playlistId, windowStart, windowEnd),
        )
        copyStagingToLive(database, playlistId)
        database.execSQL(
            "DELETE FROM epg_staging WHERE playlistId = ?",
            arrayOf(playlistId),
        )
        finishActivation(database, playlistId, windowStart, validators)
    }

    /**
     * Merges staged rows into the stored guide without replacing the existing
     * window. Used when the primary source answered 304: the rows already on
     * disk are still current, and only the extra sources were parsed.
     *
     * Prune, count and validator updates still commit with the merge.
     */
    suspend fun merge(
        playlistId: Long,
        windowStart: Long = Long.MIN_VALUE,
        validators: DownloadMeta? = null,
    ): Int = db.withTransaction {
        val database = db.openHelper.writableDatabase
        copyStagingToLive(database, playlistId)
        database.execSQL(
            "DELETE FROM epg_staging WHERE playlistId = ?",
            arrayOf(playlistId),
        )
        finishActivation(database, playlistId, windowStart, validators)
    }

    private fun copyStagingToLive(database: androidx.sqlite.db.SupportSQLiteDatabase, playlistId: Long) {
        database.execSQL(
            """
            INSERT OR REPLACE INTO epg_programs
                (playlistId, xmltvChannelId, title, subtitle, description, startUtc,
                 endUtc, category, rating, episodeNumber, iconUrl, isNew)
            SELECT playlistId, xmltvChannelId, title, subtitle, description, startUtc,
                   endUtc, category, rating, episodeNumber, iconUrl, isNew
            FROM epg_staging WHERE playlistId = ?
            """.trimIndent(),
            arrayOf(playlistId),
        )
    }

    private fun finishActivation(
        database: androidx.sqlite.db.SupportSQLiteDatabase,
        playlistId: Long,
        windowStart: Long,
        validators: DownloadMeta?,
    ): Int {
        database.execSQL(
            "DELETE FROM epg_programs WHERE playlistId = ? AND endUtc < ?",
            arrayOf(playlistId, windowStart),
        )
        val stored = database
            .query(
                "SELECT COUNT(*) FROM epg_programs WHERE playlistId = ?",
                arrayOf(playlistId),
            )
            .use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }
        if (validators != null) {
            database.execSQL(
                """
                UPDATE playlists
                SET epgProgramCount = ?, epgEtag = ?, epgLastModified = ?
                WHERE id = ?
                """.trimIndent(),
                arrayOf<Any?>(stored, validators.etag, validators.lastModified, playlistId),
            )
        } else {
            database.execSQL(
                "UPDATE playlists SET epgProgramCount = ? WHERE id = ?",
                arrayOf<Any?>(stored, playlistId),
            )
        }
        return stored
    }
}

private fun androidx.sqlite.db.SupportSQLiteStatement.bindNullable(index: Int, value: String?) {
    if (value == null) bindNull(index) else bindString(index, value)
}
