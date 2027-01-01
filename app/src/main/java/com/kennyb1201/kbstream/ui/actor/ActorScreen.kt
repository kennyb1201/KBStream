package com.kennyb1201.kbstream.ui.actor

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.ui.home.HomeScreensaver
import com.kennyb1201.kbstream.ui.screensaver.browseScreensaverPool
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import com.kennyb1201.kbstream.ui.screensaver.screensaverBrowseSlides
import com.kennyb1201.kbstream.ui.screensaver.screensaverTitleType
import com.kennyb1201.kbstream.ui.screensaver.screensaverWarmBrowseTitles
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.metaLine
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.ui.components.KBSkeletonRailStack
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import com.kennyb1201.kbstream.ui.components.KBSpinner
import com.kennyb1201.kbstream.ui.components.kbHeading
import com.kennyb1201.kbstream.ui.components.RailCardLandingSpec
import com.kennyb1201.kbstream.ui.mobile.ActorScreenMobile
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.rememberSettledGlow
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.GlobalLandscapeArtCache
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.library.LibraryFilterChip
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PlayFromBeginningSelection
import com.kennyb1201.kbstream.ui.components.isSeriesType
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_DELAY_MS
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_STEPS
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_WAIT_MS
import com.kennyb1201.kbstream.ui.browse.BrowseReturnDecision
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.browseReturnDecision
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.glideLandingIndex
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import com.kennyb1201.kbstream.ui.browse.revealBrowseReturnRail
import com.kennyb1201.kbstream.ui.search.successorIndexAfter
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBScreenEdge
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The rail keys of the three filmography rails, and of the outer items that
 * hold them: [revealBrowseReturnRail] looks for a rail by the key its OUTER
 * item carries, and the per-rail filter matches the same value (see
 * [BrowseReturnFocus]).
 */
internal const val ACTOR_MOVIES_RAIL = "moviesrow"
internal const val ACTOR_TV_RAIL = "tvrow"
internal const val ACTOR_CREW_RAIL = "crewrow"

/**
 * Why the Actor page was opened (Actor B4): a director/writer credit carries
 * CREW so the page lands on the DIRECTING & WRITING rail at that work; cast
 * and panel-person entries keep their existing landing.
 */
enum class ActorEntryRole {
    CAST,
    CREW
}

/**
 * How many credits a rail warms before it is ever scrolled.
 *
 * One television screenful. More would spend TMDB requests on cards the viewer
 * may never reach; fewer would leave the first swipe still resolving.
 */
internal const val ACTOR_ART_PREWARM_COUNT = 12

/**
 * The Actor page's own key, the only place it is spelled out (see
 * [BrowseReturnFocus]). One page per person: two actors' filmographies must not
 * read each other's record.
 */
internal fun actorBrowseScreenKey(actorId: Int): String = "actor:$actorId"

/**
 * The room a focused poster's caption row needs under it.
 *
 * The focused node a rail reports to the page's list is the POSTER, not the
 * card: the title, year and rating are drawn in a [PosterCaptions] column below
 * it, so a landing that leaves only [KBFocusRowInset] under the poster puts a
 * row the viewer has switched on below the fold. That is the field report -
 * "scroll down and the date, title and rating are gone" - and it is arithmetic,
 * not a guess: this is the height of the caption block at its tallest (one title
 * line plus the year/rating line, with the 5dp gap the card draws).
 */
private val ActorCaptionRoom = 44.dp

/**
 * The caption room at the current font scale: title and meta lines grow with
 * system font scale, so a fixed 44dp sliver half-clips the second line at 1.3.
 */
internal fun actorCaptionRoom(fontScale: Float): Dp =
    ActorCaptionRoom * fontScale.coerceAtLeast(1f)

/**
 * The gap the biography's "View more" pill keeps under the paragraph.
 *
 * Named because it is part of the pill's focused-treatment room rather than a
 * separate margin (see the pill's modifier): the room the ring needs above the
 * pill includes this gap, so the offset that cancels the room is the room LESS
 * this - and the pill is drawn where it always was, 8dp under the text.
 */
private val ActorPillGap = 8.dp

/**
 * Focus scrolling for the page's own VERTICAL list - the bio and the rows under
 * it - which is a different question from where a tile comes to rest in a rail.
 *
 * A rail's landing used to be a line: pull the focused card to 30% of the row on
 * every press. That is motion the press did not ask for when the card was
 * already on screen, and it is the wrong rule for the page, which used to get
 * the same spec on the whole screen - so every focus inside the vertical list
 * was DRAGGED to 30% of the viewport, whether or not it was already on screen.
 * The field report is
 * that arithmetic: opening a person moved focus to the first filmography card
 * (about 370dp down), the spec scrolled the list by the difference between that
 * and 30% of the viewport, and the biography - the thing the page opens on - was
 * pushed off the top, so the viewer had to scroll UP to read it; focusing
 * "View more" then re-applied the same line and cut the bio's first lines off
 * at the list's own top edge.
 *
 * This is the rule the app already uses for vertical lists (see
 * `KBFocusRowInset` and the sports hub's own spec): keep that inset of room
 * between the focused row and the edge of the viewport, scroll only as far as it
 * takes to clear it, and answer ZERO when the row is already comfortably inside
 * it. A page at rest therefore stays at rest, and the bio stays where the viewer
 * arrived.
 *
 * `internal`, because the two answers that matter here - a visible row asks for
 * no scroll, and an off-screen one lands on the margin rather than flush - are
 * arithmetic a contract test asserts exactly, with no device and no D-pad.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class ActorListBringIntoViewSpec(
    private val insetPx: Float,
    /**
     * Whether this surface may answer a landing at all right now.
     *
     * The biography's "View more" toggle owns the list's scroll while it is
     * focused and collapsed (see the toggle's own comment): it snaps the bio's
     * item to the viewport's top, because the paragraph is what the viewer came
     * up to read. Two landings asking different questions in the same frame - the
     * focus system's and the snap - is what left that pill clipped at the bottom
     * edge, so while one of them owns the move the other answers zero.
     *
     * A lambda rather than a value because the answer changes without the spec
     * being rebuilt: it is page state, and the spec is remembered for the
     * density.
     */
    private val canLand: () -> Boolean = { true },
    /**
     * The focus glow's radius, in pixels - the part of the cue tv-material3 draws
     * OUTSIDE the focused node's layout rectangle ([KBFocusGlowSmall] at the
     * caller's density). Zero for a surface whose nodes draw no glow.
     *
     * The focused 2dp ring is drawn on the surface's own edge, so the only part
     * of it past the layout rect is its outer half-dp: that is inside this reach,
     * which is why the reach is the glow and not glow-plus-ring.
     *
     * The rect this spec is handed is the focused node's LAYOUT rect, and the
     * treatment is painted past it: a landing computed from the rect alone parks
     * the drawn ring under the container's clip and answers "already visible" to
     * the node that is visibly cut. That is the second half of the biography
     * pill's report - see the class note, and the hub's landing
     * (`SportsCardBringIntoViewSpec`) for the same repair one screen over.
     */
    private val glowPx: Float = 0f,
    /**
     * The scale a node in this container grows to on focus ([KBFocusChip] for a
     * chip-shaped control, 1f for one that does not grow).
     *
     * tv-material 1.1.0 applies it through `graphicsLayer` with `transformOrigin`
     * left at its default, the CENTRE, so the growth is split evenly and each
     * edge moves out by half of it. A version that pivoted at an edge would put
     * the whole growth on one side and this half would have to become the full
     * amount for that side.
     */
    private val focusedScale: Float = 1f,
) : BringIntoViewSpec {

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float
    ): Float {
        if (!canLand()) return 0f
        // A margin can never eat the viewport: a row taller than the room two
        // margins leave still lands on the nearest edge rather than being
        // scrolled somewhere it could not be seen at all.
        val margin = insetPx.coerceAtMost(containerSize / 3f)
        // The rect arrives as the focused node's leading edge and its extent - the
        // LAYOUT rect. What the viewer sees, and what the list clips, is that rect
        // scaled about its centre plus the glow painted past it, so both edges are
        // expanded by the overhang before anything is decided. Measuring the layout
        // rect was the pill's report: a node whose layout rect cleared the room
        // still had its grown ring under the clip, the landing asked for nothing,
        // and the control that was visibly cut re-requested on every pass.
        val overhangPx = glowPx + (focusedScale - 1f) * abs(size) / 2f
        val drawnOffset = offset - overhangPx
        val trailingEdge = offset + abs(size) + overhangPx
        // Already inside the viewport AND clearing the bottom margin: there is no
        // landing to make. This is the answer the page was missing, and it is
        // also what keeps a row that merely remeasured from being nudged by its
        // own re-request.
        //
        // The margin is part of "already inside", and leaving it out of this
        // line was the caption-clipping fault: a landscape poster is ~118dp tall
        // and lands fully inside the viewport in its bottom-hugging position, so
        // the early return fired for a row whose title/year/rating sat below the
        // fold - and only on the way DOWN into the rail, which is exactly the
        // asymmetry that was reported. A poster that clears the line still asks
        // for nothing.
        if (drawnOffset >= 0f && trailingEdge <= containerSize - margin) return 0f
        return when {
            // Past the bottom margin: scroll forward just far enough to clear it.
            trailingEdge > containerSize - margin -> trailingEdge - (containerSize - margin)
            // Above the top one: back off by the same amount.
            drawnOffset < margin -> drawnOffset - margin
            // Already clear of both: no scroll at all.
            else -> 0f
        }
    }
}

/**
 * Whether the viewer has hidden this credit.
 *
 * Read the way every other browser rail reads it (see [HiddenTitles.hides]):
 * the IMDB id the ViewModel resolved for it, its TMDB id, or the
 * title-and-year spelling a surface with no ids writes. Without the IMDB half a
 * title hidden from Home or the Library - where that id is what is recorded -
 * stayed on the person's filmography.
 */
private fun creditHidden(
    credit: TmdbPersonCredit,
    normalizedType: String,
    hidden: Set<String>,
    resolvedCreditIds: Map<String, String?>,
    viewModel: ActorViewModel
): Boolean = HiddenTitles.hides(
    hidden,
    normalizedType,
    credit.title ?: credit.name,
    (credit.releaseDate ?: credit.firstAirDate)?.take(4)?.toIntOrNull(),
    credit.id.toString(),
    resolvedCreditIds[viewModel.creditLookupKey(credit.id, normalizedType)]
)

/**
 * The active only-show-language filter, re-read when this page resumes so a
 * toggle changed in Settings while Actor sat in the back stack re-derives the
 * filmography on return without a refetch (Actor Batch C3).
 */
