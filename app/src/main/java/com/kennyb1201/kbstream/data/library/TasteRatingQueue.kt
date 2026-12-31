package com.kennyb1201.kbstream.data.library

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The three trackers a taste signal can be written back to.
 *
 * Separate legs in every sense: separate queue entries, separate attempt
 * counts, separate guards and separate disable states, so a Simkl failure can
 * never delay, block or drop a Trakt or MDBList submission and vice versa. They
 * share only the mapping ([TasteRatingMapping]) and this storage shape.
 *
 * Entries name their tracker by `name`, and [from] tolerates a value this build
 * does not know, so adding MDBLIST neither migrates nor invalidates a queue that
 * already holds Simkl/Trakt rows.
 */
enum class TasteRatingTracker(val label: String) {
    SIMKL("Simkl"),
    TRAKT("Trakt"),
    MDBLIST("MDBList"),

    /**
     * Kitsu (spec 2026-11-13 phase 2). Added last and after every older value on
     * purpose: a stored queue names its tracker by [name], so appending keeps
     * every existing entry readable by an older build's `from()`.
     */
    KITSU("Kitsu"),

    /**
     * AniList (spec 2026-11-13 phase 2, F3). Appended for the same reason Kitsu
     * was: a stored queue names its tracker by [name], so a new value goes at the
     * end and every existing row stays readable.
     */
    ANILIST("AniList"),

    /**
     * MAL (spec 2026-11-29, F3). Appended for the same reason Kitsu and AniList
     * were: a stored queue names its tracker by [name], so a new value goes at the
     * end and every existing row stays readable.
     */
    MAL("MAL");

    companion object {
        /** The tracker a stored entry names, or null for a value this build does not know. */
        fun from(value: String?): TasteRatingTracker? =
            entries.firstOrNull { it.name == value }
    }
}

/**
 * F1: every leg result is typed, on the UnmarkSticks outcome model.
 *
 * LANDED closes the exact version silently; PARKED_RETRY keeps the entry with
 * backoff (or a server park); AUTH_DEAD closes the leg until reconnect;
 * NOT_TRACKED closes the exact entry with a counted reason; REFUSED closes the
 * exact entry without ever touching a newer version.
 */
enum class TasteRatingDrainOutcome {
    LANDED,
    PARKED_RETRY,
    AUTH_DEAD,
    NOT_TRACKED,
    REFUSED
}

/**
 * One pending submission: the title, the tracker, and what to write there.
 *
 * [rating] is always a concrete 1-10 value - on a [removal] it is the value the
 * title carried before the clear, kept because the remove request shares its
 * shape with an add and needs a number in it. [removal] is what makes the call a
 * take-back; the number is presence only and is never read as an opinion.
 *
 * [signal] is the signal as written (LIKE / DISLIKE / NONE), [enqueuedAt] the
 * wall-clock of the newest signal, [attempts] / [lastAttemptAt] / [lastError]
 * the retry bookkeeping ([TasteRatingQueueRules] owns its arithmetic).
 *
 * [kind] makes the entry able to carry a second sort of write: an episode
 * PROGRESS count for the two trackers whose progress is an authoritative total
 * (spec 2026-11-28). It defaults to [KIND_RATING], so every stored row - which
 * predates the field - decodes as the rating it already was. The rating-shaped
 * members ([rating], [removal], [signal]) are never read on a progress entry,
 * and [progress] / [totalEpisodes] are null on a rating entry.
 */
