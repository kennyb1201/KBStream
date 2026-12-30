package com.kennyb1201.kbstream.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.glideLandingIndex
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Border
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.rememberSettledGlow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchCollectionResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchPersonResult
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import kotlinx.coroutines.android.awaitFrame
import com.kennyb1201.kbstream.ui.components.KBSectionHeader
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.heroSourceElement
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import com.kennyb1201.kbstream.ui.components.ART_TYPE_COLLECTION
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.rememberLongPressModifier
import com.kennyb1201.kbstream.ui.components.VoiceSearchChip
import com.kennyb1201.kbstream.ui.components.voiceSearchAvailable
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.components.WarmRowAhead
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBFocusCard
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBFocusGlow
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBScreenEdge
import com.kennyb1201.kbstream.ui.theme.KBSelectedFill
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSpacing
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

// Part 2 of the SearchScreen.kt split. This file's
// declarations were moved here verbatim by scripts/split_kotlin.py,
// which cuts only at top-level boundaries -- the editor's file view
// stops at ~60 KB, so the original had an unreachable tail. Only the
// declarations another part calls were widened to `internal`.

/**
 * Builds an add-on search rail header: optional addon name and catalog type
 * around the catalog label, e.g. "AIOMetadata · Trending · Series". Mirrors
 * HomeScreen.homeRailTitle. `type` is null for mixed rails (e.g. a standard
 * search endpoint that returns movies + series in one rail).
 */
/**
 * How many frames a chip's return focus is retried for before the caller's arm
 * is left un-consumed for a later attempt (see [SearchChip]'s grab). Same
 * budget the browser's own tab return uses: long enough for a lazy row to
 * compose the chip a return is aimed at, short enough that a genuinely absent
 * chip does not hold the arm indefinitely.
 */
private const val CHIP_RETURN_FOCUS_STEPS = 12

/**
 * The one line that names add-ons which never answered (spec audit 2026-11-18,
 * Browse L1).
 *
 * Lives here, beside the rail title, because both screens draw it and a second
 * copy would let the two disagree about wording or inset. Not an error panel:
 * the rest of the search is fine, and running the search again is the retry.
 */
@Composable
internal fun SearchAddonNotice(text: String, phone: Boolean) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(
            start = if (phone) 16.dp else 48.dp,
            end = if (phone) 16.dp else 48.dp,
            top = 4.dp,
            bottom = 4.dp
        )
    )
}

internal fun searchRailTitle(
    addonName: String,
    railLabel: String,
    type: String?,
    showType: Boolean,
    showAddon: Boolean,
    /**
     * Hits this rail's cap left out (spec audit 2026-11-18, Browse M5). The
     * title says the number: an unannounced cap is a rail that looks complete
     * when it is a slice, which is the complaint the Titles rail's own total
     * line answered for the TMDB half.
     */
    hiddenByCap: Int = 0
): String {
    val parts = buildList {
        if (showAddon && addonName.isNotBlank()) {
            add(addonName)
        }
        add(railLabel)
        if (hiddenByCap > 0) add("$hiddenByCap more not shown")
        if (showType && !type.isNullOrBlank()) {
            val cap = type.replaceFirstChar { it.uppercase() }
            // Skip when the rail label already conveys the type — regular
            // catalogs get type-derived labels ("Movies" / "Series" / "All"),
            // so appending again would render "Movies · Movie".
            if (railLabel.lowercase() !in setOf("movie", "movies", "series", "all", cap.lowercase())) {
                add(cap)
            }
        }
    }
    return parts.joinToString(" · ")
}

/**
 * Watched badge for a search tile: TMDB-keyed results compare against the
 * resolved IMDB id (populated asynchronously into [SearchViewModel.resolvedIds]);
 * add-on results are already keyed by their IMDB id and compare directly.
 *
 * The result's type is NORMALIZED before either use. Both the id lookup and
 * the key carried the raw string, while the keys this compares against are
 * built from a normalized type (see [SearchViewModel.watchedKey]) - so a
 * result typed `"TV"` looked up `"tv::123"` against a map keyed `"series::123"`
 * and then built `"TV::tt123"` against a set holding `"series::tt123"`. It
 * missed on both, which is a badge that simply never appears.
 *
 * A TMDB result whose IMDB id never resolved - the resolution batch is capped,
 * and TMDB has no `imdb_id` for some titles at all - still badges off its own
 * `tmdb:<n>` key, which needs no network (see [WatchedStatusKeys]).
 */
