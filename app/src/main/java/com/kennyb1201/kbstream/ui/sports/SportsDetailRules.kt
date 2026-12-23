package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.sports.EspnGameSummary
import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsTeam
import com.kennyb1201.kbstream.data.sports.TournamentEvent

/** One labelled line of the game-detail sheet. */
data class GameDetailRow(val label: String, val value: String)

/**
 * Everything the game detail sheet renders, as pure functions over an
 * already-loaded [SportsGame].
 *
 * The sheet fetches nothing - it is a view over the card's own game - so its
 * whole job is choosing what to draw and in what words, and that is exactly the
 * part worth pinning in a unit test. The status line is the card's own, shared
 * with it rather than re-spelled, so the sheet and the card can never disagree
 * about what "Final" or a kick-off time reads as.
 */
internal object SportsDetailRules {

    /** How close to kickoff an upcoming game may offer Watch as its channel action. */
    const val WATCH_WINDOW_MS: Long = 60L * 60_000L

    /**
     * The matchup, headline style: "Yankees at Red Sox", the feed's own event
     * name where it has one and the two sides otherwise.
     */
    fun matchupTitle(game: SportsGame): String =
        game.name.takeIf { it.isNotBlank() }
            ?: listOf(game.away.displayName, game.home.displayName)
                .filter { it.isNotBlank() }
                .joinToString(" at ")

    /**
     * Live clock / start time / "Final" - the same strings the card draws, from
     * the same helper.
     */
    fun statusLine(game: SportsGame, use24Hour: Boolean): String = when (game.state) {
        GameState.LIVE -> game.statusDetail.ifBlank { SportsText.liveWord() }
        GameState.FINAL -> SportsText.finalWord()
        GameState.UPCOMING -> upcomingLabel(game.dateMs, game.statusDetail, use24Hour)
    }

    /**
     * A tournament's own status line - "Round 1 - Play Complete", the tee time,
     * "Final" - from the same strings the card draws. A tournament has no sides
     * and no score, so this is the whole of its state, and the sheet says it
     * exactly as the card does.
     */
    fun statusLine(event: TournamentEvent, use24Hour: Boolean): String = when (event.state) {
        GameState.LIVE -> event.statusDetail.ifBlank { SportsText.liveWord() }
        GameState.FINAL -> SportsText.finalWord()
        GameState.UPCOMING -> upcomingLabel(event.dateMs, event.statusDetail, use24Hour)
    }

    /**
     * "3 - 2" once there is a score; "vs" before there is one, so an upcoming
     * fixture never reads as a 0-0.
     */
    fun scoreLine(game: SportsGame): String {
        val away = game.away.score?.takeIf { it.isNotBlank() }
        val home = game.home.score?.takeIf { it.isNotBlank() }
        if (away == null && home == null) return "vs"
        return "${away ?: "-"} - ${home ?: "-"}"
    }

    /**
     * The detail rows, in order, with every blank omitted entirely rather than
     * drawn as an empty line: venue, then broadcast, then the week/round line,
     * then the playoff series. A game with none of them yields an empty list and
     * the sheet draws no rows at all.
     */
    fun detailRows(game: SportsGame): List<GameDetailRow> = buildList {
        game.venue?.takeIf { it.isNotBlank() }?.let { add(GameDetailRow(SportsText.venueLabel(), it)) }
        game.broadcastNames.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { names ->
            add(GameDetailRow(SportsText.broadcastLabel(), names.joinToString(", ")))
        }
        // The week where the feed numbers one (football), else ESPN's own note
        // as the round ("ALDS - Game 4"). Never both: the card prefers the week,
        // and the sheet tells the same story.
        val week = game.week?.takeIf { it.isNotBlank() }
        if (week != null) {
            add(GameDetailRow(SportsText.weekLabel(), week))
        } else {
            game.note?.takeIf { it.isNotBlank() }?.let { add(GameDetailRow(SportsText.roundLabel(), it)) }
        }
        // The series is context of its own: "MIL leads series 2-0" is what the
        // 0-0 on a Game 3 card is being played for, while the round row above
        // only names the fixture. Null on every regular-season game, so the row
        // is absent rather than empty.
        game.series?.takeIf { it.isNotBlank() }?.let { add(GameDetailRow(SportsText.playoffSeriesLabel(), it)) }
    }

