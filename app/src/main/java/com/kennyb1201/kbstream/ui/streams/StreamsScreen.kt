package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import com.kennyb1201.kbstream.ui.components.showPillToast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.addon.KidsStreamSanitizer
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.network.ConnectionWarmer
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import com.kennyb1201.kbstream.data.debrid.TorBoxInstantRules
import com.kennyb1201.kbstream.data.debrid.TorBoxPreparer
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.player.HostFailureMemory
import com.kennyb1201.kbstream.data.player.PlayedLinkCache
import com.kennyb1201.kbstream.data.player.SourcePickMemory
import com.kennyb1201.kbstream.streamNavigationKey
import com.kennyb1201.kbstream.data.reporting.PickerKeyTrace
import com.kennyb1201.kbstream.data.reporting.StreamRankReport
import com.kennyb1201.kbstream.data.player.BingeGroupMemory
import com.kennyb1201.kbstream.domain.streamengine.AutoplayPick
import com.kennyb1201.kbstream.domain.streamengine.AutoplayWalk
import com.kennyb1201.kbstream.domain.streamengine.CachedInstantPromotion
import com.kennyb1201.kbstream.domain.streamengine.DebridAddons
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import com.kennyb1201.kbstream.ui.player.addonsFor
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.download.DownloadGate
import com.kennyb1201.kbstream.data.download.DownloadIdentity
import com.kennyb1201.kbstream.data.download.DownloadText
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.components.GlideRowRegistry
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBSpinner
import com.kennyb1201.kbstream.ui.components.LocalGlideActive
import com.kennyb1201.kbstream.ui.components.LocalGlideRowRegistry
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.UNKNOWN_SHOW_NAME
import com.kennyb1201.kbstream.ui.home.cachedHealedShowName
import com.kennyb1201.kbstream.ui.home.healShowName
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import com.kennyb1201.kbstream.ui.settings.rememberProfileRowKey
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.ui.mobile.StreamsScreenMobile
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.StreamBadgeRow
import com.kennyb1201.kbstream.ui.components.formatRuntimeMinutes
import com.kennyb1201.kbstream.ui.mobile.DownloadActionKind
import com.kennyb1201.kbstream.ui.mobile.downloadActionLabel
import com.kennyb1201.kbstream.ui.mobile.downloadFor
import com.kennyb1201.kbstream.ui.mobile.downloadPlan
import com.kennyb1201.kbstream.ui.mobile.downloadPress
import com.kennyb1201.kbstream.ui.mobile.downloadTargetFor
import com.kennyb1201.kbstream.ui.mobile.playDownloaded
import com.kennyb1201.kbstream.ui.mobile.rememberDownloadRecords
import com.kennyb1201.kbstream.ui.player.PlaybackContentKind
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBFocusNone
import com.kennyb1201.kbstream.ui.theme.KBFocusRingInset
import com.kennyb1201.kbstream.ui.home.failedAddonsMessage
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The "All" tab's index; every real tab is an index into the add-on groups. */
private const val ALL_ADDONS_TAB = -1

