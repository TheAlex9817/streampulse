package com.iptvplayer.core.data.local

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.remote.DownloadMeta

/**
 * Builds one guide generation beside the live one and activates it at the end.
 *
 * Parsed batches are written straight to `epg_programs` under a new, inactive
 * generation, invisible to every read because the DAO filters on
 * `epg_active_generation`. The final swap copies only the untouched channels
 * from the live generation, then flips the pointer in its own short transaction.
 * A failed or cancelled sync drops the inactive generation and never touches the
 * guide the viewer is reading.
 */
internal class EpgStaging(private val db: AppDatabase) {

    private val buildGenerations = HashMap<Long, Long>()

    /** Drops a previous run's leftovers for this playlist. */
    suspend fun clear(playlistId: Long) {
        db.withTransaction {
            val database = db.openHelper.writableDatabase
            database.execSQL(
                "DELETE FROM epg_staging WHERE playlistId = ?",
                arrayOf(playlistId),
            )
            database.execSQL(
                """
                DELETE FROM epg_programs
                WHERE playlistId = ?
                  AND NOT EXISTS (
                    SELECT 1 FROM epg_active_generation g
                    WHERE g.playlistId = epg_programs.playlistId
                      AND g.generation = epg_programs.generation
                  )
                """.trimIndent(),
                arrayOf(playlistId),
            )
        }
        buildGenerations.remove(playlistId)
    }

    /**
     * Row id watermark before a source is parsed, so rows parsed from a source
     * that later fails can be dropped without touching the other sources.
     */
    suspend fun mark(playlistId: Long): Long = db.withTransaction {
        val database = db.openHelper.writableDatabase
        val generation = buildGeneration(database, playlistId)
        database
            .query(
                """
                SELECT COALESCE(MAX(id), 0) FROM epg_programs
                WHERE playlistId = ? AND generation = ?
                """.trimIndent(),
                arrayOf(playlistId, generation),
            )
            .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
    }

    /** Drops only the rows appended after [mark]. */
    suspend fun discardAfter(playlistId: Long, mark: Long) {
        db.withTransaction {
            val database = db.openHelper.writableDatabase
            val generation = buildGenerations[playlistId] ?: return@withTransaction
            database.execSQL(
                "DELETE FROM epg_programs WHERE playlistId = ? AND generation = ? AND id > ?",
                arrayOf(playlistId, generation, mark),
            )
            database.execSQL(
                "DELETE FROM epg_staging WHERE playlistId = ? AND id > ?",
                arrayOf(playlistId, mark),
            )
        }
    }

    /** Appends one parsed batch into the inactive build generation. */
    suspend fun append(programmes: List<EpgProgram>) {
        if (programmes.isEmpty()) return
        db.withTransaction {
            val database = db.openHelper.writableDatabase
            for ((playlistId, rows) in programmes.groupBy { it.playlistId }) {
                val generation = buildGeneration(database, playlistId)
                rows.chunked(INSERT_CHUNK_ROWS).forEach { chunk ->
                    insertChunk(database, generation, chunk)
                }
            }
        }
    }

