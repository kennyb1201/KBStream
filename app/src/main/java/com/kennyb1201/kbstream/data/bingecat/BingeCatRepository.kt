package com.kennyb1201.kbstream.data.bingecat

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileBinding
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.library.LibraryListRename
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveResponseRules
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/** One issued device code, as the connect screen needs it. */
data class BingeCatDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int
)

/** Why a device-code request did not produce a code. */
data class BingeCatCodeFailure(val message: String)

/** The answer to one device-code request: a code, or the reason there is none. */
sealed interface BingeCatCodeResult {
    data class Issued(val code: BingeCatDeviceCode) : BingeCatCodeResult

    data class Failed(val failure: BingeCatCodeFailure) : BingeCatCodeResult
}

/** One poll's answer. */
data class BingeCatPollResult(
    val state: BingeCatDeviceFlowRules.Poll,
    val message: String? = null,
    val retryAfterSeconds: Long? = null,
    val saveError: String? = null
)

/**
 * One public-list discovery read's answer.
 *
 * The gates are states, not errors, exactly as they are for the reads and
 * writes: `NeedsReapproval` is a grant that never asked for `search:read` (the
 * screen turns it into a reconnect prompt), and `NotReady` is "no token, so
 * nothing was asked". Only [Failed] is a fault, and it carries the kind rather
 * than a message so the screen owns the wording.
 */
sealed interface BingeCatPublicBrowse<out T> {
    data class Loaded<T>(val value: T) : BingeCatPublicBrowse<T>

    data object NeedsReapproval : BingeCatPublicBrowse<Nothing>

    data object NotReady : BingeCatPublicBrowse<Nothing>

    data class Failed(val reason: String) : BingeCatPublicBrowse<Nothing>
}

/**
 * Whether a public list's titles can be read BEFORE it is imported (spec Q4).
 *
 * The contract has no public-list items route: the only list-items read is
 * `/lists/{ref}/items`, addressed by a TYPED ref (`internal:N`, `external:N`,
 * `tmdb:N`, `global:N`). A public list's key is not documented to be one, so
 * the screen probes that read once and says which of these two worlds it is in
 * - it never draws a title grid out of `cover_posters`, which are artwork.
 */
sealed interface BingeCatTitleProbe {
    /** Q4a: the ref resolved, so the titles are readable before import. */
    data class Titles(val rows: List<BingeCatRow>) : BingeCatTitleProbe

    /** Q4b: the ref did not resolve - titles appear after import, via Library. */
    data object NotAddressable : BingeCatTitleProbe

    /** The probe could not be answered (network, 429); the detail is still usable. */
    data class Failed(val reason: String) : BingeCatTitleProbe
}

/** One import attempt: the gates, the answer, and the first poll's wait. */
sealed interface BingeCatImportAttempt {
    /** BingeCat answered about the one list that was sent. */
    data class Answered(
        val feedback: BingeCatImportFeedback,
        /** The acceptance's own `Retry-After`, for the first job poll. */
        val retryAfterSeconds: Long
    ) : BingeCatImportAttempt

    /** The grant has no `lists:write`: re-connect, nothing was attempted. */
    data object NeedsReapproval : BingeCatImportAttempt

    /** Not connected, or no mapped profile: nothing was attempted. */
    data object NotReady : BingeCatImportAttempt

    /** A request was attempted and failed (network, 429, HTTP code, park). */
    data class Failed(val reason: String) : BingeCatImportAttempt
}

/** One job poll: a verdict, or why there is none. */
sealed interface BingeCatJobPoll {
    data class Status(
        val outcome: BingeCatJobOutcome,
        /** Seconds to wait before the next poll (the job's `Retry-After`). */
        val retryAfterSeconds: Long
    ) : BingeCatJobPoll

    /** The poll could not read the job; the caller decides whether to retry. */
    data class Failed(val reason: String) : BingeCatJobPoll
}

/**
 * BingeCat, read-only, as this app speaks to it.
 *
 * The connect grant, the proactive refresh, the disconnect, the per-profile
 * mapping, the three reads v1 ships (watchlist + saved list + lists, and history
 * for the section's own watched marker), and the two write legs: watched
 * history (step 2, `history:write`) and the watchlist/user-list saves (step 3,
 * `lists:write`), plus step 6's public-list browse and import (discovery on
 * `search:read`, the import on `lists:write`). Nothing else writes: no settings
 * call, no publishing switch, no BingeCat Stremio addon (see
 * [BingeCatConfig.SCOPES] for exactly what is asked).
 *
 * Three structural rules, each answering a specific failure:
 *
 *  - **Every data path is the explicit `/api/v1/profiles/{id}/…` form.** The
 *    root routes follow BingeCat's active profile, which is whatever the
 *    account last opened in a browser - so they are absent from
 *    [BingeCatApiService] entirely.
 *  - **No mapping, no request.** An unmapped profile returns null without
 *    touching the network, which is what keeps a kids profile from ever
 *    inheriting Profile 1's BingeCat rows.
 *  - **A failure never empties the section.** The last good snapshot survives a
 *    429, a network fault or a rejected token; the caller cannot tell a stale
 *    list from a fresh one because both are the viewer's own list.
 */
/**
 * Why one history write ended, for the caller that has to decide what becomes
 * of the play.
 *
 * [submitHistory] answers the Boolean the players need ("attempted and failed");
 * [BingeCatRepository.flushPendingHistory] needs the difference this enum keeps,
 * because the two non-landing answers that are NOT failures must keep their
 * queue entry without spending an attempt on it: a replay of a play the server
 * refuses for scope, or one that arrives while the mapping is gone, is worth
 * trying again later - a replay that failed is not (spec audit 2026-11-18, Data
 * M2).
 */
internal enum class BingeCatWriteOutcome {
    /** The server took it. */
    LANDED,

    /** No request was made and none can be until something changes. */
    NOTHING_ATTEMPTED,

    /** 403 on a grant that still CLAIMS `history:write`: refused server-side. */
    REFUSED_SCOPE,

    /** A request was made (or tried) and did not land. */
    FAILED
}

class BingeCatRepository private constructor(private val context: Context?) {

    private val TAG = "BINGECAT_REPO"

    companion object {
        /** Revalidate at most once per half hour per profile (spec F3). */
        const val CACHE_TTL_MS = 30L * 60L * 1_000L

        /**
         * How long a FAILED refresh keeps the next caller away (2026-11-21,
         * rule 3; widened to one cache window by spec 2026-11-30, F3).
         *
         * The park is the server's instruction and lives in seconds; this is
         * ours, and it exists for the failures that carry no park at all - a
         * timeout, a dropped connection, a 5xx. Without it the only thing that
         * stopped a re-fire was the read park, so a refresh that failed for any
         * OTHER reason was retried by the very next caller: Home's rails, then
         * Library, then the picker, then the next rail, each paying the whole
         * four-leg fan-out to learn the same thing.
         *
         * Five minutes was set when a failed walk was rare. On a 429-prone
         * account it scheduled up to twelve doomed ~30-page walks an hour; the
         * 07:24 field paste counted ten walks / 297 pages in 39 minutes with
         * `historyCached=0`. One cache window cuts that to two attempts, and
         * each of those now resumes its predecessor's pages instead of starting
         * over, so the burn falls twice over.
         *
         * The cost, stated plainly: automatic recovery after the rate limit
         * clears is delayed up to 30 minutes - the next caller inside the
         * window gets the last complete walk or null. The viewer's explicit
         * refresh still bypasses this - a forced read skips `failedRecently` - so
         * there is always a manual override; only the automatic path stops
         * re-spending pages into a limit the server already named.
         */
        const val FAILURE_BACKOFF_MS = CACHE_TTL_MS

        /**
         * How often a pair the marker calls refused may be re-attempted
         * (2026-12-06).
         *
         * Hours, not "on every read": the marker exists so a dead grant is not
         * spent once per Home rail, and six hours keeps that promise while still
         * letting a TV that stays on for a week recover from a fault that arrived
         * at renewal time. The field paste that asked for this was captured days
         * after the connection stopped, on a process that had made no attempt at
         * all.
         *
         * Spelled as six times an hour rather than `6 * 60 * 60 * 1_000`, which
         * would read more naturally: BingeCatRequestVolumeContractTest forbids
         * this repository from carrying a 60-minute window for the history walk
         * (F1.1), and it matches the substring, not the meaning. The number is
         * the same six hours either way.
         */
        private const val REFUSED_RETRY_INTERVAL_MS = 6L * 3_600_000L

        private val companionRefusedRetryAtMs = AtomicLong(0L)

        /** A newer pair or an unlocked ring just made recovery possible; do not wait out 6h. */
        internal fun resetRefusedRetry() {
            companionRefusedRetryAtMs.set(0L)
        }

        private const val PAGE_SIZE = 100

        /**
         * How long a paged read waits before its next page (2026-12-13, F5).
         *
         * The same 1.5s the history walk now keeps between pages, for the same
         * measured reason: the 17:28 paste's `pages=55 outcome=failed` and the
         * 19:55 paste's `listRowsBackoff=2` are one per-minute ceiling met by
         * two different loops. See [pacePage].
         */
        private const val LIST_PAGE_PAUSE_MS = 1_500L

        /** Public-list discovery pages: the contract's own SearchLimit ceiling. */
        private const val PUBLIC_LIST_PAGE_SIZE = 50

        /**
         * A hard ceiling on any paged walk, so a bad header cannot spin.
         *
         * Fifty pages at [PAGE_SIZE] is 5,000 entries (spec audit 2026-11-18,
         * Library L1). Ten was the old ceiling, i.e. 1,000 - and `listRows`
         * answers null when the ceiling stops it, which every caller draws as
         * `orEmpty()`: a large list therefore appeared EMPTY, not short. Raising
         * the ceiling puts real-world lists (a long watchlist is hundreds, not
         * thousands) fully inside the walk; what remains past 5,000 is still
         * reported as unavailable rather than as an empty list.
         */
        private const val MAX_PAGES = 50

        /**
         * The watched-history walk's own ceiling, in pages of [PAGE_SIZE].
         *
         * It WAS [MAX_PAGES], and the 2026-12-10 fire-stick paste is why it is
         * not: `bingecat walk: pages=50 outcome=truncated resumed=1 parked=0
         * cached=0` on a build whose held place had just been made resumable,
         * beside `local: 6946 watched-cache`. The walk spent its whole budget,
         * was refused as a timeline (m24), and held a place that sits exactly on
         * the ceiling - so no attempt can advance it, and this account has never
         * had a cached history: nothing BingeCat-sourced reaches Home or Detail.
         *
         * A ceiling is a guard against a cursor that never ends, not a claim
         * about how much history an account has. Ten thousand entries clears a
         * real account with room over while still stopping a bad header. The
         * list walks keep [MAX_PAGES]: their pages are half the size, and a list
         * that long is not a thing.
         */
        private const val HISTORY_WALK_MAX_PAGES = 100

        /** Refresh this long before the token actually expires. */
        private const val EXPIRY_SKEW_MS = 60_000L

        /**
         * Attempts to persist a pair the server has just MINTED (F4, 2026-11-27).
         *
         * Two, with [MINTED_PAIR_RETRY_MS] between them: a refresh has already
         * consumed the old refresh token by the time this runs, so a store write
         * that fails once has left this device holding the only live pair in the
         * world and no durable copy of it - the previous code returned null as if
         * the refresh itself had failed, and the next call then presented a
         * consumed token.
         */
        private const val MINTED_PAIR_SAVE_ATTEMPTS = 2

        /** How long to wait before re-attempting the save of a minted pair. */
        private const val MINTED_PAIR_RETRY_MS = 150L

        /** Bounded recovery after a refused refresh: pull + re-read window. */
        internal const val BINGECAT_REFRESH_RECOVERY_PULL_TIMEOUT_MS = 2_500L
        internal const val BINGECAT_REFRESH_RECOVERY_WAIT_MS = 600L
        internal const val BINGECAT_REFRESH_RECOVERY_ATTEMPTS = 5

        @Volatile
        private var instance: BingeCatRepository? = null

        fun getInstance(context: Context? = null): BingeCatRepository =
            instance ?: synchronized(this) {
                instance ?: BingeCatRepository(context?.applicationContext).also { instance = it }
            }
    }

    internal val store: BingeCatTokenStore get() = BingeCatTokenStore(context)

    /** Profile active when a connect flow starts; the flow pins this value. */
    private fun flowProfileId(): String? =
        context?.let { ProfileStorage.activeProfileId(it) }
            ?: com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
                ?.let { ProfileStorage.activeProfileId(it) }

    internal val mapping = BingeCatProfileMap(context)

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    /**
     * The durable queue behind [flushPendingHistory] (spec audit 2026-11-18,
     * Data M2). Lazy: a profile that never writes a completion never pays for
     * the file read.
     */
    internal val pendingHistory by lazy { BingeCatPendingHistory(context, moshi) }

    /**
     * Serialises favorites replays, and remembers a trigger that arrived while
     * one was running (spec 2026-11-29, audit G11). The doors are frequent - a
     * press, every Home resume, a reconnect - so two passes must not interleave
     * over the same entries.
     */
    private val favoritesFlushMutex = Mutex()

    private val favoritesFlushAgain = java.util.concurrent.atomic.AtomicBoolean(false)

    private val service: BingeCatApiService by lazy {
        val client = BaseHttpClient.get().newBuilder()
            .addInterceptor(BingeCatHeadersInterceptor())
            .build()
        Retrofit.Builder()
            .baseUrl(BingeCatConfig.BASE_URL)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(BingeCatApiService::class.java)
    }

    /**
     * Serializes refreshes.
     *
     * BingeCat rotates both token values on a refresh, so two callers that both
     * saw the expiry window open would POST the same refresh token; the loser's
     * save then overwrites the winner's fresh pair and the grant can be
     * revoked. The due-check is repeated inside the lock for that reason.
     */
    private val refreshMutex = Mutex()

    /** When this process last re-attempted a pair the marker calls refused. */
    private val refusedRetryAtMs get() = companionRefusedRetryAtMs

    /**
     * Claims the one re-attempt a refused pair may make in this window.
     *
     * The first call after a process start always wins (the field case); after
     * that a genuinely revoked grant costs one refresh attempt per window rather
     * than one per screen.
     */
    private fun claimRefusedRetry(nowMs: Long): Boolean {
        val last = refusedRetryAtMs.get()
        if (last != 0L && nowMs - last < REFUSED_RETRY_INTERVAL_MS) return false
        return refusedRetryAtMs.compareAndSet(last, nowMs)
    }

    /**
     * A pair the server minted and the store refused (F4).
     *
     * Held here - and retried on the next BingeCat call - because the pair is
     * the ONLY live one once a refresh has consumed its predecessor, so losing it
     * is losing the session. Kept in memory rather than only retried in place so
     * a store that fails for a few seconds (a re-keying KeyStore, a full disk)
     * does not outlive the grant.
     */
    @Volatile
    private var unsavedMintedPair: BingeCatToken? = null

    private val cacheMutex = Mutex()

    /**
     * Serialises watched-history walks (F1.2), separately from [cacheMutex].
     *
     * The same shape as the snapshot's lock - the walk re-checks the cache and
     * the park inside it, so the losers of a race read the walk rather than pay
     * for another - but its own instance: a walk must not queue behind a
     * snapshot refresh's four legs (which can take a timeout each), and a
     * snapshot read must not queue behind a 50-page walk.
     */
    private val watchedHistoryMutex = Mutex()

    /**
     * The watched-history walk's paging policy and its in-memory place (F1-F3).
     *
     * One instance per repository, so the Home build's two legs and every other
     * screen share the partial walk as well as the completed one.
     */
    private val watchedHistoryWalk = BingeCatHistoryWalk(maxPages = HISTORY_WALK_MAX_PAGES)

    /**
     * The page count of the prefix last written to disk (2026-12-02).
     *
     * The prefix is re-written only when a walk lands MORE pages than the record
     * already has: a walk held at the ceiling keeps its page count, and its
     * attempts would otherwise re-encode the same five thousand rows on every
     * caller. Reset with the prefix itself, so a fresh walk starts writing again.
     */
    @Volatile
    private var watchedPrefixPages = 0

    /**
     * The snapshot and per-list rows that survive a launch (2026-11-21).
     *
     * Lazy for the same reason [pendingHistory] is: a profile that never reads
     * BingeCat never pays for the file.
     */
    internal val diskCache by lazy { BingeCatCache(context) }

    @Volatile
    private var cached: BingeCatSnapshot? = null

    /**
     * The last good watched-history WALK, in memory (F1, 2026-11-30).
     *
     * The one uncached tracker read in the app before this: a Home build walked
     * the profile's whole watched timeline twice (Continue Watching's leg and the
     * Upcoming one), each visit to Detail/Library/calendar walked it again, and
     * nothing stopped a failed walk from being re-walked by the very next caller.
     * It now follows the snapshot's three rules - [CACHE_TTL_MS] memory + disk,
     * a failed walk served from the last good one, and one shared walk per window
     * - because the rails that consume it already tolerate exactly that much
     * staleness (`snapshot()` serves them at 30 min).
     *
     * The record carries the mapping and app profile it was walked for, and the
     * disk record carries the token fingerprint; a re-mapped profile or a
     * reconnected account therefore never inherits somebody else's timeline.
     */
    @Volatile
    private var cachedWatchedHistory: BingeCatCache.CachedWatchedHistory? = null

    /** F5 (smoothness round 2): stale-while-revalidate single-flight guards. */
    private val snapshotRevalidating = AtomicBoolean(false)
    private val watchedHistoryRevalidating = AtomicBoolean(false)

    /** Bumped by a landed local write so an in-flight walk cannot overwrite it. */
    private val watchedHistoryGeneration = AtomicLong(0L)

    private val _watchedHistoryUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits after a background revalidation completes; Home republishes on it. */
    val watchedHistoryUpdates = _watchedHistoryUpdates.asSharedFlow()

    /**
     * A viewer's explicit refresh, waiting for the next read of each kind (F1.5).
     *
     * The app has no per-tracker refresh control, so Home's RETRY - the one
     * refresh press a viewer has - asks for live reads on both of BingeCat's
     * cached reads. A request is consumed by the read it applies to, so a press
     * costs one walk and one snapshot refresh rather than one per screen that
     * happens to ask next.
     */
    @Volatile
    private var freshWatchedHistoryRequested: Boolean = false

    @Volatile
    private var freshSnapshotRequested: Boolean = false

    /**
     * Drops the memory copy and everything on disk.
     *
     * A session or mapping change means the stored rows were read for somebody
     * else - another account's token, or the same app profile mapped to a
     * different BingeCat profile - so neither the snapshot nor a list's rows nor
     * the walked timeline may survive it (spec F2's Mom trap, one layer further
     * down than the memory copy the guards already covered).
     */
    /** C3: the favorites membership cache is stale after a rating-driven write. */
    internal fun invalidateFavoritesRead() {
        forgetCache()
    }

    private fun forgetCache() {
        cached = null
        cachedWatchedHistory = null
        diskCache.clear()
    }

    /**
     * Drops the snapshot but keeps the rows - a write that changed the account's
     * HISTORY.
     *
     * The next Library open must re-read to badge the play that was just
     * written, which is why the memory copy went here before 2026-11-21. What a
     * play does not change is what a list CONTAINS, so the rows stay and the
     * pinned rails do not go back to one paged walk per Home load.
     */
    private fun forgetSnapshot() {
        cached = null
        diskCache.clearSnapshot()
    }

    /**
     * Drops the WALKED TIMELINE - a write that changed the account's history.
     *
     * The F1.4 analogue of [forgetSnapshot], and the reason a just-watched
     * episode shows up on the next Home build instead of up to 30 minutes later:
     * a landed local write is the one event that makes this device's cached walk
     * wrong. Only a landed write calls it (a failed or parked one did not change
     * the account, and a queued replay invalidates when its own attempt lands);
     * the snapshot and the list rows stay, because a play changes neither.
     */
    private fun forgetWatchedHistory() {
        watchedHistoryGeneration.incrementAndGet()
        // The partial walk is the same account's timeline, so a landed write
        // invalidates its place for the same reason it invalidates the completed
        // one: the resumed walk must re-read the pages the write moved. All three
        // go together, or a resume would serve the pre-write pages.
        cachedWatchedHistory = null
        watchedHistoryWalk.forget()
        diskCache.clearWatchedHistory()
        // The prefix is the same timeline's newest pages, so the write that makes
        // the completed walk wrong makes it wrong too: it must not answer a title
        // with a set that predates the episode just recorded.
        diskCache.clearWatchedPrefix()
        watchedPrefixPages = 0
    }

    /**
     * The viewer's explicit refresh of BingeCat's reads (F1.5).
     *
     * Called from the one refresh press the UI has (Home's RETRY). Each cached
     * read - the walked timeline and the snapshot - consumes its own request, so
     * the press forces a live read of both without turning the TTLs off: the
     * next ordinary caller inside the window still reads the cache, and the two
     * Home legs that fire together still share ONE forced walk through
     * [watchedHistoryMutex].
     *
     * A request made while the read leg is parked is spent on the cached answer,
     * not held: the park is the server's instruction, and no press may bypass it
     * (see [authorizedBody]'s gate).
     */
    fun requestFreshReads() {
        freshWatchedHistoryRequested = true
        freshSnapshotRequested = true
    }

    private fun takeFreshWatchedHistoryRequest(): Boolean {
        if (!freshWatchedHistoryRequested) return false
        freshWatchedHistoryRequested = false
        return true
    }

    private fun takeFreshSnapshotRequest(): Boolean {
        if (!freshSnapshotRequested) return false
        freshSnapshotRequested = false
        return true
    }

    // ── Connection state ─────────────────────────────────────────────────

    fun isConfigured(): Boolean = BingeCatConfig.isConfigured

    /**
     * Whether this profile holds a session it can actually CALL with.
     *
     * The session is the account's (spec F1): [store] answers from the shared
     * account session first and falls back to this profile's own copy, so every
     * profile of one BingeCat account reaches the profile list off ONE QR.
     *
     * A stored pair the server has already refused is not a connection: it is
     * the state that produced `connected=yes ... last_error=no-token` while the
     * Library sat empty (field report, build 253). [store]'s refusal marker is
     * what separates the two, and recording it here is what keeps the
     * diagnostics line and every gate reading the same fact.
     *
     * The needs-reapproval flag is re-derived on the same read, from the store
     * rather than from the last attempt, so a session that comes back (a
     * reconnect, a successful refresh, an adopted account copy) clears it
     * without anything else having to remember to.
     */
    fun hasToken(): Boolean {
        // `present` is the store's answer on its own, so the paste can tell a
        // REFUSED pair from a store with no pair at all (2026-12-06); `usable` is
        // the connection question, unchanged.
        val present = store.read() != null
        val usable = present && !store.needsReconnect()
        val reconnect = needsReconnect()
        BingeCatTrace.recordSession(usable)
        BingeCatTrace.recordPair(present, reconnect, store.refusedSinceMs())
        BingeCatTrace.recordNeedsReconnect(reconnect)
        // F5 (2026-11-27): the mapping is read for the TRACE whether or not this
        // device can call. It used to be recorded only as a side effect of the
        // `usable` branch below, so a cold restart with a refusal marker showed
        // `mapped=unmapped` - and that read as "the disconnect cleared the
        // mapping" on the incident paste, when the mapping was intact on disk all
        // along. Diagnostics must not be able to say that again.
        BingeCatTrace.recordMapping(mapping.mappedProfileId(), mapping.mappedProfileName())
        BingeCatTrace.recordNeedsReapproval(
            reconnect || (
                usable && mappedProfileId() != null &&
                    (!hasWriteScope() || !hasListsWriteScope())
                )
        )
        return usable
    }

