package com.kennyb1201.kbstream.ui.mobile

import android.content.res.Configuration
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.metaLine
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.ui.actor.ACTOR_ART_PREWARM_COUNT
import com.kennyb1201.kbstream.ui.actor.ACTOR_CREW_RAIL
import com.kennyb1201.kbstream.ui.actor.ACTOR_MOVIES_RAIL
import com.kennyb1201.kbstream.ui.actor.ACTOR_TV_RAIL
import com.kennyb1201.kbstream.ui.actor.ActorCreditPendingOverlay
import com.kennyb1201.kbstream.ui.actor.ActorCreditTapGate
import com.kennyb1201.kbstream.ui.actor.ActorEntryRole
import com.kennyb1201.kbstream.ui.actor.ActorFilmographySort
import com.kennyb1201.kbstream.ui.actor.ActorFilmographySortMemo
import com.kennyb1201.kbstream.ui.actor.ActorFilmographySortSession
import com.kennyb1201.kbstream.ui.actor.ActorPhoneFilmography
import com.kennyb1201.kbstream.ui.actor.ActorViewModel
import com.kennyb1201.kbstream.ui.actor.actorBrowseScreenKey
import com.kennyb1201.kbstream.ui.actor.actorCreditAllowedByOnlyShowLanguage
import com.kennyb1201.kbstream.ui.actor.actorCreditCaption
import com.kennyb1201.kbstream.ui.actor.actorCreditContentDescription
import com.kennyb1201.kbstream.ui.actor.actorCreditEntryKeyMatches
import com.kennyb1201.kbstream.ui.actor.actorCreditMediaType
import com.kennyb1201.kbstream.ui.actor.actorCreditMenuTitle
import com.kennyb1201.kbstream.ui.actor.actorKnownForTitle
import com.kennyb1201.kbstream.ui.actor.actorTitleEntryKey
import com.kennyb1201.kbstream.ui.actor.actorVisibleTopWorkCredit
import com.kennyb1201.kbstream.ui.actor.rememberActorOnlyShowLanguage
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.components.GlobalLandscapeArtCache
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PlayFromBeginningSelection
import com.kennyb1201.kbstream.ui.components.isSeriesType
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.MobileLoading
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterTile
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * An actor's page, for a finger.
 *
 * Same [ActorViewModel] as the TV page: the same `load(actorId)`, the same
 * sorted filmography (`sortedCredits`, so popularity order and the talk-show
 * filter are not re-derived here), the same resolved-id map and watched sets,
 * and the same `resolveAndNavigate` / mark-as-watched calls. The hidden-title
 * filter is the TV's too, with the resolved IMDb id in the tuple so a title
 * hidden from Home or the Library leaves the filmography as well.
 *
 * The TV page is a full-bleed still behind horizontal rails of credits. The
 * phone keeps the still as a header panel and lays each rail out as a titled
 * band in one vertical grid, which is the same adaptation the genre / studio /
 * decade pages use. A tap records the same [BrowseReturnTarget] the TV rail
 * records (rail key `moviesrow` / `tvrow` / `crewrow`, the credit's id plus its
 * role as the item), so backing out of a title's Detail page reopens the
 * filmography scrolled to that card. The record is honoured by scrolling: there
 * is no focus ring on a phone to put back.
 *
 * The long-press sheet is the shared one and offers what the TV menu offers:
 * Go to Details (recording the same place first), the watched toggle resolved
 * through the IMDb key with the credit's own `tmdb:<id>` fallback, the library
 * add and Hide everywhere.
 */
