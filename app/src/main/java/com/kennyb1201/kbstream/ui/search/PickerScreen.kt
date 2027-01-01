package com.kennyb1201.kbstream.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.PosterGridLandingSpec
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.library.LibraryViewModel
import com.kennyb1201.kbstream.ui.components.KBChoiceChip
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBFocusCard
import com.kennyb1201.kbstream.ui.theme.KBFocusGlow
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBScreenEdge
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.android.awaitFrame

/**
 * Search's "Pick something" screen (spec 2026-12-08, picker).
 *
 * One screen over the Search page, opened from the entry at the top of it, on
 * the television and on a phone alike: three chip rows, a shuffle, and a grid of
 * what is left. The chips are the whole interface - every rule behind them lives
 * in [PickerRules], and this file only draws their current answer.
 *
 * The library and watchlist rows are the Library tab's own read
 * ([LibraryViewModel]), fed in rather than re-fetched: the picker must not be a
 * second set of tracker calls, and the rows it draws are exactly the rows the
 * Library screen would show for the same profile. Continue Watching and the
 * Everywhere catalog live in [PickerViewModel].
 *
 * Back is the screen's own: the shuffle dialogue closes first, then the picker
 * returns to Search with the query and filters exactly as they were left, which
 * is what "Back returns to Search intact" means and why the picker is an
 * overlay of the Search page rather than a navigation destination.
 *
 * Type comes from the scale rather than from sizes: a meta line is bodyMedium,
 * a chip label labelMedium, a heading the plain size it already was - the app
 * has no 13sp slot and a surface that invents one is the one the uniformity
 * test is there to catch.
 */
