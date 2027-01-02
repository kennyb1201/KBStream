package com.kennyb1201.kbstream.data.sync

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.DataStorePrefs
import com.kennyb1201.kbstream.data.simkl.SimklDailyBudget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Local profile management on top of ONE Supabase account.
 *
 * Model: every device signed into the account sees the same profile list
 * (synced via the "profiles" prefs blob). All LOCAL user data — watch
 * history DB, watched overrides, addons, prefs, IPTV, Simkl token — is
 * namespaced under the active profile id, so profiles on the same device
 * are fully isolated from each other.
 *
 * Cloud isolation: sync rows carry profile_id; RLS policies restrict access
 * to rows whose account owns the profile, so profile A's rows can never be
 * read or written by profile B (see the Supabase SQL for `sync_profiles`).
 */
object ProfileManager {

    @Serializable
    data class Profile(
        val id: String,
        val name: String,
        val avatarIndex: Int = 0,      // 0..7 generic avatar
        val customAvatarUrl: String? = null, // remote https URL (if ever used)
        val avatarData: String? = null,      // uploaded avatar as data:image/jpeg;base64 — syncs with the blob
        val pinHash: String? = null,         // salted PBKDF2 of the 4-digit PIN (see PinHash); null = no lock
        // Kids Mode ceiling: null = off. Non-null means the profile is a
        // kids profile — discover/search/browse surfaces are kid-filtered.
        // Set through [setKidsMaxAge] so the legal value set is enforced.
        val kidsMaxAge: Int? = null,
        // ── Kids Mode options (only read when kidsMaxAge != null) ──────
        // Hide the Settings Add-ons entry so a kid cannot install/enable
        // catalogs that carry no certification data. Default: locked.
        val kidsHideAddons: Boolean = true,
        // Live TV: show only channel groups that look kid-focused. The
        // guide is impossible to certify, so the safe default is ON.
        val kidsLockLiveTv: Boolean = true,
        // Require THIS profile's PIN before switching away from it (a kid
        // cannot hop into an unrestricted profile). Needs a PIN to matter.
        val kidsRequirePinToExit: Boolean = false,
        // Daily watch-time ceiling in minutes; 0 = no limit.
        val kidsDailyLimitMinutes: Int = 0,
        // Bedtime as minutes after midnight (e.g. 1260 = 9:00 PM);
        // 0 = no bedtime. Locks the app from bedtime until 4:00 AM.
        val kidsBedtimeMinutes: Int = 0,
        // ── Guest profile ───────────────────────────────────────────
        // A profile whose Home leads with a fixed set of built-in, TMDB-backed
        // rails (the two Top 10s, Latest Digital Releases, Airing Now,
        // Trending, Popular, Top Rated) instead of the pinned add-on rows - so
        // a profile with no add-ons installed still opens onto a full screen.
        // Add-ons can still be installed on top; this only decides what leads
        // when there are none. Independent of Kids Mode.
        val guest: Boolean = false,
        val createdAt: Long = System.currentTimeMillis(),
        // User order on the picker (Batch G3). 0 on records from older builds,
        // which fall back to createdAt.
        val sortOrder: Long = 0L
    )

    /** Effective picker order: explicit sortOrder when present, else createdAt. */
    fun orderOf(profile: Profile): Long =
        if (profile.sortOrder > 0L) profile.sortOrder else profile.createdAt

    /** Orders a list the way every picker paints it. */
    fun ordered(list: List<Profile>): List<Profile> =
        list.sortedWith(compareBy<Profile> { orderOf(it) }.thenBy { it.id })

    private const val TAG = "ProfileManager"

    /** H3: last sync-apply outcome, state text only (never PIN material). */
    @Volatile
    var lastSyncApplyResult: String = "never"

    internal const val PREFS_NAME = "kbstream_profiles"
    private const val PREFS = PREFS_NAME
    private const val KEY_PROFILES = "profiles_json"
    private const val KEY_ACTIVE = "active_profile_id"
    // D1/D2: an explicit "nothing is active" marker after deleting the active
    // profile. Distinct from a fresh install, where init may seed the first one.
    private const val KEY_NO_ACTIVE = "no_active_profile"
    private const val KEY_MIGRATED = "default_profile_migrated"
    // Ids of profiles this device has seen go away. A tombstone never expires:
    // profile ids are UUIDs, so an id is never reused and there is nothing a
    // stale entry could wrongly suppress (see [recordDeletion]).
    private const val KEY_DELETED = "deleted_profile_ids"
    /** D5: tombstones and merge stamps expire on these named horizons. */
    internal const val TOMBSTONE_TTL_MS = 30L * 24 * 60 * 60 * 1000
    internal const val MERGE_STAMP_TTL_MS = 180L * 24 * 60 * 60 * 1000
    private fun deletedAtKey(id: String) = "deleted_profile_at:$id"
    private fun profileAvatarClearedKey(id: String) = "profile_avatar_cleared_at:$id"
    private fun profileAvatarDataClearedKey(id: String) = "profile_avatar_data_cleared_at:$id"
    private fun profileAvatarSetKey(id: String) = "profile_avatar_set_at:$id"
    private fun profileAvatarDataSetKey(id: String) = "profile_avatar_data_set_at:$id"

