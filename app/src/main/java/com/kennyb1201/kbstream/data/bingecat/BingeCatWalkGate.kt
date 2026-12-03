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
 * One instance, process-wide, like [bingeCatReadGuard] - but keyed per ACCOUNT
 * inside (2026-12-03): a repository rebuilt per screen must not carry a fresh
 * gate, and a park earned by one profile's connection must not stop another's
 * walk. The diagnostics line prints the longest park any account holds, because
 * it has no account in hand; the walk itself always asks its own.
 */
internal class BingeCatWalkGate(
    private val clock: () -> Long = System::currentTimeMillis
) {

    /**
     * One deadline per ACCOUNT (2026-12-03).
     *
     * The same field report that commissioned the per-account Simkl park applies
     * here: every profile can hold its own BingeCat connection, so a 429 earned
     * by one account's history says nothing about another's allowance. A single
     * process-wide deadline - the first shape of this gate - stopped the walks of
     * every profile on the box at once.
     */
    private val blockedUntilByAccount = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Blocks one account's walk for [waitMs] from now.
     *
     * A later deadline always wins: a second failed walk arriving beside the
     * first must not shorten the wait, and an attempt already in flight when
     * the gate lands must not be able to pull it back in.
     */
    @Synchronized
    fun arm(waitMs: Long, account: String = NO_ACCOUNT) {
        if (waitMs <= 0L) return
        val until = clock() + waitMs
        blockedUntilByAccount.merge(account, until) { held, fresh -> maxOf(held, fresh) }
    }

    /** Milliseconds [account]'s walk is parked for; 0 when it may run now. */
    @Synchronized
    fun blockedForMs(account: String): Long =
        (blockedUntilByAccount[account]?.minus(clock()) ?: 0L).coerceAtLeast(0L)

    /**
     * The longest walk park held by any account, for the diagnostics line.
     *
     * The paste has no account in hand when it renders `walk_park=`, and the
     * question that line answers is "is some account still sitting this out?",
     * so the maximum, not a chosen account's value.
     */
    @Synchronized
    fun blockedForMs(): Long =
        blockedUntilByAccount.values.maxOrNull()?.let { (it - clock()).coerceAtLeast(0L) } ?: 0L

    /** Test hook: forgets every park. */
    @Synchronized
    internal fun resetForTest() {
        blockedUntilByAccount.clear()
    }

    companion object {
        /** The tag a caller with no account in hand uses (tests, and the JVM). */
        const val NO_ACCOUNT = ""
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

/**
 * Which account the BingeCat guards are parking right now (2026-12-03).
 *
 * The guards are process-wide singletons but their parks are per connection,
 * and the connection is per profile. Resolved through a provider rather than
 * passed at each of the read/write call sites (there are more than twenty, and
 * a missed one would park the old, wrong bucket), and installed at app start
 * beside the park stores (see `installRateLimitParkStores`).
 *
 * Pure by default: a guard built in a JVM test parks for the one account it is
 * asked about, and an installation that never happens leaves the old
 * process-wide behavior rather than breaking a read.
 */
@Volatile
internal var bingeCatParkAccountProvider: () -> String = { BingeCatWalkGate.NO_ACCOUNT }

/** The walk's single gate instance (see [BingeCatWalkGate]). */
internal val bingeCatWalkGate = BingeCatWalkGate()

/** Milliseconds the BingeCat walk is parked for; 0 = a walk may run now. */
internal fun bingeCatWalkParkMs(): Long = bingeCatWalkGate.blockedForMs()

/** Milliseconds [account]'s walk is parked for; 0 when that account may walk. */
internal fun bingeCatWalkParkMs(account: String): Long = bingeCatWalkGate.blockedForMs(account)
