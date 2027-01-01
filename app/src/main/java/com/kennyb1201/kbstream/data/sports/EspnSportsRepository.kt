package com.kennyb1201.kbstream.data.sports

import android.util.Log
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * ESPN's public scoreboard feed, read into the hub's own models.
 *
 * No key and no account: the endpoint is
 * `https://site.api.espn.com/apis/site/v2/sports/{league}/scoreboard`, which is
 * what the ESPN site itself calls. Thin on purpose - HTTP and parsing only, so
 * the interesting rules (which channel carries a game) stay in the pure
 * [SportsChannelMatcher] where they can be tested.
 *
 * Cached in memory, per league: 60 seconds while a league has a live game, 15
 * minutes otherwise. A hub opened twice in a minute must not refetch, and a
 * viewer tapping between league tabs should never watch a spinner for a
 * scoreboard the app already has.
 *
 * Failures are never fatal: the cached list is returned even when stale, and an
 * empty list when there is nothing cached - the hub renders an error state.
 */
class EspnSportsRepository(
    private val client: OkHttpClient = defaultClient(),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private data class Cached<T>(val atMs: Long, val value: T)

    // Concurrent, because "one repository per process" is used from parallel
    // coroutines: SportsNotificationWorker fires one async scoreboard() per
    // enabled league (~16 at once) into EspnSportsRepository.shared(), while
    // the hub reads the same instance. Plain HashMaps put concurrently can lose
    // entries, corrupt a bucket, or spin in a resize - in a half-hourly
    // background worker, where nobody is watching a crash log.
    private val scoreboards =
        java.util.concurrent.ConcurrentHashMap<String, Cached<List<SportsGame>>>()
    private val tournaments =
        java.util.concurrent.ConcurrentHashMap<String, Cached<List<TournamentEvent>>>()
    private val tableCache =
        java.util.concurrent.ConcurrentHashMap<String, Cached<List<StandingGroup>>>()

    /**
     * One game's summary, keyed by ESPN event id (ids are ESPN's own, and are
     * unique across its feeds). Small - only games whose sheet has been opened
     * are ever in here - and the 60s [LIVE_TTL_MS] is what makes reopening a
     * sheet free while the hub's 30s tick remains the only thing that re-reads
     * it.
     */
    private val summaries =
        java.util.concurrent.ConcurrentHashMap<String, Cached<EspnGameSummary>>()
    private val failed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Batch E7: in-flight requests coalesce per URL, so a cold entry never duplicates a league fetch. */
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<String?>>()

    /** Batch E7: caches stay bounded; oldest entries are evicted beyond this size. */
    private val maxCachedLeagues = 96

    private fun <T> trimCache(cache: java.util.concurrent.ConcurrentHashMap<String, Cached<T>>) {
        if (cache.size <= maxCachedLeagues) return
        cache.entries.sortedBy { it.value.atMs }
            .take(cache.size - maxCachedLeagues)
            .forEach { cache.remove(it.key, it.value) }
    }

    /**
     * SECONDARY scoreboard windows that failed, keyed by the read that owns the
     * list on screen: the league for [scoreboard]'s TODAY slate, `league@day` for
     * [scoreboardForDay] - the same key shape [failed] uses since the day-chip
     * fix, so the two sets read alike.
     *
     * Kept apart from [failed] so a window the feed is unhappy about never paints
     * "Couldn't reach ESPN" over a primary list that answered fine; the hub turns
     * it into a quiet note instead (see [lastWindowFetchFailed]).
     */
    private val windowFailed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Team reads that failed, keyed (league, team). Kept apart from [failed] so a
     * team sheet's error never becomes a league tab's error - see [teamSchedule].
     */
    private val teamFailed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val tableFailed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val summaryFailed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * The games in [leaguePath], live/upcoming/final, newest event order as
     * ESPN sends it. Empty on a failure with nothing cached.
     *
     * College football is ONE list drawn from TWO windows: the default
     * scoreboard is the FBS division, and the FCS slate (group 81) is only
     * there under `?groups=81` - see [fcsWindow].
     */
    suspend fun scoreboard(leaguePath: String, force: Boolean = false): List<SportsGame> {
        val cached = scoreboards[leaguePath]
        val now = clock()
        if (!force && cached != null && now - cached.atMs < ttlMsForGames(cached.value, now)) {
            // A cache hit has no failed attempt behind it, so the flag is cleared
            // for the list being served: `failed` describes the attempt that
            // produced the list just returned (see [lastFetchFailed]). The case
            // this exists for is cross-read - a failed day-chip fetch left a
            // stale entry behind, and serving TODAY's cached slate must not
            // inherit it (audit findings 8, 2026-12-01).
            //
            // [windowFailed] is deliberately NOT cleared here: that flag describes
            // the CONTENT of the list (a window that failed produced this short
            // one), so it must outlive a serve of it and clear only when a
            // refetch's windows all answer (audit findings 7).
            failed -= leaguePath
            return cached.value
        }
        // The STRICT parse: a body that is not a scoreboard must take the
        // failure path below, not be published as an empty slate (see
        // [parseScoreboardOrNull]).
        val fetched = fetch(leaguePath)?.let { body -> parseScoreboardOrNull(body, leaguePath) }
        if (fetched == null) {
            // The cached list, however stale, beats an empty one: a scoreboard
            // from twenty minutes ago still names the games and the networks.
            failed += leaguePath
            return cached?.value.orEmpty()
        }
        failed -= leaguePath
        // What this pass already had, for the windows that fail below: a stale
        // game beats a silently missing one.
        val before = cached?.value.orEmpty()
        // Whether any secondary window failed this pass. Reported at the end, so
        // the hub can say "some games may be missing" over a list that is real
        // but short - the quiet note, never the error state (audit findings 7,
        // 2026-12-01).
        var windowFailedNow = false
        // ESPN's default college-football scoreboard is the FBS division; a game
        // between two FCS sides is only in the `groups=81` window, so both are
        // read and merged into the one list the hub and the guide already share.
        // That is the whole of the gap Kenny hit on 2026-11-14: Idaho State at
        // Montana was live, 7-7, and in neither place, because nothing ever
        // asked for the window it lived in.
        val base = if (leaguePath == COLLEGE_FOOTBALL) {
            val fcs = fcsWindow()
            if (fcs == null) windowFailedNow = true
            EspnCacheRules.mergeSubdivision(
                fetched,
                // A failed second window keeps what the tab showed a minute ago
                // instead of dropping a third of the slate: stale beats empty
                // here for the reason it does for the whole list.
                fcs ?: EspnCacheRules.carryStaleSubdivision(before, fetched, now)
            )
        } else {
            fetched
        }
        // Whenever the viewer's own calendar day differs from the feed's, one of
        // the two days the TODAY tab claims to show is missing from the default
        // window - so the viewer's day is read too, once.
        //
        // WEST of Eastern the viewer's evening is already tomorrow in the feed's
        // calendar, and their finished games are on the day the endpoint has
        // stopped answering for (see [EspnCacheRules.earlierViewerDay]). EAST of
        // it the mirror case holds between their own midnight and midnight ET:
        // the feed is still on yesterday, so its window answers yesterday's
        // finals and tonight's fixtures - dated on the viewer's own day, which is
        // ET today - are never asked for (see [EspnCacheRules.laterViewerDay])
        // and audit finding 5, 2026-12-01. A 2 AM London refresh used to show
        // nothing but yesterday until 5 AM local.
        //
        // Exactly one of the two can apply at an instant (the viewer's day is
        // earlier, equal or later - never two of them), so a refresh still pays
        // ONE extra read at most. The two windows are merged by id, with the
        // default window's copy winning because it is the one the endpoint just
        // answered.
        //
        // A window that FAILS here is carried, not dropped: tonight's finals are
        // only in this read west of Eastern, so a timeout must cost minutes of
        // freshness rather than the finals themselves (audit findings 7,
        // 2026-12-01).
        val viewerDay = EspnCacheRules.earlierViewerDay(now)
            ?: EspnCacheRules.laterViewerDay(now)
        val viewerDayGames: List<SportsGame>
        if (viewerDay == null) {
            viewerDayGames = emptyList()
        } else {
            val read = readWindow(leaguePath, viewerDay)
            if (read.failed || read.fcsFailed) windowFailedNow = true
            viewerDayGames = windowContribution(read, viewerDay, before, base)
        }
        val fresh = if (viewerDayGames.isEmpty()) base else base + viewerDayGames
        // And a game still in play after midnight Eastern belongs to ESPN's
        // PREVIOUS day window too, which the default request stops asking for
        // the moment the day rolls over - so a 10:30 PM ET tip simply vanished
        // from its tab mid-play (audit C1's first half, 2026-10-23). The day's
        // own body is read for the games that fell out of BOTH windows - a game
        // that outlived its day by more than the viewer's own day, or a viewer
        // whose window was already the right one - and only for a game still in
        // play; the ones that finished with it are not resurrected.
        val carryDay = EspnCacheRules.carryOverDay(before, fresh, now)
        val carried: List<SportsGame>
        if (carryDay == null) {
            carried = emptyList()
        } else {
            val read = readWindow(leaguePath, carryDay)
            if (read.failed || read.fcsFailed) windowFailedNow = true
            carried = if (read.failed) {
                // LIVE only, and the game is already in hand: the carry-over names
                // a game still in play, and the finals that finished with it must
                // stay gone (the same rule the main read's FCS carry keeps).
                EspnCacheRules.carryStaleSubdivision(before, fresh, now)
            } else {
                read.games.filter { game -> fresh.none { it.id == game.id } }
            }
        }
        val merged = if (carried.isEmpty()) fresh else fresh + carried
        if (windowFailedNow) windowFailed += leaguePath else windowFailed -= leaguePath
        scoreboards[leaguePath] = Cached(now, merged)
        trimCache(scoreboards)
        return merged
    }

    /**
     * One CHOSEN day's slate for [leaguePath], as the hub's day chips ask for it
     * (spec audit 2026-11-18, Sports M2).
     *
     * [day] is ESPN's own `BASIC_ISO_DATE` (see `SportsDayRules.dayParam`), and
     * this is the plain `?dates=` window and NOTHING else: a viewer who asked for
     * tomorrow wants tomorrow, not tomorrow merged with whatever is in play
     * now - which is what [scoreboard] deliberately does for the live day, with
     * its two carry-over windows.
     *
     * Cached per (league, day). A past day's slate never changes; a future one
     * can (a flexed kickoff, a postponed game), so the TTL is minutes rather than
     * the day. An EMPTY answer is cached too - a Monday with no games is the
     * honest answer to "NFL tomorrow", not a failure to retry - while a read
     * that actually failed keeps the previous list, exactly as [scoreboard]
     * does.
     *
     * College football goes through [readWindow], so its FCS half is read for the
     * same day through `groups=81`: an FCS game is on the day it is played.
     *
     * A failure is keyed `league@day` rather than by the league (see the
     * two-argument [lastFetchFailed]): the day on screen is the only read that
     * matters to THIS tab, and the TODAY tab - which reads the league key - must
     * not inherit a failed Tomorrow chip's error.
     */
    suspend fun scoreboardForDay(
        leaguePath: String,
        day: String,
        force: Boolean = false,
    ): List<SportsGame> {
        val key = "$leaguePath@$day"
        val cached = scoreboards[key]
        val now = clock()
        if (!force && cached != null && now - cached.atMs < DAY_WINDOW_TTL_MS) {
            failed -= key
            return cached.value
        }
        val fetched = fetch(leaguePath, day)
            ?.let { body -> parseScoreboardOrNull(body, leaguePath) }
        if (fetched == null) {
            // Keyed by (league, day), not by the league: a failed Tomorrow read
            // is TOMORROW's trouble. The TODAY tab and the tournament tab read
            // the plain league key, and one day's failure stored under it painted
            // "Couldn't reach ESPN" over a league that answered fine (audit
            // findings 8, 2026-12-01). The key is the cache key this same read
            // already uses.
            failed += key
            return cached?.value.orEmpty()
        }
        failed -= key
        var windowFailedNow = false
        val games = if (leaguePath == COLLEGE_FOOTBALL) {
            val fcs = fcsWindow(day)
            if (fcs == null) windowFailedNow = true
            EspnCacheRules.mergeSubdivision(
                fetched,
                // The day path's missing half of the main read's carry: an FCS
                // read that blips must not take a day's FCS games off a tab that
                // already showed them (audit findings 7, 2026-12-01). The stale
                // source is this day's own cached list, and the window's day is
                // what bars a broken window from resurrecting an older slate.
                fcs ?: EspnCacheRules.carryStaleWindow(cached?.value.orEmpty(), fetched, day)
            )
        } else {
            fetched
        }
        if (windowFailedNow) windowFailed += key else windowFailed -= key
        scoreboards[key] = Cached(now, games)
        trimCache(scoreboards)
        return games
    }

    /**
     * One TEAM's season schedule, or the last one read when the feed fails
     * (spec audit 2026-11-18, Sports M2's second half).
     *
     * The schedule endpoint answers the whole season - results, the game in play
     * now, and everything still to come - in the same `events` shape the
     * scoreboard uses, which is why the one parser covers it: an ordinary
     * fixture is `competitions[0]` with two `competitors`, exactly as it is on a
     * slate.
     *
     * Deliberately OUTSIDE the hub's own state: a failure here is keyed by
     * (league, team) in [teamFailed] rather than in [failed], because a team the
     * feed is unhappy about must not paint "Couldn't reach ESPN" over the league
     * tab that answered fine. The season is cached for minutes, not the idle
     * quarter-hour: a game in play is in this list, and its score moves.
     */
    suspend fun teamSchedule(leaguePath: String, teamId: String): List<SportsGame> {
        val team = teamId.trim()
        if (team.isEmpty()) return emptyList()
        val key = teamKey(leaguePath, team)
        val cached = scoreboards[key]
        val now = clock()
        if (cached != null && now - cached.atMs < TEAM_SCHEDULE_TTL_MS) return cached.value
        // A TSDB league has no ESPN team path. Never send a `tsdb:` path to
        // ESPN; the hub routes TSDB teams through TheSportsDB's fixture leg.
        if (leaguePath.startsWith(SportsLeagues.THESPORTSDB_PATH_PREFIX)) {
            teamFailed += key
            return cached?.value.orEmpty()
        }
        val body = httpGet(
            SCOREBOARD_BASE + leaguePath + "/teams/" + team + "/schedule",
            "team schedule $leaguePath $team"
        )
        val games = body?.let { parseScoreboardOrNull(it, leaguePath) }
        if (games == null) {
            teamFailed += key
            return cached?.value.orEmpty()
        }
        teamFailed -= key
        scoreboards[key] = Cached(now, games)
        trimCache(scoreboards)
        return games
    }

    /** Whether the last schedule read for this team failed (see [teamSchedule]). */
    fun lastTeamScheduleFailed(leaguePath: String, teamId: String): Boolean =
        teamKey(leaguePath, teamId.trim()) in teamFailed

    /** The tournament events (golf, F1) in [leaguePath]. */
    suspend fun tournamentEvents(leaguePath: String, force: Boolean = false): List<TournamentEvent> {
        val cached = tournaments[leaguePath]
        val now = clock()
        if (!force && cached != null && now - cached.atMs < ttlMsForEvents(cached.value, now)) {
            // Same clearing as the scoreboard's cache hit: a served tournament
            // list is good, so the shared league key must not still claim a
            // failure - and a failed day-chip read must not outlive a tournament
            // serve either (audit findings 8, 2026-12-01).
            failed -= leaguePath
            return cached.value
        }
        // The STRICT parse, for the same reason as the scoreboard's.
        // The clock decides which of a weekend's sessions the card is about.
        val fetched = fetch(leaguePath)?.let { body ->
            parseTournamentEventsOrNull(body, leaguePath, now)
        }
        if (fetched == null) {
            failed += leaguePath
            return cached?.value.orEmpty()
        }
        failed -= leaguePath
        tournaments[leaguePath] = Cached(now, fetched)
        trimCache(tournaments)
        return fetched
    }

    /**
     * The league's standings, grouped by conference/division in the feed's own
     * order, with the empty groups skipped. Empty on a failure with nothing
     * cached.
     *
     * A six-hour TTL rather than the scoreboard's minute-scale one: a table
     * moves at most once a day, and this is a much heavier document than a
     * scoreboard, so refetching it with every tab switch would be pure cost.
     */
    suspend fun standings(
        leaguePath: String,
        /**
         * Read the DIVISION table instead of the conference one (`level=3`).
         * Only the four leagues that publish both ask for it - see
         * [SportsLeague.hasDivisions].
         */
        divisions: Boolean = false,
        force: Boolean = false,
    ): List<StandingGroup> {
        // A division table is a different document from the conference one, so
        // it gets its own cache slot, and its failure is remembered under the
        // same key: both are read for one league, and a division read must never
        // answer for the conference table.
        val key = tableKey(leaguePath, divisions)
        val cached = tableCache[key]
        val now = clock()
        if (!force && cached != null && now - cached.atMs < STANDINGS_TTL_MS) return cached.value
        // The STRICT parse: an unreadable body must not be cached as an empty
        // table for six hours (see [parseStandingsOrNull]).
        val fetched = fetchStandings(leaguePath, level = if (divisions) DIVISION_LEVEL else null)
            ?.let(::parseStandingsOrNull)
        // THE FCS TABLE IS ITS OWN VIEW (spec audit 2026-11-18, Sports M1/L2).
        // The default college-football standings body is the FBS division,
        // exactly as its scoreboard is - so Montana, Montana State and Idaho
        // State were in the scoreboard (group 81 is merged there) and in no
        // table at all. It is read even when the FBS body FAILED, because a
        // failed first window used to end the function here and take the FCS
        // half with it: one broken FBS request answered an empty tab instead of
        // the half that did answer. A failed second body still leaves the FBS
        // table alone.
        val fcsTables = if (leaguePath == COLLEGE_FOOTBALL && !divisions) {
            fetchStandings(leaguePath, groups = FCS_GROUPS)
                ?.let(::parseStandingsOrNull)
                .orEmpty()
        } else {
            emptyList()
        }
        if (fetched == null) {
            tableFailed += key
            // Stale beats empty for the FBS half (the same rule the scoreboard
            // uses); the FCS half is fresh when it answered.
            val fallback = cached?.value.orEmpty() + fcsTables
            return fallback.distinctBy { group -> group.name }
        }
        tableFailed -= key
        // Merged after the FBS groups and deduped by name so a division both
        // views publish is not drawn twice.
        val table = (fetched + fcsTables).distinctBy { group -> group.name }
        tableCache[key] = Cached(now, table)
        trimCache(tableCache)
        return table
    }

    /**
     * One game's summary: team stats, win probability and the last play.
     *
     * Fetched LAZILY - only for a game whose stats exist (live, or finished - see
     * [EspnSummaryRules.shouldFetch]), only while its detail sheet is open (see
     * the hub's `openDetail`) - and cached for [LIVE_TTL_MS] keyed by [eventId],
     * so reopening the sheet inside the minute, and the next 30s tick, cost
     * nothing until the TTL lapses. A finished game's stats never change, but it
     * shares the live TTL on purpose: the tick only runs while some OTHER game in
     * the tab is in play, and the sheet is closed the rest of the time.
     *
     * Null when there is nothing to show: a failure (timeout, HTTP error, an
     * unparseable body) with no cached copy, or a blank event id. The sheet
     * then draws the game without its stats section - never an error card,
     * never a spinner - and that is also what a league ESPN does not summarise
     * gets, because [parseGameSummary] reads every field with `opt*` and yields
     * an empty summary rather than throwing.
     */
    suspend fun gameSummary(
        leaguePath: String,
        eventId: String,
        force: Boolean = false,
    ): EspnGameSummary? {
        if (eventId.isBlank()) return null
        val cached = summaries[eventId]
        val now = clock()
        if (!force && cached != null && now - cached.atMs < LIVE_TTL_MS) return cached.value
        val fetched =
            fetchSummary(leaguePath, eventId)?.let { body -> parseGameSummary(body, leaguePath) }
        if (fetched == null) {
            summaryFailed += eventId
            // A stale summary still beats none, exactly as a stale scoreboard
            // does: the sheet keeps the last stats it drew rather than blinking
            // the section away over one failed request.
            return cached?.value
        }
        summaryFailed -= eventId
        summaries[eventId] = Cached(now, fetched)
        trimCache(summaries)
        return fetched
    }

    /** Whether the last summary attempt for [eventId] failed. */
    fun lastSummaryFetchFailed(eventId: String): Boolean = eventId in summaryFailed

    /**
     * Whether the last TODAY attempt for [leaguePath] failed - [scoreboard]'s
     * default window, or [tournamentEvents], which is TODAY-only by clock.
     *
     * An empty list alone cannot say why it is empty, and the difference
     * matters to the viewer: a league out of season has genuinely nothing on
     * ("No games today") while a league with a network error has to say so and
     * offer a retry. Set on every fetch AND cleared on every cache hit, so it
     * always describes the attempt that produced the list just returned.
     *
     * A chosen day's read is NOT this key - see the two-argument overload.
     */
    fun lastFetchFailed(leaguePath: String): Boolean = leaguePath in failed

    /**
     * Whether the last attempt for [leaguePath] on [day] failed, where [day] is
     * ESPN's own `BASIC_ISO_DATE` (see `SportsDayRules.dayParam`).
     *
     * Keyed `league@day` - the same key [scoreboardForDay] caches under - because
     * a failed day read is THAT day's trouble, not the league's: the TODAY tab
     * must never inherit a failed Tomorrow chip and paint "Couldn't reach ESPN"
     * over a league that answered fine (audit findings 8, 2026-12-01). The same
     * reasoning that keeps a team sheet's failure out of [failed] (see
     * [teamSchedule]), one level up.
     */
    fun lastFetchFailed(leaguePath: String, day: String): Boolean =
        "$leaguePath@$day" in failed

    /**
     * Whether a SECONDARY window behind the last TODAY read failed - the viewer's
     * own day, the carry-over day, or college football's FCS half.
     *
     * Never the league-level error: the primary list on screen is real, only short,
     * so the hub draws a quiet "some games may be missing" note over the cards
     * rather than the "Couldn't reach ESPN" state (audit findings 7, 2026-12-01).
     * Set when a window fails and cleared when the read's windows all answer -
     * including a genuinely-empty answer, which is an answer.
     */
    fun lastWindowFetchFailed(leaguePath: String): Boolean = leaguePath in windowFailed

    /**
     * The day-scoped twin: whether a secondary window behind the last read of
     * [day] failed. Keyed `league@day`, the same shape [scoreboardForDay] caches
     * that day under.
     */
    fun lastWindowFetchFailed(leaguePath: String, day: String): Boolean =
        "$leaguePath@$day" in windowFailed

    /**
     * Whether the last standings attempt for [leaguePath] failed, for the table
     * [divisions] names. See above.
     */
    fun lastStandingsFetchFailed(leaguePath: String, divisions: Boolean = false): Boolean =
        tableKey(leaguePath, divisions) in tableFailed

    /**
     * The TTL a games slate has earned - judged on what it is ABOUT to do as
     * well as what it is doing.
     *
     * The old rule read only `state == LIVE`, from the CACHED list, and that is
     * exactly backwards at the moment a viewer opens the hub: a slate fetched at
     * 6:55 PM holds only UPCOMING games, so it earns the 15-minute idle TTL - and
     * every read after the 7:00 tip-off, including the hub's own 30-second beat,
     * got that same pre-game cache until 7:10. A game going live is the one
     * transition people open this screen for, and it was the slowest thing the
     * cache did.
     *
     * So a slate with a start inside the idle window - or with a start that has
     * already passed while ESPN still calls it UPCOMING - is treated as live for
     * freshness purposes. Nothing about the live TTL itself changed: this only
     * decides which of the two a given slate is worth.
     */
    private fun ttlMsForGames(games: List<SportsGame>, nowMs: Long): Long =
        when {
            EspnCacheRules.gamesNeedLiveTtl(games, nowMs, IDLE_TTL_MS) -> LIVE_TTL_MS
            // A slate that has been PLAYED OUT is finished, not idle (spec audit
            // 2026-11-18, Sports M4): it used to fall to the fifteen-minute idle
            // TTL, so a tab whose games all ended last night was re-fetched four
            // times an hour until the feed's day rolled over - four requests an
            // hour for an answer that cannot change. Held until that rollover
            // instead, capped for a device that slept through a date.
            EspnCacheRules.gamesAreAllFinal(games) ->
                EspnCacheRules.finishedSlateTtlMs(
                    nowMs = nowMs,
                    capMs = FINISHED_SLATE_MAX_TTL_MS,
                    minMs = IDLE_TTL_MS
                )
            else -> IDLE_TTL_MS
        }

    /** The tournament twin of [ttlMsForGames]. */
    private fun ttlMsForEvents(events: List<TournamentEvent>, nowMs: Long): Long =
        when {
            EspnCacheRules.eventsNeedLiveTtl(events, nowMs, IDLE_TTL_MS) -> LIVE_TTL_MS
            // The same "finished is not idle" rule as [ttlMsForGames].
            EspnCacheRules.eventsAreAllFinal(events) ->
                EspnCacheRules.finishedSlateTtlMs(
                    nowMs = nowMs,
                    capMs = FINISHED_SLATE_MAX_TTL_MS,
                    minMs = IDLE_TTL_MS
                )
            else -> IDLE_TTL_MS
        }

    /**
     * The scoreboard body, for the default (Eastern "today") window or for one
     * named ESPN day - `dates=20261023`, the form the endpoint accepts - and for
     * one subdivision `groups`.
     */
    /** The explicit profile app language, or English for Auto/English. */
    private fun espnLanguage(): String {
        val context = com.kennyb1201.kbstream.data.settings.AppLanguage.configuredContext()
            ?: return "en"
        val tag = com.kennyb1201.kbstream.data.settings.AppLanguage.uiLanguageTag(context)
        return tag.trim().substringBefore('-').ifBlank { "en" }
    }

    /** The profile region where ESPN already takes one; defaults to US. */
    private fun espnRegion(): String {
        val context = com.kennyb1201.kbstream.data.settings.AppLanguage.configuredContext()
            ?: return "us"
        return com.kennyb1201.kbstream.data.settings.AppPreferences.getAppRegion(context)
            .trim().lowercase(java.util.Locale.US).ifBlank { "us" }
    }

    private suspend fun fetch(
        leaguePath: String,
        day: String? = null,
        groups: String? = null,
    ): String? {
        val lang = espnLanguage()
        val query = listOfNotNull(
            day?.let { "dates=$it" },
            groups?.let { "groups=$it" },
            // English/Auto stays byte-identical: today's scoreboard carries no
            // query parameters at all.
            lang.takeIf { it != "en" }?.let { "lang=$it" }
        )
        val url = SCOREBOARD_BASE + leaguePath + "/scoreboard" +
            if (query.isEmpty()) "" else "?" + query.joinToString("&")
        val what = "scoreboard $leaguePath" +
            (day?.let { " ($it)" } ?: "") +
            (groups?.let { " groups=$it" } ?: "")
        return httpGet(url, what)
    }

    /**
     * The FCS window of the college-football scoreboard, or null when it could
     * not be read.
     *
     * Group 81 is ESPN's FCS division (80 is FBS, the default window). A game
     * between two FCS sides is in this body and not the default one, and a
     * browser check against the live feed on 2026-11-14 had to be used to find
     * that out: the app's own requests could never show it, because the app
     * never sent the parameter. One extra request per refresh, only for college
     * football, and the body parses with the same reader as every other
     * scoreboard.
     */
    private suspend fun fcsWindow(day: String? = null): List<SportsGame>? =
        fetch(COLLEGE_FOOTBALL, day, groups = FCS_GROUPS)
            ?.let { body -> parseScoreboardOrNull(body, COLLEGE_FOOTBALL) }

    /**
     * One named ESPN day's slate, and which halves of it failed.
     *
     * [failed] is the WHOLE window: the `?dates=` body did not answer, so nothing
     * of that day was read. [fcsFailed] is college football's subdivision half
     * failing while the main body answered. A failed half is still never allowed
     * to take the slate with it - [games] holds what was read either way.
     */
    private data class WindowRead(
        val games: List<SportsGame> = emptyList(),
        val failed: Boolean = false,
        val fcsFailed: Boolean = false,
    )

    /**
     * One named ESPN day's slate, with the FCS window merged in for college
     * football.
     *
     * These reads are extras - they keep a game that outlived its day window on
     * its tab - so a failed extra never takes the slate with it. It used to also
     * erase itself: the null from a failed body became `.orEmpty()`, which is
     * how a window timeout silently removed games (audit findings 7,
     * 2026-12-01). It answers [WindowRead] instead, so the caller can carry the
     * stale slice and say the list is short.
     */
    private suspend fun readWindow(leaguePath: String, day: String): WindowRead {
        val main = fetch(leaguePath, day)
            ?.let { body -> parseScoreboardOrNull(body, leaguePath) }
            ?: return WindowRead(failed = true)
        if (leaguePath != COLLEGE_FOOTBALL) return WindowRead(main)
        val fcs = fcsWindow(day)
        return WindowRead(
            games = EspnCacheRules.mergeSubdivision(main, fcs.orEmpty()),
            fcsFailed = fcs == null,
        )
    }

    /**
     * What one secondary window adds to the slate: the games it answered with, or
     * - when it failed - the stale slice of it the tab already had.
     *
     * The stale source is the cached list, read through
     * [EspnCacheRules.carryStaleWindow] for the window's OWN day, so tonight's
     * finals west of Eastern are carried by the window that holds them while a
     * window that stays broken past midnight cannot resurrect an older slate. The
     * fresh copy wins a duplicate, so a game the window did answer is never
     * duplicated or made stale (see [EspnCacheRules.mergeSubdivision]).
     */
    private fun windowContribution(
        read: WindowRead,
        day: String,
        cached: List<SportsGame>,
        fresh: List<SportsGame>,
    ): List<SportsGame> {
        if (read.failed) {
            return EspnCacheRules.carryStaleWindow(cached, fresh, day)
        }
        val answered = read.games.filter { game -> fresh.none { it.id == game.id } }
        if (!read.fcsFailed) return answered
        // The main body answered and only the FCS half failed: keep both the
        // games that came back and the subdivision games the tab already had.
        return EspnCacheRules.mergeSubdivision(
            answered,
            EspnCacheRules.carryStaleWindow(cached, read.games, day),
        )
    }

    private suspend fun fetchStandings(
        leaguePath: String,
        groups: String? = null,
        /**
         * ESPN's group depth: `level=3` answers the DIVISION tables where the
         * default body answers the conferences (NFL, NBA, MLB, NHL).
         */
        level: String? = null
    ): String? =
        httpGet(
            STANDINGS_BASE + leaguePath +
                "/standings?region=${espnRegion()}&lang=${espnLanguage()}&type=0" +
                (groups?.let { "&groups=$it" } ?: "") +
                (level?.let { "&level=$it" } ?: ""),
            "standings $leaguePath"
        )

    /**
     * The cache and failure key for a league's table: the league path for the
     * conference document, `path#division` for the division one.
     */
    private fun tableKey(leaguePath: String, divisions: Boolean): String =
        if (divisions) leaguePath + DIVISION_KEY_SUFFIX else leaguePath

    /**
     * The summary document: the same `site.api` host and league path the
     * scoreboard uses, with one event named by query parameter.
     */
    private suspend fun fetchSummary(leaguePath: String, eventId: String): String? =
        httpGet(
            SCOREBOARD_BASE + leaguePath + "/summary?event=" + eventId,
            "summary $leaguePath $eventId"
        )

    private suspend fun httpGet(url: String, what: String): String? {
        val existing = inFlight[url]
        if (existing != null) return existing.await()
        val deferred = CompletableDeferred<String?>()
        val prior = inFlight.putIfAbsent(url, deferred)
        if (prior != null) return prior.await()
        return try {
            val value = suspendCancellableCoroutine<String?> { cont ->
                val request = Request.Builder().url(url).get().build()
                val call = client.newCall(request)
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                        Log.w(TAG, "$what failed: ${e.message}")
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        response.use {
                            val result = if (it.isSuccessful) {
                                it.body.string()
                            } else {
                                Log.w(TAG, "$what -> HTTP ${it.code}")
                                null
                            }
                            if (cont.isActive) cont.resume(result)
                        }
                    }
                })
            }
            deferred.complete(value)
            value
        } catch (error: Throwable) {
            deferred.complete(null)
            if (error is kotlinx.coroutines.CancellationException) throw error
            null
        } finally {
            inFlight.remove(url, deferred)
        }
    }

    companion object {
        private const val TAG = "ESPN_SPORTS"
        private const val SCOREBOARD_BASE = "https://site.api.espn.com/apis/site/v2/sports/"

        /** The one league drawn from two subdivisions (see [fcsWindow]). */
        private const val COLLEGE_FOOTBALL = "football/college-football"

        /** ESPN's group depth for a division table (see [fetchStandings]). */
        private const val DIVISION_LEVEL = "3"

        /** Keeps a division table's cache slot apart from the conference one. */
        private const val DIVISION_KEY_SUFFIX = "#division"

        /** ESPN's FCS group; 80 is FBS, which the default window already is. */
        private const val FCS_GROUPS = "81"

        /**
         * The standings host, which is deliberately NOT the scoreboard's: the
         * scoreboard lives on `site.api`, the table on `site.web.api`.
         */
        private const val STANDINGS_BASE = "https://site.web.api.espn.com/apis/v2/sports/"

        /** A live game changes on every drive; a minute is the hub's own tick. */
        private const val LIVE_TTL_MS = 60_000L

        /** Nothing in play: a schedule does not move for a quarter of an hour. */
        private const val IDLE_TTL_MS = 15L * 60_000L

        /**
         * How long a CHOSEN day's window is trusted (Sports M2).
         *
         * Neither the live nor the idle TTL: a past day cannot change at all, a
         * future one can move (a flexed kickoff, a postponement), and the point
         * of the chips is that tapping between three of them costs nothing. Five
         * minutes keeps all three in memory across a normal visit.
         */
        private const val DAY_WINDOW_TTL_MS = 5L * 60_000L

        /**
         * How long a team's season is trusted (Sports M2's second half).
         *
         * The season's shape is stable, but a game in play is inside this list
         * and its score moves, so it shares the chosen day's window rather than
         * the idle quarter-hour.
         */
        private const val TEAM_SCHEDULE_TTL_MS = 5L * 60_000L

        /** One cache/failure key for a team read: the league is half of it. */
        private fun teamKey(leaguePath: String, teamId: String): String =
            "team:$leaguePath:$teamId"

        /**
         * How long a fully-played slate is trusted, at most: the feed's day
         * rollover is the real boundary, and this is the ceiling for a clock that
         * never crossed one (Sports M4).
         */
        private const val FINISHED_SLATE_MAX_TTL_MS = 6L * 60L * 60_000L

        /** A table moves at most daily, so it is held for a quarter of a day. */
        private const val STANDINGS_TTL_MS = 6L * 60L * 60_000L

        private fun defaultClient(): OkHttpClient = BaseHttpClient.derived {
            connectTimeout(15L, TimeUnit.SECONDS)
            readTimeout(15L, TimeUnit.SECONDS)
            // Batch C2: a whole-call ceiling, so a stalled league cannot hold
            // the full pass open past the connect/read windows.
            callTimeout(25L, TimeUnit.SECONDS)
            // Batch C2: the ESPN fan-out is many leagues against one host.
            // OkHttp's default 5/host queued 16 leagues into four waves; ten
            // is enough to clear them in about two while staying bounded.
            dispatcher(
                okhttp3.Dispatcher().apply {
                    maxRequestsPerHost = ESPN_MAX_REQUESTS_PER_HOST
                    maxRequests = ESPN_MAX_REQUESTS
                }
            )
        }

        private const val ESPN_MAX_REQUESTS_PER_HOST = 10
        private const val ESPN_MAX_REQUESTS = 24

        @Volatile
        private var sharedInstance: EspnSportsRepository? = null

        /**
         * The one repository the app shares.
         *
         * The cache IS the repository, and the hub is opened and closed (and
         * recomposed, and returned to from the player) many times a session:
         * a second instance would mean a 30-second live refresh that refetched
         * a scoreboard the app had already downloaded, every single time.
         * Stateless apart from that cache, so one instance serves every
         * caller.
         */
        fun shared(): EspnSportsRepository =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: EspnSportsRepository().also { sharedInstance = it }
            }
    }
}

