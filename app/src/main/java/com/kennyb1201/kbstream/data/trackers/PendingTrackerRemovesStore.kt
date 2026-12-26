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
    private val lastGood = ConcurrentHashMap<String, Store>()

    @Serializable
    private data class Store(
        val pending: List<PendingTrackerRemove> = emptyList(),
        val abandoned: List<PendingTrackerRemove> = emptyList()
    )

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
            "${entry.leg} ${if (entry.isReadd) "readd" else "remove"} parked for " +
                "${entry.title ?: entry.showId} s=${entry.season} eps=${entry.episodes.size} " +
                "whole=${entry.isWholeTitle}; ${updated.size} pending"
        )
        return true
    }

    /** Drops one parked remove, on the leg's own confirmation. */
    @Synchronized
    fun removeEntry(context: Context, entry: PendingTrackerRemove): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val kept = current.pending.filterNot {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        if (kept.size == current.pending.size) return false
        write(app, current.copy(pending = kept))
        return true
    }

    /** Records a failed attempt against [entry]. */
    @Synchronized
    fun markAttempt(
        context: Context,
        entry: PendingTrackerRemove,
        nowMs: Long,
        message: String?,
        detail: String? = null
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerRemoveRules.afterFailure(entry, nowMs, message, detail)
        val kept = current.pending.filterNot {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        if (next == null) {
            val abandonedEntry = entry.copy(
                attempts = entry.attempts + 1,
                lastAttemptAt = nowMs,
                lastError = message,
                lastOutcome = TrackerRemoveOutcome.FAILED.label,
                lastDetail = detail ?: message
            )
            write(
                app,
                current.copy(
                    pending = kept,
                    abandoned = (current.abandoned + abandonedEntry).takeLast(MAX_DIAGNOSTIC_ENTRIES)
                )
            )
        } else {
            write(app, current.copy(pending = kept + next))
        }
    }

    /** Records a leg's "cannot map this show yet": no attempt spent. */
    @Synchronized
    fun markUnresolved(
        context: Context,
        entry: PendingTrackerRemove,
        nowMs: Long,
        detail: String? = null
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerRemoveRules.afterUnresolved(entry, nowMs, detail)
        val kept = current.pending.filterNot {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        write(app, current.copy(pending = kept + next))
    }

    /** Holds [entry] until [untilMs] - a leg that is not configured/refused now. */
    @Synchronized
    fun holdUntil(
        context: Context,
        entry: PendingTrackerRemove,
        untilMs: Long,
        outcome: TrackerRemoveOutcome = TrackerRemoveOutcome.NOT_CONFIGURED,
        detail: String? = null
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerRemoveRules.heldUntil(entry, untilMs, outcome, detail)
        val kept = current.pending.filterNot {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        write(app, current.copy(pending = kept + next))
    }

    /**
     * Clears a not-configured/refused hold when a fresh door opens (for example
     * after reconnecting with scope), so the next drain pass can land the entry
     * without waiting out the hour. Other profiles and failed backoffs are
     * untouched.
     */
    @Synchronized
    fun clearTransientHolds(context: Context, profileId: String? = null) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val updated = current.pending.map { entry ->
            val transient = entry.lastOutcome == TrackerRemoveOutcome.NOT_CONFIGURED.label ||
                entry.lastOutcome == TrackerRemoveOutcome.REFUSED.label
            val sameProfile = profileId == null || entry.profileId == profileId
            if (transient && sameProfile && entry.holdUntil > 0L) {
                entry.copy(holdUntil = 0L)
            } else {
                entry
            }
        }
        if (updated != current.pending) write(app, current.copy(pending = updated))
    }

    /** Records a non-landed outcome without changing the retry schedule. */
    @Synchronized
    fun recordOutcome(
        context: Context,
        entry: PendingTrackerRemove,
        outcome: TrackerRemoveOutcome,
        detail: String? = null
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val found = current.pending.any {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        if (!found) return
        val updated = current.pending.map { stored ->
            if (stored.targetKey == entry.targetKey && stored.profileId == entry.profileId) {
                stored.copy(lastOutcome = outcome.label, lastDetail = detail ?: stored.lastDetail)
            } else {
                stored
            }
        }
        write(app, current.copy(pending = updated))
    }

    /**
     * Gives up on an entry that spent its attempt cap. The explicit-unmark stamp
     * is retained by the caller; this keeps a bounded diagnostics record so the
     * give-up is never silent.
     */
    @Synchronized
    fun giveUp(context: Context, entry: PendingTrackerRemove, nowMs: Long, detail: String? = null) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val kept = current.pending.filterNot {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        val abandonedEntry = entry.copy(
            lastAttemptAt = nowMs,
            lastOutcome = TrackerRemoveOutcome.FAILED.label,
            lastDetail = detail ?: entry.lastDetail
        )
        write(
            app,
            current.copy(
                pending = kept,
                abandoned = (current.abandoned + abandonedEntry).takeLast(MAX_DIAGNOSTIC_ENTRIES)
            )
        )
    }

    /**
     * The episodes of one show whose remove is still owed, as season/episode
     * pairs.
     *
     * This is what a Detail page subtracts from the merged watched set: while a
     * remove is parked, the leg that has not accepted it yet must not paint a
     * tick the viewer has just cleared.
     */
    fun pendingEpisodes(context: Context, showKeys: Collection<String>): Set<Pair<Int, Int>> =
        buildSet {
            entries(context).forEach { entry ->
                if (!PendingTrackerRemoveRules.matchesShow(entry, showKeys)) return@forEach
                if (entry.season <= 0) return@forEach
                entry.episodes.forEach { episode -> add(entry.season to episode) }
            }
        }

    /** True when a whole-title remove for one of [showKeys] is still owed. */
    fun hasWholeTitlePending(context: Context, showKeys: Collection<String>): Boolean =
        entries(context).any { entry ->
            PendingTrackerRemoveRules.masksWholeTitle(entry, showKeys)
        }

    /** True when any remove or re-add for one of [showKeys] is still owed. */
    fun hasPendingForShow(context: Context, showKeys: Collection<String>): Boolean =
        entries(context).any { entry ->
            entry.allShowIds.any { id -> id in showKeys }
        }

    /** True when [season]/[episode] is covered by a parked remove. */
    fun masksEpisode(
        context: Context,
        showKeys: Collection<String>,
        season: Int,
        episode: Int
    ): Boolean =
        entries(context).any { entry ->
            PendingTrackerRemoveRules.masksEpisode(entry, showKeys, season, episode)
        }

    /** The first parked episode of a show, as the CW seed it was unmarked from. */
    fun firstPendingEpisode(context: Context, showKeys: Collection<String>): Pair<Int, Int>? =
        entries(context)
            .filter { entry ->
                !entry.isReadd &&
                    PendingTrackerRemoveRules.matchesShow(entry, showKeys) &&
                    entry.season > 0
            }
            .flatMap { entry -> entry.episodes.map { episode -> entry.season to episode } }
            .minWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })

    /**
     * A newer explicit mark supersedes parked removes for those episodes:
     * episode entries lose the marked episodes (and disappear when empty), and
     * a whole-title remove is dropped because it would delete the new mark too.
     */
    @Synchronized
    fun clearCoveredEpisodes(
        context: Context,
        showKeys: Collection<String>,
        season: Int,
        episodes: Collection<Int>
    ) {
        val app = context.applicationContext
        val marked = episodes.toSet()
        if (marked.isEmpty()) return
        val current = readOrNull(app) ?: return
        val updated = current.pending.mapNotNull { entry ->
            if (entry.isReadd || !PendingTrackerRemoveRules.matchesShow(entry, showKeys)) return@mapNotNull entry
            if (entry.isWholeTitle) return@mapNotNull null
            if (entry.season != season) return@mapNotNull entry
            val kept = entry.episodes.filterNot { it in marked }
            if (kept.isEmpty()) null else entry.copy(episodes = kept)
        }
        if (updated != current.pending) write(app, current.copy(pending = updated))
    }

    /** Drops every parked entry for a show after an explicit whole-title mark. */
    @Synchronized
    fun clearForShow(context: Context, showKeys: Collection<String>) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val updated = current.pending.filterNot { entry ->
            entry.isReadd && entry.allShowIds.any { id -> id in showKeys }
        }.filterNot { entry ->
            !entry.isReadd && PendingTrackerRemoveRules.matchesShow(entry, showKeys)
        }
        if (updated != current.pending) write(app, current.copy(pending = updated))
    }

    /**
     * The COPY DIAGNOSTICS lines for owed tracker work (headline + capped
     * entries). Ids and counts only, never titles.
     */
    fun statusLines(context: Context, nowMs: Long = System.currentTimeMillis()): List<String> {
        val all = entries(context)
        fun count(leg: TrackerRemoveLeg): Int = all.count { it.legOrNull == leg }
        val oldest = all.minOfOrNull { it.enqueuedAt }?.let { at ->
            if (at <= 0L) "unknown" else ageLabel((nowMs - at).coerceAtLeast(0L))
        } ?: "none"
        val lines = ArrayList<String>()
        lines += "tracker-removes: parked=${all.size} simkl=${count(TrackerRemoveLeg.SIMKL)} " +
            "mdblist=${count(TrackerRemoveLeg.MDBLIST)} trakt=${count(TrackerRemoveLeg.TRAKT)} " +
            "bingecat=${count(TrackerRemoveLeg.BINGECAT)} oldest=$oldest"
        all.sortedBy { it.enqueuedAt }.take(MAX_DIAGNOSTIC_ENTRIES).forEach { entry ->
            lines += removeLine("tracker-remove", entry, nowMs, includeNext = true)
        }
        val expired = read(context).abandoned
        if (expired.isNotEmpty()) {
            lines += "tracker-removes-gaveup: count=${expired.size}"
            expired.takeLast(MAX_DIAGNOSTIC_ENTRIES).forEach { entry ->
                lines += removeLine("tracker-remove-gaveup", entry, nowMs, includeNext = false)
            }
        }
        return lines
    }

    private fun removeLine(
        prefix: String,
        entry: PendingTrackerRemove,
        nowMs: Long,
        includeNext: Boolean
    ): String {
        val target = when {
            entry.isReadd -> "readd:s${entry.season}:${entry.episodes.take(12)}"
            entry.isWholeTitle -> "whole:${entry.mediaType.ifBlank { "?" }}"
            else -> "s${entry.season}:${entry.episodes.take(12)}"
        }
        val error = entry.lastError?.takeIf { it.isNotBlank() }?.let { " err=$it" }.orEmpty()
        val outcome = entry.lastOutcome?.takeIf { it.isNotBlank() }
            ?.let { " outcome=$it" }.orEmpty()
        val detail = entry.lastDetail?.takeIf { it.isNotBlank() }
            ?.let { " detail=$it" }.orEmpty()
        val next = if (includeNext) {
            " next=${ageLabel((PendingTrackerRemoveRules.dueAt(entry) - nowMs).coerceAtLeast(0L))}"
        } else {
            " stamp=retained"
        }
        return "$prefix: leg=${entry.leg} show=${entry.showId} target=$target " +
            "attempts=${entry.attempts}$next$outcome$detail$error"
    }

    private fun ageLabel(ms: Long): String = when {
        ms < 60_000L -> "${ms / 1000L}s"
        ms < 3_600_000L -> "${ms / 60_000L}m"
        ms < 86_400_000L -> "${ms / 3_600_000L}h"
        else -> "${ms / 86_400_000L}d"
    }

    private const val MAX_DIAGNOSTIC_ENTRIES = 8

    /** The blob for a READ, falling back to the last copy that parsed. */
    private fun read(context: Context): Store =
        readOrNull(context) ?: lastGood[cacheKey(context)] ?: Store()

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
        lastGood[cacheKey(context)] = parsed
        return parsed
    }

    private fun write(context: Context, store: Store) {
        prefs(context).edit()
            .putString(KEY_QUEUE, json.encodeToString(Store.serializer(), store))
            .apply()
        lastGood[cacheKey(context)] = store
    }

    private fun cacheKey(context: Context): String =
        ProfileStorage.prefsName(context, PREFS_BASE)

    private fun prefs(context: Context) =
        Prefs.file(context.applicationContext, ProfileStorage.prefsName(context.applicationContext, PREFS_BASE))
}
