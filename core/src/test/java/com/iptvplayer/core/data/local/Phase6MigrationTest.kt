package com.iptvplayer.core.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase 6 schema v29: the generation pointer, staging index and stable provider
 * order must upgrade an existing v28 database without losing the guide or
 * changing channel order.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase6MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private fun indexNames(db: androidx.sqlite.db.SupportSQLiteDatabase, table: String): Set<String> =
        db.query("PRAGMA index_list(`$table`)").use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(1))
            }
        }

    @Test
    fun `28 to 29 keeps the guide active and backfills provider order`() {
        helper.createDatabase(DB_NAME, 28).use { db ->
            db.execSQL(
                """
                INSERT INTO playlists
                    (id, name, type, url, enabled, autoRefresh, createdAt,
                     liveCount, movieCount, seriesCount, epgProgramCount)
                VALUES (7, 'p', 'M3U', 'http://host/list.m3u', 1, 1, 0, 1, 0, 0, 1)
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO streams
                    (id, playlistId, kind, uid, name, streamUrl, sortIndex)
                VALUES (3, 7, 'LIVE', 'one', 'One', 'http://host/1.ts', 42)
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO epg_programs
                    (playlistId, xmltvChannelId, title, startUtc, endUtc, isNew)
                VALUES (7, 'ch1', 'Old Guide', 0, 1000, 0)
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO epg_staging
                    (playlistId, xmltvChannelId, title, startUtc, endUtc, isNew)
                VALUES (7, 'ch1', 'Staged', 0, 1000, 0)
                """.trimIndent(),
            )
        }

        helper.runMigrationsAndValidate(DB_NAME, 29, true, AppDatabase.MIGRATION_28_29).use { db ->
            db.query("SELECT generation FROM epg_programs WHERE playlistId = 7").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
            }
            db.query(
                "SELECT generation FROM epg_active_generation WHERE playlistId = 7",
            ).use { cursor ->
                assertTrue("the pointer row must exist after migration", cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
            }
            db.query("SELECT providerOrder FROM streams WHERE id = 3").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(42L, cursor.getLong(0))
            }
            assertTrue(
                indexNames(db, "epg_staging").contains("index_epg_staging_playlistId"),
            )
            val epgIndices = indexNames(db, "epg_programs")
            assertTrue(
                epgIndices.contains(
                    "index_epg_programs_playlistId_generation_xmltvChannelId_startUtc",
                ),
            )
            assertTrue(
                epgIndices.contains(
                    "index_epg_programs_playlistId_generation_startUtc_endUtc",
                ),
            )
            val streamIndices = indexNames(db, "streams")
            assertTrue(streamIndices.contains("index_streams_playlistId_kind_providerOrder"))
        }
    }

    private companion object {
        const val DB_NAME = "phase6-migration"
    }
}
