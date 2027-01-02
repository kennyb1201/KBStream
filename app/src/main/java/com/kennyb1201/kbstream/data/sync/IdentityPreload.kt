package com.kennyb1201.kbstream.data.sync

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import com.kennyb1201.kbstream.ui.onboarding.OnboardingPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Batch A identity gate.
 *
 * The onboarding flag, profiles store and sync keyring are joined on the
 * caller's thread BEFORE the first composition (the window splash covers it).
 * A main-thread first read then never serves an empty default while the real
 * value is still decoding: onboarding cannot reappear and profiles/avatars are
 * present on the first frame.
 *
 * Cosmetic stores stay out of this gate; they keep the non-blocking warm path.
 */
enum class IdentityState { LOADING, READY, FAILED }

internal object IdentityPreload {

    private const val TAG = "IDENTITY_PRELOAD"

    /** Splash/identity gate hard bound: the splash never waits past this. */
    internal const val IDENTITY_TIMEOUT_MS = 3_000L

    private val _state = MutableStateFlow(IdentityState.LOADING)
    val state: StateFlow<IdentityState> = _state.asStateFlow()

    val currentState: IdentityState get() = _state.value

    data class StoreEntry(
        val name: String,
        val loaded: Boolean,
        val failed: Boolean,
        val loadMs: Long
    )

    @Volatile
    private var joined: Boolean = false

    /** True while a join generation is inside its worker (A5). */
    @Volatile
    private var joining: Boolean = false

    /** Single-generation fence: only the newest join may publish state (A2). */
    private val generation = java.util.concurrent.atomic.AtomicLong(0L)

    /** Serializes the generation check with the final state publish. */
    private val publishLock = Any()

    @Volatile
    private var joinMs: Long = 0L

    @Volatile
    private var entries: List<StoreEntry> = emptyList()

    @Volatile
    private var onboardingRawAtJoin: String = "not-run"

    @Volatile
    private var profilesInitCount: Int = -1

    @Volatile
    private var profilesInitActive: Boolean = false

    @Volatile
    private var watchedApp: Context? = null

    private fun watchStores(app: Context) {
        if (watchedApp === app) return
        watchedApp = app
        listOf(Prefs.ONBOARDING_STORE, Prefs.PROFILES_STORE).forEach { name ->
            runCatching { Prefs.addLoadListener(app, name) { recheckLoaded(app) } }
        }
        runCatching {
            com.kennyb1201.kbstream.data.security.PinVault
                .addLoadListener(app) { recheckLoaded(app) }
        }
        runCatching {
            SyncKeyRing.addLoadListener(app) { recheckLoaded(app) }
        }
    }

    private fun storeReady(app: Context, name: String): Boolean {
        if (!Prefs.isLoaded(app, name)) return false
        val stat = Prefs.storeLoadStats(name)
        return stat?.failed != true
    }

    private fun secureStoreReady(app: Context, name: String): Boolean = runCatching {
        when (val store = com.kennyb1201.kbstream.data.security.SecureTokenStore
            .prefs(app, name)
        ) {
            is com.kennyb1201.kbstream.data.settings.prefs.DataStorePrefs ->
                store.isLoaded() && !store.lastLoadFailed()
            else -> true
        }
    }.getOrDefault(false)

    /**
     * Retries the gate after a watchdog or failed-decode launch when every
     * identity store has since decoded. A latched FAILED state used to leave
     * the picker permanently unselectable even after the stores landed.
     */
    @Volatile
    private var recheckScheduled: Boolean = false

    /**
     * A7: schedules [recheckLoaded] off the caller's thread. Load listeners and
     * init/apply paths must never block on identity recovery.
     */
    fun recheckLoadedAsync(context: Context) {
        val app = context.applicationContext
        synchronized(publishLock) {
            if (recheckScheduled || joining || _state.value == IdentityState.READY) return
            recheckScheduled = true
        }
        val worker = Thread({
            try {
                runCatching { recheckLoaded(app) }
            } finally {
                synchronized(publishLock) { recheckScheduled = false }
            }
        }, "identity-recheck")
        worker.isDaemon = true
        worker.start()
    }

