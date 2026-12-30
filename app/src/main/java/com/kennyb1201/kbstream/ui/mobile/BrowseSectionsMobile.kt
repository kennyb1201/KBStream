package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.tmdb.StudioItem
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.data.tmdb.TmdbGenre
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.browseTitleIsWatched
import com.kennyb1201.kbstream.ui.browse.revealBrowseReturnRail
import com.kennyb1201.kbstream.ui.browse.withoutWatched
import com.kennyb1201.kbstream.ui.components.InfiniteScrollEffect
import com.kennyb1201.kbstream.ui.components.InfiniteScrollGridEffect
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.localizedRailTitle
import com.kennyb1201.kbstream.ui.components.kbHeading
import com.kennyb1201.kbstream.ui.components.posterCardLabel
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.imageOverridePosterUrl
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.touch.GenreChipRow
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterCard
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.studio.BrandLogo
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * The sectioned browse pages (a genre, a keyword, a studio/network/service and a
 * decade), for a finger.
 *
 * All four TV pages are the same page with a different header: rails stream in
 * one at a time, each rail is a horizontal row of posters with its own paging
 * state, a long press raises the poster menu, and every card press records the
 * place its Detail page returns to. Reproducing that five times would give the
 * app five touch layouts to drift apart, so the layout lives here once and the
 * three screens hand it their own ViewModel's flows (Collection is the fourth
 * page of the family and is ported next to this file, because it is one rail
 * with a fixed header rather than a page of rails).
 *
 * The shape is the TV's: a header, then one titled band per rail, and the band
 * itself scrolls sideways. It was a single vertical grid first, and that is the
 * shape this file had to leave: a grid lays a rail's cards out as ROWS, so the
 * next rail - and the next genre, the next studio - sat below a screenful of
 * this one's posters, and reaching it meant scrolling past cards already read.
 * A band is one thumb-swipe away from the rail under it, which is how the
 * television page reads.
 *
 * The poster tile, the watched/partial badges, the caption block, the
 * hidden-title filter, the context sheet and the return record are all the
 * shared ones.
 *
 * Paging is scroll-driven on touch too: every rail's own row and the expanded
 * grid carry the same infinite-scroll sentinel as TV, so the next page loads as
 * the end comes into view. A failed page keeps an explicit retry tail.
 *
 * There is deliberately no focus plumbing: the TV's return record carried a
 * rail key and a card key so a D-pad could be put back on the exact poster. On
 * touch the same record puts the page back the way the viewer left it - the
 * outer list on the rail, then that rail on the card (see the LaunchedEffect
 * below), which is the phone equivalent of putting it back under the thumb.
 */

/** One rail's paging state, as the shared page needs it. */
internal data class RailPaging(
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadFailed: Boolean = false,
    val pagingKey: Int = 2
) {
    val tailVisible: Boolean get() = loadFailed
}

/** Everything a guided browse header needs, independent of which sheet it is. */
internal data class SectionsHeader(
    val eyebrow: String?,
    val title: String,
    val subtitle: String? = null,
    val meta: String? = null,
    val description: String? = null,
    val logoUrls: List<String> = emptyList()
)

/**
 * Where a header fan's posters are DRAWN, and how wide that fan really is.
 *
 * `Modifier.offset` moves where a child is drawn; it does not change how much
 * room the parent MEASURES for it. Five posters totalling 246dp that visually
 * overlap into 206dp therefore claimed 246dp of the header row, and the title
 * column beside them (`weight(1f)`) lost 40dp it was never meant to give up -
 * the phone's "hallowee / n" mid-word break on a long keyword.
 *
 * Pure arithmetic on dp values, no Compose types: the shape is the contract,
 * so it is unit tested without a device.
 */
internal data class PosterFanGeometry(
    /** The drawn x of each poster, in dp, in draw order. */
    val offsets: List<Float>,
    /** How wide the fan LOOKS: the last offset plus the last poster's width. */
    val width: Float
)

