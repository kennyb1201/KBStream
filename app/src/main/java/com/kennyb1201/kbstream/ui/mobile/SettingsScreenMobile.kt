package com.kennyb1201.kbstream.ui.mobile

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.showPillToast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.backup.BackupManager
import com.kennyb1201.kbstream.data.badges.StreamBadgeEngine
import com.kennyb1201.kbstream.data.debrid.CloudMatch
import com.kennyb1201.kbstream.data.debrid.TORBOX_VERIFIED_MARKER
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudStore
import com.kennyb1201.kbstream.data.debrid.TorBoxCopy
import com.kennyb1201.kbstream.data.debrid.TorBoxReview
import com.kennyb1201.kbstream.data.debrid.TorBoxSyncStatus
import com.kennyb1201.kbstream.data.debrid.torboxSyncStatusLine
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.player.ExternalPlayer
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.data.settings.apiKeyValueRejection
import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.update.AppUpdater
import com.kennyb1201.kbstream.data.update.PlayUpdater
import com.kennyb1201.kbstream.domain.streamengine.AutoPlayQuality
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.download.formatDownloadBytes
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.settings.AnimeTrackerRows
import com.kennyb1201.kbstream.ui.settings.connectedAsLabel
import com.kennyb1201.kbstream.ui.settings.needsReconnectLabel
import com.kennyb1201.kbstream.ui.settings.readOnlyLabel
import com.kennyb1201.kbstream.ui.settings.rememberBingeCatProfileName
import com.kennyb1201.kbstream.ui.settings.rememberSimklAccountName
import com.kennyb1201.kbstream.ui.settings.rememberTraktAccountName
import com.kennyb1201.kbstream.data.cast.CastSender
import com.kennyb1201.kbstream.data.cast.castSenderAllowed
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.components.touch.KBPasteChip
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.MobileEyebrow
import com.kennyb1201.kbstream.ui.components.touch.MobileFilterChip
import com.kennyb1201.kbstream.ui.components.touch.MobileSpacing
import com.kennyb1201.kbstream.ui.player.NightStrength
import com.kennyb1201.kbstream.ui.player.PlayerAudioTuning
import com.kennyb1201.kbstream.ui.player.PlayerHdrDim
import com.kennyb1201.kbstream.ui.player.PlayerTrackBridge
import com.kennyb1201.kbstream.ui.player.segmentNoun
import com.kennyb1201.kbstream.ui.player.SubtitleModeRules
import com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle
import com.kennyb1201.kbstream.ui.settings.BackupExportDialog
import com.kennyb1201.kbstream.ui.settings.BackupImportPassphraseDialog
import com.kennyb1201.kbstream.ui.settings.BackupProfileConflictDialog
import com.kennyb1201.kbstream.ui.settings.SetupFromDeviceDialog
import com.kennyb1201.kbstream.ui.settings.SettingsGroup
import com.kennyb1201.kbstream.ui.settings.SettingsPane
import com.kennyb1201.kbstream.ui.settings.settingsGroupLabel
import com.kennyb1201.kbstream.ui.settings.settingsPaneBlurb
import com.kennyb1201.kbstream.ui.settings.settingsPaneLabel
import com.kennyb1201.kbstream.ui.settings.LocalFlashingSetting
import com.kennyb1201.kbstream.ui.settings.LocalSettingsKidsGate
import com.kennyb1201.kbstream.ui.settings.SettingsKidsGateHost
import com.kennyb1201.kbstream.ui.settings.rememberSettingsKidsGate
import com.kennyb1201.kbstream.ui.settings.RatedFilter
import com.kennyb1201.kbstream.ui.settings.SETTINGS_SEARCH_FLASH_MS
import com.kennyb1201.kbstream.ui.settings.SETTINGS_SEARCH_MAX_RESULTS
import com.kennyb1201.kbstream.ui.settings.SETTINGS_SEARCH_SCROLL_BUDGET_NS
import com.kennyb1201.kbstream.ui.settings.TorBoxAccountStatusLine
import com.kennyb1201.kbstream.ui.settings.TorBoxAddMagnetDialog
import com.kennyb1201.kbstream.ui.settings.TorBoxAddWebDownloadDialog
import com.kennyb1201.kbstream.ui.settings.TorBoxCloudListDialog
import com.kennyb1201.kbstream.ui.settings.SettingSearchEntry
import com.kennyb1201.kbstream.ui.settings.SettingsSearchIndex
import com.kennyb1201.kbstream.ui.settings.ratedGlyphRes
import com.kennyb1201.kbstream.ui.settings.ratedList
import com.kennyb1201.kbstream.ui.settings.ratedMetaLine
import com.kennyb1201.kbstream.ui.settings.rememberProfileRowKey
import com.kennyb1201.kbstream.ui.settings.rememberTvdbAppKeyVerdict
import com.kennyb1201.kbstream.ui.settings.syncRelativeTime
import com.kennyb1201.kbstream.data.tvdb.TvdbApiClient
import com.kennyb1201.kbstream.data.tvdb.TvdbAppKeyState
import com.kennyb1201.kbstream.data.tvdb.TvdbConfig
import com.kennyb1201.kbstream.data.tvdb.TvdbProbeResult
import com.kennyb1201.kbstream.data.tvdb.TvdbVerifyStatus
import com.kennyb1201.kbstream.data.tvdb.tvdbAppKeyLine
import com.kennyb1201.kbstream.data.tvdb.tvdbUnreachableLine
import com.kennyb1201.kbstream.ui.theme.CUSTOM_ACCENT_INDEX
import com.kennyb1201.kbstream.ui.theme.DEFAULT_ACCENT_INDEX
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentFocus
import com.kennyb1201.kbstream.ui.theme.KBAccentPalette
import com.kennyb1201.kbstream.ui.theme.KBIconSize
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KB_ACCENT_TEXT_MIN_CONTRAST
import com.kennyb1201.kbstream.ui.theme.customAccentColorOrNull
import com.kennyb1201.kbstream.ui.theme.customAccentHexText
import com.kennyb1201.kbstream.ui.theme.minContrastAgainstSurfaces
import com.kennyb1201.kbstream.ui.theme.readableAccentShade
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBPlateSurface
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import com.kennyb1201.kbstream.ui.theme.argbFromHsv
import com.kennyb1201.kbstream.ui.theme.hsvFromArgb
import com.kennyb1201.kbstream.ui.theme.kbCustomAccentState
import com.kennyb1201.kbstream.ui.theme.kbDynamicColorState
import com.kennyb1201.kbstream.ui.theme.refreshThemeMirrors
import com.kennyb1201.kbstream.work.TorBoxLibraryWorker
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Settings, for a finger.
 *
 * The TV page is a nav rail plus one pane at a time. A phone keeps both halves
 * of that shape - the same `SettingsPane` / `SettingsGroup` IA (labels, order,
 * blurbs) and one pane at a time - but the rail becomes the page, and a pane is
 * pushed over it with BACK (the system gesture, or the on-screen BACK).
 *
 * Every control writes the same `AppPreferences` key the TV control writes, and
 * the synced ones are re-seeded on `PrefsPayloadApplier.revision` exactly as on
 * TV, so a toggle flipped on another box moves here too. The API-key fields are
 * hidden on a kids profile, as they are there.
 *
 * The Sync pane is ported too (see `SyncPaneMobile`): the same `SupabaseSync`
 * flows, the same relative timestamps, force-resync, two-tap eye-badge clear and
 * COPY DIAGNOSTICS. Its rail dot has no phone rail to sit on; the health rows
 * themselves are the surface here.
 *
 * The player-facing gaps are ported too: the dialogue and volume boosts and the
 * external-player engine (detected players, the hand-picked-app fallback, Ask
 * every time and Treat coming back as the end), all on the same prefs the TV
 * Playback pane writes. The External engine is hidden on a kids profile, the
 * same C8 rule the TV applies.
 *
 * The MPV video-output row and the stream-badge pack URL are ported too, on the
 * same `AppPreferences` / `StreamBadgeEngine` calls the TV rows make.
 *
 * Frame-rate diagnostics are deliberately NOT ported: they report what an HDMI
 * panel answered and which display mode it switched to, which a phone has no
 * equivalent of - the same reason Match Content Frame Rate is TV-only.
 *
 * The accent mixer is ported as the same palette grid plus three touch sliders
 * over the theme's own HSV maths (`hsvFromArgb` / `argbFromHsv`), so a colour
 * mixed on a phone is the same ARGB the TV bars would produce. With it, no
 * Settings control is deferred any more - only the TV-only surfaces remain
 * different (frame rate, tunnelled playback).
 *
 * The numeric choices are ported as chip rows instead of steppers
 * (`EndPanelPointMobile`, `HeroTrailerDelayMobile`): the next-episode and
 * Because-You-Watched points, the still-there episode count and the hero
 * trailer delay all write the same stored values through the same
 * `AppPreferences` option lists and formatters the TV rows use, so both
 * form factors agree on what each chip means.
 */

@Composable
fun SettingsScreenMobile(
    onBack: () -> Unit,
    onOpenAddons: () -> Unit = {},
    onOpenSimkl: () -> Unit = {},
    onOpenTrakt: () -> Unit = {},
    onOpenBingeCat: () -> Unit = {},
    /** Opens BingeCat's own public-lists browser (its connect page's button). */
    onOpenBingeCatPublicLists: () -> Unit = {},
    /** Opens the public-lists browser for one vendor (`trakt` / `mdblist`). */
    onOpenPublicLists: (String) -> Unit = {},
    onOpenProfiles: () -> Unit = {},
    /** H3: opens Guide's playlist/EPG/Free TV setup panel. */
    onOpenGuideSetup: () -> Unit = {},
    onOpenCatalogManager: () -> Unit = {},
    onOpenCatalogBuilder: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    /** Batch H: opens chronological History. */
    onOpenHistory: () -> Unit = {},
    /**
     * Opens the phone remote (spec 2026-11-13). A row here, in Settings - not on
     * Home and not on the bottom bar: it is a tool you reach for, not a
     * destination you live in.
     */
    onOpenRemote: () -> Unit = {},
    /** Opens the Year in review for one year (null = this year). */
    onOpenYearReview: (Int?) -> Unit = {},
    /**
     * Plays a file found in the viewer's TorBox cloud, or opens the title it
     * belongs to. `file` is the tapped row's identity, attempted first.
     */
    onOpenTorBoxFile: (
        type: String,
        id: String,
        title: String,
        season: Int?,
        episode: Int?,
        file: CloudMatch
    ) -> Unit =
        { _, _, _, _, _, _ -> }
) {
    val context = LocalContext.current
    // Reopen on the pane last read, exactly as the TV rail does (device-local,
    // deliberately not synced): twelve panes is a scroll to walk every time, and
    // the one being tuned is rarely the first. The name goes through the same
    // SettingsPane.fromStored fallback the TV page uses, so a name written by a
    // build that has since dropped a pane cannot take out the screen a viewer
    // opens to fix things. The pane LIST is still one Back away, and its rows
    // are how Downloads - which is not a SettingsPane - stays reachable.
    //
    // The stored name is left alone when Back returns to the list: it says which
    // pane was last open, not which page the screen should have started on.
    // Saveable, not plain remember (spec 2026-11-22, adaptive layouts F8):
    // MainActivity deliberately does not declare `density|uiMode` in its
    // configChanges - that is the TV window policy and is shared with the TV
    // app - so a foldable that changes density on unfold RECREATES this activity.
    // A plain remember is dropped there, and an unfold dumped the viewer back on
    // the pane list mid-edit. The stored pane is still the initial value for a
    // cold entry; this only outlives a recreation.
    var pane by rememberSaveable {
        mutableStateOf<SettingsPane?>(
            AppPreferences.getLastSettingsPane(context)
                ?.let { SettingsPane.fromStored(it) }
        )
    }
    // The Downloads page. A screen pushed over the panes the way a pane is
    // pushed over the list - and deliberately NOT a SettingsPane member: that
    // enum is the television's own pane inventory (the rail draws every entry),
    // so adding one would put a Downloads row on a TV's settings page, which
    // this feature must never do (spec §8).
    // Same reload path, same reason (F8): a recreation mid-download must land
    // back on the Downloads page, not on the pane list.
    var downloadsOpen by rememberSaveable { mutableStateOf(false) }

    // ── Settings search, the jump (settings reorg §15.2.2) ─────────────────
    // The list hands over which row to reveal and which pane it lives in; the
    // pane has to be the OPEN one before the anchor is attached at all, so the
    // request loop below keys on both.
    var searchJump by remember { mutableStateOf<SettingSearchEntry?>(null) }
    var flashingEntry by remember { mutableStateOf<SettingSearchEntry?>(null) }
    LaunchedEffect(searchJump, pane) {
        val target = searchJump ?: return@LaunchedEffect
        if (pane != target.pane) return@LaunchedEffect
        // Time-budgeted, not frame-counted, for the TV page's reason: the
        // freshly opened pane has not composed yet, and a bring-into-view on a
        // requester whose node is not attached is a no-op.
        val startedAt = withFrameNanos { it }
        while (withFrameNanos { it } - startedAt < SETTINGS_SEARCH_SCROLL_BUDGET_NS) {
            runCatching { target.anchor.bringIntoView() }
        }
        // C2: focus lands on the target row itself; the flash is decoration.
        runCatching { target.focusRequester.requestFocus() }
        flashingEntry = target
        delay(SETTINGS_SEARCH_FLASH_MS)
        flashingEntry = null
        searchJump = null
    }

    // F6 of the adaptive-layout spec: above Expanded the list stays on screen and
    // the pane opens beside it, because there is width for both. Compact and
    // Medium keep the push model exactly as it was.
    val widthClass = rememberMobileWindowWidthClass()
    val twoPane = MobileAdaptiveRules.settingsTwoPaneApplies(widthClass)
    val settingsKidsGate = rememberSettingsKidsGate()

    BackHandler {
        when {
            // Both panes visible: there is no page to pop, so Back leaves
            // Settings (the spec's own rule for the expanded layout). Downloads
            // is the one page still pushed over the right pane, so it closes
            // first - the pane list is not a page.
            twoPane -> if (downloadsOpen) downloadsOpen = false else onBack()
            downloadsOpen -> downloadsOpen = false
            pane != null -> pane = null
            else -> onBack()
        }
    }

    MobileTheme {
        CompositionLocalProvider(LocalSettingsKidsGate provides settingsKidsGate) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            val open = pane
            if (twoPane) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .width(MobileAdaptiveRules.SETTINGS_LIST_WIDTH_DP.dp)
                            .fillMaxHeight()
                    ) {
                        SettingsHomeMobile(
                            onOpen = { opened ->
                                pane = opened
                                AppPreferences.setLastSettingsPane(
                                    context,
                                    opened.name
                                )
                            },
                            onOpenDownloads = { downloadsOpen = true },
                            onOpenRemote = onOpenRemote,
                            onSearchJump = { entry ->
                                settingsKidsGate.gate(entry.key) {
                                    searchJump = entry
                                    pane = entry.pane
                                    AppPreferences.setLastSettingsPane(context, entry.pane.name)
                                }
                            }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        if (downloadsOpen) {
                            DownloadsScreenMobile(onBack = { downloadsOpen = false })
                        } else if (open != null) {
                            SettingsPaneContentMobile(
                                open = open,
                                flashingEntry = flashingEntry,
                                onBack = { pane = null },
                                onOpenAddons = onOpenAddons,
                                onOpenSimkl = onOpenSimkl,
                                onOpenTrakt = onOpenTrakt,
                                onOpenBingeCat = onOpenBingeCat,
                                onOpenBingeCatPublicLists = onOpenBingeCatPublicLists,
                                onOpenPublicLists = onOpenPublicLists,
                                onOpenProfiles = onOpenProfiles,
                                onOpenGuideSetup = onOpenGuideSetup,
                                onOpenTorBoxFile = onOpenTorBoxFile,
                                onOpenCatalogManager = onOpenCatalogManager,
                                onOpenCatalogBuilder = onOpenCatalogBuilder,
                                onOpenStats = onOpenStats,
                                onOpenHistory = onOpenHistory,
                                onOpenYearReview = onOpenYearReview
                            )
                        }
                    }
                }
            } else if (downloadsOpen) {
                // Its own screen, with its own head and its own Back: one page
                // pushed at a time, which is this screen's whole navigation
                // model on a phone.
                DownloadsScreenMobile(onBack = { downloadsOpen = false })
            } else if (open == null) {
                SettingsHomeMobile(
                    onOpen = { opened ->
                        pane = opened
                        // Recorded here rather than inside the pane: this is the
                        // one place a pane is opened, and the value survives the
                        // Back to the list (see the note beside `pane`).
                        AppPreferences.setLastSettingsPane(context, opened.name)
                    },
                    onOpenDownloads = { downloadsOpen = true },
                    onOpenRemote = onOpenRemote,
                    onSearchJump = { entry ->
                        settingsKidsGate.gate(entry.key) {
                            searchJump = entry
                            pane = entry.pane
                            AppPreferences.setLastSettingsPane(context, entry.pane.name)
                        }
                    }
                )
            } else {
                SettingsPaneContentMobile(
                    open = open,
                    flashingEntry = flashingEntry,
                    onBack = { pane = null },
                    onOpenAddons = onOpenAddons,
                    onOpenSimkl = onOpenSimkl,
                    onOpenTrakt = onOpenTrakt,
                    onOpenBingeCat = onOpenBingeCat,
                    onOpenBingeCatPublicLists = onOpenBingeCatPublicLists,
                    onOpenPublicLists = onOpenPublicLists,
                    onOpenProfiles = onOpenProfiles,
                    onOpenGuideSetup = onOpenGuideSetup,
                    onOpenTorBoxFile = onOpenTorBoxFile,
                    onOpenCatalogManager = onOpenCatalogManager,
                    onOpenCatalogBuilder = onOpenCatalogBuilder,
                    onOpenStats = onOpenStats,
                    onOpenHistory = onOpenHistory,
                    onOpenYearReview = onOpenYearReview
                )
            }
        }
        SettingsKidsGateHost(settingsKidsGate)
        }
    }
}

/**
 * One pane's content, rendered the same way whether it was pushed over the list
 * or opened beside it (spec 2026-11-22, adaptive layouts F6).
 *
 * Extracted rather than duplicated: the two-pane layout would otherwise carry a
 * second copy of the twelve-callback `when`, and the first pane added to one of
 * them would be missing from the other.
 */
@Composable
private fun SettingsPaneContentMobile(
    open: SettingsPane,
    flashingEntry: SettingSearchEntry?,
    onBack: () -> Unit,
    onOpenAddons: () -> Unit,
    onOpenSimkl: () -> Unit,
    onOpenTrakt: () -> Unit,
    onOpenBingeCat: () -> Unit,
    onOpenBingeCatPublicLists: () -> Unit,
    onOpenPublicLists: (String) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenGuideSetup: () -> Unit,
    onOpenTorBoxFile: (
        type: String,
        id: String,
        title: String,
        season: Int?,
        episode: Int?,
        file: CloudMatch
    ) -> Unit,
    onOpenCatalogManager: () -> Unit,
    onOpenCatalogBuilder: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenYearReview: (Int?) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        PaneHeaderMobile(pane = open, onBack = onBack)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            // F5: each pane keeps its own scroll position while the two-pane
            // layout switches between panes. The map outlives the branch, so a
            // pane reopened here returns to where it was left.
            val paneScrollStates = remember { mutableMapOf<SettingsPane, ScrollState>() }
            val paneScroll = paneScrollStates.getOrPut(open) { ScrollState(0) }
            // The flash is a screen-level event, exactly as on TV: the row
            // compares this by IDENTITY against its own entry.
            CompositionLocalProvider(
                LocalFlashingSetting provides flashingEntry,
                LocalPaneScrollState provides paneScroll
            ) {
                when (open) {
                    SettingsPane.INTEGRATIONS -> IntegrationsPaneMobile(
                        onOpenAddons = onOpenAddons,
                        onOpenSimkl = onOpenSimkl,
                        onOpenTrakt = onOpenTrakt,
                        onOpenBingeCat = onOpenBingeCat,
                        onOpenBingeCatPublicLists = onOpenBingeCatPublicLists,
                        onOpenPublicLists = onOpenPublicLists,
                        onOpenProfiles = onOpenProfiles,
                        onOpenGuideSetup = onOpenGuideSetup,
                        onOpenTorBoxFile = onOpenTorBoxFile
                    )

                    SettingsPane.COLLECTIONS -> CollectionsPaneMobile(
                        onOpenCatalogManager = onOpenCatalogManager,
                        onOpenCatalogBuilder = onOpenCatalogBuilder
                    )

                    SettingsPane.HIDDEN -> HiddenTitlesPaneMobile()

                    SettingsPane.RATED -> RatedTitlesPaneMobile()

                    SettingsPane.PLAYBACK -> PlaybackPaneMobile()

                    SettingsPane.VIDEO -> VideoPaneMobile()

                    SettingsPane.LANGUAGE -> LanguagePaneMobile()

                    SettingsPane.SUBTITLES -> SubtitlesPaneMobile()

                    SettingsPane.INTERFACE -> InterfacePaneMobile()

                    SettingsPane.DATA -> DataPaneMobile(
                        onOpenStats = onOpenStats,
                        onOpenHistory = onOpenHistory,
                        onOpenYearReview = onOpenYearReview
                    )

                    SettingsPane.ABOUT -> AboutPaneMobile()

                    SettingsPane.SYNC -> SyncPaneMobile()
                }
            }
        }
    }
}

/**
 * The rail's replacement: grouped rows, one per pane, in the TV's own order -
 * with Downloads above them, as a section of its own.
 *
 * Downloads is not one of [SettingsPane]'s entries because that enum is the
 * television's own pane inventory (see the note beside `downloadsOpen`), so the
 * phone lists it here instead of adding a row to the TV page. Its page holds the
 * queue and the two switches that govern it, which are the whole of what
 * "Downloads settings" is.
 */
