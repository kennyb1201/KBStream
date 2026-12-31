package com.kennyb1201.kbstream.ui.tag

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.home.HomeScreensaver
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import com.kennyb1201.kbstream.ui.screensaver.screensaverBrowseSlides
import com.kennyb1201.kbstream.ui.screensaver.screensaverWarmBrowseTitles
import com.kennyb1201.kbstream.ui.screensaver.studioScreensaverPool
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Size
import com.kennyb1201.kbstream.data.tmdb.StudioItem
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.components.InfiniteScrollEffect
import com.kennyb1201.kbstream.ui.components.localizedRailTitle
import com.kennyb1201.kbstream.ui.components.kbHeading
import com.kennyb1201.kbstream.ui.components.posterCardLabel
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KBSkeletonRailStack
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.imageOverridePosterUrl
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_DELAY_MS
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_STEPS
import com.kennyb1201.kbstream.ui.browse.BrowseReturnDecision
import com.kennyb1201.kbstream.ui.browse.BrowseRailSeeAllGrid
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.browseReturnDecision
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.glideLandingIndex
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import com.kennyb1201.kbstream.ui.browse.revealBrowseReturnRail
import com.kennyb1201.kbstream.ui.browse.tagBrowseScreenKey
import com.kennyb1201.kbstream.ui.browse.browseTitleIsWatched
import com.kennyb1201.kbstream.ui.browse.withoutWatched
import com.kennyb1201.kbstream.ui.components.KBRailAppendIndicator
import com.kennyb1201.kbstream.ui.home.RailPageTail
import com.kennyb1201.kbstream.ui.home.RailTailIndicator
import com.kennyb1201.kbstream.ui.library.LibraryFilterChip
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBScreenEdge
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.mobile.TagScreenMobile
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.delay

