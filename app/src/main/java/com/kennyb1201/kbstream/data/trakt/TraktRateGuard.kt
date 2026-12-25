package com.kennyb1201.kbstream.data.trakt

import com.kennyb1201.kbstream.data.network.NoParkUntilStore
import com.kennyb1201.kbstream.data.network.ParkUntilStore

/**
 * Trakt's request budget, from day one.
 *
 * MDBList's history is the reason this exists before the first Trakt request is
 * ever sent: a missing budget distinction turned one failed read into ~40
 * attempts in 30 seconds. The rule that came out of it is stated here rather
 * than learned again:
 *
 *  - **A budget, not an infinite retry.** Trakt's authenticated limit is 1,000
 *    calls per 5 minutes; this guard spends at most [maxRequestsInWindow] of
 *    them, leaving a margin for the other paths (and for clock drift between
 *    this device and Trakt's).
 *  - **A 429 is remembered, not re-tried.** Trakt sends `Retry-After` on a 429;
 *    [noteRetryAfter] parks every caller until it passes.
 *  - **Exhaustion is not empty.** A refused call reports "no answer", and the
 *    caller keeps whatever it already had - the `!result.isEmpty` shape - so a
 *    budget that runs out can never blank a badge or a rail.
 *
 * No Android types and a replaceable clock, so the window logic is pinned by a
 * plain JVM test.
 */
internal class TraktRateGuard(
    private val maxRequestsInWindow: Int = 900,
    private val windowMs: Long = 5L * 60L * 1_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private var parkStore: ParkUntilStore = NoParkUntilStore,
    /** Account identity that pays for a request; parks are kept per account. */
    private val accountKey: () -> String = { "" }
) {

    private val stamps = ArrayDeque<Long>()

    private val parksByAccount = HashMap<String, Long>()

    @Volatile
    private var blockedUntilMs: Long = parkStore.readParkUntilMs()

    private fun parkFor(key: String): Long =
        maxOf(blockedUntilMs, parksByAccount[key] ?: 0L)

    private fun setPark(key: String, until: Long) {
        parksByAccount[key] = until
        if (key.isBlank()) blockedUntilMs = until
    }

    private var loadedFromStore = false

    /**
     * Points the guard at the persisted 429 park (R3, spec 2026-11-20).
     *
     * The window's stamps stay in memory on purpose: a budget that survives a
     * restart would hold back a leg that is no longer spending. Only the park -
     * the server's own instruction - outlives the process.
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
        blockedUntilMs = maxOf(blockedUntilMs, parkStore.readParkUntilMs())
    }

    /** True when this request may be made right now. */
    @Synchronized
    fun tryAcquire(): Boolean {
        ensureLoaded()
        val now = clock()
        val key = accountKey().trim()
        if (now < parkFor(key)) return false
        while (stamps.isNotEmpty() && now - stamps.first() >= windowMs) {
            stamps.removeFirst()
        }
        if (stamps.size >= maxRequestsInWindow) return false
        stamps.addLast(now)
        return true
    }

    /**
     * How long the 429 park has left, in ms (0 when open).
     *
     * The completion queue's drain asks this before a pass: a park says WHEN to
     * ask again, so an attempt spent on it would drop a legitimate completion
     * without Trakt ever having looked at it (spec 2026-11-29, G10 F1).
     */
    @Synchronized
    fun parkRemainingMs(): Long {
        ensureLoaded()
        return (parkFor(accountKey().trim()) - clock()).coerceAtLeast(0L)
    }

    /** Honor a 429's `Retry-After`, in seconds. */
    @Synchronized
    fun noteRetryAfter(seconds: Long) {
        ensureLoaded()
        val waitMs = seconds.coerceAtLeast(1L) * 1_000L
        val key = accountKey().trim()
        val until = maxOf(parkFor(key), clock() + waitMs)
        setPark(key, until)
        if (key.isBlank()) parkStore.writeParkUntilMs(until)
    }

    /** Test hook: forgets the window and any park. */
    @Synchronized
    fun resetForTest() {
        stamps.clear()
        blockedUntilMs = 0L
        parksByAccount.clear()
        loadedFromStore = false
        parkStore = NoParkUntilStore
    }

    /** True while a server-requested pause is still running. */
    @Synchronized
    fun isBlocked(): Boolean {
        ensureLoaded()
        return clock() < parkFor(accountKey().trim())
    }

    /** How long the current pause has left, in milliseconds. */
    @Synchronized
    fun blockedForMs(): Long {
        ensureLoaded()
        return (parkFor(accountKey().trim()) - clock()).coerceAtLeast(0L)
    }

    /** How many calls are currently inside the window (diagnostics/tests). */
    @Synchronized
    fun spentInWindow(): Int = stamps.size
}
