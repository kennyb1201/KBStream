package com.kennyb1201.kbstream.data.reporting

/**
 * How long the hero took to switch after the viewer stopped walking, split by
 * stage.
 *
 * The 2026-12-10 report ("hero takes forever to switch on scroll") was the one
 * question three stacked clocks made unanswerable: a 150 ms host debounce, a
 * second 150 ms ViewModel dwell, and a 600 ms art dwell measured from the resolve
 * start. That arithmetic says the URL publishes at ~750 ms, but nothing in the app
 * said what the VIEWER saw - the old backdrop holds by design until the new one
 * crossfades, so a slow fetch and a late publish look identical in every line we
 * had.
 *
 * One sample per switch, on one clock:
 *  - [settled] - focus stopped and the resolve began (the single settle window
 *    has expired). Taken in the ViewModel, so it is the same instant for both
 *    hosts.
 *  - [resolved] - the hero's art URL is known and published (the artwork leg
 *    answered, or the cache short-circuited it).
 *  - [ready] - the bitmap is in the memory entry the draw reads, so the next
 *    frame can paint it.
 *  - [drawn] - the hero actually painted that title's art. Taken by the hero's
 *    own image draw, which already knows whether Coil answered from memory.
 *
 * The line reports three stage numbers - `resolveP50` (settle -> URL published),
 * `readyP50` (settle -> bitmap in the memory entry the draw reads) and
 * `drawP50` (ready -> drawn) - so the next paste names the stage that owns a
 * slow switch instead of leaving three possible owners to guess between
 * (2026-12-11, F1 of the 6880 report). Resolve and ready are both measured from
 * the settle because the resolve publishes its URL only after the bitmap is
 * ready; draw is what is left, and the cached/uncached total stays unchanged so
 * yesterday's numbers remain comparable.
 *
 * Cached and uncached are kept apart because they are two different promises:
 * a warm hit must feel instant (the lookahead exists for it), while a cold decode
 * may take as long as the box takes - and averaging them together hides both.
 *
 * A settle that never draws is dropped by the next settle and counted as
 * `missed`, so a title whose art never lands cannot be charged to the next switch.
 * `missed` counts SUPERSEDED settles only: a stop whose art never painted because
 * the viewer moved on before it could, never an error card.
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

    // Stage spans, in ms from the stage before them. Sampled where the stage
    // happens rather than at the draw, so a stage that lands without a draw
    // still counts: a resolve that never painted is exactly the story `missed`
    // cannot tell.
    private val resolveMs = IntArray(CAPACITY)
    private var resolveCount = 0
    private var resolveAt = 0

    private val readyMs = IntArray(CAPACITY)
    private var readyCount = 0
    private var readyAt = 0

    private val drawMs = IntArray(CAPACITY)
    private var drawCount = 0
    private var drawAt = 0

    private var pendingKey: String? = null
    private var pendingNs = 0L

    // B2: the viewer's focus arrival, before the host's 150 ms debounce. These
    // let a paste separate debounce from work and measure the perceived switch
    // (focus arrival -> draw), conditional so older hand-driven lines keep
    // their shape.
    private var focusKey: String? = null
    private var focusNs = 0L
    private var pendingFocusNs = 0L
    private val debounceMs = IntArray(CAPACITY)
    private var debounceCount = 0
    private var debounceAt = 0
    private val perceivedMs = IntArray(CAPACITY)
    private var perceivedCount = 0
    private var perceivedAt = 0

    /** When the pending switch's art URL was published, 0 before then. */
    private var resolvedNs = 0L

    /** When the pending switch's bitmap was ready, 0 before then. */
    private var readyNs = 0L

    private var missed = 0

    // Batch C diagnostics for the hero row-lag fix: the answering layer, the
    // key-match verdict at publish, and the count of dropped stale publishes.
    private var pendingSource: String? = null
    private var lastSource: String? = null
    private var keyMismatch = 0
    private var staleSuppressedCount = 0
    private var diagnosticsSeen = false

    /** The viewer's focus arrived on [key], before the resolve debounce. */
    @Synchronized
    fun focusArrived(key: String?, nowNs: Long = System.nanoTime()) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        focusKey = trimmed
        focusNs = nowNs
    }

    /** Focus stopped on [key] and its resolve began. */
    @Synchronized
    fun settled(key: String?, nowNs: Long = System.nanoTime()) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (pendingKey != null) missed++
        pendingKey = trimmed
        pendingNs = nowNs
        pendingFocusNs = if (focusKey == trimmed && focusNs != 0L) {
            val debounce = spanOf(focusNs, nowNs)
            if (debounce >= 0 && debounce <= (STALE_NS / 1_000_000L).toInt()) {
                debounceMs[debounceAt] = debounce
                debounceAt = (debounceAt + 1) % CAPACITY
                if (debounceCount < CAPACITY) debounceCount++
                focusNs
            } else {
                0L
            }
        } else {
            0L
        }
        resolvedNs = 0L
        readyNs = 0L
        pendingSource = null
    }

    /** The cache or network layer that answered the pending switch. */
    @Synchronized
    fun source(key: String?, layer: String) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (trimmed != pendingKey) return
        pendingSource = layer
        diagnosticsSeen = true
    }

    /** A resolved publish was checked against the focused key at paint. */
    @Synchronized
    fun keyVerdict(key: String?, focusedKey: String?) {
        diagnosticsSeen = true
        if (key != focusedKey) keyMismatch++
    }

    /** A stale publish was dropped before it could paint. */
    @Synchronized
    fun noteStaleSuppressed() {
        staleSuppressedCount++
        diagnosticsSeen = true
    }

    /** The hero's art URL for [key] was published. Ignored unless it is the pending title. */
    @Synchronized
    fun resolved(key: String?, nowNs: Long = System.nanoTime()) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (trimmed != pendingKey || resolvedNs != 0L || pendingNs == 0L) return
        resolvedNs = nowNs
        resolveSpan(spanOf(pendingNs, nowNs))
    }

    /** The hero's bitmap for [key] is in the memory entry the draw reads. */
    @Synchronized
    fun ready(key: String?, nowNs: Long = System.nanoTime()) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (trimmed != pendingKey || readyNs != 0L || pendingNs == 0L) return
        readyNs = nowNs
        readySpan(spanOf(pendingNs, nowNs))
    }

    /** The hero painted [key]'s art. Ignored unless it is the pending title. */
    @Synchronized
    fun drawn(key: String?, memoryCached: Boolean, nowNs: Long = System.nanoTime()) {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (trimmed != pendingKey) return
        val started = pendingNs
        val readyAt = readyNs
        pendingSource?.let { lastSource = it }
        pendingKey = null
        pendingNs = 0L
        resolvedNs = 0L
        readyNs = 0L
        pendingSource = null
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
        // The draw span is measured from readiness when it was observed, so the
        // three stages add up to the switch the viewer waited for.
        if (readyAt != 0L) drawSpan(spanOf(readyAt, nowNs))
        // B2: perceived switch = focus arrival -> drawn (debounce included).
        if (pendingFocusNs != 0L) {
            val perceived = spanOf(pendingFocusNs, nowNs)
            if (perceived >= 0 && perceived <= (STALE_NS / 1_000_000L).toInt()) {
                perceivedMs[perceivedAt] = perceived
                perceivedAt = (perceivedAt + 1) % CAPACITY
                if (perceivedCount < CAPACITY) perceivedCount++
            }
            pendingFocusNs = 0L
        }
    }

    /**
     * The `hero.switch` lines, or empty before any switch was measured.
     *
     * Two lines, because the budgets are two: the cached lane is the warm's
     * promise (p50 under 250 ms) and the uncached lane is the box's own decode.
     * The stage split rides the cached line (the lane a paste is judged on).
     */
    @Synchronized
    fun lines(): List<String> {
        val out = ArrayList<String>(2)
        if (cachedCount > 0) {
            out += "hero.switch n=$cachedCount cached=$cachedCount ${shape(cached, cachedCount)}" +
                " missed=$missed" +
                stageSuffix() +
                diagnosticsSuffix()
        }
        if (uncachedCount > 0) {
            out += "hero.switch uncached n=$uncachedCount ${shape(uncached, uncachedCount)}" +
                diagnosticsSuffix()
        }
        return out
    }

    private fun resolveSpan(spanMs: Int) {
        if (spanMs < 0 || spanMs > (STALE_NS / 1_000_000L).toInt()) return
        resolveMs[resolveAt] = spanMs
        resolveAt = (resolveAt + 1) % CAPACITY
        if (resolveCount < CAPACITY) resolveCount++
    }

    private fun readySpan(spanMs: Int) {
        if (spanMs < 0 || spanMs > (STALE_NS / 1_000_000L).toInt()) return
        readyMs[readyAt] = spanMs
        readyAt = (readyAt + 1) % CAPACITY
        if (readyCount < CAPACITY) readyCount++
    }

    private fun drawSpan(spanMs: Int) {
        if (spanMs < 0 || spanMs > (STALE_NS / 1_000_000L).toInt()) return
        drawMs[drawAt] = spanMs
        drawAt = (drawAt + 1) % CAPACITY
        if (drawCount < CAPACITY) drawCount++
    }

    private fun spanOf(fromNs: Long, toNs: Long): Int =
        ((toNs - fromNs) / 1_000_000L).toInt()

    private fun shape(buffer: IntArray, count: Int): String {
        val sorted = IntArray(count) { buffer[it] }
        sorted.sort()
        fun pct(p: Int): Int = sorted[((count - 1) * p) / 100]
        return "p50=${pct(50)}ms p95=${pct(95)}ms max=${sorted[count - 1]}ms"
    }

    private fun p50(buffer: IntArray, count: Int): String {
        if (count <= 0) return "-"
        val sorted = IntArray(count) { buffer[it] }
        sorted.sort()
        return sorted[((count - 1) * 50) / 100].toString()
    }

    /**
     * The stage split, one field per stage that HAS a sample.
     *
     * Conditional on purpose: a switch measured without stages (an older test's
     * hand-driven settle and draw) keeps the line it always had, so yesterday's
     * numbers stay comparable and only a real resolve adds the split.
     */
    private fun stageSuffix(): String = buildString {
        if (resolveCount > 0) append(" resolveP50=${p50(resolveMs, resolveCount)}ms")
        if (readyCount > 0) append(" readyP50=${p50(readyMs, readyCount)}ms")
        if (drawCount > 0) append(" drawP50=${p50(drawMs, drawCount)}ms")
        if (debounceCount > 0) append(" debounceP50=${p50(debounceMs, debounceCount)}ms")
        if (perceivedCount > 0) append(" perceivedP50=${p50(perceivedMs, perceivedCount)}ms")
    }

    /**
     * Batch C fields, printed once the real resolve path records them so older
     * hand-driven samples keep their original line shape.
     */
    private fun diagnosticsSuffix(): String = if (!diagnosticsSeen) {
        ""
    } else {
        " src=${lastSource ?: pendingSource ?: "full"}" +
            " keyMatch=${keyMismatch == 0} staleSuppressed=$staleSuppressedCount"
    }

    /** Test hook: forget every sample. */
    @Synchronized
    fun reset() {
        cachedCount = 0
        cachedAt = 0
        uncachedCount = 0
        uncachedAt = 0
        resolveCount = 0
        resolveAt = 0
        readyCount = 0
        readyAt = 0
        drawCount = 0
        drawAt = 0
        pendingKey = null
        pendingNs = 0L
        resolvedNs = 0L
        readyNs = 0L
        focusKey = null
        focusNs = 0L
        pendingFocusNs = 0L
        debounceCount = 0
        debounceAt = 0
        perceivedCount = 0
        perceivedAt = 0
        missed = 0
        pendingSource = null
        lastSource = null
        keyMismatch = 0
        staleSuppressedCount = 0
        diagnosticsSeen = false
    }
}
