package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import android.view.KeyEvent
import androidx.tv.material3.Border
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.ui.components.rememberLogoRequest
import com.kennyb1201.kbstream.ui.components.rememberUse24HourClock
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.iptv.CatchupProgram
import com.kennyb1201.kbstream.data.iptv.ChannelNumberEntry
import com.kennyb1201.kbstream.data.iptv.EpgMatchType
import com.kennyb1201.kbstream.data.iptv.EpgSources
import com.kennyb1201.kbstream.data.iptv.FreeLineup
import com.kennyb1201.kbstream.data.iptv.PlaylistSources
import com.kennyb1201.kbstream.data.iptv.IptvLocalImportRules
import com.kennyb1201.kbstream.data.iptv.IptvSetupRules
import com.kennyb1201.kbstream.data.iptv.IptvSourceCopy
import com.kennyb1201.kbstream.data.iptv.GuideImportProgress
import com.kennyb1201.kbstream.data.iptv.GuideRefreshStatus
import com.kennyb1201.kbstream.data.iptv.GuideSelectionStore
import com.kennyb1201.kbstream.data.iptv.ChannelLogos
import com.kennyb1201.kbstream.data.iptv.ChannelOverrides
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.IptvPlaylist
import com.kennyb1201.kbstream.data.iptv.IptvUndoRules
import com.kennyb1201.kbstream.data.iptv.IptvReminderStore
import com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter
import com.kennyb1201.kbstream.data.iptv.IptvGroupIdentity
import com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry
import com.kennyb1201.kbstream.data.sync.IptvGroupOrderSync
import com.kennyb1201.kbstream.data.sync.IptvOrderedSync
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.iptv.PendingChannelTune
import com.kennyb1201.kbstream.data.iptv.epgProgramChannelKey
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.notifications.ReminderRules
import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.KBPasteChip
import com.kennyb1201.kbstream.ui.components.KBProgressBar
import com.kennyb1201.kbstream.ui.components.KBSpinner
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.secretFieldTransformation
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.mobile.GuideScreenMobile
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.VoiceSearchChip
import com.kennyb1201.kbstream.ui.components.voiceSearchAvailable
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBFocusRow
import com.kennyb1201.kbstream.ui.theme.KBRust
import androidx.compose.foundation.shape.CircleShape
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapeChip
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.work.ReminderWorker
import com.kennyb1201.kbstream.work.WorkPolicies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

private const val GUIDE_PREFETCH_BEFORE_COUNT = 12
private const val GUIDE_PREFETCH_AFTER_COUNT = 36
private const val MAX_GUIDE_CHANNEL_REQUEST_SIZE = 48

/**
 * How often the program-search dialog re-reads the clock.
 *
 * It is open for seconds at a time and what its rows DO changes at a program
 * boundary ([programHitPress]); half a minute is fine-grained enough that a
 * hit never offers a reminder for something already on air, and cheap enough to
 * run while a query is being typed.
 */
private const val PROGRAM_HIT_CLOCK_MS = 30_000L

/**
 * F3 (2026-12-16): the full guide overlay's dark surface alpha. Alpha only -
 * no blur - so the playing video stays visible behind the grid while the
 * cells keep their own opaque contrast treatment.
 */
private const val OVERLAY_GUIDE_BACKGROUND_ALPHA = 0.88f

/**
 * Batch A2: the confirm step a destructive TV setup action must pass before
 * it runs. Each carries the blast radius its confirmation names: the source
 * host, or the group count.
 */
private sealed interface GuideSetupConfirm {
    data class HideGroup(val group: String) : GuideSetupConfirm
}

/** Batch A2: hidden-state snapshot that gives bulk hide an in-place UNDO. */
private data class GuideHiddenUndo(
    val id: Long,
    val hiddenGroups: Set<String>,
    val hiddenChannels: Set<String>
)

/** Batch F: clear-all undo snapshots for the favorites and recents managers. */
private sealed interface GuideCollectionUndo {
    val id: Long
    data class Favorites(
        override val id: Long,
        val favorites: Set<String>,
        val order: List<String>
    ) : GuideCollectionUndo
    data class Recents(override val id: Long, val recents: List<String>) : GuideCollectionUndo
}

/** Batch A2: confirmations owned by the hidden-items manager. */
private sealed interface HiddenDialogConfirm {
    data class HideGroup(val group: String) : HiddenDialogConfirm
    data class HideAllGroups(val groups: Set<String>) : HiddenDialogConfirm
    data object ShowAllGroups : HiddenDialogConfirm
    data object ShowAll : HiddenDialogConfirm
}