@Serializable
data class TasteRatingQueueEntry(
    val tracker: String = "",
    val keys: List<String> = emptyList(),
    val mediaType: String = "",
    val title: String = "",
    val rating: Int = TasteRatingMapping.LIKE_RATING,
    val removal: Boolean = false,
    val signal: String = TasteSignals.NONE,
    val enqueuedAt: Long = 0L,
    val attempts: Int = 0,
    val lastAttemptAt: Long = 0L,
    val lastError: String? = null,
    /** [KIND_RATING] or [KIND_PROGRESS]; see the class note. */
    val kind: String = KIND_RATING,
    /** The episode count to write on a [KIND_PROGRESS] entry (null on a rating). */
    val progress: Int? = null,
    /** The season's episode total, when the player knew one. */
    val totalEpisodes: Int? = null,
    /** The season this progress write targets (1 for legacy rows). */
    val season: Int = 1,
    /** The resolved entry id in the service's namespace (no re-resolve on drain). */
    val remoteId: String = "",
    /** The resolved entry's own episode total, used for COMPLETED. */
    val entryTotal: Int? = null,
    /** Explicit unmark: the one write allowed to lower progress or remove. */
    val explicitUnmark: Boolean = false,
    /**
     * Stamped when queued (Batch A2). Completion settles only the exact version
     * it sent, so a coalesced newer press cannot be deleted by a stale answer.
     */
    val version: Long = 0L,
    /** C1: the title's release year, carried for identity resolution. */
    val year: Int? = null,
    /** C1: the detection verdict; only known anime reaches the anime legs. */
    val isAnime: Boolean = false,
    /** C2: true while the entry was created by this app from a rating press. */
    val createdByRating: Boolean = false
) {
    /** The tracker this entry names, or null when the blob outlived a rename. */
    val trackerOrNull: TasteRatingTracker? get() = TasteRatingTracker.from(tracker)

    /** True when this entry is an episode-progress write rather than a signal. */
    val isProgress: Boolean get() = kind == KIND_PROGRESS

    /**
     * True when this entry names the same title as [other] on the same tracker
     * AS THE SAME KIND OF WRITE.
     *
     * The kind is part of the identity on purpose: a progress entry for a title
     * must never supersede, or be superseded by, the viewer's rating of that
     * same title - they are two different writes to the same row of the
     * tracker's library, and coalescing across them would silently drop one.
     */
    fun sameTargetAs(other: TasteRatingQueueEntry): Boolean =
        tracker == other.tracker && kind == other.kind &&
            TasteRatingQueueRules.sharesAKey(keys, other.keys)

    companion object {
        /** A taste signal: the queue's original, and default, kind. */
        const val KIND_RATING = "RATING"

        /** An episode progress write, for Kitsu and AniList (spec 2026-11-28). */
        const val KIND_PROGRESS = "PROGRESS"
    }
}

/**
 * The queue's arithmetic, without Android: coalescing, the backoff schedule and
 * the attempt cap.
 *
 * The schedule is 1 min, 5 min, 30 min, 2 h, 12 h, indexed by the number of
 * attempts already made, and the cap is five attempts: an entry that has failed
 * five times is DROPPED when it next comes due, rather than making a sixth
 * attempt. Checked at drain time against the wall clock - no timer is ever
 * scheduled for a retry, so a process that dies between attempts loses nothing
 * but the wait.
 *
 * A server-requested pause (a 429, a spent budget, a revoked grant) is
 * deliberately NOT in here: none of those is a failed attempt, so none of them
 * moves an entry along this schedule.
 */
internal object TasteRatingQueueRules {

    /** How many failed attempts an entry may make before it is dropped. */
    const val MAX_ATTEMPTS = 5

    /** The waits between attempts, indexed by attempts ALREADY made. */
    val BACKOFF_MS: List<Long> = listOf(1L, 5L, 30L, 120L, 720L).map { it * 60_000L }