@Composable
private fun SettingsHomeMobile(
    onOpen: (SettingsPane) -> Unit,
    onOpenDownloads: () -> Unit,
    /** Opens the phone remote: the row is on this root list, not in a pane. */
    onOpenRemote: () -> Unit,
    /**
     * A row result was tapped: switch to its pane and jump to the row. The
     * parent owns the jump because the panes compose there (settings reorg
     * §15.2.2).
     */
    onSearchJump: (SettingSearchEntry) -> Unit
) {
    val context = LocalContext.current
    val panes = remember { SettingsPane.entries }
    // Settings search, ported (settings reorg §15, Q5): the same shared index the
    // TV page searches, filtered to the rows THIS screen draws.
    var query by remember { mutableStateOf("") }
    // C5: Back clears the query before leaving Settings.
    BackHandler(enabled = query.isNotBlank()) { query = "" }
    val profile = ProfileManager.activeProfile
        .collectAsStateWithLifecycle().value
    val kidsAddonLock = profile
        ?.let { p -> p.kidsMaxAge != null && p.kidsHideAddons }
        ?: false
    // Batch A4: no TorBox cloud door is findable by search on a kids profile.
    val kidsTorboxHidden = profile
        ?.let { p -> p.kidsMaxAge != null && !p.guest }
        ?: false
    val syncKeysAvailable = profile?.kidsMaxAge == null &&
        SupabaseSync.authState.collectAsStateWithLifecycle().value is
        SupabaseSync.AuthState.SignedIn
    val results = remember(query, kidsAddonLock, kidsTorboxHidden, syncKeysAvailable) {
        SettingsSearchIndex.search(
            query,
            kidsAddonLock = kidsAddonLock,
            kidsTorboxHidden = kidsTorboxHidden,
            mobile = true,
            syncKeysAvailable = syncKeysAvailable
        ).take(SETTINGS_SEARCH_MAX_RESULTS)
    }

    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(
        state = settingsListState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = MobileNavClearanceDp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxSize()
            .mobileScrollbar(settingsListState)
    ) {
        item(key = "header") {
            Column(modifier = Modifier.padding(bottom = 6.dp)) {
                Text(
                    text = stringResource(R.string.settings_settings),
                                    color = KBAccentText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.settings_each_group_opens_its_own_page),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        // The phone's own section, above the television's panes. The blurb is
        // the count and the storage figure the Downloads page's own header
        // states, from the same source, so the two can never disagree.
        item(key = "search") {
            Column {
                KBTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.settings_search_settings),
                    modifier = Modifier.fillMaxWidth()
                )
                if (query.isNotBlank()) {
                    KBButton(
                        label = stringResource(R.string.setup_clear),
                        modifier = Modifier.padding(top = 4.dp),
                        onClick = { query = "" }
                    )
                }
            }
        }

        if (query.isBlank()) {
            item(key = "downloads_section") {
                MobileEyebrow(stringResource(R.string.settings_section_downloads))
            }
            item(key = "downloads_row") {
                SettingsHomeRowMobile(
                    label = stringResource(R.string.downloads_channel_name),
                    blurb = downloadsSummary(context),
                    onClick = onOpenDownloads
                )
            }
            // The phone's own section beside Downloads (spec 2026-11-13, F2):
            // the Remote row lives on the Settings root - not on Home, not on
            // the bottom bar - because it is a tool you reach for, not a
            // destination you live in.
            item(key = "remote_section") {
                MobileEyebrow(stringResource(R.string.settings_section_phone_remote))
            }
            item(key = "remote_row") {
                SettingsHomeRowMobile(
                    label = stringResource(R.string.settings_remote),
                    blurb = stringResource(R.string.settings_remote_blurb),
                    onClick = onOpenRemote
                )
            }

            SettingsGroup.entries.forEach { group ->
                val groupPanes = panes.filter { it.group == group }
                if (groupPanes.isNotEmpty()) {
                    item(key = "group_${group.name}") {
                        Column {
                            Text(
                                // Title case, matching the TV screen's quiet headings.
                                text = settingsGroupLabel(group),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KBShapeDialog)
                                    .background(KBPillSurface)
                                    .border(1.dp, KBHairline, KBShapeDialog)
                            ) {
                                groupPanes.forEachIndexed { index, pane ->
                                    if (index > 0) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(1.dp)
                                                .background(KBHairline)
                                        )
                                    }
                                    SettingsGroupRowMobile(
                                        label = settingsPaneLabel(pane),
                                        blurb = settingsPaneBlurb(pane),
                                        onClick = { onOpen(pane) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item(key = "results_header") {
                MobileEyebrow(stringResource(R.string.settings_section_results))
            }
            if (results.isEmpty()) {
                item(key = "results_empty") {
                    SettingsCaptionMobile(
                        stringResource(R.string.settings_no_setting_matches_query, query)
                    )
                }
            }
            items(items = results, key = { "result_${it.key}" }) { entry ->
                SettingsHomeRowMobile(
                    label = entry.label,
                    // Where the row lives, so a result is also an answer to
                    // "which page was I thinking of".
                    blurb = settingsPaneLabel(entry.pane),
                    onClick = {
                        query = ""
                        onSearchJump(entry)
                    }
                )
            }
        }
    }
}

/** One row of the settings list: a pane's name and its blurb, or Downloads'. */
@Composable
private fun SettingsGroupRowMobile(
    label: String,
    blurb: String,
    onClick: () -> Unit
) {
    val kidsGate = LocalSettingsKidsGate.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { kidsGate?.gate(null) { onClick() } ?: onClick() }
            .semantics { role = Role.Button }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = KBTextHi,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = blurb,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun SettingsHomeRowMobile(
    label: String,
    blurb: String,
    onClick: () -> Unit
) {
    val kidsGate = LocalSettingsKidsGate.current
    KBCard(
        onClick = { kidsGate?.gate(null) { onClick() } ?: onClick() },
        shape = KBShapeRow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = label,
                color = KBTextHi,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = blurb,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun PaneHeaderMobile(pane: SettingsPane, onBack: () -> Unit) {
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            MobileBackButton(onBack = onBack)
            Spacer(modifier = Modifier.padding(start = 12.dp))
            Text(
                text = settingsPaneLabel(pane),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
        }
        Text(
            text = settingsPaneBlurb(pane),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

/**
 * F5: the pane's own scroll state when the host keeps one per pane; a pane
 * composed alone (preview, test, Downloads) falls back to its local state.
 */
private val LocalPaneScrollState = compositionLocalOf<ScrollState?> { null }

@Composable
private fun PaneScroll(content: @Composable () -> Unit) {
    val inherited = LocalPaneScrollState.current
    val local = rememberScrollState()
    val scroll = inherited ?: local
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        content()
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/**
 * A pane's section heading. Internal because the Downloads screen - the phone's
 * own section, not a pane - draws its switch group with the same eyebrow, so
 * "Download Settings" sits on the same beat as every heading in Settings.
 */
@Composable
internal fun SettingsSectionMobile(
    title: String,
    first: Boolean = false,
    modifier: Modifier = Modifier
) {
    // The shared eyebrow: the builder and the panes were drawing this label
    // with their own top/bottom insets, which is why one group sat 18dp down
    // and another 20dp.
    Box(modifier = modifier) {
        MobileEyebrow(title, first = first)
    }
}

/**
 * The index entry a row answers to: by explicit key when the labels differ,
 * else by its own label (settings reorg §15.2.4/§15.2.5). Null - not a crash -
 * when the row is deliberately unsearchable (a caption, a one-off card).
 */
private fun searchEntryFor(label: String, searchKey: String?): SettingSearchEntry? =
    (searchKey?.let { SettingsSearchIndex.entryFor(it) })
        ?: SettingsSearchIndex.entryForLabel(label)

/**
 * One attribution line on the phone: the licensor's mark, then the credit that
 * belongs with it.
 *
 * The same fixed-box rule as the TV's AttributionRow - both dimensions always
 * given, so a 7.7:1 wordmark and a square mark each keep their own proportions
 * - because these are the same two drawables and the terms do not change with
 * the form factor.
 */
@Composable
private fun AttributionRowMobile(
    mark: Int,
    markWidth: androidx.compose.ui.unit.Dp,
    markHeight: androidx.compose.ui.unit.Dp,
    text: String
) {
    Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Image(
            painter = painterResource(mark),
            contentDescription = null,
            modifier = Modifier.size(width = markWidth, height = markHeight)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            color = KBTextHi,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SettingsCaptionMobile(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier.padding(vertical = 4.dp)
    )
}

/**
 * A switch row. Internal so the Downloads screen can carry the two switches that
 * govern it (spec §4.5) without a second copy of this row's layout and colours.
 */
@Composable
internal fun SettingsToggleMobile(
    label: String,
    description: String,
    checked: Boolean,
    // False for a switch this device's own hardware or the selected mode has
    // already decided (the TV page's `ToggleRow` has the same argument): the
    // row still shows the state, it just cannot be moved to one that could not
    // be honoured.
    enabled: Boolean = true,
    /**
     * The index key for a row whose label on this screen differs from the one
     * the index names (settings reorg §15.2.5). Omitted, the row is found by
     * its own [label] - which is the normal case, because the index is keyed
     * once and the TV row's spelling is what it records.
     */
    searchKey: String? = null,
    onChange: (Boolean) -> Unit
) {
    val searchEntry = searchEntryFor(label, searchKey)
    val kidsGate = LocalSettingsKidsGate.current
    val flash = LocalFlashingSetting.current
    val isFlashing = searchEntry != null && flash === searchEntry
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (searchEntry != null) {
                    Modifier.bringIntoViewRequester(searchEntry.anchor)
                        .focusRequester(searchEntry.focusRequester)
                } else {
                    Modifier
                }
            )
            .background(
                if (isFlashing) KBAccent.copy(alpha = 0.16f) else Color.Transparent,
                KBShapeRow
            )
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { next ->
                    if (kidsGate != null) {
                        kidsGate.gate(searchEntry?.key) { onChange(next) }
                    } else {
                        onChange(next)
                    }
                }
            )
            .padding(vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = label,
                color = if (enabled) KBTextHi else KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = description,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .alpha(if (enabled) 1f else 0.6f)
            )
        }
        com.kennyb1201.kbstream.ui.components.KBSwitch(
            checked = checked,
            enabled = enabled
        )
    }
}

@Composable
private fun SettingsNavRowMobile(
    label: String,
    description: String,
    onClick: () -> Unit,
    /**
     * Paints the label as a warning. Defaulted, so every existing call site is
     * unchanged; the Rated Titles footer arms its clear-all with it (the same
     * `danger` flag KBButton carries for the Clear Eye Badges confirm).
     */
    danger: Boolean = false,
    /** See [SettingsToggleMobile]'s `searchKey` (settings reorg §15.2.5). */
    searchKey: String? = null,
    /**
     * The inner padding, so a row that sits inside a block of toggles can take
     * THOSE rows' rhythm (spec 2026-12-14, F2).
     *
     * The defaults are this row's shipped 14/12, so no other call site moves.
     * The Autoplay add-ons row is the one that needs them: on the phone it is
     * the only row between two switches, and its taller plate read as a gap.
     */
    verticalPadding: androidx.compose.ui.unit.Dp = 12.dp,
    horizontalPadding: androidx.compose.ui.unit.Dp = 14.dp
) {
    val searchEntry = searchEntryFor(label, searchKey)
    val flash = LocalFlashingSetting.current
    val isFlashing = searchEntry != null && flash === searchEntry
    val kidsGate = LocalSettingsKidsGate.current
    KBCard(
        onClick = { kidsGate?.gate(searchEntry?.key) { onClick() } ?: onClick() },
        shape = KBShapeRow,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (searchEntry != null) {
                    Modifier.bringIntoViewRequester(searchEntry.anchor)
                        .focusRequester(searchEntry.focusRequester)
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .background(
                    if (isFlashing) KBAccent.copy(alpha = 0.16f) else Color.Transparent,
                    KBShapeRow
                )
                .padding(horizontal = horizontalPadding, vertical = verticalPadding)
        ) {
            Text(
                text = label,
                color = if (danger) KBDanger else KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/**
 * One labelled row of option chips.
 *
 * There were three of these - one for an Int choice, one for a String choice
 * (MPV's vo modes) and one for the subtitle language, which hard-coded
 * `PlayerTrackBridge.LANGUAGE_OPTIONS` inside the helper. They drew the same
 * label, the same FlowRow and the same pills, so the only thing the third copy
 * saved its callers was passing the option list. The generic one now takes any
 * [options] pair list; the language rows pass their list themselves.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SettingsChoiceMobile(
    label: String,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
    description: String? = null,
    /** See [SettingsToggleMobile]'s `searchKey` (settings reorg §15.2.5). */
    searchKey: String? = null
) {
    val searchEntry = searchEntryFor(label, searchKey)
    val flash = LocalFlashingSetting.current
    val isFlashing = searchEntry != null && flash === searchEntry
    val kidsGate = LocalSettingsKidsGate.current
    Text(
        text = label,
        color = KBTextHi,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .then(
                if (searchEntry != null) {
                    Modifier.bringIntoViewRequester(searchEntry.anchor)
                } else {
                    Modifier
                }
            )
            .background(
                if (isFlashing) KBAccent.copy(alpha = 0.16f) else Color.Transparent,
                KBShapeCard
            )
            .padding(top = 4.dp, bottom = 4.dp)
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MobileSpacing.chip),
        verticalArrangement = Arrangement.spacedBy(MobileSpacing.chip)
    ) {
        options.forEach { (optionLabel, value) ->
            SettingsPillMobile(
                label = optionLabel,
                selected = selected == value,
                onClick = {
                    // Batch C2: Audio Output / Downmix / Volume / Buffer /
                    // Aspect / MPV-VO / DV are global writes behind the B1 PIN.
                    if (kidsGate != null) {
                        kidsGate.gate(searchEntry?.key) { onSelect(value) }
                    } else {
                        onSelect(value)
                    }
                }
            )
        }
    }
    description?.let {
        Text(
            text = it,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/**
 * The Dolby Vision mode copy, shared with the TV page's wording.
 *
 * These chips used to read "P7 → 8.1" for the AUTO mode, which named a
 * conversion the mode only performs on some displays - the TV page calls the
 * same value "Auto" because that is what it is: the mode chooses by display.
 * The pairs below are the TV page's own, with only the audience noun adapted
 * ("TVs" reads "displays" on a phone), so the two screens cannot drift apart
 * again without a test failing.
 */
internal fun dvCompatChipLabel(mode: Int, context: android.content.Context? = null): String =
    when (mode) {
        AppPreferences.DV_COMPAT_AUTO ->
            context?.getString(R.string.settings_dv_mode_auto) ?: "Auto"
        AppPreferences.DV_COMPAT_OFF ->
            context?.getString(R.string.settings_dv_mode_none) ?: "None"
        AppPreferences.DV_COMPAT_ALL ->
            context?.getString(R.string.settings_dv_mode_strip_all) ?: "Strip All"
        else -> ""
    }

/** The explanation of the SELECTED mode, matching the TV page's resources. */
internal fun dvCompatDescription(mode: Int, context: android.content.Context? = null): String =
    when (mode) {
        AppPreferences.DV_COMPAT_AUTO ->
            context?.getString(R.string.settings_chooses_by_your_display_dolby_vision_passthrough)
                ?: ("Chooses by your display: ExoPlayer only. Dolby Vision passthrough on DV displays " +
                    "(P7 → 8.1 for compatibility); HDR10 with HDR10+ removed on non-DV " +
                    "displays. P5 follows its toggle below. MPV does not use these settings; " +
                    "it renders Dolby Vision and HDR10+ through libplacebo")
        AppPreferences.DV_COMPAT_OFF ->
            context?.getString(R.string.settings_play_files_exactly_as_provided_device_must)
                ?: ("ExoPlayer only: play files exactly as provided (device must handle DV). " +
                    "MPV renders Dolby Vision through libplacebo")
        AppPreferences.DV_COMPAT_ALL ->
            context?.getString(R.string.settings_dv_compat_all_description)
                ?: ("ExoPlayer only: strips every DV profile (P4/P5/P7/P8) → HDR10/HEVC for non-DV " +
                    "displays. P5 colors are corrected on the GPU automatically. " +
                    "MPV does not honor Strip All; it renders Dolby Vision through libplacebo")
        else -> ""
    }

@Composable
private fun SettingsPillMobile(label: String, selected: Boolean, onClick: () -> Unit) {
    MobileFilterChip(label = label, selected = selected, onClick = onClick)
}

@Composable
private fun IntegrationsPaneMobile(
    onOpenAddons: () -> Unit,
    onOpenSimkl: () -> Unit,
    onOpenTrakt: () -> Unit,
    onOpenBingeCat: () -> Unit,
    onOpenBingeCatPublicLists: () -> Unit,
    onOpenPublicLists: (String) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenGuideSetup: () -> Unit,
    onOpenTorBoxFile: (
        type: String,
        id: String,
        title: String,
        season: Int?,
        episode: Int?,
        file: CloudMatch
    ) -> Unit
) {
    val context = LocalContext.current
    val activeProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val kidsAddonLock =
        activeProfile?.kidsMaxAge != null && activeProfile?.kidsHideAddons == true
    val keysHidden = activeProfile?.kidsMaxAge != null
    // Resume Source is a behaviour pref, not a secret: it re-seeds on the sync
    // revision like every other synced row, and the kids-keys rule never
    // touches it.
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    // Device-local, so not keyed on the sync revision: whether a launch opens on
    // Who's Watching is about how this phone is shared, not the account (see
    // PrefsPayloadBuilder.EXCLUDED_PREF_KEYS). It IS keyed on the profile, like
    // every other device-local row here (see rememberProfileRowKey): the store it
    // mirrors is per profile, so a switch with this pane open must re-seed it.
    val profileRowKey = rememberProfileRowKey()
    var resumeAuthority by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getResumeAuthority(context))
    }
    var showProfilePickerOnLaunch by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getShowProfilePicker(context))
    }

    PaneScroll {
        SettingsSectionMobile(stringResource(R.string.settings_section_profiles_accounts), first = true)
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_profiles),
            description = stringResource(R.string.settings_create_rename_and_switch_viewing_profiles),
            onClick = onOpenProfiles
        )
        SettingsNavRowMobile(
            label = stringResource(R.string.guide_entry_settings_title),
            description = stringResource(R.string.guide_entry_settings_desc),
            onClick = onOpenGuideSetup
        )
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_replay_setup),
            description = stringResource(R.string.settings_replay_setup_hint),
            onClick = {
                com.kennyb1201.kbstream.ui.onboarding.OnboardingReplayTrigger.request()
            }
        )
        SettingsNavRowMobile(
            label = stringResource(R.string.profile_edit_kid_safe_live_tv_title),
            description = stringResource(R.string.profile_edit_kid_safe_live_tv_hint),
            onClick = onOpenProfiles
        )
        // The TV row's twin: on keeps "every session starts under a chosen
        // identity", off goes straight into the last used profile. A
        // PIN-protected profile still gets the picker either way.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_whos_watching_on_launch),
            description = (if (showProfilePickerOnLaunch) {
                stringResource(R.string.settings_open_whos_watching_every_time_the_app)
            } else {
                stringResource(R.string.settings_start_in_the_last_used_profile_instead)
            }) + " " + stringResource(R.string.settings_whos_watching_scope),
            checked = showProfilePickerOnLaunch,
            onChange = { enabled ->
                showProfilePickerOnLaunch = enabled
                AppPreferences.setShowProfilePicker(context, enabled)
            }
        )
        if (!kidsAddonLock) {
            SettingsNavRowMobile(
                label = stringResource(R.string.settings_add_ons),
                description = stringResource(R.string.settings_manage_add_ons_import_collections_and_arrange),
                onClick = onOpenAddons
            )
        }
        // The duplicate "Viewing stats" row that used to sit here is gone
        // (settings reorg §3.1, D4): the DATA pane's copy is its only home, so
        // one read-only screen has one door.

        // ── Trackers ─────────────────────────────────────────────
        // The three services that hold this account's viewing state, plus the
        // resume tie-break they feed - the TV pane's section, in the same order.
        SettingsSectionMobile(stringResource(R.string.settings_section_trackers))
        // Both rows name the account they are connected to (spec 2026-11-14,
        // F1/F3), from the session's own cached read - the TV pane's rows,
        // verbatim, so the two surfaces cannot describe the same account
        // differently.
        val simklConnected = remember(profileRowKey, syncedRevision) {
            com.kennyb1201.kbstream.data.simkl.SimklRepository
                .getInstance(context).hasToken()
        }
        val simklAccount = rememberSimklAccountName(simklConnected, profileRowKey)
        // The reconnect row (spec 2026-11-16, F4) - the TV pane's row, verbatim:
        // a legacy session keeps working until Simkl retires it, and this names
        // the state and leads to the device flow without a forced sign-out.
        // V2 link-state sync (F3) - the TV pane's row, verbatim: linked on
        // another device, no session here, so the row names the account.
        val simklLinkedElsewhere =
            remember(profileRowKey, syncedRevision, simklConnected) {
                if (simklConnected) {
                    null
                } else {
                    com.kennyb1201.kbstream.data.simkl.SimklRepository
                        .getInstance(context).linkOfferName()
                }
            }
        val simklLegacy = remember(profileRowKey, syncedRevision, simklConnected) {
            simklConnected && com.kennyb1201.kbstream.data.simkl.SimklRepository
                .getInstance(context).isLegacySession()
        }
        val simklNeedsReconnect = remember(profileRowKey, syncedRevision) {
            com.kennyb1201.kbstream.data.simkl.SimklRepository
                .getInstance(context).needsReconnect()
        }
        val simklReadOnly = remember(profileRowKey, syncedRevision) {
            val repo = com.kennyb1201.kbstream.data.simkl.SimklRepository
                .getInstance(context)
            repo.hasToken() && !repo.needsReconnect() && !repo.hasWriteScope()
        }
        SettingsNavRowMobile(
            label = when {
                !simklConnected -> stringResource(R.string.settings_simkl)
                simklNeedsReconnect -> needsReconnectLabel(stringResource(R.string.settings_simkl))
                simklReadOnly -> readOnlyLabel(stringResource(R.string.settings_simkl), simklAccount)
                simklLegacy -> stringResource(R.string.settings_simkl_connected_legacy)
                else -> connectedAsLabel(stringResource(R.string.settings_simkl), simklAccount)
            },
            description = when {
                simklLegacy ->
                    stringResource(R.string.settings_reconnect_to_keep_simkl_syncing_after_the)
                simklLinkedElsewhere != null ->
                    stringResource(
                        com.kennyb1201.kbstream.ui.simkl.SimklLinkOfferCopy.LINE,
                        simklLinkedElsewhere
                    )
                else -> stringResource(R.string.settings_connect_simkl_scrobbling)
            },
            onClick = onOpenSimkl
        )
        val traktConnected = remember(profileRowKey, syncedRevision) {
            com.kennyb1201.kbstream.data.trakt.TraktRepository
                .getInstance(context).hasToken()
        }
        val traktRefused = remember(profileRowKey, syncedRevision) {
            com.kennyb1201.kbstream.data.trakt.TraktRepository
                .getInstance(context).needsReconnect()
        }
        val traktAccount = rememberTraktAccountName(traktConnected, profileRowKey)
        SettingsNavRowMobile(
            label = when {
                traktRefused -> needsReconnectLabel(stringResource(R.string.settings_trakt))
                traktConnected -> connectedAsLabel(stringResource(R.string.settings_trakt), traktAccount)
                else -> stringResource(R.string.settings_trakt)
            },
            description = stringResource(R.string.settings_connect_your_trakt_account_to_sync_what),
            onClick = onOpenTrakt
        )
        // Resume Source closes the trackers' section (settings reorg §3.2): it is
        // the tie-break the two trackers above feed, so it belongs with them -
        // it used to sit AFTER the MDBList key card, which put it on the far side
        // of a different concern. A behaviour preference, not a secret, so it
        // re-seeds on the sync revision and the kids-keys rule never touches it.
        val mdblistConnected = remember(profileRowKey) {
            MdbListClient.isConfigured(context)
        }
        ResumeAuthorityMobile(
            selected = resumeAuthority,
            connected = buildSet {
                if (simklConnected) add(com.kennyb1201.kbstream.data.settings.ResumeAuthority.SIMKL)
                if (traktConnected && !traktRefused) add(com.kennyb1201.kbstream.data.settings.ResumeAuthority.TRAKT)
                if (mdblistConnected) add(com.kennyb1201.kbstream.data.settings.ResumeAuthority.MDBLIST)
            },
            onPick = { authority ->
                resumeAuthority = authority
                AppPreferences.setResumeAuthority(context, authority)
            }
        )
        // Read-only, like the TV row: reads BingeCat's lists for its own
        // section and writes nothing back (v1 has no history:write). Last in the
        // section, after the tie-break, matching the TV pane.
        // The row says WHICH half of the connection is missing: a session that
        // arrived from the account with no mapping beside it is connected but
        // serving nothing (spec F2), and the row must not read as finished.
        val bingecatNeedsProfile = remember(profileRowKey, syncedRevision) {
            val bingecat = com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
                .getInstance(context)
            bingecat.hasToken() && bingecat.mappedProfileId() == null
        }
        // The mapped BingeCat profile's name from the mapping's cached copy
        // (spec 2026-11-14, F4) - no request, and a re-map follows.
        val bingecatProfileName = rememberBingeCatProfileName(profileRowKey)
        SettingsNavRowMobile(
            label = when {
                bingecatNeedsProfile -> stringResource(R.string.settings_bingecat_profile_not_selected)
                bingecatProfileName != null ->
                    connectedAsLabel(stringResource(R.string.settings_bingecat), bingecatProfileName)
                else -> stringResource(R.string.settings_bingecat)
            },
            description = if (bingecatNeedsProfile) {
                stringResource(R.string.settings_connected_to_bingecat_but_this_kbstream_profile)
            } else {
                stringResource(R.string.settings_read_your_bingecat_watchlist_saved_list_and_2)
            },
            onClick = onOpenBingeCat
        )
        // ── The anime trackers (spec 2026-11-13) ─────────────────────
        // AniList and Kitsu used to exist on the TV only, and MyAnimeList had no
        // row anywhere. The same shared block the TV pane renders builds these
        // three, so the phone cannot drift from the TV again: same labels, same
        // states, same connects (the MAL dialog opens MAL in the browser here,
        // where the TV shows a QR), and the public-username read with them.
        AnimeTrackerRows(phone = true) { label, description, onClick ->
            SettingsNavRowMobile(
                label = label,
                description = description,
                onClick = onClick
            )
        }
        // ── Public lists ──────────────────────────────────────────
        // One section for the three browse surfaces, in Library source order -
        // the TV pane's section, same rows (spec F1). It used to be three
        // patterns: Trakt's row ended the Trackers section, MDBList's sat under
        // its key card in API Keys, and BingeCat's was a button in its connect
        // page.
        SettingsSectionMobile(stringResource(R.string.settings_section_public_lists))
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_trakt_public_lists),
            description = stringResource(R.string.settings_browse_popular_trakt_community_lists_and_save),
            onClick = { onOpenPublicLists("trakt") }
        )
        // Moved out of API Keys with its description verbatim; the key card
        // that enables it is the section below.
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_mdblist_public_lists),
            description = stringResource(R.string.settings_browse_mdblists_top_curated_and_official_lists),
            onClick = { onOpenPublicLists("mdblist") }
        )
        // BingeCat's browser is its own screen (not a vendor in the shared
        // one), and its save is an IMPORT into the mapped BingeCat profile.
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_bingecat_public_lists),
            description = stringResource(R.string.settings_browse_bingecats_community_lists_search_them_by),
            onClick = onOpenBingeCatPublicLists
        )
        // The anime vendors (spec 2026-11-13 F2), browsed by username on the
        // same surface: AniList and Kitsu need no account, MAL needs this
        // profile's connection (its gate says so on the surface).
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_anilist_public_lists),
            description = stringResource(R.string.settings_read_any_anilist_profiles_public_anime_lists),
            onClick = { onOpenPublicLists("anilist") }
        )
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_kitsu_public_lists),
            description = stringResource(R.string.settings_read_any_kitsu_profiles_public_anime_lists),
            onClick = { onOpenPublicLists("kitsu") }
        )
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_myanimelist_public_lists),
            description = stringResource(R.string.settings_copy_a_myanimelist_profiles_anime_list_into),
            onClick = { onOpenPublicLists("mal") }
        )

        // ── API Keys ─────────────────────────────────────────────
        // ONE contiguous block (settings reorg §3.3): the four key surfaces used
        // to be split by the MDBList card and by the TorBox machinery, so "where
        // do I paste a key" had three answers. The MDBList card leads, then
        // OMDb, OpenSubtitles and the TorBox field; what a TorBox key enables
        // has its own section below.
        SettingsSectionMobile(stringResource(R.string.settings_section_api_keys))
        // m11 as amended (2026-10-22): every key card is COMPOSED on a kids
        // profile so a key can be entered or replaced there. Nothing on them can
        // be read: the phone's field is masked on every profile - there is no
        // reveal chip here, unlike the TV pane's - and the value only ever draws
        // as dots. This caption is the block's ONE copy, over the first card,
        // and it says why a key arrives prefilled: a saved key still works, and
        // a new one can be pasted over it.
        if (keysHidden) {
            SettingsCaptionMobile(
                stringResource(R.string.settings_keys_are_masked_on_a_kids_profile)
            )
        }
        val mdbListBuiltIn = AppPreferences.isMdbListBuiltInActive(context) &&
            !AppPreferences.hasPastedMdbListApiKey(context)
        KeyCardMobile(
            title = stringResource(R.string.settings_mdblist_api_key),
            description = if (mdbListBuiltIn) {
                stringResource(R.string.settings_mdblist_builtin_desc)
            } else {
                stringResource(R.string.settings_mdblist_com_key_critic_ratings_watched_history)
            },
            placeholder = if (mdbListBuiltIn) {
                MdbListClient.BUILT_IN_MASK
            } else {
                stringResource(R.string.settings_paste_key_e_g_12345)
            },
            loadedValue = AppPreferences.getMdbListPastedApiKey(context),
            onSave = { key -> MdbListClient.saveApiKey(context, key) },
            verify = { MdbListClient.verifyKey(context) },
            savedDescription = stringResource(R.string.settings_key_saved_ratings_appear)
        )
        // The MDBList browse row left this block for the Public lists section
        // above; the key CARD stays with the other key surfaces.
        KeyCardMobile(
            title = stringResource(R.string.settings_omdb_api_key),
            description = stringResource(R.string.settings_add_the_awards_fact_to_detail_pages),
            placeholder = stringResource(R.string.settings_paste_key),
            loadedValue = AppPreferences.getOmdbApiKey(context),
            onSave = { key -> AppPreferences.setOmdbApiKey(context, key) },
            savedDescription = stringResource(R.string.settings_saved_the_awards_fact_appears_on_the)
        )
        // The fifth skip source's credential. Like every other key card it is
        // optional; blank just means the Anime Skip leg never runs.
        KeyCardMobile(
            title = stringResource(R.string.settings_anime_skip_client_id),
            description = stringResource(R.string.settings_add_anime_skip_com_timestamps_as_an),
            placeholder = stringResource(R.string.settings_paste_client_id),
            loadedValue = AppPreferences.getAnimeSkipClientId(context),
            onSave = { id -> AppPreferences.setAnimeSkipClientId(context, id) },
            savedDescription = stringResource(R.string.settings_saved_anime_episodes_can_now_use_anime)
        )
        // TheSportsDB's key is OPTIONAL in the opposite direction to the rest of
        // this block: the Hub ships the service's public free key, so blank is a
        // working Hub. A paid key buys the viewer their own rate limit.
        KeyCardMobile(
            title = stringResource(R.string.settings_thesportsdb_key),
            description = stringResource(R.string.settings_paste_your_own_thesportsdb_key_for_a),
            placeholder = stringResource(R.string.settings_paste_key),
            loadedValue = AppPreferences.getTheSportsDbKey(context),
            onSave = { key -> AppPreferences.setTheSportsDbKey(context, key) },
            savedDescription = stringResource(R.string.settings_saved_the_hub_now_reads_thesportsdb_with)
        )
        // The artwork key. Optional, and the app's own project key ships in the
        // build - this is the viewer's own fanart.tv key, which only shortens the
        // artwork delay (2 days instead of 7). Synced like the keys around it.
        KeyCardMobile(
            title = stringResource(R.string.settings_fanart_tv_personal_key),
            // What it buys, plainly, in the same words the TV row uses: the
            // personal key moves a title's art from the 7-day tier to the
            // 2-day one.
            description = stringResource(R.string.settings_use_your_own_fanart_tv_key_new),
            placeholder = stringResource(R.string.settings_paste_key),
            loadedValue = AppPreferences.getFanartClientKey(context),
            onSave = { key -> AppPreferences.setFanartClientKey(context, key) },
            savedDescription = stringResource(R.string.settings_saved_artwork_now_arrives_on_the_2)
        )
        KeyCardMobile(
            title = stringResource(R.string.settings_opensubtitles_api_key),
            description = stringResource(R.string.settings_enables_subtitle_search_in_the_player),
            placeholder = stringResource(R.string.settings_paste_key),
            loadedValue = AppPreferences.getOpensubtitlesApiKey(context),
            onSave = { key -> AppPreferences.setOpensubtitlesApiKey(context, key) },
            savedDescription = stringResource(R.string.settings_key_saved_subtitle_search),
            // B5: on a kids profile the OpenSubtitles key is view-only.
            readOnly = keysHidden
        )
        var torboxKeyPresent by remember(profileRowKey) {
            mutableStateOf(AppPreferences.getTorboxApiKey(context).isNotBlank())
        }
        KeyCardMobile(
            title = stringResource(R.string.settings_torbox_api_key),
            description = stringResource(R.string.settings_your_torbox_api_key_from_torbox_app),
            placeholder = stringResource(R.string.settings_paste_key),
            loadedValue = AppPreferences.getTorboxApiKey(context),
            onSave = { key ->
                val changed = key != AppPreferences.getTorboxApiKey(context)
                AppPreferences.setTorboxApiKey(context, key)
                torboxKeyPresent = key.isNotBlank()
                // A key entered AFTER the sync was switched on is the moment the
                // round first becomes possible: the toggle's own call skipped it
                // while the key was blank, and nothing else looks again until the
                // next launch - which read as "the switch does nothing".
                if (changed && key.isNotBlank() &&
                    AppPreferences.getTorboxLibrarySync(context)
                ) {
                    TorBoxLibraryWorker.syncScheduleForPrefs(context, runImmediate = true)
                }
            },
            // Both TorBox features fail soft, so a rejected key used to look
            // exactly like a working one here: no Cached chip, no library rows,
            // no message. The probe reads the account's own library route and
            // answers with what it holds (or why it said no).
            verify = { TorBoxClient.verifyKey(context) },
            savedHint = "Connected —".let {
                TorBoxCopy.text(R.string.torbox_settings_connected_hint, it)
            },
            savedDescription = stringResource(R.string.settings_key_saved_cached_sources),
            alreadyVerified = AppPreferences.isTorboxVerified(context),
            onVerifyFinished = { accepted ->
                if (accepted) {
                    AppPreferences.markTorboxVerified(context)
                } else {
                    AppPreferences.clearTorboxVerification(context)
                }
            },
            torboxAccountStatus = true
        )

        // TheTVDB key + subscriber PIN (follow-up 4, 2026-12-15): the TV pane
        // had both rows and the phone had neither, so the pair could only be set
        // on a TV. Same setters, same encrypted per-profile synced slots, same
        // status lines as the TV rows.
        TvdbKeyCardMobile(pin = false)
        TvdbKeyCardMobile(pin = true)

        // ── TorBox & Library ────────────────────────────────────────────
        // (settings reorg §3.4): this replaces the deleted "Subtitles & Debrid"
        // header, which named a concern contributing exactly one row - and that
        // row (Auto-fetch subtitles) now lives in the Subtitles pane. What is
        // left is one question, in the order the viewer needs it: the switch
        // that turns the round on, what the last round did plus the manual
        // resync, the rows no rule can attribute, then the one switch that lets
        // the app WRITE to the account.
        SettingsSectionMobile(stringResource(R.string.settings_section_torbox_library))
        // Turning the sync OFF is the only moment its own writes can honestly
        // be taken back: it adds titles to THIS profile's My List, and
        // untoggling used to leave every one of them behind with nothing saying
        // where they came from. The question is asked BEFORE the switch moves,
        // defaults to keeping them, and counts only rows the sync wrote.
        var torboxRemoveCount by remember { mutableStateOf(0) }
        var torboxDisableProceed by remember { mutableStateOf<(() -> Unit)?>(null) }
        SyncedToggleMobile(
            label = stringResource(R.string.settings_torbox_library_sync),
            description = stringResource(R.string.settings_add_your_torbox_library_to_my_list),
            get = AppPreferences::getTorboxLibrarySync,
            set = AppPreferences::setTorboxLibrarySync,
            // The TV pane has always armed the round from its switch; this one
            // only wrote the boolean, so turning it on produced no rows for up
            // to a schedule window (or until the next launch re-armed it).
            onChanged = { ctx, enabled ->
                TorBoxLibraryWorker.syncScheduleForPrefs(ctx, runImmediate = enabled)
            },
            beforeDisable = { proceed ->
                val synced = LocalLibraryStore.torboxSyncedCount(context)
                if (synced > 0) {
                    torboxRemoveCount = synced
                    torboxDisableProceed = proceed
                } else {
                    proceed()
                }
            }
        )
        if (torboxRemoveCount > 0) {
            Dialog(onDismissRequest = { torboxRemoveCount = 0 }) {
                KBDialogPanel(title = stringResource(R.string.settings_remove_the_synced_titles)) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.settings_torbox_sync_added,
                            torboxRemoveCount,
                            torboxRemoveCount
                        ),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        // KEEP is the default, so it is the wider, calmer row and
                        // the destructive one says exactly what it removes.
                        KBButton(
                            label = stringResource(R.string.settings_keep),
                            modifier = Modifier.weight(1f),
                            onClick = { torboxRemoveCount = 0 }
                        )
                        KBButton(
                            label = pluralStringResource(
                                R.plurals.settings_torbox_remove_count,
                                torboxRemoveCount,
                                torboxRemoveCount
                            ),
                            danger = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                LocalLibraryStore.removeTorboxSynced(context)
                                torboxRemoveCount = 0
                                torboxDisableProceed?.invoke()
                                torboxDisableProceed = null
                            }
                        )
                    }
                }
            }
        }
        // What the last round actually did, and the manual escape for marks this
        // device should never have written. The TV pane draws the same two from
        // the same record (see torboxSyncStatusLine), because "nothing appeared
        // in My List" used to be the same absence whether the round was off,
        // keyless, empty, all-handled or simply not matching.
        //
        // Live, not a snapshot: a round can file while this pane is open (the
        // Resync right below is the usual one), so the read is keyed on the
        // store's own "a round filed" signal and refreshed on resume instead of
        // only on a synced-prefs revision.
        val torboxRoundRevision by TorBoxSyncStatus.revision.collectAsStateWithLifecycle()
        var torboxResumeTick by remember(profileRowKey) { mutableIntStateOf(0) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { torboxResumeTick++ }
        val torboxLastRound = remember(
            profileRowKey,
            syncedRevision,
            torboxRoundRevision,
            torboxResumeTick
        ) {
            TorBoxCloudStore(context).lastRound()
        }
        // The rows no rule can attribute, resolved against My List as it stands
        // now (see TorBoxReview) - the phone's half of the review queue.
        val torboxReviewRows = remember(
            profileRowKey,
            syncedRevision,
            torboxRoundRevision,
            torboxResumeTick
        ) {
            TorBoxReview.rows(context)
        }
        // The record's own size: the review row is offered whenever the round
        // filed anything, and the dialog reconciles that count with the rows
        // that still resolve, so nothing is silently missing from the list.
        val torboxReviewFiled = remember(
            profileRowKey,
            syncedRevision,
            torboxRoundRevision,
            torboxResumeTick
        ) {
            TorBoxReview.filedCount(context)
        }
        // Batch A4: kids profiles never see a cloud browser/add/review door.
        val torboxKidsHidden = LocalSettingsKidsGate.current?.profile?.let {
            it.kidsMaxAge != null && !it.guest
        } == true
        var torboxReviewOpen by remember(profileRowKey) { mutableStateOf(false) }
        var torboxReviewRemoved by remember { mutableIntStateOf(0) }
        // The row's gate is the WORKER's gate (switch on AND a key present), so
        // a press can never fire a round the worker would refuse.
        val torboxResyncReady = remember(syncedRevision) {
            AppPreferences.getTorboxLibrarySync(context) &&
                AppPreferences.getTorboxApiKey(context).isNotBlank()
        }
        SettingsCaptionMobile(
            torboxSyncStatusLine(torboxLastRound, pendingReview = torboxReviewRows.size)
        )
        KBButton(
            label = stringResource(R.string.settings_resync_torbox_cloud_2),
            enabled = torboxResyncReady,
            modifier = Modifier.fillMaxWidth(),
            onClick = { TorBoxLibraryWorker.resyncNow(context) }
        )
        SettingsCaptionMobile(
            stringResource(R.string.settings_forgets_what_this_device_has_already_checked)
        )
        // The field case in one row: cloud titles in this profile's list that no
        // profile has watched and no sibling lists. Nothing in the stored data
        // can say whose they are, so the round keeps them and asks here. The
        // sync's own rows come ticked; confirming removes them through the same
        // tombstoning path as the cleanup, so no later round brings them back.
        if (torboxReviewFiled > 0 && !torboxKidsHidden) {
            KBButton(
                label = pluralStringResource(
                    R.plurals.settings_torbox_review_filed_upper,
                    torboxReviewFiled,
                    torboxReviewFiled
                ),
                modifier = Modifier.fillMaxWidth(),
                onClick = { torboxReviewOpen = true }
            )
            SettingsCaptionMobile(
                stringResource(R.string.settings_in_your_torbox_cloud_and_in_my)
            )
        }
        if (torboxReviewRemoved > 0 && !torboxKidsHidden) {
            SettingsCaptionMobile(
                pluralStringResource(
                    R.plurals.settings_torbox_review_removed,
                    torboxReviewRemoved,
                    torboxReviewRemoved
                )
            )
        }
        if (torboxReviewOpen && !torboxKidsHidden) {
            // The touch twin, not the TV dialog: that one is built out of
            // focus surfaces a remote drives with Select, so on a phone the
            // whole queue - rows, KEEP and REMOVE - took no tap at all.
            TorBoxReviewDialogMobile(
                rows = torboxReviewRows,
                filedCount = torboxReviewFiled,
                onKeep = { torboxReviewOpen = false },
                onRemove = { selected ->
                    torboxReviewRemoved = TorBoxReview.remove(
                        context = context,
                        store = TorBoxCloudStore(context),
                        rows = selected,
                        identity = com.kennyb1201.kbstream.data.debrid.TorBoxWriteIdentity.capture(context)
                    )
                    torboxReviewOpen = false
                }
            )
        }
        // The one TorBox switch that lets the app WRITE to the account, and it
        // is CACHED ONLY (spec S2/D7): TorBox Instant serves only torrents its
        // cache already holds, so this registers one of those and plays it.
        // Off by default (see TorBoxResolve).
        // The listing's own filter, beside the account's other two switches
        // (spec F1). It hides uncached HASH rows from the picker; direct links
        // stay, and resolving, auto-play and downloads are untouched. Off by
        // default, and inert without a key - a keyless device keeps today's
        // list rather than an empty one.
        SyncedToggleMobile(
            label = stringResource(R.string.settings_cached_sources_only),
            description = stringResource(R.string.settings_only_show_sources_torbox_already_has_so),
            get = AppPreferences::getTorboxCachedOnly,
            set = AppPreferences::setTorboxCachedOnly
        )
        // The account's own files in the picker (spec F4). Off by default: a
        // cloud file is offered on the episode it belongs to, not as a second
        // source list on every title. Off, a match still earns one discreet
        // row; with no match the picker is untouched.
        SyncedToggleMobile(
            label = stringResource(R.string.settings_torbox_cloud_files_in_stream_picker),
            description = stringResource(R.string.settings_show_files_already_in_your_torbox_cloud),
            get = AppPreferences::getTorboxCloudRows,
            set = AppPreferences::setTorboxCloudRows
        )
        if (!torboxKidsHidden) {
        var torboxCloudOpen by remember { mutableStateOf(false) }
        KBButton(
            label = stringResource(R.string.settings_torbox_cloud_files_2),
            enabled = torboxKeyPresent,
            modifier = Modifier.fillMaxWidth(),
            onClick = { if (torboxKeyPresent) torboxCloudOpen = true }
        )
        SettingsCaptionMobile(
            if (torboxKeyPresent) {
                stringResource(R.string.settings_see_everything_in_your_torbox_cloud_play)
            } else {
                stringResource(R.string.settings_add_a_torbox_api_key_first)
            }
        )
        if (torboxCloudOpen) {
            TorBoxCloudListDialog(
                onDismiss = { torboxCloudOpen = false },
                onOpen = { type, id, title, season, episode, file ->
                    torboxCloudOpen = false
                    onOpenTorBoxFile(type, id, title, season, episode, file)
                }
            )
        }
        var torboxWebOpen by remember { mutableStateOf(false) }
        KBButton(
            label = stringResource(R.string.settings_add_a_web_download_2),
            enabled = torboxKeyPresent,
            modifier = Modifier.fillMaxWidth(),
            onClick = { if (torboxKeyPresent) torboxWebOpen = true }
        )
        SettingsCaptionMobile(
            if (torboxKeyPresent) {
                stringResource(R.string.settings_paste_a_file_host_link_and_torbox)
            } else {
                stringResource(R.string.settings_add_a_torbox_api_key_first)
            }
        )
        if (torboxWebOpen) {
            TorBoxAddWebDownloadDialog(
                onDismiss = { torboxWebOpen = false },
                onAdded = { torboxWebOpen = false }
            )
        }
        var torboxMagnetOpen by remember { mutableStateOf(false) }
        KBButton(
            label = stringResource(R.string.torbox_web_add),
            enabled = torboxKeyPresent,
            modifier = Modifier.fillMaxWidth(),
            onClick = { if (torboxKeyPresent) torboxMagnetOpen = true }
        )
        SettingsCaptionMobile(stringResource(R.string.torbox_magnet_door_description))
        if (torboxMagnetOpen) {
            TorBoxAddMagnetDialog(
                onDismiss = { torboxMagnetOpen = false },
                onAdded = { torboxMagnetOpen = false }
            )
        }
        }
        SyncedToggleMobile(
            label = stringResource(R.string.settings_add_cached_torrents_to_torbox_on_play),
            // One sentence like every row, and it still states the guarantee spec
            // 9.2 exists for: nothing that is not already cached is ever added.
            description = stringResource(R.string.settings_add_cached_torrents_to_torbox_on_play_2),
            get = AppPreferences::getTorboxResolveCreate,
            set = AppPreferences::setTorboxResolveCreate
        )

        // Stream badges moved to the Playback pane (settings reorg §4.5, Q2):
        // they decorate the rows in the stream picker, so a viewer finds them
        // where playback is configured, not among accounts.
    }
}