@Composable
fun StreamsScreen(
    title: String,
    displayName: String,
    /**
     * The target this picker is showing, both halves of it as the request spells
     * them. Carried so REFRESH re-asks for THIS title rather than replaying a
     * target remembered somewhere else (see StreamsViewModel.refresh).
     */
    contentType: String,
    streamId: String,
    season: Int?,
    episode: Int?,
    runtimeMinutes: Int? = null,
    backdropUrl: String?,
    /**
     * The TMDB id of the title being resolved, so this screen can draw the
     * still the viewer chose for it (see ImageOverrides) instead of the one the
     * route carried. Null for a target with no TMDB id - an add-on id, a
     * channel - which has no choices to look up and keeps [backdropUrl].
     */
    tmdbId: Int? = null,
    clearLogoUrl: String?,
    suppressAutoSelect: Boolean = false,
    /**
     * The binge identity this picker continues from: the group/add-on of the
     * stream that just finished, when it was opened by an advance (spec C19).
     * Null is "no context", and the list keeps the ranker's order.
     */
    bingeGroup: String? = null,
    bingeAddonName: String? = null,
    /**
     * The show this picker belongs to, for recalling the binge identity a COLD
     * start has no handoff for (see [BingeGroupMemory]). Null skips the recall.
     */
    parentId: String? = null,
    /** The season's episode count when known, for equivalence/section labels. */
    seasonCount: Int? = null,
    onStreamSelected: (
        selected: Stream,
        allSources: List<Stream>,
        sourceAddons: List<String?>,
        // The add-on tab the viewer had selected when they pressed this row
        // (null for All, or for a launch with no picker at all). It travels
        // ONLY on this manual-press path: the player keeps a manual "next
        // source" inside that tab while every automatic recovery stays merged.
        // The name, never a tab index - the groups can reorder (see
        // StreamsViewModel.addonGroups).
        selectedAddon: String?
    ) -> Unit,
    /** SourcePicker Batch I5: empty-state doors (Settings/add-ons/TorBox key). */
    onOpenSettings: () -> Unit = {},
    onOpenAddons: () -> Unit = {},
    onOpenTorBoxKey: () -> Unit = {},
    viewModel: StreamsViewModel = hiltViewModel()
) {
    // SourcePicker Batch I3: leaving the picker stops every load leg that
    // spends network or TorBox quota.
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelActiveLoad() }
    }
    // B3: the picker header heals a placeholder/raw-id displayName by its
    // parentId through history/TMDB, so the placeholder is only a last resort
    // and never printed when the show can be named.
    val pickerContext = LocalContext.current
    var healedDisplayName by remember(parentId, displayName) {
        mutableStateOf(
            cachedHealedShowName(
                context = pickerContext,
                parentId = parentId,
                preferred = displayName,
                hasArtwork = true
            )
        )
    }
    LaunchedEffect(parentId, displayName) {
        val healed = healShowName(
            context = pickerContext,
            parentId = parentId,
            preferred = displayName,
            hasArtwork = true
        )
        if (healed != UNKNOWN_SHOW_NAME || healedDisplayName == UNKNOWN_SHOW_NAME) {
            healedDisplayName = healed
        }
    }
    // Phase 2's screen rule: one branch at the entry, the phone layout in a
    // separate tv-free file, the same ViewModel and the same auto-play rules
    // behind both. The D-pad picker below is untouched by the port.
    if (!FormFactor.isTv) {
        StreamsScreenMobile(
            title = title,
            displayName = healedDisplayName,
            // B3: healed value replaces the raw route displayName = displayName.
            contentType = contentType,
            streamId = streamId,
            season = season,
            episode = episode,
            runtimeMinutes = runtimeMinutes,
            backdropUrl = backdropUrl,
            tmdbId = tmdbId,
            clearLogoUrl = clearLogoUrl,
            suppressAutoSelect = suppressAutoSelect,
            bingeGroup = bingeGroup,
            bingeAddonName = bingeAddonName,
            parentId = parentId,
            seasonCount = seasonCount,
            onStreamSelected = onStreamSelected,
            onOpenSettings = onOpenSettings,
            onOpenAddons = onOpenAddons,
            onOpenTorBoxKey = onOpenTorBoxKey,
            viewModel = viewModel
        )
        return
    }

    val streams by viewModel.streams.collectAsStateWithLifecycle()
    // The add-on behind each source, in the same order as [streams]: it goes to
    // the player so an add-on whose links are dead for that session can be
    // skipped when the viewer asks for the next source (see SourceAddonSession).
    val sourceAddons by viewModel.sourceAddons.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val loadedKey by viewModel.loadedKey.collectAsStateWithLifecycle()
    val addonGroups by viewModel.addonGroups.collectAsStateWithLifecycle()
    // The add-ons that failed for these sources (see the notice above the rows).
    val addonFailures by viewModel.addonFailures.collectAsStateWithLifecycle()
    val retryingAddons by viewModel.retryingAddons.collectAsStateWithLifecycle()
    val droppedByTypeGuard by viewModel.droppedByTypeGuard.collectAsStateWithLifecycle()
    val droppedByRanker by viewModel.droppedByRanker.collectAsStateWithLifecycle()
    val sourceOverflow by viewModel.sourceOverflow.collectAsStateWithLifecycle()
    val schemeResetOffer by viewModel.schemeResetOffer.collectAsStateWithLifecycle()
    // What the Cached-only filter is hiding right now: the empty state has to be
    // able to say "your setting hid these" rather than "this title has none".
    val cachedOnly by viewModel.cachedOnly.collectAsStateWithLifecycle()
    // The one discreet row that says a TorBox cloud file exists for this
    // episode while the feature is switched off (spec F4c).
    val cloudOffer by viewModel.cloudOffer.collectAsStateWithLifecycle()
    // SourcePicker Batch I2: derived presentation (context, notices, keys) is
    // published once per publish off Main by the ViewModel.
    val presentation by viewModel.presentation.collectAsStateWithLifecycle()
    val presentationReady = presentation.rowCount == streams.size
    // SourcePicker Batch B: kids paint goes through the one sanitizer; a
    // profile switch mid-picker repaints the rows immediately.
    val activeProfile by com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
        .collectAsStateWithLifecycle()
    val kidsProfile = activeProfile?.kidsMaxAge != null
    val pickerProfileId = activeProfile?.id
    val addonTabFallback = stringResource(R.string.player_current_source)

    // Warm the sockets Play is about to need, while the list is on screen
    // (spec 2026-12-08, F2). Handshake only - DNS + TCP + TLS, then stop, no
    // request and nothing that spends quota (see [ConnectionWarmer]) - and
    // cancelled by this effect the moment the list leaves composition, so a
    // warm can never outlive the screen it belongs to. The hosts are the ones
    // the rows name, i.e. the CDN/debrid endpoints a Play press opens.
    LaunchedEffect(streams) {
        val urls = streams.mapNotNull { it.url }
        if (urls.isNotEmpty()) ConnectionWarmer.warmFor(emptyList(), urls)
    }
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    // SourcePicker Batch F6: the last-picked mark reads the same memory the
    // manual press writes; refresh it locally so paint follows the press.
    var lastPickedIdentity by remember(loadedKey, parentId, season, episode) {
        mutableStateOf(SourcePickMemory.lastPickedIdentity(context, parentId, season, episode))
    }
    val matchContext = presentation.matchContext
    val torBoxRequest = remember(season, episode, runtimeMinutes, parentId, tmdbId, streamId) {
        TorBoxResolve.TorBoxRequest(
            season = season,
            episode = episode,
            runtimeMinutes = runtimeMinutes,
            parentId = parentId ?: EpisodeMatch.seriesRootFrom(streamId),
            tmdbId = tmdbId
        )
    }
    // A synced preference: re-seed it when a payload pulled from another box
    // lands, not only when this screen first composes.
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    // One prefs read for the whole list: this used to be read inside every
    // row, on every recomposition of the picker.
    val badgesAbove = remember(context, syncedRevision) {
        AppPreferences.getBadgesAboveFile(context)
    }

    /*
     * A DRM stream cannot play on the MPV engine (NativePlayerActivity's own
     * handoff excludes DRM for the same reason), so picking one has to drop the
     * anime verdict published for this request - otherwise the anime rule would
     * send a protected source to an engine that cannot open it.
     *
     * A row with no URL of its own is a torrent hash, and this app has no
     * torrent engine: it used to do nothing at all when pressed, which is the
     * worst possible answer for the one row carrying a Cached chip. When the
     * viewer's TorBox account already holds that torrent, ask it for the CDN
     * link and play that (see TorBoxResolve); every failure - no key, not
     * cached, a dead request - falls back to exactly that old behaviour, with a
     * message so the press is not silent.
     */
    val resolveScope = rememberCoroutineScope()
    val downloads = rememberDownloadRecords()
    val tvParentId = parentId?.takeIf { it.isNotBlank() } ?: streamId
    val tvParentType = if (contentType == "series") "series" else "movie"
    // SourcePicker Batch I4: the player's own live truth, never hardcoded.
    val tvIsLiveChannel = PlaybackContentKind.isLive(contentType)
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
    var menuRecord by remember(loadedKey, pickerProfileId) {
        mutableStateOf<SourceRowMenuRecord?>(null)
    }
    var menuActionTick by remember(loadedKey, pickerProfileId) { mutableStateOf(0) }

    /**
     * Writes down the row the viewer pressed, and drops the played-link replay
     * entry for this episode (spec 2026-11-15).
     *
     * The forget is as important as the write: [PlayedLinkCache] replays the
     * link that last STARTED for three hours without resolving at all, so a
     * stale entry would put the old source back in front of the viewer and the
     * memory would never be consulted. Once the viewer has chosen by hand, the
     * cache's answer is known to be wrong - so it goes, and the next Play
     * resolves fresh and honours the pick.
     */
    fun rememberManualPick(selected: Stream) {
        SourcePickMemory.remember(context, parentId, season, episode, selected)
        lastPickedIdentity = SourcePickMemory.identityOf(selected)
        PlayedLinkCache.forget(context, streamNavigationKey(contentType, streamId))
    }

    /**
     * The one hand-off for an explicit row press.
     *
     * It is also the one place a manual pick is WRITTEN DOWN (spec 2026-11-15):
     * this is the viewer choosing a source by hand, and it used to be lost the
     * moment the player closed. Only this path writes - auto-play's own pick and
     * the error walk are not quality choices.
     */
    fun startSelected(
        selected: Stream,
        allSources: List<Stream>,
        addons: List<String?>,
        selectedAddon: String?,
        confirmedWrongEpisode: Boolean = false
    ) {
        // A picker press is a Play press for the report's purposes, and it is
        // stamped HERE, before the TorBox mint below: the mint is part of the
        // wait the viewer is watching (spec 2026-11-15, Play-to-first-frame F1).
        com.kennyb1201.kbstream.data.player.PlaybackSessionTrace.markPressed()
        if (selected.drm?.licenseUrl != null) {
            PlayerEngine.clearLaunchAnime()
        }
        // A cloud row needs the same preparation a hash row does (its link is
        // minted from the account on the press) - see TorBoxResolve.
        if (!TorBoxResolve.needsPreparation(selected)) {
            if (confirmedWrongEpisode) {
                PlayedLinkCache.forget(context, streamNavigationKey(contentType, streamId))
            } else {
                rememberManualPick(selected)
            }
            // SourcePicker Batch D6: never hand an un-pressed cloud reference to
            // the player as a source, even on a normal row press.
            val handedSources = TorBoxCloudPicker.forPlayer(allSources)
            onStreamSelected(selected, handedSources, addonsFor(handedSources), selectedAddon)
            return
        }
        val pressedKey = SourceRowMenuRules.rowKeyOf(selected)
        mintingRowKey = pressedKey
        resolveScope.launch {
            try {
                // Press deadline: one manual press is bounded, so a chain of
                // individually-bounded TorBox calls can never hold "Preparing…"
                // for minutes. A timeout is named, toasted and demotes the row.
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
                // The row the viewer PRESSED, not the link it resolved to: the next
                // resolve returns the row, and that is what the match looks for.
                if (confirmedWrongEpisode) {
                    PlayedLinkCache.forget(context, streamNavigationKey(contentType, streamId))
                } else {
                    rememberManualPick(selected)
                }
                val handedSources = TorBoxCloudPicker.forPlayer(
                    allSources.map { if (it === selected) resolved else it }
                )
                onStreamSelected(
                    resolved,
                    // Unpressed cloud rows keep their reference out of the player's
                    // hand-off: its own "next source" walk would treat that address
                    // as a link (see TorBoxCloudPicker.forPlayer).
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
        // SourcePicker Batch I3: a second OK while the mint is in flight is the
        // same press, never a second resolve or a second onStreamSelected.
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

    /*
     * Auto-play's candidate rules, as a function of what is LEFT.
     *
     * The walk removes a hash row that would not prepare and asks again, so the
     * episode rules, the season-pack test and the viewer's ceiling have to be
     * re-applied to the remainder - a pick made once against the whole list
     * cannot answer "what is next" (see AutoplayWalk).
     */
    /*
     * The binge identity this picker continues from (spec C19): handed over by
     * an advance, or recalled for this show on a cold start - the same resolution
     * the background resolve does, through the same constructor, so a binge
     * cannot be continued on one path and abandoned on the other.
     */
    val bingeIdentity = remember(loadedKey, bingeGroup, bingeAddonName, parentId) {
        AutoplayPick.binge(
            memory = parentId?.let { BingeGroupMemory.recall(context, it) },
            handedGroup = bingeGroup,
            handedAddon = bingeAddonName
        )
    }

    // The add-on behind each row, by identity: the parallel array can be shorter
    // than the list, and a row served by two add-ons must read as the one this
    // surface shows. SourcePicker Batch I2: keyed identity map, never an O(N²)
    // indexOfFirst scan per row/publish.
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

    fun autoplayPickFrom(remaining: List<Stream>): Stream? =
        AutoplayPick.pick(
            context = context,
            remaining = remaining,
            season = season,
            episode = episode,
            runtimeMinutes = runtimeMinutes,
            binge = bingeIdentity,
            addonOf = { stream -> addonOfStream(stream) },
            // The set this install's ranker was built with (see
            // DebridAddons.forDevice): the learned bitrate gate must never
            // reach a debrid row.
            debridAddons = DebridAddons.forDevice(context),
            // The show, so an episode the viewer picked a source for by hand
            // starts on that source again (spec 2026-11-15).
            parentId = parentId,
            tmdbId = tmdbId,
            seasonCount = seasonCount,
            episodeContext = matchContext
        )

    /*
     * Auto-play's start: a url-bearing pick starts at once, a hash row goes
     * through TorBox, and a failure walks to the next candidate - bounded, so a
     * P2P-first list cannot hold the picker hostage (see AutoplayWalk). This is
     * the AUTO route only; a press on a card keeps selectSource's one attempt
     * and its message.
     */
    fun autoplayStart(sources: List<Stream>) {
        resolveScope.launch {
            // m19: one batched cached check for the whole walk before it starts,
            // so the per-row calls the walk makes are memo hits instead of serial
            // round-trips inside its budget. A no-op for a list with fewer than
            // two hash rows, and best-effort either way.
            TorBoxResolve.prefetchCached(context, sources)
            // Spec F5: the batch above just answered which hashes this account
            // holds, so a cached hash row starts ahead of an equal neighbour in
            // its own tier. Within-tier only, and only for this walk - the list
            // on screen keeps its order, so focus does not move.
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
                // Spec round 2, F2 / Kenny ruling 2027-01-01: two cached hash
                // rows in the same tier resolve together; cached-only create
                // is allowed on either leg.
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
                    // The same four facts the background resolve records (spec
                    // I19): the ceiling, whether every add-on answered, and which
                    // ones did not.
                    " · cap=${
                        AppPreferences.getEffectiveAutoPlayQuality(context).takeIf { it > 0 }
                            ?.let { "${it}p" } ?: "none"
                    }" +
                    (if (addonFailures.isEmpty()) ""
                    else " · failed=${addonFailures.joinToString(",")}")
            )
            // Auto-play carries no tab: it is not a tab selection at all, so the
            // player's manual advance must stay merged if the viewer reaches
            // for it.
            start?.let { onStreamSelected(it.stream, it.sources, addonsFor(it.sources), null) }
        }
    }

    // A picker opened by "Play Manually" (or by the detail screen's episode
    // long-press) is the ONE place Auto-select must not fire: the viewer asked
    // to choose a source, and auto-selecting the top result instead just
    // flashed the picker and jumped into the player. MainActivity marks the
    // targets it resolves in the background and the Continue Watching route; this
    // covers the routes that only open the picker. [loadedKey] is the same
    // "contentType:streamId" key the request carried.
    val manualPick = ManualSourceSelection.isPendingPickFor(loadedKey)

    // A manual REFRESH must not relaunch the player. Re-asking for sources runs
    // the same isLoading/streams transition the auto-select effect below fires
    // on, so without this a viewer pressing REFRESH on a picker with auto-play
    // on would be thrown straight into the top source - the opposite of what
    // they asked for. One press therefore suppresses auto-select for the rest
    // of this picker's life, exactly as backing out of the player does.
    var refreshed by remember(loadedKey) { mutableStateOf(false) }
    val autoSelectSuppressed = suppressAutoSelect || refreshed

    // Auto-play: when streams finish loading and autoplay is on, auto-select the
    // top result. Fire only once per target: after the user backs out of the
    // player, MainActivity marks this target as already-played and passes
    // suppressAutoSelect=true so the player isn't relaunched in a loop.
    // One autoplay attempt per target: deciding to start now involves network
    // calls (the hash walk), so a stream update landing mid-walk - the cached-badge
    // pass folding chips in - must not start a second one.
    var autoplayHandled by remember(loadedKey) { mutableStateOf(false) }
    LaunchedEffect(isLoading, streams, manualPick, presentationReady) {
        if (!isLoading && streams.isNotEmpty() && !autoSelectSuppressed && !manualPick && AppPreferences.getAutoSelectStream(context)) {
            if (!presentationReady) return@LaunchedEffect
            if (autoplayHandled) return@LaunchedEffect
            autoplayHandled = true
            // Skip dead placeholder streams (blank URLs, and hashes nothing can
            // prepare) at the top of the list — picking one would silently do
            // nothing and look like auto-select is broken — and skip a source
            // that declares another episode of this season, which is the same
            // mistake in a form the viewer cannot see: the file is a different
            // episode, and starting it by itself is the "playing the wrong
            // episodes" report. Every source in that state means no auto-select
            // at all, with the cards below naming what each file says it is.
            // Then the viewer's own quality ceiling (see AutoPlayQuality):
            // the episode rules above decide *which* episode, this decides how
            // tall a copy auto-play may start without a press. The picker still
            // shows every source; only the automatic head is capped.
            //
            // The pick is then WALKED (see autoplayStart): a hash row that cannot
            // be prepared moves the pick to the next candidate instead of ending
            // autoplay.
            val top = autoplayPickFrom(streams)
            // What auto-play did, recorded rather than inferred: the rank block
            // names the HEAD of the list, and the head is not always what a pick
            // takes - it skips every source that declares another episode and
            // every one that is a whole season, and it decides nothing at all
            // when the viewer presses a card instead. The walk records the final
            // answer itself.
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

    // DetailScreen passes episode titles in the form:
    // "Show Name S1 E2 • Episode Name". Extract everything after the
    // season/episode marker so the guide can show the real episode name.
    //
    // Remembered: constructing a Regex compiles the pattern, and this screen
    // recomposes on every streams-load state change and focus move. Keyed on
    // the values the pattern is built from, so an unchanged title/season/
    // episode reuses the compiled regex instead of recompiling it.
    val episodeTitle = remember(title, season, episode) {
        if (season != null && episode != null) {
            val paddedSeason = season.toString().padStart(2, '0')
            val paddedEpisode = episode.toString().padStart(2, '0')
            val episodeMarker = Regex("S\\s*(?:${season}|$paddedSeason)\\s*E\\s*(?:${episode}|$paddedEpisode)\\b", RegexOption.IGNORE_CASE)
            episodeMarker.find(title)?.let { match ->
                // Trim first, then strip a single leading separator: titles
                // arrive as "Show S4 E4 • Episode Name", so the remainder
                // after the marker starts with a space before the bullet.
                // Stripping before trimming never matches (the string leads
                // with whitespace) and the bullet then leaks into the name,
                // rendering a doubled separator ("S04 · E04 · • Karambits").
                title.substring(match.range.last + 1)
                    .trim()
                    .removePrefix("•")
                    .removePrefix("-")
                    .removePrefix("·")
                    .trim()
                    .takeIf { it.isNotBlank() }
            }
        } else {
            null
        }
    }

    val episodeLabel = if (season != null && episode != null) {
        "S%02d · E%02d".format(season, episode)
    } else {
        null
    }

    // Per-add-on tabs. Shown only when more than one stream add-on actually
    // answered: with a single add-on the merged list IS that add-on's list, and
    // a lone "All" tab would be a control that does nothing. -1 is All.
    //
    // Remembered by add-on NAME, not by index. REFRESH keeps loadedKey, so an
    // index survived a reload while addonGroups could reorder or shrink (a
    // failing add-on drops out, and the groups are settings-ordered), and the
    // same index then pointed at a DIFFERENT add-on's streams - or fell out of
    // range, where the list silently showed All while the stale chip still read
    // selected. Resolved against the groups on every composition instead, so a
    // name that is gone falls back to All. The phone picker carries this same
    // rule; the TV one had never got it.
    var selectedAddonName by remember(loadedKey) { mutableStateOf<String?>(null) }
    // SourcePicker Batch G2: Back from the player restores the picker place the
    // viewer left (tab, scroll, focused row). Written on a manual row press and
    // consumed once on re-entry, keyed by profile so a switch cannot leak place.
    val pickerReturnTarget = remember(pickerProfileId, contentType, streamId, season, episode) {
        SourcePickerReturnMemory.key(pickerProfileId, contentType, streamId, season, episode)
    }
    var pendingReturn by remember(loadedKey, pickerProfileId) {
        mutableStateOf(SourcePickerReturnMemory.consume(pickerReturnTarget))
    }
    val selectedAddonTab = selectedAddonName
        ?.let { name -> addonGroups.indexOfFirst { it.addonName == name } }
        ?: ALL_ADDONS_TAB
    // SourcePicker Batch F2: a tab name that no longer names an on-screen
    // add-on falls back to All and clears the launch scope with it.
    LaunchedEffect(addonGroups, selectedAddonName) {
        if (selectedAddonName != null && addonGroups.none { it.addonName == selectedAddonName }) {
            selectedAddonName = null
        }
    }
    // The remembered tab is applied once its group is present; if the add-on is
    // gone the restore falls back to All honestly.
    LaunchedEffect(addonGroups, pendingReturn) {
        val restore = pendingReturn ?: return@LaunchedEffect
        val wanted = restore.selectedAddonName ?: return@LaunchedEffect
        if (addonGroups.any { it.addonName == wanted } && selectedAddonName != wanted) {
            selectedAddonName = wanted
        }
    }
    var filterState by remember(loadedKey) { mutableStateOf(SourcePickerFilterState()) }
    val preferredLanguage = remember(context, syncedRevision) {
        com.kennyb1201.kbstream.data.settings.AppLanguage.preferredContentLanguage(context)
    }
    val cachedOnlySetting = remember(context, syncedRevision) {
        AppPreferences.getTorboxCachedOnly(context)
    }
    val tabStreams =
        if (addonGroups.size > 1 && selectedAddonTab in addonGroups.indices) {
            addonGroups[selectedAddonTab].streams
        } else {
            streams
        }
    val visibleStreams = remember(tabStreams, filterState, preferredLanguage) {
        SourcePickerFilters.apply(tabStreams, filterState, preferredLanguage) { row ->
            SourcePickerDerived.addonLabel(row, null)
        }
    }
    // Background preparer: when the picker opens, pre-resolve the top cached
    // candidate(s) under a bounded budget and a 6/min, 30/hr rate limit. The
    // create leg is cached-only (`add_only_if_cached=true`), so an uncached
    // row is never added.
    LaunchedEffect(loadedKey, visibleStreams) {
        if (visibleStreams.isNotEmpty()) {
            TorBoxPreparer.prepareTop(context, visibleStreams, torBoxRequest)
        }
    }
    // SourcePicker Batch F6: the row autoplay would start now, marked apart
    // from the list head when remembered/ceiling rules move it.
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

    // What an empty picker says, in the order of what the viewer can act on.
    // A hidden row and a wrong saved numbering are both facts this screen knows
    // and the viewer does not; the generic provider hint is only the answer when
    // neither applies.
    val localizedContext = pickerLocalizedContext(context)
    val emptyStateMessage = when {
        schemeResetOffer != null ->
            localizedContext.getString(R.string.streams_empty_mismatch_numbering)

        droppedByTypeGuard > 0 ->
            localizedContext.resources.getQuantityString(
                R.plurals.streams_hidden_type_guard,
                droppedByTypeGuard,
                pickerCount(context, droppedByTypeGuard)
            )

        // The filter's own answer, and an actionable one: every hash row here is
        // uncached, so the picker is empty BY the setting (spec F4) - not
        // because the providers had nothing.
        cachedOnly.hidden > 0 ->
            localizedContext.resources.getQuantityString(
                R.plurals.streams_cached_only_hidden,
                cachedOnly.hidden,
                pickerCount(context, cachedOnly.hidden)
            )

        // The switch is on with nothing to check with: said out loud, or it
        // reads as broken rather than unconfigured.
        cachedOnly.keyMissing ->
            localizedContext.getString(R.string.streams_empty_cached_key_missing)

        else -> localizedContext.getString(R.string.streams_empty_provider_hint)
    }

    // The count follows the list on screen. It read the merged list, so on a
    // tab the header counted the merged list over the twelve rows that tab
    // actually shows - a count of a different list, read as a miscount.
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

    // One lazy-list key per source, built by the shared TV+phone helper. The
    // published presentation pairs only on snapshot identity + generation, and
    // every key is unique by construction whatever the stale/fallback state.
    val keyBuild = remember(visibleStreams, streams, presentation) {
        StreamItemKeys.visible(visibleStreams, streams, presentation)
    }
    LaunchedEffect(keyBuild.diagnostics) {
        PickerKeyTrace.note(keyBuild.diagnostics)
    }
    val streamKeys = keyBuild.keys

    // The list's own scroll position, owned here so a provider switch can put
    // the new list back at its first source. The chips are a filter over ONE
    // list, so a viewer who was part way down the old provider's sources would
    // otherwise land in the middle of the new provider's list, with the sources
    // that provider ranks best scrolled off the top - the part of the switch
    // they were actually looking for. Keyed on the tab AND the request: a
    // reload is a new list too.
    val streamListState = rememberLazyListState()
    LaunchedEffect(selectedAddonTab, loadedKey) {
        streamListState.scrollToItem(0)
    }
    // SourcePicker Batch G2: pending restore is applied after the pinned reset
    // above once rows exist, and only once. A remembered row key hands focus to
    // the exact row; a stale key falls back to the nearest surviving row.
    var restoreFocusKey by remember(loadedKey, pickerProfileId) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedAddonTab, loadedKey, pendingReturn, visibleStreams.isNotEmpty()) {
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
        val targetIndex = restore.scrollIndex.coerceIn(0, visibleStreams.lastIndex)
        streamListState.scrollToItem(targetIndex, restore.scrollOffset.coerceAtLeast(0))
        restoreFocusKey = restore.focusedRowKey?.takeIf { it in streamKeys }
            ?: streamKeys.getOrNull(targetIndex)
        pendingReturn = null
    }

    // Explicit entry focus. Nothing named the first stop before: the framework
    // put focus wherever it liked on the first D-pad press, which in practice
    // was the REFRESH chip - reachable, but by accident, and it is the one
    // control here that is not why the screen exists. The first SOURCE is, so
    // that is what the picker opens on; REFRESH is the landing only when the
    // list settles with nothing to play, which is exactly when the viewer
    // reaches for it. Claimed once (see the latch), so a tab switch or a
    // refresh that replaces the list leaves the viewer where they are.
    val firstStreamFocusRequester = remember { FocusRequester() }
    val refreshFocusRequester = remember { FocusRequester() }
    val cloudOfferFocusRequester = remember { FocusRequester() }
    val emptyDoorFocusRequester = remember { FocusRequester() }
    // SourcePicker Batch G1/G2/G3: every row can be named for return, neighbour
    // landing and page jumps; firstStreamFocusRequester remains row 0's name.
    val rowFocusRequesters = remember(loadedKey, pickerProfileId) {
        mutableMapOf<String, FocusRequester>()
    }
    fun rowRequesterFor(key: String, index: Int): FocusRequester =
        if (index == 0) firstStreamFocusRequester
        else rowFocusRequesters.getOrPut(key) { FocusRequester() }
    var focusedRowKey by remember(loadedKey, pickerProfileId) { mutableStateOf<String?>(null) }
    // The last row that held focus even after the hand moves to a filter chip,
    // so a filter that removes it can still land focus on its neighbour.
    var lastFocusedRowKey by remember(loadedKey, pickerProfileId) { mutableStateOf<String?>(null) }
    var filterFocusAnchor by remember(loadedKey, pickerProfileId) { mutableStateOf<String?>(null) }
    var priorVisibleKeys by remember(loadedKey, pickerProfileId) {
        mutableStateOf<List<String>>(emptyList())
    }
    val glideRows = remember { GlideRowRegistry() }
    val profileRowKey = rememberProfileRowKey()
    val glideEnabled = remember(context, profileRowKey) {
        AppPreferences.getHoldToGlide(context)
    }
    val glideActive = remember { mutableStateOf(false) }
    val handFocusBack = rememberFocusHandBack()
    LaunchedEffect(glideActive.value) {
        UiFrameTrace.noteGlideActive(glideActive.value, label = "streams-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "streams-glide") }
    }

    // The way back up (spec 2026-11-12): the ACTIVE tab's chip, whichever that
    // is. UP from the first source used to be left to Compose's spatial search,
    // which landed on the last chip on the RIGHT - and the chips adopt on focus,
    // so "go back to All" re-filtered the list to that add-on instead. One
    // requester, attached to the selected chip only (see AddonTabs), so it
    // follows the selection: move to another tab and the way back follows you.
    val activeTabFocusRequester = remember { FocusRequester() }
    var entryFocusPlaced by remember { mutableStateOf(false) }

    // Set the moment focus lands anywhere inside this screen. The entry latch
    // above guards repeat GRABS, but not a viewer who moved focus themselves
    // while the first load was still in flight: the effect had early-returned on
    // `isLoading`, DOWN parked them on REFRESH, and when the sources landed the
    // grab yanked focus to the first card. The grab is now skipped once the
    // viewer has placed focus at all (see the root onFocusChanged below).
    var userPlacedFocus by remember { mutableStateOf(false) }

    LaunchedEffect(isLoading, visibleStreams.size, pendingReturn) {
        if (entryFocusPlaced) return@LaunchedEffect
        // The viewer has already taken the D-pad somewhere (REFRESH during a
        // slow load): their place wins over the entry grab.
        if (userPlacedFocus) return@LaunchedEffect
        // Held while the first load is in flight: the list has no rows yet, and
        // a request against a card that does not exist is a silent miss.
        if (isLoading && visibleStreams.isEmpty()) return@LaunchedEffect
        // A remembered place (G2) or a filter hand-off (G3) owns the landing.
        if (pendingReturn != null || restoreFocusKey != null) return@LaunchedEffect
        val target = when {
            cloudOffer -> cloudOfferFocusRequester
            visibleStreams.isNotEmpty() -> firstStreamFocusRequester
            !isLoading -> emptyDoorFocusRequester
            else -> refreshFocusRequester
        }
        // The request's RETURN VALUE is the test - an unattached requester
        // answers false rather than throwing, so runCatching's isSuccess would
        // read a stranded focus as a landing (see KBStatusMessage) - and it is
        // retried across frames until it actually lands.
        var landed = false
        var attempts = 0
        while (!landed && attempts < 8) {
            awaitFrame()
            landed = runCatching { target.requestFocus() }.getOrDefault(false)
            attempts++
        }
        entryFocusPlaced = landed
    }

    // SourcePicker Batch G2/G3: land the restored or neighbour row once its
    // requester exists, using the same verified retry as the browse hand-back.
    LaunchedEffect(restoreFocusKey, streamKeys, visibleStreams.isNotEmpty()) {
        val key = restoreFocusKey ?: return@LaunchedEffect
        if (visibleStreams.isEmpty()) return@LaunchedEffect
        awaitFrame()
        val index = streamKeys.indexOf(key)
        val requester = when {
            index == 0 -> firstStreamFocusRequester
            index > 0 -> rowFocusRequesters.getOrPut(key) { FocusRequester() }
            else -> null
        }
        if (requester == null) {
            restoreFocusKey = null
            return@LaunchedEffect
        }
        val landed = landFocusOn(requester)
        if (landed) {
            entryFocusPlaced = true
            focusedRowKey = key
            lastFocusedRowKey = key
        }
        restoreFocusKey = null
    }

    // A filter press records the focused row before the list narrows. If the
    // filter removes it, focus lands on the next surviving row at its old
    // position (else the previous one), never stranded on a disposed node.
    LaunchedEffect(streamKeys, filterFocusAnchor) {
        val anchor = filterFocusAnchor
        if (anchor != null) {
            if (anchor in streamKeys) {
                filterFocusAnchor = null
            } else if (streamKeys.isNotEmpty()) {
                SourcePickerFocusRules.neighbourKey(priorVisibleKeys, anchor, streamKeys)
                    ?.let { neighbour -> restoreFocusKey = neighbour }
                filterFocusAnchor = null
            }
        }
        if (lastFocusedRowKey != null && lastFocusedRowKey !in streamKeys) {
            lastFocusedRowKey = null
        }
        priorVisibleKeys = streamKeys
    }

    // UP from the first source, answered on the requester rather than by
    // guessing: the cloud offer if it is painted above the rows, the active tab
    // if it has one attached, and REFRESH otherwise - a single-add-on picker has
    // no tab chips at all, and `requestFocus` answers false for an unattached
    // requester (see the entry focus), so each fallback costs nothing when absent.
    val backToChrome: () -> Boolean = {
        runCatching { activeTabFocusRequester.requestFocus() }.getOrDefault(false) ||
            runCatching { refreshFocusRequester.requestFocus() }.getOrDefault(false)
    }
    val backToActiveTab: () -> Boolean = {
        (cloudOffer && runCatching { cloudOfferFocusRequester.requestFocus() }.getOrDefault(false)) ||
            backToChrome()
    }

    // ── LEFT/RIGHT on a link switches the tab (spec 2026-11-12) ──────────
    // The tab row is a sibling ABOVE the list, and the hand is in the list:
    // LEFT/RIGHT on a source was a dead key. It now walks the ring the row
    // draws - All, then each add-on in row order, wrapping at both ends - by
    // setting the selection exactly the way a chip press does: the add-on's
    // NAME, or null for All, never an index (the groups can reorder or shrink
    // under a reload - see selectedAddonName). The list then swaps to that
    // tab's sources. REFRESH is a control, not a tab, so it is never a stop on
    // this ring; with one add-on answering there is no ring at all and the keys
    // stay dead, which is what cycleAddonTab answers.
    //
    // Answers whether the key was acted on: the handler below consumes the
    // press only when it was, so a single-add-on picker keeps its own keys.
    val cycleScope = rememberCoroutineScope()
    val layoutRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val cycleTab: (Int) -> Boolean = cycle@{ direction ->
        val next = cycleAddonTab(selectedAddonTab, direction, addonGroups.size)
        if (next == selectedAddonTab) return@cycle false
        selectedAddonName =
            if (next == ALL_ADDONS_TAB) null
            else addonGroups.getOrNull(next)?.addonName ?: return@cycle false
        // The row under the hand left the composition with the list it belonged
        // to, so the new tab's first source is claimed explicitly. Same
        // retry-until-it-lands shape as the entry focus above: the request's
        // RETURN VALUE is the test (an unattached requester answers false, not
        // an exception), because the new row is one or two frames from existing.
        cycleScope.launch {
            var landed = false
            var attempts = 0
            while (!landed && attempts < 8) {
                awaitFrame()
                landed = runCatching {
                    firstStreamFocusRequester.requestFocus()
                }.getOrDefault(false)
                attempts++
            }
        }
        true
    }

    // SourcePicker Batch I2: these two notices are recomputed once per publish
    // off Main by StreamsViewModel.schedulePresentation (EpisodeMatch.
    // onlyOtherEpisodes(streams, ...) / AutoPlayQuality.ceilingNotice(streams, ...)),
    // never over every stream on Main during composition.
    val mismatchNotice = presentation.mismatchNotice
    val ceilingNotice = presentation.ceilingNotice

    // The still the viewer chose for THIS screen, when they chose one: the
    // backdrop the route carried is TMDB's own primary still, and a viewer who
    // picked a different one on the title's Media row asked for it here too
    // (see ImageOverrideArt). Read once per composition - the choices are a
    // mirror, not a query - so a pick is honored without re-resolving anything.
    val overridePaths = rememberImageOverridePaths()
    val backdrop = imageOverrideBackdropUrl(
        paths = overridePaths,
        tmdbId = tmdbId,
        screen = ImageOverrides.SCREEN_STREAMS,
        fallbackUrl = backdropUrl
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            // Root-level read of whether anything in this screen holds focus,
            // so the entry grab can tell an untouched screen (no focus yet) from
            // one the viewer has already navigated (see userPlacedFocus).
            .onFocusChanged { userPlacedFocus = it.hasFocus }
    ) {
        // Remembered, and sized like the Actor hero: this was rebuilt on every
        // recomposition and decoded at the full view size (1920x1080), for a
        // backdrop that sits behind a scrim and a list. 1280x720 is the same
        // decode ceiling the Actor screen already uses for its full-screen art.
        val backdropRequest = remember(backdrop, context) {
            backdrop?.takeIf { it.isNotBlank() }?.let { url ->
                ImageRequest.Builder(context)
                    .data(url)
                    .size(1280, 720)
                    .crossfade(true)
                    // Hero-class: stays 8888 (see newImageLoader).
                    .allowRgb565(false)
                    .build()
            }
        }
        if (backdropRequest != null) {
            AsyncImage(
                model = backdropRequest,
                // Decorative: the title is spoken once, by the header logo or the
                // title line (SourcePicker Batch G6), never twice.
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Translucent scrim: light enough that the backdrop clearly reads
        // through, while the glass stream cards carry their own background so
        // text stays legible. The bottom stop is the darkest (the list sits
        // there) but no longer approaches opaque - artwork stays visible
        // edge to edge.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            KBVoid.copy(alpha = 0.10f),
                            KBVoid.copy(alpha = 0.34f),
                            KBVoid.copy(alpha = 0.74f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 1.dp)
        ) {
            StreamsHeader(
                displayName = healedDisplayName,
                clearLogoUrl = clearLogoUrl,
                episodeLabel = episodeLabel,
                episodeTitle = episodeTitle,
                runtimeMinutes = runtimeMinutes,
                sourceLabel = sourceLabel,
                // Both explanations can apply at once (every source declares
                // another episode AND every source is over the ceiling). They
                // used to be an either/or, and the one that won was the
                // unactionable half: the ceiling notice is the one that says
                // what to change. Stack them instead.
                notices = listOfNotNull(mismatchNotice, ceilingNotice)
            )

            // The row is drawn whenever the screen has a control for it, and
            // its first chip is REFRESH - which has to be reachable in exactly
            // the states a viewer wants it in (one add-on answering, none
            // answering at all) and those are the states the old
            // `addonGroups.size > 1` gate hid the whole row in. The All tab and
            // the per-add-on tabs still appear only when there is more than one
            // add-on to choose between, so a lone All tab - a control that does
            // nothing - remains impossible; with one add-on the row is the
            // refresh control alone.
            AddonTabs(
                addonNames = if (addonGroups.size > 1) {
                    val names = addonGroups.map { it.addonName }
                    if (kidsProfile) {
                        names.map { name ->
                            KidsStreamSanitizer.safeLabel(name, true) ?: addonTabFallback
                        }
                    } else {
                        names
                    }
                } else {
                    emptyList()
                },
                addonCounts = addonGroups.map { it.streams.size },
                allCount = streams.size,
                selectedIndex = selectedAddonTab,
                // Only a viewer-initiated refresh is reported as running. The
                // chip is the ACTION it offers, so showing the FIRST load as a
                // refresh (isLoading starts true) would have the control announce
                // that the viewer had pressed something they had not.
                refreshing = refreshed && isLoading,
                onRefresh = {
                    refreshed = true
                    viewModel.refresh(contentType, streamId, runtimeMinutes)
                },
                onSelect = { index ->
                    selectedAddonName =
                        if (index == ALL_ADDONS_TAB) null
                        else addonGroups.getOrNull(index)?.addonName
                },
                // The entry-focus fallback: with no source to land on, this is
                // the one actionable stop the picker has.
                refreshFocusRequester = refreshFocusRequester,
                // ...and the way back UP out of the list: the tab the viewer
                // came from, never a neighbour chip.
                activeTabFocusRequester = activeTabFocusRequester
            )
            // SourcePicker Batch F3: when a multi-attributed row puts the tab
            // counts above All's row count, say why rather than leaving the
            // numbers looking wrong. Batch H copy debt.
            val tabSum = addonGroups.sumOf { it.streams.size }
            if (addonGroups.size > 1 && tabSum > streams.size) {
                Text(
                    text = localizedContext.getString(
                        R.string.streams_tab_sum,
                        pickerCount(context, tabSum),
                        pickerCount(context, streams.size)
                    ),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 8.dp, top = 2.dp)
                )
            }
            // SourcePicker Batch F4: in-picker filter / sort over the visible
            // tab rows. Batch H copy debt for the compact labels.
            StreamFilterBar(
                state = filterState,
                onStateChange = { next ->
                    // Keep the focused row identity when the filter still shows
                    // it; clearing restores the full ranked order unchanged.
                    if (next != filterState) {
                        filterFocusAnchor = lastFocusedRowKey ?: filterFocusAnchor
                    }
                    filterState = next
                },
                preferredLanguage = preferredLanguage,
                cachedOnlySetting = cachedOnlySetting,
                shown = visibleStreams.size,
                total = tabStreams.size
            )

            CompositionLocalProvider(
                LocalGlideRowRegistry provides glideRows,
                LocalGlideActive provides glideActive.value
            ) {
            LazyColumn(
                state = streamListState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 8.dp,
                    bottom = 8.dp
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusGroup()
                    .onGloballyPositioned { coordinates ->
                        val bounds = coordinates.boundsInWindow()
                        glideRows.viewportTopPx = bounds.top
                        glideRows.viewportBottomPx = bounds.bottom
                    }
                    // SourcePicker Batch G1: hold-Down glides the list to a
                    // painted row; a single Down press is left to the focus
                    // system unchanged. PAGE_DOWN/UP and channel keys jump a
                    // page and land on the named row at the new top.
                    .then(
                        rememberHoldToGlide(
                            state = streamListState,
                            axis = GlideAxis.Vertical,
                            enabled = glideEnabled,
                            surface = "streams",
                            onGlideActiveChange = { glideActive.value = it },
                            onLanded = { handFocusBack(glideRows.requesterAtTop()) }
                        )
                    )
                    // LEFT/RIGHT switch the add-on tab (spec 2026-11-12). On the
                    // COLUMN, not the rows: this list holds links and nothing
                    // else focusable, so a direction key only reaches this
                    // preview pass while focus is on a link - the tab row and
                    // REFRESH are siblings above it and keep their own keys.
                    // Consumed only when a tab was actually switched.
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val nativeCode = event.nativeKeyEvent.keyCode
                        val pageForward = nativeCode == android.view.KeyEvent.KEYCODE_PAGE_DOWN ||
                            nativeCode == android.view.KeyEvent.KEYCODE_CHANNEL_DOWN
                        val pageBack = nativeCode == android.view.KeyEvent.KEYCODE_PAGE_UP ||
                            nativeCode == android.view.KeyEvent.KEYCODE_CHANNEL_UP
                        if (pageForward || pageBack) {
                            val pageSize = (streamListState.layoutInfo.visibleItemsInfo.size - 1)
                                .coerceAtLeast(1)
                            val currentIndex = focusedRowKey
                                ?.let { key -> streamKeys.indexOf(key) }
                                ?.takeIf { it >= 0 }
                                ?: streamListState.firstVisibleItemIndex
                            val targetIndex = SourcePickerFocusRules.pageJumpTarget(
                                currentIndex = currentIndex,
                                pageSize = pageSize,
                                total = visibleStreams.size,
                                forward = pageForward
                            )
                            val targetKey = targetIndex?.let { streamKeys.getOrNull(it) }
                            if (targetIndex != null && targetKey != null) {
                                cycleScope.launch {
                                    streamListState.animateScrollToItem(targetIndex)
                                    handFocusBack(rowRequesterFor(targetKey, targetIndex))
                                    focusedRowKey = targetKey
                                }
                                true
                            } else {
                                false
                            }
                        } else {
                            when (event.key) {
                                Key.DirectionRight -> cycleTab(if (layoutRtl) -1 else 1)
                                Key.DirectionLeft -> cycleTab(if (layoutRtl) 1 else -1)
                                else -> false
                            }
                        }
                    }
            ) {
                // SourcePicker Batch C5: the cloud offer paints in every state,
                // including an otherwise-empty picker. SourcePicker Batch C4:
                // the failed add-ons line names each failure in every state,
                // with a per-addon retry that re-queries only that add-on.
                if (cloudOffer) {
                    item(key = "torbox-cloud-offer") {
                        TorBoxCloudOfferRow(
                            onClick = { viewModel.revealCloudRows() },
                            modifier = Modifier
                                .focusRequester(cloudOfferFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (
                                        event.type == KeyEventType.KeyDown &&
                                        event.nativeKeyEvent.keyCode ==
                                            android.view.KeyEvent.KEYCODE_DPAD_UP
                                    ) {
                                        backToChrome()
                                    } else {
                                        false
                                    }
                                }
                        )
                    }
                }
                if (addonFailures.isNotEmpty()) {
                    item(key = "addon-failures") {
                        Column(
                            modifier = Modifier
                                .padding(start = 8.dp, top = 4.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite }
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
                            Column(
                                modifier = Modifier.padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                addonFailures.forEach { failed ->
                                    val failedLabel = if (kidsProfile) {
                                        KidsStreamSanitizer.safeLabel(failed, true)
                                            ?: addonTabFallback
                                    } else {
                                        failed
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = failedLabel,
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
                }
                when {
                    // Rows render as each add-on answers, not only once the
                    // last one has: the ViewModel has always published them per
                    // add-on, and gating the list on isLoading threw that away,
                    // so a 1 s first answer sat invisible behind a 15 s second
                    // one. The rank pass still replaces the raw accumulation at
                    // the end, so rows can move; the footer says the list is
                    // still being completed. The empty hand keeps the hero.
                    visibleStreams.isEmpty() && isLoading -> {
                        item(key = "loading") {
                            StreamsHeroState(
                                title = stringResource(R.string.app_finding_sources_2),
                                message = stringResource(R.string.app_checking_installed_stream_add_ons),
                                showSpinner = true
                            )
                        }
                    }

                    visibleStreams.isEmpty() && cloudOffer -> {
                        // The offer above is the state; the empty-list title
                        // must not paint while a playable cloud file exists (C5).
                    }

                    visibleStreams.isEmpty() -> {
                        item(key = "empty") {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                StreamsHeroState(
                                    title = stringResource(R.string.app_no_sources_found),
                                    message = emptyStateMessage
                                )
                                // Offered only where the saved numbering can be
                                // the reason the list is empty (see the
                                // ViewModel's SchemeResetOffer): the row is the
                                // correction for a scheme the play path could
                                // not heal, and one press - not two - because
                                // clearing it is non-destructive: the next file
                                // this show plays re-detects and re-stores it.
                                schemeResetOffer?.let { offer ->
                                    SchemeResetRow(
                                        modifier = Modifier.padding(top = 14.dp),
                                        onClick = {
                                            viewModel.resetSchemeAndReload(
                                                contentType,
                                                streamId,
                                                offer.stableShowId
                                            )
                                        }
                                    )
                                }
                                // SourcePicker Batch I5: the empty copy's
                                // pointers become focusable doors beside
                                // Refresh/Back, and Back from each returns here.
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .padding(top = 14.dp)
                                        .focusGroup()
                                ) {
                                    KBButton(
                                        label = stringResource(R.string.settings_settings),
                                        modifier = Modifier.focusRequester(emptyDoorFocusRequester)
                                    ) { onOpenSettings() }
                                    if (!(kidsProfile && activeProfile?.kidsHideAddons == true)) {
                                        KBButton(
                                            label = stringResource(R.string.addons_title)
                                        ) { onOpenAddons() }
                                    }
                                    KBButton(
                                        label = stringResource(R.string.settings_torbox_api_key)
                                    ) { onOpenTorBoxKey() }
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
                            val rowRequester = rowRequesterFor(rowKey, index)
                            val rowIsFocused = focusedRowKey == rowKey
                            val rowMenu = remember(stream, addonOfStream(stream), tvIsLiveChannel, kidsProfile, season, episode, matchContext, preferredLanguage) {
                                SourceRowMenuRules.recordOf(
                                    stream = stream,
                                    addonLabel = addonOfStream(stream),
                                    isLiveChannel = tvIsLiveChannel,
                                    kidsProfile = kidsProfile,
                                    season = season,
                                    episode = episode,
                                    context = matchContext,
                                    preferredLanguage = preferredLanguage
                                )
                            }
                            val rowMediaKey = DownloadIdentity.mediaKey(tvParentId, tvParentId)
                            val rowDownloadRecord = downloadFor(downloads, rowMediaKey, season, episode)
                                ?.takeIf { SourceRowMenuRules.recordMatchesStream(it, stream) }
                            StreamCard(
                                stream = stream,
                                kids = kidsProfile,
                                busy = mintingRowKey == rowKey,
                                downloadState = rowDownloadRecord?.let { downloadActionLabel(it) },
                                repaintTick = menuActionTick,
                                onLongClick = { menuRecord = rowMenu },
                                // A refresh or a filter re-lists this column;
                                // the rows fade and slide into their new places
                                // instead of the list teleporting under the
                                // D-pad hand-back. The focused row never
                                // animates, so a re-sort cannot travel focus
                                // (SourcePicker Batch G3).
                                modifier = Modifier
                                    .then(if (rowIsFocused) Modifier else kbAnimateItem())
                                    .then(
                                        // The way back up belongs to the row,
                                        // not the column: UP from anywhere else
                                        // in the list is ordinary list
                                        // navigation and must stay that way
                                        // (the framework's own focus move takes
                                        // it to the row above). From the FIRST
                                        // row there is no row above, so leaving
                                        // it to the spatial search is what aimed
                                        // at the wrong chip and re-filtered the
                                        // list - see activeTabFocusRequester.
                                        if (index == 0) {
                                            Modifier.onPreviewKeyEvent { event ->
                                                if (
                                                    event.type == KeyEventType.KeyDown &&
                                                    event.key == Key.DirectionUp
                                                ) {
                                                    backToActiveTab()
                                                } else {
                                                    false
                                                }
                                            }
                                        } else {
                                            Modifier
                                        }
                                    ),
                                // Every row carries a named requester so Back
                                // return, filter-neighbour and page-jump can
                                // land on the exact painted row; row 0 keeps
                                // firstStreamFocusRequester as its name.
                                focusRequester = rowRequester,
                                onRowFocusChanged = { focused ->
                                    if (focused) {
                                        focusedRowKey = rowKey
                                        lastFocusedRowKey = rowKey
                                    } else if (focusedRowKey == rowKey) {
                                        focusedRowKey = null
                                    }
                                },
                                // Chips above the file name by default; the
                                // "Badges above the file name" setting (and the
                                // player's source picker) shares this pref.
                                badgesAbove = badgesAbove,
                                declaredLabel = remember(stream, season, episode, matchContext, localizedContext) {
                                    declaredLabelFor(stream, season, episode, matchContext, context)
                                },
                                addonLabel = SourcePickerDerived.addonLabel(
                                    stream,
                                    addonOfStream(stream)
                                ),
                                autoplayPick = SourcePickerDerived.sameRow(autoplayPickMark, stream),
                                lastPicked = lastPickedIdentity != null &&
                                    SourcePickMemory.identityOf(stream) == lastPickedIdentity,
                                onClick = {
                                    // SourcePicker Batch G2: remember where the
                                    // viewer left the picker before the player.
                                    SourcePickerReturnMemory.save(
                                        pickerReturnTarget,
                                        PickerReturnState(
                                            selectedAddonName = selectedAddonName,
                                            scrollIndex = streamListState.firstVisibleItemIndex,
                                            scrollOffset = streamListState.firstVisibleItemScrollOffset,
                                            focusedRowKey = rowKey
                                        )
                                    )
                                    // The tab the viewer is looking at goes with
                                    // the press and with nothing else: an
                                    // auto-play start carries no tab (see
                                    // autoplayStart).
                                    selectSource(
                                        stream,
                                        streams,
                                        sourceAddons,
                                        selectedAddonName
                                    )
                                }
                            )
                        }
                        // A rank pass replaces these rows when the last
                        // add-on answers, so say the list is still arriving
                        // rather than letting a settled-looking list jump.
                        if (isLoading) {
                            item(key = "streams-loading") {
                                Text(
                                    text = stringResource(R.string.app_still_finding_sources),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier
                                        .padding(start = 8.dp, top = 6.dp)
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            }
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

        // SourcePicker Batch I4: long-press parity menu on the pressed row's
        // identity (download / details / mark-dead / copy-link), kids-gated
        // and never offering a download for live, blank, external, wrong-episode
        // or known-bad rows.
        menuRecord?.let { pressed ->
            val rowMediaKey = DownloadIdentity.mediaKey(tvParentId, tvParentId)
            val stored = downloadFor(downloads, rowMediaKey, season, episode)
                ?.takeIf { SourceRowMenuRules.recordMatchesStream(it, pressed.stream) }
            val gate = SourceRowMenuRules.isAllowedForDownload(
                pressed,
                DownloadsManager.isOnline(context)
            )
            val plan = when (gate) {
                DownloadGate.Hidden -> emptyList()
                is DownloadGate.Disabled -> downloadPlan(
                    record = stored,
                    idleLabel = DownloadText.downloadLabel(),
                    disabledReason = DownloadText.gateReason(gate.reason),
                    inert = false
                )
                DownloadGate.Offline -> downloadPlan(
                    record = stored,
                    idleLabel = DownloadText.gateOffline(),
                    disabledReason = null,
                    inert = true
                )
                is DownloadGate.Allowed -> downloadPlan(
                    record = stored,
                    idleLabel = DownloadText.downloadLabel(),
                    disabledReason = null,
                    inert = false
                )
            }
            val target = downloadTargetFor(
                parentId = tvParentId,
                parentType = tvParentType,
                title = healedDisplayName,
                qualityLabel = StreamRanker.labelOf(pressed.stream),
                episodeLabel = episodeLabel,
                season = season,
                episode = episode,
                posterUrl = backdropUrl,
                episodeStreamId = streamId,
                runtimeMinutes = runtimeMinutes,
                declaredSizeBytes = pressed.stream.behaviorHints?.videoSize
            )
            val actions = mutableListOf<PosterContextAction>()
            plan.forEach { item ->
                actions += PosterContextAction(
                    description = item.reason,
                    label = item.label,
                    isDestructive = item.kind == DownloadActionKind.DELETE,
                    isEnabled = item.enabled,
                    onClick = {
                        menuRecord = null
                        when (item.kind) {
                            DownloadActionKind.DOWNLOAD -> downloadPress(
                                context = context,
                                scope = resolveScope,
                                stream = SourceRowMenuRules.retryTarget(pressed),
                                record = stored,
                                target = target
                            )
                            DownloadActionKind.PLAY -> stored?.let { playDownloaded(context, it) }
                            DownloadActionKind.PAUSE -> stored?.let { DownloadsManager.pause(context, it.id) }
                            DownloadActionKind.RESUME -> stored?.let { DownloadsManager.resume(context, it.id) }
                            DownloadActionKind.DELETE -> stored?.let { DownloadsManager.delete(context, it.id) }
                            DownloadActionKind.STATE -> Unit
                        }
                    }
                )
            }
            actions += PosterContextAction(
                label = DownloadText.menuDetails(),
                onClick = {
                    menuRecord = null
                    SourceRowMenuActions.showDetails(context, pressed)
                }
            )
            if (SourceRowMenuRules.canCopyLink(pressed)) {
                actions += PosterContextAction(
                    label = DownloadText.menuCopyLink(),
                    onClick = {
                        menuRecord = null
                        SourceRowMenuActions.copyLink(context, pressed.stream)
                    }
                )
            }
            actions += PosterContextAction(
                label = DownloadText.menuMarkDead(),
                onClick = {
                    menuRecord = null
                    if (SourceRowMenuActions.markDead(pressed.stream)) {
                        menuActionTick++
                    }
                }
            )
            PosterContextMenu(
                title = pressed.heading,
                subtitle = pressed.label.takeIf { it != pressed.heading },
                actions = actions,
                onDismiss = { menuRecord = null }
            )
        }
    }
}

/**
 * What a source's own text says about the episode, when it says another one.
 *
 * Only the contradiction is labeled: a source that names the requested
 * episode needs no note, and one that names nothing at all is the ordinary
 * unlabeled release — marking those would put a line on every card in the
 * picker and say nothing.
 */
private fun declaredLabelFor(
    stream: Stream,
    season: Int?,
    episode: Int?,
    context: EpisodeMatch.Context,
    uiContext: android.content.Context
): String? {
    // A2/A3: a confidently wrong show/movie title is labeled even before the
    // episode check, and a filename-vs-stamped contradiction is named on the
    // row. The row stays visible and manually playable.
    val titleCheck = if (!context.showTitle.isNullOrBlank() && season != null && episode != null) {
        EpisodeMatch.titleCheck(stream, context.showTitle, context.showYear)
    } else if (!context.showTitle.isNullOrBlank()) {
        EpisodeMatch.titleCheck(stream, context.showTitle, context.showYear)
    } else {
        null
    }
    if (titleCheck?.verdict == EpisodeMatch.Verdict.DIFFERENT) {
        val declared = titleCheck.declaredTitle ?: pickerDeclaredLabel(uiContext, stream) ?: return null
        val base = pickerLocalizedContext(uiContext).getString(R.string.streams_file_says, declared)
        return if (titleCheck.contradiction) {
            "$base (${titleCheck.contradictionReason ?: "title-contradiction"})"
        } else {
            base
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
 * SourcePicker Batch F4: compact in-picker filter / sort controls.
 * Existing localized vocabulary paints the chrome; remaining labels are named
 * as Batch H copy debt in [SourcePickerFilters].
 */
@Composable
private fun StreamFilterBar(
    state: SourcePickerFilterState,
    onStateChange: (SourcePickerFilterState) -> Unit,
    preferredLanguage: String,
    cachedOnlySetting: Boolean,
    shown: Int,
    total: Int
) {
    val context = LocalContext.current
    val localized = pickerLocalizedContext(context)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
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
            .padding(top = 2.dp, start = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(x = if (rtl) KBFocusChipInset else -KBFocusChipInset)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = KBFocusChipInset, vertical = KBFocusChipInset),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterCycleChip(
                label = "$resolutionLabel: ${
                    if (state.quality == PickerQualityFilter.ALL) allLabel
                    else localized.getString(state.quality.labelRes)
                }",
                selected = state.quality != PickerQualityFilter.ALL
            ) {
                val values = PickerQualityFilter.values()
                val next = values[(state.quality.ordinal + 1) % values.size]
                onStateChange(state.copy(quality = next))
            }
            FilterCycleChip(
                label = languageLabel + ": " + languageValue,
                selected = state.language != PickerLanguageFilter.ALL
            ) {
                val values = PickerLanguageFilter.values()
                val next = values[(state.language.ordinal + 1) % values.size]
                onStateChange(state.copy(language = next))
            }
            FilterCycleChip(
                label = cachedLabel,
                selected = state.cachedOnly
            ) { onStateChange(state.copy(cachedOnly = !state.cachedOnly)) }
            FilterCycleChip(
                label = sizeLabel + ": " + sizeValue,
                selected = state.size != PickerSizeFilter.ALL
            ) {
                val values = PickerSizeFilter.values()
                val next = values[(state.size.ordinal + 1) % values.size]
                onStateChange(state.copy(size = next))
            }
            FilterCycleChip(
                label = sortPrefix + sortValue,
                selected = state.sort != PickerSortFilter.RANKED
            ) {
                val values = PickerSortFilter.values()
                val next = values[(state.sort.ordinal + 1) % values.size]
                onStateChange(state.copy(sort = next))
            }
            FilterCycleChip(
                label = if (state.reverse) "\u2193" else "\u2191",
                selected = state.reverse
            ) { onStateChange(state.copy(reverse = !state.reverse)) }
            if (state.isActive) {
                FilterCycleChip(label = clearLabel, selected = false) {
                    onStateChange(SourcePickerFilterState())
                }
            }
        }
        // SourcePicker Batch F4/F5: cached-only indicator whenever the setting is on,
        // plus the active-filter summary and shown/total reconciliation.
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
                modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}

@Composable
private fun FilterCycleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    KBCard(
        onClick = onClick,
        focusedScale = KBFocusNone,
        glowEnabled = false,
        chrome = true,
        shape = KBShapePill
    ) {
        Box(
            modifier = Modifier
                .padding(KBFocusRingInset)
                .background(
                    if (selected) KBAccent.copy(alpha = 0.20f) else KBSurface.copy(alpha = 0.78f),
                    KBShapePill
                )
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                color = if (selected) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
        }
    }
}

@Composable
private fun StreamsHeader(
    displayName: String,
    clearLogoUrl: String?,
    episodeLabel: String?,
    episodeTitle: String?,
    runtimeMinutes: Int?,
    sourceLabel: String,
    // Every explanation that applies, stacked in order. They are not mutually
    // exclusive: a list can hold only other episodes AND only sources above
    // the viewer's ceiling, and the ceiling notice is the actionable one.
    notices: List<String>
) {
    val context = LocalContext.current

    // SourcePicker Batch G5: the header compacts to fit a 540dp screen with at
    // least two source rows visible, and the clear logo aligns with the text
    // lines instead of filling/centering the row on its own.
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        if (!clearLogoUrl.isNullOrBlank()) {
            // Batch E (fifth sweep): remember the request and cap the decode
            // at the header's own height instead of pulling the full-size asset.
            val logoHeightPx = with(LocalDensity.current) { 32.dp.roundToPx() }
            val logoRequest = remember(clearLogoUrl, context, logoHeightPx) {
                ImageRequest.Builder(context)
                    .data(clearLogoUrl)
                    // The title logo over that backdrop, fading in with it.
                    .crossfade(true)
                    // Hero-class: stays 8888 (see newImageLoader).
                    .allowRgb565(false)
                    .size(1280, logoHeightPx.coerceAtLeast(1))
                    .build()
            }
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart
            ) {
                AsyncImage(
                    model = logoRequest,
                    contentDescription = displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .height(32.dp)
                        .widthIn(min = 96.dp, max = 300.dp)
                        .semantics { heading() }
                )
            }
        } else {
            Text(
                text = displayName,
                color = KBTextHi,
                style = MaterialTheme.typography.headlineLarge.copy(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.65f),
                        blurRadius = 18f
                    )
                ),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
        }

        episodeLabel?.let { label ->
            Text(
                text = buildString {
                    append(label)
                    episodeTitle?.let { append(" · $it") }
                    // Runtime rides on the episode line so the meta line below
                    // stays a single clean source-count line.
                    runtimeMinutes?.let { append(" · ${formatRuntimeMinutes(context, it)}") }
                },
                color = KBAccentText,
                style = MaterialTheme.typography.titleSmall.copy(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.60f),
                        blurRadius = 14f
                    )
                ),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        notices.forEach { notice ->
            PickerNoticeText(notice)
        }

        Text(
            // Episodes already carry the runtime on the title line; movies
            // (no episode label) keep it on this meta line instead.
            text = if (episodeLabel != null) {
                sourceLabel
            } else {
                listOfNotNull(
                    runtimeMinutes?.let { formatRuntimeMinutes(context, it) },
                    sourceLabel
                ).joinToString(" · ")
            },
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium.copy(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.55f),
                    blurRadius = 12f
                )
            ),
            modifier = Modifier
                .padding(top = 2.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

/**
 * SourcePicker Batch G5: a notice shows one line and offers a read-rest door
 * (the app's existing VIEW MORE / VIEW LESS vocabulary) instead of a bare
 * ellipsis. SourcePicker Batch G6: the notice is a polite live region.
 */
@Composable
private fun PickerNoticeText(notice: String) {
    var expanded by remember(notice) { mutableStateOf(false) }
    var hasOverflow by remember(notice) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(KBSurface.copy(alpha = 0.82f), KBShapePanel)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = notice,
                color = KBAccentText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.55f),
                        blurRadius = 12f
                    )
                ),
                fontWeight = FontWeight.SemiBold,
                maxLines = if (expanded) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!expanded) hasOverflow = result.hasVisualOverflow
                },
                modifier = Modifier.weight(1f)
            )
            if (hasOverflow || expanded) {
                KBCard(
                    onClick = { expanded = !expanded },
                    focusedScale = KBFocusNone,
                    glowEnabled = false,
                    chrome = true,
                    shape = KBShapePill
                ) {
                    Text(
                        text = stringResource(
                            if (expanded) R.string.actor_view_less else R.string.actor_view_more
                        ),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(KBFocusRingInset)
                            .background(KBSurface.copy(alpha = 0.82f), KBShapePill)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamCard(
    stream: Stream,
    kids: Boolean,
    badgesAbove: Boolean,
    declaredLabel: String?,
    addonLabel: String? = null,
    autoplayPick: Boolean = false,
    lastPicked: Boolean = false,
    busy: Boolean = false,
    downloadState: String? = null,
    onLongClick: (() -> Unit)? = null,
    repaintTick: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // The named requester for this row (entry, Back return, page jump and
    // filter neighbour landing all use it); null only for non-picker cards.
    focusRequester: FocusRequester? = null,
    onRowFocusChanged: ((Boolean) -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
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
            seedersLabel = { peers -> pickerSeedersLabel(context, peers) }
        )
    }
    val paintedAddon = remember(addonLabel, kids) {
        if (kids) {
            addonLabel?.let { KidsStreamSanitizer.safeLabel(it, true) }
        } else {
            addonLabel
        }
    }

    // Batch E (fifth sweep): the 0.97 -> 1.0 idle alpha fade put every stream
    // row in its own graphics layer for a 3% difference. Focus already reads
    // through KBCard's scale and the row's own surface/border tint, so the
    // layer is gone.
    KBCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .onFocusChanged {
                isFocused = it.isFocused
                onRowFocusChanged?.invoke(it.isFocused)
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KBShapeCard)
                // Glass cards: translucent so the backdrop shows through,
                // with the focused row noticeably more opaque so the selected
                // source stays crisp against a busy frame.
                .background(
                    if (isFocused) {
                        KBSurfaceRaised.copy(alpha = 0.86f)
                    } else {
                        KBSurface.copy(alpha = 0.58f)
                    }
                )
                .border(
                    width = if (isFocused) 1.dp else 0.dp,
                    color = if (isFocused) {
                        KBAccent.copy(alpha = 0.38f)
                    } else {
                        Color.Transparent
                    },
                    shape = KBShapeCard
                )
                .padding(horizontal = 18.dp, vertical = 5.dp)
        ) {
            if (badgesAbove) {
                StreamBadgeRow(
                    badges = cardBadges,
                    allowRemoteImages = !kids,
                    modifier = Modifier.padding(bottom = if (cardBadges.isEmpty()) 0.dp else 6.dp)
                )
            }

            paint.name
                ?.takeIf { it.isNotBlank() }
                ?.let { name ->
                    Text(
                        text = bidiIsolate(name),
                        color = if (isFocused) KBAccentText else KBTextHi,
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
                // The file names its own episode and it is not the one asked
                // for, or its bundle covers the requested segment. On the card,
                // above the release name, so a source can be told apart from
                // the others before it is played.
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
                color = if (isFocused) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 4,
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

            // SourcePicker Batch I4: painted menu affordance and download state
            // (queued/downloading/downloaded) on the row, plus busy paint while
            // a hash/cloud mint is in flight.
            if (busy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 5.dp)
                ) {
                    KBSpinner(modifier = Modifier, size = 12.dp)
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
                    modifier = Modifier.padding(top = if (cardBadges.isEmpty()) 0.dp else 6.dp)
                )
            }
        }
    }
}

/**
 * The picker's control row: REFRESH first, then the add-on filter chips - "All"
 * and one per answering stream add-on when there is more than one to choose
 * between (see [StreamsScreen], which hands an empty [addonNames] to leave the
 * row as the refresh control alone).
 *
 * Moving ONTO a tab chip swaps the list below it - the whole point of the row is
 * to show what each provider offers, and making the viewer press Select on a chip
 * they are already sitting on reads as a chip that does nothing; the chips scroll
 * horizontally so a viewer with many installed add-ons can still reach every one.
 *
 * Select still works: it lands on the tab that was adopted when focus arrived.
 *
 * The inset below is what keeps the first chip from being cut off. A focused
 * chip grows by [com.kennyb1201.kbstream.ui.theme.KBFocusChip] and draws a
 * [com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall] glow, both OUTSIDE its own
 * bounds, and a scroll container clips at its edge - so the chip the row opens
 * on lost its left border and glow to a flat cut. The room has to be INSIDE the
 * clip: a parent's padding sits outside it, which is why padding the row from
 * the outside did not help. So the inset is added as scroll CONTENT padding and
 * cancelled on the outside by the negative offset, which leaves the row's left
 * alignment exactly as it was. See [KBFocusChipInset].
 */
@Composable
private fun AddonTabs(
    addonNames: List<String>,
    addonCounts: List<Int> = emptyList(),
    allCount: Int = 0,
    selectedIndex: Int,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onSelect: (Int) -> Unit,
    // The requester the screen names the refresh chip by when the picker has no
    // source to open on (see StreamsScreen's entry focus).
    refreshFocusRequester: FocusRequester? = null,
    // The requester the screen names the SELECTED tab by, so UP out of the list
    // returns to the tab the viewer came from (spec 2026-11-12). Attached to
    // exactly one chip - the selected one - and moved with the selection.
    activeTabFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val localized = pickerLocalizedContext(context)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .offset(x = if (rtl) KBFocusChipInset else -KBFocusChipInset)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = KBFocusChipInset)
            .padding(vertical = KBFocusChipInset)
            .semantics { heading() },
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StreamRefreshChip(
            refreshing = refreshing,
            onRefresh = onRefresh,
            focusRequester = refreshFocusRequester
        )
        if (addonNames.isNotEmpty()) {
            StreamTabChip(
                label = localized.getString(
                    R.string.streams_tab_label,
                    localized.getString(R.string.app_all),
                    pickerCount(context, allCount)
                ),
                selected = selectedIndex == ALL_ADDONS_TAB,
                onSelect = { onSelect(ALL_ADDONS_TAB) },
                focusRequester = activeTabFocusRequester
                    ?.takeIf { selectedIndex == ALL_ADDONS_TAB }
            )
            addonNames.forEachIndexed { index, name ->
                StreamTabChip(
                    label = localized.getString(
                        R.string.streams_tab_label,
                        bidiIsolate(name),
                        pickerCount(context, addonCounts.getOrElse(index) { 0 })
                    ),
                    selected = selectedIndex == index,
                    onSelect = { onSelect(index) },
                    focusRequester = activeTabFocusRequester?.takeIf { selectedIndex == index }
                )
            }
        }
    }
}

/**
 * The row's refresh control: the first chip, to the left of "All".
 *
 * A chip because it shares this row's plate, and an ACTION rather than a tab -
 * unlike the tabs beside it, which adopt on focus because moving onto them IS
 * the choice, this one fires only on the press.
 *
 * It is the refresh SYMBOL alone - the same `Icons.Filled.Refresh` mark the
 * add-on screen's own refresh buttons carry, so the app's refresh control looks
 * the same wherever it appears - rather than a "REFRESH" word: beside one-word
 * tab chips a second word reads as another tab, and a mark that means "refresh"
 * on its own does not need one spelled next to it.
 *
 * What the word used to say - that a refresh the viewer asked for is still
 * running - is the turn instead: the mark rotates for exactly as long as
 * [refreshing] is true, and an idle picker animates nothing.
 *
 * The chip stays pressable while a fetch is in flight, because a load that is
 * hanging (a provider that never answers) is exactly when a viewer reaches for
 * it - and a second press supersedes the first rather than stacking on it (see
 * [StreamsViewModel.load]).
 */
@Composable
private fun StreamRefreshChip(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    // Built only while a refresh is in flight, so the picker runs no frame loop
    // for a mark that is standing still. Read back INSIDE graphicsLayer below,
    // which keeps the turning mark on the draw phase rather than recomposing the
    // chip every frame (the same shape KBSkeleton's shimmer uses).
    val spin = if (refreshing) rememberRefreshSpin() else null

    KBCard(
        onClick = onRefresh,
        focusedScale = KBFocusNone,
        glowEnabled = false,
        chrome = true,
        shape = KBShapePill,
        modifier = (if (focusRequester != null) {
            Modifier.focusRequester(focusRequester)
        } else {
            Modifier
        })
    ) {
        Row(
            modifier = Modifier
                // D1: the 48dp minimum target lives inside the ring's inset,
                // so the visible pill's bounds + KBFocusRingInset are the ring
                // bounds on every side (no min-height gap between ring and pill).
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .padding(KBFocusRingInset)
                .background(KBSurface.copy(alpha = 0.82f), KBShapePill)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                // The word beside it names the action; the mark is decorative so
                // TalkBack speaks "Refresh sources" once.
                contentDescription = null,
                // Icons render in the app text color, not material3's dark
                // default - the same treatment every other icon in the app gets.
                tint = KBAccentText,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = spin?.value ?: 0f }
            )
            Text(
                text = stringResource(R.string.app_refresh_sources),
                color = KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp)
            )
        }
    }
}

/**
 * The refresh mark's angle while a fetch is in flight: one steady turn a second,
 * from zero each time a refresh begins (see [StreamRefreshChip]).
 */
@Composable
private fun rememberRefreshSpin(): State<Float> {
    // Reduced motion: the chip still says "refreshing", it just does not spin.
    if (rememberReducedMotion()) return remember { mutableFloatStateOf(0f) }
    val transition = rememberInfiniteTransition(label = stringResource(R.string.app_streamrefreshspin))
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing)
        ),
        label = stringResource(R.string.app_streamrefreshangle)
    )
}