@Composable
internal fun PickerScreen(
    onClose: () -> Unit,
    onOpenTitle: (PickerCandidate) -> Unit
) {
    val picker: PickerViewModel = hiltViewModel()
    val library: LibraryViewModel = hiltViewModel()

    // The Library tab's own read. refresh() is the same call opening the
    // Library makes; the rows it answers with are handed to the picker.
    LaunchedEffect(Unit) { library.refresh() }
    val libraryState by library.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(libraryState.localItems, libraryState.watchlistItems, libraryState.ratings) {
        picker.setLibraryRows(
            libraryState.localItems,
            libraryState.watchlistItems,
            libraryState.ratings
        )
    }

    val filters by picker.filters.collectAsStateWithLifecycle()
    val offer by picker.offer.collectAsStateWithLifecycle()
    val picked by picker.picked.collectAsStateWithLifecycle()
    val catalogLoading by picker.catalogLoading.collectAsStateWithLifecycle()
    val catalogFailed by picker.catalogFailed.collectAsStateWithLifecycle()
    val catalogCount by picker.catalogCount.collectAsStateWithLifecycle()
    val shuffleEmpty by picker.shuffleEmpty.collectAsStateWithLifecycle()
    val shuffleDiagnostics by picker.shuffleDiagnostics.collectAsStateWithLifecycle()
    val catalogLeg = pickerCatalogLegState(
        everywhereOn = PickerSource.EVERYWHERE in filters.sources,
        loading = catalogLoading,
        failed = catalogFailed,
        catalogRows = catalogCount
    )
    LaunchedEffect(Unit) { picker.refreshOnOpen() }

    // The long-press menu (spec 2026-12-09): the same PosterContextMenu every
    // other poster surface opens, on both the grid's tiles and the shuffle's
    // poster. Its state lives here because the two draw the same menu, and the
    // requester it hands back with is the tile's own - closing the menu has to
    // leave the D-pad where it was pressed.
    var menuFor by remember { mutableStateOf<PickerCandidate?>(null) }
    var menuRequester by remember { mutableStateOf<FocusRequester?>(null) }
    var returnPulse by remember { mutableStateOf(0) }
    LaunchedEffect(returnPulse) {
        if (returnPulse == 0) return@LaunchedEffect
        // One frame: the tile is back in composition only after the menu's
        // scrim is gone, and a request against an unattached node is missed.
        awaitFrame()
        runCatching { menuRequester?.requestFocus() }
    }
    val openMenu: (PickerCandidate, FocusRequester?) -> Unit = { candidate, requester ->
        menuRequester = requester
        menuFor = candidate
    }
    // Typed, because the last statement is `returnPulse++`: inferred, this
    // lambda is `() -> Int`, which no caller's `() -> Unit` accepts.
    val closeMenu: () -> Unit = {
        menuFor = null
        returnPulse++
    }

    // The Shuffle chip is the popup's way home (focus spec 2026-12-09, point
    // 4): closing the popup hands the D-pad back to the chip that opened it,
    // through the app's verified hand-back rather than a single ask - the popup
    // is a window of its own, so the ask has to survive that window going away.
    val shuffleFocus = remember { FocusRequester() }
    val handFocusBack = rememberFocusHandBack()
    val closeShuffle: () -> Unit = {
        picker.dismissShuffle()
        handFocusBack(shuffleFocus)
    }

    BackHandler {
        when {
            // Back closes the menu before it closes what the menu is over: the
            // order every other surface uses.
            menuFor != null -> closeMenu()
            picked != null -> closeShuffle()
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
    ) {
        // The chip rows' requesters, one list per row, in the order the rows
        // are drawn. The screen names every vertical edge with them instead of
        // letting directional search guess - the guess is what skipped the mood
        // and source rows (focus spec 2026-12-09, point 6).
        val runtimeFocus = remember { List(PickerRuntime.entries.size) { FocusRequester() } }
        val moodFocus = remember { List(PickerMood.entries.size) { FocusRequester() } }
        val sourceFocus = remember { List(PickerSource.entries.size) { FocusRequester() } }
        // The header's own chip is the TOP of the chain, not a stray focusable
        // beside it (focus spec 2026-12-09, follow-up). With Up held at the
        // runtime row, "Back to Search" had no D-pad route to it at all - a
        // focusable control the remote cannot reach is a dead control, which is
        // the same fault the spec is about. Up from the top chip row reaches it,
        // and Down from it comes back to the first runtime chip.
        val backFocus = remember { FocusRequester() }

        // Entry lands in the same place every time: the first runtime chip
        // (point 5). Driven through the app's landing rule, because the chip
        // attaches a frame after the screen does and one ask can miss.
        LaunchedEffect(Unit) { landFocusOn(runtimeFocus.firstOrNull()) }

        Column(modifier = Modifier.fillMaxSize()) {
            PickerHeader(
                loading = catalogLoading,
                onClose = onClose,
                backFocus = backFocus,
                firstChip = runtimeFocus.firstOrNull()
            )
            PickerChipRow(
                options = PickerRuntime.entries,
                label = { runtimeLabel(it) },
                selected = filters.runtime,
                onSelect = picker::setRuntime,
                focusRequesters = runtimeFocus,
                // Up is the header's Back chip - one row, never a jump to a
                // random control above (point 6).
                upRow = listOf(backFocus),
                downRow = moodFocus
            )
            PickerChipRow(
                options = PickerMood.entries,
                label = { moodLabel(it) },
                selected = filters.mood,
                onSelect = picker::setMood,
                focusRequesters = moodFocus,
                upRow = runtimeFocus,
                downRow = sourceFocus
            )
            PickerSourceRow(
                sources = filters.sources,
                onToggle = picker::toggleSource,
                focusRequesters = sourceFocus,
                upRow = moodFocus,
                downRow = listOf(shuffleFocus)
            )
            Row(
                modifier = Modifier.padding(horizontal = KBScreenEdge, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PickerChip(
                    label = stringResource(R.string.picker_shuffle),
                    // Not "selected": it holds no filter value, so the highlight
                    // belongs to focus alone (spec 2026-12-08). A chip that is
                    // always lit gives the D-pad viewer no way to tell where
                    // they are.
                    selected = false,
                    onClick = { picker.shuffle() },
                    modifier = Modifier
                        .focusRequester(shuffleFocus)
                        .focusProperties {
                            // Up returns to the source row and the sides hold;
                            // Down is left to the grid's own search, which keeps
                            // the card the viewer last had. The chip names
                            // itself where a press must not move.
                            up = sourceFocus.getOrNull(0) ?: shuffleFocus
                            left = shuffleFocus
                            right = shuffleFocus
                        }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (offer.isEmpty()) {
                            ""
                        } else {
                            stringResource(R.string.picker_count, offer.size)
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (catalogLeg != PickerCatalogLeg.OFF) {
                        Text(
                            text = catalogLegText(catalogLeg, catalogCount),
                            color = if (catalogLeg == PickerCatalogLeg.FAILED) KBDangerHi else KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (shuffleEmpty) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KBScreenEdge, vertical = 6.dp)
                        .clip(KBShapePanel)
                        .background(KBSurfaceRaised)
                        .border(1.dp, KBDangerHi, KBShapePanel)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.picker_shuffle_empty),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.picker_shuffle_empty_hint),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val diag = shuffleDiagnostics
                    if (diag != null) {
                        val sourcesText = StringBuilder()
                        for (source in diag.filters.sources) {
                            if (sourcesText.isNotEmpty()) sourcesText.append(", ")
                            sourcesText.append(sourceLabel(source))
                        }
                        val chipSummary = listOf(
                            runtimeLabel(diag.filters.runtime),
                            moodLabel(diag.filters.mood),
                            sourcesText.toString()
                        ).joinToString(" · ")
                        Text(
                            text = stringResource(
                                R.string.picker_shuffle_diag,
                                diag.local,
                                diag.continueWatching,
                                diag.catalog,
                                diag.pool,
                                chipSummary
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            when {
                offer.isEmpty() && catalogLoading && PickerSource.EVERYWHERE in filters.sources ->
                    PickerLoading()
                offer.isEmpty() && catalogFailed ->
                    PickerError(onRetry = picker::retryCatalog)
                offer.isEmpty() ->
                    PickerEmpty(hint = localizedPickerEmptyHint(filters), catalogLeg = catalogLeg)
                else ->
                    PickerGrid(
                        candidates = offer,
                        filters = filters,
                        onOpen = onOpenTitle,
                        onLongPress = { candidate, requester -> openMenu(candidate, requester) },
                        shuffleFocus = shuffleFocus
                    )
            }
        }

        // The tile menu, drawn where it can be seen. The shuffle popup is a
        // Dialog and its window sits on top of this one, so the menu over the
        // popup's poster is composed INSIDE that window (below), and the menu
        // over a grid tile stays here.
        val tileMenu: @Composable () -> Unit = {
            menuFor?.let { candidate ->
                PickerTileMenu(
                    candidate = candidate,
                    onOpen = {
                        closeMenu()
                        onOpenTitle(candidate)
                    },
                    onWatched = { watched -> picker.setWatched(candidate, watched) },
                    onNotTonight = { picker.hideForTonight(candidate) },
                    onDismiss = closeMenu
                )
            }
        }

        picked?.let { candidate ->
            PickerShuffleOverlay(
                candidate = candidate,
                onDetails = { onOpenTitle(candidate) },
                onRespin = { picker.shuffle(respin = true) },
                onNotTonight = {
                    picker.notTonight()
                    // Not tonight closes the popup too, so it hands the D-pad
                    // back the same way Close does.
                    handFocusBack(shuffleFocus)
                },
                // The popup's poster gets the same menu: Kenny asked for the
                // long press on the picker, and a poster that ignores it is the
                // dead affordance this file's own rule forbids. Play / Respin /
                // Not tonight stay the popup's answers.
                // The poster's own requester goes with the menu, so closing it
                // comes back to the poster rather than to whatever the dialog's
                // focus search happens to pick first.
                onLongPress = { requester -> openMenu(candidate, requester) },
                // Back inside the popup closes the menu first, then the popup -
                // never the picker behind it (point 4).
                onBack = { if (menuFor != null) closeMenu() else closeShuffle() },
                menu = tileMenu,
                onClose = closeShuffle
            )
        }

        if (picked == null) tileMenu()
    }
}

/**
 * The grid tile's long-press menu (spec 2026-12-09).
 *
 * The shared [PosterContextMenu], so a picker tile answers a hold with the rows
 * its title gets on Home, in Search results and on every other poster surface:
 * details, trailer, watched marking, and the library rows that menu draws itself
 * from [LibraryAddTarget]. "Not tonight" is this surface's own hide - the same
 * seven days the shuffle's answer writes - because the picker is the one screen
 * whose hide is "not this one, not now".
 */
@Composable
private fun PickerTileMenu(
    candidate: PickerCandidate,
    onOpen: () -> Unit,
    onWatched: (Boolean) -> Unit,
    onNotTonight: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isWatched = candidate.watch == PickerWatch.COMPLETE
    // The same id split every other menu uses: a candidate may be keyed by
    // `tmdb:<n>` or by its IMDb id, and the adds want both.
    val ids = com.kennyb1201.kbstream.data.library.LibraryIds.split(candidate.id)

    PosterContextMenu(
        title = candidate.name,
        subtitle = listOfNotNull(
            candidate.year?.toString(),
            stringResource(R.string.picker_title)
        ).joinToString(" · "),
        libraryTarget = LibraryAddTarget(
            mediaType = candidate.type,
            imdbId = ids.imdbId,
            tmdbId = ids.tmdbId,
            title = candidate.name,
            year = candidate.year,
            posterUrl = posterUrlOf(candidate)
        ),
        actions = listOf(
            PosterContextAction(
                menuId = PosterMenuActionId.GO_TO_DETAILS,
                label = stringResource(R.string.action_go_to_details),
                description = stringResource(R.string.action_open_detail_page)
            ) { onOpen() },
            trailerMenuAction(
                context = context,
                tmdbId = ids.tmdbId,
                type = candidate.type,
                imdbId = ids.imdbId,
                titleName = candidate.name,
                onDismissFirst = onDismiss
            ),
            PosterContextAction(
                label = watchedMenuLabel(isWatched = isWatched, mediaType = candidate.type),
                description = watchedMenuDescription(
                    isWatched = isWatched,
                    mediaType = candidate.type
                )
            ) { onWatched(!isWatched) },
            PosterContextAction(
                label = stringResource(R.string.picker_not_tonight),
                description = stringResource(R.string.picker_not_tonight_description),
                isDestructive = true
            ) { onNotTonight() }
        ),
        onDismiss = onDismiss
    )
}

@Composable
private fun PickerHeader(
    loading: Boolean,
    onClose: () -> Unit,
    /** The Back chip: the top of the D-pad chain, and where runtime row's Up goes. */
    backFocus: FocusRequester,
    /** The first runtime chip: where Down from the Back chip goes. */
    firstChip: FocusRequester?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = KBScreenEdge, end = KBScreenEdge, top = 24.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.picker_title),
                color = KBTextHi,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (loading) {
                    stringResource(R.string.picker_loading)
                } else {
                    stringResource(R.string.picker_subtitle)
                },
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        PickerChip(
            label = stringResource(R.string.picker_back_to_search),
            selected = false,
            onClick = onClose,
            modifier = Modifier
                .focusRequester(backFocus)
                .focusProperties {
                    // Down rejoins the chain at its top row; the other three
                    // directions hold on this chip, the way the row ends hold.
                    down = firstChip ?: backFocus
                    up = backFocus
                    left = backFocus
                    right = backFocus
                }
        )
    }
}

@Composable
private fun <T> PickerChipRow(
    options: List<T>,
    label: @Composable (T) -> String,
    selected: T,
    onSelect: (T) -> Unit,
    /** One requester per chip, in the order [options] is drawn. */
    focusRequesters: List<FocusRequester>,
    /**
     * The row above, as its chips' requesters. Null leaves Up to directional
     * search; an EMPTY list holds the press (there is nothing above to name).
     */
    upRow: List<FocusRequester>?,
    /** The row below. */
    downRow: List<FocusRequester>?
) {
    // A plain Row inside a scroll, not a LazyRow: every chip stays composed, so
    // the requester a press names is always attached. The chips are a handful,
    // and a lazy row that has not composed the chip below is a press that has
    // nowhere to land.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = KBScreenEdge, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEachIndexed { index, option ->
            PickerChip(
                label = label(option),
                selected = option == selected,
                onClick = { onSelect(option) },
                modifier = Modifier.pickerChipEdges(focusRequesters, index, upRow, downRow)
            )
        }
    }
}

@Composable
private fun PickerSourceRow(
    sources: Set<PickerSource>,
    onToggle: (PickerSource) -> Unit,
    focusRequesters: List<FocusRequester>,
    upRow: List<FocusRequester>?,
    downRow: List<FocusRequester>?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = KBScreenEdge, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PickerSource.entries.forEachIndexed { index, source ->
            PickerChip(
                label = sourceLabel(source),
                selected = source in sources,
                onClick = { onToggle(source) },
                modifier = Modifier.pickerChipEdges(focusRequesters, index, upRow, downRow)
            )
        }
    }
}

/**
 * One chip's D-pad edges (focus spec 2026-12-09, point 6).
 *
 * Left/Right walk the row and stop at its ends - the chip names ITSELF there,
 * so the press is consumed instead of letting focus search walk off the row.
 * Up/Down name the nearest chip in the row above or below (see
 * [nearestChipIndex]), so a vertical press moves exactly one row, every time, in
 * the order the rows are drawn.
 */
private fun Modifier.pickerChipEdges(
    row: List<FocusRequester>,
    index: Int,
    upRow: List<FocusRequester>?,
    downRow: List<FocusRequester>?
): Modifier {
    val self = row[index]
    return this
        .focusRequester(self)
        .focusProperties {
            left = row.getOrNull(index - 1) ?: self
            right = row.getOrNull(index + 1) ?: self
            upRow?.let { up = nearestChipRequester(it, index, row.size, self) }
            downRow?.let { down = nearestChipRequester(it, index, row.size, self) }
        }
}

/**
 * The chip [nearestChipIndex] names in [target], or [self] if there is none.
 *
 * Naming the chip's OWN requester is how a press is held: focus is asked for the
 * node that already has it, so nothing moves and the press cannot escape the
 * row.
 */
private fun nearestChipRequester(
    target: List<FocusRequester>,
    from: Int,
    fromCount: Int,
    self: FocusRequester
): FocusRequester =
    target.getOrNull(nearestChipIndex(from, fromCount, target.size)) ?: self

/**
 * One chip. Focus is what a D-pad is on: the ring is the only affordance a
 * television has, so it is drawn from the focus state rather than from hover.
 */
@Composable
private fun PickerChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    KBChoiceChip(
        label = label,
        selected = selected,
        modifier = modifier,
        onClick = onClick
    )
}

@Composable
private fun PickerEmpty(hint: String, catalogLeg: PickerCatalogLeg) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = KBScreenEdge, vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        when (catalogLeg) {
            PickerCatalogLeg.EMPTY -> KBStatusMessage(
                title = stringResource(R.string.picker_catalog_empty_title),
                message = stringResource(R.string.picker_catalog_empty_hint)
            )
            PickerCatalogLeg.FAILED -> KBStatusMessage(
                title = stringResource(R.string.picker_catalog_error),
                message = stringResource(R.string.picker_catalog_error_hint)
            )
            else -> KBStatusMessage(
                title = stringResource(R.string.picker_nothing_matches),
                message = hint
            )
        }
    }
}

