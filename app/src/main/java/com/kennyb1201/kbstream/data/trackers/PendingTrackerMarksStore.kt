package com.kennyb1201.kbstream.data.trackers

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Durable storage for Batch H6 whole-title mark delivery, per profile.
 *
 * Same shape and corrupt-blob discipline as PendingTrackerRemovesStore: a blob
 * that will not parse serves the last copy that did, and a read-modify-write
 * refuses rather than overwriting the queue with emptiness.
 */
object PendingTrackerMarksStore {

    private const val TAG = "TRACKER_MARK_QUEUE"
    private const val PREFS_BASE = "kbstream_tracker_mark_queue"
    private const val KEY_QUEUE = "tracker_mark_queue_v1"
    private const val MAX_DIAGNOSTIC_ENTRIES = 8

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lastGood = ConcurrentHashMap<String, Store>()

    @Serializable
    private data class Store(
        val pending: List<PendingTrackerMark> = emptyList(),
        val abandoned: List<PendingTrackerMark> = emptyList()
    )

    fun entries(context: Context): List<PendingTrackerMark> = read(context).pending

    fun depth(context: Context): Int = entries(context).size

    @Synchronized
    fun enqueue(context: Context, entry: PendingTrackerMark): Boolean {
        val app = context.applicationContext
        if (entry.legOrNull == null) return false
        if (entry.parentId.isBlank()) return false
        val current = readOrNull(app) ?: return false
        val updated = PendingTrackerMarkRules.coalesce(current.pending, entry)
        write(app, current.copy(pending = updated))
        Log.i(
            TAG,
            "${entry.leg} mark parked for ${entry.title ?: entry.parentId} " +
                "type=${entry.mediaType}; ${updated.size} pending"
        )
        return true
    }

    @Synchronized
    fun removeEntry(context: Context, entry: PendingTrackerMark): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val kept = current.pending.filterNot {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        if (kept.size == current.pending.size) return false
        write(app, current.copy(pending = kept))
        return true
    }

    @Synchronized
    fun markAttempt(
        context: Context,
        entry: PendingTrackerMark,
        nowMs: Long,
        message: String?,
        detail: String? = null
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerMarkRules.afterFailure(entry, nowMs, message, detail)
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

    @Synchronized
    fun holdUntil(
        context: Context,
        entry: PendingTrackerMark,
        untilMs: Long,
        outcome: TrackerRemoveOutcome = TrackerRemoveOutcome.NOT_CONFIGURED,
        detail: String? = null
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val next = PendingTrackerMarkRules.heldUntil(entry, untilMs, outcome, detail)
        val kept = current.pending.filterNot {
            it.targetKey == entry.targetKey && it.profileId == entry.profileId
        }
        write(app, current.copy(pending = kept + next))
    }

    @Synchronized
    fun recordOutcome(
        context: Context,
        entry: PendingTrackerMark,
        outcome: TrackerRemoveOutcome,
        detail: String? = null
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val updated = current.pending.map { stored ->
            if (stored.targetKey == entry.targetKey && stored.profileId == entry.profileId) {
                stored.copy(lastOutcome = outcome.label, lastDetail = detail ?: stored.lastDetail)
            } else {
                stored
            }
        }
        write(app, current.copy(pending = updated))
    }

    @Synchronized
    fun giveUp(context: Context, entry: PendingTrackerMark, nowMs: Long, detail: String? = null) {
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
     * Drops every parked mark for one of [showKeys] after an explicit unmark.
     * A late mark drain must never resurrect the state the viewer just cleared.
     */
    @Synchronized
    fun clearForShow(context: Context, showKeys: Collection<String>, profileId: String? = null) {
        val wanted = showKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (wanted.isEmpty()) return
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val updated = current.pending.filterNot { entry ->
            entry.allIds.any { id -> id in wanted } &&
                (profileId == null || entry.profileId == profileId)
        }
        if (updated.size != current.pending.size) write(app, current.copy(pending = updated))
    }

    @Synchronized
    fun clearTransientHolds(context: Context, profileId: String) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        var changed = false
        val updated = current.pending.map { entry ->
            val transient = entry.holdUntil > 0L &&
                (entry.lastOutcome == TrackerRemoveOutcome.NOT_CONFIGURED.label ||
                    entry.lastOutcome == TrackerRemoveOutcome.REFUSED.label)
            if (entry.profileId == profileId && transient) {
                changed = true
                entry.copy(holdUntil = 0L)
            } else {
                entry
            }
        }
        if (changed) write(app, current.copy(pending = updated))
    }

    fun statusLines(context: Context, nowMs: Long = System.currentTimeMillis()): List<String> {
        val all = entries(context)
        fun count(leg: TrackerMarkLeg): Int = all.count { it.legOrNull == leg }
        val oldest = all.minOfOrNull { it.enqueuedAt }?.let { at ->
            if (at <= 0L) "unknown" else ageLabel((nowMs - at).coerceAtLeast(0L))
        } ?: "none"
        val lines = ArrayList<String>()
        lines += "tracker-marks: parked=${all.size} simkl=${count(TrackerMarkLeg.SIMKL)} " +
            "mdblist=${count(TrackerMarkLeg.MDBLIST)} trakt=${count(TrackerMarkLeg.TRAKT)} " +
            "bingecat=${count(TrackerMarkLeg.BINGECAT)} anilist=${count(TrackerMarkLeg.ANILIST)} " +
            "kitsu=${count(TrackerMarkLeg.KITSU)} mal=${count(TrackerMarkLeg.MAL)} oldest=$oldest"
        all.sortedBy { it.enqueuedAt }.take(MAX_DIAGNOSTIC_ENTRIES).forEach { entry ->
            val outcome = entry.lastOutcome?.takeIf { it.isNotBlank() }?.let { " outcome=$it" }.orEmpty()
            val detail = entry.lastDetail?.takeIf { it.isNotBlank() }?.let { " detail=$it" }.orEmpty()
            lines += "tracker-mark: leg=${entry.leg} show=${entry.parentId} " +
                "type=${entry.mediaType.ifBlank { "?" }} attempts=${entry.attempts}$outcome$detail"
        }
        val expired = read(context).abandoned
        if (expired.isNotEmpty()) {
            lines += "tracker-marks-gaveup: count=${expired.size}"
            expired.takeLast(MAX_DIAGNOSTIC_ENTRIES).forEach { entry ->
                lines += "tracker-mark-gaveup: leg=${entry.leg} show=${entry.parentId} " +
                    "outcome=${entry.lastOutcome ?: TrackerRemoveOutcome.FAILED.label}"
            }
        }
        return lines
    }

    private fun ageLabel(ms: Long): String = when {
        ms < 60_000L -> "${ms / 1000L}s"
        ms < 3_600_000L -> "${ms / 60_000L}m"
        ms < 86_400_000L -> "${ms / 3_600_000L}h"
        else -> "${ms / 86_400_000L}d"
    }

    private fun read(context: Context): Store =
        readOrNull(context) ?: lastGood[cacheKey(context)] ?: Store()

    private fun readOrNull(context: Context): Store? {
        val raw = prefs(context).getString(KEY_QUEUE, null)
        if (raw == null) return Store()
        val parsed = runCatching { json.decodeFromString(Store.serializer(), raw) }.getOrNull()
        if (parsed == null) {
            Log.w(TAG, "mark queue blob will not parse; serving the last good copy")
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
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
        )
}
