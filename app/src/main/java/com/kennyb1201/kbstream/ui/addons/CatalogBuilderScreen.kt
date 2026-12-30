package com.kennyb1201.kbstream.ui.addons

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.catalogs.CATALOG_MEDIA_TV
import com.kennyb1201.kbstream.data.catalogs.CustomCatalog
import com.kennyb1201.kbstream.data.catalogs.MAX_CUSTOM_CATALOGS
import com.kennyb1201.kbstream.data.catalogs.splitCodes
import com.kennyb1201.kbstream.data.catalogs.splitIds
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.rememberSettledGlow
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.mobile.CatalogBuilderScreenMobile
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

// The Catalog Builder: a rule-based "smart catalog" editor.
//
// A catalog is a saved TMDB /discover query — media type, sort, and any subset
// of the app's filter set (genres, services, studios, networks, keywords,
// decade, languages, countries, rating, vote count). It is re-run on every Home
// load, so the rail is never a snapshot, and it is arranged like every other
// rail (the same `custom:` arrangement key the Home manager moves and hides).
//
// The editor's every control writes ONE `KBFilters`, the same object the
// imported collection profiles use and `TmdbRepository.discoverKB` consumes —
// which is what makes "all the filters the app has" true rather than a lookalike
// subset. The preview button is the sentence's meaning: it runs the rules once
// and draws the shelf they return.

