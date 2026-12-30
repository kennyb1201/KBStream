package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.CatalogConfiguration
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.BillboardTrailerMode
import com.kennyb1201.kbstream.ui.addons.AddonsViewModel
import com.kennyb1201.kbstream.ui.addons.HomeRailManagerRow
import com.kennyb1201.kbstream.ui.addons.homeRailManagerRows
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBPasteChip
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.home.BILLBOARD_DEFAULT_FEED_LABEL
import com.kennyb1201.kbstream.ui.home.billboardCycleLabel
import com.kennyb1201.kbstream.ui.home.billboardTrailerModeLabel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/*
 * The Home rail manager, for a finger: one list of every rail Home draws, in
 * the merged order, with the same controls the TV dialog offers.
 *
 * The rows come from [homeRailManagerRows] - the same function the TV dialog
 * calls - so a phone manager lists exactly what a TV manager lists, in the same
 * order, with the same "would this press move it?" answers. What is gone is the
 * focus plumbing: there is no D-pad to restore, and a row that rebuilds after a
 * move simply re-renders where it landed.
 *
 * Actions per row: HIDE/SHOW, PIN (collections and browse rails), the same four
 * reorder stops the TV draws (very top, up, down, very bottom, disabled where a
 * press would change nothing), and RENAME for a built-in or a catalog. A hidden
 * rail shows only SHOW, as on TV.
 *
 * The Library lists pinned to Home are appended after the arranged rails, as in
 * the TV manager, and carry the three operations a pin has: the arrows rewrite
 * the pins' order, RENAME rewrites the pin's stored name (which IS the rail's
 * heading) and REMOVE unpins by stored key. No HIDE: the pins blob has no hidden
 * flag, and unpinning dressed as "hidden" would be a different promise.
 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeManagerDialogMobile(
    configurations: List<CatalogConfiguration>,
    collectionsState: AddonsViewModel.CollectionUiState,
    homeOrderVersion: Int,
    kidsMaxAge: Int?,
    isGuest: Boolean,
    collectionUrlInput: String,
    onCollectionUrlChange: (String) -> Unit,
    onImportCollectionUrl: () -> Unit,
    onPickCollectionFile: () -> Unit,
    onRemoveCollectionProfile: (String) -> Unit,
    onToggle: (CatalogConfiguration, Boolean) -> Unit,
    onToggleAll: (Boolean) -> Unit,
    onCatalogMove: (CatalogConfiguration, Int) -> Unit,
    onCollectionPin: (String) -> Unit,
    onCollectionHide: (String) -> Unit,
    onCollectionMove: (String, Int) -> Unit,
    onBuiltinHide: (String) -> Unit,
    onBuiltinMove: (String, Int) -> Unit,
    onBuiltinRename: (String) -> Unit,
    onRename: (CatalogConfiguration) -> Unit,
    /**
     * The Library lists pinned to Home, in pin order - the same rows the TV
     * dialog appends at the end (see [homeRailManagerRows]).
     */
    libraryPins: List<LibraryHomeRailPin> = emptyList(),
    /** A library row's arrow: rewrites the pins' order, not the arrangement's. */
    onLibraryMove: (LibraryHomeRailPin, Int) -> Unit = { _, _ -> },
    /** A library row's rename: rewrites the pin's stored name, which titles the rail. */
    onLibraryRename: (LibraryHomeRailPin) -> Unit = {},
    /** A library row's remove: unpins it, whether or not its list still loads. */
    onLibraryRemove: (LibraryHomeRailPin) -> Unit = {},
    onResetArrangement: () -> Unit = {},
    onDismiss: () -> Unit
) {
    // Same merge the TV dialog draws, from the same function - and on the same
    // keys, pins included: a pin is its own blob and nothing here bumps when one
    // is added, moved, renamed or removed, so leaving it out of the keys would
    // leave a newly pinned list invisible until something else rebuilt the
    // dialog.
    val managerContext = LocalContext.current
    val managerResources = androidx.compose.ui.platform.LocalResources.current
    val rows = remember(configurations, collectionsState, homeOrderVersion, libraryPins, managerContext) {
        homeRailManagerRows(
            configurations = configurations,
            collectionsState = collectionsState,
            kidsMaxAge = kidsMaxAge,
            isGuest = isGuest,
            libraryPins = libraryPins,
            context = managerContext
        )
    }
    val visibleRows = rows.filter { !it.isHidden }
    val hiddenRows = rows.filter { it.isHidden }
    val allCatalogsVisible = configurations.all { it.catalog.showOnHome }

    // Collapsed on open, every time, first run included - the same rule as the
    // TV dialog: the arrangement owns the space and the URL field is one press
    // away behind IMPORT (field 2026-10-28).
    var importExpanded by remember { mutableStateOf(false) }
    var pendingRemoveUrl by remember { mutableStateOf<String?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val managerView = androidx.compose.ui.platform.LocalView.current

    fun move(row: HomeRailManagerRow, delta: Int) {
        val fromIndex = visibleRows.indexOfFirst { it.key == row.key }
        when {
            // A Library row's arrows move the PIN, not an arrangement slot: its
            // position on Home is the pin's order at the end of the column.
            row.isLibraryRail -> row.libraryPin?.let { pin -> onLibraryMove(pin, delta) }
            row.isBuiltinRail -> onBuiltinMove(row.key, delta)
            row.isCollection -> onCollectionMove(row.key, delta)
            else -> row.config?.let { onCatalogMove(it, delta) }
        }
        if (fromIndex >= 0) {
            val destinationIndex = when (delta) {
                Int.MIN_VALUE -> 0
                Int.MAX_VALUE -> (visibleRows.size - 1).coerceAtLeast(0)
                else -> (fromIndex + delta).coerceIn(0, (visibleRows.size - 1).coerceAtLeast(0))
            }
            runCatching {
                managerView.announceForAccessibility(
                    managerResources.getString(
                        R.string.home_manager_moved,
                        row.title,
                        destinationIndex + 1
                    )
                )
            }
        }
    }

    fun toggle(row: HomeRailManagerRow) {
        when {
            // A Library rail has no hidden state (the pins blob has none), so
            // its row offers REMOVE instead of a toggle - see the row below.
            row.isLibraryRail -> Unit
            row.isBuiltinRail -> onBuiltinHide(row.key)
            row.isCollection -> onCollectionHide(row.collectionKey.orEmpty())
            else -> row.config?.let { onToggle(it, !it.catalog.showOnHome) }
        }
    }

    if (showResetConfirm) {
        Dialog(onDismissRequest = { showResetConfirm = false }) {
            KBDialogPanel(
                title = stringResource(R.string.home_manager_reset_arrangement_confirm)
            ) {
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showResetConfirm = false }
                )
                KBButton(
                    label = stringResource(R.string.home_manager_reset_arrangement),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        showResetConfirm = false
                        onResetArrangement()
                    }
                )
            }
        }
        return
    }

    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.addons_home_manager),
            subtitle = stringResource(R.string.addons_arrange_the_rails_on_home_changes_are),
            fillHeight = true
        ) {
            val listState = rememberLazyListState()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                KBButton(label = stringResource(R.string.action_done), onClick = onDismiss)
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                item(key = "actions") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (configurations.isNotEmpty()) {
                            // The same label rule as the TV dialog: this press only ever
                            // touched add-on catalogs, so it says so instead of promising
                            // the whole rail list (see AddonsHomeManagerDialog).
                            KBButton(
                                label = if (allCatalogsVisible) {
                                    stringResource(R.string.addons_hide_all_catalogs)
                                } else {
                                    stringResource(R.string.addons_show_all_catalogs)
                                },
                                onClick = { onToggleAll(!allCatalogsVisible) }
                            )
                        }
                        KBButton(
                            label = if (importExpanded) stringResource(R.string.addons_close_import) else stringResource(R.string.action_import),
                            onClick = { importExpanded = !importExpanded }
                        )
                        KBButton(
                            label = stringResource(R.string.home_manager_reset_arrangement),
                            onClick = { showResetConfirm = true }
                        )
                    }
                }

                if (importExpanded) {
                    item(key = "import") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            KBTextField(
                                value = collectionUrlInput,
                                onValueChange = onCollectionUrlChange,
                                placeholder = stringResource(R.string.addons_https_kb_collections_json),
                                modifier = Modifier.fillMaxWidth(),
                                onDone = onImportCollectionUrl
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                KBPasteChip(onPaste = onCollectionUrlChange)
                                KBButton(label = stringResource(R.string.addons_add), onClick = onImportCollectionUrl)
                                KBButton(label = stringResource(R.string.addons_file), onClick = onPickCollectionFile)
                            }
                            if (collectionsState.profileUrls.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.addons_imported_sources_tap_one_to_remove_it),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                    items(
                        items = collectionsState.profileUrls,
                        key = { url -> "source:$url" }
                    ) { url ->
                        val isFile = url.startsWith("local:")
                        KBButton(
                            label = (if (isFile) "FILE · " else "") +
                                url.substringAfterLast('/').ifBlank { url },
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { pendingRemoveUrl = url }
                        )
                    }
                }

                // Import feedback never hides behind the section that produced it.
                collectionsState.statusMessage?.let { message ->
                    item(key = "status") {
                        Text(
                            text = message,
                            color = if (message.startsWith(stringResource(R.string.addons_import_failed))) KBTextLo else KBAccentText,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                item(key = "count") {
                    Text(
                        text = stringResource(
                            R.string.addons_on_home_rails_count,
                            visibleRows.size
                        ) + if (hiddenRows.isNotEmpty()) {
                            stringResource(R.string.addons_hidden_count_suffix, hiddenRows.size)
                        } else {
                            ""
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                itemsIndexed(items = visibleRows, key = { _, row -> row.key }) { index, row ->
                    ManagerRowMobile(
                        row = row,
                        position = index,
                        onToggle = { toggle(row) },
                        onPin = {
                            if (row.isCollection) {
                                onCollectionPin(row.collectionKey.orEmpty())
                            }
                        },
                        onMove = { delta -> move(row, delta) },
                        onRename = {
                            when {
                                // A Library rail's heading IS its pin's stored
                                // name, so the same rename button edits the pin
                                // rather than an arrangement title override.
                                row.isLibraryRail ->
                                    row.libraryPin?.let(onLibraryRename)
                                row.isBuiltinRail -> onBuiltinRename(row.key)
                                !row.isCollection -> row.config?.let { onRename(it) }
                            }
                        },
                        onRemove = { row.libraryPin?.let(onLibraryRemove) }
                    )
                }

                if (hiddenRows.isNotEmpty()) {
                    item(key = "hidden_header") {
                        Text(
                            text = stringResource(R.string.addons_hidden_from_home_press_show_to_bring),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                        )
                    }
                    items(
                        items = hiddenRows,
                        key = { row -> "hidden:${row.key}" }
                    ) { row ->
                        ManagerRowMobile(
                            row = row,
                            position = -1,
                            isHiddenSection = true,
                            onToggle = { toggle(row) },
                            onPin = {},
                            onMove = {},
                            onRename = {}
                        )
                    }
                }

                item(key = "billboard") {
                    BillboardSectionMobile(rows = rows)
                }
            }
        }
    }

    pendingRemoveUrl?.let { url ->
        ConfirmRemoveCollectionDialogMobile(
            url = url,
            onDismiss = { pendingRemoveUrl = null },
            onConfirm = {
                pendingRemoveUrl = null
                onRemoveCollectionProfile(url)
            }
        )
    }
}

/**
 * The billboard's own controls, at the top of the Home manager.
 *
 * The billboard is a phone-only surface, so its prefs are DEVICE-LOCAL (see
 * AppPreferences' billboard section and PrefsPayloadBuilder's exclusion list)
 * and are written straight from here rather than through the manager's rail
 * callbacks - none of them arranges a rail. Every write ticks the display
 * revision, which is how the open Home behind this dialog repaints.
 *
 * The trailer delay and mute live here beside the mode (spec 2026-12-17): the
 * billboard borrows nothing from the hero or Detail prefs. There is no separate
 * autoplay pref - AUTO is the autoplay decision, OFF and MANUAL are the off
 * switches.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BillboardSectionMobile(rows: List<HomeRailManagerRow>) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(AppPreferences.getHomeBillboardEnabled(context)) }
    var feeds by remember { mutableStateOf(AppPreferences.getHomeBillboardFeeds(context)) }
    var cycleMs by remember {
        mutableLongStateOf(AppPreferences.getHomeBillboardCycleMs(context))
    }
    var trailerMode by remember {
        mutableStateOf(AppPreferences.getHomeBillboardTrailerMode(context))
    }
    var trailerDelayMs by remember {
        mutableLongStateOf(AppPreferences.getHomeBillboardTrailerDelayMs(context))
    }
    var trailerMuted by remember {
        mutableStateOf(AppPreferences.getHomeBillboardTrailerMuted(context))
    }

    // Collapsed on open, every time, first run included - the rule the IMPORT
    // block above already follows. The chip list is the long thing in this
    // section (one chip per catalog), and expanded it pushed HOLD and TRAILER
    // below the fold, so much so that the billboard's own settings were
    // reported missing (field 2026-10-30). Dialog-local, not a pref.
    var feedsExpanded by remember { mutableStateOf(false) }

    /**
     * Writes a selection, with the picker's one invariant: it never represents
     * an EMPTY feed, so deselecting everything restores the default.
     */
    fun writeFeeds(next: List<String>) {
        // The shared rule, so the phone and the TV write the same list: the
        // excluded progress rails are dropped and an empty pick is the default
        // selection rather than an empty feed.
        val normalized = com.kennyb1201.kbstream.ui.home.normalizeBillboardFeeds(next)
        feeds = normalized
        AppPreferences.setHomeBillboardFeeds(context, normalized)
    }

    fun toggleFeed(key: String) {
        writeFeeds(if (key in feeds) feeds - key else feeds + key)
    }

    // The catalogs this manager lists that can FEED the billboard: the built-ins
    // it draws itself, the add-on catalogs and the built catalogs. Collections
    // and browse rows are left out because they carry no catalog items - a
    // collection is a shelf of folders and a browse row is a set of shortcuts,
    // so neither can name a title to put in the hero.
    val feedRows = remember(rows) {
        rows
            .filter { row -> row.config != null || row.isBuiltinRail }
            // Continue Watching and Upcoming are progress rails, not catalogs: a
            // billboard built from them cycles what is half-watched. Neither
            // picker offers them any more (see BILLBOARD_EXCLUDED_FEED_KEYS).
            .filter { row -> com.kennyb1201.kbstream.ui.home.billboardFeedOffered(row.key) }
            .distinctBy { it.key }
    }

    // What a collapsed FEED says about itself, in the same short names its
    // chips carry, so a single pick is named rather than counted.
    val feedTitles = remember(feedRows) {
        feedRows.associate { row -> row.key to shortFeedLabel(row.title) }
    }
    val feedSummary = billboardFeedSummary(feeds = feeds, feedTitles = feedTitles)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .kbPillPanel(KBShapeRow)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.addons_billboard),
            color = KBTextHi,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = stringResource(R.string.addons_the_cycling_hero_at_the_top_of),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TouchChoiceChip(
                label = stringResource(R.string.autoplay_addons_on),
                selected = enabled,
                onClick = {
                    enabled = true
                    AppPreferences.setHomeBillboardEnabled(context, true)
                }
            )
            TouchChoiceChip(
                label = stringResource(R.string.autoplay_addons_off),
                selected = !enabled,
                onClick = {
                    enabled = false
                    AppPreferences.setHomeBillboardEnabled(context, false)
                }
            )
        }

        // The header stays, the chips fold away behind it: the summary above
        // says what is merged, and HOLD and TRAILER are the next thing down
        // instead of the far side of the catalog list.
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                RowLabelMobile(feedSummary)
                Text(
                    text = stringResource(R.string.addons_pick_several_to_merge_them_in_this),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            ManagerActionMobile(
                label = if (feedsExpanded) stringResource(R.string.addons_close_feeds) else stringResource(R.string.addons_pick_feeds),
                onClick = { feedsExpanded = !feedsExpanded }
            )
        }
        if (feedsExpanded) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TouchChoiceChip(
                    label = orderLabel(
                        feeds.indexOf(AppPreferences.BILLBOARD_TRENDING_DAY_FEED),
                        BILLBOARD_DEFAULT_FEED_LABEL
                    ),
                    selected = AppPreferences.BILLBOARD_TRENDING_DAY_FEED in feeds,
                    onClick = { toggleFeed(AppPreferences.BILLBOARD_TRENDING_DAY_FEED) }
                )
                feedRows.forEach { row ->
                    TouchChoiceChip(
                        label = orderLabel(feeds.indexOf(row.key), shortFeedLabel(row.title)),
                        selected = row.key in feeds,
                        onClick = { toggleFeed(row.key) }
                    )
                }
            }
        }

        RowLabelMobile("HOLD — how long each page stays up")
        Text(
            text = stringResource(R.string.addons_this_phone_only),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppPreferences.BILLBOARD_CYCLE_OPTIONS_MS.forEach { option ->
                TouchChoiceChip(
                    label = billboardCycleLabel(option),
                    selected = cycleMs == option,
                    onClick = {
                        cycleMs = option
                        AppPreferences.setHomeBillboardCycleMs(context, option)
                    }
                )
            }
        }

        RowLabelMobile("TRAILER")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BillboardTrailerMode.entries.forEach { mode ->
                TouchChoiceChip(
                    label = billboardTrailerModeLabel(mode),
                    selected = trailerMode == mode,
                    onClick = {
                        trailerMode = mode
                        AppPreferences.setHomeBillboardTrailerMode(context, mode)
                    }
                )
            }
        }

        val delayEnabled = trailerMode == BillboardTrailerMode.AUTO
        val delayDim = if (delayEnabled) 1f else 0.35f
        RowLabelMobile("TRAILER DELAY — how long a page settles before its trailer starts")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.alpha(delayDim)
        ) {
            AppPreferences.HERO_TRAILER_DELAY_OPTIONS_MS.forEach { ms ->
                TouchChoiceChip(
                    label = AppPreferences.heroTrailerDelayLabel(ms),
                    selected = delayEnabled && trailerDelayMs == ms,
                    onClick = {
                        if (delayEnabled) {
                            trailerDelayMs = ms
                            AppPreferences.setHomeBillboardTrailerDelayMs(context, ms)
                        }
                    }
                )
            }
        }
        SettingsToggleMobile(
            label = stringResource(R.string.settings_mute_billboard_trailer),
            description = stringResource(R.string.settings_play_billboard_trailers_without_sound),
            checked = trailerMuted,
            onChange = {
                trailerMuted = it
                AppPreferences.setHomeBillboardTrailerMuted(context, it)
            }
        )
    }
}