// ── Parsing ─────────────────────────────────────────────────────────────
//
// Pure functions over ESPN's JSON, internal so a canned payload can be parsed
// in a unit test without a network or an Android context.

/**
 * How stale ESPN's own state word may be before the clock overrules it.
 *
 * Six hours past the feed's own end time, a "live" event is read as finished.
 * The buffer has to absorb a broadcast that runs long (golf routinely does), a
 * timezone edge on the event's end, and ESPN's own slow status flip - but not
 * the days-stale "in" that a golf tournament can carry (see [espnGameState]) or
 * the 47-hour stale state the hub was showing as LIVE.
 */
private const val STALE_STATE_BUFFER_MS = 6L * 60L * 60_000L

/**
 * ESPN's `status.type.state` -> the hub's own three states.
 *
 * `in` is live, `pre` has not started, `post` is over. Anything unrecognised is
 * read as UPCOMING rather than dropped: a game on the schedule the app does not
 * understand is still a game worth listing.
 *
 * [eventEndMs] is the feed's own end time for the event (ESPN's `endDate`,
 * 0 when it carries none). It is a SANITY CHECK, not a second opinion: ESPN's
 * status does not always flip - a golf tournament's `state` can stay "in" for
 * days after the last round is over, which showed the Baycurrent Classic as
 * LIVE 47 hours after it finished - so anything more than
 * [STALE_STATE_BUFFER_MS] past its own end time is read as FINAL whatever the
 * word says. 0 (no end time, the case for most US league games) leaves the
 * clock out of it, exactly as before, and [nowMs] exists so a test can pin the
 * clock rather than wait for it.
 *
 * [feedDetail] is the feed's own status text (`status.type.shortDetail`, then
 * `detail`) - the line a card prints as its clock or its result. It is read for
 * two cases, through one guard ([espnStoppedPlay]):
 *
 * - a `state` of "in" whose text says the fixture is not being played. A
 *   suspended MLB game keeps "in" for as long as the feed leaves it there - no
 *   `endDate` to sanity-check, and the state word never flips - so the hub
 *   listed it under LIVE NOW indefinitely (audit C4, 2026-10-23).
 * - a `state` of "post" whose text says the same. A postponed or canceled game
 *   keeps "post", and a league that omits `completed` leaves the flag with
 *   nothing to say, so the game read as a scoreless FINAL - then aged out of the
 *   slate and pinned it to the finished-slate TTL (audit finding 6, 2026-12-01).
 *
 * In both, FINAL would claim a result that does not exist and LIVE claims play
 * that is not happening, so the game reads as UPCOMING: the answer the feed's
 * own `completed=false` postponed case gets below, and the one that keeps the
 * card on the slate. A rain DELAY is deliberately not in that list - a delayed
 * game is a game in progress that is paused - and a feed that ships no text at
 * all keeps the state word, because inventing a clock is how live games get
 * ended early.
 */