@Composable
// debounce() (the channel-prefetch window below) is still a @FlowPreview API.
@OptIn(kotlinx.coroutines.FlowPreview::class)
fun GuideScreen(
    viewModel: IptvViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    /**
     * Leaves the guide. Back uses it for the two states that have nothing of
     * their own to close: the setup form with no playlist yet (where the form
     * IS the screen) and the plain guide. Wired by MainActivity to Home.
     */
    onBack: () -> Unit = {},
    defaultPlaylistUrl: String = "",
    defaultEpgUrl: String = "",
    defaultPlaylistName: String = "",
    onPlayChannel: ((IptvChannelWithEpg) -> Unit)? = null,
    onPlayCatchup: ((IptvChannelWithEpg, CatchupProgram) -> Unit)? = null,
    /**
     * Opens the sports hub. Live TV is the app's one place where a playlist —
     * the thing a game has to be matched against — is configured, which is why
     * the hub's entry point is a row in this screen's header rather than a
     * destination of its own on Home.
     */
    onOpenSports: (() -> Unit)? = null,
    /**
     * Whether a fullscreen player is up (2026-11-26). The TV grid's corner
     * preview pauses while it is: the player is an overlay above the host, so
     * the guide stays composed under it and the preview would otherwise play
     * alongside it. Wired by MainActivity from the shell's player launch; the
     * phone guide has no preview and does not read it.
     */
    playerActive: Boolean = false,
    /**
     * F3 (2026-12-16, amended by guide instant-load Batch F 2026-12-19): hosted
     * as the transparent full-guide overlay inside the player (TV/ExoPlayer
     * overlay only; no MPV or phone overlay parity surface). Forces the grid,
     * hides setup/sports/playlist editing and the corner preview, and lands on
     * the playing channel's CHANNEL COLUMN with the sidebar collapsed and the
     * time axis anchored at now in the first painted frame. The phone player
     * shares NativePlayerActivity's chrome, so overlay mode uses this same grid
     * on phone too.
     */
    overlayMode: Boolean = false,
    /** The playing channel's key, for the overlay entry landing. */
    overlayPlayingChannelKey: String? = null,
    /**
     * B1 (2027-01-01): a grid row/cell took focus. The player host uses it to
     * warm the adjacent zap channel after the debounce; standalone guide
     * entries leave it null.
     */
    onChannelFocused: ((IptvChannelWithEpg) -> Unit)? = null,
) {
    // Phase 2's screen rule: one branch at the entry, the phone layout in a
    // separate tv-free file, the same ViewModel and callbacks behind both. The
    // D-pad guide below is untouched by the port. The player overlay is the
    // one exception: the phone player shares NativePlayerActivity's chrome, so
    // it hosts the same full grid overlay rather than the phone guide screen.
    if (!FormFactor.isTv) {
        GuideScreenMobile(
            onBack = onBack,
            onPlayChannel = onPlayChannel,
            onPlayCatchup = onPlayCatchup,
            onOpenSports = if (overlayMode) null else onOpenSports,
            defaultPlaylistUrl = defaultPlaylistUrl,
            defaultEpgUrl = defaultEpgUrl,
            defaultPlaylistName = defaultPlaylistName,
            viewModel = viewModel,
            overlayMode = overlayMode,
            overlayPlayingChannelKey = overlayPlayingChannelKey
        )
        return
    }

    // 2026-12-07: the entry clock starts HERE, in the body, not in the effect
    // below it. An effect runs after the screen has composed, so stamping it
    // there left the composition - the part the grid's lazy row build changed,
    // and 18,463 models of it - out of every `guide.entry` figure ever reported,
    // and put the screen's effects into `request=` instead. See
    // GuideEntryTrace.markElapsed for what the three marks then say.
    //
    // The mark is a side effect, not a remembered value, but the block has to
    // return something: lint rejects a `remember` that returns Unit
    // (RememberReturnType), and both alternatives that satisfy it - LaunchedEffect,
    // DisposableEffect - run AFTER composition, which is exactly the moment this
    // is measuring. So the block returns a marker nobody reads, the same shape
    // the grid's own mark carries.
    remember {
        com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markEntry()
        true
    }
    // F1.1 (spec 2026-12-17): intent is known here, before the grid body or
    // its row build; the ViewModel fires the cache-only head request now and
    // the grid's later request dedupes through gridWindowReads.
    viewModel.onGuideEntryIntent()

    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val visibleChannels by viewModel.visibleChannels.collectAsStateWithLifecycle()
    // Channels whose guide row has actually been queried. Used to keep a
    // channel that is merely still loading from being labeled "No program
    // data" (see resolvedGuideChannelIds in the ViewModel).
    val resolvedGuideIds by viewModel.resolvedGuideChannelIds.collectAsStateWithLifecycle()
    // The timeline grid's own reads: every program of the rows it has loaded.
    val gridPrograms by viewModel.gridPrograms.collectAsStateWithLifecycle()
    // ...and a stamp for it, so the grid's row models key on an Int rather than
    // structurally comparing the whole lineup on every merge.
    val gridProgramsVersion by viewModel.gridProgramsVersion.collectAsStateWithLifecycle()
    // F3: the live/finished games the grid's cells may show a score for, resolved
    // in the ViewModel by the hub's own matcher. The phone grid is handed the
    // same list.
    val liveScores by viewModel.liveScores.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isImportingGuide by viewModel.isImportingGuide.collectAsStateWithLifecycle()
    val guideImport by viewModel.guideImport.collectAsStateWithLifecycle()
    val guideStatus by viewModel.guideStatus.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val guideError by viewModel.guideError.collectAsStateWithLifecycle()
    val playlistUrl by viewModel.playlistUrl.collectAsStateWithLifecycle()
    val epgUrl by viewModel.epgUrl.collectAsStateWithLifecycle()
    val suggestedEpgUrl by viewModel.suggestedEpgUrl.collectAsStateWithLifecycle()
    val playlistName by viewModel.playlistName.collectAsStateWithLifecycle()
    val extraPlaylistUrls by viewModel.extraPlaylistUrls.collectAsStateWithLifecycle()
    val extraEpgUrls by viewModel.extraEpgUrls.collectAsStateWithLifecycle()
    val xumoGuideApplied by viewModel.xumoGuideApplied.collectAsStateWithLifecycle()
    // Batch C: draft fields, per-source state, and Free TV repair state.
    val draftPlaylistUrl by viewModel.draftPlaylistUrl.collectAsStateWithLifecycle()
    val draftEpgUrl by viewModel.draftEpgUrl.collectAsStateWithLifecycle()
    val draftPlaylistName by viewModel.draftPlaylistName.collectAsStateWithLifecycle()
    val draftExtraPlaylistUrls by viewModel.draftExtraPlaylistUrls.collectAsStateWithLifecycle()
    val draftExtraEpgUrls by viewModel.draftExtraEpgUrls.collectAsStateWithLifecycle()
    val draftDirty by viewModel.draftDirty.collectAsStateWithLifecycle()
    val draftWarning by viewModel.draftWarning.collectAsStateWithLifecycle()
    val disabledSourceUrls by viewModel.disabledSourceUrls.collectAsStateWithLifecycle()
    val sourceOrder by viewModel.sourceOrder.collectAsStateWithLifecycle()
    val extraPlaylistFailures by viewModel.extraPlaylistFailures.collectAsStateWithLifecycle()
    val freeLineupRepair by viewModel.freeLineupRepair.collectAsStateWithLifecycle()
    // The built-in free lineup: whether this profile has it, whether a tap is
    // still fetching it, and whether the last attempt failed (see FreeLineup).
    val freeLineupInstalled by viewModel.freeLineupInstalled.collectAsStateWithLifecycle()
    val freeLineupInstalling by viewModel.freeLineupInstalling.collectAsStateWithLifecycle()
    val freeLineupFailed by viewModel.freeLineupFailed.collectAsStateWithLifecycle()
    // A2: the pending setup undo (source removal / CLEAR / Free Remove).
    val pendingUndo by viewModel.pendingUndo.collectAsStateWithLifecycle()
    // F6: per-profile channel overrides for the override manager.
    val channelOverrides by viewModel.channelOverrides.collectAsStateWithLifecycle()

    val channelListState = rememberLazyListState()
    // The guide's own frame line, in the same shape the phone's Guide writes
    // (label "guide"): a fling down a long lineup is the other gesture these
    // pastes were silent about (2026-11-17). The per-channel focus and the EPG
    // grid are untouched - this measures the list, not a new metric.
    TrackScrollFrames(label = "guide", state = channelListState)
    val firstChannelFocusRequester = remember { FocusRequester() }
    val gridEmptyFocusRequester = remember { FocusRequester() }
    // The channel LIST's own requester. Unlike a row's, this node outlives a
    // group change: a row is keyed by channel, so a new group destroys the row
    // that had focus and recreates its requester with it.
    val channelListFocusRequester = remember { FocusRequester() }
    val allTabFocusRequester = remember { FocusRequester() }
    val groupChipFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val latestOnPlayChannel by rememberUpdatedState(onPlayChannel)
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    // Per-profile scoping: favorites/hidden groups belong to the active
    // profile's playlist (a different profile can stream a different M3U,
    // so channel IDs are not interchangeable). Also re-keyed on the active
    // profile so a switch reloads the incoming profile's sets.
    val activeProfileId by com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsStateWithLifecycle()
    val allProfiles by com.kennyb1201.kbstream.data.sync.ProfileManager
        .profiles.collectAsStateWithLifecycle()
    val sharedPlaylistOffer by GuideSetupRequest.sharedPlaylist
        .collectAsStateWithLifecycle()
    // A2: the whole playlist/EPG setup surface is locked on a kids profile.
    val guideSetupLocked = activeProfileId?.kidsMaxAge != null
    val allGroupLabel = stringResource(R.string.guide_group_all)
    val recentGroupLabel = stringResource(R.string.guide_group_recent)
    val favoritesGroupLabel = stringResource(R.string.guide_group_favorites)
    val ungroupedGroupLabel = stringResource(R.string.guide_group_ungrouped)
    val freeTvDisplayName = stringResource(R.string.guide_free_tv_name)
    if (!guideSetupLocked) {
        suggestedEpgUrl?.let { url ->
            HeaderEpgTrustDialog(
                url = url,
                onAdd = { viewModel.acceptSuggestedEpg() },
                onNotNow = { viewModel.declineSuggestedEpg() }
            )
        }
    }
    val guidePreferences = remember(appContext, activeProfileId) {
        Prefs.file(appContext, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(appContext, "iptv_guide_preferences"))
    }
    var favorites by remember(activeProfileId) {
        mutableStateOf(guidePreferences.getStringSet("favorites", emptySet())?.toSet().orEmpty())
    }
    // F1: manual favorite order, synced per profile.
    var favoriteOrder by remember(activeProfileId) {
        mutableStateOf(GuideSelectionStore.favoriteOrder(guidePreferences))
    }
    
    var hiddenGroups by remember(activeProfileId) {
        mutableStateOf(
            IptvGroupIdentity.canonicalSet(
                guidePreferences.getStringSet("hidden_groups", emptySet()).orEmpty()
            )
        )
    }

    /**
     * The saved group order (F2k-g + Batch D5 sync): per-group newest-wins
     * state with tombstones, applied by [applyGroupOrder] to the very `groups`
     * list both views read. It reorders playlist groups only; All, Recent and
     * Favorites are pinned.
     */
    var groupOrder by remember(activeProfileId) {
        mutableStateOf(
            IptvGroupOrderSync.decode(
                guidePreferences.getString(IptvGroupOrderSync.STATE_KEY, null)
            )?.let(IptvGroupOrderSync::applyOrder)
                ?: decodeGroupOrder(guidePreferences.getString("group_order", null))
        )
    }

    fun saveGroupOrder(next: List<String>) {
        if (next == groupOrder) return
        groupOrder = next
        val previousState = IptvGroupOrderSync.readState(guidePreferences)
        val nextState = IptvGroupOrderSync.fromOrder(
            next,
            System.currentTimeMillis(),
            previousState
        )
        guidePreferences.edit()
            .putString("group_order", encodeGroupOrder(next))
            .putString(IptvGroupOrderSync.STATE_KEY, IptvGroupOrderSync.encode(nextState))
            .apply()
        SupabaseSync.enqueuePrefs(
            appContext,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_IPTV,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildIptv(appContext)
        )
    }

    /**
     * Which view the guide draws (D0/D1). Per profile, and the television opens
     * on the grid when this profile has never picked one - the D-pad guide is
     * the timeline here. A stored choice always wins, so a viewer who opens this
     * screen every day keeps the shape they left it in.
     */
    var guideView by remember(activeProfileId, overlayMode) {
        mutableStateOf(
            if (overlayMode) {
                // F3: the player overlay is always the grid; the list is not a
                // second surface over live video.
                GuideViewMode.GRID
            } else {
                GuideViewMode.fromPref(
                    guidePreferences.getString("guide_view", null),
                    // F1b: the television opens on the grid - a D-pad guide with a
                    // timeline is what the whole screen is built around, and the
                    // list is the fallback a viewer picks from the toggle. A stored
                    // choice, either way, still wins (F1c).
                    default = GuideViewMode.GRID,
                )
            }
        )
    }
    // F3a: the shared ESPN score poll runs while - and only while - the grid is
    // the body on screen. Leaving it, or toggling back to the list, stops it: the
    // list has no cells to draw a score on. Ref-counted in the feed, so the phone
    // grid joining the same poll does not start a second one.
    DisposableEffect(guideView) {
        if (guideView == GuideViewMode.GRID) viewModel.startLiveScores()
        onDispose { if (guideView == GuideViewMode.GRID) viewModel.stopLiveScores() }
    }
    // F1a/F1f: the grid's groups sidebar hides while focus is in the grid, and
    // the header names the current group while it is hidden. Owned here (not
    // inside the grid) so the header can read it and so switching to the list
    // and back does not leave it hidden with no way to see the title.
    var gridSidebarVisible by remember(activeProfileId, overlayMode) {
        mutableStateOf(!overlayMode)
    }
    // Bumped by the header's Down, so the grid can return focus to the home it
    // left (F1e).
    var gridReturnFocusSignal by remember { mutableStateOf(0) }
    // Bumped whenever one of the header's buttons TAKES focus while the grid is
    // the body. The grid reads it as an unexpected gain and reclaims the home it
    // was on, unless it was the grid itself that sent focus up (see
    // GuideGridView's headerHandoff).
    //
    // Why this exists (2026-12-05 field report: "scrolling through the guide
    // cells I'm still losing focus to the top grid / eye / sports / search
    // button"): the guide's header is the FIRST focusable subtree in the screen,
    // so any focus pass that has to pick a node - a focused cell disposed under
    // a scroll, a handoff that gave up, the framework restarting focus - lands
    // on the toggle at the head of the header row. Down from there comes back
    // (HEADER-TRAP), but Up out of a mid-grid row into the header is not where a
    // viewer scrolling cells meant to go, and the header is where they ended up.
    var gridHeaderFocusSignal by remember { mutableStateOf(0) }
    /**
     * ENTRY-FOCUS F1a: armed when the guide is opened straight onto the grid,
     * consumed by the grid's own grab.
     *
     * The list has had an 8-frame entry grab for a while; the grid had none, so
     * a guide that opened on the persisted grid view started with focus nowhere
     * and every D-pad press fell on no handler at all, while a list->grid toggle
     * worked (focus was on the toggle it pressed).
     *
     * The flag lives here rather than in the grid because the grid is composed
     * and disposed by the view toggle: an entry effect in there would arm on
     * every toggle (F2a) and fight the header path that already works.
     */
    var gridEntryFocusArmed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Composition is over - this is the screen's first effect - so this is
        // where `compose` is stamped (spec 2026-11-15, guide grid entry F1).
        // The leg itself ends at the first window answer that carries programs,
        // in IptvViewModel; the clock started in the body above. The list view
        // marks it too - the grid is what the spec is about, but an entry that
        // opens on the list and is toggled to the grid is still one entry.
        com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markComposeElapsed()
        // F2c: coming back from a player is not guide entry. The marker is
        // consumed either way, so a stale one cannot disarm a later entry.
        val fromPlayback = viewModel.consumeGuidePlaybackReturn()
        // F2a: on a list->grid toggle this screen is already composed, so this
        // effect never runs for it - focus stays on the header toggle and DOWN
        // lands through the header return, exactly as it does today.
        if (guideView == GuideViewMode.GRID && !fromPlayback) gridEntryFocusArmed = true
        // F3a: the decision itself, once per guide open. Without it a grab that
        // never armed is indistinguishable from one that armed and exhausted -
        // the fork the first-enter repro needs named. The list path arms
        // nothing and is not playback, so it stays silent: the list has its own
        // grab and this line is about the grid's.
        if (fromPlayback) {
            GuideTrace.note("guide entry skipped fromPlayback=true")
        } else if (guideView == GuideViewMode.GRID) {
            GuideTrace.note("guide entry armed view=GRID")
            if (overlayMode) GuideTrace.note("guide entry armed view=GRID overlay=true")
        }
    }
    // F4a: nothing reads the grid's span any more - it is fixed at
    // [GRID_SPAN_HOURS] - so the old per-profile zoom key is cleared once on
    // open, per profile, rather than left in the store for a future read to
    // find and misread.
    LaunchedEffect(activeProfileId) {
        guidePreferences.edit().remove("grid_window_hours").apply()
    }
    /**
     * The grid's corner preview (F13d): on by default, per profile and
     * device-local. Grid view only - the list has no preview to show.
     */
    var gridPreviewEnabled by remember(activeProfileId) {
        mutableStateOf(guidePreferences.getBoolean("grid_preview", true))
    }
    // G5: the preview starts muted so entering or tapping the guide never
    // blasts audio. The viewer opts in with the header mute control.
    var gridPreviewMuted by remember(activeProfileId) {
        mutableStateOf(guidePreferences.getBoolean("grid_preview_muted", true))
    }
    val viewToggleFocusRequester = remember { FocusRequester() }

    // Recently-played channels: a queue of channel keys updated on PLAY
    // (not mere focus), newest first, capped at 8. Rendered as a
    // "RECENT" group at the front of the groups strip.
    var recentChannelKeys by remember(activeProfileId) {
        // F2: the shared store reads the synced order state, then the ordered
        // string (old install), then the legacy unordered set once.
        mutableStateOf(GuideSelectionStore.recents(guidePreferences))
    }

    // Hidden groups and favorites are also written by the sync applier. Without
    // a listener the screen keeps the set it composed with, so a synced hide
    // never appears — and the next local edit saves that stale set back, which
    // reverts the cloud copy for the other devices too. The listener fires on
    // whichever thread wrote the value (the applier runs off the main one), so
    // the state update is posted to the main thread.
    DisposableEffect(guidePreferences) {
        val main = Handler(Looper.getMainLooper())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "hidden_groups" -> main.post {
                    hiddenGroups = IptvGroupIdentity.canonicalSet(
                        guidePreferences
                            .getStringSet("hidden_groups", emptySet())?.toSet().orEmpty()
                    )
                }
                "favorites" -> main.post {
                    favorites = guidePreferences
                        .getStringSet("favorites", emptySet())?.toSet().orEmpty()
                }
                IptvGroupOrderSync.STATE_KEY, "group_order" -> main.post {
                    groupOrder = IptvGroupOrderSync.decode(
                        guidePreferences.getString(IptvGroupOrderSync.STATE_KEY, null)
                    )?.let(IptvGroupOrderSync::applyOrder)
                        ?: decodeGroupOrder(guidePreferences.getString("group_order", null))
                }
                IptvOrderedSync.FAVORITE_ORDER_STATE_KEY,
                IptvOrderedSync.FAVORITE_ORDER_LEGACY_KEY -> main.post {
                    favoriteOrder = GuideSelectionStore.favoriteOrder(guidePreferences)
                }
                IptvOrderedSync.RECENT_ORDER_STATE_KEY,
                GuideSelectionStore.RECENTS_KEY,
                GuideSelectionStore.RECENTS_LEGACY_SET_KEY -> main.post {
                    recentChannelKeys = GuideSelectionStore.recents(guidePreferences)
                }
            }
        }
        guidePreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { guidePreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var menuItem by remember { mutableStateOf<IptvChannelWithEpg?>(null) }
    // Catch-up (DVR): long-press a channel → CATCH-UP TV. The channel is
    // held here while the program list dialog is up; programs stream in
    // from the ViewModel (empty until the provider answers).
    var catchupChannel by remember { mutableStateOf<IptvChannelWithEpg?>(null) }
    val catchupPrograms by viewModel.catchupPrograms.collectAsStateWithLifecycle()
    val catchupLoading by viewModel.catchupLoading.collectAsStateWithLifecycle()
    // A failed catch-up read is not "no DVR history": the dialog prints this
    // instead of the import advice (see IptvViewModel.catchupError).
    val catchupError by viewModel.catchupError.collectAsStateWithLifecycle()

    // Program reminders: set from the channel menu ("REMIND ME: <next>") and
    // from a program search hit (a hit that has not started yet arms one, so
    // the press delivers the program the row names - see [programHitPress]).
    // A poller fires an in-guide banner when a reminder's program starts;
    // WATCH NOW zaps via the same path as a normal channel click.
    var reminders by remember(activeProfileId) {
        mutableStateOf(IptvReminderStore.load(guidePreferences))
    }
    var reminderBanner by remember { mutableStateOf<IptvReminderStore.Reminder?>(null) }

    /**
     * Arms or disarms ONE program's reminder, wherever it was asked for.
     *
     * The channel menu and a program search hit are two doors onto the same
     * record and the same worker alert, so they go through one function: a
     * second copy is how the search hit would have armed a reminder that the
     * menu could not remove (or the reverse). The store key is channel + start,
     * the pair the background worker reads.
     */
    fun toggleProgramReminder(
        channelId: String,
        channelName: String,
        logoUrl: String?,
        programTitle: String,
        startUtcMillis: Long,
        endUtcMillis: Long
    ) {
        val reminderKey = ReminderRules.reminderKey(channelId, startUtcMillis)
        if (IptvReminderStore.has(guidePreferences, channelId, startUtcMillis)) {
            IptvReminderStore.remove(guidePreferences, channelId, startUtcMillis)
            // Drop the armed alert too, or the reminder the user just canceled
            // still buzzes.
            ReminderWorker.cancel(appContext, reminderKey)
        } else {
            IptvReminderStore.add(
                guidePreferences,
                IptvReminderStore.Reminder(
                    channelId = channelId,
                    channelName = channelName,
                    logoUrl = logoUrl,
                    programTitle = programTitle,
                    startUtcMillis = startUtcMillis,
                    endUtcMillis = endUtcMillis
                )
            )
            // Arm the alert at the program's start: the guide's own banner only
            // exists while the guide is on screen, so without this a reminder
            // fires only if you happen to be sitting in the guide at that
            // moment.
            // The same gate the startup re-arm uses (audit 2026-12-10), not a
            // bare "has it started?": a program that already ended has nothing to
            // announce either, and the phone's copy of this screen armed both.
            if (
                WorkPolicies.shouldArmReminder(
                    startUtcMillis,
                    endUtcMillis,
                    System.currentTimeMillis()
                )
            ) {
                ReminderWorker.arm(appContext, reminderKey, startUtcMillis)
            }
        }
        reminders = IptvReminderStore.load(guidePreferences)
    }

    // Every armed reminder, by the same key the worker uses - the search hits
    // read it to show "Reminder set" instead of "set a reminder".
    val reminderKeys = remember(reminders) {
        reminders.mapTo(HashSet()) {
            ReminderRules.reminderKey(it.channelId, it.startUtcMillis)
        }
    }
    LaunchedEffect(reminders) {
        while (true) {
            delay(15_000)
            val now = System.currentTimeMillis()
            if (reminderBanner == null) {
                reminderBanner = reminders.firstOrNull {
                    it.startUtcMillis in 1..now && now < it.endUtcMillis
                }
            }
            // Prune reminders whose program ended more than 10 minutes ago.
            val staleCutoff = now - 10 * 60_000L
            if (reminders.any { it.endUtcMillis in 1..staleCutoff }) {
                reminders.filter { it.endUtcMillis in 1..staleCutoff }.forEach { stale ->
                    IptvReminderStore.remove(guidePreferences, stale.channelId, stale.startUtcMillis)
                }
                reminders = reminders.filter { it.endUtcMillis > staleCutoff }
            }
        }
    }
    
    var moveFocusToChannelList by remember { mutableStateOf(false) }

    // Channel search: D-pad SEARCH/MENU (or the header button) opens a
    // text overlay that filters the channel list live.
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    // The search field's editing session, reported by the field itself (see
    // KBTextField.onEditingChanged), plus the moment it last changed.
    //
    // This is what keeps a Back from taking the RESULTS with the keyboard on
    // Fire TV: Fire OS closes its keyboard AND hands the app the press, so the
    // press arrived here as "close the overlay" and one Back ate both the
    // keyboard and the list the viewer had just searched for. On Google TV the
    // leanback IME swallows Back, which is why the same press there was always
    // harmless (see searchBackClosesKeyboard).
    var searchInputEditing by remember(showSearch) { mutableStateOf(false) }
    var searchInputChangedAt by remember(showSearch) { mutableStateOf(0L) }
    // Hung on the search field to end its session when this screen decides a
    // Back belonged to the keyboard (see KBTextField.endEditingSignal).
    var searchEndEditingSignal by remember(showSearch) { mutableStateOf(0) }
    // The focus of the window that HOSTS the search overlay, and the moments it
    // was lost / won back while that overlay was up.
    //
    // It must be the overlay's own window, not this activity's: the overlay is a
    // Dialog, i.e. a window of its own, so this activity's window is unfocused
    // for as long as the dialog shows. Reading the activity's focus here made
    // "the window is not focused" true for the whole session, so every Back -
    // and CLOSE, which goes through the same decision - was read as the
    // keyboard's and only ended an editing session that was already over: the
    // overlay could not be closed at all (reported 2026-10-30). The dialog
    // reports its own focus instead (see ChannelSearchDialog), which is true
    // while the overlay is up and false exactly while another window - the TV
    // keyboard - holds it.
    //
    // On Fire TV the keyboard is a separate window that takes window focus, so
    // the only trace of it the app can observe is the focus leaving and coming
    // back (there are no IME insets for it). The field's editing session is
    // exactly the signal that proves unreliable here: Done moves focus to the
    // results, or a blur ends the session, long before the keyboard closes -
    // and then the viewer's Back to close the keyboard looks like the viewer's
    // Back to close the results. Arming on "lost while the search is up" rather
    // than on editing keeps the two apart (see searchBackBelongsToKeyboard).
    var searchWindowFocused by remember(showSearch) { mutableStateOf(true) }
    // Whether the overlay's window has actually held the focus in this session.
    // A loss only counts after that: the frame or two before a Dialog's window
    // takes the focus also report "not focused", and arming on that would read
    // the first Back of a freshly opened overlay as a phantom keyboard echo
    // (the overlay would then need a second press to close - the same complaint
    // this fix answers, one second long instead of forever).
    var searchWindowHeld by remember(showSearch) { mutableStateOf(false) }
    // Keyed on the overlay as well: the loss now SURVIVES the press that closed
    // the keyboard (see handleSearchBack), so a loss left over from one session
    // must not outlive it and eat the next session's first Back.
    var windowLostAt by remember(showSearch) { mutableStateOf(0L) }      // 0 = never
    var windowRefocusedAt by remember(showSearch) { mutableStateOf(0L) } // 0 = never
    LaunchedEffect(searchWindowFocused, showSearch) {
        if (!showSearch) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (searchWindowFocused) searchWindowHeld = true
        when {
            !searchWindowFocused && searchWindowHeld && windowLostAt == 0L ->
                windowLostAt = now
            searchWindowFocused && windowLostAt != 0L -> {
                windowRefocusedAt = now
                // The keyboard window is gone, so the IME is no longer
                // connected: this is the moment a session that outlived it can
                // end. It must not end earlier - the Fire TV press that closes
                // the keyboard arrives while the keyboard is still connected,
                // and a read-only field under a live IME is a blank bar that
                // swallows typing (reported 2026-11-27). Ending the session
                // here is what keeps one Back to "close the keyboard" and the
                // viewer's next press to "close the overlay".
                //
                // The stamps are cleared so this refocus cannot in turn be read
                // as a keyboard echo by that next press.
                if (searchInputEditing) {
                    searchEndEditingSignal += 1
                    windowLostAt = 0L
                    windowRefocusedAt = 0L
                }
            }
        }
    }

    // Last-viewed persistence: reopening the guide drops you back on the
    // group/channel you were on instead of "All" + top of the list. The
    // pending* fields are consumed once by the membership effect below the
    // moment the restored channel's list content first exists.
    val savedGroup = remember(activeProfileId) {
        guidePreferences.getString("last_group", null)
    }
    val savedChannelKey = remember(activeProfileId) {
        guidePreferences.getString("last_channel", null)
    }
    var pendingChannelKey by remember(activeProfileId) { mutableStateOf<String?>(savedChannelKey) }
    var pendingFocusChannel by remember(activeProfileId) { mutableStateOf(!savedChannelKey.isNullOrBlank()) }
    var membershipBump by remember { mutableStateOf(0) }
    var digitEntry by remember { mutableStateOf("") }
    // Set when Up is pressed from the channel list's top row. The
    // Up-handler can't focus the group chip directly because the chip may
    // not be composed yet (outside the LazyRow viewport -> no requester);
    // the pendingGroupChipFocus effect consumes this after the chips row
    // has snapped to the selected group and the chip exists.
    var pendingGroupChipFocus by remember { mutableStateOf(false) }
    /**
     * One entry per Up that should leave the chips row for the header buttons
     * (2026-12-06).
     *
     * The chips row only ever handled DOWN, so Up from it was left to the
     * default spatial search: from a chip at the far left, with the header's
     * buttons at the far right, that search is allowed to find nothing - and the
     * press is then simply dead. The field report is exactly that ("hard to get
     * focus up to the top buttons ... it fights me"). It is a counter, not a
     * flag, so a second press during the retry asks again instead of vanishing;
     * the ask itself is retried across frames like every other focus handoff on
     * this screen, because the header toggle's node is briefly unattached while
     * the screen re-lays out.
     */
    var headerFocusAsks by remember { mutableStateOf(0) }
    val channelRowFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    /**
     * Up out of the chips row: ask the header's toggle for focus (2026-12-06).
     *
     * Synchronous first, so a press that works does not cost a frame; only a miss
     * raises [headerFocusAsks], which the effect below retries across frames.
     */
    fun askHeaderFocus() {
        if (runCatching { viewToggleFocusRequester.requestFocus() }.getOrDefault(false)) return
        headerFocusAsks += 1
    }

    fun channelKey(item: IptvChannelWithEpg): String =
        item.channel.id.ifBlank { item.channel.streamUrl }
    fun favoriteKey(item: IptvChannelWithEpg): String = channelKey(item)
    fun saveSet(key: String, values: Set<String>) {
        val before = guidePreferences.getStringSet(key, emptySet()).orEmpty().toSet()
        // Batch D2: one prefs write (set + per-item timestamps together) and
        // one sync enqueue, however many groups/channels the edit touched.
        val times = com.kennyb1201.kbstream.data.sync.IptvSelectionSync
            .readTimes(guidePreferences, key)
            .toMutableMap()
        val now = System.currentTimeMillis()
        ((before - values) + (values - before)).forEach { touched -> times[touched] = now }
        guidePreferences.edit()
            .putStringSet(key, values)
            .putString(
                com.kennyb1201.kbstream.data.sync.IptvSelectionSync.metaKey(key),
                com.kennyb1201.kbstream.data.sync.IptvSelectionSync.encodeTimes(times)
            )
            .apply()
        // Sync push: favorites and hidden groups must cross devices. Only
        // these two ride saveSet (recents write directly), so enqueue the
        // fresh IPTV payload — a no-op outbox entry when signed out.
        SupabaseSync.enqueuePrefs(
            appContext,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_IPTV,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildIptv(appContext)
        )
    }
    fun withFavoriteFlag(item: IptvChannelWithEpg): IptvChannelWithEpg =
        item.copy(isFavorite = favoriteKey(item) in favorites)

    // ── F1/F2: favorite order + recents shared store ────────────────────
    fun saveFavoriteOrder(next: List<String>) {
        val previous = favoriteOrder
        if (next == previous) return
        favoriteOrder = next
        GuideSelectionStore.writeFavoriteOrder(guidePreferences, appContext, previous, next)
    }
    fun toggleFavoriteKey(key: String) {
        val wasFavorite = key in favorites
        favorites = if (wasFavorite) favorites - key else favorites + key
        saveSet("favorites", favorites)
        saveFavoriteOrder(
            if (wasFavorite) favoriteOrder.filterNot { it == key }
            else (favoriteOrder + key).distinct()
        )
    }
    fun saveRecents(next: List<String>) {
        if (next == recentChannelKeys) return
        recentChannelKeys = next
        GuideSelectionStore.saveRecents(guidePreferences, appContext, next)
    }
    fun recordRecentChannel(key: String) {
        saveRecents(GuideSelectionStore.nextRecents(recentChannelKeys, key))
    }

    val unhiddenChannels = remember(visibleChannels, hiddenGroups) {
        visibleChannels.filter { item ->
            // Batch D4: hidden groups are keyed by canonical identity, so
            // hiding Sports also hides SPORTS and vice versa.
            IptvGroupIdentity.identity(item.channel.groupTitle) !in hiddenGroups
        }
    }
    val hiddenChannelIds by viewModel.hiddenChannelIds.collectAsStateWithLifecycle()

    // A2: hidden-state undo (bulk hide, Hide All, Show All), with the same
    // 8 s window as the setup undo. Leaving the profile discards it.
    var hiddenUndo by remember(activeProfileId) { mutableStateOf<GuideHiddenUndo?>(null) }
    var hiddenUndoCounter by remember { mutableLongStateOf(0L) }
    fun rememberHiddenUndo() {
        hiddenUndo = GuideHiddenUndo(
            id = ++hiddenUndoCounter,
            hiddenGroups = hiddenGroups,
            hiddenChannels = hiddenChannelIds
        )
    }
    fun undoHidden() {
        val snapshot = hiddenUndo ?: return
        hiddenUndo = null
        hiddenGroups = snapshot.hiddenGroups
        saveSet("hidden_groups", hiddenGroups)
        viewModel.restoreHiddenChannels(snapshot.hiddenChannels)
    }
    LaunchedEffect(hiddenUndo?.id) {
        val snapshot = hiddenUndo ?: return@LaunchedEffect
        delay(IptvUndoRules.WINDOW_MS)
        if (hiddenUndo?.id == snapshot.id) hiddenUndo = null
    }
    // A2: destructive setup confirmation. Reset on profile switch.
    var setupConfirm by remember(activeProfileId) { mutableStateOf<GuideSetupConfirm?>(null) }

    // F1/F2: clear-all undo for the favorites and recents managers (8 s window).
    var collectionUndo by remember(activeProfileId) { mutableStateOf<GuideCollectionUndo?>(null) }
    var collectionUndoCounter by remember { mutableLongStateOf(0L) }
    fun rememberCollectionUndo(undo: (Long) -> GuideCollectionUndo) {
        collectionUndo = undo(++collectionUndoCounter)
    }
    fun undoCollection() {
        val snapshot = collectionUndo ?: return
        collectionUndo = null
        when (snapshot) {
            is GuideCollectionUndo.Favorites -> {
                favorites = snapshot.favorites
                saveSet("favorites", snapshot.favorites)
                saveFavoriteOrder(snapshot.order)
            }
            is GuideCollectionUndo.Recents -> saveRecents(snapshot.recents)
        }
    }
    LaunchedEffect(collectionUndo?.id) {
        val snapshot = collectionUndo ?: return@LaunchedEffect
        delay(IptvUndoRules.WINDOW_MS)
        if (collectionUndo?.id == snapshot.id) collectionUndo = null
    }

    // The membership of every group, built in ONE pass over the lineup. The
    // helper returns a LinkedHashMap on purpose: the sidebar takes its base
    // group order from the keys, so hash order would scramble playlist order.
    val channelsByGroup = remember(unhiddenChannels, favorites, recentChannelKeys, favoriteOrder) {
        buildGuideGroupMembership(
            channels = unhiddenChannels,
            favorites = favorites,
            recentChannelKeys = recentChannelKeys,
            channelKey = { channelKey(it) },
            favoriteOrder = favoriteOrder
        )
    }

    /** The visible channels of one group, exactly as the list below renders them. */
    fun groupChannels(label: String): List<IptvChannelWithEpg> = when {
        IptvGroupIdentity.identity(label) == IptvGroupIdentity.ALL_IDENTITY ->
            channelsByGroup[GRID_GROUP_ALL].orEmpty()
        else -> channelsByGroup[label]
            ?: channelsByGroup.entries.firstOrNull {
                IptvGroupIdentity.identity(it.key) == IptvGroupIdentity.identity(label)
            }?.value.orEmpty()
    }

    val groupCounts = remember(channelsByGroup) {
        channelsByGroup.mapValues { it.value.size }
    }

    // The group order is built from the membership map, not by scanning the
    // whole lineup a second time after building it (the scan used to normalize
    // every group title again just to collect the labels).
    val groups = remember(channelsByGroup, recentChannelKeys, groupOrder) {
        applyGroupOrder(
            buildList {
                add(GRID_GROUP_ALL)
                if (recentChannelKeys.isNotEmpty()) add(GRID_GROUP_RECENT)
                if ((groupCounts[GRID_GROUP_FAVORITES] ?: 0) > 0) {
                    add(GRID_GROUP_FAVORITES)
                }
                addAll(channelsByGroup.keys.filterNot { it in GRID_PINNED_GROUPS })
            },
            groupOrder
        )
    }

    // A5: every playlist group title, hidden ones included. Pruning and moves
    // use this full list so hiding a group never erases its saved place.
    val playlistGroupsAll = remember(playlist) {
        playlistGroupLabelsWithUngrouped(
            playlist?.channels.orEmpty().map { it.groupTitle }
        )
    }

    // A saved label that is no longer a playlist group (removed from the
    // playlist, or left by another profile) is pruned on read, never
    // accumulated (F2k-g). Hidden groups stay because they are in this list.
    LaunchedEffect(playlistGroupsAll, playlist) {
        if (playlist == null) return@LaunchedEffect
        val pruned = pruneGroupOrder(groupOrder, playlistGroupsAll)
        if (pruned != groupOrder) saveGroupOrder(pruned)
    }

    // C6: renamed/removed groups and stale favorite/recent keys prune to the
    // current playlist so counts stay honest and sync stops carrying ghosts.
    LaunchedEffect(playlist, hiddenGroups, favorites, recentChannelKeys) {
        val current = playlist ?: return@LaunchedEffect
        val liveGroups = current.channels.map { it.groupTitle.orEmpty() }
        val prunedHidden = GuideMembershipRules.pruneGroupLabels(hiddenGroups, liveGroups)
        if (prunedHidden != hiddenGroups) {
            hiddenGroups = prunedHidden
            saveSet("hidden_groups", prunedHidden)
        }
        val validKeys = current.channels.mapTo(HashSet()) { it.id.ifBlank { it.streamUrl } }
        val prunedFavorites = GuideMembershipRules.pruneKeys(favorites, validKeys)
        if (prunedFavorites != favorites) {
            favorites = prunedFavorites
            saveSet("favorites", prunedFavorites)
        }
        val prunedOrder = favoriteOrder.filter { it in validKeys }
        if (prunedOrder != favoriteOrder) saveFavoriteOrder(prunedOrder)
        val prunedRecent = GuideMembershipRules.pruneList(recentChannelKeys, validKeys)
        if (prunedRecent != recentChannelKeys) saveRecents(prunedRecent)
    }

    /**
     * The playlist groups in the order the dialog shows them, hidden ones
     * included. Moving one writes the whole order (an explicit overlay, not a
     * delta), so a group that is new to the playlist stays at the end until it
     * is moved.
     */
    fun orderedPlaylistGroups(): List<String> =
        orderedPlaylistGroupLabels(playlistGroupsAll, groupOrder)

    fun moveGroup(label: String, direction: Int) {
        if (IptvGroupIdentity.isPinned(label)) return
        val ordered = orderedPlaylistGroups()
        val index = ordered.indexOfFirst {
            IptvGroupIdentity.identity(it) == IptvGroupIdentity.identity(label)
        }
        if (index < 0) return
        saveGroupOrder(moveGroupOrder(ordered, index, direction))
    }

    val overlayPlayingItem = remember(unhiddenChannels, overlayPlayingChannelKey) {
        overlayPlayingChannelKey?.let { key ->
            unhiddenChannels.firstOrNull { channelKey(it) == key }
        }
    }
    val overlayInitialGroup = remember(overlayPlayingItem) {
        overlayPlayingItem?.channel?.groupTitle?.trim().orEmpty().ifBlank { "All" }
    }
    var selectedGroup by remember(activeProfileId, overlayMode) {
        mutableStateOf(
            if (overlayMode) overlayInitialGroup
            else savedGroup?.takeIf { it.isNotBlank() } ?: "All"
        )
    }
    // Batch D4: a saved group spelled with different case/whitespace lands on
    // the first-seen chip for the same identity.
    LaunchedEffect(groups) {
        val match = groups.firstOrNull {
            IptvGroupIdentity.identity(it) == IptvGroupIdentity.identity(selectedGroup)
        }
        if (match != null && match != selectedGroup) selectedGroup = match
    }

    val groupedChannels = remember(unhiddenChannels, selectedGroup, favorites, recentChannelKeys) {
        groupChannels(selectedGroup)
    }

    // F1/F2/F3: manager rows paint only visible channels - hiding a group or
    // channel drops it from Favorites/Recents while the stored state is kept,
    // so unhiding restores it at its manual position.
    val playlistItemsByKey = remember(unhiddenChannels) {
        val map = HashMap<String, IptvChannelWithEpg>(unhiddenChannels.size * 2)
        unhiddenChannels.forEach { item -> map[channelKey(item)] = item }
        map
    }
    val favoriteItems = remember(favorites, favoriteOrder, playlistItemsByKey) {
        GuideSelectionStore.orderedFavorites(
            favorites = favorites,
            order = favoriteOrder,
            lineupKeys = playlistItemsByKey.keys.toList()
        ).mapNotNull(playlistItemsByKey::get)
    }
    val recentItems = remember(recentChannelKeys, playlistItemsByKey) {
        recentChannelKeys.mapNotNull(playlistItemsByKey::get)
    }

    // Amended F1 (2026-12-16): an explicit single OK overrides last-watched for
    // this guide session. It writes NO recents and moves no selected channel or
    // remembered guide position; full-screen play clears it so guide re-entry
    // defaults to last-watched again.
    var previewChannelOverrideKey by remember(activeProfileId, overlayMode) {
        mutableStateOf<String?>(null)
    }
    LaunchedEffect(playerActive) {
        if (playerActive) previewChannelOverrideKey = null
    }

    // F13b: by default the preview plays the LAST channel watched - the head of
    // the recents queue the guide already keeps per profile - and not the
    // focused one, so moving around the grid never re-tunes it. Null when
    // nothing has been chosen yet, or when that channel is no longer in the
    // playlist.
    val gridPreviewChannel = remember(
        visibleChannels,
        recentChannelKeys,
        previewChannelOverrideKey,
        overlayMode
    ) {
        if (overlayMode) return@remember null
        val key = previewChannelOverrideKey ?: recentChannelKeys.firstOrNull()
            ?: return@remember null
        visibleChannels.firstOrNull { channelKey(it) == key }
    }

    // The grid's hard right edge: the newest program the guide has actually
    // imported (maxProgramEndForSource). Paging stops there and the grid draws
    // the empty state past it - it never invents a program to fill the axis
    // (D3). Null means the guide has none, which is the same answer.
    val guideScheduleEndMs by produceState<Long?>(null, playlist, guideImport) {
        value = viewModel.guideScheduleEndUtcMillis()
    }

    // Every configured guide source, primary first (the same list the lineup
    // flow matches against, see IptvViewModel.allEpgUrls). A channel's programs
    // are stored under whichever source matched it, and the in-player guide
    // queries per source - publishing only the primary is what left channels
    // matched in a secondary guide reading "No guide data" in the player while
    // this screen was fully populated.
    val guideSourceUrls = remember(epgUrl, extraEpgUrls) {
        (epgUrl.trim().takeIf(String::isNotEmpty)?.let(::listOf).orEmpty() +
            extraEpgUrls.split('\n', ';').mapNotNull { it.trim().takeIf(String::isNotEmpty) })
            .distinct()
    }

    // Publish EVERY browsable group as the zapping lineup, and the one being
    // browsed as the active one. UP/DOWN in the player walks the active group,
    // so the group you are in — and its ordering, how "Favorites"/"Recent" are
    // built included — is what changes channels; zapping across the whole
    // playlist was what made it uselessly long. The player's in-guide
    // LEFT/RIGHT switches between these groups (see the registry's
    // offsetGroup), so it has to know all of them, not just this one. The same
    // lineup resolves a typed channel number in the player, so both stay in
    // step by construction rather than by a second filtering rule.
    LaunchedEffect(
        selectedGroup,
        groupedChannels,
        groups,
        unhiddenChannels,
        favorites,
        favoriteOrder,
        recentChannelKeys,
        guideSourceUrls
    ) {
        // An empty list is always transient here (the lineup flow restarts
        // empty on resubscribe); publishing it would blank a lineup that is
        // still correct for the moment the user is playing from.
        if (groupedChannels.isEmpty()) return@LaunchedEffect

        // Building one descriptor per channel over 19k channels is real CPU
        // and allocation work (A1): it must happen off the main thread so the
        // sidebar and grid compose before this publication. One descriptor per
        // channel is shared by every group that contains it.
        val zapAtMs = android.os.SystemClock.elapsedRealtime()
        withContext(Dispatchers.Default) {
            val zapByChannelId = HashMap<String, LiveChannelZapRegistry.ZapChannel>()

            fun zapChannelOf(item: IptvChannelWithEpg): LiveChannelZapRegistry.ZapChannel =
                zapByChannelId.getOrPut(channelKey(item)) {
                    LiveChannelZapRegistry.ZapChannel(
                        channelId = channelKey(item),
                        name = item.channel.displayName.ifBlank { "Live Channel" },
                        streamUrl = item.channel.streamUrl,
                        logoUrl = item.channel.logoUrl ?: item.epgChannel?.iconUrl,
                        headers = item.channel.headers,
                        chno = item.channel.tvgChno?.trim()?.takeIf { it.isNotBlank() },
                        epgChannelId = item.epgChannel?.id,
                        epgUrl = guideSourceUrls.firstOrNull(),
                        epgUrls = guideSourceUrls,
                        tvgId = item.channel.tvgId,
                        tvgName = item.channel.tvgName,
                        providerChannelId = item.channel.providerChannelId
                    )
                }

            if (!isActive) return@withContext
            LiveChannelZapRegistry.setGroups(
                groups = groups.map { label ->
                    LiveChannelZapRegistry.ZapGroup(
                        label = label,
                        channels = groupChannels(label).map(::zapChannelOf)
                    )
                },
                selected = selectedGroup,
                // F4: typed numbers search the whole visible lineup.
                numberLineup = unhiddenChannels.map(::zapChannelOf)
            )
        }
        // How much of the entry this publication owns. Kept as its own stage
        // so a paste can still see the cost even though it no longer blocks
        // composition.
        com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markStage(
            "zap",
            android.os.SystemClock.elapsedRealtime() - zapAtMs
        )
    }

    // A reminder notification's tap asked for a specific channel; play it as
    // soon as the lineup can resolve it, exactly once (see PendingChannelTune
    // for why a channel that no longer exists just lands on the guide).
    LaunchedEffect(unhiddenChannels.size, activeProfileId) {
        if (unhiddenChannels.isEmpty()) return@LaunchedEffect
        val wanted = PendingChannelTune.consume() ?: return@LaunchedEffect
        val item = unhiddenChannels.firstOrNull { channelKey(it) == wanted }
            ?: return@LaunchedEffect
        // ENTRY-FOCUS F2c: this is a player handoff too, without a saved
        // position - mark it so the guide the viewer comes back to does not
        // grab entry focus.
        viewModel.noteGuideHandedOffToPlayer()
        latestOnPlayChannel?.invoke(item)
    }

    /**
     * Moves the selected group by [direction] and returns whether it actually
     * changed. Callers use the return value so a press at either end of the chip
     * row does not reset the channel list: the move no-ops at the boundary, and
     * the old unconditional focus jump then scrolled a list the user was reading
     * back to the top.
     */
    fun moveSelectedGroup(direction: Int): Boolean {
        if (groups.isEmpty()) return false

        val currentIndex = groups.indexOf(selectedGroup).takeIf { it >= 0 } ?: 0
        val newIndex = (currentIndex + direction).coerceIn(0, groups.lastIndex)

        if (newIndex == currentIndex) return false
        selectedGroup = groups[newIndex]
        return true
    }
    
    val groupedChannelIds = remember(groupedChannels) {
    groupedChannels.map { it.channel.id }
    }
    // The per-row FocusRequester map only grows: every row the guide has ever
    // composed leaves an entry, so a playlist reload / group change with new
    // keys leaked the old ones for the whole session. Keep only the channels
    // currently in the list being browsed.
    LaunchedEffect(groupedChannels) {
        val live = groupedChannels.mapTo(HashSet()) { item -> channelKey(item) }
        channelRowFocusRequesters.keys.retainAll(live)
    }
    // The group-chip requesters leak the same way: one remember(group) entry
    // per name the playlist ever carried. Keep only the browsable groups.
    LaunchedEffect(groups) {
        groupChipFocusRequesters.keys.retainAll(groups.toHashSet())
    }
    var selectedChannelId by remember(overlayMode, overlayPlayingItem) {
        mutableStateOf(if (overlayMode) overlayPlayingItem?.channel?.id else null)
    }
    // F3 (amended Batch F 2026-12-19): the overlay is an entry on every open
    // and follows a zap behind it: land in the playing channel's group, on its
    // CHANNEL COLUMN (not a program cell), sidebar collapsed, viewport anchored
    // at now by GuideGridView's entry effect. Re-arming here after a zap makes
    // the same entry rule run again on the new playing channel.
    LaunchedEffect(overlayMode, overlayPlayingChannelKey, overlayPlayingItem?.channel?.id) {
        if (!overlayMode) return@LaunchedEffect
        val item = overlayPlayingItem
        if (item != null) {
            val targetGroup = item.channel.groupTitle?.trim().orEmpty().ifBlank { "All" }
            if (targetGroup != selectedGroup) selectedGroup = targetGroup
            selectedChannelId = item.channel.id
        }
        gridSidebarVisible = false
        gridEntryFocusArmed = true
    }
    // Memoized: the index is asked for on every recomposition (the grid reads
    // it per row), and an O(n) scan of the whole channel list on each of them
    // is work the selection did not change. Recomputed only when the selection
    // or the list itself moves.
    val selectedChannelIndex = remember(selectedChannelId, groupedChannels) {
        groupedChannels.indexOfFirst { item ->
            item.channel.id == selectedChannelId
        }.takeIf { it >= 0 } ?: if (groupedChannels.isNotEmpty()) 0 else -1
    }
    val selectedChannel = groupedChannels.getOrNull(selectedChannelIndex)

    // If the restored/selected group no longer exists (playlist changed or
    // the group got hidden since last visit) fall back to "All" instead of
    // leaving an empty guide.
    LaunchedEffect(groups) {
        if (groups.isNotEmpty() && selectedGroup !in groups) selectedGroup = "All"
    }

    LaunchedEffect(selectedGroup) {
        guidePreferences.edit().putString("last_group", selectedGroup).apply()
    }

    LaunchedEffect(selectedChannelId) {
        val item = groupedChannels.firstOrNull { it.channel.id == selectedChannelId }
        if (item != null) {
            guidePreferences.edit().putString("last_channel", channelKey(item)).apply()
        }
    }

    // Persist the landing spot the moment a channel is played instead of
    // waiting for the selection effect above. The player is a separate screen,
    // so this guide — and its in-memory selection — is torn down while it is
    // up; a state effect can lose that race and then Back from the player
    // dropped the user at the top of the list rather than on the channel they
    // clicked. Group is saved with it so the restore lands in the same
    // group's lineup (and therefore the same channel order) too.
    fun rememberGuidePosition(item: IptvChannelWithEpg) {
        // ENTRY-FOCUS F2c: every way out of the guide into a live player passes
        // through here, so this is also where the return is marked - the grid's
        // entry grab must not fire on it (S4: the return path owns the
        // landing). Kept beside the position save because both describe the
        // same handoff.
        viewModel.noteGuideHandedOffToPlayer()
        guidePreferences.edit()
            .putString("last_group", selectedGroup)
            .putString("last_channel", channelKey(item))
            .apply()
    }

    fun resolveChannelNumber(entry: String) {
        if (entry.isBlank()) return
        // Through the player's own rule: it strips leading zeros, so typing
        // "07" for channel 7 works here exactly as it does in the player, and
        // the fallback (number with no tvg-chno anywhere) is the same one.
        val target = ChannelNumberEntry
            .target(unhiddenChannels.map { item -> item.channel.tvgChno }, entry)
            .let { index -> unhiddenChannels.getOrNull(index) }
            ?: return
        if (overlayMode) {
            // F3: typed channel number tunes directly behind the overlay, as
            // the old in-player guide did; the callback closes the overlay.
            latestOnPlayChannel?.invoke(target)
            return
        }
        pendingChannelKey = channelKey(target)
        pendingFocusChannel = true
        val targetGroup = target.channel.groupTitle?.trim().orEmpty().ifBlank { "All" }
        if (targetGroup != selectedGroup) selectedGroup = targetGroup
        membershipBump += 1
    }

    // The setup form never opens itself.
    //
    // It used to start open whenever the playlist was still unknown - the
    // ViewModel's playlist flow begins as null even for an install that has
    // one - so entering the guide showed the box for the frames between the
    // first composition and the cached restore. Worse, the flag outlived the
    // flash: when the playlist landed, `showSetup && playlist != null` drew the
    // whole form again as an OVERLAY on top of the freshly loaded guide, until
    // the effect further down cleared it a frame later. That is the box that
    // flashed on the way in.
    //
    // No-playlist does not need the flag: with a null playlist the inline
    // placement below IS the screen, and Back already treats it that way. The
    // flag now means only what its name says - the viewer asked for the panel.
    var showSetup by remember { mutableStateOf(false) }
    // G1: a panel the viewer opened over a loaded guide stays open across a
    // reload; no reload may eject the admin mid-edit. The inline no-playlist
    // hand-off still closes when its first lineup lands.
    var setupAdmin by remember { mutableStateOf(false) }
    var showHiddenManager by remember { mutableStateOf(false) }
    // F1/F2/F6: the favorites, recents and channel-override managers.
    var showFavoritesManager by remember(activeProfileId) { mutableStateOf(false) }
    var showRecentsManager by remember(activeProfileId) { mutableStateOf(false) }
    var showOverridesManager by remember(activeProfileId) { mutableStateOf(false) }
    // C1: leaving with a dirty draft offers Apply / Discard / Stay.
    var showDirtyLeave by remember { mutableStateOf(false) }
    var dirtyLeaveExit by remember { mutableStateOf(false) }
    LaunchedEffect(guideSetupLocked) {
        if (guideSetupLocked) {
            showSetup = false
            setupAdmin = false
            showHiddenManager = false
            showFavoritesManager = false
            showRecentsManager = false
            showOverridesManager = false
            GuideSetupRequest.clear()
        }
    }
    LaunchedEffect(
        guideView,
        groupedChannels.isEmpty(),
        showSearch,
        showHiddenManager,
        menuItem,
        showSetup,
        playlist
    ) {
        if (guideView == GuideViewMode.GRID && groupedChannels.isEmpty() &&
            !showSearch && !showHiddenManager && menuItem == null && !showSetup &&
            playlist != null
        ) {
            landFocusOn(gridEmptyFocusRequester)
        }
    }
    LaunchedEffect(overlayMode) {
        if (overlayMode) showSetup = false
    }
    val groupRowState = rememberLazyListState()

    val dismissSetup = {
        showSetup = false
    }
    val dismissSearch = {
        showSearch = false
        searchQuery = ""
    }

    /**
     * What a Back press does while the search overlay is up.
     *
     * [searchBackAction] answers it, and the two keyboard outcomes are told
     * apart on purpose: with the TV keyboard still connected the press only
     * closes it and the session must survive (ending it there is what left the
     * bar blank and deaf to typing, Fire Stick 2026-11-27), while a press with
     * the keyboard gone ends the session and keeps the query and the results.
     * Only once neither is true does the press close the overlay.
     *
     * Shared by the two places a Back can arrive: the guide's own root handler
     * (which sees the press when Fire OS does not give it to the keyboard) and
     * the dialog's onDismissRequest.
     */
    val handleSearchBack: () -> Unit = {
        val nowMs = System.currentTimeMillis()
        when (
            searchBackAction(
                editing = searchInputEditing,
                sinceEditingChangeMs = nowMs - searchInputChangedAt,
                windowLostAt = windowLostAt,
                windowRefocusedAt = windowRefocusedAt,
                // The overlay's window held the focus and then lost it: another
                // window is in front of it right now, which on this screen can
                // only be the TV keyboard. Deliberately not a bare "not
                // focused": a device that never reports the dialog as focused
                // would otherwise read every Back as the keyboard's, forever -
                // the trap this fixes.
                keyboardWindowUp = !searchWindowFocused && searchWindowHeld,
                nowMs = nowMs
            )
        ) {
            // The keyboard's press, keyboard still connected: it closed the IME
            // and nothing else. The session stays live so the field never goes
            // read-only underneath it; the refocus effect above ends it once
            // the close has actually landed.
            SearchBackAction.KeepKeyboardSession -> Unit
            // The keyboard's press with the keyboard gone: end the session,
            // keep the results. Clearing the stamps disarms the echo, so a fast
            // second Back - the viewer's exit - is not eaten as a second echo.
            SearchBackAction.EndKeyboardSession -> {
                searchEndEditingSignal += 1
                windowLostAt = 0L
                windowRefocusedAt = 0L
            }
            // The viewer's: close the overlay and clear the query.
            SearchBackAction.CloseSearch -> dismissSearch()
        }
    }

    // Back contract for the guide, in priority order:
    //  1. an open search overlay closes;
    //  2. with no playlist loaded the setup form IS the screen — there is
    //     nothing behind it to reveal, so Back must LEAVE the guide. It used
    //     to be handled by falling through to MainActivity, which only worked
    //     while nothing else consumed the press; that made this screen a
    //     one-way door whenever a focused field ate Back.
    //  3. the setup overlay over a loaded guide closes, staying put;
    //  4. anything else leaves the guide (the same place MainActivity routes
    //     Back to from the guide).
    //
    // Two entry points share this one decision:
    //  - the root key handler, which claims Back on the way DOWN the tree so no
    //    focused child can swallow it first (the setup form's own fields used
    //    to be able to);
    //  - the BackHandler, which covers the frames where nothing in the guide
    //    holds focus at all, so the key never reaches a key handler.
    val handleGuideBack: () -> Boolean = {
        when {
            showSearch -> {
                handleSearchBack()
                true
            }
            // Before a playlist exists the setup form IS this screen, so Back
            // is the only way out of it.
            playlist == null -> {
                if (draftDirty) {
                    dirtyLeaveExit = true
                    showDirtyLeave = true
                } else {
                    onBack()
                }
                true
            }
            // Playlist loaded: the form is an overlay over the guide, so Back
            // closes the overlay and stays here.
            showSetup -> {
                if (draftDirty) {
                    dirtyLeaveExit = false
                    showDirtyLeave = true
                } else {
                    dismissSetup()
                }
                true
            }
            else -> {
                onBack()
                true
            }
        }
    }
    BackHandler(enabled = overlayMode || showSearch || showSetup || playlist == null) {
        handleGuideBack()
    }

    // Live-filtered channel list for the search overlay: case-insensitive
    // contains on display name and channel number. Filtered off the main
    // thread: a 10k-channel playlist scanned on every keystroke was a visible
    // hitch, and the scan is pure so it has no business on the UI thread.
    val searchResults by produceState(
        initialValue = emptyList<IptvChannelWithEpg>(),
        searchQuery,
        unhiddenChannels
    ) {
        val q = searchQuery.trim()
        value = if (q.isBlank()) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                unhiddenChannels.filter { item ->
                    item.channel.displayName.contains(q, ignoreCase = true) ||
                        item.channel.name.contains(q, ignoreCase = true) ||
                        item.channel.tvgChno?.trim() == q
                }.take(40)
            }
        }
    }

    // Channel hits answer "what's on it?" before it is opened: the rows come
    // from the same guide lookup the grid uses, queued for the hits this query
    // produced (same per-request cap the grid's own rows use). A channel with
    // no rows yet simply keeps the group line it always had.
    val loadedGuideItems by viewModel.loadedGuideItems.collectAsStateWithLifecycle()
    LaunchedEffect(showSearch, searchResults) {
        if (!showSearch || searchResults.isEmpty()) return@LaunchedEffect
        viewModel.updateGuideChannels(
            searchResults.map { item -> channelKey(item) }
                .take(MAX_GUIDE_CHANNEL_REQUEST_SIZE)
        )
    }

    // EPG program hits for the same query ("what's on with X tonight").
    // The ViewModel debounces the query and searches the EPG table; here the
    // hits are mapped onto VISIBLE channels only, so a channel the user hid
    // cannot resurface through a program match.
    //
    // The epg-id -> channel map is built OFF the main thread (HD-P2-8): it
    // walks every visible channel, and a 10k-channel playlist paid that cost
    // during composition - on every recomposition, exactly when the results
    // were about to be drawn. Same shape as the channel filter above.
    val programSearchRows by viewModel.programSearchResults.collectAsStateWithLifecycle()
    val programSearchChannelIds by viewModel.programSearchChannelIds.collectAsStateWithLifecycle()
    LaunchedEffect(searchQuery, showSearch) {
        if (!showSearch) return@LaunchedEffect
        viewModel.searchPrograms(searchQuery)
    }
    val programSearchHits by produceState(
        initialValue = emptyList<GuideProgramHit>(),
        programSearchRows,
        programSearchChannelIds,
        unhiddenChannels
    ) {
        value = if (programSearchRows.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                // Keyed by the STORED program key, not the raw guide id. The
                // importer writes programmes under epgProgramChannelKey(id)
                // (trimmed, lowercased) while the channel row keeps the raw
                // spelling, so a mixed-case guide id ('ESPN.us') never matched
                // its own programs: the overlay said "no channels or programs
                // match" while those programmes sat in the database.
                val byEpgId = unhiddenChannels
                    .mapNotNull { item ->
                        item.epgChannel?.id?.let { id -> epgProgramChannelKey(id) to item }
                    }
                    .toMap()
                // D2: before the grid resolves a channel, fall back to the
                // stored-key -> playlist-channel map so the hit can still tune.
                val byChannelId = unhiddenChannels.associateBy { it.channel.id }
                programSearchRows
                    .mapNotNull { row ->
                        val item = byEpgId[row.channelId]
                            ?: programSearchChannelIds[row.channelId]
                                ?.let(byChannelId::get)
                            ?: return@mapNotNull null
                        GuideProgramHit(item, row)
                    }
                    .take(30)
            }
        }
    }