    /** The wait after [attempts] failed attempts. */
    fun backoffFor(attempts: Int): Long =
        BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]

    /** When [entry] may be tried again: immediately while it has never been tried. */
    fun dueAt(entry: TasteRatingQueueEntry): Long =
        if (entry.attempts <= 0) 0L else entry.lastAttemptAt + backoffFor(entry.attempts)

    /** True when [entry] is due at [nowMs]. */
    fun isDue(entry: TasteRatingQueueEntry, nowMs: Long): Boolean = nowMs >= dueAt(entry)

    /** True when [entry] has spent its attempts and must be dropped instead. */
    fun isSpent(entry: TasteRatingQueueEntry): Boolean = entry.attempts >= MAX_ATTEMPTS

    /**
     * [incoming] placed into [pending], coalescing with the entry it supersedes.
     *
     * Coalescing is the whole point of the queue: a newer signal for the same
     * title on the same tracker REPLACES the pending one IN PLACE, so a
     * like -> dislike flip while the like is still queued sends only the dislike,
     * a clear supersedes a pending submit, and no stale flip is ever sent after a
     * newer one.
     *
     * The new signal carries the FAILURE history forward (spec audit 2026-11-18,
     * Data M6). It used to replace the entry with a clean one, so attempts and
     * backoff reset: a title the tracker keeps refusing became immortal - re-thumb
     * it four times and the five-attempt drop in [afterFailure] could never be
     * reached, and the cap existed for exactly that entry. What a new signal
     * proves is that the viewer changed their mind, not that the tracker started
     * accepting this title; the wait and the count are about the latter.
     *
     * Titles are matched by a SHARED key rather than an equal key set: the same
     * title signalled from a TMDB rail and from an add-on rail carries different
     * spellings, and one of them overlapping is what makes it one title.
     */
    fun coalesce(
        pending: List<TasteRatingQueueEntry>,
        incoming: TasteRatingQueueEntry
    ): List<TasteRatingQueueEntry> {
        val index = pending.indexOfFirst { it.sameTargetAs(incoming) }
        if (index < 0) return pending + incoming
        val previous = pending[index]
        return pending.toMutableList().apply {
            // Only the ATTEMPT COUNT carries over: it is what keeps the
            // five-attempt drop reachable. The backoff clock and the error do not,
            // because the viewer has just asked for this write again - it is due
            // now rather than behind a 12 h wait earned by the signal it replaced,
            // and the old failure must not caption the new one.
            val merged = incoming.copy(
                attempts = previous.attempts,
                // A3: every identity spelling either row held survives on the
                // one coalesced row, so a later clear can address every leg.
                keys = (previous.keys + incoming.keys).distinct(),
                // C1/C2: identity and provenance survive a newer clear press.
                year = incoming.year ?: previous.year,
                isAnime = incoming.isAnime || previous.isAnime,
                createdByRating = incoming.createdByRating || previous.createdByRating
            )
            this[index] = if (incoming.isProgress && previous.isProgress) {
                when {
                    incoming.explicitUnmark -> merged
                    previous.explicitUnmark -> merged.copy(
                        progress = maxOf(previous.progress ?: 0, incoming.progress ?: 0),
                        explicitUnmark = false
                    )
                    else -> merged.copy(
                        progress = maxOf(previous.progress ?: 0, incoming.progress ?: 0),
                        season = maxOf(previous.season, incoming.season),
                        remoteId = incoming.remoteId.ifBlank { previous.remoteId }
                    )
                }
            } else merged
        }
    }

    /** True when the two key sets name the same title (any shared spelling). */
    fun sharesAKey(a: List<String>, b: List<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val set = b.toHashSet()
        return a.any { it in set }
    }

    /**
     * [entry] after a transient failure (C6). Transient failures NEVER drop:
     * the attempt count keeps rising and the backoff saturates at the last step,
     * while the entry stays queued until a later attempt proves permanent
     * closure (not-tracked/auth-dead).
     */
    fun afterFailure(
        entry: TasteRatingQueueEntry,
        nowMs: Long,
        message: String?
    ): TasteRatingQueueEntry? = entry.copy(
            attempts = entry.attempts + 1,
            lastAttemptAt = nowMs,
            lastError = message
        )

    /** C4: while a first-connect ask is unanswered, presses queue bounded. */
    const val MAX_PENDING_ENTRIES = 200

    /** C4: oldest pending writes fall away after this long. */
    const val MAX_PENDING_AGE_MS = 30L * 24L * 60L * 60L * 1_000L

    /** Keeps an unanswered backfill queue bounded (newest entries kept). */
    fun bound(
        pending: List<TasteRatingQueueEntry>,
        nowMs: Long
    ): List<TasteRatingQueueEntry> {
        val fresh = pending.filter { entry ->
            entry.enqueuedAt <= 0L || nowMs - entry.enqueuedAt <= MAX_PENDING_AGE_MS
        }
        return if (fresh.size <= MAX_PENDING_ENTRIES) fresh else fresh.takeLast(MAX_PENDING_ENTRIES)
    }
}

/**
 * The durable submission queue: `taste_rating_queue_v1`, per profile, on disk.
 *
 * Storage is the taste store's own shape (a JSON blob in a profile-namespaced
 * SharedPreferences file) with the same corrupt-blob discipline: a blob that
 * will not parse is served from the last copy that did, and every
 * read-modify-write REFUSES rather than persisting that emptiness. It matters
 * more here than anywhere: an unreadable queue blob that read as "nothing
 * pending" would silently drop the viewer's ratings, and one that read as
 * writable would let the next press overwrite the record of the last few.
 *
 * Profile-scoped by construction ([ProfileStorage.prefsName]): entries queued on
 * one profile wait there and drain only while that profile is active, so no
 * submission can reach an account it was not signalled under.
 */
