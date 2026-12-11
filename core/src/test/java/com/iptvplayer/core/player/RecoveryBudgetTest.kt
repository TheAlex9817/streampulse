package com.iptvplayer.core.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How many automatic recoveries a source gets before the viewer is told. */
class RecoveryBudgetTest {

    @Test
    fun `two recoveries are allowed, the third is not`() {
        val budget = RecoveryBudget(maxAttempts = 2)
        assertTrue(budget.canRecover())
        budget.recordRecovery()
        assertTrue(budget.canRecover())
        budget.recordRecovery()
        assertFalse(budget.canRecover())
    }

    @Test
    fun `ten seconds of continuous playing refills the budget`() {
        val budget = RecoveryBudget(maxAttempts = 2, healthyMs = 10_000L)
        budget.recordRecovery()
        budget.recordRecovery()
        assertFalse(budget.canRecover())

        budget.onTick(nowMs = 1_000L, playing = true, buffering = false)
        budget.onTick(nowMs = 6_000L, playing = true, buffering = false)
        assertFalse("not healthy long enough yet", budget.canRecover())
        budget.onTick(nowMs = 11_000L, playing = true, buffering = false)
        assertTrue(budget.canRecover())
    }

    @Test
    fun `a stream that keeps buffering never earns a reset`() {
        val budget = RecoveryBudget(maxAttempts = 1, healthyMs = 10_000L)
        budget.recordRecovery()
        repeat(20) { step ->
            val now = step * 2_000L
            budget.onTick(now, playing = true, buffering = step % 2 == 0)
        }
        assertFalse(budget.canRecover())
    }

    @Test
    fun `a new source starts with a full budget`() {
        val budget = RecoveryBudget(maxAttempts = 1)
        budget.recordRecovery()
        assertFalse(budget.canRecover())
        budget.reset()
        assertTrue(budget.canRecover())
    }
}
