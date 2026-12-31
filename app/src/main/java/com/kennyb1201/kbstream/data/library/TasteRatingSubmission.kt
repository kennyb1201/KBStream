package com.kennyb1201.kbstream.data.library

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.anime.ANILIST_RATINGS_ENABLED
import com.kennyb1201.kbstream.data.anime.AniListAuth
import com.kennyb1201.kbstream.data.anime.AniListRatingOutcome
import com.kennyb1201.kbstream.data.anime.submitAniListProgress
import com.kennyb1201.kbstream.data.anime.submitAniListRating
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.kitsu.KITSU_RATINGS_ENABLED
import com.kennyb1201.kbstream.data.kitsu.KitsuAuth
import com.kennyb1201.kbstream.data.kitsu.KitsuRatingOutcome
import com.kennyb1201.kbstream.data.kitsu.submitKitsuProgress
import com.kennyb1201.kbstream.data.kitsu.submitKitsuRating
import com.kennyb1201.kbstream.data.mal.MAL_RATINGS_ENABLED
import com.kennyb1201.kbstream.data.mal.MalAuth
import com.kennyb1201.kbstream.data.mal.MalRatingOutcome
import com.kennyb1201.kbstream.data.mal.submitMalProgress
import com.kennyb1201.kbstream.data.mal.submitMalRating
import com.kennyb1201.kbstream.data.mdblist.MDBLIST_RATINGS_ENABLED
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.mdblist.MdbListRatingOutcome
import com.kennyb1201.kbstream.data.mdblist.mdbListKeyGrant
import com.kennyb1201.kbstream.data.mdblist.submitRatingImpl as submitMdbListRating
import com.kennyb1201.kbstream.data.simkl.SIMKL_RATINGS_ENABLED
import com.kennyb1201.kbstream.data.simkl.SimklRatingOutcome
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.simkl.simklRatingParkLimitLabel
import com.kennyb1201.kbstream.data.simkl.simklRatingPauseMs
import com.kennyb1201.kbstream.data.simkl.submitRatingImpl as submitSimklRating
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.trakt.TRAKT_RATINGS_ENABLED
import com.kennyb1201.kbstream.data.trakt.TraktRatingOutcome
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.trakt.submitRatingImpl as submitTraktRating
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * What carries a taste signal the last few feet: the queue's drain.
 *
 * TWO places enqueue, and nothing else in the app talks to a tracker about
 * either: [onSignalWritten], called from the taste store's own set/clear path,
 * and [submitProgress], called from the anime writes' `markEpisodeWatched`. No
 * thumbs row, menu, dialog or ViewModel knows this exists, so a surface added
 * later gets submission for free by writing through the store, and the viewer's
 * "Liked: <title>" feedback keeps firing from the local write alone - a tracker
 * outage must never read as a failed thumb press, and the same holds for an
 * episode that finished: the local write succeeded, the tracker is just behind.
 *
 * The drain triggers are the ones the specs pin and no others: a signal change
 * (immediately, plus a re-drain that retries whatever is pending), a tracker
 * (re)connect or an adopted/refreshed grant, a Home entry or profile switch, app
 * start, the short follow-up described in [scheduleFollowUp], and ONE deferred
 * one-shot worker for a park or a backoff longer than that follow-up (spec
 * 2026-11-18, taste drain F3). There is no periodic poll: a rating that survives
 * to the next press, reconnect or scheduled wake is not lost, it is in the
 * durable queue.
 *
 * Failures are a log line, an entry in the queue blob (so COPY DIAGNOSTICS can
 * report the last error per tracker) and nothing the viewer can see. There is no
 * toast, no banner and no snackbar here, on purpose: the local write already
 * succeeded, and only the tracker is behind.
 *
 * The legs are independent in every sense this class can enforce: separate
 * entries, separate attempt counts, separate guards, separate closed states, and
 * one leg's failure never blocks, delays or drops another's.
 *
 * Six RATING legs (Simkl, Trakt, MDBList, Kitsu, AniList, MAL) share the mapping,
 * the queue and this drain. MDBList differs in one way worth knowing here: it has
 * no connect or disconnect hook, because there is no OAuth flow - its grant IS
 * the pasted per-profile API key, so a changed key re-opens a closed leg by
 * itself and a removed key is a pause (nothing can be sent), never a refusal.
 *
 * Three PROGRESS legs ride the same queue (spec 2026-11-28, extended to MAL by
 * spec 2026-11-29): Kitsu, AniList and MAL, whose progress is an authoritative
 * episode count. They are entries of their
 * own ([TasteRatingQueueEntry.isProgress]) with their own counts and attempt
 * history, drained in the same pass and mapped to the same outcomes - landed
 * removes, unmatched drops with a cause, a refused grant drops and closes, a 429
 * park spends nothing, silence spends an attempt. A progress entry and a rating
 * entry for one title never coalesce: they are two writes to one tracker row.
 */
object TasteRatingSubmission {

    private const val TAG = "TASTE_RATING_SUBMIT"

    /**
     * A pause longer than this is not waited out in a coroutine: a leg's spacing
     * window is a second or two (worth waiting, or a second thumb in a row would
     * strand until the viewer pressed something else), while a 429's
     * `Retry-After` is minutes or hours. Anything longer is handed to the
     * deferred one-shot worker instead (spec 2026-11-18, taste drain F3), which
     * survives the process an idling coroutine does not.
     */
    private const val FOLLOW_UP_MAX_WAIT_MS = 3_000L

    /** One drain at a time, process-wide. */
    private val drainMutex = Mutex()

    /**
     * Set when a trigger arrived while a drain was running (Data H3), so that
     * drain ends with one more pass over what it did not see.
     */
    private val drainAgain = AtomicBoolean(false)

    /** When each leg last had a park recorded, so the blob is not rewritten (H2). */
    private val pausedNotedAt = ConcurrentHashMap<TasteRatingTracker, Long>()

    /** One park line per leg per minute is all the paste needs. */
    private const val PAUSED_NOTE_INTERVAL_MS = 60_000L

    /** At most one deferred re-drain in flight. */
    private val followUpScheduled = AtomicBoolean(false)

    /**
     * The grant each leg was closed for.
     *
     * A 401/403 drops its entry and closes the leg, and the leg re-opens only
     * when the profile holds a DIFFERENT grant - i.e. when it reconnects. That is
     * the reconnect doing the re-enabling, as pinned, and it costs no call-site
     * contract: no retry can reopen a retired grant, and no automatic re-auth
     * exists to loop on.
     */
    private val closedGrants = ConcurrentHashMap<TasteRatingTracker, String>()

    /** Legs whose closure has been logged once this process (no per-attempt spam). */
    private val loggedClosures = ConcurrentHashMap.newKeySet<TasteRatingTracker>()