object TasteRatingQueue {

    private const val TAG = "TASTE_RATING_QUEUE"

    private const val PREFS_BASE = "kbstream_taste_rating_queue"

    /** The one blob this build reads and writes. */
    private const val KEY_QUEUE = "taste_rating_queue_v1"

    /** Monotonic stamp for coalesced entries (Batch A2). */
    private val versionCounter = AtomicLong(0L)

    private fun nextVersion(pending: List<TasteRatingQueueEntry>): Long {
        val maxPending = pending.maxOfOrNull { it.version } ?: 0L
        val next = maxOf(maxPending, versionCounter.get()) + 1L
        versionCounter.set(next)
        return next
    }

    private fun sameQueuedVersion(
        a: TasteRatingQueueEntry,
        b: TasteRatingQueueEntry
    ): Boolean = a.version == b.version && a.sameTargetAs(b)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * The last QUEUE that parsed, per profile store.
     *
     * A blob this build cannot read is served from here instead of reading as an
     * empty queue, and [readOrNull] returning null is what makes a write refuse.
     */
    private val lastGood = ConcurrentHashMap<String, Store>()

    /**
     * The newest failure per tracker, for COPY DIAGNOSTICS.
     *
     * [message] is the terminal status ("gave up after 5 attempts"), [cause] the
     * underlying error the last attempt actually hit - an HTTP code, a timeout,
     * no network. The cause is kept HERE, not on the entry, because the entry is
     * deleted at exactly the moment the status is recorded: `lastError` died
     * with it, so the paste could say a leg gave up and never why.
     *
     * Blank means unknown (a failure recorded before the cause existed, or a
     * leg-level failure whose message already IS the error). Defaults, so a
     * stored blob written before this field parses unchanged.
     */
    @Serializable
    data class LegFailure(
        val at: Long = 0L,
        val message: String = "",
        val cause: String = ""
    )

    @Serializable
    internal data class Store(
        val pending: List<TasteRatingQueueEntry> = emptyList(),
        val failures: Map<String, LegFailure> = emptyMap(),
        /** B3: kids-profile writes dropped locally instead of sent. */
        val kidsDropped: Int = 0,
        /** C6: counted closures per tracker and reason ("TRACKER:reason"). */
        val closures: Map<String, Int> = emptyMap(),
        /**
         * F2: auth-dead legs persisted across process death, keyed by tracker
         * name and holding the fingerprint of the grant that was refused. The
         * leg stays closed until that grant changes (reconnect/refresh).
         */
        val authClosed: Map<String, String> = emptyMap()
    )

    /** Every pending entry, oldest first (the blob's own order). */
    fun entries(context: Context): List<TasteRatingQueueEntry> {
        val app = context.applicationContext
        return read(app).pending
    }

    /** The newest failure recorded per tracker, or an empty map. */
    fun failures(context: Context): Map<String, LegFailure> {
        val app = context.applicationContext
        return read(app).failures
    }

    /** C6: counted permanent closures, keyed "TRACKER:not-tracked" / "TRACKER:auth". */
    fun closures(context: Context): Map<String, Int> {
        val app = context.applicationContext
        return read(app).closures
    }

    /** F2: persisted auth-dead legs (tracker name -> refused grant fingerprint). */
    fun authClosed(context: Context): Map<String, String> =
        read(context.applicationContext).authClosed

    /** F2: persists an auth-dead closure for [tracker]'s current grant. */
    @Synchronized
    fun markAuthClosed(
        context: Context,
        tracker: TasteRatingTracker,
        grantFingerprint: String
    ) {
        if (grantFingerprint.isBlank()) return
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        if (current.authClosed[tracker.name] == grantFingerprint) return
        write(
            app,
            current.copy(authClosed = current.authClosed + (tracker.name to grantFingerprint))
        )
    }

