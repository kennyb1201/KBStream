package com.kennyb1201.kbstream.data.reporting

/**
 * The last few counts-only IntroDB lookup lines for the diagnostics report
 * (spec 2026-12-16, §6). Format is built by
 * [com.kennyb1201.kbstream.ui.player.formatIntroDbLookupDiagnostic]; this
 * object only owns the small ring and carries no ids, titles or keys.
 */
internal object IntroDbLookupDiagnostics {

    private const val MAX_LINES = 8
    private val lock = Any()
    private val lines = ArrayDeque<String>()

    fun record(line: String) {
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    fun lines(): List<String> = synchronized(lock) { lines.toList() }

    fun line(): String? = synchronized(lock) { lines.lastOrNull() }

    fun reset() = synchronized(lock) { lines.clear() }
}