/**
 * One add-on filter chip, glass-styled to match the source cards below it.
 *
 * [onSelect] fires on focus as well as on the press: the chip row is a picker,
 * and the screen it picks for is the list below it. The chips are NOT the list
 * being swapped - they are a sibling row above it - so adopting a tab changes
 * only the LazyColumn's items and cannot take focus off the chip the viewer is
 * on. A press still lands on the tab focus already adopted.
 */
@Composable
private fun StreamTabChip(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    // Carried by the SELECTED chip only: the screen's way back up out of the
    // list lands here (see StreamsScreen's activeTabFocusRequester).
    focusRequester: FocusRequester? = null
) {
    // The row scrolls horizontally, and the active chip can be scrolled out of
    // it - a tab chosen with a long add-on list, then UP returning focus to it
    // from the list. Focus on a node the viewer cannot see is a ring they cannot
    // find, so a chip that takes focus scrolls its own row to itself. Each chip
    // carries its own requester; sharing one would let a neighbour answer for it.
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    KBCard(
        onClick = onSelect,
        focusedScale = KBFocusNone,
        glowEnabled = false,
        chrome = true,
        shape = KBShapePill,
        semanticsRole = Role.Tab,
        // Focus on a KBCard lives on the Card's own focus target, so a
        // focus observer has to sit on the modifier handed to the Card - the
        // same shape the source cards below use to read their own focus.
        modifier = Modifier
            .semantics {
                this.selected = selected
                role = Role.Tab
            }
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged { state ->
                if (state.isFocused) {
                    // Adopting the tab is unchanged: the way back UP lands on
                    // the tab that is already selected, so this fires for the
                    // filter that is already showing and the list does not move.
                    onSelect()
                    scope.launch {
                        runCatching { bringIntoView.bringIntoView() }
                    }
                }
            }
    ) {
        // A chip selected by the LEFT/RIGHT cycle never takes focus - the hand
        // stays in the list, on the new tab's first source - so the observer
        // above never runs for it (spec 2026-11-12). The SELECTION keeps the
        // chip visible then, by the same rule: a selection the viewer cannot
        // find is the same loss as a ring they cannot find.
        LaunchedEffect(selected) {
            if (selected) runCatching { bringIntoView.bringIntoView() }
        }
        Box(
            modifier = Modifier
                .padding(KBFocusRingInset)
                .widthIn(max = 190.dp)
                .background(
                    if (selected) KBAccent.copy(alpha = 0.18f) else KBSurface.copy(alpha = 0.82f),
                    KBShapePill
                )
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(
                text = label,
                color = if (selected) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp)
            )
        }
    }
}

