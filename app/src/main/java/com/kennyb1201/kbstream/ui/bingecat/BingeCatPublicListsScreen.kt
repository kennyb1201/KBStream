package com.kennyb1201.kbstream.ui.bingecat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.bingecat.BingeCatImportMode
import com.kennyb1201.kbstream.data.bingecat.BingeCatPublicCategory
import com.kennyb1201.kbstream.data.bingecat.BingeCatPublicListCard
import com.kennyb1201.kbstream.data.bingecat.BingeCatPublicListRules
import com.kennyb1201.kbstream.data.bingecat.BingeCatRow
import com.kennyb1201.kbstream.data.bingecat.BingeCatSearchType
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.KBSectionHeader
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * Settings → BingeCat → Browse public lists.
 *
 * The management surface the spec asks for: categories → (subcategories) → list
 * cards → list detail → import, with search reachable from the categories
 * screen. It is a Settings surface and nothing else - no Home rail is added, no
 * Home rail manager is touched, and a public list is never presented as
 * KBStream's own pick: every card and detail names its BingeCat owner.
 *
 * A separate touch twin exists
 * ([com.kennyb1201.kbstream.ui.mobile.BingeCatPublicListsScreenMobile]): the
 * page was written as one layout "the same content with different padding",
 * which was wrong about the widgets - the cards and buttons here answer the
 * D-pad, so on a phone the browser took no press and the import could not be
 * started from it. The twin keeps this level stack and the ViewModel.
 */
