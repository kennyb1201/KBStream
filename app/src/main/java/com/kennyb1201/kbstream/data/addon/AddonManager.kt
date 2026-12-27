package com.kennyb1201.kbstream.data.addon

import android.content.Context
import android.util.Log
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.domain.streamengine.DebridAddons

/**
 * One profile's add-on list as read from its store, and whether that read had to
 * fall back because the stored blob could not be understood.
 *
 * The two travel together because they answer different questions and only the
 * pair is safe: the list is what this session shows, the flag is whether that
 * list may ever be SAVED. A read that serves fallback defaults and a read that
 * serves the viewer's own list look identical from the outside, which is how the
 * first write after a failed load used to replace the blob.
 */
private class AddonLoad(
    val addons: List<InstalledAddon>,
    val unreadableBlob: Boolean = false
)

/** A parsed [AddonLoad] keyed by the exact JSON blob it came from. */
private class ParsedAddonLoad(val json: String, val load: AddonLoad)

class AddonManager(
    private val context: Context
) {

    /**
     * The addon store for a SPECIFIC profile; `null` means the legacy
     * un-namespaced store, which only applies while no profile exists at all.
     *
     * Reads and writes name the profile explicitly rather than resolving the
     * ambient active profile at write time. The active profile can change
     * between a mutation's read and its write (a switch landing during a
     * manifest fetch), and resolving it late is how one profile's addon list
     * got persisted into a sibling profile's store — the addons that showed up
     * on another profile, or vanished from this one when they were removed
     * there.
     */
    private fun addonPrefs(profileId: String?): android.content.SharedPreferences {
        val appContext = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            ?: context.applicationContext
        val name = when (profileId) {
            null -> "kbstream_addons"
            else -> com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                profileId,
                "kbstream_addons"
            )
        }
        return Prefs.file(appContext, name)
    }

    /**
     * Profile the in-memory list was loaded from. Every mutation is pinned to
     * it, so a write can never land in a different profile than the list it
     * was computed from.
     */
    private var loadedProfileId: String? = null

    /** Depth of an in-progress read-modify-write; 0 at the outermost entry. */
    private var mutationDepth = 0

    /**
     * Last few parsed blobs, per profile. A profile switch reads the same JSON
     * it read the last time it was active, so re-parsing it on the switch's
     * main-thread path (perf audit, settings #9) is avoidable - but only while
     * the blob is byte-identical. Any save or cloud apply changes the string
     * and misses this cache, so it can never serve an older list.
     */
    private val parsedLoads = object : LinkedHashMap<String?, ParsedAddonLoad>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String?, ParsedAddonLoad>?) =
            size > 4
    }

    /**
     * The profile whose stored add-on blob this session could NOT understand, or
     * null when the in-memory list came from a blob it could.
     *
     * This is the write half of the read path's failure domain. That path
     * stopped overwriting an unreadable blob with the factory list (see
     * [loadFromPreferencesOrDefaults]), but it left the fallback list in memory,
     * and every mutator computes from the in-memory list and saves
     * unconditionally - so ONE toggle, rename, reorder, remove or manifest
     * refresh in that session wrote the fallback defaults over the preserved
     * blob, and `saveInstalledAddons` marks a user edit, so the wipe could also
     * be published to the account. The read protected the blob only until the
     * first write; this flag protects it for the session.
     *
     * Cleared by every load of the ACTIVE profile (including a cloud pull's own
     * reload, so adopting a readable set repairs the profile), and never armed by
     * a sibling-profile read ([installedAddonsFor], the copy flow).
     */
    private var unreadableBlobProfileId: String? = null

    /**
     * True while the in-memory list is the fallback for a store this session
     * could not read.
     *
     * Deliberately separate from [unreadableBlobProfileId]: that id cannot carry
     * the flag by itself, because a session with no profile yet (the legacy,
     * un-namespaced store) loads with a null id - so "the guard is armed" and
     * "there is no profile" would be the same value, and the write it must
     * refuse would go straight through.
     */
    private var servingUnreadableBlob = false

    /**
     * The profile the app is currently showing. Falls back to the profile
     * persisted in the profiles store, because Application.onCreate builds
     * this singleton before ProfileManager.init binds the active profile —
     * without it, the launch-time load and the launch-time manifest refresh
     * both resolved the legacy un-namespaced store instead of the profile the
     * user was actually in.
     */
    private fun activeStoreProfileId(): String? {
        val appContext = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            ?: context.applicationContext
        return com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(appContext)
    }

    /** The active profile's addon store (scoped launch-time bookkeeping). */
    private val prefs
        get() = addonPrefs(activeStoreProfileId())

    private val moshi =
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

    private val listType =
        Types.newParameterizedType(
            List::class.java,
            InstalledAddon::class.java
        )

    private val adapter =
        moshi.adapter<List<InstalledAddon>>(listType)

    private val _installedAddons =
        MutableStateFlow<List<InstalledAddon>>(
            emptyList()
        )

        private val _catalogOrderVersion = MutableStateFlow(0)