    /** Whether a leg may send anything at all - the landing gate, per tracker. */
    fun enabled(tracker: TasteRatingTracker): Boolean = when (tracker) {
        TasteRatingTracker.SIMKL -> SIMKL_RATINGS_ENABLED
        TasteRatingTracker.TRAKT -> TRAKT_RATINGS_ENABLED
        TasteRatingTracker.MDBLIST -> MDBLIST_RATINGS_ENABLED
        TasteRatingTracker.KITSU -> KITSU_RATINGS_ENABLED
        TasteRatingTracker.ANILIST -> ANILIST_RATINGS_ENABLED
        TasteRatingTracker.MAL -> MAL_RATINGS_ENABLED
    }

    /** True when at least one leg is open, i.e. when queuing can lead anywhere. */
    fun anyEnabled(): Boolean = TasteRatingTracker.entries.any(::enabled)

    /**
     * The store's submission hook: queue this title's new signal for every open
     * leg and start a drain.
     *
     * [rating] is what to write on the trackers' 1-10 scale, or null for a
     * REMOVAL (a cleared signal is the viewer taking their rating back, not a
     * low rating). [lastRating] is the number the cleared entry carried, kept
     * only for the remove body's presence value.
     *
     * Synchronous and cheap (one blob write per leg, coalescing with anything
     * already pending for this title), so a thumb press never waits on it; an
     * empty build (every leg closed by its landing gate) does nothing at all.
     */
    fun onSignalWritten(
        context: Context,
        keys: List<String>,
        mediaType: String,
        title: String,
        rating: Int?,
        lastRating: Int?,
        signal: String,
        atMs: Long = System.currentTimeMillis(),
        isAnime: Boolean = false,
        year: Int? = null
    ) {
        if (activeProfileIsKids()) return
        if (!anyEnabled()) return
        val app = context.applicationContext
        var queued = false
        TasteRatingTracker.entries.filter(::enabled).forEach { tracker ->
            // C1: the anime legs only receive known-anime titles.
            if (isAnimeLeg(tracker) && !isAnime) return@forEach
            val wrote = TasteRatingQueue.enqueue(
                context = app,
                tracker = tracker,
                keys = keys,
                mediaType = mediaType,
                title = title,
                rating = rating,
                lastRating = lastRating,
                signal = signal,
                atMs = atMs,
                year = year,
                isAnime = isAnime
            )
            queued = queued || wrote
        }
        if (queued) drainSoon(app)
    }

    /** C1: the three anime legs, gated on known-anime detection. */
    private fun isAnimeLeg(tracker: TasteRatingTracker): Boolean =
        tracker == TasteRatingTracker.KITSU ||
            tracker == TasteRatingTracker.ANILIST ||
            tracker == TasteRatingTracker.MAL

    /**
     * Ask for a drain because the app has WORK worth doing, not because a signal
     * changed (spec audit 2026-11-18, Data H1).
     *
     * The queue used to be drained by exactly three triggers: a new signal, a
     * tracker (re)connect through the connect screen, and a short follow-up. A
     * grant that arrived any other way - Simkl adopted from account sync, a V2
     * token refresh, an approval completed while the process was dead - never
     * drained, so a parked queue could sit for days (the field's "Simkl still 43,
     * no fresh attempt after TV connect"). This is the door those moments use:
     * app start and the Home load, i.e. the two points where the app can see that
     * the profile is up and the network is likely there.
     */
    fun requestDrain(context: Context) {
        if (!anyEnabled() && !activeProfileIsKids()) return
        drainSoon(context.applicationContext)
    }

    /**
     * A4: a signal that arrived through account sync is new to this device and
     * fans out ONLY to the active profile's connected legs, behind the C4
     * backfill choice. A clear tombstone travels the same door with rating=null.
     */
    internal fun onSyncMergedSignal(
        context: Context,
        keys: List<String>,
        mediaType: String,
        title: String,
        rating: Int?,
        lastRating: Int?,
        signal: String,
        atMs: Long = System.currentTimeMillis(),
        isAnime: Boolean = false,
        year: Int? = null
    ) {
        if (activeProfileIsKids()) return
        if (!anyEnabled()) return
        val app = context.applicationContext
        val profileId = activeProfileId().takeIf { it.isNotBlank() }
        var queued = false
        TasteRatingTracker.entries
            .filter(::enabled)
            .filter { tracker -> !isAnimeLeg(tracker) || isAnime }
            .filter { tracker -> isConnectedForFanout(app, tracker) && !isLegClosed(app, tracker) }
            .filter { tracker -> TrackerBackfillStore.allowsSyncFanout(app, tracker, profileId) }
            .forEach { tracker ->
                val wrote = TasteRatingQueue.enqueue(
                    context = app,
                    tracker = tracker,
                    keys = keys,
                    mediaType = mediaType,
                    title = title,
                    rating = rating,
                    lastRating = lastRating,
                    signal = signal,
                    atMs = atMs,
                    year = year,
                    isAnime = isAnime
                )
                queued = queued || wrote
            }
        if (queued) drainSoon(app)
    }

    /**
     * A tracker finished connecting: its leg is open again and anything the
     * profile left pending is due.
     */
    fun onTrackerConnected(context: Context, tracker: TasteRatingTracker) {
        val app = context.applicationContext
        closedGrants.remove(tracker)
        TasteRatingQueue.clearAuthClosed(app, tracker)
        if (!enabled(tracker)) return
        val profileId = activeProfileId().takeIf { it.isNotBlank() }
        // C4: first connect asks send-history vs future-only. Until answered
        // nothing queued dumps; presses keep queueing bounded.
        if (TrackerBackfillStore.choice(app, tracker, profileId) == TrackerBackfillChoice.UNANSWERED) {
            TrackerBackfillStore.markFirstConnect(app, tracker, profileId)
        }
        // C5: reconcile this title/account on connect (bounded, cached).
        TrackerRatingReadBack.reconcileOnConnect(app, tracker)
        if (TrackerBackfillStore.allowsDrain(app, tracker, profileId)) drainSoon(app)
    }

    /** C4: answers the first-connect ask and applies the chosen fate. */
    fun answerBackfillAsk(
        context: Context,
        tracker: TasteRatingTracker,
        choice: TrackerBackfillChoice,
        profileId: String? = null
    ) {
        val app = context.applicationContext
        val resolvedProfile = profileId ?: activeProfileId().takeIf { it.isNotBlank() }
        TrackerBackfillStore.answer(app, tracker, choice, resolvedProfile)
        if (choice == TrackerBackfillChoice.FUTURE_ONLY) {
            // Future-only drops what was waiting before the answer; later
            // presses are new history and drain normally.
            TasteRatingQueue.clearTracker(app, tracker)
        }
        // C5: connect read-back runs once the ask is answered (C4 gates it).
        TrackerRatingReadBack.reconcileOnConnect(app, tracker)
        drainSoon(app)
    }

