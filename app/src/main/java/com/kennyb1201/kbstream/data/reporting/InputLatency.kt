package com.kennyb1201.kbstream.data.reporting

/**
 * How long a D-pad press waits before the app draws its next frame.
 *
 * Added for the 2026-12-10 report ("button taps are still really laggy all
 * through the app"), where the paste could NOT answer the only question the
 * complaint asks: it carried per-frame costs (`home-walk p50=32ms`, with only
 * `uiP50=5ms` of app work in them) but nothing that pairs a PRESS with the frame
 * it caused. A frame that costs 32 ms while the app draws for 5 ms says the box
 * is slow; it does not say the press waited, and the viewer's "a moment" is a
 * wait, not a cost. Those are fixed in different places, so they need separate
 * numbers.
 *
 * The measurement is one pair per press, taken at the door: [press] when the
 * Activity sees the first key of a press (repeatCount 0, so a hold counts once),
 * [frame] from a Choreographer frame callback posted straight after it. The
 * delta is the real "press to picture" wait - every dispatcher hop, recomposition,
 * measure, draw and swap that press caused, on the same clock.
 *
 * Deliberately NOT a scrolling trace: it needs no session, no surface and no
 * start/stop, so a paste taken at any moment has it - and the surfaces compare
 * directly, because the samples are taken by the same code on every screen (the
 * reason the 2026-12-10 paste could say "settings-walk is 16ms" and this line can
 * say whether a press on Settings ever waits).
 *
 * What the number means when you read it: one frame at 60 Hz is ~17 ms, so a
 * p50 up to ~35 ms is one dropped frame and reads as instant; anything at 100 ms
 * or more is a stall the app owns (a composition, a decode or a lock), and that
 * is where the next fix goes. Pure on purpose: `press`/`frame` take the clock as
 * an argument, so a test can pin the statistics without Android.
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

    /** The frame the pending press caused, if one is open. */
    @Synchronized
    fun frame(nowNs: Long) {
        val started = pendingNs
        if (started == 0L) return
        pendingNs = 0L
        val ms = ((nowNs - started) / 1_000_000L).toInt()
        if (ms < 0) return
        samples[at] = ms
        at = (at + 1) % CAPACITY
        if (count < CAPACITY) count++
    }

    /** One `input: ...` line, or null before any press was measured. */
    @Synchronized
    fun line(): String? {
        if (count == 0) return null
        val sorted = IntArray(count) { samples[it] }
        sorted.sort()
        fun pct(p: Int): Int = sorted[((count - 1) * p) / 100]
        val over = sorted.count { it >= 33 }
        return "input: presses=$presses n=$count p50=${pct(50)}ms p95=${pct(95)}ms " +
            "max=${sorted[count - 1]}ms over33=$over stale=$stale"
    }

    /** Test hook: forget every sample. */
    @Synchronized
    fun reset() {
        count = 0
        at = 0
        pendingNs = 0L
        presses = 0L
        stale = 0
    }
}
