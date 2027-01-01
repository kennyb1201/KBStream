package com.kennyb1201.kbstream.data.reporting

/**
 * Round 2 D1: snap vs tween landing latency.
 *
 * A rail landing takes one of two paths in [com.kennyb1201.kbstream.ui.components.landComposedRailTarget]:
 * a composed target tweens over [RAIL_CARD_LANDING_MOTION_MS]-scale motion,
 * while an off-screen target snaps with `scrollToItem`. They have different
 * costs and different failure shapes, so they get separate percentile rings and
 * one paste line each in the report.
 */
internal object RailLandingTrace {

    private const val CAPACITY = 32

    private val snapSamples = IntArray(CAPACITY)
    private var snapCount = 0
    private var snapAt = 0

    private val tweenSamples = IntArray(CAPACITY)
    private var tweenCount = 0
    private var tweenAt = 0

    @Synchronized
    fun note(snap: Boolean, durationMs: Long) {
        if (durationMs < 0L || durationMs > 10_000L) return
        val ms = durationMs.toInt()
        if (snap) {
            snapSamples[snapAt] = ms
            snapAt = (snapAt + 1) % CAPACITY
            if (snapCount < CAPACITY) snapCount++
        } else {
            tweenSamples[tweenAt] = ms
            tweenAt = (tweenAt + 1) % CAPACITY
            if (tweenCount < CAPACITY) tweenCount++
        }
    }

    private fun percentile(sorted: IntArray, n: Int, p: Int): Int =
        if (n <= 0) 0 else sorted[((n * p + 99) / 100 - 1).coerceIn(0, n - 1)]

    @Synchronized
    fun line(): String? {
        if (snapCount == 0 && tweenCount == 0) return null
        val snapSorted = IntArray(snapCount) { snapSamples[it] }.also { it.sort() }
        val tweenSorted = IntArray(tweenCount) { tweenSamples[it] }.also { it.sort() }
        return "landing: snapN=$snapCount snapP50=${percentile(snapSorted, snapCount, 50)}ms " +
            "snapP95=${percentile(snapSorted, snapCount, 95)}ms " +
            "snapMax=${if (snapCount > 0) snapSorted[snapCount - 1] else 0}ms " +
            "tweenN=$tweenCount tweenP50=${percentile(tweenSorted, tweenCount, 50)}ms " +
            "tweenP95=${percentile(tweenSorted, tweenCount, 95)}ms " +
            "tweenMax=${if (tweenCount > 0) tweenSorted[tweenCount - 1] else 0}ms"
    }

    @Synchronized
    fun reset() {
        snapCount = 0
        snapAt = 0
        tweenCount = 0
        tweenAt = 0
    }
}
