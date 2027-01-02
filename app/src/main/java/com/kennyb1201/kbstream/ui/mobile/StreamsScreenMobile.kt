package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.showPillToast
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.kennyb1201.kbstream.data.addon.KidsStreamSanitizer
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import com.kennyb1201.kbstream.data.debrid.TorBoxInstantRules
import com.kennyb1201.kbstream.data.debrid.TorBoxPreparer
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.player.PlayedLinkCache
import com.kennyb1201.kbstream.data.player.SourcePickMemory
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.download.DownloadGate
import com.kennyb1201.kbstream.data.download.DownloadIdentity
import com.kennyb1201.kbstream.data.download.DownloadTarget
import com.kennyb1201.kbstream.data.download.DownloadText
import com.kennyb1201.kbstream.data.player.HostFailureMemory
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.reporting.StreamRankReport
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.streamNavigationKey
import com.kennyb1201.kbstream.data.player.BingeGroupMemory
import com.kennyb1201.kbstream.domain.streamengine.AutoplayPick
import com.kennyb1201.kbstream.domain.streamengine.AutoplayWalk
import com.kennyb1201.kbstream.domain.streamengine.CachedInstantPromotion
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import com.kennyb1201.kbstream.ui.player.addonsFor
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.StreamBadgeRow
import com.kennyb1201.kbstream.ui.components.formatRuntimeMinutes
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileFilterChip
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.streams.TorBoxAddOfferDialog
import com.kennyb1201.kbstream.ui.streams.TorBoxCloudConfirmDialog
import com.kennyb1201.kbstream.ui.streams.TorBoxPendingAddOffer
import com.kennyb1201.kbstream.ui.streams.TorBoxPendingCloudPlay
import com.kennyb1201.kbstream.ui.streams.TorBoxPendingWrongEpisode
import com.kennyb1201.kbstream.ui.streams.WrongEpisodeConfirmDialog
import com.kennyb1201.kbstream.ui.streams.PickerLanguageFilter
import com.kennyb1201.kbstream.ui.streams.PickerQualityFilter
import com.kennyb1201.kbstream.ui.streams.PickerReturnState
import com.kennyb1201.kbstream.ui.streams.PickerSizeFilter
import com.kennyb1201.kbstream.ui.streams.PickerSortFilter
import com.kennyb1201.kbstream.ui.streams.bidiIsolate
import com.kennyb1201.kbstream.ui.streams.pickerCount
import com.kennyb1201.kbstream.ui.streams.pickerDeclaredLabel
import com.kennyb1201.kbstream.ui.streams.pickerLanguageName
import com.kennyb1201.kbstream.ui.streams.pickerLocalizedContext
import com.kennyb1201.kbstream.ui.streams.SourcePickerDerived
import com.kennyb1201.kbstream.ui.streams.SourcePickerFilterState
import com.kennyb1201.kbstream.ui.streams.SourcePickerFilters
import com.kennyb1201.kbstream.ui.streams.SourcePickerFocusRules
import com.kennyb1201.kbstream.ui.streams.SourcePickerReturnMemory
import com.kennyb1201.kbstream.ui.streams.SourceRowMenuActions
import com.kennyb1201.kbstream.ui.streams.SourceRowMenuRules
import com.kennyb1201.kbstream.ui.streams.StreamItemKeys
import com.kennyb1201.kbstream.data.reporting.PickerKeyTrace
import com.kennyb1201.kbstream.ui.streams.StreamsViewModel
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.ui.player.PlaybackContentKind
import com.kennyb1201.kbstream.ui.home.failedAddonsMessage
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import com.kennyb1201.kbstream.ui.theme.InterFamily
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The source picker, for a finger.
 *
 * The TV picker is a D-pad list over a full-bleed backdrop: entry focus lands on
 * the first source, the add-on chips adopt on focus, and REFRESH is a focusable
 * chip with an entry-focus fallback. None of that transfers. This screen keeps
 * the *rules* exactly where they are - the same [StreamsViewModel], the same
 * auto-play decision (`EpisodeMatch.autoplayPick` + `AutoPlayQuality.cappedPick`
 * and the same rank report), the same manual-pick and refresh suppression, the
 * same per-add-on tabs and the same "the file says another episode" labelling -
 * and rebuilds only the presentation:
 *
 *  - Back is the platform's own dispatcher, so the picker needs no new route
 *    callback (the TV screen has none either);
 *  - REFRESH is a button, not a chip that has to be focused to exist;
 *  - the add-on tabs are a touch [FilterChip] row where a tap IS the choice,
 *    instead of adopting on focus;
 *  - one vertical list of source cards on the void, with the still behind the
 *    header rather than the whole screen (a solid plate keeps long release names
 *    readable on a small panel).
 *
 * Deliberately *not* here (noted, not silently dropped): the TV's focus-entry
 * latch and scroll-to-first-source effects (there is no focus to place), the
 * spinning refresh mark (the button's label carries the state), and the
 * screen-reader grouping the TV card gets from tv-material3's Card semantics.
 * Tracked, with the rest of the port, in `docs/mobile_port.md`.
 */
@Composable
fun StreamsScreenMobile(
    title: String,
    displayName: String,
    /**
     * The target on screen - the route's own contentType/streamId. REFRESH re-asks
     * for THIS title instead of replaying one remembered in the ViewModel (see
     * StreamsViewModel.refresh).
     */
    contentType: String,
    streamId: String,
    season: Int?,
    episode: Int?,
    runtimeMinutes: Int?,
    backdropUrl: String?,
    tmdbId: Int?,
    clearLogoUrl: String?,
    suppressAutoSelect: Boolean,
    /** The binge identity this picker continues from (spec C19); null = none. */
    bingeGroup: String? = null,
    bingeAddonName: String? = null,
    /** The show, for recalling a cold start's binge identity. */
    parentId: String? = null,
    seasonCount: Int? = null,
    onStreamSelected: (
        selected: Stream,
        allSources: List<Stream>,
        sourceAddons: List<String?>,
        // The add-on tab the viewer had selected when they tapped this row
        // (null for All, or for a launch with no picker at all). It travels
        // ONLY on this manual-tap path: the player keeps a manual "next
        // source" inside that tab while every automatic recovery stays merged.
        // The name, never a tab index - the groups can reorder (see
        // StreamsViewModel.addonGroups).
        selectedAddon: String?
    ) -> Unit,
    /** SourcePicker Batch I5: empty-state doors (Settings/add-ons/TorBox key). */
    onOpenSettings: () -> Unit = {},
    onOpenAddons: () -> Unit = {},
    onOpenTorBoxKey: () -> Unit = {},
    viewModel: StreamsViewModel
) {
    // SourcePicker Batch I3: leaving the picker stops every load leg that
    // spends network or TorBox quota.
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelActiveLoad() }
    }
    MobileTheme {
        val streams by viewModel.streams.collectAsStateWithLifecycle()
        val sourceAddons by viewModel.sourceAddons.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val loadedKey by viewModel.loadedKey.collectAsStateWithLifecycle()
        val addonGroups by viewModel.addonGroups.collectAsStateWithLifecycle()
        // The add-ons that did not answer this request, named above the rows
        // they would have added - the same line the television picker shows.
        // A failed add-on contributes no sources, so without it a picker short
        // one provider's rows read exactly like a title with thin sources.
        val addonFailures by viewModel.addonFailures.collectAsStateWithLifecycle()
        val retryingAddons by viewModel.retryingAddons.collectAsStateWithLifecycle()
        val droppedByTypeGuard by viewModel.droppedByTypeGuard.collectAsStateWithLifecycle()
        val droppedByRanker by viewModel.droppedByRanker.collectAsStateWithLifecycle()
        val sourceOverflow by viewModel.sourceOverflow.collectAsStateWithLifecycle()
        val schemeResetOffer by viewModel.schemeResetOffer.collectAsStateWithLifecycle()
        // The same state the television picker reads, from the same ViewModel:
        // the Cached-only filter is applied once, where the list is published.
        val cachedOnly by viewModel.cachedOnly.collectAsStateWithLifecycle()
        // The one discreet row that says a TorBox cloud file exists for this
        // episode while the feature is switched off (spec F4c).
        val cloudOffer by viewModel.cloudOffer.collectAsStateWithLifecycle()
        // SourcePicker Batch I2: derived presentation is computed once per
        // publish off Main by the ViewModel.
        val presentation by viewModel.presentation.collectAsStateWithLifecycle()
        val presentationReady = presentation.rowCount == streams.size
        // SourcePicker Batch B: the active profile's kids state drives both
        // the row paint sanitizer and the download menu gate.
        val activeProfile by com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
            .collectAsStateWithLifecycle()
        val kidsProfile = activeProfile?.kidsMaxAge != null
        val pickerProfileId = activeProfile?.id
        val addonTabFallback = stringResource(R.string.player_current_source)
        val context = LocalContext.current
        val kbResources = androidx.compose.ui.platform.LocalResources.current
        // SourcePicker Batch F6: paint follows the same memory the press writes.
        var lastPickedIdentity by remember(loadedKey, parentId, season, episode) {
            mutableStateOf(SourcePickMemory.lastPickedIdentity(context, parentId, season, episode))
        }
        val matchContext = presentation.matchContext
        val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
        // SourcePicker Batch I2: one prefs read for the whole list; rows no
        // longer read the badge-order setting per recomposition.
        val badgesAbove = remember(context, syncedRevision) {
            AppPreferences.getBadgesAboveFile(context)
        }
        // SourcePicker Batch I2: keyed identity lookup for the add-on behind a
        // row (never an O(N²) identity scan per row).
        val sourceAddonByStream = remember(streams, sourceAddons) {
            val map = java.util.IdentityHashMap<Stream, String?>()
            streams.forEachIndexed { index, row ->
                if (!map.containsKey(row)) {
                    map[row] = sourceAddons.getOrNull(index) ?: row.addonName
                }
            }
            map
        }
        fun addonOfStream(stream: Stream): String? =
            stream.addonName ?: sourceAddonByStream[stream]
        val torBoxRequest = remember(season, episode, runtimeMinutes, parentId, tmdbId, streamId) {
            TorBoxResolve.TorBoxRequest(
                season = season,
                episode = episode,
                runtimeMinutes = runtimeMinutes,
                parentId = parentId ?: EpisodeMatch.seriesRootFrom(streamId),
                tmdbId = tmdbId
            )
        }
        val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
        // This phone's downloads for the profile on screen. The rows read their
        // own download state from here - queued, transferring with its own
        // percentage, paused, here - so the picker says what is true about each
        // source rather than offering the same button for all of them (§4.1).
        val downloads = rememberDownloadRecords()
        // The row whose download menu is open, if any. Held by the screen rather
        // than by the card: a [PosterContextMenu] is its own window layer, and
        // one sheet for the list is what every other phone row menu does.
        var menuRow by remember(loadedKey) { mutableStateOf<MobileStreamMenuRow?>(null) }
        var menuActionTick by remember(loadedKey) { mutableStateOf(0) }
        val routeKey = remember(contentType, streamId) {
            streamNavigationKey(contentType, streamId)
        }

        // A DRM stream cannot play on the MPV engine, so picking one drops the
        // anime verdict published for this request (see the TV picker).
        //
        // A row with no URL of its own is a torrent hash, which this app cannot
        // play by itself (see the TV picker's note): when TorBox holds it, ask
        // for the CDN link first and play that, else say so instead of doing
        // nothing when the card is pressed.
        val resolveScope = rememberCoroutineScope()
        var mintingRowKey by remember(loadedKey, pickerProfileId) { mutableStateOf<String?>(null) }
        // D2: cached-not-held press offer (create-off offer / create-on statement).
        var addOffer by remember(loadedKey, pickerProfileId) {
            mutableStateOf<TorBoxPendingAddOffer?>(null)
        }
        // E6: fuzzy cloud row waiting for filename confirmation.
        var cloudConfirm by remember(loadedKey, pickerProfileId) {
            mutableStateOf<TorBoxPendingCloudPlay?>(null)
        }
        // B3: manual press naming another episode/show waits for confirmation.
        var wrongEpisodeConfirm by remember(loadedKey, pickerProfileId) {
            mutableStateOf<TorBoxPendingWrongEpisode?>(null)
        }
        val phoneIsLiveChannel = PlaybackContentKind.isLive(contentType)

        /**
         * Writes down the row the viewer pressed, and drops the played-link
         * replay entry for this episode - see the television picker's own note
         * (spec 2026-11-15). The forget matters as much as the write: the
         * three-hour replay would otherwise start the OLD source without ever
         * resolving, and the pick would never be consulted.
         */
        fun rememberManualPick(selected: Stream) {
            SourcePickMemory.remember(context, parentId, season, episode, selected)
            lastPickedIdentity = SourcePickMemory.identityOf(selected)
            PlayedLinkCache.forget(context, routeKey)
        }

        fun startSelected(
            selected: Stream,
            allSources: List<Stream>,
            addons: List<String?>,
            selectedAddon: String?,
            confirmedWrongEpisode: Boolean = false
        ) {
            // Stamped before the TorBox mint below, which is part of the wait
            // the viewer is watching (see the TV picker's note, spec 2026-11-15
            // Play-to-first-frame F1).
            com.kennyb1201.kbstream.data.player.PlaybackSessionTrace.markPressed()
            if (selected.drm?.licenseUrl != null) {
                PlayerEngine.clearLaunchAnime()
            }
            // A cloud row needs the same preparation a hash row does (its link
            // is minted from the account on the press) - see TorBoxResolve.
            if (!TorBoxResolve.needsPreparation(selected)) {
                if (confirmedWrongEpisode) {
                    PlayedLinkCache.forget(context, routeKey)
                } else {
                    rememberManualPick(selected)
                }
                // SourcePicker Batch D6: normal row press clears cloud refs.
                val handedSources = TorBoxCloudPicker.forPlayer(allSources)
                onStreamSelected(selected, handedSources, addonsFor(handedSources), selectedAddon)
                return
            }
            val pressedKey = SourceRowMenuRules.rowKeyOf(selected)
            mintingRowKey = pressedKey
            resolveScope.launch {
                try {
                    // Press deadline parity with TV: a manual press is bounded.
                    val result = withTimeoutOrNull(TorBoxResolve.PRESS_DEADLINE_MS) {
                        TorBoxResolve.playableResult(
                            context,
                            selected,
                            torBoxRequest,
                            approvedCreate = true
                        )
                    }
                    if (result == null) {
                        TorBoxResolve.notePressTimeout(selected)
                        showPillToast(
                            context,
                            kbResources.getString(R.string.torbox_stream_prepare_timed_out)
                        )
                        return@launch
                    }
                    val resolved = result.stream
                    if (resolved == null) {
                        if (result.offerAddToAccount) {
                            // D2: offer the account write instead of a bare failure.
                            addOffer = TorBoxPendingAddOffer(
                                selected,
                                allSources,
                                addons,
                                selectedAddon
                            )
                            return@launch
                        }
                        val message = when {
                            result.outcome == TorBoxResolve.OUTCOME_PRESS_TIMEOUT ||
                                result.outcome.contains("timeout") ->
                                kbResources.getString(R.string.torbox_stream_prepare_timed_out)
                            result.noFileMatch && torBoxRequest.isEpisode ->
                                kbResources.getString(
                                    R.string.app_that_source_s_pack_doesn_t_contain,
                                    torBoxRequest.seasonEpisodeLabel
                                )
                            else -> kbResources.getString(R.string.app_torbox_could_not_prepare_this_source)
                        }
                        showPillToast(context, message)
                        return@launch
                    }
                    if (confirmedWrongEpisode) {
                        PlayedLinkCache.forget(context, routeKey)
                    } else {
                        rememberManualPick(selected)
                    }
                    val handedSources = TorBoxCloudPicker.forPlayer(
                        allSources.map { if (it === selected) resolved else it }
                    )
                    onStreamSelected(
                        resolved,
                        // Unpressed cloud rows keep their reference out of the
                        // player's hand-off (see TorBoxCloudPicker.forPlayer).
                        handedSources,
                        addonsFor(handedSources),
                        selectedAddon
                    )
                } finally {
                    if (mintingRowKey == pressedKey) mintingRowKey = null
                }
            }
        }

        fun selectSource(
            selected: Stream,
            allSources: List<Stream>,
            addons: List<String?>,
            selectedAddon: String?
        ) {
            // SourcePicker Batch I3: a second tap/OK while the mint is in
            // flight is the same press, never a second resolve.
            if (mintingRowKey != null) return
            // B3: a manual press that declares another episode/show is labelled
            // and confirmed before anything is minted or written.
            if (EpisodeMatch.manualPickMismatch(selected, season, episode, matchContext)) {
                wrongEpisodeConfirm = TorBoxPendingWrongEpisode(
                    selected,
                    allSources,
                    addons,
                    selectedAddon,
                    declaredLabel = EpisodeMatch.declaredLabel(selected) ?: "?",
                    requestedLabel = "S%02dE%02d".format(season ?: 0, episode ?: 0)
                )
                return
            }
            // E6: a title-only/low-confidence cloud match confirms with its
            // matched filename before anything is minted or written.
            if (TorBoxCloudPicker.needsConfirm(selected)) {
                cloudConfirm = TorBoxPendingCloudPlay(
                    selected,
                    allSources,
                    addons,
                    selectedAddon
                )
                return
            }
            startSelected(selected, allSources, addons, selectedAddon)
        }

        // "Play Manually" (or an episode long-press) opens THIS picker and must
        // not be auto-selected past; MainActivity marks those targets.
        val manualPick = ManualSourceSelection.isPendingPickFor(loadedKey)

        // A viewer's own REFRESH must not relaunch the player: the reload runs
        // the same loading transition auto-play fires on. One press suppresses
        // auto-select for the rest of this picker's life.
        var refreshed by remember(loadedKey) { mutableStateOf(false) }
        val autoSelectSuppressed = suppressAutoSelect || refreshed

        /*
         * Auto-play's candidate rules, as a function of what is LEFT: the walk
         * removes a hash row that would not prepare and picks again, so the
         * episode rules, the season-pack test and the ceiling are re-applied to
         * the remainder (see AutoplayWalk).
         */
        // One capped pick for the whole phone (see autoplayPickFor), so "the row
        // auto-play would play" is one function rather than several opinions.
        // The Detail page no longer downloads, so this picker is its only
        // caller - and it now carries the binge identity the same way the TV
        // picker and the background resolve do (spec C19), handed over by an
        // advance or recalled for this show on a cold start.
        val bingeIdentity = remember(loadedKey, bingeGroup, bingeAddonName, parentId) {
            AutoplayPick.binge(
                memory = parentId?.let { BingeGroupMemory.recall(context, it) },
                handedGroup = bingeGroup,
                handedAddon = bingeAddonName
            )
        }

        fun autoplayPickFrom(remaining: List<Stream>): Stream? =
            autoplayPickFor(
                context = context,
                sources = remaining,
                season = season,
                episode = episode,
                runtimeMinutes = runtimeMinutes,
                binge = bingeIdentity,
                addonOf = { stream -> addonOfStream(stream) },
                // The show, for the viewer's remembered pick (spec 2026-11-15).
                parentId = parentId,
                tmdbId = tmdbId,
                seasonCount = seasonCount,
                episodeContext = matchContext
            )

        /*
         * Auto-play's start, the TV picker's exact route: a url-bearing pick
         * starts at once, a hash row goes through TorBox, and a failure walks to
         * the next candidate - bounded. A press on a card still takes
         * selectSource's one attempt and its message.
         */
        fun autoplayStart(sources: List<Stream>) {
            resolveScope.launch {
                // m19: the phone's half of the TV warm - one batched cached
                // check before the walk, so its own rows are memo hits.
                TorBoxResolve.prefetchCached(context, sources)
                // Spec F5, the TV picker's own rule: a cached hash row starts
                // ahead of an equal neighbour inside its tier, and the list on
                // screen keeps the order it published.
                val walkCached = TorBoxClient.knownCached(sources.map { it.infoHash })
                val ordered = CachedInstantPromotion.promote(
                    sources,
                    walkCached,
                    com.kennyb1201.kbstream.data.settings.AppLanguage
                        .preferredContentLanguage(context)
                )
                val start = AutoplayWalk.start(
                    candidates = ordered,
                    pick = { remaining -> autoplayPickFrom(remaining) },
                    resolve = { TorBoxResolve.playableStream(context, it, torBoxRequest) },
                    // Spec round 2, F2 / Kenny ruling 2027-01-01: the phone's
                    // half of the race rule, cached-only create allowed.
                    canRace = { first, second ->
                        TorBoxInstantRules.canRace(
                            first,
                            second,
                            walkCached,
                            com.kennyb1201.kbstream.data.settings.AppLanguage.preferredContentLanguage(context)
                        ) { TorBoxResolve.mayCreate(context, it) }
                    },
                    onRace = TorBoxResolve::noteRace
                )
                StreamRankReport.noteAutoPlay(
                    (start?.let { picked ->
                        "started · ${StreamRanker.labelOf(picked.stream)}" +
                            if (picked.resolved) " (prepared from its hash)" else ""
                    } ?: "none - the picker is showing instead " +
                        "(episode length ${runtimeMinutes?.let { "$it min" } ?: "unknown"})") +
                        // The four facts a "wrong pick" report needs (spec I19).
                        " · cap=${
                            AppPreferences.getEffectiveAutoPlayQuality(context).takeIf { it > 0 }
                                ?.let { "${it}p" } ?: "none"
                        }" +
                        (if (addonFailures.isEmpty()) ""
                        else " · failed=${addonFailures.joinToString(",")}")
                )
                // Auto-play carries no tab: it is not a tab selection at all,
                // so the player's manual advance must stay merged if the viewer
                // reaches for it.
                start?.let { onStreamSelected(it.stream, it.sources, addonsFor(it.sources), null) }
            }
        }

        // One autoplay attempt per target: the walk makes network calls, so a
        // stream update landing mid-walk must not start a second one.
        var autoplayHandled by remember(loadedKey) { mutableStateOf(false) }

        // Auto-play, with the TV's exact decision chain: the episode pick first
        // (skip dead placeholders and files that declare another episode), then
        // the viewer's quality ceiling, then the walk, then the rank report that
        // says what was started - or why nothing was.
        LaunchedEffect(isLoading, streams, manualPick, presentationReady) {
            if (
                !isLoading && streams.isNotEmpty() && !autoSelectSuppressed &&
                !manualPick && AppPreferences.getAutoSelectStream(context)
            ) {
                if (!presentationReady) return@LaunchedEffect
                if (autoplayHandled) return@LaunchedEffect
                autoplayHandled = true
                val top = autoplayPickFrom(streams)
                if (top == null) {
                    StreamRankReport.noteAutoPlay(
                        "none - the picker is showing instead " +
                            "(episode length ${runtimeMinutes?.let { "$it min" } ?: "unknown"})"
                    )
                } else {
                    autoplayStart(streams)
                }
            }
        }

        val episodeTitle = remember(title, season, episode) {
            episodeTitleFrom(title, season, episode)
        }
        val episodeLabel = if (season != null && episode != null) {
            "S%02d · E%02d".format(season, episode)
        } else {
            null
        }
        // Per-add-on tabs, only when more than one stream add-on answered: with
        // one, the merged list IS that add-on's list.
        // Remembered by add-on NAME, not by index. REFRESH keeps loadedKey, so an
        // index survived while addonGroups could reorder or shrink - and the same
        // index then pointed at a DIFFERENT add-on's streams, or fell out of
        // range (all streams shown with no chip selected).
        var selectedAddonName by remember(loadedKey) { mutableStateOf<String?>(null) }
        // SourcePicker Batch G2: the remembered place (tab, scroll, row) is
        // consumed once on re-entry and restored below; profile-stamped.
        val pickerReturnTarget = remember(pickerProfileId, contentType, streamId, season, episode) {
            SourcePickerReturnMemory.key(pickerProfileId, contentType, streamId, season, episode)
        }
        var pendingReturn by remember(loadedKey, pickerProfileId) {
            mutableStateOf(SourcePickerReturnMemory.consume(pickerReturnTarget))
        }
        val selectedAddonIndex = selectedAddonName
            ?.let { name -> addonGroups.indexOfFirst { it.addonName == name } }
            ?: -1
        // SourcePicker Batch F2: a stale tab name falls back to All and clears
        // the launch scope with it.
        LaunchedEffect(addonGroups, selectedAddonName) {
            if (selectedAddonName != null && addonGroups.none { it.addonName == selectedAddonName }) {
                selectedAddonName = null
            }
        }
        LaunchedEffect(addonGroups, pendingReturn) {
            val restore = pendingReturn ?: return@LaunchedEffect
            val wanted = restore.selectedAddonName ?: return@LaunchedEffect
            if (addonGroups.any { it.addonName == wanted } && selectedAddonName != wanted) {
                selectedAddonName = wanted
            }
        }
        var filterState by remember(loadedKey) { mutableStateOf(SourcePickerFilterState()) }
        var focusedRowKey by remember(loadedKey, pickerProfileId) { mutableStateOf<String?>(null) }
        var filterFocusAnchor by remember(loadedKey, pickerProfileId) { mutableStateOf<String?>(null) }
        var priorVisibleKeys by remember(loadedKey, pickerProfileId) {
            mutableStateOf<List<String>>(emptyList())
        }
        val preferredLanguage = remember(context) {
            com.kennyb1201.kbstream.data.settings.AppLanguage.preferredContentLanguage(context)
        }
        val cachedOnlySetting = remember(context, loadedKey, syncedRevision) {
            AppPreferences.getTorboxCachedOnly(context)
        }
        val tabStreams =
            if (addonGroups.size > 1 && selectedAddonIndex >= 0) {
                addonGroups[selectedAddonIndex].streams
            } else {
                streams
            }
        val visibleStreams = remember(tabStreams, filterState, preferredLanguage) {
            SourcePickerFilters.apply(tabStreams, filterState, preferredLanguage) { row ->
                SourcePickerDerived.addonLabel(row, null)
            }
        }
        // Background preparer parity with TV: top candidate(s) when the picker
        // opens, bounded and rate-limited, cached-only create.
        LaunchedEffect(loadedKey, visibleStreams) {
            if (visibleStreams.isNotEmpty()) {
                TorBoxPreparer.prepareTop(context, visibleStreams, torBoxRequest)
            }
        }
        // SourcePicker Batch F6: the row autoplay would start now.
        val autoplayPickMark = remember(
            streams, season, episode, runtimeMinutes, matchContext, bingeIdentity, loadedKey,
            presentationReady
        ) {
            if (!presentationReady || streams.isEmpty()) {
                null
            } else {
                runCatching { autoplayPickFrom(streams) }.getOrNull()
            }
        }
        // SourcePicker duplicate-key fix: the shared TV+phone helper builds the
        // keys in one pass over the visible rows; presentation pairs only on
        // snapshot identity + generation, and every key is unique by construction.
        val keyBuild = remember(visibleStreams, streams, presentation) {
            StreamItemKeys.visible(visibleStreams, streams, presentation)
        }
        LaunchedEffect(keyBuild.diagnostics) {
            PickerKeyTrace.note(keyBuild.diagnostics)
        }
        val streamKeys = keyBuild.keys

        // The count follows the list on screen: on a tab it counts that add-on's
        // rows, not All's - the merged count read as a miscount of the rows
        // below it.
        val localizedContext = pickerLocalizedContext(context)
        var sourceLabel = when {
            isLoading -> if (visibleStreams.isNotEmpty()) {
                localizedContext.resources.getQuantityString(
                    R.plurals.streams_sources_so_far,
                    visibleStreams.size,
                    pickerCount(context, visibleStreams.size)
                )
            } else {
                localizedContext.getString(R.string.app_finding_sources)
            }
            visibleStreams.isNotEmpty() -> localizedContext.resources.getQuantityString(
                R.plurals.streams_sources_found,
                visibleStreams.size,
                pickerCount(context, visibleStreams.size)
            )
            // SourcePicker Batch C5: a playable cloud file is not "no sources".
            cloudOffer -> TorBoxCloudPicker.OFFER_LABEL
            else -> localizedContext.getString(R.string.app_no_sources_found)
        }
        val hiddenCount = (tabStreams.size - visibleStreams.size).coerceAtLeast(0) +
            sourceOverflow + droppedByRanker + cachedOnly.hidden
        if (!isLoading && visibleStreams.isNotEmpty()) {
            SourcePickerDerived.countDetail(visibleStreams.size, hiddenCount, context)?.let { detail ->
                sourceLabel = "$sourceLabel \u00b7 $detail"
            }
        }

        // SourcePicker Batch I2: these notices are recomputed once per publish
        // off Main by StreamsViewModel.schedulePresentation:
        // EpisodeMatch.onlyOtherEpisodes(streams, season, episode, matchContext)
        // and AutoPlayQuality.ceilingNotice(streams, ...), never over every
        // stream on Main during composition.
        val mismatchNotice = presentation.mismatchNotice
        val ceilingNotice = presentation.ceilingNotice

        // The still the viewer chose for this title's streams page, when they
        // chose one - the same override the TV screen honours.
        val overridePaths = rememberImageOverridePaths()
        val backdrop = imageOverrideBackdropUrl(
            paths = overridePaths,
            tmdbId = tmdbId,
            screen = ImageOverrides.SCREEN_STREAMS,
            fallbackUrl = backdropUrl
        )

        // SourcePicker Batch G2/G3: list state is per-tab (a tab change starts a
        // fresh state at the top) and rows are keyed, so arrivals insert around
        // the thumb without shifting the visible row. The absolute index of row
        // 0 in the single LazyColumn (header + failures + controls + tab sum +
        // filters + cloud offer) converts a stream key to a scroll target.
        val listState = remember(loadedKey, selectedAddonName) { LazyListState() }
        val phoneTabSum = addonGroups.sumOf { it.streams.size }
        val streamItemOffset = 1 +
            (if (addonFailures.isNotEmpty()) 1 else 0) +
            1 +
            (if (addonGroups.size > 1 && phoneTabSum > streams.size) 1 else 0) +
            1 +
            (if (cloudOffer) 1 else 0)
        LaunchedEffect(selectedAddonName, loadedKey, pendingReturn, visibleStreams.isNotEmpty()) {
            val restore = pendingReturn ?: return@LaunchedEffect
            val wantedTab = restore.selectedAddonName
            if (wantedTab != null) {
                val hasGroup = addonGroups.any { it.addonName == wantedTab }
                if (hasGroup && selectedAddonName != wantedTab) return@LaunchedEffect
                if (!hasGroup && isLoading) return@LaunchedEffect
            }
            if (visibleStreams.isEmpty()) {
                if (!isLoading) pendingReturn = null
                return@LaunchedEffect
            }
            val rowIndex = restore.focusedRowKey
                ?.let { key -> streamKeys.indexOf(key) }
                ?.takeIf { it >= 0 }
            val target = if (rowIndex != null) {
                streamItemOffset + rowIndex
            } else {
                restore.scrollIndex.coerceAtLeast(0)
            }
            listState.scrollToItem(target, restore.scrollOffset.coerceAtLeast(0))
            pendingReturn = null
        }
        // A filter press records the row the viewer was on; if the filter
        // removes it, the list scrolls to the named neighbour instead of
        // stranding the viewport.
        LaunchedEffect(streamKeys, filterFocusAnchor) {
            val anchor = filterFocusAnchor
            if (anchor != null) {
                if (anchor in streamKeys) {
                    filterFocusAnchor = null
                } else if (streamKeys.isNotEmpty()) {
                    SourcePickerFocusRules.neighbourKey(priorVisibleKeys, anchor, streamKeys)
                        ?.let { neighbour ->
                            val index = streamKeys.indexOf(neighbour)
                            if (index >= 0) {
                                resolveScope.launch {
                                    listState.scrollToItem(streamItemOffset + index)
                                }
                            }
                        }
                    filterFocusAnchor = null
                }
            }
            priorVisibleKeys = streamKeys
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
                .mobileScrollbar(listState),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item(key = "header") {
                MobileStreamsHeader(
                    displayName = displayName,
                    backdropUrl = backdrop,
                    clearLogoUrl = clearLogoUrl,
                    episodeLabel = episodeLabel,
                    episodeTitle = episodeTitle,
                    runtimeMinutes = runtimeMinutes,
                    sourceLabel = sourceLabel,
                    // Both can apply at once, and the ceiling notice is the
                    // actionable half - so stack them rather than letting the
                    // other-episode notice hide the one that names the setting.
                    notices = listOfNotNull(mismatchNotice, ceilingNotice),
                    onBack = { backDispatcher?.onBackPressed() }
                )
            }

            if (addonFailures.isNotEmpty()) {
                item(key = "addon-failures") {
                    Column(
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = failedAddonsMessage(addonFailures,
                                surface = localizedContext.getString(R.string.streams_surface_this_list),
                                context = context,
                                localizedSurface = localizedContext.getString(R.string.streams_surface_this_list)
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        addonFailures.forEach { failed ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (kidsProfile) {
                                        KidsStreamSanitizer.safeLabel(failed, true)
                                            ?: addonTabFallback
                                    } else {
                                        failed
                                    },
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                KBButton(
                                    label = if (failed in retryingAddons) {
                                        stringResource(R.string.addons_refreshing)
                                    } else {
                                        stringResource(R.string.action_retry)
                                    }
                                ) { viewModel.retryFailedAddon(failed) }
                            }
                        }
                    }
                }
            }

            item(key = "controls") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Deliberately pressable while a fetch is in flight: a
                    // provider that never answers is exactly when a viewer
                    // reaches for REFRESH, and a second press supersedes the
                    // first rather than stacking on it (see
                    // StreamsViewModel.load). Disabling it here would strand a
                    // hanging picker with Back as its only way out.
                    KBButton(
                        label = if (refreshed && isLoading) stringResource(R.string.addons_refreshing) else stringResource(R.string.addons_refresh),
                        onClick = {
                            refreshed = true
                            viewModel.refresh(contentType, streamId, runtimeMinutes)
                        }
                    )
                    if (addonGroups.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "all") {
                                MobileAddonChip(
                                    label = localizedContext.getString(
                                        R.string.streams_tab_label,
                                        localizedContext.getString(R.string.app_all),
                                        pickerCount(context, streams.size)
                                    ),
                                    selected = selectedAddonIndex < 0,
                                    onClick = { selectedAddonName = null }
                                )
                            }
                            itemsIndexed(
                                items = addonGroups,
                                key = { index, group -> "addon:" + index + ":" + group.addonName }
                            ) { index, group ->
                                MobileAddonChip(
                                    label = localizedContext.getString(
                                        R.string.streams_tab_label,
                                        bidiIsolate(
                                            if (kidsProfile) {
                                                KidsStreamSanitizer.safeLabel(group.addonName, true)
                                                    ?: addonTabFallback
                                            } else {
                                                group.addonName
                                            }
                                        ),
                                        pickerCount(context, group.streams.size)
                                    ),
                                    selected = selectedAddonIndex == index,
                                    onClick = { selectedAddonName = group.addonName }
                                )
                            }
                        }
                    }
                }
            }

            // SourcePicker Batch F3: explain when multi-attribution rows put the
            // tab sum above All's row count. Batch H copy debt.
            if (addonGroups.size > 1 && phoneTabSum > streams.size) {
                item(key = "tab-sum") {
                    Text(
                        text = localizedContext.getString(
                            R.string.streams_tab_sum,
                            pickerCount(context, phoneTabSum),
                            pickerCount(context, streams.size)
                        ),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)
                    )
                }
            }
            item(key = "stream-filters") {
                MobileStreamFilterBar(
                    state = filterState,
                    onStateChange = { next ->
                        if (next != filterState) {
                            filterFocusAnchor = focusedRowKey ?: filterFocusAnchor
                        }
                        filterState = next
                    },
                    preferredLanguage = preferredLanguage,
                    cachedOnlySetting = cachedOnlySetting,
                    shown = visibleStreams.size,
                    total = tabStreams.size
                )
            }

            // SourcePicker Batch C5: the cloud offer paints in every state,
            // including an otherwise-empty picker.
            if (cloudOffer) {
                item(key = "torbox-cloud-offer") {
                    KBButton(
                        label = TorBoxCloudPicker.OFFER_LABEL,
                        modifier = Modifier.padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp
                        )
                    ) { viewModel.revealCloudRows() }
                }
            }

            when {
                // Rows render as add-ons answer (the ViewModel publishes them
                // per add-on); only an empty hand shows the hero, so a 1 s
                // first answer is not hidden behind a 15 s second one.
                visibleStreams.isEmpty() && isLoading -> item(key = "loading") {
                    MobileStreamsHeroState(
                        title = stringResource(R.string.app_finding_sources_2),
                        message = stringResource(R.string.app_checking_installed_stream_add_ons),
                        loading = true
                    )
                }

                visibleStreams.isEmpty() && cloudOffer -> Unit

                visibleStreams.isEmpty() -> item(key = "empty") {
                    // Said in the same order of actionability as the TV picker:
                    // the saved numbering first (it comes with the reset), then
                    // the type guard's own count, then the provider hint - which
                    // is only the answer when neither of the app's own reasons
                    // applies.
                    val emptyMessage = when {
                        schemeResetOffer != null ->
                            localizedContext.getString(R.string.streams_empty_mismatch_numbering)

                        droppedByTypeGuard > 0 ->
                            localizedContext.resources.getQuantityString(
                                R.plurals.streams_hidden_type_guard,
                                droppedByTypeGuard,
                                pickerCount(context, droppedByTypeGuard)
                            )

                        // The Cached-only filter emptied the list: a setting the
                        // viewer can act on, named as such rather than the
                        // generic provider hint (spec F4).
                        cachedOnly.hidden > 0 ->
                            localizedContext.resources.getQuantityString(
                                R.plurals.streams_cached_only_hidden,
                                cachedOnly.hidden,
                                pickerCount(context, cachedOnly.hidden)
                            )

                        cachedOnly.keyMissing ->
                            localizedContext.getString(R.string.streams_empty_cached_key_missing)

                        else -> localizedContext.getString(R.string.streams_empty_provider_hint)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        MobileStreamsHeroState(
                            title = stringResource(R.string.app_no_sources_found),
                            message = emptyMessage
                        )
                        // The one correction the empty state can offer, and only
                        // where the ViewModel says a stored scheme could be the
                        // reason (see SchemeResetOffer). One tap: clearing it is
                        // non-destructive - the next file this show plays
                        // re-detects and re-stores it.
                        schemeResetOffer?.let { offer ->
                            KBButton(
                                label = stringResource(R.string.app_reset_episode_numbering_for_this_show),
                                modifier = Modifier.padding(bottom = 20.dp)
                            ) {
                                viewModel.resetSchemeAndReload(
                                    contentType,
                                    streamId,
                                    offer.stableShowId
                                )
                            }
                        }
                        // SourcePicker Batch I5: empty-state doors beside
                        // Refresh/Back; Back from each returns to this picker.
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 20.dp)
                        ) {
                            KBButton(label = stringResource(R.string.settings_settings)) {
                                onOpenSettings()
                            }
                            if (!(kidsProfile && activeProfile?.kidsHideAddons == true)) {
                                KBButton(label = stringResource(R.string.addons_title)) {
                                    onOpenAddons()
                                }
                            }
                            KBButton(label = stringResource(R.string.settings_torbox_api_key)) {
                                onOpenTorBoxKey()
                            }
                        }
                    }
                }

                else -> {
                    itemsIndexed(
                        items = visibleStreams,
                        key = { index, _ -> streamKeys[index] }
                    ) { index, stream ->
                        val rowKey = streamKeys[index]
                        // The id the player will carry as `parent_id` for this
                        // title, so a download made here lands on the same
                        // watch-history row a streamed play does. Published by
                        // the route on a phone only; a picker with no route
                        // memory (a direct call in a test, say) falls back to
                        // the target's own id rather than refusing to offer a
                        // download.
                        val route = CurrentStreamsRoute.current(routeKey)
                        val parentId = route?.parentId?.takeIf { it.isNotBlank() } ?: streamId
                        val parentType = route?.parentType?.takeIf { it.isNotBlank() } ?: contentType
                        val gate = downloadGate(
                            context,
                            stream,
                            isLiveChannel = phoneIsLiveChannel,
                            kidsProfile = kidsProfile,
                            wrongEpisode = EpisodeMatch.isOtherEpisode(
                                stream,
                                season,
                                episode,
                                matchContext
                            ),
                            knownBad = StreamRanker.isKnownBadStream(stream, preferredLanguage)
                        )
                        val target = downloadTargetFor(
                            parentId = parentId,
                            parentType = parentType,
                            title = displayName,
                            qualityLabel = StreamRanker.labelOf(stream),
                            episodeLabel = episodeLabel,
                            season = season,
                            episode = episode,
                            posterUrl = route?.posterUrl,
                            episodeStreamId = streamId,
                            runtimeMinutes = runtimeMinutes,
                            declaredSizeBytes = stream.behaviorHints?.videoSize
                        )
                        val streamMediaKey = DownloadIdentity.mediaKey(
                            parentId,
                            parentId
                        )
                        val streamRecord = downloadFor(downloads, streamMediaKey, season, episode)
                            ?.takeIf { SourceRowMenuRules.recordMatchesStream(it, stream) }
                        val rowMenuRecord = SourceRowMenuRules.recordOf(
                            stream = stream,
                            addonLabel = addonOfStream(stream),
                            isLiveChannel = phoneIsLiveChannel,
                            kidsProfile = kidsProfile,
                            season = season,
                            episode = episode,
                            context = matchContext,
                            preferredLanguage = preferredLanguage
                        )
                        val openRowMenu: () -> Unit = {
                            menuRow = MobileStreamMenuRow(
                                stream = stream,
                                gate = gate,
                                target = target,
                                rowKey = rowKey,
                                // The row's existing media key - the
                                // same one DownloadsManager.enqueue
                                // writes - so the menu reads the same
                                // record the row always has (spec §2).
                                mediaKey = DownloadIdentity.mediaKey(
                                    parentId,
                                    parentId
                                )
                            )
                        }
                        val streamPlan = when (gate) {
                            DownloadGate.Hidden -> emptyList()
                            is DownloadGate.Disabled -> downloadPlan(
                                record = streamRecord,
                                idleLabel = DownloadText.downloadLabel(),
                                disabledReason = DownloadText.gateReason(gate.reason),
                                inert = false
                            )
                            DownloadGate.Offline -> downloadPlan(
                                record = streamRecord,
                                idleLabel = DownloadText.gateOffline(),
                                disabledReason = null,
                                inert = true
                            )
                            is DownloadGate.Allowed -> downloadPlan(
                                record = streamRecord,
                                idleLabel = DownloadText.downloadLabel(),
                                disabledReason = null,
                                inert = false
                            )
                        }
                        val streamActions = buildList {
                            addAll(streamPlan.map { item ->
                                KBCustomAction(
                                    label = item.label,
                                    enabled = item.enabled && item.kind != DownloadActionKind.STATE,
                                    destructive = item.kind == DownloadActionKind.DELETE
                                ) {
                                    when (item.kind) {
                                        DownloadActionKind.DOWNLOAD -> downloadPress(
                                            context = context,
                                            scope = resolveScope,
                                            stream = SourceRowMenuRules.retryTarget(rowMenuRecord),
                                            record = streamRecord,
                                            target = target
                                        )
                                        DownloadActionKind.PLAY ->
                                            streamRecord?.let { playDownloaded(context, it) }
                                        DownloadActionKind.PAUSE ->
                                            streamRecord?.let { DownloadsManager.pause(context, it.id) }
                                        DownloadActionKind.RESUME ->
                                            streamRecord?.let { DownloadsManager.resume(context, it.id) }
                                        DownloadActionKind.DELETE ->
                                            streamRecord?.let { DownloadsManager.delete(context, it.id) }
                                        DownloadActionKind.STATE -> Unit
                                    }
                                }
                            })
                            add(KBCustomAction(label = DownloadText.menuDetails()) {
                                SourceRowMenuActions.showDetails(context, rowMenuRecord)
                            })
                            if (SourceRowMenuRules.canCopyLink(rowMenuRecord)) {
                                add(KBCustomAction(label = DownloadText.menuCopyLink()) {
                                    SourceRowMenuActions.copyLink(context, stream)
                                })
                            }
                            add(KBCustomAction(label = DownloadText.menuMarkDead()) {
                                if (SourceRowMenuActions.markDead(stream)) menuActionTick++
                            })
                        }
                        MobileStreamCard(
                            semanticsActions = streamActions,
                            stream = stream,
                            kids = kidsProfile,
                            busy = mintingRowKey == rowKey,
                            downloadState = streamRecord?.let { downloadActionLabel(it) },
                            repaintTick = menuActionTick,
                            badgesAbove = badgesAbove,
                            declaredLabel = remember(stream, season, episode, matchContext) {
                                declaredLabelFor(
                                    stream,
                                    season,
                                    episode,
                                    matchContext,
                                    context
                                )
                            },
                            addonLabel = SourcePickerDerived.addonLabel(
                                stream,
                                addonOfStream(stream)
                            ),
                            autoplayPick = SourcePickerDerived.sameRow(autoplayPickMark, stream),
                            lastPicked = lastPickedIdentity != null &&
                                SourcePickMemory.identityOf(stream) == lastPickedIdentity,
                            // SourcePicker Batch I4: the hold opens the row menu
                            // on every row (kids get details/mark-dead; live and
                            // gated rows have no download), never only when a
                            // download is offered.
                            onLongClick = if (gate == DownloadGate.Hidden) {
                                openRowMenu
                            } else {
                                openRowMenu
                            },
                            // The tab the viewer is looking at goes with the
                            // tap and with nothing else: an auto-play start
                            // carries no tab (see autoplayStart).
                            onClick = {
                                // SourcePicker Batch G2: remember the tab, scroll
                                // and row so Back restores them.
                                focusedRowKey = rowKey
                                SourcePickerReturnMemory.save(
                                    pickerReturnTarget,
                                    PickerReturnState(
                                        selectedAddonName = selectedAddonName,
                                        scrollIndex = listState.firstVisibleItemIndex,
                                        scrollOffset = listState.firstVisibleItemScrollOffset,
                                        focusedRowKey = rowKey
                                    )
                                )
                                selectSource(
                                    stream,
                                    streams,
                                    sourceAddons,
                                    selectedAddonName
                                )
                            }
                        )
                    }
                    // The final ranked list replaces these rows when the last
                    // add-on answers, so name the state instead of letting a
                    // settled-looking list reorder under the thumb.
                    if (isLoading) {
                        item(key = "loading-more") {
                            Row(
                                modifier = Modifier
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 8.dp
                                    )
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                com.kennyb1201.kbstream.ui.components.KBSpinner(
                                    modifier = Modifier,
                                    size = 14.dp
                                )
                                Text(
                                    text = stringResource(R.string.app_still_finding_sources),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        wrongEpisodeConfirm?.let { pending ->
            WrongEpisodeConfirmDialog(
                declaredLabel = pending.declaredLabel,
                requestedLabel = pending.requestedLabel,
                fileName = pending.stream.behaviorHints?.filename
                    ?: pending.stream.title.orEmpty(),
                onDismiss = { wrongEpisodeConfirm = null },
                onConfirm = {
                    wrongEpisodeConfirm = null
                    startSelected(
                        pending.stream,
                        pending.allSources,
                        pending.addons,
                        pending.selectedAddon,
                        confirmedWrongEpisode = true
                    )
                }
            )
        }

        cloudConfirm?.let { pending ->
            TorBoxCloudConfirmDialog(
                fileName = pending.stream.behaviorHints?.filename
                    ?: pending.stream.title.orEmpty(),
                onDismiss = { cloudConfirm = null },
                onConfirm = {
                    cloudConfirm = null
                    startSelected(
                        pending.stream,
                        pending.allSources,
                        pending.addons,
                        pending.selectedAddon
                    )
                }
            )
        }

        addOffer?.let { offer ->
            TorBoxAddOfferDialog(
                onDismiss = { addOffer = null },
                onConfirm = {
                    // D2: identity is pinned at the accept press; declining
                    // above writes nothing because no request was made yet.
                    addOffer = null
                    val identity = com.kennyb1201.kbstream.data.debrid.TorBoxWriteIdentity
                        .capture(context)
                    val pressedKey = SourceRowMenuRules.rowKeyOf(offer.stream)
                    mintingRowKey = pressedKey
                    resolveScope.launch {
                        try {
                            var landed = false
                            var result: TorBoxResolve.PlayableResult? = null
                            val completed = withTimeoutOrNull(TorBoxResolve.PRESS_DEADLINE_MS) {
                                val write = TorBoxClient.createTorrentByHash(
                                    context,
                                    offer.stream.infoHash.orEmpty(),
                                    identity,
                                    cachedOnly = false
                                )
                                landed = when (write) {
                                    is com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult.Ok -> true
                                    is com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult.Refused ->
                                        write.code == "ALREADY_PRESENT"
                                    com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult.Unknown -> {
                                        // C3: the create core already bounded-rechecked and
                                        // stayed Unknown. Re-check once more under the
                                        // pinned identity; null stays fail-closed.
                                        TorBoxClient.recheckTorrentPresence(
                                            context,
                                            offer.stream.infoHash.orEmpty(),
                                            identity
                                        ) != null
                                    }
                                }
                                if (!landed) return@withTimeoutOrNull false
                                // Consent was already spent on the explicit add; resolving
                                // again must hydrate/read, never create a second time (C2).
                                result = TorBoxResolve.playableResult(
                                    context,
                                    offer.stream,
                                    torBoxRequest,
                                    approvedCreate = false
                                )
                                true
                            }
                            if (completed == null) {
                                TorBoxResolve.notePressTimeout(offer.stream)
                                showPillToast(
                                    context,
                                    kbResources.getString(R.string.torbox_stream_prepare_timed_out)
                                )
                                return@launch
                            }
                            if (!landed) {
                                showPillToast(
                                    context,
                                    kbResources.getString(
                                        R.string.app_torbox_could_not_prepare_this_source
                                    )
                                )
                                return@launch
                            }
                            val resolved = result?.stream
                            if (resolved == null) {
                                val message = if (result?.outcome?.contains("timeout") == true) {
                                    kbResources.getString(R.string.torbox_stream_prepare_timed_out)
                                } else {
                                    kbResources.getString(
                                        R.string.app_torbox_could_not_prepare_this_source
                                    )
                                }
                                showPillToast(context, message)
                                return@launch
                            }
                            rememberManualPick(offer.stream)
                            val handedSources = TorBoxCloudPicker.forPlayer(
                                offer.allSources.map {
                                    if (it === offer.stream) resolved else it
                                }
                            )
                            onStreamSelected(
                                resolved,
                                handedSources,
                                addonsFor(handedSources),
                                offer.selectedAddon
                            )
                        } finally {
                            if (mintingRowKey == pressedKey) mintingRowKey = null
                        }
                    }
                }
            )
        }

        // The row's download menu.
        //
        // It is the same touch [PosterContextMenu] every other phone row menu
        // uses, so a hold looks and dismisses the same here as on a poster -
        // and its rows are [downloadPlan]'s, the state machine the chip used to
        // draw, so a state cannot mean one thing here and another in the
        // Downloads screen.
        menuRow?.let { row ->
            // Read live, not at press time: the menu is open while the
            // download it started changes state, and it must say what is true
            // now rather than what was true when the finger went down.
            val record = downloadFor(downloads, row.mediaKey, season, episode)
                ?.takeIf { SourceRowMenuRules.recordMatchesStream(it, row.stream) }
            // SourcePicker Batch I4: the menu record is the pressed row's own
            // identity; heading, Retry and state all name that row.
            val pressed = SourceRowMenuRules.recordOf(
                stream = row.stream,
                addonLabel = addonOfStream(row.stream),
                isLiveChannel = phoneIsLiveChannel,
                kidsProfile = kidsProfile,
                season = season,
                episode = episode,
                context = matchContext,
                preferredLanguage = preferredLanguage
            )
            val gate = SourceRowMenuRules.isAllowedForDownload(
                pressed,
                DownloadsManager.isOnline(context)
            )
            val plan = when (gate) {
                DownloadGate.Hidden -> emptyList()
                is DownloadGate.Disabled -> downloadPlan(
                    record = record,
                    idleLabel = DownloadText.downloadLabel(),
                    disabledReason = DownloadText.gateReason(gate.reason),
                    inert = false
                )
                DownloadGate.Offline -> downloadPlan(
                    record = record,
                    idleLabel = DownloadText.gateOffline(),
                    disabledReason = null,
                    inert = true
                )
                is DownloadGate.Allowed -> downloadPlan(
                    record = record,
                    idleLabel = DownloadText.downloadLabel(),
                    disabledReason = null,
                    inert = false
                )
            }
            val actions = mutableListOf<PosterContextAction>()
            plan.forEach { item ->
                actions += PosterContextAction(
                    // The reason is only drawn on a disabled row, where it
                    // is the whole point of showing the row at all (DRM).
                    description = item.reason,
                    label = item.label,
                    isDestructive = item.kind == DownloadActionKind.DELETE,
                    isEnabled = item.enabled,
                    onClick = {
                        // The menu closes on press; the row's own state (and
                        // the manager's Toast) is what says it landed.
                        menuRow = null
                        when (item.kind) {
                            DownloadActionKind.DOWNLOAD -> downloadPress(
                                context = context,
                                scope = resolveScope,
                                stream = SourceRowMenuRules.retryTarget(pressed),
                                record = record,
                                target = row.target
                            )

                            DownloadActionKind.PLAY ->
                                record?.let { playDownloaded(context, it) }

                            DownloadActionKind.PAUSE ->
                                record?.let { DownloadsManager.pause(context, it.id) }

                            DownloadActionKind.RESUME ->
                                record?.let { DownloadsManager.resume(context, it.id) }

                            DownloadActionKind.DELETE ->
                                record?.let { DownloadsManager.delete(context, it.id) }

                            // A state word is not an action: the row is
                            // drawn disabled and pressing it does nothing.
                            DownloadActionKind.STATE -> Unit
                        }
                    }
                )
            }
            actions += PosterContextAction(
                label = DownloadText.menuDetails(),
                onClick = {
                    menuRow = null
                    SourceRowMenuActions.showDetails(context, pressed)
                }
            )
            if (SourceRowMenuRules.canCopyLink(pressed)) {
                actions += PosterContextAction(
                    label = DownloadText.menuCopyLink(),
                    onClick = {
                        menuRow = null
                        SourceRowMenuActions.copyLink(context, pressed.stream)
                    }
                )
            }
            actions += PosterContextAction(
                label = DownloadText.menuMarkDead(),
                onClick = {
                    menuRow = null
                    if (SourceRowMenuActions.markDead(pressed.stream)) {
                        menuActionTick++
                    }
                }
            )
            PosterContextMenu(
                title = pressed.heading,
                // The release name only when it is not already the heading: a
                // sheet that prints one line twice says nothing.
                subtitle = pressed.label.takeIf { it != pressed.heading },
                actions = actions,
                onDismiss = { menuRow = null }
            )
        }
    }
}

/**
 * What a source's own text says about the episode, when it says another one.
 * Only the contradiction is labelled (see the TV picker's rule).
 */
private fun declaredLabelFor(
    stream: Stream,
    season: Int?,
    episode: Int?,
    context: EpisodeMatch.Context,
    uiContext: android.content.Context
): String? {
    // A2/A3: title identity labels beside the episode check; contradictory
    // filename/stamped fields stay visible and are named on the card.
    if (!context.showTitle.isNullOrBlank()) {
        val titleCheck = EpisodeMatch.titleCheck(stream, context.showTitle, context.showYear)
        if (titleCheck.verdict == EpisodeMatch.Verdict.DIFFERENT) {
            val declared = titleCheck.declaredTitle ?: pickerDeclaredLabel(uiContext, stream) ?: return null
            val base = pickerLocalizedContext(uiContext).getString(R.string.streams_file_says, declared)
            return if (titleCheck.contradiction) {
                "$base (${titleCheck.contradictionReason ?: "title-contradiction"})"
            } else {
                base
            }
        }
    }
    if (season == null || episode == null) return null
    EpisodeMatch.equivalence(stream, season, episode, context)?.let { equivalence ->
        return EpisodeMatch.coversLabel(equivalence, season, uiContext)
    }
    val declared = pickerDeclaredLabel(uiContext, stream) ?: return null
    return if (EpisodeMatch.isOtherEpisode(stream, season, episode, context)) {
        val base = pickerLocalizedContext(uiContext).getString(R.string.streams_file_says, declared)
        EpisodeMatch.crossFieldContradiction(stream)?.let { reason -> "$base ($reason)" } ?: base
    } else {
        null
    }
}

/**
 * `"Show Name S4 E4 • Episode Name"` -> the episode name. Extracted from
 * everything after the season/episode marker, with one leading separator
 * stripped - the same rule the TV header uses, kept here as a pure function so
 * the phone does not re-parse the title differently.
 */
internal fun episodeTitleFrom(title: String, season: Int?, episode: Int?): String? {
    if (season == null || episode == null) return null
    val paddedSeason = season.toString().padStart(2, '0')
    val paddedEpisode = episode.toString().padStart(2, '0')
    val marker = Regex(
        "S\\s*(?:${season}|$paddedSeason)\\s*E\\s*(?:${episode}|$paddedEpisode)\\b",
        RegexOption.IGNORE_CASE
    )
    return marker.find(title)?.let { match ->
        title.substring(match.range.last + 1)
            .trim()
            .removePrefix("•")
            .removePrefix("-")
            .removePrefix("·")
            .trim()
            .takeIf { it.isNotBlank() }
    }
}

/** The still, the logo or title, and the episode/meta lines. */
@Composable
private fun MobileStreamsHeader(
    displayName: String,
    backdropUrl: String?,
    clearLogoUrl: String?,
    episodeLabel: String?,
    episodeTitle: String?,
    runtimeMinutes: Int?,
    sourceLabel: String,
    // Every explanation that applies, stacked (see the TV picker's note).
    notices: List<String>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    // Batch E (fifth sweep): remember the header requests and cap their decode
    // size so a 21:9 phone header does not pull a full-size asset per frame.
    val backdropRequest = remember(backdropUrl, context) {
        backdropUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(1280, 720)
                .crossfade(true)
                // Hero-class: stays 8888 (see newImageLoader).
                .allowRgb565(false)
                .build()
        }
    }
    val logoHeightPx = with(LocalDensity.current) { 52.dp.roundToPx() }
    val clearLogoRequest = remember(clearLogoUrl, context, logoHeightPx) {
        clearLogoUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(1280, logoHeightPx.coerceAtLeast(1))
                .crossfade(true)
                // Hero-class: stays 8888 (see newImageLoader).
                .allowRgb565(false)
                .build()
        }
    }
    val headerScrimBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color.Transparent,
                KBVoid.copy(alpha = 0.55f),
                KBVoid.copy(alpha = 0.96f)
            )
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(21f / 9f)
        ) {
            if (backdropRequest != null) {
                AsyncImage(
                    model = backdropRequest,
                    // Decorative: the title is spoken once by the logo/title line.
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(headerScrimBrush)
            )
            MobileBackButton(
                onBack = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (clearLogoRequest != null) {
                    AsyncImage(
                        model = clearLogoRequest,
                        contentDescription = displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .semantics { heading() }
                    )
                } else {
                    Text(
                        text = displayName,
                        color = KBTextHi,
                        fontFamily = InterFamily,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            episodeLabel?.let { label ->
                Text(
                    text = buildString {
                        append(label)
                        episodeTitle?.let { append(" · $it") }
                        runtimeMinutes?.let { append(" · ${formatRuntimeMinutes(context, it)}") }
                    },
                    color = KBAccentText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            notices.forEach { notice ->
                Text(
                    text = notice,
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(KBSurface, KBShapeSmall)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            Text(
                text = if (episodeLabel != null) {
                    sourceLabel
                } else {
                    listOfNotNull(
                        runtimeMinutes?.let { formatRuntimeMinutes(context, it) },
                        sourceLabel
                    ).joinToString(" · ")
                },
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

@Composable
private fun MobileAddonChip(label: String, selected: Boolean, onClick: () -> Unit) {
    MobileFilterChip(label = label, selected = selected, onClick = onClick)
}

/** SourcePicker Batch F4: phone filter / sort over the visible tab rows. */
@Composable
private fun MobileStreamFilterBar(
    state: SourcePickerFilterState,
    onStateChange: (SourcePickerFilterState) -> Unit,
    preferredLanguage: String,
    cachedOnlySetting: Boolean,
    shown: Int,
    total: Int
) {
    val context = LocalContext.current
    val localized = pickerLocalizedContext(context)
    val allLabel = localized.getString(R.string.app_all)
    val cachedLabel = localized.getString(R.string.settings_cached_sources_only)
    val resolutionLabel = localized.getString(R.string.player_info_label_resolution)
    val languageLabel = localized.getString(R.string.player_info_label_language)
    val sizeLabel = localized.getString(R.string.player_sub_size)
    val sortPrefix = localized.getString(R.string.settings_sort_label, "")
    val clearLabel = localized.getString(R.string.app_clear)
    val defaultSortLabel = localized.getString(R.string.streams_sort_default)
    val smallLabel = localized.getString(R.string.streams_size_small)
    val largeLabel = localized.getString(R.string.streams_size_large)
    val preferredLabel = pickerLanguageName(context, preferredLanguage)
    val sortValue = when (state.sort) {
        PickerSortFilter.RANKED -> defaultSortLabel
        PickerSortFilter.QUALITY -> resolutionLabel
        PickerSortFilter.SIZE -> sizeLabel
        PickerSortFilter.SEEDERS -> localized.getString(R.string.streams_sort_seeders)
        PickerSortFilter.NAME -> localized.getString(R.string.streams_sort_name)
    }
    val sizeValue = when (state.size) {
        PickerSizeFilter.ALL -> allLabel
        PickerSizeFilter.SMALL -> smallLabel
        PickerSizeFilter.LARGE -> largeLabel
    }
    val languageValue = when (state.language) {
        PickerLanguageFilter.ALL -> allLabel
        PickerLanguageFilter.PREFERRED -> preferredLabel
        PickerLanguageFilter.OTHER -> localized.getString(R.string.streams_language_other)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MobileFilterChip(
                label = "$resolutionLabel: ${
                    if (state.quality == PickerQualityFilter.ALL) allLabel
                    else localized.getString(state.quality.labelRes)
                }",
                selected = state.quality != PickerQualityFilter.ALL,
                onClick = {
                    val values = PickerQualityFilter.values()
                    val next = values[(state.quality.ordinal + 1) % values.size]
                    onStateChange(state.copy(quality = next))
                }
            )
            MobileFilterChip(
                label = languageLabel + ": " + languageValue,
                selected = state.language != PickerLanguageFilter.ALL,
                onClick = {
                    val values = PickerLanguageFilter.values()
                    val next = values[(state.language.ordinal + 1) % values.size]
                    onStateChange(state.copy(language = next))
                }
            )
            MobileFilterChip(
                label = cachedLabel,
                selected = state.cachedOnly,
                onClick = { onStateChange(state.copy(cachedOnly = !state.cachedOnly)) }
            )
            MobileFilterChip(
                label = sizeLabel + ": " + sizeValue,
                selected = state.size != PickerSizeFilter.ALL,
                onClick = {
                    val values = PickerSizeFilter.values()
                    val next = values[(state.size.ordinal + 1) % values.size]
                    onStateChange(state.copy(size = next))
                }
            )
            MobileFilterChip(
                label = sortPrefix + sortValue,
                selected = state.sort != PickerSortFilter.RANKED,
                onClick = {
                    val values = PickerSortFilter.values()
                    val next = values[(state.sort.ordinal + 1) % values.size]
                    onStateChange(state.copy(sort = next))
                }
            )
            MobileFilterChip(
                label = if (state.reverse) "\u2193" else "\u2191",
                selected = state.reverse,
                onClick = { onStateChange(state.copy(reverse = !state.reverse)) }
            )
            if (state.isActive) {
                MobileFilterChip(
                    label = clearLabel,
                    selected = false,
                    onClick = { onStateChange(SourcePickerFilterState()) }
                )
            }
        }
        val summary = state.summary(preferredLanguage, context)
        if (cachedOnlySetting || summary.isNotBlank() || shown != total) {
            Text(
                text = listOfNotNull(
                    cachedLabel.takeIf { cachedOnlySetting },
                    summary.takeIf { it.isNotBlank() },
                    if (shown != total) localized.getString(
                        R.string.streams_filter_shown_total,
                        pickerCount(context, shown),
                        pickerCount(context, total)
                    ) else null
                ).joinToString(" \u00b7 "),
                color = KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/**
 * One source. The same content as the TV card - badges above or below the file
 * name per preference, the release name, the declared-episode warning, and the
 * title/description block - on a touch plate instead of a focus surface.
 *
 * The card carries no download control of its own any more: [onLongClick] is the
 * hold that opens the row's download menu, and the row's text is left to say
 * what the source is. The card is the touch [KBCard], which already accepts the
 * hold, so a second card type was not needed.
 */
@Composable
private fun MobileStreamCard(
    stream: Stream,
    kids: Boolean,
    badgesAbove: Boolean,
    declaredLabel: String?,
    addonLabel: String? = null,
    autoplayPick: Boolean = false,
    lastPicked: Boolean = false,
    busy: Boolean = false,
    downloadState: String? = null,
    repaintTick: Int = 0,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    val context = LocalContext.current
    val localized = pickerLocalizedContext(context)
    val paint = remember(stream, kids, repaintTick) { KidsStreamSanitizer.sanitizeForPaint(stream, kids) }
    val hostFailed = remember(stream.url, repaintTick) {
        HostFailureMemory.recentlyFailedUrl(stream.url)
    }
    val cardBadges = remember(stream, kids, paint, autoplayPick, lastPicked, localized) {
        SourcePickerDerived.badgesFor(
            stream = stream,
            base = paint.badges,
            autoplayPick = autoplayPick,
            lastPicked = lastPicked,
            autoplayLabel = localized.getString(R.string.streams_autoplay_starts_here),
            lastPickedLabel = localized.getString(R.string.streams_last_picked),
            seedersLabel = { peers -> com.kennyb1201.kbstream.ui.streams.pickerSeedersLabel(context, peers) }
        )
    }
    val paintedAddon = remember(addonLabel, kids) {
        if (kids) {
            addonLabel?.let { KidsStreamSanitizer.safeLabel(it, true) }
        } else {
            addonLabel
        }
    }
    KBCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier
            .fillMaxWidth()
            .kbCustomActions(semanticsActions)
            .padding(horizontal = 16.dp, vertical = 5.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(KBSurfaceRaised.copy(alpha = 0.72f))
                .padding(horizontal = 16.dp, vertical = 13.dp)
        ) {
            if (badgesAbove) {
                StreamBadgeRow(
                    badges = cardBadges,
                    allowRemoteImages = !kids,
                    modifier = Modifier.padding(
                        bottom = if (cardBadges.isEmpty()) 0.dp else 6.dp
                    )
                )
            }

            paint.name?.takeIf { it.isNotBlank() }?.let { name ->
                Text(
                    text = bidiIsolate(name),
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // SourcePicker Batch F3: every row names its add-on, All included.
            paintedAddon?.takeIf { it.isNotBlank() }?.let { addon ->
                Text(
                    text = bidiIsolate(addon),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        top = if (paint.name.isNullOrBlank()) 0.dp else 5.dp
                    )
                )
            }

            declaredLabel?.let { label ->
                Text(
                    text = bidiIsolate(label),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        top = if (paint.name.isNullOrBlank()) 0.dp else 5.dp
                    )
                )
            }

            Text(
                text = bidiIsolate(KidsStreamSanitizer.displayText(stream, kids, context)),
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    top = if (paint.name.isNullOrBlank() && declaredLabel == null) 0.dp else 5.dp
                )
            )

            if (hostFailed) {
                Text(
                    text = stringResource(R.string.menu_action_unavailable_suffix),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }

            // SourcePicker Batch I4: busy paint for an in-flight mint, the row's
            // download state and a painted menu affordance.
            if (busy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 5.dp)
                ) {
                    com.kennyb1201.kbstream.ui.components.KBSpinner(
                        modifier = Modifier,
                        size = 12.dp
                    )
                    Text(
                        text = stringResource(R.string.stream_preparing_stream),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            downloadState?.takeIf { it.isNotBlank() }?.let { state ->
                Text(
                    text = state,
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }
            if (onLongClick != null) {
                Text(
                    text = "⋮",
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            com.kennyb1201.kbstream.data.player.AudioLanguageVerdictCache
                .warningFor(stream.url)?.let { warning ->
                    Text(
                        text = stringResource(R.string.app_audio_warning, warning),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 5.dp)
                    )
                }

            if (!badgesAbove) {
                StreamBadgeRow(
                    badges = cardBadges,
                    allowRemoteImages = !kids,
                    modifier = Modifier.padding(
                        top = if (cardBadges.isEmpty()) 0.dp else 6.dp
                    )
                )
            }
        }
    }
}

/**
 * The row a download menu was opened on, and everything its menu needs that the
 * card does not know: the gate it was drawn under, the target enqueue takes, and
 * the media key its record is filed under.
 */
private data class MobileStreamMenuRow(
    val stream: Stream,
    val gate: DownloadGate,
    val target: DownloadTarget,
    val mediaKey: String,
    val rowKey: String
)

@Composable
private fun MobileStreamsHeroState(title: String, message: String, loading: Boolean = false) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 28.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .kbDialogPlate()
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (loading) {
                com.kennyb1201.kbstream.ui.components.KBSpinner(
                    modifier = Modifier,
                    size = 18.dp
                )
            }
            Text(
                text = title,
                color = KBAccentText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = message,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
