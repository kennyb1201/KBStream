package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionPart
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.browseTitleIsWatched
import com.kennyb1201.kbstream.ui.browse.collectionBrowseScreenKey
import com.kennyb1201.kbstream.ui.collection.CollectionSort
import com.kennyb1201.kbstream.ui.collection.CollectionViewModel
import com.kennyb1201.kbstream.ui.collection.sortCollectionParts
import com.kennyb1201.kbstream.ui.components.ART_TYPE_COLLECTION
import com.kennyb1201.kbstream.ui.components.BrandMarkImage
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.kbHeading
import com.kennyb1201.kbstream.ui.components.posterCardLabel
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscapeArt
import com.kennyb1201.kbstream.ui.components.imageOverridePosterUrl
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.touch.MobileLoading
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterTile
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * A collection (franchise), for a finger.
 *
 * Same [CollectionViewModel], same release-ordered parts, same hidden-title
 * filter, same watched arithmetic (the resolved IMDB key first, the TMDB key
 * second) and the same two-item context menu. The TV page is a fixed header
 * over one horizontal rail because a collection is two to five films and fills
 * one screen; the phone keeps the header and lays the parts out as a grid,
 * which is what a thumb can scroll through and tap.
 *
 * Taps record the same [BrowseReturnTarget] the TV rail records, so backing out
 * of a film's Detail page reopens the collection scrolled to that film. The
 * record is honoured by scrolling, not by focus: a phone has no focus ring to
 * put back on the poster.
 *
 * The header's backdrop goes through the same override chain as the TV
 * header - this screen's own still, then the all-screens still, then TMDB's -
 * so an image chosen for the collection is the one drawn on both form factors.
 */
