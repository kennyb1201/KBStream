package com.kennyb1201.kbstream.data.reporting

/**
 * The source picker's lazy-key line (SourcePicker duplicate-key fix, Batch A3).
 *
 * A field crash reported a duplicate LazyColumn key from the screen mapping
 * after progressive publishes and a stale presentation snapshot met a tab row.
 * One bounded line per key build records how many duplicate candidates were
 * avoided and through which path, so a paste can prove the crash class fixed
 * without logcat. Counts and path words only: no title, URL, hash or key text.
 */
internal object PickerKeyTrace {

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