    /**
     * The READ gates' way out of a refused pair (2026-12-13).
     *
     * `hasToken()` is a read, and every read gate returned on it: once a refusal
     * marker was set, `snapshot()` and the probes answered "not connected"
     * BEFORE the one call that can clear it. So a pair the account copy could
     * have replaced with a live one stayed refused until the viewer scanned a
     * new QR code - the `pair=refused ... needs_reconnect=yes` paste that comes
     * back about once a week, every time BingeCat's access token expires and one
     * of the devices wins the rotation.
     *
     * One attempt, and only for a refusal: [ensureFreshToken] adopts the
     * account's newer pair when a sibling has rotated it, and the refusal retry
     * is already bounded by [claimRefusedRetry] - the first call of a process,
     * then one per six hours. A grant that really is revoked still lands in
     * [refuseSession], so the reconnect state stays honest.
     */
    private suspend fun tokenOrRecoverRefusal(): Boolean {
        if (hasToken()) return true
        if (!store.needsReconnect()) return false
        ensureFreshToken()
        val usable = hasToken()
        if (usable) {
            BingeCatTrace.recordSession(true)
            BingeCatTrace.recordError(BingeCatRefreshRecovery.RECOVERED)
            com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        }
        return usable
    }

    /**
     * Whether BingeCat needs the viewer to run the connect flow again.
     *
     * Two shapes, one answer: the store is EMPTY while this profile is mapped to
     * a BingeCat profile (the credential is gone and only a fresh grant brings
     * the lists back), or the store holds a pair the server REFUSED (a 401 we no
     * longer delete on - see [BingeCatTokenStore.markNeedsReconnect]).
     *
     * A profile that never connected and never mapped is not in this state, and
     * neither is a deliberate disconnect (that clears the mapping and leaves the
     * tombstone): both must stay quiet rather than asking for a reconnect. The
     * plain store read, NOT [hasToken], so the two facts cannot recurse into each
     * other.
     */
    fun needsReconnect(): Boolean {
        if (!isConfigured()) return false
        val refused = store.needsReconnect()
        val noSession = store.read() == null
        if (!refused && !noSession) return false
        return refused || mappedProfileId() != null
    }

    fun accountScope(): String? = store.scope()

    /**
     * The session changed underneath this repository - it arrived from the
     * account (see [com.kennyb1201.kbstream.data.sync.BingeCatAuthRules]).
     *
     * Only the cached snapshot goes: it was read with the previous token. The
     * mapping is this profile's own choice and stays, and the viewer's library,
     * history and resume rows are not BingeCat's to touch.
     */
    fun onSyncedSessionChanged() {
        forgetCache()
        // A newer-generation account pair landed: a refused-pair retry must not
        // wait out the old six-hour bound before it can try the new pair.
        refusedRetryAtMs.set(0L)
        // A session that just changed is a pinned rail's evidence changing with
        // it (spec 2026-12-10, F4); the loader re-runs rather than waiting for
        // the viewer to leave Home and come back.
        com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        // The same honesty the gates use: a refused pair the applier left in
        // place is not a connection, and the screen must not read as one.
        val present = store.read() != null
        val reconnect = needsReconnect()
        BingeCatTrace.recordSession(present && !store.needsReconnect())
        BingeCatTrace.recordPair(present, reconnect, store.refusedSinceMs())
        BingeCatTrace.recordNeedsReconnect(reconnect)
    }

    /**
     * The MAPPING changed underneath this repository - it arrived from the
     * account (see [com.kennyb1201.kbstream.data.sync.BingeCatProfileMapRules]).
     *
     * Only the cached snapshot goes: it was read for the PREVIOUS BingeCat
     * profile, and its own `mappedId` guard would keep refusing to serve it
     * anyway - clearing it just makes the next read the new profile's. The
     * session, the local library and the watched markers are not touched.
     */
    fun onSyncedMappingChanged() {
        forgetCache()
        com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        BingeCatTrace.recordMapping(mapping.mappedProfileId(), mapping.mappedProfileName())
    }

    fun mappedProfileId(): Long? = mapping.mappedProfileId()?.also { id ->
        BingeCatTrace.recordMapping(id, mapping.mappedProfileName())
    }

    fun mappedProfileName(): String? = mapping.mappedProfileName()

    /**
     * True when [mediaType]/[imdbId]/[tmdbId] is on the mapped profile's
     * watchlist according to the LAST READ (spec F2's membership rule).
     *
     * False while nothing is cached, and false for a different mapping: a stale
     * account's rows must never answer for this one, the same rule the snapshot
     * itself enforces. And the same profile refusal its sibling
     * ([favoritesContains]) has always had: BingeCat's mapping is account-wide,
     * so a snapshot read under another app profile still carries that profile's
     * rows. No in-app caller asks today, which is exactly when a trap like that
     * gets walked into.
     */
    fun watchlistContains(mediaType: String, imdbId: String?, tmdbId: Int?): Boolean {
        val snapshot = cached ?: return false
        val mapped = mappedProfileId() ?: return false
        if (snapshot.mappedId != mapped) return false
        val active = context?.let { ProfileStorage.activeProfileId(it) }
        if (snapshot.profileId != active) return false
        return snapshot.watchlist.any { row -> row.matches(mediaType, imdbId, tmdbId) }
    }

    /**
     * True when [mediaType]/[imdbId]/[tmdbId] is on the mapped profile's
     * BingeCat FAVORITES according to the LAST READ - the thumbs' membership
     * rule (the favorites spec's F3, matched by TMDB or IMDb id).
     *
     * The sibling of [watchlistContains] over the snapshot's `saved` rows (the
     * `sync/favorites` read), with the same two refusals: false while nothing is
     * cached, and false for a different mapping, because a stale account's rows
     * must never light a thumb on this one.
     *
     * One refusal more than its sibling, because this answer paints a page: the
     * snapshot must also belong to the app profile on screen now. BingeCat's
     * mapping is account-wide, so a snapshot read under another profile still
     * carries that profile's Favorites - and a thumb lit from it would be another
     * profile's saved title on this one's Detail page (the same rule
     * [snapshot] already applies to its own cache).
     */
    fun favoritesContains(mediaType: String, imdbId: String?, tmdbId: Int?): Boolean {
        val snapshot = cached ?: return false
        val mapped = mappedProfileId() ?: return false
        if (snapshot.mappedId != mapped) return false
        val active = context?.let { ProfileStorage.activeProfileId(it) }
        if (snapshot.profileId != active) return false
        return snapshot.saved.any { row -> row.matches(mediaType, imdbId, tmdbId) }
    }

    /**
     * Whether the cached snapshot can answer "is this title on Favorites" for
     * THIS profile and mapping (spec 2026-11-29, audit G11).
     *
     * [favoritesContains] answers `false` for every reason a snapshot is unusable
     * as well as for a title that is genuinely absent, and the favorites drain
     * must tell those apart: "already gone" is what lets a queued REMOVE drop,
     * while an unusable snapshot must send the write rather than guess. So this
     * repeats the same three checks and answers null - UNKNOWN - instead of a
     * confident false when any of them fails.
     */
    private fun favoritesMembership(
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?
    ): Boolean? {
        val snapshot = cached ?: return null
        val mapped = mappedProfileId() ?: return null
        if (snapshot.mappedId != mapped) return null
        val active = context?.let { ProfileStorage.activeProfileId(it) }
        if (snapshot.profileId != active) return null
        return snapshot.saved.any { row -> row.matches(mediaType, imdbId, tmdbId) }
    }

    /** True when this profile may make a data request at all. */
    fun isReady(): Boolean = isConfigured() && hasToken() && mappedProfileId() != null

    /**
     * Whether the stored grant carries `history:write` (step 2's gate 2).
     *
     * A step-1 grant - the three read scopes - never gains the write scope
     * silently: OAuth only widens on a fresh approval. The tracker therefore
     * reads this instead of attempting a write that would earn a 403, and the
     * connect screen turns it into the re-connect prompt.
     */
    fun hasWriteScope(): Boolean = BingeCatWriteRules.hasWriteScope(store.scope())

    /**
     * Whether the stored grant carries `lists:write` (step 3's gate).
     *
     * Its own gate, not a second reading of [hasWriteScope]: a step-2 grant has
     * `history:write` and not this one, and asking the wrong question would turn
     * a working tracker into a 403 (or hide a fixable state).
     */
    fun hasListsWriteScope(): Boolean =
        BingeCatWriteRules.hasListsWriteScope(store.scope())

    /** True when saving can go out: connected, mapped, and granted `lists:write`. */
    fun canSave(): Boolean = isReady() && hasListsWriteScope()

    /**
     * True when the thumbs' favorites leg can go out - the same gate as saving,
     * deliberately read through the same function.
     *
     * Favorites is a saved-list kind on the same two routes and the contract
     * asks `lists:write` for both, so a second scope question here would be a
     * second answer to one fact. An unmapped profile, no token, or a step-1/2
     * grant all answer false: the thumbs then stay local-only, silently, which
     * is the spec's own outcome for each.
     */
    fun canFavorite(): Boolean = canSave()

    /**
     * True while this profile is connected and mapped but the grant cannot
     * write one of the two legs: the one state that needs a re-approval, and the
     * only one the connect screen prompts for (never for unmapped or
     * disconnected).
     *
     * Either missing scope counts, because the reconnect fixes both at once: a
     * step-1 grant cannot record plays OR save, a step-2 grant cannot save, and
     * the screen must not claim the connection is fully working in either case.
     */
    fun needsReapproval(): Boolean =
        isConfigured() && !needsReconnect() && hasToken() && mappedProfileId() != null &&
            (!hasWriteScope() || !hasListsWriteScope())

    // ── Device flow ──────────────────────────────────────────────────────

    /**
     * Issues a device code.
     *
     * A rejection is reported with its own reason: `invalid_scope` means the
     * developer app is not allowed v1's scopes (an app-level setting, named in
     * the message), `invalid_client` means the build's client id is wrong, and
     * anything else is the server's own error text - never a bare "failed".
     */
    suspend fun requestDeviceCode(): BingeCatCodeResult {
        if (!isConfigured()) {
            return BingeCatCodeResult.Failed(
                BingeCatCodeFailure(
                    "This build has no BingeCat client id, so BingeCat cannot be " +
                        "connected. Set BINGECAT_CLIENT_ID for the build and reinstall."
                )
            )
        }
        val response = runCatchingCancellable {
            service.requestDeviceCode(
                BingeCatDeviceCodeRequest(
                    clientId = BingeCatConfig.clientId,
                    scope = BingeCatConfig.SCOPES
                )
            )
        }.getOrNull() ?: return BingeCatCodeResult.Failed(
            BingeCatCodeFailure("Could not reach BingeCat. Check the connection and try again.")
        )
        val body = response.body()
        // Locals rather than property reads: the DTO's properties cannot be
        // smart-cast from another module's class.
        val deviceCode = body?.deviceCode?.takeIf { it.isNotBlank() }
        val userCode = body?.userCode?.takeIf { it.isNotBlank() }
        if (response.isSuccessful && body != null && deviceCode != null && userCode != null) {
            return BingeCatCodeResult.Issued(
                BingeCatDeviceCode(
                    deviceCode = deviceCode,
                    userCode = userCode,
                    verificationUrl = body.verificationUrl?.takeIf { it.isNotBlank() }
                        ?: BingeCatConfig.ACTIVATE_URL,
                    expiresInSeconds = body.expiresInSeconds.coerceAtLeast(60),
                    intervalSeconds = body.intervalSeconds.coerceAtLeast(1)
                )
            )
        }
        val error = oauthError(response)
        BingeCatTrace.recordError(
            when (error) {
                "invalid_scope" -> "invalid-scope"
                "invalid_client", "unauthorized_client" -> "401"
                else -> "http:${response.code()}"
            }
        )
        val message = when (error) {
            "invalid_scope" -> BingeCatDeviceFlowRules.scopeRejectionMessage()
            "invalid_client", "unauthorized_client" ->
                "BingeCat rejected this app's client id. Reinstall a build with a " +
                    "working client id, or check the app on BingeCat's developer page."
            else -> error?.let { "BingeCat could not issue a code ($it)." }
                ?: "BingeCat could not issue a code (HTTP ${response.code()})."
        }
        return BingeCatCodeResult.Failed(BingeCatCodeFailure(message))
    }

    /**
     * One poll of the device code, and the persistence of what it grants.
     *
     * A 200-with-token is TERMINAL: BingeCat consumes the code at exchange, so
     * re-polling it can only read `expired_token`. The token is therefore saved
     * the moment the response is in, before anything else, and a save failure
     * is its own outcome ("approved, but could not be kept") rather than a
     * retry - the same rule [com.kennyb1201.kbstream.data.trakt.TraktPollExchange]
     * states for Trakt.
     */
    suspend fun pollOnce(
        deviceCode: String,
        elapsedSeconds: Long,
        expiresInSeconds: Int,
        intervalSeconds: Int,
        profileId: String? = flowProfileId()
    ): BingeCatPollResult = ProfileBinding.withProfile(profileId) {
        val response = runCatchingCancellable {
            service.pollDeviceToken(
                BingeCatDeviceTokenRequest(
                    code = deviceCode,
                    clientId = BingeCatConfig.clientId
                )
            )
        }.getOrNull() ?: return@withProfile BingeCatPollResult(
            BingeCatDeviceFlowRules.Poll.FAILED,
            message = "Could not reach BingeCat."
        )
        val body = response.body()
        val error = body?.error ?: oauthError(response)
        val state = BingeCatDeviceFlowRules.poll(
            statusCode = response.code(),
            hasToken = !body?.accessToken.isNullOrBlank(),
            elapsedSeconds = elapsedSeconds,
            expiresInSeconds = expiresInSeconds,
            error = error
        )
        val retryAfter = response.headers()["Retry-After"]?.toLongOrNull()
        if (state != BingeCatDeviceFlowRules.Poll.APPROVED) {
            if (state == BingeCatDeviceFlowRules.Poll.SCOPE_REJECTED) {
                BingeCatTrace.recordError("invalid-scope")
            }
            return@withProfile BingeCatPollResult(
                state = state,
                message = when (state) {
                    BingeCatDeviceFlowRules.Poll.SCOPE_REJECTED ->
                        BingeCatDeviceFlowRules.scopeRejectionMessage()
                    BingeCatDeviceFlowRules.Poll.EXPIRED ->
                        "That code expired. Generate a new one."
                    BingeCatDeviceFlowRules.Poll.DENIED ->
                        "BingeCat approval was declined."
                    BingeCatDeviceFlowRules.Poll.MISCONFIGURED ->
                        "BingeCat rejected this app's client id."
                    else -> null
                },
                retryAfterSeconds = retryAfter
                    ?: if (state == BingeCatDeviceFlowRules.Poll.SLOW_DOWN) {
                        BingeCatDeviceFlowRules.slowedIntervalSeconds(intervalSeconds).toLong()
                    } else {
                        null
                    }
            )
        }
        val granted = body ?: return@withProfile BingeCatPollResult(
            BingeCatDeviceFlowRules.Poll.FAILED,
            message = "BingeCat approved the code but sent no token."
        )
        val token = BingeCatToken(
            accessToken = granted.accessToken.orEmpty(),
            refreshToken = granted.refreshToken,
            expiresAtEpochMillis = BingeCatDeviceFlowRules.expiresAtEpochMillis(
                createdAtEpochSeconds = granted.createdAtEpochSeconds,
                expiresInSeconds = granted.expiresInSeconds,
                nowMs = System.currentTimeMillis()
            ),
            scope = granted.scope,
            // F3: a fresh grant is NEWER than anything this device could be
            // holding (a dead pair from a previous grant), so it is minted one
            // past the newest pair in sight - otherwise a sibling would refuse
            // the reconnect it is being handed.
            generation = store.nextGeneration()
        )
        try {
            store.save(token)
            // A new grant is a new read: the snapshot held by the lost (or
            // refused) session must not keep the Library empty for a TTL after
            // the viewer reconnects (spec F3).
            forgetCache()
            BingeCatTrace.recordSession(true)
            // A fresh grant is the way OUT of a reconnect state, so the two
            // flags are cleared by the save that just retired the marker.
            BingeCatTrace.recordNeedsReconnect(false)
            BingeCatTrace.recordNeedsReapproval(false)
            // Cross-device sync: share the new session so a sibling comes up
            // already connected (see [com.kennyb1201.kbstream.data.sync.BingeCatAuthRules]).
            // Only a session that actually reached this device is worth
            // publishing.
            publishAuthToSync()
            // A fresh grant is a (re)connect: the favorites queue may now be
            // allowed to write, and a re-approval keeps the mapping so nothing
            // else would ask it to drain (spec 2026-11-29, audit G11).
            schedulePendingFavoritesFlush()
            BingeCatPollResult(BingeCatDeviceFlowRules.Poll.APPROVED)
        } catch (error: Exception) {
            BingeCatPollResult(
                BingeCatDeviceFlowRules.Poll.APPROVED,
                saveError = "BingeCat approved the app, but the token could not be " +
                    "saved on this device (${error.javaClass.simpleName})."
            )
        }
    }

    /**
     * The account's profiles, for the mapping step. Null when the read failed.
     *
     * A SUCCESSFUL fetch is also the mapping's only proof of life (spec F3): the
     * mapping is a BingeCat id, and a profile deleted on the account leaves it
     * pointing at nothing - `isReady()` true, every read a 404, and the picker's
     * own list showing the truth. So the mapped id is checked here, after a
     * listing that actually came back.
     *
     * One deliberate refusal: a fetch that returns NO profiles at all does not
     * count as "omits the id". An account always has at least one profile, so an
     * empty list is a server state rather than a fact about the mapping, and
     * clearing (and publishing a tombstone) on it would unmap a healthy profile
     * on a transient answer. A failed read (`null`) never reaches this check at
     * all: a failure is not evidence the profile is gone.
     */
    suspend fun profiles(): List<BingeCatProfile>? {
        val body = authorizedBody { auth -> service.profiles(auth) } ?: return null
        val profiles = body.profiles.filter { (it.id ?: 0L) > 0L }
        val mapped = mappedProfileId()
        if (profiles.isNotEmpty() && mapped != null && profiles.none { it.id == mapped }) {
            clearStaleMapping()
        }
        return profiles
    }

    /**
     * The mapped BingeCat profile is gone from the account.
     *
     * The same clearing a deliberate unmap does, and it publishes the same
     * tombstone: leaving the dead id in the account's row would hand it to every
     * sibling that syncs before its own profile fetch, and each of them would
     * re-adopt a profile the account no longer has. A blank that is not
     * tombstoned is not an option ("never publish a blank"), and the row is
     * per KBStream profile, so nothing but this profile's mapping moves.
     */
    private fun clearStaleMapping() {
        mapping.clear()
        forgetCache()
        BingeCatTrace.recordMapping(null, null)
        PrefsPayloadBuilder.recordBingeCatMappingChanged(context, cleared = true)
        publishMappingToSync()
    }

    /**
     * Files this KBStream profile's choice of BingeCat profile.
     *
     * The mapping is no longer device-local: it publishes as soon as it is made,
     * because the bulk push only runs on sign-in / "Sync now" and a viewer who
     * maps a profile on the TV expects the phone to read it without a re-select
     * (and without waiting for a full sync). Re-mapping publishes too - the new
     * choice is what carries the newer stamp, which is what lets a sibling tell
     * it from a stale row.
     */
    fun setMappedProfile(profile: BingeCatProfile) {
        // Nothing landed, so nothing is published: re-asserting the PREVIOUS id
        // as the new choice would silently undo the viewer's pick on every
        // sibling. (A profile with no usable id cannot be stored; the picker
        // already filters those out, and this is the one place that decides.)
        if (!mapping.set(profile)) return
        BingeCatTrace.recordMapping(profile.id, profile.name)
        forgetCache()
        PrefsPayloadBuilder.recordBingeCatMappingChanged(context, cleared = false)
        publishMappingToSync()
        // A mapping is what makes a write addressable at all, so the moment one
        // is stored is a (re)connect door for the favorites queue (spec
        // 2026-11-29, audit G11): thumbs pressed before the picker was answered
        // are owed to the profile just chosen.
        schedulePendingFavoritesFlush()
    }

    /**
     * Revokes the grant, drops the session and clears the mapping.
     *
     * Local data is not touched: the viewer's My List, watch history and resume
     * rows are theirs, and BingeCat's rows leave the Library only because they
     * are remote data with nothing left to read them from.
     *
     * A deliberate disconnect is the ONLY thing that may end the session on
     * another device, so this leaves the sync tombstone rather than a bare
     * clear - and publishes it immediately, because a tombstone has no token to
     * trigger the ordinary push gate. Nothing is published when the tombstone
     * does not take: signing the account out everywhere while this device kept
     * its session would be worse than not syncing the disconnect.
     *
     * The MAPPING is unmapped deliberately here too, so it publishes its own
     * tombstone beside the session's: a sibling that kept the id would hold a
     * mapping with no session behind it, which is neither "connected and
     * unmapped" nor a tracker - an orphan the viewer never chose (see
     * [com.kennyb1201.kbstream.data.sync.BingeCatProfileMapRules]).
     *
     * What this does NOT do is end the ACCOUNT's session while a sibling still
     * maps to it (spec F4): neither the revoke nor the account store's clear
     * happens then, because both would take a working sibling's BingeCat away
     * over a disconnect the person made on a different profile. The account token
     * outlives the last mapping only when the last mapping is the one going.
     *
     * Every step is pinned to the profile this call STARTED on. The revoke is a
     * network round-trip, and both stores resolve the ACTIVE profile per call:
     * a switch landing inside that round-trip used to tombstone the incoming
     * profile's session and mapping - then publish those tombstones to the
     * account, signing a sibling out of a connection nobody disconnected.
     */
    suspend fun disconnect(): Boolean {
        val profileId = context?.let { ProfileStorage.activeProfileId(it) }
        val pinnedStore = BingeCatTokenStore(context, profileId)
        val pinnedMapping = BingeCatProfileMap(context, profileId)
        // The session is the ACCOUNT's now (spec F1), so this profile's disconnect
        // is only the account's too when no sibling still reads through it (F4).
        // The revoke is what makes that difference matter: revoking a grant a
        // sibling still maps would sign that sibling out of a connection nobody
        // disconnected (S2).
        val otherProfilesMapped = bingecatOtherProfilesKeepMapping(context, profileId)
        val token = pinnedStore.read()?.accessToken
        var revoked = false
        if (!otherProfilesMapped && !token.isNullOrBlank()) {
            val response = runCatchingCancellable {
                service.revoke(
                    BingeCatRevokeRequest(token = token, clientId = BingeCatConfig.clientId)
                )
            }.getOrNull()
            revoked = response?.isSuccessful == true
        }
        val cleared = runCatching { pinnedStore.markSignedOut() }.getOrDefault(false)
        pinnedMapping.clear()
        // The token goes only with the LAST mapping to the account. Dropping it
        // while a sibling still maps would leave that sibling's reads with no
        // session - the exact "reconnect for no reason" this spec removes.
        if (BingeCatAccountRules.shouldClearAccountToken(otherProfilesMapped)) {
            runCatching { BingeCatAccountStore(context).clear() }
        }
        forgetCache()
        // The favorites queue goes with the grant (spec 2026-11-29, audit G11).
        // BingeCat is not a `TasteRatingTracker`, so the ratings queue's
        // disconnect hook never fires for it; and a queued write must not fire
        // into whatever grant a later re-link produces - the viewer disconnected
        // the account those thumbs were pressed on. A 401 drops the session but
        // NOT the mapping, so this is the only disconnect that clears them.
        context?.let { BingeCatFavoritesQueue.clearAll(it) }
        BingeCatTrace.recordSession(false)
        BingeCatTrace.recordNeedsReconnect(false)
        BingeCatTrace.recordNeedsReapproval(false)
        BingeCatTrace.recordMapping(null, null)
        PrefsPayloadBuilder.recordBingeCatMappingChanged(context, cleared = true)
        if (cleared) publishAuthToSync()
        // Its own row and its own marker: the mapping tombstone does not depend
        // on whether the grant was revoked (a revoke can fail offline while the
        // disconnect on this device still stands).
        publishMappingToSync()
        return revoked
    }