internal fun espnGameState(
    state: String?,
    eventEndMs: Long = 0L,
    nowMs: Long = System.currentTimeMillis(),
    /**
     * ESPN's `status.type.completed`, where the feed publishes it: null when the
     * field is absent, which is NOT the same as false. Together with the status
     * text this is what separates a game that was played from one that was rained
     * out - both carry state "post" - and the word alone used to send a postponed
     * game to FINAL, with no score, indistinguishable from a real result.
     */
    completed: Boolean? = null,
    feedDetail: String? = null,
): GameState {
    if (eventEndMs > 0L && nowMs > eventEndMs + STALE_STATE_BUFFER_MS) {
        return GameState.FINAL
    }
    return when (state?.trim()?.lowercase()) {
        "in" -> if (espnStoppedPlay(feedDetail)) GameState.UPCOMING else GameState.LIVE
        // "post" is the END of the scheduled slot, not proof the game was played:
        // a postponed or canceled game keeps the slot and carries the reason in
        // its status detail. Two signals say it was NOT played, and the feed's
        // own text is the first - the same "suspend"/"postpon"/"cancel" stems the
        // "in" branch above trusts (see [espnStoppedPlay]), because a rained-out
        // game keeps "post" while a league that omits `completed` gives the flag
        // nothing to say, which is how a postponed MLB game landed in FINAL with
        // no score (audit finding 6, 2026-12-01). The flag is the second: an
        // explicitly un-completed post is UPCOMING. With NEITHER, the answer
        // stays FINAL - an absent field must not invent UPCOMING for every league
        // that omits it, or finished games would be stranded on the slate. The
        // text arm is narrow enough for that: a real final's detail is "Final" or
        // a score line and never carries a stopped-play stem, so it can win even
        // when a feed contradicts itself with `completed=true`.
        "post" -> when {
            espnStoppedPlay(feedDetail) -> GameState.UPCOMING
            completed == false -> GameState.UPCOMING
            else -> GameState.FINAL
        }
        else -> GameState.UPCOMING
    }
}

