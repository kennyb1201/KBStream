package com.kennyb1201.kbstream.ui.player

/**
 * Pure rules for the compact live-TV guide OSD (spec 2026-12-15, F1/F2).
 *
 * The block is presentation only: these rules decide the progress, the
 * remaining-minutes label, the time range and the width cap, so both the
 * channel-change banner and the controls-overlay block paint the same answer.
 */
internal object LiveOsdRules {
    const val PROGRESS_MAX = 1000
    const val MINUTE_MS = 60_000L
    private const val TV_MAX_WIDTH_FRACTION = 0.5f
    private const val PHONE_MAX_WIDTH_FRACTION = 0.86f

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

    /** Width cap: about half the TV width, a little wider on a phone. */
    fun maxWidthPx(screenWidthPx: Int, isTv: Boolean): Int {
        val width = screenWidthPx.coerceAtLeast(0)
        val fraction = if (isTv) TV_MAX_WIDTH_FRACTION else PHONE_MAX_WIDTH_FRACTION
        return (width * fraction).toInt()
    }
}
