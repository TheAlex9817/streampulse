package com.iptvplayer.core.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountHealthTest {

    private val now = 1_800_000_000L
    private val day = 86_400L

    private fun state(
        status: String? = "Active",
        expiresInDays: Long? = null,
        trial: Boolean = false,
    ) = AccountHealth.state(
        AccountSnapshot(
            status = status,
            expiresAtEpochSeconds = expiresInDays?.let { now + it * day },
            trial = trial,
        ),
        nowEpochSeconds = now,
    )

    @Test
    fun `an active account is active`() {
        assertEquals(AccountState.Active, state(expiresInDays = 30))
    }

    @Test
    fun `the last week warns`() {
        assertEquals(AccountState.ExpiringSoon, state(expiresInDays = 3))
    }

    @Test
    fun `a past expiry is expired even if the status says active`() {
        assertEquals(AccountState.Expired, state(expiresInDays = -1))
        assertEquals(AccountState.Expired, state(status = "Expired"))
    }

    @Test
    fun `suspended statuses win over dates`() {
        assertEquals(AccountState.Suspended, state(status = "Banned", expiresInDays = 30))
        assertEquals(AccountState.Suspended, state(status = "Suspended"))
    }

    @Test
    fun `trials keep their own state and warn before they end`() {
        assertEquals(AccountState.Trial, state(expiresInDays = 30, trial = true))
        assertEquals(AccountState.TrialExpiring, state(expiresInDays = 2, trial = true))
    }

    @Test
    fun `a silent panel is unknown`() {
        assertEquals(
            AccountState.Unknown,
            AccountHealth.state(AccountSnapshot(status = null), nowEpochSeconds = now),
        )
    }

    @Test
    fun `connections only show when the provider declares a limit`() {
        assertEquals("1/2", AccountHealth.connections(active = 1, max = 2))
        assertEquals("0/3", AccountHealth.connections(active = null, max = 3))
        assertNull(AccountHealth.connections(active = 1, max = null))
        assertNull(AccountHealth.connections(active = 1, max = 0))
    }

    @Test
    fun `failure hints name the account problem`() {
        assertEquals(
            "The provider says this account has expired. Renew it to keep watching.",
            AccountHealth.failureHint(AccountState.Expired, connections = null, daysLeft = null, exhausted = false),
        )
        assertEquals(
            "All 2/2 connections are in use. Close another player or device and retry.",
            AccountHealth.failureHint(AccountState.Active, connections = "2/2", daysLeft = null, exhausted = true),
        )
        assertNull(AccountHealth.failureHint(AccountState.Active, "1/2", null, exhausted = false))
    }

    @Test
    fun `days left is whole days and never negative`() {
        assertEquals(3L, AccountHealth.daysLeft(now + 3 * day + 3600, now))
        assertEquals(0L, AccountHealth.daysLeft(now - 10, now))
        assertNull(AccountHealth.daysLeft(null, now))
    }

    @Test
    fun `an exhausted account is detected`() {
        assertTrue(AccountHealth.exhausted(active = 2, max = 2))
        assertFalse(AccountHealth.exhausted(active = 1, max = 2))
        assertFalse(AccountHealth.exhausted(active = null, max = 2))
    }
}