/**
 * Whether the feed's status TEXT says a fixture is not being played.
 *
 * Stems, not whole words: ESPN writes "Suspended", "Susp. Bottom 5th",
 * "Postponed", "Postponement", "Canceled" and "Cancelled" for the same three
 * facts, and the card only needs to know that play is not happening. "Delay" is
 * deliberately absent - see [espnGameState]: a delayed game is live and paused,
 * and reading it as not-in-play would drop it out of LIVE NOW during a rain
 * shower, which is the opposite of the fault this guards (audit C4).
 */
private val STOPPED_PLAY_STEMS = listOf("suspend", "postpon", "cancel")

private fun espnStoppedPlay(detail: String?): Boolean {
    val text = detail?.trim()?.lowercase().orEmpty()
    if (text.isEmpty()) return false
    return STOPPED_PLAY_STEMS.any { text.contains(it) }
}

/**
 * ESPN's `status.type.completed`, or null when the field is absent.
 *
 * `optBoolean` answers false for a missing key, which would read every "post"
 * in a league that does not publish the flag as an unplayed game - so presence
 * is checked first and absence stays absent.
 */
private fun espnCompleted(statusType: JSONObject?): Boolean? =
    statusType?.let { if (it.has("completed")) it.optBoolean("completed") else null }

/** `2024-01-01T00:30Z` -> epoch millis; 0 when unparseable. */
internal fun espnDateMs(raw: String?): Long =
    // OffsetDateTime, not Instant: ESPN writes whole minutes (`00:30Z`), and
    // Instant's ISO format demands seconds, so every kick-off time in the feed
    // parsed to zero - and a card whose date is 0 has no clock to show.
    runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrDefault(0L)

/**
 * The event's own end time, in epoch millis; 0 when the feed carries none.
 *
 * ESPN puts it at the top of the event for the sports that publish one - golf,
 * tennis and racing all date a multi-day tournament with `date`..`endDate` -
 * and on the competition for a few others, so both are read. The league games
 * (NBA, NFL, MLB, NHL) carry neither, and 0 is the honest answer there: with no
 * end time there is nothing for [espnGameState]'s sanity check to compare
 * against, so it leaves the state word alone rather than inventing an end.
 */
private fun espnEventEndMs(event: JSONObject, competition: JSONObject?): Long =
    espnDateMs(event.optString("endDate", "")).takeIf { it > 0L }
        ?: espnDateMs(competition?.optString("endDate", ""))

/**
 * The scoreboard's games, or null when the body is not a scoreboard at all.
 *
 * The strict form is what the repository reads, because "no games" and "this is
 * not a scoreboard" are different answers and only one of them may overwrite a
 * good cached slate (see [scoreboards]). [parseScoreboard] is the lenient form
 * for callers that only render what they are given.
 */
internal fun parseScoreboardOrNull(json: String, leaguePath: String): List<SportsGame>? {
    // NULL, not empty, when this is not a scoreboard document at all: a
    // truncated response, an HTML error page from a proxy, a shape change. The
    // difference is the whole of A1 - an empty list was being treated as a
    // SUCCESS, so one bad body cleared the failure flag and OVERWROTE a good
    // cached slate with "No games today", with no error state and no retry
    // (see `scoreboard`). A missing `events` array is that case; an EMPTY one
    // is a real slate with nothing on.
    val events = espnEventsArray(json) ?: return null
    val games = (0 until events.length()).flatMap { index ->
        events.optJSONObject(index)?.let { event -> espnEventToGames(event, leaguePath) }.orEmpty()
    }
    // Events that all failed to parse are the same class of fault: a league
    // whose payload no longer carries what a game needs (a missing home flag is
    // the live example) would otherwise render as a permanently empty tab that
    // never says why. Reporting it as a failure keeps the last good slate and
    // shows the hub's error state instead.
    if (events.length() > 0 && games.isEmpty()) return null
    return games
}

/** [parseScoreboardOrNull], answering an empty list for an unreadable body. */
internal fun parseScoreboard(json: String, leaguePath: String): List<SportsGame> =
    parseScoreboardOrNull(json, leaguePath).orEmpty()

/** The body's `events` array, or null when the body is not a scoreboard. */
private fun espnEventsArray(json: String): JSONArray? =
    runCatching { JSONObject(json).optJSONArray("events") }.getOrNull()

private fun espnEventToGames(event: JSONObject, leaguePath: String): List<SportsGame> {
    val eventId = event.optString("id", "").ifBlank { return emptyList() }
    val competitions = event.optJSONArray("competitions")
    // ONE competition is the ordinary case - a game. A fight card or a racing
    // weekend carries several, each its own fixture with its own id, date and
    // status, and this read only `competitions[0]` (audit C3, 2026-10-23):
    // UFC 333 ships FOURTEEN bouts, so the hub drew the first prelim bout under
    // the card's own title and the other thirteen did not exist. A body with no
    // `competitions` array falls back to the event-level competitors, as before.
    //
    // A TENNIS tournament carries no competitions of its own: its fixtures sit in
    // `groupings[]`, one array per draw (Men's Singles, Women's Singles,
    // Doubles). Reading only the top-level array found none of them, and a body
    // whose events all yield no game is the strict parse's FAILURE - so a feed
    // that had answered fine (HTTP 200, a full ATP field) drew "Couldn't reach
    // ESPN" on the Tennis tab. The grouped competitions are the same
    // head-to-head shape the top-level array has everywhere else.
    val rows: List<JSONObject?> = when {
        competitions != null && competitions.length() > 0 ->
            (0 until competitions.length()).map { index -> competitions.optJSONObject(index) }
        else -> espnGroupingCompetitions(event).ifEmpty { listOf<JSONObject?>(null) }
    }
    return rows.mapIndexedNotNull { index, competition ->
        val competitors = competition?.optJSONArray("competitors")
            ?: event.optJSONArray("competitors")
        // A head-to-head fixture has exactly two sides. A competition carrying a
        // whole FIELD (a racing session's 22 drivers) is not a game - its league
        // reads the tournament parser instead - so requiring two keeps the
        // fan-out from inventing an opponent out of a grid.
        if (competitors == null || competitors.length() != 2) return@mapIndexedNotNull null
        espnGameOf(
            event = event,
            competition = competition,
            competitors = competitors,
            eventId = eventId,
            // Only a multi-competition event needs a per-bout id; every other
            // league keeps the event id it has always had, so a remembered
            // pick, a reminder and a cached summary keep keying the same thing.
            gameId = if (rows.size <= 1) {
                eventId
            } else {
                eventId + ":" + (competition?.optString("id", "").orEmpty().ifBlank { index.toString() })
            },
            // A bout has no name of its own on the feed; its pairing is the
            // name a viewer reads.
            name = if (rows.size <= 1) {
                event.optString("name", "")
            } else {
                ""
            },
            leaguePath = leaguePath,
        )
    }
}

/**
 * A tennis event's fixtures, flattened out of its `groupings`.
 *
 * The shape is `groupings[] = { grouping = { displayName, slug }, competitions[] }`:
 * one entry per draw, each holding the matches of that draw. Not every event has
 * them (only the tournaments do), which is why this answers an empty list rather
 * than a fault when the array is missing.
 */
private fun espnGroupingCompetitions(event: JSONObject): List<JSONObject> {
    val groupings = event.optJSONArray("groupings") ?: return emptyList()
    val out = ArrayList<JSONObject>()
    for (i in 0 until groupings.length()) {
        val competitions = groupings.optJSONObject(i)?.optJSONArray("competitions") ?: continue
        for (j in 0 until competitions.length()) {
            competitions.optJSONObject(j)?.let { out += it }
        }
    }
    return out
}

/** One competition read as one game. */
private fun espnGameOf(
    event: JSONObject,
    competition: JSONObject?,
    competitors: JSONArray,
    eventId: String,
    gameId: String,
    name: String,
    leaguePath: String,
): SportsGame? {

    // The sides, with the flag the feed actually sent beside each one.
    //
    // A fight card or a tennis match has no home side, and ESPN then sends no
    // `homeAway` at all. Those events used to be DROPPED here: every competitor
    // fell to `away`, the next one overwrote it, `home` stayed null - so a whole
    // league's tabs could parse to nothing while the fetch "succeeded", with no
    // error state to ever show for it (audit C2, 2026-10-23).
    //
    // The flags stay authoritative whenever they exist. Only a side the feed
    // left unnamed is filled from the feed's own order - first competitor away,
    // second home, which is how ESPN ships every card of this shape.
    val sides = ArrayList<Pair<SportsTeam, String>>(competitors.length())
    for (i in 0 until competitors.length()) {
        val row = competitors.optJSONObject(i) ?: continue
        val flag = row.optString("homeAway", "").trim().lowercase()
        sides += espnTeamOf(row = row, homeAway = flag, leaguePath = leaguePath) to flag
    }
    val flaggedHome = sides.indexOfFirst { it.second == "home" }
    val flaggedAway = sides.indexOfFirst { it.second == "away" }
    val awayIndex = when {
        flaggedAway >= 0 -> flaggedAway
        flaggedHome >= 0 -> sides.indices.firstOrNull { it != flaggedHome } ?: -1
        else -> 0
    }
    val homeIndex = when {
        flaggedHome >= 0 -> flaggedHome
        flaggedAway >= 0 -> sides.indices.firstOrNull { it != flaggedAway } ?: -1
        else -> 1
    }
    // A head-to-head card still needs two sides; a one-sided payload is not a
    // game, and saying so is the honest answer rather than inventing an opponent.
    val awayTeam = sides.getOrNull(awayIndex)?.first ?: return null
    val homeTeam = sides.getOrNull(homeIndex)?.first ?: return null

    // `status.period` sits on the status OBJECT, not on its `type` - which is
    // where the state word and the clock live. Kept separately because
    // baseball's inning fallback reads it (see espnBaseballSituation).
    //
    // A competition's own status wins over the event's: on a fight card the
    // event is one long night, while each bout starts and ends on its own.
    val statusObject = competition?.optJSONObject("status") ?: event.optJSONObject("status")
    val status = statusObject?.optJSONObject("type")
    // Both read once, because the situation line is built from the same two
    // facts the state and the clock are (see espnSituation). The feed's end
    // time rides along so a stale "in" cannot show a finished game as LIVE,
    // and so does its own status text: a "Suspended" word is the only signal a
    // league game without an end time ever gives that play has stopped (audit
    // C4).
    val statusDetail = status?.optString("shortDetail", "")
        ?.takeIf { it.isNotBlank() }
        ?: status?.optString("detail", "").orEmpty()
    val state = espnGameState(
        state = status?.optString("state"),
        eventEndMs = espnEventEndMs(event, competition),
        completed = espnCompleted(status),
        feedDetail = statusDetail,
    )
    // The situation block is read ONCE: the card's line and the sheet's
    // possession marker are the two halves of the same answer, so neither can
    // be derived from a different read of the feed than the other.
    val situation = espnSituation(
        state = state,
        sport = espnSport(leaguePath),
        competition = competition,
        statusDetail = statusDetail,
        // Baseball's inning is on the status for the feeds that ship no
        // `details` block (see espnBaseballSituation).
        period = statusObject?.optInt("period", 0) ?: 0,
    )
    return SportsGame(
        id = gameId,
        // The EVENT behind this game: what its summary is fetched by, and what
        // a fight card's fourteen bouts share.
        eventId = eventId,
        league = leaguePath,
        // A bout's pairing stands in for the name the feed only gives a card.
        name = name.ifBlank { "${awayTeam.displayName} vs ${homeTeam.displayName}" },
        // A competition's own start beats the card's: the main event does not
        // begin when the first prelim does.
        dateMs = espnDateMs(competition?.optString("date", "").orEmpty())
            .takeIf { it > 0L } ?: espnDateMs(event.optString("date", "")),
        state = state,
        statusDetail = statusDetail,
        // Free: football's down/distance and baseball's inning/outs are on the
        // competition the card was already parsed from. Null for every other
        // league, and for a game that is not in play.
        situation = situation?.line,
        // And the same read answers "who has the ball" for the sheet, which the
        // line itself cannot: it names the side the ball is ON, not the side
        // holding it. Null wherever the situation is, for the same reason.
        possessionTeamId = situation?.possessionTeamId,
        away = awayTeam,
        home = homeTeam,
        broadcastNames = espnBroadcasts(event, competition),
        // The venue is on the competition for a club game; an event that only
        // names one at the top (a tour stop) reads from there instead.
        venue = espnVenue(competition?.optJSONObject("venue"), event.optJSONObject("venue")),
        note = espnNote(competition?.optJSONArray("notes"), event.optJSONArray("notes")),
        // The playoff series this fixture belongs to, when there is one: the
        // World Series' "MIL leads series 2-0", an NBA round's "Series tied
        // 1-1". Carried on the competition and identical in shape across the
        // team sports, so nothing here is league-specific.
        series = espnSeries(competition?.optJSONObject("series")),
        // A football schedule is read in weeks, and `week.number` is where ESPN
        // puts it. Every other sport leaves it out.
        week = espnWeek(event.optJSONObject("week")),
        // Present on only some sports/feed shapes; the sheet skips the section
        // when it is empty rather than reserving a blank block.
        leaders = espnGameLeaders(competition),
    )
}

