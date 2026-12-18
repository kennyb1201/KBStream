package com.kennyb1201.kbstream.data.library

import android.content.Context

/**
 * When a launch reconcile may skip, and when a source may answer from this
 * process's own read instead of the network (spec 2026-12-11, F5).
 *
 * The 6898 paste says the pass spent `work=4841ms` reading three sources one
 * after another, and `pruned=no` - four point eight seconds that changed
 * nothing. Two facts were missing: a source that had ALREADY answered this
 * process (the Library's refresh, a pinned rail's read) was asked again, and a
 * pins set that had not moved since the last clean pass was re-checked anyway.
 *
 * The rules are pure so the decide-skip and decide-cache questions can be
 * pinned by a unit test, and so the guards they sit beside (the collapse guard,
 * the second-read rule, absent-is-not-empty) are visibly untouched: a cached
 * answer is still an ANSWER, and a source with no answer still prunes nothing.
 */

/**
 * How long an in-process answer stands as this process's answer.
 *
 * Ten minutes: long enough that a launch, the Library's first refresh and a
 * pinned rail's read share one network pass, short enough that a list deleted
 * while the viewer is on another screen is re-checked before the session ends.
 */
const val RAIL_RECONCILE_TTL_MS = 10L * 60L * 1000L

/** The pins' identity as one string: order included, because order is a pin set. */
fun railPinsSignature(pins: List<LibraryHomeRailPin>): String =
    pins.joinToString(",") { it.key }

/**
 * Whether the launch pass can be skipped whole.
 *
 * All four must hold: the pins are the set the last clean pass checked, that
 * pass finished without pruning, no sync adoption has landed since (an adopted
 * pin set is new evidence), and the pass is inside [ttlMs]. Anything else runs
 * the pass, because a reconcile is cheap compared with missing a deletion - the
 * skip only exists for the case where nothing could have changed.
 */
fun shouldSkipRailReconcile(
    pinsKey: String,
    lastCleanKey: String?,
    lastCleanAtMs: Long,
    adoptedAtMs: Long,
    nowMs: Long,
    ttlMs: Long = RAIL_RECONCILE_TTL_MS
): Boolean {
    if (lastCleanKey == null || lastCleanKey != pinsKey) return false
    if (lastCleanAtMs <= 0L) return false
    if (adoptedAtMs > lastCleanAtMs) return false
    val age = nowMs - lastCleanAtMs
    return age >= 0L && age < ttlMs
}

/**
 * How a source may answer: `hit` from this process's own read inside the TTL,
 * or `net` (a fresh read). This is the word the `reconcile src=` line prints.
 */
fun railSourceMode(
    cachedAtMs: Long?,
    nowMs: Long,
    ttlMs: Long = RAIL_RECONCILE_TTL_MS
): String {
    if (cachedAtMs == null || cachedAtMs <= 0L) return "net"
    val age = nowMs - cachedAtMs
    return if (age >= 0L && age < ttlMs) "hit" else "net"
}

/**
 * The one answer per source this process has, and the pins set the last clean
 * pass checked.
 *
 * A single object rather than per-caller state because the answer belongs to
 * the process, not to the ViewModel that happened to read it: the Library's
 * refresh and the launch pass must see the same Trakt lists, or the second one
 * pays for the first one's question again.
 *
 * Thread-safe and deliberately bounded by the six source names a pin can name.
 */
object RailReconcileCache {

    private val lock = Any()

    /** source name -> (answered at, live rows). */
    private val live = HashMap<String, Pair<Long, List<LibraryHomeRailLiveList>>>()

    private var cleanKey: String? = null
    private var cleanAtMs = 0L
    private var adoptedAtMs = 0L

    /** This process's answer for [source], or null when it is absent or stale. */
    fun cached(source: String, nowMs: Long): List<LibraryHomeRailLiveList>? =
        synchronized(lock) {
            val entry = live[source] ?: return null
            if (railSourceMode(entry.first, nowMs) == "hit") entry.second else null
        }

    /** Files this pass's answer for [source]. */
    fun put(source: String, rows: List<LibraryHomeRailLiveList>, nowMs: Long) {
        synchronized(lock) { live[source] = nowMs to rows }
    }

    /** Whether [pinsKey] can skip the pass (see [shouldSkipRailReconcile]). */
    fun shouldSkip(pinsKey: String, nowMs: Long): Boolean = synchronized(lock) {
        shouldSkipRailReconcile(pinsKey, cleanKey, cleanAtMs, adoptedAtMs, nowMs)
    }

    /**
     * F1 (spec 2026-12-18): the clean signature + timestamp survive process
     * death, so a second cold launch inside the 10 min TTL skips reconcile.
     * Any pin/source change changes [pinsKey] and invalidates immediately.
     */
    fun shouldSkip(context: Context, pinsKey: String, nowMs: Long): Boolean {
        if (shouldSkip(pinsKey, nowMs)) return true
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = prefs.getString(KEY_CLEAN_SIG, null) ?: return false
        val at = prefs.getLong(KEY_CLEAN_AT, 0L)
        return shouldSkipRailReconcile(pinsKey, key, at, adoptedAtMs, nowMs)
    }

    fun markClean(context: Context, pinsKey: String, nowMs: Long) {
        markClean(pinsKey, nowMs)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CLEAN_SIG, pinsKey)
            .putLong(KEY_CLEAN_AT, nowMs)
            .apply()
    }

    /**
     * Records a pass that finished with nothing to do.
     *
     * Only a pass that PRUNED NOTHING may call this: a pruned set is a change,
     * and the next launch has to re-read rather than trust it.
     */
    fun markClean(pinsKey: String, nowMs: Long) {
        synchronized(lock) {
            cleanKey = pinsKey
            cleanAtMs = nowMs
        }
    }

    /** A sync adoption landed: the pin set is new evidence, so no skip. */
    fun noteAdoption(nowMs: Long) {
        synchronized(lock) {
            adoptedAtMs = nowMs
            cleanKey = null
        }
    }

    /** Test hook. */
    fun resetForTest() {
        synchronized(lock) {
            live.clear()
            cleanKey = null
            cleanAtMs = 0L
            adoptedAtMs = 0L
        }
    }

    private const val PREFS = "rail_reconcile_cache"
    private const val KEY_CLEAN_SIG = "clean_sig"
    private const val KEY_CLEAN_AT = "clean_at"
}
