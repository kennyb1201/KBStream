package com.kennyb1201.kbstream.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.library.LibraryViewModel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBSurface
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
    LaunchedEffect(libraryState.localItems, libraryState.watchlistItems) {
        picker.setLibraryRows(libraryState.localItems, libraryState.watchlistItems)
    }

    val filters by picker.filters.collectAsStateWithLifecycle()
    val offer by picker.offer.collectAsStateWithLifecycle()
    val picked by picker.picked.collectAsStateWithLifecycle()
    val catalogLoading by picker.catalogLoading.collectAsStateWithLifecycle()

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

    BackHandler {
        when {
            // Back closes the menu before it closes what the menu is over: the
            // order every other surface uses.
            menuFor != null -> closeMenu()
            picked != null -> picker.dismissShuffle()
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PickerHeader(loading = catalogLoading, onClose = onClose)
            PickerChipRow(
                options = PickerRuntime.entries,
                label = { it.label },
                selected = filters.runtime,
                onSelect = picker::setRuntime
            )
            PickerChipRow(
                options = PickerMood.entries,
                label = { it.label },
                selected = filters.mood,
                onSelect = picker::setMood
            )
            PickerSourceRow(
                sources = filters.sources,
                onToggle = picker::toggleSource
            )
            Row(
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PickerChip(
                    label = "Shuffle",
                    // Not "selected": it holds no filter value, so the highlight
                    // belongs to focus alone (spec 2026-12-08). A chip that is
                    // always lit gives the D-pad viewer no way to tell where
                    // they are.
                    selected = false,
                    onClick = { picker.shuffle() }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = if (offer.isEmpty()) "" else "${offer.size} to pick from",
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            if (offer.isEmpty()) {
                PickerEmpty(hint = pickerEmptyHint(filters))
            } else {
                PickerGrid(
                    candidates = offer,
                    onOpen = onOpenTitle,
                    onLongPress = { candidate, requester -> openMenu(candidate, requester) }
                )
            }
        }

        picked?.let { candidate ->
            PickerShuffleOverlay(
                candidate = candidate,
                onPlay = { onOpenTitle(candidate) },
                onRespin = { picker.shuffle(respin = true) },
                onNotTonight = { picker.notTonight() },
                // The popup's poster gets the same menu: Kenny asked for the
                // long press on the picker, and a poster that ignores it is the
                // dead affordance this file's own rule forbids. Play / Respin /
                // Not tonight stay the popup's answers.
                onLongPress = { openMenu(candidate, null) },
                onClose = { picker.dismissShuffle() }
            )
        }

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
            "Pick something"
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
                label = "Go to Details",
                description = "Open this title's detail page"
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
                label = "Not tonight",
                description = "Take this one out of the picker for seven days",
                isDestructive = true
            ) { onNotTonight() }
        ),
        onDismiss = onDismiss
    )
}

@Composable
private fun PickerHeader(loading: Boolean, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Pick something",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (loading) "Looking through the catalog…" else
                    "Runtime, mood and where to look — then shuffle.",
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        PickerChip(label = "Back to Search", selected = false, onClick = onClose)
    }
}

@Composable
private fun <T> PickerChipRow(
    options: List<T>,
    label: (T) -> String,
    selected: T,
    onSelect: (T) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(options) { option ->
            PickerChip(
                label = label(option),
                selected = option == selected,
                onClick = { onSelect(option) }
            )
        }
    }
}

@Composable
private fun PickerSourceRow(sources: Set<PickerSource>, onToggle: (PickerSource) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(PickerSource.entries) { source ->
            PickerChip(
                label = source.label,
                selected = source in sources,
                onClick = { onToggle(source) }
            )
        }
    }
}

/**
 * One chip. Focus is what a D-pad is on: the ring is the only affordance a
 * television has, so it is drawn from the focus state rather than from hover.
 */
@Composable
private fun PickerChip(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .onFocusChanged { focused = it.hasFocus }
            .background(if (selected) KBAccent.copy(alpha = 0.22f) else KBSurface, shape)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else if (selected) KBAccent else KBSurfaceRaised,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (selected || focused) Color.White else KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun PickerEmpty(hint: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        contentAlignment = Alignment.TopStart
    ) {
        Column {
            Text(
                text = "Nothing matches",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = hint, color = KBTextLo, fontSize = 14.sp)
        }
    }
}

