package com.kennyb1201.kbstream.data.reporting

/**
 * The row auto-play actually chose, and WHY (spec 2026-12-11, F2).
 *
 * `autoplay.start` describes the collection: how long it waited, why it closed,
 * and the HEAD of the answer-order hand. It cannot describe the pick, because
 * the pick is taken from the ranked, deduped and fenced list built after it - so
 * the field paste read `pickAddon=http pickClass=hash` for a press that played
 * an AIOSInstant hash row, and `pickWhy=rank` was a literal in the code.
 *
 * This line is written where the decision is made ([com.kennyb1201.kbstream.domain.streamengine.AutoplayPick]),
 * from the same list the walk is handed and the same add-on lookup the surface
 * shows. One line per decision, ring of a few, printed in COPY DIAGNOSTICS.
 *
 * No link, hash or title: a `res/lang/kind` word, whose add-on, its class, the
 * reason word, and the row's position.
 */
internal object AutoplayPickTrace {

    private const val MAX_LINES = 4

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