@Composable
fun BingeCatPublicListsScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onOpenTitle: (mediaType: String, id: String) -> Unit,
    vm: BingeCatPublicListsViewModel = hiltViewModel()
) {
    // The phone entry: the same ViewModel and level stack, laid out for touch.
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        com.kennyb1201.kbstream.ui.mobile.BingeCatPublicListsScreenMobile(
            modifier = modifier,
            onBack = onBack,
            onOpenTitle = onOpenTitle,
            vm = vm
        )
        return
    }

    val uiState by vm.uiState.collectAsStateWithLifecycle()

    // Back walks the surface's own stack; at the root it leaves for the BingeCat
    // connect page (the caller's onBack), which is where the entry sits.
    BackHandler {
        if (uiState.canGoBack) vm.back() else onBack()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(KBVoid)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            KBSurface.copy(alpha = 0.92f),
                            KBVoid.copy(alpha = 0.98f),
                            KBVoid
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 1080.dp)
                    .fillMaxSize()
                    .focusGroup()
                    .kbDialogPlate()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        KBPageTitle(
                            text = stringResource(R.string.bingecat_lists_title),
                            color = KBAccentText,
                            modifier = Modifier.weight(1f)
                        )
                        KBButton(label = stringResource(R.string.action_back)) {
                            if (uiState.canGoBack) vm.back() else onBack()
                        }
                    }
                }

                // Attribution is the surface's standing sentence: these are
                // community lists, not KBStream's picks, on every level.
                item(key = "attribution") {
                    Text(
                        text = stringResource(R.string.bingecat_lists_attribution),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                uiState.gate?.let { gate ->
                    item(key = "gate") { GatePanel(gate) }
                }

                when (val level = uiState.level) {
                    BingeCatPublicLevel.Categories -> item(key = "categories") {
                        CategoriesBody(
                            categories = uiState.categories,
                            isLoading = uiState.isLoadingCategories,
                            error = uiState.categoriesError,
                            onOpenCategory = vm::openCategory,
                            onOpenSearch = vm::openSearch,
                            onRetry = vm::loadCategories
                        )
                    }

                    is BingeCatPublicLevel.Subcategories -> item(key = "subcategories") {
                        SubcategoriesBody(
                            level = level,
                            onOpenChild = { child -> vm.openSubcategory(level, child) }
                        )
                    }

                    is BingeCatPublicLevel.Lists -> listsBody(
                        title = level.title,
                        cards = uiState.cards,
                        isLoading = uiState.isLoadingCards,
                        error = uiState.cardsError,
                        phases = uiState.importPhases,
                        onOpenCard = vm::openDetail,
                        onImport = vm::startImport
                    )

                    BingeCatPublicLevel.Search -> searchBody(
                        query = uiState.searchQuery,
                        type = uiState.searchType,
                        results = uiState.searchResults,
                        isSearching = uiState.isSearching,
                        error = uiState.searchError,
                        phases = uiState.importPhases,
                        onQueryChange = vm::setSearchQuery,
                        onTypeChange = vm::setSearchType,
                        onSearch = vm::runSearch,
                        onOpenCard = vm::openDetail,
                        onImport = vm::startImport
                    )

                    is BingeCatPublicLevel.Detail -> detailBody(
                        card = level.card,
                        titles = uiState.titles,
                        phase = uiState.importPhases[level.card.importId],
                        onOpenTitle = onOpenTitle,
                        onImport = { vm.startImport(level.card) }
                    )
                }

                // The mode confirmation. Inline rather than a dialog: the whole
                // surface is one focus group, and a remote can reach the modes
                // without a focus trap to escape from.
                uiState.importTarget?.let { target ->
                    item(key = "import-confirm") {
                        ImportConfirmPanel(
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
private fun GatePanel(gate: BingeCatGate) {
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
    Panel(title = title, message = message)
}

/** The category tree: tiles that drill down, and the search entry beside them. */
@Composable
private fun CategoriesBody(
    categories: List<BingeCatPublicCategory>,
    isLoading: Boolean,
    error: String?,
    onOpenCategory: (BingeCatPublicCategory) -> Unit,
    onOpenSearch: () -> Unit,
    onRetry: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KBSectionHeader(
            title = stringResource(R.string.bingecat_lists_categories)
        )
        Spacer(modifier = Modifier.width(12.dp))
        KBButton(label = stringResource(R.string.public_lists_search_lists)) {
            onOpenSearch()
        }
    }
    if (isLoading) {
        Text(
            text = stringResource(R.string.bingecat_lists_reading_categories),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
    }
    error?.let { ReasonLine(it) }
    val drawable = categories.filter { BingeCatPublicListRules.isDrawable(it) }
    if (drawable.isEmpty()) {
        Text(
            text = if (error != null) {
                stringResource(R.string.bingecat_lists_no_categories_last_read)
            } else {
                stringResource(R.string.bingecat_lists_no_categories)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        KBButton(label = stringResource(R.string.action_try_again)) { onRetry() }
        return
    }
    drawable.forEach { category ->
        CategoryTile(category = category) { onOpenCategory(category) }
    }
}

@Composable
private fun CategoryTile(category: BingeCatPublicCategory, onClick: () -> Unit) {
    val name = category.name?.takeIf { it.isNotBlank() } ?: return
    val count = BingeCatPublicListRules.categoryCountLabel(category.listCounts)
    val children = category.children.filter { BingeCatPublicListRules.isDrawable(it) }
    KBCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            val art = category.thumbnailUrl?.takeIf { it.isNotBlank() }
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(end = 14.dp)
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
            Text(
                text = if (children.isNotEmpty()) {
                    stringResource(R.string.bingecat_lists_open_with_chevron)
                } else {
                    stringResource(R.string.bingecat_lists_lists_with_chevron)
                },
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

/** A category's children, read without a request: they came in the tree. */
@Composable
private fun SubcategoriesBody(
    level: BingeCatPublicLevel.Subcategories,
    onOpenChild: (BingeCatPublicCategory) -> Unit
) {
    KBSectionHeader(title = level.parentName)
    level.children.forEach { child ->
        CategoryTile(category = child) { onOpenChild(child) }
    }
}

/** One category's list cards, drawn the same way search results are. */
private fun LazyListScope.listsBody(
    title: String,
    cards: List<BingeCatPublicListCard>,
    isLoading: Boolean,
    error: String?,
    phases: Map<String, BingeCatImportPhase>,
    onOpenCard: (BingeCatPublicListCard) -> Unit,
    onImport: (BingeCatPublicListCard) -> Unit
) {
    item(key = "lists-header") {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            KBSectionHeader(title = title)
            if (isLoading) {
                Text(
                    text = stringResource(R.string.bingecat_lists_reading_category_lists),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                error?.let { ReasonLine(it) }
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
                }
            }
        }
    }
    if (!isLoading) {
        items(cards, key = { "card-${it.importId}" }) { card ->
            PublicListCardView(
                card = card,
                phase = phases[card.importId],
                onOpen = { onOpenCard(card) },
                onImport = { onImport(card) }
            )
        }
    }
}

/** The search row, its type filter, and the cards a query returned. */
private fun LazyListScope.searchBody(
    query: String,
    type: BingeCatSearchType,
    results: List<BingeCatPublicListCard>,
    isSearching: Boolean,
    error: String?,
    phases: Map<String, BingeCatImportPhase>,
    onQueryChange: (String) -> Unit,
    onTypeChange: (BingeCatSearchType) -> Unit,
    onSearch: () -> Unit,
    onOpenCard: (BingeCatPublicListCard) -> Unit,
    onImport: (BingeCatPublicListCard) -> Unit
) {
    item(key = "search-controls") {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            KBSectionHeader(
                title = stringResource(R.string.public_lists_search_title)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                KBTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = stringResource(
                        R.string.public_lists_search_placeholder
                    ),
                    modifier = Modifier.weight(1f),
                    onDone = onSearch
                )
                Spacer(modifier = Modifier.width(10.dp))
                KBButton(
                    label = if (isSearching) {
                        stringResource(R.string.public_lists_searching)
                    } else {
                        stringResource(R.string.public_lists_search)
                    },
                    enabled = !isSearching && BingeCatPublicListRules.searchEnabled(query)
                ) { onSearch() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BingeCatSearchType.values().forEach { option ->
                    KBButton(
                        label = option.label,
                        labelColor = if (option == type) KBAccentText else null
                    ) { onTypeChange(option) }
                }
            }
            if (!BingeCatPublicListRules.searchEnabled(query) && !isSearching) {
                Text(
                    text = stringResource(R.string.bingecat_lists_search_hint),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            error?.let { ReasonLine(it) }
            if (!isSearching && error == null && results.isEmpty() &&
                BingeCatPublicListRules.searchEnabled(query)
            ) {
                Text(
                    text = stringResource(R.string.bingecat_lists_search_no_results),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
    items(results, key = { "card-${it.importId}" }) { card ->
        PublicListCardView(
            card = card,
            phase = phases[card.importId],
            onOpen = { onOpenCard(card) },
            onImport = { onImport(card) }
        )
    }
}

/**
 * One public-list card.
 *
 * The attribution line is not optional: a public list is a BingeCat community
 * (or official BingeCat) list with an owner, and the card says so before it
 * says anything about its counts.
 */
@Composable
private fun PublicListCardView(
    card: BingeCatPublicListCard,
    phase: BingeCatImportPhase?,
    onOpen: () -> Unit,
    onImport: () -> Unit
) {
    KBCard(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            PosterStrip(card.coverPosters)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (card.coverPosters.isEmpty()) 0.dp else 12.dp)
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
                card.description?.let { description ->
                    Text(
                        text = description,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                PhaseLine(phase)
            }
            Column(horizontalAlignment = Alignment.End) {
                KBButton(label = stringResource(R.string.public_lists_details)) {
                    onOpen()
                }
                Spacer(modifier = Modifier.height(6.dp))
                KBButton(
                    label = if (phase is BingeCatImportPhase.Importing) {
                        stringResource(R.string.bingecat_lists_importing)
                    } else {
                        stringResource(R.string.bingecat_lists_import)
                    },
                    enabled = phase !is BingeCatImportPhase.Importing
                ) { onImport() }
            }
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
}

/** The detail level: metadata, attribution, the import action, and titles if any. */
private fun LazyListScope.detailBody(
    card: BingeCatPublicListCard,
    titles: BingeCatTitlesState,
    phase: BingeCatImportPhase?,
    onOpenTitle: (mediaType: String, id: String) -> Unit,
    onImport: () -> Unit
) {
    item(key = "detail-header") {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
            card.description?.let { description ->
                Text(
                    text = description,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            PosterStrip(card.coverPosters)
            Row(verticalAlignment = Alignment.CenterVertically) {
                KBButton(
                    label = stringResource(R.string.bingecat_lists_save_to_bingecat),
                    enabled = phase !is BingeCatImportPhase.Importing
                ) { onImport() }
                Spacer(modifier = Modifier.width(12.dp))
                PhaseLine(phase)
            }
            KBSectionHeader(title = stringResource(R.string.public_lists_titles))
        }
    }

    when (titles) {
        BingeCatTitlesState.Loading -> item(key = "titles-loading") {
            Text(
                text = stringResource(R.string.public_lists_reading_titles),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }

        // Q4b: the key is not a list ref. The screen says what is true - the
        // titles are behind the import - instead of dressing covers as a grid.
        BingeCatTitlesState.AfterImport -> item(key = "titles-after-import") {
            Text(
                text = stringResource(R.string.bingecat_lists_after_import_note),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }

        is BingeCatTitlesState.Failed -> item(key = "titles-failed") {
            ReasonLine(titles.message)
        }

        is BingeCatTitlesState.Titles -> {
            // Says the ceiling rule plainly: the lists are BingeCat's, and
            // KBStream (not BingeCat) is what keeps a title off a strict profile.
            item(key = "titles-note") {
                Text(
                    text = stringResource(R.string.bingecat_lists_rating_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (titles.rows.isEmpty()) {
                item(key = "titles-empty") {
                    Text(
                        text = stringResource(R.string.bingecat_lists_no_titles),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            val rows = titles.rows.mapNotNull { row ->
                row.detailId()?.let { detailId ->
                    Triple(row, detailId, "title-${row.mediaType}:$detailId")
                }
            }.distinctBy { it.third }
            items(rows, key = { it.third }) { (row, detailId, _) ->
                TitleRow(row) { onOpenTitle(row.mediaType, detailId) }
            }
        }
    }
}

/** The id a Detail screen takes: IMDb first, then the typed TMDB form. */
private fun BingeCatRow.detailId(): String? =
    imdbId?.takeIf { it.isNotBlank() } ?: tmdbId?.let { "tmdb:$it" }

@Composable
private fun TitleRow(row: BingeCatRow, onClick: () -> Unit) {
    KBCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = row.title,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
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
    }
}

/**
 * The import confirmation: the mode, what it will do, and the two exits.
 *
 * The offered modes come from the list's own counts and content type (see
 * [BingeCatPublicListRules.modesFor]) - `anime` is HIDDEN for a list that is
 * not anime, never shown disabled without an explanation.
 */
@Composable
private fun ImportConfirmPanel(
    card: BingeCatPublicListCard,
    modes: List<BingeCatImportMode>,
    selected: BingeCatImportMode,
    onSelect: (BingeCatImportMode) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Panel(
        title = stringResource(R.string.bingecat_lists_import_confirm_title, card.name),
        message = BingeCatPublicListRules.attribution(
            owner = card.owner,
            isOfficial = card.isOfficial,
            provider = card.provider
        ) + stringResource(R.string.bingecat_lists_import_confirm_note)
    )
    modes.forEach { mode ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            KBButton(
                label = BingeCatPublicListRules.modeLabel(mode),
                labelColor = if (mode == selected) KBAccentText else null
            ) { onSelect(mode) }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = BingeCatPublicListRules.modeDescription(mode),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KBButton(label = stringResource(R.string.bingecat_lists_import)) { onConfirm() }
        KBButton(label = stringResource(R.string.action_cancel)) { onCancel() }
    }
}

/** The card's (and the detail's) import line, when it has one. */
@Composable
private fun PhaseLine(phase: BingeCatImportPhase?) {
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
private fun PosterStrip(posters: List<String>) {
    val shown = posters.filter { it.isNotBlank() }.take(6)
    if (shown.isEmpty()) return
    val stripShape = posterEdgeShape()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        shown.forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 46.dp, height = 68.dp).clip(stripShape)
            )
        }
    }
}

@Composable
private fun Panel(title: String, message: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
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
            modifier = Modifier.padding(top = 3.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun ReasonLine(message: String) {
    Text(
        text = message,
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall
    )
}
