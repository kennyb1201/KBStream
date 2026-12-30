package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.rememberLogoRequest
import com.kennyb1201.kbstream.data.addon.AddonConfigureUrl
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.CatalogConfiguration
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.library.LibraryHomeRails
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.home.HomeRailManagerRequest
import com.kennyb1201.kbstream.ui.addons.AddonPresets
import com.kennyb1201.kbstream.ui.addons.AddonsViewModel
import com.kennyb1201.kbstream.ui.addons.distinctAddonRows
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.components.touch.KBPanelHeading
import com.kennyb1201.kbstream.ui.components.touch.KBPasteChip
import com.kennyb1201.kbstream.ui.components.touch.KBModalSheet
import com.kennyb1201.kbstream.ui.components.touch.KBSheetRow
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.MobileFilterChip
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.touch.MobileStatusTone
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.KBSwitch
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSuccess
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/*
 * Add-on management, for a finger.
 *
 * The TV page is a master-detail pair - a list pane and a pinned detail pane
 * with the actions - because a D-pad needs both sides visible at once. A phone
 * has no room for that: the list is the page, and choosing a row raises the
 * detail as a bottom sheet. Everything in that sheet is the TV's own action set
 * on the same activity-scoped [AddonsViewModel]: order up/down, rename, open
 * the manifest, soft enable/disable, refresh, remove (confirmed), plus the
 * health line CHECK HEALTH fills in.
 *
 * Reached from Settings, and rendered only on a phone by the one dispatch at
 * the top of `ui/addons/AddonsScreen.kt`; no TV composable is edited.
 *
 * The Home rail manager is hosted here too ([HomeManagerDialogMobile]): the
 * phone Home offers no manager of its own, and neither does the phone Add-ons
 * page need a second wiring - the dialog rides this screen's view model, the
 * same one the TV dialog rides. It opens from Settings' Collections pane and
 * from Home's all-hidden card, both through the one-shot
 * [HomeRailManagerRequest] the TV uses.
 *
 * Deferred on purpose (recorded in docs/mobile_port.md):
 *  - the "SEND FROM PHONE" LAN pairing server in the ADD dialog - it exists so a
 *    TV can receive a URL the viewer pasted on a phone. On a phone the field is
 *    already next to the keyboard and has PASTE, so it would be a phone asking a
 *    phone for a URL.
 */

/**
 * The rows the phone lists for a filter query.
 *
 * Deliberately calls [distinctAddonRows] instead of filtering by id: that is the
 * rule that keeps a profile with two installs reporting the same manifest id
 * from crashing the list with a duplicate key, and the phone must not grow a
 * second reading of it. Matching is the TV's: display name, manifest id, or any
 * resource.
 */
internal fun mobileAddonRows(
    addons: List<InstalledAddon>,
    query: String
): List<InstalledAddon> {
    val q = query.trim().lowercase()
    val matching = if (q.isEmpty()) {
        addons
    } else {
        addons.filter { addon ->
            addon.displayName.lowercase().contains(q) ||
                addon.id.lowercase().contains(q) ||
                addon.resources.any { it.lowercase().contains(q) }
        }
    }
    return distinctAddonRows(matching)
}