    /**
     * Re-asserts this device's session to the account, when it has one.
     *
     * The session is published at connect, at every refresh and at disconnect -
     * which covers a device that connected AFTER the account's row existed, but
     * not one that connected BEFORE it did. A TV whose grant predates the shared
     * session (or whose one publish was lost) has nothing that would ever
     * trigger another: the bulk push only runs on sign-in or "Sync now", so the
     * row stayed local and every sibling kept showing "Device link required" -
     * the "the BingeCat login isn't syncing" report. Opening the BingeCat page is
     * proof the viewer is looking at THIS connection, so it re-asserts what this
     * device holds: the same one-row enqueue connect uses.
     *
     * Nothing is published without a session: a blank store is "never connected"
     * (or a deliberate disconnect, which publishes its own tombstone) and must
     * never blank the account's copy - see [com.kennyb1201.kbstream.data.sync.BingeCatAuthRules].
     */
    fun publishSessionIfConnected() {
        if (store.read() == null) return
        publishAuthToSync()
    }

    /**
     * Re-asserts this device's MAPPING to the account, when it has one.
     *
     * The mapping's sibling of [publishSessionIfConnected], and it exists for
     * the same report one layer down: a profile mapped by a build that predates
     * the mapping row has no publish of its own, and the bulk push only runs on
     * sign-in / "Sync now" - so every sibling kept asking for a BingeCat
     * profile that had already been chosen, once per KBStream profile. Opening
     * the BingeCat page is proof the viewer is looking at THIS mapping, so it
     * re-asserts it: the same one-row enqueue `setMappedProfile` uses, carrying
     * the mapping's own change stamp, so it can never outrank a newer choice
     * made on another device.
     *
     * Nothing is published for an unmapped profile: a blank that is not
     * tombstoned is "never mapped here" and must never erase a sibling's mapping
     * (see [com.kennyb1201.kbstream.data.sync.BingeCatProfileMapRules]).
     */
    fun publishMappingIfMapped() {
        if (mapping.mappedProfileId() == null) return
        publishMappingToSync()
    }

    /**
     * Publishes this profile's BingeCat session immediately, bypassing the bulk
     * push's "nothing to publish" skip.
     *
     * Connect and refresh need it so a sibling adopts the new (rotated) pair
     * without waiting for a full sync, and disconnect needs it because the
     * tombstone has no token to trigger the ordinary gate.
     */
    private fun publishAuthToSync(): String {
        val appContext = context ?: return com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.GATED
        // F1 (2026-11-27): a pair this device cannot vouch for is never
        // published. The row is account-wide and last-write-wins, so writing a
        // REFUSED pair here overwrote the winner's live one with a fresh
        // `updatedAt` - the step that turned one device losing a rotation race
        // into all three needing a QR. An EXPIRED pair is refused for the same
        // reason: it carries nothing a sibling cannot derive from its own, and
        // the first device to use BingeCat will refresh and publish a live one.
        // The tombstone path is untouched: it has no token and its marker is the
        // whole message ([BingeCatAuthRules.shouldPublish]).
        if (!PrefsPayloadBuilder.hasBingeCatAuthToPublish(appContext)) return declinedBingeCatPublish(appContext)
        return runCatching {
            SupabaseSync.enqueuePrefs(
                appContext,
                PrefsPayloadBuilder.KEY_BINGECAT_AUTH,
                PrefsPayloadBuilder.buildBingeCatAuth(appContext)
            )
            com.kennyb1201.kbstream.data.sync.TrackerRefreshTrace
                .clearPublishDeclined(
                    appContext,
                    com.kennyb1201.kbstream.data.sync.TrackerRefreshTrace.BINGECAT
                )
            com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.PUBLISHED
        }.getOrElse { error ->
            // F4: a lost publish used to be swallowed with no trace at all,
            // which widened the window for a stale pair to win the row and left
            // the next paste unable to see that it had happened.
            BingeCatTrace.recordError("publish-failed")
            Log.w(TAG, "bingecat session not published: ${error.javaClass.simpleName}")
            com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.PUBLISH_FAILED
        }
    }

    /** Records why the publish gate refused this session and names the gated outcome. */
    private fun declinedBingeCatPublish(appContext: Context): String {
        val session = store.read()
        val reason = when {
            store.needsReconnect() -> "refused"
            session == null && !store.isSignedOut() -> "empty"
            session != null &&
                session.expiresAtEpochMillis in 1L..System.currentTimeMillis() -> "expired"
            else -> "gate"
        }
        com.kennyb1201.kbstream.data.sync.TrackerRefreshTrace.recordPublishDeclined(
            context = appContext,
            tracker = com.kennyb1201.kbstream.data.sync.TrackerRefreshTrace.BINGECAT,
            generation = session?.generation ?: 0L,
            reason = reason
        )
        return com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.GATED
    }

    /**
     * Publishes this profile's BingeCat MAPPING immediately, bypassing the bulk
     * push's "nothing to publish" skip.
     *
     * Mapping, re-mapping and disconnect need it for the same reason the session
     * does: the bulk push waits for sign-in / "Sync now", and a mapping made on
     * the TV is exactly what the phone is waiting for (see
     * [com.kennyb1201.kbstream.data.sync.BingeCatProfileMapRules]).
     */
    private fun publishMappingToSync() {
        val appContext = context ?: return
        runCatching {
            SupabaseSync.enqueuePrefs(
                appContext,
                PrefsPayloadBuilder.KEY_BINGECAT_PROFILE_MAP,
                PrefsPayloadBuilder.buildBingeCatProfileMap(appContext)
            )
        }
    }

    // ── Writes (step 2) ──────────────────────────────────────────────────
    //
    // The verbs the fan-out calls, in Simkl's spelling so a call site reads the
    // same either side of the tracker: push/removeWatched{Movie,Show,Episode,
    // Episodes,Season}. Their bodies live in BingeCatHistoryWrites.kt (one
    // action -> the field of the batch that fits it); the gate, the retry rules
    // and the cache rule live in [submitHistory] below, because they need this
    // class's token, service and snapshot.

