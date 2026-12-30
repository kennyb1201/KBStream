package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kennyb1201.kbstream.data.iptv.FreeLineup
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.ui.iptv.IptvViewModel
import com.kennyb1201.kbstream.data.sports.EspnGameSummary
import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.Leader
import com.kennyb1201.kbstream.data.sports.PointsColumn
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsLeague
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.SportsTeam
import com.kennyb1201.kbstream.data.sports.StandingEntry
import com.kennyb1201.kbstream.data.sports.StandingGroup
import com.kennyb1201.kbstream.data.sports.TournamentEvent
import com.kennyb1201.kbstream.data.sports.involvesFavorite
import com.kennyb1201.kbstream.data.sports.pointsCell
import com.kennyb1201.kbstream.data.sports.standingsTeam
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.components.rememberUse24HourClock
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.logoArt
import com.kennyb1201.kbstream.ui.components.rememberLogoRequest
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.touch.MobileStatusTone
import com.kennyb1201.kbstream.ui.sports.GameDetailRow
import com.kennyb1201.kbstream.ui.sports.LeagueSection
import com.kennyb1201.kbstream.ui.sports.LeagueView
import com.kennyb1201.kbstream.ui.sports.LineupStatus
import com.kennyb1201.kbstream.ui.sports.PARTIAL_SLATE_NOTE
import com.kennyb1201.kbstream.ui.sports.SportsDayRules
import com.kennyb1201.kbstream.ui.sports.SportsDetailRules
import com.kennyb1201.kbstream.ui.sports.SportsFinalWindowRules
import com.kennyb1201.kbstream.ui.sports.SportsGameOrder
import com.kennyb1201.kbstream.ui.sports.SportsHubViewModel
import com.kennyb1201.kbstream.ui.sports.SportsLiveTabRules
import com.kennyb1201.kbstream.ui.sports.SportsReopenRules
import com.kennyb1201.kbstream.ui.sports.SportsText
import com.kennyb1201.kbstream.ui.sports.SportsTeamScheduleRules
import com.kennyb1201.kbstream.ui.sports.TeamScheduleState
import com.kennyb1201.kbstream.ui.sports.SportsSearchRules
import com.kennyb1201.kbstream.ui.sports.SportsStandingsLayout
import com.kennyb1201.kbstream.ui.sports.StandingsSplit
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBOnAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import com.kennyb1201.kbstream.ui.theme.InterFamily
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch

/** Frames the expanded search field's focus claim will wait for its node. */
private const val SEARCH_FOCUS_ATTEMPTS = 12

/*
 * The sports hub, for a finger.
 *
 * Same activity-scoped [SportsHubViewModel] as the TV page, so the enabled
 * leagues, the tab order, the follow set, the 30-second poll, the standings
 * cache and the channel memory are one set of facts for both form factors. What
 * changes is the shape:
 *
 *  - The league tabs and the search field are one row each at the top; the slate
 *    below scrolls as a single column (a phone has no room for two cards, and a
 *    live card was already full-width on TV).
 *  - A tap opens the card's own sheet - the same matchup, stats, venue rows,
 *    leaders and backup feeds the TV sheet shows - with WATCH pinned at the
 *    bottom; a long press opens the follow dialog, exactly as on the D-pad.
 *  - The leagues panel and the follow dialog become ordinary dialogs, since
 *    both are already modal on TV.
 *
 * The rules are imported, not re-derived: [SportsDetailRules] for every string
 * the card and the sheet share, [SportsGameOrder] for the favourites-first
 * partition, [SportsSearchRules] for what the field searches, [SportsReopenRules]
 * for the return-from-the-player sheet, [SportsStandingsLayout] for the table's
 * columns. A phone slate therefore means exactly what a TV slate means.
 */