/**
 * The FEED block's state in one line, so a collapsed section still says what is
 * merged without being expanded: several picks are counted, a single pick is
 * named - the trending-day default the way its chip names it, any other feed
 * through its own short chip name, and "1 selected" for a key this manager no
 * longer lists (a feed whose catalog was removed).
 */
internal fun billboardFeedSummary(feeds: List<String>, feedTitles: Map<String, String>): String {
    if (feeds.size != 1) return "FEED — ${feeds.size} selected"
    val only = feeds.first()
    val title = if (only == AppPreferences.BILLBOARD_TRENDING_DAY_FEED) {
        BILLBOARD_DEFAULT_FEED_LABEL
    } else {
        feedTitles[only]
    }
    return "FEED — ${title ?: "1 selected"}"
}

/** A small caption above one row of billboard chips. */
@Composable
private fun RowLabelMobile(text: String) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold
    )
}

/**
 * A feed chip's label: the merge position when it is picked, so the order the
 * items will be concatenated in is visible (and changeable - deselect and
 * re-pick to move a feed later).
 */
private fun orderLabel(index: Int, title: String): String =
    if (index < 0) title else "${index + 1} · $title"

/**
 * A rail's name at chip width: long catalog names are cut here rather than
 * pushing the chip past the dialog's edge (the chip does not wrap).
 */
