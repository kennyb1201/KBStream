package com.kennyb1201.kbstream.ui.kb

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.kb.KBContentItem
import com.kennyb1201.kbstream.data.library.LibraryIds
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.ui.browse.BrowseReturnDecision
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.browseReturnDecision
import com.kennyb1201.kbstream.ui.browse.kbFolderBrowseScreenKey
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.browse.revealBrowseReturnRail
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.LocalPosterMenuHost
import com.kennyb1201.kbstream.ui.components.PosterMenuCallerRow
import com.kennyb1201.kbstream.ui.components.PosterMenuSpec
import com.kennyb1201.kbstream.ui.components.WatchedState
import com.kennyb1201.kbstream.ui.components.posterCardMenuActions
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.rememberPosterMenuLabelBundle
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * One imported KB folder. Layout comes from the folder's viewMode:
 *  - FOLLOW_LAYOUT (default): hero + rails visually identical to Home —
 *    same clearlogo, gradients, metadata line, inline trailers, and the
 *    global Landscape Cards / Show Catalog Type toggles
 *  - ROWS: plain rail list, no hero
 *  - GRID: poster grid of the merged items
 */
@Composable
fun KBFolderScreen(
    folderId: String,
    onBack: () -> Unit,
    onItemClick: (
        type: String,
        imdbId: String,
        poster: String?,
        backdrop: String?,
        title: String?
    ) -> Unit,
    viewModel: KBFolderViewModel = hiltViewModel()
) {
    // Both form factors leave the folder on Back, and the touch page has no
    // handler of its own - it inherited the shell's arm. A migrated kind has
    // none, so the landing is registered above the branch; the D-pad page's own
    // handler sits below and registers later, so it still wins there.
    BackHandler(onBack = onBack)

    // The phone entry: the same ViewModel, folder load and navigation calls,
    // drawn as the collection's poster grid. One branch; the TV page below is
    // unchanged (see KBFolderScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        com.kennyb1201.kbstream.ui.mobile.KBFolderScreenMobile(
            folderId = folderId,
            // Same pop as system back: the folder's returnTo.
            onBack = onBack,
            onItemClick = onItemClick,
            viewModel = viewModel
        )
        return
    }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val resolvedIds by viewModel.resolvedIds.collectAsStateWithLifecycle()
    val selectedSourceId by viewModel.selectedSourceId.collectAsStateWithLifecycle()
    val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()

    var menuTarget by remember { mutableStateOf<KBContentItem?>(null) }

    // Long-press "Open in Grid": show this folder as a GRID whatever its
    // manifest viewMode says. The choice is recorded against the folder (see
    // [KBFolderViewModel.setGridOverride]), so it survives Back and a relaunch
    // and the folder opens the way it was left; the menu carries the way back
    // ("Show as Rails"), which is the only thing that clears it.
    //
    // Seeded from the ViewModel, which outlives the trip into a title's Detail
    // page: this composable does not, so a `remember` alone lost the override on
    // the way back - the folder came back in its manifest layout, and the grid's
    // own return record (a card and a position, no rail) had no rail layout that
    // could put the D-pad back on it (see [KBFolderViewModel.setGridOverride]).
    var showAsGrid by remember(folderId) {
        mutableStateOf(viewModel.gridOverrideActive(folderId))
    }

    // Everything a return out of Detail needs, owned HERE rather than in the
    // layout below: that trip disposes this whole composable and every scroll
    // position in it, which is why the folder used to reopen at the top with
    // the D-pad on whatever the framework picked (see [BrowseReturnFocus]).
    val browseReturnKey = remember(folderId) { kbFolderBrowseScreenKey(folderId) }
    // Keyed on the folder like every neighbour here (the return state, the
    // records, the card registry): the plain `rememberLazy*State()` survived a
    // route-argument swap IN PLACE - a folder opened from inside a folder - so
    // the incoming folder inherited the outgoing one's scroll position. Same
    // shape as the Library grid and BrowseBrowser, both of which key theirs.
    val browseListState = remember(folderId) { LazyListState() }
    val browseGridState = remember(folderId) { LazyGridState() }
    val returnFocusRequester = remember { FocusRequester() }
    // Where an ordinary open puts the D-pad: the page's own first card. The
    // folder used to place no entry focus at all, which left the first D-pad
    // press to the framework's own traversal - with the hero and the source
    // chips just as reachable as the first poster is. Every sibling browse page
    // pins its own first card the same way (see TagScreen's focusFirstCard).
    val entryFocusRequester = remember { FocusRequester() }
    // Fallback for a menu action that removes the last card of a rail: land on
    // the source-tab row when it is drawn, otherwise on the page's first card.
    val tabFocusRequester = remember { FocusRequester() }
    var returnTarget by remember(folderId) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    var returnAttempts by remember(folderId) { mutableStateOf(0) }
    // When the held record was first waited for, so a rail whose load failed
    // hands the D-pad back to the first card instead of holding it for ever
    // (see [BROWSE_RETURN_WAIT_MS]).
    var returnWaitStartMs by remember(folderId) { mutableStateOf(0L) }
    // Whether this page's focus has been placed - on the card a return came back
    // for, or on the page's own first card for an ordinary open. Set by the
    // landing itself, never before it: the rails stream in one at a time, and a
    // flag raised ahead of a request that never landed would leave the rest of
    // the page's arrivals skipping the landing.
    var returnHandled by remember(folderId) { mutableStateOf(false) }

    // Where the open long-press menu hands the D-pad back. Every other surface
    // stashes the pressed card's requester and restores it; this one follows
    // the Library instead, because a Hide takes the card off the rail - so the
    // SUCCESSOR's key is captured while the pressed card is still there to name
    // it, and resolved when the menu closes.
    val cardFocusRequesters = remember(folderId) {
        mutableMapOf<String, FocusRequester>()
    }
    var menuSuccessorKey by remember { mutableStateOf<String?>(null) }
    var menuReturnTarget by remember {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    var menuRestoreKey by remember { mutableStateOf<String?>(null) }
    var restoreFocusSignal by remember { mutableStateOf(0) }
    // Set by the Hide row on its way through [PosterContextMenu.onBeforeHide],
    // so the dismiss that follows it knows the pressed card is leaving rather
    // than staying.
    var menuHidePending by remember { mutableStateOf(false) }

    fun closeMenu(restoreKey: String?) {
        menuTarget = null
        menuSuccessorKey = null
        menuReturnTarget = null
        menuHidePending = false
        menuRestoreKey = restoreKey
        restoreFocusSignal++
    }

    LaunchedEffect(restoreFocusSignal) {
        if (restoreFocusSignal == 0) return@LaunchedEffect
        val key = menuRestoreKey
        menuRestoreKey = null
        // A dismiss owes the D-pad the card that was pressed; a Hide owes it
        // the card that took its place, which is the only one still on the
        // rail by the time this runs. A null key (the rail's last card went)
        // falls back to the tab row (or first card), never to nowhere.
        val landed = landFocusOn(key?.let { cardFocusRequesters[it] })
        if (!landed) {
            val fallback = if (state.showAllTab && state.rails.size >= 2) {
                tabFocusRequester
            } else {
                entryFocusRequester
            }
            landFocusOn(fallback)
        }
    }

    val profileEpoch by viewModel.profileEpoch.collectAsStateWithLifecycle()

    // Keyed on the switch epoch as well as the route: the picker always lands
    // Home (so a switch disposes this page and this effect is an ordinary
    // entry), but a switch that arrives while the page is open drops the
    // folder - see [KBFolderViewModel.profileEpoch] - and this is what loads it
    // again, against the incoming profile.
    LaunchedEffect(folderId, profileEpoch) {
        viewModel.loadById(folderId)
    }

    // Puts the page back where the viewer left it when its Detail page was
    // opened from here: the rail on screen, its row scrolled onto the card,
    // and the focus on that card. The rails arrive one at a time, so the
    // record is HELD until it is honoured - the rail holding the card can land
    // after the first one does, and a record read and then dropped would lose
    // the place it was raised for (see [BrowseReturnFocus]).
    LaunchedEffect(state.isLoading, state.rails, selectedSourceId) {
        if (state.isLoading) {
            // A new load is a new list: a position in the old one means
            // nothing.
            returnHandled = false
            returnTarget = null
            returnAttempts = 0
            returnWaitStartMs = 0L
            return@LaunchedEffect
        }
        if (returnHandled) return@LaunchedEffect
        // The wait starts when the record is read, not when a rail arrives: it
        // is what bounds holding the record at all.
        val recorded = returnTarget
            ?: BrowseReturnFocus.consume(browseReturnKey)
                .also { if (it != null) returnWaitStartMs = System.currentTimeMillis() }

        // An ordinary open - no record waiting for this page - takes the page's
        // own first card. A landing that missed leaves the flag false and the
        // next rail that streams in asks again; a landing that succeeded leaves
        // it true, so later arrivals never pull the D-pad back off the card the
        // viewer has moved to.
        if (recorded == null) {
            returnHandled = landFocusOn(entryFocusRequester)
            return@LaunchedEffect
        }

        returnTarget = recorded
        when (
            browseReturnDecision(
                recorded = recorded,
                arrivedRailKeys = state.rails.map { "rail:${it.sourceId}" }.toSet(),
                attemptsSpent = returnAttempts,
                waitStartMs = returnWaitStartMs,
                nowMs = System.currentTimeMillis()
            )
        ) {
            // The rail holding the card has not landed yet. Hold the record and
            // spend nothing: an arrival is not a landing try, and charging one
            // for it is what ran this page's budget out on its other rails (see
            // [browseReturnDecision]).
            BrowseReturnDecision.WAIT_FOR_RAIL -> return@LaunchedEffect

            BrowseReturnDecision.TRY_LANDING -> {
                returnAttempts++
                // The rail has to be on screen before its own row can scroll onto
                // the card, and a rail outside the viewport has composed nothing
                // at all.
                recorded.railKey?.let { railKey ->
                    browseListState.revealBrowseReturnRail(railKey, recorded.railIndex)
                }
                // A request against a card that is not composed yet is a silent
                // miss (requestFocus() answers false rather than throwing), and
                // the rails and the grid scroll themselves onto the card from
                // the record they are handed above.
                returnHandled = landFocusOn(returnFocusRequester)
                // The record is SPENT once the landing succeeded. Left in state
                // it is handed on to the layouts, whose scroll effects key on it
                // AND on the item list itself - so a Hide (the hidden title
                // leaves the list, changing that key) or a source-tab switch
                // re-ran the scroll straight back onto the card the viewer had
                // just left, fighting the successor-key restore the card
                // registry had resolved for the menu. A landing that did NOT
                // succeed keeps it: the retry budget is still spending it.
                if (returnHandled) returnTarget = null
            }

            // The recorded card could never be put back (its rail never
            // arrived, or the landing budget ran out), so the page falls back to
            // its own first card rather than leaving the D-pad wherever the
            // framework dropped it.
            BrowseReturnDecision.FIRST_CARD -> {
                returnHandled = landFocusOn(entryFocusRequester)
            }
        }
    }

    val folder = state.folder
    val menuContext = LocalContext.current
    val menuLabels = rememberPosterMenuLabelBundle()
    val menuHost = LocalPosterMenuHost.current
    val menuFeedback = rememberKBFeedback()
    val itemSemantics: (KBContentItem) -> List<KBCustomAction> = { item ->
        val normalizedType = when (item.type.lowercase()) {
            "series", "tv" -> "series"
            "movie" -> "movie"
            else -> item.type.lowercase()
        }
        val ids = LibraryIds.split(item.id)
        val libraryTarget = LibraryAddTarget(
            mediaType = normalizedType,
            imdbId = ids.imdbId ?: item.tmdbId?.let { resolvedIds["$normalizedType::$it"] },
            tmdbId = ids.tmdbId ?: item.tmdbId,
            title = item.title ?: "Untitled",
            year = item.year?.take(4)?.toIntOrNull(),
            posterUrl = item.posterUrl
        )
        val hide = hideTarget(
            item.title ?: "Untitled",
            item.type,
            item.posterUrl,
            listOf(item.id, item.tmdbId?.toString())
        )
        val watched = item.id.takeIf { it.startsWith("tt") }?.let { imdbId ->
            viewModel.watchedKey(imdbId, normalizedType) in watchedKeys
        } ?: item.tmdbId?.let { tmdbId ->
            val imdbId = resolvedIds["$normalizedType::$tmdbId"]
            (imdbId != null && viewModel.watchedKey(imdbId, normalizedType) in watchedKeys) ||
                viewModel.watchedKey(
                    WatchedStatusKeys.tmdbKeyId(tmdbId),
                    normalizedType
                ) in watchedKeys
        } ?: false
        val partiallyWatched = !watched && (item.id.takeIf { it.startsWith("tt") }?.let { imdbId ->
            viewModel.watchedKey(imdbId, normalizedType) in partialWatchedKeys
        } ?: item.tmdbId?.let { tmdbId ->
            val imdbId = resolvedIds["$normalizedType::$tmdbId"]
            (imdbId != null &&
                viewModel.watchedKey(imdbId, normalizedType) in partialWatchedKeys) ||
                viewModel.watchedKey(
                    WatchedStatusKeys.tmdbKeyId(tmdbId),
                    normalizedType
                ) in partialWatchedKeys
        } ?: false)
        val spec = kbFolderItemMenuSpec(
            showAsGrid = showAsGrid,
            watched = watched,
            partiallyWatched = partiallyWatched,
            hasHide = hide != null
        )
        posterCardMenuActions(
            context = menuContext,
            labels = menuLabels,
            spec = spec,
            host = menuHost,
            feedback = menuFeedback,
            libraryTarget = libraryTarget,
            hideTarget = hide,
            onClick = {
                viewModel.resolveAndNavigate(
                    item,
                    onUnresolvable = {
                        menuFeedback.show(
                            text = menuContext.getString(
                                R.string.library_no_details_page,
                                item.title ?: "Untitled"
                            )
                        )
                    }
                ) { type, imdbId ->
                    onItemClick(type, imdbId, item.posterUrl, item.backdropUrl, item.title)
                }
            },
            onWatched = {
                if (watched) viewModel.markUnwatched(item) else viewModel.markAsWatched(item)
            },
            onMarkWatched = { viewModel.markAsWatched(item) },
            onMarkUnwatched = { viewModel.markUnwatched(item) },
            callers = mapOf(
                "grid_toggle" to {
                    showAsGrid = !showAsGrid
                    viewModel.setGridOverride(if (showAsGrid) folderId else null)
                }
            )
        )
    }
    val layoutMode = if (showAsGrid) {
        KBLayoutModes.Mode.GRID
    } else {
        KBLayoutModes.fromViewMode(folder?.viewMode)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
    ) {
        CompositionLocalProvider(LocalKBFolderItemMenuActions provides itemSemantics) {
        CompositionLocalProvider(LocalKBFolderTabFocusRequester provides tabFocusRequester) {
        KBFolderBody(
            layoutMode = layoutMode,
            viewModel = viewModel,
            state = state,
            resolvedIds = resolvedIds,
            selectedSourceId = selectedSourceId,
            watchedKeys = watchedKeys,
            partialWatchedKeys = partialWatchedKeys,
            onSelectSource = viewModel::selectSource,
            browseReturnKey = browseReturnKey,
            listState = browseListState,
            gridState = browseGridState,
            focusRegistry = cardFocusRequesters,
            returnTarget = returnTarget,
            returnFocusRequester = returnFocusRequester,
            entryFocusRequester = entryFocusRequester,
            onOpenItem = { item, target ->
                viewModel.resolveAndNavigate(
                    item,
                    onUnresolvable = {
                        menuFeedback.show(
                            text = menuContext.getString(
                                R.string.library_no_details_page,
                                item.title ?: "Untitled"
                            )
                        )
                    }
                ) { type, imdbId ->
                    // Remember this card only once it has a detail route, so
                    // an unresolvable press stays put with no stale record.
                    BrowseReturnFocus.record(target)
                    onItemClick(
                        type,
                        imdbId,
                        item.posterUrl,
                        item.backdropUrl,
                        item.title
                    )
                }
            },
            onLongPressItem = { item, successorKey, target ->
                menuTarget = item
                menuSuccessorKey = successorKey
                menuReturnTarget = target
            },
            // The error card's RETRY, re-running the load by id: the folder may
            // not have resolved at all, in which case only the route's own
            // resolve can answer (see KBFolderViewModel.retry).
            onRetryFolder = { viewModel.retry(folderId) }
        )
        }
        }
    }

    menuTarget?.let { item ->
        // Same watched-key normalization the rails use: TMDB items resolve
        // through the ViewModel's tmdbId -> imdb id map, addon items key on
        // their own imdb id.
        val normalizedType = when (item.type.lowercase()) {
            "series", "tv" -> "series"
            "movie" -> "movie"
            else -> item.type.lowercase()
        }
        val menuIds = LibraryIds.split(item.id)
        // Add-on items key on their own imdb id; a TMDB item checks the
        // resolved imdb flavor first, then its own `tmdb:<n>` one - the key it
        // has when the capped resolution pass never reached it (see
        // [WatchedStatusKeys]) - so the toggle matches the poster's badge.
        val menuWatched = item.id.takeIf { it.startsWith("tt") }?.let { imdbId ->
            viewModel.watchedKey(imdbId, normalizedType) in watchedKeys
        } ?: item.tmdbId?.let { tmdbId ->
            val imdbId = resolvedIds["$normalizedType::$tmdbId"]
            (imdbId != null && viewModel.watchedKey(imdbId, normalizedType) in watchedKeys) ||
                viewModel.watchedKey(
                    WatchedStatusKeys.tmdbKeyId(tmdbId),
                    normalizedType
                ) in watchedKeys
        } ?: false
        val menuPartiallyWatched = !menuWatched && (item.id.takeIf { it.startsWith("tt") }?.let { imdbId ->
            viewModel.watchedKey(imdbId, normalizedType) in partialWatchedKeys
        } ?: item.tmdbId?.let { tmdbId ->
            val imdbId = resolvedIds["$normalizedType::$tmdbId"]
            (imdbId != null &&
                viewModel.watchedKey(imdbId, normalizedType) in partialWatchedKeys) ||
                viewModel.watchedKey(
                    WatchedStatusKeys.tmdbKeyId(tmdbId),
                    normalizedType
                ) in partialWatchedKeys
        } ?: false)
        // The card the menu was raised on, by the key it is registered under
        // (see [kbFolderCardKey]).
        val menuCardKey = kbFolderCardKey(item)
        val watchedActions = if (menuPartiallyWatched) {
            listOf(
                PosterContextAction(
                    label = watchedMenuLabel(
                        isWatched = false,
                        mediaType = item.type
                    ),
                    description = watchedMenuDescription(
                        isWatched = false,
                        mediaType = item.type
                    )
                ) {
                    closeMenu(menuCardKey)
                    viewModel.markAsWatched(item)
                },
                PosterContextAction(
                    label = watchedMenuLabel(
                        isWatched = true,
                        mediaType = item.type
                    ),
                    description = watchedMenuDescription(
                        isWatched = true,
                        mediaType = item.type
                    )
                ) {
                    closeMenu(menuCardKey)
                    viewModel.markUnwatched(item)
                }
            )
        } else {
            listOf(
                PosterContextAction(
                    label = watchedMenuLabel(
                        isWatched = menuWatched,
                        mediaType = item.type
                    ),
                    description = watchedMenuDescription(
                        isWatched = menuWatched,
                        mediaType = item.type
                    )
                ) {
                    closeMenu(menuCardKey)
                    if (menuWatched) {
                        viewModel.markUnwatched(item)
                    } else {
                        viewModel.markAsWatched(item)
                    }
                }
            )
        }
        PosterContextMenu(
            title = item.title ?: "Untitled",
            // A KB row carries whatever its add-on sent: an IMDB id, a
            // "tmdb:123" id, or a stream key with the title id in its head
            // (LibraryIds strips that). When the head is a TMDB id, the one
            // this screen already resolved for the watched badge supplies the
            // IMDB half, so the add reaches the trackers.
            libraryTarget = LibraryAddTarget(
                mediaType = normalizedType,
                imdbId = menuIds.imdbId
                    ?: item.tmdbId?.let { resolvedIds["$normalizedType::$it"] },
                tmdbId = menuIds.tmdbId ?: item.tmdbId,
                title = item.title ?: "Untitled",
                year = item.year?.take(4)?.toIntOrNull(),
                posterUrl = item.posterUrl
            ),
            hideTarget = hideTarget(
                item.title ?: "Untitled",
                item.type,
                item.posterUrl,
                listOf(item.id, item.tmdbId?.toString())
            ),
            actions = listOf(
                PosterContextAction(
                    label = if (showAsGrid) "Show as Rails" else "Open in Grid",
                    description = if (showAsGrid) {
                        "Use this collection's own layout again"
                    } else {
                        "Browse this whole collection as a poster grid"
                    }
                ) {
                    // Nothing is leaving the rail here, so the D-pad goes back
                    // on the card that was pressed.
                    closeMenu(menuCardKey)
                    showAsGrid = !showAsGrid
                    // Recorded outside the composition, so the trip into a title's
                    // Detail page comes back to the grid (see the declaration).
                    // null here is the viewer turning the pin off.
                    viewModel.setGridOverride(if (showAsGrid) folderId else null)
                },
                PosterContextAction(
                    menuId = PosterMenuActionId.GO_TO_DETAILS,
                    label = stringResource(R.string.action_go_to_details),
                    description = "Open this title's detail page"
                ) {
                    // Capture the return record BEFORE the menu state is
                    // cleared; raise it only once the detail route resolves.
                    val returnTarget = menuReturnTarget
                    closeMenu(null)
                    viewModel.resolveAndNavigate(
                        item,
                        onUnresolvable = {
                            menuFeedback.show(
                                text = menuContext.getString(
                                    R.string.library_no_details_page,
                                    item.title ?: "Untitled"
                                )
                            )
                        }
                    ) { type, imdbId ->
                        returnTarget?.let { BrowseReturnFocus.record(it) }
                        onItemClick(
                            type,
                            imdbId,
                            item.posterUrl,
                            item.backdropUrl,
                            item.title
                        )
                    }
                }
            ) + watchedActions,
            // The Hide row announces itself here, before it removes anything:
            // the rail is filtered by hidden titles, so the pressed card is
            // gone by the next frame and the card owed the D-pad is the
            // successor named while the pressed one was still there.
            onBeforeHide = { menuHidePending = true },
            onDismiss = {
                val wasHidden = menuHidePending
                closeMenu(if (wasHidden) menuSuccessorKey else menuCardKey)
            }
        )
    }

    BackHandler {
        // One press, one outcome: the layout is a recorded choice, so Back just
        // leaves the folder. It used to restore the folder's own layout first
        // and exit on a second press, which is what threw the pin away - and
        // the menu's own "Show as Rails" is now where that choice is made.
        onBack()
    }
}