/**
 * The picker's saved-numbering reset, under an empty list.
 *
 * Deliberately its own row and not a Settings action: the failure it corrects
 * (an episode query answered on a wrong stored scheme) only ever appears HERE,
 * and burying it in a settings pane would put it where the viewer never is when
 * the picker is empty. One press, not the two-tap arm of a destructive action -
 * clearing the scheme is not destructive (the next played file re-detects it),
 * and an empty picker is already a dead end that should not ask twice.
 */
@Composable
private fun SchemeResetRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    KBCard(onClick = onClick, modifier = modifier) {
        Box(
            modifier = Modifier
                .background(KBSurfaceRaised.copy(alpha = 0.92f), KBShapeCard)
                .border(1.dp, KBAccent.copy(alpha = 0.45f), KBShapeCard)
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Text(
                text = stringResource(R.string.app_reset_episode_numbering_for_this_show),
                color = KBAccentText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * The one discretionary row the TorBox cloud feature adds while it is OFF.
 *
 * Deliberately quieter than a source card (smaller type, a thin accent border):
 * it is not a source, it is the answer to "the file I downloaded is not in this
 * list". One press switches cloud rows on for this profile and reveals the
 * matches the ViewModel already holds (spec F4c).
 */
@Composable
private fun TorBoxCloudOfferRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    KBCard(onClick = onClick, modifier = modifier) {
        Box(
            modifier = Modifier
                .background(KBSurfaceRaised.copy(alpha = 0.92f), KBShapeCard)
                .border(1.dp, KBAccent.copy(alpha = 0.34f), KBShapeCard)
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Text(
                text = TorBoxCloudPicker.OFFER_LABEL,
                color = KBAccentText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun StreamsHeroState(
    title: String,
    message: String,
    showSpinner: Boolean = false
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 22.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .background(
                    KBSurface.copy(alpha = 0.82f),
                    KBShapePanel
                )
                .border(
                    1.dp,
                    KBTextLo.copy(alpha = 0.14f),
                    KBShapePanel
                )
                .padding(horizontal = 26.dp, vertical = 16.dp)
        ) {
            // SourcePicker Batch G5: the initial load paints a spinner, not only
            // a static sentence.
            if (showSpinner) {
                KBSpinner(size = 24.dp, strokeWidth = 2.dp)
            }
            Text(
                text = title,
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = if (showSpinner) 8.dp else 0.dp)
                    .semantics { heading() }
            )

            Text(
                text = message,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