    /**
     * A tournament's detail rows, from the same field rules the game sheet uses:
     * venue, then broadcast, then ESPN's own context line (a golf round's
     * "Round 2", an F1 weekend's session). Blank fields are omitted rather than
     * drawn as empty lines, so a stop with no venue and no note yields fewer
     * rows instead of a sheet of gaps.
     */
    fun detailRows(event: TournamentEvent): List<GameDetailRow> = buildList {
        event.venue?.takeIf { it.isNotBlank() }?.let { add(GameDetailRow(SportsText.venueLabel(), it)) }
        event.broadcastNames.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { names ->
            add(GameDetailRow(SportsText.broadcastLabel(), names.joinToString(", ")))
        }
        event.note?.takeIf { it.isNotBlank() }?.let { add(GameDetailRow(SportsText.eventLabel(), it)) }
    }

    /**
     * One line per leader, prefixed by the side they play for so the two lines
     * read as "one for each team": "LAL · LeBron James — 28 PTS, 11 REB". Empty
     * when the feed carried no leaders.
     */
    fun leaderLines(game: SportsGame): List<String> = game.leaders.map { leader ->
        val side = leader.teamAbbreviation.trim().takeIf { it.isNotEmpty() }?.let { "$it · " }.orEmpty()
        val summary = leader.summary.trim().takeIf { it.isNotEmpty() }?.let { " — $it" }.orEmpty()
        "$side${leader.name}$summary"
    }

    /**
     * Whether the sheet's stats section is drawn at all.
     *
     * The section is skipped WHOLE when the summary has nothing in it - every
     * field null or empty - so a game ESPN carries no stats for (or one whose
     * summary never arrived) looks exactly like today's sheet: no empty heading,
     * no placeholder rows, no "no stats" line. The three parts are independent,
     * so a soccer summary with stats and no win probability draws its table and
     * no bar.
     *
     * Named for STATS rather than live stats because the same section serves a
     * game in play and one that has ended - the hub keeps a finished slate on the
     * board, and "I just watched that, let me read the box score" is the same
     * question as the live one.
     */
    fun hasStats(summary: EspnGameSummary?): Boolean {
        if (summary == null) return false
        return summary.homeWinProbability != null ||
            summary.teamStats.isNotEmpty() ||
            !summary.lastPlay.isNullOrBlank()
    }

    /**
     * The stats section's own heading: "FINAL STATS" over a game that has
     * ended, "LIVE STATS" over one in play.
     *
     * Says the same fact the status line above it does, in the heading's own
     * words, so a box score under a finished game is never labelled live. An
     * upcoming game never reaches this - there is no summary to head (see
     * [hasStats] and `EspnSummaryRules.shouldFetch`).
     */
    fun statsHeading(game: SportsGame): String =
        if (game.state == GameState.FINAL) SportsText.finalStatsHeading() else SportsText.liveStatsHeading()

    /**
     * Whether [team] is the side the feed says has the ball.
     *
     * The sheet asks once per side to decide which column wears the ball
     * marker, and the card never asks at all. Keyed on ESPN's team id, which is
     * the only stable name a side has, and false whenever the game carries no
     * resolved possession - so the absence of the marker means "the feed did
     * not say", never "this side does not have it". A side the feed gives no id
     * for cannot be marked, because the id is the whole of what the feed said.
     */
    fun possesses(game: SportsGame, team: SportsTeam): Boolean {
        val possessing = game.possessionTeamId?.takeIf { it.isNotBlank() } ?: return false
        return possessing == team.id
    }