@Composable
internal fun rememberActorOnlyShowLanguage(localeTick: Long): String? {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return remember(localeTick, resumeTick) { AppLanguage.browseFilter(context) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ActorScreen(
    actorId: Int,
    // The phone's header arrow. The TV page draws no back control (the remote
    // is the way out), so this only reaches ActorScreenMobile.
    onBack: () -> Unit,
    onNavigateDetail: (String, String) -> Unit,
    entryRole: ActorEntryRole = ActorEntryRole.CAST,
    entryCreditKey: String? = null,
    // Built by the graph (spec 2026-11-22, item 3, F2), with the repository the
    // legacy accessor owns inside it - the TV page below receives the same one.
    viewModel: ActorViewModel = hiltViewModel()
) {
    // The phone entry: the same ViewModel, filmography sorting, hidden-title
    // filter and credit actions, laid out for touch. One branch; the TV page
    // below is unchanged (see ActorScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        ActorScreenMobile(
            actorId = actorId,
            onBack = onBack,
            onNavigateDetail = onNavigateDetail,
            entryRole = entryRole,
            entryCreditKey = entryCreditKey,
            viewModel = viewModel
        )
        return
    }

    val scope = rememberCoroutineScope()
    val activeProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val localeTick by AppLanguage.localeArrivals.collectAsStateWithLifecycle()
    val loadIdentity by viewModel.loadIdentity.collectAsStateWithLifecycle()
    val expectedLoadIdentity = remember(
        actorId,
        activeProfile?.id,
        activeProfile?.kidsMaxAge,
        localeTick
    ) {
        viewModel.currentLoadIdentity(actorId)
    }
    val identityMatches = loadIdentity == expectedLoadIdentity
    val storedPerson by viewModel.person.collectAsStateWithLifecycle()
    val storedResolvedCreditIds by viewModel.resolvedCreditIds.collectAsStateWithLifecycle()
    val storedWatchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    val storedPartialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val storedIsLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val storedError by viewModel.error.collectAsStateWithLifecycle()
    val storedTopWorkBackdropUrl by viewModel.topWorkBackdropUrl.collectAsStateWithLifecycle()
    val storedTopWorkCredit by viewModel.topWorkCredit.collectAsStateWithLifecycle()
    val storedCertificationTimedOut by viewModel.certificationTimedOut.collectAsStateWithLifecycle()
    val storedHeaderBackdropUrl by viewModel.headerBackdropUrl.collectAsStateWithLifecycle()
    val storedHeaderBackdropKey by viewModel.headerBackdropCreditKey.collectAsStateWithLifecycle()
    val person = storedPerson.takeIf { identityMatches }
    val resolvedCreditIds = storedResolvedCreditIds.takeIf { identityMatches } ?: emptyMap()
    val watchedKeys = storedWatchedKeys.takeIf { identityMatches } ?: emptySet()
    val partialWatchedKeys = storedPartialWatchedKeys.takeIf { identityMatches } ?: emptySet()
    val isLoading = !identityMatches || storedIsLoading
    val error = storedError.takeIf { identityMatches }
    val topWorkBackdropUrl = storedTopWorkBackdropUrl.takeIf { identityMatches }
    val topWorkCredit = storedTopWorkCredit.takeIf { identityMatches }
    val certificationTimedOut = storedCertificationTimedOut.takeIf { identityMatches } == true
    val headerBackdropUrl = storedHeaderBackdropUrl.takeIf { identityMatches }
    val headerBackdropKey = storedHeaderBackdropKey.takeIf { identityMatches }
    val onlyShowLanguage = rememberActorOnlyShowLanguage(localeTick)

    // The viewer's image choices, read as state so a still picked for the
    // top-billed work repaints this page's header on the next frame (see
    // ImageOverrides).
    val overridePaths = rememberImageOverridePaths()

    val posterSize = rememberPosterSize()
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val compactHeader =
        configuration.screenHeightDp <= 600 || density.fontScale > 1.15f
    val skeletonLandscape = rememberGlobalLandscape()
    val skeletonTileWidth = if (skeletonLandscape) {
        landscapeTileWidth(posterSize.width)
    } else {
        posterSize.width
    }
    val skeletonTileHeight = if (skeletonLandscape) {
        landscapeTileHeight(posterSize.width)
    } else {
        posterSize.height
    }

    // Where this page's Detail page was opened from, read once when the credits
    // land: the card the viewer pressed, its rail and its position, so backing
    // out of Detail reopens the filmography where they left it instead of at
    // the top (see [BrowseReturnFocus]).
    val browseReturnKey = remember(actorId) { actorBrowseScreenKey(actorId) }
    val browseListState = rememberIdleLazyListState()
    // Round 2 C4: Actor's D-pad walk arms the shared walk gate (and records
    // keydown-to-focus in the input ring) through the shared tracker.
    var actorWalkStep by remember { mutableStateOf(0) }
    TrackScrollFrames(label = "actor", state = browseListState)
    TrackFocusSteps(label = "actor", step = { actorWalkStep })
    // Whether the biography's "View more" toggle owns this list's scroll at this
    // instant. Set while the toggle is focused and the bio is collapsed, and read
    // by the page's landing (see [ActorListBringIntoViewSpec.canLand]): the
    // toggle snaps the bio's item to the viewport's top in that state, and a
    // second landing asking for a different position in the same frame is what
    // left the pill clipped at the bottom edge (see the toggle's comment).
    val pillOwnsListScroll = remember { mutableStateOf(false) }
    // All four of these are PER ACTOR, so they are keyed on [actorId]: this
    // screen is one composable for every actor, and a page opened FROM another
    // actor's page (a cast list, a "More Like This" poster) reuses it. Unkeyed,
    // the new actor's page inherited the previous one's return record and tried
    // to put the focus back on a card that is not on this page at all - and it
    // had already spent that record's budget getting there.
    var returnTarget by remember(actorId) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    // How many LANDING tries this page has spent on the return's card - the
    // recorded rail on screen, a request made, and it missed. Waiting for that
    // rail to arrive at all spends none of it, which is the difference between
    // a rail that builds slowly and a return that never lands (see
    // [browseReturnDecision]).
    var returnAttempts by remember(actorId) { mutableStateOf(0) }
    // When the held record was first waited for, so a rail whose load failed
    // hands the D-pad back to the first card instead of holding it for ever
    // (see [BROWSE_RETURN_WAIT_MS]).
    var returnWaitStartMs by remember(actorId) { mutableStateOf(0L) }
    var focusPlaced by remember(actorId) { mutableStateOf(false) }
    val returnFocusRequester = remember { FocusRequester() }
    val firstCreditFocusRequester = remember { FocusRequester() }
    val bioPillFocusRequester = remember { FocusRequester() }
    val emptyRecoveryFocusRequester = remember { FocusRequester() }
    val statusRecoveryFocusRequester = remember { FocusRequester() }
    val creditFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    val emptyRetryAction: () -> Unit = { viewModel.load(actorId) }

    LaunchedEffect(expectedLoadIdentity) {
        viewModel.load(actorId)
    }

    LaunchedEffect(isLoading, error, person) {
        if (isLoading || person != null) return@LaunchedEffect
        var focused = false
        var attempts = 0
        while (!focused && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            focused = runCatching { statusRecoveryFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }

    // Long-press context menu for credit posters.
    var menuCredit by remember {
        mutableStateOf<TmdbPersonCredit?>(
            null
        )
    }

    // The place the open menu's title was pressed from, so its "Go to Details"
    // records the same return a card press would (see [BrowseReturnFocus]).
    var menuReturnTarget by remember {
        mutableStateOf<BrowseReturnTarget?>(
            null
        )
    }

    var lastCreditFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }
    var lastCreditDescription by remember(actorId) {
        mutableStateOf<String?>(null)
    }
    // TalkBack announcement for an action result or a landing: a polite live
    // region, so the spoken change never steals focus.
    var landingAnnouncement by remember(actorId) {
        mutableStateOf<String?>(null)
    }
    var landingAnnouncementSerial by remember(actorId) {
        mutableStateOf(0)
    }
    var pendingHideAnnouncement by remember(actorId) {
        mutableStateOf<String?>(null)
    }
    var pendingCreditId by remember(actorId) {
        mutableStateOf<String?>(null)
    }
    val creditTapGate = remember(actorId) { ActorCreditTapGate() }
    val actorLoadFailedLabel = stringResource(R.string.actor_load_failed)
    val latestCreditTapFailure = rememberUpdatedState(actorLoadFailedLabel)

    fun announce(text: String) {
        if (text.isBlank()) return
        landingAnnouncementSerial += 1
        landingAnnouncement = text
    }

    // Closing the menu owes the D-pad a landing on the card that raised it, and
    // the landing is verified rather than assumed: the scrim and the card are
    // recomposed in the same frame, so a single request can miss silently (see
    // [rememberFocusHandBack]).
    val handFocusBack = rememberFocusHandBack()

    // ── Hold to glide (2026-12-05, the all-screens pass) ─────────────────
    //
    // Home's glide on this page's two axes: a held Down glides the credit rails
    // column and lands on the rail it stopped at, a held Left/Right glides the
    // rail under the focus and lands on the credit it stopped at. A single press
    // still steps exactly one card (see rememberHoldToGlide). Read once per
    // entry, because only Settings changes the switch.
    val glideContext = LocalContext.current
    val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }
    val glideActive = remember { mutableStateOf(false) }
    // One requester per rail head, keyed by the rail's own key - the key its
    // LazyColumn item is drawn under - so the column's landing names a credit.
    val railLandingRequesters = remember { mutableMapOf<String, FocusRequester>() }
    LaunchedEffect(glideActive.value) {
        UiFrameTrace.noteGlideActive(glideActive.value, label = "actor-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "actor-glide") }
    }
    DisposableEffect(actorId) {
        onDispose { viewModel.cancelResolutionBatch(actorId) }
    }

    fun finishCreditHide() {
        handFocusBack(lastCreditFocusRequester)
        val pending = pendingHideAnnouncement
        pendingHideAnnouncement = null
        if (!pending.isNullOrBlank()) announce(pending)
    }

    fun dismissCreditMenu() {
        menuCredit = null
        menuReturnTarget = null
        val pending = pendingHideAnnouncement
        pendingHideAnnouncement = null
        handFocusBack(lastCreditFocusRequester)
        val landing = pending ?: lastCreditDescription
        if (!landing.isNullOrBlank()) announce(landing)
    }

    val loadedPerson = person
    when {
        // Poster-shaped placeholders, like every other browse page. The
        // actor's rails then arrive at their real size instead of a lone
        // centered spinner that shifts the whole layout when the credits land.
        // Only before the first person copy arrives: kids certification emits
        // progressive persons while isLoading is still true (Batch C1).
        isLoading && loadedPerson == null -> KBSkeletonRailStack(
            posterWidth = skeletonTileWidth,
            posterHeight = skeletonTileHeight,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 36.dp),
            railCount = 3,
            shape = posterEdgeShape()
        )
        // The error is gated on there being NO person, exactly as the phone
        // page gates it (see ActorScreenMobile): a person that loaded has a
        // name, portrait and bio worth drawing, and the ViewModel's zero-credits
        // message must not replace a header that is sitting right there. A
        // failed load leaves person null, so this branch still catches it.
        error != null && loadedPerson == null ->
            KBStatusMessage(
                message = stringResource(R.string.actor_load_failed),
                // A failed actor load left nothing to look at, and the
                // ViewModel's load() re-fetches from scratch.
                onRetry = { viewModel.load(actorId) },
                retryFocusRequester = statusRecoveryFocusRequester
            )
        loadedPerson != null -> {
            val p = loadedPerson
            val context = androidx.compose.ui.platform.LocalContext.current
            val actorEmptyMessage = stringResource(R.string.actor_no_credits)
            val bioLessLabel = stringResource(R.string.actor_view_less)
            val bioMoreLabel = stringResource(R.string.actor_view_more)
            var filmographySort by remember(actorId, activeProfile?.id) {
                mutableStateOf(ActorFilmographySortSession.sortFor(activeProfile?.id))
            }
            var lastFocusedCreditId by remember(actorId) {
                mutableStateOf<String?>(null)
            }
            var sortFocusReturn by remember(actorId) {
                mutableStateOf<String?>(null)
            }
            fun applyFilmographySort(next: ActorFilmographySort) {
                if (next == filmographySort) return
                val returnId = lastFocusedCreditId
                filmographySort = next
                ActorFilmographySortSession.remember(activeProfile?.id, next)
                if (returnId != null) sortFocusReturn = returnId
            }
            val sortedCredits = remember(p, filmographySort) {
                actorSortedFilmography(viewModel.sortedCredits(p), filmographySort)
            }
            val headerPortraitUrl = remember(p) {
                p.profilePath?.let { TmdbRepository.PROFILE_BASE + it }
            }

            // Hidden titles and only-show language are filtered out of the
            // credits as they are read, so Hide and the language switch take
            // the card off the rail and the header without a refetch. A rail
            // the filters empty is dropped, which is what the guards below do.
            val hiddenTitleKeys = rememberHiddenTitleKeys()
            val movies = remember(
                sortedCredits, hiddenTitleKeys, resolvedCreditIds, onlyShowLanguage
            ) {
                sortedCredits.filter {
                    it.mediaType == "movie" &&
                        actorCreditAllowedByOnlyShowLanguage(it, onlyShowLanguage) &&
                        !creditHidden(
                            it, "movie", hiddenTitleKeys, resolvedCreditIds, viewModel
                        )
                }
            }
            val tvShows = remember(
                sortedCredits, hiddenTitleKeys, resolvedCreditIds, onlyShowLanguage
            ) {
                sortedCredits.filter {
                    it.mediaType == "tv" &&
                        actorCreditAllowedByOnlyShowLanguage(it, onlyShowLanguage) &&
                        !creditHidden(
                            it, "series", hiddenTitleKeys, resolvedCreditIds, viewModel
                        )
                }
            }
            // The directing/writing work, filtered exactly like the cast rails:
            // hidden, kids ceiling and only-show all apply here too. The sort
            // runs on the already-merged crew list, so jobs, captions and
            // markers are unchanged under a sort.
            val sortedCrewCredits = remember(p, filmographySort) {
                actorSortedFilmography(viewModel.sortedCrewCredits(p), filmographySort)
            }
            val crewCredits = remember(
                sortedCrewCredits, hiddenTitleKeys, resolvedCreditIds, onlyShowLanguage
            ) {
                sortedCrewCredits.filter { credit ->
                    val normalizedType =
                        if (credit.mediaType == "tv") "series" else "movie"
                    actorCreditAllowedByOnlyShowLanguage(credit, onlyShowLanguage) &&
                        !creditHidden(
                            credit, normalizedType, hiddenTitleKeys, resolvedCreditIds, viewModel
                        )
                }
            }
            // Known-for and backdrop come from the same filtered set as the
            // rails; when it is empty both go empty with the page (Batch C2).
            val visibleTopWorkCredit = remember(movies, tvShows, crewCredits) {
                actorVisibleTopWorkCredit(movies + tvShows, crewCredits)
            }
            val visibleTopKey = visibleTopWorkCredit?.let {
                actorTitleEntryKey(it.mediaType.orEmpty(), it.id)
            }
            val vmTopMatchesVisible = visibleTopKey != null &&
                visibleTopKey == topWorkCredit?.let {
                    actorTitleEntryKey(it.mediaType.orEmpty(), it.id)
                }
            LaunchedEffect(visibleTopKey) {
                viewModel.requestHeaderBackdrop(visibleTopWorkCredit)
            }
            // The header's still, through the chain every backdrop surface
            // walks (see ImageOverrides.backdropPathFor). The VM's own still is
            // used only when it belongs to the currently visible top work;
            // otherwise the filtered-top request supplies it (or nothing).
            val backdropFallbackUrl = when {
                visibleTopKey == null -> null
                vmTopMatchesVisible -> topWorkBackdropUrl
                headerBackdropKey == visibleTopKey -> headerBackdropUrl
                else -> null
            }
            val backdropUrl = imageOverrideBackdropUrl(
                paths = overridePaths,
                tmdbId = visibleTopWorkCredit?.id,
                screen = ImageOverrides.SCREEN_ALL,
                fallbackUrl = backdropFallbackUrl
            )
            val headerAnnouncement = listOfNotNull(
                p.name.takeIf { it.isNotBlank() },
                p.metaLine().takeIf { it.isNotBlank() },
                visibleTopWorkCredit?.let { actorKnownForLine(it) }
            ).joinToString(" \u00b7 ")
            // Hoisted so the landing fallback knows whether the biography pill
            // exists; keyed by the identity so a profile/language switch starts
            // with a clean overflow latch.
            var bioExpanded by remember(p.id, p.biography, expectedLoadIdentity) {
                mutableStateOf(false)
            }
            var bioOverflows by remember(p.id, p.biography, expectedLoadIdentity) {
                mutableStateOf(false)
            }
            var bioMeasured by remember(p.id, p.biography, expectedLoadIdentity) {
                mutableStateOf(false)
            }

            // Hide hands focus to the next surviving card in the same rail
            // (previous if last, then the pill/empty recovery), and names what
            // landed so TalkBack announces the neighbour (Actor A5/D4).
            fun armCreditHide(target: BrowseReturnTarget?) {
                val rail = when (target?.railKey) {
                    ACTOR_MOVIES_RAIL -> movies
                    ACTOR_TV_RAIL -> tvShows
                    ACTOR_CREW_RAIL -> crewCredits
                    else -> emptyList()
                }
                val index = rail.indexOfFirst {
                    viewModel.creditItemId(it) == target?.itemId
                }
                val successor = successorIndexAfter(rail.size, index)
                    ?.let { rail.getOrNull(it) }
                val remaining = (movies.size + tvShows.size + crewCredits.size) -
                    (if (index >= 0) 1 else 0)
                val fallback = when {
                    bioOverflows -> bioPillFocusRequester
                    remaining <= 0 -> emptyRecoveryFocusRequester
                    else -> firstCreditFocusRequester
                }
                lastCreditFocusRequester = successor
                    ?.let { creditFocusRequesters[viewModel.creditItemId(it)] }
                    ?: fallback
                pendingHideAnnouncement = when {
                    successor != null -> actorCreditContentDescription(p.name, successor)
                    bioOverflows -> if (bioExpanded) bioLessLabel else bioMoreLabel
                    remaining <= 0 -> actorEmptyMessage
                    else -> (movies.firstOrNull() ?: tvShows.firstOrNull() ?: crewCredits.firstOrNull())
                        ?.let { actorCreditContentDescription(p.name, it) }
                }
            }

            // The outer item indices of the three rail rows, which is what
            // [revealBrowseReturnRail] scrolls to. They are computed from the
            // items actually painted below: optional biography, optional sort
            // row, then each surviving header + rail.
            val hasBiography = p.biography.orEmpty().isNotBlank()
            val sortRowPresent =
                movies.isNotEmpty() || tvShows.isNotEmpty() || crewCredits.isNotEmpty()
            val moviesRowIndex = (if (hasBiography) 1 else 0) +
                (if (sortRowPresent) 1 else 0) + 1
            val tvRowIndex = (if (hasBiography) 1 else 0) +
                (if (sortRowPresent) 1 else 0) +
                (if (movies.isNotEmpty()) 2 else 0) + 1
            val crewRowIndex = (if (hasBiography) 1 else 0) +
                (if (sortRowPresent) 1 else 0) +
                (if (movies.isNotEmpty()) 2 else 0) +
                (if (tvShows.isNotEmpty()) 2 else 0) + 1

            // The rails this page paints, in the key space its return records
            // use. A record naming a rail that is not in here yet is WAITED for
            // rather than landed on, which is what keeps the page's other rail
            // from spending the landing budget on its own arrival (see
            // [browseReturnDecision]).
            val arrivedRailKeys = buildList {
                if (movies.isNotEmpty()) add(ACTOR_MOVIES_RAIL)
                if (tvShows.isNotEmpty()) add(ACTOR_TV_RAIL)
                if (crewCredits.isNotEmpty()) add(ACTOR_CREW_RAIL)
            }.toSet()

            // ── The screensaver on this page ─────────────────────────────
            //
            // The same overlay, host, toggle and wait as Home, Detail and
            // Settings (spec 2026-11-29, F3): a filmography left open is as
            // static a picture as a Home page. The pool is the three credit
            // rails, in page order - already hidden-filtered above - deduped,
            // because a person repeats a title across actor and crew rows. The
            // person's own portrait and bio are the header, not a slide.
            val screensaverPool = remember(movies, tvShows, crewCredits) {
                browseScreensaverPool(
                    (movies + tvShows + crewCredits).mapNotNull { credit ->
                        val title = credit.title ?: credit.name
                        if (title.isNullOrBlank()) return@mapNotNull null
                        MetaPreview(
                            id = "tmdb:${credit.id}",
                            type = screensaverTitleType(credit.mediaType),
                            name = title
                        )
                    }
                )
            }
            val screensaverGenres = remember(screensaverPool, context) {
                AppPreferences.getScreensaverGenres(context)
            }
            val screensaver = rememberScreensaver(
                pool = screensaverPool,
                surface = "actor",
                // The only overlay this page has. A credit menu means the
                // viewer is mid-task, not idle.
                blocked = menuCredit != null,
                // The only trailer surface here is a menu row that opens the
                // fullscreen player: leaving pauses this page.
                trailerPlaying = false,
                warmPool = { items -> screensaverWarmBrowseTitles(context, items) },
                resolveSlides = { items -> screensaverBrowseSlides(items) },
                // The page's rails never leave composition while the show is
                // up, and each carries its own focusRestorer, so nothing is
                // captured and no second restorer is added here.
                captureFocus = { null },
                restoreFocus = {}
            )

            /**
             * Puts the page back where the viewer left it: the rail on screen,
             * its row scrolled to the card, and the focus on that card. Answers
             * whether the focus landed; a record for a rail this page does not
             * paint answers false, and the caller holds the record and asks
             * again - the credits land before the rails always have.
             */
            suspend fun restoreBrowseReturn(recorded: BrowseReturnTarget): Boolean {
                val railKey = recorded.railKey ?: return false
                if (railKey !in arrivedRailKeys) return false
                browseListState.revealBrowseReturnRail(railKey, recorded.railIndex)
                var landed = false
                var attempts = 0
                while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
                    delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                    landed = runCatching { returnFocusRequester.requestFocus() }
                        .getOrDefault(false)
                    attempts++
                }
                if (landed) {
                    val pressed = (movies + tvShows + crewCredits).firstOrNull {
                        viewModel.creditItemId(it) == recorded.itemId
                    }
                    if (pressed != null) {
                        announce(actorCreditContentDescription(p.name, pressed))
                    }
                }
                return landed
            }

            /**
             * Takes the page's own first card: where an ordinary open lands,
             * and the last resort for a return this page could never put back.
             * The D-pad was dead on a fresh Actor page until the viewer did
             * something that happened to grab focus, so this is the landing an
             * ordinary open was missing. Retried for the same reason as the
             * other: the rail may not have composed its first card yet.
             *
             * Answers whether the focus actually landed, so a miss leaves the
             * retry to the next rail that arrives instead of marking a page
             * with nothing focused as done.
             */
            suspend fun focusNearestSurviving(): Boolean {
                val firstCredit = movies.firstOrNull() ?: tvShows.firstOrNull() ?: crewCredits.firstOrNull()
                var attempts = 0
                while (attempts < BROWSE_RETURN_FOCUS_STEPS) {
                    val candidates = buildList {
                        if (bioOverflows) {
                            add(
                                bioPillFocusRequester to
                                    (if (bioExpanded) bioLessLabel else bioMoreLabel)
                            )
                        }
                        if (firstCredit != null) {
                            add(
                                firstCreditFocusRequester to
                                    actorCreditContentDescription(p.name, firstCredit)
                            )
                        }
                        add(emptyRecoveryFocusRequester to actorEmptyMessage)
                    }
                    for ((requester, description) in candidates) {
                        if (runCatching { requester.requestFocus() }.getOrDefault(false)) {
                            announce(description)
                            return true
                        }
                    }
                    delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                    attempts++
                }
                return false
            }

            suspend fun focusFirstCard(): Boolean {
                var landed = false
                var attempts = 0
                while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
                    delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                    landed = runCatching { firstCreditFocusRequester.requestFocus() }
                        .getOrDefault(false)
                    attempts++
                }
                if (landed) {
                    (movies.firstOrNull() ?: tvShows.firstOrNull() ?: crewCredits.firstOrNull())
                        ?.let { announce(actorCreditContentDescription(p.name, it)) }
                }
                if (!landed) landed = focusNearestSurviving()
                return landed
            }

            /**
             * Decision 2 (Actor F2): an ordinary cast/default entry lands on
             * the bio pill when the bio overflows, with the list at the top so
             * the first lines, the whole focused ring and the first rail
             * header are painted. A short bio has no pill, so the first credit
             * is the nearest surviving focus target. The wait is bounded and
             * does not consume a return landing attempt.
             */
            suspend fun focusBioEntry(): Boolean {
                val biography = p.biography.orEmpty()
                if (biography.isNotBlank()) {
                    runCatching { browseListState.scrollToItem(0) }
                }
                var attempts = 0
                while (attempts < BROWSE_RETURN_FOCUS_STEPS) {
                    if (biography.isNotBlank() && !bioMeasured) {
                        delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                        attempts++
                        continue
                    }
                    if (bioOverflows) {
                        delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                        if (runCatching { bioPillFocusRequester.requestFocus() }.getOrDefault(false)) {
                            announce(if (bioExpanded) bioLessLabel else bioMoreLabel)
                            return true
                        }
                    } else {
                        return focusFirstCard()
                    }
                    attempts++
                }
                return focusNearestSurviving()
            }

            /**
             * Director/writer entry lands on the crew rail (Actor B4): reveal
             * the outer rail item first so its LazyRow composes, then focus the
             * pressed title's crew card when known, else the first crew card.
             * Empty or failed crew landing falls back per A3.
             */
            suspend fun focusCrewEntry(): Boolean {
                browseListState.revealBrowseReturnRail(ACTOR_CREW_RAIL, crewRowIndex)
                val preferredId = entryCreditKey?.takeIf { it.isNotBlank() }
                var attempts = 0
                while (attempts < BROWSE_RETURN_FOCUS_STEPS) {
                    val candidates = buildList {
                        preferredId?.let { key ->
                            crewCredits.firstOrNull { actorCreditEntryKeyMatches(it, key) }
                        }?.let { preferred ->
                            creditFocusRequesters[viewModel.creditItemId(preferred)]
                                ?.let {
                                    add(
                                        it to actorCreditContentDescription(p.name, preferred)
                                    )
                                }
                        }
                        crewCredits.firstOrNull()?.let { first ->
                            creditFocusRequesters[viewModel.creditItemId(first)]
                                ?.let {
                                    add(
                                        it to actorCreditContentDescription(p.name, first)
                                    )
                                }
                        }
                    }
                    for ((requester, description) in candidates) {
                        if (runCatching { requester.requestFocus() }.getOrDefault(false)) {
                            announce(description)
                            return true
                        }
                    }
                    delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                    attempts++
                }
                return focusNearestSurviving()
            }

            // A page reopened from one of its own Detail pages comes back on the
            // card the viewer pressed; an ordinary open, or a return this page
            // could never put back, falls through to the first card. The record
            // is HELD until honoured: the rail that holds the card can land
            // after the first one does, and a record read and then dropped
            // would lose the place it was raised for (see [BrowseReturnFocus]).
            // Two budgets, not one: waiting for the recorded rail to arrive is
            // free and bounded by TIME, while a landing try - the rail on
            // screen, a request made, and it missed - is what spends the
            // twelve-attempt budget. Charging a try for an arrival is what ran
            // this page's budget out on its OTHER rail and reopened it at the
            // top (see [browseReturnDecision]).
            LaunchedEffect(movies, tvShows, crewCredits, isLoading) {
                if (isLoading) {
                    focusPlaced = false
                    // HOLD the record across the reload. These ViewModels are
                    // activity-scoped, so returning from Detail briefly
                    // composes the OLD sections (isLoading still false), this
                    // effect consumes the record, and only then does load()
                    // clear the rows and flip isLoading. Nulling it here
                    // discarded the card the viewer pressed. A genuinely
                    // different actor gets fresh state from the
                    // remember(actorId) keys, so a held record cannot leak.
                    //
                    // returnWaitStartMs is NOT reset either: the ten-second
                    // wait for the recorded rail keeps running from when the
                    // record was read. Zeroing it without a re-consume would
                    // leave the timeout unable to fire.
                    returnAttempts = 0
                } else if (
                    !focusPlaced &&
                    (movies.isNotEmpty() || tvShows.isNotEmpty() || crewCredits.isNotEmpty())
                ) {
                    // The wait starts when the record is read, not when a rail
                    // arrives: it is what bounds holding the record at all.
                    val recorded = returnTarget
                        ?: BrowseReturnFocus.consume(browseReturnKey)
                            .also { if (it != null) returnWaitStartMs = System.currentTimeMillis() }
                    if (recorded != null) returnTarget = recorded
                    when (
                        browseReturnDecision(
                            recorded = recorded,
                            arrivedRailKeys = arrivedRailKeys,
                            attemptsSpent = returnAttempts,
                            waitStartMs = returnWaitStartMs,
                            nowMs = System.currentTimeMillis()
                        )
                    ) {
                        // The rail holding the card has not landed yet. Hold the
                        // record and spend nothing: an arrival is not a landing
                        // try, and charging one for it is what ran this page's
                        // budget out on its other rail (see
                        // [browseReturnDecision]).
                        BrowseReturnDecision.WAIT_FOR_RAIL -> {
                            val waitStarted = if (returnWaitStartMs == 0L) {
                                System.currentTimeMillis().also { returnWaitStartMs = it }
                            } else {
                                returnWaitStartMs
                            }
                            val remaining = (
                                BROWSE_RETURN_WAIT_MS -
                                    (System.currentTimeMillis() - waitStarted)
                                ).coerceAtLeast(0L)
                            if (remaining > 0L) delay(remaining)
                            if (!focusPlaced) {
                                returnTarget = null
                                focusPlaced = focusNearestSurviving()
                            }
                        }

                        BrowseReturnDecision.TRY_LANDING -> {
                            // Reachable only with a record in hand, by the
                            // rule's own contract.
                            val target = recorded ?: return@LaunchedEffect
                            returnAttempts++
                            // The landing is what marks the page focused; a
                            // false falls through to the nearest surviving
                            // target instead of stranding the D-pad.
                            focusPlaced = restoreBrowseReturn(target)
                            if (!focusPlaced) {
                                returnTarget = null
                                focusPlaced = focusNearestSurviving()
                            }
                        }

                        BrowseReturnDecision.FIRST_CARD -> {
                            // The landing is what marks the page focused, exactly
                            // as the return path does. A flag set BEFORE the
                            // suspend request was the trap: this effect restarts
                            // whenever another rail streams in, so an attempt
                            // cancelled inside its delay left the flag true and
                            // the restarted effect skipped the branch - an
                            // ordinary first open with nothing focused and the
                            // D-pad dead.
                            if (entryRole != ActorEntryRole.CREW) {
                                focusPlaced = focusBioEntry()
                            } else if (crewCredits.isNotEmpty()) {
                                focusPlaced = focusCrewEntry()
                            } else {
                                returnTarget = null
                                focusPlaced = focusNearestSurviving()
                            }
                        }
                    }
                } else if (!focusPlaced) {
                    // Every credit filtered away: the page still needs one
                    // focusable target. A cast/default entry still lands the
                    // bio pill first when it exists; otherwise the nearest
                    // surviving element (empty recovery) takes focus.
                    returnTarget = null
                    focusPlaced = if (entryRole != ActorEntryRole.CREW) {
                        focusBioEntry()
                    } else {
                        focusNearestSurviving()
                    }
                }
            }

            // The page installs its own vertical landing (see
            // [ActorListBringIntoViewSpec]) instead of the rails' 30% line: the
            // rails install that line around their OWN LazyRow (see
            // [ActorCreditRail]), so the row that wants the focused card a third
            // of the way in still gets it, while the page's own list - the bio
            // and the rows under it - is no longer dragged to that line every
            // time focus moves. Supplying the rail's line here is what scrolled
            // the biography off the top on open.
            val listBringIntoViewSpec = remember(density) {
                ActorListBringIntoViewSpec(
                    // The poster's own clearance plus the caption row that sits
                    // under it: a landing that clears only the poster leaves the
                    // date, title and rating off the bottom edge. The caption
                    // room follows the system font scale so 1.3 never clips the
                    // second line.
                    insetPx = with(density) {
                        (KBFocusRowInset + actorCaptionRoom(density.fontScale)).toPx()
                    },
                    // The biography's pill draws its 8dp glow and its 1.06x chip
                    // growth OUTSIDE its layout rect, so the landing is measured
                    // from the drawn rect: the layout one cleared the inset while
                    // the ring sat under the list's clip (see the spec's note).
                    glowPx = with(density) { KBFocusGlowSmall.toPx() },
                    focusedScale = KBFocusChip,
                    // One driver per move: while the bio's toggle is snapping
                    // the list itself, this landing stays out of it.
                    canLand = { !pillOwnsListScroll.value }
                )
            }

            CompositionLocalProvider(LocalBringIntoViewSpec provides listBringIntoViewSpec) {
                Box(modifier = Modifier.fillMaxSize()) {
                    landingAnnouncement?.takeIf { it.isNotBlank() }?.let { announcement ->
                        key(landingAnnouncementSerial) {
                            Box(
                                modifier = Modifier
                                    .size(1.dp)
                                    .semantics {
                                        liveRegion = LiveRegionMode.Polite
                                        contentDescription = announcement
                                    }
                            )
                        }
                    }
                    backdropUrl?.let {
                        AsyncImage(
                            model = remember(backdropUrl) {
                                // Full-screen hero backdrop behind the
                                // filmography rails; one image, so it keeps
                                // the fade. Decoded at the hero's size rather
                                // than at whatever the source publishes: the
                                // app caps this same surface on Home and
                                // Detail, and this one was left pulling an
                                // unbounded original into a screen the actor
                                // page is not even scrolled to yet.
                                ImageRequest.Builder(context)
                                    .data(backdropUrl)
                                    .size(1280, 720)
                                    .crossfade(true)
                                    // Hero-class: stays 8888 (see newImageLoader).
                                    .allowRgb565(false)
                                    .build()
                            },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        KBVoid.copy(alpha = 0.65f),
                                        KBVoid
                                    )
                                )
                            )
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        KBVoid.copy(alpha = 0.72f),
                                        KBVoid.copy(alpha = 0.28f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusGroup()
                            .focusRestorer()
                            // Any press keeps the screensaver's idle clock
                            // pushed out. Never consumed: the press still has
                            // to reach the focus system, and the overlay takes
                            // its own press before this handler ever sees it.
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    screensaver.onActivity()
                                    actorWalkStep++
                                }
                                false
                            }
                    ) {
                        Spacer(
                            modifier = Modifier.height(if (compactHeader) 12.dp else 36.dp)
                        )

                        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                            var headerFocused by remember { mutableStateOf(false) }
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { headerFocused = it.hasFocus }
                                    // F4: the header is a focusable read stop so
                                    // a D-pad viewer can reach the full un-ellipsized
                                    // name, meta and Known-for line. TalkBack reads
                                    // headerAnnouncement whether or not it has focus.
                                    .focusable()
                                    .background(
                                        if (headerFocused) {
                                            KBSurfaceRaised.copy(alpha = 0.45f)
                                        } else {
                                            Color.Transparent
                                        },
                                        KBShapeCard
                                    )
                                    .clearAndSetSemantics {
                                        contentDescription = headerAnnouncement
                                        heading()
                                    }
                                    .padding(if (compactHeader) 4.dp else 0.dp)
                            ) {
                                val initials = remember(p.name) {
                                    p.name.trim().split(" ")
                                        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                                        .take(2)
                                        .joinToString("")
                                }
                                Box(
                                    modifier = Modifier
                                        .width(if (compactHeader) 72.dp else 96.dp)
                                        .height(if (compactHeader) 108.dp else 144.dp)
                                        .clip(KBShapeCard)
                                        .background(KBSurfaceRaised)
                                ) {
                                    if (headerPortraitUrl != null) {
                                        val portraitContext = LocalContext.current
                                        val portraitRequest = remember(
                                            headerPortraitUrl,
                                            portraitContext
                                        ) {
                                            ImageRequest.Builder(portraitContext)
                                                .data(headerPortraitUrl)
                                                .size(320, 480)
                                                .crossfade(false)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = portraitRequest,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text(
                                                initials,
                                                style = MaterialTheme.typography.headlineLarge,
                                                color = KBTextLo
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.padding(
                                        start = 16.dp,
                                        bottom = if (compactHeader) 4.dp else 8.dp
                                    )
                                ) {
                                    Text(
                                        p.name,
                                        style = MaterialTheme.typography.headlineLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    val bioMeta = remember(p) { p.metaLine() }
                                    if (bioMeta.isNotBlank()) {
                                        Text(
                                            bioMeta,
                                            color = KBTextLo,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }

                                    visibleTopWorkCredit?.let { credit ->
                                        Text(
                                            // Shared with the phone header, and it names
                                            // the JOB for a crew credit (decision D-2).
                                            text = actorKnownForLine(credit),
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            // The screen's own state, so a return can scroll the
                            // rail holding the pressed card back on screen (see
                            // [BrowseReturnFocus]).
                            state = browseListState,
                            modifier = Modifier
                                .weight(1f, fill = true)
                                .fillMaxWidth()
                                .focusGroup()
                                .focusRestorer()
                                .then(
                                    // Hold Down to glide the credit rails (see
                                    // rememberHoldToGlide): one scroll and one
                                    // landing, not a focus step and a glow per
                                    // rail. The landing is the first rail still
                                    // on screen, landed on its head card.
                                    rememberHoldToGlide(
                                        state = browseListState,
                                        axis = GlideAxis.Vertical,
                                        enabled = holdToGlide,
                                        surface = "actor",
                                        onGlideActiveChange = { glideActive.value = it },
                                        onLanded = { info ->
                                            val visible = info.visibleItemsInfo
                                                .sortedBy { it.index }
                                            val landed = glideLandingIndex(info)
                                                ?: visible.firstOrNull()?.index
                                            val from = visible
                                                .indexOfFirst { it.index == landed }
                                                .coerceAtLeast(0)
                                            var requester: FocusRequester? = null
                                            for (item in visible.drop(from)) {
                                                val key = item.key as? String ?: continue
                                                requester = railLandingRequesters[key]
                                                    ?: continue
                                                break
                                            }
                                            handFocusBack(requester)
                                        }
                                    )
                                ),
                            contentPadding = PaddingValues(top = 16.dp, bottom = 48.dp)
                        ) {
                            val biography = p.biography.orEmpty()
                            if (sortRowPresent) {
                                item(key = "sortrow") {
                                    ActorSortRow(
                                        sort = filmographySort,
                                        onSelect = { applyFilmographySort(it) }
                                    )
                                }
                            }
                            if (biography.isNotBlank()) {
                                item(key = "biography") {
                                    // animateContentSize so View more/less slides
                                    // the block to its new height instead of
                                    // snapping: the toggle swaps maxLines, and a
                                    // layout that pops from four lines to
                                    // fifteen reads as a redraw rather than as
                                    // the same paragraph opening up. The rails
                                    // below keep their own state - this only
                                    // animates the bio's own box.
                                    Column(
                                        modifier = Modifier
                                            .padding(
                                                start = 24.dp,
                                                end = 24.dp,
                                                top = 4.dp,
                                                // 4dp, not 20dp: the pill's own ring
                                                // room now carries the space under
                                                // it (see the pill's modifier), so
                                                // the bio item keeps exactly the
                                                // height it had - the paragraph, the
                                                // pill and the MOVIES header do not
                                                // move.
                                                bottom = 4.dp
                                            )
                                            .animateContentSize()
                                    ) {
                                        // The toggle's own focus, re-read a frame
                                        // after it arrives (see its handler):
                                        // a focus that lands and leaves within
                                        // that frame must move nothing.
                                        var pillFocused by remember { mutableStateOf(false) }
                                        var snapJob by remember { mutableStateOf<Job?>(null) }
                                        Text(
                                            biography,
                                            color = KBTextHi,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = if (bioExpanded) Int.MAX_VALUE else 4,
                                            overflow = TextOverflow.Ellipsis,
                                            onTextLayout = { textLayoutResult ->
                                                if (!bioExpanded) {
                                                    // F1: recompute the overflow
                                                    // latch for this person/bio
                                                    // rather than only ever
                                                    // latching true.
                                                    bioOverflows = textLayoutResult.hasVisualOverflow
                                                    bioMeasured = true
                                                }
                                            }
                                        )
                                        if (bioOverflows) {
                                            // TV focus affordance: the toggle is
                                            // a real tv-material Surface using
                                            // the app-wide focused treatment
                                            // (raised surface + accent content +
                                            // scale + accent border + glow) — the
                                            // same language as KBCard/StudioChip —
                                            // so it lights up clearly on D-pad
                                            // focus and pointer hover alike.
                                            // Earlier hand-rolled focus tracking
                                            // never fired because onFocusChanged
                                            // sat behind clickable in the chain.
                                            Surface(
                                                onClick = {
                                                    bioExpanded = !bioExpanded
                                                    announce(
                                                        if (bioExpanded) bioLessLabel else bioMoreLabel
                                                    )
                                                },
                                                shape = ClickableSurfaceDefaults.shape(
                                                    shape = KBShapeSmall
                                                ),
                                                colors = ClickableSurfaceDefaults.colors(
                                                    containerColor = Color.Transparent,
                                                    contentColor = KBTextLo,
                                                    focusedContainerColor = KBSurfaceRaised,
                                                    focusedContentColor = KBAccentText,
                                                    pressedContainerColor = KBSurfaceRaised,
                                                    pressedContentColor = KBAccentText
                                                ),
                                                scale = ClickableSurfaceDefaults.scale(
                                                    focusedScale = KBFocusChip,
                                                    pressedScale = KBFocusPressed
                                                ),
                                                border = ClickableSurfaceDefaults.border(
                                                    border = Border(
                                                        border = BorderStroke(
                                                            1.dp,
                                                            KBHairline
                                                        ),
                                                        shape = KBShapeSmall
                                                    ),
                                                    focusedBorder = Border(
                                                        border = KBFocusBorder,
                                                        shape = KBShapeSmall
                                                    )
                                                ),
                                                // The CHIP glow (8dp), not the
                                                // card's 12dp: this is the same
                                                // control as Detail's overview
                                                // toggle, it is the same size as
                                                // the chips around the app, and a
                                                // 12dp halo is nearly half a pill
                                                // this tall (see
                                                // UiUniformityBatchDContractTest).
                                                glow = ClickableSurfaceDefaults.glow(
                                                    focusedGlow = rememberSettledGlow(
                                                        focused = pillFocused,
                                                        elevation = KBFocusGlowSmall
                                                    )
                                                ),
                                                // Focusing the toggle recovers the
                                                // biography instead of cutting it:
                                                // this is the list's first item but
                                                // not its first focusable one, so a
                                                // D-pad walk up from the rails could
                                                // leave the paragraph scrolled half
                                                // off the top with the toggle alone
                                                // in view. Detail's overview toggle
                                                // does exactly this, for exactly this
                                                // reason - and the bio is the thing
                                                // the viewer came up to read.
                                                // ...only while the bio is
                                                // COLLAPSED. Expanded, the item
                                                // is taller than a screen, so
                                                // snapping its top to the
                                                // viewport's top is what put the
                                                // toggle itself below the bottom
                                                // edge - the "View more is
                                                // clipped when focused" report.
                                                // Expanded, the standard landing
                                                // applies and keeps the toggle
                                                // inside the viewport.
                                                //
                                                // ONE DRIVER owns the move, which is
                                                // the other half of that report: the
                                                // focus system lands the pill on its
                                                // own inset in the same frame this
                                                // snap launches, and two landings
                                                // asking for different positions -
                                                // the pill against the bottom edge of
                                                // a 1.06x scale with its 2dp border
                                                // and 8dp glow drawn OUTSIDE its
                                                // bounds - is how the clip survived
                                                // the collapsed-only fix. So the snap
                                                // takes the list for itself
                                                // ([pillOwnsListScroll]), the page's
                                                // landing answers zero meanwhile, and
                                                // the snap is the only thing that
                                                // animates. Its position is checked
                                                // once more a frame later, exactly as
                                                // Detail's header snap does, so a
                                                // focus that lands and leaves again
                                                // inside that frame moves nothing.
                                                modifier = Modifier
                                                    .onFocusChanged { focusState ->
                                                        pillFocused = focusState.hasFocus
                                                        if (!focusState.hasFocus) {
                                                            // Whatever was
                                                            // travelling belongs
                                                            // to the focus that
                                                            // just left: let it
                                                            // stop here rather
                                                            // than settle the page
                                                            // somewhere nobody
                                                            // asked for.
                                                            snapJob?.cancel()
                                                            pillOwnsListScroll.value = false
                                                            return@onFocusChanged
                                                        }
                                                        if (bioExpanded) {
                                                            // The item is taller than
                                                            // the viewport: the
                                                            // standard landing is the
                                                            // one that keeps the
                                                            // toggle inside it.
                                                            pillOwnsListScroll.value = false
                                                            return@onFocusChanged
                                                        }
                                                        val scrolled =
                                                            browseListState.firstVisibleItemIndex > 0 ||
                                                                browseListState.firstVisibleItemScrollOffset > 0
                                                        if (!scrolled) {
                                                            // Already at the top: the
                                                            // paragraph is in view and
                                                            // nothing needs to move.
                                                            pillOwnsListScroll.value = false
                                                            return@onFocusChanged
                                                        }
                                                        snapJob?.cancel()
                                                        pillOwnsListScroll.value = true
                                                        snapJob = scope.launch {
                                                            try {
                                                                awaitFrame()
                                                                // The viewer's own
                                                                // arrival, not a focus
                                                                // the framework was
                                                                // passing through.
                                                                if (!pillFocused || bioExpanded) return@launch
                                                                // The target is the
                                                                // ITEM's top, not the
                                                                // pill's edge: the
                                                                // paragraph goes to
                                                                // the viewport's top
                                                                // and the pill - the
                                                                // item's last line -
                                                                // comes to rest with
                                                                // its whole drawn ring
                                                                // inside the list. The
                                                                // drawn-rect margin in
                                                                // the landing above is
                                                                // what a stop AT an
                                                                // edge has to pay.
                                                                browseListState.animateScrollToItem(0)
                                                            } finally {
                                                                // Give the page's
                                                                // landing back, whether
                                                                // the move finished, was
                                                                // superseded or was
                                                                // cancelled.
                                                                pillOwnsListScroll.value = false
                                                            }
                                                        }
                                                    }
                                                    // F1: the pill owns the room its
                                                    // focused treatment needs,
                                                    // instead of borrowing the bio
                                                    // Column's padding for it. The
                                                    // treatment is drawn OUTSIDE the
                                                    // layout rect - 1.06x scale, 2dp
                                                    // ring, 8dp glow - and a lazy
                                                    // list clips at its own edge, so
                                                    // the room goes INSIDE the list on
                                                    // all four sides, the way a chip
                                                    // row gives it to a chip
                                                    // ([KBFocusChipInset]). The offset
                                                    // cancels the room on the outside,
                                                    // less the 8dp gap the pill
                                                    // already kept under the text -
                                                    // that gap is part of the room now
                                                    // - so the pill is still drawn
                                                    // 8dp under the paragraph and the
                                                    // bio item is exactly as tall as
                                                    // it was (see the Column's bottom
                                                    // padding). What the cancel leaves
                                                    // is real room inside the node: 12dp
                                                    // past the pill's right edge and 16dp
                                                    // under it. The ring's left 12dp sits
                                                    // in the Column's own 24dp start, and
                                                    // its top 4dp over the paragraph's
                                                    // last line - the treatment has always
                                                    // overlapped that line, and the list's
                                                    // own margin is what keeps the top
                                                    // clear.
                                                    .focusRequester(bioPillFocusRequester)
                                                    .padding(KBFocusChipInset)
                                                    .offset(
                                                        x = -KBFocusChipInset,
                                                        y = -(KBFocusChipInset - ActorPillGap)
                                                    )
                                                    .semantics {
                                                        stateDescription =
                                                            if (bioExpanded) bioLessLabel else bioMoreLabel
                                                    }
                                            ) {
                                                Text(
                                                    text = if (bioExpanded) bioLessLabel else bioMoreLabel,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier.padding(
                                                        horizontal = 10.dp,
                                                        vertical = 5.dp
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (movies.isNotEmpty()) {
                                item(key = "moviesheader") {
                                    Text(
                                        stringResource(R.string.actor_movies),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = KBTextLo,
                                        modifier = Modifier.padding(start = 24.dp, top = 20.dp, bottom = 10.dp).kbHeading()
                                    )
                                }
                                item(key = ACTOR_MOVIES_RAIL) {
                                    // The head-card node the column glide lands on.
                                    val landingRequester = remember {
                                        railLandingRequesters.getOrPut(ACTOR_MOVIES_RAIL) {
                                            FocusRequester()
                                        }
                                    }
                                    ActorCreditRail(
                                        credits = movies,
                                        personName = p.name,
                                        railKey = ACTOR_MOVIES_RAIL,
                                        railIndex = moviesRowIndex,
                                        normalizedMediaType = "movie",
                                        isFirstRail = true,
                                        bottomPadding = 16.dp,
                                        pageListState = browseListState,
                                        browseReturnKey = browseReturnKey,
                                        returnTarget = returnTarget?.takeIf { it.railKey == ACTOR_MOVIES_RAIL },
                                        returnFocusRequester = returnFocusRequester,
                                        firstCreditFocusRequester = firstCreditFocusRequester,
                                        cardFocusRequesters = creditFocusRequesters,
                                        holdToGlide = holdToGlide,
                                        onGlideActiveChange = { glideActive.value = it },
                                        landingFocusRequester = landingRequester,
                                        resolvedCreditIds = resolvedCreditIds,
                                        watchedKeys = watchedKeys,
                                        partialWatchedKeys = partialWatchedKeys,
                                        viewModel = viewModel,
                                        onNavigateDetail = onNavigateDetail,
                                        pendingCreditId = pendingCreditId,
                                        onCreditPending = { pendingCreditId = it },
                                        onCreditTapFailure = { announce(latestCreditTapFailure.value) },
                                        creditTapGate = creditTapGate,
                                        onOpenPosterMenu = { credit, requester, target ->
                                            lastCreditFocusRequester = requester
                                            lastCreditDescription = actorCreditContentDescription(p.name, credit)
                                            menuCredit = credit
                                            menuReturnTarget = target
                                        },
                                        onArmCreditHide = { target -> armCreditHide(target) },
                                        onFinishCreditHide = { finishCreditHide() },
                                        pendingSortFocusItemId = sortFocusReturn,
                                        onSortFocusLanded = { sortFocusReturn = null },
                                        onCreditFocused = { lastFocusedCreditId = it },
                                        onAnnounce = { announce(it) }
                                    )
                                }
                            }

                            if (tvShows.isNotEmpty()) {
                                item(key = "tvheader") {
                                    Text(
                                        stringResource(R.string.actor_tv_shows),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = KBTextLo,
                                        modifier = Modifier
                                            .padding(start = 24.dp, top = 20.dp, bottom = 10.dp)
                                            .kbHeading()
                                    )
                                }
                                item(key = ACTOR_TV_RAIL) {
                                    // The head-card node the column glide lands on.
                                    val landingRequester = remember {
                                        railLandingRequesters.getOrPut(ACTOR_TV_RAIL) {
                                            FocusRequester()
                                        }
                                    }
                                    ActorCreditRail(
                                        credits = tvShows,
                                        personName = p.name,
                                        railKey = ACTOR_TV_RAIL,
                                        railIndex = tvRowIndex,
                                        normalizedMediaType = "series",
                                        // The first rail the page draws takes the
                                        // entry focus when the movie rail is
                                        // absent.
                                        isFirstRail = movies.isEmpty(),
                                        bottomPadding = 32.dp,
                                        pageListState = browseListState,
                                        browseReturnKey = browseReturnKey,
                                        returnTarget = returnTarget?.takeIf { it.railKey == ACTOR_TV_RAIL },
                                        returnFocusRequester = returnFocusRequester,
                                        firstCreditFocusRequester = firstCreditFocusRequester,
                                        cardFocusRequesters = creditFocusRequesters,
                                        holdToGlide = holdToGlide,
                                        onGlideActiveChange = { glideActive.value = it },
                                        landingFocusRequester = landingRequester,
                                        resolvedCreditIds = resolvedCreditIds,
                                        watchedKeys = watchedKeys,
                                        partialWatchedKeys = partialWatchedKeys,
                                        viewModel = viewModel,
                                        onNavigateDetail = onNavigateDetail,
                                        pendingCreditId = pendingCreditId,
                                        onCreditPending = { pendingCreditId = it },
                                        onCreditTapFailure = { announce(latestCreditTapFailure.value) },
                                        creditTapGate = creditTapGate,
                                        onOpenPosterMenu = { credit, requester, target ->
                                            lastCreditFocusRequester = requester
                                            lastCreditDescription = actorCreditContentDescription(p.name, credit)
                                            menuCredit = credit
                                            menuReturnTarget = target
                                        },
                                        onArmCreditHide = { target -> armCreditHide(target) },
                                        onFinishCreditHide = { finishCreditHide() },
                                        pendingSortFocusItemId = sortFocusReturn,
                                        onSortFocusLanded = { sortFocusReturn = null },
                                        onCreditFocused = { lastFocusedCreditId = it },
                                        onAnnounce = { announce(it) }
                                    )
                                }
                            }

                            if (crewCredits.isNotEmpty()) {
                                item(key = "crewheader") {
                                    Text(
                                        stringResource(R.string.actor_directing_writing),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = KBTextLo,
                                        modifier = Modifier
                                            .padding(start = 24.dp, top = 20.dp, bottom = 10.dp)
                                            .kbHeading()
                                    )
                                }
                                item(key = ACTOR_CREW_RAIL) {
                                    // The head-card node the column glide lands on.
                                    val landingRequester = remember {
                                        railLandingRequesters.getOrPut(ACTOR_CREW_RAIL) {
                                            FocusRequester()
                                        }
                                    }
                                    ActorCreditRail(
                                        credits = crewCredits,
                                        personName = p.name,
                                        railKey = ACTOR_CREW_RAIL,
                                        railIndex = crewRowIndex,
                                        // The crew rail mixes films and series,
                                        // so the badge type is derived per credit
                                        // inside the rail; this is only the
                                        // fallback for a credit with no type.
                                        normalizedMediaType = "movie",
                                        // The first rail the page draws takes the
                                        // entry focus when both cast rails are
                                        // absent.
                                        isFirstRail = movies.isEmpty() && tvShows.isEmpty(),
                                        bottomPadding = 32.dp,
                                        pageListState = browseListState,
                                        browseReturnKey = browseReturnKey,
                                        returnTarget = returnTarget?.takeIf { it.railKey == ACTOR_CREW_RAIL },
                                        entryScrollKey = entryCreditKey?.takeIf {
                                            entryRole == ActorEntryRole.CREW
                                        },
                                        returnFocusRequester = returnFocusRequester,
                                        firstCreditFocusRequester = firstCreditFocusRequester,
                                        cardFocusRequesters = creditFocusRequesters,
                                        holdToGlide = holdToGlide,
                                        onGlideActiveChange = { glideActive.value = it },
                                        landingFocusRequester = landingRequester,
                                        resolvedCreditIds = resolvedCreditIds,
                                        watchedKeys = watchedKeys,
                                        partialWatchedKeys = partialWatchedKeys,
                                        viewModel = viewModel,
                                        onNavigateDetail = onNavigateDetail,
                                        pendingCreditId = pendingCreditId,
                                        onCreditPending = { pendingCreditId = it },
                                        onCreditTapFailure = { announce(latestCreditTapFailure.value) },
                                        creditTapGate = creditTapGate,
                                        onOpenPosterMenu = { credit, requester, target ->
                                            lastCreditFocusRequester = requester
                                            lastCreditDescription = actorCreditContentDescription(p.name, credit)
                                            menuCredit = credit
                                            menuReturnTarget = target
                                        },
                                        onArmCreditHide = { target -> armCreditHide(target) },
                                        onFinishCreditHide = { finishCreditHide() },
                                        pendingSortFocusItemId = sortFocusReturn,
                                        onSortFocusLanded = { sortFocusReturn = null },
                                        onCreditFocused = { lastFocusedCreditId = it },
                                        onAnnounce = { announce(it) }
                                    )
                                }
                            }

                            // Nothing to draw: a loaded person whose every credit
                            // is hidden (or who has none at all) used to render
                            // the bio and then nothing. The phone page names this
                            // state; now so does this one, with a focusable Back
                            // affordance so the empty page is reachable by D-pad.
                            if (movies.isEmpty() && tvShows.isEmpty() && crewCredits.isEmpty()) {
                                item(key = "emptycredits") {
                                    KBStatusMessage(
                                        message = stringResource(R.string.actor_no_credits),
                                        icon = KB_STATUS_ICON_EMPTY,
                                        actionLabel = stringResource(
                                            if (certificationTimedOut) R.string.action_try_again
                                            else R.string.action_back
                                        ),
                                        onRetry = if (certificationTimedOut) {
                                            emptyRetryAction
                                        } else {
                                            onBack
                                        },
                                        retryFocusRequester = emptyRecoveryFocusRequester,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = 24.dp,
                                                end = 24.dp,
                                                top = 8.dp
                                            )
                                    )
                                }
                            }
                        }
                    }

                    menuCredit?.let { credit ->
                        // Same normalized type/key the credit rails use for the
                        // badge, so the toggle matches the poster's current state.
                        val menuMediaType =
                            when (credit.mediaType?.lowercase()) {
                                "movie" -> "movie"
                                "tv", "series" -> "series"
                                else -> null
                            }

                        // The IMDB key first, then this credit's own
                        // `tmdb:<n>` one: a credit past the resolution cap, or
                        // one TMDB returned no `imdb_id` for, is watched under
                        // the flavor that needs no network (see
                        // [WatchedStatusKeys]).
                        val menuTmdbKey = menuMediaType?.let {
                            viewModel.watchedKey(
                                WatchedStatusKeys.tmdbKeyId(credit.id),
                                it
                            )
                        }
                        val isWatched =
                            if (menuMediaType != null) {
                                resolvedCreditIds[
                                    viewModel.creditLookupKey(
                                        credit.id,
                                        menuMediaType
                                    )
                                ]?.let { imdbId ->
                                    viewModel.watchedKey(
                                        imdbId,
                                        menuMediaType
                                    ) in watchedKeys
                                } == true || menuTmdbKey in watchedKeys
                            } else {
                                false
                            }

                        PosterContextMenu(
                            title = actorCreditMenuTitle(credit),
                            subtitle = if (credit.crewJobs.isNotEmpty()) p.name else null,
                            // The role's own ids, so the add reaches the
                            // trackers with the pair they key off: the IMDB id
                            // this screen already resolved for the badge, plus
                            // the TMDB id the credit carries.
                            libraryTarget = LibraryAddTarget(
                                mediaType = menuMediaType ?: "movie",
                                imdbId = resolvedCreditIds[
                                    viewModel.creditLookupKey(
                                        credit.id,
                                        menuMediaType ?: "movie"
                                    )
                                ],
                                tmdbId = credit.id,
                                title = credit.title
                                    ?: credit.name
                                    ?: stringResource(R.string.media_untitled),
                                year = (credit.releaseDate
                                    ?: credit.firstAirDate)
                                    ?.take(4)?.toIntOrNull(),
                                posterUrl = credit.posterPath
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let {
                                        TmdbRepository.POSTER_BASE + it
                                    }
                            ),
                            hideTarget = hideTarget(
                                credit.title
                                    ?: credit.name
                                    ?: "",
                                menuMediaType ?: "movie",
                                credit.posterPath
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let {
                                        "${TmdbRepository.POSTER_BASE}$it"
                                    },
                                listOf(
                                    credit.id.toString(),
                                    resolvedCreditIds[
                                        viewModel.creditLookupKey(
                                            credit.id,
                                            menuMediaType ?: "movie"
                                        )
                                    ]
                                ),
                                year = (credit.releaseDate
                                    ?: credit.firstAirDate)
                                    ?.take(4)?.toIntOrNull()
                            ),
                            actions = listOf(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.GO_TO_DETAILS,
                                    label = stringResource(R.string.action_go_to_details),
                                    description = stringResource(
                                        R.string.action_open_detail_page
                                    )
                                ) {
                                    // The same place a card press records: backing
                                    // out of the Detail page this opens returns to
                                    // the credit's own rail and position (see
                                    // [BrowseReturnFocus]).
                                    menuReturnTarget?.let { BrowseReturnFocus.record(it) }
                                    menuCredit = null
                                    menuReturnTarget = null
                                    viewModel.resolveAndNavigate(
                                        credit.id,
                                        credit.mediaType
                                            ?: "movie",
                                        onNavigateDetail
                                    )
                                },
                                PosterContextAction(
                                    menuId = if (isWatched) {
                                        PosterMenuActionId.MARK_UNWATCHED
                                    } else {
                                        PosterMenuActionId.MARK_WATCHED
                                    },
                                    selected = isWatched,
                                    label = watchedMenuLabel(
                                        isWatched = isWatched,
                                        mediaType = menuMediaType ?: "movie"
                                    ),
                                    description = watchedMenuDescription(
                                        isWatched = isWatched,
                                        mediaType = menuMediaType ?: "movie"
                                    )
                                ) {
                                    menuCredit = null
                                    menuReturnTarget = null
                                    if (isWatched) {
                                        viewModel.markUnwatched(
                                            credit.id,
                                            credit.mediaType
                                                ?: "movie"
                                        )
                                    } else {
                                        viewModel.markAsWatched(
                                            credit.id,
                                            credit.mediaType
                                                ?: "movie"
                                        )
                                    }
                                    handFocusBack(lastCreditFocusRequester)
                                    announce(
                                        watchedMenuLabel(
                                            isWatched = !isWatched,
                                            mediaType = menuMediaType ?: "movie"
                                        )
                                    )
                                }
                            ),
                            onBeforeHide = {
                                armCreditHide(menuReturnTarget)
                            },
                            onDismiss = {
                                dismissCreditMenu()
                            }
                        )
                    }

                    // The screensaver is drawn LAST, over the page and its
                    // menu: it is the whole screen for as long as it is up,
                    // and a composable of this page rather than a route.
                    BackHandler(enabled = screensaver.visible) {
                        screensaver.dismiss()
                    }
                    if (screensaver.visible && screensaver.slides.isNotEmpty()) {
                        HomeScreensaver(
                            slides = screensaver.slides,
                            genreOf = { meta ->
                                screensaverGenres["${meta.id}:${meta.type}"]
                            },
                            onExit = { screensaver.dismiss() }
                        )
                    }
                }
            }
        }
        else ->
            // No person and no error: the load answered nothing (a blank API
            // key, or a person TMDB returned null for). The `when` used to fall
            // off the end here and draw NOTHING at all - a blank screen with no
            // message and no way back.
            KBStatusMessage(
                message = stringResource(R.string.actor_load_failed),
                onRetry = { viewModel.load(actorId) },
                retryFocusRequester = statusRecoveryFocusRequester
            )
    }
}

/**
 * One filmography rail, keyed so a return from Detail can put it back: the
 * outer page reveals the rail, this scrolls the row to the card, and the card
 * the record names carries [returnFocusRequester] (see [BrowseReturnFocus]).
 */
/**
 * F5 in-page filmography sort. The options reuse existing translated labels
 * (Default / Release order / Title), so Batch F adds zero strings; the choice is
 * session-scoped per profile by [ActorFilmographySortSession].
 */
@Composable
private fun ActorSortRow(
    sort: ActorFilmographySort,
    onSelect: (ActorFilmographySort) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ActorFilmographySort.entries.forEach { option ->
            LibraryFilterChip(
                label = stringResource(
                    when (option) {
                        ActorFilmographySort.DEFAULT -> R.string.player_default
                        ActorFilmographySort.YEAR -> R.string.collection_sort_release
                        ActorFilmographySort.TITLE -> R.string.collection_sort_title
                    }
                ),
                selected = sort == option,
                onClick = { onSelect(option) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActorCreditRail(
    credits: List<TmdbPersonCredit>,
    personName: String,
    railKey: String,
    railIndex: Int,
    normalizedMediaType: String,
    isFirstRail: Boolean,
    bottomPadding: Dp,
    /** The page's own vertical list, so the first rail can scroll it back up. */
    pageListState: LazyListState,
    browseReturnKey: String,
    returnTarget: BrowseReturnTarget?,
    entryScrollKey: String? = null,
    returnFocusRequester: FocusRequester,
    firstCreditFocusRequester: FocusRequester,
    // Hoisted so the page's hide-to-neighbour handoff can name a surviving card.
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    // Hold-to-glide, threaded from the page (see rememberHoldToGlide).
    holdToGlide: Boolean,
    onGlideActiveChange: (Boolean) -> Unit,
    // The requester the page column's glide lands on this rail's head card with.
    landingFocusRequester: FocusRequester,
    resolvedCreditIds: Map<String, String?>,
    watchedKeys: Set<String>,
    partialWatchedKeys: Set<String>,
    viewModel: ActorViewModel,
    onNavigateDetail: (String, String) -> Unit,
    pendingCreditId: String?,
    onCreditPending: (String?) -> Unit,
    onCreditTapFailure: () -> Unit,
    creditTapGate: ActorCreditTapGate,
    onOpenPosterMenu: (TmdbPersonCredit, FocusRequester, BrowseReturnTarget) -> Unit,
    onArmCreditHide: (BrowseReturnTarget?) -> Unit,
    onFinishCreditHide: () -> Unit,
    pendingSortFocusItemId: String? = null,
    onSortFocusLanded: () -> Unit = {},
    onCreditFocused: (String) -> Unit = {},
    onAnnounce: (String) -> Unit
) {
    val rowState = rememberIdleLazyListState()
    val rowScope = rememberCoroutineScope()
    // Every card's own requester, published under the card key this rail lands
    // by: a glide stops with no card focused, so the release has to name the card
    // the row came to rest on. The map is hoisted to the page (see the
    // parameter) so hide can hand focus to a neighbour in this same rail.
    val railHandFocusBack = rememberFocusHandBack()

    // The row's own landing (see [RailCardLandingSpec]): the card a press moves
    // focus to is pinned to the row's start padding, so the highlight stays on
    // the row's leftmost tile and the row slides under it a card per press, with
    // the rest of the filmography ahead of it (2026-12-06). The inset is this
    // row's content padding (KBScreenEdge at both ends), which is also the room
    // its cards use for their glow at rest, so the ends of the rail need no
    // nudge.
    val density = LocalDensity.current
    val railCardSpec = remember(density) {
        RailCardLandingSpec(insetPx = with(density) { KBScreenEdge.toPx() })
    }

    /*
     * Prewarm the first screenful of this rail's landscape art.
     *
     * In landscape mode every card on this page resolves its own backdrop and
     * clearlogo through a TMDB lookup on first composition, so a first visit
     * paid a network round-trip plus a decode inside the scroll - the one place
     * the app still did that. Resolving the head of the rail up front, through
     * the same cache and the same semaphore the cards use, turns that scroll
     * into cache hits. It is deliberately bounded and off the main thread: the
     * cache caps concurrency at six and files every answer, so a card that is
     * never scrolled to costs nothing and one that is costs nothing twice.
     */
    val prewarmContext = LocalContext.current
    LaunchedEffect(credits, normalizedMediaType) {
        if (credits.isEmpty()) return@LaunchedEffect
        if (!AppPreferences.landscapePostersActive(prewarmContext)) return@LaunchedEffect
        // Concurrent, bounded by the cache's own six permits. Sequential awaits
        // made a first visit pay one round-trip after another for the whole
        // screenful; the cards behind them were already composing and asking
        // for the same entries.
        coroutineScope {
            credits.take(ACTOR_ART_PREWARM_COUNT)
                .mapNotNull { credit ->
                    credit.mediaType?.let { type ->
                        async {
                            GlobalLandscapeArtCache.resolve(
                                prewarmContext,
                                LandscapeArtRequest(id = credit.id.toString(), type = type)
                            )
                        }
                    }
                }
                .awaitAll()
        }
    }

    // Where this rail's return lands, resolved by the card's OWN key rather
    // than by the recorded position: a rail that has re-ordered under the
    // viewer (a hidden title, a new release) still holds the card, and testing
    // the position first meant NOTHING matched once the card had moved - the
    // return requester attached to no card, its retry missed the budget, and
    // the page fell through to its first-card path. The recorded position is
    // only the fallback, for a card the record cannot name.
    val returnIndex = returnTarget?.let { target ->
        credits.indexOfFirst { viewModel.creditItemId(it) == target.itemId }
            .takeIf { it >= 0 }
            ?: target.position.takeIf { it in credits.indices }
    }

    // Puts this rail ON that card: a rail the viewer scrolled twenty cards into
    // has not composed it, so it has no focus node yet (see
    // [BrowseReturnFocus]).
    LaunchedEffect(returnIndex) {
        returnIndex?.let { index ->
            runCatching { rowState.scrollToItem(index) }
        }
    }

    // A crew entry whose pressed title sits past the first screenful of this
    // LazyRow still lands on that card: bring the row to it before the page's
    // focus retry loop asks for its requester.
    LaunchedEffect(entryScrollKey, credits) {
        val key = entryScrollKey?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val index = credits.indexOfFirst { actorCreditEntryKeyMatches(it, key) }
        if (index > 0) runCatching { rowState.scrollToItem(index) }
    }

    // F5: a sort change preserves focus on the title the viewer was on. The
    // row may have moved the card out of composition, so scroll to its new
    // index first, then retry the same card requester.
    LaunchedEffect(credits, pendingSortFocusItemId) {
        val key = pendingSortFocusItemId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val index = credits.indexOfFirst { viewModel.creditItemId(it) == key }
        if (index < 0) return@LaunchedEffect
        runCatching { rowState.scrollToItem(index) }
        var attempts = 0
        while (attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            val requester = cardFocusRequesters[key]
            if (requester != null &&
                runCatching { requester.requestFocus() }.getOrDefault(false)
            ) {
                onSortFocusLanded()
                return@LaunchedEffect
            }
            attempts++
        }
        onSortFocusLanded()
    }

    // The rail's own landing (see [RailCardLandingSpec]): the focused card is
    // pinned to the row's start padding and the row follows it, a card per
    // press. Supplied around this LazyRow alone - the page installs its own
    // vertical rule at the top (see [ActorListBringIntoViewSpec]), and it was
    // the two being the same object that scrolled the bio off on open.
    CompositionLocalProvider(LocalBringIntoViewSpec provides railCardSpec) {
        LazyRow(
            state = rowState,
            // Horizontal at the app's screen edge, and vertical with the room a
            // focused tile needs INSIDE the row's own clips-to-bounds viewport:
            // 8dp here cut the top of the first credits row's halo off flat (see
            // [KBFocusRowInset]).
            contentPadding = PaddingValues(
                start = KBScreenEdge,
                end = KBScreenEdge,
                top = KBFocusRowInset,
                bottom = KBFocusRowInset
            ),
            modifier = Modifier
                .padding(bottom = bottomPadding)
                .focusGroup()
                .focusRestorer()
                .then(
                    // Hold Left / Right to glide ALONG this rail, landing on the
                    // credit the row stopped at (see rememberHoldToGlide). A
                    // single press is still exactly one card.
                    rememberHoldToGlide(
                        state = rowState,
                        axis = GlideAxis.Horizontal,
                        enabled = holdToGlide,
                        surface = "actor",
                        onGlideActiveChange = onGlideActiveChange,
                        onLanded = { info ->
                            val landed = glideLandingIndex(info)
                                ?.let { credits.getOrNull(it) }
                            railHandFocusBack(
                                landed?.let { credit ->
                                    cardFocusRequesters[viewModel.creditItemId(credit)]
                                }
                            )
                        }
                    )
                )
                // UP out of the FIRST rail scrolls the page back to the top when
                // the page is scrolled, instead of asking for a focus target that
                // is not composed: the bio and its toggle are the list's first
                // item, so once the rails are in view there is nothing above them
                // to move to - focus search cannot find an item LazyColumn has
                // already disposed - and the page could not be scrolled back up
                // at all. One press brings the bio back on screen; the next one
                // lands on its toggle, which is by then composed.
                .then(
                    if (isFirstRail) {
                        Modifier.onPreviewKeyEvent { event ->
                            val scrolled = pageListState.firstVisibleItemIndex > 0 ||
                                pageListState.firstVisibleItemScrollOffset > 0
                            if (event.type == KeyEventType.KeyDown &&
                                event.key == Key.DirectionUp &&
                                scrolled
                            ) {
                                rowScope.launch { pageListState.animateScrollToItem(0) }
                                true
                            } else {
                                false
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
        itemsIndexed(
            items = credits,
            // One card per (mediaType, id) on both rails now: the cast sort
            // collapses roles, and Batch B merges a person's several crew jobs
            // on one title into one card whose id carries the canonical
            // job(s). [actorCreditItemId] is the same string the return target
            // records, so back-to-card keeps matching without a duplicate key.
            key = { _, credit -> "credit:${actorCreditItemId(credit)}" }
        ) { index, credit ->
            // The item id names the card: the title on the cast side, plus the
            // job on the crew side, so a return lands on the card that was
            // pressed (see [ActorViewModel.creditItemId]).
            val cardKey = viewModel.creditItemId(credit)
            // From this rail's registry rather than a local remember: the glide's
            // landing has to reach the node by key.
            val requester = remember(cardKey) {
                cardFocusRequesters.getOrPut(cardKey) { FocusRequester() }
            }
            val target = BrowseReturnTarget(
                screenKey = browseReturnKey,
                itemId = cardKey,
                position = index,
                railKey = railKey,
                railIndex = railIndex
            )
            // Matched on the key alone (see [returnIndex]), which is what makes
            // the promise true: the card is found by the key this rail keys it
            // with, so a rail that has re-ordered under the viewer comes back
            // on the card that is still there rather than on whatever took its
            // place.
            val isReturnItem = index == returnIndex
            val isFirstItem = isFirstRail && index == 0

            // Both id flavors this credit can be watched under: the resolved
            // IMDB one, then its own raw `tmdb:<n>` id, which is the one a
            // credit past the bounded resolution batch still has (see
            // [WatchedStatusKeys]). The checkmark wins over the eye.
            //
            // The type is derived per credit rather than taken from the rail:
            // the crew rail mixes films and series, and keying a series credit
            // as a movie would miss its badge.
            val creditType = when (credit.mediaType?.lowercase()) {
                "movie" -> "movie"
                "tv", "series" -> "series"
                else -> normalizedMediaType
            }
            val creditImdbId =
                resolvedCreditIds[viewModel.creditLookupKey(credit.id, creditType)]
            val creditTmdbWatchedKey =
                viewModel.watchedKey(WatchedStatusKeys.tmdbKeyId(credit.id), creditType)
            val creditWatched =
                creditImdbId?.let {
                    viewModel.watchedKey(it, creditType) in watchedKeys
                } == true || creditTmdbWatchedKey in watchedKeys
            val creditPartiallyWatched = !creditWatched && (
                creditImdbId?.let {
                    viewModel.watchedKey(it, creditType) in partialWatchedKeys
                } == true || creditTmdbWatchedKey in partialWatchedKeys
                )
            val actionMediaType = actorCreditMediaType(credit, creditType)
            val openDetail: () -> Unit = {
                // Batch G5: one in-flight press per card; re-taps are ignored
                // until navigation or honest failure re-enables the gate.
                if (creditTapGate.begin(cardKey)) {
                    onCreditPending(cardKey)
                    // Remember this card, so backing out of its Detail page
                    // reopens this rail ON it (see [BrowseReturnFocus]).
                    BrowseReturnFocus.record(target)
                    viewModel.resolveAndNavigate(
                        credit.id,
                        credit.mediaType ?: normalizedMediaType,
                        { type, routeId ->
                            onCreditPending(null)
                            creditTapGate.finish()
                            onNavigateDetail(type, routeId)
                        },
                        onFailure = {
                            onCreditPending(null)
                            creditTapGate.finish()
                            onCreditTapFailure()
                        }
                    )
                }
            }
            val toggleWatched: () -> Unit = {
                if (creditWatched) {
                    viewModel.markUnwatched(credit.id, credit.mediaType ?: actionMediaType)
                } else {
                    viewModel.markAsWatched(credit.id, credit.mediaType ?: actionMediaType)
                }
                onAnnounce(
                    watchedMenuLabel(isWatched = !creditWatched, mediaType = actionMediaType)
                )
            }

            ActorCreditCard(
                credit = credit,
                personName = personName,
                isWatched = creditWatched,
                isPartiallyWatched = creditPartiallyWatched,
                actionMediaType = actionMediaType,
                resolvedImdbId = creditImdbId,
                onWatchedAction = toggleWatched,
                onPlayManually = {
                    ManualSourceSelection.request()
                    openDetail()
                },
                onPlayFromBeginning = {
                    PlayFromBeginningSelection.request(actionMediaType, listOf(credit.id.toString()))
                    openDetail()
                },
                onBeforeHide = { onArmCreditHide(target) },
                onAfterHide = onFinishCreditHide,
                onClick = openDetail,
                onLongClick = { onOpenPosterMenu(credit, requester, target) },
                focusRequester = requester,
                // A return wins over the entry focus if both land on one card:
                // the return is the viewer's own place.
                extraFocusRequester = returnFocusRequester.takeIf { isReturnItem }
                    ?: firstCreditFocusRequester.takeIf { isFirstItem },
                // The rail's HEAD card also answers the page column's glide
                // landing; a third requester because the two above are taken by
                // the entry and return landings.
                railHeadFocusRequester = landingFocusRequester.takeIf { index == 0 },
                pending = pendingCreditId == cardKey,
                onCreditFocused = { onCreditFocused(cardKey) }
            )
        }
    }
    }
}

@Composable
private fun ActorCreditCard(
    credit: TmdbPersonCredit,
    personName: String,
    isWatched: Boolean,
    actionMediaType: String = actorCreditMediaType(credit),
    resolvedImdbId: String? = null,
    onWatchedAction: (() -> Unit)? = null,
    onPlayManually: (() -> Unit)? = null,
    onPlayFromBeginning: (() -> Unit)? = null,
    onBeforeHide: (() -> Unit)? = null,
    onAfterHide: (() -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    // A second requester for the same card: the entry focus on a fresh open, or
    // the return focus on a card backed into from Detail (see
    // [BrowseReturnFocus]).
    extraFocusRequester: FocusRequester? = null,
    /** The requester the page column's glide lands this rail's head card with. */
    railHeadFocusRequester: FocusRequester? = null,
    pending: Boolean = false,
    onCreditFocused: (() -> Unit)? = null,
    isPartiallyWatched: Boolean = false
) {
    val posterSize = rememberPosterSize()
    val density = LocalDensity.current
    val landscape = rememberGlobalLandscape()
    // Landscape tiles are wider than the poster they replace, so the tile's own
    // container follows the shape the card is about to draw.
    val tileWidth = rememberPosterTileWidth(posterSize.width)
    val requestWidthPx = with(density) { tileWidth.toPx() }.roundToInt()
    val requestHeightPx = with(density) {
        (if (landscape) landscapeTileHeight(posterSize.width) else posterSize.height).toPx()
    }.roundToInt()
    // The tile's own focus drives the caption marquee below.
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .width(tileWidth)
            .padding(end = 12.dp)
            .onFocusChanged {
                focused = it.hasFocus
                if (it.hasFocus) onCreditFocused?.invoke()
            }
    ) {
        val actionTitle = credit.title ?: credit.name ?: ""
        val actionPoster = credit.posterPath?.let { TmdbRepository.POSTER_BASE + it }
        val actionYear = (credit.releaseDate ?: credit.firstAirDate)?.take(4)?.toIntOrNull()
        val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
            libraryTarget = LibraryAddTarget(
                mediaType = actionMediaType,
                imdbId = resolvedImdbId,
                tmdbId = credit.id,
                title = actionTitle,
                year = actionYear,
                posterUrl = actionPoster
            ),
            hideTarget = hideTarget(
                actionTitle,
                actionMediaType,
                actionPoster,
                listOf(credit.id.toString(), resolvedImdbId),
                year = actionYear
            ),
            watched = isWatched,
            partiallyWatched = isPartiallyWatched,
            hasReminder = isSeriesType(actionMediaType),
            onClick = onClick,
            onWatched = onWatchedAction,
            onPlayManually = onPlayManually,
            onPlayFromBeginning = onPlayFromBeginning,
            onBeforeHide = onBeforeHide,
            onAfterHide = onAfterHide
        )
        ActorCreditPendingOverlay(visible = pending) {
        GlobalPosterCard(
            posterUrl = remember(credit.posterPath) { credit.posterPath?.let { TmdbRepository.POSTER_BASE + it } },
            contentDescription = actorCreditContentDescription(personName, credit),
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height,
            requestWidthPx = requestWidthPx,
            requestHeightPx = requestHeightPx,
            // A credit carries only a poster; the shared resolver fills in the
            // backdrop + clearlogo for the landscape shape.
            artId = credit.id.toString(),
            artType = credit.mediaType ?: "movie",
            modifier = Modifier
                .then(
                    if (focusRequester != null) {
                        Modifier.focusRequester(focusRequester)
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (railHeadFocusRequester != null) {
                        Modifier.focusRequester(railHeadFocusRequester)
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (extraFocusRequester != null) {
                        Modifier.focusRequester(extraFocusRequester)
                    } else {
                        Modifier
                    }
                )
        )
        }

        PosterCaptions(
            title = credit.title ?: credit.name,
            focused = focused,
            year = (credit.releaseDate ?: credit.firstAirDate)?.take(4),
            rating = credit.voteAverage,
            modifier = Modifier.padding(top = 5.dp),
            // Crew paints its job where cast paints the character; merged
            // jobs already read as "Director · Writer".
            role = actorCreditCaption(credit)
        )
    }
}

/**
 * Actor Batch G5: the pending veil over a tapped credit tile. It paints while a
 * slow IMDb resolution runs, then clears on navigation or honest failure.
 */
@Composable
internal fun ActorCreditPendingOverlay(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    Box {
        content()
        if (visible) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(KBVoid.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                KBSpinner(size = 24.dp, strokeWidth = 2.dp)
            }
        }
    }
}
