package com.kennyb1201.kbstream.data.reporting

/**
 * Press-to-picture arithmetic (2026-12-10), extended for the input-lag audit
 * (2026-12-30) with repeat, touch, keydown-to-focus and scroll-settle samples.
 *
 * [press] is called when the Activity sees the first key of a press (repeatCount
 * 0, so a hold counts once), [frame] from a Choreographer frame callback posted
 * straight after it. The delta is the real "press to picture" wait.
 *
 * The older samples stay separate from the original line prefix so a paste from
 * an older build still lines up, and are printed only once they have a sample.
 */
object InputLatency {

    /** Samples kept. A paste is taken after the walk it is about, not during it. */
    private const val CAPACITY = 64

    /**
     * A press that never got its frame is dropped after this long.
     *
     * A window that closes mid-press (or a press consumed before the app draws)
     * leaves a pending press behind. Without this the NEXT press - minutes later -
     * would be measured against it and report an absurd wait that never happened.
     */
    private const val STALE_NS = 1_000_000_000L

    private val samples = IntArray(CAPACITY)
    private var count = 0
    private var at = 0
    private var pendingNs = 0L
    private var presses = 0L
    private var stale = 0

    private val repeatSamples = IntArray(CAPACITY)
    private var repeatCount = 0
    private var repeatAt = 0
    private var repeatPresses = 0L
    private var pendingRepeatNs = 0L
    private var touchPresses = 0L

    private val keyFocusSamples = IntArray(CAPACITY)
    private var keyFocusCount = 0
    private var keyFocusAt = 0
    private var lastKeyDownNs = 0L

    private val scrollSettleSamples = IntArray(CAPACITY)
    private var scrollSettleCount = 0
    private var scrollSettleAt = 0
    private var scrollStartedNs = 0L

    // B5 honesty: runtime scroll-settle samples only count gesture-driven
    // scrolls, not programmatic bring-into-view on a D-pad walk. Direct test
    // calls keep the old default until the activity enables the touch gate.
    private var touchScrollGate = false
    private var touchActive = false
    private var lastTouchNs = 0L

    private val focusKeys = setOf(
        19, 20, 21, 22, 23, 66, 61, 4, 82
    )

    /** A first press landed. Keeps the earliest press if one is already open. */
    @Synchronized
    fun press(nowNs: Long) {
        presses++
        if (pendingNs != 0L) {
            if (nowNs - pendingNs <= STALE_NS) return
            stale++
        }
        pendingNs = nowNs
    }

    /** A touch DOWN starts a sample, with the same frame pairing as a key. */
    @Synchronized
    fun touch(nowNs: Long) {
        touchPresses++
        press(nowNs)
    }

    /** A repeat key DOWN is sampled separately from the first press. */
    @Synchronized
    fun repeat(nowNs: Long) {
        repeatPresses++
        if (pendingRepeatNs == 0L || nowNs - pendingRepeatNs > STALE_NS) {
            pendingRepeatNs = nowNs
        }
    }

    /** The activity enables gesture-only scroll settle sampling once at start. */
    @Synchronized
    fun requireTouchForScroll() {
        touchScrollGate = true
    }

    /** Touch down/move keeps the gesture provenance window open. */
    @Synchronized
    fun touchMotion(nowNs: Long) {
        touchActive = true
        lastTouchNs = nowNs
    }

    /** Touch up/cancel closes active touch but leaves a short provenance tail. */
    @Synchronized
    fun touchEnd(nowNs: Long) {
        touchActive = false
        lastTouchNs = nowNs
    }

    /** Every focus-moving key DOWN, so the next focus gain can be paired. */
    @Synchronized
    fun keyDown(nowNs: Long, keyCode: Int = 0) {
        // B5: volume, power and other non-navigation keys must not open a
        // keydown-to-focus sample that the next unrelated focus step closes.
        if (keyCode != 0 && keyCode !in focusKeys) return
        lastKeyDownNs = nowNs
    }

    /** A focus gain after a key DOWN closes the keydown-to-focus sample. */
    @Synchronized
    fun focusGain(nowNs: Long) {
        val started = lastKeyDownNs
        if (started == 0L) return
        lastKeyDownNs = 0L
        val ms = ((nowNs - started) / 1_000_000L).toInt()
        if (ms < 0 || ms > 5_000) return
        keyFocusSamples[keyFocusAt] = ms
        keyFocusAt = (keyFocusAt + 1) % CAPACITY
        if (keyFocusCount < CAPACITY) keyFocusCount++
    }