    /** F2: re-opens [tracker] after reconnect, disconnect or a changed grant. */
    @Synchronized
    fun clearAuthClosed(context: Context, tracker: TasteRatingTracker) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        if (tracker.name !in current.authClosed) return
        write(
            app,
            current.copy(authClosed = current.authClosed - tracker.name)
        )
    }

    /** C6: records one proven-permanent closure so it is counted, not silent. */
    @Synchronized
    fun noteClosure(
        context: Context,
        tracker: TasteRatingTracker,
        reason: String,
        atMs: Long,
        message: String
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val key = "${tracker.name}:$reason"
        write(
            app,
            current.copy(
                closures = current.closures + (key to ((current.closures[key] ?: 0) + 1)),
                failures = current.failures + (tracker.name to LegFailure(atMs, message))
            )
        )
    }

    /**
     * Queues [tracker]'s write for one title, coalescing with anything already
     * pending for it.
     *
     * [rating] is what to write, or null for a REMOVAL - the caller's own signal
     * shape, so a clear is a clear. [lastRating] is the number the cleared entry
     * carried, used only for the remove body's presence value.
     *
     * Returns false when the write was refused: no usable keys, or a stored blob
     * this build cannot parse.
     */
    @Synchronized
    fun enqueue(
        context: Context,
        tracker: TasteRatingTracker,
        keys: List<String>,
        mediaType: String,
        title: String,
        rating: Int?,
        lastRating: Int?,
        signal: String,
        atMs: Long,
        year: Int? = null,
        isAnime: Boolean = false,
        createdByRating: Boolean = false
    ): Boolean {
        val app = context.applicationContext
        if (keys.isEmpty()) return false
        val current = readOrNull(app) ?: return false

        val entry = TasteRatingQueueEntry(
            tracker = tracker.name,
            keys = keys,
            mediaType = mediaType,
            title = title,
            rating = rating?.let(TasteRatingMapping::clamp)
                ?: TasteRatingMapping.removalWireRating(lastRating, signal),
            removal = rating == null,
            signal = signal,
            enqueuedAt = atMs,
            version = nextVersion(current.pending),
            year = year,
            isAnime = isAnime,
            createdByRating = createdByRating
        )
        val coalesced = TasteRatingQueueRules.coalesce(current.pending, entry).let { list ->
            // C1/A3 fields survive coalescing even when the newer row did not
            // carry them (a clear from a year-less surface).
            list.map { row ->
                if (row.sameTargetAs(entry) && row.version == entry.version) row else row
            }
        }
        // C4: only an unanswered first-connect ask bounds the queue. Once the
        // profile answers, C6's park-forever rule applies instead.
        val profileId = runCatching { ProfileManager.activeProfile.value?.id }.getOrNull()
        val bounded = if (!TrackerBackfillStore.allowsDrain(app, tracker, profileId)) {
            TasteRatingQueueRules.bound(coalesced, atMs)
        } else {
            coalesced
        }
        write(app, current.copy(pending = bounded))
        Log.i(
            TAG,
            "${tracker.label}: queued ${if (entry.removal) "removal" else "rating ${entry.rating}"} " +
                "for ${entry.title.ifBlank { "a title" }} (${current.pending.size} pending before)"
        )
        return true
    }

    /**
     * Queues one PROGRESS write for [tracker], coalescing with any still-pending
     * progress entry for the same title (spec 2026-11-28, F1/F2).
     *
     * Progress is an authoritative count, not an increment: a newer episode
     * REPLACES a queued older one (E6 supersedes a still-queued E5), and the two
     * completion paths that report the same episode coalesce into one send. The
     * attempt count carries forward exactly as it does for a newer signal (see
     * [TasteRatingQueueRules.coalesce]) - what changed is which episode to send,
     * not whether the tracker is answering this title.
     *
     * Returns false when the write was refused: no usable key, no count, or a
     * stored blob this build cannot parse.
     */
    @Synchronized
    fun enqueueProgress(
        context: Context,
        tracker: TasteRatingTracker,
        keys: List<String>,
        mediaType: String,
        title: String,
        progress: Int,
        totalEpisodes: Int?,
        atMs: Long,
        season: Int = 1,
        remoteId: String = "",
        entryTotal: Int? = null,
        explicitUnmark: Boolean = false
    ): Boolean {
        val app = context.applicationContext
        if (keys.isEmpty()) return false
        if (progress < 0 || (progress <= 0 && !explicitUnmark)) return false
        val current = readOrNull(app) ?: return false

        val entry = TasteRatingQueueEntry(
            tracker = tracker.name,
            keys = keys,
            mediaType = mediaType,
            title = title,
            kind = TasteRatingQueueEntry.KIND_PROGRESS,
            progress = progress,
            totalEpisodes = totalEpisodes,
            season = season.coerceAtLeast(1),
            remoteId = remoteId,
            entryTotal = entryTotal,
            explicitUnmark = explicitUnmark,
            enqueuedAt = atMs,
            version = nextVersion(current.pending)
        )
        write(app, current.copy(pending = TasteRatingQueueRules.coalesce(current.pending, entry)))
        Log.i(
            TAG,
            "${tracker.label}: queued progress $progress " +
                "for ${entry.title.ifBlank { "a title" }} " +
                "(${current.pending.size} pending before)"
        )
        return true
    }

    /**
     * Drops one entry, whatever its state. True when it was there to drop.
     *
     * Settles the exact queued row that was sent (data-class equality), not
     * every row sharing its target. A coalesced replacement - notably an
     * explicit unmark queued while the older mark is in flight - must never be
     * deleted by the stale send's answer: the replacement stays queued and the
     * drain's follow-up pass sends the unmark last.
     */
    @Synchronized
    fun removeEntry(context: Context, entry: TasteRatingQueueEntry): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val kept = current.pending.filterNot { sameQueuedVersion(it, entry) }
        if (kept.size == current.pending.size) return false
        write(app, current.copy(pending = kept))
        return true
    }

    /**
     * Records a failed attempt: one more attempt, a later due time, and the
     * error text. True when the entry may be retried; false when the cap has
     * been reached and the entry has been dropped instead.
     *
     * Only the exact queued row that was sent is updated or dropped; a newer
     * coalesced entry for the same target is left alone for the next pass.
     */
    @Synchronized
    fun markAttempt(
        context: Context,
        entry: TasteRatingQueueEntry,
        atMs: Long,
        message: String?
    ): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val updated = TasteRatingQueueRules.afterFailure(entry, atMs, message)
        if (updated == null) {
            // The cap: the exact entry goes, and the reason stays behind in the
            // failure record so COPY DIAGNOSTICS can still name it.
            val kept = current.pending.filterNot { sameQueuedVersion(it, entry) }
            if (kept.size == current.pending.size) return false
            write(
                app,
                current.copy(
                    pending = kept,
                    failures = current.failures +
                        (entry.tracker to LegFailure(atMs, message.orEmpty()))
                )
            )
            return false
        }
        if (current.pending.none { sameQueuedVersion(it, entry) }) return false
        write(
            app,
            current.copy(
                pending = current.pending.map {
                    if (sameQueuedVersion(it, entry)) updated else it
                }
            )
        )
        return true
    }

    /**
     * Drops an entry the tracker will never accept (unresolvable id, a revoked
     * grant) and records why, so the reason survives in COPY DIAGNOSTICS after
     * the entry itself is gone. Settles only the exact row sent, leaving a
     * newer coalesced entry for the same target queued.
     */
    @Synchronized
    fun dropEntry(
        context: Context,
        entry: TasteRatingQueueEntry,
        atMs: Long,
        message: String,
        cause: String = ""
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        val kept = current.pending.filterNot { sameQueuedVersion(it, entry) }
        if (kept.size == current.pending.size) return
        write(
            app,
            current.copy(
                pending = kept,
                failures = current.failures +
                    (entry.tracker to LegFailure(atMs, message, cause))
            )
        )
    }

    /** Records a leg-level failure with no entry to attribute it to. */
    @Synchronized
    fun noteFailure(context: Context, tracker: TasteRatingTracker, atMs: Long, message: String) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        noteFailureLocked(app, current, tracker.name, atMs, message)
    }

    private fun noteFailureLocked(
        app: Context,
        current: Store,
        tracker: String,
        atMs: Long,
        message: String?
    ) {
        write(
            app,
            current.copy(failures = current.failures + (tracker to LegFailure(atMs, message.orEmpty())))
        )
    }

    /**
     * Drops every pending entry for ONE tracker, and only that tracker: a
     * disconnect ends that grant, so ratings queued against it must not fire into
     * a later re-link, while the other leg's entries are untouched. Returns how
     * many went.
     */
    @Synchronized
    fun clearTracker(context: Context, tracker: TasteRatingTracker): Int {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return 0
        val kept = current.pending.filterNot { it.tracker == tracker.name }
        val dropped = current.pending.size - kept.size
        if (dropped > 0) write(app, current.copy(pending = kept))
        return dropped
    }

    /**
     * Drops every pending entry for this profile (Batch B3: a kids profile is
     * local-only, so pre-existing queued writes must drain into nothing).
     * Failure records stay behind for diagnostics. Returns how many went.
     */
    @Synchronized
    fun clearPending(context: Context): Int {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return 0
        val dropped = current.pending.size
        if (dropped > 0) write(app, current.copy(pending = emptyList()))
        return dropped
    }

    /** Adds to this profile's kids local-only dropped count (Batch B3). */
    @Synchronized
    fun noteKidsDropped(context: Context, count: Int) {
        if (count <= 0) return
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        write(app, current.copy(kidsDropped = current.kidsDropped + count))
    }

    /** This profile's kids local-only dropped count (Batch B3 diagnostics). */
    fun kidsDropped(context: Context): Int = read(context.applicationContext).kidsDropped

    /**
     * The blob for a READ, falling back to the last copy that parsed so an
     * unreadable blob can never read as "nothing is pending".
     */
    private fun read(context: Context): Store =
        readOrNull(context) ?: lastGood[cacheKey(context)] ?: Store()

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