@Composable
fun TagScreen(
    id: Int,
    name: String,
    isKeyword: Boolean,
    // The phone's header arrow; the TV page draws no back control.
    onBack: () -> Unit,
    onNavigateDetail: (String, String) -> Unit = { _, _ -> },
    viewModel: TagViewModel = hiltViewModel()
) {
    // The phone entry: the same ViewModel, rails and card actions, laid out for
    // touch. One branch; the TV page below is unchanged (see
    // TagScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        TagScreenMobile(
            id = id,
            name = name,
            isKeyword = isKeyword,
            onBack = onBack,
            onNavigateDetail = onNavigateDetail,
            viewModel = viewModel
        )
        return
    }

    val sectionsRaw by viewModel.sections.collectAsStateWithLifecycle()
    val scopeEpoch by viewModel.scopeEpoch.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    // Poster geometry for the loading skeleton, so the placeholders occupy
    // exactly the space the real rails will.
    val posterSize = rememberPosterSize()
    val skeletonLandscape = rememberGlobalLandscape()
    val skeletonTileWidth = if (skeletonLandscape) {
        landscapeTileWidth(posterSize.width)
    } else {
        posterSize.width
    }
    val skeletonTileHeight = if (skeletonLandscape) {
        landscapeTileHeight(posterSize.width)
    } else {
        posterSize.height
    }
    val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val resolvedIds by viewModel.resolvedIds.collectAsStateWithLifecycle()
    // The UNWATCHED chip's state (spec 2026-11-29, F2).
    val hideWatched by viewModel.hideWatched.collectAsStateWithLifecycle()
    val mediaFilter by viewModel.mediaFilter.collectAsStateWithLifecycle()
    val minRating by viewModel.minRating.collectAsStateWithLifecycle()
    val yearFilter by viewModel.yearFilter.collectAsStateWithLifecycle()
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    // Read for the all-hidden branch below, whose only way out of the state it
    // describes is unhiding every title.
    val context = LocalContext.current
    // The viewer's poster choices, read as state so a pick repaints the header's
    // fan on the next frame (see ImageOverrides).
    val overridePaths = rememberImageOverridePaths()
    // Hidden titles are filtered out of the rails as they are read, so a
    // long-press Hide empties the rail it was pressed on (and the whole
    // screen, when that was the only rail left).
    //
    // The UNWATCHED chip is a SECOND pass over that result, not a second
    // condition inside it, because F5 has to know WHICH filter emptied the
    // page: a page whose every title is watched is not a page whose every title
    // is hidden, and only one of the two has UNHIDE ALL as its way out.
    val sectionsCross = remember(sectionsRaw, mediaFilter, minRating, yearFilter) {
        applyTagCrossFilters(sectionsRaw, mediaFilter, minRating, yearFilter)
    }
    val sectionsUnwatched = remember(sectionsCross, resolvedIds, hiddenTitleKeys) {
        sectionsCross.mapNotNull { section ->
            val visible = section.items.filterNot { railItem ->
                val mediaType = when (railItem.mediaType.lowercase()) {
                    "tv", "series" -> "series"
                    else -> "movie"
                }
                HiddenTitles.hides(
                    hiddenTitleKeys,
                    mediaType,
                    railItem.item.title ?: railItem.item.name,
                    railItem.item.releaseDate?.take(4)?.toIntOrNull()
                        ?: railItem.item.firstAirDate?.take(4)?.toIntOrNull(),
                    railItem.item.id.toString(),
                    resolvedIds[
                        viewModel.lookupKey(railItem.item.id, mediaType)
                    ]
                )
            }
            section.takeIf { visible.isNotEmpty() }?.copy(items = visible)
        }
    }
    // The chip's pass: the badge's own two-flavor watched test, over the copy
    // above. The canonical sections are never touched, so switching the chip
    // back off restores every title where it was, with no re-fetch (see
    // [withoutWatched]).
    val sections = remember(sectionsUnwatched, resolvedIds, watchedKeys, hideWatched) {
        sectionsUnwatched.withoutWatched(hideWatched) { railItem ->
            val mediaType = when (railItem.mediaType.lowercase()) {
                "tv", "series" -> "series"
                else -> "movie"
            }
            browseTitleIsWatched(
                tmdbId = railItem.item.id,
                mediaType = mediaType,
                imdbId = resolvedIds[
                    viewModel.lookupKey(railItem.item.id, mediaType)
                ],
                watchedKeys = watchedKeys
            )
        }
    }
    val pagingStates by viewModel.pagingStates.collectAsStateWithLifecycle()
    val partialFailure by viewModel.partialFailure.collectAsStateWithLifecycle()

    val firstItemFocusRequester = remember { FocusRequester() }
    val headerFocusRequester = remember { FocusRequester() }
    // Every card's requester for this page, so a hide/mark can arm a successor
    // before the card leaves composition instead of stranding focus on it.
    val railCardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    // Where this page's Detail page was opened from, read once when the rails
    // land: the card the viewer pressed, its rail and its position, so backing
    // out of Detail reopens the page where they left it instead of at the top
    // (see [BrowseReturnFocus]).
    val browseReturnKey = remember(id, isKeyword) {
        tagBrowseScreenKey(id, isKeyword)
    }
    val browseListState = key(id, isKeyword) {
        rememberLazyListState()
    }
    // PER PAGE (genre / keyword), like the actor page's record
    // (see ActorScreen): one composable serves every one of them, so an
    // unkeyed record/budget is inherited when a page is opened FROM another.
    // Unreachable while these pages do not link to each other; cheap hardening.
    var returnTarget by remember(id, isKeyword) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    // How many LANDING tries this page has spent on the return's card - the
    // recorded rail on screen, a request made, and it missed. Waiting for that
    // rail to arrive at all spends none of it, which is the difference between
    // a rail that builds slowly and a return that never lands (see
    // [browseReturnDecision]).
    var returnAttempts by remember(id, isKeyword) { mutableStateOf(0) }
    // When the held record was first waited for, so a rail whose load failed
    // hands the D-pad back to the first card instead of holding it for ever
    // (see [BROWSE_RETURN_WAIT_MS]).
    var returnWaitStartMs by remember(id, isKeyword) { mutableStateOf(0L) }
    val returnFocusRequester = remember { FocusRequester() }
    var seeAllSectionTitle by remember { mutableStateOf<String?>(null) }
    var seeAllReturnRequester by remember { mutableStateOf<FocusRequester?>(null) }

    // Long-press context menu for rail posters.
    var menuItem by remember {
        mutableStateOf<StudioItem?>(
            null
        )
    }

    // ── The screensaver on this page ──────────────────────────────
    //
    // The same overlay, host, toggle and wait as Home, Detail and Settings
    // (spec 2026-11-29, F3): a genre page left open is as static a picture as a
    // Home page. The pool is the page's own rails, in section order - already
    // this profile's titles, since the screen filtered hidden titles and the
    // kids ceiling when it loaded them - and its art is resolved like Detail's,
    // TMDB or nothing, because a discover item's backdrop is catalog promo art.
    val screensaverPool = remember(sections) { studioScreensaverPool(sections) }
    val screensaverGenres = remember(screensaverPool, context) {
        AppPreferences.getScreensaverGenres(context)
    }
    val screensaver = rememberScreensaver(
        pool = screensaverPool,
        surface = "tag",
        // The only overlay this page has. A poster menu means the viewer is
        // mid-task, not idle.
        blocked = menuItem != null,
        // The only trailer surface here is a menu row that opens the fullscreen
        // player: leaving pauses this page, which the host's resumed gate
        // answers.
        trailerPlaying = false,
        warmPool = { items -> screensaverWarmBrowseTitles(context, items) },
        resolveSlides = { items -> screensaverBrowseSlides(items) },
        // The rails stay composed under the overlay, so the restorer on the
        // page's root is what hands the D-pad back.
        captureFocus = { null },
        restoreFocus = {}
    )

    var lastRailFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    // Where the open menu's "Go to Details" is being opened FROM: the card that
    // raised the menu, its rail and its position, kept while the menu is up so
    // that action can raise the record a card press would (see
    // [BrowseReturnFocus]).
    var menuReturnTarget by remember {
        mutableStateOf<BrowseReturnTarget?>(
            null
        )
    }

    // Closing the menu owes the D-pad a landing on the card that raised it, and
    // the landing is verified rather than assumed: the scrim and the card are
    // recomposed in the same frame, so a single request can miss silently (see
    // [rememberFocusHandBack]).
    val handFocusBack = rememberFocusHandBack()

    // ── Hold to glide (2026-12-05, the all-screens pass) ─────────────────
    //
    // The same switch Home and the Library read: a held Down glides the rails
    // column and lands on the rail it stopped at, a held Left/Right glides the
    // rail under the focus and lands on the poster it stopped at. A single press
    // is still exactly one step (see rememberHoldToGlide). Read once per entry,
    // because only Settings changes it.
    val glideContext = LocalContext.current
    val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }
    val glideActive = remember { mutableStateOf(false) }
    // One requester per rail head, keyed by the rail's own title - the key its
    // LazyColumn item is drawn under - so the column's landing names a poster.
    val railLandingRequesters = remember { mutableMapOf<String, FocusRequester>() }
    LaunchedEffect(glideActive.value) {
        UiFrameTrace.noteGlideActive(glideActive.value, label = "tag-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "tag-glide") }
    }

    fun dismissRailMenu() {
        menuItem = null
        menuReturnTarget = null
        handFocusBack(lastRailFocusRequester)
    }

    /** Arms focus on the next card (or previous, then rail head) before removal. */
    fun armMenuSuccessor() {
        val target = menuReturnTarget ?: return
        val rail = sections.firstOrNull { it.title == target.railKey }
        val items = rail?.items.orEmpty()
        val successor = items.getOrNull(target.position + 1) ?: items.getOrNull(target.position - 1)
        val successorRequester = successor?.let {
            railCardFocusRequesters["${it.mediaType}:${it.item.id}"]
        }
        val requester = successorRequester
            ?: if (items.size > 1) {
                target.railKey?.let { railLandingRequesters[it] }
            } else {
                null
            }
            ?: headerFocusRequester
        lastRailFocusRequester = requester
    }

    /**
     * Puts the page back where the viewer left it, if its Detail page was opened
     * from here: the rail on screen, its row scrolled to the card, and the focus
     * on that card.
     *
     * Answers whether the focus landed. A record for a rail this page does not
     * paint answers false, and the caller holds the record and asks again when
     * the next rail lands - the rails stream in one at a time, so the rail
     * holding the card can arrive after the first one does.
     */
    suspend fun restoreBrowseReturn(recorded: BrowseReturnTarget): Boolean {
        val railKey = recorded.railKey ?: return false
        if (sections.none { it.title == railKey }) return false
        browseListState.revealBrowseReturnRail(railKey, recorded.railIndex)
        // The card is only focusable once its row has composed AND scrolled to
        // it, which is a frame or more after the rail itself came back, and a
        // request against a card that is not composed yet is a silent miss.
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            landed = runCatching { returnFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
        return landed
    }

    /**
     * Takes the page's own first card: where an ordinary open lands, and the
     * last resort for a return this page could never put back. Answers whether
     * the focus actually landed.
     *
     * Retried across frames rather than requested once: the request can land
     * before the rail has composed its first card, and it is then silently
     * missed. requestFocus() returns false rather than throwing for a node that
     * is not attached yet, so the RETURN VALUE is the success test - runCatching's
     * isSuccess only ever means "no exception was thrown", which is always true
     * (see [KBStatusMessage], which documents the same trap).
     */
    suspend fun focusFirstCard(): Boolean {
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            landed = runCatching { firstItemFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
        return landed
    }

    LaunchedEffect(id, isKeyword, scopeEpoch) {
        viewModel.load(id, isKeyword)
    }

    // The rails stream in one at a time, so this effect re-runs after the first
    // one lands; [focusPlaced] keeps that from pulling focus back to the first
    // card every time another rail arrives behind the viewer. A new load
    // (opening another genre/keyword) resets it, so the fresh page still takes
    // focus once its first rail is on screen.
    //
    // A page reopened from one of its own Detail pages is the same move in
    // reverse: the card the viewer pressed comes back, and only an ordinary
    // open - or a return this page could never put back - falls through to the
    // first card (see [BrowseReturnFocus]). The record is HELD here until it is
    // honoured: the rail that holds the card can land after the first one does,
    // and a record read and then dropped would lose the place it was raised for.
    var focusPlaced by remember(id, isKeyword) { mutableStateOf(false) }
    // The chip can empty the page, and the status card that stands in then owns
    // the D-pad. Switching the chip back off rebuilds every rail as a fresh
    // node, so the page takes its first card again exactly as it does on a load
    // - otherwise the focus is left on a node that just unmounted and the
    // D-pad is dead. Only in that empty case: a toggle that left rails on
    // screen keeps the focus where the viewer put it, on the chip.
    LaunchedEffect(hideWatched) {
        if (hideWatched && sections.isEmpty()) focusPlaced = false
    }
    LaunchedEffect(sections, isLoading) {
        if (isLoading) {
            focusPlaced = false
            // HOLD the record across the reload. These ViewModels are
            // activity-scoped, so returning from Detail briefly composes the
            // OLD sections (isLoading still false), this effect consumes the
            // record, and only then does load() clear the list and flip
            // isLoading. Nulling it here discarded the card the viewer pressed.
            // A genuinely different page gets fresh state from the
            // remember(id, isKeyword) keys, so a held record cannot leak.
            //
            // returnWaitStartMs is NOT reset either: the ten-second wait for
            // the recorded rail keeps running from when the record was read.
            // Zeroing it without a re-consume would leave the timeout unable
            // to fire.
            returnAttempts = 0
        } else if (!focusPlaced && sections.any { it.items.isNotEmpty() }) {
            // The wait starts when the record is read, not when a rail arrives:
            // it is what bounds holding the record at all.
            val recorded = returnTarget
                ?: BrowseReturnFocus.consume(browseReturnKey)
                    .also { if (it != null) returnWaitStartMs = System.currentTimeMillis() }
            if (recorded != null) returnTarget = recorded
            when (
                browseReturnDecision(
                    recorded = recorded,
                    arrivedRailKeys = sections.map { it.title }.toSet(),
                    attemptsSpent = returnAttempts,
                    waitStartMs = returnWaitStartMs,
                    nowMs = System.currentTimeMillis()
                )
            ) {
                // The rail holding the card has not landed yet. Hold the record
                // and spend nothing: an arrival is not a landing try, and
                // charging one for it is what ran this page's budget out on its
                // OTHER rails (see [browseReturnDecision]).
                BrowseReturnDecision.WAIT_FOR_RAIL -> return@LaunchedEffect

                BrowseReturnDecision.TRY_LANDING -> {
                    // Reachable only with a record in hand, by the rule's own
                    // contract.
                    val target = recorded ?: return@LaunchedEffect
                    returnAttempts++
                    // The landing is what marks the page focused; a false leaves
                    // the retry to the next rail that lands behind this one.
                    focusPlaced = restoreBrowseReturn(target)
                    // And a landing SPENDS the record. Held across the reload and
                    // re-read here with a fresh attempt budget, it replayed this
                    // landing on every later load of the same page - so pressing
                    // a genre chip (which reloads the rails under the same rail
                    // titles) threw focus back onto the card the viewer had just
                    // returned from, or onto whatever took its position, instead
                    // of leaving it on the chips. It is spent only once it has
                    // LANDED: `focusPlaced` still resets on a reload, which is
                    // what the first-card path needs.
                    if (focusPlaced) returnTarget = null
                    return@LaunchedEffect
                }

                BrowseReturnDecision.FIRST_CARD -> {
                    // The landing is what marks the page focused, exactly as the
                    // return path does. A flag set BEFORE the suspend request was
                    // the trap: this effect restarts whenever another rail streams
                    // in, so an attempt cancelled inside its delay left the flag
                    // true and the restarted effect skipped the branch - an
                    // ordinary first open with nothing focused and the D-pad dead.
                    // A false landing now leaves the retry to the next rail that
                    // arrives.
                    focusPlaced = focusFirstCard()
                }
            }
        }
    }

    // Full-bleed screen (matches SearchScreen): the background fills the
    // whole display and edge spacing lives in the LazyColumn's
    // contentPadding, so focused poster borders + glow draw to the screen
    // edge without being clipped by a fixed-inset parent.
    // The title is PINNED above the scrolling rails: when focus lands on
    // the first poster, the LazyColumn only scrolls its own items, so the
    // title can never be pushed up under the top screen edge and clipped.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            // Any press keeps the screensaver's idle clock pushed out. Never
            // consumed: the press still has to reach the focus system.
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    screensaver.onActivity()
                }
                false
            }
            // The rails never leave composition while the show is up, so this
            // is what restores focus to the card that held it.
            .focusRestorer()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top titles in this genre/keyword, for the header's poster fan.
            // Each one is the poster the viewer would see for that title
            // anywhere else: the fan used to build its URLs straight from
            // `poster_path`, so a title whose poster had been chosen still
            // showed TMDB's there (see ImageOverrides).
            val headerPosters = remember(sections, overridePaths) {
                sections.asSequence()
                    .flatMap { it.items.asSequence() }
                    .mapNotNull { railItem ->
                        val path = railItem.item.posterPath ?: return@mapNotNull null
                        imageOverridePosterUrl(
                            paths = overridePaths,
                            rawId = railItem.item.id.toString(),
                            fallbackUrl = "${TmdbRepository.POSTER_BASE}$path"
                        )
                    }
                    .distinct()
                    .take(5)
                    .toList()
            }

            TagHeader(
                name = name,
                isKeyword = isKeyword,
                posterUrls = headerPosters,
                hideWatched = hideWatched,
                onToggleHideWatched = { viewModel.toggleHideWatched() },
                mediaFilter = mediaFilter,
                onMediaFilter = viewModel::setMediaFilter,
                minRating = minRating,
                onMinRating = viewModel::setMinRating,
                yearFilter = yearFilter,
                onYearFilter = viewModel::setYearFilter,
                chipFocusRequester = headerFocusRequester
            )

            if (partialFailure) {
                Text(
                    text = stringResource(R.string.search_partial_results),
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = KBScreenEdge, vertical = 4.dp)
                )
            }

            LazyColumn(
                state = browseListState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        // Hold Down to glide the rails column (see
                        // rememberHoldToGlide): one scroll and one landing, not a
                        // focus step and a glow per rail.
                        rememberHoldToGlide(
                            state = browseListState,
                            axis = GlideAxis.Vertical,
                            enabled = holdToGlide,
                            surface = "tag",
                            onGlideActiveChange = { glideActive.value = it },
                            onLanded = { info ->
                                val visible = info.visibleItemsInfo.sortedBy { it.index }
                                val landed = glideLandingIndex(info)
                                    ?: visible.firstOrNull()?.index
                                val from = visible
                                    .indexOfFirst { it.index == landed }
                                    .coerceAtLeast(0)
                                var requester: FocusRequester? = null
                                for (item in visible.drop(from)) {
                                    val key = item.key as? String ?: continue
                                    requester = railLandingRequesters[key] ?: continue
                                    break
                                }
                                handFocusBack(requester)
                            }
                        )
                    ),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = 24.dp
                )
            ) {
                when {
                isLoading -> {
                    item(key = "loading") {
                        KBSkeletonRailStack(
                            posterWidth = skeletonTileWidth,
                            posterHeight = skeletonTileHeight,
                            shape = posterEdgeShape()
                        )
                    }
                }

                // A failed load used to fall through to the empty branch, so
                // a network error was indistinguishable from "this genre has
                // no titles". ActorScreen has always shown the error; the
                // browse pages now say it the same way.
                error != null -> {
                    item(key = "error") {
                        KBStatusMessage(
                            message = stringResource(R.string.error_with_detail, error.orEmpty()),
                            // Same argument list as the LaunchedEffect above,
                            // plus the retry flag: a failed load leaves the VM
                            // with no sections, so its same-route guard lets
                            // this through - and the flag keeps the retry off
                            // this session's cached page for the route, because
                            // "try again" means the page is wrong, not "show me
                            // the old one again" (see BrowseRailCache).
                            onRetry = {
                                viewModel.load(
                                    id,
                                    isKeyword,
                                    refresh = true
                                )
                            },
                            modifier = Modifier.fillParentMaxSize()
                        )
                    }
                }

                // Every title this page found is hidden, so there is nothing to
                // draw - but the branch below would say the category HAS no
                // titles, which is a different fact, and it would leave the
                // viewer with no way back from here (the same gap Home's
                // all-hidden branch closes). `sectionsRaw` is the page the
                // loader produced; `sections` is that page with the hidden
                // titles dropped.
                //
                // The `sections.isEmpty()` half is REQUIRED, not belt and
                // braces: `sectionsRaw` is non-empty on every populated page,
                // so the raw half alone claimed this branch for the ordinary
                // case too - every genre screen with titles on it read as
                // "Every title here is hidden", no rail was ever drawn, and
                // UNHIDE ALL did nothing because nothing was hidden.
                sectionsUnwatched.isEmpty() && sectionsRaw.any { it.items.isNotEmpty() } -> {
                    item(key = "all_hidden") {
                        KBStatusMessage(
                            icon = KB_STATUS_ICON_EMPTY,
                            message = stringResource(R.string.app_every_title_here_is_hidden),
                            onRetry = { HiddenTitles.unhideAll(context) },
                            actionLabel = stringResource(R.string.guide_unhide_all),
                            modifier = Modifier.fillParentMaxSize()
                        )
                    }
                }

                // Every title on the page is watched, so the chip hid all of
                // them. Blank here reads as a failed load, and the chip - up in
                // the header, still drawn - is the way out.
                hideWatched && sections.isEmpty() && sectionsUnwatched.isNotEmpty() -> {
                    item(key = "all_watched") {
                        KBStatusMessage(
                            icon = KB_STATUS_ICON_EMPTY,
                            title = stringResource(R.string.app_all_watched),
                            message = stringResource(R.string.app_tap_unwatched_to_show_watched_titles),
                            onRetry = { viewModel.toggleHideWatched() },
                            actionLabel = stringResource(R.string.library_unwatched),
                            modifier = Modifier.fillParentMaxSize()
                        )
                    }
                }

                sections.isEmpty() -> {
                    item(key = "empty") {
                        KBStatusMessage(
                            icon = KB_STATUS_ICON_EMPTY,
                            message = stringResource(R.string.app_nothing_found_for, name),
                            modifier = Modifier.fillParentMaxSize()
                        )
                    }
                }

                else -> {
                    // Indexed, so a card that is clicked can name the rail it
                    // sits in AND where that rail was, which is what puts the
                    // page back on it (see [BrowseReturnFocus]).
                    itemsIndexed(
                        items = sections,
                        key = { _, section: StudioSection -> section.title }
                    ) { railIndex, section ->
                    val pagingState = pagingStates[section.title] ?: RailPagingState()
                    // The head-card node the column glide lands on.
                    val landingRequester = remember(section.title) {
                        railLandingRequesters.getOrPut(section.title) { FocusRequester() }
                    }

                    TagRailRow(
                        section = section,
                        scrollKey = "${id}:${isKeyword}",
                        watchedKeys = watchedKeys,
                        partialWatchedKeys = partialWatchedKeys,
                        resolvedIds = resolvedIds,
                        onNavigateDetail = onNavigateDetail,
                        onLoadMore = { viewModel.loadMoreSection(section.title) },
                        hasMore = pagingState.hasMore,
                        isLoadingMore = pagingState.isLoadingMore,
                        loadFailed = pagingState.loadFailed,
                        pagingKey = pagingState.nextPage,
                        isFirstSection = section == sections.firstOrNull(),
                        firstItemFocusRequester = firstItemFocusRequester,
                        holdToGlide = holdToGlide,
                        onGlideActiveChange = { glideActive.value = it },
                        landingFocusRequester = landingRequester,
                        returnTarget = returnTarget?.takeIf { it.railKey == section.title },
                        returnFocusRequester = returnFocusRequester,
                        cardFocusRequesters = railCardFocusRequesters,
                        onBeforeOpenDetail = { cardKey, index ->
                            BrowseReturnFocus.record(
                                BrowseReturnTarget(
                                    screenKey = browseReturnKey,
                                    itemId = cardKey,
                                    position = index,
                                    railKey = section.title,
                                    railIndex = railIndex
                                )
                            )
                        },
                        viewModel = viewModel,
                        onOpenPosterMenu = { item, requester, cardKey, index ->
                            // The menu's "Go to Details" opens the same Detail
                            // page this card's own press does, so it has to
                            // raise the same record - without one, Back from
                            // there reopens this rail at the top (see
                            // [BrowseReturnFocus]).
                            menuReturnTarget = BrowseReturnTarget(
                                screenKey = browseReturnKey,
                                itemId = cardKey,
                                position = index,
                                railKey = section.title,
                                railIndex = railIndex
                            )
                            lastRailFocusRequester =
                                requester
                            menuItem = item
                        }
                    )
                }

                item(key = "bottom_spacer") {
                    Box(modifier = Modifier.height(24.dp))
                }
            }
        }
        }
    }

        // Long-press context menu for rail posters (movies/series).
        menuItem?.let { studioItem ->
            // Same lookup the rail badge uses, so the toggle always matches
            // what the poster currently shows: "Mark as Unwatched" when the
            // badge is visible, "Mark as Watched" otherwise.
            val menuTmdbId = studioItem.item.id
            val menuMediaType =
                when (studioItem.mediaType.lowercase()) {
                    "tv", "series" -> "series"
                    else -> "movie"
                }

            val isWatched =
                resolvedIds[
                    viewModel.lookupKey(
                        menuTmdbId,
                        menuMediaType
                    )
                ]?.let { imdbId ->
                    viewModel.watchedKey(
                        imdbId,
                        menuMediaType
                    ) in watchedKeys
                // Both flavors the badge reads: a title past the resolution
                // cap badges off its own `tmdb:` key, so the toggle has to
                // find that one too instead of offering to mark a title the
                // poster already shows as watched.
                } == true ||
                    viewModel.watchedKey("tmdb:$menuTmdbId", menuMediaType) in watchedKeys
            val isPartiallyWatched = !isWatched && (
                resolvedIds[
                    viewModel.lookupKey(
                        menuTmdbId,
                        menuMediaType
                    )
                ]?.let { imdbId ->
                    viewModel.watchedKey(imdbId, menuMediaType) in partialWatchedKeys
                } == true ||
                    viewModel.watchedKey("tmdb:$menuTmdbId", menuMediaType) in partialWatchedKeys
                )
            val watchedActions = if (isPartiallyWatched) {
                listOf(
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = false,
                            mediaType = studioItem.mediaType
                        ),
                        description = watchedMenuDescription(
                            isWatched = false,
                            mediaType = studioItem.mediaType
                        )
                    ) {
                        menuItem = null
                        if (hideWatched) armMenuSuccessor()
                        viewModel.markAsWatched(
                            tmdbId = studioItem.item.id,
                            mediaType = studioItem.mediaType
                        )
                        handFocusBack(lastRailFocusRequester)
                    },
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = true,
                            mediaType = studioItem.mediaType
                        ),
                        description = watchedMenuDescription(
                            isWatched = true,
                            mediaType = studioItem.mediaType
                        )
                    ) {
                        menuItem = null
                        viewModel.markUnwatched(
                            tmdbId = studioItem.item.id,
                            mediaType = studioItem.mediaType
                        )
                        handFocusBack(lastRailFocusRequester)
                    }
                )
            } else {
                listOf(
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = isWatched,
                            mediaType = studioItem.mediaType
                        ),
                        description = watchedMenuDescription(
                            isWatched = isWatched,
                            mediaType = studioItem.mediaType
                        )
                    ) {
                        menuItem = null
                        if (isWatched) {
                            viewModel.markUnwatched(
                                tmdbId = studioItem.item.id,
                                mediaType = studioItem.mediaType
                            )
                        } else {
                            if (hideWatched) armMenuSuccessor()
                            viewModel.markAsWatched(
                                tmdbId = studioItem.item.id,
                                mediaType = studioItem.mediaType
                            )
                        }
                        handFocusBack(lastRailFocusRequester)
                    }
                )
            }

            val openInGridAction =
                menuReturnTarget?.railKey?.let { railKey ->
                    PosterContextAction(
                        menuId = PosterMenuActionId.OPEN_IN_GRID,
                        label = stringResource(R.string.library_open_in_grid),
                        description = stringResource(R.string.library_browse_this_whole_list_as_a_poster)
                    ) {
                        menuItem = null
                        menuReturnTarget = null
                        seeAllSectionTitle = railKey
                        seeAllReturnRequester = lastRailFocusRequester
                    }
                }

            PosterContextMenu(
                title = studioItem.item.title
                    ?: studioItem.item.name
                    ?: "",
                // The same lookup the poster badge uses gives the IMDB id this
                // screen already resolved, so an add fired from here reaches
                // the trackers with the pair they key off instead of a TMDB id
                // alone. Everything else the menu needs (the title, the year,
                // the artwork) is on the row itself.
                libraryTarget = LibraryAddTarget(
                    mediaType = menuMediaType,
                    imdbId = resolvedIds[
                        viewModel.lookupKey(
                            studioItem.item.id,
                            menuMediaType
                        )
                    ],
                    tmdbId = studioItem.item.id,
                    title = studioItem.item.title
                        ?: studioItem.item.name
                        ?: stringResource(R.string.media_untitled),
                    year = (studioItem.item.releaseDate
                        ?: studioItem.item.firstAirDate)
                        ?.take(4)?.toIntOrNull(),
                    posterUrl = studioItem.item.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { TmdbRepository.POSTER_BASE + it }
                ),
                hideTarget = hideTarget(
                    studioItem.item.title
                        ?: studioItem.item.name
                        ?: "",
                    studioItem.mediaType,
                    studioItem.item.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "${TmdbRepository.POSTER_BASE}$it" },
                    listOf(
                        studioItem.item.id.toString(),
                        resolvedIds[
                            viewModel.lookupKey(
                                studioItem.item.id,
                                menuMediaType
                            )
                        ]
                    ),
                    year = (studioItem.item.releaseDate
                        ?: studioItem.item.firstAirDate)
                        ?.take(4)?.toIntOrNull()
                ),
                actions = listOfNotNull(
                    openInGridAction,
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.action_open_detail_page)
                    ) {
                        // Raise the record a card press would, from the place
                        // this menu was opened: this action opens the SAME
                        // Detail page, and with no record Back reopened the
                        // page at its top (see [BrowseReturnFocus]).
                        menuReturnTarget?.let { BrowseReturnFocus.record(it) }
                        menuReturnTarget = null
                        menuItem = null
                        viewModel.resolveAndNavigate(
                            tmdbId = studioItem.item.id,
                            mediaType = studioItem.mediaType,
                            onNavigateDetail = onNavigateDetail
                        )
                    },
                    trailerMenuAction(
                        context = context,
                        tmdbId = studioItem.item.id,
                        type = menuMediaType,
                        imdbId = resolvedIds[
                            viewModel.lookupKey(
                                studioItem.item.id,
                                menuMediaType
                            )
                        ],
                        titleName = studioItem.item.title ?: studioItem.item.name,
                        // Same dismiss as the scrim and Back: it hands the
                        // focus back to the rail, so the viewer returns from
                        // the trailer to the card the menu was opened on.
                        onDismissFirst = { dismissRailMenu() }
                    )
                ) + watchedActions,
                onBeforeHide = { armMenuSuccessor() },
                onDismiss = {
                    dismissRailMenu()
                }
            )
        }

        sections.firstOrNull { it.title == seeAllSectionTitle }?.let { section ->
            val railIndex = sections.indexOf(section)
            BrowseRailSeeAllGrid(
                title = localizedRailTitle(section.title),
                section = section,
                resolvedIds = resolvedIds,
                watchedKeys = watchedKeys,
                partialWatchedKeys = partialWatchedKeys,
                lookupKey = viewModel::lookupKey,
                watchedKey = viewModel::watchedKey,
                hasMore = pagingStates[section.title]?.hasMore ?: false,
                isLoadingMore = pagingStates[section.title]?.isLoadingMore ?: false,
                loadFailed = pagingStates[section.title]?.loadFailed ?: false,
                pagingKey = pagingStates[section.title]?.nextPage ?: 2,
                onLoadMore = { viewModel.loadMoreSection(section.title) },
                onBack = {
                    seeAllSectionTitle = null
                    handFocusBack(seeAllReturnRequester)
                },
                onOpen = { studioItem, index ->
                    val cardKey = "${studioItem.mediaType}:${studioItem.item.id}"
                    BrowseReturnFocus.record(
                        BrowseReturnTarget(
                            screenKey = browseReturnKey,
                            itemId = cardKey,
                            position = index,
                            railKey = section.title,
                            railIndex = railIndex
                        )
                    )
                    seeAllSectionTitle = null
                    viewModel.resolveAndNavigate(
                        tmdbId = studioItem.item.id,
                        mediaType = studioItem.mediaType,
                        onNavigateDetail = onNavigateDetail
                    )
                }
            )
        }

        // The screensaver is drawn LAST, over the rails and the menu: it is the
        // whole screen for as long as it is up, and a composable of this page
        // rather than a route, so the back stack and the rails' scroll are
        // untouched by the show.
        BackHandler(enabled = screensaver.visible) {
            screensaver.dismiss()
        }
        if (screensaver.visible && screensaver.slides.isNotEmpty()) {
            HomeScreensaver(
                slides = screensaver.slides,
                // The corner label is the persisted map the idle waits write
                // through; a slide nothing has resolved shows its wordmark
                // alone rather than waiting for a label.
                genreOf = { meta -> screensaverGenres["${meta.id}:${meta.type}"] },
                onExit = { screensaver.dismiss() }
            )
        }
    }
}