private fun shortFeedLabel(title: String): String =
    com.kennyb1201.kbstream.ui.home.billboardFeedLabel(title)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManagerRowMobile(
    row: HomeRailManagerRow,
    position: Int,
    isHiddenSection: Boolean = false,
    onToggle: () -> Unit,
    onPin: () -> Unit,
    onMove: (Int) -> Unit,
    onRename: () -> Unit,
    /** Only a Library row draws this: a pin is removed here, never hidden. */
    onRemove: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .kbPillPanel(KBShapeRow)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.width(30.dp)
            ) {
                Text(
                    text = if (position >= 0) (position + 1).toString() else "—",
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .background(com.kennyb1201.kbstream.ui.theme.KBPillSurface, KBShapePill)
                        .border(1.dp, com.kennyb1201.kbstream.ui.theme.KBHairline, KBShapePill)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            RailKindChipMobile(
                isCollection = row.isCollection,
                isBrowseRow = row.isBrowseRail,
                isBuiltinRow = row.isBuiltinRail,
                isCustomCatalogRow = row.isCustomCatalog,
                isLibraryRow = row.isLibraryRail
            )
            if (row.isPinned) {
                Text(
                    text = stringResource(R.string.addons_pinned),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .background(KBAccent.copy(alpha = 0.16f), KBShapePill)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Text(
                text = row.title,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp, end = 6.dp)
            )
            // A Library rail has no hide: the pins blob has no hidden flag and
            // hiding must not be smuggled in as an unpin, so the press a viewer
            // wants there is REMOVE (line 2), not a toggle that would unpin the
            // rail while calling itself "hidden" - the TV row's rule.
            if (!row.isLibraryRail) {
                ManagerActionMobile(
                    label = if (isHiddenSection) stringResource(R.string.settings_show) else stringResource(R.string.guide_hide),
                    accent = isHiddenSection,
                    onClick = onToggle
                )
            }
        }

        Text(
            text = row.subtitle,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 22.dp, top = 3.dp)
        )

        // A rail that is not on Home has no slot to reorder, no name in the
        // rails list to rename and no placement to pin, so it shows none of
        // these - the same rule the TV row follows.
        if (!isHiddenSection) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(start = 22.dp, top = 6.dp)
            ) {
                if (row.isLibraryRail) {
                    // The pin's own two writes: its stored name (the rail's
                    // heading) and its removal. REMOVE works on the stored key,
                    // so a ghost rail - a renamed list's stale pin, with no
                    // Library row of its own - is removable whether or not its
                    // list still resolves.
                    ManagerActionMobile(label = stringResource(R.string.addons_rename), onClick = onRename)
                    ManagerActionMobile(
                        label = stringResource(R.string.action_remove),
                        accent = true,
                        onClick = onRemove
                    )
                } else if (row.isCollection) {
                    ManagerActionMobile(
                        label = if (row.isPinned) stringResource(R.string.addons_unpin) else stringResource(R.string.profile_edit_pin_placeholder),
                        accent = row.isPinned,
                        onClick = onPin
                    )
                } else if (row.isBuiltinRail) {
                    ManagerActionMobile(label = stringResource(R.string.addons_rename), onClick = onRename)
                } else if (row.config != null) {
                    ManagerActionMobile(label = stringResource(R.string.addons_rename), onClick = onRename)
                }
                // The TV row's icons, at a finger's size: the same glyphs
                // mean the same four stops, so a viewer who knows one screen
                // knows the other.
                val pinned = row.isCollection
                ManagerActionMobile(
                    icon = Icons.Filled.KeyboardDoubleArrowUp,
                    contentDescription = if (pinned) {
                        stringResource(R.string.addons_pin_and_move_to_the_top)
                    } else {
                        stringResource(R.string.addons_move_to_the_top_of_the_list)
                    },
                    enabled = row.canMoveTop,
                    onClick = { onMove(Int.MIN_VALUE) }
                )
                ManagerActionMobile(
                    icon = Icons.Filled.ArrowUpward,
                    contentDescription = stringResource(R.string.addons_move_up_one),
                    enabled = row.canMoveUp,
                    onClick = { onMove(-1) }
                )
                ManagerActionMobile(
                    icon = Icons.Filled.ArrowDownward,
                    contentDescription = stringResource(R.string.addons_move_down_one),
                    enabled = row.canMoveDown,
                    onClick = { onMove(+1) }
                )
                ManagerActionMobile(
                    icon = Icons.Filled.KeyboardDoubleArrowDown,
                    contentDescription = if (pinned) {
                        stringResource(R.string.addons_unpin_and_move_to_the_bottom)
                    } else {
                        stringResource(R.string.addons_move_to_the_bottom_of_the_list)
                    },
                    enabled = row.canMoveBottom,
                    onClick = { onMove(Int.MAX_VALUE) }
                )
            }
        }
    }
}