@Composable
fun CollectionScreenMobile(
    collectionId: Int,
    collectionName: String,
    onBack: () -> Unit,
    onNavigateDetail: (type: String, id: String) -> Unit,
    viewModel: CollectionViewModel = hiltViewModel()
) {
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
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    // Read for the all-hidden branch below, whose only way out of the state it
    // describes is unhiding every title.
    val context = LocalContext.current
    val overridePaths = rememberImageOverridePaths()
    val filteredEmpty = collectionRaw != null &&
        collectionRaw.parts.isEmpty() &&
        (collectionTotal ?: 0) > 0

    // Two passes, in this order: hidden films first, then the UNWATCHED chip.
    // Kept apart because F5 has to know WHICH filter emptied the list - a
    // collection whose every film is watched is not one whose every film is
    // hidden, and only one of the two has UNHIDE ALL as its way out.
    val collectionUnwatched = remember(collectionRaw, resolvedIds, hiddenTitleKeys) {
        collectionRaw?.let { detail ->
            detail.copy(
                parts = detail.parts.filterNot { part ->
                    HiddenTitles.hides(
                        hiddenTitleKeys,
                        "movie",
                        part.title ?: part.name,
                        part.releaseDate?.take(4)?.toIntOrNull(),
                        part.id.toString(),
                        resolvedIds[viewModel.lookupKey(part.id, "movie")]
                    )
                }
            )
        }
    }
    // The chip's pass, over the parts above: the badge's own two-flavor watched
    // test, so a film with no resolved IMDb id is still judged under its
    // `tmdb:<n>` key and the filter never waits on the resolution pass. The
    // canonical parts are never touched (see [withoutWatched]'s rule).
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

    // Release order, resolved once: the grid paints in this order and the card
    // a return is coming back for is a position in THIS list.
    val parts = remember(collection?.parts, collectionSort) {
        sortCollectionParts(collection?.parts.orEmpty(), collectionSort)
    }
    // Franchise sequence follows the SAME order before hidden/watched filters,
    // so filtering never renumbers the badges (Drilldowns F4).
    val baseParts = remember(collectionRaw, collectionSort) {
        sortCollectionParts(collectionRaw?.parts.orEmpty(), collectionSort)
    }

    val screenKey = remember(collectionId) { collectionBrowseScreenKey(collectionId) }
    // Saveable, so turning the phone keeps the viewer's place in the
    // collection instead of throwing the grid back to the first film. `key`
    // scopes that record to THIS collection (the sibling Actor/KBFolder
    // screens' rule): unkeyed, the state lived in one composition slot and a
    // short collection opened at the previous, longer one's clamped offset.
    val gridState = key(collectionId) { rememberLazyGridState() }
    var returnTarget by remember(collectionId) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    var menuPart by remember { mutableStateOf<TmdbCollectionPart?>(null) }

    LaunchedEffect(collectionId, scopeEpoch) {
        viewModel.load(collectionId)
        returnTarget = BrowseReturnFocus.consume(screenKey)
    }

    // The grid prepends one full-span header before the parts, and
    // scrollToItem counts ITEMS - so an items index without the offset
    // restored the grid one cell early.
    val posterOffset = 1

    LaunchedEffect(returnTarget, parts) {
        val target = returnTarget ?: return@LaunchedEffect
        if (parts.isEmpty()) return@LaunchedEffect
        val index = parts.indexOfFirst { "collection_part:${it.id}" == target.itemId }
            .takeIf { it >= 0 }
            ?: target.position.coerceIn(0, parts.lastIndex)
        runCatching { gridState.scrollToItem(posterOffset + index) }
        returnTarget = null
    }

    fun isWatched(part: TmdbCollectionPart): Boolean {
        val imdbKey = resolvedIds[viewModel.lookupKey(part.id, "movie")]
            ?.let { viewModel.watchedKey(it, "movie") }
        return (imdbKey != null && imdbKey in watchedKeys) ||
            viewModel.watchedKey("tmdb:${part.id}", "movie") in watchedKeys
    }

    fun isPartiallyWatched(part: TmdbCollectionPart): Boolean {
        if (isWatched(part)) return false
        val imdbKey = resolvedIds[viewModel.lookupKey(part.id, "movie")]
            ?.let { viewModel.watchedKey(it, "movie") }
        return (imdbKey != null && imdbKey in partialWatchedKeys) ||
            viewModel.watchedKey("tmdb:${part.id}", "movie") in partialWatchedKeys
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
                    Column {
                        // Top-left of the header, above the card: the card's
                        // first cell is the poster, so an overlaid arrow would
                        // cover it.
                        MobileBackButton(onBack = onBack)
                        CollectionHeaderMobile(
                            name = if (filteredEmpty) {
                                stringResource(R.string.addons_untitled_collection)
                            } else {
                                collection?.name ?: collectionName
                            },
                            collectionId = collectionId,
                            overview = if (filteredEmpty) null else collection?.overview,
                            posterUrl = if (filteredEmpty) null else imageOverridePosterUrl(
                                paths = overridePaths,
                                rawId = collectionId.toString(),
                                fallbackUrl = collection?.posterPath
                                    ?.let { "${TmdbRepository.POSTER_BASE}$it" }
                            ),
                            // The override chain, unchanged, over the
                            // collection's ranked TEXT-FREE backdrop (the
                            // primary key art carries the collection's own
                            // title, which this header already draws), falling
                            // back to TMDB's primary while the ranking is
                            // unresolved or answers nothing.
                            backdropUrl = if (filteredEmpty) null else imageOverrideBackdropUrl(
                                paths = overridePaths,
                                tmdbId = collectionId,
                                screen = ImageOverrides.SCREEN_ALL,
                                fallbackUrl = TmdbRepository.fullResBackdropUrl(
                                    headerBackdropUrl
                                        ?: collection?.backdropPath?.takeIf { it.isNotBlank() }
                                )
                            ),
                            partCount = collection?.parts?.size,
                            totalCount = collectionTotal
                        )
                        // The UNWATCHED chip, under the header: the Library
                        // phone page's own chip, labels and styling to the
                        // letter (spec 2026-11-29, F3).
                        Row(
                            modifier = Modifier.padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TouchChoiceChip(
                                label = if (hideWatched) {
                                    stringResource(R.string.library_watched_hidden)
                                } else {
                                    stringResource(R.string.library_unwatched)
                                },
                                selected = hideWatched,
                                onClick = { viewModel.toggleHideWatched() }
                            )
                            CollectionSort.entries.forEach { option ->
                                TouchChoiceChip(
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
                    }
                }

                when {
                    isLoading && collection == null -> item(
                        key = "loading",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileLoading()
                    }

                    collection == null -> item(
                        key = "error",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileStatus(
                            message = collectionError
                                ?: stringResource(R.string.app_we_couldnt_load_this_collection_right_now),
                            actionLabel = stringResource(R.string.action_try_again),
                            onAction = { viewModel.load(collectionId) }
                        )
                    }

                    // Every film this collection HAS is hidden. The branch
                    // below would otherwise report the collection as listless,
                    // which is a different fact, and would leave the viewer with
                    // no way back (see the TV page's branch).
                    //
                    // The `parts.isEmpty()` half is REQUIRED, not belt and
                    // braces: the raw collection holds parts on every loaded
                    // franchise, so the raw half alone claimed this branch for
                    // the ordinary case too - every phone collection with films
                    // in it read as "Every film in this collection is hidden",
                    // no cell was ever drawn, and UNHIDE ALL did nothing because
                    // nothing was hidden.
                    collectionUnwatched?.parts.orEmpty().isEmpty() &&
                        collectionRaw?.parts?.isNotEmpty() == true -> item(
                        key = "all_hidden",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileStatus(
                            message = stringResource(R.string.app_every_film_in_this_collection_is_hidden),
                            actionLabel = stringResource(R.string.guide_unhide_all),
                            onAction = { HiddenTitles.unhideAll(context) }
                        )
                    }

                    // Every film in the collection is watched, so the chip hid
                    // all of them. Blank here reads as a failed load, and the
                    // chip - up in the header, still drawn - is the way out.
                    hideWatched &&
                        parts.isEmpty() &&
                        collectionUnwatched?.parts.orEmpty().isNotEmpty() -> item(
                        key = "all_watched",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileStatus(
                            message = stringResource(R.string.app_all_watched_tap_unwatched_to_show_watched),
                            actionLabel = stringResource(R.string.library_unwatched),
                            onAction = { viewModel.toggleHideWatched() }
                        )
                    }

                    parts.isEmpty() -> item(
                        key = "empty",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        MobileStatus(
                            if (filteredEmpty) {
                                stringResource(R.string.library_type_empty_movies)
                            } else {
                                stringResource(R.string.app_this_collection_lists_no_movies_yet)
                            }
                        )
                    }

                    else -> itemsIndexed(
                        items = parts,
                        key = { _, part -> "collection_part:${part.id}" },
                        contentType = { _, _ -> "collection-part" }
                    ) { index, part ->
                        // Stable per-cell handlers (perf spec 2026-11-22, item 4
                        // remainder): a collection can be dozens of parts, and
                        // every one of them used to be rebuilt per pass.
                        val currentOnNavigateDetail =
                            rememberUpdatedState(onNavigateDetail)
                        val partClick = remember(part, index) {
                            {
                                BrowseReturnFocus.record(
                                    BrowseReturnTarget(
                                        screenKey = screenKey,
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
                        val partLongClick = remember(part) { { menuPart = part } }
                        CollectionPartTile(
                            // The parts land together but not in one frame -
                            // watched marks resolve against history, so a cell
                            // can arrive late. It fades in where it belongs.
                            modifier = Modifier.then(kbAnimateItem()),
                            sequence = baseParts
                                .indexOfFirst { it.id == part.id }
                                .takeIf { it >= 0 }
                                ?.plus(1)
                                ?: (index + 1),
                            part = part,
                            isWatched = isWatched(part),
                            isPartiallyWatched = isPartiallyWatched(part),
                            onClick = partClick,
                            onLongClick = partLongClick,
                            onMarkWatched = { viewModel.markAsWatched(part.id) },
                            onMarkUnwatched = { viewModel.markUnwatched(part.id) }
                        )
                    }
                }
            }

            menuPart?.let { part ->
                val watched = isWatched(part)
                val partial = isPartiallyWatched(part)
                val watchedActions = if (partial) {
                    listOf(
                        PosterContextAction(
                            label = stringResource(R.string.detail_mark_as_watched),
                            description = stringResource(R.string.app_show_this_movie_as_watched)
                        ) {
                            menuPart = null
                            viewModel.markAsWatched(part.id)
                        },
                        PosterContextAction(
                            label = stringResource(R.string.detail_mark_as_unwatched),
                            description = stringResource(R.string.app_clear_watched_status_on_this_device_and)
                        ) {
                            menuPart = null
                            viewModel.markUnwatched(part.id)
                        }
                    )
                } else {
                    listOf(
                        PosterContextAction(
                            label = if (watched) stringResource(R.string.detail_mark_as_unwatched) else stringResource(R.string.detail_mark_as_watched),
                            description = if (watched) {
                                stringResource(R.string.app_clear_watched_status_on_this_device_and)
                            } else {
                                stringResource(R.string.app_show_this_movie_as_watched)
                            }
                        ) {
                            menuPart = null
                            if (watched) {
                                viewModel.markUnwatched(part.id)
                            } else {
                                viewModel.markAsWatched(part.id)
                            }
                        }
                    )
                }
                PosterContextMenu(
                    title = part.title ?: part.name ?: "",
                    subtitle = part.releaseDate?.take(4),
                    libraryTarget = LibraryAddTarget(
                        mediaType = "movie",
                        imdbId = resolvedIds[viewModel.lookupKey(part.id, "movie")],
                        tmdbId = part.id,
                        title = part.title ?: part.name ?: stringResource(R.string.media_untitled),
                        year = part.releaseDate?.take(4)?.toIntOrNull(),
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
                            resolvedIds[viewModel.lookupKey(part.id, "movie")]
                        ),
                        year = part.releaseDate?.take(4)?.toIntOrNull()
                    ),
                    actions = listOf(
                        PosterContextAction(
                            menuId = PosterMenuActionId.GO_TO_DETAILS,
                            label = stringResource(R.string.action_go_to_details),
                            description = stringResource(R.string.app_open_this_movies_detail_page)
                        ) {
                            menuPart = null
                            // Raise the record a card press would - this opens
                            // the same Detail page.
                            BrowseReturnFocus.record(
                                BrowseReturnTarget(
                                    screenKey = screenKey,
                                    itemId = "collection_part:${part.id}",
                                    position = parts.indexOfFirst { it.id == part.id }
                                        .takeIf { it >= 0 } ?: 0
                                )
                            )
                            onNavigateDetail("movie", part.id.toString())
                        },
                        // A part is always a movie, and the IMDb id is the one
                        // this screen already resolved for the poster's badge.
                        trailerMenuAction(
                            context = context,
                            tmdbId = part.id,
                            type = "movie",
                            imdbId = resolvedIds[viewModel.lookupKey(part.id, "movie")],
                            titleName = part.title ?: part.name,
                            onDismissFirst = { menuPart = null }
                        )
                    ) + watchedActions,
                    onDismiss = { menuPart = null }
                )
            }
        }
    }
}

/** The franchise header: still behind the poster, name (or the collection's
 * wordmark), count and overview. */
@Composable
private fun CollectionHeaderMobile(
    name: String,
    collectionId: Int,
    overview: String?,
    posterUrl: String?,
    backdropUrl: String?,
    partCount: Int?,
    totalCount: Int? = null
) {
    // The same split the TV header makes (spec 2026-11-23, F2): ONE resolution,
    // its still on the thumbnail and its clearlogo as the title, so the phone
    // header never draws a logo twice and never fetches twice. Always on, for
    // the reason the TV header gives - a title treatment is not a card shape.
    val art = rememberGlobalLandscapeArt(
        enabled = true,
        addonId = collectionId.toString(),
        addonType = ART_TYPE_COLLECTION
    )
    val titleLogoUrl = art.second
    var logoUnusable by remember(titleLogoUrl) { mutableStateOf(false) }
    val drawLogo = !titleLogoUrl.isNullOrBlank() && !logoUnusable
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KBShapeCard)
            .background(KBSurface, KBShapeCard)
    ) {
        if (!backdropUrl.isNullOrBlank()) {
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
                                KBVoid.copy(alpha = 0.92f),
                                KBVoid.copy(alpha = 0.62f)
                            )
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // The same tile the TV header draws (spec 2026-11-23): a
            // collection header is a collection tile, so the art is the one
            // ranked text-free backdrop resolved above, the id/type keep the
            // collection's own rules, and it draws no name over the art.
            // Portrait keeps the poster and the exact size it had.
            GlobalPosterCard(
                posterUrl = posterUrl,
                contentDescription = name,
                isWatched = false,
                // Decoration, as on TV: the header poster's click was a no-op
                // there and is not a tap target here either.
                onClick = {},
                posterWidth = 92.dp,
                posterHeight = 138.dp,
                artId = collectionId.toString(),
                artType = ART_TYPE_COLLECTION,
                // The pair resolved above, logo half cleared: the wordmark is
                // the title, not the thumbnail's corner.
                resolvedArt = art.first to null
            )

            Column(modifier = Modifier.padding(start = 14.dp).weight(1f)) {
                if (drawLogo && titleLogoUrl != null) {
                    // The clearlogo as the title, at the phone Detail header's
                    // own title-logo size (200x38dp there; the column here is
                    // narrower than 200 on a small phone, so it fits the width
                    // it has). BrandMarkImage, the component that header draws
                    // its title with: it whitens a black wordmark the dark
                    // panel would swallow, trims the file's transparent
                    // padding, and reports a mark it cannot draw so the name
                    // text comes back below instead of a blank title.
                    BrandMarkImage(
                        url = titleLogoUrl,
                        contentDescription = name,
                        onUnusable = { logoUnusable = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                    )
                } else {
                    Text(
                        text = name,
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineSmall,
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
                    Text(
                        text = text,
                        color = KBAccent,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                overview
                    ?.takeIf { it.isNotBlank() }
                    ?.let { text ->
                        Text(
                            text = text,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
            }
        }
    }
}

/** One film: poster with the shared watch badges, plus title/year/rating. */
@Composable
private fun CollectionPartTile(
    part: TmdbCollectionPart,
    isWatched: Boolean,
    isPartiallyWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    sequence: Int? = null,
    onMarkWatched: (() -> Unit)? = null,
    onMarkUnwatched: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
            title = part.title ?: part.name
                ?: stringResource(R.string.collection_movie_fallback),
            tmdbId = part.id,
            mediaType = "movie",
            year = null,
            posterUrl = part.posterPath?.let { "${TmdbRepository.POSTER_BASE}$it" },
            watched = isWatched,
            partiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onMarkWatched = onMarkWatched,
            onMarkUnwatched = onMarkUnwatched
        )
        // A collection PART is a real title (always a movie), so it follows the
        // global landscape switch like every other title tile.
        Box {
            TouchGlobalPosterTile(
                posterUrl = part.posterPath?.let { "${TmdbRepository.POSTER_BASE}$it" },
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
                artId = part.id.toString(),
                artType = "movie",
                modifier = Modifier.fillMaxWidth()
            )
            if (sequence != null) {
                Text(
                    text = stringResource(
                        R.string.detail_hash_name,
                        sequence.toString()
                    ),
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .kbPillPanel(KBShapePill)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        // Shared caption block: a collection's parts are titles, so the
        // poster-caption toggles apply to them like to any other tile.
        TouchPosterCaptions(
            title = part.title ?: part.name ?: stringResource(R.string.media_untitled),
            year = part.releaseDate?.take(4),
            rating = part.voteAverage
        )
    }
}

