package com.kennyb1201.kbstream.data.mdblist

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The durable MDBList completion queue: `mdblist_completion_queue_v1`, per profile.
 *
 * The Trakt queue's twin (spec 2026-11-29, audit G10), and the same reason: a
 * `/sync/watched` write answered `false` on a transport failure, a 5xx or a 429
 * park with nothing durable behind it, so the session that watched the episode
 * was the only retry.
 *
 * The drain goes through `MdbListClient.pushWatched*` with queueing switched off,
 * so the budget interceptor, the 429 park (`localPauseMs`) and the snapshot-write
 * bookkeeping all apply to a drained write exactly as to a live one - and a
 * parked key is waited out, never walked into.
 *
 * Storage and discipline are the Simkl queue's: a profile-namespaced
 * SharedPreferences JSON blob, a corrupt blob served from the last good copy, and
 * every read-modify-write refusing rather than persisting emptiness.
 */
object MdbListCompletionQueue {

    private const val TAG = "MDBLIST_COMPLETION_QUEUE"

    private const val PREFS_BASE = "kbstream_mdblist_completion_queue"

    /** The one blob this build reads and writes. */
    private const val KEY_QUEUE = "mdblist_completion_queue_v1"

    /** The same ceiling the other two queues use for an inline park wait. */
    private const val MAX_INLINE_WAIT_MS = 15L * 60_000L

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val lastGood = ConcurrentHashMap<String, List<MdbListCompletionEntry>>()

    private val drainMutex = Mutex()
    private val drainAgain = AtomicBoolean(false)
    private val wakeScheduled = AtomicBoolean(false)

    /** The newest drain failure, for COPY DIAGNOSTICS (F4). */
    @Serializable
    internal data class Failure(
        val at: Long = 0L,
        val message: String = "",
        val cause: String = ""
    )

    @Serializable
    internal data class Store(
        val pending: List<MdbListCompletionEntry> = emptyList(),
        val failure: Failure? = null
    )

    /** Every pending entry, oldest first. */
    fun entries(context: Context): List<MdbListCompletionEntry> = read(context).pending

    /** How many writes are waiting. Printed by the diagnostics line (F4). */
    fun depth(context: Context): Int = entries(context).size

    /** The newest drain failure, or null. */
    internal fun failure(context: Context): Failure? = read(context).failure

    /**
     * Queues [entry] for delivery, collapsing a duplicate of the same write.
     *
     * False when the write was refused: no usable id, a kind this build does not
     * know, or a stored blob this build cannot parse.
     */
    @Synchronized
    fun enqueue(context: Context, entry: MdbListCompletionEntry): Boolean {
        val app = context.applicationContext
        if (!entry.hasId) return false
        if (entry.kindOrNull == null) return false
        val current = readOrNull(app) ?: return false
        val owned = if (entry.accountKey.isNotBlank()) entry else entry.copy(
            accountKey = MdbListClient.keyTag(MdbListClient.apiKey(app))
        )
        val updated = MdbListCompletionQueueRules.coalesce(current.pending, owned)
        write(app, current.copy(pending = updated))
        Log.i(
            TAG,
            "${entry.kind} queued for ${entry.title ?: entry.imdbId} " +
                "(s=${entry.season} eps=${entry.episodes.size}); ${updated.size} pending"
        )
        return true
    }