@Composable
fun CatalogBuilderScreen(
    onBack: () -> Unit,
    viewModel: CatalogBuilderViewModel = hiltViewModel()
) {
    // The phone entry: the same catalog store, draft and rule vocabulary, laid
    // out for touch. One branch; the TV page below is unchanged (see
    // CatalogBuilderScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        CatalogBuilderScreenMobile(onBack = onBack, viewModel = viewModel)
        return
    }

    BackHandler(onBack = onBack)

    val state by viewModel.state.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val isNewDraft by viewModel.isNewDraft.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var pendingDelete by remember { mutableStateOf<CustomCatalog?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .padding(horizontal = 28.dp, vertical = 20.dp)
    ) {
        Header(
            title = if (draft != null) {
                if (isNewDraft) stringResource(R.string.addons_new_catalog) else stringResource(R.string.addons_edit_catalog)
            } else {
                stringResource(R.string.addons_detail_catalogs)
            },
            subtitle = if (draft != null) {
                draft?.let { catalogSummaryLine(it) }.orEmpty()
            } else {
                when (state.catalogs.size) {
                    0 -> stringResource(R.string.addons_no_catalogs_yet)
                    1 -> stringResource(R.string.addons_1_catalog)
                    else -> stringResource(R.string.addons_n_catalogs, state.catalogs.size)
                }
            },
            editing = draft != null,
            canSave = draft !== null,
            onNew = viewModel::startNew,
            onBack = if (draft != null) viewModel::cancelEdit else onBack,
            onSave = viewModel::saveDraft,
            onPreview = viewModel::runPreview,
            saveLabel = if (isNewDraft) stringResource(R.string.addons_create_label) else stringResource(R.string.action_save)
        )

        message?.let { banner ->
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = KBShapeSmall,
                colors = SurfaceDefaults.colors(
                    containerColor = KBAccent.copy(alpha = 0.18f),
                    contentColor = KBAccentText
                )
            ) {
                Text(
                    text = banner,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        val current = draft
        if (current == null) {
            CatalogList(
                catalogs = state.catalogs,
                hiddenKeys = state.hiddenKeys,
                onEdit = viewModel::edit,
                onToggleHidden = viewModel::toggleHidden,
                onMove = viewModel::move,
                onDelete = { pendingDelete = it }
            )
        } else {
            // The shelf PREVIEW fills is pinned HERE, under the header that
            // fills it, rather than at the foot of the editor's twenty-six-
            // section scroll: pressing PREVIEW used to change nothing the
            // viewer could see, because the row it filled was several screens
            // below the fold - so the button read as dead and the rules read
            // as returning nothing. See PreviewPanel.
            PreviewPanel(preview = preview)
            Spacer(modifier = Modifier.height(10.dp))
            CatalogEditor(
                catalog = current,
                keywordSuggestions = viewModel.keywordSuggestions
                    .collectAsStateWithLifecycle().value,
                keywordNames = viewModel.keywordNames.collectAsStateWithLifecycle().value,
                keywordsInclude = viewModel.keywordsInclude.collectAsStateWithLifecycle().value,
                peopleSuggestions = viewModel.peopleSuggestions
                    .collectAsStateWithLifecycle().value,
                castNames = viewModel.castNames.collectAsStateWithLifecycle().value,
                onNameChange = viewModel::setName,
                onMediaType = viewModel::setMediaType,
                onSort = viewModel::setSort,
                onGenre = viewModel::toggleGenre,
                onService = viewModel::toggleService,
                onStudio = viewModel::toggleStudio,
                onNetwork = viewModel::toggleNetwork,
                onRegion = viewModel::setRegion,
                onDecade = viewModel::setDecade,
                onReleasedAfter = viewModel::setReleasedAfter,
                onReleasedBefore = viewModel::setReleasedBefore,
                onLanguage = viewModel::toggleLanguage,
                onCountry = viewModel::toggleCountry,
                onMinRating = viewModel::setMinRating,
                onMaxRating = viewModel::setMaxRating,
                onMinVotes = viewModel::setMinVotes,
                onKeywordsInclude = viewModel::setKeywordsInclude,
                onKeywordQuery = viewModel::searchKeywords,
                onPickKeyword = viewModel::pickKeyword,
                onRemoveKeyword = viewModel::removeKeyword,
                onPeopleQuery = viewModel::searchPeople,
                onPickPerson = viewModel::pickPerson,
                onRemovePerson = viewModel::removePerson,
                onRuntimeMin = viewModel::setRuntimeMin,
                onRuntimeMax = viewModel::setRuntimeMax,
                onCertificationCountry = viewModel::setCertificationCountry,
                onCertification = viewModel::setCertification,
                onCertificationCeiling = viewModel::setCertificationCeiling,
                onTvStatus = viewModel::setTvStatus,
                onTvType = viewModel::setTvType,
                onExcludedNetwork = viewModel::toggleExcludedNetwork,
                onReleaseType = viewModel::setReleaseType,
                onAddCustomIds = viewModel::addCustomIds
            )
        }
    }

    pendingDelete?.let { target ->
        ConfirmDeleteDialog(
            name = target.name,
            onConfirm = {
                viewModel.delete(target.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    title: String,
    subtitle: String,
    editing: Boolean,
    canSave: Boolean,
    saveLabel: String,
    onNew: () -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onPreview: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.padding(end = 16.dp)) {
                KBPageTitle(text = title)
                Text(
                    text = subtitle,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (editing) {
                    ActionButton(
                        label = stringResource(R.string.addons_preview),
                        icon = Icons.Filled.Refresh,
                        enabled = canSave,
                        onClick = onPreview
                    )
                    ActionButton(
                        label = saveLabel,
                        icon = Icons.Filled.Add,
                        enabled = canSave,
                        onClick = onSave
                    )
                    ActionButton(label = stringResource(R.string.action_cancel), onClick = onBack)
                } else {
                    ActionButton(
                        label = stringResource(R.string.addons_new_catalog),
                        icon = Icons.Filled.Add,
                        onClick = onNew
                    )
                    ActionButton(label = stringResource(R.string.action_back), onClick = onBack)
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(KBAccent.copy(alpha = 0.35f))
        )
    }
}

@Composable
private fun CatalogList(
    catalogs: List<CustomCatalog>,
    hiddenKeys: Set<String>,
    onEdit: (String) -> Unit,
    onToggleHidden: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    onDelete: (CustomCatalog) -> Unit
) {
    if (catalogs.isEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KBShapeCard,
            colors = SurfaceDefaults.colors(
                containerColor = KBSurface,
                contentColor = KBTextLo
            )
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.addons_build_a_rail_from_filters),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.addons_a_catalog_is_a_saved_set_of),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // What the arrows below actually order, and what they do not.
        //
        // They move this list only. Home draws rails from the home
        // arrangement, which follows this list for a rail that has never been
        // arranged and stops following it the moment the manager moves, pins or
        // re-shows one - so after any visit to the manager, UP/DOWN here
        // reorder nothing the viewer can see. Nothing on screen said the two
        // orders were different things (see moveCatalog's own kdoc).
        Text(
            text = stringResource(R.string.addons_the_arrows_set_this_lists_order_where),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall
        )
        catalogs.forEachIndexed { index, catalog ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KBShapeCard,
                colors = SurfaceDefaults.colors(
                    containerColor = KBSurface,
                    contentColor = KBTextHi
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = catalog.name.ifBlank { stringResource(R.string.addons_untitled_catalog) },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = KBShapeSmall,
                                colors = SurfaceDefaults.colors(
                                    containerColor = if (
                                        hiddenKeys.contains(
                                            com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                                                .customCatalogKey(catalog.id)
                                        )
                                    ) {
                                        KBSurfaceRaised.copy(alpha = 0.70f)
                                    } else {
                                        KBAccent.copy(alpha = 0.22f)
                                    },
                                    contentColor = if (
                                        hiddenKeys.contains(
                                            com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                                                .customCatalogKey(catalog.id)
                                        )
                                    ) {
                                        KBTextLo
                                    } else {
                                        KBAccent
                                    }
                                )
                            ) {
                                Text(
                                    text = if (
                                        hiddenKeys.contains(
                                            com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                                                .customCatalogKey(catalog.id)
                                        )
                                    ) {
                                        stringResource(R.string.addons_hidden_label)
                                    } else {
                                        stringResource(R.string.addons_on_home_label)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(
                                        horizontal = 6.dp,
                                        vertical = 2.dp
                                    )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = catalogSummaryLine(catalog),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val genres = catalogGenreSummary(catalog.filters)
                        if (genres.isNotEmpty()) {
                            Text(
                                text = genres,
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CatalogIconButton(
                            icon = if (
                                hiddenKeys.contains(
                                    com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                                        .customCatalogKey(catalog.id)
                                )
                            ) {
                                Icons.Filled.VisibilityOff
                            } else {
                                Icons.Filled.Visibility
                            },
                            tint = KBTextHi,
                            contentDescription = stringResource(R.string.addons_show_on_home_2),
                            onClick = { onToggleHidden(catalog.id) }
                        )
                        CatalogIconButton(
                            icon = Icons.Filled.ArrowUpward,
                            enabled = index > 0,
                            contentDescription = stringResource(R.string.addons_move_up_in_this_list),
                            onClick = { onMove(catalog.id, -1) }
                        )
                        CatalogIconButton(
                            icon = Icons.Filled.ArrowDownward,
                            enabled = index < catalogs.lastIndex,
                            contentDescription = stringResource(R.string.addons_move_down_in_this_list),
                            onClick = { onMove(catalog.id, 1) }
                        )
                        CatalogIconButton(
                            icon = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.addons_edit),
                            onClick = { onEdit(catalog.id) }
                        )
                        CatalogIconButton(
                            icon = Icons.Filled.Delete,
                            tint = KBDanger,
                            contentDescription = stringResource(R.string.settings_delete),
                            onClick = { onDelete(catalog) }
                        )
                    }
                }
            }
        }
        if (catalogs.size >= MAX_CUSTOM_CATALOGS) {
            Text(
                text = stringResource(R.string.addons_that_is_the_maximum_of_1_value, MAX_CUSTOM_CATALOGS),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun CatalogEditor(
    catalog: CustomCatalog,
    keywordSuggestions: List<com.kennyb1201.kbstream.data.tmdb.TmdbSearchKeywordResult>,
    keywordNames: Map<Int, String>,
    keywordsInclude: Boolean,
    peopleSuggestions: List<com.kennyb1201.kbstream.data.tmdb.TmdbSearchPersonResult>,
    castNames: Map<Int, String>,
    onNameChange: (String) -> Unit,
    onMediaType: (String) -> Unit,
    onSort: (String) -> Unit,
    onGenre: (Boolean, Int) -> Unit,
    onService: (Boolean, Int) -> Unit,
    onStudio: (Boolean, Int) -> Unit,
    onNetwork: (Int) -> Unit,
    onRegion: (String) -> Unit,
    onDecade: (Int?) -> Unit,
    onReleasedAfter: (Int?) -> Unit,
    onReleasedBefore: (Int?) -> Unit,
    onLanguage: (String) -> Unit,
    onCountry: (String) -> Unit,
    onMinRating: (Int) -> Unit,
    onMaxRating: (Int) -> Unit,
    onMinVotes: (Int) -> Unit,
    onKeywordsInclude: (Boolean) -> Unit,
    onKeywordQuery: (String) -> Unit,
    onPickKeyword: (com.kennyb1201.kbstream.data.tmdb.TmdbSearchKeywordResult) -> Unit,
    onRemoveKeyword: (Int, Boolean) -> Unit,
    onPeopleQuery: (String) -> Unit,
    onPickPerson: (com.kennyb1201.kbstream.data.tmdb.TmdbSearchPersonResult) -> Unit,
    onRemovePerson: (Int) -> Unit,
    onRuntimeMin: (Int) -> Unit,
    onRuntimeMax: (Int) -> Unit,
    onCertificationCountry: (String) -> Unit,
    onCertification: (String) -> Unit,
    onCertificationCeiling: (String) -> Unit,
    onTvStatus: (String) -> Unit,
    onTvType: (String) -> Unit,
    onExcludedNetwork: (Int) -> Unit,
    onReleaseType: (String) -> Unit,
    onAddCustomIds: (CatalogIdField, List<Int>) -> Unit
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val region = com.kennyb1201.kbstream.data.settings.AppRegion.selected(context)
    val filters = catalog.filters
    var keywordQuery by remember(catalog.id) { mutableStateOf("") }
    var castQuery by remember(catalog.id) { mutableStateOf("") }
    // Which row's "enter your own id" dialog is open, if any. Held here rather
    // than per row so there is exactly one dialog in the tree.
    var customField by remember(catalog.id) { mutableStateOf<CatalogIdField?>(null) }
    // The minimum-vote row's own hand-typed entry, open or not.
    var customVotes by remember(catalog.id) { mutableStateOf(false) }
    val isTv = catalog.mediaType == CATALOG_MEDIA_TV

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        KBTextField(
            value = catalog.name,
            onValueChange = onNameChange,
            placeholder = stringResource(R.string.addons_catalog_name_e_g_cosy_sci_fi),
            modifier = Modifier.fillMaxWidth(),
            // Long TV form: focus alone must not raise the full-screen IME.
            openKeyboardOnFocus = false
        )

        EditorSection(title = stringResource(R.string.addons_type)) {
            ChoiceRow(
                options = CATALOG_MEDIA_TYPE_CHOICES,
                selectedId = catalog.mediaType,
                onSelect = onMediaType
            )
        }

        EditorSection(title = stringResource(R.string.addons_sort_by)) {
            ChoiceRow(
                options = CATALOG_SORT_CHOICES,
                selectedId = catalog.sort,
                onSelect = onSort
            )
        }

        EditorSection(title = stringResource(R.string.addons_runtime)) {
            // Two rows, one rule: how short/long the thing is. On a series
            // this is the episode runtime, which is the length that decides
            // whether a title fits an evening.
            NumberChipRow(
                options = CATALOG_RUNTIME_MIN_OPTIONS,
                selected = filters.withRuntimeGte ?: 0,
                labelOf = {
                    if (it == 0) resources.getString(R.string.addons_any_length)
                    else resources.getString(R.string.addons_minutes_plus, it)
                },
                onSelect = onRuntimeMin
            )
            Spacer(modifier = Modifier.height(6.dp))
            NumberChipRow(
                options = CATALOG_RUNTIME_MAX_OPTIONS,
                selected = filters.withRuntimeLte ?: 0,
                labelOf = {
                    if (it == 0) resources.getString(R.string.addons_any_length)
                    else resources.getString(R.string.addons_up_to_minutes, it)
                },
                onSelect = onRuntimeMax
            )
        }

        EditorSection(title = stringResource(R.string.addons_genres)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    catalogGenreOptions(catalog.mediaType),
                    splitIds(filters.withGenres)
                ),
                isSelected = { splitIds(filters.withGenres).contains(it) },
                onToggle = { onGenre(true, it) },
                customField = CatalogIdField.GENRES,
                onAddCustom = { customField = it }
            )
        }

        EditorSection(title = stringResource(R.string.addons_exclude_genres)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    catalogGenreOptions(catalog.mediaType),
                    splitIds(filters.withoutGenres)
                ),
                isSelected = { splitIds(filters.withoutGenres).contains(it) },
                onToggle = { onGenre(false, it) },
                customField = CatalogIdField.EXCLUDE_GENRES,
                onAddCustom = { customField = it }
            )
        }

        EditorSection(title = stringResource(R.string.addons_services)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    CATALOG_SERVICE_OPTIONS,
                    splitIds(filters.withWatchProviders)
                ),
                isSelected = { splitIds(filters.withWatchProviders).contains(it) },
                onToggle = { onService(true, it) },
                customField = CatalogIdField.SERVICES,
                onAddCustom = { customField = it }
            )
        }

        EditorSection(title = stringResource(R.string.addons_exclude_services)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    CATALOG_SERVICE_OPTIONS,
                    splitIds(filters.withoutWatchProviders)
                ),
                isSelected = { splitIds(filters.withoutWatchProviders).contains(it) },
                onToggle = { onService(false, it) },
                customField = CatalogIdField.EXCLUDE_SERVICES,
                onAddCustom = { customField = it }
            )
        }

        EditorSection(title = stringResource(R.string.addons_watch_region)) {
            CodeChipRow(
                options = localizedCountryOptions(context, CATALOG_REGION_OPTIONS),
                isSelected = { it == (filters.watchRegion ?: "") },
                onToggle = onRegion
            )
        }

        EditorSection(title = stringResource(R.string.addons_studios)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    CATALOG_STUDIO_OPTIONS,
                    splitIds(filters.withCompanies)
                ),
                isSelected = { splitIds(filters.withCompanies).contains(it) },
                onToggle = { onStudio(true, it) },
                customField = CatalogIdField.STUDIOS,
                onAddCustom = { customField = it }
            )
        }

        EditorSection(title = stringResource(R.string.addons_exclude_studios)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    CATALOG_STUDIO_OPTIONS,
                    splitIds(filters.withoutCompanies)
                ),
                isSelected = { splitIds(filters.withoutCompanies).contains(it) },
                onToggle = { onStudio(false, it) },
                customField = CatalogIdField.EXCLUDE_STUDIOS,
                onAddCustom = { customField = it }
            )
        }

        EditorSection(title = stringResource(R.string.addons_networks)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    CATALOG_NETWORK_OPTIONS,
                    splitIds(filters.withNetworks)
                ),
                isSelected = { splitIds(filters.withNetworks).contains(it) },
                onToggle = onNetwork,
                customField = CatalogIdField.NETWORKS,
                onAddCustom = { customField = it }
            )
        }

        EditorSection(title = stringResource(R.string.addons_exclude_networks)) {
            ChipRow(
                options = catalogOptionsWithCustom(
                    CATALOG_NETWORK_OPTIONS,
                    splitIds(filters.withoutNetworks)
                ),
                isSelected = { splitIds(filters.withoutNetworks).contains(it) },
                onToggle = onExcludedNetwork,
                customField = CatalogIdField.EXCLUDE_NETWORKS,
                onAddCustom = { customField = it }
            )
        }

        // TV shape. Drawn only for a series catalog: /discover/movie has no
        // status, type or network filter, and a chip that writes a rule the
        // endpoint ignores is worse than no chip (the media-type switch prunes
        // them off too - see pruneMediaTypeFilters).
        if (isTv) {
            EditorSection(title = stringResource(R.string.addons_status)) {
                CodeChipRow(
                    options = CATALOG_TV_STATUS_OPTIONS,
                    isSelected = { it == (filters.withStatus ?: "") },
                    onToggle = onTvStatus
                )
            }

            EditorSection(title = stringResource(R.string.addons_show_type)) {
                CodeChipRow(
                    options = CATALOG_TV_TYPE_OPTIONS,
                    isSelected = { it == (filters.withType ?: "") },
                    onToggle = onTvType
                )
            }
        }

        EditorSection(title = stringResource(R.string.addons_keywords)) {
            ChoiceRow(
                options = CATALOG_MATCH_CHOICES,
                selectedId = if (keywordsInclude) "include" else "exclude",
                onSelect = { onKeywordsInclude(it == "include") }
            )
            Spacer(modifier = Modifier.height(8.dp))
            KBTextField(
                value = keywordQuery,
                onValueChange = {
                    keywordQuery = it
                    onKeywordQuery(it)
                },
                placeholder = stringResource(R.string.addons_search_keywords_time_travel_zombie),
                modifier = Modifier.fillMaxWidth(),
                openKeyboardOnFocus = false
            )
            if (keywordSuggestions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                ChipRow(
                    options = keywordSuggestions.map {
                        CatalogFilterOption(it.id, it.name)
                    },
                    isSelected = { id ->
                        val list = if (keywordsInclude) {
                            filters.withKeywords
                        } else {
                            filters.withoutKeywords
                        }
                        splitIds(list).contains(id)
                    },
                    onToggle = { id ->
                        keywordSuggestions.firstOrNull { it.id == id }
                            ?.let(onPickKeyword)
                    }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            PickedFilterRow(
                includeLabel = stringResource(R.string.addons_matched),
                excludeLabel = stringResource(R.string.addons_excluded),
                includeIds = splitIds(filters.withKeywords),
                excludeIds = splitIds(filters.withoutKeywords),
                labelOf = { id ->
                    keywordNames[id] ?: resources.getString(R.string.addons_keyword_fallback, id)
                },
                onRemove = onRemoveKeyword
            )
        }

        // Cast is a people picker exactly like Keywords: the rules store an id,
        // so a typed name is resolved through TMDB's person search first.
        // Movie-only - /discover/tv has no person filter.
        if (!isTv) {
            EditorSection(title = stringResource(R.string.addons_cast)) {
                KBTextField(
                    value = castQuery,
                    onValueChange = {
                        castQuery = it
                        onPeopleQuery(it)
                    },
                    placeholder = stringResource(R.string.addons_search_actors_tom_hanks),
                    modifier = Modifier.fillMaxWidth(),
                    openKeyboardOnFocus = false
                )
                if (peopleSuggestions.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    ChipRow(
                        options = peopleSuggestions.map {
                            CatalogFilterOption(it.id, it.name)
                        },
                        isSelected = { id -> splitIds(filters.withCast).contains(id) },
                        onToggle = { id ->
                            peopleSuggestions.firstOrNull { it.id == id }
                                ?.let(onPickPerson)
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                PickedFilterRow(
                    includeLabel = stringResource(R.string.addons_cast),
                    excludeLabel = "",
                    includeIds = splitIds(filters.withCast),
                    excludeIds = emptyList(),
                    labelOf = { id ->
                        castNames[id] ?: resources.getString(R.string.addons_person_fallback, id)
                    },
                    emptyText = stringResource(R.string.addons_no_cast_picked_yet),
                    onRemove = { id, _ -> onRemovePerson(id) }
                )
            }
        }

        EditorSection(title = stringResource(R.string.addons_decade)) {
            val decadeStart = (filters.year as? String)
                ?.substringBefore('-')
                ?.trim()
                ?.toIntOrNull()
            ChipRow(
                options = CATALOG_DECADE_CHOICES,
                isSelected = { if (it == 0) decadeStart == null else it == decadeStart },
                onToggle = { onDecade(if (it == 0) null else it) }
            )
        }

        EditorSection(title = stringResource(R.string.addons_released_after)) {
            val afterYear = (filters.releaseDateGte as? String)
                ?.take(4)
                ?.toIntOrNull()
            NumberChipRow(
                options = CATALOG_YEAR_BOUND_OPTIONS,
                selected = afterYear ?: 0,
                labelOf = {
                    if (it == 0) resources.getString(R.string.addons_any)
                    else resources.getString(R.string.addons_number_plus, it)
                },
                onSelect = { onReleasedAfter(if (it == 0) null else it) }
            )
        }

        EditorSection(title = stringResource(R.string.addons_released_before)) {
            val beforeYear = (filters.releaseDateLte as? String)
                ?.take(4)
                ?.toIntOrNull()
            NumberChipRow(
                options = CATALOG_YEAR_BOUND_OPTIONS,
                selected = beforeYear ?: 0,
                labelOf = {
                    if (it == 0) resources.getString(R.string.addons_any)
                    else resources.getString(R.string.addons_before_year, it)
                },
                onSelect = { onReleasedBefore(if (it == 0) null else it) }
            )
        }

        // Movie-only: `with_release_type` is not a filter on /discover/tv (see
        // pruneMediaTypeFilters), and a chip that writes a rule the endpoint
        // ignores is worse than no chip - the same reason Cast is hidden here.
        if (!isTv) {
            EditorSection(title = stringResource(R.string.addons_release_type)) {
                ChoiceRow(
                    options = CATALOG_RELEASE_TYPE_CHOICES,
                    selectedId = filters.withReleaseType.orEmpty(),
                    onSelect = onReleaseType
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.addons_digital_release_is_the_one_that_means),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        EditorSection(title = stringResource(R.string.addons_original_language)) {
            CodeChipRow(
                options = localizedLanguageOptions(context, CATALOG_LANGUAGE_OPTIONS),
                isSelected = { splitCodes(filters.withOriginalLanguage).contains(it) },
                onToggle = onLanguage
            )
        }

        EditorSection(title = stringResource(R.string.addons_origin_country)) {
            CodeChipRow(
                options = localizedCountryOptions(context, CATALOG_COUNTRY_OPTIONS),
                isSelected = { splitCodes(filters.withOriginCountry).contains(it) },
                onToggle = onCountry
            )
        }

        EditorSection(title = stringResource(R.string.addons_age_rating)) {
            // Scale first, then the value read against it: TMDB resolves
            // `certification` per country, so the two chips are one rule.
            CodeChipRow(
                options = localizedCountryOptions(context, catalogCertificationCountryOptions(region)),
                isSelected = {
                    it == (filters.certificationCountry ?: region)
                },
                onToggle = onCertificationCountry
            )
            Spacer(modifier = Modifier.height(6.dp))
            CodeChipRow(
                options = catalogCertificationOptions(catalog.mediaType),
                isSelected = { it == (filters.certification ?: "") },
                onToggle = onCertification
            )
        }

        // The ceiling is its own row because it is its own rule: TMDB's exact
        // `certification` matches ONE rating, so "PG" there drops every G title,
        // while `certification.lte` is "this rating or milder".
        EditorSection(title = stringResource(R.string.addons_age_rating_or_milder)) {
            CodeChipRow(
                options = catalogCertificationOptions(catalog.mediaType),
                isSelected = { it == (filters.certificationLte ?: "") },
                onToggle = onCertificationCeiling
            )
        }

        EditorSection(title = stringResource(R.string.addons_minimum_rating)) {
            NumberChipRow(
                options = CATALOG_MIN_RATING_OPTIONS,
                selected = filters.voteAverageGte ?: 0,
                labelOf = {
                    if (it == 0) resources.getString(R.string.addons_any)
                    else resources.getString(R.string.addons_number_plus, it)
                },
                onSelect = onMinRating
            )
        }

        EditorSection(title = stringResource(R.string.addons_maximum_rating)) {
            NumberChipRow(
                options = CATALOG_MAX_RATING_OPTIONS,
                selected = filters.voteAverageLte ?: 0,
                labelOf = {
                    if (it == 0) resources.getString(R.string.addons_any)
                    else resources.getString(R.string.addons_up_to, it)
                },
                onSelect = onMaxRating
            )
        }

        EditorSection(title = stringResource(R.string.addons_minimum_votes)) {
            NumberChipRow(
                options = voteCountOptionsWithCustom(
                    CATALOG_MIN_VOTE_OPTIONS,
                    filters.voteCountGte
                ),
                selected = filters.voteCountGte ?: 0,
                labelOf = {
                    if (it == 0) resources.getString(R.string.addons_any)
                    else resources.getString(R.string.addons_number_plus, it)
                },
                onSelect = onMinVotes,
                customLabel = "+ " + stringResource(R.string.addons_custom),
                onCustom = { customVotes = true }
            )
        }


        Spacer(modifier = Modifier.height(24.dp))

        customField?.let { field ->
            CustomIdDialog(
                field = field,
                onAdd = { ids ->
                    onAddCustomIds(field, ids)
                    customField = null
                },
                onDismiss = { customField = null }
            )
        }

        if (customVotes) {
            CustomVoteCountDialog(
                initial = filters.voteCountGte,
                onSet = { value ->
                    onMinVotes(value)
                    customVotes = false
                },
                onDismiss = { customVotes = false }
            )
        }
    }
}

/** One titled block of the editor, with a hairline above it. */
@Composable
private fun EditorSection(title: String, content: @Composable () -> Unit) {
    Spacer(modifier = Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(12.dp)
                .background(KBAccent, KBShapeSmall)
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = title.uppercase(),
            color = KBAccentText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
    Spacer(modifier = Modifier.height(6.dp))
    content()
}

/**
 * A horizontally scrolling row of multi-select id chips.
 *
 * A row that passes [customField] ends with an "enter an id" chip, which is the
 * only way to reach a service, studio, network or genre this build does not
 * ship - the chip lists are a fixed vocabulary, TMDB ids are not.
 */
@Composable
private fun ChipRow(
    options: List<CatalogFilterOption>,
    isSelected: (Int) -> Boolean,
    onToggle: (Int) -> Unit,
    customField: CatalogIdField? = null,
    onAddCustom: (CatalogIdField) -> Unit = {}
) {
    RailRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        // A lazy row clips its own content, so the chip the D-pad is on lost
        // its growth, its ring and its glow flat along the row's edges - the
        // LAST chip worst of all, because focus only reaches it once the row
        // has scrolled to its end and it is sitting flush against the cut.
        // The room goes INSIDE the clip and is cancelled just below it, which
        // leaves the row's left alignment exactly as it was.
        // See [KBFocusChipInset].
        contentPadding = PaddingValues(
            horizontal = KBFocusChipInset,
            vertical = 2.dp
        ),
        modifier = Modifier.offset(x = -KBFocusChipInset)
    ) {
        items(items = options, key = { it.id }) { option ->
            BuilderChip(
                label = option.label,
                selected = isSelected(option.id),
                onClick = { onToggle(option.id) }
            )
        }
        customField?.let { field ->
            item(key = "custom-id") {
                BuilderChip(
                    label = stringResource(R.string.addons_enter_an_id),
                    selected = false,
                    onClick = { onAddCustom(field) }
                )
            }
        }
    }
}

/** A horizontally scrolling row of multi-select code chips. */
@Composable
private fun CodeChipRow(
    options: List<CatalogCodeOption>,
    isSelected: (String) -> Boolean,
    onToggle: (String) -> Unit
) {
    RailRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        // A lazy row clips its own content, so the chip the D-pad is on lost
        // its growth, its ring and its glow flat along the row's edges - the
        // LAST chip worst of all, because focus only reaches it once the row
        // has scrolled to its end and it is sitting flush against the cut.
        // The room goes INSIDE the clip and is cancelled just below it, which
        // leaves the row's left alignment exactly as it was.
        // See [KBFocusChipInset].
        contentPadding = PaddingValues(
            horizontal = KBFocusChipInset,
            vertical = 2.dp
        ),
        modifier = Modifier.offset(x = -KBFocusChipInset)
    ) {
        items(items = options, key = { it.code }) { option ->
            BuilderChip(
                label = option.label,
                selected = isSelected(option.code),
                onClick = { onToggle(option.code) }
            )
        }
    }
}

/** A horizontally scrolling row of single-select chips. */
@Composable
private fun ChoiceRow(
    options: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    RailRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        // A lazy row clips its own content, so the chip the D-pad is on lost
        // its growth, its ring and its glow flat along the row's edges - the
        // LAST chip worst of all, because focus only reaches it once the row
        // has scrolled to its end and it is sitting flush against the cut.
        // The room goes INSIDE the clip and is cancelled just below it, which
        // leaves the row's left alignment exactly as it was.
        // See [KBFocusChipInset].
        contentPadding = PaddingValues(
            horizontal = KBFocusChipInset,
            vertical = 2.dp
        ),
        modifier = Modifier.offset(x = -KBFocusChipInset)
    ) {
        items(items = options, key = { it.first }) { (id, label) ->
            BuilderChip(
                label = label,
                selected = id == selectedId,
                onClick = { onSelect(id) }
            )
        }
    }
}

/**
 * A horizontally scrolling row of single-select numeric chips.
 *
 * A row that passes [customLabel] ends with one more chip that opens
 * [onCustom], which is the only way to reach a number the shipped chips do not
 * carry - the chip lists are a fixed vocabulary, the counts a viewer wants are
 * not.
 */
@Composable
private fun NumberChipRow(
    options: List<Int>,
    selected: Int,
    labelOf: (Int) -> String,
    onSelect: (Int) -> Unit,
    customLabel: String? = null,
    onCustom: (() -> Unit)? = null
) {
    RailRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        // A lazy row clips its own content, so the chip the D-pad is on lost
        // its growth, its ring and its glow flat along the row's edges - the
        // LAST chip worst of all, because focus only reaches it once the row
        // has scrolled to its end and it is sitting flush against the cut.
        // The room goes INSIDE the clip and is cancelled just below it, which
        // leaves the row's left alignment exactly as it was.
        // See [KBFocusChipInset].
        contentPadding = PaddingValues(
            horizontal = KBFocusChipInset,
            vertical = 2.dp
        ),
        modifier = Modifier.offset(x = -KBFocusChipInset)
    ) {
        items(items = options, key = { it }) { value ->
            BuilderChip(
                label = labelOf(value),
                selected = value == selected,
                onClick = { onSelect(value) }
            )
        }
        val label = customLabel
        val open = onCustom
        if (label != null && open != null) {
            item(key = "custom-number") {
                BuilderChip(label = label, selected = false, onClick = open)
            }
        }
    }
}

/**
 * The one chip the whole editor is built from.
 *
 * Selected state is drawn on the capsule itself (accent tint + accent border)
 * rather than only on focus, because a rule set is read at a glance: which
 * genres are on has to be visible while the D-pad is somewhere else.
 *
 * Focus draws the shared chip accent ring, glow and scale (see KBFocus* in the
 * theme), on top of that: this screen is nothing but rows of same-shaped
 * capsules and the D-pad is the only pointer, so a focused chip that only
 * changed its surface tint was impossible to pick out of a row of six. The ring
 * is what makes it findable.
 */
@Composable
private fun BuilderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var chipFocused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = Modifier.onFocusChanged {
            chipFocused = it.isFocused || it.hasFocus
        },
        shape = ClickableSurfaceDefaults.shape(shape = KBShapePill),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) {
                KBAccent.copy(alpha = 0.18f)
            } else {
                KBSurface.copy(alpha = 0.82f)
            },
            contentColor = KBTextHi,
            // A selected chip must not go ACCENT ON ACCENT while the D-pad is
            // on it: an accent label on the selected accent wash is one color
            // on one color, and the rule set the viewer is reading is exactly
            // the one they cannot read. Focus instead deepens the wash a step
            // and puts the label in the light tone, so the chip stays both
            // legible AND visibly selected (see BrowseCategoryTab, which fixes
            // the same thing the same way).
            focusedContainerColor = if (selected) {
                KBAccent.copy(alpha = 0.35f)
            } else {
                KBSurfaceRaised
            },
            focusedContentColor = KBTextHi,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBTextHi
        ),
        scale = ClickableSurfaceDefaults.scale(
            // The chip step of the shared focus scale: at 1.04 a capsule grew
            // 4%, which on a row of capsules reads as nothing.
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        ),
        border = ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(
                border = androidx.compose.foundation.BorderStroke(
                    width = 1.dp,
                    color = if (selected) KBAccent.copy(alpha = 0.35f) else Color.Transparent
                ),
                shape = KBShapePill
            ),
            // The border used to appear only when SELECTED, so the focused chip
            // and its unselected neighbours were told apart by a surface tint
            // alone.
            focusedBorder = androidx.tv.material3.Border(
                border = KBFocusBorder,
                shape = KBShapePill
            )
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = chipFocused,
                elevation = KBFocusGlowSmall
            )
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/**
 * The picked keyword chips, in their two lists, each removable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickedFilterRow(
    includeLabel: String,
    excludeLabel: String,
    includeIds: List<Int>,
    excludeIds: List<Int>,
    labelOf: (Int) -> String,
    onRemove: (Int, Boolean) -> Unit,
    emptyText: String = ""
) {
    if (includeIds.isEmpty() && excludeIds.isEmpty()) {
        Text(
            text = emptyText.ifBlank { stringResource(R.string.addons_no_keywords_picked) },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(includeLabel to includeIds, excludeLabel to excludeIds).forEach { (label, ids) ->
            if (ids.isEmpty()) return@forEach
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(74.dp)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ids.forEach { id ->
                        BuilderChip(
                            label = labelOf(id) + "  \u00d7",
                            selected = true,
                            onClick = { onRemove(id, label == includeLabel) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * The preview shelf, pinned under the header that fills it.
 *
 * PREVIEW is pressed in the header, so its result has to land where the viewer
 * is already looking. As the editor's last section it was decided correctly and
 * drawn invisibly: the press changed a row several screens below the fold, which
 * reads as a dead button AND as rules that return nothing. It is drawn by the
 * screen instead, above the editor's scroll, and it states how many titles came
 * back - so a run that returned nothing at all is told apart from one that never
 * ran.
 */