    /**
     * Replaces only the stored windows of the channels the new guide covers,
     * then activates the build generation in a pointer-only transaction and
     * lazily removes the old generations.
     *
     * Channels absent from the staged guide are copied from the live generation
     * into the new one; expired history is pruned only for this playlist.
     */
    suspend fun swap(
        playlistId: Long,
        windowStart: Long,
        windowEnd: Long,
        validators: DownloadMeta? = null,
    ): Int {
        val (generation, stored) = db.withTransaction {
            val database = db.openHelper.writableDatabase
            val generation = buildGeneration(database, playlistId)
            // Snapshot the covered channels outside epg_programs: inserting
            // copied rows into the table must not change the covered set while
            // the SELECT runs.
            database.execSQL("DROP TABLE IF EXISTS temp.epg_build_covered")
            database.execSQL(
                "CREATE TEMP TABLE epg_build_covered (xmltvChannelId TEXT PRIMARY KEY)",
            )
            try {
                database.execSQL(
                    """
                    INSERT OR IGNORE INTO temp.epg_build_covered (xmltvChannelId)
                    SELECT DISTINCT xmltvChannelId FROM epg_programs
                    WHERE playlistId = ? AND generation = ?
                    """.trimIndent(),
                    arrayOf(playlistId, generation),
                )
                // Carry over untouched channels from the live generation. Rows
                // of a covered channel inside the new window are dropped by the
                // new guide.
                copyLiveRows(
                    database = database,
                    playlistId = playlistId,
                    generation = generation,
                    notCoveredWindowSql = """
                        old.endUtc >= ?
                        AND NOT (
                            old.xmltvChannelId IN (
                                SELECT xmltvChannelId FROM temp.epg_build_covered
                            )
                            AND old.endUtc > ? AND old.startUtc < ?
                        )
                    """.trimIndent(),
                    args = arrayOf(generation, playlistId, windowStart, windowStart, windowEnd),
                )
            } finally {
                database.execSQL("DROP TABLE IF EXISTS temp.epg_build_covered")
            }
            database.execSQL(
                "DELETE FROM epg_programs WHERE playlistId = ? AND generation = ? AND endUtc < ?",
                arrayOf(playlistId, generation, windowStart),
            )
            database.execSQL(
                "DELETE FROM epg_staging WHERE playlistId = ?",
                arrayOf(playlistId),
            )
            generation to storedCount(database, playlistId, generation)
        }
        activate(playlistId, generation, stored, validators)
        buildGenerations.remove(playlistId)
        retireOldGenerations(playlistId, generation)
        return stored
    }

    /**
     * Merges staged rows into the stored guide without replacing the existing
     * window. Used when the primary source answered 304: the rows already on
     * disk are still current, and only the extra sources were parsed.
     *
     * Prune, count and validator updates still commit with the activation.
     */
    suspend fun merge(
        playlistId: Long,
        windowStart: Long = Long.MIN_VALUE,
        validators: DownloadMeta? = null,
    ): Int {
        val (generation, stored) = db.withTransaction {
            val database = db.openHelper.writableDatabase
            val generation = buildGeneration(database, playlistId)
            copyLiveRows(
                database = database,
                playlistId = playlistId,
                generation = generation,
                notCoveredWindowSql = "old.endUtc >= ?",
                args = arrayOf(generation, playlistId, windowStart),
            )
            database.execSQL(
                "DELETE FROM epg_programs WHERE playlistId = ? AND generation = ? AND endUtc < ?",
                arrayOf(playlistId, generation, windowStart),
            )
            database.execSQL(
                "DELETE FROM epg_staging WHERE playlistId = ?",
                arrayOf(playlistId),
            )
            generation to storedCount(database, playlistId, generation)
        }
        activate(playlistId, generation, stored, validators)
        buildGenerations.remove(playlistId)
        retireOldGenerations(playlistId, generation)
        return stored
    }

    private fun buildGeneration(database: SupportSQLiteDatabase, playlistId: Long): Long =
        buildGenerations.getOrPut(playlistId) {
            val active = database
                .query(
                    "SELECT generation FROM epg_active_generation WHERE playlistId = ?",
                    arrayOf(playlistId),
                )
                .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
            val maxExisting = database
                .query(
                    "SELECT COALESCE(MAX(generation), 0) FROM epg_programs WHERE playlistId = ?",
                    arrayOf(playlistId),
                )
                .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
            maxOf(active, maxExisting) + 1
        }

    private fun copyLiveRows(
        database: SupportSQLiteDatabase,
        playlistId: Long,
        generation: Long,
        notCoveredWindowSql: String,
        args: Array<Any?>,
    ) {
        database.execSQL(
            """
            INSERT OR IGNORE INTO epg_programs
                (playlistId, generation, xmltvChannelId, title, subtitle, description,
                 startUtc, endUtc, category, rating, episodeNumber, iconUrl, isNew)
            SELECT old.playlistId, ?, old.xmltvChannelId, old.title, old.subtitle,
                   old.description, old.startUtc, old.endUtc, old.category, old.rating,
                   old.episodeNumber, old.iconUrl, old.isNew
            FROM epg_programs old
            WHERE old.playlistId = ?
              AND EXISTS (
                SELECT 1 FROM epg_active_generation g
                WHERE g.playlistId = old.playlistId AND g.generation = old.generation
              )
              AND $notCoveredWindowSql
            """.trimIndent(),
            args,
        )
    }