@Composable
private fun PickerLoading() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = KBScreenEdge, vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        KBStatusMessage(
            title = stringResource(R.string.picker_loading),
            message = stringResource(R.string.picker_loading_catalog)
        )
    }
}

@Composable
private fun PickerError(onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = KBScreenEdge, vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            KBStatusMessage(
                title = stringResource(R.string.picker_catalog_error),
                message = stringResource(R.string.picker_catalog_error_hint)
            )
            Spacer(modifier = Modifier.height(12.dp))
            PickerChip(
                label = stringResource(R.string.picker_retry),
                selected = false,
                onClick = onRetry
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PickerGrid(
    candidates: List<PickerCandidate>,
    filters: PickerFilters,
    onOpen: (PickerCandidate) -> Unit,
    /**
     * A hold on a tile (spec 2026-12-09). The tile's own [FocusRequester] comes
     * with it: the menu hands focus back to that node when it closes, which is
     * what "closing it returns focus to the tile" means for a D-pad.
     */
    onLongPress: (PickerCandidate, FocusRequester) -> Unit,
    /** The Shuffle chip: what Up from the top row returns to. */
    shuffleFocus: FocusRequester
) {
    val posterSize = rememberPosterSize()
    val tileWidth = rememberPosterTileWidth(posterSize.width)
    val gridState = rememberIdleLazyGridState()

    // The focused node is the poster card, so Compose's default reveal stops
    // at the poster and shears the caption block below it under the grid clip.
    // Measure that block's real height (font scale and the three caption
    // toggles included) and hand it to the landing spec as trailing overhang.
    var captionTrailingPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val landingSpec = remember(density, captionTrailingPx) {
        PosterGridLandingSpec(
            insetPx = with(density) { KBFocusRowInset.toPx() },
            glowPx = with(density) { KBFocusGlow.toPx() },
            focusedScale = KBFocusCard,
            trailingExtraPx = captionTrailingPx.toFloat()
        )
    }

    // One requester per card, owned HERE rather than per item, so a filter
    // change can ask for the card that takes the focused one's place.
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    var focusedCard by remember { mutableStateOf<Pair<String, Int>?>(null) }

    // The filter change that takes the focused title away lands on the nearest
    // card that is still offered (focus spec 2026-12-09, point 7). The grid is
    // put on that card first, so the node exists to be asked for even when the
    // viewer was scrolled deep into the list. Only when the GRID holds focus:
    // a chip press leaves the pressed chip focused (Browse batch D).
    LaunchedEffect(candidates) {
        val was = focusedCard ?: return@LaunchedEffect
        if (candidates.any { it.key == was.first }) return@LaunchedEffect
        val index = nearestCardIndex(was.second, candidates.size)
        val card = candidates.getOrNull(index) ?: return@LaunchedEffect
        focusedCard = card.key to index
        val requester = requesters.getOrPut(card.key) { FocusRequester() }
        runCatching { gridState.scrollToItem(index) }
        awaitFrame()
        landFocusOn(requester)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = ((maxWidth + 12.dp) / (tileWidth + 12.dp))
            .toInt()
            .coerceAtLeast(1)
        CompositionLocalProvider(LocalBringIntoViewSpec provides landingSpec) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = tileWidth),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                // D5: top room for the 12dp focus glow on the first row.
                contentPadding = PaddingValues(
                    start = KBScreenEdge,
                    end = KBScreenEdge,
                    top = KBFocusRowInset,
                    bottom = KBScreenEdge
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(candidates, key = { _, candidate -> candidate.key }) { index, candidate ->
                    val tileFocus = remember(candidate.key) {
                        requesters.getOrPut(candidate.key) { FocusRequester() }
                    }
                    PickerTile(
                        candidate = candidate,
                        filters = filters,
                        posterSize = posterSize,
                        onOpen = onOpen,
                        focusRequester = tileFocus,
                        shuffleFocus = shuffleFocus,
                        isTopRow = index < columns,
                        onFocus = { focusedCard = candidate.key to index },
                        onBlur = {
                            if (focusedCard?.first == candidate.key) focusedCard = null
                        },
                        onLongPress = { onLongPress(candidate, tileFocus) },
                        onCaptionHeight = { height ->
                            if (height > captionTrailingPx) captionTrailingPx = height
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerTile(
    candidate: PickerCandidate,
    filters: PickerFilters,
    posterSize: com.kennyb1201.kbstream.ui.components.PosterSize,
    onOpen: (PickerCandidate) -> Unit,
    focusRequester: FocusRequester,
    shuffleFocus: FocusRequester,
    isTopRow: Boolean,
    /** The card reported the D-pad: the grid remembers where it is. */
    onFocus: () -> Unit,
    onBlur: () -> Unit,
    onLongPress: () -> Unit,
    /** The measured height of the caption block below the poster. */
    onCaptionHeight: (Int) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .width(rememberPosterTileWidth(posterSize.width))
            .onFocusChanged {
                focused = it.hasFocus
                if (it.hasFocus) onFocus() else onBlur()
            }
    ) {
        val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
            title = candidate.name,
            tmdbId = candidate.id.toIntOrNull(),
            mediaType = candidate.type,
            year = null,
            posterUrl = posterUrlOf(candidate),
            watched = candidate.completeWatched,
            partiallyWatched = candidate.partiallyWatched,
            onClick = { onOpen(candidate) }
        )
        GlobalPosterCard(
            posterUrl = posterUrlOf(candidate),
            contentDescription = candidate.name,
            // The app's marker, not a picker-only tick: the checkmark for a
            // watched movie or a finished show, the eye for a show that is
            // started but not finished (spec 2026-12-09). The checkmark asks
            // for COMPLETE (2026-12-13, F4): `watched` means "started", which
            // draws the checkmark first and hides the eye.
            isWatched = candidate.completeWatched,
            isPartiallyWatched = candidate.partiallyWatched,
            onClick = { onOpen(candidate) },
            // The hold is the menu, the press stays the Detail page: the card
            // tells the two apart itself, so a long press never also clicks.
            onLongClick = onLongPress,
            semanticsActions = menuActions,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height,
            // Its own id and type, so the shared art resolver fills in the
            // backdrop and clearlogo the same way every other tile does.
            artId = candidate.id,
            artType = candidate.type,
            // The card is where the D-pad actually lands, so its edges are
            // named here: Up returns to the Shuffle chip, then the rows in
            // reverse - never to a random chip or the header.
            modifier = Modifier
                .focusRequester(focusRequester)
                .focusProperties {
                    // Top row exits to Shuffle; every other row walks to the
                    // tile above in painted order (default vertical search),
                    // never jumping straight out of the grid.
                    if (isTopRow) up = shuffleFocus
                }
        )
        Column(modifier = Modifier.onSizeChanged { onCaptionHeight(it.height) }) {
            PosterCaptions(
                title = candidate.name,
                focused = focused,
                year = candidate.year?.toString(),
                rating = candidate.rating,
                modifier = Modifier.padding(top = 5.dp)
            )
            val reason = localizedPickerReason(candidate, filters)
            if (reason != null) {
                Text(
                    text = reason,
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** The popup's controls, in the order the D-pad reads them. */
private enum class ShuffleAnswer { POSTER, PLAY, RESPIN, NOT_TONIGHT, CLOSE }

/**
 * The shuffle's landing page: one title, and the three answers to it.
 *
 * Play leaves the picker for the title's Detail (the picker decides WHAT to
 * watch; the normal play path then resolves a source, so a shuffle never
 * bypasses the streams picker or the add-on rules). Respin lands on another
 * match. Not tonight hides this one from the picker for seven days.
 *
 * It is a [Dialog], not a Box over the page (focus spec 2026-12-09, point 1).
 * Drawn as a Box it was a picture of a modal: the chips and the grid behind the
 * dim layer stayed focusable, so a D-pad press walked straight out of the popup
 * and into the page. A Dialog is a window of its own, and a window is the fence
 * the viewer was promised - nothing behind it can take a press, by focus or by
 * touch. Every edge inside it is named as well, so the reading order is decided
 * here rather than by directional search.
 */
@Composable
private fun PickerShuffleOverlay(
    candidate: PickerCandidate,
    onDetails: () -> Unit,
    onRespin: () -> Unit,
    onNotTonight: () -> Unit,
    /**
     * The poster's long press: the same menu the grid's tiles open. It is handed
     * the poster's requester, which is where the menu hands focus back.
     */
    onLongPress: (FocusRequester) -> Unit,
    /** Back: the poster's menu first, then the popup - never the picker. */
    onBack: () -> Unit,
    /** The poster's menu, drawn inside this window so it is not behind it. */
    menu: @Composable () -> Unit,
    onClose: () -> Unit
) {
    val posterSize = rememberPosterSize()

    val posterFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val respinFocus = remember { FocusRequester() }
    val notTonightFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val requesters = remember {
        mapOf(
            ShuffleAnswer.POSTER to posterFocus,
            ShuffleAnswer.PLAY to playFocus,
            ShuffleAnswer.RESPIN to respinFocus,
            ShuffleAnswer.NOT_TONIGHT to notTonightFocus,
            ShuffleAnswer.CLOSE to closeFocus
        )
    }

    // Which answer the D-pad is on. Opening lands on Play (point 2); a Respin
    // re-lands on the answer the viewer is on (point 3), so the new pick neither
    // drops focus to the page behind nor resets it to Play under their hands.
    var held by remember { mutableStateOf(ShuffleAnswer.PLAY) }

    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            // The popup has its own Close and Back; a stray touch outside it is
            // not an answer, and phone behavior must not change.
            dismissOnClickOutside = false
        )
    ) {
        // The first ask is made now, in the frame the window is composed, so
        // the popup never shows with the ring on the poster for a beat; the
        // verified landing then retries across frames, because a window that is
        // still taking focus answers a request with nothing.
        LaunchedEffect(candidate.key) {
            runCatching { requesters[held]?.requestFocus() }
            landFocusOn(requesters[held])
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KBVoid.copy(alpha = 0.90f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .heightIn(max = 640.dp)
                        // Small phones cannot fit the poster and every answer;
                        // the capped, scrollable panel keeps all controls
                        // reachable by touch and by the remote.
                        .verticalScroll(rememberScrollState())
                        // The panel is a focus group, so a direction this file
                        // did not name is still bounded by the popup.
                        .focusGroup()
                        .kbDialogPlate(KBShapeDialog)
                        .background(KBSurfaceRaised, KBShapeDialog)
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.picker_tonight_pick),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    GlobalPosterCard(
                        posterUrl = posterUrlOf(candidate),
                        contentDescription = candidate.name,
                        // The same mark the tile draws, so the shuffle popup
                        // cannot disagree with the grid it came from (spec
                        // 2026-12-09) - including the checkmark's COMPLETE rule
                        // (2026-12-13, F4).
                        isWatched = candidate.completeWatched,
                        isPartiallyWatched = candidate.partiallyWatched,
                        onClick = onDetails,
                        // A hold opens the same menu the tiles do (spec
                        // 2026-12-09): a poster that ignores a long press is the
                        // dead affordance this surface would otherwise be the
                        // only one to have.
                        onLongClick = { onLongPress(posterFocus) },
                        posterWidth = posterSize.width * 0.8f,
                        posterHeight = posterSize.height * 0.8f,
                        artId = candidate.id,
                        artType = candidate.type,
                        // The reading order starts here: nothing above the
                        // poster, and Down reaches Play.
                        modifier = Modifier
                            .focusRequester(posterFocus)
                            .focusProperties {
                                // Nothing is above the poster: Up asks for the
                                // poster itself, so the press is held rather
                                // than handed to the window behind.
                                up = posterFocus
                                down = playFocus
                                left = posterFocus
                                right = posterFocus
                            }
                            .onFocusChanged { if (it.hasFocus) held = ShuffleAnswer.POSTER }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = candidate.name,
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val facts = listOfNotNull(
                        candidate.year?.toString(),
                        candidate.runtimeMinutes?.let { "$it min" },
                        candidate.genres.firstOrNull()?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (facts.isNotEmpty()) {
                        Text(
                            text = facts,
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Focus is what lights these, not a chosen value: Play
                        // opens focused (focus spec), and a hardcoded selected
                        // made the whole row look chosen at once (spec
                        // 2026-12-08).
                        PickerChip(
                            label = stringResource(R.string.picker_details),
                            selected = false,
                            onClick = onDetails,
                            modifier = Modifier
                                .focusRequester(playFocus)
                                .focusProperties {
                                    up = posterFocus
                                    down = closeFocus
                                    left = playFocus
                                    right = respinFocus
                                }
                                .onFocusChanged {
                                    if (it.hasFocus) held = ShuffleAnswer.PLAY
                                }
                        )
                        PickerChip(
                            label = stringResource(R.string.picker_respin),
                            selected = false,
                            onClick = onRespin,
                            modifier = Modifier
                                .focusRequester(respinFocus)
                                .focusProperties {
                                    up = posterFocus
                                    down = closeFocus
                                    left = playFocus
                                    right = notTonightFocus
                                }
                                .onFocusChanged {
                                    if (it.hasFocus) held = ShuffleAnswer.RESPIN
                                }
                        )
                        PickerChip(
                            label = stringResource(R.string.picker_not_tonight),
                            selected = false,
                            onClick = onNotTonight,
                            modifier = Modifier
                                .focusRequester(notTonightFocus)
                                .focusProperties {
                                    up = posterFocus
                                    down = closeFocus
                                    left = respinFocus
                                    right = notTonightFocus
                                }
                                .onFocusChanged {
                                    if (it.hasFocus) held = ShuffleAnswer.NOT_TONIGHT
                                }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    PickerChip(
                        label = stringResource(R.string.picker_close),
                        selected = false,
                        onClick = onClose,
                        modifier = Modifier
                            .focusRequester(closeFocus)
                            .focusProperties {
                                up = playFocus
                                down = closeFocus
                                left = closeFocus
                                right = closeFocus
                            }
                            .onFocusChanged {
                                if (it.hasFocus) held = ShuffleAnswer.CLOSE
                            }
                    )
                }
            }

            // The poster's long-press menu paints over this whole window, so it
            // is a sibling of the scrim rather than a child of the panel.
            menu()
        }
    }
}

@Composable
private fun runtimeLabel(runtime: PickerRuntime): String = stringResource(
    when (runtime) {
        PickerRuntime.ANY -> R.string.picker_runtime_any
        PickerRuntime.UNDER_60 -> R.string.picker_runtime_under_60
        PickerRuntime.UNDER_90 -> R.string.picker_runtime_under_90
        PickerRuntime.UNDER_2H -> R.string.picker_runtime_under_2h
    }
)

@Composable
private fun moodLabel(mood: PickerMood): String = stringResource(
    when (mood) {
        PickerMood.ANY -> R.string.picker_mood_any
        PickerMood.LIGHT -> R.string.picker_mood_light
        PickerMood.TENSE -> R.string.picker_mood_tense
        PickerMood.FUNNY -> R.string.picker_mood_funny
        PickerMood.FAMILY -> R.string.picker_mood_family
        PickerMood.MIND_BENDING -> R.string.picker_mood_mind_bending
        PickerMood.BACKGROUND -> R.string.picker_mood_background
    }
)

@Composable
private fun sourceLabel(source: PickerSource): String = stringResource(
    when (source) {
        PickerSource.LIBRARY -> R.string.picker_source_library
        PickerSource.WATCHLIST -> R.string.picker_source_watchlist
        PickerSource.CONTINUE -> R.string.picker_source_continue
        PickerSource.EVERYWHERE -> R.string.picker_source_everywhere
    }
)

@Composable
private fun catalogLegText(leg: PickerCatalogLeg, rows: Int): String = when (leg) {
    PickerCatalogLeg.LOADING -> stringResource(R.string.picker_catalog_leg_loading)
    PickerCatalogLeg.LOADED -> stringResource(R.string.picker_catalog_leg_loaded, rows)
    PickerCatalogLeg.EMPTY -> stringResource(R.string.picker_catalog_leg_empty)
    PickerCatalogLeg.FAILED -> stringResource(R.string.picker_catalog_leg_failed)
    PickerCatalogLeg.OFF -> ""
}

@Composable
private fun localizedPickerReason(candidate: PickerCandidate, filters: PickerFilters): String? {
    val parts = buildList {
        if (filters.runtime != PickerRuntime.ANY) add(runtimeLabel(filters.runtime))
        if (filters.mood != PickerMood.ANY) add(moodLabel(filters.mood))
        when {
            candidate.inContinue && PickerSource.CONTINUE in filters.sources ->
                add(sourceLabel(PickerSource.CONTINUE))
            candidate.inLibrary && PickerSource.LIBRARY in filters.sources ->
                add(sourceLabel(PickerSource.LIBRARY))
            candidate.inWatchlist && PickerSource.WATCHLIST in filters.sources ->
                add(sourceLabel(PickerSource.WATCHLIST))
            candidate.inCatalog && PickerSource.EVERYWHERE in filters.sources ->
                add(sourceLabel(PickerSource.EVERYWHERE))
        }
    }
    return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

@Composable
private fun localizedPickerEmptyHint(filters: PickerFilters): String {
    val sourceNames = buildList {
        filters.sources.forEach { add(sourceLabel(it)) }
    }.joinToString(", ")
    return when {
        filters.runtime != PickerRuntime.ANY && filters.mood != PickerMood.ANY ->
            stringResource(
                R.string.picker_empty_runtime_mood,
                runtimeLabel(filters.runtime),
                moodLabel(filters.mood),
                runtimeLabel(filters.runtime.looser)
            )
        filters.runtime != PickerRuntime.ANY ->
            stringResource(
                R.string.picker_empty_runtime,
                runtimeLabel(filters.runtime),
                runtimeLabel(filters.runtime.looser)
            )
        filters.mood != PickerMood.ANY ->
            stringResource(R.string.picker_empty_mood, moodLabel(filters.mood))
        filters.sources != PickerSource.defaults ->
            stringResource(R.string.picker_empty_sources, sourceNames)
        else -> stringResource(R.string.picker_empty_all)
    }
}

/**
 * A poster for the card: the catalog carries a TMDB path, the local rows a full
 * URL. One conversion, so no caller has to know which source a row came from.
 */
private fun posterUrlOf(candidate: PickerCandidate): String? {
    val url = candidate.posterUrl?.takeIf { it.isNotBlank() } ?: return null
    return if (url.startsWith("http")) url else TmdbRepository.POSTER_BASE + url
}