/**
 * One chip-sized action. 48dp tall because this is a finger target, unlike
 * the TV row's 38dp remote targets; the label chips are wider so RENAME and
 * SHOW are never clipped.
 */
@Composable
private fun ManagerActionMobile(
    label: String? = null,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    enabled: Boolean = true,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val tint = when {
        !enabled -> KBTextLo
        accent -> KBAccentText
        else -> KBTextHi
    }
    KBCard(
        onClick = {
            if (enabled) onClick()
        },
        shape = KBShapePill,
        modifier = Modifier
            .height(48.dp)
            .semantics { if (!enabled) disabled() }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(48.dp)
                .then(
                    if (icon != null) Modifier.width(48.dp)
                    else Modifier.padding(horizontal = 12.dp)
                )
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text(
                    text = label.orEmpty(),
                    color = tint,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun RailKindChipMobile(
    isCollection: Boolean,
    isBrowseRow: Boolean = false,
    isBuiltinRow: Boolean = false,
    isCustomCatalogRow: Boolean = false,
    isLibraryRow: Boolean = false
) {
    Text(
        text = when {
            isLibraryRow -> stringResource(R.string.addons_library)
            isCustomCatalogRow -> stringResource(R.string.addons_custom_2)
            isBuiltinRow -> stringResource(R.string.addons_built_in)
            isBrowseRow -> stringResource(R.string.addons_browse)
            isCollection -> stringResource(R.string.addons_collection)
            else -> stringResource(R.string.addons_catalog_singular)
        },
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = if (isCollection) KBAccentText else KBTextLo,
        modifier = Modifier
            .background(
                if (isCollection) KBAccent.copy(alpha = 0.22f) else KBSurfaceRaised,
                KBShapePill
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/**
 * The rename form, used for both a built-in rail's title override and an
 * add-on catalog's custom name - the same two things the TV dialog's one form
 * edits, so the wording of the buttons is the same.
 */
@Composable
internal fun RenameRailDialogMobile(
    heading: String,
    currentName: String,
    hasCustomName: Boolean,
    onNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = heading,
            subtitle = stringResource(R.string.addons_change_the_rail_name_shown_on_home)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                KBTextField(
                    value = currentName,
                    onValueChange = onNameChange,
                    placeholder = stringResource(R.string.addons_rail_name),
                    modifier = Modifier.fillMaxWidth(),
                    onDone = onSave
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KBButton(
                    label = stringResource(R.string.action_save),
                    enabled = currentName.trim().isNotEmpty(),
                    onClick = onSave
                )
                if (hasCustomName) {
                    KBButton(label = stringResource(R.string.addons_reset_name), onClick = onReset)
                }
                KBButton(label = stringResource(R.string.action_cancel), onClick = onDismiss)
            }
        }
    }
}

/** Removing an imported collection source is destructive, so it is confirmed. */
@Composable
internal fun ConfirmRemoveCollectionDialogMobile(
    url: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(R.string.addons_remove_collection_source)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(
                        R.string.addons_remove_collection_confirm,
                        url.substringAfterLast('/').ifBlank { url }
                    ),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss
                )
                KBButton(
                    label = stringResource(R.string.action_remove),
                    danger = true,
                    modifier = Modifier.weight(1f),
                    onClick = onConfirm
                )
            }
        }
    }
}
