package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.notifications.SportsGameReminderRules
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsLeague
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import java.util.Locale

/**
 * Resource-backed sports copy.
 *
 * Compose screens use stringResource directly. This helper exists for the pure
 * rules and the reminder worker, which have no Composable but still need the
 * profile's app language at runtime. When no Application context is configured
 * (JVM tests), the English fallback keeps the rules deterministic.
 */
internal object SportsText {
    private fun string(id: Int, fallback: String, vararg args: Any): String {
        val context = AppLanguage.configuredContext()
        if (context != null) {
            val localized = AppLanguage.localizedContext(context)
            val value = runCatching {
                if (args.isEmpty()) localized.getString(id)
                else localized.getString(id, *args)
            }.getOrNull()
            if (value != null) return value
        }
        return if (args.isEmpty()) fallback else String.format(Locale.US, fallback, *args)
    }

    fun dayLabel(offset: Int): String = when (SportsDayRules.clamp(offset)) {
        SportsDayRules.YESTERDAY -> string(R.string.sports_day_yesterday, "Yesterday")
        SportsDayRules.TOMORROW -> string(R.string.sports_day_tomorrow, "Tomorrow")
        else -> string(R.string.sports_day_today, "Today")
    }

    fun emptyMessage(offset: Int, subject: String): String = when (SportsDayRules.clamp(offset)) {
        SportsDayRules.TODAY -> string(
            R.string.sports_no_games_subject_now,
            "No %1\$s games on the schedule right now.",
            subject
        )
        else -> string(
            R.string.sports_no_games_subject_day,
            "No %1\$s games %2\$s. Pick TODAY to come back.",
            subject,
            dayLabel(offset).lowercase(Locale.US)
        )
    }

    fun emptyFavoritesMessage(offset: Int): String = when (SportsDayRules.clamp(offset)) {
        SportsDayRules.TODAY -> string(
            R.string.sports_no_teams_now,
            "None of your teams are playing right now."
        )
        else -> string(
            R.string.sports_no_teams_day,
            "None of your teams are playing %1\$s. Pick TODAY to come back.",
            dayLabel(offset).lowercase(Locale.US)
        )
    }

    fun searchEmptyMessage(offset: Int, query: String): String {
        val day = dayLabel(offset).lowercase(Locale.US)
        val others = SportsDayRules.offsets.filter { it != SportsDayRules.clamp(offset) }
            .joinToString(" or ") { dayLabel(it) }
        return string(
            R.string.sports_nothing_matching,
            "Nothing matching \"%1\$s\" %2\$s. Try %3\$s.",
            query.trim(),
            day,
            others
        )
    }

    fun venueLabel(): String = string(R.string.sports_venue, "Venue")
    fun broadcastLabel(): String = string(R.string.sports_broadcast, "Broadcast")
    fun weekLabel(): String = string(R.string.sports_week, "Week")
    fun roundLabel(): String = string(R.string.sports_round, "Round")
    fun eventLabel(): String = string(R.string.sports_event, "Event")
    fun playoffSeriesLabel(): String = string(R.string.sports_playoff_series, "Playoff series")
    fun liveStatsHeading(): String = string(R.string.sports_live_stats, "LIVE STATS")
    fun finalStatsHeading(): String = string(R.string.sports_final_stats, "FINAL STATS")
    fun tbdLabel(): String = string(R.string.sports_tbd, "TBD")
    fun liveWord(): String = string(R.string.sports_live_tab, "LIVE")
    fun finalWord(): String = string(R.string.sports_final_2, "Final")

    fun watchLabel(
        hasChannel: Boolean,
        lineupMissing: Boolean = false,
        matchingDone: Boolean = true,
    ): String = when {
        hasChannel -> string(R.string.sports_watch, "WATCH")
        !matchingDone -> string(R.string.sports_finding_channel, "Finding channel…")
        lineupMissing -> string(R.string.sports_lineup_not_loaded, "Lineup not loaded")
        else -> string(R.string.sports_not_in_your_playlist, "Not in your playlist")
    }

    fun watchChannelLabel(channel: String): String =
        string(R.string.sports_watch_channel, "WATCH %1\$s", channel)

    fun reminderTitle(game: SportsGame): String {
        val away = SportsGameReminderRules.nickname(game.away)
        val home = SportsGameReminderRules.nickname(game.home)
        return string(R.string.sports_reminder_title, "%1\$s @ %2\$s", away, home)
    }