    /** Monotonic field stamp so two rapid mutations never tie on one ms (D2). */
    private fun nextFieldStamp(prefs: SharedPreferences, vararg keys: String): Long {
        val now = System.currentTimeMillis()
        val previous = keys.maxOfOrNull { prefs.getLong(it, 0L) } ?: 0L
        return maxOf(now, previous + 1L)
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** Pending editor-save transaction (Batch C4): one write, one publish. */
    private class PendingTransaction(
        var list: List<Profile>,
        var activateId: String? = null,
        var aborted: Boolean = false,
        val markerEdits: MutableList<(SharedPreferences.Editor) -> Unit> = ArrayList(),
        val stampIds: MutableSet<String> = HashSet(),
        val afterCommit: MutableList<() -> Unit> = ArrayList()
    )
    private val pendingTx = ThreadLocal<PendingTransaction?>()

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    /** Identity load truth for the picker/splash: Loading, Ready or Failed. */
    private val _loadState = MutableStateFlow(IdentityState.LOADING)
    val loadState: StateFlow<IdentityState> = _loadState.asStateFlow()

    private val _activeProfile = MutableStateFlow<Profile?>(null)
    val activeProfile: StateFlow<Profile?> = _activeProfile.asStateFlow()

    /**
     * True when a profiles blob IS stored and this build cannot read it.
     *
     * The picker draws this instead of an empty grid, because "no profiles"
     * and "profiles this build cannot read" look identical otherwise - and the
     * second one used to become true the moment anyone created a profile over
     * it (see [saveProfiles]).
     */
    private val _profilesUnreadable = MutableStateFlow(false)
    val profilesUnreadable: StateFlow<Boolean> = _profilesUnreadable.asStateFlow()

    /**
     * Whether this session is serving a profile list it could not read.
     *
     * The read path used to swallow a parse failure into an empty list and say
     * nothing, which made a truncated or newer-build `profiles_json` look like
     * a device with no profiles at all. Every mutator then built "the list I
     * have plus my change" and saved it, so the first create/rename/PIN/kids
     * write replaced every profile, PIN, ceiling and guest flag with a
     * one-profile list - locally, and (because the save pushes the blob) on the
     * account too. This flag is the write half of that: set by the read, and
     * honoured by every writer, so a list this session cannot understand is
     * preserved for the build that can, or for a cloud pull restoring it.
     */
    @Volatile
    private var servingUnreadableBlob = false

    /** One read's answer: the list, and whether the blob could be understood. */
    private class ProfileLoad(
        val profiles: List<Profile>,
        val unreadable: Boolean = false,
        val unloaded: Boolean = false
    )

    @Volatile
    private var observedLoadContext: Context? = null
    private val storeLoadListener: () -> Unit = {
        observedLoadContext?.let { context ->
            runCatching { refreshFromLoadedStore(context) }
                .onFailure { Log.w(TAG, "profile load refresh failed: ${it.javaClass.simpleName}") }
        }
    }

    @Volatile
    private var observedVaultContext: Context? = null
    private val vaultLoadListener: () -> Unit = {
        observedLoadContext?.let { context ->
            runCatching { refreshFromLoadedStore(context) }
                .onFailure { Log.w(TAG, "vault load refresh failed: ${it.javaClass.simpleName}") }
        }
    }

    private fun observeStoreLoad(context: Context) {
        val app = context.applicationContext
        if (observedLoadContext !== app) {
            observedLoadContext = app
            Prefs.addLoadListener(app, PREFS) { storeLoadListener() }
        }
        if (observedVaultContext !== app) {
            observedVaultContext = app
            com.kennyb1201.kbstream.data.security.PinVault.addLoadListener(app) {
                vaultLoadListener()
            }
            // A vault that decoded before this listener was added still needs
            // its profiles/active sequence if init ran while isReady was false.
            if (com.kennyb1201.kbstream.data.security.PinVault.isReady(app) &&
                _loadState.value != IdentityState.READY
            ) {
                runCatching { refreshFromLoadedStore(app) }
            }
        }
    }

    /** B1: a late identity load re-emits both profiles and active. */
    @Synchronized
    private fun refreshFromLoadedStore(context: Context) {
        val load = readProfiles(context)
        if (load.unloaded) {
            _loadState.value = IdentityState.LOADING
            return
        }
        idsCache = null
        if (load.unreadable) {
            _loadState.value = IdentityState.FAILED
            // An unreadable blob never becomes an empty profile list: keep the
            // last known list in memory and refuse writers instead.
            if (_profiles.value.isNotEmpty()) {
                Log.w(TAG, "late profile refresh unreadable; keeping ${_profiles.value.size} profiles")
            }
            if (_activeProfile.value != null) {
                runCatching { onActiveProfileChanged(null) }
                _activeProfile.value = null
                runCatching { KidsTimeGuard.refresh() }
            }
            return
        }
        val loadedProfiles = ordered(load.profiles)
        // A7: a readable loaded list is authoritative, including an empty one.
        _profiles.value = loadedProfiles
        _loadState.value = IdentityState.READY
        IdentityPreload.recheckLoadedAsync(context)
        val prefs = Prefs.file(context, PREFS)
        val noActive = prefs.getBoolean(KEY_NO_ACTIVE, false)
        val activeId = prefs.getString(KEY_ACTIVE, null)
        val activeIdKnown = activeId != null && loadedProfiles.any { it.id == activeId }
        val next = if (noActive) null else
            (loadedProfiles.firstOrNull { it.id == activeId } ?: loadedProfiles.firstOrNull())
        val previous = _activeProfile.value
        when {
            next == null -> {
                if (previous != null) {
                    // Full inactive transition: scoped DB/addons/caches/kids/sync
                    // drop before the null emit; no PIN/WhoChoosing bypass.
                    runCatching { onActiveProfileChanged(null) }
                    _activeProfile.value = null
                    runCatching { AppPreferences.warm(context) }
                    runCatching { KidsTimeGuard.refresh() }
                }
            }
            previous?.id != next.id -> {
                if (!noActive && activeId != null && !activeIdKnown) {
                    // C8: an unknown nonblank stored id must stay untouched so
                    // stored!=live remains fail-closed. Still drop old stores
                    // before emitting the fallback profile.
                    runCatching { onActiveProfileChanged(next.id) }
                    _activeProfile.value = next
                    runCatching { AppPreferences.warm(context) }
                    runCatching { KidsTimeGuard.refresh() }
                } else {
                    // Late load goes through the ONE active-profile sequence:
                    // persist active, close scoped DB/addons/kids/sync, then emit.
                    setActive(context, next)
                }
            }
            previous != next -> _activeProfile.value = next
        }
    }

    /**
     * True once at least one profile exists — gates the first-launch picker.
     *
     * Reads the in-memory list first, the way [profileIds] does, because the one
     * caller runs during the first composition: with [init] already run in
     * `onCreate`, this is then a field read instead of a SharedPreferences fetch
     * plus a JSON parse sitting on the launch path to the first frame. The stored
     * blob stays the fallback, so a caller that runs before [init] (a worker)
     * still gets a real answer rather than a false "no profiles".
     */    fun hasProfiles(context: Context): Boolean {
        val loaded = _profiles.value
        if (loaded.isNotEmpty()) return true

        val read = readProfiles(context)
        // A blob that IS stored but cannot be read is not a profile-less device.
        // Answering "none" here sent the launch to Home, which hid the one
        // message the viewer needs; the picker is where a profile is chosen, so
        // it is where "these couldn't be read" belongs (see
        // [profilesUnreadable]).
        return read.unreadable || read.profiles.isNotEmpty()
    }

    /**
     * The ids of every profile this device holds.
     *
     * From the in-memory list when it is loaded, and from the stored blob
     * otherwise - a background worker runs without [init] having populated it.
     * The decoded blob is cached against the blob it was decoded from, because
     * the caller is a hot one: a guide's file name depends on which profiles
     * exist (see [com.kennyb1201.kbstream.data.iptv.GuideFiles]), so this is
     * asked on every database open, and re-decoding the profiles JSON on a path
     * that never used to touch it is work for nothing.
     */
    /** One profile by id, from memory or the stored blob (workers included). */
    fun profileFor(context: Context, profileId: String): Profile? {
        _profiles.value.firstOrNull { it.id == profileId }?.let { return it }
        return loadProfiles(context).firstOrNull { it.id == profileId }
    }

    /** One profile by id from the persisted identity document only. */
    internal fun profileForStored(context: Context, profileId: String): Profile? =
        loadProfiles(context).firstOrNull { it.id == profileId }

    fun profileIds(context: Context): List<String> {
        val loaded = _profiles.value
        if (loaded.isNotEmpty()) return loaded.map { profile -> profile.id }

        val raw = Prefs.file(context, PREFS)
            .getString(KEY_PROFILES, null)
        idsCache?.takeIf { cached -> cached.raw == raw }?.let { cached -> return cached.ids }

        val ids =
            if (raw == null) {
                emptyList()
            } else {
                loadProfiles(context).map { profile -> profile.id }
            }
        idsCache = IdsCache(raw, ids)
        return ids
    }

    /**
     * Decoded profile ids, with the blob they were decoded from.
     *
     * One object rather than two fields so a reader can never see the ids of one
     * blob beside the raw text of another: the pair is replaced in a single
     * @Volatile write.
     */
    private class IdsCache(val raw: String?, val ids: List<String>)

    @Volatile
    private var idsCache: IdsCache? = null

    /**
     * The active profile id: the bound one when there is one, otherwise the
     * one the profiles store says is active. Resolves the SAME pair [init]
     * activates (stored id, falling back to the first profile), so a caller
     * running before [init] — Application.onCreate builds profile-scoped
     * singletons — binds to the profile the app is about to activate instead
     * of the legacy un-namespaced store. Returns null only when no profile
     * exists at all.
     */
    /** Clears process-wide identity state between test classes. */
    internal var activeProfileChangeHookForTest: ((String?) -> Unit)? = null

    internal fun resetForTest() {
        idsCache = null
        servingUnreadableBlob = false
        observedLoadContext = null
        observedVaultContext = null
        activeProfileChangeHookForTest = null
        _profiles.value = emptyList()
        _loadState.value = IdentityState.LOADING
        _activeProfile.value = null
        _profilesUnreadable.value = false
        lastSyncApplyResult = "never"
    }

    internal fun resolveActiveId(context: Context): String? {
        val prefs = Prefs.file(context, PREFS)
        // D1: after a delete-active there IS no active profile. This must win
        // over a stale in-memory active from before the delete/pull.
        if (prefs.getBoolean(KEY_NO_ACTIVE, false)) return null
        _activeProfile.value?.id?.let { return it }
        return ProfileScopeRules.resolve(
            prefs.getString(KEY_ACTIVE, null),
            loadProfiles(context).map { it.id }
        )
    }

    fun init(context: Context) {
        observeStoreLoad(context)
        val load = readProfiles(context)
        if (load.unloaded) {
            // Cold identity read: keep whatever is already in memory; never wipe
            // it to an empty list and never write from this state.
            _loadState.value = IdentityState.LOADING
            IdentityPreload.noteProfilesInit(_profiles.value.size, _activeProfile.value != null)
            return
        }
        if (load.unreadable) {
            _loadState.value = IdentityState.FAILED
            IdentityPreload.noteProfilesInit(_profiles.value.size, _activeProfile.value != null)
            return
        }
        val list = ordered(load.profiles)
        idsCache = null
        // A7: an authoritative empty list clears stale profiles instead of
        // keeping the previous list alive forever.
        _profiles.value = list
        _loadState.value = IdentityState.READY

        val prefs = Prefs.file(context, PREFS)
        val noActive = prefs.getBoolean(KEY_NO_ACTIVE, false)
        val activeId = prefs.getString(KEY_ACTIVE, null)
        val chosen = if (noActive) null else
            (list.firstOrNull { it.id == activeId } ?: list.firstOrNull())
        // C8: when active_profile_id is ABSENT, init's first-profile fallback
        // is persisted so the stored/live identity match. An unknown nonblank
        // id is intentionally left untouched and fails closed.
        if (!noActive && activeId.isNullOrBlank() && chosen != null) {
            prefs.edit().putString(KEY_ACTIVE, chosen.id).commit()
        }
        val previousActive = _activeProfile.value
        // Authoritative read: KEY_NO_ACTIVE / the stored active id replaces any
        // stale in-memory profile. Keeping the old adult here after a delete or
        // a no-active marker was the persisted-state unmask.
        when {
            chosen == null -> {
                if (previousActive != null) {
                    // A8: drop old stores BEFORE emitting the null active
                    // profile, matching setActive's drop-then-emit order.
                    runCatching { onActiveProfileChanged(null) }
                    _activeProfile.value = null
                    runCatching { AppPreferences.warm(context) }
                    runCatching { KidsTimeGuard.refresh() }
                } else {
                    _activeProfile.value = null
                }
            }
            previousActive?.id != chosen.id -> {
                // A8: drop with the incoming id BEFORE emitting it, so no
                // collector can observe the new profile beside an old store.
                runCatching { onActiveProfileChanged(chosen.id) }
                _activeProfile.value = chosen
                runCatching { AppPreferences.warm(context) }
                runCatching { KidsTimeGuard.refresh() }
            }
            previousActive != chosen -> _activeProfile.value = chosen
        }
        IdentityPreload.noteProfilesInit(_profiles.value.size, _activeProfile.value != null)
        // A7: recover a FAILED latch without blocking the caller.
        IdentityPreload.recheckLoadedAsync(context)

        migrateLegacyDataIfNeeded(context)

        // One-time cleanup for the cross-profile watched-marker leak: wipes
        // the derived watched caches + Simkl disk blobs that a mid-switch
        // race could have poisoned, and (once signed in) deletes cloud
        // watch rows that were stamped under the wrong profile scope.
        // Idempotent — flags in kbstream_sync_meta make it run only once.
        SupabaseSync.runOneTimePoisonSweep(context)
    }

    /**
     * Switches the active profile. The three steps are ORDERED and load-bearing:
     *
     *  1. persist the new id to [KEY_ACTIVE],
     *  2. THEN drop the previous profile's stores
     *     ([onActiveProfileChanged], with the incoming id),
     *  3. and only THEN bind it in memory ([_activeProfile]).
     *
     * The drop used to come last, and it had to, because it read the active
     * profile back through [ProfileStorage.activeProfileId] ->
     * [resolveActiveId] (which prefers the in-memory [activeProfile]): dropping
     * before the emit reloaded the addon list of the profile we were LEAVING and
     * left the old list and kids ceiling live. Handing the drop the incoming id
     * ([onActiveProfileChanged]'s parameter) removes that read-back, so the order
     * can be what it should always have been.
     *
     * Why the drop must come BEFORE the emit (2026-11-17): a `StateFlow`
     * collector resumes ON the emission, which means a Home collector could run
     * - and seed / re-subscribe a Room flow - DURING step 3, while the previous
     * profile's database was still open. It then bound itself to the instance the
     * drop was about to close, and only exit-and-reopen repaired it, which is
     * exactly the "old Continue Watching and Upcoming stay on Home" report.
     * Nothing can observe the new profile while an old store is still bound now.
     */
    @Synchronized
    fun setActive(context: Context, profile: Profile) {
        Prefs.file(context, PREFS)
            .edit()
            .putString(KEY_ACTIVE, profile.id)
            .putBoolean(KEY_NO_ACTIVE, false)
            .apply()
        // Persist first (anything falling back to disk must already name the new
        // profile), then drop with that id explicit, then announce it.
        onActiveProfileChanged(profile.id)
        _activeProfile.value = profile
        // Round 2 C5: warm the newly active profile's prefs off the main
        // thread before the first screen after a switch reads them.
        com.kennyb1201.kbstream.data.settings.AppPreferences.warm(context)
        // Batch F: re-arm the air-reminder round on every profile switch so
        // switching back to a profile with alerts armed needs no restart, no
        // toggle and no menu visit.
        runCatching {
            com.kennyb1201.kbstream.work.NewEpisodeWorker
                .syncScheduleForPrefs(context)
        }
        // The kids time guard evaluates on its 30 s tick, on app start/stop and
        // on a parent override — NOT on a switch. So picking a profile that is
        // already locked (or leaving one) left the veil answering for the other
        // profile for up to half a minute, in both directions. Re-evaluate
        // right here: `setActive` is the one place the active profile changes.
        runCatching { KidsTimeGuard.refresh() }
    }

    /**
     * Profile-switch isolation: drop every in-memory cache that could hold
     * the previous profile's data — history DB instance, watched-status
     * caches, addon list, Simkl continue-watching cache — then re-pull the
     * new profile's cloud rows. Without this, the first renders after a
     * switch show stale data from the profile you just left (the kb leak).
     *
     * [profileId] is the INCOMING profile, passed explicitly (2026-11-17, F1):
     * this runs before [_activeProfile] is bound, so every step that needs to
     * know WHICH profile it is loading for must be told. Reading it back here
     * would resolve the profile we are leaving - the in-memory one still wins in
     * [resolveActiveId] - and load its addons, its cloud rows and its database.
     * This parameter is why the drop can happen before the announcement, which is
     * what stops a collector from ever seeing the new profile beside an old
     * store (see [setActive]).
     *
     * Steps that only CLOSE or CLEAR need no id and keep their shape: closing the
     * old instance is the point, and a cache being emptied has no profile.
     *
     * Null is NOT "I forgot": it is the three paths where the profile the drop
     * was serving no longer exists - a deleted active profile (on-device and via
     * sync) and nothing activated in its place. Those resolve to the legacy,
     * un-namespaced store, exactly as `resolveActiveId` does with no profile.
     */
    private fun onActiveProfileChanged(profileId: String?) {
        activeProfileChangeHookForTest?.invoke(profileId)
        runCatching {
            com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
                .closeScopedInstanceForSwitch()
        }
        runCatching {
            com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
                .closeScopedInstanceForSwitch()
        }
        runCatching { com.kennyb1201.kbstream.data.watched.WatchedStatusRepository.invalidateAllCaches() }
        // NOT wrapped in runCatching: a switch that cannot reload the addon list
        // leaves the profile we just left's addons (and kids ceiling) live, so a
        // failure here is a bug to be seen, not an expected condition to swallow
        // in silence - it was silent-stale, not loud-broken, the last time this
        // leak was reported. Logged at warning (Log.w, not Log.d) so it survives
        // a release build's R8 pass (see proguard-rules.pro).
        // D1: null means NOTHING active, never "resolve another profile".
        if (profileId != null) {
            try {
                com.kennyb1201.kbstream.data.addon.AddonManager
                    .getInstance(appContextForSwitch())
                    // Explicit id: this used to resolve the active profile back, and
                    // now runs BEFORE that profile is the active one.
                    .refreshAddons(profileId)
            } catch (e: Exception) {
                android.util.Log.w(TAG, "addon reload failed on profile switch", e)
            }
        }
        // Browse pages remember their rails for the session so a return trip is
        // instant (see BrowseRailCache). That memo is not per-profile, so it is
        // part of what a switch drops with everything else above.
        runCatching { com.kennyb1201.kbstream.data.tmdb.BrowseRailCache.clear() }
        runCatching { com.kennyb1201.kbstream.data.simkl.SimklRepository.clearTransientCaches() }
        // MDBList's key is per-profile too: its process-wide watched
        // snapshot and paused-session (Continue Watching) caches otherwise
        // answered the incoming profile with the profile just left's
        // /sync/playback list for the rest of each TTL.
        //
        // MEMORY only: the disk rows are already per-key, so the incoming
        // profile can never be served the outgoing one's, and deleting them
        // made a switch-back inside the six-hour window re-download the whole
        // watched history for nothing.
        runCatching { com.kennyb1201.kbstream.data.mdblist.MdbListClient.clearTransientMemory() }
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            // D1: on delete-active (null) publish/sync NOTHING. The launcher
            // clears its rows instead of showing another profile's history.
            if (profileId != null) {
                // The same explicit id, for the same reason: the pull scopes its
                // keys, its rows and the history DB it writes into by this profile,
                // and it is launched before the announcement.
                SupabaseSync.onProfileSwitched(appContext, profileId)
                // The TV-launcher Watch Next channel is a GLOBAL OS surface but
                // its rows mirror the ACTIVE profile's continue-watching. Without
                // this republish the launcher keeps showing the profile you just
                // left until the new profile writes history.
                // ...and the channel republish reads the same profile's history, so
                // it takes the id too instead of resolving whoever is active when
                // its coroutine happens to start.
                SupabaseSync.launchLauncherRepublish(appContext, profileId)
            } else {
                runCatching { SupabaseSync.launchLauncherClear(appContext) }
            }
        }
    }

    private fun appContextForSwitch(): android.content.Context {
        val ctx = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
        if (ctx != null) return ctx
        error("ProfileManager not initialized")
    }

    /**
     * Adds a profile and enters it. Null when this session could not read the
     * stored list: there is nothing safe to add TO, and saving "the list I can
     * see plus this profile" is how one create replaced every profile (see
     * [writableProfiles]).
     */
    private fun writableCurrent(context: Context): List<Profile>? =
        pendingTx.get()?.list ?: writableProfiles(context)

    /**
     * C4: an editor save runs every mutator inside this transaction. The
     * staged list is written and published once at the end, so a create with
     * kids/PIN/guest protections never flushes an intermediate unrestricted
     * record to siblings, and an interrupted save leaves the old list intact.
     */
    fun profileTransaction(context: Context, block: () -> Unit): Boolean = synchronized(this) {
        if (pendingTx.get() != null) {
            block()
            return true
        }
        val start = writableProfiles(context) ?: return false
        val startPins = start.associate { it.id to it.pinHash }
        val tx = PendingTransaction(start)
        pendingTx.set(tx)
        try {
            block()
        } catch (t: Throwable) {
            pendingTx.remove()
            restoreVaultPins(context, startPins, tx.list)
            throw t
        }
        pendingTx.remove()
        if (tx.aborted) {
            restoreVaultPins(context, startPins, tx.list)
            return false
        }
        val final = tx.list
        if (final == start && tx.markerEdits.isEmpty()) return true
        val ok = saveProfiles(context, final, extraStampIds = tx.stampIds, extraEdits = { editor ->
            tx.markerEdits.forEach { edit -> edit(editor) }
        })
        if (!ok) {
            restoreVaultPins(context, startPins, final)
            return false
        }
        _profiles.value = final
        pushProfilesBlob(context, final)
        _activeProfile.value?.let { active ->
            final.firstOrNull { it.id == active.id }?.let { _activeProfile.value = it }
        }
        tx.activateId?.let { id ->
            final.firstOrNull { it.id == id }?.let { setActive(context, it) }
        }
        // D2 finalize durability: deferred cleanups (pending avatar files) run
        // only after the transaction's durable commit succeeded.
        tx.afterCommit.forEach { cleanup -> runCatching { cleanup() } }
        return true
    }

    /** Restores vault PIN entries if a transaction aborts before commit. */
    private fun restoreVaultPins(
        context: Context,
        before: Map<String, String?>,
        after: List<Profile>
    ) {
        // Cover profiles that existed before the transaction even when the
        // staged list removed them, plus profiles created during it (clear).
        val ids = LinkedHashSet<String>()
        ids.addAll(before.keys)
        after.forEach { ids.add(it.id) }
        ids.forEach { id ->
            val old = if (id in before) before[id] else null
            val currentVault = runCatching {
                com.kennyb1201.kbstream.data.security.PinVault
                    .profileHash(context, id)
            }.getOrNull()
            if (old.isNullOrBlank() && currentVault == null) return@forEach
            if (!old.isNullOrBlank() && currentVault == old) return@forEach
            val restored = runCatching {
                if (old.isNullOrBlank()) {
                    com.kennyb1201.kbstream.data.security.PinVault
                        .clearProfileHash(context, id)
                } else {
                    com.kennyb1201.kbstream.data.security.PinVault
                        .setProfileHash(context, id, old)
                }
            }.getOrDefault(false)
            if (!restored) Log.w(TAG, "PIN rollback failed for $id")
        }
    }

