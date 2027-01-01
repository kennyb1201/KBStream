package com.kennyb1201.kbstream.ui.sports

import android.app.Application
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.iptv.EpgOutcomeMemo
import com.kennyb1201.kbstream.data.iptv.EpgTermLookup
import com.kennyb1201.kbstream.data.iptv.GuideImportProgress
import com.kennyb1201.kbstream.data.iptv.GuideImportStamp
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvRepository
import com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter
import com.kennyb1201.kbstream.data.iptv.playlistUrlsOf
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.notifications.SportsReminderStore
import com.kennyb1201.kbstream.data.sports.EspnGameSummary
import com.kennyb1201.kbstream.data.sports.EspnSportsRepository
import com.kennyb1201.kbstream.data.sports.EspnSummaryRules
import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.MatcherProgram
import com.kennyb1201.kbstream.data.sports.SportsChannelMatcher
import com.kennyb1201.kbstream.data.sports.SportsChannelMemory
import com.kennyb1201.kbstream.data.sports.SportsTier1Ledger
import com.kennyb1201.kbstream.data.sports.SportsTier1Trace
import com.kennyb1201.kbstream.data.sports.TIER1_GATE_GUIDE_INDEX
import com.kennyb1201.kbstream.data.sports.TIER1_UNASKED_CEILING
import com.kennyb1201.kbstream.data.sports.TIER1_UNASKED_TERMS
import com.kennyb1201.kbstream.data.sports.Tier1Drop
import com.kennyb1201.kbstream.data.sports.SportsFavoriteKeys
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsKind
import com.kennyb1201.kbstream.data.sports.SportsLeague
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.SportsMatchSeed
import com.kennyb1201.kbstream.data.sports.SportsPrewarm
import com.kennyb1201.kbstream.data.sports.SportsTeam
import com.kennyb1201.kbstream.data.sports.SportsWarmBundle
import com.kennyb1201.kbstream.data.sports.SportsWarmKey
import com.kennyb1201.kbstream.data.sports.buildSportsGuideIndex
import com.kennyb1201.kbstream.data.sports.sportsEpgUrls
import com.kennyb1201.kbstream.data.sports.sportsProfileIdentity
import com.kennyb1201.kbstream.data.sports.sportsWarmKey
import com.kennyb1201.kbstream.data.sports.StandingGroup
import com.kennyb1201.kbstream.data.sports.TeamVariants
import com.kennyb1201.kbstream.data.sports.TheSportsDbClient
import com.kennyb1201.kbstream.data.sports.TournamentEvent
import com.kennyb1201.kbstream.data.sports.involvesFavorite
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.work.SportsNotificationWorker
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.kennyb1201.kbstream.data.reporting.PollerRegistry
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Everything one league tab holds.
 *
 * A league that is enabled but has nothing on today is NOT a failure - in
 * July the NHL is simply between seasons - so emptiness and [failed] are
 * separate facts, and the screen says "No games today" or "Couldn't reach
 * ESPN" accordingly.
 */
@Immutable
data class LeagueSection(
    val league: SportsLeague,
    val games: List<SportsGame> = emptyList(),
    val tournaments: List<TournamentEvent> = emptyList(),
    val failed: Boolean = false,
    /**
     * A SECONDARY window behind this list failed, so the cards are real but short
     * - the viewer's own day, the carry-over day or college football's FCS half
     * did not answer.
     *
     * Deliberately not [failed]: the primary list answered, so the tab stays
     * usable and says so in a quiet line instead of taking itself away with
     * "Couldn't reach ESPN". A secondary failure on an empty slate stays an
     * empty slate with the note - it must never promote to the error state
     * (audit findings 7, 2026-12-01).
     */
    val partialFailed: Boolean = false,
)

/**
 * The quiet line a short slate draws, one string for both surfaces so the TV
 * pane and the phone say the same words about the same fault.
 *
 * "Retrying" is literal: the secondary window is retried on the next beat, and
 * the note clears itself the moment every window answers (see
 * `lastWindowFetchFailed`).
 */
internal const val PARTIAL_SLATE_NOTE = "Some games may be missing \u2014 retrying shortly"

/**
 * One team's season, as the team sheet draws it (Sports M2's second half).
 *
 * [loading] and [failed] are separate from emptiness for the reason every other
 * surface in the hub keeps them apart: an offseason team and an unreadable feed
 * are different answers, and only one of them is worth a retry.
 */
@Immutable
data class TeamScheduleState(
    val team: SportsTeam,
    val games: List<SportsGame> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)
// The split for drawing is NOT a property here on purpose: SportsTeamScheduleRules
// is internal to this module, and a public state class exposing its Groups type
// would make the rule's shape public API. The screens ask the rule directly -
// same module, one call, and the decision stays where the tests pin it.

/**
 * Which body the hub shows for the league that is selected: its schedule, or
 * its standings table.
 */
enum class LeagueView { GAMES, STANDINGS }

/**
 * Whether the hub has a lineup to match games against.
 *
 * The distinction the hub could not make before, and the reason a hub with an
 * unread playlist looked EXACTLY like a hub whose playlist carries none of
 * today's games: both answered "not in your playlist" on every card. [MISSING]
 * is the hub's own state, not the game's, and the screen says so in those words.
 */
enum class LineupStatus {
    /** Nothing read yet - the first lineup read is still in flight. */
    LOADING,

    /** A lineup was read: a card that matched nothing genuinely is not carried. */
    READY,

    /** No playlist is configured, or the cached one is empty and unreadable. */
    MISSING,
}

/**
 * The sports hub's state holder: ESPN scoreboards in, playlist channels out.
 *
 * The interesting part is the middle - the bridge from "the Lakers are on
 * ESPN" to the channel in the viewer's own M3U that is carrying it - and that
 * work is delegated to [SportsChannelMatcher], which is pure and unit tested.
 * This class only supplies it with facts: the leagues the profile enabled, the
 * scoreboards for those leagues, the playlist's channels, and the EPG rows
 * near each game.
 */
