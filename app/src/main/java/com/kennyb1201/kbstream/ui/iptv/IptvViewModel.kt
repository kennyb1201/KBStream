package com.kennyb1201.kbstream.ui.iptv

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.db.retryOnDatabaseSwap
import com.kennyb1201.kbstream.data.db.DB_SWAP_RETRY_LONG_ATTEMPTS
import com.kennyb1201.kbstream.data.db.isTransientDatabaseError
import com.kennyb1201.kbstream.data.db.withDatabaseSwapRetry
import com.kennyb1201.kbstream.data.iptv.EpgMatchType
import com.kennyb1201.kbstream.data.iptv.EpgSources
import com.kennyb1201.kbstream.data.iptv.ChannelNumberEntry
import com.kennyb1201.kbstream.data.iptv.ChannelOverrides
import com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy
import com.kennyb1201.kbstream.data.sync.IptvChannelOverrideSync
import com.kennyb1201.kbstream.data.sync.IptvOrderedSync
import com.kennyb1201.kbstream.data.iptv.GuideFiles
import com.kennyb1201.kbstream.data.iptv.GuideOrphanCleanup
import com.kennyb1201.kbstream.data.iptv.M3uParser
import com.kennyb1201.kbstream.data.iptv.PlaylistContentFingerprint
import com.kennyb1201.kbstream.data.iptv.PendingChannelTune
import com.kennyb1201.kbstream.data.iptv.epgIdCandidates
import com.kennyb1201.kbstream.data.iptv.epgNameCandidates
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.IptvPlaylist
import com.kennyb1201.kbstream.data.iptv.PlaylistSources
import com.kennyb1201.kbstream.data.iptv.EpgImportWatchdog
import com.kennyb1201.kbstream.data.iptv.EpgStalledException
import com.kennyb1201.kbstream.data.iptv.EpgRefreshScheduler
import com.kennyb1201.kbstream.data.iptv.EpgWindow
import com.kennyb1201.kbstream.data.iptv.FreeLineup
import com.kennyb1201.kbstream.data.iptv.XumoGuide
import com.kennyb1201.kbstream.data.iptv.GuideImportOutcome
import com.kennyb1201.kbstream.data.iptv.GuideStorageException
import com.kennyb1201.kbstream.data.iptv.GuideImportProgress
import com.kennyb1201.kbstream.data.iptv.GuideRefreshPolicy
import com.kennyb1201.kbstream.data.iptv.GuideRefreshStatus
import com.kennyb1201.kbstream.data.iptv.GuideSourceStamps
import com.kennyb1201.kbstream.data.iptv.epgEntryImportCoolingDown
import com.kennyb1201.kbstream.data.iptv.GuideEntryFirstPaint
import com.kennyb1201.kbstream.data.iptv.GuideEntryTrace
import com.kennyb1201.kbstream.data.iptv.GuideImportState
import com.kennyb1201.kbstream.data.iptv.GuideImportLastRunStore
import com.kennyb1201.kbstream.data.iptv.GuideMatchKey
import com.kennyb1201.kbstream.data.iptv.IptvDowngradeRedirectException
import com.kennyb1201.kbstream.data.iptv.IptvRepository
import com.kennyb1201.kbstream.data.iptv.IptvLocalImportRules
import com.kennyb1201.kbstream.data.iptv.IptvSetupRules
import com.kennyb1201.kbstream.data.iptv.IptvSourceCopy
import com.kennyb1201.kbstream.data.iptv.IptvText
import com.kennyb1201.kbstream.data.iptv.LocalIptvStore
import com.kennyb1201.kbstream.data.iptv.XumoPartialWalkException
import com.kennyb1201.kbstream.data.iptv.IptvUndoRules
import com.kennyb1201.kbstream.data.iptv.guideWindowFingerprint
import com.kennyb1201.kbstream.data.iptv.landed
import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.LiveScoreFeed
import com.kennyb1201.kbstream.data.sports.MatcherProgram
import com.kennyb1201.kbstream.data.sports.SportsChannelMatcher
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.gameScoreLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Batch A2: the snapshot a destructive setup action leaves behind so UNDO can
 * put the config and the in-memory lineup back inside [IptvUndoRules.WINDOW_MS].
 * [forgetUrls] are the cached playlist rows/matches only forgotten once the
 * window expires, so an undo does not have to re-download the source.
 */
data class PendingSetupUndo(
    val id: Long,
    val ownerProfileId: String?,
    val takenAtMs: Long,
    val playlistUrl: String,
    val epgUrl: String,
    val playlistName: String,
    val extraPlaylistUrls: String,
    val extraEpgUrls: String,
    val playlist: IptvPlaylist?,
    val forgetUrls: List<String>,
    val forgetXumo: Boolean = false,
    val forgetGuideUrls: List<String> = emptyList()
)

