package com.kennyb1201.kbstream.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.bingecat.BingeCatImportMode
import com.kennyb1201.kbstream.data.bingecat.BingeCatPublicCategory
import com.kennyb1201.kbstream.data.bingecat.BingeCatPublicListCard
import com.kennyb1201.kbstream.data.bingecat.BingeCatPublicListRules
import com.kennyb1201.kbstream.data.bingecat.BingeCatRow
import com.kennyb1201.kbstream.data.bingecat.BingeCatSearchType
import com.kennyb1201.kbstream.ui.bingecat.BingeCatGate
import com.kennyb1201.kbstream.ui.bingecat.BingeCatImportPhase
import com.kennyb1201.kbstream.ui.bingecat.BingeCatPublicLevel
import com.kennyb1201.kbstream.ui.bingecat.BingeCatPublicListsUiState
import com.kennyb1201.kbstream.ui.bingecat.BingeCatPublicListsViewModel
import com.kennyb1201.kbstream.ui.bingecat.BingeCatTitlesState
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * BingeCat public lists, for a finger.
 *
 * The same activity-scoped [BingeCatPublicListsViewModel] and the same level
 * stack as the TV surface - categories, subcategories, a category's lists,
 * search, list detail, the import confirmation - so the browsing and the import
 * are one implementation with two layouts. The TV page's cards and buttons
 * answer the D-pad only, which is why this twin exists: on a phone the page took
 * no press at all (see
 * [com.kennyb1201.kbstream.ui.bingecat.BingeCatPublicListsScreen]).
 *
 * What is laid out differently rather than merely re-skinned: a card's actions
 * sit UNDER its copy instead of to the right of it, because a 360dp phone has no
 * room for a poster strip, four lines of attribution and two buttons in one row;
 * and the search field takes the full width with its button beneath.
 */
@Composable
fun BingeCatPublicListsScreenMobile(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onOpenTitle: (mediaType: String, id: String) -> Unit,
    vm: BingeCatPublicListsViewModel = hiltViewModel()
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()

    // Back walks the surface's own stack; at the root it leaves for the BingeCat
    // connect page (the caller's onBack), which is where the entry sits.
    BackHandler {
        if (uiState.canGoBack) vm.back() else onBack()
    }

    MobileTheme {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MobileBackButton(
                        onBack = { if (uiState.canGoBack) vm.back() else onBack() }
                    )
                    Text(
                        text = stringResource(R.string.bingecat_lists_title),
                        color = KBAccentText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .kbDialogPlate()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Attribution is the surface's standing sentence: these are
                    // community lists, not KBStream's picks, on every level.
                    Text(
                        text = stringResource(R.string.bingecat_lists_attribution),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )

                    uiState.gate?.let { gate -> GatePanelMobile(gate) }

                    when (val level = uiState.level) {
                        BingeCatPublicLevel.Categories -> CategoriesBodyMobile(
                            state = uiState,
                            onOpenCategory = vm::openCategory,
                            onOpenSearch = vm::openSearch,
                            onRetry = vm::loadCategories
                        )

                        is BingeCatPublicLevel.Subcategories -> SubcategoriesBodyMobile(
                            level = level,
                            onOpenChild = { child -> vm.openSubcategory(level, child) }
                        )

                        is BingeCatPublicLevel.Lists -> ListsBodyMobile(
                            title = level.title,
                            cards = uiState.cards,
                            isLoading = uiState.isLoadingCards,
                            error = uiState.cardsError,
                            phases = uiState.importPhases,
                            onOpenCard = vm::openDetail,
                            onImport = vm::startImport
                        )

                        BingeCatPublicLevel.Search -> SearchBodyMobile(
                            state = uiState,
                            onQueryChange = vm::setSearchQuery,
                            onTypeChange = vm::setSearchType,
                            onSearch = vm::runSearch,
                            onOpenCard = vm::openDetail,
                            onImport = vm::startImport
                        )

                        is BingeCatPublicLevel.Detail -> DetailBodyMobile(
                            card = level.card,
                            titles = uiState.titles,
                            phase = uiState.importPhases[level.card.importId],
                            onOpenTitle = onOpenTitle,
                            onImport = { vm.startImport(level.card) }
                        )
                    }

                    uiState.importTarget?.let { target ->
                        ImportConfirmPanelMobile(
                            card = target,
                            modes = uiState.importModes,
                            selected = uiState.importMode,
                            onSelect = vm::chooseImportMode,
                            onConfirm = vm::confirmImport,
                            onCancel = vm::cancelImport
                        )
                    }
                }
            }
        }
    }
}

