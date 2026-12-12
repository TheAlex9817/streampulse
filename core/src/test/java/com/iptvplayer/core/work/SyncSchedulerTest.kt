package com.iptvplayer.core.work

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncSchedulerTest {

    @Test
    fun `a broken stored interval cannot crash the scheduler`() {
        // WorkManager rejects a zero or negative period when the work is enqueued.
        assertEquals(1L, refreshPeriodHours(0))
        assertEquals(1L, refreshPeriodHours(-5))
    }

    @Test
    fun `a sane interval is left alone and an absurd one is capped`() {
        assertEquals(6L, refreshPeriodHours(6))
        assertEquals(168L, refreshPeriodHours(10_000))
    }
}
