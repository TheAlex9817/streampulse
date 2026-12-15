package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.StreamKind

/**
 * Applies one fetched playlist to the catalogue in a single write transaction.
 *
 * The connection is pinned by the caller's `withTransaction`: the temp table
 * lives on that connection, is loaded from the spool file, diffed against
 * `streams` in SQLite 3.18-safe SQL, and dropped before the transaction ends.
 *
 * Only provider-owned columns are written. User columns (`hidden`,
 * `customName`, `manualNumber`, `tag`, offsets, languages, logo override,
 * decoder flag, subtitle URI, TV home flag) are never part of the UPDATE/INSERT,
 * so a refresh cannot overwrite them even when the provider changes a row.
 *
 * Existing rows keep their stored `sortIndex` and `providerOrder`, so inserting
 * a channel at the top of the provider list only inserts the new row instead of
 * rewriting every later row's order. New rows get a gap around their existing
 * neighbours (stored positions use sparse strides); a rare exhausted gap
 * renumbers the kind once.
 */
internal class PlaylistStaging(private val db: AppDatabase) {

    /** Must be called inside `db.withTransaction`. */
    suspend fun apply(playlist: Playlist, fetch: ImportFetchResult): ImportResult {
        val spool = fetch.spool ?: return notModified(playlist, fetch.epgUrls)
        val database = db.openHelper.writableDatabase
        val playlistId = playlist.id
        val categories = Array(StreamKind.values().size) { ArrayList<StagedCategory>(16) }
        val counts = IntArray(StreamKind.values().size)

        database.execSQL("DROP TABLE IF EXISTS temp.import_staging")
        database.execSQL(CREATE_STAGING)
        try {
            val insert = database.compileStatement(INSERT_STAGING)
            try {
                ImportSpoolReader(spool.file).use { reader ->
                    reader.read(
                        onCategory = { category ->
                            categories[category.kind.ordinal] += category
                        },
                        onDraft = { staged ->
                            bindStaging(insert, playlistId, staged)
                            // Duplicate uids inside a kind are ignored, keeping
                            // the first occurrence just like the old seen-set.
                            insert.executeInsert()
                        },
                    )
                }
            } finally {
                insert.close()
            }

            database.query(
                "SELECT kind, COUNT(*) FROM import_staging WHERE playlistId = ? GROUP BY kind",
                arrayOf<Any?>(playlistId),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    counts[StreamKind.valueOf(cursor.getString(0)).ordinal] = cursor.getInt(1)
                }
            }

            applyEpgOverrides(playlistId)

            var live = 0
            var movies = 0
            var series = 0
            for (kind in StreamKind.values()) {
                when (fetch.modes[kind] ?: ImportKindMode.SKIP) {
                    ImportKindMode.REPLACE -> {
                        applyKindReplace(playlistId, kind, categories[kind.ordinal])
                        when (kind) {
                            StreamKind.LIVE -> live = counts[kind.ordinal]
                            StreamKind.MOVIE -> movies = counts[kind.ordinal]
                            StreamKind.SERIES -> series = counts[kind.ordinal]
                        }
                    }

                    ImportKindMode.CLEAR -> {
                        database.execSQL(
                            "DELETE FROM streams WHERE playlistId = ? AND kind = ?",
                            arrayOf<Any?>(playlistId, kind.name),
                        )
                        db.catalogDao().deleteEmptyCategories(playlistId)
                    }

                    ImportKindMode.SKIP -> Unit
                }
            }

            // Validators and the account snapshot commit or roll back with the
            // catalogue rows, exactly as they did inside the old transaction.
            fetch.validators?.let { meta ->
                db.playlistDao().updateValidators(playlistId, meta.etag, meta.lastModified)
            }
            fetch.account?.let { account ->
                db.playlistDao().setAccountSnapshot(
                    id = playlistId,
                    status = account.status,
                    expiresAt = account.expiresAtEpochSeconds,
                    maxConnections = account.maxConnections,
                    activeConnections = account.activeConnections,
                    trial = account.isTrialAccount,
                    checkedAt = fetch.accountCheckedAt,
                )
            }
            return ImportResult(
                live = live,
                movies = movies,
                series = series,
                epgUrls = fetch.epgUrls,
            )
        } finally {
            try {
                database.execSQL("DROP TABLE IF EXISTS temp.import_staging")
            } catch (_: Exception) {
                // The transaction rollback drops the temp table with everything else.
            }
        }
    }

    private fun bindStaging(
        statement: androidx.sqlite.db.SupportSQLiteStatement,
        playlistId: Long,
        staged: StagedDraft,
    ) {
        val draft = staged.draft
        statement.clearBindings()
        statement.bindLong(1, playlistId)
        statement.bindString(2, staged.kind.name)
        statement.bindString(3, draft.uid)
        statement.bindStagingNullable(4, draft.remoteId)
        statement.bindString(5, draft.name)
        statement.bindString(6, draft.url)
        statement.bindStagingNullable(7, draft.logoUrl)
        statement.bindStagingNullable(8, draft.epgKey)
        statement.bindStagingNullable(9, draft.tvgName)
        if (draft.channelNumber == null) statement.bindNull(10) else statement.bindLong(10, draft.channelNumber.toLong())
        statement.bindLong(11, staged.sortIndex.toLong())
        statement.bindStagingNullable(12, draft.catchupSource)
        statement.bindLong(13, draft.catchupDays.toLong())
        statement.bindStagingNullable(14, draft.catchupType)
        statement.bindLong(15, if (draft.isRadio) 1 else 0)
        statement.bindStagingNullable(16, draft.categoryRemoteId)
        statement.bindStagingNullable(17, draft.categoryName)
        statement.bindLong(18, staged.sortIndex.toLong())
        statement.bindLong(19, staged.sortIndex.toLong())
    }

    private fun applyEpgOverrides(playlistId: Long) {
        val hasOverrides = db.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM epg_overrides WHERE playlistId = ?", arrayOf<Any?>(playlistId))
            .use { cursor -> cursor.moveToFirst() && cursor.getInt(0) > 0 }
        if (!hasOverrides) return
        db.openHelper.writableDatabase.execSQL(EPG_OVERRIDES_SQL, arrayOf<Any?>(playlistId))
    }

    private suspend fun applyKindReplace(
        playlistId: Long,
        kind: StreamKind,
        stagedCategories: List<StagedCategory>,
    ) {
        val database = db.openHelper.writableDatabase
        resolveCategories(playlistId, kind, stagedCategories, database)
        resolveCategories(playlistId, kind, stagedCategories, database)
        val args = arrayOf<Any?>(playlistId, kind.name)
        database.execSQL(DELETE_MISSING_SQL, args)
        database.execSQL(UPDATE_CHANGED_SQL, args)
        assignInsertSortIndexes(playlistId, kind, database)
        database.execSQL(INSERT_MISSING_SQL, args)
        db.catalogDao().deleteEmptyCategories(playlistId)
    }

    /**
     * Gives rows missing from `streams` a `sortIndex` relative to the existing
     * rows around them in provider order. Existing rows are never touched unless
     * the gap around an insertion is exhausted (or legacy dense positions make
     * room impossible), in which case the whole kind is renumbered once.
     */
    private fun assignInsertSortIndexes(
        playlistId: Long,
        kind: StreamKind,
        database: androidx.sqlite.db.SupportSQLiteDatabase,
    ) {
        val args = arrayOf<Any?>(playlistId, kind.name)
        val hasExisting = database.query(
            "SELECT EXISTS(SELECT 1 FROM streams WHERE playlistId = ? AND kind = ?)",
            args,
        ).use { cursor -> cursor.moveToFirst() && cursor.getInt(0) != 0 }
        if (!hasExisting) {
            // First import of a kind: lay down sparse positions so later
            // insertions between two rows have room without a renumber.
            database.execSQL(INITIAL_STAGING_SORT_SQL, args)
            return
        }
        val hasMissing = database.query(
            """
            SELECT EXISTS(
                SELECT 1 FROM import_staging s
                WHERE s.playlistId = ? AND s.kind = ?
                  AND NOT EXISTS (
                    SELECT 1 FROM streams e
                    WHERE e.playlistId = s.playlistId
                      AND e.kind = s.kind AND e.uid = s.uid
                  )
            )
            """.trimIndent(),
            args,
        ).use { cursor -> cursor.moveToFirst() && cursor.getInt(0) != 0 }
        if (!hasMissing) return

        val assignments = ArrayList<Pair<String, Int>>()
        val leading = ArrayList<String>()
        var previousStored: Int? = null
        var gapMissing = 0
        var conflict = false
        database.query(ORDERED_STAGED_SQL, args).use { cursor ->
            while (cursor.moveToNext()) {
                val uid = cursor.getString(0)
                val stored = if (cursor.isNull(1)) null else cursor.getInt(1)
                if (stored == null) {
                    val previous = previousStored
                    if (previous == null) {
                        leading += uid
                    } else {
                        val target = previous.toLong() + gapMissing + 1
                        if (target > Int.MAX_VALUE) {
                            conflict = true
                        } else {
                            assignments += uid to target.toInt()
                            gapMissing++
                        }
                    }
                } else {
                    val previous = previousStored
                    if (previous == null) {
                        if (leading.isNotEmpty()) {
                            val start = stored.toLong() - leading.size
                            if (start < Int.MIN_VALUE) {
                                conflict = true
                            } else {
                                leading.forEachIndexed { index, leadingUid ->
                                    assignments += leadingUid to (start + index).toInt()
                                }
                            }
                            leading.clear()
                        }
                    } else if (gapMissing > 0) {
                        val lastAssigned = previous.toLong() + gapMissing
                        if (lastAssigned >= stored.toLong()) conflict = true
                    }
                    previousStored = stored
                    gapMissing = 0
                }
            }
        }

        if (conflict) {
            database.execSQL(RENUMBER_KIND_SQL, args)
            database.execSQL(INITIAL_STAGING_SORT_SQL, args)
            return
        }
        if (assignments.isEmpty()) return
        val update = database.compileStatement(UPDATE_STAGING_SORT_SQL)
        try {
            for ((uid, target) in assignments) {
                update.clearBindings()
                update.bindLong(1, target.toLong())
                update.bindLong(2, target.toLong())
                update.bindLong(3, playlistId)
                update.bindString(4, kind.name)
                update.bindString(5, uid)
                update.executeUpdateDelete()
            }
        } finally {
            update.close()
        }
    }

    private suspend fun resolveCategories(
        playlistId: Long,
        kind: StreamKind,
        stagedCategories: List<StagedCategory>,
        database: androidx.sqlite.db.SupportSQLiteDatabase,
    ) {
        val catalog = db.catalogDao()
        val idByRemote = HashMap<String, Long>()
        val idByName = HashMap<String, Long>()
        var categoryOrder = 0
        for (staged in stagedCategories) {
            val existing = catalog.findCategory(playlistId, kind, staged.name)
            val id = existing?.id ?: catalog.insertCategory(
                Category(
                    playlistId = playlistId,
                    remoteId = staged.remoteId,
                    name = staged.name,
                    kind = kind,
                    sortIndex = categoryOrder++,
                ),
            )
            staged.remoteId?.let { idByRemote[it] = id }
            idByName[staged.name] = id
        }

        for ((remoteId, id) in idByRemote) {
            database.execSQL(
                """
                UPDATE import_staging SET categoryId = ?
                WHERE playlistId = ? AND kind = ? AND categoryRemoteId = ?
                """.trimIndent(),
                arrayOf<Any?>(id, playlistId, kind.name, remoteId),
            )
        }

        val names = ArrayList<String>()
        database.query(
            """
            SELECT categoryName FROM import_staging
            WHERE playlistId = ? AND kind = ?
              AND categoryRemoteId IS NULL AND categoryName IS NOT NULL
            GROUP BY categoryName
            ORDER BY MIN(rowid)
            """.trimIndent(),
            arrayOf<Any?>(playlistId, kind.name),
        ).use { cursor ->
            while (cursor.moveToNext()) names += cursor.getString(0)
        }
        for (name in names) {
            val id = idByName[name] ?: run {
                val existing = catalog.findCategory(playlistId, kind, name)
                val resolved = existing?.id ?: catalog.insertCategory(
                    Category(
                        playlistId = playlistId,
                        name = name,
                        kind = kind,
                        sortIndex = categoryOrder++,
                    ),
                )
                idByName[name] = resolved
                resolved
            }
            database.execSQL(
                """
                UPDATE import_staging SET categoryId = ?
                WHERE playlistId = ? AND kind = ?
                  AND categoryRemoteId IS NULL AND categoryName = ?
                """.trimIndent(),
                arrayOf<Any?>(id, playlistId, kind.name, name),
            )
        }
    }

    private fun notModified(playlist: Playlist, epgUrls: List<String>) = ImportResult(
        live = playlist.liveCount,
        movies = playlist.movieCount,
        series = playlist.seriesCount,
        epgUrls = epgUrls,
        notModified = true,
    )

    private companion object {
        const val CREATE_STAGING = """
            CREATE TEMP TABLE import_staging (
                playlistId INTEGER NOT NULL,
                kind TEXT NOT NULL,
                uid TEXT NOT NULL,
                remoteId TEXT,
                name TEXT NOT NULL,
                url TEXT NOT NULL,
                logoUrl TEXT,
                epgKey TEXT,
                tvgName TEXT,
                channelNumber INTEGER,
                sortIndex INTEGER NOT NULL,
                catchupSource TEXT,
                catchupDays INTEGER NOT NULL,
                catchupType TEXT,
                isRadio INTEGER NOT NULL,
                categoryRemoteId TEXT,
                categoryName TEXT,
                categoryId INTEGER,
                ordinal INTEGER NOT NULL,
                providerOrder INTEGER NOT NULL,
                PRIMARY KEY (playlistId, kind, uid)
            )
        """

        const val INSERT_STAGING = """
            INSERT OR IGNORE INTO import_staging
                (playlistId, kind, uid, remoteId, name, url, logoUrl, epgKey,
                 tvgName, channelNumber, sortIndex, catchupSource, catchupDays,
                 catchupType, isRadio, categoryRemoteId, categoryName, ordinal,
                 providerOrder)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """

        const val ORDERED_STAGED_SQL = """
            SELECT s.uid, e.sortIndex
            FROM import_staging s
            LEFT JOIN streams e
              ON e.playlistId = s.playlistId
             AND e.kind = s.kind AND e.uid = s.uid
            WHERE s.playlistId = ? AND s.kind = ?
            ORDER BY s.rowid ASC
        """

        const val SORT_INDEX_STRIDE = 1024L

        const val INITIAL_STAGING_SORT_SQL = """
            UPDATE import_staging SET
                sortIndex = ordinal * $SORT_INDEX_STRIDE,
                providerOrder = ordinal * $SORT_INDEX_STRIDE
            WHERE playlistId = ? AND kind = ?
        """

        const val UPDATE_STAGING_SORT_SQL = """
            UPDATE import_staging SET sortIndex = ?, providerOrder = ?
            WHERE playlistId = ? AND kind = ? AND uid = ?
        """

        const val RENUMBER_KIND_SQL = """
            UPDATE streams SET
                sortIndex = (
                    SELECT s.ordinal * $SORT_INDEX_STRIDE FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                providerOrder = (
                    SELECT s.ordinal * $SORT_INDEX_STRIDE FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                )
            WHERE playlistId = ? AND kind = ?
              AND EXISTS (
                SELECT 1 FROM import_staging s
                WHERE s.playlistId = streams.playlistId
                  AND s.kind = streams.kind AND s.uid = streams.uid
              )
        """

        const val EPG_OVERRIDES_SQL = """
            UPDATE import_staging SET epgKey = (
                SELECT o.epgKey FROM epg_overrides o
                WHERE o.playlistId = import_staging.playlistId
                  AND o.uid = import_staging.uid
            )
            WHERE playlistId = ? AND EXISTS (
                SELECT 1 FROM epg_overrides o
                WHERE o.playlistId = import_staging.playlistId
                  AND o.uid = import_staging.uid
            )
        """

        const val DELETE_MISSING_SQL = """
            DELETE FROM streams
            WHERE playlistId = ? AND kind = ?
              AND NOT EXISTS (
                SELECT 1 FROM import_staging s
                WHERE s.playlistId = streams.playlistId
                  AND s.kind = streams.kind
                  AND s.uid = streams.uid
              )
        """

        const val UPDATE_CHANGED_SQL = """
            UPDATE streams SET
                categoryId = (
                    SELECT s.categoryId FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                remoteId = (
                    SELECT s.remoteId FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                name = (
                    SELECT s.name FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                streamUrl = (
                    SELECT s.url FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                logoUrl = (
                    SELECT s.logoUrl FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                epgKey = (
                    SELECT s.epgKey FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                tvgName = (
                    SELECT s.tvgName FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                channelNumber = (
                    SELECT s.channelNumber FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                catchupSource = (
                    SELECT s.catchupSource FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                catchupDays = (
                    SELECT s.catchupDays FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                catchupType = (
                    SELECT s.catchupType FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                ),
                isRadio = (
                    SELECT s.isRadio FROM import_staging s
                    WHERE s.playlistId = streams.playlistId
                      AND s.kind = streams.kind AND s.uid = streams.uid
                )
            WHERE playlistId = ? AND kind = ?
              AND EXISTS (
                SELECT 1 FROM import_staging s
                WHERE s.playlistId = streams.playlistId
                  AND s.kind = streams.kind AND s.uid = streams.uid
                  AND (
                    s.categoryId IS NOT streams.categoryId OR
                    s.remoteId IS NOT streams.remoteId OR
                    s.name IS NOT streams.name OR
                    s.url IS NOT streams.streamUrl OR
                    s.logoUrl IS NOT streams.logoUrl OR
                    s.epgKey IS NOT streams.epgKey OR
                    s.tvgName IS NOT streams.tvgName OR
                    s.channelNumber IS NOT streams.channelNumber OR
                    s.catchupSource IS NOT streams.catchupSource OR
                    s.catchupDays IS NOT streams.catchupDays OR
                    s.catchupType IS NOT streams.catchupType OR
                    s.isRadio IS NOT streams.isRadio
                  )
              )
        """

        const val INSERT_MISSING_SQL = """
            INSERT INTO streams (
                playlistId, categoryId, kind, uid, remoteId, name, streamUrl,
                logoUrl, epgKey, tvgName, channelNumber, sortIndex, catchupSource,
                catchupDays, hidden, customName, manualNumber, tag, epgOffsetMinutes,
                isRadio, showOnTvHome, audioLanguage, subtitleLanguage,
                customLogoPath, forceSoftwareDecoder, catchupType, subtitleUri,
                providerOrder
            )
            SELECT
                s.playlistId, s.categoryId, s.kind, s.uid, s.remoteId, s.name,
                s.url, s.logoUrl, s.epgKey, s.tvgName, s.channelNumber,
                s.sortIndex, s.catchupSource, s.catchupDays,
                0, NULL, NULL, NULL, 0,
                s.isRadio, 0, NULL, NULL,
                NULL, 0, s.catchupType, NULL,
                s.providerOrder
            FROM import_staging s
            WHERE s.playlistId = ? AND s.kind = ?
              AND NOT EXISTS (
                SELECT 1 FROM streams t
                WHERE t.playlistId = s.playlistId
                  AND t.kind = s.kind AND t.uid = s.uid
              )
        """
    }
}

private fun androidx.sqlite.db.SupportSQLiteStatement.bindStagingNullable(index: Int, value: String?) {
    if (value == null) bindNull(index) else bindString(index, value)
}
