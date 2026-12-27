package com.kennyb1201.kbstream.ui.addons

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonManifest
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.CatalogConfiguration
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.data.addon.ManifestCatalog
import com.kennyb1201.kbstream.data.addon.mergeRefreshedCatalogs
import com.kennyb1201.kbstream.data.addon.setAllCatalogsVisible
import com.kennyb1201.kbstream.data.catalogs.CustomCatalog
import com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore
import com.kennyb1201.kbstream.data.kb.KBHomeOrder
import com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
import com.kennyb1201.kbstream.data.kb.KBProfilePrefs
import com.kennyb1201.kbstream.data.kb.KBRepository
import com.kennyb1201.kbstream.data.kb.moveRailInHomeColumn
import com.kennyb1201.kbstream.data.kb.BrowseHomeRail
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts
import com.kennyb1201.kbstream.data.kb.browseHomeRails
import com.kennyb1201.kbstream.data.kb.toggleCollectionPin
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

// The manager and the repository are the shared instances, from the graph, so
// catalog changes are still seen instantly by HomeViewModel's watcher (a fresh
// AddonManager would hold a stale StateFlow and Home would never pick up
// reorder/show-hide changes).
@HiltViewModel
class AddonsViewModel @Inject constructor(
    application: Application,
    private val addonManager: AddonManager,
    private val repository: AddonRepository,
    private val kbRepository: KBRepository
) : AndroidViewModel(application) {

    private val _addons = MutableStateFlow<List<InstalledAddon>>(emptyList())
    val addons: StateFlow<List<InstalledAddon>> = _addons.asStateFlow()

    /**
     * Every catalog across every addon in one global order — the exact
     * sequence the catalog manager edits and Home renders.
     */
    private val _catalogConfigurations =
        MutableStateFlow<List<CatalogConfiguration>>(emptyList())

    val catalogConfigurations: StateFlow<List<CatalogConfiguration>> =
        _catalogConfigurations.asStateFlow()

    /**
     * addonId -> manifestUrl, so rail keys match Home exactly. Home builds
     * its rail keys from the manifest BASE URL (KBHomeOrderPrefs.addonKey
     * takes the baseUrl the rail was loaded from); keying by addon id here
     * wrote arrangement keys Home could never match, so reordered catalogs
     * fell back to their default slots on Home while the manager claimed
     * otherwise.
     */
    private val manifestUrlByAddonId: Map<String, String>
        get() = _addons.value.associate { it.id to it.manifestUrl }

    /**
     * Imported KB collections: import URL list plus each loaded
     * collection (title, folder count) so the home manager can arrange
     * them among addon catalog rails and import/remove profile URLs.
     */
    data class ManagedCollection(
        val key: String,
        val title: String,
        val folderCount: Int,
        val isPinned: Boolean,
        val isHidden: Boolean
    )

    data class CollectionUiState(
        val profileUrls: List<String> = emptyList(),
        val collections: List<ManagedCollection> = emptyList(),
        /**
         * The viewer's own built catalogs (the Catalog Builder's rule sets), in
         * builder order. The home manager lists one row each - `custom:` keys -
         * so a hand-composed rail is moved and hidden beside every other rail
         * rather than only from the builder.
         */
        val customCatalogs: List<CustomCatalog> = emptyList(),
        /**
         * The browse rails that have chips in them, in the order Home draws
         * them (genres & tags, services & networks, studios, decades,
         * collections). The manager lists one row per rail - each is pinned,
         * moved and hidden on its own - and takes the rail's name and its
         * chip count from here.
         */
        val browseRails: List<BrowseHomeRail> = emptyList(),
        val statusMessage: String? = null
    )

    private val _collections =
        MutableStateFlow(CollectionUiState())
    val collections: StateFlow<CollectionUiState> =
        _collections.asStateFlow()

    /**
     * Bumped on every home-arrangement write. Catalog arrangement moves
     * often leave addon/catalog state EQUAL (StateFlow dedupes, no
     * recomposition) while only the prefs order changed — the manager
     * dialog keys its row layout on this counter so every move re-renders
     * instantly instead of looking dead.
     */
    private val _homeOrderVersion = MutableStateFlow(0)
    val homeOrderVersion: StateFlow<Int> =
        _homeOrderVersion.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Batch G: a warn-and-allow URL waiting for explicit confirmation. */
    private val _urlWarning = MutableStateFlow<String?>(null)
    val urlWarning: StateFlow<String?> = _urlWarning.asStateFlow()
    private var pendingWarningUrl: String? = null

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    /** Health of every installed add-on (manifest reachable + usable). */
    data class AddonHealth(
        val healthy: Boolean,
        val checkedAt: Long,
        /** Batch E: distinguish a timeout from an unreachable add-on. */
        val timedOut: Boolean = false
    )

    private fun str(resId: Int, vararg args: Any): String =
        getApplication<Application>().getString(resId, *args)

    private val _health = MutableStateFlow<Map<String, AddonHealth>>(emptyMap())
    val health: StateFlow<Map<String, AddonHealth>> = _health.asStateFlow()

    private val _checkingHealth = MutableStateFlow(false)
    val checkingHealth: StateFlow<Boolean> = _checkingHealth.asStateFlow()

    init {
        refresh()
        checkHealth()
        observeProfileSwitches()
        observeCustomCatalogChanges()
    }

    /**
     * Keeps the manager's copy of the built catalogs current.
     *
     * They are composed on a screen of their own, so without this the manager's
     * row list would be whatever it read the last time the Add-ons screen was
     * opened - a catalog just built would be missing from it (and one just
     * deleted would still be listed) until the app restarted. The revision is
     * the same signal Home rebuilds its rails from, so both surfaces see an edit
     * in the same turn.
     */
    private fun observeCustomCatalogChanges() {
        viewModelScope.launch {
            var first = true
            CustomCatalogStore.revision.collect {
                if (first) {
                    first = false
                    return@collect
                }
                reloadCollections()
            }
        }
    }

    /**
     * Profile-switch reset: this ViewModel is activity-scoped (created once,
     * survives switches) and its snapshot (_addons / _catalogConfigurations
     * / collections) belongs to whichever profile was active at refresh
     * time. Reopening the Addons screen after a switch reused the previous
     * profile's list — its addons "leaked" into the new profile's manager
     * and Home manager UI. Re-read the incoming profile's addon set on
     * switch; health results are also per-set, so drop them.
     */
    private fun observeProfileSwitches() {
        viewModelScope.launch {
            var first = true
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
                .collect {
                    if (first) {
                        first = false
                        return@collect
                    }
                    _health.value = emptyMap()
                    refresh()
                }
        }
    }

    /**
     * Pings every installed add-on's manifest URL and records whether it
     * responded with a usable Stremio manifest. The fetches run in PARALLEL,
     * like [refreshAllManifests]: this button exists to tell the viewer which
     * add-on is dead, and waiting on each dead add-on's timeout in turn made a
     * six-add-on list take a minute to say so. A broken/offline add-on still
     * shows a badge in the list instead of silently returning empty rails.
     */
    fun checkHealth() {
        if (_checkingHealth.value || _refreshing.value) return

        val addons = _addons.value
        if (addons.isEmpty()) return

        viewModelScope.launch {
            _checkingHealth.value = true
            val now = System.currentTimeMillis()
            // Parallel, so health-check latency is the slowest add-on rather
            // than the sum of every add-on's timeout. Off the main thread for
            // the same reason as refreshAllManifests: a slow manifest must not
            // hold the UI coroutine while the list waits for its badges.
            val results =
                coroutineScope {
                    addons.map { addon ->
                        async(Dispatchers.IO) {
                            val result = runCatchingCancellable {
                                val manifest = repository.fetchManifest(addon.manifestUrl)
                                manifest.resources.isNotEmpty() || manifest.catalogs.isNotEmpty()
                            }
                            val healthy = result.getOrDefault(false)
                            val timedOut = !healthy &&
                                result.exceptionOrNull() is java.net.SocketTimeoutException
                            addon.manifestUrl to AddonHealth(
                                healthy = healthy,
                                checkedAt = now,
                                timedOut = timedOut
                            )
                        }
                    }.awaitAll().toMap()
                }

            _health.value = results
            _checkingHealth.value = false
        }
    }

    fun refresh() {
        _addons.value = addonManager.getInstalledAddons()
        _catalogConfigurations.value =
            addonManager.getCatalogConfigurations()
                // Search placeholders (a `isSearch` catalog, or an id/name
                // containing "search") return nothing on a plain browse, so
                // they can never be a useful Home rail and toggling one in
                // the manager has no visible effect either way. Listing them
                // only buried the real rails under rows that did nothing, so
                // they are kept out of the catalog manager entirely.
                .filterNot { it.catalog.isSearchPlaceholder }
                // The pinned Top Today feed is not an ordinary catalog rail on
                // Home: Home fetches it itself and keys it as a built-in row
                // (see KBHomeOrderPrefs.topTodayBuiltinKey). Leaving it in the
                // catalog list would list a second rail for the same row under
                // an "addon:" key Home never draws.
                .filterNot { KBHomeOrderPrefs.topTodayBuiltinKey(it.catalog.id) != null }
        reloadCollections()
    }

    /**
     * Reload the imported-collections slice of the home manager: profile
     * URLs, loaded collections (from cache), and each one's pin/hidden
     * state from the shared home order prefs.
     */
    private fun reloadCollections() {
        val context = getApplication<Application>()
        val prefs = KBHomeOrderPrefs.get(context)
        // loadProfiles is suspend (it can hit the network for uncached
        // profile URLs), so the collection slice resolves in a coroutine;
        // the prefs snapshot is synchronous and cheap.
        viewModelScope.launch {
            val collections = runCatchingCancellable { kbRepository.loadProfiles() }
                .getOrDefault(emptyList())
                .sortedByDescending { it.pinToTop }
            // Fresh imports have never been arranged anywhere: surface them as
            // hidden in the manager (matching Home's default-off rendering).
            val arranged = prefs.pinned.toSet() + prefs.order.toSet() + prefs.hiddenSet
            _collections.value = CollectionUiState(
                profileUrls = KBProfilePrefs.getProfileUrls(context),
                collections = collections.map { collection ->
                    // Alias-migration-aware: re-uploaded profiles with new
                    // ids but same titles keep their arrangement.
                    val key = KBHomeOrderPrefs.resolveArrangementKey(
                        context,
                        collection.id,
                        collection.title
                    )
                    ManagedCollection(
                        key = key,
                        title = collection.title.ifBlank { str(R.string.addons_untitled_collection) },
                        folderCount = collection.folders.size,
                        isPinned = key in prefs.pinned,
                        isHidden = key in prefs.hiddenSet || key !in arranged
                    )
                },
                browseRails = browseHomeRails(BrowseHomeShortcuts.list(context), context),
                customCatalogs = CustomCatalogStore.list(context),
                statusMessage = _collections.value.statusMessage
            )
        }
    }

    // ------------------------------------------------------------------
    // KB collections: import / remove / arrange (home manager)
    // ------------------------------------------------------------------

    fun addCollectionProfileUrl(url: String) {
        val context = getApplication<Application>()
        if (!KBRepository.isPlausibleUrl(url)) {
            _collections.value = _collections.value.copy(
                statusMessage = str(R.string.addons_enter_https_url)
            )
            return
        }
        viewModelScope.launch {
            _collections.value = _collections.value.copy(
                statusMessage = str(R.string.addons_importing)
            )
            val ok = runCatchingCancellable {
                KBProfilePrefs.addProfileUrl(context, url) &&
                    kbRepository.loadProfileForValidation(url).isNotEmpty()
            }.getOrElse { false }
            if (ok) {
                _collections.value = _collections.value.copy(
                    statusMessage = str(R.string.addons_collections_imported)
                )
                refresh()
            } else {
                KBProfilePrefs.removeProfileUrl(context, url)
                kbRepository.evict(url)
                _collections.value = _collections.value.copy(
                    statusMessage = str(R.string.addons_import_failed_profile)
                )
            }
        }
    }

    /**
     * Import a local KB profile JSON document (picked from device
     * storage). The parsed document is stored inside app storage behind a
     * "local:" pseudo-URL so the rest of the pipeline (Home rails, folder
     * screens) treats it exactly like a hosted profile.
     */
    fun importCollectionProfileJson(jsonText: String) {
        if (jsonText.isBlank()) {
            _collections.value = _collections.value.copy(
                statusMessage = str(R.string.addons_pick_json_profile)
            )
            return
        }
        viewModelScope.launch {
            _collections.value = _collections.value.copy(
                statusMessage = str(R.string.addons_importing_file)
            )
            val result = runCatchingCancellable {
                val pseudoUrl = kbRepository.importLocalProfile(jsonText)
                val context = getApplication<Application>()
                if (KBProfilePrefs.addProfileUrl(context, pseudoUrl)) {
                    pseudoUrl
                } else {
                    kbRepository.evict(pseudoUrl)
                    null
                }
            }.getOrElse { null }

            _collections.value = _collections.value.copy(
                statusMessage = str(
                    if (result != null) R.string.addons_collections_file_imported
                    else R.string.addons_import_failed_profile
                )
            )
            if (result != null) refresh()
        }
    }

    fun onCollectionImportFileError() {
        _collections.value = _collections.value.copy(
            statusMessage = str(R.string.addons_could_not_read_file)
        )
    }

    /**
     * TV devices (Fire TV, some Google TVs) ship without the system file
     * picker, so there is nothing for SAF to launch. Tell the user the
     * supported import paths instead of Android's "you don't have an app
     * to do this" toast.
     */
    fun onCollectionImportNoFilePicker() {
        _collections.value = _collections.value.copy(
            statusMessage = str(R.string.addons_no_file_picker)
        )
    }

    fun removeCollectionProfileUrl(url: String) {
        val context = getApplication<Application>()
        KBProfilePrefs.removeProfileUrl(context, url)
        viewModelScope.launch { kbRepository.evict(url) }
        _collections.value = _collections.value.copy(
            statusMessage = str(R.string.addons_collection_source_removed)
        )
        refresh()
    }

    fun toggleCollectionPinned(key: String) {
        // Rule and rationale live with the other pure arrangement transforms
        // (see [toggleCollectionPin] in KBHomeOrderPrefs): pinning lifts the
        // key into the pinned block, unpinning puts it back at the head of the
        // order block — rather than leaving it in neither list, which reads as
        // never-arranged and hides the rail.
        persistHomeOrder(setOf(key)) { prefs -> toggleCollectionPin(prefs, key) }
    }

    fun toggleCollectionHidden(key: String) {
        // Intent comes from the row's DISPLAYED state, not just the stored
        // hidden list: a freshly imported collection is hidden by default
        // WITHOUT a hidden entry ("never arranged"), so keying off
        // hiddenSet alone made the first SHOW click take the hide path and
        // the toggle visibly do nothing.
        // Collections carry their own default-hidden rule in the state
        // snapshot. The Browse row is not a collection and has no such rule -
        // it defaults to VISIBLE - so it falls back to the stored flag rather
        // than to "hidden", which would have made the first HIDE press take
        // the show path and visibly do nothing.
        val currentlyHidden = _collections.value.collections
            .firstOrNull { it.key == key }?.isHidden
            ?: KBHomeOrderPrefs.get(getApplication<Application>()).hiddenSet.contains(key)
        persistHomeOrder(setOf(key)) { prefs ->
            if (currentlyHidden) {
                // SHOW: clear the hidden flag AND arrange the rail. A
                // never-arranged collection only counts as arranged once it
                // sits in pinned/order — otherwise Home re-derives its
                // "hidden by default" state and it never appears.
                prefs.copy(
                    hidden = prefs.hidden - key,
                    order = if (key in prefs.order) {
                        prefs.order
                    } else {
                        prefs.order + key
                    }
                )
            } else {
                // HIDE: also lift it out of pinned/order so the hidden
                // state is the only thing remembered about it.
                prefs.copy(
                    hidden = prefs.hidden + key,
                    pinned = prefs.pinned - key,
                    order = prefs.order - key
                )
            }
        }
    }

    /**
     * Move a collection one slot among VISIBLE home rails (collections and
     * addon catalogs interleaved). Pinned keys stay pinned in their new
     * order. delta = Int.MIN_VALUE jumps to the very top, Int.MAX_VALUE to
     * the very bottom of the visible list.
     */
    fun moveCollection(key: String, delta: Int) {
        moveRailInArrangement(key, delta)
    }

    /**
     * Move a BUILT-IN rail (Continue Watching, Upcoming Schedule).
     *
     * Same transform and same merged visible list as a collection or a
     * catalog: a built-in is arranged, not special-cased. It is not pinnable
     * (see [KBHomeOrderPrefs.isPinnableKey]), so Very Top lands it at the head
     * of the order block - the highest a non-pinnable rail can sit - exactly
     * as it does for a catalog.
     */
    fun moveBuiltinRail(key: String, delta: Int) {
        moveRailInArrangement(key, delta)
    }

    /**
     * Move a PINNED LIBRARY LIST (a Library rail) in the Home column.
     *
     * The same call as a catalog's or a built-in's, because a pinned list is a
     * rail of the same column now: the arrows step it past the catalog above it
     * and stop at the ends of the whole column, instead of only swapping places
     * inside the pinned block at the foot of Home.
     *
     * It writes the home ORDER, never the pins blob: which lists are pinned is a
     * separate statement from where they sit, and a move that rewrote the pins'
     * order would publish a pin edit for a rail that was not pinned or unpinned.
     */
    fun moveLibraryRail(key: String, delta: Int) {
        moveRailInArrangement(key, delta)
    }

    /**
     * Hide or show a BUILT-IN rail.
     *
     * Deliberately NOT [toggleCollectionHidden]: that one derives the current
     * state from the collections snapshot, which holds no built-in rows at all,
     * and its "never arranged counts as hidden" default is the opposite of a
     * built-in's (a built-in is visible until it is hidden).
     *
     * The transform itself lives in [KBHomeOrderPrefs.toggleBuiltinHidden], on
     * the stored flag alone, so the rule is unit-tested rather than asserted by
     * the mere existence of this method (HD-P2-4).
     */
    fun toggleBuiltinRailHidden(key: String) {
        persistHomeOrder(setOf(key)) { prefs -> KBHomeOrderPrefs.toggleBuiltinHidden(prefs, key) }
    }

    /**
     * Rename a rail as drawn on Home: an empty name clears the override and
     * the default title comes back.
     *
     * A title override and not a rename of the underlying thing: nothing about
     * the rail itself changes - only what Home (and the manager) calls it.
     */
    fun renameRail(key: String, name: String) {
        persistHomeOrder { prefs -> KBHomeOrderPrefs.withRename(prefs, key, name) }
    }

    /**
     * Move one ADDON catalog rail inside the merged home arrangement — the
     * same visible list (collections + catalogs interleaved) the manager
     * dialog shows and Home renders. Writes KBHomeOrderPrefs, NOT the
     * addon-global catalog order: the global order only decides default
     * tail positions, so moving there never changed what the dialog (or
     * Home, once any arrangement exists) displayed.
     *
     * delta = -1/+1 steps one slot; Int.MIN_VALUE jumps to the very top,
     * Int.MAX_VALUE to the very bottom.
     */
    fun moveCatalogArrangement(config: CatalogConfiguration, delta: Int) {
        moveRailInArrangement(
            KBHomeOrderPrefs.addonKeyFromManifest(
                config.addonManifestUrl,
                config.catalog.type,
                config.catalog.id
            ),
            delta
        )
    }

    /**
     * Shared reorder core. Works on the merged VISIBLE rail keys — the exact
     * list the manager dialog shows and Home renders, which is the whole Home
     * column including the pinned Library lists (see [moveRailInHomeColumn]):
     *  - ±1 steps one slot, whatever kind of rail is above or below: a catalog
     *    steps down past a pinned Library list, and the list steps up past the
     *    catalog.
     *  - Int.MIN_VALUE (VERY TOP) pins a COLLECTION to the absolute first rail;
     *    any other rail goes to the head of the order block, which is the
     *    highest a rail that cannot be pinned can sit.
     *  - Int.MAX_VALUE (VERY BOTTOM) unpins the key and puts it last in the
     *    column, below the pinned Library lists too.
     */
    private fun moveRailInArrangement(key: String, delta: Int) {
        persistHomeOrder(setOf(key)) { prefs ->
            moveRailInHomeColumn(prefs, homeRailDefaults(), key, delta)
        }
    }

    /**
     * Every ARRANGEABLE rail key in its default order: the built-in rails,
     * then the Browse rails, then the catalog rails, then the collections.
     *
     * The built-ins lead because that is where Home has always drawn them
     * (Continue Watching first, then Upcoming); adding them to this list is
     * what gives them a position to be moved FROM and TO, rather than a
     * hardcoded slot in the rail column.
     *
     * The order is the contract [mergedHomeRailKeys] documents, and it is the
     * one Home falls back to for a rail nothing has arranged (see KBHomeSlots).
     * The manager dialog builds the same list from the same rule, so the row a
     * user aims at is the row a move acts on.
     *
     * One kind is left out: a catalog that is not shown on Home (the manager
     * lists it in its hidden section, with no reorder controls). Every rail
     * that IS on Home has a position here, the Top Today rows included - they
     * are built-ins now (see KBHomeOrderPrefs.BUILTIN_KEYS), so the loader no
     * longer pins them above a slot the manager cannot reach. The exception is
     * a kids profile, whose Home has no Top Today rows at all: they are gone
     * from this list too, so the arrows cannot act on rails nobody can see
     * (see KBHomeOrderPrefs.builtinKeysFor).
     */
    private fun homeRailDefaults(): List<String> {
        val browseKeys = _collections.value.browseRails.map { rail -> rail.key }
        val customKeys = _collections.value.customCatalogs.map { catalog ->
            KBHomeOrderPrefs.customCatalogKey(catalog.id)
        }
        val addonKeys = _catalogConfigurations.value
            .filter { it.catalog.showOnHome }
            // An APP-BUILT row - a Top Today row, a kids row, a guest row - is
            // keyed by its BUILT-IN key on Home (see
            // KBHomeOrderPrefs.builtinKeyForCatalogId), so listing it here under
            // its add-on key would create a second, phantom rail the manager
            // could move and Home could never draw. The profile's own rails are
            // not add-on catalogs at all, so this only ever catches a Top Today
            // row; the wider rule is the one the merge itself uses.
            .filterNot { KBHomeOrderPrefs.builtinKeyForCatalogId(it.catalog.id) != null }
            .map {
                // Batch B3: key each config's rails by its own manifest URL.
                KBHomeOrderPrefs.addonKeyFromManifest(
                    it.addonManifestUrl,
                    it.catalog.type,
                    it.catalog.id
                )
            }
        val collectionKeys = _collections.value.collections.map { it.key }
        // The pinned Library lists are rails of this same column: a move has to
        // know about them or a catalog could never step past one, and Very
        // Bottom would land above them. Read from the store rather than kept in
        // state here - the pins blob is its own row (see LibraryHomeRails) and
        // this list is rebuilt per move, which is soon enough.
        val libraryKeys = com.kennyb1201.kbstream.data.library.LibraryHomeRails
            .pins(getApplication())
            .map { pin -> pin.key }
        // Which built-ins belong to THIS profile: a kids profile does not
        // draw the two Top Today rows (Home swaps its pinned batch for the
        // kids rails), and a guest profile draws its own rails after them -
        // so a rail the profile does not draw is not one its arrangement can
        // aim at, or every arrow near it would move a rail the viewer cannot
        // see (see KBHomeOrderPrefs.builtinKeysFor).
        val kidsMaxAge = com.kennyb1201.kbstream.data.sync.ProfileManager
            .activeProfile.value?.kidsMaxAge
        val isGuest = com.kennyb1201.kbstream.data.sync.ProfileManager.activeIsGuest()
        // Hidden built-ins stay in the list on purpose: like a collection,
        // the key has to remain KNOWN so the merged order can still place it
        // (and so a show/hide leaves the arrangement otherwise untouched).
        // A hidden rail is filtered out by the hidden set, not by omission.
        return KBHomeOrderPrefs.builtinKeysFor(kidsMaxAge, isGuest) +
            browseKeys + customKeys + addonKeys + collectionKeys + libraryKeys
    }

    /**
     * Applies one viewer edit to the arrangement.
     *
     * [touched] is the rail the press ACTED ON, passed through to the store so
     * the edit carries that rail's own placement time (see
     * `KBHomeOrderPrefs.save`). A rename passes nothing: a name is not a
     * placement.
     *
     * A transform that returns the arrangement unchanged - an arrow at the end
     * of the list, a pin toggle on a rail with no pin control - writes nothing.
     * Writing it would stamp this device as the newest arrangement, and claim a
     * placement time for the rail, for a press the viewer saw do nothing.
     */
    /** Batch F2: reset this profile's Home arrangement to defaults (called after confirm). */
    fun resetHomeArrangement() {
        val context = getApplication<Application>()
        KBHomeOrderPrefs.reset(context)
        _homeOrderVersion.value += 1
        refresh()
    }

    private fun persistHomeOrder(
        touched: Set<String> = emptySet(),
        transform: (KBHomeOrder) -> KBHomeOrder
    ) {
        val context = getApplication<Application>()
        val current = KBHomeOrderPrefs.get(context)
        val updated = transform(current)
        if (updated == current) return
        KBHomeOrderPrefs.save(context, updated, touched)
        _homeOrderVersion.value += 1
        refresh()
    }

    fun clearError() {
        _error.value = null
    }

    fun clearStatus() {
        _status.value = null
    }

    fun confirmPendingUrl() {
        val url = pendingWarningUrl ?: return
        pendingWarningUrl = null
        _urlWarning.value = null
        addAddon(url, confirmed = true, allowDowngrade = true)
    }

    fun dismissPendingUrl() {
        pendingWarningUrl = null
        _urlWarning.value = null
    }

    fun addAddon(
        manifestUrl: String,
        confirmed: Boolean = false,
        allowDowngrade: Boolean = false
    ) {
        val cleanUrl = manifestUrl.trim()

        if (cleanUrl.isEmpty()) {
            _error.value = str(R.string.addons_enter_manifest_url)
            return
        }
        // Batch G: clear/private/localhost warn and require confirmation.
        if (!confirmed && com.kennyb1201.kbstream.data.addon.AddonUrlPolicy
                .requiresWarning(cleanUrl)
        ) {
            pendingWarningUrl = cleanUrl
            _urlWarning.value = com.kennyb1201.kbstream.data.addon.AddonUrlPolicy
                .riskOf(cleanUrl).name
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            _status.value = null

            try {
                val manifest = repository.fetchManifest(cleanUrl, allowDowngrade)

                // Reject pages that aren't really Stremio add-ons (e.g. a
                // website's PWA manifest) instead of storing an empty add-on.
                if (!manifest.isUsableAddonManifest()) {
                    _error.value = str(R.string.addons_invalid_manifest_url)
                    return@launch
                }

                // Re-adding an add-on that is already installed is an UPDATE,
                // and it takes the SAME path a refresh does: the manager's
                // merge (see planManifestMerge) keeps every catalog's global
                // slot, carries renames and visibility across, and remaps a
                // swapped catalog id in the Home arrangement. It used to run a
                // per-add-on merge that renumbered that add-on's catalogs from
                // 0 - so re-adding a churning add-on (BingeCat) put its rails
                // back at the top of Home and shuffled every rail under them,
                // while the arrangement kept naming the old ids.
                // Batch B: identity is the exact manifest URL. A second config
                // of an installed add-on id is a valid, separate install.
                val installed =
                    addonManager.getInstalledAddons()
                        .firstOrNull { it.manifestUrl == cleanUrl }

                if (installed != null) {
                    addonManager.updateAddonFromManifest(installed.manifestUrl, manifest)

                    if (installed.manifestUrl != cleanUrl) {
                        // The same add-on served from a NEW address (a rotated
                        // token, a moved endpoint). Adopt the URL the viewer
                        // pasted, and carry the Home arrangement across with it:
                        // an arrangement key embeds the manifest's base URL (see
                        // KBHomeOrderPrefs.addonKey), so without the remap every
                        // rail of this add-on would fall back to its default
                        // slot. The ids are read AFTER the merge, because that
                        // is what the stored catalogs are keyed by now.
                        val moved = addonManager.getInstalledAddons()
                            .firstOrNull { it.manifestUrl == installed.manifestUrl }
                        val remap = moved?.catalogs.orEmpty().associate { catalog ->
                            KBHomeOrderPrefs.addonKeyFromManifest(
                                installed.manifestUrl,
                                catalog.type,
                                catalog.id
                            ) to KBHomeOrderPrefs.addonKeyFromManifest(
                                cleanUrl,
                                catalog.type,
                                catalog.id
                            )
                        }
                        addonManager.updateInstalled { current ->
                            current.map { addon ->
                                if (addon.manifestUrl == installed.manifestUrl) {
                                    addon.copy(manifestUrl = cleanUrl)
                                } else {
                                    addon
                                }
                            }
                        }
                        KBHomeOrderPrefs.remapAddonKeys(getApplication(), remap)
                    }

                    refresh()
                    _status.value = str(R.string.addons_updated, installed.displayName)
                    checkHealth()
                    return@launch
                }

                // A genuinely new add-on: compute the next list INSIDE the
                // manager's state lock so a background manifest apply / cloud
                // apply that lands while this manifest was downloading can't be
                // clobbered here.
                var added = false
                addonManager.updateInstalled { current ->
                    // Lost a race to a sync pull that installed the exact URL meanwhile.
                    if (current.any { it.manifestUrl == cleanUrl }) {
                        return@updateInstalled null
                    }

                    // `order` is the global sequence every rail on Home is
                    // drawn in, so a fresh install appends after the last
                    // catalog this profile already has (see
                    // [mergeRefreshedCatalogs]'s firstOrder).
                    val firstOrder =
                        (current.flatMap { addon -> addon.catalogs }
                            .maxOfOrNull { catalog -> catalog.order } ?: -1) + 1

                    val newAddon = InstalledAddon(
                        manifestUrl = cleanUrl,
                        id = manifest.id,
                        name = manifest.name,
                        resources = manifest.resources,
                        catalogs = mergeRefreshedCatalogs(
                            oldCatalogs = emptyList(),
                            newCatalogs = manifest.catalogs,
                            firstOrder = firstOrder
                        ),
                        customName = null,
                        version = manifest.version,
                        description = manifest.description,
                        types = manifest.types,
                        idPrefixes = manifest.idPrefixes,
                        resourceDeclarations = manifest.resourceDetails,
                        capabilities = manifest.capabilities.orEmpty() +
                            if (manifest.debridCapable == true) {
                                listOf(com.kennyb1201.kbstream.domain.streamengine.DebridAddons.CAPABILITY_DEBRID)
                            } else {
                                emptyList()
                            },
                        logo = manifest.logo ?: manifest.icon,
                        enabled = true
                    )

                    added = true
                    current + newAddon
                }
                refresh()

                _status.value = if (added) {
                    str(R.string.addons_added, manifest.name)
                } else {
                    // The race above: it is installed, so what the viewer
                    // wanted has happened either way.
                    str(R.string.addons_already_installed)
                }
                checkHealth()
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is not a failure: rethrow rather than reporting
                // a refresh failure for a scope that was simply canceled.
                throw e
            } catch (e: com.kennyb1201.kbstream.data.addon.AddonDowngradeRedirectException) {
                // Batch G: an https manifest that redirects to http needs the
                // same explicit warning/confirmation as a direct http URL.
                pendingWarningUrl = cleanUrl
                _urlWarning.value = com.kennyb1201.kbstream.data.addon.AddonUrlPolicy
                    .Risk.DOWNGRADE_REDIRECT.name
            } catch (e: Exception) {
                // Batch E: raw exception text goes to diagnostics only.
                android.util.Log.w("AddonsViewModel", "add add-on failed: ${e.message}")
                val messageRes = when (e) {
                    is java.net.SocketTimeoutException -> R.string.addons_timeout_error
                    is java.io.IOException -> R.string.addons_down_error
                    else -> R.string.addons_add_failed
                }
                _error.value = getApplication<Application>().getString(messageRes)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun removeAddon(id: String) {
        addonManager.removeAddon(id)
        refresh()
        _status.value = str(R.string.addons_removed)
        checkHealth()
    }

    fun removeAddonAtManifest(manifestUrl: String) {
        addonManager.removeAddonAtManifest(manifestUrl)
        refresh()
        _status.value = str(R.string.addons_removed)
        checkHealth()
    }

    fun renameAddon(id: String, newName: String) {
        addonManager.renameAddon(id, newName)
        refresh()
        _status.value = str(R.string.addons_name_saved)
    }

    fun refreshManifestAtManifest(manifestUrl: String) {
        refreshManifestByUrl(manifestUrl)
    }

    /** Soft on/off: keeps the addon installed but drops it from runtime use. */
    fun setAddonEnabled(id: String, enabled: Boolean) {
        addonManager.setAddonEnabled(id, enabled)
        refresh()
        _status.value = str(
            if (enabled) R.string.addons_enabled_status else R.string.addons_disabled_status
        )
        checkHealth()
    }

    fun renameAddonAtManifest(manifestUrl: String, newName: String) {
        addonManager.renameAddonAtManifest(manifestUrl, newName)
        refresh()
        _status.value = str(R.string.addons_name_saved)
    }

    fun setAddonEnabledAtManifest(manifestUrl: String, enabled: Boolean) {
        addonManager.setAddonEnabledAtManifest(manifestUrl, enabled)
        refresh()
        _status.value = str(
            if (enabled) R.string.addons_enabled_status else R.string.addons_disabled_status
        )
        checkHealth()
    }

    fun moveAddonAtManifest(manifestUrl: String, direction: Int) {
        addonManager.moveAddonAtManifest(manifestUrl, direction)
        refresh()
    }

    fun moveAddonUp(id: String) = moveAddonAtManifest(
        _addons.value.firstOrNull { it.id == id }?.manifestUrl.orEmpty(), -1
    )

    fun moveAddonDown(id: String) = moveAddonAtManifest(
        _addons.value.firstOrNull { it.id == id }?.manifestUrl.orEmpty(), 1
    )

    /** Batch A: reads a copy source only after that profile's PIN is verified. */
    fun copySourceAddons(profileId: String, pin: String?): List<InstalledAddon> {
        val source = com.kennyb1201.kbstream.data.sync.ProfileManager.profiles.value
            .firstOrNull { it.id == profileId } ?: return emptyList()
        if (!com.kennyb1201.kbstream.data.addon.AddonCopyGate.verify(source, pin)) {
            _error.value = getApplication<Application>()
                .getString(R.string.addons_copy_pin_error)
            return emptyList()
        }
        return addonManager.installedAddonsFor(profileId)
    }

    /**
     * Enable/disable a catalog on the KBStream home screen, keyed by
     * (type, id) — used by the catalog manager so same-named catalogs of
     * different types never collide.
     */
    /**
     * Bulk enable/disable every catalog from every addon on the home screen.
     * Used by the catalog manager's Show All / Hide All actions.
     *
     * Search placeholders are left exactly as they are: they never appear in
     * the manager or on Home (see [ManifestCatalog.isSearchPlaceholder]), so
     * flipping their flag would only rewrite state the user cannot see either
     * way — and a later "Show All" would mark them user-visible, which the
     * filter would then have to keep suppressing.
     */
    fun setAllCatalogsShowOnHome(showOnHome: Boolean) {
        _addons.value.forEach { addon ->
            updateAddonCatalogsAtManifest(addon.manifestUrl) { catalogs ->
                setAllCatalogsVisible(catalogs, showOnHome)
            }
        }
        refresh()
        _status.value = str(
            if (showOnHome) R.string.addons_all_catalogs_shown else R.string.addons_all_catalogs_hidden
        )
    }

    /** Batch B3: toggle one rail on exactly the config at this manifest URL. */
    fun setCatalogShowOnHomeAtManifest(
        manifestUrl: String,
        catalogType: String,
        catalogId: String,
        showOnHome: Boolean
    ) {
        updateAddonCatalogsAtManifest(manifestUrl) { catalogs ->
            catalogs.map {
                if (it.type == catalogType && it.id == catalogId) {
                    it.copy(showOnHome = showOnHome)
                } else {
                    it
                }
            }
        }
        refresh()
    }

    fun setCatalogShowOnHome(
        addonId: String,
        catalogType: String,
        catalogId: String,
        showOnHome: Boolean
    ) {
        updateAddonCatalogs(addonId) { catalogs ->
            catalogs.map {
                if (it.type == catalogType && it.id == catalogId) {
                    it.copy(showOnHome = showOnHome)
                } else {
                    it
                }
            }
        }
        // The catalog manager dialog renders from _catalogConfigurations,
        // not _addons — without this refresh a toggle saves silently but the
        // row (and any re-open of the dialog) still shows the old state.
        refresh()
    }

    /**
     * Enable/disable a catalog on the KBStream home screen (id-only,
     * used by the add-on details pane).
     *
     * Delegates to the (type, id) overload for every matching type variant
     * of this catalog id, so both entry points share ONE write path. The
     * old standalone implementation matched by id alone — silently flipping
     * the same catalog id of every type (AIOStreams lists top_rated as both
     * movie and series) — and skipped refresh(), leaving the catalog
     * manager's state stale so the two screens visibly disagreed.
     */
    fun setCatalogShowOnHome(
        addonId: String,
        catalogId: String,
        showOnHome: Boolean
    ) {
        val addon = _addons.value.firstOrNull { it.id == addonId }
            ?: return

        addon.catalogs
            .filter { it.id == catalogId }
            .distinctBy { it.type.trim().lowercase() }
            .forEach { catalog ->
                setCatalogShowOnHome(
                    addonId = addonId,
                    catalogType = catalog.type,
                    catalogId = catalogId,
                    showOnHome = showOnHome
                )
            }

        _status.value = str(R.string.addons_catalog_saved)
    }

    /**
     * Rename a catalog rail as shown on Home.
     */
    fun renameCatalog(
        addonId: String,
        catalogType: String,
        catalogId: String,
        name: String
    ) {
        addonManager.setCatalogCustomName(
            addonId,
            catalogType,
            catalogId,
            name
        )
        refresh()
        _status.value = str(R.string.addons_catalog_renamed)
    }

    fun renameCatalogAtManifest(
        manifestUrl: String,
        catalogType: String,
        catalogId: String,
        name: String
    ) {
        addonManager.setCatalogCustomNameAtManifest(manifestUrl, catalogType, catalogId, name)
        refresh()
        _status.value = str(R.string.addons_catalog_renamed)
    }

    fun clearCatalogNameAtManifest(
        manifestUrl: String,
        catalogType: String,
        catalogId: String
    ) {
        addonManager.setCatalogCustomNameAtManifest(manifestUrl, catalogType, catalogId, null)
        refresh()
        _status.value = str(R.string.addons_manifest_name_restored)
    }

    /**
     * Drop a catalog's custom name and fall back to the manifest name.
     */
    fun clearCatalogName(
        addonId: String,
        catalogType: String,
        catalogId: String
    ) {
        addonManager.setCatalogCustomName(
            addonId,
            catalogType,
            catalogId,
            null
        )
        refresh()
        _status.value = str(R.string.addons_manifest_name_restored)
    }

    private fun moveCatalog(
        addonId: String,
        catalogId: String,
        direction: Int
    ) {
        val addon = _addons.value.firstOrNull { it.id == addonId }
            ?: return

        val sorted = addon.catalogs
            .sortedBy { it.order }
            .toMutableList()

        val index = sorted.indexOfFirst { it.id == catalogId }

        if (index == -1) return

        val targetIndex = index + direction

        if (targetIndex !in sorted.indices) return

        val current = sorted[index]
        val target = sorted[targetIndex]

        sorted[index] = target
        sorted[targetIndex] = current

        val reordered = sorted.mapIndexed { newIndex, catalog ->
            catalog.copy(order = newIndex)
        }

        saveCatalogs(
            addonId = addonId,
            catalogs = reordered
        )
    }

    private fun updateAddonCatalogs(
        addonId: String,
        transform: (List<ManifestCatalog>) -> List<ManifestCatalog>
    ) {
        val addon = _addons.value.firstOrNull { it.id == addonId }
            ?: return

        val updatedCatalogs = transform(addon.catalogs)

        saveCatalogs(
            addonId = addonId,
            catalogs = updatedCatalogs
        )
    }

    private fun updateAddonCatalogsAtManifest(
        manifestUrl: String,
        transform: (List<ManifestCatalog>) -> List<ManifestCatalog>
    ) {
        val addon = _addons.value.firstOrNull { it.manifestUrl == manifestUrl } ?: return
        saveCatalogsAtManifest(manifestUrl, transform(addon.catalogs))
    }

    private fun saveCatalogsAtManifest(
        manifestUrl: String,
        catalogs: List<ManifestCatalog>
    ) {
        var updated: List<InstalledAddon>? = null
        addonManager.updateInstalled { current ->
            val currentAddon = current.firstOrNull { it.manifestUrl == manifestUrl }
            val previousGlobalOrders = currentAddon
                ?.catalogs
                ?.map { "${it.type.trim().lowercase()}::${it.id.trim().lowercase()}" to it.order }
                ?.toMap()
                .orEmpty()
            val previousMax = previousGlobalOrders.values.maxOrNull() ?: -1
            updated = current.map { addon ->
                if (addon.manifestUrl == manifestUrl) {
                    addon.copy(
                        catalogs = catalogs.sortedBy { it.order }.mapIndexed { index, catalog ->
                            val key = "${catalog.type.trim().lowercase()}::${catalog.id.trim().lowercase()}"
                            val previous = previousGlobalOrders[key]
                            catalog.copy(order = previous ?: (previousMax + 1 + index))
                        }
                    )
                } else {
                    addon
                }
            }
            updated
        }
        updated?.let { _addons.value = it }
    }

    private fun saveCatalogs(
        addonId: String,
        catalogs: List<ManifestCatalog>
    ) {
        // Renumber the edited addon's catalogs in GLOBAL slot space, not
        // 0..n-1: per-addon renumbering would collapse this addon's block to
        // the front of the global order on every per-addon edit (hide/show,
        // rename, intra-addon move), stomping cross-addon arrangements made
        // in the catalog manager. Keeping the addon's other catalogs at their
        // current global offsets and spacing the edited set between them
        // preserves everything else exactly.
        //
        // The whole read-modify-write runs under the manager's state lock and
        // reads the MANAGER's current list (not this VM's snapshot), so a
        // background manifest apply that landed since the last refresh() can
        // never be clobbered by a stale write-back here.
        var updated: List<InstalledAddon>? = null
        addonManager.updateInstalled { current ->
            val currentAddon = current.firstOrNull { it.id == addonId }
            val previousGlobalOrders = currentAddon
                ?.catalogs
                ?.map { "${it.type.trim().lowercase()}::${it.id.trim().lowercase()}" to it.order }
                ?.toMap()
                .orEmpty()
            val previousMax = previousGlobalOrders.values.maxOrNull() ?: -1

            updated = current.map { addon ->
                if (addon.id == addonId) {
                    addon.copy(
                        catalogs = catalogs
                            .sortedBy { it.order }
                            .mapIndexed { index, catalog ->
                                val key = "${catalog.type.trim().lowercase()}::${catalog.id.trim().lowercase()}"
                                val previous = previousGlobalOrders[key]
                                catalog.copy(
                                    order = previous ?: (previousMax + 1 + index)
                                )
                            }
                    )
                } else {
                    addon
                }
            }
            updated
        }

        updated?.let { _addons.value = it }
    }

    private fun catalogKey(
        type: String,
        id: String
    ): String {
        return "${type.trim().lowercase()}::${id.trim().lowercase()}"
    }

    /**
     * A real Stremio add-on manifest declares at least one resource or
     * catalog. Pages that fail both (like a website's PWA manifest, which
     * has no Stremio fields) should never be stored as an add-on.
     */
    private fun AddonManifest.isUsableAddonManifest(): Boolean {
        return resources.isNotEmpty() || catalogs.isNotEmpty()
    }

    fun refreshAllManifests() {
        if (_refreshing.value) return

        viewModelScope.launch {
            _refreshing.value = true
            _error.value = null
            _status.value = null

            try {
                val current = addonManager.getInstalledAddons()

                // Fetch every manifest in PARALLEL, then apply them one at a
                // time. A manual "Refresh all" over a dozen addons used to
                // fetch them serially — each one waiting on the last before
                // it even started — even though the background refresh already
                // parallelizes the same fetches. Off the main thread so a slow
                // manifest cannot stall the UI coroutine.
                val fetched =
                    coroutineScope {
                        current
                            .map { old ->
                                async(Dispatchers.IO) {
                                    old to
                                        runCatchingCancellable {
                                            repository.fetchManifest(old.manifestUrl)
                                        }
                                }
                            }
                            .awaitAll()
                    }

                var successCount = 0
                var failureCount = 0

                var newCatalogTotal = 0

                /*
                 * Health comes from THIS pass's own fetches, not from a second
                 * checkHealth() afterwards.
                 *
                 * The badge used to survive a refresh: health was re-checked on
                 * add/remove/enable only, so a viewer could REFRESH ALL to fix a
                 * dead add-on, watch the row keep its OFFLINE badge, and be told
                 * by the screen that the fix had not worked. Re-checking with
                 * checkHealth() would work but would re-fetch every manifest this
                 * pass has just fetched; the results in hand already answer the
                 * question, so they are recorded instead.
                 */
                val health = _health.value.toMutableMap()
                val healthCheckedAt = System.currentTimeMillis()

                // Apply each fetched manifest through the manager's OWN merge
                // (see planManifestMerge): it carries the user's rename /
                // visibility / Home arrangement across the refresh, remaps a
                // swapped catalog id on dynamic rails, preserves the addon's
                // enabled toggle, and honors the manifest's visibility hints
                // for genuinely new catalogs. It reads the CURRENT list under
                // its own lock, so an addon added or removed while a manifest
                // was downloading is not clobbered.
                fetched.forEach { (old, result) ->
                    // Guard: a failed fetch, or a URL that now serves something
                    // that isn't a usable add-on (e.g. the add-on moved and a
                    // website manifest came back), keeps the old stored config
                    // rather than wiping resources/catalogs.
                    val manifest = result.getOrNull()
                    if (manifest == null || !manifest.isUsableAddonManifest()) {
                        health[old.manifestUrl] = AddonHealth(
                            healthy = false,
                            checkedAt = healthCheckedAt,
                            timedOut = result.exceptionOrNull() is java.net.SocketTimeoutException
                        )
                        failureCount++
                        return@forEach
                    }

                    health[old.manifestUrl] = AddonHealth(healthy = true, checkedAt = healthCheckedAt)
                    successCount++

                    newCatalogTotal += manifest.catalogs.count { catalog ->
                        old.catalogs.none {
                            catalogKey(it.type, it.id) ==
                                catalogKey(catalog.type, catalog.id)
                        }
                    }

                    addonManager.updateAddonFromManifest(old.manifestUrl, manifest)
                }
                _health.value = health
                refresh()

                _status.value = when {
                    failureCount == 0 -> {
                        val resources = getApplication<Application>().resources
                        val base = resources.getQuantityString(
                            R.plurals.addons_refreshed_all,
                            successCount,
                            successCount
                        )
                        if (newCatalogTotal > 0) {
                            base + " · " + resources.getQuantityString(
                                R.plurals.addons_refreshed_new_catalogs,
                                newCatalogTotal,
                                newCatalogTotal
                            )
                        } else {
                            base
                        }
                    }

                    successCount == 0 -> str(R.string.addons_refresh_none)

                    else -> str(R.string.addons_refreshed_partial, successCount, failureCount)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is not a failure: rethrow rather than reporting
                // a refresh failure for a scope that was simply canceled.
                throw e
            } catch (e: Exception) {
                _error.value = getApplication<Application>()
                    .getString(R.string.addons_refresh_failed)
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun refreshManifest(id: String) {
        if (_refreshing.value) return

        val addon = addonManager
            .getInstalledAddons()
            .firstOrNull { it.id == id }
            ?: return
        refreshManifestByUrl(addon.manifestUrl)
    }

    fun refreshManifestByUrl(manifestUrl: String) {
        if (_refreshing.value) return
        val addon = addonManager
            .getInstalledAddons()
            .firstOrNull { it.manifestUrl == manifestUrl }
            ?: return

        viewModelScope.launch {
            _refreshing.value = true
            _error.value = null
            _status.value = null

            try {
                val manifest = repository.fetchManifest(addon.manifestUrl)

                if (!manifest.isUsableAddonManifest()) {
                    // The fetch answered - with junk - so the row's badge is the
                    // failure, not a stale OK (see the same rule in
                    // refreshAllManifests).
                    _health.value = _health.value + (
                        addon.manifestUrl to AddonHealth(
                            healthy = false,
                            checkedAt = System.currentTimeMillis()
                        )
                        )
                    _error.value = str(R.string.addons_refresh_invalid)
                    return@launch
                }

                val newCatalogCount =
                    manifest.catalogs.count { catalog ->
                        addon.catalogs.none {
                            catalogKey(it.type, it.id) ==
                                catalogKey(catalog.type, catalog.id)
                        }
                    }

                // Apply through the manager's canonical merge: it reads the
                // CURRENT list under its own lock (the manifest was fetched
                // outside it) and carries the user's rename / visibility /
                // Home arrangement across, remapping a swapped catalog id.
                addonManager.updateAddonFromManifest(addon.manifestUrl, manifest)

                // This add-on just answered with a usable manifest: its badge
                // follows the same rule as REFRESH ALL's.
                _health.value = _health.value + (
                    addon.manifestUrl to AddonHealth(
                        healthy = true,
                        checkedAt = System.currentTimeMillis()
                    )
                    )

                refresh()

                _status.value = when {
                    newCatalogCount > 0 -> str(
                        if (newCatalogCount == 1) R.string.addons_refreshed_one_catalog
                        else R.string.addons_refreshed_many_catalogs,
                        addon.displayName,
                        newCatalogCount
                    )

                    else -> str(R.string.addons_refreshed_no_changes, addon.displayName)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is not a failure: rethrow rather than reporting
                // a refresh failure for a scope that was simply canceled.
                throw e
            } catch (e: Exception) {
                // Batch E/C: keep the failure class on the row (timeout vs down).
                _health.value = _health.value + (
                    addon.manifestUrl to AddonHealth(
                        healthy = false,
                        checkedAt = System.currentTimeMillis(),
                        timedOut = e is java.net.SocketTimeoutException
                    )
                    )
                _error.value = getApplication<Application>()
                    .getString(R.string.addons_refresh_failed)
            } finally {
                _refreshing.value = false
            }
        }
    }
}