    /** Scroll start/stop, paired into a settle duration. */
    @Synchronized
    fun scrollNote(scrolling: Boolean, nowNs: Long) {
        if (scrolling) {
            if (touchScrollGate) {
                val touchRecent = touchActive || (lastTouchNs != 0L && nowNs - lastTouchNs in 0..2_000_000_000L)
                if (!touchRecent) return
            }
            if (scrollStartedNs == 0L) scrollStartedNs = nowNs
            return
        }
        val started = scrollStartedNs
        scrollStartedNs = 0L
        if (started == 0L) return
        val ms = ((nowNs - started) / 1_000_000L).toInt()
        if (ms < 0 || ms > 60_000) return
        scrollSettleSamples[scrollSettleAt] = ms
        scrollSettleAt = (scrollSettleAt + 1) % CAPACITY
        if (scrollSettleCount < CAPACITY) scrollSettleCount++
    }

    /** The frame the pending press or repeat caused, if one is open. */
    @Synchronized
    fun frame(nowNs: Long) {
        val started = pendingNs
        if (started != 0L) {
            pendingNs = 0L
            val ms = ((nowNs - started) / 1_000_000L).toInt()
            if (ms >= 0) {
                samples[at] = ms
                at = (at + 1) % CAPACITY
                if (count < CAPACITY) count++
            }
        }
        val repeatStarted = pendingRepeatNs
        if (repeatStarted != 0L) {
            pendingRepeatNs = 0L
            val ms = ((nowNs - repeatStarted) / 1_000_000L).toInt()
            if (ms >= 0) {
                repeatSamples[repeatAt] = ms
                repeatAt = (repeatAt + 1) % CAPACITY
                if (repeatCount < CAPACITY) repeatCount++
            }
        }
    }

    private fun percentile(sorted: IntArray, n: Int, p: Int): Int =
        sorted[((n - 1) * p) / 100]

    /** One `input: ...` line, or null before any event was measured. */
    @Synchronized
    fun line(): String? {
        if (
            count == 0 &&
            repeatCount == 0 &&
            keyFocusCount == 0 &&
            scrollSettleCount == 0
        ) {
            return null
        }
        val extras = buildString {
            if (repeatCount > 0) {
                val sorted = IntArray(repeatCount) { repeatSamples[it] }
                sorted.sort()
                append(" repeats=$repeatPresses repeatN=$repeatCount")
                append(" repeatP95=${percentile(sorted, repeatCount, 95)}ms")
            }
            if (touchPresses > 0) append(" touches=$touchPresses")
            if (keyFocusCount > 0) {
                val sorted = IntArray(keyFocusCount) { keyFocusSamples[it] }
                sorted.sort()
                append(" keyFocusN=$keyFocusCount")
                append(" keyFocusP95=${percentile(sorted, keyFocusCount, 95)}ms")
            }
            if (scrollSettleCount > 0) {
                val sorted = IntArray(scrollSettleCount) { scrollSettleSamples[it] }
                sorted.sort()
                append(" scrollSettleN=$scrollSettleCount")
                append(" scrollSettleP95=${percentile(sorted, scrollSettleCount, 95)}ms")
            }
        }
        val sorted = IntArray(count) { samples[it] }
        sorted.sort()
        val p50 = if (count > 0) percentile(sorted, count, 50) else 0
        val p95 = if (count > 0) percentile(sorted, count, 95) else 0
        val max = if (count > 0) sorted[count - 1] else 0
        val over = if (count > 0) sorted.count { it >= 33 } else 0
        return "input: presses=$presses n=$count p50=${p50}ms p95=${p95}ms " +
            "max=${max}ms over33=$over stale=$stale$extras"
    }

    /** Test hook: forget every sample. */
    @Synchronized
    fun reset() {
        count = 0
        at = 0
        pendingNs = 0L
        presses = 0L
        stale = 0
        repeatCount = 0
        repeatAt = 0
        repeatPresses = 0L
        pendingRepeatNs = 0L
        touchPresses = 0L
        touchScrollGate = false
        touchActive = false
        lastTouchNs = 0L
        keyFocusCount = 0
        keyFocusAt = 0
        lastKeyDownNs = 0L
        scrollSettleCount = 0
        scrollSettleAt = 0
        scrollStartedNs = 0L
    }
}
