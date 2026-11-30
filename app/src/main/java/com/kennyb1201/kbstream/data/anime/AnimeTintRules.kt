package com.kennyb1201.kbstream.data.anime

/**
 * Which anime entries a WATCHED TINT counts (spec 2026-11-29, audit G12 F2).
 *
 * The calendar's show-set path ([AnimeTrackerStatus.COMPLETED] entries, via
 * `AnimeTrackerRail.caughtUpCandidates`) answers a different question - "which
 * show is finished, so its next episode is what Upcoming advertises" - and its
 * status filter is load-bearing there: an IN_PROGRESS show with a backlog must
 * not be advertised as caught up.
 *
 * A tint is not a caught-up statement. It says "this episode was watched", which
 * is exactly what `progress > 0` means whatever the status says: a CURRENT anime
 * has watched episodes to tint, a COMPLETED one has all of its own, and a paused
 * or dropped one keeps the episodes that were watched before it was abandoned.
 * So the one filter here is progress, never status - splitting it from the
 * caught-up filter is what keeps the two from drifting into each other, since a
 * shared helper would be right for one caller and silently wrong for the other.
 *
 * Plain JVM and no Android, so the rule is pinned by a unit test rather than by
 * reading the calendar.
 */
internal object AnimeTintRules {

    /** The entries whose watched episodes the calendar may tint. */
    fun watchedEntries(entries: List<AnimeTrackerEntry>): List<AnimeTrackerEntry> =
        entries.filter { entry -> entry.progress > 0 }
}
