package com.kennyb1201.kbstream.ui.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionPart
import com.kennyb1201.kbstream.data.tmdb.toMetaPreview
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.home.HomeScreensaver
import com.kennyb1201.kbstream.ui.screensaver.browseScreensaverPool
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import com.kennyb1201.kbstream.ui.screensaver.screensaverBrowseSlides
import com.kennyb1201.kbstream.ui.screensaver.screensaverWarmBrowseTitles
import com.kennyb1201.kbstream.ui.components.ART_TYPE_COLLECTION
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.KB_STATUS_LOADING
import com.kennyb1201.kbstream.ui.components.kbHeading
import com.kennyb1201.kbstream.ui.components.posterCardLabel
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.imageOverridePosterUrl
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.logoRequest
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscapeArt
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_DELAY_MS
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_STEPS
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.browseTitleIsWatched
import com.kennyb1201.kbstream.ui.browse.collectionBrowseScreenKey
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.glideLandingIndex
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.library.LibraryFilterChip
import com.kennyb1201.kbstream.ui.mobile.CollectionScreenMobile
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.delay

/**
 * Collection screen: a fixed (non-scrolling) header — poster, name, count,
 * overview — above a single poster rail. Collections hold 2-5 movies, so
 * everything fits on one screen without the old full-width rows and their
 * wasted space.
 */