/**
 * The fan's drawn offsets and visual width, for posters [widths] wide where
 * each overlaps the one before it by [overlap].
 *
 * Poster 0 sits at 0; poster i sits [overlap] short of the previous poster's
 * right edge. The fan's width is every poster except the last minus the
 * overlap, plus the last poster at full width. An empty list draws nothing.
 */
internal fun posterFanGeometry(
    widths: List<Float>,
    overlap: Float = 10f
): PosterFanGeometry {
    if (widths.isEmpty()) return PosterFanGeometry(emptyList(), 0f)
    val offsets = ArrayList<Float>(widths.size)
    var x = 0f
    widths.forEach { width ->
        offsets += x
        x += width - overlap
    }
    var width = 0f
    widths.dropLast(1).forEach { width += it - overlap }
    width += widths.last()
    return PosterFanGeometry(offsets = offsets, width = width)
}

/** The media type the app compares watched state under. */
internal fun sectionsMediaType(mediaType: String?): String =
    when (mediaType?.trim()?.lowercase()) {
        "tv", "series" -> "series"
        else -> "movie"
    }

/** The key a rail card is identified by, the same one the TV rails use. */
internal fun cardKey(item: StudioItem): String = "${item.mediaType}:${item.item.id}"

@Composable
internal fun SectionsBrowseMobile(
    header: SectionsHeader,
    // The page's way back, drawn as the shared top-left arrow. Same callback the
    // host's system back runs (see AppRoot's BackHandler), so the browse return
    // record below behaves identically for the arrow and the gesture.
    onBack: () -> Unit,
    sectionsRaw: List<StudioSection>,
    isLoading: Boolean,
    error: String?,
    screenKey: String,
    emptyText: String,
    resolvedIds: Map<String, String>,
    watchedKeys: Set<String>,
    partialWatchedKeys: Set<String>,
    lookupKey: (Int, String) -> String,
    watchedKey: (String, String) -> String,
    // The UNWATCHED chip (spec 2026-11-29, F2/F3): the page's toggle state and
    // the press. Null means the page has no chip, so the three guided pages
    // that opt in are the only ones that draw one.
    hideWatched: Boolean = false,
    onToggleHideWatched: (() -> Unit)? = null,
    filterBar: (@Composable () -> Unit)? = null,
    genres: List<TmdbGenre> = emptyList(),
    selectedGenreId: Int? = null,
    onSelectGenre: (Int?) -> Unit = {},
    paging: (String) -> RailPaging = { RailPaging() },
    onLoadMore: (String) -> Unit = {},
    onRetry: () -> Unit,
    onOpenItem: (StudioItem) -> Unit,
    onToggleWatched: (StudioItem, Boolean) -> Unit,
    /** True when some rails failed while others painted (F3). */
    partialFailure: Boolean = false
) {
    // A hidden title drops out of every rail, exactly as on TV - including a
    // rail that then has nothing left in it.
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    // Read for the all-hidden branch below, whose only way out of the state it
    // describes is unhiding every title.
    val context = LocalContext.current
    //
    // The UNWATCHED chip is a SECOND pass over that result, not a second
    // condition inside it, because F5 has to know WHICH filter emptied the
    // page: a page whose every title is watched is not a page whose every title
    // is hidden, and only one of the two has UNHIDE ALL as its way out.
    val sectionsUnwatched = remember(sectionsRaw, resolvedIds, hiddenTitleKeys) {
        sectionsRaw.mapNotNull { section ->
            val visible = section.items.filterNot { railItem ->
                val mediaType = sectionsMediaType(railItem.mediaType)
                HiddenTitles.hides(
                    hiddenTitleKeys,
                    mediaType,
                    railItem.item.title ?: railItem.item.name,
                    railItem.item.releaseDate?.take(4)?.toIntOrNull()
                        ?: railItem.item.firstAirDate?.take(4)?.toIntOrNull(),
                    railItem.item.id.toString(),
                    resolvedIds[lookupKey(railItem.item.id, mediaType)]
                )
            }
            section.takeIf { visible.isNotEmpty() }?.copy(items = visible)
        }
    }
    // The chip's pass: the badge's own two-flavor watched test, over the copy
    // above, so a tile with no resolved IMDb id is still judged under its
    // `tmdb:<n>` key and the filter never waits on the resolution cap (see
    // [withoutWatched]).
    val sections = remember(sectionsUnwatched, resolvedIds, watchedKeys, hideWatched) {
        sectionsUnwatched.withoutWatched(hideWatched) { railItem ->
            val mediaType = sectionsMediaType(railItem.mediaType)
            browseTitleIsWatched(
                tmdbId = railItem.item.id,
                mediaType = mediaType,
                imdbId = resolvedIds[lookupKey(railItem.item.id, mediaType)],
                watchedKeys = watchedKeys
            )
        }
    }

    val overridePaths = rememberImageOverridePaths()
    val fanUrls = remember(sections, overridePaths) {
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

    // The page is a vertical list of rails, so it owns two levels of scroll
    // state: the outer one that brings a RAIL back on screen, and one per rail
    // for the card inside it.
    //
    // The per-rail states live HERE, keyed by the rail title, rather than in
    // each rail's own `remember`: a band that scrolls out of view is disposed
    // with its state, so the map is what keeps a rail's sideways offset (and
    // what lets the return hand-back address a row that has not composed yet).
    val listState = key(screenKey, selectedGenreId) { rememberLazyListState() }
    val railTitles = remember(sections) { sections.map { it.title } }
    // Each rail's sideways offset is saved as (index, offset) and rebuilt into
    // the same LazyListState, so turning the phone keeps every band where the
    // viewer left it. The map itself still has to live here: a band that scrolls
    // out of view is disposed with its own state, and the return hand-back
    // addresses rows that have not composed yet. Keyed by page and genre so a
    // streamed rail arrival never resets the rows already on screen, while a
    // different page/genre starts from its own top.
    val rowStates: MutableMap<String, LazyListState> = rememberSaveable(
        screenKey,
        selectedGenreId,
        saver = mapSaver(
            save = { states ->
                states.mapValues { (_, state) ->
                    listOf(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                }
            },
            restore = { saved ->
                mutableStateMapOf<String, LazyListState>().apply {
                    saved.forEach { (key, value) ->
                        val position = value as? List<*>
                        put(
                            key,
                            LazyListState(
                                firstVisibleItemIndex = (position?.getOrNull(0) as? Int) ?: 0,
                                firstVisibleItemScrollOffset = (position?.getOrNull(1) as? Int) ?: 0
                            )
                        )
                    }
                }
            }
        )
    ) {
        mutableStateMapOf<String, LazyListState>()
    }
    LaunchedEffect(railTitles) {
        railTitles.forEach { title ->
            if (!rowStates.containsKey(title)) {
                rowStates[title] = LazyListState()
            }
        }
    }
    var returnTarget by remember(screenKey, selectedGenreId) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    var menu by remember { mutableStateOf<Pair<StudioItem, BrowseReturnTarget>?>(null) }
    var expandedRailTitle by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(screenKey) {
        returnTarget = BrowseReturnFocus.consume(screenKey)
    }

    // Puts the page back where the Detail page was opened from, in the two steps
    // the shape needs: the outer list onto the rail the card sits in, then that
    // rail onto the card. `revealBrowseReturnRail` is the shared TV walk (hint,
    // then a step each way, because hidden titles and a paging load move rails
    // while the viewer is away).
    //
    // The rails land after the page composes, so the record is held until the
    // rail exists. Revealing it puts the band on screen (and composes it); the
    // row then scrolls to the card whether or not it has composed yet, because
    // a [LazyListState] takes an offset before its list exists.
    LaunchedEffect(returnTarget, sections) {
        val target = returnTarget ?: return@LaunchedEffect
        val railKey = target.railKey
        if (railKey == null) {
            runCatching { listState.scrollToItem(target.railIndex.coerceAtLeast(0)) }
        } else if (listState.revealBrowseReturnRail(railKey, target.railIndex)) {
            if (!rowStates.containsKey(railKey)) rowStates[railKey] = LazyListState()
            runCatching { rowStates[railKey]?.scrollToItem(target.position) }
        } else {
            return@LaunchedEffect
        }
        returnTarget = null
    }

    fun record(sectionTitle: String, railIndex: Int, position: Int, item: StudioItem): BrowseReturnTarget =
        BrowseReturnTarget(
            screenKey = screenKey,
            itemId = cardKey(item),
            position = position,
            railKey = sectionTitle,
            railIndex = railIndex
        )

    // Landscape cards are wider than posters, so a rail's tile - and the caption
    // under it - widen with the card. Both come from the viewer's Poster Size:
    // the phone used to pin 112dp here, so Settings' size switch reached the
    // television and nothing else.
    val landscape = rememberGlobalLandscape()
    val posterSize = rememberTouchPosterSize()
    val tileWidth = if (landscape) landscapeTileWidth(posterSize.width) else posterSize.width
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
    ) {
        if (expandedRailTitle == null) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "header", contentType = "header") {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    // Top-left of the header, on its own line: the card below
                    // starts with the title and the poster fan, so an overlaid
                    // arrow would sit on the art.
                    MobileBackButton(onBack = onBack)
                    BrowseHeaderPanel(header = header, fanUrls = fanUrls)
                    if (onToggleHideWatched != null) {
                        // The UNWATCHED chip, under the header panel: the
                        // Library phone page's own chip, labels and styling to
                        // the letter (spec 2026-11-29, F3).
                        Row(modifier = Modifier.padding(top = 10.dp)) {
                            TouchChoiceChip(
                                label = if (hideWatched) {
                                    stringResource(R.string.library_watched_hidden)
                                } else {
                                    stringResource(R.string.library_unwatched)
                                },
                                selected = hideWatched,
                                onClick = onToggleHideWatched
                            )
                        }
                    }
                    filterBar?.invoke()
                }
            }

            if (genres.isNotEmpty()) {
                item(key = "genres", contentType = "genres") {
                    GenreChipRow(
                        genres = genres,
                        selectedGenreId = selectedGenreId,
                        onSelect = onSelectGenre,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )
                }
            }

            if (partialFailure) {
                item(key = "partial_failure", contentType = "status") {
                    Text(
                        text = stringResource(R.string.search_partial_results),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            when {
                isLoading && sections.isEmpty() -> {
                    item(key = "loading", contentType = "status") {
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            BrowseStatus(message = stringResource(R.string.library_loading))
                        }
                    }
                }

                // A failed load says so instead of reading as an empty page -
                // the TV pages fixed this and the phone must not regress it.
                error != null && sections.isEmpty() -> {
                    item(key = "error", contentType = "status") {
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            BrowseStatus(
                                message = stringResource(R.string.error_with_detail, error),
                                action = stringResource(R.string.action_try_again),
                                onAction = onRetry
                            )
                        }
                    }
                }

                // Every title this page found is hidden, so there is nothing to
                // draw - but the branch below would report the page as having
                // no titles, which is a different fact, and it would leave the
                // phone with no way back from here (see the TV pages' branch).
                //
                // The `sections.isEmpty()` half is REQUIRED, not belt and
                // braces: the raw list is non-empty on every populated page, so
                // the raw half alone claimed this branch for the ordinary case
                // too - every phone genre / studio / decade page with titles on
                // it read as "Every title here is hidden", no rail was ever
                // drawn, and UNHIDE ALL did nothing because nothing was hidden.
                                sectionsUnwatched.isEmpty() && sectionsRaw.any { it.items.isNotEmpty() } -> {

                    item(key = "all_hidden", contentType = "status") {
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            BrowseStatus(
                                message = stringResource(R.string.app_every_title_here_is_hidden),
                                action = stringResource(R.string.guide_unhide_all),
                                onAction = { HiddenTitles.unhideAll(context) }
                            )
                        }
                    }
                }

                // Every title on the page is watched, so the chip hid all of
                // them. Blank here reads as a failed load, and the chip - up in
                // the header, still drawn - is the way out.
                hideWatched && sections.isEmpty() && sectionsUnwatched.isNotEmpty() -> {
                    item(key = "all_watched", contentType = "status") {
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            BrowseStatus(
                                message = stringResource(R.string.app_all_watched_tap_unwatched_to_show_watched),
                                action = stringResource(R.string.library_unwatched),
                                onAction = { onToggleHideWatched?.invoke() }
                            )
                        }
                    }
                }

                sections.isEmpty() -> {
                    item(key = "empty", contentType = "status") {
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            BrowseStatus(message = emptyText)
                        }
                    }
                }

                // One band per rail, the rail's own title above it, and the
                // band scrolls sideways. The item KEY is the rail's title,
                // because that is what the return record carries
                // (`BrowseReturnTarget.railKey`) and what
                // [revealBrowseReturnRail] looks for.
                else -> itemsIndexed(
                    items = sections,
                    key = { _, section -> section.title },
                    contentType = { _, _ -> "rail" }
                ) { railIndex, section ->
                    // Every rail in `sections` has a state; the fallback is only
                    // so a band cannot crash on the frame its title arrives.
                    val rowState = rowStates[section.title] ?: LazyListState()
                    val pagingState = paging(section.title)

                    Column {
                        BrowseRailTitle(
                            title = localizedRailTitle(section.title),
                            loadingMore = pagingState.isLoadingMore
                        )

                        LazyRow(
                            state = rowState,
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(
                                items = section.items,
                                key = { _, railItem -> cardKey(railItem) }
                            ) { position, railItem ->
                                val mediaType = sectionsMediaType(railItem.mediaType)
                                val imdbId =
                                    resolvedIds[lookupKey(railItem.item.id, mediaType)]
                                val tmdbKeyId = "tmdb:${railItem.item.id}"
                                val watched =
                                    imdbId?.let {
                                        watchedKey(it, mediaType) in watchedKeys
                                    } == true ||
                                        watchedKey(tmdbKeyId, mediaType) in watchedKeys
                                // The checkmark wins over the eye, tested here
                                // rather than trusted from the view model's
                                // subtraction.
                                val partial =
                                    !watched && (
                                        imdbId?.let {
                                            watchedKey(it, mediaType) in partialWatchedKeys
                                        } == true ||
                                            watchedKey(tmdbKeyId, mediaType) in
                                            partialWatchedKeys
                                        )

                                // Stable per-card handlers (perf spec
                                // 2026-11-22, item 4 remainder): a browse rail
                                // used to rebuild both closures per tile per
                                // pass, and the open is read at press time.
                                val currentOnOpenItem =
                                    rememberUpdatedState(onOpenItem)
                                val tileClick = remember(
                                    railItem,
                                    railIndex,
                                    position,
                                    section.title
                                ) {
                                    {
                                        BrowseReturnFocus.record(
                                            record(
                                                section.title,
                                                railIndex,
                                                position,
                                                railItem
                                            )
                                        )
                                        currentOnOpenItem.value(railItem)
                                    }
                                }
                                val tileLongClick = remember(
                                    railItem,
                                    railIndex,
                                    position,
                                    section.title
                                ) {
                                    {
                                        menu = railItem to record(
                                            section.title,
                                            railIndex,
                                            position,
                                            railItem
                                        )
                                    }
                                }
                                BrowseTile(
                                    item = railItem,
                                    width = tileWidth,
                                    posterSize = posterSize,
                                    isWatched = watched,
                                    isPartiallyWatched = partial,
                                    onClick = tileClick,
                                    onLongClick = tileLongClick,
                                    onMarkWatched = { onToggleWatched(railItem, false) },
                                    onMarkUnwatched = { onToggleWatched(railItem, true) }
                                )
                            }

                            // A failed page is the only tail: scroll drives the
                            // next page, and a retry stays an explicit press.
                            if (pagingState.loadFailed) {
                                item(key = "retry:${section.title}") {
                                    Box(
                                        modifier = Modifier
                                            .width(tileWidth)
                                            .height(if (landscape) 96.dp else 120.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        KBButton(
                                            label = stringResource(R.string.home_couldnt_load_more_tap_to_retry),
                                            enabled = !pagingState.isLoadingMore,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            onLoadMore(section.title)
                                        }
                                    }
                                }
                            }
                        }
                        InfiniteScrollEffect(
                            listState = rowState,
                            itemCount = section.items.size,
                            hasMore = pagingState.hasMore && !pagingState.loadFailed,
                            isLoadingMore = pagingState.isLoadingMore,
                            pagingKey = pagingState.pagingKey,
                            onLoadMore = { onLoadMore(section.title) }
                        )
                    }
                }
            }
        }
        }

        // Full-screen grid for one rail, opened from the long-press menu.
        sections.firstOrNull { it.title == expandedRailTitle }?.let { section ->
            val railIndex = sections.indexOf(section)
            val pagingState = paging(section.title)
            val gridState = rememberLazyGridState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KBVoid)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = localizedRailTitle(section.title).uppercase(),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .kbHeading()
                    )
                    KBButton(
                        label = stringResource(R.string.action_close),
                        onClick = { expandedRailTitle = null }
                    )
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = tileWidth + 8.dp),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 16.dp,
                        bottom = 28.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    gridItemsIndexed(
                        items = section.items,
                        key = { _, railItem -> cardKey(railItem) }
                    ) { position, railItem ->
                        val mediaType = sectionsMediaType(railItem.mediaType)
                        val imdbId = resolvedIds[lookupKey(railItem.item.id, mediaType)]
                        val tmdbKeyId = "tmdb:${railItem.item.id}"
                        val watched =
                            imdbId?.let {
                                watchedKey(it, mediaType) in watchedKeys
                            } == true ||
                                watchedKey(tmdbKeyId, mediaType) in watchedKeys
                        val partial = !watched && (
                            imdbId?.let {
                                watchedKey(it, mediaType) in partialWatchedKeys
                            } == true ||
                                watchedKey(tmdbKeyId, mediaType) in partialWatchedKeys
                            )
                        BrowseTile(
                            item = railItem,
                            width = tileWidth,
                            posterSize = posterSize,
                            isWatched = watched,
                            isPartiallyWatched = partial,
                            onClick = {
                                BrowseReturnFocus.record(
                                    record(
                                        section.title,
                                        railIndex,
                                        position,
                                        railItem
                                    )
                                )
                                expandedRailTitle = null
                                onOpenItem(railItem)
                            },
                            onLongClick = {
                                menu = railItem to record(
                                    section.title,
                                    railIndex,
                                    position,
                                    railItem
                                )
                            },
                            onMarkWatched = { onToggleWatched(railItem, false) },
                            onMarkUnwatched = { onToggleWatched(railItem, true) }
                        )
                    }

                    if (pagingState.loadFailed) {
                        item(
                            key = "retry:${section.title}",
                            span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                        ) {
                            KBButton(
                                label = stringResource(R.string.home_couldnt_load_more_tap_to_retry),
                                enabled = !pagingState.isLoadingMore,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                onLoadMore(section.title)
                            }
                        }
                    }
                }
                InfiniteScrollGridEffect(
                    gridState = gridState,
                    itemCount = section.items.size,
                    hasMore = pagingState.hasMore && !pagingState.loadFailed,
                    isLoadingMore = pagingState.isLoadingMore,
                    pagingKey = pagingState.pagingKey,
                    onLoadMore = { onLoadMore(section.title) }
                )
            }
        }

        // The row menu: the same sheet the rest of the app uses, with the same
        // library, hide, details and watched rows the TV rail menu holds.
        menu?.let { (selected, target) ->
            val mediaType = sectionsMediaType(selected.mediaType)
            val imdbId = resolvedIds[lookupKey(selected.item.id, mediaType)]
            val tmdbKeyId = "tmdb:${selected.item.id}"
            val isWatched =
                imdbId?.let { watchedKey(it, mediaType) in watchedKeys } == true ||
                    watchedKey(tmdbKeyId, mediaType) in watchedKeys
            val isPartiallyWatched = !isWatched && (
                imdbId?.let { watchedKey(it, mediaType) in partialWatchedKeys } == true ||
                    watchedKey(tmdbKeyId, mediaType) in partialWatchedKeys
                )
            val watchedActions = if (isPartiallyWatched) {
                listOf(
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = false,
                            mediaType = selected.mediaType
                        ),
                        description = watchedMenuDescription(
                            isWatched = false,
                            mediaType = selected.mediaType
                        )
                    ) {
                        menu = null
                        onToggleWatched(selected, false)
                    },
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = true,
                            mediaType = selected.mediaType
                        ),
                        description = watchedMenuDescription(
                            isWatched = true,
                            mediaType = selected.mediaType
                        )
                    ) {
                        menu = null
                        onToggleWatched(selected, true)
                    }
                )
            } else {
                listOf(
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = isWatched,
                            mediaType = selected.mediaType
                        ),
                        description = watchedMenuDescription(
                            isWatched = isWatched,
                            mediaType = selected.mediaType
                        )
                    ) {
                        menu = null
                        onToggleWatched(selected, isWatched)
                    }
                )
            }

            val selectedYear = (selected.item.releaseDate ?: selected.item.firstAirDate)
                ?.take(4)
            val selectedTypeLabel = stringResource(
                if (mediaType == "series") R.string.media_type_series
                else R.string.media_type_movie
            )
            val openInGridAction =
                if (expandedRailTitle == null) {
                    target.railKey?.let { railKey ->
                        PosterContextAction(
                            menuId = PosterMenuActionId.OPEN_IN_GRID,
                            label = stringResource(R.string.library_open_in_grid),
                            description = stringResource(R.string.library_browse_this_whole_list_as_a_poster)
                        ) {
                            menu = null
                            expandedRailTitle = railKey
                        }
                    }
                } else {
                    null
                }
            PosterContextMenu(
                title = selected.item.title ?: selected.item.name ?: "",
                subtitle = selectedYear?.let { year -> "$year · $selectedTypeLabel" },
                libraryTarget = LibraryAddTarget(
                    mediaType = mediaType,
                    imdbId = imdbId,
                    tmdbId = selected.item.id,
                    title = selected.item.title ?: selected.item.name
                        ?: stringResource(R.string.media_untitled),
                    year = (selected.item.releaseDate ?: selected.item.firstAirDate)
                        ?.take(4)?.toIntOrNull(),
                    posterUrl = selected.item.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { TmdbRepository.POSTER_BASE + it }
                ),
                hideTarget = hideTarget(
                    selected.item.title ?: selected.item.name ?: "",
                    selected.mediaType,
                    selected.item.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "${TmdbRepository.POSTER_BASE}$it" },
                    listOf(selected.item.id.toString(), imdbId),
                    year = (selected.item.releaseDate ?: selected.item.firstAirDate)
                        ?.take(4)?.toIntOrNull()
                ),
                actions = listOfNotNull(
                    openInGridAction,
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.action_open_detail_page)
                    ) {
                        menu = null
                        expandedRailTitle = null
                        // The menu opens the same Detail page the card does,
                        // so it raises the same return record.
                        BrowseReturnFocus.record(target)
                        onOpenItem(selected)
                    },
                    // tmdbId is the card's own id; imdbId is whatever the
                    // screen's resolution pass landed, and the launcher derives
                    // it from tmdbId + type when it has not.
                    trailerMenuAction(
                        context = context,
                        tmdbId = selected.item.id,
                        type = mediaType,
                        imdbId = imdbId,
                        titleName = selected.item.title ?: selected.item.name,
                        onDismissFirst = { menu = null }
                    )
                ) + watchedActions,
                onDismiss = { menu = null }
            )
        }
    }
}