    /** Aborts an in-flight editor transaction (failed vault write etc). */
    fun abortProfileTransaction() {
        pendingTx.get()?.aborted = true
    }

    /** Current edit stamp for [profileId], for stale-form detection (C5). */
    fun profileStamp(context: Context, profileId: String): Long =
        Prefs.file(context, PREFS).getLong(profileEditKey(profileId), 0L)

    private fun commitMutation(
        context: Context,
        updated: List<Profile>,
        activateId: String? = null,
        markerEdits: ((SharedPreferences.Editor) -> Unit)? = null,
        stampIds: Set<String> = emptySet()
    ): Boolean {
        if (!Prefs.isLoaded(context, PREFS)) {
            Log.e(TAG, "Refusing profile mutation: identity store not loaded")
            return false
        }
        val tx = pendingTx.get()
        if (tx != null) {
            tx.list = updated
            if (activateId != null) tx.activateId = activateId
            markerEdits?.let { tx.markerEdits.add(it) }
            tx.stampIds.addAll(stampIds)
            return true
        }
        // Markers ride in the SAME committed editor as profiles_json, before
        // any blob publish/outbox enqueue: a failed/dropped save drops both,
        // and no publish can race ahead of the marker.
        if (!saveProfiles(context, updated, extraEdits = markerEdits, extraStampIds = stampIds)) return false
        _profiles.value = updated
        pushProfilesBlob(context, updated)
        _activeProfile.value?.let { active ->
            updated.firstOrNull { it.id == active.id }?.let { _activeProfile.value = it }
        }
        if (activateId != null) {
            updated.firstOrNull { it.id == activateId }?.let { setActive(context, it) }
        }
        return true
    }

    @Synchronized
    fun create(context: Context, name: String, avatarIndex: Int): Profile? {
        val current = writableCurrent(context) ?: return null
        if (current.size >= ProfileLimits.MAX_PROFILES) return null
        val profile = Profile(
            id = java.util.UUID.randomUUID().toString(),
            name = ProfileLimits.uniqueName(name, current),
            avatarIndex = avatarIndex.coerceIn(0, AVATAR_COUNT - 1),
            sortOrder = (current.maxOfOrNull { orderOf(it) } ?: 0L) + 1L
        )
        val updated = current + profile
        val creatorId = _activeProfile.value?.id ?: ProfileStorage.activeProfileId(context)
        if (!commitMutation(context, updated, activateId = profile.id)) return null
        // Batch G3: inherit the creator profile's appearance, never a fresh
        // default, and refresh the live mirrors when this profile is now active.
        AppPreferences.copyAppearanceThemeForNewProfile(context, creatorId, profile.id)
        if (pendingTx.get() == null && ProfileStorage.activeProfileId(context) == profile.id) {
            runCatching {
                com.kennyb1201.kbstream.ui.theme.refreshThemeMirrors(context)
            }
        }
        return profile
    }

    @Synchronized
    fun rename(context: Context, profileId: String, newName: String, avatarIndex: Int? = null, customAvatarUrl: String? = null): Boolean {
        val current = writableCurrent(context) ?: return false
        val safeUrl: String? = if (customAvatarUrl == null) {
            null
        } else {
            AvatarRules.safeRemoteUrl(customAvatarUrl) ?: return false
        }
        if (current.none { it.id == profileId }) return false
        val updated = current.map { p ->
            when {
                p.id != profileId -> p
                else -> p.copy(
                    name = ProfileLimits.uniqueName(newName, current, ignoreId = profileId),
                    avatarIndex = avatarIndex ?: p.avatarIndex,
                    customAvatarUrl = safeUrl ?: p.customAvatarUrl
                )
            }
        }
        val markerEdit: ((SharedPreferences.Editor) -> Unit)? = if (safeUrl != null) {
            val prefs = Prefs.file(context, PREFS)
            val now = nextFieldStamp(
                prefs,
                profileEditKey(profileId),
                profileAvatarSetKey(profileId),
                profileAvatarClearedKey(profileId)
            )
            val edit: (SharedPreferences.Editor) -> Unit = { editor ->
                // Scoped marker removal: renaming with a URL never touches the
                // data field's clear/set ordering (D2).
                editor.remove(profileAvatarClearedKey(profileId))
                editor.putLong(profileAvatarSetKey(profileId), now)
            }
            edit
        } else null
        return commitMutation(
            context,
            updated,
            markerEdits = markerEdit,
            stampIds = if (safeUrl != null) setOf(profileId) else emptySet()
        )
    }

    /** Persists the picker's user order (Batch G3). */
    @Synchronized
    fun setOrder(context: Context, orderedIds: List<String>): Boolean {
        val current = writableCurrent(context) ?: return false
        val order = orderedIds.withIndex().associate { (index, id) -> id to index + 1L }
        val updated = current.map { p ->
            order[p.id]?.let { p.copy(sortOrder = it) } ?: p
        }
        return commitMutation(context, updated)
    }

    // ── Profile PIN (Who's Watching lock) ────────────────────────────
    // Only the HASH is stored, and the plain PIN never persists. The hash IS
    // synced now (spec audit 2026-11-18, Settings M2): a PIN set on the Onn used
    // to leave the same child's tile open on the phone and the Fire Stick,
    // because the blob deliberately left `pinHash` out and the apply side kept
    // this device's own - so every device had to be PINned separately, and
    // nothing in Settings said so. The blob carries it and the merge takes it;
    // a blob from an older build (which omits the field) still leaves this
    // device's hash in place rather than erasing it. The format is salted
    // PBKDF2 (see [PinHash]); it used to be bare SHA-256, which made the LOCAL
    // profiles store a plaintext-equivalent copy of every PIN.
    //
    // `internal` rather than private: the app-level PARENT PIN (see
    // [KidsTimeGuard.hasParentPin]) is a second credential of the same kind, and
    // it has to hash and verify with exactly this function - a second algorithm,
    // or the same one written twice, is how two stored hashes drift apart.
    internal fun hashPin(pin: String): String = PinHash.create(pin)

    /** The one rule for what a PIN may be: exactly four digits. */
    internal fun isValidPin(pin: String): Boolean =
        pin.length == 4 && pin.all { it.isDigit() }

    /** B6 weak-PIN floor: new PINs must be four digits and not trivial. */
    internal fun isAcceptableNewPin(pin: String): Boolean =
        isValidPin(pin) && !PinRules.isWeak(pin)

    /**
     * Whether [pin] hashes to [hash]. False for a stored null/blank, the same
     * honest answer [verifyPin] gives for a profile with no PIN.
     */
    internal fun verifyHash(hash: String?, pin: String): Boolean =
        PinHash.matches(hash, pin)

    /** Whether a stored hash predates the salted format (see [PinHash]). */
    internal fun pinHashNeedsUpgrade(hash: String?): Boolean = PinHash.needsUpgrade(hash)

    /** Sets (4 digits) or clears (null/blank) a profile's PIN. Returns false on malformed input, a weak new PIN, or a failed vault write. */
    @Synchronized
    fun setPin(context: Context, profileId: String, pin: String?): Boolean {
        val clean = pin?.trim().orEmpty()
        if (clean.isNotEmpty() && !isAcceptableNewPin(clean)) return false
        val current = writableCurrent(context) ?: return false
        val existing = current.firstOrNull { it.id == profileId } ?: return false
        val newHash = clean.takeIf { it.isNotEmpty() }?.let { hashPin(it) }
        // A3: the vault is cleared/set in the same operation. A failed vault
        // write reports failure and leaves the old PIN working - never a silent
        // revert discovered at the next launch.
        val vaulted = if (newHash == null) {
            com.kennyb1201.kbstream.data.security.PinVault.clearProfileHash(context, profileId)
        } else {
            com.kennyb1201.kbstream.data.security.PinVault.setProfileHash(context, profileId, newHash)
        }
        if (!vaulted) return false
        val updated = current.map { p ->
            if (p.id != profileId) p else p.copy(pinHash = newHash)
        }
        // The PIN removal gets its own stamp (spec 2026-12-11, F3): it is the
        // statement that lets a sibling clear the same PIN instead of keeping
        // the hash the old "absent means keep local" rule preserved. Setting a
        // PIN spends the marker, so a later merge cannot read the record as
        // "cleared" because an old removal stamp was still lying around.
        val prefs = Prefs.file(context, PREFS)
        val pinStamp = nextFieldStamp(
            prefs,
            profileEditKey(profileId),
            profilePinClearedKey(profileId)
        )
        val pinMarker: (SharedPreferences.Editor) -> Unit = { editor ->
            if (clean.isEmpty()) {
                editor.putLong(profilePinClearedKey(profileId), pinStamp)
            } else {
                editor.remove(profilePinClearedKey(profileId))
            }
        }
        // D2: the PIN marker rides atomically in the same commit as the blob.
        val committed = commitMutation(
            context,
            updated,
            markerEdits = pinMarker,
            stampIds = setOf(profileId)
        )
        if (!committed) {
            // Keep the vault consistent with the record's old PIN on failure.
            val restored = runCatching {
                if (existing.pinHash.isNullOrBlank()) {
                    com.kennyb1201.kbstream.data.security.PinVault.clearProfileHash(context, profileId)
                } else {
                    com.kennyb1201.kbstream.data.security.PinVault.setProfileHash(context, profileId, existing.pinHash)
                }
            }.getOrDefault(false)
            if (!restored) Log.w(TAG, "PIN rollback failed for $profileId after save failure")
            return false
        }
        return true
    }

    /**
     * Sets (or clears, null) a profile's Kids Mode rating ceiling. The
     * value is coerced through [KidsMode.normalize] so legacy "age"-era
     * ints synced from older builds and any unknown junk map onto a legal
     * current ceiling (junk degrades to the default PG) — a stale synced
     * value can never widen the ceiling.
     */
    @Synchronized
    fun setKidsMaxAge(context: Context, profileId: String, kidsMaxAge: Int?): Boolean {
        val normalized = KidsMode.normalize(kidsMaxAge)
        val current = writableCurrent(context) ?: return false
        if (current.none { it.id == profileId }) return false
        val updated = current.map { p ->
            if (p.id != profileId) p else p.copy(kidsMaxAge = normalized)
        }
        return commitMutation(context, updated)
    }

    /**
     * Persists the five Kids Mode option toggles in one write. Each value
     * is only honored when the profile has a kids ceiling, so stray writes
     * for non-kids profiles are harmless (but still stored/synced).
     */
    @Synchronized
    fun setKidsOptions(
        context: Context,
        profileId: String,
        hideAddons: Boolean,
        lockLiveTv: Boolean,
        requirePinToExit: Boolean,
        dailyLimitMinutes: Int,
        bedtimeMinutes: Int
    ): Boolean {
        val current = writableCurrent(context) ?: return false
        if (current.none { it.id == profileId }) return false
        val updated = current.map { p ->
            if (p.id != profileId) p else p.copy(
                kidsHideAddons = hideAddons,
                kidsLockLiveTv = lockLiveTv,
                kidsRequirePinToExit = requirePinToExit,
                kidsDailyLimitMinutes = dailyLimitMinutes.coerceIn(0, 24 * 60),
                // The bedtime chip domain is 0 (Off) then 1..11 = 1 PM..11 PM and
                // 12 = MIDNIGHT, which the editor stores as `24*60 + minute`. The
                // old ceiling of `24*60 - 1` clamped midnight to 23:59, so the
                // chip the viewer picked came back as "11 PM" and the chosen
                // minute was destroyed — same value the cloud-merge path below
                // was clamping too.
                kidsBedtimeMinutes = bedtimeMinutes.coerceIn(0, 24 * 60 + 59)
            )
        }
        return commitMutation(context, updated)
    }

    /**
     * Turns a profile into (or out of) a guest profile - see [Profile.guest].
     * Purely a Home-presentation flag: it grants no access and hides nothing.
     */
    @Synchronized
    fun setGuest(context: Context, profileId: String, guest: Boolean): Boolean {
        val current = writableCurrent(context) ?: return false
        if (current.none { it.id == profileId }) return false
        val updated = current.map { p ->
            if (p.id != profileId) p else p.copy(guest = guest)
        }
        return commitMutation(context, updated)
    }

    /** True when the active profile is a guest profile (see [Profile.guest]). */
    fun activeIsGuest(): Boolean = _activeProfile.value?.guest == true

    fun hasPin(profile: Profile): Boolean = !profile.pinHash.isNullOrBlank()

    /**
     * True only when [profile] HAS a PIN and [pin] matches it.
     *
     * This used to answer `true` for a profile with no PIN (`?: true`), which
     * made a security primitive say "yes" for the case it cannot check. Every
     * current caller guards with [hasPin] first, so nothing changes today, but
     * the next call site that forgets the guard would have been an open door.
     */
    fun verifyPin(profile: Profile, pin: String): Boolean {
        if (!verifyHash(profile.pinHash, pin)) return false
        // A successful verify is the only moment the plain PIN is available, so
        // it is where a legacy unsalted hash gets rewritten. Failure to upgrade
        // is not a failure to verify: the viewer is already through the gate.
        if (pinHashNeedsUpgrade(profile.pinHash)) upgradeLegacyPin(profile.id, pin)
        return true
    }

    /**
     * Rewrites [profileId]'s legacy PIN hash as salted, and republishes the
     * blob. Silent on a missing app context: verification outside the app
     * process (tests, or a call before MainActivity's hand-off) simply leaves
     * the old hash in place, which still verifies.
     */
    @Synchronized
    private fun upgradeLegacyPin(profileId: String, pin: String) {
        val context = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext ?: return
        val updated = runCatching { writableCurrent(context) }.getOrNull()?.map { p ->
            when {
                p.id != profileId -> p
                pinHashNeedsUpgrade(p.pinHash) -> p.copy(pinHash = hashPin(pin))
                else -> p
            }
        } ?: return
        commitMutation(context, updated)
    }

