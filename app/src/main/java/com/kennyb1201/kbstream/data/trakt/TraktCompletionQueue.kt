package com.kennyb1201.kbstream.data.trakt

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The durable Trakt completion queue: `trakt_completion_queue_v1`, per profile.
 *
 * Why it exists (spec 2026-11-29, audit G10): Trakt's history pushes answered
 * `false` on a transport failure, a 5xx or a 429 park and nothing durable stood
 * behind them, so the players' in-session latch was the only retry - and a
 * session that ended while Trakt was failing lost the completion. Simkl
 * ([SimklCompletionQueue]) and BingeCat already survive that; this is Trakt on
 * the same terms, and it is the audit's tracker-independence gap: a Trakt-only
 * viewer's completions were the ones that could vanish.
 *
 * Storage is the Simkl queue's shape - a JSON blob in a profile-namespaced
 * SharedPreferences file - with the same corrupt-blob discipline: a blob that
 * will not parse serves the last copy that did, and every read-modify-write
 * REFUSES rather than persisting that emptiness.
 *
 * Profile-scoped by construction ([ProfileStorage.prefsName]): entries queued on
 * one profile wait there and drain only while that profile is active.
 *
 * The entry's shape and the arithmetic live in [TraktCompletionQueueRules], which
 * has no Android in it and is pinned by a plain JVM test.
 */
object TraktCompletionQueue {

    private const val TAG = "TRAKT_COMPLETION_QUEUE"

    private const val PREFS_BASE = "kbstream_trakt_completion_queue"

    /** The one blob this build reads and writes. */
    private const val KEY_QUEUE = "trakt_completion_queue_v1"

    /**
     * The longest park this process will wait out inside a coroutine, the same
     * ceiling [SimklCompletionSubmission] uses: a `Retry-After` can be hours, and
     * an idling coroutine does not survive the viewer leaving the app.
     */
    private const val MAX_INLINE_WAIT_MS = 15L * 60_000L

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** The last queue that parsed, per profile store. */
    private val lastGood = ConcurrentHashMap<String, List<TraktCompletionEntry>>()

    private val drainMutex = Mutex()

    /** Set when a trigger arrived while a drain was running. */
    private val drainAgain = AtomicBoolean(false)

    /** At most one park-lift wake in flight. */
    private val wakeScheduled = AtomicBoolean(false)

    /**
     * The newest failure a drain recorded, for COPY DIAGNOSTICS.
     *
     * Kept outside the entries because the entry is deleted at exactly the moment
     * this is written: without it a paste could say the queue was empty and never
     * that the leg gave up on something.
     */
    @Serializable
    internal data class Failure(
        val at: Long = 0L,
        val message: String = "",
        val cause: String = ""
    )

    @Serializable
    internal data class Store(
        val pending: List<TraktCompletionEntry> = emptyList(),
        val failure: Failure? = null
    )

    /** Every pending entry, oldest first. */
    fun entries(context: Context): List<TraktCompletionEntry> = read(context).pending

    /** How many writes are waiting. Printed by the diagnostics line (F4). */
    fun depth(context: Context): Int = entries(context).size

    /** The newest drain failure, or null. */
    internal fun failure(context: Context): Failure? = read(context).failure

    /**
     * Queues [entry] for delivery, collapsing a duplicate of the same write.
     *
     * Returns false when the write was refused: no usable id, a kind this build
     * does not know, or a stored blob this build cannot parse.
     */
    @Synchronized
    fun enqueue(context: Context, entry: TraktCompletionEntry): Boolean {
        val app = context.applicationContext
        if (!entry.hasId) return false
        if (entry.kindOrNull == null) return false
        val current = readOrNull(app) ?: return false
        val owned = if (entry.accountKey.isNotBlank()) entry else entry.copy(
            accountKey = TraktTokenStore(app).accountSlug().orEmpty()
        )
        val updated = TraktCompletionQueueRules.coalesce(current.pending, owned)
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
    fun removeEntry(context: Context, entry: TraktCompletionEntry): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val kept = current.pending.filterNot { it.targetKey == entry.targetKey }
        if (kept.size == current.pending.size) return false
        write(app, current.copy(pending = kept))
        return true
    }