@Composable
fun ActorScreenMobile(
    actorId: Int,
    onBack: () -> Unit,
    onNavigateDetail: (String, String) -> Unit,
    entryRole: ActorEntryRole = ActorEntryRole.CAST,
    entryCreditKey: String? = null,
    viewModel: ActorViewModel = hiltViewModel()
) {
    val activeProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val localeTick by AppLanguage.localeArrivals.collectAsStateWithLifecycle()
    val loadIdentity by viewModel.loadIdentity.collectAsStateWithLifecycle()
    val expectedLoadIdentity = remember(
        actorId,
        activeProfile?.id,
        activeProfile?.kidsMaxAge,
        localeTick
    ) {
        viewModel.currentLoadIdentity(actorId)
    }
    val identityMatches = loadIdentity == expectedLoadIdentity
    val storedPerson by viewModel.person.collectAsStateWithLifecycle()
    val storedResolvedCreditIds by viewModel.resolvedCreditIds.collectAsStateWithLifecycle()
    val storedWatchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    val storedPartialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val storedIsLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val storedError by viewModel.error.collectAsStateWithLifecycle()
    val storedTopWorkBackdropUrl by viewModel.topWorkBackdropUrl.collectAsStateWithLifecycle()
    val storedTopWorkCredit by viewModel.topWorkCredit.collectAsStateWithLifecycle()
    val storedCertificationTimedOut by viewModel.certificationTimedOut.collectAsStateWithLifecycle()
    val storedHeaderBackdropUrl by viewModel.headerBackdropUrl.collectAsStateWithLifecycle()
    val storedHeaderBackdropKey by viewModel.headerBackdropCreditKey.collectAsStateWithLifecycle()
    val person = storedPerson.takeIf { identityMatches }
    val resolvedCreditIds = storedResolvedCreditIds.takeIf { identityMatches } ?: emptyMap()
    val watchedKeys = storedWatchedKeys.takeIf { identityMatches } ?: emptySet()
    val partialWatchedKeys = storedPartialWatchedKeys.takeIf { identityMatches } ?: emptySet()
    val isLoading = !identityMatches || storedIsLoading
    val error = storedError.takeIf { identityMatches }
    val topWorkBackdropUrl = storedTopWorkBackdropUrl.takeIf { identityMatches }
    val topWorkCredit = storedTopWorkCredit.takeIf { identityMatches }
    val certificationTimedOut = storedCertificationTimedOut.takeIf { identityMatches } == true
    val headerBackdropUrl = storedHeaderBackdropUrl.takeIf { identityMatches }
    val headerBackdropKey = storedHeaderBackdropKey.takeIf { identityMatches }
    val onlyShowLanguage = rememberActorOnlyShowLanguage(localeTick)

    val overridePaths = rememberImageOverridePaths()
    val hiddenTitleKeys = rememberHiddenTitleKeys()

    val screenKey = remember(actorId) { actorBrowseScreenKey(actorId) }
    // A saveable scroll record, scoped to this actor: rotation keeps the place,
    // a different actor opens at the top.
    val gridState = key(actorId) { rememberLazyGridState() }
    var returnTarget by remember(actorId) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    var entryLanded by remember(actorId) { mutableStateOf(false) }
    var menu by remember(actorId) {
        mutableStateOf<Pair<TmdbPersonCredit, BrowseReturnTarget>?>(null)
    }
    var landingAnnouncement by remember(actorId) {
        mutableStateOf<String?>(null)
    }
    var landingAnnouncementSerial by remember(actorId) {
        mutableStateOf(0)
    }
    var pendingCreditKey by remember(actorId) {
        mutableStateOf<String?>(null)
    }
    val creditTapGate = remember(actorId) { ActorCreditTapGate() }
    val actorLoadFailedLabel = stringResource(R.string.actor_load_failed)
    val latestCreditTapFailure = rememberUpdatedState(actorLoadFailedLabel)

    fun announce(text: String) {
        if (text.isBlank()) return
        landingAnnouncementSerial += 1
        landingAnnouncement = text
    }

    DisposableEffect(actorId) {
        onDispose { viewModel.cancelResolutionBatch(actorId) }
    }

    var filmographySort by remember(actorId, activeProfile?.id) {
        mutableStateOf(ActorFilmographySortSession.sortFor(activeProfile?.id))
    }
    fun applyFilmographySort(next: ActorFilmographySort) {
        if (next == filmographySort) return
        filmographySort = next
        ActorFilmographySortSession.remember(activeProfile?.id, next)
    }

    val castSortMemo = remember(actorId) { ActorFilmographySortMemo() }
    val crewSortMemo = remember(actorId) { ActorFilmographySortMemo() }

    // F1: biography state is per person and per bio text, never shared across
    // pages. Returning to a previously opened person starts collapsed by this
    // named rule; another person's expanded/overflow latch can never leak in.
    var bioExpanded by remember(
        actorId,
        person?.id,
        person?.biography,
        expectedLoadIdentity
    ) {
        mutableStateOf(false)
    }
    var bioOverflows by remember(
        actorId,
        person?.id,
        person?.biography,
        expectedLoadIdentity
    ) {
        mutableStateOf(false)
    }

    fun creditHidden(credit: TmdbPersonCredit, normalizedType: String): Boolean =
        HiddenTitles.hides(
            hiddenTitleKeys,
            normalizedType,
            credit.title ?: credit.name,
            (credit.releaseDate ?: credit.firstAirDate)?.take(4)?.toIntOrNull(),
            credit.id.toString(),
            resolvedCreditIds[viewModel.creditLookupKey(credit.id, normalizedType)]
        )

    // Batch G1: one memoized sort per (payload, filter, sort), computed off the
    // main thread; recomposition and scroll do not re-sort. The previous grid
    // snapshot stays painted while a sort/filter change recomputes.
    var filmography by remember(actorId, person, expectedLoadIdentity) {
        mutableStateOf<ActorPhoneFilmography?>(null)
    }
    LaunchedEffect(
        actorId,
        person,
        expectedLoadIdentity,
        filmographySort,
        resolvedCreditIds,
        hiddenTitleKeys,
        onlyShowLanguage
    ) {
        filmography = withContext(Dispatchers.Default) {
            if (person == null) {
                null
            } else {
                val sortedCast = castSortMemo.sorted(viewModel.sortedCredits(person), filmographySort)
                val moviesSorted = sortedCast.filter {
                    it.mediaType == "movie" &&
                        actorCreditAllowedByOnlyShowLanguage(it, onlyShowLanguage) &&
                        !creditHidden(it, "movie")
                }
                val tvSorted = sortedCast.filter {
                    it.mediaType == "tv" &&
                        actorCreditAllowedByOnlyShowLanguage(it, onlyShowLanguage) &&
                        !creditHidden(it, "series")
                }
                val crewSorted = crewSortMemo.sorted(viewModel.sortedCrewCredits(person), filmographySort).filter { credit ->
                    val normalizedType = if (credit.mediaType == "tv") "series" else "movie"
                    actorCreditAllowedByOnlyShowLanguage(credit, onlyShowLanguage) &&
                        !creditHidden(credit, normalizedType)
                }
                ActorPhoneFilmography(
                    movies = moviesSorted,
                    tvShows = tvSorted,
                    crew = crewSorted,
                    visibleTopWork = actorVisibleTopWorkCredit(moviesSorted + tvSorted, crewSorted)
                )
            }
        }
    }
    val movies = filmography?.movies.orEmpty()
    val tvShows = filmography?.tvShows.orEmpty()
    val crewCredits = filmography?.crew.orEmpty()
    val filmographyLoading = person != null && filmography == null
    val sortRowPresent = movies.isNotEmpty() || tvShows.isNotEmpty() || crewCredits.isNotEmpty()
    // Known-for and backdrop obey the same filtered set as the rails (C2).
    val visibleTopWorkCredit = filmography?.visibleTopWork
    val visibleTopKey = visibleTopWorkCredit?.let {
        actorTitleEntryKey(it.mediaType.orEmpty(), it.id)
    }
    val vmTopMatchesVisible = visibleTopKey != null &&
        visibleTopKey == topWorkCredit?.let {
            actorTitleEntryKey(it.mediaType.orEmpty(), it.id)
        }
    LaunchedEffect(visibleTopKey) {
        viewModel.requestHeaderBackdrop(visibleTopWorkCredit)
    }
    val backdropFallbackUrl = when {
        visibleTopKey == null -> null
        vmTopMatchesVisible -> topWorkBackdropUrl
        headerBackdropKey == visibleTopKey -> headerBackdropUrl
        else -> null
    }
    val emptyRetryAction: () -> Unit = { viewModel.load(actorId) }

    LaunchedEffect(expectedLoadIdentity) {
        viewModel.load(actorId)
    }

    LaunchedEffect(actorId) {
        returnTarget = BrowseReturnFocus.consume(screenKey)
    }

    // Puts the grid back on the credit the Detail page was opened from. The
    // credits can land after this grid composes, so the record is held until
    // the card is actually in the list; a record for a rail this page does not
    // paint falls through to the first credit.
    LaunchedEffect(returnTarget, movies, tvShows, crewCredits) {
        val target = returnTarget
        if (target == null && (entryRole != ActorEntryRole.CREW || entryLanded || crewCredits.isEmpty())) {
            return@LaunchedEffect
        }
        // Grid positions, laid out exactly as the items below are added: the
        // header, the optional biography, a label for each non-empty rail, and
        // the cards. The first card is the fallthrough for a record this page
        // cannot name (the credit is gone), which is where an ordinary open
        // starts anyway.
        //
        // Keyed by the same item id the record carries (the title, plus the job
        // for a crew card), so each card keeps its own position and the return
        // lands on the card that was tapped.
        val positions = LinkedHashMap<Pair<String, String>, Int>()
        var next = 1 +
            (if (person?.biography.orEmpty().isNotBlank()) 1 else 0) +
            (if (sortRowPresent) 1 else 0)
        if (movies.isNotEmpty()) {
            next += 1
            movies.forEachIndexed { index, credit ->
                positions[ACTOR_MOVIES_RAIL to viewModel.creditItemId(credit)] = next + index
            }
            next += movies.size
        }
        if (tvShows.isNotEmpty()) {
            next += 1
            tvShows.forEachIndexed { index, credit ->
                positions[ACTOR_TV_RAIL to viewModel.creditItemId(credit)] = next + index
            }
            next += tvShows.size
        }
        if (crewCredits.isNotEmpty()) {
            next += 1
            crewCredits.forEachIndexed { index, credit ->
                positions[ACTOR_CREW_RAIL to viewModel.creditItemId(credit)] = next + index
            }
        }
        if (target == null) {
            val entryIndex = entryCreditKey?.let { key ->
                crewCredits.indexOfFirst { actorCreditEntryKeyMatches(it, key) }
                    .takeIf { it >= 0 }
                    ?.let { index -> positions[ACTOR_CREW_RAIL to viewModel.creditItemId(crewCredits[index])] }
            } ?: positions.entries.firstOrNull { it.key.first == ACTOR_CREW_RAIL }?.value
                ?: return@LaunchedEffect
            runCatching { gridState.scrollToItem(entryIndex) }
            entryLanded = true
            crewCredits.firstOrNull()?.let { crewCredit ->
                announce(actorCreditContentDescription(person?.name.orEmpty(), crewCredit))
            }
            return@LaunchedEffect
        }
        val recordedIndex = target.railKey?.let { railKey ->
            positions[railKey to target.itemId]
        }
        val index = recordedIndex
            ?: positions.values.firstOrNull()
            ?: return@LaunchedEffect
        runCatching { gridState.scrollToItem(index) }
        val landedCredit = when (target.railKey) {
            ACTOR_MOVIES_RAIL -> movies
            ACTOR_TV_RAIL -> tvShows
            ACTOR_CREW_RAIL -> crewCredits
            else -> emptyList()
        }.firstOrNull { viewModel.creditItemId(it) == target.itemId }
        if (landedCredit != null) {
            announce(
                actorCreditContentDescription(person?.name.orEmpty(), landedCredit)
            )
        }
        returnTarget = null
    }

    fun creditWatched(credit: TmdbPersonCredit, normalizedType: String): Boolean {
        val imdbKey = resolvedCreditIds[viewModel.creditLookupKey(credit.id, normalizedType)]
            ?.let { viewModel.watchedKey(it, normalizedType) }
        return (imdbKey != null && imdbKey in watchedKeys) ||
            viewModel.watchedKey(WatchedStatusKeys.tmdbKeyId(credit.id), normalizedType) in
            watchedKeys
    }

    fun creditPartiallyWatched(credit: TmdbPersonCredit, normalizedType: String): Boolean {
        if (creditWatched(credit, normalizedType)) return false
        val imdbKey = resolvedCreditIds[viewModel.creditLookupKey(credit.id, normalizedType)]
            ?.let { viewModel.watchedKey(it, normalizedType) }
        return (imdbKey != null && imdbKey in partialWatchedKeys) ||
            viewModel.watchedKey(WatchedStatusKeys.tmdbKeyId(credit.id), normalizedType) in
            partialWatchedKeys
    }

    // The caller's navigation is a parameter rather than a capture, so a card's
    // remembered click (perf spec 2026-11-22, item 4 remainder) can hand over
    // the CURRENT one instead of the one that built the closure.
    fun openCredit(
        credit: TmdbPersonCredit,
        target: BrowseReturnTarget,
        onNavigate: (String, String) -> Unit
    ) {
        val cardKey = viewModel.creditItemId(credit)
        if (!creditTapGate.begin(cardKey)) return
        pendingCreditKey = cardKey
        BrowseReturnFocus.record(target)
        viewModel.resolveAndNavigate(
            credit.id,
            credit.mediaType ?: "movie",
            { type, routeId ->
                pendingCreditKey = null
                creditTapGate.finish()
                onNavigate(type, routeId)
            },
            onFailure = {
                pendingCreditKey = null
                creditTapGate.finish()
                announce(latestCreditTapFailure.value)
            }
        )
    }

    MobileTheme {
        // Landscape cards are wider than posters, so the columns widen with
        // them - the same 168dp the catalog grid uses.
        val landscape = rememberGlobalLandscape()
        val posterSize = rememberTouchPosterSize()
        val tileWidth =
            if (landscape) landscapeTileWidth(posterSize.width) else posterSize.width
        // Three poster columns in portrait, more when the phone is turned.
        val columns = rememberMobileGridColumns(
            preferredTileWidth = tileWidth,
            landscape = landscape
        )
        // Batch G4: phone landscape prewarm parity with TV - warm the first
        // screenful through the same cache the cards read, bounded and
        // concurrent, so the first scroll does not pay a network round-trip.
        val prewarmContext = LocalContext.current
        LaunchedEffect(movies, tvShows, crewCredits) {
            if (!AppPreferences.landscapePostersActive(prewarmContext)) return@LaunchedEffect
            val credits = (movies + tvShows + crewCredits).take(ACTOR_ART_PREWARM_COUNT)
            if (credits.isEmpty()) return@LaunchedEffect
            coroutineScope {
                credits.mapNotNull { credit ->
                    credit.mediaType?.let { type ->
                        async {
                            GlobalLandscapeArtCache.resolve(
                                prewarmContext,
                                LandscapeArtRequest(id = credit.id.toString(), type = type)
                            )
                        }
                    }
                }.awaitAll()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = 28.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .mobileScrollbar(gridState)
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    val loaded = person
                    Column {
                        // Top-left of the header, on its own line: the hero
                        // below starts with the portrait, so an overlaid arrow
                        // would sit on the actor's face.
                        MobileBackButton(onBack = onBack)
                        ActorHeader(
                            name = loaded?.name ?: stringResource(R.string.actor_fallback_name),
                            meta = loaded?.metaLine().orEmpty(),
                            // The shared title rule, so the phone's line reads
                            // exactly like the TV's - job included for a crew credit
                            // (decision D-2, spec 2026-11-30).
                            knownFor = visibleTopWorkCredit?.let { actorKnownForTitle(it) },
                            portraitUrl = loaded?.profilePath
                                ?.let { TmdbRepository.PROFILE_BASE + it },
                            backdropUrl = TmdbRepository.cardBackdropUrl(
                                imageOverrideBackdropUrl(
                                    paths = overridePaths,
                                    tmdbId = visibleTopWorkCredit?.id,
                                    screen = ImageOverrides.SCREEN_ALL,
                                    fallbackUrl = backdropFallbackUrl
                                )
                            )
                        )
                    }
                }

                when {
                    isLoading && person == null -> item(
                        key = "loading",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileLoading()
                    }

                    error != null && person == null -> item(
                        key = "error",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileStatus(
                            message = stringResource(R.string.actor_load_failed),
                            actionLabel = stringResource(R.string.action_try_again),
                            onAction = { viewModel.load(actorId) }
                        )
                    }

                    person != null -> {
                        val biography = person?.biography.orEmpty()
                        if (sortRowPresent) {
                            item(key = "sortrow", span = { GridItemSpan(maxLineSpan) }) {
                                MobileActorSortRow(
                                    sort = filmographySort,
                                    onSelect = { applyFilmographySort(it) }
                                )
                            }
                        }

                        if (biography.isNotBlank()) {
                            item(key = "biography", span = { GridItemSpan(maxLineSpan) }) {
                                BiographyBlock(
                                    biography = biography,
                                    expanded = bioExpanded,
                                    overflows = bioOverflows,
                                    gridState = gridState,
                                    onExpandedChange = { bioExpanded = it },
                                    onOverflowChange = { bioOverflows = it },
                                    onAnnounce = { announce(it) }
                                )
                            }
                        }

                        if (movies.isNotEmpty()) {
                            item(key = "moviesheader", span = { GridItemSpan(maxLineSpan) }) {
                                SectionLabel(stringResource(R.string.actor_movies))
                            }
                            itemsIndexed(
                                items = movies,
                                key = { _, credit ->
                                    "movie:${credit.id}:${credit.character.orEmpty()}"
                                },
                                // One reuse pool per section: a film credit and
                                // a series credit are different cells, and a
                                // shared pool made the composables swap
                                // contents across the grid's boundary (the TV
                                // rail's rule).
                                contentType = { _, _ -> "actor-movie" }
                            ) { index, credit ->
                                // Stable per-cell handlers (perf spec
                                // 2026-11-22, item 4 remainder): a person's
                                // credits can be dozens of cells, and every one
                                // used to be rebuilt on each pass.
                                val currentOnNavigateDetail =
                                    rememberUpdatedState(onNavigateDetail)
                                val creditClick = remember(credit, index) {
                                    {
                                        openCredit(
                                            credit,
                                            BrowseReturnTarget(
                                                screenKey = screenKey,
                                                itemId = viewModel.creditItemId(credit),
                                                position = index,
                                                railKey = ACTOR_MOVIES_RAIL
                                            ),
                                            currentOnNavigateDetail.value
                                        )
                                    }
                                }
                                val creditLongClick = remember(credit, index) {
                                    {
                                        menu = credit to BrowseReturnTarget(
                                            screenKey = screenKey,
                                            itemId = viewModel.creditItemId(credit),
                                            position = index,
                                            railKey = ACTOR_MOVIES_RAIL
                                        )
                                    }
                                }
                                val creditActionType = actorCreditMediaType(credit, "movie")
                                val creditWatchedToggle = {
                                    val currentlyWatched =
                                        creditWatched(credit, creditActionType)
                                    if (currentlyWatched) {
                                        viewModel.markUnwatched(
                                            credit.id,
                                            credit.mediaType ?: creditActionType
                                        )
                                    } else {
                                        viewModel.markAsWatched(
                                            credit.id,
                                            credit.mediaType ?: creditActionType
                                        )
                                    }
                                    announce(
                                        watchedMenuLabel(
                                            isWatched = !currentlyWatched,
                                            mediaType = creditActionType
                                        )
                                    )
                                }
                                CreditTile(
                                    // The two credit sections fill in as the
                                    // person loads; each cell fades into its
                                    // slot rather than the grid appearing.
                                    modifier = Modifier.then(kbAnimateItem()),
                                    credit = credit,
                                    personName = person?.name.orEmpty(),
                                    isWatched = creditWatched(credit, creditActionType),
                                    isPartiallyWatched =
                                        creditPartiallyWatched(credit, creditActionType),
                                    actionMediaType = creditActionType,
                                    resolvedImdbId = resolvedCreditIds[
                                        viewModel.creditLookupKey(credit.id, creditActionType)
                                    ],
                                    onWatchedAction = creditWatchedToggle,
                                    onPlayManually = {
                                        ManualSourceSelection.request()
                                        creditClick()
                                    },
                                    onPlayFromBeginning = {
                                        PlayFromBeginningSelection.request(
                                            creditActionType,
                                            listOf(credit.id.toString())
                                        )
                                        creditClick()
                                    },
                                    onAnnounce = { announce(it) },
                                    pending = pendingCreditKey == viewModel.creditItemId(credit),
                                    onClick = creditClick,
                                    onLongClick = creditLongClick
                                )
                            }
                        }

                        if (tvShows.isNotEmpty()) {
                            item(key = "tvheader", span = { GridItemSpan(maxLineSpan) }) {
                                SectionLabel(stringResource(R.string.actor_tv_shows))
                            }
                            itemsIndexed(
                                items = tvShows,
                                key = { _, credit ->
                                    "tv:${credit.id}:${credit.character.orEmpty()}"
                                },
                                contentType = { _, _ -> "actor-series" }
                            ) { index, credit ->
                                // Stable per-cell handlers, as in the movies
                                // section above.
                                val currentOnNavigateDetail =
                                    rememberUpdatedState(onNavigateDetail)
                                val creditClick = remember(credit, index) {
                                    {
                                        openCredit(
                                            credit,
                                            BrowseReturnTarget(
                                                screenKey = screenKey,
                                                itemId = viewModel.creditItemId(credit),
                                                position = index,
                                                railKey = ACTOR_TV_RAIL
                                            ),
                                            currentOnNavigateDetail.value
                                        )
                                    }
                                }
                                val creditLongClick = remember(credit, index) {
                                    {
                                        menu = credit to BrowseReturnTarget(
                                            screenKey = screenKey,
                                            itemId = viewModel.creditItemId(credit),
                                            position = index,
                                            railKey = ACTOR_TV_RAIL
                                        )
                                    }
                                }
                                val creditActionType = actorCreditMediaType(credit, "series")
                                val creditWatchedToggle = {
                                    val currentlyWatched =
                                        creditWatched(credit, creditActionType)
                                    if (currentlyWatched) {
                                        viewModel.markUnwatched(
                                            credit.id,
                                            credit.mediaType ?: creditActionType
                                        )
                                    } else {
                                        viewModel.markAsWatched(
                                            credit.id,
                                            credit.mediaType ?: creditActionType
                                        )
                                    }
                                    announce(
                                        watchedMenuLabel(
                                            isWatched = !currentlyWatched,
                                            mediaType = creditActionType
                                        )
                                    )
                                }
                                CreditTile(
                                    modifier = Modifier.then(kbAnimateItem()),
                                    credit = credit,
                                    personName = person?.name.orEmpty(),
                                    isWatched = creditWatched(credit, creditActionType),
                                    isPartiallyWatched =
                                        creditPartiallyWatched(credit, creditActionType),
                                    actionMediaType = creditActionType,
                                    resolvedImdbId = resolvedCreditIds[
                                        viewModel.creditLookupKey(credit.id, creditActionType)
                                    ],
                                    onWatchedAction = creditWatchedToggle,
                                    onPlayManually = {
                                        ManualSourceSelection.request()
                                        creditClick()
                                    },
                                    onPlayFromBeginning = {
                                        PlayFromBeginningSelection.request(
                                            creditActionType,
                                            listOf(credit.id.toString())
                                        )
                                        creditClick()
                                    },
                                    onAnnounce = { announce(it) },
                                    pending = pendingCreditKey == viewModel.creditItemId(credit),
                                    onClick = creditClick,
                                    onLongClick = creditLongClick
                                )
                            }
                        }

                        if (crewCredits.isNotEmpty()) {
                            item(key = "crewheader", span = { GridItemSpan(maxLineSpan) }) {
                                SectionLabel(
                                    stringResource(R.string.actor_directing_writing)
                                )
                            }
                            itemsIndexed(
                                items = crewCredits,
                                // One card per (mediaType, id); its id carries the
                                // canonical job(s), so cast and crew rows and a
                                // film/series id collision stay distinct.
                                key = { _, credit ->
                                    "crew:${viewModel.creditItemId(credit)}"
                                },
                                contentType = { _, _ -> "actor-crew" }
                            ) { index, credit ->
                                // The crew rail mixes films and series, so the
                                // badge type comes off the credit itself.
                                val creditType =
                                    if (credit.mediaType == "tv") "series" else "movie"
                                // Stable per-cell handlers, as in the two credit
                                // sections above.
                                val currentOnNavigateDetail =
                                    rememberUpdatedState(onNavigateDetail)
                                val creditClick = remember(credit, index) {
                                    {
                                        openCredit(
                                            credit,
                                            BrowseReturnTarget(
                                                screenKey = screenKey,
                                                itemId = viewModel.creditItemId(credit),
                                                position = index,
                                                railKey = ACTOR_CREW_RAIL
                                            ),
                                            currentOnNavigateDetail.value
                                        )
                                    }
                                }
                                val creditLongClick = remember(credit, index) {
                                    {
                                        menu = credit to BrowseReturnTarget(
                                            screenKey = screenKey,
                                            itemId = viewModel.creditItemId(credit),
                                            position = index,
                                            railKey = ACTOR_CREW_RAIL
                                        )
                                    }
                                }
                                val creditActionType = actorCreditMediaType(credit, creditType)
                                val creditWatchedToggle = {
                                    val currentlyWatched =
                                        creditWatched(credit, creditActionType)
                                    if (currentlyWatched) {
                                        viewModel.markUnwatched(
                                            credit.id,
                                            credit.mediaType ?: creditActionType
                                        )
                                    } else {
                                        viewModel.markAsWatched(
                                            credit.id,
                                            credit.mediaType ?: creditActionType
                                        )
                                    }
                                    announce(
                                        watchedMenuLabel(
                                            isWatched = !currentlyWatched,
                                            mediaType = creditActionType
                                        )
                                    )
                                }
                                CreditTile(
                                    modifier = Modifier.then(kbAnimateItem()),
                                    credit = credit,
                                    personName = person?.name.orEmpty(),
                                    isWatched = creditWatched(credit, creditActionType),
                                    isPartiallyWatched =
                                        creditPartiallyWatched(credit, creditActionType),
                                    actionMediaType = creditActionType,
                                    resolvedImdbId = resolvedCreditIds[
                                        viewModel.creditLookupKey(credit.id, creditActionType)
                                    ],
                                    onWatchedAction = creditWatchedToggle,
                                    onPlayManually = {
                                        ManualSourceSelection.request()
                                        creditClick()
                                    },
                                    onPlayFromBeginning = {
                                        PlayFromBeginningSelection.request(
                                            creditActionType,
                                            listOf(credit.id.toString())
                                        )
                                        creditClick()
                                    },
                                    onAnnounce = { announce(it) },
                                    pending = pendingCreditKey == viewModel.creditItemId(credit),
                                    onClick = creditClick,
                                    onLongClick = creditLongClick
                                )
                            }
                        }

                        if (!filmographyLoading) {
                        if (movies.isEmpty() && tvShows.isEmpty() && crewCredits.isEmpty()) {
                            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                                MobileStatus(
                                    message = stringResource(R.string.actor_no_credits),
                                    actionLabel = stringResource(
                                        if (certificationTimedOut) R.string.action_try_again
                                        else R.string.action_back
                                    ),
                                    onAction = if (certificationTimedOut) {
                                        emptyRetryAction
                                    } else {
                                        onBack
                                    }
                                )
                            }
                        }
                        }
                    }

                    // No person and no error: the load answered nothing (a
                    // blank API key, or a person TMDB returned null for). The
                    // header above drew a name-less stub; this names the state
                    // instead of leaving the grid empty.
                    else -> item(
                        key = "no-person",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileStatus(
                            message = stringResource(R.string.actor_load_failed),
                            actionLabel = stringResource(R.string.action_try_again),
                            onAction = { viewModel.load(actorId) }
                        )
                    }
                }
            }

            landingAnnouncement?.takeIf { it.isNotBlank() }?.let { announcement ->
                key(landingAnnouncementSerial) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(1.dp)
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = announcement
                            }
                    )
                }
            }

            menu?.let { (credit, target) ->
                val normalizedType = when (credit.mediaType?.lowercase()) {
                    "tv", "series" -> "series"
                    else -> "movie"
                }
                val watched = creditWatched(credit, normalizedType)
                val menuYear = (credit.releaseDate ?: credit.firstAirDate)?.take(4)
                val menuSubtitleParts = if (credit.crewJobs.isNotEmpty()) {
                    listOfNotNull(menuYear, person?.name?.takeIf { it.isNotBlank() })
                } else {
                    menuYear?.let { year ->
                        listOfNotNull(
                            year,
                            credit.character?.takeIf { it.isNotBlank() }
                        )
                    }.orEmpty()
                }
                PosterContextMenu(
                    title = actorCreditMenuTitle(credit),
                    subtitle = menuSubtitleParts.takeIf { it.isNotEmpty() }
                        ?.joinToString(" · "),
                    libraryTarget = LibraryAddTarget(
                        mediaType = normalizedType,
                        imdbId = resolvedCreditIds[
                            viewModel.creditLookupKey(credit.id, normalizedType)
                        ],
                        tmdbId = credit.id,
                        title = credit.title
                            ?: credit.name
                            ?: stringResource(R.string.media_untitled),
                        year = (credit.releaseDate ?: credit.firstAirDate)
                            ?.take(4)?.toIntOrNull(),
                        posterUrl = credit.posterPath
                            ?.takeIf { it.isNotBlank() }
                            ?.let { TmdbRepository.POSTER_BASE + it }
                    ),
                    hideTarget = hideTarget(
                        credit.title ?: credit.name ?: "",
                        normalizedType,
                        credit.posterPath
                            ?.takeIf { it.isNotBlank() }
                            ?.let { "${TmdbRepository.POSTER_BASE}$it" },
                        listOf(
                            credit.id.toString(),
                            resolvedCreditIds[
                                viewModel.creditLookupKey(credit.id, normalizedType)
                            ]
                        ),
                        year = (credit.releaseDate ?: credit.firstAirDate)
                            ?.take(4)?.toIntOrNull()
                    ),
                    actions = listOf(
                        PosterContextAction(
                            menuId = PosterMenuActionId.GO_TO_DETAILS,
                            label = stringResource(R.string.action_go_to_details),
                            description = stringResource(R.string.action_open_detail_page)
                        ) {
                            menu = null
                            // The menu opens the same Detail page a card press
                            // does, so it raises the same return record.
                            BrowseReturnFocus.record(target)
                            viewModel.resolveAndNavigate(
                                credit.id,
                                credit.mediaType ?: normalizedType,
                                onNavigateDetail
                            )
                        },
                        PosterContextAction(
                            menuId = if (watched) {
                                PosterMenuActionId.MARK_UNWATCHED
                            } else {
                                PosterMenuActionId.MARK_WATCHED
                            },
                            selected = watched,
                            label = watchedMenuLabel(
                                isWatched = watched,
                                mediaType = normalizedType
                            ),
                            description = watchedMenuDescription(
                                isWatched = watched,
                                mediaType = normalizedType
                            )
                        ) {
                            menu = null
                            if (watched) {
                                viewModel.markUnwatched(
                                    credit.id,
                                    credit.mediaType ?: normalizedType
                                )
                            } else {
                                viewModel.markAsWatched(
                                    credit.id,
                                    credit.mediaType ?: normalizedType
                                )
                            }
                            announce(
                                watchedMenuLabel(
                                    isWatched = !watched,
                                    mediaType = normalizedType
                                )
                            )
                        }
                    ),
                    onDismiss = { menu = null }
                )
            }
        }
    }
}