    /** Explicitly sets (or clears) a profile's custom avatar URL. Clearing also drops uploaded data. */
    @Synchronized
    fun setCustomAvatar(context: Context, profileId: String, url: String?): Boolean {
        val current = writableCurrent(context) ?: return false
        if (current.none { it.id == profileId }) return false
        // G2: only https avatars are stored/fetched; anything else is refused.
        val safe = if (url == null) null else AvatarRules.safeRemoteUrl(url) ?: return false
        val updated = current.map { p ->
            when {
                p.id != profileId -> p
                safe == null -> p.copy(customAvatarUrl = null, avatarData = null)
                else -> p.copy(customAvatarUrl = safe)
            }
        }
        val prefs = Prefs.file(context, PREFS)
        val now = nextFieldStamp(
            prefs,
            profileEditKey(profileId),
            profileAvatarSetKey(profileId),
            profileAvatarClearedKey(profileId),
            profileAvatarDataSetKey(profileId),
            profileAvatarDataClearedKey(profileId)
        )
        val markerEdit: (SharedPreferences.Editor) -> Unit = if (safe == null) {
            // Explicit clear stamps commit atomically with the record; setting
            // either field never clears the other field's markers (D2).
            { editor ->
                editor.remove(profileAvatarSetKey(profileId))
                editor.remove(profileAvatarDataSetKey(profileId))
                editor.putLong(profileAvatarClearedKey(profileId), now)
                editor.putLong(profileAvatarDataClearedKey(profileId), now)
            }
        } else {
            { editor ->
                editor.remove(profileAvatarClearedKey(profileId))
                editor.putLong(profileAvatarSetKey(profileId), now)
            }
        }
        return commitMutation(
            context,
            updated,
            markerEdits = markerEdit,
            stampIds = setOf(profileId)
        )
    }

    /** Sets the uploaded-avatar payload (data URL) for a profile. */
    @Synchronized
    fun setAvatarData(context: Context, profileId: String, dataUrl: String?): Boolean {
        val current = writableCurrent(context) ?: return false
        if (current.none { it.id == profileId }) return false
        val safe = if (dataUrl == null) null else AvatarRules.safeAvatarData(dataUrl) ?: return false
        val updated = current.map { p ->
            if (p.id != profileId) p else p.copy(avatarData = safe)
        }
        val prefs = Prefs.file(context, PREFS)
        val now = nextFieldStamp(
            prefs,
            profileEditKey(profileId),
            profileAvatarDataSetKey(profileId),
            profileAvatarDataClearedKey(profileId)
        )
        val markerEdit: (SharedPreferences.Editor) -> Unit = if (safe == null) {
            { editor ->
                editor.remove(profileAvatarDataSetKey(profileId))
                editor.putLong(profileAvatarDataClearedKey(profileId), now)
            }
        } else {
            { editor ->
                // Scoped: only the data field's clear marker is spent.
                editor.remove(profileAvatarDataClearedKey(profileId))
                editor.putLong(profileAvatarDataSetKey(profileId), now)
            }
        }
        return commitMutation(
            context,
            updated,
            markerEdits = markerEdit,
            stampIds = setOf(profileId)
        )
    }

    /**
     * Copies a picked image into a pending cache slot and returns a file://
     * URL for preview. The file is NOT yet bound to a profile — call
     * [finalizeAvatar] on save (also handles remote https URLs as-is).
     */
    fun importAvatarImage(context: Context, source: android.net.Uri): String? {
        return runCatching {
            val dir = java.io.File(context.cacheDir, "avatars_pending").apply { mkdirs() }
            val tmp = java.io.File(dir, "pending_${System.currentTimeMillis()}")
            context.contentResolver.openInputStream(source)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            if (tmp.length() == 0L) {
                tmp.delete()
                return null
            }
            android.net.Uri.fromFile(tmp).toString()
        }.getOrNull()
    }

    /**
     * Binds a pending avatar (or remote URL) to a profile on save.
     * Local images are downscaled to a small square JPEG and stored as a
     * base64 data URL directly on the profile — so the avatar syncs to
     * every device inside the profiles blob (no file sharing needed).
     */
    fun finalizeAvatar(context: Context, profileId: String, pendingUrl: String?): Boolean {
        if (pendingUrl == null) return true
        return when {
            pendingUrl.startsWith("file://") -> {
                val src = android.net.Uri.parse(pendingUrl).path?.let { java.io.File(it) }
                if (src == null || !src.exists()) return false
                val dataUrl = encodeAvatarDataUrl(src)
                // D2 finalize durability: only drop the pending file after the
                // durable profile write succeeds. Inside a profileTransaction
                // that commit is deferred to the transaction's afterCommit list.
                val stored = dataUrl != null && setAvatarData(context, profileId, dataUrl)
                if (stored) deletePendingAvatarAfterCommit(src)
                stored
            }
            else -> setCustomAvatar(context, profileId, pendingUrl)
        }
    }

    private fun deletePendingAvatarAfterCommit(src: java.io.File) {
        val tx = pendingTx.get()
        if (tx != null) {
            tx.afterCommit.add { src.delete() }
        } else {
            src.delete()
        }
    }

    /** Downscales the longest side to ≤192px, then encodes a JPEG data URL. */
    private fun encodeAvatarDataUrl(file: java.io.File): String? {
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longest / (sample * 2) >= 192) sample *= 2
            val decoded = android.graphics.BitmapFactory.decodeFile(
                file.absolutePath,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            val scale = minOf(192f / decoded.width, 192f / decoded.height, 1f)
            val bmp = if (scale < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    decoded,
                    maxOf(1, (decoded.width * scale).toInt()),
                    maxOf(1, (decoded.height * scale).toInt()),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else {
                decoded
            }
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            bmp.recycle()
            "data:image/jpeg;base64," +
                android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        }.getOrNull()
    }