internal fun watchedTile(
    result: SearchTitleResult,
    resolvedIds: Map<String, String>,
    watchedKeys: Set<String>,
    viewModel: SearchViewModel
): Boolean {
    val normalizedType = viewModel.normalizedType(result.type) ?: return false
    val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()
    if (tmdbId != null) {
        resolvedIds[viewModel.lookupKey(tmdbId, normalizedType)]?.let { imdbId ->
            if (viewModel.watchedKey(imdbId, normalizedType) in watchedKeys) return true
        }
        return watchedKeyOf(tmdbId, normalizedType) in watchedKeys
    }

    return viewModel.watchedKey(result.id, normalizedType) in watchedKeys
}

/** `"series::tmdb:123"` - the key a TMDB result has without any resolution. */
private fun watchedKeyOf(tmdbId: Int, normalizedType: String): String =
    "$normalizedType::${WatchedStatusKeys.tmdbKeyId(tmdbId)}"

/**
 * Eye-badge twin of [watchedTile]: same id resolution and the same type
 * normalization, compared against the partially-watched key set. The tile only
 * shows the eye when the completed checkmark is absent.
 */
internal fun partialWatchedTile(
    result: SearchTitleResult,
    resolvedIds: Map<String, String>,
    partialWatchedKeys: Set<String>,
    viewModel: SearchViewModel
): Boolean {
    val normalizedType = viewModel.normalizedType(result.type) ?: return false
    val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()
    if (tmdbId != null) {
        resolvedIds[viewModel.lookupKey(tmdbId, normalizedType)]?.let { imdbId ->
            if (viewModel.watchedKey(imdbId, normalizedType) in partialWatchedKeys) return true
        }
        return watchedKeyOf(tmdbId, normalizedType) in partialWatchedKeys
    }

    return viewModel.watchedKey(result.id, normalizedType) in partialWatchedKeys
}