@Composable
fun SportsHubScreenMobile(
    viewModel: SportsHubViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onPlayChannels: (gameId: String?, tournamentId: String?, List<IptvChannel>) -> Unit =
        { _, _, _ -> },
    initialDetailGameId: String? = null,
    initialDetailTournamentId: String? = null,
) {
    val enabled by viewModel.enabledLeagues.collectAsStateWithLifecycle()
    val leagueOrder by viewModel.leagueOrder.collectAsStateWithLifecycle()
    val sections by viewModel.sections.collectAsStateWithLifecycle()
    val selectedPath by viewModel.selectedLeaguePath.collectAsStateWithLifecycle()
    // Which day the chips are on (Sports M2).
    val selectedDay by viewModel.selectedDay.collectAsStateWithLifecycle()
    val matches by viewModel.matches.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val sectionsPending by viewModel.sectionsPending.collectAsStateWithLifecycle()
    val favoriteKeys by viewModel.favoriteTeamKeys.collectAsStateWithLifecycle()
    val favoritesSection by viewModel.favoritesSection.collectAsStateWithLifecycle()
    val liveSection by viewModel.liveSection.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val refreshFailedOverData by viewModel.refreshFailedOverData.collectAsStateWithLifecycle()
    val leagueView by viewModel.view.collectAsStateWithLifecycle()
    val standings by viewModel.standings.collectAsStateWithLifecycle()
    val standingsLoading by viewModel.standingsLoading.collectAsStateWithLifecycle()
    val standingsFailed by viewModel.standingsFailed.collectAsStateWithLifecycle()
    // A league that publishes both tables offers the switch above them (see
    // StandingsSplit; only the NFL, NBA, MLB and NHL do).
    val standingsSplit by viewModel.standingsSplit.collectAsStateWithLifecycle()
    val divisionStandings by viewModel.divisionStandings.collectAsStateWithLifecycle()
    val divisionStandingsLoading by viewModel.divisionStandingsLoading.collectAsStateWithLifecycle()
    val divisionStandingsFailed by viewModel.divisionStandingsFailed.collectAsStateWithLifecycle()
    val gameReminders by viewModel.gameReminders.collectAsStateWithLifecycle()
    val editingLocked by viewModel.editingLocked.collectAsStateWithLifecycle()
    val profileRevision by viewModel.profileRevision.collectAsStateWithLifecycle()
    // The per-game reminders (audit: sports F3).
    val gameReminderRequests by viewModel.gameReminderRequests.collectAsStateWithLifecycle()
    val lineupStatus by viewModel.lineupStatus.collectAsStateWithLifecycle()
    val matchingDone by viewModel.matchingDone.collectAsStateWithLifecycle()
    val detailSummary by viewModel.detailSummary.collectAsStateWithLifecycle()
    // The open team sheet's season (Sports M2's second half).
    val teamSchedule by viewModel.teamSchedule.collectAsStateWithLifecycle()
    val lineupMissing = lineupStatus == LineupStatus.MISSING

    val leagues = remember(enabled, leagueOrder) { SportsLeagues.enabled(enabled, leagueOrder) }
    val tabs = remember(leagues) { listOf(SportsLeagues.FAVORITES, SportsLeagues.LIVE) + leagues }

    // The same fresh-hub default as the TV page: the viewer's own teams when
    // they follow anyone, the first enabled league otherwise. Keyed on the tabs
    // alone, so a star toggled while the hub is open cannot move the selection.
    LaunchedEffect(tabs) {
        val current = selectedPath
        if (current == null || tabs.none { it.path == current }) {
            if (favoriteKeys.isNotEmpty()) {
                viewModel.selectLeague(SportsLeagues.FAVORITES.path)
            } else {
                leagues.firstOrNull()?.let { viewModel.selectLeague(it.path) }
            }
        }
    }

    // Seeded from the ViewModel's memory of where the hub was left, because the
    // player is a Screen in this activity and opening a game disposes this page.
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = viewModel.hubScrollIndex,
        initialFirstVisibleItemScrollOffset = viewModel.hubScrollOffset
    )
    val scrollScope = rememberCoroutineScope()

    // Entering a league starts at THAT league's top - the rule the TV hub
    // already applies, and the one thing the phone page was missing. One list
    // state is shared by every tab, so switching NFL -> NHL in place opened the
    // new slate at the old one's offset, which is an index into a different
    // list; and a fresh entry with live games in hand starts at the top too,
    // because "where I was reading" is stale when the slate is in play. The
    // first composition is exempt so the ViewModel's restore above still wins.
    var lastLeaguePath by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedPath) {
        val path = selectedPath
        val switched = lastLeaguePath != null && lastLeaguePath != path
        val freshWithLive = lastLeaguePath == null &&
            sections.firstOrNull { it.league.path == path }
                ?.games.orEmpty().any { it.state == GameState.LIVE }
        lastLeaguePath = path
        if (switched || freshWithLive) listState.scrollToItem(0)
    }

    DisposableEffect(Unit) {
        viewModel.resumeLivePoll()
        onDispose {
            viewModel.closeDetail()
            viewModel.rememberHubScroll(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset
            )
            viewModel.pauseLivePoll()
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    // The field is behind the header's magnifier (spec 2026-11-18, "Sports Hub
    // header goes icon-only"), exactly as on TV: collapsed, it takes no room and
    // filters nothing.
    var searchExpanded by remember { mutableStateOf(false) }
    val searchFieldFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var detailGame by remember { mutableStateOf<SportsGame?>(null) }
    var detailTournament by remember { mutableStateOf<TournamentEvent?>(null) }
    var favoriteEditor by remember { mutableStateOf<SportsGame?>(null) }
    var showFavoritesManager by remember { mutableStateOf(false) }
    var showReminders by remember { mutableStateOf(false) }
    var showLeagues by remember { mutableStateOf(false) }

    var reopenConsumed by remember(initialDetailGameId, initialDetailTournamentId) {
        mutableStateOf(false)
    }
    LaunchedEffect(initialDetailGameId, initialDetailTournamentId, sections) {
        if (reopenConsumed) return@LaunchedEffect
        val game = SportsReopenRules.game(sections, initialDetailGameId)
        val tournament = SportsReopenRules.tournament(sections, initialDetailTournamentId)
        if (game != null || tournament != null) {
            detailGame = game
            detailTournament = tournament
            reopenConsumed = true
        }
    }

    // A profile switch resets every piece of screen-local state too.
    var seenProfileRevision by remember { mutableStateOf(profileRevision) }
    LaunchedEffect(profileRevision) {
        if (profileRevision == seenProfileRevision) return@LaunchedEffect
        seenProfileRevision = profileRevision
        favoriteEditor = null
        detailGame = null
        detailTournament = null
        showLeagues = false
        searchQuery = ""
        searchExpanded = false
        reopenConsumed = true
        listState.scrollToItem(0)
    }

    val sheetOpen = detailGame != null || detailTournament != null

    // The sheet draws the game the POLL last reported, not the instance it was
    // opened with: held, its score and status froze at open time while the stats
    // under them kept updating (the TV sheet's own bug, and the same fix). The
    // tapped snapshot is the fallback for a game that has left the slate.
    val sheetGame: SportsGame? = remember(detailGame?.id, sections) {
        val open = detailGame ?: return@remember null
        sections.asSequence()
            .flatMap { it.games.asSequence() }
            .firstOrNull { it.id == open.id }
            ?: open
    }
    val sheetTournament: TournamentEvent? = remember(detailTournament?.id, sections) {
        val open = detailTournament ?: return@remember null
        sections.asSequence()
            .flatMap { it.tournaments.asSequence() }
            .firstOrNull { it.id == open.id }
            ?: open
    }

    // The sheet's fetch policy, exactly as on TV: a live game's summary is read
    // while its sheet is open, and closing it stops the tick.
    LaunchedEffect(detailGame) {
        val open = detailGame
        if (open == null) viewModel.closeDetail() else viewModel.openDetail(open)
    }

    // The phone's Back ladder inside the search: a query is a view of the hub,
    // so Back returns to the full slate, and a field with no query collapses
    // back to the magnifier before Back leaves the screen. The dialogs handle
    // their own dismissal (a Dialog consumes Back).
    BackHandler(enabled = searchExpanded) {
        if (searchQuery.isNotEmpty()) searchQuery = "" else searchExpanded = false
    }

    // Expanding the field moves focus into it and raises the keyboard: the
    // press that revealed it should be the press that starts typing. The claim
    // is retried across frames because the field's node attaches a frame after
    // it is composed (the same retry the TV hub makes for its expanded field).
    LaunchedEffect(searchExpanded) {
        if (!searchExpanded) return@LaunchedEffect
        var landed = false
        var attempts = 0
        while (!landed && attempts < SEARCH_FOCUS_ATTEMPTS) {
            landed = runCatching { searchFieldFocus.requestFocus() }
                .getOrDefault(false)
            if (!landed) awaitFrame()
            attempts++
        }
        if (landed) keyboardController?.show()
    }

    MobileTheme {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                SportsHeaderMobile(
                    onBack = onBack,
                    onSearchClick = { searchExpanded = true },
                    searchActive = searchQuery.isNotEmpty(),
                    onLeaguesClick = { if (!editingLocked) showLeagues = true },
                    onRefreshClick = { viewModel.refresh(force = true) },
                    showLeaguesButton = !editingLocked
                )

                if (leagues.isEmpty()) {
                    SportsStatusMobile(
                        title = stringResource(R.string.sports_no_leagues_enabled),
                        message = stringResource(R.string.sports_turn_on_a_league_to_see_its),
                        actionLabel = if (editingLocked) null else stringResource(R.string.sports_choose_leagues),
                        onAction = if (editingLocked) null else ({ showLeagues = true }),
                        modifier = Modifier.fillMaxSize()
                    )
                    return@Column
                }

                // The day chips, above the league tabs (spec audit 2026-11-18,
                // Sports M2): the phone was today-only in exactly the way the TV
                // was, and the tabs scope them.
                SportsDayRowMobile(
                    selectedOffset = selectedDay,
                    onSelect = { offset ->
                        if (offset != selectedDay) {
                            viewModel.forgetHubScroll()
                            scrollScope.launch { listState.scrollToItem(0) }
                        }
                        viewModel.setDay(offset)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                LeagueTabsMobile(
                    leagues = tabs,
                    selectedPath = selectedPath,
                    liveCounts = remember(sections) { SportsLiveTabRules.liveCounts(sections) },
                    onSelect = { path ->
                        if (path != selectedPath) {
                            viewModel.forgetHubScroll()
                            scrollScope.launch { listState.scrollToItem(0) }
                            viewModel.selectLeague(path)
                        }
                    }
                )

                if (refreshing || refreshFailedOverData) {
                    Text(
                        text = stringResource(
                            if (refreshing) R.string.sports_refreshing
                            else R.string.sports_refresh_failed_cached
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (refreshFailedOverData && !refreshing) KBDanger else KBTextLo,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (searchExpanded) {
                    KBTextField(
                        value = searchQuery,
                        onValueChange = {
                            if (it != searchQuery) {
                                viewModel.forgetHubScroll()
                                scrollScope.launch { listState.scrollToItem(0) }
                            }
                            searchQuery = it
                        },
                        placeholder = stringResource(R.string.sports_search_teams_or_events),
                        // The field's own clear action collapses it too: an
                        // empty field has nothing left to show.
                        onClear = {
                            searchQuery = ""
                            searchExpanded = false
                        },
                        focusRequester = searchFieldFocus,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                }

                if (lineupMissing) {
                    LineupMissingNoticeMobile(
                        onRetry = viewModel::retryLineup,
                        onLineupInstalled = viewModel::retryLineup,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                val favoritesTab = selectedPath == SportsLeagues.FAVORITES.path
                val liveTab = selectedPath == SportsLeagues.LIVE.path
                val selectedLeague = leagues.firstOrNull { it.path == selectedPath }
                val section = when {
                    favoritesTab -> favoritesSection
                    liveTab -> liveSection
                    else -> sections.firstOrNull { it.league.path == selectedPath }
                }

                if (SportsSearchRules.isActive(searchQuery)) {
                    val searchSections = if (favoritesTab) {
                        listOf(favoritesSection)
                    } else {
                        sections
                    }
                    val searchLeague = when {
                        favoritesTab -> SportsLeagues.FAVORITES
                        liveTab -> SportsLeagues.LIVE
                        else -> SportsSearchRules.RESULTS_LEAGUE
                    }
                    val results =
                        SportsSearchRules.results(searchSections, searchQuery, searchLeague)
                    if (results == null) {
                        if (isLoading && sections.isEmpty()) {
                            // A day switch emptied the sections and the new day is
                            // still loading: the slate has not failed to match,
                            // it has not arrived - the same wait the branches
                            // below show (audit finding 12, 2026-12-01).
                            SportsStatusMobile(
                                title = stringResource(R.string.sports_loading_scores),
                                message = if (selectedDay == SportsDayRules.TODAY) {
                                    stringResource(R.string.sports_fetching_todays_games)
                                } else {
                                    stringResource(
                                        R.string.sports_fetching_day_games,
                                        SportsDayRules.label(selectedDay).lowercase()
                                    )
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            // The miss names the day it searched (audit finding 12):
                            // the search is scoped to the selected day, so a hit
                            // that is simply "tomorrow" must not read as nothing.
                            SportsStatusMobile(
                                title = stringResource(R.string.sports_no_games_found),
                                message = SportsDayRules.searchEmptyMessage(selectedDay, searchQuery),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (favoritesTab) R.string.sports_search_scope_favorites
                                    else R.string.sports_search_scope_all
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = KBTextLo
                            )
                            SearchResultsLineMobile(
                                games = results.games.size,
                                events = results.tournaments.size,
                                leagues = SportsSearchRules
                                    .leaguesWithHits(searchSections, searchQuery)
                            )
                        }
                        LeagueBodyMobile(
                            section = results,
                            matches = matches,
                            favoriteKeys = favoriteKeys,
                            listState = listState,
                            lineupMissing = lineupMissing,
                            matchingDone = matchingDone,
                            pulseEnabled = !sheetOpen,
                            onOpenDetail = { detailGame = it },
                            onOpenTournamentDetail = { detailTournament = it },
                            onPlayChannels = onPlayChannels,
                            onEditFavorites = { if (!editingLocked) favoriteEditor = it }
                        )
                    }
                    return@Column
                }

                val standingsAvailable = !favoritesTab && !liveTab && selectedLeague?.hasStandings == true
                if (standingsAvailable) {
                    LeagueViewToggleMobile(
                        selected = leagueView,
                        onSelect = viewModel::setView,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                val standingsLeague = selectedLeague
                    .takeIf { standingsAvailable && leagueView == LeagueView.STANDINGS }
                if (standingsLeague != null) {
                    // One document or the other: the switch names which, and the
                    // body is handed that table with its own loading/failure
                    // pair (the two ESPN reads are cached apart).
                    val inDivisions = standingsSplit == StandingsSplit.DIVISION &&
                        standingsLeague.hasDivisions
                    StandingsBodyMobile(
                        league = standingsLeague,
                        groups = (if (inDivisions) divisionStandings else standings)
                            [standingsLeague.path],
                        loading = standingsLeague.path in
                            (if (inDivisions) divisionStandingsLoading else standingsLoading),
                        failed = standingsLeague.path in
                            (if (inDivisions) divisionStandingsFailed else standingsFailed),
                        split = if (inDivisions) {
                            StandingsSplit.DIVISION
                        } else {
                            StandingsSplit.CONFERENCE
                        },
                        onSelectSplit = viewModel::setStandingsSplit,
                        favoriteKeys = favoriteKeys,
                        onToggleTeam = { team, on -> viewModel.setTeamFavorite(team, on) },
                        // The table names every team in the league, so it is the
                        // phone's way into a team that has no game in the current
                        // window (Sports M2's second half).
                        onOpenTeam = { team -> viewModel.openTeamSchedule(team) },
                        onRetry = if (inDivisions) {
                            viewModel::retryDivisionStandings
                        } else {
                            viewModel::retryStandings
                        }
                    )
                    return@Column
                }

                when {
                    section == null -> SportsStatusMobile(
                        title = stringResource(R.string.sports_loading_scores),
                        // Sports M2: the wait names the day it is waiting for.
                        message = if (selectedDay == SportsDayRules.TODAY) {
                            stringResource(R.string.sports_fetching_todays_games)
                        } else {
                            stringResource(
                                R.string.sports_fetching_day_games,
                                SportsDayRules.label(selectedDay).lowercase()
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    favoritesTab && favoriteKeys.isEmpty() -> SportsStatusMobile(
                        title = stringResource(R.string.sports_no_favorite_teams_yet),
                        message = stringResource(R.string.sports_long_press_a_game_on_any_league),
                        modifier = Modifier.fillMaxSize()
                    )

                    favoritesTab -> when {
                        // A day switch empties the sections, and this tab's
                        // section is derived (non-null even when empty) - so the
                        // wait gets its own branch, or it would announce "none
                        // of your teams are playing tomorrow" while loading
                        // (Sports M2).
                        (isLoading || sectionsPending) && section.games.isEmpty() -> SportsStatusMobile(
                            title = stringResource(R.string.sports_loading_scores),
                            message = if (selectedDay == SportsDayRules.TODAY) {
                                stringResource(R.string.sports_fetching_todays_games)
                            } else {
                                stringResource(
                                    R.string.sports_fetching_day_games,
                                    SportsDayRules.label(selectedDay).lowercase()
                                )
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        section.games.isNotEmpty() -> LeagueBodyMobile(
                            section = section,
                            matches = matches,
                            favoriteKeys = favoriteKeys,
                            listState = listState,
                            lineupMissing = lineupMissing,
                            matchingDone = matchingDone,
                            pulseEnabled = !sheetOpen,
                            onOpenDetail = { detailGame = it },
                            onOpenTournamentDetail = { detailTournament = it },
                            onPlayChannels = onPlayChannels,
                            onEditFavorites = { if (!editingLocked) favoriteEditor = it }
                        )

                        sections.any { it.failed } -> SportsStatusMobile(
                            title = stringResource(R.string.sports_couldnt_reach_espn),
                            message = stringResource(R.string.sports_scores_are_unavailable_right_now),
                            actionLabel = stringResource(R.string.action_try_again),
                            onAction = { viewModel.refresh(force = true) },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Sports M2: the sentence names the DAY when it is not
                        // today, exactly as the TV pane's does.
                        else -> SportsStatusMobile(
                            title = if (selectedDay == SportsDayRules.TODAY) {
                                stringResource(R.string.sports_nothing_on)
                            } else {
                                SportsDayRules.label(selectedDay)
                            },
                            message = SportsDayRules.emptyFavoritesMessage(selectedDay),
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    liveTab -> {
                        val nextKickoff = remember(sections) {
                            SportsLiveTabRules.nextKickoffMs(sections, System.currentTimeMillis())
                        }
                        SportsStatusMobile(
                            title = stringResource(R.string.sports_nothing_live),
                            message = if (nextKickoff != null) {
                                stringResource(
                                    R.string.sports_next_kickoff,
                                    DateFormats.time(
                                        nextKickoff,
                                        DateFormats.clock(rememberUse24HourClock())
                                    )
                                )
                            } else {
                                stringResource(R.string.sports_nothing_live_now)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    section.failed && section.games.isEmpty() &&
                        section.tournaments.isEmpty() -> SportsStatusMobile(
                        title = stringResource(R.string.sports_couldnt_reach_espn),
                        message = stringResource(
                            R.string.sports_scores_for_league_unavailable,
                            SportsText.leagueDisplayName(section.league)
                        ),
                        actionLabel = stringResource(R.string.action_try_again),
                        onAction = { viewModel.refresh(force = true) },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Sports M2: the empty state belongs to the DAY the chips
                    // are on, not to "right now".
                    section.games.isEmpty() && section.tournaments.isEmpty() ->
                        SportsStatusMobile(
                            title = if (selectedDay == SportsDayRules.TODAY) {
                                stringResource(R.string.sports_nothing_on)
                            } else {
                                SportsDayRules.label(selectedDay)
                            },
                            message = SportsDayRules.emptyMessage(
                                selectedDay,
                                SportsText.leagueDisplayName(section.league)
                            ),
                            modifier = Modifier.fillMaxSize()
                        )

                    else -> LeagueBodyMobile(
                        section = section,
                        matches = matches,
                        favoriteKeys = favoriteKeys,
                        listState = listState,
                        lineupMissing = lineupMissing,
                        matchingDone = matchingDone,
                        pulseEnabled = !sheetOpen,
                        onOpenDetail = { detailGame = it },
                        onOpenTournamentDetail = { detailTournament = it },
                        onPlayChannels = onPlayChannels,
                        onEditFavorites = { if (!editingLocked) favoriteEditor = it }
                    )
                }
            }

            if (isLoading && sections.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(KBVoid)
                ) {
                    SportsStatusMobile(
                        title = stringResource(R.string.sports_loading_sports),
                        message = stringResource(R.string.sports_fetching_todays_games),
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        if (showLeagues && !editingLocked) {
            LeaguesPanelMobile(
                enabled = enabled,
                order = leagueOrder,
                reminders = gameReminders,
                onToggle = viewModel::setLeagueEnabled,
                onToggleReminders = viewModel::setGameReminders,
                onMove = viewModel::moveLeague,
                onClearMemory = viewModel::clearChannelMemory,
                onOpenFavorites = { showLeagues = false; showFavoritesManager = true },
                onOpenReminders = { showLeagues = false; showReminders = true },
                onClose = { showLeagues = false }
            )
        }

        if (showFavoritesManager) {
            FavoritesManagerDialogMobile(
                favoriteKeys = favoriteKeys,
                teams = remember(sections) {
                    sections.flatMap { it.games }
                        .flatMap { listOf(it.away, it.home) }
                        .associateBy { it.favoriteKey }
                },
                editingLocked = editingLocked,
                onUnfollow = { key -> viewModel.setFavoriteKey(key, false) },
                onClose = { showFavoritesManager = false }
            )
        }

        if (showReminders) {
            RemindersDialogMobile(
                requests = gameReminderRequests,
                names = remember(sections) {
                    sections.flatMap { it.games }.associate { it.id to it.name } +
                        sections.flatMap { it.tournaments }.associate { it.id to it.name }
                },
                editingLocked = editingLocked,
                onCancel = viewModel::cancelGameReminder,
                onClose = { showReminders = false }
            )
        }

        favoriteEditor?.takeIf { !editingLocked }?.let { game ->
            FavoriteTeamsDialogMobile(
                game = game,
                favoriteKeys = favoriteKeys,
                onToggle = { team, on -> viewModel.setTeamFavorite(team, on) },
                onClose = { favoriteEditor = null }
            )
        }

        sheetGame?.let { game ->
            GameDetailSheetMobile(
                game = game,
                channels = matches[game.id].orEmpty(),
                lineupMissing = lineupMissing,
                matchingDone = matchingDone,
                summary = detailSummary,
                onManualPick = { chosen -> viewModel.rememberChannel(game, chosen.id) },
                reminderRequested = game.id in gameReminderRequests,
                remindersEnabled = gameReminders,
                leagueEnabled = game.league in enabled,
                editingLocked = editingLocked,
                onToggleReminder = { viewModel.toggleGameReminder(game) },
                favoriteKeys = favoriteKeys,
                onToggleFavorite = { team, on -> viewModel.setTeamFavorite(team, on) },
                // Either side's season, one tap away (Sports M2's second half).
                onTeamSchedule = { team -> viewModel.openTeamSchedule(team) },
                onPlay = { feeds ->
                    detailGame = null
                    onPlayChannels(game.id, null, feeds)
                },
                onClose = { detailGame = null }
            )
        }

        teamSchedule?.let { state ->
            TeamScheduleSheetMobile(
                state = state,
                favorite = state.team.favoriteKey in favoriteKeys,
                onToggleFavorite = { on -> viewModel.setTeamFavorite(state.team, on) },
                onOpenGame = { game ->
                    // One sheet at a time, the same contract the TV hub has.
                    viewModel.closeTeamSchedule()
                    detailGame = game
                },
                onClose = { viewModel.closeTeamSchedule() },
                onRetry = viewModel::retryTeamSchedule,
                editingLocked = editingLocked
            )
        }

        sheetTournament?.let { event ->
            TournamentDetailSheetMobile(
                event = event,
                reminderRequested = event.id in gameReminderRequests,
                remindersEnabled = gameReminders,
                leagueEnabled = event.league in enabled,
                editingLocked = editingLocked,
                onToggleReminder = { viewModel.toggleTournamentReminder(event) },
                channels = matches[event.id].orEmpty(),
                lineupMissing = lineupMissing,
                matchingDone = matchingDone,
                onManualPick = { chosen ->
                    viewModel.rememberTournamentChannel(event, chosen.id)
                },
                onPlay = { feeds ->
                    detailTournament = null
                    onPlayChannels(null, event.id, feeds)
                },
                onClose = { detailTournament = null }
            )
        }
    }
}

// ── Header, tabs, search ───────────────────────────────────────────────

/**
 * The phone's header, with the three controls as glyphs rather than words
 * (spec 2026-11-18, "Sports Hub header goes icon-only"). Same glyphs, same
 * order and same names as the television's, so the two forms say their controls
 * the same way. [searchActive] tints the magnifier while a query is non-empty.
 *
 * The row keeps the footprint the REFRESH/LEAGUES pair had: three 48dp touch
 * targets on one line, so the title and subtitle above keep their width and the
 * header does not grow.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SportsHeaderMobile(
    onBack: () -> Unit,
    onSearchClick: () -> Unit,
    searchActive: Boolean,
    onLeaguesClick: () -> Unit,
    onRefreshClick: () -> Unit,
    showLeaguesButton: Boolean = true
) {
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Top-left of the header, the same arrow as every other mobile
            // page. It runs the hub's own back destination (the guide), which
            // is what system back does here.
            MobileBackButton(onBack = onBack)
            Text(
                text = stringResource(R.string.sports_sports_hub),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = stringResource(R.string.sports_live_scores_tap_for_details_long_press),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 10.dp)
        ) {
            HeaderIconButtonMobile(
                icon = Icons.Filled.Search,
                contentDescription = stringResource(R.string.search_field_label),
                onClick = onSearchClick,
                tint = if (searchActive) KBAccentText else KBTextHi
            )
            HeaderIconButtonMobile(
                icon = Icons.Filled.Refresh,
                contentDescription = stringResource(R.string.cw_widget_refresh),
                onClick = onRefreshClick
            )
            if (showLeaguesButton) {
                HeaderIconButtonMobile(
                    icon = Icons.AutoMirrored.Filled.List,
                    contentDescription = stringResource(R.string.sports_leagues),
                    onClick = onLeaguesClick
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

/**
 * One header control on the phone: the standard [IconButton] touch target
 * around the shared glyph, so the tap area is the 48dp every other icon button
 * in the app uses.
 */
@Composable
private fun HeaderIconButtonMobile(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = KBTextHi
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = contentDescription,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                maxLines = 1
            )
        }
    }
}

/**
 * The phone's day chips: YESTERDAY · TODAY · TOMORROW (spec audit 2026-11-18,
 * Sports M2).
 *
 * The same three days and the same order as the television's row, in the phone's
 * own chip language, because a viewer who learns the order on one surface must
 * not have to relearn it on the other.
 */
@Composable
private fun SportsDayRowMobile(
    selectedOffset: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        items(SportsDayRules.offsets, key = { offset -> "day-$offset" }) { offset ->
            val selected = offset == selectedOffset
            KBCard(
                onClick = { onSelect(offset) },
                shape = KBShapePill,
                modifier = Modifier.semantics { this.selected = selected }
            ) {
                Text(
                    text = SportsDayRules.label(offset).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) KBOnAccent else KBTextHi,
                    maxLines = 1,
                    modifier = Modifier
                        .background(
                            if (selected) KBAccent else KBSurfaceRaised,
                            KBShapePill
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun LeagueTabsMobile(
    leagues: List<SportsLeague>,
    selectedPath: String?,
    liveCounts: Map<String, Int> = emptyMap(),
    onSelect: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(
            items = leagues,
            key = { _, league -> league.path },
            contentType = { _, _ -> "league-chip" }
        ) { _, league ->
            val selected = league.path == selectedPath
            KBCard(
                onClick = { onSelect(league.path) },
                shape = KBShapePill,
                modifier = Modifier.semantics { this.selected = selected }
            ) {
                Text(
                    text = (SportsText.leagueDisplayName(league) +
                        (liveCounts[league.path]?.takeIf { it > 0 }?.let {
                            " · " + stringResource(R.string.sports_live_count, it)
                        } ?: "")
                        ).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) KBOnAccent else KBTextHi,
                    maxLines = 1,
                    modifier = Modifier
                        .background(
                            if (selected) KBAccent else KBSurfaceRaised,
                            KBShapePill
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun SearchResultsLineMobile(games: Int, events: Int, leagues: Int) {
    val total = games + events
    Text(
        text = stringResource(
            R.string.sports_search_results_summary,
            pluralStringResource(R.plurals.sports_search_results_count, total, total),
            pluralStringResource(R.plurals.sports_search_leagues_count, leagues, leagues)
        ),
        style = MaterialTheme.typography.labelSmall,
        color = KBTextLo,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

@Composable
private fun LeagueViewToggleMobile(
    selected: LeagueView,
    onSelect: (LeagueView) -> Unit,
    modifier: Modifier = Modifier
) {
    // Both chips became icons together (spec 2026-11-18): same pill, same size,
    // same selected fill, same setter - only the faces changed.
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        LeagueViewIconChipMobile(
            icon = Icons.Filled.SportsScore,
            contentDescription = stringResource(R.string.sports_games),
            isSelected = selected == LeagueView.GAMES
        ) {
            onSelect(LeagueView.GAMES)
        }
        LeagueViewIconChipMobile(
            icon = Icons.Filled.Leaderboard,
            contentDescription = stringResource(R.string.sports_standings),
            isSelected = selected == LeagueView.STANDINGS
        ) {
            onSelect(LeagueView.STANDINGS)
        }
    }
}

/**
 * One half of the phone's GAMES / STANDINGS switch, as a glyph, with its
 * selected state exposed to a screen reader as well as drawn.
 */
@Composable
private fun LeagueViewIconChipMobile(
    icon: ImageVector,
    contentDescription: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    KBCard(
        onClick = onClick,
        shape = KBShapePill,
        modifier = Modifier.semantics { selected = isSelected }
    ) {
        Box(
            modifier = Modifier
                .background(if (isSelected) KBAccent else KBSurfaceRaised, KBShapePill)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isSelected) KBOnAccent else KBTextHi,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun LeagueViewChipMobile(label: String, selected: Boolean, onClick: () -> Unit) {
    KBCard(onClick = onClick, shape = KBShapePill) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) KBOnAccent else KBTextHi,
            modifier = Modifier
                .background(if (selected) KBAccent else KBSurfaceRaised, KBShapePill)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun LineupMissingNoticeMobile(
    onRetry: () -> Unit,
    onLineupInstalled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Created here, and only while this notice is on screen: see the TV twin.
    val iptvViewModel: IptvViewModel = hiltViewModel()
    val freeInstalled by iptvViewModel.freeLineupInstalled.collectAsStateWithLifecycle()
    val freeInstalling by iptvViewModel.freeLineupInstalling.collectAsStateWithLifecycle()
    val freeFailed by iptvViewModel.freeLineupFailed.collectAsStateWithLifecycle()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        KBCard(onClick = onRetry, shape = KBShapeCard, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = stringResource(R.string.sports_no_lineup_loaded),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = KBAccentText
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.sports_your_playlist_could_not_be_read_so),
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextHi
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.sports_load_lineup),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = KBAccentText
                )
            }
        }

        // The same offer the no-playlist Live TV screen makes, here for the hub.
        // Offered only where the build may offer it (see
        // FreeLineup.builtInOfferAllowed); an install the profile already
        // carries keeps its retry card, because that is a repair, not the offer.
        if (freeInstalled || FreeLineup.builtInOfferAllowed) KBCard(
            onClick = {
                if (!freeInstalling) {
                    iptvViewModel.installFreeLineup(onReady = onLineupInstalled)
                }
            },
            shape = KBShapeCard,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = when {
                        freeInstalling -> stringResource(R.string.sports_installing_free_tv)
                        freeInstalled -> stringResource(R.string.sports_retry_free_tv)
                        else -> stringResource(R.string.sports_watch_free_channels)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (freeInstalling) KBTextLo else KBAccentText
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (freeInstalled) {
                        stringResource(R.string.sports_the_built_in_free_lineup_did_not)
                    } else {
                        stringResource(R.string.sports_no_playlist_yet_start_with_the_built)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextHi
                )
                if (freeFailed) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.sports_the_free_lineup_didnt_load_check_the),
                        style = MaterialTheme.typography.bodySmall,
                        color = KBDanger
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsStatusMobile(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    // The card is the shared status card; Sports keeps only its wording. The
    // 24dp outer inset it used to add by hand is the screen gutter every other
    // portrait status already had.
    MobileStatus(
        message = message,
        title = title,
        actionLabel = actionLabel,
        onAction = onAction,
        tone = MobileStatusTone.Card,
        modifier = modifier
    )
}

// ── The slate ──────────────────────────────────────────────────────────

@Composable
private fun LeagueBodyMobile(
    section: LeagueSection,
    matches: Map<String, List<IptvChannel>>,
    favoriteKeys: Set<String>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    lineupMissing: Boolean,
    matchingDone: Boolean,
    pulseEnabled: Boolean,
    onOpenDetail: (SportsGame) -> Unit,
    onOpenTournamentDetail: (TournamentEvent) -> Unit,
    onPlayChannels: (gameId: String?, tournamentId: String?, List<IptvChannel>) -> Unit,
    onEditFavorites: (SportsGame) -> Unit
) {
    // The TV page's own partition and its own favourites-first order, so the
    // groups on a phone are the groups on TV and a followed team leads each one.
    val crossLeague = section.league.path == SportsLeagues.FAVORITES_PATH ||
        section.league.path == SportsLeagues.LIVE_PATH ||
        section.league.path == SportsSearchRules.RESULTS_LEAGUE.path
    val live = SportsGameOrder.favoritesFirst(
        section.games.filter { it.state == GameState.LIVE },
        favoriteKeys
    )
    val upcoming = SportsGameOrder.favoritesFirst(
        SportsGameOrder.upcoming(section.games.filter { it.state == GameState.UPCOMING }),
        favoriteKeys
    )
    // Newest first and capped, the same rule the TV body draws (spec 2026-11-15,
    // F2; cap reserves the followed finals since audit finding 9, 2026-12-01):
    // the age-out lives in the merge, so both surfaces lost the stale finals
    // together - this keeps the two sections identical rather than leaving the
    // phone to render an uncapped list of the same games. The keys go in for the
    // same reason: a followed final must not be capped out on one surface and
    // kept on the other.
    val final = SportsGameOrder.favoritesFirst(
        SportsFinalWindowRules.finalCards(
            section.games.filter { it.state == GameState.FINAL },
            favoriteKeys
        ),
        favoriteKeys
    )

    // The TV rule, on the phone: when live games land ABOVE what is being read,
    // go to them. Without it the LIVE NOW block inserts off-screen and the hub
    // reads as having no live games at all - the exact field report the TV body
    // answers ("i have to scroll up to see the live games", 2026-10-10), which
    // this screen never got.
    //
    // Only an ARRIVAL, and only while the viewer has not moved: the top is
    // sampled BEFORE the live games exist (the list anchors its position to the
    // first visible KEY, so after the insert the index has already moved and a
    // "is it still at 0" check would fail on the very insert it exists for). A
    // viewer's own scroll rewrites the sample, which is the guard.
    val leaguePath = section.league.path
    var atTopBeforeLive by remember(leaguePath) { mutableStateOf(false) }
    if (live.isEmpty()) {
        LaunchedEffect(listState, leaguePath) {
            snapshotFlow {
                listState.firstVisibleItemIndex == 0 &&
                    listState.firstVisibleItemScrollOffset == 0
            }.collect { atTopBeforeLive = it }
        }
    }
    LaunchedEffect(live.isNotEmpty()) {
        if (live.isNotEmpty() && atTopBeforeLive) listState.scrollToItem(0)
    }

    // One pulse for the whole league, held while a sheet is over it.
    val livePulse = rememberLivePulseMobile(enabled = pulseEnabled)

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxSize()
            .mobileScrollbar(listState)
    ) {
        // A short slate says so, quietly, above the cards it is short of - never
        // in place of them (audit findings 7, 2026-12-01).
        if (section.partialFailed) {
            item(key = "partial-slate") { PartialSlateNoteMobile() }
        }
        if (live.isNotEmpty()) {
            item(key = "header-live") {
                SportsSectionHeaderMobile(title = stringResource(R.string.sports_live_now), accent = true, count = live.size)
            }
            gameItemsMobile(
                games = live,
                showLeague = crossLeague,
                matches = matches,
                livePulse = livePulse,
                favoriteKeys = favoriteKeys,
                lineupMissing = lineupMissing,
                matchingDone = matchingDone,
                onOpenDetail = onOpenDetail,
                onEditFavorites = onEditFavorites
            )
        }

        if (section.tournaments.isNotEmpty()) {
            item(key = "header-tournaments") {
                SportsSectionHeaderMobile(
                    title = stringResource(R.string.sports_tournaments),
                    accent = section.tournaments.any { it.state == GameState.LIVE },
                    count = section.tournaments.size
                )
            }
            items(
                items = section.tournaments,
                key = { it.id },
                contentType = { "tournament-card" }
            ) { event ->
                Box(modifier = Modifier.then(kbAnimateItem())) {
                    TournamentCardMobile(
                        event = event,
                        channels = matches[event.id].orEmpty(),
                        livePulse = livePulse,
                        lineupMissing = lineupMissing,
                        matchingDone = matchingDone,
                        onPlayChannels = onPlayChannels,
                        onOpenDetail = onOpenTournamentDetail
                    )
                }
            }
        }

        if (upcoming.isNotEmpty()) {
            item(key = "header-upcoming") {
                SportsSectionHeaderMobile(title = stringResource(R.string.sports_upcoming), count = upcoming.size)
            }
            gameItemsMobile(
                games = upcoming,
                showLeague = crossLeague,
                matches = matches,
                livePulse = livePulse,
                favoriteKeys = favoriteKeys,
                lineupMissing = lineupMissing,
                matchingDone = matchingDone,
                onOpenDetail = onOpenDetail,
                onEditFavorites = onEditFavorites
            )
        }

        if (final.isNotEmpty()) {
            item(key = "header-final") {
                SportsSectionHeaderMobile(title = stringResource(R.string.sports_final), count = final.size)
            }
            gameItemsMobile(
                games = final,
                showLeague = crossLeague,
                matches = matches,
                livePulse = livePulse,
                favoriteKeys = favoriteKeys,
                lineupMissing = lineupMissing,
                matchingDone = matchingDone,
                onOpenDetail = onOpenDetail,
                onEditFavorites = onEditFavorites
            )
        }
    }
}

/**
 * The quiet note for a slate that is real but SHORT: a secondary scoreboard
 * window (the viewer's own day, the carry-over day, college football's FCS half)
 * failed while the primary list answered.
 *
 * Not the "Couldn't reach ESPN" state, and not an empty state: the cards below
 * it are good, only some are missing, and the note clears itself as soon as the
 * window answers (audit findings 7, 2026-12-01). The words come from
 * [PARTIAL_SLATE_NOTE] so the TV pane says exactly the same thing.
 */
@Composable
private fun PartialSlateNoteMobile() {
    Text(
        text = stringResource(R.string.sports_partial_slate_note),
        style = MaterialTheme.typography.labelMedium,
        color = KBTextLo,
        modifier = Modifier.fillMaxWidth()
    )
}

/**
 * One card per game, keyed by the GAME's own id so the 30-second poll moving it
 * between live, upcoming and final never re-keys it (the TV grid's rule, which
 * a phone list needs for the same reason).
 */
private fun LazyListScope.gameItemsMobile(
    games: List<SportsGame>,
    showLeague: Boolean = false,
    matches: Map<String, List<IptvChannel>>,
    livePulse: State<Float>,
    favoriteKeys: Set<String>,
    lineupMissing: Boolean,
    matchingDone: Boolean,
    onOpenDetail: (SportsGame) -> Unit,
    onEditFavorites: (SportsGame) -> Unit
) {
    items(
        items = games,
        key = { it.id },
        contentType = { "game-card" }
    ) { game ->
        // The 30-second poll moves a game between LIVE, UPCOMING and FINAL.
        // The card keeps its identity, so it now leaves one section and
        // arrives in another as motion instead of the list re-flowing under
        // the thumb.
        Box(modifier = Modifier.then(kbAnimateItem())) {
            GameCardMobile(
                game = game,
                leagueName = if (showLeague) {
                    SportsLeagues.byPath(game.league)?.let { SportsText.leagueDisplayName(it) }
                        ?: game.league
                } else {
                    null
                },
                channel = matches[game.id]?.firstOrNull(),
                livePulse = livePulse,
                favoriteKeys = favoriteKeys,
                lineupMissing = lineupMissing,
                matchingDone = matchingDone,
                onOpenDetail = { onOpenDetail(game) },
                onEditFavorites = { onEditFavorites(game) }
            )
        }
    }
}

@Composable
private fun SportsSectionHeaderMobile(title: String, accent: Boolean = false, count: Int? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .padding(top = 6.dp)
            .semantics { heading() }
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (accent) KBAccentText else KBTextLo
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = KBTextLo,
                modifier = Modifier
                    .background(KBSurfaceRaised, KBShapePill)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameCardMobile(
    game: SportsGame,
    leagueName: String? = null,
    channel: IptvChannel?,
    livePulse: State<Float>,
    favoriteKeys: Set<String>,
    lineupMissing: Boolean,
    matchingDone: Boolean,
    onOpenDetail: () -> Unit,
    onEditFavorites: () -> Unit
) {
    val context = game.week?.takeIf { it.isNotBlank() }
        ?: game.venue?.takeIf { it.isNotBlank() }
    val spokenLabel = listOfNotNull(
        SportsDetailRules.matchupTitle(game),
        if (game.state != GameState.UPCOMING) {
            "${teamLabelMobile(game.away)} ${game.away.score.orEmpty()} " +
                "${teamLabelMobile(game.home)} ${game.home.score.orEmpty()}"
        } else {
            null
        },
        SportsDetailRules.statusLine(game, rememberUse24HourClock()),
        game.situation,
        if (game.state == GameState.LIVE && game.involvesFavorite(favoriteKeys)) {
            stringResource(R.string.sports_followed)
        } else {
            null
        },
        channel?.let { it.displayName.ifBlank { it.name } } ?: when {
            !matchingDone -> stringResource(R.string.sports_finding_channel)
            lineupMissing -> stringResource(R.string.sports_lineup_not_loaded)
            else -> stringResource(R.string.sports_not_in_your_playlist)
        },
    ).joinToString(", ")

    KBCard(
        onClick = onOpenDetail,
        onLongClick = onEditFavorites,
        shape = KBShapeCard,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = spokenLabel }
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            leagueName?.let { name ->
                Text(
                    text = name.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo
                )
            }
            TeamRowMobile(
                game = game,
                team = game.away,
                favorite = game.away.favoriteKey in favoriteKeys
            )
            Spacer(modifier = Modifier.height(8.dp))
            TeamRowMobile(
                game = game,
                team = game.home,
                favorite = game.home.favoriteKey in favoriteKeys
            )

            game.situation?.takeIf { it.isNotBlank() }?.let { situation ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = situation,
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GameStatusLineMobile(game = game, livePulse = livePulse)
                if (game.state == GameState.LIVE && game.involvesFavorite(favoriteKeys)) {
                    Text(
                        text = stringResource(R.string.sports_followed).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = KBAccentText
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                SeriesChipMobile(text = game.series)
                NoteChipMobile(
                    text = game.note?.takeIf { note ->
                        context == null || !note.equals(context, ignoreCase = true)
                    }
                )
                BroadcastChipMobile(name = game.broadcastNames.firstOrNull())
            }

            ContextLineMobile(week = game.week, venue = game.venue)

            Spacer(modifier = Modifier.height(8.dp))

            ChannelLineMobile(
                channel = channel,
                lineupMissing = lineupMissing,
                matchingDone = matchingDone
            )
        }
    }
}

@Composable
private fun TeamRowMobile(game: SportsGame, team: SportsTeam, favorite: Boolean) {
    val possession = SportsDetailRules.possesses(game, team)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TeamMarkMobile(team = team, size = 34.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (possession) {
                PossessionBallMobile()
                Spacer(modifier = Modifier.width(6.dp))
            }
            val code = listOfNotNull(
                team.rank?.let { "#$it" },
                team.abbreviation.ifBlank { team.displayName }
            ).joinToString(" ")
            val teamLine = listOfNotNull(
                code,
                team.record?.trim()?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            Text(
                text = if (favorite) {
                    stringResource(R.string.sports_favorite_star_prefix, teamLine)
                } else {
                    teamLine
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (favorite) KBAccentText else KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = team.score?.takeIf { it.isNotBlank() } ?: "—",
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = InterFamily,
            fontWeight = FontWeight.Bold,
            color = scoreColor(game, team),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun GameStatusLineMobile(game: SportsGame, livePulse: State<Float>) {
    Row(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (game.state) {
            GameState.LIVE -> {
                LiveDotMobile(pulse = livePulse)
                Text(
                    text = game.statusDetail.ifBlank { "LIVE" },
                    style = MaterialTheme.typography.labelLarge,
                    color = KBDanger,
                    fontWeight = FontWeight.SemiBold
                )
            }

            GameState.UPCOMING -> Text(
                text = SportsDetailRules.statusLine(game, rememberUse24HourClock()),
                style = MaterialTheme.typography.bodySmall,
                color = KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            GameState.FINAL -> Text(
                text = stringResource(R.string.sports_final_2),
                style = MaterialTheme.typography.bodySmall,
                color = KBTextLo
            )
        }
    }
}

@Composable
private fun TeamMarkMobile(team: SportsTeam, size: Dp = 40.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(KBShapePill)
            .background(clubTintMobile(team.colorHex) ?: KBSurfaceRaised)
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill),
        contentAlignment = Alignment.Center
    ) {
        val mark = team.logoUrl
        val crestContext = LocalContext.current
        var crestLoaded by remember(mark) { mutableStateOf(false) }
        if (!crestLoaded) {
            TeamInitialsMobile(team = team)
        }
        // Batch E (fifth sweep): plain AsyncImage over the initials instead of
        // a per-crest SubcomposeAsyncImage; the letter stays while loading and
        // on error, and is hidden once the crest paints.
        if (!mark.isNullOrBlank()) {
            val crestSizePx = with(LocalDensity.current) { (size - 8.dp).roundToPx() }
            AsyncImage(
                model = remember(mark, crestContext, crestSizePx) {
                    ImageRequest.Builder(crestContext)
                        .data(mark)
                        // A crest is a brand mark: 565 would paint its alpha opaque.
                        .logoArt()
                        .size(crestSizePx, crestSizePx)
                        .crossfade(false)
                        .build()
                },
                contentDescription = team.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size - 8.dp),
                onSuccess = { crestLoaded = true },
                onError = { crestLoaded = false }
            )
        }
    }
}

@Composable
private fun TeamInitialsMobile(team: SportsTeam) {
    Text(
        text = initialsMobile(team),
        color = KBTextHi,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun PossessionBallMobile() {
    Box(
        modifier = Modifier
            .size(width = 11.dp, height = 8.dp)
            .clip(KBShapePill)
            .background(KBAccent)
    )
}

@Composable
private fun NoteChipMobile(text: String?) {
    if (text.isNullOrBlank()) return
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = KBAccentText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .background(KBAccent.copy(alpha = 0.14f), KBShapePill)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/**
 * The playoff series a card is being played in - "MIL leads series 2-0" - as a
 * solid pill leading the card's chips.
 *
 * The phone's twin of the TV card's SeriesChip: same sentence, same prominence,
 * because during a series the score on the card says nothing about who is ahead
 * in it. Absent on every regular-season game, and it draws nothing at all then.
 */
@Composable
private fun SeriesChipMobile(text: String?) {
    if (text.isNullOrBlank()) return
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = KBOnAccent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .background(KBAccent, KBShapePill)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun BroadcastChipMobile(name: String?) {
    if (name.isNullOrBlank()) return
    Text(
        text = name.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = KBTextLo,
        modifier = Modifier
            .background(KBSurfaceRaised, KBShapePill)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun ContextLineMobile(week: String?, venue: String?) {
    val context = week?.takeIf { it.isNotBlank() }
        ?: venue?.takeIf { it.isNotBlank() }
        ?: return
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        text = context,
        style = MaterialTheme.typography.labelSmall,
        color = KBTextLo,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth()
    )
}

/**
 * The bridge, stated plainly: the channel the game is on, or the honest reason
 * there is none yet. The three sentences are the TV card's own (still looking /
 * no lineup / not carried), so a slow hub never reads as a broken one on either
 * form factor.
 */
@Composable
private fun ChannelLineMobile(
    channel: IptvChannel?,
    lineupMissing: Boolean,
    matchingDone: Boolean
) {
    if (channel == null) {
        Text(
            text = when {
                !matchingDone -> stringResource(R.string.sports_finding_channel)
                lineupMissing -> stringResource(R.string.sports_lineup_not_loaded)
                else -> stringResource(R.string.sports_not_in_your_playlist)
            },
            style = MaterialTheme.typography.labelSmall,
            color = KBTextLo,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = KBAccentText,
            modifier = Modifier.size(com.kennyb1201.kbstream.ui.theme.KBIconSize.sm)
        )
        Text(
            text = channel.displayName.ifBlank { channel.name }.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = KBAccentText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TournamentCardMobile(
    event: TournamentEvent,
    channels: List<IptvChannel>,
    livePulse: State<Float>,
    lineupMissing: Boolean,
    matchingDone: Boolean,
    onPlayChannels: (gameId: String?, tournamentId: String?, List<IptvChannel>) -> Unit,
    onOpenDetail: (TournamentEvent) -> Unit
) {
    val channel = channels.firstOrNull()

    val body: @Composable () -> Unit = {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = event.name.ifBlank { event.league },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = KBTextHi,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (event.state == GameState.LIVE) LiveDotMobile(pulse = livePulse)
                    Text(
                        // The shared status rule, so an undated upcoming event
                        // reads "Today" here exactly as it does on TV.
                        text = SportsDetailRules.statusLine(event, rememberUse24HourClock()),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (event.state == GameState.LIVE) KBDanger else KBTextHi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            ContextLineMobile(week = null, venue = event.venue)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                NoteChipMobile(text = event.note)
                BroadcastChipMobile(name = event.broadcastNames.firstOrNull())
            }

            if (event.leaders.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                LeaderboardMobile(leaders = event.leaders)
            }

            Spacer(modifier = Modifier.height(8.dp))
            ChannelLineMobile(
                channel = channel,
                lineupMissing = lineupMissing,
                matchingDone = matchingDone
            )
        }
    }

    // Playable cards play on tap, as the TV card does; a card the playlist
    // cannot carry opens its sheet instead, which is where the reason is stated.
    val spokenLabel = listOfNotNull(
        event.name.ifBlank { event.league },
        SportsDetailRules.statusLine(event, rememberUse24HourClock()),
        channel?.let { it.displayName.ifBlank { it.name } } ?: when {
            !matchingDone -> stringResource(R.string.sports_finding_channel)
            lineupMissing -> stringResource(R.string.sports_lineup_not_loaded)
            else -> stringResource(R.string.sports_not_in_your_playlist)
        }
    ).joinToString(", ")
    KBCard(
        onClick = { onOpenDetail(event) },
        shape = KBShapeCard,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = spokenLabel }
    ) {
        body()
    }
}

@Composable
private fun LeaderboardMobile(leaders: List<Leader>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        leaders.forEachIndexed { index, leader ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LeaderFlagMobile(leader = leader)
                Text(
                    text = stringResource(R.string.sports_ranked_name, index + 1, leader.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (index == 0) KBTextHi else KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = leader.score,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = if (index == 0) KBAccentText else KBTextLo,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
private fun LeaderFlagMobile(leader: Leader) {
    val flag = leader.flagUrl
    if (flag.isNullOrBlank()) return
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(KBShapePill)
            .background(KBSurfaceRaised),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = flag,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(16.dp)
        )
    }
}

// ── Standings ──────────────────────────────────────────────────────────

@Composable
private fun StandingsBodyMobile(
    league: SportsLeague,
    groups: List<StandingGroup>?,
    loading: Boolean,
    failed: Boolean,
    /**
     * Which of the league's two tables [groups] is, so the switch above it reads
     * the right half and a switch starts the new table at its top.
     */
    split: StandingsSplit = StandingsSplit.CONFERENCE,
    onSelectSplit: (StandingsSplit) -> Unit = {},
    favoriteKeys: Set<String>,
    onToggleTeam: (SportsTeam, Boolean) -> Unit,
    /** Open one team's season - the way in for a team not in the window. */
    onOpenTeam: (SportsTeam) -> Unit = {},
    onRetry: () -> Unit
) {
    when {
        groups == null && loading -> StandingsSplitStatusMobile(league, split, onSelectSplit) {
            SportsStatusMobile(
                title = stringResource(R.string.sports_loading_standings),
                message = stringResource(
                    R.string.sports_reading_league_table,
                    SportsText.leagueDisplayName(league)
                ),
                modifier = Modifier.fillMaxSize()
            )
        }

        groups == null && failed -> StandingsSplitStatusMobile(league, split, onSelectSplit) {
            SportsStatusMobile(
                title = stringResource(R.string.sports_couldnt_reach_espn),
                message = stringResource(
                    R.string.sports_standings_for_league_unavailable,
                    SportsText.leagueDisplayName(league)
                ),
                actionLabel = stringResource(R.string.action_try_again),
                onAction = onRetry,
                modifier = Modifier.fillMaxSize()
            )
        }

        groups.isNullOrEmpty() -> StandingsSplitStatusMobile(league, split, onSelectSplit) {
            SportsStatusMobile(
                title = stringResource(R.string.sports_no_standings),
                message = stringResource(
                    R.string.sports_no_standings_for_league,
                    SportsText.leagueDisplayName(league)
                ),
                modifier = Modifier.fillMaxSize()
            )
        }

        else -> {
            // A phone is always the one-column body: the two-column split needs
            // 900dp+ of width, which is the TV's own threshold.
            //
            // A LONG table (a college document is every one of its conferences,
            // 31 of them for basketball) is narrowed to one at a time: on a
            // phone the whole list was a screen after screen of rows before the
            // conference a viewer wanted.
            val conferences = SportsStandingsLayout.conferences(groups)
            // A split is a different table, so it opens on ALL of itself rather
            // than on the conference a division view had picked.
            var conference by remember(league.path, split) { mutableStateOf<String?>(null) }
            val shown = remember(groups, conference) {
                SportsStandingsLayout.filter(groups, conference)
            }
            // A table of its own league starts at its top: the list state is
            // remembered across a league change (same call site), so the next
            // table opened at the previous one's depth. A conference is a
            // different table too.
            val tableState = remember(league.path, conference, split) {
                androidx.compose.foundation.lazy.LazyListState()
            }
            Column(modifier = Modifier.fillMaxSize()) {
                // Only a league that publishes both tables offers the switch.
                if (league.hasDivisions) {
                    StandingsSplitToggleMobile(selected = split, onSelect = onSelectSplit)
                }
                // A DIVISION table's top-level groups are the divisions, so the
                // picker would only name its own headings again (see the TV
                // body's copy of this rule).
                if (split == StandingsSplit.CONFERENCE &&
                    SportsStandingsLayout.needsConferenceFilter(groups)
                ) {
                    StandingsConferenceFilterMobile(
                        conferences = conferences,
                        selected = conference,
                        onSelect = { conference = it }
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.sports_team),
                        style = MaterialTheme.typography.labelSmall,
                        color = KBTextLo,
                        modifier = Modifier.weight(1f)
                    )
                    val headerLabels = when {
                        league.pointsTable -> league.pointsColumns.map { it.label }
                        league.hasTies -> listOf(
                            stringResource(R.string.sports_w),
                            stringResource(R.string.sports_l),
                            stringResource(R.string.sports_t),
                            stringResource(R.string.sports_pct),
                            stringResource(R.string.sports_gb),
                            stringResource(R.string.sports_strk)
                        )
                        else -> listOf(
                            stringResource(R.string.sports_w),
                            stringResource(R.string.sports_l),
                            stringResource(R.string.sports_pct),
                            stringResource(R.string.sports_gb),
                            stringResource(R.string.sports_strk)
                        )
                    }
                    Text(
                        text = headerLabels.joinToString(" "),
                        style = MaterialTheme.typography.labelSmall,
                        color = KBTextLo,
                        maxLines = 1
                    )
                }
                LazyColumn(
                    state = tableState,
                    contentPadding =
                        PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    shown.forEachIndexed { index, group ->
                        // Position as well as name: two same-named groups in
                        // one column (a flattened college table) are duplicate
                        // keys, which is a crash.
                        val groupKey = "std-$index-" + group.name
                        item(key = "$groupKey-head") {
                            StandingsGroupHeaderMobile(
                                name = group.name,
                                count = group.entries.size
                            )
                        }
                        itemsIndexed(
                            items = group.entries,
                            key = { _, entry ->
                                "$groupKey-" + entry.abbreviation + "-" + entry.displayName
                            },
                            contentType = { _, _ -> "standing-row" }
                        ) { _, entry ->
                            val team = standingsTeam(league.path, entry)
                            val followed = team.favoriteKey in favoriteKeys
                            Box(modifier = Modifier.then(kbAnimateItem())) {
                                StandingRowMobile(
                                    entry = entry,
                                    points = league.pointsTable,
                                    ties = league.hasTies,
                                    columns = league.pointsColumns,
                                    followed = followed,
                                    onOpenSeason = { onOpenTeam(team) },
                                    onToggleFollow = { onToggleTeam(team, !followed) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The conference picker above a long table: ALL, then each top-level group.
 *
 * Drawn only where [SportsStandingsLayout.needsConferenceFilter] asks for it, so
 * the NFL's two conferences keep their plain body. All is the whole table, which
 * is what the phone drew before the picker existed.
 */
@Composable
private fun StandingsConferenceFilterMobile(
    conferences: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        item(key = "conference-all") {
            LeagueViewChipMobile("ALL", selected == null) { onSelect(null) }
        }
        itemsIndexed(
            items = conferences,
            key = { _, name -> name }
        ) { _, name ->
            LeagueViewChipMobile(
                label = SportsStandingsLayout.label(name).uppercase(),
                selected = selected == name
            ) { onSelect(name) }
        }
    }
}

/**
 * The CONFERENCE / DIVISION switch above a table a league publishes twice.
 *
 * Drawn only where [SportsLeague.hasDivisions] asks for it, exactly as on TV, and
 * from the same labels so the two bodies read alike.
 */
@Composable
private fun StandingsSplitToggleMobile(
    selected: StandingsSplit,
    onSelect: (StandingsSplit) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp)
    ) {
        listOf(
            StandingsSplit.CONFERENCE to "CONFERENCE",
            StandingsSplit.DIVISION to "DIVISION"
        ).forEach { (split, label) ->
            LeagueViewChipMobile(label, selected == split) { onSelect(split) }
        }
    }
}

/**
 * One of the table's status states (loading, failure, empty), with the
 * CONFERENCE / DIVISION switch still drawn above it.
 *
 * Same rule as the TV body: the switch picks the document, so a slow, failed or
 * empty division read must not take the way back to the conference table off
 * the screen.
 */
@Composable
private fun StandingsSplitStatusMobile(
    league: SportsLeague,
    split: StandingsSplit,
    onSelectSplit: (StandingsSplit) -> Unit,
    status: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (league.hasDivisions) {
            StandingsSplitToggleMobile(selected = split, onSelect = onSelectSplit)
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) { status() }
    }
}

@Composable
private fun StandingsGroupHeaderMobile(name: String, count: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp)
    ) {
        Text(
            text = name.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = KBAccentText
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = KBTextLo,
            modifier = Modifier
                .background(KBSurfaceRaised, KBShapePill)
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun StandingRowMobile(
    entry: StandingEntry,
    /** Whether the table is read on points - see [SportsLeague.pointsTable]. */
    points: Boolean = false,
    /** Whether this league can tie, so the row carries a draws count. */
    ties: Boolean = true,
    /** A points table's columns, in order - see [SportsLeague.pointsColumns]. */
    columns: List<PointsColumn> = SportsLeague.DEFAULT_POINTS_COLUMNS,
    followed: Boolean,
    onToggleFollow: () -> Unit,
    /**
     * Open this team's season. The tap, because tapping a row is "open it" on a
     * touch screen - the follow stays on a hold, the same split the game cards
     * have.
     */
    onOpenSeason: () -> Unit = onToggleFollow
) {
    KBCard(
        onClick = onOpenSeason,
        onLongClick = onToggleFollow,
        shape = KBShapeRow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandingMarkMobile(entry = entry)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (followed) {
                        stringResource(R.string.sports_favorite_star_prefix, entry.abbreviation)
                    } else {
                        entry.abbreviation
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (followed) KBAccentText else KBTextHi,
                    maxLines = 1
                )
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                // A POINTS table (soccer, the NHL) reads the league's own
                // columns, in its own order, with the points behind them - the
                // TV's four-column shape, on one line. Anything else keeps the
                // stats it always drew, less the T for a league that cannot tie.
                Text(
                    // The table's columns, on one line: a phone cannot hold six
                    // fixed-width columns beside a team name, and dropping any
                    // of them would make the table say less than the TV's - but
                    // a league that cannot tie has no draws count to show.
                    text = when {
                        points -> columns.joinToString("-") { entry.pointsCell(it) }
                        ties -> stringResource(
                            R.string.sports_record_with_ties,
                            entry.wins,
                            entry.losses,
                            entry.ties
                        )
                        else -> stringResource(R.string.sports_record, entry.wins, entry.losses)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextHi
                )
                Text(
                    text = if (points) {
                        stringResource(R.string.sports_points_abbr, entry.points)
                    } else {
                        stringResource(
                            R.string.sports_standings_line,
                            standingsTextMobile(entry.winPercent),
                            standingsTextMobile(entry.gamesBehind),
                            standingsTextMobile(entry.streak)
                        )
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun StandingMarkMobile(entry: StandingEntry) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(KBShapePill)
            .background(KBSurfaceRaised)
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill),
        contentAlignment = Alignment.Center
    ) {
        val mark = entry.logoUrl
        if (mark.isNullOrBlank()) {
            Text(
                text = entry.abbreviation.take(2).uppercase(),
                color = KBTextHi,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        } else {
            AsyncImage(
                // A crest is a brand mark: 565 would paint its alpha opaque.
                model = rememberLogoRequest(LocalContext.current, mark, 26f, 26f),
                contentDescription = entry.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun standingsTextMobile(value: String): String = value.takeIf { it.isNotBlank() } ?: "—"

// ── Detail sheets ──────────────────────────────────────────────────────

/**
 * One labelled ON/OFF row, shaped like the hub's other phone toggles.
 *
 * Used by the game sheet's per-game reminder (audit: sports F3): the phone
 * sheet has no pinned footer, so the row sits at the top of the body where
 * the thumb already is when the sheet opens.
 */
@Composable
private fun MobileReminderToggleRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(KBShapeRow)
            .background(KBSurfaceRaised)
            .clickable(onClick = onToggle)
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = KBTextHi,
            modifier = Modifier.weight(1f)
        )
        com.kennyb1201.kbstream.ui.components.KBSwitch(
            checked = checked
        )
    }
}

@Composable
private fun GameDetailSheetMobile(
    game: SportsGame,
    channels: List<IptvChannel>,
    lineupMissing: Boolean,
    matchingDone: Boolean,
    summary: EspnGameSummary?,
    onManualPick: (IptvChannel) -> Unit,
    /** Whether this game has its own reminder armed (audit: sports F3). */
    reminderRequested: Boolean = false,
    remindersEnabled: Boolean = true,
    leagueEnabled: Boolean = true,
    editingLocked: Boolean = false,
    onToggleReminder: () -> Unit = {},
    favoriteKeys: Set<String> = emptySet(),
    onToggleFavorite: (SportsTeam, Boolean) -> Unit = { _, _ -> },
    /** Either side's season (Sports M2's second half). */
    onTeamSchedule: (SportsTeam) -> Unit = {},
    onPlay: (List<IptvChannel>) -> Unit,
    onClose: () -> Unit
) {
    val channel = channels.firstOrNull()
    val backups = channels.drop(1)

    Dialog(onDismissRequest = onClose) {
        KBDialogPanel(
            title = stringResource(R.string.sports_matchup),
            subtitle = SportsDetailRules.matchupTitle(game),
            modifier = Modifier.fillMaxHeight(0.92f),
            fillHeight = true
        ) {
            DetailHeaderMobile(game = game)

            Text(
                text = listOfNotNull(
                    SportsLeagues.byPath(game.league)?.let { SportsText.leagueDisplayName(it) },
                    SportsDetailRules.statusLine(game, rememberUse24HourClock()),
                    game.situation?.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = KBTextLo
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(game.away, game.home).forEach { team ->
                    val followed = team.favoriteKey in favoriteKeys
                    KBButton(
                        label = stringResource(
                            if (followed) R.string.sports_unfollow else R.string.sports_follow_team
                        ),
                        enabled = !editingLocked,
                        onClick = { onToggleFavorite(team, !followed) }
                    )
                }
            }

            // Each side's season, one tap away (Sports M2's second half). A side
            // with no ESPN id (a person, keyed by name) has no season endpoint
            // to ask, so it offers no button at all.
            val schedulable = listOf(game.away, game.home)
                .filter { SportsTeamScheduleRules.canOpen(it) }
            if (schedulable.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    schedulable.forEach { team ->
                        KBButton(
                            // ALL CAPS, like every other button on this header.
                            label = (team.shortName?.takeIf { it.isNotBlank() }
                                ?: team.abbreviation.takeIf { it.isNotBlank() }
                                ?: team.displayName).uppercase() + " SEASON",
                            onClick = { onTeamSchedule(team) }
                        )
                    }
                }
            }

            // The per-game reminder: hidden on kids profiles; blocked states
            // say why instead of silently voiding the request.
            if (editingLocked) {
                // no reminder editing entry on a kids profile
            } else if (!leagueEnabled) {
                Text(
                    text = stringResource(R.string.sports_turn_on_a_league_to_see_its),
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo
                )
            } else if (!remindersEnabled) {
                Text(
                    text = stringResource(R.string.sports_notify_me_when_followed_teams_play),
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo
                )
            } else if (game.state == GameState.UPCOMING) {
                MobileReminderToggleRow(
                    label = stringResource(R.string.sports_remind_me_when_this_game_starts),
                    checked = reminderRequested,
                    onToggle = onToggleReminder
                )
            } else if (reminderRequested) {
                Text(
                    text = stringResource(R.string.sports_reminder_set_this_game_has_started),
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                summary?.takeIf { SportsDetailRules.hasStats(it) }?.let { stats ->
                    StatsSectionMobile(game = game, summary = stats)
                }

                SportsDetailRules.detailRows(game).forEach { row ->
                    DetailRowMobile(label = row.label, value = row.value)
                }

                val leaderLines = SportsDetailRules.leaderLines(game)
                if (leaderLines.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.sports_leaders),
                        style = MaterialTheme.typography.labelSmall,
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    leaderLines.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = KBTextHi
                        )
                    }
                }

                if (backups.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.sports_backup_channels),
                        style = MaterialTheme.typography.labelSmall,
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    backups.forEach { backup ->
                        KBButton(
                            label = backup.displayName.ifBlank { backup.name }.uppercase(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onManualPick(backup)
                                onPlay(listOf(backup) + channels.filter { it.id != backup.id })
                            }
                        )
                    }
                }
            }

            if (channel != null && SportsDetailRules.watchOffered(game)) {
                KBButton(
                    label = SportsDetailRules.watchLabel(
                        true,
                        channelName = channel.displayName.ifBlank { channel.name }
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onPlay(channels) }
                )
            } else {
                KBButton(
                    label = if (channel != null) {
                        SportsDetailRules.statusLine(game, rememberUse24HourClock())
                    } else {
                        SportsDetailRules.watchLabel(
                            hasChannel = false,
                            lineupMissing = lineupMissing,
                            matchingDone = matchingDone
                        )
                    },
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {}
                )
            }
        }
    }
}

@Composable
private fun DetailHeaderMobile(game: SportsGame) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamColumnMobile(
                game = game,
                team = game.away,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "@",
                style = MaterialTheme.typography.titleSmall,
                color = KBTextLo,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
            TeamColumnMobile(
                game = game,
                team = game.home,
                alignEnd = true,
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = SportsDetailRules.statusLine(game, rememberUse24HourClock()),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (game.state == GameState.LIVE) KBDanger else KBTextLo
        )

        Text(
            text = SportsDetailRules.scoreLine(game),
            style = MaterialTheme.typography.headlineMedium,
            fontFamily = InterFamily,
            fontWeight = FontWeight.Bold,
            color = KBTextHi,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun TeamColumnMobile(
    game: SportsGame,
    team: SportsTeam,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start
    ) {
        TeamMarkMobile(team = team)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (SportsDetailRules.possesses(game, team)) {
                PossessionBallMobile()
                Spacer(modifier = Modifier.width(6.dp))
            }
            val code = listOfNotNull(
                team.rank?.let { "#$it" },
                team.abbreviation.ifBlank { team.displayName }
            ).joinToString(" ")
            Text(
                text = listOfNotNull(
                    code,
                    team.record?.trim()?.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatsSectionMobile(game: SportsGame, summary: EspnGameSummary) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = SportsDetailRules.statsHeading(game),
            style = MaterialTheme.typography.labelSmall,
            color = KBTextLo,
            modifier = Modifier.padding(top = 4.dp)
        )

        if (game.state != GameState.FINAL) {
            // A finished game's probability is 0 or 100 by definition, so the
            // bar is dropped under FINAL STATS exactly as on TV.
            summary.homeWinProbability?.let { chance ->
                WinProbabilityBarMobile(game = game, homePercent = chance)
            }
        }

        summary.teamStats.forEach { (label, awayValue, homeValue) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised.copy(alpha = 0.45f), KBShapeRow)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = awayValue,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextHi,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1.4f)
                )
                Text(
                    text = homeValue,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextHi,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        summary.lastPlay?.takeIf { it.isNotBlank() }?.let { play ->
            Text(
                text = stringResource(R.string.sports_last_play, play),
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = KBTextLo,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WinProbabilityBarMobile(game: SportsGame, homePercent: Int) {
    val home = homePercent.coerceIn(0, 100)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(KBShapePill)
                .background(KBSurfaceRaised)
        ) {
            // Both segments keep a minimum weight, so a 100% bar still shows the
            // sliver of the other side.
            Box(
                modifier = Modifier
                    .weight((100 - home).coerceAtLeast(1).toFloat())
                    .fillMaxHeight()
                    .background(teamBarColorMobile(game.away.colorHex, KBTextLo))
            )
            Box(
                modifier = Modifier
                    .weight(home.coerceAtLeast(1).toFloat())
                    .fillMaxHeight()
                    .background(teamBarColorMobile(game.home.colorHex, KBAccent))
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(
                R.string.sports_home_percent,
                game.home.abbreviation.ifBlank { game.home.displayName }.uppercase(),
                homePercent
            ),
            style = MaterialTheme.typography.labelSmall,
            color = KBTextHi
        )
    }
}

@Composable
private fun DetailRowMobile(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = KBTextLo,
            modifier = Modifier.width(88.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = KBTextHi,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TournamentDetailSheetMobile(
    event: TournamentEvent,
    reminderRequested: Boolean = false,
    remindersEnabled: Boolean = true,
    leagueEnabled: Boolean = true,
    editingLocked: Boolean = false,
    onToggleReminder: () -> Unit = {},
    channels: List<IptvChannel>,
    lineupMissing: Boolean,
    matchingDone: Boolean,
    onManualPick: (IptvChannel) -> Unit,
    onPlay: (List<IptvChannel>) -> Unit,
    onClose: () -> Unit
) {
    val channel = channels.firstOrNull()
    val backups = channels.drop(1)

    Dialog(onDismissRequest = onClose) {
        KBDialogPanel(
            title = stringResource(R.string.sports_tournament),
            subtitle = event.name.ifBlank { event.league },
            modifier = Modifier.fillMaxHeight(0.92f),
            fillHeight = true
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = SportsDetailRules.statusLine(event, rememberUse24HourClock()),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (event.state == GameState.LIVE) KBDanger else KBTextLo
                )
                Text(
                    text = SportsLeagues.byPath(event.league)?.let {
                        SportsText.leagueDisplayName(it)
                    } ?: event.league
                        .uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!editingLocked && remindersEnabled && leagueEnabled &&
                    event.state == GameState.UPCOMING
                ) {
                    MobileReminderToggleRow(
                        label = stringResource(R.string.sports_remind_tournament),
                        checked = reminderRequested,
                        onToggle = onToggleReminder
                    )
                }
                SportsDetailRules.detailRows(event).forEach { row: GameDetailRow ->
                    DetailRowMobile(label = row.label, value = row.value)
                }

                if (event.leaders.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.sports_leaders),
                        style = MaterialTheme.typography.labelSmall,
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    LeaderboardMobile(leaders = event.leaders)
                }

                Text(
                    text = stringResource(R.string.sports_channel),
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo,
                    modifier = Modifier.padding(top = 6.dp)
                )
                ChannelLineMobile(
                    channel = channel,
                    lineupMissing = lineupMissing,
                    matchingDone = matchingDone
                )

                if (backups.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.sports_backup_channels),
                        style = MaterialTheme.typography.labelSmall,
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    backups.forEach { backup ->
                        KBButton(
                            label = backup.displayName.ifBlank { backup.name }.uppercase(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onManualPick(backup)
                                onPlay(listOf(backup) + channels.filter { it.id != backup.id })
                            }
                        )
                    }
                }
            }

            if (channel != null && SportsDetailRules.watchOffered(event)) {
                KBButton(
                    label = SportsDetailRules.watchLabel(
                        true,
                        channelName = channel.displayName.ifBlank { channel.name }
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onPlay(channels) }
                )
            } else {
                KBButton(
                    label = if (channel != null) {
                        SportsDetailRules.statusLine(event, rememberUse24HourClock())
                    } else {
                        SportsDetailRules.watchLabel(
                            hasChannel = false,
                            lineupMissing = lineupMissing,
                            matchingDone = matchingDone
                        )
                    },
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {}
                )
                KBButton(
                    label = stringResource(R.string.action_close),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onClose
                )
            }
        }
    }
}

// ── Follow teams ───────────────────────────────────────────────────────

@Composable
private fun FavoriteTeamsDialogMobile(
    game: SportsGame,
    favoriteKeys: Set<String>,
    onToggle: (SportsTeam, Boolean) -> Unit,
    onClose: () -> Unit
) {
    Dialog(onDismissRequest = onClose) {
        KBDialogPanel(title = stringResource(R.string.sports_follow_teams)) {
            Text(
                text = game.name,
                style = MaterialTheme.typography.bodySmall,
                color = KBTextLo,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            listOf(game.away, game.home).forEach { team ->
                val followed = team.favoriteKey in favoriteKeys
                KBCard(
                    onClick = { onToggle(team, !followed) },
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeRow)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TeamMarkMobile(team = team)
                            Text(
                                text = team.displayName.ifBlank { team.abbreviation },
                                style = MaterialTheme.typography.bodyMedium,
                                color = KBTextHi,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (followed) stringResource(R.string.sports_following) else stringResource(R.string.sports_follow),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (followed) KBOnAccent else KBTextLo,
                            modifier = Modifier
                                .background(
                                    if (followed) KBAccent else KBSurfaceRaised,
                                    KBShapePill
                                )
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.sports_your_teams_get_a_favorites_tab_of),
                style = MaterialTheme.typography.labelSmall,
                color = KBTextLo
            )

            KBButton(label = stringResource(R.string.action_done), onClick = onClose)
        }
    }
}

/**
 * One team's season (spec audit 2026-11-18, Sports M2's second half).
 *
 * The phone's copy of the TV sheet, and the same view: the whole season, split
 * into what is on now, what is next and what has been played. Reached from a
 * game's sheet, where either side offers it - the hub had no team-centric view at
 * all before this, so a followed team's next fixture existed only if it happened
 * to be in the current window.
 *
 * FOLLOWING is the header's chip, because this is the one screen where a team is
 * the subject: following is also the reminder opt-in, so the same call the cards
 * use re-arms the schedule.
 */
@Composable
private fun TeamScheduleSheetMobile(
    state: TeamScheduleState,
    favorite: Boolean,
    onToggleFavorite: (Boolean) -> Unit,
    onOpenGame: (SportsGame) -> Unit,
    onClose: () -> Unit,
    // The failed branch's TRY AGAIN, defaulted like the TV sheet's.
    onRetry: () -> Unit = {},
    editingLocked: Boolean = false
) {
    val groups = SportsTeamScheduleRules.groups(state.games)
    Dialog(onDismissRequest = onClose) {
        KBDialogPanel(
            title = state.team.displayName.uppercase(),
            subtitle = listOfNotNull(
                state.team.league?.let { path ->
                    SportsLeagues.byPath(path)?.let { SportsText.leagueDisplayName(it) }
                },
                when {
                    state.loading -> null
                    groups.isEmpty -> null
                    else -> "${groups.total} games"
                }
            ).joinToString(" • "),
            modifier = Modifier.fillMaxHeight(0.92f)
        ) {
            if (!editingLocked) {
                KBButton(
                    label = if (favorite) stringResource(R.string.sports_following) else stringResource(R.string.sports_follow),
                    onClick = { onToggleFavorite(!favorite) }
                )
            }

            when {
                state.loading -> SportsStatusMobile(
                    title = stringResource(R.string.sports_loading_the_season),
                    message = stringResource(
                        R.string.sports_fetching_team_schedule,
                        state.team.displayName
                    ),
                    modifier = Modifier.fillMaxSize()
                )

                state.failed -> SportsStatusMobile(
                    title = stringResource(R.string.sports_couldnt_reach_espn),
                    message = stringResource(R.string.sports_this_teams_season_didnt_load),
                    // The phone's own retry wording, the same the standings
                    // failure uses - and the same fix: the season must not be
                    // the one hub failure with no action (spec 2026-11-30, G2).
                    actionLabel = stringResource(R.string.action_try_again),
                    onAction = onRetry,
                    modifier = Modifier.fillMaxSize()
                )

                groups.isEmpty -> SportsStatusMobile(
                    title = stringResource(R.string.sports_no_games_yet),
                    message = SportsTeamScheduleRules.emptyLine(groups).orEmpty(),
                    modifier = Modifier.fillMaxSize()
                )

                else -> LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    teamScheduleGroupMobile("LIVE", groups.live, onOpenGame)
                    teamScheduleGroupMobile("UPCOMING", groups.upcoming, onOpenGame)
                    teamScheduleGroupMobile("RESULTS", groups.final, onOpenGame)
                }
            }

            KBButton(label = stringResource(R.string.action_close), onClick = onClose)
        }
    }
}

/** One heading and its rows, in the order a season is read. */
private fun LazyListScope.teamScheduleGroupMobile(
    title: String,
    games: List<SportsGame>,
    onOpenGame: (SportsGame) -> Unit
) {
    if (games.isEmpty()) return
    item(key = "team-schedule-$title") {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = KBTextLo,
            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
        )
    }
    itemsIndexed(games, key = { _, game -> "${title}-${game.id}" }) { _, game ->
        TeamScheduleRowMobile(game = game, onClick = { onOpenGame(game) })
    }
}

/** One fixture in a season: when, who, and what happened. */
@Composable
private fun TeamScheduleRowMobile(game: SportsGame, onClick: () -> Unit) {
    KBCard(onClick = onClick, shape = KBShapeRow, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(KBSurfaceRaised, KBShapeRow)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = SportsTeamScheduleRules.matchupLine(game),
                    style = MaterialTheme.typography.bodyMedium,
                    color = KBTextHi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    // The same words the cards use, and the score in the hub's
                    // own shape, so a season row and a card never disagree.
                    text = if (game.state == GameState.UPCOMING) {
                        SportsDetailRules.statusLine(game, rememberUse24HourClock())
                    } else {
                        stringResource(
                            R.string.sports_detail_status_line,
                            SportsDetailRules.statusLine(game, rememberUse24HourClock()),
                            SportsDetailRules.scoreLine(game)
                        )
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (game.state == GameState.LIVE) KBDanger else KBTextLo
                )
            }
            Text(
                text = SportsTeamScheduleRules.dateLine(game, rememberUse24HourClock()),
                style = MaterialTheme.typography.labelSmall,
                color = KBTextLo
            )
        }
    }
}

// ── Leagues panel ──────────────────────────────────────────────────────

@Composable
private fun LeaguesPanelMobile(
    enabled: Set<String>,
    order: List<String>,
    reminders: Boolean,
    onToggle: (String, Boolean) -> Unit,
    onToggleReminders: (Boolean) -> Unit,
    onMove: (String, Int) -> Unit,
    onClearMemory: () -> Unit,
    onOpenFavorites: () -> Unit = {},
    onOpenReminders: () -> Unit = {},
    onClose: () -> Unit
) {
    Dialog(onDismissRequest = onClose) {
        KBDialogPanel(
            title = stringResource(R.string.sports_leagues),
            subtitle = stringResource(R.string.sports_only_enabled_leagues_are_fetched_and_shown),
            modifier = Modifier.fillMaxHeight(0.9f)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val ordered = SportsLeagues.ordered(order)
                ordered.forEachIndexed { index, league ->
                    LeagueToggleRowMobile(
                        league = league,
                        checked = league.path in enabled,
                        onToggle = { on -> onToggle(league.path, on) },
                        canMoveUp = index > 0,
                        canMoveDown = index < ordered.lastIndex,
                        onMoveUp = { onMove(league.path, -1) },
                        onMoveDown = { onMove(league.path, 1) }
                    )
                }

                Text(
                    text = stringResource(R.string.sports_game_reminders),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextLo,
                    modifier = Modifier.padding(top = 8.dp)
                )
                KBCard(
                    onClick = { onToggleReminders(!reminders) },
                    shape = KBShapeRow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            role = Role.Switch
                            toggleableState = ToggleableState(reminders)
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeRow)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.sports_notify_me_when_followed_teams_play),
                            style = MaterialTheme.typography.bodyMedium,
                            color = KBTextHi,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        com.kennyb1201.kbstream.ui.components.KBSwitch(
                            checked = reminders
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.sports_channel_memory),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextLo,
                    modifier = Modifier.padding(top = 8.dp)
                )
                ClearMemoryRowMobile(onClear = onClearMemory)
                KBButton(label = stringResource(R.string.sports_favorites_manager), onClick = onOpenFavorites)
                KBButton(label = stringResource(R.string.sports_armed_reminders), onClick = onOpenReminders)
            }

            KBButton(label = stringResource(R.string.action_done), onClick = onClose)
        }
    }
}

@Composable
private fun LeagueToggleRowMobile(
    league: SportsLeague,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KBCard(
            onClick = { onToggle(!checked) },
            shape = KBShapeRow,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    role = Role.Switch
                    toggleableState = ToggleableState(checked)
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised, KBShapeRow)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = SportsText.leagueDisplayName(league),
                    style = MaterialTheme.typography.bodyMedium,
                    color = KBTextHi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                com.kennyb1201.kbstream.ui.components.KBSwitch(
                    checked = checked
                )
            }
        }
        KBButton(
            label = "",
            leadingIcon = androidx.compose.material.icons.Icons.Filled.KeyboardArrowUp,
            contentDescription = stringResource(R.string.sports_move_league_up),
            enabled = canMoveUp,
            onClick = onMoveUp
        )
        KBButton(
            label = "",
            leadingIcon = androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown,
            contentDescription = stringResource(R.string.sports_move_league_down),
            enabled = canMoveDown,
            onClick = onMoveDown
        )
    }
}

@Composable
private fun ClearMemoryRowMobile(onClear: () -> Unit) {
    var cleared by remember { mutableStateOf(false) }
    LaunchedEffect(cleared) {
        if (cleared) {
            kotlinx.coroutines.delay(1_500)
            cleared = false
        }
    }

    KBCard(
        onClick = {
            onClear()
            cleared = true
        },
        shape = KBShapeRow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(KBSurfaceRaised, KBShapeRow)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.sports_forget_learned_channel_picks),
                style = MaterialTheme.typography.bodyMedium,
                color = KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (cleared) stringResource(R.string.sports_cleared) else stringResource(R.string.addons_clear),
                style = MaterialTheme.typography.labelSmall,
                color = if (cleared) KBOnAccent else KBTextLo,
                modifier = Modifier
                    .background(if (cleared) KBAccent else KBSurfaceRaised, KBShapePill)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
    }
}

// ── Shared bits ────────────────────────────────────────────────────────

/**
 * The sharing of one LIVE beat, paused while a sheet covers the slate and held
 * still for a reduced-motion viewer - the TV page's two rules, kept because a
 * phone has even less reason to run a clock nobody can see.
 */
@Composable
private fun rememberLivePulseMobile(enabled: Boolean): State<Float> {
    val held = remember { mutableStateOf(1f) }
    val reducedMotion = rememberReducedMotion()
    if (reducedMotion || !enabled) return held
    val transition = rememberInfiniteTransition(label = stringResource(R.string.sports_sportslivemobile))
    return transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse),
        label = stringResource(R.string.sports_sportslivepulsemobile)
    )
}

/**
 * The phone's live dot, on the same draw-phase rule as the TV page's (2026-12-06,
 * see `LiveDot` in SportsHubScreen): the pulse is a layer property read while
 * drawing, so the beat never recomposes the dot or the card around it.
 */
@Composable
private fun LiveDotMobile(pulse: State<Float>, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(9.dp)
            .graphicsLayer { alpha = pulse.value }
            .background(KBDanger, CircleShape)
    )
}

/** ESPN's club colour as a plate tint, or null when it is unusable/dark. */
private fun clubTintMobile(colorHex: String?): androidx.compose.ui.graphics.Color? {
    val clean = colorHex?.trim()?.removePrefix("#") ?: return null
    if (clean.length != 6) return null
    val value = clean.toLongOrNull(16) ?: return null
    val red = ((value shr 16) and 0xFF) / 255f
    val green = ((value shr 8) and 0xFF) / 255f
    val blue = (value and 0xFF) / 255f
    if (red + green + blue < 0.35f) return null
    return androidx.compose.ui.graphics.Color(red, green, blue).copy(alpha = 0.28f)
}

private fun teamLabelMobile(team: SportsTeam): String =
    team.shortName?.takeIf { it.isNotBlank() }
        ?: team.abbreviation.takeIf { it.isNotBlank() }
        ?: team.displayName

private fun initialsMobile(team: SportsTeam): String {
    val source = team.abbreviation.ifBlank { team.displayName }
    return source.split(' ', '-')
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .take(2)
        .joinToString("")
        .ifBlank { source.take(2).uppercase() }
}

/** Live scores read bright, finals dim, and an unstarted game shows nothing. */
private fun scoreColor(
    game: SportsGame,
    team: SportsTeam
): androidx.compose.ui.graphics.Color {
    if (team.score.isNullOrBlank()) return KBTextLo
    return when (game.state) {
        GameState.LIVE -> KBTextHi
        GameState.FINAL -> KBTextHi
        GameState.UPCOMING -> KBTextHi
    }
}

/** A solid team colour for the probability bar, or [fallback] when unusable. */
private fun teamBarColorMobile(
    colorHex: String?,
    fallback: androidx.compose.ui.graphics.Color
): androidx.compose.ui.graphics.Color {
    val clean = colorHex?.trim()?.removePrefix("#") ?: return fallback
    if (clean.length != 6) return fallback
    val value = clean.toLongOrNull(16) ?: return fallback
    val red = ((value shr 16) and 0xFF) / 255f
    val green = ((value shr 8) and 0xFF) / 255f
    val blue = (value and 0xFF) / 255f
    if (red + green + blue < 0.35f) return fallback
    return androidx.compose.ui.graphics.Color(red, green, blue)
}

@Composable
private fun FavoritesManagerDialogMobile(
    favoriteKeys: Set<String>,
    teams: Map<String, com.kennyb1201.kbstream.data.sports.SportsTeam>,
    editingLocked: Boolean,
    onUnfollow: (String) -> Unit,
    onClose: () -> Unit
) {
    Dialog(onDismissRequest = onClose) {
        KBDialogPanel(title = stringResource(R.string.sports_favorites_manager)) {
            Text(
                text = stringResource(R.string.sports_followed_teams),
                style = MaterialTheme.typography.labelLarge,
                color = KBTextLo
            )
            if (favoriteKeys.isEmpty()) {
                Text(
                    text = stringResource(R.string.sports_no_followed_teams),
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    favoriteKeys.sorted().forEach { key ->
                        val team = teams[key]
                        val name = team?.let { it.displayName.ifBlank { it.abbreviation } }
                            ?.takeIf { it.isNotBlank() } ?: key
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = KBTextHi,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            KBButton(
                                label = stringResource(R.string.sports_unfollow),
                                enabled = !editingLocked,
                                onClick = { onUnfollow(key) }
                            )
                        }
                    }
                }
            }
            KBButton(label = stringResource(R.string.action_done), onClick = onClose)
        }
    }
}

@Composable
private fun RemindersDialogMobile(
    requests: Set<String>,
    names: Map<String, String>,
    editingLocked: Boolean,
    onCancel: (String) -> Unit,
    onClose: () -> Unit
) {
    Dialog(onDismissRequest = onClose) {
        KBDialogPanel(title = stringResource(R.string.sports_armed_reminders)) {
            if (requests.isEmpty()) {
                Text(
                    text = stringResource(R.string.sports_no_armed_reminders),
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    requests.sorted().forEach { id ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = names[id] ?: id,
                                style = MaterialTheme.typography.bodyMedium,
                                color = KBTextHi,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            KBButton(
                                label = stringResource(R.string.sports_cancel_reminder),
                                enabled = !editingLocked,
                                onClick = { onCancel(id) }
                            )
                        }
                    }
                }
            }
            KBButton(label = stringResource(R.string.action_done), onClick = onClose)
        }
    }
}
