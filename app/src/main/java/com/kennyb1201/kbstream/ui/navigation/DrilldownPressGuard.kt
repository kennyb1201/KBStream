package com.kennyb1201.kbstream.ui.navigation

/**
 * Stops a rapid double press on a drilldown card from pushing Detail twice.
 *
 * A press is keyed by the item's media type and id, so two different titles
 * pressed in quick succession both open; the same title inside the short press
 * window is treated as one gesture. Shared by every drilldown navigation path
 * (TV and phone).
 */
object DrilldownPressGuard {

    private const val PRESS_WINDOW_MS = 650L

    private var lastKey: String? = null
    private var lastAtMs = 0L

    @Synchronized
    fun allow(key: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (key == lastKey && nowMs - lastAtMs < PRESS_WINDOW_MS) return false
        lastKey = key
        lastAtMs = nowMs
        return true
    }
}