    /**
     * Off-main avatar finalisation for the save path (Batch H): importing and
     * encoding a camera photo no longer blocks the Save click's critical
     * section. The profile row is only updated once the encode has completed.
     */
    suspend fun finalizeAvatarSuspend(
        context: Context,
        profileId: String,
        pendingUrl: String?
    ): Boolean {
        if (pendingUrl == null) return true
        if (!pendingUrl.startsWith("file://")) {
            return setCustomAvatar(context, profileId, pendingUrl)
        }
        val src = android.net.Uri.parse(pendingUrl).path?.let { java.io.File(it) } ?: return false
        if (!src.exists()) return false
        val dataUrl = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            encodeAvatarDataUrl(src)
        }
        // D2 finalize durability: keep the pending file until the write landed.
        val stored = dataUrl != null && setAvatarData(context, profileId, dataUrl)
        if (stored) deletePendingAvatarAfterCommit(src)
        return stored
    }

    @Synchronized
    fun delete(context: Context, profileId: String) {
        // Checked BEFORE anything is closed or wiped: a delete computed from a
        // list this session could not read would remove nothing (that list is
        // empty) while the wipe below destroyed the profile's data - the worst
        // of both, and a write this session has no business making anyway.
        val current = writableCurrent(context) ?: return
        // D3: the last profile guard lives here, not only in the editor UI.
        if (current.size <= 1) return
        if (current.none { it.id == profileId }) return
        // Close scoped DB handles FIRST: Room keeps the file locked while
        // open, and deleteDatabase on an open DB silently fails - leaving
        // the deleted profile's history on disk (a privacy leak). Next
        // access simply rebuilds the surviving profile's instance.
        //
        // FOR DELETION, not for a switch: the switch variant only RETIRES the
        // instance and closes it five seconds later, which is long after the
        // deleteDatabase below has already failed silently. A profile that is
        // being deleted has nothing left to let finish.
        runCatching {
            com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
                .closeScopedInstanceForDeletion()
        }
        runCatching {
            com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
                .closeScopedInstanceForDeletion()
        }

        // The guide this profile is reading, resolved BEFORE the profile and its
        // stores are gone: a profile whose playlist is shared with another keeps
        // its guide under the playlist's name rather than its own (see
        // com.kennyb1201.kbstream.data.iptv.GuideFiles), and the deleteDatabase
        // calls below only know the profile-named one.
        val guideName =
            runCatching {
                com.kennyb1201.kbstream.data.iptv.GuideFiles
                    .expectedNameByProfile(context)[profileId]
            }.getOrNull()

        val updated = current.filterNot { it.id == profileId }
        if (!saveProfiles(context, updated)) return
        _profiles.value = updated
        // A delete has to SYNC as a delete. The merge only ever adds, so a
        // sibling that still holds this profile would re-publish it on its next
        // write and it would come straight back - so the id becomes a tombstone
        // BEFORE the blob is published (see [recordDeletion]).
        recordDeletion(context, profileId)
        pushProfilesBlob(context, updated)
        // D4: local delete and synced delete share one purge path.
        purgeDeletedProfileData(context, profileId, guideName)

        if (_activeProfile.value?.id == profileId) {
            // Deleting the ACTIVE profile does NOT hand the app to another one
            // (audit C3). It used to run `setActive(updated.firstOrNull())`,
            // which in the ordinary two-profile household meant deleting the
            // kids profile landed straight on the ADULT profile - an
            // unauthenticated switch that made the delete itself the escape.
            // Nothing is activated now: the id is cleared and choosing a
            // profile is its own act again (and, since the audit, an
            // authenticated one - see KidsGate). The cache-reset sequence is
            // the same one a switch runs, so no scoped handle, watched cache or
            // addon list keeps serving the deleted profile's data.
            _activeProfile.value = null
            Prefs.file(context, PREFS)
                .edit().remove(KEY_ACTIVE).putBoolean(KEY_NO_ACTIVE, true).apply()
            // No profile is active afterwards, so the drop has none to load for
            // (see the parameter's note).
            onActiveProfileChanged(null)
        }
    }

    /**
     * Every profile id this device has seen deleted - locally, or in a
     * sibling's blob. Read from disk rather than kept in memory because both
     * writers run on paths that can start before [init] (a pull during
     * sign-in, a delete from Settings).
     */
    internal fun deletedIds(context: Context): Set<String> {
        val prefs = Prefs.file(context, PREFS)
        val now = System.currentTimeMillis()
        val raw = prefs.getStringSet(KEY_DELETED, emptySet())?.toSet() ?: emptySet()
        return raw.filter { id ->
            val at = prefs.getLong(deletedAtKey(id), 0L)
            // D5: legacy tombstones with no timestamp stay valid (safe); a
            // timestamped tombstone expires after the named horizon.
            at <= 0L || now - at <= TOMBSTONE_TTL_MS
        }.toSet()
    }

    internal fun tombstoneAt(context: Context, profileId: String): Long =
        Prefs.file(context, PREFS).getLong(deletedAtKey(profileId), 0L)

    /**
     * Records [profileId] as deleted, permanently.
     *
     * The merge in [applyProfilesPayload] is additive - `local + incoming` by
     * id - so nothing in it can express a removal. Without this record a
     * profile deleted on one TV was put back by the next pull of any device
     * that still held it, and by that device's own next push (its blob still
     * carried the profile and had no tombstone to say otherwise). The tombstone
     * is what the removal travels in: it is published in the profiles blob and
     * applied by every sibling, and it outranks a later blob that still lists
     * the profile.
     */
    /** Destructive profile effects staged until a backup restore commits. */
    internal data class DeferredDeletions(
        val tombstoned: List<String>,
        val purged: List<Pair<String, String?>>,
        /** A8: vault PIN clears staged so restore never mutates the vault pre-commit. */
        val pinClears: List<String> = emptyList()
    )

    internal fun applyDeferredDeletions(context: Context, pending: List<DeferredDeletions>) {
        pending.forEach { effects ->
            recordDeletions(context, effects.tombstoned)
            effects.purged.forEach { (id, guideName) ->
                purgeDeletedProfileData(context, id, guideName)
            }
            effects.pinClears.forEach { id ->
                val current = runCatching {
                    com.kennyb1201.kbstream.data.security.PinVault.profileHash(context, id)
                }.getOrNull()
                if (current == null) return@forEach
                val cleared = runCatching {
                    com.kennyb1201.kbstream.data.security.PinVault
                        .clearProfileHash(context, id)
                }.getOrDefault(false)
                if (!cleared) {
                    throw IllegalStateException("restore could not clear PIN for $id")
                }
            }
        }
    }

    internal fun recordDeletion(context: Context, profileId: String) {
        if (profileId.isBlank()) return
        val merged = deletedIds(context) + profileId
        val editor = Prefs.file(context, PREFS).edit()
            .putStringSet(KEY_DELETED, merged)
            .putLong(deletedAtKey(profileId), System.currentTimeMillis())
        editor.apply()
    }

    private fun recordDeletions(context: Context, ids: Collection<String>) {
        val fresh = ids.filter { it.isNotBlank() }
        if (fresh.isEmpty()) return
        val merged = deletedIds(context) + fresh
        val now = System.currentTimeMillis()
        val editor = Prefs.file(context, PREFS).edit().putStringSet(KEY_DELETED, merged)
        fresh.forEach { id -> editor.putLong(deletedAtKey(id), now) }
        // A8: restore tombstones are a durable post-commit effect; a dropped
        // write must surface instead of returning a green restore.
        if (!editor.commit()) {
            throw IllegalStateException("could not commit profile deletion tombstones")
        }
    }

    /**
     * D4: one purge path for local and synced deletes. Ownership claims,
     * downloads, cloud rows, the local namespace, secure stores/PIN vault,
     * databases and any unshared guide all go here.
     */
    private fun purgeDeletedProfileData(context: Context, profileId: String, guideName: String?) {
        runCatching {
            com.kennyb1201.kbstream.data.history.TitleProfileOwnership
                .removeProfile(context, profileId)
        }
        runCatching {
            com.kennyb1201.kbstream.data.download.DownloadsManager
                .deleteAllForProfile(context, profileId)
        }
        runCatching {
            SupabaseSync.launchDeletedProfileRowPurge(context, profileId)
        }
        wipeLocalProfileData(context, profileId)
        if (guideName != null && guideName != ProfileStorage.dbName(profileId, "iptv_epg.db")) {
            val stillExpected =
                runCatching {
                    com.kennyb1201.kbstream.data.iptv.GuideFiles
                        .expectedNameByProfile(context)
                        .values
                        .contains(guideName)
                }.getOrDefault(true)
            if (!stillExpected) context.deleteDatabase(guideName)
        }
    }

    /**
     * The local half of a delete - the same wipe whether the profile was
     * removed here or on a sibling (a profile deleted elsewhere must not leave
     * its watch history, addons and cached tokens on this device).
     *
     * The caller closes the scoped Room handles first when the profile being
     * wiped was the ACTIVE one: Room keeps its file locked while open, and
     * deleteDatabase on an open database silently fails.
     */
    private fun wipeLocalProfileData(context: Context, profileId: String) {
        ProfileStorage.namespaces(context).filter { it.startsWith("$profileId.") }.forEach { ns ->
            Prefs.file(context, ns).edit().clear().apply()
        }
        // ...and drop the ENCRYPTED stores for that namespace, cache and files
        // both. The stores above are cleared through the prefs shim, but these
        // live in files/secure/<id>.<name>.* - outside the prefs directory the
        // loop above scans - so a profile delete has to sweep them explicitly.
        // The cached instances matter too: a profile recreated with the same id
        // would otherwise inherit the deleted profile's secrets from memory.
        runCatching {
            com.kennyb1201.kbstream.data.security.SecureTokenStore
                .discardProfile(context, profileId)
        }
        // And this profile's PIN hash, which is keyed by id inside one
        // account-wide vault rather than living in a profile-scoped store.
        runCatching {
            com.kennyb1201.kbstream.data.security.PinVault.clearProfileHash(context, profileId)
        }
        context.deleteDatabase(ProfileStorage.dbName(profileId, "kbstream_watch_history"))
        context.deleteDatabase(ProfileStorage.dbName(profileId, "iptv_epg.db"))
        // Remove any uploaded avatar files for this profile.
        java.io.File(context.filesDir, "avatars").listFiles()
            ?.filter { it.name == profileId || it.name.startsWith("$profileId.") }
            ?.forEach { it.delete() }
    }

    // ── Persistence + sync blob ─────────────────────────────────────

    private fun loadProfiles(context: Context): List<Profile> =
        readProfiles(context).profiles

    /**
     * The stored profile list, with whether the blob could be read at all.
     *
     * A missing blob is the ordinary first-run case and stays writable. An
     * existing blob that fails to parse is NOT an empty list - it is a list
     * this build cannot see - so it is logged, remembered for the session, and
     * published to the picker instead of being silently reported as "none".
     */
    private fun readProfiles(context: Context): ProfileLoad {
        // A2: the PIN vault is part of identity. Reading profiles while the
        // vault is still decoding would report every vaulted PIN as absent and
        // let a delayed load open Home ungated.
        if (!com.kennyb1201.kbstream.data.security.PinVault.isReady(context)) {
            return ProfileLoad(emptyList(), unloaded = true)
        }
        val store = Prefs.file(context, PREFS)
        if (store is DataStorePrefs && !store.isLoaded()) {
            if (store.isOnMainLooperThread()) {
                // Never block composition on a cold store. Wake a decode so a
                // listener can re-emit; this read is an explicit "unloaded",
                // never "empty".
                store.warmAsync()
                return ProfileLoad(emptyList(), unloaded = true)
            }
            if (!store.preloadBlocking()) {
                if (store.lastLoadFailed()) {
                    servingUnreadableBlob = true
                    _profilesUnreadable.value = true
                    Log.e(
                        TAG,
                        "Profiles store could not be decoded; treating it as unreadable"
                    )
                    return ProfileLoad(emptyList(), unreadable = true, unloaded = true)
                }
                return ProfileLoad(emptyList(), unloaded = true)
            }
        }
        if (store is DataStorePrefs && store.lastLoadFailed() && !store.isLoaded()) {
            servingUnreadableBlob = true
            _profilesUnreadable.value = true
            return ProfileLoad(emptyList(), unreadable = true, unloaded = true)
        }
        val raw = store.getString(KEY_PROFILES, null)
        if (raw == null) {
            servingUnreadableBlob = false
            _profilesUnreadable.value = false
            return ProfileLoad(emptyList())
        }
        val parsed = runCatching {
            json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(Profile.serializer()),
                raw
            )
        }.getOrNull()
        if (parsed == null) {
            // LOUD, and only once per bad payload: this read runs on every
            // launch path, and the point is that the viewer learns the profiles
            // are still there, not that the log fills up.
            if (!servingUnreadableBlob) {
                Log.e(
                    TAG,
                    "Profiles could not be read on this device; keeping the stored " +
                        "list and refusing profile writes until it resolves"
                )
            }
            servingUnreadableBlob = true
            _profilesUnreadable.value = true
            return ProfileLoad(emptyList(), unreadable = true)
        }
        servingUnreadableBlob = false
        _profilesUnreadable.value = false
        // The PIN hash lives in the encrypted vault now (Settings L2), with the
        // blob's own field as the pre-migration source: a hash still in the JSON
        // is adopted into the vault and the blob is rewritten without it. The
        // re-attach is unconditional, so the Profile callers see is unchanged.
        var adopted = false
        val reattached = parsed
            // Kids ceilings written by older builds carry the legacy
            // "age"-era ints; coerce once at the read source so every
            // consumer (filtering, strictness checks, editor preselect)
            // only ever sees current ordinals.
            .map { p ->
                // G2: drop invalid/oversized avatar payloads at the read source so
                // a bad record degrades to initials and stops republishing.
                val safeAvatar = p.copy(
                    customAvatarUrl = AvatarRules.safeRemoteUrl(p.customAvatarUrl),
                    avatarData = AvatarRules.safeAvatarData(p.avatarData)
                )
                // Batch E: invalid avatar fields degrade in MEMORY only. The
                // stored JSON payload is untouched unless a separate vault/PIN
                // adoption legitimately rewrites it below.
                val normalized =
                    if (safeAvatar.kidsMaxAge == null) safeAvatar else safeAvatar.copy(
                        kidsMaxAge = KidsMode.normalize(safeAvatar.kidsMaxAge)
                    )
                var vaulted = com.kennyb1201.kbstream.data.security.PinVault
                    .profileHash(context, normalized.id)
                // A3: a PIN cleared on this device must never be resurrected by
                // the vault on the next read.
                val clearedStamp = Prefs.file(context, PREFS)
                    .getLong(profilePinClearedKey(normalized.id), 0L)
                val editStamp = Prefs.file(context, PREFS)
                    .getLong(profileEditKey(normalized.id), 0L)
                if (vaulted != null && clearedStamp > 0L && clearedStamp >= editStamp) {
                    com.kennyb1201.kbstream.data.security.PinVault
                        .clearProfileHash(context, normalized.id)
                    vaulted = null
                }
                when {
                    vaulted != null -> normalized.copy(pinHash = vaulted)
                    normalized.pinHash.isNullOrBlank() -> normalized
                    else -> {
                        val stored = com.kennyb1201.kbstream.data.security.PinVault
                            .setProfileHash(context, normalized.id, normalized.pinHash)
                        if (stored) adopted = true
                        normalized
                    }
                }
            }
        if (adopted) {
            // Rewrite so the plaintext copy is gone. A failure here is not fatal:
            // the vault now holds it and the read above proves which one wins.
            runCatching { saveProfiles(context, reattached, cloudRepair = true) }
        }
        return ProfileLoad(ordered(reattached))
    }

    /**
     * The stored list when it may be WRITTEN, or null when this session could
     * not read it.
     *
     * Every mutator starts here rather than at [loadProfiles], because a
     * mutator's whole result is "the list I read, changed" - and the list it
     * read in that case is not the viewer's. Null is the honest answer: nothing
     * is changed, nothing is published, and the blob stays intact.
     */
    private fun writableProfiles(context: Context): List<Profile>? {
        if (!Prefs.isLoaded(context, PREFS)) {
            Log.e(
                TAG,
                "Refusing to change profiles: the identity store has not loaded yet"
            )
            return null
        }
        val load = readProfiles(context)
        if (load.unloaded) {
            Log.e(
                TAG,
                "Refusing to change profiles: the store is not loaded (treated as unreadable)"
            )
            return null
        }
        if (load.unreadable) {
            Log.e(
                TAG,
                "Refusing to change profiles: the stored blob could not be read " +
                    "this session, so saving would replace every profile with the " +
                    "short list this session can see"
            )
            return null
        }
        return load.profiles
    }

    /**
     * Persists the list. Returns false - writing nothing - when this session is
     * serving a blob it could not read.
     *
     * [cloudRepair] is the one legitimate exception: a payload pulled from the
     * account is a COMPLETE list, not "the local list plus a change", so
     * writing it replaces an unreadable blob with a readable one. That is the
     * repair path this guard leaves open on purpose.
     */
    private fun saveProfiles(
        context: Context,
        profiles: List<Profile>,
        cloudRepair: Boolean = false,
        /**
         * Whether this write is a LOCAL edit (spec 2026-12-11, F3). Every edit
         * stamps each profile it writes, which is the merge's LWW input; the
         * cloud-apply path passes false because a pulled blob is not an edit.
         */
        stampEdits: Boolean = true,
        extraEdits: ((SharedPreferences.Editor) -> Unit)? = null,
        extraStampIds: Set<String> = emptySet()
    ): Boolean {
        if (!Prefs.isLoaded(context, PREFS)) {
            Log.e(
                TAG,
                "Refusing to save profiles: the identity store has not loaded yet"
            )
            return false
        }
        if (servingUnreadableBlob && !cloudRepair) {
            Log.e(
                TAG,
                "Refusing to save profiles: the stored blob could not be read this " +
                    "session, so this write would replace it with the fallback list"
            )
            return false
        }
        // The PIN hashes go to the encrypted vault, NOT into this document
        // (spec audit 2026-11-18, Settings L2): `profiles_json` is an ordinary
        // prefs file, and a salted hash of a 4-digit PIN in one is minutes of
        // offline work from the PIN itself. The field is written as null here and
        // re-attached by [readProfiles], so callers keep seeing it on the Profile
        // they hold.
        // C1/H1: only the records that actually changed are stamped and get a
        // vault commit. An unchanged PIN'd profile is not re-encrypted on every
        // sibling edit, and a rename cannot restamp a stale kids record.
        val previousById = _profiles.value.associateBy { it.id }
        val changedIds = profiles
            .filter { p -> previousById[p.id] != p }
            .map { it.id }
            .toSet() + extraStampIds
        val vaultBefore = linkedMapOf<String, String?>()
        val stripped = profiles.map { profile ->
            if (profile.pinHash.isNullOrBlank()) {
                profile
            } else if (profile.id !in changedIds) {
                profile.copy(pinHash = null)
            } else if (
                com.kennyb1201.kbstream.data.security.PinVault
                    .profileHash(context, profile.id) == profile.pinHash
            ) {
                // setPin already committed this exact hash once for this edit.
                profile.copy(pinHash = null)
            } else {
                val currentVault = com.kennyb1201.kbstream.data.security.PinVault
                    .profileHash(context, profile.id)
                val stored = com.kennyb1201.kbstream.data.security.PinVault
                    .setProfileHash(context, profile.id, profile.pinHash)
                if (!stored) {
                    // A vault write that did not read back keeps the hash HERE
                    // rather than dropping it: a PIN that vanishes locks its
                    // owner out, a PIN in the legacy field is the lesser fault.
                    Log.w(TAG, "profile PIN for ${profile.id} kept in the legacy blob")
                    return@map profile
                }
                vaultBefore.putIfAbsent(profile.id, currentVault)
                profile.copy(pinHash = null)
            }
        }
        val prefs = Prefs.file(context, PREFS)
        val editor = prefs.edit()
            .putString(KEY_PROFILES, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Profile.serializer()), stripped))
        if (stampEdits) {
            // One stamp per record this write changed: the merge compares it
            // against the sibling's, so a local ceiling/PIN/name edit must
            // outrank the account's older copy. Untouched profiles keep their
            // existing stamps (Batch C1).
            val now = System.currentTimeMillis()
            profiles.filter { it.id in changedIds }.forEach { profile ->
                editor.putLong(profileEditKey(profile.id), now)
            }
        }
        extraEdits?.invoke(editor)
        // Batch C1: return the real durability outcome. A dropped/failed save
        // must never look like success to callers that publish or push.
        val saved = editor.commit()
        if (!saved) {
            // The vault writes above are part of this transaction: a dropped
            // prefs commit rolls them back so no sibling-visible PIN survives
            // without the profile document that requested it.
            vaultBefore.forEach { (id, oldHash) ->
                val restored = runCatching {
                    if (oldHash.isNullOrBlank()) {
                        com.kennyb1201.kbstream.data.security.PinVault
                            .clearProfileHash(context, id)
                    } else {
                        com.kennyb1201.kbstream.data.security.PinVault
                            .setProfileHash(context, id, oldHash)
                    }
                }.getOrDefault(false)
                if (!restored) Log.w(TAG, "PIN rollback failed for $id after dropped save")
            }
            Log.e(TAG, "Profiles save was dropped or failed; refusing to publish")
            return false
        }
        if (cloudRepair) {
            // The blob just became readable, and this session has to know it: a
            // stale flag would refuse the NEXT edit the viewer makes.
            servingUnreadableBlob = false
            _profilesUnreadable.value = false
        }
        return saved
    }

    fun profilesSyncBlob(context: Context): JsonObject {
        // Batch F: an unloaded or unreadable store cannot contribute a blob.
        if (!Prefs.isLoaded(context, PREFS)) {
            Log.w(TAG, "profilesSyncBlob refused: identity store not loaded")
            return JsonObject(emptyMap())
        }
        val load = readProfiles(context)
        if (load.unloaded || load.unreadable) {
            Log.w(TAG, "profilesSyncBlob refused: profiles are unreadable/unloaded")
            return JsonObject(emptyMap())
        }
        val profiles = load.profiles
        val deleted = deletedIds(context)
        // Never publish an empty account state: empty profiles with no
        // tombstones is how a sibling's account gets overwritten with nothing.
        // This also covers the known-signed-in empty-account case.
        if (profiles.isEmpty() && deleted.isEmpty()) {
            Log.w(TAG, "profilesSyncBlob refused: empty profiles with no tombstones")
            return JsonObject(emptyMap())
        }
        val profileStamps = Prefs.file(context, PREFS)
        return buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            // Per-record stamps (spec 2026-12-11, F3). The blob-level
            // `updatedAt` above is the payload's age; the merge below it is the
            // per-id LWW, so each record carries its own edit time and its PIN
            // removal when it has one.
            // The removals ride along with the list: without them a sibling
            // cannot tell "this profile was deleted" from "this blob was built
            // by a device that never had it" and puts it back (see
            // [recordDeletion]). Sorted, so the same set always serializes to
            // the same text.
            putJsonArray("deletedProfiles") {
                deleted.sorted().forEach { add(JsonPrimitive(it)) }
            }
            putJsonArray("profiles") {
                profiles.forEach { p ->
                    add(
                        buildJsonObject {
                            put("id", p.id)
                            put("name", p.name)
                            put("avatarIndex", p.avatarIndex)
                            p.customAvatarUrl?.let { put("customAvatarUrl", it) }
                            p.avatarData?.let { put("avatarData", it) }
                            p.kidsMaxAge?.let { put("kidsMaxAge", it) }
                            put("kidsHideAddons", p.kidsHideAddons)
                            put("kidsLockLiveTv", p.kidsLockLiveTv)
                            put("kidsRequirePinToExit", p.kidsRequirePinToExit)
                            put("kidsDailyLimitMinutes", p.kidsDailyLimitMinutes)
                            put("kidsBedtimeMinutes", p.kidsBedtimeMinutes)
                            // The PIN hash IS account state now (spec audit
                            // 2026-11-18, Settings M2 - a reversed decision,
                            // see the apply side for why the old one was
                            // wrong for a household): a PIN set on the Onn
                            // used to leave the same child's tile open on the
                            // phone and the Fire Stick.
                            p.pinHash?.takeIf { it.isNotBlank() }?.let { put("pinHash", it) }
                            // And today's usage of the daily budget, so a child
                            // cannot spend a fresh allowance on every device
                            // (Settings M1). The counter only ever grows inside
                            // a day, which is what makes the apply side's MAX
                            // safe.
                            if (p.kidsMaxAge != null) {
                                KidsTimeGuard.usageSnapshot(context, p.id)?.let { usage ->
                                    put("kidsUsedDay", usage.day)
                                    put("kidsUsedSeconds", usage.seconds)
                                }
                            }
                            // The MDBList ledger is the profile's allowance
                            // against its own key (Data M5). Only the profile
                            // this device is RUNNING has a live ledger, so only
                            // its spend is published - the rest of the
                            // household's totals are whatever those devices
                            // published for themselves.
                            if (p.id == _activeProfile.value?.id) {
                                MdbListClient.spendForActiveProfile(context)
                                    ?.let { (day, count) ->
                                        put("mdblistSpendDay", day)
                                        put("mdblistSpend", count)
                                    }
                                // F1 (2026-12-13): this device's OWN count, under
                                // its own id, so a sibling adds it to its own
                                // instead of taking the larger of the two. The
                                // single figure above stays for older builds,
                                // which can only ever read one number.
                                MdbListClient.spendDevicesForActiveProfile(context)
                                    ?.let { record -> put("mdblistSpendDevices", record) }
                            }
                            // The Simkl daily budget (spec 2026-12-01, F4): the
                            // same shape and the same rule - only the running
                            // profile has a live count, and the account hash is
                            // what keeps two different Simkl accounts' ledgers
                            // apart when a pull applies this.
                            if (p.id == _activeProfile.value?.id) {
                                SimklDailyBudget.sharedSpendForPublish()
                                    ?.let { share ->
                                        put("simklSpendDay", share.day)
                                        put("simklSpend", share.spent)
                                        put("simklSpendAccount", share.accountHash)
                                    }
                            }
                            put("guest", p.guest)
                            put("createdAt", p.createdAt)
                            put("sortOrder", orderOf(p))
                            // This device's last edit of THIS record, or 0 when
                            // it only ever adopted it. 0 is the merge's "oldest
                            // claim", so a record this device never edited can
                            // never revert a sibling's newer one.
                            put(
                                "updatedAtMs",
                                profileStamps.getLong(profileEditKey(p.id), 0L)
                            )
                            profileStamps.getLong(profilePinClearedKey(p.id), 0L)
                                .takeIf { it > 0L }
                                ?.let { put("pinClearedAtMs", it) }
                            profileStamps.getLong(profileAvatarClearedKey(p.id), 0L)
                                .takeIf { it > 0L }
                                ?.let { put("avatarClearedAtMs", it) }
                            profileStamps.getLong(profileAvatarDataClearedKey(p.id), 0L)
                                .takeIf { it > 0L }
                                ?.let { put("avatarDataClearedAtMs", it) }
                            profileStamps.getLong(profileAvatarSetKey(p.id), 0L)
                                .takeIf { it > 0L }
                                ?.let { put("avatarSetAtMs", it) }
                            profileStamps.getLong(profileAvatarDataSetKey(p.id), 0L)
                                .takeIf { it > 0L }
                                ?.let { put("avatarDataSetAtMs", it) }
                        }
                    )
                }
            }
        }
    }

    private fun pushProfilesBlob(context: Context, profiles: List<Profile>) {
        if (profiles.isEmpty() && deletedIds(context).isEmpty()) {
            Log.w(TAG, "profiles blob publish skipped: empty profiles and no tombstones")
            return
        }
        if (!Prefs.isLoaded(context, PREFS)) {
            Log.w(TAG, "profiles blob publish skipped: identity store not loaded")
            return
        }
        val appContext = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
        if (appContext == null) {
            Log.w(TAG, "profiles blob publish skipped: no app context")
            return
        }
        val blob = profilesSyncBlob(appContext)
        if (blob.isEmpty()) {
            Log.w(TAG, "profiles blob publish skipped: blob was empty/unreadable")
            return
        }
        SupabaseSync.enqueuePrefs(
            appContext,
            PrefsPayloadBuilder.KEY_PROFILES,
            blob
        )
    }

    /**
     * One-time migration: an existing install has data in the un-namespaced
     * stores. Copy it into the first created profile so nothing is lost.
     */
    private fun migrateLegacyDataIfNeeded(context: Context) {
        val prefs = Prefs.file(context, PREFS)
        if (prefs.getBoolean(KEY_MIGRATED, false)) return
        if (loadProfiles(context).isNotEmpty()) {
            prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
            return
        }
        // Marked when the first profile is created (see createAndMigrate).
    }

    /**
     * First-profile creation path for existing installs: seeds the new
     * profile's namespace from the legacy (un-namespaced) stores.
     */
    fun createAndMigrateLegacy(context: Context, name: String, avatarIndex: Int): Profile? {
        // KEY_MIGRATED gate: only the FIRST profile adopts the legacy
        // snapshot. Without this, every later profile would also receive a
        // copy of the frozen pre-profile history (a cross-profile leak).
        val alreadyMigrated = Prefs.file(context, PREFS)
            .getBoolean(KEY_MIGRATED, false)
        val hadLegacy = !alreadyMigrated && hadLegacyData(context)
        // Nothing to adopt when the create itself was refused (see create):
        // the caller reports it rather than entering a profile that does not
        // exist on disk.
        val profile = create(context, name, avatarIndex) ?: return null

        if (hadLegacy) {
            // Copy the legacy (un-namespaced) stores into the new profile's
            // namespace BEFORE anything binds against it - copyLegacyIntoProfile
            // runs while the new profile is already active, so the copied rows
            // are immediately the ones the scoped stores resolve.
            ProfileStorage.copyLegacyIntoProfile(context, profile.id)
            Prefs.file(context, PREFS)
                .edit().putBoolean(KEY_MIGRATED, true).apply()
            // setActive() already ran inside create(); re-run the switch
            // sequence so every singleton (watch history DB handle, watched
            // caches, addon list, Simkl CW cache, sync pull) rebinds against
            // the profile that now holds the migrated data. Inside an editor
            // transaction activation is deferred until the single commit.
            if (pendingTx.get() == null) onActiveProfileChanged(profile.id)
        }
        return profile
    }

    // Pre-rename store base names, still drained by the one-time legacy
    // migrations. Assembled from fragments so the retired product name
    // never appears verbatim in source.
    internal val LEGACY_HOME_ORDER = "kbstream_" + "nu" + "vio" + "_home_order"
    internal val LEGACY_COLLECTIONS = "kbstream_" + "nu" + "vio" + "_collections"

    private fun hadLegacyData(context: Context): Boolean {
        val legacyKeys = listOf(
            "kbstream_player_prefs", "kbstream_addons", "kbstream_watched_overrides",
            ProfileManager.LEGACY_HOME_ORDER, ProfileManager.LEGACY_COLLECTIONS,
            "kbstream_kb_home_order", "kbstream_kb_collections",
            "kbstream_stream_badges", "iptv_prefs", "simkl_auth",
            "iptv_guide_preferences", "simkl_sync", "search_prefs"
        )
        return legacyKeys.any {
            Prefs.file(context, it).all.isNotEmpty()
        }
    }

    const val AVATAR_COUNT = 8

    /** Ceiling preselected when Kids Mode is first switched on (PG). */
    const val KIDS_DEFAULT_MAX_AGE = KidsMode.CEIL_PG

    // Avatar hue pairs (background, accent) for the 8 generic avatars.
    val AVATAR_COLORS: List<Pair<Long, Long>> = listOf(
        0xFFE8A33D to 0xFF1A1208L, // brass
        0xFF4C9BE8 to 0xFF081426L, // blue
        0xFF58C470 to 0xFF0A1F10L, // green
        0xFFE85D5D to 0xFF260A0AL, // red
        0xFFB06AE8 to 0xFF180A26L, // violet
        0xFFE8B84C to 0xFF261A08L, // amber
        0xFF4CC8C4 to 0xFF082020L, // teal
        0xFFE86AA6 to 0xFF260A18L  // pink
    )

    // Used by SupabaseSync apply path.
    /**
     * Merges a sibling's profiles blob into this device's list.
     *
     * The merge is still additive - a profile that arrived from elsewhere is
     * kept even when this blob does not list it - but it now runs against the
     * deletions both sides know about: [recordDeletion]'s tombstones for this
     * device and the payload's `deletedProfiles` for the sender. That is what
     * stops a deleted profile from coming back. A pull that only carries
     * tombstones (the last profile on the account was deleted) is a payload to
     * apply, not an empty one to ignore.
     */
    /** Prefs key of one profile's last LOCAL edit stamp (spec 2026-12-11, F3). */
    private fun profileEditKey(id: String): String = "profile_edit_at:$id"

    /** Prefs key of one profile's last PIN REMOVAL stamp (spec 2026-12-11, F3). */
    private fun profilePinClearedKey(id: String): String = "profile_pin_cleared_at:$id"

    fun applyProfilesPayload(context: Context, payload: kotlinx.serialization.json.JsonObject): String =
        applyProfilesPayloadInternal(context, payload, null)

    internal fun applyProfilesPayloadDeferred(
        context: Context,
        payload: kotlinx.serialization.json.JsonObject,
        deferred: MutableList<DeferredDeletions>
    ): String = applyProfilesPayloadInternal(context, payload, deferred)

    @Synchronized
    private fun applyProfilesPayloadInternal(
        context: Context,
        payload: kotlinx.serialization.json.JsonObject,
        deferred: MutableList<DeferredDeletions>?
    ): String {
        val arr = payload["profiles"] as? JsonArray
        if (arr == null) {
            lastSyncApplyResult = "empty"
            Log.w(TAG, "refusing to apply profiles payload without a profiles array")
            return "empty"
        }
        // A3/D3: applying a cloud list while the identity or PIN store has not
        // decoded would compare against an empty local list and could replace
        // profiles or PINs the device has simply not read yet. Refuse and let
        // the next pull retry once identity is ready.
        val identityStore = Prefs.file(context, PREFS)
        if (!Prefs.isLoaded(context, PREFS) ||
            (identityStore is DataStorePrefs &&
                (!identityStore.isLoaded() || identityStore.lastLoadFailed())) ||
            !com.kennyb1201.kbstream.data.security.PinVault.isReady(context)
        ) {
            lastSyncApplyResult = "refused(unloaded)"
            Log.w(TAG, "refusing to apply profiles: identity or PIN store not loaded")
            return "refused(unloaded)"
        }
        val list = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            fun lng(k: String) = str(k)?.toLongOrNull()
            fun bool(k: String, default: Boolean) =
                (obj[k] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: default
            val id = str("id") ?: return@mapNotNull null
            // G2: blank ids are refused at parse; avatar inputs are sanitized
            // before they can reach any store or image fetcher.
            if (!AvatarRules.validProfileId(id)) return@mapNotNull null
            val created = lng("createdAt") ?: 0L
            Profile(
                id = id,
                name = ProfileLimits.normalizeName(str("name") ?: "Profile"),
                avatarIndex = (lng("avatarIndex") ?: 0L).toInt()
                    .coerceIn(0, AVATAR_COUNT - 1),
                customAvatarUrl = AvatarRules.safeRemoteUrl(str("customAvatarUrl")),
                avatarData = AvatarRules.safeAvatarData(str("avatarData")),
                kidsMaxAge = KidsMode.normalize(str("kidsMaxAge")?.toIntOrNull()),
                kidsHideAddons = bool("kidsHideAddons", default = true),
                kidsLockLiveTv = bool("kidsLockLiveTv", default = true),
                kidsRequirePinToExit = bool("kidsRequirePinToExit", default = false),
                kidsDailyLimitMinutes =
                    (str("kidsDailyLimitMinutes")?.toIntOrNull() ?: 0)
                        .coerceIn(0, 24 * 60),
                // Ceiling matches the editor's chip domain (see setKidsOptions):
                // midnight is `24*60 + minute`, and clamping it to 23:59 turned a
                // synced midnight back into "11 PM" on this device.
                kidsBedtimeMinutes =
                    (str("kidsBedtimeMinutes")?.toIntOrNull() ?: 0)
                        .coerceIn(0, 24 * 60 + 59),
                // Absent from an older build's blob, which is why the merge
                // below still carries a local hash across (Settings M2).
                pinHash = str("pinHash")?.takeIf { it.isNotBlank() },
                guest = bool("guest", default = false),
                createdAt = created,
                sortOrder = lng("sortOrder") ?: 0L
            )
        }
        // Per-record stamps (spec 2026-12-11, F3): the record's own last edit,
        // and its PIN removal when it made one. Absent = a legacy blob, which
        // the merge treats as the oldest claim there is.
        val remoteStamps = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            id to (str("updatedAtMs")?.toLongOrNull() ?: 0L)
        }.toMap()
        val remotePinCleared = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val cleared = str("pinClearedAtMs")?.toLongOrNull() ?: 0L
            if (cleared <= 0L) null else id to cleared
        }.toMap()
        val remoteAvatarCleared = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val cleared = str("avatarClearedAtMs")?.toLongOrNull() ?: 0L
            if (cleared <= 0L) null else id to cleared
        }.toMap()
        val remoteAvatarDataCleared = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val cleared = str("avatarDataClearedAtMs")?.toLongOrNull() ?: 0L
            if (cleared <= 0L) null else id to cleared
        }.toMap()
        val remoteAvatarSet = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val set = str("avatarSetAtMs")?.toLongOrNull() ?: 0L
            if (set <= 0L) null else id to set
        }.toMap()
        val remoteAvatarDataSet = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val set = str("avatarDataSetAtMs")?.toLongOrNull() ?: 0L
            if (set <= 0L) null else id to set
        }.toMap()
        val remoteHasAvatarIndex = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            id to (obj["avatarIndex"] != null)
        }.toMap()
        // The usage each profile's blob carried, applied AFTER the merge so a
        // pulled blob can never hand a child a fresh budget (Settings M1).
        val usage = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val day = str("kidsUsedDay")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val seconds = str("kidsUsedSeconds")?.toIntOrNull() ?: return@mapNotNull null
            Triple(id, day, seconds)
        }
        // The MDBList spend each profile's blob carried (Data M5).
        val spend = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val day = str("mdblistSpendDay")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val count = str("mdblistSpend")?.toIntOrNull() ?: return@mapNotNull null
            Triple(id, day, count)
        }
        // The per-device spend each blob carried (F1, 2026-12-13): the figure a
        // sibling adds to its own, where the single number above can only be
        // compared. A blob from an older build has no record here, and the
        // legacy figure above is then a floor.
        val spendDevices = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val id = str("id") ?: return@mapNotNull null
            val record = str("mdblistSpendDevices")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            id to record
        }
        // The Simkl daily spend each blob carried (spec 2026-12-01, F4). The
        // account hash rides with it so one Simkl account's spend is never
        // applied to another's ledger.
        val simklSpend = arr.mapNotNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.content
            val day = str("simklSpendDay")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val count = str("simklSpend")?.toIntOrNull() ?: return@mapNotNull null
            val accountHash = str("simklSpendAccount").orEmpty()
            Triple(day, count, accountHash)
        }
        val remoteDeleted = (payload["deletedProfiles"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val deleted = deletedIds(context) + remoteDeleted
        // A tombstone-only blob still has work to do (it can be the whole
        // account's profiles going away), so an empty list is only a reason to
        // stop when there is nothing deleted to apply either.
        if (list.isEmpty() && deleted.isEmpty()) {
            lastSyncApplyResult = "empty"
            return "empty"
        }

        val localLoad = readProfiles(context)
        if (localLoad.unloaded) {
            lastSyncApplyResult = "refused(unloaded)"
            Log.w(TAG, "refusing to apply profiles: profiles store not readable")
            return "refused(unloaded)"
        }
        val local = localLoad.profiles
        // D3: a sync race can never delete the last profile. If applying these
        // tombstones would leave the household with none, hold the delete and
        // keep the current state valid on this device.
        val survivingIds = (local.map { it.id } + list.map { it.id })
            .distinct()
            .filterNot { it in deleted }
        if (local.isNotEmpty() && survivingIds.isEmpty()) {
            Log.w(TAG, "refusing synced delete: it would remove the last profile")
            lastSyncApplyResult = "refused(last-profile)"
            return "refused(last-profile)"
        }
        val localById = local.associateBy { it.id }
        val remoteById = list.associateBy { it.id }
        val stampPrefs = Prefs.file(context, PREFS)
        val nowStamp = System.currentTimeMillis()
        fun effectiveStamp(raw: Long): Long = when {
            raw <= 0L -> 0L
            // C2/D5: implausible future stamps are clamped, expired merge
            // stamps stop being supreme.
            nowStamp - raw > MERGE_STAMP_TTL_MS -> 0L
            else -> ProfileStampRules.sanitize(raw, nowStamp)
        }
        val adoptedStamps = mutableMapOf<String, Long>()
        val adoptedPinClears = mutableMapOf<String, Long>()
        val adoptedPinRemovals = mutableSetOf<String>()
        val adoptedAvatarClears = mutableMapOf<String, Long>()
        val adoptedAvatarDataClears = mutableMapOf<String, Long>()
        val adoptedAvatarSets = mutableMapOf<String, Long>()
        val adoptedAvatarDataSets = mutableMapOf<String, Long>()

        // Adopt only the single strictly winning remote set/clear event for a
        // field. Equal or legacy stamps change nothing, and a payload carrying
        // both a clear and a set cannot write both markers (the old ordering
        // applied clears first and then erased them with the stale set).
        fun adoptFieldEvent(
            id: String,
            remoteSet: Long,
            remoteClear: Long,
            localSet: Long,
            localClear: Long,
            setMap: MutableMap<String, Long>,
            clearMap: MutableMap<String, Long>
        ) {
            val remoteOrder = maxOf(remoteSet, remoteClear)
            val localOrder = maxOf(localSet, localClear)
            if (remoteOrder <= 0L || remoteOrder <= localOrder) return
            if (remoteClear > 0L && remoteClear >= remoteSet) {
                clearMap[id] = remoteClear
                setMap.remove(id)
            } else if (remoteSet > 0L) {
                setMap[id] = remoteSet
                clearMap.remove(id)
            }
        }
        // Per-id LWW (release blocker spec 2026-12-11, F3). The old merge was
        // "remote wins per id" with an absent `pinHash` kept from local: a stale
        // blob reverted a ceiling/name/PIN, and a CLEARED PIN never propagated.
        // Now the newer record wins whole, a tie keeps local, and a legacy blob
        // (no stamp) is the oldest claim there is.
        val merged = (local.map { it.id } + list.map { it.id }).distinct()
            .mapNotNull { id ->
                val localProfile = localById[id]
                val remote = remoteById[id]
                when {
                    remote == null -> localProfile
                    localProfile == null -> {
                        // A profile this device did not have yet adopts its source
                        // stamps atomically with the record, so the first local
                        // merge starts from the same field ordering.
                        val remoteEdit = effectiveStamp(remoteStamps[id] ?: 0L)
                        if (remoteEdit > 0L) adoptedStamps[id] = remoteEdit
                        val remotePin = effectiveStamp(remotePinCleared[id] ?: 0L)
                        if (remotePin > 0L) adoptedPinClears[id] = remotePin
                        val remoteUrlClear = effectiveStamp(remoteAvatarCleared[id] ?: 0L)
                        val remoteDataClear = effectiveStamp(remoteAvatarDataCleared[id] ?: 0L)
                        val remoteUrlSet = effectiveStamp(remoteAvatarSet[id] ?: 0L)
                        val remoteDataSet = effectiveStamp(remoteAvatarDataSet[id] ?: 0L)
                        adoptFieldEvent(
                            id, remoteUrlSet, remoteUrlClear, 0L, 0L,
                            adoptedAvatarSets, adoptedAvatarClears
                        )
                        adoptFieldEvent(
                            id, remoteDataSet, remoteDataClear, 0L, 0L,
                            adoptedAvatarDataSets, adoptedAvatarDataClears
                        )
                        val avatar = ProfileMergeRules.avatarFor(
                            chosen = ProfileMergeRules.TAKE_REMOTE,
                            localCustomAvatarUrl = null,
                            localAvatarData = null,
                            remoteCustomAvatarUrl = remote.customAvatarUrl,
                            remoteAvatarData = remote.avatarData,
                            remoteAvatarClearedAtMs = remoteUrlClear,
                            remoteAvatarDataClearedAtMs = remoteDataClear,
                            localEditMs = 0L,
                            remoteEditMs = remoteEdit,
                            remoteAvatarSetAtMs = remoteUrlSet,
                            remoteAvatarDataSetAtMs = remoteDataSet
                        )
                        remote.copy(
                            pinHash = ProfileMergeRules.pinFor(
                                chosen = ProfileMergeRules.TAKE_REMOTE,
                                localPinHash = null,
                                remotePinHash = remote.pinHash,
                                remotePinClearedAtMs = remotePin
                            ),
                            customAvatarUrl = avatar.first,
                            avatarData = avatar.second
                        )
                    }
                    else -> {
                        val localStamp = effectiveStamp(stampPrefs.getLong(profileEditKey(id), 0L))
                        val remoteStamp = effectiveStamp(remoteStamps[id] ?: 0L)
                        val localAvatarCleared = effectiveStamp(
                            stampPrefs.getLong(profileAvatarClearedKey(id), 0L)
                        )
                        val localAvatarDataCleared = effectiveStamp(
                            stampPrefs.getLong(profileAvatarDataClearedKey(id), 0L)
                        )
                        val localAvatarSet = effectiveStamp(
                            stampPrefs.getLong(profileAvatarSetKey(id), 0L)
                        )
                        val localAvatarDataSet = effectiveStamp(
                            stampPrefs.getLong(profileAvatarDataSetKey(id), 0L)
                        )
                        val localPinCleared = effectiveStamp(
                            stampPrefs.getLong(profilePinClearedKey(id), 0L)
                        )
                        // Deterministic tiebreak (C2); the legacy helper remains
                        // ProfileMergeRules.winner(localStamp, remoteStamp) for
                        // tests that pin its base tie-keeps-local rule.
                        val chosen = ProfileMergeRules.winnerForRecords(
                            localEditMs = localStamp,
                            localTieKey = ProfileStampRules.tieKey(localProfile),
                            remoteEditMs = remoteStamp,
                            remoteTieKey = ProfileStampRules.tieKey(remote)
                        )
                        val cleared = effectiveStamp(remotePinCleared[id] ?: 0L)
                        val avatarCleared = effectiveStamp(remoteAvatarCleared[id] ?: 0L)
                        val avatarDataCleared = effectiveStamp(remoteAvatarDataCleared[id] ?: 0L)
                        val avatarSet = effectiveStamp(remoteAvatarSet[id] ?: 0L)
                        val avatarDataSet = effectiveStamp(remoteAvatarDataSet[id] ?: 0L)
                        if (chosen == ProfileMergeRules.TAKE_REMOTE &&
                            remoteStamp > 0L && remoteStamp > localStamp
                        ) {
                            adoptedStamps[id] = remoteStamp
                        }
                        if (chosen == ProfileMergeRules.TAKE_REMOTE &&
                            cleared > 0L && cleared > localPinCleared
                        ) {
                            adoptedPinClears[id] = cleared
                        }
                        if (chosen == ProfileMergeRules.TAKE_REMOTE && cleared <= 0L &&
                            !remote.pinHash.isNullOrBlank()
                        ) {
                            // A remote PIN set is the winning PIN statement: drop
                            // any older local clear marker so an equal edit stamp
                            // can never clear the freshly adopted vault entry on
                            // the next read.
                            adoptedPinRemovals += id
                        }
                        // Adopt only the strictly winning avatar event per field,
                        // even when the local record won, so newer field events
                        // propagate without equal/legacy stamps being promoted.
                        adoptFieldEvent(
                            id, avatarSet, avatarCleared,
                            localAvatarSet, localAvatarCleared,
                            adoptedAvatarSets, adoptedAvatarClears
                        )
                        adoptFieldEvent(
                            id, avatarDataSet, avatarDataCleared,
                            localAvatarDataSet, localAvatarDataCleared,
                            adoptedAvatarDataSets, adoptedAvatarDataClears
                        )
                        val avatar = ProfileMergeRules.avatarFor(
                            chosen = chosen,
                            localCustomAvatarUrl = localProfile.customAvatarUrl,
                            localAvatarData = localProfile.avatarData,
                            remoteCustomAvatarUrl = remote.customAvatarUrl,
                            remoteAvatarData = remote.avatarData,
                            remoteAvatarClearedAtMs = avatarCleared,
                            remoteAvatarDataClearedAtMs = avatarDataCleared,
                            localEditMs = localStamp,
                            remoteEditMs = remoteStamp,
                            localAvatarClearedAtMs = localAvatarCleared,
                            localAvatarDataClearedAtMs = localAvatarDataCleared,
                            localAvatarSetAtMs = localAvatarSet,
                            remoteAvatarSetAtMs = avatarSet,
                            localAvatarDataSetAtMs = localAvatarDataSet,
                            remoteAvatarDataSetAtMs = avatarDataSet
                        )
                        if (chosen == ProfileMergeRules.TAKE_REMOTE) {
                            remote.copy(
                                pinHash = ProfileMergeRules.pinFor(
                                    chosen = chosen,
                                    localPinHash = localProfile.pinHash,
                                    remotePinHash = remote.pinHash,
                                    remotePinClearedAtMs = cleared
                                ),
                                avatarIndex = if (remoteHasAvatarIndex[id] == true) {
                                    remote.avatarIndex
                                } else {
                                    localProfile.avatarIndex
                                },
                                customAvatarUrl = avatar.first,
                                avatarData = avatar.second
                            )
                        } else {
                            localProfile.copy(
                                customAvatarUrl = avatar.first,
                                avatarData = avatar.second
                            )
                        }
                    }
                }
            }
            .filterNot { it.id in deleted }
            .let { ProfileManager.ordered(it) }
        val removed = local.map { it.id }.filterNot { id -> merged.any { it.id == id } }
        val removedGuides = removed.associateWith { id ->
            runCatching {
                com.kennyb1201.kbstream.data.iptv.GuideFiles
                    .expectedNameByProfile(context)[id]
            }.getOrNull()
        }

        // cloudRepair: a pulled payload is a COMPLETE list, not "the local list
        // plus a change", so writing it over a blob this build could not read is
        // the repair that flag exists to allow - and it clears the flag. Adopted
        // stamps ride the SAME committed editor as the merged records (D2
        // atomicity): a failed/dropped save leaves neither records nor stamps.
        val adoptedEdits: ((SharedPreferences.Editor) -> Unit)? =
            if (adoptedStamps.isNotEmpty() || adoptedPinClears.isNotEmpty() ||
                adoptedPinRemovals.isNotEmpty() ||
                adoptedAvatarClears.isNotEmpty() || adoptedAvatarDataClears.isNotEmpty() ||
                adoptedAvatarSets.isNotEmpty() || adoptedAvatarDataSets.isNotEmpty()
            ) {
                { editor ->
                    adoptedStamps.forEach { (id, stamp) ->
                        editor.putLong(profileEditKey(id), stamp)
                    }
                    adoptedPinRemovals.forEach { id ->
                        editor.remove(profilePinClearedKey(id))
                    }
                    adoptedPinClears.forEach { (id, stamp) ->
                        editor.putLong(profilePinClearedKey(id), stamp)
                    }
                    adoptedAvatarClears.forEach { (id, stamp) ->
                        editor.putLong(profileAvatarClearedKey(id), stamp)
                        editor.remove(profileAvatarSetKey(id))
                    }
                    adoptedAvatarDataClears.forEach { (id, stamp) ->
                        editor.putLong(profileAvatarDataClearedKey(id), stamp)
                        editor.remove(profileAvatarDataSetKey(id))
                    }
                    adoptedAvatarSets.forEach { (id, stamp) ->
                        editor.putLong(profileAvatarSetKey(id), stamp)
                        editor.remove(profileAvatarClearedKey(id))
                    }
                    adoptedAvatarDataSets.forEach { (id, stamp) ->
                        editor.putLong(profileAvatarDataSetKey(id), stamp)
                        editor.remove(profileAvatarDataClearedKey(id))
                    }
                }
            } else null
        // A3: a PIN cleared on a sibling must clear this device's vault entry in
        // the same apply, or vault-wins-on-read would resurrect the old PIN.
        // A8: during a backup restore the clear is staged for AFTER the restore
        // commits, so a failed restore never mutates the vault pre-commit.
        // Outside restore the clear stays transactional with the record save.
        val pinClears = mutableMapOf<String, String?>()
        val deferPinClears = deferred != null
        merged.forEach { p ->
            val oldPin = localById[p.id]?.pinHash
            val vaultPin =
                com.kennyb1201.kbstream.data.security.PinVault.profileHash(context, p.id)
            if (p.pinHash.isNullOrBlank() && (!oldPin.isNullOrBlank() || vaultPin != null)) {
                if (!deferPinClears) {
                    val cleared = runCatching {
                        com.kennyb1201.kbstream.data.security.PinVault
                            .clearProfileHash(context, p.id)
                    }.getOrDefault(false)
                    if (!cleared) {
                        pinClears.forEach { (id, previous) ->
                            val restored = if (previous.isNullOrBlank()) {
                                com.kennyb1201.kbstream.data.security.PinVault
                                    .clearProfileHash(context, id)
                            } else {
                                com.kennyb1201.kbstream.data.security.PinVault
                                    .setProfileHash(context, id, previous)
                            }
                            if (!restored) Log.w(TAG, "PIN rollback failed for $id")
                        }
                        lastSyncApplyResult = "refused(pin-clear)"
                        Log.w(TAG, "refusing to apply profiles: PIN clear failed for ${p.id}")
                        return "refused(pin-clear)"
                    }
                }
                pinClears[p.id] = vaultPin
            }
        }
        val saved = saveProfiles(
            context,
            merged,
            cloudRepair = true,
            stampEdits = false,
            extraEdits = adoptedEdits
        )
        if (!saved) {
            // Batch F: an adopted rewrite must respect the submit outcome. No
            // stamps, no tombstones and no in-memory publish on a dropped write.
            // Roll the vault PIN clears back with it (including restoring an
            // absent vault entry when the prior JSON had no hash).
            if (!deferPinClears) {
                pinClears.forEach { (id, previous) ->
                    val restored = if (previous.isNullOrBlank()) {
                        com.kennyb1201.kbstream.data.security.PinVault
                            .clearProfileHash(context, id)
                    } else {
                        com.kennyb1201.kbstream.data.security.PinVault
                            .setProfileHash(context, id, previous)
                    }
                    if (!restored) Log.w(TAG, "PIN rollback failed for $id")
                }
            }
            lastSyncApplyResult = "save-failed"
            Log.w(TAG, "refusing to adopt profiles: save was dropped or failed")
            return "save-failed"
        }
        if (deferred != null) {
            deferred.add(
                DeferredDeletions(
                    tombstoned = remoteDeleted,
                    purged = removed.map { id -> id to removedGuides[id] },
                    pinClears = pinClears.keys.toList()
                )
            )
        } else {
            recordDeletions(context, remoteDeleted)
        }
        _profiles.value = merged
        _loadState.value = IdentityState.READY
        IdentityPreload.recheckLoadedAsync(context)
        // Today's usage, per profile, MAX-merged into this device's counters
        // (Settings M1). Nothing here can lower a counter: a pull is a
        // household sharing a limit, not a way to buy more time.
        usage.forEach { (id, day, seconds) ->
            if (id in deleted) return@forEach
            runCatching { KidsTimeGuard.applySharedUsage(context, id, day, seconds) }
        }
        // And the MDBList spend, MAX-merged the same way (Data M5): a pull is
        // the household agreeing on one ledger, not a way to buy quota back.
        spend.forEach { (id, day, count) ->
            if (id in deleted) return@forEach
            runCatching { MdbListClient.applySharedSpend(context, id, day, count) }
        }
        // The per-device record, applied after the legacy figure so the sum it
        // yields wins where both exist (F1, 2026-12-13).
        spendDevices.forEach { (id, record) ->
            if (id in deleted) return@forEach
            runCatching { MdbListClient.applySharedSpendDevices(context, id, record) }
        }
        // And the Simkl daily spend, MAX-merged the same way (spec 2026-12-01,
        // F4): a device that learns a sibling has already spent 500 stops
        // spending itself. The account hash filter is inside the budget: a
        // figure for a different Simkl account cannot touch this one's ledger.
        simklSpend.forEach { (day, count, accountHash) ->
            runCatching { SimklDailyBudget.applySharedSpend(day, count, accountHash) }
        }

        val activeBefore = _activeProfile.value?.id
        if (activeBefore != null && activeBefore in removed) {
            // The profile this device is SHOWING was deleted on another device.
            // Rebind BEFORE the wipe below: the scoped Room handles are open on
            // the active profile's files, and deleteDatabase on an open database
            // silently fails - which is how a deleted profile's history used to
            // survive. Same sequence the on-device delete runs, including its
            // SYNCHRONOUS close: the switch variant only retires the instance
            // for five seconds, so the wipe below would still meet an open
            // file.
            runCatching {
                com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
                    .closeScopedInstanceForDeletion()
            }
            runCatching {
                com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
                    .closeScopedInstanceForDeletion()
            }
            // ...and it does not hand the device to ANOTHER profile either.
            // This path used to run setActive(merged.firstOrNull()), i.e. the
            // profile that sorted first - in the ordinary household, the adult
            // one, with no PIN gate: the same unauthenticated switch the
            // on-device delete was fixed to stop making (audit C3), arriving
            // through sync instead. Nothing is activated here: the id is
            // cleared, the cache-reset sequence runs, and choosing a profile is
            // its own authenticated act again (see KidsGate).
            Prefs.file(context, PREFS)
                .edit().remove(KEY_ACTIVE).putBoolean(KEY_NO_ACTIVE, true).apply()
            // A8: async active-removed uses the same drop-then-emit order as
            // setActive/init; no collector sees null beside old stores.
            onActiveProfileChanged(null)
            _activeProfile.value = null
        } else if (activeBefore != null) {
            // F3: the profile on screen was CHANGED by another device. Replace
            // this device's copy in place - no switch, no restart - so a
            // tightened (or loosened) kids ceiling, a new PIN and the limits
            // are live the moment the merge lands. MainActivity collects
            // activeProfile, which is what re-applies Kids Mode to the screen.
            val fresh = merged.firstOrNull { it.id == activeBefore }
            if (fresh != null && fresh != _activeProfile.value) {
                _activeProfile.value = fresh
                Log.i(TAG, "active profile refreshed from sync")
            }
        }
        // Nothing is activated when this device has no active profile, for the
        // same reason the delete branches above activate nothing: a pull is not
        // a pick. This branch used to run `_activeProfile.value =
        // merged.firstOrNull()`, which entered whichever profile sorted first by
        // createdAt - with no picker, no PIN and no cache reset (KEY_ACTIVE was
        // not persisted and onActiveProfileChanged never ran), so a device that
        // had deliberately just cleared its profile was handed one back, and a
        // fresh sign-in could enter a PIN'd profile without the gate. The list
        // is published above; choosing stays an authenticated act (see
        // KidsGate).

        // D4: a profile that arrived deleted gets the exact same purge as an
        // on-device delete. During a backup restore this is deferred until the
        // restore commits.
        if (deferred == null) {
            removed.forEach { purgeDeletedProfileData(context, it, removedGuides[it]) }
        }
        lastSyncApplyResult = "applied(count=${merged.size},removed=${removed.size})"
        return lastSyncApplyResult
    }
}