@HiltViewModel
class IptvViewModel @Inject constructor(
    private val app: Application
) : AndroidViewModel(app) {

    // Shared with the player: the in-player guide resolves matches against the
    // same memoized guide snapshot this screen reads, instead of building a
    // second copy of the whole guide (see IptvRepository.shared).
    private val repository = IptvRepository.shared(app)
    private val prefs
        get() = Prefs.file(app, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(app, PREFS_NAME))

    private val guidePrefs
        get() = Prefs.file(
            app,
            com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                app,
                "iptv_guide_preferences"
            )
        )

    private val _playlistUrl = MutableStateFlow(prefs.getString(KEY_PLAYLIST_URL, "").orEmpty())
    val playlistUrl: StateFlow<String> = _playlistUrl.asStateFlow()

    /** Batch B5: whether the managed Free TV Xumo EPG adapter is a live source. */
    private val _xumoGuideApplied = MutableStateFlow(
        prefs.getBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false)
    )
    val xumoGuideApplied: StateFlow<Boolean> = _xumoGuideApplied.asStateFlow()

    private val _epgUrl = MutableStateFlow(prefs.getString(KEY_EPG_URL, "").orEmpty())
    val epgUrl: StateFlow<String> = _epgUrl.asStateFlow()

    // C7: a playlist header's suggested EPG URL waits for the viewer's Add.
    private val _suggestedEpgUrl = MutableStateFlow<String?>(null)
    val suggestedEpgUrl: StateFlow<String?> = _suggestedEpgUrl.asStateFlow()
    private var suggestedEpgSourceUrl: String? = null

    /**
     * Secondary EPG sources (newline-separated URLs) merged with the
     * primary guide. Channels missing from one source can still match the
     * other; matching keys off each source's own URL in the cache tables,
     * so any number of sources coexist without clobbering each other.
     */
    private val _extraEpgUrls = MutableStateFlow(
        prefs.getString(KEY_EXTRA_EPG_URLS, "").orEmpty()
    )
    val extraEpgUrls: StateFlow<String> = _extraEpgUrls.asStateFlow()

    /** Primary + extras, in order, trimmed, no blanks. */
    private fun allEpgUrls(): List<String> =
        (_epgUrl.value.trim().takeIf(String::isNotEmpty)?.let(::listOf).orEmpty() +
            orderedExtraEpgUrls() +
            adapterGuideUrls())
            .filterNot { IptvSetupRules.isDisabled(it, _disabledSourceUrls.value) }
            .distinct()

    private fun orderedExtraEpgUrls(): List<String> {
        val extras = extraEpgUrlList()
        val order = _sourceOrder.value
        if (order.isEmpty()) return extras
        val rank = order.withIndex().associate { (index, url) -> url.trim().lowercase() to index }
        return extras.sortedBy { url -> rank[url.trim().lowercase()] ?: Int.MAX_VALUE }
    }

    /**
     * The installed guide ADAPTERS, always LAST in source order.
     *
     * Order is load-bearing and unchanged by this: guide sources are read in
     * order and each channel keeps the FIRST source that resolves it, so Xumo
     * after kanya/locals/Pluto/Samsung/Plex/Roku can only ADD channels none of
     * them answer. Xumo's channels are platform-distinct, so going last leaves
     * every existing source's precedence exactly as it was.
     *
     * These are not lines in [extraEpgUrls]: the adapter is a managed installed
     * source, so it appears here by flag rather than by text. That is also why
     * this list - not the field - is what Playlist Setup, the freshness stamps
     * and the diagnostics all read: a key present here is reported per source
     * everywhere those already work.
     */
    private fun adapterGuideUrls(): List<String> =
        if (prefs.getBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false)) {
            listOf(XumoGuide.SOURCE_KEY)
        } else {
            emptyList()
        }

    private val _playlistName = MutableStateFlow(prefs.getString(KEY_PLAYLIST_NAME, "").orEmpty())
    val playlistName: StateFlow<String> = _playlistName.asStateFlow()

    /**
     * Additional M3U sources (newline-separated URLs) merged into the
     * lineup alongside the primary playlist. Each entry may also carry a
     * "|name" suffix ("<url>|<display name>"). EPG matching for merged
     * channels keys off each playlist's own URL in the cache tables.
     */
    private val _extraPlaylistUrls = MutableStateFlow(
        prefs.getString(KEY_EXTRA_PLAYLIST_URLS, "").orEmpty()
    )
    val extraPlaylistUrls: StateFlow<String> = _extraPlaylistUrls.asStateFlow()

    // ── Batch C1: setup edits a draft; nothing persists until Apply/LOAD ──
    private val _draftPlaylistUrl = MutableStateFlow(_playlistUrl.value)
    val draftPlaylistUrl: StateFlow<String> = _draftPlaylistUrl.asStateFlow()
    private val _draftEpgUrl = MutableStateFlow(_epgUrl.value)
    val draftEpgUrl: StateFlow<String> = _draftEpgUrl.asStateFlow()
    private val _draftPlaylistName = MutableStateFlow(_playlistName.value)
    val draftPlaylistName: StateFlow<String> = _draftPlaylistName.asStateFlow()
    private val _draftExtraPlaylistUrls = MutableStateFlow(
        IptvSetupRules.manualPlaylistExtras(_extraPlaylistUrls.value)
    )
    val draftExtraPlaylistUrls: StateFlow<String> = _draftExtraPlaylistUrls.asStateFlow()
    private val _draftExtraEpgUrls = MutableStateFlow(
        IptvSetupRules.manualGuideExtras(_extraEpgUrls.value)
    )
    val draftExtraEpgUrls: StateFlow<String> = _draftExtraEpgUrls.asStateFlow()
    private val _draftDirty = MutableStateFlow(false)
    val draftDirty: StateFlow<Boolean> = _draftDirty.asStateFlow()
    private val _draftError = MutableStateFlow<String?>(null)
    val draftError: StateFlow<String?> = _draftError.asStateFlow()
    private val _draftWarning = MutableStateFlow(false)
    val draftWarning: StateFlow<Boolean> = _draftWarning.asStateFlow()
    private var pendingDraftLoad = false
    private var pendingDraftForceGuide = false

    // ── Batch C3: per-source enable/disable + order, synced per profile ──
    private val _disabledSourceUrls = MutableStateFlow(readDisabledSources())
    val disabledSourceUrls: StateFlow<Set<String>> = _disabledSourceUrls.asStateFlow()
    private val _sourceOrder = MutableStateFlow(readSourceOrder())
    val sourceOrder: StateFlow<List<String>> = _sourceOrder.asStateFlow()
    private val _extraPlaylistFailures = MutableStateFlow<Set<String>>(emptySet())
    val extraPlaylistFailures: StateFlow<Set<String>> = _extraPlaylistFailures.asStateFlow()

    // ── Batch C4: Free TV repair/orphan offer ────────────────────────────
    private val _freeLineupRepair = MutableStateFlow(
        FreeLineup.repairPlan(
            extraPlaylistUrls = _extraPlaylistUrls.value,
            extraEpgUrls = _extraEpgUrls.value,
            xumoApplied = _xumoGuideApplied.value
        )
    )
    val freeLineupRepair: StateFlow<FreeLineup.RepairPlan> = _freeLineupRepair.asStateFlow()

    private fun readDisabledSources(): Set<String> =
        guidePrefs.getStringSet(KEY_DISABLED_SOURCES, emptySet()).orEmpty().toSet()

    private fun readSourceOrder(): List<String> =
        guidePrefs.getString(KEY_SOURCE_ORDER, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private val sourceStatePrefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_DISABLED_SOURCES || key == KEY_SOURCE_ORDER) {
                reloadSourceStateFromPrefs()
            }
            if (key == ChannelOverrides.FIELDS_KEY || key == ChannelOverrides.ORDER_KEY ||
                key == IptvOrderedSync.CHANNEL_ORDER_STATE_KEY
            ) {
                reloadChannelOverridesFromPrefs()
            }
        }
    private var sourceStatePrefsBound: SharedPreferences? = null

    private fun reloadChannelOverridesFromPrefs() {
        val next = ChannelOverrides.load(guidePrefs)
        if (next != _channelOverrides.value) _channelOverrides.value = next
    }

    private fun reloadSourceStateFromPrefs() {
        var changed = false
        val disabled = readDisabledSources()
        if (disabled != _disabledSourceUrls.value) {
            _disabledSourceUrls.value = disabled
            changed = true
        }
        val order = readSourceOrder()
        if (order != _sourceOrder.value) {
            _sourceOrder.value = order
            changed = true
        }
        if (changed && effectiveLineupUrl().isNotBlank()) startLoad(forceGuide = false)
    }

    // ── Batch A2: confirm-then-undo for destructive setup actions ───────
    private val _pendingUndo = MutableStateFlow<PendingSetupUndo?>(null)
    val pendingUndo: StateFlow<PendingSetupUndo?> = _pendingUndo.asStateFlow()
    private var undoJob: Job? = null
    private var undoId = 0L

    /** A3: keep the setup fields in step when sync applies a removed source. */
    private val sourcePrefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                KEY_PLAYLIST_URL -> {
                    val stored = prefs.getString(KEY_PLAYLIST_URL, "").orEmpty()
                    if (stored != _playlistUrl.value) {
                        _playlistUrl.value = stored
                        scheduleOrphanCleanup()
                    }
                }
                KEY_EPG_URL -> {
                    val stored = prefs.getString(KEY_EPG_URL, "").orEmpty()
                    if (stored != _epgUrl.value) {
                        _epgUrl.value = stored
                        scheduleOrphanCleanup()
                    }
                }
                KEY_PLAYLIST_NAME -> {
                    val stored = prefs.getString(KEY_PLAYLIST_NAME, "").orEmpty()
                    if (stored != _playlistName.value) _playlistName.value = stored
                }
                KEY_EXTRA_PLAYLIST_URLS -> {
                    val stored = prefs.getString(KEY_EXTRA_PLAYLIST_URLS, "").orEmpty()
                    if (stored != _extraPlaylistUrls.value) {
                        _extraPlaylistUrls.value = stored
                        scheduleOrphanCleanup()
                    }
                }
                KEY_EXTRA_EPG_URLS -> {
                    val stored = prefs.getString(KEY_EXTRA_EPG_URLS, "").orEmpty()
                    if (stored != _extraEpgUrls.value) {
                        _extraEpgUrls.value = stored
                        scheduleOrphanCleanup()
                    }
                }
                KEY_FREE_TV_XUMO_EPG_APPLIED -> {
                    _xumoGuideApplied.value = prefs.getBoolean(
                        KEY_FREE_TV_XUMO_EPG_APPLIED,
                        false
                    )
                    scheduleOrphanCleanup()
                }
            }
            if (!_draftDirty.value) resetDraftFromApplied()
            refreshFreeLineupRepair()
        }

    /** Store the source listener is bound to; re-bound on profile switch. */
    private var sourcePrefsBound: SharedPreferences? = null

    private fun observeSourcePrefs() {
        val current = prefs
        if (sourcePrefsBound !== current) {
            sourcePrefsBound?.unregisterOnSharedPreferenceChangeListener(sourcePrefListener)
            current.registerOnSharedPreferenceChangeListener(sourcePrefListener)
            sourcePrefsBound = current
        }
        val currentGuide = guidePrefs
        if (sourceStatePrefsBound !== currentGuide) {
            sourceStatePrefsBound?.unregisterOnSharedPreferenceChangeListener(sourceStatePrefListener)
            currentGuide.registerOnSharedPreferenceChangeListener(sourceStatePrefListener)
            sourceStatePrefsBound = currentGuide
        }
    }

    // ── Guide-wide program search ─────────────────────────────────
    // Debounced: typing on a TV remote fires a keystroke per D-pad press, and
    // each one would otherwise run a LIKE scan over the whole EPG table.
    private val _programSearchResults = MutableStateFlow<List<EpgProgramRow>>(emptyList())
    val programSearchResults: StateFlow<List<EpgProgramRow>> =
        _programSearchResults.asStateFlow()
    private val _programSearchTruncated = MutableStateFlow(false)
    val programSearchTruncated: StateFlow<Boolean> =
        _programSearchTruncated.asStateFlow()
    // D2: stored programme channel key -> live playlist channel id, so a
    // search hit tunes even before the grid resolved that channel.
    private val _programSearchChannelIds = MutableStateFlow<Map<String, String>>(emptyMap())
    val programSearchChannelIds: StateFlow<Map<String, String>> =
        _programSearchChannelIds.asStateFlow()
    private var programSearchJob: Job? = null

    fun searchPrograms(query: String) {
        programSearchJob?.cancel()
        if (query.trim().length < 2) {
            _programSearchResults.value = emptyList()
            _programSearchTruncated.value = false
            _programSearchChannelIds.value = emptyMap()
            return
        }
        programSearchJob = viewModelScope.launch {
            delay(250)
            val result = runCatchingCancellable {
                repository.searchProgramsResult(query)
            }.getOrDefault(IptvRepository.ProgramSearchResult(emptyList()))
            _programSearchResults.value = result.rows
            _programSearchTruncated.value = result.truncated
            _programSearchChannelIds.value = programSearchChannelMap(result.rows)
        }
    }

    /** D2/D5: map stored EPG channel keys to visible, tunable playlist ids. */
    private fun programSearchChannelMap(rows: List<EpgProgramRow>): Map<String, String> {
        if (rows.isEmpty()) return emptyMap()
        val wanted = rows.mapTo(HashSet()) {
            com.kennyb1201.kbstream.data.iptv.epgProgramChannelKey(it.channelId)
        }
        val profile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
        val hidden = _hiddenChannelIds.value
        val out = HashMap<String, String>()
        _playlist.value?.channels.orEmpty().forEach { channel ->
            if (channel.id in hidden) return@forEach
            if (!com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter.keep(
                    profile,
                    channel.displayName,
                    null
                )
            ) {
                return@forEach
            }
            val candidates = buildList {
                addAll(channel.epgIdCandidates().filterNotNull())
                addAll(channel.epgNameCandidates().filterNotNull())
                channel.tvgId?.let(::add)
                channel.providerChannelId?.let(::add)
            }
            candidates.forEach { candidate ->
                val key = com.kennyb1201.kbstream.data.iptv.epgProgramChannelKey(candidate)
                if (key in wanted) out.putIfAbsent(key, channel.id)
            }
        }
        return out
    }

    fun onExtraPlaylistUrlsChanged(value: String) {
        _draftExtraPlaylistUrls.value = value
        refreshDraftDirty()
    }

    // ── The free lineup (see FreeLineup) ──────────────────────────────────
    //
    // Installed INTO the extra-source slots, never the primary playlist slot: a
    // profile that has its own playlist is byte-for-byte unaffected, and the
    // free channels merge with namespaced ids exactly as any second provider
    // does. Per-profile by construction - these are the profile-scoped prefs,
    // so installing under one profile touches no other.

    /** True while a free-lineup install is fetching and applying. */
    private val _freeLineupInstalling = MutableStateFlow(false)
    val freeLineupInstalling: StateFlow<Boolean> = _freeLineupInstalling.asStateFlow()

    /**
     * Set when the free sources could not be read at install time.
     *
     * The install STAYS - it is removable and retryable - but nothing is cached
     * as a lineup, so the screens keep their no-lineup state and say the FREE
     * LINEUP failed to load instead of pretending the profile has channels it
     * cannot show.
     */
    private val _freeLineupFailed = MutableStateFlow(false)
    val freeLineupFailed: StateFlow<Boolean> = _freeLineupFailed.asStateFlow()

    /** Whether the built-in lineup is among this profile's sources. */
    val freeLineupInstalled: StateFlow<Boolean> = _extraPlaylistUrls
        .map { FreeLineup.isInstalled(it) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            FreeLineup.isInstalled(_extraPlaylistUrls.value)
        )

    private var installJob: Job? = null

    /**
     * Installs the free lineup and loads it - one tap, one prefs edit.
     *
     * Idempotent, and deliberately re-entrant: pressed on an already-installed
     * lineup it retries the load, which is the state a failed install leaves
     * behind - so the same offer reads as both "watch free channels" and "try
     * again".
     *
     * [onReady] runs when the attempt is over, success or not: the Sports Hub
     * re-reads the lineup from that callback rather than guessing how long a
     * multi-thousand-channel fetch takes.
     */
    fun installFreeLineup(onReady: () -> Unit = {}) {
        // No entry point renders the offer on a Play build (see
        // FreeLineup.builtInOfferAllowed), and this is the backstop under that:
        // a path that reaches here anyway must not add the lineup to a profile.
        if (!FreeLineup.builtInOfferAllowed) return
        if (installJob?.isActive == true) return
        // A6: the install belongs to the profile that tapped it. If a switch
        // lands before or during the job, its completion writes nothing into
        // the incoming profile (no sources, no stamps, no failure flag).
        val ownerProfileId = activeProfileId()
        installJob = viewModelScope.launch {
            if (activeProfileId() != ownerProfileId) return@launch
            _freeLineupInstalling.value = true
            // A tap that wrote a guide line must import it: the opt-in is a
            // source-list edit PLUS the import behind it (§3.4), or the new
            // feeds' channels stay blank until somebody presses IMPORT GUIDE.
            var guideLineWritten = false
            try {
                if (activeProfileId() != ownerProfileId) return@launch
                if (!FreeLineup.isInstalled(_extraPlaylistUrls.value)) {
                    val guidesBefore = _extraEpgUrls.value
                    val (playlists, guides) = FreeLineup.install(
                        extraPlaylistUrls = _extraPlaylistUrls.value,
                        extraEpgUrls = _extraEpgUrls.value
                    )
                    guideLineWritten = guides != guidesBefore
                    writeSources(playlists, guides)
                    // This install wrote every guide line (kanya, locals, then
                    // the four FAST platforms), so the one-time migrations have
                    // nothing to add for this profile and must never resurrect a
                    // line the viewer deletes later. Marked only in this branch:
                    // a tap on an ALREADY-installed lineup is a reload, not a
                    // re-install.
                    markFreeLineupLocalsEpgApplied()
                    markFreeLineupFastEpgApplied()
                    // C4: a fresh install registers and paints Xumo in this
                    // first session, never waiting for a later migration.
                    val xumoAdded = migrateFreeLineupXumoEpg()
                    if (xumoAdded) importXumoAdapterOnly()
                }
                // An in-flight import is not a failure for the install either:
                // the load below reads the live guide and the pass refreshes the
                // lineup when it lands, so the install stays and the next load is
                // not a retry of anything.
                val outcome = loadLineup(forceGuideRefresh = guideLineWritten)
                if (activeProfileId() != ownerProfileId) {
                    Log.i(TAG, "FREE LINEUP install result dropped: profile changed")
                    return@launch
                }
                _freeLineupFailed.value = outcome == LoadOutcome.FAILED
                // The load this install just ran wrote the filtered cache, so
                // the one-time migration has nothing to do for this profile.
                if (!_freeLineupFailed.value) markFreeLineupUsFilterApplied()
            } finally {
                if (activeProfileId() == ownerProfileId) {
                    _freeLineupInstalling.value = false
                }
                withContext(NonCancellable) {
                    Log.i(
                        TAG,
                        "FREE LINEUP install finished failed=${_freeLineupFailed.value}"
                    )
                    onReady()
                }
            }
        }
    }

    /**
     * Removes both halves of the built-in lineup. Everything else the viewer
     * configured is kept, and with nothing left to load the profile is back to
     * its exact no-playlist state.
     */
    fun removeFreeLineup() {
        val (playlists, guides) = FreeLineup.remove(
            extraPlaylistUrls = _extraPlaylistUrls.value,
            extraEpgUrls = _extraEpgUrls.value
        )
        val freePrimaryGuide = FreeLineup.isFreeLineupEpgEntry(_epgUrl.value)
        if (playlists == _extraPlaylistUrls.value && guides == _extraEpgUrls.value && !freePrimaryGuide) return
        // Batch B5: every managed guide source this removal takes out (the
        // text lines plus the Xumo adapter) is cleaned up after the undo
        // window, so Free Remove leaves no guide sources or rows behind.
        val removedGuides = buildList {
            if (freePrimaryGuide) add(_epgUrl.value.trim())
            addAll(extraEpgUrlList().filter(FreeLineup::isFreeLineupEpgEntry))
            addAll(adapterGuideUrls())
        }.distinct()
        val snapshot = snapshotSetup(
            forgetUrls = listOf(FreeLineup.PLAYLIST_URL),
            forgetXumo = prefs.getBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false),
            forgetGuideUrls = removedGuides
        )
        if (freePrimaryGuide) _epgUrl.value = ""
        writeSources(playlists, guides)
        publishGuideStatus(_guideStatus.value.endsAtMs)
        _freeLineupFailed.value = false
        // A2: the free lineup's rows and Xumo adapter are only forgotten when
        // the undo window closes; UNDO puts the sources back inside it.
        afterSourceRemoval()
        beginUndo(snapshot)
    }

    /**
     * Takes the Xumo adapter out with the lineup it exists for.
     *
     * [FreeLineup.remove] cannot do this by deleting text, because there is no
     * line to delete - so removal is the flag plus the rows. Clearing the flag
     * is what makes a later re-install re-apply the adapter: nothing about the
     * removal is remembered beyond the fact that it happened.
     */
    private fun forgetXumoGuideAdapter() {
        // A6: pin the owning profile and its store before writing anything, so
        // a switch cannot clear the incoming profile's flag or database rows.
        val ownerProfileId = activeProfileId()
        val ownerPrefs = prefs
        if (activeProfileId() != ownerProfileId) return
        if (!ownerPrefs.getBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false)) return
        ownerPrefs.edit().putBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false).apply()
        if (activeProfileId() == ownerProfileId) _xumoGuideApplied.value = false
        viewModelScope.launch {
            if (activeProfileId() != ownerProfileId) {
                Log.i(TAG, "FREE LINEUP XUMO FORGET dropped: profile changed")
                return@launch
            }
            runCatchingCancellable { repository.forgetGuideSource(XumoGuide.SOURCE_KEY) }
            if (activeProfileId() == ownerProfileId) _guideRefreshTick.value += 1
        }
        Log.i(TAG, "FREE LINEUP XUMO EPG adapter removed with the lineup")
    }

    /**
     * Swaps a free-lineup install's dead guide address for the living one.
     *
     * Earlier builds installed a guide at an iptv-org path that no longer
     * exists (every guide path on that host is a 404), which is what put
     * "Guide download failed: HTTP 404" above the whole guide. The address the
     * playlist itself declares now works, and this is where an install from an
     * older build is brought forward: on the same read that derives
     * [freeLineupInstalled], one write replaces that line.
     *
     * Idempotent, and deliberately narrow - it only fires when the free
     * playlist entry is installed, so a legacy line standing alone (which may be
     * the viewer's own manual entry) is left exactly as typed. Afterwards the
     * ordinary guide machinery fetches the living guide on its own.
     */
    private fun repairFreeLineupGuideEntry() {
        val repaired = FreeLineup.repairEpgEntry(
            extraPlaylistUrls = _extraPlaylistUrls.value,
            extraEpgUrls = _extraEpgUrls.value
        ) ?: return
        _extraEpgUrls.value = repaired
        saveInputs()
        Log.i(TAG, "FREE LINEUP guide source upgraded to the current address")
    }

    /**
     * The one-time reload an install from before the US filter needs.
     *
     * The filter is a LOAD rule (see [IptvRepository.loadPlaylist]): it rewrites
     * the cache as the playlist is read. An app update alone therefore purges
     * nothing - the foreign rows an older build cached are still there, and the
     * cached restore reads them straight back. On the first entry into a profile
     * that has the built-in lineup installed, this reloads that one playlist
     * through the ordinary path, whose cache write re-applies the filter (behind
     * [com.kennyb1201.kbstream.data.iptv.EpgWriteGate], so it waits out playback
     * like every other write), and then remembers that it did.
     *
     * A reload that fails leaves the flag UNSET: the next entry tries again, and
     * the old rows stay until one lands - the honest state, rather than a claim
     * that the update cleaned something it did not.
     */
    private suspend fun migrateFreeLineupUsFilter() {
        if (prefs.getBoolean(KEY_FREE_TV_US_FILTER_APPLIED, false)) return
        if (!FreeLineup.isInstalled(_extraPlaylistUrls.value)) return
        // A guide import owns the database's write window; the same reason
        // refreshPlaylistInBackground skips itself. The flag stays unset, so
        // the next entry (after the import) runs this then.
        if (_isImportingGuide.value) return
        Log.i(TAG, "FREE LINEUP US FILTER migration: reloading the installed lineup once")
        val reloaded = runCatchingCancellable {
            loadPlaylistResilient(FreeLineup.PLAYLIST_URL, FreeLineup.NAME)
        }.getOrNull()
        if (reloaded == null) {
            Log.w(
                TAG,
                "FREE LINEUP US FILTER migration did not land; retrying on the next entry"
            )
            return
        }
        markFreeLineupUsFilterApplied()
        Log.i(TAG, "FREE LINEUP US FILTER migration done channels=${reloaded.channels.size}")
    }

    /** Records that this profile's cache has been through the US filter. */
    private fun markFreeLineupUsFilterApplied() {
        prefs.edit().putBoolean(KEY_FREE_TV_US_FILTER_APPLIED, true).apply()
    }

    /**
     * The one-time locals guide migration for installs that predate it.
     *
     * The built-in lineup's own guide (kanya) answers the national feeds and
     * nothing for a local affiliate, so an install from before
     * [FreeLineup.LOCALS_EPG_URL] existed shows every local as "No program
     * data" unless the viewer pastes a second guide by hand - which is exactly
     * what the field report had to do. On the first entry into such a profile
     * the locals line is appended where the field already points, and the
     * profile remembers it did.
     *
     * [FreeLineup.localsGuideDecision] owns the rules; this applies them. Two
     * guards live here because they are this screen's state: a guide import owns
     * the fetch/write window (the flag stays UNSET so the next entry retries),
     * and an already-applied profile is never touched - so a viewer who deletes
     * the line keeps it deleted, and the only way back is a fresh install.
     *
     * Nothing is imported HERE. A line that was actually written is reported
     * back to the restore, which starts the import the new list needs (§3.4) -
     * otherwise the locals fill only on the next IMPORT GUIDE, which is exactly
     * the "added the line, still blank" gap this migration used to leave.
     *
     * @return true when a NEW guide line was written into the field.
     */
    private fun migrateFreeLineupLocalsEpg(): Boolean {
        val applied = prefs.getBoolean(KEY_FREE_TV_LOCALS_EPG_APPLIED, false)
        if (applied) return false
        if (_isImportingGuide.value) return false
        when (
            val decision = FreeLineup.localsGuideDecision(
                extraPlaylistUrls = _extraPlaylistUrls.value,
                extraEpgUrls = _extraEpgUrls.value,
                alreadyApplied = applied
            )
        ) {
            FreeLineup.LocalsGuideDecision.Skip -> Unit
            FreeLineup.LocalsGuideDecision.RecordOnly -> {
                // Pasted by hand already: record it, do not duplicate or move it.
                // Nothing new to import either - the line was already there.
                markFreeLineupLocalsEpgApplied()
            }
            is FreeLineup.LocalsGuideDecision.Append -> {
                _extraEpgUrls.value = decision.extraEpgUrls
                saveInputs()
                markFreeLineupLocalsEpgApplied()
                Log.i(TAG, "FREE LINEUP LOCALS EPG migration: locals guide source added")
                return true
            }
        }
        return false
    }

    /** Records that this profile has been offered the locals guide. */
    private fun markFreeLineupLocalsEpgApplied() {
        prefs.edit().putBoolean(KEY_FREE_TV_LOCALS_EPG_APPLIED, true).apply()
    }

    /**
     * The one-time FAST-platform-guides migration for installs that predate it.
     *
     * kanya is a broadcast/cable guide and the locals file carries affiliates,
     * so neither answers a FAST channel - after both, the blanks left on the
     * field device were the Pluto / Samsung / Plex / Roku blocks, which is
     * precisely what four platform feeds fill. On the first entry into an
     * install that predates them, the missing lines are appended where the field
     * already points, and the profile remembers it did.
     *
     * [FreeLineup.fastGuideDecision] owns the rules; this applies them, with the
     * same two guards the locals migration has and for the same reasons: a guide
     * import owns the fetch/write window (the flag stays UNSET so the next entry
     * retries), and an already-applied profile is never touched - so a viewer who
     * deletes a FAST line keeps it deleted, and the only way back is a fresh
     * install.
     *
     * Nothing is imported HERE: a write is reported back to the restore, which
     * starts the import the new list needs (§3.4) instead of leaving the FAST
     * channels on "added the line, still blank until import".
     *
     * @return true when at least one NEW guide line was written into the field.
     */
    private fun migrateFreeLineupFastEpg(): Boolean {
        val applied = prefs.getBoolean(KEY_FREE_TV_FAST_EPG_APPLIED, false)
        if (applied) return false
        if (_isImportingGuide.value) return false
        when (
            val decision = FreeLineup.fastGuideDecision(
                extraPlaylistUrls = _extraPlaylistUrls.value,
                extraEpgUrls = _extraEpgUrls.value,
                alreadyApplied = applied
            )
        ) {
            FreeLineup.FastGuideDecision.Skip -> Unit
            FreeLineup.FastGuideDecision.RecordOnly -> {
                // Pasted by hand already: record it, do not duplicate or move it.
                markFreeLineupFastEpgApplied()
            }
            is FreeLineup.FastGuideDecision.Append -> {
                _extraEpgUrls.value = decision.extraEpgUrls
                saveInputs()
                markFreeLineupFastEpgApplied()
                Log.i(TAG, "FREE LINEUP FAST EPG migration: platform guide sources added")
                return true
            }
        }
        return false
    }

    /** Records that this profile has been offered the FAST platform guides. */
    private fun markFreeLineupFastEpgApplied() {
        prefs.edit().putBoolean(KEY_FREE_TV_FAST_EPG_APPLIED, true).apply()
    }

    /**
     * The one-time Xumo guide-adapter migration, on the FAST migration's trigger.
     *
     * Same entry point and same guard as its neighbours: a guide import owns the
     * fetch/write window, so the flag stays UNSET and the next entry retries.
     * Nothing is written into the Extra EPG field - the adapter has no line -
     * so "applying" is only the per-profile flag plus the single-source import
     * the caller starts.
     *
     * @return true when the adapter was registered by THIS call.
     */
    private fun migrateFreeLineupXumoEpg(): Boolean {
        val applied = prefs.getBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false)
        if (_isImportingGuide.value) return false
        if (!FreeLineup.shouldInstallXumoGuide(
                extraPlaylistUrls = _extraPlaylistUrls.value,
                alreadyApplied = applied
            )
        ) {
            return false
        }
        prefs.edit().putBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, true).apply()
        _xumoGuideApplied.value = true
        Log.i(TAG, "FREE LINEUP XUMO EPG migration: guide adapter registered")
        return true
    }

    /**
     * Imports the Xumo adapter ALONE, and nothing else.
     *
     * Registering the adapter must not re-download the other six sources: their
     * guides are already stored, and a full pass would re-fetch ~100k programs
     * to add one platform. [IptvRepository.importGuide] is already a
     * single-source entry point (it is what the worker loop calls per URL), so
     * the spec's preferred outcome is the one implemented here - no fallback.
     *
     * The stamp is recorded exactly as the loop records it - LANDED only, see
     * [GuideImportOutcome.landed] - so Playlist Setup says when this source last
     * stored a readable guide, and a failure lands as that source's own failure:
     * a non-fatal log plus no stamp, leaving its rows as they were.
     */
    private fun importXumoAdapterOnly() {
        viewModelScope.launch {
            runCatchingCancellable {
                val outcome = repository.importGuide(XumoGuide.SOURCE_KEY)
                // The same rule as the pass and the worker: an import that did not
                // land (a refused empty feed, a 304 over an empty guide) stored
                // nothing, so it neither stamps this source nor asks the screens
                // to re-read a window that did not move.
                if (outcome.landed) {
                    GuideSourceStamps.recordSuccess(prefs, XumoGuide.SOURCE_KEY)
                    _guideRefreshTick.value += 1
                }
            }.onFailure { error ->
                // Cancellation is already rethrown by runCatchingCancellable;
                // what lands here is a real source failure, and it stays one:
                // no stamp is recorded, its rows are left as they were, and the
                // other sources are untouched.
                Log.e(
                    TAG,
                    "XUMO GUIDE IMPORT FAILED source=${Redaction.url(XumoGuide.SOURCE_KEY)}",
                    Redaction.throwable(error)
                )
            }
        }
    }

    /**
     * Removes the PRIMARY playlist - the URL and the name, nothing else.
     *
     * The extras, the guide sources and the free lineup are separate sources and
     * are left exactly as they are (a profile whose only real playlist was the
     * primary keeps loading its extras, through the same extras-only path a
     * free-lineup install uses). When the primary was the last source, the
     * profile lands back in the no-playlist state, with the Free TV offer.
     *
     * One tap, no confirmation: the form's own precedent (CLEAR is one tap) and
     * a removed playlist is one paste away from being back. The reload that
     * follows is the feedback.
     */
    fun removeMainPlaylist() {
        if (_playlistUrl.value.isBlank() && _playlistName.value.isBlank()) return
        val removedUrl = _playlistUrl.value.trim()
        val snapshot = snapshotSetup(
            forgetUrls = listOf(removedUrl).filter { it.isNotBlank() }
        )
        _playlistUrl.value = ""
        _playlistName.value = ""
        saveInputs()
        afterSourceRemoval()
        beginUndo(snapshot)
    }

    /**
     * Removes ONE extra playlist by its URL.
     *
     * Its line leaves the extras blob (the rest of the blob is byte-for-byte
     * what the viewer typed), the blob persists, and the lineup reloads - the
     * same tap/reload/gone shape as [removeFreeLineup]. The guide SOURCE is a
     * separate setting and stays: an Extra EPG line may serve the other
     * playlists. What goes with the playlist is its own storage: cached channels
     * and guide matches (see [forgetPlaylistRows]), so a removed source cannot
     * answer a read or leave rows in the guide.
     */
    fun removeExtraPlaylist(url: String) {
        val wanted = url.trim()
        if (wanted.isEmpty()) return
        val remaining = PlaylistSources.removeEntry(_extraPlaylistUrls.value, wanted)
        if (remaining == _extraPlaylistUrls.value) return
        val snapshot = snapshotSetup(forgetUrls = listOf(wanted))
        // One edit, and the EPG blob is passed through untouched: guide sources
        // are not playlists.
        writeSources(remaining, _extraEpgUrls.value)
        afterSourceRemoval()
        beginUndo(snapshot)
    }

    /**
     * A2/A3: CLEAR is the whole-form reset, not just the extras blob.
     *
     * It cancels any in-flight load/restore/refresh, blanks all five fields,
     * drops the painted lineup/guide/errors immediately (so Back out after
     * CLEAR paints no lineup), publishes the blank config as clear-all, and
     * records an undo snapshot. Cached rows/matches for the cleared URLs are
     * forgotten when the undo window expires.
     */
    fun clearAll() {
        val urls = buildList {
            _playlistUrl.value.trim().takeIf(String::isNotEmpty)?.let(::add)
            addAll(extraPlaylistEntries().map { it.first })
        }.distinct()
        val guideUrls = allEpgUrls()
        val snapshot = snapshotSetup(
            forgetUrls = urls,
            forgetXumo = prefs.getBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false),
            forgetGuideUrls = guideUrls
        )
        loadJob?.cancel()
        restoreJob?.cancel()
        refreshJob?.cancel()
        if (guideImportJob?.isActive == true) cancelGuideImport()
        _playlistUrl.value = ""
        _epgUrl.value = ""
        _playlistName.value = ""
        _extraPlaylistUrls.value = ""
        _extraEpgUrls.value = ""
        _suggestedEpgUrl.value = null
        suggestedEpgSourceUrl = null
        saveInputs()
        refreshEpgSchedule()
        _isLoading.value = false
        _error.value = null
        _guideError.value = null
        _freeLineupFailed.value = false
        _playlist.value = null
        clearGuideMemory()
        com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry.clear()
        _guideRefreshTick.value += 1
        publishGuideStatus(null)
        beginUndo(snapshot)
    }

    /**
     * Drops a removed playlist's own storage after its entry is gone.
     *
     * Fire-and-forget on purpose: the reload must not wait on a delete to start,
     * and the delete is idempotent (a source that is re-added re-caches on its
     * next load, which is the same path every load takes). The guide tick after
     * it is what makes the rows disappear without waiting for an import.
     */
    private fun forgetPlaylistRows(url: String) {
        val wanted = url.trim()
        if (wanted.isEmpty()) return
        // A6: the forget belongs to the profile that removed the source. If a
        // switch lands first, it writes nothing into the incoming profile's
        // database and publishes no tick there.
        val ownerProfileId = activeProfileId()
        viewModelScope.launch {
            if (activeProfileId() != ownerProfileId) {
                Log.i(TAG, "PLAYLIST FORGET dropped: profile changed")
                return@launch
            }
            runCatchingCancellable { repository.forgetPlaylist(wanted) }
            if (activeProfileId() == ownerProfileId) _guideRefreshTick.value += 1
        }
    }

    private fun activeProfileId(): String? =
        com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app)

    /** Batch B5: removes one guide source's stored rows/validators/stamps. */
    private fun forgetGuideSourceRows(url: String) {
        val wanted = url.trim()
        if (wanted.isEmpty()) return
        val ownerProfileId = activeProfileId()
        viewModelScope.launch {
            if (activeProfileId() != ownerProfileId) {
                Log.i(TAG, "GUIDE SOURCE FORGET dropped: profile changed")
                return@launch
            }
            runCatchingCancellable { repository.forgetGuideSource(wanted) }
            if (activeProfileId() == ownerProfileId) {
                _guideRefreshTick.value += 1
                publishGuideStatus(_guideStatus.value.endsAtMs)
            }
        }
    }

    /** Batch B3: sweeps cached rows/matches/guide rows/prefs for dead URLs. */
    private fun scheduleOrphanCleanup() {
        val ownerProfileId = activeProfileId()
        viewModelScope.launch {
            if (activeProfileId() != ownerProfileId) return@launch
            runCatchingCancellable { repository.collectOrphans() }
            if (activeProfileId() == ownerProfileId) {
                _guideRefreshTick.value += 1
                publishGuideStatus(_guideStatus.value.endsAtMs)
            }
        }
    }

    private fun keptLivePlaylistStatus(): String =
        GuideImportProgress.outcomeLabel(GuideImportOutcome.EmptyFeedKeptLive)

    private fun snapshotSetup(
        forgetUrls: List<String>,
        forgetXumo: Boolean = false,
        forgetGuideUrls: List<String> = emptyList()
    ): PendingSetupUndo = PendingSetupUndo(
        id = ++undoId,
        ownerProfileId = activeProfileId(),
        takenAtMs = System.currentTimeMillis(),
        playlistUrl = _playlistUrl.value,
        epgUrl = _epgUrl.value,
        playlistName = _playlistName.value,
        extraPlaylistUrls = _extraPlaylistUrls.value,
        extraEpgUrls = _extraEpgUrls.value,
        playlist = _playlist.value,
        forgetUrls = forgetUrls,
        forgetXumo = forgetXumo,
        forgetGuideUrls = forgetGuideUrls
    )

    /** Starts the A2 undo window; a previous pending undo finalizes now. */
    private fun beginUndo(snapshot: PendingSetupUndo) {
        val previous = _pendingUndo.value
        if (previous != null) {
            undoJob?.cancel()
            finalizeUndo(previous)
        }
        _pendingUndo.value = snapshot
        undoJob = viewModelScope.launch {
            delay(IptvUndoRules.WINDOW_MS)
            finalizeUndo(snapshot)
        }
    }

    private fun finalizeUndo(snapshot: PendingSetupUndo) {
        if (_pendingUndo.value?.id == snapshot.id) _pendingUndo.value = null
        if (snapshot.ownerProfileId != activeProfileId()) {
            Log.i(TAG, "UNDO cleanup dropped: profile changed")
            return
        }
        snapshot.forgetUrls.forEach(::forgetPlaylistRows)
        snapshot.forgetGuideUrls.forEach(::forgetGuideSourceRows)
        if (snapshot.forgetXumo) forgetXumoGuideAdapter()
        scheduleOrphanCleanup()
    }

    /**
     * A2: UNDO for the last destructive setup action, within the window.
     * Restores the config fields + in-memory lineup and cancels deferred
     * cache/matches cleanup. Past the window it is a no-op (and finalizes).
     */
    fun undoLastAction() {
        val snapshot = _pendingUndo.value ?: return
        if (!IptvUndoRules.withinWindow(snapshot.takenAtMs, System.currentTimeMillis())) {
            undoJob?.cancel()
            finalizeUndo(snapshot)
            return
        }
        undoJob?.cancel()
        _pendingUndo.value = null
        if (snapshot.ownerProfileId != activeProfileId()) return
        _playlistUrl.value = snapshot.playlistUrl
        _epgUrl.value = snapshot.epgUrl
        _playlistName.value = snapshot.playlistName
        _extraPlaylistUrls.value = snapshot.extraPlaylistUrls
        _extraEpgUrls.value = snapshot.extraEpgUrls
        saveInputs()
        refreshEpgSchedule()
        loadJob?.cancel()
        restoreJob?.cancel()
        _isLoading.value = false
        _error.value = null
        _guideError.value = null
        _playlist.value = snapshot.playlist
        clearGuideMemory()
        _guideRefreshTick.value += 1
        publishGuideStatus(_guideStatus.value.endsAtMs)
        if (snapshot.playlist != null) requestInitialGuideWindow()
    }

    /**
     * The shared tail of every source removal - the free lineup, the primary
     * playlist, one extra - so all of them behave identically to the viewer:
     * tap, reload, gone.
     *
     * Nothing left to load means the profile returns to its exact no-playlist
     * state rather than leaving the removed lineup's rows on screen as if the
     * source were still configured. Otherwise the reload is the feedback.
     */
    private fun afterSourceRemoval() {
        refreshEpgSchedule()
        if (effectiveLineupUrl().isBlank()) {
            restoreJob?.cancel()
            loadJob?.cancel()
            _playlist.value = null
            _guideChannelIds.value = emptySet()
            _guideItemsByChannelId.value = emptyMap()
            _pendingGuideChannelIds.value = emptySet()
            _error.value = null
            _guideRefreshTick.value += 1
        } else {
            load()
        }
    }

    /**
     * One prefs edit writes both source lists - never a half-installed state -
     * and then the flows every screen and the guide import reads.
     */
    private fun writeSources(extraPlaylistUrls: String, extraEpgUrls: String) {
        _extraPlaylistUrls.value = extraPlaylistUrls
        _extraEpgUrls.value = extraEpgUrls
        saveInputs()
        refreshEpgSchedule()
    }

    private fun refreshEpgSchedule() {
        runCatching { EpgRefreshScheduler.schedule(app) }
    }

    /** `<url>|<name>` extras, trimmed, blanks dropped, disabled removed, in source order. */
    private fun extraPlaylistEntries(): List<Pair<String, String?>> =
        IptvSetupRules.effectiveExtraEntries(
            raw = _extraPlaylistUrls.value,
            disabledUrls = _disabledSourceUrls.value,
            sourceOrder = _sourceOrder.value
        )

    private fun enabledPrimaryPlaylistUrl(): String {
        val primary = _playlistUrl.value.trim()
        if (primary.isEmpty()) return ""
        return if (IptvSetupRules.isDisabled(primary, _disabledSourceUrls.value)) "" else primary
    }

    /**
     * The URL a load should read.
     *
     * A profile can own extras WITHOUT a primary playlist - that is the shape of
     * a free-lineup install - and the playlist slot stays empty on purpose, so
     * the primary is borrowed from the first extra for LOADING only. Nothing is
     * ever written back to `playlist_url`.
     */
    private fun effectiveLineupUrl(): String =
        enabledPrimaryPlaylistUrl().ifBlank {
            extraPlaylistEntries().firstOrNull()?.first.orEmpty()
        }

    /** The name to load under: the typed one, else the first extra's label. */
    private fun lineupLoadName(): String? {
        val typed = _playlistName.value.trim()
        if (typed.isNotEmpty()) return typed
        if (enabledPrimaryPlaylistUrl().isNotBlank()) return null
        return extraPlaylistEntries().firstOrNull()?.second ?: FreeLineup.NAME
    }

    /**
     * One extra source's channels, ids prefixed with the source's hash so two
     * providers that both emit "channel_1" cannot collide (dedupe + EPG keys).
     *
     * ONE rule, used by every merge: the guide's, the extras-only lineup's and
     * (in the hub's own copy) the Sports Hub's, so a channel a card names is the
     * channel the guide would have launched.
     */
    private fun namespacedExtraChannels(
        url: String,
        channels: List<IptvChannel>
    ): List<IptvChannel> {
        val ns = (url.hashCode().toUInt() and 0xFFFFFFu).toString(16)
        return channels.map { channel ->
            if (channel.id.isBlank()) channel else channel.copy(id = "x$ns:${channel.id}")
        }
    }

    private val _channelOverrides = MutableStateFlow(ChannelOverrides.load(guidePrefs))

    /** F6: per-profile channel overrides (rename/renumber/logo/order). */
    val channelOverrides: StateFlow<ChannelOverrides> = _channelOverrides.asStateFlow()

    private val _playlist = MutableStateFlow<IptvPlaylist?>(null)

    /**
     * The playlist the guide paints: the loaded playlist with this profile's
     * channel overrides, channel order and F4 fallback numbers applied. The
     * internal base playlist used for guide matching stays untouched.
     */
    val playlist: StateFlow<IptvPlaylist?> = combine(_playlist, _channelOverrides) { p, overrides ->
        p?.let { applyOverridesForProfile(it, overrides) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /**
     * Whether a guide import is running - a MIRROR of [GuideImportProgress.isRunning],
     * never a fact of its own.
     *
     * It used to be the fact: this ViewModel set it at the start of its own pass
     * and cleared it at the end, while the numbers the screens show come from
     * [GuideImportProgress]. The two could disagree - a pass opened by another
     * instance, or a stopped pass's `finally` clearing a newer one's line, left
     * the setup screen saying IMPORTING… with no progress behind it, or refusing
     * LOAD with a bare "EPG import is in progress" line. Now there is one fact,
     * and this is it echoed: written from [GuideImportProgress] at both ends of a
     * pass this ViewModel runs, and kept in step by [observeGuideImportPass] for a
     * pass it did not start.
     */
    private val _isImportingGuide = MutableStateFlow(GuideImportProgress.isRunning)
    val isImportingGuide: StateFlow<Boolean> = _isImportingGuide.asStateFlow()

    /**
     * How far the guide import has got, for the setup screen's status line.
     * Null whenever nothing is importing — see [GuideImportProgress].
     */
    val guideImport: StateFlow<GuideImportState?> = GuideImportProgress.state

    private val _guideStatus = MutableStateFlow(GuideRefreshStatus())

    /**
     * Whether this profile's guide is being kept fresh: which source last
     * imported and when, and whether the background refresh has given up (see
     * [GuideRefreshStatus]).
     *
     * Republished on every entry check and after every import pass — the two
     * moments the answer can change. A background pass that runs while no
     * screen is open is picked up by the next entry, which is exactly when a
     * viewer could read it.
     */
    internal val guideStatus: StateFlow<GuideRefreshStatus> = _guideStatus.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _guideError = MutableStateFlow<String?>(null)
    val guideError: StateFlow<String?> = _guideError.asStateFlow()

    private val _hiddenChannelIds = MutableStateFlow(
        prefs.getStringSet(KEY_HIDDEN_CHANNEL_IDS, emptySet()).orEmpty().toSet()
    )
    val hiddenChannelIds: StateFlow<Set<String>> = _hiddenChannelIds.asStateFlow()

    /**
     * Re-reads the hidden set when it changes on disk. The sync applier writes
     * this key straight from the cloud, and without a listener the ViewModel
     * keeps the set it was constructed with — so a synced hide never shows up,
     * and the next local edit saves that stale set back and pushes it, which
     * erases the hidden channels on the other device too.
     */
    private val hiddenIdsPrefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != KEY_HIDDEN_CHANNEL_IDS) return@OnSharedPreferenceChangeListener
            val stored = prefs.getStringSet(KEY_HIDDEN_CHANNEL_IDS, emptySet()).orEmpty().toSet()
            if (stored != _hiddenChannelIds.value) _hiddenChannelIds.value = stored
        }

    /** Store the listener is bound to; re-bound when the profile changes. */
    private var hiddenIdsPrefs: SharedPreferences? = null

    private fun observeHiddenChannelIdsPref() {
        val current = prefs
        if (hiddenIdsPrefs === current) return
        hiddenIdsPrefs?.unregisterOnSharedPreferenceChangeListener(hiddenIdsPrefListener)
        current.registerOnSharedPreferenceChangeListener(hiddenIdsPrefListener)
        hiddenIdsPrefs = current
    }

    override fun onCleared() {
        // The shared score poll is ref-counted: a ViewModel that goes away while
        // its grid is open must not leave the loop holding a consumer.
        stopLiveScores()
        repository.removeGuidePromotionListener(guidePromotionListener)
        hiddenIdsPrefs?.unregisterOnSharedPreferenceChangeListener(hiddenIdsPrefListener)
        hiddenIdsPrefs = null
        sourcePrefsBound?.unregisterOnSharedPreferenceChangeListener(sourcePrefListener)
        sourcePrefsBound = null
        sourceStatePrefsBound?.unregisterOnSharedPreferenceChangeListener(sourceStatePrefListener)
        sourceStatePrefsBound = null
        undoJob?.cancel()
        super.onCleared()
    }

    /** Past programs with playable DVR URLs for the selected channel. */
    private val _catchupPrograms = MutableStateFlow<List<com.kennyb1201.kbstream.data.iptv.CatchupProgram>>(emptyList())
    val catchupPrograms: StateFlow<List<com.kennyb1201.kbstream.data.iptv.CatchupProgram>> =
        _catchupPrograms.asStateFlow()

    /** True while a catch-up list is loading, so the dialog does not read the
     *  empty (cleared) list as "this channel has no catch-up". */
    private val _catchupLoading = MutableStateFlow(false)
    val catchupLoading: StateFlow<Boolean> = _catchupLoading.asStateFlow()

    /**
     * Why the last catch-up read failed, or null when it answered.
     *
     * A failed read used to publish an empty list and nothing else, so the
     * dialog's "no recent programs, try again after the EPG imports" spoke for
     * a provider that never answered - the fourth instance of failure-reads-as-
     * empty in this tree (Browse C4, Search C4, Library C4). The dialog prints
     * this instead, and the import advice is kept for a channel that really has
     * no history.
     */
    private val _catchupError = MutableStateFlow<String?>(null)
    val catchupError: StateFlow<String?> = _catchupError.asStateFlow()

    private var catchupJob: Job? = null

    /**
     * Bumped by every catch-up load. A cancelled load's `finally` still runs -
     * AFTER its replacement has set the flag true - so without this the old job
     * cleared the new one's loading flag and the dialog showed "No recent
     * programs available" until the real results landed (see HD-P2-7).
     */
    private var catchupGeneration = 0

    /**
     * Loads the catch-up (DVR) list for [channel]. An empty result means
     * the channel carries no catch-up attributes or has no EPG history —
     * the UI hides the section rather than showing dead entries.
     */
    fun loadCatchupPrograms(channel: IptvChannel) {
        catchupJob?.cancel()
        val generation = ++catchupGeneration
        // Drop the previous channel's list and flag the load: the dialog reads
        // this state the instant it opens, and leaving it populated flashed the
        // last channel's programs before the new ones landed.
        _catchupPrograms.value = emptyList()
        _catchupError.value = null
        _catchupLoading.value = true
        catchupJob = viewModelScope.launch {
            try {
                // Guide data may live under any of the configured EPG
                // sources; the first one that yields programs wins.
                var found: List<com.kennyb1201.kbstream.data.iptv.CatchupProgram> = emptyList()
                for (url in allEpgUrls()) {
                    val rows = repository.getRecentCatchupPrograms(
                        channel = channel,
                        epgUrl = url
                    )
                    if (rows.isNotEmpty()) {
                        found = rows
                        break
                    }
                }
                // The LIST is generation-guarded too, not just the spinner: the
                // reason the generation exists is that a superseded job still
                // reaches its own resume points, and an unguarded write here put
                // channel A's DVR programs in channel B's dialog.
                if (generation == catchupGeneration) _catchupPrograms.value = found
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Log.w(TAG, "CATCHUP LOAD FAILED channel=${channel.id}: ${t.message}")
                if (generation == catchupGeneration) {
                    _catchupPrograms.value = emptyList()
                    // The dialog's empty state has to be able to tell this apart
                    // from a channel with no DVR history: "wait for the EPG to
                    // import" is the wrong advice for a provider that failed.
                    _catchupError.value = CATCHUP_FAILED_LABEL
                }
            } finally {
                // Only the CURRENT load may clear the flag (see
                // [catchupGeneration]).
                if (generation == catchupGeneration) _catchupLoading.value = false
            }
        }
    }

    private val _guideRefreshTick = MutableStateFlow(0)

    // Bumped by the periodic now/next refresh WHEN that refresh has to go back
    // to the database. It is part of the query request (so a clock refresh can
    // never be conflated away by distinctUntilChanged) but deliberately NOT part
    // of the guide source key: the loaded programs are still valid, only "now"
    // moved. A tick the loaded programs can answer in memory leaves the request
    // untouched, so distinctUntilChanged() conflates it away and nothing runs.
    private val _guideClockTick = MutableStateFlow(0)

    // Persistent "already requested/cached" set. NEVER fed into combine() below —
    // that was the bug. Only clearGuideMemory() resets this, and it does so without
    // being observed by the flow that reads it, so resetting it can't self-trigger
    // a cancel-and-restart loop.
    private val _guideChannelIds = MutableStateFlow<Set<String>>(emptySet())

    // The actual combine() trigger: just the newly-queued batch for this request.
    // Cleared back to emptySet() only after a successful merge, not as a side
    // effect of clearing the cache above.
    private val _pendingGuideChannelIds = MutableStateFlow<Set<String>>(emptySet())

    private val _guideItemsByChannelId =
        MutableStateFlow<Map<String, IptvChannelWithEpg>>(emptyMap())

    private var loadedGuideSourceKey: String? = null

    /**
     * Channels whose loaded programs have run out and whose re-query already
     * came back with nothing better.
     *
     * A provider whose listing stops at midnight leaves every channel in that
     * state for hours, and asking again on the clock's cadence is exactly the
     * cost [bumpGuideClock] exists to remove. A channel leaves this set as soon
     * as its rows can answer the clock again - a fresh import clears the set,
     * and a re-query that lands with a longer listing drops out of it by itself.
     */
    private var exhaustedGuideChannelIds: Set<String> = emptySet()

    /**
     * [guideWindowFingerprint] of the playlist slice the loaded guide was built
     * from, so a playlist refresh that changed nothing guide-relevant can keep
     * what is already on screen instead of re-querying every program batch.
     */
    private var loadedGuideFingerprint: String? = null
    private var loadJob: Job? = null

    /**
     * The ONE guide import, whichever path started it.
     *
     * Both launch sites - the IMPORT EPG button and the entry auto-refresh -
     * go through [launchGuideImport], which is what makes "IMPORT EPG always
     * stops the running import" true for an auto-refresh import too. It used to
     * be two handles: the button cancelled its own private one while the entry
     * import ran on `refreshJob`, so a stuck auto-import could not be cancelled
     * from the button at all - the manual import merely joined it through
     * [IptvRepository]'s coalescing and sat at the same 0 programs.
     */
    private var guideImportJob: Job? = null

    /**
     * [GuideImportProgress]'s id for the pass [guideImportJob] is running, so
     * Cancel and the pass's own `finally` can both speak about it without either
     * one clobbering a newer pass's status line (see
     * [GuideImportProgress.finish]).
     */
    private var guideImportPassId: Long = 0L

    private var refreshJob: Job? = null

    /**
     * The cached-playlist restore in flight.
     *
     * It used to be an anonymous launch, so a profile switch could not cancel
     * it: the old profile's restore then applied its lineup over the new
     * profile's cleared state (the guide showing the previous profile's
     * channels), refreshed against the new profile's prefs, and cleared the
     * spinner while the new restore was still running. Named like its
     * siblings, and cancelled with them, so `loadJob`/`guideImportJob`/
     * `refreshJob` are no longer the only jobs the switch knows about.
     */
    private var restoreJob: Job? = null

    /**
     * Aborts a source that stops sending data, so a wedged download is a visible
     * error in three minutes rather than twenty minutes at "0 programs" (see
     * [EpgImportWatchdog]).
     */
    private val epgImportWatchdog = EpgImportWatchdog()

    private val playlistOnlyLineup: StateFlow<List<IptvChannelWithEpg>> = combine(
        _playlist,
        _channelOverrides
    ) { currentPlaylist, overrides ->
        currentPlaylist?.let { applyOverridesForProfile(it, overrides) }
    }
        .map { currentPlaylist ->
            currentPlaylist?.let(::buildPlaylistOnlyLineup).orEmpty()
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            emptyList()
        )

    // flatMapLatest is still a @ExperimentalCoroutinesApi API; opting in here
    // rather than at file scope keeps the acceptance to this one property.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val lineupSource: StateFlow<List<IptvChannelWithEpg>> = combine(
        combine(
            _playlist,
            _epgUrl,
            _extraEpgUrls
        ) { playlist, epgUrl, extraEpgRaw ->
            // Pair the playlist with its guide-source list (primary first,
            // then extras). Inner combine's typed overload handles 3 flows;
            // the outer one would exceed the 5-flow typed limit otherwise.
            val guideUrls = (epgUrl.trim().takeIf(String::isNotEmpty)
                ?.let(::listOf).orEmpty() +
                extraEpgRaw.split('\n', ';')
                    .mapNotNull { it.trim().takeIf(String::isNotEmpty) })
                .distinct()
            playlist to guideUrls
        },
        _guideRefreshTick,
        _pendingGuideChannelIds,
        _guideClockTick,
        _channelOverrides
    ) { playlistAndGuides, refreshTick, channelIds, clockTick, overrides ->
        val (basePlaylist, guideUrls) = playlistAndGuides
        val currentPlaylist = basePlaylist?.let { applyOverridesForProfile(it, overrides) }
        GuideRequest(
            playlist = currentPlaylist,
            guideUrls = guideUrls,
            refreshTick = refreshTick,
            clockTick = clockTick,
            channelIds = channelIds
        )
    }
        // The request carries more than the query reads: _playlist changes for
        // reasons that cannot move a single program row (a logo URL, a
        // channel outside the guide window), and the import flag used to flip
        // twice per EPG import — each flip canceling and re-running the whole
        // lineup query for identical data. The refresh and clock ticks stay
        // explicit request inputs, so real refreshes still land.
        .distinctUntilChanged()
        .flatMapLatest { request ->
        val currentPlaylist = request.playlist

        when {
            currentPlaylist == null -> flowOf(emptyList())
            request.guideUrls.isEmpty() -> flowOf(emptyList())
            request.channelIds.isEmpty() -> flowOf(emptyList())
            // NOTE: no isImportingGuide guard here. While a stale-EPG
            // background refresh runs, the previous import's programs are
            // still in the DB — blanking the lineup for the whole import made
            // the guide show "no program data" for minutes on entry (it only
            // recovered when the import finished). Query the cached data
            // right away; importGuideInternal() bumps the refresh tick when
            // done, which re-runs this query against the fresh import.
            // A guide read can lose its database mid-query: the guide file is
            // per-profile and its instance is retired across a profile change
            // (see data/db/DatabaseSwapRetry.kt). Retrying HERE, inside the
            // request, re-runs the query through a freshly resolved DAO and
            // keeps this flow alive. Without it the exception took the whole
            // lineup flow down — and the lineup flow is what the guide screen
            // shows, so it stayed empty for the rest of the screen's life.
            else -> observeGuideRequest(currentPlaylist, request)
                .retryOnDatabaseSwap { attempt, error ->
                    Log.w(
                        TAG,
                        "GUIDE QUERY RETRY $attempt after database swap",
                        error
                    )
                }
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        emptyList()
    )

    val allChannels: StateFlow<List<IptvChannelWithEpg>> = combine(
        playlistOnlyLineup,
        _guideItemsByChannelId
    ) { playlistOnly, guideByChannelId ->
        mergePlaylistWithGuide(playlistOnly, guideByChannelId)
    }.flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            emptyList()
        )

    val visibleChannels: StateFlow<List<IptvChannelWithEpg>> = combine(
        allChannels,
        _hiddenChannelIds
    ) { channels, hiddenIds ->
        val base =
            if (hiddenIds.isEmpty()) channels else channels.filterNot { it.channel.id in hiddenIds }
        kidsFilterChannels(base)
    }.flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            emptyList()
        )

    /**
     * Channel ids whose guide row has already been RESOLVED by a lineup
     * query — the keys of the guide cache above.
     *
     * A channel missing from here has simply not been queried yet: the
     * guide window only covers the channels the user has actually scrolled
     * past, so every group switch swaps in a screenful of channels whose
     * EPG is still on its way. That is a different state from a resolved
     * channel that matched no XMLTV channel at all, and the guide must not
     * confuse the two — without the distinction the new group rendered a
     * false "No program data" on every row for the second the first query
     * for it took to land. The UI renders the first state as a quiet
     * loading placeholder and only the second as "No program data".
     */
    val resolvedGuideChannelIds: StateFlow<Set<String>> = _guideItemsByChannelId
        .map { it.keys }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptySet())

    /**
     * The guide rows resolved so far, keyed by playlist channel id: the guide's
     * visible rows plus anything [updateGuideChannels] has been asked for.
     *
     * Read by the search overlay so a channel hit can say what is on now and
     * next before it is opened, and without a second query - the rows the
     * search asked for are already the ones the guide loaded.
     */
    val loadedGuideItems: StateFlow<Map<String, IptvChannelWithEpg>> =
        _guideItemsByChannelId.asStateFlow()

    /**
     * The timeline grid's programs: playlist channel id -> every program of that
     * channel the grid has read, merged across windows.
     *
     * Separate from [loadedGuideItems], which carries only now/next/upcoming for
     * the list's rows. The grid draws a six-hour window at real widths, so it
     * needs the whole span, and it keeps what it already has when the window
     * slides (F1c): a time move reads only the newly exposed part and never
     * flashes a row back to its loading state.
     *
     * Every channel a window read asked for gets an entry, even an empty one
     * (F2a), so a missing key means "never read" and an empty list means "read,
     * and this window holds nothing". The rows read that difference to stop
     * calling a finished-empty channel loading forever.
     */
    private val _gridPrograms =
        MutableStateFlow<Map<String, List<GridProgram>>>(emptyMap())
    internal val gridPrograms: StateFlow<Map<String, List<GridProgram>>> =
        _gridPrograms.asStateFlow()

    /**
     * How many times [gridPrograms] has been republished.
     *
     * The grids derive their row models in a `remember`, and keying that on the
     * map meant every merge structurally compared a five-figure map (same size,
     * so every entry) just to decide whether to re-derive - on the main thread,
     * under composition. A counter answers the same question in one Int compare.
     * It only moves when a merge actually produced a new map, so an answer that
     * changed nothing does not re-derive either.
     */
    private val _gridProgramsVersion = MutableStateFlow(0)
    internal val gridProgramsVersion: StateFlow<Int> =
        _gridProgramsVersion.asStateFlow()

    /** Publishes a merged grid map and stamps it, in that order. */
    private fun publishGridPrograms(next: Map<String, List<GridProgram>>) {
        // [mergeWindowAnswer] hands back the same map when it merged nothing;
        // re-stamping that would re-derive every row for no change.
        if (next === _gridPrograms.value) return
        _gridPrograms.value = next
        _gridProgramsVersion.value = _gridProgramsVersion.value + 1
    }

    /**
     * Channels whose grid window is being read right now.
     *
     * A row that is in here AND has no programs yet renders as loading; a row
     * that is in here with programs already on screen keeps drawing them (that
     * is the slide, not a reload).
     */
    private val _gridLoadingChannelIds = MutableStateFlow<Set<String>>(emptySet())
    internal val gridLoadingChannelIds: StateFlow<Set<String>> =
        _gridLoadingChannelIds.asStateFlow()

    /**
     * `(channel, windowStart, windowEnd)` triples already read. Bounded: a long
     * session that pages the axis for hours forgets the oldest keys rather than
     * growing an unbounded set (a re-read costs one query and is still correct).
     *
     * A key goes in only after its read ANSWERS (see [requestGuideGridWindow]):
     * a read that threw is not an answer, so that window is read again on the
     * next request instead of leaving a row of gaps that never heals.
     */
    private val gridWindowReads = LinkedHashSet<String>()

    /** Batch D: the last grid window request, for an in-place re-read on promotion. */
    private data class GuideGridRequestState(
        val channelIds: List<String>,
        val windowStart: Long,
        val windowEnd: Long,
        val perChannelLimit: Int
    )

    private var lastGuideGridRequest: GuideGridRequestState? = null

    /** Batch E: persisted last painted grid window (paint accelerator only). */
    private val gridPaintCache = GuideGridPaintCache(
        java.io.File(app.filesDir, GuideGridPaintCacheRules.FILE_NAME)
    )
    @Volatile
    private var persistedGridPaint: GuideGridPaintSnapshot? = null
    @Volatile
    private var gridPaintCacheLoaded = false
    private var lastHandledGuideRevision =
        com.kennyb1201.kbstream.data.iptv.GuideRevision.total()

    /**
     * Batch D: tells the open guide screen a guide import promoted fresh rows
     * (in-app or the background worker, both on the shared repository). The
     * UI refresh runs on the main dispatcher and never moves focus or axis.
     */
    private val guidePromotionListener: () -> Unit = {
        viewModelScope.launch {
            // An in-app pass refreshes rows itself when importGuideInternal
            // returns; the listener covers the background worker's promotion.
            if (guideImportJob?.isActive == true) return@launch
            onGuidePromotionLanded()
        }
    }

    /**
     * The playlist [guideChannelIndex] was built from, and the map itself.
     *
     * Spec 2026-11-18, Guide/Sports F2. Resolving a window's ids used to be
     * `playlist.channels.firstOrNull { it.id == id }` per requested id, in the
     * caller's own body - i.e. on Main, once per visible-index change during a
     * fling, over playlists that run to five figures. The grid's already-read set
     * makes the repeats cheap AFTER that filter; the filter itself re-ran every
     * time.
     *
     * Keyed on the playlist's IDENTITY: the list is an immutable data class and
     * every mutation (a reload, a merge, an import) replaces the instance, so
     * identity is a sufficient version. Built lazily on the first window after a
     * change, never per request.
     */
    private var guideIndexSource: IptvPlaylist? = null
    private var guideChannelIndex: Map<String, IptvChannel> = emptyMap()

    /**
     * Entry-key fingerprints, computed once per immutable playlist instance.
     *
     * These used to allocate a list/joinToString per channel over a 19k
     * lineup on the main thread on every guide open - the biggest part of the
     * field `sidebarCompose=9744ms` and the +100MB entry heap churn.
     */
    private var guideFingerprintSource: IptvPlaylist? = null
    private var guideMatchFingerprintCache: String = ""
    private var guideIdFingerprintCache: String = ""

    @Synchronized
    private fun playlistMatchFingerprintFor(playlist: IptvPlaylist): String {
        if (guideFingerprintSource === playlist) return guideMatchFingerprintCache
        val match = GuideMatchKey.playlistMatchFingerprint(playlist.channels)
        val ids = GuideMatchKey.playlistFingerprint(playlist.channels.map { it.id })
        guideFingerprintSource = playlist
        guideMatchFingerprintCache = match
        guideIdFingerprintCache = ids
        return match
    }

    @Synchronized
    private fun playlistIdFingerprintFor(playlist: IptvPlaylist): String {
        if (guideFingerprintSource !== playlist) playlistMatchFingerprintFor(playlist)
        return guideIdFingerprintCache
    }

    /**
     * Reads the grid window for [channelIds] (the rows on screen plus a page of
     * lookahead), skipping any (channel, window) pair already read.
     *
     * One call per visible page, not per channel: the repository resolves the
     * guide matches for the batch and reads it in chunks of
     * `PROGRAM_QUERY_BATCH_SIZE` channel ids, so the grid's parallelism is row
     * paging and the EPG query budget is the list's own (F1a, F1d).
     */
    /**
     * [playlist]'s channels by id, built once per playlist instance (F2).
     *
     * `@Synchronized` because the map is replaced, not mutated: a window request
     * on the main thread and a later one can both arrive while it is being built,
     * and a half-filled map would drop a row from a window.
     */
    @Synchronized
    private fun channelIndexFor(playlist: IptvPlaylist): Map<String, IptvChannel> {
        if (guideIndexSource === playlist) return guideChannelIndex
        val built = HashMap<String, IptvChannel>(playlist.channels.size * 2)
        playlist.channels.forEach { channel ->
            if (channel.id !in built) built[channel.id] = channel
        }
        guideIndexSource = playlist
        guideChannelIndex = built
        return built
    }

    /**
     * F1.1 (spec 2026-12-17): the guide's head request starts at intent,
     * before the grid composable builds rows and calls back. The ViewModel
     * computes the now-anchored entry window, entry-group channels and the
     * eight-channel head, then asks for the cache-only head read immediately.
     * Existing gridWindowReads keys dedupe the grid's later request.
     */
    fun onGuideEntryIntent(entryGroup: String? = null) {
        if (guideEntryIntentStarted) return
        guideEntryIntentStarted = true
        guideEntryRequestSeq += 1
        val requestId = "guide-entry-$guideEntryRequestSeq"
        GuideEntryTrace.attachRequest(requestId)
        GuideEntryTrace.markIntent()
        val prep = CompletableDeferred<Unit>()
        guideEntryPrepGate = prep
        guideEntryPrepPending = true
        viewModelScope.launch {
            try {
                val current = _playlist.value
                if (current != null) {
                    GuideEntryTrace.markElapsed("playlistWait")
                    withContext(Dispatchers.Default) {
                        requestGuideEntryWindowFor(current, entryGroup, requestId)
                    }
                } else {
                    val playlist = _playlist.first { it != null } ?: return@launch
                    GuideEntryTrace.markElapsed("playlistWait")
                    withContext(Dispatchers.Default) {
                        requestGuideEntryWindowFor(playlist, entryGroup, requestId)
                    }
                }
            } finally {
                guideEntryPrepPending = false
                prep.complete(Unit)
            }
        }
    }

    private var guideEntryIntentStarted = false
    private var guideEntryRequestSeq = 0
    @Volatile
    private var guideEntryPrepPending = false
    @Volatile
    private var guideEntryPrepGate: CompletableDeferred<Unit>? = null

    /** A key is in [gridWindowInFlight] from request launch until its chunk settles. */
    private val gridWindowInFlight = HashSet<String>()

    private fun readGuideEntryGroup(): String? {
        val app = getApplication<Application>()
        val file = Prefs.file(
            app,
            com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                app,
                "iptv_guide_preferences"
            )
        )
        return file.getString("last_group", null)
    }

    private fun requestGuideEntryWindowFor(
        playlist: IptvPlaylist,
        entryGroup: String?,
        entryRequestId: String
    ) {
        val window = GridWindow.opening(System.currentTimeMillis())
        val hidden = _hiddenChannelIds.value
        val group = entryGroup?.trim()?.takeIf { it.isNotEmpty() } ?: readGuideEntryGroup()
        val groupFilter = group?.takeIf { it != GRID_GROUP_ALL && it !in GRID_PINNED_GROUPS }
        val channels = playlist.channels.asSequence()
            .filter { it.id !in hidden }
            .filter { channel ->
                groupFilter == null || channel.groupTitle?.trim() == groupFilter
            }
            .distinctBy { it.id }
            .take(MAX_GUIDE_CHANNELS_PER_REQUEST)
            .map { it.id }
            .toList()
        GuideEntryTrace.markElapsed("channelFilter")
        // Batch E: paint the persisted snapshot for this exact profile/group/
        // hour/revision before the normal revalidation path asks the database.
        paintPersistedGridForEntry(
            playlist = playlist,
            entryGroup = group,
            window = window,
            entryChannelIds = channels,
            entryRequestId = entryRequestId
        )
        val headIds = GuideEntryFirstPaint.split(channels).first
        if (headIds.isEmpty()) return
        requestGuideGridWindow(
            channelIds = headIds,
            windowStart = window.startUtcMillis,
            windowEnd = window.endUtcMillis,
            perChannelLimit = GuideGrid.PER_CHANNEL_LIMIT,
            headOnly = true,
            entryRequestId = entryRequestId
        )
    }

    /**
     * A grid request that arrives while the intent prep is still loading the
     * persisted paint must wait for it, so cached rows always publish before the
     * database query and the grid's later request dedupes.
     */
    private fun deferGuideGridWindowUntilEntryPrep(
        entryRequestId: String?,
        channelIds: List<String>,
        windowStart: Long,
        windowEnd: Long,
        perChannelLimit: Int,
        headOnly: Boolean
    ): Boolean {
        if (entryRequestId != null || !guideEntryPrepPending) return false
        val prepGate = guideEntryPrepGate ?: return false
        viewModelScope.launch {
            prepGate.await()
            requestGuideGridWindow(
                channelIds = channelIds,
                windowStart = windowStart,
                windowEnd = windowEnd,
                perChannelLimit = perChannelLimit,
                headOnly = headOnly,
                entryRequestId = entryRequestId
            )
        }
        return true
    }

    fun requestGuideGridWindow(
        channelIds: List<String>,
        windowStart: Long,
        windowEnd: Long,
        /**
         * Programs a channel may contribute, at most (F3c). The grids pass
         * `GuideGrid.programsPerWindow` so a wider window asks for what its
         * span holds; the default is the fixed six-hour span's own cap.
         */
        perChannelLimit: Int = GuideGrid.PER_CHANNEL_LIMIT,
        /** F1.1: intent head read - cached-only head, then its own fill, no tail. */
        headOnly: Boolean = false,
        /** F4: entry request identity (head -> fill), null for grid/scroll reads. */
        entryRequestId: String? = null
    ) {
        val playlist = _playlist.value ?: return
        if (channelIds.isEmpty() || windowEnd <= windowStart) return
        if (deferGuideGridWindowUntilEntryPrep(entryRequestId, channelIds, windowStart, windowEnd, perChannelLimit, headOnly)) return

        val hiddenIds = _hiddenChannelIds.value
        // A map lookup per id, not a scan per id (F2). The map keeps the FIRST
        // channel per id, exactly the row `firstOrNull` used to answer with, so
        // a playlist that names an id twice still resolves to the same row.
        val byId = channelIndexFor(playlist)
        GuideEntryTrace.markElapsed("indexBuild")
        val wanted = channelIds.asSequence()
            .distinct()
            .mapNotNull { id -> byId[id] }
            .filter { it.id !in hiddenIds }
            .take(MAX_GUIDE_CHANNELS_PER_REQUEST)
            .toList()
        if (wanted.isEmpty()) return
        // Batch D: remember the current grid window/rows so an import
        // promotion can re-read them in place instead of clearing them.
        lastGuideGridRequest = GuideGridRequestState(
            channelIds = wanted.map { it.id },
            windowStart = windowStart,
            windowEnd = windowEnd,
            perChannelLimit = perChannelLimit
        )

        val missing = wanted.filter { channel ->
            val key = gridWindowKey(channel.id, windowStart, windowEnd)
            key !in gridWindowReads && synchronized(gridWindowInFlight) { key !in gridWindowInFlight }
        }
        if (missing.isEmpty()) return

        val missingIds = missing.map { it.id }.toSet()
        val missingKeys = missing.map { channel ->
            gridWindowKey(channel.id, windowStart, windowEnd)
        }.toSet()
        synchronized(gridWindowInFlight) { gridWindowInFlight.addAll(missingKeys) }
        // Compose -> the request going out: this is where the grid's own row
        // build sits, and on the 0.9.694 paste it was the half of the entry the
        // window read could not account for (see GuideEntryTrace).
        com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markIntentElapsed()
        com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markRequestElapsed()
        _gridLoadingChannelIds.value = _gridLoadingChannelIds.value + missingIds

        viewModelScope.launch {
          var staleRevisionRead = false
          try {
            // The viewport's rows answer and are published BEFORE the rest is
            // asked for (spec 2026-12-09, F1: "interactive first paint with
            // viewport rows, remainder behind"). One read for every requested
            // channel published only when the LAST of them answered, so the rows
            // above the fold waited on the slowest channel's query and resolve -
            // `query=3.5s` and `grid=2.6s` on the 18:02 paste, for rows whose
            // programs were already in the database. The same work now happens in
            // the order the viewer waits for it: head chunk, publish, tail chunk,
            // publish. A request no bigger than a head is one chunk, exactly as
            // before.
            val byIdNow = missing.associateBy { it.id }
            val (headIds, restIds) = GuideEntryFirstPaint.split(missing.map { it.id })
            // F3: every chunk files its verdicts under the FULL lineup's identity,
            // not the eight-channel slice it was handed - see
            // [IptvRepository.loadGuideGridWindow]'s playlistIdentity.
            val playlistIdentity = withContext(Dispatchers.Default) {
                playlistMatchFingerprintFor(playlist)
            }

            /**
             * One chunk's read and publish. Returns the ids it ANSWERED, or null
             * when the read threw (nothing was marked read, so the next request
             * asks again - the rule this block has always had).
             */
            suspend fun readChunk(
                chunkIds: List<String>,
                cachedOnly: Boolean,
                chunkName: String
            ): Set<String>? {
                if (chunkIds.isEmpty()) return emptySet()
                val chunk = chunkIds.mapNotNull { id -> byIdNow[id] }
                if (chunk.isEmpty()) return emptySet()
                val chunkKeyIds = chunk.map { it.id }.toSet()
                val revisionAtReadStart =
                    com.kennyb1201.kbstream.data.iptv.GuideRevision.total()

                val result = runCatching {
                    repository.loadGuideGridWindow(
                        playlist = playlist.copy(channels = chunk),
                        epgUrls = allEpgUrls(),
                        windowStart = windowStart,
                        windowEnd = windowEnd,
                        perChannelLimit = perChannelLimit,
                        cachedOnly = cachedOnly,
                        chunk = chunkName,
                        entryRequestId = if (chunkName == "tail") null else entryRequestId,
                        playlistIdentity = playlistIdentity
                    )
                }

                // F1: the (channel, window) keys are remembered only once the read
                // has ANSWERED. They used to be added here, before the launch, so a
                // read that threw marked itself read: for a channel with no
                // programs for that window yet the row stayed all gaps, and every
                // later onRequestWindow for it found nothing missing and returned
                // without reading. The only exits were the 4,096-key eviction or an
                // import's clearGuideGrid - i.e. a blank row that never healed.
                //
                // The criterion is SUCCESS, not a non-empty answer: a window that
                // legitimately holds no programs for a channel (no EPG data there)
                // has been read, and marking only non-empty answers would re-read
                // that window on every scroll instead.
                //
                // Each chunk marks only its OWN channels: a head that answers does
                // not speak for a tail that failed, so the tail is read again on
                // the next request exactly as an all-in-one read was.
                result.onSuccess { loaded ->
                    val answeredAt = android.os.SystemClock.elapsedRealtime()
                    // F2: a cache-only head read ANSWERS only the channels the
                    // match table already matched. The rest were not read at
                    // all, so they must not be marked read - the fill behind
                    // this read asks for them, and a scroll after it still can.
                    val answered = if (cachedOnly) loaded.keys.toSet() else chunkKeyIds
                    if (chunkName == "head") {
                        GuideEntryTrace.markHeadAnswered(loaded.keys.size, chunkIds.size)
                    }
                    val revisionChangedDuringRead =
                        com.kennyb1201.kbstream.data.iptv.GuideRevision.total() !=
                            revisionAtReadStart
                    if (revisionChangedDuringRead) staleRevisionRead = true
                    // Batch D: a read that crossed a promotion is not remembered
                    // as current; the promotion re-read below asks again.
                    if (!revisionChangedDuringRead) {
                        chunk.forEach {
                            if (it.id in answered) {
                                gridWindowReads += gridWindowKey(it.id, windowStart, windowEnd)
                            }
                        }
                    }
                    while (gridWindowReads.size > GRID_WINDOW_READ_MEMORY) {
                        val eldest = gridWindowReads.iterator()
                        eldest.next()
                        eldest.remove()
                    }

                    // Unchanged: a successful read merges over what the rows hold
                    // and never blanks them. A cache-only answer is PARTIAL, so
                    // only the channels it answered are published - the rest
                    // stay in the loading set (and out of "read, nothing here")
                    // until the fill behind this read answers them.
                    val publishedIds = if (cachedOnly) loaded.keys.toSet() else chunkKeyIds
                    publishGridPrograms(
                        mergeWindowAnswer(
                            existing = _gridPrograms.value,
                            requestedIds = publishedIds,
                            loaded = loaded,
                        )
                    )
                    if (!revisionChangedDuringRead) persistGridPaintSnapshot()
                    // F1.2 (spec 2026-12-17): answer -> StateFlow publish.
                    com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markStage(
                        "publish",
                        android.os.SystemClock.elapsedRealtime() - answeredAt,
                        chunk = chunkName,
                        entryRequestId = if (chunkName == "tail") null else entryRequestId
                    )
                    // The entry leg (spec 2026-11-15, guide grid entry F1): the first
                    // answer that carries programs is the first row on screen. A
                    // failed read never reaches here, so a dead read cannot be
                    // reported as a fast entry. Closed after publish so publish's
                    // stage is on the entry line (F1.2).
                    com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.onFirstRows(
                        channels = loaded.size,
                        programs = loaded.values.sumOf { it.size },
                        chunk = chunkName,
                        entryRequestId = if (chunkName == "tail") null else entryRequestId
                    )

                    Log.d(
                        TAG,
                        "GUIDE GRID window=$windowStart..$windowEnd channels=${chunk.size} " +
                            "answered=${loaded.size} rows=${loaded.values.sumOf { it.size }}"
                    )
                }

                // F2: a failed read gets its own line. The success line above is
                // identical for a failed read and a genuinely-empty window
                // (answered=0 rows=0), so a paste could not tell the two apart.
                // The failure is also NOTED in GuideTrace: the release APK has no
                // logcat and a TV has no way to read one, so COPY DIAGNOSTICS is
                // the only place this can be seen.
                result.onFailure { error ->
                    if (chunkName == "head") {
                        GuideEntryTrace.markHeadAnswered(0, chunkIds.size)
                    }
                    val reason =
                        Redaction.text(error.message)
                            .ifBlank { error.javaClass.simpleName }
                    val failedLine =
                        "GUIDE GRID window=$windowStart..$windowEnd read failed: $reason"

                    Log.w(TAG, failedLine)
                    GuideTrace.note(failedLine)

                    // Unchanged as well: the empty answer is merged over what the
                    // rows already hold (mergeWindowPrograms keeps existing rows),
                    // so a failed re-read can never blank a row. The keys stay
                    // UNMARKED, which is the whole fix - the next window request
                    // finds them missing and reads again.
                    publishGridPrograms(
                        mergeWindowAnswer(
                            existing = _gridPrograms.value,
                            requestedIds = chunkKeyIds,
                            loaded = emptyMap(),
                        )
                    )
                }

                // F2: the channels a cache-only head read could not answer stay
                // LOADING through the fill, so a row never flashes "no program
                // data" at a channel that simply was not resolved yet.
                val doneIds = if (cachedOnly && result.isSuccess) {
                    result.getOrNull()?.keys.orEmpty().toSet()
                } else {
                    chunkKeyIds
                }
                _gridLoadingChannelIds.value = _gridLoadingChannelIds.value - doneIds
                return if (result.isSuccess) doneIds else null
            }

            // F2 (spec 2026-12-10): the head answers from the match table and
            // nothing else - no snapshot build, no display-name index, no fuzzy
            // pass. Those were 2.1 s and 11.8 s of Kenny's 30 s entry, spent
            // before a single row could be drawn.
            val answeredByCachedHead = readChunk(headIds, cachedOnly = true, chunkName = "head")
            // F5.1 (spec 2026-12-17): the intent launch runs its own fill for
            // the head channels the cache-only pass could not answer. It no
            // longer waits for the grid to compose and re-request; the grid's
            // later request dedupes on gridWindowReads/in-flight keys.
            val fillIds = if (answeredByCachedHead == null) {
                headIds
            } else {
                headIds.filterNot { it in answeredByCachedHead }
            }
            if (headOnly) {
                if (fillIds.isNotEmpty()) {
                    readChunk(fillIds, cachedOnly = false, chunkName = "fill")
                }
                return@launch
            }
            // Whatever the table could not answer is filled in right behind the
            // first paint by the full read, then the tail follows. A failed head
            // read answers nothing, so the fill covers all of it.
            readChunk(fillIds, cachedOnly = false, chunkName = "fill")
            if (restIds.isNotEmpty()) {
                // Batch C: the tail beyond the first viewport waits for the
                // first painted frame instead of competing with the head. The
                // merge below never blanks rows already on screen, so scrolling
                // into the tail while it settles keeps painted rows painted.
                yield()
                delay(GUIDE_TAIL_PAINT_DEFER_MS)
                readChunk(restIds, cachedOnly = false, chunkName = "tail")
            }
          } finally {
            synchronized(gridWindowInFlight) { gridWindowInFlight.removeAll(missingKeys) }
            if (staleRevisionRead) refreshGuideGridAfterPromotion()
          }
        }
    }

    /**
     * Batch D: re-reads the open grid window in place after a promotion. The
     * rows on screen stay painted until the fresh answer merges over them
     * ([mergeWindowAnswer] never blanks); focus and the axis are untouched.
     */
    private fun refreshGuideGridAfterPromotion() {
        val state = lastGuideGridRequest ?: return
        if (_gridPrograms.value.isEmpty() && _gridLoadingChannelIds.value.isEmpty()) return
        gridWindowReads.clear()
        val ids = (state.channelIds + _gridPrograms.value.keys).distinct()
        if (ids.isEmpty()) return
        requestGuideGridWindow(
            channelIds = ids,
            windowStart = state.windowStart,
            windowEnd = state.windowEnd,
            perChannelLimit = state.perChannelLimit
        )
    }

    /**
     * Batch D: a fresh guide was promoted while this ViewModel lives. Keeps
     * the rows on screen (list items and grid programs), refreshes the list
     * request and re-reads the open grid window in place behind first paint.
     */
    private fun onGuidePromotionLanded() {
        val revision = com.kennyb1201.kbstream.data.iptv.GuideRevision.total()
        if (revision == lastHandledGuideRevision) return
        lastHandledGuideRevision = revision
        val playlist = _playlist.value ?: return
        val urls = allEpgUrls()
        clearGuideMemory(
            sourceKey = buildGuideSourceKey(
                playlist = playlist,
                guideUrls = urls,
                refreshTick = _guideRefreshTick.value + 1
            ),
            keepItems = true,
            keepGrid = true
        )
        _guideRefreshTick.value += 1
        requestInitialGuideWindow()
        refreshGuideGridAfterPromotion()
        scheduleEntryHeadPrewarm()
    }

    /**
     * Batch D: an entry-triggered import waits for the guide entry's first
     * painted rows (already in the stored guide, however stale) before opening
     * its download/write pass. Bounded so a blank guide or a viewer who never
     * opens the Guide still gets its refresh.
     */
    private suspend fun awaitGuideFirstPaintBeforeImport() {
        val graceStart = System.currentTimeMillis()
        while (
            !GuideEntryTrace.isEntryInFlight() &&
            System.currentTimeMillis() - graceStart < GUIDE_IMPORT_FIRST_PAINT_GRACE_MS
        ) {
            delay(GUIDE_IMPORT_FIRST_PAINT_POLL_MS)
        }
        val waitStart = System.currentTimeMillis()
        while (
            GuideEntryTrace.isEntryInFlight() &&
            System.currentTimeMillis() - waitStart < GUIDE_IMPORT_FIRST_PAINT_MAX_WAIT_MS
        ) {
            delay(GUIDE_IMPORT_FIRST_PAINT_POLL_MS)
        }
        delay(GUIDE_IMPORT_FIRST_PAINT_SETTLE_MS)
    }

    /**
     * Batch E: paints the persisted first-paint window if its key still
     * matches this profile, group, hour bucket and lineup/guide revision.
     * Revalidation is not skipped: the head/fill reads still go to the DB and
     * merge over these rows in place. A mismatch discards the cache.
     */
    private fun paintPersistedGridForEntry(
        playlist: IptvPlaylist,
        entryGroup: String?,
        window: GridWindow,
        entryChannelIds: List<String>,
        entryRequestId: String
    ) {
        if (entryChannelIds.isEmpty()) return
        val key = buildGuideGridPaintKey(
            playlist = playlist,
            entryGroup = entryGroup,
            windowStartUtcMillis = window.startUtcMillis
        )
        val snapshot = ensurePersistedGridPaintLoaded()
        if (!GuideGridPaintCacheRules.usable(
                snapshot = snapshot,
                currentKey = key,
                currentWindowStartUtcMillis = window.startUtcMillis,
                currentWindowEndUtcMillis = window.endUtcMillis
            )
        ) {
            if (snapshot != null) discardPersistedGridPaint()
            GuideEntryTrace.markFlag("paintCache=miss", "head", entryRequestId)
            return
        }
        val allowed = entryChannelIds.toHashSet()
        val cached = snapshot!!.programsByChannel
            .filterKeys { it in allowed }
            .mapValues { (channelId, programs) ->
                programs.map { program ->
                    if (program.channelKey == channelId) program
                    else program.copy(channelKey = channelId)
                }
            }
        if (cached.isEmpty()) {
            GuideEntryTrace.markFlag("paintCache=empty", "head", entryRequestId)
            return
        }
        publishGridPrograms(cached)
        GuideEntryTrace.markCachedPaint(
            channels = cached.size,
            programs = cached.values.sumOf { it.size },
            entryRequestId = entryRequestId
        )
    }

    @Synchronized
    private fun ensurePersistedGridPaintLoaded(): GuideGridPaintSnapshot? {
        if (!gridPaintCacheLoaded) {
            gridPaintCacheLoaded = true
            persistedGridPaint = runCatching { gridPaintCache.load() }.getOrNull()
        }
        return persistedGridPaint
    }

    private fun buildGuideGridPaintKey(
        playlist: IptvPlaylist,
        entryGroup: String?,
        windowStartUtcMillis: Long
    ): GuideGridPaintKey {
        val urls = allEpgUrls()
        val stamps = GuideSourceStamps.read(prefs)
        val lineage = playableGuideLineage(urls, stamps)
        val guideRevision = GuideGridPaintCacheRules.durableGuideRevision(
            epgUpdatedAt = prefs.getLong(KEY_EPG_UPDATED_AT, 0L),
            stamps = stamps
        )
        val lineupRevision = playlistIdFingerprintFor(playlist) +
            "|" + playlist.sourceUrl.orEmpty() +
            "|" + lineage
        val group = entryGroup?.trim()?.takeIf { it.isNotEmpty() }
            ?: readGuideEntryGroup()?.trim()?.takeIf { it.isNotEmpty() }
            ?: GRID_GROUP_ALL
        return GuideGridPaintCacheRules.key(
            profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage
                .activeProfileId(app).orEmpty(),
            group = group,
            windowStartUtcMillis = windowStartUtcMillis,
            lineupRevision = lineupRevision,
            guideRevision = guideRevision
        )
    }

    private fun playableGuideLineage(
        guideUrls: List<String>,
        stamps: Map<String, Long>
    ): String = buildString {
        // Guide files are named per profile/playlist, and hidden channels change
        // what a group paints; both belong in the revision half of the key.
        append(guideUrls.joinToString(",") { url -> "$url=${stamps[url] ?: 0L}" })
        append('|')
        append(GuideMatchKey.playlistFingerprint(_hiddenChannelIds.value.sorted()))
    }

    private fun persistGridPaintSnapshot() {
        val playlist = _playlist.value ?: return
        val request = lastGuideGridRequest ?: return
        val rows = _gridPrograms.value
        if (rows.isEmpty()) return
        val now = System.currentTimeMillis()
        val currentWindow = GridWindow.opening(now)
        // Only the hour-anchored opening window is reusable on entry; a paged
        // or old-hour window is not persisted under a live hour key.
        if (request.windowStart != currentWindow.startUtcMillis ||
            request.windowEnd != currentWindow.endUtcMillis
        ) {
            return
        }
        val snapshot = GuideGridPaintSnapshot(
            key = buildGuideGridPaintKey(
                playlist = playlist,
                entryGroup = readGuideEntryGroup(),
                windowStartUtcMillis = request.windowStart
            ),
            windowStartUtcMillis = request.windowStart,
            windowEndUtcMillis = request.windowEnd,
            nowAnchorUtcMillis = now,
            programsByChannel = rows
        )
        persistedGridPaint = snapshot
        gridPaintCacheLoaded = true
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { gridPaintCache.save(snapshot) }
        }
    }

    private fun discardPersistedGridPaint() {
        persistedGridPaint = null
        gridPaintCacheLoaded = true
        viewModelScope.launch(Dispatchers.IO) { runCatching { gridPaintCache.clear() } }
    }

    private fun gridWindowKey(channelId: String, windowStart: Long, windowEnd: Long): String =
        "$channelId|$windowStart|$windowEnd"

    /**
     * The live scores the grid draws (round-2 F9 / F3, F3m-c).
     *
     * Every game the SHARED feed holds, resolved once into the playlist channels
     * that carry it by the hub's own [SportsChannelMatcher] - the same tiers, the
     * same EPG rows as evidence, no second match anywhere in the app. The TV cell
     * and the phone cell both read this list through `scoreFor`, so the two
     * surfaces cannot show different scores for the same game.
     *
     * Games with no matched channel are dropped here rather than at the cell: a
     * score with no cell to sit on is work every recomposition would repeat.
     */
    private val _liveScores = MutableStateFlow<List<GuideScore>>(emptyList())

    /** Internal with its type: [GuideScore] is the shared rule's own model. */
    internal val liveScores: StateFlow<List<GuideScore>> = _liveScores.asStateFlow()

    private var liveScoresJob: Job? = null

    /**
     * Joins the shared score poll while a grid is on screen (F3a).
     *
     * Ref-counted in [LiveScoreFeed], so the TV guide and the phone guide share
     * one loop and one ESPN read however the viewer moves between them; leaving
     * the grid releases it, and nothing is polled while the list is showing.
     */
    internal fun startLiveScores() {
        if (liveScoresJob != null) return
        LiveScoreFeed.attach(app)
        liveScoresJob = viewModelScope.launch {
            // Re-matched on a NEW POLL, a new channel list, and a newly LOADED
            // grid window (spec audit 2026-11-18, Live TV L1).
            //
            // The old rule was "a scroll cannot multiply the match work", and
            // that intent is kept: the rows are still evidence, a pass still
            // reads whatever the grid has loaded, and this third input is the
            // program set's SHAPE (how many programs are loaded per channel),
            // not the scroll position - it changes when a page of programs
            // lands, which is a one-off per paging action. Leaving it out
            // entirely meant a window loaded after the last 30s tick carried no
            // scores for up to 30s even though the games were already in hand.
            combine(
                LiveScoreFeed.games,
                visibleChannels,
                _gridPrograms
                    .map { programs -> programs.entries.sumOf { it.value.size } }
                    .distinctUntilChanged()
            ) { games, channels, _ -> games to channels }
                .collectLatest { (games, channels) ->
                    _liveScores.value = resolveLiveScores(games, _gridPrograms.value, channels)
                }
        }
    }

    internal fun stopLiveScores() {
        if (liveScoresJob == null) return
        liveScoresJob?.cancel()
        liveScoresJob = null
        LiveScoreFeed.detach()
        _liveScores.value = emptyList()
    }

    /**
     * ENTRY-FOCUS F2c: whether the last thing the guide did was hand the viewer
     * to a player.
     *
     * The guide is torn down while a player is up and composed again on the way
     * back, so its entry effects cannot tell that return from a fresh guide open
     * on their own. This marker is the difference: the grid's entry grab must not
     * fire on it (the playback return owns that landing), and it may only fire
     * when the guide has just been opened.
     *
     * In memory on purpose. An activity-scoped ViewModel outlives the player, so
     * the marker survives exactly the trip it describes, with no disk write that
     * a crash could leave behind set.
     */
    private var guideLeftForPlayback = false

    /** Called wherever the guide hands off to a player. */
    internal fun noteGuideHandedOffToPlayer() {
        guideLeftForPlayback = true
    }

    /** Consumes the marker: true means this guide entry came back from a player. */
    internal fun consumeGuidePlaybackReturn(): Boolean {
        val was = guideLeftForPlayback
        guideLeftForPlayback = false
        return was
    }

    private suspend fun resolveLiveScores(
        games: List<SportsGame>,
        programsByChannel: Map<String, List<GridProgram>>,
        channels: List<IptvChannelWithEpg>,
    ): List<GuideScore> = withContext(Dispatchers.Default) {
        if (games.isEmpty() || channels.isEmpty()) return@withContext emptyList()
        val playlistChannels = channels.map { it.channel }
        // Built ONCE for the pass, exactly as the hub does it: the channel list
        // is fixed under the pass, and rebuilding a name index per game is what
        // made the hub's own loop slow (see SportsChannelMatcher.ChannelIndex).
        val channelById = playlistChannels.associateBy { it.id }
        val channelIndex = SportsChannelMatcher.ChannelIndex.of(playlistChannels)
        // The grid's own rows are the tier-1 evidence the hub would have had: a
        // program whose title names both teams IS the game being on that channel.
        val programs = programsByChannel.flatMap { (channelId, rows) ->
            rows.map { program ->
                MatcherProgram(
                    channelId = channelId,
                    title = program.title,
                    startMs = program.startUtcMillis,
                    endMs = program.endUtcMillis,
                    description = program.description,
                )
            }
        }
        games.mapNotNull { game ->
            val line = gameScoreLine(game) ?: return@mapNotNull null
            val matched = SportsChannelMatcher.matches(
                game = game,
                channels = playlistChannels,
                programs = programs,
                channelById = channelById,
                channelIndex = channelIndex,
            ).mapTo(HashSet()) { it.id }
            matched.takeIf { it.isNotEmpty() }?.let { ids ->
                GuideScore(
                    channelIds = ids,
                    startUtcMillis = game.dateMs,
                    line = line,
                    live = game.state == GameState.LIVE,
                )
            }
        }
    }

    /**
     * The right edge of the timeline grid: the end of the newest program the
     * guide has imported. Null when there is none (no guide, or an empty one) -
     * the grid then simply has no page limit to apply.
     */
    suspend fun guideScheduleEndUtcMillis(): Long? =
        runCatching { repository.newestGuideProgramEndMs() }.getOrNull()

    /** Drops the grid's reads, e.g. after a guide import replaced the programs. */
    private fun clearGuideGrid() {
        publishGridPrograms(emptyMap())
        _gridLoadingChannelIds.value = emptySet()
        gridWindowReads.clear()
        // Batch E: hard guide/profile resets discard the persisted paint too.
        persistedGridPaint = null
        gridPaintCacheLoaded = true
        viewModelScope.launch(Dispatchers.IO) { runCatching { gridPaintCache.clear() } }
    }

    /**
     * Kids Mode Live TV filter (profile toggle "Kid-safe Live TV"). An
     * M3U guide can't be rated, so when the active kids profile opts in,
     * only channel groups that LOOK kid-focused survive — group titles
     * are matched loosely (case, spaces, separators) against kid brand
     * words. Groups with no recognizable kid signal are hidden: for a
     * curated playlist a parent can turn the toggle off; for a random
     * playlist the safe direction is hiding the unclassifiable.
     */
    private fun kidsFilterChannels(
        channels: List<IptvChannelWithEpg>
    ): List<IptvChannelWithEpg> {
        // The rule itself moved to KidsLiveTvFilter so the SPORTS hub's WATCH
        // can ask the same question (audit C7): it was the second door into the
        // live player, and it used the raw playlist.
        val profile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
        if (profile?.kidsMaxAge == null || !profile.kidsLockLiveTv) return channels
        return channels.filter { ch ->
            com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter.keep(
                profile,
                ch.channel.displayName,
                ch.channel.groupTitle
            )
        }
    }

    /**
     * F6: apply this profile's overrides (and F4 fallback numbers) to the lineup.
     *
     * A kids profile inherits overrides only where the UPSTREAM channel already
     * qualifies: the filter runs on upstream names/groups first, then overrides
     * apply to the survivors, so a renamed adult channel is never a door around
     * the kids ceiling.
     */
    private fun applyOverridesForProfile(
        playlist: IptvPlaylist,
        overrides: ChannelOverrides
    ): IptvPlaylist {
        val profile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
        if (profile?.kidsMaxAge == null || !profile.kidsLockLiveTv) {
            return overrides.applyToPlaylist(playlist)
        }
        val upstream = playlist.channels.filter { channel ->
            com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter.keep(
                profile,
                channel.displayName,
                channel.groupTitle
            )
        }
        val allowedIds = upstream.mapTo(HashSet()) { it.id }
        val safe = overrides.copy(
            byId = overrides.byId.filterKeys { it in allowedIds },
            order = overrides.order.filter { it in allowedIds }
        )
        return safe.applyToPlaylist(playlist.copy(channels = upstream))
    }

    // ── F6: channel overrides (rename, renumber, logo, reorder) ──────────

    fun renameChannel(channelId: String, name: String) {
        val current = _channelOverrides.value
        val next = current.withField(channelId, name = name)
        if (next != current) publishChannelOverrides(next)
    }

    /** Returns false when [raw] is not a channel number like 7 or 7.1. */
    fun setChannelNumberOverride(channelId: String, raw: String): Boolean {
        if (raw.isBlank()) {
            val current = _channelOverrides.value
            val next = current.withField(channelId, chno = null)
            if (next != current) publishChannelOverrides(next)
            return true
        }
        val normalized = ChannelNumberEntry.normalizedOverride(raw) ?: return false
        val current = _channelOverrides.value
        val next = current.withField(channelId, chno = normalized)
        if (next != current) publishChannelOverrides(next)
        return true
    }

    /** Returns false when [raw] is not an http(s) logo URL. */
    fun setChannelLogoOverride(channelId: String, raw: String): Boolean {
        if (raw.isBlank()) {
            val current = _channelOverrides.value
            val next = current.withField(channelId, logoUrl = null)
            if (next != current) publishChannelOverrides(next)
            return true
        }
        val trimmed = raw.trim()
        if (!IptvUrlPolicy.allowsAssetUrl(trimmed)) return false
        val current = _channelOverrides.value
        val next = current.withField(channelId, logoUrl = trimmed)
        if (next != current) publishChannelOverrides(next)
        return true
    }

    fun moveChannelOverride(channelId: String, direction: Int) {
        val channels = _playlist.value?.channels.orEmpty()
        if (channels.isEmpty()) return
        val current = _channelOverrides.value
        val next = current.moved(channelId, direction, channels)
        if (next != current) publishChannelOverrides(next)
    }

    fun clearChannelOverride(channelId: String) {
        val channels = _playlist.value?.channels.orEmpty()
        val current = _channelOverrides.value
        val next = current.cleared(channelId, channels)
        if (next != current) publishChannelOverrides(next)
    }

    fun clearAllChannelOverrides() {
        val current = _channelOverrides.value
        if (current.byId.isEmpty() && current.order.isEmpty()) return
        publishChannelOverrides(ChannelOverrides())
    }

    private fun publishChannelOverrides(next: ChannelOverrides) {
        val now = System.currentTimeMillis()
        val previousFields = IptvChannelOverrideSync.decode(
            guidePrefs.getString(IptvChannelOverrideSync.STATE_KEY, null)
        ) ?: IptvChannelOverrideSync.State()
        val fieldsState = IptvChannelOverrideSync.fromMap(next.byId, now, previousFields)
        val previousOrder = IptvOrderedSync.readState(
            guidePrefs,
            IptvOrderedSync.CHANNEL_ORDER_STATE_KEY
        )
        val orderState = IptvOrderedSync.fromList(next.order, now, previousOrder)
        guidePrefs.edit()
            .putString(ChannelOverrides.FIELDS_KEY, ChannelOverrides.encodeFields(next.byId))
            .putString(ChannelOverrides.ORDER_KEY, ChannelOverrides.encodeOrder(next.order))
            .putString(
                IptvChannelOverrideSync.STATE_KEY,
                IptvChannelOverrideSync.encode(fieldsState)
            )
            .putString(
                IptvOrderedSync.CHANNEL_ORDER_STATE_KEY,
                IptvOrderedSync.encode(orderState)
            )
            .apply()
        _channelOverrides.value = next
        enqueueIptvPrefs()
    }

    init {
        repairFreeLineupGuideEntry()
        observeGuideImportPass()
        // Batch D: an import promoted by either this screen or the background
        // worker refreshes the open guide rows in place.
        repository.addGuidePromotionListener(guidePromotionListener)
        // Batch E: preload the persisted first-paint grid window off the entry
        // path so a cold entry can paint it without touching disk on UI.
        viewModelScope.launch(Dispatchers.IO) {
            ensurePersistedGridPaintLoaded()
        }
        viewModelScope.launch {
            lineupSource.collect { lineup ->
                if (lineup.isNotEmpty()) {
                    mergeGuideItems(lineup)
                    // Drop only the ids this merge answered. A superseded
                    // request never emits, so its ids are still outstanding
                    // and must survive to be re-issued; clearing the whole set
                    // here is what left those channels pending forever.
                    _pendingGuideChannelIds.value = GuideRequestQueue.clearAnswered(
                        _pendingGuideChannelIds.value,
                        _guideItemsByChannelId.value.keys
                    )
                }
            }
        }
        observeHiddenChannelIdsPref()
        observeSourcePrefs()
        startGuideClockRefresh()
        restoreCachedPlaylist()
        scheduleOrphanCleanup()
        observeProfileSwitches()
        warmGuideSnapshots()
        // D3: resolve the entry group's head channels off the entry path once
        // the lineup is in hand, so a cold match table cannot answer 0/8.
        scheduleEntryHeadPrewarm()
    }

    /**
     * D3 (2026-12-18): bounded import/startup pre-resolve of the entry group's
     * head channels (the eight the entry asks first). Off the entry path; the
     * snapshot, its display-name index and the match-table writes all land
     * before the viewer opens the guide in the steady state.
     */
    private fun scheduleEntryHeadPrewarm() {
        viewModelScope.launch {
            val playlist = _playlist.first { it != null } ?: return@launch
            runCatchingCancellable {
                val hidden = _hiddenChannelIds.value
                val group = readGuideEntryGroup()
                val groupFilter =
                    group?.takeIf { it != GRID_GROUP_ALL && it !in GRID_PINNED_GROUPS }
                val visible = playlist.channels.asSequence()
                    .filter { it.id !in hidden }
                    .distinctBy { it.id }
                    .toList()
                val entryGroup = visible.asSequence()
                    .filter { channel ->
                        groupFilter == null || channel.groupTitle?.trim() == groupFilter
                    }
                    .take(MAX_GUIDE_CHANNELS_PER_REQUEST)
                    .map { it.id }
                    .toList()
                val headIds = GuideEntryFirstPaint.split(entryGroup).first
                if (headIds.isNotEmpty()) {
                    repository.prewarmGuideEntryMatches(
                        playlist = playlist,
                        epgUrls = allEpgUrls(),
                        channelIds = headIds
                    )
                }
                // Batch B: entry group + lookahead resolve first; the rest of
                // the lineup follows in the background, yielding to playback,
                // imports and guide entry.
                if (visible.isNotEmpty()) {
                    repository.scheduleGuideMatchBackfill(
                        playlist = playlist.copy(channels = visible),
                        epgUrls = allEpgUrls(),
                        priorityChannelIds = entryGroup
                    )
                }
            }
        }
    }

    /**
     * Builds the guide's per-source channel index before the guide is opened
     * (2026-12-07).
     *
     * The snapshot is the entry's largest stage - `snapshot=2960ms` of a
     * `first-row=10986ms` entry in the Fire TV paste of 2026-12-07 - and it is a
     * pure read of the imported channel table: 15,837 rows, needed in full the
     * first time any window is asked for in a process. Doing it here instead of
     * at entry removes it from what the viewer waits for on the one open that
     * pays it.
     *
     * Held back by [GUIDE_SNAPSHOT_WARM_DELAY_MS] on purpose: the same capture has
     * `homeRailReconcile=7117ms` and a caught-up walk still publishing at +77 s,
     * and a 16,000-row read queued behind them would trade the guide's wait for
     * the home screen's. A warm that loses to memory pressure changes nothing
     * (the entry pays the read, exactly as today).
     */
    private fun warmGuideSnapshots() {
        // I5: no full per-source snapshot/index is built at startup or after an
        // import. Only the persisted alias index and head matches warm off the
        // entry path; list/catch-up reads go through the alias index too.
        viewModelScope.launch {
            runCatchingCancellable { repository.warmConfiguredGuideSnapshots() }
        }
    }

    /**
     * Keeps [isImportingGuide] equal to the pass actually open in
     * [GuideImportProgress], including a pass this ViewModel did not start.
     *
     * Every place that asks "is an import running" - the setup screen's button,
     * the guide's status line, the Load guard, the migrations - asks this
     * ViewModel, and the pass can outlive the instance that opened it (two
     * screens hold their own copy, an activity-scoped one survives navigation).
     * Mirroring the shared object is what makes them all one answer; the two
     * ends of a locally-run pass also write the mirror directly, so a guard read
     * on the same frame as `begin()`/`finish()` is never a frame behind.
     */
    private fun observeGuideImportPass() {
        viewModelScope.launch {
            GuideImportProgress.state.collect { state ->
                _isImportingGuide.value = state != null && state.outcome == null
            }
        }
    }

    /**
     * Profile-switch reset: the ViewModel is created once (activity store)
     * and survives switches, but its source config is per-profile (scoped
     * prefs) and its in-memory playlist/EPG state belongs to whichever
     * profile loaded it. Without this, after a switch the guide shows the
     * previous profile's channels and actions persist into the wrong
     * profile's prefs.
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
                    loadJob?.cancel()
                    guideImportJob?.cancel()
                    refreshJob?.cancel()
                    restoreJob?.cancel()
                    catchupJob?.cancel()
                    installJob?.cancel()
                    undoJob?.cancel()
                    _pendingUndo.value = null
                    PendingChannelTune.set(null)
                    // A5: drop the outgoing profile's search, catch-up, status and
                    // error state before the incoming profile paints anything.
                    _programSearchResults.value = emptyList()
                    _programSearchTruncated.value = false
                    _programSearchChannelIds.value = emptyMap()
                    _catchupPrograms.value = emptyList()
                    _catchupLoading.value = false
                    _catchupError.value = null
                    _error.value = null
                    _guideError.value = null
                    _guideStatus.value = GuideRefreshStatus()
                    _freeLineupFailed.value = false
                    _freeLineupInstalling.value = false
                    // A3: the zap lineup belongs to the outgoing profile. Publish
                    // an empty one so CH+/-, number entry and recall cannot reach
                    // the previous profile's channels while the new one loads.
                    com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry.clear()

                    // Re-read the incoming profile's scoped config.
                    _playlistUrl.value = prefs.getString(KEY_PLAYLIST_URL, "").orEmpty()
                    _epgUrl.value = prefs.getString(KEY_EPG_URL, "").orEmpty()
                    _suggestedEpgUrl.value = null
                    suggestedEpgSourceUrl = null
                    _playlistName.value = prefs.getString(KEY_PLAYLIST_NAME, "").orEmpty()
                    _extraPlaylistUrls.value = prefs.getString(KEY_EXTRA_PLAYLIST_URLS, "").orEmpty()
                    _extraEpgUrls.value = prefs.getString(KEY_EXTRA_EPG_URLS, "").orEmpty()
                    _xumoGuideApplied.value = prefs.getBoolean(
                        KEY_FREE_TV_XUMO_EPG_APPLIED,
                        false
                    )
                    // The incoming profile may be an install from an older build.
                    repairFreeLineupGuideEntry()
                    _hiddenChannelIds.value =
                        prefs.getStringSet(KEY_HIDDEN_CHANNEL_IDS, emptySet()).orEmpty().toSet()
                    // Re-bind: the listeners have to follow the new profile's store.
                    observeHiddenChannelIdsPref()
                    observeSourcePrefs()
                    _channelOverrides.value = ChannelOverrides.load(guidePrefs)
                    // C1/C3/C4: incoming profile gets its own draft and source
                    // state; nothing typed or disabled in the outgoing profile
                    // can bleed across.
                    _disabledSourceUrls.value = readDisabledSources()
                    _sourceOrder.value = readSourceOrder()
                    _extraPlaylistFailures.value = emptySet()
                    _draftWarning.value = false
                    pendingDraftLoad = false
                    pendingDraftForceGuide = false
                    resetDraftFromApplied()
                    refreshFreeLineupRepair()

                    // Drop the previous profile's in-memory content.
                    repository.clearProfileMemoryCaches()
                    _playlist.value = null
                    _guideItemsByChannelId.value = emptyMap()
                    clearGuideGrid()
                    _guideChannelIds.value = emptySet()
                    _pendingGuideChannelIds.value = emptySet()
                    exhaustedGuideChannelIds = emptySet()
                    loadedGuideSourceKey = null
                    _guideRefreshTick.value += 1

                    restoreCachedPlaylist()
                    scheduleOrphanCleanup()
                }
        }
    }

    /**
     * Keeps NOW/NEXT/Upcoming from going stale while the guide is open. The
     * lineup flow computes nowUtcMillis and the query window once per run and
     * only re-runs when playlist/EPG/tick/channel-batch changes -- left alone,
     * a channel whose query ran at 10:00 keeps claiming the 10:00 program
     * is "on now" well past its end.
     *
     * Each tick advances the loaded programs in memory ([bumpGuideClock]), and
     * only the channels it cannot advance any further are re-queued through
     * _pendingGuideChannelIds for a fresh query -- so a tick costs a walk over
     * the rows already on screen, and the flow itself does not run at all.
     *
     * Periodic while the VM is alive (subscribers stop within STOP_TIMEOUT_MS
     * of leaving the guide, and the VM dies with it) plus one shot on start
     * so returning to the guide after a while shows current programs
     * immediately instead of the last session's snapshot.
     *
     * The same loop is where guide FRESHNESS gets re-checked, on a slow
     * multiple of the clock cadence. Staleness used to be evaluated exactly
     * once, on the cache-restore path at construction, so an app left running
     * (a TV box can stay open for days) never revisited the question and its
     * guide aged out from under it - showing yesterday's schedule until the
     * process was restarted.
     */
    private fun startGuideClockRefresh() {
        viewModelScope.launch {
            // First pass: catch up after returning to the screen. Small delay
            // so the initial pipeline (restore + initial window request) gets
            // going first and this rides along after it.
            delay(GUIDE_CLOCK_FIRST_REFRESH_MS)
            bumpGuideClock()

            var ticks = 0
            while (isActive) {
                delay(GUIDE_CLOCK_REFRESH_INTERVAL_MS)
                bumpGuideClock()
                if (++ticks % GUIDE_STALENESS_CHECK_EVERY_TICKS == 0) refreshIfNeeded()
            }
        }
    }

    /**
     * One clock tick: move NOW/NEXT forward from the programs the guide has
     * already loaded, and go back to the database ONLY for the channels whose
     * loaded programs have run out.
     *
     * This used to re-issue the whole loaded batch — a lineup query for up to 80
     * channels x 960 programs every two minutes, for as long as the guide was
     * open, which was the heaviest thing the app repeated. It was also almost
     * entirely wasted: the programs are already in memory, and the clock moving
     * only changes which of them is "on now". The database is needed exactly
     * when a channel's next program has already ended, which is a schedule
     * boundary rather than a two-minute grid (see [GuideClockAdvance]).
     */
    private fun bumpGuideClock() {
        val loaded = _guideItemsByChannelId.value
        val now = System.currentTimeMillis()

        // Forget every channel that can answer the clock again — a fresh import
        // landing, or a re-query that brought back a longer listing — and every
        // channel that is no longer loaded at all.
        if (exhaustedGuideChannelIds.isNotEmpty()) {
            exhaustedGuideChannelIds = exhaustedGuideChannelIds
                .filter { channelId ->
                    loaded[channelId]?.let { !GuideClockAdvance.canAnswer(it, now) } == true
                }
                .toSet()
        }

        if (loaded.isEmpty()) return

        val step = GuideClockAdvance.step(loaded, now)

        if (step.advanced.isNotEmpty()) {
            val updated = HashMap(loaded)
            step.advanced.forEach { (channelId, item) -> updated[channelId] = item }
            _guideItemsByChannelId.value = updated
        }

        // A row that has run out is re-queried once, not once per tick.
        val toRequery = step.expiredIds - exhaustedGuideChannelIds
        if (toRequery.isEmpty()) return

        exhaustedGuideChannelIds = exhaustedGuideChannelIds + toRequery
        // ADD to the outstanding set, for the same reason updateGuideChannels()
        // does: flatMapLatest cancels an in-flight query the moment a newer
        // batch arrives, and a cancelled query never emits, so replacing the set
        // would strand whatever was already being answered.
        _pendingGuideChannelIds.value =
            GuideRequestQueue.enqueue(_pendingGuideChannelIds.value, toRequery)
        // The re-issued batch can be the same ids it was last time, so the tick
        // is what makes the request distinct — without it distinctUntilChanged()
        // would swallow it and the channel would keep its last known program.
        _guideClockTick.value += 1
    }

    fun onPlaylistUrlChanged(value: String) {
        _draftPlaylistUrl.value = value
        refreshDraftDirty()
    }

    // ── Batch C1/C2: draft validation and Apply ──────────────────────────

    private fun appliedFields(): IptvSetupRules.Fields = IptvSetupRules.Fields(
        playlistUrl = _playlistUrl.value,
        playlistName = _playlistName.value,
        epgUrl = _epgUrl.value,
        extraPlaylistUrls = _extraPlaylistUrls.value,
        extraEpgUrls = _extraEpgUrls.value
    )

    private fun draftFields(): IptvSetupRules.Fields = IptvSetupRules.Fields(
        playlistUrl = _draftPlaylistUrl.value,
        playlistName = _draftPlaylistName.value,
        epgUrl = _draftEpgUrl.value,
        extraPlaylistUrls = _draftExtraPlaylistUrls.value,
        extraEpgUrls = _draftExtraEpgUrls.value
    )

    private fun resetDraftFromApplied() {
        val shown = IptvSetupRules.displayed(appliedFields())
        _draftPlaylistUrl.value = shown.playlistUrl
        _draftEpgUrl.value = shown.epgUrl
        _draftPlaylistName.value = shown.playlistName
        _draftExtraPlaylistUrls.value = shown.extraPlaylistUrls
        _draftExtraEpgUrls.value = shown.extraEpgUrls
        _draftDirty.value = false
        _draftError.value = null
    }

    private fun refreshDraftDirty() {
        _draftDirty.value = IptvSetupRules.isDirty(
            IptvSetupRules.displayed(appliedFields()),
            draftFields()
        )
    }

    private fun setAppliedFields(fields: IptvSetupRules.Fields) {
        _playlistUrl.value = fields.playlistUrl
        _epgUrl.value = fields.epgUrl
        _playlistName.value = fields.playlistName
        _extraPlaylistUrls.value = fields.extraPlaylistUrls
        _extraEpgUrls.value = fields.extraEpgUrls
    }

    private fun validationMessage(error: IptvSetupRules.Error): String = when (error) {
        IptvSetupRules.Error.MISSING_SOURCE ->
            IptvText.setupMissingSource()
        IptvSetupRules.Error.MALFORMED_URL ->
            IptvText.setupInvalidUrl()
        IptvSetupRules.Error.DUPLICATE_SOURCE ->
            IptvText.setupDuplicateSource()
        IptvSetupRules.Error.TOO_MANY_SOURCES ->
            IptvText.setupSourceLimit(IptvSetupRules.MAX_SOURCES)
    }

    fun discardDraft() {
        _draftWarning.value = false
        pendingDraftLoad = false
        pendingDraftForceGuide = false
        _error.value = null
        resetDraftFromApplied()
    }

    /** C2: validates the draft and, when clean, writes once without loading. */
    fun applyDraft() {
        applyDraftInternal(loadAfter = false, forceGuide = false, allowInsecure = false)
    }

    /** C1: the dirty-leave Apply answer; false keeps the viewer on the form. */
    fun applyDraftFromLeave(): Boolean =
        applyDraftInternal(loadAfter = false, forceGuide = false, allowInsecure = false)

    /** Decision 4: the http/private warning was accepted; continue the action. */
    fun confirmDraftWarning() {
        if (!_draftWarning.value) return
        val loadAfter = pendingDraftLoad
        val forceGuide = pendingDraftForceGuide
        _draftWarning.value = false
        pendingDraftLoad = false
        pendingDraftForceGuide = false
        applyDraftInternal(loadAfter = loadAfter, forceGuide = forceGuide, allowInsecure = true)
    }

    fun dismissDraftWarning() {
        _draftWarning.value = false
        pendingDraftLoad = false
        pendingDraftForceGuide = false
    }

    fun acceptSuggestedEpg() {
        val url = _suggestedEpgUrl.value?.trim().orEmpty()
        _suggestedEpgUrl.value = null
        suggestedEpgSourceUrl = null
        if (url.isBlank()) return
        if (allEpgUrls().any { it.trim().equals(url, ignoreCase = true) }) return
        // An explicit header-EPG Add is an applied edit, not draft typing.
        if (_epgUrl.value.isBlank()) {
            _epgUrl.value = url
            _draftEpgUrl.value = url
        } else {
            val joined = (_extraEpgUrls.value.trim() + "\n" + url).trim()
            _extraEpgUrls.value = joined
            _draftExtraEpgUrls.value = IptvSetupRules.manualGuideExtras(joined)
        }
        saveInputs()
        refreshEpgSchedule()
        publishGuideStatus(_guideStatus.value.endsAtMs)
        val playlist = _playlist.value
        if (playlist != null) {
            clearGuideMemory(
                buildGuideSourceKey(
                    playlist = playlist,
                    guideUrls = allEpgUrls(),
                    refreshTick = _guideRefreshTick.value + 1
                )
            )
        } else {
            clearGuideMemory()
        }
        _guideRefreshTick.value += 1
    }

    private fun applyDraftInternal(loadAfter: Boolean, forceGuide: Boolean, allowInsecure: Boolean): Boolean {
        val applied = appliedFields()
        val draft = draftFields()
        val dirty = IptvSetupRules.isDirty(IptvSetupRules.displayed(applied), draft)
        if (!dirty && !loadAfter) return true
        val composed = IptvSetupRules.composed(applied, draft)
        val validation = IptvSetupRules.validate(composed)
        if (!validation.ok) {
            val message = validationMessage(validation.error!!)
            _draftError.value = message
            _error.value = message
            return false
        }
        // Only a changed draft needs the http/private warning; an already
        // applied config (e.g. cold-restore auto-load) proceeds untouched.
        if (validation.insecure && !allowInsecure && dirty) {
            pendingDraftLoad = loadAfter
            pendingDraftForceGuide = forceGuide
            _draftWarning.value = true
            return false
        }
        _draftWarning.value = false
        _draftError.value = null
        if (loadAfter) {
            if (!dirty) {
                startLoad(forceGuide)
                return true
            }
            val ownerProfileId = activeProfileId()
            val previous = applied
            setAppliedFields(composed)
            loadJob?.cancel()
            loadJob = viewModelScope.launch {
                val outcome = loadLineup(forceGuideRefresh = forceGuide)
                if (activeProfileId() != ownerProfileId) return@launch
                if (outcome == LoadOutcome.LOADED) {
                    saveInputs()
                    finishDraftCommit(previous, clearGuideOnEpgChange = false)
                } else {
                    // C1: a failed LOAD leaves the working config intact.
                    setAppliedFields(previous)
                    _draftDirty.value = true
                    refreshFreeLineupRepair()
                }
            }
            return true
        }
        if (!dirty) return true
        val previous = applied
        setAppliedFields(composed)
        saveInputs()
        finishDraftCommit(previous, clearGuideOnEpgChange = true)
        return true
    }

    private fun finishDraftCommit(previous: IptvSetupRules.Fields, clearGuideOnEpgChange: Boolean) {
        val current = appliedFields()
        val epgChanged = previous.epgUrl.trim() != current.epgUrl.trim() ||
            previous.extraEpgUrls != current.extraEpgUrls
        val beforeUrls = listOf(previous.playlistUrl) +
            IptvSetupRules.splitEntries(previous.extraPlaylistUrls).map(IptvSetupRules::urlOf)
        val afterUrls = listOf(current.playlistUrl) +
            IptvSetupRules.splitEntries(current.extraPlaylistUrls).map(IptvSetupRules::urlOf)
        beforeUrls.filter { it.isNotBlank() }.forEach { old ->
            if (afterUrls.none { it.trim().equals(old.trim(), ignoreCase = true) }) {
                if (!GuideOrphanCleanup.isReferenced(old, GuideFiles.playlistUrls(app, activeProfileId()))) {
                    PlaylistContentFingerprint.clear(app, old)
                }
            }
        }
        if (epgChanged) {
            refreshEpgSchedule()
            publishGuideStatus(_guideStatus.value.endsAtMs)
            if (clearGuideOnEpgChange) {
                val playlist = _playlist.value
                if (playlist != null) {
                    clearGuideMemory(
                        buildGuideSourceKey(
                            playlist = playlist,
                            guideUrls = allEpgUrls(),
                            refreshTick = _guideRefreshTick.value + 1
                        )
                    )
                } else {
                    clearGuideMemory()
                }
                _guideRefreshTick.value += 1
            }
        }
        scheduleOrphanCleanup()
        refreshFreeLineupRepair()
    }

    private fun startLoad(forceGuide: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch { loadLineup(forceGuideRefresh = forceGuide) }
    }

    /** C7: offer a playlist header's EPG source; never fetch before Add. */
    private fun maybeSuggestHeaderEpg(playlist: IptvPlaylist) {
        if (com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                ?.kidsMaxAge != null
        ) {
            return
        }
        val suggested = playlist.epgUrl?.trim().orEmpty()
        if (suggested.isBlank()) return
        if (allEpgUrls().any { it.trim().equals(suggested, ignoreCase = true) }) return
        val sourceKey = playlist.sourceUrl.orEmpty().trim()
            .ifBlank { playlist.name.orEmpty().trim() }
        val declined = prefs.getStringSet(KEY_DECLINED_HEADER_EPG, emptySet()).orEmpty()
        if (sourceKey.isNotBlank() && sourceKey in declined) return
        suggestedEpgSourceUrl = sourceKey.takeIf { it.isNotBlank() }
        _suggestedEpgUrl.value = suggested
    }



    fun declineSuggestedEpg() {
        val source = suggestedEpgSourceUrl
        _suggestedEpgUrl.value = null
        suggestedEpgSourceUrl = null
        if (source.isNullOrBlank()) return
        val declined = prefs.getStringSet(KEY_DECLINED_HEADER_EPG, emptySet()).orEmpty()
        prefs.edit().putStringSet(KEY_DECLINED_HEADER_EPG, declined + source).apply()
    }

    fun onEpgUrlChanged(value: String) {
        // C1: EPG typing is draft-only; it never nukes the painted guide or
        // reschedules the worker until Apply/LOAD.
        _draftEpgUrl.value = value
        refreshDraftDirty()
    }

    /** Parsed extra-EPG textarea: trimmed, one URL per line or ';'. */
    private fun extraEpgUrlList(): List<String> =
        _extraEpgUrls.value
            .split('\n', ';')
            .mapNotNull { it.trim().takeIf(String::isNotEmpty) }

    fun onExtraEpgUrlsChanged(value: String) {
        _draftExtraEpgUrls.value = value
        refreshDraftDirty()
    }

    /**
     * Batch B5: removes ONE configured guide source (primary, an extra line,
     * or the managed Xumo adapter). Its config line, prompt cache, stamps,
     * validators, match rows and EPG rows all go; the painted guide clears so
     * status names a remaining live source or nothing.
     */
    fun removeEpgSource(url: String) {
        val wanted = url.trim()
        if (wanted.isEmpty()) return
        val ownerProfileId = activeProfileId()
        if (wanted.equals(XumoGuide.SOURCE_KEY, ignoreCase = true)) {
            if (!prefs.getBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false)) return
            prefs.edit().putBoolean(KEY_FREE_TV_XUMO_EPG_APPLIED, false).apply()
            _xumoGuideApplied.value = false
            GuideSourceStamps.remove(prefs, wanted)
            forgetGuideSourceRows(wanted)
            refreshEpgSchedule()
            clearGuideMemory()
            _guideRefreshTick.value += 1
            publishGuideStatus(_guideStatus.value.endsAtMs)
            return
        }
        val primary = _epgUrl.value.trim()
        val wasPrimary = primary.equals(wanted, ignoreCase = true)
        val remaining = EpgSources.removeEntry(_extraEpgUrls.value, wanted)
        val changedExtras = remaining != _extraEpgUrls.value
        if (!wasPrimary && !changedExtras) return
        if (wasPrimary) _epgUrl.value = ""
        if (changedExtras) _extraEpgUrls.value = remaining
        GuideSourceStamps.remove(prefs, wanted)
        saveInputs()
        refreshEpgSchedule()
        val playlist = _playlist.value
        if (playlist != null) {
            clearGuideMemory(
                buildGuideSourceKey(
                    playlist = playlist,
                    guideUrls = allEpgUrls(),
                    refreshTick = _guideRefreshTick.value + 1
                )
            )
        } else {
            clearGuideMemory()
        }
        _guideRefreshTick.value += 1
        publishGuideStatus(_guideStatus.value.endsAtMs)
        if (activeProfileId() == ownerProfileId) forgetGuideSourceRows(wanted)
        scheduleOrphanCleanup()
    }

    fun onPlaylistNameChanged(value: String) {
        _draftPlaylistName.value = value
        refreshDraftDirty()
    }

    // ── Batch G3: copy sources from another profile into the DRAFT ───────

    /** G3: unlocks a source profile and returns its safe preview, never the raw URLs. */
    fun previewCopySources(
        profileId: String,
        pin: String?
    ): IptvSourceCopy.Snapshot? {
        val destination = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
        if (!IptvSourceCopy.canCopyInto(destination)) return null
        val source = com.kennyb1201.kbstream.data.sync.ProfileManager.profiles.value
            .firstOrNull { it.id == profileId } ?: return null
        if (source.id == destination?.id) return null
        return IptvSourceCopy.readSnapshot(app, source, pin)
    }

    /**
     * G3: copies a verified source profile's fields into the DRAFT only. No
     * prefs write and no sync enqueue happen until the viewer presses Apply.
     */
    fun copySourcesFromProfile(profileId: String, pin: String?): Boolean {
        val destination = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
        if (!IptvSourceCopy.canCopyInto(destination)) return false
        val source = com.kennyb1201.kbstream.data.sync.ProfileManager.profiles.value
            .firstOrNull { it.id == profileId } ?: return false
        if (source.id == destination?.id) return false
        val snapshot = IptvSourceCopy.readSnapshot(app, source, pin) ?: return false
        if (!snapshot.hasSources) return false
        LocalIptvStore.copyForProfiles(app, source.id, destination?.id, snapshot.fields)
        val fields = snapshot.fields
        _draftPlaylistUrl.value = fields.playlistUrl
        _draftPlaylistName.value = fields.playlistName
        _draftEpgUrl.value = fields.epgUrl
        _draftExtraPlaylistUrls.value = fields.extraPlaylistUrls
        _draftExtraEpgUrls.value = fields.extraEpgUrls
        refreshDraftDirty()
        refreshFreeLineupRepair()
        return true
    }

    // ── Batch G4: shared playlist / local file sources, draft-only ───────

    /** G4: a shared playlist link lands in the draft for review, never live-saved. */
    fun addPlaylistToDraft(url: String): Boolean {
        val clean = url.trim()
        if (!IptvSetupRules.isValidHttpUrl(clean)) return false
        val applied = appliedFields()
        val draft = draftFields()
        val composed = IptvSetupRules.composed(applied, draft)
        if (IptvSetupRules.hasPlaylistSource(composed, clean)) return false
        val candidate = IptvSetupRules.addPlaylistSource(draft, clean)
        if (IptvSetupRules.playlistSourceCount(IptvSetupRules.composed(applied, candidate)) >
            IptvSetupRules.MAX_SOURCES
        ) {
            return false
        }
        _draftPlaylistUrl.value = candidate.playlistUrl
        _draftExtraPlaylistUrls.value = candidate.extraPlaylistUrls
        refreshDraftDirty()
        refreshFreeLineupRepair()
        return true
    }

    /**
     * G4: validates a picked file like a URL add (type, parser/policy, cap,
     * duplicate), stores it profile-privately, and puts it in the draft.
     */
    fun importLocalIptvFile(
        fileName: String?,
        bytes: ByteArray
    ): IptvLocalImportRules.FileImportError? {
        if (bytes.size.toLong() > IptvLocalImportRules.MAX_IMPORT_BYTES) {
            return IptvLocalImportRules.FileImportError.TOO_LARGE
        }
        val kind = IptvLocalImportRules.detectKind(bytes)
            ?: return IptvLocalImportRules.FileImportError.INVALID
        IptvLocalImportRules.validateContent(kind, bytes)?.let { return it }
        val fallbackName = when (kind) {
            IptvLocalImportRules.Kind.PLAYLIST -> "playlist.m3u"
            IptvLocalImportRules.Kind.GUIDE -> "guide.xml"
        }
        val safeName = IptvLocalImportRules.sanitizeName(
            fileName?.takeIf { it.isNotBlank() } ?: fallbackName
        )
        val token = LocalIptvStore.tokenFor(bytes)
        val key = IptvLocalImportRules.keyFor(kind, token, safeName)
        val applied = appliedFields()
        val draft = draftFields()
        val composed = IptvSetupRules.composed(applied, draft)
        val next = when (kind) {
            IptvLocalImportRules.Kind.PLAYLIST -> {
                if (IptvSetupRules.hasPlaylistSource(composed, key)) {
                    return IptvLocalImportRules.FileImportError.DUPLICATE
                }
                val candidate = IptvSetupRules.addPlaylistSource(draft, key, safeName)
                if (IptvSetupRules.playlistSourceCount(
                        IptvSetupRules.composed(applied, candidate)
                    ) > IptvSetupRules.MAX_SOURCES
                ) {
                    return IptvLocalImportRules.FileImportError.SOURCE_LIMIT
                }
                candidate
            }
            IptvLocalImportRules.Kind.GUIDE -> {
                if (IptvSetupRules.hasGuideSource(composed, key)) {
                    return IptvLocalImportRules.FileImportError.DUPLICATE
                }
                IptvSetupRules.addGuideSource(draft, key)
            }
        }
        if (!LocalIptvStore.store(app, activeProfileId(), kind, token, bytes)) {
            return IptvLocalImportRules.FileImportError.UNREADABLE
        }
        _draftPlaylistUrl.value = next.playlistUrl
        _draftEpgUrl.value = next.epgUrl
        _draftExtraPlaylistUrls.value = next.extraPlaylistUrls
        _draftExtraEpgUrls.value = next.extraEpgUrls
        refreshDraftDirty()
        refreshFreeLineupRepair()
        return null
    }

    private fun refreshFreeLineupRepair() {
        val next = FreeLineup.repairPlan(
            extraPlaylistUrls = _extraPlaylistUrls.value,
            extraEpgUrls = _extraEpgUrls.value,
            xumoApplied = _xumoGuideApplied.value
        )
        if (next != _freeLineupRepair.value) _freeLineupRepair.value = next
    }

    /** C3: disables/enables one configured source without dropping its config line. */
    fun setSourceEnabled(url: String, enabled: Boolean) {
        val wanted = url.trim()
        if (wanted.isEmpty()) return
        val before = _disabledSourceUrls.value
        val after = if (enabled) {
            before.filterNot { it.trim().equals(wanted, ignoreCase = true) }.toSet()
        } else {
            before + wanted
        }
        if (after == before) return
        _disabledSourceUrls.value = after
        guidePrefs.edit().putStringSet(KEY_DISABLED_SOURCES, after).apply()
        com.kennyb1201.kbstream.data.sync.IptvSelectionSync.recordEdit(
            guidePrefs,
            "disabled_source_urls",
            before,
            after
        )
        enqueueIptvPrefs()
        dropDisabledChannelsFromCurrentLineup()
        refreshFreeLineupRepair()
        val epgChanged = _epgUrl.value.trim().equals(wanted, ignoreCase = true) ||
            extraEpgUrlList().any { it.equals(wanted, ignoreCase = true) } ||
            wanted.equals(XumoGuide.SOURCE_KEY, ignoreCase = true)
        if (epgChanged) {
            clearGuideMemory()
            _guideRefreshTick.value += 1
            publishGuideStatus(_guideStatus.value.endsAtMs)
        }
        if (enabled || effectiveLineupUrl().isNotBlank()) startLoad(forceGuide = false)
    }

    /** C3: moves one source relative to the others; primary-first stays fixed. */
    fun moveSource(url: String, direction: Int) {
        val wanted = url.trim()
        if (wanted.isEmpty() || direction == 0) return
        val primary = _playlistUrl.value.trim()
        if (wanted.equals(primary, ignoreCase = true)) return
        val extras = IptvSetupRules.splitEntries(_extraPlaylistUrls.value)
            .filterNot(FreeLineup::isFreeLineupEntry)
            .map(IptvSetupRules::urlOf)
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        val epgExtras = IptvSetupRules.splitEntries(_extraEpgUrls.value)
            .filterNot(FreeLineup::isFreeLineupEpgEntry)
            .map(IptvSetupRules::urlOf)
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        val isPlaylistExtra = extras.any { it.equals(wanted, ignoreCase = true) }
        val isEpgExtra = epgExtras.any { it.equals(wanted, ignoreCase = true) }
        val pool = when {
            isPlaylistExtra -> extras
            isEpgExtra -> epgExtras
            else -> return
        }
        val saved = _sourceOrder.value
        val current = (saved.filter { old -> pool.any { it.equals(old, ignoreCase = true) } } +
            pool.filter { url2 -> saved.none { it.equals(url2, ignoreCase = true) } })
            .distinctBy { it.lowercase() }
        val next = IptvSetupRules.moveSource(current, wanted, direction)
        if (next == current) return
        _sourceOrder.value = next
        guidePrefs.edit().putString(KEY_SOURCE_ORDER, next.joinToString("\n")).apply()
        prefs.edit().putLong("iptv_config_edited_at", System.currentTimeMillis()).apply()
        enqueueIptvPrefs()
        if (!isPlaylistExtra && isEpgExtra) {
            clearGuideMemory()
            _guideRefreshTick.value += 1
            publishGuideStatus(_guideStatus.value.endsAtMs)
        } else {
            startLoad(forceGuide = false)
        }
    }

    private fun enqueueIptvPrefs() {
        val appCtx = app.applicationContext
        com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
            appCtx,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_IPTV,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildIptv(appCtx)
        )
    }

    private fun dropDisabledChannelsFromCurrentLineup() {
        val playlist = _playlist.value ?: return
        val disabled = _disabledSourceUrls.value
        if (disabled.isEmpty()) return
        val primary = _playlistUrl.value.trim()
        val primaryDisabled = disabled.any { it.trim().equals(primary, ignoreCase = true) && primary.isNotEmpty() }
        val prefixes = disabled.map { url ->
            val ns = (url.hashCode().toUInt() and 0xFFFFFFu).toString(16)
            "x$ns:"
        }
        val remaining = playlist.channels.filterNot { channel ->
            prefixes.any { prefix -> channel.id.startsWith(prefix) } ||
                (primaryDisabled && !channel.id.startsWith("x"))
        }
        if (remaining.size == playlist.channels.size) return
        _playlist.value = playlist.copy(channels = remaining)
        removeMissingHiddenChannelIds(playlist.copy(channels = remaining))
        _guideChannelIds.value = _guideChannelIds.value - _hiddenChannelIds.value
        _pendingGuideChannelIds.value = _pendingGuideChannelIds.value - _hiddenChannelIds.value
    }

    /** C4: repairs hand-deleted managed Free TV lines (or sweeps stale managed state). */
    fun repairFreeLineup() {
        val plan = FreeLineup.repairPlan(
            extraPlaylistUrls = _extraPlaylistUrls.value,
            extraEpgUrls = _extraEpgUrls.value,
            xumoApplied = _xumoGuideApplied.value
        )
        if (!plan.needsRepair) return
        val ownerProfileId = activeProfileId()
        if (plan.installed) {
            val (playlists, guides) = FreeLineup.install(
                extraPlaylistUrls = _extraPlaylistUrls.value,
                extraEpgUrls = _extraEpgUrls.value
            )
            writeSources(playlists, guides)
            markFreeLineupLocalsEpgApplied()
            markFreeLineupFastEpgApplied()
            val xumoAdded = migrateFreeLineupXumoEpg()
            if (xumoAdded) importXumoAdapterOnly()
            if (activeProfileId() == ownerProfileId) loadWithGuideRefresh()
        } else {
            val removedGuides = extraEpgUrlList().filter(FreeLineup::isFreeLineupEpgEntry)
            val (playlists, guides) = FreeLineup.remove(
                extraPlaylistUrls = _extraPlaylistUrls.value,
                extraEpgUrls = _extraEpgUrls.value
            )
            _extraPlaylistUrls.value = playlists
            _extraEpgUrls.value = guides
            saveInputs()
            refreshEpgSchedule()
            removedGuides.forEach { guideUrl ->
                GuideSourceStamps.remove(prefs, guideUrl)
                if (activeProfileId() == ownerProfileId) forgetGuideSourceRows(guideUrl)
            }
            if (_xumoGuideApplied.value) forgetXumoGuideAdapter()
            clearGuideMemory()
            _guideRefreshTick.value += 1
            publishGuideStatus(_guideStatus.value.endsAtMs)
            scheduleOrphanCleanup()
            refreshFreeLineupRepair()
        }
    }

    fun hideChannel(channelId: String) {
        if (channelId.isBlank() || channelId in _hiddenChannelIds.value) return
        _hiddenChannelIds.value = _hiddenChannelIds.value + channelId
        saveHiddenChannelIds()
        _guideChannelIds.value = _guideChannelIds.value - channelId
        _pendingGuideChannelIds.value = _pendingGuideChannelIds.value - channelId
        _guideItemsByChannelId.value = _guideItemsByChannelId.value - channelId
    }

    fun unhideChannel(channelId: String) {
        if (channelId.isBlank() || channelId !in _hiddenChannelIds.value) return
        _hiddenChannelIds.value = _hiddenChannelIds.value - channelId
        saveHiddenChannelIds()
    }

    fun unhideAllChannels() {
        if (_hiddenChannelIds.value.isEmpty()) return
        _hiddenChannelIds.value = emptySet()
        saveHiddenChannelIds()
    }

    /** A2 undo for bulk hide / Show All: put an exact hidden-channel set back. */
    fun restoreHiddenChannels(ids: Set<String>) {
        if (ids == _hiddenChannelIds.value) return
        _hiddenChannelIds.value = ids
        saveHiddenChannelIds()
    }

    /** The playlist [knownChannelIdsCache] was built from, by identity. */
    private var knownChannelIdsOwner: IptvPlaylist? = null

    /** Every channel id in [knownChannelIdsOwner]; see [updateGuideChannels]. */
    private var knownChannelIdsCache: Set<String> = emptySet()

    fun updateGuideChannels(visibleChannelIds: List<String>) {
        if (visibleChannelIds.isEmpty()) return
        val playlist = _playlist.value ?: return
        val hiddenIds = _hiddenChannelIds.value
        val queuedIds = _guideChannelIds.value
        // The playlist's own id set, built ONCE per playlist rather than once
        // per call. It used to be rebuilt on every visible-window answer, which
        // the phone guide sends while the list is moving - so a fling over a
        // 10k-channel lineup paid 10k map/insert operations per frame for a set
        // that cannot change unless the playlist itself is replaced. Identity
        // (not equality) is the invalidator: a new lineup is a new object.
        val knownIds =
            if (knownChannelIdsOwner === playlist) {
                knownChannelIdsCache
            } else {
                playlist.channels.asSequence().map { it.id }.toHashSet().also { ids ->
                    knownChannelIdsCache = ids
                    knownChannelIdsOwner = playlist
                }
            }
        val newIds = visibleChannelIds.asSequence()
            .filter { it in knownIds && it !in hiddenIds && it !in queuedIds }
            .take(MAX_GUIDE_CHANNELS_PER_REQUEST)
            .toSet()
        if (newIds.isEmpty()) return
        _guideChannelIds.value = queuedIds + newIds
        // ADD to the outstanding set, don't replace it. The lineup flow
        // cancels an in-flight query the moment a newer batch arrives, and a
        // cancelled query never emits, so the batch it was working on would
        // otherwise vanish from here while staying in _guideChannelIds - no
        // longer pending (never re-issued) and never resolved, which is the
        // row stuck on "Loading guide...".
        _pendingGuideChannelIds.value = GuideRequestQueue.enqueue(
            _pendingGuideChannelIds.value,
            newIds
        )
        Log.d(TAG, "GUIDE CHANNELS QUEUED total=${_guideChannelIds.value.size} added=${newIds.size}")
    }

    private fun observeGuideRequest(
        currentPlaylist: IptvPlaylist,
        request: GuideRequest
    ): Flow<List<IptvChannelWithEpg>> {
        val sourceKey = buildGuideSourceKey(
            currentPlaylist, request.guideUrls, request.refreshTick
        )

        // NOTE: this branch should rarely fire in practice now, because applyPlaylist()/
        // onEpgUrlChanged()/importGuideInternal() precompute and set loadedGuideSourceKey
        // BEFORE bumping _guideRefreshTick. It stays here only as a safety net for a
        // source-key mismatch we didn't anticipate. It intentionally does NOT touch
        // _guideChannelIds/_pendingGuideChannelIds (those aren't part of the key), so
        // it can't create the old self-clearing feedback loop.
        if (loadedGuideSourceKey != sourceKey) {
            loadedGuideSourceKey = sourceKey
            _guideItemsByChannelId.value = emptyMap()
        }

        val channelsById = currentPlaylist.channels.associateBy { it.id }
        val channelsToLoad = request.channelIds.asSequence()
            .mapNotNull(channelsById::get)
            .take(MAX_GUIDE_CHANNELS_PER_REQUEST)
            .toList()

        Log.w(TAG, "GUIDE QUERY requested=${request.channelIds.size} channels=${channelsToLoad.size}")
        if (channelsToLoad.isEmpty()) return flowOf(emptyList())

        val now = System.currentTimeMillis()
        return repository.observeLineupWithGuides(
            playlist = currentPlaylist.copy(channels = channelsToLoad),
            epgUrls = request.guideUrls,
            windowStart = now - GUIDE_PAST_WINDOW_MS,
            windowEnd = now + GUIDE_FUTURE_WINDOW_MS,
            limit = VISIBLE_GUIDE_PROGRAM_LIMIT
        )
    }

    private fun requestInitialGuideWindow() {
        val hiddenIds = _hiddenChannelIds.value
        val initialChannelIds = _playlist.value?.channels?.asSequence()
            ?.filterNot { it.id in hiddenIds }
            ?.take(INITIAL_GUIDE_WINDOW_SIZE)
            ?.map { it.id }
            ?.toList()
            .orEmpty()
        updateGuideChannels(initialChannelIds)
    }

    private fun restoreCachedPlaylist() {
        val url = effectiveLineupUrl()
        val name = lineupLoadName()
        if (url.isBlank()) {
            Log.d(TAG, "CACHE RESTORE SKIPPED no playlist sources are configured")
            return
        }
        restoreJob?.cancel()
        _isLoading.value = true
        // A6: the restore belongs to the profile that owns this source list.
        val ownerProfileId = activeProfileId()
        // Playlist URLs go through Redaction.url: Xtream-style providers put
        // the account username and password in the query string.
        Log.w(TAG, "CACHE RESTORE START source=${Redaction.url(url)}")
        restoreJob = viewModelScope.launch {
            try {
                if (activeProfileId() != ownerProfileId) return@launch
                // An install from before the locals guide carries only kanya:
                // add the second source first, so the guide machinery (and the
                // import the viewer may hit next) already sees it.
                val localsLineAdded = migrateFreeLineupLocalsEpg()
                // An install from before the FAST platform guides carries only
                // kanya (+ locals): add the missing platform feeds too, before
                // the cache read, for the same reason.
                val fastLinesAdded = migrateFreeLineupFastEpg()
                // The Xumo adapter has no line to write, so it is registered by
                // flag and imported on its OWN - deliberately not folded into
                // guideSourceAdded, which forces a full pass over every source.
                val xumoAdapterAdded = migrateFreeLineupXumoEpg()
                // A line that was just written is not in any guide yet: the
                // import below (or after the load) reads the list (§3.4).
                val guideSourceAdded = localsLineAdded || fastLinesAdded
                if (xumoAdapterAdded) importXumoAdapterOnly()
                // An install from before the US filter still holds its old,
                // unfiltered rows: rewrite the cache before this restore reads
                // it (see [migrateFreeLineupUsFilter], spec §3).
                migrateFreeLineupUsFilter()
                // No primary playlist means the extras ARE the lineup, so the
                // cache read is the extras' own (see loadCachedExtrasLineup).
                val cachedPlaylist = if (enabledPrimaryPlaylistUrl().isBlank()) {
                    loadCachedExtrasLineup()
                } else {
                    repository.loadCachedPlaylist(url, name)
                }
                // A profile switch rewrote the pref while this was reading, and
                // its own restore is the one that owns the state now. Applying
                // here would put the PREVIOUS profile's lineup under the new
                // profile - the reported cross-profile guide.
                if (effectiveLineupUrl() != url || activeProfileId() != ownerProfileId) {
                    Log.w(TAG, "CACHE RESTORE DROPPED: profile/URL changed mid-read")
                    return@launch
                }
                if (cachedPlaylist != null) {
                    // Extras must survive app restarts too — otherwise the
                    // cached restore shows only the primary playlist until
                    // the user manually reloads (applyPlaylist merges them).
                    // C2: cold restore must not hit the network for extras;
                    // use their cached rows and let refresh run behind paint.
                    applyPlaylist(cachedPlaylist, cachedExtrasOnly = true)
                    Log.w(TAG, "CACHE RESTORE HIT channels=${cachedPlaylist.channels.size} source=${Redaction.url(url)}")
                    refreshIfNeeded(forceGuide = guideSourceAdded)
                    // Batch B: resolve missing verdicts behind restore, entry
                    // group + lookahead first.
                    scheduleEntryHeadPrewarm()
                } else {
                    // URL is configured but nothing cached (first entry after
                    // clearing app storage, a provider purge, or a profile
                    // switch before the first successful load). Falling back
                    // to showing the setup screen with a dead action row made
                    // the guide LOOK broken; a configured URL is an explicit
                    // instruction to load, so fetch it now. The UI keeps the
                    // guide usable meanwhile: channels appear the moment the
                    // fetch + cache write finish.
                    Log.w(TAG, "CACHE RESTORE MISS source=${Redaction.url(url)} — auto-loading playlist")
                    if (guideSourceAdded) loadWithGuideRefresh() else load()
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (effectiveLineupUrl() != url || activeProfileId() != ownerProfileId) return@launch
                reportFailure(_error, t)
                Log.e(TAG, "CACHE RESTORE FAILED source=${Redaction.url(url)}", Redaction.throwable(t))
            } finally {
                // Only the restore that still owns the page may stop its
                // spinner: clearing it here for a superseded one stopped the
                // new profile's restore mid-flight.
                if (effectiveLineupUrl() == url && activeProfileId() == ownerProfileId) {
                    _isLoading.value = false
                }
            }
        }
    }

    /**
     * The setup panel's RELOAD: [load], plus a guide import whatever the
     * freshness window says.
     *
     * RELOAD and LOAD were the same call, so a viewer whose guide had gone
     * stale pressed RELOAD and got a fresh lineup behind the SAME old programs -
     * "RELOAD didn't fix it". The force-refresh path already existed for the
     * Free TV opt-in (a source the app had just written); this is the same path
     * on demand, which is what the second button means.
     */
    fun reload() {
        loadWithGuideRefresh()
    }

    fun load() {
        // Deliberately NOT gated on a running guide import. The pass writes only
        // its own source's STAGED rows and promotes them in one transaction on a
        // complete parse (see XmltvImporter), so the live guide a load reads is
        // always a whole guide, and the lineup query has never blanked itself for
        // an import (see the lineage note in `lineupSource`). Refusing the load
        // instead left Playlist Setup as a dead end: the viewer could not reach
        // the guide whose progress line would have told them the import was
        // healthy, and LOAD was the only way out of the screen.
        applyDraftInternal(loadAfter = true, forceGuide = false, allowInsecure = false)
    }

    /**
     * [load] for a load that must be followed by a guide import whatever the
     * window says - the Free TV opt-in, whose tap just wrote new guide lines
     * (see [startGuideImportForNewSource]).
     */
    private fun loadWithGuideRefresh() {
        applyDraftInternal(loadAfter = true, forceGuide = true, allowInsecure = false)
    }

    /**
     * The one load pipeline, answering whether a lineup is now in hand.
     *
     * Suspending rather than fire-and-forget so an install can report its own
     * outcome (see [installFreeLineup]): the free lineup's screens have to say
     * whether it worked, and a launcher cannot tell.
     */
    private suspend fun loadLineup(forceGuideRefresh: Boolean = false): LoadOutcome {
        val url = effectiveLineupUrl()
        val name = lineupLoadName()
        // No primary playlist and no extras: there is nothing to load at all.
        if (url.isBlank()) {
            _error.value = IptvText.setupPlaylistRequired()
            return LoadOutcome.FAILED
        }
        val ownerProfileId = activeProfileId()
        val hasPlaylist = _playlist.value != null
        if (activeProfileId() != ownerProfileId) return LoadOutcome.FAILED
        _isLoading.value = !hasPlaylist
        _error.value = null
        return try {
            // With no primary playlist the extras ARE the lineup (see
            // [effectiveLineupUrl]): they are loaded and namespaced here, and
            // not merged a second time by [applyPlaylist].
            val loadedPlaylist = if (enabledPrimaryPlaylistUrl().isBlank()) {
                loadExtrasOnlyLineup()
            } else {
                loadPlaylistResilient(url, name)
            }
            if (activeProfileId() != ownerProfileId) {
                Log.w(TAG, "PLAYLIST LOAD DROPPED: profile changed mid-load")
                return LoadOutcome.FAILED
            }
            applyPlaylist(loadedPlaylist)
            if (loadedPlaylist.shrinkGuardKeptLive) {
                // B1: the fetch collapsed; the last good lineup and matches are
                // still loaded. Reuse the existing kept-live status copy.
                _error.value = keptLivePlaylistStatus()
            }
            maybeSuggestHeaderEpg(loadedPlaylist)
            markUpdated(KEY_PLAYLIST_UPDATED_AT)
            scheduleEntryHeadPrewarm()
            Log.d(TAG, "PLAYLIST LOAD SUCCESS channels=${loadedPlaylist.channels.size} source=${Redaction.url(url)}")
            // The cache-MISS path (fresh install, cleared storage, a
            // profile switch before the first load) ends up here, and the
            // synced EPG URLs are already configured — so opening the
            // Guide used to show channels with "No program data" until
            // IMPORT EPG was pressed. The cache-HIT path above already
            // asks, and this is the same ask after the fresh channel list
            // is in place. refreshIfNeeded's own guards make it safe: it
            // no-ops with no EPG URL, with a fresh guide, while an import
            // is in flight, and during the stall cooldown.
            refreshIfNeeded(forceGuide = forceGuideRefresh)
            LoadOutcome.LOADED
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (activeProfileId() != ownerProfileId) {
                Log.w(TAG, "PLAYLIST LOAD FAILURE dropped: profile changed mid-load")
                return LoadOutcome.FAILED
            }
            if (t is IptvDowngradeRedirectException) {
                // Batch D1: https->http is refused, never followed. Surface the
                // downgrade warning copy to both error lines.
                val warning = IptvText.urlDowngradeWarning()
                _draftError.value = warning
                _error.value = warning
                Log.w(TAG, "PLAYLIST LOAD BLOCKED downgrade source=${Redaction.url(url)}")
            } else {
                reportFailure(_error, t)
                Log.e(TAG, "PLAYLIST LOAD FAILED source=${Redaction.url(url)}", Redaction.throwable(t))
            }
            if (!hasPlaylist) _playlist.value = null
            LoadOutcome.FAILED
        } finally {
            if (activeProfileId() == ownerProfileId) _isLoading.value = false
        }
    }

    /** How one load pipeline ended - see [loadLineup]. */
    private enum class LoadOutcome {
        /** A lineup is in hand (or an already-loaded one was kept). */
        LOADED,

        /** The sources could not be read; nothing new was applied. */
        FAILED,
    }

    /**
     * The lineup built from the extra sources ALONE - the free-lineup shape,
     * where nothing occupies the primary slot.
     *
     * Every entry is treated as an extra, so its ids are namespaced exactly as
     * they are once a primary playlist appears: adding your own playlist later
     * must not renumber channels that favorites, zap history and remembered
     * sports picks already point at.
     */
    private suspend fun loadExtrasOnlyLineup(): IptvPlaylist {
        val entries = extraPlaylistEntries()
        check(entries.isNotEmpty()) { IptvText.setupNoSources() }
        val channels = ArrayList<IptvChannel>()
        var fetched = 0
        var keptLive = false
        var lastError: Throwable? = null
        val failures = mutableSetOf<String>()
        entries.forEach { (url, name) ->
            try {
                val loaded = repository.loadPlaylist(url, name)
                fetched += loaded.channels.size
                keptLive = keptLive || loaded.shrinkGuardKeptLive
                channels += namespacedExtraChannels(url, loaded.channels)
                if (FreeLineup.isFreeLineupEntry(url)) _freeLineupFailed.value = false
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                failures += url
                lastError = t
                if (FreeLineup.isFreeLineupEntry(url)) _freeLineupFailed.value = true
                Log.w(
                    TAG,
                    "EXTRA PLAYLIST FAILED source=${Redaction.url(url)} error=${Redaction.text(t.message)}"
                )
            }
        }
        _extraPlaylistFailures.value = failures
        if (fetched == 0) {
            throw lastError ?: IllegalStateException(IptvText.setupNoChannels())
        }
        return IptvPlaylist(
            name = entries.firstOrNull()?.second ?: FreeLineup.NAME,
            sourceUrl = entries.first().first,
            epgUrl = null,
            channels = channels.distinctBy { it.id },
            shrinkGuardKeptLive = keptLive
        )
    }

    /**
     * The same lineup, read from the playlist CACHE instead of the network -
     * the cold-start path, where the free channels must come back without a
     * fetch. Null when no extra has a cached channel list yet.
     */
    private suspend fun loadCachedExtrasLineup(): IptvPlaylist? {
        val entries = extraPlaylistEntries()
        if (entries.isEmpty()) return null
        val channels = ArrayList<IptvChannel>()
        var found = false
        entries.forEach { (url, name) ->
            val cached = runCatchingCancellable {
                repository.loadCachedPlaylist(url, name)
            }.getOrNull() ?: return@forEach
            if (cached.channels.isEmpty()) return@forEach
            found = true
            channels += namespacedExtraChannels(url, cached.channels)
        }
        if (!found) return null
        return IptvPlaylist(
            name = entries.firstOrNull()?.second ?: FreeLineup.NAME,
            sourceUrl = entries.first().first,
            epgUrl = null,
            channels = channels.distinctBy { it.id }
        )
    }

    /**
     * Parses the extra-playlist textarea and merges every additional M3U
     * into [primary]'s channel list. Failures are non-fatal: a merged
     * source that cannot load logs and is skipped so the primary playlist
     * still comes up. Channel ids are namespaced by source URL to keep
     * dedupe/EPG-match keys stable across providers.
     */
    private suspend fun mergeWithExtraPlaylists(
        primary: IptvPlaylist,
        cachedOnly: Boolean = false
    ): IptvPlaylist {
        val entries = extraPlaylistEntries()
        if (entries.isEmpty()) {
            _extraPlaylistFailures.value = emptySet()
            return primary
        }

        var added = 0
        var extraKeptLive = false
        val extraChannelLists = mutableListOf<List<IptvChannel>>()
        val failures = mutableSetOf<String>()
        for ((extraUrl, extraName) in entries) {
            if (extraUrl.equals(primary.sourceUrl?.trim(), ignoreCase = true)) {
                continue
            }
            try {
                val extra = if (cachedOnly) {
                    runCatchingCancellable {
                        repository.loadCachedPlaylist(extraUrl, extraName)
                    }.getOrNull() ?: continue
                } else {
                    repository.loadPlaylist(extraUrl, extraName)
                }
                if (extra.channels.isEmpty()) continue
                extraKeptLive = extraKeptLive || extra.shrinkGuardKeptLive
                extraChannelLists += namespacedExtraChannels(extraUrl, extra.channels)
                added += extra.channels.size
                if (!cachedOnly && FreeLineup.isFreeLineupEntry(extraUrl)) {
                    _freeLineupFailed.value = false
                }
            } catch (t: Throwable) {
                // Failures are non-fatal: the primary playlist still loads,
                // but each failed source surfaces its own failure (C4).
                if (t is CancellationException) throw t
                if (!cachedOnly) {
                    failures += extraUrl
                    if (FreeLineup.isFreeLineupEntry(extraUrl)) {
                        _freeLineupFailed.value = true
                    }
                }
                Log.w(
                    TAG,
                    "EXTRA PLAYLIST SKIPPED source=${Redaction.url(extraUrl)} " +
                        "error=${Redaction.text(t.message)}"
                )
            }
        }
        if (!cachedOnly) _extraPlaylistFailures.value = failures
        if (added == 0) return primary

        Log.d(TAG, "EXTRA PLAYLIST MERGE added=$added sources=${extraChannelLists.size}")
        return primary.copy(
            // C2: primary provider always paints before extras.
            channels = (listOf(primary.channels) + extraChannelLists)
                .flatten()
                .distinctBy { it.id },
            name = primary.name,
            shrinkGuardKeptLive = primary.shrinkGuardKeptLive || extraKeptLive
        )
    }

    fun importGuide() {
        if (allEpgUrls().isEmpty()) {
            _guideError.value = IptvText.setupEpgRequired()
            return
        }
        if (_isLoading.value) {
            _guideError.value = IptvText.setupEpgLoading()
            return
        }
        // Always forces the attempt: this is the button the viewer presses
        // BECAUSE the last one wedged, so it ignores the stall cooldown and
        // cancels whatever pass is running, whichever path started it.
        //
        // And it forces a FRESH fetch (see launchGuideImport): a recovery press
        // that goes out with the stored validators gets the same `304` the
        // automatic refresh already got, which is the two-second no-op the
        // field report came from.
        launchGuideImport(forceFresh = true)
    }

    /**
     * Stops the running pass because the viewer asked - Playlist Setup's Cancel.
     *
     * Not a re-press: nothing is restarted, and the cancelled pass writes no
     * freshness marker, so the next attempt is decided by the ordinary
     * freshness rules rather than by this tap. What it replaces is the only
     * way out the setup screen used to have - force-stop the app - for a pass the
     * viewer could see running but could not stop (the field report: a six-source
     * import on a TV guest, with LOAD refused for its whole duration).
     *
     * The pass is cancelled through the SAME handle every path starts it on
     * ([launchGuideImport]), so an entry-, migration- or line-triggered import is
     * as cancellable as a button press. The cancelled state is published here, on
     * the viewer's behalf, BEFORE the coroutine unwinds: the pass's own `finally`
     * then finds its id already closed and leaves that line alone
     * (see [GuideImportProgress.finish]), which is what keeps a cancel from
     * reading as a silent return to zero. No row is lost either way - the importer
     * only promotes a source on a complete parse, so the live guide is exactly
     * what it was, and the in-flight source's staged rows are never promoted.
     */
    fun cancelGuideImport() {
        val job = guideImportJob ?: return
        if (!job.isActive) return
        val passId = guideImportPassId
        Log.i(TAG, "GUIDE IMPORT CANCELLED by the viewer")
        job.cancel()
        // The handle is deliberately KEPT: a press of IMPORT EPG right after a
        // cancel must cancel-and-join this pass before its replacement starts
        // (see launchGuideImport), and dropping the reference here would let the
        // two unwind at the same time over one status line.
        GuideImportProgress.finish(passId, GuideImportOutcome.Cancelled)
        _isImportingGuide.value = GuideImportProgress.isRunning
    }

    /**
     * Starts the one guide import, after stopping any pass already running.
     *
     * The cancelled pass is JOINED before the replacement starts rather than
     * left to unwind underneath it: its `finally` closes the shared
     * [GuideImportProgress] pass (which would blank the new pass's status line)
     * and its repository entry is only dropped once its fetch has actually let
     * go, so a replacement that started first would join an import that is
     * already dead and inherit its cancellation.
     */
    private fun launchGuideImport(forceFresh: Boolean = false) {
        val previous = guideImportJob
        val replacingStuck = previous?.isActive == true
        previous?.cancel()
        val urls = allEpgUrls()
        val epgUrl = urls.firstOrNull().orEmpty()
        if (epgUrl.isBlank()) return
        // A2/A3: open the replacement pass BEFORE any join wait, so the press
        // is visible, its status says it is replacing a stuck import, and the
        // join is bounded instead of waiting behind a wedged attempt whose
        // watchdog has not started. The repository displacement plus the
        // importer's pre-swap ensureActive() contain the carcass after that.
        val passId = GuideImportProgress.begin(sourceCount = urls.size)
        guideImportPassId = passId
        _isImportingGuide.value = GuideImportProgress.isRunning
        if (replacingStuck) {
            GuideImportProgress.replacingStuckImport()
            Log.i(TAG, "GUIDE IMPORT REPLACING previous pass source=${Redaction.url(epgUrl)}")
        }
        guideImportJob = viewModelScope.launch {
            if (previous != null) {
                epgImportWatchdog.runWithStallRetry(epgUrl) {
                    val joined = withTimeoutOrNull(GUIDE_PREVIOUS_JOIN_TIMEOUT_MS) {
                        previous?.join()
                    }
                    if (joined == null && previous?.isActive == true) {
                        Log.w(TAG, "GUIDE IMPORT JOIN TIMEOUT previous pass still unwinding")
                    }
                }
            }
            importGuideInternal(
                epgUrl = epgUrl,
                forceFresh = forceFresh,
                displaceActive = forceFresh,
                existingPassId = passId
            )
        }
    }

    /**
     * Imports one EPG source, re-running it while the failure is the
     * profile-scoped guide database being swapped underneath the import.
     *
     * A running import holds a database connection for minutes, and the guide
     * database retires an instance across a profile change (or a tombstone
     * re-request). When that lands mid-import the batch write dies with Room's
     * "connection pool has been closed" / "already-closed object" / SQLITE_BUSY,
     * which surfaced as a permanent error banner and no guide. Re-running is
     * safe: the import stages every row under its own source key and only
     * promotes on a complete parse, and by a later attempt the database layer
     * has settled on one instance, so the attempt finishes the import.
     *
     * It used to retry exactly ONCE, which is not enough for a source whose
     * import is long enough to outlive more than one swap: the second failure
     * became the banner the user was left holding, with the guide still empty
     * on every entry. Only swap symptoms are retried, and only a bounded
     * number of times — a real failure (network, malformed guide) still fails
     * loudly on its first attempt.
     */
    private suspend fun importGuideSource(
        url: String,
        freshConnection: Boolean = false,
        forceFresh: Boolean = false,
        displaceActive: Boolean = false
    ): GuideImportOutcome {
        return withDatabaseSwapRetry(
            attempts = DB_SWAP_RETRY_LONG_ATTEMPTS,
            onRetry = { attempt, error ->
                Log.w(
                    TAG,
                    "GUIDE IMPORT RETRY $attempt after database swap " +
                        "source=${Redaction.url(url)}",
                    Redaction.throwable(error)
                )
            }
        ) {
            // A first attempt shares whatever import is already running for
            // this URL (the worker's); the watchdog's retry must not, because
            // the attempt it replaces is the one it just aborted.
            repository.importGuide(
                epgUrl = url,
                joinActiveImport = !freshConnection && !displaceActive,
                forceFresh = forceFresh,
                displaceActive = displaceActive
            )
        }
    }

    /**
     * A playlist load wrapped for the profile-scoped database swap.
     *
     * The load WRITES: it replaces every cached channel row in one transaction
     * ([IptvRepository.loadPlaylist] -> `replaceCachedPlaylistChannels`), so it
     * dies exactly the way the guide import used to when its instance is
     * retired underneath it - "attempt to re-open an already-closed object".
     * The guide import got a retry wrapper for that; the playlist paths did
     * not, which is why an automatic refresh could leave the setup panel
     * holding that exception while the cached playlist and the guide both kept
     * working. Same treatment, same over-sized budget.
     */
    private suspend fun loadPlaylistResilient(
        url: String,
        name: String?
    ): IptvPlaylist = withDatabaseSwapRetry(
        attempts = DB_SWAP_RETRY_LONG_ATTEMPTS,
        onRetry = { attempt, error ->
            Log.w(
                TAG,
                "PLAYLIST LOAD RETRY $attempt after database swap " +
                    "source=${Redaction.url(url)}",
                Redaction.throwable(error)
            )
        }
    ) {
        repository.loadPlaylist(url, name)
    }

    /**
     * Publishes a failed operation to its banner - unless the failure is a
     * database-swap symptom.
     *
     * A swap is the guide/playlist database being retired under running work,
     * not something the user can act on: the next attempt resolves a fresh
     * instance (see [withDatabaseSwapRetry]) and the cached playlist and guide
     * stay live. Reported anyway it read as
     *
     *   IllegalStateException: attempt to re-open an already-closed object:
     *     SQLiteDatabase: /data/.../<profile>.iptv_epg.db
     *
     * - a banner the user had to clear by hand while everything on the screen
     * worked. It is logged instead, so the race stays visible in logcat.
     */
    private fun reportFailure(
        target: MutableStateFlow<String?>,
        error: Throwable,
        format: ((String) -> String)? = null
    ) {
        if (isTransientDatabaseError(error)) {
            Log.w(TAG, "IGNORED DATABASE SWAP FAILURE", error)
            return
        }
        val message = if (error is IptvDowngradeRedirectException) {
            IptvText.urlDowngradeWarning()
        } else {
            buildMessage(error)
        }
        target.value = format?.invoke(message) ?: message
    }

    private suspend fun refreshIfNeeded(forceGuide: Boolean = false) {
        if (refreshJob?.isActive == true) {
            // A newly added guide line still gets its import: the pass already
            // running owns the playlist half, not this source.
            if (forceGuide) startGuideImportForNewSource()
            return
        }
        val playlistNeedsRefresh = isStale(KEY_PLAYLIST_UPDATED_AT, PLAYLIST_REFRESH_MS)
        // Where the stored window actually ENDS decides. The age gate below is
        // the secondary signal: it is what lets a guide sit 12 hours old
        // against a 20-hour window, and it says nothing at all about one whose
        // window has already run out (see GuideRefreshPolicy).
        val guideEndsAtMs = if (allEpgUrls().isNotEmpty()) guideDataEndsAt() else null
        publishGuideStatus(guideEndsAtMs)
        val guideUrgency = GuideRefreshPolicy.urgency(
            endsAtMs = guideEndsAtMs,
            nowMs = System.currentTimeMillis(),
            ageStale = isStale(KEY_EPG_UPDATED_AT, EPG_REFRESH_MS) || guideFileMoved(),
            // The blank-guide half of the rule: an empty guide imports on entry
            // even with a young marker, so a box whose background worker is
            // throttled still heals when the Guide is opened. Spaced off the
            // last pass that STARTED, whoever ran it, by the same interval the
            // stall cooldown uses - so an empty guide is not re-downloaded on
            // every open, and a failed pass does not silence it for a day.
            lastAttemptMs = prefs.getLong(KEY_EPG_ATTEMPT_AT, 0L)
        )
        // forceGuide: a NEW source line was just written and this profile has
        // not imported since, so the list it would match against has changed
        // (see startGuideImportForNewSource and the Free TV opt-in).
        val guideNeedsRefresh = allEpgUrls().isNotEmpty() &&
            (forceGuide || GuideRefreshPolicy.needsImport(guideUrgency))
        // A source the watchdog just failed stays quiet on ENTRY: the failed
        // run could not write KEY_EPG_UPDATED_AT, so every later entry saw a
        // stale guide and started another import, which wedged again. The
        // banner from that failure is what the viewer keeps seeing; the manual
        // button is how they ask for another attempt, and it skips this.
        // A newly written source line is not a provider that just wedged, so
        // the cooldown does not hold it back: an import already in flight is
        // the only reason to skip that one (§3.4).
        val guideCoolingDown = guideNeedsRefresh && !forceGuide && guideStalledRecently()
        // An import already in flight is not restarted by a staleness tick: the
        // guide is stale precisely BECAUSE that import has not finished, and
        // replacing it would restart a multi-minute download every half hour.
        // (This used to be implicit - the import shared the refresh job's
        // lifetime - and stays explicit now that it has a handle of its own.)
        // The flag half covers a pass the repository itself is running (the
        // worker's), which this ViewModel has no handle for.
        val guideBusy = guideImportJob?.isActive == true || _isImportingGuide.value
        val canImportGuide = guideNeedsRefresh && !guideCoolingDown && !guideBusy
        if (!playlistNeedsRefresh && !canImportGuide) return
        if (canImportGuide) {
            // The line the field check greps: what the window looked like and
            // how urgent it was. An entry import is never deferred by playback
            // (only the SAVE phase is paced), so URGENT means "the grid is
            // thinning right now" - import anyway.
            Log.i(
                TAG,
                "GUIDE ENTRY REFRESH urgency=$guideUrgency endsAt=$guideEndsAtMs " +
                    "forced=$forceGuide sources=${allEpgUrls().size}"
            )
        }
        refreshJob = viewModelScope.launch {
            if (playlistNeedsRefresh) {
                runCatchingCancellable { refreshPlaylistInBackground() }.onFailure { error ->
                    if (error is CancellationException) throw error
                    reportFailure(_error, error)
                    Log.e(TAG, "BACKGROUND PLAYLIST REFRESH FAILED", error)
                }
            }
            // On the shared guide handle, so the button can stop it - the
            // playlist half above keeps running on this job either way.
            if (canImportGuide) {
                // Batch D: paint the stored guide first; an entry-triggered
                // import starts only after first paint (or a bounded wait).
                awaitGuideFirstPaintBeforeImport()
                if (guideImportJob?.isActive != true && !_isImportingGuide.value) {
                    launchGuideImport()
                }
            }
        }
    }

    private fun guideStalledRecently(): Boolean =
        epgEntryImportCoolingDown(
            prefs.getLong(KEY_EPG_LAST_STALL_AT, 0L),
            System.currentTimeMillis()
        )

    /**
     * Starts a guide import because a NEW source line was just written - the
     * Free TV opt-in and the one-time source migrations (§3.4).
     *
     * Writing a guide line imports nothing by itself: the importer reads the
     * source LIST when a pass starts, so a list edit with no pass behind it
     * leaves the new feed's channels blank until somebody presses IMPORT GUIDE.
     * That is the gap that made "install Free TV and locals just fill in" false
     * even with the lines in place, on a profile whose guide was otherwise
     * fresh enough that the entry refresh correctly declined.
     *
     * An import already in flight IS the import - it is the same pass the
     * button would start, and it re-reads the list when it opens - so this does
     * not start a second one. Everything else about the pass is the ordinary
     * in-app import: no worker budget, progress shown on the setup screen.
     */
    private fun startGuideImportForNewSource() {
        if (allEpgUrls().isEmpty()) return
        if (_isImportingGuide.value || guideImportJob?.isActive == true) {
            Log.i(TAG, "GUIDE IMPORT for a new source skipped: a pass is already running")
            return
        }
        Log.i(TAG, "GUIDE IMPORT started for a newly added source sources=${allEpgUrls().size}")
        launchGuideImport()
    }

    /**
     * Republishes [guideStatus] from this profile's prefs and the window end.
     *
     * Called at the two moments the answer can change: an entry check (which
     * already read the window end to decide whether to import) and the end of
     * an import pass. Cheap on purpose - a pref read and a map walk.
     */
    private fun publishGuideStatus(endsAtMs: Long?) {
        val urls = allEpgUrls()
        val allStamps = GuideSourceStamps.read(prefs)
        // Batch B5: only configured sources may headline status. A removed
        // source's stamp can linger as history; it must never paint as "last
        // imported from" or hide a live source's freshness.
        val stamps = allStamps.filterKeys { key ->
            urls.any { it.trim().equals(key.trim(), ignoreCase = true) }
        }
        val newest = stamps.maxByOrNull { entry -> entry.value }
        val storageFailure = urls.firstNotNullOfOrNull { url ->
            GuideImportLastRunStore.get(app, url.trim())?.outcome
                ?.substringAfter("failed-storage:", missingDelimiterValue = "")
                ?.substringBefore(":")
                ?.takeIf { it.isNotBlank() }
        }
        _guideStatus.value = GuideRefreshStatus(
            endsAtMs = endsAtMs,
            lastGoodSource = newest?.key,
            lastGoodAtMs = newest?.value,
            failing = prefs.getBoolean(KEY_EPG_REFRESH_FAILING, false),
            storageFailure = storageFailure,
            sourceCount = urls.size,
            sourceStamps = stamps
        )
    }

    private suspend fun refreshPlaylistInBackground() {
        val url = effectiveLineupUrl()
        val name = lineupLoadName()
        if (url.isBlank() || _isImportingGuide.value) return
        // A6: a background refresh belongs to the profile that started it; a
        // switch while the fetch is in flight drops the completion instead of
        // applying the outgoing playlist on top of the incoming profile.
        val ownerProfileId = activeProfileId()
        val refreshedPlaylist = if (enabledPrimaryPlaylistUrl().isBlank()) {
            loadExtrasOnlyLineup()
        } else {
            loadPlaylistResilient(url, name)
        }
        if (activeProfileId() != ownerProfileId) {
            Log.w(TAG, "BACKGROUND PLAYLIST REFRESH DROPPED: profile changed")
            return
        }
        applyPlaylist(refreshedPlaylist)
        if (refreshedPlaylist.shrinkGuardKeptLive) {
            _error.value = keptLivePlaylistStatus()
        }
        markUpdated(KEY_PLAYLIST_UPDATED_AT)
        // applyPlaylist merged the extras in, so report what was applied.
        Log.d(
            TAG,
            "BACKGROUND PLAYLIST REFRESH END channels=" +
                "${_playlist.value?.channels?.size ?: refreshedPlaylist.channels.size}"
        )
    }

    private suspend fun importGuideInternal(
        epgUrl: String,
        forceFresh: Boolean = false,
        displaceActive: Boolean = false,
        existingPassId: Long = 0L
    ) {
        if (epgUrl.isBlank()) return
        _guideError.value = null
        val urls = allEpgUrls()
        // The pass records that it STARTED before it fetches anything: the entry
        // check spaces an empty guide's retries off this stamp, so a pass that
        // fails every source still counts as an attempt (the freshness marker is
        // the other thing, and it stays untouched by a pass that stored nothing).
        markUpdated(KEY_EPG_ATTEMPT_AT)
        // The pass opens FIRST and the flag mirrors it, so "an import is running"
        // and "here is how far it has got" are one fact rather than two that can
        // drift (see the field note on [isImportingGuide]). The launcher already
        // opened this pass before its bounded join wait; direct callers still
        // get the unchanged begin path here.
        val passId = if (existingPassId != 0L) {
            existingPassId
        } else {
            GuideImportProgress.begin(sourceCount = urls.size)
        }
        guideImportPassId = passId
        _isImportingGuide.value = GuideImportProgress.isRunning
        // What this pass will say when it ends (see GuideImportProgress.finish):
        // "Imported N programs", "Guide unchanged on server" or the failure.
        // Null means the pass never got a usable answer to report, and the
        // status line clears exactly as before.
        var outcome: GuideImportOutcome? = null
        // Where the live guide's schedule actually stops, published with the
        // outcome: a finished import that says nothing landed must also say the
        // guide itself is frozen (see GuideImportProgress.withStaleness).
        var guideEndsAtMs: Long? = null
        try {
            var lastError: Throwable? = null
            var imported = 0
            val outcomes = mutableListOf<GuideImportOutcome>()
            // Indexed, not counted off `imported`: that now counts LANDED
            // sources only, so deriving the progress index from it would show a
            // refused source's number twice (and never reach the last one).
            // I4: sources import in parallel, each with its own watchdog and
            // error isolation. One dead source cannot delay a healthy sibling.
            kotlinx.coroutines.coroutineScope {
                val parallel = this
                urls.mapIndexed { index, url ->
                    parallel.async {
                        GuideImportProgress.startSource(index + 1)
                        try {
                            // Watched: a source that stops sending data is aborted and
                            // re-opened once on a fresh connection, and a second stall
                            // is thrown as EpgStalledException - a banner the viewer
                            // can act on instead of a silent twenty minutes at zero.
                            // The URL is handed over so the watchdog can tell "queued
                            // behind someone else's import" from "reading": a queued
                            // source publishes nothing, and its clock must not run
                            // while it waits.
                            val sourceOutcome = epgImportWatchdog.runWithStallRetry(url) { attempt ->
                                importGuideSource(
                                    url = url,
                                    freshConnection = attempt > 0,
                                    // The button's whole point survives the watchdog's
                                    // retry: a retried recovery press is still a press.
                                    forceFresh = forceFresh,
                                    displaceActive = displaceActive
                                )
                            }
                            outcomes += sourceOutcome
                            // LANDED only, never merely "did not throw": a `304`, a
                            // refused empty feed and a zero-program promote all
                            // complete without an exception, and counting them as an
                            // import marked the whole guide fresh for 12h on a pass
                            // that stored nothing - the suppression that kept a blank
                            // guide blank. See GuideImportOutcome.landed.
                            if (sourceOutcome.landed) {
                                imported++
                                // Per SOURCE, at once: Playlist Setup's "last imported
                                // from" line reads these, and a source that really
                                // landed must be credited even when a later one in the
                                // same pass fails (§3.6).
                                GuideSourceStamps.recordSuccess(prefs, url)
                            }
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            if (t is EpgStalledException) {
                                // Read by refreshIfNeeded(): the entry stops
                                // re-attempting this provider for the cooldown window.
                                markUpdated(KEY_EPG_LAST_STALL_AT)
                            }
                            lastError = t
                            Log.e(TAG, "GUIDE IMPORT FAILED source=${Redaction.url(url)}", Redaction.throwable(t))
                        }
                    }
                }.awaitAll()
            }
            if (imported == 0) {
                // Nothing landed: the window is unchanged, and the status line
                // has to show what it still is rather than go blank.
                guideEndsAtMs = guideDataEndsAt()
                lastError?.let { throw it }
                // The answers still get reported - an empty feed is a fact the
                // viewer should see ("Feed returned no programs"), and so is a
                // `304` over an empty guide. What they must NOT do is move a
                // freshness marker, and none of them reaches the marker below
                // because this returns first.
                outcome = mergeOutcomes(outcomes)
                return
            }
            if (lastError != null) {
                // At least one source made it in; surface the failures as a
                // non-fatal warning but keep the successful guide data.
                reportFailure(
                    _guideError,
                    lastError,
                    format = IptvText::importSomeSourcesFailed
                )
                outcome = GuideImportOutcome.Failed(guideFailureLabel(lastError))
            } else {
                outcome = mergeOutcomes(outcomes)
            }
            // The freshness marker is stamped only when no source FAILED and at
            // least one LANDED (the `imported == 0` pass returned above, and a
            // source that merely answered without landing counted for
            // nothing - see GuideImportOutcome.landed). It was unconditional
            // ("at least one made it"), so one source timing out left the
            // failed source marked fresh for the whole 12 h refresh window -
            // its channels carried no programs until the next scheduled pass,
            // and `refreshIfNeeded` would not retry. A partial run therefore
            // leaves the marker alone: the next pass re-imports the set, which
            // costs a re-download but is the only way the missing source gets
            // another answer.
            if (lastError == null) {
                markUpdated(KEY_EPG_UPDATED_AT)
                markGuideFile()
                // A landed in-app import is the recovery the failing flag names,
                // so it clears that state. The worker writes these two keys and
                // used to be the only writer: a manual reimport left the guide
                // marked failing until a background pass happened to land, which
                // on a box whose worker never runs is never - the flag then read
                // "failing" over a guide the viewer had already fixed.
                clearRefreshFailure()
            } else {
                Log.w(
                    TAG,
                    "GUIDE IMPORT PARTIAL: freshness marker left alone so the failed source retries"
                )
            }
            guideEndsAtMs = guideDataEndsAt()
            val playlist = _playlist.value
            clearGuideMemory(
                buildGuideSourceKey(
                    playlist = playlist,
                    guideUrls = urls,
                    refreshTick = _guideRefreshTick.value + 1
                ),
                // The import swapped its rows in atomically (see
                // XmltvImporter), so what is on screen is still a real guide -
                // keep it while the window is re-requested rather than
                // blanking every row.
                keepItems = true,
                // Batch D: keep the grid's painted rows too; re-read in place.
                keepGrid = true
            )
            _guideRefreshTick.value += 1
            requestInitialGuideWindow()
            refreshGuideGridAfterPromotion()
            lastHandledGuideRevision =
                com.kennyb1201.kbstream.data.iptv.GuideRevision.total()
            // D3: after an import lands, pre-resolve the entry group's head
            // channels (and warm snapshot + display-name index) off entry.
            scheduleEntryHeadPrewarm()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            reportFailure(_guideError, t)
            outcome = GuideImportOutcome.Failed(guideFailureLabel(t))
            guideEndsAtMs = guideDataEndsAt()
            Log.e(TAG, "GUIDE IMPORT FAILED", t)
        } finally {
            // Scoped to THIS pass: a pass that was stopped (Cancel, a restart, a
            // profile switch) reaches here with a newer pass possibly already
            // open, and it must not blank that one's progress.
            GuideImportProgress.finish(passId, outcome, guideEndsAtMs)
            if (guideImportPassId == passId) guideImportPassId = 0L
            // Mirrored, not asserted: a newer pass still running is still true.
            _isImportingGuide.value = GuideImportProgress.isRunning
            // The pass just moved the window (or failed to): the setup screen's
            // freshness line is republished from what it left behind.
            publishGuideStatus(guideEndsAtMs)
        }
    }

    /**
     * The newest program end the live guide holds, or null when it holds none
     * (or the read itself fails - the status line then simply omits the fact).
     */
    private suspend fun guideDataEndsAt(): Long? {
        val newest = runCatching { repository.newestGuideProgramEndMs() }.getOrNull()
        return GuideRefreshPolicy.windowEnd(newest, prefs.getLong(KEY_EPG_UPDATED_AT, 0L))
    }

    /**
     * N sources' outcomes as the one line the status shows.
     *
     * A pass is one action to the viewer, so anything that actually imported
     * wins (with the total it stored); a pass where every source answered
     * `304` reports that instead, with the counts that satisfied them; and a
     * pass whose only answers were empty feeds says so - "unchanged" would be
     * a lie there, because the server's answer was a new, empty body.
     */
    private fun mergeOutcomes(outcomes: List<GuideImportOutcome>): GuideImportOutcome? {
        val imported = outcomes.filterIsInstance<GuideImportOutcome.Imported>()
        if (imported.isNotEmpty()) {
            return GuideImportOutcome.Imported(imported.sumOf { it.programs })
        }
        val unchanged = outcomes.filterIsInstance<GuideImportOutcome.Unchanged>()
        if (unchanged.isNotEmpty()) {
            return GuideImportOutcome.Unchanged(
                channels = unchanged.sumOf { it.channels },
                programsInWindow = unchanged.sumOf { it.programsInWindow }
            )
        }
        if (outcomes.any { it is GuideImportOutcome.EmptyFeedKeptLive }) {
            return GuideImportOutcome.EmptyFeedKeptLive
        }
        return null
    }

    /**
     * The failure in the viewer's words.
     *
     * The HTTP code when there is one - `Guide download failed: HTTP 404` is
     * the field case that started this (a provider answering 404 for any URL
     * but the exact signed one), and it is the only part of the provider's
     * answer the viewer can act on. Anything else keeps the message, so a stall
     * or a parse failure still reads as itself rather than as "failed".
     */
    private fun guideFailureLabel(error: Throwable): String {
        if (error is IptvDowngradeRedirectException) {
            return IptvText.urlDowngradeWarning()
        }
        if (error is XumoPartialWalkException) {
            return IptvText.importXumoPartial()
        }
        val message = error.message.orEmpty()
        val storageFailure = generateSequence(error as Throwable?) { it.cause }
            .any { it is GuideStorageException }
        val httpCode = Regex("HTTP (\\d{3})").find(message)?.value
        return when {
            storageFailure -> IptvText.importStorageFailed(
                message.ifBlank { IptvText.importStorageFull() }.take(120)
            )
            httpCode != null -> IptvText.importDownloadFailed(httpCode)
            message.isNotBlank() -> IptvText.importDownloadFailed(message.take(120))
            else -> IptvText.importDownloadFailed(error.javaClass.simpleName)
        }
    }

    /**
     * Applies a freshly obtained playlist to the guide.
     *
     * Runs on [Dispatchers.Default] deliberately. The extra-playlist merge is
     * a network load plus a list concat, and the two fingerprint comparisons
     * below walk the whole channel list — a provider playlist is a 10k+ channel
     * corpus of strings. This used to run on the caller's dispatcher, which
     * through viewModelScope means the MAIN thread, so a cached restore during
     * app startup blocked frames for the duration of both passes.
     */
    private suspend fun applyPlaylist(
        newPlaylist: IptvPlaylist,
        cachedExtrasOnly: Boolean = false
    ) =
        withContext(Dispatchers.Default) {
            // Merged here rather than at the call sites so the concat (and the
            // extra playlists' own loads) happen off the main thread too. With
            // no primary playlist the caller already built the extras into the
            // lineup ([loadExtrasOnlyLineup] / [loadCachedExtrasLineup]): those
            // channels are ALREADY namespaced, so merging again would fetch
            // them a second time and namespace the prefix twice.
            val merged = if (_playlistUrl.value.isBlank()) {
                newPlaylist
            } else if (enabledPrimaryPlaylistUrl().isBlank()) {
                // Primary is disabled: the enabled extras ARE the lineup.
                newPlaylist
            } else {
                mergeWithExtraPlaylists(newPlaylist, cachedOnly = cachedExtrasOnly)
            }
            val guideUrls = allEpgUrls()
            // A background playlist refresh usually returns the same channels, and
            // resetting the guide for it re-ran the entire lineup query (snapshot
            // rebuild + every program batch) for rows that could not have differed.
            // Compare the slice the query actually reads before deciding.
            // The SAME fixed slice requestInitialGuideWindow() asks for - not
            // _guideChannelIds, which only ever GROWS as the viewer scrolls
            // (updateGuideChannels adds ids). A fingerprint stored at load time
            // (the initial 80 ids) could therefore never match one computed
            // later with a few hundred, so after any scrolling the "playlist
            // unchanged" fast path below was dead: every 6 h background refresh
            // paid the full guide reset and lineup re-query it exists to avoid.
            val fingerprintIds = merged.channels.asSequence()
                .filterNot { it.id in _hiddenChannelIds.value }
                .take(INITIAL_GUIDE_WINDOW_SIZE)
                .map { it.id }
                .toSet()
            val fingerprint = guideWindowFingerprint(
                sourceUrl = merged.sourceUrl,
                guideUrls = guideUrls,
                channelIds = fingerprintIds,
                channels = merged.channels
            )
            val guideStillValid = fingerprint != null && fingerprint == loadedGuideFingerprint

            migrateLegacyChannelKeys(merged)
            _playlist.value = merged
            if (merged.shrinkGuardKeptLive) _error.value = keptLivePlaylistStatus()
            removeMissingHiddenChannelIds(merged)

            if (guideStillValid) {
                Log.w(TAG, "PLAYLIST APPLIED keeping loaded guide window (channels unchanged)")
                return@withContext
            }

            // Precompute the sourceKey using refreshTick + 1 BEFORE bumping the tick,
            // so loadedGuideSourceKey already matches once lineupSource re-evaluates.
            // This is what stops observeGuideRequest() from seeing a mismatch and
            // wiping guide state again right after we just populated it.
            clearGuideMemory(
                buildGuideSourceKey(
                    playlist = merged,
                    guideUrls = guideUrls,
                    refreshTick = _guideRefreshTick.value + 1
                ),
                // A background playlist reload lands here. The channels the
                // guide already shows are overwhelmingly the ones it will show
                // again, so blanking them first is what turned a silent refresh
                // into a visible "back to loading" stall.
                keepItems = true
            )
            _guideRefreshTick.value += 1
            requestInitialGuideWindow()
            loadedGuideFingerprint = guideWindowFingerprint(
                sourceUrl = merged.sourceUrl,
                guideUrls = guideUrls,
                // Same fixed slice as above, or the two reads can never agree.
                channelIds = fingerprintIds,
                channels = merged.channels
            )
        }

    private fun mergeGuideItems(lineup: List<IptvChannelWithEpg>) {
        val existing = _guideItemsByChannelId.value
        val updated = HashMap(existing)
        var changed = false
        lineup.forEach { item ->
            if (updated[item.channel.id] != item) {
                updated[item.channel.id] = item
                changed = true
            }
        }
        if (changed) _guideItemsByChannelId.value = updated
    }

    /**
     * Drops the guide's request bookkeeping, and - unless [keepItems] - the
     * loaded rows too.
     *
     * [keepItems] is for the REFRESH paths (a background playlist reload, an
     * EPG import finishing). Those re-request the window and overwrite the rows
     * as the new query lands, so dropping the rows first only blanked a guide
     * that was already correct: every row flipped back to "Loading guide…" for
     * as long as the rebuild took, which on a large guide is minutes - exactly
     * the "it is populated, then it goes back to loading for a minute" report.
     * The rows for channels the new playlist no longer carries simply stop
     * being drawn (mergePlaylistWithGuide reads the live playlist), so keeping
     * them can only ever show a program that is about to be replaced.
     *
     * The HARD paths (a changed source URL, a profile switch) still drop the
     * rows: there the old programs belong to a different guide entirely and
     * must not be shown for a moment.
     */
    private fun clearGuideMemory(
        sourceKey: String? = null,
        keepItems: Boolean = false,
        keepGrid: Boolean = false
    ) {
        if (!keepItems) _guideItemsByChannelId.value = emptyMap()
        // The grid's window reads belong to the programs that just went away.
        // Batch D: on promotion the painted grid rows are kept on screen and
        // only the read keys are dropped for an in-place re-read.
        if (keepGrid) gridWindowReads.clear() else clearGuideGrid()
        _guideChannelIds.value = emptySet()
        _pendingGuideChannelIds.value = emptySet()
        // A new source, import or playlist can hold programs a run-out channel
        // did not have, so nothing stays written off as exhausted.
        exhaustedGuideChannelIds = emptySet()
        loadedGuideSourceKey = sourceKey
        // Nothing is loaded any more, so there is no fingerprint to compare a
        // subsequent playlist refresh against (null forces the full reset).
        loadedGuideFingerprint = null
    }

    /** A6: move stored URL-derived keys onto stable name+group channel ids. */
    private fun migrateLegacyChannelKeys(playlist: IptvPlaylist) {
        val remap = playlist.channels.mapNotNull { channel ->
            if (!channel.id.startsWith("name:")) return@mapNotNull null
            val legacy = M3uParser.legacyUrlChannelId(channel.displayName, channel.streamUrl)
            legacy.takeIf { it != channel.id }?.let { it to channel.id }
        }.toMap()
        if (remap.isEmpty()) return

        val hidden = _hiddenChannelIds.value
        val migratedHidden = hidden.map { remap[it] ?: it }.toSet()
        if (migratedHidden != hidden) {
            _hiddenChannelIds.value = migratedHidden
            saveHiddenChannelIds()
        }

        val guidePrefs = Prefs.file(
            app,
            com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                app,
                "iptv_guide_preferences"
            )
        )
        val edit = guidePrefs.edit()
        var changed = false
        guidePrefs.getStringSet("favorites", emptySet<String>())?.toSet().orEmpty()
            .map { remap[it] ?: it }.toSet().let { next ->
                if (next != guidePrefs.getStringSet("favorites", emptySet<String>())?.toSet().orEmpty()) {
                    edit.putStringSet("favorites", next)
                    changed = true
                }
            }
        guidePrefs.getString("recent_channels_ordered", null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            ?.map { remap[it] ?: it }
            ?.let { next ->
                val joined = next.joinToString("\n")
                if (joined != guidePrefs.getString("recent_channels_ordered", null).orEmpty()) {
                    edit.putString("recent_channels_ordered", joined)
                    changed = true
                }
            }
        guidePrefs.getStringSet("recent_channels", emptySet<String>())?.toSet().orEmpty()
            .map { remap[it] ?: it }.toSet().let { next ->
                if (next != guidePrefs.getStringSet("recent_channels", emptySet<String>())?.toSet().orEmpty()) {
                    edit.putStringSet("recent_channels", next)
                    changed = true
                }
            }
        if (changed) edit.apply()
    }

    private fun removeMissingHiddenChannelIds(playlist: IptvPlaylist) {
        val validChannelIds = playlist.channels.asSequence().map { it.id }.toSet()
        // Never prune against a playlist that carries no channels: an empty or
        // half-parsed load would otherwise delete every hidden channel locally
        // and push that deletion to the other devices.
        if (validChannelIds.isEmpty()) return
        val cleanedIds = _hiddenChannelIds.value.intersect(validChannelIds)
        if (cleanedIds != _hiddenChannelIds.value) {
            _hiddenChannelIds.value = cleanedIds
            saveHiddenChannelIds()
        }
    }

    private fun saveHiddenChannelIds() {
        val before = prefs.getStringSet(KEY_HIDDEN_CHANNEL_IDS, emptySet()).orEmpty().toSet()
        val after = _hiddenChannelIds.value
        // Batch D2: one prefs write (set + per-item timestamps together) and
        // one sync enqueue, however many channels the bulk action hid/showed.
        val times = com.kennyb1201.kbstream.data.sync.IptvSelectionSync
            .readTimes(prefs, KEY_HIDDEN_CHANNEL_IDS)
            .toMutableMap()
        val now = System.currentTimeMillis()
        ((before - after) + (after - before)).forEach { touched -> times[touched] = now }
        prefs.edit()
            .putStringSet(KEY_HIDDEN_CHANNEL_IDS, after)
            .putString(
                com.kennyb1201.kbstream.data.sync.IptvSelectionSync.metaKey(KEY_HIDDEN_CHANNEL_IDS),
                com.kennyb1201.kbstream.data.sync.IptvSelectionSync.encodeTimes(times)
            )
            .apply()
        // Sync push: hiding channels must cross devices immediately instead
        // of riding the next unrelated iptv_config flush.
        val appCtx = app.applicationContext
        com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
            appCtx,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_IPTV,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildIptv(appCtx)
        )
    }

    private fun buildGuideSourceKey(
        playlist: IptvPlaylist?,
        guideUrls: List<String>,
        refreshTick: Int
    ): String =
        "${playlist?.sourceUrl}|${guideUrls.joinToString(",")}|$refreshTick"

    /**
     * True when the guide the app would read is not the one the freshness marker
     * was written about.
     *
     * A profile whose playlist is shared with another profile reads a guide
     * named after the playlist instead of after itself (see
     * [com.kennyb1201.kbstream.data.iptv.GuideFiles]), and the file that name
     * points at is created empty the first time it is opened — so without this
     * the marker would keep saying the guide is fresh while the guide has no
     * rows in it. The cost is the one-time re-import that sharing a guide file
     * is documented to cost, paid on the next visit to Live TV instead of up to
     * a refresh interval later; after that import the marker records the file it
     * wrote and this stops firing.
     */
    private fun guideFileMoved(): Boolean =
        !com.kennyb1201.kbstream.data.iptv.markerMatchesGuideFile(
            recordedName = prefs.getString(KEY_EPG_DB_NAME, null),
            activeName =
                com.kennyb1201.kbstream.data.iptv.db.IptvDatabase.activeFileName(app),
            profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app)
        )

    /**
     * Records the guide file [markUpdated] has just marked fresh, so a later
     * check can tell whether the marker is about the file being read
     * ([guideFileMoved]).
     */
    private fun markGuideFile() {
        prefs.edit()
            .putString(
                KEY_EPG_DB_NAME,
                com.kennyb1201.kbstream.data.iptv.db.IptvDatabase.activeFileName(app)
            )            .apply()
    }

    private fun isStale(key: String, maxAgeMs: Long): Boolean {
        val updatedAt = prefs.getLong(key, 0L)
        return updatedAt == 0L || System.currentTimeMillis() - updatedAt >= maxAgeMs
    }

    /** The worker's "refresh failing / N empty runs" state, cleared by a landed pass. */
    private fun clearRefreshFailure() {
        prefs.edit()
            .putBoolean(KEY_EPG_REFRESH_FAILING, false)
            .putInt(KEY_EPG_EMPTY_RUNS, 0)
            .apply()
    }

    private fun markUpdated(key: String) {
        prefs.edit().putLong(key, System.currentTimeMillis()).apply()
    }

    private fun buildPlaylistOnlyLineup(playlist: IptvPlaylist): List<IptvChannelWithEpg> =
        playlist.channels.map(::playlistOnlyItem)

    private fun mergePlaylistWithGuide(
        playlistOnly: List<IptvChannelWithEpg>,
        guideByChannelId: Map<String, IptvChannelWithEpg>
    ): List<IptvChannelWithEpg> = playlistOnly.map { item ->
        guideByChannelId[item.channel.id] ?: item
    }

    private fun playlistOnlyItem(channel: IptvChannel): IptvChannelWithEpg =
        IptvChannelWithEpg(
            channel = channel,
            epgChannel = null,
            epgMatchType = EpgMatchType.NO_MATCH,
            now = null,
            next = null,
            upcoming = emptyList()
        )

    /**
     * A message for the SCREEN, not a log header.
     *
     * This used to lead with the exception's class name, so the stall chip the
     * viewer reads on the TV said "EpgStalledException: EPG download stalled: no
     * data for 3 minutes" — the failure's own text is already written for a
     * viewer, and the class name told them nothing they could act on. Only a
     * throwable with nothing to say falls back to its type.
     */
    private fun buildMessage(t: Throwable): String =
        t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName

    private fun saveInputs() {
        prefs.edit()
            .putString(KEY_PLAYLIST_URL, _playlistUrl.value)
            .putString(KEY_EPG_URL, _epgUrl.value)
            .putString(KEY_EXTRA_EPG_URLS, _extraEpgUrls.value)
            .putString(KEY_PLAYLIST_NAME, _playlistName.value)
            .putString(KEY_EXTRA_PLAYLIST_URLS, _extraPlaylistUrls.value)
            .apply()
        resetDraftFromApplied()
        refreshFreeLineupRepair()

        // Cross-device sync: share the IPTV source config.
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_IPTV,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildIptv(appContext)
            )
        }
    }

    private data class GuideRequest(
        val playlist: IptvPlaylist?,
        val guideUrls: List<String>,
        val refreshTick: Int,
        val clockTick: Int,
        val channelIds: Set<String>
    )

    private companion object {
        const val TAG = "IptvViewModel"

        /** Bound on waiting for a cancelled pass before the replacement starts. */
        const val GUIDE_PREVIOUS_JOIN_TIMEOUT_MS = 5_000L

        /**
         * What the catch-up dialog says when the read FAILED, as opposed to
         * finding nothing (see [_catchupError]). Actionable, because a failed
         * provider is usually a connection or a source that is down.
         */
        val CATCHUP_FAILED_LABEL: String get() = IptvText.catchupFailed()

        /** Substrings that mark a channel/group as plausibly kid-focused. */
        const val PREFS_NAME = "iptv_prefs"
        const val KEY_PLAYLIST_URL = "playlist_url"
        const val KEY_EPG_URL = "epg_url"
        const val KEY_DECLINED_HEADER_EPG = "declined_header_epg_sources"
        const val KEY_EXTRA_EPG_URLS = "extra_epg_urls"
        const val KEY_PLAYLIST_NAME = "playlist_name"
        const val KEY_EXTRA_PLAYLIST_URLS = "extra_playlist_urls"
        const val KEY_DISABLED_SOURCES = "disabled_source_urls"
        const val KEY_SOURCE_ORDER = "source_order"
        const val KEY_PLAYLIST_APPLIED_URL = "playlist_applied_url"
        const val KEY_HIDDEN_CHANNEL_IDS = "hidden_channel_ids"
        const val KEY_PLAYLIST_UPDATED_AT = "playlist_updated_at"

        /**
         * Whether this profile's cached Free TV lineup has been through the
         * US-only filter. Device-local and profile-scoped: it is about the rows
         * in THIS profile's cache, not a preference that travels.
         */
        const val KEY_FREE_TV_US_FILTER_APPLIED = "free_tv_us_filter_applied"

        /**
         * Whether this profile has been offered the Free TV LOCALS guide.
         *
         * Device-local and profile-scoped, beside the US-filter flag and for
         * the same reason: it records what happened to THIS profile's source
         * list, not a preference that travels. Once set, the one-time migration
         * never re-adds a locals line the viewer deleted.
         */
        const val KEY_FREE_TV_LOCALS_EPG_APPLIED = "free_tv_locals_epg_applied"

        /**
         * Whether this profile has been offered the Free TV FAST platform
         * guides (Pluto, Samsung, Plex, Roku).
         *
         * Device-local and profile-scoped, beside the locals flag and for the
         * same reason: it records what happened to THIS profile's source list,
         * not a preference that travels - and once set, the one-time migration
         * never re-adds a FAST line the viewer deleted.
         */
        const val KEY_FREE_TV_FAST_EPG_APPLIED = "free_tv_fast_epg_applied"

        /**
         * The Xumo guide ADAPTER's per-profile one-time flag.
         *
         * A sibling of the two migration flags above, but with a difference
         * that matters: those record "the lines are in the field now", and this
         * one records "this profile owns the adapter at all" - because there is
         * no line whose presence could serve as the record.
         */
        const val KEY_FREE_TV_XUMO_EPG_APPLIED = FreeLineup.XUMO_EPG_APPLIED_KEY
        const val KEY_EPG_UPDATED_AT = "epg_updated_at"

        /**
         * When the stall watchdog last gave up on a guide source. Written only
         * on a loud stall failure (see [EpgStalledException]) and read only by
         * [guideStalledRecently] - profile-scoped, in the same store as the
         * freshness marker it stands in for while the provider is broken.
         */
        const val KEY_EPG_LAST_STALL_AT = "epg_last_stall_at"

        /**
         * The guide FILE [KEY_EPG_UPDATED_AT] was written about. Read only
         * together with [guideFileMoved]: a marker about a different file than
         * the app would open is a guide that has not been re-imported under its
         * new name yet.
         */
        const val KEY_EPG_DB_NAME = "epg_db_name"

        /**
         * Whether the background guide refresh has hit its bound of empty
         * passes, written by `EpgRefreshWorker` and read by the setup screen's
         * status line (§3.6).
         *
         * The schedule is never cancelled for it (that was the bug: a week of
         * failures used to end the periodic work), so this is the honest state
         * a viewer can act on rather than a silent stop.
         */
        const val KEY_EPG_REFRESH_FAILING = "epg_refresh_failing"

        /**
         * Consecutive all-sources-failed background passes, written by
         * `EpgRefreshWorker` and cleared by a landed pass from EITHER path (see
         * [clearRefreshFailure]). Only the count reaches the diagnostics; the
         * failing flag is what the setup screen shows.
         */
        const val KEY_EPG_EMPTY_RUNS = "epg_empty_runs"

        /**
         * When a guide pass last STARTED, whichever path ran it. Read by the
         * entry check to space an empty guide's retries
         * ([GuideRefreshPolicy.EMPTY_GUIDE_RETRY_MS]) instead of importing on
         * every entry.
         */
        const val KEY_EPG_ATTEMPT_AT = "epg_attempt_at"
        const val STOP_TIMEOUT_MS = 5_000L
        const val INITIAL_GUIDE_WINDOW_SIZE = 80
        const val MAX_GUIDE_CHANNELS_PER_REQUEST = 80

        /**
         * How many (channel, window) grid reads are remembered. A key is ~40
         * characters, so this is a few hundred KB at worst, and a forgotten key
         * costs one query rather than a wrong screen.
         */
        const val GRID_WINDOW_READ_MEMORY = 4_096

        // Was 240 -- too small a shared budget for a full 80-channel guide
        // load. IptvRepository targets 12 programs/channel, so a full
        // batch wants up to 80*12=960; anything less than that causes
        // loadProgramsChunked() to exhaust its budget partway through the
        // channel list and skip programs for whichever channels come
        // later in the batch order, even though their own schedules have
        // plenty of programs in the window. This covers a full request
        // with headroom.
        const val VISIBLE_GUIDE_PROGRAM_LIMIT = 960

        // Both of these are the READ half of [EpgWindow]'s contract: what the
        // grid, the detail panel and the guide search ask for. They live
        // there now so the import window cannot drift away from them again —
        // it was storing six times this window, in every profile's own guide.
        const val GUIDE_PAST_WINDOW_MS = EpgWindow.READ_PAST_MS

        // The future half. 8 hours comfortably covers 4 back-to-back ~2-hour
        // blocks so the "coming up" row (which only shows 4) has something to
        // fill it regardless of how long each channel's program blocks run.
        // This was once 2 hours, which was too narrow for exactly that; going
        // the other way (storing far beyond it) is what the guide database
        // paid for.
        const val GUIDE_FUTURE_WINDOW_MS = EpgWindow.READ_FUTURE_MS
        const val PLAYLIST_REFRESH_MS = 6 * 60 * 60 * 1000L

        /**
         * The AGE half of the entry refresh, and since guide windows decide
         * first it is the SECONDARY signal (see [GuideRefreshPolicy]): it only
         * has to catch what window end cannot - a guide that holds nothing at
         * all, and a partial pass that left one source behind while its
         * siblings kept the window ahead.
         */
        // The age rule's value lives with the rest of the entry policy, so the
        // diagnostics line and this gate cannot disagree about what "stale" is.
        const val EPG_REFRESH_MS = GuideRefreshPolicy.AGE_STALE_MS

        /**
         * How long after this ViewModel is built the guide's channel snapshot is
         * built ahead of the first entry. D3 (2026-12-18): zero - Home/startup
         * constructs this ViewModel, so the snapshot, display-name index and
         * head-channel pre-resolve begin at app start rather than first entry.
         */
        const val GUIDE_SNAPSHOT_WARM_DELAY_MS = 0L

        /**
         * How often the warm looks again while a guide import is open (spec
         * 2026-12-09, F1).
         *
         * The warm used to give up for the whole process when a pass was in
         * flight, and on a TV an auto-import commonly starts at launch - so the
         * one warm the process ever runs was a no-op and every entry paid the
         * snapshot. Polling is enough here: a pass ends in one state change and
         * the read it would start is bounded.
         */
        const val GUIDE_SNAPSHOT_IMPORT_WAIT_MS = 2_000L

        /**
         * The pause before the re-warm after an import pass ends (spec 2026-12-09,
         * F1), so the pass's own tail work - stamps, pruning, the guide's first
         * refresh - gets the disk first.
         */
        const val GUIDE_SNAPSHOT_REWARM_DELAY_MS = 5_000L

        /**
         * Batch C: pause before the beyond-viewport tail is requested, so the
         * head fill paints first without a tail query competing for the IO and
         * main-thread publish. Deliberately short: a scroll into the tail still
         * answers at once from the grid's own request path.
         */
        const val GUIDE_TAIL_PAINT_DEFER_MS = 120L

        /**
         * Batch D: how long the entry refresh gives a guide entry to compose
         * and paint before the import starts, and the cap on waiting for an
         * entry already in flight (a blank guide never draws first rows).
         */
        const val GUIDE_IMPORT_FIRST_PAINT_GRACE_MS = 600L
        const val GUIDE_IMPORT_FIRST_PAINT_MAX_WAIT_MS = 5_000L
        const val GUIDE_IMPORT_FIRST_PAINT_POLL_MS = 50L
        const val GUIDE_IMPORT_FIRST_PAINT_SETTLE_MS = 32L

        // First catch-up refresh after the guide pipeline starts, and the
        // recurring cadence for recomputing now/next with a fresh clock.
        const val GUIDE_CLOCK_FIRST_REFRESH_MS = 15_000L
        const val GUIDE_CLOCK_REFRESH_INTERVAL_MS = 2 * 60 * 1000L

        /**
         * Guide freshness is re-checked every 15th clock tick, i.e. every
         * 30 minutes. The check is one window-end read plus a pref read, and it
         * no-ops while the guide's schedule still reaches past
         * [GuideRefreshPolicy.LEAD_MS]; the worker normally refreshes it first,
         * so this fires roughly never - it is the safety net for a process that
         * stays up (and for a worker Android deferred), which is exactly the
         * TV that used to sit on a guide that had aged out from under it.
         */
        const val GUIDE_STALENESS_CHECK_EVERY_TICKS = 15
    }
}