@Composable
private fun CollectionsPaneMobile(
    onOpenCatalogManager: () -> Unit,
    onOpenCatalogBuilder: () -> Unit
) {
    PaneScroll {
        SettingsSectionMobile(stringResource(R.string.settings_section_collections), first = true)
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_home_collections),
            description = stringResource(R.string.settings_import_a_collections_profile_and_arrange_pin),
            onClick = onOpenCatalogManager
        )
        SettingsSectionMobile(stringResource(R.string.settings_section_rule_based_catalogs))
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_catalogs),
            description = stringResource(R.string.settings_build_a_catalog_from_filters_and_sort),
            onClick = onOpenCatalogBuilder
        )
    }
}

@Composable
private fun HiddenTitlesPaneMobile() {
    val context = LocalContext.current
    val entries by HiddenTitles.entries.collectAsStateWithLifecycle()
    val capNotice by HiddenTitles.capNotice.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        HiddenTitles.ensureLoaded(context)
    }

    val movieLabel = stringResource(R.string.settings_movie)
    val seriesLabel = stringResource(R.string.settings_series_2)
    val filtered = remember(entries, query, movieLabel, seriesLabel) {
        val term = query.trim()
        if (term.isEmpty()) entries else entries.filter { entry ->
            val typeLabel = if (HiddenTitles.normalizedType(entry.mediaType) == "series") {
                seriesLabel
            } else {
                movieLabel
            }
            entry.title.contains(term, ignoreCase = true) ||
                typeLabel.contains(term, ignoreCase = true) ||
                HiddenTitles.normalizedType(entry.mediaType).contains(term, ignoreCase = true)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = MobileNavClearanceDp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        capNotice?.let { notice ->
            val evicted = notice.entriesEvicted + notice.removedEvicted
            if (evicted > 0) {
                item(key = "cap-notice") {
                    Text(
                        text = stringResource(R.string.settings_hidden_cap_evicted, evicted),
                        color = KBAccentText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
        }
        if (entries.isEmpty()) {
            item(key = "empty") {
                SettingsCaptionMobile(
                    stringResource(R.string.settings_nothing_is_hidden_long_press_any_poster)
                )
            }
            return@LazyColumn
        }
        item(key = "search") {
            KBTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.settings_hidden_search_placeholder),
                modifier = Modifier.fillMaxWidth()
            )
        }
        // Batch G5: pinned above the list, never the last lazy row.
        item(key = "unhide-all") {
            SettingsNavRowMobile(
                label = stringResource(R.string.settings_show_everything_again),
                description = stringResource(
                    R.string.settings_unhide_all_count,
                    entries.size
                ),
                onClick = { HiddenTitles.unhideAll(context) }
            )
        }
        item(key = "count") {
            Text(
                text = pluralStringResource(
                    R.plurals.settings_hidden_count,
                    filtered.size,
                    filtered.size
                ),
                color = KBTextHi,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (filtered.isEmpty()) {
            item(key = "no-match") {
                SettingsCaptionMobile(
                    stringResource(R.string.settings_hidden_no_match)
                )
            }
        }
        items(
            items = filtered,
            key = { entry ->
                entry.at.toString() + "\u0001" + entry.keys.joinToString("\u0001")
            }
        ) { entry ->
            val displayTitle = entry.title.ifBlank {
                stringResource(R.string.history_hidden_untitled)
            }
            val typeLabel = if (
                HiddenTitles.normalizedType(entry.mediaType) == "series"
            ) {
                stringResource(R.string.settings_series_2)
            } else {
                stringResource(R.string.settings_movie)
            }
            val hiddenState = stringResource(R.string.settings_hidden_state_hidden)
            KBCard(
                onClick = { HiddenTitles.unhide(context, entry.keys) },
                shape = KBShapeRow,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        contentDescription = listOf(displayTitle, typeLabel).joinToString(", ")
                        stateDescription = hiddenState
                        role = Role.Button
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (!entry.posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = entry.posterUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .size(width = 40.dp, height = 60.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 3,
                            softWrap = true
                        )
                        Text(
                            text = typeLabel,
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_show),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }
        }
    }
}

/**
 * The phone's Rated Titles pane: the TV section's list and rules, drawn with the
 * phone's own rows and chips.
 *
 * Same store, same order, same filters, and the same two-tap clear-all with no
 * dialog - the phone rows are `SettingsNavRowMobile` / `SettingsPillMobile`
 * (the shapes the rest of this page uses), so the two surfaces differ in widget
 * and not in behaviour. Rows are built from the store's own fields, so nothing
 * here resolves an id or makes a request to draw a row.
 */
@Composable
private fun RatedTitlesPaneMobile() {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val entries by TasteSignals.entries.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        TasteSignals.ensureLoaded(context)
    }

    var filter by remember { mutableStateOf(RatedFilter.ALL) }
    var armed by remember { mutableStateOf(false) }
    var clearStatus by remember { mutableStateOf<String?>(null) }

    // The same list rule the TV section uses, from the same helper: newest
    // first, then the filter.
    val shown = remember(entries, filter) { ratedList(entries, filter) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = MobileNavClearanceDp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "count") {
            Text(
                text = pluralStringResource(
                    R.plurals.settings_rated_count,
                    shown.size,
                    shown.size
                ),
                color = KBTextHi,
                style = MaterialTheme.typography.bodySmall
            )
        }
        // The chips stay up when the filter answers nothing, so an empty
        // "Liked" reads as "nothing liked yet" rather than as a broken list.
        item(key = "filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RatedFilter.entries.forEach { option ->
                    SettingsPillMobile(
                        label = option.label,
                        selected = filter == option,
                        onClick = {
                            // The arm never survives a context change: clearing
                            // "All" after arming on "Liked" would clear far more
                            // than the press the viewer aimed at.
                            filter = option
                            armed = false
                        }
                    )
                }
            }
        }

        if (shown.isEmpty()) {
            item(key = "empty") {
                SettingsCaptionMobile(stringResource(R.string.settings_ratings_empty))
            }
        } else {
            items(
                items = shown,
                key = { entry ->
                    entry.updatedAt.toString() + "\u0001" + entry.keys.joinToString("\u0001")
                }
            ) { entry ->
                val ratingRemovedText = stringResource(R.string.settings_rating_removed, entry.title)
                val ratingFailedText = stringResource(R.string.settings_couldnt_save_your_rating)
                KBCard(
                    onClick = {
                        // The row's OWN key set, so the press removes the row it
                        // was pressed on and never a same-named title beside it.
                        val removed = TasteSignals.clearSignal(context, entry.keys)
                        showPillToast(
                            context,
                            if (removed) {
                                ratingRemovedText
                            } else {
                                ratingFailedText
                            }
                        )
                    },
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        // Decorative, and a row with no poster URL paints
                        // nothing at all rather than an empty box.
                        if (!entry.posterUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = entry.posterUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(width = 36.dp, height = 54.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title.ifBlank { stringResource(R.string.media_untitled) },
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = ratedMetaLine(entry),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        ratedGlyphRes(entry)?.let { glyph ->
                            Image(
                                painter = painterResource(glyph),
                                contentDescription = null,
                                modifier = Modifier
                                    .padding(start = 12.dp)
                                    .size(KBIconSize.md)
                            )
                        }
                        Text(
                            text = stringResource(R.string.action_remove),
                                            color = KBAccentText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                }
            }

            // Two taps, no dialog: the description has to be readable before the
            // press that does it (the Clear Eye Badges rule). Unlike unhide-all,
            // this one destroys something.
            item(key = "clear-all") {
                SettingsNavRowMobile(
                    label = if (armed) stringResource(R.string.settings_tap_again_to_confirm) else stringResource(R.string.settings_clear_all_ratings),
                    description = if (armed) {
                        stringResource(R.string.settings_ratings_clear_description)
                    } else {
                        clearStatus?.let { outcome ->
                            stringResource(R.string.settings_last_run, outcome)
                        } ?: stringResource(R.string.settings_ratings_clear_description)
                    },
                    danger = armed,
                    onClick = {
                        if (armed) {
                            armed = false
                            // H1: clear-all off the main thread; feedback lands when done.
                            TasteSignals.clearAll(context) { cleared ->
                                clearStatus = when {
                                    cleared == TasteSignals.CLEAR_ALL_REFUSED ->
                                        kbResources.getString(R.string.settings_ratings_read_failed)
                                    cleared == 0 ->
                                        kbResources.getString(R.string.settings_ratings_nothing_to_clear)
                                    cleared == 1 ->
                                        kbResources.getString(R.string.settings_ratings_cleared_one)
                                    else -> kbResources.getString(
                                        R.string.settings_ratings_cleared_many,
                                        cleared
                                    )
                                }
                            }
                        } else {
                            armed = true
                            clearStatus = null
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackPaneMobile() {
    val context = LocalContext.current
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()

    // The device-local rows of this pane, and why they key on the PROFILE rather
    // than on the sync revision a pushed blob moves: see rememberProfileRowKey.
    // The store behind each is per profile, so a switch with this pane open left
    // the engine, the decoder and the HDR rows showing the profile just left.
    val profileRowKey = rememberProfileRowKey()
    var playerEngine by remember(profileRowKey) { mutableStateOf(PlayerEngine.selected(context)) }
    var mpvForAnime by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getMpvForAnime(context))
    }
    var mpvFor24Fps1080 by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getMpvFor24Fps1080(context))
    }
    var mpvVoMode by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getMpvVoMode(context))
    }
    var dvMode by remember(profileRowKey) { mutableStateOf(AppPreferences.getDvCompatMode(context)) }
    var convertP5 by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getConvertP5To81(context))
    }
    var stripHdr10Plus by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getStripHdr10Plus(context))
    }
    // Synced like the rest of player chrome, so a pull can change it under us.
    var hdrChromeDim by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHdrChromeDim(context))
    }
    var hdrChromeDimLevel by remember(syncedRevision) {
        mutableStateOf(
            PlayerHdrDim.Level.fromStored(AppPreferences.getHdrChromeDimLevel(context)).stored
        )
    }

    var autoPlayNext by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAutoPlayNext(context))
    }
    // Device-local and per profile, like the TV row (see
    // [AppPreferences.getPrewarmNextEpisode]).
    var prewarmNext by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getPrewarmNextEpisode(context))
    }
    var nextEpisodePopup by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getNextEpisodePopup(context))
    }
    var becauseYouWatched by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getBecauseYouWatched(context))
    }
    var bingePrefer by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getBingeGroupPrefer(context))
    }
    var bingeReuse by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getBingeGroupReuse(context))
    }
    var bingeFallback by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getBingeGroupFallback(context))
    }
    var stillThere by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getStillTherePrompt(context))
    }
    // The three numeric choices behind those toggles. They are the same stored
    // tenths/ms/episode values the TV steppers write - only the control differs
    // (a chip row instead of a D-pad stepper).
    var stillThereEpisodes by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getStillThereEpisodes(context))
    }
    var nextEpisodePoint by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getNextEpisodePopupPointTenths(context))
    }
    var becausePoint by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getBecauseYouWatchedPointTenths(context))
    }
    var autoSkipIntro by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAutoSkipIntro(context))
    }
    var autoSkipRecap by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAutoSkipRecap(context))
    }
    var autoSkipCredits by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAutoSkipCredits(context))
    }
    var autoSkipOutro by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAutoSkipOutro(context))
    }
    var chapterScrubSnap by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getChapterScrubSnap(context))
    }
    var hiddenSkipSegments by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHiddenSkipSegments(context))
    }
    val hiddenSkipCount = hiddenSkipSegments.size
    // B5: clearing the hidden list is destructive, so it takes two presses.
    var confirmClearHiddenSkip by remember(profileRowKey, syncedRevision) {
        mutableStateOf(false)
    }
    var autoSelectStream by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getAutoSelectStream(context))
    }
    var useStreamRanker by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getUseStreamRanker(context))
    }
    // F1 (spec 2026-12-14): which add-ons auto-play may ask, and the row's own
    // value. Synced like the other playback prefs, so it re-reads on a pull.
    var autoplayAddonsOpen by remember(profileRowKey) { mutableStateOf(false) }
    var autoplayAddonsValue by remember(profileRowKey, syncedRevision) {
        mutableStateOf(
            com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.valueLabel(
                AppPreferences.autoplayAddonSelection(context)
            )
        )
    }
    // NOT keyed on the sync revision: the cap is device-local (see
    // PrefsPayloadBuilder.EXCLUDED_PREF_KEYS), so a pull from another device
    // must not re-read it here. The picker's own tap updates the state.
    var qualityCap by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getMaxAutoPlayQuality(context))
    }
    // Device-local like the cap above: the wait is about this phone's add-ons
    // and its connection, not the account's.
    var autoPlayWaitSec by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getAutoPlayWaitSec(context))
    }
    // Device-local too, and for the same reason: it is about THIS phone's
    // connection.
    var dataSaver by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getCellularDataSaver(context))
    }

    // The audio rows' state holders moved with them to VideoPaneMobile
    // (settings reorg §5.1): a moved block keeps its own holder, and each pane
    // declares its own.

    // External engine, device-local like the engine itself: which video apps are
    // installed is a property of this phone, not of the account.
    val externalPlayers = remember { ExternalPlayer.installed(context) }
    var externalPackage by remember(profileRowKey) {
        mutableStateOf(
            AppPreferences.getExternalPlayerPackage(context)?.takeIf { stored ->
                externalPlayers.any { it.packageName == stored }
            }
        )
    }
    var customExternalPackage by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getCustomExternalPlayerPackage(context))
    }
    var customExternalLabel by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getCustomExternalPlayerLabel(context))
    }
    var externalAsk by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getExternalPlayerAsk(context))
    }
    var externalTrustReturn by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getExternalTrustReturn(context))
    }
    var showCustomPlayerPicker by remember { mutableStateOf(false) }
    // Set when the engine pill is picked and there is more than one installed
    // player to hand a title to.
    var showExternalPlayerPicker by remember { mutableStateOf(false) }
    // C8: the External engine cannot run on a kids profile - the time locks live
    // inside the app's own player activities - so the option is not offered, and
    // a stored External choice falls back to ExoPlayer as it does on TV.
    val kidsProfile = ProfileManager.activeProfile
        .collectAsStateWithLifecycle().value
        ?.kidsMaxAge != null
    // What the engine rows are actually set to. A kids profile coerces a stored
    // External choice to ExoPlayer, so every gate below reads this instead of
    // the raw pref - the subsection's two toggles would otherwise look live on
    // an engine the profile cannot run.
    val shownEngine = if (
        kidsProfile && playerEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL
    ) {
        AppPreferences.PLAYER_ENGINE_EXO
    } else {
        playerEngine
    }

    PaneScroll {
        SettingsSectionMobile(stringResource(R.string.settings_section_player_engine), first = true)
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_engine),
            searchKey = "playback.engine",
            options = listOf(
                stringResource(R.string.settings_engine_exoplayer) to AppPreferences.PLAYER_ENGINE_EXO,
                stringResource(R.string.settings_engine_exoplayer_only) to AppPreferences.PLAYER_ENGINE_EXO_ONLY,
                stringResource(R.string.settings_engine_mpv) to AppPreferences.PLAYER_ENGINE_MPV,
                stringResource(R.string.settings_engine_external) to AppPreferences.PLAYER_ENGINE_EXTERNAL
            ).filterNot { (_, value) ->
                kidsProfile && value == AppPreferences.PLAYER_ENGINE_EXTERNAL
            },
            selected = shownEngine,
            onSelect = { value ->
                playerEngine = value
                AppPreferences.setPlayerEngine(context, value)
                // Picking this engine IS picking a player: ask which one right
                // away when there is a choice, instead of handing the next
                // title to whichever app the probe found first.
                if (value == AppPreferences.PLAYER_ENGINE_EXTERNAL &&
                    externalPlayers.size > 1
                ) {
                    showCustomPlayerPicker = false
                    showExternalPlayerPicker = true
                }
            },
            description = stringResource(R.string.settings_choose_what_plays_your_titles_exoplayer_mpv)
        )
        // Cast (spec: cast-sender v1): a ROUTE, not an engine - see
        // CastSectionMobile. A kids profile is not offered it for the same
        // reason it is not offered the External engine (audit C8): the time
        // locks live in this app's own players, and a cast plays on the TV.
        if (castSenderAllowed(phone = true, kidsProfile = kidsProfile)) {
            CastSectionMobile()
        }

        // G4: phone MPV rows gate on libmpv presence like TV.
        if (PlayerEngine.isMpvAvailable(context)) {
            SettingsToggleMobile(
                label = stringResource(R.string.settings_open_anime_in_mpv),
                description = stringResource(R.string.settings_use_mpv_for_anime_even_when_the),
                // This screen's wording for the TV page's "Play Anime in MPV" row:
                // one index entry, found here by key (settings reorg §15.2.5).
                searchKey = "playback.anime-mpv",
                checked = mpvForAnime,
                onChange = {
                    mpvForAnime = it
                    AppPreferences.setMpvForAnime(context, it)
                }
            )
            SettingsToggleMobile(
                label = stringResource(R.string.settings_open_24_fps_titles_in_mpv),
                description = stringResource(R.string.settings_play_24_fps_titles_in_mpv_for),
                searchKey = "playback.24fps-mpv",
                checked = mpvFor24Fps1080,
                onChange = {
                    mpvFor24Fps1080 = it
                    AppPreferences.setMpvFor24Fps1080(context, it)
                }
            )
        }
        // Only meaningful where libmpv exists; on an older device the TV page's
        // own gate keeps the row off, and the preference is left untouched.
        if (PlayerEngine.isMpvAvailable(context)) {
            SettingsChoiceMobile(
                label = stringResource(R.string.settings_mpv_video_output),
                options = listOf(
                    stringResource(R.string.settings_mpv_vo_auto) to AppPreferences.MPV_VO_AUTO,
                    stringResource(R.string.settings_mpv_vo_gpu) to AppPreferences.MPV_VO_GPU,
                    stringResource(R.string.settings_mpv_vo_mediacodec) to AppPreferences.MPV_VO_MEDIACODEC_EMBED,
                    stringResource(R.string.settings_mpv_vo_vulkan) to AppPreferences.MPV_VO_GPU_VULKAN
                ),
                selected = mpvVoMode,
                searchKey = "playback.mpv-video-output",
                onSelect = { value ->
                    mpvVoMode = value
                    AppPreferences.setMpvVoMode(context, value)
                },
                description = stringResource(R.string.settings_pick_mpvs_video_output_try_mediacodec_if)
            )
        }

        // The external-player subsection appears when there is a player to
        // pick, a hand-picked app to show, or the engine IS External.
        //
        // It comes AFTER the MPV video output (settings reorg §4.1.4): the
        // engine picked at the top of the pane decides whether any of it
        // matters, so the MPV settings that engine owns come first and this is
        // the last word on "which app plays". Its two toggles are gated on the
        // engine for the same reason - they describe a hand-off that does not
        // happen on ExoPlayer. Dimmed and inert, never hidden, and the stored
        // answers are kept for when the engine goes back.
        if (!kidsProfile &&
            (externalPlayers.isNotEmpty() ||
                customExternalPackage != null ||
                playerEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL)
        ) {
            SettingsSectionMobile(stringResource(R.string.settings_section_external_player))
            Text(
                text = stringResource(R.string.settings_which_app_plays_a_title_when_the_2),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                externalPlayers.forEach { player ->
                    SettingsPillMobile(
                        label = player.label,
                        selected = customExternalPackage == null &&
                            externalPackage == player.packageName,
                        onClick = {
                            externalPackage = player.packageName
                            // A hand-picked app outranks the probe, so touching a
                            // detected chip drops it - otherwise the chip would
                            // stay unselected after the press.
                            customExternalPackage = null
                            customExternalLabel = null
                            AppPreferences.setCustomExternalPlayer(context, null, null)
                            externalAsk = false
                            AppPreferences.setExternalPlayer(
                                context,
                                player.packageName,
                                player.label
                            )
                            AppPreferences.setExternalPlayerAsk(context, false)
                        }
                    )
                }
                SettingsPillMobile(
                                                    label = customExternalLabel ?: stringResource(R.string.settings_choose_custom_app_2),
                    selected = customExternalPackage != null,
                    onClick = {
                        showCustomPlayerPicker = true
                        showExternalPlayerPicker = false
                    }
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            val rememberedPlayer = externalPlayers
                .firstOrNull { it.packageName == externalPackage }
            val rememberedName = customExternalPackage
                ?.let { customExternalLabel ?: it }
                ?: rememberedPlayer?.label
            Text(
                text = when {
                    externalAsk -> stringResource(R.string.settings_titles_will_ask_which_app_to_use)
                    rememberedName != null ->
                        stringResource(R.string.settings_remembered_player, rememberedName)
                    else ->
                        stringResource(R.string.settings_nothing_picked_yet_the_first_title_opens)
                },
                color = if (externalAsk) KBTextLo else KBAccentText,
                style = MaterialTheme.typography.labelSmall
            )
            SettingsToggleMobile(
                label = stringResource(R.string.settings_ask_every_time),
                description = stringResource(R.string.settings_show_the_systems_own_chooser_for_each),
                checked = externalAsk,
                enabled = shownEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL,
                onChange = {
                    externalAsk = it
                    AppPreferences.setExternalPlayerAsk(context, it)
                }
            )
            SettingsToggleMobile(
                label = stringResource(R.string.settings_treat_coming_back_as_the_end),
                description = stringResource(R.string.settings_count_leaving_the_player_as_finishing_the),
                checked = externalTrustReturn,
                enabled = shownEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL,
                onChange = {
                    externalTrustReturn = it
                    AppPreferences.setExternalTrustReturn(context, it)
                }
            )

            if (externalPlayers.isEmpty() && customExternalPackage == null) {
                Text(
                    text = stringResource(R.string.settings_no_video_player_app_was_detected_so),
                    color = KBDanger,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        SettingsSectionMobile(stringResource(R.string.settings_section_dolby_vision_hdr))
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_dolby_vision_compatibility),
            options = listOf(
                AppPreferences.DV_COMPAT_AUTO,
                AppPreferences.DV_COMPAT_OFF,
                AppPreferences.DV_COMPAT_ALL
            ).map { mode -> dvCompatChipLabel(mode, context) to mode },
            selected = dvMode,
            searchKey = "playback.dv-compat",
            onSelect = { value ->
                dvMode = value
                AppPreferences.setDvCompatMode(context, value)
            },
            // Per-mode, like the TV page: one static sentence could only ever
            // describe some of the three modes, and described Auto wrongly.
            description = dvCompatDescription(dvMode, context)
        )
        // The phone's P5 row is the TV page's row, wiring included. The
        // getter is the EFFECTIVE conversion: it already reports "this session
        // converts P5" whenever the device has no Dolby Vision decoder to play
        // Profile 5 for us. With the switch free to move, turning it off stored
        // `false` and still read back on at the next visit - which read as a
        // setting that would not stay off. Where the conversion is the only
        // correct picture the row is locked on and says so; where the selected
        // mode ignores it entirely it is locked, exactly as on the TV page.
        val p5ConversionRequired = AppPreferences.isP5ConversionRequired(context)
        SettingsToggleMobile(
            label = stringResource(R.string.settings_convert_profile_5_to_8_1),
            description = when {
                p5ConversionRequired ->
                    stringResource(R.string.settings_always_on_this_device_has_no_dolby)
                dvMode == AppPreferences.DV_COMPAT_OFF ->
                    stringResource(R.string.settings_ignored_in_none_mode_files_play_exactly)
                dvMode != AppPreferences.DV_COMPAT_AUTO ->
                    stringResource(R.string.settings_dv_p5_ignored_in_strip_all)
                else ->
                    stringResource(R.string.settings_dv_p5_conversion_desc)
            },
            checked = convertP5,
            enabled = dvMode == AppPreferences.DV_COMPAT_AUTO && !p5ConversionRequired,
            onChange = {
                convertP5 = it
                AppPreferences.setConvertP5To81(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_strip_hdr10_metadata),
            description = stringResource(R.string.settings_drop_hdr10_dynamic_metadata_for_players_that),
            checked = stripHdr10Plus,
            onChange = {
                stripHdr10Plus = it
                AppPreferences.setStripHdr10Plus(context, it)
            }
        )
        // The player chrome is shared, so the one switch covers both engines;
        // it is off by default (the F7 round's verdict on the dimming).
        SettingsToggleMobile(
            label = stringResource(R.string.settings_dim_controls_on_hdr),
            description = stringResource(R.string.settings_lower_the_player_overlays_brightness_while_hdr),
            checked = hdrChromeDim,
            onChange = {
                hdrChromeDim = it
                AppPreferences.setHdrChromeDim(context, it)
            }
        )
        if (hdrChromeDim) {
            // B4 levels, localized by Batch H4.
            SettingsChoiceMobile(
                label = stringResource(R.string.settings_dim_controls_on_hdr),
                options = listOf(
                    stringResource(R.string.settings_hdr_dim_level_light) to PlayerHdrDim.Level.LIGHT.stored,
                    stringResource(R.string.settings_hdr_dim_level_standard) to PlayerHdrDim.Level.STANDARD.stored,
                    stringResource(R.string.settings_hdr_dim_level_deep) to PlayerHdrDim.Level.DEEP.stored
                ),
                selected = hdrChromeDimLevel,
                onSelect = { value ->
                    hdrChromeDimLevel = value
                    AppPreferences.setHdrChromeDimLevel(context, value)
                }
            )
        }
        // "Match display frame rate" is deliberately absent: it switches the
        // HDMI panel's display mode and blanks the screen to do it, which is a
        // TV feature (the TV page's own diagnostics say so). The preference is
        // untouched on a phone, so a profile that syncs between a phone and a
        // TV keeps the rate matching its TV had; there is simply no row here
        // that could only ever be a no-op.

        SettingsSectionMobile(stringResource(R.string.settings_section_stream_picks_autoplay))
        // The master first (settings reorg §4.3.1, O5): auto-play is what this
        // section is about, and it used to sit five rows below its own
        // qualifiers. The rows under it are deliberately NOT gated on it - they
        // also feed the manual "play next" paths, so gating would invent a rule
        // the player does not have.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_auto_play_next_episode_2),
            description = stringResource(R.string.settings_start_the_next_episode_when_one_finishes),
            checked = autoPlayNext,
            onChange = {
                autoPlayNext = it
                AppPreferences.setAutoPlayNext(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_auto_select_a_source),
            description = stringResource(R.string.settings_start_the_best_source_without_opening_the),
            checked = autoSelectStream,
            onChange = {
                autoSelectStream = it
                AppPreferences.setAutoSelectStream(context, it)
            }
        )
        // Directly under the auto-pick switch: which add-ons that pick may ask
        // (spec 2026-12-14, F1). The manual source list is untouched.
        SettingsNavRowMobile(
            label = stringResource(R.string.autoplay_addons_title),
            // One sentence, and the value leads: the row has to say what it is
            // set to and what that does, in the width a phone row gets.
            description = stringResource(
                R.string.settings_autoplay_addons_summary,
                autoplayAddonsValue
            ),
            onClick = { autoplayAddonsOpen = true },
            searchKey = "playback.autoplay-addons",
            // F2 (spec 2026-12-14): the rows above and below this one are
            // switches, so it takes their rhythm and their left edge. Its own
            // 14/12 made a taller plate with an indent down the page.
            verticalPadding = 6.dp,
            horizontalPadding = 0.dp
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_prewarm_next_episode_2),
            description = stringResource(R.string.settings_resolve_the_next_episodes_sources_and_cache),
            // The index records the TV page's wording ("Prewarm Next Episode");
            // this row's sentence case would not find it by label (settings
            // reorg §15.2.5's keyed divergence, like the anime row below).
            searchKey = "playback.prewarm-next",
            checked = prewarmNext,
            onChange = {
                prewarmNext = it
                AppPreferences.setPrewarmNextEpisode(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_rank_sources),
            description = stringResource(R.string.settings_order_sources_by_quality_size_seeders_and),
            checked = useStreamRanker,
            onChange = {
                useStreamRanker = it
                AppPreferences.setUseStreamRanker(context, it)
            }
        )
        // How long Play keeps collecting sources after the first one it can
        // start (see StreamsViewModel.resolve). A stepper plus the three old
        // presets: the wait is a taste with no natural steps, and this is the
        // knob for "it started a worse source than the one further down my
        // list" (audit: streams C1).
        Text(
            text = stringResource(R.string.settings_auto_play_wait_2),
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(MobileSpacing.chip),
            verticalArrangement = Arrangement.spacedBy(MobileSpacing.chip)
        ) {
            val waitRange = AppPreferences.AUTO_PLAY_WAIT_SEC_MIN..
                AppPreferences.AUTO_PLAY_WAIT_SEC_MAX
            val waitAtMin = stringResource(R.string.settings_stepper_at_minimum)
            val waitAtMax = stringResource(R.string.settings_stepper_at_maximum)
            val nudgeWait: (Int) -> Unit = { delta ->
                val next = (autoPlayWaitSec + delta).coerceIn(waitRange)
                if (next != autoPlayWaitSec) {
                    autoPlayWaitSec = next
                    AppPreferences.setAutoPlayWaitSec(context, next)
                }
            }
            SettingsPillMobile(label = stringResource(R.string.settings_copy), selected = false) { nudgeWait(-1) }
            Text(
                text = stringResource(R.string.settings_seconds_short, autoPlayWaitSec),
                color = KBTextHi,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .background(KBSurfaceRaised, KBShapePill)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        if (autoPlayWaitSec <= waitRange.first) {
                            stateDescription = waitAtMin
                        } else if (autoPlayWaitSec >= waitRange.last) {
                            stateDescription = waitAtMax
                        }
                    }
            )
            SettingsPillMobile(label = "+", selected = false) { nudgeWait(1) }
            AppPreferences.AUTO_PLAY_WAIT_SEC_QUICK_PICKS.forEach { seconds ->
                SettingsPillMobile(
                    label = stringResource(R.string.settings_seconds_short, seconds),
                    selected = autoPlayWaitSec == seconds,
                    onClick = {
                        autoPlayWaitSec = seconds
                        AppPreferences.setAutoPlayWaitSec(context, seconds)
                    }
                )
            }
        }
        Text(
            text = stringResource(
                R.string.settings_auto_play_wait_description_phone,
                AppPreferences.AUTO_PLAY_WAIT_SEC_MIN,
                AppPreferences.AUTO_PLAY_WAIT_SEC_MAX
            ),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 4.dp)
        )

        SettingsChoiceMobile(
            label = stringResource(R.string.settings_maximum_auto_play_quality),
            options = listOf(
                stringResource(R.string.settings_quality_cap_auto) to AutoPlayQuality.CAP_AUTO,
                stringResource(R.string.settings_quality_cap_4k) to AutoPlayQuality.CAP_2160,
                stringResource(R.string.settings_quality_cap_1080p) to AutoPlayQuality.CAP_1080,
                stringResource(R.string.settings_quality_cap_720p) to AutoPlayQuality.CAP_720
            ),
            selected = qualityCap,
            onSelect = { value ->
                qualityCap = value
                AppPreferences.setMaxAutoPlayQuality(context, value)
            },
            // Device-local, and the description says so: a ceiling picked here
            // does not follow the profile onto a TV (see
            // PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
            description = stringResource(R.string.settings_a_ceiling_on_what_auto_play_may),
            searchKey = "playback.max-auto-play-quality"
        )
        Text(
            text = stringResource(R.string.settings_rendition_cap_note),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_cellular_data_saver),
            description = stringResource(R.string.settings_on_mobile_data_auto_play_stays_at),
            checked = dataSaver,
            onChange = {
                dataSaver = it
                AppPreferences.setCellularDataSaver(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_next_episode_popup_2),
            description = stringResource(R.string.settings_offer_the_next_episode_before_the_current),
            checked = nextEpisodePopup,
            onChange = {
                nextEpisodePopup = it
                AppPreferences.setNextEpisodePopup(context, it)
            }
        )
        EndPanelPointMobile(
            label = stringResource(R.string.settings_next_episode_popup_point_2),
            hint = stringResource(R.string.settings_how_far_into_the_episode_the_card_2),
            selected = nextEpisodePoint,
            enabled = nextEpisodePopup,
            onPick = { point ->
                nextEpisodePoint = point
                AppPreferences.setNextEpisodePopupPointTenths(context, point)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_because_you_watched),
            description = stringResource(R.string.settings_add_a_personalised_row_to_home),
            checked = becauseYouWatched,
            onChange = {
                becauseYouWatched = it
                AppPreferences.setBecauseYouWatched(context, it)
            }
        )
        EndPanelPointMobile(
            label = stringResource(R.string.settings_because_you_watched_point_2),
            hint = stringResource(R.string.settings_how_far_into_the_title_the_picks_2),
            selected = becausePoint,
            enabled = becauseYouWatched,
            onPick = { point ->
                becausePoint = point
                AppPreferences.setBecauseYouWatchedPointTenths(context, point)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_prefer_binge_group_sources),
            description = stringResource(R.string.settings_prefer_a_source_that_matches_the_one),
            checked = bingePrefer,
            onChange = {
                bingePrefer = it
                AppPreferences.setBingeGroupPrefer(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_reuse_the_binge_group),
            description = stringResource(R.string.settings_keep_using_that_sources_release_group_for),
            checked = bingeReuse,
            // Gated on the master above (settings reorg §4.3.10, O1b): a fallback
            // for a preference that is off changes nothing, and it was writable
            // while off. Dimmed and inert, value kept.
            enabled = bingePrefer,
            onChange = {
                bingeReuse = it
                AppPreferences.setBingeGroupReuse(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_binge_group_fallback),
            description = stringResource(R.string.settings_fall_back_to_the_ordinary_ranking_when),
            checked = bingeFallback,
            // Same master, same reason (§4.3.11, O1b).
            enabled = bingePrefer,
            onChange = {
                bingeFallback = it
                AppPreferences.setBingeGroupFallback(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_still_there_prompt),
            description = stringResource(R.string.settings_ask_before_carrying_on_when_nothing_has),
            checked = stillThere,
            onChange = {
                stillThere = it
                AppPreferences.setStillTherePrompt(context, it)
            }
        )
        Text(
            text = stringResource(R.string.settings_prompt_after),
            color = if (stillThere) KBTextHi else KBTextLo,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(2L, 3L, 5L, 8L).forEach { count ->
                // Gated on the prompt above (settings reorg §4.3.13, O1a): the
                // chips used to write while the prompt was off, so a count could
                // be "set" for a prompt that never fires. Dimmed + inert rather
                // than hidden, and the stored count is kept.
                Box(modifier = if (stillThere) Modifier else Modifier.alpha(0.4f)) {
                    SettingsPillMobile(
                        label = stringResource(R.string.settings_eps_count, count),
                        selected = stillThereEpisodes == count,
                        onClick = {
                            if (!stillThere) return@SettingsPillMobile
                            stillThereEpisodes = count
                            AppPreferences.setStillThereEpisodes(context, count)
                        }
                    )
                }
            }
        }
        SettingsCaptionMobile(
            stringResource(R.string.settings_still_there_caption)
        )

        // Skipping is its own concern (settings reorg §4.4), not a continuation of
        // auto-play: these two rows answer "what do I skip", not "what plays
        // next".
        SettingsSectionMobile(stringResource(R.string.settings_section_skipping_frame_rate))
        // F1: recap and outro own toggles, migrated from the bundled
        // intro/credits values; search keys keep each row classed.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_auto_skip_recaps_2),
            description = stringResource(R.string.settings_skip_recap_segments_automatically),
            checked = autoSkipRecap,
            searchKey = "playback.skip-recaps",
            onChange = {
                autoSkipRecap = it
                AppPreferences.setAutoSkipRecap(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_auto_skip_intros_2),
            description = stringResource(R.string.settings_skip_intro_segments_when_a_matching_marker),
            checked = autoSkipIntro,
            searchKey = "playback.skip-intros",
            onChange = {
                autoSkipIntro = it
                AppPreferences.setAutoSkipIntro(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_auto_skip_credits_2),
            description = stringResource(R.string.settings_jump_to_the_next_episode_at_the),
            checked = autoSkipCredits,
            searchKey = "playback.skip-credits",
            onChange = {
                autoSkipCredits = it
                AppPreferences.setAutoSkipCredits(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_auto_skip_outros_2),
            description = stringResource(R.string.settings_skip_outro_segments_automatically),
            checked = autoSkipOutro,
            searchKey = "playback.skip-outros",
            onChange = {
                autoSkipOutro = it
                AppPreferences.setAutoSkipOutro(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_chapter_scrub_snap_2),
            description = stringResource(R.string.settings_chapter_scrub_snap_desc_2),
            checked = chapterScrubSnap,
            searchKey = "playback.chapter-scrub-snap",
            onChange = {
                chapterScrubSnap = it
                AppPreferences.setChapterScrubSnap(context, it)
            }
        )
        // F3/F4: per-profile wrong-timing suppressions; Clear restores every
        // hidden segment on this profile, and each row restores one item.
        SettingsNavRowMobile(
            label = if (confirmClearHiddenSkip) {
                stringResource(R.string.settings_tap_again_to_confirm)
            } else {
                stringResource(R.string.settings_hidden_skip_segments_clear, hiddenSkipCount)
            },
            description = (if (hiddenSkipCount > 0) {
                stringResource(R.string.settings_restore_segments_hidden_with_wrong_timing)
            } else {
                stringResource(R.string.settings_no_skip_segments_are_hidden_for_this)
            }) + "\n" + stringResource(R.string.settings_skip_wrong_timing_hint),
            searchKey = stringResource(R.string.settings_playback_hidden_skip_segments),
            onClick = {
                if (hiddenSkipCount > 0) {
                    if (confirmClearHiddenSkip) {
                        confirmClearHiddenSkip = false
                        AppPreferences.clearHiddenSkipSegments(context)
                        hiddenSkipSegments = emptySet()
                    } else {
                        confirmClearHiddenSkip = true
                    }
                }
            }
        )
        hiddenSkipSegments.sortedWith(
            compareBy(
                { it.parentId },
                { it.season ?: -1 },
                { it.episode ?: -1 },
                { it.kind.name },
                { it.source.name }
            )
        ).forEach { item ->
            SettingsNavRowMobile(
                label = stringResource(
                    R.string.settings_restore_hidden_skip_segment,
                    item.kind.segmentNoun(context),
                    item.source.label
                ),
                description = stringResource(R.string.settings_restore_hidden_skip_segment_hint),
                searchKey = "playback.hidden-skip-segments",
                onClick = {
                    hiddenSkipSegments = hiddenSkipSegments - item
                    AppPreferences.removeHiddenSkipSegment(context, item)
                }
            )
        }

        // ── Stream badges ────────────────────────────────────────────────
        // Moved out of Integrations (settings reorg §4.5, Q2): stream badges
        // decorate the rows in the stream picker, so a viewer finds them where
        // playback is configured, not among accounts. The eye badge went the
        // other way - it decorates posters, so it lives under Posters.
        //
        // The same pack URL field and import/remove calls the TV pane uses; the
        // only change is that the field sits beside the keyboard here, so it
        // does not need the TV's tap-the-card-to-focus dance.
        SettingsSectionMobile(stringResource(R.string.settings_section_stream_badges))
        // Per profile, like every device-local row (see rememberProfileRowKey):
        // the pack URL another profile imported is not this one's.
        // The pack's OWN revision (see the TV pane): the field is typed into, so
        // it re-seeds only when the pack itself changes - a local import, a local
        // REMOVE, or a payload adopted from the other device.
        val badgePackRevision by StreamBadgeEngine.revision.collectAsStateWithLifecycle()
        var badgePackInput by remember(profileRowKey, badgePackRevision) {
            mutableStateOf(StreamBadgeEngine.getPackUrl(context))
        }
        // Cached count + off-Main warm, never a parse during composition
        // (spec F1/F2): see the TV pane's own line.
        val badgeFilterCount by produceState(
            initialValue = StreamBadgeEngine.filterCount(context),
            key1 = profileRowKey,
            key2 = badgePackRevision
        ) {
            value = StreamBadgeEngine.filterCountAsync(context)
        }
        var badgeStatus by remember(profileRowKey, badgePackRevision) {
            mutableStateOf<String?>(null)
        }
        val badgeRemovedText = stringResource(R.string.settings_badge_pack_removed)
        // Import errors win; otherwise the seeded line reads the store.
        val badgeStatusLine = badgeStatus ?: when {
            StreamBadgeEngine.hasPack(context) ->
                // A cold count is 0, not a pack with no filters: the warm
                // below adds the count to the line.
                if (badgeFilterCount > 0) {
                    stringResource(
                        R.string.settings_badge_pack_imported_filters,
                        badgeFilterCount
                    )
                } else {
                    stringResource(R.string.settings_badge_pack_imported)
                }
            // A recorded removal, not a device that never had a pack.
            StreamBadgeEngine.wasRemoved(context) -> badgeRemovedText
            else -> null
        }
        var badgeImporting by remember { mutableStateOf(false) }
        val badgeScope = rememberCoroutineScope()

        fun importBadgePack() {
            if (badgePackInput.isNotBlank() && !badgeImporting) {
                badgeImporting = true
                badgeScope.launch {
                    // Null means success: the revision tick re-runs the warm
                    // and the seeded line reports the imported count.
                    badgeStatus = StreamBadgeEngine.importFromUrl(context, badgePackInput)
                    badgeImporting = false
                }
            }
        }

        Text(
            text = stringResource(R.string.settings_stream_badges_2),
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium
        )
        SettingsCaptionMobile(
            stringResource(R.string.settings_import_a_kb_compatible_badge_pack_json)
        )
        KBTextField(
            value = badgePackInput,
            onValueChange = {
                badgePackInput = it.trim()
                badgeStatus = null
            },
            placeholder = stringResource(R.string.settings_https_stream_badges_json),
            modifier = Modifier.fillMaxWidth(),
            onDone = { importBadgePack() }
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KBPasteChip(onPaste = { pasted ->
                badgePackInput = pasted.trim()
                badgeStatus = null
            })
            KBButton(
                label = if (badgeImporting) stringResource(R.string.bingecat_lists_importing) else stringResource(R.string.action_import),
                enabled = !badgeImporting && badgePackInput.isNotBlank(),
                onClick = { importBadgePack() }
            )
            if (StreamBadgeEngine.hasPack(context)) {
                KBButton(
                    label = stringResource(R.string.action_remove),
                    onClick = {
                        StreamBadgeEngine.clearPack(context)
                        // Seeded remembered state: the store clearing does not
                        // move the text field, so the URL has to be cleared here
                        // or it stays on screen until Settings is re-entered.
                        badgePackInput = ""
                        badgeStatus = badgeRemovedText
                    }
                )
            }
        }
        badgeStatusLine?.let { text ->
            Text(
                text = text,
                color = if (text.startsWith(stringResource(R.string.settings_badge_pack_imported))) KBAccentText else KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        SyncedToggleMobile(
            label = stringResource(R.string.settings_badges_above_the_file_name),
            description = stringResource(R.string.settings_show_badge_chips_above_a_sources_name),
            get = AppPreferences::getBadgesAboveFile,
            set = AppPreferences::setBadgesAboveFile
        )

        // The Audio section left this pane (settings reorg §5.1): the pane is
        // called "Video & Audio" and now has both halves. Its rows live in
        // VideoPaneMobile, in the same order, as that pane's first section.

        if (kidsProfile && playerEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.settings_this_profile_uses_a_kids_lock_so),
                color = KBDanger,
                style = MaterialTheme.typography.labelSmall
            )
        }

        // The external-player subsection moved up into Player Engine, after the
        // MPV video output (settings reorg §4.1.4) - it is the last word on
        // "which app plays", which only matters after the engine rows above it.

        if (showExternalPlayerPicker) {
            ExternalPlayerPickerMobile(
                players = externalPlayers,
                selectedPackage = externalPackage,
                askEachTime = externalAsk,
                onPick = { player ->
                    externalPackage = player.packageName
                    customExternalPackage = null
                    customExternalLabel = null
                    AppPreferences.setCustomExternalPlayer(context, null, null)
                    AppPreferences.setExternalPlayer(
                        context,
                        player.packageName,
                        player.label
                    )
                    externalAsk = false
                    AppPreferences.setExternalPlayerAsk(context, false)
                    showExternalPlayerPicker = false
                },
                onAskEachTime = {
                    externalAsk = true
                    AppPreferences.setExternalPlayerAsk(context, true)
                    showExternalPlayerPicker = false
                },
                onChooseCustom = {
                    showExternalPlayerPicker = false
                    showCustomPlayerPicker = true
                },
                onDismiss = { showExternalPlayerPicker = false }
            )
        }

        if (showCustomPlayerPicker) {
            // Off the main thread (audit 2026-12-15): this walks every installed
            // package, and it used to run straight in composition - so it ran
            // again on every recomposition of this branch, on the frame the
            // sheet opens on. The sheet draws its empty state first and fills
            // in when the walk answers.
            val installedApps by produceState(
                initialValue = emptyList<ExternalPlayer.Installed>()
            ) {
                value = withContext(Dispatchers.IO) { ExternalPlayer.allApps(context) }
            }
            CustomPlayerPickerMobile(
                apps = installedApps,
                selectedPackage = customExternalPackage,
                onPick = { app ->
                    customExternalPackage = app.packageName
                    customExternalLabel = app.label
                    AppPreferences.setCustomExternalPlayer(
                        context,
                        app.packageName,
                        app.label
                    )
                    externalAsk = false
                    AppPreferences.setExternalPlayerAsk(context, false)
                    showCustomPlayerPicker = false
                },
                onClear = {
                    customExternalPackage = null
                    customExternalLabel = null
                    AppPreferences.setCustomExternalPlayer(context, null, null)
                    showCustomPlayerPicker = false
                },
                onDismiss = { showCustomPlayerPicker = false }
            )
        }
    }

    if (autoplayAddonsOpen) {
        // The same panel the TV page shows (spec 2026-12-14, F1): one checklist,
        // one set of rules, so the two pages cannot disagree about what a tick
        // means.
        com.kennyb1201.kbstream.ui.settings.AutoplayAddonsDialog(
            onDismiss = {
                autoplayAddonsOpen = false
                autoplayAddonsValue =
                    com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.valueLabel(
                        AppPreferences.autoplayAddonSelection(context)
                    )
            }
        )
    }
}

/**
 * The Downloads row's blurb: what is on this phone and how much room it takes.
 *
 * Completed downloads only, from the manager's own total, so this line and the
 * Downloads screen's header cannot disagree about the same number. Read by the
 * settings list's own Downloads section, which is where the feature lives now
 * (it used to be the last block of the Playback pane).
 */
@Composable
private fun downloadsSummary(context: android.content.Context): String {
    val complete = DownloadsManager.visibleRecords(context).count { it.state.isComplete }
    if (complete == 0) return stringResource(R.string.downloads_empty_badge)
    val size = formatDownloadBytes(DownloadsManager.totalBytes(context))
    return stringResource(R.string.downloads_count_on_phone, complete, size)
}

@Composable
private fun VideoPaneMobile() {
    val context = LocalContext.current
    // Device-local rows: keyed on the profile, not on the sync revision (see
    // rememberProfileRowKey). A switch with this pane open used to leave the
    // buffer mode, PiP and aspect ratio of the profile just left on screen.
    val profileRowKey = rememberProfileRowKey()
    var bufferMode by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getDefaultBufferMode(context))
    }
    var pip by remember(profileRowKey) { mutableStateOf(AppPreferences.getEnablePip(context)) }
    var aspectRatio by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getDefaultAspectRatio(context))
    }

    // The audio rows' own state holders, declared here because the block that
    // reads them lives here now (settings reorg §5.1) - a moved block keeps its
    // holder, it does not reach into another pane's.
    var audioDecoder by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getAudioDecoder(context))
    }
    var audioOutput by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getAudioOutput(context))
    }
    var audioDownmix by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getAudioDownmix(context))
    }
    var audioDialogueBoost by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getAudioDialogueBoost(context))
    }
    var audioVolumeBoost by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getAudioVolumeBoostDb(context))
    }
    // Night Mode is the one audio tuning key that SYNCS (see
    // PrefsPayloadBuilder.SYNCED_PREF_KEYS), so its read is keyed on the sync
    // revision rather than the profile: flipping it on the TV has to move this
    // switch while the pane is open.
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    var audioNightMode by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAudioNightMode(context))
    }
    var audioNightStrength by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAudioNightStrength(context))
    }
    var visualNightEnabled by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getVisualNightEnabled(context))
    }
    var visualNightDim by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getVisualNightDim(context))
    }
    var visualNightWarmth by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getVisualNightWarmth(context))
    }
    var visualNightScheduleStart by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getVisualNightScheduleStart(context))
    }
    var visualNightScheduleEnd by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getVisualNightScheduleEnd(context))
    }

    PaneScroll {
        // Audio leads (settings reorg §5.1): the pane is called "Video & Audio",
        // and half of that name used to be a promise about a different pane.
        SettingsSectionMobile(stringResource(R.string.settings_section_audio), first = true)
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_decoder_priority),
            // This screen's wording for the TV page's "Audio Decoder" row: one
            // index entry, found here by key (settings reorg §15.2.5).
            searchKey = "video.audio-decoder",
            options = listOf(
                stringResource(R.string.settings_audio_decoder_device_only) to AppPreferences.AUDIO_DECODER_DEVICE_ONLY,
                stringResource(R.string.settings_audio_decoder_prefer_device) to AppPreferences.AUDIO_DECODER_PREFER_DEVICE,
                stringResource(R.string.settings_audio_decoder_prefer_app) to AppPreferences.AUDIO_DECODER_PREFER_APP
            ),
            selected = audioDecoder,
            onSelect = { value ->
                audioDecoder = value
                AppPreferences.setAudioDecoder(context, value)
            },
            description = when (audioDecoder) {
                AppPreferences.AUDIO_DECODER_DEVICE_ONLY ->
                    stringResource(R.string.settings_only_built_in_hardware_decoders_most_compatible)
                AppPreferences.AUDIO_DECODER_PREFER_DEVICE ->
                    stringResource(R.string.settings_hardware_when_available_falls_back_to_ffmpeg)
                AppPreferences.AUDIO_DECODER_PREFER_APP ->
                    stringResource(R.string.settings_prefer_app_decoding_for_formats_the_device)
                else -> ""
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_output),
            searchKey = "video.audio-output",
            // The shared option lists, not a second copy of the values: this is
            // the same list the TV row and the in-player panel draw.
            options = PlayerAudioTuning.audioOutputOptions(context),
            selected = audioOutput,
            onSelect = { value ->
                audioOutput = value
                AppPreferences.setAudioOutput(context, value)
            },
            description = stringResource(R.string.settings_passthrough_sends_the_bitstream_to_an_avr)
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_downmix),
            searchKey = "video.audio-downmix",
            options = PlayerAudioTuning.downmixOptions(context),
            selected = audioDownmix,
            onSelect = { value ->
                audioDownmix = value
                AppPreferences.setAudioDownmix(context, value)
            },
            description = stringResource(R.string.settings_stereo_folds_surround_into_two_channels_for)
        )
        DialogueBoostMobile(
            level = audioDialogueBoost,
            onLevelChange = {
                audioDialogueBoost = it
                AppPreferences.setAudioDialogueBoost(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_night_mode),
            // One sentence, and it still states the cost (F4): Night Mode decodes
            // the audio itself, so the bitstream passthrough is off while it is on.
            description = stringResource(R.string.settings_even_out_loud_and_quiet_scenes_so),
            checked = audioNightMode,
            onChange = {
                audioNightMode = it
                AppPreferences.setAudioNightMode(context, it)
            }
        )
        // C5: strength levels, synced per profile; Standard is the original curve.
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_night_strength),
            searchKey = "video.night-strength",
            options = listOf(
                stringResource(NightStrength.GENTLE.labelRes) to NightStrength.GENTLE.stored,
                stringResource(NightStrength.STANDARD.labelRes) to NightStrength.STANDARD.stored,
                stringResource(NightStrength.STRONG.labelRes) to NightStrength.STRONG.stored
            ),
            selected = audioNightStrength,
            onSelect = { value ->
                audioNightStrength = value
                AppPreferences.setAudioNightStrength(context, value)
            },
            description = stringResource(R.string.settings_night_strength_desc)
        )
        // C6: independent default-off visual night toggle.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_visual_night),
            searchKey = "video.visual-night",
            description = stringResource(R.string.settings_visual_night_desc),
            checked = visualNightEnabled,
            onChange = {
                visualNightEnabled = it
                AppPreferences.setVisualNightEnabled(context, it)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_visual_night_dim),
            searchKey = "video.visual-night-dim",
            options = listOf("15%" to 15, "30%" to 30, "45%" to 45, "60%" to 60),
            selected = visualNightDim,
            onSelect = { value ->
                visualNightDim = value
                AppPreferences.setVisualNightDim(context, value)
            },
            description = stringResource(R.string.settings_visual_night_dim_desc)
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_visual_night_warmth),
            searchKey = "video.visual-night-warmth",
            options = listOf(
                stringResource(R.string.settings_style_border_off) to 0,
                stringResource(R.string.settings_level_low) to 35,
                stringResource(R.string.settings_level_high) to 65,
                stringResource(R.string.settings_level_max) to 100
            ),
            selected = visualNightWarmth,
            onSelect = { value ->
                visualNightWarmth = value
                AppPreferences.setVisualNightWarmth(context, value)
            },
            description = stringResource(R.string.settings_visual_night_warmth_desc)
        )
        val scheduleHours = (0..22 step 2).map { hour ->
            "${hour.toString().padStart(2, '0')}:00" to hour * 60
        }
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_visual_night_start),
            searchKey = "video.visual-night-start",
            options = scheduleHours,
            selected = visualNightScheduleStart,
            onSelect = { value ->
                visualNightScheduleStart = value
                AppPreferences.setVisualNightScheduleStart(context, value)
            },
            description = stringResource(R.string.settings_visual_night_start_desc)
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_visual_night_end),
            searchKey = "video.visual-night-end",
            options = scheduleHours,
            selected = visualNightScheduleEnd,
            onSelect = { value ->
                visualNightScheduleEnd = value
                AppPreferences.setVisualNightScheduleEnd(context, value)
            },
            description = stringResource(R.string.settings_visual_night_end_desc)
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_volume_boost_2),
            searchKey = "video.volume-boost",
            options = PlayerAudioTuning.volumeOptions(context),
            selected = audioVolumeBoost,
            onSelect = { value ->
                audioVolumeBoost = value
                AppPreferences.setAudioVolumeBoostDb(context, value)
            },
            description = stringResource(R.string.settings_raise_the_volume_of_quiet_mixes_without)
        )
        // No tunneling footnote here: this screen has no tunneled-playback row to
        // point at (that toggle is TV-only), so the audio-tuning note stays on
        // the TV page where the interaction actually exists.

        SettingsSectionMobile(stringResource(R.string.settings_section_buffering_playback))
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_network_buffer_2),
            searchKey = "video.network-buffer",
            options = listOf(
                stringResource(R.string.settings_buffer_auto) to 2,
                stringResource(R.string.settings_buffer_balanced_short) to 0,
                stringResource(R.string.settings_buffer_low_short) to 1
            ),
            selected = bufferMode,
            onSelect = {
                bufferMode = it
                AppPreferences.setDefaultBufferMode(context, it)
            },
            description = when (bufferMode) {
                0 -> stringResource(R.string.settings_15s_60s_buffer_best_for_movies_series)
                1 -> stringResource(R.string.settings_2_5s_10s_buffer_best_for_live)
                else -> stringResource(R.string.settings_auto_detects_iptv_vs_movies_series)
            }
        )
        // "Tunneled playback" is deliberately absent: it exists to keep A/V in
        // sync over an HDMI link into an AVR, which a phone does not have. The
        // stored preference is left exactly as it was, so the TV that shares
        // the profile keeps its setting.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_picture_in_picture),
            description = stringResource(R.string.settings_auto_enter_pip_when_leaving_the_app),
            checked = pip,
            onChange = {
                pip = it
                AppPreferences.setEnablePip(context, it)
            }
        )

        SettingsSectionMobile(stringResource(R.string.settings_section_picture))
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_default_aspect_ratio_2),
            searchKey = "video.aspect-ratio",
            options = listOf(
                stringResource(R.string.settings_aspect_fit) to 0,
                stringResource(R.string.settings_aspect_zoom) to 1,
                stringResource(R.string.settings_aspect_fill) to 2,
                stringResource(R.string.settings_aspect_16_9) to 3,
                stringResource(R.string.settings_aspect_4_3) to 4
            ),
            selected = aspectRatio,
            onSelect = {
                aspectRatio = it
                AppPreferences.setDefaultAspectRatio(context, it)
            }
        )
    }
}