@Composable
private fun PreviewPanel(preview: CatalogBuilderViewModel.PreviewState) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KBShapeCard,
        colors = SurfaceDefaults.colors(
            containerColor = KBSurface.copy(alpha = 0.55f),
            contentColor = KBTextHi
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(12.dp)
                        .background(KBAccent, KBShapeSmall)
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = if (preview.items.isEmpty()) {
                        stringResource(R.string.addons_preview)
                    } else {
                        stringResource(R.string.addons_preview_titles_count, preview.items.size)
                    },
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            PreviewRow(preview = preview)
        }
    }
}

/** The preview shelf's content: what the current rules actually return. */
@Composable
private fun PreviewRow(preview: CatalogBuilderViewModel.PreviewState) {
    when {
        preview.loading -> Text(
            text = stringResource(R.string.addons_running_the_rules),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )

        preview.message != null -> Text(
            text = preview.message,
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )

        preview.items.isEmpty() -> Text(
            text = stringResource(R.string.addons_press_preview_to_see_what_these_rules),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )

        else -> {
            val context = LocalContext.current
            // The shelf's own room at both ends, inside the row's clip and
            // cancelled by the offset so the cards still line up with the
            // panel: a focused preview card was landing flush, its ring and
            // glow sheared along the row's edge (see [RailRow]).
            RailRow(
                contentPadding = PaddingValues(horizontal = KBFocusChipInset),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.offset(x = -KBFocusChipInset)
            ) {
                items(items = preview.items, key = { it.id }) { meta ->
                    PreviewCard(meta = meta, context = context)
                }
            }
        }
    }
}

