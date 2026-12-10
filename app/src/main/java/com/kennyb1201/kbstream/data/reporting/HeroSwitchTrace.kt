package com.kennyb1201.kbstream.data.reporting

/**
 * How long the hero took to switch after the viewer stopped walking.
 *
 * The 2026-12-10 report ("hero takes forever to switch on scroll") was the one
 * question three stacked clocks made unanswerable: a 150 ms host debounce, a
 * second 150 ms ViewModel dwell, and a 600 ms art dwell measured from the resolve
 * start. That arithmetic says the URL publishes at ~750 ms, but nothing in the app
 * said what the VIEWER saw - the old backdrop holds by design until the new one
 * crossfades, so a slow fetch and a late publish look identical in every line we
 * had.
 *
 * One pair per switch, on one clock:
 *  - [settled] - focus stopped and the resolve began (the single settle window
 *    has expired). Taken in the ViewModel, so it is the same instant for both
 *    hosts.
 *  - [drawn] - the hero actually painted that title's art. Taken by the hero's
 *    own image draw, which already knows whether Coil answered from memory.
 *
 * Cached and uncached are kept apart because they are two different promises:
 * a warm hit must feel instant (the lookahead exists for it), while a cold decode
 * may take as long as the box takes - and averaging them together hides both.
 *
 * A settle that never draws is dropped by the next settle and counted as
 * `missed`, so a title whose art never lands cannot be charged to the next switch.
 */
object HeroSwitchTrace {

    /** Samples kept per lane: a paste is taken after the walk it is about. */
    private const val CAPACITY = 32

    /** A settle older than this is not the switch a draw can belong to. */
    private const val STALE_NS = 20_000_000_000L

    private val cached = IntArray(CAPACITY)
    private var cachedCount = 0
    private var cachedAt = 0

    private val uncached = IntArray(CAPACITY)
    private var uncachedCount = 0
    private var uncachedAt = 0

    private var pendingKey: String? = null
    private var pendingNs = 0L
    private var missed = 0

    /** Focus stopped on [key] and its resolve began. */
    @Synchronized
    fun settled(key: String?, nowNs: Long = System.nanoTime()) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (pendingKey != null) missed++
        pendingKey = trimmed
        pendingNs = nowNs
    }

    /** The hero painted [key]'s art. Ignored unless it is the pending title. */
    @Synchronized
    fun drawn(key: String?, memoryCached: Boolean, nowNs: Long = System.nanoTime()) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (trimmed != pendingKey) return
        val started = pendingNs
        pendingKey = null
        pendingNs = 0L
        if (started == 0L) return
        val ms = ((nowNs - started) / 1_000_000L).toInt()
        // Negative or absurd deltas are a clock the sample cannot trust (a warm
        // that landed before its own settle), not a switch the viewer waited for.
        if (ms < 0 || ms > (STALE_NS / 1_000_000L).toInt()) return
        if (memoryCached) {
            cached[cachedAt] = ms
            cachedAt = (cachedAt + 1) % CAPACITY
            if (cachedCount < CAPACITY) cachedCount++
        } else {
            uncached[uncachedAt] = ms
            uncachedAt = (uncachedAt + 1) % CAPACITY
            if (uncachedCount < CAPACITY) uncachedCount++
        }
    }

    /**
     * The `hero.switch` lines, or empty before any switch was measured.
     *
     * Two lines, because the budgets are two: the cached lane is the warm's
     * promise (p50 under 250 ms) and the uncached lane is the box's own decode.
     */
    @Synchronized
    fun lines(): List<String> {
        val out = ArrayList<String>(2)
        if (cachedCount > 0) {
            out += "hero.switch n=$cachedCount cached=$cachedCount ${shape(cached, cachedCount)}" +
                " missed=$missed"
        }
        if (uncachedCount > 0) {
            out += "hero.switch uncached n=$uncachedCount ${shape(uncached, uncachedCount)}"
        }
        return out
    }

    private fun shape(buffer: IntArray, count: Int): String {
        val sorted = IntArray(count) { buffer[it] }
        sorted.sort()
        fun pct(p: Int): Int = sorted[((count - 1) * p) / 100]
        return "p50=${pct(50)}ms p95=${pct(95)}ms max=${sorted[count - 1]}ms"
    }

    /** Test hook: forget every sample. */
    @Synchronized
    fun reset() {
        cachedCount = 0
        cachedAt = 0
        uncachedCount = 0
        uncachedAt = 0
        pendingKey = null
        pendingNs = 0L
        missed = 0
    }
}