LaunchedEffect(defaultPlaylistUrl, defaultEpgUrl, defaultPlaylistName) {
    if (
        playlist == null &&
        !isLoading &&
        playlistUrl.isBlank() &&
        defaultPlaylistUrl.isNotBlank()
    ) {
        viewModel.onPlaylistUrlChanged(defaultPlaylistUrl)
        if (defaultEpgUrl.isNotBlank()) viewModel.onEpgUrlChanged(defaultEpgUrl)
        if (defaultPlaylistName.isNotBlank()) viewModel.onPlaylistNameChanged(defaultPlaylistName)
        viewModel.load()
        showSetup = false
    }
}

LaunchedEffect(showSetup) {
    if (!showSetup) setupAdmin = false
    else if (playlist != null) setupAdmin = true
}

LaunchedEffect(playlist) {
    if (playlist != null && !setupAdmin) showSetup = false
}

// H3: a Settings search row can ask for the setup panel once the lineup is up.
var guideSetupRequested by remember { mutableStateOf(GuideSetupRequest.consume()) }
LaunchedEffect(playlist, guideSetupLocked, guideSetupRequested) {
    if (playlist != null && guideSetupRequested) {
        if (!guideSetupLocked) showSetup = true
        GuideSetupRequest.clear()
        guideSetupRequested = false
    }
}

// The channel list as the guide last showed it, so a row that has gone can
// hand its place to the row that inherits it. Hiding a channel removes its row
// from the list being browsed, and "where it was" only exists in the list
// BEFORE the replacement landed here.
var previousGroupedChannels by remember {
    mutableStateOf<List<IptvChannelWithEpg>>(emptyList())
}

// The group the guide last settled on. It is what separates a GROUP change - a
// different lineup, where the first row is the only sensible answer - from the
// SAME group's list gaining or losing rows (a channel hidden, a playlist
// reload), where the row the viewer is on is still the row to be on. Read by
// the removal effect below (before the settle effect updates it) and by that
// effect itself.
var lastSettledGroup by remember(activeProfileId) { mutableStateOf(selectedGroup) }

LaunchedEffect(groupedChannels) {
    val previous = previousGroupedChannels
    previousGroupedChannels = groupedChannels

    // A different group is not a removal: the list is another lineup and its
    // selection belongs to the group switch. This is also what keeps a walk
    // along the chips row (each chip's focus selects its group) from pulling
    // focus down into the list.
    if (lastSettledGroup != selectedGroup) return@LaunchedEffect

    // Nothing is selected yet (first build), or the selection is still in the
    // list: no removed row to absorb, so leave the selection exactly alone.
    val goneId =
        selectedChannelId
            ?.takeIf { id -> groupedChannels.none { it.channel.id == id } }
            ?: return@LaunchedEffect

    val inherited =
        groupedChannels.getOrNull(
            inheritedChannelRowIndex(
                removedAt = previous.indexOfFirst { it.channel.id == goneId },
                newSize = groupedChannels.size
            ) ?: return@LaunchedEffect
        ) ?: return@LaunchedEffect

    // The hidden row's place is taken by its neighbour, in the same group. The
    // VIEWPORT is deliberately left alone: that row is where the removed one
    // was, so scrolling to it would be the very jump this exists to avoid -
    // D-pad focus only pulls the row in as far as it has to.
    selectedChannelId = inherited.channel.id

    // Focus left with the removed row (Compose has nothing to keep it on),
    // which is what dropped the viewer up onto the group chips row. Retry
    // across a few frames: the inherited row may not have been composed yet
    // when the list swapped, exactly like the restore-on-open path.
    val key = channelKey(inherited)
    var focused = false
    var attempts = 0
    while (!focused && attempts < 6) {
        // The viewer has asked for the chips row in the meantime (Up from the
        // list's top row): yielding is the whole point of that press, so stop
        // pulling focus back at them.
        if (pendingGroupChipFocus) return@LaunchedEffect
        awaitFrame()
        channelRowFocusRequesters[key]?.let { requester ->
            focused = runCatching { requester.requestFocus() }.getOrDefault(false)
        }
        attempts++
    }
}

// Scroll the chips row so `group`'s chip is fully on screen. Shared by the
// keep-in-view effect below and the Up-from-list focus effect: Up must not
// depend on a group change having scrolled the chip earlier.
// "Fully" matters: visibleItemsInfo also reports chips clipped to a sliver
// at the row edge, so an any-index check lets a highlighted chip sit mostly
// offscreen with an unreadable selection. A chip clipped by the end edge
// scrolls in by exactly the overflow (chip walks still slide minimally), a
// chip truly clipped by the start edge (or not composed at all) snaps flush,
// and a fully visible chip leaves the row alone. scrollToItem (not
// animateScrollToItem): an animated scroll is slow enough that the whole
// rail visibly flashes past intermediate chips on every group change, and
// during the animation the target chip is not yet composed, which the
// Up-from-list focus flow depends on.
suspend fun ensureGroupChipVisible(group: String) {
    val chipIndex = groups.indexOf(group)
    if (chipIndex < 0) return

    val layout = groupRowState.layoutInfo
    val info = layout.visibleItemsInfo.firstOrNull { it.index == chipIndex }
    // viewportStartOffset is negative while beforeContentPadding is
    // showing; a chip tucked under it is still fully on screen, so only
    // offsets beyond that count as clipped. viewportEndOffset is the
    // documented "not fully visible past this" bound (after padding).
    val startClipped = info == null || info.offset < layout.viewportStartOffset
    val endOverflow = info?.let { (it.offset + it.size) - layout.viewportEndOffset } ?: 0
    when {
        startClipped ->
            groupRowState.scrollToItem(chipIndex.coerceIn(0, groups.lastIndex))
        endOverflow > 0 ->
            groupRowState.dispatchRawDelta(endOverflow.toFloat())
    }
}

// Keep the selected group chip FULLY in view on every group change
// (left/right from the channel list, focus walks along the chips row,
// restores). See ensureGroupChipVisible for the clipping rules.
LaunchedEffect(selectedGroup, groups) {
    ensureGroupChipVisible(selectedGroup)
}

// Up from the channel list's top row: make sure the selected group's chip
// is on screen first (it may have been left off-screen without a group
// change -- see the onFocus note below), which also guarantees the chip is
// composed and its FocusRequester is live. Then grab focus, retrying across
// a few frames because scrollToItem + composition of the newly visible chip
// complete asynchronously. Consumes the flag whether or not it succeeds so
// a missing chip (group removed mid-flight) can't wedge the row.
// Up out of the chips row reaches the header buttons (2026-12-06). The press
// asks synchronously and raises [headerFocusAsks] only on a miss; this retries
// that miss, the same way every other focus handoff on this screen does. The
// header toggle is the row's own way in - the node the grid's Up-to-header lands
// on - so both views reach the same button.
LaunchedEffect(headerFocusAsks) {
    if (headerFocusAsks <= 0) return@LaunchedEffect
    var landed = false
    var attempts = 0
    while (!landed && attempts < 8) {
        awaitFrame()
        landed = runCatching { viewToggleFocusRequester.requestFocus() }
            .getOrDefault(false)
        attempts++
    }
    // The list has no reclaim, so this only names the outcome for the field log.
    GuideTrace.note(
        "list header focus asks=$headerFocusAsks attempts=$attempts landed=$landed"
    )
}

LaunchedEffect(pendingGroupChipFocus) {
    if (!pendingGroupChipFocus) return@LaunchedEffect
    ensureGroupChipVisible(selectedGroup)
    if (groups.indexOf(selectedGroup) < 0) {
        pendingGroupChipFocus = false
        return@LaunchedEffect
    }

    var focused = false
    var attempts = 0
    while (!focused && attempts < 8) {
        awaitFrame()
        val requester = groupChipFocusRequesters[selectedGroup]
        if (requester != null) {
            // requestFocus() reports success by its RETURN VALUE; runCatching's
            // isSuccess only ever means "no exception" (always true), so this
            // loop exited after one frame with focus still unmoved. Retry on
            // the real result, exactly as the field-focus grab below does.
            focused = runCatching { requester.requestFocus() }
                .getOrDefault(false)
        }
        attempts++
    }
    pendingGroupChipFocus = false
}