    @Synchronized
    fun recheckLoaded(context: Context): Boolean {
        val app = context.applicationContext
        val myGen: Long
        synchronized(publishLock) {
            if (joining) return false
            if (_state.value == IdentityState.READY) return true
            myGen = generation.get()
        }
        val required = listOf(Prefs.ONBOARDING_STORE, Prefs.PROFILES_STORE)
        val storesReady = required.all { storeReady(app, it) } &&
            SyncKeyRing.PRELOAD_STORES.all { secureStoreReady(app, it) }
        val vaultReady = runCatching {
            com.kennyb1201.kbstream.data.security.PinVault.isReady(app)
        }.getOrDefault(false)
        if (!storesReady || !vaultReady) return false
        val names = (required + listOf(
            com.kennyb1201.kbstream.data.security.PinVault.STORE
        ) + SyncKeyRing.PRELOAD_STORES).distinct()
        val refresh = entries.associateBy { it.name }
        val refreshed = names.map { name ->
            val stat = Prefs.storeLoadStats(name)
            val old = refresh[name]
            StoreEntry(
                name = name,
                loaded = stat?.loaded ?: true,
                failed = stat?.failed ?: false,
                loadMs = stat?.loadMs ?: old?.loadMs ?: 0L
            )
        }
        if (!allStoresReady(refreshed)) return false
        synchronized(publishLock) {
            if (joining) return false
            if (generation.get() != myGen) return false
            if (_state.value == IdentityState.READY) return true
            // A store may have failed or a join may have started while the
            // entries were being refreshed; only publish READY for the same
            // generation with every store still ready.
            if (!allStoresReady(refreshed)) return false
            entries = refreshed
            joined = true
            _state.value = IdentityState.READY
        }
        return true
    }

    /**
     * Joins onboarding, profiles/active and sync keyring stores with a bounded
     * 3 second watchdog. A slow store leaves the gate Failed instead of holding
     * the splash forever; the store's late load listener still refreshes
     * profiles through the full active-profile sequence when it lands.
     */
    fun join(context: Context): Boolean {
        val app = context.applicationContext
        watchStores(app)
        val myGen: Long
        synchronized(publishLock) {
            // Generation bump, joining flag and LOADING must be one atomic
            // transition so recheckLoaded cannot publish READY in between.
            myGen = generation.incrementAndGet()
            joining = true
            _state.value = IdentityState.LOADING
        }
        var result = false
        val worker = Thread({
            try {
                result = runCatching { joinInternal(app, myGen) }
                    .onFailure { error ->
                        Log.w(TAG, "identity preload worker failed: ${error.javaClass.simpleName}")
                    }
                    .getOrDefault(false)
            } finally {
                synchronized(publishLock) {
                    if (generation.get() == myGen) joining = false
                }
            }
        }, "identity-preload")
        worker.isDaemon = true
        worker.start()
        worker.join(IDENTITY_TIMEOUT_MS)
        synchronized(publishLock) {
            if (generation.get() != myGen) return false
            if (worker.isAlive) {
                // Invalidate this generation so the late worker cannot publish
                // READY after the watchdog already opened FAILED.
                generation.incrementAndGet()
                joining = false
                joinMs = IDENTITY_TIMEOUT_MS
                joined = false
                _state.value = IdentityState.FAILED
                Log.w(TAG, "identity preload watchdog timeout after ${IDENTITY_TIMEOUT_MS}ms")
                return false
            }
            joining = false
            if (!result) {
                // Make FAILED reachable even when the worker died before publishing
                // its own state (joinInternal publishes FAILED for a partial load).
                _state.value = IdentityState.FAILED
            }
        }
        return result
    }

    @Synchronized
    private fun joinInternal(app: Context, myGen: Long): Boolean {
        if (generation.get() != myGen) return false
        val startedNs = System.nanoTime()
        val joinedEntries = mutableListOf<StoreEntry>()

        listOf(Prefs.ONBOARDING_STORE, Prefs.PROFILES_STORE).forEach { name ->
            if (generation.get() != myGen) return false
            val entryStartedNs = System.nanoTime()
            var ok = false
            var failed = false
            runCatching {
                val store = Prefs.instance(app, name)
                ok = store.preloadBlocking()
                failed = store.lastLoadFailed()
            }.onFailure { error ->
                failed = true
                Log.w(TAG, "identity preload failed store=$name: ${error.javaClass.simpleName}")
            }
            val stat = Prefs.storeLoadStats(name)
            joinedEntries += StoreEntry(
                name = name,
                loaded = stat?.loaded ?: ok,
                failed = stat?.failed ?: failed,
                loadMs = stat?.loadMs ?: ((System.nanoTime() - entryStartedNs) / 1_000_000L)
            )
        }

        // A2: the PIN vault is identity too. A profile list that cannot yet tell
        // whether its profiles are PIN-locked must hold the gate instead of
        // composing Home.
        if (generation.get() != myGen) return false
        val vaultStartedNs = System.nanoTime()
        val vaultOk = runCatching {
            com.kennyb1201.kbstream.data.security.PinVault.preload(app)
        }.getOrDefault(false)
        val vaultStat = Prefs.storeLoadStats(
            com.kennyb1201.kbstream.data.security.PinVault.STORE
        )
        joinedEntries += StoreEntry(
            name = com.kennyb1201.kbstream.data.security.PinVault.STORE,
            loaded = vaultStat?.loaded ?: vaultOk,
            failed = vaultStat?.failed ?: !vaultOk,
            loadMs = vaultStat?.loadMs ?: ((System.nanoTime() - vaultStartedNs) / 1_000_000L)
        )

        if (generation.get() != myGen) return false
        val keyringStartedNs = System.nanoTime()
        val keyringOk = runCatching { SyncKeyRing.preload(app) }.getOrDefault(false)
        val keyringWallMs = (System.nanoTime() - keyringStartedNs) / 1_000_000L
        SyncKeyRing.PRELOAD_STORES.forEach { name ->
            val stat = Prefs.storeLoadStats(name)
            joinedEntries += StoreEntry(
                name = name,
                loaded = stat?.loaded ?: keyringOk,
                failed = stat?.failed ?: !keyringOk,
                loadMs = stat?.loadMs ?: keyringWallMs
            )
        }

        val allLoaded = allStoresReady(joinedEntries)
        synchronized(publishLock) {
            if (generation.get() != myGen) return false
            entries = joinedEntries
            onboardingRawAtJoin = runCatching { OnboardingPrefs.rawWord(app) }.getOrDefault("error")
            joinMs = (System.nanoTime() - startedNs) / 1_000_000L
            joined = true
            joining = false
            _state.value = if (allLoaded) IdentityState.READY else IdentityState.FAILED
            if (!allLoaded) Log.w(TAG, "identity preload incomplete joined=$joinedEntries")
        }
        return allLoaded
    }

