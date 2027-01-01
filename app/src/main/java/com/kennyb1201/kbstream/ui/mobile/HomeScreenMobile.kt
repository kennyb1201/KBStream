package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import android.util.Log
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.reporting.ComposeChurn
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.kb.BrowseHomeRail
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcut
import com.kennyb1201.kbstream.data.kb.chipKey
import com.kennyb1201.kbstream.data.tmdb.BlendPick
import com.kennyb1201.kbstream.data.tmdb.BrowseShortcutArt
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.kb.KBCollectionProfile
import com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
import com.kennyb1201.kbstream.data.kb.KBFolder
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LibraryIds
import com.kennyb1201.kbstream.data.library.libraryRailTypeSuffix
// The pin's stable key, so two pinned rails of the same list cannot share one
// LazyColumn slot (the same extension the TV's rail keys itself by).
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.reporting.CwFilterTrace
import com.kennyb1201.kbstream.data.reporting.SpotlightDiagTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.BillboardTrailerMode
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.youtube.HeroTrailerResumeVerdict
import com.kennyb1201.kbstream.data.youtube.InnerTubeExtractor
import com.kennyb1201.kbstream.data.youtube.PlayableSource
import com.kennyb1201.kbstream.data.youtube.PoTokenTrace
import com.kennyb1201.kbstream.data.youtube.TokenlessHoldException
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerLauncher
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerPool
import com.kennyb1201.kbstream.data.youtube.deathKind
import com.kennyb1201.kbstream.data.youtube.googlevideoBytes
import com.kennyb1201.kbstream.data.youtube.googlevideoItag
import com.kennyb1201.kbstream.data.youtube.heroTrailerIdentityRefusal
import com.kennyb1201.kbstream.data.youtube.heroTrailerResolveFailurePoisons
import com.kennyb1201.kbstream.data.youtube.heroTrailerRetryPlan
import com.kennyb1201.kbstream.data.youtube.signedUrl
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import com.kennyb1201.kbstream.ui.home.HeroLogoHeight
import com.kennyb1201.kbstream.ui.home.UpcomingRailStatus
import com.kennyb1201.kbstream.ui.home.dismissalMirrorScopeSummary
import com.kennyb1201.kbstream.ui.home.HeroLogoWidth
import com.kennyb1201.kbstream.ui.home.LibraryHomeRailUi
import com.kennyb1201.kbstream.ui.home.failedAddonsMessage
import com.kennyb1201.kbstream.ui.home.rememberBingeCatReconnectNotice
import com.kennyb1201.kbstream.ui.home.rememberTraktReconnectNotice
import com.kennyb1201.kbstream.ui.home.rememberBingeCatRingLocked
import com.kennyb1201.kbstream.ui.home.heldWarningNames
import com.kennyb1201.kbstream.ui.home.libraryRailHeldNoteLocalized
import com.kennyb1201.kbstream.ui.home.libraryRailUnreadableLineLocalized
import com.kennyb1201.kbstream.ui.home.rememberLibraryHomeRailsState
import com.kennyb1201.kbstream.ui.components.BrandMarkImage
import com.kennyb1201.kbstream.ui.components.CarriedArt
import com.kennyb1201.kbstream.ui.components.InfiniteScrollEffect
import com.kennyb1201.kbstream.ui.components.armHeroSource
import com.kennyb1201.kbstream.ui.components.heroSourceOnPress
import com.kennyb1201.kbstream.ui.components.KB_PRESS_SPRING
import com.kennyb1201.kbstream.ui.components.KBProgressBar
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.posterBorderModifier
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.landscapeCardArt
import com.kennyb1201.kbstream.ui.components.imageOverridePosterUrl
import com.kennyb1201.kbstream.ui.components.landscapeArtKey
import com.kennyb1201.kbstream.ui.components.landscapeRank
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscapeArt
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.rememberTitlePosterArt
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.LandscapeCard
import com.kennyb1201.kbstream.ui.components.touch.MobileSectionHeader
import com.kennyb1201.kbstream.ui.components.touch.PhonePullRefresh
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileSpacing
import com.kennyb1201.kbstream.ui.components.touch.PosterCard
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.profiles.HistoryParentPinDialog
import com.kennyb1201.kbstream.ui.components.KBSkeletonRail
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchLandscape
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.detail.StreamsTarget
import com.kennyb1201.kbstream.ui.home.BILLBOARD_CONTENT_REVEAL_MS
import com.kennyb1201.kbstream.ui.home.BILLBOARD_CONTENT_RISE_DP
import com.kennyb1201.kbstream.ui.home.BILLBOARD_KEN_BURNS_MANUAL_MS
import com.kennyb1201.kbstream.ui.home.BILLBOARD_MAX_PAGES
import com.kennyb1201.kbstream.ui.home.BILLBOARD_SEGMENT_TRACK_DP
import com.kennyb1201.kbstream.ui.home.BillboardPage
import com.kennyb1201.kbstream.ui.home.billboardHeroArt
import com.kennyb1201.kbstream.ui.home.billboardPageArt
import com.kennyb1201.kbstream.ui.home.BillboardSweep
import com.kennyb1201.kbstream.ui.home.HeroInlineTrailerPlayer
import com.kennyb1201.kbstream.ui.home.HeroTrailerPlayback
import com.kennyb1201.kbstream.ui.home.HomeViewModel
import com.kennyb1201.kbstream.ui.home.Rail
import com.kennyb1201.kbstream.ui.home.billboardChosenFeed
import com.kennyb1201.kbstream.ui.home.billboardSegmentFill
import com.kennyb1201.kbstream.ui.home.billboardSweep
import com.kennyb1201.kbstream.ui.home.catalogRailKey
import com.kennyb1201.kbstream.ui.home.HomeContinueWatchingRequest
import com.kennyb1201.kbstream.ui.home.UpNextBadge
import com.kennyb1201.kbstream.ui.home.UpNextItem
import com.kennyb1201.kbstream.ui.home.UpcomingEpisode
import com.kennyb1201.kbstream.ui.home.AirDateLabelKind
import com.kennyb1201.kbstream.ui.home.airDateLabelText
import com.kennyb1201.kbstream.ui.home.UpNextWatchedTarget
import com.kennyb1201.kbstream.ui.home.upNextWatchedTarget
import com.kennyb1201.kbstream.ui.home.formatTimeLeft
import com.kennyb1201.kbstream.ui.home.heroMetaLineParts
import com.kennyb1201.kbstream.ui.home.heroMetaLineTwoLines
import com.kennyb1201.kbstream.ui.home.localizedHomeStatus
import com.kennyb1201.kbstream.ui.home.sanitizedYear
import com.kennyb1201.kbstream.ui.home.upNextChipLabel
import com.kennyb1201.kbstream.ui.home.upNextMediaType
import com.kennyb1201.kbstream.ui.home.upNextContinueWatchingDecision
import com.kennyb1201.kbstream.ui.home.hiddenIdentity
import com.kennyb1201.kbstream.ui.home.upNextEpisodeLabel as tvUpNextEpisodeLabel
import com.kennyb1201.kbstream.ui.home.upNextIsResumeCard
import com.kennyb1201.kbstream.ui.home.upNextPlayerDisplayName
import com.kennyb1201.kbstream.ui.kb.HomeEntry
import com.kennyb1201.kbstream.ui.kb.KBHomeSlots
import com.kennyb1201.kbstream.ui.kb.KBHomeViewModel
import com.kennyb1201.kbstream.ui.kb.collectionRailKey
import com.kennyb1201.kbstream.ui.kb.collectionRailTiles
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBOnAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBPlum
import com.kennyb1201.kbstream.ui.theme.KBRust
import com.kennyb1201.kbstream.ui.theme.KBSteel
import com.kennyb1201.kbstream.ui.theme.KBSuccess
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import com.kennyb1201.kbstream.ui.theme.InterFamily
import kotlin.random.Random
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Home, for a finger.
 *
 * The TV screen is one focusable rail column with a hero that follows the
 * D-pad; a phone cannot use any of that. This variant keeps the *data* exactly
 * where it is - the same [HomeViewModel] flows, the same hidden-title filter,
 * the same watched keys, the same synced rail-label prefs - and rebuilds only
 * the presentation: a vertical scroll of full-width sections, a hero that is
 * always the first thing on the screen, and horizontal carousels for Continue
 * Watching, Upcoming and each catalog rail.
 *
 * It is a separate file by the port's hard rule: no TV composable is edited in
 * place. `HomeScreen` gets one branch at its entry that hands the same callbacks
 * here when [com.kennyb1201.kbstream.FormFactor.isTv] is false.
 *
 * The home is ARRANGED, not just listed: the entries come from the same
 * `KBHomeSlots.buildMergedEntries` the TV screen uses, so imported KB
 * collections, the Browse-chip rows and the catalog rails appear in the order
 * the home manager stores (and a hidden or unpinned row behaves the same on
 * both screens). Collections render as folder tiles sized by each folder's own
 * `tileShape`; Browse rows render as artwork cards (the category's backdrop and
 * clearlogo, as the TV row draws them) and a chip can be removed with a long
 * press; landscape mode (the synced pref) draws backdrop+clearlogo cards with
 * their rank. Every rail's tile follows Settings' Poster Size.
 *
 * A Continue Watching long press raises the TV card's menu (details, watched,
 * remove from the row, hide) and a tap re-verifies the stored resume root before
 * opening, bounded at five seconds like the TV path. Spoiler-free mode hides
 * episode identities on the cards and in that menu.
 *
 * The TV's top bar has no long-press variants to carry over: it is the content
 * of the Up-gesture overlay, not a menu. Tracked, with the rest of the port, in
 * `docs/mobile_port.md`.
 */
