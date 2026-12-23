package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.involvesFavorite

/**
 * Which leagues one live poll must refetch, and when there is nothing left to
 * poll for.
 *
 * Pulled out of the ViewModel and made pure so the rule the viewer feels - the
 * score on the game they are watching keeps moving, and the hub stops asking
 * ESPN the moment nothing is in play - is testable without an Android
 * Application, a network or a clock. The ViewModel owns the Job and the 30s
 * beat; this decides whether that Job should exist at all and what it fetches.
 *
 * Only the tab in front of the viewer is polled. A hub left open on NFL must not
 * spend a request a minute re-reading the NHL's board, which is the whole
 * reason the poll is keyed on the selection rather than on every enabled
 * league.
 */
internal object SportsLivePollRules {

    /**
     * The poll's beat. ESPN's own site refreshes at a similar cadence; going
     * faster risks throttling and buys the viewer nothing, since a score does
     * not change between two 30-second ticks.
     */
    const val POLL_INTERVAL_MS = 30_000L

    /**
     * How far ahead of a start time the tick arms for a league that has nothing
     * in play yet.
     *
     * A hub left open on a league whose games are all still UPCOMING used to be
     * polled by nobody - the live set was empty, so the tick was never armed -
     * and kickoff passed unnoticed: the card kept reading UPCOMING (with no
     * score) until the viewer hit REFRESH or left and re-entered the hub. Five
     * minutes is a handful of 30s beats before the first snap, and the arm
     * releases the moment the game is LIVE (which is [hasLive]'s job from then
     * on).
     */
    const val KICKOFF_ARM_MS = 5 * 60_000L

    /**
     * How far past its start time an UPCOMING game may still arm the tick.
     *
     * Six hours: long enough to cover a rain delay and an evening of failed polls
     * recovering - the unbounded past existed for exactly that recovery, because a
     * hub that missed kickoff must still arm when its polls come back - and short
     * enough that a postponed game stops holding the loop in its 30s beat the same
     * day (audit finding 17, 2026-12-01). Past this the game is stale, not late,
     * and the loop falls through to the re-arm wait for the next real start (see
     * [delayUntilNextStartMs], which already excludes a past start).
     *
     * The magnitude matches `STALE_STATE_BUFFER_MS` in EspnSportsRepository (six
     * hours past the feed's own end time, a "live" event reads as finished) on
     * purpose: the codebase already treats six hours as "stale" for a state word,
     * and this is the same judgement applied to the arm. The anchors differ (end
     * time there, start time here) because the arm has no end time to read for
     * league games - a postponed NFL game carries none, so nothing else would ever
     * stop it arming. If either number is ever retuned, retune both.
     */
    const val STALE_ARM_MS = 6L * 60L * 60_000L

    /** True when a section has anything in play right now. */
    fun hasLive(section: LeagueSection?): Boolean {
        if (section == null) return false
        return section.games.any { it.state == GameState.LIVE } ||
            section.tournaments.any { it.state == GameState.LIVE }
    }

    /**
     * True when [section] has a game or tournament that is starting - or that
     * ESPN still reports as UPCOMING even though its start has passed, which is
     * exactly the state a hub sitting on the upcoming slate lands in at kickoff.
     *
     * The past is bounded by [STALE_ARM_MS]: a start more than six hours behind
     * now is stale, not late, and must not keep the loop in its 30s beat (a
     * postponed game carries its original past date and ESPN never flips it, so
     * nothing else would stop it). Inside the window the old rationale holds: a
     * hub that missed kickoff because its polls were failing still arms when they
     * recover.
     *
     * An undated item (`dateMs <= 0`) cannot arm anything: there is no number to
     * compare, and treating "no date" as "now" would poll every TBD fixture for
     * ever. `nowMs <= 0` disables the arm entirely - it means "the caller has no
     * clock", and is what keeps every other use of these rules identical.
     */
    fun hasKickoffArmed(section: LeagueSection?, nowMs: Long): Boolean {
        if (section == null || nowMs <= 0L) return false
        return section.games.any { isKickoffArmed(it.state, it.dateMs, nowMs) } ||
            section.tournaments.any { isKickoffArmed(it.state, it.dateMs, nowMs) }
    }

