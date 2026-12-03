package com.kennyb1201.kbstream.data.bingecat

import com.kennyb1201.kbstream.data.network.NoParkUntilStore
import com.kennyb1201.kbstream.data.network.ParkUntilStore

/**
 * The write leg's 429 park.
 *
 * Process-wide and not a field on the repository: the repository is constructed
 * per screen, and a park that reset with each construction would not exist.
 * Deliberately its own guard rather than Simkl's: a 429 on BingeCat's bucket
 * says nothing about Simkl's, and parking one leg must not silence the other.
 *
 * Its own file so the guard is a plain JVM object with no Moshi, no Retrofit and
 * no config in front of it - the arithmetic is pinned by a test, not by reading
 * source text. Since 2026-11-20 the park is also persisted (R3): before that a
 * restart re-learned the 429 by sending a write the server had already refused.
 *
 * Keyed per ACCOUNT since 2026-12-03, like the read leg: the connection is per
 * profile, so one profile's refused write must not hold back another's.
 */
internal class BingeCatWriteGuard(
    private val clock: () -> Long = System::currentTimeMillis,
    private var parkStore: ParkUntilStore = NoParkUntilStore
) {

    /** One deadline per ACCOUNT (2026-12-03); see [BingeCatReadGuard]. */
    private val blockedUntilByAccount = HashMap<String, Long>()

    /** Accounts whose persisted deadline has been read (one prefs read each). */
    private val loadedFromStore = HashSet<String>()

    /**
     * Points the running guard at the persisted park (R3).
     *
     * A store with a park in the future is honoured; one with an expired park is
     * simply no park, because the arithmetic already treats the past as free.
     */
    @Synchronized
    fun attachParkStore(store: ParkUntilStore) {
        parkStore = store
        loadedFromStore.clear()
        ensureLoaded(BingeCatWalkGate.NO_ACCOUNT)
    }

    /** Reads one account's persisted deadline, once per process. */
    private fun ensureLoaded(account: String) {
        if (!loadedFromStore.add(account)) return
        val stored = parkStore.readParkUntilMs(account)
        if (stored > 0L) {
            blockedUntilByAccount.merge(account, stored) { held, fresh -> maxOf(held, fresh) }
        }
    }

    /** Honor a 429's `Retry-After` (seconds), or [DEFAULT_RETRY_AFTER_SECONDS]. */
    @Synchronized
    fun noteRetryAfter(seconds: Long?, account: String = BingeCatWalkGate.NO_ACCOUNT) {
        val waitMs = (seconds ?: DEFAULT_RETRY_AFTER_SECONDS).coerceAtLeast(1L) * 1_000L
        val until = maxOf(heldFor(account), clock() + waitMs)
        blockedUntilByAccount[account] = until
        parkStore.writeParkUntilMs(until, account)
    }

    /** Milliseconds the leg is parked for; 0 when a write may go now. */
    @Synchronized
    fun parkedForMs(account: String = BingeCatWalkGate.NO_ACCOUNT): Long =
        (heldFor(account) - clock()).coerceAtLeast(0L)

    /** The longest write park any account holds, for the diagnostics line. */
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
    @Synchronized
    fun resetForTest() {
        blockedUntilByAccount.clear()
        loadedFromStore.clear()
        parkStore = NoParkUntilStore
    }

    companion object {
        /** What a 429 without a usable `Retry-After` means (the Trakt/Simkl default). */
        const val DEFAULT_RETRY_AFTER_SECONDS = 60L
    }
}

/** The write leg's single guard instance (see [BingeCatWriteGuard]). */
internal val bingeCatWriteGuard = BingeCatWriteGuard()

/** Milliseconds the BingeCat write leg is parked by a 429; 0 = may send now. */
internal fun bingeCatWriteParkMs(): Long =
    bingeCatWriteGuard.parkedForMs(bingeCatParkAccountProvider())

/** The longest write park any account holds, for the diagnostics line. */
internal fun bingeCatWriteParkMaxMs(): Long = bingeCatWriteGuard.parkedForMsAnyAccount()

/**
 * Applies the 429 rule to one write response: park for `Retry-After` (a minute
 * when the header is absent) and answer true, so the caller returns its own
 * failure but the NEXT write is held back.
 */
internal fun noteBingeCatWriteRateLimit(code: Int, retryAfterHeader: String?): Boolean {
    if (code != 429) return false
    val seconds = retryAfterHeader?.trim()?.toLongOrNull()
    bingeCatWriteGuard.noteRetryAfter(seconds, bingeCatParkAccountProvider())
    return true
}