@Composable
private fun LanguagePaneMobile() {
    val context = LocalContext.current
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    var appLanguage by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAppLanguage(context))
    }
    var showAppLanguagePicker by rememberSaveable { mutableStateOf(false) }
    var appRegion by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAppRegion(context))
    }
    var showAppRegionPicker by rememberSaveable { mutableStateOf(false) }
    var audioLang by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPreferredAudioLanguage(context))
    }
    var preferDescriptiveAudio by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPreferDescriptiveAudio(context))
    }

    PaneScroll {
        SettingsSectionMobile(stringResource(R.string.settings_section_app_language), first = true)
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_app_language),
            description = AppLanguage.label(appLanguage) + " · " +
                stringResource(R.string.settings_app_language_description),
            onClick = { showAppLanguagePicker = true },
            searchKey = "language.app"
        )
        Text(
            text = if (appLanguage.isEmpty()) {
                stringResource(R.string.settings_app_language_coverage_auto)
            } else {
                stringResource(
                    R.string.settings_app_language_coverage_note,
                    AppLanguage.label(appLanguage)
                )
            },
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        )
        SettingsSectionMobile(stringResource(R.string.settings_section_region))
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_region),
            description = AppRegion.label(appRegion) + " · " +
                stringResource(R.string.settings_region_description),
            onClick = { showAppRegionPicker = true },
            searchKey = "language.region"
        )
        Text(
            text = stringResource(R.string.settings_region_auto_note),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        )
        SettingsSectionMobile(stringResource(R.string.settings_section_audio_language))
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_preferred_audio_language_2),
            searchKey = "language.audio",
            options = PlayerTrackBridge.localizedLanguageOptions(context),
            selected = PlayerTrackBridge.canonicalLanguageCode(audioLang),
            onSelect = { code ->
                audioLang = code
                AppPreferences.setPreferredAudioLanguage(context, code)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_prefer_descriptive_audio),
            description = stringResource(R.string.settings_prefer_descriptive_audio_desc),
            checked = preferDescriptiveAudio,
            onChange = {
                preferDescriptiveAudio = it
                AppPreferences.setPreferDescriptiveAudio(context, it)
            }
        )
        // The subtitle language left this pane (settings reorg §7.1, M1): it is
        // a subtitle setting, and it now opens the Subtitles pane. The pane
        // keeps its name and its rail position, and is audio-only now.
    }

    if (showAppRegionPicker) {
        TouchDialogHost(onDismissRequest = { showAppRegionPicker = false }) {
            AppRegionPickerPanelMobile(
                selected = appRegion,
                onSelect = { code ->
                    appRegion = code
                    AppPreferences.setAppRegion(context, code)
                    showAppRegionPicker = false
                },
                onDismiss = { showAppRegionPicker = false },
                fillHeight = true
            )
        }
    }

    if (showAppLanguagePicker) {
        TouchDialogHost(onDismissRequest = { showAppLanguagePicker = false }) {
            AppLanguagePickerPanelMobile(
                selected = appLanguage,
                onSelect = { code ->
                    val previous = appLanguage
                    appLanguage = code
                    AppPreferences.setAppLanguage(context, code)
                    audioLang = AppPreferences.getPreferredAudioLanguage(context)
                    showAppLanguagePicker = false
                    if (AppLanguage.languageChangesLocale(previous, code)) {
                        (context as? Activity)?.recreate()
                    }
                },
                                onDismiss = { showAppLanguagePicker = false },
                fillHeight = true
            )

        }
    }
}

