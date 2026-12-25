package com.kennyb1201.kbstream.data.simkl

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.security.SecureTokenStore
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * The daily budget's persisted count (spec 2026-12-01, F1.4).
 *
 * Its own app-private prefs file, not the read-park file: the count is written
 * every [SimklDailyBudget.PERSIST_EVERY] requests and the park is written once
 * per 429, so sharing a file would make the park's single `apply()` compete with
 * a write every few requests for no benefit.
 *
 * One row per Simkl ACCOUNT, not per process or profile: the quota is the
 * account's, and two profiles can hold two different accounts. The account key
 * is the account name Simkl reported (it is already shown in Settings and
 * published in the sync payload), falling back to the active profile id when the
 * name was never stored - never a token, an id or an email.
 *
 * Written with `apply()`: nothing waits on the value, and the next read is the
 * next process's.
 */
internal fun installSimklDailyBudget(context: Context) {
    val app = context.applicationContext
    val prefs = Prefs.file(app, SIMKL_BUDGET_PREFS)
    SimklDailyBudget.install(
        store = SimklBudgetPrefsStore(prefs),
        accountKey = { simklBudgetAccountKey(app) }
    )
}

/** The app-private file the day's count lives in. */
internal const val SIMKL_BUDGET_PREFS = "kbstream_simkl_daily_budget"

/**
 * The account the budget is scoped to.
 *
 * Read from the same encrypted, profile-scoped `simkl_auth` store the repository
 * uses, because that is where Simkl's account name lands after a connect. Two
 * profiles signed into the same Simkl account share the key (the quota is
 * shared); two profiles with different accounts do not. `default` only before
 * the first connect, when there is no spend to attribute anyway.
 */
internal fun simklBudgetAccountKey(context: Context): String = runCatching {
    val auth = SecureTokenStore.prefs(
        context,
        ProfileStorage.prefsName(context, "simkl_auth"),
        legacyPlaintext = true
    )
    // Budget by stable credential/account identity, never the display name:
    // two accounts with one name must not share, and a rename must not split.
    val token = auth.getString("access_token", null)?.takeIf { it.isNotBlank() }
    if (token != null) {
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray())
            .take(8)
            .joinToString("") { byte -> "%02x".format(byte) }
    } else {
        ProfileStorage.activeProfileId(context) ?: "default"
    }
}.getOrDefault("default")

/** [SimklBudgetStore] over one prefs file, one row per account. */
internal class SimklBudgetPrefsStore(
    private val prefs: SharedPreferences
) : SimklBudgetStore {

    override fun load(account: String): SimklBudgetRecord? {
        val day = prefs.getString(key(KEY_DAY, account), null)?.takeIf { it.isNotBlank() }
            ?: return null
        return SimklBudgetRecord(
            day = day,
            spent = prefs.getInt(key(KEY_SPENT, account), 0).coerceAtLeast(0),
            envelope = prefs.getInt(
                key(KEY_ENVELOPE, account),
                SimklDailyBudget.ENVELOPE_REQUESTS
            ),
            observedResetMs = prefs.getLong(key(KEY_RESET, account), 0L),
            hadDailyQuota429 = prefs.getBoolean(key(KEY_HAD_DAILY, account), false),
            legs = decodeSimklLegRequests(prefs.getString(key(KEY_LEGS, account), null)),
            // The server's own figures (2026-12-06). A record written before
            // they existed reads as "unknown", which is what the gate expects.
            serverLimit = prefs.getInt(key(KEY_SERVER_LIMIT, account), 0)
                .coerceAtLeast(0),
            serverRemaining = prefs.getInt(key(KEY_SERVER_REMAINING, account), -1),
            serverAtMs = prefs.getLong(key(KEY_SERVER_AT, account), 0L)
        )
    }

    override fun save(account: String, record: SimklBudgetRecord) {
        prefs.edit()
            .putString(key(KEY_DAY, account), record.day)
            .putInt(key(KEY_SPENT, account), record.spent)
            .putInt(key(KEY_ENVELOPE, account), record.envelope)
            .putLong(key(KEY_RESET, account), record.observedResetMs)
            .putBoolean(key(KEY_HAD_DAILY, account), record.hadDailyQuota429)
            .putString(key(KEY_LEGS, account), encodeSimklLegRequests(record.legs))
            .putInt(key(KEY_SERVER_LIMIT, account), record.serverLimit)
            .putInt(key(KEY_SERVER_REMAINING, account), record.serverRemaining)
            .putLong(key(KEY_SERVER_AT, account), record.serverAtMs)
            .apply()
    }

    override fun loadShared(account: String): SimklSharedSpend? {
        val day = prefs.getString(key(KEY_SHARED_DAY, account), null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val hash = prefs.getString(key(KEY_SHARED_HASH, account), null).orEmpty()
        return SimklSharedSpend(
            day = day,
            spent = prefs.getInt(key(KEY_SHARED_SPENT, account), 0).coerceAtLeast(0),
            accountHash = hash
        )
    }

    override fun saveShared(account: String, spend: SimklSharedSpend) {
        prefs.edit()
            .putString(key(KEY_SHARED_DAY, account), spend.day)
            .putInt(key(KEY_SHARED_SPENT, account), spend.spent)
            .putString(key(KEY_SHARED_HASH, account), spend.accountHash)
            .apply()
    }

    private fun key(base: String, account: String) = "$base:$account"

    private companion object {
        const val KEY_DAY = "day"
        const val KEY_SPENT = "spent"
        const val KEY_ENVELOPE = "envelope"
        const val KEY_RESET = "reset_ms"
        const val KEY_HAD_DAILY = "had_daily_429"

        /** The day's per-leg counts, [encodeSimklLegRequests]'s string. */
        const val KEY_LEGS = "legs"

        /** `X-RateLimit-Limit` / `-Remaining` as last read, and when. */
        const val KEY_SERVER_LIMIT = "server_limit"
        const val KEY_SERVER_REMAINING = "server_remaining"
        const val KEY_SERVER_AT = "server_remaining_at"
        const val KEY_SHARED_DAY = "shared_day"
        const val KEY_SHARED_SPENT = "shared_spent"
        const val KEY_SHARED_HASH = "shared_hash"
    }
}