@Composable
fun CollectionScreen(
    collectionId: Int,
    collectionName: String,
    // The phone's header arrow; the TV page draws no back control.
    onBack: () -> Unit,
    onNavigateDetail: (type: String, id: String) -> Unit,
    viewModel: CollectionViewModel = hiltViewModel()
) {
    // The phone entry: the same ViewModel, release order, hidden-title filter
    // and part actions, laid out for touch. One branch; the TV page below is
    // unchanged (see CollectionScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        CollectionScreenMobile(
            collectionId = collectionId,
            collectionName = collectionName,
            onBack = onBack,
            onNavigateDetail = onNavigateDetail,
            viewModel = viewModel
        )
        return
    }

    val collectionRaw by viewModel.collection.collectAsStateWithLifecycle()
    val collectionTotal by viewModel.collectionTotal.collectAsStateWithLifecycle()
    val collectionError by viewModel.collectionError.collectAsStateWithLifecycle()
    val scopeEpoch by viewModel.scopeEpoch.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    // The header's text-free ranking (see fetchCollectionHeaderBackdropCached),
    // null until it resolves or when TMDB has nothing better than the primary.
    val headerBackdropUrl by viewModel.headerBackdropUrl.collectAsStateWithLifecycle()
    val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val resolvedIds by viewModel.resolvedIds.collectAsStateWithLifecycle()
    // The UNWATCHED chip's state (spec 2026-11-29, F2).
    val hideWatched by viewModel.hideWatched.collectAsStateWithLifecycle()
    val collectionSort by viewModel.sort.collectAsStateWithLifecycle()
    // A hidden film drops out of its franchise rail too.
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    // Read for the all-hidden branch below, whose only way out of the state it
    // describes is unhiding every title.
    val context = LocalContext.current
    // Kids/digital removed every part while the raw collection has some: the
    // adult franchise header must obey the same gates as its rails (F3).
    val filteredEmpty = collectionRaw != null &&
        collectionRaw.parts.isEmpty() &&
        (collectionTotal ?: 0) > 0
    // Two passes, in this order: hidden films first, then the UNWATCHED chip.
    // Kept apart because F5 has to know WHICH filter emptied the list - a
    // collection whose every film is watched is not one whose every film is
    // hidden, and only one of the two has UNHIDE ALL as its way out.
    val collectionUnwatched =
        remember(collectionRaw, resolvedIds, hiddenTitleKeys) {
            collectionRaw?.let { detail ->
                detail.copy(
                    parts = detail.parts.filterNot { part ->
                        HiddenTitles.hides(
                            hiddenTitleKeys,
                            "movie",
                            part.title ?: part.name,
                            part.releaseDate?.take(4)?.toIntOrNull(),
                            part.id.toString(),
                            resolvedIds[
                                viewModel.lookupKey(part.id, "movie")
                            ]
                        )
                    }
                )
            }
        }
    // The chip's pass, over the parts above: the badge's own two-flavor watched
    // test, so a film with no resolved IMDb id is still judged under its
    // `tmdb:<n>` key and never waits on the resolution pass. The canonical
    // parts are never touched, so switching the chip back off restores the list
    // with no re-fetch (see [withoutWatched]'s rule).
    val collection = remember(collectionUnwatched, resolvedIds, watchedKeys, hideWatched) {
        if (!hideWatched) {
            collectionUnwatched
        } else {
            collectionUnwatched?.let { detail ->
                detail.copy(
                    parts = detail.parts.filterNot { part ->
                        browseTitleIsWatched(
                            tmdbId = part.id,
                            mediaType = "movie",
                            imdbId = resolvedIds[
                                viewModel.lookupKey(part.id, "movie")
                            ],
                            watchedKeys = watchedKeys
                        )
                    }
                )
            }
        }
    }

    // Long-press context menu for collection part posters.
    var menuPart by remember {
        mutableStateOf<TmdbCollectionPart?>(
            null
        )
    }

    // ── The screensaver on this page ──────────────────────────────
    //
    // The same overlay, host, toggle and wait as Home, Detail and Settings
    // (spec 2026-11-29, F3). The pool is the collection's PARTS, not the
    // collection: the show tours the films in it, and each resolves as the
    // movie it is (see TmdbCollectionPart.toMetaPreview). The list is the
    // hidden-filtered copy the page draws, so the show says what the page says.
    val screensaverPool = remember(collection) {
        browseScreensaverPool(
            collection?.parts.orEmpty()
                .map { part -> part.toMetaPreview() }
                .filter { meta -> meta.name.isNotBlank() }
        )
    }
    val screensaverGenres = remember(screensaverPool, context) {
        AppPreferences.getScreensaverGenres(context)
    }
    val screensaver = rememberScreensaver(
        pool = screensaverPool,
        // The only overlay this page has.
        blocked = menuPart != null,
        // No on-screen trailer here: the menu's trailer row opens the fullscreen
        // player, which pauses this page.
        trailerPlaying = false,
        warmPool = { items -> screensaverWarmBrowseTitles(context, items) },
        resolveSlides = { items -> screensaverBrowseSlides(items) },
        // The rails stay composed under the overlay, so the restorer on the
        // page's root is what hands the D-pad back.
        captureFocus = { null },
        restoreFocus = {}
    )

    var lastPartFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    // Closing the menu owes the D-pad a landing on the poster that raised it,
    // and the landing is verified rather than assumed: the scrim and the card
    // are recomposed in the same frame, so a single request can miss silently
    // (see [rememberFocusHandBack]).
    val handFocusBack = rememberFocusHandBack()

    // ── Hold to glide (2026-12-05, the all-screens pass) ─────────────────
    //
    // Home's glide on this page's only long axis: a held Left/Right glides the
    // parts rail and lands on the film it stopped at, instead of walking it card
    // by card. A single press still steps exactly one card (see
    // rememberHoldToGlide). Read once per entry, because only Settings changes
    // the switch.
    val glideContext = LocalContext.current
    val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }
    val glideActive = remember { mutableStateOf(false) }
    LaunchedEffect(glideActive.value) {
        UiFrameTrace.noteGlideActive(glideActive.value, label = "collection-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "collection-glide") }
    }

    fun dismissPartMenu() {
        menuPart = null
        handFocusBack(lastPartFocusRequester)
    }

    LaunchedEffect(collectionId, scopeEpoch) {
        viewModel.load(collectionId)
    }

    val detail = collection

    // The viewer's image choices (see ImageOverrides), read as state so a still
    // picked in the Media row's menu repaints this header on the next frame.
    // This is the screen the report named: its header drew TMDB's own artwork
    // whatever had been chosen, because the poster was handed to the card with
    // no id to look a choice up by and the header drew no backdrop at all.
    val overridePaths = rememberImageOverridePaths()

    // Release order, resolved once: the rail paints in this order and the card
    // a return from Detail is coming back for is a position IN this list, so
    // the two have to be the same list (see [BrowseReturnFocus]).
    val parts = remember(detail?.parts, collectionSort) {
        sortCollectionParts(detail?.parts.orEmpty(), collectionSort)
    }

    // Where this page's Detail page was opened from, read once when the films
    // land: the card the viewer pressed and its place in the rail, so backing
    // out of Detail reopens the franchise where they left it instead of at the
    // top. A collection is ONE rail that is already on screen, so there is no
    // outer list to put back first - only the rail's own scroll and focus.
    val browseReturnKey = remember(collectionId) {
        collectionBrowseScreenKey(collectionId)
    }
    val rowState = remember(collectionId) { LazyListState() }
    // Every film's own requester, published under the key this rail lands by: a
    // glide stops with no card focused at all, so the release has to be able to
    // name the film the row came to rest on.
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    // PER COLLECTION, like the actor page's record (see ActorScreen): this
    // composable is one page for every collection, so a page opened FROM
    // another one reuses it and an unkeyed record would be the previous
    // collection's card, tried and budgeted against a rail that is not here.
    // Unreachable while no collection links to another; cheap hardening.
    var returnTarget by remember(collectionId) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    val returnFocusRequester = remember { FocusRequester() }

    /**
     * The rail's own first card. The landing a return falls THROUGH to when the
     * recorded card is not on screen any more (the collection changed while its
     * Detail page was up): without it the effect early-returned and left nothing
     * focused, so Back out of Detail left the D-pad dead until the viewer
     * pressed something that happened to grab focus.
     */
    val firstPartFocusRequester = remember { FocusRequester() }
    val headerFocusRequester = remember { FocusRequester() }

    fun armPartMenuSuccessor() {
        val part = menuPart ?: return
        val index = parts.indexOfFirst { it.id == part.id }
        if (index < 0) return
        val successor = parts.getOrNull(index + 1) ?: parts.getOrNull(index - 1)
        val requester = successor?.let {
            cardFocusRequesters["collection_part:${it.id}"]
        } ?: headerFocusRequester
        lastPartFocusRequester = requester
    }

    // Whether this visit has spent its opening landing on the films (see the
    // effect below the return record's). Kept here because the return path sets
    // it too: a page reopened from Detail hands the landing to that card.
    var focusPlaced by remember(collectionId) { mutableStateOf(false) }

    // The card is named by the key its own rail keys it with, so a collection
    // that has re-ordered under the viewer comes back on the film that is still
    // there rather than on whatever took its position; the recorded position is
    // the fallback for a card the record cannot name.
    val returnIndex = returnTarget?.let { target ->
        parts.indexOfFirst { "collection_part:${it.id}" == target.itemId }
            .takeIf { it >= 0 }
            ?: target.position
    }

    LaunchedEffect(parts, returnTarget) {
        val recorded = returnTarget ?: BrowseReturnFocus.consume(browseReturnKey)
            ?: return@LaunchedEffect
        // Held from the moment it is read: the films arrive after the screen
        // composes, and a record read and then dropped because they are not
        // there yet would lose the place it was raised for.
        if (returnTarget == null) returnTarget = recorded
        // The opening landing is this record's, either way: the first-card
        // effect below must not race it (and must not fire again afterwards).
        focusPlaced = true
        if (parts.isEmpty()) return@LaunchedEffect
        val index = parts.indexOfFirst { "collection_part:${it.id}" == recorded.itemId }
            .takeIf { it >= 0 }
            ?: recorded.position.takeIf { it in parts.indices }
            ?: return@LaunchedEffect
        runCatching { rowState.scrollToItem(index) }
        // The card is only focusable once its row has composed it, which is a
        // frame or more after the rail itself came back, and a request against
        // a card that is not composed yet is a silent miss.
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            landed = runCatching { returnFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
        // The record is SPENT, either way. Left in state it also keys this
        // effect, so the next change to the rail re-ran the whole landing - and
        // the second drill-down got the stale record instead of the fresh one
        // the card just recorded.
        returnTarget = null
        if (!landed) {
            // This page could never put the viewer back (the card it named is
            // gone). The rail's first card is where an ordinary open lands, so
            // that is the fallthrough - not an early return with nothing
            // focused, which is a dead D-pad on the way back from Detail.
            var firstLanded = false
            var firstAttempts = 0
            while (!firstLanded && firstAttempts < BROWSE_RETURN_FOCUS_STEPS) {
                delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                firstLanded = runCatching { firstPartFocusRequester.requestFocus() }
                    .getOrDefault(false)
                firstAttempts++
            }
        }
    }

    // The UNWATCHED chip sits in the header, which makes it this page's first
    // focusable node - the header thumbnail is deliberately out of the focus
    // order so the page opens on the first film (see CollectionHeader). This is
    // the browse pages' take-the-first-card move, and it is also what puts the
    // D-pad back when the chip is switched off after having emptied the rail:
    // the status card that stood in owns the focus, and it unmounts.
    LaunchedEffect(parts, hideWatched) {
        if (hideWatched && parts.isEmpty()) {
            focusPlaced = false
            return@LaunchedEffect
        }
        if (focusPlaced || parts.isEmpty()) return@LaunchedEffect
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            landed = runCatching { firstPartFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
        focusPlaced = landed
    }

    // Screen root Box so the long-press context menu's full-screen scrim
    // overlays everything (the menu fills whatever parent it's placed in).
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
        // Full-bleed screen (matches SearchScreen): horizontal edge spacing
        // lives in the header/panel padding and the rail's contentPadding,
        // NOT on this container. A fixed-inset parent would clip the rail
        // items at the inset edge, chopping the focused poster's 1.015 scale
        // + accent glow on the first/last tile.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Fixed header: never scrolls with the content. Own horizontal
            // padding keeps its inset now that the container is full-bleed.
            Box(Modifier.padding(horizontal = 24.dp)) {
                CollectionHeader(
                    name = if (filteredEmpty) {
                        stringResource(R.string.addons_untitled_collection)
                    } else {
                        detail?.name ?: collectionName
                    },
                    collectionId = collectionId,
                    overview = if (filteredEmpty) null else detail?.overview,
                    // Keyed on the collection's own TMDB id, so a poster chosen
                    // for it is the one drawn; TMDB's own otherwise.
                    posterUrl = if (filteredEmpty) null else imageOverridePosterUrl(
                        paths = overridePaths,
                        rawId = collectionId.toString(),
                        fallbackUrl = detail?.posterPath
                            ?.let { "${TmdbRepository.POSTER_BASE}$it" }
                    ),
                    // The header's still, through the same chain every other
                    // backdrop surface walks (see
                    // ImageOverrides.backdropPathFor): the still chosen for
                    // this screen, then the all-screens one, then the
                    // collection's ranked TEXT-FREE backdrop (see
                    // fetchCollectionHeaderBackdropCached - the primary key art
                    // carries the collection's own title, which the header
                    // already draws beside it), then TMDB's primary. A
                    // collection offers no Media row of its own, so for it the
                    // chain is what reaches the header at all - and the
                    // all-screens key is the one a viewer can reach for a title
                    // the collection holds.
                    backdropUrl = if (filteredEmpty) null else imageOverrideBackdropUrl(
                        paths = overridePaths,
                        tmdbId = collectionId,
                        screen = ImageOverrides.SCREEN_ALL,
                        // Both candidates go through the same size treatment:
                        // the ranked pick is at card size, the primary is a
                        // bare TMDB path, and the header draws at full res.
                        fallbackUrl = TmdbRepository.fullResBackdropUrl(
                            headerBackdropUrl
                                ?: detail?.backdropPath?.takeIf { it.isNotBlank() }
                        )
                    ),
                    partCount = detail?.parts?.size,
                    totalCount = collectionTotal,
                    hideWatched = hideWatched,
                    onToggleHideWatched = { viewModel.toggleHideWatched() },
                    chipFocusRequester = headerFocusRequester
                )
            }

            Row(
                modifier = Modifier.padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CollectionSort.entries.forEach { option ->
                    LibraryFilterChip(
                        label = stringResource(
                            when (option) {
                                CollectionSort.RELEASE -> R.string.collection_sort_release
                                CollectionSort.RATING -> R.string.collection_sort_rating
                                CollectionSort.TITLE -> R.string.collection_sort_title
                            }
                        ),
                        selected = collectionSort == option,
                        onClick = { viewModel.setSort(option) }
                    )
                }
            }

            when {
                isLoading -> {
                    KBStatusMessage(
                        loading = true,
                        message = KB_STATUS_LOADING,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }

                detail == null -> {
                    KBStatusMessage(
                        message = collectionError
                            ?: stringResource(R.string.app_we_couldnt_load_this_collection_right_now),
                        onRetry = { viewModel.load(collectionId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }

                // Every film this collection HAS is hidden. The branch below
                // would otherwise report the collection as listless, which is a
                // different fact, and would leave the viewer with no way back
                // (see the all-hidden branch on the browse pages).
                //
                // The `detail.parts.isEmpty()` half is REQUIRED, not belt and
                // braces: the raw collection holds parts on every loaded
                // franchise, so the raw half alone claimed this branch for the
                // ordinary case too - every collection with films in it read as
                // "Every film in this collection is hidden", no poster was ever
                // drawn, and UNHIDE ALL did nothing because nothing was hidden.
                collectionUnwatched?.parts.orEmpty().isEmpty() &&
                    collectionRaw?.parts?.isNotEmpty() == true -> {
                    KBStatusMessage(
                        icon = KB_STATUS_ICON_EMPTY,
                        message = stringResource(R.string.app_every_film_in_this_collection_is_hidden),
                        onRetry = { HiddenTitles.unhideAll(context) },
                        actionLabel = stringResource(R.string.guide_unhide_all),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }

                // Every film in the collection is watched, so the chip hid all
                // of them. Blank here reads as a failed load, and the chip - up
                // in the header, still drawn - is the way out.
                hideWatched &&
                    detail.parts.isEmpty() &&
                    collectionUnwatched?.parts.orEmpty().isNotEmpty() -> {
                    KBStatusMessage(
                        icon = KB_STATUS_ICON_EMPTY,
                        title = stringResource(R.string.app_all_watched),
                        message = stringResource(R.string.app_tap_unwatched_to_show_watched_titles),
                        onRetry = { viewModel.toggleHideWatched() },
                        actionLabel = stringResource(R.string.library_unwatched),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }

                detail.parts.isEmpty() -> {
                    KBStatusMessage(
                        icon = KB_STATUS_ICON_EMPTY,
                        message = if (filteredEmpty) {
                            stringResource(R.string.library_type_empty_movies)
                        } else {
                            stringResource(R.string.app_this_collection_lists_no_movies_yet)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }

                else -> {
                    // Compact poster rail: release order, watched badges, and
                    // title/year captions — 2-5 titles fill one screen.
                    RailRow(
                        state = rowState,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.then(
                            // Hold Left / Right to glide ALONG the rail (see
                            // rememberHoldToGlide): one scroll and one landing,
                            // not a focus step and a glow per film.
                            rememberHoldToGlide(
                                state = rowState,
                                axis = GlideAxis.Horizontal,
                                enabled = holdToGlide,
                                surface = "collection",
                                onGlideActiveChange = { glideActive.value = it },
                                onLanded = { info ->
                                    val landed = glideLandingIndex(info)
                                        ?.let { parts.getOrNull(it) }
                                    handFocusBack(
                                        landed?.let { part ->
                                            cardFocusRequesters["collection_part:${part.id}"]
                                        }
                                    )
                                }
                            )
                        ),
                        // 24dp edge insets (matching the header) keep the focused
                        // poster's 1.015 scale + glow from clipping on the first
                        // and last tiles.
                        contentPadding = PaddingValues(
                            // Vertical room for the focus glow too, not just the
                            // 2dp/4dp that was here: the row clips to its own
                            // bounds, so the top of the halo on the films was
                            // sliced off flat (see [KBFocusRowInset]).
                            top = KBFocusRowInset,
                            bottom = KBFocusRowInset,
                            start = 24.dp,
                            end = 24.dp
                        )
                    ) {
                        itemsIndexed(
                            items = parts,
                            key = { _, part: TmdbCollectionPart ->
                                "collection_part:${part.id}"
                            }
                        ) { index: Int, part: TmdbCollectionPart ->
                            // Focus requester for restoring focus after the
                            // long-press menu dismisses - and for the glide's
                            // landing, which names the film the row stopped on.
                            // From this rail's registry rather than a local
                            // remember so the landing can reach it by key.
                            val cardKey = "collection_part:${part.id}"
                            val requester = remember(cardKey) {
                                cardFocusRequesters.getOrPut(cardKey) { FocusRequester() }
                            }

                            // The card this page's Detail page was opened from:
                            // the one the focus is handed back to.
                            val isReturnItem = index == returnIndex

                            // The OTHER id flavor a part can be keyed under,
                            // and the one that needs no resolution: its own
                            // TMDB id. Only consulted when the IMDB key misses,
                            // so a part that resolved badges exactly as it did.
                            val tmdbKeyId = "tmdb:${part.id}"
                            val watched =
                                resolvedIds[
                                    viewModel.lookupKey(part.id, "movie")
                                ]?.let { imdbId ->
                                    viewModel.watchedKey(
                                        imdbId,
                                        "movie"
                                    ) in watchedKeys
                                } == true ||
                                    viewModel.watchedKey(tmdbKeyId, "movie") in watchedKeys

                            // Stable per-card handlers and modifier (perf spec
                            // 2026-11-22, item 4 remainder): the rail used to
                            // hand every tile a fresh click, so no tile could
                            // skip. The handler is read through
                            // rememberUpdatedState, and this chain carries no
                            // composable hero hook, so it remembers whole.
                            val currentOnNavigateDetail = rememberUpdatedState(onNavigateDetail)
                            val tileClick = remember(part, index) {
                                {
                                    // Remember this film, so backing out of its
                                    // Detail page reopens the rail ON it.
                                    BrowseReturnFocus.record(
                                        BrowseReturnTarget(
                                            screenKey = browseReturnKey,
                                            itemId = "collection_part:${part.id}",
                                            position = index
                                        )
                                    )
                                    currentOnNavigateDetail.value(
                                        "movie",
                                        part.id.toString()
                                    )
                                }
                            }
                            val tileLongClick = remember(part, requester) {
                                {
                                    lastPartFocusRequester = requester
                                    menuPart = part
                                }
                            }
                            val tileModifier = remember(
                                requester,
                                isReturnItem,
                                index,
                                firstPartFocusRequester,
                                returnFocusRequester
                            ) {
                                Modifier
                                    .focusRequester(requester)
                                    .then(
                                        when {
                                            isReturnItem -> Modifier.focusRequester(
                                                returnFocusRequester
                                            )
                                            // Only reachable when no return is
                                            // pending, so the two requesters can
                                            // never be attached to one card.
                                            index == 0 -> Modifier.focusRequester(
                                                firstPartFocusRequester
                                            )
                                            else -> Modifier
                                        }
                                    )
                            }
                            CollectionPosterTile(
                                part = part,
                                isWatched = watched,
                                // The checkmark wins over the eye - tested
                                // here rather than trusted from the view
                                // model's own subtraction, which reads the
                                // PREVIOUS watchedKeys emission.
                                isPartiallyWatched =
                                    !watched && (
                                        resolvedIds[
                                            viewModel.lookupKey(part.id, "movie")
                                        ]?.let { imdbId ->
                                            viewModel.watchedKey(
                                                imdbId,
                                                "movie"
                                            ) in partialWatchedKeys
                                        } == true ||
                                            viewModel.watchedKey(tmdbKeyId, "movie") in partialWatchedKeys
                                        ),
                                onClick = tileClick,
                                onLongClick = tileLongClick,
                                modifier = tileModifier,
                                onMarkWatched = { viewModel.markAsWatched(part.id) },
                                onMarkUnwatched = { viewModel.markUnwatched(part.id) }
                            )
                        }
                    }
                }
            }
        }

        // Long-press context menu for collection part posters. Sits inside
        // the root Box so its full-screen scrim covers the whole screen.
        menuPart?.let { part ->
            // Same lookup the poster badge uses, so the toggle matches what
            // the poster currently shows.
            val isWatched =
                resolvedIds[
                    viewModel.lookupKey(
                        part.id,
                        "movie"
                    )
                ]?.let { imdbId ->
                    viewModel.watchedKey(
                        imdbId,
                        "movie"
                    ) in watchedKeys
                // Both flavors the badge reads: a part whose IMDb resolution
                // never landed is watched under its own `tmdb:` key, and the
                // toggle must not offer to mark what the poster already shows
                // as watched.
                } == true ||
                    viewModel.watchedKey("tmdb:${part.id}", "movie") in watchedKeys
            val isPartiallyWatched = !isWatched && (
                resolvedIds[
                    viewModel.lookupKey(part.id, "movie")
                ]?.let { imdbId ->
                    viewModel.watchedKey(imdbId, "movie") in partialWatchedKeys
                } == true ||
                    viewModel.watchedKey("tmdb:${part.id}", "movie") in partialWatchedKeys
                )
            val watchedActions = if (isPartiallyWatched) {
                listOf(
                    PosterContextAction(
                        label = stringResource(R.string.detail_mark_as_watched),
                        description = stringResource(R.string.app_show_this_movie_as_watched)
                    ) {
                        val selected = part
                        if (hideWatched) armPartMenuSuccessor()
                        val targetRequester = lastPartFocusRequester
                        menuPart = null
                        viewModel.markAsWatched(selected.id)
                        handFocusBack(targetRequester)
                    },
                    PosterContextAction(
                        label = stringResource(R.string.detail_mark_as_unwatched),
                        description = stringResource(R.string.app_clear_watched_status_on_this_device_and)
                    ) {
                        val selected = part
                        val targetRequester = lastPartFocusRequester
                        menuPart = null
                        viewModel.markUnwatched(selected.id)
                        handFocusBack(targetRequester)
                    }
                )
            } else {
                listOf(
                    PosterContextAction(
                        label = if (isWatched) {
                            stringResource(R.string.detail_mark_as_unwatched)
                        } else {
                            stringResource(R.string.detail_mark_as_watched)
                        },
                        description = if (isWatched) {
                            stringResource(R.string.app_clear_watched_status_on_this_device_and)
                        } else {
                            stringResource(R.string.app_show_this_movie_as_watched)
                        }
                    ) {
                        val selected = part
                        if (isWatched) {
                            val targetRequester = lastPartFocusRequester
                            menuPart = null
                            viewModel.markUnwatched(selected.id)
                            handFocusBack(targetRequester)
                        } else {
                            if (hideWatched) armPartMenuSuccessor()
                            val targetRequester = lastPartFocusRequester
                            menuPart = null
                            viewModel.markAsWatched(selected.id)
                            handFocusBack(targetRequester)
                        }
                    }
                )
            }

            PosterContextMenu(
                title = part.title
                    ?: part.name
                    ?: "",
                // The part's TMDB id plus the IMDB one this screen already
                // resolved for the badge, so the add reaches the trackers.
                libraryTarget = LibraryAddTarget(
                    mediaType = "movie",
                    imdbId = resolvedIds[
                        viewModel.lookupKey(part.id, "movie")
                    ],
                    tmdbId = part.id,
                    title = part.title
                        ?: part.name
                        ?: stringResource(R.string.media_untitled),
                    year = (part.releaseDate)
                        ?.take(4)?.toIntOrNull(),
                    posterUrl = part.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { TmdbRepository.POSTER_BASE + it }
                ),
                hideTarget = hideTarget(
                    part.title ?: part.name ?: "",
                    "movie",
                    part.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "${TmdbRepository.POSTER_BASE}$it" },
                    listOf(
                        part.id.toString(),
                        resolvedIds[
                            viewModel.lookupKey(part.id, "movie")
                        ]
                    ),
                    year = part.releaseDate?.take(4)?.toIntOrNull()
                ),
                actions = listOf(
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.app_open_this_movies_detail_page)
                    ) {
                        val selected = part
                        menuPart = null
                        // Raise the record a card press would, from the place
                        // this menu was opened: this action opens the SAME
                        // Detail page, and with no record Back reopened the
                        // rail at its top (see [BrowseReturnFocus]). The key
                        // and the place come from the same release-ordered list
                        // the rail paints, so the two agree by construction.
                        BrowseReturnFocus.record(
                            BrowseReturnTarget(
                                screenKey = browseReturnKey,
                                itemId = "collection_part:${selected.id}",
                                position = parts
                                    .indexOfFirst { it.id == selected.id }
                                    .takeIf { it >= 0 } ?: 0
                            )
                        )
                        onNavigateDetail(
                            "movie",
                            selected.id.toString()
                        )
                    },
                    // A part is always a movie, and the IMDb id is the one
                    // this screen already resolved for the poster's badge.
                    trailerMenuAction(
                        context = context,
                        tmdbId = part.id,
                        type = "movie",
                        imdbId = resolvedIds[
                            viewModel.lookupKey(part.id, "movie")
                        ],
                        titleName = part.title ?: part.name,
                        onDismissFirst = { dismissPartMenu() }
                    )
                ) + watchedActions,
                onBeforeHide = { armPartMenuSuccessor() },
                onDismiss = {
                    dismissPartMenu()
                }
            )
        }

        // The screensaver is drawn LAST, over the header, the rails and the
        // menu.
        BackHandler(enabled = screensaver.visible) {
            screensaver.dismiss()
        }
        if (screensaver.visible && screensaver.slides.isNotEmpty()) {
            HomeScreensaver(
                slides = screensaver.slides,
                genreOf = { meta -> screensaverGenres["${meta.id}:${meta.type}"] },
                onExit = { screensaver.dismiss() }
            )
        }
    }
}

/**
 * Fixed screen header: poster, name (or the collection's wordmark), accent
 * count line, and the collection overview. No type pill — the screen itself
 * says what it is.
 *
 * The wordmark is the header's TITLE, not a corner mark (spec 2026-11-23): a
 * title's Detail header draws its clearlogo in place of the name, and a
 * collection only ever had the name as plain text because its logo was being
 * spent on the thumbnail beside it. The two now split the one resolution the
 * thumbnail already ran - the still goes to the thumbnail, the logo to the
 * title - so the header never draws both and never fetches twice.
 */
@Composable
private fun CollectionHeader(
    name: String,
    collectionId: Int,
    overview: String?,
    posterUrl: String?,
    backdropUrl: String?,
    partCount: Int?,
    totalCount: Int? = null,
    hideWatched: Boolean,
    onToggleHideWatched: () -> Unit,
    chipFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    // ONE resolution per collection open, shared by the two draws below.
    //
    // It is deliberately always on, not gated on "Landscape Posters": the
    // clearlogo here is a TITLE treatment (the same one Detail gives a title),
    // so a viewer with portrait cards must still get the wordmark as the
    // headline - the thumbnail's own SHAPE still follows that setting, because
    // that is what the card reads for itself. The request is the one the
    // thumbnail used to make on its own (same id, same collection id space,
    // same empty addon backdrop), so nothing new is asked of TMDB or fanart.
    val art = rememberGlobalLandscapeArt(
        enabled = true,
        addonId = collectionId.toString(),
        addonType = ART_TYPE_COLLECTION
    )
    // The wordmark, once fanart answers one; null keeps the name text, so a
    // collection without a logo is never a blank header.
    val titleLogoUrl = art.second
    val drawLogo = !titleLogoUrl.isNullOrBlank()
    // The panel, with the collection's still behind its content when there is
    // one: a franchise header that carried only a poster left the rest of the
    // row as flat surface, and a chosen still had nowhere to be drawn. The
    // scrim is what keeps the name and the overview readable over it, and the
    // hairline edge is drawn last so the image cannot paint over it.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .kbDialogPlate()
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            // A still, not a logo: opaque art, so it keeps the loader's 565
            // default (audited 2026-11-21 - see ui/components/LogoArt.kt).
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                KBVoid.copy(alpha = 0.9f),
                                KBVoid.copy(alpha = 0.6f)
                            )
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlobalPosterCard(
                posterUrl = posterUrl,
                contentDescription = name,
                isWatched = false,
                onClick = {},
                posterWidth = 110.dp,
                posterHeight = 165.dp,
                // The header thumbnail is a collection tile like any other: the
                // id/type keep the collection's own rules (its images endpoint,
                // no title written over the art, its id out of the title
                // image-override space).
                artId = collectionId.toString(),
                artType = ART_TYPE_COLLECTION,
                // The SAME resolution the title above reads, with its logo half
                // cleared: the wordmark is drawn once, as the title. Without
                // the cleared half the card would draw a second one in the
                // corner - Kenny's "i dont want double logos" - and without the
                // pair it would resolve a second time for art it already has.
                resolvedArt = art.first to null,
                // The header's own poster is decoration, and it always was -
                // its click was a no-op. It stayed focusable, so it was the
                // first thing the D-pad highlighted on open, OK did nothing on
                // it, and reaching the films cost an extra DOWN. Out of the
                // focus order, the page opens on the first film instead, which
                // is what the press was going to be spent on anyway.
                modifier = Modifier.focusProperties { canFocus = false }
            )

            Column(
                modifier = Modifier
                    .padding(start = 18.dp)
                    .weight(1f)
            ) {
                if (drawLogo && titleLogoUrl != null) {
                    // The clearlogo AS the title, at the bounds - and through
                    // the request - the Detail header gives one: 68dp, fit to
                    // the column's width, transparent art decoded 8888 (see
                    // logoRequest), so the ten-foot logo stays sharp.
                    AsyncImage(
                        model = logoRequest(context, titleLogoUrl, crossfadeMs = 100),
                        contentDescription = name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                    )
                } else {
                    Text(
                        text = name,
                        // A collection hero is a screen title, not a section
                        // label: it was headlineSmall (22sp), so a saga's name
                        // read smaller than the page title of the screen that
                        // opened it.
                        style = MaterialTheme.typography.headlineLarge,
                        color = KBTextHi,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.kbHeading()
                    )
                }

                val countText = when {
                    totalCount != null && partCount != null && partCount != totalCount ->
                        stringResource(R.string.collection_movie_count_filtered, partCount, totalCount)
                    totalCount != null -> pluralStringResource(
                        R.plurals.collection_movie_count_total,
                        totalCount,
                        totalCount
                    )
                    partCount != null -> pluralStringResource(
                        R.plurals.collection_movie_count,
                        partCount,
                        partCount
                    )
                    else -> null
                }
                countText?.let { text ->
                    KBBadgePill(
                        text = text,
                        dotColor = KBAccent,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                overview
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        Text(
                            text = it,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                // The UNWATCHED chip (spec 2026-11-29, F3): the Library one to
                // the letter, in both its states. It is the toggle's only
                // trigger, which is why a toggle can never strand the D-pad on
                // the card it just deleted - the focus is here, on the chip,
                // when it happens.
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
            }
        }

        Box(
            Modifier
                .matchParentSize()
                .border(1.dp, KBTextLo.copy(alpha = 0.25f), KBShapePanel)
        )
    }
}

/**
 * Poster tile for a collection part: poster with watched badge plus a small
 * title/year caption — same proportions as search tiles, so a handful of
 * movies fills the rail instead of one stretched row each.
 */
@Composable
private fun CollectionPosterTile(
    part: TmdbCollectionPart,
    isWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isPartiallyWatched: Boolean = false,
    onMarkWatched: (() -> Unit)? = null,
    onMarkUnwatched: (() -> Unit)? = null
) {
    val posterSize = rememberPosterSize()
    // Landscape tiles are wider than the poster they replace, so the tile's own
    // container follows the shape the card is about to draw.
    val tileWidth = rememberPosterTileWidth(posterSize.width)
    // The tile's own focus drives the caption marquee below.
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .width(tileWidth)
            .onFocusChanged { focused = it.hasFocus }
    ) {
        val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
            title = part.title ?: part.name
                ?: stringResource(R.string.collection_movie_fallback),
            tmdbId = part.id,
            mediaType = "movie",
            year = null,
            posterUrl = part.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
            watched = isWatched,
            partiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onMarkWatched = onMarkWatched,
            onMarkUnwatched = onMarkUnwatched
        )
        GlobalPosterCard(
            posterUrl = part.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
            contentDescription = posterCardLabel(
                title = part.title ?: part.name
                    ?: stringResource(R.string.collection_movie_fallback),
                year = part.releaseDate?.take(4),
                watched = isWatched,
                partiallyWatched = isPartiallyWatched
            ),
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height,
            // A collection part carries only a poster; the shared resolver
            // fills in the backdrop + clearlogo for the landscape shape.
            artId = part.id.toString(),
            artType = "movie"
        )

        PosterCaptions(
            title = part.title ?: part.name,
            focused = focused,
            year = part.releaseDate?.take(4),
            rating = part.voteAverage,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}

