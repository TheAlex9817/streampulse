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
 * The v26 -> v27 migration is the one that must not eat a guide.
 *
 * The helper builds a real v26 database from the exported schema, runs the
 * migration and validates the result against v27.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpgStagingMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    @Test
    fun `26 to 27 creates the staging table and validates the schema`() {
        helper.createDatabase(DB_NAME, 26).close()

        helper.runMigrationsAndValidate(DB_NAME, 27, true, AppDatabase.MIGRATION_26_27).use { db ->
            db.query("SELECT COUNT(*) FROM epg_staging").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    private companion object {
        const val DB_NAME = "epg-staging-migration"
    }
}
