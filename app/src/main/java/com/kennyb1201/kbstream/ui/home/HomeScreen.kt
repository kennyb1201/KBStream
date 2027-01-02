package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.kennyb1201.kbstream.data.reporting.ComposeChurn
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.landComposedRailTarget
import com.kennyb1201.kbstream.ui.components.railCardLandingDistance
import com.kennyb1201.kbstream.ui.components.rememberHomeRailsListState
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import com.kennyb1201.kbstream.ui.components.rememberRailRowListState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.Icon
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.ui.components.IdleListCacheWindow
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.ui.components.LocalGlideActive
import com.kennyb1201.kbstream.ui.components.LocalMarqueeSettled
import com.kennyb1201.kbstream.ui.components.logoLoadFailureReason
import com.kennyb1201.kbstream.ui.components.keepComposedWhileFocused
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcut
import com.kennyb1201.kbstream.data.kb.browseChipSuccessor
import com.kennyb1201.kbstream.data.kb.chipKey
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.tmdb.BrowseShortcutArt
import com.kennyb1201.kbstream.data.tmdb.displayDescription
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import com.kennyb1201.kbstream.ui.profiles.HistoryParentPinDialog
import com.kennyb1201.kbstream.ui.player.SplitModeRenderersFactory
import com.kennyb1201.kbstream.ui.player.logoLaunchShape
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.toBitmap
import com.kennyb1201.kbstream.data.tmdb.displaySeasonCount
import com.kennyb1201.kbstream.data.tmdb.displayEpisodeCount
import com.kennyb1201.kbstream.data.tmdb.releaseYear
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.kb.KBFolder
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.BlendPick
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.certification
import com.kennyb1201.kbstream.data.tmdb.movieStatusTag
import com.kennyb1201.kbstream.data.tmdb.movieYear
import com.kennyb1201.kbstream.data.tmdb.seriesStatusLabel
import com.kennyb1201.kbstream.data.tmdb.seriesYearRange
import com.kennyb1201.kbstream.data.tmdb.statusLabelFor
import com.kennyb1201.kbstream.data.tmdb.yearRangeFor
import com.kennyb1201.kbstream.data.youtube.HeroTrailerResume
import com.kennyb1201.kbstream.data.youtube.HeroTrailerResumeVerdict
import com.kennyb1201.kbstream.data.youtube.InnerTubeExtractor
import com.kennyb1201.kbstream.data.youtube.MAX_HERO_TRAILER_RESUMES
import com.kennyb1201.kbstream.data.youtube.TokenlessHoldException
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerLauncher
import com.kennyb1201.kbstream.data.youtube.deathKind
import com.kennyb1201.kbstream.data.youtube.googlevideoBytes
import com.kennyb1201.kbstream.data.youtube.googlevideoItag
import com.kennyb1201.kbstream.data.youtube.heroTrailerResolveFailurePoisons
import com.kennyb1201.kbstream.data.youtube.heroTrailerResumeDecision
import com.kennyb1201.kbstream.data.youtube.heroTrailerRetryPlan
import com.kennyb1201.kbstream.data.youtube.signedUrl
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerPool
import com.kennyb1201.kbstream.data.youtube.isYouTubeIdentityBlocked
import com.kennyb1201.kbstream.data.image.allowBackdropHardware
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LibraryIds
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.data.library.libraryRailTypeSuffix
import com.kennyb1201.kbstream.data.reporting.AvatarRenderDiagnostics
import com.kennyb1201.kbstream.ui.components.decoderArbiter
import com.kennyb1201.kbstream.ui.components.touch.AVATAR_FAILED_RETRY_MS
import com.kennyb1201.kbstream.ui.components.touch.AVATAR_MAX_RETRIES
import com.kennyb1201.kbstream.data.reporting.CwFilterTrace
import com.kennyb1201.kbstream.data.reporting.HeroSwitchTrace
import com.kennyb1201.kbstream.data.reporting.ImageLoadTrace
import com.kennyb1201.kbstream.data.reporting.RecompositionTrace
import com.kennyb1201.kbstream.data.reporting.SpotlightDiagTrace
import com.kennyb1201.kbstream.data.tmdb.HeroArtTrace
import com.kennyb1201.kbstream.data.tmdb.HeroLogoTrace
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_DELAY_MS
import com.kennyb1201.kbstream.ui.browse.FocusLandingVerdict
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.components.BrandMarkLogo
import com.kennyb1201.kbstream.ui.components.CarriedArt
import com.kennyb1201.kbstream.ui.components.InfiniteScrollEffect
import com.kennyb1201.kbstream.ui.components.KBProgressBar
import com.kennyb1201.kbstream.ui.components.KBSkeletonRailStack
import com.kennyb1201.kbstream.ui.components.KBSectionHeader
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KB_EASE
import com.kennyb1201.kbstream.ui.components.KB_HERO_FADE_MS
import com.kennyb1201.kbstream.ui.components.TopBarDestination
import com.kennyb1201.kbstream.ui.components.TopBarIndicatorBounds
import com.kennyb1201.kbstream.ui.components.TvTopBarScrim
import com.kennyb1201.kbstream.ui.components.topBarIndicatorShouldSnap
import com.kennyb1201.kbstream.ui.components.topBarIndicatorTarget
import com.kennyb1201.kbstream.ui.components.KB_PANEL_ENTER_MS
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.KB_SCREEN_TRANSITION_MS
import com.kennyb1201.kbstream.ui.components.heroSourceElement
import com.kennyb1201.kbstream.ui.mobile.HomeScreenMobile
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.LandscapeArt
import com.kennyb1201.kbstream.ui.components.LandscapeCard
import com.kennyb1201.kbstream.ui.components.landscapeCardArt
import com.kennyb1201.kbstream.ui.components.landscapeArtKey
import com.kennyb1201.kbstream.ui.components.landscapeRank
import com.kennyb1201.kbstream.ui.components.PosterCard
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscapeArt
import com.kennyb1201.kbstream.ui.components.rememberMotionMs
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberHomeLandscape
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.components.kbFocusMarquee
import com.kennyb1201.kbstream.ui.kb.KBHomeCollectionRail
import com.kennyb1201.kbstream.ui.kb.homeRailHeadLeftEdgeStop
import com.kennyb1201.kbstream.ui.kb.homeRailHeadLeftTopBarHook
import com.kennyb1201.kbstream.ui.kb.homeTopRailUpHook
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.PosterMenuModal
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.rememberTitlePosterArt
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.imageOverridePosterUrl
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.detail.StreamsTarget
import com.kennyb1201.kbstream.ui.iptv.IptvViewModel
import com.kennyb1201.kbstream.ui.theme.ArtworkTintGradient
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBOnAccent
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBPlum
import com.kennyb1201.kbstream.ui.theme.KBRust
import com.kennyb1201.kbstream.ui.theme.rememberArtworkTintState
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeChip
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBSteel
import com.kennyb1201.kbstream.ui.theme.KBSuccess
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.data.youtube.PlayableSource
import com.kennyb1201.kbstream.data.youtube.PoTokenTrace
import com.kennyb1201.kbstream.data.youtube.trailerDataSourceFactory
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.kennyb1201.kbstream.data.runCatchingCancellable

// The card sizes live in [HomeRailMetrics] because the ViewModel's tile warm
// (spec 2026-11-16, scrolling round three F3) decodes at exactly these sizes:
// one spelling, so a warmed bitmap is the bitmap the card draws.
private val HomePosterWidth = HomeRailMetrics.POSTER_WIDTH_DP.dp
private val HomePosterHeight = HomeRailMetrics.POSTER_HEIGHT_DP.dp
private val HomeLandscapeWidth = HomeRailMetrics.LANDSCAPE_WIDTH_DP.dp
private val HomeLandscapeHeight = HomeRailMetrics.LANDSCAPE_HEIGHT_DP.dp

/**
 * The rail card's artwork request size, in pixels (2026-11-26, art-decode
 * audit).
 *
 * From the SAME function the tile warm decodes at (HomeViewModel.warmRailTiles
 * -> [HomeRailMetrics.artSizePx]), read from the same display density, so the
 * warm's memory-cache entry and the card's request agree on URL *and* size.
 * A drifted size writes a second entry the card never reads, which is the warm
 * the audit's `asked at:`/`decoded at:` lines could not explain.
 */
@Composable
private fun rememberRailArtPx(landscapeCards: Boolean): RailArtPx {
    val density = LocalContext.current.resources.displayMetrics.density
    val posterSize = rememberPosterSize()
    val legacy = HomeRailMetrics.artSizePx(landscapeCards = landscapeCards, density = density)
    val sized = remember(landscapeCards, density, posterSize) {
        HomeRailMetrics.artSizePx(
            landscapeCards = landscapeCards,
            density = density,
            posterWidthDp = posterSize.width.value,
            posterHeightDp = posterSize.height.value
        )
    }
    return if (sized.width > 0 && sized.height > 0) sized else legacy
}

/** D1: card dimensions for the TV Home rails, from Poster Size + landscape. */
@Composable
private fun rememberHomeRailCardSize(landscapeCards: Boolean): DpSize {
    val posterSize = rememberPosterSize()
    return remember(posterSize, landscapeCards) {
        if (landscapeCards) {
            DpSize(
                landscapeTileWidth(posterSize.width),
                landscapeTileHeight(posterSize.width)
            )
        } else {
            DpSize(posterSize.width, posterSize.height)
        }
    }
}
private val HomeRailGap = 12.dp

/**
 * How long a focused card must stay focused before the hero META resolve runs.
 *
 * Holding the D-pad fires the hero effect once per card crossed, and the
 * resolve is not cheap: it cancels the previous coroutine, writes several
 * StateFlows in HomeViewModel, and starts a fresh backdrop request. The dwell
 * is what the viewer actually sees, so the resolve waits out this debounce
 * first - the effect re-launches on every focus change, so a fast scroll
 * collapses onto the card the viewer settles on and one resolve runs instead of
 * twenty. Long enough to swallow a held D-pad's repeat rate, short enough that a
 * deliberate single step still resolves immediately.
 */
private const val HERO_RESOLVE_DEBOUNCE_MS = 150L

/**
 * Where the hero's left scrim stops painting (spec 2026-12-08, F4).
 *
 * The scrim is transparent past this point, so the layer it draws into ends
 * here too instead of covering the whole hero - see the box that uses it.
 */
private const val HERO_LEFT_SCRIM_WIDTH = 0.36f

/**
 * Where the hero's bottom seam starts painting, as a fraction of the hero's
 * height. Above it the seam is fully transparent, so its layer starts here.
 */
private const val HERO_SEAM_START = 0.45f

/**
 * How long a Spotlight entry may keep the rails list at the hero (spec 2026-11-13, F1).
 *
 * It is a CAP, not the gate: the hold ends when the billboard has settled, when
 * the viewer presses anything, or here - whichever comes first. It replaces the
 * old 90-frame window (~1.5 s), which was the TCL bug: the billboard settles on
 * DATA time, and the field paste from a cold start showed
 * `home.railsReady = 8641ms` - seven seconds after the hold was already over, so
 * focus fell to a rail card, the hero item scrolled out and was disposed, and
 * the claim inside it could never run. 15 s is that measurement plus headroom
 * for the first page to resolve with its art after the rails are ready; it is
 * only ever reached when the feed genuinely has nothing to show yet.
 */
private const val SPOTLIGHT_ENTRY_HOLD_CAP_MS = 15_000L

/**
 * This screen's log tag.
 *
 * Was a string literal on each of its eighteen log lines (some in HomeViewModel,
 * which owns the same capture vocabulary), so the trailer stack's Home-side
 * lines could only be grepped by spelling, six times over across the stack. The
 * VALUE is the long-standing one, so existing captures and filters keep working.
 */
private const val TAG = "HOME_HERO"

/**
 * The most frames the top bar's focus hand-off keeps asking for focus before it
 * gives up, loudly.
 *
 * This is a runaway guard, not a budget the way a menu's hand-back is a budget
 * for the landing DOWN to a card (see [rememberFocusHandBack]). The hand-off
 * into the bar now runs
 * for as long as the bar is showing and focus has not landed inside it, so the
 * only thing bounded here is a bar that can never take focus at all. Three
 * seconds at 60 fps is an order of magnitude past any fade the ask can race, and
 * reaching it logs (tag HOME_FOCUS) rather than vanishing: the old twelve-frame
 * budget expired silently and left the bar shown with the D-pad stranded.
 */
private const val HOME_TOP_BAR_DRIVE_MAX_FRAMES = 180

// The key families Home's own rail cards report their focus under (see
// [HomeViewModel.lastFocusedRailItemKey] and this screen's
// `railFocusRequesters`) are declared in HomeReturnFocus.kt, beside the row
// lookup the return restore uses: one spelling, so a card's key and the row it
// is found back on can never disagree.

/**
 * How long a Continue Watching resume waits for its stored stream id's root to
 * be re-verified before playing the id it already has.
 *
 * The same five-second budget the Detail screen's root await uses: a cold,
 * wrong id gets one TMDB lookup, a cached one answers instantly, and a slow or
 * unreachable TMDB keeps today's behavior rather than holding the D-pad.
 */
private const val CW_ROOT_VERIFY_TIMEOUT_MS = 5_000L

/**
 * How long a resume waits before Home's Continue Watching catch-up starts.
 *
 * Long enough to outlast the frame in which a player's result still has Home
 * composed (the result and the screen change both land in one resume), and
 * short enough that an ordinary return to Home cannot be seen to skip it. See
 * the ON_RESUME effect in the TV screen.
 */
private const val HOME_RESUME_CATCH_UP_DELAY_MS = 600L

private val HomeHeroHeight = 300.dp

private val RailTopContentPadding = 0.dp

// No bottom padding: a card's box already reserves [PosterFocusHeadroom] below
// the artwork for the focus glow and its 1.015 scale, so anything here is dead
// air charged against the next rail's title — which is exactly what made that
// title a row of dots at the panel edge. See [RailLanding] for the packing.
private val RailBottomContentPadding = 0.dp

internal val RailHorizontalStartPadding = 12.dp

// The numbers the landing is built from live in [RailLanding], together with
// the geometry they have to satisfy: which slack a focused rail gives up, and
// why the next rail's title has to come out of it. Named here so this screen
// keeps reading as one set of layout numbers.
private val RailSectionGap = RailLanding.SectionGap
private val RailHeaderFloor = RailLanding.HeaderFloor

private val HeroToFirstRailGap = 2.dp

// Hero clearlogo box (ContentScale.Fit inside). Collection (KB folder)
// manifests supply their own titleLogoUrl, which is frequently a wordmark
// that reads small at the shared size — render it noticeably larger.
// Internal since spec 2026-11-16 (B1): Spotlight's panel draws its wordmark in
// the SAME fixed box the hero uses, so "the logo you saw on the card" and "the
// logo in the panel it opens" are one size, one alignment and one fit rule.
internal val HeroLogoWidth = 300.dp
internal val HeroLogoHeight = 82.dp
private val CollectionHeroLogoWidth = 400.dp
private val CollectionHeroLogoHeight = 120.dp

private val PosterFocusHeadroom = 24.dp

internal val TvSafeAreaHorizontal = 12.dp
private val TvSafeAreaVertical = 0.dp

/**
 * Formats UpNextItem.remainingMinutes as "1h 12m left" / "42m left".
 *
 * Internal rather than private because the touch Home draws the same Continue
 * Watching card, and the two must not spell the same fact two ways.
 */
internal fun formatTimeLeft(remainingMinutes: Int?): String? {
    if (remainingMinutes == null || remainingMinutes < 0) return null

    val hours = remainingMinutes / 60
    val minutes = remainingMinutes % 60

    // Batch I1: position >= duration paints finished / 0m left, never a full
    // bar beside the total runtime.
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m left"
        hours > 0 -> "${hours}h left"
        else -> "${minutes}m left"
    }
}

/**
 * The D-pad presses that tell Home the viewer has taken over.
 *
 * The first of these after a fresh entry is the viewer's intent (see
 * `viewerMovedFocusSinceEntry`), which is what the Continue Watching landing is
 * gated on instead of where focus happened to rest: a default is not a choice,
 * whichever rail the framework left it on.
 *
 * Select counts - pressing it chooses whatever is under focus, the strongest
 * statement of intent there is. Back deliberately does not: it is not a
 * navigation step, and a Back that only dismisses an overlay has moved no focus.
 */
internal fun isHomeFocusMoveKey(key: Key): Boolean = when (key) {
    Key.DirectionUp,
    Key.DirectionDown,
    Key.DirectionLeft,
    Key.DirectionRight,
    Key.DirectionCenter -> true
    else -> false
}

/**
 * One measured item of the floating top-bar pill.
 *
 * Items are hand-rolled transparent capsules over the shared sliding
 * indicator layer. Each item reports its own bounds for the indicator and its
 * focus for the ring and the icon/label swap. Down still dismisses the bar
 * through the preview key handler the old chip carried.
 */
@Composable
private fun TopBarItem(
    itemKey: String,
    role: Role,
    contentDescription: String,
    selected: Boolean?,
    onFocused: (String) -> Unit,
    onBounds: (String, Rect) -> Unit,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (focused: Boolean) -> Unit
) {
    var focused by remember(itemKey) { mutableStateOf(false) }
    val interactionSource = remember(itemKey) { MutableInteractionSource() }
    val interactionModifier = if (selected != null) {
        Modifier.selectable(
            selected = selected,
            interactionSource = interactionSource,
            indication = null,
            role = role,
            onClick = onClick
        )
    } else {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            role = role,
            onClick = onClick
        )
    }
    Box(
        modifier = modifier
            .height(42.dp)
            .onGloballyPositioned { coordinates ->
                onBounds(itemKey, coordinates.boundsInParent())
            }
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused(itemKey)
            }
            .onPreviewKeyEvent { event ->
                if (
                    event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionDown
                ) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .clip(KBShapePill)
            .border(
                width = 2.dp,
                color = if (focused) KBAccent else Color.Transparent,
                shape = KBShapePill
            )
            .then(interactionModifier)
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
            },
        contentAlignment = Alignment.Center
    ) {
        content(focused)
    }
}

@Composable
private fun TopActionItem(
    destination: TopBarDestination,
    isCurrent: Boolean,
    onFocused: (String) -> Unit,
    onBounds: (String, Rect) -> Unit,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    TopBarItem(
        itemKey = destination.name,
        role = Role.Tab,
        contentDescription = destination.label,
        selected = isCurrent,
        onFocused = onFocused,
        onBounds = onBounds,
        onClick = onClick,
        onDismiss = onDismiss,
        modifier = modifier
    ) { focused ->
        val active = focused || isCurrent
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (active) {
                    destination.selectedIcon
                } else {
                    destination.unselectedIcon
                },
                contentDescription = null,
                tint = if (active) KBTextHi else KBTextLo,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = destination.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) KBTextHi else KBTextLo,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                if (isCurrent) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .background(KBAccent, CircleShape)
                    )
                }
            }
        }
    }
}

/**
 * The top bar's profile button: a 32dp avatar in a 44dp slot at the pill's
 * left end. It participates in the sliding indicator like any item, but never
 * carries a current-dot (it is a door, not a destination).
 */
@Composable
private fun TopProfileItem(
    name: String,
    avatarIndex: Int,
    customAvatarUrl: String?,
    onFocused: (String) -> Unit,
    onBounds: (String, Rect) -> Unit,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val itemContext = LocalContext.current
    val (avatarBg, avatarFg) = ProfileManager.AVATAR_COLORS[
        avatarIndex.coerceIn(0, ProfileManager.AVATAR_COUNT - 1)
    ]
    val avatarSize = 32.dp
    val avatarKind = AvatarRenderDiagnostics.kindOf(customAvatarUrl)
    var avatarAttempt by remember(customAvatarUrl) { mutableStateOf(0) }
    var avatarFailed by remember(customAvatarUrl, avatarAttempt) { mutableStateOf(false) }
    remember(customAvatarUrl) {
        decoderArbiter.noteAvatarUrl(customAvatarUrl)
        Unit
    }
    LaunchedEffect(customAvatarUrl, avatarFailed, avatarAttempt) {
        if (avatarFailed && customAvatarUrl != null && avatarAttempt < AVATAR_MAX_RETRIES) {
            delay(AVATAR_FAILED_RETRY_MS)
            AvatarRenderDiagnostics.recordRetry()
            avatarAttempt += 1
        }
    }

    TopBarItem(
        itemKey = "avatar",
        role = Role.Button,
        contentDescription = name,
        selected = null,
        onFocused = onFocused,
        onBounds = onBounds,
        onClick = onClick,
        onDismiss = onDismiss,
        modifier = modifier.width(44.dp)
    ) {
        if (customAvatarUrl != null && !avatarFailed) {
            key(customAvatarUrl, avatarAttempt) {
                AsyncImage(
                    model = remember(itemContext, customAvatarUrl, avatarAttempt) {
                        ImageRequest.Builder(itemContext)
                            .data(customAvatarUrl)
                            .crossfade(false)
                            .build()
                    },
                    contentDescription = null,
                    onSuccess = { AvatarRenderDiagnostics.recordSuccess(avatarKind) },
                    onError = {
                        AvatarRenderDiagnostics.recordError(avatarKind)
                        avatarFailed = true
                    },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(avatarSize)
                        .clip(CircleShape)
                        .border(1.dp, KBTextLo.copy(alpha = 0.18f), CircleShape)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(Color(avatarBg))
                    .border(1.dp, KBTextLo.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(1).uppercase(),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(avatarFg)
                )
            }
        }
    }
}

/**
 * The TV top bar: a centered wrap-content floating translucent pill with the
 * profile avatar, a divider, and Home, Search, TV Guide, Library, Settings as
 * one adjacent cluster. [currentDestination] marks where the viewer is with a
 * filled icon, a bright label and a small accent dot; focus is a separate cue
 * (sliding indicator + ring). Home is always present, on Home too.
 *
 * One composable serves both hosts (Home and TvTopBarOverlay), so the pill
 * geometry and surface values live here and only here.
 */
@Composable
internal fun TopActionBar(
    currentDestination: TopBarDestination?,
    onSearch: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchProfile: () -> Unit,
    firstActionFocusRequester: FocusRequester,
    onBarFocusChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenHome: () -> Unit
) {
    val activeProfile by
        ProfileManager.activeProfile
            .collectAsStateWithLifecycle()
    val profileName = activeProfile?.name?.takeIf { it.isNotBlank() } ?: "Profiles"

    val itemBounds = remember { mutableStateMapOf<String, TopBarIndicatorBounds>() }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val indicatorMotionMs = rememberMotionMs(180)
    val targetBounds = topBarIndicatorTarget(focusedKey, itemBounds)
    val indicatorLeft = remember { Animatable(0f) }
    val indicatorWidth = remember { Animatable(0f) }
    var indicatorSeeded by remember { mutableStateOf(false) }

    LaunchedEffect(targetBounds, indicatorMotionMs) {
        val target = targetBounds ?: return@LaunchedEffect
        if (topBarIndicatorShouldSnap(indicatorSeeded, indicatorMotionMs)) {
            indicatorLeft.snapTo(target.left)
            indicatorWidth.snapTo(target.width)
            indicatorSeeded = true
        } else {
            launch {
                indicatorLeft.animateTo(
                    targetValue = target.left,
                    animationSpec = tween(indicatorMotionMs, easing = KB_EASE)
                )
            }
            launch {
                indicatorWidth.animateTo(
                    targetValue = target.width,
                    animationSpec = tween(indicatorMotionMs, easing = KB_EASE)
                )
            }
        }
    }

    val density = LocalDensity.current
    val onFocused: (String) -> Unit = { key -> focusedKey = key }
    val onBounds: (String, Rect) -> Unit = { key, bounds ->
        val measured = TopBarIndicatorBounds(bounds.left, bounds.width)
        if (itemBounds[key] != measured) itemBounds[key] = measured
    }
    val destinationClicks = mapOf(
        TopBarDestination.HOME to {
            if (currentDestination == TopBarDestination.HOME) onDismiss() else onOpenHome()
        },
        TopBarDestination.SEARCH to onSearch,
        TopBarDestination.GUIDE to onOpenGuide,
        TopBarDestination.LIBRARY to onOpenLibrary,
        TopBarDestination.SETTINGS to onOpenSettings
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 40.dp, end = 40.dp, top = 20.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = Modifier
                .wrapContentWidth()
                .height(54.dp)
                .shadow(12.dp, KBShapePill)
                .clip(KBShapePill)
                .background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapePill)
                .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill)
        ) {
            Box(
                modifier = Modifier
                    .wrapContentSize()
                    .padding(6.dp)
            ) {
                if (indicatorSeeded) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(indicatorLeft.value.roundToInt(), 0) }
                            .width(with(density) { indicatorWidth.value.toDp() })
                            .height(42.dp)
                            .background(KBAccent.copy(alpha = 0.18f), KBShapePill)
                            .border(1.dp, KBAccent.copy(alpha = 0.35f), KBShapePill)
                    )
                }
                Row(
                    modifier = Modifier
                        .wrapContentSize()
                        // The bar's own report of where focus is: `hasFocus` is true for a
                        // node whose descendant holds it, so this covers every item and
                        // needs no per-item wiring. Home's hand-off reads it instead of
                        // trusting requestFocus()'s answer (see the hand-off effect).
                        .onFocusChanged { onBarFocusChanged(it.hasFocus) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TopProfileItem(
                        name = profileName,
                        avatarIndex = activeProfile?.avatarIndex ?: 0,
                        customAvatarUrl = activeProfile?.customAvatarUrl ?: activeProfile?.avatarData,
                        onFocused = onFocused,
                        onBounds = onBounds,
                        onClick = onSwitchProfile,
                        onDismiss = onDismiss
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(KBTextLo.copy(alpha = 0.18f))
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    TopBarDestination.entries.forEach { destination ->
                        TopActionItem(
                            destination = destination,
                            isCurrent = destination == currentDestination,
                            onFocused = onFocused,
                            onBounds = onBounds,
                            onClick = {
                                destinationClicks[destination]?.invoke()
                            },
                            onDismiss = onDismiss,
                            modifier = if (destination == TopBarDestination.HOME) {
                                Modifier.focusRequester(firstActionFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Human-readable origin of a resolved trailer source (host only, no signed URL). */
private fun heroSourceOrigin(source: PlayableSource): String =
    when (source) {
        is PlayableSource.Muxed ->
            "muxed host=" +
                (runCatching {
                    android.net.Uri.parse(source.url).host
                }.getOrNull() ?: "?")

        is PlayableSource.Adaptive ->
            "adaptive videoHost=" +
                (runCatching {
                    android.net.Uri.parse(source.videoUrl).host
                }.getOrNull() ?: "?") +
                " audioHost=" +
                (runCatching {
                    android.net.Uri.parse(source.audioUrl).host
                }.getOrNull() ?: "?")
    }

/**
 * How long a trailer that has NOT yet rendered a frame may sit before the
 * hero gives up and shows the backdrop.
 *
 * This one exists only to keep a blank hero from hanging on a source that
 * never starts, so it stays short.
 */
private const val HeroTrailerStartGraceMs = 8_000L

/**
 * How long a player that is already PLAYING may go without painting a frame
 * before its owner is told (see `onNoVideoFrame`).
 *
 * A trailer's first frame normally lands well inside this. The bound exists
 * because a still held over the player until the first frame is a cover for a
 * brief gap, and a cover with no upper bound is a MASK: the 2026-11-12
 * Spotlight report is exactly that - the trailer mounted, resolved, played
 * (audio audible) and the panel's still never lifted, because the one event
 * that lifts it never arrived. One second is long enough for a healthy first
 * frame on this hardware and short enough that the viewer never watches a
 * playing trailer through a photograph.
 */
internal const val HeroTrailerFrameGraceMs = 1_000L

/**
 * How long an already-playing trailer may sit in a mid-play re-buffer before
 * the hero gives up and crossfades back to the backdrop.
 *
 * A trailer that has started is not a blank screen, and YouTube's 1 MB-chunked
 * googlevideo streams re-buffer routinely. The old 5 s grace killed healthy
 * trailers mid-play — the "trailers keep stopping" report. Thirty seconds is
 * long enough for a chunk to come back on a slow link while still bounding a
 * genuinely dead stream.
 */
private const val HeroTrailerRebufferGraceMs = 30_000L

/**
 * How close to a trailer's END counts as "it finished".
 *
 * An error inside this window must not be retried: re-resolving a fresh signed
 * URL, remounting the player and re-preparing the media to replay the last two
 * seconds costs a visible blip and shows nothing new, when the hero can just
 * crossfade to the backdrop the way a clean ending does.
 */
internal const val HeroTrailerNearEndMs = 3_000L

/**
 * Whether a hero trailer that just failed should be retried from
 * [positionMs], or left ended.
 *
 * Pure, so the rule is unit tested without a player. A failure inside the last
 * [HeroTrailerNearEndMs] of a KNOWN duration means the trailer effectively
 * ended, so the hero falls back to the backdrop instead of replaying its tail.
 *
 * An UNKNOWN duration ([durationMs] <= 0, which is what ExoPlayer reports as
 * `C.TIME_UNSET`) RETRIES, and that is deliberate. An unknown duration means the
 * media never got far enough to report one, which is exactly the stale-signed-URL
 * failure the retry exists for: googlevideo 403s on the first chunk, long before
 * the container is read far enough to know how long the video is. Treating
 * "unknown" as "near the end" would therefore disable the fresh-URL retry in
 * the one case it was built for, and a once-playable trailer would stay dead
 * until its 6 h cache entry aged out.
 *
 * [isIdentityBlocked] is the other "do not retry" answer, and it is not an
 * arithmetic one: it is the shared classifier's verdict that YouTube refused
 * the client IDENTITY (a googlevideo 403 that the source's own mode ladder
 * already cycled every UA / range / ratebypass mode for). The 2026-10-18 field
 * log settles what a retry buys there: the one-shot retry re-resolved, got a
 * FRESH signed URL, and that URL 403'd on its very first request. Retrying a
 * refused identity cannot produce playback - only another mount, another
 * buffer, another failure - so a trailer treats it like the end of the clip and
 * crossfades to the backdrop. Every other failure keeps the retry, because a
 * fresh URL genuinely does recover those.
 */
internal fun shouldRetryHeroTrailerAfterError(
    positionMs: Long,
    durationMs: Long,
    isIdentityBlocked: Boolean = false
): Boolean {
    if (isIdentityBlocked) return false
    if (durationMs <= 0L) return true
    return durationMs - positionMs.coerceAtLeast(0L) >= HeroTrailerNearEndMs
}

/**
 * A resolved trailer plus the position its playback must start at, as ONE
 * value.
 *
 * The start position is only ever meaningful for the source it was resolved
 * for, so holding it in a second piece of state is holding a value that can
 * outlive its source - a foreground re-arm or an autoplay toggle would then seek
 * a FRESH resolve to a position left over from a previous playback session.
 * Swapping this object IS the consume: a new source arrives with its own start
 * position, or with 0.
 */
private data class SpotlightRenderSnapshot(
    val heroVisible: Boolean,
    val heroIndex: Int?,
    val heroHeightDp: Int?,
    val viewportHeightDp: Int,
    val firstIndex: Int,
    val firstOffset: Int,
    val itemCount: Int
)

internal data class HeroTrailerPlayback(
    val source: PlayableSource,
    val startPositionMs: Long = 0L
)

/**
 * The app's one inline trailer renderer: a pooled ExoPlayer in a `PlayerView`,
 * driven by the source [HeroTrailerPlayback] carries.
 *
 * Internal rather than private because the phone's Detail page draws it too - a
 * trailer pressed on that page plays in its hero, with the trailer settings
 * applied, exactly as Home's hero plays it - and a second implementation of
 * this stack (chunked googlevideo requests, the adaptive video+audio merge, the
 * start/re-buffer watchdogs, the identity-refusal handling) is how the two
 * would drift. The owner still owns the stops: a clean end, a failure and a
 * navigation away are the caller's callbacks here, not this composable's.
 */
@Composable
internal fun HeroInlineTrailerPlayer(
    source: PlayableSource,
    muted: Boolean,
    /**
     * Where playback starts. 0 for every normal play - this is only non-zero
     * for the one-shot retry after a mid-stream failure, where the trailer
     * picks up where it died instead of restarting.
     */
    startPositionMs: Long = 0L,
    modifier: Modifier = Modifier,
    /**
     * The player has drawn its FIRST frame. Until this is called the pooled
     * player's SurfaceView is an unpainted black rectangle - the hero keeps the
     * backdrop mounted over it until then (see HomeHero's crossfade), so the
     * trailer's first frame is what the crossfade reveals rather than the empty
     * surface behind it.
     */
    onFirstFrame: () -> Unit = {},
    /**
     * The player is READY and PLAYING but has painted no frame inside
     * [HeroTrailerFrameGraceMs]: audio is running and there is no picture to
     * show.
     *
     * This is the event `onFirstFrame` is not: `onRenderedFirstFrame` is the
     * frame's own report, and a surface/codec combination that never delivers
     * it leaves an owner holding its cover over a playing trailer forever (the
     * 2026-11-12 Spotlight panel). The owner is told so it can lift the cover
     * and show the surface it was hiding - and, if the picture never arrives,
     * stop presenting an audio-only playback as a trailer.
     *
     * Fired at most once per mount, and never after [onFirstFrame]. The default
     * does nothing, so every surface that has no cover of its own (the TV Home
     * hero, the phone's Home hero and Detail hero) is unchanged.
     */
    onNoVideoFrame: (positionMs: Long) -> Unit = {},
    onEnded: () -> Unit = {},
    /**
     * Playback failed; [positionMs] is where it failed, read while the player
     * still had the media loaded (see the error handler). Never called for a
     * failure in the last [HeroTrailerNearEndMs] of the trailer, because there
     * is nothing worth resuming there.
     */
    onFailed: (positionMs: Long) -> Unit = {},
    /**
     * The player STALLED: no first frame inside [HeroTrailerStartGraceMs], or no
     * recovery from a mid-play re-buffer inside [HeroTrailerRebufferGraceMs].
     *
     * A stall is a death, not a completion - the trailer did not play - so it is
     * reported apart from [onEnded]. The watchdog used to call [onEnded], which
     * made a stall-fired end indistinguishable at the owner from a natural
     * STATE_ENDED, and the shape then got no retry at all (the code names this
     * as one "the identity classifier never sees").
     *
     * The default is the old behaviour, so every surface that does not plan a
     * retry for it (the phone's Detail hero, its Home hero) keeps dropping the
     * source exactly as before.
     */
    onStalled: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> onEnded() },
    /**
     * YouTube refused the client identity for this playback (see
     * [isYouTubeIdentityBlocked]). The watch config has already been
     * invalidated by the time this fires.
     *
     * Returns whether the owner took its one client-exclusion re-resolve. The
     * refusal is NOT an identity verdict on the 2026-10-22 evidence - the same
     * signed URL served bytes=0-0, 0-1M and 0-<pos> while every offset read was
     * refused - so the owner is asked first, and only the owner knows whether a
     * replacement is still owed (Home's retry plan, the Detail
     * page's class ladder). [durationMs] is passed so the owner can stamp the
     * death line the diagnostics report reads.
     */
    onIdentityBlocked: (positionMs: Long, durationMs: Long) -> Boolean = { _, _ -> false },
    /**
     * The media's own clock, reported on state changes only (never per frame).
     *
     * Exists for the death line: the ordinary `onFailed` callback carries the
     * position but no duration, and a capture that cannot see how long the
     * trailer was cannot tell "died near the end" from "died at 20 s of 140" -
     * and an identical replay's skip needs the length to convert its 1 MB chunk
     * into media time. Every existing caller ignores it (the default), so no
     * surface's behaviour changes.
     */
    onProgress: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    /**
     * The trailer's video id, for the watchdog's log line and the chunk-death
     * record ONLY (never a URL, never a token). The hero passes the same key its
     * `trailer.death` line records so a capture can join the two artifacts, and
     * the mobile Detail hero passes it too - a line that says `video=?` joins to
     * nothing.
     */
    videoId: String? = null
) {
    val context = LocalContext.current
    // One pooled player for every hero trailer: renderer initialization is
    // the expensive part of ExoPlayer startup, so TrailerPlayerPool hands
    // back the same instance across focus changes and this composable only
    // swaps the MediaSource. (remember(source) used to rebuild the whole
    // player on every resolved-source change.)
    // The owner the autoplay gate below reads. On a TV the app is frequently
    // only PAUSED behind the launcher rather than stopped, and the trailer
    // resolve is a network call that can outlive the Home press - so a trailer
    // that mounts AFTER the ON_PAUSE below already fired would otherwise start
    // playing over the launcher. The mount therefore decides whether to
    // autoplay from the owner's CURRENT state, not from an event it may have
    // missed (see the ON_PAUSE effect further down).
    val lifecycleOwner = LocalLifecycleOwner.current

    val exoPlayer = remember {
        TrailerPlayerPool.acquire {
            // SplitModeRenderersFactory, not a plain DefaultRenderersFactory: it
            // is what installs the downmix sink/processor, and the pipeline only
            // has to fold a >8-channel FLTP layout down to the output's channel
            // count for libswresample's swr_convert not to overflow its output
            // buffer (the ANDROID-Z SIGSEGV). A trailer is almost always <=5.1,
            // but "almost always" is not a guard - a stray 7.1 trailer would
            // crash Home the same way it once crashed the player. Same factory
            // the full player builds, same extension-renderer mode it used to
            // have (ON), so audio behavior is unchanged.
            val renderersFactory =
                SplitModeRenderersFactory(
                    context.applicationContext,
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                )

            ExoPlayer.Builder(context.applicationContext, renderersFactory)
                .setLoadControl(
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(2_000, 12_000, 500, 1_000)
                        .build()
                )
                .build()
        }
    }

    DisposableEffect(exoPlayer, source) {

        // Fire TV suppresses debug logs, so surface what the player actually
        // receives -- this proves which resolver produced the source.
        Log.w(
            TAG,
            "Hero player mounting with source: " + heroSourceOrigin(source)
        )

        // Which data source plays a trailer is a property of the SOURCE's
        // client, not of the surface (see `trailerDataSourceFactory`): a
        // token-free pick plays through the stock HTTP loader - its URL needs no
        // token, so it must not be chunked - and a gated pick keeps the chunker,
        // which is built around googlevideo's bounded-range behaviour. The
        // resolved source carries the UA of the client that signed its URL, so
        // both paths present the right identity.
        val mediaSourceFactory =
            DefaultMediaSourceFactory(
                // The video id is diagnostics only, and it is passed rather than
                // read off the URL: googlevideo's `id` is YouTube's opaque id, so
                // a chunk death keyed on it could never be matched to the
                // `trailer.death` line this player's owner writes.
                trailerDataSourceFactory(source, videoId),
                DefaultExtractorsFactory()
            )

        when (source) {
            is PlayableSource.Muxed -> {
                val mediaItem = MediaItem.Builder()
                    .setUri(source.url)
                    .apply {
                        if (source.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                            setMimeType(MimeTypes.APPLICATION_M3U8)
                        }
                    }
                    .build()
                exoPlayer.setMediaSource(
                    mediaSourceFactory.createMediaSource(mediaItem)
                )
            }

            is PlayableSource.Adaptive -> {
                // Adaptive streams are video-only: the audio URL MUST be
                // merged in or the trailer plays silently. Same pattern
                // the fullscreen player uses (NativePlayerActivity).
                // Both URLs are googlevideo, so the chunked factory
                // serves both.
                val videoSource = mediaSourceFactory
                    .createMediaSource(MediaItem.fromUri(source.videoUrl))
                val audioSource = mediaSourceFactory
                    .createMediaSource(MediaItem.fromUri(source.audioUrl))
                exoPlayer.setMediaSource(MergingMediaSource(videoSource, audioSource))
            }
        }

        exoPlayer.repeatMode = Player.REPEAT_MODE_OFF
        exoPlayer.volume = if (muted) 0f else 1f
        // A trailer shows no subtitles, inline as well as fullscreen
        // (2026-12-07). Re-asserted on EVERY mount rather than once when the
        // pooled player is built: the instance is shared across hero crossfades
        // and Detail's hero, so anything that ever re-enabled text on it would
        // otherwise stay enabled for the next trailer. A default-flagged HLS
        // caption rendition would then paint itself over the hero.
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        // Only autoplay while the owner is still started: mounting into a
        // paused/stopped app (the resolve finished behind the launcher) leaves
        // the pool silent until HomeHero's resume epoch re-resolves it.
        exoPlayer.playWhenReady =
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        exoPlayer.prepare()

        // Resume point for the post-failure retry. After prepare(), so the seek
        // applies to the media just set (a seek before prepare is dropped with
        // the timeline), and only when there is one: a first play never seeks.
        if (startPositionMs > 0L) {
            exoPlayer.seekTo(startPositionMs)
        }

        onDispose {
            // Intentionally empty: during a crossfade this instance can be
            // the OUTGOING content while the incoming one already prepared
            // new media on the shared pooled player, so a stop here would
            // kill the new trailer. HomeHero owns the stops instead (backdrop
            // transitions, ON_STOP, navigation teardown).
        }
    }

    // Volume tracks the mute toggle without re-prepping media (re-prepping
    // would restart the trailer from the beginning mid-viewing).
    DisposableEffect(exoPlayer, muted) {
        exoPlayer.volume = if (muted) 0f else 1f
        onDispose { }
    }

    // Backgrounding the app (TV Home press, input switch) does not dispose the
    // composition, so the DisposableEffect cleanups above never run and the
    // trailer audio keeps playing over other apps. PAUSE - not STOP - is what
    // is handled: Fire OS often leaves the app merely paused behind its
    // launcher (no stop at all), and ON_PAUSE precedes ON_STOP wherever the
    // activity really does stop, so one handler covers both. The resume epoch
    // in HomeHero re-resolves and re-preps it when the app returns.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        TrailerPlayerPool.pauseCurrent()
    }

    DisposableEffect(exoPlayer, source) {
        val handler = android.os.Handler(
            android.os.Looper.getMainLooper()
        )

        // When this player mounted, for the watchdog's elapsed field.
        val mountedAtMs = android.os.SystemClock.elapsedRealtime()

        // Which budget is armed: the short start grace until a frame plays, the
        // long rebuffer grace after. Both arms used to log the same sentence, so
        // a capture could not say which one gave up on the trailer.
        var watchdogBudget = "start"

        var startedPlaying = false

        // The picture, as this mount knows it: whether the video track has
        // been seen at all, whether a frame reached the surface, and whether a
        // picture-less playback has already been reported to the owner.
        var videoTrackPresent = false
        var frameReported = false
        var noVideoReported = false

        /**
         * The frame watch: armed the moment playback RUNS, and the answer to
         * "playing but nothing painted". `onRenderedFirstFrame` is the frame's
         * own event, but it is not guaranteed to arrive for every surface or
         * codec combination - and when it does not, a cover held until it is
         * held forever. The owner is told instead of being left to guess.
         */
        val frameWatchdog = object : Runnable {
            override fun run() {
                if (frameReported || noVideoReported) return
                if (!exoPlayer.isPlaying) return
                noVideoReported = true
                val positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                Log.w(
                    TAG,
                    "Inline trailer playing with no video frame after " +
                        "${HeroTrailerFrameGraceMs}ms (video=${videoId ?: "?"} " +
                        "track=$videoTrackPresent positionMs=$positionMs); " +
                        "reporting a picture-less playback to the owner"
                )
                onNoVideoFrame(positionMs)
            }
        }

        // Watchdog with two budgets: a short one before the first frame
        // (so the hero never hangs on a blank gray screen), and a much
        // longer one for a mid-play re-buffer (so a healthy trailer is not
        // killed at the first hiccup).
        val watchdog = object : Runnable {
            override fun run() {
                val state = exoPlayer.playbackState
                val playing = exoPlayer.isPlaying
                if (state != Player.STATE_READY || !playing) {
                    // Read position/duration BEFORE onEnded(): dropping the
                    // source hands the pooled player back, and a released
                    // player reports 0 at both.
                    val positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val durationMs = exoPlayer.duration
                    Log.w(
                        TAG,
                        "Inline trailer stuck (state=$state playing=$playing " +
                            "startedPlaying=$startedPlaying budget=$watchdogBudget " +
                            "elapsedMs=${android.os.SystemClock.elapsedRealtime() - mountedAtMs} " +
                            "video=${videoId ?: "?"} positionMs=$positionMs " +
                            "durationMs=${if (durationMs > 0L) durationMs else -1L}); " +
                            "handing to the owner's stall handling"
                    )
                    onStalled(positionMs, durationMs)
                }
            }
        }

        val listener =
            object : Player.Listener {
                override fun onPlaybackStateChanged(
                    playbackState: Int
                ) {
                    if (playbackState == Player.STATE_ENDED) {
                        handler.removeCallbacks(watchdog)
                        onEnded()
                    } else if (playbackState == Player.STATE_READY && exoPlayer.isPlaying) {
                        startedPlaying = true
                        handler.removeCallbacks(watchdog)
                        handler.removeCallbacks(frameWatchdog)
                        handler.postDelayed(frameWatchdog, HeroTrailerFrameGraceMs)
                        onProgress(
                            exoPlayer.currentPosition.coerceAtLeast(0L),
                            exoPlayer.duration
                        )
                    } else if (playbackState == Player.STATE_BUFFERING && startedPlaying) {
                        // Re-buffer mid-playback: give it the long grace before
                        // falling back to the backdrop.
                        watchdogBudget = "rebuffer"
                        handler.removeCallbacks(watchdog)
                        handler.postDelayed(watchdog, HeroTrailerRebufferGraceMs)
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) {
                        startedPlaying = true
                        handler.removeCallbacks(watchdog)
                        handler.removeCallbacks(frameWatchdog)
                        handler.postDelayed(frameWatchdog, HeroTrailerFrameGraceMs)
                        // The duration is only known once the container has been
                        // read, which is exactly here.
                        onProgress(
                            exoPlayer.currentPosition.coerceAtLeast(0L),
                            exoPlayer.duration
                        )
                    }
                }

                override fun onRenderedFirstFrame() {
                    // The surface has a real frame on it now, so the hero can
                    // drop the backdrop it was holding over the (until now
                    // black) player surface.
                    if (frameReported) return
                    frameReported = true
                    onFirstFrame()
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    // Not a painted frame, so it must not lift a cover early -
                    // it is the proof the video TRACK exists, which is what
                    // tells the frame watch's report apart from "this media has
                    // no video at all".
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        videoTrackPresent = true
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    // A failed trailer must never leave a blank hero:
                    // fall back to the backdrop image immediately, then
                    // give the caller one shot at re-resolving a fresh
                    // signed URL (googlevideo URLs can go stale mid-stream).
                    //
                    // Read where it died FIRST. onEnded() drops the source,
                    // which hands the pooled player back for reuse, and a
                    // released player reports position 0 - so a position read
                    // after the fallback would resume every retry from the
                    // top, which is the whole bug this fixes.
                    val positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val durationMs = exoPlayer.duration
                    Log.e(
                        TAG,
                        "Inline trailer playback failed: ${error.errorCodeName} " +
                            "at ${positionMs}ms of " +
                            (if (durationMs > 0L) "${durationMs}ms" else "unknown length"),
                        error
                    )
                    // A player-visible 403 is not a mode mismatch: the chunked
                    // source already cycled every client UA / ratebypass /
                    // bounded-range mode and every one was refused, which means
                    // YouTube is refusing the client IDENTITY (the cached
                    // watch config's visitor data). Re-resolving with that same
                    // identity would only re-sign a URL it already said no to,
                    // so the config goes first and the next resolve - whenever
                    // the hero naturally makes one - fetches a fresh visitor.
                    // Deliberately 403-on-googlevideo only: a timeout, a 5xx or
                    // an addon host's own refusal keeps the cached identity and
                    // the ordinary retry.
                    val identityBlocked = error.isYouTubeIdentityBlocked()
                    var resumeRequested = false
                    if (identityBlocked) {
                        InnerTubeExtractor.invalidateConfig()
                        // The owner decides, because the one-attempt budget for
                        // a trailer is its state, not this composable's: one
                        // client-exclusion re-resolve is worth spending, a
                        // second one on the same clip is not.
                        resumeRequested = onIdentityBlocked(positionMs, durationMs)
                    }
                    handler.removeCallbacks(watchdog)
                    onEnded()
                    if (
                        shouldRetryHeroTrailerAfterError(
                            positionMs,
                            durationMs,
                            isIdentityBlocked = identityBlocked
                        )
                    ) {
                        onFailed(positionMs)
                    } else if (identityBlocked) {
                        // Ambient content: a refusal the app cannot fix has to
                        // be invisible. The backdrop is already up (onEnded
                        // above), there is no error card or spinner anywhere on
                        // this path, and not retrying is what removes the
                        // re-mount / re-buffer stutter the field log recorded.
                        //
                        // When the owner DID take its one client-exclusion
                        // resume, the re-mount is deliberate and the line says
                        // so - a capture must not read the recovery as the old
                        // "skipped" path.
                        Log.w(
                            TAG,
                            if (resumeRequested) {
                                "Trailer refused by YouTube for this identity; " +
                                    "re-resolving once with another client"
                            } else {
                                "Trailer refused by YouTube for this identity; " +
                                    "skipping the retry and leaving the backdrop up"
                            }
                        )
                    } else {
                        Log.w(
                            TAG,
                            "Trailer failed ${durationMs - positionMs}ms from the end; " +
                                "letting it end instead of replaying its tail"
                        )
                    }
                }
            }

        exoPlayer.addListener(listener)

        // A POOLED player is warm (the Spotlight paste says `state=cached
        // source=warm`), so playback can already be running by the time this
        // listener attaches - the frame watch must not depend on an event this
        // mount may have missed being told about.
        if (exoPlayer.isPlaying) {
            handler.removeCallbacks(frameWatchdog)
            handler.postDelayed(frameWatchdog, HeroTrailerFrameGraceMs)
        }

        // Give the trailer the short start budget to render a first frame;
        // if it hasn't, fall back to the backdrop.
        handler.postDelayed(watchdog, HeroTrailerStartGraceMs)

        onDispose {
            handler.removeCallbacks(watchdog)
            handler.removeCallbacks(frameWatchdog)
            exoPlayer.removeListener(listener)
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode =
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM

                setShutterBackgroundColor(
                    android.graphics.Color.TRANSPARENT
                )

                player = exoPlayer
                keepScreenOn = true
                // Nothing may draw captions over the hero: the text track is
                // disabled above, and the view's own cue surface is hidden with
                // it (2026-12-07).
                subtitleView?.visibility = android.view.View.GONE
            }
        },
        modifier = modifier
    )
}

/**
 * The one hero bitmap this draw site keeps warm (0.9.399, coverage).
 *
 * [hold] runs on every successful draw. When the hero has moved to a new URL,
 * the entry the previous one wrote is removed from the memory cache - so a walk
 * that passes eight heroes leaves one behind, not eight, and every hero the
 * viewer comes back to is still a hit.
 *
 * Removal rather than a smaller entry: the entry IS the hero's own decode, and
 * a second size would be a second decode of the same picture.
 */
private class HeroHeldBitmap {
    // Batch 4: hold the last TWO hero bitmaps in LRU order. The old one-entry
    // holder evicted A the moment B drew, so A -> B -> A re-decoded A.
    private val held = object : LinkedHashMap<String, MemoryCache.Key>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MemoryCache.Key>?): Boolean =
            size > HERO_HELD_BITMAP_LIMIT
    }

    fun hold(
        context: android.content.Context,
        url: String?,
        key: MemoryCache.Key?
    ) {
        if (url.isNullOrBlank() || key == null) return
        val cache = SingletonImageLoader.get(context.applicationContext).memoryCache
        val previous = held.remove(url)
        if (previous != null && previous != key) cache?.remove(previous)
        held[url] = key
        while (held.size > HERO_HELD_BITMAP_LIMIT) {
            val iterator = held.entries.iterator()
            if (!iterator.hasNext()) break
            val evicted = iterator.next()
            iterator.remove()
            cache?.remove(evicted.value)
        }
    }
}

private const val HERO_HELD_BITMAP_LIMIT = 2

/**
 * The hero's backdrop art, as one composable.
 *
 * It is drawn in TWO places - as the whole hero when no trailer is resolved,
 * and as the layer held over the trailer player until its first frame renders -
 * so it lives here rather than being written out twice.
 *
 * 1280x720, not 1920x1080: the hero draws at roughly 1150x520, so the extra
 * pixels were never on screen - they only doubled the bitmap (8 MB of
 * ARGB_8888) and the decode/upload for every new backdrop a settled focus
 * brought in. Visually identical at the size it renders. The Home hero backdrop
 * is the one image the whole screen is built around, so it keeps the fade.
 *
 * ONE held entry (0.9.399, coverage): the hero keeps the bitmap it is drawing
 * and drops the one it replaced. See [HeroHeldBitmap].
 *
 * Both extremes before this were measured, and both were wrong. Every draw
 * writing: the build-389 walk ended at `image cache: 47MB of 48MB hero=28MB/8`
 * - eight 1280x720 entries, 3.5MB each, holding 58% of a cache the rail's own
 * tiles (~0.38MB) were being evicted from. Nothing writing (0.9.393,
 * `READ_ONLY`): the 2026-11-19 walk ended at `hero=10MB/3` with `hits=0
 * misses=17`, because the draw on screen left nothing behind for the walk back.
 *
 * Disk and network stay enabled either way: the next visit to that hero reads
 * the decoded bitmap from disk rather than fetching it again, which is what the
 * prefetch half already pays for.
 */
@Composable
private fun HeroBackdropArt(url: String?, switchKey: String? = null) {
    val context = LocalContext.current
    val held = remember { HeroHeldBitmap() }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val drawWidthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
    val drawHeightPx = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
    // Batch 4: decode-to-box measured × density. Report the box so the warm
    // asks Coil for the same (url, size) entry this draw reads.
    if (drawWidthPx > 0 && drawHeightPx > 0) {
        HeroDrawSize.update(drawWidthPx, drawHeightPx)
    }
    AsyncImage(
        model = remember(url, drawWidthPx, drawHeightPx) {
            if (!url.isNullOrBlank()) {
                com.kennyb1201.kbstream.ui.components.decoderArbiter.noteHeroUrls(listOf(url))
            }
            ImageRequest.Builder(context)
                .data(url)
                .size(drawWidthPx, drawHeightPx)
                // The one surface on this screen that may use hardware bitmaps:
                // the loader default is software, and a rail's worth of hardware
                // tiles is what left 53MB of dead-but-alive pixels outside the
                // cache budget on the TCL (see BackdropArt).
                .allowBackdropHardware(context)
                // F6 (spec 2026-11-16, scrolling round three): ONE buffer.
                //
                // Coil's crossfade blends the OUTGOING and INCOMING drawables,
                // so both 1280x720 bitmaps (8 MB each, ARGB_8888) are held for
                // the length of the fade, with a per-frame alpha draw on top -
                // on every settled hero change, beside the resolve and the
                // decode that change already pays. The outgoing is now dropped
                // the moment the incoming is ready, which at rest is invisible:
                // the near-field warm has already decoded this bitmap, so the
                // swap is the same one-frame handover the rail tiles make (and
                // why they never crossfade either).
                .crossfade(false)
                .build()
        },
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
        alignment = Alignment.Center,
        // Dig four §1c: count the hero DRAW where it is drawn. The app-wide
        // loader funnel counts a decode by pixel width alone, so it cannot say
        // whether a 1280x720 decode was this draw, Detail's, Actor's, or a warm
        // that was never displayed. Fires for a memory hit too: the question is
        // what the hero had to draw, not what it had to decode.
        // F5 (spec 2026-11-17): Coil's own answer for this draw, so the paste
        // can say whether the walk landed on art the lookahead had decoded or
        // paid a fresh one. A memory hit is a warm the walk actually reached.
        onSuccess = { state ->
            // Coil hands back the key it wrote under, so the entry this draw
            // replaced can be removed without reconstructing Coil's key.
            held.hold(context, url, state.result.memoryCacheKey)
            val fromMemory = state.result.dataSource == coil3.decode.DataSource.MEMORY_CACHE
            ImageLoadTrace.noteHeroDraw(fromMemory)
            // The other end of the `hero.switch` sample (2026-12-10, F1): the
            // ViewModel notes when focus settled, this notes when the art the
            // viewer is waiting for is actually on screen. Keyed by title, not
            // by url - the url drawn is the display site's (an override or the
            // full-resolution upgrade), and the sample is about the title.
            HeroSwitchTrace.drawn(switchKey, fromMemory)
        }
    )
    }
}


/**
 * A clear logo, drawn to fill the box it is given - the hero's, and now the
 * Spotlight panel's too (spec 2026-11-15).
 *
 * ONE drawer, not two: the panel's title box reuses this rather than growing a
 * second image loader with its own fit, fallback and dark-mark handling.
 *
 * The trailing parameters exist for that reuse and change nothing for the
 * hero (their defaults are the hero's own behaviour):
 *
 * - [showPlaceholder] false tells this NOT to draw its own stand-in name, for a
 *   caller that already has the name on screen underneath (the panel keeps its
 *   title Text in the box to size it, and that Text is the fallback);
 * - [onPainted] reports the moment the art actually paints, which is what lets
 *   that caller hide its Text under the logo (and only then);
 * - [boxWidth]/[boxHeight] are the box the mark is drawn in, which is also the
 *   size its decode is requested at (the panel's box is the default).
 *
 * The name standing in while the art loads - and staying up for good if it fails
 * - is unchanged: that is [artPainted] and it is what makes S5 true for both
 * callers.
 */
@Composable
internal fun HeroClearLogo(
    url: String,
    name: String,
    modifier: Modifier = Modifier,
    /**
     * The title's TMDB id, for the draw trace only - it changes nothing about
     * the request, the decode or the tint. Both callers have it in scope; a
     * caller that genuinely does not leaves it null and the trace says
     * `tmdb=none` rather than inventing one.
     */
    tmdbId: Int? = null,
    /** Draw the name while the art loads. False when the caller draws it itself. */
    showPlaceholder: Boolean = true,
    /** Called with true the first time the art paints (never with false). */
    onPainted: (Boolean) -> Unit = {},
    /**
     * The box this mark is DRAWN in, in dp - the size the decode is asked for
     * (2026-12-05, the soft-wordmark report).
     *
     * Both callers draw the mark in a fixed box: the hero's `heroLogoWidth` x
     * `heroLogoHeight` and the panel's [HeroLogoWidth] x [HeroLogoHeight]. The
     * request used to state no size, so Coil resolved one from whatever
     * constraints the layout reported while the art loaded. In the panel that is
     * the worst moment of its life: the panel is a fixed-height block whose 16:9
     * backdrop sits above the title, so for the first frames the title box is
     * measured with almost no height left. The field paste (0.9.671) caught the
     * result - `herologo: tmdb=772 ... size=99x35` drawn into a 600x164 box, a
     * 6x upscale - and the photo showed it.
     *
     * So the decode is the box's own pixels, independent of the animating
     * layout, exactly as the panel's backdrop states its `stillDecodeSize`. A
     * request larger than the drawn box only costs a downscale; smaller is the
     * blur.
     */
    boxWidth: Dp = HeroLogoWidth,
    boxHeight: Dp = HeroLogoHeight
) {
    val context = LocalContext.current
    val logoPaintedBefore = remember(url, context) {
        HeroLogoWarm.wasPainted(context, url)
    }
    var logoIsDark by remember(url) { mutableStateOf(HeroLogoWarm.peekDark(url) ?: false) }
    // The box in the pixels it is drawn at: dp rounded by the same density the
    // box lays out with, so this holds at every TV and phone density.
    val density = LocalDensity.current
    val decodeWidthPx = remember(density, boxWidth) {
        with(density) { boxWidth.roundToPx() }.coerceAtLeast(1)
    }
    val decodeHeightPx = remember(density, boxHeight) {
        with(density) { boxHeight.roundToPx() }.coerceAtLeast(1)
    }
    HeroDrawSize.updateLogo(decodeWidthPx, decodeHeightPx)
    val scope = rememberCoroutineScope()
    // The file this draw is about, masked the way the player's `LOGO:` lines
    // mask it (host + bounded path, no query): the shape IS the identity, and a
    // paste is public. Computed once per URL, beside the request it names.
    val logoShape = remember(url) {
        val shape = logoLaunchShape(url)
        "${shape.host}${shape.path}"
    }
    // One request per URL, not per hero recomposition. The hero recomposes on
    // every focus step; rebuilding the request re-executed Coil's request and
    // reset the painter's state each time (a memory hit, but churn on the
    // surface that also drives the crossfade).
    val baseLogoFadeMs = rememberMotionMs(KB_HERO_FADE_MS)
    val heroLogoFadeMs = if (logoPaintedBefore) 0 else baseLogoFadeMs
    // Has the art actually PAINTED? A logo URL that exists is not a logo on
    // screen: the fetch takes a moment, and it is a fetch again whenever Coil's
    // decoded-bitmap cache has been dropped (which is this device's normal
    // state - see com.kennyb1201.kbstream.data.memory.releaseImageMemoryCache),
    // or when the hero is the first thing in the session to want that art. The
    // blank box that left is the same one the 404 case below was fixed for, and
    // the same bug the pre-playback splash had: a title that is missing and
    // then there on the next load, because that one is a cache hit.
    var artPainted by remember(url) { mutableStateOf(logoPaintedBefore) }

    // The caller hands this a fixed box (see heroLogoWidth/heroLogoHeight), so
    // the name can stand in the space the logo will take and nothing under it
    // moves when the art lands. The name staying up IS the failure case, which
    // is what the removed loadFailed branch used to do by hand.
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (!artPainted && showPlaceholder) {
            Text(
                text = name,
                color = KBTextHi,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }

        AsyncImage(
            model = remember(url, context, decodeWidthPx, decodeHeightPx) {
                ImageRequest.Builder(context)
                    .data(url)
                    // The box, not the layout's current constraints: a wordmark
                    // decoded at the tightest frame of the panel's life is the
                    // 99x35 bitmap the field paste caught (2026-12-05).
                    .size(decodeWidthPx, decodeHeightPx)
                    .crossfade(heroLogoFadeMs)
                    .allowRgb565(false)
                    // B2: the hero logo draw is the priority decoder lane.
                    .build()
            },
            contentDescription = name,
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                HeroLogoWarm.markPainted(url)
                artPainted = true
                onPainted(true)
                // Downscale, sample and luminance-sum the bitmap OFF the main
                // thread: this runs on the hero's focus path (every logo
                // change), and the analysis is real bitmap work that hitched
                // the frame it landed on. The tint arrives a frame later at
                // most, which is the same visual result without the stall.
                val image = state.result.image
                val dataSource = state.result.dataSource
                scope.launch {
                    // The bitmap is materialized ONCE and both the verdict and
                    // the trace read it: the draw trace exists to say whether a
                    // slab is the decode's fault, so it has to report the very
                    // bitmap this paint drew.
                    val (bitmap, dark) = withContext(Dispatchers.Default) {
                        val drawn = runCatching { image.toBitmap() }.getOrNull()
                        // Batch 4: memo the dark-verdict by URL so A -> B -> A
                        // does not rerun the bitmap analysis.
                        val memo = HeroLogoWarm.peekDark(url)
                        val verdict = if (memo != null) {
                            memo
                        } else if (drawn == null) {
                            false
                        } else {
                            runCatching { isDarkMonochromeArtwork(drawn) }
                                .getOrDefault(false)
                        }
                        if (memo == null && drawn != null) {
                            HeroLogoWarm.memoDark(url, verdict)
                        }
                        drawn to verdict
                    }
                    logoIsDark = dark
                    // Recorded AFTER the verdict so the tint lands in the same
                    // line, and inside this coroutine because the bitmap it
                    // reports is already here (spec 2026-11-24, F2). A failed
                    // analysis is not a missing entry: it records tint=no.
                    HeroLogoTrace.recordDraw(
                        tmdbId = tmdbId,
                        shape = logoShape,
                        layer = heroLogoLayer(dataSource),
                        width = bitmap?.width ?: 0,
                        height = bitmap?.height ?: 0,
                        config = bitmap?.config?.name ?: "none",
                        tint = dark
                    )
                }
            },
            // A failed load keeps the name standing in (by design), so without
            // this the paste could not tell a failed logo from a title TMDB
            // holds no wordmark for (spec 2026-11-24, F3).
            onError = { state ->
                HeroLogoTrace.recordFailure(
                    tmdbId = tmdbId,
                    shape = logoShape,
                    reason = logoLoadFailureReason(state.result.throwable)
                )
            },
            colorFilter = if (logoIsDark) ColorFilter.tint(KBTextHi) else null,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Whether a clearlogo is dark lettering on a mostly transparent background, and so
 * wants the near-white tint to stay legible on the hero.
 *
 * The tint is SrcIn, which paints every opaque pixel one colour. That is right for
 * a wordmark and destructive for a full-bleed title card: TMDB's Chappelle's Show
 * logo is white letters on an opaque black background, so tinting it floods that
 * background near-white and leaves the letters white with it - a solid slab.
 *
 * The tint therefore only fires on a mostly-transparent image, where the letters
 * cover a minority of the box (spec 2026-11-24, the tint gate). A mostly-opaque
 * image is a title card and is drawn as-is, which is exactly what Detail does
 * with the same file.
 */
private fun isDarkMonochromeArtwork(bitmap: android.graphics.Bitmap): Boolean {
    val sample = android.graphics.Bitmap.createScaledBitmap(bitmap, 48, 24, true)
    var luminanceSum = 0L
    var saturationSum = 0L
    var count = 0L
    var transparent = 0L

    for (y in 0 until sample.height) {
        for (x in 0 until sample.width) {
            val pixel = sample.getPixel(x, y)
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha > 20) {
                val red = (pixel ushr 16) and 0xFF
                val green = (pixel ushr 8) and 0xFF
                val blue = pixel and 0xFF
                luminanceSum +=
                    (0.2126f * red + 0.7152f * green + 0.0722f * blue).toLong()
                saturationSum += (maxOf(red, green, blue) - minOf(red, green, blue)).toLong()
                count++
            } else {
                // The same alpha threshold as the opaque side, counted in the same
                // walk: a second pass over the sample would pay for the gate twice.
                transparent++
            }
        }
    }

    if (sample !== bitmap) sample.recycle()
    if (count == 0L) return false
    // The tint only ever applies to a wordmark. A full-bleed title card is opaque
    // almost everywhere - Chappelle's is 27% transparent, opaque mean luminance
    // 102 - while a wordmark's letters cover a minority of the box (Joey is 78%
    // transparent). Half is the empty band between those two classes; a dark
    // wordmark that lands under it merely draws untinted, which is the safe
    // direction, because the tint's failure is a white slab rather than a
    // legibility nit.
    val total = count + transparent
    if (transparent * 2 < total) return false

    return luminanceSum / count < 148L && saturationSum / count < 42L
}

/**
 * Coil's answer for this draw, in the vocabulary [HeroArtTrace.Layer] already
 * prints - so the draw line and the resolve line above it can be read side by
 * side in one paste (spec 2026-11-24, F1).
 *
 * MEMORY_CACHE and MEMORY are both "memory" to a report: whether Coil found a
 * decoded bitmap in its cache or drew one it had already decoded from that cache,
 * neither paid for a decode. Anything a future Coil adds answers [NONE] rather
 * than being reported as a layer this app never asked for.
 */
private fun heroLogoLayer(dataSource: coil3.decode.DataSource): HeroArtTrace.Layer =
    when (dataSource) {
        coil3.decode.DataSource.MEMORY_CACHE,
        coil3.decode.DataSource.MEMORY -> HeroArtTrace.Layer.MEMORY
        coil3.decode.DataSource.DISK -> HeroArtTrace.Layer.DISK
        coil3.decode.DataSource.NETWORK -> HeroArtTrace.Layer.NETWORK
        else -> HeroArtTrace.Layer.NONE
    }

/**
 * Public alias so KB FOLLOW_LAYOUT folder screens can render the exact
 * same hero (clearlogo, gradients, metadata, inline trailer) as Home —
 * keeping one implementation guarantees the two stay identical.
 */
@Composable
internal fun HomeHeroArtwork(
    preview: MetaPreview,
    meta: Meta?,
    tmdbDetail: TmdbDetail?,
    heroBackdropUrl: String?,
    heroLogoUrl: String?,
    trailerKey: String?,
    autoPlayTrailer: Boolean,
    muted: Boolean,
    heroHeight: Dp = HomeHeroHeight,
    heroLogoWidth: Dp = HeroLogoWidth,
    heroLogoHeight: Dp = HeroLogoHeight,
    heroLogoUrls: List<String> = emptyList()
) {
    HomeHero(
        preview = preview,
        meta = meta,
        tmdbDetail = tmdbDetail,
        heroBackdropUrl = heroBackdropUrl,
        heroLogoUrl = heroLogoUrl,
        trailerKey = trailerKey,
        autoPlayTrailer = autoPlayTrailer,
        muted = muted,
        heroHeight = heroHeight,
        heroLogoWidth = heroLogoWidth,
        heroLogoHeight = heroLogoHeight,
        heroLogoUrls = heroLogoUrls
    )
}

private const val HERO_DESCRIPTION_MAX_LINES = 5

// Same reading pace as Nuvio's hero description scroll: about 240 words a
// minute at this line size. Time is per line so larger text stays readable.
private const val HERO_DESCRIPTION_SCROLL_MS_PER_LINE = 2_500f
private const val HERO_DESCRIPTION_SCROLL_START_DELAY_MS = 6_000L
private const val HERO_DESCRIPTION_SCROLL_END_PAUSE_MS = 4_000L
private const val HERO_DESCRIPTION_SCROLL_RETURN_MS = 600
private const val HERO_DESCRIPTION_SCROLL_MAX_CYCLES = 3

/**
 * Hero description capped at five lines. If the text is truncated, it scrolls
 * up slowly to reveal the rest, holds at the bottom, then returns to the top.
 * Reduced motion keeps the static, ellipsized text.
 */
@Composable
private fun HeroAutoScrollDescription(
    text: String,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    val scrollState = rememberScrollState()
    var measured by remember(text) { mutableStateOf(false) }
    var overflowed by remember(text) { mutableStateOf(false) }
    var viewportHeightPx by remember(text) { mutableStateOf(0) }

    LaunchedEffect(text, reducedMotion, measured, overflowed, scrollState.maxValue) {
        if (reducedMotion || !measured || !overflowed) return@LaunchedEffect
        val maxScroll = scrollState.maxValue
        if (maxScroll <= 0) return@LaunchedEffect
        scrollState.scrollTo(0)
        val lineHeightPx = (viewportHeightPx / HERO_DESCRIPTION_MAX_LINES.toFloat())
            .coerceAtLeast(1f)
        val durationMs = (maxScroll / lineHeightPx * HERO_DESCRIPTION_SCROLL_MS_PER_LINE)
            .roundToInt()
            .coerceAtLeast(1)
        repeat(HERO_DESCRIPTION_SCROLL_MAX_CYCLES) {
            delay(HERO_DESCRIPTION_SCROLL_START_DELAY_MS)
            scrollState.animateScrollTo(
                maxScroll,
                tween(durationMillis = durationMs, easing = LinearEasing)
            )
            delay(HERO_DESCRIPTION_SCROLL_END_PAUSE_MS)
            scrollState.animateScrollTo(
                0,
                tween(durationMillis = HERO_DESCRIPTION_SCROLL_RETURN_MS)
            )
        }
    }

    if (reducedMotion || !measured || !overflowed) {
        Text(
            text = text,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            maxLines = HERO_DESCRIPTION_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                viewportHeightPx = layout.size.height
                overflowed = layout.hasVisualOverflow || layout.didOverflowHeight
                measured = true
            },
            modifier = modifier
        )
        return
    }

    val viewportHeight = with(density) { viewportHeightPx.toDp() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(viewportHeight)
            .verticalScroll(scrollState)
    ) {
        Text(
            text = text,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun HomeHero(
    preview: MetaPreview,
    meta: Meta?,
    tmdbDetail: TmdbDetail?,
    heroBackdropUrl: String?,
    heroLogoUrl: String?,
    trailerKey: String?,
    autoPlayTrailer: Boolean,
    muted: Boolean,
    continueWatchingItem: UpNextItem? = null,
    heroHeight: Dp = HomeHeroHeight,
    heroLogoWidth: Dp = HeroLogoWidth,
    heroLogoHeight: Dp = HeroLogoHeight,
    // A focused Browse tile's service/studio mark as its WHOLE ranked
    // candidate list (see BrowseShortcutArt). Drawn through BrandMarkLogo so
    // the hero walks past a mark that cannot be drawn on the dark panel - the
    // same walk the tile does - instead of showing nothing, which is what a
    // single top-ranked plate used to do here. Empty for a catalog title, a KB
    // folder and the non-browse cases, which keep HeroClearLogo below.
    heroLogoUrls: List<String> = emptyList(),
    // Whether this item's art AND words have been published together (see
    // HomeViewModel.heroSettledKey). The copy fade/rise runs on that moment
    // rather than on the focus change alone: a hop that outruns the resolve
    // never gets a second act, and an item that settles transitions once.
    copySettled: Boolean = true,
    // A hero that is nothing but a mark or a name - the Browse chip a tile
    // hands up - centres that in the whole hero instead of anchoring it to the
    // bottom. A catalog title and a KB folder are letters + metadata + buttons
    // stacked up from the seam, so they keep the bottom anchor; a browse chip
    // brings no metadata at all, and left on the bottom anchor its mark (or the
    // genre/decade name standing in for one) floats in the lower third of an
    // otherwise empty panel.
    centerLogo: Boolean = false,
    /**
     * Whether a trailer is PLAYING on this hero, reported on every change (see
     * [heroTrailerPlaying] for what counts). Home's screensaver gate holds on
     * it: a trailer watched without touching the remote must not be covered by
     * the idle overlay. Reported rather than read from above because the state
     * belongs to the player mounted down here, while the gate lives in
     * HomeScreen above the whole page.
     */
    onTrailerPlayingChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    // Batch B: resolved meta/logo/trailer are painted only when they belong to
    // the focused preview. Otherwise the preview name is painted immediately
    // and every resolved field is suppressed; the backdrop is the only hold.
    val paint = heroPaintForPreview(
        matched = copySettled,
        previewName = preview.name,
        previewBackground = preview.background,
        resolvedMeta = meta,
        resolvedDetail = tmdbDetail,
        resolvedBackdropUrl = heroBackdropUrl,
        resolvedLogoUrl = heroLogoUrl,
        resolvedTrailerKey = trailerKey
    )
    val title = paint.title
    val activeMeta = paint.meta
    val activeTmdbDetail = paint.tmdbDetail
    val activeTrailerKey = paint.trailerKey

    // The hero decodes at 1280x720, so it asks TMDB for the w1280 rung - HERE,
    // at the display site, and not where the URL is resolved: the same resolved
    // w1280 URL is a landscape rail card's backdrop too, and rewriting it in
    // HomeViewModel would change that card's Coil cache key as well.
    //
    // Only the backdrop rungs are sized. The two poster rungs under them are
    // not backdrops: a poster is a portrait still and never takes a backdrop
    // rung.
    // ...and a viewer who chose a different still for the hero wins over all of
    // it: this is the surface the Media row's "Set as Home hero backdrop" row
    // names (see ImageOverrides). The override is downgraded to the same w1280
    // rung after the choice (see ImageOverrideArt).
    val overridePaths = rememberImageOverridePaths()
    val backdropArt = imageOverrideBackdropUrl(
        paths = overridePaths,
        tmdbId = activeTmdbDetail?.id,
        screen = ImageOverrides.SCREEN_HOME_HERO,
        fallbackUrl = TmdbRepository.backdropAtWidth(
            paint.backdropUrl
        )
    )
    val backdrop = backdropArt
        ?: activeMeta?.poster
        ?: preview.poster

    // What the `hero.switch` sample is filed under (2026-12-10, F1) - the same
    // "$id:$type" HomeViewModel notes when focus settles. A KB folder or a Browse
    // tile owns the hero through its own path, not through the ViewModel, so its
    // draw finds no pending settle and is simply not sampled.
    val heroSwitchKey = "${preview.id}:${preview.type}"

    // TMDB's English wordmark, and nothing else. The hero used to fall back to
    // the add-on's own `logo` (via the resolved meta and the raw preview) when
    // no English TMDB mark existed - and an add-on's logo is a bare URL with no
    // language on it, so a localized catalog put its locale's wordmark in the
    // hero. With no English mark the hero shows its plain title instead.
    val clearLogo = paint.logoUrl

    // Whether the browse brand mark was rejected in full: the hero then shows
    // the shortcut's name, mirroring the tile's own fallback.
    var brandMarkUnusable by remember(heroLogoUrls) { mutableStateOf(false) }

    // The title's IMDb id, for the IMDb leg of the resolve below, when this
    // page's add-on meta already is one (Cinemeta's "tt…"). Otherwise the
    // launcher maps the hero's TMDB id. Null keeps the hero on YouTube, exactly
    // as it was.
    val heroImdbId = com.kennyb1201.kbstream.data.imdb.ImdbTrailerData.imdbIdOf(activeMeta?.id)

    val trailerPlaying =
        !activeTrailerKey.isNullOrBlank() && autoPlayTrailer

    // Inline ExoPlayer is the only hero trailer path. The YouTube web
    // embed was tried but renders a gray screen with audio + subtitles on
    // some TVs and has no reliable end-of-video signal. ExoPlayer shares
    // the main player's proven stack (OkHttp + the youtube client UA +
    // bounded range requests via YoutubeChunkedDataSourceFactory), renders
    // no subtitles, and reports ENDED so the hero returns to the backdrop.
    // The resolved trailer AND the position its playback starts at, as one
    // value (see HeroTrailerPlayback): the resume point travels with the source
    // it belongs to, so a re-arm for any other reason cannot pick up a stale
    // position from a previous session.
    var resolvedTrailer by remember(activeTrailerKey) {
        mutableStateOf<HeroTrailerPlayback?>(null)
    }

    // The mounted trailer has drawn a frame. Keyed by the playback instance, so
    // a replacement (a retry, a resume re-arm) starts unpainted again and the
    // crossfade cannot reveal an empty surface.
    var trailerFrameShown by remember(resolvedTrailer) {
        mutableStateOf(false)
    }

    // What Home's idle gate reads. Deliberately NOT `trailerPlaying` above: that
    // one is "a trailer is wanted and has a key", which stays true through a
    // hold, a failed resolve and the ended backdrop, so it would hold the overlay
    // off forever (spec §2, settler 4). Mounted + painted is playing; every other
    // state is not (see heroTrailerPlaying).
    val trailerOnScreen = heroTrailerPlaying(
        mounted = resolvedTrailer != null,
        frameRendered = trailerFrameShown
    )
    LaunchedEffect(trailerOnScreen) {
        onTrailerPlayingChange(trailerOnScreen)
    }
    // A hero that leaves the composition mid-trailer (navigating to a title,
    // switching to a folder) must not leave the gate held on a player that no
    // longer exists.
    DisposableEffect(Unit) {
        onDispose { onTrailerPlayingChange(false) }
    }

    // Identical replays spent on this trailer, against MAX_IDENTICAL_REPLAYS.
    // The ordinary failure path used to answer a death by re-signing the SAME
    // class and seeking back into the position that had just refused (one
    // attempt, then the backdrop) - the shape the persistent-death work removed
    // from the phone's Detail hero. It plans through heroTrailerRetryPlan now,
    // which spends its budget on CLASS CHANGES and allows one identical replay,
    // resumed past the failure. This counter is that allowance.
    var trailerIdenticalReplays by remember(activeTrailerKey) { mutableStateOf(0) }

    // The clip's own length, from the player: an identical replay's skip needs
    // it to convert the transport's chunk into media time, and the ordinary
    // failure callback carries only a position.
    var trailerDurationMs by remember(activeTrailerKey) { mutableLongStateOf(0L) }

    // The source that is mounted, kept past its own teardown: onEnded() runs
    // BEFORE onFailed / onIdentityBlocked, so by the time a death is planned
    // the playback that died is gone from state - and its shape (adaptive or
    // muxed, the signed URL's `clen`) is what the plan needs.
    var trailerMountedSource by remember(activeTrailerKey) {
        mutableStateOf<PlayableSource?>(null)
    }

    // The identity ladder's cumulative exclusion set: every client whose URL
    // class has already been refused for this trailer, growing by one per
    // resumed death (see HeroTrailerResumeLadder). Reset with the key, like
    // every other trailer state here, so the next title starts clean.
    var trailerExcludedClients by remember(activeTrailerKey) {
        mutableStateOf<Set<String>>(emptySet())
    }

    // Identity resumes spent on this trailer, against
    // MAX_HERO_TRAILER_RESUMES. Its own counter: the ordinary retry above and
    // this one never consume each other.
    var trailerResumeAttempts by remember(activeTrailerKey) { mutableStateOf(0) }

    // The resolve-request counter: bumped by an identity resume AND by the
    // ordinary retry, and the resolve effect's key. It exists so the effect is
    // restarted by a REQUEST rather than by a piece of state it also writes -
    // the old shape keyed on a retry counter, which the effect's own callers
    // mutated, and a key the effect participates in is how a requested resume
    // got cancelled before it could record an outcome.
    var trailerResumeSeq by remember(activeTrailerKey) { mutableLongStateOf(0L) }

    // The resume this owner currently OWES the effect. Written only when the
    // refusal handler takes a resume; cleared only by the resolve's own
    // outcome callbacks. A run that is cancelled therefore leaves it in place,
    // and the next run re-issues the same resolve (same exclusion set, same
    // position) instead of starting over.
    var trailerPendingResume by remember(activeTrailerKey) {
        mutableStateOf<HeroTrailerResume?>(null)
    }

    // The last resume this raise took, kept past its completion so a replacement
    // that later dies in a shape the identity classifier does not catch can name
    // it on the death line (`replacement ended` / `replacement failed`).
    var trailerLastResume by remember(activeTrailerKey) {
        mutableStateOf<HeroTrailerResume?>(null)
    }

    // True while the mounted source is one a resume produced. What makes those
    // two values reachable: the pending record itself is gone once the resolve
    // completes, so the flag carries "this player is a replacement".
    var trailerReplacementMounted by remember(activeTrailerKey) { mutableStateOf(false) }

    // Re-arm the trailer when the app returns to the foreground: ON_PAUSE
    // silenced the player (audio-leak fix), so bump the epoch to drop the
    // stale source and re-resolve instead of leaving a paused/blank player.
    // ON_PAUSE, not ON_STOP: Fire OS often only PAUSES the app behind its
    // launcher, and a trailer paused in that window has to be re-armed too -
    // ON_STOP would leave it frozen on the first frame.
    var appInBackground by remember { mutableStateOf(false) }
    var resumeEpoch by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { appInBackground = true }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (appInBackground) {
            appInBackground = false
            resumeEpoch += 1
        }
    }

    // Backdrop transitions (trailer ended, watchdog bail, resume re-arm)
    // must silence the pooled player immediately: the inline player's own
    // dispose can't do it -- during a crossfade the outgoing instance is
    // disposed AFTER the incoming one already prepared new media, and a stop
    // there would kill the new trailer.
    LaunchedEffect(resolvedTrailer) {
        if (resolvedTrailer == null) {
            TrailerPlayerPool.releaseForReuse()
        }
    }

    // Leaving Home entirely (Details, Settings, Search) disposes the hero
    // while the pooled player survives composition; without this its audio
    // would keep playing over the next screen.
    DisposableEffect(Unit) {
        onDispose { TrailerPlayerPool.releaseForReuse() }
    }

    // Keyed on the REQUEST counter, not on retry state: the retry state is
    // written by the effect's own callers, and a key the effect participates in
    // is how a requested resume used to be cancelled before it could record an
    // outcome. Nothing in this body mutates a key.
    LaunchedEffect(trailerPlaying, activeTrailerKey, trailerResumeSeq, resumeEpoch) {
        resolvedTrailer = null
        trailerReplacementMounted = false
        // SNAPSHOT the resume this run owes; do NOT consume it here. It is
        // cleared only by the resolve's outcome callbacks below, so a run that
        // is cancelled leaves it for the next run instead of losing it.
        val pending = trailerPendingResume
        // Where this run starts, from the record it owes - an ordinary
        // failure's replacement, the identity ladder's resume, or a stall all
        // hand over through this one record now. No record is a first play.
        val resumeFrom = pending?.positionMs ?: 0L

        if (trailerPlaying && !activeTrailerKey.isNullOrBlank()) {
            // Non-null from the guard above, and captured by the lambdas below:
            // naming it once keeps the death line and the resolve on the same
            // id without a smart cast crossing a lambda boundary.
            val key = activeTrailerKey
            // A video YouTube already refused on a fresh identity is not
            // resolved again this session: the retry below would invalidate
            // (which lifts the block) and then pay a watch-page fetch + full
            // resolve on every foreground return, for a URL that will 403.
            // Checked BEFORE the retry's invalidate for exactly that reason.
            if (TrailerPlayerLauncher.isIdentityBlocked(activeTrailerKey)) {
                if (pending != null) {
                    // A resume was owed and the video is already blocked. That is
                    // a bug state (poison is only written with no resume owed),
                    // so it is reported rather than swallowed.
                    PoTokenTrace.recordTrailerDeath(
                        videoId = key,
                        client = pending.deadClient,
                        kind = pending.deadKind,
                        positionMs = pending.positionMs,
                        durationMs = pending.durationMs,
                        resume = "blocked",
                        itag = pending.deadItag,
                        chunkOffsetBytes = pending.deadChunkOffsetBytes,
                        chunkTotalBytes = pending.deadChunkTotalBytes
                    )
                    trailerPendingResume = null
                    Log.e(
                        TAG,
                        "Hero trailer key=$key was blocked while a resume was owed; " +
                            "dropping the resume (bug)"
                    )
                }
                Log.w(
                    TAG,
                    "Hero trailer key=$activeTrailerKey is blocked by YouTube this " +
                        "session; keeping the backdrop"
                )
                return@LaunchedEffect
            }
            if (pending != null) {
                // Bust the cached source so the resume cannot be answered with
                // the URL class that just died. Invalidating also lifts a block,
                // and the guard above has established there is none.
                TrailerPlayerLauncher.invalidate(key)
                Log.w(
                    TAG,
                    "Re-resolving hero trailer key=$key on another client " +
                        "(attempt=$trailerResumeAttempts/$MAX_HERO_TRAILER_RESUMES " +
                        "excluded=${pending.excludedClients.sorted()})"
                )
            }
            Log.w(
                TAG,
                "Resolving hero trailer key=$activeTrailerKey"
            )

            var outcomeRecorded = false
            try {
                TrailerPlayerLauncher
                    .resolvePlayableUrl(
                        activeTrailerKey,
                        excludeClients = pending?.excludedClients ?: emptySet(),
                        // IMDb's own MP4 is tried before this YouTube key; the
                        // id comes from the hero's own detail (a tt-id meta)
                        // or the TMDB mapping the launcher resolves.
                        imdbId = heroImdbId,
                        tmdbId = activeTmdbDetail?.id,
                        type = preview.type
                    )
                    .onSuccess { source ->
                        // Kept for the death plan: a later death names this
                        // source's shape and its own `clen`.
                        trailerMountedSource = source
                        resolvedTrailer = HeroTrailerPlayback(
                            source = source,
                            startPositionMs = resumeFrom
                        )
                        if (pending != null) {
                            outcomeRecorded = true
                            trailerPendingResume = null
                            trailerReplacementMounted = true
                            // The resume the refusal asked for: name the client
                            // that signed the replacement, so a capture shows
                            // the fix working rather than inferring it from a
                            // smooth play.
                            PoTokenTrace.recordTrailerDeath(
                                videoId = key,
                                client = pending.deadClient,
                                // The dying mount's facts, not this
                                // replacement's: `resume=` is the outcome, the
                                // rest is the failure.
                                kind = pending.deadKind,
                                positionMs = pending.positionMs,
                                durationMs = pending.durationMs,
                                resume = "client " +
                                    (TrailerPlayerLauncher.signingClient(activeTrailerKey)
                                        ?: "unknown") + " ok",
                                itag = pending.deadItag,
                                chunkOffsetBytes = pending.deadChunkOffsetBytes,
                                chunkTotalBytes = pending.deadChunkTotalBytes
                            )
                        }
                        Log.w(
                            TAG,
                            "Hero trailer resolved: " +
                                heroSourceOrigin(source) +
                                if (pending != null) {
                                    " (excluded ${pending.excludedClients.sorted()})"
                                } else {
                                    ""
                                }
                        )
                    }
                    .onFailure { error ->
                        if (pending != null) {
                            outcomeRecorded = true
                            trailerPendingResume = null
                            PoTokenTrace.recordTrailerDeath(
                                videoId = key,
                                client = pending.deadClient,
                                kind = pending.deadKind,
                                positionMs = pending.positionMs,
                                durationMs = pending.durationMs,
                                resume = "none: no other client",
                                itag = pending.deadItag,
                                chunkOffsetBytes = pending.deadChunkOffsetBytes,
                                chunkTotalBytes = pending.deadChunkTotalBytes
                            )
                            if (error is TokenlessHoldException) {
                                // Held, not refused: the replacement resolve
                                // found nothing it was willing to mount (a cold
                                // mint, no NewPipe source). Poisoning here would
                                // keep the trailer dead for the session even
                                // after the mint warms, which is the opposite of
                                // what a hold is for.
                                Log.w(
                                    TAG,
                                    "Hero trailer key=$key held without a source " +
                                        "to mount; leaving it re-armable " +
                                        "(excluded=${pending.excludedClients.sorted()})"
                                )
                            } else if (
                                heroTrailerResolveFailurePoisons(pending.excludedClients, error)
                            ) {
                                // The ladder was actually walked and no client
                                // left has a usable URL class: the video is done
                                // for this session, and the log says so.
                                TrailerPlayerLauncher.markIdentityBlocked(key)
                                Log.w(
                                    TAG,
                                    "Hero trailer key=$key: ladder exhausted " +
                                        "(excluded=${pending.excludedClients.sorted()} " +
                                        "attempts=$trailerResumeAttempts); blocked for " +
                                        "this session"
                                )
                            }
                        }
                        Log.e(
                            TAG,
                            "Failed to resolve hero trailer, " +
                                "keeping backdrop",
                            error
                        )
                    }
            } finally {
                if (pending != null && !outcomeRecorded) {
                    // A restart or scope cancellation ate this attempt before it
                    // had an outcome. Say THAT - the request is still owed, and
                    // leaving the request's own `pending` line would read as if
                    // the resolve were still in flight.
                    PoTokenTrace.recordTrailerDeath(
                        videoId = key,
                        client = pending.deadClient,
                        kind = pending.deadKind,
                        positionMs = pending.positionMs,
                        durationMs = pending.durationMs,
                        resume = "cancelled",
                        itag = pending.deadItag,
                        chunkOffsetBytes = pending.deadChunkOffsetBytes,
                        chunkTotalBytes = pending.deadChunkTotalBytes
                    )
                }
            }
        } else {
            Log.w(
                TAG,
                                    "Hero trailer skipped (trailerPlaying=$trailerPlaying key=$activeTrailerKey)"
            )
        }
    }

    /**
     * Plans the replacement a death is owed, or declines it.
     *
     * The ORDINARY failure path and the watchdog's stall both come through here,
     * on the same changed-class-first plan the phone's Detail hero uses
     * (heroTrailerRetryPlan): a class whose URL has died is never offered again,
     * a replacement resumes at the death, an identical replay resumes PAST it,
     * and the plan's own caps decide when the trailer is spent. What this
     * replaces re-signed the same class and sought straight back into the
     * position that had just refused.
     *
     * The identity path keeps its own ladder (heroTrailerResumeDecision) - a
     * refusal is not a stale URL, and it is the shape a capture reads. Both paths
     * share the exclusion set and the attempt counter, exactly as the Detail
     * hero's one ladder does for both of its failure shapes.
     *
     * The death line is written FIRST, before anything that can fail: a capture
     * has to keep the fact even when the request it describes never reaches a
     * resolve. Returning false is "leave the backdrop up".
     */
    fun requestTrailerRetry(positionMs: Long, durationMs: Long): Boolean {
        val key = activeTrailerKey ?: return false
        // The refusal path knows the duration; the ordinary one and the watchdog
        // are told it by the player's own clock (see onProgress).
        val length = if (durationMs > 0L) durationMs else trailerDurationMs
        val dead = TrailerPlayerLauncher.signingClient(key)
        val chunk = PoTokenTrace.chunkDeathFor(key)
        val source = trailerMountedSource
        val signedUrl = source?.signedUrl()
        // The stream's own numbers: `clen` off the URL the resolve signed (what a
        // chunk is worth in media time), else what the chunker last believed.
        val streamBytes = chunk?.totalBytes
            ?: signedUrl?.let { googlevideoBytes(it) }
        // The dying mount's facts, as the write below quotes them and as the
        // resume record carries them: the resolve that answers this request
        // knows only the replacement, and the death line it rewrites must keep
        // saying what died (see HeroTrailerResume).
        val deadKind = source?.deathKind()
        val deadItag = signedUrl?.let { googlevideoItag(it) }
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
            // Spent, not refused: the ladder is exhausted, so no resume is owed
            // and the backdrop stays up. Nothing is poisoned here - a spent
            // ladder is not "do not resolve this again".
            trailerPendingResume = null
            resolvedTrailer = null
            Log.w(
                TAG,
                "Hero trailer key=$key: no untried client left after " +
                    "${attempt + 1} attempt(s) (excluded=${plan.excludedClients.sorted()}); " +
                    "leaving the backdrop up"
            )
            return false
        }
        trailerExcludedClients = plan.excludedClients
        trailerResumeAttempts = attempt + 1
        if (!plan.changedClass) trailerIdenticalReplays += 1
        trailerResumeSeq += 1
        val request = HeroTrailerResume(
            positionMs = plan.resumeAtMs,
            durationMs = length,
            deadClient = dead,
            excludedClients = plan.excludedClients,
            requestId = trailerResumeSeq,
            // Ride along so the resolve's outcome closes this line with the
            // facts it opened with, not with the replacement's.
            deadKind = deadKind,
            deadItag = deadItag,
            deadChunkOffsetBytes = chunk?.offsetBytes,
            deadChunkTotalBytes = streamBytes
        )
        // The record is what the effect reads; it is cleared only when that
        // resolve has an outcome (see the effect's try/finally).
        trailerPendingResume = request
        trailerLastResume = request
        // The cached URL is the one that just died: drop it so the replacement
        // really re-signs. This also lifts an identity block, which the plan has
        // just decided is worth another step.
        TrailerPlayerLauncher.invalidate(key)
        Log.w(
            TAG,
            "Hero trailer key=$key died at ${positionMs}ms; retry ${attempt + 1} " +
                "($change) resuming at ${plan.resumeAtMs}ms " +
                "excluded=${plan.excludedClients.sorted()}"
        )
        resolvedTrailer = null
        return true
    }

    // F1/F3 (spec 2026-12-17): one shared formatter; before TMDB detail lands,
    // fall back to a sanitized four-digit year from the add-on's releaseInfo.
    // Focused-preview fallback (Batch A acceptance): a step that outruns the
    // resolve must still show the FOCUSED card's year/rating, never the
    // previous title's resolved fields or an empty line.
    val previewYear = sanitizedYear(preview.releaseInfo) ?: preview.yearOrNull?.toString()
    val year = if (preview.type.equals("movie", ignoreCase = true)) {
        activeTmdbDetail?.movieYear()
            ?: sanitizedYear(activeMeta?.releaseInfo)
            ?: previewYear
    } else {
        activeTmdbDetail?.seriesYearRange()
            ?: sanitizedYear(activeMeta?.releaseInfo)
            ?: activeTmdbDetail?.releaseYear()
            ?: previewYear
    }

    val certification =
        activeTmdbDetail
            ?.certification(
                preview.type == "movie"
            )
            ?.takeIf {
                it.isNotBlank()
            }
            ?: (activeMeta?.releaseInfo ?: preview.releaseInfo)
                ?.let {
                    Regex(
                        """\b(?:PG-13|NC-17|TV-Y7|TV-Y|TV-G|TV-PG|TV-14|TV-MA|PG|G|R)\b"""
                    )
                        .find(
                            it.uppercase()
                        )
                        ?.value
                }

    // Status tag: series show their TMDB lifecycle (Ongoing / Ended /
    // Canceled / ...). TMDB's movie status is only the production
    // lifecycle, so movie tags are derived from release dates instead
    // (In Theaters / Streaming / Coming Soon / ...).
    val statusTag =
        if (preview.type.equals("movie", ignoreCase = true)) {
            activeTmdbDetail?.movieStatusTag()
        } else {
            activeTmdbDetail?.seriesStatusLabel()
        }

    val previewRating =
        preview.imdbRating?.trim()?.takeIf { it.isNotBlank() }
            ?: preview.tmdbRating
                ?.takeIf { it > 0.0 }
                ?.let { String.format(java.util.Locale.US, "%.1f", it) }
    val imdbRatingRaw =
        (if (continueWatchingItem != null) {
            continueWatchingItem.imdbRating
                ?.let { String.format(java.util.Locale.US, "%.1f", it) }
                ?: activeMeta?.imdbRating
                    ?.trim()
                    ?.takeIf {
                        it.isNotBlank()
                    }
        } else {
            activeMeta?.imdbRating
                ?.trim()
                ?.takeIf {
                    it.isNotBlank()
                }
        }) ?: previewRating

    val runtime =
        activeMeta?.runtime
            ?.trim()
            ?.takeIf {
                it.isNotBlank()
            }

        val genre =
        activeMeta?.genres
            ?.firstOrNull()
            ?.trim()
            ?.takeIf {
                it.isNotBlank()
            }

    val seasonEpisodeCount =
        if (preview.type != "movie") {
            val detail = activeTmdbDetail
            val seasons = detail?.displaySeasonCount()?.let { count ->
                pluralStringResource(R.plurals.hero_seasons_count, count, count)
            }
            val episodes = detail?.displayEpisodeCount()?.let { count ->
                pluralStringResource(R.plurals.hero_episodes_count, count, count)
            }
            listOfNotNull(seasons, episodes)
                .takeIf { it.isNotEmpty() }
                ?.joinToString(stringResource(R.string.home_copy))
        } else {
            null
        }

    // Two lines through the shared split (Batch B): line 1 carries identity
    // (rating/year/cert/status), line 2 the facts (length/runtime/genre/type),
    // so the episode count is always visible on TV.
    val heroMeta = heroMetaLineTwoLines(
        year = year,
        certification = certification,
        status = localizedHomeStatus(statusTag),
        rating = imdbRatingRaw,
        type = preview.type,
        length = seasonEpisodeCount,
        runtime = runtime ?: activeMeta?.runtime,
        genre = genre ?: activeMeta?.genres?.firstOrNull()
    )
    val heroInfo = heroMeta.line1
    val heroInfoLine2 = heroMeta.line2

    // Regular hero description.
    // Prefer TMDB's overview, then addon metadata, then preview metadata.
    val heroDescription = if (!paint.matched) {
        null
    } else {
        activeTmdbDetail?.displayDescription()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: activeMeta?.description
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: preview.description
                ?.trim()
                ?.takeIf { it.isNotBlank() }
    }
        
    val continueEpisodeLabel =
        continueWatchingItem?.let { item ->
            val airLabelText = airDateLabelText(
                item.airDateKind,
                item.airDateIso,
                item.airDateLabel.orEmpty()
            )
            val prefix = stringResource(
                when {
                    item.isSeriesFinale -> R.string.hero_series_finale
                    item.isSeasonFinale -> R.string.hero_season_finale
                    item.isFinale -> R.string.calendar_badge_finale
                    item.airDateKind != null || item.airDateLabel != null ->
                        R.string.air_date_airs
                    else -> when (item.badge) {
                        UpNextBadge.CONTINUE_WATCHING -> R.string.hero_resume
                        UpNextBadge.NEXT_UP -> R.string.hero_next_up
                        UpNextBadge.NEW_EPISODE -> R.string.hero_new_episode
                        UpNextBadge.NEW_SEASON -> R.string.hero_new_season
                    }
                },
                airLabelText
            )

            // The pair is spelled by the same rule the card uses, so the
            // hero cannot print the E00 the card beside it already refuses.
            upNextHeroEpisodeLabel(prefix, item.season, item.episode)
        }

    val continueProgress =
        com.kennyb1201.kbstream.data.history.ProgressUnits.fractionValue(
            com.kennyb1201.kbstream.data.history.ProgressUnits
                .fractionOf(continueWatchingItem?.progressPercent)
        )

    val continueTimeLeft =
        formatTimeLeft(continueWatchingItem?.remainingMinutes)

        val continueEpisodeCount =
    continueWatchingItem?.let { item ->                                                // episodesWatchedForDisplay rather than the raw field: a show
        // with nothing completed yet carries no watched count at all, and
        // reading it directly is what hid this line for the one title a
        // viewer has just started (see UpNextItem).
        val watched = item.episodesWatchedForDisplay
        val total = item.episodesTotal

        if (
            watched != null &&
            total != null &&
            total > 0
        ) {
            pluralStringResource(
                R.plurals.hero_episodes_watched,
                total,
                watched,
                total
            )
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heroHeight)
            .background(Color.Black)
    ) {
        Row(
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(0.4f)
                    .background(Color.Black)
            )

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(0.6f)
            ) {
            
                Crossfade(
                    targetState = resolvedTrailer,
                    animationSpec = tween(
                        durationMillis = rememberMotionMs(KB_HERO_FADE_MS),
                        easing = KB_EASE
                    ),
                    label = stringResource(R.string.home_hero_backdrop_crossfade)
                ) { trailerPlayback ->
                    if (trailerPlayback != null) {
                        // The pooled player is an unpainted SurfaceView: until
                        // its first frame is drawn the surface is a black
                        // rectangle, so the crossfade used to reveal BLACK
                        // and the trailer popped in a moment later - and a
                        // trailer that never rendered kept that black up for
                        // the whole watchdog budget. Keep the backdrop mounted
                        // ON TOP of the player and fade it out only once
                        // Player.Listener.onRenderedFirstFrame reports a real
                        // frame underneath, so the crossfade reveals the
                        // trailer's first frame rather than an empty surface.
                        var firstFrameRendered by remember(trailerPlayback) {
                            mutableStateOf(false)
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            HeroInlineTrailerPlayer(
                                source = trailerPlayback.source,
                                muted = muted,
                                startPositionMs = trailerPlayback.startPositionMs,
                                modifier = Modifier.fillMaxSize(),
                                // The same key the trailer.death line records, so
                                // the watchdog's fire line joins to it.
                                videoId = activeTrailerKey,
                                onFirstFrame = {
                                    firstFrameRendered = true
                                    trailerFrameShown = true
                                },
                                // The clip's own clock: the ordinary failure
                                // callback carries a position but no duration,
                                // and the death plan needs the length.
                                onProgress = { _, durationMs ->
                                    if (durationMs > 0L) trailerDurationMs = durationMs
                                },
                                // A stall is a death, not a completion: the
                                // watchdog used to call onEnded, so a trailer
                                // that never rendered (or never recovered from a
                                // re-buffer) was indistinguishable from a
                                // natural end and got no retry at all.
                                onStalled = { positionMs, durationMs ->
                                    requestTrailerRetry(positionMs, durationMs)
                                },
                                onEnded = {
                                    // Video finished (or the watchdog gave up
                                    // on a stuck player): drop the source so
                                    // the hero crossfades back to the
                                    // backdrop.
                                    //
                                    // A replacement that ends this way died in a
                                    // shape the identity classifier never sees
                                    // (a silent STATE_ENDED, the rebuffer
                                    // watchdog), so the death line is re-written
                                    // to say that rather than leaving the resume
                                    // request's own `pending`/`ok` standing.
                                    val resume = trailerLastResume
                                    if (trailerReplacementMounted && resume != null) {
                                        activeTrailerKey?.let { key ->
                                            PoTokenTrace.recordTrailerDeath(
                                                videoId = key,
                                                client = resume.deadClient,
                                                // Still the DYING mount's facts, not
                                                // this replacement's: it ended, but
                                                // what was being diagnosed is the
                                                // death the resume answered.
                                                kind = resume.deadKind,
                                                positionMs = resume.positionMs,
                                                durationMs = resume.durationMs,
                                                resume = "replacement ended",
                                                itag = resume.deadItag,
                                                chunkOffsetBytes = resume.deadChunkOffsetBytes,
                                                chunkTotalBytes = resume.deadChunkTotalBytes
                                            )
                                        }
                                    }
                                    trailerReplacementMounted = false
                                    resolvedTrailer = null
                                },
                                onFailed = { positionMs ->
                                    // Playback error (e.g. the signed URL went
                                    // stale and a chunk 403'd): drop the source
                                    // and plan a replacement - another client's
                                    // URL class first, resuming where it died.
                                    // onEnded still fires first, so the backdrop
                                    // shows immediately either way.
                                    val resume = trailerLastResume
                                    if (trailerReplacementMounted && resume != null) {
                                        activeTrailerKey?.let { key ->
                                            PoTokenTrace.recordTrailerDeath(
                                                videoId = key,
                                                client = resume.deadClient,
                                                kind = resume.deadKind,
                                                positionMs = positionMs,
                                                durationMs = resume.durationMs,
                                                resume = "replacement failed",
                                                itag = resume.deadItag,
                                                chunkOffsetBytes = resume.deadChunkOffsetBytes,
                                                chunkTotalBytes = resume.deadChunkTotalBytes
                                            )
                                        }
                                    }
                                    trailerReplacementMounted = false
                                    // The replacement the plan owes: another
                                    // class first, and the identical re-sign only
                                    // once and only PAST the failure - the same
                                    // rule the Detail hero lives by. A declined
                                    // plan leaves the backdrop up.
                                    requestTrailerRetry(positionMs, durationMs = 0L)
                                },
                                onIdentityBlocked = { positionMs, durationMs ->
                                    // A refusal is a property of the URL class a
                                    // client signs, not an identity verdict: the
                                    // 2026-10-22 log shows the same URL serving
                                    // `bytes=0-0` and `0-1M` with 206 while every
                                    // offset read 403s. So one step of the ladder
                                    // re-resolves excluding the class that just
                                    // died, and a later step excludes that one
                                    // TOO - a cumulative set, bounded by the
                                    // client table and by the attempt cap
                                    // (HeroTrailerResumeLadder).
                                    val key = activeTrailerKey
                                    if (key == null) {
                                        false
                                    } else {
                                        // Display name (cache, else the trace's
                                        // fallback) is what the death line says.
                                        val died = TrailerPlayerLauncher.signingClient(key)
                                        // The dying mount's own facts, for the same
                                        // reason requestTrailerRetry reads them: this
                                        // is a FIRST write, and the resolve the
                                        // record below asks for rewrites it.
                                        val deadSource = trailerMountedSource
                                        val deadUrl = deadSource?.signedUrl()
                                        val deadChunk = PoTokenTrace.chunkDeathFor(key)
                                        val deadBytes = deadChunk?.totalBytes
                                            ?: deadUrl?.let { googlevideoBytes(it) }
                                        val deadItag = deadUrl?.let { googlevideoItag(it) }
                                        // The EXCLUSION grows from the cache's own
                                        // answer only: the trace's last resolve is
                                        // whatever ran last in the process, and
                                        // excluding it could skip a client that
                                        // never signed this trailer.
                                        val decision = heroTrailerResumeDecision(
                                            deadClient = TrailerPlayerLauncher
                                                .cachedSigningClient(key),
                                            excludedClients = trailerExcludedClients,
                                            resumeAttempts = trailerResumeAttempts
                                        )
                                        if (decision.verdict ==
                                            HeroTrailerResumeVerdict.POISON
                                        ) {
                                            // Nothing left to try: the video is
                                            // done for this session, and a later
                                            // re-arm goes straight to the
                                            // backdrop instead of buying a
                                            // watch-page fetch every time.
                                            TrailerPlayerLauncher
                                                .markIdentityBlocked(key)
                                            PoTokenTrace.recordTrailerDeath(
                                                videoId = key,
                                                client = died,
                                                kind = PoTokenTrace.resolveKind(),
                                                positionMs = positionMs,
                                                durationMs = durationMs,
                                                resume = "client " +
                                                    (died ?: "unknown") + " died",
                                                itag = deadItag,
                                                chunkOffsetBytes = deadChunk?.offsetBytes,
                                                chunkTotalBytes = deadBytes
                                            )
                                            Log.w(
                                                TAG,
                                                "Hero trailer key=$key: identity ladder " +
                                                    "exhausted " +
                                                    "(excluded=" +
                                                    decision.nextExcludedClients.sorted() +
                                                    " attempts=$trailerResumeAttempts); " +
                                                    "blocked for this session"
                                            )
                                            false
                                        } else {
                                            // One more step: exclude everything
                                            // excluded so far plus the class that
                                            // just died, and resume where it
                                            // died. The record is what the effect
                                            // reads; it is cleared only when that
                                            // resolve has an outcome.
                                            val excluded = decision.nextExcludedClients
                                            trailerExcludedClients = excluded
                                            trailerResumeAttempts += 1
                                            trailerResumeSeq += 1
                                            val request = HeroTrailerResume(
                                                positionMs = positionMs,
                                                durationMs = durationMs,
                                                deadClient = died,
                                                excludedClients = excluded,
                                                requestId = trailerResumeSeq,
                                                deadKind = PoTokenTrace.resolveKind(),
                                                deadItag = deadItag,
                                                deadChunkOffsetBytes = deadChunk?.offsetBytes,
                                                deadChunkTotalBytes = deadBytes
                                            )
                                            trailerPendingResume = request
                                            trailerLastResume = request
                                            PoTokenTrace.recordTrailerDeath(
                                                videoId = key,
                                                client = died,
                                                kind = PoTokenTrace.resolveKind(),
                                                positionMs = positionMs,
                                                durationMs = durationMs,
                                                resume = "pending",
                                                itag = deadItag,
                                                chunkOffsetBytes = deadChunk?.offsetBytes,
                                                chunkTotalBytes = deadBytes
                                            )
                                            Log.w(
                                                TAG,
                                                "Hero trailer key=$key refused; " +
                                                    "re-resolving on another client " +
                                                    "(attempt=$trailerResumeAttempts/" +
                                                    "$MAX_HERO_TRAILER_RESUMES " +
                                                    "excluded=${excluded.sorted()})"
                                            )
                                            true
                                        }
                                    }
                                }
                            )
                            Crossfade(
                                targetState = firstFrameRendered,
                                animationSpec = tween(
                                    durationMillis = rememberMotionMs(KB_HERO_FADE_MS),
                                    easing = KB_EASE
                                ),
                                label = stringResource(R.string.home_hero_first_frame_reveal),
                                modifier = Modifier.fillMaxSize()
                            ) { rendered ->
                                if (!rendered) {
                                    HeroBackdropArt(backdrop, heroSwitchKey)
                                }
                            }
                        }
                    } else {
                        HeroBackdropArt(backdrop, heroSwitchKey)
                    }
                }

                // Overdraw (spec 2026-12-08, F4): this scrim is transparent
                // from 0.36 to 1.00 of its width, i.e. it used to blend a
                // full-screen layer every frame to paint nothing over the right
                // 64% of the hero. The stops below are the SAME stops rescaled
                // into 0..0.36 (x' = x / 0.36), and the box now covers only
                // that strip, so the pixels are identical and the per-frame
                // blend is 36% of the width instead of 100%.
                // Batch E (fifth sweep): the gradient brush is a constant
                // object, so keep one instance instead of allocating a new
                // shader description on every hero frame.
                val heroLeftScrimBrush = remember {
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            // Anchor stays fully opaque so this
                            // still blends seamlessly into the
                            // solid black column beside it -- only
                            // the falloff was shortened so less of
                            // the backdrop gets darkened by it.
                            //
                            // The middle is roughly half what it was
                            // (the hero trailer read as dim), and the
                            // clear point moved in to 0.36 so less of
                            // the picture sits under any darkening at
                            // all. Every edge still ramps to black or
                            // to transparent the way it did: the 1.00
                            // anchor is untouched, which is the stop
                            // that makes the seam into that column
                            // invisible -- this is a lighter middle,
                            // not a lighter edge.
                            0.000f to Color.Black.copy(alpha = 1.00f),
                            0.167f to Color.Black.copy(alpha = 0.55f),
                            0.389f to Color.Black.copy(alpha = 0.30f),
                            0.611f to Color.Black.copy(alpha = 0.12f),
                            0.889f to Color.Black.copy(alpha = 0.04f),
                            1.000f to Color.Transparent
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(HERO_LEFT_SCRIM_WIDTH)
                        .align(Alignment.CenterStart)
                        .background(heroLeftScrimBrush)
                )
            }
        }

        // Bottom seam gradient: blends the backdrop into the rails below.
        // Skipped while an inline trailer is playing — otherwise its fully
        // opaque bottom edge paints a dark band across the video.
        // Overdraw (spec 2026-12-08, F4): the ramp is fully transparent down to
        // 0.45 of the height, so the full-screen layer blended its top 45% to
        // paint nothing. The box now covers the bottom 55% and the stops are the
        // same stops rescaled into it (y' = (y - 0.45) / 0.55), which is the
        // same linear function of the same pixel row - identical output, 45%
        // fewer blended pixels on every frame the backdrop or a cross-fade
        // repaints.
        if (resolvedTrailer == null) {
            val heroSeamBrush = remember {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.000f to Color.Transparent,
                        0.309f to Color.Black.copy(alpha = .04f),
                        0.491f to Color.Black.copy(alpha = .12f),
                        0.673f to Color.Black.copy(alpha = .26f),
                        0.818f to Color.Black.copy(alpha = .45f),
                        // Ramps the rest of the way to fully opaque
                        // right at the bottom edge so it matches the
                        // solid black behind the rails below exactly --
                        // everything above stays light so most of the
                        // hero isn't darkened just to blend this seam.
                        0.927f to Color.Black.copy(alpha = .78f),
                        1.000f to Color.Black.copy(alpha = 1.00f)
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(1f - HERO_SEAM_START)
                    .align(Alignment.BottomCenter)
                    .background(heroSeamBrush)
            )
        }

        //
        // The copy moves on the same clock as the art behind it.
        //
        // The backdrop and the clearlogo cross-fade through Coil, but every word
        // over them - the fallback title, the metadata line, the episode title,
        // the resume label and its bar - was a plain recomposition keyed on the
        // focused item, so the words cut instantly on top of a picture that was
        // still fading. That is the most-visible incongruity on the screen
        // every session opens on: one element on a 200ms clock, the rest on
        // none.
        //
        // A single progress value drives the incoming copy rather than an
        // AnimatedContent crossing two copies of this column: the column is
        // bottom-anchored and as tall as its longest description, so two of
        // them alive at once would double the block's height for the length of
        // the fade and shove the buttons beneath it. One copy, fading up where
        // it sits, is the same read with no layout consequence - and it cannot
        // duplicate a focus target.
        val heroCopyKey = "${activeTmdbDetail?.id ?: activeMeta?.id ?: preview.id}:${preview.type}"
        val heroCopyReducedMotion = rememberReducedMotion()
        val heroCopyProgress = remember { Animatable(1f) }
        // The key whose words have already been on screen.
        //
        // A COLD item's copy shows while its art resolves (the alternative - a
        // blank hero for a third of a second on every hop - reads as a flash),
        // and it must not fade in a SECOND time when the art lands. So the fade
        // belongs to a copy that has not been seen yet: an item that arrives
        // already settled (cached art, a folder, a browse chip). Each of those
        // gets exactly one; anything the viewer saw while it resolved gets none.
        var heroCopyShownKey by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(heroCopyKey, copySettled) {
            val alreadyOnScreen = heroCopyShownKey == heroCopyKey
            heroCopyShownKey = heroCopyKey
            if (!copySettled || heroCopyReducedMotion || alreadyOnScreen) {
                heroCopyProgress.snapTo(1f)
                return@LaunchedEffect
            }
            heroCopyProgress.snapTo(0f)
            heroCopyProgress.animateTo(
                1f,
                tween(durationMillis = KB_PANEL_ENTER_MS, easing = KB_EASE)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxHeight()
                .graphicsLayer {
                    alpha = heroCopyProgress.value
                    // A short rise: the words arrive from just below where
                    // they land, the way the art fades up behind them.
                    translationY = (1f - heroCopyProgress.value) * 10.dp.toPx()
                }
                // 0.46f (was 0.4f): gives the hero logo/wordmark box room —
                // the logo's Modifier.width() coerces to this column, so a
                // bigger logo box without a wider column would clamp back.
                .fillMaxWidth(0.46f)
                .padding(
                    start = 32.dp,
                    end = 20.dp,
                    // The 16dp seam inset belongs to the bottom-anchored
                    // layout; centred, it would pull the logo up off the
                    // hero's true middle by half of it.
                    bottom = if (centerLogo) 0.dp else 16.dp
                ),
            verticalArrangement =
                if (centerLogo) Arrangement.Center else Arrangement.Bottom
        ) {
            // The logo/text slot is ONE fixed box: a clearlogo arriving late -
            // or never arriving - changes nothing about the column's height or
            // the position of everything under it, so the art landing can no
            // longer re-lay-out the copy. The plain-title fallback renders
            // INSIDE that same box for exactly that reason.
            //
            // The 10dp rise is cancelled here instead of being taken off the
            // whole column: the text keeps the motion it earns, while the logo
            // (a wordmark) fades only. A wordmark sliding vertically is the
            // motion that read as a jump on a switch.
            Box(
                modifier = Modifier
                    .width(heroLogoWidth)
                    .height(heroLogoHeight)
                    .graphicsLayer {
                        translationY = -(1f - heroCopyProgress.value) * 10.dp.toPx()
                    },
                contentAlignment = Alignment.BottomStart
            ) {
                if (heroLogoUrls.isNotEmpty() && !brandMarkUnusable) {
                    // A focused Browse tile's brand mark, walked past the
                    // candidates that cannot be drawn (see heroLogoUrls).
                    BrandMarkLogo(
                        urls = heroLogoUrls,
                        contentDescription = title,
                        onUnusable = { brandMarkUnusable = true },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (heroLogoUrls.isEmpty() && !clearLogo.isNullOrBlank()) {
                    HeroClearLogo(
                        url = clearLogo,
                        name = title,
                        // The title's own id, for the draw trace: the detail
                        // first (it is TMDB's answer), else whatever namespace
                        // the catalog meta or the preview id spells. A meta id
                        // that names an add-on id rather than a TMDB one
                        // answers null, and the trace says `tmdb=none`.
                        tmdbId = activeTmdbDetail?.id
                            ?: ImageOverrides.tmdbIdOf(activeMeta?.id ?: preview.id),
                        // Fixed size, coerced by the parent column's constraints
                        // on narrow screens; Collection manifests get the larger
                        // box so their wordmark logos carry the hero. The request
                        // is decoded at that box's pixels rather than at whatever
                        // the layout reports while it loads (2026-12-05).
                        boxWidth = heroLogoWidth,
                        boxHeight = heroLogoHeight,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = title,
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Main metadata line. Both lines are ALWAYS reserved (Batch B2):
            // the column is bottom-anchored, so a fixed 2-line meta block means
            // the logo/first line never jump when a title has or lacks a
            // second line, at every fontScale.
            Column(modifier = Modifier.padding(top = 14.dp)) {
                Text(
                    text = heroInfo.ifBlank { " " },
                    color = if (heroInfo.isBlank()) Color.Transparent else KBTextHi,
                    style = com.kennyb1201.kbstream.ui.theme.KBType.heroMeta,
                    maxLines = 1,
                    // Never ellipsis-cut: the builder dropped optional parts to
                    // fit the measured line capacity.
                    overflow = TextOverflow.Clip
                )
                Text(
                    text = heroInfoLine2.ifBlank { " " },
                    color = if (heroInfoLine2.isBlank()) Color.Transparent else KBTextHi,
                    style = com.kennyb1201.kbstream.ui.theme.KBType.heroMetaSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            // Episode title FIRST, above the "Resume  •  S02 · E05" line and
            // the progress bar: the name of what is about to play is the
            // headline, and the resume state is the detail under it.
            val hidesHeroEpisodeTitle = rememberHidesEpisodeTitle(
                inProgress = continueWatchingItem?.badge == UpNextBadge.CONTINUE_WATCHING
            )
            if (!hidesHeroEpisodeTitle) {
                continueWatchingItem
                    ?.episodeTitle
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { episodeTitle ->
                        Text(
                            text = episodeTitle,
                            color = KBTextHi,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                    }
            }

            continueEpisodeLabel?.let { label ->
                Text(
                    text = label,
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp)
                )

                continueProgress?.let { progress ->
                    // The shared bar. This was a fourth copy of it: 4dp and the
                    // 2dp radius were right, but the track was KBTextHi at 28%
                    // where the same bar under a poster is KBTextLo at 45%, so
                    // the hero's resume bar read brighter than the card's.
                    KBProgressBar(
                        progress = progress,
                        modifier = Modifier
                            .padding(top = 7.dp)
                            .width(260.dp)
                    )
                }

            continueTimeLeft?.let { label ->
                Text(
                    text = label,
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }

            continueEpisodeCount?.let { label ->
                Text(
                    text = label,
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }

            // Upcoming-rail items: the real calendar date under the
            // "Airs …" label ("Mon, Sep 15"), styled like the other
            // hero detail lines. Skipped when the label already IS the
            // date — ≥7 days out the relative label formats as the
            // absolute date, so "Airs Thu, Sep 25" + the date line showed
            // the same date twice (the hero double-date on far-out items,
            // e.g. new-season premieres). Relative labels ("In 5 days",
            // "Today") keep the date line — there it adds real info.
            continueWatchingItem?.airDateFull
                ?.takeIf { it.isNotBlank() }
                ?.takeIf {
                    isRelativeAirDate(continueWatchingItem.airDateKind)
                }
                ?.let { fullDate ->
                    Text(
                        text = fullDate,
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 5.dp)
                    )
                }
            }

            if (continueWatchingItem != null) {
    // Only show the episode description for non-resume items (a finale
    // that is being resumed still has a saved position, so it behaves
    // like a plain resume card here).
    //
    // And not under spoiler-free, which is the point of [hidesHeroEpisodeTitle]
    // above: the episode's NAME is hidden there while its SYNOPSIS - the actual
    // spoiler text - was still drawn, so the mode hid the smaller of the two
    // leaks. The title's own latch is reused rather than re-derived; for every
    // badge that reaches this block it means "spoiler-free is on", because the
    // one badge that reads as in-progress here is excluded just below.
    if (
        !hidesHeroEpisodeTitle &&
        continueWatchingItem.badge !=
            UpNextBadge.CONTINUE_WATCHING &&
        continueWatchingItem.startPositionMs <= 0L
    ) {
        continueWatchingItem.episodeDescription
            ?.trim()
            ?.takeIf {
                it.isNotBlank()
            }
            ?.let { description ->
                HeroAutoScrollDescription(
                    text = description,
                    modifier = Modifier.padding(top = 7.dp)
                )
            }
    }

    // Continue-watching items never show the show's/movie's metadata
    // description: resume items (CONTINUE_WATCHING) show no description
    // at all, and every other continue-watching badge shows only the
    // episode description above.
} else {
    heroDescription
        ?.trim()
        ?.takeIf {
            it.isNotBlank()
        }
        ?.let { description ->
            HeroAutoScrollDescription(
                text = description,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
}
    }
}
}

                    

/**
 * Builds the rail header: optional addon name and catalog type around the
 * formatted catalog name, e.g. "AIOMetadata · Trending · Series".
 */
private fun homeRailTitle(
    catalogName: String,
    addonName: String,
    type: String,
    showType: Boolean,
    showAddon: Boolean
): String {

    val parts = buildList {

        if (showAddon && addonName.isNotBlank()) {
            add(addonName)
        }

        add(catalogName)

        if (showType && type.isNotBlank()) {
            add(type.replaceFirstChar { it.uppercase() })
        }
    }

    return parts.joinToString(" · ")
}

/**
 * Whether Home must hide an episode's own title on a card, under spoiler-free
 * mode.
 *
 * A Home card knows exactly one thing about where the viewer is: its badge.
 * `CONTINUE_WATCHING` is the episode they left off INSIDE, so its title is the
 * thing they are resuming and hiding it would make the row harder to use for no
 * gain. Every other badge (`NEXT_UP`, `NEW_EPISODE`, `NEW_SEASON`) offers an
 * episode they have not started, which is precisely what the mode exists to
 * keep off the screen. The rule itself lives once, in
 * [com.kennyb1201.kbstream.data.spoiler.SpoilerFree].
 */
@Composable
private fun rememberHidesEpisodeTitle(inProgress: Boolean): Boolean {
    val context = LocalContext.current
    // Read through the synced revision, not once per card: the mode is a SYNCED
    // pref, so switching it on another device has to re-title (or un-title) the
    // cards already on screen instead of waiting for Home to be rebuilt
    // (see [com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.revision]).
    val spoilerFreeRevision by com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
        .revision.collectAsStateWithLifecycle()
    val spoilerFree = remember(context, spoilerFreeRevision) {
        AppPreferences.getSpoilerFree(context)
    }
    return SpoilerFree.hidesIdentity(
        enabled = spoilerFree,
        // Every card this is asked about is offering an episode the viewer has
        // not watched - that is the whole point of the card - so the guard is
        // entirely the progress.
        watched = false,
        started = inProgress
    )
}

@Composable
private fun UpcomingEpisodeCard(
    upcoming: UpcomingEpisode,
    onClick: () -> Unit,
    // Long press raises the same menu the other poster cards offer. Upcoming
    // cards used to ignore it entirely, so the one row that shows titles a
    // viewer most often wants GONE (a show they stopped watching) had no
    // in-place way to hide one - every other card did.
    onLongClick: (() -> Unit)? = null,
    onFocus: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    // True only for the card at position 0 of its rail: Left from there has no
    // target and must not fall through to another rail (see
    // [homeRailHeadLeftEdgeStop]).
    isHeadCard: Boolean = false,
    // Non-null only when this card's rail is the one Home draws first (see
    // [homeTopRailUpHook]).
    onUpPressed: ((FocusRequester) -> Unit)? = null,
    // Home hands this to every rail; only the head card uses it (see
    // [homeRailHeadLeftTopBarHook]).
    onHeadLeftPressed: ((FocusRequester) -> Unit)? = null
) {
    val composedBefore = remember {
        java.util.concurrent.atomic.AtomicBoolean(false)
    }
    SideEffect {
        RecompositionTrace.noteItem(
            RecompositionTrace.SURFACE_UPCOMING,
            android.os.SystemClock.elapsedRealtime(),
            firstComposition = !composedBefore.getAndSet(true)
        )
    }
    var focused by remember {
        mutableStateOf(false)
    }
    // Batch E (fifth sweep): one remembered gradient brush per card surface,
    // not a fresh Brush on every recomposition.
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
            upcoming.title,
            upcoming.parentType,
            upcoming.poster,
            listOf(upcoming.parentId),
            year = null
        ),
        onClick = onClick
    )
    PosterCard(
        posterUrl = upcoming.backdrop ?: upcoming.poster,
        contentDescription = upcoming.title,
        semanticsActions = menuActions,
        // Upcoming cards NEVER expand (spec 2026-11-12, F1): they are not
        // catalog cards, and the panel's trailer/title/meta belong to a catalog
        // title. The id stays for the ring and the click, which are unchanged.
        spotlightId = upcoming.parentId,
        spotlightType = upcoming.parentType,
        spotlightExpandable = false,
        isWatched = upcoming.isWatched,
        isPartiallyWatched = upcoming.isPartiallyWatched && !upcoming.isWatched,
        // Batch C5: the overlay always paints the title once; the tile's own
        // fallback would paint it a second time behind the overlay.
        showFallbackText = false,
        // An Upcoming card is an UNAIRED episode by construction, and the panel
        // must not offer PLAY for it (Detail's UNAVAILABLE rule).
        airDate = java.time.Instant.ofEpochMilli(upcoming.airDateEpochMs)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
            .toString(),
        onClick = onClick,
        onLongClick = onLongClick,
        // D6 named fixed: schedule/upcoming episode tiles are fixed 224x146
        // overlay cards, not the poster-card family; Poster Size applies to the
        // poster and landscape catalog rails around them.
        modifier = Modifier
            .width(224.dp)
            .height(146.dp)
            .padding(end = HomeRailGap)
            .homeRailHeadLeftEdgeStop(isHeadCard)
            .then(
                if (focusRequester == null) {
                    Modifier
                } else {
                    Modifier
                        .focusRequester(focusRequester)
                        .homeTopRailUpHook(focusRequester, onUpPressed)
                        // Left from the head card summons the top bar (see
                        // [homeRailHeadLeftTopBarHook]).
                        .homeRailHeadLeftTopBarHook(
                            isHeadCard = isHeadCard,
                            requester = focusRequester,
                            openTopBar = onHeadLeftPressed
                        )
                }
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    onFocus()
                }
            }
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cardScrimBrush)
            )

            // Top chip: the AIR DATE (or NEW SEASON flag) — the thing that
            // makes this card "upcoming". A season premiere airing TODAY
            // still shows the TODAY chip: "NEW SEASON" says what it is, but
            // on premiere day "TODAY" is the urgent part (the date below
            // already says which day) — MobLand S2 landing today read as
            // "NEW SEASON / Thu, Sep 18" instead of "TODAY".
            val airLabelText = airDateLabelText(
                upcoming.airDateKind,
                upcoming.airDateIso.takeIf { it.isNotBlank() },
                upcoming.airDateLabel
            )
            if (upcoming.isDigitalRelease) {
                Text(
                    text = stringResource(R.string.calendar_badge_digital_release),
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(
                            color = KBPlum,
                            shape = KBShapeChip
                        )
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            } else if (
                upcoming.isSeasonPremiere &&
                upcoming.airDateKind != AirDateLabelKind.TODAY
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
                        .background(
                            color = KBPlum,
                            shape = KBShapeChip
                        )
                        // 6x3, the inner padding every other badge on Home's
                        // rails uses (see CompactUpNextCard): at 5x2 these two
                        // read a touch tighter than the same-role badges on the
                        // row beside them.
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
                        .background(
                            color = KBAccent,
                            shape = KBShapeChip
                        )
                        // Same 6x3 as the NEW SEASON badge above (and every
                        // downstream rail badge): the pair sits on adjacent
                        // rails, so a 1dp difference between them is visible.
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }

            // Bottom block: calendar date first ("When is this on?" is the
            // primary question for an unaired episode), then show title,
            // then season/episode + episode title.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                // Calendar date ("Mon, Sep 15") — promoted ABOVE the show
                // title: on upcoming cards the date outranks the title as
                // the scanning hook, and it's the only timing info NEW
                // SEASON cards carry (their top chip is the flag, not a
                // date).
                upcoming.airDateFull
                    .takeIf { it.isNotBlank() }
                    ?.let { fullDate ->
                        Text(
                            text = fullDate,
                            color = if (focused) {
                                KBTextHi
                            } else {
                                KBTextLo
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }

                Text(
                    text = upcoming.title,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .kbFocusMarquee(focused, LocalMarqueeSettled.current)
                )

                // The season/episode label the Continue Watching rail prints,
                // from its own rule: `S2 E8`, unpadded and spelled once for
                // both rails and both form factors (see [upNextEpisodeLabel]).
                // An Upcoming row always names a real pair, so the rule cannot
                // answer null here.
                val seLabel = if (upcoming.isDigitalRelease) {
                    stringResource(R.string.calendar_badge_digital_release)
                } else {
                    upNextEpisodeLabel(
                        upcoming.season,
                        upcoming.episode
                    ).orEmpty()
                }
                // Show title -> S·E line -> episode title line.
                Text(
                    text = seLabel,
                    color = if (focused) {
                        KBTextHi
                    } else {
                        KBTextLo
                    },
                    style = com.kennyb1201.kbstream.ui.theme.KBType.cardMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )

                if (upcoming.isFinale) {
                    Text(
                        text = stringResource(R.string.calendar_badge_finale),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                }

                // A card in the Upcoming rail is by definition an episode that
                // has not aired, so it has not been reached: nothing to weigh.
                val hidesUpcomingTitle = rememberHidesEpisodeTitle(inProgress = false)
                if (!hidesUpcomingTitle) {
                    upcoming.episodeTitle
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { episodeTitle ->
                            Text(
                                text = episodeTitle,
                                color = if (focused) {
                                    KBTextHi
                                } else {
                                    KBTextLo
                                },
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
}

/**
 * The Home hero, and the focus/hero-art state it reads.
 *
 * This exists as its own composable because a state read is charged to the
 * scope that performs it: with these reads in `HomeScreen`'s body, every D-pad
 * step recomposed the whole screen — the hero, the rails LazyColumn and its
 * content lambdas, the top bar and the context menus — to change one image.
 * Taking the [State] objects and reading them HERE keeps the work in this
 * scope, so scrolling a rail only recomposes the hero. The two effects live
 * here for the same reason: their `LaunchedEffect` keys are composition-time
 * reads of that same state.
 */
@Composable
private fun HomeHeroHost(
    focusedItem: State<MetaPreview?>,
    focusedFolder: State<KBFolder?>,
    focusedBrowseShortcut: State<BrowseHomeShortcut?>,
    browseShortcutArt: Map<String, BrowseShortcutArt>,
    continueWatchingItem: State<UpNextItem?>,
    heroMeta: State<Meta?>,
    heroTmdbDetail: State<TmdbDetail?>,
    heroBackdropUrl: State<String?>,
    heroLogoUrl: State<String?>,
    heroTrailerKey: State<String?>,
    heroSettledKey: State<String?>,
    isWatched: (MetaPreview) -> Boolean = { false },
    isPartiallyWatched: (MetaPreview) -> Boolean = { false },
    onResolveHeroMeta: (MetaPreview) -> Unit,
    // True while something covers the hero (the TV screensaver): the trailer
    // stops through the same autoPlayTrailer switch its own settings toggle
    // uses, so there is no second stop path to keep in step.
    trailerSuppressed: Boolean = false,
    // The same trailer's own playing state, reported back up: the screensaver's
    // arm gate needs it and nothing else on this screen does.
    onTrailerPlayingChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current

    // Batch B: resolved meta/detail/trailer belong to the focused preview only
    // once its settled key matches. Everything below reads these active values,
    // so a previous title's trailer can never pre-warm, arm or play against the
    // newly focused card.
    val heroFocusedKey = focusedItem.value?.let { "${it.id}:${it.type}" }
    val heroResolvedForFocus = heroFocusedKey != null && heroSettledKey.value == heroFocusedKey
    val activeHeroMeta = if (heroResolvedForFocus) heroMeta.value else null
    val activeHeroTmdbDetail = if (heroResolvedForFocus) heroTmdbDetail.value else null
    val activeHeroTrailerKey = if (heroResolvedForFocus) heroTrailerKey.value else null

    // Pre-warm the hero trailer resolve: on a cold start the source cache is
    // empty, so the first post-dwell resolve otherwise starts the full
    // InnerTube -> NewPipe chain only AFTER the 4s dwell elapses. Kicking the
    // resolve off in the background the moment the key arrives means the
    // post-dwell resolve is usually a cache hit (the resolve mutex coalesces
    // both callers into one network flight) and playback starts immediately.
    // The hero title's IMDb id, for the pre-warm and the IMDb leg of the
    // post-dwell resolve. Read here rather than passed in: HomeHeroHost already
    // takes the detail and the meta as State, and both are composition-time
    // reads that belong in this scope.
    val heroImdbId = com.kennyb1201.kbstream.data.imdb.ImdbTrailerData
        .imdbIdOf(activeHeroMeta?.id)

    // The IMDb pre-resolve, on its own effect so its title-page fallback (~8 s,
    // 18 s worst case) can never delay the YouTube pre-warm below: the two are
    // independent sources and the play reads whichever is ready.
    //
    // Gated (dig four, 2026-11-16, §1a). This used to fire on every hero-id
    // change whether or not a trailer could ever play - no autoplay check, no
    // suppression check - and its miss path builds a WebView and loads the IMDb
    // title page on `Dispatchers.Main.immediate`, up to 18 s of it. It now fires
    // under exactly the condition the YouTube pre-warm below uses, and the
    // resolver coalesces overlapping prefetches for the same title so the hero
    // effect restarting cannot run the chain twice.
    val heroTrailerAutoplay = AppPreferences.getHeroTrailerAutoplay(context)
    // ONE identity, not three keys (round four F2b). The hero publishes in
    // stages - the nulling, then an early detail, then the final meta - and
    // keying on the IMDb id AND the TMDB id separately restarted this effect
    // once per stage, three restarts per settled stop. The address it needs is
    // whichever id the hero actually has: an IMDb id when the add-on gave one,
    // otherwise the TMDB id the mapping resolves. That single value settles
    // once, and a stage that only fills in the OTHER id does not restart it.
    val heroPrefetchKey = heroImdbId ?: activeHeroTmdbDetail?.id
    LaunchedEffect(
        heroPrefetchKey,
        heroTrailerAutoplay,
        trailerSuppressed
    ) {
        if (!heroTrailerAutoplay || trailerSuppressed) return@LaunchedEffect
        runCatchingCancellable {
            TrailerPlayerLauncher.prefetchImdbTrailer(
                imdbId = heroImdbId,
                tmdbId = activeHeroTmdbDetail?.id,
                type = focusedItem.value?.type
            )
        }
    }

    LaunchedEffect(activeHeroTrailerKey) {
        val key = activeHeroTrailerKey
        if (
            !key.isNullOrBlank() &&
            AppPreferences.getHeroTrailerAutoplay(context)
        ) {
            runCatchingCancellable {
                // Tokens first: the mint is the part that pays for a COLD WebView,
                // and a resolve that finds the page already loaded (plus a cached
                // player token) is the whole point of the pre-warm - see
                // InnerTubeExtractor.prewarmPoTokens and the 0.9.23 capture whose
                // GVS mint spent 6027ms of a 6s budget on the cold path.
                InnerTubeExtractor.prewarmPoTokens(key)
                TrailerPlayerLauncher.resolvePlayableUrl(
                    key,
                    recordFailure = false,
                    imdbId = heroImdbId,
                    tmdbId = activeHeroTmdbDetail?.id,
                    type = focusedItem.value?.type
                )
                    // Silent in the UI (the hero keeps its backdrop), but not in
                    // the log: a pre-warm that never lands is why the post-dwell
                    // resolve pays the network again, and a capture has to be
                    // able to see that.
                    .onFailure { error ->
                        Log.w(
                            TAG,
                            "Hero trailer pre-warm for $key failed",
                            error
                        )
                    }
            }
        }
    }

    var heroTrailerReady by remember {
        mutableStateOf(false)
    }

    // Dwell before any network work: focus that survives the dwell is a
    // deliberate stop, and it is also what arms the trailer. How long that is
    // belongs to the viewer — Settings → Hero Trailer Delay.
    LaunchedEffect(
        focusedItem.value?.id,
        focusedItem.value?.type,
        // The card's SHOW identity, not the winning leg's id: the hero's card
        // is now live against the rail (see HomeScreen's
        // continueWatchingHeroItemState), and an ordinary rebuild flips the id
        // between `simkl:` and `nextup:` for the same show. Keyed on the raw id
        // that flip restarted the dwell and disarmed the trailer for a stop the
        // viewer never left.
        continueWatchingItem.value?.let { item -> upNextRailKey(item) }
    ) {
        heroTrailerReady = false

        val dwellMs = AppPreferences.getHeroTrailerDelayMs(context)
        focusedItem.value?.let {
            // B2: mark the viewer's focus arrival before the debounce so the
            // hero.switch line can separate debounce from work and report the
            // perceived switch (focus arrival -> draw).
            HeroSwitchTrace.focusArrived("${it.id}:${it.type}")
            // Debounce the RESOLVE only. The hero's text is drawn from the
            // already-known MetaPreview, so it still tracks focus instantly;
            // what waits is the work this effect would otherwise do once per
            // card crossed (see HERO_RESOLVE_DEBOUNCE_MS).
            delay(HERO_RESOLVE_DEBOUNCE_MS)
            onResolveHeroMeta(it)
            // The trailer dwell still measures from focus: the debounce is
            // inside it, so the trailer arms at the same instant it always
            // did rather than one debounce later.
            delay((dwellMs - HERO_RESOLVE_DEBOUNCE_MS).coerceAtLeast(0L))
            heroTrailerReady = true
        }
    }

    // Hero owner: a focused KB folder tile (manifest artwork) or a focused
    // catalog/Continue-Watching item. Folders render even when no catalog item
    // has been focused yet.
    val heroFolder = focusedFolder.value
    val folderBackdrop = heroFolder?.let { f ->
        f.heroBackdropUrl?.takeIf { it.isNotBlank() }
            ?: f.coverImageUrl?.takeIf { it.isNotBlank() }
    }
    val folderLogo = heroFolder?.titleLogoUrl?.takeIf { it.isNotBlank() }
    // KB's ModernHomeModels blanks the hero title for hideTitle folders (the
    // clearlogo stands alone; with no logo the hero shows artwork only).
    val folderPreview = heroFolder?.let { f ->
        MetaPreview(
            id = "kb-folder:${f.id ?: f.title}",
            type = "movie",
            name = if (f.hideTitle) "" else f.title
        )
    }

    // A focused Browse tile owns the hero the same way a folder does, but its
    // artwork is the tile lookup's answer (see KBHomeViewModel) rather than a
    // manifest: it can still be null while that lookup is in flight, and the
    // hero then falls back to the shortcut's own name.
    val heroBrowse = focusedBrowseShortcut.value
    val browseArt =
        heroBrowse?.let { shortcut -> browseShortcutArt[shortcut.chipKey()] }
    val browseBackdrop =
        browseArt?.backdropUrl?.takeIf { it.isNotBlank() }
    val browseLogo =
        browseArt?.clearlogoUrl?.takeIf { it.isNotBlank() }
    val browsePreview = heroBrowse?.let { shortcut ->
        MetaPreview(
            id = "browse:${shortcut.chipKey()}",
            type = "movie",
            name = shortcut.name
        )
    }

    // A rail tile that is not a catalog item owns the hero whenever it is
    // focused; the catalog item's meta/artwork/trailer is then left out.
    val heroOverridden = heroFolder != null || heroBrowse != null

    (browsePreview ?: folderPreview ?: focusedItem.value)?.let {
        // KB-style proportional hero: give the rails a fixed fraction of the
        // real screen height, and the hero whatever remains. Scales to any TV
        // density, unlike the old fixed 300.dp which pushed the first rail's
        // posters off the bottom on shorter panels.
        val configuration = LocalConfiguration.current
        val screenHeight = configuration.screenHeightDp.dp
        val railsFraction = 0.52f
        val heroComputedHeight =
            (screenHeight * (1f - railsFraction))
                .coerceAtMost(HomeHeroHeight)

        HomeHero(
            preview = it,
            heroHeight = heroComputedHeight,
            meta = if (heroOverridden) null else heroMeta.value,
            tmdbDetail = if (heroOverridden) null else heroTmdbDetail.value,
            heroBackdropUrl = when {
                heroFolder != null -> folderBackdrop
                heroBrowse != null -> browseBackdrop
                else -> heroBackdropUrl.value
            },
            heroLogoUrl = when {
                heroFolder != null -> folderLogo
                heroBrowse != null -> browseLogo
                else -> heroLogoUrl.value
            },
            trailerKey = if (heroOverridden) null else activeHeroTrailerKey,
            autoPlayTrailer =
                !heroOverridden &&
                    heroTrailerReady &&
                    continueWatchingItem.value == null &&
                    !trailerSuppressed &&
                    // Settings > Playback: hero trailer autoplay toggle
                    AppPreferences.getHeroTrailerAutoplay(context),
            // Settings > Interface: mute hero trailers toggle
            muted = AppPreferences.getHeroTrailerMuted(context),
            continueWatchingItem = continueWatchingItem.value,
            // Collection manifests supply their own wordmark logo — render it
            // larger than the shared TMDB hero logo. A browse shortcut is NOT
            // in that group even though it also overrides the hero: the only
            // mark it can bring is a service's or studio's TMDB brand logo, so
            // it takes the standard TMDB box and reads at the same size as a
            // catalog title's logo rather than looming over the hero in the
            // collection wordmark's frame.
            heroLogoWidth = when {
                heroFolder != null -> CollectionHeroLogoWidth
                else -> HeroLogoWidth
            },
            heroLogoHeight = when {
                heroFolder != null -> CollectionHeroLogoHeight
                else -> HeroLogoHeight
            },
            // The focused Browse tile's brand-mark candidates, so the hero
            // draws its service/studio mark the same way the tile does (and
            // shows the shortcut's name if none can be drawn). Empty for every
            // other hero owner - and for a genre / tag / decade / collection,
            // which own no mark at all and let the hero say their name.
            heroLogoUrls = browseArt?.clearlogoUrls.orEmpty(),
            // A browse chip's hero is its mark or its name and nothing else, so
            // it sits in the middle of the panel rather than at the bottom.
            centerLogo = heroBrowse != null,
            onTrailerPlayingChange = onTrailerPlayingChange,
            // One animation per settled item. A folder or a browse chip brings
            // its own art with it (or has none to wait for), so those settle
            // immediately; a catalog title waits for the resolve that publishes
            // its art and words together.
            copySettled = heroOverridden ||
                heroSettledKey.value == "${it.id}:${it.type}"
        )
    }
}

/**
 * One blended pick as the card model the rest of Home navigates with.
 *
 * `tmdb:<id>` is the id spelling every app-built TMDB row uses (see
 * `TmdbCollectionPart.toMetaPreview`), so the Detail route, the badges and the
 * hero resolve a Top Picks card exactly as they resolve a catalog card.
 */
private fun blendPickPreview(pick: BlendPick): MetaPreview =
    MetaPreview(
        id = "tmdb:${pick.tmdbId}",
        type = pick.type,
        name = pick.name,
        poster = pick.posterPath?.let { TmdbRepository.POSTER_BASE + it },
        background = pick.backdropPath?.let { TmdbRepository.BACKDROP_BASE + it },
        description = pick.overview,
        tmdbRating = pick.voteAverage
    )

/**
 * "Top Picks for You": the profile's recent completions, blended into one
 * recommendation row (see HomeViewModel's Top Picks build).
 *
 * A poster rail like any catalog rail - the same [PosterCard], the same watch
 * badges, the same long-press menu, the same focus registration and the same
 * bring-into-view spec - because a viewer should not be able to tell that this
 * row was assembled by the app rather than served by an add-on. What it does
 * NOT share is the pagination machinery: there is no catalog behind it to page,
 * so the row is exactly the picks Home built.
 *
 * It is a composable of its own rather than inline in [drawBuiltinRail] for the
 * same reason the other two built-in rows are: the branch that picks the rail
 * is about POSITION (see the arrangement), and the row is about content.
 */
/**
 * A Library list, as a Home rail.
 *
 * The cards are the Home cards - the same shapes, the same poster overrides,
 * the same focus registration - because a list the viewer pinned is a rail like
 * any other, not a second-class row. Its cards open the shared poster menu on
 * long-press with this rail attached, so "Open in Grid" can browse the whole
 * list without a second menu that could drift from the common one.
 */
// LocalBringIntoViewSpec is still experimental, the way every rail here is.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LibraryListHomeRail(
    rail: LibraryHomeRailUi,
    landscapeCards: Boolean,
    bringIntoViewSpec: BringIntoViewSpec,
    /** The band reserved under a focused rail is built from its title's box. */
    onTitleHeight: (Int) -> Unit,
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    onFocusedCard: (key: String, requester: FocusRequester) -> Unit,
    onSelectHero: (MetaPreview) -> Unit,
    onOpen: (MetaPreview) -> Unit,
    onLongPress: (MetaPreview, FocusRequester) -> Unit,
    /** The same watched badges every other rail card carries. */
    isWatched: (MetaPreview) -> Boolean,
    isPartiallyWatched: (MetaPreview) -> Boolean,
    /** Batch C: the real watched toggle for the card's TalkBack actions. */
    onWatched: (MetaPreview) -> Unit,
    /**
     * Up from a card of the rail drawn FIRST on Home opens the top bar (see
     * `homeTopRailUpHook`), exactly as it does from any other first rail. A
     * pinned list can now be that rail - the arrangement may put it above every
     * catalog - and without this the one rail at the top of the screen would be
     * the one place Up went nowhere.
     */
    onUpPressed: ((FocusRequester) -> Unit)? = null,
    // The Left-from-the-head-card opener, which every rail gets (see
    // [homeRailHeadLeftTopBarHook]).
    onHeadLeftPressed: ((FocusRequester) -> Unit)? = null
) {
    val overridePaths = rememberImageOverridePaths()
    val cardSize = rememberHomeRailCardSize(landscapeCards)
    val cardWidth = cardSize.width
    val cardHeight = cardSize.height

    Column(
        modifier = Modifier
            .padding(start = TvSafeAreaHorizontal, top = 0.dp, bottom = 0.dp)
            // Stay composed while a card inside holds focus: a glide down the
            // column may scroll this row out of the column's window with the
            // focused card still in it (see keepComposedWhileFocused).
            .then(Modifier.keepComposedWhileFocused())
    ) {
        // The pin's stored name, plus what the loaded items ARE: a pinned list
        // can be all films, all shows or a mix, and the heading is the only
        // place this rail draws the type (the cards carry no badge). The
        // suffix is display only - the pin keeps the name the rename owns.
        SectionTitle(
            rail.pin.name + libraryRailTypeSuffix(rail.items.map { it.type }),
            onHeight = onTitleHeight
        )

        CompositionLocalProvider(
            LocalBringIntoViewSpec provides bringIntoViewSpec
        ) {
            LazyRow(
                contentPadding = PaddingValues(
                    start = RailHorizontalStartPadding,
                    end = TvSafeAreaHorizontal,
                    top = 10.dp,
                    bottom = 12.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                // F5: cards just off screen are composed while the rail is idle,
                // so walking into them is a draw, not a build (the window rides
                // the state - see rememberIdleLazyListState).
                state = rememberIdleLazyListState(),
                // Batch 5: focusGroup keeps 1D focus search inside the rail.
                modifier = Modifier.focusGroup(),
            ) {
                itemsIndexed(
                    items = rail.items,
                    // The rail is part of the key: the same title can sit in
                    // two pinned lists, and one card's requester must not
                    // overwrite the other's (the bug the catalog rails key
                    // their cards against).
                    key = { _, meta ->
                        "librail|" + rail.pin.key + "|" + meta.type + ":" + meta.id
                    },
                    contentType = { _, _ -> "library-list-card" }
                ) { index, meta ->
                    // F4's measurement (spec 2026-11-16, round three; S1 in
                    // dig four): one tick per composition of a rail ITEM, so
                    // a held walk has a number to read before anything is
                    // wrapped in `remember`. A `SideEffect` runs after the
                    // composition it belongs to is applied, so an item Compose
                    // skips does not tick.
                    //
                    // `first` (0.9.394) is the half the 0.9.393 paste could not
                    // separate: a SideEffect ticks on the card's first
                    // composition too, and a row streaming in composes fourteen
                    // cards in one frame by design. Deliberately NOT snapshot
                    // state - a `mutableStateOf` write here would invalidate the
                    // very scope being measured.
                    val composedBefore =
                        remember { java.util.concurrent.atomic.AtomicBoolean(false) }
                    SideEffect {
                        RecompositionTrace.noteRailItem(
                            android.os.SystemClock.elapsedRealtime(),
                            firstComposition = !composedBefore.getAndSet(true)
                        )
                    }
                    val requester = remember { FocusRequester() }
                    // Batch 5: per-card watched derivedState. A watched-set
                    // publish invalidates only the cards whose verdict flips.
                    val currentIsWatched = rememberUpdatedState(isWatched)
                    val currentPartialWatched = rememberUpdatedState(isPartiallyWatched)
                    val watched by remember(meta.id, meta.type) {
                        derivedStateOf { currentIsWatched.value(meta) }
                    }
                    val partiallyWatched by remember(meta.id, meta.type) {
                        derivedStateOf { currentPartialWatched.value(meta) }
                    }
                    val cardKey =
                        LIBRARY_RAIL_CARD_KEY_PREFIX + rail.pin.key + "|" + meta.type + ":" + meta.id
                    DisposableEffect(requester, cardKey) {
                        cardFocusRequesters[cardKey] = requester
                        onDispose { cardFocusRequesters.remove(cardKey) }
                    }

                    // A Library row may carry no art of its own: an imported
                    // list's media is a title, a year and ids, and its rail
                    // drew title-only tiles beside rails that had posters.
                    // Such a row is resolved by its id - the same TMDB lookup a
                    // landscape card already makes (see
                    // [rememberGlobalLandscapeArt] and [rememberTitlePosterArt]).
                    // The title stays the fallback for an id TMDB cannot draw.
                    //
                    // A row's OWN poster is a first attempt, not a verdict (see
                    // [CarriedArt]): Trakt's rails ship a poster URL that can
                    // fail to load, and the old "has art" test switched the
                    // resolvers off on the strength of the URL alone - so the
                    // rail sat title-only beside an imported-list rail of
                    // posters, whose rows carry no art and are resolved by id.
                    // The URL is drawn while it loads (no call, no change), and
                    // once its loader reports a failure the resolvers are armed
                    // and the card uses what TMDB answers.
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

                    // The whole focus chain is remembered (perf spec
                    // 2026-11-22, item 4 remainder). It could not be before:
                    // its first link is the hero flight, which used to build a
                    // fresh shared-element node on every pass. Both hooks and
                    // the focus listener read their callbacks at the moment
                    // they fire, so a remembered chain cannot go stale - and
                    // each hook keeps its "absent when the caller has no
                    // callback" shape, which is part of the keys.
                    val currentOnFocusedCard =
                        rememberUpdatedState(onFocusedCard)
                    val currentOnSelectHero =
                        rememberUpdatedState(onSelectHero)
                    val currentOnUpPressed =
                        rememberUpdatedState(onUpPressed)
                    val currentOnHeadLeftPressed =
                        rememberUpdatedState(onHeadLeftPressed)
                    val hero = Modifier.heroSourceElement(meta.type, meta.id)
                    val cardModifier = remember(
                        hero,
                        meta,
                        cardKey,
                        index,
                        requester,
                        cardWidth,
                        cardHeight,
                        onUpPressed != null,
                        onHeadLeftPressed != null
                    ) {
                        Modifier
                            .then(hero)
                            .homeRailHeadLeftEdgeStop(index == 0)
                            .focusRequester(requester)
                            .width(cardWidth)
                            .height(cardHeight)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    currentOnFocusedCard.value(cardKey, requester)
                                    currentOnSelectHero.value(meta)
                                }
                            }
                            .then(
                                Modifier.homeTopRailUpHook(
                                    requester,
                                    if (onUpPressed == null) {
                                        null
                                    } else {
                                        { r -> currentOnUpPressed.value?.invoke(r) }
                                    }
                                )
                            )
                            // Left from the head card summons the top bar, on
                            // every rail (see [homeRailHeadLeftTopBarHook]).
                            .homeRailHeadLeftTopBarHook(
                                isHeadCard = index == 0,
                                requester = requester,
                                openTopBar = if (onHeadLeftPressed == null) {
                                    null
                                } else {
                                    { r -> currentOnHeadLeftPressed.value?.invoke(r) }
                                }
                            )
                    }

                    // Stable per-card handlers (perf spec 2026-11-22, item 4
                    // remainder), the shape the catalog rail below already
                    // uses: the card's identity does not change when the rail
                    // republishes or a focus step runs, so a fresh
                    // `{ onOpen(meta) }` here made every visible card
                    // non-skippable. The handler is read through
                    // rememberUpdatedState so a new closure from the caller does
                    // not rebuild the card's own.
                    val currentOnOpen = rememberUpdatedState(onOpen)
                    val currentOnLongPress = rememberUpdatedState(onLongPress)
                    val cardClick = remember(meta) { { currentOnOpen.value(meta) } }
                    val cardLongClick = remember(meta, requester) {
                        { currentOnLongPress.value(meta, requester) }
                    }
                    // The failure callback writes through the delegate of the
                    // state it is remembered on, so it is keyed on that state's
                    // own key: a stale delegate would arm a resolver that no
                    // longer paints.
                    val cardArtFailed: (Throwable?) -> Unit =
                        remember(meta.poster) { { carriedArtFailed = true } }
                    Box(
                        modifier = Modifier
                            .width(cardWidth)
                            .height(cardHeight + PosterFocusHeadroom)
                            .padding(end = HomeRailGap),
                        contentAlignment = Alignment.Center
                    ) {
                        val railArtPx = rememberRailArtPx(landscapeCards)
                        if (landscapeCards) {
                            val cardArt = landscapeCardArt(
                                paths = overridePaths,
                                rawId = meta.id,
                                base = resolvedLandscapeArt,
                                posterUrl = carriedArt.effective ?: resolvedPoster,
                                addonBackdrop = carriedArt.effective
                            )
                            LandscapeCard(
                                requestWidthPx = railArtPx.width,
                                requestHeightPx = railArtPx.height,
                                // The drawn card's width - the rail's width
                                // less the gap the wrapper pads off. With it the
                                // card is a plain Box instead of a SubcomposeLayout
                                // per tile (see LandscapeCard.cardWidth), and the
                                // corner logo and rank keep the exact number the
                                // measured box used to hand them.
                                cardWidth = cardWidth - HomeRailGap,
                                backdropUrl = cardArt.backdropUrl,
                                logoUrl = cardArt.logoUrl,
                                logoOverrideId = meta.id,
                                bakedTitle = cardArt.baked,
                                onBackdropError = cardArtFailed,
                                fallbackTitle = meta.name,
                                contentDescription = meta.name,
                                // The card's Detail identity, so the panel's
                                // pills act on it (F6a2 + audit A4).
                                spotlightId = meta.id,
                                spotlightType = meta.type,
                                airDate = meta.releaseInfo,
                                isWatched = watched,
                                isPartiallyWatched = partiallyWatched,
                                onClick = cardClick,
                                onLongClick = cardLongClick,
                                semanticsActions = homeCardMenuActions(
                                    meta = meta,
                                    watched = watched,
                                    partiallyWatched = partiallyWatched,
                                    onClick = cardClick,
                                    onWatched = { onWatched(meta) }
                                ),
                                modifier = cardModifier
                            )
                        } else {
                            PosterCard(
                                requestWidthPx = railArtPx.width,
                                requestHeightPx = railArtPx.height,
                                posterUrl = imageOverridePosterUrl(
                                    paths = overridePaths,
                                    rawId = meta.id,
                                    fallbackUrl = carriedArt.effective ?: resolvedPoster,
                                    requestWidthPx = railArtPx.width
                                ),
                                onPosterError = cardArtFailed,
                                contentDescription = meta.name,
                                spotlightId = meta.id,
                                spotlightType = meta.type,
                                isWatched = watched,
                                airDate = meta.releaseInfo,
                                isPartiallyWatched = partiallyWatched,
                                onClick = cardClick,
                                onLongClick = cardLongClick,
                                semanticsActions = homeCardMenuActions(
                                    meta = meta,
                                    watched = watched,
                                    partiallyWatched = partiallyWatched,
                                    onClick = cardClick,
                                    onWatched = { onWatched(meta) }
                                ),
                                modifier = cardModifier
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun homeCardMenuActions(
    meta: MetaPreview,
    watched: Boolean,
    partiallyWatched: Boolean,
    onClick: () -> Unit,
    onWatched: () -> Unit
): List<KBCustomAction> {
    // Batch 1 input fix: remembered label bundle + action list. The old body
    // rebuilt 17 stringResource reads and a fresh lambda list on every card
    // recomposition, defeating skipping for the whole card sub-tree.
    val libraryTarget = remember(meta.type, meta.id, meta.name, meta.poster) {
        LibraryAddTarget(
            mediaType = meta.type,
            imdbId = null,
            tmdbId = meta.id.toIntOrNull(),
            title = meta.name,
            year = null,
            posterUrl = meta.poster
        )
    }
    val hide = remember(meta.name, meta.type, meta.poster, meta.id, meta.yearOrNull) {
        hideTarget(
            meta.name,
            meta.type,
            meta.poster,
            listOf(meta.id),
            year = meta.yearOrNull
        )
    }
    return rememberPosterCardMenuActions(
        libraryTarget = libraryTarget,
        hideTarget = hide,
        watched = watched,
        partiallyWatched = partiallyWatched,
        hasReminder = meta.type == "series",
        onClick = onClick,
        onWatched = onWatched
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BuiltinTopPicksRail(
    picks: List<BlendPick>,
    title: String,
    /**
     * The Home card shape, the same switch the catalog rails obey (Settings'
     * landscape cards / landscape posters - see
     * [AppPreferences.homeLandscapeActive]).
     *
     * This row drew portrait tiles whatever that switch said, which made it the
     * one rail on Home that ignored the viewer's shape choice (field
     * 2026-10-28). The row is made of the same cards as a catalog rail, so it
     * reads the same answer they do.
     */
    landscapeCards: Boolean,
    /**
     * The row's resolved landscape artwork, keyed by `landscapeArtKey()` -
     * the same map a catalog rail carries in `Rail.landscapeArt` and the same
     * resolver fills (see [HomeViewModel.topPicksArt]).
     *
     * Without it this row hardcoded a null wordmark and fell back to the
     * pick's poster for its backdrop, so a landscape Home drew "Top Picks for
     * You" as poster-shaped art with no wordmark - the one rail that ignored
     * both halves of the landscape card's artwork (field 2026-10-28).
     */
    art: Map<String, LandscapeArt>,
    bringIntoViewSpec: BringIntoViewSpec,
    onTitleHeight: (Int) -> Unit,
    /**
     * Every card's own [FocusRequester], keyed by the key its focus reports -
     * registered as the cards COMPOSE and dropped as they leave, so Home's
     * return-from-Detail restore can ask for the card the viewer left on (the
     * same map the catalog rails fill).
     */
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    onFocusedCard: (key: String, requester: FocusRequester) -> Unit,
    isWatched: (MetaPreview) -> Boolean,
    isPartiallyWatched: (MetaPreview) -> Boolean,
    onWatched: (MetaPreview) -> Unit,
    onSelectHero: (MetaPreview) -> Unit,
    onOpen: (MetaPreview) -> Unit,
    onLongPress: (MetaPreview, FocusRequester) -> Unit,
    // Non-null only when this rail is the one Home draws first (see
    // [homeTopRailUpHook]); a personal row the viewer has moved to the top of
    // Home takes the top-bar hook like any other rail.
    onUpPressed: ((FocusRequester) -> Unit)? = null,
    // The Left-from-the-head-card opener, which every rail gets (see
    // [homeRailHeadLeftTopBarHook]).
    onHeadLeftPressed: ((FocusRequester) -> Unit)? = null
) {
    // The viewer's chosen stills, resolved once for this row's cards - the same
    // call the enclosing screen makes for the catalog rails.
    val overridePaths = rememberImageOverridePaths()

    Column(
        modifier = Modifier
            .padding(start = TvSafeAreaHorizontal, top = 0.dp, bottom = 0.dp)
            // See keepComposedWhileFocused: the row has to outlive the column's
            // window while one of its cards holds a gliding focus.
            .then(Modifier.keepComposedWhileFocused())
    ) {
        SectionTitle(title, onHeight = onTitleHeight)

        CompositionLocalProvider(
            LocalBringIntoViewSpec provides bringIntoViewSpec
        ) {
            LazyRow(
                contentPadding = PaddingValues(
                    start = RailHorizontalStartPadding,
                    end = TvSafeAreaHorizontal,
                    top = 10.dp,
                    bottom = 12.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                // F5: the same idle window the catalog rails keep.
                state = rememberIdleLazyListState(),
                modifier = Modifier.focusGroup(),
            ) {
                itemsIndexed(
                    items = picks,
                    // Deduped across seeds where the row is built (see
                    // mergeTopPicksSeeds), so a title cannot repeat here.
                    key = { _, pick -> "${pick.type}:${pick.tmdbId}" },
                    contentType = { _, _ -> "top-picks-card" }
                ) { index, pick ->
                    val meta = blendPickPreview(pick)
                    val requester = remember { FocusRequester() }
                    // Batch 5: per-card watched derivedState (see the Library rail).
                    val currentIsWatched = rememberUpdatedState(isWatched)
                    val currentPartialWatched = rememberUpdatedState(isPartiallyWatched)
                    val watched by remember(meta.id, meta.type) {
                        derivedStateOf { currentIsWatched.value(meta) }
                    }
                    val partiallyWatched by remember(meta.id, meta.type) {
                        derivedStateOf { currentPartialWatched.value(meta) }
                    }
                    val cardKey = TOP_PICKS_CARD_KEY_PREFIX + "${pick.type}:${pick.tmdbId}"
                    DisposableEffect(requester, cardKey) {
                        cardFocusRequesters[cardKey] = requester
                        onDispose { cardFocusRequesters.remove(cardKey) }
                    }

                    // F4's measurement - the Top Picks row ticks the same
                    // counter as the catalog rails, so a walk across a mixed
                    // Home produces one number. `first` as everywhere else
                    // (0.9.394): a card composing for the first time is not a
                    // card invalidating.
                    val composedBefore =
                        remember { java.util.concurrent.atomic.AtomicBoolean(false) }
                    SideEffect {
                        RecompositionTrace.noteRailItem(
                            android.os.SystemClock.elapsedRealtime(),
                            firstComposition = !composedBefore.getAndSet(true)
                        )
                    }

                    // D1: the shape, the card and the slot all follow Poster
                    // Size and the Home landscape setting.
                    val cardSize = rememberHomeRailCardSize(landscapeCards)
                    val cardWidth = cardSize.width
                    val cardHeight = cardSize.height
                    // The whole focus chain is remembered (perf spec
                    // 2026-11-22, item 4 remainder). It could not be before:
                    // its first link is the hero flight, which used to build a
                    // fresh shared-element node on every pass. Both hooks and
                    // the focus listener read their callbacks at the moment
                    // they fire, so a remembered chain cannot go stale - and
                    // each hook keeps its "absent when the caller has no
                    // callback" shape, which is part of the keys.
                    val currentOnFocusedCard =
                        rememberUpdatedState(onFocusedCard)
                    val currentOnSelectHero =
                        rememberUpdatedState(onSelectHero)
                    val currentOnUpPressed =
                        rememberUpdatedState(onUpPressed)
                    val currentOnHeadLeftPressed =
                        rememberUpdatedState(onHeadLeftPressed)
                    val hero = Modifier.heroSourceElement(meta.type, meta.id)
                    val cardModifier = remember(
                        hero,
                        meta,
                        cardKey,
                        index,
                        requester,
                        cardWidth,
                        cardHeight,
                        onUpPressed != null,
                        onHeadLeftPressed != null
                    ) {
                        Modifier
                            .then(hero)
                            .homeRailHeadLeftEdgeStop(index == 0)
                            .focusRequester(requester)
                            .width(cardWidth)
                            .height(cardHeight)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    currentOnFocusedCard.value(cardKey, requester)
                                    currentOnSelectHero.value(meta)
                                }
                            }
                            .then(
                                Modifier.homeTopRailUpHook(
                                    requester,
                                    if (onUpPressed == null) {
                                        null
                                    } else {
                                        { r -> currentOnUpPressed.value?.invoke(r) }
                                    }
                                )
                            )
                            // Left from the head card summons the top bar, on
                            // every rail (see [homeRailHeadLeftTopBarHook]).
                            .homeRailHeadLeftTopBarHook(
                                isHeadCard = index == 0,
                                requester = requester,
                                openTopBar = if (onHeadLeftPressed == null) {
                                    null
                                } else {
                                    { r -> currentOnHeadLeftPressed.value?.invoke(r) }
                                }
                            )
                    }

                    Box(
                        modifier = Modifier
                            .width(cardWidth)
                            .height(cardHeight + PosterFocusHeadroom)
                            .padding(end = HomeRailGap),
                        contentAlignment = Alignment.Center
                    ) {
                        val blendedArt = art[meta.landscapeArtKey()]
                        // Stable per-card handlers (perf spec 2026-11-22, item
                        // 4 remainder): remembered per item, with the handlers
                        // read through rememberUpdatedState - a fresh closure
                        // from the caller must not rebuild the card.
                        val currentOnOpen = rememberUpdatedState(onOpen)
                        val currentOnLongPress = rememberUpdatedState(onLongPress)
                        val cardClick = remember(meta) { { currentOnOpen.value(meta) } }
                        val cardLongClick = remember(meta, requester) {
                            { currentOnLongPress.value(meta, requester) }
                        }

                        val railArtPx = rememberRailArtPx(landscapeCards)
                        if (landscapeCards) {
                            val cardArt = landscapeCardArt(
                                paths = overridePaths,
                                rawId = meta.id,
                                base = blendedArt,
                                posterUrl = meta.poster,
                                addonBackdrop = meta.background
                            )
                            LandscapeCard(
                                requestWidthPx = railArtPx.width,
                                requestHeightPx = railArtPx.height,
                                cardWidth = cardWidth - HomeRailGap,
                                backdropUrl = cardArt.backdropUrl,
                                logoUrl = cardArt.logoUrl,
                                logoOverrideId = meta.id,
                                bakedTitle = cardArt.baked,
                                fallbackTitle = meta.name,
                                contentDescription = meta.name,
                                spotlightId = meta.id,
                                spotlightType = meta.type,
                                airDate = meta.releaseInfo,
                                isWatched = watched,
                                isPartiallyWatched = partiallyWatched,
                                onClick = cardClick,
                                onLongClick = cardLongClick,
                                semanticsActions = homeCardMenuActions(
                                    meta = meta,
                                    watched = watched,
                                    partiallyWatched = partiallyWatched,
                                    onClick = cardClick,
                                    onWatched = { onWatched(meta) }
                                ),
                                modifier = cardModifier
                            )
                        } else {
                            PosterCard(
                                requestWidthPx = railArtPx.width,
                                requestHeightPx = railArtPx.height,
                                posterUrl = meta.poster,
                                contentDescription = meta.name,
                                spotlightId = meta.id,
                                spotlightType = meta.type,
                                isWatched = watched,
                                airDate = meta.releaseInfo,
                                isPartiallyWatched = partiallyWatched,
                                onClick = cardClick,
                                onLongClick = cardLongClick,
                                semanticsActions = homeCardMenuActions(
                                    meta = meta,
                                    watched = watched,
                                    partiallyWatched = partiallyWatched,
                                    onClick = cardClick,
                                    onWatched = { onWatched(meta) }
                                ),
                                modifier = cardModifier
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Continue Watching, as a rail whose POSITION the home manager owns.
 *
 * A composable of its own rather than an `item` in the rail column, because
 * where it sits is no longer the column's to decide: the merged arrangement is
 * (see KBHomeSlots.buildMergedEntries), which is what lets it be moved below a
 * catalog or hidden outright. The content is unchanged - the same cards, the
 * same hero hand-off, the same up-to-the-topbar hook - so nothing about how the
 * rail behaves on screen moved with it.
 *
 * Its callbacks are the enclosing screen's own local functions passed down:
 * they touch focus, the hero and the menus, which all live up there.
 */
// LocalBringIntoViewSpec is still experimental; the enclosing rail column opts
// in the same way.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BuiltinContinueWatchingRail(
    cards: List<UpNextItem>,
    title: String,
    bringIntoViewSpec: BringIntoViewSpec,
    onTitleHeight: (Int) -> Unit,
    onCardFocusRequester: (FocusRequester) -> Unit,
    /**
     * Every card's own [FocusRequester], keyed by the key its focus reports and
     * dropped again when the card leaves, filled as the cards COMPOSE (see the
     * registration in the items block below).
     *
     * Home's return-from-Detail restore looks the remembered card up in here
     * (the screen's `railFocusRequesters`), and it can only do that if the cards
     * registered themselves: the composition that owns a requester is the one
     * being built on the way back, so a map filled only when a card takes focus
     * is empty for the whole restore window.
     */
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    /**
     * The card D-pad focus has just landed on: its key and its own requester,
     * reported on every focus change.
     *
     * The requester is what keeps Home's [focusedCardRequester] current, so the
     * bar's dismiss comes back to where the viewer was; the key rides along
     * because it is what Home remembers for the return from Detail (see
     * [HomeViewModel.lastFocusedRailItemKey]), and only the card knows its own
     * name.
     */
    onFocusedCard: (key: String, requester: FocusRequester) -> Unit,
    onOpenUpNext: (UpNextItem) -> Unit,
    onLongPress: (UpNextItem) -> Unit,
    onSelectHero: (MetaPreview, UpNextItem) -> Unit,
    /**
     * Bumped by the screen when an action removed the card focus was on, so
     * this rail lands on its new head whether or not the viewer had walked it
     * by hand (see the landing below).
     */
    landOnHeadSignal: Int = 0,
    /**
     * Whether this composition of Home is a FRESH entry: cold start, or any
     * entry with no Detail-return focus-restore target (see
     * [com.kennyb1201.kbstream.ui.home.HomeViewModel.lastFocusedRailItemKey],
     * which is non-null exactly when there is one). Only then may the landing
     * below complete itself on this rail's head (see
     * [continueWatchingLandsOnFreshEntry]); a return from Detail has a restore
     * target and the ViewModel's own restore owns focus there.
     */
    isFreshEntry: Boolean = false,
    /**
     * Whether a hero item sits above this rail (Spotlight), in which case the
     * fresh-entry landing never runs: landing here would scroll the hero off the
     * top of the list (spec 2026-11-12, F5).
     */
    heroPresent: Boolean = false,
    /**
     * Whether the viewer has moved focus themselves since this entry - the
     * fresh-entry landing's licence (see [continueWatchingLandsOnFreshEntry]).
     *
     * False means no D-pad press has happened yet, so whatever holds focus is
     * the framework's default rather than a choice, whichever rail it landed on,
     * and completing the landing takes nothing from the viewer. True means they
     * have started navigating, and this rail leaves focus where they put it.
     */
    viewerMovedFocusSinceEntry: Boolean = false,
    /**
     * True while a billboard turn or its entry focus claim is in flight. A
     * relocation into this rail during that window is not a rail entry, so the
     * head landing stands down rather than pulling focus off the billboard.
     */
    billboardClaimInFlight: Boolean = false,
    /**
     * Where the rails column sits in the window, recorded from its own layout by
     * Home.
     *
     * A fresh entry is not landed until the head card is VISIBLE (see the
     * verdict below), and "visible" is a question only the column can answer:
     * it is the viewport the rails scroll in, and the card's own bounds say
     * nothing without it. On a cold start the column seeds at the top, the
     * viewport under the hero is short, and the rail this landing picks can sit
     * below it - focus delivered, card unseen, first D-pad press doing the
     * scroll by hand (field, 2026-10-24).
     */
    railsViewportBounds: LandingBounds,
    // Non-null only when this rail is the one Home draws first (see
    // [homeTopRailUpHook]).
    onUpPressed: ((FocusRequester) -> Unit)? = null,
    // The Left-from-the-head-card opener, which every rail gets (see
    // [homeRailHeadLeftTopBarHook]).
    onHeadLeftPressed: ((FocusRequester) -> Unit)? = null,
    /**
     * This rail's first paint with cards - how many, and how many of those have
     * art - reported once per composition (spec 2026-11-24, F1).
     *
     * The rail is the only place that knows it composed: an empty list draws no
     * rail at all (see `builtinWithContent`), so the first non-empty pass IS the
     * paint, and a load that publishes cards and never reaches this is a load
     * that never composed. Null for a test or a surface that does not report.
     */
    /**
     * The rail's position and Home's state at the moment it reports (spec
     * 2026-12-11, F1). A provider rather than a value: the rail reads it at the
     * EVENT, so a scroll never recomposes the rail to report a number, and the
     * facts are as fresh as the frame they describe.
     */
    composeFacts: () -> CwComposeFacts = { CwComposeFacts() },
    onFirstPaint: ((cards: Int, withArt: Int, facts: CwComposeFacts) -> Unit)? = null,
    /**
     * The rail entered composition, before it painted. The other end of
     * [onFirstPaint]'s distance: see
     * [HomeViewModel.noteContinueWatchingComposed].
     */
    onComposed: ((CwComposeFacts) -> Unit)? = null
) {
    // Where this rail's scroll position lives. The LazyRow used to keep its
    // state to itself; the landing below has to be able to put the rail back on
    // its head, so the rail owns it now (the default state was a remembered
    // one either way, so nothing else about the row moves).
    val railState = rememberIdleLazyListState()

    // Where the head card sits in the window, recorded from the card's own
    // layout and read by the fresh-entry landing's visibility check (see
    // [landingCardOnScreen]). A plain holder rather than state: it moves on
    // every scroll frame, and nothing composes on it.
    val headCardBounds = remember { LandingBounds() }

    // The rail's own handle on the rails column. Asking it to bring this rail
    // into view produces the same scroll the D-pad's traversal would, through
    // the same [LocalBringIntoViewSpec] Home provides - which is the point: the
    // landing has to rest WHERE a press would have taken the viewer, not at a
    // second geometry invented here (see the landing below).
    val railAnchor = remember { BringIntoViewRequester() }

    // Every card keeps a requester of its OWN, keyed by the show, and the
    // landing below looks the head's up by that key (2026-12-06).
    //
    // This used to be one rail-owned requester attached to whichever card sat
    // at index 0. That handle belongs to a SLOT, not to a card: on a reorder
    // (an action reorders the row, a tracker leg moves a show) the show that was
    // focused either kept a handle that had moved to another card or lost the one
    // it had, and focus was left riding the position instead of the show. With
    // one handle per show the landing and Home's return-from-Detail restore both
    // name a card, and a reorder cannot repoint either at its neighbour.

    // Whether focus is anywhere inside this rail. `hasFocus` and not
    // `isFocused`: the LazyRow itself is not focusable - its cards are - and a
    // parent's `hasFocus` is "this node or any child of it".
    var railHasFocus by remember { mutableStateOf(false) }

    // Set once and never cleared: the rail is the viewer's from the moment they
    // walk it (see [continueWatchingWalkedByFocus]).
    var viewerWalkedRail by remember { mutableStateOf(false) }

    // Identity of the card at the head - what the log lines below name. Keyed on
    // the head rather than on the card LIST so the landing runs on the update
    // that actually changes what is first: re-emitting the same list is not a
    // reason to move focus, and an intermediate load (the local snapshot) whose
    // head the enriched merge then replaces is corrected by the merge's own
    // pass, whose head is the final one.
    //
    // The landing is keyed on [headRailKey] rather than on this id (spec
    // 2026-11-30, F2): the merge keeps the WINNING leg's UpNextItem.id, so an
    // ordinary rebuild can flip `history:…` to `simkl:…` for the SAME show, and
    // an id-keyed landing re-ran on that flip - scroll to the head plus a head
    // requestFocus(), even for a viewer who had already walked the rail. The
    // rail key is the show, so a leg flip no longer moves the landing; a genuine
    // head change still does.
    val headId = cards.firstOrNull()?.id
    val headRailKey = cards.firstOrNull()?.let { item -> upNextRailKey(item) }

    // One line per load, on the first pass that has a card to draw (spec
    // 2026-11-24, F1). Keyed on the head rather than on the list: a republish
    // that keeps the head is not a first paint, and the enriched merge that
    // replaces the seed usually keeps it.
    var firstPaintReported by remember { mutableStateOf(false) }
    // Entering composition at all, once per rail instance. The report needs this
    // separately from the paint below: `home.cwFirstPaint total=100185ms` cannot
    // say whether the rail was never handed to the screen, or was on screen and
    // could not finish a frame - and those two are fixed in different places.
    LaunchedEffect(Unit) {
        onComposed?.invoke(composeFacts())
    }
    LaunchedEffect(headId) {
        if (headId != null && !firstPaintReported) {
            firstPaintReported = true
            onFirstPaint?.invoke(
                cards.size,
                cards.count { item -> upNextCardHasArt(item) },
                composeFacts()
            )
        }
    }

    // The value of [landOnHeadSignal] the landing last answered. A value that
    // has moved means an ACTION removed the card the viewer was on - their
    // place is gone, so the head is owed the focus even though they had walked
    // the rail themselves.
    var answeredLandingSignal by remember { mutableStateOf(landOnHeadSignal) }

    // One shot for the life of this composition. The fresh-entry landing below
    // is Home completing the landing it owed the viewer on entry, not a thing
    // to redo on every load that follows. Deliberately NOT reset by
    // [landOnHeadSignal]: a card deleted mid-session is that signal's own
    // landing, and it has to be able to run even after this one has fired.
    var initialLandingDone by remember { mutableStateOf(false) }

    // Continue Watching lands on its head (the reported bug: the rail finished
    // loading with focus on the card that WAS first, and the new first card off
    // to the left). Also keyed on [railHasFocus] so a load that arrives while
    // the viewer is elsewhere is corrected the moment they enter the rail,
    // instead of leaving them on a rail anchored away from its own first card.
    //
    // The fresh-entry branch reads the viewer's intent latch from the body
    // rather than the key list: the effect already re-runs on the update that
    // matters - the head appearing ([headRailKey]) - and a key would make a D-pad
    // press run a landing that then has to decide it is not one. Where focus
    // rests is not consulted at all (see [continueWatchingLandsOnFreshEntry]).
    //
    // Whether the decline has been said on HOME_FOCUS yet. The effect re-runs on
    // focus and on later loads; one line is the report.
    var loggedFreshEntryDecline by remember { mutableStateOf(false) }

    LaunchedEffect(headRailKey, railHasFocus, landOnHeadSignal, billboardClaimInFlight) {
        // No cards left at all: there is nothing in this row to land on, and
        // asking a detached requester only burns the budget. The framework's
        // own relocation picks up the row below, which is the same place the
        // viewer would press Down to reach.
        if (headId == null) return@LaunchedEffect
        // Set when this pass is the fresh-entry landing, so the log at the end
        // can name the branch that ran and the head it chose.
        var freshEntryLanding = false
        if (landOnHeadSignal != answeredLandingSignal) {
            answeredLandingSignal = landOnHeadSignal
            // The walk latch is cleared with it: the card the viewer had chosen
            // has been deleted, so this landing is their new place rather than
            // a load moving focus out from under them.
            viewerWalkedRail = false
        } else if (
            continueWatchingLandsOnFreshEntry(
                isFreshEntry = isFreshEntry,
                initialLandingDone = initialLandingDone,
                viewerMovedFocusSinceEntry = viewerMovedFocusSinceEntry,
                // Spotlight's hero is the rails list's OWN first item, so a
                // landing on this rail scrolls the column - and takes the 52%
                // hero off the top with it (spec 2026-11-12, F5). The hero owns
                // the entry focus there instead (see SpotlightHeroSection's
                // claimEntryFocus), so this landing declines.
                heroPresent = heroPresent
            )
        ) {
            // Fresh entry, data has arrived, and the viewer has pressed nothing:
            // whatever holds focus is the framework's default, not a choice, so
            // moving is finishing the landing rather than stealing focus from
            // the viewer. One shot - every later load takes the gate below.
            initialLandingDone = true
            freshEntryLanding = true
        } else {
            if (
                isFreshEntry &&
                !initialLandingDone &&
                viewerMovedFocusSinceEntry &&
                !loggedFreshEntryDecline
            ) {
                loggedFreshEntryDecline = true
                Log.i(
                    "HOME_FOCUS",
                    "Fresh-entry landing declined: viewer moved focus first; " +
                        "Continue Watching head " + headId + " left where it is"
                )
            }
            if (!continueWatchingLandsOnHead(railHasFocus, viewerWalkedRail, billboardClaimInFlight)) {
                if (railHasFocus && !viewerWalkedRail && billboardClaimInFlight) {
                    Log.i(
                        "HOME_FOCUS",
                        "CW head landing declined: billboard turn/claim in flight"
                    )
                }
                return@LaunchedEffect
            }
        }
        // Put the head card on screen first: until it is laid out there is no
        // focus node to ask for. This is also the scroll the viewer was making
        // by hand - after the head changed, the list kept the CARD that was
        // first at the leading edge, which is where "press Left to see the new
        // first item" came from.
        railState.scrollToItem(CONTINUE_WATCHING_HEAD_INDEX)
        // The focus ask needs the card attached, and one frame is not always
        // enough on a busy first composition - the retry the guide's focus
        // grabs use. requestFocus() reports a miss by its RETURN value (it
        // throws only for a requester with nothing attached), so success is
        // read from it rather than from runCatching alone.
        // Two consecutive acceptances, not one (see [FocusLandingVerdict]):
        // an answer that accepted and was disposed a frame later - the rail
        // reloading under the landing - used to be logged as a delivery here.

        // The head's OWN handle, looked up through the show it belongs to (see
        // the per-card requesters above). Re-read on every attempt: the head may
        // compose after the landing starts, and on a reorder this is the new
        // head's handle rather than the slot's.
        val headCardKey = headRailKey?.let { key ->
            CONTINUE_WATCHING_CARD_KEY_PREFIX + key
        }

        // Whether the ask has ever been ACCEPTED. Kept apart from [landed]
        // because the fresh-entry landing now has two ways to fail - focus
        // never delivered, and focus delivered onto a card that is not on
        // screen - and the HOME_FOCUS line at the end has to say which one it
        // was (see the report below).
        var focusDelivered = false
        var landed = false
        var attempts = 0
        val verdict = FocusLandingVerdict()
        while (!landed && attempts < CONTINUE_WATCHING_LANDING_ATTEMPTS) {
            awaitFrame()
            if (freshEntryLanding) {
                // The rails column's own scroll, asked the way a D-pad step
                // asks for it - through the BringIntoViewSpec Home provides - so
                // the rail comes to rest exactly where traversal would have put
                // it. A fresh entry has no place yet, so bringing the rail the
                // landing just chose into view takes nothing from the viewer;
                // this is the scroll their first press used to perform.
                //
                // Asked per frame rather than once: the node may not be laid
                // out on the first try, and a bring-into-view is a no-op then
                // rather than a failure (the same reason the settings search's
                // jump asks per frame).
                runCatching { railAnchor.bringIntoView() }
            }
            val headRequester = headCardKey?.let { cardFocusRequesters[it] }
            landed = headRequester != null && verdict.accepted(
                runCatching { headRequester.requestFocus() }.getOrDefault(false)
            )
            if (landed) focusDelivered = true
            if (
                landed &&
                freshEntryLanding &&
                !landingCardOnScreen(
                    cardTopPx = headCardBounds.topPx,
                    cardBottomPx = headCardBounds.bottomPx,
                    viewportTopPx = railsViewportBounds.topPx,
                    viewportBottomPx = railsViewportBounds.bottomPx
                )
            ) {
                // Focus answered, but the card it answered for is not where the
                // viewer can see it. Visibility is part of the landing now, not
                // a detail after it: an accepted focus on a card below the fold
                // is the field case, and calling that a landing is what kept it
                // invisible for three reports. Retry - the column scroll above
                // is still settling.
                landed = false
            }
            attempts++
        }
        if (freshEntryLanding) {
            // The field capture's question - which branch ran, and on what - in
            // one line. Info rather than debug, because Fire TV suppresses
            // debug output.
            val decided =
                "Fresh-entry landing on Continue Watching head " + headId
            when {
                landed ->
                    Log.i("HOME_FOCUS", decided + " after " + attempts + " frames")
                // The distinction the next field report needs: focus was
                // delivered, the SCROLL is what did not finish. Saying "gave up"
                // here would read as the focus failure this is not.
                focusDelivered -> Log.w(
                    "HOME_FOCUS",
                    decided + " landed off-screen after " + attempts +
                        " frames: the head card is outside the rails viewport"
                )
                else ->
                    Log.w("HOME_FOCUS", decided + " gave up after " + attempts + " frames")
            }
        }
        if (!freshEntryLanding) {
            val decided = "CW head landing"
            if (landed) {
                Log.i("HOME_FOCUS", "$decided landed on head $headId after $attempts frames")
            } else {
                Log.i("HOME_FOCUS", "$decided gave up on head $headId after $attempts frames")
            }
        }
    }

    Column(
        modifier = Modifier
            .padding(
                start = TvSafeAreaHorizontal,
                top = 0.dp,
                bottom = 0.dp
            )
            // The rail's own little hop on the column: this is the node a
            // fresh-entry landing asks to be brought into view (see the landing
            // above), which is what makes the whole section - title and cards -
            // the thing the column lands, rather than the head card alone.
            .bringIntoViewRequester(railAnchor)
            // See keepComposedWhileFocused: the row has to outlive the column's
            // window while one of its cards holds a gliding focus.
            .then(Modifier.keepComposedWhileFocused())
    ) {
        SectionTitle(title, onHeight = onTitleHeight)

        CompositionLocalProvider(
            LocalBringIntoViewSpec provides bringIntoViewSpec
        ) {
            LazyRow(
                state = railState,
                contentPadding = PaddingValues(
                    start = RailHorizontalStartPadding,
                    end = TvSafeAreaHorizontal,
                    top = 10.dp,
                    bottom = 12.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                // What the landing above is gated on: focus anywhere inside
                // this row (see [continueWatchingLandsOnHead]).
                modifier = Modifier.onFocusChanged { railHasFocus = it.hasFocus }.focusGroup()
            ) {
                // Indexed, so a card knows its own position: the head card is
                // the one the rail can focus, and a focus landing anywhere else
                // is the viewer walking the rail.
                itemsIndexed(
                    items = cards,
                    // Keyed by the SHOW, not by the leg that won this build:
                    // the same show's card id flips between legs across
                    // ordinary rebuilds (simkl:show-1218 / nextup:tt0096697),
                    // and disposing + recomposing every visible card for that
                    // re-decoded its art on a 192 MB heap until the system
                    // killed the app. See [upNextRailKey].
                    key = { _, item -> upNextRailKey(item) },
                    // One reuse pool for this row's own card shape. The rails'
                    // cells are different composables, so sharing a pool across
                    // them would swap contents on every scroll that crossed a
                    // boundary.
                    contentType = { _, _ -> "continue-watching" }
                ) { index, item ->
                    val requester = remember { FocusRequester() }

                    // This card's key, in this rail's own family: what Home
                    // remembers when focus lands here and what its return-from-
                    // Detail restore looks up. Registered as the card composes,
                    // and dropped as it leaves, so a disposed node is never
                    // asked for focus (see [cardFocusRequesters]).
                    val cardKey = CONTINUE_WATCHING_CARD_KEY_PREFIX + upNextRailKey(item)
                    DisposableEffect(requester, cardKey) {
                        cardFocusRequesters[cardKey] = requester
                        onDispose { cardFocusRequesters.remove(cardKey) }
                    }

                    // Carry the row's own backdrop + clearLogo into the hero
                    // preview: while TMDB resolution is pending the hero renders
                    // THESE instead of falling back to the poster (which showed
                    // as an ugly zoomed backdrop with a plain-text title).
                    val hero = MetaPreview(
                        id = item.parentId ?: item.id,
                        type = item.parentType ?: "movie",
                        name = item.title,
                        poster = item.poster,
                        background = item.backdrop,
                        logo = item.clearLogo
                    )

                    // Stable per-card handlers (perf spec 2026-11-22, item 4
                    // remainder): the card's identity does not change when the
                    // rail republishes or a focus step runs, so the fresh
                    // closures that used to sit on the card made every visible
                    // card non-skippable. The handlers are read through
                    // rememberUpdatedState, and the rail's own
                    // `viewerWalkedRail` state is keyless, so the remembered
                    // focus callback can never write through a stale delegate.
                    val currentOnOpenUpNext = rememberUpdatedState(onOpenUpNext)
                    val currentOnLongPress = rememberUpdatedState(onLongPress)
                    val currentOnCardFocusRequester =
                        rememberUpdatedState(onCardFocusRequester)
                    val currentOnFocusedCard = rememberUpdatedState(onFocusedCard)
                    val currentOnSelectHero = rememberUpdatedState(onSelectHero)
                    val cardClick = remember(item) { { currentOnOpenUpNext.value(item) } }
                    val cardLongClick = remember(item, requester) {
                        {
                            currentOnCardFocusRequester.value(requester)
                            currentOnLongPress.value(item)
                        }
                    }
                    val cardFocus = remember(item, requester, hero, index, cardKey) {
                        {
                            currentOnFocusedCard.value(cardKey, requester)
                            if (continueWatchingWalkedByFocus(index)) {
                                // The viewer's own place in the rail, not the
                                // landing's (which asks for index 0): from here
                                // on no load moves focus again.
                                viewerWalkedRail = true
                            }
                            currentOnSelectHero.value(hero, item)
                        }
                    }
                    // The cell's modifier is remembered for the same reason
                    // (perf spec 2026-11-22, item 4 remainder): a chain rebuilt
                    // on every pass is a changed parameter even with stable
                    // callbacks. This rail's chain carries no composable hero
                    // hook, so it can be remembered whole; the head-left hook
                    // reads its handler through rememberUpdatedState.
                    val currentOnHeadLeftPressed = rememberUpdatedState(onHeadLeftPressed)
                    val headLeftHook: ((FocusRequester) -> Unit)? =
                        if (onHeadLeftPressed == null) {
                            null
                        } else {
                            remember {
                                { focusRequester: FocusRequester ->
                                    currentOnHeadLeftPressed.value?.invoke(focusRequester)
                                }
                            }
                        }
                    val cardEntryMotion = kbAnimateItem()
                    val cardModifier = remember(index, requester, headLeftHook, cardEntryMotion) {
                        Modifier
                            // A card that leaves this rail (marked watched, or
                            // removed) fades where it was and the rest close the
                            // gap instead of the rail teleporting under the D-pad.
                            .then(cardEntryMotion)
                            // Left from the rail's first card is nowhere, not a
                            // step down to the Upcoming header below it (see
                            // [homeRailHeadLeftEdgeStop]).
                            .homeRailHeadLeftEdgeStop(
                                index == CONTINUE_WATCHING_HEAD_INDEX
                            )
                            // Left from the head card summons the top bar (see
                            // [homeRailHeadLeftTopBarHook]).
                            .homeRailHeadLeftTopBarHook(
                                isHeadCard = index == CONTINUE_WATCHING_HEAD_INDEX,
                                requester = requester,
                                openTopBar = headLeftHook
                            )
                            .then(
                                if (index == CONTINUE_WATCHING_HEAD_INDEX) {
                                    // Only the head is measured: it is the one the
                                    // landing promises is visible (see the verdict
                                    // above), and a write per card would be work
                                    // for nothing.
                                    Modifier.onGloballyPositioned { coordinates ->
                                        val bounds = coordinates.boundsInWindow()
                                        headCardBounds.record(
                                            topPx = bounds.top,
                                            bottomPx = bounds.bottom
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )
                    }
                    CompactUpNextCard(
                        item = item,
                        modifier = cardModifier,
                        onClick = cardClick,
                        // Remember this card's requester so dismissing the menu
                        // restores focus to the card that opened it.
                        onLongClick = cardLongClick,
                        // Where the viewer actually is: the bar's dismiss comes
                        // back HERE (see focusedCardRequester).
                        onFocus = cardFocus,
                        onUpPressed = onUpPressed,
                        focusRequester = requester,
                        badgeColor = when {
                            item.isSeriesFinale -> KBDanger
                            item.isSeasonFinale -> KBRust
                            else -> when (item.badge) {
                                UpNextBadge.CONTINUE_WATCHING -> KBAccent
                                UpNextBadge.NEXT_UP -> KBSteel
                                UpNextBadge.NEW_EPISODE -> KBSuccess
                                UpNextBadge.NEW_SEASON -> KBPlum
                            }
                        }
                    )
                }
            }
        }
    }
}

/**
 * The Upcoming Schedule rail, arranged the same way and for the same reason as
 * [BuiltinContinueWatchingRail]. A card here opens the title's details rather
 * than playing anything - an episode that has not aired has nothing to play.
 */
/**
 * B4: loading / failed / empty Upcoming states, distinguishable on TV.
 * The retry button is the only focusable node and never steals focus while
 * loading, so a D-pad traversal cannot land on a transparent placeholder.
 */
@Composable
private fun BuiltinUpcomingPlaceholder(
    status: UpcomingRailStatus,
    title: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .padding(start = TvSafeAreaHorizontal, end = TvSafeAreaHorizontal)
            .focusGroup()
    ) {
        Text(
            text = title.uppercase(),
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
            color = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        when (status) {
            UpcomingRailStatus.LOADING -> {
                Text(
                    text = stringResource(R.string.home_upcoming_loading),
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }
            UpcomingRailStatus.FAILED -> {
                Text(
                    text = stringResource(R.string.home_upcoming_failed),
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                KBButton(label = stringResource(R.string.action_try_again)) {
                    onRetry()
                }
            }
            UpcomingRailStatus.EMPTY -> {
                Text(
                    text = stringResource(R.string.home_upcoming_empty),
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }
            UpcomingRailStatus.READY, UpcomingRailStatus.IDLE -> Unit
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BuiltinUpcomingRail(
    episodes: List<UpcomingEpisode>,
    title: String,
    bringIntoViewSpec: BringIntoViewSpec,
    onTitleHeight: (Int) -> Unit,
    onOpenDetails: (UpNextItem) -> Unit,
    onSelectHero: (MetaPreview, UpNextItem) -> Unit,
    /**
     * The card D-pad focus has just landed on, with its key - the same contract
     * [BuiltinContinueWatchingRail] has, and for the same reason (see
     * [BuiltinContinueWatchingRail.onFocusedCard]).
     */
    onFocusedCard: (key: String, requester: FocusRequester) -> Unit,
    /**
     * Every card's own [FocusRequester] under the key its focus reports, filled
     * as the cards compose - see
     * [BuiltinContinueWatchingRail.cardFocusRequesters].
     */
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    /**
     * A long press on a card, with that card's own [FocusRequester]: Home
     * raises the same "Go to Details" + "Hide" menu every other poster card
     * offers, and the requester is what lets a dismiss hand focus back to the
     * card that opened it.
     */
    onLongPress: (UpcomingEpisode, FocusRequester) -> Unit,
    /**
     * Bumped by the screen when an action removed the card focus was on, so
     * this rail lands on its new head whether or not the viewer had walked it
     * by hand - the same landing [BuiltinContinueWatchingRail] makes.
     */
    landOnHeadSignal: Int = 0,
    /** Batch C5: after Hide, land on the successor row, not the rail head. */
    landOnSuccessorSignal: Int = 0,
    landOnSuccessorIndex: Int = 0,
    // Non-null only when this rail is the one Home draws first (see
    // [homeTopRailUpHook]).
    onUpPressed: ((FocusRequester) -> Unit)? = null,
    // The Left-from-the-head-card opener, which every rail gets (see
    // [homeRailHeadLeftTopBarHook]).
    onHeadLeftPressed: ((FocusRequester) -> Unit)? = null,
    /**
     * The header's press: open Library's Calendar pane (see [SectionTitle]).
     * Every show's whole year lives there; this rail is one episode per show.
     */
    onOpenCalendar: (() -> Unit)? = null
) {
    // Same landing machinery as BuiltinContinueWatchingRail, for the same
    // reason: a Hide on a card deletes the card (and can empty the whole row),
    // so the hand-back has to come from the rail's own new head rather than
    // from the deleted card's requester, which has nothing to attach to - the
    // head is named by its own card key (2026-12-06).
    val railState = rememberIdleLazyListState()
    var railHasFocus by remember { mutableStateOf(false) }
    var viewerWalkedRail by remember { mutableStateOf(false) }
    val headId = episodes.firstOrNull()?.id
    var answeredLandingSignal by remember { mutableStateOf(landOnHeadSignal) }
    val latestEpisodes = rememberUpdatedState(episodes)
    val latestSuccessorIndex = rememberUpdatedState(landOnSuccessorIndex)

    LaunchedEffect(landOnSuccessorSignal) {
        if (landOnSuccessorSignal == 0) return@LaunchedEffect
        var landed = false
        var attempts = 0
        while (!landed && attempts < CONTINUE_WATCHING_LANDING_ATTEMPTS) {
            awaitFrame()
            val list = latestEpisodes.value
            if (list.isEmpty()) return@LaunchedEffect
            val index = latestSuccessorIndex.value.coerceIn(0, list.lastIndex)
            val target = list[index]
            val key = UPCOMING_CARD_KEY_PREFIX + target.id
            val requester = cardFocusRequesters[key]
            if (requester != null) {
                // B4: a composed target tweens over 140 ms; one off-screen snaps.
                runCatching {
                    val composedOffset = railState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == index }
                        ?.offset
                    railState.landComposedRailTarget(
                        targetIndex = index,
                        landingDeltaPx = composedOffset?.let { -it.toFloat() } ?: 0f
                    )
                }
                awaitFrame()
                landed = runCatching { requester.requestFocus() }.getOrDefault(false)
            }
            attempts++
        }
    }

    LaunchedEffect(headId, railHasFocus, landOnHeadSignal) {
        if (headId == null) return@LaunchedEffect
        if (landOnHeadSignal != answeredLandingSignal) {
            answeredLandingSignal = landOnHeadSignal
            viewerWalkedRail = false
        } else if (!continueWatchingLandsOnHead(railHasFocus, viewerWalkedRail)) {
            return@LaunchedEffect
        }
        railState.scrollToItem(CONTINUE_WATCHING_HEAD_INDEX)
        // Verified, like the Continue Watching head above: one acceptance is
        // not a landing (see [FocusLandingVerdict]).
        var landed = false
        var attempts = 0
        val verdict = FocusLandingVerdict()
        val headCardKey = UPCOMING_CARD_KEY_PREFIX + headId
        while (!landed && attempts < CONTINUE_WATCHING_LANDING_ATTEMPTS) {
            awaitFrame()
            val headRequester = cardFocusRequesters[headCardKey]
            landed = headRequester != null && verdict.accepted(
                runCatching { headRequester.requestFocus() }.getOrDefault(false)
            )
            attempts++
        }
    }

    val headUpcoming = episodes.firstOrNull()
    val onHeaderFocused: (() -> Unit)? = headUpcoming?.let { head ->
        {
            val heroItem = UpNextItem(
                id = head.id,
                title = head.title,
                poster = head.poster,
                badge = UpNextBadge.NEXT_UP,
                backdrop = head.backdrop,
                parentId = head.parentId,
                parentType = head.parentType,
                airDateLabel = head.airDateLabel,
                airDateFull = head.airDateFull,
                airDateKind = head.airDateKind,
                airDateIso = head.airDateIso.takeIf { it.isNotBlank() },
                isWatched = head.isWatched,
                isPartiallyWatched = head.isPartiallyWatched,
                isFinale = head.isFinale,
                season = head.season,
                episode = head.episode,
                episodeTitle = head.episodeTitle
            )
            onSelectHero(
                MetaPreview(
                    id = head.parentId,
                    type = head.parentType,
                    name = head.title,
                    poster = head.poster,
                    background = head.backdrop
                ),
                heroItem
            )
        }
    }

    Column(
        modifier = Modifier
            .padding(
                start = TvSafeAreaHorizontal,
                top = 0.dp,
                bottom = 0.dp
            )
            // See keepComposedWhileFocused: the row has to outlive the column's
            // window while one of its cards holds a gliding focus.
            .then(Modifier.keepComposedWhileFocused())
    ) {
        SectionTitle(
            title,
            onHeight = onTitleHeight,
            onClick = onOpenCalendar ?: {},
            onFocused = onHeaderFocused
        )

        CompositionLocalProvider(
            LocalBringIntoViewSpec provides bringIntoViewSpec
        ) {
            LazyRow(
                state = railState,
                contentPadding = PaddingValues(
                    start = RailHorizontalStartPadding,
                    end = TvSafeAreaHorizontal,
                    top = 10.dp,
                    bottom = 12.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                // What the landing above is gated on: focus anywhere in this
                // row (see continueWatchingLandsOnHead).
                modifier = Modifier
                    .onFocusChanged {
                        railHasFocus = it.hasFocus
                    }
                    .focusGroup()
            ) {
                itemsIndexed(
                    items = episodes,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "upcoming" }
                ) { index, upcoming ->
                    val requester = remember { FocusRequester() }

                    // This card's key and its requester together, registered as
                    // the card composes (see
                    // [BuiltinContinueWatchingRail.cardFocusRequesters]).
                    val cardKey = UPCOMING_CARD_KEY_PREFIX + upcoming.id
                    DisposableEffect(requester, cardKey) {
                        cardFocusRequesters[cardKey] = requester
                        onDispose { cardFocusRequesters.remove(cardKey) }
                    }
                    val heroItem = UpNextItem(
                        id = upcoming.id,
                        title = upcoming.title,
                        poster = upcoming.poster,
                        badge = UpNextBadge.NEXT_UP,
                        backdrop = upcoming.backdrop,
                        parentId = upcoming.parentId,
                        parentType = upcoming.parentType,
                        // Hero renders "Airs <label>" + the calendar date.
                        airDateLabel = upcoming.airDateLabel,
                        airDateFull = upcoming.airDateFull,
                        airDateKind = upcoming.airDateKind,
                        airDateIso = upcoming.airDateIso.takeIf { it.isNotBlank() },
                        isWatched = upcoming.isWatched,
                        isPartiallyWatched = upcoming.isPartiallyWatched,
                        isFinale = upcoming.isFinale,
                        season = upcoming.season,
                        episode = upcoming.episode,
                        episodeTitle = upcoming.episodeTitle
                    )

                    // Stable per-card handlers (perf spec 2026-11-22, item 4
                    // remainder), the same shape the two rails above use:
                    // remembered per item, handlers read through
                    // rememberUpdatedState so a new closure from the caller
                    // never rebuilds the card.
                    val currentOnOpenDetails = rememberUpdatedState(onOpenDetails)
                    val currentOnLongPress = rememberUpdatedState(onLongPress)
                    val currentOnFocusedCard = rememberUpdatedState(onFocusedCard)
                    val currentOnSelectHero = rememberUpdatedState(onSelectHero)
                    val cardClick = remember(heroItem) { { currentOnOpenDetails.value(heroItem) } }
                    val cardLongClick = remember(upcoming, requester) {
                        { currentOnLongPress.value(upcoming, requester) }
                    }
                    val cardFocus = remember(cardKey, requester, heroItem, upcoming) {
                        {
                            // Where the viewer actually is (see
                            // focusedCardRequester).
                            currentOnFocusedCard.value(cardKey, requester)
                            currentOnSelectHero.value(
                                MetaPreview(
                                    id = upcoming.parentId,
                                    type = upcoming.parentType,
                                    name = upcoming.title,
                                    poster = upcoming.poster,
                                    background = upcoming.backdrop
                                ),
                                heroItem
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            // The schedule reorders as episodes air and as the
                            // watched flags land; a card that moves now takes
                            // its neighbours with it instead of the row
                            // jumping.
                            .then(kbAnimateItem())
                            .width(224.dp)
                            .height(146.dp + PosterFocusHeadroom)
                            .padding(end = HomeRailGap),
                        contentAlignment = Alignment.Center
                    ) {
                        UpcomingEpisodeCard(
                            upcoming = upcoming,
                            onClick = cardClick,
                            onLongClick = cardLongClick,
                            focusRequester = requester,
                            // The head card's left edge is the rail's edge (see
                            // [homeRailHeadLeftEdgeStop]). It is also the rail
                            // whose focusable header sits directly below the
                            // Continue Watching rail's first card, which is the
                            // reported Left->Down jump this closes.
                            isHeadCard = index == CONTINUE_WATCHING_HEAD_INDEX,
                            onUpPressed = onUpPressed,
                            onHeadLeftPressed = onHeadLeftPressed,
                            onFocus = cardFocus
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(
    text: String,
    onHeight: ((Int) -> Unit)? = null,
    /**
     * When set, the title is a control rather than a caption.
     *
     * Only the Upcoming rail passes it: that rail is one next episode per show,
     * while the whole year of every tracked show lives in Library's Calendar
     * pane, and the heading is where a viewer who wants more than the next card
     * would press. Every other rail's title stays a plain heading, so nothing
     * else on Home gains a focus stop.
     */
    onClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null
) {
    // Home's rail titles are the app's section heading (KBSectionHeader), not a
    // style of their own: they were the one place that drew titleMedium at 94%
    // white with its own padding, so a rail here and the same rail on Detail
    // named themselves differently. The measurement is Home's own need - the
    // band reserved under a focused rail for the NEXT rail's title is built
    // from the heading's real line box, so it stays right at any type scale
    // (see [RailLanding]) - and it wraps the whole thing, padding included.
    val measured = Modifier.then(
        if (onHeight == null) Modifier
        else Modifier.onSizeChanged { onHeight(it.height) }
    )

    if (onClick == null) {
        KBSectionHeader(
            title = text,
            modifier = measured
        )
    } else {
        // A Surface, not a hand-rolled clickable: it carries focus, activation
        // and the pressed state as one target, so a D-pad OK and a tap both
        // open the calendar and the title takes focus when the rail is walked
        // up to.
        //
        // EVERY state's colours are named. Only the resting pair used to be,
        // so the focused fill fell through to tv-material3's default - a
        // near-white wash under the same near-white heading, which read as an
        // unnamed control in the middle of the app's palette, and left the
        // word barely legible in it. Focus now raises the theme's own surface
        // and keeps the heading's own colour, exactly as the Library's filter
        // chips do; the border is the accent, so the heading still reads as
        // the one rail title in Home that is also a door.
        Surface(
            onClick = onClick,
            modifier = measured.then(
                if (onFocused == null) {
                    Modifier
                } else {
                    Modifier.onFocusChanged { if (it.isFocused) onFocused?.invoke() }
                }
            ),
            shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(
                shape = KBShapePill
            ),
            colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = KBTextHi,
                focusedContainerColor = KBSurfaceRaised,
                focusedContentColor = KBTextHi,
                pressedContainerColor = KBSurfaceRaised,
                pressedContentColor = KBTextHi
            ),
            border = androidx.tv.material3.ClickableSurfaceDefaults.border(
                border = androidx.tv.material3.Border(
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        Color.Transparent
                    ),
                    shape = KBShapePill
                ),
                focusedBorder = androidx.tv.material3.Border(
                    border = androidx.compose.foundation.BorderStroke(1.dp, KBAccent),
                    shape = KBShapePill
                )
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KBSectionHeader(
                    title = text
                )
                // The glyph is what makes the heading read as a door before it
                // is pressed: "Upcoming" alone is the rail's caption, and the
                // rail it titles is one next episode per show while the press
                // opens the whole year in Library. Accent-tinted like the
                // focus border, and INSIDE the Surface so the word and the
                // glyph stay one target - the D-pad still stops once here.
                // Null on every other rail: only a heading with a destination
                // earns a glyph.
                Icon(
                    imageVector = Icons.Filled.CalendarMonth,
                    // The word is on screen; the glyph says what pressing it
                    // gets you, which is the part the heading cannot.
                    contentDescription = stringResource(R.string.home_open_calendar),
                    tint = KBAccentText,
                    modifier = Modifier
                        // The heading's own bottom inset, so the glyph centers
                        // on the word instead of sitting 6dp above it.
                        .padding(bottom = 6.dp)
                        .size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactUpNextCard(
    item: UpNextItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit = {},
    // Non-null only for the card whose rail is the one Home draws first (see
    // [homeTopRailUpHook]).
    onUpPressed: ((FocusRequester) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    badgeColor: Color
) {
    val composedBefore = remember {
        java.util.concurrent.atomic.AtomicBoolean(false)
    }
    SideEffect {
        RecompositionTrace.noteItem(
            RecompositionTrace.SURFACE_CW,
            android.os.SystemClock.elapsedRealtime(),
            firstComposition = !composedBefore.getAndSet(true)
        )
    }
    var focused by remember {
        mutableStateOf(false)
    }

    // The rule lives in HomeUpNext.kt so a test can reach it; it refuses an
    // episode number the sources never named, which is what a card reading
    // "S02 · E00" over blank artwork was: a tracker's or an add-on's 0.
    val episodeLabel = upNextEpisodeLabel(
        item.season,
        item.episode
    )

    // The chip's text, from the ONE rule every surface uses (spec 2026-11-16):
    // the home-screen widget draws the same string for the same card.
    val displayBadge = upNextChipLabel(LocalContext.current, item)

    val progress = com.kennyb1201.kbstream.data.history.ProgressUnits
        .fractionValue(
            com.kennyb1201.kbstream.data.history.ProgressUnits.fractionOf(item.progressPercent)
        )

    // Resume cards keep their progress bar and time-left. The verdict is the ONE
    // rule every surface shares, the widget's rows included (spec 2026-11-16).
    val isResumeCard = upNextIsResumeCard(item)

    val timeLeft =
    if (isResumeCard) {
        formatTimeLeft(item.remainingMinutes)
    } else {
        null
    }
    // Unknown duration with a real position paints the position, no fake bar.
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

    // Spoiler-free, read once for the card: the same rule its title line uses
    // ([rememberHidesEpisodeTitle]). A card offering an episode the viewer has
    // not started must not show a frame FROM that episode either - the still was
    // the loudest thing on the tile, and the detail screen's episode list covers
    // the same frame. Covering it here means falling back to the show's own art
    // rather than a blur: a blur is a no-op below API 31, which is where these
    // boxes live (Fire OS 7), and the rail is a list of what to watch next, not
    // a browse surface that needs a "hidden" marker.
    val hidesEpisodeIdentity = rememberHidesEpisodeTitle(
        inProgress = item.badge == UpNextBadge.CONTINUE_WATCHING
    )
    // Batch E (fifth sweep): same remembered scrim brush as UpcomingEpisodeCard.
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
            title = item.showTitle ?: item.title,
            episodeLabel = if (hidesEpisodeIdentity) null else episodeLabel,
            episodeTitle = item.episodeTitle,
            positionLabel = unknownDurationPosition,
            timeLeftLabel = timeLeft,
            stateLabel = displayBadge,
            spoilerFree = hidesEpisodeIdentity
        ),
        semanticsActions = menuActions,
        // A continue-watching card is a SHOW (or a film): its parent is what
        // Detail opens. It NEVER expands (spec 2026-11-12, F1) - a resume card
        // is a progress row, not a catalog card, and its card here is exactly
        // what it always was apart from that.
        spotlightId = item.parentId ?: item.id,
        spotlightType = item.parentType ?: if (item.season != null) "series" else "movie",
        spotlightExpandable = false,
        isWatched = false,
        onClick = onClick,
        onLongClick = onLongClick,
        // The card's own overlay prints the title and the S/E line, so the
        // tile's art-less placeholder would be the same words twice.
        showFallbackText = false,
        // D6 named fixed: continue-watching/next-up episode cards keep their
        // fixed 224x146 progress overlay geometry, separate from poster cards.
        modifier = modifier
            .width(224.dp)
            .height(146.dp)
            .padding(end = HomeRailGap)
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .onFocusChanged {
                focused = it.isFocused

                if (it.isFocused) {
                    onFocus()
                }
            }
            .then(
                // D-pad Up on the card of the rail Home draws first opens the
                // top bar; every other card leaves the key to the focus system,
                // which moves focus to the rail above.
                if (focusRequester == null) {
                    Modifier
                } else {
                    Modifier.homeTopRailUpHook(focusRequester, onUpPressed)
                }
            )
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cardScrimBrush)
            )

            Text(
                text = displayBadge,
                color = KBTextHi,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(
                        color = badgeColor,
                        shape = KBShapeChip
                    )
                    .padding(
                        horizontal = 6.dp,
                        vertical = 3.dp
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .padding(
                        start = 10.dp,
                        end = 10.dp,
                        bottom = if (
                            isResumeCard &&
                            progress != null &&
                            progress > 0f
                        ) {
                            15.dp
                        } else {
                            9.dp
                        }
                    )
            ) {
                Text(
                    text = item.title,
                    color = KBTextHi,
                    // The on-card title slot (titleSmall), matching the
                    // Upcoming card above it and every other card title: this
                    // was the sibling that disagreed with its own rail.
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.kbFocusMarquee(focused, LocalMarqueeSettled.current)
                )

                episodeLabel?.let { label ->
                    Text(
                        text = label,
                        color = if (focused) {
                            KBTextHi
                        } else {
                            KBTextLo
                        },
                        style = com.kennyb1201.kbstream.ui.theme.KBType.cardMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                if (!hidesEpisodeIdentity) {
                    item.episodeTitle
                        ?.trim()
                        ?.takeIf {
                            it.isNotBlank()
                        }
                        ?.let { episodeTitle ->
                            Text(
                                text = episodeTitle,
                                color = if (focused) {
                                    KBTextHi
                                } else {
                                    KBTextLo
                                },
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
            // episode-left chip can never paint over the bottom title block
            // or its episode name, whatever the title length or digit count.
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
                            .background(
                                color = KBVoid.copy(alpha = 0.65f),
                                shape = KBShapeChip
                            )
                            .padding(
                                horizontal = 6.dp,
                                vertical = 3.dp
                            )
                    )
                }
                item.episodesRemaining
                    ?.takeIf { it > 0 }
                    ?.let { remaining ->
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
                                .background(
                                    color = KBVoid.copy(alpha = 0.65f),
                                    shape = KBShapeChip
                                )
                                .padding(
                                    horizontal = 6.dp,
                                    vertical = 3.dp
                                )
                        )
                    }
            }

            if (
                isResumeCard &&
                progress != null &&
                progress > 0f
            ) {
                // The shared bar: this one had its own track tone
                // (KBTextHi at 28%) and square ends where the detail screen's
                // was KBTextLo at 45% under a 2dp radius.
                KBProgressBar(
                    progress = progress,
                    modifier = Modifier.align(Alignment.BottomStart)
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onItemClick: (MetaPreview) -> Unit,
    /**
     * The billboard's Play press (spec 2026-11-17, F1).
     *
     * Same route as [onItemClick], plus the flag that makes Detail press its own
     * Play on arrival. It stays a separate callback so Details and every card
     * press keep opening the page without autoplaying.
     */
    onBillboardPlay: (MetaPreview) -> Unit = onItemClick,
    onOpenDetailTarget: (
        MetaPreview,
        StreamsTarget,
        String?
    ) -> Unit,
    onOpenStreams: (
        MetaPreview,
        StreamsTarget,
        String?
    ) -> Unit = { _, _, _ -> },
    onSearch: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    // The Upcoming rail's header: Library, on the Calendar pane. Separate from
    // [onOpenLibrary] because it also selects that pane and hands the pane the
    // D-pad (see [BuiltinUpcomingRail.onOpenCalendar]).
    //
    // Nullable so a host that cannot navigate leaves the heading a plain
    // caption instead of drawing a control that does nothing.
    onOpenCalendar: (() -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    onOpenKBFolder: (String) -> Unit = {},
    onOpenBrowseShortcut: (com.kennyb1201.kbstream.data.kb.BrowseHomeShortcut) -> Unit = {},
    onOpenCatalogGrid: (Rail) -> Unit = {},
    onOpenPinnedListGrid: (LibraryHomeRailUi) -> Unit = {},
    // Opens the home rail manager (the Add-ons screen's dialog). Home cannot
    // raise that dialog itself - it is wired to the Add-ons view model - so the
    // press navigates there with a one-shot request behind it.
    onManageRails: () -> Unit = {},
    viewModel: HomeViewModel =
        hiltViewModel()
) {
    // Walk diagnostics: this body's own executions, per metered gesture (see
    // ComposeChurn). Home recomposing is the thing every previous pass in this
    // file removed; the count is what proves it stayed away.
    ComposeChurn.note("home")
    // D3 (2026-12-18): construct the activity-scoped IPTV ViewModel on Home so
    // the cached playlist and guide snapshot/index warm before the viewer opens
    // the guide (playlistWait and warm=miss(none) are no longer reachable on a
    // normal entry). The Guide screen resolves the same activity-scoped store.
    hiltViewModel<IptvViewModel>()
    // Re-warm after a pressure event (dig four, 2026-11-16, §3f). Every warm in
    // the ViewModel is driven by a resolve, and a resolve by a focus change - so
    // a trim taken while Home was away left the hero and the tiles on disk until
    // the viewer moved. The epoch check makes this a no-op on an ordinary
    // resume; the ViewModel does the warming when it has moved.
    // B3: symmetric Home foreground callbacks for the kids watchdog; the
    // top-level wrapper covers TV and phone before the form-factor branch.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.onHomePaused() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onHomeForeground() }

    val homeLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(homeLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.reWarmIfCachesWereReleased()
            }
        }
        homeLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { homeLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Batch B3/B4: async CW management failures are painted once per notice
    // through the shared feedback host, on both form factors.
    val cwMenuFeedback = rememberKBFeedback()
    val cwNoticeResources = androidx.compose.ui.platform.LocalResources.current
    val cwManagementNotice by viewModel.cwManagementNotice.collectAsStateWithLifecycle()
    val historyParentPinRequest by viewModel.historyParentPinRequest.collectAsStateWithLifecycle()
    historyParentPinRequest?.let { request ->
        HistoryParentPinDialog(
            request = request,
            onDismiss = { viewModel.clearHistoryParentPinRequest() },
            onVerify = { pin -> viewModel.verifyHistoryParentPin(pin) }
        )
    }
    val cwNoticeText = cwManagementNotice?.let { notice ->
        when (notice.kind) {
            CwManagementNoticeKind.STATUS_CHANGE_FAILED ->
                cwNoticeResources.getString(
                    R.string.history_status_change_failed,
                    notice.title
                )
            CwManagementNoticeKind.UNDO_FAILED ->
                cwNoticeResources.getString(R.string.history_undo_failed)
            CwManagementNoticeKind.UNDO_TRACKER_FAILED ->
                cwNoticeResources.getString(
                    R.string.history_undo_tracker_failed,
                    notice.title
                )
        }
    }
    LaunchedEffect(cwManagementNotice?.id) {
        val notice = cwManagementNotice ?: return@LaunchedEffect
        cwMenuFeedback.show(text = cwNoticeText.orEmpty(), isError = true)
        viewModel.clearCwManagementNotice(notice.id)
    }

    // The phone entry: same callbacks, same ViewModel, a touch-first layout.
    // This is the one branch the port adds to this file - everything below is
    // the TV screen, unchanged (see HomeScreenMobile for what a finger gets).
    if (!FormFactor.isTv) {
        HomeScreenMobile(
            onItemClick = onItemClick,
            onBillboardPlay = onBillboardPlay,
            onOpenDetailTarget = onOpenDetailTarget,
            // The Continue Watching menu's "Play Manually" is the one phone
            // route that needs the shell's streams screen: the card's tap and
            // its other rows stay on the callbacks above.
            onOpenStreams = onOpenStreams,
            // Search / Live TV / Library / Settings are NOT handed to the
            // phone screen any more: they are the shell's bottom bar items, and
            // the shell calls the very same callbacks this screen holds. TV
            // still uses all four below, which is why they stay parameters.
            //
            // Profile switching left the phone screen too: its door is the
            // bottom bar's avatar now (hosted by the shell, so it also exists
            // on the four screens Home does not own). The TV header keeps the
            // chip this callback draws there.
            onOpenCatalogGrid = onOpenCatalogGrid,
            onOpenPinnedListGrid = onOpenPinnedListGrid,
            onOpenKBFolder = onOpenKBFolder,
            onOpenBrowseShortcut = onOpenBrowseShortcut,
            onManageRails = onManageRails,
            // The Upcoming header is the same door on both form factors: the
            // phone has no room for the TV's rail-a-year argument, but the
            // whole schedule still lives in Library's Calendar pane.
            onOpenCalendar = onOpenCalendar,
            viewModel = viewModel
        )
        return
    }

    val context = LocalContext.current

    // The artwork the viewer chose for the titles the rails show (see
    // ImageOverrides). Read once for the whole screen and handed to each card,
    // so a choice made on a title's Media row reaches its rail card without the
    // rail being rebuilt - and without a query per card.
    val overridePaths = rememberImageOverridePaths()

    // KB collections (imported from a profile URL) interleaved with the
    // addon rails below; arrangement (pin/reorder/hide) from the manager.
    val kbViewModel: com.kennyb1201.kbstream.ui.kb.KBHomeViewModel =
        hiltViewModel()

    // Keyed on the active profile: these are profile-scoped prefs and
    // remember{} would otherwise keep the previous profile's display
    // settings for the whole session after a switch.
    val activeProfileId = com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsStateWithLifecycle().value?.id
    // ...and on the sync revision too, because every one of these is a SYNCED
    // pref: a value that arrives from the account (a sibling TV changed the
    // rail labels or the landscape switch) has to re-read here instead of
    // waiting for the next entry into Home.
    val syncRevision by com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
        .revision.collectAsStateWithLifecycle()
    // F3.4 (spec 2026-12-17): TV Settings edits must apply on return without a
    // relaunch, even if this composition survived the settings round-trip.
    var homeResumeRevision by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        homeResumeRevision += 1
    }
    val showRailType by remember(activeProfileId, syncRevision) {
        mutableStateOf(AppPreferences.getHomeRailShowCatalogType(context))
    }
    val showRailAddon by remember(activeProfileId, syncRevision) {
        mutableStateOf(AppPreferences.getHomeRailShowAddonName(context))
    }
    val landscapeCards by remember(activeProfileId, syncRevision) {
        mutableStateOf(AppPreferences.homeLandscapeActive(context))
    }
    // Hold to glide (Settings > Home Rails, default ON): a HELD direction glides
    // the list instead of walking focus card by card. Read on the profile like
    // the other Home display switches; only Settings changes it, so it cannot
    // flip under a scroll.
    val holdToGlide by remember(activeProfileId) {
        mutableStateOf(AppPreferences.getHoldToGlide(context))
    }
    // True only while a list is gliding: the cards drop the focus chrome for a
    // focus that is not on them (see LocalGlideActive). One flag for the screen,
    // because only one list can be gliding at a time.
    val glideActive = remember { mutableStateOf(false) }
    // The TV Home's layout (spec: Home second layout - Spotlight). PER-PROFILE
    // since spec 2026-11-15, and read on the profile only: it IS a synced pref,
    // but TV to TV and never a live one - a synced value lands on the next Home
    // entry (as the billboard hero's own reads do), so the layout never re-flows
    // under a viewer mid-scroll. A profile switch re-reads it because the key is
    // the profile, and the whole screen is rebuilt by then anyway.
    val homeLayout by remember(activeProfileId) {
        mutableStateOf(HomeLayout.fromStored(AppPreferences.getHomeLayout(context)))
    }
    // The layout is a presentation switch: the rails, their order, pins and
    // hidden rows below are untouched by it, and switching back to Modern
    // restores the focus-following hero exactly as it was.
    val spotlightActive = homeLayout == HomeLayout.SPOTLIGHT
    // The RENDER GATE's inputs, in the paste (spec 2026-11-12, F2).
    //
    // A settled pool and no hero is either this layout gate or the hero
    // section's own billboardEnabled, and neither was visible in COPY
    // DIAGNOSTICS: the field paste showed `pages dealt=20 settled=20` beside a
    // Home with no billboard and could not say which input was false.
    // Reported from HERE rather than from the hero, because the hero is exactly
    // what is missing when the layout is what went wrong.
    val billboardEnabledForDiag by remember(activeProfileId, syncRevision, homeResumeRevision) {
        mutableStateOf(AppPreferences.getHomeBillboardEnabled(context))
    }
    LaunchedEffect(spotlightActive, homeLayout, billboardEnabledForDiag) {
        SpotlightDiagTrace.billboardGate(
            enabled = billboardEnabledForDiag,
            layout = homeLayout.stored,
            spotlightActive = spotlightActive
        )
    }
    // Read once per Home composition, and re-read after Settings by
    // construction (F6c trace): this app switches screens in a `when (screen)`
    // (MainActivity), not a nav host that keeps the previous destination
    // composed - leaving Home for Settings/Detail disposes this composition, so
    // the remember below re-runs on the way back and the new delay applies. The
    // field report's "none expand at 2s" was the dwell restarting on bounds
    // changes (see SpotlightCardFocus.focusToken), not a stale read.
    val spotlightExpandMs by remember(activeProfileId) {
        mutableLongStateOf(HomeExpandDelay.normalize(AppPreferences.getHomeCardExpandMs(context)))
    }
    // The hero is the rails list's FIRST ITEM in Spotlight (F1), so the 52% cap
    // is now the ITEM's height: resolved once, and handed to the billboard and to
    // the placeholder that holds its space before the first page settles (F3).
    val spotlightHeroItemHeight =
        spotlightHeroHeight(LocalConfiguration.current.screenHeightDp)
    // F2's latch: the Play pill takes focus on the FIRST entry only. The hero
    // leaves composition as it scrolls away, and asking for the pill again on the
    // way back would steal focus from the card the viewer is on - so the request
    // is a one-shot for the life of this composition, and it stands down once the
    // viewer presses anything themselves.
    var spotlightEntryFocusClaimed by remember { mutableStateOf(false) }
    // 2026-12-25: a TV billboard turn reports its in-flight state so the CW head
    // landing never treats an involuntary relocation as a rail entry.
    var spotlightBillboardTurnActive by remember { mutableStateOf(false) }
    // Whether the hero's pill group holds focus right now (F4/F5), reported by
    // the billboard. The claim's success is this observed state - not the
    // boolean a focus request returns - and the billboard's own hold pauses on
    // it, so both read the same fact.
    var spotlightHeroPillFocused by remember { mutableStateOf(false) }
    // The rail card the UP carve-out was pressed on (F6). The bar is two stops
    // further on, but its dismiss has to land where the chain STARTED - the card
    // the viewer pressed UP on - not on the pill the middle stop used. Null
    // until a rail press has run, so the first entry into the bar from a pill
    // still has something sensible to return to.
    var spotlightHeroReturnRequester by remember {
        mutableStateOf<FocusRequester?>(null)
    }
    // F4's return path: UP from the first rail is the hero's own press. The hero
    // is a list item, so while it is off screen it is not composed and a plain
    // focus search finds nothing above the rail - the list has to bring the item
    // back first. One requester for the Play pill, shared with the first-entry
    // ask, and the scope the scroll runs in.
    val spotlightHeroPillRequester = remember { FocusRequester() }
    val spotlightHeroScope = rememberCoroutineScope()
    // The focused card's report, and whether its preview is up. Both are
    // Spotlight-only; Modern pays nothing (the tracker is never provided).
    val spotlightTracker = remember { SpotlightCardFocus() }
    var spotlightCardExpanded by remember { mutableStateOf(false) }
    // The billboard's mode is part of the per-profile bundle (spec 2026-11-15),
    // so it is read on the profile only even though it does sync: a value from
    // the other TV lands on the next Home entry, never under a viewer's hands
    // (and the other TV's answer is for ITS profile-1, not this box's).
    val spotlightTrailerPrefMode =
        remember(activeProfileId, syncRevision, homeResumeRevision) {
            AppPreferences.getHomeBillboardTrailerMode(context)
        }
    // The Spotlight billboard's own delay and mute (spec 2026-12-17): synced
    // TV to TV, so they follow the account's revision.
    val spotlightBillboardTrailerMuted =
        remember(activeProfileId, syncRevision, homeResumeRevision) {
            AppPreferences.getHomeBillboardTrailerMuted(context)
        }
    val spotlightBillboardTrailerDelayMs =
        remember(activeProfileId, syncRevision, homeResumeRevision) {
            AppPreferences.getHomeBillboardTrailerDelayMs(context)
        }
    // The expanded-card preview is a hero surface, not the billboard page: it
    // keeps the hero delay, mute and autoplay.
    val spotlightTrailerMuted = remember(activeProfileId, syncRevision) {
        AppPreferences.getHeroTrailerMuted(context)
    }
    val spotlightTrailerAutoplay = remember(activeProfileId, syncRevision) {
        AppPreferences.getHeroTrailerAutoplay(context)
    }
    val spotlightTrailerDelayMs = remember(activeProfileId, syncRevision) {
        AppPreferences.getHeroTrailerDelayMs(context)
    }
    // Settings' "hide finished titles on Home rails". Read with the same two
    // keys as its neighbours: it is profile-scoped and synced, so a value
    // arriving from the account has to repaint Home rather than wait for the
    // next entry.
    val hideWatchedOnRails by remember(activeProfileId, syncRevision) {
        mutableStateOf(AppPreferences.getHomeRailHideWatched(context))
    }
    // Profile-gated: rows render only while they belong to the ACTIVE
    // profile. The ViewModel clears them on a switch, but that clear is
    // dispatched, so without this gate the profile the user just left could
    // paint for a frame before the empty list landed.
    val railsBuiltForProfile by viewModel.railsProfileId.collectAsStateWithLifecycle()
    val railsRaw by viewModel.rails.collectAsStateWithLifecycle()
    // The rails' landscape artwork is filed BESIDE the list (perf spec 2026-11-22,
    // item 3b), so a rail's art landing no longer replaces the rail list and
    // re-runs the hidden-titles and hide-watched passes below. The STATE object
    // is handed down unread: reading it here would make every art publish
    // recompose this whole screen.
    val railArtState = viewModel.railArt.collectAsStateWithLifecycle()
    // The rails the loader actually produced for THIS profile, before any
    // viewer filtering. Kept apart from [rails] because "no catalogs" and
    // "every title on the catalogs is hidden" are different states with
    // different recoveries (see the empty branch of the rail column).
    val railsRawForProfile = remember(railsRaw, railsBuiltForProfile, activeProfileId) {
        if (railsBuiltForProfile == activeProfileId) railsRaw else emptyList()
    }
    // Hidden titles are dropped as Home reads its own data, so a long-press
    // Hide on a rail takes the title off the whole screen at once - the
    // rails, Continue Watching, Up Next and the hero - and a rail the user
    // emptied out is dropped with it instead of leaving a gap. The key set
    // re-reads whenever the store changes (see rememberHiddenTitleKeys).
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    // Collected BEFORE the rails are filtered, because the hide-watched switch
    // below is an input to the rail list itself: a finished title has to leave
    // the rail, not be painted and then dropped.
    // Round 2 C3: root scope holds only the State objects; the reads happen
    // inside the cards/hero that paint the badge, so watched publishes no
    // longer re-execute Home's root (25 flows used to).
    val watchedKeysState = viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeysState = viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val watchedKeyOf: (MetaPreview) -> String = remember(viewModel) {
        { meta -> viewModel.watchedKey(meta.id, meta.type) }
    }
    val isWatched: (MetaPreview) -> Boolean =
        remember(watchedKeyOf, watchedKeysState) {
            { meta -> watchedKeyOf(meta) in watchedKeysState.value }
        }
    val isPartiallyWatched: (MetaPreview) -> Boolean =
        remember(watchedKeyOf, partialWatchedKeysState) {
            { meta -> watchedKeyOf(meta) in partialWatchedKeysState.value }
        }
    val onWatched: (MetaPreview) -> Unit = remember(isWatched, viewModel) {
        { meta ->
            if (isWatched(meta)) {
                viewModel.markUnwatched(meta)
            } else {
                viewModel.markAsWatched(meta)
            }
        }
    }
    val railPageTails by viewModel.railPageTails.collectAsStateWithLifecycle()
    // The add-ons whose catalogs did not answer in the last build (see the
    // notice above the rails).
    val failedAddons by viewModel.failedAddons.collectAsStateWithLifecycle()
    // A pinned BingeCat rail that cannot load because the session needs a
    // reconnect: the rail is kept (pins are stored by list identity) but it
    // draws nothing, so this LINE says why and where the fix is.
    val bingecatNeedsReconnect = rememberBingeCatReconnectNotice()
    val bingecatRingLocked = rememberBingeCatRingLocked()
    val traktReconnectNotice = rememberTraktReconnectNotice()
    val railsAfterHiddenTitles = remember(railsRawForProfile, hiddenTitleKeys) {
        // Nothing hidden is the common case, so do not walk every rail just to
        // prove it: HiddenTitles.hides early-outs per item, but the pass still
        // allocates a filter result for every rail on every republish. When
        // something IS hidden, [withoutItems] keeps the rail's identity unless
        // that rail actually lost an item - a new Rail per untouched rail is
        // what made a 60-90 republish cold load repaint every visible row.
        if (hiddenTitleKeys.isEmpty()) {
            railsRawForProfile
        } else {
            railsRawForProfile.mapRailsPreservingIdentity { rail ->
                rail.withoutItems { meta ->
                    HiddenTitles.hides(
                        hiddenTitleKeys,
                        meta.type,
                        meta.name,
                        meta.yearOrNull,
                        meta.id
                    )
                }
            }
        }
    }
    // ...and, when the viewer asked for it, finished titles come off the rails
    // entirely. Applied HERE rather than in the build because "watched" is only
    // known once the marker refresh lands, and because the same keys drive the
    // badges: a title hidden by this switch is exactly one that would have worn
    // a checkmark. Continue Watching, Up Next and Upcoming are deliberately
    // untouched - those rows exist to offer the NEXT thing, and a finished
    // title's next episode is the whole reason the viewer is on Home.
    // Round 2 C3: derived over the unread State object. With the switch off
    // the value is the SAME list, so a watched publish does not invalidate Home.
    val rails by remember(railsAfterHiddenTitles, hideWatchedOnRails, watchedKeysState) {
        derivedStateOf {
            if (!hideWatchedOnRails) {
                railsAfterHiddenTitles
            } else {
                val watched = watchedKeysState.value
                railsAfterHiddenTitles.mapRailsPreservingIdentity { rail ->
                    rail.withoutItems { meta ->
                        viewModel.watchedKey(meta.id, meta.type) in watched
                    }
                }
            }
        }
    }
    val upNextRaw by viewModel.upNext.collectAsStateWithLifecycle()
    // The show name of every Continue Watching parent this profile's history
    // holds, for a card that arrived without one (see upNextHiddenIdentity).
    val cwShowNames by
        viewModel.continueWatchingShowNames.collectAsStateWithLifecycle()
    // A hidden show's Continue Watching / Up Next cards come from history and
    // from Simkl rather than from the rails above, so they are filtered here
    // too. (The Upcoming rail's schedule is a separate flow and is filtered at
    // its own read below.)
    //
    // The identity is the CARD's, widened (see upNextHiddenIdentity): the rails
    // twenty lines up dropped the hidden title from the same key set while this
    // filter kept its CW card, because a card names its show with
    // (parentType, show title, ids) chosen for the rail, and those three can
    // each miss where the rail meta's own (type, name, year, id) hit.
    //
    // The same pass also withholds a TRACKER card whose own episode has not
    // aired yet (spec 2026-11-13): a show whose next episode airs today belongs
    // in Upcoming only. That is a rule about this LIST, not about the card - the
    // same card is leg (a) of Upcoming's schedule, so filtering at the publish
    // would take the show off both rails (see upNextUnairedForCW).
    //
    // TODAY is part of the pass's identity: the verdict is a fact about the
    // current date, so the morning after an episode airs the same card comes
    // back here on its own - no publish, no dismiss to clear.
    // One date per Home composition, not one per recomposition: the filter
    // below is remembered on it, and a fresh LocalDate each pass would miss the
    // cache on every frame (perf audit, home #10). The ticker moves it at the
    // viewer's midnight, so a Home left open overnight still re-evaluates
    // without waiting for a recomposition to happen to cross the day.
    var cwFilterDate by remember {
        mutableStateOf(LocalDate.now(ZoneId.systemDefault()))
    }
    // The per-card decision cache and the version of its three inputs (spec
    // 2026-12-11, F2). Content-based, so a same-size set of different keys is a
    // new version and the cache clears.
    val cwFilterMemo = remember { CwFilterMemo() }
    val cwFilterVersion =
        "${hiddenTitleKeys.hashCode()}|${cwShowNames.hashCode()}|$cwFilterDate"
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
        // Spec 2026-12-11, F2: the decision is remembered PER CARD, so a publish
        // that adds twenty cards decides twenty, not all 134 on the frame the
        // rail was waiting for. Any change of the three inputs clears the cache,
        // so a verdict is never served for inputs it was not made under.
        cwFilterMemo.pass(
            cards = upNextRaw,
            version = cwFilterVersion
        ) { item ->
            upNextContinueWatchingDecision(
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
    // What the filter decided, for COPY DIAGNOSTICS - after composition, so a
    // capture can say which identity each card was matched by. Kept for the
    // cards it KEPT too: a kept card whose name matches a hidden entry is the
    // next investigation's starting point (spec F2, see CwFilterTrace).
    val cwFilterLines = remember(cwFilterPass) {
        cwFilterPass.map { (_, decision) -> decision.line }
    }
    LaunchedEffect(cwFilterLines) { CwFilterTrace.recordAll(cwFilterLines) }
    val upcomingScheduleRaw by
        viewModel.upcomingSchedule.collectAsStateWithLifecycle()
    val upcomingStatus by viewModel.upcomingStatus.collectAsStateWithLifecycle()
    // ...and the Upcoming rail's own schedule is filtered here too. It is a
    // separate flow from [upNext], so the filter on that list does not reach
    // it: Hide removed a show from the catalog rails and Continue Watching
    // while its next episode still surfaced here, and focusing that card put
    // the hidden show in the hero. The id spellings it carries are the show's
    // and the episode's, the same pair the upNext filter passes.
    val upcomingSchedule = remember(upcomingScheduleRaw, hiddenTitleKeys) {
        upcomingScheduleRaw.filterNot { episode ->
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
    // The personalized row's own picks (see HomeViewModel's Top Picks build).
    // Not filtered by the hidden-titles pass above on purpose: a hidden title
    // is already dropped where the row is built (the blend's `dropHidden`),
    // and filtering a second time here would only re-derive the same answer.
    val topPicks by viewModel.topPicks.collectAsStateWithLifecycle()
    // The row's own landscape artwork (backdrop + clearlogo): the picks are not
    // a Rail, so nothing else resolves their art (see
    // [HomeViewModel.topPicksArt]).
    val topPicksArt by viewModel.topPicksArt.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    // Whether the CW rail is still publishing/decoding (spec 2026-11-30): the
    // marquee gate Home provides to every card inside the rails list below.
    val marqueeSettled by viewModel.cwSettled.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    // Held as State objects rather than values: HomeHeroHost below performs the
    // reads, so a hero art/trailer update recomposes the hero instead of this
    // whole screen (rails LazyColumn and overlays included).
    val heroMetaState = viewModel.heroMeta.collectAsStateWithLifecycle()
    // The settled title's BACKDROP-ONLY picture (F1, 2026-11-13): the expanded
    // panel's picture, where `heroMeta.background` used to stand in. It is null
    // when the title has no backdrop, and the panel then draws its text tile
    // instead of blowing a poster or a rail still up to panel size.
    val heroBackdropPictureState = viewModel.heroBackdropPicture.collectAsStateWithLifecycle()
    // The panel's loading / failure line (audit A4): "not landed yet" and
    // "resolve failed" are different states now, and the second one is what puts
    // the RETRY pill up.
    val heroMetaFailedState = viewModel.heroMetaFailed.collectAsStateWithLifecycle()
    val heroTmdbDetailState = viewModel.heroTmdbDetail.collectAsStateWithLifecycle()
    val heroBackdropUrlState = viewModel.heroBackdropUrl.collectAsStateWithLifecycle()
    val heroLogoUrlState = viewModel.heroLogoUrl.collectAsStateWithLifecycle()
    val heroTrailerKeyState = viewModel.heroTrailerKey.collectAsStateWithLifecycle()
    // Which hero's art AND words are on screen together (see
    // HomeViewModel.heroSettledKey). The copy transition waits for it, so a
    // switch is one settled change rather than words-now-art-later.
    val heroSettledKeyState = viewModel.heroSettledKey.collectAsStateWithLifecycle()

    // KB collections interleaved with addon rails (merged order from the
    // Collections manager: pin / reorder / hide). Computed in composable
    // context — the LazyColumn builder lambda below is LazyListScope, not
    // composable, so it must receive only finished values.
    val kbState by kbViewModel.state.collectAsStateWithLifecycle()
    // Which built-in rails have something to show right now. A built-in entry
    // carries no content of its own - the composables below render it - so the
    // merge is told, exactly as the inline version tested `upNext.isNotEmpty()`
    // and `upcomingSchedule.isNotEmpty()` before drawing each one.
    val builtinWithContent = remember(upNext, upcomingSchedule, upcomingStatus, topPicks) {
        buildSet {
            if (upNext.isNotEmpty()) {
                add(
                    com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                        .BUILTIN_CONTINUE_WATCHING
                )
            }
            if (upcomingSchedule.isNotEmpty() || upcomingStatus != UpcomingRailStatus.IDLE) {
                add(
                    com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                        .BUILTIN_UPCOMING_SCHEDULE
                )
            }
            // The personalized row is drawn only while it has picks: an empty
            // list means no header and no rail (never a bare heading), which is
            // also what a slow or failed build leaves behind.
            if (topPicks.isNotEmpty()) {
                add(
                    com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                        .BUILTIN_TOP_PICKS_FOR_YOU
                )
            }
        }
    }
    // Library lists the viewer put on Home (see LibraryHomeRails). The rows are
    // fetched HERE rather than in the ViewModel: the pins are a prefs row, not
    // part of the catalog build, and a list that cannot be fetched (a service
    // that is down, a list deleted on the other device) simply does not draw -
    // it must never turn Home into an error screen for a rail the viewer added.
    //
    // Read BEFORE the merge because the pins are rails of the merged column now:
    // the merge needs their keys to place them, and the drawing needs their rows.
    // The state, not only the rails: a pinned list that could not be READ draws
    // nothing, and used to do it silently (spec audit 2026-11-18, Library L1).
    // The pins are kept either way, so the line names the list and the rail comes
    // back on its own once the read answers.
    // The arrangement decides hidden and placed (spec 2026-12-10, F4): a
    // hidden pin is not loaded at all, and a pin the viewer placed keeps its
    // slot while it loads or draws held rows.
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

    // ...and the marker pass has to see those rows too. The rails live outside
    // the ViewModel's own rails (the loader above is the screens'), so a title
    // that exists only on a pinned list was never preloaded and its cards wore
    // no eye or checkmark. Reported here, once per loaded set: the ViewModel
    // keeps them for later refreshes (the periodic tick, a profile switch) and
    // ignores a re-delivery of the same rows.
    LaunchedEffect(pinnedLibraryRails) {
        viewModel.setLibraryRailItems(
            pinnedLibraryRails.flatMap { rail -> rail.items }
        )
    }

    val mergedEntries =
        remember(rails, kbState, builtinWithContent, pinnedLibraryRails, pinnedLibraryPins) {
        com.kennyb1201.kbstream.ui.kb.KBHomeSlots
            .buildMergedEntries(
                context,
                rails,
                kbState,
                builtinWithContent,
                // The pinned Library lists are rails OF the column now: the
                // merge places them by the one Home order, and the column
                // below draws whichever entry the order produced. EVERY pin is
                // passed, not only the loaded rails - the merge decides
                // placement and hide, so a pin that is still loading keeps its
                // slot instead of disappearing from the order.
                libraryPins = pinnedLibraryPins
            )
    }

    // A rail's section title honors a rename from the home manager; an
    // unrenamed rail keeps the title it has always drawn.
    val homeRailRenames = kbState.arrangement.renames
    fun builtinRailTitle(key: String, default: String): String =
        homeRailRenames[key]?.takeIf { it.isNotBlank() } ?: default

    // The rail drawn FIRST on Home owns the D-pad Up -> top bar hook: the hero
    // spacer above the rails is inert, so that one hook is the only way the top
    // bar can be reached - and it has to be exactly one rail, or Up from a rail
    // with another rail above it jumps over that rail instead of moving focus to
    // it (see [homeTopRailUpHook]).
    //
    // Ownership follows the MERGED ORDER below, not rail identity. It used to
    // follow identity - Continue Watching took the hook whenever it had cards,
    // and the first catalog rail took it only when Continue Watching was empty -
    // which meant the same thing as "the topmost rail" only while CW was
    // hardcoded above the catalogs. The home manager can now hide it, move it,
    // or put the Upcoming rail or a browse row first, so the rail that draws
    // first is the rail that owns the hook, whatever kind it is.

    var showTopBar by remember {
        mutableStateOf(false)
    }

    // Bumped by EVERY summon of the top bar - a short-press Up on the top rail
    // ([openTopBar]) or a Left on any rail's head card, which re-arms a bar that
    // is already up.
    //
    // The hand-off effect below keys on this as well as on [showTopBar], so an
    // Up press while the bar is already showing but did not take focus re-drives
    // the hand-off. Keyed on the Boolean alone, that press set it to the value
    // it already had, the effect never re-ran, and there was no path from the
    // remote into the bar for the rest of that showing.
    var topBarSummons by remember {
        mutableStateOf(0)
    }

    // True while D-pad focus actually rests inside the top bar, reported by the
    // bar itself (see `onBarFocusChanged` on [TopActionBar]). This - not
    // requestFocus()'s return value - is what the hand-off treats as success: a
    // request can answer true for a node that is attached and still lose focus a
    // frame later to the rail that asked for it, which is how the bar ended up
    // shown and unfocused.
    //
    // Written from the bar's focus callback and read inside the hand-off
    // coroutine, never in composition, so a D-pad step inside the bar does not
    // recompose this screen. Cleared when the bar is dismissed (in the hand-off
    // effect's `!showTopBar` branch, because a disposed focus node does not have
    // to report its own exit).
    var topBarHasFocus by remember {
        mutableStateOf(false)
    }

    val topBarFocusRequester = remember {
        FocusRequester()
    }

    var lastPosterFocusRequester by remember {
        mutableStateOf<FocusRequester?>(null)
    }

    // One FocusRequester per mirrored browse chip, keyed by the chip's own
    // identity. Owned HERE rather than made inside the browse rail, because the
    // "Remove from Home" landing has to name a chip the menu is not pointing at
    // - the successor that takes the removed chip's place - and the rail's own
    // requester is not visible from this scope (see browseChipSuccessor).
    val browseChipFocusRequesters = remember {
        mutableMapOf<String, FocusRequester>()
    }

    // The card D-pad focus is ON, kept current by every rail's own focus
    // callback. Its own var, and deliberately not [lastPosterFocusRequester]:
    //
    // That one is written only where a target is CAPTURED - a long press, or a
    // short-press Up on the top rail - so plain traversal left it naming
    // whatever card was last long-pressed, possibly a rail away. Holding Up
    // from a poster five rows down and dismissing the bar therefore put focus
    // back on that older card; and on a session that had not long-pressed
    // anything yet the var was still null, so the dismiss was a silent no-op
    // while the bar's own chip was disposed by AnimatedVisibility - focus fell
    // to nothing and the D-pad was dead until something else grabbed it.
    //
    // [lastPosterFocusRequester] keeps the menu restores it was written for;
    // [dismissTopBar] reads THIS, and falls back to it.
    var focusedCardRequester by remember {
        mutableStateOf<FocusRequester?>(null)
    }

    // The card key currently focused on Home's rails. A behind-row language or
    // availability verdict can remove the focused card after paint; the effect
    // below lands on its nearest surviving neighbour instead of letting focus
    // fall to Continue Watching (2026-12-25, Batch B).
    var focusedRailCardKey by remember {
        mutableStateOf<String?>(null)
    }

    // Bumped when a Continue Watching action removed the card the viewer was
    // on. The rail's own landing effect watches it and puts focus on the row's
    // NEW head, with a verified request - the deleted card's requester has
    // nothing to attach to, so asking it (which is all this used to do) was
    // guaranteed to fail and left the D-pad stranded (see
    // BuiltinContinueWatchingRail).
    var continueWatchingLandOnHeadSignal by remember {
        mutableStateOf(0)
    }

    // "Open Continue Watching" (Google Assistant app action / launcher
    // shortcut, spec 2026-11-13, F1 and F3): land the rail on its head through
    // the same signal the card menus raise, so the request gets the verified
    // landing (column scroll + a focus ask that is checked) instead of a scroll
    // this screen invented. Read as state, so the warm case - the app already on
    // Home when the request arrives - recomposes and lands too, which a one-shot
    // flag checked once would have dropped.
    //
    // Keyed on whether the rail has cards as well: a request that arrives with
    // the cold launch, before history has loaded, is not spent on an empty row -
    // the effect re-runs when the cards appear and lands then. A viewer with
    // nothing in progress has no rail to land on, so there is nothing to do
    // (and the next Home that has cards lands on its head, which is where a
    // fresh entry goes anyway).
    val cwRequestSignal = HomeContinueWatchingRequest.signal
    LaunchedEffect(cwRequestSignal, upNext.isNotEmpty()) {
        if (cwRequestSignal == 0 || !upNext.isNotEmpty()) return@LaunchedEffect
        if (HomeContinueWatchingRequest.consume()) continueWatchingLandOnHeadSignal++
    }

    // Seed hero = first focusable card: the first Continue Watching item
    // when that rail exists, else the first catalog poster. Keeps the hero
    // in sync with where D-pad focus lands on entry (the topmost card);
    // previously this only looked at catalog rails, so returning home with
    // focus restored onto Continue Watching showed the first rail's poster
    // in the hero instead.
    val firstHomeItem = remember(upNext, rails) {
        upNext.firstOrNull()?.let { cw ->
            MetaPreview(
                id = cw.parentId ?: cw.id,
                type = cw.parentType ?: "movie",
                name = cw.title,
                poster = cw.poster
            )
        } ?: rails.asSequence()
            .flatMap {
                it.items.asSequence()
            }
            .firstOrNull()
    }

    // False until the user moves focus themselves; gates the auto-seed
    // effect below so it stops overriding the hero after first interaction.
    var userAdjustedFocus by remember {
        mutableStateOf(false)
    }

    // The state object is kept alongside the delegate so HomeHeroHost can read
    // focus directly: the read is then charged to the hero's recompose scope
    // rather than this function's, so a D-pad step no longer recomposes the
    // whole screen (rails LazyColumn included).
    val focusedItemState = remember {
        mutableStateOf<MetaPreview?>(firstHomeItem)
    }
    var focusedItem by focusedItemState

    // KB folder tile currently under focus (null = a normal catalog item
    // owns the hero). The manifest supplies the folder's heroBackdropUrl /
    // titleLogoUrl directly, so the hero swaps to the collection's own
    // artwork without probing addons — no meta/trailer resolution happens
    // for folders.
    val focusedFolderState = remember {
        mutableStateOf<KBFolder?>(null)
    }
    var focusedFolder by focusedFolderState

    val focusedContinueWatchingItemState = remember {
        mutableStateOf<UpNextItem?>(null)
    }
    var focusedContinueWatchingItem by focusedContinueWatchingItemState

    // The Continue Watching card the hero is lit for, kept LIVE against the
    // rail's own list (2026-12-06).
    //
    // [focusedContinueWatchingItem] is a snapshot of the card as it was when
    // focus landed. A next-up rebuild republishes that same show with freshly
    // enriched metadata - the episode's rating, its title and still, the
    // progress figure - and the hero used to keep the older snapshot, so the
    // rebuild's answers were on the card and not under the highlight until the
    // viewer moved and came back. Reading the show's current card here keeps the
    // two in step without touching what focus is on.
    //
    // The held card is also the FALLBACK: a publish that arrives without this
    // show for a pass (a tracker leg answering first, a dismissal-filter trip)
    // must not blank the hero's episode block under the viewer. The card stays
    // until the rail stops naming it at all *and* focus has moved, which is
    // exactly the old snapshot's behaviour.
    //
    // A derived state, not a plain value: HomeHeroHost reads it in its own
    // scope, so this is where a rebuild's metadata lands rather than the whole
    // screen recomposing on the hero's account (the same split the other hero
    // States use).
    val upNextCards = rememberUpdatedState(upNext)
    val continueWatchingHeroItemState = remember {
        derivedStateOf {
            focusedContinueWatchingItemState.value?.let { held ->
                val key = upNextRailKey(held)
                upNextCards.value.firstOrNull { upNextRailKey(it) == key } ?: held
            }
        }
    }

    // Browse tile currently under focus (null = the hero belongs to a catalog
    // item, a KB folder or Continue Watching). Its resolved artwork drives the
    // hero, so a Browse row gets the same "focus swaps the hero" treatment the
    // collection folders do.
    val focusedBrowseShortcutState = remember {
        mutableStateOf<BrowseHomeShortcut?>(null)
    }
    var focusedBrowseShortcut by focusedBrowseShortcutState

    // Scroll position of the rails LazyColumn; read/written by selectHero so
    // the Continue Watching row can be cleared out of the viewport on rail
    // focus (see below).
    //
    // Seeded from where the viewer left Home (see [HomeViewModel.railScrollIndex]):
    // this composable is disposed when Detail opens - it is a route in the same
    // activity - so a plain rememberLazyListState came back at the top of the
    // rails on every return, on the most common loop in the app.
    // Spec 2026-12-11, F2: the rails column's own window is bigger than the
    // per-rail rows' one, so the rails a viewer reaches with one step from the
    // hero are composed while the device is idle - Continue Watching included
    // when the arrangement puts it there. See [rememberHomeRailsListState].
    val railListState = rememberHomeRailsListState(
        initialFirstVisibleItemIndex = viewModel.railScrollIndex,
        initialFirstVisibleItemScrollOffset = viewModel.railScrollOffset
    )
    // What this screen's frames actually cost, per gesture, in COPY DIAGNOSTICS
    // (see UiFrameTrace). The phone's Home has written this line since scrolling
    // dig five; the TV's never did, so the surface that scrolls farthest - a long
    // walk plus a fling, with the rails' own decodes on top - was the one surface
    // a paste could not measure (2026-11-17). Same "home" label as the phone, so a
    // paste from either reads the same.
    TrackScrollFrames(label = "home", state = railListState)
    // The CW rail's own position, for the load trace (spec 2026-12-11, F1): its
    // index in the merged order, the column's length, and whether the viewer is
    // looking at Home. Read from the list state at the EVENT, never collected in
    // composition - a scroll must not recompose the rail to report a number.
    var homeForeground by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { homeForeground = true }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { homeForeground = false }
    val homeEntryAtMs = remember { android.os.SystemClock.elapsedRealtime() }
    val cwEntryIndex = remember(mergedEntries) {
        mergedEntries.indexOfFirst { entry ->
            entry is com.kennyb1201.kbstream.ui.kb.HomeEntry.BuiltinRail &&
                entry.key == com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .BUILTIN_CONTINUE_WATCHING
        }
    }
    val cwComposeFacts: () -> CwComposeFacts = {
        CwComposeFacts(
            entry = cwEntryIndex,
            total = mergedEntries.size,
            firstVisible = railListState.firstVisibleItemIndex,
            firstVisibleOffset = railListState.firstVisibleItemScrollOffset,
            visible = railListState.layoutInfo.visibleItemsInfo
                .any { info -> info.index == cwEntryIndex },
            foreground = homeForeground,
            sinceHomeEntryMs =
                android.os.SystemClock.elapsedRealtime() - homeEntryAtMs
        )
    }
    // The publish line needs the rail's position too, and a publish can land
    // while the rail is still off-screen: report the facts whenever the merge or
    // the position changes, and the ViewModel keeps the newest for its lines.
    LaunchedEffect(cwEntryIndex, mergedEntries.size) {
        viewModel.noteCwComposeFacts(cwComposeFacts())
    }
    // ...and the walk (spec 2026-11-18, F1). A D-pad left/right step inside a
    // rail scrolls THAT rail's own LazyRow, so `railListState` above - the
    // vertical column - never flips and the meter above never opened a session.
    // The step is the trigger instead: every card that takes focus publishes its
    // requester here (see the rails' onFocusedCard), so a walk is one session
    // held open across its steps. Same label and same line shape as the column's
    // scroll, which is what makes the two numbers comparable.
    TrackFocusSteps(label = "home", step = { focusedCardRequester })

    // ...and the position is put back into the ViewModel as the viewer scrolls,
    // so the seed above is current. A snapshot flow rather than a state read in
    // the body: reading `firstVisibleItemIndex` during composition would charge
    // every scroll tick to this whole function's scope.
    LaunchedEffect(railListState) {
        snapshotFlow {
            railListState.firstVisibleItemIndex to railListState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            viewModel.railScrollIndex = index
            viewModel.railScrollOffset = offset
        }
    }

    // Where the rails column sits in the window, recorded from the column's own
    // layout. The Continue Watching landing's verdict reads it to tell a card
    // that is on screen from one that is merely focused (see
    // [landingCardOnScreen]): the field case was a head card focused below the
    // fold, and nothing in the app could name that difference before.
    //
    // A plain holder, not state: the column's bounds do not change while its
    // contents scroll, and the only reader is the landing coroutine.
    val railsViewportBounds = remember { LandingBounds() }

    // Every rail card's requester, keyed the same way the remembered card is
    // (see HomeViewModel.lastFocusedRailItemKey), so the card the viewer left
    // Home on can be asked for focus when they come back.
    // Registered by the cards themselves (they own their requesters).
    val railFocusRequesters = remember {
        mutableMapOf<String, FocusRequester>()
    }

    // Whether this composition of Home is a fresh ENTRY rather than a return to
    // it - the screen's own return signal, asked of the ViewModel (see
    // [HomeViewModel.recordHomeEntry]).
    //
    // It is NOT "no card remembered". Those were the same thing while only the
    // catalog rails reported a key, and the two readings diverge exactly where
    // it matters: a viewer coming back from a Detail the Continue Watching, the
    // Upcoming or the Browse cards opened has a place to return to and a
    // remembered key, and a viewer whose remembered place is gone has neither.
    // Read from a null key, a return could look like an arrival and move focus
    // off the place the viewer came back to; read the other way round, a fresh
    // entry could be dragged to a card left over from an earlier visit. Each
    // side of the screen owns one case: a return is the restore below, a fresh
    // entry is the Continue Watching landing (see
    // [continueWatchingLandsOnFreshEntry]).
    //
    // Held for the life of the composition, so a recomposition cannot change
    // the answer mid-visit.
    val isFreshEntry = remember { viewModel.recordHomeEntry() }

    // ── Whether this entry has a CARD to come back to (spec 2026-11-13, F1) ──
    //
    // The hero claim and the scroll-to-top restore were gated on [isFreshEntry],
    // which is true once per ViewModel lifetime - and Home is a route, so every
    // later arrival is a "return" as far as it is concerned. Field 0.9.267: the
    // paste read `list=hero-not-visible first=#2+151px` on a fresh entry, because
    // the list was never put back and the hero never reclaimed focus again.
    //
    // The question those two actually need answered is not "has Home ever been
    // entered" but "is there a card this entry has to restore" - and that is
    // exactly what [com.kennyb1201.kbstream.ui.home.HomeViewModel.lastFocusedRailItemKey]
    // records. A return from a Detail, Search or Settings has one, and the
    // restore owns the landing (unchanged: focus must not be yanked off the card
    // the viewer left on). A true fresh entry has none, and the hero owns it.
    //
    // Read once, at composition: a card taking focus later in this visit sets the
    // key, and that must not turn this entry into a return half-way through it.
    // [isFreshEntry] is deliberately untouched - the Continue Watching head
    // landing is its own gate and its one-shot behavior is correct there.
    val entryHasRestoreTarget = remember { !viewModel.lastFocusedRailItemKey.isNullOrBlank() }

    // Whether the viewer has taken focus into their own hands since this entry,
    // set by the first deliberate D-pad press. This - not where focus happens to
    // rest - is what the Continue Watching landing is gated on (see
    // [continueWatchingLandsOnFreshEntry]).
    //
    // The distinction is the whole fix. Entry is a race between Continue
    // Watching's data and the framework's default focus placement; when the rail
    // composes empty (cold caches, a profile switch, a slow merge) that default
    // lands on the Upcoming rail's head or a catalog poster, and reading the
    // location as "the viewer chose this" made the landing decline itself for
    // the rest of the session, silently (field, 2026-10-22).
    //
    // A new composition is a new entry - Home is a route, so leaving it disposes
    // this - which is the reset the latch needs. Written from the root preview
    // handler below and read inside the rail's landing coroutine, never composed
    // on, so a D-pad step does not recompose the screen.
    var viewerMovedFocusSinceEntry by remember {
        mutableStateOf(false)
    }

    // The restore window: 20 frames at the shared hand-back cadence, the same
    // ~1s the rails get to compose the card the viewer left Home on.
    val HOME_RETURN_FOCUS_STEPS = 20

    // ── A Spotlight entry starts AT the hero (spec 2026-11-12, F5) ────────
    //
    // The render line caught the last build with the hero emitted, composed and
    // holding art - and the list resting at `first=#1+4px`, the 52% hero scrolled
    // off the top on entry, deterministically. The Continue Watching landing is
    // one way in and now declines when a hero is above the rails (see
    // [continueWatchingLandsOnFreshEntry]'s heroPresent); this is the guarantee
    // behind it, because whatever else asks the column to scroll (a focus
    // bring-into-view, a rail's own anchor) must not be able to put the entry
    // there. Until the viewer presses anything, a list that is not at the hero is
    // put back.
    //
    // Bounded to the entry window and dead the moment they take the D-pad, so it
    // never fights a scroll the viewer is making.
    //
    // Gated on "no card to restore" rather than on the one-shot fresh entry
    // (spec 2026-11-13, F1): a return with a card to come back to keeps its own
    // landing, and every entry without one starts at the hero - not just the
    // first entry of the process.
    //
    // GATED ON DATA, NOT ON FRAMES (spec 2026-11-13, F1). The frame count was the
    // bug: 90 frames is ~1.5 s, while a cold start's first page settles on data
    // time (the field paste: `home.railsReady = 8641ms`). The hold expired, focus
    // fell to a rail card, the framework scrolled the hero item off the top,
    // LazyColumn disposed it - and the claim effect inside it could never run.
    // So the list is held at item 0 until the billboard has an answer
    // ([HomeViewModel.billboardReady]: a dealt pool - it draws its posters until
    // the art lands - or a deal that came up empty), the viewer takes the D-pad,
    // the billboard is off, or the cap is reached.
    // The cap's clock is the ENTRY's, not the effect's: `mergedEntries` is a key
    // (the hold restarts as rails arrive), and restarting a per-effect clock
    // would let a slow rail build extend the cap indefinitely - an unbounded hold
    // in all but name.
    val spotlightHoldStartedAtMs = remember(spotlightActive, entryHasRestoreTarget) {
        SystemClock.uptimeMillis()
    }
    LaunchedEffect(spotlightActive, entryHasRestoreTarget, mergedEntries, billboardEnabledForDiag) {
        if (!spotlightActive || entryHasRestoreTarget) return@LaunchedEffect
        // A fresh entry re-arms the hero's one-shot claim, so the billboard can
        // take focus on each such entry rather than only the first.
        spotlightEntryFocusClaimed = false
        while (true) {
            if (viewerMovedFocusSinceEntry) return@LaunchedEffect
            if (railListState.firstVisibleItemIndex != 0) {
                runCatching { railListState.scrollToItem(0) }
            }
            val released = !billboardEnabledForDiag ||
                viewModel.billboardReady.value ||
                SystemClock.uptimeMillis() - spotlightHoldStartedAtMs >=
                SPOTLIGHT_ENTRY_HOLD_CAP_MS
            if (released) return@LaunchedEffect
            awaitFrame()
        }
    }

    // The other half of the restore: the scroll seed above puts the remembered
    // rail back in the viewport, and this asks that card for focus. The rails
    // compose lazily, so the target may not exist for a frame or two after the
    // restored scroll lands - hence the bounded retry. Giving up quietly is
    // correct: the rails are back where they were, which is already the
    // difference the viewer notices, and a longer wait would fight whatever
    // they do next.
    //
    // Two things the first version of this loop got wrong, and both made the
    // restore a no-op rather than a best effort.
    //
    // The LOOKUP is retried with the request. Cards are registered when they
    // COMPOSE (see the card's own [DisposableEffect]), the rails build lazily,
    // so on a return this map is filled a frame or more AFTER this effect runs -
    // reading it once and giving up looked up nothing at all.
    //
    // And the request's own ANSWER is read: requestFocus() returns FALSE for a
    // node that is not attached yet rather than throwing, so
    // `runCatching { requestFocus() }` reported success for a landing that never
    // happened and returned on the first frame. The app's one rule for a
    // hand-back reads the boolean (see
    // [com.kennyb1201.kbstream.ui.browse.landFocusOn]); a false here means "not
    // composed yet", which is a retry, not a landing.
    //
    // Ended for good once it lands, so a later rebuild of the rows cannot drag
    // the viewer back to a card they have already left.
    var homeReturnLanded by remember {
        mutableStateOf(false)
    }

    // Keyed on the ROWS, not on Unit. A return from Detail rebuilds them (the
    // rails reload, Top Picks republishes), and the remembered card was often
    // composed after the first window had given up - focus then fell to the
    // framework's default placement, the head of the first rail (field
    // 2026-11-05: "I opened a Top Picks title, backed out, and I was on
    // Continue Watching"). Each rebuild re-arms the bounded wait; the viewer's
    // own first press ends it (viewerMovedFocusSinceEntry), and a landing ends
    // it for good.
    LaunchedEffect(mergedEntries) {
        // A fresh entry has nothing to come back to: whatever key an earlier
        // visit left in the ViewModel is not a place this viewer was, and the
        // Continue Watching landing owns focus on an arrival.
        if (isFreshEntry || homeReturnLanded) return@LaunchedEffect
        val wanted = viewModel.lastFocusedRailItemKey ?: return@LaunchedEffect
        // A card that was never composed cannot be asked for focus. The seeded
        // scroll puts the remembered ROW back, but the seed is an index into a
        // list whose contents arrive late - so when the card is not registered
        // (its row is not on screen), bring its row into view here. The index is
        // converted from the entry list into the COLUMN's own numbering, which
        // this effect must not guess at (see [homeColumnIndexForEntry]); skipped
        // once the card is composed, so a landing never jumps the column.
        if (railFocusRequesters[wanted] == null) {
            homeEntryIndexForCardKey(mergedEntries, wanted)?.let { entryIndex ->
                val visible = railListState.layoutInfo.visibleItemsInfo
                    .map { item -> item.index to item.key }
                val columnIndex = homeColumnIndexForEntry(
                    visibleItems = visible,
                    mergedEntries = mergedEntries,
                    entryIndex = entryIndex
                )
                runCatching { railListState.scrollToItem(columnIndex) }
            }
        }
        repeat(HOME_RETURN_FOCUS_STEPS) {
            if (viewerMovedFocusSinceEntry) return@LaunchedEffect
            val requester = railFocusRequesters[wanted]
            if (requester != null) {
                val landed = runCatching { requester.requestFocus() }
                    .getOrDefault(false)
                if (landed) {
                    homeReturnLanded = true
                    return@LaunchedEffect
                }
            }
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
        }
    }

    // ── The fresh-entry landing (spec 2026-12-08) ─────────────────────────
    //
    // Field report: "on first start the focus isnt starting on cw or too rail
    // its starting like 5 rails down". The Continue Watching landing below is a
    // gated steal that knows only about its own row; a fresh entry with no
    // history, or one whose default placement won the race, had no rule at all.
    // This is that rule, for the head of the list: the first Continue Watching
    // card when the row has cards, else the first card of the topmost rail
    // (never a chip). [entryLandingPlan] holds the decision and its KDoc holds
    // the cases; what is here is only the asking.
    //
    // One landing per entry - and re-run while the viewer has pressed nothing,
    // so a row arriving above the target re-asks instead of leaving focus on a
    // row that has moved down the screen. The top-rail fallback stays open for
    // the same reason: Continue Watching (and the other built-in or pinned
    // rows) can arrive after the first catalog rails, and a late CW row must
    // still become the entry target.
    var entryLandingDone by remember { mutableStateOf(false) }
    val entryLandingRows = remember(mergedEntries) {
        mergedEntries.map { entry -> homeEntryItemKey(entry) }
    }
    LaunchedEffect(entryLandingRows, viewerMovedFocusSinceEntry) {
        // Continue Watching's row, when this Home draws it at all: the merged
        // entries carry a builtin only when it has content.
        val cwEntry = mergedEntries.firstOrNull { entry ->
            entry is com.kennyb1201.kbstream.ui.kb.HomeEntry.BuiltinRail &&
                entry.key ==
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING
        }
        // The topmost RAIL whose head card can be named. A chip row is skipped
        // (a genre chip is a menu, not a resting place), and so is a row with
        // no nameable head: a pinned Library list's cards carry the pin, not
        // the loaded items (see [glideLandingCardKey]).
        val topEntry = mergedEntries.firstOrNull { entry ->
            entry !is com.kennyb1201.kbstream.ui.kb.HomeEntry.BrowseRail &&
                glideLandingCardKey(entry) { prefix ->
                    railFocusRequesters.keys.firstOrNull { it.startsWith(prefix) }
                } != null
        }
        val plan = entryLandingPlan(
            freshEntry = isFreshEntry,
            alreadyLanded = entryLandingDone,
            viewerInput = viewerMovedFocusSinceEntry,
            heroPresent = spotlightActive,
            restoreTarget = entryHasRestoreTarget,
            continueWatchingKey = cwEntry?.let { entry -> homeEntryItemKey(entry) },
            topRailKey = topEntry?.let { entry -> homeEntryItemKey(entry) }
        )
        when (plan.stop) {
            EntryLandingStop.CANCELLED -> {
                entryLandingDone = true
                Log.i(
                    "HOME_FOCUS",
                    entryLandingLine(plan, null, landed = false, cancelled = true)
                )
                return@LaunchedEffect
            }
            EntryLandingStop.HERO -> {
                // The hero is the list's own first item and owns the entry.
                entryLandingDone = true
                return@LaunchedEffect
            }
            EntryLandingStop.NONE -> return@LaunchedEffect
            EntryLandingStop.CONTINUE_WATCHING, EntryLandingStop.TOP_RAIL -> Unit
        }
        val entry = mergedEntries.firstOrNull { row ->
            homeEntryItemKey(row) == plan.railKey
        } ?: return@LaunchedEffect
        val entryIndex = mergedEntries.indexOf(entry)
        // The row to the top of the column first: this is the scroll the
        // viewer's first press used to make, and it is what keeps a late row
        // above the target from leaving the screen half-walked.
        runCatching {
            railListState.scrollToItem(
                homeColumnIndexForEntry(
                    visibleItems = railListState.layoutInfo.visibleItemsInfo
                        .map { item -> item.index to item.key },
                    mergedEntries = mergedEntries,
                    entryIndex = entryIndex
                )
            )
        }
        var landed = false
        var attempts = 0
        while (!landed && attempts < HOME_RETURN_FOCUS_STEPS) {
            if (viewerMovedFocusSinceEntry) {
                entryLandingDone = true
                Log.i(
                    "HOME_FOCUS",
                    entryLandingLine(plan, entryIndex, landed = false, cancelled = true)
                )
                return@LaunchedEffect
            }
            awaitFrame()
            // Re-read the key each frame: the head card may compose after the
            // landing starts, and a reorder gives it a new one.
            val cardKey = glideLandingCardKey(entry) { prefix ->
                railFocusRequesters.keys.firstOrNull { it.startsWith(prefix) }
            }
            val requester = cardKey?.let { railFocusRequesters[it] }
            landed = requester != null &&
                runCatching { requester.requestFocus() }.getOrDefault(false)
            attempts++
        }
        // Only a landed CW head (and the hero/cancel branches above) closes
        // the landing. A top-rail fallback that landed before CW arrived must
        // stay re-armable, or the late CW row inserts above it while focus
        // stays on the catalog rail now several rows down.
        if (landed && plan.stop == EntryLandingStop.CONTINUE_WATCHING) {
            entryLandingDone = true
        }
        Log.i(
            "HOME_FOCUS",
            entryLandingLine(plan, entryIndex, landed, cancelled = false)
        )
    }

    // Height of a section title, in pixels, reported by the rails themselves.
    // The band left below a focused rail is built from this rather than from a
    // number guessed at the default type scale — see [RailLanding].
    var railTitleHeightPx by remember { mutableStateOf(0f) }

    // The top bar's own motion length: the shell's transition, or a hard cut
    // for a viewer who asked the platform to stop animating.
    val topBarMotionMs = rememberMotionMs(KB_SCREEN_TRANSITION_MS)

    fun openTopBar(
        requester: FocusRequester
    ) {
        // A4: a poster menu is modal; nothing behind its scrim may summon the
        // top bar over it.
        if (PosterMenuModal.isOpen) return
        lastPosterFocusRequester = requester
        showTopBar = true
        // Re-arm the hand-off even when the bar is already up (see
        // [topBarSummons]): this is the press that recovers a stranded bar
        // without Back.
        topBarSummons++
    }

    /**
     * Hands focus back to [requester] and makes sure it really landed.
     *
     * The shared menu hand-back, not a loop of Home's own: its FIRST ask is made
     * synchronously, inside the callback that raised it, while the menu is still
     * composed and can hand the focus over. Home used to start every hand-back on
     * the composition scope with an `awaitFrame` in front of it, which put a
     * frame with NO focused node between the menu's dismissal and the card's
     * re-focus; the framework fills that gap with the page's own default target,
     * and arriving there scrolls the rails column to it (bringIntoView). The
     * verified retry then landed on the card a frame later but could not undo the
     * scroll - the reported "I marked a movie as watched on Home and it lost
     * focus of the card and the screen scrolled up". Asking first closes the gap,
     * so the page never moves; the retries still cover a card that is not
     * attached yet (see [rememberFocusHandBack], which documents the same trap
     * for the browse pages' menus).
     */
    val handFocusBack = rememberFocusHandBack()

    fun restoreFocus(requester: FocusRequester?) = handFocusBack(requester)

    fun dismissTopBar() {
        showTopBar = false
        // Where focus IS, not where the last long press happened to leave the
        // stored target (see [focusedCardRequester]). The stored target is the
        // fallback for a rail kind that reports no focused card at all.
        restoreFocus(focusedCardRequester ?: lastPosterFocusRequester)
    }

    // Long-press menu on Continue Watching cards.
    var continueWatchingMenu by remember {
        mutableStateOf<UpNextItem?>(null)
    }

    fun dismissContinueWatchingMenu() {
        continueWatchingMenu = null
        restoreFocus(lastPosterFocusRequester)
    }

    fun openContinueWatchingMenu(item: UpNextItem) {
        continueWatchingMenu = item
    }

    // Long-press menu on Upcoming Schedule cards (Go to Details + Hide).
    var upcomingMenu by remember {
        mutableStateOf<UpcomingEpisode?>(null)
    }

    // Bumped when an Upcoming Hide removed the card the viewer was on; the rail
    // lands on its new head (see BuiltinUpcomingRail), the same signal class the
    // Continue Watching rail uses for its own deletes.
    var upcomingLandOnHeadSignal by remember {
        mutableStateOf(0)
    }
    var upcomingLandOnSuccessorSignal by remember {
        mutableStateOf(0)
    }
    var upcomingLandOnSuccessorIndex by remember {
        mutableStateOf(0)
    }

    fun dismissUpcomingMenu() {
        upcomingMenu = null
        restoreFocus(lastPosterFocusRequester)
    }

    // Long-press menu on regular poster rails (movies/series catalogs).
    var posterMenu by remember {
        mutableStateOf<PosterMenuTarget?>(null)
    }

    fun dismissPosterMenu() {
        posterMenu = null
        restoreFocus(lastPosterFocusRequester)
    }

    // Long-press menu on a tile of a Browse rail - a chip mirrored to Home
    // from the search browser's Browse strip.
    var browseShortcutMenu by remember {
        mutableStateOf<BrowseHomeShortcut?>(null)
    }

    fun dismissBrowseShortcutMenu() {
        browseShortcutMenu = null
        restoreFocus(lastPosterFocusRequester)
    }

    fun removeShortcutFromHome(shortcut: BrowseHomeShortcut) {
        val successor = browseChipSuccessor(shortcut, kbState.browseShortcuts)
        browseShortcutMenu = null
        kbViewModel.removeBrowseShortcut(shortcut)
        restoreFocus(
            successor
                ?.let { browseChipFocusRequesters[it.chipKey()] }
                ?: lastPosterFocusRequester
        )
    }

    // 2026-12-25, Batch B: a behind-row verdict (digital, kids or the new
    // language filter) can remove the focused catalog card after paint. Land on
    // the nearest surviving neighbour in painted order instead of letting focus
    // fall out of the rail to Continue Watching.
    var previousRailsForFocus by remember {
        mutableStateOf(rails)
    }
    LaunchedEffect(rails) {
        val oldRails = previousRailsForFocus
        previousRailsForFocus = rails
        val focusedKey = focusedRailCardKey ?: return@LaunchedEffect
        if (!focusedKey.startsWith(CATALOG_CARD_KEY_PREFIX)) return@LaunchedEffect
        if (showTopBar || topBarHasFocus || continueWatchingMenu != null ||
            upcomingMenu != null || posterMenu != null || browseShortcutMenu != null
        ) {
            return@LaunchedEffect
        }
        val prefix = focusedKey.substringBeforeLast('|') + "|"
        val oldRail = oldRails.firstOrNull { railCardKeyPrefix(it) == prefix }
            ?: return@LaunchedEffect
        val newRail = rails.firstOrNull { railCardKeyPrefix(it) == prefix }
            ?: return@LaunchedEffect
        val oldKeys = oldRail.items.map { meta ->
            railCardKeyPrefix(oldRail) + "${meta.type}:${meta.id}"
        }
        val newKeys = newRail.items.map { meta ->
            railCardKeyPrefix(newRail) + "${meta.type}:${meta.id}"
        }
        if (focusedKey in newKeys) return@LaunchedEffect
        val target = nearestSurvivingCardKey(oldKeys, newKeys, focusedKey)
            ?: return@LaunchedEffect
        repeat(6) {
            val requester = railFocusRequesters[target]
            if (requester != null) {
                val landed = runCatching { requester.requestFocus() }.getOrDefault(false)
                if (landed) {
                    focusedRailCardKey = target
                    viewModel.lastFocusedRailItemKey = target
                    focusedCardRequester = requester
                    Log.i(
                        "HOME_FOCUS",
                        "verdict removed focused card; landed neighbour key=" + target
                    )
                    return@LaunchedEffect
                }
            }
            awaitFrame()
        }
    }

    // Batch C3: a synced dismissal landing mid-session rebuilds Continue
    // Watching without a press. When it removes the focused card, land on the
    // nearest surviving neighbour in painted order instead of losing focus.
    var cwFocusHeadSignalSeen by remember {
        mutableStateOf(continueWatchingLandOnHeadSignal)
    }
    var cwSkipNeighborAfterAction by remember { mutableStateOf(false) }
    var previousCwFocusKeys by remember {
        mutableStateOf(
            upNext.map { item -> CONTINUE_WATCHING_CARD_KEY_PREFIX + upNextRailKey(item) }
        )
    }
    LaunchedEffect(upNext, continueWatchingLandOnHeadSignal) {
        val oldKeys = previousCwFocusKeys
        val newKeys = upNext.map { item -> CONTINUE_WATCHING_CARD_KEY_PREFIX + upNextRailKey(item) }
        previousCwFocusKeys = newKeys
        if (continueWatchingLandOnHeadSignal != cwFocusHeadSignalSeen) {
            cwFocusHeadSignalSeen = continueWatchingLandOnHeadSignal
            cwSkipNeighborAfterAction = true
        }
        // An action press lands on the head (its own signal); the card's later
        // removal from the rail must not pull focus to a neighbour instead.
        if (cwSkipNeighborAfterAction) {
            if (oldKeys != newKeys) cwSkipNeighborAfterAction = false
            return@LaunchedEffect
        }
        val focusedKey = focusedRailCardKey ?: return@LaunchedEffect
        if (!focusedKey.startsWith(CONTINUE_WATCHING_CARD_KEY_PREFIX)) return@LaunchedEffect
        if (focusedKey in newKeys) return@LaunchedEffect
        if (showTopBar || topBarHasFocus || continueWatchingMenu != null) {
            return@LaunchedEffect
        }
        val target = nearestSurvivingCardKey(oldKeys, newKeys, focusedKey)
            ?: return@LaunchedEffect
        repeat(6) {
            val requester = railFocusRequesters[target]
            if (requester != null) {
                val landed = runCatching { requester.requestFocus() }.getOrDefault(false)
                if (landed) {
                    focusedRailCardKey = target
                    viewModel.lastFocusedRailItemKey = target
                    focusedCardRequester = requester
                    Log.i(
                        "HOME_FOCUS",
                        "CW card removed without action; landed neighbour key=$target"
                    )
                    return@LaunchedEffect
                }
            }
            awaitFrame()
        }
    }

    // ── The TV screensaver ────────────────────────────────────────────
    //
    // Home's own idle overlay (see HomeScreensaver), not a platform Daydream:
    // it is a composable here, so the back stack, the rail focus chains and
    // every callback above stay exactly as they are. The wait, the gates and
    // the dismiss hand-back live in ONE shared host (see rememberScreensaver),
    // so the TV Detail page runs the same rules rather than a second copy.

    // Whether the hero is PLAYING a trailer right now, reported by the hero
    // itself (see its onTrailerPlayingChange). Two jobs, and they are the two
    // halves of the reported bug: it holds the arm gate while a trailer is on
    // screen (F1), and its falling edge restarts the idle wait, because the last
    // key press is stale by the time a long trailer ends (F2).
    var heroTrailerPlaying by remember {
        mutableStateOf(false)
    }
    // Spotlight's two surfaces report separately (the billboard's trailer and the
    // expanded card's), and the gate below is the OR: ONE holding is enough. The
    // billboard's flag is the pool's own playing state and falls on dispose; the
    // card's falls when its player goes, ends or is cut.
    var spotlightBillboardTrailerPlaying by remember {
        mutableStateOf(false)
    }
    var spotlightPanelTrailerPlaying by remember {
        mutableStateOf(false)
    }
    val anyTrailerPlaying =
        heroTrailerPlaying || spotlightBillboardTrailerPlaying || spotlightPanelTrailerPlaying

    // What Home could show right now, for the arm decision and for the idle
    // wait's resolve pass. CANDIDATES, not slides: each one still needs the
    // clean (textless-ranked) backdrop the pass resolves, because a rail item's
    // own `background` is the catalog's single default image - the distributor's
    // promo art on the built-in Top 10 rails, which is exactly what the overlay
    // must never draw.
    val screensaverPool = remember(rails) {
        screensaverSlides(rails.flatMap { rail -> rail.items })
    }

    // The shared host owns the wait, the gates, the resolve pass and the
    // dismiss hand-back (see rememberScreensaver); Home only says what it could
    // show and what counts as being in the viewer's way.
    //
    // An open menu or top bar means they are mid-task, not idle. A pool with no
    // backdrop+clearlogo title (all of them, on an add-on that ships neither)
    // is the same answer as switched off - Home simply stays Home, with no
    // empty state to explain. And not while the hero is PLAYING a trailer:
    // watching one is the opposite of idle, and it produces no key presses to
    // push the deadline out, so the overlay used to arm over it and then stop it
    // (field, TV, 2026-11-05).
    //
    // The hand-back is Home's own: the card focus was on, then the remembered
    // rail key (a rail can have reloaded and taken that card with it), then the
    // generic last-focused one - and the shared hand-back is what retries a card
    // that has not composed yet (see rememberFocusHandBack).
    val screensaver = rememberScreensaver(
        pool = screensaverPool,
        surface = "home",
        blocked = showTopBar ||
            continueWatchingMenu != null ||
            upcomingMenu != null ||
            posterMenu != null ||
            browseShortcutMenu != null,
        trailerPlaying = anyTrailerPlaying,
        warmPool = { items -> viewModel.warmScreensaverPool(items) },
        resolveSlides = { items ->
            screensaverCleanSlides(items) { meta ->
                viewModel.screensaverCleanBackdrop(meta.id, meta.type)
            }
        },
        captureFocus = { focusedCardRequester ?: lastPosterFocusRequester },
        restoreFocus = { target ->
            restoreFocus(
                target
                    ?: railFocusRequesters[viewModel.lastFocusedRailItemKey]
                    ?: focusedCardRequester
                    ?: lastPosterFocusRequester
            )
        }
    )

    // KB-style focus landing (ported from KBTV's ModernHomeContent /
    // ModernHomeRowsList). No snap scrolls anywhere: the rows LazyColumn is
    // wrapped in a BringIntoViewSpec so that when a catalog rail takes
    // focus, Compose's native focus bring-into-view scroll lands the row
    // at a fixed line below the viewport top. Deterministic landing means:
    //  - the rail ABOVE the focused one ends fully above the viewport: the
    //    landing is capped at the section gap, which is exactly how far above
    //    the focused rail's top that rail's bottom edge sits. This is what the
    //    comment here used to CLAIM while the arithmetic showed 28dp of that
    //    rail's artwork under a short landscape rail - the segmented sliver
    //    reported across the hero's bottom edge (field 2026-10-28).
    //  - no bounce (the spec returns the same distance for every child of
    //    the focused row, so the scroll target never changes mid-flight),
    //  - the hero stays visible above the first rail exactly like KB.
    //
    // KB uses MODERN_ROW_HEADER_FOCUS_INSET = 40.dp for the same job, and this
    // screen used to mirror it. That made the claim above false for every short
    // rail, so KB parity yielded to the invariant: 12dp is the deepest landing
    // that keeps the rail above hidden (see [railLandingTarget]).
    val density = LocalDensity.current
    val railRowsBringIntoViewSpec = remember(density, railTitleHeightPx) {
        val headerFloorPx = with(density) { RailHeaderFloor.toPx() }
        // One dp value, two jobs: how far above a focused rail the rail above
        // ends (the landing cap), and the gap the reveal band below is charged.
        // Rebuilt whenever a rail reports a different title height, so a
        // font-scale change re-reserves the band instead of leaving the next
        // rail's title short of the panel edge.
        val sectionGapPx = with(density) { RailSectionGap.toPx() }
        val revealBandPx = railRevealBandPx(
            sectionGapPx = sectionGapPx,
            titleHeightPx = railTitleHeightPx,
            fallbackTitlePx = with(density) { RailLanding.FallbackTitleHeight.toPx() },
            sliverPx = with(density) { RailLanding.NextTitleSliver.toPx() }
        )
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                // What arrives here is the focused CARD, not its rail: `offset`
                // is the card's leading edge and `size` the card's own height
                // (Compose's TV guide calls these "Item's initial position" /
                // "Item's size" - the item that asked to be brought into view).
                // A card sits some way below its rail's top, by a different
                // amount in every rail, so a landing built from the card lands
                // a different line in each row - and on the Upcoming rail, whose
                // card is inset furthest (~52dp of title + row padding + the box
                // that reserves the glow), the 40dp inset put the rail's OWN top
                // 12dp above the viewport and ate the top of its title. Every
                // number below is about the RAIL: map the card back to the
                // LazyColumn item containing it (see [railItemContaining]).
                val rail = railItemContaining(
                    childLeadingEdgePx = offset,
                    visibleItems = railListState.layoutInfo.visibleItemsInfo
                )
                val currentLeadingEdge = rail?.offset?.toFloat() ?: offset
                val railSize = rail?.size?.toFloat() ?: abs(size)
                // Landing line, capped at the section gap so the rail above
                // ends fully above the viewport, and pulled up further when the
                // focused rail is too tall to leave the reveal band below it — a
                // poster rail always is, so it lands on the floor and the next
                // rail's title is fitted into what remains. Depends only on the
                // RAIL's size, so every child of a rail still returns the same
                // distance (no bounce mid-flight). See [RailLanding] and
                // [railLandingTarget].
                val revealTarget = containerSize - railSize - revealBandPx
                // The landing line is DYNAMIC now that the hero is a list item
                // (F5). On entry the list rests at its start and the hero is on
                // screen, so the focused rail belongs directly UNDER it: the
                // hero's own bottom edge is the floor, and the hero stays where
                // it is instead of being scrolled away by the first landing.
                // Once the viewer has moved (or the list is scrolled at all), the
                // inset is the panel's top - the fixed header floor this spec
                // always used. Read live: one spec serves both moments.
                // While the list is AT ITS START the hero is on screen, so the
                // focused rail belongs under it - whatever moved focus there.
                // Measured from the hero's own height, not from its laid-out
                // item: on the first landing that item can be missing from
                // visibleItemsInfo (nothing laid out yet), and the old `?: 0f`
                // then handed the landing to the fixed header floor, which
                // scrolled the whole 52% hero off the top - deterministically,
                // on a slow first frame (spec 2026-11-12, follow-up B5).
                val heroFloorPx = if (spotlightActive && !railListState.canScrollBackward) {
                    with(density) { spotlightHeroItemHeight.toPx() }
                } else {
                    0f
                }
                val targetLeadingEdge = railLandingTarget(
                    floorPx = max(headerFloorPx, heroFloorPx),
                    revealTargetPx = revealTarget,
                    aboveClearancePx = sectionGapPx
                )
                // Already resting on the landing line: done. This also keeps
                // the spring quiet during horizontal focus moves (no bounce).
                if (abs(currentLeadingEdge - targetLeadingEdge) < 1f) return 0f
                val distance = currentLeadingEdge - targetLeadingEdge
                // Never force the list above its start (mirrors KB's
                // canScrollBackward guard).
                if (distance < 0f && !railListState.canScrollBackward) return 0f
                return distance
            }
        }
    }

    // Horizontal counterpart to the rail landing above: where the card a press
    // moves focus to comes to rest (2026-12-06, the report "focus should stay on
    // the leftmost tile while scrolling, somehow it's on the rightmost tile").
    // The focused card is pinned to the row's start padding, so the highlight
    // stays on the row's leftmost tile and the row slides under it - a card per
    // press - with the rest of the row still ahead of it (see
    // [railCardLandingDistance]).
    //
    // That replaces both of this rail's earlier shapes: the tap pass's "move the
    // row only when the card would leave the viewport" (which left the focus
    // wherever the walk happened to put it - the last tile in view, once the row
    // finally followed) and its one-card lookahead (which landed the focused
    // card next to the TRAILING edge, so the highlight sat on the row's right
    // with the cards already walked past still on its left). Moving a card per
    // press is the cost of this rule and the thing the report asks for: the
    // highlight does not move on screen, so the eye stays put while the row
    // does. The row's end cannot be pinned - nothing is to the right of the last
    // card - and is left to the list's own clamp.
    //
    // The inset is the row's own content padding at both ends: its first card
    // at rest already sits at that inset (glow room included), and the end
    // padding is the same number, so a landed card rests on the row's own
    // content and the row's resting position is already landed. Wrapping each
    // rail's LazyRow with this also SHADOWS the vertical spec above, which would
    // otherwise leak into the rows via CompositionLocalProvider.
    val railCardsBringIntoViewSpec = remember(density) {
        val railInsetPx = with(density) { RailHorizontalStartPadding.toPx() }
        object : BringIntoViewSpec {
            // Batch 5: horizontal card bring-into-view tweens over 140 ms; the
            // row spec above keeps its spring only for actual row changes.
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
                tween(durationMillis = 140, easing = FastOutSlowInEasing)

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float = railCardLandingDistance(
                offsetPx = offset,
                sizePx = size,
                containerSizePx = containerSize,
                insetPx = railInsetPx,
                // A card a few dp inside the room is satisfied already: a
                // remeasure cannot re-request a scroll that is not needed
                // (the sports hub's deadzone, one axis over).
                deadzonePx = railInsetPx / 4f
            )
        }
    }

    fun selectHero(
        item: MetaPreview
    ) {
        userAdjustedFocus = true
        focusedItem = item
        focusedFolder = null
        focusedContinueWatchingItem = null
        focusedBrowseShortcut = null
        // The near-field warm starts HERE (spec 2026-11-17, F1) - on the focus
        // event, before the 150 ms resolve debounce. What starts here now is the
        // RAIL-TILE half: the hero lookahead moved to the resolve's art dwell
        // (spec 2026-11-19, churn F1), because six ~3.5MB decodes per step filled
        // a 48MB cache with art the walk never drew - 113 warms, 18 draws, 0
        // memory hits on the build-386 walk.
        viewModel.warmHeroFocus(item)
    }

    /**
     * Focus landed on a card inside the Continue Watching OR Upcoming rows:
     * both drive the hero's episode/progress view. No snap scrolls here
     * anymore — the rows LazyColumn's BringIntoViewSpec handles landing
     * deterministically, and the user's own row is never scrolled away.
     */
    fun selectContinueWatchingHero(
        item: MetaPreview,
        upNextItem: UpNextItem
    ) {
        userAdjustedFocus = true
        focusedItem = item
        focusedFolder = null
        focusedContinueWatchingItem = upNextItem
        focusedBrowseShortcut = null
        // The near-field warm starts on the focus event here too (spec
        // 2026-11-18, Warm-ahead F1): this hero was the one surface that never
        // asked for it, so its stills decoded on arrival - and a held D-pad down
        // Continue Watching never outran anything, because nothing was warmed.
        // These rows are not catalog rails, so the hero lookahead has no slot to
        // warm for them either way (spec 2026-11-19, churn F1).
        viewModel.warmHeroFocus(item)
    }

    // Re-apply rail display settings changed in Settings while we were away
    // (catalog-type / addon-name are read per-composition; the digital
    // release filter needs a rail rebuild from the warm cache).
    LaunchedEffect(Unit) {
        viewModel.onHomeResumed()
        // Pick up Collections-manager edits (import / pin / reorder / hide)
        // made while we were away.
        kbViewModel.load()
    }

    // The bar comes up inside an AnimatedVisibility, so the ask races the frame
    // that attaches its first chip - and on a loaded Onn it can also race the
    // rail beneath it still decoding art and asking for focus back. Two things
    // follow from that, and both are load-bearing:
    //
    // 1. Success is focus OBSERVED inside the bar, not requestFocus()'s answer.
    //    A request that answers true for an attached node can still lose focus a
    //    frame later, so an answer-based exit ended the drive exactly when the
    //    bar was about to be stranded. While focus is not in the bar the request
    //    keeps being issued, at one frame per attempt; the safety cap is only a
    //    runaway guard (see [HOME_TOP_BAR_DRIVE_MAX_FRAMES]).
    // 2. The drive is re-armed by every summon (see [topBarSummons]), so the Up
    //    press the viewer makes on a stranded bar arrives here instead of being
    //    swallowed by an unchanged Boolean.
    LaunchedEffect(showTopBar, topBarSummons, PosterMenuModal.isOpen) {
        if (!showTopBar) {
            // The bar is gone, so whatever it last reported is stale. Reset here
            // rather than in dismissTopBar: a focus node being disposed by the
            // AnimatedVisibility is not guaranteed to report its own exit, and
            // the next summon must start from "not landed".
            topBarHasFocus = false
            return@LaunchedEffect
        }
        if (PosterMenuModal.isOpen) {
            // A4: a modal poster menu opened over Home; drop the bar drive so
            // its repeated focus request cannot outlast the menu's entry take
            // and steal focus out of the menu.
            showTopBar = false
            topBarHasFocus = false
            return@LaunchedEffect
        }
        var frames = 0
        while (!topBarHasFocus && frames < HOME_TOP_BAR_DRIVE_MAX_FRAMES) {
            awaitFrame()
            if (!showTopBar) return@LaunchedEffect
            if (PosterMenuModal.isOpen) {
                showTopBar = false
                topBarHasFocus = false
                return@LaunchedEffect
            }
            if (topBarHasFocus) break
            runCatching { topBarFocusRequester.requestFocus() }
            frames++
        }
        if (topBarHasFocus) {
            // Info rather than debug: Fire TV suppresses debug logs, and this
            // line is the field report the next symptom should cite.
            Log.i(
                "HOME_FOCUS",
                "Top bar hand-off landed after " + frames + " frames"
            )
        } else {
            Log.w(
                "HOME_FOCUS",
                "Top bar hand-off gave up after " + frames + " frames with the " +
                    "bar still unfocused; Up re-drives it"
            )
        }
    }

    LaunchedEffect(
        firstHomeItem?.id,
        firstHomeItem?.type
    ) {
        if (
            !userAdjustedFocus &&
            firstHomeItem != null
        ) {
            focusedItem = firstHomeItem
            // When the seed came from the Continue Watching rail, also
            // attach its UpNextItem so the hero renders the episode /
            // progress view exactly like focusing the card does.
            if (focusedContinueWatchingItem == null) {
                focusedContinueWatchingItem = upNext.firstOrNull()?.takeIf { cw ->
                    (cw.parentId ?: cw.id) == firstHomeItem.id
                }
            }
        }
    }

    // A resume's catch-up waits one beat before it starts (2026-12-14).
    //
    // Returning from the player raises ON_RESUME while this screen is still the
    // composed one, and the player's result then sends the viewer to a title's
    // page one frame later. The catch-up used to start inside that window, so a
    // return into Detail spent seconds rebuilding every Continue Watching card
    // underneath the page the viewer was opening: the 10:35 TCL paste reads
    // `cwComposed=9097ms` beside `frame: detail-walk p95=3366ms` and
    // `input: max=1425ms over33=51 stale=1`, which is the reported "details took
    // about a minute, and my press did not register".
    //
    // Deferred into an effect tied to this composition, a resume that LEAVES
    // Home never starts it - the effect is cancelled with the screen. An
    // ordinary return to Home still gets its catch-up, one beat later, with the
    // rail on screen as the thing the work is for.
    var homeResumeTick by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { homeResumeTick += 1 }
    LaunchedEffect(homeResumeTick) {
        if (homeResumeTick == 0) return@LaunchedEffect
        delay(HOME_RESUME_CATCH_UP_DELAY_MS)
        viewModel.refreshUpNext()
        viewModel.refreshWatchedStatusForCurrentRails()
    }

    // The scope a resume's root re-verification runs in. Its own scope because
    // it is not a focus hand-back: it survives the click and hands the
    // navigation back when the lookup answers (or gives up), while the
    // hand-backs close over [rememberFocusHandBack]'s own scope.
    val resumeVerifyScope = rememberCoroutineScope()

    fun openUpNext(
        item: UpNextItem,
        openInStreamsScreen: Boolean = false,
        startAtBeginning: Boolean = false,
        openDetailsOnly: Boolean = false
    ) {
        val parentId = item.parentId
        val parentType = item.parentType

        if (
            parentId.isNullOrBlank() ||
            parentType.isNullOrBlank()
        ) {
            return
        }

        // A source that wrote 0 where it meant "no episode" must not reach the
        // streams picker or the detail page: an episode the sources never named
        // is exactly what opened a season over blank chips. The item could still
        // carry one from a persisted row, so the guard lives at the use as well
        // as at the builder.
        val namedEpisode =
            namedEpisodeNumber(item.episode)

        val detail = MetaPreview(
            id = parentId,
            type = parentType,
            name = item.title,
            poster = item.poster,
            background = item.backdrop,
            description = item.episodeDescription,
            logo = item.clearLogo
        )

        // Series-episode cards carry the show name in [item.title] with the
        // episode details in separate fields (season/episode/episodeTitle).
        // The streams picker (and everything downstream that re-parses the
        // title) needs the canonical "Sx Ey • Name" shape, so compose it when
        // the card title doesn't already contain the marker.
        val targetTitle = run {
            val hasMarker =
                item.season != null &&
                    namedEpisode != null &&
                    Regex(
                        "S\\s*0*${item.season}\\s*E\\s*0*$namedEpisode\\b",
                        RegexOption.IGNORE_CASE
                    ).containsMatchIn(item.title)
            if (
                parentType == "series" &&
                item.season != null &&
                namedEpisode != null &&
                !hasMarker
            ) {
                buildString {
                    append(item.title)
                    append(" S${item.season} E$namedEpisode")
                    item.episodeTitle
                        ?.takeIf { it.isNotBlank() }
                        ?.let { append(" • $it") }
                }
            } else {
                item.title
            }
        }

        val target = StreamsTarget(
            contentType = parentType,
            streamId = item.episodeStreamId
                ?: item.parentId
                ?: item.id,
            title = targetTitle,
            // The show name that rides itemName into the player and on into the
            // Up Next panel. The card's title is usually the show name, but when
            // the source's name was missing and enrichment failed it is the
            // internal id - and the player used to print that id as the show
            // title, then carry it through every autoplay after it (see
            // upNextPlayerDisplayName).
            displayName = upNextPlayerDisplayName(
                cardTitle = item.title,
                showTitle = item.showTitle,
                composedTitle = targetTitle,
                hasArtwork = !item.poster.isNullOrBlank()
            ),
            season = item.season,
            episode = namedEpisode,
            resumePositionMs =
                if (startAtBeginning || item.resumePositionDerived) {
                    0L
                } else {
                    item.startPositionMs
                },
            runtimeMinutes =
                item.runtimeMinutes
                    ?.takeIf { it > 0 },
            // "Play from Beginning" is the one path that wants position 0
            // applied as-is: a launch carrying no position of its own resumes
            // the saved watch-history progress instead.
            startFromBeginning = startAtBeginning
        )

        /**
         * Opens [open] with a stream id whose root has been re-verified.
         *
         * A history row hands this screen an id it did not build - written by
         * an older build, or synced from another device before this device had
         * the fix - and a row filed against a catalog id TMDB only knows under
         * the other type names another title's streams. Re-verifying here is
         * the never-again guarantee that does not depend on the migration pass
         * having run, and it costs a map lookup once the title is cached, which
         * Home's own enrichment has already made it.
         *
         * Bounded like every other root wait in this app (the Detail screen's
         * five-second budget): a cold, wrong id gets its one lookup, and
         * anything slower keeps the stored id - today's behavior, no hang.
         */
        fun openWithVerifiedRoot(open: (StreamsTarget) -> Unit) {
            val targetStreamId = target.streamId
            val showName = item.showTitle ?: item.title
            resumeVerifyScope.launch {
                val verified = withTimeoutOrNull(CW_ROOT_VERIFY_TIMEOUT_MS) {
                    runCatching {
                        viewModel.verifiedResumeStreamId(
                            streamId = targetStreamId,
                            showName = showName,
                            type = parentType
                        )
                    }.getOrNull()
                } ?: targetStreamId
                open(target.copy(streamId = verified))
            }
        }

        if (openDetailsOnly) {
            selectHero(detail)
            onItemClick(detail)
        } else if (openInStreamsScreen) {

            // "Play Manually" goes straight to the streams picker and
            // intentionally bypasses Auto-select.
            openWithVerifiedRoot { verified ->
                onOpenStreams(
                    detail,
                    verified,
                    item.poster
                )
            }
        } else {

            selectHero(detail)

            openWithVerifiedRoot { verified ->
                onOpenDetailTarget(
                    detail,
                    verified,
                    item.poster
                )
            }
        }
    }

    // The Left-from-a-head-card opener, and the ONE thing every rail gets that
    // the Up hook does not.
    //
    // Up is gated to the rail drawn first, because Up from a lower rail has a
    // legitimate target: the rail above it (see [topRailUpHook]). Left from a
    // head card has none on ANY rail - the head sits at the rail's left edge,
    // and the focus search used to fall through to the nearest focusable that
    // was even partly left of it, which was one rail DOWN (see
    // [homeRailHeadLeftEdgeStop]). So the same press means the same thing on the
    // fortieth catalog as on the first: bring up the top bar. Forty rails down,
    // one Left instead of forty Ups.
    //
    // Declared here, ahead of [drawBuiltinRail], so both the built-ins and the
    // rail column below can pass the same lambda.
    val headLeftHook: (FocusRequester) -> Unit = { requester -> openTopBar(requester) }

    // One built-in row - Continue Watching or the Upcoming Schedule - wired to
    // this screen's own callbacks.
    //
    // The built-ins are drawn from two places: the merged rail column, and the
    // no-catalog fallback in the column below it. They read local history and
    // the local schedule, so they have something to show even when no catalog
    // rail built at all - base drew them there for exactly that reason, at
    // column scope above the loading and retry cards, and the arrangement only
    // moved WHERE they are drawn. One lambda so the two paths cannot drift.
    // The UP hook is handed IN now, instead of the built-ins hardwiring
    // `openTopBar` for their top row (spec 2026-11-13, F2). That hardwire was the
    // second half of the field bug: Continue Watching is the top rail on Kenny's
    // Home, so UP from it opened the top bar and never ran the Spotlight
    // carve-out in [topRailUpHook] - the hero was never scrolled back and the
    // pills stayed unreachable from the one rail the viewer was actually on.
    // The callers pass `topRailUpHook(index)`, which is the same lambda the
    // catalog, Library, Browse and Collection rails receive: null off the top
    // rail, the Spotlight scroll-back in Spotlight, and `openTopBar` in Modern.
    val drawBuiltinRail: @Composable (key: String, upHook: ((FocusRequester) -> Unit)?) -> Unit =
        { key, upHook ->
            val builtinContext = LocalContext.current
            val kbResources = androidx.compose.ui.platform.LocalResources.current
            val title = builtinRailTitle(
                key,
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .builtinDefaultTitle(builtinContext, key)
                    ?: kbResources.getString(R.string.home_rail_upcoming)
            )
            if (
                key ==
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .BUILTIN_CONTINUE_WATCHING
            ) {
                BuiltinContinueWatchingRail(
                    cards = upNext,
                    title = title,
                    bringIntoViewSpec = railCardsBringIntoViewSpec,
                    onTitleHeight = { railTitleHeightPx = it.toFloat() },
                    onCardFocusRequester = { requester ->
                        lastPosterFocusRequester = requester
                    },
                    cardFocusRequesters = railFocusRequesters,
                    onFocusedCard = { cardKey, requester ->
                        focusedCardRequester = requester
                        focusedRailCardKey = cardKey
                        // Remembered past this composable's life: the card the
                        // viewer left Home on is what the restore above asks
                        // for when they come back from Detail.
                        viewModel.lastFocusedRailItemKey = cardKey
                    },
                    onOpenUpNext = { item -> openUpNext(item) },
                    onLongPress = { item -> openContinueWatchingMenu(item) },
                    onSelectHero = { hero, item ->
                        selectContinueWatchingHero(hero, item)
                    },
                    landOnHeadSignal = continueWatchingLandOnHeadSignal,
                    // A return to Home is the remembered-place restore's, which
                    // owns focus there (see [HomeViewModel.recordHomeEntry] and
                    // the effect above); only a fresh entry may complete the
                    // landing on this rail's head.
                    isFreshEntry = isFreshEntry,
                    viewerMovedFocusSinceEntry = viewerMovedFocusSinceEntry,
                    billboardClaimInFlight = spotlightBillboardTurnActive ||
                        (
                            !spotlightEntryFocusClaimed &&
                                !viewerMovedFocusSinceEntry &&
                                !entryHasRestoreTarget
                            ),
                    // Spotlight draws its hero as the list's first item, so the
                    // landing below must not scroll it away (spec 2026-11-12, F5).
                    heroPresent = spotlightActive,
                    railsViewportBounds = railsViewportBounds,
                    onUpPressed = upHook,
                    // Ungated, unlike Up: no head card has a Left target (see
                    // [headLeftHook]).
                    onHeadLeftPressed = headLeftHook,
                    // The load trace's paint fact (spec 2026-11-24, F1), with
                    // the position the 6898 paste could not see (spec
                    // 2026-12-11, F1).
                    composeFacts = cwComposeFacts,
                    onFirstPaint = { cards, withArt, facts ->
                        viewModel.noteContinueWatchingFirstPaint(cards, withArt, facts)
                    },
                    onComposed = { facts ->
                        viewModel.noteContinueWatchingComposed(facts)
                    }
                )
            } else if (
                key ==
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .BUILTIN_UPCOMING_SCHEDULE
            ) {
                if (upcomingSchedule.isEmpty()) {
                    BuiltinUpcomingPlaceholder(
                        status = upcomingStatus,
                        title = title,
                        onRetry = { viewModel.retryUpcoming() }
                    )
                } else BuiltinUpcomingRail(
                    episodes = upcomingSchedule,
                    title = title,
                    bringIntoViewSpec = railCardsBringIntoViewSpec,
                    onTitleHeight = { railTitleHeightPx = it.toFloat() },
                    onOpenDetails = { item ->
                        openUpNext(item, openDetailsOnly = true)
                    },
                    onSelectHero = { meta, item ->
                        selectContinueWatchingHero(meta, item)
                    },
                    cardFocusRequesters = railFocusRequesters,
                    onFocusedCard = { cardKey, requester ->
                        focusedCardRequester = requester
                        focusedRailCardKey = cardKey
                        viewModel.lastFocusedRailItemKey = cardKey
                    },
                    onLongPress = { episode, requester ->
                        // Same contract the Continue Watching cards have:
                        // remember the tile that opened the menu, so dismissing
                        // it hands focus back to that exact tile.
                        lastPosterFocusRequester = requester
                        upcomingMenu = episode
                    },
                    landOnHeadSignal = upcomingLandOnHeadSignal,
                    landOnSuccessorSignal = upcomingLandOnSuccessorSignal,
                    landOnSuccessorIndex = upcomingLandOnSuccessorIndex,
                    onUpPressed = upHook,
                    onHeadLeftPressed = headLeftHook,
                    onOpenCalendar = onOpenCalendar
                )
            } else if (
                key ==
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .BUILTIN_TOP_PICKS_FOR_YOU
            ) {
                BuiltinTopPicksRail(
                    picks = topPicks,
                    title = title,
                    landscapeCards = landscapeCards,
                    art = topPicksArt,
                    bringIntoViewSpec = railCardsBringIntoViewSpec,
                    onTitleHeight = { railTitleHeightPx = it.toFloat() },
                    cardFocusRequesters = railFocusRequesters,
                    onFocusedCard = { cardKey, requester ->
                        focusedCardRequester = requester
                        focusedRailCardKey = cardKey
                        viewModel.lastFocusedRailItemKey = cardKey
                    },
                    isWatched = isWatched,
                    isPartiallyWatched = isPartiallyWatched,
                    onWatched = onWatched,
                    onSelectHero = { meta -> selectHero(meta) },
                    onOpen = { meta -> onItemClick(meta) },
                    onLongPress = { meta, requester ->
                        // Same contract the other poster rails have: remember
                        // the tile that opened the menu, so dismissing it hands
                        // focus back to that exact tile. No owning Rail is
                        // handed over - this row is not a catalog, so the menu
                        // offers its own actions and no "Open in Grid".
                        lastPosterFocusRequester = requester
                        posterMenu = PosterMenuTarget(meta)
                    },
                    onUpPressed = upHook,
                    onHeadLeftPressed = headLeftHook
                )
            }
            // No catch-all: a built-in key this build does not know draws
            // NOTHING rather than being silently mislabelled as the Upcoming
            // rail. A String `when` gets no compiler help, so the branch is
            // written out (HD-P2-2).
        }

    // The top-bar hook for the rail drawn at [entryIndex] - null for every rail
    // but the first one in the merged order (see the note above).
    fun topRailUpHook(entryIndex: Int): ((FocusRequester) -> Unit)? =
        when {
            !com.kennyb1201.kbstream.ui.kb.isTopRailEntry(entryIndex) -> null
            // Spotlight carve-out (F4): the hero is a LIST ITEM above the first
            // rail, so Up from that rail has a real target - the billboard's
            // pills - and the press must not open the top bar instead. It scrolls
            // the hero item back and lands on the Play pill. Not a bare focus
            // search: while the hero is scrolled away it is not composed at all,
            // so the search would run before there is anything to find. The press
            // is consumed either way, so no stale search moves focus into the top
            // bar.
            //
            // SHORT UP REACHES THE BAR THROUGH THE PILLS (spec 2026-11-13, F6).
            // This used to claim the bar "stays reachable from every rail by
            // hold" and stop there - which is not a path a viewer finds: Kenny
            // taps UP, he does not hold it, and the pills had no UP handler at
            // all, so the chain died on the hero. The chain is now three stops on
            // every rail kind: top rail -> hero pills (this hook) -> top bar (the
            // pills' own UP, see BillboardAction). Left on any rail's head card is
            // the other route from the hero down, and the app shell gives that
            // same dead press the same answer on every screen that is not Home.
            spotlightActive -> {
                { railRequester: FocusRequester ->
                    // Kept for the bar's dismiss (F6, settler S10): DOWN from
                    // the top bar returns to the rail card that asked.
                    spotlightHeroReturnRequester = railRequester
                    spotlightHeroScope.launch {
                        runCatching { railListState.animateScrollToItem(0) }
                        // Bounded retry on the OBSERVED focus, not on the
                        // request's answer (F4/F6): the hero has just been
                        // scrolled back into composition, so its pills may be a
                        // frame or two behind the scroll animation's end. A miss
                        // is not a dead end - the next UP runs this again - but
                        // the window is the same one the entry claim uses.
                        var frames = 0
                        while (
                            frames < SPOTLIGHT_CLAIM_RETRY_FRAMES &&
                            !spotlightHeroPillFocused
                        ) {
                            frames++
                            runCatching { spotlightHeroPillRequester.requestFocus() }
                            awaitFrame()
                        }
                    }
                }
            }
            else -> { requester: FocusRequester -> openTopBar(requester) }
        }

    /**
     * One pinned Library list, drawn where the merged order put it.
     *
     * The entry carries the PIN; this finds the rows. A list that answered
     * nothing has no rail to draw, so the entry keeps its slot and draws
     * nothing - never a bare heading, and never a failure card for a rail the
     * viewer added.
     */
    @Composable
    fun PinnedLibraryRail(
        rail: LibraryHomeRailUi,
        onUpPressed: ((FocusRequester) -> Unit)?,
        onHeadLeftPressed: ((FocusRequester) -> Unit)?
    ) {
        LibraryListHomeRail(
            rail = rail,
            landscapeCards = landscapeCards,
            bringIntoViewSpec = railCardsBringIntoViewSpec,
            onTitleHeight = { railTitleHeightPx = it.toFloat() },
            cardFocusRequesters = railFocusRequesters,
                                onFocusedCard = { cardKey, requester ->
                        focusedCardRequester = requester
                        focusedRailCardKey = cardKey
                        viewModel.lastFocusedRailItemKey = cardKey
                    },
                    onSelectHero = { meta -> selectHero(meta) },
            onOpen = { meta -> onItemClick(meta) },
            onLongPress = { meta, requester ->
                lastPosterFocusRequester = requester
                posterMenu = PosterMenuTarget(meta, pinnedRail = rail)
            },
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onWatched = onWatched,
            onUpPressed = onUpPressed,
            onHeadLeftPressed = onHeadLeftPressed
        )
    }

    /** The loaded rail behind one merged pin entry, or null while it has none. */
    fun pinnedLibraryRailFor(key: String): LibraryHomeRailUi? =
        pinnedLibraryRails.firstOrNull { rail -> rail.pin.key == key }

    // The rows that are NOT catalog rails, in the merged order - for the branch
    // of the rail column that draws no catalog rails at all (a failed build, and
    // none to build): there is nothing to interleave them with, and they are
    // still worth drawing, because they read local history, the local schedule
    // and the viewer's own pinned lists. Base drew the two built-ins at column
    // scope above both of those cards.
    fun androidx.compose.foundation.lazy.LazyListScope.nonCatalogRailItems() {
        mergedEntries.forEachIndexed { index, entry ->
            when (entry) {
                is com.kennyb1201.kbstream.ui.kb.HomeEntry.BuiltinRail ->
                    item(key = "builtin|" + entry.key.removePrefix("builtin:")) {
                        drawBuiltinRail(
                            entry.key,
                            topRailUpHook(index)
                        )
                    }

                is com.kennyb1201.kbstream.ui.kb.HomeEntry.LibraryRail -> {
                    val rail = pinnedLibraryRailFor(entry.pin.key)
                    if (rail != null) {
                        item(key = "librail|" + entry.pin.key) {
                            PinnedLibraryRail(
                                rail,
                                topRailUpHook(index),
                                headLeftHook
                            )
                        }
                    }
                }

                else -> Unit
            }
        }
    }

    // Where focus LANDS when a glide down the rails column stops: the first card
    // of the first row that is fully visible, resolved exactly the way that row's
    // cards register (see glideLandingCardKey). A row this lookup has no term for
    // (a browse / collection row) hands the landing to the next visible row
    // rather than leaving Home with no focused node at all. The landing is the one
    // focus move of a hold, so the hero resolves for it the way it would for a
    // stepped landing - and the Spotlight dwell-expand, which keys off a focus
    // landing, works on it unchanged.
    val landAfterGlideOnRows:
        (androidx.compose.foundation.lazy.LazyListLayoutInfo) -> Unit = { info ->
            val visible = info.visibleItemsInfo.sortedBy { it.index }
            val landedIndex = glideLandingIndex(info) ?: visible.firstOrNull()?.index
            val from = visible
                .indexOfFirst { it.index == landedIndex }
                .coerceAtLeast(0)
            val entryByKey = mergedEntries.associateBy { homeEntryItemKey(it) }
            var requester: FocusRequester? = null
            for (item in visible.drop(from)) {
                val key = item.key as? String ?: continue
                val entry = entryByKey[key] ?: continue
                val cardKey = glideLandingCardKey(entry) { prefix ->
                    railFocusRequesters.keys.firstOrNull { it.startsWith(prefix) }
                } ?: continue
                requester = railFocusRequesters[cardKey] ?: continue
                break
            }
            restoreFocus(requester)
        }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            // The viewer-intent latch the Continue Watching landing is gated on
            // (see [viewerMovedFocusSinceEntry]). A preview handler at the root
            // sees every D-pad press before the focused node does, whatever is
            // focused - a rail card, a chip, the top bar - and it never consumes
            // one: the press still has to reach the focus system.
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    // ANY press is activity for the screensaver's idle timer -
                    // a focus move, a select, a menu key: the viewer is at the
                    // remote. The overlay itself consumes its own press below
                    // (see HomeScreensaver), this only stops the countdown.
                    screensaver.onActivity()
                    if (isHomeFocusMoveKey(event.key)) {
                        viewerMovedFocusSinceEntry = true
                    }
                }
                false
            }
            .padding(
                vertical = TvSafeAreaVertical
            )
    ) {
        // Spotlight's tint (spec 2026-11-16, Part B).
        //
        // Drawn BEFORE the Column so it is a wash UNDER the top bar and the
        // first rail, never a colour over their cards (B4), and it only appears
        // once the billboard has scrolled away (B2): while the billboard is on
        // screen it supplies the colour itself. The colours come from the FOCUSED
        // card's art, out of the image cache only - a focus move never waits on a
        // download (B1), and a card with no art yet keeps the previous gradient
        // (B3) because the drawing helper holds its last resolved tint.
        if (spotlightActive) {
            // F4 (spec 2026-11-16, scrolling round three): the focus read lives
            // in this scoped composable, not in Home's body. Read here, every
            // D-pad step recomposed the WHOLE screen - the rails, the top bar and
            // the tray - to repaint one gradient.
            SpotlightTopTint(
                railListState = railListState,
                focusedItemState = focusedItemState
            )
        }
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // Modern: the hero that follows focus. Spotlight: the same hero is
            // NOT drawn - the billboard replaces it and the focused card owns the
            // preview - so the meta resolve is driven directly here instead (the
            // expanded card renders it, see SpotlightPreviewHost).
            if (spotlightActive) {
                // F4: the focus read is scoped here for the same reason the tint
                // is - a body-level read recomposed the rails on every step.
                SpotlightHeroFocusDriver(
                    focusedItemState = focusedItemState,
                    onResolve = { focused -> viewModel.resolveHeroMeta(focused) }
                )
                // The hero itself is NOT here any more (F1): it is the rails
                // list's first item, so it scrolls out of view as the viewer goes
                // down the rails instead of sitting fixed above them. What stays
                // in the Column is the one thing that is about focus rather than
                // layout - the hero META resolve for the focused card.
            } else HomeHeroHost(
                focusedItem = focusedItemState,
                focusedFolder = focusedFolderState,
                focusedBrowseShortcut = focusedBrowseShortcutState,
                browseShortcutArt = kbState.browseShortcutArt,
                continueWatchingItem = continueWatchingHeroItemState,
                heroMeta = heroMetaState,
                heroTmdbDetail = heroTmdbDetailState,
                heroBackdropUrl = heroBackdropUrlState,
                heroLogoUrl = heroLogoUrlState,
                heroTrailerKey = heroTrailerKeyState,
                heroSettledKey = heroSettledKeyState,
                isWatched = isWatched,
                isPartiallyWatched = isPartiallyWatched,
                onResolveHeroMeta = { viewModel.resolveHeroMeta(it) },
                // A trailer heard under the overlay would be audio from a
                // screen the viewer is not looking at: the hero's own stop
                // path, not a second player control.
                trailerSuppressed = screensaver.visible,
                // ...and the reverse signal: a playing trailer holds the
                // overlay off until it ends (see screensaverArmed).
                onTrailerPlayingChange = { heroTrailerPlaying = it }
            )

            // KB parity: the rows list gets the custom vertical
            // BringIntoViewSpec (fixed header landing inset). The opaque
            // hero spacer below is what lets KB's fixed-viewport trick
            // work with a flowing hero: focus scrolling the catalog rails
            // slides the spacer under the hero instead of leaving the
            // CW/Upcoming sliver peeking out from behind it.
            CompositionLocalProvider(
                LocalBringIntoViewSpec provides railRowsBringIntoViewSpec,
                // Spotlight's cards report their focus and bounds here (see
                // SpotlightCardFocus); Modern provides null, which is what makes
                // PosterCard do nothing at all.
                LocalSpotlightCardFocus provides
                    (if (spotlightActive) spotlightTracker else null)
            ) {
                // KB parity: bottom contentPadding equals the rows
                // viewport so the LAST rail can also land at the focus
                // inset — without it the tail rows stop short and leave a
                // sliver of the rows above them peeking under the hero.
                val screenHeight = LocalConfiguration.current.screenHeightDp.dp
                // THE RENDER LINE's list half (spec 2026-11-12, follow-up F1):
                // is the hero ITEM emitted and laid out, how tall did it measure,
                // and where does the list rest. Read after layout, so the numbers
                // are the ones on screen - and it is written even when the hero
                // is scrolled out (heroVisible=false with a non-zero item count),
                // which is the difference between "not in the list" and "scrolled
                // away" that the paste could not previously tell apart.
                if (spotlightActive) {
                    // A LaunchedEffect keyed on the list, not a SideEffect on
                    // every composition: snapshotFlow emits only when one of
                    // these layout facts changes, so diagnostic mode costs a
                    // write per actual scroll/measure change instead of one per
                    // focus or clock recomposition (perf audit, home #9).
                    LaunchedEffect(railListState) {
                        snapshotFlow {
                            val info = railListState.layoutInfo
                            val hero = info.visibleItemsInfo
                                .firstOrNull { item -> item.key == SPOTLIGHT_HERO_ITEM_KEY }
                            SpotlightRenderSnapshot(
                                heroVisible = hero != null,
                                heroIndex = hero?.index,
                                // px -> dp by hand: the paste wants the number a
                                // viewer can check against the screen, not a px
                                // count that depends on the box's density.
                                heroHeightDp = hero?.let {
                                    (it.size / density.density).toInt()
                                },
                                viewportHeightDp =
                                    (info.viewportSize.height / density.density).toInt(),
                                // The list's own position lives on the STATE, not
                                // on the layout info snapshot.
                                firstIndex = railListState.firstVisibleItemIndex,
                                firstOffset = railListState.firstVisibleItemScrollOffset,
                                itemCount = info.totalItemsCount
                            )
                        }.distinctUntilChanged().collect { snapshot ->
                            SpotlightDiagTrace.billboardRenderList(
                                heroVisible = snapshot.heroVisible,
                                heroIndex = snapshot.heroIndex,
                                heroHeightDp = snapshot.heroHeightDp,
                                viewportHeightDp = snapshot.viewportHeightDp,
                                firstIndex = snapshot.firstIndex,
                                firstOffset = snapshot.firstOffset,
                                itemCount = snapshot.itemCount
                            )
                        }
                    }
                }
                // The frame line's walk split (see UiFrameTrace.noteGlideActive):
                // each frame is filed under the gesture that owned it, so a slow
                // walk names the half that owns its tail instead of leaving the
                // next fix a guess between tile composition and focus animation.
                // Published from the same state the cards read through
                // LocalGlideActive, because a CompositionLocal cannot be read
                // from a Choreographer callback.
                LaunchedEffect(glideActive.value) {
                    UiFrameTrace.noteGlideActive(glideActive.value)
                }
                DisposableEffect(Unit) {
                    onDispose { UiFrameTrace.noteGlideActive(false) }
                }
                // The cards inside the list read the glide flag here (see
                // LocalGlideActive): they paint no focus ring / glow / lift while
                // the list is gliding, and paint it exactly as before the rest of
                // the time.
                CompositionLocalProvider(
                    LocalGlideActive provides glideActive.value,
                    // Focus marquees wait for the CW load to settle: those are
                    // the saturated frames (spec 2026-11-30, see KBMotion).
                    LocalMarqueeSettled provides marqueeSettled
                ) {
                LazyColumn(
                    state = railListState,
                    // F5: the rails above and below are composed while the list
                    // is idle, so a vertical move never pays a first composition
                    // on the press (the window rides `railListState`).
                    modifier = Modifier
                        .weight(1f)
                        // The viewport the landing's visibility check measures
                        // against (see [railsViewportBounds]); recorded from the
                        // list itself, so it stays right on any panel size and
                        // through any header change.
                        .onGloballyPositioned { coordinates ->
                            val bounds = coordinates.boundsInWindow()
                            railsViewportBounds.record(
                                topPx = bounds.top,
                                bottomPx = bounds.bottom
                            )
                        }
                        .then(
                            // Hold Down to GLIDE the rows (Up is not a glide key -
                            // see glideAxisKeys): from the first
                            // repeat (or the moment the press passes the hold
                            // threshold, on a remote that sends no repeats) the
                            // column scrolls at a constant velocity and focus
                            // stops moving, so a skim pays no hero resolve, no
                            // focus scale and no glow per row. The first press
                            // is never consumed, so a single press is exactly
                            // today's one-row step. See rememberHoldToGlide.
                            rememberHoldToGlide(
                                state = railListState,
                                axis = GlideAxis.Vertical,
                                enabled = holdToGlide,
                                onGlideActiveChange = { glideActive.value = it },
                                onLanded = landAfterGlideOnRows
                            )
                        ),
                    contentPadding = PaddingValues(
                        top = 0.dp,
                        bottom = screenHeight * 0.52f
                    ),
                    verticalArrangement =
                        Arrangement.spacedBy(
                            RailSectionGap
                        )
                ) {
                    // Spotlight's hero is the list's first item (F1): it scrolls
                    // out of view like any other row and the rails move up into
                    // its place. The box always reserves the hero's height, so
                    // the rails do not jump when the first page lands - a slow
                    // feed leaves black where the billboard will be, never a
                    // 52% shift under the viewer's focus (F3).
                    if (spotlightActive) {
                        item(
                            key = SPOTLIGHT_HERO_ITEM_KEY,
                            contentType = "spotlight_hero"
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(spotlightHeroItemHeight)
                                    .background(Color.Black)
                            ) {
                                SpotlightHeroSection(
                                    viewModel = viewModel,
                                    rails = rails,
                                    trailerMode = spotlightTrailerPrefMode,
                                    trailerDelayMs = spotlightBillboardTrailerDelayMs,
                                    trailerMuted = spotlightBillboardTrailerMuted,
                                    heroHeight = spotlightHeroItemHeight,
                                    pillFocusRequester = spotlightHeroPillRequester,
                                    // The profile the hero's default-feed load must
                                    // be keyed on (spec 2026-11-16, F3), the same
                                    // value this screen's own reads use.
                                    activeProfileId = activeProfileId,
                                    // F4 (2026-11-14): the Ken Burns sweep holds
                                    // while the rails list is moving. Passed as a
                                    // lambda so the read happens inside the
                                    // billboard rather than recomposing the Home.
                                    scrollHeld = { railListState.isScrollInProgress },
                                    // No card to restore is a fresh entry, and
                                    // the hero owns its landing (spec
                                    // 2026-11-13, F1 - see
                                    // [entryHasRestoreTarget]).
                                    claimEntryFocus = !spotlightEntryFocusClaimed &&
                                        !viewerMovedFocusSinceEntry &&
                                        !entryHasRestoreTarget,
                                    onEntryFocusClaimed = { spotlightEntryFocusClaimed = true },
                                    // F3: a claim that gave up after its bounded
                                    // retries still closes the latch, so a later
                                    // re-deal cannot yank focus off whatever the
                                    // viewer is on.
                                    onEntryFocusClaimGivenUp = {
                                        spotlightEntryFocusClaimed = true
                                    },
                                    // F4: a claim that landed and then lost the
                                    // pill re-arms. The TV overlay keeps the node
                                    // across page turns, so this is reachable only
                                    // on genuine loss; the gates still keep it off
                                    // the viewer's own press and off a restore.
                                    pillHoldsFocus = spotlightHeroPillFocused,
                                    onPillFocusChange = { focused ->
                                        spotlightHeroPillFocused = focused
                                    },
                                    onBillboardTurnActive = { active ->
                                        spotlightBillboardTurnActive = active
                                    },
                                    onEntryFocusLost = {
                                        spotlightEntryFocusClaimed = false
                                    },
                                    // F6: UP from a focused pill opens the top
                                    // bar, completing the chain top rail ->
                                    // pills -> bar. The pill is the requester the
                                    // bar hands focus back to on dismiss.
                                    onOpenTopBar = {
                                        openTopBar(
                                            spotlightHeroReturnRequester
                                                ?: spotlightHeroPillRequester
                                        )
                                    },
                                    cardExpanded = spotlightCardExpanded,
                                    // Play carries the autoplay intent; Details
                                    // opens the page without it.
                                    onPlay = onBillboardPlay,
                                    onDetails = onItemClick,
                                    onTrailerPlayingChange = { playing ->
                                        spotlightBillboardTrailerPlaying = playing
                                    }
                                )
                            }
                        }
                    }

                    item(key = "hero_spacer", contentType = "spacer") {
                        // Opaque spacer that prevents CW progress bar
                        // from peeking below the hero gradient.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(HeroToFirstRailGap)
                                .background(Color.Black)
                        )
                    }

                    when {
                        // Full-screen spinner only when there is NOTHING to show
                        // yet: a rebuild with existing rails keeps them visible
                        // (rails stream in progressively on top of the old list
                        // instead of flashing a loader on every refresh), and a
                        // built-in row or a local collection counts as something
                        // - those are drawn by the branches below, where this
                        // card would otherwise have pushed them off the screen.
                        isLoading && mergedEntries.isEmpty() -> {
                            item(key = "loading", contentType = "skeleton") {
                                // Poster-shaped placeholders, not a spinner and
                                // not the status card: loading is the one state
                                // whose shape is known in advance (see
                                // KBSkeleton), so the rails arrive at their REAL
                                // size instead of the page appearing as a shell
                                // and then shifting down when the posters land.
                                //
                                // Sized from the Poster Size setting and the
                                // viewer's poster edge, so the placeholders are
                                // the tiles about to replace them; the 12dp Home
                                // edge is the documented exception, and the rails
                                // below use the same gutter.
                                val skeletonSize = rememberPosterSize()
                                val skeletonLandscape = rememberHomeLandscape()
                                KBSkeletonRailStack(
                                    posterWidth = if (skeletonLandscape) {
                                        landscapeTileWidth(skeletonSize.width)
                                    } else {
                                        skeletonSize.width
                                    },
                                    posterHeight = if (skeletonLandscape) {
                                        landscapeTileHeight(skeletonSize.width)
                                    } else {
                                        skeletonSize.height
                                    },
                                    horizontalPadding = TvSafeAreaHorizontal,
                                    railCount = 3,
                                    shape = posterEdgeShape()
                                )
                            }
                        }

                        // No catalog rails, and no load in flight: the retry
                        // card, with the rows that do not come from a catalog
                        // drawn first (see drawBuiltinRail) - which is where they
                        // used to be drawn, above this card, back when they sat at
                        // column scope. Without that, a profile with history but
                        // no add-ons saw only this card: the rail column below is
                        // reached only when a catalog rail exists, so the
                        // built-ins were dropped from the one state they matter
                        // most in.
                        rails.isEmpty() && !isLoading -> {
                            nonCatalogRailItems()
                            item(key = "empty", contentType = "status") {
                                // The shared status card, with the retry as its
                                // own focusable action rather than the whole
                                // plate being one big clickable - OK on the
                                // remote retries the rail build immediately,
                                // with no need to leave Home or poke a setting
                                // when a cold-start load failed.
                                // A network failure and an empty add-on list are
                                // NOT the same state, and this card used to
                                // assert the wrong one: the ViewModel crafts
                                // "Couldn't reach your add-ons…" for exactly this
                                // branch and the message was dropped on the
                                // floor, so a TV that lost the network on cold
                                // start told the viewer they had no add-ons.
                                //
                                // Three states used to share one card: a
                                // failed build (the retry works), no catalogs
                                // at all (the retry is the only lead), and
                                // every title on working rails hidden by the
                                // viewer. The last was told it had no add-ons
                                // and given a retry that re-applies the same
                                // hidden filter, so it could never clear - and
                                // the real recovery, Unhide all, was never
                                // mentioned on this screen. It is the one of
                                // the three a press can undo here.
                                when {
                                    // The ViewModel's own message, verbatim. This
                                    // used to null-check the value and then draw
                                    // a hardcoded copy of it, so a wording (or
                                    // routing) change on that side would never
                                    // reach the TV while the phone followed it.
                                    !error.isNullOrBlank() -> KBStatusMessage(
                                        message = error.orEmpty(),
                                        icon = KB_STATUS_ICON_EMPTY,
                                        onRetry = { viewModel.refreshRailsOnly() },
                                        modifier = Modifier.fillParentMaxSize()
                                    )

                                    railsRawForProfile.isNotEmpty() -> KBStatusMessage(
                                        message = stringResource(R.string.library_all_titles_on_your_rails_are_hidden),
                                        icon = KB_STATUS_ICON_EMPTY,
                                        onRetry = { HiddenTitles.unhideAll(context) },
                                        actionLabel = stringResource(R.string.guide_unhide_all),
                                        modifier = Modifier.fillParentMaxSize()
                                    )

                                    else -> KBStatusMessage(
                                        message = stringResource(R.string.library_no_catalogs_available_add_an_addon_to),
                                        icon = KB_STATUS_ICON_EMPTY,
                                        onRetry = { viewModel.refreshRailsOnly() },
                                        modifier = Modifier.fillParentMaxSize()
                                    )
                                }
                            }
                        }

                        // Rails exist and nothing is loading, but the merged
                        // order came back empty: every rail the loader produced
                        // has been hidden by the viewer (HD-P2-5). The empty-
                        // catalog card above cannot catch this - it keys on the
                        // CATALOG list, and the rails are right there, just not
                        // visible - so without this branch Home was the hero and
                        // nothing else: no hint, and no way back to the manager
                        // that did the hiding.
                        mergedEntries.isEmpty() && !isLoading -> {
                            item(key = "all-hidden", contentType = "status") {
                                KBStatusMessage(
                                    message = stringResource(R.string.library_all_rails_are_hidden),
                                    icon = KB_STATUS_ICON_EMPTY,
                                    onRetry = onManageRails,
                                    actionLabel = stringResource(R.string.library_manage_rails),
                                    modifier = Modifier.fillParentMaxSize()
                                )
                            }
                        }

                        else -> {
                            // A status line can sit above working rails, and it
                            // is a LINE, not a card: the rails below are what
                            // the viewer came for, so the pill carries no retry
                            // button to take focus off them. The previous
                            // error-with-rails branch drew this status INSTEAD
                            // of the rails, which withheld the very thing its
                            // own no-retry comment assumed was on screen.
                            if (error != null) {
                                item(key = "error", contentType = "status") {
                                    KBStatusMessage(
                                        message = stringResource(R.string.error_with_detail, error.orEmpty()),
                                        modifier = Modifier.padding(24.dp)
                                    )
                                }
                            }

                            // ...and the add-ons that did NOT answer, named.
                            // The rails on screen are the ones that worked, so
                            // the fact that a catalog is missing used to be
                            // visible only in logcat: a viewer whose second
                            // add-on was down saw a shorter Home and nothing
                            // else. Same LINE shape as the error pill above -
                            // the working rails stay the thing on screen.
                            if (failedAddons.isNotEmpty()) {
                                item(key = "failed_addons", contentType = "status") {
                                    KBStatusMessage(
                                        message = failedAddonsMessage(failedAddons, context = LocalContext.current),
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                }
                            }

                            // ...and the pinned BingeCat rails that are waiting
                            // on a reconnect. They are NOT unpinned: the pins
                            // survive the empty cache, so reconnecting brings
                            // them back without the viewer re-pinning anything.
                            if (bingecatNeedsReconnect) {
                                item(key = "bingecat_reconnect", contentType = "status") {
                                    KBStatusMessage(
                                        message = stringResource(
                                            if (bingecatRingLocked) {
                                                R.string.library_bingecat_needs_sync_unlocked_to_recover
                                            } else {
                                                R.string.library_bingecat_needs_reconnecting_your_pinned_bingecat_rails
                                            }
                                        ),
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                }
                            }

                            // C1: Trakt needs reconnecting. Settled state only,
                            // never during loading, dismissible until the state
                            // changes; same shape on TV and phone.
                            if (traktReconnectNotice.needed &&
                                pinnedLibraryRailsState.settled &&
                                !isLoading &&
                                !traktReconnectNotice.dismissed
                            ) {
                                item(key = "trakt_reconnect", contentType = "status") {
                                    KBStatusMessage(
                                        message = stringResource(R.string.trakt_needs_reconnect_title),
                                        onRetry = traktReconnectNotice.onDismiss,
                                        actionLabel = stringResource(R.string.action_close),
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                }
                            }

                            // ...and a pinned list whose read failed or overflowed,
                            // which is not an auth problem (Library L1) - it used
                            // to just leave Home a row short.
                            if (pinnedLibraryRailsState.unreadable.isNotEmpty()) {
                                item(key = "library_rail_unreadable", contentType = "status") {
                                    KBStatusMessage(
                                        message = libraryRailUnreadableLineLocalized(
                                            pinnedLibraryRailsState.unreadable
                                        ),
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                }
                            }

                            // Batch B5: a held rail is a real rail, but it is not
                            // a fresh answer; say so rather than passing it off as one.
                            // Only a settled load with a failed, stale hold may warn
                            // (pinned-rail held warning fix, A1-A3).
                            val pinnedRailHeldNames = heldWarningNames(pinnedLibraryRailsState)
                            if (pinnedRailHeldNames.isNotEmpty()) {
                                item(key = "library_rail_held", contentType = "status") {
                                    KBStatusMessage(
                                        message = libraryRailHeldNoteLocalized(
                                            pinnedRailHeldNames
                                        ),
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                }
                            }

                            // KB collections interleave with addon rails:
                            // the merged order was computed above in composable
                            // context (pin / reorder / hide from the manager;
                            // unarranged collections sit after the addon rails).
                            itemsIndexed(
                                items = mergedEntries,
                                // One key per rail, matching the
                                // "<family>|<id>" shape they all use. The
                                // spelling lives beside the return restore,
                                // which reaches an uncomposed row BY THIS KEY
                                // (see [homeEntryItemKey]).
                                key = { _, entry -> homeEntryItemKey(entry) },
                                // One content type per rail KIND: the column
                                // mixes these with spacers and status cards, and
                                // Compose can only reuse a composition slot
                                // between items of the same type. Without this,
                                // inserting, removing or reordering a rail
                                // rebuilt every rail below it from scratch.
                                contentType = { _, entry ->
                                    when (entry) {
                                        is com.kennyb1201.kbstream.ui.kb.HomeEntry.AddonRail ->
                                            "addon-rail"
                                        is com.kennyb1201.kbstream.ui.kb.HomeEntry.Collection ->
                                            "kb-collection"
                                        is com.kennyb1201.kbstream.ui.kb.HomeEntry.BrowseRail ->
                                            "browse-rail"
                                        is com.kennyb1201.kbstream.ui.kb.HomeEntry.BuiltinRail ->
                                            "builtin-rail"
                                        is com.kennyb1201.kbstream.ui.kb.HomeEntry.LibraryRail ->
                                            "library-list-rail"
                                    }
                                }
                            ) { entryIndex, entry ->
                                when (val e = entry) {
                                    // A built-in rail: this app's own rows, drawn
                                    // where the arrangement put them rather than
                                    // in a hardcoded slot above the catalogs - and
                                    // the one drawn first owns the top-bar hook
                                    // (see the merged-order note above).
                                    is com.kennyb1201.kbstream.ui.kb.HomeEntry.BuiltinRail ->
                                        drawBuiltinRail(
                                            e.key,
                                            topRailUpHook(entryIndex)
                                        )

                                    // A pinned Library list, in the slot the
                                    // ONE home order gave it - above, between
                                    // or below the catalogs, whichever the
                                    // viewer arranged. Its rows were fetched
                                    // with the pins; a list that answered
                                    // nothing draws no rail rather than a
                                    // heading over empty space.
                                    is com.kennyb1201.kbstream.ui.kb.HomeEntry.LibraryRail -> {
                                        val rail = pinnedLibraryRailFor(e.pin.key)
                                        if (rail != null) {
                                            PinnedLibraryRail(
                                                rail,
                                                topRailUpHook(entryIndex),
                                                headLeftHook
                                            )
                                        }
                                    }

                                    is com.kennyb1201.kbstream.ui.kb.HomeEntry.BrowseRail -> {
                                        val homeShortcutContext = androidx.compose.ui.platform.LocalContext.current
                                        val homeShortcutResources = androidx.compose.ui.platform.LocalResources.current
                                        com.kennyb1201.kbstream.ui.kb.KBHomeBrowseRail(
                                            shortcuts = e.rail.shortcuts,
                                            artByKey = kbState.browseShortcutArt,
                                            title = e.rail.title,
                                            onOpenShortcut = onOpenBrowseShortcut,
                                            onShortcutLongPress = { shortcut, requester ->
                                                // Same contract the catalog
                                                // cards' long-press has: remember
                                                // the tile that opened the menu,
                                                // so dismissing it hands focus
                                                // back to that exact tile.
                                                lastPosterFocusRequester =
                                                    requester
                                                browseShortcutMenu = shortcut
                                            },
                                            shortcutSemanticsActions = { shortcut ->
                                                listOf(
                                                    KBCustomAction(
                                                        label = homeShortcutResources.getString(
                                                            R.string.library_remove_from_home
                                                        ),
                                                        destructive = true
                                                    ) { removeShortcutFromHome(shortcut) }
                                                )
                                            },
                                            chipFocusRequesters =
                                                browseChipFocusRequesters,
                                            onShortcutFocused = { shortcut ->
                                                userAdjustedFocus = true
                                                focusedFolder = null
                                                focusedContinueWatchingItem = null
                                                focusedBrowseShortcut = shortcut
                                            },
                                            cardFocusRequesters =
                                                railFocusRequesters,
                                            onFocusedCard = { cardKey, requester ->
                                                focusedCardRequester = requester
                                                focusedRailCardKey = cardKey
                                                viewModel.lastFocusedRailItemKey =
                                                    cardKey
                                            },
                                            onUpPressed = topRailUpHook(entryIndex),
                                            // Every rail takes the Left hook,
                                            // whatever its position.
                                            onHeadLeftPressed = headLeftHook
                                        )
                                    }
                                    is com.kennyb1201.kbstream.ui.kb.HomeEntry.Collection ->
                                        KBHomeCollectionRail(
                                            collection = e.collection,
                                            onOpenFolder = onOpenKBFolder,
                                            onFolderFocused = { folder: KBFolder ->
                                                userAdjustedFocus = true
                                                focusedFolder = folder
                                                focusedContinueWatchingItem = null
                                                focusedBrowseShortcut = null
                                            },
                                            cardFocusRequesters =
                                                railFocusRequesters,
                                            onFocusedCard = { cardKey, requester ->
                                                focusedCardRequester = requester
                                                focusedRailCardKey = cardKey
                                                viewModel.lastFocusedRailItemKey =
                                                    cardKey
                                            },
                                            onUpPressed = topRailUpHook(entryIndex),
                                            onHeadLeftPressed = headLeftHook
                                        )
                                    is com.kennyb1201.kbstream.ui.kb.HomeEntry.AddonRail -> {
                                        val rail = e.rail

                                        // This rail's prefix in the shared
                                        // card-requester map. The same title can
                                        // sit in two catalog rails (routine), and
                                        // the map is one map for the whole
                                        // screen: keyed on `type:id` alone, the
                                        // second rail's copy overwrote the first
                                        // rail's requester - and a copy that
                                        // scrolled out removed the survivor's
                                        // entry - so a return from Detail could
                                        // land on the wrong rail's copy, or find
                                        // nothing at all. The rail is part of
                                        // the key; the card's focus callback and
                                        // its registration both use it, so the
                                        // remembered key and the restore lookup
                                        // move together.
                                        val catalogCardKeyPrefix =
                                            railCardKeyPrefix(rail)

                                        Column(
                                            modifier = Modifier
                                                .padding(
                                                    start = TvSafeAreaHorizontal,
                                                    top = 0.dp,
                                                    bottom = 0.dp
                                                )
                                                // See keepComposedWhileFocused:
                                                // the row has to outlive the
                                                // column's window while one of
                                                // its cards holds a gliding
                                                // focus.
                                                .then(
                                                    Modifier
                                                        .keepComposedWhileFocused()
                                                )
                                        ) {
                                            SectionTitle(
                                                homeRailTitle(
                                                    // A rename from the home
                                                    // manager (available on a
                                                    // built-in row - the Top
                                                    // Today rows - and on a
                                                    // built catalog) beats the
                                                    // rail's own name.
                                                    catalogName = e.titleOverride
                                                        ?: rail.catalogName,
                                                    addonName = rail.addonName,
                                                    type = rail.type,
                                                    showType = showRailType,
                                                    showAddon = showRailAddon
                                                ),
                                                onHeight = {
                                                    railTitleHeightPx = it.toFloat()
                                                }
                                            )

                                    val railRowState = rememberRailRowListState()
                                    val homeRailKey = rail.addonName + "::" +
                                        rail.catalogId + "::" + rail.type
                                    val homeTail = railPageTails[homeRailKey]

                                    InfiniteRailPageHandler(
                                        listState = railRowState,
                                        itemCount = rail.items.size,
                                        railKey = homeRailKey,
                                        hasMore = viewModel.railHasMore(homeRailKey) &&
                                            homeTail != RailPageTail.FAILED &&
                                            homeTail != RailPageTail.END,
                                        isLoadingMore = homeTail == RailPageTail.LOADING ||
                                            viewModel.railIsLoadingMore(homeRailKey),
                                        pagingKey = rail.items.size,
                                        onLoadMore = viewModel::loadMoreForRail
                                    )

                                    // This rail's own art, read from the flow that
                                    // is filed beside the rails: the derived state
                                    // recomputes on every art publish but only
                                    // notifies when THIS rail's map changed, so the
                                    // other rows (whose maps are the same
                                    // instances) are not invalidated at all.
                                    //
                                    // Hoisted out of the LazyRow's content: that
                                    // lambda is a LazyListScope receiver, not a
                                    // composable one, so `remember` cannot be
                                    // called inside it (it compiles nowhere, and
                                    // the row's own items still read the value).
                                    val railArtKey = remember(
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
                                    val railArt by remember(railArtKey) {
                                        derivedStateOf {
                                            railArtState.value[railArtKey]
                                        }
                                    }

                                    CompositionLocalProvider(
                                        LocalBringIntoViewSpec provides railCardsBringIntoViewSpec
                                    ) {
                                        LazyRow(
                                            state = railRowState,
                                            // Hold Left / Right to glide ALONG
                                            // this rail, with focus left on the
                                            // card it was on (see
                                            // rememberHoldToGlide); a single
                                            // press still steps one card.
                                            modifier = Modifier
                                                .focusGroup()
                                                .then(
                                                rememberHoldToGlide(
                                                    state = railRowState,
                                                    axis = GlideAxis.Horizontal,
                                                    enabled = holdToGlide,
                                                    onGlideActiveChange = {
                                                        glideActive.value = it
                                                    },
                                                    onLanded = { info ->
                                                        val landing =
                                                            glideLandingIndex(info)
                                                        val meta = landing?.let {
                                                            rail.items.getOrNull(it)
                                                        }
                                                        restoreFocus(
                                                            meta?.let {
                                                                railFocusRequesters[
                                                                    catalogCardKeyPrefix +
                                                                        "${it.type}:${it.id}"
                                                                ]
                                                            }
                                                        )
                                                    }
                                                )
                                            ),
                                            contentPadding = PaddingValues(
                                                start = RailHorizontalStartPadding,
                                                end = TvSafeAreaHorizontal,
                                                top = RailTopContentPadding,
                                                bottom = RailBottomContentPadding
                                            ),
                                            horizontalArrangement =
                                                Arrangement.spacedBy(0.dp)
                                        ) {
                                            itemsIndexed(
                                                items = rail.items,
                                                key = { _, meta ->
                                                    "${meta.type}:${meta.id}"
                                                },
                                                // One reuse pool per media type:
                                                // a movie cell and a series cell
                                                // draw different art and caption
                                                // shapes, so sharing a pool made
                                                // the composables swap contents
                                                // on every scroll that crossed a
                                                // boundary.
                                                contentType = { _, meta -> meta.type }
                                            ) { index, meta ->

                                                val requester = remember {
                                                    FocusRequester()
                                                }

                                                // Both badges ask the same
                                                // question of the same card, and
                                                // the key is a pure function of
                                                // (id, type). Compute it once and
                                                // keep it across recompositions
                                                // instead of building
                                                // "movie::tt..." twice per card
                                                // on every republish/step.
                                                val watchedKey =
                                                    remember(meta.id, meta.type) {
                                                        viewModel.watchedKey(
                                                            meta.id,
                                                            meta.type
                                                        )
                                                    }
                                                val watched = watchedKey in watchedKeysState.value

                                                // Eye badge: started but not
                                                // finished. Never shown when the
                                                // completed checkmark resolves.
                                                val watchedPartially =
                                                    !watched &&
                                                    watchedKey in partialWatchedKeysState.value

                                                // Stable per-card handlers: the
                                                // card's identity does not change
                                                // when the rail republishes, so a
                                                // fresh lambda here made every
                                                // visible card non-skippable on
                                                // every publish/focus step. The
                                                // state setters and ViewModel call
                                                // inside are stable; only the
                                                // captured item needs to be the
                                                // key.
                                                val currentOnItemClick =
                                                    rememberUpdatedState(onItemClick)
                                                val currentRail = rememberUpdatedState(rail)
                                                val onCardClick =
                                                    remember(meta) {
                                                        {
                                                            selectHero(meta)
                                                            currentOnItemClick.value(meta)
                                                        }
                                                    }
                                                val onCardLongClick =
                                                    remember(meta, requester) {
                                                        {
                                                            lastPosterFocusRequester = requester
                                                            posterMenu = PosterMenuTarget(
                                                                meta,
                                                                currentRail.value
                                                            )
                                                        }
                                                    }
                                                val onPosterError =
                                                    remember(meta) {
                                                        { throwable: Throwable? ->
                                                            Log.e(
                                                                "HOME_UI",
                                                                "Catalog poster load failed, " +
                                                                    "title=${meta.name}, " +
                                                                    "poster=${meta.poster}",
                                                                throwable
                                                            )
                                                            Unit
                                                        }
                                                    }

                                                // The rail drawn first owns the
                                                // top-bar hook (see the merged-
                                                // order note above).
                                                val railUpHook =
                                                    topRailUpHook(entryIndex)

                                                val cardSize =
                                                    rememberHomeRailCardSize(landscapeCards)
                                                val cardWidth = cardSize.width

                                                // Registered at COMPOSITION, not when a
                                                // card takes focus. Home is disposed while
                                                // its Detail page is open, so on the way
                                                // back this map has to be filled by the
                                                // cards that compose - keyed off the one
                                                // card that happened to take focus first,
                                                // it stayed empty for the whole restore
                                                // window and the remembered place was
                                                // never asked for at all. (The key is
                                                // still remembered on focus, below.)
                                                DisposableEffect(requester) {
                                                    val cardKey =
                                                        catalogCardKeyPrefix +
                                                            "${meta.type}:${meta.id}"
                                                    railFocusRequesters[cardKey] = requester
                                                    onDispose {
                                                        railFocusRequesters.remove(cardKey)
                                                    }
                                                }

                                                val cardHeight = cardSize.height

                                                // The whole chain is remembered
                                                // (perf spec 2026-11-22, item 4
                                                // remainder). It could not be
                                                // before: its first link is the
                                                // hero flight, which used to
                                                // build a fresh shared-element
                                                // node on every pass. Everything
                                                // the lambdas read is read when
                                                // they fire, and a hook is still
                                                // absent when the caller has no
                                                // callback to give it.
                                                // A local function is not a value:
                                                // the trait carries the call.
                                                val currentSelectHero =
                                                    rememberUpdatedState<(MetaPreview) -> Unit> {
                                                        item -> selectHero(item)
                                                    }
                                                val currentRailUpHook =
                                                    rememberUpdatedState(railUpHook)
                                                val currentHeadLeftHook =
                                                    rememberUpdatedState(headLeftHook)
                                                val catalogCardKey =
                                                    catalogCardKeyPrefix +
                                                        "${meta.type}:${meta.id}"
                                                val hero = Modifier
                                                    // Outermost, so the
                                                    // shared bounds are
                                                    // what the flight
                                                    // animates.
                                                    .heroSourceElement(
                                                        meta.type,
                                                        meta.id
                                                    )
                                                val posterModifier = remember(
                                                    hero,
                                                    meta,
                                                    catalogCardKey,
                                                    index,
                                                    requester,
                                                    cardWidth,
                                                    cardHeight,
                                                    railUpHook != null,
                                                    headLeftHook != null
                                                ) {
                                                    Modifier
                                                        .then(hero)
                                                        .offset(y = (-3).dp)
                                                        // Left from the rail's
                                                        // first card is nowhere
                                                        // (see
                                                        // [homeRailHeadLeftEdgeStop]).
                                                        .homeRailHeadLeftEdgeStop(
                                                            index == 0
                                                        )
                                                        .focusRequester(requester)
                                                        .width(cardWidth)
                                                        .height(cardHeight)
                                                        .onFocusChanged { focusState ->
                                                            if (focusState.isFocused) {
                                                                // Remembered past
                                                                // this composable's
                                                                // life too: the card
                                                                // the viewer left Home
                                                                // on is what focus has
                                                                // to land on when they
                                                                // come back from
                                                                // Detail (see
                                                                // HomeViewModel.lastFocusedRailItemKey).
                                                                viewModel
                                                                    .lastFocusedRailItemKey =
                                                                    catalogCardKey
                                                                // The card focus
                                                                // is on (see
                                                                // focusedCardRequester).
                                                                focusedCardRequester =
                                                                    requester
                                                                focusedRailCardKey =
                                                                    catalogCardKey
                                                                currentSelectHero
                                                                    .value(meta)
                                                            }
                                                        }
                                                        .then(
                                                            // Only the rail drawn
                                                            // first consumes D-pad
                                                            // Up (see the
                                                            // merged-order note
                                                            // above).
                                                            Modifier.homeTopRailUpHook(
                                                                requester,
                                                                if (railUpHook == null) {
                                                                    null
                                                                } else {
                                                                    { r ->
                                                                        currentRailUpHook
                                                                            .value
                                                                            ?.invoke(r)
                                                                    }
                                                                }
                                                            )
                                                        )
                                                        // Left from this rail's head
                                                        // card summons the top bar
                                                        // (see
                                                        // [homeRailHeadLeftTopBarHook]).
                                                        .homeRailHeadLeftTopBarHook(
                                                            isHeadCard = index == 0,
                                                            requester = requester,
                                                            openTopBar =
                                                                if (headLeftHook == null) {
                                                                    null
                                                                } else {
                                                                    { r ->
                                                                        currentHeadLeftHook
                                                                            .value
                                                                            ?.invoke(r)
                                                                    }
                                                                }
                                                        )
                                                }

                                                Box(
                                                    modifier = Modifier
                                                        .width(cardWidth)
                                                        .height(
                                                            cardHeight +
                                                                PosterFocusHeadroom
                                                        )
                                                        .padding(
                                                            end = HomeRailGap
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    // Filed art first, then the art
                                                    // the rail itself carries (what a
                                                    // rebuild inherits), so both
                                                    // routes show one picture.
                                                    val art =
                                                        railArt?.get(
                                                            meta.landscapeArtKey()
                                                        ) ?: rail.landscapeArt[
                                                            meta.landscapeArtKey()
                                                        ]

                                                    val railArtPx = rememberRailArtPx(landscapeCards)
                                                    val menuActions = homeCardMenuActions(
                                                        meta = meta,
                                                        watched = watched,
                                                        partiallyWatched = watchedPartially,
                                                        onClick = onCardClick,
                                                        onWatched = {
                                                            if (watched) viewModel.markUnwatched(meta)
                                                            else viewModel.markAsWatched(meta)
                                                        }
                                                    )
                                                    if (landscapeCards) {
                                                        val cardArt = landscapeCardArt(
                                                            paths = overridePaths,
                                                            rawId = meta.id,
                                                            base = art,
                                                            posterUrl = meta.poster,
                                                            addonBackdrop = meta.background
                                                        )
                                                        LandscapeCard(
                                                            requestWidthPx = railArtPx.width,
                                                            requestHeightPx = railArtPx.height,
                                                            cardWidth =
                                                                cardWidth - HomeRailGap,
                                                            backdropUrl = cardArt.backdropUrl,
                                                            logoUrl = cardArt.logoUrl,
                                                            logoOverrideId = meta.id,
                                                            bakedTitle = cardArt.baked,
                                                            fallbackTitle = meta.name,
                                                            contentDescription = meta.name,
                                                            // The panel's pills act on the
                                                            // card's own identity (F6a2).
                                                            spotlightId = meta.id,
                                                            spotlightType = meta.type,
                                                            airDate = meta.releaseInfo,
                                                            isWatched = watched,
                                                            isPartiallyWatched = watchedPartially,
                                                            // A pinned "Top ... Today" row
                                                            // numbers its cards; no other
                                                            // rail has a standing to show.
                                                            rank = landscapeRank(
                                                                rail.ranked,
                                                                index
                                                            ),
                                                            onClick = onCardClick,
                                                            onLongClick = onCardLongClick,
                                                            semanticsActions = menuActions,
                                                            modifier = posterModifier
                                                        )
                                                    } else {
                                                        PosterCard(
                                                            requestWidthPx = railArtPx.width,
                                                            requestHeightPx = railArtPx.height,
                                                            // One choice covers every surface this
                                                            // title's poster appears on.
                                                            posterUrl = imageOverridePosterUrl(
                                                                paths = overridePaths,
                                                                rawId = meta.id,
                                                                fallbackUrl = meta.poster,
                                                                requestWidthPx = railArtPx.width
                                                            ),
                                                            contentDescription = meta.name,
                                                            spotlightId = meta.id,
                                                            spotlightType = meta.type,
                                                            isWatched = watched,
                                                            airDate = meta.releaseInfo,
                                                            isPartiallyWatched = watchedPartially,
                                                            onClick = onCardClick,
                                                            onLongClick = onCardLongClick,
                                                            semanticsActions = menuActions,
                                                            modifier = posterModifier,
                                                            onPosterError = onPosterError
                                                        )
                                                    }
                                                }
                                            }
                                            val tailKey = catalogRailKey(
                                                rail.addonName,
                                                rail.catalogId,
                                                rail.type
                                            )
                                            val tail = railPageTails[tailKey]
                                            if (tail != null) {
                                                item(
                                                    key = "tail:" + tailKey,
                                                    contentType = "rail-tail"
                                                ) {
                                                    RailTailIndicator(
                                                        tail = tail,
                                                        onRetry = {
                                                            viewModel.loadMoreForRail(
                                                                tailKey
                                                            )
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
                        }
                    }

                    // Nothing is appended after the column any more: the
                    // viewer's pinned Library lists are entries IN it (see
                    // KBHomeSlots), so drawing them here as well would draw
                                         // every one of them twice.
                 }
                 }
             }
        }

        // Back dismisses the top bar. Every other overlay on Home (the poster
        // menus) closes on Back because they are their own focus group; the top
        // bar is a plain AnimatedVisibility with no such handling, so a press
        // that opened it deliberately was the one Back press this screen
        // ignored. Enabled only while it is showing, so Back still leaves Home
        // normally the rest of the time.
        BackHandler(enabled = showTopBar) {
            dismissTopBar()
        }

        // Back on the screensaver exits the OVERLAY, and stays on Home. The
        // press is normally consumed by the overlay's own key handler; this is
        // the path for one that arrives through the dispatcher instead, and it
        // is registered after the bar's so it wins while the overlay is up
        // (the bar cannot be open behind it - see screensaverArmed).
        BackHandler(enabled = screensaver.visible) {
            screensaver.dismiss()
        }

        // The bar drops from the top edge, so the motion should say so - and
        // it takes the shell's transition length, gated on the same reduced-
        // motion flag. It was the one ungated animation on this screen: a
        // default-duration fade with no `rememberReducedMotion()` anywhere near
        // it, on the flagship page, for a viewer who had asked the platform to
        // stop animating.
        AnimatedVisibility(
            visible = showTopBar,
            enter = fadeIn(tween(topBarMotionMs)) + slideInVertically(tween(topBarMotionMs)) { -it / 2 },
            exit = fadeOut(tween(topBarMotionMs)) + slideOutVertically(tween(topBarMotionMs)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            TvTopBarScrim {
                TopActionBar(
                    currentDestination = TopBarDestination.HOME,
                    onSearch = onSearch,
                    onOpenGuide = onOpenGuide,
                    onOpenLibrary = onOpenLibrary,
                    onOpenSettings = onOpenSettings,
                    onSwitchProfile = onSwitchProfile,
                    firstActionFocusRequester =
                        topBarFocusRequester,
                    onBarFocusChanged = { topBarHasFocus = it },
                    onDismiss = {
                        dismissTopBar()
                    },
                    onOpenHome = {
                        dismissTopBar()
                    }
                )
            }
        }

        // Long-press menu for Continue Watching cards.
        continueWatchingMenu?.let { menuItem ->
            val cwMenuResources = androidx.compose.ui.platform.LocalResources.current
            // The card's own rule, so the menu cannot disagree with the title the
            // viewer long-pressed: an episode they have not started is listed
            // without its name, and this menu's subtitle was appending it
            // anyway ("S02 · E05 · The Funeral").
            val hidesMenuEpisodeTitle = rememberHidesEpisodeTitle(
                inProgress = menuItem.badge == UpNextBadge.CONTINUE_WATCHING
            )
            // Batch G6: localized hold/drop scope and per-tracker mirror scope.
            val holdDropDescription = stringResource(R.string.history_hold_drop_description)
            val removeDescription =
                stringResource(R.string.history_remove_description_base) +
                    dismissalMirrorScopeSummary(context)?.let { " · $it" }.orEmpty()
            PosterContextMenu(
                title = menuItem.title,
                // The card is a SHOW, not the episode: hiding it takes the
                // show off every screen, so the show's own id and the row's
                // stream key both go in (a card with no parent id still
                // hides itself from Continue Watching).
                //
                // And the keys are the FILTER's own (see upNextHiddenIdentity),
                // so hide and match agree: a title hidden from this card is a
                // title the widened filter recognises on the next frame.
                hideTarget = menuItem.hiddenIdentity(cwShowNames).let { identity ->
                    hideTarget(
                        // Batch G3: never fall back to the episode title when
                        // the show identity has no name; hide by id and let the
                        // manager paint its localized fallback name.
                        identity.title.orEmpty(),
                        identity.mediaType,
                        menuItem.poster,
                        // Minus this device's history row id: the hidden set is
                        // synced, and a row id means nothing on a sibling.
                        identity.ids.filter { it != menuItem.historyRowId }
                    )
                },
                // No "Add to Library" / "Add to list" here: these cards are
                // an in-progress episode, and the library actions belong to
                // the SHOW - they live on the show's own poster menu (the
                // rails) and on its detail page. Repeating them on a card
                // that only offers one episode's resume just cluttered the
                // menu the viewer opens to keep watching.
                subtitle = buildString {
                    // The rail's own rule, so the menu over a card numbers the
                    // episode the way the card under it does - "S2 E5", not
                    // "S02 · E05" - and the phone's menu cannot spell it
                    // differently either (it reads the same rule).
                    val seasonEpisode = upNextEpisodeLabel(
                        menuItem.season,
                        menuItem.episode
                    ).orEmpty()
                    if (seasonEpisode.isNotBlank()) {
                        append(seasonEpisode)
                    }
                    if (!hidesMenuEpisodeTitle) {
                        menuItem.episodeTitle
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { episodeName ->
                                if (isNotEmpty()) append(" · ")
                                append(episodeName)
                            }
                    }
                }.ifBlank { null },
                actions = listOf(
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.action_open_detail_page)
                    ) {
                        val selectedItem = menuItem
                        continueWatchingMenu = null
                        openUpNext(
                            selectedItem,
                            openDetailsOnly = true
                        )
                    },
                    PosterContextAction(
                        menuId = PosterMenuActionId.PLAY_MANUALLY,
                        label = stringResource(R.string.detail_play_manually),
                        description = if (menuItem.startPositionMs > 0L) {
                            stringResource(R.string.library_open_the_streams_picker_still_resumes_at)
                        } else {
                            stringResource(R.string.library_open_the_streams_picker)
                        }
                    ) {
                        val selectedItem = menuItem
                        continueWatchingMenu = null
                        openUpNext(
                            selectedItem,
                            openInStreamsScreen = true,
                            startAtBeginning = false
                        )
                    },
                    PosterContextAction(
                        menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                        label = stringResource(R.string.detail_play_from_beginning),
                        description = stringResource(R.string.library_start_over_from_the_beginning)
                    ) {
                        val selectedItem = menuItem
                        continueWatchingMenu = null
                        openUpNext(
                            selectedItem,
                            startAtBeginning = true
                        )
                    },
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = false,
                            mediaType = if (upNextWatchedTarget(menuItem) is UpNextWatchedTarget.Episode) "movie" else upNextMediaType(menuItem.parentType)
                        ),
                        description = if (
                            upNextWatchedTarget(menuItem) is
                                UpNextWatchedTarget.Episode
                        ) {
                            stringResource(R.string.library_mark_this_episode_watched_and_move_past)
                        } else {
                            stringResource(R.string.library_mark_this_title_watched)
                        }
                    ) {
                        val selectedItem = menuItem
                        continueWatchingMenu = null
                        viewModel.markContinueWatchingAsWatched(
                            selectedItem
                        )
                        if (viewModel.hasPendingCwUndo()) {
                            cwMenuFeedback.show(
                                text = cwMenuResources.getString(
                                    R.string.history_undo_marked,
                                    selectedItem.showTitle ?: selectedItem.title
                                ),
                                actionLabel = cwMenuResources.getString(R.string.app_undo),
                                onAction = { viewModel.undoLastCwAction() }
                            )
                        }
                        // NOT the card's requester: this action deletes the row
                        // it points at, and a request against a detached node
                        // returns false (discarded) and leaves the D-pad with
                        // nothing. The rail lands on its new head instead, with
                        // a verified request of its own.
                        continueWatchingLandOnHeadSignal++
                    },
                    PosterContextAction(
                        // Names the ROW it takes the card off, so it cannot be
                        // confused with the shared menu's "Hide everywhere"
                        // directly below it: the two verbs used to be swapped
                        // between label and description, and a viewer aiming
                        // for "off this rail" could not tell which row did it.
                        label = stringResource(R.string.library_remove_from_continue_watching),
                        description = removeDescription,
                        isDestructive = true
                    ) {
                        val selectedItem = menuItem
                        continueWatchingMenu = null
                        viewModel.removeFromContinueWatching(
                            selectedItem
                        )
                        if (viewModel.hasPendingCwUndo()) {
                            cwMenuFeedback.show(
                                text = cwMenuResources.getString(
                                    R.string.history_undo_removed,
                                    selectedItem.showTitle ?: selectedItem.title
                                ),
                                actionLabel = cwMenuResources.getString(R.string.app_undo),
                                onAction = { viewModel.undoLastCwAction() }
                            )
                        }
                        // Same as "Mark as Watched" above: the row this card
                        // named is going, so the rail's new head is the landing
                        // - a request against the deleted card lands nowhere.
                        continueWatchingLandOnHeadSignal++
                    }
                ) + if (
                    com.kennyb1201.kbstream.data.library.LibraryMirror.simklConnected(context)
                ) buildList {
                    if (upNextMediaType(menuItem.parentType) != "movie") {
                        add(
                            PosterContextAction(
                                label = stringResource(R.string.library_put_on_hold),
                                description = holdDropDescription
                            ) {
                                val selectedItem = menuItem
                                continueWatchingMenu = null
                                viewModel.setContinueWatchingStatus(
                                    selectedItem,
                                    com.kennyb1201.kbstream.data.simkl.SimklStatusRules.HOLD
                                )
                                if (viewModel.hasPendingCwUndo()) {
                                    cwMenuFeedback.show(
                                        text = cwMenuResources.getString(
                                            R.string.history_undo_held,
                                            selectedItem.showTitle ?: selectedItem.title
                                        ),
                                        actionLabel = cwMenuResources.getString(R.string.app_undo),
                                        onAction = { viewModel.undoLastCwAction() }
                                    )
                                }
                                continueWatchingLandOnHeadSignal++
                            }
                        )
                    }
                    add(
                        PosterContextAction(
                            label = if (upNextMediaType(menuItem.parentType) == "movie") {
                                stringResource(R.string.library_drop_movie)
                            } else {
                                stringResource(R.string.library_drop_show)
                            },
                            description = holdDropDescription
                        ) {
                            val selectedItem = menuItem
                            continueWatchingMenu = null
                            viewModel.setContinueWatchingStatus(
                                selectedItem,
                                com.kennyb1201.kbstream.data.simkl.SimklStatusRules.DROPPED
                            )
                            if (viewModel.hasPendingCwUndo()) {
                                cwMenuFeedback.show(
                                    text = cwMenuResources.getString(
                                        R.string.history_undo_dropped,
                                        selectedItem.showTitle ?: selectedItem.title
                                    ),
                                    actionLabel = cwMenuResources.getString(R.string.app_undo),
                                    onAction = { viewModel.undoLastCwAction() }
                                )
                            }
                            continueWatchingLandOnHeadSignal++
                        }
                    )
                } else emptyList(),
                onDismiss = {
                    dismissContinueWatchingMenu()
                }
            )
        }

        // Long-press menu for Upcoming Schedule cards. Two rows - open the
        // title, or take it off every screen - because an upcoming episode has
        // nothing to play, so the Continue Watching menu's in-progress rows do
        // not apply.
        upcomingMenu?.let { episode ->
            val upcomingHero = UpNextItem(
                id = episode.id,
                title = episode.title,
                poster = episode.poster,
                badge = UpNextBadge.NEXT_UP,
                backdrop = episode.backdrop,
                parentId = episode.parentId,
                parentType = episode.parentType,
                airDateLabel = episode.airDateLabel,
                airDateFull = episode.airDateFull,
                airDateKind = episode.airDateKind,
                airDateIso = episode.airDateIso.takeIf { it.isNotBlank() },
                isWatched = episode.isWatched,
                isPartiallyWatched = episode.isPartiallyWatched,
                isFinale = episode.isFinale,
                season = episode.season,
                episode = episode.episode,
                episodeTitle = episode.episodeTitle
            )
            PosterContextMenu(
                title = episode.title,
                // The card is a SHOW: the show's own id and the row's stream
                // key both go in, so Hide takes it off Continue Watching and
                // the Upcoming row together (a card with no parent id still
                // hides itself).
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
                        openUpNext(upcomingHero, openDetailsOnly = true)
                    }
                ),
                onBeforeHide = {
                    // Batch C5: the card is about to leave the screen. Land on
                    // the successor row (same index, or the previous row when
                    // the last card was hidden), not the rail head.
                    val hiddenIndex = upcomingSchedule.indexOfFirst {
                        it.id == episode.id
                    }
                    val nextIndex = if (hiddenIndex < 0) {
                        0
                    } else if (hiddenIndex >= upcomingSchedule.lastIndex) {
                        (hiddenIndex - 1).coerceAtLeast(0)
                    } else {
                        hiddenIndex
                    }
                    upcomingLandOnSuccessorIndex = nextIndex
                    upcomingLandOnSuccessorSignal++
                },
                onDismiss = {
                    dismissUpcomingMenu()
                }
            )
        }

        // Long-press menu for regular poster rails (movies/series catalogs).
        posterMenu?.let { target ->
            // Same key the rail badge uses, so the toggle always matches what
            // the poster currently shows: "Mark as Unwatched" when the badge
            // is visible, "Mark as Watched" otherwise.
            val isWatched =
                viewModel.watchedKey(
                    target.meta.id,
                    target.meta.type
                ) in watchedKeysState.value

            // The id the rail card actually carries: TMDB rails use
            // "tmdb:123", add-on catalogs use "tt12345". Splitting it keys
            // the badge and the add off the same id, so a title saved from
            // an add-on rail still shows "In Library ✓" here.
            val railIds = LibraryIds.split(target.meta.id)

            // Exactly one grid door when the menu was opened from a rail that
            // has one: a pinned list browses its list, a catalog browses its
            // catalog, and Top Picks (neither) omits the row altogether.
            val openInGridAction =
                when {
                    target.pinnedRail != null ->
                        PosterContextAction(
                            label = stringResource(R.string.library_open_in_grid),
                            description = stringResource(R.string.library_browse_this_whole_list_as_a_poster)
                        ) {
                            posterMenu = null
                            target.pinnedRail?.let(onOpenPinnedListGrid)
                        }
                    target.rail != null ->
                        PosterContextAction(
                            label = stringResource(R.string.library_open_in_grid),
                            description = stringResource(R.string.library_browse_this_whole_catalog_as_a_poster)
                        ) {
                            posterMenu = null
                            target.rail?.let(onOpenCatalogGrid)
                        }
                    else -> null
                }

            PosterContextMenu(
                title = target.meta.name,
                // The same id pair the poster's own "In Library ✓" badge is
                // read from, now handed to the shared rows: the add and the
                // badge can no longer disagree about which title this is.
                libraryTarget = LibraryAddTarget(
                    mediaType = target.meta.type,
                    imdbId = railIds.imdbId,
                    tmdbId = railIds.tmdbId,
                    title = target.meta.name,
                    year = target.meta.yearOrNull,
                    posterUrl = target.meta.poster
                ),
                hideTarget = hideTarget(
                    target.meta.name,
                    target.meta.type,
                    target.meta.poster,
                    listOf(
                        target.meta.id,
                        railIds.imdbId,
                        railIds.tmdbId?.toString()
                    ),
                    year = target.meta.yearOrNull
                ),
                actions = listOfNotNull(
                    openInGridAction,
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.action_open_detail_page)
                    ) {
                        posterMenu = null
                        selectHero(target.meta)
                        onItemClick(target.meta)
                    },
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = isWatched,
                            mediaType = target.meta.type
                        ),
                        description = watchedMenuDescription(
                            isWatched = isWatched,
                            mediaType = target.meta.type
                        )
                    ) {
                        posterMenu = null
                        if (isWatched) {
                            viewModel.markUnwatched(target.meta)
                        } else {
                            viewModel.markAsWatched(target.meta)
                        }
                        restoreFocus(lastPosterFocusRequester)
                    }
                ),
                onDismiss = {
                    dismissPosterMenu()
                }
            )
        }

        // Long-press menu for a tile on a Browse rail: how a chip mirrored to
        // Home is taken off it again. The other half of this lives on the chip
        // itself in Search ("Add to Home"), and both go through the same pref
        // blob, so the two can never disagree about which chips are on Home.
        browseShortcutMenu?.let { shortcut ->
            // The rail the chip sits in, so the action says WHERE it leaves
            // from: chips are grouped by kind (genres and tags together,
            // services and networks together, ...).
            val railTitle =
                com.kennyb1201.kbstream.data.kb.browseShortcutRail(shortcut.categoryKey)
                    ?.title
                    ?: "Browse"
            PosterContextMenu(
                title = shortcut.name,
                subtitle = stringResource(R.string.library_browse_chip),
                actions = listOf(
                    PosterContextAction(
                        label = stringResource(R.string.library_remove_from_home),
                        description = stringResource(
                            R.string.home_take_chip_off_rail,
                            railTitle
                        ),
                        isDestructive = true
                    ) {
                        removeShortcutFromHome(shortcut)
                    }
                ),
                onDismiss = {
                    dismissBrowseShortcutMenu()
                }
            )
        }

        // Spotlight's expanding card, over the rails and their menus (the
        // screensaver below still covers it). Nothing in the rail moves while it
        // is up: the panel is drawn at the focused card's own bounds.
        if (spotlightActive) {
            SpotlightPreviewHost(
                tracker = spotlightTracker,
                expandDelayMs = spotlightExpandMs,
                meta = heroMetaState.value,
                metaLoading = heroMetaState.value == null && !heroMetaFailedState.value,
                metaFailed = heroMetaFailedState.value,
                // Whose backdrop the picture is, and the picture (F1). The
                // panel gates on the key itself; a backdrop resolved for a
                // title the panel is not showing is not handed over at all.
                settledTitleKey = heroSettledKeyState.value,
                settledBackdropUrl = heroBackdropPictureState.value,
                // The settled title's season/episode counts (spec 2026-11-15):
                // words off the same hero detail the backdrop comes from, so the
                // panel's line gains them for a series and is untouched for a
                // movie. The host gates them on the settle key; nothing is
                // fetched here and nothing waits.
                settledSeasonEpisodeCount = heroTmdbDetailState.value?.let { detail ->
                    val seasons = detail.displaySeasonCount()?.let { count ->
                        pluralStringResource(R.plurals.hero_seasons_count, count, count)
                    }
                    val episodes = detail.displayEpisodeCount()?.let { count ->
                        pluralStringResource(R.plurals.hero_episodes_count, count, count)
                    }
                    listOfNotNull(seasons, episodes)
                        .takeIf { it.isNotEmpty() }
                        ?.joinToString(stringResource(R.string.home_copy))
                },
                // Same resolved hero detail as the counts: no new fetch, and
                // the host gates these on the settle key like the backdrop.
                settledYearRange = heroTmdbDetailState.value
                    ?.yearRangeFor(heroMetaState.value?.type),
                settledStatusLabel = localizedHomeStatus(
                    heroTmdbDetailState.value?.statusLabelFor(heroMetaState.value?.type)
                ),
                settledCertification = heroTmdbDetailState.value?.certification(
                    heroMetaState.value?.type == "movie"
                ),
                // The settled title's TMDB English wordmark (spec 2026-11-15): the
                // same null the hero draws its plain title on, so the panel's
                // fallback and the hero's agree by construction. The hero's own
                // logo state, not a second resolve.
                settledLogoUrl = heroLogoUrlState.value,
                trailerKey = heroTrailerKeyState.value,
                // The card's trailer resolves with the title's own ids, so the
                // ladder's IMDb leg can fire on a YouTube death (F5). The focus
                // itself is read inside the host (F4, round three): reading it
                // here recomposed Home's body on every D-pad step.
                focusedItemState = focusedItemState,
                tmdbId = heroTmdbDetailState.value?.id,
                trailerMode = spotlightTrailerPrefMode,
                trailerMuted = spotlightTrailerMuted,
                heroTrailerAutoplay = spotlightTrailerAutoplay,
                trailerDelayMs = spotlightTrailerDelayMs,
                // A long-press menu is the viewer's explicit request: no panel
                // opens over it, and one already up collapses first (F6).
                menuOpen = posterMenu != null || browseShortcutMenu != null,
                onTrailerPlayingChange = { playing ->
                    spotlightPanelTrailerPlaying = playing
                },
                onExpandedChange = { spotlightCardExpanded = it }
            )
        }

        // The screensaver is drawn LAST, over every rail and overlay Home has:
        // it is the whole screen for as long as it is up. It is a composable of
        // this screen, not a route, so nothing about the back stack, the rails'
        // focus chains or the tray changes while it shows.
        if (screensaver.visible && screensaver.slides.isNotEmpty()) {
            HomeScreensaver(
                slides = screensaver.slides,
                // The genre comes from the hero resolve that has ALREADY
                // happened for this title, never from a new fetch: a slide the
                // focus never reached shows its logo alone.
                genreOf = { meta -> viewModel.resolvedHeroGenre(meta.id, meta.type) },
                // A slide the warm pass did not reach asks for its genre as it
                // is drawn, so a label can appear mid-slide rather than at its
                // next cycle.
                onMissingGenre = { meta -> viewModel.requestScreensaverGenre(meta) },
                onExit = { screensaver.dismiss() }
            )
        }

    }
}

/**
 * The rails' idle pre-composition window (spec 2026-11-16, scrolling round three
 * F5).
 *
 * The rule itself lives in [IdleListCacheWindow], shared with the poster grids
 * and Detail's rows (dig four found no beyond-bounds window anywhere outside
 * Home); this name is kept because the rails are where it was first proven and
 * the F5 contract pins it.
 */


/**
 * Spotlight's top-of-screen tint, scoped to its own focus read (spec 2026-11-16,
 * scrolling round three F4).
 *
 * The gradient is tinted from the focused card's already-loaded art; reading
 * that focus at Home's body level made every D-pad step recompose the whole
 * screen - every rail, the top bar and the tray - to repaint a 280dp strip.
 * Read in here, only this strip and its crossfade are invalidated.
 */
@Composable
private fun SpotlightTopTint(
    railListState: LazyListState,
    focusedItemState: State<MetaPreview?>
) {
    // Its own executions, counted for the same reason the read is scoped here:
    // this is the composable a focus step is allowed to invalidate.
    ComposeChurn.note("spotlight.tint")
    // Only once the billboard has scrolled away (spec B2).
    val heroScrolledAway by remember {
        derivedStateOf {
            railListState.layoutInfo.visibleItemsInfo
                .none { info -> info.key == SPOTLIGHT_HERO_ITEM_KEY }
        }
    }
    val spotlightTint = rememberArtworkTintState(
        focusedItemState.value?.background ?: focusedItemState.value?.poster
    )
    ArtworkTintGradient(
        tint = spotlightTint.tint,
        // F3: release the previous card's colour once this card's art has landed
        // and answered "no colour", instead of wearing it for the whole visit.
        resolved = spotlightTint.resolved,
        visible = heroScrolledAway,
        // A top strip, not a full-screen wash (B4).
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
    )
}

/**
 * Drives Spotlight's hero META resolve for the focused card (spec 2026-11-16,
 * scrolling round three F4).
 *
 * The dwell is unchanged - the host's 150 ms debounce plus this 150 ms - a held
 * D-pad still collapses onto the card the viewer settles on. What changed is
 * where the focus is read: in here, so a walk step no longer recomposes Home's
 * body (and with it every rail) just to schedule the next resolve.
 */
@Composable
private fun SpotlightHeroFocusDriver(
    focusedItemState: State<MetaPreview?>,
    onResolve: (MetaPreview) -> Unit
) {
    val focused = focusedItemState.value
    LaunchedEffect(focused?.id) {
        if (focused != null) {
            delay(HERO_RESOLVE_DEBOUNCE_MS)
            onResolve(focused)
        }
    }
}

/**
 * Map rails while keeping the SAME list instance when no rail changed.
 *
 * `mapNotNull` always allocates a new list, and the downstream `remember(rails)`
 * derivations (merged entries, the rail column) key on that identity - so even
 * a no-op filter pass invalidated them. Returning `this` when every rail maps
 * to itself is what lets a republish that changed one rail leave every other
 * rail's derived work alone.
 */
private inline fun List<Rail>.mapRailsPreservingIdentity(
    transform: (Rail) -> Rail?
): List<Rail> {
    var mapped: ArrayList<Rail>? = null
    forEachIndexed { index, rail ->
        val next = transform(rail)
        if (next !== rail) {
            val out = mapped ?: ArrayList<Rail>(size).also { it.addAll(subList(0, index)) }
            mapped = out
            if (next != null) out.add(next)
        } else {
            mapped?.add(rail)
        }
    }
    return mapped ?: this
}

/**
 * Drop items from a rail without paying for a new [Rail] when nothing is
 * dropped.
 *
 * Home filters its rails twice on every publish (hidden titles, then
 * hide-watched). `filterNot` + `copy` allocated a new list and a new Rail for
 * every rail even when the predicate removed nothing, so one rails republish
 * invalidated every visible row all the way down. This keeps the SAME rail
 * instance when the pass is a no-op, and only builds a replacement list once a
 * rail actually loses its first item.
 *
 * Returns null when every item is dropped, which is how Home removes a rail the
 * viewer emptied instead of leaving a gap.
 */
private fun Rail.withoutItems(drop: (MetaPreview) -> Boolean): Rail? {
    var kept: ArrayList<MetaPreview>? = null
    items.forEachIndexed { index, item ->
        if (drop(item)) {
            if (kept == null) {
                val visible = ArrayList<MetaPreview>(items.size)
                visible.addAll(items.subList(0, index))
                kept = visible
            }
        } else {
            kept?.add(item)
        }
    }
    val visible = kept ?: return this
    return if (visible.isEmpty()) null else copy(items = visible)
}

/**
 * Target for the long-press menu on a regular poster rail card. Carries the
 * owning rail so "Open in Grid" can browse the whole catalog.
 */
private data class PosterMenuTarget(
    val meta: MetaPreview,
    val rail: Rail? = null,
    val pinnedRail: LibraryHomeRailUi? = null
)

/**
 * Invisible card-sized sentinel that lives at the end of a rail's LazyRow.
 * When the user scrolls far enough that this slot becomes the last visible
 * item in the rail column, it requests the rail's next catalog page from
 * the ViewModel (infinite scroll). Purely invisible — no visual footprint.
 */
/**
 * Infinite scroll for Home rails — same pattern as the genres screen
 * (InfiniteTagRailHandler): when the user scrolls within [threshold] items
 * of the rail's end, ask the ViewModel for the catalog's next page. Keys
 * off the rail's live item count so each append re-arms the check.
 */
@Composable
private fun InfiniteRailPageHandler(
    listState: LazyListState,
    itemCount: Int,
    railKey: String?,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    pagingKey: Any?,
    onLoadMore: (String) -> Unit
) {
    InfiniteScrollEffect(
        listState = listState,
        itemCount = itemCount,
        hasMore = hasMore,
        isLoadingMore = isLoadingMore,
        pagingKey = pagingKey,
        onLoadMore = { railKey?.let(onLoadMore) }
    )
}