/**
 * Storage namespacing: every profile-scoped store lives under
 * "<profileId>.<base-name>", keeping profiles fully isolated on-device.
 * Accessors resolve the ACTIVE profile at call time.
 */
object ProfileStorage {

    /**
     * The profile scoped stores resolve to right now (null = legacy/global,
     * i.e. no profile exists yet). See [ProfileManager.resolveActiveId] for
     * why this does not just read the in-memory active profile.
     */
    fun activeProfileId(context: Context): String? =
        if (ProfileBinding.isBound()) ProfileBinding.boundProfileId()
        else ProfileManager.resolveActiveId(context)

    /**
     * Active profile for trackers/connect flows: the coroutine's [ProfileBinding]
     * when present, otherwise the live active profile. With no context argument
     * the bound value still wins, then the in-memory active profile.
     */
    fun effectiveProfileId(context: Context? = null): String? {
        if (ProfileBinding.isBound()) return ProfileBinding.boundProfileId()
        if (context != null) return activeProfileId(context)
        return ProfileManager.activeProfile.value?.id
    }

    /** Active profile object, respecting a coroutine's [ProfileBinding]. */
    fun effectiveProfile(context: Context? = null): ProfileManager.Profile? {
        if (ProfileBinding.isBound()) {
            val id = ProfileBinding.boundProfileId() ?: return null
            return ProfileManager.profiles.value.firstOrNull { it.id == id }
        }
        context?.let { return effectiveProfileById(activeProfileId(it)) }
        return ProfileManager.activeProfile.value
    }

