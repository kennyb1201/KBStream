package com.kennyb1201.kbstream.data.reporting

/**
 * Press-to-picture arithmetic (2026-12-10), extended for the input-lag audit
 * (2026-12-30) with repeat, touch, keydown-to-focus and scroll-settle samples.
 *
 * [press] is called when the Activity sees the first D-pad key of a press
 * (repeatCount 0, so a hold counts once), [frame] from a Choreographer frame
 * callback posted straight after it. The delta is the real "press to picture"
 * wait.
 *
 * Round 2 D1: samples are kept in PER-SURFACE rings. The surface is published
 * by [surface] from the scroll/D-pad trackers, so a Home walk, a Detail episode
 * row, a Guide hold and a Settings control each answer for themselves rather
 * than sharing one number. Only D-pad navigation keys are counted as presses;
 * volume, power and other non-navigation keys no longer open a sample.
 */
object InputLatency {

    /** Samples kept per ring. A paste is taken after the walk it is about. */
    private const val CAPACITY = 64

    /**
     * A press that never got its frame is dropped after this long.
     *
     * A window that closes mid-press (or a press consumed before the app draws)
     * leaves a pending press behind. Without this the NEXT press - minutes later -
     * would be measured against it and report an absurd wait that never happened.
     */
    private const val STALE_NS = 1_000_000_000L

    /** D-pad directions plus center/enter. Everything else is not an input sample. */
    private val DPAD_KEYS = setOf(19, 20, 21, 22, 23, 66)

    /** Whether [keyCode] is a D-pad navigation key the input ring should sample. */
    fun isDpadKey(keyCode: Int): Boolean = keyCode in DPAD_KEYS

    private class Ring {
        val samples = IntArray(CAPACITY)
        var count = 0
        var at = 0
        var pendingNs = 0L
        var presses = 0L
        var stale = 0

        val repeatSamples = IntArray(CAPACITY)
        var repeatCount = 0
        var repeatAt = 0
        var repeatPresses = 0L
        var pendingRepeatNs = 0L
        var touchPresses = 0L

        val keyFocusSamples = IntArray(CAPACITY)
        var keyFocusCount = 0
        var keyFocusAt = 0
        var lastKeyDownNs = 0L

        val scrollSettleSamples = IntArray(CAPACITY)
        var scrollSettleCount = 0
        var scrollSettleAt = 0
        var scrollStartedNs = 0L

        fun press(nowNs: Long) {
            presses++
            if (pendingNs != 0L) {
                if (nowNs - pendingNs <= STALE_NS) return
                stale++
            }
            pendingNs = nowNs
        }

        fun repeat(nowNs: Long) {
            repeatPresses++
            if (pendingRepeatNs == 0L || nowNs - pendingRepeatNs > STALE_NS) {
                pendingRepeatNs = nowNs
            }
        }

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

        fun hasAny(): Boolean =
            count > 0 || repeatCount > 0 || keyFocusCount > 0 || scrollSettleCount > 0

        fun line(prefix: String): String? {
            if (!hasAny()) return null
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
            return "$prefix: presses=$presses n=$count p50=${p50}ms p95=${p95}ms " +
                "max=${max}ms over33=$over stale=$stale$extras"
        }
    }

    private val rings = LinkedHashMap<String, Ring>()
    private var activeSurface = ""

    // B5 honesty: runtime scroll-settle samples only count gesture-driven
    // scrolls, not programmatic bring-into-view on a D-pad walk. Direct test
    // calls keep the old default until the activity enables the touch gate.
    private var touchScrollGate = false
    private var touchActive = false
    private var lastTouchNs = 0L

    private fun ring(): Ring = rings.getOrPut(activeSurface) { Ring() }

    /** Publishes the surface whose samples the next press/focus/scroll belong to. */
    @Synchronized
    fun surface(name: String) {
        activeSurface = name
    }

    /** A first D-pad press landed. Keeps the earliest press if one is open. */
    @Synchronized
    fun press(nowNs: Long) {
        ring().press(nowNs)
    }

    /** A touch DOWN starts a sample, with the same frame pairing as a key. */
    @Synchronized
    fun touch(nowNs: Long) {
        val ring = ring()
        ring.touchPresses++
        ring.press(nowNs)
    }

    /** A repeat D-pad key DOWN is sampled separately from the first press. */
    @Synchronized
    fun repeat(nowNs: Long) {
        ring().repeat(nowNs)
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

    /** Every D-pad DOWN, so the next focus gain can be paired. */
    @Synchronized
    fun keyDown(nowNs: Long, keyCode: Int = 0) {
        // Volume, power and other non-navigation keys must not open a
        // keydown-to-focus sample that the next unrelated focus step closes.
        if (keyCode != 0 && !isDpadKey(keyCode)) return
        ring().lastKeyDownNs = nowNs
    }

    /** A focus gain after a D-pad DOWN closes the keydown-to-focus sample. */
    @Synchronized
    fun focusGain(nowNs: Long) {
        val ring = ring()
        val started = ring.lastKeyDownNs
        if (started == 0L) return
        ring.lastKeyDownNs = 0L
        val ms = ((nowNs - started) / 1_000_000L).toInt()
        if (ms < 0 || ms > 5_000) return
        ring.keyFocusSamples[ring.keyFocusAt] = ms
        ring.keyFocusAt = (ring.keyFocusAt + 1) % CAPACITY
        if (ring.keyFocusCount < CAPACITY) ring.keyFocusCount++
    }

    /** Scroll start/stop, paired into a settle duration for the active surface. */
    @Synchronized
    fun scrollNote(scrolling: Boolean, nowNs: Long) {
        val ring = ring()
        if (scrolling) {
            if (touchScrollGate) {
                val touchRecent = touchActive || (lastTouchNs != 0L && nowNs - lastTouchNs in 0..2_000_000_000L)
                if (!touchRecent) return
            }
            if (ring.scrollStartedNs == 0L) ring.scrollStartedNs = nowNs
            return
        }
        val started = ring.scrollStartedNs
        ring.scrollStartedNs = 0L
        if (started == 0L) return
        val ms = ((nowNs - started) / 1_000_000L).toInt()
        if (ms < 0 || ms > 60_000) return
        ring.scrollSettleSamples[ring.scrollSettleAt] = ms
        ring.scrollSettleAt = (ring.scrollSettleAt + 1) % CAPACITY
        if (ring.scrollSettleCount < CAPACITY) ring.scrollSettleCount++
    }

    /** The frame the pending press or repeat caused, for every open ring. */
    @Synchronized
    fun frame(nowNs: Long) {
        rings.values.forEach { it.frame(nowNs) }
    }

    private fun percentile(sorted: IntArray, n: Int, p: Int): Int =
        if (n <= 0) 0 else sorted[((n * p + 99) / 100 - 1).coerceIn(0, n - 1)]

    /** One `input: ...` line for the default/no-surface ring, or null. */
    @Synchronized
    fun line(): String? = rings[""]?.line("input")

    /** One `input[surface]: ...` line per named surface that has samples. */
    @Synchronized
    fun surfaceLines(): List<String> =
        rings.keys.filter { it.isNotEmpty() }.sorted().mapNotNull { name ->
            rings[name]?.line("input[$name]")
        }

    /** Test hook: forget every sample. */
    @Synchronized
    fun reset() {
        rings.clear()
        activeSurface = ""
        touchScrollGate = false
        touchActive = false
        lastTouchNs = 0L
    }
}