@Composable
internal fun AppRegionPickerPanelMobile(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    fillHeight: Boolean = false
) {
    KBDialogPanel(title = stringResource(R.string.settings_region), fillHeight = fillHeight) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .then(if (fillHeight) Modifier else Modifier.heightIn(max = 420.dp))
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppRegion.pickerOptions().forEach { (label, code) ->
                KBCard(
                    onClick = { onSelect(code) },
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (code == selected) KBAccent.copy(alpha = 0.18f)
                                else Color.Transparent,
                                KBShapeRow
                            )
                            .border(
                                1.dp,
                                if (code == selected) KBAccent.copy(alpha = 0.35f)
                                else Color.Transparent,
                                KBShapeRow
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_1_value_2_value, label, code),
                            color = if (code == selected) KBAccentText else KBTextHi,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.settings_region_auto_note),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 4.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            KBButton(
                label = stringResource(R.string.action_close),
                onClick = onDismiss
            )
        }
    }
}

@Composable
internal fun AppLanguagePickerPanelMobile(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    fillHeight: Boolean = false
) {
    KBDialogPanel(title = stringResource(R.string.settings_app_language), fillHeight = fillHeight) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .then(if (fillHeight) Modifier else Modifier.heightIn(max = 420.dp))
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppLanguage.PICKER_OPTIONS.forEach { (label, code) ->
                KBCard(
                    onClick = { onSelect(code) },
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (code == selected) KBAccent.copy(alpha = 0.18f)
                                else Color.Transparent,
                                KBShapeRow
                            )
                            .border(
                                1.dp,
                                if (code == selected) KBAccent.copy(alpha = 0.35f)
                                else Color.Transparent,
                                KBShapeRow
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = label,
                            color = if (code == selected) KBAccentText else KBTextHi,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = stringResource(
                                if (AppLanguage.uiCoverage(code) == AppLanguage.UiCoverage.FULL) {
                                    R.string.settings_app_language_coverage_full
                                } else {
                                    R.string.settings_app_language_coverage_fallback
                                }
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
        Text(
            text = if (selected.isEmpty()) {
                stringResource(R.string.settings_app_language_coverage_auto)
            } else {
                stringResource(
                    R.string.settings_app_language_coverage_note,
                    AppLanguage.label(selected)
                )
            },
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 4.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            KBButton(
                label = stringResource(R.string.action_close),
                onClick = onDismiss
            )
        }
    }
}

@Composable
private fun SubtitlesPaneMobile() {
    val context = LocalContext.current
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    var mode by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getSubtitleMode(context))
    }
    var size by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDefaultSubtitleSize(context))
    }
    var background by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDefaultSubtitleBackground(context))
    }
    var position by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDefaultSubtitlePosition(context))
    }
    var color by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDefaultSubtitleColor(context))
    }
    var edge by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDefaultSubtitleEdge(context))
    }
    var opacity by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDefaultSubtitleOpacity(context))
    }
    var typeface by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDefaultSubtitleTypeface(context))
    }
    var followSystem by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getSubtitleFollowSystem(context))
    }
    var cleanSdh by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getCleanSdhCaptions(context))
    }
    var subtitleLang by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPreferredSubtitleLanguage(context))
    }
    val profileRowKey = rememberProfileRowKey()
    var hearingPreference by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHearingPreference(context))
    }

    PaneScroll {
        // Language and fetching lead (settings reorg §7.1): both rows answer "which
        // subtitles, and where do they come from", which the pane's own rows
        // below then style and gate.
        SettingsSectionMobile(stringResource(R.string.settings_section_language_fetching), first = true)
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_preferred_subtitle_language_2),
            searchKey = "subtitles.language",
            options = PlayerTrackBridge.localizedLanguageOptions(context),
            selected = PlayerTrackBridge.canonicalLanguageCode(subtitleLang),
            onSelect = { code ->
                subtitleLang = code
                AppPreferences.setPreferredSubtitleLanguage(context, code)
            }
        )
        // Moved out of Integrations (settings reorg §7.1): it is subtitle
        // behaviour, not an account or an API key, and it reads the language row
        // directly above it.
        SyncedToggleMobile(
            label = stringResource(R.string.settings_auto_fetch_subtitles_2),
            description = stringResource(R.string.settings_attach_a_matching_subtitle_when_a_stream),
            get = AppPreferences::getAutoFetchSubtitles,
            set = AppPreferences::setAutoFetchSubtitles
        )

        SettingsSectionMobile(stringResource(R.string.settings_section_behavior))
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_mode),
            options = listOf(
                stringResource(R.string.settings_subtitle_mode_off) to SubtitleModeRules.OFF,
                stringResource(R.string.settings_subtitle_mode_forced) to SubtitleModeRules.FORCED,
                stringResource(R.string.settings_subtitle_mode_on) to SubtitleModeRules.ON
            ),
            selected = mode,
            onSelect = {
                mode = it
                AppPreferences.setSubtitleMode(context, it)
            },
            // "above", not "below": the language row now opens the pane
            // (settings reorg §7.3), so it was on the wrong side both before
            // and after the move.
            description = stringResource(R.string.settings_choose_when_subtitles_appear_never_foreign_dialogue)
        )
        // Batch G3: hearing-impaired preference (copy debt Batch I).
        // Choices: Prefer SDH / Prefer regular / None (default regular).
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_hearing_impaired),
            searchKey = "subtitles.hearing",
            options = listOf(
                stringResource(R.string.settings_hearing_prefer_sdh) to
                    com.kennyb1201.kbstream.data.player.HearingPreferenceRules.PREFER_SDH,
                stringResource(R.string.settings_hearing_prefer_regular) to
                    com.kennyb1201.kbstream.data.player.HearingPreferenceRules.PREFER_REGULAR,
                stringResource(R.string.settings_hearing_none) to
                    com.kennyb1201.kbstream.data.player.HearingPreferenceRules.NONE
            ),
            selected = hearingPreference,
            onSelect = { value ->
                hearingPreference = value
                AppPreferences.setHearingPreference(context, value)
            }
        )
        // Clean SDH is a content filter, not an appearance choice (settings reorg
        // §7.2, M9): it belongs with Mode, not with size and position.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_clean_sdh),
            description = stringResource(R.string.settings_keep_dialogue_and_drop_sound_effects_and),
            checked = cleanSdh,
            onChange = {
                cleanSdh = it
                AppPreferences.setCleanSdhCaptions(context, it)
            }
        )

        SettingsSectionMobile(stringResource(R.string.settings_section_appearance))
        // Clean outline preset: white bold sans, thin dark outline, no box,
        // low-centre; user size and offset stay.
        val cleanOutlinePreset = !followSystem &&
            background == SubtitleOverlayStyle.DEFAULT_BACKGROUND &&
            position == SubtitleOverlayStyle.DEFAULT_POSITION &&
            color == SubtitleOverlayStyle.DEFAULT_COLOR &&
            edge == SubtitleOverlayStyle.DEFAULT_EDGE &&
            opacity == SubtitleOverlayStyle.DEFAULT_OPACITY &&
            typeface == SubtitleOverlayStyle.DEFAULT_TYPEFACE
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_subtitle_preset),
            searchKey = "subtitles.preset",
            options = listOf(
                stringResource(R.string.settings_subtitle_preset_clean_outline) to "clean_outline"
            ),
            selected = if (cleanOutlinePreset) "clean_outline" else "",
            onSelect = {
                followSystem = false
                AppPreferences.setSubtitleFollowSystem(context, false)
                background = SubtitleOverlayStyle.DEFAULT_BACKGROUND
                AppPreferences.setDefaultSubtitleBackground(context, SubtitleOverlayStyle.DEFAULT_BACKGROUND)
                position = SubtitleOverlayStyle.DEFAULT_POSITION
                AppPreferences.setDefaultSubtitlePosition(context, SubtitleOverlayStyle.DEFAULT_POSITION)
                color = SubtitleOverlayStyle.DEFAULT_COLOR
                AppPreferences.setDefaultSubtitleColor(context, SubtitleOverlayStyle.DEFAULT_COLOR)
                edge = SubtitleOverlayStyle.DEFAULT_EDGE
                AppPreferences.setDefaultSubtitleEdge(context, SubtitleOverlayStyle.DEFAULT_EDGE)
                opacity = SubtitleOverlayStyle.DEFAULT_OPACITY
                AppPreferences.setDefaultSubtitleOpacity(context, SubtitleOverlayStyle.DEFAULT_OPACITY)
                typeface = SubtitleOverlayStyle.DEFAULT_TYPEFACE
                AppPreferences.setDefaultSubtitleTypeface(context, SubtitleOverlayStyle.DEFAULT_TYPEFACE)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_default_size_2),
            searchKey = "subtitles.size",
            options = listOf(
                stringResource(R.string.player_sub_small) to 0,
                stringResource(R.string.player_sub_normal) to 1,
                stringResource(R.string.player_sub_large) to 2,
                stringResource(R.string.player_sub_xl) to 3
            ),
            selected = size,
            onSelect = {
                size = it
                AppPreferences.setDefaultSubtitleSize(context, it)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_default_background_2),
            searchKey = "subtitles.background",
            options = listOf(
                stringResource(R.string.player_sub_bg_none) to 0,
                stringResource(R.string.player_sub_bg_semi) to 1,
                stringResource(R.string.player_sub_bg_solid) to 2,
                stringResource(R.string.player_sub_bg_text) to 3
            ),
            selected = background,
            onSelect = {
                background = it
                AppPreferences.setDefaultSubtitleBackground(context, it)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_position),
            searchKey = "subtitles.position",
            options = listOf(
                stringResource(R.string.player_position_low) to 0,
                stringResource(R.string.player_position_mid) to 1,
                stringResource(R.string.player_position_high) to 2
            ),
            selected = position,
            onSelect = {
                position = it
                AppPreferences.setDefaultSubtitlePosition(context, it)
            },
            description = stringResource(R.string.settings_lifts_captions_above_letterbox_bars_or_burned)
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_subtitle_color),
            searchKey = "subtitles.color",
            options = listOf(
                stringResource(R.string.settings_subtitle_color_white) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.COLOR_WHITE,
                stringResource(R.string.settings_subtitle_color_yellow) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.COLOR_YELLOW,
                stringResource(R.string.settings_subtitle_color_cyan) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.COLOR_CYAN,
                stringResource(R.string.settings_subtitle_color_green) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.COLOR_GREEN,
                stringResource(R.string.settings_subtitle_color_orange) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.COLOR_ORANGE
            ),
            selected = color,
            onSelect = {
                color = it
                AppPreferences.setDefaultSubtitleColor(context, it)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_subtitle_edge),
            searchKey = "subtitles.edge",
            options = listOf(
                stringResource(R.string.settings_subtitle_edge_none) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.EDGE_NONE,
                stringResource(R.string.settings_subtitle_edge_outline) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.EDGE_OUTLINE,
                stringResource(R.string.settings_subtitle_edge_shadow) to
                    com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.EDGE_SHADOW
            ),
            selected = edge,
            onSelect = {
                edge = it
                AppPreferences.setDefaultSubtitleEdge(context, it)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_subtitle_opacity),
            searchKey = "subtitles.opacity",
            options = listOf(
                stringResource(R.string.settings_subtitle_opacity_value, 50) to 50,
                stringResource(R.string.settings_subtitle_opacity_value, 75) to 75,
                stringResource(R.string.settings_subtitle_opacity_value, 100) to 100
            ),
            selected = opacity,
            onSelect = {
                opacity = it
                AppPreferences.setDefaultSubtitleOpacity(context, it)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_subtitle_typeface),
            searchKey = "subtitles.typeface",
            options = listOf(
                stringResource(R.string.settings_subtitle_typeface_default) to 0,
                stringResource(R.string.settings_subtitle_typeface_serif) to 1,
                stringResource(R.string.settings_subtitle_typeface_mono) to 2
            ),
            selected = typeface,
            onSelect = {
                typeface = it
                AppPreferences.setDefaultSubtitleTypeface(context, it)
            }
        )
        SyncedToggleMobile(
            label = stringResource(R.string.settings_subtitle_follow_system),
            searchKey = "subtitles.follow-system",
            description = stringResource(R.string.settings_subtitle_follow_system_desc),
            get = AppPreferences::getSubtitleFollowSystem,
            set = AppPreferences::setSubtitleFollowSystem
        )
        Text(
            text = stringResource(R.string.settings_subtitle_preview),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
        )
        com.kennyb1201.kbstream.ui.settings.SubtitleStylePreview(
            size = size,
            background = background,
            position = position,
            color = color,
            edge = edge,
            opacity = opacity,
            typeface = typeface,
            focusable = true,
            sizeIsDefault = !AppPreferences.hasExplicitSubtitleSize(context)
        )
        Text(
            text = stringResource(R.string.player_sub_styled_note),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 6.dp)
        )
        Text(
            text = stringResource(R.string.settings_subtitle_offset_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun InterfacePaneMobile() {
    val context = LocalContext.current
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    // The device-local rows key on the profile, not on the sync revision (see
    // rememberProfileRowKey).
    val profileRowKey = rememberProfileRowKey()

    var newEpisodeNotifications by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getNewEpisodeNotifications(context))
    }
    var liveReminders by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getLiveReminderNotifications(context))
    }
    var youtubePoToken by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getYouTubePoTokenEnabled(context))
    }
    var amoled by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAmoledBlack(context))
    }
    // Device-local (F4): per-DEVICE, not per-profile, so it is keyed on
    // neither the sync revision nor the profile. Profile switches keep the
    // same handset state.
    var dynamicColor by remember {
        mutableStateOf(AppPreferences.getDynamicColor(context))
    }
    var pureBlack by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPureBlackSurface(context))
    }
    var detailAutoplay by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDetailTrailerAutoplay(context))
    }
    var heroMuted by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHeroTrailerMuted(context))
    }
    var detailDelay by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getDetailTrailerDelayMs(context))
    }
    var use24h by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getUse24HourClock(context))
    }
    var railType by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeRailShowCatalogType(context))
    }
    var railAddon by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeRailShowAddonName(context))
    }
    var searchRailType by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getSearchRailShowCatalogType(context))
    }
    var searchRailAddon by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getSearchRailShowAddonName(context))
    }
    var captionTitle by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPosterCaptionTitle(context))
    }
    var captionYear by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPosterCaptionYear(context))
    }
    var captionRating by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPosterCaptionRating(context))
    }
    var spoilerFree by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getSpoilerFree(context))
    }
    var watchProviders by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getWatchProvidersEnabled(context))
    }
    // O6 (settings reorg §11.3, §13.3): these four are DEVICE-LOCAL, so their
    // readers key on the profile, not on the sync revision. Keyed on the
    // revision they re-read only when a pushed blob arrived, so a profile
    // switch with this pane open left the old profile's poster size and
    // landscape answers on screen - and the next tap wrote them to the new
    // profile.
    var episodeRail by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getDetailEpisodeRail(context))
    }
    var posterSize by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPosterSize(context).toInt())
    }
    var posterBorder by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPosterBorderStrength(context))
    }
    var posterEdge by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPosterEdge(context))
    }
    var landscapeCards by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeLandscapeCards(context))
    }
    var landscapePosters by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getLandscapePosters(context))
    }
    var partialBadge by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getPosterPartialWatchBadge(context))
    }
    var hideUpcoming by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeRailHideUpcoming(context))
    }
    var hideWatchedOnRails by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeRailHideWatched(context))
    }
    var appLanguage by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAppLanguage(context))
    }
    var englishOnly by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getBrowseEnglishOnly(context))
    }

    PaneScroll {
        SettingsSectionMobile(stringResource(R.string.settings_section_notifications), first = true)
        SettingsToggleMobile(
            label = stringResource(R.string.settings_youtube_po_token),
            description = stringResource(R.string.settings_youtube_po_token_desc),
            checked = youtubePoToken,
            onChange = {
                youtubePoToken = it
                AppPreferences.setYouTubePoTokenEnabled(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_new_episode_notifications_2),
            description = stringResource(R.string.settings_tell_me_when_a_followed_show_has),
            checked = newEpisodeNotifications,
            onChange = {
                newEpisodeNotifications = it
                AppPreferences.setNewEpisodeNotifications(context, it)
                // The pref alone changes nothing: switching off has to cancel
                // the scheduled round, and switching on should alert about an
                // episode that already aired rather than waiting up to 12h for
                // the next window. Same call the TV row makes (the only other
                // sync point is app start).
                runCatching {
                    com.kennyb1201.kbstream.work.NewEpisodeWorker.syncScheduleForPrefs(
                        context,
                        runImmediate = it
                    )
                }
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_live_tv_reminders),
            description = stringResource(R.string.settings_tell_me_when_a_program_i_set),
            checked = liveReminders,
            onChange = {
                liveReminders = it
                AppPreferences.setLiveReminderNotifications(context, it)
                // Both halves are real work: off cancels every armed alert (or
                // a reminder fires for a program starting minutes from now,
                // until the next cold start), on re-arms the reminders that
                // haven't started yet. The permission ask is not duplicated
                // here - the launch path asks once when any alert is enabled.
                runCatching {
                    com.kennyb1201.kbstream.work.ReminderWorker.syncSchedule(
                        context,
                        it
                    )
                }
            }
        )

        SettingsSectionMobile(stringResource(R.string.settings_section_theme))
        val themeKidsProfile = ProfileManager.activeProfile
            .collectAsStateWithLifecycle().value?.kidsMaxAge != null
        SettingsCaptionMobile(stringResource(R.string.settings_dark_only_note))
        if (themeKidsProfile) {
            SettingsCaptionMobile(stringResource(R.string.settings_kids_appearance_own_profile))
        }
        // The accent leads the section, as it does on the TV pane.
        AccentColorPickerMobile()
        // Part A (spec 2026-11-16): beside the accent picker it overrides, which
        // is where a viewer looking at the accent will find it. Device-local and
        // OFF by default, so the chosen accent is untouched until it is asked
        // for - and turning it back off is exactly the way to get that accent
        // back, because nothing about it is written while this is on.
        val dynamicColorSupported = android.os.Build.VERSION.SDK_INT >=
            android.os.Build.VERSION_CODES.S
        SettingsToggleMobile(
            label = stringResource(R.string.settings_dynamic_color),
            searchKey = "interface.dynamic-color",
            description = if (dynamicColorSupported) {
                stringResource(R.string.settings_tint_the_app_from_your_wallpaper_android)
            } else {
                stringResource(R.string.settings_tint_the_app_from_your_wallpaper_needs)
            },
            checked = dynamicColor && dynamicColorSupported,
            enabled = dynamicColorSupported,
            onChange = {
                if (dynamicColorSupported) {
                    dynamicColor = it
                    AppPreferences.setDynamicColor(context, it)
                    // The stored pref is the source of truth and the theme's
                    // live state is a mirror: without this the switch would
                    // only take effect on the next launch.
                    refreshThemeMirrors(context)
                }
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_amoled_black_2),
            searchKey = "interface.amoled",
            description = stringResource(R.string.settings_use_true_black_for_the_app_background),
            checked = amoled,
            onChange = {
                amoled = it
                AppPreferences.setAmoledBlack(context, it)
                refreshThemeMirrors(context)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_pure_black_surfaces),
            searchKey = "interface.pure-black",
            // One sentence, and it still requires the AMOLED switch in the TV
            // page's own words.
            description = stringResource(R.string.settings_also_paints_card_plates_black_requires_amoled),
            // Gated exactly as on the TV page: the theme needs BOTH switches
            // (`pureBlackActive`), so with AMOLED off this one is shown OFF and
            // cannot be moved. The stored value is untouched - a chosen ON is
            // still there, waiting for AMOLED - but it no longer looks active
            // on a screen that is drawing default surfaces.
            checked = pureBlack && amoled,
            enabled = amoled,
            onChange = {
                pureBlack = it
                AppPreferences.setPureBlackSurface(context, it)
                refreshThemeMirrors(context)
            }
        )
        // 24-hour clock is a display-format choice, not a hero-trailer one
        // (settings reorg §8.2, M8): it closes the Theme section.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_24_hour_clock_2),
            searchKey = "interface.24h-clock",
            description = stringResource(R.string.settings_show_every_clock_in_24_hour_time),
            checked = use24h,
            onChange = {
                use24h = it
                AppPreferences.setUse24HourClock(context, it)
            }
        )

        // Renamed from "Hero & Clock" (settings reorg §8.3): the clock left, so
        // the header names what is actually in the section.
        // No source row (spec 2026-11-12): every trailer resolves IMDb's own MP4
        // first and falls back to YouTube, unconditionally - there is no switch
        // on this surface either.
        SettingsSectionMobile(stringResource(R.string.settings_section_detail_trailers))
        SettingsToggleMobile(
            label = stringResource(R.string.settings_detail_trailer_autoplay),
            description = stringResource(R.string.settings_play_a_trailer_in_a_titles_page),
            checked = detailAutoplay,
            onChange = {
                detailAutoplay = it
                AppPreferences.setDetailTrailerAutoplay(context, it)
            }
        )
        DetailTrailerDelayMobile(
            selectedMs = detailDelay,
            enabled = detailAutoplay,
            onPick = { ms ->
                detailDelay = ms
                AppPreferences.setDetailTrailerDelayMs(context, ms)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_mute_detail_trailers),
            description = stringResource(R.string.settings_play_detail_trailers_without_sound),
            checked = heroMuted,
            onChange = {
                heroMuted = it
                AppPreferences.setHeroTrailerMuted(context, it)
            }
        )
        SettingsSectionMobile(stringResource(R.string.settings_section_home_rails))
        SettingsToggleMobile(
            label = stringResource(R.string.settings_home_rail_type),
            description = stringResource(R.string.settings_show_each_rails_catalog_type_after_its),
            checked = railType,
            onChange = {
                railType = it
                AppPreferences.setHomeRailShowCatalogType(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_home_rail_add_on_name),
            description = stringResource(R.string.settings_show_the_add_on_that_provides_each),
            checked = railAddon,
            onChange = {
                railAddon = it
                AppPreferences.setHomeRailShowAddonName(context, it)
            }
        )
        // The same pref the television's row sets, and now the same promise:
        // the Upcoming rail is a SCHEDULE and is deliberately exempt from this
        // filter, so the old phone-only label ("Take the Upcoming row off
        // Home") described something this switch no longer does.
        SettingsToggleMobile(
            label = stringResource(R.string.settings_hide_unreleased_titles),
            // "movies" only until 2026-12-07, when the switch stopped
            // exempting series: a show that has not started airing is
            // unreleased too, and the copy must not promise less than the
            // filter does.
            description = stringResource(R.string.settings_hides_movies_still_in_theaters_or_not),
            checked = hideUpcoming,
            onChange = {
                hideUpcoming = it
                AppPreferences.setHomeRailHideUpcoming(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_hide_watched_titles_on_home_rails),
            description = stringResource(R.string.settings_hide_finished_titles_from_the_home_catalog),
            checked = hideWatchedOnRails,
            onChange = {
                hideWatchedOnRails = it
                AppPreferences.setHomeRailHideWatched(context, it)
            }
        )

        // Batch F3: the phone billboard's controls are in Settings and in
        // settings search too, writing the same backing prefs as the TV and the
        // phone Home manager.
        Spacer(modifier = Modifier.height(10.dp))
        com.kennyb1201.kbstream.ui.settings.BillboardSettingsSection(
            syncedRevision = syncedRevision
        )

        // Search has its own rails, so it has its own section (settings reorg
        // §8.5, M7): these two rows used to hang under the Home Rails header,
        // which named a screen they do not touch.
        SettingsSectionMobile(stringResource(R.string.settings_section_search_rails))
        SettingsToggleMobile(
            label = stringResource(R.string.settings_search_rail_type),
            description = stringResource(R.string.settings_show_each_search_rails_catalog_type_after),
            checked = searchRailType,
            onChange = {
                searchRailType = it
                AppPreferences.setSearchRailShowCatalogType(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_search_rail_add_on_name),
            description = stringResource(R.string.settings_show_the_add_on_that_provides_each_2),
            checked = searchRailAddon,
            onChange = {
                searchRailAddon = it
                AppPreferences.setSearchRailShowAddonName(context, it)
            }
        )

        // Renamed from "Posters & Browsing" (settings reorg §8.6): the browsing
        // rows have their own section below, so this one names what is left.
        SettingsSectionMobile(stringResource(R.string.settings_section_posters))
        // The TV row's twin (F6 experiment, 2026-11-20): software bitmaps off by
        // default. Read when the image loader is built, so it applies from the
        // next launch.
        var softwareImageBitmaps by remember(profileRowKey) {
            mutableStateOf(AppPreferences.getSoftwareImageBitmaps(context))
        }
        SettingsToggleMobile(
            // Same spelling as the TV row: the search index is keyed on it.
            label = stringResource(R.string.settings_software_image_decoding),
            description = if (softwareImageBitmaps) {
                stringResource(R.string.settings_home_and_detail_backdrops_decode_in_software)
            } else {
                stringResource(R.string.settings_home_and_detail_backdrops_decode_as_hardware)
            },
            checked = softwareImageBitmaps,
            onChange = { enabled ->
                softwareImageBitmaps = enabled
                AppPreferences.setSoftwareImageBitmaps(context, enabled)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_poster_titles_2),
            description = stringResource(R.string.settings_draw_each_posters_title_under_it),
            checked = captionTitle,
            onChange = {
                captionTitle = it
                AppPreferences.setPosterCaptionTitle(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_poster_years_2),
            description = stringResource(R.string.settings_draw_each_posters_year_under_it),
            checked = captionYear,
            onChange = {
                captionYear = it
                AppPreferences.setPosterCaptionYear(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_poster_ratings),
            description = stringResource(R.string.settings_draw_each_posters_rating_under_it),
            checked = captionRating,
            onChange = {
                captionRating = it
                AppPreferences.setPosterCaptionRating(context, it)
            }
        )
        com.kennyb1201.kbstream.ui.settings.PosterCaptionPreview(
            title = captionTitle,
            year = captionYear,
            rating = captionRating,
            posterSize = posterSize,
            posterBorder = posterBorder,
            posterEdge = posterEdge,
            landscape = landscapeCards || landscapePosters
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_poster_size_2),
            searchKey = "interface.poster-size",
            options = listOf(
                stringResource(R.string.settings_poster_size_small) to 0,
                stringResource(R.string.settings_poster_size_medium) to 1,
                stringResource(R.string.settings_poster_size_large) to 2
            ),
            selected = posterSize,
            onSelect = { value ->
                posterSize = value
                AppPreferences.setPosterSize(context, value.toLong())
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_poster_border_2),
            searchKey = "interface.poster-border",
            options = listOf(
                stringResource(R.string.settings_style_border_off) to 0,
                stringResource(R.string.settings_style_border_subtle) to 1,
                stringResource(R.string.settings_style_border_medium) to 2,
                stringResource(R.string.settings_style_border_strong) to 3
            ),
            selected = posterBorder,
            onSelect = { value ->
                posterBorder = value
                AppPreferences.setPosterBorderStrength(context, value)
            }
        )
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_poster_edge),
            searchKey = "interface.poster-edges",
            options = listOf(
                stringResource(R.string.settings_poster_edge_straight) to 0,
                stringResource(R.string.settings_poster_edge_rounded) to 1,
                stringResource(R.string.settings_poster_edge_pill) to 2
            ),
            selected = posterEdge,
            onSelect = { value ->
                posterEdge = value
                AppPreferences.setPosterEdge(context, value)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_landscape_home_cards),
            searchKey = "interface.landscape-home",
            description = stringResource(R.string.settings_draw_homes_cards_as_backdrop_clearlogo),
            checked = landscapeCards,
            onChange = {
                landscapeCards = it
                AppPreferences.setHomeLandscapeCards(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_landscape_posters),
            searchKey = "interface.landscape-everywhere",
            description = stringResource(R.string.settings_use_landscape_artwork_for_poster_tiles_app),
            checked = landscapePosters,
            onChange = {
                landscapePosters = it
                AppPreferences.setLandscapePosters(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_partially_watched_eye_badge),
            description = stringResource(R.string.settings_mark_started_but_unfinished_titles_with_an),
            checked = partialBadge,
            onChange = {
                partialBadge = it
                AppPreferences.setPosterPartialWatchBadge(context, it)
            }
        )

        // The browsing/content half of the old panel, in one place (settings
        // reorg §8.7): none of these rows describes a poster, and the eye badge
        // above closes Posters where it belongs - it decorates posters.
        SettingsSectionMobile(stringResource(R.string.settings_section_detail_episodes_browse))
        SettingsToggleMobile(
            label = stringResource(R.string.settings_where_to_watch),
            description = stringResource(R.string.settings_show_where_this_title_is_available_on),
            checked = watchProviders,
            onChange = {
                watchProviders = it
                AppPreferences.setWatchProvidersEnabled(context, it)
            }
        )
        SettingsToggleMobile(
            label = stringResource(R.string.settings_spoiler_free_mode),
            description = stringResource(R.string.settings_hide_episode_names_and_stills_you_have),
            checked = spoilerFree,
            onChange = {
                spoilerFree = it
                AppPreferences.setSpoilerFree(context, it)
            }
        )
        // The Detail page's episode area: vertical rows or the TV-style
        // sideways rail. MOBILE ONLY - the TV Detail page does not read the key,
        // so the TV pane does not carry a dead row (settings reorg §8.7, D3).
        SettingsChoiceMobile(
            label = stringResource(R.string.settings_episode_layout),
            options = listOf(
                stringResource(R.string.settings_episode_layout_list) to 0,
                stringResource(R.string.settings_episode_layout_rail) to 1
            ),
            selected = if (episodeRail) 1 else 0,
            onSelect = { value ->
                val rail = value == 1
                episodeRail = rail
                AppPreferences.setDetailEpisodeRail(context, rail)
            },
            description = stringResource(R.string.settings_detail_page_vertical_episode_rows_or_the)
        )
        SettingsToggleMobile(
            label = stringResource(
                R.string.settings_only_show_language_titles,
                AppLanguage.filterLanguageName(appLanguage)
            ),
            description = stringResource(
                R.string.settings_limit_browse_chips_to_language_catalogs,
                AppLanguage.filterLanguageName(appLanguage)
            ),
            checked = englishOnly,
            onChange = {
                englishOnly = it
                AppPreferences.setBrowseEnglishOnly(context, it)
            }
        )
    }
}

@Composable
private fun DataPaneMobile(
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenYearReview: (Int?) -> Unit
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val kidsGate = LocalSettingsKidsGate.current
    var status by remember { mutableStateOf<String?>(null) }
    // The QR setup transfer (spec 2026-12-08): a live five-minute attempt with a
    // listener behind it, so it is a sheet of its own rather than an action.
    var showSetupTransfer by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var clearedAt by remember { mutableStateOf<Long?>(null) }
    var clearOutcome by remember { mutableStateOf<String?>(null) }
    var clearFailed by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var clearScope by remember {
        mutableStateOf(com.kennyb1201.kbstream.data.history.HistoryClearScope.RESUME_ONLY)
    }
    LaunchedEffect(confirmClear) {
        if (confirmClear) {
            kotlinx.coroutines.delay(12_000L)
            confirmClear = false
        }
    }
    fun startClearHistory() {
        confirmClear = false
        if (clearing) return
        clearing = true
        clearOutcome = null
        clearFailed = false
        scope.launch {
            val result = runCatching {
                com.kennyb1201.kbstream.data.history.HistoryClearCoordinator(context)
                    .clear(clearScope)
            }.getOrNull()
            clearing = false
            clearedAt = System.currentTimeMillis()
            clearFailed = result == null || !result.ok
            clearOutcome = if (result != null && result.ok) {
                com.kennyb1201.kbstream.ui.history.HistoryClearCopy
                    .successOutcome(context, result)
            } else {
                com.kennyb1201.kbstream.ui.history.HistoryClearCopy
                    .failureOutcome(context, result)
            }
        }
    }

    // A picked file is not yet an apply. Import clears this profile's history
    // and watched marks before restoring the file's, replaces the prefs behind
    // every row in this screen, and takes the file's add-ons when it carries
    // them - with no undo. Every other destructive row here asks first (Clear
    // Continue Watching has its own dialog), so this one does too; a wrong pick
    // used to replace a profile silently. The file's own validation gates
    // (newer version, missing history) still run after the answer.
    var pendingImport by remember { mutableStateOf<Uri?>(null) }

    // Export is encrypted by default (F4); the dialog supplies the passphrase
    // or the explicit unencrypted choice, and nothing here can skip it.
    var exportPassphrase by remember { mutableStateOf<String?>(null) }
    var exportPlaintextChoice by remember { mutableStateOf(false) }
    var backupBusy by remember { mutableStateOf(false) }
    var showBackupExportDialog by remember { mutableStateOf(false) }
    var importPassphraseUri by remember { mutableStateOf<Uri?>(null) }
    var importPassphraseWrong by remember { mutableStateOf(false) }
    var importPassphraseUsed by remember { mutableStateOf<String?>(null) }
    var importConflict by remember { mutableStateOf<Pair<Uri, String>?>(null) }

    fun applyImport(uri: Uri, passphrase: String? = null, acceptMismatch: Boolean = false) {
        if (backupBusy) return
        backupBusy = true
        scope.launch {
            try {
                status = BackupManager.import(context, uri, passphrase, acceptMismatch)
                importPassphraseUri = null
                importPassphraseWrong = false
                importPassphraseUsed = null
                importConflict = null
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (needs: BackupManager.NeedsPassphrase) {
                importPassphraseUsed = passphrase
                importPassphraseWrong = passphrase != null
                importPassphraseUri = uri
            } catch (conflict: BackupManager.ProfileConflict) {
                importPassphraseUri = null
                importConflict = uri to conflict.message
            } catch (error: Exception) {
                importConflict = null
                importPassphraseUsed = null
                status = kbResources.getString(
                    R.string.settings_import_failed,
                    error.message ?: ""
                )
            } finally {
                backupBusy = false
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val secret = exportPassphrase
                val plain = exportPlaintextChoice
                try {
                    status = runCatching {
                        // A1: encrypted intent never degrades to plaintext.
                        when {
                            plain -> BackupManager.exportPlaintext(context, uri)
                            secret.isNullOrEmpty() -> {
                                showBackupExportDialog = true
                                kbResources.getString(R.string.settings_export_cancelled_passphrase_lost)
                            }
                            else -> BackupManager.export(context, uri, secret)
                        }
                    }.getOrElse { "Export failed: ${it.message}" }
                } finally {
                    exportPassphrase = null
                    exportPlaintextChoice = false
                }
            }
        } else {
            exportPassphrase = null
            exportPlaintextChoice = false
        }
    }

    fun launchExport() {
        val name = if (exportPlaintextChoice) {
            "kbstream-backup-${System.currentTimeMillis()}.json"
        } else {
            "kbstream-backup-${System.currentTimeMillis()}.kbbackup"
        }
        try {
            exportLauncher.launch(name)
        } catch (_: ActivityNotFoundException) {
            status = kbResources.getString(R.string.settings_no_file_picker_on_this_device)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImport = uri
    }
    val importGetContent = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) pendingImport = uri
    }

    PaneScroll {
        SettingsSectionMobile(stringResource(R.string.settings_section_backup_restore), first = true)
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_export_backup_2),
            description = stringResource(R.string.settings_save_this_profile_to_an_encrypted_file),
            onClick = {
                exportPassphrase = null
                exportPlaintextChoice = false
                showBackupExportDialog = true
            }
        )
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_import_backup_2),
            description = stringResource(R.string.settings_restore_from_a_kbstream_backup_file),
            onClick = {
                try {
                    importLauncher.launch(
                        arrayOf("application/json", "text/plain", "application/octet-stream")
                    )
                } catch (_: ActivityNotFoundException) {
                    try {
                        importGetContent.launch("*/*")
                    } catch (_: ActivityNotFoundException) {
                        status = kbResources.getString(R.string.settings_no_file_picker_on_this_device)
                    }
                }
            }
        )

        // The third way a setup arrives (spec 2026-12-08): a phone can be the
        // NEW device too, so the QR row is here as well as on the TV - and the
        // already-set-up device never needs this screen at all, because a scan
        // opens the approval dialog from whatever is on screen.
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_set_up_from_another_device_2),
            description = stringResource(R.string.settings_show_a_code_and_scan_it_on),
            // The phone words it as a sentence and the index records the TV's
            // title case, so the row passes its key instead of renaming either
            // (the `playback.anime-mpv` pattern).
            searchKey = "data.setup-from-device",
            onClick = {
                status = null
                showSetupTransfer = true
            }
        )

        // The outcome line reports on the rows above, so it renders under
        // them rather than under History (settings reorg §9.1, O4).
        status?.let { message ->
            Text(
                text = message,
                color = when {
                    message.contains(stringResource(R.string.settings_failed), ignoreCase = true) -> KBDanger
                    message.startsWith(stringResource(R.string.settings_backup)) -> KBAccentText
                    else -> KBTextLo
                },
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        // Its own section (settings reorg §9.2, M10): a read-only screen does
        // not belong under a header that also holds a destructive row.
        SettingsSectionMobile(stringResource(R.string.settings_section_viewing_stats))
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_viewing_stats),
            description = stringResource(R.string.settings_finished_episodes_movies_runtime_and_your_streak),
            onClick = onOpenStats
        )
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_year_in_review),
            description = stringResource(R.string.settings_this_year_or_any_past_year_with),
            onClick = { onOpenYearReview(null) }
        )

        SettingsSectionMobile(stringResource(R.string.settings_section_history))
        SettingsNavRowMobile(
            label = stringResource(R.string.settings_section_history),
            description = stringResource(R.string.shortcut_continue_watching_long),
            searchKey = "data.history",
            onClick = onOpenHistory
        )
        SettingsNavRowMobile(
            label = if (clearing) stringResource(R.string.settings_clearing) else stringResource(R.string.settings_clear_continue_watching),
            description = stringResource(R.string.history_clear_row_description),
            searchKey = "data.clear-continue-watching",
            onClick = {
                if (!clearing) confirmClear = true
            }
        )
        if (clearedAt != null) {
            Text(
                text = clearOutcome ?: stringResource(R.string.settings_continue_watching_cleared),
                color = if (clearFailed) KBDanger else KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }

    if (confirmClear) {
        Dialog(onDismissRequest = { confirmClear = false }) {
            KBDialogPanel(title = stringResource(R.string.settings_clear_continue_watching_2)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Batch D1/G6: one scoped surface; every scope names exactly
                    // what it clears, what stays and what happens to trackers.
                    // Values: HistoryClearScope.RESUME_ONLY,
                    // HistoryClearScope.MARKERS_ONLY, HISTORY EVERYTHING and
                    // HistoryClearScope.EVERYTHING_AND_TRACKERS.
                    com.kennyb1201.kbstream.data.history.HistoryClearScope.values().forEach { option ->
                        KBButton(
                            label = com.kennyb1201.kbstream.ui.history.historyClearScopeLabel(option),
                            danger = option == clearScope,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { clearScope = option }
                        )
                    }
                }
                Text(
                    text = com.kennyb1201.kbstream.ui.history.historyClearScopeDescription(clearScope),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.weight(1f),
                        onClick = { confirmClear = false }
                    )
                    KBButton(
                        label = stringResource(R.string.addons_clear),
                        danger = true,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            // Batch F4: every clear scope on a kids profile asks
                            // the shared parent PIN before any write; Guest and
                            // adult profiles pass straight through.
                            val gate = kidsGate
                            if (gate != null) {
                                gate.gate("history.destructive") { startClearHistory() }
                            } else {
                                startClearHistory()
                            }
                        }
                    )
                }
            }
        }
    }

    if (showSetupTransfer) {
        SetupFromDeviceDialog(onDismiss = { showSetupTransfer = false })
    }

    if (pendingImport != null) {
        Dialog(onDismissRequest = { pendingImport = null }) {
            KBDialogPanel(title = stringResource(R.string.settings_import_this_backup)) {
                Text(
                    text = stringResource(R.string.settings_importing_replaces_this_profiles_watch_history_watched),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.settings_a_file_from_a_newer_version_is_2),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.weight(1f),
                        onClick = { pendingImport = null }
                    )
                    // The answer for a wrong pick: keep what this profile has now
                    // in a file of its own, before anything is replaced.
                    KBButton(
                        label = stringResource(R.string.settings_export_first),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            pendingImport = null
                            exportPassphrase = null
                            exportPlaintextChoice = false
                            showBackupExportDialog = true
                        }
                    )
                }
                KBButton(
                    label = stringResource(R.string.action_import),
                    danger = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    onClick = {
                        val uri = pendingImport
                        pendingImport = null
                        if (uri != null) applyImport(uri)
                    }
                )
            }
        }
    }

    if (showBackupExportDialog) {
        BackupExportDialog(
            onDismiss = { showBackupExportDialog = false },
            onEncrypted = { passphrase ->
                exportPassphrase = passphrase
                exportPlaintextChoice = false
                showBackupExportDialog = false
                launchExport()
            },
            onPlaintext = {
                exportPassphrase = null
                exportPlaintextChoice = true
                showBackupExportDialog = false
                launchExport()
            }
        )
    }

    if (importPassphraseUri != null) {
        BackupImportPassphraseDialog(
            wrong = importPassphraseWrong,
            onDismiss = {
                importPassphraseUri = null
                importPassphraseWrong = false
                importPassphraseUsed = null
            },
            onSubmit = { passphrase ->
                val uri = importPassphraseUri
                if (uri != null) applyImport(uri, passphrase)
            },
            busy = backupBusy
        )
    }

    if (importConflict != null) {
        val conflict = importConflict
        BackupProfileConflictDialog(
            message = conflict?.second.orEmpty(),
            onDismiss = {
                importConflict = null
                importPassphraseUsed = null
            },
            onConfirm = {
                val uri = conflict?.first
                val passphrase = importPassphraseUsed
                importConflict = null
                importPassphraseUsed = null
                if (uri != null) applyImport(uri, passphrase, acceptMismatch = true)
            },
            busy = backupBusy
        )
    }
}

