package com.kennyb1201.kbstream.ui.iptv

/** How long a second OK on the same target counts as a double press (F1, 2026-12-16). */
internal const val GUIDE_DOUBLE_OK_WINDOW_MS = 450L

/**
 * Pure single/double-OK timing for the guide grid (amended F1, 2026-12-16).
 *
 * The single action fires immediately on the first press - the caller never
 * waits to see whether a second arrives. This tracker only remembers the last
 * press so a second KeyDown on the SAME target within [windowMs] is reported as
 * a double, which then escalates to full screen. Key repeat is filtered before
 * it reaches this class (repeatCount > 0), so holding OK is one single press.
 */
internal class GuideOkPressTracker(
    private val windowMs: Long = GUIDE_DOUBLE_OK_WINDOW_MS,
) {
    private var armed = false
    private var lastTarget: String? = null
    private var lastAtMs = 0L

    /**
     * Records a fresh OK press on [targetKey] at [nowMs] and returns true when
     * it completes a double press on the same target inside the window. The
     * window resets after a double so a third press starts a new single.
     */
    fun isDoublePress(targetKey: String, nowMs: Long): Boolean {
        val previousTarget = lastTarget
        val previousAt = lastAtMs
        if (armed && targetKey == previousTarget && nowMs >= previousAt &&
            nowMs - previousAt <= windowMs
        ) {
            reset()
            return true
        }
        armed = true
        lastTarget = targetKey
        lastAtMs = nowMs
        return false
    }

    fun reset() {
        armed = false
        lastTarget = null
        lastAtMs = 0L
    }
}
