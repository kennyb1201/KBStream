package com.kennyb1201.kbstream.data.bingecat

import com.kennyb1201.kbstream.data.network.NoParkUntilStore
import com.kennyb1201.kbstream.data.network.ParkUntilStore
import com.kennyb1201.kbstream.data.network.retryAfterParkMs

/**
 * The READ leg's 429 park (spec 2026-11-20, BingeCat reads).
 *
 * The write leg has had one since step 2 ([BingeCatWriteGuard]); the reads had
 * none. `authorizedBody` answered a 429 by recording the word "429" and
 * returning null - and that is all it did. `snapshot()` revalidates once its
 * 30-minute TTL lapses, and a `refresh()` that fails does not advance
 * `refreshedAtMs`, so every caller after it (Home rails, Library, the picker,
 * taste adds) re-fired the full four-leg fan-out straight into the same limit:
 * the 0.9.407 paste shows `last_error=429` with `http.addon.bingecat n=24` in
 * about three minutes.
 *
 * So this is a separate guard, not a reuse of the write one: a 429 on the read
 * bucket says nothing about the write bucket, and the codebase's own rule is
 * that legs park independently. Same shape as the write guard, plus the park it
 * persists so a restart does not spend a fan-out re-learning it (R3).
 *
 * Process-wide: a repository is constructed per screen, and a park that reset
 * with each construction would not exist. Keyed per ACCOUNT inside
 * (2026-12-03): the connection is per profile, so the deadline is too.
 */
internal class BingeCatReadGuard(
    private val clock: () -> Long = System::currentTimeMillis,
    private var parkStore: ParkUntilStore = NoParkUntilStore
) {

    /**
     * One deadline per ACCOUNT (2026-12-03).
     *
     * Every profile holds its own BingeCat connection, so a 429 earned by one
     * account's read bucket says nothing about another's - the single
     * process-wide deadline this guard started as stopped all of them at once.
     */
    private val blockedUntilByAccount = HashMap<String, Long>()

    /** Accounts whose persisted deadline has been read (one prefs read each). */
    private val loadedFromStore = HashSet<String>()

    /**
     * The last 429's own `Retry-After`, in seconds (2026-12-13, F4).
     *
     * The server's answer is what says whether this account's ceiling is a
     * per-minute one (a few seconds) or a daily one (an hour or more), and that
     * is the one fact that decides whether the walk's pause is enough. The walk
     * line prints it; nothing decides anything from it.
     */
    @Volatile
    private var lastRetryAfterSeconds: Long? = null

    /**
     * Points the running guard at the persisted park.
     *
     * Separate from the constructor because the guard is a process-wide value
     * created before an Android `Context` exists. A store with a park in the
     * future is honoured; one with an expired park is simply no park, because
     * the arithmetic already treats the past as free.
     */
    @Synchronized
    fun attachParkStore(store: ParkUntilStore) {
        parkStore = store
        loadedFromStore.clear()
        ensureLoaded(BingeCatWalkGate.NO_ACCOUNT)
    }

    /**
     * Reads one account's persisted deadline, once per process.
     *
     * Lazy rather than eager because the account is only known when a caller
     * asks: the process-wide instance is built before any profile is active, and
     * a profile switch must not be able to read another profile's entry.
     */
    private fun ensureLoaded(account: String) {
        if (!loadedFromStore.add(account)) return
        val stored = parkStore.readParkUntilMs(account)
        if (stored > 0L) {
            blockedUntilByAccount.merge(account, stored) { held, fresh -> maxOf(held, fresh) }
        }
    }

    /**
     * Honor a 429's `Retry-After` (seconds), or [DEFAULT_RETRY_AFTER_SECONDS],
     * and persist it.
     *
     * R1: the header is the server's instruction and is never clamped below it -
     * BingeCat answers with an hours-long value when the account is out of
     * budget, and clamping that is exactly the polling loop this exists to stop.
     */
    @Synchronized
    fun noteRetryAfter(seconds: Long?, account: String = BingeCatWalkGate.NO_ACCOUNT) {
        lastRetryAfterSeconds = seconds?.takeIf { it > 0L } ?: DEFAULT_RETRY_AFTER_SECONDS
        val waitMs = (seconds?.takeIf { it > 0L } ?: DEFAULT_RETRY_AFTER_SECONDS) * 1_000L
        val until = maxOf(heldFor(account), clock() + waitMs)
        blockedUntilByAccount[account] = until
        parkStore.writeParkUntilMs(until, account)
    }

    /** Milliseconds the read leg is parked for; 0 when a read may go now. */
    @Synchronized
    fun parkedForMs(account: String = BingeCatWalkGate.NO_ACCOUNT): Long =
        (heldFor(account) - clock()).coerceAtLeast(0L)

    /**
     * The longest read park held by any account, for the diagnostics line.
     *
     * The paste has no account in hand when it renders `read_park=`, and the
     * question it answers is "is some account sitting this out?".
     */
    @Synchronized
    fun parkedForMsAnyAccount(): Long {
        val now = clock()
        return blockedUntilByAccount.values.maxOrNull()?.minus(now)?.coerceAtLeast(0L) ?: 0L
    }

    private fun heldFor(account: String): Long {
        ensureLoaded(account)
        return blockedUntilByAccount[account] ?: 0L
    }

    /** Test hook: forgets the park and stops writing to any store. */
    /** The last 429's `Retry-After` in seconds, or null when none was seen. */
    fun retryAfterSecondsOrNull(): Long? = lastRetryAfterSeconds

    @Synchronized
    fun resetForTest() {
        blockedUntilByAccount.clear()
        loadedFromStore.clear()
        parkStore = NoParkUntilStore
        lastRetryAfterSeconds = null
    }
    companion object {
        /** What a 429 without a usable `Retry-After` means (the Trakt/Simkl default). */
        const val DEFAULT_RETRY_AFTER_SECONDS = 60L
    }
}

/** The read leg's single guard instance (see [BingeCatReadGuard]). */
internal val bingeCatReadGuard = BingeCatReadGuard()

/** Milliseconds the BingeCat read leg is parked by a 429; 0 = may read now. */
internal fun bingeCatReadParkMs(): Long = bingeCatReadGuard.parkedForMs(bingeCatParkAccountProvider())

/** The longest read park any account holds, for the diagnostics line. */
internal fun bingeCatReadParkMaxMs(): Long = bingeCatReadGuard.parkedForMsAnyAccount()

/** The last 429's own `Retry-After`, in seconds; null when none was seen. */
internal fun bingeCatLastRetryAfterSeconds(): Long? = bingeCatReadGuard.retryAfterSecondsOrNull()

/**
 * Parks the read leg from one 429's `Retry-After` header.
 *
 * The header through [retryAfterParkMs] rather than a bare parse, so a header of
 * `0` or a negative value cannot shorten the wait to nothing.
 */
internal fun noteBingeCatReadRateLimit(
    retryAfterHeader: String?,
    nowMs: Long = System.currentTimeMillis()
): Long {
    val parkMs = retryAfterParkMs(retryAfterHeader)
    bingeCatReadGuard.noteRetryAfter(parkMs / 1_000L, bingeCatParkAccountProvider())
    return nowMs + parkMs
}