    /**
     * A tracker was disconnected: drop ITS pending entries and nothing else.
     *
     * The grant is gone, so a queued rating must not fire into whatever grant a
     * later re-link produces; the other leg's entries are untouched either way.
     * Ratings already sent are not removed from the tracker - a disconnect does
     * not take a rating back (see the disconnect rules).
     */
    fun onTrackerDisconnected(context: Context, tracker: TasteRatingTracker) {
        val app = context.applicationContext
        closedGrants.remove(tracker)
        TasteRatingQueue.clearAuthClosed(app, tracker)
        val dropped = TasteRatingQueue.clearTracker(app, tracker)
        if (dropped > 0) {
            // Ratings AND progress: both are writes against the grant that just
            // ended, and a queued progress write must not fire into a later
            // re-link any more than a queued rating may (spec 2026-11-28, F4).
            Log.i(TAG, "${tracker.label}: dropped $dropped pending write(s) on disconnect")
        }
    }

    /**
     * Queues one episode-progress write and starts a drain (spec 2026-11-28,
     * F2). The player-facing write functions call this instead of sending.
     *
     * The enqueue IS the send's first attempt: [drainSoon] schedules the pass on
     * the background scope, so the caller - an episode completion - is never
     * held for the network, and nothing is sent twice. A leg that is off queues
     * nothing, which is the same rule the rating leg keeps: no setting, no
     * session, no entry.
     *
     * Returns false when nothing was queued (no key, no count, the leg is off, or
     * the stored queue is unreadable).
     */
    internal fun submitProgress(
        context: Context,
        tracker: TasteRatingTracker,
        keys: List<String>,
        title: String,
        progress: Int,
        totalEpisodes: Int?,
        mediaType: String = "series",
        season: Int = 1,
        remoteId: String = "",
        entryTotal: Int? = null,
        explicitUnmark: Boolean = false
    ): Boolean {
        if (activeProfileIsKids()) return false
        val app = context.applicationContext
        if (!enabled(tracker)) return false
        val queued = TasteRatingQueue.enqueueProgress(
            context = app,
            tracker = tracker,
            keys = keys,
            mediaType = mediaType,
            title = title,
            progress = progress,
            totalEpisodes = totalEpisodes,
            atMs = System.currentTimeMillis(),
            season = season,
            remoteId = remoteId,
            entryTotal = entryTotal,
            explicitUnmark = explicitUnmark
        )
        if (queued) drainSoon(app)
        return queued
    }