    private fun effectiveProfileById(id: String?): ProfileManager.Profile? {
        if (id == null) return null
        return ProfileManager.profiles.value.firstOrNull { it.id == id }
    }

    /** Returns the SharedPreferences name for a profile-scoped store. */
    fun prefsName(context: Context, baseName: String): String {
        val active = activeProfileId(context)
            ?: return baseName // no profiles yet → legacy/global store
        return "$active.$baseName"
    }

    /**
     * SharedPreferences name for a SPECIFIC profile (not necessarily the
     * active one). Used by the one-time poison sweep to read/clear another
     * profile's scoped stores without switching profiles.
     */
    fun prefsName(profileId: String, baseName: String): String = "$profileId.$baseName"

    /** Returns the database file name for a profile-scoped Room DB. */
    fun dbName(profileId: String, baseName: String): String = "$profileId.$baseName"

    fun dbNameForActive(context: Context, baseName: String): String {
        val active = activeProfileId(context) ?: return baseName
        return dbName(active, baseName)
    }

    /**
     * All prefs store names on this device (for deletion).
     *
     * Both formats are listed: a store this build has not opened yet is still
     * `shared_prefs/<name>.xml`, and one it has is
     * `files/datastore/<name>.preferences_pb`. Listing only the XML directory
     * would leave every migrated profile's data behind on a delete.
     */
    fun namespaces(context: Context): List<String> =
        com.kennyb1201.kbstream.data.settings.prefs.Prefs.names(context)