/**
 * The per-profile, per-leg first-connect backfill choice (Batch A4 hook; C4
 * owns the ask and copy). An unanswered or send-history leg accepts a merged
 * signal; a profile that explicitly chose future-only does not replay one.
 */
enum class TrackerBackfillChoice { UNANSWERED, SEND_HISTORY, FUTURE_ONLY }

object TrackerBackfillStore {
    private const val PREFS_BASE = "kbstream_tracker_backfill"

    private fun prefs(context: Context, profileId: String?) = Prefs.file(
        context.applicationContext,
        if (profileId == null) {
            ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
        } else {
            ProfileStorage.prefsName(profileId, PREFS_BASE)
        }
    )

    fun choice(
        context: Context,
        tracker: TasteRatingTracker,
        profileId: String? = null
    ): TrackerBackfillChoice {
        val raw = prefs(context, profileId).getString("choice:${tracker.name}", null)
        return TrackerBackfillChoice.entries.firstOrNull { it.name == raw }
            ?: TrackerBackfillChoice.UNANSWERED
    }

    fun setChoice(
        context: Context,
        tracker: TasteRatingTracker,
        choice: TrackerBackfillChoice,
        profileId: String? = null
    ) {
        prefs(context, profileId).edit()
            .putString("choice:${tracker.name}", choice.name)
            .apply()
    }

