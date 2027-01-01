package com.kennyb1201.kbstream.ui.mobile

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.rememberLogoRequest
import com.kennyb1201.kbstream.ui.components.rememberUse24HourClock
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.iptv.CatchupProgram
import com.kennyb1201.kbstream.data.iptv.ChannelLogos
import com.kennyb1201.kbstream.data.iptv.ChannelNumberEntry
import com.kennyb1201.kbstream.data.iptv.ChannelOverrides
import com.kennyb1201.kbstream.data.iptv.EpgSources
import com.kennyb1201.kbstream.data.iptv.FreeLineup
import com.kennyb1201.kbstream.data.iptv.GuideSelectionStore
import com.kennyb1201.kbstream.data.notifications.ReminderRules
import com.kennyb1201.kbstream.data.iptv.GuideImportProgress
import com.kennyb1201.kbstream.data.iptv.GuideRefreshStatus
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvReminderStore
import com.kennyb1201.kbstream.data.iptv.PendingChannelTune
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.IptvGroupIdentity
import com.kennyb1201.kbstream.data.iptv.IptvLocalImportRules
import com.kennyb1201.kbstream.data.iptv.IptvPlaylist
import com.kennyb1201.kbstream.data.iptv.IptvSetupRules
import com.kennyb1201.kbstream.data.iptv.IptvSourceCopy
import com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter
import com.kennyb1201.kbstream.data.iptv.epgProgramChannelKey
import com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry
import com.kennyb1201.kbstream.data.iptv.PlaylistSources
import com.kennyb1201.kbstream.data.iptv.XmltvProgram
import com.kennyb1201.kbstream.data.sync.IptvGroupOrderSync
import com.kennyb1201.kbstream.data.sync.IptvOrderedSync
import com.kennyb1201.kbstream.data.sync.IptvSelectionSync
import com.kennyb1201.kbstream.ui.iptv.GuideSetupRequest
import com.kennyb1201.kbstream.ui.iptv.localFileImportErrorText
import com.kennyb1201.kbstream.ui.iptv.rememberIptvFileImporter
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBPanelHeading
import com.kennyb1201.kbstream.ui.components.touch.KBPasteChip
import com.kennyb1201.kbstream.ui.components.touch.KBModalSheet
import com.kennyb1201.kbstream.ui.components.touch.KBSheetContent
import com.kennyb1201.kbstream.ui.components.touch.KBSheetRow
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.MobileFilterChip
import com.kennyb1201.kbstream.ui.components.secretFieldTransformation
import com.kennyb1201.kbstream.ui.iptv.GuideGrid
import com.kennyb1201.kbstream.ui.iptv.GuideMembershipRules
import com.kennyb1201.kbstream.ui.iptv.GuideViewMode
import com.kennyb1201.kbstream.ui.iptv.IptvViewModel
import com.kennyb1201.kbstream.data.iptv.IptvUndoRules
import com.kennyb1201.kbstream.ui.iptv.ProgramHitPress
import com.kennyb1201.kbstream.ui.iptv.decodeGroupOrder
import com.kennyb1201.kbstream.ui.iptv.encodeGroupOrder
import com.kennyb1201.kbstream.ui.iptv.moveGroupOrder
import com.kennyb1201.kbstream.ui.iptv.buildGroupManagerRows
import com.kennyb1201.kbstream.ui.iptv.filterGroupManagerRows
import com.kennyb1201.kbstream.ui.iptv.filterManagerItems
import com.kennyb1201.kbstream.ui.iptv.isHideableGroupLabel
import com.kennyb1201.kbstream.ui.iptv.orderedPlaylistGroupLabels
import com.kennyb1201.kbstream.ui.iptv.playlistGroupLabelsWithUngrouped
import com.kennyb1201.kbstream.ui.iptv.pruneGroupOrder
import com.kennyb1201.kbstream.ui.iptv.formatTimeRange
import com.kennyb1201.kbstream.ui.iptv.guideGroupDisplayLabel
import com.kennyb1201.kbstream.ui.iptv.programHitActionLabel
import com.kennyb1201.kbstream.ui.iptv.programHitPress
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBRust
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import com.kennyb1201.kbstream.ui.theme.InterFamily
import com.kennyb1201.kbstream.work.ReminderWorker
import com.kennyb1201.kbstream.work.WorkPolicies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Live TV, for a finger.
 *
 * The TV guide is a D-pad grid: a focus-driven group-chip row, a channel column
 * whose focused row opens the now/next panel, a search overlay with its own
 * Back contract, and a setup panel that exists to keep focus inside itself.
 * None of that transfers. This screen keeps the *data* exactly where it is -
 * the same [IptvViewModel] flows, the same playlist/EPG configuration, the same
 * `updateGuideChannels` windowing and the same tap-to-play callback - and
 * rebuilds the presentation for touch:
 *
 *  - a persistent search field (a phone has no D-pad to summon an overlay),
 *    filtering off the main thread like the TV's own filter;
 *  - one scrolling channel list with what is on now, how far through it is, and
 *    what follows, so the guide answers "what's on?" without opening a row;
 *  - EPG rows requested from the list's visible window, so a 10k-channel
 *    playlist queries the same bounded set the TV grid does;
 *  - a setup page of plain fields and buttons for the playlist/EPG URLs.
 *
 * Group chips are here: the reserved All / Recent / Favorites plus one per
 * playlist group, with hidden groups and hidden channels already excluded and
 * the same labels and membership rules the TV chips use (see
 * MobileGuideGroups). Tuning a channel from this list feeds the Recent group,
 * and the zapping lineup the player reads is published per group with the
 * group on screen selected.
 *
 * A long press is the TV channel menu: favourite (written to the same store and
 * synced), a reminder for the next program (stored where the background worker
 * reads it and armed for the program's start), hide this channel, hide its
 * group, and catch-up TV. Every destructive row has an undo on this screen -
 * playlist setup lists the hidden channels and the groups manager restores a
 * hidden group - because a row with no way back would be a one-way door on a
 * phone. Catch-up is offered only when the provider advertises it and the route
 * can actually play the recording.
 *
 * Search covers channel names AND EPG program titles; a program hit tunes its
 * channel. Reminders also surface in-guide as a "starting now" banner with
 * WATCH, and a reminder notification's tap (`PendingChannelTune`) tunes through
 * the same path.
 *
 * The zapping NUMBER PAD is deliberately not here: it exists on TV because a
 * remote has no text entry, and on a phone the search field takes the number
 * (it matches a channel's number exactly). Tracked, with the rest of the port,
 * in `docs/mobile_port.md`.
 */
/** Batch A2: phone screen-level confirm (group hide from the channel sheet). */
private sealed interface PhoneSetupConfirm {
    data class HideGroup(val group: String) : PhoneSetupConfirm
}

/** Batch A2: phone hidden-state snapshot for UNDO. */
private data class PhoneHiddenUndo(
    val id: Long,
    val hiddenGroups: Set<String>,
    val hiddenChannels: Set<String>
)

/** Batch F1/F2: phone favorites/recents snapshot for clear-all UNDO. */
private sealed interface PhoneCollectionUndo {
    data class Favorites(
        val id: Long,
        val favorites: Set<String>,
        val order: List<String>
    ) : PhoneCollectionUndo
    data class Recents(val id: Long, val recents: List<String>) : PhoneCollectionUndo
}

/** Batch A2: confirmations owned by the phone groups manager. */
private sealed interface MobileGroupsConfirm {
    data class HideGroup(val group: String) : MobileGroupsConfirm
    data class HideAll(val groups: Set<String>) : MobileGroupsConfirm
    data object ShowAll : MobileGroupsConfirm
}

@Composable
fun GuideScreenMobile(
    onBack: () -> Unit,
    onPlayChannel: ((IptvChannelWithEpg) -> Unit)? = null,
    onPlayCatchup: ((IptvChannelWithEpg, CatchupProgram) -> Unit)? = null,
    onOpenSports: (() -> Unit)? = null,
    defaultPlaylistUrl: String = "",
    defaultEpgUrl: String = "",
    defaultPlaylistName: String = "",
    viewModel: IptvViewModel,
    overlayMode: Boolean = false,
    overlayPlayingChannelKey: String? = null
) {
    MobileTheme {
        val playlist by viewModel.playlist.collectAsStateWithLifecycle()
        val channelOverrides by viewModel.channelOverrides.collectAsStateWithLifecycle()
        val visibleChannels by viewModel.visibleChannels.collectAsStateWithLifecycle()
        val resolvedGuideIds by viewModel.resolvedGuideChannelIds.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val isImportingGuide by viewModel.isImportingGuide.collectAsStateWithLifecycle()
        val guideImport by viewModel.guideImport.collectAsStateWithLifecycle()
        val guideStatus by viewModel.guideStatus.collectAsStateWithLifecycle()
        val error by viewModel.error.collectAsStateWithLifecycle()
        val guideError by viewModel.guideError.collectAsStateWithLifecycle()
        val catchupPrograms by viewModel.catchupPrograms.collectAsStateWithLifecycle()
        val catchupLoading by viewModel.catchupLoading.collectAsStateWithLifecycle()
        // A failed catch-up read is not "no DVR history" (see
        // IptvViewModel.catchupError).
        val catchupError by viewModel.catchupError.collectAsStateWithLifecycle()
        val playlistUrl by viewModel.playlistUrl.collectAsStateWithLifecycle()
        val epgUrl by viewModel.epgUrl.collectAsStateWithLifecycle()
        val suggestedEpgUrl by viewModel.suggestedEpgUrl.collectAsStateWithLifecycle()
        val playlistName by viewModel.playlistName.collectAsStateWithLifecycle()
        val extraPlaylistUrls by viewModel.extraPlaylistUrls.collectAsStateWithLifecycle()
        val extraEpgUrls by viewModel.extraEpgUrls.collectAsStateWithLifecycle()
        val xumoGuideApplied by viewModel.xumoGuideApplied.collectAsStateWithLifecycle()
        // Batch C: draft fields, source state and Free TV repair.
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
        // The built-in free lineup - the same states the TV form reads.
        val freeLineupInstalled by viewModel.freeLineupInstalled.collectAsStateWithLifecycle()
        val freeLineupInstalling by viewModel.freeLineupInstalling.collectAsStateWithLifecycle()
        val freeLineupFailed by viewModel.freeLineupFailed.collectAsStateWithLifecycle()
        val pendingUndo by viewModel.pendingUndo.collectAsStateWithLifecycle()
        val programSearchRows by viewModel.programSearchResults.collectAsStateWithLifecycle()
        val programSearchChannelIds by viewModel.programSearchChannelIds.collectAsStateWithLifecycle()

        // Per-profile guide prefs: favorites, hidden groups and the recent-play
        // queue are the TV screen's own stores, keyed per profile because a
        // different profile can stream a different M3U.
        val appContext = LocalContext.current.applicationContext
        val activeProfileId by ProfileManager.activeProfile.collectAsStateWithLifecycle()
        val allProfiles by ProfileManager.profiles.collectAsStateWithLifecycle()
        val guidePrefs = remember(appContext, activeProfileId) {
            Prefs.file(appContext, ProfileStorage.prefsName(appContext, GUIDE_PREFS_BASE))
        }
        var favorites by remember(activeProfileId) {
            mutableStateOf(
                guidePrefs.getStringSet("favorites", emptySet())?.toSet().orEmpty()
            )
        }
        // F1: manual favorite order, shared with TV and synced per profile.
        var favoriteOrder by remember(activeProfileId) {
            mutableStateOf(GuideSelectionStore.favoriteOrder(guidePrefs))
        }
        var hiddenGroups by remember(activeProfileId) {
            mutableStateOf(
                IptvGroupIdentity.canonicalSet(
                    guidePrefs.getStringSet("hidden_groups", emptySet())?.toSet().orEmpty()
                )
            )
        }
        // G6/F2: both surfaces share the same synced ordered store, with the
        // ordered string and legacy unordered set as old-install fallbacks.
        var recentKeys by remember(activeProfileId) {
            mutableStateOf(GuideSelectionStore.recents(guidePrefs))
        }
        var selectedGroup by remember(activeProfileId) {
            mutableStateOf(
                guidePrefs.getString("last_group", null)?.takeIf { it.isNotBlank() }
                    ?: GUIDE_GROUP_ALL
            )
        }
        // The saved group order (F2k-g): the same store and the same rule as the
        // TV guide, so a reorder made on one form shows up on the other.
        var groupOrder by remember(activeProfileId) {
            mutableStateOf(
                IptvGroupOrderSync.decode(
                    guidePrefs.getString(IptvGroupOrderSync.STATE_KEY, null)
                )?.let(IptvGroupOrderSync::applyOrder)
                    ?: decodeGroupOrder(guidePrefs.getString("group_order", null))
            )
        }
        fun saveGroupOrder(next: List<String>) {
            if (next == groupOrder) return
            groupOrder = next
            val previousState = IptvGroupOrderSync.readState(guidePrefs)
            val nextState = IptvGroupOrderSync.fromOrder(
                next,
                System.currentTimeMillis(),
                previousState
            )
            guidePrefs.edit()
                .putString("group_order", encodeGroupOrder(next))
                .putString(IptvGroupOrderSync.STATE_KEY, IptvGroupOrderSync.encode(nextState))
                .apply()
            SupabaseSync.enqueuePrefs(
                appContext,
                PrefsPayloadBuilder.KEY_IPTV,
                PrefsPayloadBuilder.buildIptv(appContext)
            )
        }
        // Which view the guide draws (D1: the list is this surface's default).
        var guideView by remember(activeProfileId) {
            mutableStateOf(
                // F1b: the phone opens on the list - one column of channels per
                // row is what a thumb can browse, and the grid is the view the
                // toggle offers. Stated rather than left to fromPref's default,
                // so the surface's choice is visible here. A stored choice still
                // wins (F1c).
                GuideViewMode.fromPref(
                    guidePrefs.getString("guide_view", null),
                    default = GuideViewMode.LIST,
                )
            )
        }
        // Guide entry starts here, in the body (TV+phone parity): an effect
        // runs after composition, so stamping it there leaves the phone's
        // composition out of the entry figure - the same reason the TV screen
        // stamps it in `remember`.
        remember {
            com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markEntry()
            true
        }
        LaunchedEffect(Unit) {
            viewModel.onGuideEntryIntent(selectedGroup)
        }
        // F4a: the grid's span is fixed at `GRID_SPAN_HOURS` now, so the old
        // per-profile zoom key is cleared once on open rather than left in the
        // store for a future read to find and misread.
        LaunchedEffect(activeProfileId) {
            guidePrefs.edit().remove("grid_window_hours").apply()
        }
        // The grid's group list is a slide-in drawer on a phone (F2k-e).
        var showGroupDrawer by remember { mutableStateOf(false) }
        val gridPrograms by viewModel.gridPrograms.collectAsStateWithLifecycle()
        val gridProgramsVersion by viewModel.gridProgramsVersion.collectAsStateWithLifecycle()
        val gridLoadingIds by viewModel.gridLoadingChannelIds.collectAsStateWithLifecycle()
        // F3m: the same resolved games the TV grid is handed. The poll is shared
        // (ref-counted in the feed), so a phone grid and a TV grid never cost two.
        val gridScores by viewModel.liveScores.collectAsStateWithLifecycle()
        val groupDrawerState = rememberDrawerState(DrawerValue.Closed)
        LaunchedEffect(showGroupDrawer) {
            if (showGroupDrawer) groupDrawerState.open() else groupDrawerState.close()
        }
        LaunchedEffect(groupDrawerState) {
            snapshotFlow { groupDrawerState.isOpen }.collect { open ->
                if (!open) showGroupDrawer = false
            }
        }
        // Program reminders, from the store the background worker also reads.
        // Declared with the other prefs-backed state because the channel sheet's
        // toggle writes it, below.
        var reminders by remember(activeProfileId) {
            mutableStateOf(IptvReminderStore.load(guidePrefs))
        }
        var reminderBanner by remember { mutableStateOf<IptvReminderStore.Reminder?>(null) }
        // The viewer's clock, for the import-status line below (settings ->
        // Interface). One read for the screen; the row and dialog composables
        // each read it for themselves.
        val use24Hour = rememberUse24HourClock()
        // Every armed reminder, by the key the worker uses: a program search hit
        // reads it to say "Reminder set" rather than offering to set one twice.
        val reminderKeys = remember(reminders) {
            reminders.mapTo(HashSet()) {
                ReminderRules.reminderKey(it.channelId, it.startUtcMillis)
            }
        }
        // F1/F2: preserve manual favorite order and the synced recents order
        // when the store is updated from another device.
        LaunchedEffect(recentKeys) {
            if (recentKeys != GuideSelectionStore.recents(guidePrefs)) {
                GuideSelectionStore.saveRecents(guidePrefs, appContext, recentKeys)
            }
        }
        // Favorites and hidden groups are also written by the sync applier, from
        // another thread. Without a listener this screen keeps the set it
        // composed with, so a synced hide never lands and the next local write
        // reverts it for every device.
        DisposableEffect(guidePrefs) {
            val main = Handler(Looper.getMainLooper())
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                when (key) {
                    "hidden_groups" -> main.post {
                        hiddenGroups = IptvGroupIdentity.canonicalSet(
                            guidePrefs
                                .getStringSet("hidden_groups", emptySet())
                                ?.toSet().orEmpty()
                        )
                    }
                    "favorites" -> main.post {
                        favorites = guidePrefs
                            .getStringSet("favorites", emptySet())
                            ?.toSet().orEmpty()
                    }
                    IptvGroupOrderSync.STATE_KEY, "group_order" -> main.post {
                        groupOrder = IptvGroupOrderSync.decode(
                            guidePrefs.getString(IptvGroupOrderSync.STATE_KEY, null)
                        )?.let(IptvGroupOrderSync::applyOrder)
                            ?: decodeGroupOrder(guidePrefs.getString("group_order", null))
                    }
                    IptvOrderedSync.FAVORITE_ORDER_STATE_KEY,
                    IptvOrderedSync.FAVORITE_ORDER_LEGACY_KEY -> main.post {
                        favoriteOrder = GuideSelectionStore.favoriteOrder(guidePrefs)
                    }
                    IptvOrderedSync.RECENT_ORDER_STATE_KEY,
                    GuideSelectionStore.RECENTS_KEY,
                    GuideSelectionStore.RECENTS_LEGACY_SET_KEY -> main.post {
                        recentKeys = GuideSelectionStore.recents(guidePrefs)
                    }
                }
            }
            guidePrefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { guidePrefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }

        // Favorites are the TV guide's own set: written here in the same store,
        // pushed through the same prefs payload, so a star set on the phone is a
        // star on the TV (and the Favorites chip follows, via the listener).
        fun writePhoneSet(key: String, before: Set<String>, next: Set<String>) {
            // Batch D2: one prefs write (set + per-item timestamps together)
            // and one sync enqueue for the whole bulk edit.
            val times = IptvSelectionSync.readTimes(guidePrefs, key).toMutableMap()
            val now = System.currentTimeMillis()
            ((before - next) + (next - before)).forEach { touched -> times[touched] = now }
            guidePrefs.edit()
                .putStringSet(key, next)
                .putString(IptvSelectionSync.metaKey(key), IptvSelectionSync.encodeTimes(times))
                .apply()
            SupabaseSync.enqueuePrefs(
                appContext,
                PrefsPayloadBuilder.KEY_IPTV,
                PrefsPayloadBuilder.buildIptv(appContext)
            )
        }

        fun setFavoriteOrder(next: List<String>) {
            val previous = favoriteOrder
            if (next == previous) return
            favoriteOrder = next
            GuideSelectionStore.writeFavoriteOrder(guidePrefs, appContext, previous, next)
        }
        fun savePhoneRecents(next: List<String>) {
            if (next == recentKeys) return
            recentKeys = next
            GuideSelectionStore.saveRecents(guidePrefs, appContext, next)
        }
        fun recordPhoneRecent(key: String) {
            savePhoneRecents(nextRecentKeys(recentKeys, key))
        }
        fun toggleFavoriteKey(key: String) {
            val wasFavorite = key in favorites
            val next = if (wasFavorite) favorites - key else favorites + key
            val before = guidePrefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
            favorites = next
            writePhoneSet("favorites", before, next)
            setFavoriteOrder(
                if (wasFavorite) favoriteOrder.filterNot { it == key }
                else (favoriteOrder + key).distinct()
            )
        }
        fun toggleFavorite(item: IptvChannelWithEpg) {
            toggleFavoriteKey(item.channelKey())
        }

        // Hidden groups are the TV guide's own set too: same store, same sync
        // payload, so a group hidden on the phone is hidden on the TV as well.
        fun setHiddenGroups(next: Set<String>) {
            val canonical = IptvGroupIdentity.canonicalSet(next)
            val before = guidePrefs.getStringSet("hidden_groups", emptySet()).orEmpty().toSet()
            hiddenGroups = canonical
            val times = IptvSelectionSync.readTimes(guidePrefs, "hidden_groups").toMutableMap()
            val now = System.currentTimeMillis()
            ((before - canonical) + (canonical - before)).forEach { touched -> times[touched] = now }
            guidePrefs.edit()
                .putStringSet("hidden_groups", canonical)
                .putString(
                    IptvSelectionSync.metaKey("hidden_groups"),
                    IptvSelectionSync.encodeTimes(times)
                )
                .apply()
            SupabaseSync.enqueuePrefs(
                appContext,
                PrefsPayloadBuilder.KEY_IPTV,
                PrefsPayloadBuilder.buildIptv(appContext)
            )
        }

        fun setFavorites(next: Set<String>) {
            val before = guidePrefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
            favorites = next
            writePhoneSet("favorites", before, next)
        }

        // A reminder is stored where the background worker reads it, and armed
        // for the program's start - so it fires with the app closed, not only
        // while this screen happens to be open.
        //
        // One function for both doors onto a reminder: the channel sheet's
        // "Remind me" row (the NEXT program) and a program search hit (the
        // program the row names, when it has not started yet - see
        // [programHitPress]). A second copy is how one of them ends up arming
        // something the other cannot remove.
        fun toggleProgramReminder(
            channelId: String,
            channelName: String,
            logoUrl: String?,
            programTitle: String,
            startUtcMillis: Long,
            endUtcMillis: Long
        ) {
            val key = ReminderRules.reminderKey(channelId, startUtcMillis)
            if (IptvReminderStore.has(guidePrefs, channelId, startUtcMillis)) {
                IptvReminderStore.remove(guidePrefs, channelId, startUtcMillis)
                ReminderWorker.cancel(appContext, key)
            } else {
                IptvReminderStore.add(
                    guidePrefs,
                    IptvReminderStore.Reminder(
                        channelId = channelId,
                        channelName = channelName,
                        logoUrl = logoUrl,
                        programTitle = programTitle,
                        startUtcMillis = startUtcMillis,
                        endUtcMillis = endUtcMillis
                    )
                )
                // Armed through the same gate the startup re-arm uses (audit
                // 2026-12-10). This path armed unconditionally, and `arm` turns
                // "already started" into a ZERO delay - so a reminder set on a
                // program that began twenty minutes ago buzzed "starting now" at
                // once, on the phone only, while the TV guide refused to arm it.
                // A program that has started is the guide's WATCH NOW banner's
                // job (see the TV screen's toggle), and one that has ended is only
                // wasted work.
                if (
                    WorkPolicies.shouldArmReminder(
                        startUtcMillis,
                        endUtcMillis,
                        System.currentTimeMillis()
                    )
                ) {
                    ReminderWorker.arm(appContext, key, startUtcMillis)
                }
            }
            reminders = IptvReminderStore.load(guidePrefs)
        }

        fun toggleReminder(item: IptvChannelWithEpg) {
            val next = item.next ?: return
            toggleProgramReminder(
                channelId = item.channel.id,
                channelName = item.channel.displayName,
                logoUrl = item.channel.logoUrl,
                programTitle = KidsLiveTvFilter.safeTitle(next.title, next.description) ?: "",
                startUtcMillis = next.startUtcMillis,
                endUtcMillis = next.endUtcMillis
            )
        }

        // The lineup with hidden groups removed, then the chips and the members
        // of the chip on screen - the TV guide's own rules, in MobileGuideGroups.
        val unhiddenChannels = remember(visibleChannels, hiddenGroups) {
            visibleChannels.filter { item ->
                IptvGroupIdentity.identity(item.channel.groupTitle) !in hiddenGroups
            }
        }
        val groups = remember(unhiddenChannels, favorites, recentKeys, groupOrder) {
            guideGroupLabels(unhiddenChannels, favorites, recentKeys, groupOrder)
        }

        // Every group title the playlist holds, hidden ones included - the
        // groups manager needs the hidden ones to be able to restore them, and
        // A5 needs them so hiding never erases a group's saved place.
        val allGroupTitles = remember(playlist) {
            // C6 + D4: every playlist group, including all-hidden groups and
            // the Ungrouped chip; encounter order matches the sidebar.
            playlistGroupLabelsWithUngrouped(
                playlist?.channels.orEmpty().map { it.groupTitle }
            )
        }
        val groupCounts = remember(visibleChannels) {
            GuideMembershipRules.groupChannelCounts(visibleChannels)
        }
        // A saved label that is no longer a playlist group is pruned on read
        // (F2k-g). Hidden groups stay because they are in allGroupTitles.
        LaunchedEffect(allGroupTitles, playlist) {
            if (playlist == null) return@LaunchedEffect
            val pruned = pruneGroupOrder(groupOrder, allGroupTitles)
            if (pruned != groupOrder) saveGroupOrder(pruned)
        }

        // C6: prune stale hidden groups, favorites and recents to the current
        // playlist; stale-only state is removed, never left as a ghost.
        LaunchedEffect(playlist, hiddenGroups, favorites, recentKeys) {
            val current = playlist ?: return@LaunchedEffect
            val liveGroups = current.channels.map { it.groupTitle.orEmpty() }
            val prunedHidden = GuideMembershipRules.pruneGroupLabels(hiddenGroups, liveGroups)
            if (prunedHidden != hiddenGroups) setHiddenGroups(prunedHidden)
            val validKeys = current.channels.mapTo(HashSet()) { it.id.ifBlank { it.streamUrl } }
            val prunedFavorites = GuideMembershipRules.pruneKeys(favorites, validKeys)
            if (prunedFavorites != favorites) setFavorites(prunedFavorites)
            val prunedOrder = favoriteOrder.filter { it in validKeys }
            if (prunedOrder != favoriteOrder) setFavoriteOrder(prunedOrder)
            val prunedRecent = GuideMembershipRules.pruneList(recentKeys, validKeys)
            if (prunedRecent != recentKeys) savePhoneRecents(prunedRecent)
        }

        fun moveGroup(label: String, direction: Int) {
            if (IptvGroupIdentity.isPinned(label)) return
            val ordered = orderedPlaylistGroupLabels(allGroupTitles, groupOrder)
            val index = ordered.indexOfFirst {
                IptvGroupIdentity.identity(it) == IptvGroupIdentity.identity(label)
            }
            if (index < 0) return
            saveGroupOrder(moveGroupOrder(ordered, index, direction))
        }
        // A saved group the lineup no longer has (removed, hidden, or left by
        // another profile) falls back to All rather than to an empty screen.
        val currentGroup = groups.firstOrNull {
            IptvGroupIdentity.identity(it) == IptvGroupIdentity.identity(selectedGroup)
        } ?: GUIDE_GROUP_ALL
        LaunchedEffect(currentGroup) {
            if (currentGroup != selectedGroup) selectedGroup = currentGroup
            guidePrefs.edit().putString("last_group", currentGroup).apply()
        }
        val groupChannels = remember(
            unhiddenChannels,
            currentGroup,
            favorites,
            recentKeys,
            favoriteOrder
        ) {
            guideGroupChannels(
                unhiddenChannels,
                currentGroup,
                favorites,
                recentKeys,
                favoriteOrder = favoriteOrder
            )
        }

        val guideSetupLocked = activeProfileId?.kidsMaxAge != null
        val allGroupLabel = stringResource(R.string.guide_group_all)
        val recentGroupLabel = stringResource(R.string.guide_group_recent)
        val favoritesGroupLabel = stringResource(R.string.guide_group_favorites)
        // Batch D4: copy debt to Batch E; reuse an existing key until then.
        val ungroupedGroupLabel = stringResource(R.string.guide_group_ungrouped)
        if (!guideSetupLocked) {
            suggestedEpgUrl?.let { url ->
                HeaderEpgTrustDialog(
                    url = url,
                    onAdd = { viewModel.acceptSuggestedEpg() },
                    onNotNow = { viewModel.declineSuggestedEpg() }
                )
            }
        }
        var showSetup by remember(activeProfileId) { mutableStateOf(false) }
        // G1: an admin-opened panel survives a reload; inline no-playlist setup
        // still closes when the first lineup lands.
        var setupAdmin by remember(activeProfileId) { mutableStateOf(false) }
        val sharedPlaylistOffer by GuideSetupRequest.sharedPlaylist
            .collectAsStateWithLifecycle()
        LaunchedEffect(guideSetupLocked) {
            if (guideSetupLocked) {
                showSetup = false
                setupAdmin = false
                GuideSetupRequest.clear()
            }
        }
        LaunchedEffect(showSetup) {
            if (!showSetup) setupAdmin = false
            else if (playlist != null) setupAdmin = true
        }
        var query by remember { mutableStateOf("") }
        // The channel whose long-press sheet is open, and the one whose catch-up
        // program list is open (the sheet closes as it opens).
        var actionsChannel by remember { mutableStateOf<IptvChannelWithEpg?>(null) }
        var catchupChannel by remember { mutableStateOf<IptvChannelWithEpg?>(null) }
        var showHidden by remember(activeProfileId) { mutableStateOf(false) }
        var showGroups by remember(activeProfileId) { mutableStateOf(false) }
        var showFavoritesManager by remember(activeProfileId) { mutableStateOf(false) }
        var showRecentsManager by remember(activeProfileId) { mutableStateOf(false) }
        var showOverridesManager by remember(activeProfileId) { mutableStateOf(false) }
        val hiddenChannelIds by viewModel.hiddenChannelIds.collectAsStateWithLifecycle()
        // F1/F2: clear-all undo (8 s window), same rule as TV.
        var collectionUndo by remember(activeProfileId) {
            mutableStateOf<PhoneCollectionUndo?>(null)
        }
        var collectionUndoCounter by remember { mutableLongStateOf(0L) }
        // A2: hidden-state undo (8 s window), same rule as TV.
        var hiddenUndo by remember(activeProfileId) { mutableStateOf<PhoneHiddenUndo?>(null) }
        var hiddenUndoCounter by remember { mutableLongStateOf(0L) }
        var phoneConfirm by remember(activeProfileId) {
            mutableStateOf<PhoneSetupConfirm?>(null)
        }
        // The undo for hiding a channel: hidden ids resolved to names from the
        // playlist, so the setup page can offer each one back.
        val hiddenChannels = remember(playlist, hiddenChannelIds) {
            playlist?.channels.orEmpty().filter { it.id in hiddenChannelIds }
        }
        fun rememberHiddenUndo() {
            hiddenUndo = PhoneHiddenUndo(
                id = ++hiddenUndoCounter,
                hiddenGroups = hiddenGroups,
                hiddenChannels = hiddenChannelIds
            )
        }
        fun undoHidden() {
            val snapshot = hiddenUndo ?: return
            hiddenUndo = null
            setHiddenGroups(snapshot.hiddenGroups)
            viewModel.restoreHiddenChannels(snapshot.hiddenChannels)
        }
        LaunchedEffect(hiddenUndo?.id) {
            val snapshot = hiddenUndo ?: return@LaunchedEffect
            delay(IptvUndoRules.WINDOW_MS)
            if (hiddenUndo?.id == snapshot.id) hiddenUndo = null
        }
        fun undoPhoneCollection() {
            when (val snapshot = collectionUndo) {
                is PhoneCollectionUndo.Favorites -> {
                    collectionUndo = null
                    val before = guidePrefs.getStringSet("favorites", emptySet())
                        .orEmpty().toSet()
                    favorites = snapshot.favorites
                    writePhoneSet("favorites", before, snapshot.favorites)
                    setFavoriteOrder(snapshot.order)
                }
                is PhoneCollectionUndo.Recents -> {
                    collectionUndo = null
                    savePhoneRecents(snapshot.recents)
                }
                null -> Unit
            }
        }
        LaunchedEffect(collectionUndo) {
            val snapshot = collectionUndo ?: return@LaunchedEffect
            val id = when (snapshot) {
                is PhoneCollectionUndo.Favorites -> snapshot.id
                is PhoneCollectionUndo.Recents -> snapshot.id
            }
            delay(IptvUndoRules.WINDOW_MS)
            val current = collectionUndo
            val currentId = when (current) {
                is PhoneCollectionUndo.Favorites -> current.id
                is PhoneCollectionUndo.Recents -> current.id
                null -> null
            }
            if (currentId == id) collectionUndo = null
        }

        // A configured default playlist comes up without the viewer typing it -
        // the same one-shot the TV runs, and for the same reason: a profile can
        // ship its own lineup.
        LaunchedEffect(defaultPlaylistUrl, defaultEpgUrl, defaultPlaylistName) {
            if (
                playlist == null &&
                !isLoading &&
                playlistUrl.isBlank() &&
                defaultPlaylistUrl.isNotBlank()
            ) {
                viewModel.onPlaylistUrlChanged(defaultPlaylistUrl)
                if (defaultEpgUrl.isNotBlank()) viewModel.onEpgUrlChanged(defaultEpgUrl)
                if (defaultPlaylistName.isNotBlank()) {
                    viewModel.onPlaylistNameChanged(defaultPlaylistName)
                }
                viewModel.load()
                showSetup = false
            }
        }

        // A lineup that just landed takes the setup page with it, the same
        // hand-off the TV panel makes: the point of pressing LOAD is to get to
        // the guide, not to stay on the form that loaded it.
        LaunchedEffect(playlist) {
            if (playlist != null && !setupAdmin) showSetup = false
        }
        // H3: a Settings search row can ask for the setup panel once loaded.
        var guideSetupRequested by remember { mutableStateOf(GuideSetupRequest.consume()) }
        LaunchedEffect(playlist, guideSetupLocked, guideSetupRequested) {
            if (playlist != null && guideSetupRequested) {
                if (!guideSetupLocked) showSetup = true
                GuideSetupRequest.clear()
                guideSetupRequested = false
            }
        }

        // G4: a shared playlist link offers an add; it never becomes Search
        // input and never bypasses the draft.
        if (!guideSetupLocked && !sharedPlaylistOffer.isNullOrBlank()) {
            val sharedUrl = sharedPlaylistOffer.orEmpty()
            MobileSharePlaylistOfferDialog(
                onAdd = {
                    viewModel.addPlaylistToDraft(sharedUrl)
                    GuideSetupRequest.clearSharedPlaylist()
                    showSetup = true
                },
                onDismiss = { GuideSetupRequest.clearSharedPlaylist() }
            )
        }

        var showDirtyLeave by remember(activeProfileId) { mutableStateOf(false) }
        var dirtyLeaveExit by remember { mutableStateOf(false) }
        // Back: the setup page opened OVER a loaded lineup closes, and otherwise
        // Back leaves Live TV. Before a lineup exists the setup page IS the
        // screen, so it has nothing to close and Back must leave. C1: a dirty
        // draft offers Apply / Discard / Stay first.
        BackHandler {
            when {
                showSetup && playlist != null -> {
                    if (draftDirty) {
                        dirtyLeaveExit = false
                        showDirtyLeave = true
                    } else {
                        showSetup = false
                    }
                }
                query.isNotBlank() -> query = ""
                playlist == null && draftDirty -> {
                    dirtyLeaveExit = true
                    showDirtyLeave = true
                }
                else -> onBack()
            }
        }

        // The clock the guide's labels are relative to. Program titles are
        // static, but "how much is left" is not, so the screen re-renders its
        // now/next lines on the same 30s beat the TV tick uses.
        val nowMs by produceState(initialValue = System.currentTimeMillis()) {
            while (true) {
                value = System.currentTimeMillis()
                delay(GUIDE_TICK_MS)
            }
        }
        val guideImportLabel = GuideImportProgress.label(guideImport, nowMs, use24Hour)

        // The grid's hard right edge (F1a): the end of the newest program the
        // guide has imported - the same read the TV grid is handed, and the value
        // its auto-follow stops at. Re-read when the lineup or an import moves the
        // window, exactly as the TV screen does; null means the guide holds none,
        // which is no pin rather than a stop at the top of the hour.
        val guideScheduleEndMs by produceState<Long?>(null, playlist, guideImport) {
            value = viewModel.guideScheduleEndUtcMillis()
        }

        // Reminders use the same store the TV guide and the background worker
        // share, so one set here alerts even with the app closed. The banner is
        // the in-guide "it just started" affordance; stale entries are pruned on
        // the same beat, exactly as the TV screen does.
        LaunchedEffect(reminders) {
            while (true) {
                val now = System.currentTimeMillis()
                if (reminderBanner == null) {
                    reminderBanner = reminders.firstOrNull {
                        it.startUtcMillis in 1..now && now < it.endUtcMillis
                    }
                }
                val staleCutoff = now - REMINDER_GRACE_MS
                val stale = reminders.filter { it.endUtcMillis in 1..staleCutoff }
                if (stale.isNotEmpty()) {
                    stale.forEach {
                        IptvReminderStore.remove(guidePrefs, it.channelId, it.startUtcMillis)
                    }
                    reminders = IptvReminderStore.load(guidePrefs)
                }
                delay(15_000L)
            }
        }

        // A reminder notification's tap asks for one channel; play it as soon as
        // the lineup can resolve it, exactly once (see PendingChannelTune).
        LaunchedEffect(unhiddenChannels.size) {
            if (unhiddenChannels.isEmpty()) return@LaunchedEffect
            val wanted = PendingChannelTune.consume() ?: return@LaunchedEffect
            val item = unhiddenChannels.firstOrNull { it.channelKey() == wanted }
                ?: return@LaunchedEffect
            onPlayChannel?.invoke(item)
        }

        // F1/F2/F3: manager rows paint only visible channels - hiding a group
        // or channel drops it from Favorites/Recents while the state is kept.
        val favoriteItems = remember(unhiddenChannels, favorites, favoriteOrder) {
            val matched = unhiddenChannels.filter { it.channelKey() in favorites }
            if (favoriteOrder.isEmpty() || matched.size < 2) {
                matched
            } else {
                val orderIndex = HashMap<String, Int>(favoriteOrder.size * 2)
                favoriteOrder.forEachIndexed { index, key -> orderIndex.putIfAbsent(key, index) }
                matched.sortedBy { orderIndex[it.channelKey()] ?: Int.MAX_VALUE }
            }
        }
        val recentChannelKeys = remember(unhiddenChannels, recentKeys) {
            val available = unhiddenChannels.mapTo(HashSet()) { it.channelKey() }
            recentKeys.filter { it in available }
        }
        val recentItems = remember(unhiddenChannels, recentChannelKeys) {
            val byKey = unhiddenChannels.associateBy { it.channelKey() }
            recentChannelKeys.mapNotNull { byKey[it] }
        }

        val setupVisible = !overlayMode && (playlist == null || showSetup)
        // A4: leaving the setup flow closes its manager dialogs so nothing can
        // surface over the guide after Back.
        LaunchedEffect(setupVisible) {
            if (!setupVisible) {
                showHidden = false
                showGroups = false
                showFavoritesManager = false
                showRecentsManager = false
                showOverridesManager = false
            }
        }
        if (setupVisible) {
            if (guideSetupLocked) {
                BackHandler { onBack() }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.detail_kids_blocked),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                return@MobileTheme
            }
            MobileGuideSetup(
                playlist = playlist,
                playlistUrl = draftPlaylistUrl,
                epgUrl = draftEpgUrl,
                playlistName = draftPlaylistName,
                isLoading = isLoading,
                isImportingGuide = isImportingGuide,
                guideImportLabel = guideImportLabel,
                guideStatus = guideStatus,
                error = error,
                guideError = guideError,
                channelCount = visibleChannels.size,
                hiddenChannels = hiddenChannels,
                onManageHidden = { showHidden = true },
                extraPlaylistUrls = draftExtraPlaylistUrls,
                extraEpgUrls = draftExtraEpgUrls,
                groupTitles = allGroupTitles,
                hiddenGroupCount = hiddenGroups.size,
                onManageGroups = { showGroups = true },
                onManageFavorites = { showFavoritesManager = true },
                onManageRecents = { showRecentsManager = true },
                onManageOverrides = { showOverridesManager = true },
                onPlaylistUrlChanged = viewModel::onPlaylistUrlChanged,
                onEpgUrlChanged = viewModel::onEpgUrlChanged,
                onPlaylistNameChanged = viewModel::onPlaylistNameChanged,
                onExtraPlaylistUrlsChanged = viewModel::onExtraPlaylistUrlsChanged,
                onExtraEpgUrlsChanged = viewModel::onExtraEpgUrlsChanged,
                freeLineupInstalled = freeLineupInstalled,
                freeLineupInstalling = freeLineupInstalling,
                freeLineupFailed = freeLineupFailed,
                onInstallFreeLineup = { viewModel.installFreeLineup() },
                onRemoveFreeLineup = { viewModel.removeFreeLineup() },
                // The installed sources as rows, over the same storage the
                // fields below edit (see PlaylistSources). The free lineup is
                // not among them: its block above administers it.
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
                onLoad = { viewModel.load() },
                onReload = { viewModel.reload() },
                onApplyDraft = { viewModel.applyDraft() },
                draftWarning = draftWarning,
                onConfirmDraftWarning = { viewModel.confirmDraftWarning() },
                onDismissDraftWarning = { viewModel.dismissDraftWarning() },
                freeLineupRepair = freeLineupRepair,
                onRepairFreeLineup = { viewModel.repairFreeLineup() },
                disabledSourceUrls = disabledSourceUrls,
                extraPlaylistFailures = extraPlaylistFailures,
                onToggleSource = { source, enabled -> viewModel.setSourceEnabled(source.url, enabled) },
                onMoveSource = { source, direction -> viewModel.moveSource(source.url, direction) },
                onToggleEpgSource = { source, enabled -> viewModel.setSourceEnabled(source.url, enabled) },
                onMoveEpgSource = { source, direction -> viewModel.moveSource(source.url, direction) },
                onImportGuide = { viewModel.importGuide() },
                onCancelGuideImport = { viewModel.cancelGuideImport() },
                onClear = {
                    // A2/A3: same whole-form reset contract as TV.
                    viewModel.clearAll()
                    setupAdmin = false
                    showSetup = true
                },
                profileKey = activeProfileId?.id.orEmpty(),
                onBack = {
                    if (draftDirty) {
                        dirtyLeaveExit = playlist == null
                        showDirtyLeave = true
                    } else if (playlist == null) {
                        onBack()
                    } else {
                        showSetup = false
                    }
                }
            )
            if (showDirtyLeave) {
                MobileDraftLeaveDialog(
                    onApply = {
                        showDirtyLeave = false
                        val applied = viewModel.applyDraftFromLeave()
                        if (applied) {
                            if (dirtyLeaveExit) onBack() else showSetup = false
                        }
                    },
                    onDiscard = {
                        showDirtyLeave = false
                        viewModel.discardDraft()
                        if (dirtyLeaveExit) onBack() else showSetup = false
                    },
                    onStay = { showDirtyLeave = false }
                )
            }
            // A4: manager dialogs compose inside the setup flow that opens them,
            // before the early return - so Manage paints, Back returns to setup,
            // and nothing leaks over the guide.
            if (showGroups) {
                MobileGroupsDialog(
                    groupTitles = allGroupTitles,
                    groupLabel = { label ->
                        guideGroupDisplayLabel(
                            label,
                            allGroupLabel,
                            recentGroupLabel,
                            favoritesGroupLabel,
                            ungroupedGroupLabel
                        )
                    },
                    groupOrder = groupOrder,
                    hiddenGroups = hiddenGroups,
                    groupCounts = groupCounts,
                    onMoveGroup = { group, direction -> moveGroup(group, direction) },
                    onToggle = { group ->
                        val identity = IptvGroupIdentity.identity(group)
                        if (identity in hiddenGroups) {
                            setHiddenGroups(hiddenGroups - identity)
                        } else {
                            rememberHiddenUndo()
                            setHiddenGroups(hiddenGroups + identity)
                        }
                    },
                    onHideAll = { groups ->
                        rememberHiddenUndo()
                        setHiddenGroups(IptvGroupIdentity.canonicalSet(groups))
                    },
                    onShowAll = {
                        rememberHiddenUndo()
                        // Batch D2: phone groups-dialog Show All clears hidden
                        // groups only and leaves hidden channels untouched.
                        setHiddenGroups(emptySet())
                    },
                    onDismiss = { showGroups = false }
                )
            }
            if (showHidden) {
                MobileHiddenChannelsDialog(
                    channels = hiddenChannels,
                    onUnhide = { id -> viewModel.unhideChannel(id) },
                    onUnhideAll = {
                        rememberHiddenUndo()
                        viewModel.unhideAllChannels()
                        showHidden = false
                    },
                    onDismiss = { showHidden = false }
                )
            }
            if (showFavoritesManager) {
                MobileFavoritesManagerDialog(
                    items = favoriteItems,
                    onMove = { key, direction ->
                        val keys = favoriteItems.map { it.channelKey() }.toMutableList()
                        val index = keys.indexOf(key)
                        val target = index + direction
                        if (index >= 0 && target in keys.indices) {
                            keys[index] = keys[target]
                            keys[target] = key
                            setFavoriteOrder(keys)
                        }
                    },
                    onRemove = { key ->
                        if (key in favorites) toggleFavoriteKey(key)
                    },
                    onClearAll = {
                        collectionUndo = PhoneCollectionUndo.Favorites(
                            id = ++collectionUndoCounter,
                            favorites = favorites,
                            order = favoriteOrder
                        )
                        val before = guidePrefs.getStringSet("favorites", emptySet())
                            .orEmpty().toSet()
                        favorites = emptySet()
                        writePhoneSet("favorites", before, emptySet())
                        setFavoriteOrder(emptyList())
                    },
                    onDismiss = { showFavoritesManager = false }
                )
            }
            if (showRecentsManager) {
                MobileRecentsManagerDialog(
                    items = recentItems,
                    onRemove = { key -> savePhoneRecents(recentChannelKeys - key) },
                    onClearAll = {
                        collectionUndo = PhoneCollectionUndo.Recents(
                            id = ++collectionUndoCounter,
                            recents = recentChannelKeys
                        )
                        savePhoneRecents(emptyList())
                    },
                    onDismiss = { showRecentsManager = false }
                )
            }
            if (showOverridesManager) {
                MobileChannelOverridesManagerDialog(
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
            if (pendingUndo != null || hiddenUndo != null || collectionUndo != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    if (pendingUndo != null) {
                        KBButton(
                            label = stringResource(R.string.app_undo),
                            modifier = Modifier.weight(1f)
                        ) { viewModel.undoLastAction() }
                    }
                    if (hiddenUndo != null) {
                        KBButton(
                            label = stringResource(R.string.app_undo),
                            modifier = Modifier.weight(1f)
                        ) { undoHidden() }
                    }
                    if (collectionUndo != null) {
                        KBButton(
                            label = stringResource(R.string.app_undo),
                            modifier = Modifier.weight(1f)
                        ) { undoPhoneCollection() }
                    }
                }
            }
            return@MobileTheme
        }

        // Channel-name search: case-insensitive contains on the display name,
        // the raw name and the channel number, scanned off the main thread. It
        // searches the WHOLE unhidden lineup, as the TV overlay does - a query
        // is a shortcut across the playlist, not a filter inside one group.
        val filtered by produceState(
            initialValue = groupChannels,
            groupChannels,
            unhiddenChannels,
            query
        ) {
            val q = query.trim()
            value = if (q.isBlank()) {
                groupChannels
            } else {
                withContext(Dispatchers.Default) {
                    unhiddenChannels.filter { item ->
                        item.channel.displayName.contains(q, ignoreCase = true) ||
                            item.channel.name.contains(q, ignoreCase = true) ||
                            item.channel.tvgChno?.trim() == q
                    }.take(GUIDE_SEARCH_LIMIT)
                }
            }
        }

        // Publish the zapping lineup the player works from, exactly as the TV
        // guide does: without it the live player opened from here has no CH+/CH-
        // lineup and its in-player guide has nothing to switch between. Every
        // group is published, with the group on screen selected, so zapping
        // walks the lineup the viewer is actually browsing. Search results are a
        // shortcut, not a lineup, so a query does not narrow it.
        val guideSourceUrls = remember(epgUrl, extraEpgUrls) {
            (epgUrl.trim().takeIf(String::isNotEmpty)?.let(::listOf).orEmpty() +
                extraEpgUrls.split('\n', ';').mapNotNull { it.trim().takeIf(String::isNotEmpty) })
                .distinct()
        }
        LaunchedEffect(
            groups,
            currentGroup,
            unhiddenChannels,
            favorites,
            favoriteOrder,
            recentKeys,
            guideSourceUrls
        ) {
            // An empty list is transient while the lineup flow restarts;
            // publishing it would blank a lineup that is still correct.
            if (unhiddenChannels.isEmpty()) return@LaunchedEffect
            val zapByChannelId =
                HashMap<String, LiveChannelZapRegistry.ZapChannel>(unhiddenChannels.size)

            fun zapChannelOf(item: IptvChannelWithEpg): LiveChannelZapRegistry.ZapChannel =
                zapByChannelId.getOrPut(item.channelKey()) {
                    LiveChannelZapRegistry.ZapChannel(
                        channelId = item.channelKey(),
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

            LiveChannelZapRegistry.setGroups(
                groups = groups.map { label ->
                    LiveChannelZapRegistry.ZapGroup(
                        label = label,
                        channels = guideGroupChannels(
                            channels = unhiddenChannels,
                            label = label,
                            favorites = favorites,
                            recentKeys = recentKeys,
                            favoriteOrder = favoriteOrder
                        ).map(::zapChannelOf)
                    )
                },
                selected = currentGroup,
                // F4: typed numbers search the whole visible lineup.
                numberLineup = unhiddenChannels.map(::zapChannelOf)
            )
        }

        // EPG program search: "what's on with X", not just channel names. The
        // ViewModel debounces and queries the guide tables; hits are mapped onto
        // UNHIDDEN channels only, so a hidden channel cannot resurface through a
        // program match.
        LaunchedEffect(query) {
            if (query.isBlank()) return@LaunchedEffect
            viewModel.searchPrograms(query)
        }
        val programHits by produceState(
            initialValue = emptyList<MobileGuideProgramHit>(),
            programSearchRows,
            programSearchChannelIds,
            unhiddenChannels
        ) {
            value = if (programSearchRows.isEmpty()) {
                emptyList()
            } else {
                withContext(Dispatchers.Default) {
                    val byEpgId = unhiddenChannels
                        .mapNotNull { item ->
                            item.epgChannel?.id?.let { id ->
                                epgProgramChannelKey(id) to item
                            }
                        }
                        .toMap()
                    // D2: unresolved channels still tune through the stored-key
                    // to playlist-channel fallback map.
                    val byChannelId = unhiddenChannels.associateBy { it.channel.id }
                    programSearchRows
                        .mapNotNull { row ->
                            val item = byEpgId[row.channelId]
                                ?: programSearchChannelIds[row.channelId]
                                    ?.let(byChannelId::get)
                                ?: return@mapNotNull null
                            MobileGuideProgramHit(item, row)
                        }
                        .take(GUIDE_PROGRAM_HIT_LIMIT)
                }
            }
        }

        val listState = rememberLazyListState()
        // B4: inside the in-player guide, a category change lands on the
        // playing channel when that category carries it.
        LaunchedEffect(
            overlayMode,
            overlayPlayingChannelKey,
            currentGroup,
            filtered
        ) {
            if (!overlayMode) return@LaunchedEffect
            val wanted = overlayPlayingChannelKey ?: return@LaunchedEffect
            val index = filtered.indexOfFirst { it.channelKey() == wanted }
            if (index >= 0) listState.scrollToItem(index)
        }
        // The channel list's own frame cost per gesture (scrolling dig five).
        TrackScrollFrames(label = "guide", state = listState)
        // EPG windowing: ask the ViewModel for the rows the viewer can actually
        // see, and only those. Keyed by ROW KEY rather than index, because the
        // list also carries program-hit rows while a search is up - an index
        // would then point at the wrong channel.
        val channelIdsByRowKey = remember(filtered) {
            filtered.associate { it.channelKey() to it.channel.id }
        }
        val latestChannelIds by rememberUpdatedState(channelIdsByRowKey)
        LaunchedEffect(listState) {
            // A fling changes the visible rows every frame, and each answer
            // used to be a request: the lineup query was re-queued (and the
            // previous one cancelled) dozens of times per flick. A finger
            // cannot read a lineup that fast, so the window is sampled on a
            // beat instead - and only when the rows actually changed, which is
            // what makes a slow drag free.
            var lastSentAt = 0L
            var lastSent: List<String> = emptyList()
            snapshotFlow {
                listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                    (info.key as? String)?.let { key -> latestChannelIds[key] }
                }
            }.collect { ids ->
                if (ids.isEmpty() || ids == lastSent) return@collect
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastSentAt != 0L && now - lastSentAt < GUIDE_VISIBLE_ROWS_MIN_INTERVAL_MS) {
                    return@collect
                }
                lastSentAt = now
                lastSent = ids
                viewModel.updateGuideChannels(ids)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            MobileGuideTopBar(
                title = playlist?.name?.trim().orEmpty().let { loadedName ->
                    when {
                        loadedName.isEmpty() -> stringResource(R.string.onboarding_live_tv_title)
                        loadedName == FreeLineup.NAME -> stringResource(R.string.guide_free_tv_name)
                        else -> loadedName
                    }
                },
                channelCount = unhiddenChannels.size,
                groupLabel = currentGroup,
                nowMs = nowMs,
                onBack = onBack,
                onSetup = if (overlayMode || guideSetupLocked) null else {
                    { showSetup = true }
                },
                onOpenSports = if (overlayMode) null else onOpenSports,
                guideView = guideView,
                onToggleView = {
                    val next = GuideViewMode.toggled(guideView)
                    guideView = next
                    guidePrefs.edit().putString("guide_view", next.prefValue).apply()
                },
                onOpenGroups = if (guideView == GuideViewMode.GRID) {
                    { showGroupDrawer = true }
                } else {
                    null
                }
            )

            reminderBanner?.let { hit ->
                MobileReminderBanner(
                    reminder = hit,
                    onWatch = {
                        val item = unhiddenChannels.firstOrNull { it.channel.id == hit.channelId }
                        reminderBanner = null
                        if (item != null) onPlayChannel?.invoke(item)
                    },
                    onDismiss = { reminderBanner = null }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KBTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.guide_search_channels),
                    keyboardType = KeyboardType.Text,
                    onClear = { query = "" },
                    leading = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = KBTextLo,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // One predicate for the chips' gate and for the branch that draws
            // the grid, so the chips and the grid can never share the screen.
            val showGrid = guideShowsGrid(guideView, query)

            // F3m: the shared score poll runs only while the grid is the body on
            // screen - the list has no cells to draw a score on, and the poll is
            // ref-counted so the TV grid and this one never cost two.
            DisposableEffect(showGrid) {
                if (showGrid) viewModel.startLiveScores()
                onDispose { if (showGrid) viewModel.stopLiveScores() }
            }

            // The TV group strip, for a thumb. A horizontal scroll is the right
            // control here too: a wrapped row of a provider's forty categories
            // would push the channels off the screen.
            //
            // List-only, as on TV (F1a): the grid carries the groups drawer, so
            // a chip row above it would be the same control twice, spending
            // rows the grid wants. A search is the exception the grid already
            // makes - it shows the list's rows, and the chips are those rows'
            // group filter - so the chips follow the rows, not the toggle.
            if (guideShowsGroupChips(guideView, query)) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(groups, key = { "group:" + it }) { label ->
                        MobileFilterChip(
                            label = guideGroupDisplayLabel(
                                label,
                                allGroupLabel,
                                recentGroupLabel,
                                favoritesGroupLabel,
                                ungroupedGroupLabel
                            ),
                            selected = label == currentGroup,
                            onClick = { selectedGroup = label }
                        )
                    }
                }
            }

            // The line keeps showing after the pass ends, because a finished
            // import now has something to say ("Imported N programs" /
            // "Guide unchanged on server ..."). It used to be gated on the
            // pass being open, so a finished import silently returned to 0.
            if (guideImportLabel.isNotBlank()) {
                Text(
                    text = if (isImportingGuide) {
                        stringResource(R.string.guide_importing_guide, guideImportLabel)
                    } else {
                        guideImportLabel
                    },
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            // Which source last landed and whether the background refresh gave
            // up used to sit here, on the screen the viewer browses. They are
            // the facts that say a guide is going stale BEFORE it reads blank,
            // so they move rather than being deleted - into the setup panel,
            // beside the Import guide button that fixes them (F1a). What stays
            // here is what is about THIS moment: the import's own progress
            // label above, and an active error below (F1b). The freed rows go
            // to the guide - no placeholder takes their place (F1c).
            guideError?.takeIf { it.isNotBlank() }?.let { message ->
                MobileGuideErrorLine(message, onRetry = { viewModel.load() })
            }

            when {
                isLoading && visibleChannels.isEmpty() ->
                    MobileGuideStatus(stringResource(R.string.guide_loading_playlist))
                query.isNotBlank() && filtered.isEmpty() && programHits.isEmpty() -> {
                    MobileGuideStatus("No channel or program matches \"${query.trim()}\"")
                }
                query.isBlank() && filtered.isEmpty() &&
                    currentGroup != GUIDE_GROUP_ALL -> {
                    MobileGuideStatus(
                        stringResource(R.string.guide_no_channels_in_group, currentGroup)
                    )
                }
                query.isBlank() && filtered.isEmpty() -> {
                    MobileGuideStatus(
                        message = if (guideSetupLocked) {
                            stringResource(R.string.guide_empty_kids_kid_safe)
                        } else {
                            stringResource(R.string.guide_no_channels_in_this_playlist)
                        },
                        onRecover = if (!guideSetupLocked) {
                            { showSetup = true }
                        } else {
                            null
                        }
                    )
                }
                // The grid (F5a). Searching keeps the LIST's results: a program
                // hit is a row, and the search overlay's promise is the rows it
                // names - so the grid yields to it rather than hiding it.
                showGrid -> {
                    ModalNavigationDrawer(
                        drawerState = groupDrawerState,
                        drawerContent = {
                            ModalDrawerSheet {
                                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                                    Text(
                                        text = stringResource(R.string.guide_groups),
                                        color = KBTextLo,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(
                                            start = 20.dp,
                                            bottom = 8.dp
                                        )
                                    )
                                    LazyColumn(
                                        modifier = Modifier.fillMaxHeight(),
                                        contentPadding = PaddingValues(bottom = MobileNavClearanceDp)
                                    ) {
                                        // Same list, same counts as the TV sidebar
                                        // (F2k-e): the side panel turned sideways.
                                        items(groups, key = { "drawer:" + it }) { label ->
                                            val displayLabel = guideGroupDisplayLabel(
                                                label,
                                                allGroupLabel,
                                                recentGroupLabel,
                                                favoritesGroupLabel,
                                                ungroupedGroupLabel
                                            )
                                            val selected = label == currentGroup
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        selectedGroup = label
                                                        showGroupDrawer = false
                                                    }
                                                    .semantics(mergeDescendants = true) {
                                                        role = Role.Button
                                                        this.selected = selected
                                                    }
                                                    .background(
                                                        if (selected) KBSurface else KBVoid
                                                    )
                                                    .padding(
                                                        horizontal = 20.dp,
                                                        vertical = 12.dp
                                                    ),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = displayLabel,
                                                    color = if (selected) KBAccentText else KBTextHi,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (selected) {
                                                        FontWeight.SemiBold
                                                    } else {
                                                        FontWeight.Normal
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = guideGroupChannels(
                                                        unhiddenChannels,
                                                        label,
                                                        favorites,
                                                        recentKeys,
                                                        favoriteOrder
                                                    ).size.toString(),
                                                    color = KBTextLo,
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    ) {
                        GuideGridMobileView(
                            items = filtered,
                            programsByChannel = gridPrograms,
                            programsVersion = gridProgramsVersion,
                            resolvedGuideIds = resolvedGuideIds,
                            loadingGuideIds = gridLoadingIds,
                            reminderKeys = reminderKeys,
                            scores = gridScores,
                            nowMs = nowMs,
                            scheduleEndMs = guideScheduleEndMs,
                            onPlay = { item ->
                                recordPhoneRecent(item.channelKey())
                                onPlayChannel?.invoke(item)
                            },
                            landingChannelKey = if (overlayMode) {
                                overlayPlayingChannelKey
                            } else {
                                null
                            },
                            onToggleReminder = { item, cell ->
                                toggleProgramReminder(
                                    channelId = item.channel.id,
                                    channelName = item.channel.displayName,
                                    logoUrl = item.channel.logoUrl,
                                    programTitle = KidsLiveTvFilter.safeTitle(cell.title) ?: "",
                                    startUtcMillis = cell.startUtcMillis,
                                    endUtcMillis = cell.endUtcMillis
                                )
                            },
                            onCatchup = if (onPlayCatchup != null) {
                                { item, _ ->
                                    catchupChannel = item
                                    viewModel.loadCatchupPrograms(item.channel)
                                }
                            } else {
                                null
                            },
                            favorites = favorites,
                            onShowActions = { item -> actionsChannel = item },
                            onRequestWindow = { ids, start, end ->
                                // F3c: the cap follows the span (4 an hour), so
                                // Same cap as the television: the READ window's,
                                // not the drawn span's (2026-12-04, see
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
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .mobileScrollbar(listState),
                        contentPadding = PaddingValues(top = 4.dp, bottom = MobileNavClearanceDp)
                    ) {
                        if (query.isNotBlank() && programHits.isNotEmpty()) {
                            item(key = "programsHeader") {
                                MobileListHeading(stringResource(R.string.guide_programs))
                            }
                            itemsIndexed(
                                items = programHits,
                                key = { index, hit ->
                                    "prog:" + hit.item.channel.id + ":" +
                                        hit.program.startUtcMillis + ":" + index
                                }
                            ) { _, hit ->
                                // The tap delivers the PROGRAM the row names: one
                                // still ahead arms a reminder for it, and only a
                                // hit already airing is tuned live (see
                                // [programHitPress]). It used to tune whatever
                                // was on, which is a different program.
                                val press = programHitPress(
                                    startUtcMillis = hit.program.startUtcMillis,
                                    endUtcMillis = hit.program.endUtcMillis,
                                    nowUtcMillis = nowMs,
                                    reminderSet = ReminderRules.reminderKey(
                                        hit.item.channel.id,
                                        hit.program.startUtcMillis
                                    ) in reminderKeys
                                )
                                MobileProgramHitRow(
                                    hit = hit,
                                    actionLabel = programHitActionLabel(press),
                                    actionActive = press == ProgramHitPress.SET_REMINDER ||
                                        press == ProgramHitPress.CANCEL_REMINDER,
                                    onClick = {
                                        when (press) {
                                            ProgramHitPress.SET_REMINDER,
                                            ProgramHitPress.CANCEL_REMINDER ->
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

                                            ProgramHitPress.WATCH_LIVE,
                                            ProgramHitPress.WATCH_LIVE_ENDED -> {
                                                recordPhoneRecent(hit.item.channelKey())
                                                onPlayChannel?.invoke(hit.item)
                                            }
                                        }
                                    }
                                )
                            }
                            if (filtered.isNotEmpty()) {
                                item(key = "channelsHeader") {
                                    MobileListHeading(stringResource(R.string.guide_channels))
                                }
                            }
                        }
                        items(
                            items = filtered,
                            key = { item -> item.channelKey() }
                        ) { item ->
                            // Dig five's owed count, on the surface a fling
                            // actually moves (see RecompositionTrace).
                            val composedBefore = remember {
                                java.util.concurrent.atomic.AtomicBoolean(false)
                            }
                            androidx.compose.runtime.SideEffect {
                                com.kennyb1201.kbstream.data.reporting.RecompositionTrace.noteItem(
                                    com.kennyb1201.kbstream.data.reporting
                                        .RecompositionTrace.SURFACE_GUIDE,
                                    android.os.SystemClock.elapsedRealtime(),
                                    firstComposition = !composedBefore.getAndSet(true)
                                )
                            }
                            MobileGuideChannelRow(
                                item = item,
                                nowMs = nowMs,
                                resolved = resolvedGuideIds.contains(item.channelKey()),
                                isFavorite = item.channelKey() in favorites,
                                onClick = onPlayChannel?.let { play ->
                                    {
                                        // Tuning feeds the Recent group, the way
                                        // the TV queue is fed on play - never on
                                        // merely scrolling past a row.
                                        recordPhoneRecent(item.channelKey())
                                        play(item)
                                    }
                                },
                                // Long-press is the TV's channel menu (favorite,
                                // hide, catch-up).
                                onLongClick = { actionsChannel = item }
                            )
                        }
                    }
                }
            }
        }

        actionsChannel?.let { item ->
            MobileChannelActionsSheet(
                channelName = item.channel.displayName.ifBlank { item.channel.name },
                isFavorite = item.channelKey() in favorites,
                hasCatchup = onPlayCatchup != null &&
                    (item.channel.catchupSource != null || item.channel.catchup != null),
                groupTitle = item.channel.groupTitle?.trim()?.takeIf { it.isNotBlank() },
                reminderTitle = KidsLiveTvFilter.safeTitle(
                    item.next?.title,
                    item.next?.description
                ),
                reminderActive = item.next?.let { next ->
                    IptvReminderStore.has(
                        guidePrefs,
                        item.channel.id,
                        next.startUtcMillis
                    )
                } ?: false,
                onToggleFavorite = { toggleFavorite(item) },
                onToggleReminder = { toggleReminder(item) },
                onToggleGroup = {
                    val group = item.channel.groupTitle?.trim()?.takeIf { it.isNotBlank() }
                    if (group != null) {
                        val identity = IptvGroupIdentity.identity(group)
                        if (identity in hiddenGroups) {
                            setHiddenGroups(hiddenGroups - identity)
                        } else if (isHideableGroupLabel(group, allGroupTitles)) {
                            // A2: hiding a group asks first; undo is the same
                            // 8 s hidden-state snapshot as TV.
                            phoneConfirm = PhoneSetupConfirm.HideGroup(group)
                        }
                    }
                    actionsChannel = null
                },
                onHide = {
                    rememberHiddenUndo()
                    viewModel.hideChannel(item.channel.id)
                    actionsChannel = null
                },
                onCatchup = {
                    catchupChannel = item
                    actionsChannel = null
                    viewModel.loadCatchupPrograms(item.channel)
                },
                onDismiss = { actionsChannel = null }
            )
        }

        // A4: the group/hidden dialogs live in the setup branch above; leaving
        // setup closes them, so nothing renders here over the guide.
        if (hiddenUndo != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                KBButton(
                    label = stringResource(R.string.app_undo),
                    modifier = Modifier.weight(1f)
                ) { undoHidden() }
            }
        }
        phoneConfirm?.let { confirm ->
            when (confirm) {
                is PhoneSetupConfirm.HideGroup -> MobileConfirmDialog(
                    title = stringResource(
                        R.string.guide_hide_group_title,
                        confirm.group
                    ),
                    body = stringResource(
                        R.string.guide_removes_every_channel_in_this_group_from
                    ),
                    confirmLabel = stringResource(R.string.guide_hide),
                    onConfirm = {
                        rememberHiddenUndo()
                        setHiddenGroups(
                            hiddenGroups + IptvGroupIdentity.identity(confirm.group)
                        )
                        phoneConfirm = null
                    },
                    onDismiss = { phoneConfirm = null }
                )
            }
        }

        catchupChannel?.let { item ->
            MobileCatchupDialog(
                channelName = item.channel.displayName.ifBlank { item.channel.name },
                programs = catchupPrograms,
                loading = catchupLoading,
                error = catchupError,
                onDismiss = { catchupChannel = null },
                onPlay = { program ->
                    catchupChannel = null
                    onPlayCatchup?.invoke(item, program)
                }
            )
        }
    }
}

/**
 * How often the channel list may hand the ViewModel a new visible window while
 * it is moving. Per-frame answers were a lineup query per frame (see the
 * `LaunchedEffect` on `listState`); 120 ms is faster than a finger can read a
 * guide row and slow enough that a flick costs a handful of queries.
 */
private const val GUIDE_VISIBLE_ROWS_MIN_INTERVAL_MS = 120L

private const val GUIDE_TICK_MS = 30_000L

/** How long a finished program's reminder is kept before it is pruned. */
private const val REMINDER_GRACE_MS = 10 * 60_000L

/** How many EPG program hits a query shows - a shortcut, not a second lineup. */
private const val GUIDE_PROGRAM_HIT_LIMIT = 30

/** One EPG search hit, with the channel it would tune. */
private data class MobileGuideProgramHit(
    val item: IptvChannelWithEpg,
    val program: EpgProgramRow
)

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

/** The TV guide's own prefs store: favorites, hidden groups, Recent live here. */
private const val GUIDE_PREFS_BASE = "iptv_guide_preferences"

/** The TV overlay's own cap on channel hits; past this a list is not a shortcut. */
private const val GUIDE_SEARCH_LIMIT = 60

/** The id the ViewModel's guide cache is keyed by (see MobileGuideGroups). */
private fun IptvChannelWithEpg.channelKey(): String = guideChannelKey(this)

@Composable
private fun MobileGuideTopBar(
    title: String,
    channelCount: Int,
    groupLabel: String,
    nowMs: Long,
    onBack: () -> Unit,
    onSetup: (() -> Unit)?,
    onOpenSports: (() -> Unit)?,
    guideView: GuideViewMode = GuideViewMode.LIST,
    onToggleView: (() -> Unit)? = null,
    /** The grid's group drawer (F2k-e); null in list view, where the chips do it. */
    onOpenGroups: (() -> Unit)? = null
) {
    val use24Hour = rememberUse24HourClock()
    // The day, the date and the time - the same label the TV header carries, in
    // the same convention. A guide left open overnight says which day it is
    // showing without the viewer counting cell widths.
    val clock = remember(use24Hour) { DateFormats.dayClock(use24Hour) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MobileBackButton(onBack = onBack)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = KBTextHi,
                fontFamily = InterFamily,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildList {
                    // The clock leads: it is the one item on this line that must
                    // never be the part an over-long group name pushes off the
                    // end, and the date is what the viewer reads it for.
                    add(DateFormats.time(nowMs, clock))
                    add("$channelCount channels")
                    if (groupLabel.isNotBlank()) add(groupLabel)
                }.joinToString("  ·  "),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onOpenGroups != null) {
            GuideIconPlate(onClick = onOpenGroups) {
                Icon(
                    imageVector = Icons.Filled.Menu,
                    contentDescription = stringResource(R.string.guide_groups_2),
                    tint = KBTextHi
                )
            }
        }
        if (onToggleView != null) {
            // The glyph IS the state, the way the word was (F1): a grid icon while
            // the grid is up, a list icon while the list is, accent-tinted so the
            // active view still reads against the row's KBTextHi icons. A TalkBack
            // name because an icon-only button is silent otherwise.
            GuideIconPlate(onClick = onToggleView) {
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
                    tint = KBAccentText
                )
            }
        }
        if (onOpenSports != null) {
            GuideIconPlate(onClick = onOpenSports) {
                Icon(
                    imageVector = Icons.Filled.SportsSoccer,
                    contentDescription = stringResource(R.string.guide_sports_hub),
                    tint = KBAccentText
                )
            }
        }
        if (onSetup != null) {
            GuideIconPlate(onClick = onSetup) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.guide_playlist_setup_2),
                    tint = KBTextHi
                )
            }
        }
    }
}

/** One add/action glyph on a raised circular plate, 48dp+ touch target. */
@Composable
private fun GuideIconPlate(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .padding(start = 4.dp)
            .size(48.dp)
            .clip(CircleShape)
            .background(KBPillSurface)
            .border(1.dp, KBHairline, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        IconButton(onClick = onClick, content = content)
    }
}

/**
 * One channel: logo, number and name, what is on now with its progress, and
 * what follows. Tapping the row tunes the channel - the same callback the TV
 * row uses on OK.
 */
@Composable
private fun MobileGuideChannelRow(
    item: IptvChannelWithEpg,
    nowMs: Long,
    resolved: Boolean,
    isFavorite: Boolean = false,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null
) {
    val now = item.now
    val channel = item.channel
    val use24Hour = rememberUse24HourClock()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(KBShapeRow)
            .background(KBSurfaceRaised.copy(alpha = 0.82f))
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
            .combinedClickable(
                enabled = onClick != null || onLongClick != null,
                onClick = { onClick?.invoke() },
                onLongClick = onLongClick
            )
            .kbCustomActions(
                actions = emptyList(),
                onMoreActions = onLongClick
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MobileChannelLogo(
            logoUrl = ChannelLogos.bestLogoUrl(channel.logoUrl, item.epgChannel?.iconUrl),
            name = channel.displayName.ifBlank { channel.name }
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                channel.tvgChno?.takeIf { it.isNotBlank() }?.let { number ->
                    Text(
                        text = number,
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                Text(
                    text = channel.displayName.ifBlank { channel.name },
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = stringResource(R.string.guide_favorite_channel),
                        tint = KBAccentText,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(16.dp)
                    )
                }
            }

            when {
                now != null -> {
                    Text(
                        text = KidsLiveTvFilter.safeTitle(now.title, now.description) ?: "",
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    MobileProgramProgress(program = now, nowMs = nowMs)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTimeRange(
                                now.startUtcMillis,
                                now.endUtcMillis,
                                use24Hour
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        com.kennyb1201.kbstream.ui.iptv.remainingLabelUi(now.endUtcMillis - nowMs)
                            ?.let { label ->
                            Text(
                                text = label,
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        }
                    }
                }
                // A row whose lineup query has not answered yet is loading, not
                // empty: only a RESOLVED channel with no match may say "no
                // program data" (the same distinction the TV rows draw).
                resolved -> Text(
                    text = stringResource(R.string.guide_grid_no_program),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1
                )
                else -> Text(
                    text = stringResource(R.string.guide_grid_loading),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1
                )
            }

            item.next?.let { next ->
                Text(
                    text = stringResource(
                        R.string.guide_next_title_starts,
                        KidsLiveTvFilter.safeTitle(next.title, next.description) ?: "",
                        com.kennyb1201.kbstream.ui.iptv.startsInLabelUi(next.startUtcMillis - nowMs)
                    ),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** How far through the program on air the viewer is, as a thin accent bar. */
@Composable
private fun MobileProgramProgress(program: XmltvProgram, nowMs: Long) {
    val span = program.endUtcMillis - program.startUtcMillis
    if (span <= 0L) return
    val fraction = ((nowMs - program.startUtcMillis).toFloat() / span.toFloat())
        .coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(KBShapePill)
            .background(KBTextLo.copy(alpha = 0.22f), KBShapePill)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .clip(KBShapePill)
                .background(KBAccent, KBShapePill)
        )
    }
}

@Composable
private fun MobileChannelLogo(
    logoUrl: String?,
    name: String,
    modifier: Modifier = Modifier.size(46.dp)
) {
    // F5: the same initials plate rule as TV, including when a logo fails to
    // load (broken logo -> initials plate, not a blank hole).
    val safeLogoUrl = com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.autoFetchUrl(
        logoUrl,
        com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.Kind.LOGO
    )
    var failedUrl by remember(safeLogoUrl) { mutableStateOf<String?>(null) }
    Box(
        modifier = modifier
            .clip(KBShapePill)
            .background(KBSurface),
        contentAlignment = Alignment.Center
    ) {
        if (safeLogoUrl.isNullOrBlank() || failedUrl == safeLogoUrl) {
            Text(
                text = ChannelLogos.initials(name),
                color = KBTextLo,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
        } else {
            AsyncImage(
                model = rememberLogoRequest(LocalContext.current, safeLogoUrl, 46f, 46f),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onError = { failedUrl = safeLogoUrl },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        }
    }
}

@Composable
private fun MobileListHeading(text: String) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 4.dp)
    )
}

/**
 * One EPG program hit: what is on, on which channel, when - and what a tap will
 * do about it.
 *
 * The whole point of the row is the PROGRAM, so the tap cannot just tune the
 * channel: [actionLabel] says which of the two things it will actually do
 * (watch live, or arm a reminder for a program still ahead).
 */
@Composable
private fun MobileProgramHitRow(
    hit: MobileGuideProgramHit,
    actionLabel: String,
    actionActive: Boolean,
    onClick: () -> Unit
) {
    val use24Hour = rememberUse24HourClock()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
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
            text = hit.item.channel.displayName.ifBlank { hit.item.channel.name } + "  ·  " +
                formatTimeRange(
                    hit.program.startUtcMillis,
                    hit.program.endUtcMillis,
                    use24Hour
                ),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = actionLabel,
            color = if (actionActive) KBAccentText else KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * "It just started": the in-guide half of a program reminder.
 *
 * The other half is the worker's notification, which fires whether or not this
 * screen is open; WATCH reuses the ordinary channel-tune path.
 */
@Composable
private fun MobileReminderBanner(
    reminder: IptvReminderStore.Reminder,
    onWatch: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(KBShapePanel)
            .background(KBAccent.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.guide_starting_now),
                color = KBAccentText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = reminder.programTitle,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = reminder.channelName,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        KBButton(label = stringResource(R.string.guide_watch)) { onWatch() }
        Text(
            text = stringResource(R.string.addons_dismiss),
            color = KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(KBShapeCard)
                .clickable(onClick = onDismiss)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

/**
 * The groups manager: every group title the playlist has, hidden or not, with
 * the switch that takes it in or out of the guide.
 *
 * This is the undo for the channel sheet's "Hide group" row - and the only
 * phone-side way to hide a group without hiding each of its channels.
 */
@Composable
private fun MobileGroupsDialog(
    groupTitles: List<String>,
    groupLabel: (String) -> String = { it },
    groupOrder: List<String>,
    hiddenGroups: Set<String>,
    groupCounts: Map<String, Int> = emptyMap(),
    onToggle: (String) -> Unit,
    onMoveGroup: (String, Int) -> Unit,
    onHideAll: (Set<String>) -> Unit,
    onShowAll: () -> Unit,
    onDismiss: () -> Unit
) {
    // A5: full playlist groups (hidden included) plus non-reorderable pinned
    // collisions, identical to the TV manager's rows.
    val managerRows = remember(groupTitles, groupOrder, hiddenGroups, groupCounts) {
        buildGroupManagerRows(
            labels = groupTitles,
            hiddenGroups = hiddenGroups,
            savedOrder = groupOrder,
            groupCounts = groupCounts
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
    var pendingConfirm by remember { mutableStateOf<MobileGroupsConfirm?>(null) }
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.guide_groups_2),
            subtitle = stringResource(R.string.guide_n_hidden, hiddenGroups.size)
        ) {
            KBTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.guide_manager_search_groups),
                keyboardType = KeyboardType.Text,
                modifier = Modifier.fillMaxWidth()
            )
            if (filteredRows.isEmpty()) {
                Text(
                    text = stringResource(R.string.guide_no_channels_or_programs_match),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                // Batch D3: phone rows are lazy - 100+ groups scroll without
                // composing every row up front.
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredRows, key = { row -> row.label }) { row ->
                        val group = row.label
                        val hidden = IptvGroupIdentity.identity(group) in hiddenGroups
                        val reorderIndex =
                            reorderIndexByIdentity[IptvGroupIdentity.identity(group)] ?: 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {
                                    contentDescription = groupLabel(group)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = groupLabel(group),
                                    color = if (hidden) KBTextLo else KBTextHi,
                                    style = MaterialTheme.typography.bodyMedium,
                                    // Two lines so long names stay distinguishable.
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.guide_n_channels, row.channelCount),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            // ▲ / ▼ move the group one slot and persist at once. A
                            // pinned collision row cannot move; at either end the
                            // press is a defined no-op.
                            KBButton(
                                label = "",
                                leadingIcon = Icons.Filled.KeyboardArrowUp,
                                contentDescription = stringResource(
                                    R.string.guide_move_group_up_named,
                                    groupLabel(group)
                                ),
                                enabled = row.reorderable && reorderIndex > 0
                            ) { onMoveGroup(group, -1) }
                            KBButton(
                                label = "",
                                leadingIcon = Icons.Filled.KeyboardArrowDown,
                                contentDescription = stringResource(
                                    R.string.guide_move_group_down_named,
                                    groupLabel(group)
                                ),
                                enabled = row.reorderable && reorderIndex < reorderableCount - 1
                            ) { onMoveGroup(group, 1) }
                            KBButton(label = if (hidden) stringResource(R.string.settings_show) else stringResource(R.string.guide_hide)) {
                                if (hidden) onToggle(group)
                                else pendingConfirm = MobileGroupsConfirm.HideGroup(group)
                            }
                        }
                    }
                }
            }

            if (groupTitles.isNotEmpty()) {
                KBButton(
                    label = stringResource(R.string.guide_hide_all_groups),
                    modifier = Modifier.fillMaxWidth()
                ) { pendingConfirm = MobileGroupsConfirm.HideAll(groupTitles.toSet()) }
            }
            if (hiddenGroups.isNotEmpty()) {
                KBButton(
                    label = stringResource(R.string.guide_show_all_groups),
                    modifier = Modifier.fillMaxWidth()
                ) { pendingConfirm = MobileGroupsConfirm.ShowAll }
            }
            KBButton(
                label = stringResource(R.string.action_close),
                modifier = Modifier.fillMaxWidth()
            ) { onDismiss() }
        }
    }
    pendingConfirm?.let { pending ->
        when (pending) {
            is MobileGroupsConfirm.HideGroup -> MobileConfirmDialog(
                title = stringResource(R.string.guide_hide_group_title, groupLabel(pending.group)),
                body = stringResource(R.string.guide_removes_every_channel_in_this_group_from),
                confirmLabel = stringResource(R.string.guide_hide),
                onConfirm = {
                    pendingConfirm = null
                    onToggle(pending.group)
                },
                onDismiss = { pendingConfirm = null }
            )
            is MobileGroupsConfirm.HideAll -> MobileConfirmDialog(
                title = stringResource(R.string.guide_hide_all_groups),
                body = stringResource(R.string.guide_hide_all_groups_body, pending.groups.size),
                confirmLabel = stringResource(R.string.guide_hide),
                onConfirm = {
                    pendingConfirm = null
                    onHideAll(pending.groups)
                },
                onDismiss = { pendingConfirm = null }
            )
            MobileGroupsConfirm.ShowAll -> MobileConfirmDialog(
                title = stringResource(R.string.guide_show_all_groups),
                body = stringResource(R.string.guide_show_all_groups_body, hiddenGroups.size),
                confirmLabel = stringResource(R.string.guide_show_all_groups),
                onConfirm = {
                    pendingConfirm = null
                    onShowAll()
                },
                onDismiss = { pendingConfirm = null }
            )
        }
    }
}

/** C1: dirty-draft leave choice: Apply / Discard / Stay. */
@Composable
private fun MobileDraftLeaveDialog(
    onApply: () -> Unit,
    onDiscard: () -> Unit,
    onStay: () -> Unit
) {
    Dialog(onDismissRequest = onStay) {
        KBDialogPanel(title = stringResource(R.string.guide_draft_leave_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KBButton(
                    label = stringResource(R.string.guide_draft_leave_apply),
                    modifier = Modifier.fillMaxWidth()
                ) { onApply() }
                KBButton(
                    label = stringResource(R.string.guide_draft_leave_discard),
                    danger = true,
                    modifier = Modifier.fillMaxWidth()
                ) { onDiscard() }
                KBButton(
                    label = stringResource(R.string.guide_draft_leave_stay),
                    modifier = Modifier.fillMaxWidth()
                ) { onStay() }
            }
        }
    }
}

@Composable
private fun MobileConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = title) {
            Text(
                text = body,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            KBButton(
                label = stringResource(R.string.action_cancel),
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
            KBButton(
                label = confirmLabel,
                danger = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = onConfirm
            )
        }
    }
}

@Composable
private fun MobileGuideStatus(
    message: String,
    onRecover: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .padding(bottom = MobileNavClearanceDp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            color = KBTextLo,
            style = MaterialTheme.typography.bodyMedium,
            modifier = if (onRecover != null) {
                Modifier
                    .clickable(onClick = onRecover)
                    .padding(12.dp)
            } else {
                Modifier
            }
        )
    }
}

@Composable
private fun MobileGuideErrorLine(
    message: String,
    onRetry: (() -> Unit)? = null
) {
    Text(
        text = message,
        color = KBDanger,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .then(
                if (onRetry != null) {
                    Modifier.clickable(onClick = onRetry)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/**
 * The playlist/EPG configuration, as a phone form.
 *
 * Same fields and the same ViewModel calls as the TV's `SetupPanel`, without
 * its focus containment: a touch form has no D-pad to trap, the soft keyboard
 * is an ordinary IME, and the only Back contract it needs is "leave this page"
 * or "go back to the guide" - which the caller owns.
 */
@Composable
private fun MobileGuideSetup(
    playlist: IptvPlaylist?,
    playlistUrl: String,
    epgUrl: String,
    playlistName: String,
    isLoading: Boolean,
    isImportingGuide: Boolean,
    guideImportLabel: String,
    guideStatus: GuideRefreshStatus,
    error: String?,
    guideError: String?,
    channelCount: Int,
    hiddenChannels: List<IptvChannel>,
    onManageHidden: () -> Unit,
    extraPlaylistUrls: String,
    extraEpgUrls: String,
    groupTitles: List<String>,
    hiddenGroupCount: Int,
    onManageGroups: () -> Unit,
    onManageFavorites: () -> Unit = {},
    onManageRecents: () -> Unit = {},
    onManageOverrides: () -> Unit = {},
    onPlaylistUrlChanged: (String) -> Unit,
    onEpgUrlChanged: (String) -> Unit,
    onPlaylistNameChanged: (String) -> Unit,
    onExtraPlaylistUrlsChanged: (String) -> Unit,
    onExtraEpgUrlsChanged: (String) -> Unit,
    freeLineupInstalled: Boolean = false,
    freeLineupInstalling: Boolean = false,
    freeLineupFailed: Boolean = false,
    onInstallFreeLineup: () -> Unit = {},
    onRemoveFreeLineup: () -> Unit = {},
    freeLineupRepair: com.kennyb1201.kbstream.data.iptv.FreeLineup.RepairPlan? = null,
    onRepairFreeLineup: () -> Unit = {},
    disabledSourceUrls: Set<String> = emptySet(),
    extraPlaylistFailures: Set<String> = emptySet(),
    onToggleSource: (PlaylistSources.Source, Boolean) -> Unit = { _, _ -> },
    onMoveSource: (PlaylistSources.Source, Int) -> Unit = { _, _ -> },
    onToggleEpgSource: (EpgSources.Source, Boolean) -> Unit = { _, _ -> },
    onMoveEpgSource: (EpgSources.Source, Int) -> Unit = { _, _ -> },
    /** The installed sources, one row each - see [PlaylistSources]. */
    sources: List<PlaylistSources.Source> = emptyList(),
    onRemoveSource: (PlaylistSources.Source) -> Unit = {},
    /** Batch B5: configured guide sources, one row each with status/remove. */
    epgSources: List<EpgSources.Source> = emptyList(),
    onRemoveEpgSource: (EpgSources.Source) -> Unit = {},
    /** Batch G3: copy-sources door and its profiles. */
    copyProfiles: List<ProfileManager.Profile> = emptyList(),
    copySourcesAllowed: Boolean = false,
    onPreviewCopySources: (String, String?) -> IptvSourceCopy.Snapshot? = { _, _ -> null },
    onCopySources: (String, String?) -> Boolean = { _, _ -> false },
    /** Batch G4: validates and stores a picked local file into the draft. */
    onImportLocalFile: (String?, ByteArray) -> IptvLocalImportRules.FileImportError? =
        { _, _ -> null },
    onLoad: () -> Unit,
    onReload: () -> Unit = onLoad,
    onApplyDraft: () -> Unit = {},
    draftWarning: Boolean = false,
    onConfirmDraftWarning: () -> Unit = {},
    onDismissDraftWarning: () -> Unit = {},
    onImportGuide: () -> Unit,
    onCancelGuideImport: () -> Unit = {},
    onClear: () -> Unit = {},
    profileKey: String = "",
    onBack: () -> Unit
) {
    // A1: every field is masked by default; only the tapped one reveals, and
    // a profile switch re-masks all.
    var revealedField by remember(profileKey) { mutableStateOf<String?>(null) }
    fun toggleReveal(field: String) {
        revealedField = if (revealedField == field) null else field
    }
    // A2: destructive setup actions confirm first.
    var pendingRemoveSource by remember(profileKey) {
        mutableStateOf<PlaylistSources.Source?>(null)
    }
    var pendingRemoveEpgSource by remember(profileKey) {
        mutableStateOf<EpgSources.Source?>(null)
    }
    var pendingRemoveFree by remember(profileKey) { mutableStateOf(false) }
    var pendingClear by remember(profileKey) { mutableStateOf(false) }
    var showCopySources by remember(profileKey) { mutableStateOf(false) }
    var copyNotice by remember(profileKey) { mutableStateOf(false) }
    var fileImportError by remember(profileKey) {
        mutableStateOf<IptvLocalImportRules.FileImportError?>(null)
    }
    val launchFileImport = rememberIptvFileImporter(
        onPicked = { name, bytes ->
            fileImportError = onImportLocalFile(name, bytes)
        },
        onError = { error -> fileImportError = error }
    )
    // The clock the last-good status line reports its import time in.
    val use24Hour = rememberUse24HourClock()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .padding(bottom = MobileNavClearanceDp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MobileBackButton(onBack = onBack)
            Text(
                text = stringResource(R.string.guide_live_tv_setup),
                color = KBTextHi,
                fontFamily = InterFamily,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge
            )
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.guide_point_kbstream_at_an_m3u_playlist_and),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )

            // The free lineup: the offer when absent, the installed entry with
            // its Remove action when present. Same ViewModel calls as the TV
            // form - this is only the phone's own door to them.
            if (freeLineupInstalled) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = com.kennyb1201.kbstream.data.iptv.FreeLineup.installedLabel,
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (freeLineupInstalling) {
                            stringResource(R.string.guide_loading_the_free_channels)
                        } else {
                            // The same US-only line the TV form carries: the
                            // lineup's own filter (see FreeLineup.isUsChannel).
                            stringResource(R.string.guide_us_channels_only_news_local_stations_and_2)
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                KBButton(
                    label = stringResource(R.string.guide_remove_free_tv),
                    danger = true,
                    contentDescription = stringResource(
                        R.string.guide_remove_source_named,
                        com.kennyb1201.kbstream.data.iptv.FreeLineup.installedLabel
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) { pendingRemoveFree = true }
                if (freeLineupFailed) {
                    MobileGuideErrorLine(
                        stringResource(R.string.guide_the_free_lineup_didnt_load_check_the)
                    )
                }
                if (freeLineupRepair?.needsRepair == true) {
                    KBButton(
                        label = stringResource(R.string.guide_free_tv_repair),
                        modifier = Modifier.fillMaxWidth()
                    ) { onRepairFreeLineup() }
                }
            } else if (com.kennyb1201.kbstream.data.iptv.FreeLineup.builtInOfferAllowed) {
                KBButton(
                    label = if (freeLineupInstalling) {
                        stringResource(R.string.sports_installing_free_tv)
                    } else if (playlist == null) {
                        stringResource(R.string.sports_watch_free_channels)
                    } else {
                        stringResource(R.string.guide_add_free_tv_built_in)
                    },
                    enabled = !freeLineupInstalling,
                    modifier = Modifier.fillMaxWidth()
                ) { onInstallFreeLineup() }
                Text(
                    text = stringResource(R.string.guide_us_channels_only_news_local_stations_and),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
                if (playlist == null) {
                    // The secondary action needs no button here: the phone form
                    // puts the playlist fields directly below the offer, so
                    // "add your playlist" is the next thing on screen. What it
                    // does need is to say so.
                    Text(
                        text = stringResource(R.string.guide_add_your_playlist),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (freeLineupFailed) {
                    MobileGuideErrorLine(
                        stringResource(R.string.guide_the_free_lineup_didnt_load_check_the)
                    )
                }
                if (freeLineupRepair?.needsRepair == true) {
                    KBButton(
                        label = stringResource(R.string.guide_free_tv_repair),
                        modifier = Modifier.fillMaxWidth()
                    ) { onRepairFreeLineup() }
                }
            }

            // What is installed, above the fields that edit it. One Remove per
            // source behind a confirm + undo (A2). Same rows as the TV form,
            // same ViewModel calls. Batch B5 adds the guide-source rows below.
            if (sources.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    sources.forEach { source ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KBShapeRow)
                                .background(KBSurfaceRaised.copy(alpha = 0.82f))
                                .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                    text = if (source.isMain) {
                                        stringResource(R.string.guide_main_playlist)
                                    } else {
                                        stringResource(R.string.guide_extra_playlist)
                                    },
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            KBButton(
                                label = stringResource(R.string.action_remove),
                                danger = true,
                                contentDescription = stringResource(
                                    R.string.guide_remove_source_named,
                                    source.label
                                )
                            ) {
                                pendingRemoveSource = source
                            }
                        }
                    }
                }
            }

            // C3/C4: enable/disable, reorder, and per-source failures.
            if (sources.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    sources.forEachIndexed { index, source ->
                        val disabled = disabledSourceUrls.any {
                            it.trim().equals(source.url.trim(), ignoreCase = true)
                        }
                        val failed = extraPlaylistFailures.any {
                            it.trim().equals(source.url.trim(), ignoreCase = true)
                        }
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KBShapeRow)
                                .background(KBSurfaceRaised.copy(alpha = 0.82f))
                                .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            KBButton(
                                label = stringResource(if (disabled) R.string.guide_source_enable else R.string.guide_source_disable),
                                contentDescription = toggleLabel,
                                modifier = Modifier.semantics {
                                    stateDescription = toggleState
                                }
                            ) { onToggleSource(source, disabled) }
                            if (!source.isMain) {
                                val extraIndex = sources.take(index).count { !it.isMain }
                                val extraCount = sources.count { !it.isMain }
                                KBButton(
                                    label = "▲",
                                    enabled = extraIndex > 0,
                                    contentDescription = stringResource(R.string.guide_move_source_up)
                                ) { onMoveSource(source, -1) }
                                KBButton(
                                    label = "▼",
                                    enabled = extraIndex < extraCount - 1,
                                    contentDescription = stringResource(R.string.guide_move_source_down)
                                ) { onMoveSource(source, 1) }
                            }
                        }
                    }
                }
            }

            if (epgSources.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    epgSources.forEach { source ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KBShapeRow)
                                .background(KBSurfaceRaised.copy(alpha = 0.82f))
                                .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                        com.kennyb1201.kbstream.data.iptv.FreeLineup.installedLabel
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
                            val toggleLabel = stringResource(
                                if (source.enabled) R.string.guide_a11y_disable_source
                                else R.string.guide_a11y_enable_source,
                                source.label
                            )
                            val toggleState = stringResource(
                                if (source.enabled) R.string.guide_source_enabled_state
                                else R.string.guide_source_disabled_state
                            )
                            KBButton(
                                label = stringResource(if (source.enabled) R.string.guide_source_disable else R.string.guide_source_enable),
                                contentDescription = toggleLabel,
                                modifier = Modifier.semantics {
                                    stateDescription = toggleState
                                }
                            ) { onToggleEpgSource(source, !source.enabled) }
                            if (!source.isPrimary && !source.isManaged) {
                                val sourceIndex = epgSources.indexOf(source)
                                val extraIndex = epgSources.take(sourceIndex).count { !it.isPrimary && !it.isManaged }
                                val extraCount = epgSources.count { !it.isPrimary && !it.isManaged }
                                KBButton(
                                    label = "▲",
                                    enabled = extraIndex > 0,
                                    contentDescription = stringResource(R.string.guide_move_source_up)
                                ) { onMoveEpgSource(source, -1) }
                                KBButton(
                                    label = "▼",
                                    enabled = extraIndex < extraCount - 1,
                                    contentDescription = stringResource(R.string.guide_move_source_down)
                                ) { onMoveEpgSource(source, 1) }
                            }
                            KBButton(
                                label = stringResource(R.string.action_remove),
                                danger = true,
                                contentDescription = stringResource(
                                    R.string.guide_remove_source_named,
                                    source.label
                                )
                            ) {
                                pendingRemoveEpgSource = source
                            }
                        }
                    }
                }
            }

            // C5: field order matches the TV form exactly.
            SetupField(
                label = stringResource(R.string.guide_playlist_url_2),
                value = playlistUrl,
                placeholder = stringResource(R.string.guide_https_example_com_playlist_m3u),
                keyboardType = KeyboardType.Uri,
                revealed = revealedField == "playlistUrl",
                onToggleReveal = { toggleReveal("playlistUrl") },
                onValueChange = onPlaylistUrlChanged
            )

            SetupField(
                label = stringResource(R.string.guide_epg_url),
                value = epgUrl,
                placeholder = stringResource(R.string.guide_https_example_com_guide_xml),
                keyboardType = KeyboardType.Uri,
                revealed = revealedField == "epgUrl",
                onToggleReveal = { toggleReveal("epgUrl") },
                onValueChange = onEpgUrlChanged
            )

            // Extra sources: both multiline fields take one entry per line.
            SetupField(
                label = stringResource(R.string.guide_extra_epg_sources_optional),
                value = extraEpgUrls,
                placeholder = stringResource(R.string.guide_one_url_per_line),
                keyboardType = KeyboardType.Uri,
                multiline = true,
                revealed = revealedField == "extraEpgUrls",
                onToggleReveal = { toggleReveal("extraEpgUrls") },
                pasteAppends = true,
                onValueChange = onExtraEpgUrlsChanged
            )

            SetupField(
                label = stringResource(R.string.guide_extra_playlists_optional),
                value = extraPlaylistUrls,
                placeholder = stringResource(R.string.guide_one_url_per_line),
                keyboardType = KeyboardType.Uri,
                multiline = true,
                revealed = revealedField == "extraPlaylistUrls",
                onToggleReveal = { toggleReveal("extraPlaylistUrls") },
                pasteAppends = true,
                onValueChange = onExtraPlaylistUrlsChanged
            )

            SetupField(
                label = stringResource(R.string.guide_playlist_name_optional),
                value = playlistName,
                placeholder = stringResource(R.string.guide_my_provider),
                keyboardType = KeyboardType.Text,
                revealed = revealedField == "playlistName",
                onToggleReveal = { toggleReveal("playlistName") },
                onValueChange = onPlaylistNameChanged
            )

            // Batch G3/G4: copy sources from another profile (adult
            // destination only) or import a local playlist/guide file.
            if (copySourcesAllowed) {
                KBButton(
                    label = stringResource(R.string.guide_copy_sources_title),
                    modifier = Modifier.fillMaxWidth()
                ) { showCopySources = true }
            }
            KBButton(
                label = stringResource(R.string.guide_file_import),
                modifier = Modifier.fillMaxWidth()
            ) {
                fileImportError = null
                launchFileImport()
            }
            Text(
                text = stringResource(R.string.guide_file_import_hint),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
            if (copyNotice) {
                Text(
                    text = stringResource(R.string.guide_copy_sources_copied),
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            localFileImportErrorText(fileImportError)?.let { message ->
                MobileGuideErrorLine(message)
            }

            KBButton(
                label = stringResource(R.string.addons_apply),
                modifier = Modifier.fillMaxWidth()
            ) { onApplyDraft() }

            KBButton(
                label = if (playlist == null) stringResource(R.string.guide_load_playlist) else stringResource(R.string.guide_reload_playlist),
                // C5: extras-only profiles load on the phone too.
                enabled = !isLoading && (playlistUrl.isNotBlank() || extraPlaylistUrls.isNotBlank() || freeLineupInstalled),
                modifier = Modifier.fillMaxWidth()
            ) { onLoad() }

            // C5: RELOAD force-refreshes the guide whatever the freshness window.
            KBButton(
                label = stringResource(R.string.guide_reload),
                enabled = !isLoading && (playlistUrl.isNotBlank() || extraPlaylistUrls.isNotBlank() || freeLineupInstalled),
                modifier = Modifier.fillMaxWidth()
            ) { onReload() }

            KBButton(
                label = if (isImportingGuide) stringResource(R.string.bingecat_lists_importing) else stringResource(R.string.guide_import_guide),
                enabled = !isImportingGuide && !isLoading &&
                    (epgUrl.isNotBlank() || extraEpgUrls.isNotBlank()),
                modifier = Modifier.fillMaxWidth()
            ) { onImportGuide() }

            // The way out of a long pass, beside the live progress line below
            // and only while one is running - the phone's copy of the TV form's
            // own action (see IptvViewModel.cancelGuideImport).
            if (isImportingGuide) {
                KBButton(
                    label = stringResource(R.string.guide_cancel_import),
                    modifier = Modifier.fillMaxWidth()
                ) { onCancelGuideImport() }
            }

            // A2/A3: phone gains CLEAR with the same contract as TV: confirm,
            // whole-form reset, cancels in-flight load, propagates clear-all,
            // and an 8 s undo window.
            KBButton(
                label = stringResource(R.string.addons_clear),
                danger = true,
                modifier = Modifier.fillMaxWidth()
            ) { pendingClear = true }

            // F1a: the two PERSISTENT status lines live beside the button that
            // fixes them - which source last landed, and whether the background
            // refresh has given up. They were on the guide's main column, under
            // the chips, taking rows from the grid every time the viewer opened
            // it; the reason they exist is unchanged (a guide goes stale before
            // it reads blank), so they moved here instead of going away. The
            // TRANSIENT import label stays on the main screen (F1b).
            if (guideStatus.lastGoodLabel(use24Hour).isNotBlank()) {
                Text(
                    text = guideStatus.lastGoodLabel(use24Hour),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(vertical = 2.dp)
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
                    color = KBDanger,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .padding(vertical = 2.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            if (guideImportLabel.isNotBlank()) {
                Text(
                    text = if (isImportingGuide) {
                        stringResource(R.string.guide_importing_guide, guideImportLabel)
                    } else {
                        guideImportLabel
                    },
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            error?.takeIf { it.isNotBlank() }?.let { message ->
                MobileGuideErrorLine(message)
            }
            guideError?.takeIf { it.isNotBlank() }?.let { message ->
                MobileGuideErrorLine(message)
            }

            playlist?.let { loaded ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = loaded.name?.trim().orEmpty().let { loadedName ->
                            when {
                                loadedName.isEmpty() -> stringResource(R.string.guide_playlist_loaded)
                                loadedName == FreeLineup.NAME -> stringResource(R.string.guide_free_tv_name)
                                else -> loadedName
                            }
                        },
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.guide_n_channels, channelCount),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                KBButton(
                    label = stringResource(R.string.guide_back_to_the_guide),
                    modifier = Modifier.fillMaxWidth()
                ) { onBack() }

                // The undo for the channel menu's hide row. Only shown when
                // something is actually hidden - an always-visible "(0)" button
                // is noise on a form this short.
                if (hiddenChannels.isNotEmpty()) {
                    KBButton(
                        label = stringResource(
                            R.string.guide_hidden_channels_count,
                            hiddenChannels.size
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) { onManageHidden() }
                }

                // The groups manager is also how a group hidden FROM the channel
                // sheet is restored.
                if (groupTitles.isNotEmpty()) {
                    KBButton(
                        label = if (hiddenGroupCount > 0) {
                            stringResource(
                                R.string.guide_groups_hidden_count,
                                hiddenGroupCount
                            )
                        } else {
                            stringResource(R.string.guide_groups)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { onManageGroups() }
                }

                // F1/F2/F6: favorites, recents and channel overrides managers.
                if (playlist != null) {
                    KBButton(
                        label = stringResource(R.string.guide_favorites_manager),
                        modifier = Modifier.fillMaxWidth()
                    ) { onManageFavorites() }
                    KBButton(
                        label = stringResource(R.string.guide_recents_manager),
                        modifier = Modifier.fillMaxWidth()
                    ) { onManageRecents() }
                    KBButton(
                        label = stringResource(R.string.guide_overrides_title),
                        modifier = Modifier.fillMaxWidth()
                    ) { onManageOverrides() }
                }
            }

            if (isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    com.kennyb1201.kbstream.ui.components.KBSpinner(
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.guide_loading_playlist),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // A2 confirmations, inside the setup composition so they close with it.
    if (showCopySources) {
        MobileCopySourcesDialog(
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
    pendingRemoveSource?.let { source ->
        MobileConfirmDialog(
            title = stringResource(R.string.guide_remove_source_title),
            body = stringResource(
                R.string.guide_remove_source_body,
                GuideRefreshStatus.sourceLabel(source.url)
                    .ifBlank { stringResource(R.string.guide_playlist_setup_2) }
            ),
            confirmLabel = stringResource(R.string.action_remove),
            onConfirm = {
                val chosen = source
                pendingRemoveSource = null
                onRemoveSource(chosen)
            },
            onDismiss = { pendingRemoveSource = null }
        )
    }
    pendingRemoveEpgSource?.let { source ->
        MobileConfirmDialog(
            title = stringResource(R.string.guide_remove_guide_source_title),
            body = stringResource(R.string.guide_remove_guide_source_body, source.label),
            confirmLabel = stringResource(R.string.action_remove),
            onConfirm = {
                val chosen = source
                pendingRemoveEpgSource = null
                onRemoveEpgSource(chosen)
            },
            onDismiss = { pendingRemoveEpgSource = null }
        )
    }
    if (pendingRemoveFree) {
        MobileConfirmDialog(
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
        MobileConfirmDialog(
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
        MobileConfirmDialog(
            title = stringResource(R.string.guide_url_warning_title),
            body = stringResource(R.string.guide_url_warning_body),
            confirmLabel = stringResource(R.string.addons_apply),
            onConfirm = onConfirmDraftWarning,
            onDismiss = onDismissDraftWarning
        )
    }
}

/** G3: phone copy-sources dialog, same PIN gate and draft-only copy as TV. */
@Composable
private fun MobileCopySourcesDialog(
    profiles: List<ProfileManager.Profile>,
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
        KBDialogPanel(title = stringResource(R.string.guide_copy_sources_title)) {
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
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    profiles.forEach { profile ->
                        MobileFilterChip(
                            label = profile.name,
                            selected = profile.id == sourceId,
                            onClick = {
                                sourceId = profile.id
                                sourcePin = ""
                                verifiedPin = null
                                pinError = false
                                snapshot = null
                                sourceUnlocked = !IptvSourceCopy.requiresPin(profile)
                            }
                        )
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
                        keyboardType = KeyboardType.Number,
                        visualTransformation =
                            androidx.compose.ui.text.input.PasswordVisualTransformation(),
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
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
                        Unit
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            ) { onDismiss() }
        }
    }
}

/** G4: phone shared-playlist offer. */
@Composable
private fun MobileSharePlaylistOfferDialog(
    onAdd: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(R.string.guide_share_offer_title)) {
            Text(
                text = stringResource(R.string.guide_share_offer_body),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            KBButton(
                label = stringResource(R.string.guide_share_offer_add),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            ) { onAdd() }
            KBButton(
                label = stringResource(R.string.action_cancel),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) { onDismiss() }
        }
    }
}

/** One labelled URL field, with the paste shortcut a phone form still wants. */
@Composable
private fun SetupField(
    label: String,
    value: String,
    placeholder: String,
    keyboardType: KeyboardType,
    onValueChange: (String) -> Unit,
    /** True for the two "one per line" list fields; single-value fields stay one line. */
    multiline: Boolean = false,
    revealed: Boolean = false,
    onToggleReveal: (() -> Unit)? = null,
    /** Batch G5: extras paste appends a new line, never replaces the list. */
    pasteAppends: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KBTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = placeholder,
                semanticsLabel = label,
                keyboardType = keyboardType,
                multiline = multiline,
                visualTransformation = secretFieldTransformation(revealed),
                modifier = Modifier.weight(1f)
            )
            KBPasteChip(
                onPaste = { pasted ->
                    onValueChange(
                        if (pasteAppends) {
                            IptvSetupRules.appendPastedLine(value, pasted)
                        } else {
                            pasted
                        }
                    )
                },
                contentDescription = if (pasteAppends) {
                    stringResource(R.string.guide_paste_extra_line)
                } else {
                    null
                }
            )
            if (onToggleReveal != null) {
                IconButton(onClick = onToggleReveal) {
                    Icon(
                        imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(
                            if (revealed) R.string.guide_mask_field else R.string.guide_reveal_field
                        ),
                        tint = KBTextHi
                    )
                }
            }
        }
    }
}

/**
 * The TV channel menu, as a bottom sheet: favourite, catch-up, hide.
 *
 * The TV menu is a focus-anchored dialog with the same rows plus reminders and
 * a zap entry; a sheet is what a thumb can reach and what the platform already
 * knows how to dismiss (tap the scrim, swipe down, Back), so none of the focus
 * plumbing comes across.
 *
 * Catch-up is offered only when the provider actually advertises it AND the
 * route has somewhere to send the recording - an action that cannot play must
 * not be on the menu.
 */
@Composable
private fun MobileChannelActionsSheet(
    channelName: String,
    isFavorite: Boolean,
    hasCatchup: Boolean,
    groupTitle: String?,
    reminderTitle: String?,
    reminderActive: Boolean,
    onToggleFavorite: () -> Unit,
    onToggleReminder: () -> Unit,
    onToggleGroup: () -> Unit,
    onHide: () -> Unit,
    onCatchup: () -> Unit,
    onDismiss: () -> Unit
) {
    KBModalSheet(onDismissRequest = onDismiss) {
        KBSheetContent {
            KBPanelHeading(title = channelName)
            Spacer(modifier = Modifier.height(2.dp))

            GuideSheetRow(
                label = if (isFavorite) stringResource(R.string.guide_remove_from_favorites_2) else stringResource(R.string.guide_add_to_favorites_2),
                description = if (isFavorite) {
                    stringResource(R.string.guide_the_favorites_chip_stops_listing_this_channel)
                } else {
                    stringResource(R.string.guide_pins_this_channel_to_the_favorites_chip)
                },
                onClick = onToggleFavorite
            )

            if (hasCatchup) {
                GuideSheetRow(
                    label = stringResource(R.string.guide_catch_up_tv_2),
                    description = stringResource(R.string.guide_play_something_this_channel_already_aired),
                    onClick = onCatchup
                )
            }

            if (reminderTitle != null) {
                GuideSheetRow(
                    label = if (reminderActive) {
                        stringResource(R.string.guide_remove_reminder_2)
                    } else {
                        stringResource(R.string.guide_remind_me_title, reminderTitle)
                    },
                    description = if (reminderActive) {
                        stringResource(R.string.guide_the_alert_for_this_program_is_cancelled)
                    } else {
                        stringResource(R.string.guide_alerts_when_this_program_starts_even_if)
                    },
                    onClick = onToggleReminder
                )
            }

            if (groupTitle != null) {
                GuideSheetRow(
                    label = stringResource(R.string.guide_hide_group_title, groupTitle),
                    description = stringResource(R.string.guide_removes_every_channel_in_this_group_from),
                    isDestructive = true,
                    onClick = onToggleGroup
                )
            }

            GuideSheetRow(
                label = stringResource(R.string.guide_hide_this_channel),
                description = stringResource(R.string.guide_removes_it_from_the_guide_playlist_setup),
                isDestructive = true,
                onClick = onHide
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

/** One sheet row: the label, its consequence, and a full-width tap target. */
@Composable
private fun GuideSheetRow(
    label: String,
    description: String?,
    onClick: () -> Unit,
    isDestructive: Boolean = false
) {
    KBSheetRow(
        label = label,
        description = description,
        isDestructive = isDestructive,
        onClick = onClick
    )
}

/**
 * The catch-up program list: what this provider can still serve, newest first.
 *
 * Empty and loading are distinct states on purpose - a provider that advertises
 * catch-up but has no guide history in the window lands on the empty message,
 * which explains itself rather than looking broken.
 */
@Composable
private fun MobileCatchupDialog(
    channelName: String,
    programs: List<CatchupProgram>,
    loading: Boolean,
    /** Why the read failed, when it did - see [IptvViewModel.catchupError]. */
    error: String? = null,
    onDismiss: () -> Unit,
    onPlay: (CatchupProgram) -> Unit
) {
    val use24Hour = rememberUse24HourClock()
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(R.string.guide_catch_up_tv_2), subtitle = channelName) {
            when {
                loading -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 10.dp)
                ) {
                    com.kennyb1201.kbstream.ui.components.KBSpinner(
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.guide_loading_catch_up_programs),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                // A failed read says so instead of borrowing the "no history"
                // sentence, which is the wrong advice for a dead provider.
                programs.isEmpty() -> Text(
                    text = error ?: stringResource(R.string.guide_no_recent_catchup),
                    color = if (error != null) KBDanger else KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )

                else -> Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    programs.forEach { program ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KBShapeRow)
                                .clickable { onPlay(program) }
                                .background(KBSurfaceRaised.copy(alpha = 0.7f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = KidsLiveTvFilter.safeTitle(
                                    program.title,
                                    program.description
                                ) ?: "",
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = com.kennyb1201.kbstream.ui.iptv.catchupWindowUi(
                                    program.startUtcMillis,
                                    program.endUtcMillis,
                                    use24Hour = use24Hour
                                ),
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }

            KBButton(
                label = stringResource(R.string.action_close),
                modifier = Modifier.fillMaxWidth()
            ) { onDismiss() }
        }
    }
}

/**
 * The way back from "Hide this channel": the players' hidden ids resolved to
 * names, each with UNHIDE, plus UNHIDE ALL.
 *
 * Hiding is only offered on the sheet because this exists - a destructive row
 * with no undo on the phone would be a one-way door.
 */
@Composable
private fun MobileHiddenChannelsDialog(
    channels: List<IptvChannel>,
    onUnhide: (String) -> Unit,
    onUnhideAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var pendingUnhideAll by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val filteredChannels = remember(channels, query) {
        filterManagerItems(
            channels,
            query,
            { it.displayName },
            { it.name },
            { it.groupTitle },
            { it.tvgChno }
        )
    }
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.guide_hidden_channels),
            subtitle = stringResource(R.string.guide_n_hidden, channels.size)
        ) {
            KBTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.guide_search_channels),
                keyboardType = KeyboardType.Text,
                modifier = Modifier.fillMaxWidth()
            )
            if (filteredChannels.isEmpty()) {
                Text(
                    text = stringResource(R.string.guide_no_channels_or_programs_match),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                // Batch D3: lazy rows for long hidden-channel lists.
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(filteredChannels, key = { _, channel -> channel.id }) { _, channel ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // F5: manager rows paint logo + number (SD/HD stay
                            // distinguishable when unhiding).
                            MobileChannelLogo(
                                logoUrl = channel.logoUrl,
                                name = channel.displayName.ifBlank { channel.name },
                                modifier = Modifier.size(36.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.displayName.ifBlank { channel.name },
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = ChannelNumberEntry.displayNumber(channel.tvgChno, 0),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            KBButton(label = stringResource(R.string.guide_unhide)) { onUnhide(channel.id) }
                        }
                    }
                }
            }

            KBButton(
                label = stringResource(R.string.guide_unhide_all),
                modifier = Modifier.fillMaxWidth()
            ) { pendingUnhideAll = true }
            KBButton(
                label = stringResource(R.string.action_close),
                modifier = Modifier.fillMaxWidth()
            ) { onDismiss() }
        }
    }
    if (pendingUnhideAll) {
        MobileConfirmDialog(
            title = stringResource(R.string.guide_show_all),
            body = stringResource(R.string.guide_show_all_body, channels.size),
            confirmLabel = stringResource(R.string.guide_show_all),
            onConfirm = {
                pendingUnhideAll = false
                onUnhideAll()
            },
            onDismiss = { pendingUnhideAll = false }
        )
    }
}

// ── Batch F managers (phone): favorites, recents, channel overrides ─────

@Composable
private fun MobileManagerChannelRow(
    title: String,
    subtitle: String,
    logoUrl: String?,
    actionLabel: String,
    onAction: () -> Unit,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    moveUpEnabled: Boolean = true,
    moveDownEnabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapeRow)
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MobileChannelLogo(
            logoUrl = logoUrl,
            name = title,
            modifier = Modifier.size(36.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onMoveUp != null) {
            KBButton(label = "▲", enabled = moveUpEnabled) { onMoveUp() }
        }
        if (onMoveDown != null) {
            KBButton(label = "▼", enabled = moveDownEnabled) { onMoveDown() }
        }
        KBButton(label = actionLabel) { onAction() }
    }
}

/** F1: review, manual reorder, remove-one, clear-all (confirm + undo). */
@Composable
private fun MobileFavoritesManagerDialog(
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(items, key = { _, item -> "fav-" + item.channelKey() }) { index, item ->
                        val key = item.channelKey()
                        MobileManagerChannelRow(
                            title = item.channel.displayName,
                            subtitle = ChannelNumberEntry.displayNumber(item.channel.tvgChno, 0),
                            logoUrl = ChannelLogos.bestLogoUrl(
                                item.channel.logoUrl,
                                item.epgChannel?.iconUrl
                            ),
                            actionLabel = stringResource(R.string.guide_remove_from_favorites_2),
                            onAction = { onRemove(key) },
                            onMoveUp = { onMove(key, -1) },
                            onMoveDown = { onMove(key, 1) },
                            moveUpEnabled = index > 0,
                            moveDownEnabled = index < items.lastIndex
                        )
                    }
                }
                KBButton(
                    label = stringResource(R.string.guide_favorites_clear_all),
                    modifier = Modifier.fillMaxWidth()
                ) { pendingClear = true }
            }
            KBButton(
                label = stringResource(R.string.action_close),
                modifier = Modifier.fillMaxWidth()
            ) { onDismiss() }
        }
    }
    if (pendingClear) {
        MobileConfirmDialog(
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
private fun MobileRecentsManagerDialog(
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(items, key = { _, item -> "recent-" + item.channelKey() }) { _, item ->
                        val key = item.channelKey()
                        MobileManagerChannelRow(
                            title = item.channel.displayName,
                            subtitle = ChannelNumberEntry.displayNumber(item.channel.tvgChno, 0),
                            logoUrl = ChannelLogos.bestLogoUrl(
                                item.channel.logoUrl,
                                item.epgChannel?.iconUrl
                            ),
                            actionLabel = stringResource(R.string.guide_recents_remove),
                            onAction = { onRemove(key) }
                        )
                    }
                }
                KBButton(
                    label = stringResource(R.string.guide_recents_clear_all),
                    modifier = Modifier.fillMaxWidth()
                ) { pendingClear = true }
            }
            KBButton(
                label = stringResource(R.string.action_close),
                modifier = Modifier.fillMaxWidth()
            ) { onDismiss() }
        }
    }
    if (pendingClear) {
        MobileConfirmDialog(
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

/** F6: one phone override edit, shown inside the manager dialog. */
private sealed interface MobileOverrideEdit {
    data class Rename(val id: String, val current: String) : MobileOverrideEdit
    data class Number(val id: String, val current: String) : MobileOverrideEdit
    data class Logo(val id: String, val current: String) : MobileOverrideEdit
    data class Clear(val id: String, val name: String) : MobileOverrideEdit
    data object ClearAll : MobileOverrideEdit
}

/** F6: rename, renumber, logo override, channel reorder, clear / clear all. */
@Composable
private fun MobileChannelOverridesManagerDialog(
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
    var edit by remember { mutableStateOf<MobileOverrideEdit?>(null) }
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
                    keyboardType = KeyboardType.Text,
                    modifier = Modifier.fillMaxWidth()
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.guide_no_channels_or_programs_match),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(filtered, key = { _, channel -> "override-" + channel.id }) { index, channel ->
                            val override = overrides.byId[channel.id]
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapeRow)
                                    .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MobileChannelLogo(
                                        logoUrl = channel.logoUrl,
                                        name = channel.displayName,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = channel.displayName,
                                            color = KBTextHi,
                                            style = MaterialTheme.typography.bodyMedium,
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
                                    KBButton(label = "▲", enabled = index > 0) {
                                        onMove(channel.id, -1)
                                    }
                                    KBButton(label = "▼", enabled = index < filtered.lastIndex) {
                                        onMove(channel.id, 1)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    KBButton(
                                        label = stringResource(R.string.guide_override_rename),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        edit = MobileOverrideEdit.Rename(
                                            channel.id,
                                            override?.name?.takeIf { it.isNotBlank() }
                                                ?: channel.displayName
                                        )
                                    }
                                    KBButton(
                                        label = stringResource(R.string.guide_override_renumber),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        edit = MobileOverrideEdit.Number(
                                            channel.id,
                                            override?.chno.orEmpty()
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    KBButton(
                                        label = stringResource(R.string.guide_override_logo),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        edit = MobileOverrideEdit.Logo(
                                            channel.id,
                                            override?.logoUrl.orEmpty()
                                        )
                                    }
                                    KBButton(
                                        label = stringResource(R.string.guide_override_clear),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        edit = MobileOverrideEdit.Clear(channel.id, channel.displayName)
                                    }
                                }
                            }
                        }
                    }
                }
                KBButton(
                    label = stringResource(R.string.guide_override_clear_all),
                    modifier = Modifier.fillMaxWidth()
                ) { edit = MobileOverrideEdit.ClearAll }
                KBButton(
                    label = stringResource(R.string.action_close),
                    modifier = Modifier.fillMaxWidth()
                ) { onDismiss() }
            }

            is MobileOverrideEdit.Rename -> {
                var text by remember(mode) { mutableStateOf(mode.current) }
                KBDialogPanel(
                    title = stringResource(R.string.guide_override_rename),
                    subtitle = stringResource(R.string.guide_override_rename_hint)
                ) {
                    KBTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = stringResource(R.string.guide_override_rename_hint),
                        keyboardType = KeyboardType.Text,
                        modifier = Modifier.fillMaxWidth()
                    )
                    KBButton(
                        label = stringResource(R.string.guide_override_rename),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        onRename(mode.id, text)
                        edit = null
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.fillMaxWidth()
                    ) { edit = null }
                }
            }

            is MobileOverrideEdit.Number -> {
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
                        keyboardType = KeyboardType.Text,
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
                    KBButton(
                        label = stringResource(R.string.guide_override_renumber),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (onRenumber(mode.id, text)) edit = null else invalid = true
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.fillMaxWidth()
                    ) { edit = null }
                }
            }

            is MobileOverrideEdit.Logo -> {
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
                        keyboardType = KeyboardType.Text,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (invalid) {
                        Text(
                            text = stringResource(R.string.guide_override_logo_invalid),
                            color = KBDanger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    KBButton(
                        label = stringResource(R.string.guide_override_logo),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (onLogo(mode.id, text)) edit = null else invalid = true
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.fillMaxWidth()
                    ) { edit = null }
                }
            }

            is MobileOverrideEdit.Clear -> KBDialogPanel(
                title = stringResource(R.string.guide_override_clear_title),
                subtitle = mode.name
            ) {
                Text(
                    text = stringResource(R.string.guide_override_clear_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                KBButton(
                    label = stringResource(R.string.guide_override_clear),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    onClear(mode.id)
                    edit = null
                }
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.fillMaxWidth()
                ) { edit = null }
            }

            MobileOverrideEdit.ClearAll -> KBDialogPanel(
                title = stringResource(R.string.guide_override_clear_all_title)
            ) {
                Text(
                    text = stringResource(R.string.guide_override_clear_all_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                KBButton(
                    label = stringResource(R.string.guide_override_clear_all),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    onClearAll()
                    edit = null
                }
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.fillMaxWidth()
                ) { edit = null }
            }
        }
    }
}