    fun reminderBody(game: SportsGame, nowMs: Long): String {
        val minutes = SportsGameReminderRules.minutesUntil(game.dateMs, nowMs)
        return if (minutes <= 0) {
            string(R.string.sports_reminder_notification_now, "starting now")
        } else {
            string(R.string.sports_reminder_notification_minutes, "starts in %1\$d minutes", minutes)
        }
    }

    fun tournamentReminderBody(event: com.kennyb1201.kbstream.data.sports.TournamentEvent, nowMs: Long): String {
        val minutes = SportsGameReminderRules.minutesUntil(event.dateMs, nowMs)
        return if (minutes <= 0) {
            string(R.string.sports_reminder_notification_now, "starting now")
        } else {
            string(R.string.sports_reminder_notification_minutes, "starts in %1\$d minutes", minutes)
        }
    }

    fun leagueLabel(league: SportsLeague): String {
        val id = when (league.path) {
            "football/nfl" -> R.string.sports_league_nfl
            "basketball/nba" -> R.string.sports_league_nba
            "baseball/mlb" -> R.string.sports_league_mlb
            "hockey/nhl" -> R.string.sports_league_nhl
            "basketball/wnba" -> R.string.sports_league_wnba
            "football/college-football" -> R.string.sports_league_college_football
            "basketball/mens-college-basketball" -> R.string.sports_league_college_basketball
            "soccer/eng.1" -> R.string.sports_league_premier_league
            "soccer/esp.1" -> R.string.sports_league_la_liga
            "soccer/uefa.champions" -> R.string.sports_league_champions_league
            "soccer/usa.1" -> R.string.sports_league_mls
            "tsdb:4332" -> R.string.sports_league_serie_a
            "tsdb:4331" -> R.string.sports_league_bundesliga
            "tsdb:4334" -> R.string.sports_league_ligue_1
            "tsdb:4350" -> R.string.sports_league_liga_mx
            "tennis/atp" -> R.string.sports_league_tennis
            "mma/ufc" -> R.string.sports_league_ufc
            "mma/pfl" -> R.string.sports_league_pfl
            "golf/pga" -> R.string.sports_league_golf
            "racing/f1" -> R.string.sports_league_f1
            SportsLeagues.FAVORITES_PATH -> R.string.sports_league_favorites
            SportsLeagues.LIVE_PATH -> R.string.sports_league_live
            else -> null
        }
        return if (id != null) string(id, league.label) else league.label
    }

    /** Non-Composable alias used by UI sites that already hold a league. */
    fun leagueDisplayName(league: SportsLeague): String = leagueLabel(league)
}

/** Localized display name for a league when Compose observes app locale changes. */
@androidx.compose.runtime.Composable
internal fun leagueDisplayName(league: SportsLeague): String {
    val id = when (league.path) {
        "football/nfl" -> R.string.sports_league_nfl
        "basketball/nba" -> R.string.sports_league_nba
        "baseball/mlb" -> R.string.sports_league_mlb
        "hockey/nhl" -> R.string.sports_league_nhl
        "basketball/wnba" -> R.string.sports_league_wnba
        "football/college-football" -> R.string.sports_league_college_football
        "basketball/mens-college-basketball" -> R.string.sports_league_college_basketball
        "soccer/eng.1" -> R.string.sports_league_premier_league
        "soccer/esp.1" -> R.string.sports_league_la_liga
        "soccer/uefa.champions" -> R.string.sports_league_champions_league
        "soccer/usa.1" -> R.string.sports_league_mls
        "tsdb:4332" -> R.string.sports_league_serie_a
        "tsdb:4331" -> R.string.sports_league_bundesliga
        "tsdb:4334" -> R.string.sports_league_ligue_1
        "tsdb:4350" -> R.string.sports_league_liga_mx
        "tennis/atp" -> R.string.sports_league_tennis
        "mma/ufc" -> R.string.sports_league_ufc
        "mma/pfl" -> R.string.sports_league_pfl
        "golf/pga" -> R.string.sports_league_golf
        "racing/f1" -> R.string.sports_league_f1
        SportsLeagues.FAVORITES_PATH -> R.string.sports_league_favorites
        SportsLeagues.LIVE_PATH -> R.string.sports_league_live
        else -> null
    }
    return if (id != null) androidx.compose.ui.res.stringResource(id) else league.label
}

/** True when a game is close enough to kickoff that Watch can name its channel honestly. */
internal fun sportsWatchAvailable(game: SportsGame, nowMs: Long = System.currentTimeMillis()): Boolean =
    when (game.state) {
        GameState.LIVE -> true
        GameState.UPCOMING -> game.dateMs <= 0L || game.dateMs <= nowMs + SportsDetailRules.WATCH_WINDOW_MS
        GameState.FINAL -> false
    }
