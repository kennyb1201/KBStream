package com.kennyb1201.kbstream.data.reporting

/**
 * The TVDB episode-order lines the diagnostics paste prints (spec 2026-12-14,
 * F0; routed into the paste 2026-12-15).
 *
 * The picker's fail-soft made "no key", "no tvdb id", "login refused",
 * "parked", "parked by a recent failure" and "this show has one order" one
 * indistinguishable nothing, so the F0 diagnostics lines were written to
 * logcat only - which a paste never carries and a TV has no way to read. The
 * same lines go into this ring, and [Diagnostics] prints it, so the next field
 * paste names the leg, the tvdb id, the option count and the reason (or the
 * login's leg, fallback and HTTP code).
 *
 * The lines carry ids, counts and reason words only: never a key, a PIN or a
 * digest. Sixteen lines: one Detail open adds a `tvdb.orders` line and, when
 * it logs in, a `tvdb key=` line, so this holds the repro and the opens around
 * it. The ring is process-wide and is cleared by nothing but [reset] (tests) -
 * the report is taken from Settings AFTER the repro, so leaving Detail, changing
 * title or switching profile must not wipe the evidence.
 */
internal object TvdbTrace {

    /** Lines kept: roughly seven Detail opens, login lines included. */
    private const val MAX_LINES = 16

    private val lock = Any()

    @Volatile
    private var lines: List<String> = emptyList()

    /** Appends one line, dropping the oldest past [MAX_LINES]. */
    fun note(line: String) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        synchronized(lock) { lines = (lines + trimmed).takeLast(MAX_LINES) }
    }

    /** The recent lines, oldest first. Empty until TVDB has been asked. */
    fun lines(): List<String> = lines

    /** Clears the ring (tests). */
    fun reset() {
        synchronized(lock) { lines = emptyList() }
    }
}