val catalogOrderVersion: StateFlow<Int> = _catalogOrderVersion.asStateFlow()

    /**
     * The in-memory list as a flow, for consumers that subscribe rather than
     * pull. Self-checks the profile on access exactly as [getInstalledAddons]
     * does, so a switch whose reload was missed or mistimed is corrected by the
     * first collector after it as well (see [syncProfileIfStale]).
     *
     * The flow it hands out is a single stable instance (a Compose
     * `collectAsStateWithLifecycle` restarts its collection when the flow it
     * was keyed on changes identity at recomposition), so the guard rides on
     * the ACCESSOR instead of being folded into the flow itself.
     */
    private val installedAddonsFlow: StateFlow<List<InstalledAddon>> =
        _installedAddons.asStateFlow()

    val installedAddons: StateFlow<List<InstalledAddon>>
        get() {
            syncProfileIfStale()
            return installedAddonsFlow
        }

    /**
     * The name to show for the addon whose manifest is served from [host], or
     * null when no installed addon answers there.
     *
     * Exists for the diagnostics perf block: addon traffic is filed under the
     * ADDON's name rather than its host, because a self-hosted addon is
     * commonly reached by a bare address and the host-derived label for one
     * ("http.132") said nothing about which addon spent the time. The
     * overridden name is preferred, so a rename is what the report shows.
     *
     * Reads the same [installedAddons] the UI does, so a re-add or a rename is
     * picked up on the next call. Called from the network stack: one pass over
     * a handful of addons, no I/O, no lock of its own.
     *
     * When several addons share a host — two AIOStreams configurations on one
     * box, which is a supported way to run it — the first installed one is the
     * name reported. The time is attributed to the right host either way; only
     * which of its addons it belongs to is a guess, and the label is a
     * diagnostic rather than anything the app acts on.
     */
    fun addonNameForHost(host: String): String? {
        if (host.isBlank()) return null
        val addon = _installedAddons.value.firstOrNull { installed ->
            hostOfUrl(installed.manifestUrl).equals(host, ignoreCase = true)
        } ?: return null
        return addon.customName?.takeIf { it.isNotBlank() } ?: addon.name
    }

    /**
     * Orders meta addon candidates for a given raw id so probes hit the most
     * likely source first:
     *
     *  1. addons whose manifest declares a matching idPrefix (e.g. a TVDB
     *     addon for "tvdb:12345", Cinemeta for "tt1234567"),
     *  2. addons whose manifest declares NO idPrefixes (legacy accept-all),
     *  3. addons whose declared prefixes don't match the id (unlikely to
     *     resolve, asked last only as a safety net).
     *
     * This keeps TVDB-sourced titles (and anime addons that emit anime ids)
     * resolving from the right addon without breaking legacy manifests that
     * never declared prefixes. Additive: null prefixes keep the old order.
     */
    fun orderMetaAddonsForId(
        addons: List<InstalledAddon>,
        rawId: String,
        type: String
    ): List<InstalledAddon> {
        val normalizedType = when (type.lowercase().trim()) {
            "tv", "show" -> "series"
            else -> type.lowercase().trim()
        }
        val idLower = rawId.trim().lowercase()
        val candidates = addons.filter { addon ->
            "meta" in addon.resources &&
                (addon.types.isEmpty() ||
                    normalizedType in addon.types.map { t ->
                        when (t.lowercase().trim()) {
                            "tv", "show" -> "series"
                            else -> t.lowercase().trim()
                        }
                    })
        }
        val (matching, rest) = candidates.partition { addon ->
            val prefixes = addon.idPrefixes.orEmpty()
            prefixes.isNotEmpty() && prefixes.any { prefix ->
                idLower.startsWith(prefix.trim().lowercase())
            }
        }
        val (legacy, mismatched) = rest.partition { addon ->
            addon.idPrefixes.isNullOrEmpty()
        }
        return matching + legacy + mismatched
    }

    // Manifest refreshes / applies run here (including the launch-time
    // refresh kicked from Application.onCreate). The handler keeps an
    // escaping Throwable (Error subclasses slip past the runCatching blocks
    // around individual fetches) from killing the whole process.
    private val addonScope =
        CoroutineScope(
            Dispatchers.Default + SupervisorJob() +
                CoroutineExceptionHandler { _, t ->
                    Log.e("ADDON_SCOPE", "addon task failed hard", t)
                    com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                        t, mapOf("source" to "addon_manager_scope")
                    )
                }
        )

    val streamAddons: StateFlow<List<InstalledAddon>> =
        _installedAddons
            .map { list ->
                list.filter {
                    it.enabled && "stream" in it.resources
                }
            }
            .stateIn(
                scope = addonScope,
                started = SharingStarted.Eagerly,
                initialValue = emptyList()
            )

    val catalogAddons: StateFlow<List<InstalledAddon>> =
        _installedAddons
            .map { list ->
                list.filter {
                    it.enabled && "catalog" in it.resources
                }
            }
            .stateIn(
                scope = addonScope,
                started = SharingStarted.Eagerly,
                initialValue = emptyList()
            )

    init {
        loadedProfileId = activeStoreProfileId()
        val load = loadFromPreferencesOrDefaults(loadedProfileId)
        _installedAddons.value = load.addons
        unreadableBlobProfileId = if (load.unreadableBlob) loadedProfileId else null
        servingUnreadableBlob = load.unreadableBlob
    }

    fun hasAddon(
        id: String
    ): StateFlow<Boolean> {

        // Self-check on access: if the active profile changed while this
        // singleton lived, the list behind this flow is the profile we LEFT.
        // Reload before handing the flow out, so its first emission is right.
        syncProfileIfStale()

        return _installedAddons
            .map { list ->
                list.any {
                    it.id == id
                }
            }
            .stateIn(
                scope = addonScope,
                started = SharingStarted.Eagerly,
                initialValue =
                    _installedAddons.value.any {
                        it.id == id
                    }
            )
    }

    /**
     * Guard for every read-modify-write of the addon list (UI mutators, the
     * background manifest apply, the cloud apply). The profile sync check runs
     * only at the outermost entry, so a profile switch landing mid-mutation
     * cannot swap the base list — or the store it will be written to — out
     * from under the transform.
     */
    private inline fun mutate(block: () -> Unit) {
        synchronized(stateLock) {
            ensureProfileSyncedLocked()
            mutationDepth++
            try {
                block()
            } finally {
                mutationDepth--
            }
        }
    }

    /**
     * Reloads whenever the active profile changed while this singleton was
     * alive, so no consumer keeps serving — or persisting — the profile it
     * just left. Caller holds [stateLock].
     */
    private fun ensureProfileSyncedLocked() {
        if (mutationDepth > 0) return
        val activeId = activeStoreProfileId()
        if (activeId == loadedProfileId) return
        loadForLocked(activeId)
    }

    /**
     * The [ensureProfileSyncedLocked] self-check as a call a flow-returning or
     * non-list accessor can make before it hands anything out. The switch-time
     * reload ([refreshAddons]) is the first line of defence; this is the second,
     * so a switch whose reload was missed or mistimed is still corrected by the
     * first access after it.
     *
     * Cheap when nothing changed: one id comparison, taken under [stateLock] so
     * it cannot race a concurrent mutation. A no-op inside a mutation (the
     * outermost [mutate] already pinned one profile for its whole duration).
     */
    private fun syncProfileIfStale() {
        synchronized(stateLock) { ensureProfileSyncedLocked() }
    }

    /** Loads [profileId]'s addon list into the singleton. Caller holds [stateLock]. */
    private fun loadForLocked(profileId: String?) {
        // D1: "no active profile" (tombstone/sentinel after delete-active) is
        // never overloaded as "resolve legacy/default". Profiles exist, none is
        // active: load NOTHING until a choice is made.
        if (profileId == null &&
            com.kennyb1201.kbstream.data.sync.ProfileManager.profiles.value.isNotEmpty()
        ) {
            loadedProfileId = null
            _installedAddons.value = emptyList()
            unreadableBlobProfileId = null
            servingUnreadableBlob = false
            _catalogOrderVersion.value += 1
            return
        }
        loadedProfileId = profileId
        val load = loadFromPreferencesOrDefaults(profileId)
        _installedAddons.value = load.addons
        // Every load of the ACTIVE profile re-answers the write question: a
        // switch to a readable profile clears the guard, and a switch to an
        // unreadable one arms it for that profile.
        unreadableBlobProfileId = if (load.unreadableBlob) profileId else null
        servingUnreadableBlob = load.unreadableBlob
        _catalogOrderVersion.value += 1
    }

    private fun loadFromPreferencesOrDefaults(
        profileId: String?
    ): AddonLoad {

        val store = addonPrefs(profileId)

        val json =
            store.getString(
                KEY,
                null
            )

        if (json.isNullOrBlank()) {

            val defaults =
                defaultAddons()

            // No blob at all: the factory list IS this profile's list, so the
            // seed is legitimate and the write guard stays clear.
            saveToPrefs(defaults, profileId)
            // The seed just wrote the JSON this profile will read next time;
            // cache the parse for that identical blob.
            return AddonLoad(defaults).also { load ->
                store.getString(KEY, null)?.let { seeded ->
                    parsedLoads[profileId] = ParsedAddonLoad(seeded, load)
                }
            }
        }

        parsedLoads[profileId]?.let { cached ->
            if (cached.json == json) return cached.load
        }

        /*
         * Parsing and the catalog-order migration are separate failure domains,
         * and NEITHER may write over the stored list when it goes wrong.
         *
         * This used to be one try/catch whose handler called
         * saveToPrefs(defaultAddons()) and returned the defaults: any throw —
         * an older build's JSON missing a new field, one corrupt entry, a
         * failed migration save — permanently replaced that profile's add-ons
         * with the factory list. Sideloading an older agent build against
         * newer JSON is a routine workflow here, so the path was reachable and
         * the wipe was silent. A read that cannot understand the blob now
         * serves in-memory defaults, logs loudly, and leaves the blob alone:
         * the add-ons are still there for the build that can read them.
         */
        val loaded =
            try {
                adapter.fromJson(json)
                    ?: emptyList()
            } catch (error: Exception) {
                Log.e(
                    TAG,
                    "Installed add-ons could not be parsed for profile " +
                        "${profileId ?: "default"}; serving defaults for this " +
                        "session and keeping the stored list",
                    error
                )
                // `unreadableBlob` is what makes "keeping the stored list"
                // true for the rest of the session: without it the first
                // mutation saved these defaults over the blob (see
                // [unreadableBlobProfileId]).
                return AddonLoad(defaultAddons(), unreadableBlob = true).also { load ->
                    parsedLoads[profileId] = ParsedAddonLoad(json, load)
                }
            }

        /*
         * IMPORTANT:
         *
         * Older KBStream versions stored
         * catalog.order per addon.
         *
         * Convert that saved configuration
         * into one global ordering now.
         */
        val normalized =
            try {
                normalizeGlobalCatalogOrder(
                    loaded
                )
            } catch (error: Exception) {
                Log.e(
                    TAG,
                    "Add-on catalog order could not be normalized; using the stored order",
                    error
                )
                // The blob itself PARSED, so it is this profile's real list:
                // writing it back is legitimate.
                return AddonLoad(loaded)
            }

        if (normalized != loaded) {
            // The migration save is a WRITE on a read path: it is allowed to
            // fail without costing the viewer the add-ons already loaded.
            runCatching { saveToPrefs(normalized, profileId) }
                .onFailure {
                    Log.w(TAG, "Add-on catalog order could not be persisted", it)
                }
        }

        return AddonLoad(normalized).also { load ->
            parsedLoads[profileId] = ParsedAddonLoad(json, load)
        }
    }

    private fun saveToPrefs(
        addons: List<InstalledAddon>,
        profileId: String?
    ) {

        addonPrefs(profileId).edit()
            .putString(
                KEY,
                adapter.toJson(addons)
            )
            .apply()
    }

    fun getInstalledAddons():
            List<InstalledAddon> {
        synchronized(stateLock) {

        ensureProfileSyncedLocked()

        return _installedAddons.value.ifEmpty {

            // Straight reload, no version bump: a profile that genuinely has
            // no addons would otherwise bump the order version on every read.
            val load = loadFromPreferencesOrDefaults(loadedProfileId)
            _installedAddons.value = load.addons
            // A lazy reload reads the same store a full load does, so it arms
            // or clears the write guard the same way.
            unreadableBlobProfileId = if (load.unreadableBlob) loadedProfileId else null
            servingUnreadableBlob = load.unreadableBlob

            _installedAddons.value
        }
        }
    }

    /**
     * Another profile's effective add-on list, for the copy flow.
     *
     * Reads that profile's OWN scoped store - never the active one - and falls
     * back to the built-in defaults exactly as a normal load does, so a profile
     * that never customized its list still offers something to copy.
     */
    fun installedAddonsFor(profileId: String): List<InstalledAddon> {
        synchronized(stateLock) {
            // The guard is deliberately NOT touched: it describes the ACTIVE
            // profile's store, and a sibling's unreadable blob must not stop the
            // viewer from editing their own.
            return loadFromPreferencesOrDefaults(profileId).addons
        }
    }

    /**
     * Merges [incoming] into the active profile's add-ons, skipping any whose
     * manifest URL is already installed (same manifest = same add-on). Returns
     * how many were actually added.
     *
     * The copied entries carry the source profile's cached manifest (catalogs,
     * resources, custom names), so no network round-trip is needed to make them
     * usable; the ordinary background manifest refresh updates them afterwards.
     */
    fun importAddons(incoming: List<InstalledAddon>): Int {
        var added = 0
        updateInstalled { current ->
            val have = current.mapTo(mutableSetOf()) { it.manifestUrl }
            val fresh = incoming.filterNot { it.manifestUrl in have }
            // A deliberate copy/reinstall clears a removal tombstone for that URL.
            fresh.forEach { clearRemovedTombstone(it.manifestUrl) }
            added = fresh.size
            if (fresh.isEmpty()) null else current + fresh
        }
        return added
    }

    fun saveInstalledAddons(
        addons: List<InstalledAddon>,
        // True for a user-visible change (rename/reorder/hide/install). The
        // background manifest refresh passes false: it preserves the user's
        // catalog settings, so it must never claim a newer sync timestamp and
        // overwrite a sibling device's configuration.
        userEdit: Boolean = true
    ) {
        synchronized(stateLock) {
        /*
         * Refuse to write a list computed from a store this session could not
         * read.
         *
         * Every mutator is `getInstalledAddons()` -> change -> save, and when
         * the load fell back, that base list is the factory defaults, not the
         * viewer's. Writing it would replace the preserved blob (and, with
         * `userEdit`, publish the wipe). A refusal is logged, never silent, and
         * the blob stays where it was - which is the only outcome that leaves
         * the add-ons recoverable by a build that can read them, or by a cloud
         * pull whose own reload clears this flag.
         */
        val unreadable = unreadableBlobProfileId
        if (servingUnreadableBlob) {
            Log.e(
                TAG,
                "Refusing to save add-ons for profile " +
                    "${unreadable ?: "default"}: the stored list could not be read " +
                    "this session, so saving would replace it with the fallback list"
            )
            return
        }
        // Pin the profile this list belongs to. The ambient active profile is
        // deliberately NOT consulted here: it may already have moved on, and
        // resolving it late would persist this profile's addons into that one.
        val profileId = loadedProfileId

        val normalized =
            normalizeGlobalCatalogOrder(
                addons
            )

        val json =
            adapter.toJson(normalized)

        val store = addonPrefs(profileId)

        store.edit()
            .putString(KEY, json)
            .apply()
        // The mutation already has the parsed list in hand, so the reload that
        // follows every save does not need to deserialize its own JSON again.
        parsedLoads[profileId] = ParsedAddonLoad(json, AddonLoad(normalized))

        // Record the user's configuration edit time (not the push time) so a
        // sibling device can tell a real edit from a plain re-publish.
        recordConfigWrite(normalized, profileId, userEdit)

        _installedAddons.value =
            normalized

        if (userEdit) {
            runCatching {
                com.kennyb1201.kbstream.work.AddonManifestRefreshWorker.syncSchedule(context)
            }
        }

        // Cross-device sync: push the full addon set (small JSON blob) under
        // the SAME profile it was just written for, stamped with the
        // configuration's edit time.
        AppContextHolder.appContext?.let { appContext ->
            enqueueAddonsConfigPublish(context, appContext, profileId, json, store.getLong(KEY_CONFIG_EDITED_AT, 0L))
        }
        }
    }

    /**
     * Atomic read-modify-write helper for callers that need to compute the
     * next addon list from the CURRENT one (add/refresh flows that fetch a
     * manifest first, then mutate). The transform runs under the same
     * [stateLock] as every other mutator, so a background manifest apply or
     * cloud-sync apply that lands between the caller's fetch and this call
     * can no longer be clobbered by a stale list written back afterwards.
     *
     * Return null from [transform] to abort without writing (e.g. the addon
     * vanished while the manifest was downloading).
     */
    fun updateInstalled(
        transform: (List<InstalledAddon>) -> List<InstalledAddon>?
    ) {
        mutate {
            val next = transform(getInstalledAddons())
            if (next != null) {
                saveInstalledAddons(next)
            }
        }
    }

    fun removeAddon(
        id: String
    ) {
        mutate {

        saveInstalledAddons(
            getInstalledAddons()
                .filterNot {
                    it.id == id
                }
        )
        }
    }

    /**
     * B6: removes the exact installed add-on named by its manifest URL, for
     * duplicate-id rows where tapping one row must not remove its twin.
     */
    fun removeAddonAtManifest(manifestUrl: String) {
        mutate {
            noteRemovedTombstone(manifestUrl)
            saveInstalledAddons(
                getInstalledAddons().filterNot { it.manifestUrl == manifestUrl }
            )
        }
    }

    /** Batch B: enable/disable exactly one config by URL. */
    fun setAddonEnabledAtManifest(manifestUrl: String, enabled: Boolean) {
        mutate {
            val current = getInstalledAddons()
            val target = current.firstOrNull { it.manifestUrl == manifestUrl } ?: return
            if (target.enabled == enabled) return
            saveInstalledAddons(
                current.map {
                    if (it.manifestUrl == manifestUrl) it.copy(enabled = enabled) else it
                }
            )
        }
    }

    /** Batch B: rename exactly one config by URL. */
    fun renameAddonAtManifest(manifestUrl: String, newName: String?) {
        mutate {
            val cleaned = newName?.trim().orEmpty()
            val updated = getInstalledAddons().map { addon ->
                if (addon.manifestUrl == manifestUrl) {
                    addon.copy(customName = cleaned.takeIf { it.isNotBlank() })
                } else {
                    addon
                }
            }
            saveInstalledAddons(updated)
        }
    }

    /** Batch B: reorder exactly one config by URL. */
    fun moveAddonAtManifest(manifestUrl: String, direction: Int) {
        mutate {
            val current = getInstalledAddons().toMutableList()
            val index = current.indexOfFirst { it.manifestUrl == manifestUrl }
            if (index < 0) return
            val target = index + direction
            if (target !in current.indices) return
            val item = current.removeAt(index)
            current.add(target, item)
            saveInstalledAddons(current)
        }
    }

    private fun tombstonesPrefs() = addonPrefs(loadedProfileId)

    private fun noteRemovedTombstone(manifestUrl: String) {
        val key = AddonIdentity.canonicalUrl(manifestUrl)
        if (key.isEmpty()) return
        val current = tombstonesPrefs().getStringSet(KEY_REMOVED_TOMBSTONES, emptySet()).orEmpty()
        tombstonesPrefs().edit().putStringSet(KEY_REMOVED_TOMBSTONES, current + key).apply()
    }

    private fun clearRemovedTombstone(manifestUrl: String) {
        val key = AddonIdentity.canonicalUrl(manifestUrl)
        val current = tombstonesPrefs().getStringSet(KEY_REMOVED_TOMBSTONES, emptySet()).orEmpty()
        if (key in current) {
            tombstonesPrefs().edit()
                .putStringSet(KEY_REMOVED_TOMBSTONES, current - key)
                .apply()
        }
    }

    private fun removedTombstones(): Set<String> =
        tombstonesPrefs().getStringSet(KEY_REMOVED_TOMBSTONES, emptySet()).orEmpty()

    /**
     * Soft-disable toggle: a disabled addon stays installed (kept on disk,
     * in backups, and in cloud sync) but drops out of every runtime
     * consumer via [getEnabledAddons]. No-op when already in the wanted
     * state, so double-presses don't rewrite prefs.
     */
    fun setAddonEnabled(id: String, enabled: Boolean) {
        mutate {
            val current = getInstalledAddons()
            val target = current.firstOrNull { it.id == id } ?: return
            if (target.enabled == enabled) return
            saveInstalledAddons(
                current.map {
                    if (it.id == id) it.copy(enabled = enabled) else it
                }
            )
        }
    }

    /**
     * Runtime view of the installed addons: only the enabled ones, in the
     * same order management returns. Consumers that actually fetch data
     * (catalogs, streams, meta, search, subtitles) must use this; screens
     * that manage addons keep using [getInstalledAddons] so disabled addons
     * remain visible and re-toggleable.
     */
    fun getEnabledAddons(): List<InstalledAddon> =
        getInstalledAddons().filter { it.enabled }

    fun renameAddon(
        id: String,
        newName: String?
    ) {
        mutate {

        val cleaned =
            newName
                ?.trim()
                .orEmpty()

        val updated =
            getInstalledAddons()
                .map { addon ->

                    if (addon.id == id) {

                        addon.copy(
                            customName =
                                cleaned.takeIf {
                                    it.isNotBlank()
                                }
                        )

                    } else {
                        addon
                    }
                }

        saveInstalledAddons(updated)
        }
    }

    /**
     * Move an addon itself up/down.
     *
     * This remains addon ordering.
     * Catalog ordering is handled separately.
     */
    fun moveAddon(
        id: String,
        direction: Int
    ) {
        mutate {

        val current =
            getInstalledAddons()
                .toMutableList()

        val index =
            current.indexOfFirst {
                it.id == id
            }

        if (index < 0) {
            return
        }

        val target =
            index + direction

        if (target !in current.indices) {
            return
        }

        val item =
            current.removeAt(index)

        current.add(
            target,
            item
        )

        saveInstalledAddons(current)
        }
    }

    /**
     * Move a catalog globally.
     *
     * Catalogs from ALL addons participate
     * in the same ordering.
     */
    fun moveCatalog(
        addonId: String,
        catalogType: String,
        catalogId: String,
        direction: Int
    ) {
        mutate {

        val configurations =
            getCatalogConfigurations()
                .toMutableList()

        val index =
            configurations.indexOfFirst {
                it.addonId == addonId &&
                    it.catalog.type == catalogType &&
                    it.catalog.id == catalogId
            }

        if (index < 0) {
            return
        }

        val target =
            index + direction

        if (target !in configurations.indices) {
            return
        }

        val item =
            configurations.removeAt(index)

        configurations.add(
            target,
            item
        )

        saveGlobalCatalogOrder(
            configurations
        )

        refreshAddons()
        }
    }

    /**
     * Move a catalog directly to a global position.
     */
    fun moveCatalogToPosition(
        addonId: String,
        catalogType: String,
        catalogId: String,
        targetIndex: Int
    ) {
        mutate {

        val configurations =
            getCatalogConfigurations()
                .toMutableList()

        val currentIndex =
            configurations.indexOfFirst {
                it.addonId == addonId &&
                    it.catalog.type == catalogType &&
                    it.catalog.id == catalogId
            }

        if (currentIndex < 0) {
            return
        }

        if (
            targetIndex !in
            configurations.indices
        ) {
            return
        }

        if (
            currentIndex == targetIndex
        ) {
            return
        }

        val item =
            configurations.removeAt(
                currentIndex
            )

        configurations.add(
            targetIndex,
            item
        )

        saveGlobalCatalogOrder(
            configurations
        )
          refreshAddons()
        }
    }

    /**
     * Set (or clear, with null) the user-facing display name of one
     * catalog. Global order, visibility and every other setting are
     * untouched.
     */
    fun setCatalogCustomName(
        addonId: String,
        catalogType: String,
        catalogId: String,
        name: String?
    ) {
        mutate {

        val updated =
            getInstalledAddons()
                .map { addon ->

                    if (
                        addon.id != addonId
                    ) {
                        return@map addon
                    }

                    addon.copy(
                        catalogs =
                            addon.catalogs.map { catalog ->

                                if (
                                    catalog.type == catalogType &&
                                    catalog.id == catalogId
                                ) {
                                    catalog.copy(
                                        customName =
                                            name?.trim()
                                                ?.takeIf {
                                                    it.isNotBlank()
                                                }
                                    )
                                } else {
                                    catalog
                                }
                            }
                    )
                }

        saveInstalledAddons(
            updated
        )

        refreshAddons()
        }
    }

    /** Batch B3: rename one catalog on exactly the config at this manifest URL. */
    fun setCatalogCustomNameAtManifest(
        manifestUrl: String,
        catalogType: String,
        catalogId: String,
        name: String?
    ) {
        mutate {
            val updated = getInstalledAddons().map { addon ->
                if (addon.manifestUrl != manifestUrl) return@map addon
                addon.copy(
                    catalogs = addon.catalogs.map { catalog ->
                        if (catalog.type == catalogType && catalog.id == catalogId) {
                            catalog.copy(customName = name?.trim()?.takeIf { it.isNotBlank() })
                        } else {
                            catalog
                        }
                    }
                )
            }
            saveInstalledAddons(updated)
            refreshAddons()
        }
    }

    /**
     * Replace an addon manifest while preserving
     * KBStream-specific catalog settings.
     *
     * Existing catalogs keep their GLOBAL order.
     *
     * New catalogs are appended to the end.
     */
    fun updateAddonFromManifest(
        manifestUrl: String,
        manifest: AddonManifest
    ) {
        mutate {

        val current =
            getInstalledAddons()
                .toMutableList()

        // URL FIRST, id only as a fallback. Two installs can share a manifest
        // id while differing by config URL (an import or a synced blob can
        // produce that; the add flow cannot), and matching on id OR url in list
        // order merged a refresh for the second install into - and over - the
        // first.
        val existing =
            current.firstOrNull { it.manifestUrl == manifestUrl }
                ?: current.firstOrNull { it.id == manifest.id }

        val existingCatalogs =
            existing?.catalogs.orEmpty()

        /*
         * Existing catalogs retain their current
         * global order.
         */
        val existingGlobalOrder =
            getCatalogConfigurations()
                .mapIndexed { index, configuration ->
                    catalogKey(
                        configuration.addonId,
                        configuration.catalog.type,
                        configuration.catalog.id
                    ) to index
                }
                .toMap()

        // The whole merge — settings inheritance for surviving catalogs, the
        // replacement pairing for a swapped id, and the freed-slot order — is
        // one PURE function (see planManifestMerge), so the exact behavior
        // that kept regressing into lost renames / pins / slots is unit
        // tested without a manager, a store, or a network. The addon's own
        // `enabled` toggle is carried forward where the addon is rebuilt below.
        val mergePlan =
            planManifestMerge(
                existingCatalogs = existingCatalogs,
                manifestCatalogs = manifest.catalogs,
                globalOrder = existingGlobalOrder,
                keyOf = { catalog ->
                    catalogKey(manifest.id, catalog.type, catalog.id)
                }
            )
        val mergedCatalogs = mergePlan.catalogs
        val replacementPairs = mergePlan.replaced

        val updatedAddon =
            InstalledAddon(
                manifestUrl =
                    manifestUrl,

                id =
                    manifest.id,

                name =
                    manifest.name,

                resources =
                    manifest.resources,

                catalogs =
                    mergedCatalogs,

                customName =
                    existing?.customName,

                version =
                    manifest.version,

                description =
                    manifest.description,

                types =
                    manifest.types,

                idPrefixes =
                    manifest.idPrefixes,

                resourceDeclarations =
                    manifest.resourceDetails,

                capabilities =
                    manifest.capabilities.orEmpty() +
                        if (manifest.debridCapable == true) listOf(DebridAddons.CAPABILITY_DEBRID) else emptyList(),

                logo =
                    manifest.logo
                        ?: manifest.icon,

                // The user's soft on/off switch must survive a refresh. This
                // addon is rebuilt from scratch from the manifest, so without
                // carrying it over [enabled] fell back to its default (true)
                // and every background or manual manifest refresh silently
                // re-enabled the addons the user had turned off.
                enabled =
                    existing?.enabled
                        ?: true
            )

        // Batch B/D1: act on exactly the config whose manifest URL this is.
        // Never fall back to the manifest id: dual configs share that id, and
        // a stale refresh must not resurrect a removed or twin config.
        if (manifestUrl in removedTombstones()) return
        val index = current.indexOfFirst { it.manifestUrl == manifestUrl }

        if (index < 0) {

            // Apply-only: never INSERT here. This runs from the manifest
            // refresh, which iterates the list captured when the refresh
            // STARTED. An addon missing from the current list therefore means
            // the user removed it while its manifest was downloading (adding
            // would resurrect it) or the profile changed mid-refresh (adding
            // would leak one profile's addons into another's).
            return
        }

        // Carry the user's HOME ARRANGEMENT onto any catalog this refresh
        // REPLACED: the arrangement key embeds the catalog id, so without
        // this a reordered dynamic rail (BingeCat) silently dropped back to
        // the default tail the moment its id changed. Done here because this
        // is the one place that sees both the old and the new ids - and done
        // BEFORE the addon list is assigned and saved, because the order this
        // merge computed for those catalogs and the arrangement remap come
        // from one pairing: if the remap cannot be written, saving the order
        // anyway leaves the two stores disagreeing with no evidence anywhere.
        if (replacementPairs.isNotEmpty()) {
            val remap = replacementPairs.associate { (added, removed) ->
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.addonKeyFromManifest(
                    manifestUrl,
                    removed.type,
                    removed.id
                ) to com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.addonKeyFromManifest(
                    manifestUrl,
                    added.type,
                    added.id
                )
            }
            val refused =
                runCatchingCancellable {
                    com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                        .remapAddonKeys(context, remap)
                }
            refused.onFailure { error ->
                Log.e(
                    TAG,
                    "catalog order remap failed for ${updatedAddon.id} " +
                        "(${remap.size} keys); refresh of this add-on aborted so the " +
                        "add-on list and the home order cannot disagree: " +
                        (error.message ?: error.javaClass.simpleName),
                    error
                )
            }
            if (refused.getOrElse { false } != true) {
                // "false" is writeBlob refusing over an unreadable arrangement
                // blob; a throw is the same verdict with a stack trace. Both
                // leave BOTH stores exactly as they were, and the next refresh
                // retries the same merge.
                if (refused.isSuccess) {
                    Log.e(
                        TAG,
                        "catalog order remap refused for ${updatedAddon.id} " +
                            "(${remap.size} keys): stored home order unreadable; " +
                            "refresh of this add-on aborted"
                    )
                }
                return
            }
        }

        current[index] =
            updatedAddon

        saveInstalledAddons(current, userEdit = false)
        }
    }

    /**
     * Remove a catalog from the saved configuration.
     */
    fun removeCatalog(
        addonId: String,
        catalogType: String,
        catalogId: String
    ) {
        mutate {

        val updated =
            getInstalledAddons()
                .map { addon ->

                    if (addon.id != addonId) {
                        return@map addon
                    }

                    addon.copy(
                        catalogs =
                            addon.catalogs
                                .filterNot {
                                    it.type == catalogType &&
                                        it.id == catalogId
                                }
                    )
                }

        saveInstalledAddons(updated)
        }
    }

    /**
     * Returns every configured catalog in
     * ONE GLOBAL saved order.
     */
    fun getCatalogConfigurations():
            List<CatalogConfiguration> {

        return getInstalledAddons()
            .flatMap { addon ->

                addon.catalogs.map { catalog ->                    CatalogConfiguration(
                        addonId =
                            addon.id,
                        addonName =
                            addon.displayName,
                        addonManifestUrl =
                            addon.manifestUrl,
                        catalog =
                            catalog
                    )
                }
            }
            .sortedBy {
                it.catalog.order
            }
    }

    /**
     * Returns only catalogs that should appear
     * on Home, while preserving GLOBAL order.
     */
    fun getHomeCatalogConfigurations():
            List<CatalogConfiguration> {

        return getCatalogConfigurations()
            .filter {
                // Batch C item 1: a disabled config builds/warms no Home rail,
                // matching streams, search and subtitles.
                getInstalledAddons().firstOrNull { addon ->
                    addon.manifestUrl == it.addonManifestUrl
                }?.enabled == true &&
                    // Search placeholders return nothing on a plain browse, so a
                    // rail built from one is always empty. Excluding them here
                    // means such a rail is never even attempted, whatever an older
                    // build stored for its showOnHome.
                    it.catalog.showOnHome && !it.catalog.isSearchPlaceholder
            }
    }

    /**
     * Starts the Home catalogs' first pages fetching before Home asks for them.
     *
     * A cold start spends its opening second or so composing Home before the
     * rail build issues a single catalog request, and every request it then
     * makes is made from scratch. Warming moves that work in front of the
     * composition instead of behind it.
     *
     * It costs no extra traffic when the build arrives: AddonRepository
     * de-duplicates requests that overlap, so a page already in flight is waited
     * on rather than fetched a second time - and a cold Home build fetches every
     * one of these catalogs anyway, so the warm reorders work that was going to
     * happen rather than adding work. The one case where it does add traffic is
     * a process started for something other than the UI (a background worker),
     * where the pages go unread - which is why the warm stays shallow: the first
     * page of the Home catalogs, nothing deeper.
     *
     * Best effort throughout. The rail build is the authority on whether a
     * catalog works and reports its own failures, so a warm that fails is
     * silence rather than a second opinion.
     */
    suspend fun warmHomeCatalogCache() {
        // Wait, briefly, for the add-on list: warming before it has loaded would
        // warm nothing at all.
        withTimeoutOrNull(WARM_ADDON_WAIT_MS) {
            installedAddons.first { it.isNotEmpty() }
        } ?: return

        // The exact shape the rail build asks for, so the in-flight de-dupe in
        // AddonRepository can match it: the same baseUrl rule, the same first
        // page, the same add-on + type + catalog identity.
        val targets =
            getHomeCatalogConfigurations()
                .distinctBy { configuration ->
                    configuration.addonId + "::" +
                        configuration.catalog.type + "::" +
                        configuration.catalog.id
                }
                .mapNotNull { configuration ->
                    val baseUrl =
                        configuration.addonManifestUrl
                            .removeSuffix("manifest.json")
                            .removeSuffix("/")
                    if (baseUrl.isBlank()) {
                        return@mapNotNull null
                    }
                    Triple(baseUrl, configuration.catalog.type, configuration.catalog.id)
                }

        if (targets.isEmpty()) {
            return
        }

        val repository =
            AddonRepository.getInstance()

        val permits =
            Semaphore(
                CATALOG_WARM_CONCURRENCY
            )

        coroutineScope {
            targets
                .map { (baseUrl, type, catalogId) ->
                    async {
                        runCatchingCancellable {
                            permits.withPermit {
                                repository.getCatalog(
                                    baseUrl = baseUrl,
                                    type = type,
                                    catalogId = catalogId
                                )
                            }
                        }
                    }
                }
                .awaitAll()
        }
    }

    /**
     * Force a reload from a profile's store (called on a switch).
     *
     * [profileId] is the incoming profile, passed explicitly by the switch
     * (2026-11-17, F1): the drop now runs BEFORE the new profile becomes the
     * active one, so resolving it here would reload the store of the profile
     * being left - the old list and the old kids ceiling, which is the leak this
     * reload exists to prevent. Null keeps the old meaning (whoever is active),
     * for every caller that is not the switch.
     */
    fun refreshAddons(profileId: String? = null) {
        synchronized(stateLock) {
            loadForLocked(profileId ?: activeStoreProfileId())
        }
}

    /**
     * The auto-update entry point: runs one manifest pass when
     * [AUTO_REFRESH_MIN_INTERVAL_MS] has passed, and reports what it did (null
     * when it was not due).
     *
     * Every automatic trigger goes through here - the app's launch/foreground
     * hook and the periodic worker - so they share one interval and one stamp
     * instead of each keeping a cadence of its own. The timestamp lives in the
     * (scoped) addon prefs, so it naturally tracks the active profile's addons.
     *
     * The due check and the pass it authorizes are one critical section, checked
     * INSIDE the lock. Without that, two triggers arriving together - which is
     * the ordinary case, since a cold launch fires both the Application hook and
     * the Activity's foreground hook - would each read the old timestamp before
     * either had written the new one, and every manifest would be fetched twice.
     * A second caller therefore waits for the pass in flight and then finds the
     * window it just consumed.
     */
    suspend fun refreshInstalledAddonsIfDue(
        minIntervalMs: Long = AUTO_REFRESH_MIN_INTERVAL_MS
    ): AddonRefreshReport? = autoRefreshMutex.withLock {
        val now = System.currentTimeMillis()
        val last = prefs.getLong(LAST_AUTO_REFRESH_KEY, 0L)
        if (now - last < minIntervalMs) return@withLock null

        refreshInstalledAddonsAwait()
    }

    /**
     * Fire-and-forget [refreshInstalledAddonsIfDue], for the callers that are
     * not themselves coroutines (application startup, a foreground transition).
     *
     * Never on the main thread's critical path: the pass fetches every installed
     * add-on's manifest, and the throttle is the only thing gating it.
     */
    fun refreshInstalledAddonsSoon() {
        addonScope.launch {
            runCatchingCancellable { refreshInstalledAddonsIfDue() }.onFailure { error ->
                Log.w(TAG_AUTO_UPDATE, "auto refresh pass failed: ${error.message}")
                com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                    error,
                    mapOf("source" to "addon_auto_refresh")
                )
            }
        }
    }

    /**
     * Auto-update: re-fetch every installed add-on's manifest and apply it,
     * AWAITED.
     *
     * Addon developers evolve their manifests (new catalogs, fixed stream
     * config, renamed entries). Without this the installed snapshot stays
     * frozen at install time until the user manually re-adds the addon.
     *
     * The AWAIT is the point, and it is why this is not the fire-and-forget
     * launch it used to be: the periodic worker's whole job is this pass, and a
     * worker that returns before its work is done is a worker the system may
     * freeze or reclaim the moment it returns (see [AddonManifestRefreshWorker],
     * which also needs the report below to decide between done and retry).
     *
     * Behavior:
     *  - Fetches run in PARALLEL; one failing manifest never blocks or damages
     *    the others (offline-safe: failures are skipped and counted).
     *  - Applies run SEQUENTIALLY through [applyMutex]: each apply is a
     *    read-modify-write of the addon list, so parallel applies would race
     *    and the last writer would clobber the other addons' updates.
     *  - [updateAddonFromManifest] preserves global catalog order, the user's
     *    show/hide + custom-name settings and the addon's enabled toggle.
     *  - Unchanged manifests are detected BEFORE saving, so a no-op refresh
     *    does not dirty prefs, bump [catalogOrderVersion], or enqueue a
     *    pointless sync upload (see [manifestChangesInstalledAddon]).
     */
    suspend fun refreshInstalledAddonsAwait(): AddonRefreshReport {
        // Pin the profile this pass is for: the fetches below outlive a
        // profile switch, and applying one profile's manifest onto another
        // profile's list is how addons used to appear in profiles that never
        // installed them.
        val profileId = activeStoreProfileId()
        val addons = getInstalledAddons()
        if (addons.isEmpty()) return AddonRefreshReport()

        val repository = AddonRepository.getInstance()

        val outcomes =
            coroutineScope {
                addons
                    .map { addon ->
                        async { refreshOneAddon(repository, profileId, addon) }
                    }
                    .awaitAll()
            }

        val report =
            AddonRefreshReport(
                fetched = outcomes.count { it != PassOutcome.FAILED },
                applied = outcomes.count { it == PassOutcome.APPLIED },
                failed = outcomes.count { it == PassOutcome.FAILED }
            )

        // The throttle records a pass that REACHED the add-on hosts. It used to
        // be stamped before the attempt, so a launch with no connectivity - the
        // ordinary state on a TV box seconds after it wakes - bought six hours
        // of nothing, and the next auto attempt was hours away. A pass that got
        // no answer at all leaves the stamp alone, so the next trigger retries.
        //
        // Written to the store this pass was FOR, not the ambient one: the
        // stamp is what suppresses the next auto attempt for that profile's
        // addons, and a profile switch mid-pass would otherwise silence a
        // sibling's next refresh instead.
        if (report.fetched > 0) {
            addonPrefs(profileId)
                .edit()
                .putLong(LAST_AUTO_REFRESH_KEY, System.currentTimeMillis())
                .apply()
        }

        return report
    }

    /**
     * One addon's half of an auto-update pass: fetch its manifest, decide, and
     * apply it when it changed.
     *
     * Split out of [refreshInstalledAddonsAwait] so the per-addon answer can be
     * counted there (fetched / applied / failed), which is what the periodic
     * worker's retry decision needs.
     */
    private suspend fun refreshOneAddon(
        repository: AddonRepository,
        profileId: String?,
        addon: InstalledAddon
    ): PassOutcome {
        // The profile moved while this fetch was in flight: its answer belongs
        // to a list that is no longer the one on screen, and applying it is the
        // cross-profile leak this guard exists for.
        if (activeStoreProfileId() != profileId) return PassOutcome.SKIPPED

        val manifest =
            runCatchingCancellable {
                repository.fetchManifest(addon.manifestUrl)
            }.getOrElse { error ->
                AddonRefreshDiagnostics.recordFailure(error)
                Log.w(TAG_AUTO_UPDATE, "refresh failed for ${addon.id}: ${error.message}")
                return PassOutcome.FAILED
            }

        // Batch D6: unusable/empty capability data keeps the last-good manifest.
        if (manifest.resources.isEmpty() && manifest.catalogs.isEmpty()) {
            AddonRefreshDiagnostics.record("invalid")
            Log.w(TAG_AUTO_UPDATE, "unusable manifest kept last-good for ${addon.id}")
            return PassOutcome.FAILED
        }

        // Change detection: skip saving when nothing the apply would write
        // actually changed. The comparison has to cover EVERY field the apply
        // writes and nothing the user owns, or a real manifest update is
        // silently dropped here while the manual "Refresh addons" (which
        // applies unconditionally) picks it up - see
        // [manifestChangesInstalledAddon].
        if (!manifestChangesInstalledAddon(addon, manifest)) {
            Log.d(TAG_AUTO_UPDATE, "unchanged: ${addon.id}")
            return PassOutcome.UNCHANGED
        }

        var applied = false
        applyMutex.withLock {
            if (activeStoreProfileId() == profileId) {
                updateAddonFromManifest(addon.manifestUrl, manifest)
                applied = true
            }
        }
        if (!applied) return PassOutcome.SKIPPED

        Log.i(
            TAG_AUTO_UPDATE,
            "updated: ${addon.id} " +
                "(catalogs=${manifest.catalogs.size}, " +
                "version=${manifest.version ?: "?"})"
        )
        return PassOutcome.APPLIED
    }
    // Guards every read-modify-write of the addon list (UI mutators on the
    // main thread AND background writers like auto-update / cloud-sync
    // apply). Without it, a UI mutation that read the list before a
    // background manifest apply finishes would write back a stale copy and
    // silently drop that apply (lost update). JVM monitors are reentrant, so
    // nested locked calls (moveCatalog -> getCatalogConfigurations ->
    // saveInstalledAddons) are safe. Every mutator enters through [mutate],
    // which pins the operation to ONE profile: the sync check runs at the
    // outermost entry only, and the write names that same profile.
    private val stateLock = Any()

    private val applyMutex = Mutex()

    /**
     * Serializes the automatic triggers against EACH OTHER (not against the
     * manual refresh or the cloud apply, which go through [applyMutex]): the
     * due check and the pass it authorizes must be atomic, or two triggers
     * arriving together both start a full pass over every installed manifest.
     * See [refreshInstalledAddonsIfDue].
     */
    private val autoRefreshMutex = Mutex()

    /**
     * Apply a cloud-synced addon set. Serialized through the same
     * [applyMutex] as auto-update applies: both replace/merge the full addon
     * list, and unserialized writers would clobber each other's updates.
     */
    suspend fun applySyncedAddons(
        addonsJson: String,
        remoteEditedAt: Long = 0L,
        /**
         * The profile the blob BELONGS to — the profile id its sync row's key is
         * scoped to, resolved by the caller. Defaults to the active profile (the
         * pull path, whose rows were already filtered against it); the realtime
         * path passes the row's own owner, so a sibling profile's addon set is
         * written into THAT profile's store (see
         * com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.applyForProfile).
         * Named explicitly because the row was fetched earlier, and the ambient
         * profile can have changed since.
         */
        targetProfileId: String? = activeStoreProfileId()
    ) {
        applyMutex.withLock {
            val profileId = targetProfileId
            val store = addonPrefs(profileId)
            val localEditedAt = store.getLong(KEY_CONFIG_EDITED_AT, 0L)

            // Never let an older remote configuration replace a newer local
            // one: the configured device keeps its order/names/visibility and
            // re-publishes them. A device with no local configuration
            // (localEditedAt == 0) always accepts the cloud copy, which is how
            // a fresh sibling gets set up. See [AddonsConfigRules].
            if (localEditedAt > 0L &&
                !com.kennyb1201.kbstream.data.sync.AddonsConfigRules
                    .remoteConfigWins(remoteEditedAt, localEditedAt)
            ) {
                return@withLock
            }

            // Batch D1: a removal tombstone on this device beats a stale
            // refresh/account blob, so a removed config cannot be resurrected.
            val tombstones = removedTombstones()
            val incoming = runCatching { adapter.fromJson(addonsJson) }.getOrNull()
            val filtered = incoming?.filterNot { it.manifestUrl in tombstones }
            val effectiveJson = if (incoming != null && filtered != null && filtered.size != incoming.size) {
                adapter.toJson(filtered)
            } else {
                addonsJson
            }
            store.edit().putString(KEY, effectiveJson).apply()

            // Adopt: mirror the fingerprint and demote this device's edit
            // stamp to the remote one, so the just-adopted configuration is
            // not treated as a local edit and echoed straight back. The cloud
            // stamp itself was already folded in by
            // [observeAddonsCloudEditedAt] before this ran.
            val adopted = runCatching { adapter.fromJson(effectiveJson) }.getOrNull()
            val adoption =
                store.edit()
                    .putLong(KEY_CONFIG_EDITED_AT, remoteEditedAt)
            if (adopted != null) {
                adoption.putString(
                    KEY_CONFIG_SIG,
                    com.kennyb1201.kbstream.data.sync.AddonsConfigRules
                        .signature(configView(adopted))
                )
            }
            adoption.apply()

            // Batch D1: when a sibling's blob carried a tombstoned removal,
            // publish the filtered form so the removal beats the stale copy
            // on the other siblings too.
            if (incoming != null && filtered != null && filtered.size != incoming.size) {
                AppContextHolder.appContext?.let { appContext ->
                    enqueueAddonsConfigPublish(
                        context,
                        appContext,
                        profileId,
                        effectiveJson,
                        remoteEditedAt
                    )
                }
            }

            // Reloading the in-memory list is for the profile ON SCREEN: a
            // sibling profile's blob lives in its own store, and that profile's
            // activation loads it from there.
            if (profileId == activeStoreProfileId()) {
                synchronized(stateLock) {
                    loadForLocked(profileId)
                }
            }
        }
    }

    /**
     * Rebuild one global sequence:
     *
     * 0
     * 1
     * 2
     * 3
     * ...
     *
     * across every addon.
     */
    private fun normalizeGlobalCatalogOrder(
        addons: List<InstalledAddon>
    ): List<InstalledAddon> {

        // Sort GLOBALLY by order (stable sort keeps addon-grouped relative
        // order for ties/legacy states). Sorting per-addon here would clamp
        // globally-moved catalogs back to their own addon's group — which is
        // exactly why "move to bottom" previously stopped at the addon
        // boundary instead of the end of the list.
        val orderedCatalogs =
            addons
                .flatMapIndexed { addonIndex, addon ->

                    addon.catalogs
                        .map { catalog ->

                            Triple(
                                addonIndex,
                                addon.id,
                                catalog
                            )
                        }
                }
                .sortedBy {
                    it.third.order
                }

        return addons.map { addon ->
            addon.copy(
                catalogs =
                    orderedCatalogs
                        .withIndex()
                        .filter {
                            it.value.second == addon.id
                        }
                        .map { numbered ->

                            numbered.value.third.copy(
                                order = numbered.index
                            )
                        }
            )
        }
    }

    /**
     * Writes a CatalogConfiguration list back
     * into the nested addon structure.
     */

    private fun saveGlobalCatalogOrder(
    configurations: List<CatalogConfiguration>
) {

    val orderByKey =
        configurations
            .mapIndexed { index, configuration ->

                catalogKey(
                    configuration.addonId,
                    configuration.catalog.type,
                    configuration.catalog.id
                ) to index

            }
            .toMap()

    val updated =
        getInstalledAddons()
            .map { addon ->

                addon.copy(
                    catalogs =
                        addon.catalogs.map { catalog ->

                            val key =
                                catalogKey(
                                    addon.id,
                                    catalog.type,
                                    catalog.id
                                )

                            catalog.copy(
                                order =
                                    orderByKey[key]
                                        ?: catalog.order
                            )
                        }
                )
            }

    saveInstalledAddons(updated)
}

    private fun catalogKey(
        addonId: String,
        type: String,
        id: String
    ): String {

        return "${addonId}::${type.lowercase()}::$id"
    }

    /** Sync-relevant projection of the addon list (see [AddonsConfigRules]). */
    private fun configView(
        addons: List<InstalledAddon>
    ): List<com.kennyb1201.kbstream.data.sync.AddonsConfigRules.Addon> =
        addons.map { addon ->
            com.kennyb1201.kbstream.data.sync.AddonsConfigRules.Addon(
                id = addon.id,
                manifestUrl = addon.manifestUrl,
                enabled = addon.enabled,
                // The addon's own rename counts too (see
                // [AddonsConfigRules.Addon.customName]).
                customName = addon.customName,
                catalogs =
                    addon.catalogs.map { catalog ->
                        com.kennyb1201.kbstream.data.sync.AddonsConfigRules.Catalog(
                            type = catalog.type,
                            id = catalog.id,
                            order = catalog.order,
                            customName = catalog.customName,
                            // Only a catalog the user hid AWAY from its
                            // manifest default is a configuration; addons
                            // that ship catalogs hidden by design must not
                            // make a fresh box look configured.
                            userHidden =
                                !catalog.showOnHome && catalog.defaultShowOnHome
                        )
                    }
            )
        }

    /**
     * Records the configuration this device now holds. Only a write the user
     * caused — or the very first observation of an already-configured device,
     * the rollout case — may claim an edit timestamp. A manifest refresh, a
     * reload and an adopted cloud blob all update the fingerprint without
     * claiming an edit, so an untouched device can never out-stamp a
     * configured one.
     */
    private fun recordConfigWrite(
        addons: List<InstalledAddon>,
        profileId: String?,
        userEdit: Boolean
    ) {
        val view = configView(addons)
        val rules = com.kennyb1201.kbstream.data.sync.AddonsConfigRules
        val signature = rules.signature(view)
        val store = addonPrefs(profileId)
        val previous = store.getString(KEY_CONFIG_SIG, null)
        val editor = store.edit().putString(KEY_CONFIG_SIG, signature)
        if (rules.shouldStampEdit(
                previousSignature = previous,
                signature = signature,
                userEdit = userEdit,
                configured = rules.looksConfigured(view)
            )
        ) {
            editor.putLong(KEY_CONFIG_EDITED_AT, System.currentTimeMillis())
        }
        editor.apply()
    }

    /**
     * Batch D4: a backup's `addons` section validated, written, stamped and
     * published. An empty array is deliberate and must not seed defaults.
     */
    fun restoreAddonsFromBackup(addonsJson: String): Boolean {
        val parsed = runCatching { adapter.fromJson(addonsJson) }.getOrNull() ?: return false
        synchronized(stateLock) {
            val profileId = loadedProfileId
            val store = addonPrefs(profileId)
            // A deliberate restore clears removal tombstones for restored URLs.
            val restoredUrls = parsed.map { it.manifestUrl }.toSet()
            val tombstones = removedTombstones() - restoredUrls
            store.edit()
                .putStringSet(KEY_REMOVED_TOMBSTONES, tombstones)
                .putString(KEY, addonsJson)
                .apply()
            parsedLoads[profileId] = ParsedAddonLoad(addonsJson, AddonLoad(parsed))
            recordConfigWrite(parsed, profileId, userEdit = true)
            _installedAddons.value = parsed
            _catalogOrderVersion.value += 1
            AppContextHolder.appContext?.let { appContext ->
                enqueueAddonsConfigPublish(
                    context,
                    appContext,
                    profileId,
                    addonsJson,
                    store.getLong(KEY_CONFIG_EDITED_AT, 0L)
                )
            }
            return true
        }
    }

    /**
     * Batch D5: an add-on edit made while the secret ring is locked is not
     * stranded. The secret row itself is never queued while locked (F1); only
     * the profile id is remembered, and [flushPendingAddonsPublish] re-enqueues
     * the current sealed payload once the ring unlocks.
     */
    private fun enqueueAddonsConfigPublish(
        context: Context,
        appContext: Context,
        profileId: String?,
        json: String,
        editedAt: Long
    ) {
        val sync = com.kennyb1201.kbstream.data.sync.SupabaseSync
        if (!sync.isSignedIn()) return
        if (!com.kennyb1201.kbstream.data.sync.secret.SyncSecretBlobs.canPublishSecret()) {
            pendingAddonsPrefs(context).edit()
                .putStringSet(
                    KEY_PENDING_ADDONS_PROFILES,
                    pendingAddonsPrefs(context)
                        .getStringSet(KEY_PENDING_ADDONS_PROFILES, emptySet()).orEmpty() +
                        (profileId ?: "default")
                )
                .apply()
            return
        }
        sync.enqueuePrefs(
            appContext,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_ADDONS,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildAddons(json, editedAt),
            profileId
        )
    }

    /** Called by sync after an unlock; queues every add-on profile held back. */
    fun flushPendingAddonsPublish(context: Context) {
        val sync = com.kennyb1201.kbstream.data.sync.SupabaseSync
        if (!sync.isSignedIn() ||
            !com.kennyb1201.kbstream.data.sync.secret.SyncSecretBlobs.canPublishSecret()
        ) return
        val prefs = pendingAddonsPrefs(context)
        val pending = prefs.getStringSet(KEY_PENDING_ADDONS_PROFILES, emptySet()).orEmpty().toSet()
        if (pending.isEmpty()) return
        pending.forEach { profileKey ->
            val profileId = profileKey.takeIf { it != "default" }
            val store = addonPrefs(profileId)
            val json = store.getString(KEY, null) ?: return@forEach
            sync.enqueuePrefs(
                context.applicationContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_ADDONS,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildAddons(
                    json,
                    store.getLong(KEY_CONFIG_EDITED_AT, 0L)
                ),
                profileId
            )
        }
        prefs.edit().putStringSet(KEY_PENDING_ADDONS_PROFILES, emptySet()).apply()
    }

    private fun pendingAddonsPrefs(context: Context) =
        Prefs.file(context.applicationContext, PENDING_ADDONS_PREFS)

    /**
     * The active profile's catalog-configuration edit stamp, or 0 when this
     * device has no deliberate configuration to share.
     */
    fun addonsConfigEditedAt(): Long =
        addonPrefs(activeStoreProfileId()).getLong(KEY_CONFIG_EDITED_AT, 0L)

    /** Batch H5: age source for diagnostics; 0 when no pass has reached a host. */
    fun lastAutoRefreshAt(): Long =
        addonPrefs(activeStoreProfileId()).getLong(LAST_AUTO_REFRESH_KEY, 0L)

    /** Edit stamp of the account copy this device last adopted (0 if never). */
    fun addonsConfigCloudAt(): Long =
        addonPrefs(activeStoreProfileId()).getLong(KEY_CONFIG_CLOUD_AT, 0L)

    /**
     * Learns the account's configuration edit stamp from a pulled row, so the
     * publish gate stops re-sending a configuration the cloud already holds.
     * This is deliberately fed by PULLS (the authoritative cloud copy) rather
     * than advanced at push time: a push that never reached the cloud (an app
     * kill mid-flush) must not silence the next attempt.
     */
    fun observeAddonsCloudEditedAt(
        remoteEditedAt: Long,
        /** The profile the cloud blob belongs to; null = the active profile. */
        profileId: String? = activeStoreProfileId()
    ) {
        val store = addonPrefs(profileId)
        if (remoteEditedAt > store.getLong(KEY_CONFIG_CLOUD_AT, 0L)) {
            store.edit().putLong(KEY_CONFIG_CLOUD_AT, remoteEditedAt).apply()
        }
    }

    private fun defaultAddons():
            List<InstalledAddon> {

        return listOf(

            InstalledAddon(
                manifestUrl =
                    "https://v3-cinemeta.strem.io/manifest.json",

                id =
                    "com.linvo.cinemeta",

                name =
                    "Cinemeta",

                resources =
                    listOf(
                        "catalog",
                        "meta"
                    ),

                catalogs =
                    listOf(

                        ManifestCatalog(
                            type = "movie",
                            id = "top",
                            name = "Top Movies",
                            showOnHome = true,
                            order = 0
                        ),

                        ManifestCatalog(
                            type = "series",
                            id = "top",
                            name = "Top Series",
                            showOnHome = true,
                            order = 1
                        )
                    )
            )
        )
    }

    companion object {

        private const val KEY =
            "installed_addons_json"

        /** Batch D1: removed manifest URLs that a stale refresh/sync may not resurrect. */
        private const val KEY_REMOVED_TOMBSTONES =
            "removed_addon_urls"

        private const val PENDING_ADDONS_PREFS = "sync_pending_addons_publish"
        private const val KEY_PENDING_ADDONS_PROFILES = "profiles"

        // Shadow keys holding the sync bookkeeping for the catalog
        // configuration in [KEY]. Never user data, never published:
        //  - KEY_CONFIG_SIG: fingerprint of the last observed configuration,
        //  - KEY_CONFIG_EDITED_AT: when the user last changed it deliberately,
        //  - KEY_CONFIG_CLOUD_AT: edit stamp of the account copy last adopted.
        /**
         * How long [warmHomeCatalogCache] waits for the add-on list to load
         * before giving up. That list is read off the main thread, so the
         * process can genuinely start this early; past this the rail build has
         * begun anyway and there is nothing left to be ahead of.
         */
        private const val WARM_ADDON_WAIT_MS = 1_500L

        /**
         * Requests the catalog warm holds in flight.
         *
         * Not a second budget competing with the rail build's: the warm and the
         * rail build ask for the SAME catalogs, and AddonRepository.getCatalog
         * collapses the duplicates into one request per catalog. So this is the
         * width at which those shared requests get issued first, and whatever
         * head start the warm takes the rail build inherits; holding it under
         * the rail build's own cap bought nothing and only throttled the set
         * both of them wait on. A field report put startup.catalogWarm at 4.7s
         * - this cap's wave count - with every rail build queued behind those
         * same requests.
         */
        internal const val CATALOG_WARM_CONCURRENCY = 8

        private const val KEY_CONFIG_SIG = "addons_config_sig"
        private const val KEY_CONFIG_EDITED_AT = "addons_config_edited_at"
        private const val KEY_CONFIG_CLOUD_AT = "addons_config_cloud_at"

        private const val TAG =
            "AddonManager"

        private const val TAG_AUTO_UPDATE =
            "ADDON_AUTO_UPDATE"

        private const val LAST_AUTO_REFRESH_KEY =
            "last_addon_auto_refresh_ms"

        /**
         * Minimum gap between automatic manifest refresh passes, shared by the
         * launch/foreground hook and the periodic worker (which is why neither
         * names a "launch" any more). Six hours is the launch side's own rule:
         * the app process is frequently recreated - Fire TV aggressively kills
         * backgrounded activities - and re-fetching every manifest on each
         * recreation would be wasteful.
         */
        private const val AUTO_REFRESH_MIN_INTERVAL_MS =
            6L * 60L * 60L * 1000L

        @Volatile
        private var INSTANCE: AddonManager? = null

        fun getInstance(
            context: Context
        ): AddonManager {

            return INSTANCE
                ?: synchronized(this) {

                    INSTANCE
                        ?: AddonManager(
                            context.applicationContext
                        ).also {
                            INSTANCE = it
                        }
                }
        }
    }
}

