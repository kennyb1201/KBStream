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
     * How many rate-limited walks in a row each account has earned.
     *
     * F3 of the 2026-12-13 tracker spec: the park was a flat ten minutes, so an
     * account whose ceiling is simply below its history size re-walked every ten
     * minutes forever - `pages=42 outcome=failed parked=1` on every entry, which
     * is the paste this ladder exists for.
     */
    private val rateLimitRunByAccount = java.util.concurrent.ConcurrentHashMap<String, Int>()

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

    /**
     * Blocks one account's walk after a rate-limited failure, on the ladder
     * (ten minutes, thirty, two hours, six), and returns the wait it used.
     *
     * [retryAfterMs] - the server's own `Retry-After` when the response carried
     * one - is a FLOOR, never a shortening: a server that asks for an hour is
     * not argued with because the ladder's first rung is ten minutes.
     */
    @Synchronized
    fun armRateLimited(retryAfterMs: Long?, account: String = NO_ACCOUNT): Long {
        val run = (rateLimitRunByAccount[account] ?: 0) + 1
        rateLimitRunByAccount[account] = run
        val waitMs = BingeCatWalkParkRules.honoured(ladderMs = BingeCatWalkParkRules.parkFor(run), retryAfterMs = retryAfterMs)
        arm(waitMs, account)
        return waitMs
    }

    /**
     * A walk that finished clears the ladder for that account.
     *
     * Reset on COMPLETION, not on a park lapsing: a lapse only says the window
     * passed, and resetting there would put every account back on the ten-minute
     * rung and re-create the loop this ladder exists to stop.
     */
    @Synchronized
    fun noteWalkCompleted(account: String = NO_ACCOUNT) {
        rateLimitRunByAccount.remove(account)
    }

    /** The rung [account] is on, for diagnostics and tests. */
    @Synchronized
    fun rateLimitRun(account: String = NO_ACCOUNT): Int = rateLimitRunByAccount[account] ?: 0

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
        rateLimitRunByAccount.clear()
    }

    companion object {
        /** The tag a caller with no account in hand uses (tests, and the JVM). */
        const val NO_ACCOUNT = ""
    }
}

/**
 * How long a rate-limited walk stops re-walking.
 *
 * TEN minutes, deliberately SHORTER than one cache window (spec 2026-12-09,
 * F4). It used to be exactly one window, the same 30 minutes the timelines are
 * trusted for - and so was the failure backoff, and so was the walk's held
 * place. The paste's `resumed=0` was the arithmetic: by the time the backoff let
 * a walk through, the place it could have resumed from had expired, and every
 * attempt bought the first seventeen pages again. A park that lapses INSIDE the
 * resume window lets the next attempt continue where the last one stopped, which
 * is what turns three restarts into one completed walk. The held place itself
 * still expires with one cache window; the park is the shorter clock on purpose.
 */
internal const val BINGECAT_WALK_PARK_MS = 10L * 60L * 1_000L

/**
 * The ladder a walk's repeated 429 failures climb (F3, 2026-12-13).
 *
 * Ten minutes - the first rung - is [BINGECAT_WALK_PARK_MS], deliberately
 * shorter than one cache window so a one-off limit is picked up by the next
 * caller with the resume place still held. A SECOND rate-limited walk in a row
 * is not a one-off: the account's ceiling is below what the walk needs, so the
 * waits double away until six hours, and a walk that completes puts the account
 * back on the first rung.
 *
 * Pure, so the ladder is unit tested rather than read out of a singleton.
 */
internal object BingeCatWalkParkRules {

    /** Rung waits, by consecutive rate-limited walks. The last one is the cap. */
    val LADDER_MS: List<Long> = listOf(
        10L * 60L * 1_000L,
        30L * 60L * 1_000L,
        2L * 60L * 60L * 1_000L,
        6L * 60L * 60L * 1_000L
    )

    /** The wait for the [run]-th consecutive rate-limited walk (1 = first). */
    fun parkFor(run: Int): Long =
        LADDER_MS[(run - 1).coerceIn(0, LADDER_MS.lastIndex)]

    /** The rung's wait, or the server's own `Retry-After` when it asks longer. */
    fun honoured(ladderMs: Long, retryAfterMs: Long?): Long =
        maxOf(ladderMs, (retryAfterMs ?: 0L).coerceAtLeast(0L))
}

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