    /**
     * Records a failed attempt: one more attempt, a later due time, and the error
     * text. True when the entry may be retried; false when the cap has been
     * reached and the entry has been dropped instead.
     */
    @Synchronized
    fun markAttempt(
        context: Context,
        entry: TraktCompletionEntry,
        atMs: Long,
        message: String?
    ): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val updated = TraktCompletionQueueRules.afterFailure(entry, atMs, message)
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
        Log.i(TAG, com.kennyb1201.kbstream.data.trackers.TrackerQueueAccountRules.diagnostics("trakt", dropped))
        return dropped
    }

    /**
     * An UNMARK cancels the queued pushes it would undo.
     *
     * The removal legs are the viewer's intent and are not queued themselves, but
     * they must not be overtaken: an episode queued during a park and then
     * unmarked before the park lifts would otherwise land after the unmark and
     * resurrect it on Trakt.
     *
     * Matched on either id form, because the unmark may name the title by its
     * other one (`tt…` here, `tmdb:<n>` there). Only the same title's entries can
     * match - and only pushes, never a removal.
     */
    @Synchronized
    fun cancelQueuedPushes(
        context: Context,
        imdbId: String,
        tmdbId: Int?,
        kind: TraktCompletionKind,
        season: Int = 0,
        episodes: List<Int> = emptyList()
    ): Int {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return 0
        val kept = current.pending.filterNot { entry ->
            sameTitle(entry, imdbId, tmdbId) &&
                TraktCompletionQueueRules.covers(entry, kind, season, episodes)
        }
        val dropped = current.pending.size - kept.size
        if (dropped > 0) {
            write(app, current.copy(pending = kept))
            Log.i(TAG, "cancelled $dropped queued push(es) on an unmark")
        }
        return dropped
    }

    private fun sameTitle(entry: TraktCompletionEntry, imdbId: String, tmdbId: Int?): Boolean =
        (imdbId.isNotBlank() && entry.imdbId.isNotBlank() && entry.imdbId == imdbId) ||
            (tmdbId != null && tmdbId > 0 && entry.tmdbId == tmdbId)

    /**
     * Asks for a drain because something may now be deliverable.
     *
     * Returns immediately when nothing is queued, like the Simkl trigger: the
     * players hit this on every failure, and a no-op has to cost nothing.
     */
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
        val repo = TraktRepository.getInstance(app)
        if (!repo.isConfigured() || !repo.hasToken()) return

        val profileAtStart = activeProfileId()

        // A park in force means nothing in this pass can be sent: walking the
        // queue against a closed door would burn an attempt per entry for a
        // refusal that said nothing about the write itself.
        val parkedMs = repo.rateParkRemainingMs()
        if (parkedMs > 0L) {
            Log.i(TAG, "drain held: Trakt parked for ${parkedMs}ms")
            scheduleWake(app, parkedMs)
            return
        }

        val accountNow = repo.accountSlug().orEmpty().ifBlank { profileAtStart }
        for (entry in queued) {
            if (activeProfileId() != profileAtStart) return
            if (entry.profileId.isNotEmpty() && entry.profileId != profileAtStart) continue
            if (!com.kennyb1201.kbstream.data.trackers.TrackerQueueAccountRules.fenceAllows(
                    entry.accountKey, accountNow
                )
            ) continue
            if (entry.kindOrNull == null || !entry.hasId) continue

            val now = System.currentTimeMillis()
            if (TraktCompletionQueueRules.isSpent(entry)) {
                Log.w(
                    TAG,
                    "giving up on ${entry.kind} for ${entry.title ?: entry.imdbId} after " +
                        "${entry.attempts} attempts (${entry.lastError ?: "no detail"})"
                )
                markGaveUp(app, entry, now)
                continue
            }
            if (!TraktCompletionQueueRules.isDue(entry, now)) {
                scheduleWake(app, TraktCompletionQueueRules.dueAt(entry) - now)
                continue
            }

            if (repo.replayQueuedCompletion(entry)) {
                removeEntry(app, entry)
                Log.i(TAG, "${entry.kind} drained for ${entry.title ?: entry.imdbId}")
                continue
            }

            // A 429 mid-drain re-parks the leg; the drain stops instead of
            // walking the rest of the queue against the park.
            val reopenedPark = repo.rateParkRemainingMs()
            if (reopenedPark > 0L) {
                Log.i(TAG, "drain stopped: 429 re-parked Trakt for ${reopenedPark}ms")
                scheduleWake(app, reopenedPark)
                return
            }
            // The replay just ran the same push impl, which records WHY it
            // answered false ("network", "http 401", "budget", ...). Filing
            // that beside the failure is what lets a paste tell a refused
            // grant from a 404 or a 5xx; the plain sentence stays as the
            // fallback for a kind that recorded nothing.
            val detail = repo.completionFailureDetail()
            val reason =
                if (detail.isNullOrBlank()) {
                    "trakt.tv did not answer"
                } else {
                    "trakt.tv did not answer: $detail"
                }
            if (!markAttempt(app, entry, now, reason)) {
                Log.w(TAG, "${entry.kind} dropped for Trakt after ${entry.attempts} attempts")
            }
        }
    }

    /** Drops an entry Trakt will never accept, leaving the reason for the paste. */
    @Synchronized
    private fun markGaveUp(app: Context, entry: TraktCompletionEntry, atMs: Long) {
        val current = readOrNull(app) ?: return
        write(
            app,
            current.copy(
                pending = current.pending.filterNot { it.targetKey == entry.targetKey },
                failure = Failure(atMs, "gave up after ${entry.attempts} attempts", entry.kind)
            )
        )
    }

    /** Wakes once, [waitMs] from now, if the wait is short enough to sit through. */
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
     * The COPY DIAGNOSTICS line (F4).
     *
     * One line, because the field question is one: is Trakt held, and what is
     * waiting on it. A clean report stays as short as it was, and a queued
     * completion stops being invisible.
     */
    fun statusLine(context: Context): String {
        val app = context.applicationContext
        val repo = TraktRepository.getInstance(app)
        val parkedMs = repo.rateParkRemainingMs()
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
        return "trakt completions: $park · queued=$queued$tail"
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