@Composable
private fun PreviewCard(meta: MetaPreview, context: android.content.Context) {
    Column(modifier = Modifier.width(112.dp)) {
        Surface(
            shape = KBShapeSmall,
            colors = SurfaceDefaults.colors(containerColor = KBSurfaceRaised)
        ) {
            if (meta.poster != null) {
                AsyncImage(
                    model = remember(meta.poster) {
                        ImageRequest.Builder(context)
                            .data(meta.poster)
                            .crossfade(false)
                            // Batch E: small tile, dropped 8888+crossfade.
                            .allowRgb565(true)
                            .build()
                    },
                    contentDescription = meta.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(112.dp)
                        .height(168.dp)
                        .clip(KBShapeSmall)
                )
            } else {
                Box(
                    modifier = Modifier
                        .width(112.dp)
                        .height(168.dp)
                        .background(KBSurface)
                )
            }
        }
        // The shared caption block, not a hand-rolled title: a preview tile is
        // a poster surface like any other, and the hand-rolled line ignored the
        // Settings poster-title/year/rating switches.
        PosterCaptions(
            title = meta.name,
            year = meta.yearOrNull?.toString(),
            rating = meta.imdbRating?.toDoubleOrNull() ?: meta.tmdbRating,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/**
 * Icon button for the catalog rows. Disabled state is a dimmed, non-clickable
 * capsule rather than a hidden control, so the row's buttons never reflow.
 */
@Composable
private fun CatalogIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = KBTextHi
) {
    if (enabled) {
        KBCard(onClick = onClick) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(38.dp)
            ) {
                androidx.compose.material3.Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    } else {
        Surface(
            shape = KBShapeCard,
            colors = SurfaceDefaults.colors(
                containerColor = KBSurface.copy(alpha = 0.50f),
                contentColor = KBTextLo
            ),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                androidx.compose.material3.Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = KBTextLo,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * What an id looks like, said in the words of the row it lands in.
 *
 * The examples are read from the row's own chip list rather than written down
 * here, so a hint can never quote an id this build does not actually use.
 */
private fun customIdHint(resources: android.content.res.Resources, field: CatalogIdField): String = when (field) {
    CatalogIdField.SERVICES, CatalogIdField.EXCLUDE_SERVICES -> {
        val examples = CATALOG_SERVICE_OPTIONS.take(2)
            .joinToString(", ") { option -> "${option.label} ${option.id}" }
        resources.getString(R.string.addons_provider_ids_hint, examples)
    }

    CatalogIdField.NETWORKS, CatalogIdField.EXCLUDE_NETWORKS -> {
        val examples = CATALOG_NETWORK_OPTIONS.take(2)
            .joinToString(", ") { option -> "${option.label} ${option.id}" }
        resources.getString(R.string.addons_network_ids_hint, examples)
    }

    else -> resources.getString(R.string.addons_tmdb_ids_hint)
}

/**
 * The escape hatch from the chip vocabulary: type the TMDB id yourself.
 *
 * Every other control on this screen is a fixed list, and what a viewer wants
 * is often not on one - a regional streaming service, a studio from their own
 * country, a network added to TMDB after this build shipped. TMDB identify all
 * of them by a number, so the id is the honest way in; the dialog says which
 * filter it writes and what that filter's ids look like, because an id typed
 * into the wrong row is a rule that silently matches nothing.
 */
@Composable
private fun CustomIdDialog(
    field: CatalogIdField,
    onAdd: (List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val resources = androidx.compose.ui.platform.LocalResources.current
    var text by remember { mutableStateOf("") }
    val ids = parseCustomIds(text)
    val focusRequester = remember { FocusRequester() }

    // The field is the whole dialog, so it takes focus as the dialog opens:
    // there is no scrolling to do and the IME is the point.
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(640.dp)
                .background(KBSurface, KBShapeCard)
                .border(1.dp, KBAccent.copy(alpha = 0.38f), KBShapeCard)
                .padding(20.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_enter_an_id_1_value, field.label.uppercase()),
                color = KBAccentText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = customIdHint(resources, field),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(10.dp))
            KBTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = stringResource(R.string.addons_e_g_8_337),
                modifier = Modifier.fillMaxWidth(),
                focusRequester = focusRequester,
                onDone = { if (ids.isNotEmpty()) onAdd(ids) }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (ids.isEmpty()) {
                    stringResource(R.string.addons_no_ids_in_that_yet)
                } else {
                    stringResource(
                        R.string.addons_adds_ids,
                        ids.joinToString(", ") { id -> "#$id" }
                    )
                },
                color = if (ids.isEmpty()) KBTextLo else KBAccentText,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    label = stringResource(R.string.addons_add),
                    enabled = ids.isNotEmpty(),
                    onClick = { onAdd(ids) }
                )
                ActionButton(label = stringResource(R.string.action_cancel), onClick = onDismiss)
            }
        }
    }
}

/**
 * The way past the minimum-vote row's chip vocabulary: type the count you want.
 *
 * The chips are a short list (50, 200, 500, 1000) and the floor a viewer
 * actually wants is often a round number that is not on it - "2000+ votes"
 * drops the same obscure titles a high rating chip cannot. The typed value
 * lands on the SAME `voteCountGte` the chips write, so it is a rule like any
 * other: drawn as its own chip, and cleared by tapping "Any".
 */
@Composable
private fun CustomVoteCountDialog(
    initial: Int?,
    onSet: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    var text by remember {
        mutableStateOf(initial?.takeIf { it > 0 }?.toString().orEmpty())
    }
    val value = parseVoteCountInput(text)
    val focusRequester = remember { FocusRequester() }

    // The field is the whole dialog, so it takes focus as the dialog opens:
    // there is no scrolling to do and the IME is the point.
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(640.dp)
                .background(KBSurface, KBShapeCard)
                .border(1.dp, KBAccent.copy(alpha = 0.38f), KBShapeCard)
                .padding(20.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_minimum_votes_your_own),
                color = KBAccentText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.addons_tmdbs_vote_count_for_a_title_a),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(10.dp))
            KBTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = stringResource(R.string.addons_e_g_2500),
                modifier = Modifier.fillMaxWidth(),
                focusRequester = focusRequester,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                onDone = { value?.let(onSet) }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = value?.let {
                    stringResource(R.string.addons_titles_min_votes, it)
                } ?: stringResource(R.string.addons_type_positive_votes),
                color = if (value == null) KBTextLo else KBAccentText,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    label = stringResource(R.string.profile_edit_set),
                    enabled = value != null,
                    onClick = { value?.let(onSet) }
                )
                ActionButton(label = stringResource(R.string.action_cancel), onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun ConfirmDeleteDialog(
    name: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(520.dp)
                .background(KBSurface, KBShapeCard)
                .border(1.dp, KBDanger.copy(alpha = 0.45f), KBShapeCard)
                .padding(20.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_delete_catalog),
                color = KBDanger,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.addons_remove_catalog_confirm, name),
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(label = stringResource(R.string.action_delete), onClick = onConfirm)
                ActionButton(label = stringResource(R.string.action_cancel), onClick = onDismiss)
            }
        }
    }
}