    /** A finished movie. False only when a write was attempted and failed. */
    suspend fun pushWatchedMovie(
        imdbId: String,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedMovieImpl(imdbId, title, tmdbId)

    /** A whole-show mark ("Mark as Watched" on a series). */
    suspend fun pushWatchedShow(
        showImdbId: String,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedShowImpl(showImdbId, title, tmdbId)

    /** One finished episode. */
    suspend fun pushWatchedEpisode(
        showImdbId: String,
        season: Int,
        episode: Int,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedEpisodeImpl(showImdbId, season, episode, title, tmdbId)

    /** The finished episodes of one file, in ONE batch (the covered-episode case). */
    suspend fun pushWatchedEpisodes(
        showImdbId: String,
        season: Int,
        episodes: List<Int>,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedEpisodesImpl(showImdbId, season, episodes, title, tmdbId)

    /** A whole season (the season long-press). */
    suspend fun pushWatchedSeason(
        showImdbId: String,
        season: Int,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedSeasonImpl(showImdbId, season, title, tmdbId)

    suspend fun removeWatchedMovie(imdbId: String, tmdbId: Int? = null): TrackerRemoveResult =
        removeWatchedMovieImpl(imdbId, tmdbId)

    suspend fun removeWatchedShow(showImdbId: String, tmdbId: Int? = null): TrackerRemoveResult =
        removeWatchedShowImpl(showImdbId, tmdbId)

    suspend fun removeWatchedEpisodes(
        showImdbId: String,
        season: Int,
        episodes: List<Int>,
        tmdbId: Int? = null
    ): TrackerRemoveResult = removeWatchedEpisodesImpl(showImdbId, season, episodes, tmdbId)

    suspend fun removeWatchedSeason(
        showImdbId: String,
        season: Int,
        tmdbId: Int? = null
    ): TrackerRemoveResult = removeWatchedSeasonImpl(showImdbId, season, tmdbId)

    /**
     * One history batch, with the tracker's whole failure contract.
     *
     * The gates are checked in order and a failed gate means no request at all:
     * an unmapped (or disconnected) profile is silent, and a grant without
     * `history:write` is the needs-reapproval STATE rather than an error. Both
     * answer TRUE - "nothing was attempted, so nothing failed" - the same rule
     * the MDBList leg already uses for a missing key, because a `false` here
     * would reset the player's completion latch on every tick forever over a
     * condition no retry can fix.
     *
     * The failure contract itself is the reads' one, plus a park: a 401
     * refreshes once (single flight) and drops the session on a second, a 429
     * parks the leg for its `Retry-After` instead of storming, and a 403
     * converges to needs-reapproval with no retry. Never throws: a cancelled
     * coroutine rethrows, everything else is logged and answered false.
     *
     * On success it drops ONLY this profile's BingeCat snapshot, so the next
     * Library open re-reads and badges the play that was just written. Local
     * playback sessions, Continue Watching / Up Next and the other trackers are
     * not BingeCat's to touch.
     */
    internal suspend fun submitHistory(
        add: Boolean,
        batch: BingeCatHistoryBatch,
        label: String
    ): Boolean = submitHistoryOutcome(add, batch, label) != BingeCatWriteOutcome.FAILED

    /**
     * The same write, answering WHY (see [BingeCatWriteOutcome]).
     *
     * [fromReplay] is true only for [flushPendingHistory]: a replay must never
     * re-queue what it just failed to deliver, because the entry it came from is
     * still in the queue and its own attempt count is what bounds it.
     */
    private suspend fun submitHistoryOutcome(
        add: Boolean,
        batch: BingeCatHistoryBatch,
        label: String,
        fromReplay: Boolean = false
    ): BingeCatWriteOutcome {
        if (batch.isEmpty) return BingeCatWriteOutcome.FAILED
        val mapped = if (isReady()) mappedProfileId() else null
        if (mapped == null) {
            // Unmapped, disconnected or unconfigured: no request, no error.
            return BingeCatWriteOutcome.NOTHING_ATTEMPTED
        }
        if (!hasWriteScope()) {
            // A step-1 grant: the steady state until the viewer reconnects.
            BingeCatTrace.recordNeedsReapproval(true)
            Log.i(TAG, "write skipped: grant has no ${BingeCatConfig.WRITE_SCOPE} ($label)")
            return BingeCatWriteOutcome.NOTHING_ATTEMPTED
        }
        BingeCatTrace.recordNeedsReapproval(false)
        val parkedMs = bingeCatWriteParkMs()
        if (parkedMs > 0L) {
            BingeCatTrace.recordWriteFailure("429")
            Log.i(TAG, "write skipped: parked for ${parkedMs}ms after a 429 ($label)")
            if (!fromReplay) recordPendingCompletion(add, batch, label)
            return BingeCatWriteOutcome.FAILED
        }
        BingeCatTrace.recordWriteAttempt()
        return try {
            val token = ensureFreshToken()
            if (token == null) {
                BingeCatTrace.recordWriteFailure("no-token")
                Log.e(TAG, "write skipped: no token ($label)")
                if (!fromReplay) recordPendingCompletion(add, batch, label)
                return BingeCatWriteOutcome.FAILED
            }
            BingeCatLegMeter.record(BingeCatLegMeter.WRITES)
            var response = send(batch, add, token, mapped)
            if (response == null) {
                BingeCatTrace.recordWriteFailure("network")
                Log.e(TAG, "write failed: network ($label)")
                if (!fromReplay) recordPendingCompletion(add, batch, label)
                return BingeCatWriteOutcome.FAILED
            }
            if (response.code() == 401) {
                val refreshed = ensureFreshToken(force = true)
                if (refreshed != null) response = send(batch, add, refreshed, mapped)
                if (response == null) {
                    BingeCatTrace.recordWriteFailure("network")
                    if (!fromReplay) recordPendingCompletion(add, batch, label)
                    return BingeCatWriteOutcome.FAILED
                }
                // Only a renewal that HAPPENED makes this 401 a verdict on the
                // grant (2026-12-06): a forced refresh that returned nothing
                // (transport, 5xx, 429) left the pair untried, and marking it
                // here is the reconnect prompt nothing could clear.
                if (refreshed != null && response.code() == 401) {
                    // The reads' rule, kept for writes: degrade to disconnected,
                    // never to anonymous calls, so the next screen reads a real
                    // state instead of a token the server has already refused.
                    // A 401 refuses the ACCESS token, not the grant: keep the pair and
                    // flag a reconnect, so the state says so and nothing prompts for it.
                    store.markNeedsReconnect()
                    forgetCache()
                    BingeCatTrace.recordSession(false)
                    BingeCatTrace.recordWriteFailure("401")
                    Log.e(TAG, "write failed: 401 after refresh, session dropped ($label)")
                    return BingeCatWriteOutcome.FAILED
                }
            }
            when {
                response.isSuccessful -> {
                    // ONLY BingeCat's snapshot AND walked timeline: the play is
                    // now in the profile's history, so the next open re-reads and
                    // badges it (F1.4, 2026-11-30 - a cached walk must not serve
                    // the pre-write state for up to 30 minutes). The list ROWS
                    // stay - a play changes no list's contents, and dropping them
                    // here would re-walk every pinned rail after every episode
                    // (2026-11-21, rule 4).
                    forgetSnapshot()
                    forgetWatchedHistory()
                    BingeCatTrace.recordWriteSuccess(writeResultLabel(response.body()))
                    Log.i(TAG, "write ok: $label ${writeResultLabel(response.body())}")
                    BingeCatWriteOutcome.LANDED
                }

                noteBingeCatWriteRateLimit(
                    response.code(),
                    response.headers()["Retry-After"]
                ) -> {
                    BingeCatTrace.recordWriteFailure("429")
                    Log.w(TAG, "write rate-limited: 429, leg parked ($label)")
                    // The play is NOT on BingeCat, and the leg is parked: this is
                    // the queue's whole reason to exist (Data M2).
                    if (!fromReplay) recordPendingCompletion(add, batch, label)
                    BingeCatWriteOutcome.FAILED
                }

                response.code() == 403 -> {
                    // The grant lost the scope server-side: the same state gate
                    // 2 describes, with no retry that could change it.
                    BingeCatTrace.recordNeedsReapproval(true)
                    BingeCatTrace.recordWriteFailure("403-scope")
                    Log.w(TAG, "write refused: 403 scope, needs re-approval ($label)")
                    // NOT a failure for the queue's purposes: the play is still
                    // owed, and a reconnect is what will let it land.
                    BingeCatWriteOutcome.REFUSED_SCOPE
                }

                else -> {
                    val body = runCatching { response.errorBody()?.string() }.getOrNull()
                    BingeCatTrace.recordWriteFailure("http:${response.code()}")
                    Log.e(TAG, "write failed: code=${response.code()} body=$body ($label)")
                    // A 5xx is BingeCat having a bad minute, which is exactly a
                    // play worth keeping; a 4xx is this request being wrong, and
                    // replaying it would only earn the same answer three times.
                    if (!fromReplay && response.code() >= 500) {
                        recordPendingCompletion(add, batch, label)
                    }
                    BingeCatWriteOutcome.FAILED
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            BingeCatTrace.recordWriteFailure(error.javaClass.simpleName)
            Log.e(TAG, "write error ($label): ${error.message}", error)
            if (!fromReplay) recordPendingCompletion(add, batch, label)
            BingeCatWriteOutcome.FAILED
        }
    }

    /**
     * The remove answer for one batch: the body's deleted/not-found counts
     * decide LANDED, never the HTTP status alone. A 2xx with unresolved >= 1
     * stays parked as UNRESOLVED and does not force the fresh read that would
     * re-tick the very episodes the viewer just unmarked. Removes are never
     * queued in pending history, and an unresolved remove keeps the snapshot.
     */
    private suspend fun submitRemoveOutcome(
        batch: BingeCatHistoryBatch,
        label: String
    ): TrackerRemoveResult {
        if (batch.isEmpty) return TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "empty")
        val mapped = if (isReady()) mappedProfileId() else null
        if (mapped == null) return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        if (!hasWriteScope()) {
            BingeCatTrace.recordNeedsReapproval(true)
            Log.i(TAG, "write skipped: grant has no ${BingeCatConfig.WRITE_SCOPE} ($label)")
            return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        BingeCatTrace.recordNeedsReapproval(false)
        val parkedMs = bingeCatWriteParkMs()
        if (parkedMs > 0L) {
            BingeCatTrace.recordWriteFailure("429")
            Log.i(TAG, "write skipped: parked for ${parkedMs}ms after a 429 ($label)")
            return TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "429")
        }
        BingeCatTrace.recordWriteAttempt()
        return try {
            val token = ensureFreshToken()
            if (token == null) {
                BingeCatTrace.recordWriteFailure("no-token")
                Log.e(TAG, "write skipped: no token ($label)")
                return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "no-token")
            }
            BingeCatLegMeter.record(BingeCatLegMeter.WRITES)
            var response = send(batch, false, token, mapped)
            if (response == null) {
                BingeCatTrace.recordWriteFailure("network")
                Log.e(TAG, "write failed: network ($label)")
                return TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "network")
            }
            if (response.code() == 401) {
                val refreshed = ensureFreshToken(force = true)
                if (refreshed != null) response = send(batch, false, refreshed, mapped)
                if (response == null) {
                    BingeCatTrace.recordWriteFailure("network")
                    return TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "network")
                }
                if (refreshed != null && response.code() == 401) {
                    store.markNeedsReconnect()
                    forgetCache()
                    BingeCatTrace.recordSession(false)
                    BingeCatTrace.recordWriteFailure("401")
                    Log.e(TAG, "write failed: 401 after refresh, session dropped ($label)")
                    return TrackerRemoveResult(TrackerRemoveOutcome.REFUSED, "http=401")
                }
            }
            when {
                response.isSuccessful -> {
                    val removeBody = response.body() as? BingeCatHistoryRemoveResponse
                    val deleted = removeBody?.deleted ?: BingeCatDeleteCounts()
                    val deletedTotal = deleted.movies + deleted.shows +
                        deleted.seasons + deleted.episodes
                    val unresolved = removeBody?.notFound?.total ?: 0
                    val result = TrackerRemoveResponseRules.resultFromCounts(deletedTotal, unresolved)
                    if (result.isLanded) {
                        val labelSummary = writeResultLabel(response.body())
                        forgetSnapshot()
                        forgetWatchedHistory()
                        BingeCatTrace.recordWriteSuccess(labelSummary)
                        Log.i(TAG, "write ok: $label $labelSummary")
                    } else {
                        BingeCatTrace.recordWriteFailure(
                            "unresolved:${deletedTotal}/${unresolved}"
                        )
                        Log.w(TAG, "write unresolved: $label ${result.detail.orEmpty()}")
                    }
                    result
                }

                noteBingeCatWriteRateLimit(
                    response.code(),
                    response.headers()["Retry-After"]
                ) -> {
                    BingeCatTrace.recordWriteFailure("429")
                    Log.w(TAG, "write rate-limited: 429, leg parked ($label)")
                    TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "429")
                }

                response.code() == 403 -> {
                    BingeCatTrace.recordNeedsReapproval(true)
                    BingeCatTrace.recordWriteFailure("403-scope")
                    Log.w(TAG, "write refused: 403 scope, needs re-approval ($label)")
                    TrackerRemoveResult(TrackerRemoveOutcome.REFUSED, "http=403")
                }

                response.code() == 401 -> {
                    TrackerRemoveResult(TrackerRemoveOutcome.REFUSED, "http=401")
                }

                else -> {
                    val body = runCatching { response.errorBody()?.string() }.getOrNull()
                    BingeCatTrace.recordWriteFailure("http:${response.code()}")
                    Log.e(TAG, "write failed: code=${response.code()} body=$body ($label)")
                    TrackerRemoveResult(
                        TrackerRemoveOutcome.FAILED,
                        "http=${response.code()}"
                    )
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            BingeCatTrace.recordWriteFailure(error.javaClass.simpleName)
            Log.e(TAG, "write error ($label): ${error.message}", error)
            TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
        }
    }

    /**
     * Internal bridge for the outbound write helpers in BingeCatHistoryWrites:
     * those extensions run in this package but outside the class, so they
     * cannot call the private [submitRemoveOutcome] directly.
     */
    internal suspend fun submitRemoveOutcomeFromHistory(
        batch: BingeCatHistoryBatch,
        label: String
    ): TrackerRemoveResult = submitRemoveOutcome(batch, label)

    /**
     * Purges queued adds covered by a remove at the moment the remove is issued,
     * for this mapped profile only. Other titles, episodes and profiles stay.
     */
    internal suspend fun purgePendingHistoryForRemove(
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?,
        season: Int,
        episodes: Collection<Int>,
        wholeTitle: Boolean
    ) {
        val mapped = mappedProfileId() ?: return
        runCatching {
            pendingHistory.purgeCovered(
                mappedProfileId = mapped,
                mediaType = mediaType,
                imdbId = imdbId,
                tmdbId = tmdbId,
                season = season,
                episodes = episodes,
                wholeTitle = wholeTitle
            )
        }
    }

    /**
     * Queues a completion that did not land, for the next door to replay.
     *
     * COMPLETIONS ONLY - `add = false` (a remove) is deliberately never queued
     * (spec audit 2026-11-18, Data M2). A remove replayed hours later could
     * delete a play the viewer has made since on another device, so a lost
     * remove leaves a stale badge while a late remove destroys data; the
     * asymmetry is the safe one. [flushPendingHistory] is its only reader.
     *
     * Silent on every failure: the viewer already got the local write, and a
     * queue that cannot be written must not fail the completion.
     */
    private suspend fun recordPendingCompletion(
        add: Boolean,
        batch: BingeCatHistoryBatch,
        label: String
    ) {
        if (!add) return
        val mapped = mappedProfileId() ?: return
        val key = pendingKeyOf(batch) ?: return
        runCatching { pendingHistory.enqueue(mapped, key, batch, label) }
    }

    /**
     * The identity of the plays in one batch, or null when they cannot be named.
     *
     * Sorted and `+`-joined: one batch is one request, so its entries are one
     * queue item, and the same play completed twice replaces its earlier entry
     * instead of stacking a second one.
     */
    private fun pendingKeyOf(batch: BingeCatHistoryBatch): String? {
        val keys = buildList {
            batch.movies?.forEach {
                add(
                    BingeCatPendingHistoryRules.key(
                        BingeCatPendingHistoryRules.Kind.MOVIE, it.ids.imdb, it.ids.tmdb, null, emptyList()
                    )
                )
            }
            batch.shows?.forEach {
                add(
                    BingeCatPendingHistoryRules.key(
                        BingeCatPendingHistoryRules.Kind.SHOW, it.ids.imdb, it.ids.tmdb, null, emptyList()
                    )
                )
            }
            batch.seasons?.forEach {
                add(
                    BingeCatPendingHistoryRules.key(
                        BingeCatPendingHistoryRules.Kind.SEASON, it.ids.imdb, it.ids.tmdb, it.season,
                        emptyList()
                    )
                )
            }
            batch.episodes?.forEach {
                add(
                    BingeCatPendingHistoryRules.key(
                        BingeCatPendingHistoryRules.Kind.EPISODES, it.ids.imdb, it.ids.tmdb, it.season,
                        listOf(it.episode)
                    )
                )
            }
        }.sorted()
        return keys.takeIf { it.isNotEmpty() }?.joinToString("+")
    }

    /**
     * Replays the plays this profile is still owed, oldest first.
     *
     * The doors are the app's own busy moments - app start and every Home load
     * (`schedulePendingHistoryFlush`), the same two the taste queue uses (Data
     * H1) - because the queue must not need a network to be reached and must not
     * poll: a play waits for the next moment the app is demonstrably alive.
     *
     * Every gate is re-checked first and each one means "nothing to do NOW"
     * rather than an error: no session, no write scope (a step-1 grant), no
     * mapping (a kids profile must never inherit these), or a live 429 park (the
     * park is the server asking for silence, and a replay is exactly the storm
     * it is asking us not to send).
     *
     * ONE FAILURE ENDS THE PASS: the rest stay queued for the next door rather
     * than hammering a leg that just failed 40 times. A success drops its entry,
     * a failure counts an attempt and drops the entry on the third
     * ([BingeCatPendingHistoryRules.MAX_ATTEMPTS]), so nothing here can spin
     * forever.
     *
     * Returns how many plays landed.
     */
    internal suspend fun flushPendingHistory(): Int {
        if (!isReady()) return 0
        val mapped = mappedProfileId() ?: return 0
        if (!hasWriteScope()) return 0
        if (bingeCatWriteParkMs() > 0L) return 0
        val pending = runCatching { pendingHistory.usable(mapped) }.getOrDefault(emptyList())
        if (pending.isEmpty()) return 0
        var landed = 0
        for (entry in pending) {
            val batch = pendingHistory.decode(entry)
            if (batch == null) {
                // Not a failure to retry: the body no longer parses, so it can
                // never be replayed. Dropped with `success = true` (a removal).
                pendingHistory.settle(entry.key, success = true)
                continue
            }
            when (
                submitHistoryOutcome(
                    add = true,
                    batch = batch,
                    label = "replay ${entry.label}",
                    fromReplay = true
                )
            ) {
                // The play is on BingeCat: the entry has done its job.
                BingeCatWriteOutcome.LANDED -> {
                    pendingHistory.settle(entry.key, success = true)
                    landed++
                }

                // Tried and did not land: count the attempt, and let the rest
                // wait for the next door rather than hammering a leg that just
                // failed.
                BingeCatWriteOutcome.FAILED -> {
                    pendingHistory.settle(entry.key, success = false)
                    break
                }

                // Nothing was asked of the server (no mapping, no scope) or it
                // refused a grant that still claims the scope: the play is still
                // owed, so it stays with its attempt count untouched.
                BingeCatWriteOutcome.NOTHING_ATTEMPTED,
                BingeCatWriteOutcome.REFUSED_SCOPE -> break
            }
        }
        Log.i(TAG, "replayed $landed of ${pending.size} pending completion(s)")
        return landed
    }

    /**
     * The doors' entry point: app start and the Home load.
     *
     * Off the caller's path by design - a replay is a network write to a
     * tracker, and no screen waits on it.
     */
    fun schedulePendingHistoryFlush() {
        BackgroundWork.launch {
            runCatchingCancellable { flushPendingHistory() }
        }
    }

    /**
     * The favorites queue's pass (spec 2026-11-29, audit G11), beside the history
     * flush and under the same rules: every gate re-checked first (`isReady`,
     * mapped, `lists:write`, live park), oldest first, and ONE FAILURE ENDS THE
     * PASS rather than hammering a leg that just failed.
     *
     * Two things are this pass's own:
     *
     *  - **Membership is re-read before the send.** A queued ADD whose title is
     *    already on Favorites drops as done, and a queued REMOVE whose title is
     *    already gone drops the same way - which is what makes a REMOVE safe to
     *    replay at all (a history remove is never queued for the opposite
     *    reason). Only a snapshot that is REAL for this profile and mapping is
     *    allowed to answer "already done"; a cold cache sends the write instead
     *    of guessing.
     *  - **A 429 park spends no attempt.** `false` cannot tell a park from a
     *    failure (`submitListWrite` answers the same for both), so the park is
     *    re-read after it: parked means the park WAS the answer - no attempt, no
     *    backoff, and a wake scheduled for the remaining park. Only a `false`
     *    with no park in force counts.
     *
     * A landed write drops its entry; the repository's own `forgetCache` on the
     * success path is what makes the next thumb paint re-read membership - the
     * refresh the live leg gets from `revision += 1`.
     *
     * Returns how many writes landed.
     */
    internal suspend fun flushPendingFavorites(): Int {
        if (!favoritesFlushMutex.tryLock()) {
            // A pass is already running: ask it for ONE more pass rather than
            // dropping this trigger, the ratings drain's rule - the running pass
            // read its entries already, so a write queued a moment ago would
            // otherwise wait for whatever happens next.
            favoritesFlushAgain.set(true)
            return 0
        }
        return try {
            var landed = 0
            do {
                favoritesFlushAgain.set(false)
                landed += flushPendingFavoritesOnce()
            } while (favoritesFlushAgain.get())
            landed
        } finally {
            favoritesFlushMutex.unlock()
        }
    }

    /** One pass over the favorites queue; the caller holds [favoritesFlushMutex]. */
    private suspend fun flushPendingFavoritesOnce(): Int {
        if (!canFavorite()) return 0
        val mapped = mappedProfileId() ?: return 0
        if (bingeCatWriteParkMs() > 0L) return 0
        val pending =
            runCatching { BingeCatFavoritesQueue.usable(context ?: return 0, mapped) }
                .getOrDefault(emptyList())
        if (pending.isEmpty()) return 0

        // The earliest moment this pass needs waking again for, or MAX when
        // nothing in it does. Scheduled once at the end.
        var wakeAtMs = Long.MAX_VALUE
        var landed = 0
        for (entry in pending) {
            // A profile switch mid-pass stops it: these writes belong to the
            // profile that was active when the pass started.
            if (mappedProfileId() != mapped) break

            val now = System.currentTimeMillis()
            val direction = entry.directionOrNull
            if (direction == null) {
                // A blob this build cannot read is not a failure to retry.
                BingeCatFavoritesQueue.dropEntry(
                    context ?: break,
                    entry,
                    now,
                    "dropped: unknown direction '${entry.direction}'"
                )
                continue
            }
            if (BingeCatFavoritesQueueRules.isSpent(entry)) {
                Log.w(
                    TAG,
                    "giving up on a favorites ${direction.name.lowercase()} for " +
                        "${entry.title.ifBlank { entry.key }} after ${entry.attempts} attempts " +
                        "(${entry.lastError ?: "no detail"})"
                )
                BingeCatFavoritesQueue.markAttempt(
                    context ?: break,
                    entry,
                    now,
                    entry.lastError ?: "gave up after ${entry.attempts} attempts"
                )
                continue
            }
            if (!BingeCatFavoritesQueueRules.isDue(entry, now)) {
                wakeAtMs = minOf(wakeAtMs, BingeCatFavoritesQueueRules.dueAt(entry))
                continue
            }

            val membership = favoritesMembership(entry.mediaType, entry.imdbId, entry.tmdbId)
            when {
                direction == BingeCatFavoriteDirection.ADD && membership == true -> {
                    // Already on Favorites: the account has what the press asked
                    // for, so the entry has done its job.
                    BingeCatFavoritesQueue.removeEntry(context ?: break, entry)
                    continue
                }

                direction == BingeCatFavoriteDirection.REMOVE && membership == false -> {
                    // Already gone: this is the rule that makes a replayed remove
                    // safe.
                    BingeCatFavoritesQueue.removeEntry(context ?: break, entry)
                    continue
                }
            }

            val label = "favorites replay ${entry.title.ifBlank { entry.key }}"
            val sent = try {
                if (direction == BingeCatFavoriteDirection.ADD) {
                    addToFavorites(
                        isMovie = entry.isMovie,
                        imdbId = entry.imdbId,
                        tmdbId = entry.tmdbId,
                        title = entry.title.ifBlank { null }
                    )
                } else {
                    removeFromFavorites(
                        isMovie = entry.isMovie,
                        imdbId = entry.imdbId,
                        tmdbId = entry.tmdbId,
                        title = entry.title.ifBlank { null }
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "favorites replay error ($label): ${error.message}", error)
                false
            }

            val app = context ?: break
            if (sent) {
                BingeCatFavoritesQueue.removeEntry(app, entry)
                landed++
                continue
            }

            // `false` cannot distinguish a park from a failure, so ask the park
            // which one it was (spec 2026-11-29, G11): a parked leg spends no
            // attempt and gets a wake for the remaining park instead.
            val parkMs = bingeCatWriteParkMs()
            if (parkMs > 0L) {
                wakeAtMs = minOf(wakeAtMs, now + parkMs)
                break
            }

            val retry = BingeCatFavoritesQueue.markAttempt(
                app,
                entry,
                now,
                "${direction.name.lowercase()} did not land"
            )
            if (!retry) {
                Log.w(
                    TAG,
                    "dropping a favorites ${direction.name.lowercase()} for " +
                        "${entry.title.ifBlank { entry.key }}: " +
                        "${BingeCatFavoritesQueueRules.MAX_ATTEMPTS} attempts spent"
                )
            }
            // One failure ends the pass: the rest wait for the next door rather
            // than hammering a leg that just failed.
            break
        }

        if (wakeAtMs != Long.MAX_VALUE) {
            val delayMs = (wakeAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
            runCatching {
                com.kennyb1201.kbstream.work.BingeCatFavoritesDrainWorker
                    .enqueue(context ?: return landed, delayMs)
            }
        }
        Log.i(TAG, "replayed $landed of ${pending.size} pending favorites write(s)")
        return landed
    }

    /** The doors' entry point for the favorites queue: app start, Home, a press. */
    fun schedulePendingFavoritesFlush() {
        if (context == null) return
        if (BingeCatFavoritesQueue.depth(context) == 0) return
        val profileId = flowProfileId()
        BackgroundWork.launch {
            ProfileBinding.withProfile(profileId) {
                runCatchingCancellable { flushPendingFavorites() }
            }
        }
    }

    private suspend fun send(
        batch: BingeCatHistoryBatch,
        add: Boolean,
        token: String,
        profileId: Long
    ): Response<*>? = runCatchingCancellable {
        if (add) {
            service.addHistory("Bearer $token", profileId, batch)
        } else {
            service.removeHistory("Bearer $token", profileId, batch)
        }
    }.getOrNull()

    // ── List writes (step 3) ──────────────────────────────────────────────
    //
    // The saving legs behind the Detail Library button, the Library tab's
    // remove and the picker's rows: the profile's watchlist (`sync/watchlist`
    // add + remove) and one user list's items (`/lists/{ref}/items` POST and
    // DELETE). The verbs live in BingeCatListWrites.kt; the gate, the failure
    // contract and the cache rule live here, because they need this class's
    // token, service and snapshot.

    /**
     * The Detail Library button's save leg: adds the title to the mapped
     * profile's watchlist. False only when a write was attempted and failed.
     */
    suspend fun addToWatchlist(
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        title: String? = null
    ): Boolean = addToWatchlistImpl(isMovie, imdbId, tmdbId, title)

    /** The button's (and the Library tab's) unsave leg on the watchlist. */
    suspend fun removeFromWatchlist(
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        title: String? = null
    ): Boolean = removeFromWatchlistImpl(isMovie, imdbId, tmdbId, title)

    /**
     * The thumbs' favorites leg: puts the title on the mapped profile's
     * Favorites.
     *
     * Same gates and same failure contract as the watchlist ([submitSavedWrite]),
     * and the same one-thing-on-success rule: only BingeCat's snapshot is
     * dropped, so the next Library open - and the next thumb paint - re-reads.
     * False only when a write was attempted and did not land; a gate answering
     * "not now" is true, because nothing failed.
     */
    suspend fun addToFavorites(
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        title: String? = null
    ): Boolean = addToFavoritesImpl(isMovie, imdbId, tmdbId, title)

    /** The thumbs' unsave leg, on the same contract. */
    suspend fun removeFromFavorites(
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        title: String? = null
    ): Boolean = removeFromFavoritesImpl(isMovie, imdbId, tmdbId, title)

    /** The picker's add: one user list, addressed by its own typed `ref`. */
    suspend fun addToList(
        ref: String,
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        title: String? = null
    ): Boolean = addToListImpl(ref, isMovie, imdbId, tmdbId, title)

    /** The picker's remove, on the same list `ref` (never a name). */
    suspend fun removeFromList(
        ref: String,
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        title: String? = null
    ): Boolean = removeFromListImpl(ref, isMovie, imdbId, tmdbId, title)

    /** What one list write came back as, before its body is read. */
    private sealed interface ListWriteResult {
        /** A gate answered: nothing was sent, so nothing failed. */
        data object Skipped : ListWriteResult

        /** A request was accepted; [body] is the server's own report. */
        data class Accepted(val body: Any?) : ListWriteResult

        /** A request was attempted and did not land. */
        data object Failed : ListWriteResult
    }

    /**
     * The watchlist add/remove, with the tracker's whole failure contract.
     *
     * Same gates and same rules as [submitHistory] - unmapped is silent, a grant
     * without `lists:write` is the needs-reapproval STATE (answering true, since
     * nothing was attempted), 401 refreshes once, 429 parks, 403 converges, and
     * success drops only this profile's BingeCat snapshot so the next Library
     * open re-reads. The one difference is the question a success answers: an
     * add is true when the title is on the watchlist afterwards (`added` OR
     * `existing`), because a title that was already saved is not a failure - and
     * the `not_found` case is, so the toggle reports it instead of painting a
     * state the account does not have.
     */
    internal suspend fun submitSavedWrite(
        add: Boolean,
        kind: String,
        batch: BingeCatSavedBatch,
        label: String
    ): Boolean {
        if (batch.isEmpty) return false
        return when (
            val result = submitListWrite(label) { token, profileId ->
                if (add) {
                    service.addSavedItems("Bearer $token", profileId, kind, batch)
                } else {
                    service.removeSavedItems("Bearer $token", profileId, kind, batch)
                }
            }
        ) {
            ListWriteResult.Skipped -> true
            ListWriteResult.Failed -> false
            is ListWriteResult.Accepted ->
                if (add) savedAddLanded(result.body) else true
        }
    }

    /**
     * One user list's add/remove, on the same contract as [submitSavedWrite].
     *
     * An add answers true when the list holds the title afterwards; the
     * contract's `not_found` and `type_mismatch` arrays are the two ways a
     * perfectly valid request still changes nothing, and both must read as a
     * failed row rather than a silent one.
     */
    internal suspend fun submitListItemsWrite(
        add: Boolean,
        ref: String,
        items: List<String>,
        label: String
    ): Boolean {
        if (ref.isBlank() || items.isEmpty()) return false
        return when (
            val result = submitListWrite(label) { token, _ ->
                val body = BingeCatListItemsWrite(items)
                if (add) {
                    service.addListItems("Bearer $token", ref, body)
                } else {
                    service.removeListItems("Bearer $token", ref, body)
                }
            }
        ) {
            ListWriteResult.Skipped -> true
            ListWriteResult.Failed -> false
            is ListWriteResult.Accepted ->
                if (add) listItemsAddLanded(result.body) else true
        }
    }

    /**
     * Creates one MANUAL list on the mapped profile (`lists:write`).
     *
     * Same contract as the item writes: the scope gate runs before a request is
     * made, a 403 converges to needs-reapproval, a 429 parks the leg, and a
     * success drops this repository's snapshot so the Library's next read sees
     * the new list. The content type is `all` because the Library this list is
     * made from holds both movies and shows; the create field collects a name
     * and nothing else.
     */
    suspend fun createList(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val body = BingeCatListCreateRequest(name = trimmed)
        return when (
            val result = submitListWrite("list create $trimmed") { token, profileId ->
                service.createList("Bearer $token", profileId, body)
            }
        ) {
            ListWriteResult.Skipped -> false
            ListWriteResult.Failed -> false
            // 201 and 202 both mean the list exists; a 202 also carries the job
            // the AI/filter kinds would need, which a manual list never does.
            is ListWriteResult.Accepted -> true
        }
    }

    /**
     * Renames one user list by its own `ref` (`lists:write`).
     *
     * A success answers with the list's ref AFTER the rename when the answer
     * carries one: a Home pin is keyed on that ref, and a service that derives
     * it from the name moves the pin's key under a rename. Null is a rename that
     * did not land, and nothing about the list's rail may change either (see
     * [LibraryListRename]).
     */
    suspend fun renameList(ref: String, name: String): LibraryListRename? {
        val trimmed = name.trim()
        if (ref.isBlank() || trimmed.isEmpty()) return null
        val body = BingeCatListPatchRequest(name = trimmed)
        return when (
            val result = submitListWrite("list rename $ref") { token, _ ->
                service.patchList("Bearer $token", ref, body)
            }
        ) {
            ListWriteResult.Skipped -> null
            ListWriteResult.Failed -> null
            is ListWriteResult.Accepted -> {
                val answer = result.body
                if (!listWriteLanded(answer)) return null
                val renamedRef = (answer as? BingeCatListResponse)?.list?.ref
                LibraryListRename(renamedRef?.takeIf { it.isNotBlank() })
            }
        }
    }

    /**
     * Deletes one user list by its `ref` - a soft delete on BingeCat's side.
     *
     * Soft means BingeCat keeps the list's rows for a restore; this app offers
     * no undelete, so the rail's confirm names the destination and the row goes
     * away on the next read.
     */
    suspend fun deleteList(ref: String): Boolean {
        if (ref.isBlank()) return false
        return when (
            val result = submitListWrite("list delete $ref") { token, _ ->
                service.deleteList("Bearer $token", ref)
            }
        ) {
            ListWriteResult.Skipped -> false
            ListWriteResult.Failed -> false
            is ListWriteResult.Accepted -> listWriteLanded(result.body)
        }
    }

    /**
     * A create/patch/delete answered with the list it changed; a body that is
     * not that answer is taken at the 2xx's word, the same rule the item
     * writes' landed checks follow.
     */
    private fun listWriteLanded(body: Any?): Boolean = when (body) {
        is BingeCatListResponse -> body.list != null
        else -> true
    }

    /**
     * One list-write request: the gates, the park, the refresh-once rule and the
     * cache drop, shared by both routes.
     *
     * [request] performs the call on the mapped profile's own token, so no
     * caller can address a list without pinning the profile it belongs to.
     */
    private suspend fun submitListWrite(
        label: String,
        request: suspend (token: String, profileId: Long) -> Response<*>?
    ): ListWriteResult {
        val mapped = if (isReady()) mappedProfileId() else null
        if (mapped == null) return ListWriteResult.Skipped
        if (!hasListsWriteScope()) {
            // A step-1 or step-2 grant: saving is off until the viewer reconnects.
            BingeCatTrace.recordNeedsReapproval(true)
            Log.i(TAG, "list write skipped: grant has no ${BingeCatConfig.LISTS_WRITE_SCOPE} ($label)")
            return ListWriteResult.Skipped
        }
        BingeCatTrace.recordNeedsReapproval(false)
        val parkedMs = bingeCatWriteParkMs()
        if (parkedMs > 0L) {
            BingeCatTrace.recordListWriteFailure("429")
            Log.i(TAG, "list write skipped: parked for ${parkedMs}ms after a 429 ($label)")
            return ListWriteResult.Failed
        }
        BingeCatTrace.recordListWriteAttempt()
        return try {
            val token = ensureFreshToken()
            if (token == null) {
                BingeCatTrace.recordListWriteFailure("no-token")
                Log.e(TAG, "list write skipped: no token ($label)")
                return ListWriteResult.Failed
            }
            BingeCatLegMeter.record(BingeCatLegMeter.WRITES)
            var response = request(token, mapped)
            if (response == null) {
                BingeCatTrace.recordListWriteFailure("network")
                Log.e(TAG, "list write failed: network ($label)")
                return ListWriteResult.Failed
            }
            if (response.code() == 401) {
                val refreshed = ensureFreshToken(force = true)
                if (refreshed != null) response = request(refreshed, mapped)
                if (response == null) {
                    BingeCatTrace.recordListWriteFailure("network")
                    return ListWriteResult.Failed
                }
                // The same rule as the history write (2026-12-06): a renewal
                // that did not happen is not a verdict on the grant.
                if (refreshed != null && response.code() == 401) {
                    // A 401 refuses the ACCESS token, not the grant: keep the pair and
                    // flag a reconnect, so the state says so and nothing prompts for it.
                    store.markNeedsReconnect()
                    forgetCache()
                    BingeCatTrace.recordSession(false)
                    BingeCatTrace.recordListWriteFailure("401")
                    Log.e(TAG, "list write failed: 401 after refresh, session dropped ($label)")
                    return ListWriteResult.Failed
                }
            }
            when {
                response.isSuccessful -> {
                    // ONLY BingeCat's own snapshot: the next Library open re-reads
                    // the watchlist and lists, which is what makes the toggle,
                    // the suffix and the picker ticks reflect this write.
                    forgetCache()
                    BingeCatTrace.recordListWriteSuccess(listWriteResultLabel(response.body()))
                    Log.i(TAG, "list write ok: $label ${listWriteResultLabel(response.body())}")
                    ListWriteResult.Accepted(response.body())
                }

                noteBingeCatWriteRateLimit(
                    response.code(),
                    response.headers()["Retry-After"]
                ) -> {
                    BingeCatTrace.recordListWriteFailure("429")
                    Log.w(TAG, "list write rate-limited: 429, leg parked ($label)")
                    ListWriteResult.Failed
                }

                response.code() == 403 -> {
                    BingeCatTrace.recordNeedsReapproval(true)
                    BingeCatTrace.recordListWriteFailure("403-scope")
                    Log.w(TAG, "list write refused: 403 scope, needs re-approval ($label)")
                    ListWriteResult.Skipped
                }

                else -> {
                    val body = runCatching { response.errorBody()?.string() }.getOrNull()
                    BingeCatTrace.recordListWriteFailure("http:${response.code()}")
                    Log.e(TAG, "list write failed: code=${response.code()} body=$body ($label)")
                    ListWriteResult.Failed
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            BingeCatTrace.recordListWriteFailure(error.javaClass.simpleName)
            Log.e(TAG, "list write error ($label): ${error.message}", error)
            ListWriteResult.Failed
        }
    }

    /** True when the watchlist add left the title saved (added OR already there). */
    private fun savedAddLanded(body: Any?): Boolean = when (body) {
        is BingeCatSavedAddResponse -> {
            val added = body.added ?: BingeCatSavedCounts()
            val existing = body.existing ?: BingeCatSavedCounts()
            added.movies + added.shows + existing.movies + existing.shows > 0
        }
        // A 201 with no body still means the server accepted the batch.
        else -> true
    }

    /** True when the list holds the title afterwards (added OR already listed). */
    private fun listItemsAddLanded(body: Any?): Boolean = when (body) {
        is BingeCatListItemsAdded -> !body.unchangedAndAbsent
        else -> true
    }

    /** What a list write says it changed, for the log line and diagnostics. */
    private fun listWriteResultLabel(body: Any?): String = when (body) {
        is BingeCatSavedAddResponse -> {
            val added = body.added ?: BingeCatSavedCounts()
            val existing = body.existing ?: BingeCatSavedCounts()
            "saved=${added.movies}m/${added.shows}s existing=${existing.movies}m/${existing.shows}s" +
                " unresolved=${body.notFound?.total ?: 0}"
        }

        is BingeCatSavedRemoveResponse -> {
            val deleted = body.deleted ?: BingeCatSavedCounts()
            "unsaved=${deleted.movies}m/${deleted.shows}s" +
                " unresolved=${body.notFound?.total ?: 0}"
        }

        is BingeCatListItemsAdded ->
            "items added=${body.added.size} existing=${body.existing.size}" +
                " not_found=${body.notFound.size} type_mismatch=${body.typeMismatch.size}"

        is BingeCatListItemsRemoved ->
            "items removed=${body.removed.size} not_found=${body.notFound.size}"

        else -> ""
    }

    /** What a committed batch says it wrote, for the log line and diagnostics. */
    private fun writeResultLabel(body: Any?): String = when (body) {
        is BingeCatHistoryAddResponse -> {
            val added = body.added ?: BingeCatHistoryCounts()
            val updated = body.updated ?: BingeCatHistoryCounts()
            "added=${added.movies}m/${added.episodes}e " +
                "updated=${updated.movies}m/${updated.episodes}e " +
                "unresolved=${body.notFound?.total ?: 0}"
        }

        is BingeCatHistoryRemoveResponse -> {
            val deleted = body.deleted ?: BingeCatDeleteCounts()
            "deleted=${deleted.movies}m/${deleted.shows}s/${deleted.seasons}n/" +
                "${deleted.episodes}e unresolved=${body.notFound?.total ?: 0}"
        }

        else -> ""
    }

    // ── Reads ────────────────────────────────────────────────────────────

    /**
     * The section's snapshot: cached rows published instantly, revalidated at
     * most once per [CACHE_TTL_MS].
     *
     * Returns null only when this profile has nothing readable at all - no
     * mapping, no token, or a first read that failed with nothing cached. A
     * revalidation failure returns the stale snapshot instead (spec F3).
     *
     * [force] is the explicit-refresh door (F1.5, [requestFreshReads]): it
     * bypasses the TTL and the failure backoff but NEVER the read park, which is
     * the server's instruction.
     */
    suspend fun snapshot(
        nowMs: Long = System.currentTimeMillis(),
        force: Boolean = false
    ): BingeCatSnapshot? {
        val mapped = mappedProfileId() ?: return null
        if (!tokenOrRecoverRefusal()) return null
        val forced = force || takeFreshSnapshotRequest()
        val activeProfile = context?.let { ProfileStorage.activeProfileId(it) }
        // Hydrated BEFORE the TTL check (2026-11-21, rule 1). A cold start used
        // to have nothing in memory and therefore re-read the whole account no
        // matter how recently another launch had read it; the last good read is
        // on disk, and if it is still inside the TTL this launch makes no
        // BingeCat call at all.
        val fresh = cached ?: restoreFromDisk(mapped, activeProfile)
        if (
            !forced &&
            fresh != null &&
            fresh.mappedId == mapped &&
            fresh.profileId == activeProfile
        ) {
            // Batch B2: a partial read stays usable but is never treated as a
            // fresh complete cache; revalidate it behind the stale paint.
            if (fresh.listsComplete && nowMs - fresh.refreshedAtMs < CACHE_TTL_MS) {
                return fresh
            }
            // F5 (smoothness round 2): past the TTL the stale snapshot is served
            // immediately and revalidated behind it, instead of blocking the
            // caller on the four-leg refresh.
            if (bingeCatReadParkMs() <= 0L && !failedRecently(nowMs)) {
                scheduleSnapshotRevalidation(mapped, activeProfile)
                return fresh
            }
        }
        // R2 (spec 2026-11-20): while the read leg is parked, a stale snapshot is
        // the answer. This is the half of the gap that made a 429 repeat: a failed
        // refresh never advanced `refreshedAtMs`, so every caller after it (Home
        // rails, Library, the picker, taste adds) re-fired the whole four-leg
        // fan-out straight back into the limit.
        if (!forced && (bingeCatReadParkMs() > 0L || failedRecently(nowMs))) {
            return fresh?.takeIf { it.mappedId == mapped && it.profileId == activeProfile }
        }
        return refreshSnapshotLocked(mapped, activeProfile, nowMs, forced)
    }

    /** Single-flight background snapshot revalidation (F5). */
    private fun scheduleSnapshotRevalidation(mapped: Long, activeProfile: String?) {
        if (!snapshotRevalidating.compareAndSet(false, true)) return
        BackgroundWork.launch {
            try {
                refreshSnapshotLocked(
                    mapped = mapped,
                    activeProfile = activeProfile,
                    nowMs = System.currentTimeMillis(),
                    forced = false
                )
            } catch (_: Exception) {
                // The failure clock is written by the refresh itself.
            } finally {
                snapshotRevalidating.set(false)
            }
        }
    }

    private suspend fun refreshSnapshotLocked(
        mapped: Long,
        activeProfile: String?,
        nowMs: Long,
        forced: Boolean
    ): BingeCatSnapshot? = cacheMutex.withLock {
        // Re-checked inside the lock: a 429 from another caller can land
        // while this one queues, and the fan-out it already stopped must not
        // be started again here. A forced read is still gated by the park -
        // the explicit-refresh door never outranks the server's instruction -
        // and by the backoff only when it is not forced.
        if (bingeCatReadParkMs() > 0L || (!forced && failedRecently(nowMs))) {
            return@withLock (cached ?: restoreFromDisk(mapped, activeProfile))
                ?.takeIf { it.mappedId == mapped && it.profileId == activeProfile }
        }
        val current = cached ?: restoreFromDisk(mapped, activeProfile)
        if (
            !forced &&
            current != null &&
            current.mappedId == mapped &&
            current.profileId == activeProfile &&
            current.listsComplete &&
            nowMs - current.refreshedAtMs < CACHE_TTL_MS
        ) {
            return@withLock current
        }
        BingeCatLegMeter.record(BingeCatLegMeter.SNAPSHOT)
        val refreshed = refresh(mapped, activeProfile, nowMs, current)
        if (refreshed != null) {
            cached = refreshed
            // The lists leg just answered, so a pinned rail the loader read
            // before this landed has new evidence (spec 2026-12-10, F4).
            // Only a completed lists leg is a change the rails wait for;
            // the other legs say nothing about which lists exist.
            if (refreshed.listsComplete) {
                com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
            }
            // Rule 1: the read that just answered is the next launch's
            // first paint, and rule 3's clock starts over with it.
            cacheToken()?.let { diskCache.writeSnapshot(it, refreshed) }
            diskCache.writeFailureAtMs(0L)
            BingeCatTrace.recordRefresh(
                watchlist = refreshed.watchlist.size,
                saved = refreshed.saved.size,
                lists = refreshed.lists.size,
                watched = refreshed.watched.size,
                atMs = refreshed.refreshedAtMs
            )
            return@withLock refreshed
        }
        // Rule 3: every leg failed, so the next caller does not get to spend
        // the same four legs to learn the same thing. The stale read below
        // is still the answer - the clamp is only on the next ATTEMPT.
        diskCache.writeFailureAtMs(nowMs)
        // Keep whatever this device already had - for THIS mapping only.
        current?.takeIf { it.mappedId == mapped && it.profileId == activeProfile }
    }

    /**
     * The last good snapshot on disk, accepted only for THIS mapping and profile.
     *
     * The two guards are the ones every use of the memory copy already applies:
     * one app profile can be re-mapped to a different BingeCat profile, and the
     * rows read for the old one must never paint the new one's rails.
     */
    private fun restoreFromDisk(mapped: Long, activeProfile: String?): BingeCatSnapshot? {
        val token = cacheToken() ?: return null
        val restored = diskCache.readSnapshot(token) ?: return null
        if (restored.mappedId != mapped || restored.profileId != activeProfile) return null
        cached = restored
        return restored
    }

    /** The access token a cache record is fingerprinted by. Never stored. */
    private fun cacheToken(): String? =
        store.read()?.accessToken?.takeIf { it.isNotBlank() }

    /**
     * A non-reversible tag for the connection a walk park belongs to (2026-12-03).
     *
     * The token's hash rather than the account id, because the token is what the
     * repository already has in hand at this point and a reconnect (which mints a
     * new one) genuinely starts a new budget. Never persisted and never printed.
     */
    private fun walkParkTag(token: String?): String =
        token?.takeIf { it.isNotBlank() }
            ?.let { Integer.toHexString(it.hashCode()) }
            ?: BingeCatWalkGate.NO_ACCOUNT

    /**
     * Hands the walk the place an earlier process kept (2026-12-10, F5).
     *
     * The resume the walk holds is memory, and a TV box that is restarted - or a
     * process Android reclaims - dropped it, so the next launch bought the same
     * pages into the same 429 and the walk never got past where it stopped. The
     * prefix record already survives that: it carries the pages the walk landed,
     * and now the cursor and the page count too.
     *
     * The guards are the record's own (mapping and profile, read at the call
     * site) plus the token the record was written with, which
     * [BingeCatCache.readWatchedPrefix] checks. A place whose cursor no longer
     * answers is dropped by the walk itself on its first failed page, so seeding
     * a stale record costs one request, not a pinned walk.
     *
     * The rows are rebuilt from the folded shows: the record holds shows and
     * episode pairs, which is everything the fold reads (see
     * [bingeCatHistoryItems]).
     */
    private suspend fun restoreWalkPlace(
        mapped: Long,
        activeProfile: String?,
        token: String?
    ) {
        if (token == null) return
        // This process's own place is the newer one, and it is already in hand.
        if (watchedHistoryWalk.resume != null) return
        val stored = withContext(Dispatchers.IO) { diskCache.readWatchedPrefix(token) } ?: return
        if (stored.mappedId != mapped || stored.profileId != activeProfile) return
        val cursor = stored.cursor ?: return
        if (stored.pages <= 0) return
        if (stored.snapshot.shows.isEmpty()) return
        watchedHistoryWalk.seed(
            BingeCatHistoryWalk.Resume(
                items = bingeCatHistoryItems(stored.snapshot),
                cursor = cursor,
                pagesFetched = stored.pages,
                firstLandedAtMs = stored.fetchedAtMs,
                mappedId = mapped,
                profileId = activeProfile,
                tokenFingerprint = token
            )
        )
        // The record already holds these pages, so an attempt that lands none of
        // its own must not re-encode them.
        watchedPrefixPages = stored.pages
    }

    /**
     * The place an unfinished walk is holding, when this caller's walk may use
     * it (spec 2026-12-09, F4).
     *
     * The failure backoff used to outrank the resume, and both are one cache
     * window: a failed walk armed a 30-minute backoff and its held place expired
     * at the same 30 minutes, so `resumed=0` on the 11:34 paste was not a resume
     * that failed - it was one that could never be offered. A held place is pages
     * of THIS history that are already paid for; starting a new walk cannot
     * answer better than finishing that one. The server's read park still
     * outranks everything above: this lifts only the backoff.
     *
     * NO WINDOW OF ITS OWN (2026-12-10, F4). The 08:34 paste on the build above
     * still read `pages=42 failed resumed=0`: the place was reachable this time,
     * but a walk on this account takes tens of minutes, so the stamp it was gated
     * on - its own first page - was past 30 minutes by the time the 10-minute walk
     * park lapsed. Finishing is always cheaper than starting over, and the place
     * lives in memory, so only the guards decide. Its AGE still decides what may
     * be SERVED from it ([watchedHistoryPartial]), which is where staleness
     * belongs.
     */
    private fun resumableHeldPlace(
        mapped: Long,
        activeProfile: String?,
        token: String?
    ): BingeCatHistoryWalk.Resume? =
        watchedHistoryWalk.resume?.takeIf { held ->
            held.items.isNotEmpty() &&
                held.matches(mapped, activeProfile, token)
        }

    /** Whether the last refresh or rows walk failed recently (rule 3). */
    private fun failedRecently(nowMs: Long): Boolean {
        val failedAt = diskCache.readFailureAtMs()
        return failedAt > 0L && nowMs - failedAt < FAILURE_BACKOFF_MS
    }

    /**
     * A list's entries, fetched on selection rather than with the snapshot.
     *
     * Stored per list and per profile since 2026-11-21 (rule 1). A pinned Home
     * rail asked for these rows on EVERY load, so one launch could spend a whole
     * paged walk per pinned list (`bingecat=422` in six minutes); inside the TTL
     * the stored walk answers instead, and a cold start reads the last launch's.
     *
     * A walk that fails - a page that did not answer, a park, the backoff from
     * the last failure - serves the STORED rows (rule 2: a rail never empties
     * because a refresh failed). Null now means the walk failed AND this device
     * holds nothing: exactly as [readSavedPages] does, the pages already fetched
     * are not the list, and every caller draws what it gets as the whole thing
     * (`orEmpty()` at the rail, the picker and the list pane), so a truncated
     * answer must never be served as a complete one - nor stored as one.
     */
    suspend fun listRows(ref: String): List<BingeCatRow>? {
        // Every outcome is recorded (spec 2026-12-10, F6), so `listRows=0` in a
        // paste can mean "the loader never asked" and nothing else. The legs are
        // counted apart for the same reason: a parked read and a cache answer
        // both used to be invisible.
        fun done(outcome: String, rows: List<BingeCatRow>?): List<BingeCatRow>? {
            com.kennyb1201.kbstream.data.reporting.PinnedRailTrace.noteRows(ref, outcome)
            when (outcome) {
                "cache" -> BingeCatLegMeter.record(BingeCatLegMeter.LIST_ROWS_CACHE)
                "backoff" -> BingeCatLegMeter.record(BingeCatLegMeter.LIST_ROWS_BACKOFF)
                "notReady" -> BingeCatLegMeter.record(BingeCatLegMeter.LIST_ROWS_NOT_READY)
                "notReadyHeld" -> BingeCatLegMeter.record(BingeCatLegMeter.LIST_ROWS_NOT_READY)
            }
            return rows
        }
        // The same way out of a refused pair the other read legs got
        // (2026-12-13, F1). This gate asked `isReady()`, which is `hasToken()`
        // plus the mapping - so a refused pair answered `notReady` HERE, before
        // the one call that can adopt the account's newer pair, and both pinned
        // BingeCat rails stayed empty for the whole session. The 17:28 paste is
        // that shape: `listRowsNotReady=2` beside `pinned-rail: name="Stoner
        // Comedy" outcome=loading rows=0 listRows=notReady` and `Latest
        // Digitally Released` the same, while the snapshot line read
        // `connected=yes ... needs_reconnect=no`.
        val nowMs = System.currentTimeMillis()
        // Adoption still runs before stored rows become the floor; but a failed
        // adoption (refused / missing token) must not hide the last good walk.
        val usable = tokenOrRecoverRefusal() && mappedProfileId() != null
        val token = cacheToken()
        val stored = token?.let { diskCache.readRows(it, ref) }
        if (!usable) {
            // Stored rows are the floor: a refused token, missing token or
            // failed adoption must not hide the last good walk. Null only when
            // this device holds nothing for the list.
            return if (stored != null) {
                done("notReadyHeld", stored.rows)
            } else {
                done("notReady", null)
            }
        }
        // Rule 1: a list's rows are the expensive half of this file (one paged
        // walk per page, up to fifty of them), and a pinned Home rail asked for
        // them on every load. Inside the TTL the stored walk is the answer.
        if (stored != null && nowMs - stored.savedAtMs < CACHE_TTL_MS) {
            return done("cache", stored.rows)
        }
        // Rules 2 and 3: a parked or recently-failed leg serves the last good
        // walk. A rail must not empty because a refresh failed, and the next
        // screen must not re-fire the walk that just failed.
        if (bingeCatReadParkMs() > 0L || failedRecently(nowMs)) {
            return done("backoff", stored?.rows)
        }
        BingeCatLegMeter.record(BingeCatLegMeter.LIST_ROWS)
        val rows = mutableListOf<BingeCatRow>()
        var page = 1
        var truncated = true
        while (page <= MAX_PAGES) {
            pacePage(page)
            val body = authorizedBody { auth ->
                service.listItems(authorization = auth, ref = ref, page = page, limit = PAGE_SIZE)
            }
            if (body == null) {
                // A page that did not answer is not the list: abandon the walk,
                // serve the stored one, and arm the backoff so the next screen
                // does not re-walk the same pages into the same failure.
                diskCache.writeFailureAtMs(nowMs)
                return done("backoff", stored?.rows)
            }
            BingeCatLegMeter.record(BingeCatLegMeter.LIST_ROWS_PAGES)
            rows += body.items.mapNotNull { bingecatListRow(it) }
            if (body.items.size < PAGE_SIZE) {
                truncated = false
                break
            }
            page += 1
        }
        // m24: a walk that stopped because MAX_PAGES ran out is NOT the list -
        // it is the first 1,000 entries of it, and callers draw what they get as
        // the whole thing. Null is this file's own answer for "not the complete
        // set" (see the failure arm above and readLists' doc), so a >1,000-item
        // list now reads as unavailable instead of as a silently short one -
        // and, since 2026-11-21, as the STORED complete walk when there is one.
        if (truncated) {
            // Not a failure of the leg, so no backoff: another list's walk is
            // not this one being over the ceiling.
            return done("truncated", stored?.rows)
        }
        // Rule 1: only a COMPLETE walk replaces the stored one (the
        // all-or-nothing rule the walk already keeps for its callers).
        token?.let { diskCache.writeRows(it, ref, rows, nowMs) }
        // A stored walk just landed for a pinned list, which is exactly the
        // moment a rail that had nothing should be asked again (F4).
        com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        return done("network", rows)
    }

    /**
     * Waits before a paged read's next page (2026-12-13, F5).
     *
     * The 19:55 TCL paste is why every paged read is paced, not just the
     * history walk: `listRowsBackoff=2` on both pinned BingeCat rails, with
     * `listRows=backoff` and its 555-row list, while `read_park=0s` by the time
     * the paste was taken. The rails' pages went out back to back, one of them
     * was refused, its park stopped the history read, and that read served 44
     * minutes of stale cards beside `served=stale age=2663s`.
     *
     * A page is a paid read on a per-account budget shared by every device, so
     * the second page and after wait [LIST_PAGE_PAUSE_MS]. The first page never
     * waits: a list that fits in one page is as fast as it was.
     */
    private suspend fun pacePage(page: Int) {
        if (page > 1) delay(LIST_PAGE_PAUSE_MS)
    }

    /**
     * The cached snapshot, for a screen that cannot wait (never a network read).
     *
     * Since 2026-11-21 "cached" includes the last launch's read, so the first
     * frame after a cold start paints the Library instead of blanking it while
     * the four legs run.
     */
    /**
     * Batch D2: a history clear / mark invalidates BingeCat's cached snapshot
     * and walked timeline so the next read re-derives from the account instead
     * of painting pre-clear rows.
     */
    fun invalidateHistorySnapshot() {
        forgetSnapshot()
        forgetWatchedHistory()
    }

    fun cachedSnapshot(): BingeCatSnapshot? {
        val memory = cached
        if (memory != null) return memory
        val mapped = mapping.mappedProfileId() ?: return null
        val active = context?.let { ProfileStorage.activeProfileId(it) }
        return restoreFromDisk(mapped, active)
    }

    /**
     * One full revalidation. Partial answers are kept: a lists read that failed
     * does not throw away a watchlist that answered - and it does not publish an
     * EMPTY list set where the previous read had rows either, because "the
     * account holds nothing" is a claim the failure never made. A leg that
     * failed keeps what this device already had for the same mapping, and
     * [BingeCatSnapshot.listsComplete] records which legs actually answered.
     */
    private suspend fun refresh(
        mapped: Long,
        activeProfile: String?,
        nowMs: Long,
        previous: BingeCatSnapshot?
    ): BingeCatSnapshot? {
        val watchlist = readKind(mapped, kind = "watchlist")
        val saved = readKind(mapped, kind = "favorites")
        val lists = readLists(mapped)
        val watched = readWatched(mapped)
        if (watchlist == null && saved == null && lists == null && watched == null) {
            return null
        }
        // The rows this device already had, but only for THIS mapping: another
        // profile's (or another BingeCat account's) rows are not a fallback.
        val kept = previous?.takeIf { it.mappedId == mapped && it.profileId == activeProfile }
        return BingeCatSnapshot(
            watchlist = legRows(watchlist, kept?.watchlist),
            saved = legRows(saved, kept?.saved),
            lists = lists ?: kept?.lists.orEmpty(),
            watched = watched ?: kept?.watched.orEmpty(),
            refreshedAtMs = nowMs,
            profileId = activeProfile,
            mappedId = mapped,
            listsComplete = lists != null
        )
    }

    /**
     * A leg's rows for a snapshot: a complete answer replaces what was there, a
     * partial one (one of its two resource types failed) only fills a gap, and
     * a failed leg leaves the previous rows alone.
     */
    private fun legRows(leg: LegRead?, kept: List<BingeCatRow>?): List<BingeCatRow> =
        when {
            leg == null -> kept.orEmpty()
            leg.complete || kept == null -> leg.rows
            else -> kept
        }

    /**
     * One leg's answer: the rows it read, and whether BOTH halves answered.
     *
     * A half that answered is never discarded - the shows read failing must not
     * throw away the movies that did answer - so [rows] can be partial, and the
     * snapshot decides what a partial leg may replace (see [legRows]).
     */
    private class LegRead(val rows: List<BingeCatRow>, val complete: Boolean)

    /**
     * One `sync/{kind}` read, movies and shows merged.
     *
     * BingeCat, like Trakt, has no all-types GET here: the two resource types
     * are separate paths, so both are walked and concatenated in that order.
     * Null means both halves failed (or this profile may not read lists at all);
     * otherwise [LegRead.complete] says whether both answered.
     */
    private suspend fun readKind(mapped: Long, kind: String): LegRead? {
        val movies = readSavedPages(mapped, kind, "movies")
        val shows = readSavedPages(mapped, kind, "shows")
        if (movies == null && shows == null) return null
        return LegRead(
            rows = movies.orEmpty() + shows.orEmpty(),
            complete = movies != null && shows != null
        )
    }

    private suspend fun readSavedPages(
        mapped: Long,
        kind: String,
        resourceType: String
    ): List<BingeCatRow>? {
        val rows = mutableListOf<BingeCatRow>()
        var page = 1
        // m24: set false only by a SHORT page - the one end-of-walk signal this
        // API has. Still true after the loop means MAX_PAGES ran out mid-list.
        var truncated = true
        while (page <= MAX_PAGES) {
            pacePage(page)
            val body = authorizedBody { auth ->
                service.savedItems(
                    authorization = auth,
                    profileId = mapped,
                    kind = kind,
                    resourceType = resourceType,
                    page = page,
                    limit = PAGE_SIZE
                )
            } ?: return null
            BingeCatLegMeter.record(BingeCatLegMeter.SNAPSHOT_LEGS)
            rows += body.mapNotNull { bingecatSavedRow(it) }
            if (body.size < PAGE_SIZE) {
                truncated = false
                break
            }
            page += 1
        }
        // m24: the same ceiling rule as listRows - see there.
        return if (truncated) null else rows
    }

    /**
     * The account's lists, every page of them.
     *
     * The response models no total and no `has_more`, so a short page is the
     * only end-of-list signal there is; one page was enough to be wrong (a
     * hundred-list account silently lost its tail, and the tail's rails with
     * it). Null on any failure: a partial set here is indistinguishable from a
     * complete one, and the caller prunes Home rails with it.
     */
    private suspend fun readLists(mapped: Long): List<BingeCatList>? {
        val lists = mutableListOf<BingeCatList>()
        var page = 1
        var truncated = true
        while (page <= MAX_PAGES) {
            pacePage(page)
            val body = authorizedBody { auth ->
                service.lists(
                    authorization = auth,
                    profileId = mapped,
                    page = page,
                    limit = PAGE_SIZE
                )
            } ?: return null
            BingeCatLegMeter.record(BingeCatLegMeter.SNAPSHOT_LEGS)
            page++
            for (summary in body.lists) {
                val ref = summary.ref?.takeIf { it.isNotBlank() } ?: continue
                if (summary.deletedAt != null) continue
                val name = summary.name?.takeIf { it.isNotBlank() } ?: continue
                lists += BingeCatList(ref = ref, name = name, itemCount = summary.itemCount ?: 0)
            }
            if (body.lists.size < PAGE_SIZE) {
                truncated = false
                break
            }
        }
        // m24: a >1,000-list account used to lose its tail silently, and this
        // set is what prunes Home rails - so the loss showed up as missing rails
        // with nothing to explain them. Null refuses the truncated answer
        // outright, which is the rule this file already states for a failed page.
        return if (truncated) null else lists
    }

    /**
     * The profile's watched timeline, every page of it, folded for the Upcoming
     * rail (F2a).
     *
     * The rail's third tracker leg, and the reason it is read from here rather
     * than from the badge's snapshot: the badge needs keys ('this row was
     * watched'), while a caught-up card needs the EPISODES, which is what the
     * feed's `episodes[]` carries. Without them a tracker can only say "watched
     * sometime" and the rail's gate - last aired episode watched - has nothing
     * to test.
     *
     * Three gates and one soft failure, all of them states rather than errors:
     *
     *  - not [isReady] (unconfigured, no token, no mapped profile) -> null, no
     *    request;
     *  - a grant without `history:read` -> null, no request, because the 403 it
     *    would earn says nothing a reconnect prompt does not already say;
     *  - a failed page (network, 401 after one refresh, 429, any non-2xx) ->
     *    the last good walk when this device has one (F1.3), and null otherwise.
     *    A PARTIAL timeline is worse than none here: a show whose plays are on
     *    the page that failed would read as not caught up, and the rail would
     *    hide a card the evidence supports - the field report's own failure
     *    mode, arriving from the other direction.
     *
     * Costs the account-wide read the badges already make, on the same route -
     * and, since F1 (2026-11-30), one walk per [CACHE_TTL_MS] per profile instead
     * of one per caller: a Home build used to walk the whole timeline TWICE (the
     * Continue Watching leg and the Upcoming one, which fire together), and every
     * Detail/Library/calendar visit walked it again. The rails already accept the
     * snapshot's 30-minute staleness for the same account's data, so this walk
     * takes the same window, the same disk record and the same fail-soft rule.
     *
     * - inside the TTL the cached walk answers, and [BingeCatLegMeter] counts it
     *   as `historyCached` rather than as a walk;
     * - concurrent callers share ONE walk through [watchedHistoryMutex], so the
     *   Home build's two legs pay one walk between them;
     * - a parked or recently-failed walk answers the last good walk (never the
     *   network: the park is the server's instruction), and a walk that fails
     *   with nothing cached still answers null - fail-soft is unchanged;
     * - a landed local write drops the walk ([forgetWatchedHistory]), so the
     *   next build refetches once instead of showing the pre-write state;
     * - [force] bypasses the TTL and the failure backoff (the explicit-refresh
     *   door, [requestFreshReads]) but never the read park.
     *
     * m24 is untouched: a truncated walk is still refused as null and is never
     * cached - a cached partial timeline would hide cards the evidence supports.
     *
     * Since 2026-11-30 ([BingeCatHistoryWalk]) a walk also retries a failed page
     * twice and keeps its place in memory when it still cannot finish, so a 429
     * near the end of a ~30-page walk costs one page instead of the whole
     * attempt; and the failure backoff is one cache window (F3), not five
     * minutes, so a rate-limited account attempts twice an hour instead of
     * twelve times. The kept place is a starting point only - it is never
     * served, and the last COMPLETE walk (or null) is still the answer during
     * the backoff.
     */
    suspend fun watchedHistorySnapshot(
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): BingeCatWatchedSnapshot? {
        if (!isReady()) return null

        if (!BingeCatWriteRules.hasHistoryReadScope(store.scope())) return null

        val mapped = mappedProfileId() ?: return null
        val activeProfile = context?.let { ProfileStorage.activeProfileId(it) }
        val forced = force || takeFreshWatchedHistoryRequest()

        // F1.1: memory, then disk, BEFORE the TTL check - the snapshot's rule 1,
        // for the same reason (a cold start must not re-walk what the last
        // launch read).
        val fresh = cachedWatchedHistory ?: restoreWatchedHistory(mapped, activeProfile)
        if (!forced && servesWatchedHistory(fresh, mapped, activeProfile, nowMs)) {
            BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)
            BingeCatWalkTrace.noteServeCached(nowMs - (fresh?.fetchedAtMs ?: nowMs))
            return fresh?.snapshot
        }
        // F5 (smoothness round 2): past the TTL the stale walk is served
        // immediately and revalidated behind it, instead of making Home wait
        // for the whole paged timeline.
        val stale = fresh?.takeIf { it.mappedId == mapped && it.profileId == activeProfile }
        if (!forced && stale != null) {
            val token = cacheToken()
            val resumable = resumableHeldPlace(mapped, activeProfile, token)
            val canRevalidate =
                bingeCatReadParkMs() <= 0L &&
                    (resumable != null || !failedRecently(nowMs)) &&
                    bingeCatWalkParkMs(walkParkTag(token)) <= 0L &&
                    !trackerRemovesDue(nowMs)
            if (canRevalidate) {
                scheduleWatchedHistoryRevalidation(mapped, activeProfile)
                BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)
                BingeCatWalkTrace.noteServeStale(nowMs - stale.fetchedAtMs)
                return stale.snapshot
            }
        }
        // F1.3: while the leg is parked, or a walk failed within the backoff, the
        // last good walk is the answer. Before this, a failed walk was re-walked
        // by the very next caller, because this read had no failure clock at all.
        //
        // An unfinished walk's held place lifts the FAILURE half (2026-12-09,
        // F4): see [resumableHeldPlace]. The park stays absolute.
        val resumable = resumableHeldPlace(mapped, activeProfile, cacheToken())
        if (!forced && (bingeCatReadParkMs() > 0L || (resumable == null && failedRecently(nowMs)))) {
            if (stale != null) BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)
            return serveKept(stale, nowMs)
        }
        return walkWatchedHistoryLocked(mapped, activeProfile, nowMs, forced)
    }

    /** Single-flight background watched-history revalidation (F5). */
    private fun scheduleWatchedHistoryRevalidation(mapped: Long, activeProfile: String?) {
        if (!watchedHistoryRevalidating.compareAndSet(false, true)) return
        BackgroundWork.launch {
            try {
                walkWatchedHistoryLocked(
                    mapped = mapped,
                    activeProfile = activeProfile,
                    nowMs = System.currentTimeMillis(),
                    forced = false
                )
                _watchedHistoryUpdates.tryEmit(Unit)
            } catch (_: Exception) {
                // The failure clock is written by the walk itself.
            } finally {
                watchedHistoryRevalidating.set(false)
            }
        }
    }

    private suspend fun walkWatchedHistoryLocked(
        mapped: Long,
        activeProfile: String?,
        nowMs: Long,
        forced: Boolean
    ): BingeCatWatchedSnapshot? = watchedHistoryMutex.withLock {
            // Re-checked inside the lock: the Home build's other leg (or another
            // screen) can have walked while this one queued, and that walk is this
            // caller's answer - one walk per window, not one per caller.
            val current = cachedWatchedHistory ?: restoreWatchedHistory(mapped, activeProfile)
            if (!forced && servesWatchedHistory(current, mapped, activeProfile, nowMs)) {
                BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)
                BingeCatWalkTrace.noteServeCached(nowMs - (current?.fetchedAtMs ?: nowMs))
                return@withLock current?.snapshot
            }
            val kept = current?.takeIf { it.mappedId == mapped && it.profileId == activeProfile }
            val generationAtStart = watchedHistoryGeneration.get()
            // The paging loop, its per-page retry and its in-memory resume live
            // in [BingeCatHistoryWalk] (spec 2026-11-30, F1-F3): a failed page no
            // longer voids the pages already landed, and the next attempt starts
            // where this one stopped instead of at page 0.
            val token = cacheToken()

            // The WALK's own park, and it outranks [forced] too (2026-12-03).
            // The 18:13 paste is the argument: `historyWalk=5
            // historyPages=155 historyCached=0` with `read_park=0s` in a
            // six-minute session - the server's short park lapsed between
            // attempts and the next caller began again, on a timeline that is
            // past this walk's 5,000-entry ceiling and so can never certify
            // itself. Once a rate-limited walk has pages to answer from, no
            // further walk runs until the gate lapses; the read leg itself
            // stays free, so a watchlist refresh that can succeed still does.
            //
            // Per ACCOUNT, because each profile can hold its own connection: the
            // first shape of this gate was one process-wide deadline, so one
            // profile's 429 stopped every profile's walk.
            //
            // F3 (2026-12-13): the four reasons not to walk are ONE decision now
            // ([BingeCatWalkServeRules]), so the order they are honoured in is a
            // unit test rather than four `if`s spread across this function. The
            // new reason is the parked remove: a due remove is delivered on the
            // write leg by PendingTrackerRemovesDrain, and a walk that spends the
            // account's read budget first is the same refusal the remove returns
            // to. The walk stands aside for it, and says so on its own line.
            val resumableInside = resumableHeldPlace(mapped, activeProfile, token)
            val decision =
                BingeCatWalkServeRules.decide(
                    forced = forced,
                    readParked = bingeCatReadParkMs() > 0L,
                    failedRecently = resumableInside == null && failedRecently(nowMs),
                    walkParked = bingeCatWalkParkMs(walkParkTag(token)) > 0L,
                    removesDue = trackerRemovesDue(nowMs)
                )
            if (decision != BingeCatWalkServeRules.Decision.WALK) {
                if (decision == BingeCatWalkServeRules.Decision.YIELD_REMOVES) {
                    BingeCatWalkTrace.noteYieldedToRemoves()
                }
                return@withLock serveKept(kept, nowMs)
            }
            // The place an earlier process kept (2026-12-10, F5). Without this
            // a restarted device started at page zero, so a walk that cannot
            // reach its end inside one budget window never advanced: the paste
            // read `pages=49 outcome=failed last_error=429` on every launch.
            restoreWalkPlace(mapped, activeProfile, token)
            // The walk's own duration, and the last 429's own answer (2026-12-13,
            // F4): `pages=55 outcome=failed` cannot say whether the run was a
            // paced one that hit a daily ceiling or a burst that hit a
            // per-minute one, and that decides whether the pause is enough.
            val walkStartedAtMs = System.currentTimeMillis()
            val outcome = watchedHistoryWalk.walk(
                mappedId = mapped,
                profileId = activeProfile,
                tokenFingerprint = token,
                nowMs = nowMs,
                // F5 (smoothness round 2): delta-walk from the head and stop
                // when reaching entries already in the kept snapshot.
                knownSnapshot = kept?.snapshot,
                fetchPage = { pageCursor ->
                    authorizedBody { auth ->
                        service.history(
                            authorization = auth,
                            profileId = mapped,
                            cursor = pageCursor,
                            limit = PAGE_SIZE
                        )
                    }
                },
                isParked = { bingeCatReadParkMs() > 0L },
                delayFor = { delay(it) },
                // One page per item boundary stands aside for a Home walk
                // (2026-12-10, F3). The walk is the longest background pass the
                // app runs - fifty to a hundred pages - so it is the one most
                // able to own the disk, the CPU and a server round trip while
                // the viewer is switching heroes. The gate caps one wait, so a
                // held glide delays pages rather than stopping them.
                standAside = {
                    com.kennyb1201.kbstream.ui.components.walkQuiet.awaitQuiet()
                }
            )

            val answer = when (outcome) {
                is BingeCatHistoryWalk.Outcome.Complete -> {
                    val walked = BingeCatCache.CachedWatchedHistory(
                        snapshot = bingeCatWatchedSnapshot(outcome.items),
                        mappedId = mapped,
                        profileId = activeProfile,
                        fetchedAtMs = nowMs
                    )
                    // A landed local write during the walk invalidates its
                    // answer: never overwrite the viewer's own state with a
                    // pre-write timeline.
                    if (watchedHistoryGeneration.get() == generationAtStart) {
                        cachedWatchedHistory = walked
                        // Rule 1: the walk that just answered is the next launch's first
                        // paint, and the failure clock starts over with it.
                        token?.let { diskCache.writeWatchedHistory(it, walked) }
                        diskCache.writeFailureAtMs(0L)
                    }
                    // F3 (2026-12-13): a completed walk puts this account back on
                    // the ladder's first rung, so a limit that clears is not
                    // punished by the waits earned before it.
                    bingeCatWalkGate.noteWalkCompleted(walkParkTag(token))
                    // The timeline covers every title the prefix could answer, so
                    // the prefix goes with the walk that superseded it.
                    diskCache.clearWatchedPrefix()
                    watchedPrefixPages = 0
                    BingeCatWalkTrace.noteServeWalk()
                    walked.snapshot
                }

                BingeCatHistoryWalk.Outcome.Failed -> {
                    // A page that did not answer is not the walk: its place is held
                    // for the next attempt, the backoff is armed so the next caller
                    // does not spend the same pages into the same failure, and the
                    // last good walk answers (F1.3). The pages it DID land go to
                    // disk, so the next process answers a Detail page from them
                    // instead of paying this walk again (2026-12-02).
                    diskCache.writeFailureAtMs(nowMs)
                    persistWatchedPrefix(mapped, activeProfile, token)
                    // A place the walk DROPPED (a cursor that stopped answering,
                    // 2026-12-10 F5) must not be seeded again on the next launch,
                    // or every process would pay one dead request for ever.
                    if (watchedHistoryWalk.resume == null) {
                        withContext(Dispatchers.IO) { diskCache.clearWatchedPrefix() }
                    }
                    // A 429 is read from the read park, which [authorizedBody]
                    // armed when the page was refused: that park is the only
                    // evidence of WHY this attempt failed. With pages on disk
                    // there is an answer for Detail, so the walk buys nothing by
                    // starting again on the next caller - and on this account it
                    // can never finish, so "starting again" is all it can do
                    // (2026-12-02 18:13: five walks, 155 pages, nothing cached).
                    val rateLimited = bingeCatReadParkMs() > 0L
                    val holdingPages = watchedHistoryWalk.resume?.items?.isNotEmpty() == true
                    if (rateLimited && holdingPages) {
                        // F3 (2026-12-13): the ladder, not a flat ten minutes. A
                        // second rate-limited walk in a row means this account's
                        // ceiling is below what a full walk needs, and re-arming
                        // ten minutes each time is the `pages=42 outcome=failed
                        // parked=1` loop on every Home entry.
                        bingeCatWalkGate.armRateLimited(
                            retryAfterMs = null,
                            account = walkParkTag(token)
                        )
                    }
                    serveKept(kept, nowMs)
                }

                // m24: a truncated history is not the history - a cursor stall or
                // the ceiling leaves the tail unread. It is refused rather than
                // served as complete, and deliberately NOT cached as the timeline:
                // a stored partial would answer every later caller as if it were
                // the whole history. Its place is still held, so the next attempt
                // resumes - and those pages go to the PREFIX record, which only
                // ever answers one title at a time (2026-12-02).
                BingeCatHistoryWalk.Outcome.Truncated -> {
                    persistWatchedPrefix(mapped, activeProfile, token)
                    BingeCatWalkTrace.noteServeNone()
                    null
                }
            }
            // The walk's own outcome line (spec 2026-12-08, F2): pages landed,
            // how it ended, whether it resumed, and whether its park is armed -
            // read AFTER the branches so `outcome=failed parked=1` describes the
            // state this caller leaves the walk in.
            BingeCatWalkTrace.record(
                pages = watchedHistoryWalk.lastRunPages,
                result = when (outcome) {
                    is BingeCatHistoryWalk.Outcome.Complete -> BingeCatWalkTrace.Result.COMPLETE
                    BingeCatHistoryWalk.Outcome.Failed -> BingeCatWalkTrace.Result.FAILED
                    BingeCatHistoryWalk.Outcome.Truncated -> BingeCatWalkTrace.Result.TRUNCATED
                },
                resumed = watchedHistoryWalk.lastRunResumed,
                parked = bingeCatWalkParkMs(walkParkTag(token)) > 0L,
                cached = BingeCatLegMeter.countOf(BingeCatLegMeter.HISTORY_CACHED),
                elapsedMs = System.currentTimeMillis() - walkStartedAtMs,
                retryAfterSeconds = bingeCatLastRetryAfterSeconds()
            )
            answer
        }

    /**
     * The last good walk, named as what it is before it is served.
     *
     * F3 (2026-12-13): the paste read `outcome=failed ... cached=0` as "the
     * history was never cached", while the read had in fact answered with the
     * walk it kept from before the failure. Every kept-answer path goes through
     * here so the line says WHICH answer that was and how old it is, and a read
     * with nothing to keep says that instead of printing a zero.
     */
    private fun serveKept(
        kept: BingeCatCache.CachedWatchedHistory?,
        nowMs: Long
    ): BingeCatWatchedSnapshot? {
        if (kept == null) {
            BingeCatWalkTrace.noteServeNone()
        } else {
            BingeCatWalkTrace.noteServeStale(nowMs - kept.fetchedAtMs)
        }
        return kept?.snapshot
    }

    /**
     * Whether a parked tracker remove is DUE now, which is the walk's reason to
     * stand aside (F3, 2026-12-13).
     *
     * Due, not merely queued: an entry in a backoff window, spent, or held for a
     * leg that is not configured owes nothing this second, and a walk that
     * refused to run until every such entry cleared would never run again. A
     * false answer on any of those is what keeps the yield short-lived.
     */
    private fun trackerRemovesDue(nowMs: Long): Boolean {
        val app = context?.applicationContext ?: return false
        val entries = com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore.entries(app)
        val readyForWrites = isConfigured() && hasToken() &&
            mappedProfileId() != null && hasWriteScope()
        val due = entries.any { entry ->
            if (com.kennyb1201.kbstream.data.trackers.PendingTrackerRemoveRules.isSpent(entry)) return@any false
            if (com.kennyb1201.kbstream.data.trackers.PendingTrackerRemoveRules.isDue(entry, nowMs)) return@any true
            // A BingeCat remove held for not-configured/refused becomes due as
            // soon as the leg is ready with write scope again, so the reconnect
            // walk asks for its drain instead of waiting out the hold.
            readyForWrites &&
                entry.legOrNull == com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.BINGECAT &&
                entry.holdUntil > nowMs &&
                (entry.lastOutcome == TrackerRemoveOutcome.NOT_CONFIGURED.label ||
                    entry.lastOutcome == TrackerRemoveOutcome.REFUSED.label)
        }
        // A yield that does not ask for the drain is a walk stopped for a remove
        // nobody is delivering. The enqueue and the app start ask already; this
        // is the read that found one due, so it asks too - and the next read
        // finds the queue empty (or in its backoff) and walks.
        if (due) {
            com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesDrain.requestDrain(app)
        }
        return due
    }

    /**
     * The pages a walk landed before it could not finish, folded for a badge.
     *
     * The 2026-12-02 13:10 field paste reads `bingecat ... cached=watchlist 3,
     * saved 66, lists 46, watched 18` beside `historyWalk=5 historyPages=52
     * historyCached=0` and `last_error=429`. The one-page badge read answered
     * every time, so this account was never cold - but the WALK kept dying
     * around its tenth page, and a walk that does not finish is refused as a
     * timeline (m24), so nothing was cached and every Detail open asked a leg
     * that could not answer. The per-title store added for that same report
     * fills only from ANSWERED reads, so on this account it stayed empty too.
     *
     * This is the missing input: the pages the unfinished walk DID land. Its
     * answer is deliberately not a timeline - it is a newest-first PREFIX, so a
     * title found in it has genuinely watched episodes, while a title it does
     * not mention proves nothing. Callers therefore ask it about ONE title and
     * never feed it to the Upcoming rail, and a set it yields is worth keeping:
     * "episode 3 was watched" does not become false because page 11 of 30 was
     * rate limited.
     *
     * Null when there is no partial, when it belongs to another mapping,
     * profile or token, or when it is older than one cache window - the same
     * guards [BingeCatHistoryWalk.Resume.matches] applies to the resume, so a
     * partial is never attributed to somebody else's history.
     *
     * Since 2026-12-02 the answer also survives the process. The 15:41 paste is
     * the reason: `historyPages=52` with `historyCached=0` says this account's
     * walk has never reached its end (it is past the walk's 5,000-entry ceiling),
     * so on every cold start the in-memory prefix began empty and a Detail page
     * had to wait for a walk - the same 13 pages into the same `last_error=429` -
     * before it could tick anything. The walk now writes the prefix it holds to
     * its own disk record, under the same three guards and the same window, so
     * the first Detail open after a restart answers without a request. It is
     * still never the timeline: [watchedHistorySnapshot] does not read it and
     * nothing here writes [BingeCatCache.writeWatchedHistory].
     */
    suspend fun watchedHistoryPartial(
        nowMs: Long = System.currentTimeMillis()
    ): BingeCatWatchedSnapshot? {
        if (!isReady()) return null
        if (!BingeCatWriteRules.hasHistoryReadScope(store.scope())) return null
        val mapped = mappedProfileId() ?: return null
        val activeProfile = context?.let { ProfileStorage.activeProfileId(it) }
        // This process's held place first: it is the walk's own, so its guards
        // and its staleness window are the walk's.
        val held = watchedHistoryWalk.resume
        if (
            held != null &&
            held.matches(mapped, activeProfile, cacheToken()) &&
            nowMs - held.firstLandedAtMs < CACHE_TTL_MS &&
            held.items.isNotEmpty()
        ) {
            // A partial is a CACHED answer: it answered this read with no
            // network. Not counting it was why a session that served Detail from
            // a 17-page prefix still read `historyCached=0` (2026-12-09, F4).
            BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)
            return bingeCatWatchedSnapshot(held.items)
        }
        // Then the last process's, under the same guards and the same window.
        // Off the main thread: the Detail leg runs on it, and this record is up to
        // five thousand rows to parse - see [persistWatchedPrefix] for the other
        // half of that bargain.
        val token = cacheToken() ?: return null
        val stored = withContext(Dispatchers.IO) { diskCache.readWatchedPrefix(token) }
            ?: return null
        if (stored.mappedId != mapped || stored.profileId != activeProfile) return null
        if (nowMs - stored.fetchedAtMs >= CACHE_TTL_MS) return null
        if (stored.snapshot.shows.isEmpty()) return null
        BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)
        return stored.snapshot
    }

    /**
     * Writes the pages an unfinished walk has landed, so the next process does
     * not have to buy them again (2026-12-02).
     *
     * Called from the walk's own outcome, inside [watchedHistoryMutex], and only
     * when the walk is holding a place that grew: [watchedPrefixPages] is what
     * keeps a ceiling-held walk from re-encoding the same rows for every caller.
     * The stamp is the walk's own `firstLandedAtMs`, so the disk record expires
     * with the in-memory one instead of after it.
     */
    private suspend fun persistWatchedPrefix(
        mapped: Long,
        activeProfile: String?,
        token: String?
    ) {
        val held = watchedHistoryWalk.resume
        if (held == null) {
            // The walk dropped its place (a cursor that stopped answering,
            // 2026-12-10 F5). The prefix record on disk is that place's pages,
            // and the next walk will start at page zero: whatever it lands is
            // progress against an empty record, not against the dropped one.
            watchedPrefixPages = 0
            return
        }
        if (held.items.isEmpty()) return
        if (!held.matches(mapped, activeProfile, token)) return
        if (held.pagesFetched <= watchedPrefixPages) return
        if (token == null) return
        watchedPrefixPages = held.pagesFetched
        val record = BingeCatCache.CachedWatchedHistory(
            snapshot = bingeCatWatchedSnapshot(held.items),
            mappedId = mapped,
            profileId = activeProfile,
            fetchedAtMs = held.firstLandedAtMs,
            // The PLACE travels with its pages (F5): the next process resumes
            // here instead of paying these pages again.
            cursor = held.cursor,
            pages = held.pagesFetched
        )
        // The encode is five thousand rows on a 1.9GB box: off the caller's
        // thread, and a write that cannot land is not an error - the memory copy
        // is this process's answer and the next launch pays one walk it would
        // rather not.
        withContext(Dispatchers.IO) {
            runCatching { diskCache.writeWatchedPrefix(token, record) }
        }
    }

    /** Whether [record] is this mapping's and profile's, and still inside the TTL. */
    private fun servesWatchedHistory(
        record: BingeCatCache.CachedWatchedHistory?,
        mapped: Long,
        activeProfile: String?,
        nowMs: Long
    ): Boolean =
        record != null &&
            record.mappedId == mapped &&
            record.profileId == activeProfile &&
            nowMs - record.fetchedAtMs < CACHE_TTL_MS

    /**
     * The last good walk on disk, accepted only for THIS mapping and profile.
     *
     * The token fingerprint travels with the record, so a reconnected account's
     * file is recognised as somebody else's; the two ids are the same guards
     * every use of the memory copy applies.
     */
    private fun restoreWatchedHistory(
        mapped: Long,
        activeProfile: String?
    ): BingeCatCache.CachedWatchedHistory? {
        val token = cacheToken() ?: return null
        val restored = diskCache.readWatchedHistory(token) ?: return null
        if (restored.mappedId != mapped || restored.profileId != activeProfile) return null
        cachedWatchedHistory = restored
        return restored
    }

    /**
     * The recently watched rows, for the BingeCat section's own watched marker.
     *
     * One page: this is a badge hint, not a history mirror, and the marker only
     * ever shows on rows this same snapshot carries. `null` = the read failed;
     * an empty set = nothing watched.
     */
    private suspend fun readWatched(mapped: Long): Set<String>? {
        val body = authorizedBody { auth ->
            service.history(authorization = auth, profileId = mapped, limit = PAGE_SIZE)
        } ?: return null
        BingeCatLegMeter.record(BingeCatLegMeter.SNAPSHOT_LEGS)
        return body.items.mapNotNull { bingecatHistoryRow(it)?.watchedKey() }.toSet()
    }

    // ── Public lists (step 6: browse from Settings, import into the profile) ──
    //
    // The management surface behind Settings → BingeCat. Discovery is guarded by
    // `search:read` and the import by `lists:write`, so the two legs have their
    // own gates; the reads are account-agnostic (no profile in the path) while
    // the import is pinned to the mapped profile like every other write. Nothing
    // here touches Home: an imported list is the profile's own list afterwards,
    // and Library shows it through its ordinary list read.

    /** The category tree as this process last read it (null before any read). */
    @Volatile
    private var cachedCategories: List<BingeCatPublicCategory>? = null

    @Volatile
    private var categoriesReadAtMs: Long = 0L

    /** True when the stored grant carries `search:read`, discovery's own scope. */
    fun hasPublicListsScope(): Boolean =
        BingeCatWriteRules.hasPublicListsScope(store.scope())

    /** The last-read tree, for a screen that paints before it can wait. */
    fun cachedPublicCategories(): List<BingeCatPublicCategory>? = cachedCategories

    /**
     * The category tree, cached stale-while-revalidate (spec F2).
     *
     * Categories change slowly, so a tree read within [CACHE_TTL_MS] answers
     * without a request, and a FAILED refresh keeps the stale tree instead of
     * blanking the screen - the failure is recorded in diagnostics, which is
     * where a slow-drift bug is looked for.
     */
    suspend fun publicCategories(
        nowMs: Long = System.currentTimeMillis()
    ): BingeCatPublicBrowse<List<BingeCatPublicCategory>> {
        val stale = cachedCategories
        if (stale != null && nowMs - categoriesReadAtMs < CACHE_TTL_MS) {
            return BingeCatPublicBrowse.Loaded(stale)
        }
        BingeCatLegMeter.record(BingeCatLegMeter.PUBLIC_CATEGORY)
        val result = browseRead("categories", "public-categories") { auth ->
            service.publicListCategories(auth)
        }.mapLoaded { it.categories }
        return when (result) {
            is BingeCatPublicBrowse.Loaded -> {
                cachedCategories = result.value
                categoriesReadAtMs = nowMs
                result
            }

            is BingeCatPublicBrowse.Failed -> stale?.let { BingeCatPublicBrowse.Loaded(it) } ?: result

            else -> result
        }
    }

    /** One cached category page, and when it was read. */
    private data class CachedCategoryLists(
        val cards: List<BingeCatPublicListRow>,
        val readAtMs: Long
    )

    /** The category pages this process has read, by slug + drill + type. */
    @Volatile
    private var cachedCategoryLists: Map<CategoryKey, CachedCategoryLists> = emptyMap()

    private data class CategoryKey(
        val slug: String,
        val subcategory: String?,
        val type: String
    )

    /**
     * One category's list cards. `subcategory` drills into a child of the tree.
     *
     * Cached for [CACHE_TTL_MS] in memory, per (slug, subcategory, type) (F2.2,
     * 2026-11-30). This was the one remaining uncached read on an ordinary screen
     * visit: every drill into a category re-fired page 1, and walking back and
     * forth between two categories re-fired both. Public lists are
     * account-agnostic discovery, so no profile scoping is needed and no disk
     * record is worth it - a cold process simply reads once.
     *
     * A failed refresh serves the cached page instead of emptying the screen,
     * the same stale-while-revalidate rule the category tree keeps. Searches are
     * deliberately NOT cached: a typed query is a new question each time, and a
     * cached search would answer a changed string with the old results.
     */
    suspend fun publicListsInCategory(
        slug: String,
        subcategory: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): BingeCatPublicBrowse<List<BingeCatPublicListRow>> {
        if (slug.isBlank()) return BingeCatPublicBrowse.Failed("no-category")
        val type = BingeCatPublicListRules.categoryTypeWire()
        val key = CategoryKey(slug = slug, subcategory = subcategory, type = type)
        val stale = cachedCategoryLists[key]
        if (stale != null && nowMs - stale.readAtMs < CACHE_TTL_MS) {
            return BingeCatPublicBrowse.Loaded(stale.cards)
        }
        BingeCatLegMeter.record(BingeCatLegMeter.PUBLIC_CATEGORY)
        val result = browseRead("category $slug", "public-category") { auth ->
            service.publicListsInCategory(
                authorization = auth,
                slug = slug,
                subcategory = subcategory,
                type = type,
                limit = PUBLIC_LIST_PAGE_SIZE
            )
        }.mapLoaded { it.lists }
        return when (result) {
            is BingeCatPublicBrowse.Loaded -> {
                cachedCategoryLists = cachedCategoryLists +
                    (key to CachedCategoryLists(cards = result.value, readAtMs = nowMs))
                result
            }

            is BingeCatPublicBrowse.Failed ->
                stale?.let { BingeCatPublicBrowse.Loaded(it.cards) } ?: result

            else -> result
        }
    }

    /**
     * Public-list SEARCH - lists, never titles.
     *
     * The contract's `type` is `movie | series | anime | all` here (its category
     * route spells the same idea `movies | shows`), which is why the filter has
     * its own enum rather than sharing a string with the browse route.
     */
    suspend fun searchPublicLists(
        query: String,
        type: BingeCatSearchType = BingeCatSearchType.ALL
    ): BingeCatPublicBrowse<List<BingeCatPublicSearchResult>> {
        val trimmed = query.trim()
        if (!BingeCatPublicListRules.searchEnabled(trimmed)) {
            return BingeCatPublicBrowse.Loaded(emptyList())
        }
        BingeCatLegMeter.record(BingeCatLegMeter.PUBLIC_SEARCH)
        return browseRead("search $trimmed", "public-search") { auth ->
            service.searchPublicLists(
                authorization = auth,
                query = trimmed,
                type = type.wireValue,
                limit = PUBLIC_LIST_PAGE_SIZE
            )
        }
    }

    /**
     * Reads a public list's titles through `/lists/{ref}/items` (spec Q4).
     *
     * This IS the test call: the route is the only list-items read the contract
     * has, and its `ref` is a typed grammar. A 400/404/422 therefore means this
     * list's ref is not addressable - Q4b, titles only after import - and is
     * reported as [BingeCatTitleProbe.NotAddressable] rather than as an error.
     * Nothing is inferred from a cover collage: those are artwork.
     */
    suspend fun publicListTitles(ref: String): BingeCatTitleProbe {
        if (ref.isBlank()) return BingeCatTitleProbe.NotAddressable
        if (!isConfigured()) return BingeCatTitleProbe.NotAddressable
        if (!tokenOrRecoverRefusal()) return BingeCatTitleProbe.NotAddressable
        val token = ensureFreshToken()
            ?: return BingeCatTitleProbe.Failed("no-token")
        BingeCatLegMeter.record(BingeCatLegMeter.PUBLIC_PROBE)
        var response = runCatchingCancellable {
            service.listItems("Bearer $token", ref, page = 1, limit = PAGE_SIZE)
        }.getOrNull() ?: return BingeCatTitleProbe.Failed("network")
        if (response.code() == 401) {
            val refreshed = ensureFreshToken(force = true)
            if (refreshed != null) {
                response = runCatchingCancellable {
                    service.listItems("Bearer $refreshed", ref, page = 1, limit = PAGE_SIZE)
                }.getOrNull() ?: return BingeCatTitleProbe.Failed("network")
            }
            // Only a renewal that HAPPENED makes this 401 a verdict (2026-12-06).
            if (refreshed != null && response.code() == 401) {
                // A 401 refuses the ACCESS token, not the grant: keep the pair and
                // flag a reconnect, so the state says so and nothing prompts for it.
                store.markNeedsReconnect()
                forgetCache()
                BingeCatTrace.recordSession(false)
                return BingeCatTitleProbe.Failed("401")
            }
        }
        if (response.code() == 429) {
            BingeCatTrace.recordPublicListError("429")
            return BingeCatTitleProbe.Failed("429")
        }
        return when {
            response.isSuccessful -> {
                val body = response.body()
                val rows = body?.items.orEmpty().mapNotNull { bingecatListRow(it) }
                BingeCatTitleProbe.Titles(rows)
            }
            // The ref grammar did not accept this list's key: Q4b.
            response.code() == 400 || response.code() == 404 || response.code() == 422 ->
                BingeCatTitleProbe.NotAddressable

            response.code() == 403 -> {
                BingeCatTrace.recordPublicListError("403-scope")
                BingeCatTrace.recordNeedsReapproval(true)
                BingeCatTitleProbe.Failed("403-scope")
            }

            else -> {
                BingeCatTrace.recordPublicListError("http:${response.code()}")
                BingeCatTitleProbe.Failed("http:${response.code()}")
            }
        }
    }

    /**
     * Imports ONE public list into the mapped profile, as a job.
     *
     * The gates run before the request (connect + mapping, then `lists:write`),
     * the failure contract is the list writes' one (401 refreshes once and then
     * drops the session, 429 parks, 403 converges to needs-reapproval), and a
     * success drops this profile's BingeCat snapshot so the Library re-reads its
     * lists on the next open. One list per call, so [importId] is what every
     * verdict in the answer is about.
     */
    suspend fun importPublicList(
        importId: String,
        mode: BingeCatImportMode
    ): BingeCatImportAttempt {
        if (importId.isBlank()) return BingeCatImportAttempt.Failed("no-list")
        val mapped = if (isReady()) mappedProfileId() else null
        if (mapped == null) return BingeCatImportAttempt.NotReady
        if (!hasListsWriteScope()) {
            BingeCatTrace.recordNeedsReapproval(true)
            BingeCatTrace.recordImportFailure("403-scope")
            Log.i(TAG, "import skipped: grant has no ${BingeCatConfig.LISTS_WRITE_SCOPE} ($importId)")
            return BingeCatImportAttempt.NeedsReapproval
        }
        BingeCatTrace.recordNeedsReapproval(false)
        val parkedMs = bingeCatWriteParkMs()
        if (parkedMs > 0L) {
            BingeCatTrace.recordImportFailure("429")
            Log.i(TAG, "import skipped: parked for ${parkedMs}ms after a 429 ($importId)")
            return BingeCatImportAttempt.Failed("429")
        }
        BingeCatTrace.recordImportAttempt()
        return try {
            val token = ensureFreshToken()
            if (token == null) {
                BingeCatTrace.recordImportFailure("no-token")
                return BingeCatImportAttempt.Failed("no-token")
            }
            val body = BingeCatPublicListImportRequest(
                lists = listOf(
                    BingeCatPublicListImportItem(id = importId, importMode = mode.wireValue)
                ),
                enabled = true
            )
            var response = sendImport(token, mapped, body)
            if (response == null) {
                BingeCatTrace.recordImportFailure("network")
                return BingeCatImportAttempt.Failed("network")
            }
            if (response.code() == 401) {
                val refreshed = ensureFreshToken(force = true)
                if (refreshed != null) response = sendImport(refreshed, mapped, body)
                if (response == null) {
                    BingeCatTrace.recordImportFailure("network")
                    return BingeCatImportAttempt.Failed("network")
                }
                // A renewal that did not happen is not a verdict (2026-12-06).
                if (refreshed != null && response.code() == 401) {
                    // A 401 refuses the ACCESS token, not the grant: keep the pair and
                    // flag a reconnect, so the state says so and nothing prompts for it.
                    store.markNeedsReconnect()
                    forgetCache()
                    BingeCatTrace.recordSession(false)
                    BingeCatTrace.recordImportFailure("401")
                    return BingeCatImportAttempt.Failed("401")
                }
            }
            val retryAfter = BingeCatPublicListRules.pollSeconds(
                response.headers()["Retry-After"]
            )
            when {
                response.isSuccessful -> {
                    val accepted = response.body()
                    if (accepted == null) {
                        BingeCatTrace.recordImportFailure("empty")
                        Log.w(TAG, "import answered with no body ($importId)")
                        return BingeCatImportAttempt.Failed("empty")
                    }
                    // The imported list only reaches Library through the
                    // profile's own list read, so that read must not be served
                    // from the pre-import snapshot.
                    forgetCache()
                    val feedback = BingeCatPublicListRules.feedbackFor(accepted, importId)
                    // Diagnostics names the REASON CLASS for each verdict: a
                    // started/already-imported import is a success, and the two
                    // refusals are failures even though the request answered.
                    when (feedback) {
                        is BingeCatImportFeedback.Started -> BingeCatTrace.recordImportSuccess(
                            "$importId ${mode.wireValue} job=${feedback.jobId ?: "accepted"}"
                        )

                        BingeCatImportFeedback.AlreadyImported ->
                            BingeCatTrace.recordImportSuccess("$importId already-imported")

                        BingeCatImportFeedback.NotFound ->
                            BingeCatTrace.recordImportFailure("not-found")

                        is BingeCatImportFeedback.NotImportable ->
                            BingeCatTrace.recordImportFailure("not-importable")
                    }
                    Log.i(TAG, "import ok: $importId ${mode.wireValue} -> $feedback")
                    BingeCatImportAttempt.Answered(feedback, retryAfter)
                }

                noteBingeCatWriteRateLimit(
                    response.code(),
                    response.headers()["Retry-After"]
                ) -> {
                    BingeCatTrace.recordImportFailure("429")
                    Log.w(TAG, "import rate-limited: 429, leg parked ($importId)")
                    BingeCatImportAttempt.Failed("429")
                }

                response.code() == 403 -> {
                    BingeCatTrace.recordNeedsReapproval(true)
                    BingeCatTrace.recordImportFailure("403-scope")
                    Log.w(TAG, "import refused: 403 scope, needs re-approval ($importId)")
                    BingeCatImportAttempt.NeedsReapproval
                }

                // `import_already_running` is a state, not a fault: BingeCat
                // runs one import per profile, and the answer is to wait.
                response.code() == 409 -> {
                    BingeCatTrace.recordImportFailure("409-import-running")
                    BingeCatImportAttempt.Failed("import-running")
                }

                else -> {
                    val code = oauthError(response)
                    val raw = runCatching { response.errorBody()?.string() }.getOrNull()
                    BingeCatTrace.recordImportFailure(
                        code?.let { "http:${response.code()}:$it" } ?: "http:${response.code()}"
                    )
                    Log.e(
                        TAG,
                        "import failed: code=${response.code()} error=$code body=$raw ($importId)"
                    )
                    BingeCatImportAttempt.Failed(code ?: "http:${response.code()}")
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            BingeCatTrace.recordImportFailure(error.javaClass.simpleName)
            Log.e(TAG, "import error ($importId): ${error.message}", error)
            BingeCatImportAttempt.Failed(error.javaClass.simpleName)
        }
    }

    private suspend fun sendImport(
        token: String,
        profileId: Long,
        body: BingeCatPublicListImportRequest
    ): Response<BingeCatPublicListImportAccepted>? {
        BingeCatLegMeter.record(BingeCatLegMeter.WRITES)
        return runCatchingCancellable {
            service.importPublicLists("Bearer $token", profileId, body)
        }.getOrNull()
    }

    /**
     * One poll of the job an import was accepted as.
     *
     * Polled by the `status_url` the acceptance named (never by building a path
     * from the id), with the reads' 401 rule. A 429 or a transport fault is
     * [BingeCatJobPoll.Failed] and leaves the caller's loop to decide; the wait
     * between polls is the job's own `Retry-After`.
     */
    suspend fun pollImportJob(statusUrl: String): BingeCatJobPoll {
        if (statusUrl.isBlank()) return BingeCatJobPoll.Failed("no-job-url")
        val token = ensureFreshToken() ?: return BingeCatJobPoll.Failed("no-token")
        BingeCatLegMeter.record(BingeCatLegMeter.IMPORT_POLL)
        var response = runCatchingCancellable {
            service.job("Bearer $token", statusUrl)
        }.getOrNull() ?: return BingeCatJobPoll.Failed("network")
        if (response.code() == 401) {
            val refreshed = ensureFreshToken(force = true)
            if (refreshed != null) {
                response = runCatchingCancellable {
                    service.job("Bearer $refreshed", statusUrl)
                }.getOrNull() ?: return BingeCatJobPoll.Failed("network")
            }
            // Only a renewal that HAPPENED makes this 401 a verdict (2026-12-06).
            if (refreshed != null && response.code() == 401) {
                // A 401 refuses the ACCESS token, not the grant: keep the pair and
                // flag a reconnect, so the state says so and nothing prompts for it.
                store.markNeedsReconnect()
                forgetCache()
                BingeCatTrace.recordSession(false)
                return BingeCatJobPoll.Failed("401")
            }
        }
        if (response.code() == 429) {
            BingeCatTrace.recordImportFailure("429-poll")
            return BingeCatJobPoll.Failed("429")
        }
        if (!response.isSuccessful) {
            BingeCatTrace.recordImportFailure("http:${response.code()}-poll")
            return BingeCatJobPoll.Failed("http:${response.code()}")
        }
        val body = response.body() ?: return BingeCatJobPoll.Failed("empty")
        return BingeCatJobPoll.Status(
            outcome = BingeCatPublicListRules.jobOutcome(body.status, body.error),
            retryAfterSeconds = BingeCatPublicListRules.pollSeconds(
                response.headers()["Retry-After"]
            )
        )
    }

    /**
     * One discovery read with a live token, on the reads' failure contract.
     *
     * The scope gate runs BEFORE the request: a grant that never asked for
     * `search:read` is the reconnect STATE, not a 403 to discover at runtime.
     */
    private suspend fun <T> browseRead(
        label: String,
        traceLabel: String,
        call: suspend (String) -> Response<T>
    ): BingeCatPublicBrowse<T> {
        if (!isConfigured() || !tokenOrRecoverRefusal()) return BingeCatPublicBrowse.NotReady
        if (!hasPublicListsScope()) {
            BingeCatTrace.recordNeedsReapproval(true)
            BingeCatTrace.recordPublicListError("403-scope")
            Log.i(
                TAG,
                "public-list read skipped: grant has no ${BingeCatConfig.PUBLIC_LISTS_SCOPE} ($label)"
            )
            return BingeCatPublicBrowse.NeedsReapproval
        }
        BingeCatTrace.recordPublicListRead()
        val token = ensureFreshToken() ?: run {
            BingeCatTrace.recordPublicListError("no-token")
            return BingeCatPublicBrowse.Failed("no-token")
        }
        var response = runCatchingCancellable { call("Bearer $token") }.getOrNull()
        if (response == null) {
            BingeCatTrace.recordPublicListError("network")
            Log.w(TAG, "public-list read failed: network ($label)")
            return BingeCatPublicBrowse.Failed("network")
        }
        if (response.code() == 401) {
            val refreshed = ensureFreshToken(force = true)
            if (refreshed != null) {
                response = runCatchingCancellable { call("Bearer $refreshed") }.getOrNull()
            }
            if (response == null) {
                BingeCatTrace.recordPublicListError("network")
                return BingeCatPublicBrowse.Failed("network")
            }
            // Only a renewal that HAPPENED makes this 401 a verdict (2026-12-06).
            if (refreshed != null && response.code() == 401) {
                // A 401 refuses the ACCESS token, not the grant: keep the pair and
                // flag a reconnect, so the state says so and nothing prompts for it.
                store.markNeedsReconnect()
                forgetCache()
                BingeCatTrace.recordSession(false)
                BingeCatTrace.recordPublicListError("401")
                return BingeCatPublicBrowse.Failed("401")
            }
        }
        if (response.code() == 403) {
            BingeCatTrace.recordNeedsReapproval(true)
            BingeCatTrace.recordPublicListError("403-scope")
            return BingeCatPublicBrowse.NeedsReapproval
        }
        if (response.code() == 429) {
            BingeCatTrace.recordPublicListError("429")
            return BingeCatPublicBrowse.Failed("429")
        }
        val body = response.body()
        if (!response.isSuccessful || body == null) {
            BingeCatTrace.recordPublicListError("http:${response.code()}")
            Log.w(TAG, "public-list read failed: code=${response.code()} ($label/$traceLabel)")
            return BingeCatPublicBrowse.Failed("http:${response.code()}")
        }
        return BingeCatPublicBrowse.Loaded(body)
    }

    /** Maps a loaded discovery answer, keeping every gate's own answer. */
    private fun <T, R> BingeCatPublicBrowse<T>.mapLoaded(
        transform: (T) -> R
    ): BingeCatPublicBrowse<R> = when (this) {
        is BingeCatPublicBrowse.Loaded -> BingeCatPublicBrowse.Loaded(transform(value))
        BingeCatPublicBrowse.NeedsReapproval -> BingeCatPublicBrowse.NeedsReapproval
        BingeCatPublicBrowse.NotReady -> BingeCatPublicBrowse.NotReady
        is BingeCatPublicBrowse.Failed -> this
    }

    // ── Plumbing ─────────────────────────────────────────────────────────

    /**
     * One data call with a live token: refresh-on-401 once (single flight),
     * retry once, and never loop.
     *
     * A second 401 drops the session and records it - the spec's rule is
     * "degrade to disconnected, never to anonymous calls" - so the next screen
     * reads a real state instead of a token the server has already refused.
     */
    private suspend fun <T> authorizedBody(
        call: suspend (String) -> Response<T>
    ): T? {
        // R2: the gate is checked BEFORE anything is fired. Every BingeCat read
        // goes through here - the snapshot's four legs, listRows, profiles,
        // categories - so one check covers all of them, and a 429 noted by the
        // first leg stops the rest of that fan-out from firing too.
        if (bingeCatReadParkMs() > 0L) return null
        // No second error is recorded here (2026-12-06): [ensureFreshToken] has
        // already named the reason - `no-token` for a refusal, the server's own
        // verdict for a renewal that did not land - and overwriting the latter
        // with `no-token` is what made a 5xx read like a dead session in a paste.
        val token = ensureFreshToken() ?: return null
        var response = runCatchingCancellable { call("Bearer $token") }.getOrNull()
        if (response == null) {
            BingeCatTrace.recordError("network")
            return null
        }
        if (response.code() == 401) {
            // The renewal must have HAPPENED for this 401 to be a verdict: a
            // forced refresh that came back empty (no token, a 5xx, a 429, a
            // dropped connection) means the request was never retried with a
            // live credential, and marking the session here is how a server
            // hiccup at expiry became a reconnect prompt days later (2026-12-06).
            // [ensureFreshToken] has already reported the states it can vouch
            // for - a refusal marks the session there, a transient failure marks
            // nothing - so there is nothing to add but the exit.
            val refreshed = ensureFreshToken(force = true) ?: return null
            response = runCatchingCancellable { call("Bearer $refreshed") }.getOrNull()
            if (response == null) {
                BingeCatTrace.recordError("network")
                return null
            }
            if (response.code() == 401) {
                // A 401 refuses the ACCESS token, not the grant: keep the pair and
                // flag a reconnect, so the state says so and nothing prompts for it.
                store.markNeedsReconnect()
                forgetCache()
                BingeCatTrace.recordSession(false)
                BingeCatTrace.recordError("401")
                return null
            }
        }
        if (response.code() == 429) {
            // R1/R6: park for the FULL Retry-After (never clamped below it) and
            // remember it across restarts, so the revalidation clock cannot
            // re-fire this fan-out on the next screen.
            noteBingeCatReadRateLimit(response.headers()["Retry-After"])
            BingeCatTrace.recordError("429")
            return null
        }
        if (!response.isSuccessful) {
            BingeCatTrace.recordError("http:${response.code()}")
            return null
        }
        return response.body()
    }

    /**
     * A usable access token, refreshing it first when it is close to expiry.
     *
     * Null means "this call cannot be made right now". A null is only reported as
     * a DEAD session when it is one: a refusal (no session, a refresh answered
     * `invalid_grant`/401) marks the store as needing a reconnect, so the connect
     * flow is offered instead of the app quietly painting nothing (spec F2). A
     * renewal that failed without a verdict - a transport fault, a 5xx, a 429 -
     * keeps the pair and marks nothing, so the next call after the fault clears
     * uses the session this one could not renew (spec 2026-12-06).
     *
     * An EXPIRED access token is never handed out: the old code returned it when
     * there was no refresh token, which earned a 401 and then deleted the whole
     * pair - the field report's `no-token` with the mapping still in place.
     */
    private suspend fun ensureFreshToken(force: Boolean = false): String? {
        // F4: a pair that was minted but could not be persisted is retried here,
        // under the refresh lock so it can never race a newer save.
        if (unsavedMintedPair != null) {
            refreshMutex.withLock { retryUnsavedMintedPairLocked() }
        }
        val stored = store.read()
        // Nothing to call with, or a pair the server already refused: no request
        // is worth making, and the honest answer is "reconnect" - unless the
        // ACCOUNT has been handed a different pair since (F2). The stored pair is
        // kept as the fallback for a refusal, because it is what the one bounded
        // re-attempt below sends; a profile with NO pair still gets the honest
        // state (there is nothing to try).
        val refused = store.needsReconnect()
        val current = if (stored == null || refused) {
            adoptAccountPair() ?: stored
        } else {
            stored
        }
        if (current == null) {
            refuseSession()
            return null
        }
        val now = System.currentTimeMillis()
        // One bounded re-attempt of a pair the marker still calls refused
        // (2026-12-06). The marker is set by a verdict on the GRANT and by
        // nothing else now ([BingeCatRefreshRecovery.isGrantRefusal]), but a
        // marker written by an older build - or one whose verdict arrived on a
        // 5xx - must be able to clear itself: otherwise the only way out is the
        // QR code, which is what "BingeCat keeps disconnecting" meant.
        val retryRefused = store.needsReconnect() && claimRefusedRetry(now)
        // 2026-12-29: a pair the marker STILL calls refused is retried only when
        // this caller won the window's claim. The claim used to guard the
        // "token still fresh" shortcut alone, so an EXPIRED refused pair fell
        // through and POSTed its spent refresh token on EVERY call - the paste
        // read `listRowsNotReady=16 ... refresh=17` in 200 seconds. BingeCat
        // rotates on every refresh and invalidates the previous pair at once,
        // so replaying a spent token is the one request that must never go out.
        if (store.needsReconnect() && !retryRefused) return null
        if (!force && !retryRefused && current.expiresAtEpochMillis - now > EXPIRY_SKEW_MS) {
            return current.accessToken
        }
        val refreshToken = current.refreshToken
        if (refreshToken.isNullOrBlank()) {
            // Expired with no way to renew it from here. The token is still
            // offered ONCE: BingeCat can accept a token a clock-skewed expiry
            // calls dead, and a grant that never carried a refresh token has no
            // other way to work. What made this destructive was the 401 path
            // DELETING the pair - that now flags a reconnect instead, so a token
            // the server really has stopped accepting ends in the honest state
            // rather than in `no-token` with the mapping still in place.
            return current.accessToken
        }
        return refreshMutex.withLock {
            val storedLatest = store.read()
            // The same healing as the check before the lock (F2): a sync pull can
            // land the sibling's pair at any moment, including between that
            // check and this one - and the same fallback, for the same reason.
            val refusedLatest = store.needsReconnect()
            val latest = if (storedLatest == null || refusedLatest) {
                adoptAccountPair() ?: storedLatest
            } else {
                storedLatest
            }
            if (latest == null) {
                refuseSession()
                return@withLock null
            }
            // The same gate inside the lock: callers queued behind the refresh
            // that just earned `invalid_grant` saw the marker unset when they
            // claimed, and must not send the spent token again.
            if (store.needsReconnect() && !retryRefused) return@withLock null
            if (!force && !retryRefused && latest.expiresAtEpochMillis - now > EXPIRY_SKEW_MS) {
                return@withLock latest.accessToken
            }
            val latestRefresh = latest.refreshToken
            if (latestRefresh.isNullOrBlank()) {
                // The same rule as the check before the lock: a pair with no
                // refresh token (raced away, or a grant that never carried one)
                // is offered once, and the server's own answer is the verdict.
                return@withLock latest.accessToken
            }
            BingeCatLegMeter.record(BingeCatLegMeter.REFRESH)
            val response = runCatchingCancellable {
                service.refreshToken(
                    BingeCatRefreshTokenRequest(
                        refreshToken = latestRefresh,
                        clientId = BingeCatConfig.clientId
                    )
                )
            }.getOrNull()
            // A transport failure is not a verdict on the grant: the pair stays
            // and only this attempt fails, so a later call can still refresh.
            if (response == null) {
                BingeCatTrace.recordError("refresh-failed")
                recordRefreshOutcome(
                    generation = latest.generation,
                    adopted = false,
                    outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.TRANSIENT,
                    publish = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.GATED,
                    publishGeneration = latest.generation
                )
                return@withLock null
            }
            val granted = response.body()
            // Locals, because a property of another module's class cannot be
            // smart-cast (the same rule the device-code path follows).
            val access = granted?.accessToken?.takeIf { it.isNotBlank() }
            if (!response.isSuccessful || access == null) {
                // F3: name the server's verdict, not just "failed" - the next
                // paste then says WHY a reconnect was (or was not) needed.
                val verdict = BingeCatRefreshRecovery.verdict(response.code(), oauthError(response))
                BingeCatTrace.recordError(verdict)
                // The GRANT is only ended by an answer that is about the grant
                // (2026-12-06, [BingeCatRefreshRecovery.isGrantRefusal]): a 5xx,
                // a 429, a 408 or a success with no token in it is the server
                // answering badly at renewal time, not this pair being dead. The
                // pair stays, no marker is written, and the next call retries - a
                // permanent reconnect prompt has to be earned.
                if (!BingeCatRefreshRecovery.isGrantRefusal(verdict)) {
                    recordRefreshOutcome(
                        generation = latest.generation,
                        adopted = false,
                        outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.TRANSIENT,
                        publish = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.GATED,
                        publishGeneration = latest.generation
                    )
                    return@withLock null
                }
                // F1: `invalid_grant` is what a CONSUMED refresh token looks
                // like. BingeCat rotates the pair on every refresh, so two
                // devices refreshing the same grant before sync carries the
                // winner's pair across leave the loser presenting a token that
                // no longer exists - while a perfectly good newer pair is in the
                // account copy. Adopt it and retry ONCE before calling the
                // session lost.
                when (val recovered = retryWithAdoptedAccountPair(refused = latest)) {
                    is AdoptRetry.Recovered -> return@withLock recovered.token.accessToken
                    // The retry could not be made (transport, a 5xx): the
                    // adopted pair is still stored and may work on the next
                    // call, so this is not the reconnect state.
                    AdoptRetry.Unavailable -> return@withLock null
                    // Nothing to adopt, or the adopted pair was refused too: the
                    // grant really is gone, so it is flagged for the connect flow
                    // rather than retried on every read.
                    AdoptRetry.Refused -> {
                        // The recovery helper records the waited-refused line,
                        // including the gated publish outcome and generation.
                        refuseSession()
                    }
                }
                return@withLock null
            }
            val token = BingeCatToken(
                accessToken = access,
                refreshToken = granted.refreshToken ?: latestRefresh,
                expiresAtEpochMillis = BingeCatDeviceFlowRules.expiresAtEpochMillis(
                    createdAtEpochSeconds = granted.createdAtEpochSeconds,
                    expiresInSeconds = granted.expiresInSeconds,
                    nowMs = System.currentTimeMillis()
                ),
                scope = granted.scope ?: latest.scope,
                // A3 (spec 2026-12-29): account-aware, so a local copy ahead
                // of the account row cannot mint a colliding generation.
                generation = store.nextGeneration()
            )
            // Persisted BEFORE the token is returned: a refresh that rotated
            // the pair and never saved it leaves the next call holding a
            // refresh token BingeCat has already consumed.
            //
            // F4 (2026-11-27): and if it cannot be persisted, this does NOT
            // return null. The server has consumed the old refresh token, so
            // this pair is the only live one there is; reporting a failed
            // refresh would send the caller to `no-token` over a session that
            // works. It is kept in memory and retried on the next call, and the
            // access token is used right now.
            val saved = saveMintedPair(token)
            // A refresh ROTATES the pair (and may invalidate the old refresh
            // token), so the account copy is now stale: push the new one or a
            // sibling is signed out as soon as its own copy expires. Only when
            // it was actually stored - the blob is built FROM the store, so a
            // failed save has nothing truthful to publish.
            val publish = if (saved) {
                publishAuthToSync()
            } else {
                com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.PUBLISH_FAILED
            }
            recordRefreshOutcome(
                generation = token.generation,
                adopted = false,
                outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.REFRESHED,
                generationBefore = latest.generation,
                publish = publish,
                publishGeneration = token.generation
            )
            if (retryRefused) {
                com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
            }
            token.accessToken
        }
    }

    /**
     * Persists a pair the server has just minted, or keeps it for another try
     * (F4, 2026-11-27).
     *
     * A refresh ROTATES the pair, so by the time this runs the previous refresh
     * token is already consumed server-side and `token` is the only live one
     * anywhere. The old code did `runCatching { store.save(token) }.getOrNull()
     * ?: return null`, which turned a store failure into "the refresh failed":
     * the pair was dropped, the next call presented a dead refresh token, and the
     * grant was gone for every device. So a failed save is retried once in place
     * and then held in [unsavedMintedPair] for [retryUnsavedMintedPairLocked].
     *
     * Returns whether the pair reached the store. The caller uses the token
     * either way - it is live - but must not publish a blob it could not store.
     */
    private suspend fun saveMintedPair(token: BingeCatToken): Boolean {
        repeat(MINTED_PAIR_SAVE_ATTEMPTS) { attempt ->
            if (runCatching { store.save(token) }.isSuccess) {
                unsavedMintedPair = null
                return true
            }
            if (attempt < MINTED_PAIR_SAVE_ATTEMPTS - 1) {
                delay(MINTED_PAIR_RETRY_MS)
            }
        }
        unsavedMintedPair = token
        BingeCatTrace.recordError("save-failed")
        return false
    }

    /**
     * The next-call half of [saveMintedPair], called under [refreshMutex].
     *
     * On success the pair is published, because the reason it was not published
     * when it was minted is the same failure that is now over: a sibling should
     * not wait for this device's next refresh to learn the pair.
     */
    private suspend fun retryUnsavedMintedPairLocked() {
        val pending = unsavedMintedPair ?: return
        if (runCatching { store.save(pending) }.isFailure) return
        unsavedMintedPair = null
        publishAuthToSync()
    }

    /**
     * Adopts the account's session when it is a DIFFERENT pair (F2).
     *
     * The refusal marker is local and names the access token it was recorded
     * against, so it stops applying once the account holds a different pair
     * ([BingeCatTokenStore.needsReconnect]). That test compares ACCESS tokens,
     * which covers the ordinary rotation - but a pair whose access token was
     * still valid can rotate its refresh token alone, and the profile then keeps
     * a marker over a session that has already been replaced. Reading the account
     * copy again here closes both shapes: a sibling's pair that landed after this
     * device flagged itself heals on the next BingeCat use, with no QR code.
     *
     * Returns null when there is nothing to adopt - the same pair, no account
     * copy, or a deliberate disconnect, which is a decision and not a rotation.
     */
    private fun adoptAccountPair(): BingeCatToken? {
        val pair = BingeCatRefreshRecovery.adoptable(
            signedOut = store.isSignedOut(),
            // THIS profile's own copy is the pair the marker was recorded
            // against - a sync pull writes the account store only, so the two
            // differ exactly when a sibling has rotated the pair since.
            held = store.readLocal(),
            account = store.readAccount(),
            refusedAccessToken = store.refusedAccessToken()
        ) ?: return null
        // save() is what retires the marker: it clears `needsReconnect` and the
        // refused token, and writes the pair to this profile AND the account.
        if (runCatching { store.save(pair) }.isFailure) return null
        refusedRetryAtMs.set(0L)
        com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        return pair
    }

    /**
     * How one attempt with the account's pair ended.
     *
     * Three answers, because only one of them may end the session: [Refused] is
     * a verdict on the grant, and [Unavailable] is the retry not happening -
     * there was no newer pair to adopt, or the call failed for a reason that says
     * nothing about the pair it sent (transport, 5xx, 429). The caller used to
     * read a null as "the grant is gone", which made an unrelated server fault at
     * renewal time a permanent reconnect (2026-12-06).
     */
    private sealed interface AdoptRetry {
        /** The adopted pair was refreshed: this is the pair now in the store. */
        data class Recovered(val token: BingeCatToken) : AdoptRetry

        /** BingeCat refused the adopted pair too. The grant really is gone. */
        data object Refused : AdoptRetry

        /** No retry was made, or it failed without a verdict on the grant. */
        data object Unavailable : AdoptRetry
    }

    /**
     * F1: one refresh attempt with the account's pair, after the pair that was
     * sent got refused.
     *
     * Exactly one - a genuinely revoked grant refuses twice and lands in the same
     * honest `needsReconnect` state as before, while a lost rotation race
     * recovers silently. The refused pair is never deleted: it stays until the
     * adopted pair replaces it (the builds 242-253 lesson).
     *
     * A successful retry answers [AdoptRetry.Recovered] with the ROTATED pair (a
     * refresh rotates again, so it must be saved and published, not just
     * returned); a refusal and a retry that could not be completed are different
     * answers, because only the first ends the session (see [AdoptRetry]).
     */
    private suspend fun retryWithAdoptedAccountPair(refused: BingeCatToken): AdoptRetry {
        val account = awaitAdoptableAccountPair(refused) ?: return refuseRecovery(refused)
        val adoptedRefresh = account.refreshToken?.takeIf { it.isNotBlank() }
            ?: return refuseRecovery(refused)
        // The pair that was just refused is not an answer.
        if (adoptedRefresh == refused.refreshToken) return refuseRecovery(refused)
        // Adopted before the retry, so the marker is retired and a failure here
        // is recorded against the pair that actually failed.
        if (runCatching { store.save(account) }.isFailure) return refuseRecovery(refused)
        val response = runCatchingCancellable {
            service.refreshToken(
                BingeCatRefreshTokenRequest(
                    refreshToken = adoptedRefresh,
                    clientId = BingeCatConfig.clientId
                )
            )
        }.getOrNull() ?: run {
            recordRefreshOutcome(
                generation = account.generation,
                adopted = true,
                outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.TRANSIENT,
                generationBefore = refused.generation,
                recovery = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.RECOVERY_WAITED_ADOPTED,
                publish = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.GATED,
                publishGeneration = account.generation
            )
            return AdoptRetry.Unavailable
        }
        val granted = response.body()
        val access = granted?.accessToken?.takeIf { it.isNotBlank() }
        if (!response.isSuccessful || access == null) {
            // The adopted pair's answer decides: only a verdict on the grant
            // ends the session, exactly as the first attempt's would have (see
            // [BingeCatRefreshRecovery.isGrantRefusal]). Nothing more is tried
            // either way - one retry is the whole budget.
            val verdict = BingeCatRefreshRecovery.verdict(response.code(), oauthError(response))
            BingeCatTrace.recordError(verdict)
            return if (BingeCatRefreshRecovery.isGrantRefusal(verdict)) {
                refuseRecovery(refused)
            } else {
                recordRefreshOutcome(
                    generation = account.generation,
                    adopted = true,
                    outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.TRANSIENT,
                    generationBefore = refused.generation,
                    recovery = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.RECOVERY_WAITED_ADOPTED,
                    publish = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.GATED,
                    publishGeneration = account.generation
                )
                AdoptRetry.Unavailable
            }
        }
        val token = BingeCatToken(
            accessToken = access,
            refreshToken = granted.refreshToken ?: adoptedRefresh,
            expiresAtEpochMillis = BingeCatDeviceFlowRules.expiresAtEpochMillis(
                createdAtEpochSeconds = granted.createdAtEpochSeconds,
                expiresInSeconds = granted.expiresInSeconds,
                nowMs = System.currentTimeMillis()
            ),
            scope = granted.scope ?: account.scope,
            // A3 (spec 2026-12-29): one past everything this device can see,
            // including the account copy the adopted pair just landed in.
            generation = store.nextGeneration()
        )
        // F4 applies here too: this pair was minted, and the adopted one is
        // already spent.
        val saved = saveMintedPair(token)
        // This refresh rotated the pair as well: the siblings are now one
        // generation behind, and the account copy has to carry the newest one.
        val publish = if (saved) {
            publishAuthToSync()
        } else {
            com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.PUBLISH_FAILED
        }
        BingeCatTrace.recordError(BingeCatRefreshRecovery.RECOVERED)
        recordRefreshOutcome(
            generation = token.generation,
            adopted = true,
            outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.ADOPTED,
            generationBefore = refused.generation,
            recovery = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.RECOVERY_WAITED_ADOPTED,
            publish = publish,
            publishGeneration = token.generation
        )
        // The healed pair is a pinned rail's evidence changing: bump so Home
        // unholds any rail that was waiting on the refused session.
        com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        return AdoptRetry.Recovered(token)
    }

    /**
     * A1: bounded recovery after a refused refresh, the same shape and bound as
     * Trakt Batch B. Pull the account copy once (bounded) and re-read it up to
     * [BINGECAT_REFRESH_RECOVERY_ATTEMPTS] times, sleeping at most
     * [BINGECAT_REFRESH_RECOVERY_WAIT_MS] between reads. A recovered pair is
     * returned; null means the refusal stands.
     */
    private suspend fun awaitAdoptableAccountPair(refused: BingeCatToken): BingeCatToken? {
        context?.applicationContext?.let { app ->
            withTimeoutOrNull(BINGECAT_REFRESH_RECOVERY_PULL_TIMEOUT_MS) {
                runCatching {
                    com.kennyb1201.kbstream.data.sync.SupabaseSync.pullPrefsNow(app)
                }
            }
        }
        var attempt = 0
        while (attempt < BINGECAT_REFRESH_RECOVERY_ATTEMPTS) {
            val account = BingeCatRefreshRecovery.adoptable(
                signedOut = store.isSignedOut(),
                // The pair that was ACTUALLY sent, not a fresh read:
                // `store.read()` answers account-first, so reading again would
                // compare the account copy with itself and never see the
                // sibling's rotation.
                held = refused,
                // Re-read on every pass: the sibling's publish and pull can
                // land during the bounded wait, not only during the failed call.
                account = store.readAccount(),
                refusedAccessToken = store.refusedAccessToken()
            )
            if (account != null) return account
            if (attempt < BINGECAT_REFRESH_RECOVERY_ATTEMPTS - 1) {
                delay(BINGECAT_REFRESH_RECOVERY_WAIT_MS)
            }
            attempt++
        }
        return null
    }

    /** Records a failed bounded wait and answers the latch path. */
    private fun refuseRecovery(refused: BingeCatToken): AdoptRetry {
        val latest = store.read() ?: refused
        recordRefreshOutcome(
            generation = latest.generation,
            adopted = false,
            outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.REFUSED,
            generationBefore = refused.generation,
            recovery = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.RECOVERY_WAITED_REFUSED,
            publish = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.GATED,
            publishGeneration = latest.generation
        )
        return AdoptRetry.Refused
    }

    /** The one `sync auth:` diagnostics line per tracker (spec F6). */
    private fun recordRefreshOutcome(
        generation: Long,
        adopted: Boolean,
        outcome: String,
        generationBefore: Long? = null,
        recovery: String? = null,
        publish: String? = null,
        publishGeneration: Long? = null
    ) {
        com.kennyb1201.kbstream.data.sync.TrackerRefreshTrace.record(
            context = context,
            tracker = com.kennyb1201.kbstream.data.sync.TrackerRefreshTrace.BINGECAT,
            generation = generation,
            adopted = adopted,
            outcome = outcome,
            generationBefore = generationBefore,
            recovery = recovery,
            publish = publish,
            publishGeneration = publishGeneration
        )
    }

    /**
     * The honest report of a session that cannot call BingeCat.
     *
     * The store keeps its pair (see [BingeCatTokenStore.markNeedsReconnect]) and
     * this records the state the viewer needs: not connected, reconnect needed.
     * The reason stays ["no-token"] so the diagnostics line names the same cause
     * the gates answered with.
     */
    private fun refuseSession() {
        // Only a STORED pair can be "refused". A profile that never connected
        // has nothing to refuse, and must not be given a marker that would then
        // ask it to reconnect out of a clean "not connected" state.
        if (store.read() != null) store.markNeedsReconnect()
        forgetCache()
        com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        val reconnect = needsReconnect()
        BingeCatTrace.recordSession(false)
        BingeCatTrace.recordNeedsReconnect(reconnect)
        BingeCatTrace.recordNeedsReapproval(reconnect)
        BingeCatTrace.recordError("no-token")
    }

    /** The OAuth `error` code in a non-2xx body, parsed with the token adapter. */
    private fun oauthError(response: Response<*>): String? {
        val raw = runCatching { response.errorBody()?.string() }.getOrNull() ?: return null
        if (raw.isBlank()) return null
        return runCatching {
            moshi.adapter(BingeCatTokenResponse::class.java).fromJson(raw)?.error
        }.getOrNull()
    }
}