/**
 * Pinned header for genre/keyword screens: gradient-accented title with a
 * Genre/Keyword eyebrow, plus a tilted "fan" of up to three posters from
 * the category's top titles — a clearlogo-style visual anchor built from
 * data already in hand (TMDB doesn't publish clearlogos for genres).
 */
@Composable
private fun TagHeader(
    name: String,
    isKeyword: Boolean,
    posterUrls: List<String>,
    hideWatched: Boolean,
    onToggleHideWatched: () -> Unit,
    mediaFilter: TagMediaFilter,
    onMediaFilter: (TagMediaFilter) -> Unit,
    minRating: Int?,
    onMinRating: (Int?) -> Unit,
    yearFilter: TagYearFilter,
    onYearFilter: (TagYearFilter) -> Unit,
    chipFocusRequester: FocusRequester? = null
) {
    val accent = KBAccentText

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isKeyword) stringResource(R.string.app_keyword) else stringResource(R.string.app_genre),
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            Text(
                text = name,
                style = MaterialTheme.typography.displayLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.background(
                    Brush.horizontalGradient(
                        listOf(
                            accent.copy(alpha = 0.35f),
                            Color.Transparent
                        )
                    )
                )
            )
            // The UNWATCHED chip (spec 2026-11-29, F3): the Library one to the
            // letter, in both its states, so a viewer who knows that chip knows
            // this one. It is the toggle's only trigger, which is why a toggle
            // can never strand the D-pad on the card it deleted - the focus is
            // here, on the chip, when the press happens.
            LibraryFilterChip(
                label = if (hideWatched) stringResource(R.string.library_watched_hidden) else stringResource(R.string.library_unwatched),
                selected = hideWatched,
                onClick = onToggleHideWatched,
                modifier = Modifier
                    .padding(top = 14.dp)
                    .then(
                        if (chipFocusRequester != null) {
                            Modifier.focusRequester(chipFocusRequester)
                        } else {
                            Modifier
                        }
                    )
            )
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    TagMediaFilter.ALL to stringResource(R.string.search_all),
                    TagMediaFilter.MOVIES to stringResource(R.string.actor_movies),
                    TagMediaFilter.SERIES to stringResource(R.string.public_lists_series)
                ).forEach { (filter, label) ->
                    LibraryFilterChip(
                        label = label,
                        selected = mediaFilter == filter,
                        onClick = { onMediaFilter(filter) }
                    )
                }
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    null to stringResource(R.string.search_all),
                    7 to stringResource(R.string.tag_rating_7_plus),
                    8 to stringResource(R.string.tag_rating_8_plus)
                ).forEach { (rating, label) ->
                    LibraryFilterChip(
                        label = label,
                        selected = minRating == rating,
                        onClick = { onMinRating(rating) }
                    )
                }
                listOf(
                    TagYearFilter.ALL to stringResource(R.string.search_all),
                    TagYearFilter.Y2020S to stringResource(R.string.tag_year_2020s),
                    TagYearFilter.Y2010S to stringResource(R.string.tag_year_2010s),
                    TagYearFilter.BEFORE_2010 to stringResource(R.string.tag_year_before_2010)
                ).forEach { (filter, label) ->
                    LibraryFilterChip(
                        label = label,
                        selected = yearFilter == filter,
                        onClick = { onYearFilter(filter) }
                    )
                }
            }
        }

        if (posterUrls.isNotEmpty()) {
            // Staggered poster fan: back cards peek out behind the front
            // one. Five cards from the category's top titles, tapering in
            // size toward the edges with alternating tilt; the front card
            // stays the largest.
            Row {
                val rotations = listOf(-10f, -5f, 3f, 7f, -3f)
                val widths = listOf(66.dp, 76.dp, 96.dp, 76.dp, 66.dp)
                val heights = listOf(99.dp, 114.dp, 144.dp, 114.dp, 99.dp)
                posterUrls.take(5).forEachIndexed { index, url ->
                    val context = LocalContext.current
                    AsyncImage(
                        // Batch E (fifth sweep): remember the fan request.
                        model = remember(context, url) {
                            ImageRequest.Builder(context)
                                .data(url)
                                .size(Size(200, 300))
                                // Kept: same one-off five-card fan as the decade
                                // screen, not a scrolling grid.
                                .crossfade(true)
                                // Hero-class: stays 8888 (see newImageLoader).
                                .allowRgb565(false)
                                .build()
                        },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .zIndex((posterUrls.size - index).toFloat())
                            .offset(x = (-12 * index).dp)
                            .rotate(rotations[index])
                            .clip(KBShapeSmall)
                            .border(
                                1.dp,
                                // The app's hairline, not pure white: this was
                                // one of the last two places drawing the edge
                                // in Color.White, which reads brighter and
                                // bluer than every other hairline in the app
                                // (see the Collection header's own fan).
                                KBHairline,
                                KBShapeSmall
                            )
                            .width(widths[index])
                            .height(heights[index])
                    )
                }
            }
        }
    }
}