@Composable
private fun PickerGrid(
    candidates: List<PickerCandidate>,
    onOpen: (PickerCandidate) -> Unit,
    /**
     * A hold on a tile (spec 2026-12-09). The tile's own [FocusRequester] comes
     * with it: the menu hands focus back to that node when it closes, which is
     * what "closing it returns focus to the tile" means for a D-pad.
     */
    onLongPress: (PickerCandidate, FocusRequester) -> Unit
) {
    val posterSize = rememberPosterSize()
    val tileWidth = rememberPosterTileWidth(posterSize.width)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = tileWidth),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 12.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(candidates, key = { it.key }) { candidate ->
            val tileFocus = remember(candidate.key) { FocusRequester() }
            PickerTile(
                candidate = candidate,
                posterSize = posterSize,
                onOpen = onOpen,
                focusRequester = tileFocus,
                onLongPress = { onLongPress(candidate, tileFocus) }
            )
        }
    }
}

@Composable
private fun PickerTile(
    candidate: PickerCandidate,
    posterSize: com.kennyb1201.kbstream.ui.components.PosterSize,
    onOpen: (PickerCandidate) -> Unit,
    focusRequester: FocusRequester,
    onLongPress: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .width(rememberPosterTileWidth(posterSize.width))
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.hasFocus }
    ) {
        GlobalPosterCard(
            posterUrl = posterUrlOf(candidate),
            contentDescription = candidate.name,
            // The app's marker, not a picker-only tick: the checkmark for a
            // watched movie or a finished show, the eye for a show that is
            // started but not finished (spec 2026-12-09).
            isWatched = candidate.watched,
            isPartiallyWatched = candidate.partiallyWatched,
            onClick = { onOpen(candidate) },
            // The hold is the menu, the press stays the Detail page: the card
            // tells the two apart itself, so a long press never also clicks.
            onLongClick = onLongPress,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height,
            // Its own id and type, so the shared art resolver fills in the
            // backdrop and clearlogo the same way every other tile does.
            artId = candidate.id,
            artType = candidate.type
        )
        PosterCaptions(
            title = candidate.name,
            focused = focused,
            year = candidate.year?.toString(),
            rating = candidate.rating,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}

/**
 * The shuffle's landing page: one title, and the three answers to it.
 *
 * Play leaves the picker for the title's Detail (the picker decides WHAT to
 * watch; the normal play path then resolves a source, so a shuffle never
 * bypasses the streams picker or the add-on rules). Respin lands on another
 * match. Not tonight hides this one from the picker for seven days.
 */
@Composable
private fun PickerShuffleOverlay(
    candidate: PickerCandidate,
    onPlay: () -> Unit,
    onRespin: () -> Unit,
    onNotTonight: () -> Unit,
    /** The poster's long press: the same menu the grid's tiles open. */
    onLongPress: () -> Unit,
    onClose: () -> Unit
) {
    val posterSize = rememberPosterSize()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE60A0E14)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(360.dp)
                .background(KBSurfaceRaised, RoundedCornerShape(18.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Tonight's pick",
                color = KBTextLo,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(12.dp))
            GlobalPosterCard(
                posterUrl = posterUrlOf(candidate),
                contentDescription = candidate.name,
                // The same mark the tile draws, so the shuffle popup cannot
                // disagree with the grid it came from (spec 2026-12-09).
                isWatched = candidate.watched,
                isPartiallyWatched = candidate.partiallyWatched,
                onClick = onPlay,
                // A hold opens the same menu the tiles do (spec 2026-12-09): a
                // poster that ignores a long press is the dead affordance this
                // surface would otherwise be the only one to have.
                onLongClick = onLongPress,
                posterWidth = posterSize.width * 0.8f,
                posterHeight = posterSize.height * 0.8f,
                artId = candidate.id,
                artType = candidate.type
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = candidate.name,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            val facts = listOfNotNull(
                candidate.year?.toString(),
                candidate.runtimeMinutes?.let { "$it min" },
                candidate.genres.firstOrNull()?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (facts.isNotEmpty()) {
                Text(text = facts, color = KBTextLo, fontSize = 12.sp)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Focus is what lights these, not a chosen value: Play opens
                // focused (focus spec), and a hardcoded selected made the whole
                // row look chosen at once (spec 2026-12-08).
                PickerChip(label = "Play", selected = false, onClick = onPlay)
                PickerChip(label = "Respin", selected = false, onClick = onRespin)
                PickerChip(label = "Not tonight", selected = false, onClick = onNotTonight)
            }
            Spacer(modifier = Modifier.height(8.dp))
            PickerChip(label = "Close", selected = false, onClick = onClose)
        }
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