@Composable
fun HomeScreenMobile(
    onItemClick: (MetaPreview) -> Unit,
    /**
     * The billboard's Play press (spec 2026-11-17, F1): the Details route plus
     * the flag that makes Detail press its own Play on arrival. Separate from
     * [onItemClick] so Details never autoplays.
     */
    onBillboardPlay: (MetaPreview) -> Unit = onItemClick,
    onOpenDetailTarget: (MetaPreview, StreamsTarget, String?) -> Unit,
    // The Continue Watching menu's "Play Manually": the shell's own streams
    // route (the one the TV card uses), so a phone pick reaches the picker with
    // the same manual-selection marker and never auto-selects a source.
    onOpenStreams: (MetaPreview, StreamsTarget, String?) -> Unit,
    onOpenCatalogGrid: (Rail) -> Unit,
    onOpenPinnedListGrid: (LibraryHomeRailUi) -> Unit,
    onOpenKBFolder: (String) -> Unit = {},
    onOpenBrowseShortcut: (BrowseHomeShortcut) -> Unit = {},
    // Opens the rail manager (Add-ons' dialog, through the one-shot request).
    // Only the all-hidden card uses it: it is the one state where the manager
    // is the only way forward.
    onManageRails: () -> Unit = {},
    // The Upcoming header's press: Library, on the Calendar pane - the same
    // callback the TV rail's header gets (see the shell's wiring). Nullable so
    // a host that cannot navigate leaves the heading a plain caption.
    onOpenCalendar: (() -> Unit)? = null,
    viewModel: HomeViewModel
) {
    MobileTheme {
        val context = LocalContext.current
        val kbResources = androidx.compose.ui.platform.LocalResources.current
        val scope = rememberCoroutineScope()
        val feedback = com.kennyb1201.kbstream.ui.components.rememberKBFeedback()

        // The screen's one vertical scroll, hoisted only so the bottom bar's
        // Home item can send it back to the top on a re-tap (see
        // [MobileHomeTopRequest]). Deliberately remembered here rather than at
        // the shell: Home still opens at the top after a trip to Search, which
        // is what this screen did before the bar existed.
        val listState = rememberIdleLazyListState()
        // Scrolling dig five: what this screen's frames actually cost, per
        // gesture, in COPY DIAGNOSTICS (see UiFrameTrace).
        TrackScrollFrames(label = "home", state = listState)
        val homeTopRequested by MobileHomeTopRequest.requests
            .collectAsStateWithLifecycle()
        LaunchedEffect(homeTopRequested) {
            // Consumed, so the request that a re-tap raises scrolls this screen
            // once and cannot follow the viewer into a later visit.
            if (MobileHomeTopRequest.consume()) listState.animateScrollToItem(0)
        }

        // The artwork the viewer chose for a title, resolved once for the whole
        // screen and applied per card - the same call the TV rail makes.
        val overridePaths = rememberImageOverridePaths()

        val activeProfileId by ProfileManager.activeProfile
            .collectAsStateWithLifecycle()
        val syncRevision by PrefsPayloadApplier.revision
            .collectAsStateWithLifecycle()
        // F3.4 (spec 2026-12-17): a local edit in the Home manager must apply
        // on return even when this composition survives; resume re-keys the
        // billboard pref reads below.
        var homeResumeRevision by remember { mutableStateOf(0) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            homeResumeRevision += 1
        }
        // The rail subtitle switches are SYNCED prefs: keyed on the profile and
        // the revision, exactly as the TV screen reads them, so a rename or
        // toggle made on another device lands here.
        val showRailType = remember(activeProfileId?.id, syncRevision) {
            AppPreferences.getHomeRailShowCatalogType(context)
        }
        val showRailAddon = remember(activeProfileId?.id, syncRevision) {
            AppPreferences.getHomeRailShowAddonName(context)
        }
        // The rail card shape: the Home-rails switch OR the global "Landscape
        // Posters Everywhere" one, which is what [homeLandscapeActive] means.
        // Reading only the Home switch here is why turning the global setting
        // on reshaped the TV's Home and left the phone's on posters - the
        // ViewModel had already resolved every rail's backdrop + clearlogo, and
        // the cards ignored them.
        val landscapeCards = remember(activeProfileId?.id, syncRevision) {
            AppPreferences.homeLandscapeActive(context)
        }
        // The viewer's Poster Size, which the phone's own rails pinned (120dp
        // portrait, 224dp landscape) until now - so the Settings switch moved
        // the television's tiles and left every phone row alone.
        val railPosterSize = rememberTouchPosterSize()
        val railLandscapeWidth = landscapeTileWidth(railPosterSize.width)
        val railLandscapeHeight = landscapeTileHeight(railPosterSize.width)
        val railsBuiltForProfile by viewModel.railsProfileId.collectAsStateWithLifecycle()
        val railsRaw by viewModel.rails.collectAsStateWithLifecycle()
        // Landscape artwork is filed beside the rails (perf spec 2026-11-22, item
        // 3b), so art landing no longer replaces the rail list. Handed down
        // unread; each card's own derived read below decides what it sees.
        val railArtState = viewModel.railArt.collectAsStateWithLifecycle()
        val hiddenTitleKeys = rememberHiddenTitleKeys()
        // Keep the raw rows of the profile in front only: the empty-state cards
        // read this, exactly as the television's rail column does.
        val railsRawForProfile = remember(railsRaw, railsBuiltForProfile, activeProfileId?.id) {
            if (railsBuiltForProfile == activeProfileId?.id) railsRaw else emptyList()
        }
        // A rail built for the profile we are leaving must not paint for a
        // frame; hidden titles drop as Home reads its own data, so a Hide from
        // a card takes the title off every row at once (the same rule as TV).
        val rails = remember(
            railsRawForProfile,
            hiddenTitleKeys
        ) {
            val built = railsRawForProfile
            built.mapNotNull { rail ->
                val visible = rail.items.filterNot { meta ->
                    HiddenTitles.hides(
                        hiddenTitleKeys,
                        meta.type,
                        meta.name,
                        meta.yearOrNull,
                        meta.id
                    )
                }
                rail.takeIf { visible.isNotEmpty() }?.copy(items = visible)
            }
        }

        val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
        val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
        val railPageTails by viewModel.railPageTails.collectAsStateWithLifecycle()

        // The add-ons whose catalogs did not answer in the last build (see
        // HomeViewModel.failedAddons and the notice below).
        val failedAddons by viewModel.failedAddons.collectAsStateWithLifecycle()
        // Pinned BingeCat rails wait on a reconnect instead of being unpinned
        // (see rememberBingeCatReconnectNotice).
        val bingecatNeedsReconnect = rememberBingeCatReconnectNotice()
        val bingecatRingLocked = rememberBingeCatRingLocked()
        val traktReconnectNotice = rememberTraktReconnectNotice()

        // Settings' hide-watched switch, applied to the catalog rails exactly as
        // the television applies it (see HomeScreen): finished titles leave the
        // rails, Continue Watching / Up Next / Upcoming keep them.
        val hideWatchedOnRails = remember(activeProfileId?.id, syncRevision) {
            AppPreferences.getHomeRailHideWatched(context)
        }
        val railsShown = remember(rails, watchedKeys, hideWatchedOnRails) {
            if (!hideWatchedOnRails) {
                rails
            } else {
                rails.mapNotNull { rail ->
                    val visible = rail.items.filterNot { meta ->
                        viewModel.watchedKey(meta.id, meta.type) in watchedKeys
                    }
                    rail.takeIf { visible.isNotEmpty() }?.copy(items = visible)
                }
            }
        }

        val upNextRaw by viewModel.upNext.collectAsStateWithLifecycle()
        val historyParentPinRequest by viewModel.historyParentPinRequest.collectAsStateWithLifecycle()
        historyParentPinRequest?.let { request ->
            HistoryParentPinDialog(
                request = request,
                onDismiss = { viewModel.clearHistoryParentPinRequest() },
                onVerify = { pin -> viewModel.verifyHistoryParentPin(pin) }
            )
        }
        // The show name of every Continue Watching parent this profile's history
        // holds, for a card that arrived without one (see upNextHiddenIdentity).
        val cwShowNames by
            viewModel.continueWatchingShowNames.collectAsStateWithLifecycle()
        // Continue Watching comes from history and Simkl rather than from the
        // rails, so it is filtered here as well (see HomeScreen) - the same
        // decision, from the same card identity, because this is the screen the
        // hidden-title report came from: the rails dropped the show and this
        // row kept it.
        // The same pass withholds a tracker card whose own episode has not aired
        // yet - see upNextUnairedForCW; TV and phone share the decision, and the
        // date is part of the pass's identity so a card withheld on its release
        // day returns by itself.
        var cwFilterDate by remember {
            mutableStateOf(LocalDate.now(ZoneId.systemDefault()))
        }
        LaunchedEffect(Unit) {
            while (true) {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                if (cwFilterDate != today) cwFilterDate = today
                val nextMidnight = today.plusDays(1)
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
                delay((nextMidnight - System.currentTimeMillis()).coerceAtLeast(1_000L))
            }
        }
        val cwFilterPass = remember(upNextRaw, hiddenTitleKeys, cwShowNames, cwFilterDate) {
            upNextRaw.map { item ->
                item to upNextContinueWatchingDecision(
                    item,
                    hiddenTitleKeys,
                    cwShowNames,
                    cwFilterDate
                )
            }
        }
        val upNext = remember(cwFilterPass) {
            cwFilterPass
                .filterNot { (_, decision) -> decision.hidden || decision.dropped }
                .map { (item, _) -> item }
        }
        // For COPY DIAGNOSTICS, after composition (spec F2, see CwFilterTrace).
        val cwFilterLines = remember(cwFilterPass) {
            cwFilterPass.map { (_, decision) -> decision.line }
        }
        LaunchedEffect(cwFilterLines) { CwFilterTrace.recordAll(cwFilterLines) }
        val upcomingRaw by viewModel.upcomingSchedule.collectAsStateWithLifecycle()
        val upcomingStatus by viewModel.upcomingStatus.collectAsStateWithLifecycle()
        // The Upcoming rail's schedule is its own flow - the filter on upNext
        // does not reach it - so a hidden show's next episode used to surface
        // here while the same show was gone from every other row. Same ids as
        // the TV screen's filter: the show's and the episode's.
        val upcoming = remember(upcomingRaw, hiddenTitleKeys) {
            upcomingRaw.filterNot { episode ->
                HiddenTitles.hides(
                    hiddenTitleKeys,
                    episode.parentType,
                    episode.title,
                    null,
                    episode.parentId,
                    episode.id
                )
            }
        }

        // KB collections (imported profiles), the Browse chips mirrored to
        // Home, and the rail arrangement that interleaves them with the
        // catalogs - the same slot builder the TV screen uses, so a rail lands
        // where the home manager says on both screens.
        val kbViewModel: KBHomeViewModel = hiltViewModel()
        val kbState by kbViewModel.state.collectAsStateWithLifecycle()
        // The row the screen actually draws - everything below asks this, not
        // the raw schedule. Upcoming is a SCHEDULE, not a discovery rail, so it
        // is deliberately exempt from "Hide Unreleased Titles": the same
        // toggle used to remove the row on the phone while the television kept
        // it, so one setting produced two different Homes (the TV behaviour is
        // the intended one).
        val upcomingVisible = upcoming.isNotEmpty() || upcomingStatus != UpcomingRailStatus.IDLE
        // The personalized row's picks (see HomeViewModel's Top Picks build).
        // Empty means no header and no rail on the phone either.
        val topPicks by viewModel.topPicks.collectAsStateWithLifecycle()
        // ...and the artwork its landscape cards draw: the row is not a Rail,
        // so this is the only place its backdrop + clearlogo come from (see
        // [HomeViewModel.topPicksArt]).
        val topPicksArt by viewModel.topPicksArt.collectAsStateWithLifecycle()
        val builtinWithContent =
            remember(upNext.isNotEmpty(), upcomingVisible, upcomingStatus, topPicks.isNotEmpty()) {
                buildSet {
                    if (upNext.isNotEmpty()) add(KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING)
                    if (upcomingVisible) add(KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE)
                    if (topPicks.isNotEmpty()) {
                        add(KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU)
                    }
                }
            }
        // The viewer's own Library lists, fetched by the same loader the
        // television uses - one rule for which lists make a rail (no empty
        // heading, the kids ceiling, an id a card can be opened by), so the two
        // screens cannot disagree about what is pinned. It is read on each
        // composition rather than harnessed to the Library screen's own
        // revision tick: the pins are a prefs row, and a rail must appear (or
        // go) on the next frame after a pin, with no restart.
        //
        // Read BEFORE the merge: a pin is an entry in the ONE Home order now
        // (see KBHomeSlots), so the merge needs its key to place it, and the
        // column below needs its rows to draw it.
        // The state, not only the rails: a pinned list that could not be READ
        // draws nothing, and used to do it silently (spec audit 2026-11-18,
        // Library L1).
        // The arrangement is what decides hidden and placed (spec 2026-12-10,
        // F4): a hidden pin is not loaded at all, and a pin the viewer placed
        // keeps its slot while it loads or holds.
        val libraryHiddenKeys = kbState.arrangement.hiddenSet
        val libraryArrangedKeys = remember(kbState.arrangement) {
            kbState.arrangement.pinned.toSet() + kbState.arrangement.order.toSet()
        }
        val pinnedLibraryRailsState by rememberLibraryHomeRailsState(
            hidden = libraryHiddenKeys,
            arranged = libraryArrangedKeys
        )
        val pinnedLibraryRails = pinnedLibraryRailsState.rails
        val pinnedLibraryPins = pinnedLibraryRailsState.pins
        // The marker pass must see these rows as well as the catalog rails: a
        // title that exists only on a pinned list was never preloaded, which is
        // why pinned Trakt / MDBList cards wore no eye or checkmark here while
        // every catalog card did. Same report as the television's - one shared
        // HomeViewModel, and its setter ignores a re-delivery of the same rows,
        // so both screens reporting costs one refresh at most.
        LaunchedEffect(pinnedLibraryRails) {
            viewModel.setLibraryRailItems(
                pinnedLibraryRails.flatMap { rail -> rail.items }
            )
        }
        val homeEntries =
            remember(railsShown, kbState, builtinWithContent, pinnedLibraryRails, pinnedLibraryPins) {
                KBHomeSlots.buildMergedEntries(
                    context,
                    railsShown,
                    kbState,
                    builtinWithContent,
                    // EVERY pin, not only the loaded rails: the merge decides
                    // placement and hide from the arrangement, so a pin that is
                    // still loading or drawing held rows keeps its slot.
                    libraryPins = pinnedLibraryPins
                )
            }

        // The two rows this screen draws itself, titled the way the television
        // titles them (see `HomeScreen.builtinRailTitle`): the name the home
        // manager stored for the rail beats the default, and a cleared name
        // falls back to it. Reading the renames from the collected
        // arrangement is what makes a rename arriving by sync re-title the row
        // instead of waiting for Home to be rebuilt - and it is the whole
        // reason these two literals could not stay literals: the manager
        // renames them like any other rail, and the phone kept drawing
        // "Continue Watching" / "Upcoming" regardless.
        val continueWatchingTitle = mobileBuiltinRailTitle(
            renames = kbState.arrangement.renames,
            key = KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING,
            fallback = kbResources.getString(R.string.home_rail_continue_watching),
            context = context
        )
        val upcomingTitle = mobileBuiltinRailTitle(
            renames = kbState.arrangement.renames,
            key = KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE,
            fallback = kbResources.getString(R.string.home_rail_upcoming),
            context = context
        )
        val topPicksTitle = mobileBuiltinRailTitle(
            renames = kbState.arrangement.renames,
            key = KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU,
            fallback = kbResources.getString(R.string.home_rail_top_picks_for_you),
            context = context
        )

        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val error by viewModel.error.collectAsStateWithLifecycle()

        // ── The billboard (what the hero slot now is) ─────────────────────
        //
        // The phone hero used to be an inert slot: `heroMeta` is fed by the TV
        // screen's focus-following resolver, and a phone has no focus, so
        // nothing ever drove one. A billboard is the driver instead - a pager
        // of up to twenty titles drawn with the SAME hero presentation, fed from
        // the rails below or (by default) from TMDB's trending of the day.
        //
        // Its four prefs are DEVICE-LOCAL, so they are deliberately NOT keyed
        // on the sync revision: that revision means "another device changed
        // something", and a billboard is a statement about this phone's Home
        // only (see PrefsPayloadBuilder's exclusion list, which pins it). They
        // still land without a relaunch because the place that edits them - the
        // Home manager - is a different destination: coming back to Home
        // re-enters this composable and these reads run again.
        val billboardEnabled = remember(activeProfileId?.id, syncRevision, homeResumeRevision) {
            AppPreferences.getHomeBillboardEnabled(context)
        }
        val billboardFeeds = remember(activeProfileId?.id, syncRevision, homeResumeRevision) {
            AppPreferences.getHomeBillboardFeeds(context)
        }
        val billboardCycleMs = remember(activeProfileId?.id, syncRevision, homeResumeRevision) {
            AppPreferences.getHomeBillboardCycleMs(context)
        }
        val billboardTrailerMode = remember(activeProfileId?.id, syncRevision, homeResumeRevision) {
            AppPreferences.getHomeBillboardTrailerMode(context)
        }
        // The billboard's own delay and mute (spec 2026-12-17): edited in the
        // Home manager beside the mode, never borrowed from the TV hero or the
        // phone Detail page. Phone billboard values do not sync (TV-scoped
        // keys), so these follow the profile only, like the other billboard prefs.
        val billboardTrailerDelayMs =
            remember(activeProfileId?.id, syncRevision, homeResumeRevision) {
                AppPreferences.getHomeBillboardTrailerDelayMs(context)
            }
        val billboardTrailerMuted =
            remember(activeProfileId?.id, syncRevision, homeResumeRevision) {
                AppPreferences.getHomeBillboardTrailerMuted(context)
            }

        // Every rail the billboard may be fed from, keyed the way the Home
        // manager keys a rail - so a chip's key and this lookup cannot
        // disagree, and a chosen rail brings the SAME items, in the same
        // order, that its row on Home shows (already filtered for hidden
        // titles and hide-watched above).
        val billboardFeedSources = remember(railsShown, upNext, upcoming, topPicks) {
            buildMap<String, List<MetaPreview>> {
                // Top Picks is a row of BLEND PICKS, not rail items, so it is
                // converted through the same preview mapper its cards navigate
                // with - the ids stay the `tmdb:<id>` spelling the rest of the
                // app resolves, rather than a second id space for the hero.
                put(
                    KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU,
                    topPicks.map { pick -> mobileBlendPickPreview(pick) }
                )
                put(
                    KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING,
                    upNext.map { item -> item.billboardPreview() }
                )
                put(
                    KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE,
                    upcoming.map { item -> item.detail() }
                )
                railsShown.forEach { rail ->
                    rail.billboardFeedKey()?.let { key -> put(key, rail.items) }
                }
            }
        }

        val billboardTrendingDay by
            viewModel.billboardTrendingDay.collectAsStateWithLifecycle()
        // Keyed on the profile as well as the switch: the default feed is
        // ceiling-filtered for the profile that loads it, and a profile switch
        // empties it (see HomeViewModel's switch block) - so the profile that is
        // now on screen has to ask again, or a kids profile inherits the
        // previous profile's adult trending titles as its hero.
        LaunchedEffect(billboardEnabled, activeProfileId) {
            // Only when the slot is armed: a viewer who turned the billboard
            // off should not pay two TMDB calls for it on every launch.
            if (billboardEnabled) viewModel.loadBillboardTrendingDay()
        }

        val billboardFeed = remember(
            billboardFeedSources,
            billboardFeeds,
            billboardTrendingDay,
            hiddenTitleKeys
        ) {
            val eligible: (MetaPreview) -> Boolean = { item ->
                !HiddenTitles.hides(
                    hiddenTitleKeys,
                    item.type,
                    item.name,
                    item.yearOrNull,
                    item.id
                )
            }
            // Batch E1: filter BEFORE the cap/draw so hidden titles cannot thin the billboard.
            val merged = billboardChosenFeed(
                keys = billboardFeeds,
                sources = billboardFeedSources,
                defaultFeed = billboardTrendingDay,
                eligible = eligible
            ) ?: billboardTrendingDay.filter(eligible)
            merged.take(BILLBOARD_MAX_PAGES)
        }

        // The pinned "Top ... Today" rows' own art has promo text and service
        // badges burned into it, so their titles may only reach the hero with
        // TMDB art - or none (spec audit 2026-11-18, Home M2). The rail side has
        // always said so; the hero's fallback rungs did not.
        val billboardTmdbOnlyIds = remember(railsShown) {
            railsShown
                .filter { rail ->
                    rail.addonName == com.kennyb1201.kbstream.data.home.PinnedRailsSpec.ADDON_NAME
                }
                .flatMap { rail -> rail.items.map { item -> item.id } }
                .toSet()
        }

        val billboardPages by viewModel.billboardPages.collectAsStateWithLifecycle()
        LaunchedEffect(billboardEnabled, billboardFeed, billboardTmdbOnlyIds) {
            if (billboardEnabled) {
                viewModel.resolveBillboard(billboardFeed, billboardTmdbOnlyIds)
            } else {
                viewModel.clearBillboard("billboard disabled")
            }
        }
        // The slot appears on the FIRST settled page and later pages fill in as
        // they land (see BillboardPage); an empty or all-failed feed renders
        // nothing at all, so the rails start at the top exactly as they do
        // today rather than leaving a blank box or an error banner.
        val billboardVisible = billboardEnabled && billboardPages.any { page -> page.settled }

        // Where "Open Continue Watching" lands (spec 2026-11-30, audit H2): the
        // column index of the Continue Watching item, read from the layout this
        // composition draws. Item 0 is the top bar, the billboard follows it, and
        // the arranged entries come after them - so the rail's position moves with
        // every one of those, and the hardcoded 0 this request used to scroll to
        // landed on the hero whenever the billboard was drawn (the default).
        val continueWatchingIndex =
            remember(
                billboardVisible,
                homeEntries,
                upNext.isEmpty(),
                upcomingVisible,
                topPicks.isEmpty(),
                pinnedLibraryRails
            ) {
                mobileHomeContinueWatchingIndex(
                    billboardVisible = billboardVisible,
                    homeEntries = homeEntries,
                    upNextEmpty = upNext.isEmpty(),
                    upcomingVisible = upcomingVisible,
                    topPicksEmpty = topPicks.isEmpty(),
                    // A pin whose list LOADED is the only one the column draws; a
                    // list that answered nothing keeps its slot empty.
                    pinnedRailKeys = pinnedLibraryRails.mapTo(mutableSetOf()) { rail -> rail.pin.key }
                )
            }

        // "Open Continue Watching" (Google Assistant app action / launcher
        // shortcut, spec 2026-11-13, F1 and F3; the target is the index above).
        //
        // The phone has no focus-landing pipeline to hand a rail to: Continue
        // Watching is a plain item of this one column, and where it sits depends
        // on the billboard and the arrangement - which is why
        // the scroll target is computed from the column's own layout rather than
        // assumed to be the top of Home. Read as state so a request that arrives
        // while the app is already on Home still moves this screen - `singleTop`
        // never recreates it - which a flag checked once would have lost.
        LaunchedEffect(HomeContinueWatchingRequest.signal, upNext.isNotEmpty()) {
            val signal = HomeContinueWatchingRequest.signal
            // A request that arrives with the cold launch, before history has
            // loaded, waits for the cards instead of being spent on an empty row.
            if (signal == 0 || upNext.isEmpty()) return@LaunchedEffect
            if (HomeContinueWatchingRequest.consume()) {
                // No index means the rail is not drawn (no cards): nothing to
                // scroll to, rather than a guess at the top of Home.
                val target = continueWatchingIndex ?: return@LaunchedEffect
                listState.animateScrollToItem(target)
            }
        }

        // The long-press menu the rails raise. Its subject is one rail card and
        // the rail itself (for "Open in Grid").
        var menuTarget by remember { mutableStateOf<RailMenuTarget?>(null) }
        // The Continue Watching long-press menu's subject (see the TV card menu).
        var continueWatchingMenu by remember { mutableStateOf<UpNextItem?>(null) }
        var upcomingMenu by remember { mutableStateOf<UpcomingEpisode?>(null) }
        var pendingBrowseRemoval by remember { mutableStateOf<BrowseHomeShortcut?>(null) }

        // Home owns the refresh beats the TV screen triggers: the first paint,
        // and every return from a player or detail page.
        LaunchedEffect(Unit) {
            viewModel.onHomeResumed()
            viewModel.refreshWatchedStatusForCurrentRails()
            kbViewModel.load()
        }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            viewModel.refreshUpNext()
        }

        // F3 of the adaptive-layout spec: above Compact the hero stops being a
        // 16:10 slice of the window's width (a 500dp banner on an 800dp tablet
        // portrait, leaving the rails nothing) and the content column stops
        // running edge to edge on an expanded window. Both rules are pure - see
        // MobileAdaptiveRules - and Compact returns today's constants, so a
        // phone's layout is untouched.
        val widthClass = rememberMobileWindowWidthClass()
        val windowDp = LocalConfiguration.current
        val billboardHeightDp = MobileAdaptiveRules.homeBillboardHeightDp(
            widthClass,
            windowDp.screenWidthDp,
            windowDp.screenHeightDp
        )
        val contentMaxWidthDp = MobileAdaptiveRules.homeContentMaxWidthDp(widthClass)

        var pullRefreshing by remember { mutableStateOf(false) }
        LaunchedEffect(isLoading) {
            if (!isLoading) pullRefreshing = false
        }
        PhonePullRefresh(
            isRefreshing = pullRefreshing,
            onRefresh = {
                if (!pullRefreshing && !isLoading) {
                    pullRefreshing = true
                    viewModel.onHomeResumed()
                    viewModel.refreshWatchedStatusForCurrentRails()
                    viewModel.refreshUpNext()
                    kbViewModel.load()
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            LazyColumn(
                modifier = Modifier
                    // Top-center rather than the default: on an expanded window
                    // the capped column is centred, and on a phone the width is
                    // the window's either way, so this changes nothing below
                    // Compact.
                    .align(Alignment.TopCenter)
                    .fillMaxHeight()
                    .then(
                        if (contentMaxWidthDp > 0) {
                            Modifier.widthIn(max = contentMaxWidthDp.dp)
                        } else {
                            Modifier
                        }
                    )
                    .fillMaxWidth()
                    .mobileScrollbar(listState),
                state = listState,
                contentPadding = PaddingValues(bottom = MobileNavClearanceDp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                // Every item declares its content type: without one Compose
                // cannot reuse a slot between items of different kinds (a
                // rail, a status card, the hero), so a reorder after a home
                // manager change threw every composed slot away and rebuilt
                // it. The TV Home and Detail, and the phone's browse screens,
                // already carry them.
                item(key = "topBar", contentType = "topbar") {
                    MobileTopBar()
                }

                if (billboardVisible) {
                    item(key = "billboard", contentType = "hero") {
                        MobileBillboard(
                            // Non-null above Compact: the rule's cap, in place
                            // of the 16:11 aspect the frame falls back to.
                            heroHeight = billboardHeightDp.takeIf { it > 0 }?.dp,
                            pages = billboardPages,
                            cycleMs = billboardCycleMs,
                            onPrioritizePage = viewModel::prioritizeBillboardPage,
                            trailerMode = billboardTrailerMode,
                            trailerDelayMs = billboardTrailerDelayMs,
                            trailerMuted = billboardTrailerMuted,
                            // F4: a list scroll holds the Ken Burns sweep. The
                            // lambda keeps the read inside the billboard, so
                            // the Home is not recomposed per scroll.
                            scrollHeld = { listState.isScrollInProgress },
                            // 2026-11-17 (Kenny): the phone's page keeps cycling
                            // under a focused pill. The press resolves against
                            // the page in front and focus follows the page, so
                            // the fight F5 avoided cannot happen here. The TV
                            // took the same flag on 2026-11-30.
                            holdCycleWhilePillsFocused = false,
                            // Play asks the Detail page to press its own Play:
                            // the route carries the intent, and Detail's own
                            // handler does the resolving. Nothing here chooses a
                            // stream, an episode or a source (F1).
                            onPlay = { page -> onBillboardPlay(page.preview) },
                            onDetails = { page -> onItemClick(page.preview) },
                            // The billboard's own art warm on every page turn
                            // (spec 2026-11-18, Billboard Warm F2).
                            onWarmNextPageArt = viewModel::warmBillboardArt
                        )
                    }
                }

                // The arranged home: built-ins, imported collections, the
                // Browse-chip rows and the catalog rails in the order the home
                // manager stores, as the TV screen draws them.
                homeEntries.forEach { entry ->
                    when (entry) {
                        is HomeEntry.BuiltinRail -> when (entry.key) {
                            KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING -> {
                                if (upNext.isNotEmpty()) {
                                    item(key = "continueWatching", contentType = "section") {
                                        MobileSection(title = continueWatchingTitle) {
                                            LazyRow(
                                                // Half a viewport each way, so a
                                                // fling into this rail lands on
                                                // cards that are already composed
                                                // (spec 2026-11-18, F2).
                                                state = rememberIdleLazyListState(),
                                                contentPadding =
                                                    PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement =
                                                    Arrangement.spacedBy(12.dp)
                                            ) {
                                                items(
                                                    upNext,
                                                    key = { "cw:" + it.id },
                                                    contentType = { "continue-card" }
                                                ) { item ->
                                                    // Stable per-card handlers
                                                    // (perf spec 2026-11-22, item
                                                    // 4 remainder): the rail used
                                                    // to rebuild both closures per
                                                    // card per pass. Every
                                                    // callback is read at press
                                                    // time, so a new handler from
                                                    // the screen does not rebuild
                                                    // the card.
                                                    val currentOnItemClick =
                                                        rememberUpdatedState(onItemClick)
                                                    val currentOnOpenDetailTarget =
                                                        rememberUpdatedState(
                                                            onOpenDetailTarget
                                                        )
                                                    val currentOnOpenStreams =
                                                        rememberUpdatedState(onOpenStreams)
                                                    val cardClick = remember(item) {
                                                        {
                                                            openUpNextVerified(
                                                                item = item,
                                                                viewModel = viewModel,
                                                                scope = scope,
                                                                mode = UpNextOpen.RESUME,
                                                                onOpenDetails =
                                                                    currentOnItemClick.value,
                                                                onOpenDetailTarget =
                                                                    currentOnOpenDetailTarget.value,
                                                                onOpenStreams =
                                                                    currentOnOpenStreams.value
                                                            )
                                                        }
                                                    }
                                                    val cardLongClick = remember(item) {
                                                        { continueWatchingMenu = item }
                                                    }
                                                    ContinueWatchingCard(
                                                        item = item,
                                                        onClick = cardClick,
                                                        onLongClick = cardLongClick
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE -> {
                                if (upcomingVisible) {
                                    item(key = "upcoming", contentType = "section") {
                                        // The heading is the phone's way into the
                                        // whole schedule: one next episode per
                                        // show here, a year of them in
                                        // Library's Calendar pane.
                                        MobileSection(
                                            title = upcomingTitle,
                                            onClick = onOpenCalendar
                                        ) {
                                            if (upcoming.isEmpty()) {
                                                when (upcomingStatus) {
                                                    UpcomingRailStatus.LOADING ->
                                                        Text(
                                                            text = stringResource(R.string.home_upcoming_loading),
                                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                                        )
                                                    UpcomingRailStatus.FAILED ->
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                                        ) {
                                                            Text(
                                                                text = stringResource(R.string.home_upcoming_failed),
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            KBButton(label = stringResource(R.string.action_try_again)) {
                                                                viewModel.retryUpcoming()
                                                            }
                                                        }
                                                    UpcomingRailStatus.EMPTY ->
                                                        Text(
                                                            text = stringResource(R.string.home_upcoming_empty),
                                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                                        )
                                                    else -> Unit
                                                }
                                            } else LazyRow(
                                                // Half a viewport each way, so a
                                                // fling into this rail lands on
                                                // cards that are already composed
                                                // (spec 2026-11-18, F2).
                                                state = rememberIdleLazyListState(),
                                                contentPadding =
                                                    PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement =
                                                    Arrangement.spacedBy(12.dp)
                                            ) {
                                                items(
                                                    upcoming,
                                                    key = { "up:" + it.id },
                                                    contentType = { "upcoming-card" }
                                                ) { episode ->
                                                    // Stable per-card click, same
                                                    // rule as the rail above.
                                                    val currentOnItemClick =
                                                        rememberUpdatedState(onItemClick)
                                                    val cardClick = remember(episode) {
                                                        {
                                                            currentOnItemClick
                                                                .value(episode.detail())
                                                        }
                                                    }
                                                    UpcomingCard(
                                                        episode = episode,
                                                        onClick = cardClick,
                                                        onLongClick = { upcomingMenu = episode }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU -> {
                                if (topPicks.isNotEmpty()) {
                                    item(key = "topPicks", contentType = "section") {
                                        MobileSection(title = topPicksTitle) {
                                            LazyRow(
                                                // Half a viewport each way, so a
                                                // fling into this rail lands on
                                                // cards that are already composed
                                                // (spec 2026-11-18, F2).
                                                state = rememberIdleLazyListState(),
                                                contentPadding =
                                                    PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement =
                                                    Arrangement.spacedBy(12.dp)
                                            ) {
                                                items(
                                                    topPicks,
                                                    // Deduped where the row is
                                                    // built (see
                                                    // mergeTopPicksSeeds).
                                                    key = { pick ->
                                                        "${pick.type}:${pick.tmdbId}"
                                                    },
                                                    contentType = { "top-picks-card" }
                                                ) { pick ->
                                                    val meta =
                                                        mobileBlendPickPreview(pick)
                                                    val watched =
                                                        viewModel.watchedKey(
                                                            meta.id,
                                                            meta.type
                                                        ) in watchedKeys
                                                    val partiallyWatched = !watched &&
                                                        viewModel.watchedKey(
                                                            meta.id,
                                                            meta.type
                                                        ) in partialWatchedKeys
                                                    // The same card shape the
                                                    // catalog rails draw: this
                                                    // row is a group of titles,
                                                    // not a second card shape -
                                                    // and it follows the same
                                                    // landscape switch they do.
                                                    // It used to draw posters
                                                    // whatever that switch said,
                                                    // with no wordmark once the
                                                    // row was reshaped (field
                                                    // 2026-10-28).
                                                    // Stable per-card handlers
                                                    // (perf spec 2026-11-22,
                                                    // item 4 remainder): a rail
                                                    // pass used to rebuild both
                                                    // closures, so no card could
                                                    // skip. The handler is read
                                                    // through rememberUpdatedState.
                                                    val currentOnItemClick =
                                                        rememberUpdatedState(onItemClick)
                                                    val cardClick = remember(meta) {
                                                        {
                                                            armHeroSource(
                                                                meta.type,
                                                                meta.id
                                                            )
                                                            currentOnItemClick.value(meta)
                                                        }
                                                    }
                                                    val cardLongClick = remember(meta) {
                                                        {
                                                            menuTarget =
                                                                RailMenuTarget(meta)
                                                        }
                                                    }
                                                    // The size chain is remembered
                                                    // per card too (perf spec
                                                    // 2026-11-22, item 4
                                                    // remainder): it could not be
                                                    // until the hero source was a
                                                    // remembered element, and it
                                                    // is the same chain either
                                                    // branch wears.
                                                    val heroModifier = Modifier
                                                        .heroSourceOnPress(
                                                            meta.type,
                                                            meta.id
                                                        )
                                                    val landscapeModifier = remember(
                                                        heroModifier,
                                                        railLandscapeWidth,
                                                        railLandscapeHeight
                                                    ) {
                                                        heroModifier
                                                            .width(railLandscapeWidth)
                                                            .height(railLandscapeHeight)
                                                    }
                                                    val cardModifier = remember(
                                                        heroModifier,
                                                        railPosterSize
                                                    ) {
                                                        heroModifier
                                                            .width(railPosterSize.width)
                                                            .height(railPosterSize.height)
                                                    }
                                                    val menuActions = rememberPosterCardMenuActions(
                                                        libraryTarget = LibraryAddTarget(
                                                            mediaType = meta.type,
                                                            imdbId = null,
                                                            tmdbId = meta.id.toIntOrNull(),
                                                            title = meta.name,
                                                            year = null,
                                                            posterUrl = meta.poster
                                                        ),
                                                        hideTarget = hideTarget(
                                                            meta.name,
                                                            meta.type,
                                                            meta.poster,
                                                            listOf(meta.id),
                                                            year = null
                                                        ),
                                                        watched = watched,
                                                        partiallyWatched = partiallyWatched,
                                                        hasReminder = meta.type == "series",
                                                        onClick = cardClick,
                                                        onWatched = {
                                                            if (watched) viewModel.markUnwatched(meta)
                                                            else viewModel.markAsWatched(meta)
                                                        }
                                                    )
                                                    if (landscapeCards) {
                                                        val art = topPicksArt[
                                                            meta.landscapeArtKey()
                                                        ]
                                                        val cardArt = landscapeCardArt(
                                                            paths = overridePaths,
                                                            rawId = meta.id,
                                                            base = art,
                                                            posterUrl = meta.poster,
                                                            addonBackdrop = meta.background
                                                        )
                                                        LandscapeCard(
                                                            backdropUrl = cardArt.backdropUrl,
                                                            logoUrl = cardArt.logoUrl,
                                                            logoOverrideId = meta.id,
                                                            bakedTitle = cardArt.baked,
                                                            fallbackTitle = meta.name,
                                                            contentDescription = meta.name,
                                                            isWatched = watched,
                                                            isPartiallyWatched =
                                                                partiallyWatched,
                                                            onClick = cardClick,
                                                            onLongClick = cardLongClick,
                                                            semanticsActions = menuActions,
                                                            cardWidth = railLandscapeWidth,
                                                            modifier = landscapeModifier
                                                        )
                                                    } else {
                                                        PosterCard(
                                                            posterUrl =
                                                                imageOverridePosterUrl(
                                                                    paths = overridePaths,
                                                                    rawId = meta.id,
                                                                    fallbackUrl = meta.poster
                                                                ),
                                                            contentDescription = meta.name,
                                                            isWatched = watched,
                                                            isPartiallyWatched =
                                                                partiallyWatched,
                                                            onClick = cardClick,
                                                            semanticsActions = menuActions,
                                                            // No owning Rail: this row
                                                            // is not a catalog, so the
                                                            // menu offers its own
                                                            // actions and no "Open in
                                                            // Grid".
                                                            onLongClick = cardLongClick,
                                                            modifier = cardModifier
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Any other built-in key is a row the add-on loader
                            // supplies as a catalog; it arrives as an AddonRail.
                            else -> Unit
                        }

                        // A pinned Library list, in the slot the ONE Home
                        // order gave it - above, between or below the catalogs,
                        // exactly where the TV draws it for the same profile.
                        // The entry carries the PIN; the rows come from the
                        // loader above, and a list that answered nothing keeps
                        // its slot empty rather than drawing a bare heading.
                        is HomeEntry.LibraryRail -> {
                            val pinnedRail = pinnedLibraryRails.firstOrNull { rail ->
                                rail.pin.key == entry.pin.key
                            }
                            if (pinnedRail != null) {
                                item(
                                    key = "librail|" + entry.pin.key,
                                    contentType = "library-list-rail"
                                ) {
                                    MobileLibraryListRail(
                                        rail = pinnedRail,
                                        landscapeCards = landscapeCards,
                                        posterWidth = railPosterSize.width,
                                        posterHeight = railPosterSize.height,
                                        landscapeWidth = railLandscapeWidth,
                                        landscapeHeight = railLandscapeHeight,
                                        overridePaths = overridePaths,
                                        isWatched = { meta ->
                                            viewModel.watchedKey(meta.id, meta.type) in
                                                watchedKeys
                                        },
                                        isPartiallyWatched = { meta ->
                                            viewModel.watchedKey(meta.id, meta.type) in
                                                partialWatchedKeys
                                        },
                                        onOpen = onItemClick,
                                        onSeeAll = { onOpenPinnedListGrid(pinnedRail) },
                                        onLongClick = { meta ->
                                            menuTarget = RailMenuTarget(
                                                meta = meta,
                                                pinnedRail = pinnedRail
                                            )
                                        },
                                        onWatched = { meta ->
                                            if (viewModel.watchedKey(meta.id, meta.type) in watchedKeys) {
                                                viewModel.markUnwatched(meta)
                                            } else {
                                                viewModel.markAsWatched(meta)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        is HomeEntry.Collection -> item(
                            // id AND title: two imported collections can both
                            // have no id, and a bare title then collides when
                            // an import repeats one - LazyColumn throws on a
                            // duplicate key. The title is always present, so
                            // this is unique where `id ?: title` was not.
                            key = "kb:${entry.collection.id}:${entry.collection.title}",
                            contentType = "section"
                        ) {
                            MobileCollectionSection(
                                collection = entry.collection,
                                onOpenFolder = onOpenKBFolder
                            )
                        }

                        is HomeEntry.BrowseRail -> item(
                            key = "browse:" + entry.key,
                            contentType = "section"
                        ) {
                            MobileBrowseShortcutSection(
                                rail = entry.rail,
                                // The same resolved art the TV row draws: a
                                // backdrop spotlight still plus the brand's
                                // clearlogo, per chip key.
                                artByKey = kbState.browseShortcutArt,
                                onOpen = onOpenBrowseShortcut,
                                onLongPress = { shortcut -> pendingBrowseRemoval = shortcut }
                            )
                        }

                        is HomeEntry.AddonRail -> {
                            val rail = entry.rail
                            // The rail's pagination identity, spelled by the
                            // one function the ViewModel keys its own
                            // bookkeeping with ([catalogRailKey]), so the
                            // phone's scroll sentinel below asks for exactly
                            // the rail it is drawing.
                            val railKey = catalogRailKey(
                                rail.addonName,
                                rail.catalogId,
                                rail.type
                            )
                            item(
                                key = "rail:" + rail.addonName + ":" + rail.catalogId +
                                    ":" + rail.type + ":" + entry.sourceIndex,
                                contentType = "section"
                            ) {
                                MobileSection(
                                    title = mobileRailTitle(
                                        // A rename from the home manager (a Top
                                        // Today row, a built catalog) beats
                                        // the rail's own name - the same
                                        // argument the TV rail passes. Without
                                        // it the manager's name reached both
                                        // platforms' builders and the TV's
                                        // Home, and not this one.
                                        catalogName = entry.titleOverride
                                            ?: rail.catalogName,
                                        addonName = rail.addonName,
                                        type = rail.type,
                                        showType = showRailType,
                                        showAddon = showRailAddon
                                    ),
                                    // Discoverable door to the grid (Z1): the
                                    // long-press menu's "Open in Grid" was the
                                    // only way to reach the full catalog.
                                    onSeeAll = { onOpenCatalogGrid(rail) }
                                ) {
                                    // The row's own scroll state, so the
                                    // sentinel below can watch it.
                                    val railRowState = rememberIdleLazyListState()

                                    // Infinite scroll, the television's own
                                    // rule: an add-on catalog is asked for
                                    // `skip=0` when the rail is built and for
                                    // the next page whenever the viewer comes
                                    // near the end of the row (see
                                    // HomeScreen's InfiniteRailPageHandler,
                                    // which is the same call into the same
                                    // ViewModel). The phone row had no trigger
                                    // at all, so it stopped dead at whatever
                                    // the add-on returned for its first page -
                                    // a 1000-title catalog was unreachable past
                                    // the first batch on a phone while the TV
                                    // walked the whole thing. Runtime-held and
                                    // self-guarded in the ViewModel
                                    // (loadingRails/exhaustedRails), so a fast
                                    // thumb asking twice is one fetch.
                                    val homeTail = railPageTails[railKey]
                                    InfiniteScrollEffect(
                                        listState = railRowState,
                                        itemCount = rail.items.size,
                                        hasMore = viewModel.railHasMore(railKey) &&
                                            homeTail != com.kennyb1201.kbstream.ui.home.RailPageTail.FAILED &&
                                            homeTail != com.kennyb1201.kbstream.ui.home.RailPageTail.END,
                                        isLoadingMore = homeTail ==
                                            com.kennyb1201.kbstream.ui.home.RailPageTail.LOADING ||
                                            viewModel.railIsLoadingMore(railKey),
                                        pagingKey = rail.items.size,
                                        onLoadMore = {
                                            viewModel.loadMoreForRail(railKey)
                                        }
                                    )

                                    // Round four F5 on the phone: the rail's next
                                    // cards, decoded before the fling reaches
                                    // them, at the poster size the card is drawn
                                    // at - not at a guessed size, which would
                                    // file a cache entry beside the one the card
                                    // reads. Landscape rows resolve their own
                                    // art, so the poster url cannot stand in.
                                    if (!landscapeCards) {
                                        val railDensity = LocalDensity.current
                                        com.kennyb1201.kbstream.ui.components.WarmRowAhead(
                                            state = railRowState,
                                            count = rail.items.size,
                                            sizePx = with(railDensity) {
                                                IntSize(
                                                    railPosterSize.width.roundToPx(),
                                                    railPosterSize.height.roundToPx()
                                                )
                                            }
                                        ) { index -> rail.items.getOrNull(index)?.poster }
                                    } else {
                                        // Landscape Posters ON (spec 2026-11-18,
                                        // Warm-ahead F6): the card draws a resolved
                                        // backdrop + clearlogo, so the poster warm
                                        // above would file a bitmap the card never
                                        // reads. Keyed exactly as this LazyRow keys
                                        // its cells, so the walk lands on the keys
                                        // the row actually lays out.
                                        com.kennyb1201.kbstream.ui.components
                                            .PrefetchLandscapeAhead(
                                                state = railRowState,
                                                entries = rail.items.map { meta ->
                                                    // The row's OWN key, character for
                                                    // character: the warm walks the
                                                    // laid-out keys, so an extra
                                                    // suffix would match nothing and
                                                    // warm nothing.
                                                    "${meta.type}:${meta.id}:${rail.catalogId}" to
                                                        com.kennyb1201.kbstream.ui.components
                                                            .LandscapeArtRequest(
                                                                id = meta.id,
                                                                type = meta.type,
                                                                addonBackdrop = meta.background
                                                            )
                                                }
                                            )
                                    }

                                    LazyRow(
                                        state = railRowState,
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        itemsIndexed(
                                            items = rail.items,
                                            key = { _, meta ->
                                                "${meta.type}:${meta.id}:${rail.catalogId}"
                                            },
                                            contentType = { _, _ -> "rail-card" }
                                        ) { index, meta ->
                                            // Round four F8b: the same tick as
                                            // Home's TV rail items and Detail's
                                            // episode rail, on the phone's own
                                            // rails - where a fling is the
                                            // per-step mover. A `SideEffect`
                                            // runs after its composition is
                                            // applied, so a skipped item does
                                            // not tick.
                                            androidx.compose.runtime.SideEffect {
                                                com.kennyb1201.kbstream.data.reporting
                                                    .RecompositionTrace.noteItem(
                                                        com.kennyb1201.kbstream.data.reporting
                                                            .RecompositionTrace.SURFACE_PHONE_HOME,
                                                        android.os.SystemClock.elapsedRealtime()
                                                    )
                                            }
                                            val watched = viewModel.watchedKey(
                                                meta.id,
                                                meta.type
                                            ) in watchedKeys
                                            val partiallyWatched = !watched &&
                                                viewModel.watchedKey(
                                                    meta.id,
                                                    meta.type
                                                ) in partialWatchedKeys
                                            // Stable per-card handlers (perf
                                            // spec 2026-11-22, item 4
                                            // remainder): a rail pass used to
                                            // rebuild both closures, so no card
                                            // could skip. The handler and the
                                            // rail the menu opens with are read
                                            // at press time.
                                            val currentOnItemClick =
                                                rememberUpdatedState(onItemClick)
                                            val currentRail = rememberUpdatedState(rail)
                                            val cardClick = remember(meta) {
                                                {
                                                    // The phone's hero flight: a
                                                    // press IS the source signal
                                                    // (no D-pad focus to arm it
                                                    // with).
                                                    armHeroSource(meta.type, meta.id)
                                                    currentOnItemClick.value(meta)
                                                }
                                            }
                                            val cardLongClick = remember(meta) {
                                                {
                                                    menuTarget = RailMenuTarget(
                                                        meta,
                                                        currentRail.value
                                                    )
                                                }
                                            }
                                            // The size chain is remembered per
                                            // card (perf spec 2026-11-22, item 4
                                            // remainder), now that the hero
                                            // source is a remembered element.
                                            val heroModifier = Modifier
                                                .heroSourceOnPress(meta.type, meta.id)
                                            val landscapeModifier = remember(
                                                heroModifier,
                                                railLandscapeWidth,
                                                railLandscapeHeight
                                            ) {
                                                heroModifier
                                                    .width(railLandscapeWidth)
                                                    .height(railLandscapeHeight)
                                            }
                                            val cardModifier = remember(
                                                heroModifier,
                                                railPosterSize
                                            ) {
                                                heroModifier
                                                    .width(railPosterSize.width)
                                                    .height(railPosterSize.height)
                                            }
                                            val menuActions = rememberPosterCardMenuActions(
                                                libraryTarget = LibraryAddTarget(
                                                    mediaType = meta.type,
                                                    imdbId = null,
                                                    tmdbId = meta.id.toIntOrNull(),
                                                    title = meta.name,
                                                    year = null,
                                                    posterUrl = meta.poster
                                                ),
                                                hideTarget = hideTarget(
                                                    meta.name,
                                                    meta.type,
                                                    meta.poster,
                                                    listOf(meta.id),
                                                    year = null
                                                ),
                                                watched = watched,
                                                partiallyWatched = partiallyWatched,
                                                hasReminder = meta.type == "series",
                                                onClick = cardClick,
                                                onWatched = {
                                                    if (watched) viewModel.markUnwatched(meta)
                                                    else viewModel.markAsWatched(meta)
                                                }
                                            )
                                            if (landscapeCards) {
                                                // Landscape rows carry their own
                                                // resolved backdrop + clearlogo
                                                // (see Rail.landscapeArt), keyed
                                                // by `landscapeArtKey()` - the
                                                // map is "type:id", so a raw id
                                                // lookup found nothing and every
                                                // phone card drew without its
                                                // clearlogo.
                                                // Filed art first, then what the
                                                // rail carries (the art a build
                                                // inherits). The derived read is
                                                // keyed on this rail, so an art
                                                // publish notifies the rows it
                                                // changed rather than the screen.
                                                val railArtKey =
                                                    remember(
                                                        rail.addonName,
                                                        rail.catalogId,
                                                        rail.type
                                                    ) {
                                                        catalogRailKey(
                                                            rail.addonName,
                                                            rail.catalogId,
                                                            rail.type
                                                        )
                                                    }
                                                val art =
                                                    remember(railArtKey, meta.id) {
                                                        derivedStateOf {
                                                            railArtState.value[
                                                                railArtKey
                                                            ]?.get(
                                                                meta.landscapeArtKey()
                                                            )
                                                        }
                                                    }.value ?: rail.landscapeArt[
                                                        meta.landscapeArtKey()
                                                    ]
                                                val cardArt = landscapeCardArt(
                                                    paths = overridePaths,
                                                    rawId = meta.id,
                                                    base = art,
                                                    posterUrl = meta.poster,
                                                    addonBackdrop = meta.background
                                                )
                                                LandscapeCard(
                                                    backdropUrl = cardArt.backdropUrl,
                                                    logoUrl = cardArt.logoUrl,
                                                    logoOverrideId = meta.id,
                                                    bakedTitle = cardArt.baked,
                                                    fallbackTitle = meta.name,
                                                    contentDescription = meta.name,
                                                    isWatched = watched,
                                                    isPartiallyWatched =
                                                        partiallyWatched,
                                                    // A pinned "Top ... Today" row
                                                    // numbers its cards; no other
                                                    // rail has a standing to show.
                                                    // The same rule the TV rail
                                                    // reads (see landscapeRank).
                                                    rank = landscapeRank(
                                                        rail.ranked,
                                                        index
                                                    ),
                                                    onClick = cardClick,
                                                    onLongClick = cardLongClick,
                                                    semanticsActions = menuActions,
                                                    cardWidth = railLandscapeWidth,
                                                    modifier = landscapeModifier
                                                )
                                            } else {
                                                PosterCard(
                                                    posterUrl = imageOverridePosterUrl(
                                                        paths = overridePaths,
                                                        rawId = meta.id,
                                                        fallbackUrl = meta.poster
                                                    ),
                                                    contentDescription = meta.name,
                                                    isWatched = watched,
                                                    isPartiallyWatched =
                                                        partiallyWatched,
                                                    onClick = cardClick,
                                                    onLongClick = cardLongClick,
                                                    semanticsActions = menuActions,
                                                    modifier = cardModifier
                                                )
                                            }
                                        }
                                        val tail = railPageTails[railKey]
                                        if (tail != null) {
                                            item(
                                                key = "tail:" + railKey,
                                                contentType = "rail-tail"
                                            ) {
                                                com.kennyb1201.kbstream.ui.home.RailTailIndicator(
                                                    tail = tail,
                                                    onRetry = {
                                                        viewModel.loadMoreForRail(railKey)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Nothing is appended after the arranged rows any more: the
                // viewer's pinned Library lists are entries IN that order now
                // (see KBHomeSlots), so drawing them here as well would draw
                // every one of them twice.

                // ...and the add-ons whose catalogs did not answer, named. A
                // failed catalog produces no rail, so the only symptom used to
                // be a Home a few rows shorter than expected, with the failure
                // itself in logcat; the television shows this line and the
                // phone had no equivalent.
                if (failedAddons.isNotEmpty()) {
                    item(key = "failed_addons", contentType = "status") {
                        Text(
                            text = failedAddonsMessage(failedAddons, context = LocalContext.current),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                        )
                    }
                }

                // ...and the pinned BingeCat rails that cannot load until the
                // session is reconnected. The pins are kept, so they reappear
                // without the viewer pinning anything again.
                if (bingecatNeedsReconnect) {
                    item(key = "bingecat_reconnect", contentType = "status") {
                        Text(
                            text = stringResource(
                                if (bingecatRingLocked) {
                                    R.string.library_bingecat_needs_sync_unlocked_to_recover
                                } else {
                                    R.string.library_bingecat_needs_reconnecting_your_pinned_bingecat_rails
                                }
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                        )
                    }
                }

                // C1: Trakt needs reconnecting. Same rules as the TV line:
                // settled state only, never during loading, dismissible until
                // the state changes.
                if (traktReconnectNotice.needed &&
                    pinnedLibraryRailsState.settled &&
                    !isLoading &&
                    !traktReconnectNotice.dismissed
                ) {
                    item(key = "trakt_reconnect", contentType = "status") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.trakt_needs_reconnect_title),
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            KBButton(
                                label = stringResource(R.string.action_close),
                                onClick = traktReconnectNotice.onDismiss
                            )
                        }
                    }
                }

                // ...and a pinned list whose read failed or overflowed, which is
                // not an auth problem (Library L1): the TV's sentence, shared.
                if (pinnedLibraryRailsState.unreadable.isNotEmpty()) {
                    item(key = "library_rail_unreadable", contentType = "status") {
                        Text(
                            text = libraryRailUnreadableLineLocalized(
                                pinnedLibraryRailsState.unreadable
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                        )
                    }
                }

                // Batch B5: a held rail is not a fresh answer; say so.
                // Only a settled load with a failed, stale hold may warn
                // (pinned-rail held warning fix, A1-A3).
                val pinnedRailHeldNames = heldWarningNames(pinnedLibraryRailsState)
                if (pinnedRailHeldNames.isNotEmpty()) {
                    item(key = "library_rail_held", contentType = "status") {
                        Text(
                            text = libraryRailHeldNoteLocalized(pinnedRailHeldNames),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                        )
                    }
                }

                // Every rail the loader produced has been hidden by the viewer
                // (HD-P2-5). The merged list is empty while the pieces it is
                // built from are not, which separates this from a first run
                // with no catalogs at all - there, there is nothing to manage
                // yet. Without this card Home was the hero and nothing else.
                // Batch B7: the TV's two empty states mirrored on phone.
                val allTitlesHidden = !isLoading && homeEntries.isEmpty() &&
                    error.isNullOrBlank() && railsRawForProfile.isNotEmpty() && rails.isEmpty()
                if (allTitlesHidden) {
                    item(key = "all-titles-hidden", contentType = "status") {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .clip(KBShapeCard)
                                .background(KBSurface)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.library_all_titles_on_your_rails_are_hidden),
                                color = KBTextHi,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            KBButton(
                                label = stringResource(R.string.guide_unhide_all),
                                onClick = { HiddenTitles.unhideAll(context) }
                            )
                        }
                    }
                }

                val noCatalogs = !isLoading && homeEntries.isEmpty() &&
                    error.isNullOrBlank() && railsRawForProfile.isEmpty() &&
                    upNext.isEmpty() && !upcomingVisible
                if (noCatalogs) {
                    item(key = "no-catalogs", contentType = "status") {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .clip(KBShapeCard)
                                .background(KBSurface)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.library_no_catalogs_available_add_an_addon_to),
                                color = KBTextHi,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            KBButton(
                                label = stringResource(R.string.action_retry),
                                onClick = { viewModel.refreshRailsOnly() }
                            )
                        }
                    }
                }

                val allRailsHidden = !isLoading && homeEntries.isEmpty() &&
                    !allTitlesHidden && !noCatalogs &&
                    (railsShown.isNotEmpty() || upNext.isNotEmpty() || upcomingVisible)
                if (allRailsHidden) {
                    item(key = "all-hidden", contentType = "status") {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .clip(KBShapeCard)
                                .background(KBSurface)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.library_all_rails_are_hidden),
                                color = KBTextHi,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.home_bring_one_back_in_home_manager),
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            KBButton(label = stringResource(R.string.library_manage_rails), onClick = onManageRails)
                        }
                    }
                }

                if (isLoading && railsShown.isEmpty() && upNext.isEmpty() && !upcomingVisible) {
                    // Shaped placeholders, not a spinner (improvement F1): the
                    // phone reserved 180dp for a circle and then shoved the whole
                    // page down when the real hero and rails arrived. The TV
                    // skeleton is reused as-is - pocket-sized through the touch
                    // poster geometry and the phone's 16dp gutter, so the two
                    // surfaces cannot drift into different placeholder shapes.
                    item(key = "loading", contentType = "skeleton") {
                        val posterSize = rememberTouchPosterSize()
                        val skeletonLandscape = rememberTouchLandscape()
                        val tileWidth = if (skeletonLandscape) {
                            landscapeTileWidth(posterSize.width)
                        } else {
                            posterSize.width
                        }
                        val tileHeight = if (skeletonLandscape) {
                            landscapeTileHeight(posterSize.width)
                        } else {
                            posterSize.height
                        }
                        val skeletonShape = posterEdgeShape()
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .background(KBSurfaceRaised, KBShapeCard)
                            )
                            KBSkeletonRail(
                                posterWidth = tileWidth,
                                posterHeight = tileHeight,
                                horizontalPadding = 16.dp,
                                shape = skeletonShape
                            )
                            KBSkeletonRail(
                                posterWidth = tileWidth,
                                posterHeight = tileHeight,
                                horizontalPadding = 16.dp,
                                shape = skeletonShape
                            )
                        }
                    }
                }

                error?.let { message ->
                    item(key = "error", contentType = "status") {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .clip(KBShapeCard)
                                .background(KBSurface)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = message,
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            // m1: this card can be on screen WITH rails (a
                            // partial failure), and onHomeResumed() only rebuilds
                            // when the rails are empty or stale - so the press
                            // rebuilt nothing and the error stayed. The force
                            // refresh is what the TV page's rails-empty retry
                            // uses, and it is the only thing that answers a
                            // failure beside rails that are already up.
                            KBButton(label = stringResource(R.string.action_retry)) {
                                viewModel.refreshRailsOnly()
                            }
                        }
                    }
                }
            }

            // Long-press menu on a Continue Watching card: the TV card's own
            // three rows, minus the library actions (those belong to the SHOW,
            // and live on its rail card and detail page).
            continueWatchingMenu?.let { item ->
                val cwMenuResources = androidx.compose.ui.platform.LocalResources.current
                val mediaType = item.parentType ?: if (item.season != null) "series" else "movie"
                val meta = MetaPreview(
                    id = item.parentId ?: item.id,
                    type = mediaType,
                    name = item.showTitle ?: item.title,
                    poster = item.poster,
                    background = item.backdrop,
                    logo = item.clearLogo
                )
                val isWatched = viewModel.watchedKey(meta.id, mediaType) in watchedKeys
                // Batch G6: localized hold/drop scope and per-tracker mirror scope.
                val holdDropDescription = stringResource(R.string.history_hold_drop_description)
                val removeDescription =
                    stringResource(R.string.history_remove_description_base) +
                        dismissalMirrorScopeSummary(context)?.let { " · $it" }.orEmpty()
                val hideIdentity = item.hiddenIdentity(cwShowNames)
                val hidesTitle = rememberHidesEpisodeTitle(
                    inProgress = item.badge == UpNextBadge.CONTINUE_WATCHING
                )
                PosterContextMenu(
                    title = item.showTitle ?: item.title,
                    subtitle = if (hidesTitle) null else upNextEpisodeLabel(item),
                    // The TV card's own three playback rows, in the same order
                    // and through the same targets. The details row used to be
                    // the ONLY row here, and it opened the episode's play
                    // target - so a long press on "Go to Details" resumed the
                    // file instead of showing the page, and the menu's derived
                    // "Play Manually" / "Play from Beginning" rows (which run
                    // the details row's action) resumed it too. Each row now
                    // names what it does; see [UpNextOpen].
                    actions = listOf(
                        PosterContextAction(
                            menuId = PosterMenuActionId.GO_TO_DETAILS,
                            label = stringResource(R.string.action_go_to_details),
                            description = stringResource(R.string.action_open_detail_page)
                        ) {
                            continueWatchingMenu = null
                            openUpNextVerified(
                                item = item,
                                viewModel = viewModel,
                                scope = scope,
                                mode = UpNextOpen.DETAILS,
                                onOpenDetails = onItemClick,
                                onOpenDetailTarget = onOpenDetailTarget,
                                onOpenStreams = onOpenStreams
                            )
                        },
                        PosterContextAction(
                            menuId = PosterMenuActionId.PLAY_MANUALLY,
                            label = stringResource(R.string.detail_play_manually),
                            description = if (item.startPositionMs > 0L) {
                                stringResource(R.string.library_open_the_streams_picker_still_resumes_at)
                            } else {
                                stringResource(R.string.library_open_the_streams_picker)
                            }
                        ) {
                            continueWatchingMenu = null
                            openUpNextVerified(
                                item = item,
                                viewModel = viewModel,
                                scope = scope,
                                mode = UpNextOpen.STREAMS,
                                onOpenDetails = onItemClick,
                                onOpenDetailTarget = onOpenDetailTarget,
                                onOpenStreams = onOpenStreams
                            )
                        },
                        PosterContextAction(
                            menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                            label = stringResource(R.string.detail_play_from_beginning),
                            description = stringResource(R.string.detail_start_this_episode_over_from_the_beginning)
                        ) {
                            continueWatchingMenu = null
                            openUpNextVerified(
                                item = item,
                                viewModel = viewModel,
                                scope = scope,
                                mode = UpNextOpen.FROM_BEGINNING,
                                onOpenDetails = onItemClick,
                                onOpenDetailTarget = onOpenDetailTarget,
                                onOpenStreams = onOpenStreams
                            )
                        },
                        PosterContextAction(
                            label = watchedMenuLabel(
                                isWatched = false,
                                mediaType = if (upNextWatchedTarget(item) is UpNextWatchedTarget.Episode) "movie" else upNextMediaType(item.parentType)
                            ),
                            description = if (
                                upNextWatchedTarget(item) is UpNextWatchedTarget.Episode
                            ) {
                                stringResource(R.string.library_mark_this_episode_watched_and_move_past)
                            } else {
                                stringResource(R.string.library_mark_this_title_watched)
                            }
                        ) {
                            continueWatchingMenu = null
                            viewModel.markContinueWatchingAsWatched(item)
                            if (viewModel.hasPendingCwUndo()) {
                                feedback.show(
                                    text = cwMenuResources.getString(
                                        R.string.history_undo_marked,
                                        item.showTitle ?: item.title
                                    ),
                                    actionLabel = cwMenuResources.getString(R.string.app_undo),
                                    onAction = { viewModel.undoLastCwAction() }
                                )
                            }
                        },
                        PosterContextAction(
                            label = stringResource(R.string.library_remove_from_continue_watching),
                            description = removeDescription,
                            isDestructive = true
                        ) {
                            continueWatchingMenu = null
                            viewModel.removeFromContinueWatching(item)
                            if (viewModel.hasPendingCwUndo()) {
                                feedback.show(
                                    text = cwMenuResources.getString(
                                        R.string.history_undo_removed,
                                        item.showTitle ?: item.title
                                    ),
                                    actionLabel = cwMenuResources.getString(R.string.app_undo),
                                    onAction = { viewModel.undoLastCwAction() }
                                )
                            }
                        }
                    ) + if (
                        com.kennyb1201.kbstream.data.library.LibraryMirror.simklConnected(context)
                    ) buildList {
                        if (upNextMediaType(item.parentType) != "movie") {
                            add(
                                PosterContextAction(
                                    label = stringResource(R.string.library_put_on_hold),
                                    description = holdDropDescription
                                ) {
                                    continueWatchingMenu = null
                                    viewModel.setContinueWatchingStatus(
                                        item,
                                        com.kennyb1201.kbstream.data.simkl.SimklStatusRules.HOLD
                                    )
                                    if (viewModel.hasPendingCwUndo()) {
                                        feedback.show(
                                            text = cwMenuResources.getString(
                                                R.string.history_undo_held,
                                                item.showTitle ?: item.title
                                            ),
                                            actionLabel = cwMenuResources.getString(R.string.app_undo),
                                            onAction = { viewModel.undoLastCwAction() }
                                        )
                                    }
                                }
                            )
                        }
                        add(
                            PosterContextAction(
                                label = if (upNextMediaType(item.parentType) == "movie") {
                                    stringResource(R.string.library_drop_movie)
                                } else {
                                    stringResource(R.string.library_drop_show)
                                },
                                description = holdDropDescription
                            ) {
                                continueWatchingMenu = null
                                viewModel.setContinueWatchingStatus(
                                    item,
                                    com.kennyb1201.kbstream.data.simkl.SimklStatusRules.DROPPED
                                )
                                if (viewModel.hasPendingCwUndo()) {
                                    feedback.show(
                                        text = cwMenuResources.getString(
                                            R.string.history_undo_dropped,
                                            item.showTitle ?: item.title
                                        ),
                                        actionLabel = cwMenuResources.getString(R.string.app_undo),
                                        onAction = { viewModel.undoLastCwAction() }
                                    )
                                }
                            }
                        )
                    } else emptyList(),
                    // The filter's own identity, both ways: the keys this hide
                    // stores are the keys the rail matches on the next frame
                    // (see upNextHiddenIdentity).
                    hideTarget = hideTarget(
                        // Batch G3: no episode-title fallback for a nameless
                        // show identity.
                        hideIdentity.title.orEmpty(),
                        hideIdentity.mediaType,
                        item.poster,
                        // Minus this device's history row id: the hidden set is
                        // synced, and a row id means nothing on a sibling.
                        hideIdentity.ids.filter { it != item.historyRowId }
                    ),
                    onDismiss = { continueWatchingMenu = null }
                )
            }

            // Raised from a long press on a rail card, below the sheet's scrim.
            menuTarget?.let { target ->
                val isWatched =
                    viewModel.watchedKey(target.meta.id, target.meta.type) in watchedKeys
                val ids = LibraryIds.split(target.meta.id)
                PosterContextMenu(
                    title = target.meta.name,
                    subtitle = target.meta.releaseInfo,
                    // "Open in Grid" exists only when there is a catalog to open:
                    // a Top Picks card has none (see [RailMenuTarget.rail]).
                    actions = buildList {
                        target.pinnedRail?.let { pinned ->
                            add(
                                PosterContextAction(
                                    label = stringResource(R.string.library_open_in_grid),
                                    description = stringResource(R.string.library_browse_this_whole_list_as_a_poster)
                                ) {
                                    menuTarget = null
                                    onOpenPinnedListGrid(pinned)
                                }
                            )
                        }
                        target.rail?.let { rail ->
                            add(
                                PosterContextAction(
                                    label = stringResource(R.string.library_open_in_grid),
                                    description = stringResource(R.string.library_browse_this_whole_catalog_as_a_poster)
                                ) {
                                    menuTarget = null
                                    onOpenCatalogGrid(rail)
                                }
                            )
                        }
                        add(
                            PosterContextAction(
                                menuId = PosterMenuActionId.GO_TO_DETAILS,
                                label = stringResource(R.string.action_go_to_details),
                                description = stringResource(R.string.action_open_detail_page)
                            ) {
                                menuTarget = null
                                onItemClick(target.meta)
                            }
                        )
                        add(
                            PosterContextAction(
                                label = watchedMenuLabel(isWatched, target.meta.type),
                                description = watchedMenuDescription(isWatched, target.meta.type)
                            ) {
                                menuTarget = null
                                if (isWatched) {
                                    viewModel.markUnwatched(target.meta)
                                } else {
                                    viewModel.markAsWatched(target.meta)
                                }
                            }
                        )
                    },
                    hideTarget = hideTarget(
                        target.meta.name,
                        target.meta.type,
                        target.meta.poster,
                        listOf(
                            target.meta.id,
                            ids.imdbId,
                            ids.tmdbId?.toString()
                        ),
                        year = target.meta.yearOrNull
                    ),
                    libraryTarget = LibraryAddTarget(
                        mediaType = target.meta.type,
                        imdbId = ids.imdbId,
                        tmdbId = ids.tmdbId,
                        title = target.meta.name,
                        year = target.meta.yearOrNull,
                        posterUrl = target.meta.poster
                    ),
                    onDismiss = { menuTarget = null }
                )
            }

            upcomingMenu?.let { episode ->
                PosterContextMenu(
                    title = episode.title,
                    hideTarget = hideTarget(
                        episode.title,
                        episode.parentType ?: "series",
                        episode.poster,
                        listOf(episode.parentId, episode.id)
                    ),
                    actions = listOf(
                        PosterContextAction(
                            menuId = PosterMenuActionId.GO_TO_DETAILS,
                            label = stringResource(R.string.action_go_to_details),
                            description = stringResource(R.string.action_open_detail_page)
                        ) {
                            upcomingMenu = null
                            onItemClick(episode.detail())
                        }
                    ),
                    onDismiss = { upcomingMenu = null }
                )
            }

            pendingBrowseRemoval?.let { shortcut ->
                Dialog(onDismissRequest = { pendingBrowseRemoval = null }) {
                    KBDialogPanel(
                        title = stringResource(R.string.library_remove_from_home),
                        subtitle = shortcut.name
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            KBButton(
                                label = stringResource(R.string.action_cancel),
                                modifier = Modifier.weight(1f)
                            ) {
                                pendingBrowseRemoval = null
                            }
                            KBButton(
                                label = stringResource(R.string.library_remove_from_home),
                                modifier = Modifier.weight(1f)
                            ) {
                                pendingBrowseRemoval = null
                                kbViewModel.removeBrowseShortcut(shortcut)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The verification budget for a resume root (the TV screen's own). */
private const val CW_ROOT_VERIFY_TIMEOUT_MS = 5_000L

/** Fire TV suppresses debug logs, so the billboard's trailer ladder is warnings. */
private const val TAG = "BILLBOARD_TRAILER"

/**
 * The retry a billboard death asked for, held until the resolve that answers it
 * COMPLETES: a run that is cancelled leaves the record in place instead of
 * losing the request, and the record carries the exclusions and start position
 * that belong to it.
 */
private data class BillboardTrailerRetry(
    val resumeAtMs: Long,
    val excludedClients: Set<String>,
    val attempt: Int,
    val change: String,
    val deadClient: String?,
    val deathPositionMs: Long,
    val durationMs: Long,
    /**
     * The DYING mount's own facts, captured when the death line was first
     * written. They ride along so the resolve that answers this request closes
     * the same line with them: the replacement's shape describes the fix, and
     * the chunk range (the reason a chunk read is suspected at all) only exists
     * on the death side.
     */
    val deadKind: String?,
    val deadItag: String?,
    val deadChunkOffsetBytes: Long?,
    val deadChunkTotalBytes: Long?
)

/**
 * An imported KB collection: the same folder tiles the TV rail draws, sized by
 * each folder's own `tileShape`.
 */
@Composable
private fun MobileCollectionSection(
    collection: KBCollectionProfile,
    onOpenFolder: (String) -> Unit
) {
    val tiles = remember(collection) { collectionRailTiles(collection.folders) }
    if (tiles.isEmpty()) return

    MobileSection(title = collection.title.ifBlank { "Collection" }) {
        LazyRow(
            state = rememberIdleLazyListState(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(
                items = tiles,
                key = { index, tile -> collectionRailKey(index, tile) },
                contentType = { _, _ -> "collection-tile" }
            ) { _, tile ->
                // Stable per-tile click (perf spec 2026-11-22, item 4
                // remainder), read through rememberUpdatedState.
                val currentOnOpenFolder = rememberUpdatedState(onOpenFolder)
                val tileClick = remember(tile) {
                    { currentOnOpenFolder.value(tile.first) }
                }
                CollectionFolderCard(
                    folder = tile.second,
                    onClick = tileClick
                )
            }
        }
    }
}

@Composable
private fun CollectionFolderCard(folder: KBFolder, onClick: () -> Unit) {
    val width: Dp
    val height: Dp
    when (folder.tileShape?.uppercase()) {
        "POSTER" -> {
            width = 112.dp
            height = 168.dp
        }
        "SQUARE" -> {
            width = 120.dp
            height = 120.dp
        }
        else -> {
            width = 200.dp
            height = 112.dp
        }
    }

    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(KBShapeCard)
            .clickable(onClick = onClick)
            .background(KBSurface)
    ) {
        val cover = folder.coverImageUrl?.takeIf { it.isNotBlank() }
        if (cover != null) {
            AsyncImage(
                model = cover,
                contentDescription = folder.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            folder.coverEmoji?.takeIf { it.isNotBlank() }?.let { emoji ->
                Text(
                    text = emoji,
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
        // Title scrim + label, dropped together when the folder sets hideTitle
        // in the manifest - the same rule the TV tile draws by, so a collection
        // whose folders hide titles looks the same on both surfaces (and does
        // not paint a scrim over artwork it was told to leave bare).
        if (!folder.hideTitle) {
            // Batch E (fifth sweep): one remembered gradient brush per tile.
            val folderScrimBrush = remember {
                Brush.verticalGradient(
                    listOf(Color.Transparent, KBVoid.copy(alpha = 0.85f))
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(folderScrimBrush)
            )
            Text(
                text = folder.title,
                color = KBTextHi,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

/**
 * The Browse chips the viewer mirrored to Home, as one card row per kind.
 *
 * A phone used to get text pills here while the television drew artwork tiles,
 * which read as a different feature: the pill named the door, the TV card showed
 * what was behind it. These are now cards (see [BrowseShortcutCard]) fed by the
 * same resolved art the TV row reads. A long press removes the chip from Home -
 * the TV's tile menu action, and the same pref blob either way.
 */
@Composable
private fun MobileBrowseShortcutSection(
    rail: BrowseHomeRail,
    artByKey: Map<String, BrowseShortcutArt>,
    onOpen: (BrowseHomeShortcut) -> Unit,
    onLongPress: (BrowseHomeShortcut) -> Unit
) {
    if (rail.shortcuts.isEmpty()) return

    val posterSize = rememberTouchPosterSize()
    val cardWidth = landscapeTileWidth(posterSize.width)
    val cardHeight = landscapeTileHeight(posterSize.width)

    MobileSection(title = rail.title.ifBlank { "Browse" }) {
        LazyRow(
            state = rememberIdleLazyListState(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                rail.shortcuts,
                key = { it.categoryKey + ":" + it.id },
                contentType = { "shortcut" }
            ) { shortcut ->
                // Stable per-card handlers (perf spec 2026-11-22, item 4
                // remainder), read at press time.
                val currentOnOpen = rememberUpdatedState(onOpen)
                val currentOnLongPress = rememberUpdatedState(onLongPress)
                val shortcutClick = remember(shortcut) {
                    { currentOnOpen.value(shortcut) }
                }
                val shortcutLongClick = remember(shortcut) {
                    { currentOnLongPress.value(shortcut) }
                }
                BrowseShortcutCard(
                    shortcut = shortcut,
                    art = artByKey[shortcut.chipKey()],
                    width = cardWidth,
                    height = cardHeight,
                    onClick = shortcutClick,
                    onLongClick = shortcutLongClick
                )
            }
        }
    }
}

/**
 * One Browse chip, as the television draws it: a landscape card wearing the
 * category's own artwork rather than a text pill.
 *
 * The phone had a pill here - the chip's name on an accent wash - which said
 * what the door was but nothing about what was behind it, on a screen where
 * every other row is artwork. This is the touch twin of the TV's
 * `BrowseShortcutTile`: the same resolved backdrop as a dimmed base (a spotlight
 * still for a genre/decade/studio, a collection's own art), the same legibility
 * scrim, and then the brand's clearlogo - walked across its candidate list so a
 * mark that cannot be drawn falls through to the next, exactly as the TV tile
 * does - with the chip's own name standing in when the category owns no mark
 * (a genre, a tag, a decade) or every candidate turned out unusable.
 */
@Composable
private fun BrowseShortcutCard(
    shortcut: BrowseHomeShortcut,
    art: BrowseShortcutArt?,
    width: Dp,
    height: Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val logoUrls = art?.clearlogoUrls.orEmpty()
        .ifEmpty { listOfNotNull(art?.clearlogoUrl?.takeIf { it.isNotBlank() }) }
    // The index walks the candidates: a blank plate or artwork that never
    // arrives advances it, so a brand whose top mark is undrawable still shows
    // one of its own instead of an empty card.
    var logoIndex by remember(logoUrls) { mutableStateOf(0) }
    val logo = logoUrls.getOrNull(logoIndex)
    val backgroundUrl = art?.backdropUrl?.takeIf { it.isNotBlank() }
    // Batch E (fifth sweep): remembered washes for the shortcut card.
    val accentWash = remember {
        Brush.linearGradient(
            colors = listOf(
                KBAccent.copy(alpha = 0.12f),
                Color.Transparent
            )
        )
    }
    val shortcutScrimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                KBVoid.copy(alpha = 0.30f),
                KBVoid.copy(alpha = 0.90f)
            )
        )
    }

    KBCard(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = posterEdgeShape()
    ) {
        Box(
            modifier = Modifier
                .width(width)
                .height(height)
                .background(KBSurface)
                // A soft accent wash under everything, so a chip with no
                // resolved artwork is still a warm card rather than a flat
                // grey rectangle (the TV tile's own base).
                .background(accentWash)
                .then(posterBorderModifier()),
            contentAlignment = Alignment.Center
        ) {
            if (backgroundUrl != null) {
                AsyncImage(
                    model = backgroundUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        // Texture, not a thumbnail: a full-strength still under a
                        // wordmark reads as a mismatched poster.
                        .graphicsLayer { alpha = 0.42f }
                )
            }

            // Legibility scrim: the mark or the name sits on it, so a bright
            // backdrop cannot swallow either.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(shortcutScrimBrush)
            )

            if (logo == null) {
                Text(
                    text = shortcut.name.uppercase(),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                )
            } else {
                BrandMarkImage(
                    url = logo,
                    contentDescription = shortcut.name,
                    onUnusable = { logoIndex += 1 },
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(height * 0.42f)
                )
            }
        }
    }
}

/** One rail card and the rail it belongs to, for the long-press menu. */
private data class RailMenuTarget(
    val meta: MetaPreview,
    /**
     * The catalog this card came from, when it came from one.
     *
     * Null for a card on a row the app built itself (Home's "Top Picks for
     * You"), which has no catalog behind it to browse - the menu drops "Open in
     * Grid" there rather than offering a grid that could not load.
     */
    val rail: Rail? = null,
    val pinnedRail: LibraryHomeRailUi? = null
)

/**
 * One blended pick as the card model the phone navigates with. `tmdb:<id>` is
 * the id spelling every app-built TMDB row uses, so the detail route, the
 * watch badges and the hero resolve a Top Picks card like any other.
 */
private fun mobileBlendPickPreview(pick: BlendPick): MetaPreview = MetaPreview(
    id = "tmdb:${pick.tmdbId}",
    type = pick.type,
    name = pick.name,
    poster = pick.posterPath?.let { TmdbRepository.POSTER_BASE + it },
    background = pick.backdropPath?.let { TmdbRepository.BACKDROP_BASE + it },
    description = pick.overview,
    tmdbRating = pick.voteAverage
)

/**
 * The phone top bar: the wordmark, and nothing else.
 *
 * It has given up both of its old jobs. The four destinations it led to
 * (search, live TV, library, settings) are the bottom bar's items, hosted by
 * the shell so they are one tap away from every top-level screen; the profile
 * chip followed them for the same reason - the switcher is reachable from all
 * five screens there, and from nowhere on the other four while it lived here
 * (see [MobileBottomNav]). One switcher, in one place.
 */
@Composable
private fun MobileTopBar() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "KBSTREAM",
            color = KBTextHi,
            fontFamily = InterFamily,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * One billboard page: the backdrop, the clearlogo (with the shared dark-surface
 * treatment) or the title, and the short meta line. Tapping it opens the title.
 *
 * One billboard page draws exactly this - the billboard is a pager of these,
 * not a second hero design - and a page whose trailer is playing hands the
 * shared inline player in through [trailerPlayback]. The player sits OVER the
 * still, and its shutter is transparent, so until its first frame lands the
 * backdrop above is what the viewer sees (the same hand-off the phone's Detail
 * header makes). The owner still owns the stops: [onTrailerEnded] and
 * [onStopTrailer] are the caller's callbacks, exactly as `HomeHero`'s are, and
 * its two death shapes - an ordinary failure and a refused identity - are
 * [onTrailerFailed] and [onTrailerIdentityBlocked], the same pair the Detail
 * header takes.
 */
@Composable
private fun MobileHero(
    meta: Meta,
    /** Resolved year/range, status and certification from the page's TMDB detail. */
    yearRange: String? = null,
    statusLabel: String? = null,
    certification: String? = null,
    /** False until the page's resolve lands: art/title only, no copy that will replace itself. */
    settled: Boolean = true,
    backdropUrl: String?,
    logoUrl: String?,
    /**
     * The page's Ken Burns sweep (spec 2.6), or null for a still backdrop - a
     * page that is not current, and every page when system animations are off.
     */
    backdropSweep: BillboardSweep? = null,
    /**
     * 0..1 through [backdropSweep], read INSIDE the graphics layer: a read in
     * composition would recompose the page every frame of the sweep.
     */
    backdropProgress: () -> Float = { 1f },
    /** 0..1 entrance of the content block, read inside its own layer. */
    contentReveal: () -> Float = { 1f },
    /** The trailer playing over this page, or null while the still shows. */
    trailerPlayback: HeroTrailerPlayback? = null,
    trailerMuted: Boolean = true,
    /** The trailer's video id, for the watchdog line and the chunk-death record. */
    trailerVideoId: String? = null,
    onTrailerEnded: () -> Unit = {},
    onStopTrailer: () -> Unit = {},
    /**
     * The media's own clock, reported on state changes only. The death plan
     * needs the clip's length: an identical replay's skip converts its chunk
     * into media time with it, and the death line cannot say "died at 20 s of
     * 140" without it.
     */
    onTrailerProgress: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    /** Playback died mid-stream at [positionMs]: the owner plans the retry. */
    onTrailerFailed: (positionMs: Long) -> Unit = { onStopTrailer() },
    /**
     * YouTube refused the client identity. The owner's ladder decides, and its
     * answer is whether a replacement was requested - exactly as the shared
     * player asks `HomeHero`.
     */
    onTrailerIdentityBlocked: (positionMs: Long, durationMs: Long) -> Boolean =
        { _, _ -> false },
    /**
     * The page's Play / Details (and Manual mode's Trailer) pills, drawn INSIDE
     * the image under the meta line - which is the premium refresh's whole point
     * (spec 2.7): a control sitting on the art reads as part of the hero, while
     * the same control in a row under a banner reads as a toolbar bolted to one.
     * Null draws none, which is what a page that is not current passes.
     */
    actions: (@Composable () -> Unit)? = null,
    /** TV overlay reserves the pill row's height so its action block stays put. */
    reserveActionsSpace: Boolean = false,
    /**
     * A fixed frame height, for a screen that cannot size the hero by width.
     *
     * Null is the phone's own rule below (16:11 off the width). A TV Home is
     * wider than it is tall by a lot, so the same width math asks for a frame
     * taller than the viewport - see MobileBillboard's cap.
     */
    heroHeight: Dp? = null,
    /**
     * The page-step chevrons (2026-11-17, F1): left and right, drawn on the art.
     *
     * Null draws nothing, and BOTH surfaces now pass them (the TV was excluded by
     * a `heroHeight == null` conjunct until the TV spec of the same day, 2026-11-17).
     * The only rule left is "is there another page": a single-page billboard has
     * nowhere to step. A non-null lambda is the whole gate - one arrow, one guard.
     */
    onPreviousPage: (() -> Unit)? = null,
    onNextPage: (() -> Unit)? = null,
    onPillUpPressed: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var logoFailed by remember(logoUrl) { mutableStateOf(false) }
    val logo = logoUrl?.takeIf { it.isNotBlank() }

    // The chrome fade (commissioned 2026-10-30 19:59): while a trailer has this
    // page, the copy that names the title and the pills that act on it step
    // aside and let the video be the hero. Keyed on PLAYBACK, not on the
    // trailer mode, so Auto and Manual behave the same - and because ended,
    // failed and stopped all null the playback the owner passes in, that one
    // condition is also the restore path for all three.
    //
    // Not drawn here: the close mark above and the segments below stay at full
    // alpha. They are the way out of the trailer and the page's position, not
    // decoration, and a fading exit is the one thing this must not hide.
    //
    // The entrance's own 450 ms, so the two read as one motion language; read
    // INSIDE the column's layer below, so a frame of it never recomposes the
    // block it is hiding.
    val chrome by animateFloatAsState(
        targetValue = if (trailerPlayback != null) 0f else 1f,
        animationSpec = tween(
            durationMillis = BILLBOARD_CONTENT_REVEAL_MS,
            easing = FastOutSlowInEasing
        )
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (heroHeight != null) {
                    // The TV's frame: the height the Home handed down, full width,
                    // with the backdrop still ContentScale.Crop - so the art fills
                    // the frame and the 16:10 crop room becomes the sides'
                    // overflow instead of the bottom of the screen.
                    Modifier.height(heroHeight)
                } else {
                    // 16:11 (2026-11-25), which was 16:10 by spec 2.8. The
                    // billboard is the first thing on Home and it has to read as
                    // the page's subject, not a strip above the rails: on a 390dp
                    // phone 16:11 is ~268dp tall against 16:10's ~244dp, and the
                    // first rail still shows below it. The width is what the
                    // frame is sized off - full bleed, edge to edge - so this is
                    // the one number that grows it.
                    //
                    // The backdrop is still ContentScale.Crop: a 16:9 still
                    // overflows on the SIDES (~11% of width under 16:10, a little
                    // less under this frame), which is the room the Ken Burns pan
                    // sweeps in, and the art fills whatever height the frame gets.
                    Modifier.aspectRatio(16f / 11f)
                }
            )
            // THE PAGE CLIPS TO ITS OWN BOUNDS (spec 2026-11-17, F1). Every page
            // in the pager is composed with the pager's full width, so a page's
            // art that is DRAWN wider than the page is drawn over its neighbour:
            // this is the strip of the next title's art that has sat at the
            // billboard's right edge at rest. A page that is not current is held
            // at its sweep's START scale (1.04 even / 1.10 odd - the Ken Burns
            // push), centred, so it overhangs its own box by 2% / 5% of a page
            // on each side, and layout order puts the later page on top in that
            // overlap. Nothing else in the billboard path clips: the only clip is
            // the ROUNDED frame around the whole pager, which is why the sliver
            // showed on the inner edge and survived both the sweep fix and the
            // rest-offset fix - neither of them is this mechanism.
            //
            // On the page root rather than on the image, so anything a page
            // paints outside itself is contained, and before the clickable so
            // the touch target is the page's own box either way. The chevrons
            // (2dp in from the edge), the copy column, the pills, the segments
            // and the trailer's close mark are all inside the page, so none of
            // them is cut - and the current page's art still fills its frame
            // edge to edge, because the clip is at the page bounds the frame
            // already is.
            .clipToBounds()
            // Batch B4: on the TV the page root is not a focus stop; the pills
            // and chevrons are the named stops, so no invisible focus ring.
            .then(if (onPillUpPressed != null) Modifier else Modifier.clickable(onClick = onClick))
    ) {
        // The last frame THIS page painted, held as the placeholder (spec
        // 2026-11-17, F2). Coil sets the image to the request's placeholder the
        // moment a new request starts; without one that is an EMPTY frame while
        // the new art decodes, then a fade in - the black-through-fade the
        // first-entry report describes. With the previous painter as the
        // placeholder, the old art stays up until the new art is ready and is
        // then replaced outright: one direct swap, never an empty frame.
        var heldArt by remember { mutableStateOf<Painter?>(null) }
        AsyncImage(
            // Keyed on the art URL alone (F3): the settle burst rewrites this
            // page's meta several times, and keying on it rebuilt the request -
            // and its empty frame - for an image that had not changed at all.
            //
            // The size is: without it Coil decodes the source at its own
            // resolution (a 1920- or 3840-wide backdrop) for a frame that is
            // ~358dp wide. 1280x800 covers this 16:11 frame (a taller crop than
            // 16:10 asks for, off the same 16:9 source) and still covers a 3x
            // phone - the same handful of megabytes, asked for once.
            model = remember(backdropUrl) {
                ImageRequest.Builder(context)
                    .data(backdropUrl)
                    // Coil's own size type, spelled in full: this file's `Size`
                    // is the geometry one, which the sweep's drawRect already
                    // imports and which a second import of the same name cannot
                    // share a file with.
                    .size(coil3.size.Size(1280, 800))
                    // No crossfade (F2): Coil's fade blends from the PLACEHOLDER,
                    // not from the previous image, so on a swap it fades in over
                    // the empty frame above. The hold is the placeholder.
                    .build()
            },
            placeholder = heldArt,
            // A new art that FAILS keeps the last good frame too, for the same
            // reason B4 borrows at all: a hero showing the previous image is
            // better than a black one, and the failure is the paste's to report.
            error = heldArt,
            onSuccess = { state -> heldArt = state.painter },
            contentDescription = meta.name,
            contentScale = ContentScale.Crop,
            // The sweep is a graphics layer on the IMAGE only: a scale and a
            // translation are not layout, so the pager never re-measures and
            // the scrim, the clearlogo and the copy above it stay put.
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sweep = backdropSweep ?: return@graphicsLayer
                    val fraction = backdropProgress().coerceIn(0f, 1f)
                    val scale = sweep.startScale +
                        (sweep.endScale - sweep.startScale) * fraction
                    scaleX = scale
                    scaleY = scale
                    // A fraction of the image's own width, so the pan is the
                    // same move on a 360dp phone and a tablet.
                    translationX = (
                        sweep.startPanFraction +
                            (sweep.endPanFraction - sweep.startPanFraction) * fraction
                        ) * size.width
                }
        )
        // The shared hero-trailer stack, over the still. A trailer that fails to
        // resolve never reaches here at all (the owner keeps the backdrop and
        // shows no error UI): a failure DURING playback is what calls back, and
        // the owner answers it the same way, by dropping to the still.
        if (trailerPlayback != null) {
            HeroInlineTrailerPlayer(
                source = trailerPlayback.source,
                muted = trailerMuted,
                startPositionMs = trailerPlayback.startPositionMs,
                // Joins this mount's watchdog line to the death line the owner
                // writes for the same key.
                videoId = trailerVideoId,
                onProgress = onTrailerProgress,
                onEnded = onTrailerEnded,
                onFailed = onTrailerFailed,
                onIdentityBlocked = onTrailerIdentityBlocked,
                modifier = Modifier.fillMaxSize()
            )
        }
        val heroScrimBrush = remember {
            Brush.verticalGradient(
                listOf(
                    Color.Transparent,
                    // Lighter than the pre-refresh stops (0.45 / 0.94):
                    // the pills and the segments now live ON this scrim,
                    // and the heavier one was darkening the art to buy
                    // legibility for copy that has since left the page.
                    //
                    // Lightened again for the dim billboard trailer:
                    // the middle drops to 0.18 and the bottom stop to
                    // 0.65. The bottom does NOT go transparent and does
                    // NOT go light -- that edge is what melts the
                    // billboard into the rails below, so it stays a
                    // dark ramp, just a less black one. The pills and
                    // segments carry their own backgrounds on top of
                    // it, so their contrast is not this stop's job.
                    KBVoid.copy(alpha = 0.18f),
                    KBVoid.copy(alpha = 0.65f)
                )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(heroScrimBrush)
        )
        // The page-step chevrons (F1/F3). Mid-height at the two edges, because
        // that band is the one place the page's own content never reaches: the
        // copy, the clearlogo and the pills are the bottom block, the segments
        // run along the bottom edge, and the trailer's close mark is top-end.
        // That is how spec 2.7's collision is designed out rather than avoided -
        // the arrows cannot sit on a clearlogo that never leaves the bottom.
        //
        // After the scrim and before the copy column, so the pills and the meta
        // stay above them in z-order if a very tall clearlogo ever reaches up.
        if (onPreviousPage != null) {
            BillboardPageChevron(
                forward = false,
                onClick = onPreviousPage,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 2.dp)
            )
        }
        if (onNextPage != null) {
            BillboardPageChevron(
                forward = true,
                onClick = onNextPage,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 2.dp)
            )
        }
        // A playing trailer needs a way out that is not "press Trailer again":
        // the page is a video surface, so a close mark on it is the affordance
        // a thumb looks for (the same one the phone's Detail header draws).
        if (trailerPlayback != null) {
            IconButton(
                onClick = onStopTrailer,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.detail_stop_trailer_2),
                    tint = KBTextHi
                )
            }
        }
        Column(
            // The content entrance (spec 2.6): the block fades in and rises on
            // page settle, once per page entry. A layer rather than a
            // recomposed offset, so the rise costs nothing per frame.
            modifier = Modifier
                .align(Alignment.BottomStart)
                // 40dp at the bottom clears the segments overlay drawn below (a
                // 24dp touch row + 10dp of overlay inset + 6dp of gap), so the
                // pills and the bar can never sit on each other.
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 40.dp)
                .graphicsLayer {
                    val reveal = contentReveal().coerceIn(0f, 1f)
                    // One layer carries both: the reveal says how far into the
                    // page this is, the chrome fade says whether the page's
                    // copy belongs on screen at all. Multiplied rather than
                    // sequenced, so a trailer that starts mid-entrance does
                    // not snap either half.
                    alpha = reveal * chrome
                    translationY = (1f - reveal) * BILLBOARD_CONTENT_RISE_DP.dp.toPx()
                },
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (settled && logo != null && !logoFailed) {
                // The wordmark is sized for the SURFACE, not for the phone
                // (2026-11-17, F1). 40dp was right on the phone's 358dp frame -
                // the mark can span most of its width - but the same box sat on
                // the TV's 928dp frame at under a quarter of it, and under half
                // the TV hero's own logo: "real small", on the same titles. The
                // TV box is the hero's box, so the mark on the billboard and the
                // mark on the hero read as one size, one alignment, one fit.
                //
                // [heroHeight] is the same flag the rest of this page uses to
                // tell the TV's fixed frame from the phone's width-derived one.
                BrandMarkImage(
                    url = logo,
                    contentDescription = meta.name,
                    onUnusable = { logoFailed = true },
                    modifier = if (heroHeight != null) {
                        Modifier
                            .height(HeroLogoHeight)
                            .widthIn(max = HeroLogoWidth)
                    } else {
                        // Raised with the frame (2026-11-25): a 40dp mark in a
                        // 268dp-tall billboard reads small, and the wordmark is
                        // the page's only branding above the meta line. Still
                        // well under the TV box (HeroLogoHeight 82dp), so the
                        // two surfaces keep their own scale.
                        Modifier
                            .height(48.dp)
                            .widthIn(max = 260.dp)
                    }
                )
            } else {
                Text(
                    text = meta.name,
                    color = KBTextHi,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (settled) {
                if (heroHeight != null) {
                    // TV billboard (Batch B1): one line fits its 324dp column.
                    Text(
                        text = heroMetaLine(meta, yearRange, statusLabel, certification),
                        color = KBTextHi,
                        style = com.kennyb1201.kbstream.ui.theme.KBType.heroMetaSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                } else {
                    val heroMeta = heroMetaLines(meta, yearRange, statusLabel, certification)
                    // Two lines on the phone billboard (Batch B): identity line +
                    // facts line, always both reserved so title/pills never jump.
                    // The +16dp (two 16sp line heights) is the measured budget.
                    Column {
                        Text(
                            text = heroMeta.line1.ifBlank { " " },
                            color = if (heroMeta.line1.isBlank()) Color.Transparent else KBTextHi,
                            style = com.kennyb1201.kbstream.ui.theme.KBType.heroMetaSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                        Text(
                            text = heroMeta.line2.ifBlank { " " },
                            color = if (heroMeta.line2.isBlank()) Color.Transparent else KBTextHi,
                            style = com.kennyb1201.kbstream.ui.theme.KBType.heroMetaSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
            // The two-line description is GONE (spec 2.7): Details is one tap
            // away, and a gray block of plot above the pills was the densest,
            // most dated thing on the page.
            actions?.let { pills ->
                Row(
                    // 8dp under the meta line: the column's own 4dp gap plus 4.
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pills()
                }
            }
            if (reserveActionsSpace) {
                // 42dp pill + 4dp top padding: the TV overlay draws the pills in
                // the same place, so the title/meta above do not move down.
                Spacer(modifier = Modifier.height(46.dp))
            }
        }
    }
}

/**
 * The render line's word for what the hero is drawing (spec 2026-11-17, F4).
 *
 * Shared with the `art` line so the two can never disagree about one frame:
 * the page's own backdrop, its own fallback art (a poster/background), a
 * BORROWED image (B4), or nothing at all. `no-page` is the render line's own
 * case - there is no page to draw - and the art line is not written for it.
 */
private fun billboardArtSource(page: BillboardPage?, heroArt: String?): String = when {
    page == null -> "no-page"
    !page.backdropUrl.isNullOrBlank() -> "backdrop"
    billboardPageArt(page) != null -> "own-art"
    heroArt != null -> "borrowed"
    else -> "none"
}

/**
 * The phone Home billboard: the hero slot as a pager of up to twenty titles.
 *
 * "Mobile billboard" = the film-strip hero every streaming app opens on. It is
 * the SAME [MobileHero] presentation per page (backdrop, clearlogo or title,
 * meta line, tap to open), framed as a rounded card on the page's own
 * background, with a Play and a Details pill ON the art and a segmented
 * progress bar along its bottom edge - and it advances on its own unless the
 * viewer is touching it, the app is in the background, or a trailer is holding
 * the page.
 *
 * No chevrons and no "N of M" line (spec 2.7): on a phone the chevrons sat on
 * the artwork and collided with the clearlogo, and the two ways a thumb actually
 * navigates - the swipe and the segments - were always enough. The count moved
 * to the segments row's semantics, which is where a screen reader needs it and
 * a sighted viewer does not (the fill says where the pager is).
 *
 * Every motion rule is a state the effect KEYS on, not a flag checked inside a
 * long-lived timer: a swipe, a segment press and an auto-advance all end in a
 * new `currentPage`, which cancels the pending hold and re-arms it from the
 * page that just became current. That is also why the timer needs no manual
 * "restart" anywhere.
 *
 * The trailer is the app's one hero-trailer stack (see [HeroInlineTrailerPlayer]
 * and TrailerPlayerLauncher), honouring the billboard's own delay and mute prefs
 * (spec 2026-12-17); this composable only decides WHEN a page may play one (its
 * trailer mode). Off by default, because a page that swaps itself every few
 * seconds is a bad place to start video nobody asked for. AUTO is the whole
 * autoplay decision: no hero or Detail autoplay switch gates it. Manual mode's
 * Trailer pill is unaffected - that press is the ask.
 */
@Composable
internal fun MobileBillboard(
    pages: List<BillboardPage>,
    cycleMs: Long,
    trailerMode: BillboardTrailerMode,
    trailerDelayMs: Long,
    trailerMuted: Boolean,
    /**
     * Whether a SCROLL is in flight over the surface the hero sits in (spec
     * 2026-11-14, F4).
     *
     * A lambda rather than a Boolean on purpose: the state read has to happen
     * inside THIS composable's scope. Read at the call site, every scroll start
     * and stop would recompose the whole Home list to hand one flag down; read
     * here, it recomposes the billboard - which is the thing that has to pause.
     *
     * The sweep is a 1280x720 bitmap scaled to fill the hero and re-transformed
     * every frame, so it is GPU fill-rate while it runs - and on a 4K output that
     * is four times the pixels of 1080p. A viewer scrolling the rails past it is
     * not watching this, so it holds still until the scroll settles. The 10s
     * duration is unchanged.
     */
    scrollHeld: () -> Boolean = { false },
    /**
     * A fixed hero height, for the TV Home.
     *
     * The phone sizes the frame by width (16:11), which on a television asks
     * for more height than the viewport has and leaves the rails nothing: the
     * hero is the whole screen and the rail list is composed with a zero
     * viewport, so the D-pad has nowhere to go and nothing can reach the top
     * bar. A TV Home passes a viewport fraction here instead; null keeps the
     * phone's own math untouched.
     */
    heroHeight: Dp? = null,
    /**
     * Where focus lands when the billboard is the first thing on screen.
     *
     * The pills below are the billboard's only controls, so the TV Home points
     * this at the Play pill and parks focus there on entry - without it nothing
     * in the layout holds focus after the rails were given a viewport, and the
     * D-pad has no starting point.
     */
    firstPillFocusRequester: FocusRequester? = null,
    /**
     * Whether the auto-advance holds still while one of the hero's pills holds
     * focus.
     *
     * True was the TV hero's rule (F5, 2026-11-15): the pills are a D-pad stop,
     * and a page change under the viewer's Left/Right replaced the very node they
     * were stepping onto.
     *
     * The phone passed FALSE first (Kenny, 2026-11-17: "Let it cycle under focus
     * too"), and the TV followed (2026-11-30): the hero is on screen only while
     * focus is on it, so holding the cycle under the focused pills meant the
     * page could never be seen advancing. A focused pill is a viewer looking at
     * THIS page, not a reason to stop showing the others - and F5's fight is
     * answered rather than avoided: a pill's press resolves against the page in
     * front when it is pressed (see [billboardPressPage]), and a page change
     * under a focused pill hands focus to the equivalent pill of the new page.
     * The two behaviours share one flag on purpose: a surface that lets the page
     * move under the pills is exactly a surface that has to move the focus with
     * it.
     *
     * The default stays true: it is the hold's own mechanism, and a surface that
     * has not opted out keeps it.
     */
    holdCycleWhilePillsFocused: Boolean = true,
    /**
     * TV-only fixed control overlay (2026-12-25).
     *
     * When true, the pills and chevrons live ONCE on the billboard frame instead
     * of inside the current page. The focused node therefore survives every
     * auto-advance, swipe and wrap without any page-turn handoff. The phone keeps
     * the original per-page wiring (default false), so touch, swipe, segments and
     * pill taps are unchanged.
     */
    overlayControls: Boolean = false,
    /** Reports whether a billboard turn is in flight, so CW can stand down. */
    onTurnActiveChange: (Boolean) -> Unit = {},
    /**
     * True while ANOTHER surface owns the pooled player (Spotlight's expanded
     * card).
     *
     * The billboard then stops whatever it is playing through its own stop path
     * (the page-change / ON_PAUSE one), so its surface renders the still instead
     * of a video with no player behind it, and it starts nothing new until the
     * flag lifts. That handoff is a deliberate CUT, not a death: nothing is
     * recorded and no source is poisoned.
     */
    trailerSuppressed: Boolean = false,
    /**
     * Reports whether THIS surface currently has a trailer playing.
     *
     * The TV Home holds its idle overlay off while any surface plays, and the
     * billboard is one of those surfaces: without this the flag stayed false in
     * Spotlight and the overlay armed over a playing trailer. (The phone passes
     * nothing; it has no such overlay.)
     */
    onTrailerPlayingChange: (Boolean) -> Unit = {},
    /**
     * Reports whether one of the hero's own pills holds focus (F4/F5).
     *
     * Three things depend on it. The entry claim only counts as LANDED when focus
     * is observed here, not when `requestFocus()` returned true (F4). The
     * billboard holds its page still while it is true (F5): Left/Right move
     * between Play, Details and Trailer, and a cycle that advanced under them
     * replaced the focused pill mid-traversal. And on the D-pad surface the
     * sweep's pause reads it the other way (2026-11-25): focus AWAY from the
     * pills is the viewer on the rails, so the pan holds until they come back.
     */
    onPillFocusChange: (Boolean) -> Unit = {},
    /**
     * UP from a focused pill (F6) - the TV Home opens the top bar from here.
     *
     * Null on the phone, which has no top bar and no D-pad: the pills stay plain
     * focusables there and no key is intercepted.
     */
    onPillUpPressed: (() -> Unit)? = null,
    onPlay: (BillboardPage) -> Unit,
    onDetails: (BillboardPage) -> Unit,
    /**
     * Warms the NEXT page's art at the size this surface draws (spec 2026-11-18,
     * Billboard Warm F2).
     *
     * Called on every settled page - a cycle tick, a swipe, a chevron or a
     * segment press all arrive here, because all of them move
     * `pagerState.settledPage`. The URL handed over is the page's RESOLVED
     * backdrop, so a page still resolving hands over null and nothing is warmed
     * (see `HomeViewModel.warmBillboardArt`).
     *
     * A callback rather than the view model itself: this composable is drawn by
     * both surfaces, and the TV one already carries its own view model - the
     * same shape every other side effect on this surface takes.
     */
    onWarmNextPageArt: (String?) -> Unit = {},
    /** Asks the ViewModel to resolve this page next (spec 2026-12-17, F3.2). */
    onPrioritizePage: (String) -> Unit = {}
) {
    // Walk diagnostics: counted before the empty return, so a billboard with no
    // pages is still a billboard that ran (see ComposeChurn).
    ComposeChurn.note("billboard")
    if (pages.isEmpty()) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A fresh composition opens on a random page.
    //
    // The pool itself only changes when the feed's membership does - once a day,
    // on trending-day - so without this, two Home visits in one morning open on
    // the same title and swipe through the same sequence. This is the within-day
    // variety; the cycle ORDER stays the dealt order, so swiping never jumps.
    // Remembered, so an ordinary recomposition of this same composition does not
    // move the pager out from under the viewer.
    val billboardStartPage = remember { Random.nextInt(pages.size) }
    val pagerState = rememberPagerState(
        initialPage = billboardStartPage,
        pageCount = { pages.size }
    )

    // The pager tells the resolve which page matters now (F3.2): the page in
    // front if it is still resolving, else the next unsettled page around the
    // ring, so it pre-resolves during the current dwell.
    LaunchedEffect(pages, pagerState.currentPage) {
        val current = pagerState.currentPage.coerceIn(0, pages.lastIndex)
        val target = pages.getOrNull(current)?.takeIf { !it.settled }
            ?: (1 until pages.size)
                .map { step -> pages.getOrNull((current + step) % pages.size) }
                .firstOrNull { page -> page != null && !page.settled }
        if (target != null) onPrioritizePage(target.key)
    }

    // ── A page at rest fills the frame (spec 2026-11-17) ──────────────────
    //
    // Field, phone 0.9.363 on a Moto G 2025: a strip of the NEXT title's art at
    // the right edge of the billboard, on a page "there sitting still". Not the
    // sweep - dcb79b703 already covers both edges, and the phone's 16:9 art
    // overscans 5.5% on top of the sweep's floor - but the PAGER resting
    // off-centre, so the viewport sits at [0.03W, 1.03W] and the neighbour is
    // inside the frame by that much at rest. The TV photos showed the same strip
    // on the same code.
    //
    // The cause was NOT established from reading, and the spec is explicit about
    // that: the state and the scope are remembered and stable, every programmatic
    // move targets a page, and a cancelled or short-settling spring was checked
    // and is not it. So this targets the OBSERVABLE rather than a guess - at rest
    // the offset is zero, and if it ever isn't, it is put back.
    //
    // `requestScrollToPage`, not `scrollToPage`/`animateScrollToPage`: it snaps on
    // the next remeasure WITHOUT opening a scroll session, so `isScrollInProgress`
    // never flips (F2). That matters - the cycle effect's flow below is keyed on
    // (settledPage, isScrollInProgress), so a scroll session here would emit
    // (page, false) on both sides of the snap and re-arm the page timer from the
    // correction. Verified by that flow being untouched below: only a page change
    // or a real gesture reaches it.
    //
    // The observer cannot fight a gesture either: `isScrollInProgress` is true for
    // a drag AND for an animation, so only a genuine rest is ever corrected, and
    // F3's "never during" is the same line of code.
    //
    // `snapshotFlow` only emits when the pair CHANGES, so a correction that works
    // (offset back to 0) cannot loop: the value it lands on is the one it already
    // saw. A pager that could not be corrected re-emits only if the offset moves
    // again, which is the next real event, not a spin.
    LaunchedEffect(pagerState) {
        snapshotFlow {
            pagerState.currentPageOffsetFraction to pagerState.isScrollInProgress
        }.collect { (_, scrolling) ->
            if (scrolling) return@collect
            val offset = pagerState.currentPageOffsetFraction
            SpotlightDiagTrace.billboardRest(
                page = pagerState.currentPage,
                offset = offset,
                corrected = false
            )
            if (!billboardRestOffCenter(offset)) return@collect
            pagerState.requestScrollToPage(pagerState.currentPage)
            SpotlightDiagTrace.billboardRest(
                page = pagerState.currentPage,
                offset = offset,
                corrected = true
            )
        }
    }

    // The same correction as a call (F3): the observer above is the backstop for
    // whatever produced the offset, this is the guarantee that every move this
    // file makes - a cycle tick, a chevron step, a segment press - has been
    // checked once its animation has finished. Never called while one is in
    // flight: it is sequenced AFTER `animateScrollToPage` inside the same
    // coroutine, which is exactly "after it completes, never during it".
    val settleRestOffset: suspend () -> Unit = {
        val offset = pagerState.currentPageOffsetFraction
        if (billboardRestOffCenter(offset)) {
            pagerState.requestScrollToPage(pagerState.currentPage)
            SpotlightDiagTrace.billboardRest(
                page = pagerState.currentPage,
                offset = offset,
                corrected = true
            )
        }
    }

    val currentPage = pages.getOrNull(pagerState.currentPage)

    // ── The art a page draws, held still (spec 2026-11-17, F1/F3) ────────
    //
    // The first entry settles the pool in a burst, and every settle rebuilds
    // `pages`. The borrowed fallback is chosen from that live list, so it MOVED
    // under a page that was already showing - each move a new URL, a new image
    // request, a flash. This is the hold: the first art each page showed,
    // sticky per page and per deal (a new deal is a new page-key list, and a
    // fresh map with it).
    val heldHeroArt =
        remember(pages.map { page -> page.key }) { mutableStateMapOf<String, String>() }

    // What a page draws: its own art the moment one exists, else the art it was
    // held at, else - on the very first frame, before anything is held - the
    // live fallback. See billboardStickyHeroArt.
    fun heroArtFor(page: BillboardPage, index: Int): String? =
        billboardStickyHeroArt(
            ownArt = billboardPageArt(page),
            heldArt = heldHeroArt[page.key],
            liveFallback = billboardHeroArt(pages, index)
        )

    val currentHeroArt = currentPage?.let { page ->
        heroArtFor(page, pagerState.currentPage)
    }

    // What the render actually has in front of it (spec 2026-11-12, follow-up
    // F1): the page the pager is on, whether that page has art of its own, and
    // the settled tally. Written in a SideEffect so it never writes into a
    // composition - and it is the half of the render line the Home's list half
    // cannot see.
    SideEffect {
        val page = currentPage
        val artSource = billboardArtSource(page, currentHeroArt)
        SpotlightDiagTrace.billboardRenderHero(
            composed = true,
            gate = null,
            pageKey = page?.key,
            art = artSource,
            settled = pages.count { it.settled },
            total = pages.size
        )
        // F4 (2026-11-17): the art line, one step further than the render `art=`
        // field - the same source vocabulary, plus how many times that page's
        // image has SWAPPED this session. A first entry has to read at most one
        // swap per page; the old bug read several in the first second.
        if (page != null) {
            SpotlightDiagTrace.billboardHeroArt(
                page = pagerState.currentPage,
                source = artSource,
                url = currentHeroArt
            )
        }
        val nextPage = pages.getOrNull((pagerState.currentPage + 1) % pages.size)
        SpotlightDiagTrace.billboardCycle(
            storedMs = AppPreferences.getHomeBillboardCycleMs(context),
            heldMs = cycleMs,
            page = pagerState.currentPage,
            total = pages.size,
            settled = pages.count { it.settled },
            nextSettled = nextPage?.settled == true
        )
    }

    // "Remove animations" (system animator duration scale 0): the house helper,
    // the same one the touch cards use. It turns OFF the sweep and the entrance
    // and leaves the progress bar showing position without motion - the
    // billboard is static, but it still advances on its hold.
    val reducedMotion = rememberReducedMotion()

    // ONE value drives the sweep and the current segment's fill: they cannot
    // drift apart, and "pause together, resume from the held fraction" is a
    // property of there being a single animation rather than two clocks that
    // have to agree. A new page resets it; a pause only stops it.
    val sweepProgress = remember { Animatable(0f) }
    val reveal = remember { Animatable(if (reducedMotion) 1f else 0f) }

    // The trailer on the CURRENT page, or null for the still. [playbackPageKey]
    // is the page that owns it - and it is set as soon as a trailer is ASKED
    // for, not when its source resolves, so a resolve that lands after the
    // viewer swiped away can tell it is late and drop its own result.
    var playback by remember { mutableStateOf<HeroTrailerPlayback?>(null) }
    var playbackPageKey by remember { mutableStateOf<String?>(null) }
    // The source that is mounted, kept past its own teardown: onEnded() runs
    // BEFORE onFailed()/onIdentityBlocked(), so by the time a death is planned
    // the playback that died is gone from state - and its shape (adaptive or
    // muxed, the signed URL's `clen`) is what the retry plan needs.
    var trailerMountedSource by remember { mutableStateOf<PlayableSource?>(null) }

    // The retry ladder (HeroTrailerRetryPlan), page-scoped like everything else
    // the billboard holds about a trailer: leaving a page starts the next one
    // clean, exactly as the phone's Detail hero does when its title changes.
    // This surface used to answer a death by dropping the still and letting
    // autoplay re-sign the SAME class from position 0 - the shape the
    // persistent-death work removed everywhere else (see heroTrailerRetryPlan).
    val ladderPageKey = pages.getOrNull(pagerState.currentPage)?.key
    var trailerExcludedClients by remember(ladderPageKey) {
        mutableStateOf<Set<String>>(emptySet())
    }
    var trailerIdenticalReplays by remember(ladderPageKey) { mutableIntStateOf(0) }
    var trailerResumeAttempts by remember(ladderPageKey) { mutableIntStateOf(0) }
    // The retry a death asked for, held until the resolve that answers it
    // COMPLETES: the record carries the exclusions and the start position that
    // belong to it.
    var trailerPendingRetry by remember(ladderPageKey) {
        mutableStateOf<BillboardTrailerRetry?>(null)
    }
    // Deaths ask for their replacement through a REQUEST counter, never a direct
    // call: the player reports a death in two callbacks (onEnded, then
    // onFailed/onIdentityBlocked), so a start issued from the first would be
    // torn down by the stop in the second.
    var trailerRetryRequest by remember(ladderPageKey) { mutableIntStateOf(0) }
    // The clip's own length, from the player: the ordinary failure callback
    // reports only a position, and the identical replay's skip needs the length
    // to turn its chunk into media time.
    var trailerDurationMs by remember(ladderPageKey) { mutableLongStateOf(0L) }

    var backgrounded by remember { mutableStateOf(false) }

    // Whether one of the hero's OWN pills holds focus (F5). Written by the pill
    // row's focus observer below and read by the hold, which must not change the
    // page under it. On the D-pad surface it also holds the SWEEP now (2026-11-25,
    // F1): focus on a rail card or in the top bar is the viewer walking away from
    // the billboard, and the sweep must not spend frames behind them. The phone's
    // pills never take focus on touch, so the sweep's input is gated to the
    // surface that has a D-pad - see `sweepHoldsForFocus` below.
    var pillsFocused by remember { mutableStateOf(false) }
    // WHICH pill the hand is on (F2, 2026-11-17), and the requesters that can put
    // it back after a page change. A caller-supplied entry requester (the TV) is
    // the Play pill's own - one node cannot carry two - so it IS the Play
    // requester here rather than a second one beside it.
    var focusedPill by remember { mutableStateOf<BillboardPill?>(null) }
    val internalPlayPillRequester = remember { FocusRequester() }
    val playPillRequester = firstPillFocusRequester ?: internalPlayPillRequester
    val detailsPillRequester = remember { FocusRequester() }
    val trailerPillRequester = remember { FocusRequester() }
    // The hold, as the cycle effect keys and returns on it: constant false on a
    // surface that cycles under the pills (both of them now), so focus changes
    // there never re-enter or re-arm the timer (F1).
    val pillsHoldCycle = holdCycleWhilePillsFocused && pillsFocused
    // 2026-12-25: the TV overlay keeps the focused node alive across turns, so
    // there is no page-turn focus handoff, no grace-clear and no claim re-arm on
    // a normal turn. One HOME_FOCUS line per page change records the survival.
    val turnActive = pagerState.isScrollInProgress ||
        pagerState.currentPage != pagerState.settledPage
    LaunchedEffect(turnActive) {
        onTurnActiveChange(turnActive)
    }
    LaunchedEffect(pagerState.settledPage) {
        val held = if (!pillsFocused) {
            "none"
        } else {
            focusedPill?.name?.lowercase() ?: "group"
        }
        Log.i(
            "HOME_FOCUS",
            "billboard turn page=${pagerState.settledPage + 1}/${pages.size} " +
                "overlay=${if (overlayControls) "on" else "off"} " +
                "handoff=${if (overlayControls) "overlay-survives" else "per-page"} " +
                "focus=$held"
        )
    }

    fun stopTrailer() {
        playback = null
        // Deliberately NOT nulled here for the "still resolving" case: this is
        // the stop, so any resolve still in flight is stale by definition.
        playbackPageKey = null
        TrailerPlayerPool.releaseForReuse()
    }

    fun startTrailer(index: Int) {
        // Another surface owns the player: nothing starts here (see the flag's
        // doc - the viewer's mode comes back when the card collapses).
        if (trailerSuppressed) return
        val page = pages.getOrNull(index) ?: return
        val key = page.trailerKey?.takeIf { it.isNotBlank() } ?: return
        val ownerKey = page.key
        playbackPageKey = ownerKey
        // SNAPSHOT the retry this run answers; its exclusions and its start
        // position belong together, and it is cleared only by this resolve's
        // own outcome.
        val pending = trailerPendingRetry
        scope.launch {
            val result = TrailerPlayerLauncher.resolvePlayableUrl(
                key,
                excludeClients = pending?.excludedClients ?: emptySet(),
                imdbId = page.imdbId,
                tmdbId = page.tmdbId,
                type = page.preview.type
            )
            result.onSuccess { source ->
                if (playbackPageKey != ownerKey) return@onSuccess
                if (pages.getOrNull(pagerState.currentPage)?.key != ownerKey) return@onSuccess
                trailerPendingRetry = null
                trailerMountedSource = source
                if (pending != null) {
                    // The retry's outcome, in the trace's closed vocabulary: the
                    // replacement resolved, signed by <client>.
                    PoTokenTrace.recordTrailerDeath(
                        videoId = key,
                        client = pending.deadClient,
                        // The dying mount's facts, not this replacement's.
                        kind = pending.deadKind,
                        positionMs = pending.deathPositionMs,
                        durationMs = pending.durationMs,
                        resume = "client " +
                            (TrailerPlayerLauncher.signingClient(key)
                                ?: "unknown") + " ok",
                        itag = pending.deadItag,
                        attempt = pending.attempt,
                        change = pending.change,
                        chunkOffsetBytes = pending.deadChunkOffsetBytes,
                        chunkTotalBytes = pending.deadChunkTotalBytes
                    )
                }
                playback = HeroTrailerPlayback(
                    source = source,
                    startPositionMs = pending?.resumeAtMs ?: 0L
                )
            }
            result.onFailure { error ->
                // Silent ON SCREEN: the page keeps its backdrop, with no banner
                // and no retry UI. Not silent in the log - a trailer that never
                // mounts has to be findable in a capture, which is what the
                // fullscreen owners already do for the same failure.
                Log.w(TAG, "Billboard trailer key=$key failed to resolve", error)
                if (playbackPageKey == ownerKey) playbackPageKey = null
                if (pending != null) {
                    trailerPendingRetry = null
                    // Only a WALKED ladder whose remaining clients all failed
                    // is a verdict; a first attempt that found nothing is an
                    // ordinary failure and stays re-armable - and a HOLD is not
                    // a verdict at all (a cold mint, not a refused client), so it
                    // must stay re-armable too.
                    if (error is TokenlessHoldException) {
                        Log.w(
                            TAG,
                            "Billboard trailer key=$key held without a source to " +
                                "mount; leaving it re-armable " +
                                "(excluded=${pending.excludedClients.sorted()})"
                        )
                    } else if (heroTrailerResolveFailurePoisons(pending.excludedClients, error)) {
                        TrailerPlayerLauncher.markIdentityBlocked(key)
                    }
                }
            }
        }
    }

    /**
     * Plans and starts the retry a death is owed, or declines it.
     *
     * Both failure shapes come through here - an ordinary mid-stream error
     * (`onFailed`, which knows only the position) and a googlevideo 403 the
     * classifier calls a refused identity (`onIdentityBlocked`, which also knows
     * the duration) - through the same changed-class-first plan the phone's
     * Detail hero uses: a class that has died is never offered again, a
     * replacement resumes at the death, an identical replay resumes PAST it, and
     * `MAX_IDENTICAL_REPLAYS` bounds the replay. Returning false is "leave the
     * still up".
     *
     * The death line is written FIRST, before anything that can fail: a capture
     * has to keep the fact even when the request it describes never reaches a
     * resolve.
     */
    fun requestTrailerRetry(
        positionMs: Long,
        durationMs: Long,
        identity: Boolean = false
    ): Boolean {
        val page = pages.getOrNull(pagerState.currentPage) ?: return false
        val key = page.trailerKey?.takeIf { it.isNotBlank() } ?: return false
        // The refusal path knows the duration; the ordinary one is told it by
        // the player's own clock (see onTrailerProgress).
        val length = if (durationMs > 0L) durationMs else trailerDurationMs
        val dead = TrailerPlayerLauncher.signingClient(key)
        // The dying mount's own facts, read BEFORE anything can return: the
        // first write below quotes them and the retry carries them to the
        // overwrite that answers it (see BillboardTrailerRetry).
        val chunk = PoTokenTrace.chunkDeathFor(key)
        val source = trailerMountedSource
        val signedUrl = source?.signedUrl()
        val streamBytes = chunk?.totalBytes
            ?: signedUrl?.let { googlevideoBytes(it) }
        // The refusal path names the resolve's kind (the TV hero's vocabulary);
        // the ordinary one the dead source's.
        val deadKind = if (identity) PoTokenTrace.resolveKind() else source?.deathKind()
        val deadItag = signedUrl?.let { googlevideoItag(it) }
        // An IDENTITY refusal takes the ladder's own verdict before the plan's:
        // it is the one event whose exhaustion has to BLOCK the video, and the
        // one whose death line names the resolve's kind rather than the dead
        // source's (the same vocabulary the TV hero records).
        if (identity) {
            val refusal = heroTrailerIdentityRefusal(
                deadClient = TrailerPlayerLauncher.cachedSigningClient(key),
                excludedClients = trailerExcludedClients,
                resumeAttempts = trailerResumeAttempts
            )
            if (refusal.exhausted) {
                trailerPendingRetry = null
                PoTokenTrace.recordTrailerDeath(
                    videoId = key,
                    client = dead,
                    kind = deadKind,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    resume = "client " + (dead ?: "unknown") + " died",
                    // Terminal (the video is blocked below), and the one write
                    // that used to name neither the format nor the range.
                    itag = deadItag,
                    chunkOffsetBytes = chunk?.offsetBytes,
                    chunkTotalBytes = streamBytes
                )
                TrailerPlayerLauncher.markIdentityBlocked(key)
                Log.w(
                    TAG,
                    "Billboard trailer key=$key: identity ladder exhausted " +
                        "(excluded=${refusal.excludedClients.sorted()} " +
                        "attempts=$trailerResumeAttempts); blocked for this session"
                )
                return false
            }
        }
        val plan = heroTrailerRetryPlan(
            positionMs = positionMs,
            durationMs = length,
            deadClient = TrailerPlayerLauncher.cachedSigningClient(key),
            excludedClients = trailerExcludedClients,
            identicalReplays = trailerIdenticalReplays,
            resumeAttempts = trailerResumeAttempts,
            totalBytes = streamBytes
        )
        val attempt = trailerResumeAttempts
        val change = when {
            attempt == 0 -> "first"
            plan.changedClass ->
                "class:" + (plan.excludedClients - trailerExcludedClients).joinToString(",")

            else -> "same"
        }
        PoTokenTrace.recordTrailerDeath(
            videoId = key,
            client = dead,
            kind = deadKind,
            positionMs = positionMs,
            durationMs = length,
            resume = if (plan.verdict == HeroTrailerResumeVerdict.RESUME) {
                "pending"
            } else {
                "none: retries spent"
            },
            itag = deadItag,
            attempt = attempt,
            change = change,
            chunkOffsetBytes = chunk?.offsetBytes,
            chunkTotalBytes = streamBytes
        )
        if (plan.verdict != HeroTrailerResumeVerdict.RESUME) {
            trailerPendingRetry = null
            Log.w(
                TAG,
                "Billboard trailer key=$key: no untried client left after " +
                    "${attempt + 1} attempt(s) (excluded=${plan.excludedClients.sorted()}); " +
                    "leaving the still up"
            )
            return false
        }
        trailerExcludedClients = plan.excludedClients
        trailerResumeAttempts = attempt + 1
        if (!plan.changedClass) trailerIdenticalReplays += 1
        trailerPendingRetry = BillboardTrailerRetry(
            resumeAtMs = plan.resumeAtMs,
            excludedClients = plan.excludedClients,
            attempt = attempt + 1,
            change = change,
            deadClient = dead,
            deathPositionMs = positionMs,
            durationMs = length,
            deadKind = deadKind,
            deadItag = deadItag,
            deadChunkOffsetBytes = chunk?.offsetBytes,
            deadChunkTotalBytes = streamBytes
        )
        // The cached URL is the one that just died: drop it so the replacement
        // really re-signs. This also lifts an identity block, which the plan has
        // just decided is worth another step.
        TrailerPlayerLauncher.invalidate(key)
        Log.w(
            TAG,
            "Billboard trailer key=$key died at ${positionMs}ms; retry ${attempt + 1} " +
                "($change) resuming at ${plan.resumeAtMs}ms " +
                "excluded=${plan.excludedClients.sorted()}"
        )
        trailerRetryRequest += 1
        return true
    }

    // The requested replacement, started after the death's callbacks have all
    // run (see trailerRetryRequest).
    LaunchedEffect(trailerRetryRequest) {
        if (trailerRetryRequest == 0) return@LaunchedEffect
        startTrailer(pagerState.currentPage)
    }

    // PO-token pre-warm for the NEXT page, on settle. The billboard was the only
    // hero surface that never pre-warmed, so every one of its trailer mints ran
    // on the resolve's critical path - the shape the 0.9.23 capture shows (a
    // cold WebView spending its whole GVS budget on nothing), and the worst
    // surface for it because a page's trailer is what the dwell buys.
    //
    // Fire and forget: never awaited, never a dependency of a resolve, never
    // writing failure memory (a pre-warm warms tokens, it does not resolve).
    //
    // Honest limit: the default dwell is 6 s and the GVS budget is 6 s, so a
    // warm started at settle may not finish before the next page arms. It still
    // starts the mint earlier than turning the page would, and a completed
    // pre-warm is a cache hit at resolve time; the resolve's own re-mint covers
    // the rest (see InnerTubeExtractor.prewarmPoTokens).
    // Both pre-warms below are for a trailer that can still play, on the page
    // the viewer is still looking at. They used to fire on every settle
    // unconditionally - minting a token and, on a miss, putting the IMDb page
    // leg (a WebView on the main thread) in front of a page that could not use
    // it: trailers off, a window that suppresses them (a panel is up, the app is
    // away), or a page the viewer is about to swipe past. The auto-play arming
    // just above is gated on exactly this; the warms that feed it now are too.
    val nextPageWarm =
        trailerMode != BillboardTrailerMode.OFF &&
            !trailerSuppressed &&
            !backgrounded
    val nextPageTrailerKey = pages
        .getOrNull((pagerState.settledPage + 1) % pages.size.coerceAtLeast(1))
        ?.trailerKey
        ?.takeIf { it.isNotBlank() }
    LaunchedEffect(pagerState.settledPage, nextPageTrailerKey, nextPageWarm) {
        if (!nextPageWarm) return@LaunchedEffect
        nextPageTrailerKey?.let { key -> InnerTubeExtractor.prewarmPoTokens(key) }
    }
    // The same page's IMDb trailer, warmed on the same settle: the billboard's
    // play press is one swipe (or one hold) away, and the lookup - title page
    // included - is what should NOT be in front of it. Its own effect, so the
    // token warm above is never held behind it.
    val nextPage = pages.getOrNull((pagerState.settledPage + 1) % pages.size.coerceAtLeast(1))
    // And that page's ART, at the size this surface draws (spec 2026-11-18,
    // Billboard Warm F2): the turn is what pays the decode today, and it is a
    // full hero-size one because nothing warmed this bitmap before. Keyed on the
    // resolved url, so a page whose backdrop lands later warms then - the same
    // settle effect re-runs when the url changes, which is why it is a key.
    LaunchedEffect(pagerState.settledPage, nextPage?.backdropUrl) {
        onWarmNextPageArt(nextPage?.backdropUrl)
    }
    LaunchedEffect(pagerState.settledPage, nextPage?.imdbId, nextPage?.tmdbId, nextPageWarm) {
        if (!nextPageWarm) return@LaunchedEffect
        runCatchingCancellable {
            TrailerPlayerLauncher.prefetchImdbTrailer(
                imdbId = nextPage?.imdbId,
                tmdbId = nextPage?.tmdbId,
                type = nextPage?.preview?.type
            )
        }
    }

    // A trailer never plays over a page the viewer has left, and never over
    // another app: both are stops, and the pool is released with them.
    LaunchedEffect(pagerState.currentPage) {
        stopTrailer()
    }
    // ...and never over another surface that has taken the pooled player. The
    // mode flip alone is not a stop: an in-flight trailer kept its source and
    // its mounted surface, so the card's player re-pointed underneath it and
    // the hero showed black with its cycle frozen. This is the stop.
    LaunchedEffect(trailerSuppressed) {
        // Only a trailer that is ACTUALLY playing needs the deliberate cut. This
        // used to release the pooled player on every suppression - including the
        // Spotlight card's expand, where the hero was showing a still - and that
        // release tears down a video surface under the focused rail card. On a
        // television a surface detach is window-level churn, and the field
        // collapse of a panel ~0.5 s after it opened is the shape of focus lost
        // to nothing (spec 2026-11-12).
        if (trailerSuppressed && (playback != null || playbackPageKey != null)) stopTrailer()
    }
    // A TV Home's idle-overlay hold reads this, and it falls on dispose: a
    // trailer that ended, died or was cut must not leave the flag stuck true.
    val trailerPlayingNow = playback != null
    LaunchedEffect(trailerPlayingNow) {
        onTrailerPlayingChange(trailerPlayingNow)
    }
    DisposableEffect(Unit) {
        onDispose { onTrailerPlayingChange(false) }
    }
    // The focus report must not outlive the pills it describes (F4/F6). A hero
    // scrolled out of the list takes the pill nodes with it, and no focus event
    // fires for a node that is simply gone - a stale `true` here would make the
    // UP carve-out believe focus is already on a pill that is not composed at
    // all, so it would never ask for it.
    DisposableEffect(Unit) {
        onDispose { if (pillsFocused) onPillFocusChange(false) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        backgrounded = true
        stopTrailer()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        backgrounded = false
    }
    // Leaving Home entirely disposes the slot while the pooled player survives
    // composition; without this its audio would keep playing over the next
    // screen (the TV hero's own rule).
    DisposableEffect(Unit) {
        onDispose { TrailerPlayerPool.releaseForReuse() }
    }

    // Auto-play, on the billboard's own delay. The pending start is cancelled
    // by this effect's keys: a page change, a drag, backgrounding, or the
    // trailer ending all restart it, and nothing awaits a delay that outlived
    // the page it was armed for. AUTO is the whole autoplay decision.
    LaunchedEffect(
        pagerState.currentPage,
        pagerState.isScrollInProgress,
        trailerMode,
        trailerDelayMs,
        playback,
        playbackPageKey,
        backgrounded,
        trailerSuppressed,
        currentPage?.settled,
        currentPage?.trailerKey
    ) {
        if (trailerMode != BillboardTrailerMode.AUTO) return@LaunchedEffect
        if (trailerSuppressed) return@LaunchedEffect
        if (backgrounded || pagerState.isScrollInProgress) return@LaunchedEffect
        if (playbackPageKey != null) return@LaunchedEffect
        val page = pages.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        if (!page.settled || page.trailerKey.isNullOrBlank()) return@LaunchedEffect
        delay(trailerDelayMs)
        startTrailer(pagerState.currentPage)
    }

    // The hold. "Manual only" (0) means no auto-advance at all - the swipe and
    // the segments are then the only way page to page, which is a real option
    // rather than a hidden one. The timer is paused while the viewer's
    // finger is on the pager, while the app is backgrounded, and while a
    // trailer owns the page (including the delay before an auto-played one), so
    // a page is never swapped out from under the video.
    //
    // The pace follows the SETTLED page, not `currentPage`: `currentPage` moves
    // while a scroll is still in flight, so keying a delay on it cancelled the
    // delay - and, because the advance itself is what moved it, could cancel a
    // half-finished pager animation. A finger on the pager is the pause, and its
    // release is the re-arm whether it landed on a new page or on this one.
    val autoTrailerArmed = trailerMode == BillboardTrailerMode.AUTO &&
        !trailerSuppressed &&
        currentPage?.settled == true &&
        !currentPage?.trailerKey.isNullOrBlank()
    // The LIVE page list, for the cycle's settle gate below: the effect is keyed
    // on `pages.size`, so the list it captured at its last start is stale for a
    // page that settled in place - exactly the case the gate exists for.
    val pagesNow = rememberUpdatedState(pages)
    LaunchedEffect(
        pagerState,
        cycleMs,
        playback,
        playbackPageKey,
        backgrounded,
        pages.size,
        autoTrailerArmed,
        // Lifting the suppression re-arms the hold, so the billboard's cycle
        // restarts when the expanded card collapses instead of staying frozen
        // on the page it stopped (the landing intent, now the behaviour).
        trailerSuppressed,
        // A pill holding focus is a pause only where the caller asks for one
        // (F5's mechanism), and lifting it re-arms the delay. No surface asks any
        // more - the phone opted out on 2026-11-17 (F1), the TV on 2026-11-30 -
        // so this derived value is constant false there and a focus change never
        // re-enters or re-arms the timer.
        pillsHoldCycle
    ) {
        if (cycleMs <= 0L || pages.size <= 1) return@LaunchedEffect
        if (backgrounded || playbackPageKey != null || playback != null) {
            return@LaunchedEffect
        }
        if (autoTrailerArmed) return@LaunchedEffect
        // An expanded card holds the hero still (audit a1): suppression already
        // stopped NEW trailers, but nothing paused the cycle, so the still swept
        // on behind the panel and the viewer collapsed back onto a page the hero
        // had moved to on its own. Keyed on trailerSuppressed above, so lifting
        // it re-enters here and restarts the delay (the landing intent).
        if (trailerSuppressed) return@LaunchedEffect
        // F5's rule, kept for any caller that still asks for it: a surface with
        // this flag off has a constant-false value here, so a focused pill never
        // held it - neither the phone (F1, 2026-11-17) nor the TV (2026-11-30).
        // The press/focus answers for a cycling surface live in the pill row.
        if (pillsHoldCycle) return@LaunchedEffect
        // The dwell STARTS when the page can be seen (spec audit 2026-11-18,
        // Home L4). The flow used to carry only (page, scrolling), so the timer
        // began at the page CHANGE: a page whose detail was still resolving got
        // its dwell burned while the hero showed a placeholder, and the viewer
        // saw the title for barely a second before it cycled away. Including the
        // page's own `settled` re-emits `collectLatest` the moment the resolve
        // lands, which restarts the delay - and a page that never settles still
        // cycles on the old timer rather than stalling the hero.
        snapshotFlow {
            val page = pagerState.settledPage
            Triple(
                page,
                pagerState.isScrollInProgress,
                pagesNow.value.getOrNull(page)?.settled == true
            )
        }
            .collectLatest { (page, scrolling, _) ->
                if (scrolling) return@collectLatest
                delay(cycleMs)
                val nowPages = pagesNow.value
                if (nowPages.size <= 1) return@collectLatest
                var next = (page + 1) % nowPages.size
                if (nowPages.getOrNull(next)?.settled != true) {
                    // Hold on the current page; if the next page settles inside
                    // one extra cycle, advance there; otherwise skip past the
                    // never-settling page to the next settled one (F3.1).
                    val settledInTime = withTimeoutOrNull(cycleMs) {
                        snapshotFlow {
                            pagesNow.value.let { nowPages -> nowPages.getOrNull(next)?.settled == true }
                        }.first { it }
                    } ?: false
                    if (!settledInTime) {
                        val skipTo = (1 until nowPages.size)
                            .map { step -> (page + step) % nowPages.size }
                            .firstOrNull { index ->
                                pagesNow.value.getOrNull(index)?.settled == true
                            }
                            ?: return@collectLatest
                        next = skipTo
                    }
                }
                // Launched on the composition's scope rather than awaited here:
                // the animation makes `isScrollInProgress` true, and awaiting it
                // would let this collector cancel the very scroll it started.
                scope.launch {
                    pagerState.animateScrollToPage(next)
                    settleRestOffset()
                }
            }
    }

    // The sweep and the entrance pause with what the hold pauses with - a finger
    // on the pager, the app in the background, a trailer that owns the page (or
    // is waiting out its delay) - so the move is never playing to a screen
    // nobody is looking at, and the fill never advances under a pause.
    //
    // Two more inputs say "nobody is looking at the billboard" (2026-11-25). On
    // the D-pad surface, focus away from the pills is the viewer on the rails or
    // in the top bar: the sweep freezes mid-move there, which is the point - the
    // backdrop is a 1280x720 bitmap re-transformed every frame it runs, four
    // times the pixels of 1080p on a 4K output, and the rail walk is exactly the
    // jank being chased. And on either surface, a frame scrolled fully above the
    // viewport is not being looked at at all. Both are only INPUTS: the driver
    // below still holds the fraction it reached and resumes the rest of the same
    // fixed duration, so neither can restart or snap the move.
    //
    // The PAGE cycle's pill hold stays separate (2026-11-15): the page must not
    // change under a focused pill, and that hold is still `pillsHoldCycle` on the
    // timer. This list only decides whether the still moves.
    //
    // The focus input is gated to the surface with a D-pad: only the TV pill row
    // takes an UP out of the hero (to the top bar), and the phone's pills never
    // hold focus on touch - an ungated `!pillsFocused` would freeze the phone's
    // sweep for good. `heroHeight != null` cannot be the marker any more: above
    // Compact the phone's hero takes a fixed height too
    // (MobileAdaptiveRules.homeBillboardHeightDp, 2026-11-25).
    val sweepHoldsForFocus = onPillUpPressed != null && !pillsFocused
    // F2 (2026-11-25): whether any part of this frame is in the window. Written
    // by the frame's own position observer below; true until the first layout, so
    // a fresh composition is never frozen before the observer has run.
    var billboardOnScreen by remember { mutableStateOf(true) }
    val sweepPaused = reducedMotion ||
        backgrounded ||
        // F4: a scroll over the hero (the rail list on a TV, the page on the
        // phone) holds the sweep until it settles.
        scrollHeld() ||
        pagerState.isScrollInProgress ||
        playbackPageKey != null ||
        playback != null ||
        autoTrailerArmed ||
        // The Ken Burns sweep is the other half of the hold (audit a1): the
        // still must not keep moving under an expanded card either.
        trailerSuppressed ||
        // F1 (2026-11-25): focus has left the billboard for the rails or the top
        // bar - the D-pad surface only, see the gate above.
        sweepHoldsForFocus ||
        // F2 (2026-11-25): the frame is scrolled fully above the viewport. Read
        // on the frame itself, not handed in by the Home list.
        !billboardOnScreen
    // The page this Animatable belongs to. It is what distinguishes a page
    // CHANGE (snap back to the start) from a pause (hold where it is): the
    // effect below is keyed on the page, and a pause only stops the tween, so
    // the difference has to be data.
    var sweptPage by remember { mutableStateOf(-1) }
    // The pause input, readable from INSIDE the effect (F2): the effect is no
    // longer keyed on it, because re-entering a keyed effect is what restarted
    // the tween on every flip of `isScrollInProgress`.
    val sweepPausedNow = rememberUpdatedState(sweepPaused)
    // ── One slow sweep per page, never restarted by a pause ───────────────
    //
    // The field report was "the billboard is stuttery compared to the TV
    // screen's own slow slide", and the animation shape was never the difference:
    // the same Animatable, the same tween, the same draw-phase read. Two other
    // things were.
    //
    // THE PACE FOLLOWED THE CYCLE (F1). `totalMs` was `cycleMs` - six seconds for
    // a full pan on an upscaled backdrop - where the TV hero takes one quiet slide
    // over ten seconds. A fast pan on a 2 GB box shows every dropped frame; a slow
    // one hides them. The duration is now the fixed
    // [BILLBOARD_KEN_BURNS_MANUAL_MS] (ten seconds, the same duration the manual
    // billboard already uses), so changing the cycle interval changes when the
    // next title arrives and NOTHING about the pace.
    //
    // AND EVERY PAUSE RESTARTED IT (F2). The effect was keyed on `sweepPaused`,
    // so a trailer arming, a card expanding, or - twice per turn - the cycle's
    // own page scroll cancelled the tween and re-entered it. Now the pause is
    // observed INSIDE the effect: a pause stops the Animatable where it is and a
    // resume animates the REMAINING portion of the same fixed duration. Nothing
    // snaps unless the PAGE changed, which is the one cut that belongs to the
    // content rather than to the motion.
    LaunchedEffect(pagerState.settledPage, reducedMotion) {
        val page = pagerState.settledPage
        if (reducedMotion) {
            sweepProgress.snapTo(1f)
            sweptPage = page
            return@LaunchedEffect
        }
        if (sweptPage != page) {
            sweepProgress.snapTo(0f)
            sweptPage = page
        }
        snapshotFlow { sweepPausedNow.value }.collectLatest { paused ->
            if (paused) {
                // A HOLD, not a restart: stop() keeps the fraction it reached.
                sweepProgress.stop()
                return@collectLatest
            }
            // Resume from the held fraction over the rest of the fixed duration.
            // collectLatest cancels this tween when the pause arrives, and a
            // cancelled Animatable keeps the value it had reached - which is how
            // the hold survives without a snap and without a new clock.
            //
            // A LONE PAGE KEEPS DRIFTING (spec audit 2026-11-18, Home L3). With
            // one page there is no page change to re-key this effect, so the
            // tween used to finish at full zoom and the hero froze there for good
            // - the permanent state of a kids profile thinned to a single title.
            // Nothing cuts on a single page, so it eases back to the start and
            // goes again; the multi-page hero gets the same motion for free, since
            // every page begins from zero.
            do {
                val remainingMs = ((1f - sweepProgress.value) * BILLBOARD_KEN_BURNS_MANUAL_MS)
                    .toInt()
                    .coerceAtLeast(1)
                sweepProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing)
                )
                if (pagesNow.value.size > 1) break
                sweepProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        // The constant is a Long (it shares the TV hero's clock);
                        // tween takes Int, so this one conversion is where they meet.
                        durationMillis = BILLBOARD_KEN_BURNS_MANUAL_MS.toInt(),
                        easing = LinearEasing
                    )
                )
            } while (!sweepPausedNow.value)
        }
    }
    // One entrance per page entry, replayed when a page is returned to.
    LaunchedEffect(pagerState.settledPage, reducedMotion) {
        if (reducedMotion) {
            reveal.snapTo(1f)
            return@LaunchedEffect
        }
        reveal.snapTo(0f)
        reveal.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = BILLBOARD_CONTENT_REVEAL_MS,
                easing = FastOutSlowInEasing
            )
        )
    }

    // One manual page step, for the chevrons (F1). Wrapping and launching the
    // same animation the segments use means a tap is indistinguishable from a
    // swipe or a segment press: the pager moves, `currentPage` becomes the new
    // page, the cycle effect's key changes and the hold re-arms from there.
    val stepPage: (Int) -> Unit = { offset ->
        val target = billboardWrapPage(pages.size, pagerState.currentPage, offset)
        if (target != null) {
            scope.launch {
                pagerState.animateScrollToPage(target)
                settleRestOffset()
            }
        }
    }

    val hasTrailerForCurrent = trailerMode == BillboardTrailerMode.MANUAL &&
        !currentPage?.trailerKey.isNullOrBlank()
    // A3: when the Trailer pill vanishes under focus on the overlay, move that
    // one pill to Play immediately. The row keeps its reserved slot, so nothing
    // reflows and focus never falls to Continue Watching.
    val trailerFocusNeedsPlayFallback = overlayControls &&
        focusedPill == BillboardPill.TRAILER && !hasTrailerForCurrent
    LaunchedEffect(trailerFocusNeedsPlayFallback, pagerState.currentPage) {
        if (trailerFocusNeedsPlayFallback) {
            runCatching { playPillRequester.requestFocus() }
            Log.i("HOME_FOCUS", "billboard trailer pill vanished: focus moved to Play")
            // If Play did not take (row already unfocused), drop the stale
            // Trailer marker so a later turn cannot pull focus from the viewer.
            if (!pillsFocused) focusedPill = null
        }
    }

    // The pills, handed to the CURRENT page's hero and drawn on the art (phone),
    // or drawn once on the frame as a fixed overlay (TV). One block, one reveal:
    // the copy and the pills are the page.
    val pageActions: @Composable () -> Unit = {
        // ONE node for the pill group, so its focus state cannot race itself:
        // three pills each reporting their own boolean would leave the last
        // write, not the truth, whenever focus moved from Play to Details
        // (F4/F5). `hasFocus` covers the node OR a descendant, which is exactly
        // "one of the pills holds focus".
        Row(
            modifier = Modifier.onFocusChanged { state ->
                val held = state.hasFocus
                if (!held && focusedPill != null) {
                    // Keep TRAILER only when the pill vanished with the page:
                    // the fallback effect above is about to hand focus to Play.
                    val trailerVanished = overlayControls &&
                        focusedPill == BillboardPill.TRAILER && !hasTrailerForCurrent
                    if (!trailerVanished) focusedPill = null
                }
                if (held != pillsFocused) {
                    pillsFocused = held
                    onPillFocusChange(held)
                }
            },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BillboardAction(
                label = stringResource(R.string.picker_play),
                icon = Icons.Filled.PlayArrow,
                accent = true,
                focusRequester = playPillRequester,
                onUp = onPillUpPressed,
                onFocused = { focusedPill = BillboardPill.PLAY },
                onClick = {
                    // F2: the page is resolved at PRESS time from the pager -
                    // never a page captured when the pill took focus, which is
                    // the title that may have scrolled away since.
                    billboardPressPage(
                        pages = pages,
                        currentIndex = pagerState.currentPage,
                        settledIndex = pagerState.settledPage
                    )?.let(onPlay)
                }
            )
            BillboardAction(
                label = stringResource(R.string.home_details),
                focusRequester = detailsPillRequester,
                onUp = onPillUpPressed,
                onFocused = { focusedPill = BillboardPill.DETAILS },
                onClick = {
                    billboardPressPage(
                        pages = pages,
                        currentIndex = pagerState.currentPage,
                        settledIndex = pagerState.settledPage
                    )?.let(onDetails)
                }
            )
            // Manual mode is the ONLY mode that draws this: with Off there is
            // no trailer affordance at all, and with Auto-play the mode itself
            // is the affordance.
            if (trailerMode == BillboardTrailerMode.MANUAL) {
                if (hasTrailerForCurrent) {
                    BillboardAction(
                        label = if (playback != null) stringResource(R.string.home_stop) else stringResource(R.string.home_trailer),
                        icon = if (playback != null) {
                            Icons.Filled.Close
                        } else {
                            Icons.Filled.PlayArrow
                        },
                        // The pause covers this one too (F5): the moments before
                        // and after the trailer starts are focus-held, and the
                        // trailer itself pauses the cycle through `playback`.
                        onUp = onPillUpPressed,
                        // Its press already reads the pager at press time (the index
                        // handed to `startTrailer` below); this is only the identity
                        // F2 hands back after a page change.
                        focusRequester = trailerPillRequester,
                        onFocused = { focusedPill = BillboardPill.TRAILER },
                        onClick = {
                            if (playback != null) {
                                stopTrailer()
                            } else {
                                startTrailer(pagerState.currentPage)
                            }
                        }
                    )
                } else if (overlayControls) {
                    // Reserve the trailer slot on the TV overlay so pages with
                    // and without a trailer draw the same row width.
                    Spacer(modifier = Modifier.width(132.dp))
                }
            }
        }
    }

    Column(
        // The frame (spec 2.7): 16dp off the screen's edge and 20dp corners, so
        // the page's own background shows round the hero and it reads as a card
        // on this Home rather than as a full-bleed banner. 20dp is hero scale of
        // the app's rounded language (a tile is 12dp).
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            // F2 (2026-11-25): the frame reports its own window position, so the
            // sweep can hold once the whole billboard is scrolled above the
            // viewport. Written only on a crossing: the observer runs on every
            // scroll frame, and a write per frame would recompose the billboard
            // for a value that did not change.
            .onGloballyPositioned { coordinates ->
                val onScreen = coordinates.boundsInWindow().bottom > 0f
                if (onScreen != billboardOnScreen) billboardOnScreen = onScreen
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(com.kennyb1201.kbstream.ui.theme.KBShapeSoftPill)
        ) {
            HorizontalPager(
                state = pagerState,
                // Dig four §2e (rank 8): the pager kept the default window, so
                // the NEXT page composed only when the cycle tick paged to it -
                // a page composition plus a hero-size decode landing on the tick
                // itself. One page either way keeps the neighbour composed and
                // its art decoded (there are at most BILLBOARD_MAX_PAGES pages,
                // and neighbours are dropped again as the cycle moves on).
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxWidth()
            ) { index ->
                val page = pages[index]
                // The art this page draws, held from its first frame (F1): its
                // own when it has one, else what it showed first. The record is
                // written in a SideEffect so composition stays pure; until it
                // lands the live fallback draws, and that is the same URL the
                // hold records, so nothing changes on screen.
                val heroArt = heroArtFor(page, index)
                SideEffect {
                    if (billboardPageArt(page) == null &&
                        heldHeroArt[page.key] == null &&
                        heroArt != null
                    ) {
                        heldHeroArt[page.key] = heroArt
                    }
                }
                // The sweep belongs to the page's POSITION and the dwell, so it
                // is remembered rather than rebuilt per frame - and it is
                // computed UNCONDITIONALLY, because a remember inside an `if`
                // would corrupt the slot table the moment animations are
                // turned off or back on mid-page.
                // Keyed on the index alone: the move no longer depends on the
                // dwell (Home L2 - the pace is the renderer's fixed duration).
                val sweep = remember(index) { billboardSweep(index) }
                MobileHero(
                    meta = page.meta,
                    yearRange = page.yearRange,
                    statusLabel = localizedHomeStatus(page.statusLabel),
                    certification = page.certification,
                    settled = page.settled,
                    // The page's own art, or - when it has none at all - the art
                    // it was first dealt, so the hero is never a black frame
                    // (spec 2026-11-12, B4) and never changes under the viewer
                    // while the rest of the pool settles (2026-11-17, F1).
                    backdropUrl = heroArt,
                    logoUrl = page.logoUrl,
                    // Animations off is a STILL backdrop, not a slower one.
                    backdropSweep = sweep.takeUnless { reducedMotion },
                    // Read inside the layer, and only for the page in front: a
                    // neighbour sliding in during a drag shows that page's own
                    // start of the move, not the current page's progress.
                    backdropProgress = {
                        if (pagerState.currentPage == index) sweepProgress.value else 0f
                    },
                    contentReveal = { reveal.value },
                    trailerPlayback = if (index == pagerState.currentPage) playback else null,
                    trailerMuted = trailerMuted,
                    trailerVideoId = page.trailerKey,
                    onTrailerEnded = { stopTrailer() },
                    onTrailerProgress = { _, duration ->
                        if (duration > 0L) trailerDurationMs = duration
                    },
                    // A mid-play death asks the ladder for a DIFFERENT request
                    // (see requestTrailerRetry): another client's URL class
                    // first, and an identical re-sign only once, resumed PAST
                    // the position that refused.
                    onTrailerFailed = { positionMs ->
                        requestTrailerRetry(positionMs, durationMs = 0L)
                    },
                    // A googlevideo 403 the classifier calls a refused identity
                    // is a property of the URL class that signed it, not of the
                    // video, so it walks the identity ladder - the one the TV
                    // hero uses - and its answer is whether a replacement was
                    // requested.
                    onTrailerIdentityBlocked = { positionMs, durationMs ->
                        requestTrailerRetry(positionMs, durationMs, identity = true)
                    },
                    onStopTrailer = { stopTrailer() },
                    // The TV's cap, or the phone's own width math (null).
                    heroHeight = heroHeight,
                    // Only the page in front carries the pills on the phone. The
                    // TV draws one fixed overlay outside the pager instead, so
                    // its focused node survives every page turn.
                    actions = if (!overlayControls && index == pagerState.currentPage) pageActions else null,
                    reserveActionsSpace = overlayControls,
                    // The page-step chevrons: the page in front only, and only
                    // when there is another page to step to. A tap is manual
                    // navigation - a new `currentPage` - so the cycle effect
                    // re-arms from the page it lands on, exactly like a swipe or a
                    // segment press.
                    //
                    // BOTH surfaces get them (2026-11-17): the phone's thumb had
                    // only the swipe and the segments, and the TV's D-pad had only
                    // the undiscoverable left-from-Play-then-scroll route. The
                    // chevrons are a focusable 48dp stop on both, so the gate is
                    // "is there another page", not "which screen is this" - the
                    // TV used to be excluded here, and that exclusion is the
                    // difference this spec removes. Entry focus is untouched on
                    // either surface: the TV still parks on the Play pill.
                    onPreviousPage = if (
                        !overlayControls &&
                        index == pagerState.currentPage &&
                        pages.size > 1
                    ) {
                        { stepPage(-1) }
                    } else {
                        null
                    },
                    onNextPage = if (
                        !overlayControls &&
                        index == pagerState.currentPage &&
                        pages.size > 1
                    ) {
                        { stepPage(1) }
                    } else {
                        null
                    },
                    onPillUpPressed = onPillUpPressed,
                    onClick = { onDetails(page) }
                )
            }
                if (overlayControls) {
                    // TV-only fixed overlay (2026-12-25, Batch A): pills and
                    // chevrons live outside the pager, so a page turn never
                    // disposes the focused node and never drops focus to CW.
                    if (pages.size > 1) {
                        BillboardPageChevron(
                            forward = false,
                            onClick = { stepPage(-1) },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 2.dp)
                        )
                        BillboardPageChevron(
                            forward = true,
                            onClick = { stepPage(1) },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 2.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 16.dp, bottom = 40.dp)
                            .graphicsLayer {
                                alpha = reveal.value * if (playback != null) 0f else 1f
                            }
                    ) {
                        pageActions()
                    }
                }
            // TV has no segments (audit a4): each one was a plain `.clickable`
            // with a 24 dp target and no focus handling, so on the TV the bar was
            // a control the D-pad could not reach. Making it focusable would put
            // a second focus stop between the hero's pills and the rails; the
            // hero's TV paging is the cycle, the pills and (since 2026-11-17) the
            // art's own chevrons - which ARE focus stops, because they were built
            // as ones - so the segments are touch-only and are not drawn on TV at
            // all. What must not remain is a visible control the D-pad cannot
            // reach.
            if (pages.size > 1 && heroHeight == null) {
                // The segmented progress bar (spec 2.6), in the dots' place and
                // with the dots' job intact: one segment per page, every segment
                // tappable to its page, each naming the title it jumps to.
                //
                // It sits ON the image now (spec 2.7), inside the frame's clip:
                // a detached strip of dashes under the card read as a third
                // element when the frame already had an edge to hang it from.
                //
                // "Manual only" and system animations off fill the current
                // segment instead of animating it: position without motion.
                val animateFill = !reducedMotion && cycleMs > 0L
                val segmentColor = KBAccent
                val billboardPageDescription = stringResource(
                    R.string.home_billboard_page_of,
                    pagerState.currentPage + 1,
                    pages.size
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                        // The count the deleted "N of M" line used to carry, in
                        // the one place it earns its keep: announced, not drawn
                        // (the fill already says where the pager is to an eye).
                        .semantics {
                            contentDescription = billboardPageDescription
                        },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pages.forEachIndexed { index, page ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                // The touch target is a row high even though the
                                // track is 3dp: a 3dp tap target is not one.
                                .height(24.dp)
                                .clickable {
                                    scope.launch {
                                        pagerState.animateScrollToPage(index)
                                        settleRestOffset()
                                    }
                                }
                                .semantics {
                                    contentDescription = page.meta.name
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(BILLBOARD_SEGMENT_TRACK_DP.dp)
                                    .clip(CircleShape)
                                    // The track is the dimmed base every segment
                                    // starts as, which is exactly what an UPCOMING
                                    // page looks like; the accent fill drawn below
                                    // covers it for the pages behind and the
                                    // current page's own progress.
                                    .background(KBTextLo.copy(alpha = 0.25f))
                                    .drawBehind {
                                        // Read in the DRAW phase: the fill advances
                                        // every frame and must not recompose the
                                        // bar (or the pager behind it) for it.
                                        val fill = billboardSegmentFill(
                                            segment = index,
                                            current = pagerState.currentPage,
                                            progress = sweepProgress.value,
                                            animated = animateFill
                                        )
                                        if (fill > 0f) {
                                            drawRect(
                                                color = segmentColor,
                                                size = Size(size.width * fill, size.height)
                                            )
                                        }
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One billboard action, as a pill drawn ON the art (spec 2.7).
 *
 * This used to be a KBCard, whose plate is the app's own surface fill - on a
 * backdrop that plate is invisible, which is exactly how the pre-refresh
 * screenshot's Play and Details rendered as bare text floating over the image.
 * A pill is drawn here instead: the accent fill for Play, a translucent glass
 * fill with a hairline border for the secondaries, full-round, inside the
 * frame. The press scale is the house one (KB_PRESS_SPRING at 0.98), so a press
 * still gives way under the thumb.
 *
 * On a television these are the hero's ONLY controls, so they are real D-pad
 * focusables: focus grows the pill a little and rings it in the app's accent,
 * the same language the rail cards speak, and it is what the viewer sees move
 * when the remote crosses the hero. Touch never focuses them, so the phone's
 * press behaviour is exactly what it was.
 */
@Composable
private fun BillboardAction(
    label: String,
    icon: ImageVector? = null,
    accent: Boolean = false,
    /** The pill a TV Home parks focus on when it opens (see MobileBillboard). */
    focusRequester: FocusRequester? = null,
    /**
     * UP from a focused pill, for the TV Home's top-bar chain (F6).
     *
     * The hero is the middle stop of a three-stop chain (top rail -> pills ->
     * top bar). Without this the chain ended at the pills: they had no UP
     * handler at all, so the bar was reachable only by a shortcut a viewer had
     * to be told about. Null leaves the key alone - the phone has no bar to
     * open.
     */
    onUp: (() -> Unit)? = null,
    /**
     * Fires when THIS pill takes focus (F2, 2026-11-17).
     *
     * The row already knows a pill holds focus; this says WHICH one, which is what
     * a page change needs in order to hand focus to the equivalent pill of the new
     * page instead of dropping it.
     */
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val contentColor = if (accent) KBOnAccent else KBTextHi
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val reducedMotion = rememberReducedMotion()
    val pressScale by animateFloatAsState(
        targetValue = when {
            reducedMotion -> 1f
            pressed -> com.kennyb1201.kbstream.ui.theme.KBFocusPressed
            focused -> com.kennyb1201.kbstream.ui.theme.KBFocusButton
            else -> 1f
        },
        animationSpec = if (reducedMotion) {
            tween(durationMillis = 0)
        } else {
            KB_PRESS_SPRING
        },
        label = stringResource(R.string.home_billboardactionpress)
    )
    Box(
        modifier = Modifier
            .height(42.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(com.kennyb1201.kbstream.ui.theme.KBShapePill)
            .background(
                if (accent) KBAccent else com.kennyb1201.kbstream.ui.theme.KBPillSurface
            )
            .border(
                width = if (focused) {
                    com.kennyb1201.kbstream.ui.theme.KBFocusBorder.width
                } else {
                    1.dp
                },
                color = when {
                    focused && accent -> KBTextHi
                    focused -> KBAccent
                    accent -> Color.Transparent
                    else -> com.kennyb1201.kbstream.ui.theme.KBHairline
                },
                shape = com.kennyb1201.kbstream.ui.theme.KBShapePill
            )
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .then(
                if (onFocused != null) {
                    Modifier.onFocusChanged { state ->
                        if (state.isFocused) onFocused()
                    }
                } else {
                    Modifier
                }
            )
            .then(
                if (onUp != null) {
                    // The press is CONSUMED, so no stale focus search runs after
                    // it - the same contract the rail hook keeps (F6). Only the
                    // key-down is answered: the up event is swallowed with it,
                    // so the bar does not receive a stray release.
                    Modifier.onKeyEvent { event ->
                        if (event.key != Key.DirectionUp) return@onKeyEvent false
                        if (event.type != KeyEventType.KeyDown) return@onKeyEvent true
                        onUp()
                        true
                    }
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                color = contentColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/**
 * One page-step chevron on the billboard's art (2026-11-17, F1/F2).
 *
 * Kenny: "just dont make them huge and ugly and too noticable." So the VISIBLE
 * part is small - an 18dp glyph on a barely-there 26dp backing, at 0.55 alpha -
 * and it firms up only for the two states that need an answer: pressed (1.0) and
 * focused (0.95, with the app's accent ring). The HIT TARGET is 48dp regardless:
 * a quiet control that is hard to hit would just be a worse control, and this one
 * exists because the thumb could not find the swipe.
 *
 * No border and no heavy plate at rest, by the same request: the glyph has to read
 * as something lying on the artwork, not as chrome bolted over it.
 */
@Composable
private fun BillboardPageChevron(
    forward: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val glyphAlpha by animateFloatAsState(
        targetValue = when {
            pressed -> 1f
            focused -> 0.95f
            else -> 0.55f
        },
        animationSpec = tween(durationMillis = BILLBOARD_CHEVRON_FADE_MS),
        label = stringResource(R.string.home_billboardchevronalpha)
    )
    val chevronScale by animateFloatAsState(
        targetValue = if (focused) com.kennyb1201.kbstream.ui.theme.KBFocusChip else 1f,
        animationSpec = tween(durationMillis = BILLBOARD_CHEVRON_FADE_MS),
        label = stringResource(R.string.home_billboardchevronscale)
    )
    Box(
        modifier = modifier
            // The hit area, not the drawing: 48dp is the thumb's target.
            .size(48.dp)
            .graphicsLayer {
                scaleX = chevronScale
                scaleY = chevronScale
            }
            .clip(CircleShape)
            .then(
                if (focused) {
                    Modifier.border(
                        com.kennyb1201.kbstream.ui.theme.KBFocusBorder.width,
                        KBAccent,
                        CircleShape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            // The faint disc is 26dp: enough to keep a pale glyph legible on a
            // bright backdrop, far from a plate.
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(KBVoid.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (forward) {
                    Icons.Filled.ChevronRight
                } else {
                    Icons.Filled.ChevronLeft
                },
                contentDescription = stringResource(
                    if (forward) R.string.billboard_next_title else R.string.billboard_previous_title
                ),
                tint = KBTextHi,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * The three pills a hero page can draw (F2, 2026-11-17).
 *
 * Identity only: which pill the hand is on, so a page change can put focus back on
 * the same one. The Trailer pill is drawn on some pages and not others (manual
 * mode, a page with a trailer), which is why the hand-off needs a fallback rather
 * than assuming the pill exists.
 */
private enum class BillboardPill { PLAY, DETAILS, TRAILER }

/** How fast a chevron's glyph settles between rest, focus and press (F2). */
private const val BILLBOARD_CHEVRON_FADE_MS = 140

/**
 * The rail key the billboard's feed picker stores for this rail.
 *
 * The same key the Home manager arranges the rail by, spelled through the same
 * functions, so a chip in the manager and the items here cannot disagree: a
 * built catalog keys by its id, an add-on catalog by its base URL (manifest
 * URL minus "/manifest.json"), and a rail the app builds itself (a pinned Top
 * Today row) keys by nothing - it is never offered, exactly as it is never
 * arrangeable.
 *
 * The rule itself now lives in `BillboardRules` (shared with the TV Spotlight
 * hero), so the two Homes resolve the SAME chip keys instead of carrying two
 * copies that could disagree.
 */
private fun Rail.billboardFeedKey(): String? =
    com.kennyb1201.kbstream.ui.home.billboardFeedKey(this)

/** A Continue Watching card as a billboard item: the SHOW (or the film). */
private fun UpNextItem.billboardPreview(): MetaPreview {
    val type = parentType?.takeIf { it.isNotBlank() }
        ?: if (season != null) "series" else "movie"
    return MetaPreview(
        id = if (type.equals("movie", ignoreCase = true)) id else (parentId ?: id),
        type = type,
        name = showTitle?.takeIf { it.isNotBlank() } ?: title,
        poster = poster,
        background = backdrop,
        imdbRating = imdbRating?.let { rating -> rating.toString() }
    )
}

/** A section heading plus its carousel, on the screen's 16dp edge. */
@Composable
private fun MobileSection(
    title: String,
    /**
     * When set, the heading is a control rather than a caption.
     *
     * Only the Upcoming row passes it, as on the TV: that row is one next
     * episode per show, while the whole year lives in Library's Calendar pane.
     * Every other section keeps a plain heading.
     */
    onClick: (() -> Unit)? = null,
    /** Trailing pill door to the full grid; phone-first (Z1, no TV focus change). */
    onSeeAll: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(MobileSpacing.gap)) {
        if (onClick == null && onSeeAll == null) {
            MobileSectionHeader(title)
        } else if (onClick == null && onSeeAll != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MobileSpacing.edge)
            ) {
                MobileSectionHeader(
                    title = title,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .clip(KBShapePill)
                        .background(com.kennyb1201.kbstream.ui.theme.KBPillSurface)
                        .border(
                            1.dp,
                            com.kennyb1201.kbstream.ui.theme.KBHairline,
                            KBShapePill
                        )
                        .heightIn(min = 48.dp)
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClickLabel = "See all",
                            onClick = onSeeAll
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_see_all),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = KBTextHi,
                        modifier = Modifier.size(
                            com.kennyb1201.kbstream.ui.theme.KBIconSize.sm
                        )
                    )
                }
            }
        } else if (onClick != null) {
            // The word itself is the target - no chip or pill around it. The
            // heading's own edge padding is restated here (the default one is
            // replaced, not added to) so the clickable title still lines up
            // with every other section's heading.
            //
            // The calendar glyph sits INSIDE that target, beside the word, the
            // same door the TV rail's heading draws: the word names the row,
            // the glyph says where pressing it goes (Library's Calendar pane).
            // It is not a chip or a trailing button - the heading is still the
            // whole target and the glyph is part of its label.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(horizontal = MobileSpacing.edge)
                    .clickable(onClick = onClick)
            ) {
                MobileSectionHeader(
                    title = title,
                    // The row carries the edge padding now; `fill = false` so a
                    // renamed heading ellipsizes instead of pushing the glyph
                    // off the row.
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Filled.CalendarMonth,
                    contentDescription = stringResource(R.string.home_open_calendar),
                    tint = KBAccentText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        content()
    }
}

/**
 * A Library list the viewer pinned to Home, as a touch rail.
 *
 * The same rows the television's rail draws, out of the same loader (see
 * [rememberLibraryHomeRails]), and nothing else: a tap opens the title's Detail
 * exactly as the phone's catalog cards do - the same source signal for the
 * hero flight, the same `onItemClick` - because a pinned list is a rail like
 * any other on this screen. What it does NOT carry is the television's focus
 * machinery: there is no D-pad here, so no requesters, no bring-into-view and
 * no hero-follows-focus.
 *
 * The watched badges are the shared ones every card on this screen wears. A row
 * whose art does not resolve still draws its title (the card's own fallback),
 * which is why one bad poster never costs the rail.
 */
@Composable
private fun MobileLibraryListRail(
    rail: LibraryHomeRailUi,
    landscapeCards: Boolean,
    posterWidth: Dp,
    posterHeight: Dp,
    landscapeWidth: Dp,
    landscapeHeight: Dp,
    overridePaths: Map<String, String>,
    isWatched: (MetaPreview) -> Boolean,
    isPartiallyWatched: (MetaPreview) -> Boolean,
    onOpen: (MetaPreview) -> Unit,
    onSeeAll: () -> Unit,
    onLongClick: (MetaPreview) -> Unit = {},
    onWatched: (MetaPreview) -> Unit = {}
) {
    // The pin's stored name, plus what the loaded items ARE: a pinned list can
    // be all films, all shows or a mix, and the heading is the only place this
    // rail draws the type (the cards carry no badge) - the same suffix the TV
    // rail's heading carries, from the same rule. Display only: the pin keeps
    // the name the rename owns.
    MobileSection(
        title = rail.pin.name + libraryRailTypeSuffix(rail.items.map { it.type }),
        onSeeAll = onSeeAll
    ) {
        LazyRow(
            // This rail had no state at all, so every fling paid the landing
            // cards' first composition (spec 2026-11-18, F2).
            state = rememberIdleLazyListState(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(
                items = rail.items,
                // The rail is part of the key: the same title can sit in two
                // pinned lists, and one card's slot must not stand in for the
                // other's when a pin is removed above it (the same key the
                // television rail spells).
                key = { _, meta ->
                    "librail|" + rail.pin.key + "|" + meta.type + ":" + meta.id
                },
                contentType = { _, _ -> "library-list-card" }
            ) { _, meta ->
                val watched = isWatched(meta)
                val partiallyWatched = !watched && isPartiallyWatched(meta)
                // The same two resolutions the TV rail makes: a row with no art
                // of its own (BingeCat's media carries none) is drawn by its id,
                // and a row that HAS a poster (Trakt, MDBList) resolves nothing
                // while that poster loads.
                //
                // A carried poster is a first ATTEMPT, not a verdict (see
                // [CarriedArt]): a Trakt URL that does not load used to leave
                // the tile title-only with the resolvers switched off, while
                // the BingeCat rail beside it had its posters.
                var carriedArtFailed by remember(meta.poster) {
                    mutableStateOf(false)
                }
                val carriedArt = remember(meta.poster, carriedArtFailed) {
                    CarriedArt(meta.poster, carriedArtFailed)
                }
                val resolvedPoster = rememberTitlePosterArt(
                    id = meta.id,
                    type = meta.type,
                    enabled = !carriedArt.usable
                )
                // B4: Library resolves landscape art despite carrying a poster.
                val resolvedLandscapeArt = rememberGlobalLandscapeArt(
                    enabled = landscapeCards,
                    addonId = meta.id,
                    addonType = meta.type,
                    addonBackdrop = carriedArt.effective
                )
                // Stable per-card handlers (perf spec 2026-11-22, item 4
                // remainder): the click and the carried-art failure callback
                // are remembered per item, so a pass that changed nothing hands
                // the card the same instances. The handler is read through
                // rememberUpdatedState; the failure lambda is keyed on the same
                // poster URL its state is, because it writes through that
                // state's delegate.
                val currentOnOpen = rememberUpdatedState(onOpen)
                val cardClick = remember(meta) {
                    {
                        armHeroSource(meta.type, meta.id)
                        currentOnOpen.value(meta)
                    }
                }
                val cardArtFailed: (Throwable?) -> Unit =
                    remember(meta.poster) { { carriedArtFailed = true } }
                val pinnedMenuActions = rememberPosterCardMenuActions(
                    libraryTarget = LibraryAddTarget(
                        mediaType = meta.type,
                        imdbId = null,
                        tmdbId = meta.id.toIntOrNull(),
                        title = meta.name,
                        year = null,
                        posterUrl = meta.poster
                    ),
                    hideTarget = hideTarget(
                        meta.name,
                        meta.type,
                        meta.poster,
                        listOf(meta.id),
                        year = null
                    ),
                    watched = watched,
                    partiallyWatched = partiallyWatched,
                    onClick = cardClick,
                    onWatched = { onWatched(meta) }
                )
                // The size chain is remembered per card (perf spec 2026-11-22,
                // item 4 remainder), now that the hero source is a remembered
                // element.
                val heroModifier = Modifier
                    .heroSourceOnPress(meta.type, meta.id)
                val landscapeModifier = remember(
                    heroModifier,
                    landscapeWidth,
                    landscapeHeight
                ) {
                    heroModifier
                        .width(landscapeWidth)
                        .height(landscapeHeight)
                }
                val cardModifier = remember(
                    heroModifier,
                    posterWidth,
                    posterHeight
                ) {
                    heroModifier
                        .width(posterWidth)
                        .height(posterHeight)
                }
                if (landscapeCards) {
                    val cardArt = landscapeCardArt(
                        paths = overridePaths,
                        rawId = meta.id,
                        base = resolvedLandscapeArt,
                        posterUrl = carriedArt.effective ?: resolvedPoster,
                        addonBackdrop = carriedArt.effective
                    )
                    LandscapeCard(
                        backdropUrl = cardArt.backdropUrl,
                        logoUrl = cardArt.logoUrl,
                        logoOverrideId = meta.id,
                        bakedTitle = cardArt.baked,
                        onBackdropError = cardArtFailed,
                        fallbackTitle = meta.name,
                        contentDescription = meta.name,
                        isWatched = watched,
                        isPartiallyWatched = partiallyWatched,
                        onClick = cardClick,
                        onLongClick = { onLongClick(meta) },
                        semanticsActions = pinnedMenuActions,
                        cardWidth = landscapeWidth,
                        modifier = landscapeModifier
                    )
                } else {
                    PosterCard(
                        posterUrl = imageOverridePosterUrl(
                            paths = overridePaths,
                            rawId = meta.id,
                            fallbackUrl = carriedArt.effective ?: resolvedPoster
                        ),
                        onPosterError = cardArtFailed,
                        contentDescription = meta.name,
                        isWatched = watched,
                        isPartiallyWatched = partiallyWatched,
                        onClick = cardClick,
                        onLongClick = { onLongClick(meta) },
                        semanticsActions = pinnedMenuActions,
                        modifier = cardModifier
                    )
                }
            }
        }
    }
}

/**
 * A Continue Watching card, in the television rail's own design.
 *
 * The card WAS a bare backdrop with the show and episode captioned UNDER it,
 * which read as a different row from the one on the TV: everything here is now
 * on the artwork the way `CompactUpNextCard` draws it - the scrim, the state
 * chip in the top-left (RESUME / NEXT UP / NEW EPISODE / NEW SEASON, or a
 * finale flag), the show title and episode line in the bottom-left corner,
 * the "N ep. left" and time-left chips in the corners, and the resume bar
 * along the bottom edge.
 *
 * Spoiler-free keeps the TV rule too: an episode the viewer has not started
 * shows the SHOW's art instead of a still from that episode, and its episode
 * title is not drawn.
 */
@Composable
private fun ContinueWatchingCard(
    item: UpNextItem,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val title = item.showTitle ?: item.title
    // Spoiler-free: the card is offering an unwatched episode, so the guard is
    // entirely the resume position - the same rule the TV card applies.
    val hidesEpisodeIdentity = rememberHidesEpisodeTitle(
        inProgress = item.badge == UpNextBadge.CONTINUE_WATCHING
    )
    val episodeLabel = upNextEpisodeLabel(item)
    val progress = com.kennyb1201.kbstream.data.history.ProgressUnits
        .fractionValue(
            com.kennyb1201.kbstream.data.history.ProgressUnits.fractionOf(item.progressPercent)
        )
    // Resume cards keep their progress bar and time-left. One rule for every
    // surface, the widget's rows included (spec 2026-11-16).
    val isResumeCard = upNextIsResumeCard(item)
    val timeLeft = if (isResumeCard) formatTimeLeft(item.remainingMinutes) else null
    val unknownDurationPosition = if (
        isResumeCard &&
        progress == null &&
        item.remainingMinutes == null &&
        !item.resumePositionDerived &&
        item.startPositionMs > 0L
    ) {
        "${stringResource(R.string.settings_position)} " +
            com.kennyb1201.kbstream.ui.player.formatMillis(item.startPositionMs)
    } else {
        null
    }
    // The chip's text, from the ONE rule every surface uses (spec 2026-11-16):
    // the home-screen widget draws the same string for the same card.
    val displayBadge = upNextChipLabel(LocalContext.current, item)
    // The same chip colours the television gives the same states (see
    // `CompactUpNextCard`'s `badgeColor` argument): the chip is a state, and a
    // single accent for all four made a finale and a resume look alike.
    val badgeColor = when {
        item.isSeriesFinale -> KBDanger
        item.isSeasonFinale -> KBRust
        else -> when (item.badge) {
            UpNextBadge.CONTINUE_WATCHING -> KBAccent
            UpNextBadge.NEXT_UP -> KBSteel
            UpNextBadge.NEW_EPISODE -> KBSuccess
            UpNextBadge.NEW_SEASON -> KBPlum
        }
    }
    val bottomInset = if (isResumeCard && progress != null && progress > 0f) 15.dp else 9.dp
    val cardScrimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                KBVoid.copy(alpha = 0.08f),
                KBVoid.copy(alpha = 0.34f),
                KBVoid.copy(alpha = 0.80f),
                KBVoid.copy(alpha = 0.97f)
            )
        )
    }

    val menuActions = rememberPosterCardMenuActions(
        libraryTarget = null,
        hideTarget = hideTarget(
            item.showTitle ?: item.title,
            item.parentType ?: if (item.season != null) "series" else "movie",
            item.poster,
            listOf(item.parentId ?: item.id),
            year = null
        ),
        onClick = onClick
    )
    PosterCard(
        posterUrl = if (hidesEpisodeIdentity) {
            item.backdrop ?: item.poster ?: ""
        } else {
            item.episodeThumbnail ?: item.backdrop ?: item.poster ?: ""
        },
        contentDescription = com.kennyb1201.kbstream.ui.history.HistoryTalkBack.cardDescription(
            title = title,
            episodeLabel = if (hidesEpisodeIdentity) null else episodeLabel,
            episodeTitle = item.episodeTitle,
            positionLabel = unknownDurationPosition,
            timeLeftLabel = timeLeft,
            stateLabel = displayBadge,
            spoilerFree = hidesEpisodeIdentity
        ),
        semanticsActions = menuActions,
        isWatched = false,
        onClick = onClick,
        onLongClick = onLongClick,
        // The card's own overlay prints the title (and the S/E), so the tile
        // must not print it a second time as its art-less placeholder.
        showFallbackText = false,
        modifier = Modifier
            .width(250.dp)
            .height(141.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cardScrimBrush)
        )

        Text(
            text = displayBadge,
            color = KBTextHi,
            // The card's other overlay chips (episodes left, time left) are
            // labelSmall; this one was 9sp, so two badges on the same artwork
            // were two different sizes.
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .background(color = badgeColor, shape = KBShapePill)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, end = 10.dp, bottom = bottomInset)
        ) {
            Text(
                text = title,
                color = KBTextHi,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            episodeLabel?.let { label ->
                Text(
                    text = label,
                    color = KBTextHi,
                    style = com.kennyb1201.kbstream.ui.theme.KBType.cardMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            if (!hidesEpisodeIdentity) {
                item.episodeTitle
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { episodeTitle ->
                        Text(
                            text = episodeTitle,
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
            }
        }

        // Both corner chips live in the TOP-RIGHT column (Batch D): the
        // episode-left chip never overlaps the bottom title block or episode
        // name, mirroring the TV Continue Watching card.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            (timeLeft ?: unknownDurationPosition)?.let { label ->
                Text(
                    text = label,
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(color = KBVoid.copy(alpha = 0.65f), shape = KBShapePill)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
            item.episodesRemaining?.takeIf { it > 0 }?.let { remaining ->
                Text(
                    text = pluralStringResource(
                        R.plurals.episodes_left,
                        remaining,
                        remaining
                    ),
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(color = KBVoid.copy(alpha = 0.65f), shape = KBShapePill)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }

        if (isResumeCard && progress != null && progress > 0f) {
            KBProgressBar(
                progress = progress,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
    }
}

/**
 * An Upcoming card, in the television rail's own design.
 *
 * The air date is the scan hook, so it gets the top-left chip ("NEW SEASON" on
 * a season premiere that is not airing today; "TODAY" still wins on the day it
 * matters), and the bottom block leads with the full calendar date before the
 * show title, the S/E line and the episode name - exactly the order
 * `UpcomingEpisodeCard` uses.
 */
@Composable
private fun UpcomingCard(
    episode: UpcomingEpisode,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val hidesEpisodeTitle = rememberHidesEpisodeTitle(inProgress = false)
    val episodeScrimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                KBVoid.copy(alpha = 0.08f),
                KBVoid.copy(alpha = 0.34f),
                KBVoid.copy(alpha = 0.80f),
                KBVoid.copy(alpha = 0.97f)
            )
        )
    }
    val menuActions = rememberPosterCardMenuActions(
        libraryTarget = null,
        hideTarget = hideTarget(
            episode.title,
            episode.parentType,
            episode.poster,
            listOf(episode.parentId),
            year = null
        ),
        onClick = onClick
    )
    PosterCard(
        posterUrl = episode.backdrop ?: episode.poster,
        contentDescription = episode.title,
        semanticsActions = menuActions,
        isWatched = episode.isWatched,
        isPartiallyWatched = episode.isPartiallyWatched && !episode.isWatched,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier
            .width(250.dp)
            .height(141.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(episodeScrimBrush)
        )

        val airLabelText = airDateLabelText(
            episode.airDateKind,
            episode.airDateIso.takeIf { it.isNotBlank() },
            episode.airDateLabel
        )
        if (
            episode.isSeasonPremiere &&
            episode.airDateKind != AirDateLabelKind.TODAY
        ) {
            Text(
                text = stringResource(R.string.home_new_season),
                color = KBTextHi,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(color = KBPlum, shape = KBShapePill)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        } else {
            Text(
                text = airLabelText.uppercase(),
                color = KBOnAccent,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(color = KBAccent, shape = KBShapePill)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            episode.airDateFull
                .takeIf { it.isNotBlank() }
                ?.let { fullDate ->
                    Text(
                        text = fullDate,
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            Text(
                text = episode.title,
                color = KBTextHi,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp)
            )
            Text(
                // The television card's own rule, so the two rails number an
                // episode the same way: `S2 E8`, unpadded. An Upcoming row
                // always names a real pair, so the rule cannot answer null.
                text = tvUpNextEpisodeLabel(episode.season, episode.episode).orEmpty(),
                color = KBTextHi,
                style = com.kennyb1201.kbstream.ui.theme.KBType.cardMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
            if (episode.isFinale) {
                Text(
                    text = stringResource(R.string.calendar_badge_finale),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }
            if (!hidesEpisodeTitle) {
                episode.episodeTitle
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { episodeTitle ->
                        Text(
                            text = episodeTitle,
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                    }
            }
        }
    }
}

/**
 * Whether episode identities are hidden right now (spoiler-free mode).
 *
 * Read through the synced revision rather than once per card: the mode is a
 * SYNCED pref, so switching it on another device retitles the cards already on
 * screen.
 */
@Composable
private fun rememberHidesEpisodeTitle(inProgress: Boolean): Boolean {
    val context = LocalContext.current
    val revision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    val spoilerFree = remember(context, revision) { AppPreferences.getSpoilerFree(context) }
    return SpoilerFree.hidesIdentity(
        enabled = spoilerFree,
        watched = false,
        started = inProgress
    )
}

/**
 * `S02 · E08` for a Continue Watching card, from the fields the item has.
 *
 * The episode pair ONLY. The tracker subtitle carries the same state the card
 * already draws as its top-left chip ("Resume - S1 E2", "Up Next - ..."), so
 * leading this line with it printed the state twice and pushed the numbers off
 * the line on a phone. The pair comes from the television's own rule
 * ([tvUpNextEpisodeLabel]), so the card and the TV rail cannot number the same
 * episode differently; a card the sources named no pair for keeps the episode
 * title, then the tracker's own text ("Paused 34%"), rather than an empty line.
 */
private fun upNextEpisodeLabel(item: UpNextItem): String? =
    tvUpNextEpisodeLabel(item.season, item.episode)
        ?: item.episodeTitle?.takeIf { it.isNotBlank() }
        ?: item.subtitle?.takeIf { it.isNotBlank() }

/** The one-line meta for the TV billboard frame (Batch B1, exempt from the phone split). */
internal fun heroMetaLine(
    meta: Meta,
    yearRange: String? = null,
    statusLabel: String? = null,
    certification: String? = null
): String = heroMetaLineParts(
    year = yearRange?.takeIf { it.isNotBlank() } ?: sanitizedYear(meta.releaseInfo),
    certification = certification,
    status = statusLabel,
    rating = meta.imdbRating,
    type = meta.type,
    runtime = meta.runtime,
    genre = meta.genres?.firstOrNull()
)

/** The two-line meta under the phone billboard's title (Batch B). */
internal fun heroMetaLines(
    meta: Meta,
    yearRange: String? = null,
    statusLabel: String? = null,
    certification: String? = null
): com.kennyb1201.kbstream.ui.components.MetaLines = heroMetaLineTwoLines(
    year = yearRange?.takeIf { it.isNotBlank() } ?: sanitizedYear(meta.releaseInfo),
    certification = certification,
    status = statusLabel,
    rating = meta.imdbRating,
    type = meta.type,
    runtime = meta.runtime,
    genre = meta.genres?.firstOrNull()
)

/**
 * The title one of the app's own Home rows draws: the viewer's rename from the
 * home manager, else the key's default title, else [fallback].
 *
 * The phone's spelling of the television's `builtinRailTitle`
 * ([com.kennyb1201.kbstream.ui.home.HomeScreen]), and deliberately the same
 * order of precedence: a blank name is not a name (the manager never stores
 * one, so this is defensive), and a rail the manager has no default for keeps
 * the title the screen has always drawn.
 *
 * Extracted from the composition so the rule has a behavioural test - the
 * field report this fixes was a row whose title "could not" be renamed because
 * the screen passed a string literal, and a source-only check of the call site
 * would not have caught a fallback that swallowed the override.
 */
internal fun mobileBuiltinRailTitle(
    renames: Map<String, String>,
    key: String,
    fallback: String,
    context: android.content.Context? = null
): String = renames[key]?.takeIf { it.isNotBlank() }
    ?: context?.let { KBHomeOrderPrefs.builtinDefaultTitle(it, key) }
    ?: KBHomeOrderPrefs.builtinDefaultTitle(key)
    ?: fallback

/** The TV rail header's rule, spelled for the phone (see `homeRailTitle`). */
private fun mobileRailTitle(
    catalogName: String,
    addonName: String,
    type: String,
    showType: Boolean,
    showAddon: Boolean
): String {
    val parts = buildList {
        if (showAddon && addonName.isNotBlank()) add(addonName)
        add(catalogName)
        if (showType && type.isNotBlank()) add(type.replaceFirstChar { it.uppercase() })
    }
    return parts.joinToString(" · ")
}

/** The Detail-page preview an Upcoming card opens. */
private fun UpcomingEpisode.detail(): MetaPreview =
    MetaPreview(
        id = parentId,
        type = parentType,
        name = title,
        poster = poster,
        background = backdrop
    )

/**
 * Resumes a Continue Watching item.
 *
 * Builds the same canonical target the TV card builds - the episode marker is
 * composed into the title when the source did not put it there, and the display
 * name goes through the same rule so the player does not print an internal id -
 * then hands it to the detail target, which is the auto-select path.
 *
 * Like the TV's `openUpNext`, the history row's stream id is re-verified against
 * TMDB first (the `verifiedResumeStreamId` pass, for ids written by older
 * builds). The lookup is bounded: a slow or failed answer keeps the stored id
 * and opens anyway, because a tap must never hang on the network.
 */
/**
 * What a Continue Watching press does, once the item's resume root has been
 * re-verified. One enum rather than three booleans (the TV card's shape), so a
 * row cannot ask for two of them at once.
 *
 *  - [RESUME] is the card's own tap: Detail opens with the episode's play
 *    target and auto-plays it, resuming saved progress.
 *  - [DETAILS] is the menu's "Go to Details": the page, with NO play target,
 *    so nothing starts - this is the row that used to resume the file.
 *  - [STREAMS] is "Play Manually": the shell's streams route, which the picker
 *    opens without auto-selecting a source.
 *  - [FROM_BEGINNING] is "Play from Beginning": Detail, auto-playing at 0.
 */
private enum class UpNextOpen { RESUME, DETAILS, STREAMS, FROM_BEGINNING }

private fun openUpNextVerified(
    item: UpNextItem,
    viewModel: HomeViewModel,
    scope: CoroutineScope,
    mode: UpNextOpen,
    onOpenDetails: (MetaPreview) -> Unit,
    onOpenDetailTarget: (MetaPreview, StreamsTarget, String?) -> Unit,
    onOpenStreams: (MetaPreview, StreamsTarget, String?) -> Unit
) {
    // "Go to Details" is the page, not this episode: there is no stream to
    // resolve, so it skips the lookup (the TV card's details row does the same).
    if (mode == UpNextOpen.DETAILS) {
        openUpNext(item, mode, onOpenDetails, onOpenDetailTarget, onOpenStreams)
        return
    }
    val stored = item.episodeStreamId
    val type = item.parentType
    if (stored.isNullOrBlank() || type.isNullOrBlank()) {
        openUpNext(item, mode, onOpenDetails, onOpenDetailTarget, onOpenStreams)
        return
    }
    scope.launch {
        // Bounded like the TV path: a wrong id gets one lookup, and anything
        // slower - or a failure - keeps the stored id rather than hanging the
        // press.
        val verified = withTimeoutOrNull(CW_ROOT_VERIFY_TIMEOUT_MS) {
            runCatching {
                viewModel.verifiedResumeStreamId(
                    streamId = stored,
                    showName = item.showTitle ?: item.title,
                    type = type
                )
            }.getOrNull()
        } ?: stored
        openUpNext(
            item = item,
            mode = mode,
            onOpenDetails = onOpenDetails,
            onOpenDetailTarget = onOpenDetailTarget,
            onOpenStreams = onOpenStreams,
            verifiedStreamId = verified
        )
    }
}

private fun openUpNext(
    item: UpNextItem,
    mode: UpNextOpen,
    onOpenDetails: (MetaPreview) -> Unit,
    onOpenDetailTarget: (MetaPreview, StreamsTarget, String?) -> Unit,
    onOpenStreams: (MetaPreview, StreamsTarget, String?) -> Unit,
    // The root the verification pass returned, when one ran (see
    // [openUpNextVerified]). Null keeps the stored id.
    verifiedStreamId: String? = null
) {
    val parentId = item.parentId ?: return
    val parentType = item.parentType ?: return
    val namedEpisode = namedEpisodeNumber(item.episode)

    val detail = MetaPreview(
        id = parentId,
        type = parentType,
        name = item.title,
        poster = item.poster,
        background = item.backdrop,
        description = item.episodeDescription,
        logo = item.clearLogo
    )

    val hasMarker = item.season != null && namedEpisode != null &&
        Regex(
            "S\\s*0*${item.season}\\s*E\\s*0*$namedEpisode\\b",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(item.title)
    val targetTitle =
        if (parentType == "series" && item.season != null && namedEpisode != null && !hasMarker) {
            buildString {
                append(item.title)
                append(" S${item.season} E$namedEpisode")
                item.episodeTitle?.takeIf { it.isNotBlank() }?.let { append(" • $it") }
            }
        } else {
            item.title
        }

    // "Play from Beginning" is the one row that wants position 0 applied as-is:
    // a target carrying no position of its own resumes the saved watch-history
    // progress instead, which is exactly what the other three rows want.
    val fromStart = mode == UpNextOpen.FROM_BEGINNING
    val target = StreamsTarget(
        contentType = parentType,
        streamId = verifiedStreamId ?: item.episodeStreamId ?: parentId,
        title = targetTitle,
        displayName = upNextPlayerDisplayName(
            cardTitle = item.title,
            showTitle = item.showTitle,
            composedTitle = targetTitle,
            hasArtwork = !item.poster.isNullOrBlank()
        ),
        season = item.season,
        episode = namedEpisode,
        resumePositionMs = if (fromStart || item.resumePositionDerived) 0L else item.startPositionMs,
        startFromBeginning = fromStart,
        runtimeMinutes = item.runtimeMinutes?.takeIf { it > 0 }
    )

    when (mode) {
        // No target: Detail is the destination, not a launchpad for the episode.
        UpNextOpen.DETAILS -> onOpenDetails(detail)
        UpNextOpen.STREAMS -> onOpenStreams(detail, target, item.poster)
        UpNextOpen.RESUME,
        UpNextOpen.FROM_BEGINNING -> onOpenDetailTarget(detail, target, item.poster)
    }
}
