package com.kennyb1201.kbstream.ui.addons

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.AddonConfigureUrl
import com.kennyb1201.kbstream.data.addon.CatalogConfiguration
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.ui.components.KBPasteChip
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.home.HomeRailManagerRequest
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

// This file owns the add-ons screen and the dialogs it raises directly (add /
// rename / remove an add-on). The "HOME MANAGER" dialog — the merged
// collection+catalog rail list with its reorder, pin and hide controls —
// lives in AddonsHomeManagerDialog.kt; the screen reaches it through the
// three `internal` composables that file exports.
//
// The header row holds no BACK and no HOME / COLLECTIONS or CATALOGS buttons:
// Back is the remote's own, and both rail doors moved to Settings' own
// "Collections & Catalogs" pane. The manager dialog stays HOSTED here - it is
// wired to this screen's view model - so Settings reaches it the same way
// Home's "Manage rails" card does, by leaving HomeRailManagerRequest behind
// and navigating here.

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddonsScreen(
    // The phone's header arrow, on the same pop system back runs (returnTo).
    // The TV page deliberately draws no back control - the remote is the way
    // out there - so this only reaches AddonsScreenMobile.
    onBack: () -> Unit,
    viewModel: AddonsViewModel = hiltViewModel()
) {
    // Both form factors answer Back here.
    //
    // On a television this page drew no back control and left the press to the
    // shell's else-arm; on a phone it inherited the same arm through the shared
    // header arrow. A migrated kind has neither - the shell's handler stands
    // down inside a NavHost - so the landing those arms ran is registered here,
    // where it covers TV and touch with one rule. The dialogs below register
    // their own handlers later, so the dispatcher's LIFO order still gives them
    // the press while they are open.
    BackHandler(onBack = onBack)

    // The phone entry: the same activity-scoped ViewModel and the same
    // management calls, laid out as a list with a detail sheet. One branch; the
    // TV page below is unchanged (see AddonsScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        com.kennyb1201.kbstream.ui.mobile.AddonsScreenMobile(
            onBack = onBack,
            viewModel = viewModel
        )
        return
    }

    val context = LocalContext.current
    val addons by viewModel.addons.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val urlWarning by viewModel.urlWarning.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    val checkingHealth by viewModel.checkingHealth.collectAsStateWithLifecycle()
    val catalogConfigurations by viewModel.catalogConfigurations.collectAsStateWithLifecycle()
    // Other profiles, for the copy flow (this profile's own add-ons are the list
    // on screen; there is nothing to copy from itself).
    val profiles by com.kennyb1201.kbstream.data.sync.ProfileManager.profiles
        .collectAsStateWithLifecycle()
    val activeProfile by com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
        .collectAsStateWithLifecycle()

    val activeProfileId = activeProfile?.id
    val profileLocked = com.kennyb1201.kbstream.data.addon.AddonsGuard.hidden(activeProfile)
    val profileViewOnly = com.kennyb1201.kbstream.data.addon.AddonsGuard.viewOnly(activeProfile)
    val keyRingState by com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.stateFlow
        .collectAsStateWithLifecycle()
    val ringLocked = com.kennyb1201.kbstream.data.sync.SupabaseSync.isSignedIn() &&
        keyRingState != com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.State.UNLOCKED
    var parentUnlocked by remember(activeProfileId) { mutableStateOf(false) }
    val readOnly = profileViewOnly && !parentUnlocked
    var matchingPin by remember(activeProfileId) { mutableStateOf("") }
    var matchingPinError by remember(activeProfileId) { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }
    // B6: selection is by manifest URL, the add-on's stable identity; two
    // add-ons that happen to share a vendor id stay separate rows.
    var selectedUrl by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showAddPanel by remember { mutableStateOf(false) }
    // A3: a press on ADD keeps the sheet up until the add ANSWERS. Closing it
    // on the press hid both the "ADDING…" state the dialog already draws and
    // the error a bad URL produces, so a refused manifest looked like a press
    // that did nothing. These two track that in-flight press: [addPending] is
    // "the sheet is up because of a press", and [addSawLoading] is "the add
    // actually started", which the first frame of the effect cannot assume.
    var addPending by remember { mutableStateOf(false) }
    var addSawLoading by remember { mutableStateOf(false) }
    var showRenamePanel by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    // Destructive-action guard for collection sources: OK on a chip only
    // ARMS removal; the confirm dialog below completes it.
    var pendingCollectionRemoveUrl by remember { mutableStateOf<String?>(null) }
    var filterQuery by remember { mutableStateOf("") }
    var showFilterDialog by remember { mutableStateOf(false) }
    var filterDraft by remember { mutableStateOf("") }
    var showCatalogManager by remember { mutableStateOf(false) }
    // The Library lists pinned to Home, and the revision that re-reads them.
    // A pin is its own blob: nothing in the arrangement state bumps when one is
    // moved, renamed or removed here, so the manager owns its own read.
    var libraryPinsRevision by remember { mutableStateOf(0) }
    var renameLibraryPin by remember {
        mutableStateOf<com.kennyb1201.kbstream.data.library.LibraryHomeRailPin?>(null)
    }
    var renameLibraryDraft by remember { mutableStateOf("") }
    // Two callers ask for this dialog and then navigate here: Home's "all
    // rails are hidden" card (HD-P2-5) and Settings' "Home / Collections"
    // row. Consume the one-shot request as the screen appears: the flag is
    // cleared either way, so it can never re-open the manager on a later,
    // unrelated visit to Add-ons.
    LaunchedEffect(Unit) {
        if (HomeRailManagerRequest.consume()) showCatalogManager = true
    }
    var showCopyDialog by remember { mutableStateOf(false) }
    var renameCatalogTarget by remember { mutableStateOf<CatalogConfiguration?>(null) }
    var renameCatalogDraft by remember { mutableStateOf("") }
    // A BUILT-IN rail being renamed (Continue Watching, Upcoming). Kept apart
    // from the catalog target above because a built-in has no catalog to write
    // to - its name lives in the arrangement's rename map.
    var renameBuiltinKey by remember { mutableStateOf<String?>(null) }
    var renameBuiltinDraft by remember { mutableStateOf("") }
    var renameBuiltinHasOverride by remember { mutableStateOf(false) }

    val selectedAddon = addons.firstOrNull { it.manifestUrl == selectedUrl }
    val firstRowFocusRequester = remember { FocusRequester() }
    var initialRowFocusDone by remember { mutableStateOf(false) }
    var pendingRightFocusUrl by remember { mutableStateOf<String?>(null) }

    val filteredAddons = remember(addons, filterQuery) {
        val q = filterQuery.trim().lowercase()
        val matching =
            if (q.isEmpty()) {
                addons
            } else {
                addons.filter { addon ->
                    addon.displayName.lowercase().contains(q) ||
                        addon.id.lowercase().contains(q) ||
                        addon.resources.any { it.lowercase().contains(q) }
                }
            }
        // One row per manifest URL, and the rows below are KEYED by it - see
        // distinctAddonRows for why the manifest id is not unique enough to
        // keep a LazyColumn from throwing.
        distinctAddonRows(matching)
    }

    // Right from an add-on list card must land on the detail panel's first
    // action button (UP), never the top-bar REFRESH ALL: with a tall detail
    // panel the spatial search used to find the top bar as "nearest right".
    val firstActionFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    // Batch F: entry focus lands on the first row, and Right from any row moves
    // to that row's own actions after selection updates.
    LaunchedEffect(addons, filteredAddons) {
        if (!initialRowFocusDone && filteredAddons.isNotEmpty()) {
            withFrameNanos { }
            runCatching { firstRowFocusRequester.requestFocus() }
            initialRowFocusDone = true
        }
    }
    LaunchedEffect(pendingRightFocusUrl, selectedAddon?.manifestUrl) {
        val target = pendingRightFocusUrl
        if (target != null && selectedAddon?.manifestUrl == target) {
            withFrameNanos { }
            runCatching { firstActionFocusRequester.requestFocus() }
                .onFailure { focusManager.moveFocus(FocusDirection.Right) }
            pendingRightFocusUrl = null
        }
    }

    // Addons Batch A: the lock checks the destination, not only the doors.
    // A restored route, a profile switch while open, or a crafted backup all
    // land here locked; a view-only kids profile shows the list read-only.
    if (profileLocked) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
                .padding(30.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(520.dp)
                    .kbDialogPlate()
                    .padding(24.dp)
            ) {
                Text(
                    text = stringResource(R.string.addons_title),
                    color = KBAccentText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.profile_edit_parent_pin_needed),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
                UrlField(
                    value = matchingPin,
                    onValueChange = { matchingPin = it.filter(Char::isDigit).take(4) },
                    placeholder = stringResource(R.string.remote_pin_placeholder),
                    modifier = Modifier.padding(top = 14.dp),
                    masked = true
                )
                if (matchingPinError) {
                    Text(
                        text = stringResource(R.string.profile_pin_incorrect),
                        color = com.kennyb1201.kbstream.ui.theme.KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 14.dp)
                ) {
                    ActionButton(
                        label = stringResource(R.string.settings_show),
                        onClick = {
                            if (com.kennyb1201.kbstream.data.addon.AddonsGuard
                                    .verifyUnlock(activeProfile, matchingPin)
                            ) {
                                parentUnlocked = true
                                matchingPin = ""
                                matchingPinError = false
                            } else {
                                matchingPinError = true
                            }
                        }
                    )
                }
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .padding(horizontal = 30.dp, vertical = 24.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Title on the left at its OWN width, action buttons wrapping on the
            // right. The title used to be the weighted cell - the one that
            // absorbs whatever the buttons leave - so on a set whose width in dp
            // is small (this TV reports 960dp) six buttons squeezed "ADD-ONS"
            // down to "ADD-O…", and the buttons at the end of the row
            // (COPY FROM PROFILE, BACK) were laid out past the right edge with
            // no way to reach them: there is no sideways scroll on a TV remote,
            // so nothing may be laid out off the end of a row. A FlowRow wraps
            // them onto a second line instead. Same fix, same reasoning as
            // LanguageChipGrid in SettingsScreen.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(end = 16.dp)) {
                    KBPageTitle(text = stringResource(R.string.addons_title))
                    Text(
                        text = when (addons.size) {
                            0 -> stringResource(R.string.addons_count_zero)
                            1 -> stringResource(R.string.addons_count_one)
                            else -> stringResource(
                                R.string.addons_count_many,
                                addons.size
                            )
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }

                // Keeps the buttons right-aligned while they fit on one line;
                // a wrapping FlowRow takes the width itself when they do not.
                Spacer(modifier = Modifier.weight(1f))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!readOnly) {
                        ActionButton(
                            label = if (refreshing) {
                            stringResource(R.string.addons_refreshing_upper)
                        } else {
                            stringResource(R.string.addons_refresh_all)
                        },
                            icon = Icons.Filled.Refresh,
                            enabled = true,
                            onClick = { if (!refreshing && !isLoading) viewModel.refreshAllManifests() }
                        )
                    }
                    ActionButton(
                        label = if (checkingHealth) {
                        stringResource(R.string.addons_checking_upper)
                    } else {
                        stringResource(R.string.addons_check_health)
                    },
                        icon = Icons.Filled.CheckCircle,
                        enabled = true,
                        onClick = { if (!checkingHealth && !refreshing && !isLoading) viewModel.checkHealth() }
                    )
                    if (!readOnly) {
                        ActionButton(
                            label = stringResource(R.string.addons_add),
                            icon = Icons.Filled.Add,
                            onClick = { showAddPanel = true }
                        )
                        ActionButton(
                            label = stringResource(R.string.addons_copy_from_profile),
                            icon = Icons.AutoMirrored.Filled.List,
                            enabled = profiles.any { it.id != activeProfile?.id },
                            onClick = { showCopyDialog = true }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(KBAccent.copy(alpha = 0.35f))
            )

            error?.let {
                StatusBanner(
                    text = it,
                    isError = true,
                    onDismiss = viewModel::clearError,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
            status?.let {
                StatusBanner(
                    text = it,
                    isError = false,
                    onDismiss = viewModel::clearStatus,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (readOnly) {
                Text(
                    text = stringResource(R.string.addons_view_only_banner),
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            if (ringLocked) {
                Text(
                    text = stringResource(R.string.addons_ring_locked),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            if (addons.isEmpty()) {
                EmptyAddons(
                    onAdd = { showAddPanel = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AddonFilterField(
                    query = filterQuery,
                    onClick = {
                        filterDraft = filterQuery
                        showFilterDialog = true
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    Surface(
                        colors = SurfaceDefaults.colors(
                            containerColor = KBSurface.copy(alpha = 0.94f),
                            contentColor = KBTextHi
                        ),
                        shape = KBShapePanel,
                        modifier = Modifier.weight(0.55f).fillMaxHeight()
                    ) {
                        if (filteredAddons.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.addons_no_filter_matches),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(10.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.fillMaxSize().focusGroup()
                            ) {
                                items(
                                    items = filteredAddons,
                                    key = { addon -> addon.manifestUrl }
                                ) { addon ->
                                    AddonListCard(
                                        addon = addon,
                                        health = health[addon.manifestUrl],
                                        selected = addon.manifestUrl == selectedUrl,
                                        modifier = if (
                                            addon.manifestUrl == filteredAddons.firstOrNull()?.manifestUrl
                                        ) {
                                            Modifier.focusRequester(firstRowFocusRequester)
                                        } else {
                                            Modifier
                                        },
                                        onRight = {
                                            // Batch F: select THIS row, then focus its own
                                            // first action (never a previous addon's).
                                            selectedUrl = addon.manifestUrl
                                            renameText = addon.customName ?: addon.name
                                            pendingRightFocusUrl = addon.manifestUrl
                                        },
                                        onClick = {
                                            selectedUrl = addon.manifestUrl
                                            renameText = addon.customName ?: addon.name
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        colors = SurfaceDefaults.colors(
                            containerColor = KBSurface.copy(alpha = 0.94f),
                            contentColor = KBTextHi
                        ),
                        shape = KBShapePanel,
                        modifier = Modifier.weight(0.45f).fillMaxHeight()
                    ) {
                        if (selectedAddon == null) {
                            AddonDetailPlaceholder()
                        } else {
                            AddonDetails(
                                addon = selectedAddon,
                                health = health[selectedAddon.manifestUrl],
                                refreshing = refreshing,
                                readOnly = readOnly,
                                onMoveUp = { viewModel.moveAddonAtManifest(selectedAddon.manifestUrl, -1) },
                                onMoveDown = { viewModel.moveAddonAtManifest(selectedAddon.manifestUrl, 1) },
                                onRename = {
                                    renameText = selectedAddon.customName ?: selectedAddon.name
                                    showRenamePanel = true
                                },
                                onOpenManifest = {
                                    openManifest(context, selectedAddon.manifestUrl) {
                                        viewModel.clearError()
                                    }
                                },
                                // The add-on's own settings page, not its
                                // manifest (2026-12-10). Absent when the
                                // address names no manifest file to derive
                                // one from.
                                onConfigure = AddonConfigureUrl
                                    .forManifest(selectedAddon.manifestUrl)
                                    ?.let { url ->
                                        {
                                            openManifest(context, url) {
                                                viewModel.clearError()
                                            }
                                        }
                                    },
                                onRefresh = { viewModel.refreshManifestAtManifest(selectedAddon.manifestUrl) },
                                onRemove = { showRemoveConfirm = true },
                                onToggleEnabled = { enabled ->
                                    viewModel.setAddonEnabledAtManifest(selectedAddon.manifestUrl, enabled)
                                },
                                firstActionFocusRequester = firstActionFocusRequester
                            )
                        }
                    }
                }
            }
        }
    }

    if (urlWarning != null) {
        androidx.compose.ui.window.Dialog(onDismissRequest = viewModel::dismissPendingUrl) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .kbDialogPlate()
                    .padding(22.dp)
            ) {
                Text(
                    text = stringResource(R.string.addons_url_warning_title),
                    color = KBAccentText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.addons_url_warning_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 16.dp)
                ) {
                    ActionButton(
                        label = stringResource(R.string.action_cancel),
                        onClick = viewModel::dismissPendingUrl
                    )
                    ActionButton(
                        label = stringResource(R.string.addons_add),
                        onClick = viewModel::confirmPendingUrl
                    )
                }
            }
        }
    }

    if (showFilterDialog) {
        FilterAddonsDialog(
            query = filterDraft,
            onQueryChange = { filterDraft = it },
            onApply = {
                filterQuery = filterDraft.trim()
                showFilterDialog = false
            },
            onClear = {
                filterQuery = ""
                filterDraft = ""
                showFilterDialog = false
            },
            onDismiss = { showFilterDialog = false }
        )
    }

    if (showAddPanel) {
        AddAddonDialog(
            url = urlInput,
            isLoading = isLoading,
            onUrlChange = { urlInput = it },
            onDismiss = {
                showAddPanel = false
                addPending = false
                addSawLoading = false
                urlInput = ""
            },
            onAdd = {
                viewModel.addAddon(urlInput)
                addPending = true
            },
            onAddPreset = { presetUrl ->
                viewModel.addAddon(presetUrl)
                addPending = true
            }
        )
    }

    // The other half of A3: the sheet closes when the add ANSWERS, not when the
    // press happens. The page's error row is what reports a refused manifest,
    // and it is only readable once the sheet is out of the way - so a failure
    // closes it too, and leaves the URL in the field (it is cleared only on
    // success) so re-opening the sheet offers the bad URL for a correction
    // instead of a retype.
    LaunchedEffect(isLoading) {
        if (!addPending) return@LaunchedEffect
        if (isLoading) {
            addSawLoading = true
            return@LaunchedEffect
        }
        if (!addSawLoading) return@LaunchedEffect
        addSawLoading = false
        addPending = false
        showAddPanel = false
        if (error == null) urlInput = ""
    }

    if (showRenamePanel && selectedAddon != null) {
        RenameAddonDialog(
            currentName = renameText,
            onNameChange = { renameText = it },
            onDismiss = { showRenamePanel = false },
            onSave = {
                viewModel.renameAddonAtManifest(selectedAddon.manifestUrl, renameText)
                showRenamePanel = false
            }
        )
    }

    if (showRemoveConfirm && selectedAddon != null) {
        ConfirmRemoveDialog(
            addonName = selectedAddon.displayName,
            onDismiss = { showRemoveConfirm = false },
            onConfirm = {
                viewModel.removeAddonAtManifest(selectedAddon.manifestUrl)
                selectedUrl = null
                showRemoveConfirm = false
            }
        )
    }

    // Collection-source removal confirm (armed by OK on a source chip in
    // the Catalog Manager). Sits at the same level as the add-on remove
    // dialog; CANCEL takes initial focus so an accidental double-OK can't
    // delete — you must deliberately move to REMOVE.
    pendingCollectionRemoveUrl?.let { url ->
        ConfirmRemoveCollectionDialog(
            url = url,
            onDismiss = { pendingCollectionRemoveUrl = null },
            onConfirm = {
                pendingCollectionRemoveUrl = null
                viewModel.removeCollectionProfileUrl(url)
            }
        )
    }

    val collectionsState by viewModel.collections.collectAsStateWithLifecycle()
    val homeOrderVersion by viewModel.homeOrderVersion.collectAsStateWithLifecycle()
    var collectionUrlInput by remember { mutableStateOf("") }
    // Collections profile file import. TV ROMs (Fire TV, some Google TVs)
    // ship without the system DocumentsUI picker, so SAF can throw
    // ActivityNotFoundException at launch time. We try SAF first, then a
    // generic GET_CONTENT, and if neither resolves we surface TV-specific
    // guidance instead of the system "no app to do this" toast.
    fun readCollectionJson(uri: Uri) {
        val json = runCatching {
            context.contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
        }.getOrNull()
        if (json != null) {
            viewModel.importCollectionProfileJson(json)
        } else {
            viewModel.onCollectionImportFileError()
        }
    }

    val collectionFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) readCollectionJson(uri)
    }

    val collectionFileGetContent = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) readCollectionJson(uri)
    }

    fun launchCollectionFilePicker() {
        val mimeTypes = arrayOf("application/json", "text/plain", "application/octet-stream")
        try {
            collectionFilePicker.launch(mimeTypes)
        } catch (_: ActivityNotFoundException) {
            try {
                collectionFileGetContent.launch("*/*")
            } catch (_: ActivityNotFoundException) {
                viewModel.onCollectionImportNoFilePicker()
            }
        }
    }

    if (showCatalogManager) {
        val libraryPins = remember(libraryPinsRevision) {
            com.kennyb1201.kbstream.data.library.LibraryHomeRails.pins(context)
        }
        CatalogManagerDialog(
            configurations = catalogConfigurations,
            collectionsState = collectionsState,
            homeOrderVersion = homeOrderVersion,
            // The manager matches what Home actually draws for this profile:
            // a kids profile has no Top Today built-ins but has its own kids
            // rails, and a guest profile has its own rails after the Top Today
            // rows - each of them a row the manager can move and rename (see
            // KBHomeOrderPrefs.builtinKeysFor).
            kidsMaxAge = activeProfile?.kidsMaxAge,
            isGuest = activeProfile?.guest == true,
            collectionUrlInput = collectionUrlInput,
            onCollectionUrlChange = { collectionUrlInput = it },
            onImportCollectionUrl = {
                if (collectionUrlInput.isNotBlank()) {
                    viewModel.addCollectionProfileUrl(collectionUrlInput.trim())
                    collectionUrlInput = ""
                }
            },
            onPickCollectionFile = { launchCollectionFilePicker() },
            onRemoveCollectionProfile = { url ->
                // Destructive: require an explicit confirm instead of the
                // old single-OK-removes-it behavior.
                pendingCollectionRemoveUrl = url
            },
            onToggle = { config, show ->
                viewModel.setCatalogShowOnHomeAtManifest(
                    config.addonManifestUrl,
                    config.catalog.type,
                    config.catalog.id,
                    show
                )
            },
            onToggleAll = { show ->
                viewModel.setAllCatalogsShowOnHome(show)
            },
            onCatalogMove = { config, delta ->
                // Arrangement move (merged visible rails: collections +
                // catalogs, exactly what this dialog and Home render).
                // delta: -1/+1 step, Int.MIN_VALUE very top, Int.MAX_VALUE
                // very bottom.
                viewModel.moveCatalogArrangement(config, delta)
            },
            onCollectionPin = { key -> viewModel.toggleCollectionPinned(key) },
            onCollectionHide = { key -> viewModel.toggleCollectionHidden(key) },
            onCollectionMove = { key, delta -> viewModel.moveCollection(key, delta) },
            onBuiltinHide = { key -> viewModel.toggleBuiltinRailHidden(key) },
            onBuiltinMove = { key, delta -> viewModel.moveBuiltinRail(key, delta) },
            onBuiltinRename = { key ->
                val order = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .get(context)
                renameBuiltinKey = key
                // Seed the field with what the viewer sees now, so renaming a
                // renamed rail edits the name instead of starting blank. A built
                // catalog's "default" title is the name it was given in the
                // builder (it has no built-in registry entry to ask).
                val customName = collectionsState.customCatalogs
                    .firstOrNull { catalog ->
                        com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                            .customCatalogKey(catalog.id) == key
                    }
                    ?.name
                renameBuiltinDraft = order.renames[key]
                    ?: customName
                    ?: com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                        .builtinDefaultTitle(context, key).orEmpty()
                renameBuiltinHasOverride = order.renames[key] != null
            },
            onRename = { config ->
                renameCatalogDraft = config.catalog.displayName
                renameCatalogTarget = config
            },
            // A Library list's row carries the pin for its NAME (rename writes
            // the pin's stored name and remove unpins), but its arrows are the
            // same arrows every other row has: the Home ORDER decides where the
            // rail sits, so a move is an arrangement edit and syncs as one. The
            // pins blob is left alone - which lists are pinned is a different
            // statement from where they sit.
            libraryPins = libraryPins,
            onLibraryMove = { pin, delta -> viewModel.moveLibraryRail(pin.key, delta) },
            onLibraryRename = { pin ->
                renameLibraryPin = pin
                renameLibraryDraft = pin.name
            },
            onLibraryRemove = { pin ->
                // Reads the pin's stored key, so a ghost rail (a renamed
                // list's stale pin, with no Library row of its own) is
                // removable whether or not its list still resolves.
                com.kennyb1201.kbstream.data.library.LibraryHomeRails
                    .setPinned(context, pin, false)
                libraryPinsRevision += 1
            },
            onResetArrangement = { viewModel.resetHomeArrangement() },
            onDismiss = { showCatalogManager = false }
        )
    }

    renameLibraryPin?.let { pin ->
        RenameCatalogDialog(
            currentName = renameLibraryDraft,
            // A pin's stored name IS its rail's heading, so there is no default
            // to reset to - the RESET row is not offered.
            hasCustomName = false,
            heading = stringResource(R.string.addons_rename_library_rail),
            onNameChange = { renameLibraryDraft = it },
            onDismiss = { renameLibraryPin = null },
            onSave = {
                com.kennyb1201.kbstream.data.library.LibraryHomeRails
                    .renamePinned(context, pin, renameLibraryDraft)
                libraryPinsRevision += 1
                renameLibraryPin = null
            },
            onReset = { renameLibraryPin = null }
        )
    }

    if (showCopyDialog) {
        CopyAddonsDialog(
            profiles = profiles.filter { it.id != activeProfile?.id },
            loadAddons = { profileId, pin -> viewModel.copySourceAddons(profileId, pin) },
            onImport = { picked ->
                com.kennyb1201.kbstream.data.addon.AddonManager
                    .getInstance(context)
                    .importAddons(picked)
                // The list on screen is the active profile's; re-read it so the
                // copied add-ons appear immediately.
                viewModel.refresh()
                showCopyDialog = false
            },
            onDismiss = { showCopyDialog = false }
        )
    }

    renameBuiltinKey?.let { builtinKey ->
        RenameCatalogDialog(
            currentName = renameBuiltinDraft,
            hasCustomName = renameBuiltinHasOverride,
            heading = stringResource(R.string.addons_rename_rail),
            onNameChange = { renameBuiltinDraft = it },
            onDismiss = { renameBuiltinKey = null },
            onSave = {
                if (renameBuiltinDraft.trim().isNotEmpty()) {
                    viewModel.renameRail(builtinKey, renameBuiltinDraft)
                }
                renameBuiltinKey = null
            },
            onReset = {
                // Clearing the override; an empty name is how the store spells
                // "no custom title" and the default comes straight back.
                viewModel.renameRail(builtinKey, "")
                renameBuiltinKey = null
            }
        )
    }

    renameCatalogTarget?.let { target ->
        RenameCatalogDialog(
            currentName = renameCatalogDraft,
            hasCustomName = target.catalog.customName != null,
            onNameChange = { renameCatalogDraft = it },
            onDismiss = { renameCatalogTarget = null },
            onSave = {
                if (renameCatalogDraft.trim().isNotEmpty()) {
                    viewModel.renameCatalogAtManifest(
                        target.addonManifestUrl,
                        target.catalog.type,
                        target.catalog.id,
                        renameCatalogDraft
                    )
                }
                renameCatalogTarget = null
            },
            onReset = {
                viewModel.clearCatalogNameAtManifest(
                    target.addonManifestUrl,
                    target.catalog.type,
                    target.catalog.id
                )
                renameCatalogTarget = null
            }
        )
    }
}

@Composable
private fun AddAddonDialog(
    url: String,
    isLoading: Boolean,
    onUrlChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onAddPreset: (String) -> Unit
) {
    var phoneReceived by remember { mutableStateOf(false) }
    // Batch A item 6: the URL field masks like a secret until explicit reveal/edit.
    var urlRevealed by remember { mutableStateOf(false) }
    val pairPort = remember { mutableStateOf(0) }

    // LAN pairing server: lets a phone browser send the manifest URL to the
    // TV so it doesn't have to be typed with the remote. Only lives while
    // this dialog is open.
    val phoneServer = remember {
        PhoneUrlServer(
            onUrlReceived = onUrlChange,
            onReceived = { phoneReceived = true }
        )
    }

    DisposableEffect(Unit) {
        // Binding failure (rare) shouldn't crash the dialog — the UI just
        // shows the same-Wi-Fi hint instead of a pairing URL.
        runCatching { phoneServer.start() }
        pairPort.value = phoneServer.port
        onDispose { phoneServer.stop() }
    }

    val tvIp = remember { localIpv4Address() }
    val pairUrl =
        if (tvIp != null && pairPort.value > 0) {
            "http://$tvIp:${pairPort.value}/?code=${phoneServer.pairingCode}"
        } else {
            null
        }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // TV escape hatch: the leanback IME swallows BACK while it's open, which
    // can trap the user in the keyboard with the dialog unreachable behind it.
    // Always clear focus + hide the IME, then dismiss — one press gets out.
    BackHandler {
        focusManager.clearFocus()
        keyboardController?.hide()
        onDismiss()
    }

    val urlFocusRequester = remember { FocusRequester() }

    // Auto-focus the URL box when the dialog opens: it's the paste target
    // (PASTE button, phone pairing page, or atvTools' "Send text" on the
    // phone while this box is focused), and the IME suppression keeps the
    // leanback keyboard from covering the screen.
    LaunchedEffect(Unit) {
        urlFocusRequester.requestFocus()
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(760.dp)
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_add_addon),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.addons_add_dialog_body_tv),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                UrlField(
                    value = url,
                    onValueChange = onUrlChange,
                    placeholder = stringResource(R.string.addons_manifest_url_placeholder),
                    modifier = Modifier.weight(1f),
                    focusRequester = urlFocusRequester,
                    masked = !urlRevealed
                )
                Spacer(modifier = Modifier.width(8.dp))
                ActionButton(
                    label = stringResource(
                        if (urlRevealed) R.string.guide_hide else R.string.settings_show
                    ),
                    onClick = { urlRevealed = !urlRevealed }
                )
                Spacer(modifier = Modifier.width(8.dp))
                KBPasteChip(onPaste = { pasted ->
                    onUrlChange(pasted)
                })
            }

            Text(
                text = stringResource(R.string.addons_paste_tip),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp)
            )

            if (pairUrl != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KBSurfaceRaised, KBShapeCard)
                        .border(1.dp, KBAccent.copy(alpha = 0.32f), KBShapeCard)
                        .padding(12.dp)
                ) {
                    KBQrCode(url = pairUrl, size = 120.dp)

                    Column(
                        modifier = Modifier
                            .padding(start = 14.dp)
                            .weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.addons_send_from_phone),
                            color = KBAccentText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (phoneReceived) {
                                stringResource(R.string.addons_url_received)
                            } else {
                                stringResource(R.string.addons_send_phone_hint)
                            },
                            color = if (phoneReceived) KBAccentText else KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Text(
                            text = pairUrl,
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.addons_wifi_hint),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Text(
                text = stringResource(R.string.addons_quick_add),
                color = KBTextLo,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AddonPresets.forEach { (name, presetUrl) ->
                    ActionButton(
                        label = name,
                        icon = Icons.Filled.Add,
                        enabled = !isLoading,
                        onClick = { onAddPreset(presetUrl) }
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 16.dp)
            ) {
                ActionButton(
                    label = if (isLoading) {
                        stringResource(R.string.addons_adding)
                    } else {
                        stringResource(R.string.addons_add)
                    },
                    icon = Icons.Filled.Add,
                    enabled = !isLoading && url.isNotBlank(),
                    onClick = onAdd
                )
                ActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun RenameAddonDialog(
    currentName: String,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Same escape hatch as the ADD dialog (see AddAddonDialog).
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
                text = stringResource(R.string.addons_rename_addon),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.addons_rename_hint),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )
            UrlField(
                currentName,
                onNameChange,
                stringResource(R.string.addons_name_placeholder)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 16.dp)
            ) {
                ActionButton(
                    label = stringResource(R.string.action_save),
                    // Batch F: an empty name saves and restores the manifest name.
                    enabled = true,
                    onClick = onSave
                )
                ActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun ConfirmRemoveDialog(
    addonName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(620.dp)
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_remove_title),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.addons_remove_body, addonName),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            val cancelFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { cancelFocus.requestFocus() }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 18.dp)
            ) {
                ActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(cancelFocus)
                )
                ActionButton(
                    label = stringResource(R.string.addons_remove),
                    onClick = onConfirm
                )
            }
        }
    }
}

@Composable
internal fun UrlField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    focusRequester: FocusRequester? = null,
    /** Addons Batch A/G: credential-bearing URLs are masked until explicitly revealed. */
    masked: Boolean = false,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation =
        androidx.compose.ui.text.input.VisualTransformation.None
) {
    // One shared field everywhere: identical styling, IME behavior, TV
    // D-pad escape, and Enter handling (see KBTextField).
    KBTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        modifier = modifier,
        focusRequester = focusRequester,
        visualTransformation = if (masked) {
            androidx.compose.ui.text.input.PasswordVisualTransformation()
        } else {
            visualTransformation
        }
    )
}

private fun openManifest(
    context: android.content.Context,
    url: String,
    onFailure: () -> Unit
) {
    // Batch G item 4: external browser opens only HTTP(S).
    if (!com.kennyb1201.kbstream.data.addon.AddonUrlPolicy.isOpenableExternal(url)) {
        onFailure()
        return
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        onFailure()
    }
}
