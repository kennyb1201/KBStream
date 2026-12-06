package com.kennyb1201.kbstream.data.reporting

/**
 * Whether a measured gesture is good enough, as one word on its own line
 * (2026-12-06, the frame gate).
 *
 * The `frame:` line has carried the numbers for weeks and every judgement has
 * been made by reading them by hand against the last paste. That does not gate
 * anything: a walk can regress from `p50=16ms` to `p50=33ms` and the build stays
 * green, because the report is only read when someone is chasing a complaint.
 *
 * This is the verdict those reads were making, written down once:
 *
 *  - `p50` past [TARGET_P50_MS] - the normal frame is not fitting a 60 Hz
 *    budget with any room, so the cost is in every frame rather than the tail;
 *  - `p95` past [TARGET_P95_MS] - the bad frames are visible hitches;
 *  - more than [TARGET_HITCH_SHARE_PERCENT] of frames over 33 ms - the tail is
 *    broad enough to read as stutter even if the percentiles alone pass.
 *
 * The targets are deliberately looser than a clean 60 Hz walk (16/17 ms, no
 * hitches): this is a gate against the regressions the field reports are about,
 * not a demand for a perfect frame, and a gate that reds a working box is one
 * that gets ignored.
 *
 * Pure, so the thresholds and the arithmetic are pinned by the JVM suite the PR
 * check already runs - that suite is the CI gate; the verdict on the line is the
 * same rule reaching the field paste.
 */
object FrameBudget {

    /** A median frame that costs more than this is a cost in every frame. */
    const val TARGET_P50_MS = 20

    /** A 95th-percentile frame past this is a visible hitch. */
    const val TARGET_P95_MS = 50

    /** The share of frames over 33 ms a walk may have before it reads as stutter. */
    const val TARGET_HITCH_SHARE_PERCENT = 10

    /** True when any of [TARGET_P50_MS], [TARGET_P95_MS] or the hitch share is exceeded. */
    fun isOver(stats: FrameStats): Boolean =
        stats.p50Ms > TARGET_P50_MS ||
            stats.p95Ms > TARGET_P95_MS ||
            // Compared as a cross-multiplication rather than a rounded share, so
            // 46 of 456 frames (10.08%) is over and 45 of 455 is not.
            stats.frames > 0 &&
            stats.over33Ms.toLong() * 100L >
            TARGET_HITCH_SHARE_PERCENT.toLong() * stats.frames.toLong()

    /**
     * The line's suffix: ` budget=ok` or ` budget=over`, and nothing when there
     * is no sample to judge (the line itself is not printed then either).
     */
    fun suffix(stats: FrameStats?): String = when {
        stats == null -> ""
        isOver(stats) -> " budget=over"
        else -> " budget=ok"
    }
}