    /**
     * The one-item form of [hasKickoffArmed], for the favourites filter.
     *
     * Both bounds matter: the start must be inside the next [KICKOFF_ARM_MS], and
     * no further behind than [STALE_ARM_MS]. This single function is what the two
     * keep-alives and [liveLeagues]' Favorites pick share, so the bound reaches
     * all of them with no second copy (see the comment below).
     */
    private fun isKickoffArmed(state: GameState, dateMs: Long, nowMs: Long): Boolean =
        state == GameState.UPCOMING && dateMs > 0L &&
            dateMs <= nowMs + KICKOFF_ARM_MS && dateMs >= nowMs - STALE_ARM_MS

    /**
     * The Favorites test, in halves so that [liveLeagues]' pick and the tick's
     * keep-alive cannot drift apart.
     *
     * The tab's live set is "a game a followed team plays in, LIVE or inside the
     * kickoff arm" ([liveLeagues]); the two questions the poll asks afterwards
     * are those same two states. Written once here, the pick is their OR by
     * construction, so a change to what "favorite" means reaches all three.
     */
    private fun SportsGame.isFavoriteLive(favoriteKeys: Set<String>): Boolean =
        involvesFavorite(favoriteKeys) && state == GameState.LIVE

    private fun SportsGame.isFavoriteKickoffArmed(favoriteKeys: Set<String>, nowMs: Long): Boolean =
        involvesFavorite(favoriteKeys) && isKickoffArmed(state, dateMs, nowMs)

    /**
     * True when [section] holds a LIVE game a followed team is playing - the
     * Favorites tab's answer to [hasLive].
     *
     * [hasLive] is whole-section, which is right for a league tab and wrong for
     * this one: once the followed game goes final while another game in the same
     * league is still live, the league tab has something to watch and Favorites
     * does not, yet both kept polling (and the tick kept waking for kickoffs
     * nobody follows). Games only, like [liveLeagues]' own pick.
     */
    fun hasFavoriteLive(section: LeagueSection?, favoriteKeys: Set<String>): Boolean {
        if (section == null) return false
        return section.games.any { it.isFavoriteLive(favoriteKeys) }
    }

    /** True when [section] holds a favorite game inside the kickoff arm. */
    fun hasFavoriteKickoffArmed(
        section: LeagueSection?,
        favoriteKeys: Set<String>,
        nowMs: Long,
    ): Boolean {
        if (section == null || nowMs <= 0L) return false
        return section.games.any { it.isFavoriteKickoffArmed(favoriteKeys, nowMs) }
    }

    /**
     * How long the poll should sleep, when nothing in its tab is live, until
     * that tab's next scheduled start - or null when the tab has none left.
     *
     * The loop used to simply END the first beat that found nothing live and no
     * kickoff inside [KICKOFF_ARM_MS], and that is the doubleheader bug reported
     * on 2026-10-23: game 1 goes final, game 2 tips off forty minutes later, and
     * a hub left open on that tab never polls again - game 2 sits there reading
     * UPCOMING while it is being played, until a manual refresh or a tab switch.
     * Waiting for the next start is the smallest correct answer: the tick wakes
     * exactly when there is something new to see, and stays asleep for the gap.
     *
     * Undated items cannot arm anything, exactly as in [hasKickoffArmed]. The
     * wait is clamped to [MAX_REARM_MS] so a game two days out is re-checked
     * rather than slept through (an ESPN date can move), and floored at the
     * poll interval so a start that has just passed cannot spin the loop.
     *
     * [favoritesOnly] scopes that wait the same way the tick's own keep-alive is
     * scoped (see [hasFavoriteLive]): on the Favorites tab the next start worth
     * waking for is the next start of a GAME a followed team plays in, never a
     * tournament (a field is not a team) and never a game nobody follows. A
     * league tab passes nothing and keeps the whole-section wait, doubleheader
     * included.
     */
    fun delayUntilNextStartMs(
        sections: List<LeagueSection>,
        paths: List<String>,
        nowMs: Long,
        favoriteKeys: Set<String> = emptySet(),
        favoritesOnly: Boolean = false,
    ): Long? {
        if (nowMs <= 0L) return null
        val nextStart = paths
            .mapNotNull { path ->
                val section = sections.firstOrNull { it.league.path == path }
                    ?: return@mapNotNull null
                val games = section.games
                    .filter {
                        it.state == GameState.UPCOMING && it.dateMs > nowMs &&
                            (!favoritesOnly || it.involvesFavorite(favoriteKeys))
                    }
                    .minOfOrNull { it.dateMs } ?: Long.MAX_VALUE
                val tournaments = if (favoritesOnly) {
                    Long.MAX_VALUE
                } else {
                    section.tournaments
                        .filter { it.state == GameState.UPCOMING && it.dateMs > nowMs }
                        .minOfOrNull { it.dateMs } ?: Long.MAX_VALUE
                }
                minOf(games, tournaments).takeIf { it != Long.MAX_VALUE }
            }
            .minOrNull()
            ?: return null
        return (nextStart - nowMs).coerceIn(POLL_INTERVAL_MS, MAX_REARM_MS)
    }