/** The STATUS line in the sheet, worded exactly as the TV panel words it. */
internal fun mobileAddonStatusLine(
    addon: InstalledAddon,
    health: AddonsViewModel.AddonHealth?,
    context: android.content.Context? = null
): String = when {
    !addon.enabled -> context?.getString(R.string.addons_status_disabled)
        ?: "DISABLED — kept installed, not used anywhere"
    health == null -> context?.getString(R.string.addons_status_unknown)
        ?: "Unknown — CHECK HEALTH to verify"
    health.healthy -> context?.getString(R.string.addons_status_online) ?: "Online"
    health.timedOut -> context?.getString(R.string.addons_status_timeout) ?: "Offline"
    else -> context?.getString(R.string.addons_status_offline) ?: "Offline"
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AddonsScreenMobile(
    onBack: () -> Unit,
    viewModel: AddonsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val addons by viewModel.addons.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val urlWarning by viewModel.urlWarning.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    val checkingHealth by viewModel.checkingHealth.collectAsStateWithLifecycle()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()
    val activeProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val profileLocked = com.kennyb1201.kbstream.data.addon.AddonsGuard.hidden(activeProfile)
    val readOnly = com.kennyb1201.kbstream.data.addon.AddonsGuard.viewOnly(activeProfile)
    val keyRingState by com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.stateFlow
        .collectAsStateWithLifecycle()
    val ringLocked = com.kennyb1201.kbstream.data.sync.SupabaseSync.isSignedIn() &&
        keyRingState != com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.State.UNLOCKED

    if (profileLocked) {
        MobileTheme {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KBVoid)
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MobileBackButton(onBack = onBack)
                Text(
                    text = stringResource(R.string.addons_title),
                    color = KBAccentText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 12.dp)
                )
                Text(
                    text = stringResource(R.string.profile_edit_parent_pin_needed),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
        return
    }

    var filterQuery by remember { mutableStateOf("") }
    var selectedUrl by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var addUrl by remember { mutableStateOf("") }
    // The TV screen's fix, mirrored: the sheet stays up until the add ANSWERS,
    // so its own loading state and the error a refused manifest produces are
    // seen instead of a sheet that vanished on the press.
    var addPending by remember { mutableStateOf(false) }
    var addSawLoading by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<InstalledAddon?>(null) }
    var renameText by remember { mutableStateOf("") }
    var removeTarget by remember { mutableStateOf<InstalledAddon?>(null) }
    var showCopyDialog by remember { mutableStateOf(false) }

    // ── Home rail manager ───────────────────────────────────────────
    //
    // Two callers leave a one-shot request behind and then navigate here:
    // Home's "all rails are hidden" card and Settings' "Home / Collections"
    // row. It is consumed on entry either way, so it can never re-open the
    // manager on a later, unrelated visit.
    var showCatalogManager by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (HomeRailManagerRequest.consume()) showCatalogManager = true
    }
    val catalogConfigurations by viewModel.catalogConfigurations
        .collectAsStateWithLifecycle()
    val collectionsState by viewModel.collections.collectAsStateWithLifecycle()
    val homeOrderVersion by viewModel.homeOrderVersion.collectAsStateWithLifecycle()
    var collectionUrlInput by remember { mutableStateOf("") }
    // A BUILT-IN rail being renamed (Continue Watching, Upcoming, a built
    // catalog). Kept apart from the catalog target below because a built-in has
    // no catalog to write to - its name lives in the arrangement's rename map.
    var renameBuiltinKey by remember { mutableStateOf<String?>(null) }
    var renameBuiltinDraft by remember { mutableStateOf("") }
    var renameBuiltinHasOverride by remember { mutableStateOf(false) }
    var renameCatalogTarget by remember { mutableStateOf<CatalogConfiguration?>(null) }
    var renameCatalogDraft by remember { mutableStateOf("") }
    // The Library lists pinned to Home, and the revision that re-reads them.
    // A pin is its own blob: nothing in the arrangement state bumps when one is
    // moved, renamed or removed here, so the manager owns its own read - the
    // same shape the TV screen's manager uses.
    var libraryPinsRevision by remember { mutableStateOf(0) }
    var renameLibraryPin by remember { mutableStateOf<LibraryHomeRailPin?>(null) }
    var renameLibraryDraft by remember { mutableStateOf("") }

    // Collections profile import. The phone always has DocumentsUI, but the TV
    // screen's two-step fallback is kept: a custom ROM may still ship no
    // handler, and the view model has the message for it.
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

    val rows = remember(addons, filterQuery) {
        mobileAddonRows(addons, filterQuery)
    }
    val addonListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val selectedAddon = addons.firstOrNull { it.manifestUrl == selectedUrl }

    MobileTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The shared arrow, top-left of the header. It runs the pop
                // AppRoot's BackHandler runs for this screen (returnTo), so
                // the two answers agree - the TV page's own BACK never did.
                MobileBackButton(onBack = onBack)
                Text(
                    text = stringResource(R.string.addons_title),
                    color = KBAccentText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.weight(1f))
                KBBadgePill(
                    text = when (addons.size) {
                        0 -> stringResource(R.string.addons_none_installed)
                        1 -> stringResource(R.string.addons_one_installed)
                        else -> stringResource(
                            R.string.addons_many_installed,
                            addons.size
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!readOnly) {
                    KBButton(
                        label = if (refreshing) {
                            stringResource(R.string.addons_refreshing_upper)
                        } else {
                            stringResource(R.string.addons_refresh_all)
                        },
                        enabled = true,
                        onClick = { if (!refreshing && !isLoading) viewModel.refreshAllManifests() }
                    )
                }
                KBButton(
                    label = if (checkingHealth) {
                        stringResource(R.string.addons_checking_upper)
                    } else {
                        stringResource(R.string.addons_check_health)
                    },
                    enabled = !checkingHealth && !refreshing && !isLoading,
                    onClick = viewModel::checkHealth
                )
                if (!readOnly) {
                    KBButton(
                        label = stringResource(R.string.addons_add),
                        onClick = { showAddDialog = true }
                    )
                    KBButton(
                        label = stringResource(R.string.addons_copy_from_profile),
                        enabled = profiles.any { it.id != activeProfile?.id },
                        onClick = { showCopyDialog = true }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(KBAccent.copy(alpha = 0.35f))
            )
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
            error?.let { text ->
                MobileAddonBanner(
                    text = text,
                    isError = true,
                    onDismiss = viewModel::clearError
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            status?.let { text ->
                MobileAddonBanner(
                    text = text,
                    isError = false,
                    onDismiss = viewModel::clearStatus
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (addons.isEmpty()) {
                EmptyAddonsMobile(
                    onAdd = { showAddDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            } else {
                KBTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = stringResource(R.string.addons_filter_placeholder),
                    leading = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = KBTextLo,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                if (rows.isEmpty()) {
                    MobileStatus(
                        message = stringResource(R.string.addons_no_filter_matches),
                        modifier = Modifier.weight(1f),
                        centeredVertically = true
                    )
                } else {
                    LazyColumn(
                        state = addonListState,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .mobileScrollbar(addonListState)
                    ) {
                        items(
                            items = rows,
                            key = { addon -> addon.manifestUrl },
                            contentType = { "addon-row" }
                        ) { addon ->
                            // Typing in the filter, or removing an add-on,
                            // re-forms this list; a row now leaves and the rest
                            // close the gap instead of re-rendering in one
                            // frame.
                            Box(modifier = Modifier.then(kbAnimateItem())) {
                                AddonRowMobile(
                                    addon = addon,
                                    health = health[addon.manifestUrl],
                                    onClick = { selectedUrl = addon.manifestUrl }
                                )
                            }
                        }
                    }
                }
            }
        }

        selectedAddon?.let { addon ->
            KBModalSheet(onDismissRequest = { selectedUrl = null }) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    addonSheetItems(
                        addon = addon,
                        health = health[addon.manifestUrl],
                        refreshing = refreshing,
                        readOnly = readOnly,
                        onMoveUp = { viewModel.moveAddonAtManifest(addon.manifestUrl, -1) },
                        onMoveDown = { viewModel.moveAddonAtManifest(addon.manifestUrl, 1) },
                        onRename = {
                            renameText = addon.customName ?: addon.name
                            renameTarget = addon
                            selectedUrl = null
                        },
                        onOpenManifest = { openManifest(context, addon.manifestUrl) },
                        // The add-on's own settings page, not its manifest
                        // (2026-12-10).
                        onConfigure = AddonConfigureUrl
                            .forManifest(addon.manifestUrl)
                            ?.let { url -> { openManifest(context, url) } },
                        onRefresh = { viewModel.refreshManifestByUrl(addon.manifestUrl) },
                        onToggleEnabled = { enabled ->
                            viewModel.setAddonEnabledAtManifest(addon.manifestUrl, enabled)
                        },
                        onRemove = {
                            removeTarget = addon
                            selectedUrl = null
                        }
                    )
                }
            }
        }

        if (urlWarning != null) {
            TouchDialogHost(onDismissRequest = viewModel::dismissPendingUrl) {
                KBDialogPanel(title = stringResource(R.string.addons_url_warning_title)) {
                    Text(
                        text = stringResource(R.string.addons_url_warning_body),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            modifier = Modifier.weight(1f),
                            onClick = viewModel::dismissPendingUrl
                        )
                        KBButton(
                            label = stringResource(R.string.addons_add),
                            modifier = Modifier.weight(1f),
                            onClick = viewModel::confirmPendingUrl
                        )
                    }
                }
            }
        }

        if (showAddDialog) {
            AddAddonDialogMobile(
                url = addUrl,
                isLoading = isLoading,
                onUrlChange = { addUrl = it },
                onDismiss = {
                    showAddDialog = false
                    addPending = false
                    addSawLoading = false
                    addUrl = ""
                },
                onAdd = {
                    viewModel.addAddon(addUrl)
                    addPending = true
                },
                onAddPreset = { presetUrl ->
                    viewModel.addAddon(presetUrl)
                    addPending = true
                }
            )
        }

        // Closes on the RESULT: sooner hid the progress and the refusal, and a
        // failure keeps the URL in the field for a correction.
        LaunchedEffect(isLoading) {
            if (!addPending) return@LaunchedEffect
            if (isLoading) {
                addSawLoading = true
                return@LaunchedEffect
            }
            if (!addSawLoading) return@LaunchedEffect
            addSawLoading = false
            addPending = false
            showAddDialog = false
            if (error == null) addUrl = ""
        }

        renameTarget?.let { addon ->
            RenameAddonDialogMobile(
                currentName = renameText,
                onNameChange = { renameText = it },
                onDismiss = { renameTarget = null },
                onSave = {
                    viewModel.renameAddonAtManifest(addon.manifestUrl, renameText)
                    renameTarget = null
                }
            )
        }

        removeTarget?.let { addon ->
            ConfirmRemoveAddonDialogMobile(
                addonName = addon.displayName,
                onDismiss = { removeTarget = null },
                onConfirm = {
                    // B6: duplicate ids must remove only the row's exact manifest.
                    viewModel.removeAddonAtManifest(addon.manifestUrl)
                    removeTarget = null
                }
            )
        }

        if (showCopyDialog) {
            CopyAddonsDialogMobile(
                profiles = profiles.filter { it.id != activeProfile?.id },
                loadAddons = { profileId, pin -> viewModel.copySourceAddons(profileId, pin) },
                onImport = { picked ->
                    AddonManager.getInstance(context).importAddons(picked)
                    // The list on screen is this profile's; re-read it so the
                    // copied add-ons appear immediately.
                    viewModel.refresh()
                    showCopyDialog = false
                },
                onDismiss = { showCopyDialog = false }
            )
        }

        if (showCatalogManager) {
            val libraryPins = remember(libraryPinsRevision) {
                LibraryHomeRails.pins(context)
            }
            HomeManagerDialogMobile(
                configurations = catalogConfigurations,
                collectionsState = collectionsState,
                homeOrderVersion = homeOrderVersion,
                // The manager matches what Home draws for this profile: a kids
                // profile has no Top Today built-ins but has its own kids
                // rails, and a guest profile has its own rails after them.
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
                // The manager confirms the removal itself before calling this.
                onRemoveCollectionProfile = viewModel::removeCollectionProfileUrl,
                onToggle = { config, show ->
                    viewModel.setCatalogShowOnHomeAtManifest(
                        config.addonManifestUrl,
                        config.catalog.type,
                        config.catalog.id,
                        show
                    )
                },
                onToggleAll = viewModel::setAllCatalogsShowOnHome,
                onCatalogMove = { config, delta ->
                    viewModel.moveCatalogArrangement(config, delta)
                },
                onCollectionPin = viewModel::toggleCollectionPinned,
                onCollectionHide = viewModel::toggleCollectionHidden,
                onCollectionMove = viewModel::moveCollection,
                onBuiltinHide = viewModel::toggleBuiltinRailHidden,
                onBuiltinMove = viewModel::moveBuiltinRail,
                onBuiltinRename = { key ->
                    val order = KBHomeOrderPrefs.get(context)
                    renameBuiltinKey = key
                    // Seed the field with what the viewer sees now, so renaming
                    // a renamed rail edits the name instead of starting blank.
                    val customName = collectionsState.customCatalogs
                        .firstOrNull { catalog ->
                            KBHomeOrderPrefs.customCatalogKey(catalog.id) == key
                        }
                        ?.name
                    renameBuiltinDraft = order.renames[key]
                        ?: customName
                        ?: KBHomeOrderPrefs.builtinDefaultTitle(context, key).orEmpty()
                    renameBuiltinHasOverride = order.renames[key] != null
                },
                onRename = { config ->
                    renameCatalogDraft = config.catalog.displayName
                    renameCatalogTarget = config
                },
                // A Library list's row carries the pin for its NAME (rename
                // writes the pin's stored name and remove unpins), but its
                // arrows are the same arrows every other row has: the Home ORDER
                // decides where the rail sits, so a move is an arrangement edit
                // and syncs as one. The pins blob is left alone.
                libraryPins = libraryPins,
                onLibraryMove = { pin, delta -> viewModel.moveLibraryRail(pin.key, delta) },
                onLibraryRename = { pin ->
                    renameLibraryPin = pin
                    renameLibraryDraft = pin.name
                },
                onLibraryRemove = { pin ->
                    LibraryHomeRails.setPinned(context, pin, false)
                    libraryPinsRevision += 1
                },
                onResetArrangement = { viewModel.resetHomeArrangement() },
                onDismiss = { showCatalogManager = false }
            )
        }

        renameLibraryPin?.let { pin ->
            RenameRailDialogMobile(
                heading = stringResource(R.string.addons_rename_library_rail),
                currentName = renameLibraryDraft,
                // A pin's stored name IS its rail's heading, so there is no
                // default to reset to - the RESET row is not offered.
                hasCustomName = false,
                onNameChange = { renameLibraryDraft = it },
                onDismiss = { renameLibraryPin = null },
                onSave = {
                    LibraryHomeRails.renamePinned(context, pin, renameLibraryDraft)
                    libraryPinsRevision += 1
                    renameLibraryPin = null
                },
                onReset = { renameLibraryPin = null }
            )
        }

        renameBuiltinKey?.let { builtinKey ->
            RenameRailDialogMobile(
                heading = stringResource(R.string.addons_rename_rail),
                currentName = renameBuiltinDraft,
                hasCustomName = renameBuiltinHasOverride,
                onNameChange = { renameBuiltinDraft = it },
                onDismiss = { renameBuiltinKey = null },
                onSave = {
                    if (renameBuiltinDraft.trim().isNotEmpty()) {
                        viewModel.renameRail(builtinKey, renameBuiltinDraft)
                    }
                    renameBuiltinKey = null
                },
                onReset = {
                    // An empty name is how the store spells "no custom title".
                    viewModel.renameRail(builtinKey, "")
                    renameBuiltinKey = null
                }
            )
        }

        renameCatalogTarget?.let { target ->
            RenameRailDialogMobile(
                heading = stringResource(R.string.addons_rename_catalog),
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddonRowMobile(
    addon: InstalledAddon,
    health: AddonsViewModel.AddonHealth?,
    onClick: () -> Unit
) {
    KBCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            AddonTileMobile(
                name = addon.displayName,
                logoUrl = addon.logo,
                size = 42,
                fontSize = 20
            )
            Column(
                modifier = Modifier
                    .padding(start = 12.dp)
                    .weight(1f)
            ) {
                Text(
                    text = addon.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (addon.enabled) KBTextHi else KBTextLo
                )
                Text(
                    text = addon.resources
                        .map { it.uppercase() }
                        .joinToString(" • ")
                        .ifBlank { stringResource(R.string.addons_no_resources) },
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    if (!addon.enabled) {
                        AddonPill(
                            text = stringResource(R.string.addons_off_pill),
                            color = KBTextLo
                        )
                    }
                    if (addon.catalogs.isNotEmpty()) {
                        AddonPill(
                            text = stringResource(R.string.addons_1_value, addon.catalogs.size) +
                                if (addon.catalogs.size == 1) {
                                    stringResource(R.string.addons_catalog_singular)
                                } else {
                                    stringResource(R.string.addons_detail_catalogs)
                                },
                            color = KBAccentText
                        )
                    }
                    health?.let { h ->
                        AddonPill(
                            text = if (h.healthy) {
                                stringResource(R.string.addons_online_upper)
                            } else {
                                stringResource(R.string.addons_offline_upper)
                            },
                            color = if (h.healthy) KBSuccess else KBDanger
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddonPill(text: String, color: androidx.compose.ui.graphics.Color) {
    KBBadgePill(text = text, dotColor = color, contentColor = color)
}

private fun LazyListScope.addonSheetItems(
    addon: InstalledAddon,
    health: AddonsViewModel.AddonHealth?,
    refreshing: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: () -> Unit,
    onOpenManifest: () -> Unit,
    /** Null when no configure page can be named, so no dead button is drawn. */
    onConfigure: (() -> Unit)? = null,
    onRefresh: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRemove: () -> Unit,
    readOnly: Boolean = false
) {
    item(key = "header") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AddonTileMobile(
                name = addon.displayName,
                logoUrl = addon.logo,
                size = 52,
                fontSize = 24
            )
            Column(
                modifier = Modifier
                    .padding(start = 14.dp)
                    .weight(1f)
            ) {
                KBPanelHeading(title = addon.displayName)
                if (addon.customName != null) {
                    Text(
                        text = stringResource(R.string.addons_custom_name),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
    }

    addon.description?.takeIf { it.isNotBlank() }?.let { description ->
        item(key = "description") {
            Text(
                text = description,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    item(key = "detail-id") {
        AddonDetailLine(
            label = stringResource(R.string.addons_detail_id),
            value = addon.id
        )
    }
    item(key = "detail-version") {
        AddonDetailLine(
            label = stringResource(R.string.addons_detail_version),
            value = addon.version ?: "—"
        )
    }
    item(key = "detail-resources") {
        AddonDetailLine(
            label = stringResource(R.string.addons_detail_resources),
            value = addon.resources.joinToString(", ").ifBlank { "—" }
        )
    }
    item(key = "detail-types") {
        AddonDetailLine(
            label = stringResource(R.string.addons_detail_types),
            value = addon.types.joinToString(", ").ifBlank { "—" }
        )
    }
    item(key = "detail-catalogs") {
        AddonDetailLine(
            label = stringResource(R.string.addons_detail_catalogs),
            value = addon.catalogs.size.toString()
        )
    }
    item(key = "detail-status") {
        AddonDetailLine(
            label = stringResource(R.string.addons_detail_status),
            value = mobileAddonStatusLine(addon, health, LocalContext.current)
        )
    }
    health?.let { checked ->
        item(key = "detail-health-age") {
            AddonDetailLine(
                label = stringResource(R.string.addons_health_age_label),
                value = stringResource(
                    R.string.addons_health_checked,
                    com.kennyb1201.kbstream.ui.addons.addonHealthAgeLabel(checked.checkedAt)
                )
            )
        }
    }

    item(key = "manifest-label") {
        Text(
            text = stringResource(R.string.addons_detail_manifest),
            color = KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
    item(key = "manifest-url") {
        com.kennyb1201.kbstream.ui.addons.ManifestUrlBlock(url = addon.manifestUrl)
    }

    if (!readOnly) {
        item(key = "move") {
            SheetActionRow(
                firstLabel = stringResource(R.string.addons_move_up),
                onFirst = onMoveUp,
                secondLabel = stringResource(R.string.addons_move_down),
                onSecond = onMoveDown
            )
        }
        item(key = "rename") {
            SheetActionRow(
                firstLabel = stringResource(R.string.addons_rename),
                onFirst = onRename,
                secondLabel = stringResource(R.string.addons_detail_manifest),
                onSecond = onOpenManifest
            )
        }
    }
    // Copied to a local so the smart cast is on one name.
    val configure = onConfigure
    if (configure != null && !readOnly) {
        item(key = "configure") {
            KBButton(
                label = stringResource(R.string.addons_configure_addon),
                modifier = Modifier.fillMaxWidth(),
                onClick = configure
            )
        }
    }
    if (!readOnly) {
    item(key = "enabled") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_enabled),
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            KBSwitch(
                checked = addon.enabled,
                onCheckedChange = { onToggleEnabled(it) }
            )
        }
    }
    item(key = "refresh") {
        KBSheetRow(
            label = if (refreshing) {
                stringResource(R.string.addons_refreshing)
            } else {
                stringResource(R.string.addons_refresh)
            },
            isEnabled = !refreshing,
            description = if (refreshing) {
                stringResource(R.string.addons_refresh_wait)
            } else {
                null
            },
            showChevron = true,
            onClick = onRefresh
        )
    }
    item(key = "remove") {
        KBButton(
            label = stringResource(R.string.addons_remove),
            danger = true,
            modifier = Modifier.fillMaxWidth(),
            onClick = onRemove
        )
    }
    }
}

@Composable
private fun SheetActionRow(
    firstLabel: String,
    onFirst: () -> Unit,
    secondLabel: String,
    onSecond: () -> Unit,
    secondEnabled: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        KBSheetRow(
            label = firstLabel,
            showChevron = true,
            onClick = onFirst
        )
        KBSheetRow(
            label = secondLabel,
            isEnabled = secondEnabled,
            description = if (!secondEnabled) {
                stringResource(R.string.addons_refresh_wait)
            } else {
                null
            },
            showChevron = true,
            onClick = onSecond
        )
    }
}

@Composable
private fun AddonDetailLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(86.dp)
        )
        Text(
            text = value,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AddonTileMobile(
    name: String,
    logoUrl: String?,
    size: Int,
    fontSize: Int
) {
    val initial = remember(name) {
        name.trim().firstOrNull()?.uppercase() ?: "?"
    }
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(KBShapeCard)
            .background(KBVoid),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = KBTextHi,
            fontSize = fontSize.sp,
            fontWeight = FontWeight.Bold
        )
        if (!logoUrl.isNullOrBlank()) {
            // The letter stays underneath: while the image loads, or if it
            // fails, the tile is still the add-on's initial.
            AsyncImage(
                model = rememberLogoRequest(
                    LocalContext.current,
                    logoUrl,
                    size.toFloat(),
                    size.toFloat()
                ),
                contentDescription = name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(size.dp * 0.16f)
            )
        }
    }
}

@Composable
private fun MobileAddonBanner(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    KBCard(
        onClick = onDismiss,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = text,
                color = if (isError) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.addons_dismiss),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}

@Composable
private fun EmptyAddonsMobile(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        MobileStatus(
            title = stringResource(R.string.addons_no_installed_title),
            message = stringResource(R.string.addons_no_installed_body),
            actionLabel = stringResource(R.string.addons_add_addon),
            onAction = onAdd,
            tone = MobileStatusTone.Card
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddAddonDialogMobile(
    url: String,
    isLoading: Boolean,
    onUrlChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onAddPreset: (String) -> Unit
) {
    var addUrlRevealed by remember { mutableStateOf(false) }
    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.addons_add_dialog_title),
            subtitle = stringResource(R.string.addons_add_dialog_body_phone)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            KBTextField(
                                value = url,
                                onValueChange = onUrlChange,
                                placeholder = stringResource(
                                    R.string.addons_manifest_url_placeholder
                                ),
                                modifier = Modifier.weight(1f),
                                visualTransformation = if (addUrlRevealed) {
                                    androidx.compose.ui.text.input.VisualTransformation.None
                                } else {
                                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            MobileFilterChip(
                                label = stringResource(
                                    if (addUrlRevealed) R.string.guide_hide else R.string.settings_show
                                ),
                                selected = false,
                                onClick = { addUrlRevealed = !addUrlRevealed }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(onPaste = onUrlChange)
                        }

                        Text(
                            text = stringResource(R.string.addons_quick_add),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AddonPresets.forEach { (name, presetUrl) ->
                                KBButton(
                                    label = name.uppercase(),
                                    enabled = !isLoading,
                                    onClick = { onAddPreset(presetUrl) }
                                )
                            }
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                KBButton(
                    label = if (isLoading) {
                        stringResource(R.string.addons_adding)
                    } else {
                        stringResource(R.string.addons_add)
                    },
                    enabled = !isLoading && url.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = onAdd
                )
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun RenameAddonDialogMobile(
    currentName: String,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.addons_rename_addon_title),
            subtitle = stringResource(R.string.addons_rename_hint)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                item {
                    KBTextField(
                        value = currentName,
                        onValueChange = onNameChange,
                        placeholder = stringResource(R.string.addons_name_placeholder)
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                KBButton(
                    label = stringResource(R.string.action_save),
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = onSave
                )
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun ConfirmRemoveAddonDialogMobile(
    addonName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(R.string.addons_remove_title_phone)) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.addons_remove_body, addonName),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                // CANCEL first, like every other destructive confirm in the
                // app: the safe choice is the left-hand one.
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss
                )
                KBButton(
                    label = stringResource(R.string.addons_remove),
                    danger = true,
                    modifier = Modifier.weight(1f),
                    onClick = onConfirm
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopyAddonsDialogMobile(
    profiles: List<ProfileManager.Profile>,
    loadAddons: (String, String?) -> List<InstalledAddon>,
    onImport: (List<InstalledAddon>) -> Unit,
    onDismiss: () -> Unit
) {
    var sourceId by remember { mutableStateOf(profiles.firstOrNull()?.id) }
    var sourcePin by remember { mutableStateOf("") }
    var sourceUnlocked by remember(sourceId) {
        mutableStateOf(
            profiles.firstOrNull { it.id == sourceId }?.let {
                !com.kennyb1201.kbstream.data.addon.AddonCopyGate.requiresPin(it)
            } ?: true
        )
    }
    var pinError by remember(sourceId) { mutableStateOf(false) }
    // distinctAddonRows, like the main list: a profile CAN hold the same
    // manifestUrl twice (a hand-edited prefs blob, a profile merge), and this
    // list is keyed by manifestUrl - a duplicate key is a hard crash, and this
    // is the one surface that reads ANOTHER profile's installs, where the blob
    // was not written by this screen's own flow.
    // Batch A: PIN-protected source is never read before verification.
    val sourceAddons = remember(sourceId, sourceUnlocked, sourcePin) {
        if (!sourceUnlocked) emptyList() else
            sourceId?.let { id -> loadAddons(id, sourcePin) }.orEmpty()
                .let(::distinctAddonRows)
    }
    var selected by remember(sourceId, sourceUnlocked, sourcePin) {
        mutableStateOf(sourceAddons.map { it.manifestUrl }.toSet())
    }

    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.addons_copy_dialog_title),
            subtitle = stringResource(R.string.addons_copy_dialog_subtitle),
            fillHeight = true
        ) {
            val listState = rememberLazyListState()
            if (profiles.isEmpty()) {
                Text(
                    text = stringResource(R.string.addons_copy_no_other_profile),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    item(key = "profiles") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            profiles.forEach { profile ->
                                MobileFilterChip(
                                    label = profile.name,
                                    selected = profile.id == sourceId,
                                    onClick = {
                                        sourceId = profile.id
                                        sourcePin = ""
                                        pinError = false
                                        sourceUnlocked = !com.kennyb1201.kbstream.data.addon
                                            .AddonCopyGate.requiresPin(profile)
                                    }
                                )
                            }
                        }
                    }
                    val selectedProfile = profiles.firstOrNull { it.id == sourceId }
                    if (!sourceUnlocked && selectedProfile != null) {
                        item(key = "copy-pin") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.profile_picker_enter_pin_title),
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                KBTextField(
                                    value = sourcePin,
                                    onValueChange = {
                                        sourcePin = it.filter(Char::isDigit).take(4)
                                        pinError = false
                                    },
                                    placeholder = stringResource(R.string.trakt_pin_placeholder),
                                    modifier = Modifier.fillMaxWidth(),
                                    visualTransformation =
                                        androidx.compose.ui.text.input.PasswordVisualTransformation()
                                )
                                if (pinError) {
                                    Text(
                                        text = stringResource(R.string.profile_pin_incorrect),
                                        color = KBDanger,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                KBButton(
                                    label = stringResource(R.string.settings_show),
                                    onClick = {
                                        if (com.kennyb1201.kbstream.data.addon.AddonCopyGate
                                                .verify(selectedProfile, sourcePin)
                                        ) {
                                            sourceUnlocked = true
                                        } else {
                                            pinError = true
                                        }
                                    }
                                )
                            }
                        }
                    }
                    if (sourceUnlocked && sourceAddons.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = stringResource(R.string.addons_copy_no_addons),
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        items(
                            items = sourceAddons,
                            key = { it.manifestUrl },
                            contentType = { "addon-source-chip" }
                        ) { addon ->
                            val checked = addon.manifestUrl in selected
                            MobileFilterChip(
                                label = addon.displayName,
                                selected = checked,
                                onClick = {
                                    selected = if (checked) {
                                        selected - addon.manifestUrl
                                    } else {
                                        selected + addon.manifestUrl
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.addons_copy_selected),
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onImport(sourceAddons.filter { it.manifestUrl in selected })
                        }
                    )
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

/** Opens the manifest in a browser; no browser means nothing to do. */
private fun openManifest(context: android.content.Context, url: String) {
    if (!com.kennyb1201.kbstream.data.addon.AddonUrlPolicy.isOpenableExternal(url)) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        // No browser on this device: the URL is already visible in the sheet.
    }
}