LaunchedEffect(channelListState, groupedChannelIds) {
    snapshotFlow {
        val visibleItems = channelListState.layoutInfo.visibleItemsInfo

        when {
            groupedChannelIds.isEmpty() -> emptyList()

            visibleItems.isEmpty() -> groupedChannelIds
                .take(MAX_GUIDE_CHANNEL_REQUEST_SIZE)

            else -> {
                val firstVisible = visibleItems.first().index
                val lastVisible = visibleItems.last().index

                val start = (firstVisible - GUIDE_PREFETCH_BEFORE_COUNT)
                    .coerceAtLeast(0)

                val endExclusive = (lastVisible + GUIDE_PREFETCH_AFTER_COUNT + 1)
                    .coerceAtMost(groupedChannelIds.size)

                groupedChannelIds
                    .subList(start, endExclusive)
                    .distinct()
                    .take(MAX_GUIDE_CHANNEL_REQUEST_SIZE)
            }
        }
    }
        .distinctUntilChanged()
        .debounce(400)
        .collectLatest { channelIds ->
            if (channelIds.isNotEmpty()) {
                viewModel.updateGuideChannels(channelIds)
            }
        }
}
  // Key on the channel membership itself rather than the list reference:
  // EPG data arriving while browsing rebuilds the channel objects (new list
  // instance every time), which used to re-fire this effect and yank the
  // channel list back to the top mid-scroll. Membership only changes when
  // the group content actually changes, so scrolling survives EPG updates.
  val groupedChannelMembership = remember(groupedChannels) {
    selectedGroup + "|" + groupedChannels.joinToString("|") { it.channel.id }
  }
  LaunchedEffect(groupedChannelMembership, membershipBump) {
    if (groupedChannels.isEmpty()) return@LaunchedEffect

    // A group switch swaps in a whole screenful of channels the guide window
    // has never covered, and the scroll-driven prefetch below is debounced
    // (400ms) to stop scroll churn from re-querying on every frame. Fine
    // while scrolling, but on a group change that debounce stacked on top of
    // the lineup query, so the new group sat there with no program data for
    // over a second. Queueing the incoming group's window here starts the
    // query on the first frame instead.
    viewModel.updateGuideChannels(
        groupedChannelIds.take(MAX_GUIDE_CHANNEL_REQUEST_SIZE)
    )

    // A pending channel key (restore-on-open or channel-number jump) wins
    // over the default "select first row" reset.
    val pending = pendingChannelKey
    pendingChannelKey = null
    val wasPendingFocus = pendingFocusChannel
    pendingFocusChannel = false

    val groupChanged = lastSettledGroup != selectedGroup
    lastSettledGroup = selectedGroup

    val target = pending?.let { key ->
        groupedChannels.firstOrNull { channelKey(it) == key }
    }

    // A membership change inside the same group keeps the row the viewer is
    // already on (the removal effect above has just handed a hidden row's
    // place to its neighbour). Resetting to the first row there is what
    // scrolled the list back to the top - and, with the focused row gone, sent
    // D-pad focus up into the group chips row.
    val keptId =
        if (target == null && !groupChanged) {
            selectedChannelId?.takeIf { id -> groupedChannels.any { it.channel.id == id } }
        } else {
            null
        }
    val targetId = target?.channel?.id
        ?: keptId
        ?: groupedChannels.firstOrNull()?.channel?.id
    selectedChannelId = targetId

    // Scroll only when something has to move: a pending jump (restore-on-open,
    // typed channel number) or a settle onto the first row. A kept selection is
    // NOT scrolled to - its row has shifted by at most the rows added or removed
    // above it, and re-seating it at the top of the viewport is the jump this
    // exists to avoid.
    if (keptId == null) {
        val targetIndex = groupedChannels.indexOfFirst { it.channel.id == targetId }
        channelListState.scrollToItem(if (targetIndex > 0) targetIndex else 0)
    }

    if (target != null && wasPendingFocus) {
        // The row for a distant restore is not composed yet: scrollToItem has
        // only queued it, so the FocusRequester map has no entry until a frame
        // (or a few) later. Look it up inside the retry loop instead of once
        // before it, otherwise a far restore always misses and focus strands.
        val key = channelKey(target)
        var focused = false
        var attempts = 0
        while (!focused && attempts < 6) {
            awaitFrame()
            val rowRequester = channelRowFocusRequesters[key]
            if (rowRequester != null) {
                focused = runCatching { rowRequester.requestFocus() }
                    .getOrDefault(false)
            }
            attempts++
        }
    } else if (pending != null && target == null) {
        // Saved channel vanished (playlist changed) -- make sure something
        // is focused instead of leaving the screen focusless. The answer is
        // the success test, retried across frames: a one-shot request against
        // a node that is not attached yet silently does nothing (the All chip
        // is fine to want, but wanting it is not having it), which is the very
        // focusless screen this branch exists to prevent. If even the retry
        // cannot land it, the channel LIST is asked instead - it outlives the
        // chips row and is the one node this screen is guaranteed to have when
        // it has channels at all.
        var focused = false
        var attempts = 0
        while (!focused && attempts < 8) {
            awaitFrame()
            focused = runCatching { allTabFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
        if (!focused) {
            // The last resort is a DRIVEN ask too, not the bare one this used
            // to be: the list's node can be just as unattached on this frame as
            // the chip's was (channels present, list not yet laid out), and an
            // unobserved request there left the guide focusless in the branch
            // whose whole purpose is to prevent that. It is a different target,
            // not a different standard.
            landFocusOn(channelListFocusRequester)
        }
    }
  }

  LaunchedEffect(moveFocusToChannelList, groupedChannels) {
    if (!moveFocusToChannelList) return@LaunchedEffect
    // No list to land on (an empty group, or a playlist still loading): drop
    // the transit so the chips do not stay unfocusable behind it.
    if (groupedChannels.isEmpty()) {
        moveFocusToChannelList = false
        return@LaunchedEffect
    }

    selectedChannelId = groupedChannels.first().channel.id
    channelListState.scrollToItem(0)

    // Switching groups swaps the entire channel list's content (a heavier
    // layout pass than the down-from-tabs case), so a single awaitFrame()
    // isn't always enough for the new top row to have attached yet.
    //
    // The request goes to the LIST's own requester first, not a row's: a
    // group change destroys the focused row and its FocusRequester with it,
    // and a request aimed at that dying node can be granted and then cleared
    // in the same frame, leaving focus nowhere. The next D-pad press then
    // falls to default focus resolution, which lands on the group chips -- and
    // a chip's onFocus adopts its group, so the walk snapped back to "All"
    // after a press or two. The list's requester is stable across the swap and
    // lands focus on the first row that exists.
    var focused = false
    var attempts = 0
    while (!focused && attempts < 8) {
        awaitFrame()
        focused = runCatching {
            channelListFocusRequester.requestFocus()
        }.getOrDefault(false)
        if (!focused) {
            focused = runCatching {
                firstChannelFocusRequester.requestFocus()
            }.getOrDefault(false)
        }
        attempts++
    }

    moveFocusToChannelList = false
}

  // Channel-number entry: digits accumulate in digitEntry and resolve after
  // a short pause (classic TV remote behavior -- more digits can follow).
  LaunchedEffect(digitEntry) {
    if (digitEntry.isBlank()) return@LaunchedEffect
    delay(1200)
    resolveChannelNumber(digitEntry)
    digitEntry = ""
  }

  // Nothing has real D-pad focus on first entry (the "All" tab is only
  // *visually* selected via selectedGroup's default value), so the very
  // first key press falls through to the platform's default focus
  // resolution instead of landing on the tabs row -- claim it explicitly
  // once so Down from the tabs row is deterministic from the start.
  // When restoring the last-viewed channel, the row focus (in the
  // membership effect above) takes over instead of the "All" chip.
  // The restore case has to be read from the SAVED key, not from the pending
  // focus flag: that flag is cleared the moment the membership effect above
  // starts, so a guide whose channels are already cached (the usual case)
  // cleared it before this effect ran, this grabbed the chips row on the next
  // frame, and returning from the player left focus on the tabs row instead of
  // on the channel you clicked.
  LaunchedEffect(Unit) {
    awaitFrame()
    val restoringChannel = savedChannelKey
        ?.takeIf { key -> groupedChannels.any { channelKey(it) == key } } != null
    if (!pendingFocusChannel && !restoringChannel) {
        // The return value is the test, retried across frames: the chips row
        // is composed by the frame after this one, and a request that loses
        // that race answers false rather than throwing - so a one-shot read as
        // "focused" left the first Down press to the platform's own default
        // resolution, the exact non-determinism this effect exists to remove.
        var focused = false
        var attempts = 0
        while (!focused && attempts < 8) {
            awaitFrame()
            focused = runCatching { allTabFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
        // m10: the grid's entry grab writes a GUIDE line either way (landed /
        // exhausted) and this path wrote none, so a first-enter that missed was
        // invisible in COPY DIAGNOSTICS - exactly the silence GuideTrace exists
        // to remove. Same vocabulary as the grid's.
        //
        // GuideTrace only, no Log.i: this screen deliberately adds no logcat
        // volume (GuideTraceDiagnosticsContractTest pins that - the GUIDE tag
        // belongs to the grid), and the trace is what COPY DIAGNOSTICS ships, so
        // the line still reaches the field report.
        val listLine = if (focused) {
            "list entry-focus landed attempts=$attempts"
        } else {
            "list entry-focus exhausted attempts=$attempts"
        }
        GuideTrace.note(listLine)
    }
}

    // Both the inline (no-playlist) and overlay (showSetup) placements of the
    // setup form share identical wiring - only the surrounding modifier differs.
    val renderSetupPanel: @Composable (Modifier, Boolean) -> Unit = { panelModifier, containFocus ->
        SetupPanel(
            playlistUrl = draftPlaylistUrl,
            epgUrl = draftEpgUrl,
            playlistName = draftPlaylistName,
            extraPlaylistUrls = draftExtraPlaylistUrls,
            extraEpgUrls = draftExtraEpgUrls,
            isLoading = isLoading,
            isImportingGuide = isImportingGuide,
            guideImportLabel = GuideImportProgress.label(
                state = guideImport,
                nowMs = System.currentTimeMillis(),
                use24Hour = rememberUse24HourClock()
            ),
            guideStatus = guideStatus,
            error = error,
            guideError = guideError,
            playlist = playlist,
            channelCount = visibleChannels.size,
            onPlaylistUrlChanged = viewModel::onPlaylistUrlChanged,
            onEpgUrlChanged = viewModel::onEpgUrlChanged,
            onPlaylistNameChanged = viewModel::onPlaylistNameChanged,
            onExtraPlaylistUrlsChanged = viewModel::onExtraPlaylistUrlsChanged,
            onExtraEpgUrlsChanged = viewModel::onExtraEpgUrlsChanged,
            onLoad = { viewModel.load() },
            // C2: Apply writes the validated draft once without loading.
            onApplyDraft = { viewModel.applyDraft() },
            draftWarning = draftWarning,
            onConfirmDraftWarning = { viewModel.confirmDraftWarning() },
            onDismissDraftWarning = { viewModel.dismissDraftWarning() },
            // RELOAD is not LOAD under a second name: it also re-imports the
            // guide whatever the freshness window says, which is the only thing
            // that helps when the guide itself is what has gone stale.
            onReload = { viewModel.reload() },
            onImportGuide = { viewModel.importGuide() },
            onCancelGuideImport = { viewModel.cancelGuideImport() },
            onManageHidden = { showHiddenManager = true },
            onManageFavorites = { showFavoritesManager = true },
            onManageRecents = { showRecentsManager = true },
            onManageOverrides = { showOverridesManager = true },
            onClear = {
                // A2/A3: CLEAR is the whole-form reset (cancels in-flight load,
                // clears lineup/errors, propagates clear-all) behind a confirm
                // and an undo window (SetupPanel owns the confirm).
                viewModel.clearAll()
                setupAdmin = false
                showSetup = true
            },
            profileKey = activeProfileId?.id.orEmpty(),
            freeLineupInstalled = freeLineupInstalled,
            freeLineupInstalling = freeLineupInstalling,
            freeLineupFailed = freeLineupFailed,
            onInstallFreeLineup = { viewModel.installFreeLineup() },
            onRemoveFreeLineup = { viewModel.removeFreeLineup() },
            freeLineupRepair = freeLineupRepair,
            onRepairFreeLineup = { viewModel.repairFreeLineup() },
            disabledSourceUrls = disabledSourceUrls,
            extraPlaylistFailures = extraPlaylistFailures,
            onToggleSource = { source, enabled -> viewModel.setSourceEnabled(source.url, enabled) },
            onMoveSource = { source, direction -> viewModel.moveSource(source.url, direction) },
            onToggleEpgSource = { source, enabled -> viewModel.setSourceEnabled(source.url, enabled) },
            onMoveEpgSource = { source, direction -> viewModel.moveSource(source.url, direction) },
            // The installed sources as rows: a view over the fields above them,
            // so a viewer can see what is in the lineup and take one out without
            // hand-editing a blob. The free lineup is not among them - its own
            // block administers it.
            sources = PlaylistSources.rows(
                playlistUrl = playlistUrl,
                playlistName = playlistName,
                extraPlaylistUrls = extraPlaylistUrls,
                disabledUrls = disabledSourceUrls,
                sourceOrder = sourceOrder
            ),
            onRemoveSource = { source ->
                if (source.isMain) viewModel.removeMainPlaylist()
                else viewModel.removeExtraPlaylist(source.url)
            },
            epgSources = EpgSources.rows(
                epgUrl = epgUrl,
                extraEpgUrls = extraEpgUrls,
                xumoApplied = xumoGuideApplied,
                disabledUrls = disabledSourceUrls,
                sourceOrder = sourceOrder
            ),
            onRemoveEpgSource = { source -> viewModel.removeEpgSource(source.url) },
            copyProfiles = allProfiles.filter { it.id != activeProfileId?.id },
            copySourcesAllowed = IptvSourceCopy.canCopyInto(activeProfileId) &&
                !guideSetupLocked,
            onPreviewCopySources = { profileId, pin ->
                viewModel.previewCopySources(profileId, pin)
            },
            onCopySources = { profileId, pin ->
                viewModel.copySourcesFromProfile(profileId, pin)
            },
            onImportLocalFile = { fileName, bytes ->
                viewModel.importLocalIptvFile(fileName, bytes)
            },
            containFocus = containFocus,
            modifier = panelModifier
        )
    }

    val renderSetupConfirm: (GuideSetupConfirm) -> Unit = { confirm ->
        when (confirm) {
            is GuideSetupConfirm.HideGroup -> {
                rememberHiddenUndo()
                hiddenGroups = hiddenGroups + IptvGroupIdentity.identity(confirm.group)
                saveSet("hidden_groups", hiddenGroups)
            }
        }
        setupConfirm = null
    }

    val guideBackground = if (overlayMode) {
        KBVoid.copy(alpha = OVERLAY_GUIDE_BACKGROUND_ALPHA)
    } else {
        KBVoid
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(guideBackground)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                // Back is claimed here, on the way down the tree, so nothing
                // focused inside the screen can get first refusal on it — the
                // playlist setup form's URL fields were able to, which is what
                // made that screen feel like a trap. (An OPEN IME window is
                // the one thing this cannot see: it owns Back itself, which is
                // why the setup fields never open the keyboard on focus.)
                if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK) {
                    return@onPreviewKeyEvent handleGuideBack()
                }

                // Channel-number entry only when the guide owns the stage:
                // never while the setup form, hidden-items manager, channel
                // menu, or catch-up dialog is up, so digits keep reaching
                // those controls instead of zapping the guide behind them.
                val digitsAllowed = playlist != null && !showSetup &&
                    menuItem == null && !showHiddenManager && !showSearch &&
                    catchupChannel == null
                if (!digitsAllowed) return@onPreviewKeyEvent false

                // Remote search button opens the channel-search overlay.
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_SEARCH,
                    KeyEvent.KEYCODE_PROG_YELLOW -> {
                        showSearch = true
                        return@onPreviewKeyEvent true
                    }
                }

                val code = event.nativeKeyEvent.keyCode
                val digit = when (code) {
                    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ->
                        code - KeyEvent.KEYCODE_0
                    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 ->
                        code - KeyEvent.KEYCODE_NUMPAD_0
                    else -> return@onPreviewKeyEvent false
                }
                if (digitEntry.length >= 4) return@onPreviewKeyEvent true
                digitEntry += digit.toString()
                true
            }
    ) {
        // The screen's root is the app's void, not a gradient that fades into
        // it: the gradient's top stop was a third background tone that ignored
        // the AMOLED palette (its mid-screen fade is what made the guide look
        // like a different app from the browse screens behind it). See
        // KBVoid in Theme.kt - and note the guide's own rows and panels still
        // sit on their own raised surfaces.
        Box(modifier = Modifier.fillMaxSize())

        when {
            isLoading && playlist == null -> {
                KBStatusMessage(
                    title = stringResource(R.string.guide_loading_guide),
                    message = stringResource(R.string.guide_fetching_playlist_and_program_data),
                    loading = true,
                    modifier = Modifier.fillMaxSize()
                )
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                ) {
                    GuideHeader(
                        // F1f: with the sidebar away the title is the group the
                        // viewer is in - the count line is gone on grid (F3),
                        // so without this the group would be invisible until
                        // LEFT. The list keeps the playlist's name.
                        title = if (
                            guideView == GuideViewMode.GRID &&
                            !gridSidebarVisible &&
                            selectedGroup.isNotBlank()
                        ) {
                            guideGroupDisplayLabel(
                                selectedGroup,
                                allGroupLabel,
                                recentGroupLabel,
                                favoritesGroupLabel,
                                ungroupedGroupLabel
                            )
                        } else {
                            playlist?.name?.trim().orEmpty().let { loadedName ->
                                when {
                                    loadedName.isEmpty() -> "IPTV"
                                    loadedName == FreeLineup.NAME -> freeTvDisplayName
                                    else -> loadedName
                                }
                            }
                        },
                        channelCount = groupedChannels.size,
                        selectedGroup = selectedGroup,
                        // F3: no "49 in MLB.tv" on grid - every sidebar row
                        // already carries its own count.
                        showMeta = guideView != GuideViewMode.GRID,
                        previewEnabled = gridPreviewEnabled && !overlayMode,
                        showPreviewToggle = !overlayMode,
                        onTogglePreview = if (guideView == GuideViewMode.GRID) {
                            {
                                val next = !gridPreviewEnabled
                                gridPreviewEnabled = next
                                guidePreferences.edit()
                                    .putBoolean("grid_preview", next)
                                    .apply()
                            }
                        } else {
                            null
                        },
                        previewMuted = gridPreviewMuted,
                        onTogglePreviewMute = if (guideView == GuideViewMode.GRID) {
                            {
                                val next = !gridPreviewMuted
                                gridPreviewMuted = next
                                guidePreferences.edit()
                                    .putBoolean("grid_preview_muted", next)
                                    .apply()
                            }
                        } else {
                            null
                        },
                        showSetupButton = !overlayMode && !guideSetupLocked,
                        onSetupClick = {
                            if (!guideSetupLocked) showSetup = !showSetup
                        },
                        onSearchClick = { showSearch = true },
                        onSportsClick = if (overlayMode) null else onOpenSports,
                        showViewToggle = !overlayMode,
                        guideView = guideView,
                        // The List/Grid toggle, and the grid's preview toggle
                        // beside it (F13d). Jump to now is gone (round-2 F7 /
                        // F2b) and so is the zoom (F3a): the grid follows now on
                        // its own and draws one fixed span, so the header has
                        // nothing left to press for either.
                        onToggleView = {
                            val next = GuideViewMode.toggled(guideView)
                            guideView = next
                            // Entering the list shows the chips again; the next
                            // grid visit starts with the sidebar in place.
                            if (next == GuideViewMode.LIST) gridSidebarVisible = true
                            guidePreferences.edit()
                                .putString("guide_view", next.prefValue)
                                .apply()
                        },
                        viewToggleRequester = viewToggleFocusRequester,
                        // HEADER-TRAP F1a: the same signal, bumped from inside
                        // each button as well - the buttons are the focus stops
                        // whose DOWN was getting lost.
                        onDownReturn = if (guideView == GuideViewMode.GRID) {
                            { gridReturnFocusSignal += 1 }
                        } else {
                            null
                        },
                        // The other direction of the same handoff: a button in
                        // this row taking focus the grid did not ask for. Only
                        // the grid can reclaim, so the list passes null.
                        onButtonFocusGain = if (guideView == GuideViewMode.GRID) {
                            { gridHeaderFocusSignal += 1 }
                        } else {
                            null
                        },
                        // F1e: Down from the header goes back into the grid, to
                        // the home focus left (sidebar row or the channel/cell).
                        // Grid only: on the list the header is above the chips.
                        // HEADER-TRAP F1b: this stays as the backstop now that
                        // every button carries the same handler.
                        modifier = Modifier.onPreviewKeyEvent { event ->
                            if (
                                guideView == GuideViewMode.GRID &&
                                event.type == KeyEventType.KeyDown &&
                                event.key == Key.DirectionDown
                            ) {
                                gridReturnFocusSignal += 1
                                true
                            } else {
                                false
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    if (playlist == null && !overlayMode) {
                        // Same treatment as the overlay placement below:
                        // cap the height and let the panel scroll. With no
                        // playlist loaded this inline panel is the whole
                        // screen, and once a URL is typed the diagnostics
                        // block pushes it past the display height — the
                        // lower URL fields and action row would clip off
                        // ("half the screen disappears").
                        val inlinePanelMaxHeight =
                            LocalConfiguration.current.screenHeightDp.dp - 120.dp
                        if (guideSetupLocked) {
                            KBStatusMessage(
                                title = stringResource(R.string.profile_edit_kids_mode),
                                message = stringResource(R.string.detail_kids_blocked),
                                icon = KB_STATUS_ICON_EMPTY,
                                modifier = Modifier
                                    .heightIn(max = inlinePanelMaxHeight)
                                    .fillMaxWidth()
                            )
                        } else {
                            renderSetupPanel(
                                Modifier
                                    .heightIn(max = inlinePanelMaxHeight)
                                    .verticalScroll(rememberScrollState()),
                                // Inline: no guide behind the panel to escape into,
                                // and the header has to stay reachable.
                                false
                            )
                        }
                    } else if (guideView == GuideViewMode.GRID) {
                        // The timeline grid: same ViewModel reads, same callbacks,
                        // same group state and zap lineup as the list below.
                        if (groupedChannels.isEmpty()) {
                            val emptyPlaylist = playlist?.channels.isNullOrEmpty()
                            val allHidden = !emptyPlaylist && selectedGroup == GRID_GROUP_ALL
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                KBStatusMessage(
                                    title = when {
                                        emptyPlaylist ->
                                            stringResource(R.string.guide_no_channels_in_this_playlist)
                                        else -> stringResource(
                                            R.string.guide_no_channels_in_group,
                                            guideGroupDisplayLabel(
                                                selectedGroup,
                                                allGroupLabel,
                                                recentGroupLabel,
                                                favoritesGroupLabel,
                                                ungroupedGroupLabel
                                            )
                                        )
                                    },
                                    message = if (emptyPlaylist) {
                                        stringResource(R.string.guide_empty_playlist_open_setup)
                                    } else {
                                        stringResource(R.string.guide_all_hidden_manage)
                                    },
                                    icon = KB_STATUS_ICON_EMPTY,
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                )
                                KBCard(
                                    onClick = {
                                        when {
                                            emptyPlaylist -> if (!overlayMode) showSetup = true
                                            allHidden -> if (!guideSetupLocked) {
                                                showHiddenManager = true
                                            }
                                            else -> selectedGroup = GRID_GROUP_ALL
                                        }
                                    },
                                    modifier = Modifier.focusRequester(gridEmptyFocusRequester)
                                ) {
                                    Text(
                                        text = when {
                                            emptyPlaylist -> stringResource(R.string.guide_open_setup)
                                            allHidden -> stringResource(R.string.guide_manage_hidden_channels)
                                            else -> stringResource(R.string.guide_show_all_channels)
                                        },
                                        color = KBTextHi,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(
                                            horizontal = 16.dp,
                                            vertical = 11.dp
                                        )
                                    )
                                }
                                Spacer(modifier = Modifier.height(24.dp))
                            }
                        } else {
                        GuideGridView(
                            items = groupedChannels,
                            programsByChannel = gridPrograms,
                            programsVersion = gridProgramsVersion,
                            resolvedGuideIds = resolvedGuideIds,
                            groups = groups,
                            groupCount = { label -> groupCounts[label] ?: 0 },
                            groupLabel = { label ->
                                guideGroupDisplayLabel(
                                    label,
                                    allGroupLabel,
                                    recentGroupLabel,
                                    favoritesGroupLabel,
                                    ungroupedGroupLabel
                                )
                            },
                            selectedGroup = selectedGroup,
                            onSelectGroup = { selectedGroup = it },
                            reminderKeys = reminderKeys,
                            nowMs = rememberNowMillis(),
                            scheduleEndMs = guideScheduleEndMs,
                            scores = liveScores,
                            returnFocusSignal = gridReturnFocusSignal,
                            // ENTRY-FOCUS F1a: the guide opened on this grid, so
                            // it owes it the one grab the list already has.
                            entryFocusArmed = gridEntryFocusArmed,
                            onEntryFocusDone = { gridEntryFocusArmed = false },
                            // Every header gain, so the grid can tell the press
                            // that meant to be up there from a focus pass that
                            // fell there.
                            headerGainSignal = gridHeaderFocusSignal,
                            sidebarVisible = gridSidebarVisible,
                            onSidebarVisibleChange = { gridSidebarVisible = it },
                            previewEnabled = gridPreviewEnabled && !overlayMode,
                            previewChannel = gridPreviewChannel,
                            previewMuted = gridPreviewMuted,
                            previewExplicit = previewChannelOverrideKey != null,
                            onChannelFocused = onChannelFocused,
                            onPreviewChannel = { item ->
                                if (!overlayMode && gridPreviewEnabled) {
                                    val key = channelKey(item)
                                    if (key != gridPreviewChannel?.let(::channelKey)) {
                                        previewChannelOverrideKey = key
                                    }
                                }
                            },
                            playerActive = playerActive,
                            overlayMode = overlayMode,
                            overlayLandingChannelKey = overlayPlayingChannelKey,
                            headerFocusRequester = viewToggleFocusRequester,
                            onPlay = { item ->
                                previewChannelOverrideKey = null
                                selectedChannelId = item.channel.id
                                recordRecentChannel(channelKey(item))
                                rememberGuidePosition(item)
                                latestOnPlayChannel?.invoke(item)
                            },
                            onToggleReminder = { item, cell ->
                                toggleProgramReminder(
                                    channelId = item.channel.id,
                                    channelName = item.channel.displayName,
                                    logoUrl = item.channel.logoUrl,
                                    programTitle =
                                        KidsLiveTvFilter.safeTitle(cell.title) ?: "",
                                    startUtcMillis = cell.startUtcMillis,
                                    endUtcMillis = cell.endUtcMillis
                                )
                            },
                            // A past cell offers the SAME catch-up flow the list
                            // offers from a channel's menu: the dialog opens on the
                            // channel's aired programs. Nothing is built here that
                            // the provider's DVR URL rules did not already resolve.
                            onCatchup = if (onPlayCatchup != null) {
                                { item, _ ->
                                    catchupChannel = item
                                    viewModel.loadCatchupPrograms(item.channel)
                                }
                            } else {
                                null
                            },
                            onToggleFavorite = { item ->
                                toggleFavoriteKey(favoriteKey(item))
                            },
                            onHideChannel = { item ->
                                viewModel.hideChannel(channelKey(item))
                            },
                            onShowActions = { item -> menuItem = item },
                            onRequestWindow = { ids, start, end ->
                                // The cap is the READ window's, not the drawn
                                // span's: it keeps the earliest programs of what
                                // was read, so a six-hour cap silently dropped
                                // the guide's tail (2026-12-04, see
                                // PER_CHANNEL_LIMIT).
                                viewModel.requestGuideGridWindow(
                                    ids,
                                    start,
                                    end,
                                    GuideGrid.PER_CHANNEL_LIMIT
                                )
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        }
                    } else {
                        if (groups.isNotEmpty()) {
                            LazyRow(
    state = groupRowState,
    // The side room the focused chip's border and glow need INSIDE the row's
    // own clip (see KBFocusChipInset), cancelled by the matching offset below
    // so the chips still line up with the content above them instead of
    // sitting 8dp in from it. The old 8dp start padding was not enough room
    // for the glow and pushed the strip in from its own column.
    contentPadding = PaddingValues(horizontal = KBFocusChipInset),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier
        .offset(x = -KBFocusChipInset)
        .focusGroup()
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

            when (event.key) {
                Key.DirectionDown -> {
                    moveFocusToChannelList = true
                    true
                }
                // Up used to fall through to the default spatial search, which
                // from the left end of the row may find nothing above it and
                // leave the press dead (2026-12-06). The header is a known node:
                // ask for it.
                Key.DirectionUp -> {
                    askHeaderFocus()
                    true
                }
                else -> false
            }
        }
) {
    itemsIndexed(groups, key = { _, item -> item }) { index, group ->
        val chipFocusRequester = remember(group) {
            FocusRequester().also { groupChipFocusRequesters[group] = it }
        }
        GroupChip(
            name = guideGroupDisplayLabel(
                group,
                allGroupLabel,
                recentGroupLabel,
                favoritesGroupLabel,
                ungroupedGroupLabel
            ),
            selected = group == selectedGroup,
            onClick = { selectedGroup = group },
            // Focus always wins. If the user steers back onto the chips while a
            // move-to-list transit is still in flight (Down, then Left/Right before
            // focus leaves the row), the pending transit is cancelled and the group
            // follows the newly focused chip. The old `if (!moveFocusToChannelList)`
            // guard swallowed this update, leaving the focused chip and
            // selectedGroup diverged: the row sat scrolled to the focused chip while
            // selectedGroup's chip was off-screen, and Up-from-list couldn't reach
            // it. (Programmatic chip focus -- the pending-Up effect, the All-tab
            // restore fallback -- targets the already-selected group or runs with
            // the flag clear, so this changes nothing for those paths.)
            onFocus = {
                val next = chipFocusState(group, moveFocusToChannelList)
                selectedGroup = next.selectedGroup
                moveFocusToChannelList = next.moveFocusToChannelList
            },
            onLongClick = {
                // A2/A5: named confirm, and pinned labels are only hideable
                // when the playlist itself really has a group by that name.
                if (isHideableGroupLabel(group, playlistGroupsAll)) {
                    setupConfirm = GuideSetupConfirm.HideGroup(group)
                }
            },
            modifier = Modifier
                .focusRequester(chipFocusRequester)
                .let { base ->
                    if (index == 0) {
                        base.focusRequester(allTabFocusRequester)
                    } else {
                        base
                    }
                }
                // While a move-to-list transit is pending the chips refuse
                // focus. The group change they started swaps every keyed row
                // of the channel list, so focus is briefly cleared, and
                // default focus resolution used to land it back on the first
                // chip -- whose onFocus adopted that chip's group, resetting
                // the walk to "All" and (because it also cleared the transit
                // flag) cancelling the very re-anchor meant to prevent it.
                // Unfocusable chips cannot be that target, so the re-anchor is
                // the only thing that runs and the walked group sticks.
                .focusProperties {
                    canFocus = chipRowAcceptsFocus(moveFocusToChannelList)
                }
        )
    }
}

Spacer(modifier = Modifier.height(14.dp))

                            Row(modifier = Modifier.fillMaxSize()) {
                                LazyColumn(
                                    state = channelListState,
                                    // Top inset gives the first row's focused
                                    // border + glow room above the viewport
                                    // edge (LazyColumn clips children to its
                                    // bounds); bottom mirrors the old inset.
                                    contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .width(348.dp)
                                        .fillMaxHeight()
                                        .focusRequester(channelListFocusRequester)
                                        .focusGroup()
                                        // A Left/Right group change swaps the
                                        // WHOLE list (every row is keyed, so a
                                        // new group means new keys and the
                                        // focused row leaves the composition).
                                        // Without a restorer that lost focus
                                        // escaped up into the group chips, and
                                        // a chip's onFocus then overwrote
                                        // selectedGroup - the group snapped
                                        // back to "All" after a few such
                                        // presses. The restorer keeps focus in
                                        // the list (last-viewed row, else the
                                        // first), so the chip row is never
                                        // touched by a group change made here.
                                        .focusRestorer()
                                ) {itemsIndexed(
    items = groupedChannels,
    key = { _, item -> channelKey(item) }
) { index, rawItem ->
                                        val item = rawItem
                                        val rowFocusRequester =
                                            remember(item.channel.id) {
                                                FocusRequester().also {
                                                    channelRowFocusRequesters[channelKey(item)] = it
                                                }
                                            }

                                        ChannelRowCard(
                                            item = item,
                                            selected = selectedChannelIndex == index,
                                            guidePending = item.channel.id !in resolvedGuideIds,
                                            onClick = {
                                                selectedChannelId = item.channel.id
                                                // Track into the Recent group
                                                // (newest first, capped).
                                                recordRecentChannel(channelKey(item))
                                                rememberGuidePosition(item)
                                                latestOnPlayChannel?.invoke(item)
                                            },
                                            onFocused = {
                                                selectedChannelId = item.channel.id
                                            },
                                            onLongClick = {
    selectedChannelId = item.channel.id
    menuItem = item
},modifier = (
    // firstChannelFocusRequester is only ever targeted right after code
    // resets selection to the top of the list (scrollToItem(0) +
    // selectedChannelId = first item), so it must anchor to index 0
    // deterministically -- attaching it via selectedChannelIndex instead
    // raced against that same reset (selectedChannelId hadn't caught up
    // yet), leaving the requester's target detached at the moment
    // requestFocus() fired. rowFocusRequester is the per-row handle the
    // restore / channel-number-jump flows use to land D-pad focus exactly.
    if (index == 0) {
        Modifier
            .focusRequester(rowFocusRequester)
            .focusRequester(firstChannelFocusRequester)
    } else {
        Modifier.focusRequester(rowFocusRequester)
    }
)
    // A group change or a favourites toggle re-lists this column wholesale;
    // the rows now fade (and take new places) instead of every keyed row
    // vanishing and reappearing in one frame. Focus handling below is
    // untouched, and the focus requesters sit inside the modifier, so the
    // node a hand-back asks for is still the same node.
    .then(kbAnimateItem())
    .onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

    when (event.key) {
        Key.DirectionLeft -> {
            // Only jump focus into the list when the group actually changed. At
            // the boundary moveSelectedGroup no-ops, and setting the flag then
            // reset the list to row 0 (row 50 of "All", press Left).
            if (moveSelectedGroup(-1)) {
                moveFocusToChannelList = true
            }
            true
        }
        Key.DirectionRight -> {
            if (moveSelectedGroup(1)) {
                moveFocusToChannelList = true
            }
            true
        }
        Key.DirectionUp -> {
            // Only override Up on the list's top row -- deeper rows
            // should still move focus to the row above them normally.
            // The chip for selectedGroup may not be composed right now (it
            // sits outside the LazyRow viewport), so its FocusRequester
            // would be null and default spatial focus would land on
            // whichever chip IS visible -- silently switching the group.
            // Instead, queue a pending focus request: the snap effect
            // below scrolls the chip into view first, and the effect key
            // fires again once it exists to grab focus for real.
            if (index == 0) {
                pendingGroupChipFocus = true
                true
            } else {
                false
            }
        }
        else -> false
    }
}
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(16.dp))

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                ) {
                                    val detailItem = selectedChannel?.let(::withFavoriteFlag)
                                    val detailGuidePending = detailItem != null &&
                                        detailItem.channel.id !in resolvedGuideIds
                                    if (detailItem != null) {
                                        key(
                                            detailItem.channel.id,
                                            detailGuidePending,
                                            detailItem.now?.startUtcMillis,
                                            detailItem.now?.endUtcMillis,
                                            detailItem.next?.startUtcMillis,
                                            detailItem.next?.endUtcMillis,
                                            detailItem.upcoming.firstOrNull()?.startUtcMillis
                                        ) {
                                            GuideDetailPanel(
                                                item = detailItem,
                                                guidePending = detailGuidePending
                                            )
                                        }
                                    } else {
                                        // Why this view is empty decides what it
                                        // offers. "This view has nothing to show
                                        // right now" covered three different
                                        // states: an empty playlist, a group
                                        // with nothing in it, and a playlist
                                        // whose channels are ALL hidden. Only the
                                        // first wants SETUP and only the last has
                                        // an undo at all.
                                        val emptyPlaylist =
                                            playlist?.channels.isNullOrEmpty()
                                        val everyChannelHidden =
                                            groupedChannels.isEmpty() && !emptyPlaylist
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            KBStatusMessage(
                                                title = when {
                                                    groupedChannels.isNotEmpty() ->
                                                        stringResource(R.string.guide_no_channel_selected)
                                                    emptyPlaylist -> stringResource(R.string.guide_no_channels_in_this_playlist)
                                                    else -> stringResource(
                                                        R.string.guide_no_channels_in_group,
                                                        selectedGroup
                                                    )
                                                },
                                                message = when {
                                                    groupedChannels.isNotEmpty() ->
                                                        stringResource(R.string.guide_choose_a_channel_from_the_list_to)
                                                    emptyPlaylist -> stringResource(
                                                        R.string.guide_empty_playlist_open_setup
                                                    )
                                                    else -> stringResource(
                                                        R.string.guide_all_hidden_manage
                                                    )
                                                },
                                                icon = KB_STATUS_ICON_EMPTY,
                                                modifier = Modifier.weight(1f).fillMaxWidth()
                                            )
                                            if (groupedChannels.isEmpty()) {
                                                // The All case used to press
                                                // `selectedGroup = "All"` while
                                                // already on All, which is a dead
                                                // end: the only recovery is the
                                                // hidden-items manager, and the
                                                // empty state never named it.
                                                val allHidden =
                                                    everyChannelHidden &&
                                                        selectedGroup == "All"
                                                KBCard(
                                                    onClick = {
                                                        when {
                                                            emptyPlaylist -> if (!overlayMode) showSetup = true
                                                            allHidden -> if (!guideSetupLocked) {
                                                                showHiddenManager = true
                                                            }
                                                            else -> selectedGroup = "All"
                                                        }
                                                    }
                                                ) {
                                                    Text(
                                                        text = when {
                                                            emptyPlaylist -> stringResource(R.string.guide_open_setup)
                                                            allHidden -> stringResource(R.string.guide_manage_hidden_channels)
                                                            else -> stringResource(R.string.guide_show_all_channels)
                                                        },
                                                        color = KBTextHi,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        modifier = Modifier.padding(
                                                            horizontal = 16.dp,
                                                            vertical = 11.dp
                                                        )
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(24.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showSearch) {
                    ChannelSearchDialog(
                        query = searchQuery,
                        results = searchResults,
                        guideItems = loadedGuideItems,
                        programHits = programSearchHits,
                        // A program hit that has not started yet arms a
                        // reminder instead of tuning the channel: the row
                        // promises THIS program, and live TV would deliver a
                        // different one. See [programHitPress].
                        reminderKeys = reminderKeys,
                        onToggleProgramReminder = { hit ->
                            toggleProgramReminder(
                                channelId = hit.item.channel.id,
                                channelName = hit.item.channel.displayName,
                                logoUrl = hit.item.channel.logoUrl,
                                programTitle = KidsLiveTvFilter.safeTitle(
                                    hit.program.title,
                                    hit.program.description
                                ) ?: "",
                                startUtcMillis = hit.program.startUtcMillis,
                                endUtcMillis = hit.program.endUtcMillis
                            )
                        },
                        channelKey = ::channelKey,
                        onQueryChanged = { searchQuery = it },
                        onPlay = { item ->
                            selectedChannelId = item.channel.id
                            recordRecentChannel(channelKey(item))
                            rememberGuidePosition(item)
                            latestOnPlayChannel?.invoke(item)
                            dismissSearch()
                        },
                        onInputEditingChanged = { editing ->
                            searchInputEditing = editing
                            searchInputChangedAt = System.currentTimeMillis()
                        },
                        endEditingSignal = searchEndEditingSignal,
                        onWindowFocusChanged = { focused ->
                            searchWindowFocused = focused
                        },
                        // CLOSE is an explicit press on an explicit button, and
                        // it must always be able to leave: it never goes through
                        // the keyboard decision, which is about Back presses the
                        // IME may have already spent.
                        onClose = dismissSearch,
                        onDismiss = handleSearchBack
                    )
                }

                if (showSetup && playlist != null && !overlayMode && !guideSetupLocked) {
                    // Overlay placement: once the diagnostics block appears
                    // the panel is taller than the screen allows, so cap its
                    // height and let the content scroll — otherwise the
                    // action row at the bottom is unreachable with the
                    // D-pad. Focus order inside the panel does the rest
                    // (moveFocus(Down) walks the whole form).
                    val panelMaxHeight = LocalConfiguration.current.screenHeightDp.dp - 140.dp
                    renderSetupPanel(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 104.dp, end = 24.dp)
                            .width(500.dp)
                            .heightIn(max = panelMaxHeight)
                            .verticalScroll(rememberScrollState()),
                        // This placement sits OVER the guide, so it keeps every
                        // D-pad press inside itself rather than letting one
                        // land on the group chips behind it — except while a
                        // dialog opened FROM the panel (hidden items, channel
                        // menu, search, catch-up: all reachable from here)
                        // owns focus.
                        !showHiddenManager && menuItem == null && !showSearch &&
                            catchupChannel == null && reminderBanner == null
                    )
                }

                menuItem?.let { rawItem ->
                    val item = withFavoriteFlag(rawItem)
                    val itemReminderActive = item.next != null && IptvReminderStore.has(
                        guidePreferences, item.channel.id, item.next.startUtcMillis
                    )
                    ChannelActionsDialog(
                        item = item,
                        hasCatchup = item.channel.catchupSource != null || item.channel.catchup != null,
                        // Passed through: without it the dialog's own default
                        // (false) was used while the toggle logic read the real
                        // value, so the row always said "REMIND ME:" and pressing
                        // it cancelled an alert the label never mentioned.
                        reminderActive = itemReminderActive,
                        onDismiss = { menuItem = null },
                        onToggleReminder = item.next?.let { nxt ->
                            {
                                toggleProgramReminder(
                                    channelId = item.channel.id,
                                    channelName = item.channel.displayName,
                                    logoUrl = item.channel.logoUrl,
                                    programTitle = KidsLiveTvFilter.safeTitle(
                                        nxt.title,
                                        nxt.description
                                    ) ?: "",
                                    startUtcMillis = nxt.startUtcMillis,
                                    endUtcMillis = nxt.endUtcMillis
                                )
                                menuItem = null
                            }
                        },
                        onToggleFavorite = {
                            toggleFavoriteKey(favoriteKey(item))
                            menuItem = null
                        },
                        onHideChannel = {
    viewModel.hideChannel(channelKey(item))
    menuItem = null
},
                        onHideGroup = {
                            item.channel.groupTitle?.trim()?.takeIf { it.isNotBlank() }?.let { group ->
                                if (isHideableGroupLabel(group, playlistGroupsAll)) {
                                    setupConfirm = GuideSetupConfirm.HideGroup(group)
                                }
                            }
                            menuItem = null
                        },
                        onOpenCatchup = {
                            catchupChannel = item
                            viewModel.loadCatchupPrograms(item.channel)
                            menuItem = null
                        }
                    )
                }

                // Program-started banner: fires when a reminder's window
                // opens while the guide is open. WATCH NOW reuses the exact
                // channel-click path (recent list + onPlayChannel).
                reminderBanner?.let { hit ->
                    val bannerChannel = unhiddenChannels.firstOrNull {
                        it.channel.id == hit.channelId
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 24.dp)
                            .width(560.dp)
                            .shadow(12.dp, KBShapeDialog, clip = false)
                            .background(KBSurfaceRaised.copy(alpha = 0.94f), KBShapeDialog)
                            .border(1.dp, KBAccent.copy(alpha = 0.35f), KBShapeDialog)
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(KBAccent, KBShapePill)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.guide_now_on_channel, hit.channelName),
                                color = KBAccentText,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        Text(
                            text = hit.programTitle,
                            color = KBTextHi,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            KBCard(
                                onClick = {
                                    bannerChannel?.let { target ->
                                        recordRecentChannel(channelKey(target))
                                        rememberGuidePosition(target)
                                        latestOnPlayChannel?.invoke(target)
                                    }
                                    reminderBanner = null
                                },
                                shape = KBShapePill
                            ) {
                                Text(
                                    stringResource(R.string.guide_watch_now),
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            KBCard(
                                onClick = { reminderBanner = null },
                                shape = KBShapePill
                            ) {
                                Text(
                                    stringResource(R.string.guide_dismiss),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }

                catchupChannel?.let { catchupItem ->
                    CatchupDialog(
                        channelName = catchupItem.channel.displayName.ifBlank { "Live Channel" },
                        programs = catchupPrograms,
                        loading = catchupLoading,
                        error = catchupError,
                        onDismiss = { catchupChannel = null },
                        onPlay = { program ->
                            catchupChannel = null
                            // ENTRY-FOCUS F2c: a DVR recording is a player
                            // handoff as well - the guide it returns to must not
                            // grab entry focus.
                            viewModel.noteGuideHandedOffToPlayer()
                            onPlayCatchup?.invoke(catchupItem, program)
                        }
                    )
                }

                                if (showDirtyLeave) {
                    DraftLeaveDialog(
                        onApply = {
                            showDirtyLeave = false
                            val applied = viewModel.applyDraftFromLeave()
                            if (applied) {
                                if (dirtyLeaveExit) onBack() else dismissSetup()
                            }
                        },
                        onDiscard = {
                            showDirtyLeave = false
                            viewModel.discardDraft()
                            if (dirtyLeaveExit) onBack() else dismissSetup()
                        },
                        onStay = { showDirtyLeave = false }
                    )
                }

                // Batch G4: a shared playlist link is an OFFER, never an
                // automatic add and never a Search seed.
                if (!guideSetupLocked && !sharedPlaylistOffer.isNullOrBlank()) {
                    val sharedUrl = sharedPlaylistOffer.orEmpty()
                    SharePlaylistOfferDialog(
                        onAdd = {
                            viewModel.addPlaylistToDraft(sharedUrl)
                            GuideSetupRequest.clearSharedPlaylist()
                            showSetup = true
                        },
                        onDismiss = { GuideSetupRequest.clearSharedPlaylist() }
                    )
                }

                if (showHiddenManager) {
                    HiddenItemsDialog(
                    playlist = playlist,
                    hiddenChannels = hiddenChannelIds,
                    hiddenGroups = hiddenGroups,
                        channelKey = ::channelKey,
                        groupOrder = groupOrder,
                        groupCounts = GuideMembershipRules.groupChannelCounts(unhiddenChannels),
                        onMoveGroup = { group, direction -> moveGroup(group, direction) },
                        onDismiss = { showHiddenManager = false },
                        onHideGroup = { group ->
                            rememberHiddenUndo()
                            hiddenGroups = hiddenGroups + IptvGroupIdentity.identity(group)
                            saveSet("hidden_groups", hiddenGroups)
                        },
                        onUnhideGroup = { group ->
                            hiddenGroups = hiddenGroups - IptvGroupIdentity.identity(group)
                            saveSet("hidden_groups", hiddenGroups)
                        },
                        onHideAllGroups = { groups ->
                            rememberHiddenUndo()
                            hiddenGroups = IptvGroupIdentity.canonicalSet(groups)
                            saveSet("hidden_groups", hiddenGroups)
                        },
                        onShowAllGroups = {
                            rememberHiddenUndo()
                            hiddenGroups = emptySet()
                            saveSet("hidden_groups", hiddenGroups)
                        },
                        onUnhideChannel = { channelId ->
    viewModel.unhideChannel(channelId)
},
                        onUnhideAll = {
    rememberHiddenUndo()
    viewModel.unhideAllChannels()
    hiddenGroups = emptySet()
    saveSet("hidden_groups", hiddenGroups)
}
                    )
                }

                if (showFavoritesManager) {
                    FavoritesManagerDialog(
                        items = favoriteItems,
                        onMove = { key, direction ->
                            val ordered = GuideSelectionStore.orderedFavorites(
                                favorites,
                                favoriteOrder,
                                playlistItemsByKey.keys.toList()
                            )
                            saveFavoriteOrder(
                                GuideSelectionStore.moveFavorite(ordered, key, direction)
                            )
                        },
                        onRemove = { key -> toggleFavoriteKey(key) },
                        onClearAll = {
                            rememberCollectionUndo { id ->
                                GuideCollectionUndo.Favorites(id, favorites, favoriteOrder)
                            }
                            favorites = emptySet()
                            saveSet("favorites", emptySet())
                            saveFavoriteOrder(emptyList())
                        },
                        onDismiss = { showFavoritesManager = false }
                    )
                }

                if (showRecentsManager) {
                    RecentsManagerDialog(
                        items = recentItems,
                        onRemove = { key -> saveRecents(recentChannelKeys - key) },
                        onClearAll = {
                            rememberCollectionUndo { id ->
                                GuideCollectionUndo.Recents(id, recentChannelKeys)
                            }
                            saveRecents(emptyList())
                        },
                        onDismiss = { showRecentsManager = false }
                    )
                }

                if (showOverridesManager) {
                    ChannelOverridesManagerDialog(
                        playlist = playlist,
                        overrides = channelOverrides,
                        onRename = { id, name -> viewModel.renameChannel(id, name) },
                        onRenumber = { id, raw -> viewModel.setChannelNumberOverride(id, raw) },
                        onLogo = { id, raw -> viewModel.setChannelLogoOverride(id, raw) },
                        onMove = { id, direction -> viewModel.moveChannelOverride(id, direction) },
                        onClear = { id -> viewModel.clearChannelOverride(id) },
                        onClearAll = { viewModel.clearAllChannelOverrides() },
                        onDismiss = { showOverridesManager = false }
                    )
                }

                if (digitEntry.isNotEmpty()) {
                    // Same rule as resolveChannelNumber (and the player): the
                    // typed number is normalized, so "07" finds channel 7.
                    val digitChnos = unhiddenChannels.map { item -> item.channel.tvgChno }
                    val digitMatch = ChannelNumberEntry
                        .target(digitChnos, digitEntry)
                        .let { index -> unhiddenChannels.getOrNull(index) }
                    // m11: a number nothing can match is a MISS, said so, rather
                    // than the same generic prompt a number still being typed
                    // gets. Before this, typing a channel the lineup does not
                    // carry looked identical to having typed nothing yet, and
                    // the tune silently did nothing.
                    val digitMiss = digitMatch == null &&
                        !ChannelNumberEntry.couldMatch(digitChnos, digitEntry)
                    Surface(
                        shape = KBShapePill,
                        colors = SurfaceDefaults.colors(
                            containerColor = KBSurfaceRaised.copy(alpha = 0.94f),
                            contentColor = KBTextHi
                        ),
                        border = Border(
                            border = BorderStroke(1.dp, KBAccent.copy(alpha = 0.35f)),
                            shape = KBShapePill
                        ),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(24.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                text = stringResource(R.string.guide_channel_number_prefix, digitEntry),
                                color = KBAccentText,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = digitMatch?.channel?.displayName
                                    ?: if (digitMiss) {
                                        stringResource(R.string.guide_no_channel_digit, digitEntry)
                                    }
                                    else stringResource(R.string.guide_enter_channel_number),
                                color = if (digitMiss) KBDanger else KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }

                if ((error != null || guideError != null) && playlist != null && !showSetup) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(24.dp)
                    ) {
                        InlineErrorChip(message = error ?: guideError.orEmpty())
                    }
                }

                // A2: UNDO affordances. Both live for IptvUndoRules.WINDOW_MS
                // (8 s). The setup undo restores config + lineup; the hidden
                // undo restores hidden groups/channels atomically.
                if (pendingUndo != null || hiddenUndo != null || collectionUndo != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(24.dp)
                    ) {
                        if (pendingUndo != null) {
                            KBButton(
                                label = stringResource(R.string.app_undo),
                                onClick = { viewModel.undoLastAction() }
                            )
                        }
                        if (hiddenUndo != null) {
                            KBButton(
                                label = stringResource(R.string.app_undo),
                                onClick = { undoHidden() }
                            )
                        }
                        if (collectionUndo != null) {
                            KBButton(
                                label = stringResource(R.string.app_undo),
                                onClick = { undoCollection() }
                            )
                        }
                    }
                }

                setupConfirm?.let { confirm ->
                    when (confirm) {
                        is GuideSetupConfirm.HideGroup -> GuideConfirmDialog(
                            title = stringResource(
                                R.string.guide_hide_group_title,
                                confirm.group
                            ),
                            body = stringResource(
                                R.string.guide_removes_every_channel_in_this_group_from
                            ),
                            confirmLabel = stringResource(R.string.guide_hide),
                            onConfirm = { renderSetupConfirm(confirm) },
                            onDismiss = { setupConfirm = null }
                        )
                    }
                }
            }
        }
    }
}

// G1: focus targets supplied around the existing source-row call sites (their
// single-line call shape is pinned by the removal wiring contract).
private data class SetupSourceFocus(
    val initial: FocusRequester?,
    val fallback: FocusRequester?
)

private val LocalPlaylistSourceFocus = staticCompositionLocalOf<SetupSourceFocus?> { null }
private val LocalEpgSourceFocus = staticCompositionLocalOf<SetupSourceFocus?> { null }

@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SetupPanel(
    playlistUrl: String,
    epgUrl: String,
    playlistName: String,
    extraPlaylistUrls: String,
    extraEpgUrls: String,
    isLoading: Boolean,
    isImportingGuide: Boolean,
    guideImportLabel: String,
    guideStatus: GuideRefreshStatus,
    error: String?,
    guideError: String?,
    playlist: IptvPlaylist?,
    channelCount: Int,
    onPlaylistUrlChanged: (String) -> Unit,
    onEpgUrlChanged: (String) -> Unit,
    onPlaylistNameChanged: (String) -> Unit,
    onExtraPlaylistUrlsChanged: (String) -> Unit,
    onExtraEpgUrlsChanged: (String) -> Unit,
    onLoad: () -> Unit,
    onApplyDraft: () -> Unit = {},
    draftWarning: Boolean = false,
    onConfirmDraftWarning: () -> Unit = {},
    onDismissDraftWarning: () -> Unit = {},
    onReload: () -> Unit,
    onImportGuide: () -> Unit,
    onCancelGuideImport: () -> Unit = {},
    onManageHidden: () -> Unit,
    // F1/F2/F6 manager doors.
    onManageFavorites: () -> Unit = {},
    onManageRecents: () -> Unit = {},
    onManageOverrides: () -> Unit = {},
    onClear: () -> Unit,
    freeLineupInstalled: Boolean = false,
    freeLineupInstalling: Boolean = false,
    freeLineupFailed: Boolean = false,
    onInstallFreeLineup: () -> Unit = {},
    onRemoveFreeLineup: () -> Unit = {},
    freeLineupRepair: FreeLineup.RepairPlan? = null,
    onRepairFreeLineup: () -> Unit = {},
    disabledSourceUrls: Set<String> = emptySet(),
    extraPlaylistFailures: Set<String> = emptySet(),
    onToggleSource: (PlaylistSources.Source, Boolean) -> Unit = { _, _ -> },
    onMoveSource: (PlaylistSources.Source, Int) -> Unit = { _, _ -> },
    onToggleEpgSource: (EpgSources.Source, Boolean) -> Unit = { _, _ -> },
    onMoveEpgSource: (EpgSources.Source, Int) -> Unit = { _, _ -> },
    /**
     * The installed sources, one row each (see [PlaylistSources]). Empty when the
     * profile has nothing installed - which is the offer's state, not an error.
     */
    sources: List<PlaylistSources.Source> = emptyList(),
    onRemoveSource: (PlaylistSources.Source) -> Unit = {},
    /** Batch B5: configured guide sources, one row each with status/remove. */
    epgSources: List<EpgSources.Source> = emptyList(),
    onRemoveEpgSource: (EpgSources.Source) -> Unit = {},
    /** A6: profile key; a switch re-masks every setup field. */
    profileKey: String = "",
    /**
     * Keeps every D-pad press inside the panel. True for the overlay placement
     * (which sits over the guide) and false for the inline one, where the panel
     * is the whole screen and the header must stay reachable.
     */
    containFocus: Boolean = false,
    /** Batch G3: other profiles offered by the copy-sources dialog. */
    copyProfiles: List<com.kennyb1201.kbstream.data.sync.ProfileManager.Profile> = emptyList(),
    copySourcesAllowed: Boolean = false,
    onPreviewCopySources: (String, String?) -> IptvSourceCopy.Snapshot? = { _, _ -> null },
    onCopySources: (String, String?) -> Boolean = { _, _ -> false },
    /** Batch G4: validates and stores a picked local file into the draft. */
    onImportLocalFile: (String?, ByteArray) -> IptvLocalImportRules.FileImportError? =
        { _, _ -> null },
    modifier: Modifier = Modifier
) {
    // A1: every setup field is masked by default; only the tapped field is
    // revealed, and a profile switch/panel leave re-masks all of them.
    var revealedField by remember(profileKey) { mutableStateOf<String?>(null) }
    fun toggleReveal(field: String) {
        revealedField = if (revealedField == field) null else field
    }
    // A2: confirmations for destructive setup actions. Source removal and
    // Free Remove call the same callbacks the panel was given.
    var pendingRemoveFree by remember(profileKey) { mutableStateOf(false) }
    var pendingClear by remember(profileKey) { mutableStateOf(false) }
    var showCopySources by remember(profileKey) { mutableStateOf(false) }
    var copyNotice by remember(profileKey) { mutableStateOf(false) }
    var fileImportError by remember(profileKey) {
        mutableStateOf<IptvLocalImportRules.FileImportError?>(null)
    }
    // The clock the import-status line below reports its last-good time in.
    val use24Hour = rememberUse24HourClock()
    // G1: initial focus goes to the first PAINTED action (Free block, source
    // rows, then fields), not unconditionally to the first text field.
    val initialFocusRequester = remember { FocusRequester() }
    val firstFieldFocusRequester = remember { FocusRequester() }
    val epgFieldFocusRequester = remember { FocusRequester() }
    val freeBlockHasAction = freeLineupInstalled || FreeLineup.builtInOfferAllowed
    val firstActionIsSourceRemove = !freeBlockHasAction && sources.isNotEmpty()
    val firstActionIsEpgSource = !freeBlockHasAction && sources.isEmpty() && epgSources.isNotEmpty()
    val playlistFieldIsFirst = !freeBlockHasAction && sources.isEmpty() && epgSources.isEmpty()
    val playlistFieldRequester = if (playlistFieldIsFirst) initialFocusRequester else firstFieldFocusRequester
    val launchFileImport = rememberIptvFileImporter(
        onPicked = { name, bytes ->
            fileImportError = onImportLocalFile(name, bytes)
        },
        onError = { error -> fileImportError = error }
    )
    // Recovery target. Deliberately the LOAD card and NOT a text field: see
    // the recovery block below — re-focusing a field re-opens the IME.
    val recoveryFocusRequester = remember { FocusRequester() }
    val panelFocusManager = LocalFocusManager.current

    // Initial focus grab with retry. A single awaitFrame + requestFocus
    // silently misses when the field hasn't attached yet (large overlay,
    // busy first frame), and focus then falls through to controls BEHIND
    // the panel (group chips) on the next key press. Retry a few frames —
    // the same pattern the guide's row-focus flows use.
    // NOTE: requestFocus() returns false (no exception) when focus can't
    // transfer to an unattached/not-yet-focusable node, so success is the
    // RETURN VALUE, not runCatching's isSuccess — that only ever means "no
    // exception thrown", which is always true, so the loop used to exit
    // after ONE frame with focus still stranded and the action row
    // unreachable by D-pad.
    LaunchedEffect(Unit) {
        var focused = false
        var attempts = 0
        while (!focused && attempts < 12) {
            awaitFrame()
            focused = runCatching { initialFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }

    // Focus recovery. The grab above only covers the first frames: on Fire TV
    // the leanback IME takes window focus while it is open, and when it closes
    // Compose can come back with no focused node at all — the next D-pad press
    // then starts a fresh search from the root and lands on the group chips
    // behind the panel (which the containment below cannot stop, because that
    // press never starts from inside the panel).
    //
    // Two rules keep this from turning into a trap:
    //  - A loss that arrives while another window owns focus is ignored. The
    //    leanback IME is a window of its own, so "nothing focused" then is
    //    just the keyboard being up — acting on it fights the field the user
    //    is typing into.
    //  - Focus goes back to a CARD, never a text field. A field that gains
    //    focus opens the IME, so restoring onto one made Back only ever close
    //    the keyboard again — the panel looked impossible to leave, and every
    //    further Back press re-opened it.
    //
    // Window focus is read in composition (it is snapshot state), so the
    // effect re-runs when the IME gives focus back and the restore still
    // happens then — without that, the one shot would be spent on the ignored
    // loss and focus would stay stranded.
    //
    // The two-frame grace matters: a hand-off between two of the panel's own
    // children can report "nothing focused" for a frame, and restoring on that
    // would yank focus on every ordinary D-pad move.
    var panelHasFocus by remember { mutableStateOf(false) }
    var focusRestores by remember { mutableStateOf(0) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focusRestores, windowFocused) {
        if (focusRestores == 0) return@LaunchedEffect
        if (!windowFocused) return@LaunchedEffect
        awaitFrame()
        awaitFrame()
        // Only when this panel is the one that should own focus: inline it
        // shares the screen with the header (Up must still reach it), and a
        // dialog opened from the panel owns focus until it closes.
        if (containFocus && !panelHasFocus) {
            // The stored chapter is older than this frame: focus was handed
            // back deliberately, and the panel's first field is what should
            // have it. Requested once with the answer discarded, the restore
            // silently did not happen whenever the field was a frame late,
            // leaving the D-pad on nothing - so it is retried until it lands.
            var landed = false
            var attempts = 0
            while (!landed && attempts < 8) {
                awaitFrame()
                landed = runCatching { recoveryFocusRequester.requestFocus() }
                    .getOrDefault(false)
                attempts++
            }
        }
    }

    // When the panel goes away (SETUP toggled, playlist loaded) its fields
    // must not keep view focus: a still-focused (now invisible) field keeps
    // consuming D-pad events and the screen appears dead to navigation.
    DisposableEffect(Unit) {
        onDispose { panelFocusManager.clearFocus(force = true) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .focusGroup()
            .onFocusChanged { state ->
                panelHasFocus = state.hasFocus
                if (!state.hasFocus && containFocus) focusRestores++
            }
            .then(
                if (containFocus) {
                    // The overlay covers the guide but does not own its focus, so
                    // a search past the panel's edge used to land on the group
                    // chips behind it. Canceling the exit keeps the press
                    // inside — the panel leaves with Back, not with the D-pad.
                    Modifier.focusProperties { onExit = { cancelFocusChange() } }
                } else {
                    Modifier
                }
            )
            .kbDialogPlate()
            .padding(18.dp)
    ) {
        Text(
            text = stringResource(R.string.guide_playlist_setup),
            color = KBAccentText,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )

        Text(
            text = if (playlistUrl.isBlank()) {
                stringResource(R.string.guide_enter_an_m3u_url_to_load_channels)
            } else {
                // A1: host only - never the raw credential URL.
                GuideRefreshStatus.sourceLabel(playlistUrl)
                    .ifBlank { stringResource(R.string.guide_playlist_setup_2) }
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )

        // The free lineup, offered where a viewer with no playlist lands and
        // administered where the sources live. It is an on-ramp, not a
        // replacement: a profile with its own playlist only ever sees the
        // install row, never the offer (see FreeLineup).
        FreeLineupSetupBlock(
            installed = freeLineupInstalled,
            installing = freeLineupInstalling,
            failed = freeLineupFailed,
            noPlaylist = playlist == null,
            repair = freeLineupRepair,
            onRepair = onRepairFreeLineup,
            onInstall = onInstallFreeLineup,
            onRemove = { pendingRemoveFree = true },
            onAddPlaylist = {
                runCatching { playlistFieldRequester.requestFocus() }
            },
            initialFocusRequester = if (freeBlockHasAction) initialFocusRequester else null
        )

        // The free block's last row is a KBCard (the offer card, or the
        // installed row's Remove pill) and every KBCard grows and lights a
        // 12dp glow past its own bounds on focus. Flush against the source
        // rows below, the first row's Remove pill - drawn after this block,
        // so on top of it - sat on the focused card's bottom border. 16dp is
        // the same room rule the landing insets use (glow + the scale's
        // growth, see KBFocusRowInset), so focus and the pill never meet.
        if (sources.isNotEmpty()) Spacer(modifier = Modifier.height(16.dp))

        // What is installed, above the fields that edit it. One Remove per
        // source, now behind a named confirm + undo (A2; confirm lives in
        // PlaylistSourceRows so this exact wiring line stays the one call).
        CompositionLocalProvider(
            LocalPlaylistSourceFocus provides SetupSourceFocus(
                initial = if (firstActionIsSourceRemove) initialFocusRequester else null,
                fallback = playlistFieldRequester
            )
        ) {
            PlaylistSourceRows(sources = sources, onRemove = onRemoveSource)
        }
        if (sources.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            PlaylistSourceStateRows(
                sources = sources,
                disabledUrls = disabledSourceUrls,
                failures = extraPlaylistFailures,
                onToggle = onToggleSource,
                onMove = onMoveSource
            )
        }
        if (epgSources.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            CompositionLocalProvider(
                LocalEpgSourceFocus provides SetupSourceFocus(
                    initial = if (firstActionIsEpgSource) initialFocusRequester else null,
                    fallback = playlistFieldRequester
                )
            ) {
                EpgSourceRows(
                    sources = epgSources,
                    onRemove = onRemoveEpgSource,
                    guideStatus = guideStatus,
                    use24Hour = use24Hour,
                    disabledUrls = disabledSourceUrls,
                    onToggle = onToggleEpgSource,
                    onMove = onMoveEpgSource
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        NativeUrlField(
            value = playlistUrl,
            label = stringResource(R.string.guide_playlist_url),
            onValueChange = onPlaylistUrlChanged,
            revealed = revealedField == "playlistUrl",
            onToggleReveal = { toggleReveal("playlistUrl") },
            modifier = Modifier.fillMaxWidth(),
            focusRequester = playlistFieldRequester,
            keepFocusOnDone = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        NativeUrlField(
            value = epgUrl,
            label = stringResource(R.string.guide_epg_url_optional),
            onValueChange = onEpgUrlChanged,
            revealed = revealedField == "epgUrl",
            onToggleReveal = { toggleReveal("epgUrl") },
            modifier = Modifier.fillMaxWidth(),
            focusRequester = epgFieldFocusRequester,
            keepFocusOnDone = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Secondary EPG sources, one per line, merged with the primary
        // guide so channels missing from one source can still match the
        // other. Matching keys off each source's own URL, exactly like the
        // extra-playlists merge below.
        Text(
            text = stringResource(R.string.guide_extra_epg_urls_optional_one_per_line),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Multiline: the label above says one per line, so Enter has to
            // insert a newline here instead of ending the session (see
            // KBTextField). Pressing Enter on a TV IME is what the field
            // promised and could not do while it was single-line.
            KBTextField(
                value = extraEpgUrls,
                onValueChange = onExtraEpgUrlsChanged,
                placeholder = stringResource(R.string.guide_http_host_second_guide_xml),
                semanticsLabel = stringResource(R.string.guide_extra_epg_urls_optional_one_per_line),
                keepFocusOnDone = true,
                openKeyboardOnFocus = false,
                keyboardType = KeyboardType.Uri,
                multiline = true,
                visualTransformation = secretFieldTransformation(
                    revealedField == "extraEpgUrls"
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            KBPasteChip(
                onPaste = {
                    onExtraEpgUrlsChanged(IptvSetupRules.appendPastedLine(extraEpgUrls, it))
                },
                contentDescription = stringResource(R.string.guide_paste_extra_line)
            )
            Spacer(modifier = Modifier.width(8.dp))
            SetupRevealChip(
                revealed = revealedField == "extraEpgUrls",
                onToggle = { toggleReveal("extraEpgUrls") }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Optional extra M3U sources, one per line: "<url>|<name>" to give
        // a source a display name. Merged into the lineup after the
        // primary playlist loads; a source that fails to load is skipped
        // without taking down the rest.
        Text(
            text = stringResource(R.string.guide_extra_playlists_optional_one_url_per_line),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            KBTextField(
                value = extraPlaylistUrls,
                onValueChange = onExtraPlaylistUrlsChanged,
                placeholder = stringResource(R.string.guide_http_host_other_m3u_name),
                semanticsLabel = stringResource(R.string.guide_extra_playlists_optional_one_url_per_line),
                keepFocusOnDone = true,
                openKeyboardOnFocus = false,
                // Same list semantics as the EPG field directly above.
                multiline = true,
                visualTransformation = secretFieldTransformation(
                    revealedField == "extraPlaylistUrls"
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            KBPasteChip(
                onPaste = {
                    onExtraPlaylistUrlsChanged(
                        IptvSetupRules.appendPastedLine(extraPlaylistUrls, it)
                    )
                },
                contentDescription = stringResource(R.string.guide_paste_extra_line)
            )
            Spacer(modifier = Modifier.width(8.dp))
            SetupRevealChip(
                revealed = revealedField == "extraPlaylistUrls",
                onToggle = { toggleReveal("extraPlaylistUrls") }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // TV-safe input, shared KB field: leanback IME allowed, D-pad
        // escape, Enter = Done. PASTE chip for the URL fields below.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            KBTextField(
                value = playlistName,
                onValueChange = onPlaylistNameChanged,
                placeholder = stringResource(R.string.guide_playlist_name),
                semanticsLabel = stringResource(R.string.guide_playlist_name),
                keepFocusOnDone = true,
                openKeyboardOnFocus = false,
                visualTransformation = secretFieldTransformation(
                    revealedField == "playlistName"
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            KBPasteChip(onPaste = { onPlaylistNameChanged(it) })
            Spacer(modifier = Modifier.width(8.dp))
            SetupRevealChip(
                revealed = revealedField == "playlistName",
                onToggle = { toggleReveal("playlistName") }
            )
        }

        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                color = KBDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        if (!guideError.isNullOrBlank()) {
            Text(
                text = guideError,
                color = KBRust,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        // The live progress line, WHILE the pass runs as well as after it.
        //
        // It used to be gated on `!isImportingGuide`, i.e. the one screen the
        // viewer cannot leave was the one screen that hid the numbers: a running
        // pass read as the button saying IMPORTING… and nothing else (the field
        // report - a six-source import on a TV guest, with LOAD refused for its
        // whole duration). A finished pass still prints its outcome here ("Imported
        // N programs", "Guide unchanged on server", or the cancel), because a pass
        // that ends in a `304` or a cancel must not read as a silent return to
        // zero.
        if (guideImportLabel.isNotBlank()) {
            Text(
                text = if (isImportingGuide) {
                    stringResource(R.string.guide_importing_guide, guideImportLabel)
                } else {
                    guideImportLabel
                },
                color = if (isImportingGuide) KBAccentText else KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        // Which source last landed here, and whether the background refresh
        // has given up: the two facts that say a guide is going stale BEFORE
        // it reads blank, on the screen that owns the button that fixes it.
        if (guideStatus.lastGoodLabel(use24Hour).isNotBlank()) {
            Text(
                text = guideStatus.lastGoodLabel(use24Hour),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        if (guideStatus.failing || guideStatus.storageFailure != null) {
            Text(
                text = if (guideStatus.storageFailure == null) {
                    GuideRefreshStatus.FAILING_LABEL
                } else {
                    GuideRefreshStatus.failureLabel(guideStatus.storageFailure)
                },
                color = KBRust,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (playlistUrl.isNotBlank()) {
            CompactSetupDiagnostics(
                diagnosticsText = buildSetupDiagnosticsText(
                    playlistUrl = playlistUrl,
                    epgUrl = epgUrl,
                    playlistName = playlistName,
                    playlist = playlist,
                    channelCount = channelCount,
                    isImportingGuide = isImportingGuide,
                    guideImportLabel = guideImportLabel,
                    extraEpgUrls = extraEpgUrls
                )
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Batch G3/G4 entry doors: copy sources from another profile
            // (adult destination only), or import a local M3U/XMLTV file.
            if (copySourcesAllowed) {
                KBCard(onClick = { showCopySources = true }) {
                    Text(
                        text = stringResource(R.string.guide_copy_sources_title),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
            }
            KBCard(onClick = {
                fileImportError = null
                launchFileImport()
            }) {
                Text(
                    text = stringResource(R.string.guide_file_import),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }
            KBCard(onClick = onApplyDraft) {
                Text(
                    text = stringResource(R.string.addons_apply),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }

            // Carries the recovery requester: this card is where focus lands
            // when the panel has lost it entirely (see the recovery block).
            KBCard(onClick = onLoad, modifier = Modifier.focusRequester(recoveryFocusRequester)) {
                Text(
                    text = if (isLoading) stringResource(R.string.guide_loading) else stringResource(R.string.guide_load),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }

            KBCard(onClick = onReload) {
                Text(
                    text = stringResource(R.string.guide_reload),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }

            if (epgUrl.isNotBlank() || extraEpgUrls.isNotBlank()) {
                KBCard(onClick = onImportGuide) {
                    Text(
                        text = if (isImportingGuide) stringResource(R.string.bingecat_lists_importing) else stringResource(R.string.guide_import_epg),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
            }

            // The way out of a long pass, and the only one that does not need
            // the app killed. Present only while a pass is running - a permanent
            // CANCEL beside IMPORT EPG would read as a second, contradictory
            // action. It stops THIS pass (the one the viewer can see), including
            // one an entry trigger or a migration started (see
            // IptvViewModel.cancelGuideImport).
            if (isImportingGuide) {
                KBCard(onClick = onCancelGuideImport) {
                    Text(
                        text = stringResource(R.string.guide_cancel_import),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
            }

            if (playlist != null) {
                KBCard(onClick = onManageHidden) {
                    Text(
                        text = stringResource(R.string.guide_hidden_items),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
                // Batch F manager doors: favorites, recents and channel overrides.
                KBCard(onClick = onManageFavorites) {
                    Text(
                        text = stringResource(R.string.guide_favorites_manager),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
                KBCard(onClick = onManageRecents) {
                    Text(
                        text = stringResource(R.string.guide_recents_manager),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
                KBCard(onClick = onManageOverrides) {
                    Text(
                        text = stringResource(R.string.guide_overrides_title),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
            }

            KBCard(onClick = { pendingClear = true }) {
                Text(
                    text = stringResource(R.string.addons_clear),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }
        }

        Text(
            text = stringResource(R.string.guide_file_import_hint),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 6.dp)
        )
        if (copyNotice) {
            Text(
                text = stringResource(R.string.guide_copy_sources_copied),
                color = KBAccentText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        localFileImportErrorText(fileImportError)?.let { message ->
            Text(
                text = message,
                color = KBDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        if (showCopySources) {
            CopySourcesDialog(
                profiles = copyProfiles,
                onPreview = onPreviewCopySources,
                onCopy = onCopySources,
                onDismiss = { showCopySources = false },
                onCopied = {
                    showCopySources = false
                    copyNotice = true
                }
            )
        }

        // A2 confirmations. The dialog is inside the panel composition so it
        // closes with the panel and never survives a Back out.
        if (pendingRemoveFree) {
            GuideConfirmDialog(
                title = stringResource(R.string.guide_remove_free_tv),
                body = stringResource(R.string.guide_remove_free_tv_body),
                confirmLabel = stringResource(R.string.action_remove),
                onConfirm = {
                    pendingRemoveFree = false
                    onRemoveFreeLineup()
                },
                onDismiss = { pendingRemoveFree = false }
            )
        }
        if (pendingClear) {
            GuideConfirmDialog(
                title = stringResource(R.string.addons_clear),
                body = stringResource(R.string.guide_clear_body),
                confirmLabel = stringResource(R.string.addons_clear),
                onConfirm = {
                    pendingClear = false
                    onClear()
                },
                onDismiss = { pendingClear = false }
            )
        }
        if (draftWarning) {
            GuideConfirmDialog(
                title = stringResource(R.string.guide_url_warning_title),
                body = stringResource(R.string.guide_url_warning_body),
                confirmLabel = stringResource(R.string.addons_apply),
                onConfirm = onConfirmDraftWarning,
                onDismiss = onDismissDraftWarning
            )
        }
    }
}

/** C1: dirty-draft leave choice: Apply / Discard / Stay. */
@Composable
private fun DraftLeaveDialog(
    onApply: () -> Unit,
    onDiscard: () -> Unit,
    onStay: () -> Unit
) {
    Dialog(onDismissRequest = onStay) {
        KBDialogPanel(title = stringResource(R.string.guide_draft_leave_title), width = 480.dp) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                com.kennyb1201.kbstream.ui.components.KBButton(
                    label = stringResource(R.string.guide_draft_leave_apply),
                    onClick = onApply,
                    modifier = Modifier.weight(1f)
                )
                com.kennyb1201.kbstream.ui.components.KBButton(
                    label = stringResource(R.string.guide_draft_leave_discard),
                    onClick = onDiscard,
                    danger = true,
                    modifier = Modifier.weight(1f)
                )
            }
            com.kennyb1201.kbstream.ui.components.KBButton(
                label = stringResource(R.string.guide_draft_leave_stay),
                onClick = onStay,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** G1: retries a focus request until its recomposed target has attached. */
private suspend fun requestFocusWhenAttached(
    requester: FocusRequester,
    attempts: Int = 10
) {
    var landed = false
    var tries = 0
    while (!landed && tries < attempts) {
        awaitFrame()
        landed = runCatching { requester.requestFocus() }.getOrDefault(false)
        tries++
    }
}

/** A2: one confirm dialog shared by every destructive setup action. */
@Composable
private fun GuideConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = title, width = 460.dp) {
            Text(
                text = body,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                KBButton(
                    label = confirmLabel,
                    onClick = onConfirm,
                    danger = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** G3: picks a source profile, unlocks a PIN gate only when needed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopySourcesDialog(
    profiles: List<com.kennyb1201.kbstream.data.sync.ProfileManager.Profile>,
    onPreview: (String, String?) -> IptvSourceCopy.Snapshot?,
    onCopy: (String, String?) -> Boolean,
    onDismiss: () -> Unit,
    onCopied: () -> Unit
) {
    val first = profiles.firstOrNull()
    var sourceId by remember(profiles) { mutableStateOf(first?.id) }
    var sourcePin by remember { mutableStateOf("") }
    var verifiedPin by remember { mutableStateOf<String?>(null) }
    var sourceUnlocked by remember(profiles) {
        mutableStateOf(first?.let { !IptvSourceCopy.requiresPin(it) } ?: false)
    }
    var snapshot by remember { mutableStateOf<IptvSourceCopy.Snapshot?>(null) }
    var pinError by remember { mutableStateOf(false) }

    LaunchedEffect(sourceId, sourceUnlocked) {
        val id = sourceId ?: return@LaunchedEffect
        if (!sourceUnlocked) return@LaunchedEffect
        onPreview(id, verifiedPin)?.let { snapshot = it }
    }

    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.guide_copy_sources_title),
            width = 560.dp
        ) {
            Text(
                text = stringResource(R.string.guide_copy_sources_blurb),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            if (profiles.isEmpty()) {
                Text(
                    text = stringResource(R.string.guide_copy_sources_no_profile),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp)
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    profiles.forEach { profile ->
                        val isSelected = profile.id == sourceId
                        KBCard(
                            onClick = {
                                sourceId = profile.id
                                sourcePin = ""
                                verifiedPin = null
                                pinError = false
                                snapshot = null
                                sourceUnlocked = !IptvSourceCopy.requiresPin(profile)
                            },
                            modifier = Modifier.semantics { selected = isSelected }
                        ) {
                            Text(
                                text = profile.name,
                                color = if (isSelected) KBAccentText else KBTextHi,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else null,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                            )
                        }
                    }
                }

                val selected = profiles.firstOrNull { it.id == sourceId }
                if (!sourceUnlocked && selected != null) {
                    Text(
                        text = stringResource(R.string.profile_picker_enter_pin_title),
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    KBTextField(
                        value = sourcePin,
                        onValueChange = {
                            sourcePin = it.filter(Char::isDigit).take(4)
                            pinError = false
                        },
                        placeholder = stringResource(R.string.trakt_pin_placeholder),
                        semanticsLabel = stringResource(R.string.profile_picker_enter_pin_title),
                        visualTransformation =
                            androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        openKeyboardOnFocus = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                    if (pinError) {
                        Text(
                            text = stringResource(R.string.profile_pin_incorrect),
                            color = KBDanger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    KBButton(
                        label = stringResource(R.string.guide_copy_sources_unlock),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        val result = onPreview(selected.id, sourcePin)
                        if (result != null) {
                            verifiedPin = sourcePin
                            snapshot = result
                            sourceUnlocked = true
                            pinError = false
                        } else {
                            pinError = true
                        }
                    }
                }

                if (sourceUnlocked) {
                    val snap = snapshot
                    if (snap == null) {
                        // Preview loads on the first frame after unlock.
                    } else if (!snap.hasSources) {
                        Text(
                            text = stringResource(R.string.guide_copy_sources_empty),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    } else {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            (snap.playlistLabels + snap.guideLabels).forEach { label ->
                                Text(
                                    text = label,
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        KBButton(
                            label = stringResource(R.string.guide_copy_sources_action),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            val id = sourceId
                            if (id != null && onCopy(id, verifiedPin)) {
                                onCopied()
                            } else {
                                pinError = true
                            }
                        }
                    }
                }
            }
            KBButton(
                label = stringResource(R.string.action_cancel),
                modifier = Modifier.padding(top = 12.dp)
            ) { onDismiss() }
        }
    }
}

/** G4: shared playlist link offer (Add as draft / cancel). */
@Composable
private fun SharePlaylistOfferDialog(
    onAdd: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.guide_share_offer_title),
            width = 480.dp
        ) {
            Text(
                text = stringResource(R.string.guide_share_offer_body),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp)
            ) {
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                KBButton(
                    label = stringResource(R.string.guide_share_offer_add),
                    onClick = onAdd,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** A1: per-field reveal toggle. */
@Composable
private fun SetupRevealChip(revealed: Boolean, onToggle: () -> Unit) {
    KBCard(onClick = onToggle) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = null,
                tint = KBTextHi,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(if (revealed) R.string.guide_mask_field else R.string.guide_reveal_field),
                color = KBTextHi,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

/**
 * The free-lineup row on the setup form: the offer when it is absent, the
 * installed entry with its Remove action when it is present.
 *
 * Three doors lead here (the no-playlist Live TV screen, the Sports Hub's
 * missing-lineup notice, and this form) and all of them call the same
 * `installFreeLineup()` - this block is only the form's own door.
 *
 * The wording carries the two things that keep it honest: the lineup is
 * "built-in", and a failed attempt says the FREE LINEUP failed rather than
 * leaving an empty guide to imply the profile has channels it cannot show.
 */
@Composable
private fun FreeLineupSetupBlock(
    installed: Boolean,
    installing: Boolean,
    failed: Boolean,
    noPlaylist: Boolean,
    repair: FreeLineup.RepairPlan? = null,
    onRepair: () -> Unit = {},
    onInstall: () -> Unit,
    onRemove: () -> Unit,
    onAddPlaylist: () -> Unit,
    initialFocusRequester: FocusRequester? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (installed) {
            val freeRemoveLabel = stringResource(
                R.string.guide_remove_source_named,
                FreeLineup.installedLabel
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = FreeLineup.installedLabel,
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (installing) {
                            stringResource(R.string.guide_loading_the_free_channels)
                        } else {
                            // Says US-only, so a channel the viewer finds on
                            // the iptv-org site but not in the app is explained
                            // rather than mysterious (see FreeLineup.isUsChannel).
                            stringResource(
                                R.string.guide_us_channels_only_news_local_stations_and_2
                            )
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                com.kennyb1201.kbstream.ui.components.KBButton(
                    label = stringResource(R.string.action_remove),
                    modifier = (if (initialFocusRequester != null) {
                        Modifier.focusRequester(initialFocusRequester)
                    } else {
                        Modifier
                    }).semantics { contentDescription = freeRemoveLabel },
                    onClick = onRemove
                )
            }
            if (failed) {
                Text(
                    text = stringResource(R.string.guide_the_free_lineup_didnt_load_check_the),
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            if (repair?.needsRepair == true) {
                Spacer(modifier = Modifier.height(8.dp))
                KBCard(onClick = onRepair) {
                    Text(
                        text = stringResource(R.string.guide_free_tv_repair),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        } else if (FreeLineup.builtInOfferAllowed) {
            KBCard(
                onClick = if (installing) ({}) else onInstall,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (initialFocusRequester != null) {
                            Modifier.focusRequester(initialFocusRequester)
                        } else {
                            Modifier
                        }
                    )
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
                    Text(
                        text = when {
                            installing -> stringResource(R.string.sports_installing_free_tv)
                            noPlaylist -> stringResource(R.string.sports_watch_free_channels)
                            else -> stringResource(R.string.guide_add_free_tv_built_in)
                        },
                        color = if (installing) KBTextLo else KBAccentText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = stringResource(R.string.guide_us_channels_only_news_local_stations_and),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (noPlaylist) {
                Spacer(modifier = Modifier.height(8.dp))
                KBCard(onClick = onAddPlaylist) {
                    Text(
                        text = stringResource(R.string.guide_add_your_playlist),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                if (failed) {
                    Text(
                        text = stringResource(R.string.guide_the_free_lineup_didnt_load_check_the),
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            } else if (failed) {
                Text(
                    text = stringResource(R.string.guide_the_free_lineup_didnt_load_check_the),
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            if (repair?.needsRepair == true) {
                Spacer(modifier = Modifier.height(8.dp))
                KBCard(onClick = onRepair) {
                    Text(
                        text = stringResource(R.string.guide_free_tv_repair),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

/**
 * The installed playlists, one row each, each with its own Remove.
 *
 * A view over the storage that already exists (see [PlaylistSources]): the text
 * fields below stay the add/edit path, and CLEAR stays the whole-form reset. A
 * row carries the source's name (or its URL when it has none) and whether it is
 * the main source or an extra, so "why is this channel here" has an answer on
 * the same screen as the fields.
 *
 * The free lineup is deliberately absent: its block above administers it, with
 * a Remove that also takes its guide entry out. Nothing renders when there are
 * no sources - that is the offer's state, and a heading over an empty list would
 * read as an error.
 */
@Composable
private fun PlaylistSourceRows(
    sources: List<PlaylistSources.Source>,
    onRemove: (PlaylistSources.Source) -> Unit,
    initialFocusRequester: FocusRequester? = null,
    fallbackFocusRequester: FocusRequester? = null
) {
    if (sources.isEmpty()) return
    val ambientFocus = LocalPlaylistSourceFocus.current
    val startFocusRequester = initialFocusRequester ?: ambientFocus?.initial
    val fallbackRequester = fallbackFocusRequester ?: ambientFocus?.fallback
    var pendingRemove by remember { mutableStateOf<PlaylistSources.Source?>(null) }
    // A6: a profile switch rebinds the source list; never confirm an outgoing
    // profile's source against the incoming profile.
    LaunchedEffect(sources) { pendingRemove = null }
    // G1: after a focused source is removed, focus lands on the successor's
    // named Remove (next row, else previous), or the labelled playlist field
    // when the last row went away.
    val sourceFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var pendingRemovedUrl by remember { mutableStateOf<String?>(null) }
    var pendingSuccessorUrl by remember { mutableStateOf<String?>(null) }
    var pendingUseFallback by remember { mutableStateOf(false) }
    LaunchedEffect(sources, pendingRemovedUrl) {
        val removed = pendingRemovedUrl ?: return@LaunchedEffect
        if (sources.any { it.url == removed }) return@LaunchedEffect
        pendingRemovedUrl = null
        val successor = pendingSuccessorUrl
        pendingSuccessorUrl = null
        val useFallback = pendingUseFallback
        pendingUseFallback = false
        val target = if (!useFallback && successor != null &&
            sources.any { it.url == successor }
        ) {
            sourceFocusRequesters[successor]
        } else {
            fallbackRequester
        }
        target?.let { requestFocusWhenAttached(it) }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        sources.forEachIndexed { index, source ->
            val ownRequester = remember(source.url) { FocusRequester() }
            val requester = if (index == 0 && startFocusRequester != null) {
                startFocusRequester
            } else {
                ownRequester
            }
            sourceFocusRequesters[source.url] = requester
            val removeLabel = stringResource(R.string.guide_remove_source_named, source.label)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .kbPillPanel()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = source.label,
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (source.isMain) stringResource(R.string.guide_main_playlist) else stringResource(R.string.guide_extra_playlist),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                com.kennyb1201.kbstream.ui.components.KBButton(
                    label = stringResource(R.string.action_remove),
                    modifier = Modifier
                        .focusRequester(requester)
                        .semantics { contentDescription = removeLabel },
                    onClick = { pendingRemove = source }
                )
            }
        }
    }
    pendingRemove?.let { source ->
        GuideConfirmDialog(
            title = stringResource(R.string.guide_remove_source_title),
            body = stringResource(
                R.string.guide_remove_source_body,
                GuideRefreshStatus.sourceLabel(source.url)
                    .ifBlank { stringResource(R.string.guide_playlist_setup_2) }
            ),
            confirmLabel = stringResource(R.string.action_remove),
            onConfirm = {
                val chosen = source
                val index = sources.indexOfFirst { it.url == chosen.url }
                val successor = sources.getOrNull(index + 1)?.url
                    ?: sources.getOrNull(index - 1)?.url
                pendingRemovedUrl = chosen.url
                pendingSuccessorUrl = successor
                pendingUseFallback = successor == null
                pendingRemove = null
                onRemove(chosen)
            },
            onDismiss = { pendingRemove = null }
        )
    }
}

/** C3/C4: per-source enable/disable, reorder and per-source failure status. */
@Composable
private fun PlaylistSourceStateRows(
    sources: List<PlaylistSources.Source>,
    disabledUrls: Set<String>,
    failures: Set<String>,
    onToggle: (PlaylistSources.Source, Boolean) -> Unit,
    onMove: (PlaylistSources.Source, Int) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        sources.forEachIndexed { index, source ->
            val disabled = disabledUrls.any { it.trim().equals(source.url.trim(), ignoreCase = true) }
            val failed = failures.any { it.trim().equals(source.url.trim(), ignoreCase = true) }
            val toggleLabel = stringResource(
                if (disabled) R.string.guide_a11y_enable_source
                else R.string.guide_a11y_disable_source,
                source.label
            )
            val toggleState = stringResource(
                if (disabled) R.string.guide_source_disabled_state
                else R.string.guide_source_enabled_state
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .kbPillPanel()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = source.label,
                        color = if (disabled) KBTextLo else KBTextHi,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (failed) {
                        Text(
                            text = stringResource(R.string.guide_source_failed),
                            color = KBDanger,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                com.kennyb1201.kbstream.ui.components.KBButton(
                    label = stringResource(if (disabled) R.string.guide_source_enable else R.string.guide_source_disable),
                    modifier = Modifier.semantics {
                        contentDescription = toggleLabel
                        stateDescription = toggleState
                    },
                    onClick = { onToggle(source, disabled) }
                )
                if (!source.isMain) {
                    val extraIndex = sources.take(index).count { !it.isMain }
                    val extraCount = sources.count { !it.isMain }
                    val moveUpLabel = stringResource(R.string.guide_move_source_up)
                    val moveDownLabel = stringResource(R.string.guide_move_source_down)
                    com.kennyb1201.kbstream.ui.components.KBButton(
                        label = "▲",
                        enabled = extraIndex > 0,
                        modifier = Modifier.semantics { contentDescription = moveUpLabel },
                        onClick = { onMove(source, -1) }
                    )
                    com.kennyb1201.kbstream.ui.components.KBButton(
                        label = "▼",
                        enabled = extraIndex < extraCount - 1,
                        modifier = Modifier.semantics { contentDescription = moveDownLabel },
                        onClick = { onMove(source, 1) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EpgSourceRows(
    sources: List<EpgSources.Source>,
    onRemove: (EpgSources.Source) -> Unit,
    guideStatus: GuideRefreshStatus,
    use24Hour: Boolean,
    disabledUrls: Set<String> = emptySet(),
    onToggle: (EpgSources.Source, Boolean) -> Unit = { _, _ -> },
    onMove: (EpgSources.Source, Int) -> Unit = { _, _ -> },
    initialFocusRequester: FocusRequester? = null,
    fallbackFocusRequester: FocusRequester? = null
) {
    if (sources.isEmpty()) return
    val ambientFocus = LocalEpgSourceFocus.current
    val startFocusRequester = initialFocusRequester ?: ambientFocus?.initial
    val fallbackRequester = fallbackFocusRequester ?: ambientFocus?.fallback
    var pendingRemove by remember { mutableStateOf<EpgSources.Source?>(null) }
    LaunchedEffect(sources) { pendingRemove = null }
    val sourceFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var pendingRemovedUrl by remember { mutableStateOf<String?>(null) }
    var pendingSuccessorUrl by remember { mutableStateOf<String?>(null) }
    var pendingUseFallback by remember { mutableStateOf(false) }
    LaunchedEffect(sources, pendingRemovedUrl) {
        val removed = pendingRemovedUrl ?: return@LaunchedEffect
        if (sources.any { it.url == removed }) return@LaunchedEffect
        pendingRemovedUrl = null
        val successor = pendingSuccessorUrl
        pendingSuccessorUrl = null
        val useFallback = pendingUseFallback
        pendingUseFallback = false
        val target = if (!useFallback && successor != null &&
            sources.any { it.url == successor }
        ) {
            sourceFocusRequesters[successor]
        } else {
            fallbackRequester
        }
        target?.let { requestFocusWhenAttached(it) }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        sources.forEachIndexed { index, source ->
            val ownRequester = remember(source.url) { FocusRequester() }
            val requester = if (index == 0 && startFocusRequester != null) {
                startFocusRequester
            } else {
                ownRequester
            }
            sourceFocusRequesters[source.url] = requester
            val toggleLabel = stringResource(
                if (source.enabled) R.string.guide_a11y_disable_source
                else R.string.guide_a11y_enable_source,
                source.label
            )
            val toggleState = stringResource(
                if (source.enabled) R.string.guide_source_enabled_state
                else R.string.guide_source_disabled_state
            )
            val removeLabel = stringResource(R.string.guide_remove_source_named, source.label)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .kbPillPanel()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = source.label,
                        color = if (source.enabled) KBTextHi else KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (source.isManaged) {
                            FreeLineup.installedLabel
                        } else if (source.isPrimary) {
                            stringResource(R.string.guide_epg_url)
                        } else {
                            stringResource(R.string.guide_extra_epg_sources_optional)
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                    val status = guideStatus.sourceStatusLabel(source.url, use24Hour)
                    if (status.isNotBlank()) {
                        Text(
                            text = status,
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                com.kennyb1201.kbstream.ui.components.KBButton(
                    label = stringResource(if (source.enabled) R.string.guide_source_disable else R.string.guide_source_enable),
                    modifier = Modifier.semantics {
                        contentDescription = toggleLabel
                        stateDescription = toggleState
                    },
                    onClick = { onToggle(source, !source.enabled) }
                )
                if (!source.isPrimary && !source.isManaged) {
                    val sourceIndex = sources.indexOf(source)
                    val extraIndex = sources.take(sourceIndex).count { !it.isPrimary && !it.isManaged }
                    val extraCount = sources.count { !it.isPrimary && !it.isManaged }
                    val moveUpLabel = stringResource(R.string.guide_move_source_up)
                    val moveDownLabel = stringResource(R.string.guide_move_source_down)
                    com.kennyb1201.kbstream.ui.components.KBButton(
                        label = "▲",
                        enabled = extraIndex > 0,
                        modifier = Modifier.semantics { contentDescription = moveUpLabel },
                        onClick = { onMove(source, -1) }
                    )
                    com.kennyb1201.kbstream.ui.components.KBButton(
                        label = "▼",
                        enabled = extraIndex < extraCount - 1,
                        modifier = Modifier.semantics { contentDescription = moveDownLabel },
                        onClick = { onMove(source, 1) }
                    )
                }
                com.kennyb1201.kbstream.ui.components.KBButton(
                    label = stringResource(R.string.action_remove),
                    modifier = Modifier
                        .focusRequester(requester)
                        .semantics { contentDescription = removeLabel },
                    onClick = { pendingRemove = source }
                )
            }
        }
    }
    pendingRemove?.let { source ->
        GuideConfirmDialog(
            title = stringResource(R.string.guide_remove_guide_source_title),
            body = stringResource(R.string.guide_remove_guide_source_body, source.label),
            confirmLabel = stringResource(R.string.action_remove),
            onConfirm = {
                val chosen = source
                val index = sources.indexOfFirst { it.url == chosen.url }
                val successor = sources.getOrNull(index + 1)?.url
                    ?: sources.getOrNull(index - 1)?.url
                pendingRemovedUrl = chosen.url
                pendingSuccessorUrl = successor
                pendingUseFallback = successor == null
                pendingRemove = null
                onRemove(chosen)
            },
            onDismiss = { pendingRemove = null }
        )
    }
}

@Composable
private fun NativeUrlField(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    revealed: Boolean = false,
    onToggleReveal: () -> Unit = {},
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    keepFocusOnDone: Boolean = false
) {
    // One shared KB field everywhere: same look, IME behavior, D-pad
    // escape, and Enter handling (see KBTextField).
    //
    // Manual IME mode (focus alone never opens the keyboard), like the
    // profile editor's long TV forms. This screen is auto-focused onto this
    // field, and an editable field that takes focus makes the leanback IME
    // open by itself — a full-screen window that answers Back by closing
    // itself and then reopening, because the field is still focused and
    // still editable. The form looked impossible to leave. Now focus lands
    // on it silently, OK starts editing, and Back/Done ends editing for
    // good (readOnly again), so the next Back reaches the screen.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        KBTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = label,
            semanticsLabel = label,
            modifier = Modifier.weight(1f),
            focusRequester = focusRequester,
            keepFocusOnDone = keepFocusOnDone,
            openKeyboardOnFocus = false,
            keyboardType = KeyboardType.Uri,
            visualTransformation = secretFieldTransformation(revealed)
        )
        Spacer(modifier = Modifier.width(8.dp))
        KBPasteChip(onPaste = onValueChange)
        Spacer(modifier = Modifier.width(8.dp))
        SetupRevealChip(revealed = revealed, onToggle = onToggleReveal)
    }
}


@Composable
private fun GuideHeader(
    title: String,
    channelCount: Int,
    selectedGroup: String,
    /**
     * Whether the count line under the title is drawn (F3). The grid drops it:
     * every sidebar row already shows its own group's count, and on grid the
     * title itself becomes the group name once the sidebar is away (F1f).
     */
    showMeta: Boolean = true,
    /**
     * The corner preview's state and its header toggle (F13d). Grid view only -
     * the list has no preview to show or hide.
     */
    previewEnabled: Boolean = true,
    showPreviewToggle: Boolean = true,
    onTogglePreview: (() -> Unit)? = null,
    previewMuted: Boolean = true,
    onTogglePreviewMute: (() -> Unit)? = null,
    showSetupButton: Boolean = true,
    onSetupClick: (() -> Unit)? = null,
    onSearchClick: (() -> Unit)? = null,
    onSportsClick: (() -> Unit)? = null,
    showViewToggle: Boolean = true,
    /**
     * Which view the toggle will switch AWAY from. The button's label is the
     * view you are in, so a viewer always knows what they are looking at.
     */
    guideView: GuideViewMode = GuideViewMode.LIST,
    onToggleView: (() -> Unit)? = null,
    /** Where Up out of the first grid row lands (F3g). */
    viewToggleRequester: FocusRequester? = null,
    /**
     * HEADER-TRAP F1a: what a DOWN on one of the buttons below does - bump the
     * screen's return signal, the same one the Row's handler bumps. Null on the
     * list, where DOWN from the header goes to the chips instead.
     */
    onDownReturn: (() -> Unit)? = null,
    /**
     * Fired when focus moves INTO the button row from outside it - the grid's
     * reclaim trigger (2026-12-05). Not fired by a move between two buttons:
     * that is a walk, not a gain.
     */
    onButtonFocusGain: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // HEADER-TRAP F1a/F1b: every button drives the return into the guide
    // itself, on top of the screen's Row handler. The Row handler stays as the
    // backstop; the preview pass runs the outermost handler first, so in the
    // ordinary case the Row's handler claims the press and this one never
    // runs. One press is one bump whichever handler sees it - the signal is a
    // counter, and the effect lands the same target twice harmlessly.
    val onDown = onDownReturn
    val downReturn: Modifier = if (guideView == GuideViewMode.GRID && onDown != null) {
        Modifier.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                onDown()
                true
            } else {
                false
            }
        }
    } else {
        Modifier
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            KBPageTitle(text = title)

            // The count is the CURRENT view's, so it has to say what it
            // counts. "412 channels • Sports" read as a playlist total with a
            // group name attached; on All the same words are the total. One
            // group's own count is stated as such instead.
            val meta = when {
                selectedGroup.isBlank() -> "$channelCount channels"
                selectedGroup == "All" -> "$channelCount channels • $selectedGroup"
                else -> "$channelCount in $selectedGroup"
            }

            if (showMeta) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = KBTextLo,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        // 2026-12-05: the gain is reported by the BUTTON that took it, not by an
        // aggregate on the row. The aggregate said "some descendant has focus"
        // and the field paste showed it saying so while the D-pad was on a grid
        // cell: each of those was a reclaim, i.e. the grid pulling focus back
        // off a row that never had it, and the viewer saw the cells scroll under
        // a press they did not make. `isFocused` is the button's own focus node,
        // the same state KBCard's glow already reads, so a gain is now a fact.
        //
        // A walk between two buttons is still not a gain: [headerHeldFocus] is
        // cleared only when the row loses the whole subtree.
        val headerHeldFocus = remember { mutableStateOf(false) }
        val buttonBlurWatcher = if (onButtonFocusGain != null) {
            Modifier.onFocusChanged { state ->
                if (!state.hasFocus) headerHeldFocus.value = false
            }
        } else {
            Modifier
        }
        val buttonGain: Modifier = if (onButtonFocusGain != null) {
            Modifier.onFocusChanged { state ->
                if (state.isFocused && !headerHeldFocus.value) {
                    headerHeldFocus.value = true
                    onButtonFocusGain()
                }
            }
        } else {
            Modifier
        }

        Row(
            modifier = Modifier
                .clip(KBShapePill)
                .background(KBPillSurface)
                .border(1.dp, KBHairline, KBShapePill)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .then(buttonBlurWatcher),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // The List / Grid toggle (F4): the glyph IS the state, the way the
            // word was - a grid icon while the grid is up, a list icon while the
            // list is, accent-tinted so the active view still reads. Same KBCard
            // and 12/9 padding as the icons beside it, so the header row's
            // footprint does not move, and a TalkBack name because an icon-only
            // button is silent otherwise. It sits first so the D-pad reaches it
            // before anything that navigates away.
            if (onToggleView != null && showViewToggle) {
                KBCard(
                    onClick = onToggleView,
                    modifier = if (viewToggleRequester != null) {
                        Modifier.focusRequester(viewToggleRequester)
                    } else {
                        Modifier
                    }.then(downReturn).then(buttonGain)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (guideView == GuideViewMode.GRID) {
                                Icons.Filled.GridView
                            } else {
                                Icons.AutoMirrored.Filled.List
                            },
                            contentDescription = if (guideView == GuideViewMode.GRID) {
                                stringResource(R.string.guide_list_view)
                            } else {
                                stringResource(R.string.guide_grid_view)
                            },
                            tint = KBAccentText,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            // F13d: the preview's only control. The eye is filled while the
            // preview is playing and struck through while it is off, so the
            // button says the state as well as the action.
            if (onTogglePreview != null && showPreviewToggle) {
                KBCard(onClick = onTogglePreview, modifier = downReturn.then(buttonGain)) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (previewEnabled) {
                                Icons.Filled.Visibility
                            } else {
                                Icons.Filled.VisibilityOff
                            },
                            contentDescription = if (previewEnabled) {
                                stringResource(R.string.guide_preview_off)
                            } else {
                                stringResource(R.string.guide_preview_on)
                            },
                            tint = if (previewEnabled) KBAccentText else KBTextHi,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            if (onTogglePreviewMute != null && showPreviewToggle && previewEnabled) {
                KBCard(onClick = onTogglePreviewMute, modifier = downReturn.then(buttonGain)) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (previewMuted) {
                                Icons.Filled.VolumeOff
                            } else {
                                Icons.Filled.VolumeUp
                            },
                            contentDescription = stringResource(R.string.remote_desc_mute),
                            tint = if (previewMuted) KBAccentText else KBTextHi,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            // The sports hub button: accent-tinted because it is the one action
            // here that leaves Live TV for a different screen, and it sits ahead
            // of search/setup so the D-pad reaches it first. The icon and its
            // TalkBack name ("Sports hub") are what name the destination now
            // that the word is gone - not the topic - so it is still clear this
            // leaves Live TV rather than filtering it. The soccer ball is the
            // phone guide header's own glyph for this action (see
            // GuideScreenMobile), so the two forms say it the same way.
            //
            // Icons, not words, and still a KBCard: the header's D-pad
            // treatment (focus border, glow, KBFocusCard scale) is the card's, so
            // only the content inside it changed. The Box is what centres the
            // glyph - KBCard's content is a ColumnScope, and a bare Icon would be
            // aligned by that column rather than by the button - and the 12/9
            // padding is the words' own, so the button footprint (and the header
            // row's height, and everything beside it) does not move. The
            // contentDescription is the TalkBack name the word label used to
            // provide; an icon-only button without one is silent.
            if (onSportsClick != null) {
                KBCard(onClick = onSportsClick, modifier = downReturn.then(buttonGain)) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SportsSoccer,
                            contentDescription = stringResource(R.string.guide_sports_hub),
                            tint = KBAccentText,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            if (onSearchClick != null) {
                // In the player overlay the view toggle is hidden, so the
                // header's focus requester lands on SEARCH instead - the first
                // visible header action there.
                val searchRequester = if (!showViewToggle && viewToggleRequester != null) {
                    Modifier.focusRequester(viewToggleRequester)
                } else {
                    Modifier
                }
                KBCard(onClick = onSearchClick, modifier = searchRequester.then(downReturn).then(buttonGain)) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = stringResource(R.string.search_field_label),
                            tint = KBTextHi,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            // SETUP is hidden in the player overlay (F3): playlist editing is
            // not reachable over video. Standalone it is always available.
            if (onSetupClick != null && showSetupButton) {
                KBCard(onClick = onSetupClick, modifier = downReturn.then(buttonGain)) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.guide_playlist_setup_2),
                            tint = KBTextHi,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            GuideHeaderClock()
        }
    }
}

@Composable
private fun GuideHeaderClock(modifier: Modifier = Modifier) {
    val time = rememberCurrentTimeLabel(rememberUse24HourClock())

    Column(
        modifier = modifier
            .clip(KBShapePill)
            .background(KBPillSurface)
            .border(1.dp, KBHairline, KBShapePill)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.End
    ) {
        Text(
            text = stringResource(R.string.guide_live_guide),
            style = MaterialTheme.typography.labelLarge,
            color = KBAccentText,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = time,
            style = MaterialTheme.typography.titleSmall,
            color = KBTextHi,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

@Composable
private fun CompactSetupDiagnostics(
    diagnosticsText: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .kbPillPanel(com.kennyb1201.kbstream.ui.theme.KBShapePanel)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = diagnosticsText,
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun GroupChip(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
){
    // A chip, not a card: the group strip is a run of interactive chips, so it
    // takes the chip corner and focus scale (10dp / 1.06) rather than the
    // 12dp / 1.015 card treatment (see KBShapeChip in Theme.kt).
    KBCard(
        onClick = onClick,
        onLongClick = onLongClick,
        focusedScale = KBFocusChip,
        shape = KBShapePill,
        modifier = modifier
            .onFocusChanged {
                if (it.isFocused) onFocus()
            }
            .semantics { this.selected = selected }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(
                    if (selected) KBAccent.copy(alpha = 0.18f) else Color.Transparent,
                    KBShapePill
                )
                .padding(horizontal = 13.dp, vertical = 8.dp)
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .background(KBAccent, CircleShape)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                color = KBTextHi,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ChannelRowCard(
    item: IptvChannelWithEpg,
    selected: Boolean,
    /** Its guide row has not been queried yet, so "no program" is unknown. */
    guidePending: Boolean = false,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    // No hand-rolled scale here any more. The row eased itself to 1.015 in a
    // graphicsLayer *on top of* the growth KBCard already applies, so a focused
    // channel grew 1.03 x 1.015 = 1.045 -- more than any other surface in the
    // app, on the widest rows in it, against the theme's own rule that a row
    // takes the 1.02 step. It now takes that step, and the press-in, from
    // KBCard like every other row. Batch E (fifth sweep): the idle 0.96 alpha
    // dim and the animated accent bar were removed - a static 3% dim put every
    // channel row in a graphics layer for no visible gain, and the bar only
    // needs the final focused/selected tint.
    val rowShape = KBShapeRow

    KBCard(
    onClick = onClick,
    onLongClick = onLongClick,
    shape = rowShape,
    // Horizontal inset keeps the focused border + glow from clipping
    // against the channel list's viewport edges (LazyColumn clips
    // children to its bounds; the glow paints outside the card bounds).
    focusedScale = KBFocusRow,
    modifier = modifier
        .padding(horizontal = 4.dp)
        .onFocusChanged {
            isFocused = it.isFocused
            if (it.isFocused) onFocused()
        }
) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .background(
                    when {
                        isFocused -> KBSurfaceRaised.copy(alpha = 0.96f)
                        selected -> KBSurfaceRaised.copy(alpha = 0.84f)
                        else -> KBSurface
                    }
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .clip(KBShapePill)
                    .background(
                        KBAccent.copy(
                            alpha = when {
                                isFocused -> 1f
                                selected -> 0.82f
                                else -> 0f
                            }
                        )
                    )
            )

            Spacer(modifier = Modifier.width(8.dp))

            ChannelLogo(item = item)

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.channel.displayName,
                        color = if (isFocused) KBAccentText else KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected || isFocused) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (item.isFavorite) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = stringResource(R.string.guide_favorite_channel),
                            tint = KBAccentText,
                            // 16dp, the same star as the channel rows' below
                            // (and every other favourite mark in the app): at
                            // 15dp this row's star sat a pixel smaller than the
                            // one on the row beneath it.
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .size(16.dp)
                        )
                    }
                }

                // Three states, not two: a program, a channel whose guide
                // was queried and genuinely has nothing on, and a channel
                // whose guide row is still being queried. The last one used
                // to read "No program data" as well, which made every group
                // switch (and first entry) look like the guide had lost all
                // its data for the second the query took to land.
                // The row and the panel below it now say the same thing for the
                // same absence: this one read "No program data" while the card
                // read "No guide data".
                // m7: a programme's title is unvetted text from the playlist,
                // and the channel filter only vets channel/group NAMES. On a
                // kid-locked-live-TV profile a rejected programme reads as
                // absent rather than by name.
                val nowTitle = item.now?.title
                    ?.takeIf { !KidsLiveTvFilter.programHidden(it, item.now?.description) }
                    ?: if (guidePending) {
                        stringResource(R.string.guide_loading_guide)
                    } else {
                        stringResource(R.string.guide_grid_no_guide)
                    }
                Text(
                    text = nowTitle,
                    color = when {
                        guidePending && item.now == null -> KBTextLo
                        isFocused -> KBTextHi
                        else -> KBTextLo
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }

            item.channel.tvgChno?.takeIf { it.isNotBlank() }?.let { chno ->
                Surface(
                    shape = KBShapeChip,
                    colors = SurfaceDefaults.colors(
                        containerColor = if (isFocused) KBVoid.copy(alpha = 0.54f) else KBVoid.copy(alpha = 0.44f),
                        contentColor = KBTextLo
                    ),
                    border = Border(
                        border = BorderStroke(
                            1.dp,
                            if (isFocused) KBAccent.copy(alpha = 0.18f) else KBTextLo.copy(alpha = 0.08f)
                        ),
                        shape = KBShapeChip
                    )
                ) {
                    Text(
                        text = chno,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelLogo(
    item: IptvChannelWithEpg,
    modifier: Modifier = Modifier.size(48.dp)
) {
    // F5: EPG-icon fallback through one rule, and a broken logo falls back to
    // the same initials plate as a missing one (shared with the phone).
    ChannelLogoPlate(
        logoUrl = ChannelLogos.bestLogoUrl(item.channel.logoUrl, item.epgChannel?.iconUrl),
        name = item.channel.displayName,
        modifier = modifier
    )
}

@Composable
private fun ChannelLogoPlate(
    logoUrl: String?,
    name: String,
    modifier: Modifier = Modifier.size(48.dp)
) {
    val safeLogoUrl = com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.autoFetchUrl(
        logoUrl,
        com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.Kind.LOGO
    )
    var failedUrl by remember(safeLogoUrl) { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .clip(KBShapeChip)
            .background(KBVoid.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center
    ) {
        if (!safeLogoUrl.isNullOrBlank() && failedUrl != safeLogoUrl) {
            AsyncImage(
                model = rememberLogoRequest(LocalContext.current, safeLogoUrl, 48f, 48f),
                contentDescription = name,
                contentScale = ContentScale.Fit,
                onError = { failedUrl = safeLogoUrl },
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(7.dp)
            )
        } else {
            Text(
                text = ChannelLogos.initials(name),
                color = KBTextLo,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun GuideDetailPanel(
    item: IptvChannelWithEpg,
    /** Its guide row has not been queried yet, so "no data" is unknown. */
    guidePending: Boolean = false,
    modifier: Modifier = Modifier
) {
    val nowMillis = rememberNowMillis()
    val use24Hour = rememberUse24HourClock()

    Column(
        modifier = modifier
            .fillMaxSize()
            .kbDialogPlate()
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            ChannelLogo(item = item, modifier = Modifier.size(44.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.channel.displayName,
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.isFavorite) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = stringResource(R.string.guide_favorite_channel),
                            tint = KBAccentText,
                            modifier = Modifier.padding(start = 6.dp).size(16.dp)
                        )
                    }
                }
                val subline = item.channel.groupTitle?.trim().orEmpty()
                if (subline.isNotBlank()) {
                    Text(
                        text = subline,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        NowNextPanel(
            item = item,
            nowMillis = nowMillis,
            use24Hour = use24Hour,
            guidePending = guidePending
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.sports_upcoming),
            color = KBTextLo,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        val upcoming = item.upcoming.take(4)
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (upcoming.isEmpty()) {
                KBStatusMessage(
                    title = when {
                        guidePending -> stringResource(R.string.guide_grid_loading)
                        item.epgMatchType == EpgMatchType.NO_MATCH ->
                            stringResource(R.string.guide_guide_not_matched)
                        else -> stringResource(R.string.guide_grid_no_guide)
                    },
                    message = when {
                        guidePending ->
                            stringResource(R.string.guide_program_information_for_this_channel_is_still)
                        item.epgMatchType == EpgMatchType.NO_MATCH ->
                            stringResource(R.string.guide_this_channel_did_not_match_the_xmltv)
                        else -> stringResource(R.string.guide_no_program_info)
                    },
                    loading = guidePending,
                    icon = KB_STATUS_ICON_EMPTY,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp)
                )
            } else {
                upcoming.forEach { program ->
                    Surface(
                        shape = KBShapeChip,
                        colors = SurfaceDefaults.colors(
                            containerColor = KBSurfaceRaised.copy(alpha = 0.95f),
                            contentColor = KBTextHi
                        ),
                        border = Border(
                            border = BorderStroke(1.dp, KBTextLo.copy(alpha = 0.18f)),
                            shape = KBShapeChip
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
    text = formatTimeRange(program.startUtcMillis, program.endUtcMillis, use24Hour),
    color = KBAccentText,
    style = MaterialTheme.typography.labelMedium,
    fontWeight = FontWeight.SemiBold,
    maxLines = 1,
    softWrap = false,
    overflow = TextOverflow.Clip,
    modifier = Modifier.width(132.dp)
)
                            
                            Text(
                                text = KidsLiveTvFilter.safeTitle(
                                    program.title,
                                    program.description
                                ) ?: "",
                                color = KBTextHi,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )

                            Text(
                                text = startsInLabelUi(program.startUtcMillis - nowMillis),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowNextPanel(
    item: IptvChannelWithEpg,
    nowMillis: Long,
    use24Hour: Boolean,
    /** Its guide row has not been queried yet, so "nothing on" is unknown. */
    guidePending: Boolean = false,
    modifier: Modifier = Modifier
) {
    // m7: see the row's own note. A rejected programme is DROPPED rather than
    // blanked to an empty line: "Nothing airing right now" is the same answer
    // this panel already gives for a channel with no guide row, and it is true
    // of what the profile may read.
    val nowProgram = item.now
        ?.takeIf { !KidsLiveTvFilter.programHidden(it.title, it.description) }
    val nextProgram = item.next
        ?.takeIf { !KidsLiveTvFilter.programHidden(it.title, it.description) }
    val nowProgress: Float? = nowProgram?.let { program ->
        val duration = (program.endUtcMillis - program.startUtcMillis).coerceAtLeast(1L)
        val fraction = (nowMillis - program.startUtcMillis).toFloat() / duration
        fraction.takeIf { it >= 0f && it <= 1f }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ProgramCard(
            label = stringResource(R.string.guide_now),
            title = nowProgram?.title
                ?: if (guidePending) {
                    stringResource(R.string.guide_loading_guide)
                } else {
                    stringResource(R.string.guide_nothing_airing_now)
                },
            time = nowProgram?.let {
                formatTimeRange(it.startUtcMillis, it.endUtcMillis, use24Hour)
            },
            badge = nowProgram?.let { remainingLabelUi(it.endUtcMillis - nowMillis) },
            progress = nowProgress,
            description = nowProgram?.description,
            modifier = Modifier.weight(1f)
        )

        ProgramCard(
            label = stringResource(R.string.guide_next),
            title = nextProgram?.title
                ?: if (guidePending) {
                    stringResource(R.string.guide_loading_guide)
                } else {
                    stringResource(R.string.guide_no_next_program)
                },
            time = nextProgram?.let {
                formatTimeRange(it.startUtcMillis, it.endUtcMillis, use24Hour)
            },
            badge = nextProgram?.let { startsInLabelUi(it.startUtcMillis - nowMillis) },
            description = nextProgram?.description,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ProgramCard(
    label: String,
    title: String,
    time: String?,
    badge: String? = null,
    progress: Float? = null,
    description: String?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = KBShapeCard,
        colors = SurfaceDefaults.colors(
            containerColor = KBSurfaceRaised,
            contentColor = KBTextHi
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp)
        ) {
            Text(
                text = label,
                color = KBAccentText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = title,
                color = KBTextHi,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )

            if (!time.isNullOrBlank()) {
                Text(
                    text = if (badge.isNullOrBlank()) {
                        time
                    } else {
                        stringResource(R.string.guide_time_badge, time, badge)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }

            progress?.let { fraction ->
                // The shared bar (this one was 3dp on a capsule clip with a
                // KBVoid track, where the same bar under a poster is 4dp with
                // a KBTextLo track). The 2% floor is kept: a program that has
                // only just started should still show that it has.
                KBProgressBar(
                    progress = fraction.coerceIn(0.02f, 1f),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun InlineErrorChip(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = KBShapePill,
        colors = SurfaceDefaults.colors(
            containerColor = KBSurfaceRaised.copy(alpha = 0.96f),
            contentColor = KBTextHi
        ),
        border = Border(
            border = BorderStroke(1.dp, KBAccent.copy(alpha = 0.45f)),
            shape = KBShapePill
        )
    ) {
        Text(
            text = message,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun HeaderEpgTrustDialog(
    url: String,
    onAdd: () -> Unit,
    onNotNow: () -> Unit
) {
    val host = remember(url) {
        runCatching { java.net.URI(url).host }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: url
    }
    Dialog(onDismissRequest = onNotNow) {
        KBDialogPanel(
            title = stringResource(R.string.guide_epg_url),
            subtitle = host
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                KBButton(label = stringResource(R.string.addons_add), onClick = onAdd)
                KBButton(label = stringResource(R.string.action_not_now), onClick = onNotNow)
            }
        }
    }
}

@Composable
private fun rememberNowMillis(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 30s cadence: guide progress / remaining labels don't need sub-minute
    // precision, and a slow tick keeps recomposition cost negligible.
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }

    return now
}

/**
 * The guide header's clock: the day, the date and the time.
 *
 * The date was missing, so a guide left open overnight said `Tue, 2:05 PM` on
 * Wednesday morning. The day and date are part of the same label (see
 * [DateFormats.dayClock]) and the tick that already refreshes the minute rolls
 * them together - nothing extra is read per frame.
 *
 * [use24Hour] is the viewer's setting, and it is part of the effect's key: a
 * toggle that arrives from the account has to re-render the label, not wait for
 * the next minute to happen to redraw it in the new shape.
 */
@Composable
private fun rememberCurrentTimeLabel(use24Hour: Boolean): String {
    val formatter = remember(use24Hour) { DateFormats.dayClock(use24Hour) }
    var timeLabel by remember(formatter) {
        mutableStateOf(DateFormats.now(formatter))
    }

    LaunchedEffect(formatter) {
        while (true) {
            timeLabel = DateFormats.now(formatter)
            delay(30_000)
        }
    }

    return timeLabel
}

@Composable
private fun ChannelActionsDialog(
    item: IptvChannelWithEpg,
    hasCatchup: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onHideChannel: () -> Unit,
    onHideGroup: () -> Unit,
    onOpenCatchup: () -> Unit,
    onToggleReminder: (() -> Unit)? = null,
    reminderActive: Boolean = false
) {
    Dialog(onDismissRequest = onDismiss) {
        // Heading, then the channel it acts on. Before this the panel had no
        // heading at all: the channel name sat where one belongs and the
        // dialog's own name ("Channel options") was a small gray line under it.
        KBDialogPanel(
            title = stringResource(R.string.guide_channel_options),
            subtitle = item.channel.displayName,
            width = 430.dp
        ) {
            if (hasCatchup) {
                KBButton(
                    label = stringResource(R.string.guide_catch_up_tv),
                    onClick = onOpenCatchup,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            onToggleReminder?.let { toggle ->
                KBButton(
                    label = if (reminderActive) {
                        stringResource(R.string.guide_remove_reminder)
                    } else {
                        stringResource(
                            R.string.guide_remind_me_next,
                            KidsLiveTvFilter.safeTitle(
                                item.next?.title,
                                item.next?.description
                            ) ?: stringResource(R.string.guide_next_program)
                        )
                    },
                    onClick = toggle,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            KBButton(
                label = if (item.isFavorite) {
                    stringResource(R.string.guide_remove_from_favorites)
                } else {
                    stringResource(R.string.guide_add_to_favorites)
                },
                onClick = onToggleFavorite,
                modifier = Modifier.fillMaxWidth()
            )
            KBButton(
                label = stringResource(R.string.guide_hide_channel),
                onClick = onHideChannel,
                modifier = Modifier.fillMaxWidth()
            )
            item.channel.groupTitle?.trim()?.takeIf { it.isNotBlank() }?.let { group ->
                KBButton(
                    label = stringResource(R.string.guide_hide_group, group),
                    onClick = onHideGroup,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            KBButton(
                label = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Catch-up (DVR) program list for one channel: fully-aired programs the
 * provider's DVR template can still serve, newest first. Empty state
 * explains why the list can be empty (provider advertises catch-up but has
 * no guide history in the window).
 */
@Composable
private fun CatchupDialog(
    channelName: String,
    programs: List<CatchupProgram>,
    loading: Boolean,
    /** Why the read failed, when it did - see [IptvViewModel.catchupError]. */
    error: String? = null,
    onDismiss: () -> Unit,
    onPlay: (CatchupProgram) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        CatchupPanel(
            channelName = channelName,
            programs = programs,
            loading = loading,
            error = error,
            onDismiss = onDismiss,
            onPlay = onPlay
        )
    }
}

@Composable
internal fun CatchupPanel(
    channelName: String,
    programs: List<CatchupProgram>,
    loading: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onPlay: (CatchupProgram) -> Unit
) {
    val use24Hour = rememberUse24HourClock()
    KBDialogPanel(title = stringResource(R.string.guide_catch_up_tv_2), subtitle = channelName) {

            if (loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 12.dp)
                ) {
                    KBSpinner(size = 20.dp, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.guide_loading_catch_up_programs),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else if (programs.isEmpty()) {
                // A failed read is its own sentence. Printing the "no EPG history"
                // advice for a provider that never answered sent the viewer off
                // to wait for an import that was not the problem.
                Text(
                    text = error ?: stringResource(R.string.guide_no_recent_catchup),
                    color = if (error != null) KBDanger else KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    programs.forEach { program ->
                        KBCard(onClick = { onPlay(program) }, shape = KBShapeRow, modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = KidsLiveTvFilter.safeTitle(
                                            program.title,
                                            program.description
                                        ) ?: "",
                                        color = KBTextHi,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    program.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                        Text(
                                            text = desc,
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = catchupWindowUi(
                                        program.startUtcMillis,
                                        program.endUtcMillis,
                                        use24Hour = use24Hour
                                    ),
                                    color = KBAccentText,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }

            KBCard(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_close), color = KBTextLo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
    }
}

/** One EPG title match bound to the visible channel it airs on. */
internal data class GuideProgramHit(
    val item: IptvChannelWithEpg,
    val program: EpgProgramRow
)

@Composable
internal fun ChannelSearchDialog(
    query: String,
    results: List<IptvChannelWithEpg>,
    /** Guide rows resolved so far, so a hit can show its now/next program. */
    guideItems: Map<String, IptvChannelWithEpg> = emptyMap(),
    programHits: List<GuideProgramHit> = emptyList(),
    /** Armed reminders, by the key the worker uses, so a hit can say so. */
    reminderKeys: Set<String> = emptySet(),
    /** Arms or disarms the reminder for one hit (see [programHitPress]). */
    onToggleProgramReminder: (GuideProgramHit) -> Unit = {},
    channelKey: (IptvChannelWithEpg) -> String,
    onQueryChanged: (String) -> Unit,
    /** Reports the query field's editing session as it starts and ends. */
    onInputEditingChanged: (Boolean) -> Unit,
    /** Ends that session when the screen decides a Back belonged to it. */
    endEditingSignal: Int,
    onPlay: (IptvChannelWithEpg) -> Unit,
    /** Ends the editing session or closes the overlay: the system Back. */
    onDismiss: () -> Unit,
    /** The CLOSE button: always closes, never ends a session. */
    onClose: () -> Unit,
    /** Reports whether this dialog's own window holds focus, for the Back decision. */
    onWindowFocusChanged: (Boolean) -> Unit = {}
) {
    // The viewer's clock, for the now/next times in a search hit and for a
    // program hit's window label.
    val use24Hour = rememberUse24HourClock()
    // Whether this device can run an in-app voice search at all - false on Fire
    // OS, which ships no recognizer (see [voiceSearchAvailable]).
    val voiceContext = androidx.compose.ui.platform.LocalContext.current
    val voiceSearchHere = remember(voiceContext) { voiceSearchAvailable(voiceContext) }

    // This dialog is its own window, so ITS focus - not the activity's - is the
    // trace of another window (the TV keyboard) sitting in front of the overlay.
    // Reported up so the screen's Back decision can ask (see handleSearchBack);
    // the activity's window is unfocused for as long as this dialog shows, so it
    // can never answer that question.
    val dialogWindowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(dialogWindowFocused) {
        onWindowFocusChanged(dialogWindowFocused)
    }

    // Enter/Done on the query field must not close the overlay: the results
    // live BELOW the field, so dismissing on Done dropped the user back on the
    // guide having never seen them (Back, which only closes the IME, was the
    // one press that revealed them). Instead Done keeps the dialog up and hands
    // the D-pad to the first hit; with no hits it lands on CLOSE so the press
    // is not a dead end.
    val firstResultFocusRequester = remember { FocusRequester() }
    val closeFocusRequester = remember { FocusRequester() }
    val hasHits = results.isNotEmpty() || programHits.isNotEmpty()

    // What a program hit's press DOES depends on the clock, so the dialog keeps
    // its own beat instead of freezing the answer it opened with: left open
    // across a start time it would otherwise offer a reminder for a program
    // already on air.
    var nowUtcMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(PROGRAM_HIT_CLOCK_MS)
            nowUtcMillis = System.currentTimeMillis()
        }
    }

    fun pressFor(hit: GuideProgramHit): ProgramHitPress = programHitPress(
        startUtcMillis = hit.program.startUtcMillis,
        endUtcMillis = hit.program.endUtcMillis,
        nowUtcMillis = nowUtcMillis,
        reminderSet = ReminderRules.reminderKey(
            hit.item.channel.id,
            hit.program.startUtcMillis
        ) in reminderKeys
    )
    // Grab focus on the first hit, retried across frames: the hit rows may not
    // have attached on the frame the query's last keystroke produced them.
    suspend fun focusFirstHit() {
        var focused = false
        var attempts = 0
        while (!focused && attempts < 8) {
            awaitFrame()
            focused = runCatching { firstResultFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    var submitTick by remember { mutableStateOf(0) }
    // Done on a non-blank query whose hits have not landed yet (the program
    // search is debounced) must not fall through to CLOSE and stay there: mark
    // the submit as waiting and hand the D-pad to the first hit when it arrives.
    var awaitingSubmitFocus by remember { mutableStateOf(false) }
    LaunchedEffect(submitTick) {
        if (submitTick == 0) return@LaunchedEffect
        when {
            hasHits -> {
                awaitingSubmitFocus = false
                focusFirstHit()
            }
            query.isBlank() -> {
                awaitingSubmitFocus = false
                // CLOSE is the answer to a blank query, but the row it lives on
                // is composed with the hits: an unverified request here is a
                // Done that leaves the D-pad on the field and no way out of
                // the dialog but Back, so it is confirmed across frames.
                var landed = false
                var attempts = 0
                while (!landed && attempts < 8) {
                    awaitFrame()
                    landed = runCatching { closeFocusRequester.requestFocus() }
                        .getOrDefault(false)
                    attempts++
                }
            }
            else -> awaitingSubmitFocus = true
        }
    }
    LaunchedEffect(hasHits) {
        if (!awaitingSubmitFocus || !hasHits) return@LaunchedEffect
        awaitingSubmitFocus = false
        focusFirstHit()
    }
    LaunchedEffect(query) {
        // Editing the query retires a pending submit: the debounced hits that
        // arrive next belong to what the viewer typed OVER, so they must not
        // yank focus to the first row after they moved on (HD-P2-9).
        awaitingSubmitFocus = false
    }

    Dialog(onDismissRequest = onDismiss) {
        ChannelSearchDialogPanel(
            query = query,
            results = results,
            guideItems = guideItems,
            programHits = programHits,
            channelKey = channelKey,
            onQueryChanged = onQueryChanged,
            onInputEditingChanged = onInputEditingChanged,
            endEditingSignal = endEditingSignal,
            onSubmit = { submitTick++ },
            onVoiceTranscript = { spoken ->
                onQueryChanged(spoken)
                submitTick++
            },
            pressFor = { hit -> pressFor(hit) },
            use24Hour = use24Hour,
            voiceSearchHere = voiceSearchHere,
            firstResultFocusRequester = firstResultFocusRequester,
            closeFocusRequester = closeFocusRequester,
            onToggleProgramReminder = onToggleProgramReminder,
            onPlay = onPlay,
            onClose = onClose
        )
    }
}

/**
 * The guide-search panel without its Dialog window, so geometry tests can
 * compose the exact panel layout directly and the clock ticker stays in the
 * window host.
 */
@Composable
internal fun ChannelSearchDialogPanel(
    query: String,
    results: List<IptvChannelWithEpg>,
    guideItems: Map<String, IptvChannelWithEpg>,
    programHits: List<GuideProgramHit>,
    channelKey: (IptvChannelWithEpg) -> String,
    onQueryChanged: (String) -> Unit,
    onInputEditingChanged: (Boolean) -> Unit,
    endEditingSignal: Int,
    onSubmit: () -> Unit,
    onVoiceTranscript: (String) -> Unit,
    pressFor: (GuideProgramHit) -> ProgramHitPress,
    use24Hour: Boolean,
    voiceSearchHere: Boolean,
    firstResultFocusRequester: FocusRequester,
    closeFocusRequester: FocusRequester,
    onToggleProgramReminder: (GuideProgramHit) -> Unit,
    onPlay: (IptvChannelWithEpg) -> Unit,
    onClose: () -> Unit
) {
    KBDialogPanel(title = stringResource(R.string.guide_search_guide)) {
            KBTextField(
                value = query,
                onValueChange = onQueryChanged,
                placeholder = stringResource(R.string.guide_channel_number_or_program),
                modifier = Modifier.fillMaxWidth(),
                onDone = onSubmit,
                // The hits sit below this field in the same focus group, so the
                // field must stop asking for the IME once focus leaves it.
                // An editable field re-opens the keyboard every time it takes
                // focus, and on Fire TV that keyboard is a full-screen window:
                // scrolling the results walked the D-pad back over the field
                // and put the keyboard up again, which made the list reachable
                // only by pressing Back.
                closeKeyboardOnBlur = true,
                onEditingChanged = onInputEditingChanged,
                endEditingSignal = endEditingSignal
            )
            // Voice search: the same chip the global search screen uses, wired
            // into this overlay's query state. A transcript also bumps
            // submitTick so the D-pad lands on the first hit the spoken query
            // produced, exactly as Done on the field does - the alternative was
            // the user talking to the remote and then having to press DOWN
            // themselves to see what it found.
            //
            // Drawn only where a recognizer exists. Fire OS has none, and a chip
            // whose only possible outcome is nothing is worse than no chip at
            // all - that was the reported "voice search just doesn't work".
            if (voiceSearchHere) {
                VoiceSearchChip(
                    onTranscript = onVoiceTranscript,
                    prompt = stringResource(R.string.guide_search_channels_and_programs)
                )
            }
            if (results.isEmpty() && programHits.isEmpty()) {
                Text(
                    text = if (query.isBlank()) {
                        stringResource(R.string.guide_type_to_search_channels_and_programs)
                    } else {
                        stringResource(R.string.guide_no_channels_or_programs_match)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                // Both halves of the hits list are titled now (see PROGRAMS
                // below): only the second list was named, so a viewer reading
                // down could not tell where the channels ended and the
                // programmes began.
                if (results.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.guide_channels),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = results,
                        key = { _, item -> channelKey(item) }
                    ) { index, item ->
                        val logoUrl = ChannelLogos.bestLogoUrl(
                            item.channel.logoUrl,
                            item.epgChannel?.iconUrl
                        )
                        val safeLogoUrl = com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy
                            .autoFetchUrl(
                                logoUrl,
                                com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.Kind.LOGO
                            )
                        KBCard(
                            onClick = { onPlay(item) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { base ->
                                    if (index == 0) {
                                        base.focusRequester(firstResultFocusRequester)
                                    } else {
                                        base
                                    }
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                if (!safeLogoUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = rememberLogoRequest(LocalContext.current, safeLogoUrl, 44f, 30f),
                                        contentDescription = item.channel.displayName,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(width = 44.dp, height = 30.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.channel.displayName,
                                        color = KBTextHi,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val resolved = guideItems[channelKey(item)]
                                    val onNow = resolved?.now
                                    val onNext = resolved?.next
                                    if (onNow != null) {
                                        // What is on, and what follows: the two
                                        // things a viewer decides a channel on.
                                        Text(
                                            text = formatTimeRange(
                                                onNow.startUtcMillis,
                                                onNow.endUtcMillis,
                                                use24Hour
                                            ) + "  " + (
                                                KidsLiveTvFilter.safeTitle(
                                                    onNow.title,
                                                    onNow.description
                                                ) ?: ""
                                                ),
                                            color = KBTextHi,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        onNext?.let { following ->
                                            Text(
                                                text = stringResource(
                                                    R.string.guide_next_line,
                                                    formatTimeRange(
                                                        following.startUtcMillis,
                                                        following.endUtcMillis,
                                                        use24Hour
                                                    ),
                                                    KidsLiveTvFilter.safeTitle(
                                                        following.title,
                                                        following.description
                                                    ) ?: ""
                                                ),
                                                color = KBTextLo,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else {
                                        item.channel.groupTitle?.trim()
                                            ?.takeIf { it.isNotBlank() }
                                            ?.let { group ->
                                                Text(
                                                    text = group,
                                                    color = KBTextLo,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                    }
                                }
                                item.channel.tvgChno?.trim()
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { chno ->
                                        Text(
                                            text = chno,
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                            }
                        }
                    }
                }
            }
            if (programHits.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.guide_programs),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 4.dp)
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 240.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = programHits,
                        // Channel + start alone is NOT unique: a playlist with
                        // two EPG sources for one channel (or an overlapping
                        // entry) holds two programmes at the same channel and
                        // start, and a duplicate LazyColumn key throws
                        // IllegalArgumentException and takes the whole screen
                        // down (Sentry ANDROID-S). The end time separates the
                        // common overlap; the index is the guaranteed
                        // tiebreaker for an exact duplicate.
                        key = { index, hit ->
                            guideProgramHitKey(
                                channelId = hit.item.channel.id,
                                startUtcMillis = hit.program.startUtcMillis,
                                endUtcMillis = hit.program.endUtcMillis,
                                index = index
                            )
                        }
                    ) { index, hit ->
                        val press = pressFor(hit)
                        KBCard(
                            // The press delivers the PROGRAM the row names. A hit
                            // that is still ahead gets a reminder for it; only
                            // one already airing is tuned live (or one that has
                            // ended, where live is all that is left).
                            onClick = {
                                when (press) {
                                    ProgramHitPress.SET_REMINDER,
                                    ProgramHitPress.CANCEL_REMINDER ->
                                        onToggleProgramReminder(hit)

                                    ProgramHitPress.WATCH_LIVE,
                                    ProgramHitPress.WATCH_LIVE_ENDED ->
                                        onPlay(hit.item)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { base ->
                                    // Only the first hit overall carries the
                                    // requester Done lands on.
                                    if (index == 0 && results.isEmpty()) {
                                        base.focusRequester(firstResultFocusRequester)
                                    } else {
                                        base
                                    }
                                }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = KidsLiveTvFilter.safeTitle(
                                        hit.program.title,
                                        hit.program.description
                                    ) ?: "",
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = hit.item.channel.displayName + " · " +
                                        formatTimeRange(
                                            hit.program.startUtcMillis,
                                            hit.program.endUtcMillis,
                                            use24Hour
                                        ),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                // What the press will do, said on the row
                                // itself: without it a future hit tuned live
                                // and the row had already promised otherwise.
                                Text(
                                    text = programHitActionLabel(press),
                                    color = when (press) {
                                        ProgramHitPress.SET_REMINDER,
                                        ProgramHitPress.CANCEL_REMINDER -> KBAccentText
                                        ProgramHitPress.WATCH_LIVE,
                                        ProgramHitPress.WATCH_LIVE_ENDED -> KBTextLo
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            KBCard(
                // CLOSE closes. It shares nothing with the Back decision: a press
                // on a visible button is never the keyboard's press, and routing
                // it through the keyboard test is what left the reported
                // "CLOSE does nothing" overlay on screen.
                onClick = onClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(closeFocusRequester)
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    color = KBTextLo,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }
    }

private enum class HiddenItemsTab { GROUPS, CHANNELS }

@Composable
private fun HiddenItemsDialog(
    playlist: IptvPlaylist?,
    hiddenChannels: Set<String>,
    hiddenGroups: Set<String>,
    channelKey: (IptvChannelWithEpg) -> String,
    /** The saved group order (F2k-g); the dialog is where it is edited. */
    groupOrder: List<String>,
    /** C6: per-group painted-channel counts. */
    groupCounts: Map<String, Int> = emptyMap(),
    onMoveGroup: (String, Int) -> Unit,
    onDismiss: () -> Unit,
    onHideGroup: (String) -> Unit,
    onUnhideGroup: (String) -> Unit,
    onHideAllGroups: (Set<String>) -> Unit,
    onShowAllGroups: () -> Unit,
    onUnhideChannel: (String) -> Unit,
    onUnhideAll: () -> Unit
) {
    val allGroups = remember(playlist) {
        // C6 + D4: encounter order = playlist/sidebar order, never
        // alphabetical, including the Ungrouped chip for blank groups.
        playlistGroupLabelsWithUngrouped(
            playlist?.channels.orEmpty().map { it.groupTitle }
        )
    }
    val hiddenChannelItems = remember(playlist, hiddenChannels) {
        playlist?.channels
            ?.map { channel ->
                IptvChannelWithEpg(
                    channel = channel,
                    epgChannel = null,
                    epgMatchType = EpgMatchType.NO_MATCH,
                    now = null,
                    next = null,
                    upcoming = emptyList()
                )
            }
            ?.filter { channelKey(it) in hiddenChannels }
            .orEmpty()
    }
    var selectedTab by remember { mutableStateOf(HiddenItemsTab.GROUPS) }
    // A2: every hide / bulk action in this manager asks first.
    var dialogConfirm by remember { mutableStateOf<HiddenDialogConfirm?>(null) }
    val managerAllLabel = stringResource(R.string.guide_group_all)
    val managerRecentLabel = stringResource(R.string.guide_group_recent)
    val managerFavoritesLabel = stringResource(R.string.guide_group_favorites)
    val managerUngroupedLabel = stringResource(R.string.guide_group_ungrouped)

    dialogConfirm?.let { pending ->
        when (pending) {
            is HiddenDialogConfirm.HideGroup -> GuideConfirmDialog(
                title = stringResource(
                    R.string.guide_hide_group_title,
                    guideGroupDisplayLabel(
                        pending.group,
                        managerAllLabel,
                        managerRecentLabel,
                        managerFavoritesLabel,
                        managerUngroupedLabel
                    )
                ),
                body = stringResource(R.string.guide_removes_every_channel_in_this_group_from),
                confirmLabel = stringResource(R.string.guide_hide),
                onConfirm = {
                    dialogConfirm = null
                    onHideGroup(pending.group)
                },
                onDismiss = { dialogConfirm = null }
            )
            is HiddenDialogConfirm.HideAllGroups -> GuideConfirmDialog(
                title = stringResource(R.string.guide_hide_all_groups),
                body = stringResource(R.string.guide_hide_all_groups_body, pending.groups.size),
                confirmLabel = stringResource(R.string.guide_hide),
                onConfirm = {
                    dialogConfirm = null
                    onHideAllGroups(pending.groups)
                },
                onDismiss = { dialogConfirm = null }
            )
            HiddenDialogConfirm.ShowAllGroups -> GuideConfirmDialog(
                title = stringResource(R.string.guide_show_all_groups),
                body = stringResource(R.string.guide_show_all_groups_body, hiddenGroups.size),
                confirmLabel = stringResource(R.string.guide_show_all),
                onConfirm = {
                    dialogConfirm = null
                    onShowAllGroups()
                },
                onDismiss = { dialogConfirm = null }
            )
            HiddenDialogConfirm.ShowAll -> GuideConfirmDialog(
                title = stringResource(R.string.guide_show_all),
                body = stringResource(
                    R.string.guide_show_all_body,
                    hiddenChannels.size + hiddenGroups.size
                ),
                confirmLabel = stringResource(R.string.guide_show_all),
                onConfirm = {
                    dialogConfirm = null
                    onUnhideAll()
                },
                onDismiss = { dialogConfirm = null }
            )
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            // The canonical dialog plate: the shared 38% accent ring (this
            // was the only dialog left at 45%) and the shared 22dp padding,
            // with the same heading every other panel draws. It stays a
            // hand-built Column rather than KBDialogPanel because it is the
            // one dialog with a fixed height and its own scrolling tab body.
            modifier = Modifier
                .width(720.dp)
                .height(540.dp)
                .kbDialogPlate()
                .padding(22.dp)
                .focusGroup()
        ) {
            Text(
                text = stringResource(R.string.guide_hidden_items),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.guide_choose_which_groups_and_channels_appear_in),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HiddenItemsTabButton(
                    label = stringResource(R.string.guide_groups_count, allGroups.size),
                    selected = selectedTab == HiddenItemsTab.GROUPS,
                    onClick = { selectedTab = HiddenItemsTab.GROUPS }
                )
                HiddenItemsTabButton(
                    label = stringResource(
                        R.string.guide_channels_count,
                        hiddenChannelItems.size
                    ),
                    selected = selectedTab == HiddenItemsTab.CHANNELS,
                    onClick = { selectedTab = HiddenItemsTab.CHANNELS }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (selectedTab) {
                HiddenItemsTab.GROUPS -> HiddenGroupsTab(
                    allGroups = allGroups,
                    groupOrder = groupOrder,
                    hiddenGroups = hiddenGroups,
                    groupCounts = groupCounts,
                    groupLabel = { label ->
                        guideGroupDisplayLabel(
                            label,
                            managerAllLabel,
                            managerRecentLabel,
                            managerFavoritesLabel,
                            managerUngroupedLabel
                        )
                    },
                    onHideGroup = { group ->
                        dialogConfirm = HiddenDialogConfirm.HideGroup(group)
                    },
                    onUnhideGroup = onUnhideGroup,
                    onHideAllGroups = { groups ->
                        dialogConfirm = HiddenDialogConfirm.HideAllGroups(groups)
                    },
                    onShowAllGroups = {
                        dialogConfirm = HiddenDialogConfirm.ShowAllGroups
                    },
                    onMoveGroup = onMoveGroup
                )
                HiddenItemsTab.CHANNELS -> HiddenChannelsTab(
                    hiddenChannelItems = hiddenChannelItems,
                    channelKey = channelKey,
                    onUnhideChannel = onUnhideChannel
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KBCard(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.action_done),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                    )
                }
                if (hiddenChannels.isNotEmpty() || hiddenGroups.isNotEmpty()) {
                    KBCard(onClick = { dialogConfirm = HiddenDialogConfirm.ShowAll }) {
                        Text(
                            text = stringResource(R.string.guide_show_all),
                            color = KBTextHi,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HiddenItemsTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    KBCard(onClick = onClick, shape = KBShapePill) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(
                    if (selected) KBAccent.copy(alpha = 0.18f) else Color.Transparent,
                    KBShapePill
                )
                .border(
                    1.dp,
                    if (selected) KBAccent.copy(alpha = 0.35f) else KBTextLo.copy(alpha = 0.18f),
                    KBShapePill
                )
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                color = if (selected) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
            if (selected) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .background(KBAccent, KBShapePill)
                )
            }
        }
    }
}

@Composable
private fun HiddenGroupsTab(
    allGroups: List<String>,
    groupOrder: List<String>,
    hiddenGroups: Set<String>,
    groupCounts: Map<String, Int> = emptyMap(),
    groupLabel: (String) -> String = { it },
    onHideGroup: (String) -> Unit,
    onUnhideGroup: (String) -> Unit,
    onHideAllGroups: (Set<String>) -> Unit,
    onShowAllGroups: () -> Unit,
    onMoveGroup: (String, Int) -> Unit
) {
    // The playlist groups in the order the guide draws them (F2k-g). This dialog
    // is the ONLY place the order is edited; the sidebar just displays it.
    val orderedGroups = remember(allGroups, groupOrder) {
        reorderableGroupLabels(applyGroupOrder(allGroups, groupOrder))
    }
    // A5: manager rows carry reorderable playlist groups and non-reorderable
    // pinned collisions (a group literally named All/Recent/Favorites), so a
    // hidden collision can always be unhidden without Show All.
    val managerRows = remember(allGroups, groupOrder, hiddenGroups, groupCounts) {
        buildGroupManagerRows(
            labels = allGroups,
            groupCounts = groupCounts,
            hiddenGroups = hiddenGroups,
            savedOrder = groupOrder
        )
    }
    val reorderableCount = managerRows.count { it.reorderable }
    val reorderIndexByIdentity = remember(managerRows) {
        managerRows.filter { it.reorderable }
            .mapIndexed { index, row -> IptvGroupIdentity.identity(row.label) to index }
            .toMap()
    }
    var query by remember { mutableStateOf("") }
    val filteredRows = remember(managerRows, query) {
        filterGroupManagerRows(managerRows, query, groupLabel)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        KBTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.guide_manager_search_groups),
            modifier = Modifier.fillMaxWidth(),
            openKeyboardOnFocus = false,
            keepFocusOnDone = true
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KBCard(onClick = { onHideAllGroups(allGroups.toSet()) }) {
                Text(
                    text = stringResource(R.string.guide_hide_all_groups),
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
            if (hiddenGroups.isNotEmpty()) {
                KBCard(onClick = onShowAllGroups) {
                    Text(
                        text = stringResource(R.string.guide_show_all_groups),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (managerRows.isEmpty()) {
            KBStatusMessage(
                title = stringResource(R.string.guide_no_groups_found),
                message = stringResource(R.string.guide_load_a_playlist_to_manage_its_groups),
                icon = KB_STATUS_ICON_EMPTY,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        } else if (filteredRows.isEmpty()) {
            Text(
                text = stringResource(R.string.guide_no_channels_or_programs_match),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 10.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().focusGroup()
            ) {
                itemsIndexed(filteredRows, key = { _, row -> "group-${row.label}" }) { _, row ->
                    val group = row.label
                    val isHidden = IptvGroupIdentity.identity(group) in hiddenGroups
                    val reorderIndex = reorderIndexByIdentity[IptvGroupIdentity.identity(group)] ?: 0
                    HiddenManagerRow(
                        title = groupLabel(group),
                        subtitle = (if (isHidden) stringResource(R.string.guide_hidden_from_guide) else stringResource(R.string.guide_shown_in_guide)) +
                            " · " + stringResource(R.string.guide_n_channels, row.channelCount),
                        actionLabel = if (isHidden) stringResource(R.string.settings_show) else stringResource(R.string.guide_hide),
                        onAction = {
                            if (isHidden) onUnhideGroup(group) else onHideGroup(group)
                        },
                        // ▲ / ▼ move the group one slot and persist at once. A
                        // pinned collision row lists its group but cannot move;
                        // at either end the press is a defined no-op, never a wrap.
                        onMoveUp = { onMoveGroup(group, -1) },
                        onMoveDown = { onMoveGroup(group, 1) },
                        moveUpEnabled = row.reorderable && reorderIndex > 0,
                        moveDownEnabled = row.reorderable && reorderIndex < reorderableCount - 1,
                        moveUpSpoken = stringResource(
                            R.string.guide_move_group_up_named,
                            groupLabel(group)
                        ),
                        moveDownSpoken = stringResource(
                            R.string.guide_move_group_down_named,
                            groupLabel(group)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun HiddenChannelsTab(
    hiddenChannelItems: List<IptvChannelWithEpg>,
    channelKey: (IptvChannelWithEpg) -> String,
    onUnhideChannel: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filteredItems = remember(hiddenChannelItems, query) {
        filterManagerItems(
            hiddenChannelItems,
            query,
            { it.channel.displayName },
            { it.channel.name },
            { it.channel.groupTitle },
            { it.channel.tvgChno }
        )
    }
    Column(modifier = Modifier.fillMaxSize()) {
        KBTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.guide_search_channels),
            modifier = Modifier.fillMaxWidth(),
            openKeyboardOnFocus = false,
            keepFocusOnDone = true
        )
        Spacer(modifier = Modifier.height(10.dp))
        if (hiddenChannelItems.isEmpty()) {
            KBStatusMessage(
                title = stringResource(R.string.guide_no_hidden_channels),
                message = stringResource(R.string.guide_individually_hidden_channels_will_appear_here),
                icon = KB_STATUS_ICON_EMPTY,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        } else if (filteredItems.isEmpty()) {
            Text(
                text = stringResource(R.string.guide_no_channels_or_programs_match),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 10.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().focusGroup()
            ) {
                itemsIndexed(
                    filteredItems,
                    // The channel key is the row's identity (it is what UNHIDE
                    // acts on); appending the list position made the key change
                    // whenever unhiding a row shifted the ones below it, so
                    // Compose discarded their state instead of moving it.
                    key = { _, item -> channelKey(item) }
                ) { _, item ->
                    HiddenManagerRow(
                        title = item.channel.displayName,
                        subtitle = ChannelNumberEntry.displayNumber(
                            item.channel.tvgChno,
                            0
                        ).let { number ->
                            number + " · " + (item.channel.groupTitle?.trim()
                                ?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.guide_group_ungrouped))
                        },
                        actionLabel = stringResource(R.string.guide_unhide),
                        onAction = { onUnhideChannel(channelKey(item)) },
                        // F5: manager rows paint logo + number (SD/HD stay
                        // distinguishable when unhiding).
                        leading = { ChannelLogo(item = item, modifier = Modifier.size(36.dp)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HiddenManagerRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    /** Reorder handles, rendered only where a row is reorderable. */
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    moveUpEnabled: Boolean = true,
    moveDownEnabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    /** F1/F6: per-dialog spoken labels for the move arrows. */
    moveUpSpoken: String? = null,
    moveDownSpoken: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapeRow)
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
            // G1: manager row is one semantic stop; the arrows carry their own
            // named move labels and no extra click handler is layered on top.
            .semantics(mergeDescendants = true) {
                contentDescription = if (subtitle.isBlank()) title else "$title · $subtitle"
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(modifier = Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = KBTextHi,
                style = MaterialTheme.typography.titleMedium,
                // Batch D3: two lines so long, similar group/channel names
                // stay distinguishable instead of clipping to the same prefix.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (onMoveUp != null) {
            HiddenMoveButton(
                label = "▲",
                enabled = moveUpEnabled,
                onClick = onMoveUp,
                spokenOverride = moveUpSpoken
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        if (onMoveDown != null) {
            HiddenMoveButton(
                label = "▼",
                enabled = moveDownEnabled,
                onClick = onMoveDown,
                spokenOverride = moveDownSpoken
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        KBCard(onClick = onAction, shape = KBShapePill) {
            Text(
                text = actionLabel,
                color = KBTextHi,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
            )
        }
    }
}

/**
 * One reorder handle. At the end of the list it is visibly disabled instead of
 * silently doing nothing: the arrow keys still reach it (so LEFT/RIGHT walks the
 * row's controls), but its press says nothing happened rather than pretending
 * to move.
 */
@Composable
private fun HiddenMoveButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    spokenOverride: String? = null
) {
    val up = label == "▲"
    val icon = if (up) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown
    val spoken = spokenOverride ?: stringResource(
        if (up) R.string.guide_move_group_up else R.string.guide_move_group_down
    )
    if (enabled) {
        KBCard(onClick = onClick, shape = KBShapePill) {
            androidx.tv.material3.Icon(
                imageVector = icon,
                contentDescription = spoken,
                tint = KBTextHi,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
            )
        }
    } else {
        var focused by remember { mutableStateOf(false) }
        val unavailable = stringResource(R.string.episode_unavailable)
        Box(
            modifier = Modifier
                .clip(KBShapePill)
                .border(
                    1.dp,
                    if (focused) KBAccent else Color.Transparent,
                    KBShapePill
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    disabled()
                    contentDescription = listOf(spoken, unavailable).joinToString(" · ")
                }
                .padding(horizontal = 8.dp, vertical = 7.dp)
        ) {
            androidx.tv.material3.Icon(
                imageVector = icon,
                contentDescription = null,
                tint = KBTextLo
            )
        }
    }
}

// ── Batch F managers: favorites, recents, channel overrides ─────────────

@Composable
private fun ManagerChipButton(label: String, onClick: () -> Unit) {
    KBCard(onClick = onClick, shape = KBShapePill) {
        Text(
            text = label,
            color = KBTextHi,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

private fun channelKeyOf(item: IptvChannelWithEpg): String =
    item.channel.id.ifBlank { item.channel.streamUrl }

private fun paintedNumberLabel(item: IptvChannelWithEpg): String =
    ChannelNumberEntry.displayNumber(item.channel.tvgChno, 0)

/** F1: review, manual reorder, remove-one, clear-all (confirm + undo). */
@Composable
private fun FavoritesManagerDialog(
    items: List<IptvChannelWithEpg>,
    onMove: (String, Int) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var pendingClear by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.guide_favorites_manager),
            subtitle = stringResource(R.string.guide_favorites_count, items.size)
        ) {
            Text(
                text = stringResource(R.string.guide_favorites_manager_blurb),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.guide_favorites_empty),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).focusGroup()
                ) {
                    itemsIndexed(items, key = { _, item -> "fav-" + channelKeyOf(item) }) { index, item ->
                        val key = channelKeyOf(item)
                        HiddenManagerRow(
                            title = item.channel.displayName,
                            subtitle = paintedNumberLabel(item),
                            actionLabel = stringResource(R.string.guide_remove_from_favorites_2),
                            onAction = { onRemove(key) },
                            leading = {
                                ChannelLogoPlate(
                                    logoUrl = ChannelLogos.bestLogoUrl(
                                        item.channel.logoUrl,
                                        item.epgChannel?.iconUrl
                                    ),
                                    name = item.channel.displayName,
                                    modifier = Modifier.size(36.dp)
                                )
                            },
                            onMoveUp = { onMove(key, -1) },
                            onMoveDown = { onMove(key, 1) },
                            moveUpEnabled = index > 0,
                            moveDownEnabled = index < items.lastIndex,
                            moveUpSpoken = stringResource(R.string.guide_favorite_move_up),
                            moveDownSpoken = stringResource(R.string.guide_favorite_move_down)
                        )
                    }
                }
                ManagerChipButton(
                    label = stringResource(R.string.guide_favorites_clear_all),
                    onClick = { pendingClear = true }
                )
            }
            ManagerChipButton(
                label = stringResource(R.string.action_close),
                onClick = onDismiss
            )
        }
    }
    if (pendingClear) {
        GuideConfirmDialog(
            title = stringResource(R.string.guide_favorites_clear_title),
            body = stringResource(R.string.guide_favorites_clear_body, items.size),
            confirmLabel = stringResource(R.string.guide_favorites_clear_all),
            onConfirm = {
                pendingClear = false
                onClearAll()
            },
            onDismiss = { pendingClear = false }
        )
    }
}

/** F2: review, remove-one, clear-all (confirm + undo). */
@Composable
private fun RecentsManagerDialog(
    items: List<IptvChannelWithEpg>,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var pendingClear by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.guide_recents_manager),
            subtitle = stringResource(R.string.guide_recents_count, items.size)
        ) {
            Text(
                text = stringResource(R.string.guide_recents_manager_blurb),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.guide_recents_empty),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).focusGroup()
                ) {
                    itemsIndexed(items, key = { _, item -> "recent-" + channelKeyOf(item) }) { _, item ->
                        val key = channelKeyOf(item)
                        HiddenManagerRow(
                            title = item.channel.displayName,
                            subtitle = paintedNumberLabel(item),
                            actionLabel = stringResource(R.string.guide_recents_remove),
                            onAction = { onRemove(key) },
                            leading = {
                                ChannelLogoPlate(
                                    logoUrl = ChannelLogos.bestLogoUrl(
                                        item.channel.logoUrl,
                                        item.epgChannel?.iconUrl
                                    ),
                                    name = item.channel.displayName,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        )
                    }
                }
                ManagerChipButton(
                    label = stringResource(R.string.guide_recents_clear_all),
                    onClick = { pendingClear = true }
                )
            }
            ManagerChipButton(
                label = stringResource(R.string.action_close),
                onClick = onDismiss
            )
        }
    }
    if (pendingClear) {
        GuideConfirmDialog(
            title = stringResource(R.string.guide_recents_clear_title),
            body = stringResource(R.string.guide_recents_clear_body, items.size),
            confirmLabel = stringResource(R.string.guide_recents_clear_all),
            onConfirm = {
                pendingClear = false
                onClearAll()
            },
            onDismiss = { pendingClear = false }
        )
    }
}

/** F6: one override edit, shown inside the manager dialog. */
private sealed interface OverrideEdit {
    data class Rename(val id: String, val current: String) : OverrideEdit
    data class Number(val id: String, val current: String) : OverrideEdit
    data class Logo(val id: String, val current: String) : OverrideEdit
    data class Clear(val id: String, val name: String) : OverrideEdit
    data object ClearAll : OverrideEdit
}

/** F6: rename, renumber, logo override, channel reorder, clear / clear all. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelOverridesManagerDialog(
    playlist: IptvPlaylist?,
    overrides: ChannelOverrides,
    onRename: (String, String) -> Unit,
    onRenumber: (String, String) -> Boolean,
    onLogo: (String, String) -> Boolean,
    onMove: (String, Int) -> Unit,
    onClear: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val channels = playlist?.channels.orEmpty()
    var query by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<OverrideEdit?>(null) }
    val filtered = remember(channels, query) {
        filterManagerItems(
            channels,
            query,
            { it.displayName },
            { it.name },
            { it.groupTitle },
            { it.tvgChno }
        )
    }
    val duplicates = remember(channels) {
        ChannelNumberEntry.duplicateNumbers(channels.map { it.tvgChno })
    }
    val keys = remember(channels) { channels.map { it.id } }

    Dialog(onDismissRequest = onDismiss) {
        when (val mode = edit) {
            null -> KBDialogPanel(
                title = stringResource(R.string.guide_overrides_title),
                subtitle = stringResource(R.string.guide_n_channels, channels.size)
            ) {
                Text(
                    text = stringResource(R.string.guide_overrides_blurb),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                duplicates.forEach { number ->
                    Text(
                        text = stringResource(R.string.guide_number_duplicate_disclosure, number),
                        color = KBRust,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                KBTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.guide_search_channels),
                    modifier = Modifier.fillMaxWidth(),
                    openKeyboardOnFocus = false,
                    keepFocusOnDone = true
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.guide_no_channels_or_programs_match),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).focusGroup()
                    ) {
                        itemsIndexed(filtered, key = { _, channel -> "override-" + channel.id }) { index, channel ->
                            val override = overrides.byId[channel.id]
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapeRow)
                                    .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ChannelLogoPlate(
                                        logoUrl = channel.logoUrl,
                                        name = channel.displayName,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = channel.displayName,
                                            color = KBTextHi,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = ChannelNumberEntry.displayNumber(
                                                channel.tvgChno,
                                                keys.indexOf(channel.id).coerceAtLeast(0)
                                            ) + " · " + (channel.groupTitle?.trim()
                                                ?.takeIf { it.isNotBlank() }
                                                ?: stringResource(R.string.guide_group_ungrouped)),
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    HiddenMoveButton(
                                        label = "▲",
                                        enabled = index > 0,
                                        onClick = { onMove(channel.id, -1) },
                                        spokenOverride = stringResource(R.string.guide_override_move_up)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    HiddenMoveButton(
                                        label = "▼",
                                        enabled = index < filtered.lastIndex,
                                        onClick = { onMove(channel.id, 1) },
                                        spokenOverride = stringResource(R.string.guide_override_move_down)
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ManagerChipButton(
                                        label = stringResource(R.string.guide_override_rename),
                                        onClick = {
                                            edit = OverrideEdit.Rename(
                                                channel.id,
                                                override?.name?.takeIf { it.isNotBlank() }
                                                    ?: channel.displayName
                                            )
                                        }
                                    )
                                    ManagerChipButton(
                                        label = stringResource(R.string.guide_override_renumber),
                                        onClick = {
                                            edit = OverrideEdit.Number(
                                                channel.id,
                                                override?.chno.orEmpty()
                                            )
                                        }
                                    )
                                    ManagerChipButton(
                                        label = stringResource(R.string.guide_override_logo),
                                        onClick = {
                                            edit = OverrideEdit.Logo(
                                                channel.id,
                                                override?.logoUrl.orEmpty()
                                            )
                                        }
                                    )
                                    ManagerChipButton(
                                        label = stringResource(R.string.guide_override_clear),
                                        onClick = {
                                            edit = OverrideEdit.Clear(channel.id, channel.displayName)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ManagerChipButton(
                        label = stringResource(R.string.guide_override_clear_all),
                        onClick = { edit = OverrideEdit.ClearAll }
                    )
                    ManagerChipButton(
                        label = stringResource(R.string.action_close),
                        onClick = onDismiss
                    )
                }
            }

            is OverrideEdit.Rename -> {
                var text by remember(mode) { mutableStateOf(mode.current) }
                KBDialogPanel(
                    title = stringResource(R.string.guide_override_rename),
                    subtitle = stringResource(R.string.guide_override_rename_hint)
                ) {
                    KBTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = stringResource(R.string.guide_override_rename_hint),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ManagerChipButton(
                            label = stringResource(R.string.guide_override_rename),
                            onClick = {
                                onRename(mode.id, text)
                                edit = null
                            }
                        )
                        ManagerChipButton(
                            label = stringResource(R.string.action_cancel),
                            onClick = { edit = null }
                        )
                    }
                }
            }

            is OverrideEdit.Number -> {
                var text by remember(mode) { mutableStateOf(mode.current) }
                var invalid by remember(mode) { mutableStateOf(false) }
                val normalized = ChannelNumberEntry.normalizedOverride(text)
                val liveChnos = remember(channels, mode, text) {
                    channels.map { channel ->
                        if (channel.id == mode.id) {
                            normalized ?: channel.tvgChno
                        } else {
                            channel.tvgChno
                        }
                    }
                }
                val duplicate = normalized != null && normalized in
                    ChannelNumberEntry.duplicateNumbers(liveChnos)
                KBDialogPanel(
                    title = stringResource(R.string.guide_override_renumber),
                    subtitle = stringResource(R.string.guide_override_renumber_hint)
                ) {
                    KBTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            invalid = false
                        },
                        placeholder = stringResource(R.string.guide_override_renumber_hint),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (invalid) {
                        Text(
                            text = stringResource(R.string.guide_override_number_invalid),
                            color = KBDanger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else if (duplicate && normalized != null) {
                        Text(
                            text = stringResource(R.string.guide_override_duplicate_number, normalized),
                            color = KBRust,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ManagerChipButton(
                            label = stringResource(R.string.guide_override_renumber),
                            onClick = {
                                if (onRenumber(mode.id, text)) edit = null else invalid = true
                            }
                        )
                        ManagerChipButton(
                            label = stringResource(R.string.action_cancel),
                            onClick = { edit = null }
                        )
                    }
                }
            }

            is OverrideEdit.Logo -> {
                var text by remember(mode) { mutableStateOf(mode.current) }
                var invalid by remember(mode) { mutableStateOf(false) }
                KBDialogPanel(
                    title = stringResource(R.string.guide_override_logo),
                    subtitle = stringResource(R.string.guide_override_logo_hint)
                ) {
                    KBTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            invalid = false
                        },
                        placeholder = stringResource(R.string.guide_override_logo_hint),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (invalid) {
                        Text(
                            text = stringResource(R.string.guide_override_logo_invalid),
                            color = KBDanger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ManagerChipButton(
                            label = stringResource(R.string.guide_override_logo),
                            onClick = {
                                if (onLogo(mode.id, text)) edit = null else invalid = true
                            }
                        )
                        ManagerChipButton(
                            label = stringResource(R.string.action_cancel),
                            onClick = { edit = null }
                        )
                    }
                }
            }

            is OverrideEdit.Clear -> KBDialogPanel(
                title = stringResource(R.string.guide_override_clear_title),
                subtitle = mode.name
            ) {
                Text(
                    text = stringResource(R.string.guide_override_clear_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ManagerChipButton(
                        label = stringResource(R.string.guide_override_clear),
                        onClick = {
                            onClear(mode.id)
                            edit = null
                        }
                    )
                    ManagerChipButton(
                        label = stringResource(R.string.action_cancel),
                        onClick = { edit = null }
                    )
                }
            }

            OverrideEdit.ClearAll -> KBDialogPanel(
                title = stringResource(R.string.guide_override_clear_all_title)
            ) {
                Text(
                    text = stringResource(R.string.guide_override_clear_all_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ManagerChipButton(
                        label = stringResource(R.string.guide_override_clear_all),
                        onClick = {
                            onClearAll()
                            edit = null
                        }
                    )
                    ManagerChipButton(
                        label = stringResource(R.string.action_cancel),
                        onClick = { edit = null }
                    )
                }
            }
        }
    }
}
