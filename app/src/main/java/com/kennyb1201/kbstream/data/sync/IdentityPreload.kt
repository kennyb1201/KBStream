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
internal enum class IdentityState { LOADING, READY, FAILED }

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

    /**
     * Joins onboarding, profiles/active and sync keyring stores with a bounded
     * 3 second watchdog. A slow store leaves the gate Failed instead of holding
     * the splash forever; the store's late load listener still refreshes
     * profiles through the full active-profile sequence when it lands.
     */
    fun join(context: Context): Boolean {
        val app = context.applicationContext
        _state.value = IdentityState.LOADING
        var result = false
        val worker = Thread({ result = joinInternal(app) }, "identity-preload")
        worker.isDaemon = true
        worker.start()
        worker.join(IDENTITY_TIMEOUT_MS)
        if (worker.isAlive) {
            joinMs = IDENTITY_TIMEOUT_MS
            joined = false
            _state.value = IdentityState.FAILED
            Log.w(TAG, "identity preload watchdog timeout after ${IDENTITY_TIMEOUT_MS}ms")
            return false
        }
        return result
    }

    @Synchronized
    private fun joinInternal(app: Context): Boolean {
        val startedNs = System.nanoTime()
        val joinedEntries = mutableListOf<StoreEntry>()

        listOf(Prefs.ONBOARDING_STORE, Prefs.PROFILES_STORE).forEach { name ->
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

        entries = joinedEntries
        onboardingRawAtJoin = runCatching { OnboardingPrefs.rawWord(app) }.getOrDefault("error")
        joinMs = (System.nanoTime() - startedNs) / 1_000_000L
        joined = true
        val allLoaded = joinedEntries.all { it.loaded }
        _state.value = if (allLoaded) IdentityState.READY else IdentityState.FAILED
        if (!allLoaded) Log.w(TAG, "identity preload incomplete joined=$joinedEntries")
        return allLoaded
    }

    /** Called by [ProfileManager.init] so diagnostics show init vs after. */
    fun noteProfilesInit(count: Int, activePresent: Boolean) {
        profilesInitCount = count
        profilesInitActive = activePresent
    }

    internal fun resetForTest() {
        joined = false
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
        else -> name
    }

    /** Diagnostics line: per-store loaded/loadms, onboarding raw, profiles init/after. */
    fun line(context: Context): String {
        val app = context.applicationContext
        val names = (listOf(Prefs.ONBOARDING_STORE, Prefs.PROFILES_STORE) +
            SyncKeyRing.PRELOAD_STORES).distinct()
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
