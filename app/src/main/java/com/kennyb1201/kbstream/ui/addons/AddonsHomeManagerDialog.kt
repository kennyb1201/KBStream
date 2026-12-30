package com.kennyb1201.kbstream.ui.addons

/**
 * The "HOME MANAGER" dialog: one merged list of the rails Home renders —
 * KB collections and addon catalogs interleaved — with the reorder, pin,
 * hide/show and rename controls for each.
 *
 * Split out of AddonsScreen.kt. Both halves are now small enough that an
 * editor can rewrite them; more importantly the cut is at a real seam: this
 * cluster only touches the screen through the three `internal` composables
 * the screen calls ([CatalogManagerDialog], [ConfirmRemoveCollectionDialog],
 * [RenameCatalogDialog]) and the one it borrows back ([UrlField]), so nothing
 * private crosses the boundary.
 */

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowUp
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.data.addon.CatalogConfiguration
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBPasteChip
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapeChip
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * Per-row focus anchors for the catalog manager dialog. Reordering a row
 * recomposes it under a new item key (often off-screen), which disposes the
 * focused button and throws D-pad focus back at the dialog header. After a
 * move we scroll to the row's new index and re-focus the SAME button there.
 */
private class CatalogRowFocus {
    enum class Slot { TOGGLE, PIN, TOP, UP, DOWN, BOTTOM, REMOVE }

    val toggle = FocusRequester()
    val pin = FocusRequester()
    val top = FocusRequester()
    val up = FocusRequester()
    val down = FocusRequester()
    val bottom = FocusRequester()

    /** The remove button a Library row carries (see [HomeRailManagerRow.isLibraryRail]). */
    val remove = FocusRequester()

