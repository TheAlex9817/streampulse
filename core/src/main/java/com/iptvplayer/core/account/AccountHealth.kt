package com.iptvplayer.core.account

/**
 * What the provider thinks of this account, in the terms a viewer understands.
 *
 * IPTV providers sell streams by connection count and refuse in a dozen
 * different ways, so the app turns the last snapshot into one state and one
 * sentence instead of letting the viewer guess between "expired", "blocked"
 * and "another device is watching".
 */
enum class AccountState {
    Unknown,
    Trial,
    TrialExpiring,
    Active,
    ExpiringSoon,
    Expired,
    Suspended,
}

/** The fields of the Xtream account the app keeps; null means the panel was silent. */
data class AccountSnapshot(
    val status: String? = null,
    val expiresAtEpochSeconds: Long? = null,
    val maxConnections: Int? = null,
    val activeConnections: Int? = null,
    val trial: Boolean = false,
) {
    val hasData: Boolean
        get() = status != null || expiresAtEpochSeconds != null || maxConnections != null
}

object AccountHealth {

    /** How close to the end the account has to be for the UI to warn. */
    const val EXPIRING_WINDOW_SECONDS = 7L * 24 * 60 * 60

    private val suspendedWords = listOf("banned", "suspended", "disabled", "inactive", "blocked")
    private val expiredWords = listOf("expired")

    fun state(snapshot: AccountSnapshot, nowEpochSeconds: Long): AccountState {
        val status = snapshot.status?.trim()?.lowercase()
        if (status != null && suspendedWords.any { status.contains(it) }) return AccountState.Suspended
        if (status != null && expiredWords.any { status.contains(it) }) return AccountState.Expired

        val expires = snapshot.expiresAtEpochSeconds
        if (expires != null && expires > 0 && expires <= nowEpochSeconds) return AccountState.Expired
        val expiringSoon = expires != null && expires > nowEpochSeconds &&
            expires - nowEpochSeconds <= EXPIRING_WINDOW_SECONDS

        return when {
            snapshot.trial && expiringSoon -> AccountState.TrialExpiring
            snapshot.trial -> AccountState.Trial
            expiringSoon -> AccountState.ExpiringSoon
            expires != null || status != null -> AccountState.Active
            else -> AccountState.Unknown
        }
    }

    /** "1/2" while the provider reports connections; null when it says nothing. */
    fun connections(active: Int?, max: Int?): String? {
        if (max == null || max <= 0) return null
        val used = active?.coerceAtLeast(0)
        return if (used == null) "0/$max" else "$used/$max"
    }

    /** Whole days until the expiry, or null when the panel did not send one. */
    fun daysLeft(expiresAtEpochSeconds: Long?, nowEpochSeconds: Long): Long? {
        val expires = expiresAtEpochSeconds ?: return null
        if (expires <= 0) return null
        return ((expires - nowEpochSeconds) / 86_400L).coerceAtLeast(0)
    }

    /**
     * The sentence the player shows under a failure, from the account state.
     * Null when the panel said nothing useful, so the raw error stays alone.
     */
    fun failureHint(
        state: AccountState,
        connections: String?,
        daysLeft: Long?,
        exhausted: Boolean,
    ): String? = when (state) {
        AccountState.Expired -> "The provider says this account has expired. Renew it to keep watching."
        AccountState.Suspended -> "The provider suspended this account. Contact them to restore it."
        AccountState.TrialExpiring -> "The trial ends in $daysLeft day(s)."
        AccountState.ExpiringSoon -> "The account expires in $daysLeft day(s)."
        AccountState.Trial, AccountState.Active ->
            if (exhausted) {
                "All $connections connections are in use. Close another player or device and retry."
            } else {
                null
            }
        AccountState.Unknown -> null
    }

    /** True when the whole account cannot play another stream right now. */
    fun exhausted(active: Int?, max: Int?): Boolean =
        active != null && max != null && max > 0 && active >= max
}