    /** A store that decoded but reported failure is never READY (A5). */
    internal fun allStoresReady(entries: List<StoreEntry>): Boolean =
        entries.isNotEmpty() && entries.all { it.loaded && !it.failed }

    /** Called by [ProfileManager.init] so diagnostics show init vs after. */
    fun noteProfilesInit(count: Int, activePresent: Boolean) {
        profilesInitCount = count
        profilesInitActive = activePresent
    }

    internal fun resetForTest() {
        generation.incrementAndGet()
        joined = false
        joining = false
        recheckScheduled = false
        watchedApp = null
        joinMs = 0L
        entries = emptyList()
        onboardingRawAtJoin = "not-run"
        profilesInitCount = -1
        profilesInitActive = false
        _state.value = IdentityState.LOADING
    }

    private fun displayName(name: String): String = when (name) {
        Prefs.ONBOARDING_STORE -> "onboarding($name)"
        Prefs.PROFILES_STORE -> "profiles($name)"
        com.kennyb1201.kbstream.data.security.PinVault.STORE -> "pinVault($name)"
        else -> name
    }

    /** Diagnostics line: per-store loaded/loadms, onboarding raw, profiles init/after. */
    fun line(context: Context): String {
        val app = context.applicationContext
        val names = (listOf(
            Prefs.ONBOARDING_STORE,
            Prefs.PROFILES_STORE,
            com.kennyb1201.kbstream.data.security.PinVault.STORE
        ) + SyncKeyRing.PRELOAD_STORES).distinct()
        val storeText = names.joinToString(" · ") { name ->
            val stat = Prefs.storeLoadStats(name)
            val captured = entries.firstOrNull { it.name == name }
            val loaded = stat?.loaded ?: captured?.loaded ?: false
            val failed = stat?.failed ?: captured?.failed ?: false
            val loadMs = stat?.loadMs ?: captured?.loadMs ?: 0L
            "${displayName(name)}=loaded:$loaded/loadms:$loadMs/failed:$failed"
        }
        val onboardingNow = runCatching { OnboardingPrefs.rawWord(app) }.getOrDefault("error")
        val profilesAfter = ProfileManager.profiles.value.size
        val activeAfter = if (ProfileManager.activeProfile.value != null) "set" else "none"
        val activeInit = if (profilesInitActive) "set" else "none"
        val initCount = if (profilesInitCount >= 0) profilesInitCount.toString() else "unset"
        val loadedStores = names.count { name ->
            val stat = Prefs.storeLoadStats(name)
            val captured = entries.firstOrNull { it.name == name }
            stat?.loaded ?: captured?.loaded ?: false
        }
        return "identity: joined=$joined/joinms:$joinMs " +
            "state=${_state.value.name.lowercase()} timeoutMs=$IDENTITY_TIMEOUT_MS · " +
            "stores=$loadedStores/${names.size} $storeText · " +
            "onboarding raw=$onboardingRawAtJoin/now=$onboardingNow · " +
            "profiles init=$initCount/after=$profilesAfter · " +
            "active init=$activeInit/after=$activeAfter"
    }

    /** Access for tests that need the captured gate state. */
    internal fun captured(): List<StoreEntry> = entries
}