/** The hue bar's sweep, flattened to a gradient - the same colours as the TV bar. */
private val AccentHueBrushMobile = Brush.horizontalGradient(
    listOf(
        Color(0xFFFF0000),
        Color(0xFFFFFF00),
        Color(0xFF00FF00),
        Color(0xFF00FFFF),
        Color(0xFF0000FF),
        Color(0xFFFF00FF),
        Color(0xFFFF0000)
    )
)

/**
 * The global theme accent, for a finger.
 *
 * The same palette and the same stored index the TV grid writes, with the
 * custom colour mixed on three bars - touch sliders instead of D-pad bars,
 * because a phone has a pointer. The mixing maths are the theme's own
 * (`hsvFromArgb` / `argbFromHsv`), so a colour mixed here is byte-identical to
 * the one the TV would produce from the same bars.
 *
 * A slider drag updates the preview only; the pref is written on release (the
 * TV writes per key step, which is a handful of discrete presses - a drag would
 * be hundreds of writes). Picking a palette swatch applies immediately.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentColorPickerMobile() {
    val context = LocalContext.current
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    var selectedIndex by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAccentIndex(context, DEFAULT_ACCENT_INDEX))
    }
    // Seeded from the STORED custom colour, exactly like the TV picker: a
    // stale live mirror must not seed the bars with the previous profile's
    // colour and then write it back on the first nudge. Keyed on the sync
    // revision so a sibling's accent change re-seeds the stored source.
    val seed = remember(syncedRevision) {
        hsvFromArgb(
            (
                customAccentColorOrNull(AppPreferences.getCustomAccent(context))
                    ?: KBAccent
                ).toArgb()
        )
    }
    var hue by remember { mutableFloatStateOf(seed.hue) }
    var saturation by remember { mutableFloatStateOf(seed.saturation) }
    var brightness by remember { mutableFloatStateOf(seed.brightness) }
    // F7: a synced accent change while this pane is open re-seeds the bars so
    // stale values can never overwrite the newly synced colour.
    LaunchedEffect(syncedRevision) {
        val seeded = hsvFromArgb(KBAccent.toArgb())
        hue = seeded.hue
        saturation = seeded.saturation
        brightness = seeded.brightness
    }
    val dynamicLocked = kbDynamicColorState.value
    val storedCustom = kbCustomAccentState.value
    val mixed = Color(argbFromHsv(hue, saturation, brightness))

    fun applyCustom() {
        if (dynamicLocked) return
        AppPreferences.setAccentPair(
            context,
            CUSTOM_ACCENT_INDEX,
            argbFromHsv(hue, saturation, brightness)
        )
        selectedIndex = CUSTOM_ACCENT_INDEX
        refreshThemeMirrors(context)
    }

    val accentEntry = SettingsSearchIndex.entryFor("interface.accent-color")
    val customEntry = SettingsSearchIndex.entryFor("interface.accent-custom")
    val flashingEntry = LocalFlashingSetting.current
    val accentFlashing = accentEntry != null && flashingEntry === accentEntry
    val customFlashing = customEntry != null && flashingEntry === customEntry
    Text(
        text = stringResource(R.string.settings_accent_color_2),
        color = KBTextHi,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .then(
                if (accentEntry != null) {
                    Modifier.bringIntoViewRequester(accentEntry.anchor)
                } else {
                    Modifier
                }
            )
            .background(
                if (accentFlashing) KBAccent.copy(alpha = 0.25f) else Color.Transparent
            )
            .padding(top = 10.dp)
    )
    if (dynamicLocked) {
        SettingsCaptionMobile(
            stringResource(R.string.settings_accent_dynamic_locked)
        )
    } else {
        SettingsCaptionMobile(
            stringResource(R.string.settings_the_highlight_used_across_the_whole_app)
        )
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        KBAccentPalette.forEachIndexed { index, entry ->
            AccentSwatchMobile(
                name = stringResource(entry.nameRes),
                color = entry.color,
                selected = selectedIndex == index,
                enabled = !dynamicLocked,
                onClick = {
                    if (!dynamicLocked && selectedIndex != index) {
                        selectedIndex = index
                        AppPreferences.setAccentPair(context, index, 0)
                        refreshThemeMirrors(context)
                    }
                }
            )
        }
        AccentSwatchMobile(
            name = stringResource(R.string.settings_accent_custom),
            color = if (selectedIndex == CUSTOM_ACCENT_INDEX) {
                mixed
            } else {
                storedCustom ?: KBTextLo
            },
            selected = selectedIndex == CUSTOM_ACCENT_INDEX,
            enabled = !dynamicLocked,
            onClick = {
                // Picking Custom adopts the bars' current colour, so the entry
                // is never a no-op that leaves the previous accent in place.
                // A press when Custom is already active writes nothing.
                if (selectedIndex != CUSTOM_ACCENT_INDEX) applyCustom()
            }
        )
    }

    Text(
        text = stringResource(R.string.settings_custom_color),
        color = KBTextHi,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .then(
                if (customEntry != null) {
                    Modifier.bringIntoViewRequester(customEntry.anchor)
                } else {
                    Modifier
                }
            )
            .background(
                if (customFlashing) KBAccent.copy(alpha = 0.25f) else Color.Transparent
            )
            .padding(top = 12.dp)
    )
    SettingsCaptionMobile(stringResource(R.string.settings_accent_drag_hint))
    // F6: live preview + hex readout follow the finger during a drag; release
    // commits exactly this mixed colour.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(mixed, KBShapePill)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = customAccentHexText(mixed.toArgb()),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall
        )
    }
    val pickedContrast = minContrastAgainstSurfaces(mixed.toArgb())
    if (pickedContrast < KB_ACCENT_TEXT_MIN_CONTRAST) {
        SettingsCaptionMobile(
            stringResource(
                R.string.settings_low_contrast_warning,
                (pickedContrast * 10).roundToInt() / 10f,
                customAccentHexText(readableAccentShade(mixed.toArgb()))
            )
        )
    }

    AccentSliderMobile(
        label = stringResource(R.string.settings_hue),
        valueText = "${hue.roundToInt()}\u00b0",
        value = hue,
        valueRange = 0f..359f,
        trackBrush = AccentHueBrushMobile,
        enabled = !dynamicLocked,
        onValueChange = { if (!dynamicLocked) hue = it },
        onFinished = { applyCustom() }
    )
    AccentSliderMobile(
        label = stringResource(R.string.settings_saturation),
        valueText = "${(saturation * 100f).roundToInt()}%",
        value = saturation,
        valueRange = 0f..1f,
        trackBrush = Brush.horizontalGradient(
            listOf(Color.Gray, Color(argbFromHsv(hue, 1f, brightness)))
        ),
        enabled = !dynamicLocked,
        onValueChange = { if (!dynamicLocked) saturation = it },
        onFinished = { applyCustom() }
    )
    AccentSliderMobile(
        label = stringResource(R.string.settings_brightness),
        valueText = "${(brightness * 100f).roundToInt()}%",
        value = brightness,
        valueRange = 0f..1f,
        trackBrush = Brush.horizontalGradient(
            listOf(Color.Black, Color(argbFromHsv(hue, saturation, 1f)))
        ),
        enabled = !dynamicLocked,
        onValueChange = { if (!dynamicLocked) brightness = it },
        onFinished = { applyCustom() }
    )
}

/** One palette entry: a colour dot, its name, and a ring when it is the pick. */
@Composable
private fun AccentSwatchMobile(
    name: String,
    color: Color,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    KBCard(
        onClick = { if (enabled) onClick() },
        shape = KBShapePill,
        modifier = if (selected) {
            Modifier.border(2.dp, KBAccentFocus, KBShapePill)
        } else {
            Modifier
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .background(color, KBShapePill)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = name,
                color = if (enabled) KBTextHi else KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

/**
 * One mixing bar. The track is the gradient the bar produces, so the viewer
 * sees what it does; [onFinished] is where the pref write happens, so a drag is
 * one write rather than one per frame.
 *
 * The bar is drawn in Material's own TRACK slot, not as the Slider's background
 * (spec 2026-11-16). Painting the gradient onto the Slider's modifier meant the
 * gradient inherited Material's 48dp minimum touch target while a `.height(32.dp)`
 * tried to hold it to 32dp; the conflicting constraints resolved to 48dp, the
 * slider painted over the label row above it ("Its all smooshed"), and its thumb
 * geometry ran to the screen edge. In the track slot the gradient is a thin bar,
 * centred in the full 48dp touch area, and Material insets it by half the thumb
 * width at each end - so the thumb at 0% and at 100% is fully on screen.
 *
 * The custom `track` slot is the one experimental Material API here; the rest of
 * the call is the stable value-based overload.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccentSliderMobile(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    trackBrush: Brush,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    Column(modifier = Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = KBTextHi,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
            Spacer(modifier = Modifier.weight(1f))
            KBBadgePill(text = valueText)
        }
        // The belt to the track slot's braces: the slider's own 48dp box cannot
        // reach the label row, whatever a launcher's font scale does to it.
        Spacer(modifier = Modifier.height(6.dp))
        // The gradient is drawn BEHIND the slider and the slider's own tracks
        // are transparent, so the thin bar is what the viewer sees while the
        // Slider keeps the 48dp touch target Material asks for. It is NOT the
        // state-based overload's `track` slot: that overload is the one that
        // did not compile here (the value-based Slider takes no track), and the
        // bar's box is separate from the slider's layout either way, so the
        // gradient can never inherit the touch target and cannot squash the
        // label row above it again.
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // Half the thumb at each end, which is the inset Material's
                    // own track slot applies: at 0% and 100% the thumb is fully
                    // on screen instead of half over the end cap.
                    .padding(horizontal = AccentSliderThumbRadius)
                    .height(AccentSliderTrackHeight)
                    .background(trackBrush, KBShapePill)
            )
            Slider(
                value = value,
                enabled = enabled,
                onValueChange = onValueChange,
                onValueChangeFinished = onFinished,
                valueRange = valueRange,
                // Material's own tracks are transparent: the gradient behind IS
                // the track. The thumb stays opaque so it reads against every
                // hue.
                colors = SliderDefaults.colors(
                    thumbColor = KBTextHi,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** The mixing bars' visible thickness, well inside Material's 48dp touch area. */
private val AccentSliderTrackHeight = 12.dp

/**
 * Half the thumb, the room the gradient bar leaves at each end.
 *
 * The thumb is 20dp across in this theme's Material defaults, so the bar starts
 * and ends 10dp in - the same inset the slider's own track slot would apply,
 * which is what keeps the thumb from hanging over the end caps at 0% and 100%.
 */
private val AccentSliderThumbRadius = 10.dp

/**
 * The touch twin of `ui/settings/DialogueBoostRow.kt`: a level, minus and plus,
 * with the same [PlayerAudioTuning.dialogueLevelText] wording so the value on
 * screen is the value being heard.
 */
@Composable
private fun DialogueBoostMobile(level: Int, onLevelChange: (Int) -> Unit) {
    val searchEntry = SettingsSearchIndex.entryFor("video.dialogue-boost")
    val flash = LocalFlashingSetting.current
    val isFlashing = searchEntry != null && flash === searchEntry
    val kidsGate = LocalSettingsKidsGate.current
    val changeLevel: (Int) -> Unit = { next ->
        if (kidsGate != null) {
            kidsGate.gate(searchEntry?.key) { onLevelChange(next) }
        } else {
            onLevelChange(next)
        }
    }
    Text(
        text = stringResource(R.string.settings_dialogue_boost),
        color = KBTextHi,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .then(
                if (searchEntry != null) {
                    Modifier.bringIntoViewRequester(searchEntry.anchor)
                } else {
                    Modifier
                }
            )
            .background(
                if (isFlashing) KBAccent.copy(alpha = 0.16f) else Color.Transparent,
                KBShapeCard
            )
            .padding(top = 4.dp, bottom = 4.dp)
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SettingsPillMobile(
            label = "-",
            selected = false,
            onClick = { changeLevel((level - 1).coerceAtLeast(0)) }
        )
        Text(
            text = PlayerAudioTuning.dialogueLevelText(level),
            color = KBTextHi,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(96.dp)
        )
        SettingsPillMobile(
            label = "+",
            selected = false,
            onClick = {
                changeLevel((level + 1).coerceAtMost(PlayerAudioTuning.DIALOGUE_MAX))
            }
        )
    }
    SettingsCaptionMobile(stringResource(R.string.dialogue_boost_caption))
}

/** Which installed video app receives a title when the engine is External. */
/**
 * Cast, under the engine rows (spec: cast-sender v1).
 *
 * A ROUTE rather than an engine, which is why this is a row of its own instead
 * of a fifth pill: picking "Cast" as an engine would mean choosing it before a
 * television exists, and a launch with no receiver would have nothing to fall
 * back to. Here the viewer connects the TV once, and from then on every Play
 * loads there (see CastLauncher, ahead of the engine `when`).
 *
 * The chooser is the app's own dialog over the discovered routes rather than
 * Google's MediaRouteButton: this screen is Compose, the app has no AppCompat
 * theme for the SDK's chooser dialog, and the list is three lines of UI.
 */
@Composable
private fun CastSectionMobile() {
    val context = LocalContext.current
    val connected by CastSender.connected.collectAsStateWithLifecycle()
    val deviceName by CastSender.deviceName.collectAsStateWithLifecycle()
    val devices by CastSender.devices.collectAsStateWithLifecycle()
    var showChooser by remember { mutableStateOf(false) }

    // Discovery starts with the section and stops with it: a route callback
    // left registered keeps the Wi-Fi radio asking for cast devices on a screen
    // the viewer has left.
    LaunchedEffect(Unit) { CastSender.start(context) }
    DisposableEffect(Unit) { onDispose { CastSender.stop(context) } }

    SettingsSectionMobile(stringResource(R.string.settings_section_cast))
    SettingsNavRowMobile(
        label = if (connected) {
            stringResource(
                R.string.settings_casting_to_tv,
                deviceName ?: stringResource(R.string.settings_your_tv)
            )
        } else {
            stringResource(R.string.settings_cast_to_tv)
        },
        description = if (connected) {
            stringResource(R.string.settings_tap_to_disconnect_titles_play_on_the)
        } else {
            stringResource(R.string.settings_pick_a_device_once_then_every_play)
        },
        onClick = {
            if (connected) {
                CastSender.disconnect(context)
            } else {
                CastSender.start(context)
                showChooser = true
            }
        }
    )
    if (showChooser) {
        CastChooserMobile(
            devices = devices,
            onPick = { name ->
                CastSender.selectRoute(context, name)
                showChooser = false
            },
            onDismiss = { showChooser = false }
        )
    }
}

/**
 * The device list. Empty is a real state and says so: discovery takes a moment
 * after the row is tapped, and a dialog that just looked blank would read as a
 * broken feature rather than as a TV that has not answered yet.
 */
@Composable
private fun CastChooserMobile(
    devices: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(R.string.settings_cast_to)) {
            Text(
                text = stringResource(R.string.settings_televisions_and_speakers_on_this_network_the),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (devices.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_no_devices_yet_make_sure_the_tv),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                devices.forEach { name ->
                    KBButton(
                        label = name,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onPick(name) }
                    )
                }
            }
            KBButton(
                label = stringResource(R.string.action_done),
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
        }
    }
}

@Composable
private fun ExternalPlayerPickerMobile(
    players: List<ExternalPlayer.Installed>,
    selectedPackage: String?,
    askEachTime: Boolean,
    onPick: (ExternalPlayer.Installed) -> Unit,
    onAskEachTime: () -> Unit,
    onChooseCustom: () -> Unit,
    onDismiss: () -> Unit
) {
    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.settings_play_titles_in_which_app),
            fillHeight = true
        ) {
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                item(key = "description") {
                    Text(
                        text = stringResource(R.string.settings_every_video_player_detected_on_this_device),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                items(players, key = { it.packageName }) { player ->
                    KBButton(
                        label = player.label,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onPick(player) }
                    )
                }
                item(key = "custom") {
                    KBButton(
                        // Caps like every other button label; this one was the only
                        // button in the app drawn in sentence case.
                        label = stringResource(R.string.settings_choose_custom_app),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onChooseCustom
                    )
                }
                item(key = "ask") {
                    KBButton(
                        label = if (askEachTime) {
                            stringResource(R.string.settings_ask_every_time_on)
                        } else {
                            stringResource(R.string.settings_ask_every_time_system_chooser)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onAskEachTime
                    )
                }
            }
            KBButton(
                label = stringResource(R.string.action_done),
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
        }
    }
}