@Composable
private fun TagRailRow(
    section: StudioSection,
    scrollKey: Any?,
    watchedKeys: Set<String>,
    partialWatchedKeys: Set<String>,
    resolvedIds: Map<String, String>,
    onNavigateDetail: (String, String) -> Unit,
    onLoadMore: () -> Unit,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    loadFailed: Boolean,
    pagingKey: Int,
    isFirstSection: Boolean,
    firstItemFocusRequester: FocusRequester,
    // Hold-to-glide, threaded from the page (see rememberHoldToGlide).
    holdToGlide: Boolean,
    onGlideActiveChange: (Boolean) -> Unit,
    landingFocusRequester: FocusRequester,
    // The card a return from Detail is coming back for, and the requester the
    // page lands the focus with - both null/unused on an ordinary open (see
    // [BrowseReturnFocus]).
    returnTarget: BrowseReturnTarget?,
    returnFocusRequester: FocusRequester,
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    onBeforeOpenDetail: (cardKey: String, index: Int) -> Unit,
    viewModel: TagViewModel,
    // The long-press menu's own action needs the same pair the card press would
    // record: which card it was raised on, and where that card sits, so "Go to
    // Details" can raise the record too (see [BrowseReturnFocus]).
    onOpenPosterMenu: (StudioItem, FocusRequester, cardKey: String, index: Int) -> Unit
) {
    val rowState = remember(scrollKey) { LazyListState() }

    // Every card's own requester is hoisted to the page (see
    // railCardFocusRequesters) so a hide/mark can arm a successor.
    val railHandFocusBack = rememberFocusHandBack()

    // Where this rail's return lands, resolved by the card's OWN key rather
    // than by the recorded position: a rail that has re-ordered under the
    // viewer (a hidden title, a new release) still holds the card, and testing
    // the position first meant NOTHING matched once the card had moved - the
    // return requester attached to no card, its retry missed the budget, and
    // the page fell through to its first-card path. The recorded position is
    // only the fallback, for a card the record cannot name.
    val returnIndex = returnTarget?.let { target ->
        section.items
            .indexOfFirst { "${it.mediaType}:${it.item.id}" == target.itemId }
            .takeIf { it >= 0 }
            ?: target.position.takeIf { it in section.items.indices }
    }

    // Puts this rail ON that card: a rail the viewer scrolled twenty cards into
    // has not composed it, so it has no focus node yet (see
    // [BrowseReturnFocus]).
    LaunchedEffect(returnIndex) {
        returnIndex?.let { index ->
            runCatching { rowState.scrollToItem(index) }
        }
    }

    InfiniteTagRailHandler(
        listState = rowState,
        itemCount = section.items.size,
        hasMore = hasMore && !loadFailed,
        isLoadingMore = isLoadingMore,
        pagingKey = pagingKey,
        onLoadMore = onLoadMore
    )

    Column(modifier = Modifier.padding(bottom = 20.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = KBScreenEdge, end = KBScreenEdge, bottom = 8.dp)
        ) {
            Text(
                text = localizedRailTitle(section.title),
                style = MaterialTheme.typography.titleMedium,
                color = KBTextLo,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .kbHeading()
            )
        }

        RailRow(
            state = rowState,
            // The vertical inset is the room a focused tile needs INSIDE the
            // row's own clips-to-bounds viewport: the 12dp glow plus the ~3% a
            // poster grows by per side (see [KBFocusRowInset]). Without it the
            // top of the halo on the first row of tiles was sliced off flat.
            contentPadding = PaddingValues(
                start = KBScreenEdge,
                end = KBScreenEdge,
                top = KBFocusRowInset,
                bottom = KBFocusRowInset
            ),
            modifier = Modifier
                .focusGroup()
                .then(
                    // Hold Left / Right to glide ALONG this rail (see
                    // rememberHoldToGlide). A single press is still one card.
                    rememberHoldToGlide(
                        state = rowState,
                        axis = GlideAxis.Horizontal,
                        enabled = holdToGlide,
                        surface = "tag",
                        onGlideActiveChange = onGlideActiveChange,
                        onLanded = { info ->
                            val landed = glideLandingIndex(info)
                                ?.let { section.items.getOrNull(it) }
                            railHandFocusBack(
                                landed?.let { item ->
                                    cardFocusRequesters["${item.mediaType}:${item.item.id}"]
                                }
                            )
                        }
                    )
                )
        ) {
            itemsIndexed(
                items = section.items,
                key = { _, item: StudioItem ->
                    "${item.mediaType}:${item.item.id}"
                }
            ) { itemIndex, studioItem ->
                // Focus requester for restoring focus after the long-press
                // menu dismisses, so the D-pad lands back on this exact card.
                // From this rail's registry rather than a local remember: the
                // glide's landing has to reach the node by key.
                val cardKey = "${studioItem.mediaType}:${studioItem.item.id}"
                val requester = remember(cardKey) {
                    cardFocusRequesters.getOrPut(cardKey) { FocusRequester() }
                }

                // Matched on the key alone (see [returnIndex]), which is what
                // makes the promise true: a rail that has re-ordered under the
                // viewer comes back on the card that is still there rather
                // than on whatever took its position.
                val isReturnItem = itemIndex == returnIndex

                val tmdbId = studioItem.item.id
                val rawMediaType = studioItem.mediaType
                val normalizedType = when (rawMediaType.lowercase()) {
                    "tv", "series" -> "series"
                    else -> "movie"
                }

                val imdbId = resolvedIds[
                    viewModel.lookupKey(tmdbId, normalizedType)
                ]

                // The OTHER id flavor this title can be keyed under, and the
                // one that needs no resolution: the rail's own TMDB id. Only
                // consulted when the IMDB key misses, so a title that resolved
                // badges exactly as it did.
                val tmdbKeyId = "tmdb:$tmdbId"

                val watched = imdbId?.let {
                    viewModel.watchedKey(it, normalizedType) in watchedKeys
                } == true ||
                    viewModel.watchedKey(tmdbKeyId, normalizedType) in watchedKeys

                // Eye badge: started but not finished. The completed
                // checkmark wins when the title is fully watched - re-tested
                // here rather than trusted from the view model's own
                // subtraction, which reads the PREVIOUS watchedKeys emission.
                val watchedPartially = !watched && (
                    imdbId?.let {
                        viewModel.watchedKey(it, normalizedType) in partialWatchedKeys
                    } == true ||
                        viewModel.watchedKey(tmdbKeyId, normalizedType) in partialWatchedKeys
                    )

                val isFirstItem =
                    isFirstSection && studioItem == section.items.firstOrNull()

                val posterSize = rememberPosterSize()
                // Landscape tiles are wider than the poster they replace, so the
                // caption under one follows the shape the card draws.
                val tileWidth = rememberPosterTileWidth(posterSize.width)

                // The tile's own focus drives the caption marquee below.
                var focused by remember { mutableStateOf(false) }

                // Stable per-card handlers and modifier (perf spec 2026-11-22,
                // item 4 remainder): remembered on the item, so a pass that
                // changed nothing hands the card the same values and it can
                // skip. The callbacks are read through rememberUpdatedState
                // because the screen passes fresh closures down, and this
                // chain carries no composable hero hook, so it remembers whole.
                val currentOnBeforeOpenDetail = rememberUpdatedState(onBeforeOpenDetail)
                val currentOnNavigateDetail = rememberUpdatedState(onNavigateDetail)
                val currentOnOpenPosterMenu = rememberUpdatedState(onOpenPosterMenu)
                val cardClick = remember(studioItem, cardKey, itemIndex, rawMediaType) {
                    {
                        // Remember this card, so backing out of its Detail page
                        // reopens this rail ON it.
                        currentOnBeforeOpenDetail.value(cardKey, itemIndex)
                        viewModel.resolveAndNavigate(
                            tmdbId = studioItem.item.id,
                            mediaType = rawMediaType,
                            onNavigateDetail = currentOnNavigateDetail.value
                        )
                    }
                }
                val cardLongClick = remember(studioItem, requester, cardKey, itemIndex) {
                    {
                        currentOnOpenPosterMenu.value(studioItem, requester, cardKey, itemIndex)
                    }
                }
                val cardModifier = remember(
                    requester,
                    isFirstItem,
                    isReturnItem,
                    firstItemFocusRequester,
                    returnFocusRequester,
                    landingFocusRequester
                ) {
                    Modifier
                        .focusRequester(requester)
                        .then(
                            if (isFirstItem) {
                                Modifier.focusRequester(firstItemFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        .then(
                            // The rail's HEAD card also answers the page column's
                            // glide landing.
                            if (itemIndex == 0) {
                                Modifier.focusRequester(landingFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        .then(
                            if (isReturnItem) {
                                Modifier.focusRequester(returnFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                }

                Column(
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .onFocusChanged { focused = it.hasFocus }
                ) {
                    val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
                        title = studioItem.item.title ?: studioItem.item.name ?: "",
                        tmdbId = studioItem.item.id,
                        mediaType = rawMediaType,
                        year = (studioItem.item.releaseDate ?: studioItem.item.firstAirDate)?.take(4)?.toIntOrNull(),
                        posterUrl = studioItem.item.posterPath?.let { "${TmdbRepository.POSTER_BASE}$it" },
                        watched = watched,
                        partiallyWatched = watchedPartially,
                        onClick = cardClick,
                        onWatched = {
                            if (watched) {
                                viewModel.markUnwatched(studioItem.item.id, rawMediaType)
                            } else {
                                viewModel.markAsWatched(studioItem.item.id, rawMediaType)
                            }
                        },
                        onMarkWatched = {
                            viewModel.markAsWatched(studioItem.item.id, rawMediaType)
                        },
                        onMarkUnwatched = {
                            viewModel.markUnwatched(studioItem.item.id, rawMediaType)
                        }
                    )
                    GlobalPosterCard(
                        posterUrl = studioItem.item.posterPath
                            ?.let { "${TmdbRepository.POSTER_BASE}$it" },
                        backdropUrl = studioItem.item.backdropPath
                            ?.let { "${TmdbRepository.BACKDROP_BASE}$it" },
                        contentDescription = posterCardLabel(
                            title = studioItem.item.title ?: studioItem.item.name,
                            year = (studioItem.item.releaseDate
                                ?: studioItem.item.firstAirDate)?.take(4),
                            watched = watched,
                            partiallyWatched = watchedPartially
                        ),
                        isWatched = watched,
                        isPartiallyWatched = watchedPartially,
                        onClick = cardClick,
                        onLongClick = cardLongClick,
                        semanticsActions = menuActions,
                        posterWidth = posterSize.width,
                        posterHeight = posterSize.height,
                        // The discover item ships a backdrop; the resolver adds
                        // the corner clearlogo the landscape shape wants.
                        artId = studioItem.item.id.toString(),
                        artType = rawMediaType,
                        modifier = cardModifier
                    )

                    PosterCaptions(
                        title = studioItem.item.title ?: studioItem.item.name,
                        focused = focused,
                        year = (studioItem.item.releaseDate
                            ?: studioItem.item.firstAirDate)?.take(4),
                        rating = studioItem.item.voteAverage,
                        modifier = Modifier
                            .width(tileWidth)
                            .padding(top = 5.dp)
                    )
                }
            }

            // The rail's append state, drawn. `isLoadingMore` reached this
            // function and only the sentinel ever read it, so a page in flight
            // (or a page that failed - these view-models keep hasMore and wait
            // for the next scroll delta) read as the list simply ending.
            if (isLoadingMore) {
                item(key = "rail_tail_loading") {
                    // Read HERE: the rail's own size is declared inside each
                    // card's scope, and this tail is a sibling of those cards.
                    val tailSize = rememberPosterSize()
                    KBRailAppendIndicator(
                        width = tailSize.width,
                        height = tailSize.height
                    )
                }
            } else if (loadFailed) {
                item(key = "rail_tail_failed") {
                    val tailSize = rememberPosterSize()
                    RailTailIndicator(
                        tail = RailPageTail.FAILED,
                        onRetry = onLoadMore,
                        cardWidth = tailSize.width,
                        cardHeight = tailSize.height
                    )
                }
            }
        }
    }
}

@Composable
private fun InfiniteTagRailHandler(
    listState: LazyListState,
    itemCount: Int,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    pagingKey: Int,
    onLoadMore: () -> Unit
) {
    InfiniteScrollEffect(
        listState = listState,
        itemCount = itemCount,
        hasMore = hasMore,
        isLoadingMore = isLoadingMore,
        pagingKey = pagingKey,
        onLoadMore = onLoadMore
    )
}
