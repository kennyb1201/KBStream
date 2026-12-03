package com.kennyb1201.kbstream.data.simkl

/**
 * The READ park, in one line for COPY DIAGNOSTICS (spec 2026-12-01, F1).
 *
 * There are two Simkl parks and only the playback one was visible. On
 * 2026-11-30 the `simkl playback:` line read `parked 52min -> 9min` and its
 * expiry was handed out as the time the COUNTS would recover - but the counts
 * read the read leg, a different park on a different clock. The coincidence that
 * the counts did recover ~midnight is not evidence; nothing in a paste could
 * show whether the read leg was parked at all.
 *
 * Always printed, like the playback line, so "free" is a fact a paste carries
 * rather than the absence of a line.
 *
 * The class is whatever [SimklAuthV2Rules.RateLimit] derived when the park was
 * set, persisted as its own name: `USER_DAILY` / `APP_DAILY` / `BURST`. That is
 * deliberately the same word `parkReads` logs (`reads parked for … limit=…`), so
 * a paste and a logcat can be compared word for word. A park stored before the
 * class was persisted has a deadline and no name: the line prints `(429)` with
 * the true remaining time and invents nothing.
 *
 * Pure and Android-free, so the rendering is pinned by a plain JVM test.
 */
internal object SimklReadParkLine {

    /**
     * [untilMs] is the PERSISTED deadline ([SimklRepository.readParkStatus]),
     * not an in-memory copy: a paste taken in any process then agrees with what
     * the next process restores. [limitName] is null for a park recorded before
     * the class was stored.
     */
    fun format(
        untilMs: Long,
        limitName: String?,
        nowMs: Long,
        /**
         * Why the last library read failed, or null when it answered.
         *
         * The park line is the one line a paste always carries about Simkl
         * reads, so the reason travels on it (2026-12-03: sixteen library
         * attempts in a session, no way to tell a timeout from a 5xx). Nothing
         * else about the line changes; "free" still prints when it prints.
         */
        libraryError: String? = null,
        /**
         * The library leg's budget state (`SimklDailyBudget.libraryCeilingLine`).
         *
         * "Free" is not the same as "allowed": 2026-12-03's paste printed
         * `simkl reads: free` while the library leg was past its own ceiling and
         * every Simkl surface - counts, continue watching, checkmarks - was
         * dark with no line saying why.
         */
        libraryBudget: String? = null
    ): String {
        val reason =
            libraryError
                ?.takeIf { it.isNotBlank() }
                ?.let { " · library last error=$it" }
                .orEmpty() +
                libraryBudget
                    ?.takeIf { it.isNotBlank() }
                    ?.let { " · $it" }
                    .orEmpty()
        if (untilMs <= nowMs) return "simkl reads: free$reason"

        // Whole minutes, the playback line's own rounding: a park of 4 min 59 s
        // reads "4min" on both lines.
        val minutes = ((untilMs - nowMs) / 60_000L).coerceAtLeast(0L)
        val label =
            limitName
                ?.takeIf { it.isNotBlank() }
                ?.let { " (429 $it)" }
                ?: " (429)"
        return "simkl reads: parked ${minutes}min$label$reason"
    }
}