/**
 * Every app installed here, for the hand-picked choice - the way in for a player
 * the video probe cannot see. The list is the whole device, so it scrolls inside
 * a bounded height; the first row puts the probe back in charge, so the override
 * is never a one-way door.
 */
@Composable
private fun CustomPlayerPickerMobile(
    apps: List<ExternalPlayer.Installed>,
    selectedPackage: String?,
    onPick: (ExternalPlayer.Installed) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    TouchDialogHost(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.settings_pick_the_app_by_hand),
            fillHeight = true
        ) {
            Text(
                text = stringResource(R.string.settings_every_app_installed_on_this_device_including_2),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 10.dp)
            ) {
                if (selectedPackage != null) {
                    item(key = "clear") {
                        KBButton(
                            label = stringResource(R.string.settings_use_the_detected_player),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onClear
                        )
                    }
                }
                items(apps, key = { it.packageName }) { app ->
                    KBButton(
                        label = if (app.packageName == selectedPackage) {
                            stringResource(R.string.settings_app_selected, app.label)
                        } else {
                            app.label
                        },
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onPick(app) }
                    )
                }
            }
            KBButton(
                label = stringResource(R.string.action_done),
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
        }
    }
}

/**
 * The touch twin of `ui/settings/EndPanelPointRow.kt`.
 *
 * Same value, same unit (tenths of a percent) and the same two ways to reach
 * it: the quick jumps (99/98/97/95/90) and the 0.5 fine step, which is why the
 * option list and both formatters come from [AppPreferences] rather than a
 * second copy of the band. The control that differs is the chip row - a phone
 * has no D-pad to step a value with.
 *
 * Grayed out while the panel it configures is off, as on TV: a point nothing
 * opens at means nothing. The pills stay inert in that state.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EndPanelPointMobile(
    label: String,
    hint: String,
    selected: Int,
    enabled: Boolean,
    onPick: (Int) -> Unit
) {
    val dim = if (enabled) 1f else 0.35f
    Text(
        text = label,
        color = if (enabled) KBTextHi else KBTextLo,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.alpha(dim)
    ) {
        AppPreferences.END_PANEL_PERCENT_OPTIONS.forEach { percent ->
            val tenths = percent * 10
            SettingsPillMobile(
                label = stringResource(R.string.settings_percent_label, percent),
                selected = enabled && selected == tenths,
                onClick = { if (enabled) onPick(tenths) }
            )
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .padding(top = 8.dp)
            .alpha(dim)
    ) {
        SettingsPillMobile(
            label = "-0.5",
            selected = false,
            onClick = {
                if (enabled) onPick(AppPreferences.stepEndPanelPoint(selected, -1))
            }
        )
        Text(
            text = AppPreferences.endPanelPointLabel(selected),
            color = if (enabled) KBTextHi else KBTextLo,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(64.dp)
        )
        SettingsPillMobile(
            label = "+0.5",
            selected = false,
            onClick = {
                if (enabled) onPick(AppPreferences.stepEndPanelPoint(selected, 1))
            }
        )
    }
    SettingsCaptionMobile(hint)
}

/**
 * The phone Detail trailer dwell chips: the shared option list and labels from
 * [AppPreferences], greyed out while Detail autoplay is off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailTrailerDelayMobile(
    selectedMs: Long,
    enabled: Boolean,
    onPick: (Long) -> Unit
) {
    val dim = if (enabled) 1f else 0.35f
    Text(
        text = stringResource(R.string.settings_detail_trailer_delay),
        color = if (enabled) KBTextHi else KBTextLo,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.alpha(dim)
    ) {
        AppPreferences.HERO_TRAILER_DELAY_OPTIONS_MS.forEach { ms ->
            SettingsPillMobile(
                label = AppPreferences.heroTrailerDelayLabel(ms),
                selected = enabled && selectedMs == ms,
                onClick = { if (enabled) onPick(ms) }
            )
        }
    }
    SettingsCaptionMobile(
        "How long a title's page settles before its trailer starts. \"Now\" starts it " +
            "as soon as the page opens."
    )
}

/**
 * The touch twin of `ui/settings/ResumeAuthorityRow.kt`: the same labels, and
 * the same promise that the other trackers keep scrobbling.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResumeAuthorityMobile(
    selected: ResumeAuthority,
    onPick: (ResumeAuthority) -> Unit,
    connected: Set<ResumeAuthority> = ResumeAuthority.entries.toSet()
) {
    Text(
        text = stringResource(R.string.settings_resume_source),
        color = KBTextHi,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ResumeAuthority.entries.filter {
            it == ResumeAuthority.LOCAL || it in connected || it == selected
        }.forEach { authority ->
            SettingsPillMobile(
                label = authority.label,
                selected = authority == selected,
                onClick = { onPick(authority) }
            )
        }
    }
    SettingsCaptionMobile(
        "Which tracker's position Continue Watching shows when more than one knows a " +
            "title. Every linked tracker still scrobbles and gets your watched marks; " +
            "the others fill in titles this one has not seen."
    )
}

/**
 * Sync health, for a finger.
 *
 * The same `SupabaseSync` flows and the same readouts the TV pane shows: who is
 * signed in, which profile is active, when the last pull and push landed, how
 * many rows are queued, the realtime channel state, the local row counts and
 * the cleanup's last sweep. A phone has no rail for the TV pane's status dot, so
 * the rows are the whole report.
 *
 * The three actions are the TV pane's three: a full resync, the two-tap eye
 * badge clear (a badge can survive the automatic cleanup, and this is the
 * deterministic escape hatch), and COPY DIAGNOSTICS. Each sits behind its own
 * description, in the same order as on TV.
 */
@Composable
private fun SyncPaneMobile() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val lastPull by SupabaseSync.lastPullAtMs.collectAsStateWithLifecycle()
    val lastPush by SupabaseSync.lastPushAtMs.collectAsStateWithLifecycle()
    val pendingUploads by SupabaseSync.pendingOutboxCount.collectAsStateWithLifecycle()
    val realtime by SupabaseSync.realtimeStatus.collectAsStateWithLifecycle()
    val channels by SupabaseSync.realtimeChannelCount.collectAsStateWithLifecycle()
    val syncing by SupabaseSync.isSyncing.collectAsStateWithLifecycle()
    val activeProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()

    // Local row counts are read on demand and refreshed whenever a pull or push
    // completes, exactly as on TV.
    var localRows by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastPull, lastPush) {
        localRows = runCatching {
            val db = com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
                .getInstanceScoped(context)
            "watched cache ${db.watchedStatusDao().count()} \u00b7 " +
                "history ${db.watchHistoryDao().count()}"
        }.getOrNull()
    }

    val account = when (val state = authState) {
        is SupabaseSync.AuthState.SignedIn -> state.email
        is SupabaseSync.AuthState.SigningIn -> stringResource(R.string.settings_sync_signing_in)
        is SupabaseSync.AuthState.Error -> state.message
        else -> stringResource(R.string.settings_sync_signed_out)
    }
    val syncProfileName = activeProfile?.name ?: stringResource(R.string.settings_sync_no_profile)
    val syncProfileLine = if (profiles.size > 1) {
        stringResource(R.string.settings_sync_profile_with_count, syncProfileName, profiles.size)
    } else {
        syncProfileName
    }

    // Batch D: Clear Eye Badges folded into the one scoped History clear
    // surface (markers-only scope); no second divergent clear door here.
    var diagnosticsStatus by remember { mutableStateOf<String?>(null) }
    var diagnosticsBusy by remember { mutableStateOf(false) }
    // What the last FORCE FULL RESYNC press did. The button had busy feedback and
    // then nothing: a failed run was recorded as a non-fatal, logged, and the
    // label returned to idle, so a completed resync and a failed one looked the
    // same. The line comes from SupabaseSync so the TV page describes the same
    // run the same way.
    var resyncStatus by remember { mutableStateOf<String?>(null) }
    // Account deletion (release blocker spec 2026-12-11, F6): its own state so
    // the confirmation survives a sync refresh.
    var deleteOpen by remember { mutableStateOf(false) }
    var deleteEmail by remember { mutableStateOf("") }
    var deletePassword by remember { mutableStateOf("") }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteAlsoLocal by remember { mutableStateOf(false) }
    var deleteMessage by remember { mutableStateOf<String?>(null) }
    val accountDeletedText = stringResource(R.string.sync_account_deleted)
    var deleteFailed by remember { mutableStateOf(false) }
    val deleteScope = rememberCoroutineScope()

    // The sign-in form's own state. Kept here rather than in the section below
    // so a forced resync does not clear what has been typed.
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var signingIn by remember { mutableStateOf(false) }
    var confirmSignOut by remember(activeProfile?.id) { mutableStateOf(false) }
    var linkMessage by remember { mutableStateOf<String?>(null) }
    var linkFailed by remember { mutableStateOf(false) }
    LaunchedEffect(authState) {
        signingIn = authState is SupabaseSync.AuthState.SigningIn
        if (authState is SupabaseSync.AuthState.SignedIn) password = ""
    }
    LaunchedEffect(activeProfile?.id) {
        password = ""
        confirmSignOut = false
    }
    val credentialsValid = email.isNotBlank() && password.length >= 6
    val kidsProfile = activeProfile?.kidsMaxAge != null

    PaneScroll {
        // An account belongs beside sync health, not above Profiles (settings
        // reorg §10.1, Q1): the phone had no account surface in Settings at all,
        // so the pane that explains sync had nothing to sign in with.
        SettingsSectionMobile(stringResource(R.string.settings_section_account), first = true)
        // Outside the signed-in branch on purpose: a finished deletion signs the
        // device out, and the sentence that says so has to outlive the branch.
        deleteMessage?.let { line ->
            Text(
                text = line,
                color = if (deleteFailed) KBDanger else KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (kidsProfile) {
            // Kids-lock masking, unchanged (§1.5): the account controls - and
            // signing the household out of that account - are the parent's.
            SettingsCaptionMobile(
                stringResource(R.string.settings_account_controls_hidden_kids)
            )
        } else {
            when (val state = authState) {
                is SupabaseSync.AuthState.SignedIn -> {
                    Text(
                        text = stringResource(
                            R.string.sync_signed_in_as,
                            state.email.ifBlank { stringResource(R.string.sync_your_account) }
                        ),
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    SettingsCaptionMobile(
                        if (lastPull > 0L || lastPush > 0L) {
                            stringResource(
                                R.string.sync_last_sync,
                                syncRelativeTime(maxOf(lastPull, lastPush))
                            )
                        } else {
                            stringResource(R.string.sync_syncing)
                        }
                    )
                    KBButton(
                        label = if (syncing) stringResource(R.string.settings_syncing) else stringResource(R.string.sync_now),
                        enabled = !syncing,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { SupabaseSync.syncNow(context) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    KBButton(
                        label = stringResource(R.string.sync_sign_out),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (confirmSignOut) {
                                password = ""
                                confirmSignOut = false
                                SupabaseSync.signOut(context)
                            } else {
                                confirmSignOut = true
                            }
                        }
                    )
                    if (confirmSignOut) {
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { confirmSignOut = false }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    com.kennyb1201.kbstream.ui.sync.ChangePasswordControl(
                        modifier = Modifier.fillMaxWidth()
                    )
                    com.kennyb1201.kbstream.ui.sync.SyncKeyRingSettingsRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(
                                SettingsSearchIndex.entryFor("sync.keys-ring")!!.anchor
                            )
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.sync_sign_in_methods),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleSmall
                    )
                    SettingsCaptionMobile(
                        "Email + password: " + if (state.hasPassword) stringResource(R.string.sync_set) else stringResource(R.string.sync_not_set)
                    )
                    if (SupabaseSync.isGoogleConfigured()) {
                        SettingsCaptionMobile(
                            "Google: " + (state.googleEmail
                                ?: if (state.hasGoogle) "Linked" else "Not linked")
                        )
                        if (!state.hasGoogle) {
                            com.kennyb1201.kbstream.ui.sync.PhoneGoogleSignInControl(
                                label = stringResource(R.string.settings_link_google),
                                showNote = false,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        if (state.hasGoogle && state.hasPassword) {
                            KBButton(
                                label = stringResource(R.string.sync_unlink_google),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    linkMessage = null
                                    linkFailed = false
                                    deleteScope.launch {
                                        val result = SupabaseSync.unlinkGoogle(context)
                                        linkFailed = result.isFailure
                                        linkMessage = result.getOrNull()
                                            ?: result.exceptionOrNull()?.message
                                    }
                                }
                            )
                        }
                        linkMessage?.let { line ->
                            Text(
                                text = line,
                                color = if (linkFailed) KBDanger else KBTextLo,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    com.kennyb1201.kbstream.ui.sync.TvPairCodeEntryControl(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    // Deletion, not disconnect. Offered where signing out is,
                    // and gated behind the password plus a typed email: a
                    // deliberate act cannot be a stray tap.
                    if (!deleteOpen) {
                        SettingsCaptionMobile(
                            stringResource(R.string.settings_delete_account_caption)
                        )
                        KBButton(
                            label = stringResource(R.string.sync_delete_account_button),
                            danger = true,
                            enabled = !deleteBusy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                deleteEmail = ""
                                deletePassword = ""
                                deleteMessage = null
                                deleteOpen = true
                            }
                        )
                    } else {
                        SettingsCaptionMobile(
                            stringResource(
                                R.string.settings_delete_account_type_confirm,
                                state.email
                            )
                        )
                        KBTextField(
                            value = deleteEmail,
                            onValueChange = { deleteEmail = it },
                            placeholder = stringResource(
                                R.string.sync_confirm_email_placeholder,
                                state.email
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        KBSecretField(
                            value = deletePassword,
                            onValueChange = { deletePassword = it },
                            placeholder = stringResource(R.string.password_placeholder),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        KBButton(
                            label = if (deleteAlsoLocal) {
                                stringResource(R.string.sync_delete_also_local_on)
                            } else {
                                stringResource(R.string.sync_delete_also_local_off)
                            },
                            enabled = !deleteBusy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { deleteAlsoLocal = !deleteAlsoLocal }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        KBButton(
                            label = if (deleteBusy) stringResource(R.string.sync_deleting) else stringResource(R.string.sync_delete_forever),
                            danger = true,
                            enabled = !deleteBusy &&
                                deletePassword.isNotBlank() &&
                                deleteEmail.trim().equals(state.email, ignoreCase = true),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                deleteBusy = true
                                deleteMessage = null
                                deleteFailed = false
                                deleteScope.launch {
                                    when (
                                        val result = SupabaseSync.deleteAccount(
                                            context,
                                            deletePassword,
                                            deleteAlsoLocal
                                        )
                                    ) {
                                        is SupabaseSync.DeleteAccountResult.Deleted -> {
                                            deleteMessage = accountDeletedText
                                            deleteFailed = false
                                            deleteOpen = false
                                        }
                                        is SupabaseSync.DeleteAccountResult.Failed -> {
                                            deleteMessage = result.message
                                            deleteFailed = true
                                        }
                                    }
                                    deletePassword = ""
                                    deleteBusy = false
                                }
                            }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            enabled = !deleteBusy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                deleteOpen = false
                                deletePassword = ""
                                deleteMessage = null
                            }
                        )
                    }
                }

                else -> {
                    if (state is SupabaseSync.AuthState.Error) {
                        SettingsCaptionMobile(state.message)
                    }
                    com.kennyb1201.kbstream.ui.sync.PhoneGoogleSignInControl(
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (SupabaseSync.isGoogleConfigured()) {
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    KBTextField(
                        value = email,
                        onValueChange = { email = it },
                        placeholder = stringResource(R.string.email_placeholder),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    // Masked with a reveal chip, like every key field here: the
                    // value can be checked before the press.
                    KBSecretField(
                        value = password,
                        onValueChange = { password = it },
                        placeholder = stringResource(R.string.sync_password_hint),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KBButton(
                            label = if (signingIn) stringResource(R.string.sync_signing_in) else stringResource(R.string.sync_sign_in),
                            enabled = !signingIn && credentialsValid,
                            modifier = Modifier.weight(1f),
                            onClick = { SupabaseSync.signIn(context, email, password) }
                        )
                        KBButton(
                            label = stringResource(R.string.sync_create_account),
                            enabled = !signingIn && credentialsValid,
                            modifier = Modifier.weight(1f),
                            onClick = { SupabaseSync.signUp(context, email, password) }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    com.kennyb1201.kbstream.ui.sync.ForgotPasswordControl(
                        email = email,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    com.kennyb1201.kbstream.ui.sync.EmailOtpControl(
                        email = email,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SettingsCaptionMobile(
                        stringResource(R.string.sync_account_footer)
                    )
                }
            }
        }

        SettingsSectionMobile(
            stringResource(R.string.settings_sync_health),
            modifier = Modifier.bringIntoViewRequester(
                SettingsSearchIndex.entryFor("section.sync-health")!!.anchor
            )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KBShapePanel)
                .background(KBPlateSurface, KBShapePanel)
                .border(1.dp, KBHairline, KBShapePanel)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
        SyncStatRowMobile(stringResource(R.string.settings_sync_account), account)
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_profile),
            syncProfileLine
        )
        SyncStatRowMobile(stringResource(R.string.settings_sync_last_pull), syncRelativeTime(lastPull))
        SyncStatRowMobile(stringResource(R.string.settings_sync_last_push), syncRelativeTime(lastPush))
        // The automatic push's two halves, under the number that says it never
        // happened (spec 2026-11-14, F3). Both are durable: after a force-stop
        // and reopen they still answer, which is when a viewer looks.
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_backfill),
            SupabaseSync.backfillDiagnostics(context)
        )
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_flush_loop),
            SupabaseSync.flushLoopDiagnostics(context)
        )
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_pending_uploads),
            if (pendingUploads == 0) {
                stringResource(R.string.settings_sync_none_everything_uploaded)
            } else {
                stringResource(R.string.settings_sync_pending_rows, pendingUploads)
            }
        )
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_realtime),
            stringResource(R.string.settings_sync_realtime_status, realtime, channels)
        )
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_local_data),
            localRows ?: stringResource(R.string.settings_sync_reading)
        )
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_cleanup),
            SupabaseSync.poisonSweepStatus(context)
        )
        // F9: the encryption the saved sign-ins actually got, and the warning
        // when it was not the encrypted store.
        SyncStatRowMobile(
            stringResource(R.string.settings_sync_token_store),
            com.kennyb1201.kbstream.data.security.SecureTokenStore.healthWord()
        )
        if (com.kennyb1201.kbstream.data.security.SecureTokenStore.isFallingBack()) {
            // Plain keeps the sign-in across a restart; memory only does not.
            val plain = !com.kennyb1201.kbstream.data.security.SecureTokenStore
                .healthWord()
                .startsWith("session-only")
            SettingsCaptionMobile(
                if (plain) {
                    stringResource(R.string.settings_this_device_couldnt_build_the_token_key)
                } else {
                    stringResource(R.string.settings_this_device_couldnt_build_the_token_key_2)
                }
            )
        }
        }

        SettingsSectionMobile(stringResource(R.string.settings_section_actions))
        KBButton(
            label = if (syncing) stringResource(R.string.settings_syncing) else stringResource(R.string.settings_force_full_resync),
            enabled = !syncing,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                resyncStatus = null
                SupabaseSync.forceFullResync(context) { outcome -> resyncStatus = outcome }
            }
        )
        SettingsCaptionMobile(
            stringResource(R.string.settings_uploads_pending_changes_then_pulls_the_accounts)
        )
        resyncStatus?.let { outcome ->
            Text(
                text = outcome,
                color = when {
                    outcome.startsWith(SupabaseSync.RESYNC_FAILED) -> KBDanger
                    outcome.startsWith(stringResource(R.string.settings_resync_skipped)) -> KBTextLo
                    else -> KBAccentText
                },
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .padding(top = 4.dp, start = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Spacer(modifier = Modifier.height(10.dp))
        KBButton(
            label = stringResource(R.string.settings_copy_diagnostics),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (diagnosticsBusy) return@KBButton
                diagnosticsBusy = true
                scope.launch {
                    runCatchingCancellable {
                        // The same one press path as the TV page, so neither can
                        // report a copy the clipboard refused.
                        diagnosticsStatus = com.kennyb1201.kbstream.data.reporting.Diagnostics
                            .press(context)
                    }.onFailure {
                        diagnosticsStatus = "failed: ${it.message}"
                    }
                    diagnosticsBusy = false
                }
            }
        )
        SettingsCaptionMobile(
            diagnosticsStatus
                ?: stringResource(R.string.settings_diagnostics_caption),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )

        Spacer(modifier = Modifier.height(10.dp))
        // F5: a real opt-out, taking effect on the next start.
        var crashReportsOn by remember {
            mutableStateOf(com.kennyb1201.kbstream.data.reporting.CrashReportPrefs.enabled(context))
        }
        KBButton(
            label = if (crashReportsOn) {
                stringResource(R.string.settings_send_crash_reports_on)
            } else {
                stringResource(R.string.settings_send_crash_reports_off)
            },
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                crashReportsOn = !crashReportsOn
                com.kennyb1201.kbstream.data.reporting.CrashReportPrefs.setEnabled(
                    context,
                    crashReportsOn
                )
            }
        )
        SettingsCaptionMobile(
            stringResource(R.string.settings_crash_reports_and_a_10_sample_of)
        )

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.settings_pull_timestamps_update_when_remote_changes_are),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

/** One sync readout: the label keeps its width, the value takes the rest. */
@Composable
private fun SyncStatRowMobile(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(KBHairline)
    )
    }
}

