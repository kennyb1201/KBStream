package com.kennyb1201.kbstream.data.reporting

/**
 * The badge line of the last press that did NOT wait for badges (spec
 * 2026-12-11, F3).
 *
 * The report already carries the picker's `badges:` line, but that line is
 * recorded by a fetch that APPLIED the pack. The press-of-Play resolve now
 * returns without applying it, so its `awaitedMs=0` - the number the "≤250 ms
 * awaited on a resolve path, 0 for autoplay" budget is read from - would never
 * reach a paste. This keeps the last few, oldest first, and prints nothing until
 * such a press has happened.
 *
 * Counts, durations and pack facts only: no pattern, title or URL.
 */
internal object BadgeTrace {

    private const val MAX_LINES = 3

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
