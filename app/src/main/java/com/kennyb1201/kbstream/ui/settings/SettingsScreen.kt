package com.kennyb1201.kbstream.ui.settings

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Build
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlin.reflect.KProperty
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.debrid.CloudMatch
import com.kennyb1201.kbstream.data.debrid.TORBOX_VERIFIED_MARKER
import com.kennyb1201.kbstream.data.debrid.TorBoxCopy
import com.kennyb1201.kbstream.data.debrid.TorBoxReview
import com.kennyb1201.kbstream.data.debrid.TorBoxSyncStatus
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.domain.streamengine.AutoPlayQuality
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.settings.apiKeyValueRejection
import com.kennyb1201.kbstream.data.tvdb.TvdbApiClient
import com.kennyb1201.kbstream.data.tvdb.TvdbAppKeyState
import com.kennyb1201.kbstream.data.tvdb.TvdbConfig
import com.kennyb1201.kbstream.data.tvdb.TvdbProbeResult
import com.kennyb1201.kbstream.data.tvdb.TvdbVerifyStatus
import com.kennyb1201.kbstream.data.tvdb.tvdbAppKeyLine
import com.kennyb1201.kbstream.data.tvdb.tvdbUnreachableLine
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.HomeExpandDelay
import com.kennyb1201.kbstream.ui.home.HomeLayout
import com.kennyb1201.kbstream.ui.home.HomeScreensaver
import com.kennyb1201.kbstream.ui.home.HomeViewModel
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import com.kennyb1201.kbstream.ui.home.screensaverCleanSlides
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.update.AppUpdater
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.data.backup.BackupManager
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudStore
import com.kennyb1201.kbstream.data.debrid.torboxSyncStatusLine
import com.kennyb1201.kbstream.data.player.ExternalPlayer
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.data.badges.StreamBadgeEngine
import com.kennyb1201.kbstream.data.simkl.SIMKL_DATA_CREDIT
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.data.trakt.TRAKT_ATTRIBUTION_NOTICE
import com.kennyb1201.kbstream.data.tmdb.TMDB_ATTRIBUTION_NOTICE
import com.kennyb1201.kbstream.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.components.GlideRowRegistry
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBChoiceChip
import com.kennyb1201.kbstream.ui.components.LocalGlideRowRegistry
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBPasteChip
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.components.KB_EASE
import com.kennyb1201.kbstream.ui.components.KB_PANEL_ENTER_MS
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.library.LibraryFilterChip
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.player.NightStrength
import com.kennyb1201.kbstream.ui.player.PlayerAudioTuning
import com.kennyb1201.kbstream.ui.player.PlayerHdrDim
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import com.kennyb1201.kbstream.ui.player.PlayerTrackBridge
import com.kennyb1201.kbstream.ui.player.segmentNoun
import com.kennyb1201.kbstream.ui.player.SubtitleModeRules
import com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle
import com.kennyb1201.kbstream.ui.player.FrameRateDiagnostics
import com.kennyb1201.kbstream.ui.player.FrameRateMatch
import com.kennyb1201.kbstream.ui.player.displayReport
import com.kennyb1201.kbstream.ui.theme.CUSTOM_ACCENT_INDEX
import com.kennyb1201.kbstream.ui.theme.DEFAULT_ACCENT_INDEX
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentFocus
import com.kennyb1201.kbstream.ui.theme.KBAccentPalette
import com.kennyb1201.kbstream.ui.theme.KBIconSize
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KB_ACCENT_TEXT_MIN_CONTRAST
import com.kennyb1201.kbstream.ui.theme.minContrastAgainstSurfaces
import com.kennyb1201.kbstream.ui.theme.readableAccentShade
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBPlateSurface
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSelectedFill
import com.kennyb1201.kbstream.ui.theme.kbDynamicColorState
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.argbFromHsv
import com.kennyb1201.kbstream.ui.theme.customAccentColorOrNull
import com.kennyb1201.kbstream.ui.theme.customAccentHexText
import com.kennyb1201.kbstream.ui.theme.hsvFromArgb
import com.kennyb1201.kbstream.ui.theme.kbCustomAccentState
import com.kennyb1201.kbstream.ui.theme.refreshThemeMirrors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import com.kennyb1201.kbstream.data.runCatchingCancellable

// ── Settings IA: left nav rail + right content pane ─────────────
// The old single-scroll screen stacked 7 sections ~10 screens tall on a
// TV. Two panes now: a narrow D-pad-friendly rail on the left jumps
// straight to a section; the right pane shows one section at a time.
/**
 * Rail grouping.
 *
 * Ten flat rows told the user nothing about which entries were playback and
 * which were app plumbing, and the one no one remembers (Hidden Titles) sat
 * between two unrelated ones. These headings are drawn between the clusters
 * on the rail, in this order.
 */
internal enum class SettingsGroup(val label: String, val labelRes: Int) {
    LIBRARY("Library & Sources", R.string.settings_group_library),
    PLAYBACK("Playback & Picture", R.string.settings_group_playback),
    APP("App", R.string.settings_group_app)
}

@Composable
internal fun settingsGroupLabel(group: SettingsGroup): String = stringResource(group.labelRes)

@Composable
internal fun settingsPaneLabel(pane: SettingsPane): String = stringResource(pane.labelRes)

@Composable
internal fun settingsPaneBlurb(pane: SettingsPane): String = stringResource(pane.blurbRes)

/**
 * One settings pane: its rail label, the group it sits under, and a one-line
 * blurb shown under the rail heading (and again under the pane title) so a TV
 * viewer knows what is inside before opening it.
 *
 * Declared group-major, and that ORDER is load-bearing: the rail draws a
 * group heading whenever the group changes while walking the list, so a pane
 * left in the wrong place would print its heading a second time. See
 * SettingsPaneTest.
 */
internal enum class SettingsPane(
    val label: String,
    val group: SettingsGroup,
    val blurb: String,
    val labelRes: Int,
    val blurbRes: Int,
    /** The rail's leading glyph: a scan target, not decoration. */
    val icon: ImageVector
) {
    INTEGRATIONS(
        "Integrations",
        SettingsGroup.LIBRARY,
        "Profiles, add-ons, accounts and API keys",
        R.string.settings_pane_integrations_label,
        R.string.settings_pane_integrations_blurb,
        Icons.Filled.Extension
    ),
    COLLECTIONS(
        "Collections & Catalogs",
        SettingsGroup.LIBRARY,
        "Import collections and build your own catalog rails",
        R.string.settings_pane_collections_label,
        R.string.settings_pane_collections_blurb,
        Icons.AutoMirrored.Filled.List
    ),
    HIDDEN(
        "Hidden Titles",
        SettingsGroup.LIBRARY,
        "Titles you hid from every screen",
        R.string.settings_pane_hidden_label,
        R.string.settings_pane_hidden_blurb,
        Icons.Filled.VisibilityOff
    ),
    // The other per-profile title list, declared beside the first one so the
    // LIBRARY group stays contiguous (a pane out of group order prints its
    // heading twice - see SettingsPaneTest). It lists the signals the thumbs
    // write from Detail, the poster menus and the credits panel, and it is the
    // only place every one of them can be SEEN at once.
    RATED(
        "Rated Titles",
        SettingsGroup.LIBRARY,
        "Titles you liked or disliked",
        R.string.settings_pane_rated_label,
        R.string.settings_pane_rated_blurb,
        Icons.Filled.ThumbUp
    ),
    PLAYBACK(
        "Playback",
        SettingsGroup.PLAYBACK,
        // Names the sections it owns (settings reorg §2.5): the audio tuning
        // MOVED OUT to Video & Audio, so the blurb no longer promises it, and the
        // stream-badge section moved in. Kept to the rail's one-line budget (see
        // SettingsPaneTest).
        "Auto-play, skipping, engine, Dolby Vision and stream badges",
        R.string.settings_pane_playback_label,
        R.string.settings_pane_playback_blurb,
        Icons.Filled.PlayArrow
    ),
    VIDEO(
        "Video & Audio",
        SettingsGroup.PLAYBACK,
        // What this pane actually holds (settings reorg §2.1). It used to promise
        // tunneling to every device, including the phone, which deliberately has
        // no such row - and it did not name the audio section, which now lives
        // here. Mobile renders this same blurb, so the tunneling promise goes with
        // this one change.
        "Audio tuning, buffer, aspect ratio and picture-in-picture",
        R.string.settings_pane_video_audio_label,
        R.string.settings_pane_video_audio_blurb,
        Icons.Filled.OndemandVideo
    ),
    LANGUAGE(
        "Language",
        SettingsGroup.PLAYBACK,
        // The subtitle language row moved to the Subtitles pane (settings reorg
        // §2.2), so this pane is audio only now.
        "Preferred audio language",
        R.string.settings_pane_language_label,
        R.string.settings_pane_language_blurb,
        Icons.Filled.Language
    ),
    SUBTITLES(
        "Subtitles",
        SettingsGroup.PLAYBACK,
        // The pane gained the language row, auto-fetch and the behaviour rows it
        // used to only gesture at (settings reorg §2.3).
        "Subtitle language, fetching, mode and appearance",
        R.string.settings_pane_subtitles_label,
        R.string.settings_pane_subtitles_blurb,
        Icons.Filled.ClosedCaption
    ),
    INTERFACE(
        "Interface",
        SettingsGroup.APP,
        "Navigation, home rails, posters, theme and notifications",
        R.string.settings_pane_interface_label,
        R.string.settings_pane_interface_blurb,
        Icons.Filled.Palette
    ),
    DATA(
        "Data & Backup",
        SettingsGroup.APP,
        "Backup, restore, caches and clearing history",
        R.string.settings_pane_data_label,
        R.string.settings_pane_data_blurb,
        Icons.Filled.Storage
    ),
    SYNC(
        "Sync",
        SettingsGroup.APP,
        // The Account section and the destructive actions moved in (settings
        // reorg §2.4, Q1), which the old health-only blurb did not mention.
        "Account, sync health, resync and diagnostics",
        R.string.settings_pane_sync_label,
        R.string.settings_pane_sync_blurb,
        Icons.Filled.Sync
    ),
    ABOUT(
        "About",
        SettingsGroup.APP,
        "Version, build and the in-app updater",
        R.string.settings_pane_about_label,
        R.string.settings_pane_about_blurb,
        Icons.Filled.Info
    );

    companion object {
        /**
         * A pane name read back from prefs, falling back to the first pane.
         *
         * Pure so the fallback is unit-tested: a name written by a build that
         * has since dropped a pane must not take out the screen the user opens
         * to fix things.
         */
        internal fun fromStored(raw: String?): SettingsPane =
            entries.firstOrNull { it.name == raw?.trim() } ?: entries.first()
    }
}

/**
 * F1: per-profile session memory for the TV Settings page. Leaving Settings
 * for Home and coming back restores the focused row on the pane the viewer
 * left, instead of always dropping them on the rail's first item. A profile
 * switch must never restore another profile's row, so the store is keyed by
 * the profile id and clears when the profile changes.
 */
internal object SettingsPlaceMemory {
    @Volatile
    private var pageProfile: String? = null

    @Volatile
    private var pagePane: String? = null

    /** F2: true while a pane row holds focus, so Back walks to the rail first. */
    @Volatile
    var focusInPane: Boolean = false

    private val lastFocused = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun enter(profile: String?, pane: String) {
        if (pageProfile != null && pageProfile != profile) lastFocused.clear()
        pageProfile = profile
        pagePane = pane
    }

    fun noteFocus(rowKey: String?) {
        focusInPane = true
        if (rowKey.isNullOrBlank()) return
        val pane = pagePane ?: return
        lastFocused["${pageProfile ?: ""}|$pane"] = rowKey
    }

    fun lastFocus(profile: String?, pane: String): String? =
        lastFocused["${profile ?: ""}|$pane"]

    fun clear() {
        lastFocused.clear()
        pageProfile = null
        pagePane = null
        focusInPane = false
    }
}

/**
 * H1: a Settings preference mirror that reads the store only when the row that
 * needs it is first composed. The Settings screen owns over a hundred of these
 * mirrors; seeding them all in the screen's own composition read every
 * preference on entry, including the panes the viewer never opened. This
 * delegate keeps the same remember key and the same snapshot state once read.
 */
private class LazySeed<T>(private val seed: () -> T) {
    private var backing: MutableState<T>? = null
    private val state: MutableState<T>
        get() = backing ?: mutableStateOf(seed()).also { backing = it }

    fun current(): T = state.value

    fun update(value: T) {
        state.value = value
    }
}

private operator fun <T> LazySeed<T>.getValue(thisRef: Any?, property: KProperty<*>): T = current()

private operator fun <T> LazySeed<T>.setValue(thisRef: Any?, property: KProperty<*>, value: T) =
    update(value)

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAddons: () -> Unit = {},
    onOpenSimkl: () -> Unit = {},
    onOpenTrakt: () -> Unit = {},
    onOpenBingeCat: () -> Unit = {},
    /**
     * Opens BingeCat's own public-lists browser - the screen the connect
     * page's BROWSE PUBLIC LISTS button opens.
     *
     * Deliberately NOT a vendor in [onOpenPublicLists]: that browser is the
     * Trakt/MDBList one, and BingeCat's is a screen of its own with its own
     * levels, its own back stack and an import instead of a like.
     */
    onOpenBingeCatPublicLists: () -> Unit = {},
    /**
     * Opens the public-lists browser for one vendor (`trakt` / `mdblist`).
     *
     * A vendor string rather than two callbacks: the surface is one screen, and
     * two callbacks would be the start of two.
     */
    onOpenPublicLists: (String) -> Unit = {},
    onOpenProfiles: () -> Unit = {},
    /** H3: opens Guide's playlist/EPG/Free TV setup panel. */
    onOpenGuideSetup: () -> Unit = {},
    /**
     * Opens the Home rail manager. The manager is the Add-ons screen's dialog
     * - it is wired to that screen's view model - so this navigates to the
     * screen that hosts it rather than drawing a second one here.
     */
    onOpenCatalogManager: () -> Unit = {},
    /** Opens the Catalog Builder: the rule-based "smart catalog" editor. */
    onOpenCatalogBuilder: () -> Unit = {},
    /** Opens the read-only Viewing stats screen (finished watches). */
    onOpenStats: () -> Unit = {},
    /** Batch H: opens the chronological History screen. */
    onOpenHistory: () -> Unit = {},
    /**
     * Opens the phone remote. Phone-only (the row lives in the phone's Settings,
     * spec 2026-11-13); on the TV this Settings page owns the pairing code
     * itself, so it never calls this.
     */
    onOpenRemote: () -> Unit = {},
    /** Opens the Year in review for one year (null = this year). */
    onOpenYearReview: (Int?) -> Unit = {},
    /**
     * Plays a file found in the viewer's TorBox cloud - straight into the player
     * when auto-select is on, the picker when it is off - or opens the title
     * itself when the file named only a name. `file` is the tapped row's own
     * identity, which the play attempts first.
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
    // The phone entry: the same pane IA and the same preference keys, drawn as
    // a grouped page with one pane pushed at a time. One branch; the TV page
    // below is unchanged (see SettingsScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        com.kennyb1201.kbstream.ui.mobile.SettingsScreenMobile(
            onBack = onBack,
            onOpenAddons = onOpenAddons,
            onOpenSimkl = onOpenSimkl,
            onOpenTrakt = onOpenTrakt,
            onOpenBingeCat = onOpenBingeCat,
            onOpenBingeCatPublicLists = onOpenBingeCatPublicLists,
            onOpenPublicLists = onOpenPublicLists,
            onOpenProfiles = onOpenProfiles,
            onOpenGuideSetup = onOpenGuideSetup,
            onOpenCatalogManager = onOpenCatalogManager,
            onOpenCatalogBuilder = onOpenCatalogBuilder,
            onOpenStats = onOpenStats,
            onOpenHistory = onOpenHistory,
            onOpenRemote = onOpenRemote,
            onOpenYearReview = onOpenYearReview,
            onOpenTorBoxFile = onOpenTorBoxFile
        )
        return
    }

    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current

    // The account's display prefs, as of the last real change to them.
    //
    // Every control below that mirrors a SYNCED key is seeded through this
    // revision, because those prefs belong to the ACCOUNT rather than to this
    // box: a toggle flipped on another TV - or a blob pulled in live - has to
    // move the control already on screen, and a bare
    // `remember { mutableStateOf(...) }` kept whatever it read when the pane
    // was first composed for as long as Settings stayed open. Keying on the
    // revision re-seeds it exactly once per real change, and nothing is lost
    // by that, because every handler writes its flip straight through to prefs
    // (the in-memory state is a mirror of the store, not a buffer for it).
    //
    // The rows that deliberately do NOT key on it are the device-local ones -
    // decoder, buffer, engine, aspect ratio, the external player, the API keys -
    // so another box's answer can never move a control that describes this one
    // (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS). Those key on the PROFILE
    // instead (rememberProfileRowKey), which is the other thing that changes
    // what they should be showing.
    val syncedRevision by com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
        .revision.collectAsStateWithLifecycle()

    // What the DEVICE-LOCAL rows below re-seed on (see rememberProfileRowKey).
    // They are bare against a push from another box on purpose; they are not
    // bare against a profile switch on THIS one, because their store is per
    // profile and a switch changes every value they mirror.
    val profileRowKey = rememberProfileRowKey()

    var bufferMode by remember(profileRowKey) {
        LazySeed { AppPreferences.getDefaultBufferMode(context) }
    }
    // Device-local, and keyed only on the profile for that reason: whether a
    // launch opens on Who's Watching describes how this screen is shared, not
    // the account (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
    var showProfilePickerOnLaunch by remember(profileRowKey) {
        LazySeed { AppPreferences.getShowProfilePicker(context) }
    }
    var subtitleSize by remember(syncedRevision) {
        LazySeed { AppPreferences.getDefaultSubtitleSize(context) }
    }
    var subtitleBg by remember(syncedRevision) {
        LazySeed { AppPreferences.getDefaultSubtitleBackground(context) }
    }
    var cleanSdh by remember(syncedRevision) {
        LazySeed { AppPreferences.getCleanSdhCaptions(context) }
    }
    var subtitlePosition by remember(syncedRevision) {
        LazySeed { AppPreferences.getDefaultSubtitlePosition(context) }
    }
    var subtitleColor by remember(syncedRevision) {
        LazySeed { AppPreferences.getDefaultSubtitleColor(context) }
    }
    var subtitleEdge by remember(syncedRevision) {
        LazySeed { AppPreferences.getDefaultSubtitleEdge(context) }
    }
    var subtitleOpacity by remember(syncedRevision) {
        LazySeed { AppPreferences.getDefaultSubtitleOpacity(context) }
    }
    var subtitleTypeface by remember(syncedRevision) {
        LazySeed { AppPreferences.getDefaultSubtitleTypeface(context) }
    }
    var subtitleFollowSystem by remember(syncedRevision) {
        LazySeed { AppPreferences.getSubtitleFollowSystem(context) }
    }
    var autoPlayNext by remember(syncedRevision) {
        LazySeed { AppPreferences.getAutoPlayNext(context) }
    }
    // Device-local and per profile (see [AppPreferences.getPrewarmNextEpisode]):
    // seeded on the profile, like the glide switch, so a profile switch cannot
    // leave the previous profile's answer on screen.
    var prewarmNext by remember(profileRowKey) {
        LazySeed { AppPreferences.getPrewarmNextEpisode(context) }
    }
    var nextEpisodePopup by remember(syncedRevision) {
        LazySeed { AppPreferences.getNextEpisodePopup(context) }
    }
    // Tenths of a percent: the point moves in 0.5 steps.
    var nextEpisodePopupPoint by remember(syncedRevision) {
        LazySeed { AppPreferences.getNextEpisodePopupPointTenths(context) }
    }
    var becauseYouWatched by remember(syncedRevision) {
        LazySeed { AppPreferences.getBecauseYouWatched(context) }
    }
    var becauseYouWatchedPoint by remember(syncedRevision) {
        LazySeed { AppPreferences.getBecauseYouWatchedPointTenths(context) }
    }
    var autoSkipIntro by remember(syncedRevision) {
        LazySeed { AppPreferences.getAutoSkipIntro(context) }
    }
    var autoSkipRecap by remember(syncedRevision) {
        LazySeed { AppPreferences.getAutoSkipRecap(context) }
    }
    var autoSkipCredits by remember(syncedRevision) {
        LazySeed { AppPreferences.getAutoSkipCredits(context) }
    }
    var autoSkipOutro by remember(syncedRevision) {
        LazySeed { AppPreferences.getAutoSkipOutro(context) }
    }
    var chapterScrubSnap by remember(syncedRevision) {
        LazySeed { AppPreferences.getChapterScrubSnap(context) }
    }
    var hiddenSkipSegments by remember(syncedRevision) {
        LazySeed { AppPreferences.getHiddenSkipSegments(context) }
    }
    val hiddenSkipCount = hiddenSkipSegments.size
    // B5: clearing the hidden list is destructive, so it takes two presses
    // (like Clear eye badges); the first arm explains what the second clears.
    var confirmClearHiddenSkip by remember(profileRowKey, syncedRevision) {
        mutableStateOf(false)
    }
    var matchFrameRate by remember(profileRowKey) {
        LazySeed { AppPreferences.getMatchFrameRate(context) }
    }
    var preferWholeFrameRate by remember(profileRowKey) {
        LazySeed { AppPreferences.getPreferWholeFrameRate(context) }
    }
    var bingeGroupPrefer by remember(syncedRevision) {
        LazySeed { AppPreferences.getBingeGroupPrefer(context) }
    }
    var bingeGroupReuse by remember(syncedRevision) {
        LazySeed { AppPreferences.getBingeGroupReuse(context) }
    }
    var bingeGroupFallback by remember(syncedRevision) {
        LazySeed { AppPreferences.getBingeGroupFallback(context) }
    }
    var stillTherePrompt by remember(syncedRevision) {
        LazySeed { AppPreferences.getStillTherePrompt(context) }
    }
    var stillThereEpisodes by remember(syncedRevision) {
        LazySeed { AppPreferences.getStillThereEpisodes(context) }
    }
    var newEpisodeNotifications by remember(syncedRevision) {
        LazySeed { AppPreferences.getNewEpisodeNotifications(context) }
    }
    var liveReminderNotifications by remember(syncedRevision) {
        LazySeed { AppPreferences.getLiveReminderNotifications(context) }
    }
    // Whether the OS will actually deliver an alert. Separate from the toggle:
    // the pref can be ON while the app's notifications are revoked in system
    // settings (or POST_NOTIFICATIONS was never granted on Android 13+), which
    // looks identical to "the feature is broken" from the couch.
    var notificationsAllowed by remember {
        mutableStateOf(
            com.kennyb1201.kbstream.data.notifications.NotificationCenter.canPost(context)
        )
    }
    // Re-read on every return, not once: the blocked-state copy tells the viewer
    // to allow notifications for the app in the system settings, and if they do
    // and come back, a `remember`-once read left that same copy claiming
    // "Blocked by the system" until the screen was left and re-entered.
    androidx.lifecycle.compose.LifecycleEventEffect(
        androidx.lifecycle.Lifecycle.Event.ON_RESUME
    ) {
        notificationsAllowed =
            com.kennyb1201.kbstream.data.notifications.NotificationCenter.canPost(context)
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        notificationsAllowed =
            com.kennyb1201.kbstream.data.notifications.NotificationCenter.canPost(context)
        // The immediate check enqueued by the enabling tap can race the grant
        // dialog and bail out as "not permitted"; now that the answer is in,
        // re-arm it so the first alert isn't delayed to the next 12h round.
        if (
            notificationsAllowed &&
            (
                AppPreferences.getNewEpisodeNotifications(context) ||
                    com.kennyb1201.kbstream.data.notifications.AirReminderStore
                        .hasAny(context)
                )
        ) {
            runCatching {
                com.kennyb1201.kbstream.work.NewEpisodeWorker.syncScheduleForPrefs(
                    context,
                    runImmediate = true
                )
            }
        }
        // Same race for reminder alerts: the arm call that ran with the toggle
        // tap may have found notifications still unauthorized.
        if (notificationsAllowed && AppPreferences.getLiveReminderNotifications(context)) {
            runCatching {
                com.kennyb1201.kbstream.work.ReminderWorker.syncSchedule(context, enabled = true)
            }
        }
    }
    var autoSelectStream by remember(profileRowKey) {
        LazySeed { AppPreferences.getAutoSelectStream(context) }
    }
    var useStreamRanker by remember(syncedRevision) {
        LazySeed { AppPreferences.getUseStreamRanker(context) }
    }
    // F1 (spec 2026-12-14): which add-ons auto-play may ask, and the row's own
    // value. Read from the pref on every open of the checklist, so a change made
    // there (or the last untick's fall back to All) shows up on the row the
    // moment the dialog closes.
    var autoplayAddonsOpen by remember(profileRowKey) { mutableStateOf(false) }
    // The row the checklist was opened from, so Back returns the D-pad there
    // (spec 2026-12-14, F1) instead of leaving it wherever the dialog window's
    // dismissal happens to hand it.
    val autoplayAddonsRowFocus = remember { FocusRequester() }
    var autoplayAddonsValue by remember(profileRowKey, syncedRevision) {
        LazySeed {
            com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.valueLabel(
                AppPreferences.autoplayAddonSelection(context)
            )
        }
    }
    var maxAutoPlayQuality by remember(profileRowKey) {
        LazySeed { AppPreferences.getMaxAutoPlayQuality(context) }
    }
    // Device-local, like the ceiling below it: the wait is about this box's
    // add-ons and this viewer's patience, not the account's
    // (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
    var autoPlayWaitSec by remember(profileRowKey) {
        LazySeed { AppPreferences.getAutoPlayWaitSec(context) }
    }
    var enableTunneling by remember(profileRowKey) {
        LazySeed { AppPreferences.getEnableTunneling(context) }
    }
    var enablePip by remember(profileRowKey) {
        LazySeed { AppPreferences.getEnablePip(context) }
    }
    // Fire TV OS doesn't support PiP for third-party apps; hide the toggle there.
    val isFireTv = android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true)
    var audioDecoder by remember(profileRowKey) {
        LazySeed { AppPreferences.getAudioDecoder(context) }
    }
    // Audio downmix / dialogue / volume: the global defaults the player's own
    // panel offers to override per show (see PlayerAudioTuning).
    var audioDownmix by remember(profileRowKey) {
        LazySeed { AppPreferences.getAudioDownmix(context) }
    }
    var audioDialogueBoost by remember(profileRowKey) {
        LazySeed { AppPreferences.getAudioDialogueBoost(context) }
    }
    var audioVolumeBoostDb by remember(profileRowKey) {
        LazySeed { AppPreferences.getAudioVolumeBoostDb(context) }
    }
    // Night Mode is the one audio tuning key that SYNCS (see
    // PrefsPayloadBuilder.SYNCED_PREF_KEYS), so its read is keyed on the sync
    // revision: flipping it on the phone has to move this row while the pane is
    // open.
    var audioNightMode by remember(syncedRevision) {
        LazySeed { AppPreferences.getAudioNightMode(context) }
    }
    var audioNightStrength by remember(syncedRevision) {
        LazySeed { AppPreferences.getAudioNightStrength(context) }
    }
    // C6: visual night is independent of audio Night Mode and defaults OFF.
    var visualNightEnabled by remember(syncedRevision) {
        LazySeed { AppPreferences.getVisualNightEnabled(context) }
    }
    var visualNightDim by remember(syncedRevision) {
        LazySeed { AppPreferences.getVisualNightDim(context) }
    }
    var visualNightWarmth by remember(syncedRevision) {
        LazySeed { AppPreferences.getVisualNightWarmth(context) }
    }
    var visualNightScheduleStart by remember(syncedRevision) {
        LazySeed { AppPreferences.getVisualNightScheduleStart(context) }
    }
    var visualNightScheduleEnd by remember(syncedRevision) {
        LazySeed { AppPreferences.getVisualNightScheduleEnd(context) }
    }
    // Decode vs passthrough: per-profile on device until Batch F's device
    // store (excluded from sync, Batch C3), like the audio decoder above.
    var audioOutput by remember(profileRowKey) {
        LazySeed { AppPreferences.getAudioOutput(context) }
    }
    var heroTrailerAutoplay by remember(syncedRevision) {
        LazySeed { AppPreferences.getHeroTrailerAutoplay(context) }
    }
    var heroTrailerMuted by remember(syncedRevision) {
        LazySeed { AppPreferences.getHeroTrailerMuted(context) }
    }
    var heroTrailerDelay by remember(syncedRevision) {
        LazySeed { AppPreferences.getHeroTrailerDelayMs(context) }
    }
    var use24hClock by remember(syncedRevision) {
        LazySeed { AppPreferences.getUse24HourClock(context) }
    }
    var resumeAuthority by remember(syncedRevision) {
        LazySeed { AppPreferences.getResumeAuthority(context) }
    }
    // The pack's OWN revision, not the broad synced one: this field is typed
    // into, and re-seeding it on every unrelated synced pref would erase a
    // half-typed URL. The engine ticks it on a local import, a local REMOVE and
    // a payload adopted from a sibling, which is exactly when the text on screen
    // stops being true - the REMOVE that left the old URL showing, and the
    // removal that lands from the other device.
    val badgePackRevision by StreamBadgeEngine.revision.collectAsStateWithLifecycle()
    var badgePackInput by remember(profileRowKey, badgePackRevision) {
        mutableStateOf(StreamBadgeEngine.getPackUrl(context))
    }
    var railShowType by remember(syncedRevision) {
        LazySeed { AppPreferences.getHomeRailShowCatalogType(context) }
    }
    var railShowAddon by remember(syncedRevision) {
        LazySeed { AppPreferences.getHomeRailShowAddonName(context) }
    }
    // Device-local in the SYNC sense, per profile in fact (see
    // [rememberProfileRowKey]): the store behind it is the active profile's, so
    // the row re-seeds on a profile switch and never on another box's push.
    var holdToGlide by remember(profileRowKey) {
        mutableStateOf(AppPreferences.getHoldToGlide(context))
    }
    var searchRailShowType by remember(syncedRevision) {
        LazySeed { AppPreferences.getSearchRailShowCatalogType(context) }
    }
    var searchRailShowAddon by remember(syncedRevision) {
        LazySeed { AppPreferences.getSearchRailShowAddonName(context) }
    }
    var captionTitle by remember(syncedRevision) {
        LazySeed { AppPreferences.getPosterCaptionTitle(context) }
    }
    var captionYear by remember(syncedRevision) {
        LazySeed { AppPreferences.getPosterCaptionYear(context) }
    }
    var captionRating by remember(syncedRevision) {
        LazySeed { AppPreferences.getPosterCaptionRating(context) }
    }
    // Per-profile synced display answers (G1): keyed on the sync revision so a
    // pushed blob or the profile switch that applies it re-seeds the pane.
    var posterSizeIdx by remember(syncedRevision) {
        LazySeed { AppPreferences.getPosterSize(context).toInt() }
    }
    var railHideUpcoming by remember(syncedRevision) {
        LazySeed { AppPreferences.getHomeRailHideUpcoming(context) }
    }
    var railHideWatched by remember(syncedRevision) {
        LazySeed { AppPreferences.getHomeRailHideWatched(context) }
    }
    var browseEnglishOnly by remember(syncedRevision) {
        LazySeed { AppPreferences.getBrowseEnglishOnly(context) }
    }
    var landscapeCards by remember(syncedRevision) {
        LazySeed { AppPreferences.getHomeLandscapeCards(context) }
    }
    var landscapePosters by remember(syncedRevision) {
        LazySeed { AppPreferences.getLandscapePosters(context) }
    }
    var partialWatchBadge by remember(syncedRevision) {
        LazySeed { AppPreferences.getPosterPartialWatchBadge(context) }
    }
    var posterBorderIdx by remember(syncedRevision) {
        LazySeed { AppPreferences.getPosterBorderStrength(context) }
    }
    var posterEdgeIdx by remember(syncedRevision) {
        LazySeed { AppPreferences.getPosterEdge(context) }
    }
    var amoledBlack by remember(syncedRevision) {
        LazySeed { AppPreferences.getAmoledBlack(context) }
    }
    var pureBlackSurface by remember(syncedRevision) {
        LazySeed { AppPreferences.getPureBlackSurface(context) }
    }
    var clearingHistory by remember { mutableStateOf(false) }
    var historyClearedAt by remember { mutableStateOf<Long?>(null) }
    var historyClearOutcome by remember { mutableStateOf<String?>(null) }
    var historyClearFailed by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(showClearHistoryConfirm) {
        if (showClearHistoryConfirm) {
            kotlinx.coroutines.delay(12_000L)
            showClearHistoryConfirm = false
        }
    }
    var dvCompatMode by remember(profileRowKey) {
        LazySeed { AppPreferences.getDvCompatMode(context) }
    }
    var convertP5To81 by remember(profileRowKey) {
        LazySeed { AppPreferences.getConvertP5To81(context) }
    }
    // Coerced read: a stored "MPV" on a device without libmpv reports as
    // ExoPlayer, which is what this row then shows and highlights.
    var playerEngine by remember(profileRowKey) {
        LazySeed { PlayerEngine.selected(context) }
    }
    var mpvForAnime by remember(profileRowKey) {
        LazySeed { AppPreferences.getMpvForAnime(context) }
    }
    var mpvFor24Fps1080 by remember(profileRowKey) {
        LazySeed { AppPreferences.getMpvFor24Fps1080(context) }
    }
    var mpvVoMode by remember(profileRowKey) {
        LazySeed { AppPreferences.getMpvVoMode(context) }
    }
    // External engine, device-local like the engine itself: which video apps
    // are installed is a property of this box, not of the account.
    //
    // The probe is 7 queryIntentActivities Binder calls plus label loading, so
    // resolving it inside first composition froze the Settings entry path even
    // when the viewer never opened Playback. Scan off-main; the rows appear as
    // the answer lands.
    val scannedPlayers by produceState<List<ExternalPlayer.Installed>?>(null) {
        value = withContext(Dispatchers.IO) { ExternalPlayer.installed(context) }
    }
    val externalPlayers = scannedPlayers.orEmpty()
    var externalPackage by remember(profileRowKey) {
        LazySeed { AppPreferences.getExternalPlayerPackage(context) }
    }
    LaunchedEffect(scannedPlayers) {
        val loaded = scannedPlayers ?: return@LaunchedEffect
        val stored = externalPackage ?: return@LaunchedEffect
        if (loaded.none { it.packageName == stored }) externalPackage = null
    }
    // An app the viewer named by hand, for the boxes where detection cannot find
    // their player at all (a TV build whose manifest declares no video handler).
    // Null - the default - means the probe decides.
    var customExternalPackage by remember(profileRowKey) {
        LazySeed { AppPreferences.getCustomExternalPlayerPackage(context) }
    }
    var customExternalLabel by remember(profileRowKey) {
        LazySeed { AppPreferences.getCustomExternalPlayerLabel(context) }
    }
    var externalAsk by remember(profileRowKey) {
        LazySeed { AppPreferences.getExternalPlayerAsk(context) }
    }
    var externalTrustReturn by remember(profileRowKey) {
        LazySeed { AppPreferences.getExternalTrustReturn(context) }
    }
    // Set when the engine pill below is picked and there is more than one
    // installed player to hand a title to.
    var showAppLanguagePicker by remember { mutableStateOf(false) }
    val appLanguageRowFocus = remember { FocusRequester() }
    val appLanguageScope = rememberCoroutineScope()
    var showAppRegionPicker by remember { mutableStateOf(false) }
    val appRegionRowFocus = remember { FocusRequester() }
    val appRegionScope = rememberCoroutineScope()
    var showExternalPlayerPicker by remember { mutableStateOf(false) }
    // Set by the "choose custom app" row. The list behind it is a full package
    // query, so it is read when that dialog opens rather than here, where this
    // screen composes on every visit.
    var showCustomPlayerPicker by remember { mutableStateOf(false) }

    // True when this device advertises no Dolby Vision decoder, so Profile 5
    // must be stripped and color-corrected on the GPU: the conversion (and its
    // color path) is then not a choice, it is the only correct picture.
    val p5ConversionRequired = AppPreferences.isP5ConversionRequired(context)
    var stripHdr10Plus by remember(profileRowKey) {
        LazySeed { AppPreferences.getStripHdr10Plus(context) }
    }
    // Synced like the rest of player chrome, so a pull can change it under us.
    var hdrChromeDim by remember(syncedRevision) {
        LazySeed { AppPreferences.getHdrChromeDim(context) }
    }
    var hdrChromeDimLevel by remember(syncedRevision) {
        LazySeed {
            PlayerHdrDim.Level.fromStored(AppPreferences.getHdrChromeDimLevel(context)).stored
        }
    }
    var aspectRatio by remember(profileRowKey) {
        LazySeed { AppPreferences.getDefaultAspectRatio(context) }
    }
    var appLanguage by remember(syncedRevision) {
        LazySeed { AppPreferences.getAppLanguage(context) }
    }
    var appRegion by remember(syncedRevision) {
        LazySeed { AppPreferences.getAppRegion(context) }
    }
    var preferredAudioLang by remember(syncedRevision) {
        LazySeed { AppPreferences.getPreferredAudioLanguage(context) }
    }
    var preferredSubtitleLang by remember(syncedRevision) {
        LazySeed { AppPreferences.getPreferredSubtitleLanguage(context) }
    }
    var preferDescriptiveAudio by remember(syncedRevision) {
        LazySeed { AppPreferences.getPreferDescriptiveAudio(context) }
    }
    var youtubePoToken by remember(profileRowKey) {
        LazySeed { AppPreferences.getYouTubePoTokenEnabled(context) }
    }
    var subtitleMode by remember(syncedRevision) {
        LazySeed { SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(context)) }
    }
    var hearingPreference by remember(syncedRevision) {
        LazySeed { AppPreferences.getHearingPreference(context) }
    }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    // The QR setup transfer (spec 2026-12-08): its own sheet, because it is a
    // live five-minute attempt with a listener behind it, not a one-shot action.
    var showSetupTransfer by remember { mutableStateOf(false) }
    // Each key's saved state is SEEDED from the profile's own store. The four
    // flags used to start `false` and only flip when this pane itself saved
    // something, so every re-entry into Settings said "MDBList — Not connected"
    // (and the other three never said "Saved") over a key the device still
    // held - and on a kids profile, whose field was not composed at all, no
    // press could correct it (reported 2026-10-22). The getters are the same
    // chain ratings, Verify and the sync blob read, so the card cannot disagree
    // with what the app actually uses.
    var mdbListKeyInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getMdbListPastedApiKey(context) }
    }
    var mdbListKeySaved by remember(profileRowKey) { mutableStateOf(AppPreferences.hasPastedMdbListApiKey(context)) }
    // Why the last save was refused (follow-up 4, 2026-12-15), or null. Drawn
    // under the field; the field has already gone back to the stored key.
    var mdbListKeyRefused by remember { mutableStateOf<String?>(null) }
    // Key-verification posture (SI-P2-3): MDBList and TorBox each have a
    // verification call, so their status lines can say "Connected".
    // OpenSubtitles and OMDb do not, and their feedback says "Saved" rather
    // than claiming a connection it has not tested. That wording is deliberate
    // and honest - the key really was saved - and adding VERIFY for them means
    // specifying a verification call per provider first.
    //
    // TorBox's probe is not a nicety: both of its features fail soft, so a key
    // it rejects produced no chip and no library rows with nothing said. See
    // TorBoxClient.verifyKey.
    var subsKeyInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getOpensubtitlesApiKey(context) }
    }
    var subsKeySaved by remember(profileRowKey) { mutableStateOf(AppPreferences.getOpensubtitlesApiKey(context).isNotBlank()) }
    var subsKeyRefused by remember { mutableStateOf<String?>(null) }
    var torboxKeyInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getTorboxApiKey(context) }
    }
    var torboxKeySaved by remember(profileRowKey) { mutableStateOf(AppPreferences.getTorboxApiKey(context).isNotBlank()) }
    var torboxKeyRefused by remember { mutableStateOf<String?>(null) }
    // OMDb key: awards text on the detail screen. Saved-only feedback like the
    // OpenSubtitles/TorBox fields — OMDb has no cheap verification endpoint, so
    // this does not claim a connection it has not tested.
    var omdbKeyInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getOmdbApiKey(context) }
    }
    var omdbKeySaved by remember(profileRowKey) { mutableStateOf(AppPreferences.getOmdbApiKey(context).isNotBlank()) }
    var omdbKeyRefused by remember { mutableStateOf<String?>(null) }
    // Anime Skip client id: not a key this app ships, and blank is the normal
    // state. A blank field means the fifth skip source never runs, which is not
    // an error - so the card says "Not set" rather than anything alarming.
    var animeSkipKeyInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getAnimeSkipClientId(context) }
    }
    var animeSkipKeySaved by remember(profileRowKey) {
        LazySeed { AppPreferences.getAnimeSkipClientId(context).isNotBlank() }
    }
    var animeSkipKeyRefused by remember { mutableStateOf<String?>(null) }
    // TheSportsDB's OPTIONAL personal key. Blank is the normal state: the Hub
    // ships the published free test key, and the field only buys a viewer's own
    // rate limit (and more of each league's table) from a paid key.
    var theSportsDbKeyInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getTheSportsDbKey(context) }
    }
    var theSportsDbKeySaved by remember(profileRowKey) {
        LazySeed { AppPreferences.getTheSportsDbKey(context).isNotBlank() }
    }
    var theSportsDbKeyRefused by remember { mutableStateOf<String?>(null) }
    // TheTVDB key and PIN (audit 2026-12-15). Both read sides were wired and
    // pinned by TvdbOrderWiringContractTest, but nothing ever wrote them: the
    // setters had no caller and no row. Blank is the normal state for both - a
    // blank key means the build's own project key is used, and that key needs
    // no PIN.
    var tvdbKeyInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getTvdbApiKey(context) }
    }
    var tvdbKeySaved by remember(profileRowKey) {
        LazySeed { AppPreferences.getTvdbApiKey(context).isNotBlank() }
    }
    var tvdbPinInput by remember(profileRowKey) {
        LazySeed { AppPreferences.getTvdbPin(context) }
    }
    var tvdbPinSaved by remember(profileRowKey) {
        LazySeed { AppPreferences.getTvdbPin(context).isNotBlank() }
    }
    // The remembered probe verdict for the credentials now stored (spec
    // 2026-12-14, F1), and whether a check is in flight. Seeded from the store,
    // so a pair this device already tested says Working / Rejected as soon as
    // the row appears; a replaced key no longer matches its digest, which is
    // how it reads as unchecked until its own probe passes.
    var tvdbStatus by remember(profileRowKey, syncedRevision) {
        LazySeed {
            TvdbConfig.credentials(context).let { creds ->
                if (creds.isUser) AppPreferences.tvdbVerifyStatus(context, creds.fingerprint)
                else TvdbVerifyStatus.UNCHECKED
            }
        }
    }
    // Last transport failure class for the user pair (F3, 2026-12-15): shown
    // as TVDB unreachable, distinct from Rejected and from "Not checked yet".
    var tvdbUnreachableReason by remember(profileRowKey, syncedRevision) {
        LazySeed {
            TvdbConfig.credentials(context).let { creds ->
                if (creds.isUser) AppPreferences.tvdbUnreachableClass(context, creds.fingerprint)
                else null
            }
        }
    }
    var tvdbChecking by remember { mutableStateOf(false) }
    val tvdbVerifyScope = rememberCoroutineScope()
    // The app key's own verdict (F0/F1 follow-up 2), probed lazily once per key
    // and profile. Shared with the phone's TVDB rows (follow-up 4): the helper
    // owns the lazy probe, so both surfaces read one cached answer.
    val tvdbAppKey = rememberTvdbAppKeyVerdict()
    var autoFetchSubtitles by remember(syncedRevision) {
        LazySeed { AppPreferences.getAutoFetchSubtitles(context) }
    }
    var spoilerFree by remember(syncedRevision) {
        LazySeed { AppPreferences.getSpoilerFree(context) }
    }
    var watchProviders by remember(syncedRevision) {
        LazySeed { AppPreferences.getWatchProvidersEnabled(context) }
    }
    var torboxLibrarySync by remember(syncedRevision) {
        LazySeed { AppPreferences.getTorboxLibrarySync(context) }
    }
    var torboxResolveCreate by remember(syncedRevision) {
        LazySeed { AppPreferences.getTorboxResolveCreate(context) }
    }
    var torboxCachedOnly by remember(syncedRevision) {
        LazySeed { AppPreferences.getTorboxCachedOnly(context) }
    }
    var torboxCloudRows by remember(syncedRevision) {
        LazySeed { AppPreferences.getTorboxCloudRows(context) }
    }
    // The cloud list itself: loaded only while it is open, so a Settings page
    // that never asks for it makes no `mylist` call.
    var torboxCloudOpen by remember { mutableStateOf(false) }
    // Stored PER PROFILE, like every other device-local row here: the switch and
    // the wait live in the active profile's prefs file (ProfileStorage
    // .prefsName), which is also what ScreensaverHost reads - so a profile
    // switch already changes which screensaver values apply. "Device-local"
    // here means the sync axis only: the keys are excluded from the sync
    // payload (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS), never shared between
    // boxes. Hence the same profile key as the rows above.
    var screensaverEnabled by remember(profileRowKey) {
        LazySeed { AppPreferences.getScreensaverEnabled(context) }
    }
    var screensaverTimeoutMinutes by remember(profileRowKey) {
        LazySeed { AppPreferences.getScreensaverTimeoutMinutes(context) }
    }

    // Reopen on the pane last read (device-local, deliberately not synced):
    // the rail is ten panes deep and the one being tuned is rarely the first.
    // Keyed on the profile because that memory is per profile too - a switch
    // must not open on the pane the profile being left had.
    var selectedPane by remember(profileRowKey) {
        mutableStateOf(SettingsPane.fromStored(AppPreferences.getLastSettingsPane(context)))
    }

    SettingsPlaceMemory.enter(profileRowKey, selectedPane.name)
    var placeRestored by remember(profileRowKey) { mutableStateOf(false) }
    LaunchedEffect(profileRowKey) {
        if (placeRestored) return@LaunchedEffect
        placeRestored = true
        val remembered = SettingsPlaceMemory.lastFocus(profileRowKey, selectedPane.name)
            ?: return@LaunchedEffect
        val entry = SettingsSearchIndex.entryFor(remembered) ?: return@LaunchedEffect
        if (entry.pane != selectedPane) return@LaunchedEffect
        val startedAt = withFrameNanos { it }
        while (true) {
            if (runCatching { entry.focusRequester.requestFocus() }.isSuccess) break
            if (withFrameNanos { it } - startedAt >= SETTINGS_SEARCH_SCROLL_BUDGET_NS) break
        }
    }

    val backupScope = rememberCoroutineScope()

    // ── Settings search ───────────────────────────────────────────────
    // The rail's query, and the row a jump is currently flashing. Navigation
    // only: a result switches pane, scrolls its row into view and highlights it
    // for a moment. Nothing here can change a setting.
    var settingsSearchQuery by remember { mutableStateOf("") }
    var flashingSetting by remember { mutableStateOf<SettingSearchEntry?>(null) }
    var jumpedSetting by remember { mutableStateOf<SettingSearchEntry?>(null) }
    val settingsSearchScope = rememberCoroutineScope()
    // Focus is parked on this field while a query is up, and the picked result
    // card is what unmounts when the query clears - so this is the one node the
    // jump can hand focus back to deterministically.
    val settingsSearchFocus = remember { FocusRequester() }
    val railEntryFocus = remember { FocusRequester() }
    val settingsKidsGate = rememberSettingsKidsGate()
    val jumpToSetting: (SettingSearchEntry) -> Unit = { entry ->
        // B2/C5: a search jump on a kids profile asks the shared parent PIN
        // first; it never lands a kid on a locked row unlocked.
        settingsKidsGate.gate(entry.key) {
            selectedPane = entry.pane
            AppPreferences.setLastSettingsPane(context, entry.pane.name)
            settingsSearchQuery = ""
            // Clear the query FIRST, then catch focus, or the card that just
            // vanished takes the D-pad down with it: on a remote there is no
            // pointer to press from, and focus left nowhere is an app the viewer
            // cannot steer. Asking the field explicitly is what makes it
            // deterministic instead of "whatever Compose picks next".
            runCatching { settingsSearchFocus.requestFocus() }
            settingsSearchScope.launch {
                // BringIntoViewRequester is a no-op until its node is attached, and
                // the freshly selected pane has not composed yet when this runs, so
                // the earliest asks land on nothing rather than failing. Ask once
                // per frame until a time budget is spent - a frame count is not a
                // bound on anything (see SETTINGS_SEARCH_SCROLL_BUDGET_NS).
                val startedAt = withFrameNanos { it }
                while (true) {
                    runCatching { entry.anchor.bringIntoView() }
                    if (withFrameNanos { it } - startedAt >= SETTINGS_SEARCH_SCROLL_BUDGET_NS) {
                        break
                    }
                }
                // C2: focus lands on the target row itself; the flash is decoration.
                runCatching { entry.focusRequester.requestFocus() }
                jumpedSetting = entry
                flashingSetting = entry
                delay(SETTINGS_SEARCH_FLASH_MS)
                if (flashingSetting === entry) flashingSetting = null
            }
        }
    }

    // Export is encrypted by default (release blocker spec 2026-12-11, F4).
    // The dialog picks the passphrase, or the explicit unencrypted choice; the
    // launcher only carries the answer, so no plaintext export can happen
    // without that tap.
    var exportPassphrase by remember { mutableStateOf<String?>(null) }
    var exportPlaintextChoice by remember { mutableStateOf(false) }
    var backupBusy by remember { mutableStateOf(false) }
    var showBackupExportDialog by remember { mutableStateOf(false) }
    var importPassphraseUri by remember { mutableStateOf<Uri?>(null) }
    var importPassphraseWrong by remember { mutableStateOf(false) }
    var importPassphraseUsed by remember { mutableStateOf<String?>(null) }
    var importConflict by remember { mutableStateOf<Pair<Uri, String>?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            backupScope.launch {
                val secret = exportPassphrase
                val plain = exportPlaintextChoice
                try {
                    backupStatus = runCatchingCancellable {
                        // A1: encrypted intent never degrades to plaintext. If the
                        // passphrase was lost across process death or the picker,
                        // abort before any byte is written and reopen the dialog.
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
        val stamp = DateFormats.now(DateFormats.FILE_STAMP)
        val name = if (exportPlaintextChoice) {
            "kbstream-backup-$stamp.json"
        } else {
            "kbstream-backup-$stamp.kbbackup"
        }
        exportLauncher.launch(name)
    }

    // A picked file is not yet an apply.
    //
    // Import is the one row in Settings that discards state the viewer never
    // chose to discard: it clears this profile's history and watched marks
    // before it restores the file's, replaces the prefs behind every control on
    // this page, and (when the file carries one) takes its add-ons - all in one
    // transaction with no undo. Every other destructive row here asks first
    // (Clear Continue Watching has its own dialog, CLEAR EYE BADGES is
    // two-tap); this one went straight to work on the pick, so a wrong file
    // pick replaced a profile silently. The URI waits here until the dialog
    // answers, and the validation gates inside BackupManager (newer version,
    // missing history) still run after it.
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    fun applyImport(uri: Uri, passphrase: String? = null, acceptMismatch: Boolean = false) {
        if (backupBusy) return
        backupBusy = true
        backupScope.launch {
            try {
                backupStatus = BackupManager.import(context, uri, passphrase, acceptMismatch)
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
                backupStatus = "Import failed: ${error.message}"
            } finally {
                backupBusy = false
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    val importGetContentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    fun launchImportBackup() {
        val mimeTypes = arrayOf("application/json", "text/plain", "application/octet-stream")
        try {
            importLauncher.launch(mimeTypes)
        } catch (_: ActivityNotFoundException) {
            try {
                importGetContentLauncher.launch("*/*")
            } catch (_: ActivityNotFoundException) {
                backupStatus = kbResources.getString(R.string.settings_no_file_picker_import_hint)
            }
        }
    }

    // ── The TV screensaver on this page ───────────────────────────────
    //
    // The same overlay, the same host, the same toggle and wait as Home and
    // Detail (spec 2026-11-21): a Settings page left open is as static a
    // picture as a Home page, and Kenny asked for it explicitly. Settings owns
    // no titles, so its pool is Home's - borrowed from the activity-scoped
    // view model Home itself uses, so this page never builds a second rail
    // feed. [screensaverPoolForSettings] puts it through the active profile's
    // ceiling, the same rule the billboard pool uses.
    val screensaverHomeViewModel: HomeViewModel = hiltViewModel()
    // H3: the Home rails flow is collected for Settings' screensaver pool ONLY
    // while the screensaver setting is actually on; a disabled screensaver
    // costs no rail collection in Settings.
    val screensaverRails by if (screensaverEnabled) {
        screensaverHomeViewModel.rails.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(emptyList<MetaPreview>()) }
    }
    val screensaverProfileId = com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsStateWithLifecycle().value?.id
    var screensaverPool by remember { mutableStateOf(emptyList<MetaPreview>()) }
    LaunchedEffect(screensaverRails, screensaverProfileId, screensaverEnabled) {
        if (!screensaverEnabled) {
            screensaverPool = emptyList()
            return@LaunchedEffect
        }
        screensaverPool = screensaverHomeViewModel.screensaverPoolForSettings()
    }
    // Every dialog, picker and focused text field on this page announces
    // itself here, so `blocked` can see the ones raised from a section rather
    // than from this function's own state.
    val settingsModalGate = remember { SettingsModalGate() }
    val screensaver = rememberScreensaver(
        pool = screensaverPool,
        surface = "settings",
        blocked = settingsModalGate.blocked ||
            showAppLanguagePicker ||
            showAppRegionPicker ||
            showExternalPlayerPicker ||
            showCustomPlayerPicker ||
            pendingImportUri != null ||
            showClearHistoryConfirm ||
            torboxCloudOpen,
        // Settings plays no trailers; leaving for the player pauses the
        // activity, which the host's resumed gate already handles.
        trailerPlaying = false,
        warmPool = { items -> screensaverHomeViewModel.warmScreensaverPool(items) },
        resolveSlides = { items ->
            screensaverCleanSlides(items) { meta ->
                screensaverHomeViewModel.screensaverCleanBackdrop(meta.id, meta.type)
            }
        },
        // Nothing is captured: the page's rows never leave composition under
        // the overlay, and the restorer on the rail+content row is what hands
        // focus back to the row that held it (see the Row below).
        captureFocus = { null },
        restoreFocus = {}
    )

    // Settings' frame lines (F6, 2026-12-04). The field called Settings laggy
    // and it was the largest surface in the app with no `frame:` line at all:
    // Home, Library, Guide, Catalog and (as of 0.9.646) Detail write one, and
    // this screen - the rail, a pane taller than the viewport, and every row a
    // focusable card - wrote none. Two sessions, the same shapes as the rest:
    //
    //  - the railed pane's own scroll (`frame: settings`), and
    //  - the D-pad steps that move focus through it (`frame: settings-walk`),
    //    counted at the press, because a step inside a pane that already shows
    //    the next row is no scroll at all.
    //
    // The pane is a plain `Column` inside a `verticalScroll` (see
    // SettingsContentHost): every row of it is composed and laid out at once,
    // and a focus step that brings a row into view re-lays out that whole
    // column. Whether that is what the viewer feels is exactly what the two
    // lines are for - `uiLayoutP95` on a walk frame names it, `totalP95` with a
    // small `ui` says it is not ours.
    var settingsWalkStep by remember { mutableStateOf(0) }
    TrackFocusSteps(label = "settings", step = { settingsWalkStep })
    // The pane that opens has no press of its own either: the rail's RIGHT
    // landed on the row before this pane composed.
    LaunchedEffect(Unit) { settingsWalkStep++ }
    LaunchedEffect(selectedPane) {
        if (selectedPane == SettingsPane.LANGUAGE &&
            AppLanguage.consumeFocusAfterRecreate("language.app")
        ) {
            var landed = false
            var attempts = 0
            while (!landed && attempts < 30) {
                awaitFrame()
                landed = runCatching { appLanguageRowFocus.requestFocus() }.isSuccess
                attempts++
            }
        }
    }

    CompositionLocalProvider(
        LocalSettingsModalGate provides settingsModalGate,
        LocalSettingsKidsGate provides settingsKidsGate
    ) {
    BackHandler {
        when {
            settingsSearchQuery.isNotBlank() -> settingsSearchQuery = ""
            jumpedSetting != null -> {
                // C2: Back from a jumped-to row returns to the search field.
                jumpedSetting = null
                runCatching { settingsSearchFocus.requestFocus() }
            }
            // F2: Back deep in a pane returns to the rail; Back on the rail exits.
            SettingsPlaceMemory.focusInPane -> {
                SettingsPlaceMemory.focusInPane = false
                runCatching { railEntryFocus.requestFocus() }
            }
            else -> onBack()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            // Any press keeps the screensaver's idle clock pushed out. Never
            // consumed: the press still has to reach the focus system.
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    screensaver.onActivity()
                    // One step for the `settings-walk` session. Every row here
                    // takes focus through the framework's own search - there is
                    // no chain and no per-row publication - so the press is the
                    // only place a step can be counted from.
                    if (event.key.isSettingsWalkKey()) settingsWalkStep++
                }
                false
            }
            // The rows never leave composition while the show is up, so this
            // is what restores focus to the settings row that held it before
            // the overlay armed.
            .focusRestorer()
    ) {
        // The rail is taller than a 1080p TV once every section is on it:
        // the SETTINGS heading plus ten rows is ~620dp of content against
        // ~540dp of screen (1080p at 2px/dp), so its last entries - About -
        // ran off the bottom edge with nothing to scroll, i.e. unreachable
        // from the D-pad (there is no scrollbar and no way to swipe).
        //
        // The scroll wraps AROUND the rail rather than sitting on the rail's
        // own Column, and that placement is doing work: under the unbounded
        // height a verticalScroll hands its content, the rail's own
        // fillMaxHeight() falls back to its content height, which is exactly
        // what this container then scrolls. Focus needs no handling - a
        // focused row is brought into view by its scrollable ancestor, so
        // walking down the rail to About just works.
        //
        // The pane color is repeated here because the rail's background now
        // stops at its content on a panel tall enough to fit every row
        // (a 4K set), where this scrollable does not scroll at all.
        val railScroll = rememberScrollState()
        // Where RIGHT lands when About is open. Held here rather than inside
        // AboutSection because the press happens on the RAIL: the rail asks,
        // the pane's own first row answers (see SettingsNavRail's onEnterPane).
        val aboutEntryFocus = remember { FocusRequester() }
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .background(KBSurface)
                .verticalScroll(railScroll)
        ) {
            SettingsNavRail(
                selected = selectedPane,
                entryFocus = railEntryFocus,
                onSelect = { pane ->
                    // B2: on a kids profile every pane opens behind the shared
                    // parent PIN, so account/cloud/remote actions cannot be
                    // reached without the gate.
                    settingsKidsGate.gate("pane.${pane.name}") {
                        selectedPane = pane
                        AppPreferences.setLastSettingsPane(context, pane.name)
                    }
                },
                searchQuery = settingsSearchQuery,
                onSearchQueryChange = { settingsSearchQuery = it },
                searchFocus = settingsSearchFocus,
                onPickResult = jumpToSetting,
                onEnterPane = { pane ->
                    // About is the one pane that has to name its landing (see
                    // the rail's press handler): its update row sits under a
                    // version plate and a changelog plate, so geometric entry
                    // found the credits plate instead. Every other pane keeps
                    // the search's landing, unanswered here.
                    pane == SettingsPane.ABOUT &&
                        runCatching { aboutEntryFocus.requestFocus() }.getOrDefault(false)
                }
            )
        }
        //
        // A pane change fades its content up and in from the rail.
        //
        // Pane-hopping is Settings' main loop and it was the app's most
        // abrupt one: the rail's selection moved, and the whole right-hand
        // pane - title, blurb, every row - was replaced in one frame. The
        // focus deliberately stays on the rail throughout (see the host), so
        // nothing about that contract changes; only what the eye sees on the
        // way in.
        val paneReducedMotion = rememberReducedMotion()
        val paneProgress = remember { Animatable(1f) }
        LaunchedEffect(selectedPane) {
            if (paneReducedMotion) {
                paneProgress.snapTo(1f)
            } else {
                paneProgress.snapTo(0f)
                paneProgress.animateTo(
                    1f,
                    tween(durationMillis = KB_PANEL_ENTER_MS, easing = KB_EASE)
                )
            }
        }
        SettingsContentHost(
            title = settingsPaneLabel(selectedPane),
            blurb = settingsPaneBlurb(selectedPane),
            scrollable = selectedPane != SettingsPane.HIDDEN &&
                selectedPane != SettingsPane.RATED &&
                selectedPane != SettingsPane.DATA &&
                selectedPane != SettingsPane.PLAYBACK &&
                selectedPane != SettingsPane.INTERFACE &&
                selectedPane != SettingsPane.VIDEO &&
                selectedPane != SettingsPane.SUBTITLES &&
                selectedPane != SettingsPane.INTEGRATIONS,
            flashing = flashingSetting,
            modifier = Modifier.graphicsLayer {
                alpha = paneProgress.value
                translationX = (1f - paneProgress.value) * 12.dp.toPx()
            }
        ) {
                // m11 (audit), amended 2026-10-22: an API key is a secret and
                // this pane is on a TV in a room, so a kids profile may not
                // READ one back - but it has to be able to PASTE one.
                //
                // The fields used to be left out of composition entirely on a
                // kids profile. That made a profile that holds no key (or one a
                // provider has started rejecting) unfixable on that profile:
                // the card still raised its own focus requester on click, the
                // eye was gone, and there was no field to type into - which is
                // the reported "MDBList isn't connected and there is no way to
                // enter the key". The field is composed again everywhere, but
                // with `revealable = false` here: the value stays masked and
                // the eye chip - the one press that would unmask it - is not
                // composed, so there is still nothing to read or copy.
                //
                // Nothing of a PARENT's is on this screen either way: the key
                // store is per profile (AppPreferences.apiKeyPrefs), so a kids
                // profile only ever holds its own key.
                val kidsKeysHidden = com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.collectAsStateWithLifecycle().value
                    ?.kidsMaxAge != null
                if (selectedPane == SettingsPane.INTEGRATIONS) {
                    // The Integrations pane is the first Settings pane to be
                    // sectioned into a lazy list. Its sections were composing
                    // all of their rows - API keys, trackers, TorBox, the
                    // remote - before the first one was even visible. Each
                    // section is now its own item, and the host does not wrap
                    // us in a verticalScroll (see SettingsContentHost): a lazy
                    // list measured by one throws.
                    // Hold to glide this pane like a column pane (see
                    // rememberSettingsListGlide): the list scrolls, and the
                    // landing is the row nearest the top of the viewport.
                    val integrationsListState = rememberLazyListState()
                    LazyColumn(
                        state = integrationsListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(
                                rememberSettingsListGlide(
                                    state = integrationsListState,
                                    rows = LocalGlideRowRegistry.current
                                )
                            ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item(key = "integrations-profiles") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {

                    // Sign-in moved to the Sync pane (settings reorg §10.1, Q1):
                    // an account belongs beside sync health, not above Profiles.
                    // The "(Beta)" caption went with that header; the new Account
                    // section is not a beta label.
                    SettingsSectionHeader(stringResource(R.string.settings_section_profiles_accounts), first = true)

                    NavigationRow(
                        label = stringResource(R.string.settings_profiles),
                        description = stringResource(R.string.settings_create_rename_and_switch_viewing_profiles),
                        onClick = onOpenProfiles
                    )
                    NavigationRow(
                        label = stringResource(R.string.guide_entry_settings_title),
                        description = stringResource(R.string.guide_entry_settings_desc),
                        onClick = onOpenGuideSetup
                    )
                    NavigationRow(
                        label = stringResource(R.string.settings_replay_setup),
                        description = stringResource(R.string.settings_replay_setup_hint),
                        onClick = {
                            com.kennyb1201.kbstream.ui.onboarding.OnboardingReplayTrigger.request()
                        }
                    )
                    NavigationRow(
                        label = stringResource(R.string.profile_edit_kid_safe_live_tv_title),
                        description = stringResource(R.string.profile_edit_kid_safe_live_tv_hint),
                        onClick = onOpenProfiles
                    )

                    // Whether a LAUNCH opens on the picker. On (the default)
                    // keeps "every session starts under a chosen identity";
                    // off goes straight into the last used profile, which is
                    // what a TV that only ever runs one profile wants. A
                    // PIN-protected profile still gets the picker either way.
                    ToggleRow(
                        label = stringResource(R.string.settings_whos_watching_on_launch),
                        description = (if (showProfilePickerOnLaunch) {
                            stringResource(R.string.settings_open_whos_watching_every_time_the_app)
                        } else {
                            stringResource(R.string.settings_start_in_the_last_used_profile_instead)
                        }) + " " + stringResource(R.string.settings_whos_watching_scope),
                        checked = showProfilePickerOnLaunch,
                        onToggle = { enabled ->
                            showProfilePickerOnLaunch = enabled
                            AppPreferences.setShowProfilePicker(context, enabled)
                        }
                    )

                    // Kids Mode "Lock add-ons": hide the management entry
                    // entirely. The deep-link path is gated in MainActivity;
                    // this hides the visible door.
                    // Collected rather than read as `.value`: reading a
                    // StateFlow's value inside composition never observes it,
                    // so switching to a kids profile left this row showing the
                    // previous profile's lock state (and new lint treats the
                    // `.value` call as an error).
                    val profile =
                        com.kennyb1201.kbstream.data.sync.ProfileManager
                            .activeProfile.collectAsStateWithLifecycle()
                            .value
                    val kidsAddonLock =
                        profile?.kidsMaxAge != null && profile.kidsHideAddons
                    if (!kidsAddonLock) {
                        NavigationRow(
                            label = stringResource(R.string.settings_add_ons),
                            description = stringResource(R.string.settings_manage_add_ons_import_collections_and_arrange),
                            onClick = onOpenAddons
                        )
                    }

                            }
                        }
                        item(key = "integrations-trackers") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // ── Trackers ──────────────────────────────────────────
                    // The three services that hold this account's viewing
                    // state, plus the resume tie-break they feed. One home for
                    // "where do I connect/settle my tracking", instead of two
                    // rows here, a key card under API Keys and the resume
                    // picker in a section of its own.
                    SettingsSectionHeader(stringResource(R.string.settings_section_trackers))

                    // Both rows name the account they are connected to (spec
                    // 2026-11-14, F1/F3): "connected as <name>" from the
                    // session's own cached read, so the TV and the phone say the
                    // same thing and an offline entry still does.
                    val simklConnected = remember(profileRowKey, syncedRevision) {
                        com.kennyb1201.kbstream.data.simkl.SimklRepository
                            .getInstance(context).hasToken()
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
                    val simklAccount = rememberSimklAccountName(simklConnected, profileRowKey)
                    // The reconnect row (spec 2026-11-16, F4): a session minted
                    // before the V2 migration keeps working, and this row is where
                    // a viewer who distrusts a banner goes looking. It opens the
                    // Simkl page, whose RECONNECT button starts the device flow.
                    // V2 link-state sync (F3): this profile is linked on ANOTHER device and
                    // this one holds no session - the row names that account instead of
                    // reading as a blank slate. Tapping it opens the page that offers this
                    // device its own device flow.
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
                    NavigationRow(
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

                    // The third tracker, beside the other: same row shape, its
                    // own page and its own token store (see TraktConnectScreen).
                    val traktConnected = remember(profileRowKey, syncedRevision) {
                        com.kennyb1201.kbstream.data.trakt.TraktRepository
                            .getInstance(context).hasToken()
                    }
                    val traktRefused = remember(profileRowKey, syncedRevision) {
                        com.kennyb1201.kbstream.data.trakt.TraktRepository
                            .getInstance(context).needsReconnect()
                    }
                    val traktAccount = rememberTraktAccountName(traktConnected, profileRowKey)
                    NavigationRow(
                        label = when {
                            traktRefused -> needsReconnectLabel(stringResource(R.string.settings_trakt))
                            traktConnected -> connectedAsLabel(stringResource(R.string.settings_trakt), traktAccount)
                            else -> stringResource(R.string.settings_trakt)
                        },
                        description = stringResource(R.string.settings_connect_your_trakt_account_to_sync_what),
                        onClick = onOpenTrakt
                    )


                    // Resume Source closes the trackers' section (settings reorg
                    // §3.2, M2 fallout): it is the tie-break the two trackers
                    // above feed, so it belongs with them - it used to sit
                    // AFTER the MDBList key card, which put it on the far side
                    // of a different concern entirely. A behaviour preference,
                    // not a secret, so it stays visible on a kids profile; it
                    // must never inherit the key cards' kidsKeysHidden
                    // treatment.
                    Spacer(modifier = Modifier.height(8.dp))

                    val mdblistConnected = MdbListClient.isConfigured(context)
                    ResumeAuthorityRow(
                        selected = resumeAuthority,
                        chip = { text, isSelected -> PillChip(text, isSelected) },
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

                    // A tracker since step 2 (history:write): it records finished
                    // plays and the explicit marks in the mapped BingeCat
                    // profile, and still reads its own lists for the Library.
                    // Not a resume source, and still outside that tie-break's
                    // family. It sits at the end of the section so the Resume
                    // Source row stays the last thing the trackers above it end
                    // on.
                    // The row says WHICH half of the connection is missing. A
                    // session that arrived from the account with no mapping
                    // beside it is connected but serving nothing (spec F2), and
                    // a bare "BingeCat" row read as finished while the Library
                    // had no rows and nothing on screen owed the profile step.
                    // Keyed on the profile and the sync revision because those
                    // are the two things that change the answer: a switch
                    // changes which mapping is asked about, and a pulled
                    // mapping is what turns the qualifier off.
                    val bingecatNeedsProfile = remember(profileRowKey, syncedRevision) {
                        val bingecat = com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
                            .getInstance(context)
                        bingecat.hasToken() && bingecat.mappedProfileId() == null
                    }
                    // The mapped BingeCat profile's name, from the mapping's
                    // own cached copy (spec 2026-11-14, F4) - no request, and a
                    // re-map follows on the next entry to this pane.
                    val bingecatProfileName = rememberBingeCatProfileName(profileRowKey)
                    NavigationRow(
                        label = when {
                            bingecatNeedsProfile -> stringResource(R.string.settings_bingecat_profile_not_selected)
                            bingecatProfileName != null ->
                                connectedAsLabel(stringResource(R.string.settings_bingecat), bingecatProfileName)
                            else -> stringResource(R.string.settings_bingecat)
                        },
                        description = if (bingecatNeedsProfile) {
                            stringResource(R.string.settings_connected_to_bingecat_but_this_kbstream_profile)
                        } else {
                            stringResource(R.string.settings_read_your_bingecat_watchlist_saved_list_and)
                        },
                        onClick = onOpenBingeCat
                    )

                    // ── The anime trackers (spec 2026-11-13: AniList + Kitsu
                    // phase 2, then MAL's row) ─────────────────────────────
                    // ONE block for both surfaces, so a row cannot exist on one
                    // and not the other: AniList and Kitsu carry the public
                    // username read and their connects, MAL its OAuth row (QR
                    // here, browser on the phone). They sit at the end of the
                    // section because none is a resume authority - they feed
                    // Continue Watching and Upcoming like every other leg and
                    // are dormant when empty.
                    AnimeTrackerRows(phone = false) { label, description, onClick ->
                        NavigationRow(
                            label = label,
                            description = description,
                            onClick = onClick
                        )
                    }

                            }
                        }
                        item(key = "integrations-public-lists") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // ── PUBLIC LISTS ───────────────────────────────────────
                // One section for the three sources that can browse and save a
                // community list (spec F1). Before this, "where do I browse
                // public lists" had three answers in three patterns: Trakt's
                // row ended the Trackers section (separated from its own
                // tracker by Resume Source and BingeCat), MDBList's sat under
                // its key card inside API Keys, and BingeCat's was a button
                // buried in its connect page. Rows are in Library source order
                // - Trakt, MDBList, BingeCat - and each opens its existing
                // browser; nothing here creates a rail, saves by itself, or
                // changes what the browser does.
                //
                // Simkl has no public-list discovery in its API, so there is
                // no row (and no placeholder row) for it.
                SettingsSectionHeader(stringResource(R.string.settings_section_public_lists))

                // Trakt's directories: saved by LIKING a list, and the saved
                // list then appears in Library beside the account's own lists -
                // which is how it reaches Home, by pinning that row.
                NavigationRow(
                    label = stringResource(R.string.settings_trakt_public_lists),
                    description = stringResource(R.string.settings_browse_popular_trakt_community_lists_and_save),
                    onClick = { onOpenPublicLists("trakt") }
                )

                // MDBList's browse row used to sit under the MDBList key card
                // in API Keys; the key card STAYS there (the block of key
                // surfaces is contiguous on purpose), and the gate reads
                // naturally in this spot - the key that enables the browser is
                // the section directly below. Moved verbatim, gate included.
                NavigationRow(
                    label = stringResource(R.string.settings_mdblist_public_lists),
                    description = if (MdbListClient.isConfigured(context)) {
                        stringResource(R.string.settings_browse_mdblists_top_curated_and_official_lists)
                    } else {
                        stringResource(R.string.settings_paste_an_mdblist_key_first_public_lists)
                    },
                    onClick = { onOpenPublicLists("mdblist") }
                )

                // BingeCat's browser is a screen of its own, not a vendor in
                // the Trakt/MDBList one ("one browser, two vendors"), so this
                // row opens the exact destination the connect page's BROWSE
                // PUBLIC LISTS button opens. Saving here is an IMPORT: a
                // BingeCat public list is copied into the mapped BingeCat
                // profile, so it is not the other two rows' "save by liking".
                // The connect page's button stays - it is the contextual
                // shortcut on the page a viewer lands on right after
                // connecting - but it is no longer the only way to find this.
                // Visible on the same profiles the BingeCat connect row is
                // (this pane gates key MATERIAL, not these rows).
                NavigationRow(
                    label = stringResource(R.string.settings_bingecat_public_lists),
                    description = stringResource(R.string.settings_browse_bingecats_community_lists_search_them_by),
                    onClick = onOpenBingeCatPublicLists
                )

                // The anime vendors (spec 2026-11-13 F2): browsed BY USERNAME,
                // because none of the three has a trending-lists directory.
                // Same surface, same cards, same save-to-Library as the two
                // above - the save is a copy (a snapshot), which the cards say.
                // AniList and Kitsu read a public profile with no account;
                // MAL needs this profile's connection first, which its gate
                // says on the surface rather than here.
                NavigationRow(
                    label = stringResource(R.string.settings_anilist_public_lists),
                    description = stringResource(R.string.settings_read_any_anilist_profiles_public_anime_lists),
                    onClick = { onOpenPublicLists("anilist") }
                )

                NavigationRow(
                    label = stringResource(R.string.settings_kitsu_public_lists),
                    description = stringResource(R.string.settings_read_any_kitsu_profiles_public_anime_lists),
                    onClick = { onOpenPublicLists("kitsu") }
                )

                NavigationRow(
                    label = stringResource(R.string.settings_myanimelist_public_lists),
                    description = stringResource(R.string.settings_copy_a_myanimelist_profiles_anime_list_into),
                    onClick = { onOpenPublicLists("mal") }
                )

                            }
                        }
                        item(key = "integrations-api-keys") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // ── API KEYS ─────────────────────────────────────────────
                // ONE contiguous block (settings reorg §3.3, M2 + M4): the four
                // key surfaces used to be split by the MDBList card and by the
                // TorBox library machinery, so "where do I paste a key" had
                // three answers. The MDBList card leads, then OMDb,
                // OpenSubtitles and the TorBox field; what a TorBox key enables
                // has its own section below.
                SettingsSectionHeader(stringResource(R.string.settings_section_api_keys))
                if (kidsKeysHidden) {
                    Text(
                        text = stringResource(R.string.settings_keys_are_masked_on_a_kids_profile),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                // MDBList API key: mdblist.com key enables the critic ratings
                // row (IMDb / RT / Metacritic / TMDB / Trakt / Letterboxd / MAL)
                // on detail pages. Declared before the card so the card's click
                // can request focus — the field itself lives further down in the
                // card's content.
                val mdbListFocusRequester = remember { FocusRequester() }
                KBCard(
                    onClick = { mdbListFocusRequester.requestFocus() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        val mdbListBuiltIn = !mdbListKeySaved && AppPreferences.isMdbListBuiltInActive(context)
                        Text(
                            text = when {
                                mdbListKeySaved -> stringResource(R.string.settings_mdblist_connected)
                                mdbListBuiltIn -> stringResource(R.string.settings_mdblist_builtin_shared)
                                else -> stringResource(R.string.settings_mdblist_not_connected)
                            },
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = if (mdbListBuiltIn) {
                                stringResource(R.string.settings_mdblist_builtin_desc)
                            } else {
                                stringResource(R.string.settings_connects_your_mdblist_com_account_critic_ratings)
                            },
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )

                        // Why the eye is missing, where the eye would be: a
                        // kids profile may replace the key but never read it
                        // back (see kidsKeysHidden). Saying so is the whole
                        // difference between "this is protected" and "this
                        // screen is broken".
                        if (kidsKeysHidden) {
                            Text(
                                text = stringResource(R.string.settings_masked_on_a_kids_profile_the_key),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }

                        // Shared KB field: same look/behavior everywhere. Card OK
                        // requests focus (raises the IME); PASTE chip reads the
                        // clipboard; blur and Done both save.
                        val mdbListPaste: (String) -> Unit = { pasted ->
                            val refusal = apiKeyValueRejection(pasted)
                            if (refusal != null) {
                                mdbListKeyRefused = refusal
                                mdbListKeyInput = AppPreferences.getMdbListPastedApiKey(context)
                                mdbListKeySaved = mdbListKeyInput.isNotBlank()
                            } else {
                                mdbListKeyRefused = null
                                mdbListKeyInput = pasted.trim()
                                // Through the client's own write, which also re-opens
                                // the ratings leg and drains it (Data M1).
                                MdbListClient.saveApiKey(context, mdbListKeyInput)
                                mdbListKeySaved = mdbListKeyInput.isNotBlank()
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            // Masked by default with a reveal chip: the key is a
                            // secret, and this screen is on a TV in a room. The
                            // value itself is unchanged - see KBSecretField. A
                            // kids profile keeps the field (so a key can still be
                            // pasted or replaced) but loses the reveal chip - see
                            // kidsKeysHidden.
                            KBSecretField(
                                value = if (mdbListBuiltIn) "" else mdbListKeyInput,
                                semanticsLabel = stringResource(R.string.settings_mdblist_api_key),
                                openKeyboardOnFocus = false,
                                revealable = !kidsKeysHidden && !mdbListBuiltIn,
                                onValueChange = {
                                    mdbListKeyInput = it.trim()
                                    mdbListKeySaved = false
                                },
                                placeholder = if (mdbListBuiltIn) MdbListClient.BUILT_IN_MASK else stringResource(R.string.settings_paste_key_e_g_12345),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = mdbListFocusRequester,
                                onDone = {
                                    val refusal = apiKeyValueRejection(mdbListKeyInput)
                                    if (refusal != null) {
                                        mdbListKeyRefused = refusal
                                        mdbListKeyInput = AppPreferences.getMdbListPastedApiKey(context)
                                        mdbListKeySaved = mdbListKeyInput.isNotBlank()
                                    } else {
                                        mdbListKeyRefused = null
                                        MdbListClient.saveApiKey(context, mdbListKeyInput)
                                        mdbListKeySaved = mdbListKeyInput.isNotBlank()
                                    }
                                },
                                onFocusChanged = { focusedNow ->
                                    // Save on focus loss too — remote users often
                                    // just navigate away after pasting.
                                    if (!focusedNow) {
                                        val refusal = apiKeyValueRejection(mdbListKeyInput)
                                        if (refusal != null) {
                                            mdbListKeyRefused = refusal
                                            mdbListKeyInput = AppPreferences.getMdbListPastedApiKey(context)
                                            mdbListKeySaved = mdbListKeyInput.isNotBlank()
                                        } else {
                                            mdbListKeyRefused = null
                                            MdbListClient.saveApiKey(context, mdbListKeyInput)
                                            mdbListKeySaved = mdbListKeyInput.isNotBlank()
                                        }
                                    }
                                },
                                onClear = { mdbListPaste("") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(onPaste = mdbListPaste, backToField = mdbListFocusRequester)
                        }

                        if (mdbListKeySaved) {
                            // Connection status line: the VERIFY action probes
                            // GET /user with the pasted key and shows the
                            // account name (or why the key was rejected).
                            var verifyState by remember {
                                mutableStateOf<Pair<String?, String?>?>(null)
                            }
                            var verifying by remember { mutableStateOf(false) }
                            val verifyScope = rememberCoroutineScope()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 6.dp)
                            ) {
                                Text(
                                    text = when {
                                        verifying -> stringResource(R.string.settings_verifying)
                                        verifyState?.first != null -> stringResource(
                                            R.string.settings_connected_as,
                                            verifyState?.first ?: ""
                                        )
                                        verifyState?.second != null ->
                                            verifyState?.second ?: ""
                                        else -> stringResource(
                                            R.string.settings_key_saved_ratings_appear
                                        )
                                    },
                                    color = when {
                                        verifying || verifyState?.first != null -> KBAccentText
                                        verifyState?.second != null -> KBTextLo
                                        else -> KBAccentText
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .weight(1f)
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                KBButton(
                                    label = if (verifying) stringResource(R.string.settings_verifying_2) else stringResource(R.string.settings_verify),
                                    labelColor = KBAccentText,
                                    onClick = {
                                        verifying = true
                                        verifyState = null
                                        verifyScope.launch {
                                            verifyState = MdbListClient.verifyKey(context)
                                            verifying = false
                                        }
                                    }
                                )
                            }
                        }
                        if (mdbListKeySaved || mdbListBuiltIn) {
                            Row(modifier = Modifier.padding(top = 6.dp)) {
                                KBButton(
                                    label = stringResource(R.string.settings_mdblist_disconnect),
                                    labelColor = KBAccentText,
                                    onClick = {
                                        MdbListClient.disconnect(context)
                                        mdbListKeyRefused = null
                                        mdbListKeyInput = ""
                                        mdbListKeySaved = false
                                    }
                                )
                            }
                        }
                        KeyRefusalLine(mdbListKeyRefused)
                    }
                }

                // The MDBList browse row left this block for the Public lists
                // section above: a lists source belongs with the other lists
                // sources, not with the keys. The key CARD stays here, where
                // every key surface is.

                // ── OMDB KEY (awards on the detail screen) ────────────
                // The one fact on a detail page TMDB cannot supply: it has no
                // awards field at all. Optional — with no key the AWARDS fact
                // simply does not appear (see data/omdb/OmdbRepository).
                Spacer(modifier = Modifier.height(12.dp))
                val omdbFocusRequester = remember { FocusRequester() }
                KBCard(
                    onClick = { omdbFocusRequester.requestFocus() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_omdb_api_key),
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_free_key_from_omdbapi_com_adds_an),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        // Shared KB field: card OK raises the IME, PASTE chip
                        // reads the clipboard, blur and Done both save.
                        val omdbPaste: (String) -> Unit = { pasted ->
                            val refusal = apiKeyValueRejection(pasted)
                            if (refusal != null) {
                                omdbKeyRefused = refusal
                                omdbKeyInput = AppPreferences.getOmdbApiKey(context)
                                omdbKeySaved = omdbKeyInput.isNotBlank()
                            } else {
                                omdbKeyRefused = null
                                omdbKeyInput = pasted.trim()
                                AppPreferences.setOmdbApiKey(context, omdbKeyInput)
                                omdbKeySaved = omdbKeyInput.isNotBlank()
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            // Masked by default with a reveal chip: the key is a
                            // secret, and this screen is on a TV in a room. The
                            // value itself is unchanged - see KBSecretField, and
                            // kidsKeysHidden for the chip's kids-profile rule.
                            KBSecretField(
                                value = omdbKeyInput,
                                semanticsLabel = stringResource(R.string.settings_omdb_api_key),
                                openKeyboardOnFocus = false,
                                revealable = !kidsKeysHidden,
                                onValueChange = {
                                    omdbKeyInput = it.trim()
                                    omdbKeySaved = false
                                },
                                placeholder = stringResource(R.string.settings_paste_key),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = omdbFocusRequester,
                                onDone = {
                                    val refusal = apiKeyValueRejection(omdbKeyInput)
                                    if (refusal != null) {
                                        omdbKeyRefused = refusal
                                        omdbKeyInput = AppPreferences.getOmdbApiKey(context)
                                        omdbKeySaved = omdbKeyInput.isNotBlank()
                                    } else {
                                        omdbKeyRefused = null
                                        AppPreferences.setOmdbApiKey(context, omdbKeyInput)
                                        omdbKeySaved = omdbKeyInput.isNotBlank()
                                    }
                                },
                                onFocusChanged = { focusedNow ->
                                    // Save on focus loss too — remote users often
                                    // just navigate away after pasting.
                                    if (!focusedNow) {
                                        val refusal = apiKeyValueRejection(omdbKeyInput)
                                        if (refusal != null) {
                                            omdbKeyRefused = refusal
                                            omdbKeyInput = AppPreferences.getOmdbApiKey(context)
                                            omdbKeySaved = omdbKeyInput.isNotBlank()
                                        } else {
                                            omdbKeyRefused = null
                                            AppPreferences.setOmdbApiKey(context, omdbKeyInput)
                                            omdbKeySaved = omdbKeyInput.isNotBlank()
                                        }
                                    }
                                },
                                onClear = { omdbPaste("") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(onPaste = omdbPaste, backToField = omdbFocusRequester)
                        }
                        if (omdbKeySaved) {
                            Text(
                                text = stringResource(R.string.settings_saved_the_awards_fact_appears_on_the),
                                color = KBAccentText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                        KeyRefusalLine(omdbKeyRefused)
                    }
                }

                // ── ANIME SKIP CLIENT ID (fifth skip source) ────────
                // Not a key anybody can hand out: the viewer registers it at
                // anime-skip.com/account/api-clients and the service rate-limits
                // per id. Blank is the normal state, and it costs nothing but
                // this one source. It SYNCS to the account's other devices.
                Spacer(modifier = Modifier.height(12.dp))
                val animeSkipFocusRequester = remember { FocusRequester() }
                KBCard(
                    onClick = { animeSkipFocusRequester.requestFocus() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (animeSkipKeySaved) {
                                stringResource(R.string.settings_anime_skip_client_id_set)
                            } else {
                                stringResource(R.string.settings_anime_skip_client_id_not_set)
                            },
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_optional_register_a_free_client_id_at),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        val animeSkipPaste: (String) -> Unit = { pasted ->
                            val refusal = apiKeyValueRejection(pasted)
                            if (refusal != null) {
                                animeSkipKeyRefused = refusal
                                animeSkipKeyInput = AppPreferences.getAnimeSkipClientId(context)
                                animeSkipKeySaved = animeSkipKeyInput.isNotBlank()
                            } else {
                                animeSkipKeyRefused = null
                                animeSkipKeyInput = pasted.trim()
                                AppPreferences.setAnimeSkipClientId(context, animeSkipKeyInput)
                                animeSkipKeySaved = animeSkipKeyInput.isNotBlank()
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            // Masked with a reveal chip, like every other credential
                            // here: this screen is on a TV in a room. The id is not
                            // a high-value secret, but it is the viewer's own
                            // registration and is treated like the rest.
                            KBSecretField(
                                value = animeSkipKeyInput,
                                semanticsLabel = stringResource(R.string.settings_anime_skip_client_id),
                                openKeyboardOnFocus = false,
                                revealable = !kidsKeysHidden,
                                onValueChange = {
                                    animeSkipKeyInput = it.trim()
                                    animeSkipKeySaved = false
                                },
                                placeholder = stringResource(R.string.settings_paste_client_id),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = animeSkipFocusRequester,
                                onDone = {
                                    val refusal = apiKeyValueRejection(animeSkipKeyInput)
                                    if (refusal != null) {
                                        animeSkipKeyRefused = refusal
                                        animeSkipKeyInput = AppPreferences.getAnimeSkipClientId(context)
                                        animeSkipKeySaved = animeSkipKeyInput.isNotBlank()
                                    } else {
                                        animeSkipKeyRefused = null
                                        AppPreferences.setAnimeSkipClientId(context, animeSkipKeyInput)
                                        animeSkipKeySaved = animeSkipKeyInput.isNotBlank()
                                    }
                                },
                                onFocusChanged = { focusedNow ->
                                    // Save on focus loss too — remote users often
                                    // just navigate away after pasting.
                                    if (!focusedNow) {
                                        val refusal = apiKeyValueRejection(animeSkipKeyInput)
                                        if (refusal != null) {
                                            animeSkipKeyRefused = refusal
                                            animeSkipKeyInput = AppPreferences.getAnimeSkipClientId(context)
                                            animeSkipKeySaved = animeSkipKeyInput.isNotBlank()
                                        } else {
                                            animeSkipKeyRefused = null
                                            AppPreferences.setAnimeSkipClientId(
                                                context,
                                                animeSkipKeyInput
                                            )
                                            animeSkipKeySaved = animeSkipKeyInput.isNotBlank()
                                        }
                                    }
                                },
                                onClear = { animeSkipPaste("") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(onPaste = animeSkipPaste, backToField = animeSkipFocusRequester)
                        }
                        if (animeSkipKeySaved) {
                            // No VERIFY action: the only way to test a client id is
                            // to spend a lookup, and the rates are unpublished.
                            Text(
                                text = stringResource(R.string.settings_saved_anime_episodes_can_now_use_anime),
                                color = KBAccentText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                        KeyRefusalLine(animeSkipKeyRefused)
                    }
                }

                // ── THESPORTSDB KEY (optional) ──────────────────────
                // The Hub's second sports source ships the published free test
                // key, so this row is the opposite of the others in this pane: a
                // blank field is a working Hub. A paid key (thesportsdb.com,
                // $9/mo) buys the viewer's own 100 req/min instead of the shared
                // 30, and fills more of each league's table. It SYNCS.
                Spacer(modifier = Modifier.height(12.dp))
                val theSportsDbFocusRequester = remember { FocusRequester() }
                KBCard(
                    onClick = { theSportsDbFocusRequester.requestFocus() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (theSportsDbKeySaved) {
                                stringResource(R.string.settings_thesportsdb_personal_key_set)
                            } else {
                                stringResource(R.string.settings_thesportsdb_personal_key_not_set_free_key)
                            },
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_optional_the_hub_reads_thesportsdb_with_its),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        val theSportsDbPaste: (String) -> Unit = { pasted ->
                            val refusal = apiKeyValueRejection(pasted)
                            if (refusal != null) {
                                theSportsDbKeyRefused = refusal
                                theSportsDbKeyInput = AppPreferences.getTheSportsDbKey(context)
                                theSportsDbKeySaved = theSportsDbKeyInput.isNotBlank()
                            } else {
                                theSportsDbKeyRefused = null
                                theSportsDbKeyInput = pasted.trim()
                                AppPreferences.setTheSportsDbKey(context, theSportsDbKeyInput)
                                theSportsDbKeySaved = theSportsDbKeyInput.isNotBlank()
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            KBSecretField(
                                value = theSportsDbKeyInput,
                                semanticsLabel = stringResource(R.string.settings_thesportsdb_key),
                                openKeyboardOnFocus = false,
                                revealable = !kidsKeysHidden,
                                onValueChange = {
                                    theSportsDbKeyInput = it.trim()
                                    theSportsDbKeySaved = false
                                },
                                placeholder = stringResource(R.string.settings_paste_key),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = theSportsDbFocusRequester,
                                onDone = {
                                    val refusal = apiKeyValueRejection(theSportsDbKeyInput)
                                    if (refusal != null) {
                                        theSportsDbKeyRefused = refusal
                                        theSportsDbKeyInput = AppPreferences.getTheSportsDbKey(context)
                                        theSportsDbKeySaved = theSportsDbKeyInput.isNotBlank()
                                    } else {
                                        theSportsDbKeyRefused = null
                                        AppPreferences.setTheSportsDbKey(context, theSportsDbKeyInput)
                                        theSportsDbKeySaved = theSportsDbKeyInput.isNotBlank()
                                    }
                                },
                                onFocusChanged = { focusedNow ->
                                    // Save on focus loss too — remote users often
                                    // just navigate away after pasting.
                                    if (!focusedNow) {
                                        val refusal = apiKeyValueRejection(theSportsDbKeyInput)
                                        if (refusal != null) {
                                            theSportsDbKeyRefused = refusal
                                            theSportsDbKeyInput = AppPreferences.getTheSportsDbKey(context)
                                            theSportsDbKeySaved = theSportsDbKeyInput.isNotBlank()
                                        } else {
                                            theSportsDbKeyRefused = null
                                            AppPreferences.setTheSportsDbKey(
                                                context,
                                                theSportsDbKeyInput
                                            )
                                            theSportsDbKeySaved = theSportsDbKeyInput.isNotBlank()
                                        }
                                    }
                                },
                                onClear = { theSportsDbPaste("") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(onPaste = theSportsDbPaste, backToField = theSportsDbFocusRequester)
                        }
                        if (theSportsDbKeySaved) {
                            Text(
                                text = stringResource(R.string.settings_saved_the_hub_now_reads_thesportsdb_with),
                                color = KBAccentText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                        KeyRefusalLine(theSportsDbKeyRefused)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                        item(key = "integrations-subtitles") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // ── OPENSUBTITLES KEY (in-player subtitle search) ─────────
                val subsFocusRequester = remember { FocusRequester() }
                KBCard(
                    onClick = { subsFocusRequester.requestFocus() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_opensubtitles_api_key),
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_free_key_from_opensubtitles_com_adds_search),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        val subsPaste: (String) -> Unit = paste@{ pasted ->
                            if (kidsKeysHidden) return@paste
                            val refusal = apiKeyValueRejection(pasted)
                            if (refusal != null) {
                                subsKeyRefused = refusal
                                subsKeyInput = AppPreferences.getOpensubtitlesApiKey(context)
                                subsKeySaved = subsKeyInput.isNotBlank()
                            } else {
                                subsKeyRefused = null
                                subsKeyInput = pasted.trim()
                                AppPreferences.setOpensubtitlesApiKey(context, subsKeyInput)
                                subsKeySaved = subsKeyInput.isNotBlank()
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            // Masked by default, reveal chip beside it - see
                            // KBSecretField; the saved/verify paths still read
                            // the real key string, and kidsKeysHidden drops the
                            // chip on a kids profile.
                            KBSecretField(
                                value = subsKeyInput,
                                semanticsLabel = stringResource(R.string.settings_opensubtitles_api_key),
                                openKeyboardOnFocus = false,
                                revealable = !kidsKeysHidden,
                                // B5: on a kids profile the OpenSubtitles key is
                                // view-only - it cannot be cleared or replaced.
                                readOnly = kidsKeysHidden,
                                onValueChange = {
                                    if (!kidsKeysHidden) {
                                        subsKeyInput = it.trim()
                                        subsKeySaved = false
                                    }
                                },
                                placeholder = stringResource(R.string.settings_paste_key),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = subsFocusRequester,
                                onDone = {
                                    if (!kidsKeysHidden) {
                                        val refusal = apiKeyValueRejection(subsKeyInput)
                                        if (refusal != null) {
                                            subsKeyRefused = refusal
                                            subsKeyInput = AppPreferences.getOpensubtitlesApiKey(context)
                                            subsKeySaved = subsKeyInput.isNotBlank()
                                        } else {
                                            subsKeyRefused = null
                                            AppPreferences.setOpensubtitlesApiKey(context, subsKeyInput)
                                            subsKeySaved = subsKeyInput.isNotBlank()
                                        }
                                    }
                                },
                                onFocusChanged = { focusedNow ->
                                    if (!kidsKeysHidden && !focusedNow) {
                                        val refusal = apiKeyValueRejection(subsKeyInput)
                                        if (refusal != null) {
                                            subsKeyRefused = refusal
                                            subsKeyInput = AppPreferences.getOpensubtitlesApiKey(context)
                                            subsKeySaved = subsKeyInput.isNotBlank()
                                        } else {
                                            subsKeyRefused = null
                                            AppPreferences.setOpensubtitlesApiKey(context, subsKeyInput)
                                            subsKeySaved = subsKeyInput.isNotBlank()
                                        }
                                    }
                                },
                                onClear = if (kidsKeysHidden) null else ({ subsPaste("") })
                            )
                            if (!kidsKeysHidden) {
                                Spacer(modifier = Modifier.width(8.dp))
                                KBPasteChip(onPaste = subsPaste, backToField = subsFocusRequester)
                            }
                        }
                        if (subsKeySaved) {
                            Text(
                                text = stringResource(R.string.settings_saved_the_search_entry_appears_in_the),
                                color = KBAccentText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                        KeyRefusalLine(subsKeyRefused)
                    }
                }

                // ── FANART.TV PERSONAL KEY (artwork: 2-day delay instead of 7) ──
                //
                // Optional, and the only fanart credential a viewer ever holds:
                // the app's own project key ships in the build (a public
                // identifier, like TMDB's), and this row is the user's own key
                // beside it. It buys the Personal tier's 2-day artwork delay
                // instead of the project tier's 7 days - nothing else. Synced
                // with the other account keys, so it is pasted once for the whole
                // account (spec 2026-11-13, F2).
                Spacer(modifier = Modifier.height(12.dp))
                val fanartFocusRequester = remember { FocusRequester() }
                // Keyed on the profile like every other key field on this
                // screen: the API-key store is per profile (see
                // AppPreferences.apiKeyPrefs), even though the key itself
                // travels with the account's key blob.
                var fanartKeyInput by remember(profileRowKey) {
                    mutableStateOf(AppPreferences.getFanartClientKey(context))
                }
                // B4: saved status reads the real stored state, not always false.
                var fanartKeySaved by remember(profileRowKey) {
                    mutableStateOf(AppPreferences.getFanartClientKey(context).isNotBlank())
                }
                var fanartKeyRefused by remember(profileRowKey) { mutableStateOf<String?>(null) }
                val commitFanartKey: (String) -> Unit = { value ->
                    val refusal = apiKeyValueRejection(value)
                    if (refusal != null) {
                        fanartKeyRefused = refusal
                        fanartKeyInput = AppPreferences.getFanartClientKey(context)
                        fanartKeySaved = fanartKeyInput.isNotBlank()
                    } else {
                        fanartKeyRefused = null
                        val key = value.trim()
                        fanartKeyInput = key
                        AppPreferences.setFanartClientKey(context, key)
                        fanartKeySaved = key.isNotBlank()
                    }
                }
                KBCard(
                    onClick = { fanartFocusRequester.requestFocus() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_fanart_tv_personal_key),
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_your_own_fanart_tv_key_new_artwork),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            KBSecretField(
                                value = fanartKeyInput,
                                semanticsLabel = stringResource(R.string.settings_fanart_tv_personal_key),
                                openKeyboardOnFocus = false,
                                revealable = !kidsKeysHidden,
                                onValueChange = {
                                    fanartKeyInput = it.trim()
                                    fanartKeySaved = false
                                },
                                placeholder = stringResource(R.string.settings_paste_key),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = fanartFocusRequester,
                                onDone = { commitFanartKey(fanartKeyInput) },
                                onFocusChanged = { focusedNow ->
                                    if (!focusedNow) commitFanartKey(fanartKeyInput)
                                },
                                onClear = { commitFanartKey("") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(
                                onPaste = { pasted -> commitFanartKey(pasted) },
                                backToField = fanartFocusRequester
                            )
                        }
                        if (fanartKeySaved) {
                            Text(
                                text = stringResource(R.string.settings_saved_artwork_now_arrives_on_the_2),
                                color = KBAccentText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                        KeyRefusalLine(fanartKeyRefused)
                    }
                }

                // ── THETVDB SUBSCRIBER PIN (audit 2026-12-15) ──────────
                // Two optional fields, one provider. The KEY is blank by
                // default and then the build's own project key is used; a
                // viewer who registered their own TVDB key pastes it here and
                // it takes precedence (TvdbConfig.apiKey(context)). The PIN
                // belongs to whichever key is in use and is only needed when
                // that key is a user-supported one - TVDB's login carries a
                // `pin` only when one is configured.
                //
                // Both setters existed with no caller and no row before this
                // (audit 2026-12-15), so neither value could ever be entered.
                Spacer(modifier = Modifier.height(12.dp))
                // Tests the pair now stored and remembers the verdict under its
                // digest (spec 2026-12-14, F1). Only a USER pair is probed: the
                // app's own key needs no check. Never logs or echoes a value.
                val probeTvdb: () -> Unit = {
                    val creds = TvdbConfig.credentials(context)
                    if (!creds.isUser) {
                        tvdbStatus = TvdbVerifyStatus.UNCHECKED
                        tvdbUnreachableReason = null
                    } else {
                        tvdbChecking = true
                        tvdbStatus = TvdbVerifyStatus.UNCHECKED
                        tvdbVerifyScope.launch {
                            val probe = TvdbApiClient.probe(creds.apiKey, creds.pin)
                            when (probe.result) {
                                TvdbProbeResult.WORKING -> {
                                    AppPreferences.markTvdbVerified(context, creds.fingerprint)
                                    tvdbUnreachableReason = null
                                    tvdbStatus = TvdbVerifyStatus.WORKING
                                }
                                TvdbProbeResult.REJECTED -> {
                                    AppPreferences.markTvdbRejected(context, creds.fingerprint)
                                    tvdbUnreachableReason = null
                                    tvdbStatus = TvdbVerifyStatus.REJECTED
                                }
                                // The service could not be asked: the pair is
                                // unproven, not refused. Name it unreachable so
                                // the viewer does not chase key approval (F3).
                                TvdbProbeResult.UNREACHABLE -> {
                                    val reason = probe.errorClass ?: "unknown"
                                    AppPreferences.markTvdbUnreachable(
                                        context,
                                        creds.fingerprint,
                                        reason
                                    )
                                    tvdbUnreachableReason = reason
                                    tvdbStatus = TvdbVerifyStatus.UNCHECKED
                                }
                            }
                            tvdbChecking = false
                        }
                    }
                }
                // One commit path for the three ways a field saves itself
                // (paste, IME done, losing focus), like the keys above. A real
                // change also drops the cached TVDB session and park window,
                // because the token in hand was minted by a login that carried
                // the old credentials - then probes the new pair. An absurd
                // value (a pasted report) is refused with a message and the
                // field goes back to the key already on record (follow-up 4).
                var tvdbKeyRefused by remember { mutableStateOf<String?>(null) }
                val commitTvdbKey: (String) -> Unit = { value ->
                    val refusal = apiKeyValueRejection(value)
                    if (refusal != null) {
                        tvdbKeyRefused = refusal
                        tvdbKeyInput = AppPreferences.getTvdbApiKey(context)
                        tvdbKeySaved = tvdbKeyInput.isNotBlank()
                    } else {
                        tvdbKeyRefused = null
                        val key = value.trim()
                        val changed = key != AppPreferences.getTvdbApiKey(context)
                        tvdbKeyInput = key
                        AppPreferences.setTvdbApiKey(context, key)
                        tvdbKeySaved = key.isNotBlank()
                        if (changed) {
                            TvdbApiClient.forgetSession(context)
                            com.kennyb1201.kbstream.work.TvdbUpdatesWorker.schedule(context)
                            probeTvdb()
                        }
                    }
                }
                // The built-in leg's verdict (F0/F1 follow-up 2): shown whether
                // or not a user key is saved, because the app key is what a
                // blank pair uses and what a refused user key falls back to.
                // Drawn INSIDE the key card (follow-up 3, 2026-12-15): the TV
                // pane is a LazyColumn that scrolls by focus, and a bare line
                // under the card is not a focus stop - it could sit past the
                // bottom edge whenever the card was the focused row. The card
                // is the focus stop, so its own line always comes with it.
                // Never the value.
                TvdbKeyFieldCard(
                    title = stringResource(R.string.settings_thetvdb_api_key),
                    description = stringResource(R.string.settings_use_your_own_thetvdb_com_key_for),
                    placeholder = stringResource(R.string.settings_paste_key),
                    savedNote = stringResource(R.string.settings_saved_tvdb_now_uses_your_key),
                    status = when {
                        tvdbChecking -> stringResource(R.string.settings_checking)
                        tvdbStatus == TvdbVerifyStatus.WORKING ->
                            stringResource(R.string.settings_working_tvdb_accepted_this_key)
                        tvdbStatus == TvdbVerifyStatus.REJECTED ->
                            stringResource(R.string.settings_rejected_tvdb_refused_it_orders_use_the)
                        tvdbStatus == TvdbVerifyStatus.UNCHECKED && tvdbUnreachableReason != null ->
                            tvdbUnreachableLine(tvdbUnreachableReason)
                        else -> null
                    },
                    statusWarning = !tvdbChecking &&
                        (tvdbStatus == TvdbVerifyStatus.REJECTED ||
                            (tvdbStatus == TvdbVerifyStatus.UNCHECKED &&
                                tvdbUnreachableReason != null)),
                    input = tvdbKeyInput,
                    saved = tvdbKeySaved,
                    revealable = !kidsKeysHidden,
                    onInput = {
                        tvdbKeyInput = it.trim()
                        tvdbKeySaved = false
                    },
                    onCommit = commitTvdbKey,
                    appKeyLine = tvdbAppKeyLine(tvdbAppKey),
                    appKeyWorking = tvdbAppKey == TvdbAppKeyState.WORKING,
                    refusal = tvdbKeyRefused
                )
                // The PIN only means something once a key exists - the build's
                // or the viewer's. With neither, the episode-order row is not
                // offered either (TvdbConfig's F4), so a PIN field would be a
                // control for a feature that does not exist on this box.
                // Asked without a Context on purpose: the build's key is a
                // constant, and the field's own text is already in state, so
                // this needs no prefs read on every recomposition of the pane.
                if (TvdbConfig.isConfigured || tvdbKeyInput.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    var tvdbPinRefused by remember { mutableStateOf<String?>(null) }
                    val commitTvdbPin: (String) -> Unit = { value ->
                        val refusal = apiKeyValueRejection(value)
                        if (refusal != null) {
                            tvdbPinRefused = refusal
                            tvdbPinInput = AppPreferences.getTvdbPin(context)
                            tvdbPinSaved = tvdbPinInput.isNotBlank()
                        } else {
                            tvdbPinRefused = null
                            val pin = value.trim()
                            val changed = pin != AppPreferences.getTvdbPin(context)
                            tvdbPinInput = pin
                            AppPreferences.setTvdbPin(context, pin)
                            com.kennyb1201.kbstream.work.TvdbUpdatesWorker.schedule(context)
                            tvdbPinSaved = pin.isNotBlank()
                            if (changed) {
                                TvdbApiClient.forgetSession(context)
                                probeTvdb()
                            }
                        }
                    }
                    TvdbKeyFieldCard(
                        title = stringResource(R.string.settings_thetvdb_subscriber_pin),
                        description = stringResource(R.string.settings_needed_only_with_a_user_supported_tvdb),
                        placeholder = stringResource(R.string.settings_paste_pin),
                        savedNote = stringResource(R.string.settings_saved_the_next_tvdb_read_logs_in),
                        input = tvdbPinInput,
                        saved = tvdbPinSaved,
                        revealable = !kidsKeysHidden,
                        onInput = {
                            tvdbPinInput = it.trim()
                            tvdbPinSaved = false
                        },
                        onCommit = commitTvdbPin,
                        refusal = tvdbPinRefused
                    )
                }

                // Auto-fetch Subtitles moved to the Subtitles pane (settings reorg
                // §7.1, §3.5): it is subtitle behaviour, not an account or an API
                // key, and it reads the language row that now sits beside it.

                // ── TORBOX KEY (cached-status badges in the picker) ────
                Spacer(modifier = Modifier.height(12.dp))
                val torboxFocusRequester = remember { FocusRequester() }
                KBCard(
                    onClick = { torboxFocusRequester.requestFocus() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                        .searchAnchor(SettingsSearchIndex.entryForLabel("TorBox API Key"))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_torbox_api_key),
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_optional_from_torbox_app_account_api_adds),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        // One commit path for all three ways this field saves
                        // itself (paste, IME done, losing focus). A key entered
                        // AFTER the library switch was already on is the moment
                        // that round first becomes possible: the switch's own
                        // call skipped it while the key was blank, and nothing
                        // else looked again until the next launch - so the key
                        // and the schedule have to move together here. Only a
                        // real change arms a round, so tabbing through the field
                        // does not fire one.
                        val commitTorboxKey: (String) -> Unit = { value ->
                            val refusal = apiKeyValueRejection(value)
                            if (refusal != null) {
                                torboxKeyRefused = refusal
                                torboxKeyInput = AppPreferences.getTorboxApiKey(context)
                                torboxKeySaved = torboxKeyInput.isNotBlank()
                            } else {
                                torboxKeyRefused = null
                                val key = value.trim()
                                val changed = key != AppPreferences.getTorboxApiKey(context)
                                torboxKeyInput = key
                                AppPreferences.setTorboxApiKey(context, key)
                                torboxKeySaved = key.isNotBlank()
                                if (changed && key.isNotBlank() &&
                                    AppPreferences.getTorboxLibrarySync(context)
                                ) {
                                    com.kennyb1201.kbstream.work.TorBoxLibraryWorker
                                        .syncScheduleForPrefs(context, runImmediate = true)
                                }
                            }
                        }
                        val torboxPaste: (String) -> Unit = { pasted ->
                            commitTorboxKey(pasted)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            // Masked by default, reveal chip beside it - see
                            // KBSecretField; kidsKeysHidden drops the chip on a
                            // kids profile.
                            KBSecretField(
                                value = torboxKeyInput,
                                semanticsLabel = stringResource(R.string.settings_torbox_api_key),
                                openKeyboardOnFocus = false,
                                revealable = !kidsKeysHidden,
                                onValueChange = {
                                    torboxKeyInput = it.trim()
                                    torboxKeySaved = false
                                },
                                placeholder = stringResource(R.string.settings_paste_key),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = torboxFocusRequester,
                                onDone = { commitTorboxKey(torboxKeyInput) },
                                onFocusChanged = { focusedNow ->
                                    if (!focusedNow) commitTorboxKey(torboxKeyInput)
                                },
                                onClear = { commitTorboxKey("") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(onPaste = torboxPaste, backToField = torboxFocusRequester)
                        }
                        if (torboxKeySaved) {
                            // The same VERIFY the MDBList card has, for a sharper
                            // reason: both TorBox features fail soft, so a key
                            // TorBox rejects looked exactly like a working one
                            // from here - no Cached chip, no library rows, no
                            // message. The probe reads the account's own library
                            // route and names the outcome (or the HTTP code),
                            // which is the one fact neither feature reports.
                            // Seeded from the REMEMBERED answer, so a key this
                            // device already probed says so as soon as the row
                            // appears instead of dropping back to "Saved" every
                            // time Settings is reopened (see
                            // AppPreferences.isTorboxVerified). Composed fresh on
                            // every entry, and whenever the key is re-saved after
                            // an edit - which is exactly when a different key
                            // must stop borrowing the old answer.
                            var torboxVerify by remember {
                                mutableStateOf<Pair<String?, String?>?>(
                                    if (AppPreferences.isTorboxVerified(context)) {
                                        TORBOX_VERIFIED_MARKER to null
                                    } else {
                                        null
                                    }
                                )
                            }
                            var torboxVerifying by remember { mutableStateOf(false) }
                            val torboxVerifyScope = rememberCoroutineScope()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .fillMaxWidth()
                            ) {
                                Text(
                                    text = when {
                                        torboxVerifying -> stringResource(R.string.settings_verifying)
                                        torboxVerify?.first == TORBOX_VERIFIED_MARKER ->
                                            stringResource(R.string.settings_verified_this_tv_checked_this_key_cached)
                                        torboxVerify?.first != null -> TorBoxCopy.text(
                                            R.string.torbox_settings_connected,
                                            "Connected — ${torboxVerify?.first}",
                                            torboxVerify?.first.orEmpty()
                                        )
                                        torboxVerify?.second != null ->
                                            torboxVerify?.second ?: ""
                                        else -> TorBoxCopy.text(
                                            R.string.torbox_settings_saved,
                                            "Saved — cached sources are badged in " +
                                                "the stream picker."
                                        )
                                    },
                                    color = if (torboxVerify?.second != null) KBTextLo else KBAccentText,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                KBButton(
                                    label = if (torboxVerifying) stringResource(R.string.settings_verifying_2) else stringResource(R.string.settings_verify),
                                    labelColor = KBAccentText,
                                    onClick = {
                                        torboxVerifying = true
                                        torboxVerify = null
                                        torboxVerifyScope.launch {
                                            val verdict = TorBoxClient.verifyKey(context)
                                            // Remembered past this screen (and past
                                            // the app) when the key answered, and
                                            // forgotten when it was rejected: the
                                            // row must not claim a verification
                                            // that no longer holds.
                                            if (verdict.first != null) {
                                                AppPreferences.markTorboxVerified(context)
                                            } else {
                                                AppPreferences.clearTorboxVerification(context)
                                            }
                                            torboxVerify = verdict
                                            torboxVerifying = false
                                        }
                                    }
                                )
                            }
                            TorBoxAccountStatusLine(
                                key = AppPreferences.getTorboxApiKey(context),
                                refreshToken = torboxVerify
                            )
                        }
                        KeyRefusalLine(torboxKeyRefused)
                    }
                }

                            }
                        }
                        item(key = "integrations-torbox") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // ── TORBOX & LIBRARY ──────────────────────────────────
                // (settings reorg §3.4, M4): this replaces the deleted
                // "Subtitles & Debrid" header, which named a concern that
                // contributed exactly one row - and that row (Auto-fetch
                // Subtitles) now lives in the Subtitles pane. What is left is
                // one question: what a working TorBox key enables. The
                // order is the one the viewer needs it in - the switch that
                // turns the round on, what the last round did plus the manual
                // resync, the rows no rule can attribute, then the one switch
                // that lets the app WRITE to the account.
                SettingsSectionHeader(stringResource(R.string.settings_section_torbox_library))
                Spacer(modifier = Modifier.height(12.dp))
                // Turning the sync OFF is the only moment its own writes can
                // honestly be taken back - it adds titles to THIS profile's My
                // List, and untoggling used to leave every one of them behind
                // with nothing anywhere saying where they came from. The
                // question is asked BEFORE the switch moves, defaults to
                // keeping them, and counts only rows the sync itself wrote
                // (see LocalLibraryStore.torboxSyncedCount).
                var torboxRemoveCount by remember { mutableStateOf(0) }
                fun applyTorboxLibrarySync(enabled: Boolean) {
                    torboxLibrarySync = enabled
                    AppPreferences.setTorboxLibrarySync(context, enabled)
                    com.kennyb1201.kbstream.work.TorBoxLibraryWorker
                        .syncScheduleForPrefs(context, runImmediate = enabled)
                }
                ToggleRow(
                    label = stringResource(R.string.settings_add_torbox_cloud_to_library),
                    description = stringResource(R.string.settings_add_your_torbox_library_to_my_list),
                    checked = torboxLibrarySync,
                    onToggle = { enabled ->
                        val synced = if (enabled) 0 else {
                            LocalLibraryStore.torboxSyncedCount(context)
                        }
                        if (synced > 0) {
                            torboxRemoveCount = synced
                        } else {
                            applyTorboxLibrarySync(enabled)
                        }
                    }
                )
                if (torboxRemoveCount > 0) {
                    TorBoxRemoveSyncedDialog(
                        count = torboxRemoveCount,
                        onKeep = { torboxRemoveCount = 0 },
                        onRemove = {
                            LocalLibraryStore.removeTorboxSynced(context)
                            torboxRemoveCount = 0
                            applyTorboxLibrarySync(false)
                        }
                    )
                }

                // What the last round actually did, and the manual escape for
                // marks this device should never have written. Both read the
                // round's own record, because "nothing appeared in the Library"
                // used to be the same absence whether the round was off,
                // keyless, empty, all-handled or simply not matching - and the
                // one thing that can tell them apart is a round that says so.
                //
                // The line follows the record LIVE: a round can file while this
                // pane is open (the Resync below is one), and keying the read on
                // the prefs revision alone meant the press showed the previous
                // round until the viewer left Settings and came back.
                val torboxRoundRevision by TorBoxSyncStatus.revision
                    .collectAsStateWithLifecycle()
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
                // Batch A4: kids profiles never see a cloud browser/add/review door.
                val torboxKidsHidden = settingsKidsGate.profile?.let {
                    it.kidsMaxAge != null && !it.guest
                } == true
                // The rows the rule refuses to guess about, resolved against the
                // list as it stands now (see TorBoxReview).
                val torboxReviewRows = remember(
                    profileRowKey,
                    syncedRevision,
                    torboxRoundRevision,
                    torboxResumeTick
                ) {
                    TorBoxReview.rows(context)
                }
                // The record's own size, which is what the round filed - the
                // row offers the review whenever the record is non-empty, and
                // the dialog reconciles it with the rows that still resolve.
                val torboxReviewFiled = remember(
                    profileRowKey,
                    syncedRevision,
                    torboxRoundRevision,
                    torboxResumeTick
                ) {
                    TorBoxReview.filedCount(context)
                }
                var torboxReviewOpen by remember(profileRowKey) { mutableStateOf(false) }
                var torboxReviewRemoved by remember { mutableIntStateOf(0) }
                // The row's gate is the WORKER's gate (switch on AND a key
                // present), so a press can never fire a round the worker would
                // refuse - and a disabled row cannot look like a broken one.
                val torboxResyncReady = remember(syncedRevision) {
                    AppPreferences.getTorboxLibrarySync(context) &&
                        AppPreferences.getTorboxApiKey(context).isNotBlank()
                }
                Text(
                    text = torboxSyncStatusLine(
                        torboxLastRound,
                        pendingReview = torboxReviewRows.size
                    ),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                KBCard(
                    onClick = {
                        if (torboxResyncReady) {
                            com.kennyb1201.kbstream.work.TorBoxLibraryWorker.resyncNow(context)
                        }
                    },
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (torboxResyncReady) KBSurfaceRaised else KBSurface,
                                KBShapeRow
                            )
                            .alpha(if (torboxResyncReady) 1f else 0.45f)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_resync_torbox_cloud),
                            color = if (torboxResyncReady) KBTextHi else KBTextLo,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_forgets_what_this_device_has_already_checked),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                // ── TORBOX: THE ROWS NO RULE CAN ATTRIBUTE ─────────────
                // The field case in one row. A cloud title in this profile's
                // list that no profile has watched and no sibling lists is not
                // distinguishable from one of the viewer's own unwatched cloud
                // titles, so the round keeps it and queues it here; this is the
                // only place a decision can be made about it. It mirrors the
                // cleanup's own tombstoning path, so a confirmed removal does
                // not come back on the next round or on a TV pull.
                val torboxReviewRowFocus = remember { FocusRequester() }
                val torboxReviewScope = rememberCoroutineScope()
                if (torboxReviewFiled > 0 && !torboxKidsHidden) {
                    Spacer(modifier = Modifier.height(6.dp))
                    KBCard(
                        onClick = { torboxReviewOpen = true },
                        shape = KBShapeRow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(torboxReviewRowFocus)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(KBSurfaceRaised, KBShapeRow)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = pluralStringResource(
                                    R.plurals.settings_torbox_review_filed,
                                    torboxReviewFiled,
                                    torboxReviewFiled
                                ),
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = stringResource(R.string.settings_in_your_torbox_cloud_and_in_my),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
                if (torboxReviewRemoved > 0 && !torboxKidsHidden) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.settings_torbox_review_removed,
                            torboxReviewRemoved,
                            torboxReviewRemoved
                        ),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
                if (torboxReviewOpen && !torboxKidsHidden) {
                    TorBoxReviewDialog(
                        rows = torboxReviewRows,
                        filedCount = torboxReviewFiled,
                        onKeep = {
                            torboxReviewOpen = false
                            restoreTorBoxDoorFocus(torboxReviewScope, torboxReviewRowFocus)
                        },
                        onRemove = { selected ->
                            torboxReviewRemoved = TorBoxReview.remove(
                                context = context,
                                store = TorBoxCloudStore(context),
                                rows = selected,
                                identity = com.kennyb1201.kbstream.data.debrid.TorBoxWriteIdentity.capture(context)
                            )
                            torboxReviewOpen = false
                            restoreTorBoxDoorFocus(torboxReviewScope, torboxReviewRowFocus)
                        }
                    )
                }

                // ── TORBOX: ADD A MISSING TORRENT ON PLAY ──────────────
                // Off by default, and the one switch here that lets the app
                // WRITE to the viewer's TorBox account, and CACHED ONLY (spec
                // S2/D7): TorBox Instant serves only torrents its cache already
                // holds, so this switch registers one of THOSE in the account
                // and plays it. Nothing that is not already cached is ever
                // added - the toggle used to be named for a power the API does
                // not have (see TorBoxResolve).
                Spacer(modifier = Modifier.height(12.dp))
                ToggleRow(
                    label = stringResource(R.string.settings_add_cached_torrents_to_torbox_on_play),
                    // The one-sentence rewrite (5bff3dc95) dropped the guarantee
                    // half of this row, and the guarantee is the whole point:
                    // the API cannot add a torrent that is not already cached, so
                    // a row that only promised "plays at once" promised a power
                    // it does not have (spec 9.2).
                    // The guarantee stays on one line: it is the sentence the
                    // contract pins, and splitting it across a concatenation
                    // would make the row say it while the source cannot be
                    // searched for it.
                    // One sentence (the settings copy rule), and it still states
                    // the guarantee spec 9.2 exists for: the API cannot add a
                    // torrent that is not already cached.
                    description = stringResource(R.string.settings_add_cached_torrents_to_torbox_on_play_2),
                    checked = torboxResolveCreate,
                    onToggle = {
                        torboxResolveCreate = it
                        AppPreferences.setTorboxResolveCreate(context, it)
                    }
                )

                // ── TORBOX: CACHED SOURCES ONLY IN THE PICKER ─────────
                // The listing's filter (spec F1). Off by default, and the
                // description says exactly what it does NOT do, because
                // "cached" here is about seeing, not about playing: resolving
                // and auto-play were already cached-only on their own terms
                // (see TorBoxResolve, AutoplayWalk).
                Spacer(modifier = Modifier.height(12.dp))
                ToggleRow(
                    label = stringResource(R.string.settings_cached_sources_only),
                    description = stringResource(R.string.settings_only_show_sources_torbox_already_has_so),
                    checked = torboxCachedOnly,
                    onToggle = {
                        torboxCachedOnly = it
                        AppPreferences.setTorboxCachedOnly(context, it)
                    }
                )

                // ── TORBOX: THE ACCOUNT'S OWN FILES IN THE PICKER ─────
                // Off by default (spec F4a). With it on, a file downloaded
                // straight into TorBox - which no add-on returns, so the hash
                // match never sees it - appears in the episode's picker. With it
                // off, the picker only offers the one row that says such a file
                // exists, so nothing is added to a list that did not ask for it.
                Spacer(modifier = Modifier.height(12.dp))
                ToggleRow(
                    label = stringResource(R.string.settings_torbox_cloud_files_in_stream_picker),
                    description = stringResource(R.string.settings_show_files_already_in_your_torbox_cloud),
                    checked = torboxCloudRows,
                    onToggle = {
                        torboxCloudRows = it
                        AppPreferences.setTorboxCloudRows(context, it)
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (!torboxKidsHidden) {
                val torboxCloudRowFocus = remember { FocusRequester() }
                val torboxCloudScope = rememberCoroutineScope()
                NavigationRow(
                    label = stringResource(R.string.settings_torbox_cloud_files),
                    description = if (torboxKeySaved) {
                        stringResource(R.string.settings_see_everything_in_your_torbox_cloud_play)
                    } else {
                        stringResource(R.string.settings_add_a_torbox_api_key_first)
                    },
                    enabled = torboxKeySaved,
                    focusRequester = torboxCloudRowFocus,
                    onClick = { if (torboxKeySaved) torboxCloudOpen = true }
                )
                if (torboxCloudOpen && !torboxKidsHidden) {
                    TorBoxCloudListDialog(
                        onDismiss = {
                            torboxCloudOpen = false
                            restoreTorBoxDoorFocus(torboxCloudScope, torboxCloudRowFocus)
                        },
                        onOpen = { type, id, title, season, episode, file ->
                            torboxCloudOpen = false
                            restoreTorBoxDoorFocus(torboxCloudScope, torboxCloudRowFocus)
                            onOpenTorBoxFile(type, id, title, season, episode, file)
                        }
                    )
                }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (!torboxKidsHidden) {
                val torboxWebRowFocus = remember { FocusRequester() }
                val torboxWebScope = rememberCoroutineScope()
                var torboxWebOpen by remember { mutableStateOf(false) }
                NavigationRow(
                    label = stringResource(R.string.settings_add_a_web_download),
                    description = if (torboxKeySaved) {
                        stringResource(R.string.settings_paste_a_file_host_link_and_torbox)
                    } else {
                        stringResource(R.string.settings_add_a_torbox_api_key_first)
                    },
                    enabled = torboxKeySaved,
                    focusRequester = torboxWebRowFocus,
                    onClick = { if (torboxKeySaved) torboxWebOpen = true }
                )
                if (torboxWebOpen && !torboxKidsHidden) {
                    TorBoxAddWebDownloadDialog(
                        onDismiss = {
                            torboxWebOpen = false
                            restoreTorBoxDoorFocus(torboxWebScope, torboxWebRowFocus)
                        },
                        onAdded = {
                            torboxWebOpen = false
                            restoreTorBoxDoorFocus(torboxWebScope, torboxWebRowFocus)
                        }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                val torboxMagnetRowFocus = remember { FocusRequester() }
                val torboxMagnetScope = rememberCoroutineScope()
                var torboxMagnetOpen by remember { mutableStateOf(false) }
                NavigationRow(
                    label = stringResource(R.string.torbox_web_add),
                    description = stringResource(R.string.torbox_magnet_door_description),
                    enabled = torboxKeySaved,
                    focusRequester = torboxMagnetRowFocus,
                    onClick = { if (torboxKeySaved) torboxMagnetOpen = true }
                )
                if (torboxMagnetOpen && !torboxKidsHidden) {
                    TorBoxAddMagnetDialog(
                        onDismiss = {
                            torboxMagnetOpen = false
                            restoreTorBoxDoorFocus(torboxMagnetScope, torboxMagnetRowFocus)
                        },
                        onAdded = {
                            torboxMagnetOpen = false
                            restoreTorBoxDoorFocus(torboxMagnetScope, torboxMagnetRowFocus)
                        }
                    )
                }
                }

                            }
                        }
                        item(key = "integrations-remote") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The phone remote's TV half (spec 2026-11-13, F1): the
                    // pairing code and the phones paired with this box. It sits
                    // in Integrations because that is the pane of things
                    // connected to this app, and the code has to be readable on
                    // the TV to be usable at all.
                    Spacer(modifier = Modifier.height(12.dp))
                    SettingsSectionHeader(stringResource(R.string.settings_section_phone_remote))
                    RemoteSection()
                            }
                        }
                    }
                }

                if (selectedPane == SettingsPane.COLLECTIONS) {
                SettingsSectionHeader(stringResource(R.string.settings_section_collections), first = true)

                NavigationRow(
                    label = stringResource(R.string.settings_home_collections),
                    description = stringResource(R.string.settings_import_a_collections_profile_and_arrange_pin),
                    onClick = onOpenCatalogManager
                )

                SettingsSectionHeader(stringResource(R.string.settings_section_rule_based_catalogs))

                NavigationRow(
                    label = stringResource(R.string.settings_catalogs),
                    description = stringResource(R.string.settings_build_a_catalog_from_filters_and_sort),
                    onClick = onOpenCatalogBuilder
                )
                }

                if (selectedPane == SettingsPane.DATA) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            rememberSettingsListGlide(
                                state = listState,
                                rows = LocalGlideRowRegistry.current
                            )
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "data-backup") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_backup_restore), first = true)

                NavigationRow(
                    label = stringResource(R.string.settings_export_backup),
                    description = stringResource(R.string.settings_save_this_profile_to_an_encrypted_file),
                    onClick = {
                        exportPassphrase = null
                        exportPlaintextChoice = false
                        showBackupExportDialog = true
                    }
                )

                NavigationRow(
                    label = stringResource(R.string.settings_import_backup),
                    description = stringResource(R.string.settings_restore_from_a_kbstream_backup_file),
                    onClick = {
                        launchImportBackup()
                    }
                )

                // The third way a setup arrives (spec 2026-12-08): a QR and a
                // one-time code instead of a file picker, so a fresh TV can be
                // set up from the phone that already has everything without
                // typing a manifest URL or a tracker code on a remote.
                NavigationRow(
                    label = stringResource(R.string.settings_set_up_from_another_device),
                    description = stringResource(R.string.settings_show_a_code_and_scan_it_on),
                    onClick = {
                        backupStatus = null
                        showSetupTransfer = true
                    }
                )

                // The outcome line reports on the two rows above, so it renders
                // under them rather than under History (settings reorg §9.1, O4).
                backupStatus?.let { message ->
                    Text(
                        text = message,
                        // A failure is not neutral information: "Export failed: …"
                        // rendered in the same gray as every caption. Success is
                        // the accent, failure is the danger color, and anything
                        // else (a count, an "Importing…") stays a caption.
                        color = when {
                            message.contains("failed", ignoreCase = true) -> KBDanger
                            message.startsWith("Backup") -> KBAccentText
                            else -> KBTextLo
                        },
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .padding(top = 4.dp, bottom = 8.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }

                        }
                    }
                    // Its own section (settings reorg §9.2, M10): a read-only screen
                    // does not belong under a header that also holds the destructive
                    // row.
                    item(key = "data-stats") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_viewing_stats))

                NavigationRow(
                    label = stringResource(R.string.settings_viewing_stats),
                    description = stringResource(R.string.settings_finished_episodes_movies_runtime_and_your_streak),
                    onClick = onOpenStats
                )

                // The year-round way in. The Home card is seasonal (December to
                // January) and a review someone wants to look back on in June
                // must not depend on the calendar.
                NavigationRow(
                    label = stringResource(R.string.settings_year_in_review),
                    description = stringResource(R.string.settings_this_year_or_any_past_year_with),
                    onClick = { onOpenYearReview(null) }
                )

                        }
                    }
                    item(key = "data-history") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_history))

                NavigationRow(
                    label = stringResource(R.string.settings_section_history),
                    description = stringResource(R.string.shortcut_continue_watching_long),
                    searchKey = "data.history",
                    onClick = onOpenHistory
                )

                NavigationRow(
                    label = if (clearingHistory) stringResource(R.string.settings_clearing) else stringResource(R.string.settings_clear_continue_watching),
                    description = if (clearingHistory)
                        stringResource(R.string.settings_erasing_local_resume_positions_and_watched_markers)
                    else
                        stringResource(R.string.history_clear_row_description),
                    searchKey = "data.clear-continue-watching",
                    onClick = {
                        if (clearingHistory) return@NavigationRow
                        showClearHistoryConfirm = true
                    }
                )

                if (historyClearedAt != null) {
                    Text(
                        text = historyClearOutcome
                            ?: stringResource(R.string.settings_continue_watching_cleared),
                        color = if (historyClearFailed) KBDanger else KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                    )
                }
                        }
                    }
                }
                }

                if (selectedPane == SettingsPane.PLAYBACK) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            rememberSettingsListGlide(
                                state = listState,
                                rows = LocalGlideRowRegistry.current
                            )
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "playback-engine") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // First section of the pane (settings reorg §4): the engine gates
                // the MPV video-output and Dolby Vision rows below it, so it leads.
                SettingsSectionHeader(stringResource(R.string.settings_section_player_engine), first = true)

                // C8 (audit): the External engine is not offered on a kids
                // profile, because our time locks run inside the app's own player
                // Activities - a title handed to VLC/MX plays on with bedtime and
                // the daily budget unenforced. The stored pref is coerced too
                // (see PlayerEngine.selected), so this is the UI half of one rule,
                // not the rule itself.
                val kidsProfile = com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.collectAsStateWithLifecycle().value
                    ?.kidsMaxAge != null
                val shownEngine = if (
                    kidsProfile && playerEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL
                ) {
                    AppPreferences.PLAYER_ENGINE_EXO
                } else {
                    playerEngine
                }

                Text(
                    text = stringResource(R.string.settings_playback_engine),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    // A chip row, not a primitive: the entry alone would be a
                    // result that switches pane and jumps nowhere.
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Playback engine"))
                        .padding(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.settings_which_engine_opens_a_title_exoplayer_drives),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        AppPreferences.PLAYER_ENGINE_EXO to stringResource(R.string.settings_engine_exoplayer),
                        AppPreferences.PLAYER_ENGINE_EXO_ONLY to stringResource(R.string.settings_engine_exoplayer_only),
                        AppPreferences.PLAYER_ENGINE_MPV to stringResource(R.string.settings_engine_mpv),
                        AppPreferences.PLAYER_ENGINE_EXTERNAL to stringResource(R.string.settings_engine_external)
                    )
                        .filterNot { (value, _) ->
                            kidsProfile && value == AppPreferences.PLAYER_ENGINE_EXTERNAL
                        }
                        .forEach { (value, label) ->
                        SettingsPillCard(onClick = {
                            playerEngine = value
                            AppPreferences.setPlayerEngine(context, value)
                            // Picking this engine IS picking a player, so ask
                            // which one right away when there is a choice: the
                            // alternative is handing the next title to whichever
                            // app the probe happened to find first.
                            if (value == AppPreferences.PLAYER_ENGINE_EXTERNAL &&
                                externalPlayers.size > 1
                            ) {
                                showExternalPlayerPicker = true
                            }
                        }) {
                            PillChip(label, shownEngine == value)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when (shownEngine) {
                        AppPreferences.PLAYER_ENGINE_EXO ->
                            stringResource(R.string.settings_exoplayer_switching_to_mpv_on_its_own)
                        AppPreferences.PLAYER_ENGINE_EXO_ONLY ->
                            stringResource(R.string.settings_exoplayer_only_a_stream_it_cannot_decode)
                        AppPreferences.PLAYER_ENGINE_EXTERNAL ->
                            stringResource(R.string.settings_player_external_description)
                        else ->
                            stringResource(R.string.settings_player_mpv_description)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                if (kidsProfile &&
                    playerEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL
                ) {
                    // The stored choice can predate the restriction (or arrive
                    // through a synced device): say why the title no longer goes
                    // there instead of leaving the setting silently overridden.
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_this_profile_uses_a_kids_lock_so),
                        color = KBDanger,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (shownEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL &&
                    externalPlayers.isEmpty() &&
                    customExternalPackage == null
                ) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_no_video_player_app_was_detected_on),
                        color = KBDanger,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                if (!PlayerEngine.isMpvAvailable(context)) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (Build.VERSION.SDK_INT < PlayerEngine.MIN_SDK) {
                            stringResource(
                                R.string.settings_device_android_mpv_engine,
                                Build.VERSION.RELEASE
                            )
                        } else {
                            stringResource(R.string.settings_mpv_engine_unavailable)
                        },
                        color = KBDanger,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                // Only meaningful where libmpv exists: on an older box the
                // warning above already says why MPV is not an option.
                if (PlayerEngine.isMpvAvailable(context)) {
                    Spacer(modifier = Modifier.height(8.dp))
                    ToggleRow(
                        label = stringResource(R.string.settings_play_anime_in_mpv),
                        description = stringResource(R.string.settings_opens_anime_in_the_mpv_engine_even),
                        checked = mpvForAnime,
                        onToggle = {
                            mpvForAnime = it
                            AppPreferences.setMpvForAnime(context, it)
                        }
                    )

                    // Directly under the anime row, and for the same engine
                    // choice: a 24 fps file on a panel with no 24 Hz mode shows
                    // 3:2 pulldown judder on ExoPlayer, while MPV's own
                    // presentation timing paces it cleanly (field 2026-11-23,
                    // the TCL). Read from the file's head at launch, never from
                    // a release name - see PlayerEngine.routesFilmCadenceToMpv.
                    Spacer(modifier = Modifier.height(8.dp))
                    ToggleRow(
                        label = stringResource(R.string.settings_play_24_fps_titles_in_mpv),
                        description = stringResource(R.string.settings_play_24_fps_titles_in_mpv_for),
                        checked = mpvFor24Fps1080,
                        onToggle = {
                            mpvFor24Fps1080 = it
                            AppPreferences.setMpvFor24Fps1080(context, it)
                        }
                    )

                    // The MPV engine's video output, per device. The 6.51
                    // mpvlibAndroid swap moved the black screen from one box to
                    // another, so which `vo` works cannot be pinned in code -
                    // Auto resolves it by device (see MpvVideoOutput) and the
                    // other three let a box be cycled by hand to find a working
                    // configuration, which is the whole point of the row.
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_mpv_video_output),
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .searchAnchor(
                                SettingsSearchIndex.entryForLabel("MPV video output")
                            )
                            .padding(bottom = 4.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_which_video_output_mpv_opens_with_auto),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            AppPreferences.MPV_VO_AUTO to stringResource(R.string.settings_mpv_vo_auto),
                            AppPreferences.MPV_VO_GPU to stringResource(R.string.settings_mpv_vo_gpu),
                            AppPreferences.MPV_VO_MEDIACODEC_EMBED to stringResource(R.string.settings_mpv_vo_mediacodec),
                            AppPreferences.MPV_VO_GPU_VULKAN to stringResource(R.string.settings_mpv_vo_vulkan)
                        ).forEach { (value, label) ->
                            SettingsPillCard(onClick = {
                                settingsKidsGate.gate("playback.mpv-video-output") {
                                    mpvVoMode = value
                                    AppPreferences.setMpvVoMode(context, value)
                                }
                            }) {
                                PillChip(label, mpvVoMode == value)
                            }
                        }
                    }
                }

                // Drawn when there is a player to choose from, a hand-picked app
                // to show the state of, or the engine above IS External - the
                // last case because a box whose probe found nothing is exactly
                // where the hand-picked app is the only way into this engine,
                // and the subsection would otherwise be unreachable there.
                //
                // It comes AFTER the MPV rows (settings reorg §4.1.4): the engine
                // picked at the top of the pane decides whether any of it
                // matters, so the MPV settings that engine owns come first and
                // this is the last word on "which app plays". The two toggles
                // below are gated on the External engine for the same reason -
                // they describe a hand-off that does not happen on ExoPlayer.
                if (!kidsProfile &&
                    (externalPlayers.isNotEmpty() ||
                        customExternalPackage != null ||
                        playerEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL)
                ) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_external_player),
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_which_app_plays_a_title_when_the),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    // Scrollable, not a plain Row: with several players installed
                    // and one very long label, a Row runs out of width - the last
                    // chip gets the leftover sliver, its label wraps mid-word into
                    // a tall column and the selected background fills the wrapped
                    // box (the "Vimu / Medi / a / Playe / r" tower). Against the
                    // unbounded constraint the scroller hands each item, a chip
                    // measures at its natural width, so no label can ever wrap; the
                    // D-pad walks the cards and focusing an off-screen one scrolls
                    // it into view on the standard bring-into-view.
                    //
                    // The inset is the breathing room for the focus ring: a
                    // focused KBCard scales up and draws its 2dp ring + glow
                    // OUTSIDE its layout bounds, and a scroller clips its own
                    // content, so without it the leading edge of the first (and
                    // trailing edge of the last) chip is cut flat - the same bug
                    // class as the context-menu focus clip. The padding goes
                    // AFTER the scroll, which is the only place it is inside the
                    // clip and can hold the growth; the negative offset BEFORE
                    // it cancels the inset on the outside so the chips stay
                    // flush with the label above. See KBFocusRowInset, and
                    // AddonTabs for the same pairing.
                    Row(
                        modifier = Modifier
                            .offset(x = -KBFocusRowInset)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = KBFocusRowInset),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        externalPlayers.forEach { player ->
                            SettingsPillCard(onClick = {
                                externalPackage = player.packageName
                                // A hand-picked app outranks the probe (see
                                // ExternalPlayer.target), so touching a detected
                                // chip has to drop it: a chip that stayed
                                // unselected after the press would read as a dead
                                // row.
                                customExternalPackage = null
                                customExternalLabel = null
                                AppPreferences.setCustomExternalPlayer(context, null, null)
                                // Tapping one app is an answer to "which app?", so
                                // it turns asking off: the pick is remembered and
                                // every title goes straight to it from now on.
                                externalAsk = false
                                AppPreferences.setExternalPlayer(
                                    context,
                                    player.packageName,
                                    player.label
                                )
                                AppPreferences.setExternalPlayerAsk(context, false)
                            }) {
                                PillChip(
                                    player.label,
                                    customExternalPackage == null &&
                                        externalPackage == player.packageName
                                )
                            }
                        }
                        // The way to an app no probe can see, in the same row as
                        // the detected players because it is the same choice -
                        // "which app plays this" - and because a viewer who
                        // cannot find their player among these chips has to be
                        // able to see what to do about it.
                        SettingsPillCard(onClick = { showCustomPlayerPicker = true }) {
                            PillChip(
                                label = customExternalLabel ?: stringResource(R.string.settings_choose_custom_app_2),
                                selected = customExternalPackage != null
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    // What happens on the next title, in one line: remembered and
                    // silent, asking every time, or nothing chosen yet.
                    val rememberedPlayer = externalPlayers
                        .firstOrNull { it.packageName == externalPackage }
                    // What plays next, in the same one line: the hand-picked app
                    // if there is one (it outranks the probe), else the
                    // remembered probe match, else nothing picked yet.
                    val rememberedName = customExternalPackage
                        ?.let { customExternalLabel ?: it }
                        ?: rememberedPlayer?.label
                    Text(
                        text = when {
                            externalAsk ->
                                stringResource(R.string.settings_titles_will_ask_which_app_to_use)
                            rememberedName != null -> stringResource(
                                R.string.settings_remembered_player,
                                rememberedName
                            )
                            else ->
                                stringResource(R.string.settings_nothing_picked_yet_the_first_title_opens)
                        },
                        color = if (externalAsk) KBTextLo else KBAccentText,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ToggleRow(
                        label = stringResource(R.string.settings_ask_every_time),
                        description = stringResource(R.string.settings_show_the_systems_own_chooser_for_each),
                        checked = externalAsk,
                        // Gated on the engine (settings reorg §4.1.4, O1c): this
                        // row describes a hand-off that only happens on External,
                        // and the subsection is still drawn when players are
                        // installed or a pick is stored under another engine.
                        // Dimmed and inert, never hidden, and the stored answer
                        // is kept for when the engine goes back.
                        enabled = shownEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL,
                        onToggle = {
                            externalAsk = it
                            AppPreferences.setExternalPlayerAsk(context, it)
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ToggleRow(
                        label = stringResource(R.string.settings_treat_coming_back_as_the_end),
                        // Same gate, same reason (§4.1.4, O1c).
                        enabled = shownEngine == AppPreferences.PLAYER_ENGINE_EXTERNAL,
                        description = stringResource(R.string.settings_count_leaving_the_player_as_finishing_the),
                        checked = externalTrustReturn,
                        onToggle = {
                            externalTrustReturn = it
                            AppPreferences.setExternalTrustReturn(context, it)
                        }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                        }
                    }
                    item(key = "playback-dv") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_dolby_vision_hdr))

                Text(
                    text = stringResource(R.string.settings_dolby_vision),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Dolby Vision"))
                        .padding(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.settings_handling_for_dolby_vision_files_on_tvs),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        AppPreferences.DV_COMPAT_AUTO to stringResource(R.string.settings_dv_mode_auto),
                        AppPreferences.DV_COMPAT_OFF to stringResource(R.string.settings_dv_mode_none),
                        AppPreferences.DV_COMPAT_ALL to stringResource(R.string.settings_dv_mode_strip_all)
                    ).forEach { (value, label) ->
                        SettingsPillCard(onClick = {
                            settingsKidsGate.gate("playback.dv-compat") {
                                dvCompatMode = value
                                AppPreferences.setDvCompatMode(context, value)
                            }
                        }) {
                            PillChip(label, dvCompatMode == value)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when (dvCompatMode) {
                        AppPreferences.DV_COMPAT_AUTO -> stringResource(R.string.settings_chooses_by_your_display_dolby_vision_passthrough)
                        AppPreferences.DV_COMPAT_OFF -> stringResource(R.string.settings_play_files_exactly_as_provided_device_must)
                        AppPreferences.DV_COMPAT_ALL ->
                            stringResource(R.string.settings_dv_compat_all_description)
                        else -> ""
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                if (dvCompatMode != AppPreferences.DV_COMPAT_AUTO) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when (dvCompatMode) {
                            AppPreferences.DV_COMPAT_OFF ->
                                stringResource(R.string.settings_none_passes_everything_through_the_p5_hdr10)
                            else ->
                                stringResource(R.string.settings_strip_all_strips_every_profile_the_p5)
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_p5_hdr10),
                    description = if (p5ConversionRequired) {
                        stringResource(R.string.settings_always_on_this_device_has_no_dolby)
                    } else {
                        stringResource(R.string.settings_strips_profile_5_ictcp_to_hdr10_and)
                    },
                    checked = convertP5To81,
                    enabled = dvCompatMode == AppPreferences.DV_COMPAT_AUTO &&
                        !p5ConversionRequired,
                    onToggle = {
                        convertP5To81 = it
                        AppPreferences.setConvertP5To81(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // No switch for the P5 color path any more: it runs exactly
                // while a P5 conversion does. As a standalone toggle it could
                // only misfire — with P5 left as Dolby Vision there is nothing
                // stripped for the shader to convert, and in "None" it hid the
                // player view with no renderer able to feed the GL view (a
                // black screen with audio).
                Text(
                    text = stringResource(R.string.settings_p5_color_correction_has_no_separate_switch),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_strip_hdr10),
                    description = if (dvCompatMode == AppPreferences.DV_COMPAT_OFF) {
                        stringResource(R.string.settings_remove_st_2094_40_hdr10_metadata_from)
                    } else {
                        stringResource(R.string.settings_remove_st_2094_40_hdr10_metadata_plain)
                    },
                    checked = stripHdr10Plus,
                    onToggle = {
                        stripHdr10Plus = it
                        AppPreferences.setStripHdr10Plus(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Off by default (field verdict on the F7 borrows round: the
                // overlay dimming was the thing they did not like). Both engines
                // share this chrome, so the one switch gates Exo and mpv alike.
                ToggleRow(
                    label = stringResource(R.string.settings_dim_controls_on_hdr),
                    description = stringResource(R.string.settings_lower_the_player_overlays_brightness_while_hdr),
                    checked = hdrChromeDim,
                    onToggle = {
                        hdrChromeDim = it
                        AppPreferences.setHdrChromeDim(context, it)
                    }
                )

                if (hdrChromeDim) {
                    Spacer(modifier = Modifier.height(8.dp))
                    // B4 levels, localized by Batch H4.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            PlayerHdrDim.Level.LIGHT to R.string.settings_hdr_dim_level_light,
                            PlayerHdrDim.Level.STANDARD to R.string.settings_hdr_dim_level_standard,
                            PlayerHdrDim.Level.DEEP to R.string.settings_hdr_dim_level_deep
                        ).forEach { (level, labelRes) ->
                            SettingsPillCard(onClick = {
                                hdrChromeDimLevel = level.stored
                                AppPreferences.setHdrChromeDimLevel(context, level.stored)
                            }) {
                                PillChip(stringResource(labelRes), hdrChromeDimLevel == level.stored)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                        }
                    }
                    item(key = "playback-autoplay") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_stream_picks_autoplay))

                // The master of this section leads it (settings reorg §4.3.1,
                // O5). It is NOT used to gate the rows below: they also feed the
                // manual "play next" paths, so gating them on it would switch off
                // work no auto-play setting is involved in.
                ToggleRow(
                    label = stringResource(R.string.settings_auto_play_next_episode),
                    description = stringResource(R.string.settings_continue_to_the_next_episode_when_one),
                    checked = autoPlayNext,
                    onToggle = {
                        autoPlayNext = it
                        AppPreferences.setAutoPlayNext(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Optional (2026-12-06): the preload spends one add-on request
                // per episode while the credits play, and a box on a capped
                // connection may not want that. OFF means the handoff resolves
                // exactly as it did before the preload existed. A debrid row is
                // only ever resolved when its cache already holds it, and the
                // link that mints is the one the handoff reuses, so this spends
                // no plan storage or slot and no second request.
                ToggleRow(
                    label = stringResource(R.string.settings_prewarm_next_episode),
                    description = stringResource(R.string.settings_resolve_the_next_episodes_sources_and_cache),
                    checked = prewarmNext,
                    onToggle = {
                        prewarmNext = it
                        AppPreferences.setPrewarmNextEpisode(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_auto_select_stream),
                    description = stringResource(R.string.settings_automatically_play_the_top_source_when_streams),
                    checked = autoSelectStream,
                    onToggle = {
                        autoSelectStream = it
                        AppPreferences.setAutoSelectStream(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Directly under Auto-select, because it is the same question one
                // step further in: which of the installed add-ons may that
                // automatic pick ask (spec 2026-12-14, F1). All by default, so
                // nothing changes for a viewer who never opens it, and the source
                // LIST is untouched either way - an add-on left out here still
                // shows its rows for a hand pick.
                //
                // F2 of the same spec: the row draws through [SettingsRowContent],
                // exactly as the toggles around it do, so its focus bar is the
                // same height and inset as Auto-select Stream above it. It used
                // to draw its own bare Row, which made a visibly shorter, tighter
                // bar than every neighbour.
                KBCard(
                    onClick = { autoplayAddonsOpen = true },
                    shape = KBShapeRow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(autoplayAddonsRowFocus)
                        .searchAnchor(SettingsSearchIndex.entryFor("playback.autoplay-addons"))
                ) {
                    SettingsRowContent(
                        label = stringResource(R.string.settings_autoplay_add_ons),
                        // One sentence, and no value in it: the value is drawn
                        // at the trailing edge where the toggles put their
                        // switch, so repeating it here would say it twice.
                        description = stringResource(R.string.settings_only_ticked_add_ons_may_be_picked),
                        // The search jump's flash (audit of the 2026-12-14 spec,
                        // item 3). Every other row on this page paints it -
                        // ToggleRow and NavigationRow both ask this question -
                        // so the one row added beside them being the only one
                        // that scrolled into view without a highlight was a
                        // difference the viewer could see.
                        flashing = isFlashingSetting(
                            SettingsSearchIndex.entryFor("playback.autoplay-addons")
                        )
                    ) {
                        // The value sits at the trailing edge, where a toggle's
                        // switch sits on the rows above and below: one column of
                        // state down the page.
                        Text(
                            text = autoplayAddonsValue,
                            color = KBAccentText,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Off is not just "the old way": an add-on that already filters
                // and sorts its own results (AIOStreams with a regex + SEL
                // config is the one people run) has an opinion this ranker is
                // only ever guessing at, so the description has to say which
                // side wins instead of implying the ranker is strictly better.
                ToggleRow(
                    label = stringResource(R.string.settings_stream_ranker),
                    description = stringResource(R.string.settings_reorder_sources_by_availability_resolution_and_release),
                    checked = useStreamRanker,
                    onToggle = {
                        useStreamRanker = it
                        AppPreferences.setUseStreamRanker(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                // How long Play keeps listening for more sources after the first
                // one it could start (see StreamsViewModel.resolve). This is the
                // knob for "it picked a worse source than the one further down
                // my list": the longer the wait, the more of the list is in hand
                // when the pick is made, and the later the first frame.
                //
                // A stepper with the three old presets beside it, because the
                // value is a taste with no natural steps: 4 / 10 / 20 stay one
                // press away, and anything from 1 to 30 is reachable (audit:
                // streams C1 - it was three fixed chips and nothing to read
                // them).
                Text(
                    text = stringResource(R.string.settings_auto_play_wait),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(
                            SettingsSearchIndex.entryFor("playback.autoplay-wait")
                        )
                        .padding(bottom = 4.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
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
                    SettingsPillCard(onClick = { nudgeWait(-1) }) { PillChip("\u2212", false) }
                    Text(
                        text = stringResource(
                            R.string.settings_seconds_short,
                            autoPlayWaitSec
                        ),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .background(KBSurfaceRaised, KBShapeSmall)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                if (autoPlayWaitSec <= waitRange.first) {
                                    stateDescription = waitAtMin
                                } else if (autoPlayWaitSec >= waitRange.last) {
                                    stateDescription = waitAtMax
                                }
                            }
                    )
                    SettingsPillCard(onClick = { nudgeWait(1) }) { PillChip("+", false) }
                    AppPreferences.AUTO_PLAY_WAIT_SEC_QUICK_PICKS.forEach { seconds ->
                        SettingsPillCard(onClick = {
                            autoPlayWaitSec = seconds
                            AppPreferences.setAutoPlayWaitSec(context, seconds)
                        }) {
                            PillChip(stringResource(R.string.settings_seconds_short, seconds), autoPlayWaitSec == seconds)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.settings_auto_play_wait_description,
                        AppPreferences.AUTO_PLAY_WAIT_SEC_MIN,
                        AppPreferences.AUTO_PLAY_WAIT_SEC_MAX
                    ),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                Spacer(modifier = Modifier.height(12.dp))

                // A ceiling on what auto-play starts, distinct from the ranker
                // above: the ranker weighs this device's decode headroom, this
                // is what the viewer says the *network* can take tonight. The
                // picker is untouched - every source stays listed and playable
                // by hand; only the automatic head is capped.
                Text(
                    text = stringResource(R.string.settings_max_auto_play_quality),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(
                            SettingsSearchIndex.entryFor("playback.max-auto-play-quality")
                        )
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The stored value is the cap constant itself, not the
                    // chip's position: the two agreed by luck, and a list that
                    // ever gains a tier (1440p) would silently write "4K"
                    // when the viewer pressed "1080p". The phone picker passes
                    // the constant the same way.
                    listOf(
                        stringResource(R.string.settings_quality_cap_auto) to AutoPlayQuality.CAP_AUTO,
                        stringResource(R.string.settings_quality_cap_4k) to AutoPlayQuality.CAP_2160,
                        stringResource(R.string.settings_quality_cap_1080p) to AutoPlayQuality.CAP_1080,
                        stringResource(R.string.settings_quality_cap_720p) to AutoPlayQuality.CAP_720
                    ).forEach { (label, cap) ->
                        SettingsPillCard(onClick = {
                            maxAutoPlayQuality = cap
                            AppPreferences.setMaxAutoPlayQuality(context, cap)
                        }) {
                            PillChip(label, maxAutoPlayQuality == cap)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when (maxAutoPlayQuality) {
                        AutoPlayQuality.CAP_2160 ->
                            stringResource(R.string.settings_auto_play_may_start_anything_up_to)
                        AutoPlayQuality.CAP_1080 ->
                            stringResource(R.string.settings_auto_play_never_starts_above_1080p_a)
                        AutoPlayQuality.CAP_720 ->
                            stringResource(R.string.settings_auto_play_never_starts_above_720p_a)
                        else ->
                            stringResource(R.string.settings_auto_play_takes_whatever_the_ranker_puts_first)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_rendition_cap_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_next_episode_popup),
                    description = stringResource(R.string.settings_show_the_next_episode_with_a_countdown),
                    checked = nextEpisodePopup,
                    onToggle = {
                        nextEpisodePopup = it
                        AppPreferences.setNextEpisodePopup(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                EndPanelPointRow(
                    label = stringResource(R.string.settings_next_episode_popup_point),
                    hint = stringResource(R.string.settings_how_far_into_the_episode_the_card),
                    selected = nextEpisodePopupPoint,
                    enabled = nextEpisodePopup,
                    chip = { text, isSelected -> PillChip(text, isSelected) },
                    onPick = { point ->
                        nextEpisodePopupPoint = point
                        AppPreferences.setNextEpisodePopupPointTenths(context, point)
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_because_you_watched),
                    description = stringResource(R.string.settings_recommend_what_to_watch_next_as_a),
                    checked = becauseYouWatched,
                    onToggle = {
                        becauseYouWatched = it
                        AppPreferences.setBecauseYouWatched(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                EndPanelPointRow(
                    label = stringResource(R.string.settings_because_you_watched_point),
                    hint = stringResource(R.string.settings_how_far_into_the_title_the_picks),
                    selected = becauseYouWatchedPoint,
                    enabled = becauseYouWatched,
                    chip = { text, isSelected -> PillChip(text, isSelected) },
                    onPick = { point ->
                        becauseYouWatchedPoint = point
                        AppPreferences.setBecauseYouWatchedPointTenths(context, point)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_prefer_binge_group),
                    description = stringResource(R.string.settings_continue_on_the_same_link_as_the),
                    checked = bingeGroupPrefer,
                    onToggle = {
                        bingeGroupPrefer = it
                        AppPreferences.setBingeGroupPrefer(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_reuse_binge_group),
                    description = stringResource(R.string.settings_when_no_stream_carries_the_previous_group),
                    checked = bingeGroupReuse,
                    // Gated on the master above (settings reorg §4.3.10, O1b): a
                    // fallback for a preference that is off is a switch that
                    // changes nothing, and it was writable while off. Dimmed and
                    // inert, value kept.
                    enabled = bingeGroupPrefer,
                    onToggle = {
                        bingeGroupReuse = it
                        AppPreferences.setBingeGroupReuse(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_binge_fallback),
                    description = stringResource(R.string.settings_auto_play_the_top_ranked_source_when),
                    checked = bingeGroupFallback,
                    // Same master, same reason (§4.3.11, O1b).
                    enabled = bingeGroupPrefer,
                    onToggle = {
                        bingeGroupFallback = it
                        AppPreferences.setBingeGroupFallback(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_are_you_still_there),
                    description = stringResource(R.string.settings_after_several_auto_played_episodes_in_a),
                    checked = stillTherePrompt,
                    onToggle = {
                        stillTherePrompt = it
                        AppPreferences.setStillTherePrompt(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.settings_still_there_prompt_after),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                // Gated on the prompt above (settings reorg §4.3.13, O1a): the
                // chips wrote while the prompt was off, so a count could be "set"
                // for a prompt that never fires. Dimmed + inert rather than hidden,
                // and the stored count is kept so turning the prompt back on
                // restores the viewer's own answer.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val countChipModifier = if (stillTherePrompt) Modifier else Modifier.alpha(0.4f)
                    listOf(2L, 3L, 5L, 8L).forEach { count ->
                        SettingsPillCard(
                            modifier = countChipModifier,
                            onClick = {
                                if (!stillTherePrompt) return@SettingsPillCard
                                stillThereEpisodes = count
                                AppPreferences.setStillThereEpisodes(context, count)
                            }
                        ) {
                            PillChip(stringResource(R.string.settings_eps_count, count), stillThereEpisodes == count)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))

                        }
                    }
                    item(key = "playback-skipping") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_skipping_frame_rate))

                // F1: recap and outro own toggles, migrated from the bundled
                // intro/credits values; search keys keep each row classed.
                ToggleRow(
                    label = stringResource(R.string.settings_auto_skip_recaps),
                    description = stringResource(R.string.settings_skip_recap_segments_automatically),
                    checked = autoSkipRecap,
                    searchKey = "playback.skip-recaps",
                    onToggle = {
                        autoSkipRecap = it
                        AppPreferences.setAutoSkipRecap(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_auto_skip_intros),
                    description = stringResource(R.string.settings_skip_intro_segments_when_a_matching_marker),
                    checked = autoSkipIntro,
                    searchKey = "playback.skip-intros",
                    onToggle = {
                        autoSkipIntro = it
                        AppPreferences.setAutoSkipIntro(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_auto_skip_credits),
                    description = stringResource(R.string.settings_jump_to_the_next_episode_at_the),
                    checked = autoSkipCredits,
                    searchKey = "playback.skip-credits",
                    onToggle = {
                        autoSkipCredits = it
                        AppPreferences.setAutoSkipCredits(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_auto_skip_outros),
                    description = stringResource(R.string.settings_skip_outro_segments_automatically),
                    checked = autoSkipOutro,
                    searchKey = "playback.skip-outros",
                    onToggle = {
                        autoSkipOutro = it
                        AppPreferences.setAutoSkipOutro(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // F6: scrub snap, default on.
                ToggleRow(
                    label = stringResource(R.string.settings_chapter_scrub_snap),
                    description = stringResource(R.string.settings_chapter_scrub_snap_desc),
                    checked = chapterScrubSnap,
                    searchKey = "playback.chapter-scrub-snap",
                    onToggle = {
                        chapterScrubSnap = it
                        AppPreferences.setChapterScrubSnap(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // F3/F4: per-profile wrong-timing suppressions; Clear restores
                // every hidden segment on this profile, and each row restores
                // one item on its own.
                NavigationRow(
                    label = if (confirmClearHiddenSkip) {
                        stringResource(R.string.settings_tap_again_to_confirm)
                    } else {
                        stringResource(
                            R.string.settings_hidden_skip_segments_clear,
                            hiddenSkipCount
                        )
                    },
                    description = (if (hiddenSkipCount > 0) {
                        stringResource(R.string.settings_restore_segments_hidden_with_wrong_timing)
                    } else {
                        stringResource(R.string.settings_no_skip_segments_are_hidden_for_this)
                    }) + "\n" + stringResource(R.string.settings_skip_wrong_timing_hint),
                    searchLabel = stringResource(R.string.settings_hidden_skip_segments),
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
                    Spacer(modifier = Modifier.height(4.dp))
                    NavigationRow(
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

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_match_content_frame_rate),
                    description = stringResource(R.string.settings_match_the_tvs_refresh_rate_to_the),
                    checked = matchFrameRate,
                    onToggle = {
                        matchFrameRate = it
                        AppPreferences.setMatchFrameRate(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_prefer_24_hz_over_23_976_hz),
                    description = stringResource(R.string.settings_ask_for_24_hz_instead_of_23),
                    checked = preferWholeFrameRate,
                    onToggle = {
                        preferWholeFrameRate = it
                        AppPreferences.setPreferWholeFrameRate(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                FrameRateDiagnosticRow(enabled = matchFrameRate)

                // ── STREAM BADGES (KB-compatible packs) ────────────────
                // Moved out of Integrations (settings reorg §4.5, §3.5, Q2):
                // stream badges decorate the rows in the stream picker, so they
                // are found by a viewer in playback, not in accounts. The eye
                // badge went the other way - it decorates posters, so it lives
                // in Interface's Posters section.
                        }
                    }
                    item(key = "playback-badges") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_stream_badges))

                val badgeFocusRequester = remember { FocusRequester() }
                var badgesAboveFile by remember(syncedRevision) {
                    mutableStateOf(AppPreferences.getBadgesAboveFile(context))
                }
                KBCard(
                    onClick = { badgeFocusRequester.requestFocus() },
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeRow)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_stream_badges),
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_import_a_kb_compatible_badge_pack_json),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 2.dp)
                        )

                        // Persistent status: seeded from the saved pack so the
                        // imported-state line survives leaving and re-entering
                        // settings (the OMDb "Saved" parity). Import/remove then
                        // update it live.
                        // Keyed like the pack URL beside it: the status
                        // describes THAT profile's pack, so it re-seeds with it.
                        // The count is a CACHED read and the compile is warmed
                        // off Main (spec F1/F2): reading the pack here used to
                        // parse the whole JSON and recompile every regex during
                        // composition. The line shows the last compiled count
                        // (0 on a cold cache) and corrects itself when the
                        // off-Main warm answers.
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
                        // Import errors win; otherwise the seeded line comes
                        // from the store, with the count the warm above knows.
                        val badgeStatusLine = badgeStatus ?: when {
                            StreamBadgeEngine.hasPack(context) ->
                                // A cold count is 0, not a pack with no filters
                                // (an empty pack is refused at import): say the
                                // pack is there and let the warm add the count.
                                if (badgeFilterCount > 0) {
                                    stringResource(
                                        R.string.settings_badge_pack_imported_filters,
                                        badgeFilterCount
                                    )
                                } else {
                                    stringResource(R.string.settings_badge_pack_imported)
                                }
                            // The store says this was a REMOVAL, not a device
                            // that never had a pack, so the line survives
                            // leaving Settings - and reads the same when
                            // the removal arrived from the other device.
                            StreamBadgeEngine.wasRemoved(context) -> badgeRemovedText
                            else -> null
                        }
                        var badgeImporting by remember { mutableStateOf(false) }
                        val scope = rememberCoroutineScope()

                        fun importBadgePack() {
                            if (badgePackInput.isNotBlank() && !badgeImporting) {
                                badgeImporting = true
                                scope.launch {
                                    // Null means success: the revision tick
                                    // re-runs the warm above and the seeded
                                    // line reports the imported count.
                                    badgeStatus = StreamBadgeEngine
                                        .importFromUrl(context, badgePackInput)
                                    badgeImporting = false
                                }
                            }
                        }

                        // Shared KB field: identical to OMDb (focus via card OK,
                        // PASTE chip, Enter = import, D-pad escape).
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth()
                        ) {
                            KBTextField(
                                value = badgePackInput,
                                openKeyboardOnFocus = false,
                                onValueChange = {
                                    badgePackInput = it.trim()
                                    badgeStatus = null
                                },
                                placeholder = stringResource(R.string.settings_https_stream_badges_json),
                                modifier = Modifier.weight(1f).settingsTextEntryHold(),
                                focusRequester = badgeFocusRequester,
                                onDone = { importBadgePack() }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            KBPasteChip(onPaste = { pasted ->
                                badgePackInput = pasted.trim()
                                badgeStatus = null
                            })
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            KBCard(
                                onClick = { importBadgePack() },
                                modifier = Modifier
                                    .background(KBSurfaceRaised, KBShapeSmall)
                            ) {
                                Text(
                                    text = if (badgeImporting) stringResource(R.string.bingecat_lists_importing_line) else stringResource(R.string.settings_import),
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                            if (StreamBadgeEngine.hasPack(context)) {
                                KBCard(
                                    onClick = {
                                        StreamBadgeEngine.clearPack(context)
                                        // The field is remembered state seeded once
                                        // from the store, so clearing the store does
                                        // not move it: REMOVE used to leave the old
                                        // URL on screen until Settings was left and
                                        // re-entered.
                                        badgePackInput = ""
                                        badgeStatus = badgeRemovedText
                                    },
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .background(KBSurfaceRaised, KBShapeSmall)
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_remove),
                                        color = KBTextLo,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        badgeStatusLine?.let {
                            Text(
                                text = it,
                                color = if (it.startsWith(stringResource(R.string.settings_badge_pack_imported))) KBAccentText else KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                }

                // One pref for both surfaces: this controls the chips in the
                // player's source picker and in the streams screen, since both
                // list the same sources. ON = above the file name (the default).
                // The same 8dp beat every other ToggleRow in this pane gets:
                // without it this row sat 4dp tighter to the one above than its
                // neighbours did.
                Spacer(modifier = Modifier.height(8.dp))
                ToggleRow(
                    label = stringResource(R.string.settings_badges_above_the_file_name),
                    description = stringResource(R.string.settings_show_badge_chips_above_a_sources_name),
                    checked = badgesAboveFile,
                    onToggle = {
                        badgesAboveFile = it
                        AppPreferences.setBadgesAboveFile(context, it)
                    }
                )
                        }
                    }
                }
                }

                if (selectedPane == SettingsPane.INTERFACE) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            rememberSettingsListGlide(
                                state = listState,
                                rows = LocalGlideRowRegistry.current
                            )
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "interface-notifications") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_notifications), first = true)
                ToggleRow(
                    label = stringResource(R.string.settings_youtube_po_token),
                    description = stringResource(R.string.settings_youtube_po_token_desc),
                    checked = youtubePoToken,
                    onToggle = {
                        youtubePoToken = it
                        AppPreferences.setYouTubePoTokenEnabled(context, it)
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_new_episode_notifications),
                    description = if (!notificationsAllowed) {
                        stringResource(R.string.settings_alerts_when_a_new_episode_of_a)
                    } else {
                        stringResource(R.string.settings_alerts_when_a_new_episode_of_a_2)
                    },
                    checked = newEpisodeNotifications,
                    onToggle = { enabled ->
                        newEpisodeNotifications = enabled
                        AppPreferences.setNewEpisodeNotifications(context, enabled)
                        // The pref alone changes nothing on its own: switching
                        // off has to cancel the scheduled round, and switching
                        // on should alert about an episode that already aired
                        // rather than waiting up to 12h for the next window.
                        runCatching {
                            com.kennyb1201.kbstream.work.NewEpisodeWorker.syncScheduleForPrefs(
                                context,
                                runImmediate = enabled
                            )
                        }
                        // Android 13+ needs the runtime grant; asking on the
                        // enabling tap is the only moment it makes sense.
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching {
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                        }
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_live_tv_reminder_alerts),
                    description = if (!notificationsAllowed) {
                        stringResource(R.string.settings_alerts_when_a_program_you_set_a)
                    } else {
                        stringResource(R.string.settings_alerts_when_a_program_you_set_a_2)
                    },
                    checked = liveReminderNotifications,
                    onToggle = { enabled ->
                        liveReminderNotifications = enabled
                        AppPreferences.setLiveReminderNotifications(context, enabled)
                        // Both halves of the toggle are real work: off cancels
                        // every armed alert, on re-arms the reminders that
                        // haven't started yet.
                        runCatching {
                            com.kennyb1201.kbstream.work.ReminderWorker.syncSchedule(
                                context,
                                enabled
                            )
                        }
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching {
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                        }
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                        }
                    }
                    item(key = "interface-theme") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_theme))
                val themeKidsProfile = com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.collectAsStateWithLifecycle().value?.kidsMaxAge != null
                Text(
                    text = stringResource(R.string.settings_dark_only_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                if (themeKidsProfile) {
                    Text(
                        text = stringResource(R.string.settings_kids_appearance_own_profile),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                AccentColorPicker()

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_amoled_black),
                    description = stringResource(R.string.settings_use_true_black_backgrounds_on_oled_screens),
                    checked = amoledBlack,
                    searchKey = "interface.amoled",
                    onToggle = {
                        amoledBlack = it
                        AppPreferences.setAmoledBlack(context, it)
                        refreshThemeMirrors(context)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_pure_black_surface),
                    description = stringResource(R.string.settings_also_paint_cards_and_panels_true_black),
                    checked = pureBlackSurface && amoledBlack,
                    checkedOverride = if (amoledBlack) null else false,
                    searchKey = "interface.pure-black",
                    onToggle = {
                        pureBlackSurface = it
                        AppPreferences.setPureBlackSurface(context, it)
                        refreshThemeMirrors(context)
                    },
                    enabled = amoledBlack
                )

                Spacer(modifier = Modifier.height(8.dp))

                // A display-format choice, not a hero-trailer one: moved here
                // from the Hero section (settings reorg §8.2, M8).
                ToggleRow(
                    label = stringResource(R.string.settings_24_hour_clock),
                    description = stringResource(R.string.settings_show_every_clock_in_24_hour_format),
                    checked = use24hClock,
                    searchKey = "interface.24h-clock",
                    onToggle = {
                        use24hClock = it
                        AppPreferences.setUse24HourClock(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Renamed with that move (settings reorg §8.3): the clock left,
                // so the header names what is actually in the section.
                // No source row (spec 2026-11-12): every trailer resolves IMDb's
                // own MP4 first and falls back to YouTube, unconditionally. The
                // toggle only ever made trailers worse with no upside, so the
                // behaviour is the rule and there is nothing here to turn off.
                        }
                    }
                    item(key = "interface-hero-trailers") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_hero_trailers))

                ToggleRow(
                    label = stringResource(R.string.settings_hero_trailer_autoplay),
                    description = stringResource(R.string.settings_auto_play_the_home_hero_trailer_after),
                    checked = heroTrailerAutoplay,
                    onToggle = {
                        heroTrailerAutoplay = it
                        AppPreferences.setHeroTrailerAutoplay(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                HeroTrailerDelayRow(
                    selectedMs = heroTrailerDelay,
                    enabled = heroTrailerAutoplay,
                    chip = { text, isSelected -> PillChip(text, isSelected) },
                    onPick = { ms ->
                        heroTrailerDelay = ms
                        AppPreferences.setHeroTrailerDelayMs(context, ms)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_mute_hero_trailers),
                    description = stringResource(R.string.settings_play_hero_trailers_without_sound),
                    checked = heroTrailerMuted,
                    onToggle = {
                        heroTrailerMuted = it
                        AppPreferences.setHeroTrailerMuted(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // ── THE TV SCREENSAVER ──────────────────────────────
                // The TVs' own idle overlay, not the platform's daydream: the
                // toggle lives here because a fullscreen takeover has to be
                // opted into, and it is on the TV page only (the phone's own
                // screen timeout owns that surface). It covers Home and a
                // title's page. Device-local, like the panel geometry prefs:
                // this TV's wait applies to whoever is watching it.
                        }
                    }
                    item(key = "interface-screensaver") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_screensaver))

                ToggleRow(
                    label = stringResource(R.string.settings_tv_screensaver),
                    // Every surface the host arms on: Home's rails, the
                    // Library and the Browse pages (spec 2026-11-29), the TV
                    // Detail page and this page.
                    description = stringResource(R.string.settings_show_title_artwork_when_home_library_browse),
                    checked = screensaverEnabled,
                    onToggle = { enabled ->
                        screensaverEnabled = enabled
                        AppPreferences.setScreensaverEnabled(context, enabled)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ScreensaverTimeoutRow(
                    selectedMinutes = screensaverTimeoutMinutes,
                    enabled = screensaverEnabled,
                    chip = { text, isSelected -> PillChip(text, isSelected) },
                    onPick = { minutes ->
                        screensaverTimeoutMinutes = minutes
                        AppPreferences.setScreensaverTimeoutMinutes(context, minutes)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // ── HOW THE REMOTE MOVES THE FOCUS ─────────────────────
                // This row used to sit under Home Rails (settings reorg
                // §8.4 put it with the rows it acted on). The 2026-12-05
                // all-screens pass made the same hold work on the Library,
                // Browse, Search rails and Settings' own panes (see
                // rememberHoldToGlide at each host), so it is no longer a
                // Home rail switch: it is the input behaviour of every
                // scrolling surface, and it says so from its own section.
                        }
                    }
                    item(key = "interface-navigation") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_navigation))

                ToggleRow(
                    label = stringResource(R.string.settings_hold_to_glide),
                    description = stringResource(R.string.settings_hold_a_direction_to_glide_through_rows),
                    checked = holdToGlide,
                    onToggle = {
                        holdToGlide = it
                        AppPreferences.setHoldToGlide(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                        }
                    }
                    item(key = "interface-home-rails") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_home_rails))

                ToggleRow(
                    label = stringResource(R.string.settings_show_catalog_type_on_home_rails),
                    description = stringResource(R.string.settings_add_movies_series_all_after_each_rail),
                    checked = railShowType,
                    onToggle = {
                        railShowType = it
                        AppPreferences.setHomeRailShowCatalogType(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_show_addon_name_on_home_rails),
                    description = stringResource(R.string.settings_start_each_rail_title_with_its_add),
                    checked = railShowAddon,
                    onToggle = {
                        railShowAddon = it
                        AppPreferences.setHomeRailShowAddonName(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Both hide switches join the rails they filter (settings reorg
                // §8.4, M7): they act on the Home catalog rails, not on how a
                // poster is drawn, so they no longer sit under Posters.
                ToggleRow(
                    label = stringResource(R.string.settings_hide_unreleased_titles),
                    // Series, too, since 2026-12-07: the switch used to say
                    // "movies" and exempt shows, which is how an unreleased
                    // series reached the billboard. A series is hidden only
                    // when it has not started airing.
                    description = stringResource(R.string.settings_hides_movies_still_in_theaters_or_not),
                    checked = railHideUpcoming,
                    onToggle = {
                        railHideUpcoming = it
                        AppPreferences.setHomeRailHideUpcoming(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Only the catalog rails: Continue Watching, Up Next and the
                // Upcoming schedule stay, because a title that is finished is
                // exactly the one whose next episode someone came home for.
                ToggleRow(
                    label = stringResource(R.string.settings_hide_watched_titles_on_home_rails),
                    description = stringResource(R.string.settings_hide_finished_titles_from_the_home_catalog),
                    checked = railHideWatched,
                    onToggle = {
                        railHideWatched = it
                        AppPreferences.setHomeRailHideWatched(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Their own section (settings reorg §8.5, M7): these two shape
                // add-on SEARCH rails, which is a different surface from Home.
                        }
                    }
                    item(key = "interface-search-rails") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_search_rails))

                ToggleRow(
                    label = stringResource(R.string.settings_show_catalog_type_on_search_rails),
                    description = stringResource(R.string.settings_add_movies_series_all_after_add_on),
                    checked = searchRailShowType,
                    onToggle = {
                        searchRailShowType = it
                        AppPreferences.setSearchRailShowCatalogType(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_show_addon_name_on_search_rails),
                    description = stringResource(R.string.settings_start_add_on_search_rail_titles_with),
                    checked = searchRailShowAddon,
                    onToggle = {
                        searchRailShowAddon = it
                        AppPreferences.setSearchRailShowAddonName(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Renamed with the split (settings reorg §8.6): the browsing rows
                // that gave it half its name left for their own section below.
                        }
                    }
                    item(key = "interface-posters") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_posters))

                // F6 experiment (2026-11-20), rescoped 2026-11-21: the switch
                // now covers the two full-bleed heroes only. A global one was
                // measured on the TCL and lost - hardware decoded faster per
                // image but an evicted hardware bitmap's pixels are native, so
                // nothing collected them and 53MB of dead art sat outside the
                // cache budget until the system trimmed the rail mid-scroll
                // (see data/image/BackdropArt).
                //
                // Read when the image loader is built, so the change lands on
                // the next launch - which is how the A/B is measured.
                // Per profile, like the rest of the device-local rows: only the
                // loader's read timing (next launch) is device-wide.
                var softwareImageBitmaps by remember(profileRowKey) {
                    mutableStateOf(AppPreferences.getSoftwareImageBitmaps(context))
                }
                ToggleRow(
                    label = stringResource(R.string.settings_software_image_decoding),
                    description = if (softwareImageBitmaps) {
                        stringResource(R.string.settings_home_and_detail_backdrops_decode_in_software)
                    } else {
                        stringResource(R.string.settings_home_and_detail_backdrops_decode_as_hardware)
                    },
                    checked = softwareImageBitmaps,
                    onToggle = { enabled ->
                        softwareImageBitmaps = enabled
                        AppPreferences.setSoftwareImageBitmaps(context, enabled)
                    }
                )

                ToggleRow(
                    label = stringResource(R.string.settings_poster_titles),
                    description = stringResource(R.string.settings_show_the_title_under_posters),
                    checked = captionTitle,
                    onToggle = {
                        captionTitle = it
                        AppPreferences.setPosterCaptionTitle(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_poster_years),
                    description = stringResource(R.string.settings_show_the_release_year_under_posters),
                    checked = captionYear,
                    onToggle = {
                        captionYear = it
                        AppPreferences.setPosterCaptionYear(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_poster_star_ratings),
                    description = stringResource(R.string.settings_show_the_star_rating_under_posters),
                    checked = captionRating,
                    onToggle = {
                        captionRating = it
                        AppPreferences.setPosterCaptionRating(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))
                // F6/I6: paints the candidate captions, size, border, edge and
                // landscape shape before any choice commits.
                PosterCaptionPreview(
                    title = captionTitle,
                    year = captionYear,
                    rating = captionRating,
                    posterSize = posterSizeIdx,
                    posterBorder = posterBorderIdx,
                    posterEdge = posterEdgeIdx,
                    landscape = landscapeCards || landscapePosters,
                    focusable = true
                )

                Spacer(modifier = Modifier.height(10.dp))

                val posterSizeEntry = SettingsSearchIndex.entryFor("interface.poster-size")
                val posterSizeFlashing = isFlashingSetting(posterSizeEntry)
                Text(
                    text = stringResource(R.string.settings_poster_size),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(posterSizeEntry)
                        .background(
                            if (posterSizeFlashing) KBAccent.copy(alpha = 0.25f) else Color.Transparent
                        )
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        R.string.settings_poster_size_small,
                        R.string.settings_poster_size_medium,
                        R.string.settings_poster_size_large
                    ).forEachIndexed { index, labelRes ->
                        SettingsPillCard(onClick = {
                            posterSizeIdx = index
                            AppPreferences.setPosterSize(context, index.toLong())
                        }) {
                            PillChip(stringResource(labelRes), posterSizeIdx == index)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // ── Home layout (spec: Home second layout - Spotlight) ─────
                //
                // TV only: the phone Home never offers this and is unchanged.
                // Per-PROFILE (see AppPreferences.getHomeLayout), so the value
                // here is the profile this Settings screen was opened on - the
                // switch itself is the same as before, it just writes that
                // profile's file. It does sync, TV to TV.
                var homeLayoutChoice by remember(syncedRevision) {
                    mutableStateOf(HomeLayout.fromStored(AppPreferences.getHomeLayout(context)))
                }
                var expandDelayChoice by remember(syncedRevision) {
                    mutableLongStateOf(
                        HomeExpandDelay.normalize(AppPreferences.getHomeCardExpandMs(context))
                    )
                }
                Text(
                    text = stringResource(R.string.settings_home_layout),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryFor("interface.home-layout"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeLayout.entries.forEach { layout ->
                        SettingsPillCard(onClick = {
                            homeLayoutChoice = layout
                            AppPreferences.setHomeLayout(context, layout.stored)
                        }) {
                            PillChip(stringResource(layout.labelRes), homeLayoutChoice == layout)
                        }
                    }
                }
                Text(
                    text = stringResource(homeLayoutChoice.descriptionRes),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))

                // The Spotlight card's dwell. "No expand" changes nothing else
                // about the layout - the billboard and the rails stay.
                Text(
                    text = stringResource(R.string.settings_card_expand_delay),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryFor("interface.card-expand-delay"))
                        .padding(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.settings_how_long_a_card_holds_focus_in),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                HomeExpandDelay.OPTIONS_MS.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { option ->
                            SettingsPillCard(onClick = {
                                expandDelayChoice = option
                                AppPreferences.setHomeCardExpandMs(context, option)
                            }) {
                                PillChip(HomeExpandDelay.label(option), expandDelayChoice == option)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Spacer(modifier = Modifier.height(10.dp))

                // ── The Spotlight billboard's controls ─────────────────────
                //
                // The phone keeps its own controls in the Home manager dialog;
                // these write the SAME prefs, so one billboard answers to one
                // set of values (see the phone's BillboardSectionMobile).
                BillboardSettingsSection(syncedRevision = syncedRevision)

                Spacer(modifier = Modifier.height(10.dp))

                val borderEntry = SettingsSearchIndex.entryFor("interface.poster-border")
                val borderFlashing = isFlashingSetting(borderEntry)
                Text(
                    text = stringResource(R.string.settings_poster_border),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(borderEntry)
                        .background(
                            if (borderFlashing) KBAccent.copy(alpha = 0.25f) else Color.Transparent
                        )
                        .padding(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.settings_a_faint_edge_around_every_poster_so),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.kennyb1201.kbstream.ui.components.PosterBorder.entries.forEachIndexed {
                            index,
                            option ->
                        SettingsPillCard(onClick = {
                            posterBorderIdx = index
                            AppPreferences.setPosterBorderStrength(context, index)
                        }) {
                            PillChip(stringResource(option.labelRes), posterBorderIdx == index)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                val edgesEntry = SettingsSearchIndex.entryFor("interface.poster-edges")
                val edgesFlashing = isFlashingSetting(edgesEntry)
                Text(
                    text = stringResource(R.string.settings_poster_edges),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(edgesEntry)
                        .background(
                            if (edgesFlashing) KBAccent.copy(alpha = 0.25f) else Color.Transparent
                        )
                        .padding(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.settings_the_corner_shape_of_every_poster_tile),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.kennyb1201.kbstream.ui.components.PosterEdge.entries.forEachIndexed {
                            index,
                            option ->
                        SettingsPillCard(onClick = {
                            posterEdgeIdx = index
                            AppPreferences.setPosterEdge(context, index)
                        }) {
                            PillChip(stringResource(option.labelRes), posterEdgeIdx == index)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_landscape_cards_on_home_rails),
                    description = stringResource(R.string.settings_show_landscape_cards_with_a_small_logo),
                    checked = landscapeCards,
                    searchKey = "interface.landscape-home",
                    onToggle = {
                        landscapeCards = it
                        AppPreferences.setHomeLandscapeCards(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_landscape_posters_everywhere),
                    description = stringResource(R.string.settings_use_landscape_cards_with_a_small_logo),
                    checked = landscapePosters,
                    searchKey = "interface.landscape-everywhere",
                    onToggle = {
                        landscapePosters = it
                        AppPreferences.setLandscapePosters(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_eye_badge_for_in_progress_shows),
                    description = stringResource(R.string.settings_mark_posters_for_shows_you_have_started),
                    checked = partialWatchBadge,
                    onToggle = {
                        partialWatchBadge = it
                        AppPreferences.setPosterPartialWatchBadge(context, it)
                    }
                )

                // New section (settings reorg §8.7, M8): content and browsing
                // behaviour, grouped separately from how a poster is drawn. TV
                // carries no episode-layout row here - TV Detail does not read
                // that key, and a row that changes nothing is worse than none.
                        }
                    }
                    item(key = "interface-detail") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_detail_episodes_browse))

                ToggleRow(
                    label = stringResource(R.string.settings_where_to_watch),
                    description = stringResource(R.string.settings_show_where_this_title_is_available_on),
                    checked = watchProviders,
                    onToggle = {
                        watchProviders = it
                        AppPreferences.setWatchProvidersEnabled(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_spoiler_free_episodes),
                    description = stringResource(R.string.settings_hide_titles_and_stills_of_episodes_you),
                    checked = spoilerFree,
                    onToggle = {
                        spoilerFree = it
                        AppPreferences.setSpoilerFree(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(
                        R.string.settings_only_show_language_titles,
                        AppLanguage.filterLanguageName(appLanguage)
                    ),
                    description = stringResource(
                        R.string.settings_limit_browse_chips_to_language_catalogs,
                        AppLanguage.filterLanguageName(appLanguage)
                    ),
                    searchLabel = stringResource(R.string.settings_english_only_browse_discover),
                    checked = browseEnglishOnly,
                    onToggle = {
                        browseEnglishOnly = it
                        AppPreferences.setBrowseEnglishOnly(context, it)
                    }
                )
                        }
                    }
                }
                }

                if (selectedPane == SettingsPane.HIDDEN) {
                    HiddenTitlesSection()
                }

                if (selectedPane == SettingsPane.RATED) {
                    RatedTitlesSection()
                }

                if (selectedPane == SettingsPane.VIDEO) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            rememberSettingsListGlide(
                                state = listState,
                                rows = LocalGlideRowRegistry.current
                            )
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "video-audio") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The audio section moved here from Playback (settings reorg §5,
                // M3): the pane is called "Video & Audio", and the tuning lived in
                // the pane that plays the title rather than the one that configures
                // it. Rows and their order are unchanged.
                SettingsSectionHeader(stringResource(R.string.settings_section_audio), first = true)

                Text(
                    text = stringResource(R.string.settings_audio_decoder),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Audio Decoder"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.settings_audio_decoder_device_only),
                        stringResource(R.string.settings_audio_decoder_prefer_device),
                        stringResource(R.string.settings_audio_decoder_prefer_app)
                    ).forEachIndexed { index, label ->
                        SettingsPillCard(onClick = {
                            settingsKidsGate.gate("video.audio-decoder") {
                                audioDecoder = index
                                AppPreferences.setAudioDecoder(context, index)
                            }
                        }) {
                            PillChip(label, audioDecoder == index)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when (audioDecoder) {
                        AppPreferences.AUDIO_DECODER_DEVICE_ONLY ->
                            stringResource(R.string.settings_only_built_in_hardware_decoders_most_compatible)
                        AppPreferences.AUDIO_DECODER_PREFER_DEVICE ->
                            stringResource(R.string.settings_hardware_when_available_falls_back_to_ffmpeg)
                        AppPreferences.AUDIO_DECODER_PREFER_APP ->
                            stringResource(R.string.settings_audio_ffmpeg_first_desc)
                        else -> ""
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                Spacer(modifier = Modifier.height(12.dp))

                AudioTuningRow(
                    label = stringResource(R.string.settings_audio_output),
                    description = when (audioOutput) {
                        PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH ->
                            stringResource(R.string.settings_send_the_original_format_dolby_dts_to)
                        PlayerAudioTuning.AUDIO_OUTPUT_DECODE ->
                            stringResource(R.string.settings_always_decode_in_the_app_to_pcm)
                        else ->
                            stringResource(R.string.settings_audio_output_auto_desc)
                    },
                    options = PlayerAudioTuning.audioOutputOptions(context),
                    selected = audioOutput,
                    onSelect = {
                        audioOutput = it
                        AppPreferences.setAudioOutput(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                AudioTuningRow(
                    label = stringResource(R.string.settings_audio_downmix),
                    description = when (audioDownmix) {
                        PlayerAudioTuning.DOWNMIX_STEREO ->
                            stringResource(R.string.settings_fold_5_1_7_1_into_stereo)
                        PlayerAudioTuning.DOWNMIX_SURROUND ->
                            stringResource(R.string.settings_keep_5_1_7_1_folds_into)
                        else ->
                            stringResource(R.string.settings_audio_downmix_auto_desc)
                    },
                    options = PlayerAudioTuning.downmixOptions(context),
                    selected = audioDownmix,
                    onSelect = {
                        audioDownmix = it
                        AppPreferences.setAudioDownmix(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                DialogueBoostRow(
                    level = audioDialogueBoost,
                    onLevelChange = {
                        audioDialogueBoost = it
                        AppPreferences.setAudioDialogueBoost(context, it)
                    },
                    chip = { label, selected -> PillChip(label, selected) }
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Beside the dialogue row on purpose: both are "make the mix
                // clearer" controls, and this one is the only one that rides
                // the gain against the level rather than lifting a channel.
                // The description names the passthrough consequence rather
                // than greying the row out for passthrough users (F1/F4): the
                // choice stays theirs, and the decode it forces is stated.
                ToggleRow(
                    label = stringResource(R.string.settings_night_mode),
                    // One sentence, and it still states the cost (F4): Night Mode
                    // decodes the audio itself, so the bitstream passthrough is
                    // off while it is on.
                    description = stringResource(R.string.settings_even_out_loud_and_quiet_scenes_so),
                    checked = audioNightMode,
                    onToggle = {
                        audioNightMode = it
                        AppPreferences.setAudioNightMode(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                // C5: Gentle / Standard / Strong, per-profile synced. Standard
                // is the original curve, so an untouched install is unchanged.
                AudioTuningRow(
                    label = stringResource(R.string.settings_night_strength),
                    description = stringResource(R.string.settings_night_strength_desc),
                    options = listOf(
                        stringResource(NightStrength.GENTLE.labelRes) to 0,
                        stringResource(NightStrength.STANDARD.labelRes) to 1,
                        stringResource(NightStrength.STRONG.labelRes) to 2
                    ),
                    selected = when (NightStrength.fromStored(audioNightStrength)) {
                        NightStrength.GENTLE -> 0
                        NightStrength.STANDARD -> 1
                        NightStrength.STRONG -> 2
                    },
                    onSelect = { index ->
                        val stored = when (index) {
                            0 -> NightStrength.GENTLE.stored
                            2 -> NightStrength.STRONG.stored
                            else -> NightStrength.STANDARD.stored
                        }
                        audioNightStrength = stored
                        AppPreferences.setAudioNightStrength(context, stored)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                // C6: separate default-off visual night toggle; never coupled to
                // the audio Night Mode switch.
                ToggleRow(
                    label = stringResource(R.string.settings_visual_night),
                    description = stringResource(R.string.settings_visual_night_desc),
                    checked = visualNightEnabled,
                    onToggle = {
                        visualNightEnabled = it
                        AppPreferences.setVisualNightEnabled(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                Spacer(modifier = Modifier.height(2.dp))

                AudioTuningRow(
                    label = stringResource(R.string.settings_visual_night_dim),
                    description = stringResource(R.string.settings_visual_night_dim_desc),
                    options = listOf("15%" to 15, "30%" to 30, "45%" to 45, "60%" to 60),
                    selected = visualNightDim,
                    onSelect = {
                        visualNightDim = it
                        AppPreferences.setVisualNightDim(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                AudioTuningRow(
                    label = stringResource(R.string.settings_visual_night_warmth),
                    description = stringResource(R.string.settings_visual_night_warmth_desc),
                    options = listOf(
                        stringResource(R.string.settings_style_border_off) to 0,
                        stringResource(R.string.settings_level_low) to 35,
                        stringResource(R.string.settings_level_high) to 65,
                        stringResource(R.string.settings_level_max) to 100
                    ),
                    selected = visualNightWarmth,
                    onSelect = {
                        visualNightWarmth = it
                        AppPreferences.setVisualNightWarmth(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                val scheduleHours = (0..22 step 2).map { hour ->
                    "${hour.toString().padStart(2, '0')}:00" to hour * 60
                }
                AudioTuningRow(
                    label = stringResource(R.string.settings_visual_night_start),
                    description = stringResource(R.string.settings_visual_night_start_desc),
                    options = scheduleHours,
                    selected = visualNightScheduleStart,
                    onSelect = {
                        visualNightScheduleStart = it
                        AppPreferences.setVisualNightScheduleStart(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                AudioTuningRow(
                    label = stringResource(R.string.settings_visual_night_end),
                    description = stringResource(R.string.settings_visual_night_end_desc),
                    options = scheduleHours,
                    selected = visualNightScheduleEnd,
                    onSelect = {
                        visualNightScheduleEnd = it
                        AppPreferences.setVisualNightScheduleEnd(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                AudioTuningRow(
                    label = stringResource(R.string.settings_volume_boost),
                    description = stringResource(R.string.settings_raise_the_volume_of_quiet_mixes_without),
                    options = PlayerAudioTuning.volumeOptions(context),
                    selected = audioVolumeBoostDb,
                    onSelect = {
                        audioVolumeBoostDb = it
                        AppPreferences.setAudioVolumeBoostDb(context, it)
                    }
                )

                Spacer(modifier = Modifier.height(2.dp))
                // The footnote travelled with the section (settings reorg §5.2) and
                // now points at the toggle in this pane rather than across panes.
                Text(
                    text = stringResource(R.string.settings_applies_to_the_apps_pcm_audio_path),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                        }
                    }
                    item(key = "video-buffering") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(modifier = Modifier.height(14.dp))

                SettingsSectionHeader(stringResource(R.string.settings_section_buffering_playback))

                Text(
                    text = stringResource(R.string.settings_network_buffer),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Network Buffer"))
                        .padding(bottom = 4.dp)
                )
                // Buffer mode: pref 0=Balanced, 1=LowLatency, 2=Auto
                val bufferPrefToIndex = intArrayOf(1, 2, 0)  // pref 0→UI 1, pref 1→UI 2, pref 2→UI 0
                val bufferIndexToPref = intArrayOf(2, 0, 1)  // UI 0→pref 2, UI 1→pref 0, UI 2→pref 1
                val selectedBufferIndex = bufferPrefToIndex.getOrElse(bufferMode) { 0 }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Auto", "Balanced (4K-ready)", "Low Latency").forEachIndexed { index, label ->
                        SettingsPillCard(onClick = {
                            settingsKidsGate.gate("video.network-buffer") {
                                bufferMode = bufferIndexToPref[index]
                                AppPreferences.setDefaultBufferMode(context, bufferMode)
                            }
                        }) {
                            PillChip(label, selectedBufferIndex == index)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when (bufferMode) {
                        0 -> stringResource(R.string.settings_15s_60s_buffer_best_for_movies_series)
                        1 -> stringResource(R.string.settings_2_5s_10s_buffer_best_for_live)
                        else -> stringResource(R.string.settings_auto_detects_iptv_vs_movies_series)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                Spacer(modifier = Modifier.height(10.dp))

                KBCard(
                    onClick = {
                        settingsKidsGate.gate("video.tunneling") {
                            enableTunneling = !enableTunneling
                            AppPreferences.setEnableTunneling(context, enableTunneling)
                        }
                    },
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KBSurfaceRaised, KBShapeRow)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_tunneled_playback),
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .searchAnchor(
                                        SettingsSearchIndex.entryForLabel("Tunneled Playback")
                                    )
                            )
                            Text(
                                // The skip is stated where the switch is: a
                                // tunneled session is paced by the platform, so
                                // it cannot follow the refresh rate Match
                                // Content Frame Rate asks the TV for - and
                                // that pairing is the judder this line warns
                                // about (field, 2026-10-30).
                                text = stringResource(R.string.settings_a_v_sync_for_hdr_avr_setups),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        // The same switch every other row carries (spec:
                        // settings rows, F1): a text pill reading ON/OFF was
                        // the last one left on this screen, and it is the one
                        // place two rows still disagreed with the rest.
                        com.kennyb1201.kbstream.ui.components.KBSwitch(
                            checked = enableTunneling
                        )
                    }
                }

                // The spacer goes WITH the row: on Fire TV the row is absent
                // (the platform shows no third-party PiP windows at all) and
                // the leading 8dp plus the trailing 10dp below stacked into an
                // 18dp dead gap between "Tunneled Playback" and the "Picture"
                // heading.
                if (!isFireTv) Spacer(modifier = Modifier.height(8.dp))

                if (!isFireTv) {
                    KBCard(
                        onClick = {
                            settingsKidsGate.gate("video.pip") {
                                enablePip = !enablePip
                                AppPreferences.setEnablePip(context, enablePip)
                            }
                        },
                        shape = KBShapeRow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(KBSurfaceRaised, KBShapeRow)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_picture_in_picture),
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .searchAnchor(
                                            SettingsSearchIndex.entryForLabel("Picture-in-Picture")
                                        )
                                )
                                Text(
                                    text = stringResource(R.string.settings_auto_enter_pip_when_pressing_home),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            com.kennyb1201.kbstream.ui.components.KBSwitch(
                                checked = enablePip
                            )
                        }
                    }
                }

                        }
                    }
                    item(key = "video-picture") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(modifier = Modifier.height(if (isFireTv) 0.dp else 10.dp))

                SettingsSectionHeader(stringResource(R.string.settings_section_picture))

                Text(
                    text = stringResource(R.string.settings_default_aspect_ratio),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Default Aspect Ratio"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.settings_aspect_fit),
                        stringResource(R.string.settings_aspect_zoom),
                        stringResource(R.string.settings_aspect_fill),
                        stringResource(R.string.settings_aspect_16_9),
                        stringResource(R.string.settings_aspect_4_3)
                    ).forEachIndexed { index, label ->
                        SettingsPillCard(onClick = {
                            settingsKidsGate.gate("video.aspect-ratio") {
                                aspectRatio = index
                                AppPreferences.setDefaultAspectRatio(context, index)
                            }
                        }) {
                            PillChip(label, aspectRatio == index)
                        }
                    }
                }
                        }
                    }
                }
                }

                if (selectedPane == SettingsPane.LANGUAGE) {
                SettingsSectionHeader(stringResource(R.string.settings_section_app_language), first = true)
                NavigationRow(
                    label = stringResource(R.string.settings_app_language),
                    description = AppLanguage.label(appLanguage) + " · " +
                        stringResource(R.string.settings_app_language_description),
                    onClick = { showAppLanguagePicker = true },
                    focusRequester = appLanguageRowFocus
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
                Spacer(modifier = Modifier.height(8.dp))

                SettingsSectionHeader(stringResource(R.string.settings_section_region))
                NavigationRow(
                    label = stringResource(R.string.settings_region),
                    description = AppRegion.label(appRegion) + " · " +
                        stringResource(R.string.settings_region_description),
                    onClick = { showAppRegionPicker = true },
                    focusRequester = appRegionRowFocus
                )
                Text(
                    text = stringResource(R.string.settings_region_auto_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))

                // "Audio Language", not "Audio": the PLAYBACK pane already has a
                // section headed AUDIO (decoder, output, downmix, boost), and two
                // identically-headed sections in different panes is a search
                // result that cannot be told apart from the heading alone.
                SettingsSectionHeader(stringResource(R.string.settings_section_audio_language))

                Text(
                    text = stringResource(R.string.settings_preferred_audio_language),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(
                            SettingsSearchIndex.entryForLabel("Preferred Audio Language")
                        )
                        .padding(bottom = 4.dp)
                )
                LanguageChipGrid(
                    selected = preferredAudioLang,
                    onSelect = { code ->
                        preferredAudioLang = code
                        AppPreferences.setPreferredAudioLanguage(context, code)
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                ToggleRow(
                    label = stringResource(R.string.settings_prefer_descriptive_audio),
                    description = stringResource(R.string.settings_prefer_descriptive_audio_desc),
                    checked = preferDescriptiveAudio,
                    onToggle = {
                        preferDescriptiveAudio = it
                        AppPreferences.setPreferDescriptiveAudio(context, it)
                    }
                )

                // The subtitle language row left this pane for Subtitles
                // (settings reorg §6.1, §7.1, M1): this pane is audio only now,
                // which is what its new blurb says.
                }

                if (selectedPane == SettingsPane.SUBTITLES) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            rememberSettingsListGlide(
                                state = listState,
                                rows = LocalGlideRowRegistry.current
                            )
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "subtitles-language") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // New first section (settings reorg §7.1): the language came over
                // from Language and auto-fetch from Integrations, so the pane opens
                // with "what to show and where to get it" before how it is drawn.
                SettingsSectionHeader(stringResource(R.string.settings_section_language_fetching), first = true)

                Text(
                    text = stringResource(R.string.settings_preferred_subtitle_language),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(
                            SettingsSearchIndex.entryForLabel("Preferred Subtitle Language")
                        )
                        .padding(bottom = 4.dp)
                )
                LanguageChipGrid(
                    selected = preferredSubtitleLang,
                    onSelect = { code ->
                        preferredSubtitleLang = code
                        AppPreferences.setPreferredSubtitleLanguage(context, code)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    label = stringResource(R.string.settings_auto_fetch_subtitles),
                    // Citation fixed with the move (settings reorg §7.3): it named
                    // a "Player settings" pane that does not exist, and the language
                    // it depends on is now the row directly above.
                    description = stringResource(R.string.settings_attach_a_matching_subtitle_when_a_stream),
                    checked = autoFetchSubtitles,
                    onToggle = {
                        autoFetchSubtitles = it
                        AppPreferences.setAutoFetchSubtitles(context, it)
                    }
                )

                        }
                    }
                    item(key = "subtitles-behavior") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionHeader(stringResource(R.string.settings_section_behavior))

                Text(
                    text = stringResource(R.string.settings_mode),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Mode"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.settings_subtitle_mode_off) to SubtitleModeRules.OFF,
                        stringResource(R.string.settings_subtitle_mode_forced) to SubtitleModeRules.FORCED,
                        stringResource(R.string.settings_subtitle_mode_on) to SubtitleModeRules.ON
                    ).forEach { (label, value) ->
                        SettingsPillCard(onClick = {
                            subtitleMode = value
                            AppPreferences.setSubtitleMode(context, value)
                        }) {
                            PillChip(label, subtitleMode == value)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_off_never_shows_subtitles_on_its_own),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Batch G3/I6: hearing-impaired preference, localized.
                Text(
                    text = stringResource(R.string.settings_hearing_impaired),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Hearing-impaired subtitles"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.settings_hearing_prefer_sdh) to
                            com.kennyb1201.kbstream.data.player.HearingPreferenceRules.PREFER_SDH,
                        stringResource(R.string.settings_hearing_prefer_regular) to
                            com.kennyb1201.kbstream.data.player.HearingPreferenceRules.PREFER_REGULAR,
                        stringResource(R.string.settings_hearing_none) to
                            com.kennyb1201.kbstream.data.player.HearingPreferenceRules.NONE
                    ).forEach { (label, value) ->
                        SettingsPillCard(onClick = {
                            hearingPreference = value
                            AppPreferences.setHearingPreference(context, value)
                        }) {
                            PillChip(label, hearingPreference == value)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Moved down from Appearance (settings reorg §7.2, M9): this is a
                // content filter, not appearance - it drops invented sound
                // descriptions, it does not draw anything differently.
                Text(
                    text = stringResource(R.string.settings_clean_sdh),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Clean SDH"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.player_toggle_off),
                        stringResource(R.string.player_toggle_on)
                    ).forEachIndexed { index, label ->
                        SettingsPillCard(onClick = {
                            cleanSdh = index == 1
                            AppPreferences.setCleanSdhCaptions(context, index == 1)
                        }) {
                            PillChip(label, cleanSdh == (index == 1))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_a_caption_track_for_the_deaf_and),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                        }
                    }
                    item(key = "subtitles-appearance") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(modifier = Modifier.height(8.dp))

                SettingsSectionHeader(stringResource(R.string.settings_section_appearance))

                // Clean outline preset: white bold sans, thin dark outline,
                // no background box, low-centre; user size and offset stay.
                val cleanOutlinePreset = !subtitleFollowSystem &&
                    subtitleBg == SubtitleOverlayStyle.DEFAULT_BACKGROUND &&
                    subtitlePosition == SubtitleOverlayStyle.DEFAULT_POSITION &&
                    subtitleColor == SubtitleOverlayStyle.DEFAULT_COLOR &&
                    subtitleEdge == SubtitleOverlayStyle.DEFAULT_EDGE &&
                    subtitleOpacity == SubtitleOverlayStyle.DEFAULT_OPACITY &&
                    subtitleTypeface == SubtitleOverlayStyle.DEFAULT_TYPEFACE
                Text(
                    text = stringResource(R.string.settings_subtitle_preset),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Clean outline"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsPillCard(onClick = {
                        subtitleFollowSystem = false
                        AppPreferences.setSubtitleFollowSystem(context, false)
                        subtitleBg = SubtitleOverlayStyle.DEFAULT_BACKGROUND
                        AppPreferences.setDefaultSubtitleBackground(context, SubtitleOverlayStyle.DEFAULT_BACKGROUND)
                        subtitlePosition = SubtitleOverlayStyle.DEFAULT_POSITION
                        AppPreferences.setDefaultSubtitlePosition(context, SubtitleOverlayStyle.DEFAULT_POSITION)
                        subtitleColor = SubtitleOverlayStyle.DEFAULT_COLOR
                        AppPreferences.setDefaultSubtitleColor(context, SubtitleOverlayStyle.DEFAULT_COLOR)
                        subtitleEdge = SubtitleOverlayStyle.DEFAULT_EDGE
                        AppPreferences.setDefaultSubtitleEdge(context, SubtitleOverlayStyle.DEFAULT_EDGE)
                        subtitleOpacity = SubtitleOverlayStyle.DEFAULT_OPACITY
                        AppPreferences.setDefaultSubtitleOpacity(context, SubtitleOverlayStyle.DEFAULT_OPACITY)
                        subtitleTypeface = SubtitleOverlayStyle.DEFAULT_TYPEFACE
                        AppPreferences.setDefaultSubtitleTypeface(context, SubtitleOverlayStyle.DEFAULT_TYPEFACE)
                    }) {
                        PillChip(
                            stringResource(R.string.settings_subtitle_preset_clean_outline),
                            cleanOutlinePreset
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.settings_default_size),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Default Size"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.player_sub_small) to 0,
                        stringResource(R.string.player_sub_normal) to 1,
                        stringResource(R.string.player_sub_large) to 2,
                        stringResource(R.string.player_sub_xl) to 3
                    ).forEach { (label, index) ->
                        SettingsPillCard(onClick = {
                            subtitleSize = index
                            AppPreferences.setDefaultSubtitleSize(context, index)
                        }) {
                            PillChip(label, subtitleSize == index)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.settings_default_background),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Default Background"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.player_sub_bg_none) to 0,
                        stringResource(R.string.player_sub_bg_semi) to 1,
                        stringResource(R.string.player_sub_bg_solid) to 2,
                        stringResource(R.string.player_sub_bg_text) to 3
                    ).forEach { (label, index) ->
                        SettingsPillCard(onClick = {
                            subtitleBg = index
                            AppPreferences.setDefaultSubtitleBackground(context, index)
                        }) {
                            PillChip(label, subtitleBg == index)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.settings_position),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Position"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.player_position_low) to 0,
                        stringResource(R.string.player_position_mid) to 1,
                        stringResource(R.string.player_position_high) to 2
                    ).forEach { (label, index) ->
                        SettingsPillCard(onClick = {
                            subtitlePosition = index
                            AppPreferences.setDefaultSubtitlePosition(context, index)
                        }) {
                            PillChip(label, subtitlePosition == index)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_subtitle_color),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Subtitle colour"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.settings_subtitle_color_white) to
                            SubtitleOverlayStyle.COLOR_WHITE,
                        stringResource(R.string.settings_subtitle_color_yellow) to
                            SubtitleOverlayStyle.COLOR_YELLOW,
                        stringResource(R.string.settings_subtitle_color_cyan) to
                            SubtitleOverlayStyle.COLOR_CYAN,
                        stringResource(R.string.settings_subtitle_color_green) to
                            SubtitleOverlayStyle.COLOR_GREEN,
                        stringResource(R.string.settings_subtitle_color_orange) to
                            SubtitleOverlayStyle.COLOR_ORANGE
                    ).forEach { (label, value) ->
                        SettingsPillCard(onClick = {
                            subtitleColor = value
                            AppPreferences.setDefaultSubtitleColor(context, value)
                        }) {
                            PillChip(label, subtitleColor == value)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_subtitle_edge),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Subtitle edge"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.settings_subtitle_edge_none) to
                            SubtitleOverlayStyle.EDGE_NONE,
                        stringResource(R.string.settings_subtitle_edge_outline) to
                            SubtitleOverlayStyle.EDGE_OUTLINE,
                        stringResource(R.string.settings_subtitle_edge_shadow) to
                            SubtitleOverlayStyle.EDGE_SHADOW
                    ).forEach { (label, value) ->
                        SettingsPillCard(onClick = {
                            subtitleEdge = value
                            AppPreferences.setDefaultSubtitleEdge(context, value)
                        }) {
                            PillChip(label, subtitleEdge == value)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_subtitle_opacity),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Subtitle opacity"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(50, 75, 100).forEach { value ->
                        SettingsPillCard(onClick = {
                            subtitleOpacity = value
                            AppPreferences.setDefaultSubtitleOpacity(context, value)
                        }) {
                            PillChip(
                                stringResource(R.string.settings_subtitle_opacity_value, value),
                                subtitleOpacity == value
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_subtitle_typeface),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Subtitle typeface"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.settings_subtitle_typeface_default) to 0,
                        stringResource(R.string.settings_subtitle_typeface_serif) to 1,
                        stringResource(R.string.settings_subtitle_typeface_mono) to 2
                    ).forEach { (label, value) ->
                        SettingsPillCard(onClick = {
                            subtitleTypeface = value
                            AppPreferences.setDefaultSubtitleTypeface(context, value)
                        }) {
                            PillChip(label, subtitleTypeface == value)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_subtitle_follow_system),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .searchAnchor(SettingsSearchIndex.entryForLabel("Follow system captions"))
                        .padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        stringResource(R.string.player_toggle_off),
                        stringResource(R.string.player_toggle_on)
                    ).forEachIndexed { index, label ->
                        SettingsPillCard(onClick = {
                            val enabled = index == 1
                            subtitleFollowSystem = enabled
                            AppPreferences.setSubtitleFollowSystem(context, enabled)
                            // Follow-system values are read live; mirror them
                            // into the preview's state immediately.
                            subtitleSize = AppPreferences.getDefaultSubtitleSize(context)
                            subtitleBg = AppPreferences.getDefaultSubtitleBackground(context)
                            subtitleColor = AppPreferences.getDefaultSubtitleColor(context)
                            subtitleEdge = AppPreferences.getDefaultSubtitleEdge(context)
                            subtitleOpacity = AppPreferences.getDefaultSubtitleOpacity(context)
                            subtitleTypeface = AppPreferences.getDefaultSubtitleTypeface(context)
                        }) {
                            PillChip(label, subtitleFollowSystem == (index == 1))
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.settings_subtitle_follow_system_desc),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )

                Spacer(modifier = Modifier.height(8.dp))
                SubtitleStylePreview(
                    size = subtitleSize,
                    background = subtitleBg,
                    position = subtitlePosition,
                    color = subtitleColor,
                    edge = subtitleEdge,
                    opacity = subtitleOpacity,
                    typeface = subtitleTypeface,
                    focusable = true,
                    sizeIsDefault = !AppPreferences.hasExplicitSubtitleSize(context)
                )

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_lifts_captions_above_letterbox_bars_or_burned),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = stringResource(R.string.player_sub_styled_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                        }
                    }
                }
                }

                if (selectedPane == SettingsPane.SYNC) {
                    // Sign-in leads the pane (settings reorg §10.1, Q1). Only the
                    // The "Sync keys" status/unlock row lives in SyncSection below.
                    // CALL moved: SyncSection's fields, credentialsValid rule,
                    // busy/error state, signed-in block and kids-profile hiding are
                    // unchanged.
                    SettingsSectionHeader(stringResource(R.string.settings_section_account), first = true)

                    com.kennyb1201.kbstream.ui.settings.SyncSection()

                    // Anchored as a whole pane, not as a row: the health block is
                    // live status, so its index entry is the block itself - and it
                    // stays on the health block, not on the new Account section.
                    SyncHealthSection(
                        modifier = Modifier.searchAnchor(
                            SettingsSearchIndex.entryFor("${SECTION_KEY_PREFIX}sync-health")
                        )
                    )
                }

                if (selectedPane == SettingsPane.ABOUT) {
                    AboutSection(
                        entryFocus = aboutEntryFocus,
                        modifier = Modifier.searchAnchor(
                            SettingsSearchIndex.entryFor("${SECTION_KEY_PREFIX}about-updates")
                        )
                    )
                }

        }
    }


    // Back returns the D-pad to the row that opened the checklist (spec
    // 2026-12-14, F1).
    //
    // The dialog is its own window, so this is a request on THIS composition
    // once that window is gone - and it retries for a few frames, because the
    // hand-over back is the window manager's, exactly like the hand-over in.
    // Nothing runs on a page the checklist was never opened from, and the flag
    // is what says so: `autoplayAddonsOpen` alone would also fire on the open.
    var autoplayAddonsWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(autoplayAddonsOpen) {
        if (autoplayAddonsOpen) {
            autoplayAddonsWasOpen = true
            return@LaunchedEffect
        }
        if (!autoplayAddonsWasOpen) return@LaunchedEffect
        autoplayAddonsWasOpen = false
        repeat(AUTOPLAY_FOCUS_RETURN_ATTEMPTS) {
            withFrameNanos { }
            if (runCatching { autoplayAddonsRowFocus.requestFocus() }.getOrDefault(false)) {
                return@LaunchedEffect
            }
        }
        // Silent before: a return that never landed read exactly like a return
        // that did, so a paste could not tell them apart. The log itself lives
        // in AutoplayAddonsDialog.kt - this file never logs.
        logAutoplayFocusReturnMiss(AUTOPLAY_FOCUS_RETURN_ATTEMPTS)
    }

    if (autoplayAddonsOpen) {
        AutoplayAddonsDialog(
            onDismiss = {
                autoplayAddonsOpen = false
                // Re-read rather than trust a callback: the checklist writes
                // every press immediately, and the last untick's fall back to All
                // is decided by the rule, not by this screen.
                autoplayAddonsValue =
                    com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.valueLabel(
                        AppPreferences.autoplayAddonSelection(context)
                    )
            }
        )
    }

    if (showAppLanguagePicker) {
        AppLanguagePickerDialog(
            selected = appLanguage,
            onSelect = { code ->
                val previous = appLanguage
                appLanguage = code
                AppPreferences.setAppLanguage(context, code)
                preferredAudioLang = AppPreferences.getPreferredAudioLanguage(context)
                preferredSubtitleLang = AppPreferences.getPreferredSubtitleLanguage(context)
                showAppLanguagePicker = false
                if (AppLanguage.languageChangesLocale(previous, code)) {
                    AppLanguage.requestFocusAfterRecreate("language.app")
                    (context as? Activity)?.recreate()
                } else {
                    appLanguageScope.launch {
                        awaitFrame()
                        runCatching { appLanguageRowFocus.requestFocus() }
                    }
                }
            },
            onDismiss = {
                showAppLanguagePicker = false
                appLanguageScope.launch {
                    awaitFrame()
                    runCatching { appLanguageRowFocus.requestFocus() }
                }
            }
        )
    }

    if (showAppRegionPicker) {
        AppRegionPickerDialog(
            selected = appRegion,
            onSelect = { code ->
                appRegion = code
                AppPreferences.setAppRegion(context, code)
                showAppRegionPicker = false
                appRegionScope.launch {
                    awaitFrame()
                    runCatching { appRegionRowFocus.requestFocus() }
                }
            },
            onDismiss = {
                showAppRegionPicker = false
                appRegionScope.launch {
                    awaitFrame()
                    runCatching { appRegionRowFocus.requestFocus() }
                }
            }
        )
    }

    if (showExternalPlayerPicker) {
        SettingsExternalPlayerDialog(
            players = externalPlayers,
            selectedPackage = externalPackage,
            askEachTime = externalAsk,
            onPick = { player ->
                externalPackage = player.packageName
                externalAsk = false
                AppPreferences.setExternalPlayer(context, player.packageName, player.label)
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
        // Read here, not at composition: this is a query for every launchable
        // app on the box, and it is only ever wanted while this dialog is up.
        //
        // And off the main thread (audit 2026-12-15): the query walks every
        // installed package, which on a slow box is long enough to stall the
        // frame the dialog opens on. The dialog draws its empty state for the
        // first frame and fills in when the walk answers.
        val installedApps by produceState(initialValue = emptyList<ExternalPlayer.Installed>()) {
            value = withContext(Dispatchers.IO) { ExternalPlayer.allApps(context) }
        }
        SettingsCustomPlayerDialog(
            apps = installedApps,
            selectedPackage = customExternalPackage,
            onPick = { app ->
                customExternalPackage = app.packageName
                customExternalLabel = app.label
                // Naming one app is an answer to "which app?", exactly as tapping
                // a detected chip is, so it turns asking off too.
                externalAsk = false
                AppPreferences.setCustomExternalPlayer(context, app.packageName, app.label)
                AppPreferences.setExternalPlayerAsk(context, false)
                showCustomPlayerPicker = false
            },
            onClear = {
                // Back to detection: the probe's own pick is still stored, so
                // clearing this hands the engine straight back to it.
                customExternalPackage = null
                customExternalLabel = null
                AppPreferences.setCustomExternalPlayer(context, null, null)
                showCustomPlayerPicker = false
            },
            onDismiss = { showCustomPlayerPicker = false }
        )
    }

    if (showSetupTransfer) {
        SetupFromDeviceDialog(onDismiss = { showSetupTransfer = false })
    }

    SettingsKidsGateHost(settingsKidsGate)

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

    if (pendingImportUri != null) {
        SettingsImportBackupDialog(
            onDismiss = { pendingImportUri = null },
            onExportFirst = {
                pendingImportUri = null
                backupStatus = null
                exportPassphrase = null
                exportPlaintextChoice = false
                showBackupExportDialog = true
            },
            onConfirm = {
                val uri = pendingImportUri
                pendingImportUri = null
                if (uri != null) applyImport(uri)
            }
        )
    }

    if (showClearHistoryConfirm) {
        SettingsClearHistoryDialog(
            onDismiss = { showClearHistoryConfirm = false },
            onConfirm = { clearScope ->
                showClearHistoryConfirm = false
                if (clearingHistory) return@SettingsClearHistoryDialog
                // Batch F4: every clear scope is destructive history on a kids
                // profile, so the shared Profiles B gate demands the parent PIN
                // before any write. Guest and adult profiles pass through.
                settingsKidsGate.gate("history.destructive") {
                    if (clearingHistory) return@gate
                    clearingHistory = true
                    historyClearOutcome = null
                    historyClearFailed = false
                    backupScope.launch {
                        // Plain runCatching, deliberately: `clearingHistory = false`
                        // below has to run even when this coroutine is canceled, or
                        // the confirm button stays disabled for the rest of the
                        // session. A rethrow here would skip that reset.
                        val result = runCatching {
                            com.kennyb1201.kbstream.data.history.HistoryClearCoordinator(context)
                                .clear(clearScope)
                        }.getOrNull()
                        clearingHistory = false
                        if (result != null && result.ok) {
                            historyClearedAt = System.currentTimeMillis()
                            historyClearOutcome = com.kennyb1201.kbstream.ui.history.HistoryClearCopy
                                .successOutcome(context, result)
                        } else {
                            historyClearedAt = System.currentTimeMillis()
                            historyClearFailed = true
                            historyClearOutcome = com.kennyb1201.kbstream.ui.history.HistoryClearCopy
                                .failureOutcome(context, result)
                        }
                    }
                }
            }
        )
    }

    // The screensaver is drawn LAST, over the rail and the pane: it is the
    // whole screen for as long as it is up. A window Dialog draws above this
    // one, which is exactly why the gate keeps the show from arming while any
    // of them is open (see SettingsModalHold). A composable of this screen, not
    // a route, so the back stack, the rail's selection and the pane's scroll
    // are untouched by the show.
    BackHandler(enabled = screensaver.visible) {
        screensaver.dismiss()
    }
    if (screensaver.visible && screensaver.slides.isNotEmpty()) {
        HomeScreensaver(
            slides = screensaver.slides,
            // Genres come from the same warm pass Home runs (the Settings host
            // supplies it), so the labels are the ones this device already
            // resolved; a slide drawn without one asks for it below.
            genreOf = { meta ->
                screensaverHomeViewModel.resolvedHeroGenre(meta.id, meta.type)
            },
            onMissingGenre = { meta ->
                screensaverHomeViewModel.requestScreensaverGenre(meta)
            },
            onExit = { screensaver.dismiss() }
        )
    }

    }

}

// ── Two-pane scaffolding ────────────────────────────────────────

@Composable
private fun SettingsNavRail(
    selected: SettingsPane,
    onSelect: (SettingsPane) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchFocus: FocusRequester,
    entryFocus: FocusRequester,
    onPickResult: (SettingSearchEntry) -> Unit,
    onEnterPane: (SettingsPane) -> Boolean
) {
    // TV entry point: focus lands on the first rail item once. Selecting a
    // pane must NOT move focus — the user stays on the rail to keep browsing.
    val firstItemFocus = entryFocus
    LaunchedEffect(Unit) {
        firstItemFocus.requestFocus()
    }
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .padding(start = 16.dp, top = 20.dp, bottom = 20.dp)
            .width(296.dp)
            .shadow(12.dp, KBShapeDialog)
            .clip(KBShapeDialog)
            .background(KBPillSurface, KBShapeDialog)
            .border(1.dp, KBHairline, KBShapeDialog)
            .padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_settings),
            color = KBAccentText,
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Search filters the ROW list, not the pane list: the rail is only ten
        // entries, and "which pane is the frame-rate switch in" is the question
        // this answers. With a query up the grouped rail is replaced by flat
        // results grouped by pane. An empty query renders the rail exactly as
        // it always did - the field is the only thing added.
        KBTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = stringResource(R.string.settings_search_settings),
            modifier = Modifier.fillMaxWidth().settingsTextEntryHold(),
            // A picked result hands focus back here (see the jump), so the
            // field needs a requester of its own.
            focusRequester = searchFocus,
            leading = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = KBTextLo,
                    modifier = Modifier.size(KBIconSize.md)
                )
            },
            // Manual IME, like the setup panel's fields: focus alone must not
            // raise the full-screen TV keyboard over the results. OK starts
            // editing, Done ends it and keeps focus so DOWN reaches the list.
            openKeyboardOnFocus = false
        )
        Spacer(modifier = Modifier.height(6.dp))

        if (searchQuery.isNotBlank()) {
            // Kids Mode's "Lock add-ons" removes the Integrations pane's Add-ons
            // row (the same lock the pane checks), so the index has to be asked
            // with it in hand rather than returning a result that jumps nowhere.
            val profile = com.kennyb1201.kbstream.data.sync.ProfileManager
                .activeProfile.collectAsStateWithLifecycle().value
            val kidsAddonLock = profile?.let { it.kidsMaxAge != null && it.kidsHideAddons } == true
            // Batch A4: no TorBox cloud door is findable by search on a kids profile.
            val kidsTorboxHidden = profile?.let { it.kidsMaxAge != null && !it.guest } == true
            val syncKeysAvailable = profile?.kidsMaxAge == null &&
                SupabaseSync.authState.collectAsStateWithLifecycle().value is
                SupabaseSync.AuthState.SignedIn
            SettingsSearchResults(
                results = remember(searchQuery, kidsAddonLock, kidsTorboxHidden, syncKeysAvailable) {
                    SettingsSearchIndex.search(
                        searchQuery,
                        kidsAddonLock = kidsAddonLock,
                        kidsTorboxHidden = kidsTorboxHidden,
                        syncKeysAvailable = syncKeysAvailable
                    )
                },
                onPick = onPickResult
            )
            return@Column
        }

        // Group heading drawn inline, before the first row of each group. One
        // flat pass over the panes leaves the row layout and its braces below
        // untouched, and because the panes are declared group-major each
        // heading prints exactly once. The rail already scrolls (see the
        // wrapper in SettingsScreen), so the extra rows stay reachable.
        var drawnGroup: SettingsGroup? = null
        SettingsPane.entries.forEach { pane ->
            if (pane.group != drawnGroup) {
                drawnGroup = pane.group
                Text(
                    // Title case, not tracked capitals: a group heading is a
                    // quiet caption over its rows, and shouting it was half of
                    // what made this screen read as not-a-real-settings screen.
                    text = settingsGroupLabel(pane.group),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 2.dp)
                )
            }
            val selectedHere = pane == selected
            KBCard(
                onClick = { onSelect(pane) },
                shape = KBShapeRow,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        if (state.isFocused) SettingsPlaceMemory.focusInPane = false
                    }
                    .semantics { this.selected = selectedHere }
                    .then(
                        // The top row is where the TV entry focus lands; every
                        // other row is one D-pad press away.
                        if (pane == SettingsPane.entries.first()) {
                            Modifier.focusRequester(firstItemFocus)
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        // RIGHT into the open pane is a NAMED landing, not a
                        // guess: without this the pane is entered by Compose's
                        // geometric search, which picks whichever focusable
                        // happens to sit level with the rail row - and on About
                        // that is the credits plate below a long changelog, so
                        // Right landed on the TMDB mark instead of the update
                        // row. Only the selected row can open a pane, and only
                        // a pane that wired an entry asks for it: a false
                        // answer leaves the press to the search, i.e. exactly
                        // the behaviour every other pane already has.
                        if (selectedHere) {
                            Modifier.onPreviewKeyEvent { event ->
                                event.type == KeyEventType.KeyDown &&
                                    event.key == Key.DirectionRight &&
                                    onEnterPane(pane)
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            when {
                                selectedHere -> KBAccent.copy(alpha = 0.18f)
                                else -> androidx.compose.ui.graphics.Color.Transparent
                            },
                            KBShapeRow
                        )
                        .border(
                            width = if (selectedHere) 1.dp else 0.dp,
                            color = if (selectedHere) KBAccent.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Transparent,
                            shape = KBShapeRow
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (selectedHere) {
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .background(KBAccent, CircleShape)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Icon(
                            imageVector = pane.icon,
                            contentDescription = null,
                            tint = if (selectedHere) KBAccentText else KBTextLo,
                            modifier = Modifier.size(KBIconSize.lg)
                        )
                        Text(
                            text = settingsPaneLabel(pane),
                            color = if (selectedHere) KBAccentText else KBTextHi,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                    // Read-only status dot / count. Never focusable, so the
                    // D-pad order is exactly what it was.
                    SettingsRailBadge(pane)
                    if (selectedHere) {
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = KBAccentText
                        )
                    }
                }
            }
        }
    }
}

/**
 * Hold to glide a Settings pane that is ITSELF a lazy list (2026-12-05, the
 * all-screens pass).
 *
 * The Integrations, Hidden Titles and Rated Titles panes scroll a `LazyColumn`
 * and the host deliberately does not wrap them in a `verticalScroll` (a lazy list
 * measured against an unbounded height throws), so the pane's glide has to live
 * on the list's own state rather than the host's [androidx.compose.foundation.ScrollState].
 *
 * Everything else is the column pane's gesture: DOWN only, the same hold timing
 * and watchdog, the same frame session - and the same landing, which is the row
 * nearest the top of the viewport as the rows themselves last laid it out. The
 * viewport here is the LIST's, not the host's, because that is the box the rows
 * scroll inside.
 *
 * [rows] is null when the pane is not inside a [SettingsContentHost] (a preview or
 * a test that composes the pane alone); the glide then does not exist, rather than
 * scrolling with nothing to land on.
 */
@Composable
private fun rememberSettingsListGlide(
    state: LazyListState,
    rows: GlideRowRegistry?
): Modifier {
    val context = LocalContext.current
    // The same axis as the host's read: device-local, per profile (see
    // rememberProfileRowKey).
    val profileRowKey = rememberProfileRowKey()
    val glideEnabled = remember(profileRowKey) {
        AppPreferences.getHoldToGlide(context)
    }
    val active = remember { mutableStateOf(false) }
    val handFocusBack = rememberFocusHandBack()
    LaunchedEffect(active.value) {
        UiFrameTrace.noteGlideActive(active.value, label = "settings-list-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "settings-list-glide") }
    }
    return Modifier
        .onGloballyPositioned { coordinates ->
            if (rows != null) {
                val bounds = coordinates.boundsInWindow()
                rows.viewportTopPx = bounds.top
                rows.viewportBottomPx = bounds.bottom
            }
        }
        .then(
            if (rows == null) {
                Modifier
            } else {
                rememberHoldToGlide(
                    state = state,
                    axis = GlideAxis.Vertical,
                    enabled = glideEnabled,
                    surface = "settings",
                    onGlideActiveChange = { active.value = it },
                    onLanded = { handFocusBack(rows.requesterAtTop()) }
                )
            }
        )
}

@Composable
private fun SettingsContentHost(
    title: String,
    modifier: Modifier = Modifier,
    // What the pane holds, in the same words the rail used to sell it: the
    // pane then reads as a continuation of the rail rather than a new page.
    blurb: String,
    // False for panes that are themselves lazy scroll containers (for example
    // Hidden Titles, Integrations, Playback, Interface, Data, Video and
    // Subtitles). A verticalScroll hands its content an unbounded height, and a
    // LazyColumn measured against that throws, so those panes scroll themselves
    // and this host only lays them out.
    scrollable: Boolean = true,
    // The row a search jump is flashing, so the pane's rows can highlight it
    // without every call site being handed the state (see LocalFlashingSetting).
    flashing: SettingSearchEntry? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    // No focus stealing here: switching panes keeps focus on the rail.
    val scroll = rememberScrollState()
    // The pane's own scroll (F6, 2026-12-04). On the lazy panes this state
    // never moves, so the meter simply opens no session there; on the column
    // panes it is the whole gesture.
    TrackScrollFrames(label = "settings", state = scroll)
    LaunchedEffect(title) {
        scroll.scrollTo(0)
    }

    // ── Hold to glide the pane (2026-12-05, the all-screens pass) ────────
    //
    // DOWN only, and only on the panes that scroll here: UP is how the viewer
    // leaves a pane for the rail above it, and a pane that took the hold for UP
    // as well would trap them in it (the same rule Home's column lives by).
    //
    // The landing is the ROW, not a scroll offset: a `Column` keeps every row
    // composed, so the focus is still on the control the glide started from, one
    // or three screens above the viewport. Every row files its own node in
    // [GlideRowRegistry] as it lays out and the landing takes the one nearest the
    // viewport's top, which is the row the viewer is looking at (see the pane
    // registry's own comment for why the rows publish themselves).
    val glideRows = remember { GlideRowRegistry() }
    val glideContext = LocalContext.current
    // Device-local in the sync sense and per profile in fact, exactly like the
    // switch's own row above: the store behind it is the ACTIVE PROFILE's, so a
    // profile switch re-reads it and another box's push cannot (see
    // rememberProfileRowKey). A bare `remember` here would have left the pane
    // gliding on the previous profile's answer.
    val profileRowKey = rememberProfileRowKey()
    val glideEnabled = remember(profileRowKey) {
        AppPreferences.getHoldToGlide(glideContext)
    }
    val glideActive = remember { mutableStateOf(false) }
    val handFocusBack = rememberFocusHandBack()
    LaunchedEffect(glideActive.value) {
        UiFrameTrace.noteGlideActive(glideActive.value, label = "settings-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "settings-glide") }
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            // The pane's own bounds are what a landing is measured against.
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                glideRows.viewportTopPx = bounds.top
                glideRows.viewportBottomPx = bounds.bottom
            }
            .then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier)
            .then(
                if (scrollable) {
                    rememberHoldToGlide(
                        scrollState = scroll,
                        axis = GlideAxis.Vertical,
                        enabled = glideEnabled,
                        surface = "settings",
                        onGlideActiveChange = { glideActive.value = it },
                        onLanded = { handFocusBack(glideRows.requesterAtTop()) }
                    )
                } else {
                    Modifier
                }
            )
            .padding(start = 40.dp, end = 64.dp, top = 32.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Deliberately NOT KBPageTitle, and deliberately not the 28sp every
        // top-level screen now uses. Settings is the app's only master-detail
        // screen: the rail draws the SCREEN's name above this ("SETTINGS" at
        // headlineMedium / 26sp), so a 28sp pane title would end up larger
        // than the name of the screen it belongs to. headlineSmall / 22sp is
        // what keeps "SETTINGS > About" reading in the right order. Library,
        // Add-ons and Live TV have no parent name on screen, so the same
        // argument does not apply to them.
        //
        // Title case, like the group headings under it: the size argument above
        // is what keeps the hierarchy, and tracked capitals are what made the
        // screen read as a caption rather than as a settings page.
        Text(
            text = title,
            color = KBAccentText,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(bottom = 2.dp)
        )
        Text(
            text = blurb,
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 14.dp)
        )
        CompositionLocalProvider(LocalFlashingSetting provides flashing) {
            // Nested rather than added to the call above: the flash local's shape
            // is pinned by its own contract, and the rows of this pane publish
            // themselves for the glide's landing.
            CompositionLocalProvider(LocalGlideRowRegistry provides glideRows) {
                content()
            }
        }
    }
}

/**
 * The flat result list shown while the rail's search box has a query.
 *
 * Grouped by pane with a small pane label, because which pane a setting is in
 * is exactly what the viewer did not know. Selecting a row navigates; it can
 * never change anything.
 */
@Composable
private fun SettingsSearchResults(
    results: List<SettingSearchEntry>,
    onPick: (SettingSearchEntry) -> Unit
) {
    if (results.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_no_settings_match),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(start = 14.dp, top = 4.dp)
        )
        return
    }
    var drawnPane: SettingsPane? = null
    results.take(SETTINGS_SEARCH_MAX_RESULTS).forEach { entry ->
        if (entry.pane != drawnPane) {
            drawnPane = entry.pane
            Text(
                text = settingsPaneLabel(entry.pane),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 2.dp)
            )
        }
        KBCard(
            onClick = { onPick(entry) },
            shape = KBShapeRow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised, KBShapeRow)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.label,
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = settingsPaneLabel(entry.pane),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

/**
 * A rail row's status badge: an accent dot, a warning dot, or a count.
 *
 * Indicators only - nothing here is focusable, so D-pad order is untouched and
 * clicking still just selects the pane. Each badge collects the same StateFlow
 * the pane itself reads, so there is no second source of truth to drift.
 */
@Composable
private fun SettingsRailBadge(pane: SettingsPane) {
    when (pane) {
        SettingsPane.ABOUT -> {
            val state by AppUpdater.state.collectAsStateWithLifecycle()
            val pending = state is AppUpdater.UpdateState.Available ||
                state is AppUpdater.UpdateState.Downloading ||
                state is AppUpdater.UpdateState.ReadyToInstall
            if (pending) RailDot()
        }
        SettingsPane.SYNC -> {
            val syncing by SupabaseSync.isSyncing.collectAsStateWithLifecycle()
            val auth by SupabaseSync.authState.collectAsStateWithLifecycle()
            val pendingUploads by SupabaseSync.pendingOutboxCount.collectAsStateWithLifecycle()
            // A failed or signed-out session with rows still queued is the one
            // state a viewer cannot see anywhere else on this screen.
            val stalled = auth is SupabaseSync.AuthState.Error ||
                (auth is SupabaseSync.AuthState.SignedOut && pendingUploads > 0)
            when {
                syncing -> RailDot()
                stalled -> RailDot(color = KBDanger)
                else -> Unit
            }
        }
        SettingsPane.INTEGRATIONS -> {
            val context = LocalContext.current
            // The same singleton the Addons screen and Home share, so the count
            // is live rather than read once.
            val addonManager = remember(context) {
                com.kennyb1201.kbstream.data.addon.AddonManager
                    .getInstance(context.applicationContext)
            }
            val addons by addonManager.installedAddons.collectAsStateWithLifecycle()
            if (addons.isNotEmpty()) {
                Text(
                    text = addons.size.toString(),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        else -> Unit
    }
}

/** The 8dp status dot a rail badge uses, or nothing at all. */
@Composable
private fun RailDot(color: Color = KBAccent) {
    Box(
        modifier = Modifier
            .padding(start = 8.dp)
            .size(8.dp)
            .background(color, CircleShape)
    )
}

/**
 * A pane's group heading: the visual break between clusters of related rows.
 *
 * Presentational only. It carries no preference, is not focusable, and is not
 * in [SettingsSearchIndex] - a heading can never be a search result, a jump
 * target, or something the viewer can change by mistake. Small and quiet at
 * [KBAccent], so it reads as a caption over the rows rather than as one of
 * them, and in the label's own case rather than tracked capitals - the platform
 * settings screens this one is measured against do not shout their headings.
 * [first] drops the top gap for a pane's opening heading, where the pane title
 * and blurb above already supply it.
 */
@Composable
private fun ColumnScope.SettingsSectionHeader(text: String, first: Boolean = false) {
    Text(
        text = text,
                                color = KBAccentText,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(
            start = 4.dp,
            top = if (first) 0.dp else 16.dp,
            bottom = 2.dp
        )
    )
}

@Composable
private fun AboutSection(
    modifier: Modifier = Modifier,
    // Where RIGHT from the rail lands. The update row is the pane's one
    // ACTION (everything below it is a read-only scroll driver), so it is what
    // entering the pane should put under the D-pad - the credits plate was the
    // geometric answer, and it is a plate that answers OK with nothing.
    entryFocus: FocusRequester? = null
) {
    // About pane: build identity + the in-app update flow. Updates live here
    // (not in Integrations) — it's app plumbing, not an integration.
    //
    // The version line is just the version. The run number and commit are for
    // bug reports (Diagnostics, Sentry), not for this pane: "0.5" is a version
    // a viewer reads, "0.5 (build 4631, 1a2b3c4)" is a log line.
    val versionLine = "KBStream ${com.kennyb1201.kbstream.BuildConfig.VERSION_NAME}"
    val profileRowKey = rememberProfileRowKey()
    // The most recent release's changelog, on the same GitHub feed the update
    // row reads. Shown whichever build is current, so "what changed last" is
    // visible without waiting for an update to exist.
    val changelog by AppUpdater.latestChangelog.collectAsStateWithLifecycle()
    Column(modifier = modifier) {
        // A plain plate, not a card - and not a D-pad stop either, because it
        // sits above the fold and nothing below it needs it to be reachable. A
        // KBCard with an empty onClick gave it a focus ring, a glow and a D-pad
        // stop that answered OK with nothing - the same class of dead stop the
        // stats tiles were. (The changelog, credits and footer ARE stops, but
        // as scroll drivers: see the changelog plate.)
        Surface(
            shape = KBShapePanel,
            colors = SurfaceDefaults.colors(
                containerColor = KBPlateSurface,
                contentColor = KBTextHi
            ),
            border = Border(
                border = BorderStroke(1.dp, KBHairline),
                shape = KBShapePanel
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.addons_detail_version),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = versionLine,
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        // Nothing to offer on a Play build (the update row drives a download +
        // install that build's manifest cannot perform - see PLAY_BUILD) or on
        // a debug build (a side-by-side install the release feed cannot update).
        // The changelog stays - it is informational.
        if (!com.kennyb1201.kbstream.BuildConfig.PLAY_BUILD &&
            !com.kennyb1201.kbstream.BuildConfig.DEBUG
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            UpdateRow(entryFocus = entryFocus)
        }
        // H3: guide/playlist metered downloads and app-update downloads are
        // two independent choices; the guide toggle defaults OFF.
        val meteredContext = LocalContext.current
        var guideMetered by remember(profileRowKey) {
            mutableStateOf(AppPreferences.getAllowMeteredGuideUpdates(meteredContext))
        }
        var appMetered by remember(profileRowKey) {
            mutableStateOf(AppPreferences.getAllowMeteredUpdates(meteredContext))
        }
        Spacer(modifier = Modifier.height(10.dp))
        ToggleRow(
            label = stringResource(R.string.settings_guide_refresh_metered),
            description = stringResource(R.string.settings_guide_refresh_metered_desc),
            checked = guideMetered,
            onToggle = { enabled ->
                guideMetered = enabled
                AppPreferences.setAllowMeteredGuideUpdates(meteredContext, enabled)
                com.kennyb1201.kbstream.data.iptv.EpgRefreshScheduler.schedule(meteredContext)
            }
        )
        Spacer(modifier = Modifier.height(8.dp))
        ToggleRow(
            label = stringResource(R.string.settings_app_update_metered),
            description = stringResource(R.string.settings_app_update_metered_desc),
            checked = appMetered,
            onToggle = { enabled ->
                appMetered = enabled
                AppPreferences.setAllowMeteredUpdates(meteredContext, enabled)
            }
        )
        if (changelog.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            // This plate IS a D-pad stop - twice over - and that is a change of
            // mind, not an oversight. With nothing focusable below the Update
            // row, a pane taller than the window could not scroll at all: on a
            // long changelog (the feed's body runs to MAX_CHANGELOG_CHARS) the
            // credits and the footer under it were unreachable, because Down
            // from the Update row found nothing and the viewport never moved.
            //
            // Two 1dp anchors rather than one node around the plate: the plate
            // itself can be taller than the window, and asking bring-into-view
            // for a rect taller than its viewport lands neither end of it. The
            // head anchor shows the first lines, the tail anchor the last, and
            // at the feed's cap the two stops overlap, so every line is on
            // screen at one of them.
            //
            // Neither anchor is a button: focusable() and nothing else, so OK
            // does nothing here. The old objection - a focusable box around the
            // text walked the D-pad into a wall of text that does nothing when
            // pressed - is answered by the treatment rather than by its
            // absence: no card, no scale, no glow, no ring beyond the 2dp
            // accent border every focused plate draws (transparent when it is
            // not, so the plate never resizes), exactly as the stats ranking
            // rows do it.
            //
            // Two states rather than one, because the anchors hand focus to
            // each other: a single state written by both would be cleared by
            // whichever callback ran last. The plate reads as focused when
            // either anchor holds it.
            var changelogHeadFocused by remember { mutableStateOf(false) }
            var changelogTailFocused by remember { mutableStateOf(false) }
            val changelogFocused = changelogHeadFocused || changelogTailFocused
            Surface(
                shape = KBShapePanel,
                colors = SurfaceDefaults.colors(
                    containerColor = if (changelogFocused) KBSurfaceRaised else KBPlateSurface,
                    contentColor = KBTextHi
                ),
                // Always 2dp wide: the hairline at rest and the focus ring on
                // focus, so swapping them never resizes the plate as the D-pad
                // moved through it (see TopShowRow in StatsScreen).
                border = Border(
                    border = BorderStroke(
                        width = 2.dp,
                        color = if (changelogFocused) KBAccent else KBHairline
                    ),
                    shape = KBShapePanel
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    // The head stop, at the top of the plate's content so the
                    // WHAT'S NEW label stays on screen with the first lines.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .onFocusChanged { changelogHeadFocused = it.isFocused }
                            .focusable()
                    )
                    Text(
                        text = stringResource(R.string.settings_whats_new),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        text = changelog,
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodySmall
                    )
                    // The tail stop. Composed whenever the plate is, with no
                    // length gate and no measurement: a changelog short enough
                    // to fit simply has both stops on screen at once.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .onFocusChanged { changelogTailFocused = it.isFocused }
                            .focusable()
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            // On a Play build the Update row above is not composed at all (in
            // place updates are not something a Play install can perform - see
            // PLAY_BUILD), so "check manually above" pointed at nothing and the
            // "installs without leaving the app" sentence described the wrong
            // update path. The Play copy says where updates actually come from.
            text = when {
                com.kennyb1201.kbstream.BuildConfig.PLAY_BUILD ->
                    stringResource(R.string.settings_updates_are_delivered_by_the_play_store)
                com.kennyb1201.kbstream.BuildConfig.DEBUG ->
                    stringResource(R.string.settings_this_is_a_debug_build_installed_alongside)
                else ->
                    stringResource(R.string.settings_about_updates_build_footnote)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        // The attribution this pane owes its data sources, and the place both
        // of them require it to be.
        //
        // TMDB's API FAQ is explicit that "the attribution must be within your
        // application's 'About' or 'Credits' type section", and requires the
        // logo alongside the notice sentence; Simkl's API rules name a
        // one-time "data from Simkl" line as an accepted placement. Both are
        // read-only, like every other line in this pane.
        Spacer(modifier = Modifier.height(10.dp))
        // The credits plate is the second scroll driver below the Update row:
        // with the changelog's stops ahead of it this one is reached by Down,
        // and it is what brings the two attribution rows into view when they
        // start below the fold. Focusable, not pressable - OK does nothing.
        var creditsFocused by remember { mutableStateOf(false) }
        Surface(
            shape = KBShapeCard,
            colors = SurfaceDefaults.colors(
                containerColor = if (creditsFocused) KBSurfaceRaised else KBSurface,
                contentColor = KBTextHi
            ),
            border = Border(
                border = BorderStroke(
                    width = 2.dp,
                    color = KBAccentText.copy(alpha = if (creditsFocused) 1f else 0f)
                ),
                shape = KBShapeCard
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { creditsFocused = it.isFocused }
                .focusable()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised, KBShapeCard)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_credits),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(modifier = Modifier.height(8.dp))
                AttributionRow(
                    // The drawable's own declared size, to the dp: TMDB's terms
                    // forbid changing the mark's aspect ratio, so nothing here
                    // scales it at all. See the mark's own comment.
                    mark = R.drawable.ic_tmdb_attribution,
                    markWidth = 154.dp,
                    markHeight = 20.dp,
                    text = TMDB_ATTRIBUTION_NOTICE
                )
                Spacer(modifier = Modifier.height(10.dp))
                AttributionRow(
                    // Square, and both dimensions given so the bitmap is drawn
                    // at its own proportions rather than stretched to the box.
                    mark = R.drawable.ic_simkl_mark,
                    markWidth = 20.dp,
                    markHeight = 20.dp,
                    text = SIMKL_DATA_CREDIT
                )
                Spacer(modifier = Modifier.height(10.dp))
                AttributionNotice(
                    // Text only: Trakt's requirement is the sentence, not a
                    // mark, and inventing a logo here would be a brand asset
                    // the app has no licence to draw.
                    text = TRAKT_ATTRIBUTION_NOTICE
                )
                Spacer(modifier = Modifier.height(10.dp))
                AttributionNotice(text = stringResource(R.string.settings_credit_tvdb))
                Spacer(modifier = Modifier.height(6.dp))
                AttributionNotice(text = stringResource(R.string.settings_credit_anilist))
                Spacer(modifier = Modifier.height(6.dp))
                AttributionNotice(text = stringResource(R.string.settings_credit_kitsu))
                Spacer(modifier = Modifier.height(6.dp))
                AttributionNotice(text = stringResource(R.string.settings_credit_mal))
                Spacer(modifier = Modifier.height(6.dp))
                AttributionNotice(text = stringResource(R.string.settings_credit_bingecat))
            }
        }
        // The credit the pane ends on. Centred because it is the one line here
        // that is about the app's author rather than the install.
        //
        // The last D-pad stop in the pane, and a scroll driver like the two
        // above it: a read-only line that took no focus is exactly what made a
        // long About unreachable, because the pane's only focusable node was at
        // the top. It is focusable, not pressable - there is nothing here to
        // open, and OK does nothing. The border is drawn on this wrapper with a
        // transparent container, so the footer line itself gains no filled
        // background.
        //
        // Nothing follows it: Down from here finds no target and the focus
        // stays put, which is the end of the pane.
        var footerFocused by remember { mutableStateOf(false) }
        Spacer(modifier = Modifier.height(14.dp))
        Surface(
            shape = KBShapeCard,
            colors = SurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = KBTextHi
            ),
            border = Border(
                border = BorderStroke(
                    width = 2.dp,
                    color = KBAccentText.copy(alpha = if (footerFocused) 1f else 0f)
                ),
                shape = KBShapeCard
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { footerFocused = it.isFocused }
                .focusable()
        ) {
            Text(
                text = stringResource(R.string.settings_made_with_by_kenny_b),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            )
        }
    }
}

/**
 * One attribution NOTICE with no mark: the whole line is the credit.
 *
 * Trakt's checklist asks for the sentence and nothing else, so the row keeps
 * the rhythm of the two marked rows above it without pretending to a brand mark
 * the app could not legally draw.
 */
@Composable
private fun AttributionNotice(text: String) {
    Text(
        text = text,
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth()
    )
}

/**
 * One attribution line: a brand mark and the credit that belongs with it.
 *
 * The mark is drawn at a FIXED box rather than at its intrinsic size because
 * the two marks have nothing in common - the TMDB wordmark is 7.7:1, the Simkl
 * mark is square - and an `Image` given only one of the two dimensions stretches
 * the other. Both stay small deliberately: TMDB's terms require its logo to be
 * less prominent than the mark that describes the app itself.
 */
@Composable
private fun AttributionRow(
    mark: Int,
    markWidth: Dp,
    markHeight: Dp,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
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
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Sync health: what the sync layer is actually doing, instead of "did that
 * change make it to the other TV?". Pull and push are reported separately
 * ("nothing arrives" and "nothing uploads" are different failures), plus the
 * outbox backlog, realtime channel state, and a one-shot force resync.
 */
@Composable
private fun SyncHealthSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sync = com.kennyb1201.kbstream.data.sync.SupabaseSync
    val profileManager = com.kennyb1201.kbstream.data.sync.ProfileManager

    val authState by sync.authState.collectAsStateWithLifecycle()
    val lastPull by sync.lastPullAtMs.collectAsStateWithLifecycle()
    val lastPush by sync.lastPushAtMs.collectAsStateWithLifecycle()
    val pendingUploads by sync.pendingOutboxCount.collectAsStateWithLifecycle()
    val realtime by sync.realtimeStatus.collectAsStateWithLifecycle()
    val channels by sync.realtimeChannelCount.collectAsStateWithLifecycle()
    val syncing by sync.isSyncing.collectAsStateWithLifecycle()
    val activeProfile by profileManager.activeProfile.collectAsStateWithLifecycle()
    val profiles by profileManager.profiles.collectAsStateWithLifecycle()

    // Local row counts are read on demand (Room suspends off the main thread
    // itself) and refreshed whenever a pull or push completes.
    var localRows by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastPull, lastPush) {
        localRows = runCatching {
            val db = com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
                .getInstanceScoped(context)
            "watched cache ${db.watchedStatusDao().count()} · " +
                "history ${db.watchHistoryDao().count()}"
        }.getOrNull()
    }

    val account = when (val state = authState) {
        is com.kennyb1201.kbstream.data.sync.SupabaseSync.AuthState.SignedIn -> state.email
        is com.kennyb1201.kbstream.data.sync.SupabaseSync.AuthState.SigningIn ->
            stringResource(R.string.settings_sync_signing_in)
        is com.kennyb1201.kbstream.data.sync.SupabaseSync.AuthState.Error -> state.message
        else -> stringResource(R.string.settings_sync_signed_out)
    }
    val profileName = activeProfile?.name ?: stringResource(R.string.settings_sync_no_profile)
    val profileLine = if (profiles.size > 1) {
        stringResource(R.string.settings_sync_profile_with_count, profileName, profiles.size)
    } else {
        profileName
    }

    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.settings_sync_health),
            color = KBAccentText,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KBShapePanel)
                .background(KBPlateSurface, KBShapePanel)
                .border(1.dp, KBHairline, KBShapePanel)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
        SyncStatRow(stringResource(R.string.settings_sync_account), account)
        SyncStatRow(
            stringResource(R.string.settings_sync_profile),
            profileLine
        )
        SyncStatRow(stringResource(R.string.settings_sync_last_pull), syncRelativeTime(lastPull))
        SyncStatRow(stringResource(R.string.settings_sync_last_push), syncRelativeTime(lastPush))
        // The automatic push's two halves, under the number that says it never
        // happened (spec 2026-11-14, F3). Both are durable: after a force-stop
        // and reopen they still answer, which is when a viewer looks.
        SyncStatRow(stringResource(R.string.settings_sync_backfill), sync.backfillDiagnostics(context))
        SyncStatRow(stringResource(R.string.settings_sync_flush_loop), sync.flushLoopDiagnostics(context))
        SyncStatRow(
            stringResource(R.string.settings_sync_pending_uploads),
            if (pendingUploads == 0) {
                stringResource(R.string.settings_sync_none_everything_uploaded)
            } else {
                stringResource(R.string.settings_sync_pending_rows, pendingUploads)
            }
        )
        SyncStatRow(
            stringResource(R.string.settings_sync_realtime),
            stringResource(R.string.settings_sync_realtime_status, realtime, channels)
        )
        SyncStatRow(
            stringResource(R.string.settings_sync_local_data),
            localRows ?: stringResource(R.string.settings_sync_reading)
        )
        SyncStatRow(stringResource(R.string.settings_sync_cleanup), sync.poisonSweepStatus(context))
        // F9: which encryption the saved sign-ins actually got; one TOKEN STORE
        // door, not two rows carrying the same answer. "encrypted" is
        // the normal answer; anything else is said out loud here and below, not
        // just in a log line nobody reads.
        val tokenStore = com.kennyb1201.kbstream.data.security.SecureTokenStore.healthWord()
        SyncStatRow(stringResource(R.string.settings_sync_token_store), tokenStore)
        if (com.kennyb1201.kbstream.data.security.SecureTokenStore.isFallingBack()) {
            // The two fallbacks are not the same promise any more (2026-12-12):
            // the plain file keeps the sign-in across a restart, memory only does
            // not, and the row above says which one and why.
            val plain = !tokenStore.startsWith("session-only")
            Text(
                text = if (plain) {
                    stringResource(R.string.settings_this_device_couldnt_build_the_token_key)
                } else {
                    stringResource(R.string.settings_this_device_couldnt_build_the_token_key_2)
                },
                color = KBDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        }

        Spacer(modifier = Modifier.height(10.dp))
        // What the last press actually did. The button had busy feedback and
        // then nothing: a failed resync was recorded as a non-fatal, logged, and
        // the label quietly returned to "FORCE FULL RESYNC", so the viewer could
        // not tell a completed resync from a failed one without re-reading the
        // health rows above. The outcome comes back through the call now, in the
        // same shape COPY DIAGNOSTICS uses below.
        var resyncStatus by remember { mutableStateOf<String?>(null) }
        KBCard(
            onClick = {
                if (!syncing) {
                    resyncStatus = null
                    sync.forceFullResync(context) { outcome -> resyncStatus = outcome }
                }
            },
            shape = KBShapeRow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised, KBShapeRow)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = if (syncing) stringResource(R.string.settings_syncing) else stringResource(R.string.settings_force_full_resync),
                    color = if (syncing) KBTextLo else KBAccentText,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = stringResource(R.string.settings_uploads_pending_changes_then_pulls_the_accounts),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
                resyncStatus?.let { outcome ->
                    Text(
                        text = outcome,
                        color = when {
                            outcome.startsWith(SupabaseSync.RESYNC_FAILED) -> KBDanger
                            outcome.startsWith(stringResource(R.string.settings_resync_skipped)) -> KBTextLo
                            else -> KBAccentText
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        // The benign action comes before the destructive one (settings reorg
        // §10.1, O2): a diagnostics copy is what a report needs, and it should
        // not sit behind a two-tap row that deletes progress.
        val diagnosticsScope = rememberCoroutineScope()
        var diagnosticsStatus by remember { mutableStateOf<String?>(null) }
        var diagnosticsBusy by remember { mutableStateOf(false) }
        KBCard(
            onClick = {
                if (diagnosticsBusy) return@KBCard
                diagnosticsBusy = true
                diagnosticsScope.launch {
                    runCatchingCancellable {
                        // One press, one path (spec 2026-11-12): build, write the
                        // file, copy, and a status that says which of those
                        // actually happened. It used to say "copied" whether or
                        // not the clipboard took the report.
                        diagnosticsStatus = com.kennyb1201.kbstream.data.reporting.Diagnostics
                            .press(context)
                    }.onFailure {
                        diagnosticsStatus = "failed: ${it.message}"
                    }
                    diagnosticsBusy = false
                }
            },
            shape = KBShapeRow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised, KBShapeRow)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_copy_diagnostics),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = diagnosticsStatus
                        ?: stringResource(R.string.settings_diagnostics_caption),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        // F5: a real opt-out. It used to be "use a build with no DSN", which a
        // public install cannot do; the switch takes effect on the next start
        // because Sentry is set up once, as the app starts.
        var crashReportsOn by remember {
            mutableStateOf(com.kennyb1201.kbstream.data.reporting.CrashReportPrefs.enabled(context))
        }
        KBCard(
            onClick = {
                crashReportsOn = !crashReportsOn
                com.kennyb1201.kbstream.data.reporting.CrashReportPrefs.setEnabled(
                    context,
                    crashReportsOn
                )
            },
            shape = KBShapeRow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised, KBShapeRow)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = if (crashReportsOn) {
                        stringResource(R.string.settings_send_crash_reports_on)
                    } else {
                        stringResource(R.string.settings_send_crash_reports_off)
                    },
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = stringResource(R.string.settings_crash_reports_and_a_10_sample_of),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        // Batch D: Clear Eye Badges folded into the one scoped History clear
        // surface (markers-only scope); no second divergent clear door here.
        Text(
            text = stringResource(R.string.settings_pull_timestamps_update_when_remote_changes_are),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun SyncStatRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The LABEL keeps its intrinsic width on a single line and the VALUE
        // takes the weight. The order matters: in a Row the un-weighted
        // children are measured first with the whole row available, so a value
        // that has to wrap claims the full width and starves the weighted
        // label down to a one-glyph column. That is what turned "CLEANUP"
        // into letters stacked vertically over its own value — its sweep
        // detail ("completed - history=0 overrides=0 - ...") is the only sync
        // value long enough to wrap. Same failure as the add-on header and the
        // Settings chip grids.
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

internal fun syncRelativeTime(timestampMs: Long): String =
    if (timestampMs <= 0L) {
        "never"
    } else {
        android.text.format.DateUtils.getRelativeTimeSpanString(
            timestampMs,
            System.currentTimeMillis(),
            android.text.format.DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }

@Composable
private fun UpdateRow(entryFocus: FocusRequester? = null) {
    // In-app update: checks GitHub releases, offers download + install.
    // State comes from AppUpdater so a launch-time auto-check is reflected
    // here too (row shows "Update available").
    val context = LocalContext.current
    val updateState by AppUpdater.state.collectAsStateWithLifecycle()
    // What the release says changed, from the release body the publish
    // workflow writes into it (see AppUpdater.releaseNotes). Blank for a
    // release with no body, which is why every use below is guarded.
    // The offer's notes, and also the ones carried across a landed install: the
    // confirmation is the only place the changelog of the build that just
    // arrived can still be read (see AppUpdater.UpdateState.Updated).
    val notes = when (val s = updateState) {
        is AppUpdater.UpdateState.Available -> s.notes
        is AppUpdater.UpdateState.Updated -> s.notes
        else -> ""
    }
    val label = when (val s = updateState) {
        is AppUpdater.UpdateState.Available -> stringResource(
            R.string.settings_update_available,
            s.versionName
        )
        is AppUpdater.UpdateState.Downloading -> stringResource(
            R.string.settings_update_downloading,
            s.percent
        )
        is AppUpdater.UpdateState.ReadyToInstall ->
            // A background download that is waiting for an idle box says so
            // (spec 2026-12-08, F2) instead of pretending it is installing now.
            if (s.waitingForIdle) {
                stringResource(R.string.settings_update_ready_idle)
            } else {
                stringResource(R.string.settings_update_ready_installing)
            }
        is AppUpdater.UpdateState.Checking ->
            stringResource(R.string.settings_update_checking)
        is AppUpdater.UpdateState.Updated -> stringResource(
            R.string.settings_update_updated,
            s.versionName
        )
        is AppUpdater.UpdateState.Failed ->
            stringResource(R.string.settings_update_failed)
        AppUpdater.UpdateState.UpToDate ->
            stringResource(R.string.settings_update_up_to_date)
        AppUpdater.UpdateState.Idle ->
            stringResource(R.string.settings_update_check)
    }
    val description = when (val s = updateState) {
        is AppUpdater.UpdateState.Available -> stringResource(
            R.string.settings_update_available_description,
            s.versionName
        )
        is AppUpdater.UpdateState.Downloading ->
            stringResource(R.string.settings_fetching_the_new_apk_the_app_relaunches)
        is AppUpdater.UpdateState.ReadyToInstall ->
            if (s.waitingForIdle) {
                stringResource(R.string.settings_update_downloaded_background)
            } else {
                stringResource(R.string.settings_update_handing)
            }
        is AppUpdater.UpdateState.Updated ->
            stringResource(R.string.settings_update_new_build)
        is AppUpdater.UpdateState.Failed ->
            s.message
        else -> stringResource(R.string.settings_update_published)
    }
    Column {
        KBCard(
            onClick = {
                when (val s = updateState) {
                    is AppUpdater.UpdateState.Available ->
                        AppUpdater.downloadAndInstall(context, s)
                    // A download the background fetched is installed by this
                    // press, exactly as the tap path always did (F2) - and it
                    // is installed NOW: no idle gate, no worker delay, and the
                    // queued background pipeline is cancelled (spec
                    // 2026-12-08). The stashed apkFile is the fallback for the
                    // case where the directory has been cleaned since.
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
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (entryFocus != null) Modifier.focusRequester(entryFocus) else Modifier
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KBSurfaceRaised, KBShapeRow)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        color = if (updateState is AppUpdater.UpdateState.Available) KBAccentText else KBTextHi,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = description,
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                    if (notes.isNotBlank()) {
                        Text(
                            text = notes,
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
                if (updateState is AppUpdater.UpdateState.Available) {
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = KBAccentText,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsImportBackupDialog(
    onDismiss: () -> Unit,
    onExportFirst: () -> Unit,
    onConfirm: () -> Unit
) {
    /*
     * The reported gap: picking a file applied it immediately, so a wrong pick
     * replaced a profile's history, watched marks and settings with no question
     * and no undo. The dialog names what is replaced and offers EXPORT FIRST as
     * its own answer, because "keep the current state" is the one thing a
     * viewer who picked the wrong file actually needs.
     *
     * CANCEL takes focus for the same reason SettingsClearHistoryDialog's does:
     * the dialog enters the tree in this frame, so the focus ask is retried
     * across frames until it answers true rather than issued once to a node that
     * is not attached yet.
     */
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < 12) {
            awaitFrame()
            landed = runCatching { cancelFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        KBDialogPanel(title = stringResource(R.string.settings_import_this_backup)) {
            Text(
                text = stringResource(R.string.settings_importing_replaces_this_profiles_watch_history_watched),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(R.string.settings_a_file_from_a_newer_version_is),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(label = stringResource(R.string.action_import), danger = true, onClick = onConfirm)
                KBButton(label = stringResource(R.string.settings_export_first), onClick = onExportFirst)
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.focusRequester(cancelFocusRequester),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun SettingsClearHistoryDialog(
    onDismiss: () -> Unit,
    onConfirm: (com.kennyb1201.kbstream.data.history.HistoryClearScope) -> Unit
) {
    val activeProfile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
        .collectAsStateWithLifecycle().value
    var selectedScope by remember {
        mutableStateOf(com.kennyb1201.kbstream.data.history.HistoryClearScope.RESUME_ONLY)
    }
    /*
     * The SAFE action is the default stop.
     *
     * The dialog claimed no initial focus, so Compose landed on the first
     * focusable node in it - CLEAR, which is drawn before CANCEL - and a double
     * tap of OK ("open it, then confirm it") wiped every resume position on the
     * device. CANCEL now takes focus explicitly, through the verified retry the
     * rest of the app uses: the dialog enters the tree in this same frame, and
     * requestFocus() answers false for a node that is not attached yet rather
     * than throwing, which is why the loop reads its answer (see
     * KBStatusMessage) instead of wrapping it in a try.
     */
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < 12) {
            awaitFrame()
            landed = runCatching { cancelFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        // The app's one dialog plate (see KBDialogPanel), not a hand-rolled
        // Column: this drew its own fill, its own 38% ring, 22x20 padding and a
        // heading that was headlineSmall but NOT SemiBold, so the dialog sat
        // 2dp tighter vertically and its heading lighter than every other
        // dialog in the app.
        KBDialogPanel(title = stringResource(R.string.settings_clear_continue_watching_2)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Batch D1/G6: one scoped surface; every scope names exactly
                // what it clears, what stays and what happens to trackers.
                com.kennyb1201.kbstream.data.history.HistoryClearScope.values().forEach { scope ->
                    KBButton(
                        label = com.kennyb1201.kbstream.ui.history.historyClearScopeLabel(scope),
                        danger = scope == selectedScope,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { selectedScope = scope }
                    )
                }
            }
            Text(
                text = com.kennyb1201.kbstream.ui.history.historyClearScopeDescription(selectedScope),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = activeProfile?.name ?: stringResource(R.string.settings_this_profile),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(
                    label = stringResource(R.string.addons_clear),
                    danger = true,
                    onClick = { onConfirm(selectedScope) }
                )
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.focusRequester(cancelFocusRequester),
                    onClick = onDismiss
                )
            }
        }
    }
}

/**
 * The question turning the TorBox library sync off has to ask.
 *
 * Its default is KEEP - focus lands there, and the destructive row says what it
 * is about to remove - because the titles are already the viewer's list: the
 * sync put them there, the Library draws them like any other row, and removing
 * them is the destructive direction, not the safe one. Only rows the sync wrote
 * are ever counted or removed; a manual add is never in the number.
 */
@Composable
private fun TorBoxRemoveSyncedDialog(
    count: Int,
    onKeep: () -> Unit,
    onRemove: () -> Unit
) {
    val keepFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < 12) {
            awaitFrame()
            landed = runCatching { keepFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onKeep) {
        SettingsModalHold()
        KBDialogPanel(title = stringResource(R.string.settings_remove_the_synced_titles)) {
            Text(
                text = pluralStringResource(
                    R.plurals.settings_torbox_sync_added,
                    count,
                    count
                ),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(
                    label = stringResource(R.string.settings_keep),
                    modifier = Modifier.focusRequester(keepFocusRequester),
                    onClick = onKeep
                )
                KBButton(
                    label = pluralStringResource(
                        R.plurals.settings_torbox_remove_count,
                        count,
                        count
                    ),
                    danger = true,
                    onClick = onRemove
                )
            }
        }
    }
}

// ── Helper composables ──────────────────────────────────────────

/**
 * A labeled option row for the audio-tuning settings: description under the
 * label, then the pills, four per line.
 */
/**
 * Which installed app the External engine hands a title to.
 *
 * Raised the moment that engine is picked while more than one candidate is
 * installed, because choosing the engine is choosing a player and a viewer who
 * never comes back to this section should not end up on whichever app the probe
 * found first. Every player the device exposes is listed - this app can only
 * see the apps its manifest <queries> declares - plus the system's own chooser,
 * which is the honest answer for someone who uses more than one.
 *
 * [onChooseCustom] is the way out for the case the list itself cannot cover: an
 * installed player that the probe cannot see at all, because its manifest
 * declares no video handler.
 */
@Composable
private fun SettingsExternalPlayerDialog(
    players: List<ExternalPlayer.Installed>,
    selectedPackage: String?,
    askEachTime: Boolean,
    onPick: (ExternalPlayer.Installed) -> Unit,
    onAskEachTime: () -> Unit,
    onChooseCustom: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        // The shared dialog plate, at this dialog's own width: it was drawn by
        // hand here too, which is where the 2dp-tighter vertical rhythm and the
        // lighter heading came from.
        KBDialogPanel(title = stringResource(R.string.settings_play_titles_in_which_app), width = 640.dp) {
            Text(
                text = stringResource(R.string.settings_every_video_player_installed_on_this_device),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 16.dp)
            ) {
                players.forEach { player ->
                    KBCard(
                        onClick = { onPick(player) },
                        shape = KBShapeRow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        KBChoiceChip(
                            label = player.label,
                            selected = selectedPackage == player.packageName,
                            modifier = Modifier.fillMaxWidth(),
                            shape = KBShapeRow
                        )
                    }
                }
                KBCard(
                    onClick = onChooseCustom,
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    KBChoiceChip(
                        label = stringResource(R.string.settings_choose_custom_app_2),
                        selected = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KBShapeRow
                    )
                }
                KBCard(
                    onClick = onAskEachTime,
                    shape = KBShapeRow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    KBChoiceChip(
                        label = stringResource(R.string.settings_ask_every_time_system_chooser_2),
                        selected = askEachTime,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KBShapeRow
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(label = stringResource(R.string.action_done), onClick = onDismiss)
            }
        }
    }
}

/**
 * Every app installed on this device, for the engine's hand-picked choice.
 *
 * The picker above lists what the video probe found, which is every app that
 * ANSWERS a video request - and that is not every app that can play one. A TV
 * build of a player may declare no video request at all (VidHub's Play Store TV
 * APK is the field case), so no probe of any width can see it; naming the app by
 * hand is the only way in, and it is the only way to play through it.
 *
 * The list is long by nature - every launchable app on the box - so it scrolls
 * inside a bounded height rather than growing past the panel, and the first row
 * puts the probe's own pick back so the override is never a one-way door.
 */
@Composable
private fun SettingsCustomPlayerDialog(
    apps: List<ExternalPlayer.Installed>,
    selectedPackage: String?,
    onPick: (ExternalPlayer.Installed) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        KBDialogPanel(title = stringResource(R.string.settings_pick_the_app_by_hand), width = 640.dp) {
            Text(
                text = stringResource(R.string.settings_every_app_installed_on_this_device_including),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth()
                    // Bounded, because the panel is: a column of every app on a
                    // box would run off the bottom of a 1080p screen, and the
                    // DONE button under it has to stay reachable.
                    .height(280.dp)
            ) {
                item(key = "detected") {
                    KBCard(
                        onClick = onClear,
                        shape = KBShapeRow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        KBChoiceChip(
                            label = stringResource(R.string.settings_detected_players_only),
                            selected = selectedPackage == null,
                            modifier = Modifier.fillMaxWidth(),
                            shape = KBShapeRow
                        )
                    }
                }
                items(apps, key = { it.packageName }) { app ->
                    KBCard(
                        onClick = { onPick(app) },
                        shape = KBShapeRow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        KBChoiceChip(
                            label = app.label,
                            selected = selectedPackage == app.packageName,
                            modifier = Modifier.fillMaxWidth(),
                            shape = KBShapeRow
                        )
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(label = stringResource(R.string.action_done), onClick = onDismiss)
            }
        }
    }
}

/**
 * A labeled option row for the audio-tuning settings: description under the
 * label, then the pills, four per line.
 */
@Composable
private fun AudioTuningRow(
    label: String,
    description: String,
    options: List<Pair<String, Int>>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val kidsGate = LocalSettingsKidsGate.current
    val searchKey = SettingsSearchIndex.entryForLabel(label)?.key
    Text(
        text = label,
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall,
        // Bound by its own label, the way the shared row primitives are: the
        // tuning rows (Audio Output, Audio Downmix, Volume Boost) are custom
        // layouts, so nothing else would register them with the search index.
        modifier = Modifier
            .searchAnchor(SettingsSearchIndex.entryForLabel(label))
            .padding(bottom = 4.dp)
    )
    options.chunked(4).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (name, value) ->
                SettingsPillCard(onClick = {
                    // Batch C2: Audio Output / Downmix / Volume are global audio
                    // writes on a kids profile, so they take the B1 parent PIN.
                    if (kidsGate != null) {
                        kidsGate.gate(searchKey) { onSelect(value) }
                    } else {
                        onSelect(value)
                    }
                }) {
                    PillChip(name, selected == value)
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
    Text(
        text = description,
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall
    )
}

/**
 * Every rail that can feed the Spotlight hero, keyed the way Home keys it.
 *
 * Three sources, merged and de-duplicated:
 *  - the arrangement Home renders (`KBHomeOrderPrefs.get`), so every rail the
 *    viewer can actually see is offered: built-ins, add-on catalogs, custom
 *    catalogs;
 *  - every installed add-on catalog, so a rail that exists but was never
 *    arranged still is;
 *  - the trending-day default, which is not a rail.
 *
 * Left out on purpose: Continue Watching and Upcoming (progress rails, not
 * catalogs - see BILLBOARD_EXCLUDED_FEED_KEYS) and Library rows, whose `list:`
 * keys the Home's rail->feed lookup cannot resolve, so a chip for one would
 * select nothing.
 *
 * Labelled by the viewer's own rename first, then the add-on's catalog name,
 * then the built-in title, and finally the key's last segment - never the whole
 * raw key, which is what the old row printed.
 */
private fun billboardFeedOptions(context: Context): List<Pair<String, String>> {
    val order = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.get(context)
    val addonTitles = runCatching {
        com.kennyb1201.kbstream.data.addon.AddonManager.getInstance(context)
            .getCatalogConfigurations()
            .filterNot { it.catalog.isSearchPlaceholder }
            .associate { config ->
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.addonKeyFromManifest(
                    config.addonManifestUrl,
                    config.catalog.type,
                    config.catalog.id
                ) to config.catalog.displayName
            }
    }.getOrDefault(emptyMap())

    val keys = (
        listOf(AppPreferences.BILLBOARD_TRENDING_DAY_FEED) +
            order.order +
            addonTitles.keys
        )
        .distinct()
        .filter { key -> com.kennyb1201.kbstream.ui.home.billboardFeedOffered(key) }
        .filterNot { key -> key.startsWith("list:") }

    return keys.map { key ->
        val title = order.renames[key]?.takeIf { it.isNotBlank() }
            ?: addonTitles[key]
            ?: com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.builtinDefaultTitle(context, key)
            ?: key.substringAfterLast(':').ifBlank { key }
        key to com.kennyb1201.kbstream.ui.home.billboardFeedLabel(title)
    }
}

/**
 * The Spotlight billboard's three controls: catalogs, hold, trailer mode.
 *
 * The same three the phone's Home manager dialog offers, writing the same
 * prefs - one billboard, one set of values, whichever screen names them. They
 * live in Settings on the TV because a TV has no Home manager dialog of its own
 * (its "Manage rails" press goes to Add-ons), which is where the spec puts them
 * when there is no Home manager to host them.
 *
 * The catalog chooser lists the feeds a TV Home can be fed from without a rail
 * inventory: the trending-day default and the three built-in rows, plus any key
 * the stored selection already names (so an older pick stays deselectable
 * rather than silently sticking). The phone's dialog still lists every rail.
 */
@Composable
internal fun BillboardSettingsSection(syncedRevision: Long) {
    val context = LocalContext.current
    // The billboard's own on/off (spec 2026-11-12).
    //
    // The pref and the Home's gate for it already existed - and the PHONE already
    // writes it, from its Home manager - but the TV had no setter anywhere, so a
    // TV viewer could only get rid of the hero by switching the Home layout to
    // Modern. Per-PROFILE like the layout it belongs to (see
    // AppPreferences.getHomeBillboardEnabled, spec 2026-11-15): profile 2's
    // billboard settings stay with profile 2, and a switch does not reset them.
    //
    // All four re-seed on the sync revision, exactly like the Home-layout and
    // card-expand mirrors above: these keys are TV-scoped, so another TV's
    // change is the one thing this section has to follow LIVE. Seeded on entry
    // they froze for as long as Settings stayed open, which read as "the sync is
    // broken" on the very screen a viewer opens to watch it land (spec
    // 2026-11-30, TV Settings synced rows stale). The revision arrives as a
    // parameter because this section is a top-level function; it is the same
    // single collect `SettingsScreen` already makes.
    var billboardOn by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeBillboardEnabled(context))
    }
    var feeds by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeBillboardFeeds(context))
    }
    var cycleMs by remember(syncedRevision) {
        mutableLongStateOf(AppPreferences.getHomeBillboardCycleMs(context))
    }
    var trailerMode by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeBillboardTrailerMode(context))
    }
    var trailerDelayMs by remember(syncedRevision) {
        mutableLongStateOf(AppPreferences.getHomeBillboardTrailerDelayMs(context))
    }
    var trailerMuted by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getHomeBillboardTrailerMuted(context))
    }

    fun writeFeeds(next: List<String>) {
        // The shared rule, so this row and the phone's dialog write the same
        // list: the excluded progress rails are dropped and an empty pick is the
        // default selection, never an empty feed.
        val normalized = com.kennyb1201.kbstream.ui.home.normalizeBillboardFeeds(next)
        feeds = normalized
        AppPreferences.setHomeBillboardFeeds(context, normalized)
    }

    // The rails THIS Home draws, not a hardcoded four.
    //
    // The phone's picker lists its Home manager's rows; the TV has no such
    // dialog, so it lists the arrangement the Home actually renders - the order
    // blob's keys (built-ins, add-on catalogs, custom catalogs) plus every
    // installed add-on catalog, so a rail that exists but has never been
    // arranged is still offered. Labelled by its rename, its catalog name, or
    // its built-in title, and cut to chip width by the shared label rule.
    var catalogOptions by remember {
        mutableStateOf(listOf<Pair<String, String>>())
    }
    LaunchedEffect(feeds) {
        catalogOptions = withContext(kotlinx.coroutines.Dispatchers.IO) {
            billboardFeedOptions(context)
        }
    }

    // The on/off row leads the section: every row under it configures the hero
    // this one switches off.
    Text(
        text = stringResource(R.string.settings_billboard),
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .searchAnchor(SettingsSearchIndex.entryForLabel("Billboard"))
            .padding(bottom = 4.dp)
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false, true).forEach { value ->
            SettingsPillCard(onClick = {
                billboardOn = value
                AppPreferences.setHomeBillboardEnabled(context, value)
            }) {
                PillChip(
                    stringResource(
                        if (value) R.string.player_toggle_on else R.string.player_toggle_off
                    ),
                    billboardOn == value
                )
            }
        }
    }
    Text(
        text = stringResource(R.string.settings_off_hides_the_spotlight_hero_and_starts),
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)
    )

    // Everything below configures a hero that is not on screen while the toggle
    // is Off (F3): dimmed, out of the D-pad's walk, and inert on a press. It is
    // only the CONTROLS that stop - none of the stored values is touched, so
    // turning the billboard back on restores them exactly as they were.
    Column(modifier = Modifier.alpha(if (billboardOn) 1f else 0.4f)) {

        // ONE row, not a grid (spec 2026-11-12).
        //
        // The chooser now lists every rail the Home can draw, so a chip per catalog
        // ran to many rows and made Settings long enough to be a scroll of chips
        // between two unrelated settings. The row says what the selection is and
        // opens the multi-select dialog, where the same options live - the list is
        // as long as the catalogs are, but inside a bounded panel.
        var catalogsOpen by remember { mutableStateOf(false) }
        val defaultCatalogLabel = catalogOptions
            .firstOrNull { (key, _) -> key == AppPreferences.BILLBOARD_TRENDING_DAY_FEED }
            ?.second
            ?: "Trending today"
        // Ordered by the options, not by the stored list, so the summary reads in
        // the same order the dialog lists.
        val summary = if (catalogOptions.isEmpty()) {
            stringResource(R.string.settings_reading_your_home_rails)
        } else {
            com.kennyb1201.kbstream.ui.home.billboardFeedsSummary(
                selectedLabels = catalogOptions.filter { (key, _) -> key in feeds }
                    .map { (_, label) -> label },
                defaultLabel = defaultCatalogLabel
            )
        }
        KBCard(
            onClick = { if (billboardOn) catalogsOpen = true },
            shape = KBShapeRow,
            modifier = Modifier
                .fillMaxWidth()
                // The search entry points at the row that replaced the chips.
                .searchAnchor(SettingsSearchIndex.entryForLabel("Billboard catalogs"))
                .focusProperties { if (!billboardOn) canFocus = false }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_billboard_catalogs),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = summary,
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.padding(start = 16.dp)
                )
            }
        }
        Text(
            text = stringResource(R.string.settings_which_catalogs_feed_the_spotlight_hero_pick),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)
        )
        if (catalogsOpen) {
            BillboardCatalogsDialog(
                options = catalogOptions,
                selected = feeds,
                // Done writes through the same normalizer the chips did; dismiss
                // (BACK, or a tap outside) is Cancel and writes nothing.
                onConfirm = { picked ->
                    writeFeeds(picked)
                    catalogsOpen = false
                },
                onDismiss = { catalogsOpen = false }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.settings_billboard_hold),
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .searchAnchor(SettingsSearchIndex.entryForLabel("Billboard hold"))
                .padding(bottom = 4.dp)
        )
        Text(
            text = stringResource(R.string.settings_syncs_between_tvs),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppPreferences.BILLBOARD_CYCLE_OPTIONS_MS.forEach { option ->
                SettingsPillCard(
                    onClick = {
                        if (billboardOn) {
                            cycleMs = option
                            AppPreferences.setHomeBillboardCycleMs(context, option)
                        }
                    },
                    modifier = Modifier.focusProperties { if (!billboardOn) canFocus = false }
                ) {
                    PillChip(
                        com.kennyb1201.kbstream.ui.home.billboardCycleLabel(option),
                        cycleMs == option
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.settings_billboard_trailer),
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .searchAnchor(SettingsSearchIndex.entryForLabel("Billboard trailer"))
                .padding(bottom = 4.dp)
        )
        Text(
            text = stringResource(R.string.settings_auto_play_waits_the_billboard_trailer_delay),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.kennyb1201.kbstream.data.settings.BillboardTrailerMode.entries.forEach { mode ->
                SettingsPillCard(
                    onClick = {
                        if (billboardOn) {
                            trailerMode = mode
                            AppPreferences.setHomeBillboardTrailerMode(context, mode)
                        }
                    },
                    modifier = Modifier.focusProperties { if (!billboardOn) canFocus = false }
                ) {
                    PillChip(
                        com.kennyb1201.kbstream.ui.home.billboardTrailerModeLabel(mode),
                        trailerMode == mode
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val delayEnabled = billboardOn &&
            trailerMode == com.kennyb1201.kbstream.data.settings.BillboardTrailerMode.AUTO
        Text(
            text = stringResource(R.string.settings_billboard_trailer_delay),
            color = if (delayEnabled) KBTextHi else KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .searchAnchor(SettingsSearchIndex.entryForLabel(stringResource(R.string.settings_billboard_trailer_delay)))
                .padding(bottom = 4.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.alpha(if (delayEnabled) 1f else 0.35f)
        ) {
            AppPreferences.HERO_TRAILER_DELAY_OPTIONS_MS.forEach { ms ->
                SettingsPillCard(
                    onClick = {
                        if (delayEnabled) {
                            trailerDelayMs = ms
                            AppPreferences.setHomeBillboardTrailerDelayMs(context, ms)
                        }
                    },
                    modifier = Modifier.focusProperties {
                        if (!delayEnabled) canFocus = false
                    }
                ) {
                    PillChip(
                        AppPreferences.heroTrailerDelayLabel(ms),
                        delayEnabled && trailerDelayMs == ms
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        ToggleRow(
            label = stringResource(R.string.settings_mute_billboard_trailer),
            description = stringResource(R.string.settings_play_billboard_trailers_without_sound),
            checked = trailerMuted,
            enabled = billboardOn,
            onToggle = {
                if (billboardOn) {
                    trailerMuted = it
                    AppPreferences.setHomeBillboardTrailerMuted(context, it)
                }
            }
        )
    }
}

/**
 * The multi-select catalogs dialog (spec 2026-11-12).
 *
 * Same options, labels, order and exclusions as the chip grid it replaced -
 * [billboardFeedOptions] - and the same write path: DONE hands the checked keys
 * back to the section, which normalizes them through [normalizeBillboardFeeds]
 * (so Continue Watching/Upcoming can never be written, and unchecking every
 * catalog restores the default rather than leaving the hero empty).
 *
 * It follows the pane's existing dialog pattern, the one the external-player
 * pickers use: androidx.compose.ui.window.Dialog + KBDialogPanel + KBCard rows
 * with PillChips, DONE in the footer. The dialog holds a DRAFT, so BACK or any
 * other dismiss is Cancel and writes nothing - Done is the only commit - and
 * the list is bounded because the panel is: a full catalog list on a box with
 * many add-ons would otherwise push DONE off the screen.
 */
@Composable
private fun BillboardCatalogsDialog(
    options: List<Pair<String, String>>,
    selected: List<String>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(selected) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        KBDialogPanel(title = stringResource(R.string.settings_billboard_catalogs), width = 640.dp) {
            Text(
                text = stringResource(R.string.settings_which_catalogs_feed_the_spotlight_hero_pick_2),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            if (options.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_reading_your_home_rails),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 16.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth()
                        // Bounded, because the panel is and DONE has to stay
                        // reachable however many catalogs are installed.
                        .height(320.dp)
                ) {
                    items(options, key = { (key, _) -> key }) { (key, label) ->
                        KBCard(
                            onClick = {
                                draft = if (key in draft) draft - key else draft + key
                            },
                            shape = KBShapeRow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            KBChoiceChip(
                                label = label,
                                selected = key in draft,
                                modifier = Modifier.fillMaxWidth(),
                                shape = KBShapeRow
                            )
                        }
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(label = stringResource(R.string.action_cancel), onClick = onDismiss)
                KBButton(label = stringResource(R.string.action_done), onClick = { onConfirm(draft) })
            }
        }
    }
}

/**
 * One language list, as a wrapping grid of chips.
 *
 * The list itself is [PlayerTrackBridge.LANGUAGE_OPTIONS] - the player's track
 * panel offers the same choices, and both used to spell them out separately,
 * which is how a language could end up selectable in one place and not the
 * other.
 *
 * The grid wraps because eleven chips are more than this pane is wide: the
 * pane is the screen minus the settings rail and its padding, about 560dp on a
 * 1080p set, while the chips in one line want roughly 840dp. A plain Row simply
 * ran out of width part way along and handed each chip after that whatever was
 * left - "Chinese" and the three behind it were squeezed into a column of
 * single letters, and the last of them to nothing at all. A FlowRow wraps
 * instead, so every language is on screen at its own width; there is no way to
 * scroll a row sideways with a TV remote, so nothing may be laid out off the
 * end of one.
 */
@Composable
private fun AppLanguagePickerDialog(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        AppLanguagePickerPanel(selected = selected, onSelect = onSelect, onDismiss = onDismiss)
    }
}

@Composable
internal fun AppLanguagePickerPanel(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedFocus = remember { FocusRequester() }
    val selectedIndex = AppLanguage.PICKER_OPTIONS
        .indexOfFirst { it.second == selected }
        .coerceAtLeast(0)
    val pickerListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0)
    )
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < 12) {
            awaitFrame()
            landed = runCatching { selectedFocus.requestFocus() }.getOrDefault(false)
            attempts++
        }
    }
    KBDialogPanel(title = stringResource(R.string.settings_app_language), width = 560.dp) {
        LazyColumn(
            state = pickerListState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(items = AppLanguage.PICKER_OPTIONS, key = { it.second }) { (label, code) ->
                KBCard(
                    onClick = { onSelect(code) },
                    shape = KBShapeRow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (code == selected) Modifier.focusRequester(selectedFocus)
                            else Modifier
                        )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        KBChoiceChip(
                            label = label,
                            selected = code == selected,
                            modifier = Modifier.weight(1f),
                            shape = KBShapeRow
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
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp)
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
            style = MaterialTheme.typography.bodySmall
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            KBButton(label = stringResource(R.string.action_close), onClick = onDismiss)
        }
    }
}

@Composable
private fun AppRegionPickerDialog(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        AppRegionPickerPanel(selected = selected, onSelect = onSelect, onDismiss = onDismiss)
    }
}

@Composable
internal fun AppRegionPickerPanel(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedFocus = remember { FocusRequester() }
    val options = AppRegion.pickerOptions()
    val selectedIndex = options
        .indexOfFirst { it.second == selected }
        .coerceAtLeast(0)
    val pickerListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0)
    )
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < 12) {
            awaitFrame()
            landed = runCatching { selectedFocus.requestFocus() }.getOrDefault(false)
            attempts++
        }
    }
    KBDialogPanel(title = stringResource(R.string.settings_region), width = 560.dp) {
        LazyColumn(
            state = pickerListState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(items = options, key = { it.second }) { (label, code) ->
                KBCard(
                    onClick = { onSelect(code) },
                    shape = KBShapeRow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (code == selected) Modifier.focusRequester(selectedFocus)
                            else Modifier
                        )
                ) {
                    KBChoiceChip(
                        label = stringResource(R.string.settings_1_value_2_value, label, code),
                        selected = code == selected,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KBShapeRow
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.settings_region_auto_note),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            KBButton(label = stringResource(R.string.action_close), onClick = onDismiss)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageChipGrid(
    selected: String,
    onSelect: (String) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PlayerTrackBridge.LANGUAGE_OPTIONS.forEach { (label, code) ->
            val shown = if (code.isBlank()) stringResource(R.string.player_language_auto) else label
            SettingsPillCard(onClick = { onSelect(code) }) {
                PillChip(shown, PlayerTrackBridge.languagePillSelected(selected, code))
            }
        }
    }
}

@Composable
private fun PillChip(label: String, selected: Boolean) {
    KBChoiceChip(label = label, selected = selected)
}

// ── The custom accent picker ──────────────────────────────────────
// Degrees / percent per D-pad step. Sized so the whole range is reachable by
// TAPPING - 30 presses for the hue wheel, 20 for each fraction - so that a
// remote which emits no key repeats at all is still usable. A remote that does
// repeat accelerates instead (see KBColorSlider).
private const val CUSTOM_ACCENT_HUE_STEP = 12
private const val CUSTOM_ACCENT_PERCENT_STEP = 5

/** The hue bar's sweep: the colour wheel, flattened to a bar, red to red. */
private val CustomAccentHueBrush = Brush.horizontalGradient(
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
 * The global theme accent: a grid of the palette's colours, applied the moment
 * one is picked, plus a custom colour MIXED on three D-pad bars. The choice is
 * stored - and synced - as an INDEX; the live theme state is refreshed here so
 * every screen repaints at once instead of waiting for the next launch or
 * profile switch.
 */
@Composable
private fun AccentColorPicker() {
    val context = LocalContext.current
    // The accent INDEX is a synced pref (the custom colour beside it is
    // synced too), so the grid's selection is keyed on the sync revision: an
    // accent picked on another TV moves the ring here instead of at the next
    // visit to this screen. F7: a synced change also re-seeds the mixing bars
    // below so pressing Custom cannot write a stale colour back.
    val syncedRevision by com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
        .revision.collectAsStateWithLifecycle()
    var selectedIndex by remember(syncedRevision) {
        mutableStateOf(AppPreferences.getAccentIndex(context, DEFAULT_ACCENT_INDEX))
    }
    // The colour being mixed, as its three bars. Seeded once - from the stored
    // custom colour when there is one, and otherwise from the accent in force
    // right now - so the bars open where the viewer left off, or at the colour
    // they already like, rather than at black.
    val seed = remember {
        hsvFromArgb(
            (
                customAccentColorOrNull(AppPreferences.getCustomAccent(context))
                    ?: KBAccent
                ).toArgb()
        )
    }
    var hue by remember { mutableIntStateOf(seed.hue.roundToInt().coerceIn(0, 359)) }
    var saturation by remember {
        mutableIntStateOf((seed.saturation * 100f).roundToInt().coerceIn(0, 100))
    }
    var brightness by remember {
        mutableIntStateOf((seed.brightness * 100f).roundToInt().coerceIn(0, 100))
    }
    // F7: synced accent change while this picker is open re-seeds the bars so
    // pressing Custom or stepping a bar can never write a stale colour back.
    LaunchedEffect(syncedRevision) {
        val seeded = hsvFromArgb(KBAccent.toArgb())
        hue = seeded.hue.roundToInt().coerceIn(0, 359)
        saturation = (seeded.saturation * 100f).roundToInt().coerceIn(0, 100)
        brightness = (seeded.brightness * 100f).roundToInt().coerceIn(0, 100)
    }
    val dynamicLocked = kbDynamicColorState.value
    val customColor = kbCustomAccentState.value

    // The three bars as the colour they add up to. A function rather than a
    // value read at composition: a key handler must apply the state it just
    // wrote, not the frame it is still drawing.
    fun mixedColor(): Int = argbFromHsv(hue.toFloat(), saturation / 100f, brightness / 100f)

    // A bar step IS choosing the colour: it stores the mixed ARGB, moves the
    // accent to the custom sentinel and re-mirrors the live theme state, so
    // every screen repaints at that step - the same call the AMOLED toggles and
    // the palette swatches depend on. Mixing with no colour stored yet leaves
    // nothing behind: the sentinel resolves to the palette default until then
    // (see ui.theme.accentForIndex), so the app is never accentless.
    fun applyCustom() {
        if (dynamicLocked) return
        AppPreferences.setAccentPair(context, CUSTOM_ACCENT_INDEX, mixedColor())
        selectedIndex = CUSTOM_ACCENT_INDEX
        refreshThemeMirrors(context)
    }

    val accentEntry = SettingsSearchIndex.entryFor("interface.accent-color")
    val customEntry = SettingsSearchIndex.entryFor("interface.accent-custom")
    val pickerFlashing = isFlashingSetting(accentEntry) || isFlashingSetting(customEntry)
    Column(
        modifier = Modifier.background(
            if (pickerFlashing) KBAccent.copy(alpha = 0.25f) else Color.Transparent
        )
    ) {
        Text(
            text = stringResource(R.string.settings_accent_color),
            color = KBTextHi,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.searchAnchor(accentEntry)
        )
        Text(
            text = if (dynamicLocked) {
                stringResource(R.string.settings_accent_dynamic_locked)
            } else {
                stringResource(R.string.settings_the_highlight_used_across_the_whole_app)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(modifier = Modifier.height(8.dp))
        AccentColorGrid(
            selectedIndex = selectedIndex,
            customColor = customColor,
            onSelect = { index ->
                if (!dynamicLocked && index != selectedIndex) {
                    selectedIndex = index
                    // One atomic pair write: picking a palette swatch clears
                    // the stale custom colour to 0, picking Custom adopts what
                    // the bars show. The sync builder stamps both together.
                    AppPreferences.setAccentPair(
                        context,
                        index,
                        if (index == CUSTOM_ACCENT_INDEX) mixedColor() else 0
                    )
                    // The pref alone paints nothing: the live theme state is
                    // the one the Compose tokens read, so it is re-mirrored
                    // here - the same call the AMOLED toggles depend on.
                    refreshThemeMirrors(context)
                }
            }
        )
        Spacer(modifier = Modifier.height(12.dp))
        // The custom entry. There is no colour wheel and no free pointer on a
        // television, and almost nobody can recite a colour code, so the value
        // is MIXED on three bars - each focused with up/down and nudged with
        // left/right - and applies on every step.
        Text(
            text = stringResource(R.string.settings_custom_color),
            color = KBTextHi,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.searchAnchor(customEntry)
        )
        Text(
            text = stringResource(R.string.settings_nudge_the_bars_with_left_and_right),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(Color(mixedColor()), KBShapePill)
            )
            Text(
                text = customAccentHexText(mixedColor()),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = if (selectedIndex == CUSTOM_ACCENT_INDEX) {
                    stringResource(R.string.settings_in_use)
                } else {
                    stringResource(R.string.settings_move_a_bar_to_apply)
                },
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
        val pickedContrast = minContrastAgainstSurfaces(mixedColor())
        if (pickedContrast < KB_ACCENT_TEXT_MIN_CONTRAST) {
            Text(
                text = stringResource(
                    R.string.settings_low_contrast_warning,
                    (pickedContrast * 10).roundToInt() / 10f,
                    customAccentHexText(readableAccentShade(mixedColor()))
                ),
                color = KBDangerHi,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        KBColorSlider(
            label = stringResource(R.string.settings_hue),
            valueText = "$hue\u00B0",
            fraction = hue / 360f,
            brush = CustomAccentHueBrush,
            onStep = { steps ->
                if (dynamicLocked) {
                    false
                } else {
                    val next = (hue + steps * CUSTOM_ACCENT_HUE_STEP).coerceIn(0, 359)
                    if (next == hue) false else {
                        hue = next
                        applyCustom()
                        true
                    }
                }
            }
        )
        KBColorSlider(
            label = stringResource(R.string.settings_saturation),
            valueText = "$saturation%",
            fraction = saturation / 100f,
            brush = Brush.horizontalGradient(
                listOf(
                    Color(argbFromHsv(hue.toFloat(), 0f, brightness / 100f)),
                    Color(argbFromHsv(hue.toFloat(), 1f, brightness / 100f))
                )
            ),
            onStep = { steps ->
                if (dynamicLocked) {
                    false
                } else {
                    val next = (saturation + steps * CUSTOM_ACCENT_PERCENT_STEP).coerceIn(0, 100)
                    if (next == saturation) false else {
                        saturation = next
                        applyCustom()
                        true
                    }
                }
            }
        )
        KBColorSlider(
            label = stringResource(R.string.settings_brightness),
            valueText = "$brightness%",
            fraction = brightness / 100f,
            brush = Brush.horizontalGradient(
                listOf(
                    Color(argbFromHsv(hue.toFloat(), saturation / 100f, 0f)),
                    Color(argbFromHsv(hue.toFloat(), saturation / 100f, 1f))
                )
            ),
            onStep = { steps ->
                if (dynamicLocked) {
                    false
                } else {
                    val next = (brightness + steps * CUSTOM_ACCENT_PERCENT_STEP).coerceIn(0, 100)
                    if (next == brightness) false else {
                        brightness = next
                        applyCustom()
                        true
                    }
                }
            }
        )
    }
}

/**
 * One bar of the custom-colour picker.
 *
 * Hand-rolled rather than tv-material3's Slider: that control is built for a
 * touch pointer, and a television needs left/right to mean "one step" on the
 * focused bar while up/down still means "next bar". A preview key event gives
 * this first refusal on the arrow keys, so a horizontal press steps the value
 * and is consumed here instead of moving focus off the bar.
 *
 * The track is the colour being chosen (see the caller's gradients), so the
 * viewer sees what each bar does without reading a number.
 */
@Composable
private fun KBColorSlider(
    label: String,
    valueText: String,
    fraction: Float,
    brush: Brush,
    onStep: (Int) -> Boolean
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val direction = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                // F7: at a bound Left/Right is not consumed, so focus exits
                // the bar to the rail instead of being trapped on a no-op.
                if ((direction < 0 && fraction <= 0f) || (direction > 0 && fraction >= 1f)) {
                    return@onPreviewKeyEvent false
                }
                // Remotes that DO emit repeats raise repeatCount while the
                // button is held, so a hold sweeps the bar instead of inching.
                // One tap is always exactly one step. A no-op step is not
                // consumed and never writes/syncs a colour.
                val applied = onStep(direction * (1 + event.nativeKeyEvent.repeatCount.coerceIn(0, 4)))
                applied
            }
            .focusable()
            .padding(vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = if (focused) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(modifier = Modifier.weight(1f))
            KBBadgePill(
                text = valueText,
                dotColor = if (focused) KBAccent else null,
                contentColor = if (focused) KBTextHi else KBTextLo
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        BoxWithConstraints(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
        ) {
            val thumb = 22.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(brush, KBShapePill)
                    .border(
                        width = if (focused) 3.dp else 1.dp,
                        color = if (focused) KBAccentText else KBTextLo,
                        shape = KBShapePill
                    )
            )
            Box(
                modifier = Modifier
                    .offset(x = (maxWidth - thumb) * fraction.coerceIn(0f, 1f))
                    .size(if (focused) thumb * 1.15f else thumb)
                    .shadow(4.dp, KBShapePill)
                    .background(KBTextHi, KBShapePill)
                    .border(2.dp, KBVoid, KBShapePill)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentColorGrid(
    selectedIndex: Int,
    customColor: Color?,
    onSelect: (Int) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        KBAccentPalette.forEachIndexed { index, entry ->
            SettingsPillCard(onClick = { onSelect(index) }) {
                AccentSwatch(
                    name = stringResource(entry.nameRes),
                    color = entry.color,
                    selected = selectedIndex == index
                )
            }
        }
        // The custom entry, last: its chip shows the colour currently set, or a
        // neutral one until the viewer types a value.
        SettingsPillCard(onClick = { onSelect(CUSTOM_ACCENT_INDEX) }) {
            AccentSwatch(
                name = stringResource(R.string.settings_accent_custom),
                color = customColor ?: KBTextLo,
                selected = selectedIndex == CUSTOM_ACCENT_INDEX
            )
        }
    }
}

/** One palette entry: a colour chip plus its name, marked when it is the pick. */
@Composable
private fun AccentSwatch(name: String, color: Color, selected: Boolean) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(KBShapePill)
            .background(if (selected) KBSelectedFill else Color.Transparent, KBShapePill)
            .onFocusChanged { focused = it.isFocused }
            .then(
                when {
                    selected -> Modifier.border(2.dp, KBAccentFocus, KBShapePill)
                    focused -> Modifier.border(
                        com.kennyb1201.kbstream.ui.theme.KBFocusBorder.width,
                        KBAccentFocus,
                        KBShapePill
                    )
                    else -> Modifier
                }
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(KBIconSize.md)
                .background(color, KBShapePill)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = name,
            color = KBTextHi,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

/** Whether [entry] is the row a search jump is highlighting right now. */
@Composable
private fun isFlashingSetting(entry: SettingSearchEntry?): Boolean {
    val flashing = LocalFlashingSetting.current
    return entry != null && flashing === entry
}

/**
 * The row's bring-into-view anchor, or nothing when it is not searchable.
 *
 * The requester lives on the index entry rather than the row so it survives
 * the pane being closed, which is exactly the case a search jump is in.
 */
internal fun Modifier.searchAnchor(entry: SettingSearchEntry?): Modifier =
    if (entry == null) this else this.bringIntoViewRequester(entry.anchor)

/**
 * The inner plate every Settings row shares (spec 2026-12-14, F2).
 *
 * One background, one shape, one padding and one type scale, so the focus bar a
 * viewer sees is the same height and inset down the whole page. It was extracted
 * because the Autoplay Add-ons row shipped as a bare Row of its own: no
 * background and no padding, which made its focused bar visibly shorter and
 * tighter than the Auto-select Stream toggle right above it (the field report),
 * and the numbers were the only thing that matched - the shape was not.
 *
 * [trailing] is whatever states the row's value: a Switch on a toggle, the value
 * text on a row that opens something. It sits at the trailing edge in both, so
 * the page has one column of state rather than two.
 *
 * [flashing] is the settings search's highlight (see [isFlashingSetting]);
 * [enabled] dims a gated row's label the way its trailing control is dimmed.
 */
@Composable
private fun SettingsRowContent(
    label: String,
    description: String,
    enabled: Boolean = true,
    flashing: Boolean = false,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (flashing) KBAccent.copy(alpha = 0.25f) else KBSurfaceRaised,
                KBShapeRow
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = if (enabled) KBTextHi else KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = description,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.alpha(if (enabled) 1f else 0.6f)
            )
        }
        trailing()
    }
}

/**
 * The refusal line under a TV key row (follow-up 4, 2026-12-15).
 *
 * Shown when a save was refused because the text is not a key: a pasted
 * diagnostics block (spaces, line breaks) or text far longer than any key. The
 * field has already gone back to the value on record; this says why the press
 * did nothing. Drawn in the danger tone so it reads as a refusal, not a hint.
 */
@Composable
private fun KeyRefusalLine(refusal: String?) {
    if (refusal != null) {
        Text(
            text = refusal,
            color = KBDangerHi,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .padding(top = 5.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

/**
 * One optional TheTVDB credential field (audit 2026-12-15).
 *
 * Drawn exactly like the API-key cards above it: the same raised plate, the
 * same masked field with a reveal chip and a PASTE chip, and the same
 * save-on-paste / on-done / on-blur rule. It is used twice - once for the
 * viewer's own key, once for the subscriber PIN that goes with it - because
 * both read sides were wired and pinned by TvdbOrderWiringContractTest while
 * nothing ever wrote either value: the setters had no caller and no row.
 *
 * [revealable] is false on a kids profile, where a key may be replaced but not
 * read back - the same rule every other key field here follows.
 */
@Composable
internal fun TvdbKeyFieldCard(
    title: String,
    description: String,
    placeholder: String,
    savedNote: String,
    input: String,
    saved: Boolean,
    revealable: Boolean,
    onInput: (String) -> Unit,
    onCommit: (String) -> Unit,
    /** A probe verdict line (Checking… / Working / Rejected), when there is one. */
    status: String? = null,
    /** True for Rejected: the line is drawn in the calm colour, not the accent. */
    statusWarning: Boolean = false,
    /**
     * The app key's own verdict (F0/F1 follow-up 2), drawn inside the card under
     * the field row, so the TV pane's focus scroll can never leave it behind.
     * Null on the PIN card.
     */
    appKeyLine: String? = null,
    /** True when the app key is Working: the line is drawn in the accent colour. */
    appKeyWorking: Boolean = false,
    /**
     * Why the last save was refused (follow-up 4, 2026-12-15): a pasted report
     * has spaces or line breaks, or text far longer than a key. The field has
     * already gone back to the value on record when this line appears.
     */
    refusal: String? = null
) {
    val focusRequester = remember { FocusRequester() }
    KBCard(
        onClick = { focusRequester.requestFocus() },
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties { canFocus = false }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(KBSurfaceRaised, KBShapeCard)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = title,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = description,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
            ) {
                KBSecretField(
                    value = input,
                    semanticsLabel = title,
                    openKeyboardOnFocus = false,
                    revealable = revealable,
                    onValueChange = onInput,
                    placeholder = placeholder,
                    modifier = Modifier.weight(1f).settingsTextEntryHold(),
                    focusRequester = focusRequester,
                    onDone = { onCommit(input) },
                    onFocusChanged = { focusedNow -> if (!focusedNow) onCommit(input) },
                    onClear = { onCommit("") }
                )
                Spacer(modifier = Modifier.width(8.dp))
                KBPasteChip(onPaste = { pasted -> onCommit(pasted) }, backToField = focusRequester)
            }
            val note = status ?: if (saved) savedNote else null
            if (note != null) {
                Text(
                    text = note,
                    color = if (statusWarning) KBTextLo else KBAccentText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (appKeyLine != null) {
                Text(
                    text = appKeyLine,
                    color = if (appKeyWorking) KBAccentText else KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (refusal != null) {
                Text(
                    text = refusal,
                    color = KBDangerHi,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
    }
}

/**
 * How many frames the D-pad's return to the Autoplay Add-ons row may retry.
 *
 * The dialog's own window has to be gone before a request on this page can
 * land, and that hand-over is the window manager's - the same one the dialog's
 * own landing effect waits on, and that effect waits 600 frames for it because a
 * slow box can take seconds. Sixteen frames here (a quarter of a second at
 * 60 Hz) contradicted that: on a TV that needed longer, the return failed and
 * focus stayed wherever the dialog's dismissal left it, with nothing in a paste
 * to say so (audit of the 2026-12-14 spec, item 4). Two hundred frames is ~3 s,
 * and a failure is logged rather than silent.
 */
private const val AUTOPLAY_FOCUS_RETURN_ATTEMPTS = 200

@Composable
private fun ToggleRow(
    label: String,
    description: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    enabled: Boolean = true,
    /** Forces the displayed state (e.g. showing OFF for a gated toggle) without touching the stored value. */
    checkedOverride: Boolean? = null,
    /**
     * An override for [SettingsSearchIndex], for a row whose displayed label
     * is not the one the index knows. An ordinary row needs nothing: it is
     * bound by its own [label], so every existing call site became searchable
     * without being touched.
     */
    searchLabel: String? = null,
    /** C3: stable row key; preferred over the displayed label when supplied. */
    searchKey: String? = null
) {
    val displayChecked = checkedOverride ?: checked
    val searchEntry = if (searchKey != null) {
        SettingsSearchIndex.entryFor(searchKey)
    } else if (searchLabel != null) {
        SettingsSearchIndex.entryForLabel(searchLabel)
    } else {
        SettingsSearchIndex.entryForLabel(label)
    }
    val flashing = isFlashingSetting(searchEntry)
    val kidsGate = LocalSettingsKidsGate.current
    KBCard(
        onClick = {
            if (enabled) {
                kidsGate?.gate(searchEntry?.key) { onToggle(!checked) } ?: onToggle(!checked)
            }
        },
        shape = KBShapeRow,
        modifier = Modifier
            .fillMaxWidth()
            .searchAnchor(searchEntry)
            .then(
                if (searchEntry != null) {
                    Modifier.focusRequester(searchEntry.focusRequester)
                } else {
                    Modifier
                }
            )
            .onFocusChanged { state ->
                if (state.isFocused) SettingsPlaceMemory.noteFocus(searchEntry?.key ?: searchKey)
            }
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(displayChecked)
                if (!enabled) disabled()
            }
    ) {
        SettingsRowContent(
            label = label,
            description = description,
            enabled = enabled,
            flashing = flashing
        ) {
            // A real switch, the same one the phone's settings draw, instead
            // of a text pill reading ON/OFF. The pill was the single most
            // amateurish thing on this screen: it said the state in words
            // where every other settings screen on the platform shows it with
            // a control.
            //
            // `onCheckedChange = null` on purpose: this row is ONE focus stop,
            // and the card above already handles OK. A switch with its own
            // callback is its own focusable, which would put a second stop at
            // the end of every row and make the D-pad visit the same setting
            // twice. Null keeps it a picture of the state - and a gated row
            // dims it with the rest of the row rather than disabling it into a
            // different grey.
            com.kennyb1201.kbstream.ui.components.KBSwitch(
                checked = displayChecked,
                enabled = enabled,
                modifier = Modifier.alpha(if (enabled) 1f else 0.35f)
            )
        }
    }
}

/**
 * What the panel says it can do, and what the last playback asked it for.
 *
 * Read-only, and it sits under the frame-rate toggle because the whole failure
 * mode of matching is silence - a TV that refuses the request and a panel that
 * had nothing better to offer both look like nothing happening - so the numbers
 * that tell the two apart belong on the screen rather than in a logcat nobody
 * on a couch can reach. The panel line is live until something has played, and
 * then it is the panel as the last request saw it, which is the state worth
 * comparing against the answer below it.
 *
 * The panel half is read live from the display, so it is there with the toggle
 * either way - it answers "does this TV offer 24 Hz" without anything having
 * played. The request half can only exist while matching is on: it is the
 * matcher recording what it asked for, and with the toggle off the app never
 * asks the panel for anything. Saying "nothing has played" in that case would
 * be false, so [enabled] is what picks the wording.
 */
@Composable
private fun FrameRateDiagnosticRow(enabled: Boolean) {
    val context = LocalContext.current
    val report by FrameRateDiagnostics.report.collectAsStateWithLifecycle()
    // Read per composition rather than remembered once (audit AFR C8): the
    // panel is whatever the display says NOW, and this row can stay on screen
    // across a sink or input change. `remember(context)` answered with the
    // panel from the moment Settings was first composed, so "does this TV offer
    // 24 Hz?" was answered about a different display.
    val livePanel = displayReport(context)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(KBSurfaceRaised, KBShapeSmall)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_frame_rate_diagnostics),
            color = KBAccentText,
            style = MaterialTheme.typography.labelSmall
        )
        FrameRateDiagnosticLine(
            label = stringResource(R.string.settings_panel),
            value = report.panel ?: livePanel ?: "this screen has no display to ask"
        )
        FrameRateDiagnosticLine(
            label = stringResource(R.string.settings_android_path),
            value = FrameRateMatch.describePath(Build.VERSION.SDK_INT)
        )
        FrameRateDiagnosticLine(
            label = stringResource(R.string.settings_last_request),
            value = report.request ?: if (enabled) {
                "nothing has played since KBStream started"
            } else {
                "matching is off, so the panel is never asked for a rate"
            }
        )
        report.outcome?.let { answer ->
            FrameRateDiagnosticLine(label = stringResource(R.string.settings_panels_answer), value = answer)
        }
        Text(
            text = stringResource(R.string.settings_a_tv_only_blanks_the_screen_to),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

/** One label/value pair of [FrameRateDiagnosticRow]. */
@Composable
private fun FrameRateDiagnosticLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    ) {
        Text(
            text = label,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(120.dp)
        )
        Text(
            text = value,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * F2: after a TorBox door closes, put focus back on the row that opened it.
 * Retries on the same slow-TV discipline as the dialog entry focus.
 */
private fun restoreTorBoxDoorFocus(scope: CoroutineScope, requester: FocusRequester) {
    scope.launch {
        var attempts = 0
        while (attempts < DOOR_FOCUS_RESTORE_MAX_ATTEMPTS) {
            withFrameNanos { }
            attempts++
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@launch
        }
    }
}

private const val DOOR_FOCUS_RESTORE_MAX_ATTEMPTS = 600

@Composable
private fun NavigationRow(
    label: String,
    description: String,
    onClick: () -> Unit,
    /**
     * An override for [SettingsSearchIndex], for a row whose displayed label
     * is not the one the index knows. An ordinary row needs nothing: it is
     * bound by its own [label], so every existing call site became searchable
     * without being touched.
     */
    searchLabel: String? = null,
    /** C3: stable row key; preferred over the displayed label when supplied. */
    searchKey: String? = null,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null
) {
    val searchEntry = if (searchKey != null) {
        SettingsSearchIndex.entryFor(searchKey)
    } else if (searchLabel != null) {
        SettingsSearchIndex.entryForLabel(searchLabel)
    } else {
        SettingsSearchIndex.entryForLabel(label)
    }
    val flashing = isFlashingSetting(searchEntry)
    val kidsGate = LocalSettingsKidsGate.current
    KBCard(
        onClick = {
            if (enabled) {
                kidsGate?.gate(searchEntry?.key) { onClick() } ?: onClick()
            }
        },
        shape = KBShapeRow,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
            )
            .searchAnchor(searchEntry)
            .then(
                if (searchEntry != null) {
                    Modifier.focusRequester(searchEntry.focusRequester)
                } else {
                    Modifier
                }
            )
            .onFocusChanged { state ->
                if (state.isFocused) SettingsPlaceMemory.noteFocus(searchEntry?.key ?: searchKey)
            }
            .semantics { if (!enabled) disabled() }
    ) {
        // Same rhythm as ToggleRow: one row primitive, one shape, one padding.
        // It used to sit at 16/14 on KBShapeChip, which made the two halves of
        // the same pane look like two different screens.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (flashing) KBAccent.copy(alpha = 0.25f) else KBSurfaceRaised,
                    KBShapeRow
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = if (enabled) KBTextHi else KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = description,
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = KBTextLo,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

/**
 * The way back from Hide.
 *
 * Hiding is a long-press on a poster, so the hidden title is gone from every
 * screen that could have offered that menu again - this pane is the only
 * door out of the state, and it lists the titles themselves rather than the
 * ids they were hidden under.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.HiddenTitlesSection() {
    val context = LocalContext.current
    val entries by HiddenTitles.entries.collectAsStateWithLifecycle()
    val capNotice by HiddenTitles.capNotice.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }

    // Another screen's Hide row may have run since this pane was last built
    // (and a profile switch changes which file is read at all).
    LaunchedEffect(Unit) {
        HiddenTitles.ensureLoaded(context)
    }

    if (entries.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_nothing_is_hidden_long_press_any_poster),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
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

    // Batch G5: search sits first, and Unhide all is pinned above the lazy
    // list (one D-pad move from the search entry, never the last item).
    KBTextField(
        value = query,
        openKeyboardOnFocus = false,
        onValueChange = { query = it },
        placeholder = stringResource(R.string.settings_hidden_search_placeholder),
        modifier = Modifier.fillMaxWidth().settingsTextEntryHold()
    )
    NavigationRow(
        label = stringResource(R.string.settings_show_everything_again),
        description = stringResource(
            R.string.settings_unhide_all_count,
            entries.size
        ),
        onClick = { HiddenTitles.unhideAll(context) }
    )
    capNotice?.let { notice ->
        val evicted = notice.entriesEvicted + notice.removedEvicted
        if (evicted > 0) {
            Text(
                text = stringResource(R.string.settings_hidden_cap_evicted, evicted),
                color = KBAccentText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
    Text(
        text = pluralStringResource(
            R.plurals.settings_hidden_count,
            filtered.size,
            filtered.size
        ),
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall
    )
    if (filtered.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_hidden_no_match),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
    }

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .then(
                rememberSettingsListGlide(
                    state = listState,
                    rows = LocalGlideRowRegistry.current
                )
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 8.dp)
    ) {
        items(
            items = filtered,
            key = { entry -> entry.at.toString() + "\u0001" + entry.keys.joinToString("\u0001") }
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KBSurfaceRaised, KBShapeRow)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!entry.posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = entry.posterUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 44.dp, height = 66.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodySmall,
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
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

/**
 * The three filter chips above the Rated Titles list, in the order they draw.
 *
 * Shared by both surfaces (the phone imports this enum), so the labels and what
 * each one keeps can never drift between the TV page and the phone page.
 *
 * [matches] asks the store's EFFECTIVE signal - the derived one when a numeric
 * rating exists - because that is the verdict the app acts on: a title rated 9
 * is a like everywhere, including here, whatever thumb was pressed before the
 * number was.
 */
internal enum class RatedFilter(val label: String) {
    ALL("All"),
    LIKED("Liked"),
    DISLIKED("Disliked");

    fun matches(entry: TasteSignals.Entry): Boolean = when (this) {
        ALL -> true
        LIKED -> TasteSignals.effectiveSignal(entry) == TasteSignals.LIKE
        DISLIKED -> TasteSignals.effectiveSignal(entry) == TasteSignals.DISLIKE
    }
}

/**
 * The pane's empty state, both surfaces.
 *
 * One sentence for every filter: an empty "Liked" means nothing is liked yet,
 * which is the same fact as an empty list, and it names the two places a signal
 * is made (a title's page, and a poster menu) rather than inventing a third.
 */
/**
 * A rated row's one meta line: type, verdict, and when it was signalled.
 *
 * ONE string, not three labels: it is what lets a numeric rating slot in later
 * without restructuring the row. A mid-range numeric rating (4-6) has an entry
 * but no verdict, so the line says the number instead of claiming a thumb the
 * viewer never pressed - and the row then draws no thumb glyph at all, exactly
 * as Detail draws none for a rating that is neither a like nor a dislike.
 */
@Composable
internal fun ratedMetaLine(entry: TasteSignals.Entry): String {
    val type = if (HiddenTitles.normalizedType(entry.mediaType) == "series") {
        stringResource(R.string.settings_series_2)
    } else {
        stringResource(R.string.settings_movie)
    }
    val verdict = when (TasteSignals.effectiveSignal(entry)) {
        TasteSignals.LIKE -> stringResource(R.string.rating_caption_liked)
        TasteSignals.DISLIKE -> stringResource(R.string.rating_caption_disliked)
        else -> entry.rating?.let { rating ->
            stringResource(R.string.poster_rated_score, rating.toInt())
        } ?: stringResource(R.string.rating_caption_rated)
    }
    return "$type · $verdict · ${syncRelativeTime(entry.updatedAt)}"
}

/**
 * The listed rows: the store's entries, newest first, kept by [filter].
 *
 * Sorted HERE rather than trusted from the store - one sort, in the one place
 * both surfaces read, so a store-side reorder cannot shuffle the manager
 * silently. Newest means the last signal WRITE, so flipping a thumb moves that
 * title to the top: the list answers "what did I just say", which is the order
 * a viewer re-checking their own presses wants.
 */
/**
 * Whether [this] key is one of the four directions a D-pad walk moves on.
 *
 * Only directions count as a step for the `settings-walk` frame session (see
 * the meter in [SettingsScreen]): SELECT and BACK move no focus, and counting
 * them would open a session for a press that changes nothing.
 */
private fun Key.isSettingsWalkKey(): Boolean =
    this == Key.DirectionUp ||
        this == Key.DirectionDown ||
        this == Key.DirectionLeft ||
        this == Key.DirectionRight

internal fun ratedList(
    entries: List<TasteSignals.Entry>,
    filter: RatedFilter
): List<TasteSignals.Entry> = entries
    .sortedByDescending { entry -> entry.updatedAt }
    .filter { entry -> filter.matches(entry) }

/**
 * The filled thumb a row repeats its verdict with, or null when it has no
 * verdict to repeat (a mid-range numeric rating).
 *
 * The FILLED pair only: a listed signal is always active, so the outline
 * variants have no state to draw here.
 */
internal fun ratedGlyphRes(entry: TasteSignals.Entry): Int? =
    when (TasteSignals.effectiveSignal(entry)) {
        TasteSignals.LIKE -> R.drawable.ic_detail_thumb_up_filled
        TasteSignals.DISLIKE -> R.drawable.ic_detail_thumb_down_filled
        else -> null
    }

/**
 * The rated titles: every signal this profile has, in one list.
 *
 * The thumbs write from Detail, from a poster menu and from the end-credits
 * panel, and until this pane there was nowhere in the app that could show what
 * they had added up to. Rows are built from the store's OWN fields - its title,
 * media type, poster and verdict - so a rated title lists even when its add-on
 * is gone or its poster host is down: nothing is resolved to draw a row, and no
 * network call is made. The store merges one title's spellings into one row, so
 * a title rated from a TMDB rail and again from an add-on rail lists ONCE.
 *
 * One press on a row removes that signal. No confirm and no undo, like the
 * hidden-titles row it is modelled on: the state is one thumb press away from
 * coming back, so a dialog would be friction with no protection. The clear-all
 * footer is the destructive one, and it takes two taps - no dialog, because the
 * description has to be readable BEFORE the press that does it (the Clear Eye
 * Badges rule); unlike unhide-all, something IS lost there.
 *
 * The filter is pane-local: it is not a preference and not synced, so leaving
 * the pane disposes it and coming back starts at All. Device-local v1, like
 * every other signal surface - this is the active profile's store on this
 * device, and the sync spec is what will carry it further.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.RatedTitlesSection() {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val feedback = rememberKBFeedback()
    val entries by TasteSignals.entries.collectAsStateWithLifecycle()

    // The store publishes the active profile's set and re-reads it when the
    // profile changes (its own ensureLoaded compares the prefs name), so a
    // switch with this pane open cannot leave the previous profile's list up.
    LaunchedEffect(Unit) {
        TasteSignals.ensureLoaded(context)
    }

    var filter by remember { mutableStateOf(RatedFilter.ALL) }
    var armed by remember { mutableStateOf(false) }
    var clearStatus by remember { mutableStateOf<String?>(null) }

    val shown = remember(entries, filter) { ratedList(entries, filter) }

    Text(
        text = pluralStringResource(
            R.plurals.settings_rated_count,
            shown.size,
            shown.size
        ),
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall
    )

    // The chips stay up when the filter answers nothing, so an empty "Liked"
    // reads as "nothing liked yet" rather than as a broken list.
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
    ) {
        RatedFilter.entries.forEach { option ->
            LibraryFilterChip(
                label = option.label,
                selected = filter == option,
                onClick = {
                    // The arm never survives a context change: clearing "All"
                    // after arming on "Liked" would clear far more than the
                    // press the viewer aimed at.
                    filter = option
                    armed = false
                }
            )
        }
    }

    if (shown.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_ratings_empty),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        return
    }

    // Lazy, and weight(1f): a heavy rater's list is hundreds of rows, and the
    // count and chips above it stay put while it scrolls under them (this pane
    // opts out of the host's scroll for the same reason Hidden Titles does).
    // Same glide as Hidden Titles, on the rated list (see
    // rememberSettingsListGlide).
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .then(
                rememberSettingsListGlide(
                    state = listState,
                    rows = LocalGlideRowRegistry.current
                )
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp)
    ) {
        items(
            items = shown,
            // One title is one entry (the store merges spellings on overlap), so
            // this is already unique; the timestamp is the tie-break if a
            // hand-edited blob ever repeats a key set, because a duplicate key
            // is a hard crash in a lazy list.
            key = { entry ->
                entry.updatedAt.toString() + "\u0001" + entry.keys.joinToString("\u0001")
            }
        ) { entry ->
            KBCard(
                onClick = {
                    // The row's OWN key set, so the press removes the row it was
                    // pressed on and never a same-named title beside it.
                    val removed = TasteSignals.clearSignal(context, entry.keys)
                    feedback.show(
                        text = if (removed) {
                            kbResources.getString(
                                R.string.settings_rating_removed,
                                entry.title.ifBlank {
                                    kbResources.getString(R.string.settings_untitled)
                                }
                            )
                        } else {
                            kbResources.getString(R.string.settings_couldnt_save_your_rating)
                        },
                        isError = !removed
                    )
                },
                shape = KBShapeRow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KBSurfaceRaised, KBShapeRow)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // The thumb is decorative - the title carries the row's
                    // identity - and a row with no poster URL paints nothing at
                    // all rather than an empty box.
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
                            style = MaterialTheme.typography.bodySmall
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
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }
        }

        // Rides the list rather than sitting under it, so the one door out of
        // "rated" can never be pushed off the bottom of a list that only grows.
        item(key = "clear-all") {
            KBCard(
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
                },
                shape = KBShapeRow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KBSurfaceRaised, KBShapeRow)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = if (armed) {
                            stringResource(R.string.settings_tap_again_to_clear_all_ratings)
                        } else {
                            stringResource(R.string.settings_clear_all_ratings)
                        },
                        color = if (armed) KBAccentText else KBAccentText.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        text = if (armed) {
                            stringResource(R.string.settings_ratings_clear_description)
                        } else {
                            clearStatus?.let { outcome ->
                                stringResource(R.string.settings_last_run, outcome)
                            } ?: stringResource(R.string.settings_ratings_clear_description)
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
