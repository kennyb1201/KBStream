package com.kennyb1201.kbstream.data.iptv

/**
 * Batch A2: the confirm-then-undo window for destructive IPTV setup actions.
 *
 * The window is deliberately a pure rule so the JVM tests can pin both halves:
 * an undo inside the window restores, and an undo after it does not. The
 * ViewModel owns the actual delayed cleanup at expiry (a removed source's
 * cached rows/matches are only forgotten once the window closes).
 */
internal object IptvUndoRules {

    /** How long the undo affordance stays live after a destructive action. */
    const val WINDOW_MS = 8_000L

    /** True while [takenAtMs] is still inside the undo window at [nowMs]. */
    fun withinWindow(
        takenAtMs: Long,
        nowMs: Long,
        windowMs: Long = WINDOW_MS
    ): Boolean = nowMs >= takenAtMs && nowMs - takenAtMs <= windowMs
}