@Composable
private fun AboutPaneMobile() {
    val context = LocalContext.current
    val profileRowKey = rememberProfileRowKey()
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    val changelog by AppUpdater.latestChangelog.collectAsStateWithLifecycle()

    val label = when (val s = state) {
        is AppUpdater.UpdateState.Available ->
            stringResource(R.string.settings_update_available, s.versionName)
        is AppUpdater.UpdateState.Downloading ->
            stringResource(R.string.settings_update_downloading, s.percent)
        is AppUpdater.UpdateState.ReadyToInstall ->
            if (s.waitingForIdle) stringResource(R.string.settings_update_ready_idle)
            else stringResource(R.string.settings_update_ready_installing)
        is AppUpdater.UpdateState.Checking -> stringResource(R.string.settings_update_checking)
        is AppUpdater.UpdateState.Updated ->
            stringResource(R.string.settings_update_updated, s.versionName)
        is AppUpdater.UpdateState.Failed -> stringResource(R.string.settings_update_failed)
        AppUpdater.UpdateState.UpToDate -> stringResource(R.string.settings_update_up_to_date)
        AppUpdater.UpdateState.Idle -> stringResource(R.string.settings_update_check)
    }
    val description = when (val s = state) {
        is AppUpdater.UpdateState.Available ->
            stringResource(R.string.settings_update_available_description, s.versionName)
        is AppUpdater.UpdateState.Downloading ->
            stringResource(R.string.settings_fetching_the_new_apk_the_app_relaunches)
        is AppUpdater.UpdateState.ReadyToInstall ->
            if (s.waitingForIdle) {
                stringResource(R.string.settings_update_downloaded_background_phone)
            } else {
                stringResource(R.string.settings_update_handing)
            }
        is AppUpdater.UpdateState.Updated -> stringResource(R.string.settings_update_new_build)
        is AppUpdater.UpdateState.Failed -> s.message
        else -> stringResource(R.string.settings_update_published)
    }

    PaneScroll {
        SettingsSectionMobile(stringResource(R.string.settings_section_version), first = true)
        // A plain plate, not a card: this is read, never pressed (the TV About
        // pane makes the same choice for the same reason).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KBShapePanel)
                .background(KBPlateSurface, KBShapePanel)
                .border(1.dp, KBHairline, KBShapePanel)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            SettingsCaptionMobile("VERSION")
            Text(
                text = stringResource(R.string.settings_kbstream_version, BuildConfig.VERSION_NAME),
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        // Each build gets the updater it can actually run: a Play install is
        // updated by Play (the manifest overlay strips its own install
        // permission, so the GitHub-release offer would be a dead end), and
        // every sideloaded install by the release feed. Two flows with
        // different state, so two rows rather than one branched row.
        var allowMeteredGuide by remember(profileRowKey) {
            mutableStateOf(AppPreferences.getAllowMeteredGuideUpdates(context))
        }
        SettingsToggleMobile(
            label = stringResource(R.string.settings_guide_refresh_metered),
            description = stringResource(R.string.settings_guide_refresh_metered_desc),
            checked = allowMeteredGuide,
            onChange = { enabled ->
                allowMeteredGuide = enabled
                AppPreferences.setAllowMeteredGuideUpdates(context, enabled)
                com.kennyb1201.kbstream.data.iptv.EpgRefreshScheduler.schedule(context)
            }
        )
        var allowMeteredUpdates by remember(profileRowKey) {
            mutableStateOf(AppPreferences.getAllowMeteredUpdates(context))
        }
        SettingsToggleMobile(
            label = stringResource(R.string.settings_app_update_metered),
            description = stringResource(R.string.settings_app_update_metered_desc),
            checked = allowMeteredUpdates,
            onChange = { enabled ->
                allowMeteredUpdates = enabled
                AppPreferences.setAllowMeteredUpdates(context, enabled)
            }
        )
        if (BuildConfig.PLAY_BUILD) {
            Spacer(modifier = Modifier.height(10.dp))
            PlayUpdateCardMobile()
        } else if (!BuildConfig.DEBUG) {
            Spacer(modifier = Modifier.height(10.dp))
            KBCard(
                onClick = {
                    when (val s = state) {
                        is AppUpdater.UpdateState.Available ->
                            AppUpdater.downloadAndInstall(context, s)

                        // A press on a staged download installs it now, not
                        // when the box goes idle: the idle gate is for installs
                        // nobody asked for (spec 2026-12-08).
                        is AppUpdater.UpdateState.ReadyToInstall ->
                            if (!AppUpdater.installStagedNow(context)) {
                                AppUpdater.installApk(context, s.apkFile)
                            }

                        is AppUpdater.UpdateState.Downloading,
                        is AppUpdater.UpdateState.Checking,
                        is AppUpdater.UpdateState.Updated -> Unit

                        else -> AppUpdater.checkForUpdate(context)
                    }
                },
                shape = KBShapeRow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        text = label,
                        color = if (state is AppUpdater.UpdateState.Available) KBAccentText else KBTextHi,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = description,
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    // The offer's notes AND the ones carried across a landed
                    // install (see AppUpdater.UpdateState.Updated): the
                    // confirmation is the only place the changelog of the build
                    // that just arrived can still be read.
                    when (val s = state) {
                        is AppUpdater.UpdateState.Available -> s.notes
                        is AppUpdater.UpdateState.Updated -> s.notes
                        else -> ""
                    }
                        .takeIf { it.isNotBlank() }
                        ?.let { notes ->
                            Text(
                                text = notes,
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                }
            }
        }

        if (changelog.isNotBlank()) {
            SettingsSectionMobile(stringResource(R.string.settings_section_what_changed))
            SettingsCaptionMobile(changelog)
        }

        SettingsSectionMobile(stringResource(R.string.settings_section_data_sources))
        // The same two marks the TV's About plate draws, from the shared res
        // tree: TMDB's terms require its logo beside the notice, and the phone
        // pane carried the sentences alone until the credits audit
        // (2026-11-24) - which is also why both lines now read the TV's
        // constants instead of their own literals. The phone's Simkl line had
        // already grown a trailing full stop the TV's did not.
        AttributionRowMobile(
            mark = R.drawable.ic_tmdb_attribution,
            // The drawable's own declared size, to the dp, exactly as the TV
            // pane draws it: TMDB's terms forbid changing the mark's aspect
            // ratio, so nothing here scales it.
            markWidth = 154.dp,
            markHeight = 20.dp,
            text = com.kennyb1201.kbstream.data.tmdb.TMDB_ATTRIBUTION_NOTICE
        )
        AttributionRowMobile(
            mark = R.drawable.ic_simkl_mark,
            markWidth = 20.dp,
            markHeight = 20.dp,
            text = com.kennyb1201.kbstream.data.simkl.SIMKL_DATA_CREDIT
        )
        // Trakt's notice is a sentence, not a mark - see the constant.
        SettingsCaptionMobile(
            com.kennyb1201.kbstream.data.trakt.TRAKT_ATTRIBUTION_NOTICE
        )

        // The credit the pane ends on, exactly as the TV About pane does:
        // centred because it is about the app's author rather than the install,
        // and read-only like every other line in this pane.
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.settings_made_with_by_kenny_b),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * The Play build's update row.
 *
 * Same shape as the sideloaded row above, different source: Play owns the
 * download and the install, so the only action here is asking it to start and
 * then to finish. A flexible download keeps running in the background and the
 * viewer keeps watching, which is why this row is informational while it runs
 * instead of holding a button open.
 */
@Composable
private fun PlayUpdateCardMobile() {
    val context = LocalContext.current
    val state by PlayUpdater.state.collectAsStateWithLifecycle()

    // Ask when the row appears, not at app start: the answer is shown here and
    // nowhere else on a phone, and Play answers from its local cache.
    LaunchedEffect(Unit) { PlayUpdater.checkForUpdate(context) }

    val label = when (val s = state) {
        is PlayUpdater.UpdateState.Available -> stringResource(R.string.settings_update_available_tap_to_update)
        is PlayUpdater.UpdateState.Downloading ->
            if (s.percent >= 0) {
                stringResource(R.string.settings_update_downloading, s.percent)
            } else {
                stringResource(R.string.settings_downloading_update)
            }
        is PlayUpdater.UpdateState.ReadyToInstall -> stringResource(R.string.settings_update_ready_restart_to_finish)
        PlayUpdater.UpdateState.Checking -> stringResource(R.string.settings_update_checking)
        is PlayUpdater.UpdateState.Failed -> stringResource(R.string.settings_update_failed)
        PlayUpdater.UpdateState.UpToDate -> stringResource(R.string.settings_update_up_to_date)
        PlayUpdater.UpdateState.Idle -> stringResource(R.string.settings_update_check)
    }
    val description = when (val s = state) {
        is PlayUpdater.UpdateState.Available ->
            stringResource(R.string.settings_play_downloads_it_in_the_background_you)
        is PlayUpdater.UpdateState.Downloading ->
            stringResource(R.string.settings_play_is_fetching_the_new_build_it)
        is PlayUpdater.UpdateState.ReadyToInstall ->
            stringResource(R.string.settings_play_update_tap_install)
        is PlayUpdater.UpdateState.Failed -> s.message
        else -> stringResource(R.string.settings_play_update_store_only)
    }

    KBCard(
        onClick = {
            when (state) {
                is PlayUpdater.UpdateState.Available -> PlayUpdater.startUpdate(context)
                // A door to the same prompt the shell draws everywhere else,
                // never a direct completeUpdate(): a tap on an informational
                // row used to restart the app with nothing said first.
                is PlayUpdater.UpdateState.ReadyToInstall -> PlayUpdater.requestPrompt()
                is PlayUpdater.UpdateState.Checking,
                is PlayUpdater.UpdateState.Downloading -> Unit
                else -> PlayUpdater.checkForUpdate(context)
            }
        },
        shape = KBShapeRow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = label,
                color = if (state is PlayUpdater.UpdateState.Available) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = description,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/**
 * A settings toggle whose key is a SYNCED pref: reads go through the sync
 * revision so a flip on another box moves this control, and writes go straight
 * through to the store exactly as the TV row's do.
 */
@Composable
private fun SyncedToggleMobile(
    label: String,
    description: String,
    get: (android.content.Context) -> Boolean,
    set: (android.content.Context, Boolean) -> Unit,
    /**
     * Runs after the preference is written, for a switch that also has work to
     * arm (the TorBox library sync). Kept off [set] so the pref write stays the
     * same method reference the TV pane's own key contract compares against.
     */
    onChanged: ((android.content.Context, Boolean) -> Unit)? = null,
    /**
     * Runs INSTEAD of turning the switch off, handed the `proceed` that really
     * disables it. A switch that gives the viewer something to decide first
     * (the TorBox sync's "also remove the titles it added?") must not move
     * before that answer: flipping it and then asking is a state they cannot
     * undo from the question itself.
     */
    beforeDisable: ((proceed: () -> Unit) -> Unit)? = null,
    /** See [SettingsToggleMobile]'s `searchKey` (settings reorg §15.2.5). */
    searchKey: String? = null
) {
    val context = LocalContext.current
    val revision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    var checked by remember(revision) { mutableStateOf(get(context)) }
    SettingsToggleMobile(
        label = label,
        description = description,
        searchKey = searchKey,
        checked = checked,
        onChange = { enabled ->
            if (!enabled && beforeDisable != null) {
                beforeDisable.invoke {
                    checked = false
                    set(context, false)
                    onChanged?.invoke(context, false)
                }
            } else {
                checked = enabled
                set(context, enabled)
                onChanged?.invoke(context, enabled)
            }
        }
    )
}

/**
 * One API-key card: the field, PASTE, SAVE, and - when the key has a probe -
 * VERIFY with the answer the probe gave.
 */
@Composable
private fun KeyCardMobile(
    title: String,
    description: String,
    placeholder: String,
    loadedValue: String,
    onSave: (String) -> Unit,
    savedDescription: String,
    verify: (suspend () -> Pair<String?, String?>)? = null,
    savedHint: String? = null,
    // Whether THIS device already verified the key it is showing. The answer
    // used to live only in this card's own state, so leaving Settings put the
    // row back to "Not verified yet." (see AppPreferences.isTorboxVerified).
    alreadyVerified: Boolean = false,
    // Called with the probe's verdict, so the caller can remember it - the card
    // itself has nowhere to keep it: this composable dies with the screen.
    onVerifyFinished: (Boolean) -> Unit = {},
    // TorBox only: draws the /user/me account status line under the key row.
    torboxAccountStatus: Boolean = false,
    // B5: view-only field (kids profile): no edit, paste, clear or save.
    readOnly: Boolean = false
) {
    val scope = rememberCoroutineScope()
    // Seeded from the caller's stored value and re-seeded when THAT changes: the
    // caller passes the active profile's own key, so a profile switch must not
    // leave the previous profile's key in the field, and a key pushed in from
    // another device must show up here rather than behind an unsaved edit of the
    // old one. `remember(loadedValue)` is the whole rule; a save writes the same
    // string back, so it does not re-seed anything.
    var value by remember(loadedValue) { mutableStateOf(loadedValue) }
    var saved by remember(loadedValue) { mutableStateOf(loadedValue.isNotBlank()) }
    // The last value that really saved (follow-up 4, 2026-12-15): a refused
    // save puts the field back to THIS, not to whatever the caller passed last
    // time it recomposed.
    var stored by remember(loadedValue) { mutableStateOf(loadedValue) }
    // Why the last save was refused, or null. Shown under the buttons.
    var refused by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }
    // Phone key reveal (Trackers H3): parent PIN every time, remask on background.
    var revealed by remember { mutableStateOf(false) }
    var revealPrompt by remember { mutableStateOf(false) }
    var revealPin by remember { mutableStateOf("") }
    var revealError by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val revealProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val hasParentPin = com.kennyb1201.kbstream.data.sync.KidsTimeGuard.hasParentPin()
    val hasProfilePin = revealProfile?.let { profile ->
        !profile.guest && !profile.pinHash.isNullOrBlank()
    } == true
    fun verifyRevealPin(entered: String): Boolean =
        com.kennyb1201.kbstream.data.sync.KidsTimeGuard.verifyParentPin(entered) ||
            (hasProfilePin && revealProfile != null && ProfileManager.verifyPin(revealProfile!!, entered))
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        revealed = false
        revealPrompt = false
        revealPin = ""
        revealError = false
        confirmClear = false
    }
    // A profile switch or key sync changes loadedValue; never carry an
    // unlocked reveal across it.
    LaunchedEffect(loadedValue) {
        revealed = false
        revealPrompt = false
        revealPin = ""
        revealError = false
        confirmClear = false
    }
    fun toggleReveal() {
        if (revealed) {
            revealed = false
            return
        }
        if (!hasParentPin && !hasProfilePin) return
        revealPin = ""
        revealError = false
        revealPrompt = true
    }
    var verifyResult by remember(loadedValue) {
        mutableStateOf<Pair<String?, String?>?>(
            if (alreadyVerified) TORBOX_VERIFIED_MARKER to null else null
        )
    }

    fun save() {
        if (readOnly) return
        // An absurd value - a pasted report (spaces, line breaks) or text far
        // longer than any key - is refused with the reason, and the field goes
        // back to the key already on record (follow-up 4, 2026-12-15).
        val refusal = apiKeyValueRejection(value)
        if (refusal != null) {
            refused = refusal
            value = stored
            saved = stored.isNotBlank()
            return
        }
        refused = null
        revealed = false
        val changed = value.trim() != stored
        onSave(value.trim())
        value = value.trim()
        stored = value
        saved = value.isNotBlank()
        // Saving the SAME key keeps its verdict (the store keeps the record too);
        // a changed key starts over, and the store forgets the old answer in the
        // setter. Nulling unconditionally put the row back to "Not verified yet."
        // on a save that changed nothing.
        verifyResult =
            if (!changed && alreadyVerified) TORBOX_VERIFIED_MARKER to null else null
    }

    // Clear (follow-up 4, 2026-12-15): writes a blank value through the same
    // save path every card uses, so the key is forgotten in the store and
    // pushed to the other device. The field keeps no copy.
    fun clear() {
        if (readOnly) return
        refused = null
        onSave("")
        value = ""
        stored = ""
        saved = false
        verifyResult = null
        revealed = false
        confirmClear = false
    }

    Column(modifier = Modifier.padding(bottom = 14.dp)) {
        Text(
            text = title,
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = description,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
        ) {
            KBTextField(
                value = value,
                onValueChange = {
                    if (!readOnly) {
                        value = it
                        saved = false
                    }
                },
                placeholder = placeholder,
                visualTransformation = if (revealed) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                modifier = Modifier.weight(1f),
                semanticsLabel = title,
                onDone = { if (!readOnly) save() },
                readOnly = readOnly
            )
            if (!readOnly) {
                Spacer(modifier = Modifier.padding(start = 8.dp))
                KBPasteChip(onPaste = {
                    value = it.trim()
                    revealed = false
                    save()
                })
            }
        }
        if (revealPrompt) {
            Column(modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    text = stringResource(R.string.settings_reveal_parent_pin_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                KBTextField(
                    value = revealPin,
                    onValueChange = {
                        revealPin = it
                        revealError = false
                    },
                    placeholder = stringResource(R.string.profile_edit_parent_pin_label),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    onDone = {
                        if (verifyRevealPin(revealPin.trim())) {
                            revealed = true
                            revealPrompt = false
                            revealPin = ""
                        } else {
                            revealError = true
                        }
                    }
                )
                if (revealError) {
                    Text(
                        text = stringResource(R.string.settings_reveal_wrong_pin),
                        color = KBDangerHi,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KBButton(
                        label = stringResource(R.string.simkl_unlock),
                        onClick = {
                            if (verifyRevealPin(revealPin.trim())) {
                                revealed = true
                                revealPrompt = false
                                revealPin = ""
                            } else {
                                revealError = true
                            }
                        }
                    )
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        onClick = {
                            revealPrompt = false
                            revealPin = ""
                            revealError = false
                        }
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp)
        ) {
            if (!readOnly) {
                KBButton(
                    label = stringResource(R.string.action_save),
                    enabled = value.isNotBlank() && !saved,
                    onClick = { save() }
                )
                KBButton(
                    label = stringResource(R.string.addons_clear),
                    enabled = saved || value.isNotBlank(),
                    onClick = { confirmClear = true }
                )
                if ((stored.isNotBlank() || value.isNotBlank()) && (hasParentPin || hasProfilePin)) {
                    KBButton(
                        label = stringResource(R.string.settings_show),
                        onClick = { toggleReveal() }
                    )
                }
            }
            if (saved) {
                Text(
                    text = stringResource(R.string.public_lists_saved),
                                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (confirmClear) {
            Column(modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    text = stringResource(R.string.settings_clear_key_confirm_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.addons_clear),
                        danger = true,
                        onClick = { clear() }
                    )
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        onClick = { confirmClear = false }
                    )
                }
            }
        }
        val refusedText = refused
        if (refusedText != null) {
            Text(
                text = refusedText,
                color = KBDangerHi,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        if (saved) {
            Text(
                text = savedDescription,
                                color = KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
            if (torboxAccountStatus) {
                TorBoxAccountStatusLine(
                    key = if (saved) stored else "",
                    refreshToken = verifyResult
                )
            }
            if (verify != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Text(
                        text = when {
                            verifying -> stringResource(R.string.settings_verifying)
                            verifyResult?.first == TORBOX_VERIFIED_MARKER ->
                                stringResource(R.string.settings_verified_this_device_checked_this_key)
                            verifyResult?.first != null -> stringResource(
                                R.string.settings_status_with_result,
                                savedHint ?: stringResource(R.string.settings_connected_as),
                                verifyResult?.first.orEmpty()
                            )
                            verifyResult?.second != null -> verifyResult?.second ?: ""
                            else -> stringResource(R.string.settings_not_verified_yet)
                        },
                        color = if (verifyResult?.second != null) KBTextLo else KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    Spacer(modifier = Modifier.padding(start = 8.dp))
                    KBButton(
                        label = if (verifying) stringResource(R.string.settings_verifying_2) else stringResource(R.string.settings_verify),
                        enabled = !verifying,
                        onClick = {
                            verifying = true
                            verifyResult = null
                            scope.launch {
                                val verdict = verify.invoke()
                                onVerifyFinished(verdict.first != null)
                                verifyResult = verdict
                                verifying = false
                            }
                        }
                    )
                }
            }
        }
    }
}

/**
 * One TheTVDB credential card on the phone (follow-up 4, 2026-12-15).
 *
 * The TV pane had a key row and a subscriber-PIN row while the phone had
 * neither, so a viewer could only set them on a TV. Same setters, same
 * encrypted per-profile synced slots (SYNCED_API_KEYS), same refusal guard as
 * every other key card, and the same status lines the TV rows show:
 *  - the key card always shows the built-in app key's verdict
 *    (rememberTvdbAppKeyVerdict -> tvdbAppKeyLine), because the app key is what
 *    a blank pair uses and what a refused user key falls back to;
 *  - a saved user pair is probed the way the TV row probes it and says
 *    Checking… / Working / Rejected. Never a value, and never logged.
 */
@Composable
private fun TvdbKeyCardMobile(pin: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loadedValue =
        if (pin) AppPreferences.getTvdbPin(context) else AppPreferences.getTvdbApiKey(context)
    var value by remember(loadedValue) { mutableStateOf(loadedValue) }
    var stored by remember(loadedValue) { mutableStateOf(loadedValue) }
    var saved by remember(loadedValue) { mutableStateOf(loadedValue.isNotBlank()) }
    var refused by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    // Seeded from the store like the TV row: a pair this device already tested
    // says Working / Rejected as soon as the card appears.
    var status by remember(loadedValue) {
        mutableStateOf(
            TvdbConfig.credentials(context).let { creds ->
                if (creds.isUser) AppPreferences.tvdbVerifyStatus(context, creds.fingerprint)
                else TvdbVerifyStatus.UNCHECKED
            }
        )
    }
    // Last transport failure class for the stored pair (F3, 2026-12-15).
    var unreachableReason by remember(loadedValue) {
        mutableStateOf(
            TvdbConfig.credentials(context).let { creds ->
                if (creds.isUser) AppPreferences.tvdbUnreachableClass(context, creds.fingerprint)
                else null
            }
        )
    }
    // The app key's verdict, on the key card only - the TV card draws its line
    // inside the card for the same reason: it is what a blank or refused pair
    // falls back to. Never the value.
    val appKey: TvdbAppKeyState? = if (pin) null else rememberTvdbAppKeyVerdict()

    // Tests the pair now stored and remembers the verdict under its digest, like
    // the TV probeTvdb. Only a USER pair is probed: the app's own key needs no
    // check. Never logs or echoes a value.
    fun probeStoredPair() {
        val creds = TvdbConfig.credentials(context)
        if (!creds.isUser) {
            status = TvdbVerifyStatus.UNCHECKED
            unreachableReason = null
            return
        }
        checking = true
        status = TvdbVerifyStatus.UNCHECKED
        scope.launch {
            val probe = TvdbApiClient.probe(creds.apiKey, creds.pin)
            when (probe.result) {
                TvdbProbeResult.WORKING -> {
                    AppPreferences.markTvdbVerified(context, creds.fingerprint)
                    unreachableReason = null
                    status = TvdbVerifyStatus.WORKING
                }
                TvdbProbeResult.REJECTED -> {
                    AppPreferences.markTvdbRejected(context, creds.fingerprint)
                    unreachableReason = null
                    status = TvdbVerifyStatus.REJECTED
                }
                TvdbProbeResult.UNREACHABLE -> {
                    val reason = probe.errorClass ?: "unknown"
                    AppPreferences.markTvdbUnreachable(context, creds.fingerprint, reason)
                    unreachableReason = reason
                    status = TvdbVerifyStatus.UNCHECKED
                }
            }
            checking = false
        }
    }

    fun save() {
        val refusal = apiKeyValueRejection(value)
        if (refusal != null) {
            refused = refusal
            value = stored
            saved = stored.isNotBlank()
            return
        }
        refused = null
        val next = value.trim()
        val changed = next != stored
        if (pin) AppPreferences.setTvdbPin(context, next)
        else AppPreferences.setTvdbApiKey(context, next)
        value = next
        stored = next
        saved = next.isNotBlank()
        if (changed) {
            TvdbApiClient.forgetSession(context)
            com.kennyb1201.kbstream.work.TvdbUpdatesWorker.schedule(context)
            probeStoredPair()
        }
    }

    // Clear: writes a blank value through the same setters (so the slot is
    // forgotten in the store and pushed to the other device), drops the cached
    // TVDB session, then re-checks the pair now in use.
    fun clear() {
        refused = null
        if (pin) AppPreferences.setTvdbPin(context, "")
        else AppPreferences.setTvdbApiKey(context, "")
        value = ""
        stored = ""
        saved = false
        TvdbApiClient.forgetSession(context)
        com.kennyb1201.kbstream.work.TvdbUpdatesWorker.schedule(context)
        probeStoredPair()
    }

    Column(modifier = Modifier.padding(bottom = 14.dp)) {
        Text(
            text = if (pin) stringResource(R.string.settings_thetvdb_subscriber_pin) else stringResource(R.string.settings_thetvdb_api_key),
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = if (pin) {
                stringResource(R.string.settings_the_pin_for_your_own_thetvdb_key)
            } else {
                stringResource(R.string.settings_use_your_own_thetvdb_com_key_for)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
        ) {
            KBTextField(
                value = value,
                onValueChange = {
                    value = it
                    saved = false
                },
                placeholder = if (pin) stringResource(R.string.settings_paste_pin) else stringResource(R.string.settings_paste_key),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f),
                onDone = { save() }
            )
            Spacer(modifier = Modifier.padding(start = 8.dp))
            KBPasteChip(onPaste = {
                value = it.trim()
                save()
            })
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp)
        ) {
            KBButton(
                label = stringResource(R.string.action_save),
                enabled = value.isNotBlank() && (!saved || value.trim() != stored),
                onClick = { save() }
            )
            KBButton(
                label = stringResource(R.string.addons_clear),
                enabled = stored.isNotBlank() || value.isNotBlank(),
                onClick = { clear() }
            )
            if (saved) {
                Text(
                    text = stringResource(R.string.public_lists_saved),
                                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        val refusedText = refused
        if (refusedText != null) {
            Text(
                text = refusedText,
                color = KBDangerHi,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        val statusLine = when {
            checking -> stringResource(R.string.settings_checking)
            status == TvdbVerifyStatus.WORKING ->
                stringResource(R.string.settings_working_tvdb_accepted_this_key)
            status == TvdbVerifyStatus.REJECTED ->
                stringResource(R.string.settings_rejected_tvdb_refused_it_orders_use_the)
            status == TvdbVerifyStatus.UNCHECKED && unreachableReason != null ->
                tvdbUnreachableLine(unreachableReason)
            else -> null
        }
        val savedNote = if (pin) {
            stringResource(R.string.settings_saved_the_next_tvdb_read_logs_in)
        } else {
            stringResource(R.string.settings_saved_tvdb_now_uses_your_key)
        }
        if (statusLine != null) {
            Text(
                text = statusLine,
                color = if (!checking && (status == TvdbVerifyStatus.REJECTED ||
                        (status == TvdbVerifyStatus.UNCHECKED && unreachableReason != null)))
                    KBTextLo else KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        } else if (saved) {
            Text(
                text = savedNote,
                                color = KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        if (appKey != null) {
            Text(
                text = tvdbAppKeyLine(appKey),
                color = if (appKey == TvdbAppKeyState.WORKING) KBAccentText else KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