/**
 * The folder card's menu shape: library, hide, taste, details, watched toggle
 * and the grid/rails layout row. Shared by the folder screen and its tests.
 */
internal fun kbFolderItemMenuSpec(
    showAsGrid: Boolean,
    watched: Boolean,
    partiallyWatched: Boolean = false,
    hasHide: Boolean = true
): PosterMenuSpec = PosterMenuSpec(
    hasLibrary = true,
    hasHide = hasHide,
    hasTaste = hasHide,
    hasGoToDetails = true,
    hasWatchedToggle = true,
    watched = when {
        watched -> WatchedState.FULLY
        partiallyWatched -> WatchedState.PARTLY
        else -> WatchedState.NONE
    },
    callerRows = listOf(
        PosterMenuCallerRow(
            handlerKey = "grid_toggle",
            label = if (showAsGrid) "Show as Rails" else "Open in Grid"
        )
    )
)

/** Per-card menu actions for the folder bodies, provided by KBFolderScreen. */
internal val LocalKBFolderItemMenuActions =
    staticCompositionLocalOf<(KBContentItem) -> List<KBCustomAction>> { { emptyList() } }

/** The source-tab fallback requester, for a Hide that empties the last rail. */
internal val LocalKBFolderTabFocusRequester =
    staticCompositionLocalOf<FocusRequester?> { null }