    /** A merged signal is new history: future-only suppresses it. */
    fun allowsSyncFanout(
        context: Context,
        tracker: TasteRatingTracker,
        profileId: String? = null
    ): Boolean = choice(context, tracker, profileId) != TrackerBackfillChoice.FUTURE_ONLY

    /** C4: first connect asked but not answered yet. */
    fun pendingAsk(
        context: Context,
        tracker: TasteRatingTracker,
        profileId: String? = null
    ): Boolean = prefs(context, profileId).getBoolean("ask:${tracker.name}", false)

    /** C4: marks the first-connect ask pending (no drain until answered). */
    fun markFirstConnect(
        context: Context,
        tracker: TasteRatingTracker,
        profileId: String? = null
    ) {
        if (choice(context, tracker, profileId) != TrackerBackfillChoice.UNANSWERED) return
        prefs(context, profileId).edit().putBoolean("ask:${tracker.name}", true).apply()
        askRevision.value = askRevision.value + 1
    }

    /** C4: answers the ask and clears the pending flag. */
    fun answer(
        context: Context,
        tracker: TasteRatingTracker,
        choice: TrackerBackfillChoice,
        profileId: String? = null
    ) {
        setChoice(context, tracker, choice, profileId)
        prefs(context, profileId).edit().putBoolean("ask:${tracker.name}", false).apply()
        askRevision.value = askRevision.value + 1
    }

    /** C4: true only once the profile answered this leg's first-connect ask. */
    fun allowsDrain(
        context: Context,
        tracker: TasteRatingTracker,
        profileId: String? = null
    ): Boolean = choice(context, tracker, profileId) != TrackerBackfillChoice.UNANSWERED

    /** UI observes this to show the ask without a new store. */
    val askRevision = MutableStateFlow(0)
}
