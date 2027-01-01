package com.kennyb1201.kbstream.ui.streams

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.badges.StreamBadgeEngine
import com.kennyb1201.kbstream.data.debrid.CloudMatch
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedAnswer
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedFile
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedOnly
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudCache
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import com.kennyb1201.kbstream.data.debrid.TorBoxInstantRules
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.player.DolbyVisionCapability
import com.kennyb1201.kbstream.data.player.EpisodeScheme
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.player.SourceAddonMemory
import com.kennyb1201.kbstream.data.player.episodeMatchContext
import com.kennyb1201.kbstream.data.reporting.AutoplayGraceTrace
import com.kennyb1201.kbstream.data.reporting.BadgeTrace
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.reporting.StreamRankReport
import com.kennyb1201.kbstream.data.reporting.TorBoxFunnel
import com.kennyb1201.kbstream.data.reporting.TorBoxTrace
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudRules
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.KidsGate
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.domain.streamengine.AutoPlayQuality
import com.kennyb1201.kbstream.domain.streamengine.AutoplayDebridWait
import com.kennyb1201.kbstream.domain.streamengine.BingeGroupResolver
import com.kennyb1201.kbstream.domain.streamengine.DebridAddons
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.domain.streamengine.RowMediaType
import com.kennyb1201.kbstream.domain.streamengine.SourceAddonPreference
import com.kennyb1201.kbstream.domain.streamengine.StreamDedup
import com.kennyb1201.kbstream.domain.streamengine.StreamKey
import com.kennyb1201.kbstream.domain.streamengine.StreamKeyOrdinals
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import com.kennyb1201.kbstream.ui.player.DolbyVisionCompat
import com.kennyb1201.kbstream.ui.player.dvPassthroughSuppressed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * SourcePicker Batch C3: carries the user's REFRESH intent into every add-on
 * coroutine without changing the shared loadAddon call shape.
 */
private class ForceRefreshElement(val value: Boolean) :
    kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<ForceRefreshElement>
}

/**
 * SourcePicker duplicate-key fix (Batch B2): carries one ordinal allocator
 * across every add-on leg of a fetch, so two installs with the same manifest
 * URL cannot both mint `#0` for the same hash row.
 */
private class FetchKeyOrdinalsElement(val value: StreamKeyOrdinals) :
    kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<FetchKeyOrdinalsElement>
}

/**
 * One stream add-on's own results, beside the merged list the picker ranks.
 *
 * The picker's main list mixes every add-on's sources and re-ranks them, so
 * once it is built "which add-on offered the file I wanted" is not readable
 * from the list at all. This keeps each add-on's contribution intact so the
 * screen can offer a tab per add-on (plus All) when more than one answered.
 */
data class StreamAddonGroup(val addonName: String, val streams: List<Stream>)

/**
 * One add-on's rows, kept with the add-on's name while the picker fills in.
 *
 * The progressive paint needs both halves: the merged list to rank, and each
 * add-on's own slice so its tab exists as soon as it has something in it (see
 * [StreamsViewModel.publishProgressive]).
 */
private data class AddonLanding(val addonName: String, val streams: List<Stream>)

/**
 * A resolved request: the ranked source list and, in parallel, the add-on each
 * source came from (null for an unknown one).
 *
 * The two travel together because the order of the list is only ever afterwards
 * filtered or re-ordered as a pair - a player that skips an addon whose links
 * are dead for this session (see [com.kennyb1201.kbstream.ui.player.SourceAddonSession])
 * needs to know whose link each row is, and that fact is only known here, where
 * the add-ons' own results are still separate.
 */
data class ResolvedSources(
    val streams: List<Stream>,
    val addons: List<String?>,
    /**
     * Whether EVERY stream add-on was collected for this answer.
     *
     * Auto-play stops collecting after the viewer's own Auto-play Wait once a
     * STRONG answer is in hand (see [AppPreferences.getAutoPlayWaitMs]), so its
     * result can be missing add-ons entirely. A partial answer may paint the picker - it is
     * a true list of real sources - but it may NOT stand as the target's
     * finished load: the fallback picker opened on one and never fetched again, 
     * so a viewer with a Plex-class add-on first and AIOStreams second saw one
     * add-on's rows, no tabs and no way out, however long they waited.
     */
    val complete: Boolean = true,
    /**
     * Whether the badge pack AND the per-add-on tabs were applied before this
     * answer returned (spec 2026-12-11, F3).
     *
     * False for the press-of-Play resolve: badges and tabs are picker concerns,
     * and awaiting them was 13.1 s of the reported 34.6 s start (see
     * `badges: ... matchMs=13110`). The picker's own load applies them, so a
     * picker opened on this answer must not treat it as the target's finished
     * load - the same rule [complete] already follows for a partial collection.
     */
    val badgesAwaited: Boolean = true,
    /**
     * The add-ons that FAILED for this answer, by their own names.
     *
     * Distinct from an empty success: an add-on that answered with nothing is
     * working, one that threw is not, and the picker says so (see the notice in
     * StreamsScreen) instead of leaving the viewer to wonder why a source they
     * expected is never in the list.
     */
    val failedAddons: List<String> = emptyList(),
    /**
     * How many rows the picker's TYPE GUARD refused for this answer (see
     * [RowMediaType]). Zero for every ordinary answer.
     *
     * Published so the empty state can say "3 source(s) were hidden because
     * they did not match this title" instead of the generic offline hint: a
     * guard that hides everything and says nothing is indistinguishable from an
     * add-on that answered nothing.
     */
    val droppedByTypeGuard: Int = 0,
    /**
     * SourcePicker Batch C6: rows the ranker dropped on the way to the picker
     * (external-link, YouTube-only and blank rows). The hidden count Batch F
     * paints adds this to [droppedByTypeGuard].
     */
    val droppedByRanker: Int = 0,
    /**
     * The saved-numbering reset the picker may offer for this answer, or null.
     *
     * Non-null only when the answer was EMPTY, the request named an episode, and
     * this show has a stored non-1:1 scheme - the one combination where the
     * empty list may be the app's own numbering being wrong rather than the
     * add-ons having nothing.
     */
    val schemeResetOffer: SchemeResetOffer? = null
)

/**
 * A show whose stored episode numbering the picker can offer to reset.
 *
 * [encoded] is the stored value as the diagnostics print it (`fe4`), so the
 * row's confirmation and the report agree; [stableShowId] is the key the store
 * is filed under, which is the key the reset must clear.
 */
data class SchemeResetOffer(val stableShowId: String, val encoded: String)

/**
 * What the picker's cached-only filter is doing to the list on screen.
 *
 * Published beside the rows because the empty state has to be able to tell
 * "this title has no sources" from "this title's sources are all uncached, and
 * the Cached-only setting is hiding them" - the second is a setting the viewer
 * can act on, the first is not.
 */
data class CachedOnlyState(
    /** Rows hidden right now. 0 whenever the filter is not hiding anything. */
    val hidden: Int = 0,
    /**
     * The setting is ON and there is no TorBox key, so no hash can be checked
     * and nothing is hidden. Worth saying out loud: otherwise the switch looks
     * broken rather than unconfigured.
     */
    val keyMissing: Boolean = false,
    /** SourcePicker Batch D3: answered checked, zero rows proven cached. */
    val nothingProven: Boolean = false
)

/**
 * Whether a finished load or resolve may clear the picker's loading flag.
 *
 * Only the request still owning `stateGeneration` settles it. A superseded
 * request and a cancelled one whose profile reset already bumped the generation
 * must leave the newer request's loading state alone (CW splash fix, Batch B).
 */
internal fun streamsLoadingSettlesFor(generation: Int, stateGeneration: Int): Boolean =
    generation == stateGeneration