/**
 * ESPN's per-side leaders on a competition: the first stat line of each side's
 * leader block, up to two - one per team.
 *
 * The shape is `competitions[0].leaders[] = { team, leaders[] = { athlete,
 * displayValue } }`, one entry per side. Absent on most scoreboards (the NBA's
 * regular-season feed carries no `leaders` at all), which is not a fault: the
 * sheet simply draws no leaders section. A block with no athlete or no value is
 * skipped rather than rendered as an empty row.
 */
internal fun espnGameLeaders(competition: JSONObject?): List<GameLeader> {
    val blocks = competition?.optJSONArray("leaders") ?: return emptyList()
    val out = ArrayList<GameLeader>(2)
    for (i in 0 until blocks.length()) {
        if (out.size >= 2) break
        val block = blocks.optJSONObject(i) ?: continue
        val abbreviation = block.optJSONObject("team")
            ?.optString("abbreviation", "").orEmpty()
        // Each block is a list of stat groups (points, rebounds, ...), and each
        // of those carries the athletes in its own `leaders` array. The head of
        // the first non-empty group is the side's top performer.
        val groups = block.optJSONArray("leaders") ?: continue
        var line: GameLeader? = null
        for (g in 0 until groups.length()) {
            val rows = groups.optJSONObject(g)?.optJSONArray("leaders") ?: continue
            for (r in 0 until rows.length()) {
                val row = rows.optJSONObject(r) ?: continue
                val athlete = row.optJSONObject("athlete")
                val name = athlete?.optString("displayName", "")?.takeIf { it.isNotBlank() }
                    ?: row.optString("displayName", "").takeIf { it.isNotBlank() }
                    ?: continue
                val summary = row.optString("displayValue", "").takeIf { it.isNotBlank() }
                    ?: row.optString("summary", "").takeIf { it.isNotBlank() }
                    ?: ""
                line = GameLeader(name = name, teamAbbreviation = abbreviation, summary = summary)
                break
            }
            if (line != null) break
        }
        if (line != null) out += line
    }
    return out
}

// ── Standings ───────────────────────────────────────────────────────────

/**
 * ESPN's standings document into the hub's groups.
 *
 * The endpoint nests differently per sport and has changed shape before: the
 * live NFL/NBA/MLB payload returns conferences each carrying their own
 * `standings.entries` and no division children, while a payload that DOES split
 * into divisions (and the canned case the tests pin) carries them as
 * `children` of the conference. Both are read the same way:
 *
 *  - a conference WITH division children is flattened into its divisions, in
 *    order, and the conference itself is not emitted (the spec's "conferences
 *    containing divisions");
 *  - a conference with no children is emitted as one group under its own name.
 *
 * A group with no entries is skipped rather than drawn as an empty heading, and
 * a payload that is not standings yields no groups rather than throwing.
 */
internal fun parseStandingsOrNull(json: String): List<StandingGroup>? {
    // NULL for a body that is not a standings document at all (an HTML error
    // page, a truncated read): the caller keeps the last table and reports the
    // failure. Treating it as an empty table was worse here than anywhere else
    // in the repository - the empty result was cached under the six-hour TTL, so
    // one bad response blanked a league's standings until the evening.
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val out = ArrayList<StandingGroup>()
    val conferences = root.optJSONArray("children")
    if (conferences == null || conferences.length() == 0) {
        // ...and a document with no `standings` block either is that same fault,
        // not a table with no rows in it.
        if (root.optJSONObject("standings") == null) return null
        // A flat payload (no conference grouping) is one group of its own.
        val entries = espnStandingEntries(root)
        if (entries.isNotEmpty()) {
            out += StandingGroup(root.optString("name", "Standings"), entries)
        }
        return out
    }
    for (i in 0 until conferences.length()) {
        val conference = conferences.optJSONObject(i) ?: continue
        val conferenceName = conference.optString("name", "")
        val divisions = conference.optJSONArray("children")
        if (divisions != null && divisions.length() > 0) {
            for (j in 0 until divisions.length()) {
                val division = divisions.optJSONObject(j) ?: continue
                val entries = espnStandingEntries(division)
                if (entries.isEmpty()) continue
                // The division keeps the conference it was nested under, so the
                // two-column table can stack each conference's divisions in its
                // own column - a name like "Atlantic" cannot say which one it is.
                out += StandingGroup(
                    name = division.optString("name", ""),
                    entries = entries,
                    conference = conferenceName.takeIf { it.isNotBlank() },
                )
            }
        } else {
            val entries = espnStandingEntries(conference)
            if (entries.isEmpty()) continue
            out += StandingGroup(conferenceName, entries)
        }
    }
    return out
}

/** [parseStandingsOrNull], answering an empty table for an unreadable body. */
internal fun parseStandings(json: String): List<StandingGroup> =
    parseStandingsOrNull(json).orEmpty()

private fun espnStandingEntries(node: JSONObject): List<StandingEntry> {
    val entries = node.optJSONObject("standings")?.optJSONArray("entries") ?: return emptyList()
    return (0 until entries.length()).mapNotNull { index ->
        entries.optJSONObject(index)?.let(::espnStandingEntry)
    }
}

private fun espnStandingEntry(row: JSONObject): StandingEntry? {
    val team = row.optJSONObject("team") ?: return null
    val displayName = team.optString("displayName", "").takeIf { it.isNotBlank() }
        ?: team.optString("name", "").takeIf { it.isNotBlank() }
        ?: return null
    val stats = row.optJSONArray("stats")
    return StandingEntry(
        abbreviation = team.optString("abbreviation", "").takeIf { it.isNotBlank() }
            ?: displayName.take(3).uppercase(),
        displayName = displayName,
        // The same two places a scoreboard's crest can sit, read the same way.
        logoUrl = team.optString("logo", "").takeIf { it.isNotBlank() }
            ?: team.optJSONArray("logos")?.optJSONObject(0)
                ?.optString("href", "")?.takeIf { it.isNotBlank() },
        wins = espnStatText(stats, "wins").toIntOrNull() ?: 0,
        losses = espnStatText(stats, "losses").toIntOrNull() ?: 0,
        ties = espnStatText(stats, "ties").toIntOrNull() ?: 0,
        // Hockey's third figure. ESPN's hockey tables carry no `ties` stat at
        // all - the level game is decided in overtime, and the loss is reported
        // here - so the OTL column has to be read from its own name.
        overtimeLosses = espnStatText(stats, "otLosses").toIntOrNull() ?: 0,
        winPercent = espnStatText(stats, "winPercent"),
        gamesBehind = espnStatText(stats, "gamesBehind"),
        streak = espnStatText(stats, "streak"),
        // Read ONLY where the league is ranked on points (see
        // [SportsLeague.pointsTable]): ESPN reuses this stat name for a point
        // differential in the NBA and seeding numbers in MLB and the WNBA, so
        // its presence says nothing about the table's shape.
        points = espnStatText(stats, "points"),
        // The same id a favourite is stored under, so a row can be followed
        // from the table and match the side on the scoreboard.
        teamId = team.optString("id", "").takeIf { it.isNotBlank() },
    )
}

/**
 * One named stat's value as text, or "" when the row has no such stat.
 *
 * `displayValue` first (ESPN's own formatting: "1.000", "-", "W4"), falling
 * back to the raw numeric `value` where a sport omits the display string.
 */
internal fun espnStatText(stats: JSONArray?, name: String): String {
    if (stats == null) return ""
    for (i in 0 until stats.length()) {
        val stat = stats.optJSONObject(i) ?: continue
        if (stat.optString("name", "") != name) continue
        return stat.optString("displayValue", "").takeIf { it.isNotBlank() }
            ?: stat.optString("value", "").takeIf { it.isNotBlank() }
            ?: ""
    }
    return ""
}

/**
 * ESPN's week number as the card's context line: `{"number": 6}` -> "Week 6".
 *
 * Only a numbered week becomes one. ESPN writes `"number": 0` for the
 * preseason and for a neutral-site game it carries no week for, and "Week 0"
 * is not a week anybody plays - so zero reads as no week at all and the card
 * falls back to the venue.
 */
internal fun espnWeek(week: JSONObject?): String? {
    val number = week?.optInt("number", 0) ?: 0
    if (number <= 0) return null
    val label = week?.optString("text", "").orEmpty().takeIf { it.isNotBlank() }
    return label ?: "Week $number"
}

/**
 * A venue line: "Rocket Arena · Cleveland, OH".
 *
 * ESPN names the place either as a full name plus an address or, on a tour,
 * as a display name on its own ("Beijing, China PR"), and both are read the
 * same way. The parts are joined with a middot so the line reads as one fact,
 * and a shape this does not understand yields null rather than a dangling
 * separator.
 */
internal fun espnVenue(vararg venues: JSONObject?): String? {
    venues.forEach { venue ->
        val name = venue?.optString("fullName", "")?.takeIf { it.isNotBlank() }
            ?: venue?.optString("displayName", "")?.takeIf { it.isNotBlank() }
            ?: return@forEach
        val address = venue?.optJSONObject("address")
        val city = address?.optString("city", "")?.takeIf { it.isNotBlank() }
        val region = address?.optString("state", "")?.takeIf { it.isNotBlank() }
            ?: address?.optString("country", "")?.takeIf { it.isNotBlank() }
        val where = listOfNotNull(city, region).distinct().joinToString(", ")
        return if (where.isBlank()) name else "$name · $where"
    }
    return null
}

/**
 * ESPN's own context line for an event: `notes[0].headline` ("ALDS - Game 4",
 * "Preseason"), or its `text` where the note is a sentence (a tennis result).
 * Blank and missing notes are the same thing here - no line at all.
 */
internal fun espnNote(vararg notes: JSONArray?): String? {
    notes.forEach { notesArray ->
        val head = notesArray?.optJSONObject(0) ?: return@forEach
        head.optString("headline", "").takeIf { it.isNotBlank() }?.let { return it }
        head.optString("text", "").takeIf { it.isNotBlank() }?.let { return it }
    }
    return null
}

/**
 * ESPN's playoff-series line for a competition, or null when it is not part of
 * one.
 *
 * The shape is `competitions[0].series = { type: "playoff", title: "Playoff
 * Series", summary: "MIL leads series 2-0", completed: false,
 * totalCompetitions: 7, competitors: [{ id, wins }, ...] }` - the same in every
 * team sport that plays a series, so the World Series, an NBA first round and a
 * Stanley Cup Final are all read here.
 *
 * The SUMMARY is what a viewer reads, and it is the feed's own sentence: it says
 * who leads and by how much in the same line ("Series tied 1-1" when nobody
 * does), which the two `wins` numbers alone cannot say without the hub inventing
 * wording. A series object with no summary is no line at all - the regular
 * season's absent object and a blank one are the same thing here.
 */
internal fun espnSeries(series: JSONObject?): String? =
    series?.optString("summary", "")?.trim()?.takeIf { it.isNotBlank() }