/**
 * The actor header: still, portrait (or initials), name, facts, known-for.
 *
 * F2/F3: the plate and backdrop shrink in landscape/large-font, but the header
 * stays in normal grid flow and grows with its text ([heightIn], never a fixed
 * height) so large fonts cannot clip the header or paint over the rails. The
 * merged semantics carries the full name/meta/Known-for regardless of paint
 * (F4), and the row is a focusable read stop.
 */
@Composable
private fun ActorHeader(
    name: String,
    meta: String,
    knownFor: String?,
    portraitUrl: String?,
    backdropUrl: String?
) {
    val configuration = LocalConfiguration.current
    val fontScale = LocalDensity.current.fontScale
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val compact = landscape || fontScale > 1.15f
    val portraitWidth = if (compact) 64.dp else 80.dp
    val portraitHeight = if (compact) 96.dp else 120.dp
    val headerMinHeight = if (compact) 120.dp else 160.dp
    val headerAnnouncement = listOfNotNull(
        name.takeIf { it.isNotBlank() },
        meta.takeIf { it.isNotBlank() },
        knownFor?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.actor_known_for, it) }
    ).joinToString(" · ")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = headerMinHeight)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(KBShapeCard)
                .background(KBSurface)
        ) {
            if (!backdropUrl.isNullOrBlank()) {
                AsyncImage(
                    model = backdropUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                KBVoid.copy(alpha = 0.92f),
                                KBVoid.copy(alpha = 0.55f)
                            )
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusable()
                .clearAndSetSemantics {
                    contentDescription = headerAnnouncement
                    heading()
                }
                .padding(if (compact) 12.dp else 16.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Portrait(
                portraitUrl = portraitUrl,
                name = name,
                width = portraitWidth,
                height = portraitHeight
            )
            Column(
                modifier = Modifier
                    .padding(start = 14.dp)
                    .weight(1f)
            ) {
                Text(
                    text = name,
                    color = KBTextHi,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                knownFor?.let { title ->
                    Text(
                        text = stringResource(R.string.actor_known_for, title),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

/** The 2:3 portrait plate, or the person's initials when TMDB has no image. */
@Composable
private fun Portrait(
    portraitUrl: String?,
    name: String,
    width: androidx.compose.ui.unit.Dp = 96.dp,
    height: androidx.compose.ui.unit.Dp = 144.dp
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(KBShapeCard)
            .background(KBSurfaceRaised),
        contentAlignment = Alignment.Center
    ) {
        if (portraitUrl != null) {
            AsyncImage(
                model = portraitUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = remember(name) {
                    name.trim().split(" ")
                        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                        .take(2)
                        .joinToString("")
                },
                color = KBTextLo,
                style = MaterialTheme.typography.headlineMedium
            )
        }
    }
}

/** The biography, four lines until expanded - the TV page's toggle, as a tap. */
@Composable
private fun BiographyBlock(
    biography: String,
    expanded: Boolean,
    overflows: Boolean,
    gridState: LazyGridState,
    onExpandedChange: (Boolean) -> Unit,
    onOverflowChange: (Boolean) -> Unit,
    onAnnounce: (String) -> Unit
) {
    val lessLabel = stringResource(R.string.actor_view_less)
    val moreLabel = stringResource(R.string.actor_view_more)
    val scope = rememberCoroutineScope()
    var pillTopInRoot by remember { mutableStateOf<Float?>(null) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Text(
            text = biography,
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded && result.hasVisualOverflow != overflows) {
                    onOverflowChange(result.hasVisualOverflow)
                }
            }
        )
        if (overflows) {
            KBButton(
                label = if (expanded) lessLabel else moreLabel,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .onGloballyPositioned { coordinates ->
                        pillTopInRoot = coordinates.positionInRoot().y
                    }
                    .semantics {
                        stateDescription = if (expanded) lessLabel else moreLabel
                    }
            ) {
                val collapsing = expanded
                val anchorTop = pillTopInRoot
                onExpandedChange(!expanded)
                onAnnounce(if (expanded) lessLabel else moreLabel)
                // F1: collapsing shortens the grid item above the pill. Feed
                // the height change back into the grid scroll each animation
                // frame so the pill stays where the finger left it.
                if (collapsing && anchorTop != null) {
                    scope.launch {
                        var tries = 0
                        var stableFrames = 0
                        var sawChange = false
                        while (tries < 40) {
                            withFrameNanos { }
                            val currentTop = pillTopInRoot ?: break
                            val delta = currentTop - anchorTop
                            if (abs(delta) > 0.5f) {
                                sawChange = true
                                stableFrames = 0
                                gridState.scrollBy(delta)
                            } else if (sawChange) {
                                stableFrames++
                                if (stableFrames >= 2) break
                            }
                            tries++
                        }
                    }
                }
            }
        }
    }
}

/** F5 in-page filmography sort, touch twin of the TV chip row. */
@Composable
private fun MobileActorSortRow(
    sort: ActorFilmographySort,
    onSelect: (ActorFilmographySort) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ActorFilmographySort.entries.forEach { option ->
            TouchChoiceChip(
                label = stringResource(
                    when (option) {
                        ActorFilmographySort.DEFAULT -> R.string.player_default
                        ActorFilmographySort.YEAR -> R.string.collection_sort_release
                        ActorFilmographySort.TITLE -> R.string.collection_sort_title
                    }
                ),
                selected = sort == option,
                onClick = { onSelect(option) }
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .padding(top = 6.dp)
            .semantics { heading() }
    )
}

/** One filmography card, with the shared badges and caption block. */
@Composable
private fun CreditTile(
    credit: TmdbPersonCredit,
    personName: String,
    isWatched: Boolean,
    isPartiallyWatched: Boolean,
    actionMediaType: String,
    resolvedImdbId: String?,
    onWatchedAction: () -> Unit,
    onPlayManually: () -> Unit,
    onPlayFromBeginning: () -> Unit,
    onAnnounce: (String) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    pending: Boolean = false,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val landscape = rememberGlobalLandscape()
    val posterSize = rememberTouchPosterSize()
    val requestWidthPx = with(density) {
        (if (landscape) landscapeTileWidth(posterSize.width) else posterSize.width).toPx()
    }.roundToInt()
    val requestHeightPx = with(density) {
        (if (landscape) landscapeTileHeight(posterSize.width) else posterSize.height).toPx()
    }.roundToInt()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val actionTitle = credit.title ?: credit.name ?: ""
        val actionPoster = credit.posterPath?.let { TmdbRepository.POSTER_BASE + it }
        val actionYear = (credit.releaseDate ?: credit.firstAirDate)?.take(4)?.toIntOrNull()
        val hiddenMessage = stringResource(R.string.poster_hidden_title, actionTitle)
        val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
            libraryTarget = LibraryAddTarget(
                mediaType = actionMediaType,
                imdbId = resolvedImdbId,
                tmdbId = credit.id,
                title = actionTitle,
                year = actionYear,
                posterUrl = actionPoster
            ),
            hideTarget = hideTarget(
                actionTitle,
                actionMediaType,
                actionPoster,
                listOf(credit.id.toString(), resolvedImdbId),
                year = actionYear
            ),
            watched = isWatched,
            partiallyWatched = isPartiallyWatched,
            hasReminder = isSeriesType(actionMediaType),
            onClick = onClick,
            onWatched = onWatchedAction,
            onPlayManually = onPlayManually,
            onPlayFromBeginning = onPlayFromBeginning,
            onAfterHide = { onAnnounce(hiddenMessage) }
        )
        // Shape follows Settings' global landscape switch ("Landscape Posters
        // Everywhere"), like every other catalog surface on the phone.
        ActorCreditPendingOverlay(visible = pending) {
        TouchGlobalPosterTile(
            posterUrl = credit.posterPath?.let { TmdbRepository.POSTER_BASE + it },
            contentDescription = actorCreditContentDescription(personName, credit),
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            artId = credit.id.toString(),
            artType = credit.mediaType
                ?: if (credit.firstAirDate != null) "tv" else "movie",
            requestWidthPx = requestWidthPx,
            requestHeightPx = requestHeightPx,
            modifier = Modifier.fillMaxWidth()
        )
        }
        // Shared caption block, so the poster-caption toggles reach a
        // filmography like they reach every other rail.
        TouchPosterCaptions(
            title = credit.title ?: credit.name ?: stringResource(R.string.media_untitled),
            year = (credit.releaseDate ?: credit.firstAirDate)?.take(4),
            rating = credit.voteAverage,
            // Crew paints its job where cast paints the character; merged
            // jobs already read as "Director · Writer".
            role = actorCreditCaption(credit)
        )
    }
}

