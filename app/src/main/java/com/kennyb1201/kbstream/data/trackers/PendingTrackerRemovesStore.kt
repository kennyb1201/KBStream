package com.kennyb1201.kbstream.data.trackers

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * The durable removes an unmark still owes: `tracker_remove_queue_v1`, per
 * profile, on disk.
 *
 * Layer 2 of the CW unmark spec (docs/cw_unmark_layers.md): each leg was called
 * inside a `runCatching` that only logged, so a failed remove lived nowhere and
 * the tracker's copy of the cleared episodes came back - the 0.9.888 paste
 * still ticks them (`bingecat=5(cached) … unresolved=1`) after a fresh unmark
 * of E03-E05.
 *
 * The entry is written BEFORE the request goes out and dropped only when the
 * leg says it landed, so a failure, a killed process or an unresolved selector
 * leaves a parked entry rather than nothing. The shape and the backoff live in
 * [PendingTrackerRemoveRules], which has no Android in it.
 *
 * Storage is the completion queues' shape - a JSON blob in a profile-namespaced
 * SharedPreferences file - with the same corrupt-blob discipline: a blob that
 * will not parse serves the last copy that did, and a read-modify-write refuses
 * rather than writing that emptiness back.
 */
object PendingTrackerRemovesStore {

    private const val TAG = "TRACKER_REMOVE_QUEUE"

    private const val PREFS_BASE = "kbstream_tracker_remove_queue"

    /** The one blob this build reads and writes. */
    private const val KEY_QUEUE = "tracker_remove_queue_v1"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** The last queue that parsed, per profile store. */
    private val lastGood = ConcurrentHashMap<String, List<PendingTrackerRemove>>()

    @Serializable
    private data class Store(val pending: List<PendingTrackerRemove> = emptyList())

    /** Every parked remove, oldest first. */
    fun entries(context: Context): List<PendingTrackerRemove> = read(context).pending

    /** How many removes are waiting. */
    fun depth(context: Context): Int = entries(context).size

    /**
     * Parks [entry] before its request is sent, collapsing a duplicate of the
     * same request.
     *
     * False when the write was refused: a leg this build does not know, or a
     * blob that will not parse (writing over it would lose the queue).
     */
    @Synchronized
    fun enqueue(context: Context, entry: PendingTrackerRemove): Boolean {
        val app = context.applicationContext
        if (entry.legOrNull == null) return false
        if (entry.showId.isBlank()) return false
        val current = readOrNull(app) ?: return false
        val updated = PendingTrackerRemoveRules.coalesce(current.pending, entry)
        write(app, current.copy(pending = updated))
        Log.i(
            TAG,
            "${entry.leg} remove parked for ${entry.title ?: entry.showId} " +
                "s=${entry.season} eps=${entry.episodes.size}; ${updated.size} pending"
        )
        return true
    }

    /** Drops one parked remove, on the leg's own confirmation. */
    @Synchronized
    fun removeEntry(context: Context, entry: PendingTrackerRemove): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val kept = current.pending.filterNot { it.targetKey == entry.targetKey }
        if (kept.size == current.pending.size) return false
        write(app, current.copy(pending = kept))
        return true
    }

    /** Records a failed attempt against [entry]. */
    @Synchronized
    fun markAttempt(context: Context, entry: PendingTrackerRemove, nowMs: Long, message: String?) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerRemoveRules.afterFailure(entry, nowMs, message)
        val kept = current.pending.filterNot { it.targetKey == entry.targetKey }
        write(app, current.copy(pending = if (next == null) kept else kept + next))
    }

    /** Records a leg's "cannot map this show yet": no attempt spent. */
    @Synchronized
    fun markUnresolved(context: Context, entry: PendingTrackerRemove, nowMs: Long) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerRemoveRules.afterUnresolved(entry, nowMs)
        val kept = current.pending.filterNot { it.targetKey == entry.targetKey }
        write(app, current.copy(pending = kept + next))
    }

    /** Holds [entry] until [untilMs] - a leg that is not configured right now. */
    @Synchronized
    fun holdUntil(context: Context, entry: PendingTrackerRemove, untilMs: Long) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerRemoveRules.heldUntil(entry, untilMs)
        val kept = current.pending.filterNot { it.targetKey == entry.targetKey }
        write(app, current.copy(pending = kept + next))
    }

    /**
     * The episodes of one show whose remove is still owed, as season/episode
     * pairs.
     *
     * This is what a Detail page subtracts from the merged watched set: while a
     * remove is parked, the leg that has not accepted it yet must not paint a
     * tick the viewer has just cleared.
     */
    fun pendingEpisodes(context: Context, showKeys: Collection<String>): Set<Pair<Int, Int>> {
        if (showKeys.isEmpty()) return emptySet()
        val wanted = showKeys.mapNotNull { key -> key.trim().takeIf { it.isNotEmpty() } }.toSet()
        if (wanted.isEmpty()) return emptySet()
        return buildSet {
            entries(context).forEach { entry ->
                if (entry.showId !in wanted) return@forEach
                if (entry.season <= 0) return@forEach
                entry.episodes.forEach { episode -> add(entry.season to episode) }
            }
        }
    }

    /** The first parked episode of a show, as the CW seed it was unmarked from. */
    fun firstPendingEpisode(context: Context, showKeys: Collection<String>): Pair<Int, Int>? {
        if (showKeys.isEmpty()) return null
        val wanted = showKeys.mapNotNull { key -> key.trim().takeIf { it.isNotEmpty() } }.toSet()
        if (wanted.isEmpty()) return null
        return entries(context)
            .filter { entry -> entry.showId in wanted && entry.season > 0 }
            .flatMap { entry -> entry.episodes.map { episode -> entry.season to episode } }
            .minWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
    }

    /** The blob for a READ, falling back to the last copy that parsed. */
    private fun read(context: Context): Store =
        readOrNull(context) ?: Store(pending = lastGood[cacheKey(context)].orEmpty())

    private fun readOrNull(context: Context): Store? {
        val raw = prefs(context).getString(KEY_QUEUE, null)
        if (raw == null) return Store()
        val parsed = runCatching {
            json.decodeFromString(Store.serializer(), raw)
        }.getOrNull()
        if (parsed == null) {
            Log.w(TAG, "queue blob will not parse; serving the last good copy")
            return null
        }
        lastGood[cacheKey(context)] = parsed.pending
        return parsed
    }

    private fun write(context: Context, store: Store) {
        prefs(context).edit()
            .putString(KEY_QUEUE, json.encodeToString(Store.serializer(), store))
            .apply()
        lastGood[cacheKey(context)] = store.pending
    }

    private fun cacheKey(context: Context): String =
        ProfileStorage.prefsName(context, PREFS_BASE)

    private fun prefs(context: Context) =
        Prefs.file(context.applicationContext, ProfileStorage.prefsName(context.applicationContext, PREFS_BASE))
}