/**
 * The host part of [url], lower-cased, or null when the string carries none.
 *
 * Hand-rolled rather than okhttp's `toHttpUrlOrNull` because this module
 * handles manifest URLs as strings throughout (see the baseUrl rule in
 * `refreshHomeCatalogs`), and so the rule lives in one place a unit test can
 * pin. It only has to be right about the addresses an addon can be installed
 * under, which includes the bare ones: an IPv6 literal keeps its brackets off,
 * userinfo and the port are dropped, and a port on its own ("aiostreams.lan:3000")
 * is not the host.
 */
internal fun hostOfUrl(url: String): String? {
    val afterScheme = url.substringAfter("://", missingDelimiterValue = url)
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    val hostPart = authority.substringAfterLast('@')
    val host = if (hostPart.startsWith("[")) {
        hostPart.substringAfter('[').substringBefore(']')
    } else {
        hostPart.substringBefore(':')
    }
    return host.trim().lowercase().ifEmpty { null }
}

/**
 * A catalog plus the addon it belongs to.
 */
data class CatalogConfiguration(
    val addonId: String,
    val addonName: String,
    val addonManifestUrl: String,
    val catalog: ManifestCatalog
)

/**
 * What one automatic manifest pass did.
 *
 * [fetched] counts the add-ons the hosts ANSWERED for - not the ones that
 * changed - because that is the evidence the device was online and the add-ons
 * are reachable. It is what the refresh throttle is stamped on and what the
 * periodic worker's done/retry decision turns on (see
 * [AddonManager.refreshInstalledAddonsAwait] and [AddonManifestRefreshWorker]).
 */
data class AddonRefreshReport(
    val fetched: Int = 0,
    val applied: Int = 0,
    val failed: Int = 0
)

/** One add-on's contribution to a pass; see [AddonManager.refreshInstalledAddonsAwait]. */
private enum class PassOutcome { APPLIED, UNCHANGED, FAILED, SKIPPED }