/**
 * A competitor's score, in either of the two shapes ESPN publishes it in.
 *
 * The scoreboard feed sends a string (`"26"`) and the team schedule endpoint
 * sends an object (`{"value":26,"displayValue":"26"}`). `optString` reads the
 * first correctly and returns the object's own JSON text for the second, which
 * is what a finished Buccaneers game was printing: `Final • {"value":26,...} -
 * {"value":19,...}`. Every consumer downstream reads [SportsTeam.score] as a
 * number - the winner compare included - so the shape has to be settled here,
 * at the one place it is parsed, rather than at each of the three places it is
 * drawn.
 *
 * A score that is not an object is read as the string it is, so the scoreboard
 * path answers exactly what it answered before. Missing or blank stays null,
 * which is how a game that has not kicked off reads.
 */
private fun espnScoreOf(row: JSONObject): String? {
    val score = row.opt("score")
    if (score is JSONObject) {
        // `displayValue` first - ESPN's own formatting, the same preference
        // [espnStatText] makes - and the raw value only where a feed omits it.
        // Null for an object with neither field is deliberate: the string read
        // below would hand back `{}`, which is the fault this removes.
        return score.optString("displayValue", "").takeIf { it.isNotBlank() }
            ?: score.optString("value", "").takeIf { it.isNotBlank() && it != "null" }
    }
    return row.optString("score", "").takeIf { it.isNotBlank() }
}

/**
 * One side of a card, whether the feed calls it a team or an athlete.
 *
 * Tennis and MMA publish a competitor with `athlete` where the ball sports
 * publish `team` - the same slot, a different name - so both are read, and a
 * competitor that is only an athlete still gets a name to print. There is no
 * abbreviation and no crest for a person, which is fine: the card falls back to
 * the name's initials on the same plate a club without a logo gets.
 *
 * [leaguePath] rides along as the side's league, which is what scopes its
 * [SportsTeam.favoriteKey]: ESPN's ids are unique per league, not across the
 * site, so the scope is the only thing that stops a followed team from starring
 * whichever team in another league shares its id.
 */
private fun espnTeamOf(row: JSONObject, homeAway: String, leaguePath: String): SportsTeam {
    val team = row.optJSONObject("team")
    val athlete = row.optJSONObject("athlete")
    val displayName = team?.optString("displayName", "")?.takeIf { it.isNotBlank() }
        ?: team?.optString("name", "")?.takeIf { it.isNotBlank() }
        ?: athlete?.optString("displayName", "")?.takeIf { it.isNotBlank() }
        ?: athlete?.optString("shortName", "")?.takeIf { it.isNotBlank() }
        ?: athlete?.optString("fullName", "")?.takeIf { it.isNotBlank() }
        ?: row.optString("displayName", "")
    val abbreviation = team?.optString("abbreviation", "").orEmpty()
        .ifBlank { row.optString("abbreviation", "") }
        // An athlete has no code of their own, so derive one from the name -
        // "Carlos Alcaraz" reads ALCARAZ next to the score, which is what a
        // bracket actually prints.
        .ifBlank { displayName.trim().split(' ').lastOrNull().orEmpty().uppercase() }
    // The mark, in the order ESPN offers one. `logo` (a single string) is
    // where the LIVE scoreboard carries a club crest - `logos`, the array the
    // detail pages use, is simply absent from the feed, so reading only that
    // left every card printing initials instead of a crest. A person has no
    // crest at all: a headshot where the sport publishes one, else the country
    // flag ESPN does publish for tennis, MMA and golf.
    val mark = team?.optString("logo", "")?.takeIf { it.isNotBlank() }
        ?: team?.optJSONArray("logos")?.optJSONObject(0)?.optString("href", "")
            ?.takeIf { it.isNotBlank() }
        ?: athlete?.optJSONObject("headshot")?.optString("href", "")
            ?.takeIf { it.isNotBlank() }
        ?: athlete?.optJSONObject("flag")?.optString("href", "")
            ?.takeIf { it.isNotBlank() }        // ESPN's own id, which - with the league beside it - is what a favourite
    // is stored under: a club can be renamed, and a person's display name can be
    // spelled six ways, but the id is the same row in the feed every week.
    val id = team?.optString("id", "")?.takeIf { it.isNotBlank() }
        ?: athlete?.optString("id", "")?.takeIf { it.isNotBlank() }
    return SportsTeam(
        id = id,
        abbreviation = abbreviation,
        displayName = displayName,
        logoUrl = mark,
        score = espnScoreOf(row),
        isHome = homeAway.equals("home", ignoreCase = true),
        record = row.optJSONArray("records")?.optJSONObject(0)?.optString("summary", "")
            ?.takeIf { it.isNotBlank() },
        // The AP Top 25 ranking, which only the college feeds carry. ESPN
        // publishes it on the COMPETITOR - `curatedRank` is a sibling of
        // `team`, not a field inside it - and an unranked side is a sentinel
        // (99) rather than a missing key, so a number only becomes a rank when
        // it is inside the poll. Every pro feed and every person reads null.
        rank = row.optJSONObject("curatedRank")?.optInt("current")?.takeIf { it in 1..25 },
        colorHex = team?.optString("color", "")?.takeIf { it.isNotBlank() },
        // The nickname ESPN publishes ("Yankees", "Red Sox"), used where a
        // heading reads better with the name than the code - see a game
        // reminder's title.
        shortName = team?.optString("shortDisplayName", "")?.takeIf { it.isNotBlank() }
            ?: athlete?.optString("shortName", "")?.takeIf { it.isNotBlank() },
        // Half of the side's identity for a favourite: see espnTeamOf.
        league = leaguePath,
    )
}

/**
 * Whether a cached slate must be re-read on the live cadence.
 *
 * Pure and internal so the rule is a unit test instead of a field report. The
 * rule it replaces asked only "is anything LIVE in the CACHED list", which is
 * blind in exactly one direction and the wrong one: a 6:55 PM slate holds a
 * 7:00 tip-off as UPCOMING, so it earned the fifteen-minute idle TTL and the
 * kick-off itself was the slowest thing the hub ever showed (see
 * [EspnSportsRepository.scoreboard]).
 */
internal object EspnCacheRules {

    /**
     * A live item, or an UPCOMING one whose start is inside the idle window -
     * including one whose start has already passed while ESPN still calls it
     * upcoming, which is the state every slate lands in at kickoff.
     */
    fun gamesNeedLiveTtl(games: List<SportsGame>, nowMs: Long, idleTtlMs: Long): Boolean =
        games.any { it.state == GameState.LIVE } ||
            games.any {
                it.state == GameState.UPCOMING && startsWithin(it.dateMs, nowMs, idleTtlMs)
            }

    /**
     * A slate that has been played out: at least one game, nothing live and
     * nothing still to come (spec audit 2026-11-18, Sports M4). Deliberately
     * requires a NON-empty list - an empty answer is a failure or a day with no
     * games, and pinning either for hours would be the opposite of the point.
     */
    fun gamesAreAllFinal(games: List<SportsGame>): Boolean =
        games.isNotEmpty() && games.all { it.state == GameState.FINAL }

    /** The tournament twin of [gamesAreAllFinal]. */
    fun eventsAreAllFinal(events: List<TournamentEvent>): Boolean =
        events.isNotEmpty() && events.all { it.state == GameState.FINAL }

    /**
     * How long a finished slate stays trusted: until ESPN's own day rolls over,
     * which is when the endpoint starts answering for a different set of games -
     * clamped to [minMs]..[capMs] so a wildly wrong clock cannot pin it for a
     * day or drop it to zero.
     */
    fun finishedSlateTtlMs(nowMs: Long, capMs: Long, minMs: Long): Long {
        val zone = java.time.ZoneId.of("America/New_York")
        val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val rollover = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return (rollover - nowMs).coerceIn(minMs, capMs)
    }

    /** The tournament twin of [gamesNeedLiveTtl]. */
    fun eventsNeedLiveTtl(
        events: List<TournamentEvent>,
        nowMs: Long,
        idleTtlMs: Long,
    ): Boolean =
        events.any { it.state == GameState.LIVE } ||
            events.any {
                it.state == GameState.UPCOMING && startsWithin(it.dateMs, nowMs, idleTtlMs)
            }

    /**
     * An undated item cannot be imminent: there is no number to compare, and
     * treating "no date" as "now" would hold every TBD fixture on the short TTL
     * for ever.
     */
    private fun startsWithin(dateMs: Long, nowMs: Long, idleTtlMs: Long): Boolean =
        dateMs > 0L && dateMs <= nowMs + idleTtlMs

    /**
     * The day the scoreboard endpoint groups a timestamp into, as its own
     * `dates=` parameter writes it ("20261023").
     *
     * EASTERN, deliberately, because that is the feed's day: the endpoint's
     * default window is the current US Eastern day, which a Pacific viewer's 9 PM
     * tip is already outside of. The real zone (not a fixed offset) so the DST
     * boundary moves this with the feed's own.
     */
    fun espnDay(dateMs: Long): String =
        java.time.Instant.ofEpochMilli(dateMs)
            .atZone(java.time.ZoneId.of("America/New_York"))
            .toLocalDate()
            .format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)

    /**
     * The VIEWER's own calendar day, in the same form, in [zone].
     *
     * The feed's day is Eastern; a viewer's evening is not. Between midnight ET
     * and the viewer's own midnight, those are two different dates - 9 PM in
     * California is already tomorrow in the feed's calendar.
     */
    fun viewerDay(
        dateMs: Long,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): String =
        java.time.Instant.ofEpochMilli(dateMs)
            .atZone(zone)
            .toLocalDate()
            .format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)

    /**
     * The viewer's own day when it is EARLIER than the feed's, or null when the
     * default window is the whole story.
     *
     * The scoreboard endpoint's default window is the current EASTERN day. It
     * rolls over at midnight ET - 9 PM in California - and from that moment the
     * default request answers the NEW day's slate. A game still in play is
     * carried below (see [carryOverDay]); the ones that finished earlier that
     * Pacific evening are dated on the day the endpoint has stopped asking for,
     * so the FINAL group emptied out and the evening's results vanished from a
     * tab that had just shown them (audit C1's second half, 2026-10-23).
     *
     * The rule this and [laterViewerDay] keep between them is "the viewer's day
     * differs from the feed's day", in either direction. West of Eastern the
     * viewer's calendar trails the feed's, and the missing window holds games
     * already played. East of Eastern it leads, and the missing window holds
     * games not yet played - the case [laterViewerDay] reads. Neither direction
     * may be dropped: the first is the 2026-10-23 finals that vanished, the
     * second is a 2 AM London TODAY tab showing yesterday's slate (audit
     * finding 5, 2026-12-01). Exactly one of the two is ever non-null, because
     * the viewer's day is earlier, equal or later - never two of them - so a
     * refresh reads at most one extra day.
     *
     * String comparison is chronological here because [espnDay] and [viewerDay]
     * are both `BASIC_ISO_DATE`.
     */
    fun earlierViewerDay(
        dateMs: Long,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): String? =
        viewerDay(dateMs, zone).takeIf { it < espnDay(dateMs) }

    /**
     * The viewer's own day when it is LATER than the feed's, or null when the
     * default window is the whole story.
     *
     * The mirror of [earlierViewerDay], and the same arithmetic. Between the
     * viewer's midnight and midnight ET, east of Eastern, their calendar is a day
     * AHEAD of the feed's: at 2 AM in London the feed's day is still the previous
     * ET date (9 PM ET; 10 PM in summer), so the default window answers
     * yesterday's slate and every fixture of the viewer's own day - ET today, the
     * day the hub's TODAY tab names - is never asked for. The tab then says the
     * slate is over until midnight ET, 5 AM in London (audit finding 5,
     * 2026-12-01).
     *
     * That later slate is the one the viewer is watching, not "a slate nobody is
     * watching": it is the current ET day, which is exactly what the TODAY tab
     * claims to show. It merges into the default window by id with the default
     * copy winning, the same precedence [mergeSubdivision] states.
     */
    fun laterViewerDay(
        dateMs: Long,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): String? =
        viewerDay(dateMs, zone).takeIf { it > espnDay(dateMs) }

    /**
     * Two windows of one league's slate as a single list: the primary window
     * first, then whatever it did not already carry, matched by event id.
     *
     * The primary's copy wins a duplicate because it is the window the endpoint
     * answered for the viewer's own day - the precedence the viewer-day merge
     * already uses. One game is one card in the hub and one cell in the guide,
     * whichever windows it appeared in.
     */
    fun mergeSubdivision(
        primary: List<SportsGame>,
        extra: List<SportsGame>,
    ): List<SportsGame> =
        if (extra.isEmpty()) {
            primary
        } else {
            primary + extra.filter { game -> primary.none { it.id == game.id } }
        }

    /**
     * What a failed FCS read leaves on the tab: last time's copy of the games the
     * primary window does not carry, while they are still worth showing.
     *
     * "Still worth showing" is a game in progress, or one dated on today's ESPN
     * day. A transient failure during the evening therefore keeps tonight's
     * scores on the tab and on its guide cells, while a window that stays broken
     * past midnight cannot resurrect yesterday's finals. The scores are as old as
     * the last good read, which is the bargain the whole slate already makes when
     * its own fetch fails.
     */
    fun carryStaleSubdivision(
        cached: List<SportsGame>,
        fresh: List<SportsGame>,
        nowMs: Long,
    ): List<SportsGame> = carryStaleWindow(cached, fresh, espnDay(nowMs))

    /**
     * The stale slice of ONE window: the cached games it would have answered
     * with, while they are still worth showing - in progress, or dated on that
     * window's own day.
     *
     * [carryStaleSubdivision] is this function with today's ESPN day, which is
     * the main read's FCS window; a viewer-day or chosen-day read passes the day
     * it asked for instead, so tonight's finals are carried by the window that
     * holds them (audit findings 7, 2026-12-01). The day is what bars a window
     * that stays broken past midnight from resurrecting games nobody is watching.
     */
    fun carryStaleWindow(
        cached: List<SportsGame>,
        fresh: List<SportsGame>,
        day: String,
    ): List<SportsGame> = cached.filter { game ->
        fresh.none { it.id == game.id } &&
            (game.state == GameState.LIVE || (game.dateMs > 0L && espnDay(game.dateMs) == day))
    }

    /**
     * The ESPN day whose slate must also be read, or null when today's is enough.
     *
     * A game that is LIVE in the cached slate, absent from the fresh one, and
     * dated on an EARLIER ESPN day is a game that has outlived its day window:
     * midnight Eastern rolled the endpoint over to the next slate and the game
     * vanished mid-play (audit C1, 2026-10-23). Reading that one day again is
     * what keeps it on its tab until it actually finishes - the second read
     * carries its current state, so the moment it is FINAL it stops qualifying.
     *
     * A final or upcoming game that leaves the window is NOT carried: only a
     * game in progress is a game the viewer is watching disappear.
     */
    fun carryOverDay(
        cached: List<SportsGame>,
        fresh: List<SportsGame>,
        nowMs: Long,
    ): String? {
        val today = espnDay(nowMs)
        return cached
            .asSequence()
            .filter { it.state == GameState.LIVE && it.dateMs > 0L }
            .filter { game -> fresh.none { it.id == game.id } }
            .map { espnDay(it.dateMs) }
            .firstOrNull { it != today }
    }
}