    private fun storedCount(
        database: SupportSQLiteDatabase,
        playlistId: Long,
        generation: Long,
    ): Int = database
        .query(
            """
            SELECT COUNT(*) FROM epg_programs
            WHERE playlistId = ? AND generation = ?
            """.trimIndent(),
            arrayOf(playlistId, generation),
        )
        .use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    /**
     * Activation is one tiny transaction: replace the pointer row and refresh
     * the playlist's guide metadata. No guide rows are written here.
     */
    private suspend fun activate(
        playlistId: Long,
        generation: Long,
        stored: Int,
        validators: DownloadMeta?,
    ) {
        db.withTransaction {
            val database = db.openHelper.writableDatabase
            database.execSQL(
                "INSERT OR REPLACE INTO epg_active_generation (playlistId, generation) VALUES (?, ?)",
                arrayOf(playlistId, generation),
            )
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
        }
    }

    /**
     * Lazy cleanup, after activation has committed: drop every generation that
     * is not the active one. If this is interrupted, the next sync's clear
     * repeats it and reads stay on the active pointer.
     */
    private suspend fun retireOldGenerations(playlistId: Long, activeGeneration: Long) {
        db.withTransaction {
            val database = db.openHelper.writableDatabase
            database.execSQL(
                "DELETE FROM epg_programs WHERE playlistId = ? AND generation != ?",
                arrayOf(playlistId, activeGeneration),
            )
        }
    }

    /**
     * Writes one chunk with a single multi-row INSERT OR REPLACE. Per-row
     * `executeInsert` calls spend most of a 1000-row batch crossing the SQLite
     * binding bridge; batching rows cuts that overhead while text values stay
     * bound parameters. Internal integers are inlined, and a chunk never uses
     * more than 800 parameters (8 nullable text columns at most per row).
     */
    private fun insertChunk(
        database: SupportSQLiteDatabase,
        generation: Long,
        rows: List<EpgProgram>,
    ) {
        val args = ArrayList<Any?>(rows.size * 4)
        val sql = buildString(INSERT_PROGRAM_PREFIX.length + rows.size * 160) {
            append(INSERT_PROGRAM_PREFIX)
            rows.forEachIndexed { index, program ->
                if (index > 0) append(',')
                append('(')
                append(program.playlistId).append(',')
                append(generation).append(',')
                appendText(args, program.xmltvChannelId)
                append(',')
                appendText(args, program.title)
                append(',')
                appendText(args, program.subtitle)
                append(',')
                appendText(args, program.description)
                append(',')
                append(program.startUtc).append(',')
                append(program.endUtc).append(',')
                appendText(args, program.category)
                append(',')
                appendText(args, program.rating)
                append(',')
                appendText(args, program.episodeNumber)
                append(',')
                appendText(args, program.iconUrl)
                append(',')
                append(if (program.isNew) '1' else '0')
                append(')')
            }
        }
        database.execSQL(sql, args.toTypedArray())
    }

    private fun StringBuilder.appendText(args: MutableList<Any?>, value: String?) {
        if (value == null) {
            append("NULL")
        } else {
            append('?')
            args.add(value)
        }
    }

    private companion object {
        const val INSERT_CHUNK_ROWS = 100
        const val INSERT_PROGRAM_PREFIX =
            "INSERT OR REPLACE INTO epg_programs " +
                "(playlistId, generation, xmltvChannelId, title, subtitle, description, " +
                "startUtc, endUtc, category, rating, episodeNumber, iconUrl, isNew) VALUES "
    }
}
