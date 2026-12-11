package com.kennyb1201.kbstream.data.library

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * The small facts a pinned rail needs to survive a restart (spec 2026-12-10,
 * F1/F6).
 *
 * Three things live here, all per app profile:
 *
 *  - the prune guard's state per source (the last accepted list count and when a
 *    collapse was first seen), so the "believe it only on a second read" rule
 *    still works when the two reads are two launches;
 *  - the last prune and the last sync adoption, as one bounded line each, so a
 *    paste taken AFTER the loss still names what took the rail;
 *  - the removal keys a stamped sync adoption is holding, so one stale or pruned
 *    sibling blob cannot cascade on the first pull (see the sync applier).
 *
 * Deliberately not the pins blob itself (see [LibraryHomeRails]): this is
 * bookkeeping ABOUT the pins, and a corrupt line here must never make the pins
 * unreadable.
 */
object PinnedRailStateStore {

    private const val PREFS = "kbstream_pinned_rail_state"

    /** One source's guard state: the last good list count and the collapse stamp. */
    private const val KEY_GUARD_PREFIX = "guard:"

    /** The last prune line, kept so a paste after the fact can still name it. */
    private const val KEY_LAST_RECONCILE = "last_reconcile"

    /** The last stamped sync adoption that removed or held a pin. */
    private const val KEY_LAST_SYNC = "last_sync"

    /** How many pins the last prune removed, for the summary line. */
    private const val KEY_PRUNED_LAST = "pruned_last"

    /** One removal this device is holding for a confirming second pull. */
    private const val KEY_PENDING_SYNC_PREFIX = "pending_sync:"

    /** A line longer than this is a bug in the caller, not a useful report. */
    const val MAX_EVENT_CHARS = 480

    /** How many removal keys one adoption may hold. */
    const val MAX_PENDING = 50

    /** Every source's guard state, keyed by source name. */
    fun guardStates(context: Context, profileId: String? = null): Map<String, PinnedRailGuardState> {
        val prefs = prefs(context, profileId)
        val out = mutableMapOf<String, PinnedRailGuardState>()
        prefs.all.forEach { (key, raw) ->
            if (!key.startsWith(KEY_GUARD_PREFIX)) return@forEach
            val value = (raw as? String) ?: return@forEach
            val parts = value.split(',')
            // Two parts is a state written before the ratchet existed (spec
            // 2026-12-11, F4); it reads as "nothing being confirmed", which is
            // the safe default.
            if (parts.size < 2 || parts.size > 3) return@forEach
            val count = parts[0].toIntOrNull() ?: return@forEach
            val seenAt = parts[1].toLongOrNull() ?: return@forEach
            val pending = parts.getOrNull(2)?.toIntOrNull() ?: 0
            val source = key.removePrefix(KEY_GUARD_PREFIX)
            out[source] = PinnedRailGuardState(source, count, seenAt, pending)
        }
        return out
    }

    /** Stores [states]; an untouched state writes nothing. */
    fun putGuardStates(
        context: Context,
        states: Collection<PinnedRailGuardState>,
        profileId: String? = null
    ) {
        if (states.isEmpty()) return
        val editor = prefs(context, profileId).edit()
        states.forEach { state ->
            editor.putString(
                KEY_GUARD_PREFIX + state.source,
                "${state.lastGoodCount},${state.collapseSeenAtMs},${state.pendingLowerCount}"
            )
        }
        editor.apply()
    }

    fun lastReconcile(context: Context): String? =
        prefs(context, null).getString(KEY_LAST_RECONCILE, null)

    fun recordReconcile(context: Context, line: String, pruned: Int = 0) {
        val editor = prefs(context, null).edit()
            .putString(KEY_LAST_RECONCILE, line.take(MAX_EVENT_CHARS))
        if (pruned > 0) editor.putInt(KEY_PRUNED_LAST, pruned)
        editor.apply()
    }

    /** Pins the last prune removed; 0 when nothing has been pruned this profile. */
    fun lastPrunedCount(context: Context): Int =
        prefs(context, null).getInt(KEY_PRUNED_LAST, 0)

    fun lastSync(context: Context, profileId: String? = null): String? =
        prefs(context, profileId).getString(KEY_LAST_SYNC, null)

    fun recordSync(context: Context, line: String, profileId: String? = null) {
        prefs(context, profileId).edit()
            .putString(KEY_LAST_SYNC, line.take(MAX_EVENT_CHARS))
            .apply()
    }

    /** The pin keys a stamped adoption removed once and is holding (F5). */
    fun pendingSyncRemovals(context: Context, profileId: String? = null): Set<String> {
        val prefs = prefs(context, profileId)
        return prefs.all.keys
            .filter { it.startsWith(KEY_PENDING_SYNC_PREFIX) }
            .mapTo(mutableSetOf()) { it.removePrefix(KEY_PENDING_SYNC_PREFIX) }
    }

    /**
     * Stores the held removal keys, replacing the set.
     *
     * Bounded at [MAX_PENDING], and a set beyond that is truncated rather than
     * refused: a device holding fifty removals is already telling the viewer
     * something, and refusing the write would leave the old keys behind.
     */
    fun putPendingSyncRemovals(
        context: Context,
        keys: Set<String>,
        profileId: String? = null
    ) {
        val prefs = prefs(context, profileId)
        val editor = prefs.edit()
        prefs.all.keys
            .filter { it.startsWith(KEY_PENDING_SYNC_PREFIX) }
            .forEach { editor.remove(it) }
        keys.take(MAX_PENDING).forEach { key ->
            editor.putBoolean(KEY_PENDING_SYNC_PREFIX + key, true)
        }
        editor.apply()
    }

    private fun prefs(context: Context, profileId: String?) = Prefs.file(
        context,
        if (profileId == null) {
            ProfileStorage.prefsName(context, PREFS)
        } else {
            ProfileStorage.prefsName(profileId, PREFS)
        }
    )
}
