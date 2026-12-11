package com.kennyb1201.kbstream.data.sync

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The per-(profile, key) bookkeeping that makes a realtime prefs apply ordered
 * and final (release blocker spec 2026-12-11, F5).
 *
 * Two numbers per key:
 *
 *  - **applied** - the newest payload stamp that reached this device's store.
 *    An event at or below it is a repeat (a replay, or an out-of-order older
 *    than the one already written) and is dropped instead of winning the race.
 *  - **deleted** - when the key's cloud row was explicitly DELETED. A UPSERT
 *    older than that deletion cannot resurrect it.
 *
 * Device-wide, in the sync store, so a restart forgets neither: the point of the
 * deletion stamp is that a replay AFTER a restart is still recognised.
 */
internal object PrefsApplyStamps {

    private const val PREFS = "kbstream_sync_apply_stamps"

    private const val APPLIED_PREFIX = "applied:"
    private const val DELETED_PREFIX = "deleted:"

    private fun prefs(context: Context) = Prefs.file(context, PREFS)

    private fun key(prefix: String, scope: String, prefKey: String): String =
        "$prefix$scope|$prefKey"

    /** The newest stamp applied for [scope]/[prefKey], or 0. */
    fun applied(context: Context, scope: String, prefKey: String): Long =
        prefs(context).getLong(key(APPLIED_PREFIX, scope, prefKey), 0L)

    /** The deletion stamp for [scope]/[prefKey], or 0 when it was never deleted. */
    fun deleted(context: Context, scope: String, prefKey: String): Long =
        prefs(context).getLong(key(DELETED_PREFIX, scope, prefKey), 0L)

    /** Records [stamp] as the newest applied one; never moves backwards. */
    fun recordApplied(context: Context, scope: String, prefKey: String, stamp: Long?) {
        if (stamp == null || stamp <= 0L) return
        val current = applied(context, scope, prefKey)
        if (stamp <= current) return
        prefs(context).edit().putLong(key(APPLIED_PREFIX, scope, prefKey), stamp).apply()
    }

    /**
     * Records that the key's row was deleted at [stamp].
     *
     * The applied stamp is cleared at the same moment: the next legitimate write
     * is a NEW row with a newer stamp, and leaving the old number behind would
     * make that write look stale.
     */
    fun recordDeleted(context: Context, scope: String, prefKey: String, stamp: Long) {
        prefs(context).edit()
            .putLong(key(DELETED_PREFIX, scope, prefKey), stamp)
            .remove(key(APPLIED_PREFIX, scope, prefKey))
            .apply()
    }

    /** The scope word a prefs key belongs to, matching [ProfileStorage]. */
    fun scopeOf(profileId: String?): String = profileId ?: "global"
}
