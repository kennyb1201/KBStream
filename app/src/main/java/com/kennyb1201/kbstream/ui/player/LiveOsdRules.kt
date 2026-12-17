package com.kennyb1201.kbstream.ui.player

/**
 * Pure rules for the full-width live-TV guide OSD (spec 2026-12-15, F1/F2).
 *
 * The block is presentation only: these rules decide the progress, the
 * remaining-minutes label and the time range, so both the channel-change
 * banner and the controls-overlay block paint the same answer. Both instances
 * are full width (spec 2026-12-16 F2); there is no width cap.
 */
internal object LiveOsdRules {
    const val PROGRESS_MAX = 1000
    const val MINUTE_MS = 60_000L
    /** Upper bound for the progress bar's share of the full-width OSD. */
    const val PROGRESS_MAX_WIDTH_DP = 240f

    /** The program is live at [nowMs] only while it is between its start and end. */
    fun isLive(nowMs: Long, startMs: Long, endMs: Long): Boolean =
        endMs > startMs && nowMs >= startMs && nowMs < endMs

    /** Elapsed portion of the program on the 0..[max] progress scale. */
    fun progress(
        nowMs: Long,
        startMs: Long,
        endMs: Long,
        max: Int = PROGRESS_MAX
    ): Int {
        if (endMs <= startMs || max <= 0) return 0
        val span = endMs - startMs
        val elapsed = (nowMs - startMs).coerceIn(0L, span)
        return ((elapsed * max.toLong()) / span).toInt().coerceIn(0, max)
    }

    /** Whole minutes left, rounded up so a part minute still reads as time left. */
    fun remainingMinutes(nowMs: Long, endMs: Long): Int {
        val remaining = (endMs - nowMs).coerceAtLeast(0L)
        return ((remaining + MINUTE_MS - 1L) / MINUTE_MS).toInt()
    }

    fun remainingLabel(minutes: Int): String = "${minutes.coerceAtLeast(0)} min"

    fun timeRange(start: String, end: String): String = "$start \u2013 $end"

    /** The next program line, or empty when the guide has no next title. */
    fun nextLine(start: String, end: String, title: String): String {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return ""
        return "${timeRange(start, end)}  $trimmed"
    }
}