/** The prompt each gate has, instead of a dead button. */
@Composable
private fun GatePanelMobile(gate: BingeCatGate) {
    val (title, message) = when (gate) {
        BingeCatGate.NOT_CONNECTED ->
            stringResource(R.string.bingecat_lists_not_connected_title) to
                stringResource(R.string.bingecat_lists_not_connected_body)
        BingeCatGate.NEEDS_REAPPROVAL ->
            stringResource(R.string.bingecat_lists_needs_reapproval_title) to
                stringResource(R.string.bingecat_lists_needs_reapproval_body)
        BingeCatGate.NEEDS_MAPPING ->
            stringResource(R.string.bingecat_lists_needs_mapping_title) to
                stringResource(R.string.bingecat_lists_needs_mapping_body)
    }
    PanelMobile(title = title, message = message)
}

@Composable
private fun CategoriesBodyMobile(
    state: BingeCatPublicListsUiState,
    onOpenCategory: (BingeCatPublicCategory) -> Unit,
    onOpenSearch: () -> Unit,
    onRetry: () -> Unit
) {
    SectionHeaderMobile(stringResource(R.string.bingecat_lists_categories))
    KBButton(
        label = stringResource(R.string.public_lists_search_lists),
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpenSearch
    )
    if (state.isLoadingCategories) {
        Text(
            text = stringResource(R.string.bingecat_lists_reading_categories),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
    }
    state.categoriesError?.let { ReasonLineMobile(it) }
    val drawable = state.categories.filter { BingeCatPublicListRules.isDrawable(it) }
    if (drawable.isEmpty()) {
        Text(
            text = if (state.categoriesError != null) {
                stringResource(R.string.bingecat_lists_no_categories_last_read)
            } else {
                stringResource(R.string.bingecat_lists_no_categories)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        KBButton(
            label = stringResource(R.string.action_try_again),
            modifier = Modifier.fillMaxWidth(),
            onClick = onRetry
        )
        return
    }
    drawable.forEach { category ->
        CategoryTileMobile(category = category) { onOpenCategory(category) }
    }
}

@Composable
private fun CategoryTileMobile(category: BingeCatPublicCategory, onClick: () -> Unit) {
    val name = category.name?.takeIf { it.isNotBlank() } ?: return
    val count = BingeCatPublicListRules.categoryCountLabel(category.listCounts)
    val children = category.children.filter { BingeCatPublicListRules.isDrawable(it) }
    val art = category.thumbnailUrl?.takeIf { it.isNotBlank() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(KBSurfaceRaised, KBShapeCard)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .size(width = 72.dp, height = 48.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                category.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(
                    text = listOfNotNull(
                        count,
                        children.takeIf { it.isNotEmpty() }?.let {
                            stringResource(
                                R.string.bingecat_lists_subcategories_count,
                                it.size
                            )
                        }
                    ).joinToString(" · "),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        KBButton(
            label = if (children.isNotEmpty()) {
                stringResource(R.string.public_lists_open)
            } else {
                stringResource(R.string.bingecat_lists_view_lists)
            },
            modifier = Modifier.fillMaxWidth(),
            onClick = onClick
        )
    }
}

/** A category's children, read without a request: they came in the tree. */
@Composable
private fun SubcategoriesBodyMobile(
    level: BingeCatPublicLevel.Subcategories,
    onOpenChild: (BingeCatPublicCategory) -> Unit
) {
    SectionHeaderMobile(level.parentName)
    level.children.forEach { child ->
        CategoryTileMobile(category = child) { onOpenChild(child) }
    }
}

@Composable
private fun ListsBodyMobile(
    title: String,
    cards: List<BingeCatPublicListCard>,
    isLoading: Boolean,
    error: String?,
    phases: Map<String, BingeCatImportPhase>,
    onOpenCard: (BingeCatPublicListCard) -> Unit,
    onImport: (BingeCatPublicListCard) -> Unit
) {
    SectionHeaderMobile(title)
    if (isLoading) {
        Text(
            text = stringResource(R.string.bingecat_lists_reading_category_lists),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
    }
    error?.let { ReasonLineMobile(it) }
    if (cards.isEmpty()) {
        Text(
            text = if (error != null) {
                stringResource(R.string.public_lists_nothing_last_read)
            } else {
                stringResource(R.string.bingecat_lists_category_empty)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
    }
    cards.forEach { card ->
        PublicListCardMobile(
            card = card,
            phase = phases[card.importId],
            onOpen = { onOpenCard(card) },
            onImport = { onImport(card) }
        )
    }
}

@Composable
private fun SearchBodyMobile(
    state: BingeCatPublicListsUiState,
    onQueryChange: (String) -> Unit,
    onTypeChange: (BingeCatSearchType) -> Unit,
    onSearch: () -> Unit,
    onOpenCard: (BingeCatPublicListCard) -> Unit,
    onImport: (BingeCatPublicListCard) -> Unit
) {
    SectionHeaderMobile(stringResource(R.string.public_lists_search_title))
    KBTextField(
        value = state.searchQuery,
        onValueChange = onQueryChange,
        placeholder = stringResource(R.string.public_lists_search_placeholder),
        modifier = Modifier.fillMaxWidth(),
        onDone = onSearch
    )
    KBButton(
        label = if (state.isSearching) {
            stringResource(R.string.public_lists_searching)
        } else {
            stringResource(R.string.public_lists_search)
        },
        enabled = !state.isSearching && BingeCatPublicListRules.searchEnabled(state.searchQuery),
        modifier = Modifier.fillMaxWidth(),
        onClick = onSearch
    )
    // The type filter as touch chips, so the chosen one reads as chosen
    // (a plain button has no selected state to draw).
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BingeCatSearchType.values().forEach { option ->
            TouchChoiceChip(
                label = option.label,
                selected = option == state.searchType,
                onClick = { onTypeChange(option) }
            )
        }
    }
    if (!BingeCatPublicListRules.searchEnabled(state.searchQuery) && !state.isSearching) {
        Text(
            text = stringResource(R.string.bingecat_lists_search_hint),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
    }
    state.searchError?.let { ReasonLineMobile(it) }
    if (!state.isSearching && state.searchError == null && state.searchResults.isEmpty() &&
        BingeCatPublicListRules.searchEnabled(state.searchQuery)
    ) {
        Text(
            text = stringResource(R.string.bingecat_lists_search_no_results),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
    }
    state.searchResults.forEach { card ->
        PublicListCardMobile(
            card = card,
            phase = state.importPhases[card.importId],
            onOpen = { onOpenCard(card) },
            onImport = { onImport(card) }
        )
    }
}

/**
 * One public-list card, stacked for a phone.
 *
 * The attribution line is not optional: a public list is a BingeCat community
 * (or official BingeCat) list with an owner, and the card says so before it says
 * anything about its counts.
 */
@Composable
private fun PublicListCardMobile(
    card: BingeCatPublicListCard,
    phase: BingeCatImportPhase?,
    onOpen: () -> Unit,
    onImport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(KBSurfaceRaised, KBShapeCard)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = if (card.isOfficial) {
                stringResource(R.string.public_lists_official_title, card.name)
            } else {
                card.name
            },
            color = KBTextHi,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = BingeCatPublicListRules.attribution(
                owner = card.owner,
                isOfficial = card.isOfficial,
                provider = card.provider
            ),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall
        )
        Text(
            text = listOfNotNull(
                BingeCatPublicListRules.countsLabel(
                    card.movieCount,
                    card.seriesCount,
                    card.itemCount
                ),
                BingeCatPublicListRules.likesLabel(card.likes),
                BingeCatPublicListRules.addedByLabel(card.addedCount)
            ).joinToString(" · "),
            color = KBAccentText,
            style = MaterialTheme.typography.labelSmall
        )
        PosterStripMobile(card.coverPosters)
        card.description?.let { description ->
            Text(
                text = description,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
        PhaseLineMobile(phase)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KBButton(
                label = stringResource(R.string.public_lists_details),
                modifier = Modifier.weight(1f),
                onClick = onOpen
            )
            KBButton(
                label = if (phase is BingeCatImportPhase.Importing) {
                    stringResource(R.string.bingecat_lists_importing)
                } else {
                    stringResource(R.string.bingecat_lists_import)
                },
                enabled = phase !is BingeCatImportPhase.Importing,
                modifier = Modifier.weight(1f),
                onClick = onImport
            )
        }
    }
}

/** The detail level: metadata, attribution, the import action, and titles if any. */
@Composable
private fun DetailBodyMobile(
    card: BingeCatPublicListCard,
    titles: BingeCatTitlesState,
    phase: BingeCatImportPhase?,
    onOpenTitle: (mediaType: String, id: String) -> Unit,
    onImport: () -> Unit
) {
    Text(
        text = card.name,
        color = KBTextHi,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = BingeCatPublicListRules.attribution(
            owner = card.owner,
            isOfficial = card.isOfficial,
            provider = card.provider
        ),
        color = KBTextLo,
        style = MaterialTheme.typography.bodySmall
    )
    Text(
        text = listOfNotNull(
            BingeCatPublicListRules.countsLabel(card.movieCount, card.seriesCount, card.itemCount),
            BingeCatPublicListRules.likesLabel(card.likes),
            BingeCatPublicListRules.addedByLabel(card.addedCount)
        ).joinToString(" · "),
        color = KBAccentText,
        style = MaterialTheme.typography.labelSmall
    )
    card.description?.let { description ->
        Text(
            text = description,
            color = KBTextLo,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    PosterStripMobile(card.coverPosters)
    KBButton(
        label = stringResource(R.string.bingecat_lists_save_to_bingecat),
        enabled = phase !is BingeCatImportPhase.Importing,
        modifier = Modifier.fillMaxWidth(),
        onClick = onImport
    )
    PhaseLineMobile(phase)
    SectionHeaderMobile(stringResource(R.string.public_lists_titles))

    when (titles) {
        BingeCatTitlesState.Loading -> Text(
            text = stringResource(R.string.public_lists_reading_titles),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )

        // Q4b: the key is not a list ref. The screen says what is true - the
        // titles are behind the import - instead of dressing covers as a grid.
        BingeCatTitlesState.AfterImport -> Text(
            text = stringResource(R.string.bingecat_lists_after_import_note),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )

        is BingeCatTitlesState.Failed -> ReasonLineMobile(titles.message)

        is BingeCatTitlesState.Titles -> {
            Text(
                text = stringResource(R.string.bingecat_lists_rating_note),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
            if (titles.rows.isEmpty()) {
                Text(
                    text = stringResource(R.string.bingecat_lists_no_titles),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            titles.rows.forEach { row ->
                val detailId = row.detailId()
                if (detailId != null) {
                    TitleRowMobile(row) { onOpenTitle(row.mediaType, detailId) }
                }
            }
        }
    }
}

/** The id a Detail screen takes: IMDb first, then the typed TMDB form. */
private fun BingeCatRow.detailId(): String? =
    imdbId?.takeIf { it.isNotBlank() } ?: tmdbId?.let { "tmdb:$it" }

@Composable
private fun TitleRowMobile(row: BingeCatRow, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(KBSurfaceRaised, KBShapeCard)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = listOfNotNull(
                    row.year?.toString(),
                    if (row.isMovie) {
                        stringResource(R.string.public_lists_movie)
                    } else {
                        stringResource(R.string.public_lists_series)
                    }
                ).joinToString(" · "),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
        }
        KBButton(label = stringResource(R.string.public_lists_open), onClick = onClick)
    }
}

/**
 * The import confirmation: the mode, what it will do, and the two exits.
 *
 * The offered modes come from the list's own counts and content type (see
 * [BingeCatPublicListRules.modesFor]) - `anime` is HIDDEN for a list that is not
 * anime, never shown disabled without an explanation.
 */
@Composable
private fun ImportConfirmPanelMobile(
    card: BingeCatPublicListCard,
    modes: List<BingeCatImportMode>,
    selected: BingeCatImportMode,
    onSelect: (BingeCatImportMode) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    PanelMobile(
        title = stringResource(R.string.bingecat_lists_import_confirm_title, card.name),
        message = BingeCatPublicListRules.attribution(
            owner = card.owner,
            isOfficial = card.isOfficial,
            provider = card.provider
        ) + stringResource(R.string.bingecat_lists_import_confirm_note)
    )
    modes.forEach { mode ->
        TouchChoiceChip(
            label = BingeCatPublicListRules.modeLabel(mode),
            selected = mode == selected,
            onClick = { onSelect(mode) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = BingeCatPublicListRules.modeDescription(mode),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KBButton(
            label = stringResource(R.string.bingecat_lists_import),
            modifier = Modifier.weight(1f),
            onClick = onConfirm
        )
        KBButton(
            label = stringResource(R.string.action_cancel),
            modifier = Modifier.weight(1f),
            onClick = onCancel
        )
    }
}

/** The card's (and the detail's) import line, when it has one. */
@Composable
private fun PhaseLineMobile(phase: BingeCatImportPhase?) {
    if (phase == null) return
    when (phase) {
        BingeCatImportPhase.Importing -> Text(
            text = stringResource(R.string.bingecat_lists_importing_line),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall
        )

        is BingeCatImportPhase.Done -> Text(
            text = phase.message,
            color = KBAccentText,
            style = MaterialTheme.typography.labelSmall
        )

        is BingeCatImportPhase.Failed -> Text(
            text = phase.message,
            color = KBTextHi,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

/** The cover collage: artwork only, never presented as a title list. */
@Composable
private fun PosterStripMobile(posters: List<String>) {
    val shown = posters.filter { it.isNotBlank() }.take(6)
    if (shown.isEmpty()) return
    val stripShape = posterEdgeShape()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        shown.forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 42.dp, height = 62.dp).clip(stripShape)
            )
        }
    }
}

@Composable
private fun SectionHeaderMobile(title: String) {
    Text(
        text = title.uppercase(),
        color = KBAccentText,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun PanelMobile(title: String, message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(KBSurfaceRaised, KBShapeCard)
            .padding(14.dp)
    ) {
        Text(
            text = title,
            color = KBTextHi,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = message,
            color = KBTextLo,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
    }
}

@Composable
private fun ReasonLineMobile(message: String) {
    Text(
        text = message,
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall
    )
}