/**
 * The networks airing an event.
 *
 * ESPN names them in more than one shape, and which shape a league uses is not
 * something the payload announces, so every shape is read in turn and the
 * names are de-duplicated in order:
 *
 *  - `broadcasts[].names[]`, on the event or on its first competition - which
 *    of the two depends on the league, and both have always been read.
 *  - `geoBroadcasts[].media.shortName` (then `.name`), the per-market listing
 *    several leagues ship INSTEAD of `broadcasts`. Reading only the first
 *    shape left `broadcastNames` empty for every game in such a league, which
 *    killed the network tier there entirely - the card read "Not in your
 *    playlist" while the payload named the network plainly (audit C7,
 *    2026-10-23).
 *  - a bare `broadcast` STRING on the event or competition, which the summary
 *    endpoint's header carries. Read only when it really is a string:
 *    `optString` stringifies anything else, and a stringified object is not a
 *    network name.
 */
private fun espnBroadcasts(event: JSONObject, competition: JSONObject?): List<String> =
    buildList {
        listOfNotNull(event, competition).forEach { owner ->
            owner.optJSONArray("broadcasts")?.let { array ->
                for (i in 0 until array.length()) {
                    val names = array.optJSONObject(i)?.optJSONArray("names") ?: continue
                    for (j in 0 until names.length()) {
                        names.optString(j, "").trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }
            owner.optJSONArray("geoBroadcasts")?.let { array ->
                for (i in 0 until array.length()) {
                    val media = array.optJSONObject(i)?.optJSONObject("media") ?: continue
                    listOf("shortName", "name").forEach { key ->
                        media.optString(key, "").trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }
            if (owner.opt("broadcast") is String) {
                owner.optString("broadcast", "").trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
    }.distinct()

internal fun parseTournamentEventsOrNull(
    json: String,
    leaguePath: String,
    /** The clock that says which of a weekend's sessions is the relevant one. */
    nowMs: Long = System.currentTimeMillis(),
): List<TournamentEvent>? {
    // Null on a body that is not a scoreboard at all - see parseScoreboardOrNull.
    val events = espnEventsArray(json) ?: return null
    val out = (0 until events.length()).mapNotNull { index ->
        events.optJSONObject(index)?.let { event -> espnEventToTournament(event, leaguePath, nowMs) }
    }
    if (events.length() > 0 && out.isEmpty()) return null
    return out
}

/** [parseTournamentEventsOrNull], answering an empty list for an unreadable body. */
internal fun parseTournamentEvents(
    json: String,
    leaguePath: String,
    nowMs: Long = System.currentTimeMillis(),
): List<TournamentEvent> = parseTournamentEventsOrNull(json, leaguePath, nowMs).orEmpty()

/** How long a session is assumed to run when its end time is missing. */
private const val SESSION_MS = 3L * 60L * 60_000L

/**
 * The competition a tournament card is about: the session on now, else the most
 * recent one that started, else the first still to come.
 *
 * A golf tournament has one competition, so this is a no-op there; a racing
 * weekend has one per session, and the race is not the first of them.
 */
private fun tournamentSession(competitions: JSONArray?, nowMs: Long): JSONObject? {
    if (competitions == null || competitions.length() == 0) return null
    val rows = (0 until competitions.length()).mapNotNull { index ->
        competitions.optJSONObject(index)
    }
    if (rows.size <= 1) return rows.firstOrNull()
    val dated = rows.map { row -> row to espnDateMs(row.optString("date", "")) }
    val airing = dated.firstOrNull { (row, start) ->
        val end = espnDateMs(row.optString("endDate", "")).takeIf { it > 0L }
            ?: (start + SESSION_MS)
        start > 0L && start <= nowMs && nowMs <= end
    }
    if (airing != null) return airing.first
    return dated
        .filter { it.second in 1..nowMs }
        .maxByOrNull { it.second }
        ?.first
        ?: dated.firstOrNull { it.second > nowMs }?.first
        ?: dated.first().first
}

/**
 * One tournament event, or null when the object is not one (no id).
 *
 * EVERY event in the body is read, not just the first. Golf and F1 publish one
 * event for the whole tournament, but the parser used to stop at `events[0]` -
 * so a feed that carries a weekend in several event objects (a tour stop that
 * publishes each day, a racing weekend that names practice and the race) could
 * only ever show whichever one ESPN happened to put first.
 */
private fun espnEventToTournament(
    event: JSONObject,
    leaguePath: String,
    nowMs: Long,
): TournamentEvent? {
    val id = event.optString("id", "").ifBlank { return null }
    // Which of the weekend's sessions this card is about.
    //
    // A racing weekend is ONE event with FIVE competitions - practice,
    // qualifying, the sprint, the race - and this used to read `[0]`, so the
    // Grand Prix card carried Friday practice's order as its leaderboard (audit
    // C3, 2026-10-23). The session that matters is the one on now, else the most
    // recent that started, else the next one due.
    val competition = tournamentSession(event.optJSONArray("competitions"), nowMs)
    val status = event.optJSONObject("status")?.optJSONObject("type")
    val statusDetail = status?.optString("shortDetail", "")
        ?.takeIf { it.isNotBlank() }
        ?: status?.optString("detail", "").orEmpty()
    return TournamentEvent(
        id = id,
        league = leaguePath,
        name = event.optString("name", "").ifBlank { event.optString("shortName", "") },
        dateMs = espnDateMs(event.optString("date", "")),
        // A tournament's end time is what stops ESPN's days-stale "in" from
        // showing a finished tournament as LIVE (see espnGameState), and its
        // status text is the same guard a league game gets (audit C4).
        state = espnGameState(
            state = status?.optString("state"),
            eventEndMs = espnEventEndMs(event, competition),
            completed = espnCompleted(status),
            feedDetail = statusDetail,
        ),
        statusDetail = statusDetail,
        leaders = espnLeaders(competition?.optJSONArray("competitors")),
        broadcastNames = espnBroadcasts(event, competition),
        // A race names its track on the event (`circuit`); a golf round or
        // a tennis tournament names a venue there instead.
        venue = espnVenue(
            event.optJSONObject("circuit"),
            event.optJSONObject("venue"),
            competition?.optJSONObject("venue")
        ),
        note = espnNote(competition?.optJSONArray("notes"), event.optJSONArray("notes")),
    )
}

/**
 * A leaderboard score as a number, where the feed's own string means one.
 *
 * Golf writes even par as "E", which does not parse - so it sorted as
 * `Double.MAX_VALUE` and an even-par golfer ranked behind every over-par one,
 * out of the top five entirely. Par is 0: better than +1 and worse than -1, the
 * only honest reading of the letter.
 */
private fun golfScoreOrNull(score: String): Double? =
    if (score.trim().equals("E", ignoreCase = true)) 0.0 else score.toDoubleOrNull()

/**
 * The top five of a tournament field.
 *
 * Golf reports a score relative to par as a string ("-8"); racing reports a
 * finishing/starting position. Both are handled by reading a numeric score when
 * one is present (lowest wins) and falling back to ESPN's own `order`, which is
 * the ordered field for either sport. When neither is available the ordering is
 * the feed's own, which is already best-first - and an unreadable shape yields
 * no leaderboard rather than a wrong one.
 */
private fun espnLeaders(competitors: JSONArray?): List<Leader> {
    if (competitors == null) return emptyList()
    val rows = (0 until competitors.length()).mapNotNull { i ->
        val row = competitors.optJSONObject(i) ?: return@mapNotNull null
        val name = row.optJSONObject("athlete")?.optString("displayName", "")
            ?.takeIf { it.isNotBlank() }
            ?: row.optJSONObject("team")?.optString("displayName", "")?.takeIf { it.isNotBlank() }
            ?: row.optString("displayName", "").takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        val score = row.optString("score", "").takeIf { it.isNotBlank() }
            ?: row.optJSONObject("status")?.optString("position", "")?.takeIf { it.isNotBlank() }
            ?: ""
        Leader(
            name = name,
            score = score,
            // Golfers, drivers and fighters carry a country flag and nothing
            // else, so it is the mark a leaderboard row can draw.
            flagUrl = row.optJSONObject("athlete")
                ?.optJSONObject("flag")?.optString("href", "")
                ?.takeIf { it.isNotBlank() },
        ) to (row.optInt("order", i) to golfScoreOrNull(score))
    }
    return rows
        .sortedWith(compareBy({ it.second.second ?: Double.MAX_VALUE }, { it.second.first }))
        .take(5)
        .map { it.first }
}

// ── The situation line ──────────────────────────────────────────────────
//
// Football's down and distance and baseball's inning and count ride the
// scoreboard the hub already has, so a live card can say what is happening
// without a second request. Everything here is `opt*`/null-safe: a league whose
// payload carries no situation (which is most of them) yields null, and the card
// draws no line at all rather than a placeholder.

/** The sports the hub reads differently, per the feed's league path. */
internal enum class EspnSport { FOOTBALL, BASKETBALL, BASEBALL, HOCKEY, SOCCER, OTHER }

/**
 * The sport behind a league path ("football/nfl").
 *
 * Unknown paths read as [EspnSport.OTHER] - "no situation, no stats table" -
 * which is exactly right for the individual sports (tennis, MMA) and is the
 * safe reading for a league added to the catalog later.
 */
internal fun espnSport(leaguePath: String): EspnSport = when {
    leaguePath.startsWith("football/") -> EspnSport.FOOTBALL
    leaguePath.startsWith("basketball/") -> EspnSport.BASKETBALL
    leaguePath.startsWith("baseball/") -> EspnSport.BASEBALL
    leaguePath.startsWith("hockey/") -> EspnSport.HOCKEY
    leaguePath.startsWith("soccer/") -> EspnSport.SOCCER
    else -> EspnSport.OTHER
}

/** "1st", "2nd", "11th" - a card that says "3 & 7" reads as a typo. */
internal fun espnOrdinal(number: Int): String {
    val lastTwo = number % 100
    val suffix = when {
        lastTwo in 11..13 -> "th"
        number % 10 == 1 -> "st"
        number % 10 == 2 -> "nd"
        number % 10 == 3 -> "rd"
        else -> "th"
    }
    return "$number$suffix"
}

/**
 * The situation line for a live game, or null when the feed carries none.
 *
 * Football: `competitions[0].situation` -> "3rd & 7 · Ball on NE 32". ESPN's
 * `yardLine` is the position the site itself prints - the ball's distance from
 * the goal line of the side WITHOUT the ball - so the line names that side,
 * which is the side the ball is on, and prints the number as sent.
 *
 * Baseball: `competitions[0].details` carries the inning and the count, and the
 * half comes from the feed's own status word ("Top 5th", "Bot 5th", "Mid
 * 5th"). Between halves there is no count to report, so the line is the break.
 *
 * Every other league, and every game that is not in play, has no situation at
 * all: a stale `situation` block on a game ESPN has just called is not shown.
 */
internal fun espnSituation(
    state: GameState,
    sport: EspnSport,
    competition: JSONObject?,
    statusDetail: String,
    /** ESPN's `status.period`: the inning for baseball, when `details` has none. */
    period: Int = 0,
): EspnSituation? {
    if (state != GameState.LIVE) return null
    return when (sport) {
        EspnSport.FOOTBALL -> espnFootballSituation(competition)
        // Baseball's half-inning and count say nothing about a ball being held,
        // so its situation is a line and no possession.
        EspnSport.BASEBALL -> espnBaseballSituation(competition, statusDetail, period)
            ?.let { EspnSituation(line = it) }
        else -> null
    }
}

/**
 * A live situation, in the two parts the UI actually asks two different
 * questions about: the sentence a card prints and the side the feed says has
 * the ball.
 *
 * Two parts rather than one string because the possession is not a sentence -
 * the sheet marks the possessing team's column with it - and because the id
 * has to survive the wording of [line]: the line names the side the ball is ON
 * (the defender's half), which is precisely not the side that has it.
 */
internal data class EspnSituation(
    /** "3rd & 7 · Ball on NE 32", or the bare "3rd & 7" when the side cannot be named. */
    val line: String,
    /**
     * ESPN's id of the side in possession, or null when the feed names none -
     * or names an id that is not a competitor of this game. Resolved by the
     * same lookup that words [line], so the marker and the sentence can never
     * name different sides.
     */
    val possessionTeamId: String? = null,
)

private fun espnFootballSituation(competition: JSONObject?): EspnSituation? {
    val situation = competition?.optJSONObject("situation") ?: return null
    val down = situation.optInt("down", 0)
    val distance = situation.optInt("distance", 0)
    val yardLine = situation.optInt("yardLine", 0)
    if (down <= 0 || distance <= 0 || yardLine <= 0) return null
    val possession = situation.optString("possession", "").trim()
    // The side the ball is on: the competitor the possessing team is NOT.
    // Only named once possession is resolved to a side of THIS game - a feed
    // that names a team id the competition does not carry (or none at all)
    // cannot say whose half of the field it is, and guessing one side would put
    // the wrong team's code on the card.
    val sides = espnCompetitorAbbreviations(competition)
    val possessedBy = sides.firstOrNull { (id, _) -> id.isNotEmpty() && id == possession }
    val defender = possessedBy?.let { (_, _) ->
        sides.firstOrNull { (id, _) -> id.isNotEmpty() && id != possession }?.second
    }
    val downAndDistance = "${espnOrdinal(down)} & $distance"
    return if (defender == null) {
        EspnSituation(line = downAndDistance)
    } else {
        EspnSituation(
            line = "$downAndDistance · Ball on $defender $yardLine",
            // The abbreviation words the line; the id is what the sheet marks.
            // Both come from this one resolution, so a card and its sheet can
            // never disagree about who has the ball.
            possessionTeamId = possessedBy?.first,
        )
    }
}

private fun espnBaseballSituation(
    competition: JSONObject?,
    statusDetail: String,
    period: Int,
): String? {
    val details = competition?.optJSONObject("details")
    // The inning is on `details` when the feed ships that block, and on
    // `status.period` when it does not - the shape the audit suspected (C6,
    // 2026-10-23). Reading only `details` meant MLB's situation line was
    // silently absent for every game whose feed keeps the inning on the status,
    // and silence reads the same as "no situation".
    val inning = details?.optInt("inning", 0)?.takeIf { it > 0 } ?: period
    if (inning <= 0) return null
    // Only the first word is inspected: a status like "Suspended" contains
    // "end" and would otherwise read as a mid-inning break.
    val halfWord = statusDetail.trim().substringBefore(' ').lowercase()
    val inningLabel = espnOrdinal(inning)
    if (halfWord.startsWith("mid") || halfWord.startsWith("end")) return "Mid $inningLabel"
    val half = when {
        halfWord.startsWith("bot") -> "Bot"
        halfWord.startsWith("top") -> "Top"
        else -> null
    }
    val outs = details?.optInt("outs", -1) ?: -1
    val count = if (outs < 0) "" else " · $outs ${if (outs == 1) "out" else "outs"}"
    return if (half == null) "$inningLabel$count" else "$half $inningLabel$count"
}

/** (team id, abbreviation) for each side of a competition, blanks dropped. */
private fun espnCompetitorAbbreviations(competition: JSONObject?): List<Pair<String, String>> =
    competition?.optJSONArray("competitors")?.let { competitors ->
        (0 until competitors.length()).mapNotNull { index ->
            val row = competitors.optJSONObject(index) ?: return@mapNotNull null
            val abbreviation = row.optJSONObject("team")?.optString("abbreviation", "").orEmpty()
                .ifBlank { row.optString("abbreviation", "") }
                .trim()
                .takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            row.optJSONObject("team")?.optString("id", "").orEmpty().trim() to abbreviation
        }
    }.orEmpty()

// ── The game summary ────────────────────────────────────────────────────

/** One stat row the sheet compares: what to print, and how to find it. */
internal data class EspnStatPick(
    /** What the row is labelled when ESPN sends no label of its own. */
    val label: String,
    /** ESPN's `name` for the stat, lowercased. */
    val names: Set<String>,
    /** ESPN's own `label`, lowercased - the fallback for a feed with no name. */
    val labels: Set<String> = emptySet(),
)

/**
 * When a summary may be fetched, and which of a league's stats the sheet shows.
 *
 * Pure and internal so both halves are unit tested without a network or a clock.
 * The fetch gate is the one that has to be stated exactly - a game in play costs
 * a request, a game that has ENDED costs one too, and an upcoming fixture never
 * does - and the stat sets are per league because ESPN's box score is: the NFL
 * has no rebound stat and the NHL has no passing yards, and asking for one would
 * print a dash or nothing.
 */
internal object EspnSummaryRules {

    /**
     * Whether opening a game in [state] may cost a summary request.
     *
     * A game in play, and a game that has FINISHED: the hub keeps yesterday's
     * slate on the board, so a viewer who just watched a game end has to be able
     * to open it and read the box score - a finished game's stats do not change,
     * which is the cheapest request the app makes, and the summary is cached
     * like any other (see `gameSummary`). UPCOMING is the one state that must
     * never cost a request: there are no plays and no team stats before a game
     * starts, so the sheet would pay a round trip to draw nothing.
     *
     * The hub's `openDetail` consults this rather than spelling the rule out
     * itself, so there is one place to change and one place to test.
     */
    fun shouldFetch(state: GameState): Boolean = state != GameState.UPCOMING

    /**
     * The comparison rows a league's summary is read into, in draw order.
     *
     * A short, readable set rather than everything ESPN sends: the sheet is a
     * glance, not a box score. A pick the feed does not carry for BOTH sides is
     * dropped, so a row is never a pair of dashes.
     */
    fun statPicks(sport: EspnSport): List<EspnStatPick> = when (sport) {
        EspnSport.FOOTBALL -> listOf(
            EspnStatPick("Total Yards", setOf("totalyards", "yards"), setOf("total yards")),
            EspnStatPick(
                "Passing",
                setOf("passingyards", "netpassingyards", "passyards"),
                setOf("passing", "passing yards", "pass yards")
            ),
            EspnStatPick(
                "Rushing",
                setOf("rushingyards", "rushyards"),
                setOf("rushing", "rushing yards", "rush yards")
            ),
            EspnStatPick("Turnovers", setOf("turnovers"), setOf("turnovers"))
        )

        EspnSport.BASKETBALL -> listOf(
            EspnStatPick(
                "FG%",
                setOf("fieldgoalpct", "fgpct", "fieldgoalpercentage"),
                setOf("fg%", "field goal %", "field goal pct")
            ),
            EspnStatPick(
                "3PT%",
                setOf(
                    "threepointfieldgoalpct",
                    "threepointpct",
                    "threepointpercentage"
                ),
                setOf("3pt%", "3-pt%", "3-pt %", "three point %", "three point pct")
            ),
            EspnStatPick(
                "Rebounds",
                setOf("totalrebounds", "rebounds", "reb"),
                setOf("rebounds", "total rebounds")
            ),
            EspnStatPick("Turnovers", setOf("turnovers"), setOf("turnovers"))
        )

        EspnSport.BASEBALL -> listOf(
            EspnStatPick("Hits", setOf("hits"), setOf("hits")),
            EspnStatPick("Errors", setOf("errors"), setOf("errors")),
            EspnStatPick("Left on Base", setOf("leftonbase", "lob"), setOf("left on base", "lob"))
        )

        EspnSport.HOCKEY -> listOf(
            EspnStatPick(
                "Shots",
                setOf("shots", "shotstotal", "shotsongoal", "sog"),
                setOf("shots", "shots on goal", "sog")
            ),
            EspnStatPick("Hits", setOf("hits"), setOf("hits")),
            EspnStatPick(
                "Penalty Minutes",
                setOf("penaltyminutes", "pim"),
                setOf("penalty minutes", "pim")
            )
        )

        EspnSport.SOCCER -> listOf(
            EspnStatPick(
                "Possession",
                setOf("possessionpct", "possession"),
                setOf("possession", "possession %")
            ),
            EspnStatPick(
                "Shots",
                setOf("totalshots", "shots", "shotstotal"),
                setOf("shots", "total shots")
            )
        )

        // The individual sports: no team box score exists to compare.
        EspnSport.OTHER -> emptyList()
    }
}

/**
 * ESPN's summary document into the hub's own shape.
 *
 * Every field is optional, in the feed and in here: `boxscore`, `winprobability`
 * and `plays` are each absent for some league, and a body that is not JSON at
 * all yields an EMPTY summary rather than an exception. A league ESPN covers
 * thinly therefore looks exactly like today's sheet instead of like an error -
 * which is the whole point of the null-safety here.
 */
internal fun parseGameSummary(json: String, leaguePath: String): EspnGameSummary {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return EspnGameSummary()
    val sport = espnSport(leaguePath)
    return EspnGameSummary(
        teamStats = espnTeamStatRows(root, sport),
        homeWinProbability = espnHomeWinProbability(root),
        lastPlay = espnLastPlay(root, sport),
    )
}

/**
 * The paired stat rows: (label, away, home), in the league's own order, with a
 * pick dropped unless BOTH sides carry it.
 */
private fun espnTeamStatRows(
    root: JSONObject,
    sport: EspnSport
): List<Triple<String, String, String>> {
    val picks = EspnSummaryRules.statPicks(sport)
    if (picks.isEmpty()) return emptyList()
    val teams = root.optJSONObject("boxscore")?.optJSONArray("teams") ?: return emptyList()
    var awayStats: JSONArray? = null
    var homeStats: JSONArray? = null
    for (i in 0 until teams.length()) {
        val row = teams.optJSONObject(i) ?: continue
        val stats = row.optJSONArray("statistics") ?: continue
        when (row.optString("homeAway", "").trim().lowercase()) {
            "away" -> awayStats = stats
            "home" -> homeStats = stats
        }
    }
    val away = awayStats ?: return emptyList()
    val home = homeStats ?: return emptyList()
    return picks.mapNotNull { pick ->
        val awayRow = espnStatPick(away, pick) ?: return@mapNotNull null
        val homeRow = espnStatPick(home, pick) ?: return@mapNotNull null
        Triple(awayRow.first, awayRow.second, homeRow.second)
    }
}

/** (display label, value) for one pick on one side, or null when it has none. */
private fun espnStatPick(stats: JSONArray, pick: EspnStatPick): Pair<String, String>? {
    for (i in 0 until stats.length()) {
        val stat = stats.optJSONObject(i) ?: continue
        val name = stat.optString("name", "").trim().lowercase()
        val label = stat.optString("label", "").trim()
        val matched = name.isNotEmpty() && name in pick.names ||
            label.isNotEmpty() && label.lowercase() in pick.labels
        if (!matched) continue
        val value = stat.optString("displayValue", "").takeIf { it.isNotBlank() }
            ?: stat.optString("value", "").takeIf { it.isNotBlank() }
            ?: return null
        return (if (label.isNotEmpty()) label else pick.label) to value
    }
    return null
}

/**
 * The home side's win chance, 0..100, from the last entry of `winprobability`.
 *
 * ESPN sends a fraction (0.68) on some feeds and a percentage on others, so a
 * value at or below 1 is read as a fraction. Absent for most leagues (and for
 * an upcoming game), which reads as null and drops the bar.
 */
private fun espnHomeWinProbability(root: JSONObject): Int? {
    val list = root.optJSONArray("winprobability") ?: return null
    val last = (list.length() - 1).takeIf { it >= 0 }?.let { list.optJSONObject(it) } ?: return null
    val raw = last.optDouble("homeWinPercentage", Double.NaN)
    if (raw.isNaN()) return null
    val percent = if (raw <= 1.0) raw * 100.0 else raw
    return percent.roundToInt().coerceIn(0, 100)
}

/**
 * The most recent play's text.
 *
 * Football keeps its plays under `drives.current.plays`; every other league the
 * hub reads that has play-by-play publishes a flat `plays` array. Both are read
 * last-first, the first non-blank `text` wins, and a document with neither (or
 * with plays that carry no text) yields null.
 */
private fun espnLastPlay(root: JSONObject, sport: EspnSport): String? {
    val current = root.optJSONObject("drives")?.optJSONObject("current")
    val lists = if (sport == EspnSport.FOOTBALL) {
        listOfNotNull(current?.optJSONArray("plays"), root.optJSONArray("plays"))
    } else {
        listOfNotNull(root.optJSONArray("plays"), current?.optJSONArray("plays"))
    }
    lists.forEach { plays ->
        for (i in plays.length() - 1 downTo 0) {
            val text = plays.optJSONObject(i)?.optString("text", "")?.trim().orEmpty()
            if (text.isNotEmpty()) return text
        }
    }
    return null
}
