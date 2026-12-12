package com.iptvplayer.core.data.importer

import org.junit.Assert.assertEquals
import org.junit.Test

class CatchupWindowTest {

    @Test
    fun `a flag without a duration is no archive`() {
        // Panels that answer tv_archive=1 and tv_archive_duration=0 exist; the app
        // used to advertise one day of archive that was not there.
        assertEquals(0, catchupDaysOf(supportsArchive = true, archiveDays = 0))
        assertEquals(0, catchupDaysOf(supportsArchive = true, archiveDays = -3))
    }

    @Test
    fun `a real archive keeps its duration`() {
        assertEquals(7, catchupDaysOf(supportsArchive = true, archiveDays = 7))
    }

    @Test
    fun `no flag is no archive, whatever the duration says`() {
        assertEquals(0, catchupDaysOf(supportsArchive = false, archiveDays = 7))
    }
}