@HiltViewModel
class StreamsViewModel @Inject constructor(
    application: Application,
    private val repository: AddonRepository,
    private val addonManager: AddonManager
) : AndroidViewModel(application) {

    /**
     * Whether a Dolby Vision label is worth anything on this box, resolved once
     * and reused by every rank call below (Batch D4).
     *
     * Four things have to be true for it to be: the device must advertise a DV
     * decoder to MediaCodec, the attached display must actually report DV
     * support, the viewer must not have chosen Strip All, and a learned DV
     * passthrough failure must not still be inside its TTL. Otherwise a DV copy
     * is not the better of two releases - it is one the player will strip or
     * fail on - so the ranker must not promote it on the label.
     */
    private val dolbyVisionUseful: Boolean
        get() = DolbyVisionCapability.supportsNativeDolbyVision &&
            DolbyVisionCompat.displaySupportsDolbyVision(getApplication<Application>()) &&
            AppPreferences.getDvCompatMode(getApplication<Application>()) != AppPreferences.DV_COMPAT_ALL &&
            !dvPassthroughSuppressed(
                failedAtMillis = AppPreferences.getDvPassthroughFailedAt(getApplication()),
                nowMillis = System.currentTimeMillis()
            )

    /**
     * SourcePicker Batch C1: the stamp of every input that changes what the
     * picker should paint. Recomputed per load/reopen, never cached for the
     * ViewModel's lifetime.
     */
    internal fun currentLoadStamp(): String {
        val context = getApplication<Application>()
        val enabledAddons = runCatching {
            addonManager.getEnabledAddons()
                .filter { addon -> addon.resources.contains("stream") }
                .joinToString(";") { addon ->
                    listOf(
                        addon.id,
                        addon.name,
                        addon.customName.orEmpty(),
                        addon.manifestUrl,
                        StreamKey.addonIdentity(addon.manifestUrl)
                    ).joinToString(":")
                }
        }.getOrDefault("")
        return StreamsLoadStamp.of(
            profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage
                .activeProfileId(context).orEmpty(),
            appLanguage = AppPreferences.getAppLanguage(context),
            contentLanguage = AppLanguage.preferredContentLanguage(context),
            useRanker = AppPreferences.getUseStreamRanker(context),
            dvCompatMode = AppPreferences.getDvCompatMode(context),
            cachedOnly = AppPreferences.getTorboxCachedOnly(context),
            cloudRows = AppPreferences.getTorboxCloudRows(context),
            autoPlayQuality = AppPreferences.getEffectiveAutoPlayQuality(context),
            bingeGroupPrefer = AppPreferences.getBingeGroupPrefer(context),
            bingeGroupReuse = AppPreferences.getBingeGroupReuse(context),
            preferredAudioLanguage = AppPreferences.getPreferredAudioLanguage(context),
            preferredSubtitleLanguage = AppPreferences.getPreferredSubtitleLanguage(context),
            preferDescriptiveAudio = AppPreferences.getPreferDescriptiveAudio(context),
            enabledAddons = enabledAddons,
            badgePack = StreamBadgeEngine.packIdentity(context),
            torboxKeyPresent = AppPreferences.getTorboxApiKey(context).isNotBlank(),
            dvDisplaySupports = DolbyVisionCompat.displaySupportsDolbyVision(context),
            dvPassthroughFailedAt = AppPreferences.getDvPassthroughFailedAt(context)
        )
    }

    /**
     * SourcePicker Batch C2: true only for an unchanged target + stamp inside
     * the named freshness bound. Any input change or an expired retain reloads.
     */
    internal fun canReuseLoaded(
        targetKey: String,
        currentStamp: String = currentLoadStamp(),
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = StreamsLoadStamp.canReuse(
        targetKey = targetKey,
        loadedKey = _loadedKey.value,
        loadedStamp = _loadedStamp.value,
        currentStamp = currentStamp,
        loadedAtMs = _loadedAtMs.value,
        nowMs = nowMs
    )

    /**
     * Whether a debrid service is configured at all.
     *
     * The same check [TorBoxClient] makes before it will talk to the API (see
     * [AppPreferences.getTorboxApiKey]): TorBox is the one debrid account this
     * app holds a key for, and the cached-status badges in the picker are
     * already inert without it. Reused rather than re-derived, so "does the
     * viewer have debrid" cannot mean two things.
     */
    private fun hasDebridServiceConfigured(): Boolean =
        AppPreferences.getTorboxApiKey(getApplication()).isNotBlank()

    /**
     * The add-ons whose streams the ranker should treat as debrid-served.
     *
     * Spec 2026-12-11, F2: no longer gated on THIS profile's TorBox key. A
     * debrid-first add-on is worth ranking as debrid-served whether its account
     * lives in KBStream or inside the add-on itself - AIOStreams serving
     * Real-Debrid, or a TorBox key entered only on another profile, used to make
     * the whole family invisible here while its rows still arrived. The test is
     * therefore the add-on, not the key: an install with a debrid-family add-on
     * gets the family set, and the family rule (see [DebridAddons]) decides
     * which rows those are. The TorBox key still gates the things it truly
     * needs: create, pre-mint and the cached badges.
     */
    private fun debridBackedAddons(addons: List<InstalledAddon>): Set<String> =
        DebridAddons.declaredKeys(addons)

    /** [debridBackedAddons] for the enabled install, for the paths that do not already hold it. */
    private fun debridBackedAddons(): Set<String> = debridBackedAddons(
        runCatching { addonManager.getEnabledAddons() }.getOrDefault(emptyList())
    )

    private companion object {
        const val TAG = "KBStream"

        /** Keeps the log line readable when a title is a full release name. */
        const val DESCRIBE_MAX_LABEL = 90
        const val DESCRIBE_MAX_HASH = 12

        /** Sources named in the diagnostics report, head of the list first. */
        const val RANK_REPORT_TOP = 3

        /** One add-on's own ceiling. Unchanged; the overall wait used to be this. */
        const val ADDON_TIMEOUT_MS = 15_000L

        /**
         * How long a press keeps collecting after a GOOD-ENOUGH source lands
         * (spec F6): long enough for an add-on answering at the same moment,
         * short enough that the viewer does not wait out a 20 s setting for a
         * 1080p English link that is already in hand.
         */
        const val FAST_GOOD_GRACE_MS = 1_500L

    }

    private val _streams = MutableStateFlow<List<Stream>>(emptyList())
    val streams: StateFlow<List<Stream>> = _streams.asStateFlow()

    /**
     * Each stream add-on's own sources, in the order the add-on returned them
     * (re-ranked by the same rules). Empty for the live-TV path, which has no
     * add-on, and for a single answering add-on the screen shows no tabs.
     */
    private val _addonGroups = MutableStateFlow<List<StreamAddonGroup>>(emptyList())
    val addonGroups: StateFlow<List<StreamAddonGroup>> = _addonGroups.asStateFlow()

    /**
     * The rows this fetch produced BEFORE the cached-only filter, with their
     * add-on names and their tabs.
     *
     * The filter is a VIEW over these, not a destructive drop (spec F4):
     * switching the setting off has to bring the hidden rows back without a
     * re-fetch, and a late badge answer has to mark the raw rows so a chip
     * survives a later toggle. Everything published goes through
     * [publishStreams]/[publishGroups], so the two cannot drift.
     */
    private var unfilteredStreams: List<Stream> = emptyList()
    private var unfilteredAddons: List<String?> = emptyList()
    private var unfilteredGroups: List<StreamAddonGroup> = emptyList()

    /**
     * The add-on rows BEFORE the TorBox cloud merge, with their add-on names.
     *
     * Kept apart from [unfilteredStreams] because the cloud merge is neither a
     * filter nor a one-way edit: the toggle can move while the picker is open,
     * and re-publishing from these brings every cloud row back or takes them all
     * away without a second fetch (and without doubling them, which is what
     * re-merging the already-merged list would do).
     */
    private var baseStreams: List<Stream> = emptyList()
    private var baseAddons: List<String?> = emptyList()

    /**
     * The account's cloud files that belong to the title on screen, and the
     * target they were matched for (see [requestCloudRows]).
     *
     * A file list is only current for the title it was matched against, so the
     * key is what keeps a late answer for the previous episode off this one's
     * picker - the same guard the badge pass uses.
     */
    private var cloudMatches: List<CloudMatch> = emptyList()

    /** Batch H5: name parsing runs off Main and memoizes per list version. */
    private val cloudMatchMemo = HashMap<String, List<CloudMatch>>()
    private var cloudMatchMemoVersion = -1L
    private var cloudTargetKey: String? = null

    /** Bumped per cloud question, so a superseded answer cannot merge (F1d). */
    private var cloudAsk = 0

    /**
     * The one discreet offer row's state (spec F4c/F4d).
     *
     * True only when the feature is OFF for this profile AND a cloud file
     * matches the title on screen. OFF with no match leaves the picker exactly
     * as it was before this feature existed, which is the whole point of
     * Kenny's "I don't want to see them all the time".
     */
    private val _cloudOffer = MutableStateFlow(false)
    val cloudOffer: StateFlow<Boolean> = _cloudOffer.asStateFlow()

    /**
     * The ANSWERED cached set for [cachedAnswerGeneration], or null while none
     * has arrived for the current fetch.
     *
     * Null means "no filter yet" - never "nothing is cached": that case is an
     * empty non-null set (see [TorBoxCachedAnswer]). Both are stamped with the
     * generation they answered, so a late answer for a previous title is not a
     * filter input for the new one, exactly as it is not a badge input.
     */
    private var cachedAnswer: Set<String>? = null
    private var cachedFilesAnswer: Map<String, List<TorBoxCachedFile>> = emptyMap()
    // Batch D1: hashes whose checkcached batch failed. They are neither cached
    // nor uncached, so cached-only keeps these rows visible.
    private var cachedUnjudgedAnswer: Set<String> = emptySet()
    private var cachedAnswerGeneration = -1

    /** See [CachedOnlyState]. Read by the two pickers' empty states. */
    private val _cachedOnly = MutableStateFlow(CachedOnlyState())
    val cachedOnly: StateFlow<CachedOnlyState> = _cachedOnly.asStateFlow()

    /**
     * The add-on each entry of [streams] came from, in the same order and the
     * same length (null when unknown). Published beside [streams] so a caller
     * can hand a player both halves of one list.
     */
    private val _sourceAddons = MutableStateFlow<List<String?>>(emptyList())
    val sourceAddons: StateFlow<List<String?>> = _sourceAddons.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _debug = MutableStateFlow<List<String>>(emptyList())
    val debug: StateFlow<List<String>> = _debug.asStateFlow()

    /**
     * The add-ons that FAILED for the streams on screen, by name.
     *
     * Published with the list rather than derived on the screen, because the
     * failure is only known here, where each add-on's own result still exists
     * (see [ResolvedSources.failedAddons]).
     */
    private val _addonFailures = MutableStateFlow<List<String>>(emptyList())
    val addonFailures: StateFlow<List<String>> = _addonFailures.asStateFlow()

    /**
     * How many rows the last answer's type guard refused (see [RowMediaType]).
     *
     * Beside the list rather than derived on the screen, because the count is
     * only known where the rows arrive — one add-on at a time, before the merge.
     */
    private val _droppedByTypeGuard = MutableStateFlow(0)
    val droppedByTypeGuard: StateFlow<Int> = _droppedByTypeGuard.asStateFlow()

    /** SourcePicker Batch C6: ranker-dropped rows counted beside the visible list. */
    private val _droppedByRanker = MutableStateFlow(0)
    val droppedByRanker: StateFlow<Int> = _droppedByRanker.asStateFlow()

    /** SourcePicker Batch F5/I1: rows cut by the publish-side cap, named in the count. */
    private val _sourceOverflow = MutableStateFlow(0)
    val sourceOverflow: StateFlow<Int> = _sourceOverflow.asStateFlow()

    /** SourcePicker Batch C4: failed add-ons currently being retried by name. */
    private val _retryingAddons = MutableStateFlow<Set<String>>(emptySet())
    val retryingAddons: StateFlow<Set<String>> = _retryingAddons.asStateFlow()

    /** SourcePicker Batch C1/C2: stamp and completion time of the retained load. */
    private val _loadedStamp = MutableStateFlow<String?>(null)
    val loadedStamp: StateFlow<String?> = _loadedStamp.asStateFlow()

    private val _loadedAtMs = MutableStateFlow(0L)
    val loadedAtMs: StateFlow<Long> = _loadedAtMs.asStateFlow()

    /**
     * The saved-numbering reset the EMPTY picker may offer, or null.
     *
     * Set only for the combination the reset can help: an episode query whose
     * kept list is empty while this show has a stored non-1:1 scheme (see
     * [ResolvedSources.schemeResetOffer]). Null everywhere else, so the row
     * cannot appear over a list the viewer can already play.
     */
    private val _schemeResetOffer = MutableStateFlow<SchemeResetOffer?>(null)
    val schemeResetOffer: StateFlow<SchemeResetOffer?> = _schemeResetOffer.asStateFlow()

    // The last target ("contentType:streamId") this ViewModel fetched. Lets the
    // streams screen skip a redundant re-fetch when it re-opens a target that
    // was just resolved in the background (autoselect path), so the picker
    // shows the existing result instantly instead of flashing a loading state.
    private val _loadedKey = MutableStateFlow<String?>(null)
    val loadedKey: StateFlow<String?> = _loadedKey.asStateFlow()

    /**
     * SourcePicker Batch I2: derived presentation (episode context, notices and
     * row keys) computed once per publish off Main. The pickers read this
     * snapshot instead of rescanning every stream on recomposition.
     */
    private val _presentation = MutableStateFlow(PickerPresentation())
    internal val presentation: StateFlow<PickerPresentation> = _presentation.asStateFlow()
    private var presentationAsk = 0

    /**
     * The request this ViewModel last served - stamped by BOTH publish paths
     * ([load] and [resolve]) through [noteRequest], so it cannot disagree with
     * [_loadedKey].
     *
     * Reported: a title whose sources arrived through the autoplay resolver left
     * this pointing at whatever title a picker load had served last, and
     * `refresh()` replayed exactly that - the previous title's sources, from the
     * previous profile. Neither record drives a fetch any more (the pickers hand
     * [refresh] the route target they are displaying), but the pair stays honest
     * because a second identity record that can lie is how the bug started.
     */
    private var lastRequest: StreamsRequest? = null

    private data class StreamsRequest(
        val contentType: String,
        val streamId: String,
        val runtimeMinutes: Int?,
        /**
         * The picker's own heading, kept for the TorBox cloud match.
         *
         * The cloud rules compare a release name with the TITLE, and the only
         * title this request carries is the one the picker is showing
         * ("Landman S1 E10 • The Crumbs of Hope"). Held here so REFRESH re-asks
         * the same question instead of dropping the cloud rows it had.
         */
        val displayTitle: String? = null,
        /**
         * The binge identity the request was made with, so REFRESH keeps it.
         *
         * A refresh re-asks for the SAME title; dropping the context there
         * would put the list back in ranker order on the one press a viewer
         * makes when they are looking for the provider they were bingeing on
         * (audit S-F5). Read only when the target matches, the same discipline
         * that keeps refresh from replaying another title's sources.
         */
        val bingeGroup: String? = null,
        val bingeAddonName: String? = null,
        /** Extra identity for the segment-equivalence store/order lookup. */
        val tmdbId: Int? = null,
        val seasonCount: Int? = null,
        val displayYear: Int? = null,
        val showTitle: String? = null,
        val showYear: Int? = null
    )

    /** The in-flight [load], so a second one supersedes it instead of racing it. */
    private var loadJob: Job? = null
    /** SourcePicker Batch I3: background legs cancelled when the picker leaves. */
    private var prefetchJob: Job? = null
    private var cloudJob: Job? = null

    /** Off-Main pool for the retry merge, shared so it is not a new allocation. */
    private val backgroundDispatcher = Dispatchers.Default

    /**
     * Which fetch the published state belongs to. A cosmetic pass that finishes
     * after a new target was requested must not paint its badges onto the new
     * list (see [requestCachedBadges]).
     */
    private var fetchGeneration = 0

    /**
     * True while [ticket] is still the picker's current request.
     *
     * [fetch] runs off the UI and every publication it makes is a repaint of the
     * picker that asked for it, so each one has to be conditional on the request
     * still being the current one: a newer load (another title) or a profile
     * switch (both tickets bumped, see [resetForProfileChange]) makes the older
     * answer unrepresentable rather than merely late.
     */
    private fun isCurrentRequest(ticket: Int): Boolean =
        ticket == stateGeneration && ticket == fetchGeneration

    /**
     * Owns the published state, and nothing else.
     *
     * [load] (the picker) and [resolve] (auto-play) publish to the SAME
     * _streams/_sourceAddons/_loadedKey/_isLoading, and neither path checked
     * which request it was: whichever fetch finished LAST won, regardless of
     * which target was asked for last. Auto-play resolving in the background
     * while the picker opened for another title could therefore repaint the
     * picker with the first title's sources. A publish only lands when its
     * ticket is still the newest.
     */
    private var stateGeneration = 0

    init {
        // The setting is a SYNCED pref, so it moves either from Settings on this
        // device or from a sibling TV, and either way the local edit is reported
        // on this counter (see AppPreferences.setTorboxCachedOnly). The list is
        // a view over rows this ViewModel already holds, so a toggle re-filters
        // in place - no fetch, no network, no lost scroll position beyond the
        // rows that come back.
        //
        // LAST initializer on purpose: `revision` is a StateFlow, so collect
        // emits its current value immediately, and that first pass publishes
        // through every state flow below/beside this point. Declared above them
        // it ran against null fields and crashed every picker open with an NPE
        // in publishStreams (Sentry ANDROID-15, 0.9.141), so the block must stay
        // after the last MutableStateFlow in this class.
        viewModelScope.launch {
            PrefsPayloadApplier.revision.collect { reapplyCachedOnlyFilter() }
        }
    }

    private sealed class AddonLoadResult {
        /**
         * One add-on's answer to this request, with the type guard already
         * applied: [streams] is what the picker may show, and the two counts
         * are what the guard refused (see [RowMediaType]).
         */
        data class Success(
            val addonName: String,
            val streams: List<Stream>,
            val droppedMovie: Int = 0,
            val droppedEpisode: Int = 0
        ) : AddonLoadResult()

        data class Failure(val addonName: String, val message: String?) : AddonLoadResult()
    }

    /**
     * [runtimeMinutes] is the title's own length when the screen knows it: the
     * ranker scores size as a density (GB/hour) with it and as bulk without it,
     * so a 45-minute episode's 4 GB and a two-hour film's 4 GB are not read the
     * same way (see StreamRanker).
     */
    fun load(
        contentType: String,
        streamId: String,
        runtimeMinutes: Int? = null,
        bingeGroup: String? = null,
        bingeAddonName: String? = null,
        /** The picker's heading, for the TorBox cloud match (see [cloudMatches]). */
        displayTitle: String? = null,
        /** Optional TMDB show id and season episode count for equivalence. */
        tmdbId: Int? = null,
        seasonCount: Int? = null,
        /** SourcePicker Batch D6: release year for cloud remake matching. */
        displayYear: Int? = null,
        /** SourcePicker Batch C3: a user REFRESH bypasses the repository cache. */
        forceRefresh: Boolean = false,
        /** Wrong-show Batch A1: requested show/movie title for title identity. */
        showTitle: String? = null,
        showYear: Int? = null
    ) {
        // One load at a time: a second request - the picker's REFRESH, or a new
        // target - supersedes the first. Without this the two coroutines
        // interleave, and because each one appends to `_streams` through the
        // per-add-on callback, the list could end up showing a mix of the two
        // requests' sources.
        loadJob?.cancel()
        prefetchJob?.cancel()
        prefetchJob = null
        cloudJob?.cancel()
        cloudJob = null
        noteRequest(
            contentType,
            streamId,
            runtimeMinutes,
            bingeGroup,
            bingeAddonName,
            displayTitle,
            tmdbId,
            seasonCount,
            displayYear,
            showTitle,
            showYear
        )
        // A reset offer belongs to the answer that made it: a new load for
        // another target must not leave the previous one's row on screen.
        _schemeResetOffer.value = null
        _droppedByTypeGuard.value = 0
        _droppedByRanker.value = 0
        _sourceOverflow.value = 0
        // SourcePicker Batch C4: the previous title's failures must never
        // banner over this load. SourcePicker Batch C2: the old retain stamp
        // and age stop licensing a skip while the fresh load runs.
        _addonFailures.value = emptyList()
        _retryingAddons.value = emptySet()
        _loadedStamp.value = null
        _loadedAtMs.value = 0L
        val requestStamp = currentLoadStamp()
        val generation = ++stateGeneration
        // The fetch's own ticket, handed in rather than created inside [fetch], so
        // [resolve] can check the one its publish belongs to.
        val ticket = ++fetchGeneration
        loadJob = viewModelScope.launch {
            _isLoading.value = true
            val debugLines = mutableListOf<String>()
            try {
                // Through the publish helpers, so a previous title's cached answer
                // cannot act on this one's rows and the held raw rows are cleared
                // with the visible ones.
                // A new target's cloud rows belong to the OLD target until the new
                // match lands, so they are dropped BEFORE the empty publish - dropped
                // after it, they would still be merged into the cleared list and
                // paint the previous episode's file on this one.
                cloudMatches = emptyList()
                cloudTargetKey = null
                _cloudOffer.value = false
                publishStreams(emptyList(), emptyList())
                publishGroups(emptyList())
                _debug.value = emptyList()

                // Streams appear as each addon answers, ranked as they arrive (see
                // [publishProgressive]); the final ranked/badged list replaces that
                // accumulation when every addon finished.
                //
                // The three inputs the progressive pass needs are read ONCE here:
                // the ranker switch, this request's episode and the title's add-on
                // memory are all fixed for the life of the load, and re-reading
                // them per answer would make a burst of arrivals pay for the same
                // disk reads six times.
                val progressive = mutableListOf<AddonLanding>()
                val progressiveCache = ProgressivePreparedCache()
                var progressiveArrivals = 0
                // The tabs' own order, read once: the finished answer publishes the
                // groups in the manager's settings order, and a progressive row set
                // that appeared in REPLY order would reorder the chips under the
                // viewer's focus the moment the last add-on landed (see
                // [publishProgressive]).
                val addonOrderNow = runCatching {
                    addonManager.getEnabledAddons()
                        .filter { it.resources.contains("stream") }
                        .map { it.name }
                }.getOrDefault(emptyList())
                val useRankerNow = AppPreferences.getUseStreamRanker(getApplication())
                val requestedEpisodeNow = EpisodeMatch.requestedFrom(streamId)
                val addonOutcomesNow = SourceAddonMemory.outcomes(getApplication(), streamId)
                val debridAddonsNow = debridBackedAddons()
                val resolved = fetch(
                    ticket = ticket,
                    contentType = contentType,
                    streamId = streamId,
                    debugLines = debugLines,
                    onAddonResult = { addonName, incoming ->
                        if (generation == stateGeneration) {
                            progressive += AddonLanding(addonName, incoming)
                            // The pass suspends while it ranks, so a later answer can
                            // finish first. The newest arrival is the one whose
                            // snapshot is allowed to publish; an older pass that
                            // resumes afterwards would otherwise paint the list
                            // without the rows that arrived meanwhile.
                            val thisArrival = ++progressiveArrivals
                            publishProgressive(
                                isLatest = { thisArrival == progressiveArrivals },
                                landings = progressive,
                                addonOrder = addonOrderNow,
                                runtimeMinutes = runtimeMinutes,
                                useRanker = useRankerNow,
                                requestedEpisode = requestedEpisodeNow,
                                addonOutcomes = addonOutcomesNow,
                                debridAddons = debridAddonsNow,
                                cache = progressiveCache
                            )
                        }
                    },
                    runtimeMinutes = runtimeMinutes,
                    bingeGroup = bingeGroup,
                    bingeAddonName = bingeAddonName,
                    forceRefresh = forceRefresh,
                    showTitle = EpisodeMatch.matchableShowTitle(showTitle) ?: lastRequest?.showTitle,
                    showYear = showYear ?: lastRequest?.showYear
                )

                // Cancellation alone does not cover this: there is no suspension
                // between the fetch returning and these writes, so a superseded
                // load could still publish over the newer one.
                if (generation != stateGeneration) return@launch
                _debug.value = debugLines
                publishStreams(resolved.streams, resolved.addons)
                _addonFailures.value = resolved.failedAddons
                _droppedByTypeGuard.value = resolved.droppedByTypeGuard
                _droppedByRanker.value = resolved.droppedByRanker
                _schemeResetOffer.value = resolved.schemeResetOffer
                _loadedKey.value = "$contentType:$streamId"
                _loadedStamp.value = requestStamp
                _loadedAtMs.value = System.currentTimeMillis()
                // Beside the rows, never in front of them: the account is read from
                // a 15-minute cache (or with one `mylist` call when it is stale), and
                // whatever it answers merges in when it lands (spec F1d). The picker
                // has already painted by then.
                requestCloudRows(
                    contentType = contentType,
                    streamId = streamId,
                    displayTitle = displayTitle,
                    displayYear = displayYear
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val failureLine = "streams: load failed error=${error.javaClass.simpleName}"
                debugLines += failureLine
                if (generation == stateGeneration) {
                    _debug.value = debugLines
                    PlaybackSessionTrace.note(failureLine)
                }
            } finally {
                // A superseded load or a late cancellation after a profile reset
                // must not clear the newer load's loading state.
                if (streamsLoadingSettlesFor(generation, stateGeneration)) {
                    _isLoading.value = false
                }
            }
        }
    }

    /**
     * Re-asks for the target the picker is DISPLAYING - the streams screen's
     * refresh button.
     *
     * The target is a parameter rather than replayed from [lastRequest]: a target
     * the picker is showing is a fact about the route, and its own record is what
     * let a refresh answer another title's sources (see [lastRequest]). Passing it
     * in makes a wrong replay impossible by construction instead of depending on
     * two books kept in step.
     *
     * A fresh request, not a cache read: the picker is open BECAUSE the viewer
     * wants sources, and a provider that answered thin - or that did not answer
     * in time - a moment ago is exactly what they are pressing for. Sources
     * appear per add-on as they arrive, the same as the first load.
     */
    fun refresh(
        contentType: String,
        streamId: String,
        runtimeMinutes: Int? = null,
        tmdbId: Int? = null,
        seasonCount: Int? = null
    ) {
        // The binge context is kept from the request for THIS target, and only
        // from that one: the guard is the same identity check the doc above
        // makes about the sources themselves.
        val sameTarget = lastRequest
            ?.takeIf { it.contentType == contentType && it.streamId == streamId }
        load(
            contentType = contentType,
            streamId = streamId,
            runtimeMinutes = runtimeMinutes,
            bingeGroup = sameTarget?.bingeGroup,
            bingeAddonName = sameTarget?.bingeAddonName,
            // The cloud match is the same question about the same title, so it
            // is re-asked with the same heading - a refresh must not take the
            // viewer's own file out of the list.
            displayTitle = sameTarget?.displayTitle,
            displayYear = sameTarget?.displayYear,
            tmdbId = tmdbId ?: sameTarget?.tmdbId,
            seasonCount = seasonCount ?: sameTarget?.seasonCount,
            forceRefresh = true
        )
    }

    /**
     * Forgets this show's stored episode numbering and re-asks for the SAME
     * target, from the picker's empty state.
     *
     * The correction for the cases the self-healing play path cannot reach: a
     * scheme poisoned by a file that never reached detection (a link that would
     * not open), a show whose every episode query comes back empty under the
     * stored numbering, or a viewer who is simply not going to play E1 to fix
     * E4. Clearing is `put(ONE_TO_ONE)`, which REMOVES the key - the store's own
     * spelling of 1:1 - so there is no second store API and no format change.
     *
     * Non-destructive by construction: the next file this show plays re-detects
     * and re-stores its numbering, so a reset the viewer did not need costs one
     * playback's worth of learning, not a setting.
     *
     * Never runs for a film or a live channel: neither has a stored scheme, and
     * `load` re-asks under the same target with the request's own runtime and
     * binge context, keeping its ticket and generation guards intact.
     */
    fun resetSchemeAndReload(contentType: String, streamId: String, stableShowId: String?) {
        if (EpisodeMatch.requestedFrom(streamId) == null) return
        EpisodeSchemeStore.put(getApplication(), stableShowId, EpisodeScheme.ONE_TO_ONE)
        val sameTarget = lastRequest
            ?.takeIf { it.contentType == contentType && it.streamId == streamId }
        load(
            contentType = contentType,
            streamId = streamId,
            runtimeMinutes = sameTarget?.runtimeMinutes,
            bingeGroup = sameTarget?.bingeGroup,
            bingeAddonName = sameTarget?.bingeAddonName,
            displayTitle = sameTarget?.displayTitle,
            displayYear = sameTarget?.displayYear,
            tmdbId = sameTarget?.tmdbId,
            seasonCount = sameTarget?.seasonCount
        )
    }

    /**
     * Records the target a publish is about to serve.
     *
     * Called by [load] and [resolve] alike, BEFORE they fetch: every path that
     * publishes picker state stamps both identity slots ([_loadedKey] at the
     * publish, this one here), so the two cannot split again.
     */
    private fun noteRequest(
        contentType: String,
        streamId: String,
        runtimeMinutes: Int?,
        bingeGroup: String? = null,
        bingeAddonName: String? = null,
        displayTitle: String? = null,
        tmdbId: Int? = null,
        seasonCount: Int? = null,
        displayYear: Int? = null,
        showTitle: String? = null,
        showYear: Int? = null
    ) {
        // A1: the show/movie identity comes from the explicit target title when
        // present, otherwise from the picker heading with its episode tail cut.
        val derivedShowTitle = EpisodeMatch.matchableShowTitle(showTitle)
            ?: displayTitle?.takeIf { it.isNotBlank() }?.let { heading ->
                val candidate = if (contentType == "movie") heading.trim()
                else TorBoxCloudRules.showTitleOf(heading)
                EpisodeMatch.matchableShowTitle(candidate)
            }
        val effectiveShowTitle = EpisodeMatch.matchableShowTitle(derivedShowTitle)
        val effectiveShowYear = showYear ?: displayYear
        lastRequest = StreamsRequest(
            contentType = contentType,
            streamId = streamId,
            runtimeMinutes = runtimeMinutes,
            displayTitle = displayTitle,
            bingeGroup = bingeGroup,
            bingeAddonName = bingeAddonName,
            tmdbId = tmdbId,
            seasonCount = seasonCount,
            displayYear = displayYear,
            showTitle = effectiveShowTitle,
            showYear = effectiveShowYear
        )
    }

    /** The single matcher context for this request's current source hand. */
    private fun currentMatchContext(
        streamId: String?,
        runtimeMinutes: Int?,
        streams: List<Stream>,
        season: Int? = null
    ): EpisodeMatch.Context {
        val request = lastRequest
        val effectiveStreamId = streamId ?: request?.streamId
        val requested = EpisodeMatch.requestedFrom(effectiveStreamId)
        val resolvedSeason = season ?: requested?.first
        return episodeMatchContext(
            context = getApplication(),
            streamId = effectiveStreamId,
            tmdbId = request?.tmdbId,
            runtimeMinutes = runtimeMinutes ?: request?.runtimeMinutes,
            season = resolvedSeason,
            seasonCount = request?.seasonCount,
            streams = streams,
            showTitle = request?.showTitle,
            showYear = request?.showYear
        )
    }

    /**
     * Drops the picker's state because the active PROFILE changed.
     *
     * This ViewModel is activity-scoped and shared by the TV and phone pickers,
     * and nothing reset it on a profile switch, so a picker's target, sources and
     * request crossed the profile boundary - the reported case had a refresh on
     * profile 2's title answer with profile 1's streams. Hooked where the
     * ViewModel is owned (MainActivity), keyed on the profile ID so a sync update
     * to the same profile's object does not wipe a live picker.
     *
     * Both tickets are bumped, not just the state one: an in-flight [load] is
     * cancelled, but a [resolve] that is still collecting add-ons publishes
     * unconditionally at its end and would re-stamp the cleared state with the
     * pre-switch title - it checks [fetchGeneration] for exactly this.
     */
    /**
     * SourcePicker Batch I3: leaving the picker stops every load leg that
     * spends network or TorBox quota. The retained list stays as it is; a
     * re-open reloads when its stamp is no longer reusable.
     */
    fun cancelActiveLoad() {
        loadJob?.cancel()
        loadJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        cloudJob?.cancel()
        cloudJob = null
        cloudAsk++
        cloudTargetKey = null
    }

    fun resetForProfileChange() {
        loadJob?.cancel()
        loadJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        cloudJob?.cancel()
        cloudJob = null
        stateGeneration++
        fetchGeneration++
        presentationAsk++
        _presentation.value = PickerPresentation()
        publishStreams(emptyList(), emptyList())
        publishGroups(emptyList())
        _debug.value = emptyList()
        _loadedKey.value = null
        _droppedByTypeGuard.value = 0
        _droppedByRanker.value = 0
        _sourceOverflow.value = 0
        // SourcePicker Batch C4: previous profile's failed add-on names and
        // retry state never cross the boundary. C1/C2: no retained stamp either.
        _addonFailures.value = emptyList()
        _retryingAddons.value = emptySet()
        _loadedStamp.value = null
        _loadedAtMs.value = 0L
        _schemeResetOffer.value = null
        lastRequest = null
        cloudMatches = emptyList()
        cloudTargetKey = null
        _cloudOffer.value = false
        _isLoading.value = true
    }

    // Resolve sources for a target in the background (autoselect flow) and
    // publish the result to the picker state so the streams screen can show it
    // instantly — or skip a re-fetch entirely — if it is ever opened for this
    // target afterwards.
    suspend fun resolve(
        contentType: String,
        streamId: String,
        runtimeMinutes: Int? = null,
        /**
         * Where the fast-good window's pre-mint starts (spec round 2, F1).
         *
         * The caller owns the scope, so the resolve started here outlives the
         * collection - the walk that follows joins it - and a Back press that
         * cancels the caller takes it with it. Null for a caller with no walk.
         */
        onPremintHead: ((Stream) -> Unit)? = null,
        tmdbId: Int? = null,
        seasonCount: Int? = null,
        showTitle: String? = null,
        showYear: Int? = null
    ): ResolvedSources {
        val generation = ++stateGeneration
        val ticket = ++fetchGeneration
        // A resolve publishes the SAME state a load does, so it stamps the same
        // identity records a load does. It used to publish without recording its
        // request, which is how the two records split.
        noteRequest(
            contentType = contentType,
            streamId = streamId,
            runtimeMinutes = runtimeMinutes,
            tmdbId = tmdbId,
            seasonCount = seasonCount,
            showTitle = showTitle,
            showYear = showYear
        )
        // SourcePicker Batch C4: a resolve owns the state from here, so the
        // previous request's failure banner cannot outlive it.
        _addonFailures.value = emptyList()
        _retryingAddons.value = emptySet()
        _droppedByRanker.value = 0
        _sourceOverflow.value = 0
        _loadedStamp.value = null
        _loadedAtMs.value = 0L
        val requestStamp = currentLoadStamp()
        val debugLines = mutableListOf<String>()
        try {
            val resolved = fetch(
                ticket = ticket,
                contentType = contentType,
                streamId = streamId,
                debugLines = debugLines,
                runtimeMinutes = runtimeMinutes,
                // The press-of-Play path: this resolve is on the critical path to
                // the first frame, so it stops collecting a grace after the first
                // STRONG answer instead of waiting out the slowest add-on.
                //
                // The grace is the viewer's own setting (Settings > Stream Picks &
                // Auto-play > Auto-play Wait), not a constant: it is the one number
                // that decides how much of the list Play waits for, and a viewer
                // whose add-ons are slow or whose list is deep is the one who knows
                // whether 4 s or 30 s is right. One read per press, so a change made
                // in Settings applies to the next Play without a restart.
                firstResultGraceMs = AppPreferences.getAutoPlayWaitMs(getApplication()),
                onPremintHead = onPremintHead,
                showTitle = EpisodeMatch.matchableShowTitle(showTitle) ?: lastRequest?.showTitle,
                showYear = showYear ?: lastRequest?.showYear
            )

            // The result still goes back to the caller - auto-play needs it - but
            // it only becomes the picker's state if this resolve is still the most
            // recent request. A picker load that started meanwhile owns the state,
            // and a profile switch has dropped it entirely ([resetForProfileChange]
            // bumps both tickets for this check).
            if (generation == stateGeneration && ticket == fetchGeneration) {
                _debug.value = debugLines
                publishStreams(resolved.streams, resolved.addons)
                _addonFailures.value = resolved.failedAddons
                _droppedByTypeGuard.value = resolved.droppedByTypeGuard
                _droppedByRanker.value = resolved.droppedByRanker
                _schemeResetOffer.value = resolved.schemeResetOffer
                // Only a COMPLETE collection may tell the picker this target is
                // loaded: that stamp is the picker's licence to skip its own fetch
                // (see MainActivity's Screen.Streams), so stamping a truncated
                // answer is what froze one add-on's rows into the picker forever.
                // A partial answer still paints - it is a real list - and the
                // picker that opens on it loads in full.
                //
                // Spec 2026-12-11, F3: an answer that skipped the badge pack and
                // the tabs is not the target's finished load either, for the same
                // reason. The picker opens on it and runs its own load.
                if (resolved.complete && resolved.badgesAwaited) {
                    _loadedKey.value = "$contentType:$streamId"
                    _loadedStamp.value = requestStamp
                    _loadedAtMs.value = System.currentTimeMillis()
                }
            }
            return resolved
        } finally {
            // A superseded resolve or a late cancellation after a profile reset
            // must not clear the newer request's loading state.
            if (streamsLoadingSettlesFor(generation, stateGeneration)) {
                _isLoading.value = false
            }
        }
    }

    /**
     * No matter how many add-ons are installed, a single add-on's own ceiling
     * bounds the whole wait: they all start together.
     */
    private suspend fun fetch(
        ticket: Int,
        contentType: String,
        streamId: String,
        debugLines: MutableList<String>,
        onAddonResult: (suspend (String, List<Stream>) -> Unit)? = null,
        runtimeMinutes: Int? = null,
        firstResultGraceMs: Long? = null,
        onPremintHead: ((Stream) -> Unit)? = null,
        bingeGroup: String? = null,
        bingeAddonName: String? = null,
        forceRefresh: Boolean = false,
        showTitle: String? = null,
        showYear: Int? = null
    ): ResolvedSources {
        val generation = ticket
        // A new target's groups replace the last one's as soon as this fetch
        // starts, so a background resolve cannot leave stale tabs behind.
        //
        // Gated like every other publication of this list (see [isCurrentRequest]):
        // a fetch that is no longer the picker's current request - the viewer
        // moved to another title, or a profile switch bumped both tickets - must
        // not clear the tabs the CURRENT request is drawing (spec C8).
        if (isCurrentRequest(generation)) {
            publishGroups(emptyList())
        }
        if (contentType == "channel") {
            val liveTvLabel = getApplication<android.app.Application>()
                .getString(R.string.streams_live_tv)
            val directStream = Stream(
                name = liveTvLabel,
                title = liveTvLabel,
                url = streamId
            )
            val directMsg = "Direct IPTV channel playback: bypassing add-ons"
            Log.e(TAG, directMsg)
            debugLines.add(directMsg)
            debugLines.add("contentType=channel")
            debugLines.add("streamUrl=${redactedStreamRef(streamId)}")
            return ResolvedSources(streams = listOf(directStream), addons = listOf(null))
        }

        // The engine this request will play on is chosen later, by the player
        // screen the caller opens: warm the anime verdict concurrently with
        // stream collection (Batch D2), while the request's id and media type
        // are both in hand. It is fire-and-forget and bounded inside
        // PlayerEngine.publishLaunchAnime, so the picker never awaits a serial
        // network round-trip before it paints. Live channels took the branch
        // above - there is no title to ask about.
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                PlayerEngine.publishLaunchAnime(
                    context = app,
                    streamId = streamId,
                    contentType = contentType
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "anime warm-up failed: ${e.javaClass.simpleName}")
            }
        }

        val allStreams = mutableListOf<Stream>()
        val addons = addonManager.getEnabledAddons()
        val everyStreamAddon = addons.filter { it.resources.contains("stream") }
        // Which add-ons AUTOPLAY may ask (spec 2026-12-14, F2).
        //
        // `firstResultGraceMs != null` IS the autoplay route - the Play press,
        // the deep-link resume, the next-episode advance and the promo prewarm -
        // and it is the only route whose pool is narrowed. The picker's own load
        // (and "Play Manually", which opens it) passes null and asks every
        // enabled stream add-on exactly as before, so an add-on left out of
        // autoplay still shows its rows where the viewer can press them.
        //
        // The filter is applied HERE, at collection start, so everything below
        // reads one list: the fast-good grace, the debrid-wait set, the ranker's
        // tiers, the TorBox warm and the `autoplay.start` counts. An excluded
        // debrid add-on therefore cannot hold the first-frame window open, and an
        // excluded HTTP add-on cannot close it early either.
        val autoplaySelection = AppPreferences.autoplayAddonSelection(getApplication())
        val poolStreamAddons =
            if (firstResultGraceMs != null) {
                AutoplayAddonPool.pool(
                    addons = everyStreamAddon,
                    selection = autoplaySelection,
                    keyOf = { addon -> AutoplayAddonPool.keyOf(addon.manifestUrl) }
                )
            } else {
                everyStreamAddon
            }
        // Batch H: respect the manifest's stream declaration. An add-on that
        // declares id prefixes or media types is not queried for a title it
        // says it cannot answer; legacy manifests without the declaration
        // stay accept-all.
        val streamAddons = poolStreamAddons.filter { addon ->
            com.kennyb1201.kbstream.data.addon.AddonStreamDeclaration
                .shouldQuery(addon, contentType, streamId)
        }

        if (everyStreamAddon.isEmpty()) {
            debugLines.add("No installed addon offers a 'stream' resource -- add one via Manage Add-ons.")
            return ResolvedSources(streams = emptyList(), addons = emptyList())
        }
        if (poolStreamAddons.isEmpty()) {
            // Custom, and none of the selected installs is here any more
            // (uninstalled, disabled, or the selection came from another
            // profile). Autoplay asks nothing, finds nothing, and the press falls
            // through to the picker - which loads EVERY add-on, so the viewer is
            // never left with a short list and no way to say why.
            debugLines.add(
                "Autoplay add-ons: none of the ${autoplaySelection.keys.size} selected " +
                    "add-on(s) is installed -- opening the full source list"
            )
            return ResolvedSources(streams = emptyList(), addons = emptyList())
        }
        if (streamAddons.isEmpty()) {
            debugLines.add(
                "No stream add-on declares $contentType/${redactedStreamRef(streamId)} -- skipping undeclared requests"
            )
            return ResolvedSources(streams = emptyList(), addons = emptyList())
        }

        // Spec round 2, F1: whether a resolve of a row could create, read ONCE
        // per press. It is a local answer (the setting, the resolve memo, the
        // account snapshot) and not a network call, which is why it may sit on
        // the grace's path at all. Declared outside the collection so the
        // grace's own no-I/O rule below stays readable.
        val premintMayCreate: (Stream) -> Boolean = { row ->
            TorBoxResolve.mayCreate(getApplication(), row)
        }

        // The press's chain clock (spec 2026-12-11, F5). The collection runs in
        // its own nested scope, so the stage it measures is hoisted here where
        // the one `autoplay.chain` line below can read it.
        val chainStartedAtMs = SystemClock.elapsedRealtime()
        var collectMs = 0L

        // Spec F1/F2 (2026-12-10): the stream add-ons that can still answer
        // with a DEBRID row, by their position in [streamAddons]. A good-enough
        // HTTP row may only take the fast window while this set has an
        // unanswered member, because HDHub's 1080p used to close the window
        // before AIOStreams - whose row the ranker ranks ABOVE it - answered at
        // all. Empty without a debrid account: a debrid-first add-on serves
        // nothing then, and the HTTP fast start stays exactly as it was.
        //
        // Classified by URL identity plus capability declaration through
        // [DebridAddons.isDebridAddon], never by a display name (Batch D4), so
        // a spoof name neither buys the debrid tier nor holds the press open.
        // The same declared set is what the ranker's debrid tier reads (see
        // [debridBackedAddons]) - one identity rule for waiting, ranking and
        // attribution (F3).
        //
        // No TorBox-key gate: the add-on is the fact, and its account may live
        // inside the add-on itself. Still gated on the grace, because the
        // picker's own load waits for every add-on and has no window to earn.
        val debridCapable: Set<Int> =
            if (firstResultGraceMs != null) {
                streamAddons.indices.filterTo(mutableSetOf()) { index ->
                    DebridAddons.isDebridAddon(streamAddons[index])
                }
            } else {
                emptySet()
            }
        // The family set the ranker, the fast window and the attribution read
        // (F2/F3): empty unless such an add-on is installed, so an install with
        // none behaves exactly as before.
        val debridAddons = debridBackedAddons(streamAddons)

        // Whether the collection below stopped before every add-on answered.
        // Declared outside the scope so the returned answer can say so.
        var complete = true

        val results: List<AddonLoadResult> = supervisorScope {
            // A channel rather than awaitAll: the caller may be allowed to stop
            // collecting early (auto-play), and awaitAll cannot express "these
            // answered, those are still out". Every add-on is still STARTED
            // together, so this is not serialising anything.
            //
            // Each answer is tagged with the add-on's position in
            // [streamAddons] - which IS the settings order, because that list
            // is [AddonManager.getEnabledAddons] (the manager's own managed
            // order). Answers land in whatever order the network returns them,
            // and that used to be the order the picker published: the add-on
            // chips and the per-add-on slices came out in reply order, so
            // moving an add-on up in Settings changed nothing on the streams
            // screen. Tagged here, sorted below.
            val outcomes = Channel<Pair<Int, AddonLoadResult>>(Channel.UNLIMITED)
            // One ordinal counter per fetch, shared by every add-on leg.
            val keyOrdinals = StreamKeyOrdinals()
            val jobs = streamAddons.mapIndexed { index, addon ->
                launch(ForceRefreshElement(forceRefresh) + FetchKeyOrdinalsElement(keyOrdinals)) {
                    // trySend, not send: a straggler may finish in the window
                    // between the cancel below and the channel closing, and a
                    // late answer nobody wants must not throw out of the scope.
                    outcomes.trySend(
                        index to
                            loadAddon(
                                addon = addon,
                                contentType = contentType,
                                streamId = streamId,
                                debugLines = debugLines,
                                onAddonResult = onAddonResult,
                                runtimeMinutes = runtimeMinutes,
                                showTitle = showTitle,
                                showYear = showYear
                            )
                    )
                }
            }

            val collected = mutableListOf<Pair<Int, AddonLoadResult>>()
            // ONE grace window per press, not one per answer (2026-12-03).
            //
            // The grace used to be decided per WAIT, which is right for the
            // weak-head rule and wrong for its cost: every answer restarted a
            // full Auto-play Wait, so six add-ons answering a second apart spent
            // six graces on the path to the first frame. The 19:26 paste
            // measured it - `playback.resolve=26656ms` on a press whose six
            // add-ons' own work was 10.8 s of AIOStreams HTTP. The window now
            // opens once, when the collection first holds a STRONG startable
            // row, and every later answer is only waited for inside it.
            var graceOpenedAtMs = 0L
            // The SHORT window a good-enough source earns (spec F6), opened the
            // first time the hand holds one. It runs beside the viewer's own
            // Auto-play Wait rather than replacing it: whichever closes first
            // ends the collection, so a slow add-on cannot hold a press that has
            // a 1080p English source in hand, and a hand without one still waits
            // exactly as long as the setting says.
            var fastOpenedAtMs = 0L
            // D5: premint starts as soon as a hash head can be preminted,
            // overlapping the rest of collection instead of waiting for fastNow.
            var premintStarted = false
            // F3: the class of the row that opened that window, in the report's
            // own words (see [AutoPlayQuality.fastClass]). `none` = it never
            // opened, which is also the pure rule's word for it.
            var fastHeadKind = AutoPlayQuality.CLASS_NONE
            val loopStartedAtMs = SystemClock.elapsedRealtime()
            // `fast-good`, `wait-expired`, `debrid-deadline` or `all-answered`,
            // for the one line this press reports (see AutoplayGraceTrace), and
            // WHICH deadline reached it (spec 2026-12-11, F1).
            var closeReason = "all-answered"
            var closeClock = "none"
            // Spec F3: the hashes this press has already sent to the cached
            // check, and how many of them there were - the count is F4's
            // `cachedChecked` word, which tells a cold-process fast close from
            // a memo-warm one.
            val askedHashes = HashSet<String>()
            var cachedChecked = 0
            val answerChecks = mutableListOf<Job>()
            // F3 (2026-12-16): probe the head inside the grace window, deduped
            // by URL. Verdicts gate fastNow and feed failure memory.
            val probeResults = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
            val launchedProbes = HashSet<String>()
            val probeJobs = mutableListOf<Job>()
            var probeVerdictWord = "skipped"
            var probeFamilyWord = "none"
            var demotedByMemory = 0
            var probeInFlight = false
            // D3: share the app OkHttp pool/TLS sessions; never a fresh client
            // per press.
            val probeClient = com.kennyb1201.kbstream.data.network.BaseHttpClient.get()
            try {
            while (collected.size < streamAddons.size) {
                // The wait-all case (the picker) keeps waiting for every
                // add-on, each of which is already bounded by its own 15 s
                // timeout. The auto-play case stops [firstResultGraceMs] after
                // the collection holds a row it could start with a LINK.
                //
                // The grace is decided per WAIT from the hand in front of it,
                // not set once from the first answer: a hash-first answer used
                // to hold the collection open to the full window, so a second
                // add-on answering with a playable row at 9 s still paid the
                // rest of a 17 s wait before auto-play could start. It is also
                // earned by the RIGHT KIND of row now (2026-10-27 weak-head
                // amendment): a hand whose best row is a hash - or one the
                // episode rules or the viewer's ceiling exclude - is WEAK, and
                // stays open for the add-on still out, because a slower add-on's
                // direct row beats resolving the fastest add-on's hash, and that
                // resolve is a round trip the grace exists to keep off the path
                // to the first frame. Strong = short grace; empty or weak = keep
                // listening (each add-on still bounded by its own 15 s) until
                // something startable is there or everyone has answered. The
                // picker's own load passes no grace at all, so its wait is the
                // full window whatever the head is.
                val strongNow = firstResultGraceMs != null &&
                    collected.isNotEmpty() &&
                    hasStartableRow(collected) &&
                    hasStrongHead(collected, streamId, runtimeMinutes)
                if (strongNow && graceOpenedAtMs == 0L) {
                    graceOpenedAtMs = SystemClock.elapsedRealtime()
                }
                // F1: whether a debrid-capable add-on is still out is re-read
                // every pass, because an answer on the line below removes one
                // from this count - and the last one answering is what may let
                // an HTTP row already in hand take the window.
                val debridOutstandingNow = debridOutstanding(debridCapable, collected)
                // The head is read ONCE per pass: it both earns the short
                // window and names the row whose resolve starts inside it
                // (spec F1).
                val goodHead = if (firstResultGraceMs != null && collected.isNotEmpty()) {
                    goodEnoughHead(
                        collected,
                        streamId,
                        runtimeMinutes,
                        debridOutstandingNow,
                        debridAddons
                    )
                } else {
                    null
                }
                // 6918 F1: a head releases BOTH clocks only when it is proven
                // debrid class and plainly English. A dub or silent head is held
                // as the fallback while a debrid-capable add-on is still out, so
                // the fast window cannot close the collection over an add-on the
                // ranker would have put first.
                val headReleases = goodHead != null &&
                    headReleasesHold(goodHead, collected, debridAddons)
                val headUrl = goodHead?.url?.takeIf { it.isNotBlank() }
                if (firstResultGraceMs != null && headUrl != null && headUrl !in launchedProbes) {
                    val remainingGrace = (firstResultGraceMs -
                        (SystemClock.elapsedRealtime() - loopStartedAtMs)).coerceAtLeast(0L)
                    if (remainingGrace > 0L) {
                        launchedProbes += headUrl
                        val headers = goodHead.requestHeaders ?: emptyMap()
                        probeFamilyWord = com.kennyb1201.kbstream.ui.player.MpvHostTally
                            .registrableDomain(com.kennyb1201.kbstream.data.addon.hostOfUrl(headUrl))
                            ?: "none"
                        probeVerdictWord = "timeout"
                        probeInFlight = true
                        val timeoutMs = remainingGrace.coerceAtMost(
                            com.kennyb1201.kbstream.ui.player.SourcePlaybackProbe.TIMEOUT_MS
                        )
                        probeJobs += viewModelScope.launch(Dispatchers.IO) {
                            val live = com.kennyb1201.kbstream.ui.player.SourcePlaybackProbe
                                .rangedGetServable(probeClient, headUrl, headers, timeoutMs)
                            probeResults[headUrl] = live
                            if (live) {
                                probeVerdictWord = "live"
                            } else {
                                probeVerdictWord = "dead"
                                com.kennyb1201.kbstream.data.player.HostFailureMemory.noteFailure(
                                    com.kennyb1201.kbstream.data.addon.hostOfUrl(headUrl),
                                    "probe",
                                    SystemClock.elapsedRealtime()
                                )
                                demotedByMemory += 1
                            }
                            probeInFlight = false
                        }
                    }
                }
                // D5: the may-create veto is inside TorBoxInstantRules.shouldPremint
                // and is preserved exactly; only the timing moves earlier.
                if (goodHead != null && onPremintHead != null && !premintStarted &&
                    TorBoxInstantRules.shouldPremint(goodHead, premintMayCreate)
                ) {
                    premintStarted = true
                    onPremintHead(goodHead)
                }
                val headProbeResult = headUrl?.let { probeResults[it] }
                val headLive = headUrl == null || headProbeResult == true
                val fastNow = headReleases && headLive &&
                    !AutoplayDebridWait.holdOpen(
                        debridOutstanding = debridOutstandingNow,
                        hasDebridHead = headReleases,
                        headIsProbed = headUrl != null && headProbeResult == true
                    )
                if (fastNow && fastOpenedAtMs == 0L) {
                    fastOpenedAtMs = SystemClock.elapsedRealtime()
                    if (goodHead != null) {
                        // F3: name the class of the row that earned the window,
                        // through the same pure rule that earned it.
                        fastHeadKind = fastHeadClass(collected, goodHead, debridAddons)
                        // F1: the resolve of the head starts HERE, overlapping
                        // the grace the press was already paying, instead of
                        // after the collection closes. The row is proven cached
                        // (that is why goodEnoughHead accepted it); the pure
                        // rule vetoes a row whose resolve could create, so
                        // nothing is written to the account for a pick that may
                        // never happen. The caller owns the scope, so the walk
                        // that follows joins this run and a Back press takes it
                        // with the screen.
                        if (!premintStarted && onPremintHead != null &&
                            TorBoxInstantRules.shouldPremint(goodHead, premintMayCreate)
                        ) {
                            premintStarted = true
                            onPremintHead(goodHead)
                        }
                    }
                }
                // Spec 2026-12-11, F1. Round 1 gated only the 1.5 s window, so
                // the viewer's own Auto-play Wait still closed on an HTTP head
                // while AIOStreams was out - `reason=wait-expired` with the
                // debrid add-on still unanswered. While a debrid-capable add-on
                // is outstanding AND no debrid-class head is in hand, the wait
                // clock may not close the collection: it runs to the press + one
                // add-on timeout, which every outstanding add-on is guaranteed
                // to have answered, failed or timed out by. A debrid head in
                // hand, no debrid add-on installed, or the last one answering
                // all drop the hold on the next pass, so the wait setting is
                // otherwise untouched.
                // F4 (spec 2026-12-14): a head that is only a hash has no link
                // to have opened. While a debrid add-on is still out, that head
                // is not yet evidence the press can start, and the 15:03 paste
                // closed fast on exactly one and then failed its first picks on
                // open. `probed` here means "there is a URL that could have been
                // tried", which is the only kind of head this window may trust.
                val debridHeldOpen =
                    AutoplayDebridWait.holdOpen(
                        debridOutstanding = debridOutstandingNow,
                        hasDebridHead = headReleases,
                        // A URL head releases only after a live probe verdict;
                        // a hash head has no link yet and stays unprobed.
                        headIsProbed = headUrl != null && headProbeResult == true
                    )
                val graceLeftMs = if (graceOpenedAtMs > 0L && firstResultGraceMs != null) {
                    AutoplayDebridWait.graceCloseAtMs(
                        graceOpenedAtMs = graceOpenedAtMs,
                        waitMs = firstResultGraceMs,
                        pressStartedAtMs = loopStartedAtMs,
                        hold = debridHeldOpen
                    ) - SystemClock.elapsedRealtime()
                } else {
                    null
                }
                val fastLeftMs = if (fastOpenedAtMs > 0L) {
                    fastOpenedAtMs + FAST_GOOD_GRACE_MS - SystemClock.elapsedRealtime()
                } else {
                    null
                }
                // Whichever window is open and closest. Both can be open: a
                // strong hand earns the viewer's wait and a good-enough row in
                // it earns the short one, and the press gets the shorter.
                val leftMs = listOfNotNull(graceLeftMs, fastLeftMs).minOrNull()
                val probeWaiting = probeInFlight &&
                    headUrl != null && probeResults[headUrl] == null
                val next =
                    when {
                        // The window this press was given is spent: stop asking
                        // for more, exactly as a timeout would. Without this the
                        // leftover would be a zero timeout that reads as a
                        // straggler and not as the viewer's own limit.
                        leftMs != null && leftMs <= 0L -> null
                        probeWaiting -> withTimeoutOrNull(
                            (leftMs ?: firstResultGraceMs ?: 250L).coerceAtMost(150L)
                        ) { outcomes.receive() }
                        leftMs != null -> withTimeoutOrNull(leftMs) { outcomes.receive() }
                        else ->
                            withTimeoutOrNull(ADDON_TIMEOUT_MS + 2_000L) { outcomes.receive() }
                    }
                if (next == null) {
                    if (probeWaiting && headUrl != null && probeResults[headUrl] == null) {
                        val nowMs = SystemClock.elapsedRealtime()
                        val graceOpen = graceOpenedAtMs > 0L && firstResultGraceMs != null &&
                            AutoplayDebridWait.graceCloseAtMs(
                                graceOpenedAtMs = graceOpenedAtMs,
                                waitMs = firstResultGraceMs,
                                pressStartedAtMs = loopStartedAtMs,
                                hold = debridHeldOpen
                            ) > nowMs
                        if (graceOpen) continue
                    }
                    // An empty or weak hand waited the full window (every add-on
                    // has now either answered or run out its own 15 s), and a
                    // strong hand had its grace. Either way nobody is still
                    // answering that collection should wait for.
                    //
                    // Spec 2026-12-11, F1: the reason is read from the clock
                    // that ACTUALLY reached its deadline, recomputed AFTER the
                    // wait. Deciding it from `fastLeftMs` as computed before
                    // the wait named every waited-out close "wait-expired" -
                    // the field paste read `reason=wait-expired waited=4147ms
                    // waitSetting=10` beside `debridOutstanding=1`.
                    val closedAt = SystemClock.elapsedRealtime()
                    val graceCloseAt = if (graceOpenedAtMs > 0L && firstResultGraceMs != null) {
                        AutoplayDebridWait.graceCloseAtMs(
                            graceOpenedAtMs = graceOpenedAtMs,
                            waitMs = firstResultGraceMs,
                            pressStartedAtMs = loopStartedAtMs,
                            hold = debridHeldOpen
                        )
                    } else {
                        null
                    }
                    val fastCloseAt = if (fastOpenedAtMs > 0L) {
                        fastOpenedAtMs + FAST_GOOD_GRACE_MS
                    } else {
                        null
                    }
                    val clock = AutoplayDebridWait.closeClock(
                        fastLeftMs = fastCloseAt?.let { it - closedAt },
                        graceLeftMs = graceCloseAt?.let { it - closedAt }
                    )
                    closeClock = if (clock == AutoplayDebridWait.CLOCK_WAIT && debridHeldOpen) {
                        AutoplayDebridWait.CLOCK_DEBRID
                    } else {
                        clock
                    }
                    closeReason = AutoplayDebridWait.closeReason(clock, debridHeldOpen)
                    complete = false
                    break
                }
                // F3: one batched cached check for THIS answer, beside the
                // collection. Its answer lands in the memo the next pass reads,
                // so on a cold process a cached hash head can open the short
                // window where it used to wait out the full Auto-play Wait. It
                // is read-only, deduped across answers, and one press cannot
                // ask past the scope the badge pass covers.
                if (firstResultGraceMs != null) {
                    val answer = next.second
                    if (answer is AddonLoadResult.Success) {
                        val fresh = TorBoxInstantRules.freshHashes(
                            rows = answer.streams,
                            alreadyAsked = askedHashes,
                            limit = TorBoxInstantRules.MAX_COLLECT_CHECKED - askedHashes.size
                        )
                        if (fresh.isNotEmpty()) {
                            askedHashes += fresh
                            cachedChecked += fresh.size
                            answerChecks += viewModelScope.launch {
                                TorBoxClient.checkCached(getApplication(), fresh)
                            }
                        }
                    }
                }
                collected += next
            }
            } finally {
                // Collection closed, or the press was cancelled: the early
                // checks stop with it. A result that already landed stays in
                // the memo, where the walk and the badge pass read it.
                answerChecks.forEach { it.cancel() }
            }
            // F3: consume the probe verdict inside the grace the viewer already
            // configured, then stop any probe still in flight.
            if (firstResultGraceMs != null && probeJobs.isNotEmpty()) {
                val remaining = (loopStartedAtMs + firstResultGraceMs -
                    SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                if (remaining > 0L) {
                    withTimeoutOrNull(remaining) { probeJobs.forEach { it.join() } }
                }
                probeJobs.forEach { it.cancel() }
            }
            // The collection is over: this is the one stage of the press's
            // chain that is measured here (spec 2026-12-11, F5).
            collectMs = SystemClock.elapsedRealtime() - loopStartedAtMs
            // One line per press, and only for the auto-play route: the picker's
            // own load passes no grace at all, and a press that waited for every
            // add-on closed for its own reason (see AutoplayGraceTrace).
            if (firstResultGraceMs != null) {
                val pickNow = headPick(collected, streamId, runtimeMinutes)
                AutoplayGraceTrace.note(
                    AutoPlayQuality.graceLine(
                        reason = closeReason,
                        waitedMs = SystemClock.elapsedRealtime() - loopStartedAtMs,
                        answered = collected.size,
                        addons = streamAddons.size,
                        cachedChecked = cachedChecked,
                        fastHead = fastHeadKind,
                        debridOutstanding = debridOutstanding(debridCapable, collected),
                        // 6918 F6: which add-on was still out, by family.
                        outstanding = debridOutstandingNames(debridCapable, collected, streamAddons),
                        // The HEAD, not the pick (spec 2026-12-11, F2): this
                        // is the row the answer-order hand would start, and it
                        // is not the row the walk plays - the ranked, deduped
                        // and fenced list is built after this line. The true
                        // pick names its own row in `autoplay.pick`.
                        head = pickNow,
                        // Spec 2026-12-11, F7: the fields that name WHICH
                        // mechanism fired. Read from the same facts the rules
                        // read, so a paste cannot disagree with the head.
                        waitSetting = firstResultGraceMs / 1000L,
                        debridCapable = debridCapable.size,
                        debridAnswered = AutoplayDebridWait.answeredWord(
                            debridAnswerKinds(debridCapable, collected)
                        ),
                        headAddon = headAddonWord(pickNow, collected),
                        headClass = pickNow?.let { row ->
                            AutoPlayQuality.fastClass(
                                stream = row,
                                addonOf = addonOfCollected(collected),
                                debridAddons = debridAddons,
                                cachedHashes = TorBoxClient.knownCached(listOf(row.infoHash))
                            )
                        } ?: AutoPlayQuality.CLASS_NONE,
                        closeClock = closeClock,
                        // F2 (spec 2026-12-14): which pool this press was allowed
                        // to ask, as a count only - never a name or a URL.
                        pool = AutoplayAddonPool.poolWord(
                            selection = autoplaySelection,
                            poolSize = streamAddons.size
                        ),
                        ranker = AppPreferences.getUseStreamRanker(getApplication()),
                        torboxKey = if (hasDebridServiceConfigured()) "profile" else "none",
                        probe = probeVerdictWord,
                        family = probeFamilyWord,
                        demoted = demotedByMemory
                    )
                )
            }
            if (collected.size < streamAddons.size) {
                // Stragglers are no longer waited for, so stop their work too:
                // a request nobody will read must not keep a network call (or
                // this scope) alive on the path to the first frame.
                jobs.forEach { it.cancel() }
            }
            outcomes.close()
            // Settings order, not answer order (see the tag above). A partial
            // collection - auto-play stopped after the first answer - sorts the
            // same way, so its slices are still the leading add-ons' own.
            collected.sortedBy { it.first }.map { it.second }
        }

        if (!complete) {
            val line = "collection stopped early: ${results.size}/${streamAddons.size} addons answered"
            Log.w(TAG, line)
            debugLines.add(line)
        }

        results.forEach { result ->
            when (result) {
                is AddonLoadResult.Success -> {
                    debugLines.add(
                        "${Redaction.label(result.addonName)}: ${result.streams.size} result(s) for " +
                            "$contentType/${redactedStreamRef(streamId)}"
                    )
                    allStreams += result.streams
                }
                is AddonLoadResult.Failure -> {
                    debugLines.add(
                        "${Redaction.label(result.addonName)}: FAILED -- ${Redaction.label(result.message)}"
                    )
                }
            }
        }

        // One line per request, beside the per-add-on ones above: those count
        // what each add-on RETURNED, this says what the type guard took out of
        // it and of which shape. Split, because a capture has to be able to say
        // whether the wrong answer was film-shaped or episode-shaped - and on an
        // empty list, whether the guard or the add-ons made it empty.
        val droppedMovie =
            results.filterIsInstance<AddonLoadResult.Success>().sumOf { it.droppedMovie }
        val droppedEpisode =
            results.filterIsInstance<AddonLoadResult.Success>().sumOf { it.droppedEpisode }
        val droppedByTypeGuard = droppedMovie + droppedEpisode
        val typeGuardLine =
            if (droppedByTypeGuard > 0) {
                val line = "type guard: dropped $droppedMovie movie-typed / " +
                    "$droppedEpisode episode-typed row(s)"
                Log.w(TAG, line)
                debugLines.add(line)
                line
            } else {
                null
            }

        val useRanker = AppPreferences.getUseStreamRanker(getApplication())
        // The episode this request is for, when its id names one: the ranker
        // keeps a source that declares another episode of the same season out
        // of the head of the list, which is the position the picker and
        // auto-play both take from.
        val requestedEpisode = EpisodeMatch.requestedFrom(streamId)

        // An EMPTY answer on a stored non-1:1 scheme is the one empty list the
        // app itself may be responsible for, and it is made VISIBLE, never fed
        // back into the store: emptiness carries no direction (an add-on outage,
        // an unreleased episode and a geo-block all look exactly like this), and
        // clearing a genuine `sp2` because AIOStreams was down would break the
        // next binge on this device in a way that looks identical to the bug.
        // The picker offers an explicit reset on the strength of this instead.
        var schemeLine: String? = null
        val schemeResetOffer =
            if (requestedEpisode != null && allStreams.isEmpty()) {
                val root = EpisodeMatch.seriesRootFrom(streamId)
                val requestTmdbId = lastRequest?.tmdbId ?: root
                    ?.takeIf { it.startsWith("tmdb:") }
                    ?.removePrefix("tmdb:")
                    ?.toIntOrNull()
                val stableShowId = root?.let { EpisodeSchemeStore.stableShowId(it, requestTmdbId) }
                val encoded = stableShowId
                    ?.let { key -> EpisodeSchemeStore.get(getApplication(), key).encode() }
                if (stableShowId != null && encoded != null) {
                    val line = "scheme $encoded stored for $stableShowId; " +
                        "episode query kept 0 rows (dropped $droppedByTypeGuard)"
                    Log.w(TAG, line)
                    debugLines.add(line)
                    schemeLine = line
                    SchemeResetOffer(stableShowId, encoded)
                } else {
                    null
                }
            } else {
                null
            }

        // Which add-on each source came from, by the same stream identity the
        // ranking map is built from. Hoisted above the rank call because both
        // consumers need it now: the memory tier reorders by it, and the ranker
        // reads it to recognize a debrid-backed add-on whose links name no
        // debrid host (see [DebridAddons]). One lambda, two consumers - a second
        // copy would be a second answer to "whose link is this".
        // Spec 2026-12-11, F3: when the SAME row is offered by both a
        // debrid-family add-on and a plain one (one torrent listed twice), the
        // debrid-family answer owns it - best evidence wins, not whichever
        // answer happened to be written last. Otherwise the first answer keeps
        // it, so the map is still deterministic.
        val debridCapableNames = streamAddons
            .filter { DebridAddons.isDebridAddon(it) }
            .mapTo(mutableSetOf()) { it.name }
        val addonByStream = run {
            val byKey = HashMap<String, String>()
            results.filterIsInstance<AddonLoadResult.Success>().forEach { result ->
                val debrid = result.addonName in debridCapableNames
                result.streams.forEach { stream ->
                    val key = streamKey(stream)
                    val existing = byKey[key]
                    if (existing == null ||
                        (debrid && existing !in debridCapableNames)
                    ) {
                        byKey[key] = result.addonName
                    }
                }
            }
            byKey
        }
        val addonOf: (Stream) -> String? = { stream -> addonByStream[streamKey(stream)] }

        // Off Main on purpose: ranking is the one step here that reads every
        // stream's whole text, repeatedly (see [StreamRanker.rank]), and this
        // coroutine resumes on Main. A few hundred sources took long enough
        // there to be reported as an ANR from inside the ranker (Sentry
        // ANDROID-19), so the pass runs on the default pool and only its answer
        // comes back to the frame.
        //
        // Prepare once, sort twice. The tabs below contain the same Stream
        // objects as this merged hand, and the expensive facts (searchable
        // text, episode rank, known-bad/instant tests and the score) do not
        // depend on which add-on served the row. Only the add-on half of the
        // debrid tier is re-evaluated per tab.
        val preparedByStream =
            java.util.IdentityHashMap<Stream, StreamRanker.Prepared>()
        val rankingContext = currentMatchContext(streamId, runtimeMinutes, allStreams)
        val preppedStreams =
            if (useRanker) {
                withContext(Dispatchers.Default) {
                    val prepared = StreamRanker.prepare(
                        allStreams,
                        requestedEpisode,
                        dolbyVisionUseful,
                        runtimeMinutes,
                        // F4: what the TorBox memo already holds. A proven-cached
                        // hash starts now, so it ranks beside a debrid link - not
                        // under every hoster row, which is how a P2P-only
                        // AIOStreams config kept losing the head to HTTP. No I/O:
                        // the memo answers, and an unknown hash stays where it was.
                        cachedHashes = TorBoxClient.knownCached(allStreams.map { it.infoHash }),
                        context = rankingContext,
                        preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
                    )
                    prepared.forEach { preparedByStream[it.stream] = it }
                    StreamRanker.rankPrepared(
                        prepared,
                        addonOf = { stream -> stream.addonKey ?: addonOf(stream) },
                        debridAddons = debridAddons
                    )
                }
            } else {
                allStreams
            }

        // SourcePicker Batch C6: rows the ranker dropped (external-link / yt /
        // blank) are counted, not silently lost, so the hidden count Batch F
        // paints can include them. Ranker-off keeps every row, including blank.
        val droppedByRanker =
            if (useRanker) (allStreams.size - preppedStreams.size).coerceAtLeast(0) else 0
        val rankerDropLine = if (droppedByRanker > 0) {
            val line = "ranker: hidden $droppedByRanker non-playable row(s)"
            Log.w(TAG, line)
            debugLines.add(line)
            line
        } else {
            null
        }

        // What this TITLE's addons last did (see [SourceAddonMemory]). The
        // reported case: a show whose every AIOStreams link sat dead while
        // another addon played it - so the next episode put the same
        // unplayable links back at the head of the list, which is also the
        // copy the picker's All tab showed first and auto-play took. An addon
        // that opened a file here now leads, one whose link would not open
        // goes behind everything else, and an addon nothing is known about is
        // left exactly where the ranker put it. Applied to the ranked list
        // itself, so the picker, the tabs' parent list and auto-play all see
        // the same order. It only reorders - nothing is hidden, and a failure
        // expires on its own ([SourceAddonMemory.TTL_MS]).
        val addonOutcomes = SourceAddonMemory.outcomes(getApplication(), streamId)
        val languageTitleKey = EpisodeMatch.seriesRootFrom(streamId) ?: streamId
        val languageDemotedAddons = allStreams.mapNotNull { addonOf(it) }.filter { addon ->
            com.kennyb1201.kbstream.data.player.AudioLanguageMismatchMemory.isDemoted(
                getApplication(),
                languageTitleKey,
                addon
            )
        }.toSet()
        val orderedStreams = SourceAddonPreference.ordered(
            streams = preppedStreams,
            addonOf = addonOf,
            outcomes = addonOutcomes,
            preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
        )
        val preferredStreams =
            SourceAddonPreference.demoteLanguageMismatch(
                streams = orderedStreams,
                addonOf = addonOf,
                demotedAddons = languageDemotedAddons,
                preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
            )
        // Whether that reorder actually moved a row, and by which tier. The
        // diagnostics block explains the ranker, and the reorder runs after it:
        // without this line a capture showing a surprising head cannot say
        // whether the ranker put it there or the add-on memory lifted it there,
        // which is the question the report exists to answer.
        var memoryReorder =
            if (
                preferredStreams.size == preppedStreams.size &&
                preferredStreams.indices.any { preferredStreams[it] !== preppedStreams[it] }
            ) {
                "add-on memory · ${addonOutcomes.describe()}"
            } else {
                null
            }

        // Binge continuation in the PICKER's OWN list (audit S-F5). Auto-play
        // has always ordered its hand by the group/addon the last episode
        // played with; the picker did not, so with source auto-select OFF the
        // viewer was shown ranker order and the provider they had been
        // bingeing on was anywhere in it. Same resolver, same rule, same
        // settings toggles - the two surfaces cannot disagree about what the
        // binge continues with. It only reorders; nothing is hidden, and with
        // no context handed over the list is untouched.
        val bingeOutcomes = bingeGroup to bingeAddonName
        val bingeOrdered =
            if (bingeGroup.isNullOrBlank() && bingeAddonName.isNullOrBlank()) {
                preferredStreams
            } else {
                BingeGroupResolver.orderedForNextEpisode(
                    context = getApplication(),
                    streams = preferredStreams,
                    previousBingeGroup = bingeGroup,
                    previousAddonName = bingeAddonName,
                    addonOf = addonOf,
                    episode = requestedEpisode,
                    episodeContext = rankingContext,
                    debridAddons = debridAddons,
                    cachedHashes = TorBoxClient.knownCached(preferredStreams.map { it.infoHash })
                )
            }
        if (
            bingeOrdered.size == preferredStreams.size &&
            bingeOrdered.indices.any { bingeOrdered[it] !== preferredStreams[it] }
        ) {
            debugLines.add(
                "  binge: promoted the continued source (group=${bingeOutcomes.first ?: "-"}," +
                    " addon=${bingeOutcomes.second ?: "-"})"
            )
        }

        // The same torrent served by several addons is ONE choice: collapse the
        // repeats into the best-placed row (see StreamDedup). Deliberately after
        // the reorder above, so the survivor is the addon the viewer would have
        // picked from anyway - the one that last worked this title - and before
        // the badges below, so the surviving row keeps them.
        // Spec 2026-12-11, F5: those two reorders may only move a row WITHIN its
        // class. The add-on memory and the binge promotion both work on the
        // answer's own order, so a worked HTTP add-on - or a binge group's HTTP
        // rows - could lift over every debrid-class row, which is the pick going
        // back to HTTP with AIOStreams fully collected (mechanism 5). The fence
        // is a stable partition, so inside each class the order those rules just
        // decided is untouched; a debrid row that cannot prepare still falls
        // through to the HTTP rows below it in the walk.
        val debridFenced = SourceAddonPreference.fenceByDebridClass(
            streams = bingeOrdered,
            addonOf = addonOf,
            debridAddons = debridAddons,
            cachedHashes = TorBoxClient.knownCached(bingeOrdered.map { it.infoHash }),
            preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
        )
        if (
            debridFenced.size == bingeOrdered.size &&
            debridFenced.indices.any { debridFenced[it] !== bingeOrdered[it] }
        ) {
            debugLines.add("  debrid: kept the debrid-class rows above the HTTP rows")
            // SourcePicker Batch E5: the report describes the order that was
            // actually painted, fence included.
            memoryReorder = listOfNotNull(memoryReorder, "debrid-class fence").joinToString("; ")
        }

        // Apply the learned mismatch demotion again AFTER the binge promotion:
        // a demoted addon's English-claim row must not lead the English cell
        // just because it played the previous episode in the wrong language.
        val fencedStreams = SourceAddonPreference.demoteLanguageMismatch(
            streams = debridFenced,
            addonOf = addonOf,
            demotedAddons = languageDemotedAddons,
            preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
        )
        if (
            fencedStreams.size == debridFenced.size &&
            fencedStreams.indices.any { fencedStreams[it] !== debridFenced[it] }
        ) {
            memoryReorder = listOfNotNull(memoryReorder, "language demote").joinToString("; ")
        }
        // Batch E5: host-failure demotion ran inside the ranker's own sort, and
        // the explain line for each row carries that verdict too (see
        // rankReportLines).
        val deduped = StreamDedup.collapse(fencedStreams)

        // KB-compatible badge packs: attach matched badge chips before the
        // list reaches the UI. The pack compile and every regex match run on
        // the default pool (Sentry ANDROID-1X: a large pack against a deep
        // list was caught on Main here), and one session per fetch means a row
        // shared by All and an add-on's tab is resolved once (spec F1/F3).
        //
        // Spec 2026-12-11, F3: the PRESS-OF-PLAY resolve does not wait for
        // them at all. On the reported press the pack cost 13.1 s of a 34.6 s
        // start, between collection and the walk, for chips and tabs the walk
        // never reads. Badges and tabs are the picker's concerns: the picker's
        // own load applies them (and [ResolvedSources.badgesAwaited] says an
        // autoplay answer must not stand as that finished load).
        val badgesAwaited = firstResultGraceMs == null
        val badgeSession = StreamBadgeEngine.session(getApplication())
        val badgeStartedAt = SystemClock.elapsedRealtime()
        val withBadges = if (badgesAwaited) {
            withContext(Dispatchers.Default) { badgeSession.apply(deduped) }
        } else {
            deduped
        }
        badgeSession.noteAwaited(SystemClock.elapsedRealtime() - badgeStartedAt)

        // Which copies the viewer's own debrid account already holds (see
        // TorBoxClient): a cached hash starts instantly off the CDN, with no
        // peers to find. Attached after the pack badges because the pack
        // replaces a stream's badge list rather than extending it.
        //
        // Audit P8: this used to AWAIT the TorBox round-trip on the resolve
        // path, so a keyed account paid a network call - and with a list past
        // the 100-hash batch, several serial ones - before playback could
        // start, for a chip in the picker. Answers the process already holds are
        // applied now (no I/O at all); anything else is requested beside the
        // return and folded in if it lands while this fetch is the current one.
        val badgeHashes = withBadges.map { it.infoHash }
        // The Instant funnel (spec F4, F7): what this list offered to the check,
        // before any answer - so a thin Comet list reads as thin coverage
        // instead of as a TorBox failure, and every row is counted whatever
        // add-on sent it and whatever file it names (a season pack's hash row is
        // a hash row).
        val lookableHashes = badgeHashes.mapNotNull { TorBoxCachedOnly.lookupHash(it) }
        TorBoxFunnel.seenRows(lookableHashes.size)
        TorBoxFunnel.seenDistinct(lookableHashes.distinct().size)
        if (lookableHashes.isNotEmpty()) {
            TorBoxTrace.note(
                "funnel this list: rows=${lookableHashes.size} " +
                    "distinct=${lookableHashes.distinct().size} of ${withBadges.size} sources"
            )
        }
        val knownCached = TorBoxClient.knownCached(badgeHashes)
        val markedStreams = TorBoxCachedBadges.mark(withBadges, knownCached)
        // The PICKER's list is now on screen and the viewer is about to press a
        // row. Warm the cached answers for the whole landing in one request
        // HERE, beside the return (spec round 3, F2): the press then finds every
        // hash answered instead of spending the batch on the splash.
        //
        // Picker only: an autoplay resolve (a non-null grace) collects and
        // checks its own rows as they answer, and warms before its walk - a
        // second batch would be the same question during its own grace.
        //
        // Fire-and-forget and best-effort, exactly like the walk's own call. The
        // answered-check inside makes that later call a no-op, so a landing and
        // its press cost ONE batch, not two. Cancellable with the screen: this
        // runs in the view model's scope, so leaving the picker ends it.
        if (badgesAwaited) {
            prefetchJob?.cancel()
            prefetchJob = viewModelScope.launch {
                TorBoxResolve.prefetchCached(getApplication(), withBadges)
            }
        }

        // Per-add-on groupings for the picker's tabs: each add-on's own list,
        // prepared by the SAME rules and in the same order as the merged one -
        // rank, the title's addon memory, the torrent dedup, badges, cached
        // marks - so a tab is a filtered view of All rather than a second
        // opinion about where a row belongs. It used to rank and badge only, so
        // a tab's head could be a row the merged list had demoted (an addon
        // whose links are dead for this title) and an add-on returning the same
        // torrent twice showed it twice in its tab but once in All. Empty
        // groups are dropped - a tab with nothing under it is not a tab.
        // Same ticket guard as the streams themselves: this write used to be the
        // one publication of the resolve that nothing checked, so a resolve that
        // finished after a profile switch repainted the cleared picker with the
        // pre-switch title's tabs (spec C8).
        // Same reason as the rank above: every add-on's own list is ranked
        // again here, and this is the pass the ANR was caught in. Nothing in
        // the block below reads or writes the UI - it builds lists - so it runs
        // off Main and the grouped answer is published back on it.
        // Picker-only work (spec F3): an autoplay resolve returns without it,
        // and publishes none of it - the picker that opens later runs its own
        // load, which builds and applies the tabs exactly as before.
        val addonGroupList = withContext(Dispatchers.Default) {
            if (!badgesAwaited) {
                emptyList()
            } else results
                .filterIsInstance<AddonLoadResult.Success>()
                .map { result ->
                    // This add-on's own identity, not the merged map's: two
                    // add-ons can serve the same stream key, and the map keeps
                    // only the last one, which would tell the memory tier and
                    // the debrid tier the wrong add-on's name inside this tab.
                    val addonOfGroup: (Stream) -> String? = { result.addonName }
                    val prepared =
                        if (useRanker) {
                            // This add-on's own streams, keeping the add-on's
                            // order for equal scores; the per-stream facts came
                            // from the one prepare pass above.
                            val groupInput = result.streams.mapNotNull { preparedByStream[it] }
                            StreamRanker.rankPrepared(
                                groupInput,
                                addonOf = { stream -> stream.addonKey ?: addonOfGroup(stream) },
                                debridAddons = debridAddons
                            )
                        } else {
                            result.streams
                        }
                    val ordered = SourceAddonPreference.ordered(
                        streams = prepared,
                        addonOf = addonOfGroup,
                        outcomes = addonOutcomes,
                        preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
                    )
                    StreamAddonGroup(
                        addonName = result.addonName,
                        streams = TorBoxCachedBadges.mark(
                            // Same session as the merged list: a tab's rows are
                            // the merged list's own objects, so this reuses
                            // their own badges and only rebuilds the tab-local
                            // group unions.
                            badgeSession.apply(StreamDedup.collapse(ordered)),
                            knownCached
                        )
                    )
                }
                .filter { it.streams.isNotEmpty() }
        }.let { legacyGroups ->
            // SourcePicker Batch F1: the tab is the All list filtered by
            // add-on, in All's own order and with All's own badge objects.
            if (legacyGroups.isEmpty()) {
                emptyList()
            } else {
                groupsFromAll(
                    markedStreams,
                    legacyGroups.map { it.addonName },
                    markedStreams.map { it.addonName }
                )
            }
        }

        // Same ticket guard as the streams themselves - see [isCurrentRequest].
        // The guard is kept as its own `if` so the two writes that must check
        // the ticket (the resolve's clear and this publication) read alike; a
        // press-of-Play resolve simply has no tabs to publish (spec F3).
        if (isCurrentRequest(generation)) {
            if (badgesAwaited) publishGroups(addonGroupList)
        }

        // One line that can settle a recurrence of the badge ANR (spec F5):
        // the pack size, how many rows were resolved, whether the compile was
        // cached, the load/match split and any budget/cap cut. No pattern,
        // title, URL or profile text.
        val badgesLine = badgeSession.reportLine()
        // The badges line for the press-of-Play path too (spec F3): it carries
        // `awaitedMs=0`, which is the measurement the budget names.
        if (!badgesAwaited) {
            BadgeTrace.note(badgesLine)
            // The chain, stage by stage (spec F5): the press's own line, so a
            // paste reads where the seconds went without lining up three
            // different traces. The walk's own time is `auto-play walk=` in the
            // caller's log.
            val chainNow = SystemClock.elapsedRealtime()
            AutoplayGraceTrace.note(
                "autoplay.chain collectMs=$collectMs " +
                    "rankMs=${chainNow - chainStartedAtMs - collectMs} " +
                    "badgeAwaitMs=${badgeSession.awaitedMs()} tabAwaitMs=0 " +
                    "rankedMs=${chainNow - chainStartedAtMs}"
            )
        }

        val rankedMsg = if (useRanker) "ranked total = ${markedStreams.size}" else "unranked total = ${markedStreams.size}"
        val topMsg = "top stream = ${markedStreams.firstOrNull()?.let(::describeStream) ?: "none"}"

        Log.e(TAG, rankedMsg)
        Log.e(TAG, topMsg)
        debugLines.add(rankedMsg)
        debugLines.add(topMsg)

        // Into the diagnostics report as well: the picker shows the order but
        // never the rule that produced it, and the two rules that outrank every
        // quality label are invisible in the list itself.
        StreamRankReport.record(
            rankReportLines(
                streams = markedStreams,
                addonOf = addonOf,
                ranked = useRanker,
                requestedEpisode = requestedEpisode,
                runtimeMinutes = runtimeMinutes,
                debridAddons = debridAddons,
                reordered = memoryReorder,
                // The two facts the list cannot show: what the type guard took
                // out of the add-ons' answers, and whether an empty answer sat
                // on a stored scheme. In the report as well as the debug lines,
                // so a capture can answer "why is this list short" without the
                // log.
                notes = listOfNotNull(typeGuardLine, rankerDropLine, schemeLine, badgesLine),
                context = currentMatchContext(streamId, runtimeMinutes, markedStreams),
                // Batch E5: explain with the same fence/demote/host-failure
                // inputs that produced the painted order.
                sourceOutcomes = addonOutcomes,
                languageDemotedAddons = languageDemotedAddons,
                failedRecently = { stream ->
                    com.kennyb1201.kbstream.data.player.HostFailureMemory
                        .recentlyFailedUrl(stream.url)
                }
            )
        )

        if (hasDebridServiceConfigured()) {
            // A list with NO infohash in it gets no check to perform, so the
            // client's own trace never runs and the report would say nothing at
            // all - which is exactly the capture that cannot answer "why is
            // there never a Cached chip". Recorded here instead.
            if (badgeHashes.any { !it.isNullOrBlank() }) {
                requestCachedBadges(generation, badgeHashes)
            } else if (badgeHashes.isNotEmpty()) {
                TorBoxTrace.note(
                    "${badgeHashes.size} sources · none carried an infohash"
                )
            }
        }

        // The parallel add-on list for the final order: each surviving row's
        // own add-on, looked up by the stream identity the ranking map was
        // built from. Dedup keeps one representative of a repeated torrent and
        // the badge pass only adds chips, so every row here resolves.
        return ResolvedSources(
            streams = markedStreams,
            addons = markedStreams.map { addonByStream[streamKey(it)] },
            complete = complete,
            badgesAwaited = badgesAwaited,
            // Which add-ons did not answer at all. A failed add-on contributes
            // no rows, so a picker built from three add-ons where one is down
            // looked exactly like a title whose third source had nothing today
            // - the failure itself was only ever in debugLines.
            failedAddons = results
                .filterIsInstance<AddonLoadResult.Failure>()
                .map { it.addonName }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted(),
            droppedByTypeGuard = droppedByTypeGuard,
            droppedByRanker = droppedByRanker,
            schemeResetOffer = schemeResetOffer
        )
    }

    /**
     * Whether anything collected so far could be STARTED - a url-bearing row,
     * or a hash row the walk can ask TorBox to prepare.
     *
     * Deliberately no I/O: this is asked on the press-of-Play path, where the
     * whole point of the grace is that nobody waits on a network call. A hash
     * the process has never seen is still startable - the walk resolves it,
     * which is what the walk is for - because the one memory that could say
     * otherwise ([TorBoxClient.knownCached]) is filled AFTER collection, by
     * [requestCachedBadges]. Consulting it here made a cold start's hash-first
     * answer unstartable by construction: the grace was held open and the
     * common case (cold process, CW autoplay, hash-first add-on) became a
     * wait-all for sources that would have started at once.
     */
    private fun hasStartableRow(collected: List<Pair<Int, AddonLoadResult>>): Boolean =
        collected.any { (_, result) ->
            result is AddonLoadResult.Success &&
                result.streams.any {
                    !it.url.isNullOrBlank() || !it.infoHash.isNullOrBlank()
                }
        }

    /**
     * Whether the hand in front of the loop holds a row auto-play could start
     * with a LINK - the test that EARNS the short grace, where
     * [hasStartableRow] only says the hand is not empty.
     *
     * The rule itself lives in [AutoPlayQuality.hasStrongHead], applied here to
     * the raw collected rows with the episode identity this request carries: the
     * grace's question and autoplay's own pick have to be the same question, or
     * collection could close on a hand autoplay would then have to walk past.
     *
     * Deliberately no I/O: a hash row's cached-ness is the walk's business (see
     * [AutoplayWalk]), and asking about it here would put a network round trip
     * on the path to the first frame - the cost this grace exists to bound.
     */
    private fun hasStrongHead(
        collected: List<Pair<Int, AddonLoadResult>>,
        streamId: String,
        runtimeMinutes: Int?
    ): Boolean {
        val rows = collectedRows(collected)
        val episode = EpisodeMatch.requestedFrom(streamId)
        return AutoPlayQuality.hasStrongHead(
            rows = rows,
            season = episode?.first,
            episode = episode?.second,
            runtimeMinutes = runtimeMinutes,
            cap = AppPreferences.getEffectiveAutoPlayQuality(getApplication()),
            context = currentMatchContext(streamId, runtimeMinutes, rows)
        )
    }

    /**
     * Whether the hand holds a source good enough to stop collecting for, so the
     * press closes [FAST_GOOD_GRACE_MS] after it landed (spec F6).
     *
     * The cached verdict is read from the process memo with no I/O
     * ([TorBoxClient.knownCached]): a hash row counts as startable only when
     * TorBox is already known to hold it, and an unknown one is left for the
     * walk, exactly as [hasStrongHead] leaves it.
     */
    private fun goodEnoughHead(
        collected: List<Pair<Int, AddonLoadResult>>,
        streamId: String,
        runtimeMinutes: Int?,
        debridOutstanding: Int,
        debridAddons: Set<String>
    ): Stream? {
        val rows = collectedRows(collected)
        val episode = EpisodeMatch.requestedFrom(streamId)
        return AutoPlayQuality.goodEnoughHead(
            rows = rows,
            season = episode?.first,
            episode = episode?.second,
            runtimeMinutes = runtimeMinutes,
            cap = AppPreferences.getEffectiveAutoPlayQuality(getApplication()),
            cachedHashes = TorBoxClient.knownCached(rows.map { it.infoHash }),
            addonOf = addonOfCollected(collected),
            debridAddons = debridAddons,
            debridOutstanding = debridOutstanding,
            context = currentMatchContext(streamId, runtimeMinutes, rows)
        )
    }

    /**
     * Whether a good-enough [head] may release the debrid hold (6918, F1).
     *
     * Same evidence as [goodEnoughHead]: the row's add-on from the collected
     * list and TorBox's no-I/O cached verdict. Kept here so the loop asks one
     * question instead of rebuilding the inputs twice.
     */
    private fun headReleasesHold(
        head: Stream,
        collected: List<Pair<Int, AddonLoadResult>>,
        debridAddons: Set<String>
    ): Boolean = AutoPlayQuality.headReleasesHold(
        head = head,
        addonOf = addonOfCollected(collected),
        debridAddons = debridAddons,
        cachedHashes = TorBoxClient.knownCached(listOf(head.infoHash)),
        preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
    )

    /** The row this press would start, for the grace's report line. */
    private fun headPick(
        collected: List<Pair<Int, AddonLoadResult>>,
        streamId: String,
        runtimeMinutes: Int?
    ): Stream? {
        val episode = EpisodeMatch.requestedFrom(streamId)
        val rows = collectedRows(collected)
        return AutoPlayQuality.headPick(
            rows = rows,
            season = episode?.first,
            episode = episode?.second,
            runtimeMinutes = runtimeMinutes,
            cap = AppPreferences.getEffectiveAutoPlayQuality(getApplication()),
            context = currentMatchContext(streamId, runtimeMinutes, rows)
        )
    }

    /**
     * F3's `fastHead=` word for the row that just opened the fast window: the
     * same [AutoPlayQuality.fastClass] the rule used, read from the same facts
     * (the row's own evidence, its add-on, and the cached memo). Called once per
     * press, when the window opens - never on a later pass.
     */
    private fun fastHeadClass(
        collected: List<Pair<Int, AddonLoadResult>>,
        head: Stream,
        debridAddons: Set<String>
    ): String = AutoPlayQuality.fastClass(
        stream = head,
        addonOf = addonOfCollected(collected),
        debridAddons = debridAddons,
        cachedHashes = TorBoxClient.knownCached(listOf(head.infoHash))
    )

    /**
     * How many debrid-capable add-ons (by index in the press's own stream list)
     * have not answered yet (spec F1).
     *
     * An answer of any kind removes one: success, failure and the add-on's own
     * 15 s timeout all arrive as an [AddonLoadResult] in [collected]. Empty set
     * (no debrid account, or none installed) is always zero, which is what lets
     * an HTTP row fast-close as it did before F6.
     */
    /**
     * The outstanding debrid-capable add-ons, named by family (6918, F6).
     *
     * `debridOutstanding=1` beside `debridAnswered=mixed` cannot say WHICH add-on
     * never answered, so every round of this bug was argued from counts. This is
     * the same set as [debridOutstanding], as words: `none` when everything
     * answered, otherwise `aiostreams`, `aios-instant`, `comet` or
     * `debrid-family`, comma-joined.
     */
    private fun debridOutstandingNames(
        debridCapable: Set<Int>,
        collected: List<Pair<Int, AddonLoadResult>>,
        streamAddons: List<com.kennyb1201.kbstream.data.addon.InstalledAddon>
    ): String {
        if (debridCapable.isEmpty()) return "none"
        val names = debridCapable
            .filter { index -> collected.none { answer -> answer.first == index } }
            .map { index ->
                val addon = streamAddons.getOrNull(index)
                DebridAddons.familyWord(addon?.name ?: addon?.id)
            }
            .distinct()
        return if (names.isEmpty()) "none" else names.joinToString(",")
    }

    private fun debridOutstanding(
        debridCapable: Set<Int>,
        collected: List<Pair<Int, AddonLoadResult>>
    ): Int {
        if (debridCapable.isEmpty()) return 0
        return debridCapable.count { index ->
            collected.none { answer -> answer.first == index }
        }
    }

    /**
     * Which add-on offered each collected row, by object identity.
     *
     * [AddonLoadResult.Success] carries the manifest name of the add-on that
     * answered, which is the same evidence [StreamRanker.isDebridBackedByAddon]
     * reads for the ranked list - so this is not a second opinion about a row's
     * source, and nothing is re-derived from the row's text.
     */
    private fun addonOfCollected(
        collected: List<Pair<Int, AddonLoadResult>>
    ): (Stream) -> String? {
        val byStream = java.util.IdentityHashMap<Stream, String>()
        collected.forEach { (_, result) ->
            if (result is AddonLoadResult.Success) {
                result.streams.forEach { byStream[it] = result.addonName }
            }
        }
        return { stream -> byStream[stream] }
    }

    /**
     * One answer word per debrid-capable add-on, for the report's
     * `debridAnswered` (spec 2026-12-11, F7).
     *
     * An add-on with no answer at all is `timeout`: the collection closed while
     * it was still out, which is the fact the old line could not state - it
     * printed the COUNT of outstanding add-ons and left the reader to guess
     * whether they had failed, timed out or simply not been collected.
     */
    private fun debridAnswerKinds(
        debridCapable: Set<Int>,
        collected: List<Pair<Int, AddonLoadResult>>
    ): List<String> = debridCapable.map { index ->
        val answer = collected.firstOrNull { it.first == index }?.second
        when {
            answer == null -> AutoplayDebridWait.ANSWER_TIMEOUT
            answer is AddonLoadResult.Success && answer.streams.isEmpty() ->
                AutoplayDebridWait.ANSWER_EMPTY
            answer is AddonLoadResult.Success -> AutoplayDebridWait.ANSWER_ROWS
            else -> AutoplayDebridWait.ANSWER_FAILED
        }
    }

    /**
     * Which side of the debrid/HTTP line the picked row's add-on is on (F7):
     * `debrid-family`, `http`, or `unknown` when the row names no add-on.
     */
    /**
     * Whose row the collection HEAD is (spec 2026-12-11, F2 renamed this from
     * `pickAddonWord`): the answer-order hand's own startable row, never the
     * ranked pick. The true pick's add-on is named by `autoplay.pick`.
     */
    private fun headAddonWord(
        pick: Stream?,
        collected: List<Pair<Int, AddonLoadResult>>
    ): String {
        if (pick == null) return "unknown"
        val addon = addonOfCollected(collected)(pick) ?: return "unknown"
        // 6918 F5: one classifier for the family word, shared with the pick line,
        // so a hash row never prints `addon=http`.
        return DebridAddons.familyWord(addon)
    }

    /** Every row the add-ons collected so far have offered. */
    private fun collectedRows(collected: List<Pair<Int, AddonLoadResult>>): List<Stream> =
        collected.flatMap { (_, result) ->
            if (result is AddonLoadResult.Success) result.streams else emptyList()
        }

    /**
     * The cached-only filter as it applies to the CURRENT fetch: the ANSWERED
     * set when the setting is on and that answer belongs to this generation,
     * else null (no filter).
     *
     * Null covers every fail-open case at once, which is why they are one
     * expression: setting off, no answer yet for this title, and UNAVAILABLE (a
     * missing key, no lookable hash, or a check that never got its answer) all
     * mean "the list stands as it is". An ANSWERED empty set is NOT null here -
     * "nothing is cached" has to hide the hash rows.
     */
    private fun activeCachedSet(): Set<String>? {
        val answered = cachedAnswer ?: return null
        if (cachedAnswerGeneration != fetchGeneration) return null
        if (!AppPreferences.getTorboxCachedOnly(getApplication())) return null
        return answered
    }

    /** File-level proof belonging to [activeCachedSet], empty when none. */
    private fun activeCachedFiles(): Map<String, List<TorBoxCachedFile>> {
        if (activeCachedSet() == null) return emptyMap()
        return cachedFilesAnswer
    }

    /** Batch D1: unjudged hashes belonging to [activeCachedSet], empty when none. */
    private fun activeCachedUnjudged(): Set<String> {
        if (activeCachedSet() == null) return emptySet()
        return cachedUnjudgedAnswer
    }

    /**
     * Publishes [streams] and their add-on names through the cached-only filter.
     *
     * The single place rows reach the picker, so the merged list and the names
     * beside it can never disagree about which rows exist (see
     * [CachedOnlyVisible.alongside]), and so the raw rows are always kept for a
     * later re-filter.
     */
    private fun publishStreams(streams: List<Stream>, addons: List<String?>) {
        baseStreams = streams
        baseAddons = addons
        publishEffective()
    }

    /**
     * The progressive paint, as of the 2026-12-06 pass: every add-on's rows,
     * ordered by the SAME rules the finished list uses, published the moment an
     * add-on answers.
     *
     * The first version of this painted the raw accumulation in reply order,
     * which was enough to stop the picker sitting empty but not enough to be
     * usable: the head was whichever add-on happened to answer first - on a box
     * where the slow add-on is the good one, a CAM or a dead hoster sat at the top
     * until the last answer landed, and the same torrent from three add-ons was
     * three rows until the final pass collapsed them. Both are fixed here by
     * running the finished list's own reorder over what has arrived so far:
     *
     *  1. the ranker (quality, playability, episode match, known-bad, debrid),
     *  2. this title's add-on memory (an add-on that opened here leads, one that
     *     would not open goes behind everything),
     *  3. the torrent de-duplication.
     *
     * Deliberately NOT the whole pipeline: badges, cached marks, the TorBox
     * cloud rows and the binge promotion need the complete answer, and they are
     * folded in by the final publish exactly as before. The list can therefore
     * still shrink once the rest arrives - spec F3 accepts that - but it no
     * longer starts in the wrong order.
     *
     * Runs off Main for the same reason the final rank does: every stream's whole
     * text is read, and this runs on arrival (see the ANR note in [fetch]).
     */
    private data class ProgressivePublish(
        val streams: List<Stream>,
        val addons: List<String?>,
        val groups: List<StreamAddonGroup>
    )

    private suspend fun publishProgressive(
        isLatest: () -> Boolean,
        landings: List<AddonLanding>,
        addonOrder: List<String>,
        runtimeMinutes: Int?,
        useRanker: Boolean,
        requestedEpisode: Pair<Int, Int>?,
        addonOutcomes: SourceAddonPreference.Outcomes,
        debridAddons: Set<String>,
        cache: ProgressivePreparedCache
    ) {
        // SourcePicker Batch I2: every arrival prepares ONLY the rows that have
        // not been seen in this load; the merged list is not regex-prepared
        // again. All of it runs off Main, and derived presentation is published
        // once the snapshot lands.
        val snapshot = landings.toList()
        val result = withContext(Dispatchers.Default) {
            synchronized(cache) {
                val addonByKey = HashMap<String, String?>(snapshot.sumOf { it.streams.size })
                snapshot.forEach { landing ->
                    landing.streams.forEach { stream ->
                        addonByKey.putIfAbsent(streamKey(stream), landing.addonName)
                    }
                }
                val addonOf: (Stream) -> String? = { stream -> addonByKey[streamKey(stream)] }
                val merged = snapshot.flatMap { it.streams }
                val rankingContext = currentMatchContext(
                    streamId = lastRequest?.streamId,
                    runtimeMinutes = runtimeMinutes,
                    streams = merged,
                    season = requestedEpisode?.first
                )
                val preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
                val fresh = cache.fresh(merged)
                val newPrepared = if (useRanker) {
                    StreamRanker.prepare(
                        fresh,
                        requestedEpisode,
                        dolbyVisionUseful,
                        runtimeMinutes,
                        context = rankingContext,
                        preferredLanguage = preferredLanguage
                    ).also { cache.prepared += it }
                } else {
                    emptyList()
                }
                val ranked = if (useRanker && cache.prepared.isNotEmpty()) {
                    StreamRanker.rankPrepared(
                        cache.prepared,
                        addonOf = { stream -> stream.addonKey ?: addonOf(stream) },
                        debridAddons = debridAddons
                    )
                } else if (useRanker) {
                    merged
                } else {
                    merged
                }
                val ordered = SourceAddonPreference.ordered(
                    streams = ranked,
                    addonOf = addonOf,
                    outcomes = addonOutcomes,
                    preferredLanguage = preferredLanguage
                )
                val deduped = StreamDedup.collapse(ordered)
                val dedupedAddons = deduped.map(addonOf)
                val progressiveOrder = snapshot
                    // Settings order, the same one the finished answer uses: a
                    // tab must not move when a later add-on lands. Unknown
                    // names keep the order they arrived in, after the known
                    // ones.
                    .sortedBy { landing ->
                        addonOrder.indexOf(landing.addonName)
                            .let { if (it < 0) Int.MAX_VALUE else it }
                    }
                    .map { it.addonName }
                val cappedDeduped = if (deduped.size > SourcePickerFilters.MAX_ROWS) {
                    deduped.take(SourcePickerFilters.MAX_ROWS)
                } else {
                    deduped
                }
                val cappedAddons = if (dedupedAddons.size > SourcePickerFilters.MAX_ROWS) {
                    dedupedAddons.take(SourcePickerFilters.MAX_ROWS)
                } else {
                    dedupedAddons
                }
                ProgressivePublish(
                    streams = deduped,
                    addons = dedupedAddons,
                    // SourcePicker Batch I1: tabs are derived from the capped
                    // set too, so a 1000-row arrival cannot paint 1000 rows in
                    // a tab while All paints 200.
                    groups = groupsFromAll(cappedDeduped, progressiveOrder, cappedAddons)
                        .filter { it.streams.isNotEmpty() }
                )
            }
        }
        // A newer answer landed while this one was ranking: its pass owns the
        // paint, and this snapshot is already stale.
        if (!isLatest()) return
        publishStreams(result.streams, result.addons)
        publishGroups(result.groups)
    }

    /**
     * Publishes the add-on rows plus whatever TorBox cloud rows belong on this
     * title, then filters the result.
     *
     * The cloud rows are merged HERE rather than into the ranked list so that
     * the picker's own order can still change them: the toggle flipping on shows
     * them from rows already in hand, and an answer that lands after the picker
     * painted merges in without a re-fetch - the two requirements that made the
     * feature toggleable at all (spec F4, F1d).
     *
     * [TorBoxCloudPicker.insertIndex] places them after the add-on-matched
     * TorBox rows and before every HTTP row, which is the debrid tier without a
     * claim to outrank a row the ranker actually placed (F1c).
     */
    private fun publishEffective() {
        val addonOrderHint = unfilteredGroups.map { it.addonName }
        val merge = AppPreferences.getTorboxCloudRows(getApplication()) && cloudMatches.isNotEmpty()
        val rows = if (merge) cloudMatches.mapIndexed { index, match ->
            val row = TorBoxCloudPicker.rowStream(match)
            row.copy(sourceKey = row.sourceKey ?: StreamKey.of(row, StreamKey.UNKNOWN_ADDON, index))
        } else emptyList()
        val cloudAddons: List<String?> = List(rows.size) { null }
        val addonByRow = java.util.IdentityHashMap<Stream, String?>()
        baseStreams.forEachIndexed { index, row ->
            addonByRow[row] = baseAddons.getOrNull(index) ?: row.addonName
        }
        val streams: List<Stream>
        val addons: List<String?>
        if (!merge) {
            streams = baseStreams
            addons = baseAddons
        } else {
            // (cloud merge below collapses duplicate rows before publishing)
            // SourcePicker Batch D6: cloud rows enter the same ranked list by
            // tier/score, sorted among themselves and deduped against add-on rows.
            val freshCloud = TorBoxCloudPicker.dedupeAgainstAddonRows(baseStreams, rows)
            val requestedEpisode = EpisodeMatch.requestedFrom(lastRequest?.streamId)
            val useRanker = AppPreferences.getUseStreamRanker(getApplication())
            val allRows = baseStreams + freshCloud
            val rankingContext = currentMatchContext(
                streamId = lastRequest?.streamId,
                runtimeMinutes = lastRequest?.runtimeMinutes,
                streams = allRows,
                season = requestedEpisode?.first
            )
            val preferred = AppLanguage.preferredContentLanguage(getApplication())
            val addonOfForRank: (Stream) -> String? = { stream ->
                stream.addonKey ?: addonByRow[stream] ?: stream.addonName
            }
            val rankedCloud = if (useRanker) {
                StreamRanker.rankPrepared(
                    StreamRanker.prepare(
                        allRows,
                        requestedEpisode,
                        dolbyVisionUseful,
                        lastRequest?.runtimeMinutes,
                        cachedHashes = TorBoxClient.knownCached(allRows.map { it.infoHash }),
                        context = rankingContext,
                        preferredLanguage = preferred
                    ),
                    addonOf = addonOfForRank,
                    debridAddons = debridBackedAddons()
                )
            } else {
                baseStreams + if (freshCloud.isNotEmpty()) {
                    StreamRanker.rankPrepared(
                        StreamRanker.prepare(
                            freshCloud,
                            requestedEpisode,
                            dolbyVisionUseful,
                            lastRequest?.runtimeMinutes,
                            cachedHashes = TorBoxClient.knownCached(freshCloud.map { it.infoHash }),
                            context = rankingContext,
                            preferredLanguage = preferred
                        ),
                        addonOf = addonOfForRank,
                        debridAddons = debridBackedAddons()
                    )
                } else {
                    emptyList()
                }
            }
            // Batch B2: cloud merge re-collapses duplicate rows instead of
            // trusting distinct producer keys; add-on names stay aligned.
            streams = StreamDedup.collapse(rankedCloud)
            addons = streams.map { row ->
                if (TorBoxCloudPicker.isCloudRow(row)) {
                    cloudAddons.getOrNull(0)
                } else {
                    addonByRow[row] ?: row.addonName
                }
            }
        }

        val overflow = (streams.size - SourcePickerFilters.MAX_ROWS).coerceAtLeast(0)
        val cappedStreams = if (overflow > 0) streams.take(SourcePickerFilters.MAX_ROWS) else streams
        val cappedAddons = if (overflow > 0) addons.take(SourcePickerFilters.MAX_ROWS) else addons
        unfilteredStreams = cappedStreams
        unfilteredAddons = cappedAddons
        _sourceOverflow.value = overflow
        val cached = activeCachedSet()
        val files = activeCachedFiles()
        val unjudged = activeCachedUnjudged()
        val kept = cached?.let {
            CachedOnlyVisible.keptIndices(cappedStreams, it, files, unjudged)
        }
        val failOpen = cached != null && kept != null &&
            CachedOnlyVisible.failsOpen(cappedStreams.size, kept.size)
        val publishedStreams =
            if (kept == null || failOpen) cappedStreams else kept.map { cappedStreams[it] }
        val publishedAddons =
            if (kept == null || failOpen) {
                cappedAddons
            } else {
                CachedOnlyVisible.alongside(cappedAddons, cappedStreams.size, kept)
            }
        _streams.value = publishedStreams
        _sourceAddons.value = publishedAddons
        // Batch B2: tabs derive from the same published list All paints, so a
        // tab row is always the same object and can never be a stale copy.
        publishGroups(
            groupsFromAll(
                publishedStreams,
                addonOrderHint,
                publishedAddons
            )
        )
        publishCachedOnlyState(
            hidden = if (kept == null || failOpen) 0 else cappedStreams.size - kept.size,
            nothingProven = failOpen
        )
        schedulePresentation(_streams.value)
    }

    /**
     * SourcePicker Batch I2: episode context, localized notices and lazy-list
     * keys are computed once per publish, off Main. Every input is captured
     * before the hop so a newer request cannot leak into an older snapshot.
     */
    private fun schedulePresentation(streams: List<Stream>) {
        val snapshot = streams.toList()
        val request = lastRequest
        val ask = ++presentationAsk
        val app = getApplication<Application>()
        val requested = EpisodeMatch.requestedFrom(request?.streamId)
        val season = requested?.first
        val episode = requested?.second
        viewModelScope.launch(backgroundDispatcher) {
            val localized = pickerLocalizedContext(app)
            val matchContext = episodeMatchContext(
                context = app,
                streamId = request?.streamId,
                tmdbId = request?.tmdbId,
                runtimeMinutes = request?.runtimeMinutes,
                season = season,
                seasonCount = request?.seasonCount,
                streams = snapshot,
                showTitle = request?.showTitle,
                showYear = request?.showYear,
                episode = episode
            )
            val mismatchNotice = if (
                season != null && episode != null &&
                EpisodeMatch.onlyOtherEpisodes(snapshot, season, episode, matchContext)
            ) {
                localized.getString(
                    R.string.streams_wrong_episode_notice,
                    pickerPaddedNumber(app, season),
                    pickerPaddedNumber(app, episode)
                )
            } else {
                null
            }
            val ceilingNotice = AutoPlayQuality.ceilingNotice(
                streams = snapshot,
                season = season,
                episode = episode,
                runtimeMinutes = request?.runtimeMinutes,
                cap = AppPreferences.getEffectiveAutoPlayQuality(app),
                context = matchContext,
                uiContext = localized
            )
            val keys = StreamItemKeys.of(snapshot)
            if (ask == presentationAsk) {
                _presentation.value = PickerPresentation(
                    matchContext = matchContext,
                    mismatchNotice = mismatchNotice,
                    ceilingNotice = ceilingNotice,
                    rowKeys = keys,
                    rowCount = snapshot.size,
                    snapshotId = ask.toLong(),
                    snapshotRows = streams
                )
            }
        }
    }

    /**
     * SourcePicker Batch F1/F3: one derivation of the add-on tabs from the
     * already-published All rows. Row order and badges are copied from All, so
     * a tab can never show a head All demoted or a badge set All did not paint.
     * Cloud rows join their own tab; a row carrying several add-on
     * attributions appears under each, which is why the chip sum can exceed
     * All and the screen paints the reconciliation line.
     */
    private fun groupsFromAll(
        streams: List<Stream>,
        addonOrder: List<String>,
        addons: List<String?>
    ): List<StreamAddonGroup> {
        if (streams.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<String, MutableList<Stream>>()
        addonOrder.filter { it.isNotBlank() }.forEach { name ->
            grouped.getOrPut(name) { mutableListOf() }
        }
        streams.forEachIndexed { index, stream ->
            val names = LinkedHashSet<String>()
            stream.addonNames.filter { it.isNotBlank() }.forEach { names.add(it) }
            stream.addonName?.takeIf { it.isNotBlank() }?.let { names.add(it) }
            addons.getOrNull(index)?.takeIf { it.isNotBlank() }?.let { names.add(it) }
            if (names.isEmpty() && TorBoxCloudPicker.isCloudRow(stream)) {
                names.add(TorBoxCloudPicker.ROW_LABEL)
            }
            names.forEach { name ->
                grouped.getOrPut(name) { mutableListOf() }.add(stream)
            }
        }
        return grouped.map { (name, rows) -> StreamAddonGroup(name, rows) }
            .filter { it.streams.isNotEmpty() }
    }

    /**
     * Asks for the account's cloud files for this title, without anyone waiting
     * on it (spec F1d), then merges whatever matches.
     *
     * The offer row is decided here too, and only here: a match with the
     * feature OFF is what earns the one discreet row (F4c), and no match leaves
     * the picker untouched (F4d).
     *
     * Inert without a key (F0a) and for the live-TV path, which has no title to
     * match.
     */
    private fun requestCloudRows(
        contentType: String,
        streamId: String,
        displayTitle: String?,
        displayYear: Int? = null
    ) {
        val title = displayTitle?.takeIf { it.isNotBlank() } ?: lastRequest?.displayTitle
        val year = displayYear ?: lastRequest?.displayYear
        if (title.isNullOrBlank()) return
        if (contentType != "series" && contentType != "movie") return
        if (!hasDebridServiceConfigured()) return
        val key = "$contentType:$streamId"
        if (cloudTargetKey == key) return
        cloudTargetKey = key
        // Its own ticket rather than the fetch's: what must not land is an
        // answer for a target this picker is no longer on, and the target key
        // above is that fact. The fetch ticket would also refuse an answer on
        // the autoselect path, which never ran a load to issue one.
        val ask = ++cloudAsk
        val episode = EpisodeMatch.requestedFrom(streamId)
        cloudJob?.cancel()
        cloudJob = viewModelScope.launch {
            // H5: torrent and web list legs are independent, so fetch them with
            // bounded two-leg parallelism rather than serially.
            val (torrents, webDownloads) = coroutineScope {
                val torrentLeg = async { TorBoxCloudCache.fresh(getApplication()) }
                val webLeg = async { TorBoxCloudCache.freshWebDownloads(getApplication()) }
                torrentLeg.await() to webLeg.await()
            }
            if (ask != cloudAsk || cloudTargetKey != key) return@launch
            val version = TorBoxCloudCache.version()
            if (version != cloudMatchMemoVersion) {
                cloudMatchMemo.clear()
                cloudMatchMemoVersion = version
            }
            val memoKey = "$contentType|$streamId|$title|${year ?: "-"}|" +
                "${episode?.first ?: "-"}|${episode?.second ?: "-"}"
            val matches = cloudMatchMemo[memoKey] ?: withContext(Dispatchers.Default) {
                TorBoxCloudPicker.matches(
                    torrents = torrents,
                    mediaType = contentType,
                    title = title,
                    year = year,
                    season = episode?.first,
                    episode = episode?.second
                ) + TorBoxCloudPicker.matchesWebDownloads(
                    downloads = webDownloads,
                    mediaType = contentType,
                    title = title,
                    year = year,
                    season = episode?.first,
                    episode = episode?.second
                )
            }.also { found ->
                if (cloudMatchMemo.size >= 32) cloudMatchMemo.clear()
                cloudMatchMemo[memoKey] = found
            }
            if (ask != cloudAsk || cloudTargetKey != key) return@launch
            cloudMatches = matches
            val app = getApplication<android.app.Application>()
            val activeProfile = ProfileStorage.activeProfileId(app)?.let { profileId ->
                ProfileManager.profileFor(app, profileId)
            }
            // Batch A4: kids profile never sees the picker's cloud offer door.
            _cloudOffer.value = matches.isNotEmpty() &&
                !AppPreferences.getTorboxCloudRows(app) &&
                !KidsGate.isKids(activeProfile)
            publishEffective()
        }
    }

    /**
     * Makes sure the title on screen has had its cloud question asked, even when
     * the picker reused a list a background resolve had already fetched (see
     * MainActivity's Screen.Streams) - that path never runs [load], so this is
     * its only chance to offer the viewer's own file.
     *
     * A no-op when the same target's question has already been asked.
     */
    fun ensureCloudRows(
        title: String,
        contentType: String,
        streamId: String,
        year: Int? = null
    ) {
        val key = "$contentType:$streamId"
        if (cloudTargetKey == key) return
        requestCloudRows(contentType, streamId, title, year)
    }

    /**
     * The offer row's action: switch cloud rows on for this profile and reveal
     * the matches already in hand (spec F4c).
     *
     * Deliberately not a picker-wide fetch: the answer is already here, which is
     * why the offer existed at all.
     */
    fun revealCloudRows() {
        AppPreferences.setTorboxCloudRows(getApplication(), true)
        _cloudOffer.value = false
        publishEffective()
    }

    /**
     * Publishes the per-add-on tabs through the same filter, so a tab is still a
     * view of All: same rule, same rows, same order, and a group the filter
     * emptied is dropped (an empty tab is not a tab).
     */
    private fun publishGroups(groups: List<StreamAddonGroup>) {
        unfilteredGroups = groups
        val cached = activeCachedSet()
        val next = if (cached == null) {
            groups
        } else {
            val filtered = CachedOnlyVisible.groups(
                groups,
                cached,
                activeCachedFiles(),
                activeCachedUnjudged()
            )
            if (filtered.isEmpty() && groups.any { it.streams.isNotEmpty() }) groups else filtered
        }
        _addonGroups.value = next
    }

    private fun publishCachedOnlyState(hidden: Int, nothingProven: Boolean = false) {
        val on = AppPreferences.getTorboxCachedOnly(getApplication())
        _cachedOnly.value = CachedOnlyState(
            hidden = if (on) hidden else 0,
            keyMissing = on && !hasDebridServiceConfigured(),
            nothingProven = on && nothingProven
        )
    }

    /**
     * Re-publishes the rows this ViewModel already holds through the filter as
     * the setting stands now.
     *
     * Called when the pref moves (this device's Settings or a sibling TV's), and
     * the reason the filter owns no copy of the list: OFF brings the hidden rows
     * back with no re-fetch, and ON applies the current generation's answer if
     * there is one - never an older title's.
     */
    fun reapplyCachedOnlyFilter() {
        // From the add-on rows, not from the published list: publishing the
        // already-merged list would merge the cloud rows a second time.
        publishEffective()
        publishGroups(unfilteredGroups)
    }

    /**
     * Requests the TorBox cached-hash answer without anyone waiting for it, then
     * folds the result into the published picker state if this fetch is still
     * the current one (audit P8).
     *
     * Marking is idempotent ([TorBoxCachedBadges.mark] never doubles a chip), so
     * re-applying over a list that may have grown is safe; the generation check
     * is what keeps a late answer for a previous title off a new target's list -
     * and it guards the cached-only filter in the same breath, because the raw
     * rows this marks are the ones the filter reads.
     */
    private fun requestCachedBadges(generation: Int, hashes: List<String?>) {
        viewModelScope.launch {
            val answer = TorBoxClient.checkCached(getApplication(), hashes)
            if (generation != fetchGeneration) return@launch
            val cached = when (answer) {
                // No chips, and NO filter: nothing was judged, so nothing may be
                // hidden. This is the case that would otherwise empty a picker
                // on the first failed check (spec §2).
                TorBoxCachedAnswer.Unavailable -> return@launch
                is TorBoxCachedAnswer.Answered -> answer.cached
            }
            cachedAnswer = cached
            cachedFilesAnswer = (answer as? TorBoxCachedAnswer.Answered)?.filesByHash.orEmpty()
            cachedUnjudgedAnswer = (answer as? TorBoxCachedAnswer.Answered)?.unjudged.orEmpty()
            cachedAnswerGeneration = generation
            // An ANSWERED empty set is not an early return: it draws no chip and
            // still hides every hash row, which is exactly what it means.
            publishStreams(TorBoxCachedBadges.mark(baseStreams, cached), baseAddons)
            publishGroups(
                unfilteredGroups.map { group ->
                    group.copy(streams = TorBoxCachedBadges.mark(group.streams, cached))
                }
            )
        }
    }

    /** One add-on's slice of a fetch, in its own failure domain. */
    private suspend fun loadAddon(
        addon: InstalledAddon,
        contentType: String,
        streamId: String,
        debugLines: MutableList<String>,
        onAddonResult: (suspend (String, List<Stream>) -> Unit)?,
        runtimeMinutes: Int? = null,
        forceRefreshOverride: Boolean? = null,
        showTitle: String? = null,
        showYear: Int? = null
    ): AddonLoadResult {
        val forceRefresh = forceRefreshOverride
            ?: coroutineContext[ForceRefreshElement.Key]?.value
            ?: false
        val safeAddonName = Redaction.label(addon.name).ifBlank { Redaction.MASK }
        return try {
            val baseUrl = addon.manifestUrl.removeSuffix("/manifest.json")
            val safeStreamRef = redactedStreamRef(streamId)
            val requestMsg = "$safeAddonName: requesting $contentType/$safeStreamRef"
            Log.e(TAG, requestMsg)
            debugLines.add(requestMsg)

            val result = withTimeout(ADDON_TIMEOUT_MS) {
                repository.getStreams(
                    baseUrl,
                    contentType,
                    streamId,
                    forceRefresh = forceRefresh
                )
            }

            // Counts rows RETURNED, not kept: the type guard below is applied
            // after this line, so a capture can still tell "the add-on sent
            // nothing" from "the guard dropped what it sent" (see the guard's
            // own line in [fetch]).
            val returnedMsg = "$safeAddonName: returned ${result.size} streams"
            Log.e(TAG, returnedMsg)
            debugLines.add(returnedMsg)

            // The TYPE GUARD's one choke point: every row this add-on offered
            // is classified here, before anything downstream can see it, so the
            // progressive paint, the merged list, the per-add-on tabs and
            // autoplay's own pick all read the same kept hand. A guard on the
            // merged list alone would flash the film and would not reach the
            // resolve path that actually played it.
            val addonKey = StreamKey.addonIdentity(addon.manifestUrl)
            val ordinals = coroutineContext[FetchKeyOrdinalsElement.Key]?.value
                ?: StreamKeyOrdinals()
            val guarded = RowMediaType.guard(result, contentType, streamId, runtimeMinutes).let { guard ->
                guard.copy(
                    kept = guard.kept.map { stream ->
                        stream.copy(
                            addonName = addon.name,
                            addonKey = addonKey,
                            sourceKey = ordinals.next(stream, addonKey)
                        )
                    }
                )
            }
            val titleDifferent = RowMediaType.titleDifferent(
                guarded.kept,
                showTitle ?: lastRequest?.showTitle,
                showYear ?: lastRequest?.showYear
            )
            if (titleDifferent.isNotEmpty()) {
                val titleMsg =
                    "${addon.name}: ${titleDifferent.size} wrong-title row(s) kept visible for the picker"
                Log.w(TAG, titleMsg)
                debugLines.add(titleMsg)
            }
            if (guarded.dropped > 0) {
                val guardMsg =
                    "${addon.name}: hidden " + guarded.dropped +
                        " wrong-type row(s) (" + guarded.droppedMovie + " movie-typed, " +
                        guarded.droppedEpisode + " episode-typed)"
                Log.w(TAG, guardMsg)
                debugLines.add(guardMsg)
            }

            // Progressive publish: hand this addon's streams to the caller the
            // moment they land instead of holding the picker empty until the
            // slowest addon answers (15s timeout). The add-on's name travels
            // with them so the caller can file them under their own tab.
            onAddonResult?.invoke(addon.name, guarded.kept)

            AddonLoadResult.Success(
                addonName = addon.name,
                streams = guarded.kept,
                droppedMovie = guarded.droppedMovie,
                droppedEpisode = guarded.droppedEpisode
            )
        } catch (e: Exception) {
            // SourcePicker Batch I3: a cancelled load leg is not an add-on
            // failure. TimeoutCancellationException stays a Failure (withTimeout
            // is the add-on's own timeout); every other cancellation rethrows.
            if (e is CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException
            ) {
                throw e
            }
            val failMsg = "$safeAddonName: FAILED -- ${Redaction.label(e.message)}"
            Log.e(TAG, failMsg, Redaction.throwable(e))
            debugLines.add(failMsg)

            AddonLoadResult.Failure(addon.name, e.message?.let { Redaction.label(it) })
        }
    }

    /**
     * SourcePicker Batch C4: retry ONE failed add-on without re-querying the
     * add-ons that already answered. The retry bypasses the repository cache
     * (the viewer presses because the provider just failed) and merges its
     * rows into the retained list, keeping every other add-on's rows intact.
     */
    fun retryFailedAddon(addonName: String) {
        val request = lastRequest ?: return
        val targetKey = "${request.contentType}:${request.streamId}"
        if (_loadedKey.value != targetKey) return
        if (addonName !in _addonFailures.value) return
        if (addonName in _retryingAddons.value) return
        val addon = runCatching { addonManager.getEnabledAddons() }
            .getOrDefault(emptyList())
            .firstOrNull { it.name == addonName && it.resources.contains("stream") }
            ?: return
        val generation = stateGeneration
        val ticket = fetchGeneration
        val retryOrdinals = StreamKeyOrdinals(baseStreams)
        _retryingAddons.value = _retryingAddons.value + addonName
        viewModelScope.launch(FetchKeyOrdinalsElement(retryOrdinals)) {
            val debugLines = mutableListOf<String>()
            try {
                val outcome = loadAddon(
                    addon = addon,
                    contentType = request.contentType,
                    streamId = request.streamId,
                    debugLines = debugLines,
                    onAddonResult = null,
                    runtimeMinutes = request.runtimeMinutes,
                    forceRefreshOverride = true,
                    showTitle = request.showTitle,
                    showYear = request.showYear
                )
                if (generation != stateGeneration || ticket != fetchGeneration) return@launch
                _debug.value = _debug.value + debugLines
                when (outcome) {
                    is AddonLoadResult.Success -> {
                        mergeRetriedAddon(addonName, outcome, request)
                        _addonFailures.value =
                            _addonFailures.value.filterNot { it == addonName }
                    }
                    is AddonLoadResult.Failure -> {
                        if (addonName !in _addonFailures.value) {
                            _addonFailures.value =
                                (_addonFailures.value + addonName).distinct().sorted()
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // loadAddon carries its own failure domain; the failure name stays.
            } finally {
                _retryingAddons.value = _retryingAddons.value - addonName
            }
        }
    }

    /** Merges one retried add-on's rows into the retained list and tabs. */
    private suspend fun mergeRetriedAddon(
        addonName: String,
        outcome: AddonLoadResult.Success,
        request: StreamsRequest
    ) {
        val others = baseStreams.filterNot { it.addonName == addonName }
        val combined = others + outcome.streams
        val requestedEpisode = EpisodeMatch.requestedFrom(request.streamId)
        val useRanker = AppPreferences.getUseStreamRanker(getApplication())
        val rankingContext = currentMatchContext(
            streamId = request.streamId,
            runtimeMinutes = request.runtimeMinutes,
            streams = combined,
            season = requestedEpisode?.first
        )
        val addonOf: (Stream) -> String? = { stream -> stream.addonName }
        val debridAddons = debridBackedAddons()
        val addonOutcomes = SourceAddonMemory.outcomes(getApplication(), request.streamId)
        val ordered = withContext(backgroundDispatcher) {
            val ranked = if (useRanker) {
                StreamRanker.rankPrepared(
                    StreamRanker.prepare(
                        combined,
                        requestedEpisode,
                        dolbyVisionUseful,
                        request.runtimeMinutes,
                        cachedHashes = TorBoxClient.knownCached(combined.map { it.infoHash }),
                        context = rankingContext,
                        preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
                    ),
                    addonOf = { stream -> stream.addonKey ?: addonOf(stream) },
                    debridAddons = debridAddons
                )
            } else {
                combined
            }
            SourceAddonPreference.ordered(
                streams = ranked,
                addonOf = addonOf,
                outcomes = addonOutcomes,
                preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())
            )
        }
        val deduped = StreamDedup.collapse(ordered)
        val withBadges = withContext(backgroundDispatcher) {
            StreamBadgeEngine.session(getApplication()).apply(deduped)
        }
        val cached = TorBoxClient.knownCached(withBadges.map { it.infoHash }) +
            (activeCachedSet() ?: emptySet())
        val marked = TorBoxCachedBadges.mark(withBadges, cached)
        publishStreams(marked, marked.map { it.addonName })
        val enabledOrder = runCatching {
            addonManager.getEnabledAddons()
                .filter { it.resources.contains("stream") }
                .map { it.name }
        }.getOrDefault(emptyList())
        val retriedGroup = StreamDedup.collapse(marked.filter { it.addonName == addonName })
        val groups = (unfilteredGroups.filterNot { it.addonName == addonName } +
            listOf(StreamAddonGroup(addonName, retriedGroup)))
            .filter { it.streams.isNotEmpty() }
            .sortedBy { group ->
                enabledOrder.indexOf(group.addonName).let { if (it < 0) Int.MAX_VALUE else it }
            }
        publishGroups(groups)
    }

    /**
     * The diagnostics block for one fetch: how many sources came back, and for
     * the head of the list, which add-on sent each one and why it is there.
     *
     * The add-on is carried alongside because the ranked list mixes every
     * add-on's results into one — once the ranker reorders them, "whose link is
     * this" stops being readable from the list, which is the first question a
     * complaint about the order asks.
     */
    private fun rankReportLines(
        streams: List<Stream>,
        addonOf: (Stream) -> String?,
        ranked: Boolean,
        requestedEpisode: Pair<Int, Int>?,
        runtimeMinutes: Int?,
        debridAddons: Set<String>,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        // The reorder that ran after the ranker, when it moved a row (see
        // [SourceAddonPreference]). Null = nothing moved, so the ranker's own
        // lines are the whole explanation.
        reordered: String? = null,
        // Lines about the answer that are not about a row: the type guard's
        // dropped count and the stored-scheme note (see [RowMediaType] and
        // [SchemeResetOffer]). They stay in the report even when the list is
        // empty, which is precisely when they are the only explanation there is.
        notes: List<String> = emptyList(),
        // SourcePicker Batch E5: the same pipeline inputs that painted the list.
        // [streams] is already the painted (fenced/demoted/deduped) order, so
        // the paste prints it row for row and marks each row's own inputs.
        sourceOutcomes: SourceAddonPreference.Outcomes? = null,
        languageDemotedAddons: Set<String> = emptySet(),
        failedRecently: ((Stream) -> Boolean)? = null
    ): List<String> {
        val hostFailed: (Stream) -> Boolean = failedRecently ?: { stream ->
            com.kennyb1201.kbstream.data.player.HostFailureMemory
                .recentlyFailedUrl(stream.url)
        }
        val titleReportLine = context.showTitle?.takeIf { it.isNotBlank() }?.let { show ->
            val checks = streams.map { EpisodeMatch.titleCheck(it, show, context.showYear) }
            val different = checks.count { it.verdict == EpisodeMatch.Verdict.DIFFERENT }
            val matches = checks.count { it.verdict == EpisodeMatch.Verdict.MATCHES }
            val unknown = checks.count { it.verdict == EpisodeMatch.Verdict.UNKNOWN }
            val contradictions = checks.count { it.contradiction }
            "  title=$show titleVerdicts=DIFFERENT:$different MATCHES:$matches UNKNOWN:$unknown" +
                (if (contradictions > 0) " titleContradictions=$contradictions" else "")
        }
        if (streams.isEmpty()) {
            return listOf("streams: none returned") + listOfNotNull(titleReportLine) + notes
        }

        return buildList {
            add(
                "streams: ${streams.size} source(s), " +
                    (if (ranked) "ranked" else "add-on order") +
                    // The request the block belongs to, named here rather than
                    // inferred from a source's "[declared != requested]"
                    // bracket: when nothing in the list declares an episode
                    // there is no bracket at all, and the one block per episode
                    // is otherwise indistinguishable from its neighbors.
                    (requestedEpisode?.let { " for S%02dE%02d".format(it.first, it.second) } ?: "") +
                    ", top $RANK_REPORT_TOP:"
            )
            titleReportLine?.let { add(it) }
            reordered?.let { add("  reorder: $it") }
            notes.forEach { add("  $it") }
            streams.take(RANK_REPORT_TOP).forEach { stream ->
                add(
                    "  ${addonOf(stream) ?: "?"} · " +
                        StreamRanker.explain(
                            stream,
                            requestedEpisode,
                            // The parameters the order was actually built with,
                            // not the defaults: a report that printed a DV
                            // bonus for a box that cannot show DV - or a
                            // density score for a runtime the request did not
                            // carry, or a debrid tier for an add-on set that
                            // never reached the ranker - would explain a
                            // different list.
                            dolbyVisionUseful,
                            runtimeMinutes,
                            addonOf = addonOf,
                            debridAddons = debridAddons,
                            context = context,
                            preferredLanguage = AppLanguage.preferredContentLanguage(getApplication()),
                            failedRecently = hostFailed(stream),
                            languageDemoted = languageDemotedAddons.any { addon ->
                                SourceAddonPreference.normalize(addon) ==
                                    SourceAddonPreference.normalize(addonOf(stream))
                            }
                        )
                )
            }
            // Why auto-play did or did not start a source, in the report's own
            // words: with a series episode in the request the head of this
            // list is not always the one it plays, and "it went to the picker"
            // has to be readable from the report rather than from the TV.
            if (requestedEpisode != null && EpisodeMatch.onlyOtherEpisodes(streams, requestedEpisode.first, requestedEpisode.second, context)) {
                add(
                    "  every source declares another episode of S%02d - auto-play stops"
                        .format(requestedEpisode.first)
                )
            }
        }
    }

    /**
     * A row's structured identity (SourcePicker Batch A6): the add-on install
     * identity + normalized hash + fileIdx + URL (+ ordinal), assigned when the
     * row arrived and stored on it. Never a shared `""` and never flipped by a
     * later publish.
     */
    private fun streamKey(stream: Stream): String = StreamKey.of(stream)

    /** Batch H5: a stream/channel reference safe for logs and debug lines. */
    private fun redactedStreamRef(value: String?): String {
        val text = value.orEmpty()
        if (text.isEmpty()) return ""
        return if (text.contains("://")) Redaction.MASK else Redaction.label(text)
    }

    /**
     * One-line identity for the stream that was picked, for both the log and
     * the on-screen debug lines.
     *
     * The line used to print `name` alone, which most Stremio addons leave
     * blank — so `top stream = ` with nothing after it was the normal output,
     * and a bad playback could not be traced back to the result it came from.
     * The fallbacks are ordered by how reliably they identify the stream: the
     * declared name, the display title, the server's filename hint, then the
     * URL's own filename — which is the same string the player logs as
     * `uri=...`, so the two log lines can be lined up. The host and the
     * info-hash cover the cases where the addon sends no name at all.
     */
    private fun describeStream(stream: Stream): String {
        val label = listOfNotNull(
            stream.name?.takeIf { it.isNotBlank() },
            stream.title?.takeIf { it.isNotBlank() },
            stream.behaviorHints?.filename?.takeIf { it.isNotBlank() }
        ).map { Redaction.label(it) }
            .filter { it.isNotBlank() && it != Redaction.MASK }
            .distinct()
            .joinToString(" • ")
            .ifBlank { "(unnamed)" }

        return listOfNotNull(
            label.take(DESCRIBE_MAX_LABEL),
            stream.url?.takeIf { it.isNotBlank() }?.let { "host=${Redaction.MASK}" },
            stream.infoHash?.takeIf { it.isNotBlank() }?.let { "hash=${Redaction.MASK}" },
            stream.badges
                .takeIf { it.isNotEmpty() }
                ?.map { Redaction.label(it.name).take(20) }
                ?.filter { it.isNotBlank() }
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString("/")
        ).joinToString(" | ")
    }
}