    fun of(slot: Slot): FocusRequester? = when (slot) {
        Slot.TOGGLE -> toggle
        Slot.PIN -> pin
        Slot.TOP -> top
        Slot.UP -> up
        Slot.DOWN -> down
        Slot.BOTTOM -> bottom
        Slot.REMOVE -> remove
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogManagerDialog(
    configurations: List<CatalogConfiguration>,
    collectionsState: com.kennyb1201.kbstream.ui.addons.AddonsViewModel.CollectionUiState,
    homeOrderVersion: Int,
    /**
     * The active profile's Kids Mode ceiling (null = off). A kids profile
     * does not draw the two "Top ... Today" built-ins - Home swaps them for
     * the ceiling-filtered kids rails - so this list leaves them out too (see
     * KBHomeOrderPrefs.builtinKeysFor): a row a kid can neither see nor
     * arrange is a row that only misfires.
     */
    kidsMaxAge: Int?,
    /**
     * Whether the active profile is the guest profile, whose Home carries the
     * app's own guest rails after the Top Today rows (see
     * KBHomeOrderPrefs.GUEST_BUILTIN_KEYS). They are built-in rows here for the
     * same reason the kids rails are: they are rows this app fetches and names
     * itself, so without a built-in key there is no row to move or rename.
     */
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
     * The Library lists pinned to Home, in pin order (empty on a surface that
     * does not manage them - see [homeRailManagerRows]).
     */
    libraryPins: List<com.kennyb1201.kbstream.data.library.LibraryHomeRailPin> =
        emptyList(),
    /** A library row's arrow: rewrites the pins' order, not the arrangement's. */
    onLibraryMove: (
        com.kennyb1201.kbstream.data.library.LibraryHomeRailPin,
        Int
    ) -> Unit = { _, _ -> },
    /** A library row's rename: rewrites the pin's stored name, which titles the rail. */
    onLibraryRename:
        (com.kennyb1201.kbstream.data.library.LibraryHomeRailPin) -> Unit = {},
    /** A library row's remove: unpins it, whether or not its list still loads. */
    onLibraryRemove:
        (com.kennyb1201.kbstream.data.library.LibraryHomeRailPin) -> Unit = {},
    onResetArrangement: () -> Unit = {},
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    // Focus pinning for reorder/hide/show: any action that rebuilds the row
    // list disposes the focused button and throws D-pad focus at the dialog
    // header. The action handlers pin a (row key, button) target first; the
    // LaunchedEffect below scrolls to wherever that row landed (visible or
    // hidden section) and re-focuses the SAME button, so repeated presses
    // just keep working. If that
    // button is disabled at its new position, fall back to the row's
    // toggle card.
    val listState = rememberLazyListState()
    val rowRequesters = remember { mutableMapOf<String, CatalogRowFocus>() }
    // Focus restore target: the ROW KEY (not index — keys survive the list
    // rebuilds that moves/hides/shows cause) plus which button in the row.
    var pendingFocus by remember {
        mutableStateOf<Pair<String, CatalogRowFocus.Slot>?>(null)
    }
    // Retry bookkeeping: a target row can land a state-change late (the
    // collection slice reloads asynchronously). Keep the pending target and
    // retry on the next state change instead of dropping focus to the top.
    var pendingFocusAttempts by remember { mutableStateOf(0) }

    // The import block is COLLAPSED on open, every time, first run included:
    // the arrangement — the reason this dialog exists — owns the space, and the
    // URL field is one press away behind IMPORT COLLECTIONS (field 2026-10-28).
    // It used to open itself on a first run, which put a text field and a paste
    // chip at the top of a manager nobody had imported anything into yet.
    var importExpanded by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val managerView = androidx.compose.ui.platform.LocalView.current

    // One flat list: addon catalog rows first-class alongside collection
    // rows, arranged by the merged home order the ViewModel owns.
    // Derived by [homeRailManagerRows] rather than inline: the phone manager
    // draws the same rows from the same function, so the two screens cannot
    // disagree about a row, its order, or whether an arrow would move it.
    val managerContext = androidx.compose.ui.platform.LocalContext.current
    val managerResources = androidx.compose.ui.platform.LocalResources.current
    val rows: List<HomeRailManagerRow> =
        remember(configurations, collectionsState, homeOrderVersion, libraryPins, managerContext) {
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
    val statusVisible = collectionsState.statusMessage != null
    val prefixCount = 2 + (if (importExpanded) 1 else 0) + (if (statusVisible) 1 else 0)

    fun moveRow(row: HomeRailManagerRow, slot: CatalogRowFocus.Slot, delta: Int) {
        val fromIndex = visibleRows.indexOfFirst { it.key == row.key }
        if (fromIndex < 0) return
        // Arrange focus restore FIRST: the ViewModel write rebuilds the row
        // list. Restore targets the moved row itself (it lands at a new
        // index; the key-based restore finds it there).
        pendingFocus = row.key to slot
        when {
            // A Library row's arrows move the PIN, not an arrangement slot: its
            // position on Home is the pin's order at the end of the column.
            row.isLibraryRail -> row.libraryPin?.let { pin -> onLibraryMove(pin, delta) }
            row.isBuiltinRail -> onBuiltinMove(row.key, delta)
            row.isCollection -> onCollectionMove(row.key, delta)
            else -> row.config?.let { onCatalogMove(it, delta) }
        }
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

    /**
     * Remove a Library row, keeping focus in the list.
     *
     * The row leaves the dialog on the press (its pin is gone), which disposes
     * the focused button; parking on the next row's toggle first is the same
     * thing [hideRowKeepFocus] does for a hidden rail. Removing is the only way
     * a ghost pin goes: the list it names has no Library row to offer Remove,
     * and hiding is not offered for a Library rail (the blob has no hidden
     * flag, and hiding must not be smuggled in as an unpin).
     */
    fun removeLibraryRow(row: HomeRailManagerRow) {
        val pin = row.libraryPin ?: return
        val index = visibleRows.indexOfFirst { it.key == row.key }
        val neighborKey = when (index) {
            -1 -> null
            else -> visibleRows.getOrNull(index + 1)?.key
                ?: visibleRows.getOrNull(index - 1)?.key
        }
        if (neighborKey != null) {
            rowRequesters[neighborKey]?.toggle?.let { requester ->
                runCatching { requester.requestFocus() }
            }
        }
        pendingFocus = neighborKey?.let { it to CatalogRowFocus.Slot.TOGGLE }
        onLibraryRemove(pin)
    }

    /**
     * Hide a row while keeping focus where the user's attention already is:
     * hiding removes the row from the visible list, disposes the focused
     * toggle button, and D-pad focus escapes to the dialog header (the
     * SHOW ALL / DONE row). Pin the toggle of the neighbor row (next, or
     * previous when hiding the last) so focus stays in the list instead.
     */
    fun hideRowKeepFocus(row: HomeRailManagerRow) {
        val index = visibleRows.indexOfFirst { it.key == row.key }
        val neighborKey = when {
            visibleRows.size <= 1 -> null // list empties; let focus rest
            index < 0 -> null
            else ->
                visibleRows.getOrNull(index + 1)?.key
                    ?: visibleRows.getOrNull(index - 1)?.key
        }
        // Park focus on the neighbor's toggle SYNCHRONOUSLY, before the
        // state change lands. The toggled row's item key flips
        // ("key" <-> "hidden:key"), which disposes the focused button and
        // would otherwise drop the ring on the dialog header for a frame
        // until the restore effect below runs — the visible jump the user
        // sees on every toggle. The neighbor keeps its key through the
        // rebuild, so parking on it first means focus is simply NEVER
        // cleared and the header is never touched.
        if (neighborKey != null) {
            rowRequesters[neighborKey]?.toggle?.let { requester ->
                runCatching { requester.requestFocus() }
            }
        }
        pendingFocus = neighborKey?.let { it to CatalogRowFocus.Slot.TOGGLE }
        when {
            row.isBuiltinRail -> onBuiltinHide(row.key)
            row.isCollection -> onCollectionHide(row.collectionKey.orEmpty())
            else -> row.config?.let { onToggle(it, !it.catalog.showOnHome) }
        }
    }

    /**
     * Show a hidden row. The row itself LEAVES the hidden section on this
     * action — a catalog returns to its home-order slot (often far up the
     * list) and a collection re-lands at the end of the arrangement — so
     * pinning focus to the shown row dragged it up the whole dialog and
     * the user had to travel back down to reach the next hidden row.
     * Instead pin the NEXT hidden row's toggle (previous when this was
     * the last), mirroring hideRowKeepFocus, so successive toggles work
     * without any focus travel. Nothing to pin when this empties the
     * hidden section — focus rests (dialog header), same as hide.
     */
    fun showRowKeepFocus(row: HomeRailManagerRow) {
        val index = hiddenRows.indexOfFirst { it.key == row.key }
        val neighborKey = when {
            hiddenRows.size <= 1 -> null
            index < 0 -> null
            else ->
                hiddenRows.getOrNull(index + 1)?.key
                    ?: hiddenRows.getOrNull(index - 1)?.key
        }
        // Same synchronous park as hideRowKeepFocus: the shown row's item
        // key flips and disposes the focused toggle, so focus the next
        // hidden row's toggle BEFORE the rebuild instead of letting the
        // ring flash on the dialog header first.
        if (neighborKey != null) {
            rowRequesters[neighborKey]?.toggle?.let { requester ->
                runCatching { requester.requestFocus() }
            }
        }
        pendingFocus = neighborKey?.let { it to CatalogRowFocus.Slot.TOGGLE }
        when {
            row.isBuiltinRail -> onBuiltinHide(row.key)
            row.isCollection -> onCollectionHide(row.collectionKey.orEmpty())
            else -> row.config?.let { onToggle(it, !it.catalog.showOnHome) }
        }
    }

    LaunchedEffect(configurations, collectionsState, homeOrderVersion) {
        val target = pendingFocus ?: return@LaunchedEffect
        val (key, slot) = target
        // The row may sit in the visible section or the hidden section —
        // compute its LazyColumn index from wherever it landed. If it hasn't
        // landed anywhere yet (late collection reload), keep the target and
        // retry on the next state change rather than consuming it and
        // stranding focus at the dialog header.
        val visibleIndex = visibleRows.indexOfFirst { it.key == key }
        val lazyIndex = if (visibleIndex >= 0) {
            prefixCount + visibleIndex
        } else {
            val hiddenIndex = hiddenRows.indexOfFirst { it.key == key }
            if (hiddenIndex >= 0) {
                prefixCount + visibleRows.size + 1 + hiddenIndex
            } else {
                val attempts = pendingFocusAttempts + 1
                if (attempts > 4) {
                    // Row vanished entirely (e.g. a failed collection reload
                    // emptied the list) — give up so a stale target can't
                    // hijack focus forever.
                    pendingFocus = null
                    pendingFocusAttempts = 0
                } else {
                    pendingFocusAttempts = attempts
                }
                return@LaunchedEffect
            }
        }
        runCatching { listState.animateScrollToItem(lazyIndex) }
        // The record is kept until the landing is OBSERVED, not spent first and
        // hoped over: a requester that registers a recomposition late, or one
        // that answers false, used to have no second chance and no log line, so
        // reordering a rail could leave the ring on the dialog header. The
        // not-yet-landed branch above already keeps its half of the record this
        // way - this is the same rule for the half that scrolls.
        val focus = rowRequesters[key] ?: run {
            pendingFocusAttempts += 1
            if (pendingFocusAttempts > 4) {
                pendingFocus = null
                pendingFocusAttempts = 0
            }
            return@LaunchedEffect
        }
        val requester = focus.of(slot) ?: focus.toggle
        if (com.kennyb1201.kbstream.ui.browse.landFocusOn(requester)) {
            pendingFocus = null
            pendingFocusAttempts = 0
        } else {
            pendingFocusAttempts += 1
            if (pendingFocusAttempts > 4) {
                pendingFocus = null
                pendingFocusAttempts = 0
            }
        }
    }

    if (showResetConfirm) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showResetConfirm = false }) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .kbDialogPlate()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_manager_reset_arrangement_confirm),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(
                        label = stringResource(R.string.action_cancel),
                        onClick = { showResetConfirm = false }
                    )
                    ActionButton(
                        label = stringResource(R.string.home_manager_reset_arrangement),
                        onClick = {
                            showResetConfirm = false
                            onResetArrangement()
                        }
                    )
                }
            }
        }
        return
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                // The canonical dialog plate (see KBDialogPanel): the app's own
                // surface rather than KBVoid - this manager is chrome over the
                // screen the viewer was using, and under the AMOLED toggle a void
                // fill made it the one dialog that dissolved into the page behind
                // it - with the shared ring and the shared 22dp padding.
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 860.dp)
                    .fillMaxHeight()
                    .kbDialogPlate()
                    .padding(22.dp)
                    .focusGroup()
            ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.addons_home_manager),
                        color = KBAccentText,
                        // The shared dialog heading (headlineSmall SemiBold),
                        // not titleLarge: every dialog in the app is titled
                        // with the same weight and size.
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.addons_arrange_the_rails_on_home_changes_are),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                    Text(
                        text = stringResource(R.string.addons_collections_pin_above_your_other_rails_a),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 5.dp)
                    )
                }
                if (configurations.isNotEmpty()) {
                    // CATALOGS, said out loud. This button sits under "Arrange the
                    // rails on Home" and only ever touched add-on catalogs -
                    // builtins, collections, built catalogs and browse rails were
                    // never in its scope - so a viewer who hid one of each and
                    // pressed SHOW ALL came back to a Home still missing most of
                    // them, promised by the header and not delivered by the press.
                    // The action is deliberately unchanged: widening it would
                    // restore rails the viewer may have hidden on purpose. The
                    // label now says exactly what it does.
                    ActionButton(
                        label = if (allCatalogsVisible) {
                            stringResource(R.string.addons_hide_all_catalogs)
                        } else {
                            stringResource(R.string.addons_show_all_catalogs)
                        },
                        onClick = { onToggleAll(!allCatalogsVisible) }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                ActionButton(
                    label = stringResource(R.string.home_manager_reset_arrangement),
                    onClick = { showResetConfirm = true }
                )
                Spacer(modifier = Modifier.width(8.dp))
                ActionButton(label = stringResource(R.string.action_done), onClick = onDismiss)
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .focusGroup()
            ) {
                item(key = "import_row") {
                    // Import section: one button plus how many sources are in play.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ActionButton(
                            label = if (importExpanded) stringResource(R.string.addons_close_import) else stringResource(R.string.addons_import_collections),
                            onClick = { importExpanded = !importExpanded }
                        )
                        if (collectionsState.profileUrls.isNotEmpty()) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when (collectionsState.profileUrls.size) {
                                    1 -> stringResource(R.string.addons_1_profile_source)
                                    else -> stringResource(
                                        R.string.addons_n_profile_sources,
                                        collectionsState.profileUrls.size
                                    )
                                },
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                if (importExpanded) {
                    item(key = "import_block") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                KBTextField(
                                    value = collectionUrlInput,
                                    onValueChange = onCollectionUrlChange,
                                    placeholder = stringResource(R.string.addons_https_kb_collections_json),
                                    modifier = Modifier.weight(1f),
                                    onDone = onImportCollectionUrl
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                KBPasteChip(onPaste = onCollectionUrlChange)
                                Spacer(modifier = Modifier.width(6.dp))
                                ActionButton(label = stringResource(R.string.addons_add), onClick = onImportCollectionUrl)
                                Spacer(modifier = Modifier.width(6.dp))
                                ActionButton(label = stringResource(R.string.addons_file), onClick = onPickCollectionFile)
                            }

                            // Imported profile sources (removable), wrapped so a
                            // long list never runs off the panel edge.
                            if (collectionsState.profileUrls.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    collectionsState.profileUrls.forEach { url ->
                                        val isFile = url.startsWith("local:")
                                        ActionButton(
                                            // The paperclip emoji rendered differently on
                                            // every device; a word does not.
                                            label = (if (isFile) "FILE · " else "") +
                                                url.substringAfterLast('/').ifBlank { url },
                                            onClick = { onRemoveCollectionProfile(url) }
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.addons_press_ok_on_a_source_then_confirm),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                // Kept outside the collapse: import feedback must never be hidden
                // behind the section that produced it.
                if (statusVisible) {
                    item(key = "status") {
                        val message = collectionsState.statusMessage.orEmpty()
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
                itemsIndexed(
                    items = visibleRows,
                    key = { _, row -> row.key }
                ) { index, row ->
                    val rowFocus = remember(row.key) { CatalogRowFocus() }
                    rowRequesters[row.key] = rowFocus
                    UnifiedManagerRow(
                        row = row,
                        position = index,
                        rowFocus = rowFocus,
                        // Hide keeps focus in the list (next row's toggle)
                        // instead of dumping it on the dialog header.
                        onToggle = { hideRowKeepFocus(row) },
                        onPin = {
                            if (row.isCollection) {
                                // A pin/unpin moves the row to (or out of) the
                                // top of the list, so it is rebuilt at a new
                                // index — restore focus onto its own pin button
                                // there, the same way a move does.
                                pendingFocus = row.key to CatalogRowFocus.Slot.PIN
                                onCollectionPin(row.collectionKey.orEmpty())
                            }
                        },
                        onMove = { slot, delta -> moveRow(row, slot, delta) },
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
                        onRemove = { removeLibraryRow(row) },
                        // A move re-orders this item inside the LazyColumn; the
                        // row animates to its new slot instead of teleporting,
                        // which matters here because a move also restores focus
                        // onto the row - a jump cut made it look like the press
                        // had done nothing.
                        modifier = Modifier.then(kbAnimateItem())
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
                    itemsIndexed(
                        items = hiddenRows,
                        key = { _, row -> "hidden:${row.key}" }
                    ) { _, row ->
                        val rowFocus = remember(row.key) { CatalogRowFocus() }
                        rowRequesters[row.key] = rowFocus
                        UnifiedManagerRow(
                            row = row,
                            position = -1,
                            rowFocus = rowFocus,
                            // A hidden rail has no Home slot to reorder, rename
                            // or pin, so it shows none of those controls instead
                            // of a row of buttons that do nothing.
                            isHiddenSection = true,
                            onToggle = { showRowKeepFocus(row) },
                            onPin = {},
                            onMove = { _, _ -> },
                            onRename = {},
                            // A Library rail has no hidden state, so no real row
                            // is ever in this section with one to remove.
                            onRemove = {},
                            // A SHOW/HIDE press moves the row between the two
                            // lists; animating both ends makes the rail
                            // visibly leave one and arrive in the other.
                            modifier = Modifier.then(kbAnimateItem())
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
internal fun ConfirmRemoveCollectionDialog(
    url: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    BackHandler {
        focusManager.clearFocus()
        keyboardController?.hide()
        onDismiss()
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        // Initial focus lands on CANCEL (first requestable node) so a
        // panicked double-OK cannot confirm the deletion.
        val cancelRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { cancelRequester.requestFocus() }

        Column(
            modifier = Modifier
                .width(620.dp)
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_remove_collection_source),
                color = KBDanger,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(
                    R.string.addons_remove_collection_confirm,
                    url.substringAfterLast('/').ifBlank { url }
                ),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 18.dp)
            ) {
                ActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(cancelRequester)
                )
                ActionButton(label = stringResource(R.string.action_remove), onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun UnifiedManagerRow(
    row: HomeRailManagerRow,
    position: Int,
    rowFocus: CatalogRowFocus,
    isHiddenSection: Boolean = false,
    onToggle: () -> Unit,
    onPin: () -> Unit,
    onMove: (CatalogRowFocus.Slot, Int) -> Unit,
    onRename: () -> Unit,
    /** Only a Library row draws this: a pin is removed here, never hidden. */
    onRemove: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(KBShapeRow)
            .background(KBSurfaceRaised.copy(alpha = 0.82f))
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // Line 1: position + kind + name + pin state + show/hide
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.width(30.dp)
            ) {
                Text(
                    text = if (position >= 0) (position + 1).toString() else "—",
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .background(KBPillSurface, KBShapePill)
                        .border(1.dp, KBHairline, KBShapePill)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            RailKindChip(
                isCollection = row.isCollection,
                isBrowseRow = row.isBrowseRail,
                isBuiltinRow = row.isBuiltinRail,
                isCustomCatalogRow = row.isCustomCatalog,
                isLibraryRow = row.isLibraryRail
            )
            if (row.isPinned) {
                Icon(
                    imageVector = Icons.Filled.PushPin,
                    contentDescription = stringResource(R.string.addons_pinned_above_your_other_rails),
                    tint = KBAccentText,
                    modifier = Modifier.padding(start = 6.dp).size(13.dp)
                )
            }
            Text(
                text = row.title,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 8.dp, end = 6.dp)
            )
            // A Library rail has no hide: the pins blob has no hidden flag and
            // hiding must not be smuggled in as an unpin, so the press a viewer
            // wants there is REMOVE (line 2), not a toggle that would unpin the
            // rail while calling itself "hidden".
            if (row.isLibraryRail) {
                // Nothing in this slot; the row's own controls are on line 2.
            } else if (isHiddenSection) {
                // A toggle reading "off" on a rail that is absent from Home
                // says nothing about it; SHOW says what the press will do.
                KBCard(
                    onClick = onToggle,
                    shape = com.kennyb1201.kbstream.ui.theme.KBShapePill,
                    modifier = Modifier.focusRequester(rowFocus.toggle)
                ) {
                    Text(
                        text = stringResource(R.string.settings_show),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            } else {
                CatalogToggle(
                    checked = !row.isHidden,
                    label = row.title,
                    onClick = onToggle,
                    modifier = Modifier.focusRequester(rowFocus.toggle)
                )
            }
        }

        // Line 2: subtitle + actions
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
        ) {
            Text(
                text = row.subtitle,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )

            // A rail that is not on Home has no slot to reorder, no name in
            // the rails list to rename and no placement to pin, so it shows
            // none of these. Dimmed buttons that do nothing were most of the
            // clutter — the only live control is the SHOW beside the title.
            //
            // Same rule for a rail the loader positions (Top Today): hide and
            // rename still apply, but the arrows are not drawn at all, because
            // there is no arrangement that could move it.
            if (!isHiddenSection) {
                // Rename is catalogs-only, pin is collections-only and the
                // OTHER kind's slot is reserved, so each row's arrow cluster
                // starts in the same column instead of shifting by a button.
                if (row.isCollection) {
                    Spacer(modifier = Modifier.width(38.dp))
                } else {
                    CatalogIconButton(
                        icon = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.addons_rename_catalog_2),
                        onClick = onRename,
                        modifier = Modifier.size(38.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                if (row.isLibraryRail) {
                    // The pin's removal. A ghost rail (a renamed list's stale
                    // pin) has no Library row to remove it from, so this is the
                    // only door it has - and it works on the stored key, so a
                    // list that no longer loads can still be taken off Home.
                    CatalogIconButton(
                        icon = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.library_remove_from_home),
                        tint = KBDanger,
                        onClick = onRemove,
                        modifier = Modifier.size(38.dp).focusRequester(rowFocus.remove)
                    )
                } else if (row.isCollection) {
                    CatalogIconButton(
                        icon = Icons.Filled.PushPin,
                        contentDescription = if (row.isPinned) {
                            stringResource(R.string.addons_unpin_back_into_the_list)
                        } else {
                            stringResource(R.string.addons_pin_above_your_other_rails)
                        },
                        tint = if (row.isPinned) KBAccentText else KBTextHi,
                        onClick = onPin,
                        modifier = Modifier.size(38.dp).focusRequester(rowFocus.pin)
                    )
                } else {
                    Spacer(modifier = Modifier.width(38.dp))
                }
                run {
                    Spacer(modifier = Modifier.width(10.dp))
                    CatalogIconButton(
                        icon = Icons.Filled.KeyboardDoubleArrowUp,
                        contentDescription = if (row.isCollection) {
                            stringResource(R.string.addons_pin_to_the_very_top_of_your)
                        } else {
                            stringResource(R.string.addons_move_to_the_top_of_the_list)
                        },
                        tint = KBTextHi,
                        enabled = row.canMoveTop,
                        onClick = { onMove(CatalogRowFocus.Slot.TOP, Int.MIN_VALUE) },
                        modifier = Modifier.size(38.dp).focusRequester(rowFocus.top)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    CatalogIconButton(
                        icon = Icons.Filled.ArrowUpward,
                        contentDescription = stringResource(R.string.addons_move_up_one),
                        tint = KBTextHi,
                        enabled = row.canMoveUp,
                        onClick = { onMove(CatalogRowFocus.Slot.UP, -1) },
                        modifier = Modifier.size(38.dp).focusRequester(rowFocus.up)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    CatalogIconButton(
                        icon = Icons.Filled.ArrowDownward,
                        contentDescription = stringResource(R.string.addons_move_down_one),
                        tint = KBTextHi,
                        enabled = row.canMoveDown,
                        onClick = { onMove(CatalogRowFocus.Slot.DOWN, +1) },
                        modifier = Modifier.size(38.dp).focusRequester(rowFocus.down)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    CatalogIconButton(
                        icon = Icons.Filled.KeyboardDoubleArrowDown,
                        contentDescription = if (row.isCollection) {
                            stringResource(R.string.addons_unpin_and_move_to_the_bottom)
                        } else {
                            stringResource(R.string.addons_move_to_the_bottom_of_the_list)
                        },
                        tint = KBTextHi,
                        enabled = row.canMoveBottom,
                        onClick = { onMove(CatalogRowFocus.Slot.BOTTOM, Int.MAX_VALUE) },
                        modifier = Modifier.size(38.dp).focusRequester(rowFocus.bottom)
                    )
                }
            }
        }
    }
}

/** Tiny kind tag: collections, catalogs and the browse rails share one list. */
@Composable
private fun RailKindChip(
    isCollection: Boolean,
    isBrowseRow: Boolean = false,
    isBuiltinRow: Boolean = false,
    isCustomCatalogRow: Boolean = false,
    isLibraryRow: Boolean = false
) {
    com.kennyb1201.kbstream.ui.components.KBBadgePill(
        text = when {
            isLibraryRow -> stringResource(R.string.addons_library)
            isCustomCatalogRow -> stringResource(R.string.addons_custom_2)
            isBuiltinRow -> stringResource(R.string.addons_built_in)
            isBrowseRow -> stringResource(R.string.addons_browse)
            isCollection -> stringResource(R.string.addons_collection)
            else -> stringResource(R.string.addons_catalog_singular)
        },
        dotColor = if (isCollection) KBAccent else null
    )
}

@Composable
private fun CatalogIconButton(
    icon: ImageVector,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    contentDescription: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (enabled) {
        KBCard(
            onClick = onClick,
            shape = com.kennyb1201.kbstream.ui.theme.KBShapePill,
            modifier = modifier
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    // Icons render in the app text color, not the dark
                    // default - black glyphs on the raised card were
                    // nearly invisible.
                    tint = tint.takeIf { it != Color.Unspecified } ?: KBTextHi,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    } else {
        Surface(
            shape = com.kennyb1201.kbstream.ui.theme.KBShapePill,
            colors = SurfaceDefaults.colors(
                containerColor = KBSurface.copy(alpha = 0.50f),
                contentColor = KBTextLo
            ),
            modifier = modifier.semantics {
                disabled()
            }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = KBTextLo,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun CatalogToggle(
    checked: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stateText = stringResource(
        if (checked) R.string.home_manager_on else R.string.home_manager_off
    )
    // One D-pad target (the whole capsule) — the state is read by TalkBack
    // from the state description, not only from track color.
    KBCard(
        onClick = onClick,
        shape = com.kennyb1201.kbstream.ui.theme.KBShapePill,
        modifier = modifier.semantics {
            contentDescription = label
            stateDescription = stateText
            role = Role.Switch
        }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
        ) {
            // Track
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .height(26.dp)
                    .clip(com.kennyb1201.kbstream.ui.theme.KBShapePill)
                    .background(
                        if (checked) {
                            KBAccent.copy(alpha = 0.30f)
                        } else {
                            KBSurfaceRaised.copy(alpha = 0.60f)
                        }
                    )
                    .border(
                        1.dp,
                        if (checked) {
                            KBAccent
                        } else {
                            KBTextLo
                        },
                        KBShapeCard
                    )
            ) {
                // Knob
                Box(
                    modifier = Modifier
                        .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                        .padding(3.dp)
                        .size(20.dp)
                        .clip(KBShapeChip)
                        .background(if (checked) KBAccent else KBTextLo)
                )
            }
        }
    }
}

@Composable
internal fun RenameCatalogDialog(
    currentName: String,
    hasCustomName: Boolean,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit,
    // The one line a built-in rename changes: the dialog is otherwise the same
    // name-entry form, so it is reused rather than copied.
    heading: String = "RENAME CATALOG"
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Same escape hatch as the rename/ADD dialogs: BACK clears focus and
    // hides the IME before dismissing so the leanback keyboard can never
    // trap the user.
    BackHandler {
        focusManager.clearFocus()
        keyboardController?.hide()
        onDismiss()
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(620.dp)
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            Text(
                text = heading,
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.addons_change_the_rail_name_shown_on_home),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )
            UrlField(currentName, onNameChange, "Catalog name")
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 16.dp)
            ) {
                ActionButton(
                    label = stringResource(R.string.action_save),
                    enabled = currentName.trim().isNotEmpty(),
                    onClick = onSave
                )
                if (hasCustomName) {
                    ActionButton(label = stringResource(R.string.addons_reset_name), onClick = onReset)
                }
                ActionButton(label = stringResource(R.string.action_cancel), onClick = onDismiss)
            }
        }
    }
}