    /**
     * Sends everything due, oldest first, once.
     *
     * Re-entrant-safe (one drain at a time) and profile-safe: if the active
     * profile changes mid-drain the rest of this pass stops, because the entries
     * it is holding belong to the profile that queued them and may only drain
     * while that profile is active.
     */
    suspend fun drain(context: Context) {
        val app = context.applicationContext
        if (!anyEnabled() && !activeProfileIsKids()) return
        if (!drainMutex.tryLock()) {
            // A drain is already running: ask it for ONE more pass when it ends
            // instead of dropping this trigger (spec audit 2026-11-18, Data H3).
            // `tryLock` used to return here, and the signal that prompted this
            // call - a thumb press, a reconnect, a Home load - was thereby lost:
            // the running pass had already read its entries, so a rating queued
            // during it waited for whatever happened next, which on a TV can be
            // nothing for hours. The flag is cleared at the top of each pass, so
            // a burst of triggers across a long drain still costs one extra pass.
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

    /**
     * A2: settles the exact version that landed. If a newer coalesced press is
     * still queued for the same target, ask for one more pass so it drains now
     * instead of waiting for an unrelated trigger.
     */
    private fun settleLanded(app: Context, entry: TasteRatingQueueEntry) {
        val removed = TasteRatingQueue.removeEntry(app, entry)
        if (!removed && TasteRatingQueue.entries(app).any {
                it.sameTargetAs(entry) && it.version != entry.version
            }
        ) {
            drainAgain.set(true)
        }
    }

    /** F4: at most this many tracker legs send at the same time. */
    private const val MAX_CONCURRENT_LEGS = 4

    /** One full pass over the queue; the caller holds [drainMutex]. */
    private suspend fun drainOnce(app: Context) = coroutineScope {
            if (activeProfileIsKids()) {
                val dropped = TasteRatingQueue.clearPending(app)
                if (dropped > 0) {
                    TasteRatingQueue.noteKidsDropped(app, dropped)
                    Log.i(
                        TAG,
                        "kids profile: dropped $dropped pending write(s) locally, never sent"
                    )
                }
                return@coroutineScope
            }
            val profileAtStart = activeProfileId()
            val profileId = profileAtStart.takeIf { it.isNotBlank() }
            // F4: each leg drains on its own coroutine with bounded concurrency,
            // so a slow anime resolution never blocks Trakt or any other leg
            // behind it. Within one leg the pass is still FIFO.
            val wakeCollector = AtomicLong(Long.MAX_VALUE)
            val permits = Semaphore(MAX_CONCURRENT_LEGS)
            val byTracker = TasteRatingQueue.entries(app)
                .mapNotNull { entry ->
                    val tracker = entry.trackerOrNull ?: return@mapNotNull null
                    tracker to entry
                }
                .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            val jobs = byTracker.map { (tracker, legEntries) ->
                launch(Dispatchers.IO) {
                    permits.withPermit {
                        var wakeAtMs = Long.MAX_VALUE
                        for (entry in legEntries) {
                            if (activeProfileId() != profileAtStart) return@withPermit
                            if (activeProfileIsKids()) return@withPermit
                            if (!enabled(tracker)) break
                            // A closed leg needs no wake: it re-opens on a grant
                            // change, and that path drains.
                            if (isLegClosed(app, tracker)) break
                            // C4: an unanswered first-connect ask holds the leg's
                            // queue (bounded) and dumps nothing until answered.
                            if (!TrackerBackfillStore.allowsDrain(app, tracker, profileId)) break

                            val now = System.currentTimeMillis()
                            if (TasteRatingQueueRules.isSpent(entry)) {
                                TasteRatingQueue.dropEntry(
                                    context = app,
                                    entry = entry,
                                    atMs = now,
                                    message = "gave up after ${entry.attempts} attempts",
                                    cause = entry.lastError.orEmpty()
                                )
                                Log.i(
                                    TAG,
                                    "${tracker.label}: gave up after ${entry.attempts} attempts " +
                                        "(${entry.lastError ?: "no detail"})"
                                )
                                continue
                            }
                            // C6: transient failures never drop; only proven-
                            // permanent outcomes close an entry.
                            if (!TasteRatingQueueRules.isDue(entry, now)) {
                                wakeAtMs = minOf(wakeAtMs, TasteRatingQueueRules.dueAt(entry))
                                continue
                            }

                            // One pass, both kinds: a progress entry and a rating
                            // entry for the same title are separate queue rows and
                            // drain in the same leg order under the same guards.
                            val outcome = if (entry.isProgress) {
                                drainProgress(app, tracker, entry, now)
                            } else {
                                when (tracker) {
                                    TasteRatingTracker.TRAKT -> drainTrakt(app, entry, now)
                                    TasteRatingTracker.SIMKL -> drainSimkl(app, entry, now)
                                    TasteRatingTracker.MDBLIST -> drainMdbList(app, entry, now)
                                    TasteRatingTracker.KITSU -> drainKitsu(app, entry, now)
                                    TasteRatingTracker.ANILIST -> drainAniList(app, entry, now)
                                    TasteRatingTracker.MAL -> drainMal(app, entry, now)
                                }
                            }
                            if (outcome == TasteRatingDrainOutcome.PARKED_RETRY) {
                                // A transient NO_ANSWER spent an attempt and moved
                                // the entry to a later backoff due time; wake then.
                                val parked = TasteRatingQueue.entries(app).firstOrNull {
                                    it.version == entry.version && it.sameTargetAs(entry)
                                }
                                if (parked != null && parked.attempts > entry.attempts) {
                                    wakeAtMs = minOf(wakeAtMs, TasteRatingQueueRules.dueAt(parked))
                                } else {
                                    // A server PAUSED park: keep the entry, record why,
                                    // and wait out the leg's own Retry-After.
                                    val waitMs = remainingPauseMs(app, tracker)
                                    val longPark = waitMs > FOLLOW_UP_MAX_WAIT_MS
                                    if (longPark) wakeAtMs = minOf(wakeAtMs, now + waitMs)
                                    notePausedPark(
                                        app = app,
                                        tracker = tracker,
                                        now = now,
                                        waitMs = waitMs,
                                        wakeScheduled = longPark,
                                        parkClass = if (tracker == TasteRatingTracker.SIMKL) {
                                            simklRatingParkLimitLabel()
                                        } else {
                                            null
                                        }
                                    )
                                    if (waitMs in 1..FOLLOW_UP_MAX_WAIT_MS) {
                                        scheduleFollowUp(app, waitMs)
                                    }
                                }
                            }
                        }
                        wakeCollector.accumulateAndGet(wakeAtMs) { a, b -> minOf(a, b) }
                    }
                }
            }
            jobs.joinAll()
            if (activeProfileId() != profileAtStart) return@coroutineScope
            // Only when something actually needs it: an empty queue, all-closed
            // legs and spent entries all leave wakeAtMs at MAX, and a wake for
            // them would be work that can only no-op.
            val wakeAtMs = wakeCollector.get()
            if (wakeAtMs != Long.MAX_VALUE) {
                val delayMs = (wakeAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
                // Scheduled, never required: the drain has already done its work
                // for this pass, and a WorkManager that cannot take the request
                // (an unusual process, a disabled initializer) must not fail the
                // pass or lose the entry - the next trigger picks it up.
                runCatching {
                    com.kennyb1201.kbstream.work.TasteRatingDrainWorker.enqueue(app, delayMs)
                }.onFailure { e ->
                    Log.w(TAG, "could not schedule the deferred ratings drain: ${e.message}")
                }
            }
        }

    /**
     * Writes the "this leg is parked" line, at most once a minute per tracker.
     *
     * Throttled because the queue blob is one JSON file: a drain that sees a
     * parked leg on every pass must not rewrite it each time, and the paste only
     * needs the most recent park.
     */
    private fun notePausedPark(
        app: Context,
        tracker: TasteRatingTracker,
        now: Long,
        waitMs: Long,
        // Whether this park scheduled the deferred wake, which decides what the
        // paste line may promise (F4).
        wakeScheduled: Boolean,
        // The quota class the park names, when the leg has one (F2).
        parkClass: String? = null
    ) {
        val last = pausedNotedAt[tracker] ?: 0L
        if (now - last < PAUSED_NOTE_INTERVAL_MS) return
        pausedNotedAt[tracker] = now
        val waitText = when {
            waitMs <= 0L -> "a back-off it did not quantify"
            waitMs >= 60_000L -> "${waitMs / 60_000L} min"
            else -> "${(waitMs / 1_000L).coerceAtLeast(1L)} s"
        }
        Log.w(TAG, "${tracker.label}: rating write parked for $waitText")
        // The tail is the field instrument for the deferred wake (F4): a paste
        // has to be able to tell a leg waiting on a timer from one waiting on
        // nothing at all.
        val tail = if (wakeScheduled) {
            "re-drain scheduled in $waitText"
        } else {
            "retried on the next trigger"
        }
        // The class is the field instrument for the quota question (F2): a
        // `user_limit_exceeded` park means this account's traffic is the lever, an
        // `app_limit_exceeded` one means every KBStream user is waiting on the same
        // reset - and a park recorded before a restart names no class rather than
        // inventing one.
        val parkText = parkClass?.let { "(429 $it)" } ?: "(429)"
        TasteRatingQueue.noteFailure(
            app,
            tracker,
            now,
            "${tracker.label} parked rating writes for $waitText $parkText - $tail"
        )
    }

    /** C6: a proven-permanent outcome closes the entry and is COUNTED. */
    private fun closePermanent(
        app: Context,
        tracker: TasteRatingTracker,
        entry: TasteRatingQueueEntry,
        now: Long,
        reason: String,
        message: String
    ) {
        Log.w(TAG, "${tracker.label} closed ${entry.title.ifBlank { "a title" }}: $message")
        TasteRatingQueue.noteClosure(app, tracker, reason, now, message)
        TasteRatingQueue.dropEntry(app, entry, now, message)
    }

    /** One Trakt attempt. True when the leg asked to be tried again shortly. */
    private suspend fun drainTrakt(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        val repo = TraktRepository.getInstance(app)
        val ids = trackerIdsOf(entry)
        val outcome = repo.submitTraktRating(
            parentId = ids.parentId.orEmpty(),
            tmdbId = ids.tmdbId,
            mediaType = entry.mediaType,
            rating = entry.rating,
            removal = entry.removal,
            ratedAtIso = TasteRatingMapping.ratedAtIso(entry.enqueuedAt)
        )
        when (outcome) {
            TraktRatingOutcome.LANDED -> settleLanded(app, entry)
            TraktRatingOutcome.NOT_FOUND -> closePermanent(
                app, TasteRatingTracker.TRAKT, entry, now, "not-tracked",
                "trakt.tv could not match the title"
            )
            TraktRatingOutcome.NO_IDS -> closePermanent(
                app, TasteRatingTracker.TRAKT, entry, now, "not-tracked",
                "no id Trakt can be addressed with"
            )
            TraktRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the Trakt session was refused")
                closeLeg(app, TasteRatingTracker.TRAKT)
            }
            TraktRatingOutcome.PAUSED -> Unit
            TraktRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                // The write records why it could not answer ("network",
                // "http 404", ...); filing that beside the attempt is what
                // lets the paste tell a wrong path from an outage.
                repo.ratingFailureDetail()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "trakt.tv did not answer: $it" }
                    ?: "trakt.tv did not answer"
            )
        }
        return when (outcome) {
            TraktRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            TraktRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            TraktRatingOutcome.NOT_FOUND,
            TraktRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.NOT_TRACKED
            TraktRatingOutcome.PAUSED,
            TraktRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /** One Simkl attempt. True when the leg asked to be tried again shortly. */
    private suspend fun drainSimkl(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        val repo = SimklRepository.getInstance(app)
        val ids = trackerIdsOf(entry)
        val outcome = repo.submitSimklRating(
            parentId = ids.parentId.orEmpty(),
            tmdbId = ids.tmdbId,
            mediaType = entry.mediaType,
            rating = entry.rating,
            removal = entry.removal,
            ratedAtIso = TasteRatingMapping.ratedAtIso(entry.enqueuedAt)
        )
        when (outcome) {
            SimklRatingOutcome.LANDED -> settleLanded(app, entry)
            SimklRatingOutcome.NOT_FOUND -> closePermanent(
                app, TasteRatingTracker.SIMKL, entry, now, "not-tracked",
                "simkl.com could not match the title"
            )
            SimklRatingOutcome.NO_IDS -> closePermanent(
                app, TasteRatingTracker.SIMKL, entry, now, "not-tracked",
                "no id Simkl can be addressed with"
            )
            SimklRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the Simkl session was refused")
                closeLeg(app, TasteRatingTracker.SIMKL)
            }
            SimklRatingOutcome.PAUSED -> Unit
            SimklRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "simkl.com did not answer"
            )
        }
        return when (outcome) {
            SimklRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            SimklRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            SimklRatingOutcome.NOT_FOUND,
            SimklRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.NOT_TRACKED
            SimklRatingOutcome.PAUSED,
            SimklRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /**
     * One MDBList attempt.
     *
     * Always false: unlike the other two legs, this one has no spacing window of
     * its own to wait out - MDBList's per-key budget interceptor is the guard, it
     * refuses or parks at the HTTP layer, and it synthesizes its park with 429,
     * which the leg answers PAUSED. A follow-up wait would therefore never have
     * anything to wait for, and scheduling one would re-drain for nothing.
     */
    private suspend fun drainMdbList(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        val ids = trackerIdsOf(entry)
        val outcome = MdbListClient.submitMdbListRating(
            context = app,
            parentId = ids.parentId.orEmpty(),
            tmdbId = ids.tmdbId,
            mediaType = entry.mediaType,
            rating = entry.rating,
            removal = entry.removal,
            ratedAtIso = TasteRatingMapping.ratedAtIso(entry.enqueuedAt)
        )
        when (outcome) {
            MdbListRatingOutcome.LANDED -> settleLanded(app, entry)
            MdbListRatingOutcome.NOT_FOUND -> closePermanent(
                app, TasteRatingTracker.MDBLIST, entry, now, "not-tracked",
                "mdblist.com could not match the title"
            )
            MdbListRatingOutcome.NO_IDS -> closePermanent(
                app, TasteRatingTracker.MDBLIST, entry, now, "not-tracked",
                "no id MDBList can be addressed with"
            )
            MdbListRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the MDBList key was refused")
                closeLeg(app, TasteRatingTracker.MDBLIST)
            }
            MdbListRatingOutcome.PAUSED -> Unit
            MdbListRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "mdblist.com did not answer"
            )
        }
        // A parked key IS a pause, and saying so is what gets it recorded (Data
        // H2's line) and waited out. Answering false here is what made an
        // MDBList 429 invisible to the drain - the same silence the other legs
        // were fixed for (spec audit 2026-11-18, Data L2).
        return when (outcome) {
            MdbListRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            MdbListRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            MdbListRatingOutcome.NOT_FOUND,
            MdbListRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.NOT_TRACKED
            MdbListRatingOutcome.PAUSED,
            MdbListRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /**
     * One Kitsu attempt. True when the leg asked to be tried again shortly.
     *
     * The title is the only identity the queue carries that Kitsu can be asked
     * about (Kitsu is addressed by its own anime id), so the resolution goes
     * through the phase-1 ID hub and is cached there.
     */
    private suspend fun drainKitsu(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        val outcome = submitKitsuRating(
            context = app,
            title = entry.title,
            rating = entry.rating,
            removal = entry.removal,
            mediaType = entry.mediaType,
            year = entry.year,
            createdByRating = entry.createdByRating
        )
        when (outcome) {
            KitsuRatingOutcome.LANDED -> settleLanded(app, entry)
            KitsuRatingOutcome.NO_IDS -> Unit
            KitsuRatingOutcome.NOT_TRACKED -> closePermanent(
                app, TasteRatingTracker.KITSU, entry, now, "not-tracked",
                "kitsu.app has no tracked entry for the title"
            )
            KitsuRatingOutcome.NOT_FOUND -> closePermanent(
                app, TasteRatingTracker.KITSU, entry, now, "not-tracked",
                "kitsu.app could not match the title"
            )
            KitsuRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the Kitsu session was refused")
                closeLeg(app, TasteRatingTracker.KITSU)
            }
            KitsuRatingOutcome.PAUSED -> Unit
            KitsuRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "kitsu.app did not answer"
            )
        }
        return when (outcome) {
            KitsuRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            KitsuRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            KitsuRatingOutcome.NOT_TRACKED,
            KitsuRatingOutcome.NOT_FOUND -> TasteRatingDrainOutcome.NOT_TRACKED
            KitsuRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.REFUSED
            KitsuRatingOutcome.PAUSED,
            KitsuRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /**
     * One AniList attempt. True when the leg asked to be tried again shortly.
     *
     * The title is the only identity the queue carries that AniList can be asked
     * about (AniList is addressed by its own media id), so the resolution goes
     * through the phase-1 ID hub and is cached there.
     */
    private suspend fun drainAniList(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        val outcome = submitAniListRating(
            context = app,
            title = entry.title,
            rating = entry.rating,
            removal = entry.removal,
            mediaType = entry.mediaType,
            year = entry.year,
            createdByRating = entry.createdByRating
        )
        when (outcome) {
            AniListRatingOutcome.LANDED -> settleLanded(app, entry)
            AniListRatingOutcome.NO_IDS -> Unit
            AniListRatingOutcome.NOT_TRACKED -> closePermanent(
                app, TasteRatingTracker.ANILIST, entry, now, "not-tracked",
                "anilist.co has no tracked entry for the title"
            )
            AniListRatingOutcome.NOT_FOUND -> closePermanent(
                app, TasteRatingTracker.ANILIST, entry, now, "not-tracked",
                "anilist.co could not match the title"
            )
            AniListRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the AniList session was refused")
                closeLeg(app, TasteRatingTracker.ANILIST)
            }
            AniListRatingOutcome.PAUSED -> Unit
            AniListRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "anilist.co did not answer"
            )
        }
        return when (outcome) {
            AniListRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            AniListRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            AniListRatingOutcome.NOT_TRACKED,
            AniListRatingOutcome.NOT_FOUND -> TasteRatingDrainOutcome.NOT_TRACKED
            AniListRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.REFUSED
            AniListRatingOutcome.PAUSED,
            AniListRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /**
     * One attempt at a queued PROGRESS write (spec 2026-11-28, F3). True when the
     * leg asked to be tried again shortly.
     *
     * Only the two anime trackers have a progress leg: an entry naming any other
     * tracker is not a shape this build writes, so it is dropped with the cause
     * rather than retried forever against a leg that cannot send it.
     */
    private suspend fun drainProgress(
        app: Context,
        tracker: TasteRatingTracker,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome = when (tracker) {
        TasteRatingTracker.KITSU -> drainProgressKitsu(app, entry, now)
        TasteRatingTracker.ANILIST -> drainProgressAniList(app, entry, now)
        TasteRatingTracker.MAL -> drainProgressMal(app, entry, now)
        else -> {
            TasteRatingQueue.dropEntry(
                app,
                entry,
                now,
                "${tracker.label} has no progress leg"
            )
            TasteRatingDrainOutcome.REFUSED
        }
    }

    /**
     * One Kitsu PROGRESS attempt. True when the leg asked for a short retry.
     *
     * The outcome map is the rating leg's, verbatim: landed removes the entry,
     * an unmatched title drops it with a cause, a refused session drops it AND
     * closes the leg (the leg re-opens only on a different grant), a park leaves
     * it queued without spending an attempt, and a silent service spends one on
     * the 1/5/30/120/720-minute backoff. The 429 is not a failed attempt - a
     * park is the server asking us to wait, not the write failing.
     */
    private suspend fun drainProgressKitsu(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        // A2: settleLanded removes only this version via removeEntry(app, entry).
        val progress = entry.progress?.takeIf { it >= 0 }
        if (progress == null) {
            TasteRatingQueue.dropEntry(app, entry, now, "no episode count to send")
            return TasteRatingDrainOutcome.REFUSED
        }
        val outcome = submitKitsuProgress(
            context = app,
            title = entry.title,
            progress = progress,
            totalEpisodes = entry.entryTotal ?: entry.totalEpisodes,
            remoteId = entry.remoteId.takeIf { it.isNotBlank() },
            season = entry.season,
            explicitUnmark = entry.explicitUnmark
        )
        when (outcome) {
            KitsuRatingOutcome.LANDED -> settleLanded(app, entry)
            KitsuRatingOutcome.NO_IDS -> Unit
            KitsuRatingOutcome.NOT_TRACKED,
            KitsuRatingOutcome.NOT_FOUND -> {
                Log.w(TAG, "Kitsu could not match ${entry.title.ifBlank { "a title" }}")
                TasteRatingQueue.dropEntry(
                    app,
                    entry,
                    now,
                    "kitsu.app could not match the title"
                )
            }
            KitsuRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the Kitsu session was refused")
                closeLeg(app, TasteRatingTracker.KITSU)
            }
            KitsuRatingOutcome.PAUSED -> Unit
            KitsuRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "kitsu.app did not answer"
            )
        }
        return when (outcome) {
            KitsuRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            KitsuRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            KitsuRatingOutcome.NOT_TRACKED,
            KitsuRatingOutcome.NOT_FOUND -> TasteRatingDrainOutcome.NOT_TRACKED
            KitsuRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.REFUSED
            KitsuRatingOutcome.PAUSED,
            KitsuRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /** One AniList PROGRESS attempt, mapped exactly like [drainProgressKitsu]. */
    private suspend fun drainProgressAniList(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        // A2: settleLanded removes only this version via removeEntry(app, entry).
        val progress = entry.progress?.takeIf { it >= 0 }
        if (progress == null) {
            TasteRatingQueue.dropEntry(app, entry, now, "no episode count to send")
            return TasteRatingDrainOutcome.REFUSED
        }
        val outcome = submitAniListProgress(
            context = app,
            title = entry.title,
            progress = progress,
            totalEpisodes = entry.entryTotal ?: entry.totalEpisodes,
            remoteId = entry.remoteId.takeIf { it.isNotBlank() },
            season = entry.season,
            explicitUnmark = entry.explicitUnmark
        )
        when (outcome) {
            AniListRatingOutcome.LANDED -> settleLanded(app, entry)
            AniListRatingOutcome.NO_IDS -> Unit
            AniListRatingOutcome.NOT_TRACKED,
            AniListRatingOutcome.NOT_FOUND -> {
                Log.w(TAG, "AniList could not match ${entry.title.ifBlank { "a title" }}")
                TasteRatingQueue.dropEntry(
                    app,
                    entry,
                    now,
                    "anilist.co could not match the title"
                )
            }
            AniListRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the AniList session was refused")
                closeLeg(app, TasteRatingTracker.ANILIST)
            }
            AniListRatingOutcome.PAUSED -> Unit
            AniListRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "anilist.co did not answer"
            )
        }
        return when (outcome) {
            AniListRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            AniListRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            AniListRatingOutcome.NOT_TRACKED,
            AniListRatingOutcome.NOT_FOUND -> TasteRatingDrainOutcome.NOT_TRACKED
            AniListRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.REFUSED
            AniListRatingOutcome.PAUSED,
            AniListRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /**
     * One MAL attempt (spec 2026-11-29, F3). True when the leg asked to be tried
     * again shortly.
     *
     * The title is the only identity the queue carries that MAL can be asked
     * about (MAL is addressed by its own anime id), so the resolution goes
     * through the phase-1 ID hub - which asks MAL first - and is cached there.
     */
    private suspend fun drainMal(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        val outcome = submitMalRating(
            context = app,
            title = entry.title,
            rating = entry.rating,
            removal = entry.removal,
            mediaType = entry.mediaType,
            year = entry.year,
            createdByRating = entry.createdByRating
        )
        when (outcome) {
            MalRatingOutcome.LANDED -> settleLanded(app, entry)
            MalRatingOutcome.NO_IDS -> Unit
            MalRatingOutcome.NOT_TRACKED -> closePermanent(
                app, TasteRatingTracker.MAL, entry, now, "not-tracked",
                "myanimelist.net has no tracked entry for the title"
            )
            MalRatingOutcome.NOT_FOUND -> closePermanent(
                app, TasteRatingTracker.MAL, entry, now, "not-tracked",
                "myanimelist.net could not match the title"
            )
            MalRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the MAL session was refused")
                closeLeg(app, TasteRatingTracker.MAL)
            }
            MalRatingOutcome.PAUSED -> Unit
            MalRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "myanimelist.net did not answer"
            )
        }
        return when (outcome) {
            MalRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            MalRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            MalRatingOutcome.NOT_TRACKED,
            MalRatingOutcome.NOT_FOUND -> TasteRatingDrainOutcome.NOT_TRACKED
            MalRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.REFUSED
            MalRatingOutcome.PAUSED,
            MalRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /**
     * One attempt at a queued MAL PROGRESS write (spec 2026-11-29, F3). True when
     * the leg asked to be tried again shortly.
     *
     * The same shape as [drainProgressAniList]: the count is authoritative, not
     * an increment, and reaching the total is what completes the title.
     */
    private suspend fun drainProgressMal(
        app: Context,
        entry: TasteRatingQueueEntry,
        now: Long
    ): TasteRatingDrainOutcome {
        val progress = entry.progress?.takeIf { it >= 0 }
        if (progress == null) {
            TasteRatingQueue.dropEntry(app, entry, now, "no episode count to send")
            return TasteRatingDrainOutcome.REFUSED
        }
        val outcome = submitMalProgress(
            context = app,
            title = entry.title,
            progress = progress,
            totalEpisodes = entry.entryTotal ?: entry.totalEpisodes,
            remoteId = entry.remoteId.takeIf { it.isNotBlank() },
            season = entry.season,
            explicitUnmark = entry.explicitUnmark
        )
        when (outcome) {
            MalRatingOutcome.LANDED -> settleLanded(app, entry)
            MalRatingOutcome.NO_IDS -> Unit
            MalRatingOutcome.NOT_TRACKED,
            MalRatingOutcome.NOT_FOUND -> {
                Log.w(TAG, "MAL could not match ${entry.title.ifBlank { "a title" }}")
                TasteRatingQueue.dropEntry(
                    app,
                    entry,
                    now,
                    "myanimelist.net could not match the title"
                )
            }
            MalRatingOutcome.AUTH -> {
                TasteRatingQueue.dropEntry(app, entry, now, "the MAL session was refused")
                closeLeg(app, TasteRatingTracker.MAL)
            }
            MalRatingOutcome.PAUSED -> Unit
            MalRatingOutcome.NO_ANSWER -> TasteRatingQueue.markAttempt(
                app,
                entry,
                now,
                "myanimelist.net did not answer"
            )
        }
        return when (outcome) {
            MalRatingOutcome.LANDED -> TasteRatingDrainOutcome.LANDED
            MalRatingOutcome.AUTH -> TasteRatingDrainOutcome.AUTH_DEAD
            MalRatingOutcome.NOT_TRACKED,
            MalRatingOutcome.NOT_FOUND -> TasteRatingDrainOutcome.NOT_TRACKED
            MalRatingOutcome.NO_IDS -> TasteRatingDrainOutcome.REFUSED
            MalRatingOutcome.PAUSED,
            MalRatingOutcome.NO_ANSWER -> TasteRatingDrainOutcome.PARKED_RETRY
        }
    }

    /**
     * The tracker ids an entry carries, read back out of the store's own key
     * spellings (see [TasteRatingMapping.imdbIdOf] / [tmdbIdOf]).
     *
     * A title the store only knows by name resolves to nothing here and is
     * dropped by the leg as NO_IDS - refused before any request, which is the
     * honest answer for a title neither tracker can be addressed with.
     */
    private fun trackerIdsOf(entry: TasteRatingQueueEntry): TrackerIds {
        val imdb = TasteRatingMapping.imdbIdOf(entry.keys)
        val tmdb = TasteRatingMapping.tmdbIdOf(entry.keys)
        return TrackerIds(
            parentId = imdb ?: tmdb?.let { "tmdb:$it" },
            tmdbId = tmdb
        )
    }

    private data class TrackerIds(val parentId: String?, val tmdbId: Int?)

    /** F2: non-reversible fingerprint of a grant; the raw token never persists. */
    private fun grantFingerprint(raw: String?): String? {
        val value = raw?.takeIf { it.isNotBlank() } ?: return null
        return MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }

    /** True when this leg's recorded closure is for the grant it still holds. */
    private fun isLegClosed(app: Context, tracker: TasteRatingTracker): Boolean {
        val persisted = TasteRatingQueue.authClosed(app)[tracker.name]
        val closedFor = closedGrants[tracker] ?: persisted ?: return false
        val current = grantFingerprint(currentGrant(app, tracker))
        if (current != null && current == closedFor) {
            closedGrants[tracker] = closedFor
            return true
        }
        // A different grant (a reconnect/refresh) re-opens it, and so does no
        // grant at all - nothing can be sent either way, and the leg must not
        // stay closed for a session that no longer exists.
        closedGrants.remove(tracker)
        TasteRatingQueue.clearAuthClosed(app, tracker)
        return false
    }

    /** Closes a leg for the grant that refused it, logging the closure once. */
    private fun closeLeg(app: Context, tracker: TasteRatingTracker) {
        val grant = grantFingerprint(currentGrant(app, tracker))
        if (grant != null) {
            closedGrants[tracker] = grant
            // F2: survives process death; a reconnect or changed grant re-opens it.
            TasteRatingQueue.markAuthClosed(app, tracker, grant)
        }
        if (loggedClosures.add(tracker)) {
            Log.e(
                TAG,
                "${tracker.label} refused this profile's rating writes; the leg stays closed " +
                    "until it reconnects"
            )
            // MDBList has no connect flow to reconnect through: its grant is the
            // pasted per-profile key, so the remedy that actually works there is
            // replacing the key. Same closure, different instruction.
            val remedy = if (tracker == TasteRatingTracker.MDBLIST) {
                "paste a new key"
            } else {
                "reconnect"
            }
            // C6: an auth-dead closure is counted, not silent.
            TasteRatingQueue.noteClosure(
                app,
                tracker,
                "auth",
                System.currentTimeMillis(),
                "${tracker.label} refused the session ($remedy to resume)"
            )
        }
    }

    /** How long this leg is held back for; 0 when a call may go now. */
    private fun remainingPauseMs(app: Context, tracker: TasteRatingTracker): Long =
        when (tracker) {
            TasteRatingTracker.TRAKT -> TraktRepository.getInstance(app).guard.blockedForMs()
            TasteRatingTracker.SIMKL -> simklRatingPauseMs()
            // MDBList's pause lives in the budget interceptor, which parks the
            // key itself and answers 429 while parked - so the window is read
            // from it rather than assumed to be zero (Data L2).
            TasteRatingTracker.MDBLIST -> MdbListClient.localPauseMs(app)
            // Kitsu's 429 parks the write itself (see KitsuWriteRules.parkMs):
            // the leg answers PAUSED with its own deadline, so there is nothing
            // for this drain to wait out up front either. The drain's own
            // follow-up scheduling picks the entry up after that window.
            TasteRatingTracker.KITSU -> 0L
            // AniList's 429 parks the shared client (see AniListWriteRules.parkMs):
            // the leg answers PAUSED with its own deadline, so there is nothing for
            // this drain to wait out up front either.
            TasteRatingTracker.ANILIST -> 0L
            // MAL's 429 parks the shared client (see MalRateGuard): the leg
            // answers PAUSED with its own deadline, so there is nothing for this
            // drain to wait out up front either.
            TasteRatingTracker.MAL -> 0L
        }

    /**
     * The grant a leg's closure is recorded against, or null.
     *
     * A session token for the two OAuth trackers; for MDBList, the pasted key's
     * non-reversible tag (see `mdbListKeyGrant`) - the same comparison, so a
     * replaced key re-opens that leg exactly as a reconnect re-opens the others.
     */
    private fun currentGrant(app: Context, tracker: TasteRatingTracker): String? =
        when (tracker) {
            TasteRatingTracker.TRAKT -> TraktRepository.getInstance(app).store.accessToken()
            TasteRatingTracker.SIMKL -> SimklRepository.getInstance(app).getSavedAccessToken()
            // Not a token: the pasted key's own hash tag. A changed key is a
            // different grant and re-opens the leg with no connect flow, and the
            // raw secret never reaches this map.
            TasteRatingTracker.MDBLIST -> mdbListKeyGrant(app)
            // Kitsu's grant IS its access token, and it rotates: a refreshed
            // token is a different grant, which re-opens the leg without a
            // reconnect - exactly the behaviour Trakt and Simkl get from their
            // own stores. A token ADOPTED from the account (the sync applier's
            // write) is read the same way, so it re-opens the leg on its own.
            TasteRatingTracker.KITSU -> KitsuAuth.accessTokenSnapshot(app)
            // AniList's grant is its access token. A token pasted after a
            // reconnect is a different grant, which re-opens the leg - and there
            // is no refresh to produce one on its own.
            TasteRatingTracker.ANILIST -> AniListAuth.accessTokenSnapshot(app)
            // MAL's grant is its access token, and it rotates hourly: a refreshed
            // token is a different grant, which re-opens a leg the 401 closed
            // without asking the viewer to reconnect. A token adopted from the
            // account is read the same way.
            TasteRatingTracker.MAL -> MalAuth.accessTokenSnapshot(app)
        }

    /**
     * One deferred re-drain, after a leg's own spacing window.
     *
     * This is the current drain FINISHING, not a fourth trigger: a second thumb
     * inside the spacing window would otherwise leave its entry queued until the
     * viewer pressed something else. Bounded three ways - only for a pause under
     * [FOLLOW_UP_MAX_WAIT_MS], at most one follow-up in flight, and the follow-up
     * runs the same drain, which will only schedule another if it again leaves a
     * short pause behind.
     */
    private fun scheduleFollowUp(app: Context, waitMs: Long) {
        if (!followUpScheduled.compareAndSet(false, true)) return
        BackgroundWork.launch {
            try {
                delay(waitMs.coerceAtLeast(1L))
                drain(app)
            } finally {
                followUpScheduled.set(false)
            }
        }
    }

    private fun drainSoon(app: Context) {
        BackgroundWork.launch { drain(app) }
    }

    private fun activeProfileId(): String = ProfileManager.activeProfile.value?.id ?: ""

    private fun activeProfileIsKids(): Boolean =
        ProfileManager.activeProfile.value?.kidsMaxAge != null

    /** True when the active profile holds a live account for [tracker]. */
    private fun isConnectedForFanout(app: Context, tracker: TasteRatingTracker): Boolean =
        when (tracker) {
            TasteRatingTracker.TRAKT -> TraktRepository.getInstance(app).let {
                it.isConfigured() && it.hasToken()
            }
            TasteRatingTracker.SIMKL ->
                !SimklRepository.getInstance(app).getSavedAccessToken().isNullOrBlank()
            TasteRatingTracker.MDBLIST -> runCatching {
                MdbListClient.apiKey(app).isNotBlank()
            }.getOrDefault(false)
            TasteRatingTracker.KITSU -> !KitsuAuth.accessTokenSnapshot(app).isNullOrBlank()
            TasteRatingTracker.ANILIST -> !AniListAuth.accessTokenSnapshot(app).isNullOrBlank()
            TasteRatingTracker.MAL -> !MalAuth.accessTokenSnapshot(app).isNullOrBlank()
        }

    /**
     * A stored cause, made safe for one paste line.
     *
     * Error messages arrive from three different HTTP stacks and can carry a
     * newline, a stack of whitespace, or a whole response body; the paste is
     * line-oriented, so a newline would silently split the taste line in two.
     * Collapsed to single spaces and capped at [CAUSE_LIMIT] characters - the
     * FULL error still reaches the drain's log line, which is where a long one
     * is meant to be read. Empty in, empty out: no "(cause: )" ever.
     */
    internal fun failureCause(cause: String, limit: Int = CAUSE_LIMIT): String {
        val flat = cause.replace(Regex("\\s+"), " ").trim()
        // The literal word, not the concept: `lastError.toString()` on a null
        // error is the string "null", and printing that as a cause would be
        // worse than printing nothing.
        if (flat.isEmpty() || flat.equals("null", ignoreCase = true)) return ""
        if (flat.length <= limit) return flat
        return flat.take(limit - 1).trimEnd() + "\u2026"
    }

    /** About one paste line's worth of room, after the status and timestamp. */
    internal const val CAUSE_LIMIT = 80

    /**
     * The COPY DIAGNOSTICS lines: what is queued per tracker and the last
     * submission failure each one hit.
     *
     * Empty while nothing has been queued and nothing has failed AND every leg
     * is open, so a clean report stays as short as it was; a closed or
     * gated-off leg is worth naming, because "my ratings never reach Simkl" is
     * exactly the report this has to answer.
     */
    fun statusLines(context: Context): List<String> {
        val app = context.applicationContext
        val pending = TasteRatingQueue.entries(app)
        val failures = TasteRatingQueue.failures(app)
        val kidsDropped = TasteRatingQueue.kidsDropped(app)
        val closures = TasteRatingQueue.closures(app)
        val authClosed = TasteRatingQueue.authClosed(app)
        val anyClosed = TasteRatingTracker.entries.any(::enabled).not()
        if (pending.isEmpty() && failures.isEmpty() && !anyClosed &&
            kidsDropped == 0 && closures.isEmpty() && authClosed.isEmpty()
        ) {
            return emptyList()
        }

        val parts = mutableListOf("pending=${pending.size}")
        TasteRatingTracker.entries.forEach { tracker ->
            val queued = pending.count { it.tracker == tracker.name }
            val failure = failures[tracker.name]
            parts += buildString {
                append(tracker.label)
                append(": ")
                append(if (enabled(tracker)) "on" else "off (probe gate)")
                append(" queued=").append(queued)
                if (failure != null && failure.message.isNotBlank()) {
                    append(" last error ").append(failure.message)
                    if (failure.at > 0L) {
                        append(" at ").append(
                            DateFormats.time(failure.at, DateFormats.DATE_TIME_SECONDS)
                        )
                    }
                    // The underlying error, after the terminal status it
                    // explains: "gave up after 5 attempts" says THAT the leg
                    // stopped, `(cause: HTTP 401)` says why. Omitted entirely
                    // when no cause was stored, so a failure recorded before
                    // this existed still reads exactly as it did.
                    val cause = failureCause(failure.cause)
                    if (cause.isNotEmpty()) append(" (cause: ").append(cause).append(")")
                }
            }
        }
        val line = "taste ratings: " + parts.joinToString(" \u00b7 ")
        val closureText = if (closures.isEmpty()) {
            ""
        } else {
            " \u00b7 closed " + closures.entries.joinToString(" ") { (key, count) ->
                "$key=$count"
            }
        }
        val authClosedText = if (authClosed.isEmpty()) {
            ""
        } else {
            " \u00b7 auth-closed " + authClosed.keys.sorted().joinToString(" ")
        }
        return listOf(
            buildString {
                append(line)
                if (kidsDropped > 0) append(" \u00b7 kids local-only dropped=").append(kidsDropped)
                append(closureText)
                append(authClosedText)
            }
        )
    }
}