    /**
     * The furthest ahead the tick will sleep for one unplayed start. Six hours:
     * long enough to cover a doubleheader's gap or an evening's break, short
     * enough that a date ESPN moved is noticed the same day.
     */
    const val MAX_REARM_MS = 6L * 60L * 60_000L

    /**
     * The leagues one poll must refetch for the tab the viewer is on, in the
     * order the sections are in. Empty means "do not poll at all".
     *
     * The FAVORITES tab is a view over the enabled leagues, so its live set is
     * every section holding a live game that involves a followed team. Games
     * only, deliberately: a tournament field is not a team and cannot be
     * followed, so a live Grand Prix has nothing to do with this tab.
     */
    fun liveLeagues(
        sections: List<LeagueSection>,
        selectedPath: String?,
        favoriteKeys: Set<String>,
        nowMs: Long = 0L,
        sheetLeaguePath: String? = null,
    ): List<String> {
        val base = when {
            selectedPath == null -> emptyList()
            selectedPath == SportsLeagues.FAVORITES_PATH -> sections
                .filter { section ->
                    section.games.any {
                        it.isFavoriteLive(favoriteKeys) ||
                            it.isFavoriteKickoffArmed(favoriteKeys, nowMs)
                    }
                }
                .map { it.league.path }
            // Batch F1: the LIVE tab watches every enabled league with a live
            // game or a kickoff inside the arm.
            selectedPath == SportsLeagues.LIVE_PATH -> sections
                .filter { section -> hasLive(section) || hasKickoffArmed(section, nowMs) }
                .map { it.league.path }
            else -> {
                val section = sections.firstOrNull { it.league.path == selectedPath }
                if (section != null && (hasLive(section) || hasKickoffArmed(section, nowMs))) {
                    listOf(selectedPath)
                } else {
                    emptyList()
                }
            }
        }
        if (sheetLeaguePath == null || sheetLeaguePath in base) return base
        val sheetSection = sections.firstOrNull { it.league.path == sheetLeaguePath } ?: return base
        if (!hasLiveGame(sheetSection)) return base
        val wanted = base.toSet() + sheetLeaguePath
        return sections.map { it.league.path }.filter { it in wanted }
    }

    /** True when [section] holds a game in play right now (tournaments excluded). */
    fun hasLiveGame(section: LeagueSection?): Boolean =
        section?.games?.any { it.state == GameState.LIVE } == true

    /**
     * The leagues an explicit refresh or return revalidates from the network.
     *
     * Only what the viewer can see is forced: the selected league on a league
     * tab, the leagues [liveLeagues] picks on Favorites, and the open sheet's
     * league when one is open. Every other enabled league keeps its cache.
     */
    fun forceRefreshLeagues(
        sections: List<LeagueSection>,
        selectedPath: String?,
        favoriteKeys: Set<String>,
        nowMs: Long = 0L,
        sheetLeaguePath: String? = null,
    ): Set<String> {
        // A forced refresh re-reads every enabled league's source, including
        // chosen-day windows and the leagues behind Favorites, not only the
        // selected/live subset.
        val base = sections.map { it.league.path }.toSet()
        return if (sheetLeaguePath == null) base else base + sheetLeaguePath
    }
}