/** The page header: eyebrow, title, the brand mark or poster fan, and the facts. */
@Composable
private fun BrowseHeaderPanel(
    header: SectionsHeader,
    fanUrls: List<String>
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KBShapeCard)
            .background(KBSurface)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            header.eyebrow?.takeIf { it.isNotBlank() }?.let { eyebrow ->
                Text(
                    text = eyebrow.uppercase(),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = header.title,
                color = KBTextHi,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
            header.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                Text(
                    text = subtitle,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            header.meta?.takeIf { it.isNotBlank() }?.let { meta ->
                Text(
                    text = meta,
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            header.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    text = description,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        when {
            header.logoUrls.isNotEmpty() -> BrandLogo(
                urls = header.logoUrls,
                name = header.title,
                modifier = Modifier
                    .width(132.dp)
                    .height(60.dp)
                    .padding(start = 12.dp)
            )

            fanUrls.isNotEmpty() -> {
                // A small fan, the touch reading of the TV header: the top
                // titles' own posters, overlapped and tilted, with the middle
                // one forward.
                val rotations = listOf(-9f, -4f, 0f, 4f, 9f)
                val widths = listOf(44.dp, 50.dp, 58.dp, 50.dp, 44.dp)
                val heights = listOf(66.dp, 75.dp, 87.dp, 75.dp, 66.dp)
                val posters = fanUrls.take(widths.size)
                // A Box, not a Row: the overlap is a DRAWN offset, so a Row
                // would measure all five posters end to end and hand the
                // title beside them 40dp less than the fan actually covers.
                val geometry = posterFanGeometry(
                    widths = posters.indices.map { widths[it].value }
                )
                Box(
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .width(geometry.width.dp)
                        .height(posters.indices.maxOf { heights[it] })
                ) {
                    posters.forEachIndexed { index, url ->
                        AsyncImage(
                            model = url,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = geometry.offsets[index].dp)
                                .rotate(rotations[index])
                                .clip(KBShapeCard)
                                .width(widths[index])
                                .height(heights[index])
                        )
                    }
                }
            }
        }
    }
}

/**
 * One rail's heading: its title, and the append state while a page is in
 * flight - the phone's stand-in for the TV pendant that hangs off the rail.
 */
@Composable
private fun BrowseRailTitle(title: String, loadingMore: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title.uppercase(),
            color = KBTextLo,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .kbHeading()
        )
        if (loadingMore) {
            Text(
                text = stringResource(R.string.guide_loading),
                color = KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/**
 * One poster in a rail: the shared touch card at [width], with the shared
 * caption block under it (title/year/rating, each gated by its Settings toggle).
 */
@Composable
private fun BrowseTile(
    item: StudioItem,
    width: Dp,
    posterSize: TouchPosterSize,
    isWatched: Boolean,
    isPartiallyWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMarkWatched: (() -> Unit)? = null,
    onMarkUnwatched: (() -> Unit)? = null
) {
    val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
        title = item.item.title ?: item.item.name ?: "",
        tmdbId = item.item.id,
        mediaType = item.mediaType,
        year = (item.item.releaseDate ?: item.item.firstAirDate)?.take(4)?.toIntOrNull(),
        posterUrl = item.item.posterPath?.let { "${TmdbRepository.POSTER_BASE}$it" },
        watched = isWatched,
        partiallyWatched = isPartiallyWatched,
        onClick = onClick,
        onMarkWatched = onMarkWatched,
        onMarkUnwatched = onMarkUnwatched
    )
    Column(
        modifier = Modifier.width(width),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TouchGlobalPosterCard(
            posterUrl = item.item.posterPath
                ?.let { "${TmdbRepository.POSTER_BASE}$it" },
            backdropUrl = item.item.backdropPath
                ?.let { "${TmdbRepository.BACKDROP_BASE}$it" },
            contentDescription = posterCardLabel(
                title = item.item.title ?: item.item.name,
                year = (item.item.releaseDate ?: item.item.firstAirDate)?.take(4),
                watched = isWatched,
                partiallyWatched = isPartiallyWatched
            ),
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            artId = item.item.id.toString(),
            artType = item.mediaType,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height
        )
        TouchPosterCaptions(
            title = item.item.title ?: item.item.name
                ?: stringResource(R.string.media_untitled),
            year = (item.item.releaseDate ?: item.item.firstAirDate)?.take(4),
            rating = item.item.voteAverage,
            modifier = Modifier.width(width)
        )
    }
}

/** A full-span status line, with an optional action under it. */
@Composable
private fun BrowseStatus(
    message: String,
    action: String? = null,
    onAction: (() -> Unit)? = null
) {
    MobileStatus(
        message = message,
        actionLabel = action,
        onAction = onAction,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp)
    )
}
