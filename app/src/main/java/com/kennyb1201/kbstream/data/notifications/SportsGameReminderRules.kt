package com.kennyb1201.kbstream.data.notifications

import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsTeam
import com.kennyb1201.kbstream.data.sports.TournamentEvent
import com.kennyb1201.kbstream.data.sports.involvesFavorite

/**
 * "Your team plays in 15 minutes": which games are worth a reminder, what the
 * reminder says, and how a game is remembered so it is announced once.
 *
 * Pure, on purpose. The worker that runs this is a WorkManager round nobody can
 * watch in CI, and the three mistakes that actually matter here - announcing a
 * game that already started, re-announcing the same game on the next 30-minute
 * tick, and buzzing for a team nobody follows - are all decisions, not I/O, so
 * they live here where a unit test can pin them.
 */
internal object SportsGameReminderRules {

    /**
     * How far ahead a game counts as "starting soon". Match the worker's own
     * cadence: a game is announced on the first tick that sees it inside the
     * window, and the next tick is 30 minutes later, so a wider window would
     * just announce a game twice as far out as the reminder claims.
     */
    const val LEAD_WINDOW_MS = 30L * 60_000L

    /**
     * How long a game id is remembered after it was announced. A game has one
     * start time, so a day is generous; the point is only that the record does
     * not grow without bound.
     */
    const val DEDUPE_TTL_MS = 24L * 60L * 60_000L

    /**
     * Whether the reminder round should exist at all. Following a team OR
     * asking for one game is the opt-in: no followed teams and no individual
     * request, no schedule.
     *
     * [requestedGameIds] is the per-game half (audit: sports F3). It used to be
     * the favourites list alone, so a viewer who follows nobody - or who wants
     * one game between two teams they do not follow - had no path to a reminder
     * at all. The WorkManager row is a global round either way; what changed is
     * what may arm it.
     */
    fun shouldSchedule(
        favoriteKeys: Set<String>,
        requestedGameIds: Set<String> = emptySet()
    ): Boolean = favoriteKeys.isNotEmpty() || requestedGameIds.isNotEmpty()

    /**
     * The games to announce for [favoriteKeys] at [nowMs]: upcoming, involving a
     * followed team, and kicking off inside the lead window. Ordered by kick-off
     * so the soonest game is announced first.
     */
    fun dueGames(
        games: List<SportsGame>,
        favoriteKeys: Set<String>,
        nowMs: Long,
        requestedGameIds: Set<String> = emptySet(),
    ): List<SportsGame> =
        games.asSequence()
            .filter { it.state == GameState.UPCOMING }
            // CATCH-UP GRACE (spec audit 2026-11-18, Sports M3): the round runs
            // on a 30-minute WorkManager interval with no flex guarantee, so a
            // run that lands after kick-off used to find the game ineligible and
            // never announce it at all. A game that started inside this grace is
            // still "starting now" - which is what the body already says - and
            // is announced instead of silently skipped.
            .filter { it.dateMs > nowMs - STARTED_GRACE_MS && it.dateMs <= nowMs + LEAD_WINDOW_MS }
            // A followed team OR the viewer's own request for this game. The
            // window and the upcoming filter above are unchanged: a request is
            // "remind me when it starts", not "buzz me any time".
            .filter {
                it.involvesFavorite(favoriteKeys) || it.id in requestedGameIds
            }
            .sortedBy { it.dateMs }
            .toList()

    /** Batch F3: the tournament twin of [dueGames] for individually requested events. */
    fun dueTournaments(
        events: List<TournamentEvent>,
        requestedIds: Set<String>,
        nowMs: Long,
    ): List<TournamentEvent> =
        events.asSequence()
            .filter { it.state == GameState.UPCOMING }
            .filter { it.dateMs > nowMs - STARTED_GRACE_MS && it.dateMs <= nowMs + LEAD_WINDOW_MS }
            .filter { it.id in requestedIds }
            .sortedBy { it.dateMs }
            .toList()

    /**
     * How long after kick-off a reminder may still fire (spec audit 2026-11-18,
     * Sports M3). Short enough to be useful - the body reads "starting now" - and
     * long enough to cover a late periodic run.
     */
    const val STARTED_GRACE_MS: Long = 5 * 60 * 1000L

    /** The notification's headline: "Yankees @ Red Sox". */
    fun reminderTitle(game: SportsGame): String =
        "${nickname(game.away)} @ ${nickname(game.home)}"

    /** The notification's body: "starts in 15 minutes", or "starting now". */
    fun reminderBody(game: SportsGame, nowMs: Long): String {
        val minutes = minutesUntil(game.dateMs, nowMs)
        return if (minutes <= 0) "starting now" else "starts in $minutes minutes"
    }

    /**
     * Whole minutes from [nowMs] to [dateMs], rounded up so a game 19m30s out
     * reads "20" rather than "19", and floored at 0 for one already at its time.
     */
    fun minutesUntil(dateMs: Long, nowMs: Long): Int {
        val delta = dateMs - nowMs
        if (delta <= 0L) return 0
        return ((delta + 59_999L) / 60_000L).toInt()
    }

    /**
     * A stable per-game notification id, namespaced so it cannot collide with
     * the new-episode and live-reminder alerts sharing the notification tray.
     *
     * The prefix only shifts the hash; it does not make the id spaces disjoint
     * (two hashes of different strings can still land on the same int). This is
     * masked into its own band (0x40000000..0x5FFFFFFF) instead, like the other
     * kinds - the bands are one table, in [NotificationIdBands].
     */
    fun notificationId(gameId: String): Int = NotificationIdBands.inBand(
        NotificationIdBands.SPORTS_GAME,
        "kbstream_sports_game:$gameId".hashCode()
    )

    /**
     * True when [gameId] has not been announced within its TTL. [notifiedAtMs]
     * is the last time it was announced, or null if never.
     */
    fun shouldNotify(gameId: String, notifiedAtMs: Long?, nowMs: Long): Boolean {
        if (gameId.isBlank()) return false
        if (notifiedAtMs == null) return true
        return nowMs - notifiedAtMs >= DEDUPE_TTL_MS
    }

    /** Drops records older than the TTL, so the store cannot grow forever. */
    fun prune(notified: Map<String, Long>, nowMs: Long): Map<String, Long> =
        notified.filterValues { nowMs - it < DEDUPE_TTL_MS }

    /**
     * The short name a headline reads well with.
     *
     * ESPN's own short name first ("Yankees", "Red Sox") - it is the one place
     * the nickname is unambiguous, since taking the last word of the display
     * name turns Boston's into "Sox". Falling back to that last word where the
     * feed carries no short name, and to the code where there is no name at
     * all. Never blank.
     */
    internal fun nickname(team: SportsTeam): String {
        team.shortName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val last = team.displayName.trim().split(' ').lastOrNull { it.isNotBlank() }
        return last?.takeIf { it.length >= 2 } ?: team.abbreviation.ifBlank { team.displayName }
    }
}
