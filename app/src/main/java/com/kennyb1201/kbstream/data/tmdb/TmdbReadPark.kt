package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.data.network.NoParkUntilStore
import com.kennyb1201.kbstream.data.network.ParkUntilStore
import com.kennyb1201.kbstream.data.network.retryAfterParkMs

/**
 * TMDB's READ 429 park (spec 2026-11-30, F1).
 *
 * TMDB is the app's biggest request source and was the only rate-limited leg
 * with no park at all. The 19:56 paste on 2026-11-29 reads `tmdb=2765` of
 * `total=3591` - 77% of the session - and every one of those call sites wraps
 * its request in `runCatchingCancellable { … }.getOrNull()`, so a 429 is
 * discarded exactly like a timeout: the next build, rail or focus resolve asks
 * again at full price. `RateLimitParkInstall` installs a persisted park for
 * BingeCat, Kitsu, AniList, MAL and Trakt; TMDB appeared in neither it nor
 * Simkl's own store, so this is the missing safety net.
 *
 * Modeled on the Simkl park with two deliberate omissions:
 *
 *  - **No burst ceiling.** Simkl's 10-minute ceiling exists because Simkl
 *    classifies 429 bodies into burst vs daily. TMDB's 429 bodies carry no such
 *    documented class here and no classifier exists, so there is nothing to
 *    attach a ceiling to. The `Retry-After` header is honoured whole, unclamped
 *    above, with the shared 5 s floor and 60 s default
 *    ([retryAfterParkMs]).
 *  - **No plain-failure backoff.** TMDB failures are fail-soft by design (a miss
 *    is not cached and the next attempt re-asks). A blanket backoff on every IO
 *    error or timeout would delay a legitimate retry for no quota reason. Only
 *    a 429 parks.
 *
 * One bucket, not per-leg: TMDB's limit is per API key and this app has one
 * key, unlike Simkl's per-leg guards.
 *
 * Process-wide, like the other guards: a repository is constructed per screen,
 * and a park that reset with each construction would not exist. [attachParkStore]
 * gives it the persisted deadline so a restart does not re-learn the 429 by
 * firing the fan-out that earned it.
 */
internal class TmdbReadGuard(
    private val clock: () -> Long = System::currentTimeMillis,
    private var parkStore: ParkUntilStore = NoParkUntilStore
) {

    @Volatile
    private var parkedUntilMs = parkStore.readParkUntilMs()

    private var loadedFromStore = false

    /**
     * Points the running guard at the persisted park.
     *
     * Separate from the constructor because this guard is created before an
     * Android `Context` exists. A future deadline is honoured; an expired one is
     * simply no park, because the arithmetic already treats the past as free.
     */
    @Synchronized
    fun attachParkStore(store: ParkUntilStore) {
        parkStore = store
        loadedFromStore = false
    }

    /** Reads the persisted deadline on the first gate check, never at attach. */
    @Synchronized
    private fun ensureLoaded() {
        if (loadedFromStore) return
        loadedFromStore = true
        parkedUntilMs = maxOf(parkedUntilMs, parkStore.readParkUntilMs())
    }

    /**
     * Parks the read bucket for [waitMs] from [nowMs].
     *
     * A later deadline always wins: two 429s arriving together must not shorten
     * each other's wait, and a call already in flight when the park lands must
     * not be able to pull it back in.
     */
    @Synchronized
    fun parkFor(waitMs: Long, nowMs: Long = clock()): Long {
        ensureLoaded()
        val until = nowMs + waitMs.coerceAtLeast(0L)
        parkedUntilMs = maxOf(parkedUntilMs, until)
        parkStore.writeParkUntilMs(parkedUntilMs)
        return parkedUntilMs
    }

    /** Milliseconds the read bucket is parked for; 0 when a read may go now. */
    @Synchronized
    fun parkedForMs(nowMs: Long = clock()): Long {
        ensureLoaded()
        return (parkedUntilMs - nowMs).coerceAtLeast(0L)
    }

    /** Test hook: forgets the park and stops writing to any store. */
    @Synchronized
    fun resetForTest() {
        parkedUntilMs = 0L
        loadedFromStore = false
        parkStore = NoParkUntilStore
    }
}

/** The process-wide TMDB read guard (see [TmdbReadGuard]). */
internal val tmdbReadGuard = TmdbReadGuard()

/** True while TMDB has told this process to wait. */
internal fun tmdbReadParked(nowMs: Long = System.currentTimeMillis()): Boolean =
    tmdbReadGuard.parkedForMs(nowMs) > 0L

/** Milliseconds remaining on the TMDB read park; 0 when reads may go now. */
internal fun tmdbReadParkRemainingMs(nowMs: Long = System.currentTimeMillis()): Long =
    tmdbReadGuard.parkedForMs(nowMs)

/**
 * Parks the read bucket from one 429's `Retry-After` header and answers the
 * deadline it parked to.
 *
 * The header goes through [retryAfterParkMs] rather than a bare parse, so a
 * header of `0`, a negative value or a missing one cannot shorten the wait to
 * nothing when the server meant "wait".
 */
internal fun noteTmdbRateLimit(
    retryAfterHeader: String?,
    nowMs: Long = System.currentTimeMillis()
): Long {
    val waitMs = retryAfterParkMs(retryAfterHeader)
    return tmdbReadGuard.parkFor(waitMs, nowMs)
}

/**
 * Parks for a response status - and only for a 429.
 *
 * Every other status returns 0 and touches nothing: a 5xx or a 404 is not the
 * server asking for quiet, and turning those into backoff would delay the next
 * legitimate retry (see the class docs).
 */
internal fun noteTmdbResponse(
    code: Int,
    retryAfterHeader: String?,
    nowMs: Long = System.currentTimeMillis()
): Long {
    if (code != 429) return 0L
    return noteTmdbRateLimit(retryAfterHeader, nowMs)
}