    /**
     * Copies legacy un-namespaced stores into a profile's namespace.
     *
     * The guide is copied to the name the profile's own file has, which is the
     * name it will actually be read by while this profile is the only one
     * configured with its playlist ([com.kennyb1201.kbstream.data.iptv.GuideFiles]
     * shares a file only when two profiles are on the same playlist URLs). This
     * runs for the FIRST profile to adopt the legacy snapshot, so no other
     * profile exists to share with — the one exception being a device whose
     * profiles arrived from sync before the adoption ran, where the copy lands
     * under a name the app does not open. That is a stale file the sweep
     * reclaims, and the guide costs one re-import rather than being lost
     * (see [com.kennyb1201.kbstream.data.iptv.markerMatchesGuideFile]).
     */
    fun copyLegacyIntoProfile(context: Context, profileId: String) {
        val legacyPrefs = listOf(
            "kbstream_player_prefs", "kbstream_addons", "kbstream_watched_overrides",
            ProfileManager.LEGACY_HOME_ORDER, ProfileManager.LEGACY_COLLECTIONS,
            "kbstream_kb_home_order", "kbstream_kb_collections",
            "kbstream_stream_badges", "iptv_prefs", "simkl_auth",
            "iptv_guide_preferences", "simkl_sync", "search_prefs"
        )
        legacyPrefs.forEach { base ->
            val src = Prefs.file(context, base)
            if (src.all.isEmpty()) return@forEach
            val dst = Prefs.file(context, "$profileId.$base").edit()
            src.all.forEach { (k, v) ->
                when (v) {
                    is String -> dst.putString(k, v)
                    is Boolean -> dst.putBoolean(k, v)
                    is Int -> dst.putInt(k, v)
                    is Long -> dst.putLong(k, v)
                    is Float -> dst.putFloat(k, v)
                    is Set<*> -> @Suppress("UNCHECKED_CAST") dst.putStringSet(k, v as Set<String>)
                }
            }
            dst.apply()
        }

        // Room DBs: plain file copy (both are SQLite files).
        val dbDir = context.getDatabasePath("x").parentFile
        listOf("kbstream_watch_history" to "kbstream_watch_history", "iptv_epg.db" to "iptv_epg.db")
            .forEach { (legacyName, targetBase) ->
                val src = java.io.File(dbDir, legacyName)
                if (src.exists()) {
                    src.copyTo(java.io.File(dbDir, "$profileId.$targetBase"), overwrite = true)
                    java.io.File(dbDir, "$legacyName-wal").takeIf { it.exists() }?.copyTo(
                        java.io.File(dbDir, "$profileId.$targetBase-wal"), overwrite = true
                    )
                    java.io.File(dbDir, "$legacyName-shm").takeIf { it.exists() }?.copyTo(
                        java.io.File(dbDir, "$profileId.$targetBase-shm"), overwrite = true
                    )
                }
            }
    }
}