    /** Drops one entry. True when it was there to drop. */
    @Synchronized
    fun removeEntry(context: Context, entry: MdbListCompletionEntry): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val kept = current.pending.filterNot { it.targetKey == entry.targetKey }
        if (kept.size == current.pending.size) return false
        write(app, current.copy(pending = kept))
        return true
    }

    /** Drops every queued write owned by [accountKey]; returns the count only. */
    @Synchronized
    fun dropForAccount(context: Context, accountKey: String): Int {
        if (accountKey.isBlank()) return 0
        val app = context.applicationContext
        val current = readOrNull(app) ?: return 0
        val (kept, dropped) = com.kennyb1201.kbstream.data.trackers.TrackerQueueAccountRules.dropAccount(
            current.pending,
            accountKey
        ) { it.accountKey }
        if (dropped > 0) write(app, current.copy(pending = kept))
        Log.i(TAG, com.kennyb1201.kbstream.data.trackers.TrackerQueueAccountRules.diagnostics("mdblist", dropped))
        return dropped
    }

    /**
     * Records a failed attempt. True when the entry may be retried; false when
     * the cap has been reached and the entry has been dropped instead.
     */
    @Synchronized
    fun markAttempt(
        context: Context,
        entry: MdbListCompletionEntry,
        atMs: Long,
        message: String?
    ): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val updated = MdbListCompletionQueueRules.afterFailure(entry, atMs, message)
        if (updated == null) {
            write(
                app,
                current.copy(
                    pending = current.pending.filterNot { it.targetKey == entry.targetKey },
                    failure = Failure(atMs, message.orEmpty(), message.orEmpty())
                )
            )
            return false
        }
        write(
            app,
            current.copy(
                pending = current.pending.map {
                    if (it.targetKey == entry.targetKey) updated else it
                }
            )
        )
        return true
    }

    /**
     * An UNMARK cancels the queued pushes it would undo (F3): a queued push that
     * landed after the unmark would resurrect a title the viewer just cleared.
     *
     * Matched on either id form, and only on the same title.
     */
    @Synchronized
    fun cancelQueuedPushes(
        context: Context,
        imdbId: String,
        tmdbId: Int?,
        kind: MdbListCompletionKind,
        season: Int = 0,
        episodes: List<Int> = emptyList()
    ): Int {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return 0
        val kept = current.pending.filterNot { entry ->
            sameTitle(entry, imdbId, tmdbId) &&
                MdbListCompletionQueueRules.covers(entry, kind, season, episodes)
        }
        val dropped = current.pending.size - kept.size
        if (dropped > 0) {
            write(app, current.copy(pending = kept))
            Log.i(TAG, "cancelled $dropped queued push(es) on an unmark")
        }
        return dropped
    }

    private fun sameTitle(entry: MdbListCompletionEntry, imdbId: String, tmdbId: Int?): Boolean =
        (imdbId.isNotBlank() && entry.imdbId.isNotBlank() && entry.imdbId == imdbId) ||
            (tmdbId != null && tmdbId > 0 && entry.tmdbId == tmdbId)

    /** Asks for a drain; a no-op when nothing is queued. */
    fun requestDrain(context: Context) {
        val app = context.applicationContext
        if (depth(app) == 0) return
        BackgroundWork.launch { drain(app) }
    }

    /** Sends everything due, oldest first, once. */
    suspend fun drain(context: Context) {
        val app = context.applicationContext
        if (!drainMutex.tryLock()) {
            drainAgain.set(true)
            return
        }
        try {
            do {
                drainAgain.set(false)
                drainOnce(app)
            } while (drainAgain.get())
        } finally {
            drainMutex.unlock()
        }
    }

    /** One pass over the queue; the caller holds [drainMutex]. */
    private suspend fun drainOnce(app: Context) {
        val queued = entries(app)
        if (queued.isEmpty()) return
        if (!MdbListClient.isConfigured(app)) return

        val profileAtStart = activeProfileId()

        // The 429 park (and a spent daily allowance) is the server's own answer
        // about WHEN; walking the queue into it would burn an attempt per entry
        // for a refusal that says nothing about the write.
        val parkedMs = MdbListClient.localPauseMs(app)
        if (parkedMs > 0L) {
            Log.i(TAG, "drain held: MDBList parked for ${parkedMs}ms")
            scheduleWake(app, parkedMs)
            return
        }
        // A spent daily allowance is the same kind of answer as a park - the
        // budget interceptor refuses the request with its own 429-shaped code -
        // so it is waited out too, not walked into once per entry (F2: "waits out
        // the park / day reset").
        if (MdbListClient.isLocalBudgetSpent(app)) {
            Log.i(TAG, "drain held: MDBList's daily allowance is spent")
            return
        }

        val accountNow = MdbListClient.keyTag(MdbListClient.apiKey(app))
        for (entry in queued) {
            if (activeProfileId() != profileAtStart) return
            if (entry.profileId.isNotEmpty() && entry.profileId != profileAtStart) continue
            if (!com.kennyb1201.kbstream.data.trackers.TrackerQueueAccountRules.fenceAllows(
                    entry.accountKey, accountNow
                )
            ) continue
            if (entry.kindOrNull == null || !entry.hasId) continue

            val now = System.currentTimeMillis()
            if (MdbListCompletionQueueRules.isSpent(entry)) {
                Log.w(
                    TAG,
                    "giving up on ${entry.kind} for ${entry.title ?: entry.imdbId} after " +
                        "${entry.attempts} attempts (${entry.lastError ?: "no detail"})"
                )
                markGaveUp(app, entry, now)
                continue
            }
            if (!MdbListCompletionQueueRules.isDue(entry, now)) {
                scheduleWake(app, MdbListCompletionQueueRules.dueAt(entry) - now)
                continue
            }

            if (MdbListClient.replayQueuedCompletion(app, entry)) {
                removeEntry(app, entry)
                Log.i(TAG, "${entry.kind} drained for ${entry.title ?: entry.imdbId}")
                continue
            }

            val reopenedPark = MdbListClient.localPauseMs(app)
            if (reopenedPark > 0L) {
                Log.i(TAG, "drain stopped: 429 re-parked MDBList for ${reopenedPark}ms")
                scheduleWake(app, reopenedPark)
                return
            }
            if (MdbListClient.isLocalBudgetSpent(app)) {
                Log.i(TAG, "drain stopped: MDBList's daily allowance is spent")
                return
            }
            if (!markAttempt(app, entry, now, "api.mdblist.com did not answer")) {
                Log.w(TAG, "${entry.kind} dropped after ${entry.attempts} attempts")
            }
        }
    }

    /** Drops an entry MDBList will never accept, leaving the reason for the paste. */
    @Synchronized
    private fun markGaveUp(app: Context, entry: MdbListCompletionEntry, atMs: Long) {
        val current = readOrNull(app) ?: return
        write(
            app,
            current.copy(
                pending = current.pending.filterNot { it.targetKey == entry.targetKey },
                failure = Failure(atMs, "gave up after ${entry.attempts} attempts", entry.kind)
            )
        )
    }

    private fun scheduleWake(app: Context, waitMs: Long) {
        if (waitMs <= 0L || waitMs > MAX_INLINE_WAIT_MS) return
        if (!wakeScheduled.compareAndSet(false, true)) return
        BackgroundWork.launch {
            try {
                delay(waitMs.coerceAtLeast(1_000L))
                drain(app)
            } finally {
                wakeScheduled.set(false)
            }
        }
    }

    private fun activeProfileId(): String =
        ProfileStorage.effectiveProfileId(
            com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
        ) ?: ""

    /**
     * The COPY DIAGNOSTICS line (F4): the 429 park and the depth on one line, so
     * "my episodes never reach MDBList" can be told from "MDBList was parked".
     */
    fun statusLine(context: Context): String {
        val app = context.applicationContext
        val parkedMs = MdbListClient.localPauseMs(app)
        val park = if (parkedMs > 0L) {
            "parked ${(parkedMs / 60_000L).coerceAtLeast(0L)}min"
        } else {
            "free"
        }
        val queued = depth(app)
        val tail = failure(app)
            ?.takeIf { it.message.isNotBlank() }
            ?.let { " · last drain error ${it.message}" }
            .orEmpty()
        return "mdblist completions: $park · queued=$queued$tail"
    }

    /** Test hook: forgets the parsed-copy cache for this process. */
    internal fun resetCacheForTest() {
        lastGood.clear()
    }

    /** The blob for a READ, falling back to the last copy that parsed. */
    private fun read(context: Context): Store =
        readOrNull(context) ?: Store(pending = lastGood[cacheKey(context)].orEmpty())

    /** The blob for a READ-MODIFY-WRITE: null when it exists and will not parse. */
    private fun readOrNull(context: Context): Store? {
        val raw = prefs(context).getString(KEY_QUEUE, null)
        if (raw == null) return Store()
        val parsed = runCatching {
            json.decodeFromString(Store.serializer(), raw)
        }.getOrNull()
        if (parsed == null) {
            Log.w(
                TAG,
                "queue blob will not parse; serving the last good copy and refusing to write " +
                    "over it"
            )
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
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
        )
}