    /**
     * The Watch button's label: enabled, or the honest reason it is not.
     *
     * "Not in your playlist" is a claim about the viewer's own lineup, so it is
     * only made when there was a lineup to check against. A hub that could not
     * read one at all says that instead - the alternative is accusing every
     * game on the slate of missing when the fault is a playlist read.
     *
     * [lineupMissing] defaults to false, which is the state every other caller
     * is in: a lineup was read and simply does not carry this game. It is only
     * true once the hub KNOWS it has no lineup - a read still in flight is not
     * an answer and must not be worded as one.
     *
     * [matchingDone] defaults to true, the state of every caller that is looking
     * at an answer rather than a pass in progress. While it is false the hub is
     * still matching, so the button says so ("Finding channel…") rather than
     * claiming the game is not carried - the same honest loading state the card's
     * own channel line shows, so a tap during the 40-60s load explains itself.
     */
    /**
     * Batch E5: Watch is offered only when pressing it plays the game - a live
     * game, or an upcoming one inside the pre-game window. A final or a far-off
     * fixture must not launch whatever happens to be on the channel now.
     */
    fun watchOffered(game: SportsGame, nowMs: Long = System.currentTimeMillis()): Boolean =
        game.state == GameState.LIVE ||
            (game.state == GameState.UPCOMING && game.dateMs > nowMs &&
                game.dateMs - nowMs <= WATCH_WINDOW_MS)

    fun watchOffered(event: TournamentEvent, nowMs: Long = System.currentTimeMillis()): Boolean =
        event.state == GameState.LIVE ||
            (event.state == GameState.UPCOMING && event.dateMs > nowMs &&
                event.dateMs - nowMs <= WATCH_WINDOW_MS)

    fun watchLabel(
        hasChannel: Boolean,
        lineupMissing: Boolean = false,
        matchingDone: Boolean = true,
        channelName: String? = null
    ): String = when {
        hasChannel -> channelName?.takeIf { it.isNotBlank() }
            ?.let(SportsText::watchChannelLabel) ?: SportsText.watchLabel(true)
        !matchingDone -> SportsText.watchLabel(false, lineupMissing = false, matchingDone = false)
        lineupMissing -> SportsText.watchLabel(false, lineupMissing = true, matchingDone = true)
        else -> SportsText.watchLabel(false, lineupMissing = false, matchingDone = true)
    }

    /**
     * "Tue, 7:30 PM" (or "Tue, 19:30") in the device's zone, plus ESPN's own
     * detail if it adds any.
     *
     * [use24Hour] is the viewer's clock setting, from the same switch the hub's
     * header reads - a card and the clock above it must not disagree about the
     * same evening.
     */
    private fun upcomingLabel(dateMs: Long, statusDetail: String, use24Hour: Boolean): String {
        val when_ = if (dateMs > 0L) {
            DateFormats.time(dateMs, DateFormats.weekdayClock(use24Hour))
        } else {
            ""
        }
        val detail = statusDetail.trim()
        // ESPN's "7:30 PM ET" duplicates the clock we just formatted; a detail
        // that is only a time adds nothing, so it is only shown when it says
        // something else (a delayed start, a suspension). The 24-hour token is
        // recognised too: a provider that says "19:30" is the same duplicate in
        // the other convention, and now that the clock can be 24-hour, "19:30
        // • 19:30" would be the one line the toggle could make worse.
        val timeOnly24 = Regex("^\\d{1,2}:\\d{2}(\\s*[A-Za-z]{1,3})?$")
        return when {
            // No date is not "today": an undated fixture is the one thing the
            // feed could not say, and labelling it Today presented a TBD game
            // as the next one on. TBD is the honest word, and ESPN's own detail
            // (a postponed start, a suspension) beats it when it has one.
            when_.isBlank() -> detail.ifBlank { SportsText.tbdLabel() }
            detail.isBlank() || detail.contains("PM", ignoreCase = true) ||
                detail.contains("AM", ignoreCase = true) ||
                (use24Hour && timeOnly24.matches(detail)) -> when_
            else -> "$when_ • $detail"
        }
    }
}