@Composable
internal fun SearchHero(
    query: String,
    onQueryChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    totalCount: Int,
    catalogCount: Int,
    // How many TMDB titles the query has in total, 0 while unknown. The rail
    // shows only the pages loaded so far, and this is what says so: the first
    // page used to be the whole list with nothing admitting the rest existed.
    titlesTotal: Int,
    // Which type the Titles rail is showing. The count line says it in the
    // filter's own terms ("12 movies"), and the total can only be quoted when
    // the rail is unfiltered - see titleCountLabel.
    titleTypeFilter: TitleTypeFilter,
    actorCount: Int,
    studioCount: Int,
    collectionCount: Int,
    keywordCount: Int,
    addonCount: Int,
    isLoading: Boolean,
    /**
     * Whether the leanback IME owns this field right now (spec 2026-11-29, F2).
     * While it does, the D-pad goes to the IME, so the screen's key handler sees
     * no press at all while a search is being typed - the screen holds its
     * screensaver on this flag.
     */
    onEditingChanged: ((Boolean) -> Unit)? = null,
    /** Optional requester so the screen can return focus to the field. */
    fieldFocusRequester: FocusRequester? = null
) {
    // FOCUSED *and* editable, because that pair is what puts the keyboard up -
    // and only one of them alone would be wrong in both directions. A field that
    // opens the keyboard on focus starts its session TRUE, so `editing` on its
    // own reports a session the moment this composable appears, before anyone
    // has touched it, and the overlay would never arm on Search at all; `focused`
    // on its own stays true after Done has closed the keyboard, when the D-pad
    // is working normally again.
    var fieldFocused by remember { mutableStateOf(false) }
    var fieldEditing by remember { mutableStateOf(false) }
    LaunchedEffect(fieldFocused, fieldEditing) {
        onEditingChanged?.invoke(fieldFocused && fieldEditing)
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    // Whether this device can run an in-app voice search at all - false on Fire
    // OS, which ships no recognizer (see [voiceSearchAvailable]).
    val voiceContext = androidx.compose.ui.platform.LocalContext.current
    val voiceSearchHere = remember(voiceContext) { voiceSearchAvailable(voiceContext) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = stringResource(R.string.search_title),
            style = MaterialTheme.typography.titleLarge,
            color = KBTextHi
        )

        KBTextField(
            value = query,
            onValueChange = onQueryChanged,
            placeholder = stringResource(R.string.search_placeholder),
            semanticsLabel = stringResource(R.string.search_field_label),
            modifier = Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .then(
                    if (fieldFocusRequester != null) {
                        Modifier.focusRequester(fieldFocusRequester)
                    } else {
                        Modifier
                    }
                ),
            // Done hides the IME but leaves the field focused; without this the
            // very next DOWN toward the results re-focuses the hero and the
            // LaunchedEffect(editing, focused) re-opens the keyboard over them,
            // so every search cost an extra Back + DOWN. The guide's search
            // overlay and the sports hub already pass this; search was the one
            // field that did not (see KBTextField.closeKeyboardOnBlur).
            closeKeyboardOnBlur = true,
            // A TV remote does not want autocorrect rewriting titles.
            autoCorrectEnabled = !com.kennyb1201.kbstream.FormFactor.isTv,
            // F5 (2026-12-13): on a television this field must not open the
            // leanback IME just because the D-pad landed on it. The hero is the
            // screen's FIRST focusable, so the arrival press focused it, the
            // IME came up as a full-screen window, and every following press -
            // including the dead Up/Left that summons the app top bar - went to
            // the keyboard instead: the bar could not be reached from Search at
            // all. Focus is silent now, OK starts the session, Done ends it
            // without dropping focus - the same manual mode the profile editor
            // uses. A phone keeps the old behaviour: there is no D-pad to trap
            // there, and typing on arrival is what a phone expects. Silent
            // focus alone was only half the fix: this opt-in is the other half,
            // signalling the shell on the dead Up/Left that BasicTextField
            // would otherwise consume before the bubble handler could see it.
            openKeyboardOnFocus = !com.kennyb1201.kbstream.FormFactor.isTv,
            summonTopBarOnDeadPress = true,
            onDone = { onSubmit() },
            onFocusChanged = { fieldFocused = it },
            onEditingChanged = { fieldEditing = it },
            leading = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = KBTextLo,
                    modifier = Modifier.size(18.dp)
                )
            }
        )

        // TV clear affordance beside the query field (D3).
        if (com.kennyb1201.kbstream.FormFactor.isTv && query.isNotEmpty()) {
            SearchChip(
                label = stringResource(R.string.addons_clear),
                onClick = { onQueryChanged("") },
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Voice search trigger — the shared chip (see VoiceSearchChip) so this
        // screen and the guide's search overlay reach the recognizer and light
        // the mic up identically. Offered only where a recognizer exists: Fire
        // OS has none, so the chip there could only ever do nothing (see
        // [voiceSearchAvailable]).
        if (voiceSearchHere) {
            VoiceSearchChip(
                onTranscript = { spoken ->
                    onQueryChanged(spoken)
                    onSubmit()
                    // Named landing after a voice transcript: the field keeps
                    // focus instead of dropping into nowhere.
                    runCatching { fieldFocusRequester?.requestFocus() }
                },
                onUnavailable = {
                    // No recognizer installed on this device.
                    keyboardController?.hide()
                },
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        val statusText = when {
            // "…", not "...": one glyph, and the app's own spelling.
            isLoading -> stringResource(R.string.search_searching)
            query.isBlank() -> ""
            totalCount == 1 -> stringResource(R.string.search_one_match)
            totalCount > 1 -> stringResource(R.string.search_matches, totalCount)
            else -> ""
        }

        if (statusText.isNotBlank()) {
            Text(
                text = statusText,
                color = KBAccentText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(KBShapePill)
                    .background(KBSelectedFill)
                    .border(1.dp, KBAccent.copy(alpha = 0.35f), KBShapePill)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        if (!isLoading && query.isNotBlank() && totalCount > 0) {
            val addonChip = if (addonCount > 0) {
                stringResource(R.string.search_from_addons, addonCount)
            } else {
                null
            }
            val actorChip = if (actorCount > 0) {
                stringResource(R.string.search_actors, actorCount)
            } else {
                null
            }
            val collectionChip = if (collectionCount > 0) {
                stringResource(R.string.search_collections, collectionCount)
            } else {
                null
            }
            val studioChip = if (studioCount > 0) {
                stringResource(R.string.search_studios, studioCount)
            } else {
                null
            }
            val keywordChip = if (keywordCount > 0) {
                stringResource(R.string.search_keywords, keywordCount)
            } else {
                null
            }
            Text(
                text = buildString {
                    val chips = buildList {
                        if (catalogCount > 0) {
                            add(
                                when (titleTypeFilter) {
                                    TitleTypeFilter.MOVIES -> pluralStringResource(
                                        R.plurals.search_movie_count,
                                        catalogCount,
                                        catalogCount
                                    )
                                    TitleTypeFilter.SERIES -> pluralStringResource(
                                        R.plurals.search_series_count,
                                        catalogCount,
                                        catalogCount
                                    )
                                    TitleTypeFilter.ALL -> if (titlesTotal > catalogCount) {
                                        stringResource(
                                            R.string.search_showing_title_count,
                                            catalogCount,
                                            titlesTotal
                                        )
                                    } else {
                                        pluralStringResource(
                                            R.plurals.search_title_count,
                                            catalogCount,
                                            catalogCount
                                        )
                                    }
                                }
                            )
                        }
                        addonChip?.let(::add)
                        actorChip?.let(::add)
                        collectionChip?.let(::add)
                        studioChip?.let(::add)
                        keywordChip?.let(::add)
                    }
                    append(chips.joinToString(" · "))
                },
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clip(KBShapePill)
                    .background(KBPillSurface)
                    .border(1.dp, KBHairline, KBShapePill)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
    }
}

// Edge inset shared by the search screen's column and every rail's
// contentPadding. Living in contentPadding (rather than a parent modifier
// padding) keeps the ends of each rail inside the LazyRow's clip bounds so
// focused poster borders + glow never get cut off at the first/last item.
//
// It is the app's screen edge (KBScreenEdge), not a 20dp of its own: Search
// and the discover grids used to sit 4dp inside every other screen.
internal val SEARCH_RAIL_EDGE_PADDING = KBScreenEdge

/**
 * One titled rail of the search screen's results, on the app's vertical rhythm.
 *
 * The row's horizontal inset is [KBFocusChipInset], not the column's edge: the
 * LazyColumn this sits in has already placed the item at the screen edge, so a
 * second full inset put these tiles 4dp inside every other rail in the app (and
 * 20dp inside their own section heading). The room is taken inside the row's
 * own clip and immediately cancelled with `offset(x = -KBFocusChipInset)`, so
 * the tiles line up with the heading above them and the focused poster's border
 * and glow still have somewhere to grow.
 */
/**
 * What a rail needs to warm itself (spec 2026-11-18, Warm-ahead F2).
 *
 * The caller knows its items, so it names them; the rail owns the window. Kept
 * to these two values because the warm is a POSTER decode - a landscape tile
 * draws resolved TMDB art instead, which is why the Titles rail next to these
 * carries the same portrait-only guard (see SearchRail's body).
 */
internal class RailWarm(
    val count: Int,
    val urlAt: (Int) -> String?
)

/**
 * What every result rail on this screen shares to glide (see
 * `rememberHoldToGlide`): the Settings switch this composition read, and the
 * callback that opens and closes the frame line's `search-glide` session.
 *
 * One instance for the whole screen rather than three parameters per rail: the
 * switch is a single preference and the session is a single frame-line label, so
 * six rails each carrying their own copy would be six chances for one of them to
 * be wired with a stale read.
 */
internal class RailGlide(
    val enabled: Boolean,
    val onActiveChange: (Boolean) -> Unit
)

@Composable
internal fun SearchRail(
    title: String,
    // Hoisted so a rail can be put back on the tile a drill-down was opened
    // from (see SearchReturnFocus); every other rail keeps its own.
    state: LazyListState = rememberIdleLazyListState(),
    /** The screen's shared glide switch/session, or null for a rail that walks. */
    glide: RailGlide? = null,
    /**
     * Puts focus on the tile a glide came to rest on, by the index the row
     * stopped at. The caller owns the mapping because it owns the rail's list: a
     * rail whose tiles are keyed by "type:id" (Titles), "collection:id" and
     * "keyword:id" cannot be landed by a shared rule without guessing which key
     * space this row is in - and a guessed key lands nowhere (see
     * [searchTileFocusKey]).
     */
    onGlideLanded: ((Int) -> Unit)? = null,
    /**
     * The next [WARM_AHEAD_CELLS] posters, decoded before the D-pad reaches them
     * (spec 2026-11-18, Warm-ahead F2). Every search rail used to compose cold:
     * only the Titles rail warmed ahead, so a held D-pad down an add-on, actor,
     * studio, collection or keyword rail showed blank-then-pop cards while the
     * rail beside it walked smooth. Null keeps a rail cold, for a caller whose
     * items have no poster to warm.
     */
    warm: RailWarm? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    if (warm != null && warm.count > 0) {
        // The same guard, window and size the Titles rail uses - that rail's own
        // warm is what these were missing parity with.
        val railLandscape = AppPreferences.landscapePostersActive(LocalContext.current)
        if (!railLandscape) {
            val railPosterSize = rememberPosterSize()
            val railDensity = LocalDensity.current
            WarmRowAhead(
                state = state,
                count = warm.count,
                sizePx = with(railDensity) {
                    IntSize(
                        railPosterSize.width.roundToPx(),
                        railPosterSize.height.roundToPx()
                    )
                }
            ) { index -> warm.urlAt(index) }
        }
    }
    Column {
        KBSectionHeader(title = title)
        RailRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(KBSpacing.md),
            contentPadding = PaddingValues(
                top = 2.dp,
                // 4dp, the suggestion and recent rows' own inset: the room a
                // focused tile's ring needs below it inside the row's clip.
                // Two rails of the same posters sat 2dp and 4dp.
                bottom = 4.dp,
                start = KBFocusChipInset,
                end = KBFocusChipInset
            ),
            modifier = Modifier
                .offset(x = -KBFocusChipInset)
                .then(
                    // Hold Left / Right to glide ALONG the rail (2026-12-05,
                    // the all-screens pass). The FIRST press is left alone, so
                    // a single tap is still exactly one card; the landing is the
                    // row's own (see onGlideLanded). A rail composed without a
                    // RailGlide keeps walking, which is what the phone gets.
                    if (glide != null) {
                        rememberHoldToGlide(
                            state = state,
                            axis = GlideAxis.Horizontal,
                            enabled = glide.enabled,
                            surface = "search",
                            onGlideActiveChange = glide.onActiveChange,
                            onLanded = { info ->
                                glideLandingIndex(info)?.let { index ->
                                    onGlideLanded?.invoke(index)
                                }
                            }
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            content()
        }
    }
}

/**
 * The Titles rail's end-of-rail item: what the rail says while a further page is
 * in flight, or when one could not be loaded.
 *
 * It is a rail ITEM rather than something drawn over the row, so it travels
 * with the content: on a TV the retry chip is reachable with the D-pad exactly
 * like the last poster, and on a phone it is scrolled to like any other card.
 * Nothing is drawn when the rail is complete - a finished list needs no chrome
 * to say so.
 */
@Composable
internal fun SearchRailTail(
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        error != null -> Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = error,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            SearchChip(
                label = stringResource(R.string.action_try_again),
                onClick = onRetry,
                accent = false
            )
        }

        loading -> Text(
            text = stringResource(R.string.search_loading_more),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = modifier
        )
    }
}

@Composable
internal fun SearchChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
    grabInitialFocus: Boolean = false,
    onInitialFocusConsumed: (() -> Unit)? = null,
    // Long press (hold Select/Enter) opens the caller's context menu, e.g.
    // Hide on a browse chip. Null keeps a plain select-only chip.
    onLongClick: (() -> Unit)? = null,
    // Browse-submenu chips sit in a fixed-width lazy grid cell, so a long
    // curated name wraps onto a second line rather than being ellipsized
    // away. Every other chip is one line.
    labelMaxLines: Int = 1,
    // Browse-submenu chips open a dedicated discover screen; a chevron is what
    // says so, and it is the difference between a chip that filters in place
    // and one that leaves the screen. Plain select chips (suggestions, recent
    // searches) leave it off.
    showChevron: Boolean = false,
    // The requester this chip's node is focused through, when the caller owns
    // it. The browse submenu hands one in (see SubmenuChipGrid): a long-press
    // menu drawn over the page takes the focus with it, and the only way to put
    // focus back on this exact chip in the same callback that closes the menu -
    // rather than a frame later, after the focus system has already fallen back
    // to the page's first focusable - is for the menu to be holding the node's
    // own requester. Callers with no such need let the chip make its own.
    chipFocusRequester: FocusRequester? = null,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    var focused by remember { mutableStateOf(false) }
    // Both are created unconditionally: a `?:` around the remember would make
    // the call conditional, which Compose's slot table cannot survive.
    val ownFocusRequester = remember { FocusRequester() }
    // Return-chip restore: when this chip is the one that opened the
    // discover screen we just backed out of, pull TV focus onto it (the
    // focus system also scrolls its row to make it visible), then tell the
    // caller so later recompositions don't re-grab.
    val returnFocusRequester = chipFocusRequester ?: ownFocusRequester
    if (grabInitialFocus) {
        LaunchedEffect(returnFocusRequester) {
            // The arm is retired ONLY once focus has actually landed. A request
            // against a node that is not attached yet answers false rather than
            // throwing, so the single `runCatching { ... }` this replaces was
            // always "successful": it consumed the caller's arm (and with it
            // the record of which chip the viewer was being returned to) while
            // focus went nowhere, and nothing asked again. The answer is the
            // request's own return value, retried across frames - the same loop
            // the browser's tab return uses (see SearchBrowseBrowser).
            var landed = false
            var attempts = 0
            while (!landed && attempts < CHIP_RETURN_FOCUS_STEPS) {
                awaitFrame()
                landed = runCatching { returnFocusRequester.requestFocus() }
                    .getOrDefault(false)
                attempts++
            }
            if (landed) onInitialFocusConsumed?.invoke()
        }
    }
    val borderColor = when {
        focused -> KBAccent
        accent -> KBTextLo.copy(alpha = 0.35f)
        else -> KBTextLo.copy(alpha = 0.20f)
    }

    Card(
        onClick = onClick,
        colors = CardDefaults.colors(
            containerColor = if (focused) KBSurfaceRaised else KBSurface,
            contentColor = KBTextHi,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBTextHi,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBTextHi
        ),
        border = CardDefaults.border(
            border = Border(BorderStroke(1.dp, borderColor)),
            focusedBorder = Border(KBFocusBorder)
        ),
        // Chip step of the shared focus scale, plus the press-in. These browse
        // chips lit up on focus but never moved, so a Select press read as
        // nothing happening at all.
        scale = CardDefaults.scale(
            scale = 1f,
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        ),
        glow = CardDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = focused,
                elevation = KBFocusGlowSmall
            )
        ),
        modifier = modifier
            .semantics { selected = accent }
            .kbCustomActions(semanticsActions)
            .then(rememberLongPressModifier(onLongClick))
            .focusRequester(returnFocusRequester)
            .onFocusChanged { focused = it.isFocused }
    ) {
        if (showChevron) {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    text = label,
                    maxLines = labelMaxLines,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = if (focused) KBAccentText else KBTextLo,
                    modifier = Modifier
                        .padding(start = 6.dp, top = 1.dp)
                        .size(14.dp)
                )
            }
        } else {
            Text(
                text = label,
                maxLines = labelMaxLines,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
internal fun TitlePosterTile(
    result: SearchTitleResult,
    watched: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isPartiallyWatched: Boolean = false
) {
    val posterSize = rememberPosterSize()
    val resultIds = com.kennyb1201.kbstream.data.library.LibraryIds.split(result.meta.id)
    val menuActions = rememberPosterCardMenuActions(
        libraryTarget = LibraryAddTarget(
            mediaType = result.meta.type,
            imdbId = resultIds.imdbId,
            tmdbId = resultIds.tmdbId,
            title = result.name,
            year = result.year,
            posterUrl = result.poster
        ),
        hideTarget = hideTarget(
            result.name,
            result.meta.type,
            result.poster,
            listOfNotNull(
                result.meta.id,
                resultIds.imdbId,
                resultIds.tmdbId?.toString()
            ),
            year = result.year
        ),
        watched = watched,
        partiallyWatched = isPartiallyWatched,
        hasReminder = result.meta.type == "series",
        onClick = onClick
    )
    // Landscape tiles are wider than the poster they replace, so the tile's own
    // container follows the shape the card is about to draw.
    val tileWidth = rememberPosterTileWidth(posterSize.width)
    // The tile's own focus drives the caption marquee below.
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .width(tileWidth)
            .onFocusChanged { focused = it.hasFocus }
    ) {
        GlobalPosterCard(
            posterUrl = result.poster,
            backdropUrl = result.meta.background,
            contentDescription = result.name,
            isWatched = watched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height,
            // The add-on art above is usually present; the resolver still fills
            // in the alternate backdrop + clearlogo the rails use, exactly as
            // Home's scenery pass does.
            artId = result.meta.id,
            artType = result.meta.type,
            modifier = modifier
                // Key comes from meta, not the result: meta is what the
                // click actually navigates with.
                .heroSourceElement(result.meta.type, result.meta.id)
        )

        PosterCaptions(
            title = result.name,
            focused = focused,
            year = result.year?.toString(),
            rating = result.rating,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}

@Composable
internal fun PersonResultCard(
    person: TmdbSearchPersonResult,
    onClick: () -> Unit,
    // The screen's focus requester for this card, so Back from the person page
    // can land on it (see SearchReturnFocus).
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.colors(
            containerColor = KBSurface,
            contentColor = KBTextHi,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBTextHi,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBTextHi
        ),
        border = CardDefaults.border(
            border = Border(BorderStroke(1.dp, KBTextLo.copy(alpha = 0.25f))),
            focusedBorder = Border(KBFocusBorder)
        ),
        // Card step of the shared focus scale: a search result is a card, and
        // these had border + color feedback but no movement and no press.
        scale = CardDefaults.scale(
            scale = 1f,
            focusedScale = KBFocusCard,
            pressedScale = KBFocusPressed
        ),
        glow = CardDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = true,
                elevation = KBFocusGlow
            )
        ),
        modifier = Modifier.width(260.dp).then(modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Text(
                text = person.name,
                style = MaterialTheme.typography.titleMedium,
                color = KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )

            val subtitle = buildList {
                person.knownForDepartment?.takeIf { it.isNotBlank() }?.let { add(it) }
                person.knownFor
                    .mapNotNull { it.title ?: it.name }
                    .take(3)
                    .takeIf { it.isNotEmpty() }
                    ?.let { add(it.joinToString(", ")) }
            }.joinToString(" · ")

            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }
        }
    }
}

@Composable
internal fun StudioResultCard(
    studio: StudioSearchHit,
    onClick: () -> Unit,
    // Same return-focus hook as PersonResultCard.
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.colors(
            containerColor = KBSurface,
            contentColor = KBTextHi,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBTextHi,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBTextHi
        ),
        border = CardDefaults.border(
            border = Border(BorderStroke(1.dp, KBTextLo.copy(alpha = 0.25f))),
            focusedBorder = Border(KBFocusBorder)
        ),
        // Same card treatment as the person result, so the two rows of results
        // move together (see KBFocus* in the theme).
        scale = CardDefaults.scale(
            scale = 1f,
            focusedScale = KBFocusCard,
            pressedScale = KBFocusPressed
        ),
        glow = CardDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = true,
                elevation = KBFocusGlow
            )
        ),
        modifier = Modifier.width(240.dp).then(modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Text(
                // The card is text-only and never reads a logo, so a catalog
                // network (which carries none) renders exactly like a company
                // with no logo: the name, and no premium on the origin country
                // it does not have.
                text = studio.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = KBTextHi,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )

            studio.originCountry?.takeIf { it.isNotBlank() }?.let { country ->
                Text(
                    text = country,
                    style = MaterialTheme.typography.bodySmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }
        }
    }
}

/**
 * Poster-only tile for the Collections rail — no text label underneath,
 * the poster art carries the collection name.
 *
 * A collection is not a title, so its art is resolved as one: the id and type
 * below route the card through the COLLECTION images endpoint, which is what
 * gives this tile the same textless-ranked backdrop every other card gets
 * instead of the key art the search result happens to carry. TMDB publishes no
 * logos for a collection, so the corner wordmark comes from fanart - and when
 * fanart has none this tile draws clean art rather than a plain-text title
 * (spec 2026-11-23: no text on collection art).
 */
@Composable
internal fun CollectionPosterTile(
    collection: TmdbSearchCollectionResult,
    onClick: () -> Unit,
    // Same return-focus hook as PersonResultCard.
    modifier: Modifier = Modifier
) {
    val posterSize = rememberPosterSize()
    GlobalPosterCard(
        posterUrl = collection.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
        backdropUrl = collection.backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" },
        contentDescription = collection.name,
        isWatched = false,
        onClick = onClick,
        posterWidth = posterSize.width,
        posterHeight = posterSize.height,
        artId = collection.id.toString(),
        artType = ART_TYPE_COLLECTION,
        modifier = modifier
    )
}