@HiltViewModel
class SportsHubViewModel @Inject constructor(
    app: Application,
    private val sportsPrewarm: SportsPrewarm,
) : AndroidViewModel(app) {

    private val iptv = IptvRepository.shared(app)
    private val espn = EspnSportsRepository.shared()

    /**
     * The second sports source (spec 2026-11-13): the leagues ESPN does not
     * carry, their fixtures and tables, and badges where ESPN has none.
     *
     * Deliberately beside [espn] and not instead of it: live scores stay ESPN's,
     * and this client is never asked on the 30-second beat - a fixture list is
     * cached until midnight and a table for six hours, so its rate-limit budget
     * (30/minute on the shared free key) is spent once, not per tick.
     */
    private val theSportsDb = TheSportsDbClient.shared()

    /** TheSportsDB key for this read: the viewer's own, else the published test key. */
    private fun theSportsDbKey(): String = TheSportsDbClient.keyFor(getApplication())

    /**
     * The per-matchup guide lookup: the FTS index first, and the `LIKE` scan
     * only when the index answered nothing, at most
     * [EpgTermLookup.MAX_LIKE_FALLBACKS] times a pass.
     *
     * The second stage is the fix for a MISSING feed rather than a wrong one
     * (Kenny, 2026-10-29): the guide carried Jets @ Lightning with both teams in
     * the title, and the hub listed three other feeds for the game - so the row
     * either never came back from the index or was dropped after it. An index
     * that answers nothing is not evidence the guide has nothing, and this is
     * the one branch a scan can close. Both stages are `runCatchingCancellable`:
     * a lookup is an optimisation over the tiers below it and may never fail the
     * pass.
     */
    private val epgMemo = EpgOutcomeMemo()

    private val tier1Lookup = EpgTermLookup(
        indexed = { terms, limit ->
            runCatchingCancellable {
                iptv.searchProgramsByTitleTerms(terms, limit)
            }.getOrDefault(emptyList())
        },
        like = { terms, limit ->
            runCatchingCancellable {
                iptv.searchProgramsByTitleTermsLike(terms, limit)
            }.getOrDefault(emptyList())
        },
        memo = epgMemo,
        guideKey = { epgGuideStampKey() },
        deadlineMs = EPG_STAGE_DEADLINE_MS,
    )

    // Var, not val: the prefs FILE is per-profile (see [onProfileSwitched]).
    private var prefs: SharedPreferences = Prefs.file(app, ProfileStorage.prefsName(app, GuideFilesPrefs))

    private val _enabledLeagues = MutableStateFlow(AppPreferences.getSportsEnabledLeagues(app))
    val enabledLeagues: StateFlow<Set<String>> = _enabledLeagues.asStateFlow()

    /**
     * The viewer's own league order, as a run of league paths. Empty means
     * catalog order; see [moveLeague].
     */
    private val _leagueOrder = MutableStateFlow(AppPreferences.getSportsLeagueOrder(app))
    val leagueOrder: StateFlow<List<String>> = _leagueOrder.asStateFlow()

    private val _selectedLeaguePath = MutableStateFlow<String?>(null)
    val selectedLeaguePath: StateFlow<String?> = _selectedLeaguePath.asStateFlow()

    private val _sections = MutableStateFlow<List<LeagueSection>>(emptyList())
    val sections: StateFlow<List<LeagueSection>> = _sections.asStateFlow()

    /**
     * Which day the hub is showing: [SportsDayRules.YESTERDAY], TODAY or
     * TOMORROW (spec audit 2026-11-18, Sports M2).
     *
     * The hub had no notion of a day at all - ESPN's default window was "today"
     * and the two carry-over windows only served to keep TODAY correct for a
     * west-coast evening - so "is the game tomorrow?" had no answer anywhere in
     * the app. The state is an OFFSET rather than a date because the chips are
     * three fixed days: tomorrow must still be tomorrow when the app is left
     * open past midnight, which a stored `LocalDate` would silently turn into
     * today.
     */
    private val _selectedDay = MutableStateFlow(SportsDayRules.TODAY)
    val selectedDay: StateFlow<Int> = _selectedDay.asStateFlow()

    /**
     * The team sheet's season, or null when no team sheet is open (Sports M2's
     * second half).
     *
     * A null state is the sheet being CLOSED, which is why it is not the same as
     * an empty season: a closed sheet must not be redrawn by a late read, and the
     * opening check below compares the team key rather than the state's presence.
     */
    private val _teamSchedule = MutableStateFlow<TeamScheduleState?>(null)
    val teamSchedule: StateFlow<TeamScheduleState?> = _teamSchedule.asStateFlow()

    /** The one read the open team sheet owns; a second open cancels the first. */
    private var teamScheduleJob: Job? = null

    /**
     * The team keys the FAVORITES tab follows, as
     * [SportsTeam.favoriteKey] strings.
     */
    private val _favoriteTeamKeys = MutableStateFlow(
        AppPreferences.getSportsFavoriteTeams(app)
    )
    val favoriteTeamKeys: StateFlow<Set<String>> = _favoriteTeamKeys.asStateFlow()

    /**
     * The FAVORITES tab's own section: every game in the enabled leagues that
     * one of the viewer's teams is playing.
     *
     * Built from the sections the hub already fetched rather than from a fetch
     * of its own: [refresh] loads every enabled league up front, so this tab
     * costs a filter rather than a round trip, and a game it shows is a game
     * whose channel has already been resolved.
     *
     * Tournaments are deliberately absent. A golf field or a Grand Prix grid is
     * a list of people, not two teams, so there is nothing in it to follow.
     */
    val favoritesSection: StateFlow<LeagueSection> =
        combine(_sections, _favoriteTeamKeys) { sections, keys ->
            val followedLeagues = keys.mapNotNullTo(HashSet()) { key ->
                key.takeIf { it.contains(':') }?.substringBefore(':')
            }
            val ownFailed = sections.any { section ->
                section.failed && (
                    section.league.path in followedLeagues ||
                        section.games.any { it.involvesFavorite(keys) }
                    )
            }
            LeagueSection(
                league = SportsLeagues.FAVORITES,
                games = if (keys.isEmpty()) {
                    emptyList()
                } else {
                    sections.flatMap { it.games }.filter { it.involvesFavorite(keys) }
                },
                failed = ownFailed,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = LeagueSection(SportsLeagues.FAVORITES)
        )

    /**
     * Batch F1: the LIVE tab, aggregating live games across enabled leagues,
     * favorites-first then the viewer's league order.
     */
    val liveSection: StateFlow<LeagueSection> =
        combine(_sections, _favoriteTeamKeys, _leagueOrder) { sections, keys, order ->
            SportsLiveTabRules.liveSection(
                sections = sections,
                favoriteKeys = keys,
                leagueOrder = SportsLeagues.ordered(order).map { it.path },
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = LeagueSection(SportsLeagues.LIVE)
        )

    /**
     * Which body the hub is showing for the selected league.
     *
     * A toggle within the league rather than a top-level STANDINGS tab (the
     * spec allows either - one pattern only): the standings are a property of
     * the league already selected, and a tab row that mixed leagues with a view
     * would make "which league am I reading?" a question the row cannot answer.
     * A league the feed has no table for never offers the toggle at all.
     */
    private val _view = MutableStateFlow(LeagueView.GAMES)
    val view: StateFlow<LeagueView> = _view.asStateFlow()

    /** Standings by league path; absent until the league's table is fetched. */
    private val _standings = MutableStateFlow<Map<String, List<StandingGroup>>>(emptyMap())
    val standings: StateFlow<Map<String, List<StandingGroup>>> = _standings.asStateFlow()

    private val _standingsLoading = MutableStateFlow<Set<String>>(emptySet())
    val standingsLoading: StateFlow<Set<String>> = _standingsLoading.asStateFlow()

    private val _standingsFailed = MutableStateFlow<Set<String>>(emptySet())
    val standingsFailed: StateFlow<Set<String>> = _standingsFailed.asStateFlow()

    /**
     * Whether the table in front of the viewer is read as conferences or as
     * divisions (NFL, NBA, MLB, NHL only - see [SportsLeague.hasDivisions]).
     *
     * A league change puts it back to [StandingsSplit.CONFERENCE]: a new tab is
     * a new table, and its conference document is the one every league has.
     */
    private val _standingsSplit = MutableStateFlow(StandingsSplit.CONFERENCE)
    val standingsSplit: StateFlow<StandingsSplit> = _standingsSplit.asStateFlow()

    /**
     * The DIVISION table by league path, held apart from [standings] because
     * the two are different ESPN documents: a division read must never be drawn
     * as the conference table, or the other way around. Fetched on first use
     * only, and cached by the repository for six hours like the other one.
     */
    private val _divisionStandings = MutableStateFlow<Map<String, List<StandingGroup>>>(emptyMap())
    val divisionStandings: StateFlow<Map<String, List<StandingGroup>>> =
        _divisionStandings.asStateFlow()

    private val _divisionStandingsLoading = MutableStateFlow<Set<String>>(emptySet())
    val divisionStandingsLoading: StateFlow<Set<String>> =
        _divisionStandingsLoading.asStateFlow()

    private val _divisionStandingsFailed = MutableStateFlow<Set<String>>(emptySet())
    val divisionStandingsFailed: StateFlow<Set<String>> =
        _divisionStandingsFailed.asStateFlow()

    /**
     * Whether followed teams get a "game starts soon" reminder.
     *
     * Default ON, because following a team is itself the opt-in - and the round
     * is only ever armed while at least one team is followed, so this costs
     * nothing to a viewer who never used the hub.
     */
    private val _gameReminders = MutableStateFlow(AppPreferences.getSportsGameReminders(app))
    val gameReminders: StateFlow<Boolean> = _gameReminders.asStateFlow()

    /** Writes the reminder toggle and re-arms (or cancels) the periodic round. */
    fun setGameReminders(enabled: Boolean) {
        if (_editingLocked.value) return
        AppPreferences.setSportsGameReminders(getApplication(), enabled)
        _gameReminders.value = enabled
        SportsNotificationWorker.syncScheduleForPrefs(getApplication())
    }

    /**
     * The games the viewer asked to be reminded about individually (audit:
     * sports F3).
     *
     * The global toggle above is keyed on followed teams, which left a one-off
     * game between two teams nobody follows with no way to ask for a heads-up
     * at all - the sheet's only reminder control was the hub-wide switch. This
     * is the per-game half: the sheet's own row, stored per profile beside the
     * announced record (see [SportsReminderStore.loadRequested]).
     */
    private val _gameReminderRequests = MutableStateFlow(
        SportsReminderStore.loadRequested(
            SportsReminderStore.prefsFor(app)
        ).keys.toSet()
    )
    val gameReminderRequests: StateFlow<Set<String>> = _gameReminderRequests.asStateFlow()

    /**
     * Adds or removes one game's own reminder and re-arms the round.
     *
     * Re-arming matters even when turning one OFF: the schedule exists while
     * the toggle is on and SOMETHING is worth reminding about, so removing the
     * last request (with nobody followed) is what cancels it.
     */
    fun toggleGameReminder(game: SportsGame) {
        toggleReminder(game.id, game.league, game.dateMs)
    }

    /** Batch F3: the tournament twin of [toggleGameReminder]. */
    fun toggleTournamentReminder(event: TournamentEvent) {
        toggleReminder(event.id, event.league, event.dateMs)
    }

    private fun toggleReminder(id: String, league: String, dateMs: Long) {
        if (_editingLocked.value) return
        val app = getApplication<android.app.Application>()
        // Master off or league disabled would silently void the request.
        if (!AppPreferences.getSportsGameReminders(app)) return
        if (league !in AppPreferences.getSportsEnabledLeagues(app)) return
        val prefs = SportsReminderStore.prefsFor(app)
        val wanted = id !in _gameReminderRequests.value
        SportsReminderStore.setRequested(prefs, id, dateMs, wanted)
        _gameReminderRequests.value = SportsReminderStore.loadRequested(prefs).keys.toSet()
        SportsNotificationWorker.syncScheduleForPrefs(app)
        if (wanted) {
            // A game already inside the window still needs the round to run
            // once; the periodic request may be up to half an hour away, and a
            // viewer who asks for a game ten minutes out should not miss it
            // because the tick just went by.
            SportsNotificationWorker.enqueueImmediate(app)
        }
    }

    /** Batch F3: cancels one armed reminder from the reminder list. */
    fun cancelGameReminder(id: String) {
        if (_editingLocked.value) return
        val app = getApplication<android.app.Application>()
        val prefs = SportsReminderStore.prefsFor(app)
        SportsReminderStore.setRequested(prefs, id, 0L, false)
        _gameReminderRequests.value = SportsReminderStore.loadRequested(prefs).keys.toSet()
        SportsNotificationWorker.syncScheduleForPrefs(app)
    }

    /**
     * The open detail sheet's game summary - team stats, win probability, the
     * last play - or null when there is none to draw.
     *
     * Null is the ordinary state, not a failure: an UPCOMING game never fetches
     * one, a league ESPN does not summarise has nothing to parse, and a request
     * that fails leaves the sheet exactly as it is today. The sheet therefore
     * needs no error state and no spinner - it draws the stats section when this
     * is non-empty and skips it otherwise.
     */
    private val _detailSummary = MutableStateFlow<EspnGameSummary?>(null)
    val detailSummary: StateFlow<EspnGameSummary?> = _detailSummary.asStateFlow()

    /**
     * The sheet's own game: the league path and event id its summary is read
     * by, or null when no sheet is open.
     *
     * Held apart from [_detailSummary] because the refresh needs to know WHICH
     * game the sheet is showing even while the summary it has is stale - and
     * because clearing this is what stops the tick re-reading a summary for a
     * sheet the viewer has closed.
     */
    private var detailRequest: Pair<String, String>? = null

    private var detailJob: Job? = null

    /**
     * The detail sheet opened on [game]: the summary is fetched LAZILY, here
     * and nowhere else, and only for a game whose stats exist - in play or
     * finished, never upcoming (see [EspnSummaryRules.shouldFetch]). A finished
     * game is the common case the hub has to answer: the board keeps a slate
     * that has just ended, and "let me look at that game's numbers" is the
     * reason a viewer opens one at all.
     *
     * Cards never call this - a card tap raises the sheet, and the sheet is what
     * asks - so scrolling a board of twenty games costs no summary requests at
     * all. A previous summary is dropped first, so the sheet never draws the
     * last game's stats under this game's header while the new ones are on the
     * way.
     */
    fun openDetail(game: SportsGame) {
        // The EVENT, not the fixture id: a fight card's fourteen bouts are one
        // event, and one summary answers all of them (see SportsGame.eventId).
        detailRequest = game.league to game.eventId
        detailJob?.cancel()
        _detailSummary.value = null
        // A live game in an unpolled league must arm the tick now that its
        // sheet is open, rather than waiting for the next refresh.
        syncLivePoll()
        if (!EspnSummaryRules.shouldFetch(game.state)) return
        detailJob = viewModelScope.launch { loadDetailSummary(force = true) }
    }

    /** The sheet closed: nothing left for the live tick to keep fresh. */
    fun closeDetail() {
        detailRequest = null
        detailJob?.cancel()
        detailJob = null
        _detailSummary.value = null
    }

    private suspend fun loadDetailSummary(force: Boolean = false) {
        val (leaguePath, eventId) = detailRequest ?: return
        // A TheSportsDB league has no ESPN path to summarise and no free summary
        // of its own, so the sheet draws the card it already has rather than
        // spending a request that can only come back 400 (spec 2026-11-13 F2).
        if (SportsLeagues.byPath(leaguePath)?.isTheSportsDb == true) return
        // And the SAME rule as the beat above (spec 2026-11-18, Guide/Sports F1):
        // this rides refreshDetailSummary, which the beat calls, and gameSummary
        // parses the summary JSON on its caller - so fetching on IO and parsing
        // back on Main was the other half of the per-beat parse cost.
        _detailSummary.value = withContext(Dispatchers.IO) {
            espn.gameSummary(leaguePath, eventId, force = force)
        }
    }

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /**
     * The feeds carrying each game/event, keyed by ESPN event id, strongest
     * first.
     *
     * An id ABSENT from the map is the honest "not in your playlist" the cards
     * show; the app never substitutes a guess, because a wrong game playing on
     * a wrong channel is worse than nothing playing at all. The head of a list
     * is the one-tap feed a card has always played; the rest are the backups a
     * provider's second feed gives the viewer when the first one is dark.
     */
    private val _matches = MutableStateFlow<Map<String, List<IptvChannel>>>(emptyMap())
    val matches: StateFlow<Map<String, List<IptvChannel>>> = _matches.asStateFlow()

    /**
     * Whether [resolveMatches] has finished its current pass.
     *
     * The whole reason this exists: matching reads the paged lineup, builds a
     * guide index over five figures of channels and runs an EPG query, which on
     * a large provider is 40-60 seconds. For all of that time every card's
     * channel line used to read "Not in your playlist" - indistinguishable from
     * a genuine no-match, and how a slow hub gets read as a broken one. While
     * this is false the cards say they are still looking; only when it flips true
     * may they claim a game is not carried.
     *
     * Set false at the top of every [resolveMatches] (so a `refresh()` or the
     * live tick that re-runs matching starts looking again) and true on every way
     * out of it, including the early returns.
     */
    private val _matchingDone = MutableStateFlow(false)
    val matchingDone: StateFlow<Boolean> = _matchingDone.asStateFlow()
    // Batch D3: priority cards phase 1 left empty. They publish as provisional
    // answers (honest not-in-playlist/lineup state) instead of "Finding channel...".
    private val _provisionalCardIds = MutableStateFlow<Set<String>>(emptySet())
    val provisionalCardIds: StateFlow<Set<String>> = _provisionalCardIds.asStateFlow()

    private var refreshJob: Job? = null

    /**
     * The 30-second live tick, owned here rather than in the composition.
     *
     * While the tab in front of the viewer has at least one game in play, this
     * re-fetches JUST that tab's league(s) every 30 seconds; when nothing is in
     * play - a finished slate, or a league the poll was never for - there is no
     * job at all, so a hub left open on NFL does not ask ESPN a question a
     * minute about the NHL.
     *
     * NOT tied to the hub's own lifetime, which is what this comment used to
     * claim: the hub's ViewModel is obtained with a bare `viewModel()` inside
     * MainActivity's Screen.Sports branch, so it is ACTIVITY-scoped and
     * [onCleared] fires only when the whole activity dies - while the player is
     * a Screen in the same activity and merely disposes the hub's composable.
     * ESPN was therefore re-polled every 30 seconds behind a film, with
     * [refreshDetailSummary] and [resolveMatches] churn along with it. The
     * screen stops it on the way out and re-arms it on the way back in (see
     * [pauseLivePoll] / [resumeLivePoll]).
     */
    private var livePollJob: Job? = null

    /**
     * Whether the screen in front of the viewer is the hub. Set while the
     * player (or anything else) has taken the screen, so a [syncLivePoll] the
     * section's own state would otherwise re-arm cannot start a loop behind it.
     */
    private var pollPaused = false

    /**
     * Where the hub's card grid was left (see [rememberHubScroll]).
     *
     * Held here rather than in the screen because the screen does not survive
     * the player: `Screen.Player` is a route in the same activity, so opening a
     * game disposes the composable and a rememberLazyGridState inside it came
     * back at the top. The ViewModel outlives that, exactly as it does for the
     * tab and the loaded sections.
     */
    var hubScrollIndex: Int = 0
        private set
    var hubScrollOffset: Int = 0
        private set

    /**
     * Whether the hub currently has a lineup to match against. See
     * [LineupStatus]: this is what stops an unread playlist from being reported
     * as twenty games the viewer's playlist does not carry.
     */
    private val _lineupStatus = MutableStateFlow(LineupStatus.LOADING)
    val lineupStatus: StateFlow<LineupStatus> = _lineupStatus.asStateFlow()

    /** The merged lineup, read once per hub visit (a paged 10k-row DB read). */
    private var playlistChannels: List<IptvChannel>? = null

    /**
     * The lineup read itself, started as early as the ViewModel exists.
     *
     * Stage 1 of matching is the one stage that cannot be made cheaper: it is a
     * paged read of every channel in every configured playlist, and on a large
     * provider it is the bulk of the 40-60s pass. The only win available is to
     * START it earlier - in parallel with the ESPN scoreboard fetch the screen
     * would otherwise wait for before touching the playlist at all - so [init]
     * launches it and every later pass awaits this one job instead of reading
     * the same rows again. Cancelled and dropped by [retryLineup], which is what
     * makes the NO LINEUP notice's retry a real re-read - and what stops the
     * replaced read from publishing its stale result (see [lineupGeneration]).
     */
    private var channelsJob: Deferred<List<IptvChannel>>? = null

    /**
     * Which lineup read is the newest, bumped whenever one starts.
     *
     * See [readPlaylistChannels], which writes its result straight into
     * [playlistChannels], and [retryLineup], which REPLACES an in-flight read
     * rather than awaiting it. Cancelling the old read covers the ordinary case,
     * but a coroutine already past its last suspension point cannot be stopped: it
     * would then finish AFTER the fresh read and put the pre-retry lineup back in
     * the field - the exact channels the viewer hit retry to be rid of. So every
     * read carries the generation it was started in, and only the newest one is
     * allowed to publish.
     *
     * Volatile, and incremented only on the caller's thread: matching passes run
     * on the main dispatcher, while the guarded read happens on `Dispatchers.IO`,
     * so the write has to be visible across threads. The increment itself never
     * races - every bump is a call to [startLineupRead] from the main thread.
     */
    @Volatile
    private var lineupGeneration = 0

    /**
     * The guide index built for [playlistChannels] against the guide sources it
     * was built from, kept for the ViewModel's lifetime.
     *
     * Rebuilding it on every live tick was pure cost: one query per channel per
     * guide source, over five figures of channels, repeated every 30 seconds for
     * the tab that is in play. Held alongside the cached lineup and dropped with
     * it when the lineup is re-read.
     *
     * The lineup alone is NOT its identity - see [guideIndexSourceKey]: this hub
     * is activity-scoped, so Playlist Setup can edit Extra EPG and the Free TV
     * migration can add lines while it lives on.
     */
    private var guideIndexCache: Map<String, IptvChannel>? = null

    /**
     * The playlist's normalized names and its id map, cached beside the guide
     * index (spec 2026-12-22, Batch A). Rebuilt only when the lineup
     * generation, the active profile/kids identity, or the exact visible id
     * list changes; dropped everywhere [guideIndexCache] is dropped.
     */
    private var channelIndexCache: SportsChannelMatcher.ChannelIndex? = null
    private var channelIndexCacheById: Map<String, IptvChannel>? = null
    private var channelIndexCacheLineupGeneration = -1
    private var channelIndexCacheProfileIdentity: String? = null
    private var channelIndexCacheVisibleIds: List<String>? = null

    /** Whether this VM adopted the app-scoped prewarm on its first pass. */
    private var prewarmedAdopted = false

    /** Generation guarding incremental section publishes against superseded refreshes. */
    @Volatile
    private var refreshGeneration = 0

    /** Refresh-scoped facts read by incremental fetch callbacks. */
    private var refreshBaseSections: List<LeagueSection> = emptyList()
    private var refreshStartedAtElapsed = 0L
    private var refreshFirstSectionRecorded = false
    private var partialSeedAllowed = false

    /** The one partial/summary pass launched before every league has landed. */
    private var subsetMatchJob: Job? = null
    private var subsetPassStarted = false

    /** One deferred pass after an EPG deadline so late answers reconcile. */
    private var lateReconcileJob: Job? = null

    /** Batch C3: ready-set key of the last subset pass, so new landings re-trigger. */
    private var lastSubsetReadyKey: String? = null

    /** Batch C4: one partial-seed paint per refresh generation. */
    private var partialSeedPaintedGeneration = -1
    private var partialSeedJob: Job? = null

    /** Batch C1: badge fills running off the match path, one per league. */
    private val badgeFillInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** True while a full refresh still has leagues in flight (Favorites waits). */
    private val _sectionsPending = MutableStateFlow(false)
    val sectionsPending: StateFlow<Boolean> = _sectionsPending.asStateFlow()

    /** Batch E6: a refresh over existing cards is running. */
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** Batch E6: the last refresh failed over cached cards, so they are stale. */
    private val _refreshFailedOverData = MutableStateFlow(false)
    val refreshFailedOverData: StateFlow<Boolean> = _refreshFailedOverData.asStateFlow()

    /** Incremented on a profile switch so screen-local sheet/search state resets. */
    private val _profileRevision = MutableStateFlow(0)
    val profileRevision: StateFlow<Int> = _profileRevision.asStateFlow()

    /** True on a kids profile: league/favorite/reminder editing is locked. */
    private val _editingLocked = MutableStateFlow(
        ProfileManager.activeProfile.value?.kidsMaxAge != null
    )
    val editingLocked: StateFlow<Boolean> = _editingLocked.asStateFlow()

    /**
     * The guide-source set [guideIndexCache] was built against.
     *
     * The index is a playlist-channel -> guide-row mapping, so a source that
     * joins the set after the first build is invisible to every pass that
     * reuses it: a game carried only on that source's channels keeps reading
     * "Not in your playlist" however many live ticks run. That is the residual
     * of the guide-arrival fix (2026-10-27) - [observeGuideImports] bumps the
     * generation and re-matches, but the mapping it re-matches against was
     * still the one built before the new source existed. Compared as the whole
     * set, so a renamed or reordered source costs a rebuild while a re-read of
     * the same set does not, and dropped wherever the lineup is (see
     * [retryLineup], [onProfileSwitched], [observeGuideImports]).
     */
    private var guideIndexSourceKey: String? = null

    /** Batch B2: key of a cached empty guide-index build (guide stamp + lineup). */
    private var guideIndexEmptyKey: String? = null

    /**
     * The card ids the last completed match pass ran against, and the lineup it
     * ran with. See [resolveMatches]' skip: a beat that moved only a score leaves
     * both unchanged, so the EPG stage is not repeated and the cards never blink
     * back to "Finding channel…".
     */
    private var lastMatchKey: String? = null
    private var lastMatchLineupGeneration = -1

    /**
     * Bumped every time a guide import finishes (see [observeGuideImports]).
     *
     * The match pass has always been keyed on the CARDS and the LINEUP, and
     * nothing in the hub observed the guide - so a pass that ran while the EPG
     * was still importing locked every guide-dependent game into "Not in your
     * playlist" for the life of the slate. Field shape (2026-10-23): open the
     * hub during the 12-hour refresh or a first launch's import and a game the
     * guide lists seconds later never appears, through any number of live ticks;
     * only a correction, a lineup retry, a profile switch or a restart escaped
     * it. This is the missing term in the key.
     */
    private var guideGeneration = 0
    private var lastMatchGuideGeneration = -1

    /**
     * Which cards a pass is about, as one comparable string: each card's id AND
     * the networks airing it.
     *
     * Ids, because the EPG searches are per card and a game appearing or leaving
     * the slate has to be looked up. Broadcast names, because they are a channel
     * LOOKUP INPUT and not a display string - the matcher reads them in tier 2
     * ([SportsChannelMatcher]), in the broadcast-agreement grouping and in the
     * fill-in - so a game whose network is announced late (TBD on the Monday,
     * ESPN on the Saturday) or flexed to another network has a different answer
     * and must be asked again. Without that term the key was unchanged, the skip
     * fired, and the card kept its stale "not in your playlist" or its old
     * channel through every live tick (audit finding 10, 2026-12-01).
     *
     * What stays OUT, deliberately: scores and game states. The cards read those
     * from the sections themselves, so re-running 200 EPG queries because a score
     * moved would blink every card for nothing.
     *
     * The names are sorted, because the feed's ORDER is not a lookup input: an
     * order-only flip must not pay for a pass. An unnamed game ([], or the
     * placeholder the feed writes) joins to an empty string, so the key changes
     * exactly when the tier-2 answer can.
     */
    private fun matchKeyOf(
        games: List<SportsGame>,
        events: List<TournamentEvent>
    ): String = buildString {
        games.forEach {
            append(it.id).append(':')
            append(it.broadcastNames.sorted().joinToString("|")).append(',')
        }
        append('#')
        events.forEach {
            append(it.id).append(':')
            append(it.broadcastNames.sorted().joinToString("|")).append(',')
        }
    }

    init {
        // Batch B3: entering the hub also starts (or joins) the local warm, so
        // a quick Sports tap shares the Guide entry's in-flight build.
        sportsPrewarm.warmInBackground()
        // Adopt the app-scoped local warm bundle on an exact identity match
        // before starting any read. A mismatch is a miss and today's path runs.
        adoptPrewarm()
        joinPrewarmLate()
        // The lineup read goes out NOW, alongside the refresh below rather than
        // behind it: the two are independent (a playlist cache and an ESPN
        // scoreboard), and serializing them added the lineup's whole read to the
        // time before the first card could be matched. See [channelsJob].
        prewarmLineup()
        restorePlace()
        refresh()
        observeProfileSwitches()
        observeSportsPrefs()
        observeGuideImports()
    }

    /**
     * Adopts a prewarmed local bundle only when every identity term matches.
     * No matches, pools or sections are ever warmed (Batch E).
     */
    private fun adoptPrewarm() {
        val app = getApplication<Application>()
        val key = sportsWarmKey(app) ?: return
        val bundle = sportsPrewarm.take(key) ?: return
        adoptWarmBundle(bundle, key)
    }

    private fun adoptWarmBundle(bundle: SportsWarmBundle, key: SportsWarmKey) {
        playlistChannels = bundle.channels
        guideIndexCache = bundle.guideIndex.takeIf { it.isNotEmpty() }
        guideIndexSourceKey = if (guideIndexCache != null) key.epgUrls.joinToString("\n") else null
        channelIndexCache = bundle.channelIndex
        channelIndexCacheById = bundle.channelById
        channelIndexCacheLineupGeneration = lineupGeneration
        channelIndexCacheProfileIdentity = bundle.key.profileIdentity
        channelIndexCacheVisibleIds = bundle.visibleChannels.map { it.id }
        prewarmedAdopted = true
    }

    /** Batch B3: adopts an in-flight warm when it lands after the hub opened. */
    private fun joinPrewarmLate() {
        val app = getApplication<Application>()
        val key = sportsWarmKey(app) ?: return
        viewModelScope.launch {
            val bundle = sportsPrewarm.awaitBundle(key) ?: return@launch
            if (key != sportsWarmKey(getApplication())) return@launch
            if (!adoptLateWarmBundle(bundle, key)) return@launch
            lastMatchKey = null
            lastMatchLineupGeneration = -1
            lastMatchGuideGeneration = -1
            val sections = _sections.value
            if (sections.isNotEmpty()) resolveMatches(sections)
        }
    }

    private fun adoptLateWarmBundle(bundle: SportsWarmBundle, key: SportsWarmKey): Boolean {
        if (playlistChannels != null) {
            if (guideIndexCache == null && bundle.guideIndex.isNotEmpty()) {
                guideIndexCache = bundle.guideIndex
                guideIndexSourceKey = key.epgUrls.joinToString("\n")
                guideIndexEmptyKey = null
                return true
            }
            return false
        }
        adoptWarmBundle(bundle, key)
        return true
    }

    /**
     * Watches the guide import, and re-matches when a pass finishes.
     *
     * A guide that arrives after the hub's first match pass is exactly the case
     * the skip could not see: the cards are unchanged and so is the lineup, so
     * the EPG lookups were never asked again and a game the new guide carries
     * stayed "Not in your playlist". The generation above is what breaks that
     * skip, and the pass is kicked here so the fix does not wait for a poll the
     * tab may not be earning (a slate with nothing live has no tick at all).
     *
     * Both terminal shapes count: a viewer's pass closes with an outcome
     * published (see GuideImportProgress.finish), while a background pass -
     * the 12-hour refresh - closes by clearing the line, so the transition back
     * to null is a completion too. Skipped while the hub is behind the player:
     * the resume's own refresh carries the new generation and re-matches then.
     */
    private fun observeGuideImports() {
        viewModelScope.launch {
            var passWasOpen = GuideImportProgress.state.value != null
            GuideImportProgress.state.collect { state ->
                val open = state != null && state.outcome == null
                val finished = passWasOpen && !open
                passWasOpen = open
                if (!finished) return@collect
                guideGeneration++
                // The mapping, and why an import is when it can change: a
                // channel resolves to its guide row by asking the imported
                // guide, so a channel that resolved to nothing while the guide
                // was still importing resolves now. Dropped BEFORE the "is the
                // hub in front of the viewer" test below, so a pass resumed
                // after the player rebuilds it too.
                guideIndexCache = null
                guideIndexSourceKey = null
                guideIndexEmptyKey = null
                dropChannelCaches()
                SportsMatchSeed.clear(getApplication())
                sportsPrewarm.evict()
                if (pollPaused || _sections.value.isEmpty()) return@collect
                // Through refresh() rather than a bare resolveMatches pass: it
                // owns the job, so any pass already in flight is cancelled
                // instead of racing this one, and it re-reads the slate before
                // matching (which the guide change may have moved anyway).
                refresh()
            }
        }
    }

    /**
     * Re-snapshots every profile-scoped fact when the active profile changes.
     *
     * The hub is activity-scoped (a plain `viewModel()` on the Sports route), so
     * it outlives a trip to Home and a profile switch - and everything it reads
     * at construction is per-profile: the enabled leagues, the follower's team
     * keys, the reminder toggle, the guide prefs file the playlist URLs live in,
     * and the lineup itself. Without this the next profile inherited the
     * previous one's hub: an adult's followed teams and enabled leagues showing
     * on a kid's screen is the same privacy class as the profile-switch leak
     * HomeViewModel already answers. Same shape as that fix - skip the initial
     * emission (init just loaded against this profile) and skip a re-emission of
     * the SAME id, which is a profile EDIT, not a switch.
     */
    private fun observeProfileSwitches() {
        viewModelScope.launch {
            var first = true
            var lastProfileId: String? = null
            var lastIdentity: String? = null
            ProfileManager.activeProfile.collect { profile ->
                val id = profile?.id
                val identity = sportsProfileIdentity(
                    id,
                    profile?.kidsMaxAge,
                    profile?.kidsLockLiveTv == true,
                )
                if (first) {
                    first = false
                    lastProfileId = id
                    lastIdentity = identity
                    _editingLocked.value = profile?.kidsMaxAge != null
                    return@collect
                }
                if (id != lastProfileId) {
                    lastProfileId = id
                    lastIdentity = identity
                    Log.d("SPORTS_VM", "profile switched -> ${id ?: "legacy"}")
                    onProfileSwitched()
                    return@collect
                }
                if (identity != lastIdentity) {
                    lastIdentity = identity
                    onKidsIdentityChanged(profile?.kidsMaxAge != null)
                }
            }
        }
    }

    /**
     * Watches synced and local sports preferences. A change synced from another
     * device is applied to the open hub without process death.
     */
    private fun observeSportsPrefs() {
        viewModelScope.launch {
            var first = true
            PrefsPayloadApplier.revision.collect {
                if (first) {
                    first = false
                    return@collect
                }
                val app = getApplication<Application>()
                val enabled = AppPreferences.getSportsEnabledLeagues(app)
                val order = AppPreferences.getSportsLeagueOrder(app)
                val favorites = AppPreferences.getSportsFavoriteTeams(app)
                val reminders = AppPreferences.getSportsGameReminders(app)
                val requests = SportsReminderStore.loadRequested(SportsReminderStore.prefsFor(app)).keys.toSet()
                val leaguesChanged = enabled != _enabledLeagues.value || order != _leagueOrder.value
                _enabledLeagues.value = enabled
                _leagueOrder.value = order
                _favoriteTeamKeys.value = favorites
                _gameReminders.value = reminders
                _gameReminderRequests.value = requests
                SportsNotificationWorker.syncScheduleForPrefs(app)
                val storedPlace = AppPreferences.getSportsPlaceLeague(app)
                val storedDay = AppPreferences.getSportsPlaceDay(app)
                val storedView = AppPreferences.getSportsPlaceView(app)
                val placeChanged = storedPlace != _selectedLeaguePath.value.orEmpty() ||
                    storedDay != _selectedDay.value ||
                    storedView != _view.value.name
                var dayChanged = false
                if (placeChanged) {
                    val beforeDay = _selectedDay.value
                    restorePlace()
                    dayChanged = beforeDay != _selectedDay.value
                }
                if (leaguesChanged) {
                    val valid = _selectedLeaguePath.value
                    if (valid != null && valid != SportsLeagues.FAVORITES_PATH &&
                        leagues.none { it.path == valid }
                    ) {
                        _selectedLeaguePath.value = null
                    }
                    refresh()
                } else if (dayChanged) {
                    refresh()
                } else {
                    if (placeChanged) ensureStandings()
                    syncLivePoll()
                }
            }
        }
    }

    /**
     * A same-profile edit to kids mode (the kids-lock toggle) changes the
     * visible channel set immediately, and re-gates the match state.
     */
    private fun onKidsIdentityChanged(locked: Boolean) {
        _editingLocked.value = locked
        _profileRevision.value++
        subsetMatchJob?.cancel()
        subsetMatchJob = null
        subsetPassStarted = false
        lastSubsetReadyKey = null
        SportsMatchSeed.clear(getApplication())
        sportsPrewarm.evict()
        guideIndexCache = null
        guideIndexSourceKey = null
        guideIndexEmptyKey = null
        dropChannelCaches()
        prewarmedAdopted = false
        lastMatchKey = null
        lastMatchLineupGeneration = -1
        lastMatchGuideGeneration = -1
        _matches.value = emptyMap()
        _matchingDone.value = false
        val sections = _sections.value
        if (sections.isNotEmpty()) {
            viewModelScope.launch { resolveMatches(sections) }
        }
    }

    /** The re-snapshot itself; see [observeProfileSwitches]. */
    private fun onProfileSwitched() {
        val app = getApplication<Application>()
        prefs = Prefs.file(app, ProfileStorage.prefsName(app, GuideFilesPrefs))
        // Everything the previous profile had read or matched goes with it,
        // including the unfinished lineup read (which would otherwise publish
        // the old profile's channels - see [lineupGeneration]).
        channelsJob?.cancel()
        channelsJob = null
        playlistChannels = null
        guideIndexCache = null
        guideIndexSourceKey = null
        guideIndexEmptyKey = null
        dropChannelCaches()
        sportsPrewarm.evict()
        subsetMatchJob?.cancel()
        subsetMatchJob = null
        subsetPassStarted = false
        lastSubsetReadyKey = null
        _matches.value = emptyMap()
        _matchingDone.value = false
        prewarmedAdopted = false
        _enabledLeagues.value = AppPreferences.getSportsEnabledLeagues(app)
        _leagueOrder.value = AppPreferences.getSportsLeagueOrder(app)
        _favoriteTeamKeys.value = AppPreferences.getSportsFavoriteTeams(app)
        _gameReminders.value = AppPreferences.getSportsGameReminders(app)
        // Per profile, like the favourites and the announced record they sit
        // beside: whose hub it is decides whose requests these are.
        _gameReminderRequests.value = SportsReminderStore.loadRequested(
            SportsReminderStore.prefsFor(app)
        ).keys.toSet()
        restorePlace()
        _standings.value = emptyMap()
        _standingsLoading.value = emptySet()
        _standingsFailed.value = emptySet()
        _standingsSplit.value = StandingsSplit.CONFERENCE
        _divisionStandings.value = emptyMap()
        _divisionStandingsLoading.value = emptySet()
        _divisionStandingsFailed.value = emptySet()
        // Complete reset: nothing from the outgoing profile may survive into the
        // incoming profile's fetch, sheet, scroll, search or match state.
        _editingLocked.value = ProfileManager.activeProfile.value?.kidsMaxAge != null
        _profileRevision.value++
        _sections.value = emptyList()
        refreshBaseSections = emptyList()
        lastMatchKey = null
        lastMatchLineupGeneration = -1
        lastMatchGuideGeneration = -1
        detailRequest = null
        detailJob?.cancel()
        detailJob = null
        _detailSummary.value = null
        teamScheduleJob?.cancel()
        teamScheduleJob = null
        _teamSchedule.value = null
        _isLoading.value = true
        _sectionsPending.value = false
        forgetHubScroll()
        // No return to answer for: this hub is being rebuilt, not resumed.
        pollPaused = false
        livePollJob?.cancel()
        livePollJob = null
        prewarmLineup()
        refresh()
    }

    // ── The leagues the profile turned on ────────────────────────────

    /**
     * The enabled leagues, in the viewer's own order - the order the tabs are
     * drawn in and the order [refresh] fetches them in.
     */
    val leagues: List<SportsLeague>
        get() = SportsLeagues.enabled(_enabledLeagues.value, _leagueOrder.value)

    /**
     * Selects a league tab.
     *
     * Also re-aims the live tick, because the poll belongs to the tab in front
     * of the viewer: switching leagues cancels the previous league's loop and
     * starts one only when the newly selected league has something in play. A
     * league with no table forgoes the STANDINGS view, since its toggle is not
     * drawn.
     */
    fun selectLeague(path: String) {
        _selectedLeaguePath.value = path
        if (SportsLeagues.byPath(path)?.hasStandings != true) _view.value = LeagueView.GAMES
        // The split belongs to the league it was picked for: the next tab opens
        // on its conference table rather than on a division document it may not
        // even publish.
        _standingsSplit.value = StandingsSplit.CONFERENCE
        savePlace()
        if (_view.value == LeagueView.STANDINGS) ensureStandings()
        syncLivePoll()
    }

    /**
     * Shows [offset]'s slate, the day chips' press (spec audit 2026-11-18,
     * Sports M2).
     *
     * The previous day's cards are DROPPED rather than kept while the new read
     * is in flight: they would be the wrong day, under a chip that says so. The
     * hub shows its loading state instead, which is the same state a first open
     * shows, and the read itself is cached per day in the repository so coming
     * back to a day already visited is instant.
     *
     * Standing down the live tick is part of the switch, not incidental: a past
     * or future slate cannot have a game in play, so a tick left armed for it
     * would re-read a frozen list every 30 seconds for a score that cannot move
     * (see [syncLivePoll]).
     */
    fun setDay(offset: Int) {
        val next = SportsDayRules.clamp(offset)
        if (next == _selectedDay.value) return
        _selectedDay.value = next
        savePlace()
        refreshGeneration++
        subsetMatchJob?.cancel()
        subsetMatchJob = null
        _sectionsPending.value = false
        livePollJob?.cancel()
        livePollJob = null
        // Favorites is derived from the sections, so it empties with them.
        _sections.value = emptyList()
        _matches.value = emptyMap()
        // The lineup-match skip is keyed on the slate; a new day means a new
        // pass, or the cards would draw today's channel answers under tomorrow's
        // games.
        lastMatchKey = null
        forgetHubScroll()
        refresh()
    }

    /**
     * Stops the live tick while the hub is not the screen in front of the
     * viewer - the player route disposes the hub's composable while this
     * activity-scoped ViewModel (and its scope) stays alive, so [onCleared] is
     * not the moment the tick ends. Called from the screen's dispose.
     *
     * Nothing but the tick stops: the loaded sections, the selection and the
     * match results all stay, which is what makes a player return cheap.
     */
    fun pauseLivePoll() {
        pollPaused = true
        livePollJob?.cancel()
        livePollJob = null
        PollerRegistry.stop(POLLER)
    }

    /**
     * Comes back to the hub after it was left: re-reads the whole slate, then
     * lets [refresh] re-aim the tick from what came back.
     *
     * Re-aiming the tick alone was not enough, and the reason is the copy in
     * hand: a game fetched as UPCOMING that kicked off and finished while the
     * player was up is never LIVE in the held sections, so the favourite rule
     * could not pick its league to poll and the card kept the pre-game status
     * indefinitely (reported 2026-10-15: a Rays game watched to the end, and the
     * favourites tab still saying it had not started). A game that was LIVE and
     * is now FINAL had the mirror problem, and the held scores were up to a beat
     * old everywhere else.
     *
     * So the return trip pays for the thing the viewer is actually asking for -
     * a hub that is true the moment it is on screen - and [refresh] is the right
     * vehicle for it: it reads every enabled league in one pass, keeps the cards
     * on screen while it does (a populated hub shows no spinner and no flash),
     * and finishes by re-arming the tick from the fresh sections. `returning` is
     * what keeps the FIRST composition from paying for it twice: nothing has
     * paused the hub then, so the load the ViewModel's own init started is the
     * one the viewer waits for.
     */
    fun resumeLivePoll() {
        // Read before clearing: the paused flag is exactly "this hub was left".
        val returning = pollPaused
        pollPaused = false
        if (returning) refresh(force = true) else syncLivePoll()
    }

    /**
     * Remembers where the hub's grid was left, so the player's Back lands on
     * the slate the viewer was reading rather than its top. Written from the
     * screen's dispose, which is exactly when the composition - and the state
     * inside it - is about to go.
     */
    fun rememberHubScroll(index: Int, offset: Int) {
        hubScrollIndex = index
        hubScrollOffset = offset
    }

    /**
     * Forgets the remembered place. A tab is a slate of its own and one list
     * state is shared by all of them, so a switch must not inherit the league's
     * before it - "NFL to NHL inherits NFL's scroll offset" was the report.
     */
    fun forgetHubScroll() {
        hubScrollIndex = 0
        hubScrollOffset = 0
    }

    /**
     * Shows the standings body for the selected league.
     *
     * Fetches on first use only, so flipping between a league's games and its
     * table does not refetch the (heavy) standings document - and a fetch
     * failure leaves the last table up rather than blanking it.
     */
    fun setView(view: LeagueView) {
        if (view == LeagueView.STANDINGS && !selectedLeagueHasStandings()) return
        _view.value = view
        savePlace()
        if (view == LeagueView.STANDINGS) ensureStandings()
    }

    /** Batch F4: saves the current hub place for this profile (synced). */
    private fun savePlace() {
        AppPreferences.setSportsPlace(
            getApplication(),
            _selectedLeaguePath.value.orEmpty(),
            _view.value.name,
            _selectedDay.value,
        )
    }

    /**
     * Batch F4: restores the profile's hub place. A day saved before today's
     * local midnight expires to Today; a tab that no longer exists falls back
     * to null so the screen picks Favorites/first enabled as usual.
     */
    private fun restorePlace() {
        val app = getApplication<Application>()
        val today = java.time.LocalDate.now().toString()
        val stamp = AppPreferences.getSportsPlaceDayStamp(app)
        _selectedDay.value = if (stamp == today) {
            SportsDayRules.clamp(AppPreferences.getSportsPlaceDay(app))
        } else {
            SportsDayRules.TODAY
        }
        val path = AppPreferences.getSportsPlaceLeague(app)
        _selectedLeaguePath.value = path.takeIf {
            it == SportsLeagues.FAVORITES_PATH ||
                it == SportsLeagues.LIVE_PATH ||
                it in _enabledLeagues.value
        }
        val restoredView = AppPreferences.getSportsPlaceView(app)
        _view.value = if (restoredView == LeagueView.STANDINGS.name &&
            selectedLeagueHasStandings()
        ) {
            LeagueView.STANDINGS
        } else {
            LeagueView.GAMES
        }
    }

    private fun selectedLeagueHasStandings(): Boolean =
        _selectedLeaguePath.value?.let(SportsLeagues::byPath)?.hasStandings == true

    /**
     * Reads the table as conferences or as divisions - the switch above it.
     *
     * The division document is fetched on the first press only (the repository
     * keeps it for six hours), so flipping back and forth costs nothing after
     * that, and a league that publishes no divisions refuses the switch.
     */
    fun setStandingsSplit(split: StandingsSplit) {
        if (split == StandingsSplit.DIVISION && !selectedLeagueHasDivisions()) return
        _standingsSplit.value = split
        if (split == StandingsSplit.DIVISION) ensureDivisionStandings()
    }

    private fun selectedLeagueHasDivisions(): Boolean =
        _selectedLeaguePath.value?.let(SportsLeagues::byPath)?.hasDivisions == true

    /**
     * Re-reads the lineup and re-matches every card - the NO LINEUP notice's
     * action.
     *
     * A full [refresh] rather than a lineup-only path: the cache read is not
     * held when it comes back empty, so this genuinely asks the playlist again,
     * and a hub with a lineup that arrived after the first read (the guide
     * loading it in the background, a profile switch) starts matching on the
     * same pass. Deliberately NOT an automatic playlist download: the hub reads
     * the guide's cache, and a silent multi-megabyte fetch behind a screen the
     * viewer opened to read scores is not this button's business.
     */
    fun retryLineup() {
        playlistChannels = null
        guideIndexCache = null
        guideIndexSourceKey = null
        guideIndexEmptyKey = null
        dropChannelCaches()
        SportsMatchSeed.clear(getApplication())
        sportsPrewarm.evict()
        prewarmedAdopted = false
        subsetMatchJob?.cancel()
        subsetMatchJob = null
        // The in-flight (or finished) prewarm read is dropped with the cache it
        // filled, so the refresh below genuinely asks the playlist again rather
        // than awaiting the same empty answer. It is re-started here rather than
        // left to the matching pass so the retry is already in flight by the
        // time the sections land.
        //
        // CANCELLED before it is dropped: an orphaned read keeps running on
        // Dispatchers.IO and writes its stale result into [playlistChannels] when
        // it finishes (see [readPlaylistChannels]), which on a large provider is
        // the pre-retry lineup arriving after the fresh one - the retry would
        // look like it worked while showing the channels the viewer was trying to
        // get rid of. A not-yet-stoppable completion is caught by the generation
        // guard on the write instead.
        channelsJob?.cancel()
        channelsJob = null
        prewarmLineup()
        refresh()
    }

    /**
     * Drops the selected league's held table and asks for it again - the
     * standings error state's retry. A failed fetch is never cached by the
     * repository, so the refetch is a real network attempt.
     */
    fun retryStandings() {
        val path = _selectedLeaguePath.value ?: return
        _standings.value = _standings.value - path
        _standingsFailed.value = _standingsFailed.value - path
        ensureStandings()
    }

    /**
     * Drops the held DIVISION table and asks for it again - the retry on the
     * division view's error state. Its own path, for the same reason the
     * conference retry has one: a failed read is never cached, so this is a real
     * network attempt.
     */
    fun retryDivisionStandings() {
        val path = _selectedLeaguePath.value ?: return
        _divisionStandings.value = _divisionStandings.value - path
        _divisionStandingsFailed.value = _divisionStandingsFailed.value - path
        ensureDivisionStandings()
    }

    /**
     * Fetches the selected league's standings unless they are already held or
     * in flight. Deliberately separate from [refresh]: standings never drive
     * game-card logic, so they are fetched on their own and never on the
     * scoreboard's clock.
     */
    private fun ensureStandings(force: Boolean = false) {
        val path = _selectedLeaguePath.value ?: return
        if (!selectedLeagueHasStandings()) return
        ensureStandingsFor(path, force)
    }

    /** One league's conference table, for the selected tab and a forced refresh alike. */
    private fun ensureStandingsFor(path: String, force: Boolean = false) {
        if (SportsLeagues.byPath(path)?.hasStandings != true) return
        if (path in _standingsLoading.value) return
        if (!force && _standings.value.containsKey(path)) return
        _standingsLoading.value = _standingsLoading.value + path
        viewModelScope.launch {
            // The repository already holds a 6-hour cache; this is a network hop
            // only when that cache is cold. A `tsdb:` league reads its table from
            // TheSportsDB instead, on the same six-hour cadence (spec F4).
            val tsdbLeague = SportsLeagues.byPath(path)?.takeIf { it.isTheSportsDb }
            val groups = withContext(Dispatchers.IO) {
                if (tsdbLeague != null) {
                    theSportsDb.standings(theSportsDbKey(), tsdbLeague, force = force)
                } else {
                    espn.standings(path, force = force)
                }
            }
            // Best record first, whichever order ESPN sent: the NBA's document
            // arrives worst-first and the NFL's does not (see
            // SportsStandingsOrder). Sorted here, once, so the TV table and the
            // phone table are the same table.
            val table = SportsStandingsOrder.sortedGroups(
                groups = groups,
                pointsTable = SportsLeagues.byPath(path)?.pointsTable == true
            )
            _standings.value = _standings.value + (path to table)
            // Which source's failure flag: an empty table cannot say why it is
            // empty, and the retry state must describe the source that answered.
            val tsdbId = tsdbLeague?.theSportsDbId.orEmpty()
            val failed = if (tsdbLeague != null) {
                groups.isEmpty() &&
                    tsdbId.isNotEmpty() &&
                    theSportsDb.lastStandingsFetchFailed(tsdbId)
            } else {
                groups.isEmpty() && espn.lastStandingsFetchFailed(path)
            }
            _standingsFailed.value = if (failed) {
                _standingsFailed.value + path
            } else {
                _standingsFailed.value - path
            }
            _standingsLoading.value = _standingsLoading.value - path
        }
    }

    /**
     * Fetches the selected league's DIVISION table unless it is already held or
     * in flight - the conference fetch's twin, and separate from it for the same
     * reason: they are two documents, each cached on its own six-hour path.
     *
     * A `tsdb:` league never asks: no division table exists there, and
     * [SportsLeague.hasDivisions] is false for those leagues anyway.
     */
    private fun ensureDivisionStandings(force: Boolean = false) {
        val path = _selectedLeaguePath.value ?: return
        if (!selectedLeagueHasDivisions()) return
        ensureDivisionStandingsFor(path, force)
    }

    /** One league's division table, for the split's league and a forced refresh alike. */
    private fun ensureDivisionStandingsFor(path: String, force: Boolean = false) {
        if (SportsLeagues.byPath(path)?.hasDivisions != true) return
        if (path in _divisionStandingsLoading.value) return
        if (!force && _divisionStandings.value.containsKey(path)) return
        _divisionStandingsLoading.value = _divisionStandingsLoading.value + path
        viewModelScope.launch {
            val groups = withContext(Dispatchers.IO) {
                espn.standings(path, divisions = true, force = force)
            }
            // Ranked by the same rule as the conference table, so a division
            // reads best-record-first like every other table (and by points for
            // the NHL).
            val table = SportsStandingsOrder.sortedGroups(
                groups = groups,
                pointsTable = SportsLeagues.byPath(path)?.pointsTable == true
            )
            // The division document names no conference, so the league's own
            // conference table lends it one per division: without that, eight
            // divisions read as eight conferences - eight chips and one long
            // column in place of two (see SportsStandingsLayout.withConferences).
            // Read from the held table, which the switch's own screen has already
            // fetched; a conference read that failed leaves the divisions as the
            // feed sent them.
            val divisions = SportsStandingsLayout.withConferences(
                divisions = table,
                conferences = _standings.value[path].orEmpty()
            )
            _divisionStandings.value = _divisionStandings.value + (path to divisions)
            val failed = groups.isEmpty() && espn.lastStandingsFetchFailed(path, divisions = true)
            _divisionStandingsFailed.value = if (failed) {
                _divisionStandingsFailed.value + path
            } else {
                _divisionStandingsFailed.value - path
            }
            _divisionStandingsLoading.value = _divisionStandingsLoading.value - path
        }
    }

    /**
     * Turns a league on or off and refetches.
     *
     * Persisted per profile, so a profile with a small playlist can keep the
     * hub to the leagues it actually has channels for.
     */
    /**
     * Follows or unfollows one team, and keeps the tab in step.
     *
     * The screen hands back the set the store returned rather than re-reading
     * it: a toggle is a delta against whatever was there, and two quick presses
     * on different teams must not both start from the same snapshot.
     */
    fun setTeamFavorite(team: SportsTeam, favorite: Boolean) {
        if (_editingLocked.value) return
        _favoriteTeamKeys.value = AppPreferences.setSportsTeamFavorite(
            getApplication(),
            team.favoriteKey,
            favorite
        )
        // Following a team IS the reminder opt-in, and unfollowing the last team
        // is what cancels the schedule - so the round is re-armed on every
        // toggle rather than only from the panel's own switch.
        SportsNotificationWorker.syncScheduleForPrefs(getApplication())
        // And the live tick is re-aimed: the Favorites tab polls the followed
        // teams' leagues, so following a team whose game is already in play
        // used to arm nothing (stale score until a tab switch), and
        // unfollowing the last live team left the 30 s loop fetching it.
        syncLivePoll()
    }

    /** Batch F2: unfollow by favorite key (favorites manager, including disabled leagues). */
    fun setFavoriteKey(key: String, favorite: Boolean) {
        if (_editingLocked.value) return
        _favoriteTeamKeys.value = AppPreferences.setSportsTeamFavorite(
            getApplication(),
            key,
            favorite
        )
        SportsNotificationWorker.syncScheduleForPrefs(getApplication())
        syncLivePoll()
    }

    /**
     * Opens [team]'s season: the read behind the team sheet (Sports M2's second
     * half).
     *
     * The hub had no team-centric view at all - the Favorites tab is a copy of the
     * current slate, so a followed team's next fixture existed nowhere in the app.
     * The season is read once per open, from the same ESPN feed the cards come
     * from, and it is NOT fed through the channel matcher: matching is the
     * expensive half of a refresh (a full slate is 40-60s) and a season is a
     * hundred cards the viewer is browsing, not a slate they are about to play.
     * A game tapped in the sheet opens the ordinary game sheet, which resolves its
     * channel from the map the hub already filled for the games on the slate.
     */
    fun openTeamSchedule(team: SportsTeam) {
        val leaguePath = team.league?.trim().orEmpty()
        val teamId = team.id?.trim().orEmpty()
        if (leaguePath.isEmpty() || teamId.isEmpty()) return
        teamScheduleJob?.cancel()
        // The team as tapped, so the sheet has its colours, crest and name before
        // the first byte of the season arrives.
        _teamSchedule.value = TeamScheduleState(team = team, loading = true)
        val isTsdb = leaguePath.startsWith(SportsLeagues.THESPORTSDB_PATH_PREFIX)
        teamScheduleJob = viewModelScope.launch {
            val games = runCatchingCancellable {
                if (isTsdb) {
                    theSportsDb.teamSchedule(theSportsDbKey(), teamId)
                } else {
                    espn.teamSchedule(leaguePath, teamId)
                }
            }.getOrDefault(emptyList())
            // A second team opened, or the sheet was closed, while this read was
            // in flight: its answer belongs to a sheet that no longer exists.
            if (_teamSchedule.value?.team?.favoriteKey != team.favoriteKey) return@launch
            val failed = games.isEmpty() && if (isTsdb) {
                theSportsDb.lastTeamScheduleFailed(teamId, theSportsDbKey())
            } else {
                espn.lastTeamScheduleFailed(leaguePath, teamId)
            }
            _teamSchedule.value = TeamScheduleState(
                team = team,
                games = games,
                loading = false,
                // An empty season is a real answer (the offseason); a FAILED read
                // is the only thing the sheet draws as an error.
                failed = failed,
            )
        }
    }

    /** Closes the team sheet, dropping its read so a late answer cannot reopen it. */
    fun closeTeamSchedule() {
        teamScheduleJob?.cancel()
        teamScheduleJob = null
        _teamSchedule.value = null
    }

    /**
     * Re-reads the open team's season - the failed sheet's RETRY.
     *
     * A second [openTeamSchedule] call, deliberately not a new path: it cancels
     * the finished job, re-seeds the sheet with the same team (so the header
     * keeps its colours, crest and name while the read runs) and arms a fresh
     * request that the stale-answer guard already covers.
     *
     * It is a REAL request, with no cache to bust: the repository never stores a
     * failed attempt - its `teamSchedule` keeps the previous season, or nothing,
     * and remembers the failure on its own (league, team) key - so the TTL window
     * cannot hand this back the same empty answer.
     *
     * No-ops when no sheet is open (nothing to retry), and while a read is in
     * flight: a second press must not restart the read the sheet is waiting on.
     */
    fun retryTeamSchedule() {
        val state = _teamSchedule.value ?: return
        if (state.loading) return
        openTeamSchedule(state.team)
    }

    fun setLeagueEnabled(path: String, enabled: Boolean) {
        if (_editingLocked.value) return
        AppPreferences.setSportsLeagueEnabled(getApplication(), path, enabled)
        _enabledLeagues.value = AppPreferences.getSportsEnabledLeagues(getApplication())
        if (enabled) _selectedLeaguePath.value = path
        refresh()
    }

    /**
     * Moves one league one step in the viewer's own order.
     *
     * [delta] is -1 for up and +1 for down; a move off either end is a no-op.
     * The whole order is materialized and written on the first move, so every
     * later move is a swap on a COMPLETE list - which is what stops a league
     * the panel never touched from jumping when the stored order was partial.
     *
     * No refetch: the sections are looked up by league path, so re-ordering is
     * a redraw rather than a round trip, and the hub must not spend a fetch on
     * a preference.
     */
    fun moveLeague(path: String, delta: Int) {
        if (_editingLocked.value) return
        val full = SportsLeagues.ordered(_leagueOrder.value).map { it.path }.toMutableList()
        val from = full.indexOf(path)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, full.lastIndex)
        if (to == from) return
        full.removeAt(from)
        full.add(to, path)
        AppPreferences.setSportsLeagueOrder(getApplication(), full)
        _leagueOrder.value = full
    }

    /**
     * Records the viewer's own channel choice for [game]: under the MATCHUP, and
     * under each team as the fallback.
     *
     * The write half of the correction memory. The matchup record is the primary
     * one - the same two teams meeting again opens there - while the per-team
     * records keep the provider-mapping case ("my provider puts the Lightning on
     * 2100") and only lead where the guide has no strong row naming both teams
     * (see `SportsChannelMatcher.compose`). A pick used to be filed under the
     * teams only, so one game's correction won every later game of both teams,
     * including a national broadcast the guide matched STRONG.
     *
     * Nothing on screen changes now - the memory is read at the start of the
     * next [resolveMatches] - so there is no state to republish.
     */
    fun rememberChannel(game: SportsGame, channelId: String) {
        SportsChannelMemory.rememberPick(getApplication(), game, channelId)
        SportsMatchSeed.clear(getApplication())
        sportsPrewarm.evict()
        // The next pass has to read that memory, and the unchanged-lineup skip
        // would otherwise leave the pick unread until the slate itself changed
        // (see resolveMatches' skip): dropping the key makes the very next beat
        // a full pass again.
        lastMatchKey = null
    }

    /**
     * Records the viewer's own channel choice for [event].
     *
     * The tournament twin of [rememberChannel], and the missing half of the fix
     * that threads the memory into the tournament matcher: reading the memory is
     * worth nothing unless something writes it, so a viewer who moved a golf
     * tournament to Golf Channel would have had the correction evaporate by the
     * next round. Keyed by the event's own stable name (see
     * [TournamentEvent.favoriteKey]); nothing on screen changes now, because the
     * memory is read at the start of the next [resolveMatches].
     */
    fun rememberTournamentChannel(event: TournamentEvent, channelId: String) {
        SportsChannelMemory.rememberTournamentPick(getApplication(), event, channelId)
        SportsMatchSeed.clear(getApplication())
        sportsPrewarm.evict()
        // Same as [rememberChannel]: the correction is only worth writing if the
        // next pass runs, and the skip would hold it back.
        lastMatchKey = null
    }

    /** Drops every remembered pick: matchup records and per-team fallbacks alike. */
    fun clearChannelMemory() {
        SportsChannelMemory.clear(getApplication())
        SportsMatchSeed.clear(getApplication())
        sportsPrewarm.evict()
        // Same as [rememberChannel]: the memory is read INSIDE the pass, so the
        // unchanged-lineup skip would hold the cleared state back until the slate
        // itself changed (a game added or removed, a guide import, a profile
        // switch) - the field report: the viewer cleared the memory because a
        // correction had gone stale, and every card kept playing it. Dropping the
        // key makes the very next beat a full pass, which reads the now-empty
        // memory and re-matches from the tiers.
        lastMatchKey = null
    }

    // ── Fetching ─────────────────────────────────────────────────────

    /**
     * Fetches every enabled league. What the screen's retry runs.
     *
     * With [force] true the visible leagues skip their repository cache once
     * (the return path and the manual REFRESH/retry buttons); every other
     * enabled league still answers from cache.
     */
    fun refresh(force: Boolean = false) {
        refreshJob?.cancel()
        subsetMatchJob?.cancel()
        subsetMatchJob = null
        subsetPassStarted = false
        lateReconcileJob?.cancel()
        lateReconcileJob = null
        _matchingDone.value = false
        refreshGeneration++
        val generation = refreshGeneration
        // The tick is stopped for the duration of the full load, and re-aimed at
        // the fresh sections by the [syncLivePoll] at the end of this call. It
        // used to keep firing while the load ran: the beat called refreshLeagues
        // on the stale sections, which ran its OWN resolveMatches pass over the
        // whole slate - two concurrent passes, and two ESPN reads per league,
        // for however long the manual refresh took.
        livePollJob?.cancel()
        livePollJob = null
        val leagues = leagues
        if (leagues.isEmpty()) {
            _sections.value = emptyList()
            _isLoading.value = false
            _sectionsPending.value = false
            _matches.value = emptyMap()
            livePollJob?.cancel()
            livePollJob = null
            return
        }
        val hadSections = _sections.value.isNotEmpty()
        _refreshing.value = hadSections
        _refreshFailedOverData.value = false
        refreshBaseSections = _sections.value
        refreshStartedAtElapsed = SystemClock.elapsedRealtime()
        refreshFirstSectionRecorded = false
        // A same-session reopen still skips via lastMatchKey and must not read
        // the persisted seed. Cold opens (empty matches) may seed as sections land.
        partialSeedAllowed = _matches.value.isEmpty()
        partialSeedPaintedGeneration = -1
        lastSubsetReadyKey = null
        _sectionsPending.value = true
        // Full-screen spinner only when there is nothing to show at all; a
        // refresh of a populated hub keeps its cards up and updates them.
        _isLoading.value = _sections.value.isEmpty()
        val forcePaths = if (force) {
            SportsLivePollRules.forceRefreshLeagues(
                sections = _sections.value,
                selectedPath = _selectedLeaguePath.value,
                favoriteKeys = _favoriteTeamKeys.value,
                nowMs = System.currentTimeMillis(),
                sheetLeaguePath = detailRequest?.first,
            )
        } else {
            emptySet()
        }
        refreshJob = viewModelScope.launch {
            try {
                val fetched = fetchSections(leagues, forcePaths)
                if (generation != refreshGeneration) return@launch
                subsetMatchJob?.cancelAndJoin()
                subsetMatchJob = null
                _sections.value = fetched
                PerfTrace.recordCount(
                    "sports.live.count",
                    (fetched.sumOf { section ->
                        section.games.count { it.state == GameState.LIVE } +
                            section.tournaments.count { it.state == GameState.LIVE }
                    }).toLong()
                )
                PerfTrace.recordCount("sports.favorites.count", _favoriteTeamKeys.value.size.toLong())
                _refreshFailedOverData.value = hadSections && fetched.any { it.failed }
                adoptLegacyFavoriteKeys(fetched)
                _isLoading.value = false
                _sectionsPending.value = false
                resolveMatches(fetched)
                if (force) {
                    refreshDetailSummary(force = true)
                    // A forced refresh re-fetches every enabled league's held
                    // standings, not only the selected tab's.
                    leagues.filter { it.hasStandings }.forEach { league ->
                        _standingsLoading.value = _standingsLoading.value - league.path
                        _standingsFailed.value = _standingsFailed.value - league.path
                        ensureStandingsFor(league.path, force = true)
                    }
                    leagues.filter { it.hasDivisions }.forEach { league ->
                        _divisionStandingsLoading.value = _divisionStandingsLoading.value - league.path
                        _divisionStandingsFailed.value = _divisionStandingsFailed.value - league.path
                        ensureDivisionStandingsFor(league.path, force = true)
                    }
                }
                // The selection's live set may have moved with this refresh, so the
                // tick is re-aimed from the fresh sections. A forced refresh's first
                // beat is immediate so a failed or racing round trip is corrected
                // in seconds, not after delay-plus-TTL.
                syncLivePoll(immediateFirstBeat = force)
            } finally {
                if (generation == refreshGeneration) {
                    _isLoading.value = false
                    _sectionsPending.value = false
                    _refreshing.value = false
                }
            }
        }
    }

    /** Drops every cache keyed to the lineup / kids set. */
    private fun dropChannelCaches() {
        channelIndexCache = null
        channelIndexCacheById = null
        channelIndexCacheLineupGeneration = -1
        channelIndexCacheProfileIdentity = null
        channelIndexCacheVisibleIds = null
    }

    private fun currentSportsProfileId(): String {
        val app = getApplication<Application>()
        return ProfileManager.activeProfile.value?.id
            ?: ProfileStorage.activeProfileId(app)
            ?: "legacy"
    }

    private fun currentSportsProfileIdentity(): String {
        val profile = ProfileManager.activeProfile.value
        return sportsProfileIdentity(
            profileId = profile?.id ?: ProfileStorage.activeProfileId(getApplication()) ?: "legacy",
            kidsMaxAge = profile?.kidsMaxAge,
            kidsLockLiveTv = profile?.kidsLockLiveTv == true,
        )
    }

    /**
     * Rewrites favourites stored before their keys were league-scoped onto the
     * slate that just loaded (see [SportsFavoriteKeys]).
     *
     * Run here rather than at construction because the rewrite needs the feed:
     * the league a stored bare id belongs to is only knowable from the teams the
     * hub has loaded, and this is the one place they arrive. It is idempotent
     * and returns the store itself when nothing moved, so an ordinary refresh
     * costs a set comparison and no write at all.
     */
    private fun adoptLegacyFavoriteKeys(sections: List<LeagueSection>) {
        val current = _favoriteTeamKeys.value
        val migrated = SportsFavoriteKeys.migrate(
            stored = current,
            games = sections.flatMap { section -> section.games }
        )
        if (migrated === current) return
        AppPreferences.setSportsFavoriteTeams(getApplication(), migrated)
        _favoriteTeamKeys.value = migrated
    }

    /**
     * (Re)arms the live tick for the tab the viewer is on, or clears it.
     *
     * One job, replaced every time the selection or the live set changes, so
     * there is never more than one loop in flight and a tab with nothing in play
     * is never polled at all.
     */
    private fun syncLivePoll(immediateFirstBeat: Boolean = false) {
        livePollJob?.cancel()
        livePollJob = null
        // Everything below is a reason NOT to poll, so the paste starts from
        // "stopped" and only a loop that is really armed flips it back.
        PollerRegistry.stop(POLLER)
        // Nothing polls while the hub is not the screen in front of the viewer.
        if (pollPaused) return
        // ...and nothing polls a day that cannot have a game in play (Sports
        // M2): only TODAY's slate moves, so a tick armed for yesterday or
        // tomorrow would re-read a frozen list every 30 seconds.
        if (!SportsDayRules.pollsLive(_selectedDay.value)) return
        // The tab the loop was armed for decides what keeps it alive, not the
        // whole section: Favorites is a view over the leagues, and a league with
        // somebody else's game still live has nothing for this tab (see
        // [SportsLivePollRules.hasFavoriteLive]).
        val favoritesOnly = _selectedLeaguePath.value == SportsLeagues.FAVORITES_PATH
        val liveOnly = _selectedLeaguePath.value == SportsLeagues.LIVE_PATH
        val favoriteKeys = _favoriteTeamKeys.value
        val paths = SportsLivePollRules.liveLeagues(
            sections = _sections.value,
            selectedPath = _selectedLeaguePath.value,
            favoriteKeys = favoriteKeys,
            // The clock the kickoff arm reads (see [SportsLivePollRules.
            // KICKOFF_ARM_MS]): without it a hub open on a slate that has not
            // started yet was polled by nobody, so the card stayed UPCOMING
            // through the kickoff until the viewer refreshed by hand.
            nowMs = System.currentTimeMillis(),
            // A live game in the open sheet keeps its league polled even when
            // the selected tab's own rule would not pick it.
            sheetLeaguePath = detailRequest?.first,
        )
        if (paths.isEmpty()) {
            // No live game now, but a future kickoff still arms the loop so the
            // card flips UPCOMING -> LIVE without a manual refresh.
            val wait = SportsLivePollRules.delayUntilNextStartMs(
                sections = _sections.value,
                paths = if (favoritesOnly || liveOnly) {
                    _sections.value.map { it.league.path }
                } else {
                    listOfNotNull(_selectedLeaguePath.value)
                },
                nowMs = System.currentTimeMillis(),
                favoriteKeys = favoriteKeys,
                favoritesOnly = favoritesOnly,
            ) ?: return
            if (wait <= 0L) return
        }
        PollerRegistry.start(POLLER)
        livePollJob = viewModelScope.launch {
            // The day arithmetic reads the device timezone rules, which can
            // touch disk on first use. Run it on IO, never on Main: this poll
            // runs inside the activity-scoped viewModelScope and ANR'd the box
            // during a Main-dispatcher resume (Sentry ANDROID-3C).
            val armedDay = withContext(Dispatchers.IO) {
                SportsDayRules.localDay(System.currentTimeMillis())
            }
            var sleepMs = if (immediateFirstBeat) 0L else SportsLivePollRules.POLL_INTERVAL_MS
            while (isActive) {
                if (sleepMs > 0L) delay(sleepMs)
                // Midnight rollover: Today must never keep showing yesterday.
                val currentDay = withContext(Dispatchers.IO) {
                    SportsDayRules.localDay(System.currentTimeMillis())
                }
                if (currentDay != armedDay) {
                    if (_selectedDay.value == SportsDayRules.TODAY) {
                        refresh()
                    } else {
                        setDay(SportsDayRules.TODAY)
                    }
                    return@launch
                }
                // A beat nobody can see costs a request and buys nothing (spec
                // 2026-12-08). With the app in the background or a film playing
                // the tick parks: no fetch, and the diagnostics paste says
                // stopped. It is not cancelled, because returning to the hub is
                // the common case and [resumeLivePoll] re-reads the slate anyway.
                if (
                    !com.kennyb1201.kbstream.data.update.AppPresence.isForeground ||
                    com.kennyb1201.kbstream.data.update.PlaybackPresence.isActive
                ) {
                    PollerRegistry.stop(POLLER)
                    continue
                }
                PollerRegistry.start(POLLER)
                // The set is re-derived on EVERY wake, not captured at arming
                // (audit finding 13, 2026-12-01). The field: Favorites asleep
                // after the Lakers' 9pm final, the followed Raiders kicking off
                // at 10pm in the NFL - a league that was never in the armed set,
                // so it was never fetched, never scored, and never woke the
                // loop. The keys are re-read here for the same reason: a toggle
                // normally re-arms (see [setTeamFavorite]), but a loop must not
                // trust a capture it cannot see changing.
                val keys = _favoriteTeamKeys.value
                val paths = SportsLivePollRules.liveLeagues(
                    sections = _sections.value,
                    selectedPath = _selectedLeaguePath.value,
                    favoriteKeys = keys,
                    nowMs = System.currentTimeMillis(),
                    sheetLeaguePath = detailRequest?.first,
                )
                // Empty is NOT the end of the loop any more: nothing is live or
                // armed THIS beat, but a followed game may start inside the
                // wait below, and (F2) the wait now sees every enabled league.
                // A failed poll keeps the last good scores (the repository hands
                // back its cache) and simply tries again on the next beat - never
                // an error card from a background poll.
                if (paths.isNotEmpty() && refreshLeagues(paths, favoritesOnly || liveOnly, keys)) {
                    sleepMs = SportsLivePollRules.POLL_INTERVAL_MS
                    continue
                }
                // Nothing in play and no kickoff inside the arm. This used to
                // END the loop, and that was the doubleheader bug: game 1 goes
                // final, game 2 tips off forty minutes later, and a hub left
                // open on that tab never polls again - game 2 sits there
                // reading UPCOMING while it is being played, until a manual
                // refresh or a tab switch. So wait for the tab's own next start
                // instead, and let the loop pick it up from there.
                //
                // The WAIT is the other half of finding 13: it is computed over
                // the tab's whole scope rather than the leagues live at arming.
                // On Favorites that is every enabled league, because the wake is
                // scoped by `favoritesOnly` to a FOLLOWED team's kickoff - the
                // NFL's 10pm Raiders start wakes it, the NFL's 1pm stranger does
                // not. A league tab keeps its own league, exactly as the
                // doubleheader fix intended. This widens a sleep, never a fetch:
                // [refreshLeagues] above still reads only `paths`.
                //
                // A league tab's own path is nullable (no tab selected yet), so
                // it is filtered: no selected league is the same empty scope as
                // the empty-sections case, and never a null in the wait.
                val waitMs = SportsLivePollRules.delayUntilNextStartMs(
                    sections = _sections.value,
                    paths = if (favoritesOnly || liveOnly) {
                        _sections.value.map { it.league.path }
                    } else {
                        listOfNotNull(_selectedLeaguePath.value)
                    },
                    nowMs = System.currentTimeMillis(),
                    // Same scope as the return above: Favorites wakes for its own
                    // teams' kickoffs only, a league tab for the whole league.
                    favoriteKeys = keys,
                    favoritesOnly = favoritesOnly,
                ) ?: break
                val untilMidnight = withContext(Dispatchers.IO) {
                    SportsDayRules.msUntilMidnight(System.currentTimeMillis())
                }
                sleepMs = 0L
                delay(minOf(waitMs, untilMidnight).coerceAtLeast(1_000L))
            }
        }
    }

    /**
     * Refetches [paths] and merges them into the sections in place, leaving every
     * other league's cards untouched (no flash - the current code already
     * updates cards without clearing them). Returns whether anything in [paths]
     * is still in play; false is the caller's signal to stop polling.
     */
    private suspend fun refreshLeagues(
        paths: List<String>,
        favoritesOnly: Boolean = false,
        favoriteKeys: Set<String> = emptySet(),
    ): Boolean {
        // OFF THE MAIN THREAD (spec 2026-11-18, Guide/Sports F1).
        //
        // The beat calls this from a viewModelScope.launch, so every fetch AND
        // its JSON parse landed on Main - and the repository's `fetch` only
        // switches to IO for the network itself, so `parseScoreboardOrNull`
        // (plus the FCS carry-over windows, which can be two or three parses for
        // college football) ran on the frame thread every ~30 s while a game was
        // live. The 60 s TTL means roughly every other beat re-parsed.
        //
        // Same shape as [fetchSections], which has always done its initial load
        // this way. Only the dispatcher moves: the cadence, the TTLs, the
        // no-republish guard and the merge below are untouched (F3).
        val fresh = withContext(Dispatchers.IO) {
            // Same shape as [fetchSections]: the live leagues share nothing, so
            // a tick is bound by its slowest feed rather than by the sum of
            // every league. The repository still answers repeats from its
            // per-league cache, and the day/cadence rules are untouched.
            paths.mapNotNull { path ->
                SportsLeagues.byPath(path)?.let { league ->
                    async {
                        val previous = _sections.value.firstOrNull { it.league.path == path }
                        path to fetchSection(league, previous)
                    }
                }
            }.awaitAll().toMap()
        }
        // A pass ran, whatever it answered: the diagnostics line's "last fire"
        // is this moment, not the moment the loop was armed (spec 2026-12-08).
        PollerRegistry.fire(POLLER)
        if (fresh.isEmpty()) return false
        val updated = _sections.value.map { fresh[it.league.path] ?: it }
        // Dig four §2c (rank 9): a poll that changed nothing must not republish.
        // The list was reassigned on every 30 s tick while a game was live, so
        // every visible card recomposed whether or not a score had moved. The
        // sections are data classes and the map keeps the previous instance for
        // untouched leagues, so this compares structurally: a republish now
        // means a real change, which is also what makes the recomposition
        // honest when one does happen.
        val sectionsChanged = updated != _sections.value
        if (updated != _sections.value) {
            _sections.value = updated
        }
        // A repository cache hit usually lands here with byte-identical
        // sections. Re-running the match pass then still paid the full-slate
        // flatMap + id-key build before its own skip could fire, and relaunched
        // the selected-game summary. Only a real change (or a lineup/guide
        // change that invalidates the previous pass) needs either.
        if (sectionsChanged ||
            lastMatchLineupGeneration != lineupGeneration ||
            lastMatchGuideGeneration != guideGeneration
        ) {
            resolveMatches(updated)
            refreshDetailSummary()
        }
        // "Still worth polling" is live OR about to be: stopping on hasLive
        // alone would end the tick the moment a poll landed the last beat
        // before kickoff, which is the case the arm exists for.
        //
        // Which items count is the TAB's question. The Favorites tab only ever
        // polled leagues for a followed game ([SportsLivePollRules.liveLeagues]),
        // so once that game goes final the tab has nothing in play even while
        // another game in the same league is still live - the whole-section test
        // kept the loop running every 30s for a slate nobody here follows.
        val now = System.currentTimeMillis()
        val sheetLeaguePath = detailRequest?.first
        return paths.any { path ->
            val section = updated.firstOrNull { it.league.path == path }
            if (path == sheetLeaguePath && SportsLivePollRules.hasLiveGame(section)) {
                true
            } else if (favoritesOnly) {
                SportsLivePollRules.hasFavoriteLive(section, favoriteKeys) ||
                    SportsLivePollRules.hasFavoriteKickoffArmed(section, favoriteKeys, now)
            } else {
                SportsLivePollRules.hasLive(section) ||
                    SportsLivePollRules.hasKickoffArmed(section, now)
            }
        }
    }

    /**
     * Keeps the open sheet's stats moving on the hub's OWN beat.
     *
     * No new timer: this rides [refreshLeagues], which the existing 30s live
     * tick already runs for the tab in front of the viewer, so a live game's
     * stats and its score are refreshed by the same loop. The repository's 60s
     * summary TTL is what keeps every other beat free (see `gameSummary`), and
     * this does nothing at all when no sheet is open - [detailRequest] is null
     * the rest of the time.
     */
    private fun refreshDetailSummary(force: Boolean = false) {
        if (detailRequest == null) return
        detailJob?.cancel()
        detailJob = viewModelScope.launch { loadDetailSummary(force = force) }
    }

    override fun onCleared() {
        livePollJob?.cancel()
        detailJob?.cancel()
        subsetMatchJob?.cancel()
        lateReconcileJob?.cancel()
        super.onCleared()
    }

    /**
     * Fetches every enabled league AT ONCE.
     *
     * With the whole catalog on by default that is sixteen independent
     * scoreboards, and a sequential `map` put all sixteen round trips end to
     * end before the first tab could draw. The fetches share nothing, and the
     * repository answers a repeat one from its per-league cache, so running
     * them together is the whole win: the screen is bound by the slowest single
     * feed rather than by their sum.
     */
    private suspend fun fetchSections(leagues: List<SportsLeague>, forcePaths: Set<String> = emptySet()): List<LeagueSection> =
        withContext(Dispatchers.IO) {
            // The day is read ONCE for the whole pass (Sports M2): every league in
            // one pass must answer for the same day, and a capture here is what
            // makes a mid-pass chip press unable to mix two slates into one
            // section list - the press empties the sections and starts its own
            // pass anyway.
            val day = _selectedDay.value
            val generation = refreshGeneration
            val profileIdentity = currentSportsProfileIdentity()
            val base = refreshBaseSections.associateBy { it.league.path }
            val landed = LinkedHashMap<String, LeagueSection>()
            val landedLock = Any()
            // Batch C2: selected / live / favorite leagues go first; the rest
            // are staggered behind them so the feeds the viewer is waiting for
            // are not queued behind irrelevant leagues on the same host.
            val favoriteKeys = _favoriteTeamKeys.value
            val selected = effectiveSelectedPath(
                selectedPath = _selectedLeaguePath.value,
                leagues = leagues,
                favoriteKeys = favoriteKeys,
            )
            val existingSections = _sections.value
            val livePaths = existingSections.filter { section ->
                section.games.any { it.state == GameState.LIVE } ||
                    section.tournaments.any { it.state == GameState.LIVE }
            }.mapTo(HashSet()) { it.league.path }
            val favoritePaths = existingSections.filter { section ->
                section.games.any { it.involvesFavorite(favoriteKeys) }
            }.mapTo(HashSet()) { it.league.path }
            fun priorityRank(league: SportsLeague): Int = when {
                league.path == selected -> 0
                league.path in livePaths -> 1
                league.path in favoritePaths -> 2
                else -> 3
            }
            val orderedLeagues = leagues.sortedBy { priorityRank(it) }
            val sections = orderedLeagues.mapIndexed { position, league ->
                async {
                    val rank = priorityRank(league)
                    if (rank > 0) {
                        delay(
                            ((position - orderedLeagues.indexOfFirst { priorityRank(it) > 0 } + 1) *
                                LEAGUE_STAGGER_MS).coerceAtMost(MAX_LEAGUE_STAGGER_MS)
                        )
                    }
                    val previous = _sections.value.firstOrNull { it.league.path == league.path }
                    val section = withTimeoutOrNull(LEAGUE_FETCH_TIMEOUT_MS) {
                        fetchSection(league, previous, day, force = league.path in forcePaths)
                    } ?: timedOutSection(league, previous)
                    val snapshot = synchronized(landedLock) {
                        landed[league.path] = section
                        LinkedHashMap(landed)
                    }
                    val landedPaths = snapshot.keys.toSet()
                    // Stable league order: fresh sections replace their own
                    // league, a pending league keeps its previous section on a
                    // refresh (or stays absent on first load). Never blank a
                    // populated tab.
                    val merged = leagues.mapNotNull { league ->
                        snapshot[league.path] ?: base[league.path]
                    }
                    withContext(Dispatchers.Main.immediate) {
                        onPartialSections(
                            generation = generation,
                            day = day,
                            profileIdentity = profileIdentity,
                            leagues = leagues,
                            merged = merged,
                            landedPaths = landedPaths,
                            allLanded = leagues.all { it.path in landedPaths },
                        )
                    }
                    section
                }
            }.awaitAll()
            // Finals the feed could not date, KEPT rather than aged out (audit
            // finding 11, 2026-12-01): the window must not read a date of 0 as ~56
            // years old, so those cards are here and the viewer sees their score.
            // The count is the observable the field report was missing - the drop
            // is silent by design and an accidental keep must not be - and it is a
            // COUNT on the sports line, never a game: that report gets pasted into
            // chats, so no team and no title (see Diagnostics.sportsLine). Counted
            // from the SECTIONS, which are what the merge already filtered, so it
            // cannot count a game twice or count one that was dropped.
            PerfTrace.recordCount(
                "sports.match.undated_final",
                sections.sumOf { section ->
                    section.games.count { game ->
                        game.state == GameState.FINAL && game.dateMs <= 0L
                    }
                }.toLong()
            )
            sections
        }

    /** One league landing: publish in stable order and start the visible pass early. */
    private suspend fun onPartialSections(
        generation: Int,
        day: Int,
        profileIdentity: String,
        leagues: List<SportsLeague>,
        merged: List<LeagueSection>,
        landedPaths: Set<String>,
        allLanded: Boolean,
    ) {
        // A superseded refresh (day switch, profile switch, another refresh)
        // publishes nothing from this pass.
        if (generation != refreshGeneration) return
        if (day != _selectedDay.value) return
        if (profileIdentity != currentSportsProfileIdentity()) return
        if (_sections.value != merged) _sections.value = merged
        if (!refreshFirstSectionRecorded) {
            refreshFirstSectionRecorded = true
            PerfTrace.record(
                "sports.match.first_section",
                SystemClock.elapsedRealtime() - refreshStartedAtElapsed,
            )
        }
        _isLoading.value = false
        val landedSections = merged.filter { it.league.path in landedPaths }
        schedulePartialSeedPaint(generation, day, merged)
        if (allLanded) return
        // When the selected league has landed, its visible-first phase can
        // match while the remaining leagues are still in flight. A subset pass
        // never files and never sets _matchingDone. Favorites is the default
        // tab, so its followed teams' games in landed leagues must lead too.
        val favoriteKeys = _favoriteTeamKeys.value
        val selected = effectiveSelectedPath(
            selectedPath = _selectedLeaguePath.value,
            leagues = leagues,
            favoriteKeys = favoriteKeys,
        )
        val ready = when {
            selected == SportsLeagues.FAVORITES_PATH -> landedSections.map { section ->
                section.copy(
                    games = section.games.filter { it.involvesFavorite(favoriteKeys) },
                    tournaments = emptyList(),
                )
            }.filter { it.games.isNotEmpty() }
            selected == SportsLeagues.LIVE_PATH -> landedSections.map { section ->
                section.copy(
                    games = section.games.filter { it.state == GameState.LIVE },
                    tournaments = section.tournaments.filter { it.state == GameState.LIVE },
                )
            }.filter { it.games.isNotEmpty() || it.tournaments.isNotEmpty() }
            selected != null && selected in landedPaths ->
                landedSections.filter { it.league.path == selected }
            else -> emptyList()
        }
        if (ready.isEmpty()) return
        // Batch C3: a new league landing re-triggers the subset pass for the
        // ready set, serialized behind the previous one and generation-guarded.
        val readyKey = ready.joinToString(",") { it.league.path } + "|" +
            ready.sumOf { it.games.size + it.tournaments.size }
        if (readyKey == lastSubsetReadyKey) return
        lastSubsetReadyKey = readyKey
        subsetPassStarted = true
        val previous = subsetMatchJob
        subsetMatchJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            if (generation != refreshGeneration) return@launch
            resolveMatches(ready, subsetPass = true, expectedGeneration = generation)
        }
    }

    /** Batch C4: partial seed paint runs off Main and at most once per refresh. */
    private fun schedulePartialSeedPaint(
        generation: Int,
        day: Int,
        sections: List<LeagueSection>,
    ) {
        if (!partialSeedAllowed) return
        if (partialSeedPaintedGeneration == generation) return
        partialSeedPaintedGeneration = generation
        partialSeedJob?.cancel()
        partialSeedJob = viewModelScope.launch(Dispatchers.IO) {
            paintPartialSeed(generation, day, sections)
        }
    }

    /** Batch C1: async TSDB badge fill after the slate has painted. */
    private fun scheduleBadgeFill(leaguePath: String, games: List<SportsGame>) {
        if (games.isEmpty()) return
        val key = theSportsDbKey()
        if (theSportsDb.isRateLimited()) return
        if (!badgeFillInFlight.add(leaguePath)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val filled = runCatchingCancellable {
                    theSportsDb.refreshBadges(key, games)
                }.getOrNull() ?: return@launch
                if (filled == games) return@launch
                val byId = filled.associateBy { it.id }
                withContext(Dispatchers.Main.immediate) {
                    val updated = _sections.value.map { section ->
                        if (section.league.path != leaguePath) {
                            section
                        } else {
                            section.copy(games = section.games.map { game -> byId[game.id] ?: game })
                        }
                    }
                    if (updated != _sections.value) _sections.value = updated
                }
            } finally {
                badgeFillInFlight.remove(leaguePath)
            }
        }
    }

    /** Batch C2: a league cut by its own fetch timeout keeps its previous cards. */
    private fun timedOutSection(league: SportsLeague, previous: LeagueSection?): LeagueSection =
        if (previous != null) {
            previous.copy(league = league, failed = false, partialFailed = true)
        } else {
            LeagueSection(league = league)
        }

    /** Paint the stored seed for the cards that have landed, without claiming done. */
    private suspend fun paintPartialSeed(
        generation: Int,
        day: Int,
        sections: List<LeagueSection>,
    ) = withContext(Dispatchers.IO) {
        if (sections.isEmpty()) return@withContext
        if (!partialSeedAllowed) return@withContext
        val raw = channelsOrEmpty()
        if (raw.isEmpty()) return@withContext
        val visible = KidsLiveTvFilter.visible(raw)
        val games = sections.flatMap { it.games }
        val events = sections.flatMap { it.tournaments }
        val cardIds = buildSet {
            games.forEach { add(it.id) }
            events.forEach { add(it.id) }
        }
        val key = matchSeedKey(
            matchKey = matchKeyOf(games, events),
            rawChannels = raw,
            visibleChannels = visible,
            dayOffset = day,
        )
        val seeded = SportsMatchSeed.loadForSlate(
            context = getApplication(),
            expectedKey = key,
            currentCardIds = cardIds,
            dayOffset = day,
            channelById = visible.associateBy { it.id },
        ) ?: return@withContext
        if (generation != refreshGeneration || day != _selectedDay.value) return@withContext
        if (seeded.isNotEmpty()) _matches.update { it + seeded }
    }

    /** The batch-F key: slate, lineup, guide stamps, profile/kids, visible ids, day. */
    private fun matchSeedKey(
        matchKey: String,
        rawChannels: List<IptvChannel>,
        visibleChannels: List<IptvChannel>,
        dayOffset: Int,
    ): String {
        val app = getApplication<Application>()
        val playlistUrls = playlistUrlsOf(
            playlistUrl = prefs.getString(KEY_PLAYLIST_URL, ""),
            extraPlaylistUrls = prefs.getString(KEY_EXTRA_PLAYLIST_URLS, ""),
        )
        val epgUrls = allEpgUrls()
        val stamps = epgUrls.associateWith { url -> GuideImportStamp.of(app, url) }
        val profile = ProfileManager.activeProfile.value
        val profileId = profile?.id ?: ProfileStorage.activeProfileId(app) ?: "legacy"
        val kidsIdentity = sportsProfileIdentity(profileId, profile?.kidsMaxAge, profile?.kidsLockLiveTv == true)
        return SportsMatchSeed.key(
            matchKey = matchKey,
            playlistUrls = playlistUrls,
            orderedChannelIds = rawChannels.map { it.id },
            guideSources = epgUrls,
            guideStamps = stamps,
            profileId = profileId,
            kidsIdentity = kidsIdentity,
            visibleChannelIds = visibleChannels.map { it.id },
            dayOffset = dayOffset,
        )
    }

    /**
     * One league's card slate, from the source that carries it.
     *
     * A `tsdb:` league is read from TheSportsDB (ESPN has no path for it); every
     * other league is ESPN's, and its sides then get the badge gap-fill - ESPN's
     * own crest where it has one, TheSportsDB's where it does not (spec F3). The
     * fill is a no-op with no request when nothing is missing, which is the normal
     * case, and it never replaces a logo the feed already sent.
     *
     * The result is the same [LeagueSection] either way, so the matcher, the
     * favourites tab, the cards and the phone screen cannot tell the two sources
     * apart - which is what makes a TheSportsDB fixture channel-matched exactly
     * like an ESPN one (the coverage fix, spec F2).
     */
    private suspend fun fetchSection(
        league: SportsLeague,
        previous: LeagueSection?,
        /**
         * The day offset this pass is for. Each source places, or asks for, that
         * day its own way - see the TheSportsDB branch, which used to be the one
         * that skipped the placement on TODAY.
         */
        day: Int = SportsDayRules.TODAY,
        /** Revalidate this league's live source once instead of reading its cache. */
        force: Boolean = false,
    ): LeagueSection = when {
        league.isTheSportsDb -> {
            val leagueId = league.theSportsDbId.orEmpty()
            // TheSportsDB answers a whole ROUND, not a day, so the round read is
            // the raw material and the day filter places each fixture on its day
            // - TODAY included (spec 2026-11-30, TSDB leagues showed the whole
            // round under TODAY). Asking for another day is a filter over the
            // fixtures already in hand rather than a second request with a date
            // in it (Sports M2), and that is now true of every day alike: the
            // rule is [SportsDayRules.containsMs], whose own contract says a
            // fixture has to be PLACED on a day rather than asked for one.
            //
            // TODAY used to be exempt, on the reading that "the round read is
            // the round read" - which put a mid-week fixture under a chip that
            // says today, kept TODAY's empty sentence unreachable for a round
            // entirely in the future, and pulled followed teams' later games
            // onto the Favorites tab. Nothing downstream wants them: the live
            // tick arms on kickoffs inside the day, the channel matcher matches
            // the cards on screen, and the screens draw the section they are
            // given.
            val fixtures = theSportsDb.fixtures(theSportsDbKey(), leagueId, force = force)
            val now = System.currentTimeMillis()
            val games = fixtures.filter { game ->
                SportsDayRules.containsMs(day, now, game.dateMs)
            }
            LeagueSection(
                league = league,
                games = games,
                failed = fixtures.isEmpty() && theSportsDb.lastFetchFailed(leagueId),
            )
        }
        league.kind == SportsKind.HEAD_TO_HEAD -> {
            // ESPN asked for the day the viewer picked, not the feed's today
            // (Sports M2). TODAY is the old call with its carry-over windows.
            // The day is computed ONCE, because the failure read below has to
            // ask about the same window the list came from.
            val dayParam = if (day == SportsDayRules.TODAY) {
                null
            } else {
                SportsDayRules.dayParam(day, System.currentTimeMillis())
            }
            val raw = if (dayParam == null) {
                espn.scoreboard(league.path, force = force)
            } else {
                espn.scoreboardForDay(league.path, dayParam, force = force)
                    // Filter by the VIEWER's calendar day: ESPN groups dates by
                    // the Eastern day, so an evening west of Eastern otherwise
                    // mixes tonight's late game into Tomorrow.
                    .filter { game ->
                        SportsDayRules.containsMs(day, System.currentTimeMillis(), game.dateMs)
                    }
            }
            val games = theSportsDb.cachedBadges(theSportsDbKey(), raw)
            scheduleBadgeFill(league.path, raw)
            LeagueSection(
                league = league,
                games = games,
                // The error belongs to the read that produced THIS list: TODAY
                // asks about the league, another day about that day. A failed
                // Tomorrow chip stored under the league key would paint
                // "Couldn't reach ESPN" over a TODAY tab that answered fine
                // (audit findings 8, 2026-12-01).
                failed = games.isEmpty() && if (dayParam == null) {
                    espn.lastFetchFailed(league.path)
                } else {
                    espn.lastFetchFailed(league.path, dayParam)
                },
                // And a secondary window that failed is a note, never the error
                // state - the cards are real, only short (audit findings 7).
                partialFailed = if (dayParam == null) {
                    espn.lastWindowFetchFailed(league.path)
                } else {
                    espn.lastWindowFetchFailed(league.path, dayParam)
                },
            )
        }
        day != SportsDayRules.TODAY -> {
            // A tournament is read by CLOCK, not by date: the reader picks which
            // of a weekend's sessions the card is about from the current time,
            // and there is no per-day window to ask for. Drawing today's
            // sessions under TOMORROW would be a lie, so another day has none -
            // the tab says so through the empty sentence the hub already shows,
            // and switching back to TODAY brings them.
            LeagueSection(league = league)
        }
        else -> {
            val events = espn.tournamentEvents(league.path, force = force)
            LeagueSection(
                league = league,
                tournaments = events,
                failed = events.isEmpty() && espn.lastFetchFailed(league.path),
            )
        }
    }.let { section ->
        // Keep the previous cards on screen while a refresh is in flight rather
        // than blanking a populated tab for the round trip.
        if (section.games.isEmpty() && section.tournaments.isEmpty() && section.failed) {
            section.copy(
                games = previous?.games.orEmpty(),
                tournaments = previous?.tournaments.orEmpty(),
            )
        } else {
            section
        }
    }.let { section ->
        // A FINAL past its window is history, not a score to check (spec
        // 2026-11-15). The field: the 2026 World Series final was still the first
        // card in Favorites' FINAL section eighteen days on, because nothing in
        // the hub had any notion of a final getting old - the section carries
        // whatever games it is handed, and ESPN's offseason scoreboard for the
        // league keeps answering the season's last day.
        //
        // Dropped HERE, where a section's games are built, rather than at draw
        // time: this list is the source of truth for the Favorites tab AND every
        // league tab, so one filter is the fix for all of them. Silent on
        // purpose - no tombstone, no per-game line; the section simply no longer
        // carries it. LIVE and UPCOMING are never touched, and neither is a final
        // the feed could not date: a missing date is a feed gap, not an old game,
        // so the rule keeps it instead of measuring ~56 years of age (audit
        // finding 11, 2026-12-01). That keep is counted on the sports line
        // (`fetchSections`) - still a count, never a game.
        val kept = SportsFinalWindowRules.keepCurrent(section.games, System.currentTimeMillis())
        if (kept.size == section.games.size) section else section.copy(games = kept)
    }

    // ── The bridge to the playlist ───────────────────────────────────

    /**
     * Resolves the channel for every card in [sections].
     *
     * Failure of any part degrades to "no match found" - the cards say the game
     * is not in the playlist - rather than to an error: a hub with scores but
     * no playable channel is still a useful hub.
     */
    private suspend fun resolveMatches(
        sections: List<LeagueSection>,
        subsetPass: Boolean = false,
        expectedGeneration: Int? = null,
        reconcile: Boolean = false,
    ) {
        if (subsetPass && expectedGeneration != null && expectedGeneration != refreshGeneration) return
        // The guide generation this pass will actually READ with. Captured here,
        // not read again when the pass finishes: an import completing mid-pass
        // changes nothing about the candidates this pass queried, so recording
        // the NEWER number would claim the pass had seen guide data it never
        // saw - and the skip would then suppress the re-run that change needs.
        val guideAtPassStart = guideGeneration
        val dayAtPassStart = _selectedDay.value
        val passStartedElapsed = SystemClock.elapsedRealtime()
        val games = sections.flatMap { it.games }
        val events = sections.flatMap { it.tournaments }
        val matchKey = matchKeyOf(games, events)
        if (!subsetPass && (games.isNotEmpty() || events.isNotEmpty())) {
            // Only a completed full pass may skip: the key is filed only by a pass whose guide stage succeeded
            // (or had none to run); a failed guide stage FAILED nulls it instead. A cancelled pass never
            // reaches filing because cancellation rethrows out of the pass.
            // A subset pass never files and must still paint its selected tab.
            if (matchKey == lastMatchKey &&
                lastMatchLineupGeneration == lineupGeneration &&
                lastMatchGuideGeneration == guideAtPassStart
            ) {
                PerfTrace.record("sports.match.skipped", 0L)
                _matchingDone.value = true
                return
            }
        }
        if (!reconcile) _matchingDone.value = false
        if (!reconcile) _provisionalCardIds.value = emptySet()
        if (games.isEmpty() && events.isEmpty()) {
            if (!subsetPass) {
                _matches.value = emptyMap()
                lastMatchKey = null
                _matchingDone.value = true
            }
            return
        }
        val channelsStarted = SystemClock.elapsedRealtime()
        // kids-proof C7: match only the active profile's visible channels.
        val playlistChannelsNow = channelsOrEmpty()
        val channels = KidsLiveTvFilter.visible(playlistChannelsNow)
        val channelsMs = SystemClock.elapsedRealtime() - channelsStarted
        PerfTrace.record("sports.match.channels", channelsMs)
        if (playlistChannelsNow.isEmpty()) {
            _lineupStatus.value = LineupStatus.MISSING
            if (!subsetPass) {
                _matches.value = emptyMap()
                _matchingDone.value = true
            }
            return
        }
        _lineupStatus.value = LineupStatus.READY
        if (channels.isEmpty()) {
            if (!subsetPass) {
                _matches.value = emptyMap()
                _matchingDone.value = true
                lastMatchKey = matchKey
                lastMatchLineupGeneration = lineupGeneration
            }
            return
        }
        val partition = partitionSportsCards(
            sections = sections,
            selectedPath = effectiveSelectedPath(
                selectedPath = _selectedLeaguePath.value,
                leagues = leagues,
                favoriteKeys = _favoriteTeamKeys.value,
            ),
            favoriteKeys = _favoriteTeamKeys.value,
        )
        var epgFailed = false
        var epgDeadlineHit = false
        val currentCardIds = (games.map { it.id } + events.map { it.id }).toSet()
        val currentBroadcasts = games.associate { it.id to it.broadcastNames } +
            events.associate { it.id to it.broadcastNames }
        val matches = withContext(Dispatchers.Default) {
            var seededMap: Map<String, List<IptvChannel>> = emptyMap()
            var seedApplied = false
            // Batch E1: paint the stored seed before any local build. It is a
            // paint seed only; _matchingDone stays false until the pass reconciles.
            val seedKey = matchSeedKey(matchKey, playlistChannelsNow, channels, dayAtPassStart)
            if (!subsetPass) {
                val loaded = SportsMatchSeed.loadForSlate(
                    context = getApplication(),
                    expectedKey = seedKey,
                    currentCardIds = currentCardIds,
                    dayOffset = dayAtPassStart,
                    channelById = channels.associateBy { it.id },
                    currentBroadcasts = currentBroadcasts,
                )
                if (loaded != null && loaded.isNotEmpty()) {
                    seededMap = loaded
                    seedApplied = true
                    _matches.update { it + loaded }
                }
            }
            val guideStarted = SystemClock.elapsedRealtime()
            val indexResult = cachedGuideIndex(channels)
            val guideIndex = indexResult.getOrDefault(emptyMap())
            if (indexResult.isFailure) epgFailed = true
            val guideMs = SystemClock.elapsedRealtime() - guideStarted
            PerfTrace.record("sports.match.guide_index", guideMs)
            val channelIndexStarted = SystemClock.elapsedRealtime()
            val channelArtifacts = cachedChannelArtifacts(channels)
            val channelIndexMs = SystemClock.elapsedRealtime() - channelIndexStarted
            PerfTrace.record("sports.match.channel_index", channelIndexMs)
            val channelIndex = channelArtifacts.first
            val channelById = channelArtifacts.second
            PerfTrace.recordCount("sports.match.prewarm", if (prewarmedAdopted) 1L else 0L)
            if (!subsetPass) prewarmedAdopted = false
            // One snapshot of the correction memory for the whole pass.
            val memory = SportsChannelMemory.snapshot(getApplication())
            val remembered: (String) -> IptvChannel? =
                { key -> memory.recall(key, channelById) }
            val rememberedMatchup: (SportsGame) -> IptvChannel? =
                { game -> memory.recallMatchup(game, channelById) }
            val gameVariants: Map<String, TeamVariants> = games.associate { game ->
                game.id to TeamVariants(
                    away = SportsChannelMatcher.strongVariants(game.away),
                    home = SportsChannelMatcher.strongVariants(game.home),
                    awayCity = SportsChannelMatcher.cityTokens(game.away),
                    homeCity = SportsChannelMatcher.cityTokens(game.home),
                )
            }
            var epgQueryAccum = 0L
            var matchLoopAccum = 0L
            var epgParallelCount = 0
            var lastPhase1PublishMs = 0L
            val phase1Feeds = HashMap<String, List<IptvChannel>>()
            val phase1EmptyIds = HashSet<String>()
            val gamesBudget = EpgLookups(MAX_EPG_LOOKUPS)
            val tournamentsBudget = EpgLookups(MAX_EPG_LOOKUPS)
            val tier1 = SportsTier1Ledger()
            tier1Lookup.resetBudget()
            val plan = if (guideIndex.isEmpty()) {
                EpgPlan.EMPTY
            } else {
                planEpgQuestions(
                    priorityGames = partition.priorityGames,
                    restGames = if (subsetPass) emptyList() else partition.restGames,
                    priorityEvents = partition.priorityEvents,
                    restEvents = if (subsetPass) emptyList() else partition.restEvents,
                    gamesBudget = gamesBudget,
                    tournamentsBudget = tournamentsBudget,
                )
            }
            val outcomes = HashMap<Int, EpgTermLookup.StagedHit>()
            suspend fun runStagedPhase(questions: List<PlannedEpgQuestion>): List<EpgTermLookup.StagedHit> {
                if (questions.isEmpty()) return emptyList()
                val lookupQuestions = questions.map { q ->
                    EpgTermLookup.Question(
                        terms = q.terms,
                        abbreviationTerms = q.abbreviationTerms,
                        requireTwoTerms = q.kind == EpgQuestionKind.GAME,
                        likeFallback = q.kind == EpgQuestionKind.GAME,
                    )
                }
                val epgResult = runCatchingCancellable {
                    tier1Lookup.rowsStaged(lookupQuestions, EPG_SEARCH_LIMIT)
                }
                if (epgResult.isFailure) epgFailed = true
                return epgResult.getOrDefault(emptyList())
            }

            // Phase 1: priority cards' EPG lookups, then priority cards.
            val priorityLookupStarted = SystemClock.elapsedRealtime()
            val priorityStaged = runStagedPhase(plan.priorityQuestions)
            epgQueryAccum += SystemClock.elapsedRealtime() - priorityLookupStarted
            epgParallelCount += priorityStaged.sumOf { it.lookups }
            plan.priorityQuestions.forEachIndexed { at, question ->
                priorityStaged.getOrNull(at)?.let { outcomes[question.order] = it }
            }
            val priorityPrograms = buildQuestionPrograms(
                questions = plan.priorityQuestions,
                outcomes = outcomes,
                guideIndex = guideIndex,
            )
            val phase1MatchStarted = SystemClock.elapsedRealtime()
            partition.priorityGames.forEach { game ->
                ensureActive()
                val matchedFeeds = SportsChannelMatcher.matches(
                    game = game,
                    channels = channels,
                    programs = priorityPrograms,
                    remembered = remembered,
                    rememberedMatchup = rememberedMatchup,
                    channelById = channelById,
                    variants = gameVariants.getValue(game.id),
                    channelIndex = channelIndex
                )
                matchedFeeds.takeIf { it.isNotEmpty() }?.let { feeds ->
                    phase1Feeds[game.id] = feeds
                    val nowMs = SystemClock.elapsedRealtime()
                    if ((expectedGeneration == null || expectedGeneration == refreshGeneration) &&
                        nowMs - lastPhase1PublishMs >= MATCH_PROGRESS_PUBLISH_MS
                    ) {
                        lastPhase1PublishMs = nowMs
                        _matches.update { it + (game.id to feeds) }
                    }
                }
                if (matchedFeeds.isEmpty()) phase1EmptyIds += game.id
            }
            partition.priorityEvents.forEach { event ->
                ensureActive()
                val matchedFeeds = SportsChannelMatcher.matches(
                    event,
                    channels,
                    priorityPrograms,
                    remembered,
                    channelById,
                    channelIndex,
                )
                matchedFeeds.takeIf { it.isNotEmpty() }?.let { feeds ->
                    phase1Feeds[event.id] = feeds
                    val nowMs = SystemClock.elapsedRealtime()
                    if ((expectedGeneration == null || expectedGeneration == refreshGeneration) &&
                        nowMs - lastPhase1PublishMs >= MATCH_PROGRESS_PUBLISH_MS
                    ) {
                        lastPhase1PublishMs = nowMs
                        _matches.update { it + (event.id to feeds) }
                    }
                }
                if (matchedFeeds.isEmpty()) phase1EmptyIds += event.id
            }
            // Flush every priority card before phase 2 so the selected tab is
            // complete before the rest of the slate runs.
            if (phase1Feeds.isNotEmpty() &&
                (expectedGeneration == null || expectedGeneration == refreshGeneration)
            ) {
                _matches.update { it + phase1Feeds }
            }
            if (phase1EmptyIds.isNotEmpty() &&
                (expectedGeneration == null || expectedGeneration == refreshGeneration)
            ) {
                _provisionalCardIds.update { it + phase1EmptyIds }
            }
            matchLoopAccum += SystemClock.elapsedRealtime() - phase1MatchStarted
            if (!subsetPass) {
                PerfTrace.record(
                    "sports.match.visible",
                    SystemClock.elapsedRealtime() - passStartedElapsed,
                )
            }
            if (subsetPass) {
                val epgMs = epgQueryAccum
                PerfTrace.record("sports.match.subset_epg_query", epgMs)
                val matchMs = matchLoopAccum
                PerfTrace.record("sports.match.subset_match_loop", matchMs)
                PerfTrace.record(
                    "sports.match.subset_visible",
                    SystemClock.elapsedRealtime() - passStartedElapsed,
                )
                PerfTrace.recordCount("sports.match.epg_parallel", epgParallelCount.toLong())
                PerfTrace.recordCount("sports.match.epg_failed", if (epgFailed) 1L else 0L)
                recordEpgSplitStats("sports.match.subset_", tier1Lookup.stats())
                PerfTrace.recordCount("sports.match.subset_pass_id", refreshGeneration.toLong())
                return@withContext phase1Feeds
            }

            // Phase 2: the rest of the slate's lookups, then the full pool.
            ensureActive()
            val restLookupStarted = SystemClock.elapsedRealtime()
            val restStaged = runStagedPhase(plan.restQuestions)
            epgQueryAccum += SystemClock.elapsedRealtime() - restLookupStarted
            epgParallelCount += restStaged.sumOf { it.lookups }
            plan.restQuestions.forEachIndexed { at, question ->
                restStaged.getOrNull(at)?.let { outcomes[question.order] = it }
            }
            val programs = if (guideIndex.isEmpty()) {
                emptyList()
            } else {
                buildCanonicalPrograms(
                    plan = plan,
                    outcomes = outcomes,
                    guideIndex = guideIndex,
                    games = games,
                    events = events,
                    ledger = tier1,
                )
            }
            val epgMs = epgQueryAccum
            PerfTrace.record("sports.match.epg_query", epgMs)
            PerfTrace.recordCount("sports.match.epg_failed", if (epgFailed) 1L else 0L)
            PerfTrace.recordCount("sports.match.epg_parallel", epgParallelCount.toLong())
            val epgStats = tier1Lookup.stats()
            recordEpgSplitStats("sports.match.", epgStats)
            PerfTrace.recordCount("sports.match.pass_id", refreshGeneration.toLong())
            epgDeadlineHit = epgStats.deadlineHit

            val found = HashMap<String, List<IptvChannel>>()
            var lastProgressPublishMs = 0L
            val priorityPoolChanged = programs != priorityPrograms
            val finalMatchStarted = SystemClock.elapsedRealtime()
            games.forEach { game ->
                ensureActive()
                // Batch D3: priority cards only re-match when the pool changed.
                val reusePhase1 = game.id in partition.priorityGameIds && !priorityPoolChanged
                val matchedFeeds = if (reusePhase1) {
                    phase1Feeds[game.id].orEmpty()
                } else {
                    SportsChannelMatcher.matches(
                        game = game,
                        channels = channels,
                        programs = programs,
                        remembered = remembered,
                        rememberedMatchup = rememberedMatchup,
                        channelById = channelById,
                        variants = gameVariants.getValue(game.id),
                        channelIndex = channelIndex
                    )
                }
                tier1.game(gameTraceLabel(game)) {
                    SportsChannelMatcher.traceTier1(
                        game,
                        programs,
                        channelById,
                        gameVariants.getValue(game.id),
                        channelIndex,
                        matchedFeeds,
                    )
                }
                matchedFeeds.takeIf { it.isNotEmpty() }
                    ?.let { feeds ->
                        found[game.id] = feeds
                        val nowMs = SystemClock.elapsedRealtime()
                        if (nowMs - lastProgressPublishMs >= MATCH_PROGRESS_PUBLISH_MS) {
                            lastProgressPublishMs = nowMs
                            _matches.update { it + (game.id to feeds) }
                        }
                    }
            }
            events.forEach { event ->
                ensureActive()
                val reusePhase1 = event.id in partition.priorityEventIds && !priorityPoolChanged
                val matchedFeeds = if (reusePhase1) {
                    phase1Feeds[event.id].orEmpty()
                } else {
                    SportsChannelMatcher.matches(event, channels, programs, remembered, channelById, channelIndex)
                }
                tier1.event(event.name) {
                    SportsChannelMatcher.traceTier1(
                        event,
                        programs,
                        channelById,
                        channelIndex,
                        matchedFeeds,
                    )
                }
                matchedFeeds.takeIf { it.isNotEmpty() }
                    ?.let { feeds ->
                        found[event.id] = feeds
                        val nowMs = SystemClock.elapsedRealtime()
                        if (nowMs - lastProgressPublishMs >= MATCH_PROGRESS_PUBLISH_MS) {
                            lastProgressPublishMs = nowMs
                            _matches.update { it + (event.id to feeds) }
                        }
                    }
            }
            matchLoopAccum += SystemClock.elapsedRealtime() - finalMatchStarted
            val matchMs = matchLoopAccum
            PerfTrace.record("sports.match.match_loop", matchMs)
            val visibleFlips = phase1Feeds.entries.count { (id, feeds) -> found[id] != feeds }
            PerfTrace.recordCount("sports.match.visible_flips", visibleFlips.toLong())
            val seedFlips = seededMap.entries.count { (id, feeds) -> found[id] != feeds }
            PerfTrace.recordCount("sports.match.seed", if (seedApplied) 1L else 0L)
            PerfTrace.recordCount("sports.match.seed_flips", seedFlips.toLong())
            Log.d(
                TAG,
                "SPORTS MATCHES cards=${games.size + events.size} matched=${found.size} " +
                    "programs=${programs.size} feeds=${found.values.sumOf { it.size }}"
            )
            PerfTrace.recordCount("sports.match.cards", (games.size + events.size).toLong())
            PerfTrace.recordCount("sports.match.matched", found.size.toLong())
            PerfTrace.recordCount("sports.match.programs", programs.size.toLong())
            SportsTier1Trace.record { tier1.render() }
            found
        }
        if (!subsetPass) {
            _matches.value = matches
            if (epgFailed) {
                lastMatchKey = null
                lastMatchLineupGeneration = -1
                lastMatchGuideGeneration = -1
            } else {
                lastMatchKey = matchKey
                lastMatchLineupGeneration = lineupGeneration
                lastMatchGuideGeneration = guideAtPassStart
                val seedKey = matchSeedKey(matchKey, playlistChannelsNow, channels, dayAtPassStart)
                if (matches.isEmpty()) {
                    SportsMatchSeed.clear(getApplication())
                } else {
                    val outcome = SportsMatchSeed.save(
                        getApplication(),
                        seedKey,
                        dayAtPassStart,
                        matches,
                        broadcasts = currentBroadcasts,
                    )
                    if (outcome == SportsMatchSeed.SaveOutcome.OVERSIZE) {
                        SportsMatchSeed.clear(getApplication())
                    }
                }
            }
            if (epgDeadlineHit && !epgFailed) {
                // Batch A4: a deadline-truncated pass publishes what it has,
                // and stays re-openable so the late answers reconcile.
                lastMatchKey = null
                lastMatchLineupGeneration = -1
                lastMatchGuideGeneration = -1
            }
            _matchingDone.value = true
            _provisionalCardIds.value = emptySet()
            if (epgDeadlineHit && !reconcile) {
                lateReconcileJob?.cancel()
                lateReconcileJob = viewModelScope.launch {
                    delay(LATE_RECONCILE_DELAY_MS)
                    resolveMatches(_sections.value, reconcile = true)
                }
            }
        } else {
            // A subset pass adds its early results and never files or claims done.
            if (expectedGeneration == null || expectedGeneration == refreshGeneration) {
                _matches.update { it + matches }
            }
        }
    }

    /**
     * The guide index for this lineup and this profile's guide sources, built
     * once and reused until either of them changes.
     *
     * See [guideIndexSourceKey] for why the sources are part of the identity
     * rather than an assumption: the live tick (same lineup, same sources)
     * reuses the first build instead of walking five figures of channels again,
     * while a source added mid-session rebuilds it on the next pass instead of
     * leaving the games only that source carries unmatchable. An empty build is
     * deliberately not cached - a lineup with no guide URL yet, or a read that
     * failed, is worth retrying on the next pass - and [retryLineup], the
     * profile switch and a finished guide import each drop it.
     *
     * Answers a [Result] rather than the map, because the pass has to tell a
     * build that FAILED from one that found nothing: only the failure re-opens
     * the pass (see `resolveMatches`, 2026-12-01, audit finding 4). A lineup
     * with no guide URL returns an empty index WITHOUT throwing, and that is a
     * genuinely-empty build - filing its key is right, and re-running the whole
     * pass for it every 30 seconds would re-blink "Finding channel…" on every
     * card for nothing. So the failure is the THROW, never the emptiness.
     */
    private suspend fun cachedGuideIndex(channels: List<IptvChannel>): Result<Map<String, IptvChannel>> {
        val epgUrls = allEpgUrls()
        val sourceKey = epgUrls.joinToString("\n")
        if (guideIndexSourceKey == sourceKey) {
            guideIndexCache?.let { return Result.success(it) }
        }
        val emptyKey = "$sourceKey|${epgGuideStampKey()}|${currentSportsProfileIdentity()}|" +
            channels.size
        if (guideIndexEmptyKey == emptyKey) return Result.success(emptyMap())
        val built = runCatchingCancellable { guideChannelIndex(channels, epgUrls) }
        if (built.isFailure) return built
        val index = built.getOrDefault(emptyMap())
        if (index.isNotEmpty()) {
            guideIndexCache = index
            guideIndexSourceKey = sourceKey
            guideIndexEmptyKey = null
        } else {
            // Batch B2: an empty build is cached for this guide stamp and
            // lineup, so passes do not rebuild it until the guide changes.
            guideIndexEmptyKey = emptyKey
        }
        return built
    }

    /**
     * The profile's lineup: every configured playlist, from the CACHE.
     *
     * From the cache, not the network, for the same reason the guide's own
     * restore is: the hub is opened on a whim from Live TV, and a screen that
     * spends a minute downloading an M3U before it can tell you the Yankees are
     * on is worse than one that says "not in your playlist" until the next
     * guide load refreshes the cache.
     *
     * Read once per ViewModel and kept: on a large provider playlist this is a
     * paged read of tens of thousands of rows.
     */
    private suspend fun channelsOrEmpty(): List<IptvChannel> {
        playlistChannels?.let { return it }
        // The read caches its own result (see [readPlaylistChannels]) - which is
        // what makes the prewarm share it with the matching pass instead of
        // reading the playlist twice.
        val read = channelsJob ?: startLineupRead()
        val channels = read.await()
        // An EMPTY read is not a result worth keeping. [readPlaylistChannels]
        // publishes nothing when it finds nothing, and the read deliberately
        // does not hold an empty result either - so the completed deferred was
        // answering every later pass with the same empty list for the rest of
        // the session. That is what made a playlist which arrived after the hub
        // opened (the guide loading it in the background) invisible until the
        // viewer pressed LOAD LINEUP. Dropped here, so the next pass reads
        // again, which is what the read's own comment always claimed.
        if (channels.isEmpty() && channelsJob === read) channelsJob = null
        return channels
    }

    /** Starts the lineup read if none is in flight, and returns that read. */
    private fun startLineupRead(): Deferred<List<IptvChannel>> {
        // Stamped HERE, on the caller's thread rather than inside the coroutine:
        // the order two reads are STARTED in is what the write guard orders them
        // by, and an `async` body does not run until its dispatcher does.
        val generation = ++lineupGeneration
        return viewModelScope.async(Dispatchers.IO) {
            // A failed read degrades to an empty lineup, exactly as the
            // synchronous version did: the hub then says it has no lineup to
            // match against (see [LineupStatus.MISSING]) rather than failing the
            // pass. It is NOT cached, so the next pass reads again - and a read
            // that was CANCELLED (retryLineup) is not a failure at all:
            // [runCatchingCancellable] rethrows the cancellation, so it never
            // reaches the degrade path.
            runCatchingCancellable { readPlaylistChannels(generation) }
                .getOrDefault(emptyList())
        }.also { channelsJob = it }
    }

    /**
     * Starts the lineup read early. See [channelsJob]; a no-op when one is
     * already in flight or the playlist is already in hand.
     */
    private fun prewarmLineup() {
        if (channelsJob != null || playlistChannels != null) return
        startLineupRead()
    }

    /**
     * The paged lineup read: the cache, not the network, and merged in the order
     * the playlists are configured. See [channelsOrEmpty] for why it comes from
     * the cache, and the guide's own loading for why extra playlists get their
     * channel ids namespaced.
     */
    private suspend fun readPlaylistChannels(generation: Int): List<IptvChannel> {
        val entries = playlistUrlsOf(
            playlistUrl = prefs.getString(KEY_PLAYLIST_URL, ""),
            extraPlaylistUrls = prefs.getString(KEY_EXTRA_PLAYLIST_URLS, "")
        )
        if (entries.isEmpty()) return emptyList()

        val loaded = withContext(Dispatchers.IO) {
            entries.mapNotNull { entry ->
                val parts = entry.split('|', limit = 2)
                val url = parts[0].trim()
                val name = parts.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
                if (url.isBlank()) return@mapNotNull null
                val playlist = runCatchingCancellable {
                    iptv.loadCachedPlaylist(url, name)
                }.getOrNull() ?: return@mapNotNull null
                url to playlist
            }
        }
        if (loaded.isEmpty()) return emptyList()

        // Extra playlists get their channel ids namespaced exactly as the guide
        // merges them (see IptvViewModel), so two providers both emitting
        // "channel_1" cannot collide - and a channel the hub launches carries
        // the same id the guide would have launched it with.
        //
        // The rule is "the PRIMARY playlist's ids stay raw; every extra is
        // namespaced", not "the first entry stays raw": a profile with no
        // primary playlist (the free-lineup shape) owns extras only, and its
        // channels must carry the ids the guide already gives them - numbered
        // by POSITION, adding a primary later would renumber them.
        val primaryUrl = prefs.getString(KEY_PLAYLIST_URL, "").orEmpty()
            .substringBefore('|')
            .trim()
        val merged = ArrayList<IptvChannel>()
        loaded.forEach { (url, playlist) ->
            if (primaryUrl.isNotEmpty() && url.equals(primaryUrl, ignoreCase = true)) {
                merged += playlist.channels
            } else {
                val ns = (url.hashCode().toUInt() and 0xFFFFFFu).toString(16)
                merged += playlist.channels.map { channel ->
                    if (channel.id.isBlank()) channel else channel.copy(id = "x$ns:${channel.id}")
                }
            }
        }
        val distinct = merged.distinctBy { it.id }
        // Only the NEWEST read may publish. [retryLineup] cancels the read it
        // replaces, but a coroutine already past its last suspension point still
        // runs to this line: without the generation check it would write the
        // pre-retry lineup AFTER the fresh read had written its own, which is the
        // clobber the retry exists to avoid (see [lineupGeneration]).
        if (generation == lineupGeneration && distinct.isNotEmpty()) {
            playlistChannels = distinct
        }
        Log.d(TAG, "SPORTS LINEUP channels=${distinct.size} playlists=${loaded.size}")
        return distinct
    }

    private suspend fun guideChannelIndex(
        channels: List<IptvChannel>,
        epgUrls: List<String>,
    ): Map<String, IptvChannel> {
        if (epgUrls.isEmpty()) return emptyMap()
        // One shared builder for the hub and the app-scoped warmer, so an
        // adopted guide index is byte-for-byte the one this pass would build.
        val playlistUrl = prefs.getString(KEY_PLAYLIST_URL, "").orEmpty().substringBefore('|').trim()
        return buildSportsGuideIndex(iptv, channels, epgUrls, TAG, playlistUrl)
    }

    /**
     * The pass's normalized channel index and id map, reused across passes
     * until the lineup generation, profile/kids identity, or exact visible id
     * list changes (Batch A1).
     */
    private fun cachedChannelArtifacts(
        channels: List<IptvChannel>,
    ): Pair<SportsChannelMatcher.ChannelIndex, Map<String, IptvChannel>> {
        val identity = currentSportsProfileIdentity()
        val cachedIndex = channelIndexCache
        val cachedById = channelIndexCacheById
        val cachedIds = channelIndexCacheVisibleIds
        val reusable = cachedIndex != null &&
            cachedById != null &&
            cachedIds != null &&
            channelIndexCacheLineupGeneration == lineupGeneration &&
            channelIndexCacheProfileIdentity == identity &&
            cachedIds.size == channels.size &&
            cachedIds.indices.all { cachedIds[it] == channels[it].id }
        if (reusable) return cachedIndex!! to cachedById!!
        val index = SportsChannelMatcher.ChannelIndex.of(channels)
        val byId = channels.associateBy { it.id }
        channelIndexCache = index
        channelIndexCacheById = byId
        channelIndexCacheLineupGeneration = lineupGeneration
        channelIndexCacheProfileIdentity = identity
        channelIndexCacheVisibleIds = channels.map { it.id }
        return index to byId
    }

    /**
     * A game as the tier-1 ledger names it: the matchup, which is what a guide
     * titles ("Jets @ Lightning").
     */
    private fun gameTraceLabel(game: SportsGame): String =
        "${teamTraceLabel(game.away)} @ ${teamTraceLabel(game.home)}"

    private fun teamTraceLabel(team: SportsTeam): String =
        team.shortName?.takeIf { it.isNotBlank() } ?: team.displayName

    /**
     * The two teams' abbreviations, for the guides that title a game by them.
     *
     * Both are required, and the pair is what makes a two-letter term safe: the
     * search asks for the two TOGETHER, so "tb" alone never pulls the guide's
     * back catalog into the candidate pool - and the matcher still has to find
     * both sides in the row before a card may play it.
     */
    private fun abbreviationSearchTerms(game: SportsGame): List<String> =
        listOf(game.away, game.home).mapNotNull { team ->
            team.abbreviation.trim().lowercase()
                .takeIf { it.length >= MIN_ABBREV_SEARCH_TERM_LENGTH }
        }

    /**
     * The one word to search a team by.
     *
     * The feed's OWN short name first, because that is the name a guide titles a
     * game with: "Washington" for the Washington Huskies (the full name's last
     * word is "Huskies"), "Leeds" for Leeds United ("United"), "White Sox" for
     * the Chicago White Sox. Reading only the last word of the full name left
     * whole sports - college football and basketball, every soccer league - with
     * NO EPG candidates at all, so those games could only ever match on the
     * feed's own broadcast name and read "Not in your playlist" over a guide
     * that was carrying them on half a dozen channels.
     *
     * The LAST token of the short name, not the whole string: the lookup is an
     * AND across the two teams, so every extra word narrows it, and the last
     * token is the distinctive one ("White Sox" -> "sox", "Iowa State" ->
     * "state", "Aston Villa" -> "villa"). A broad term costs nothing but a
     * wider candidate set - the matcher still has to find BOTH sides in the row
     * before a card may play it.
     *
     * Falls back to the last word of the full name - which is what every US
     * league's short name is anyway - and then to the abbreviation, for a feed
     * (or an athlete) that carries no short name at all. Null when there is
     * nothing worth searching for.
     */
    private fun titleSearchTerm(team: SportsTeam): String? {
        val shortToken = team.shortName
            .orEmpty()
            .trim()
            .split(' ')
            .lastOrNull { it.length >= MIN_SEARCH_TERM_LENGTH }
        if (shortToken != null) return shortToken

        val lastWord = team.displayName
            .trim()
            .split(' ')
            .lastOrNull { it.isNotBlank() }
            .orEmpty()
            .trim()
        return when {
            lastWord.length >= MIN_SEARCH_TERM_LENGTH -> lastWord
            team.abbreviation.length >= MIN_SEARCH_TERM_LENGTH -> team.abbreviation
            else -> null
        }
    }

    private fun allEpgUrls(): List<String> = sportsEpgUrls(prefs)

    /** Guide identity for the EPG answer memo: a new import stamp invalidates it. */
    private fun epgGuideStampKey(): String {
        val app = getApplication<Application>()
        return allEpgUrls().joinToString("\n") { url -> "$url#${GuideImportStamp.of(app, url)}" }
    }

    /** Records the FTS/LIKE split and budget diagnostics from one EPG batch. */
    private fun recordEpgSplitStats(prefix: String, stats: EpgTermLookup.Stats) {
        PerfTrace.record("${prefix}epg_fts_ms", stats.ftsMs)
        PerfTrace.record("${prefix}epg_like_ms", stats.likeMs)
        PerfTrace.recordCount("${prefix}epg_fts_calls", stats.ftsCalls.toLong())
        PerfTrace.recordCount("${prefix}epg_fts_hits", stats.ftsHits.toLong())
        PerfTrace.recordCount("${prefix}epg_fts_empty", stats.ftsEmpty.toLong())
        PerfTrace.recordCount("${prefix}epg_like_calls", stats.likeCalls.toLong())
        PerfTrace.recordCount("${prefix}epg_like_hits", stats.likeHits.toLong())
        PerfTrace.recordCount("${prefix}epg_like_empty", stats.likeEmpty.toLong())
        PerfTrace.recordCount("${prefix}epg_memo", stats.memoHits.toLong())
        PerfTrace.recordCount("${prefix}epg_slowest_ms", stats.slowestMs)
        PerfTrace.recordCount("${prefix}epg_budget_exhausted", if (stats.budgetExhausted) 1L else 0L)
        PerfTrace.recordCount("${prefix}epg_deadline", if (stats.deadlineHit) 1L else 0L)
        PerfTrace.recordCount(
            "${prefix}epg_slowest_stage_like",
            if (stats.slowestStage == "like") 1L else 0L
        )
    }

    /**
     * A ceiling on indexed EPG lookups for one matching pass, per kind of card.
     *
     * Games and tournaments each get one, rather than a single counter both draw
     * from: it is one index, but it is not one queue of equally-placed work - the
     * games are always asked first, so a shared ceiling turned the games' size
     * into the tournaments' coverage (deep dive F2). Within each, the questions
     * are ordered fairly across leagues (see [epgMatchupOrder]), so a reached
     * ceiling trims depth instead of cutting off whichever leagues came last.
     * A safety net rather than an allowance (see [MAX_EPG_LOOKUPS]).
     */
    private enum class EpgQuestionKind { GAME, TOURNAMENT }

    private data class PlannedEpgQuestion(
        val order: Int,
        val kind: EpgQuestionKind,
        val priority: Boolean,
        val game: SportsGame?,
        val event: TournamentEvent?,
        val label: String,
        val terms: List<String>,
        val abbreviationTerms: List<String>?,
    )

    private data class EpgPlan(
        val questions: List<PlannedEpgQuestion>,
        val priorityQuestions: List<PlannedEpgQuestion>,
        val restQuestions: List<PlannedEpgQuestion>,
        val byGameKey: Map<String, PlannedEpgQuestion>,
        val byEventKey: Map<String, PlannedEpgQuestion>,
    ) {
        companion object {
            val EMPTY = EpgPlan(
                questions = emptyList(),
                priorityQuestions = emptyList(),
                restQuestions = emptyList(),
                byGameKey = emptyMap(),
                byEventKey = emptyMap(),
            )
        }
    }

    /**
     * Decides every EPG question, in order, before any query runs (Batch C1).
     * Priority cards claim budget first, then the rest in round-robin order;
     * separate game/tournament ceilings hold across both phases.
     */
    private fun planEpgQuestions(
        priorityGames: List<SportsGame>,
        restGames: List<SportsGame>,
        priorityEvents: List<TournamentEvent>,
        restEvents: List<TournamentEvent>,
        gamesBudget: EpgLookups,
        tournamentsBudget: EpgLookups,
    ): EpgPlan {
        val questions = ArrayList<PlannedEpgQuestion>()
        val priorityQuestions = ArrayList<PlannedEpgQuestion>()
        val restQuestions = ArrayList<PlannedEpgQuestion>()
        val byGameKey = LinkedHashMap<String, PlannedEpgQuestion>()
        val byEventKey = LinkedHashMap<String, PlannedEpgQuestion>()
        val askedGames = HashSet<String>()
        val askedEvents = HashSet<String>()
        var order = 0

        fun addGame(game: SportsGame, priority: Boolean) {
            if (game.state == GameState.FINAL) return
            val terms = listOf(game.away, game.home).mapNotNull(::titleSearchTerm)
            if (terms.size < 2) return
            val key = terms.sorted().joinToString("|")
            if (!askedGames.add(key)) return
            if (!gamesBudget.take()) return
            val question = PlannedEpgQuestion(
                order = order++,
                kind = EpgQuestionKind.GAME,
                priority = priority,
                game = game,
                event = null,
                label = gameTraceLabel(game),
                terms = terms,
                abbreviationTerms = abbreviationSearchTerms(game),
            )
            questions += question
            if (priority) priorityQuestions += question else restQuestions += question
            byGameKey[key] = question
        }

        fun addEvent(event: TournamentEvent, priority: Boolean) {
            if (event.state == GameState.FINAL) return
            val terms = SportsChannelMatcher.words(event.name)
            if (terms.isEmpty()) return
            val key = terms.joinToString("|")
            if (!askedEvents.add(key)) return
            if (!tournamentsBudget.take()) return
            val question = PlannedEpgQuestion(
                order = order++,
                kind = EpgQuestionKind.TOURNAMENT,
                priority = priority,
                game = null,
                event = event,
                label = event.name,
                terms = terms,
                abbreviationTerms = null,
            )
            questions += question
            if (priority) priorityQuestions += question else restQuestions += question
            byEventKey[key] = question
        }

        priorityGames.forEach { addGame(it, priority = true) }
        epgMatchupOrder(restGames.filter { it.state != GameState.FINAL })
            .forEach { addGame(it, priority = false) }
        priorityEvents.forEach { addEvent(it, priority = true) }
        restEvents.filter { it.state != GameState.FINAL }
            .forEach { addEvent(it, priority = false) }

        return EpgPlan(
            questions = questions,
            priorityQuestions = priorityQuestions,
            restQuestions = restQuestions,
            byGameKey = byGameKey,
            byEventKey = byEventKey,
        )
    }

    /** Assembles one phase's programs in deterministic question order. */
    private fun buildQuestionPrograms(
        questions: List<PlannedEpgQuestion>,
        outcomes: Map<Int, EpgTermLookup.StagedHit>,
        guideIndex: Map<String, IptvChannel>,
    ): List<MatcherProgram> {
        val out = LinkedHashMap<String, MatcherProgram>()
        questions.forEach { question ->
            val staged = outcomes[question.order] ?: return@forEach
            staged.hit.rows.forEach { row ->
                val channel = guideIndex[row.channelId] ?: return@forEach
                out.putIfAbsent(
                    "${channel.id}|${row.startUtcMillis}|${row.title}",
                    MatcherProgram(
                        channelId = channel.id,
                        title = row.title,
                        startMs = row.startUtcMillis,
                        endMs = row.endUtcMillis,
                        description = row.description,
                    )
                )
            }
        }
        return out.values.toList()
    }

    /**
     * The canonical full pool and tier-1 ledger, assembled in the exact order
     * the serial pass used: round-robin games then tournaments. Completion
     * order from the parallel lookups never reaches here.
     */
    private fun buildCanonicalPrograms(
        plan: EpgPlan,
        outcomes: Map<Int, EpgTermLookup.StagedHit>,
        guideIndex: Map<String, IptvChannel>,
        games: List<SportsGame>,
        events: List<TournamentEvent>,
        ledger: SportsTier1Ledger,
    ): List<MatcherProgram> {
        val out = LinkedHashMap<String, MatcherProgram>()
        val emptyHit = EpgTermLookup.StagedHit(EpgTermLookup.Hit(emptyList(), false), 0)
        val askedGameKeys = HashSet<String>()
        epgMatchupOrder(games.filter { it.state != GameState.FINAL })
            .forEach { game ->
                val terms = listOf(game.away, game.home).mapNotNull(::titleSearchTerm)
                if (terms.size < 2) {
                    ledger.notAsked(gameTraceLabel(game), TIER1_UNASKED_TERMS)
                    return@forEach
                }
                val key = terms.sorted().joinToString("|")
                if (!askedGameKeys.add(key)) return@forEach
                val question = plan.byGameKey[key]
                if (question == null) {
                    ledger.notAsked(gameTraceLabel(game), TIER1_UNASKED_CEILING)
                    return@forEach
                }
                val staged = outcomes[question.order] ?: emptyHit
                val rows = staged.hit.rows
                val drops = ArrayList<Tier1Drop>()
                rows.forEach { row ->
                    val channel = guideIndex[row.channelId]
                    if (channel == null) {
                        drops += Tier1Drop(TIER1_GATE_GUIDE_INDEX, row.channelId, row.title)
                        return@forEach
                    }
                    out.putIfAbsent(
                        "${channel.id}|${row.startUtcMillis}|${row.title}",
                        MatcherProgram(
                            channelId = channel.id,
                            title = row.title,
                            startMs = row.startUtcMillis,
                            endMs = row.endUtcMillis,
                            description = row.description,
                        )
                    )
                }
                ledger.matchup(
                    label = gameTraceLabel(game),
                    terms = terms,
                    rows = rows.size,
                    kept = rows.size - drops.size,
                    fallback = staged.hit.fallback,
                    drops = drops,
                )
            }
        val askedEventKeys = HashSet<String>()
        events.filter { it.state != GameState.FINAL }.forEach { event ->
            val terms = SportsChannelMatcher.words(event.name)
            if (terms.isEmpty()) {
                ledger.notAsked(event.name, TIER1_UNASKED_TERMS)
                return@forEach
            }
            val key = terms.joinToString("|")
            if (!askedEventKeys.add(key)) return@forEach
            val question = plan.byEventKey[key]
            if (question == null) {
                ledger.notAsked(event.name, TIER1_UNASKED_CEILING)
                return@forEach
            }
            val staged = outcomes[question.order] ?: emptyHit
            val rows = staged.hit.rows
            val drops = ArrayList<Tier1Drop>()
            rows.forEach { row ->
                val channel = guideIndex[row.channelId]
                if (channel == null) {
                    drops += Tier1Drop(TIER1_GATE_GUIDE_INDEX, row.channelId, row.title)
                    return@forEach
                }
                out.putIfAbsent(
                    "${channel.id}|${row.startUtcMillis}|${row.title}",
                    MatcherProgram(
                        channelId = channel.id,
                        title = row.title,
                        startMs = row.startUtcMillis,
                        endMs = row.endUtcMillis,
                        description = row.description,
                    )
                )
            }
            ledger.matchup(
                label = event.name,
                terms = terms,
                rows = rows.size,
                kept = rows.size - drops.size,
                fallback = false,
                drops = drops,
            )
        }
        return out.values.toList()
    }

    private class EpgLookups(private val max: Int) {
        private var used = 0

        /** Reserves a lookup when one is left; false means the ceiling is reached. */
        fun take(): Boolean {
            if (used >= max) return false
            used++
            return true
        }
    }

    private companion object {
        const val TAG = "SPORTS_HUB"

        /** This tick's name in the diagnostics paste (see [PollerRegistry]). */
        const val POLLER = "sports-hub"

        /** The IPTV store the playlist and guide URLs live in. */
        const val GuideFilesPrefs = "iptv_prefs"

        const val KEY_PLAYLIST_URL = "playlist_url"
        const val KEY_EXTRA_PLAYLIST_URLS = "extra_playlist_urls"
        const val KEY_EPG_URL = "epg_url"
        const val KEY_EXTRA_EPG_URLS = "extra_epg_urls"

        /** Rows per matchup from the indexed title search. */
        const val EPG_SEARCH_LIMIT = 60

        /** Batch A4: one EPG batch cannot hold the matching pass past this. */
        const val EPG_STAGE_DEADLINE_MS = 15_000L

        /** Batch A4: delay before the reconcile pass after a deadline cut. */
        const val LATE_RECONCILE_DELAY_MS = 2_000L

        /** Batch C2: one league fetch cannot hold the full pass past this. */
        const val LEAGUE_FETCH_TIMEOUT_MS = 12_000L

        /** Batch C2: lower-priority league launches are staggered behind these. */
        const val LEAGUE_STAGGER_MS = 120L
        const val MAX_LEAGUE_STAGGER_MS = 1_200L

        /**
         * Ceiling on the indexed EPG lookups one pass makes, per kind of card.
         *
         * Each lookup is an indexed FTS query the size of a handful of rows, and
         * a matchup is asked once however many cards it covers, so a full slate
         * (every league enabled, college football on) normally sits well under
         * this. It is a safety net, not an allowance: what it must never do is
         * decide WHICH leagues are covered, which is why the questions are
         * ordered round-robin across leagues (see [epgMatchupOrder]) and why
         * tournaments do not draw from the games' counter (see [EpgLookups]).
         */
        const val MAX_EPG_LOOKUPS = 200

        /**
         * Minimum gap between progressive match publishes inside one pass.
         * 120 ms keeps the card flip visibly immediate while turning a 40-60 s
         * slate from dozens of root recompositions into a handful per second.
         */
        const val MATCH_PROGRESS_PUBLISH_MS = 120L

        /** A term shorter than this matches too much of the guide to be useful. */
        const val MIN_SEARCH_TERM_LENGTH = 3

        /**
         * The floor for an ABBREVIATION used as a search term.
         *
         * Two, not [MIN_SEARCH_TERM_LENGTH]: "TB" and "LA" are exactly the
         * forms a guide uses in a title like "MIN @ TB", and they are only
         * ever searched as a two-team pair - the matcher still has to find
         * both of them in the row.
         */
        const val MIN_ABBREV_SEARCH_TERM_LENGTH = 2
    }
}
