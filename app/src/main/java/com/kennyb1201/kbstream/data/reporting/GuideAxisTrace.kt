package com.kennyb1201.kbstream.data.reporting

/**
 * The guide axis anchor decisions, in the diagnostics paste (spec 2026-12-16,
 * F1).
 *
 * One line per guide entry and per sidebar-Right, naming the clock, the window,
 * whether the viewer had paged, the scroll offset and where the anchor landed.
 * It is the line that tells the two field suspects apart: a stale window kept by
 * a previous session's page, or a landing scroll that won over the anchor.
 *
 * Process-wide and bounded like [GuideTrace], but kept separate so the existing
 * guide focus ring and its line counts stay unchanged.
 */
internal object GuideAxisTrace {

    private const val MAX_LINES = 8

    private val lock = Any()

    @Volatile
    private var lines: List<String> = emptyList()

    fun note(line: String) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        synchronized(lock) { lines = (lines + trimmed).takeLast(MAX_LINES) }
    }

    fun lines(): List<String> = lines

    fun reset() {
        synchronized(lock) { lines = emptyList() }
    }
}
