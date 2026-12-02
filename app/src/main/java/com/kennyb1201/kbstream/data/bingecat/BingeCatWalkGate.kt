package com.kennyb1201.kbstream.data.bingecat

/**
 * The watched-history WALK's own park, separate from the read leg's (spec
 * 2026-12-03, from the 2026-12-02 18:13 field paste).
 *
 * That paste reads `bingecat: … last_error=429 cached=none` beside
 * `historyWalk=5 historyPages=155 historyCached=0` and `read_park=0s`, on a
 * device that had been up for six minutes. So: five walks, 155 pages, nothing
 * cached - the walk died on the rate limit, the 429's own park lapsed (it is
 * the server's short window, seconds), and the next caller started again. The
 * failure backoff covers the automatic path, but a forced read skips it, and
 * this account's timeline is past the walk's 5,000-entry ceiling, so no walk
 * can ever finish here: every restart of the walk buys pages it will never be
 * able to certify.
 *
 * The read park cannot be the answer either. It gates the whole read leg -
 * watchlist, saved, lists - and parking that for half an hour to stop a walk
 * would leave those empty for half an hour too, which is the opposite of what
 * the account needs once the limit clears.
 *
 * So this gate is about the WALK only, and it outranks the forced path: once a
 * rate-limited walk has pages on disk to answer from, nothing re-walks the
 * timeline until the gate lapses. [WALK_PARK_MS] is one cache window - the same
 * window the completed timeline is trusted for - so a limit that clears is
 * picked up by the first caller after it, and a limit that does not stops
 * costing anything.
 *
 * Process-wide, like [bingeCatReadGuard]: the park is a statement about the
 * account's quota, and a repository rebuilt per screen must not carry a fresh
 * one.
 */
internal class BingeCatWalkGate(
    private val clock: () -> Long = System::currentTimeMillis
) {

    @Volatile
    private var blockedUntilMs = 0L

    /**
     * Blocks the walk for [waitMs] from now.
     *
     * A later deadline always wins: a second failed walk arriving beside the
     * first must not shorten the wait, and an attempt already in flight when
     * the gate lands must not be able to pull it back in.
     */
    @Synchronized
    fun arm(waitMs: Long) {
        if (waitMs <= 0L) return
        val until = clock() + waitMs
        if (until > blockedUntilMs) blockedUntilMs = until
    }

    /** Milliseconds the walk is parked for; 0 when a walk may run now. */
    @Synchronized
    fun blockedForMs(): Long = (blockedUntilMs - clock()).coerceAtLeast(0L)

    /** Test hook: forgets the park. */
    @Synchronized
    internal fun resetForTest() {
        blockedUntilMs = 0L
    }
}

/**
 * How long a rate-limited walk stops re-walking.
 *
 * One cache window, restated rather than imported because
 * [BingeCatRepository.CACHE_TTL_MS] is private: the point is that the walk is
 * parked for exactly as long as the timeline it serves is trusted, so nothing
 * about the answer's freshness changes - only how much is spent re-learning
 * that the account is over its limit.
 */
internal const val BINGECAT_WALK_PARK_MS = 30L * 60L * 1_000L

/** The walk's single gate instance (see [BingeCatWalkGate]). */
internal val bingeCatWalkGate = BingeCatWalkGate()

/** Milliseconds the BingeCat walk is parked for; 0 = a walk may run now. */
internal fun bingeCatWalkParkMs(): Long = bingeCatWalkGate.blockedForMs()
