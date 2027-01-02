package com.kennyb1201.kbstream.ui.iptv

import android.os.SystemClock
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.KBSpinner
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.logoArt
import com.kennyb1201.kbstream.ui.components.rememberUse24HourClock
import com.kennyb1201.kbstream.data.iptv.GuideEntryTrace
import com.kennyb1201.kbstream.data.iptv.claimPreview
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.notifications.ReminderRules
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.reporting.GuideAxisTrace
import com.kennyb1201.kbstream.data.reporting.GuideGeometryTrace
import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.WarmRowAhead
import com.kennyb1201.kbstream.ui.components.KB_EASE
import com.kennyb1201.kbstream.ui.components.rememberMotionMs
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import androidx.compose.foundation.shape.CircleShape
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapeChip
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// 56dp since the density pass (2026-12-11, F3): 48dp was TiviMate's own row and
// the one-line cell it was sized for. The extra 8dp is the second TITLE line,
// and the optional score/reminder line still fits under it (that line caps the
// title back to one, see cellTitleMaxLines), so no row needs an exception.
private val GRID_ROW_HEIGHT: Dp = GRID_ROW_HEIGHT_DP.dp

/**
 * Frames a pending handoff retries the focus request for (F6b).
 *
 * The scroll that brings the target into the window runs BEFORE the first retry
 * and the target is anchored composed across it, so this is only a couple of
 * frames of layout slack - it is not a wait for an animation.
 */
private const val PENDING_FOCUS_ATTEMPTS = 8

/** F2: held-OK repeat count that opens the focused grid row's actions. */
private const val LONG_PRESS_REPEAT_COUNT = 6

// F13a/F14b: the top band's two heights. With the preview on it is exactly the
// preview's own 16:9 box, so the band adds no padding around it; the text
// height is the block's fixed height when the preview is off, which is what
// gives that space back to the rows without the band resizing as focus moves.
//
// Density spec F1: the box is 240x135, not 320x180, and the band follows it to
// 135dp - 45dp, about a row, back to the channels. The block keeps its own
// 128dp of text height (F1b): it is not cut to make the band fit, the band has
// 7dp of room over it.
private val GRID_BAND_WITH_PREVIEW: Dp = 135.dp
private val GRID_BAND_TEXT_HEIGHT: Dp = 128.dp
private val GRID_PREVIEW_WIDTH: Dp = 240.dp
private val GRID_PREVIEW_HEIGHT: Dp = 135.dp

/**
 * F1 (amended 2026-12-16): the channel identity a preview tune binds to its
 * player. Headers and URL are both in the key, so a retune to a channel whose
 * headers differ rebuilds the player instead of reusing another channel's.
 */
private data class PreviewSource(
    val channelId: String,
    val streamUrl: String,
    val headers: Map<String, String>,
)

/** The keys that activate a grid cell or channel row (amended F1). */
private fun isGuideActivateKey(key: Key): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

/**
 * The most the corner preview's decode may cost (spec 2026-11-12, build 262).
 *
 * The preview is a 240x135dp box - at a TV's 2x density that is 480x270
 * pixels - and it was decoding whatever the stream offered, usually 1080p.
 * That is nine times the pixels the box can show, decoded on the same
 * low-RAM box that is simultaneously scrolling the EPG (Compose cells, program
 * data, logos), which is exactly the reported stutter on both sides: the grid
 * lagged and the preview itself dropped frames.
 *
 * 640x360 is a clean picture at this size - it is above the box's own pixels at
 * 2x density, so the scaler is downsampling rather than inventing detail - and
 * 1.2 Mbps is a normal 360p live bitrate, so the network side gets cheaper too.
 * A cap, not a fixed rendition: a stream that only offers 480p or 240p still
 * plays, and the selector still picks the best track UNDER this ceiling.
 */
private const val PREVIEW_MAX_VIDEO_WIDTH_PX = 640
private const val PREVIEW_MAX_VIDEO_HEIGHT_PX = 360
private const val PREVIEW_MAX_VIDEO_BITRATE = 1_200_000
// F12a (2026-12-16): the preview is a corner stream, not the main player.
// Media3's default LoadControl buffers ~50s, which let one preview pull tens of
// seconds of segments while the grid was entering and starving the entry
// query. 2s min / 8s max / 500ms before playback keeps its start as fast as
// before and stops it hoarding.
private const val PREVIEW_MIN_BUFFER_MS = 2_000
private const val PREVIEW_MAX_BUFFER_MS = 8_000
private const val PREVIEW_BUFFER_FOR_PLAYBACK_MS = 500
private const val PREVIEW_BUFFER_AFTER_REBUFFER_MS = 1_000

// Density spec F2: 24dp, down from 30. One labelSmall day line and one
// labelMedium hour label still clear it - the marks themselves are unchanged.
private val GRID_TIME_HEADER_HEIGHT: Dp = 24.dp

// HEADER-TRAP F2: how many frames the return-from-header handoff retries the
// remembered home's requester before it hands the direction to the platform's
// focus search - the same eight frames the grid's own pending moves get.
private const val HEADER_RETURN_ATTEMPTS = 8

// ENTRY-FOCUS F1c: the entry grab's retry, the same eight frames the screen's
// channel-list entry loop runs - the target row may still be composing when the
// rows first arrive.
private const val ENTRY_FOCUS_ATTEMPTS = 8

/**
 * The TiviMate-style timeline grid (spec §2, §2k, §3, §4).
 *
 * Channels down the left, time across the top, every program cell at its real
 * width, one vertical now-line, and a groups sidebar. It is a VIEW of the
 * existing Guide screen: same ViewModel, same callbacks, same group state - the
 * screen owns the toggle and the header, this file draws the grid.
 *
 * The two things that make or break it, and where they live:
 *
 *  - **Focus** is computed from the loaded program lists, never by geometric
 *    default search ([verticalTarget], [horizontalTarget] in GuideGridRules).
 *    Every arrow has a computed target or is a defined no-op; a row's first cell
 *    hands Left to the channel column, the column hands Left to the sidebar, and
 *    the first row hands Up to the header.
 *  - **Geometry** is one shared horizontal [ScrollState] for the header and every
 *    row (F2a), so the axis cannot drift from the cells under it, and the channel
 *    column and sidebar never scroll sideways.
 *
 * It deliberately does NOT fabricate programs (D3), load a whole group at once
 * (F1a), or grow a FocusRequester per cell it has ever drawn (F3e).
 */
@Composable
internal fun GuideGridView(
    items: List<IptvChannelWithEpg>,
    programsByChannel: Map<String, List<GridProgram>>,
    /**
     * A stamp for [programsByChannel], from the ViewModel's merge.
     *
     * The row models are remembered, and the key used to be the map itself:
     * every merge therefore walked the whole lineup comparing entries before it
     * could even decide to re-derive. The stamp is one Int compare, and only
     * moves when a merge produced a new map.
     */
    programsVersion: Int,
    resolvedGuideIds: Set<String>,
    groups: List<String>,
    groupCount: (String) -> Int,
    selectedGroup: String,
    onSelectGroup: (String) -> Unit,
    reminderKeys: Set<String>,
    nowMs: Long,
    scheduleEndMs: Long?,
    /**
     * The live/finished games the cells may show a score for (F3b): the shared
     * match, resolved once in the ViewModel. Empty is the ordinary case and
     * draws the reminder line exactly as before.
     */
    scores: List<GuideScore> = emptyList(),
    /**
     * Bumped by the header's Down, so focus comes back to where it left (F1e).
     * The screen owns the header, this grid owns the focus homes.
     */
    returnFocusSignal: Int,
    /**
     * Bumped every time a guide-header button TAKES focus (2026-12-05). The
     * screen's header row reports it; this grid decides whether it asked for
     * that focus ([headerHandoff]) or whether the focus merely fell there.
     *
     * The field report is the second case: scrolling cells ended with the
     * D-pad on the header's grid/eye/sports/search buttons. The header is the
     * first focusable subtree of the screen, so ANY focus pass that had to pick
     * a node - a focused cell disposed by a scroll, a handoff that gave up, a
     * framework focus restart - puts it there, and the viewer never asked.
     */
    headerGainSignal: Int = 0,
    /**
     * ENTRY-FOCUS F1a: the guide has just been opened on this grid, so the grid
     * owes one entry focus grab. The list has always had one; the grid had none,
     * so a guide that opened straight into the persisted grid view started with
     * focus nowhere and every D-pad press found no handler at all.
     *
     * Armed by the SCREEN, not here: the grid is composed and disposed by the
     * view toggle, so an entry effect in this file would also fire on a
     * list->grid toggle (F2a) and fight the header path that already works.
     */
    entryFocusArmed: Boolean = false,
    /** Consumes [entryFocusArmed] once the grab lands or gives up (F1a). */
    onEntryFocusDone: () -> Unit = {},
    /**
     * Whether the groups sidebar is showing. Owned by the screen because the
     * header names the current group while it is hidden (F1f).
     */
    sidebarVisible: Boolean,
    onSidebarVisibleChange: (Boolean) -> Unit,
    /**
     * The corner preview's on/off (F13d). The screen owns it because the header
     * toggle sets it and persists it; the grid only draws it.
     */
    previewEnabled: Boolean,
    /**
     * Whether a fullscreen player is up (2026-11-26).
     *
     * The player is an overlay arm ABOVE the host, not a destination: the guide
     * stays composed underneath it, so the preview's release never runs and its
     * audio played under the player - double audio. The preview pauses while
     * this is true and resumes when it clears. Owned by the shell (`navSeam`
     * has the launch), passed down because the grid is what draws the preview.
     */
    playerActive: Boolean = false,
    /**
     * F3 (2026-12-16, amended by the guide instant-load Batch F 2026-12-19):
     * the grid is hosted as the transparent full-guide overlay inside the
     * player (TV/ExoPlayer overlay only; MPV and the phone touch grid have no
     * overlay twin). Entry lands on the playing channel's CHANNEL COLUMN with
     * the sidebar collapsed and the time axis anchored at now, instead of the
     * standalone sidebar-first rule. Right from that column enters the cell
     * airing now; Left from the channel column is a defined no-op in overlay
     * mode (kept on the channel column) and Back closes the overlay in the
     * host, unchanged.
     */
    overlayMode: Boolean = false,
    /** The playing channel's key, for the overlay entry landing. */
    overlayLandingChannelKey: String? = null,
    /**
     * The channel the preview plays: the last channel played (F13b/F13c) or
     * the channel chosen by a single OK in this guide session (amended F1).
     * Null means there is no preview to draw yet. The preview is display-only:
     * it is never focusable and never a D-pad target.
     */
    previewChannel: IptvChannelWithEpg?,
    previewMuted: Boolean = true,
    /** Batch D1: true only when the viewer explicitly chose this preview. */
    previewExplicit: Boolean = false,
    /** B1: a row/cell took focus, so the player host can prefetch its channel. */
    onChannelFocused: ((IptvChannelWithEpg) -> Unit)? = null,
    /** The header control Up out of the first row lands on. */
    headerFocusRequester: FocusRequester,
    /**
     * A single OK on a now-cell or channel column while the preview is on:
     * tunes the preview to that channel without leaving the guide or writing
     * recents. The double press escalates through [onPlay].
     */
    onPreviewChannel: (IptvChannelWithEpg) -> Unit = {},
    onPlay: (IptvChannelWithEpg) -> Unit,
    onToggleReminder: (IptvChannelWithEpg, GridCell) -> Unit,
    onCatchup: ((IptvChannelWithEpg, GridCell) -> Unit)?,
    onToggleFavorite: ((IptvChannelWithEpg) -> Unit)? = null,
    onHideChannel: ((IptvChannelWithEpg) -> Unit)? = null,
    onShowActions: ((IptvChannelWithEpg) -> Unit)? = null,
    onRequestWindow: (List<String>, Long, Long) -> Unit,
    groupLabel: (String) -> String = { it },
    modifier: Modifier = Modifier,
) {
    // 2026-12-07: the one point between "the screen started composing" and "the
    // screen stopped composing" - the frame this body is reached. With
    // `compose` (stamped by the screen's first effect) and `request` (stamped by
    // the window read) it says which of the three owns the entry's unexplained
    // 5,135 ms. See GuideEntryTrace.markElapsed.
    //
    // The mark is a side effect, not a remembered value, but the block has to
    // return something: lint rejects a `remember` that returns Unit
    // (RememberReturnType), and the alternatives that satisfy it - LaunchedEffect,
    // DisposableEffect - run AFTER composition, which is later than the moment
    // this is measuring. So the block returns a marker nobody reads.
    remember {
        com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markGridElapsed()
        true
    }
    val guideRootComposed = remember {
        java.util.concurrent.atomic.AtomicBoolean(false)
    }
    androidx.compose.runtime.SideEffect {
        com.kennyb1201.kbstream.data.reporting.RecompositionTrace.noteItem(
            com.kennyb1201.kbstream.data.reporting.RecompositionTrace.SURFACE_GUIDE_ROOT,
            android.os.SystemClock.elapsedRealtime(),
            firstComposition = !guideRootComposed.getAndSet(true)
        )
    }
    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    // The direct handoffs scroll the time axis from a key handler, which cannot
    // suspend: the scroll is a frame's work posted ahead of the focus request.
    val scope = rememberCoroutineScope()
    var axisScrollJob by remember { mutableStateOf<Job?>(null) }

    var window by remember { mutableStateOf(GridWindow.opening(nowMs)) }
    val focusedRowState = remember { mutableStateOf(0) }
    var focusedRow by focusedRowState
    val focusedCellIdState = remember { mutableStateOf<String?>(null) }
    var focusedCellId by focusedCellIdState
    var pendingFocus by remember { mutableStateOf<GridPendingFocus?>(null) }
    // Batch 2: the landing a press already owns. A repeat that names the same
    // target while it runs is coalesced instead of cancelling and restarting it.
    var activeLandingTarget by remember { mutableStateOf<GridPendingFocus?>(null) }
    // F6b: the cell a handoff is scrolling the axis towards. A windowed row only
    // composes the viewport plus slack, so the target of an in-flight handoff has
    // to be anchored or its retry finds no focus node and the press dies - the
    // window is narrowed, not the focus graph.
    val pendingScrollCellIdState = remember { mutableStateOf<String?>(null) }
    var pendingScrollCellId by pendingScrollCellIdState
    val pendingScrollRowStateRef = remember { mutableStateOf<Int?>(null) }
    var pendingScrollRow by pendingScrollRowStateRef
    var pendingSidebarFocus by remember { mutableStateOf(false) }
    // Batch 2: pause the preview only while the viewer is walking the grid.
    var focusWalkActive by remember { mutableStateOf(false) }
    var walkGeneration by remember { mutableStateOf(0) }
    fun noteGridWalk() {
        walkGeneration += 1
        focusWalkActive = true
        val generation = walkGeneration
        scope.launch {
            delay(160)
            if (walkGeneration == generation) focusWalkActive = false
        }
    }
    var focusLiveOnNextWindow by remember { mutableStateOf(false) }
    // Whether the viewer has paged the time axis since the window opened. The
    // hour rollover never drags a window they placed themselves (2026-11-26),
    // so this is set by the right-edge page below and cleared by any move back
    // to live time (a follow, an hour re-anchor, a fresh open).
    var pagedByViewer by remember { mutableStateOf(false) }
    var focusHome by remember { mutableStateOf(GridFocusHome.CHANNEL) }
    // The one header gain the grid DID ask for: an Up out of the first row, the
    // channel column's first row, or the sidebar's first group. Set with the
    // request, consumed by the gain that arrives a frame later, so a deliberate
    // exit up is never reclaimed - and every other gain is.
    var headerHandoff by remember { mutableStateOf(false) }
    // Whether the viewer is still STANDING in the header on the visit the grid
    // asked for (2026-12-07). [headerHandoff] is consumed by the first gain of
    // that visit; this stays set until the grid takes focus back, so a second
    // gain in the same visit is a walk between the buttons rather than a loss.
    //
    // The field: "hitting Right from the grid/list button sometimes shoots me
    // back down into the cells", pasted as an asked gain followed one press
    // later by a reclaim to the sidebar. The header clears its own "the row
    // still holds focus" claim when the row's whole subtree loses focus, and on
    // this platform a walk from one button to the next can arrive as two focus
    // passes - out of the old button, into the new one - so the row is briefly
    // focus-less and the button the viewer aimed at reports a gain nobody stole.
    // One gain per visit survives that timing: the visitor the reclaim exists
    // for - focus landing in the header from nowhere while the grid held it -
    // has no visit to inherit.
    var headerVisitHeld by remember { mutableStateOf(false) }
    // Whether a landing a PRESS posted is running (2026-12-07). The reclaim below
    // repairs a focus that fell where nobody aimed it; a press that is already
    // putting focus where the viewer did aim it owns that job, and a reclaim that
    // runs during it used to cancel it - a page's landing (new window, new cell)
    // died on the gain the page itself caused, and focus was left on the channel
    // column the press never asked for. The entry grab already stands down for the
    // same reason (F2b); this is the same rule for the other grab.
    var landingInFlight by remember { mutableStateOf(false) }
    /**
     * One entry per Up that should reach the header (2026-12-06).
     *
     * The ask used to be a ONE-SHOT `requestFocus()` whose result became
     * [headerHandoff]. When the header's node was not attached on the frame the
     * press arrived - the guide still settling after entry, a toggle press, a
     * row swap - that call returned false, the press was consumed anyway, and
     * focus did not move: the field's "I have to press Up several times to get
     * to the buttons, and it fights me". Every other focus handoff in this file
     * already retries across frames for exactly this reason; this one now does
     * too, and is a counter rather than a flag so a second press during the
     * retry asks again instead of being swallowed by the first.
     */
    var headerFocusAsks by remember { mutableStateOf(0) }
    // Whether the grid has held the D-pad at least once since it composed. A
    // header gain before that is not a loss - it is the viewer who toggled to
    // the grid from the header toggle, which is where focus already was - so
    // there is no home to reclaim and the reclaim must not run.
    var gridOwnedFocus by remember { mutableStateOf(false) }
    // Whether a press the viewer just made owns focus (spec 2026-12-08, F2).
    //
    // TCL paste: every ordinary `cell-right` handoff that reported `direct=true`
    // was followed by a `grid focus-reclaim` - a header gain the grid never asked
    // for, arriving right after a press had successfully put focus on the cell
    // the viewer aimed at. The reclaim is not wrong about what it saw; it is
    // wrong about what it means. A landing is not complete when requestFocus()
    // returns - the reveal scroll then re-composes the row, the focused cell's
    // node is replaced, and the platform re-seats focus by picking the screen's
    // first focusable subtree, which is the header. For a short window after a
    // press, that gain is the press still settling, so the grid puts focus back
    // on the target cheaply (no scroll, no reclaim line) instead of treating it
    // as a loss.
    var pressOwnsLanding by remember { mutableStateOf(false) }
    var pressLandingToken by remember { mutableStateOf(0) }
    // Regains within one press's window: bounded so a target that cannot be
    // asked cannot turn the settle window into a loop.
    var pressRegains by remember { mutableStateOf(0) }

    LaunchedEffect(pressLandingToken) {
        if (pressLandingToken == 0) return@LaunchedEffect
        delay(PRESS_OWN_MS)
        pressOwnsLanding = false
    }

    val rowListState = rememberLazyListState()
    val walkState = remember {
        derivedStateOf { focusWalkActive || rowListState.isScrollInProgress }
    }
    val gridRowHeight = guideGridRowHeightDp(LocalDensity.current.fontScale).dp
    val timeScroll = rememberScrollState()
    // F7.3 (smoothness round 2): rows read the clock through this state only
    // where they need it, so a 30s tick does not recompose every row.
    val nowMsState = rememberUpdatedState(nowMs)
    val sidebarState = rememberLazyListState()
    val cellRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val channelRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val sidebarRequesters = remember { mutableMapOf<String, FocusRequester>() }

    // Guide scroll/walk frames in COPY DIAGNOSTICS (spec 2026-12-08, F5). The
    // TV grid had no `frame:` line at all - the 2026-12-08 paste that reported
    // "scrolling through the guide is all messed up" carried no guide frame
    // measurement, so any claim about it was an argument from code shape. The
    // scroll line covers the row fling; the walk line covers the D-pad walk the
    // viewer actually makes (a focus step inside a rail moves no scroll state),
    // and both carry the decode-during-frame counts the session already keeps.
    TrackScrollFrames(label = "guide", state = rowListState)
    TrackFocusSteps(label = "guide", step = { focusedCellId ?: focusedRow })

    // The row models are reused across page merges (round four F6a). Dig four
    // put this list under a `remember` keyed on items + programs + window, which
    // sounds like a cache but is not one: a page answer carries new list
    // identities, so the key changes and EVERY channel's model is allocated
    // again - hundreds of objects per merge - and each one that comes out new
    // makes its row recompose even though its cells are the very same lists the
    // per-channel memo handed back. Keeping the models and reusing the one whose
    // item and cells are unchanged is what makes a merge cost the channels it
    // carried rather than the whole lineup.
    val previousRows = remember { mutableMapOf<String, GridRowModel>() }
    val rows = remember(items, programsVersion, window) {
        val next = ArrayList<GridRowModel>(items.size)
        items.forEach { item ->
            val channelKey = gridChannelKey(item)
            val programs = programsByChannel[item.channel.id].orEmpty()
            val existing = previousRows[channelKey]
            // Unchanged inputs reuse the exact model, and with it the very cell
            // list the row already has; only a channel whose programs or window
            // actually moved becomes a new model. The inputs travel ON the model
            // now: comparing them used to need a per-channel side table, and the
            // build still called GuideRowCellMemo for every channel that missed
            // it - a full rowCells rebuild for most of a five-figure lineup. A
            // new model builds nothing until its cells are read (see
            // [GridRowModel]).
            next += if (
                existing != null &&
                existing.item == item &&
                existing.window == window &&
                existing.programs == programs
            ) {
                existing
            } else {
                GridRowModel(
                    item = item,
                    channelKey = channelKey,
                    programs = programs,
                    window = window,
                )
            }
        }
        previousRows.clear()
        next.forEach { row -> previousRows[row.channelKey] = row }
        next
    }

    /**
     * Brings [cell] into the axis' window - the move every cell handoff makes,
     * direct or pending, so the two paths look the same.
     *
     * It used to put the cell's left edge at the viewport's left edge on every
     * press, which is a reveal only when the cell was coming in from the right:
     * a step to a cell that was already on screen slid the whole schedule by
     * that cell's width under a D-pad that had asked to move one programme
     * sideways, and the animation is what disposed cells under the focus and fed
     * the header's steals. [revealScrollTargetPx] answers "does this need to
     * move, and by how little": null is the common answer and does nothing at
     * all, so the guide scrolls when the viewer reaches an edge and otherwise
     * stays where they put it (field 2026-12-07, TCL: "scrolling through the
     * guide cells is still a little wonky").
     */
    suspend fun scrollTimeTo(row: GridRowModel, cell: GridCell, animate: Boolean) {
        // A stale landing from before an axis re-anchor must not drag the axis
        // back to a cell the new window no longer shows (spec 2026-12-16, F1).
        if (cell.endUtcMillis <= window.startUtcMillis ||
            cell.startUtcMillis >= window.endUtcMillis
        ) {
            return
        }
        val startDp = row.cells.takeWhile { it.id != cell.id }
            .sumOf { cellWidthDp(it.startUtcMillis, it.endUtcMillis) }
        val widthDp = cellWidthDp(cell.startUtcMillis, cell.endUtcMillis)
        val startPx = with(density) { startDp.dp.toPx() }.toInt()
        val endPx = with(density) { (startDp + widthDp).dp.toPx() }.toInt()
        val target = revealScrollTargetPx(
            cellStartPx = startPx,
            cellEndPx = endPx,
            scrollPx = timeScroll.value,
            viewportPx = timeScroll.viewportSize,
            maxScrollPx = timeScroll.maxValue
        ) ?: return
        if (animate) timeScroll.animateScrollTo(target) else timeScroll.scrollTo(target)
    }

    // F3e: the per-cell requester map is pruned to the live set, exactly as the
    // list's row map is. A cell that leaves the window leaves; one that returns
    // is recreated.
    //
    // 2026-12-07: this is the DATA half of the rule. A cell that stays in the rows
    // but leaves the row's composed slice keeps its id here, and a row recycled
    // out of the grid's lazy column keeps its key - so "there is an entry" used to
    // outlive "there is a node". The composition answers that half itself now:
    // every node files and withdraws its own requester through
    // [RegisterGridRequester].
    LaunchedEffect(rows) {
        // F1.2 (spec 2026-12-17): publish -> first row composed span.
        if (rows.isNotEmpty()) {
            com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markComposeRows()
        }
        // Only a row whose cells were BUILT can hold a cell node, so only those
        // contribute live ids - and asking every row for its cells here would
        // have forced the whole lineup to build them on every window slide,
        // which is exactly what the lazy build exists to avoid (2026-12-07).
        val liveCells = HashSet<String>(cellRequesters.size * 2)
        rows.forEach { row ->
            if (row.cellsBuilt) row.cells.forEach { liveCells += it.id }
        }
        cellRequesters.keys.retainAll(liveCells)
        channelRequesters.keys.retainAll(rows.mapTo(HashSet()) { it.channelKey })
        sidebarRequesters.keys.retainAll(groups.toHashSet())
    }

    // The rows the grid keeps loaded: what is on screen plus a page of lookahead
    // in the scroll direction, capped by the same 80-row request size the list
    // uses (F1a). One call per page, not per row.
    // Batch 2: snapshotFlow window trigger. Reading firstVisibleItemIndex as an
    // effect key made every row scroll recompose the whole grid root.
    LaunchedEffect(rows, window) {
        if (rows.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            rowListState.firstVisibleItemIndex to
                rowListState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
        }
            .distinctUntilChanged()
            .collectLatest { (first, visible) ->
                val start = (first - 1).coerceAtLeast(0)
                val end = (first + visible + GuideGrid.LOOKAHEAD_ROWS).coerceAtMost(rows.size)
                val ids = rows.subList(start, end).map { it.item.channel.id }
                if (ids.isNotEmpty()) onRequestWindow(ids, window.startUtcMillis, window.endUtcMillis)
            }
    }

    // F2a: the grid follows now on its own - the NOW button is gone (F2b) and
    // this is what replaced it. On the tick that carries the clock past a
    // window's right edge the axis slides one page and focus re-anchors on the
    // focused row's live program, through the same path the button used to
    // drive. The rule itself is [autoFollowWindow]: only a window the clock has
    // just left follows, so a viewer paged away is never yanked, and the
    // guide's schedule end still stops the axis.
    var autoFollowedEdgeMs by remember { mutableStateOf(0L) }
    LaunchedEffect(nowMs, window.endUtcMillis, scheduleEndMs) {
        if (autoFollowedEdgeMs == window.endUtcMillis) return@LaunchedEffect
        val next = autoFollowWindow(
            window = window,
            nowUtcMillis = nowMs,
            windowHours = GRID_SPAN_HOURS,
            scheduleEndMs = scheduleEndMs,
        ) ?: return@LaunchedEffect
        autoFollowedEdgeMs = window.endUtcMillis
        window = next
        // The window is on live time again, so the hour rollover may resume
        // anchoring it.
        pagedByViewer = false
        focusLiveOnNextWindow = true
    }

    // 2026-11-26: the window is opened on the hour once, and for hours nothing
    // moves it - so a guide opened at 1 AM still read 1-7 AM at 2 AM, ruler and
    // left edge included, while the now-line ticked inside it. On the tick that
    // crosses an hour this re-anchors the fresh window (same span, new hour),
    // through the same focus re-anchor the edge follow uses, so the focused
    // row's live cell is what the viewer lands on. The rule is
    // [hourRolloverWindow]: a viewer who paged keeps their window.
    LaunchedEffect(nowMs, window.startUtcMillis) {
        val next = hourRolloverWindow(
            window = window,
            nowUtcMillis = nowMs,
            windowHours = GRID_SPAN_HOURS,
            viewerPaged = pagedByViewer,
        ) ?: return@LaunchedEffect
        pagedByViewer = false
        window = next
        focusLiveOnNextWindow = true
    }

    LaunchedEffect(focusLiveOnNextWindow, rows) {
        if (!focusLiveOnNextWindow) return@LaunchedEffect
        focusLiveOnNextWindow = false
        val row = rows.getOrNull(focusedRow) ?: return@LaunchedEffect
        val live = row.cells.firstOrNull {
            !it.isGap && nowMs >= it.startUtcMillis && nowMs < it.endUtcMillis
        } ?: row.cells.firstOrNull { !it.isGap } ?: return@LaunchedEffect
        pendingFocus = GridPendingFocus(focusedRow, live.id, channelFocus = false)
    }

    // A guide whose schedule now ends before the window opens must not leave the
    // grid pointing at time that no longer exists.
    LaunchedEffect(scheduleEndMs, window.startUtcMillis) {
        val end = scheduleEndMs ?: return@LaunchedEffect
        if (window.startUtcMillis >= end) {
            window = GridWindow.opening(System.currentTimeMillis())
            // A fresh open: the viewer has not paged the window they are on.
            pagedByViewer = false
        }
    }

    // Focus drives scroll on both axes, and only focus does (F3c). The pending
    // target is requested after a frame so the row and the cell exist.
    //
    // THE LANDING IS KEYED ON THE TARGET ALONE, and reads the live rows through
    // this (2026-12-07, the 0.9.692 field paste). `rows` is rebuilt by every
    // guide answer - it is `remember(items, programsVersion, window)` - so
    // keying this effect on it meant that a page arriving while a landing ran
    // RESTARTED the effect, which then read the `pendingFocus = null` this one
    // had just written and returned. Silent: no landing, no retry, no
    // `pending-giveup` line, and the press was already consumed. That is what
    // six identical right presses on one row look like from the couch, from
    // here as `channel-right ... requester=false direct=false fallback=true`
    // six times with no give-up between them: every retry was aborted by the
    // next answer, and the row the viewer wanted was the one whose cells had
    // not been composed yet.
    val liveRows by rememberUpdatedState(rows)
    LaunchedEffect(pendingFocus) {
        val target = pendingFocus ?: return@LaunchedEffect
        pendingFocus = null
        if (target.rowIndex !in liveRows.indices) return@LaunchedEffect

        landingInFlight = true
        activeLandingTarget = target

        val row = liveRows[target.rowIndex]
        val edge = target.edgeUtcMillis
        val cell =
            when {
                edge != null -> cellAtEdge(row.cells, edge)
                target.landing == GridLanding.FIRST -> row.cells.firstOrNull { !it.isGap }
                target.landing == GridLanding.LAST -> row.cells.lastOrNull { !it.isGap }
                else -> target.cellId?.let { id -> row.cells.firstOrNull { it.id == id } }
            }?.let { resolved -> landingCell(row.cells, resolved) }
        // A page landing names no cell: which one it lands on is a question
        // about the rows the page PRODUCES, and those can still be arriving
        // while this runs. Asked again on every attempt rather than frozen at
        // the first frame, so a landing follows its own page instead of asking
        // a cell from the window it just left.
        fun liveLandingCell(): GridCell? =
            when {
                edge != null ->
                    liveRows.getOrNull(target.rowIndex)?.cells?.let { cellAtEdge(it, edge) }
                target.landing == GridLanding.FIRST ->
                    liveRows.getOrNull(target.rowIndex)?.cells?.firstOrNull { !it.isGap }
                target.landing == GridLanding.LAST ->
                    liveRows.getOrNull(target.rowIndex)?.cells?.lastOrNull { !it.isGap }
                else -> null
            }

        var attempts = 0
        var requesterSeen = false
        var landed = false
        pendingScrollCellId = cell?.id
        pendingScrollRow = target.rowIndex
        // Batch 2: request-first. A target already composed is asked BEFORE any
        // scroll, so a visible step costs no animation and no retry frames.
        val rowOnScreen = rowListState.layoutInfo.visibleItemsInfo.any {
            it.index == target.rowIndex
        }
        val fastAskCell = liveLandingCell() ?: cell
        val fastRequester = when {
            target.channelFocus -> channelRequesters[row.channelKey]
            fastAskCell != null -> cellRequesters[fastAskCell.id]
            target.landing != null -> channelRequesters[row.channelKey]
            else -> null
        }
        if (fastRequester != null) requesterSeen = true
        if (rowOnScreen && fastRequester != null &&
            runCatching { fastRequester.requestFocus() }.getOrDefault(false)
        ) {
            focusedRow = target.rowIndex
            focusedCellId = fastAskCell?.id
            landed = true
            GuideTrace.note(
                "grid landing-fast row=${target.rowIndex} cell=${fastAskCell?.id} " +
                    "edge=${target.edgeUtcMillis ?: "none"}"
            )
        }
        try {
            // Inside the try, with everything else that can suspend: the row's
            // own scroll is the first place this landing can be cancelled, and
            // [landingInFlight] has to be cleared however it ends.
            if (!landed) {
                // Batch 2: pending-path snap. The old animateScrollToItem made a
                // held direction restart the animation and starve the landing.
                rowListState.scrollToItem(target.rowIndex)
                // A page has already moved the axis; animating the time scroll after
                // it would draw the old window sliding past on the way to the new one.
                if (cell != null) scrollTimeTo(row, cell, animate = false)

                // The window composes the handoff's target while this runs, so the
                // retry below has a node to ask from the first frame after the scroll.
                while (!landed && attempts < PENDING_FOCUS_ATTEMPTS) {
                    val askCell = liveLandingCell() ?: cell
                    val requester = when {
                        target.channelFocus -> channelRequesters[row.channelKey]
                        askCell != null -> cellRequesters[askCell.id]
                        // A landing the new window cannot honour (a row with no
                        // program in it) falls back to the channel column, which is
                        // always composed, rather than to no focus at all.
                        target.landing != null -> channelRequesters[row.channelKey]
                        else -> null
                    }
                    if (requester != null) requesterSeen = true
                    if (requester != null &&
                        runCatching { requester.requestFocus() }.getOrDefault(false)
                    ) {
                        focusedRow = target.rowIndex
                        focusedCellId = askCell?.id
                        landed = true
                        // A landing that worked used to be silent, so a paste could
                        // not tell "landed where the press meant" from "landed
                        // somewhere" (spec 2026-12-08, F2/F3).
                        GuideTrace.note(
                            "grid landing row=${target.rowIndex} cell=${askCell?.id} " +
                                "edge=${target.edgeUtcMillis ?: "none"} attempts=$attempts"
                        )
                        break
                    }
                    withFrameNanos { }
                    attempts++
                }
            } else if (cell != null) {
                // Keep the axis landed on the cell whose focus was asked above.
                scrollTimeTo(row, cell, animate = false)
            }
        } finally {
            pendingScrollRow = null
            pendingScrollCellId = null
            landingInFlight = false
            activeLandingTarget = null
        }
        if (landed) return@LaunchedEffect
        // 2026-12-05: a GIVE-UP USED TO LEAVE FOCUS NOWHERE, and "nowhere" is
        // not a state a viewer can see: the next focus pass picks the screen's
        // first focusable subtree, which is the guide's header - the field's
        // "scrolling the guide cells, focus jumped to the eye/sports/search
        // buttons". The row's own channel cell is composed whenever the row is,
        // and the first row on screen is always composed, so the press still
        // lands INSIDE the grid; the line names which row took it. A reclaim of
        // null is the honest case where even that had no attached node.
        val homeRows = listOfNotNull(
            rows.getOrNull(target.rowIndex),
            rows.getOrNull(rowListState.firstVisibleItemIndex.coerceIn(0, rows.lastIndex))
        )
        var reclaimed: String? = null
        for (home in homeRows) {
            val requester = channelRequesters[home.channelKey] ?: continue
            if (!runCatching { requester.requestFocus() }.getOrDefault(false)) continue
            val index = rows.indexOfFirst { it.channelKey == home.channelKey }.coerceAtLeast(0)
            focusedRow = index
            focusedCellId = null
            focusHome = GridFocusHome.CHANNEL
            reclaimed = "channel row=$index"
            break
        }
        // F1c: the retry is the fallback, not a silent end. A handoff that dies
        // without a line is the bug this spec is about - the press was consumed
        // and nothing moved, and the log said nothing either.
        val guideLine = "grid handoff pending-giveup row=${target.rowIndex} cell=${target.cellId} " +
            "channel=${target.channelFocus} requester=$requesterSeen attempts=$attempts " +
            "reclaim=${reclaimed ?: "none"}"
        Log.i(
            "GUIDE",
            guideLine
        )
        GuideTrace.note(guideLine)
    }

    // F1b: the sidebar has to be composed before its requester can take focus,
    // so LEFT from a channel posts a target and this effect lands it - the same
    // retry shape as the grid's own pendingFocus, and it says so when it gives
    // up (F2c: a handoff that dies silently is the whole bug).
    LaunchedEffect(pendingSidebarFocus, sidebarVisible, groups, selectedGroup) {
        if (!pendingSidebarFocus || !sidebarVisible) return@LaunchedEffect
        val groupIndex = groups.indexOf(selectedGroup).coerceAtLeast(0)
        val label = groups.getOrNull(groupIndex)
        var scrolled = false
        var landed = false
        var attempts = 0
        while (attempts < 8) {
            val requester = label?.let { sidebarRequesters[it] }
            if (requester != null && runCatching { requester.requestFocus() }.getOrDefault(false)) {
                landed = true
                break
            }
            // GUIDE-LEFT F1: the map can hold an entry for a row that cannot
            // answer - filed before the sidebar was hidden, or left behind when
            // the LazyColumn disposed it as it scrolled away - and the field
            // paste shows exactly that: requester=true, direct=false, then eight
            // retries against the same detached node. No number of asks revives
            // it, because the retry has no compose step. This is the entry
            // grab's step, copied: the first failed ask is the signal that the
            // row is not there, so it is scrolled into place, and the ask after
            // the next frame sees the fresh requester it files.
            //
            // Guarded on attempt 0 and on the ask having failed, not on
            // [LazyListState.layoutInfo]: a sidebar that has just been hidden
            // can still report its last layout, and a selection that is on
            // screen is not scrolled at all.
            if (attempts == 0) {
                sidebarState.scrollToItem(groupIndex)
                scrolled = true
            }
            withFrameNanos { }
            attempts++
        }
        pendingSidebarFocus = false
        if (landed) focusHome = GridFocusHome.SIDEBAR
        // GUIDE-LEFT F4: `scrolled` says whether the compose step ran, so a paste
        // can tell a handoff that landed on its first ask from one that only
        // landed after the row was brought back - the two cases this line used
        // to conflate, and the reason eight failed attempts looked identical to
        // eight attempts against a row that was never there.
        val guideLine = "grid handoff channel->sidebar group=$label landed=$landed " +
            "attempts=$attempts scrolled=$scrolled"
        Log.i(
            "GUIDE",
            guideLine
        )
        GuideTrace.note(guideLine)
    }

    // 2026-12-05: a header gain the grid did NOT ask for. This is the field's
    // "scrolling through the guide cells, I'm still losing focus to the top
    // grid / eye / sports / search button": the header is the screen's first
    // focusable subtree, so a focus pass that has to pick a node - a focused
    // cell disposed under a scroll, a handoff that gave up, the framework
    // restarting focus - lands there rather than nowhere, and the viewer never
    // pressed Up.
    //
    // The reclaim goes back through [GridPendingFocus], i.e. the SAME landing
    // every press uses: the remembered row is scrolled into place, the remembered
    // cell is asked for with the usual retries, and a reclaim that cannot land
    // still ends on that row's channel cell rather than in silence. [headerHandoff]
    // is the one gain that is expected - an Up out of the first row, the channel
    // column's first row or the sidebar's first group - and it is consumed here,
    // exactly once, so the header stays reachable.
    //
    // Its OWN effect, above the header return's: the return's pinned shape (one
    // exit per landed path, geometry for the rest) is not this effect's to
    // widen.
    LaunchedEffect(headerGainSignal) {
        if (headerGainSignal <= 0) return@LaunchedEffect
        if (headerHandoff) {
            headerHandoff = false
            headerVisitHeld = true
            GuideTrace.note("grid header gain asked signal=$headerGainSignal")
            return@LaunchedEffect
        }
        // 2026-12-07: the visit the grid opened is still open, so this gain is
        // the viewer walking along the buttons they asked to reach - the D-pad
        // is where they just put it. Reclaiming here was the field's "Right
        // from the list button sends me back into the cells".
        if (headerVisitHeld) return@LaunchedEffect
        // A press's own landing owns focus while it runs - see [landingInFlight].
        if (landingInFlight) return@LaunchedEffect
        // The grid never held focus: nothing was lost (a list->grid toggle keeps
        // the header toggle focused, by design), so there is nothing to reclaim.
        if (!gridOwnedFocus || rows.isEmpty()) return@LaunchedEffect
        // A press that has just landed still owns focus (spec 2026-12-08, F2).
        // The gain here is the platform re-seating focus after the reveal
        // replaced the cell's node - not a loss the viewer caused - so put focus
        // straight back on the press's own target: one request, no scroll, and
        // no reclaim line. If that cheap ask fails the window is closed and the
        // ordinary repair below runs exactly once, so this cannot loop.
        if (pressOwnsLanding) {
            val ownRow = focusedRow.coerceIn(0, rows.lastIndex)
            val ownCell = focusedCellId?.let { id ->
                rows.getOrNull(ownRow)?.cells?.firstOrNull { it.id == id }
            }
            val ownRequester = ownCell?.let { cellRequesters[it.id] }
                ?: rows.getOrNull(ownRow)?.let { channelRequesters[it.channelKey] }
            val direct = ownRequester != null &&
                runCatching { ownRequester.requestFocus() }.getOrDefault(false)
            pressRegains += 1
            GuideTrace.note(
                "grid focus-regain signal=$headerGainSignal row=$ownRow " +
                    "cell=${ownCell?.id} direct=$direct regain=$pressRegains reason=press-own"
            )
            if (direct) return@LaunchedEffect
            pressOwnsLanding = false
        }
        // The sidebar is its own home (F1e): a reclaim while the viewer was in
        // the group list belongs back there, not in a grid row.
        if (sidebarVisible && focusHome == GridFocusHome.SIDEBAR) {
            pendingSidebarFocus = true
            val guideLine = "grid focus-reclaim signal=$headerGainSignal home=sidebar " +
                "reason=asked"
            Log.i(
                "GUIDE",
                guideLine
            )
            GuideTrace.note(guideLine)
            return@LaunchedEffect
        }
        val rowIndex = focusedRow.coerceIn(0, rows.lastIndex)
        val cell = focusedCellId?.let { id ->
            rows.getOrNull(rowIndex)?.cells?.firstOrNull { it.id == id }
        }
        // What the gain says about the focus that was lost (spec 2026-12-08,
        // F2). The header is where the platform puts focus when it has to pick a
        // node, and the evidence available here separates the two ways that can
        // happen: the remembered cell is still in its row and can be asked
        // (revocation - something took focus from a live node), or it is gone
        // from the rebuilt window (disposal - the focused node was composed
        // away), or there is no remembered cell at all (unknown). A paste with
        // reason=unknown after an ordinary press is a bug report, not a datum.
        val reclaimReason = when {
            cell != null -> "revocation"
            focusedCellId != null -> "disposal"
            else -> "unknown"
        }
        // 2026-12-05: the reclaim asks the remembered cell DIRECTLY first. The
        // pending landing below is a scroll - it animates the row list and the
        // time axis - and the field paste showed the reclaim running three to
        // five times on one press: every one of those re-scrolled the grid to a
        // cell the viewer was already on, which is the grid "scrolling the
        // cells" under no press at all. The cell of a reclaim is the one focus
        // was just on, so it is composed and its requester is attached; one ask
        // puts the D-pad back in the same frame. The pending landing stays for
        // the case it exists for - a home that has to be scrolled into place.
        val directRequester = cell?.let { cellRequesters[it.id] }
        if (directRequester != null &&
            runCatching { directRequester.requestFocus() }.getOrDefault(false)
        ) {
            focusHome = GridFocusHome.CELL
            pendingFocus = null
            val guideLine = "grid focus-reclaim signal=$headerGainSignal row=$rowIndex " +
                "cell=${cell.id} home=cell direct=true reason=$reclaimReason"
            Log.i(
                "GUIDE",
                guideLine
            )
            GuideTrace.note(guideLine)
            return@LaunchedEffect
        }
        // 2026-12-07: the CHANNEL column is asked in that same frame. A gain that
        // arrives while the viewer is on a channel's name (or while the cell they
        // were on is gone from the window, which a page makes of every cell id)
        // used to fall straight through to the pending landing - a scroll of the
        // row list plus frame-by-frame retries. On the TCL paste that was four
        // `home=channel direct=false` reclaims with nothing between them: each one
        // was cancelled mid-flight by the next press, so focus never left the
        // header and the viewer could not D-pad their way back into the grid. The
        // channel cell of the focused row is composed whenever the row is, so the
        // ask is one synchronous call and needs neither the scroll nor the retry.
        // The remembered cell still wins when it is composed (above); this is
        // where the D-pad lands when it is not.
        val channelRequester = rows.getOrNull(rowIndex)?.let { channelRequesters[it.channelKey] }
        if (channelRequester != null &&
            runCatching { channelRequester.requestFocus() }.getOrDefault(false)
        ) {
            focusHome = GridFocusHome.CHANNEL
            focusedCellId = null
            pendingFocus = null
            val guideLine = "grid focus-reclaim signal=$headerGainSignal row=$rowIndex " +
                "cell=${cell?.id} home=channel direct=true reason=$reclaimReason"
            Log.i(
                "GUIDE",
                guideLine
            )
            GuideTrace.note(guideLine)
            return@LaunchedEffect
        }
        pendingFocus = GridPendingFocus(rowIndex, cell?.id, channelFocus = cell == null)
        val guideLine = "grid focus-reclaim signal=$headerGainSignal row=$rowIndex " +
            "cell=${cell?.id} home=${if (cell == null) "channel" else "cell"} direct=false " +
            "reason=$reclaimReason"
        Log.i(
            "GUIDE",
            guideLine
        )
        GuideTrace.note(guideLine)
    }

    // The Up-to-header ask, retried (2026-12-06). Runs on its own effect so the
    // press that raised it answers immediately: the first ask is synchronous (the
    // header is usually attached, and a press that works should not cost a
    // frame), and only a miss enters the frame loop. [headerHandoff] is armed
    // BEFORE the loop - the gain can be delivered inside a successful ask - and
    // cleared at the end if nothing ever landed, so an Up that could not land
    // does not swallow the NEXT loss the reclaim exists for.
    LaunchedEffect(headerFocusAsks) {
        if (headerFocusAsks <= 0) return@LaunchedEffect
        var landed = false
        var attempts = 0
        while (!landed && attempts < PENDING_FOCUS_ATTEMPTS) {
            awaitFrame()
            landed =
                runCatching { headerFocusRequester.requestFocus() }.getOrDefault(false)
            attempts++
        }
        if (!landed) headerHandoff = false
        val guideLine = "grid header focus asks=$headerFocusAsks attempts=$attempts " +
            "landed=$landed"
        Log.i(
            "GUIDE",
            guideLine
        )
        GuideTrace.note(guideLine)
    }

    // F1e: Down out of the header returns to the last focus home - the sidebar
    // row while it is showing, otherwise the channel or cell the viewer was on
    // (a hidden sidebar stays hidden). The handoff remembers which of the two
    // grid homes it was, instead of always assuming the sidebar.
    //
    // HEADER-TRAP spec F2: the return now lands ITSELF, and says so. The field
    // report was a DOWN that stayed on the same header button: the press was
    // claimed and the old shape only ever posted an async target, so a home
    // whose requester was not composed yet ended in silence with focus still
    // on the header. Three paths, in order:
    //
    //  direct    - ask the remembered home's requester right now (it is
    //              composed in the reported case),
    //  fallback  - the pending shape: scroll the row into place and retry the
    //              requester for a few frames,
    //  geometric - neither landed, so hand the direction to the platform's
    //              focus search; the press is already ours, and this is the
    //              one path that cannot leave focus on the header.
    //
    // One GUIDE line per return names the home, the path and the target.
    val focusManager = LocalFocusManager.current
    LaunchedEffect(returnFocusSignal, sidebarVisible) {
        if (returnFocusSignal <= 0) return@LaunchedEffect
        val rowIndex = focusedRow.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
        val onCell = focusHome == GridFocusHome.CELL && focusedCellId != null
        val cell = if (onCell) {
            rows.getOrNull(rowIndex)?.cells?.firstOrNull { it.id == focusedCellId }
        } else {
            null
        }
        // The home focus LEFT, not the home that happens to be visible (spec
        // 2026-12-08): the 0.9.718 paste had a Down from the header landing in
        // the sidebar for a viewer who had been walking cells, because the
        // sidebar wins whenever it is showing - and it is showing again by the
        // time the header holds focus. [headerReturnHome] is the table; the
        // sidebar is only a home for a viewer who was in it.
        val home = headerReturnHome(
            fromSidebar = focusHome == GridFocusHome.SIDEBAR,
            sidebarVisible = sidebarVisible,
            hasFocusedCell = cell != null
        )
        val label = groups.getOrNull(groups.indexOf(selectedGroup).coerceAtLeast(0))

        // The target's requester, or null while that target is not composed.
        fun requesterFor(kind: String): FocusRequester? = when (kind) {
            "sidebar" -> label?.let { sidebarRequesters[it] }
            "cell" -> cell?.let { cellRequesters[it.id] }
            else -> rows.getOrNull(rowIndex)?.let { channelRequesters[it.channelKey] }
        }

        val target = when (home) {
            "sidebar" -> "sidebar group=$label"
            "cell" -> "cell row=$rowIndex cell=${cell?.id}"
            else -> "channel row=$rowIndex"
        }

        fun landHome() {
            // Focus is where it was asked to go, so the pending effects have
            // nothing left to do and must not also fire.
            pendingSidebarFocus = false
            pendingFocus = null
            focusHome = when (home) {
                "sidebar" -> GridFocusHome.SIDEBAR
                "cell" -> GridFocusHome.CELL
                else -> GridFocusHome.CHANNEL
            }
        }

        val wanted = requesterFor(home)
        if (wanted != null && runCatching { wanted.requestFocus() }.getOrDefault(false)) {
            landHome()
            val guideLine = "grid handoff header->grid signal=$returnFocusSignal $target " +
                "direct=true landed=$home"
            Log.i(
                "GUIDE",
                guideLine
            )
            GuideTrace.note(guideLine)
            return@LaunchedEffect
        }

        var attempts = 0
        var landed = false
        while (attempts < HEADER_RETURN_ATTEMPTS) {
            val requester = requesterFor(home)
            if (requester != null &&
                runCatching { requester.requestFocus() }.getOrDefault(false)
            ) {
                landed = true
                break
            }
            // A row that has to scroll into place has no requesters until it
            // composes, so the fallback scrolls it first, once.
            if (attempts == 0 && home != "sidebar" && rowIndex in rows.indices) {
                if (!reducedMotion) rowListState.animateScrollToItem(rowIndex)
                else rowListState.scrollToItem(rowIndex)
            }
            withFrameNanos { }
            attempts++
        }
        if (landed) {
            landHome()
            val guideLine = "grid handoff header->grid signal=$returnFocusSignal $target " +
                "direct=false fallback=true landed=$home attempts=$attempts"
            Log.i(
                "GUIDE",
                guideLine
            )
            GuideTrace.note(guideLine)
            return@LaunchedEffect
        }

        // F2b: never end with focus on the header. Geometry is the last
        // resort; the line records that it ran, landed or not.
        pendingSidebarFocus = false
        pendingFocus = null
        val moved = runCatching {
            focusManager.moveFocus(FocusDirection.Down)
        }.getOrDefault(false)
        val guideLine = "grid handoff header->grid signal=$returnFocusSignal $target " +
            "direct=false fallback=false geometric=$moved attempts=$attempts"
        Log.i(
            "GUIDE",
            guideLine
        )
        GuideTrace.note(guideLine)
    }

    /**
     * The sidebar is away whenever focus is in the grid (F1a/F-E).
     *
     * Field report 2026-12-12 on v0.9.862: on the FIRST entry, RIGHT from All or
     * Recent moved focus into the grid and the sidebar stayed. Only [enterGrid]
     * ever asked for the hide, and it is the arm a press reaches only when focus
     * sits on a SIDEBAR row. When the entry grab had to fall back to the channel
     * column (the group row's requester was not attached yet), the press arrived
     * in the channel column instead: `onChannelKey` moved focus into a cell and
     * no one asked for the hide, so the sidebar stayed under a grid that already
     * had focus. Every later entry worked because the grab had landed the row.
     *
     * So the hide belongs to the MOVE INTO THE GRID, not to one of the arms that
     * makes it: every path that puts focus in the channel column or a cell asks,
     * and asking twice in one press is free because the second call sees the
     * sidebar already gone. One trace line per ask names the path.
     */
    fun collapseSidebarForGrid(why: String) {
        if (!sidebarVisible) return
        onSidebarVisibleChange(false)
        GuideTrace.note("grid collapse why=$why sidebarHidden=true")
    }

    /**
     * F3 (2026-12-12, Kenny): make the time axis current at the moments it must
     * be - guide entry and the sidebar->grid Right.
     *
     * The field report: moving up and down the channel list showed the right
     * programmes, but Right into the grid opened on 12 PM at 14:04. The window is
     * opened once (`remember { GridWindow.opening(nowMs) }`), and
     * [hourRolloverWindow] only rolls a window exactly ONE hour behind - a guide
     * composed at noon and entered two hours later is "a viewer who has been away"
     * by that rule and is deliberately left alone. So the axis stayed at noon and
     * the first visible cell was a cell an hour past its end.
     *
     * A viewer who paged keeps their window ([pagedByViewer]); this only moves an
     * axis the clock has left, and never forward past the hour that is live now.
     * It is not run on every press - entry and the collapse are the moments that
     * have to be current.
     */
    fun refreshAxisOnEntry(why: String, landed: String) {
        val now = System.currentTimeMillis()
        val nowLabel = DateFormats.time(now, DateFormats.CLOCK_24H)
        if (pagedByViewer) {
            GuideTrace.note("grid axis kept why=$why paged=true window=${window.startUtcMillis}")
            GuideAxisTrace.note(
                "guide.axis why=$why now=$nowLabel " +
                    "window=${DateFormats.time(window.startUtcMillis, DateFormats.CLOCK_24H)} " +
                    "paged=true scroll=${timeScroll.value} landed=kept"
            )
            return
        }
        val opening = GridWindow.opening(now)
        // Entry and sidebar-Right are fresh anchors: the window goes to the live
        // hour even when a previous session paged it forward (spec 2026-12-16, F1).
        if (opening != window) {
            window = opening
        }
        // Drop any stale landing and cancel the previous axis scroll so the
        // scroll-to-0 below is ordered before any landing scroll.
        pendingFocus = null
        pendingScrollCellId = null
        pendingScrollRow = null
        axisScrollJob?.cancel()
        axisScrollJob = scope.launch {
            timeScroll.scrollTo(0)
            GuideAxisTrace.note(
                "guide.axis why=$why now=$nowLabel " +
                    "window=${DateFormats.time(window.startUtcMillis, DateFormats.CLOCK_24H)} " +
                    "paged=$pagedByViewer scroll=${timeScroll.value} landed=$landed"
            )
        }
        GuideTrace.note(
            "grid axis why=$why now=$now window=${window.startUtcMillis} " +
                "scroll=${timeScroll.value} cell=${focusedCellId}"
        )
    }

    /**
     * A RIGHT pressed on the group sidebar while the guide had no rows yet.
     *
     * Declared here, honoured by the effect below [enterGrid] - the first rows that
     * arrive enter the grid and the sidebar goes away with the move. Cleared either
     * way, so a deferred press can never fire twice.
     */
    var pendingGridEntry by remember { mutableStateOf(false) }
    // B4: after an in-player category switch, land on the playing channel
    // when the new category carries it; otherwise on its first row.
    var pendingEntryChannelKey by remember { mutableStateOf<String?>(null) }

    // ENTRY-FOCUS F1b/F1c: the grab itself - the list's entry loop, for the
    // grid. Keyed on (armed, rows) because the rows do not exist when the grid
    // first composes on a straight entry: the window request fills them a
    // moment later, so a one-shot grab at composition time would ask for a
    // requester that is not attached and fail exactly like the in-grid moves
    // that used to die silently. The armed flag is consumed either way, so the
    // grab is for guide entry and cannot re-fire mid-session (F1a).
    LaunchedEffect(entryFocusArmed, rows) {
        if (!entryFocusArmed || rows.isEmpty()) return@LaunchedEffect

        // F2b: a header return or an in-grid handoff in flight owns focus in
        // those moments; the grab stands down for good rather than racing it.
        //
        // F6 (spec 2026-12-10): a PRESS owns focus too. If the viewer moved
        // before the grab landed, moving them back would be the same bug the
        // reclaim rules exist to prevent - viewer input wins.
        if (pendingFocus != null || pendingSidebarFocus || returnFocusSignal > 0 ||
            pressOwnsLanding
        ) {
            // F3b: which guard fired used to be invisible - a grab that stood
            // down for a handoff in flight looked exactly like a grab that
            // never armed at all, and the first-enter repro cannot be read
            // without that distinction.
            val guard = when {
                pendingFocus != null -> "pendingFocus"
                pendingSidebarFocus -> "pendingSidebarFocus"
                pressOwnsLanding -> "viewerPress"
                else -> "returnFocusSignal=$returnFocusSignal"
            }
            GuideTrace.note("grid entry-focus stood-down $guard")
            onEntryFocusDone()
            return@LaunchedEffect
        }

        // F6 (spec 2026-12-10) made entry land in the GRID, never in the
        // sidebar. REVERSED 2026-12-12 by Kenny: "I don't like how it starts me in
        // the channel list because then when I hit right it doesn't collapse the
        // groups bar like it's supposed to, so on entry should be on the group
        // sidebar." So entry lands on the SELECTED GROUP row. Right from there is
        // the existing onSidebarKey(DirectionRight) -> enterGrid path, which
        // collapses the sidebar - the interaction he expects. Do not "fix" this
        // back to `channel`: the sidebar is no longer reached only by a LEFT.
        //
        // F3 (2026-12-12): entry is the first of the two moments the axis has to be
        // current - the reporter's guide was composed two hours before he pressed
        // Right, and the first cell was still noon.
        pagedByViewer = false
        refreshAxisOnEntry(if (overlayMode) "overlay-entry" else "guide-entry", "live")
        if (overlayMode) {
            // Batch F (2026-12-19): the overlay is anchored at NOW in its first
            // painted frame. refreshAxisOnEntry reopens the window at the live
            // hour; scrollTo(0) is that window's left edge, so the now-line /
            // current program is already on screen before focus lands. Cancel
            // the posted refresh scroll first so there is no second move and no
            // visible slide after the landing. This is TV/ExoPlayer overlay
            // only (no MPV or phone overlay parity).
            axisScrollJob?.cancel()
            timeScroll.scrollTo(0)
        }

        // F3 (2026-12-16, amended Batch F 2026-12-19): the overlay is the one
        // entry-focus exception to the sidebar-first rule. The viewer came from
        // a playing channel, so the grid lands on that channel's CHANNEL COLUMN
        // with the sidebar collapsed - not in its now-cell. The cell airing now
        // is the target of Right from that column (onChannelKey), not of entry.
        val overlayRowIndex = if (overlayMode && overlayLandingChannelKey != null) {
            rows.indexOfFirst { it.channelKey == overlayLandingChannelKey }
        } else {
            -1
        }
        val overlayRow = rows.getOrNull(overlayRowIndex)
        if (overlayRow != null) {
            // The playing channel can be far down the lineup; bring its row into
            // the lazy column before asking for its channel requester. The time
            // scroll is not touched here: the now anchor above is the first-frame
            // position, including when the row has no current program or no EPG.
            rowListState.scrollToItem(overlayRowIndex)
            awaitFrame()
        }

        // A hidden sidebar or an empty group list has no row to hold focus, so
        // those entries keep the F6 landing on the channel column. Down-from-header
        // keeps its own return rule; this is guide entry only.
        val sidebarTarget = if (!overlayMode && sidebarVisible) {
            groups.getOrNull(groups.indexOf(selectedGroup).coerceAtLeast(0))
        } else {
            null
        }
        val firstRow = rows.first()
        var groupKey = sidebarTarget
        var home = when {
            overlayRow != null -> "channel"
            groupKey != null -> "sidebar"
            else -> "channel"
        }
        var target = when {
            overlayRow != null ->
                "channel home=channel row=$overlayRowIndex key=${overlayRow.channelKey}"
            groupKey != null -> "sidebar group=$groupKey"
            else -> "channel row=0 key=${firstRow.channelKey}"
        }

        fun requesterFor(): FocusRequester? = when {
            overlayRow != null -> channelRequesters[overlayRow.channelKey]
            groupKey != null -> sidebarRequesters[groupKey]
            else -> channelRequesters[firstRow.channelKey]
        }

        var attempts = 0
        var landed = false
        while (attempts < ENTRY_FOCUS_ATTEMPTS) {
            val requester = requesterFor()
            if (requester != null &&
                runCatching { requester.requestFocus() }.getOrDefault(false)
            ) {
                landed = true
                break
            }
            awaitFrame()
            attempts++
        }

        // The sidebar row can exist in `groups` while its requester has not
        // attached yet (the list composes after the first frame). Entry still has
        // to land somewhere: fall back to the channel column, exactly the F6
        // landing, rather than ending focusless.
        if (!landed && groupKey != null) {
            GuideTrace.note("grid entry-focus sidebar row never attached group=$groupKey")
            // The fallback lands the channel column, which is INSIDE the grid, so
            // the sidebar has no reason to stay on screen from here (2026-12-12).
            collapseSidebarForGrid("entry-sidebar-fallback")
            groupKey = null
            home = "channel"
            target = "channel row=0 key=${firstRow.channelKey} (sidebar fallback)"
            var channelAttempts = 0
            while (channelAttempts < ENTRY_FOCUS_ATTEMPTS) {
                val requester = requesterFor()
                if (requester != null &&
                    runCatching { requester.requestFocus() }.getOrDefault(false)
                ) {
                    landed = true
                    attempts += channelAttempts
                    break
                }
                awaitFrame()
                channelAttempts++
            }
            if (!landed) attempts += channelAttempts
        }

        if (landed) {
            focusedRow = if (overlayRow != null) overlayRowIndex else 0
            focusedCellId = null
            focusHome = when {
                groupKey != null -> GridFocusHome.SIDEBAR
                else -> GridFocusHome.CHANNEL
            }
            pendingSidebarFocus = false
            val guideLine = "grid entry-focus landed=$target attempts=$attempts " +
                "sidebar=$sidebarVisible overlay=$overlayMode" + " home=$home"
            Log.i("GUIDE", guideLine)
            GuideTrace.note(guideLine)
            // F7: the other half of `guide.entry interactive` - head rows are
            // marked by the window read; whoever lands second closes the line.
            GuideEntryTrace.markFocusLanded(
                when {
                    groupKey != null -> "sidebar"
                    else -> "channel"
                }
            )
        } else {
            // F1c: a still-dead entry has to be readable in COPY DIAGNOSTICS,
            // not silent - which is what the field report was.
            val guideLine = "grid entry-focus exhausted home=$home attempts=$attempts"
            Log.i("GUIDE", guideLine)
            GuideTrace.note(guideLine)
        }
        onEntryFocusDone()
    }

    // F1.4 (spec 2026-12-17): entry focus lands on the group sidebar as soon
    // as the sidebar composes, independent of program rows. This effect only
    // runs while rows are still empty; the original grab above keeps owning
    // the rows-present and cell/channel fallback cases.
    // A1: mark the sidebar's first composition without waiting on program
    // rows. This effect has no `rows` key, so the 9.7 s entry measured the
    // sidebar itself rather than the slowest query.
    LaunchedEffect(sidebarVisible, overlayMode) {
        if (sidebarVisible && !overlayMode) {
            GuideEntryTrace.markElapsed("sidebarCompose")
        }
    }

    LaunchedEffect(entryFocusArmed, rows, sidebarVisible) {
        if (sidebarVisible && !overlayMode) {
            GuideEntryTrace.markElapsed("sidebarCompose")
        }
        if (!entryFocusArmed || rows.isNotEmpty()) return@LaunchedEffect
        if (overlayMode || !sidebarVisible || groups.isEmpty()) return@LaunchedEffect
        val groupKey = groups.getOrNull(groups.indexOf(selectedGroup).coerceAtLeast(0))
            ?: return@LaunchedEffect
        if (pendingFocus != null || pendingSidebarFocus || returnFocusSignal > 0 ||
            pressOwnsLanding
        ) {
            return@LaunchedEffect
        }
        var attempts = 0
        var landed = false
        while (attempts < ENTRY_FOCUS_ATTEMPTS) {
            val requester = sidebarRequesters[groupKey]
            if (requester != null &&
                runCatching { requester.requestFocus() }.getOrDefault(false)
            ) {
                landed = true
                break
            }
            awaitFrame()
            attempts++
        }
        if (landed) {
            focusHome = GridFocusHome.SIDEBAR
            focusedRow = 0
            focusedCellId = null
            pendingSidebarFocus = false
            GuideTrace.note(
                "grid entry-focus landed=sidebar group=$groupKey attempts=$attempts rows=0"
            )
            GuideEntryTrace.markFocusLanded("sidebar")
            onEntryFocusDone()
        } else {
            GuideTrace.note(
                "grid entry-focus sidebar-wait rows=0 group=$groupKey attempts=$attempts"
            )
        }
    }

    /**
     * Arms the settle window a press owns (spec 2026-12-08, F2).
     *
     * Called by every press that moves focus in the grid. While it is open, a
     * header gain is the landing still settling rather than a loss: see
     * [pressOwnsLanding]. A new press restarts the window and the regain count,
     * so a viewer walking with the D-pad keeps the cheap repair for the whole
     * walk, and a press that never settles is bounded rather than looping.
     */
    fun ownLandingForPress() {
        pressLandingToken += 1
        pressOwnsLanding = true
        pressRegains = 0
    }

    /**
     * F1a/F1b: delivers one in-grid move the way [enterGrid] already delivers a
     * sidebar one - the target's own requester FIRST, the pending path as the
     * fallback, one GUIDE line either way.
     *
     * The field report is that every move inside the grid failed while the
     * sidebar moves worked, and the code said why: the sidebar moves asked the
     * target directly, every in-grid move only posted a target that an effect
     * had eight frames to land. That effect cannot land a row the viewer is
     * about to scroll into - there is no requester until it composes - and when
     * it gives up, the press has already been consumed.
     *
     * [cell] null means the channel column of [rowIndex]. The direct path also
     * moves the time axis: a horizontally scrolled row does not bring a focused
     * child into view the way a LazyRow does, so without it a RIGHT onto a cell
     * past the right edge would focus something off screen.
     */
    fun handoffFocus(rowIndex: Int, cell: GridCell?, direction: String) {
        noteGridWalk()
        ownLandingForPress()
        collapseSidebarForGrid("handoff:$direction")
        val row = rows.getOrNull(rowIndex)
        if (row == null) {
            val guideLine = "grid handoff $direction row=$rowIndex dropped=no-row"
            Log.i("GUIDE", guideLine)
            GuideTrace.note(guideLine)
            return
        }
        // A hole is never the landing while the row has a programme to take
        // (spec 2026-12-09: "gap/dummy cells are never a focus landing (skip to
        // next real cell or stay)"). The third field paste caught RIGHT from
        // the channel column on a `gap|tvg:dummy-...` cell: focus went to a
        // blank and the press read as swallowed.
        val landing = cell?.let { landingCell(row.cells, it) }
        if (cell != null && landing != null && landing != cell) {
            GuideTrace.note(
                "grid landing substitute $direction row=$rowIndex " +
                    "gap=${cell.id} cell=${landing.id}"
            )
        }
        val requester = if (landing == null) {
            channelRequesters[row.channelKey]
        } else {
            cellRequesters[landing.id]
        }
        // Only a row already on screen is asked directly: a move to a row the
        // viewer is about to scroll to still needs the effect's scroll, and its
        // cells have no requesters yet anyway.
        val rowOnScreen = rowListState.layoutInfo.visibleItemsInfo.any { it.index == rowIndex }
        val direct = rowOnScreen && requester != null &&
            runCatching { requester.requestFocus() }.getOrDefault(false)
        if (direct) {
            focusedRow = rowIndex
            focusedCellId = landing?.id
            focusHome = if (landing == null) GridFocusHome.CHANNEL else GridFocusHome.CELL
            if (landing != null) {
                // The focused cell stays ANCHORED in its row while the reveal
                // scrolls the axis (spec 2026-12-08, F2). Anchoring is what the
                // pending landing already does for the same reason: the row
                // composes its viewport plus slack, so a cell that scrolls out
                // of that slice is disposed - and a disposed focused node is how
                // the header ends up with focus a frame after a press that
                // worked. [pendingScrollCellId] is the slice's anchor, not a
                // scroll request, so this does not move anything by itself.
                pendingScrollCellId = landing.id
                pendingScrollRow = rowIndex
                scope.launch {
                    try {
                        scrollTimeTo(row, landing, animate = !reducedMotion)
                    } finally {
                        if (pendingScrollCellId == landing.id) {
                            pendingScrollCellId = null
                            pendingScrollRow = null
                        }
                    }
                }
            }
        } else {
            val pendingTarget = GridPendingFocus(
                rowIndex,
                landing?.id,
                channelFocus = landing == null
            )
            if (!(landingInFlight && activeLandingTarget == pendingTarget)) {
                pendingFocus = pendingTarget
            }
        }
        val guideLine = "grid handoff $direction row=$rowIndex cell=${landing?.id} " +
            "onScreen=$rowOnScreen requester=${requester != null} " +
            "direct=$direct fallback=${!direct}"
        Log.i(
            "GUIDE",
            guideLine
        )
        GuideTrace.note(guideLine)
    }

    /**
     * F1a, F2a-F2c: RIGHT out of a group enters the grid on the row the viewer
     * was on, and the sidebar goes away with it (F-E: TiviMate hides it while
     * focus is in the grid).
     *
     * The DIRECT request is the one that has to work - the target row is on
     * screen in the reported case, so a handoff that only ever posts an async
     * target is the silent stay that was reported. The pending path stays as
     * the fallback for rows that still need scrolling into place, and one GUIDE
     * line records which path ran and what it returned.
     */
    fun enterGrid(rowIndex: Int) {
        noteGridWalk()
        ownLandingForPress()
        // F2b: the hide rides with the request, never after it - the channel
        // column lives outside the sidebar, so focus has a home either way. It is
        // asked BEFORE the row lookup: a row index that no longer exists must
        // not leave the sidebar on screen over a grid that takes the press.
        collapseSidebarForGrid("sidebar-right")
        val row = rows.getOrNull(rowIndex) ?: return
        // F3: collapsing the sidebar with RIGHT is the other moment the axis has
        // to be live - the same stale window that made entry open on 12 PM.
        // Entry/sidebar-Right is a new session: a page from an earlier visit
        // must not pin a stale axis forever (spec 2026-12-16, F1).
        pagedByViewer = false
        refreshAxisOnEntry("sidebar-right", "channel")
        val requester = channelRequesters[row.channelKey]
        val direct = requester != null &&
            runCatching { requester.requestFocus() }.getOrDefault(false)
        if (direct) {
            focusedRow = rowIndex
            focusedCellId = null
            focusHome = GridFocusHome.CHANNEL
        }
        if (!direct) {
            pendingFocus = GridPendingFocus(rowIndex, cellId = null, channelFocus = true)
        }
        val guideLine = "grid handoff sidebar->channel row=$rowIndex channel=${row.channelKey} " +
            "requester=${requester != null} direct=$direct fallback=${!direct}"
        Log.i(
            "GUIDE",
            guideLine
        )
        GuideTrace.note(guideLine)
        // F3c: the collapse itself, on one line - the request's own result and
        // the hide that rode with it. The intermittent stuck-sidebar report had
        // no evidence at all: the focus request and the hide happen together, so
        // a sidebar that stayed could not be told from a request that never
        // landed. The hide is unconditional here (the call above), which is what
        // `sidebarHidden=true` records.
        GuideTrace.note(
            "grid collapse sidebar->channel row=$rowIndex landed=$direct sidebarHidden=true"
        )
    }

    /** The deferred entry: see [pendingGridEntry]. */
    LaunchedEffect(pendingGridEntry, rows) {
        if (!pendingGridEntry || rows.isEmpty()) return@LaunchedEffect
        pendingGridEntry = false
        val targetIndex = pendingEntryChannelKey
            ?.let { key -> rows.indexOfFirst { it.channelKey == key }.takeIf { it >= 0 } }
            ?: focusedRow.coerceIn(0, rows.lastIndex)
        pendingEntryChannelKey = null
        GuideTrace.note("grid sidebar-right deferred->entered rows=${rows.size}")
        enterGrid(targetIndex)
    }

    // Amended F1 (2026-12-16): single OK previews immediately, double OK within
    // 450ms opens full screen. The single action is never delayed; key repeat is
    // filtered in the cell/channel wrappers before it reaches this tracker.
    val previewPressTracker = remember { GuideOkPressTracker() }
    LaunchedEffect(previewEnabled) {
        if (!previewEnabled) previewPressTracker.reset()
    }

    fun activateNow(item: IptvChannelWithEpg, targetKey: String) {
        if (!previewEnabled) {
            onPlay(item)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (previewPressTracker.isDoublePress(targetKey, now)) {
            onPlay(item)
        } else {
            onPreviewChannel(item)
        }
    }

    fun activateCell(item: IptvChannelWithEpg, cell: GridCell) {
        // A gap has nothing to play, remind or catch up (F2g); the block above
        // has already said so.
        if (cell.isGap) return
        when {
            // Future and past cells keep their own single-press actions; only
            // a now-cell enters the preview/double-press path (amended F1).
            cell.startUtcMillis > nowMs -> onToggleReminder(item, cell)
            nowMs < cell.endUtcMillis ->
                activateNow(item, "cell:${gridChannelKey(item)}:${cell.id}")
            else -> onCatchup?.invoke(item, cell)
        }
    }

    fun activateChannel(item: IptvChannelWithEpg) {
        activateNow(item, "channel:${gridChannelKey(item)}")
    }

    /**
     * One arrow press, answered from the loaded lists (F3a, F3b, F3d, F3g).
     *
     * Every branch resolves the target with the same rules it always used and
     * then DELIVERS it through [handoffFocus] - direct first, pending as the
     * fallback, one GUIDE line. The destination is unchanged (T2); only the
     * delivery is (F1).
     */
    /**
     * Up out of a column's first row: ask the header for focus (2026-12-06).
     *
     * The ask is synchronous first - the header is normally attached and a press
     * that works should not cost a frame - and only a MISS raises a
     * [headerFocusAsks] retry. The handoff is armed before the ask because the
     * gain can be delivered from inside a successful one; the retry effect clears
     * it again if nothing ever lands, so a press that could not be honoured does
     * not swallow the next real loss the reclaim exists for.
     */
    fun askHeaderFocus() {
        headerHandoff = true
        if (runCatching { headerFocusRequester.requestFocus() }.getOrDefault(false)) return
        headerFocusAsks += 1
    }

    fun onCellKey(rowIndex: Int, cell: GridCell, key: Key): Boolean {
        val row = rows.getOrNull(rowIndex) ?: return false
        when (key) {
            Key.DirectionLeft -> {
                val target = horizontalTarget(row.cells, cell.id, -1)
                if (target != null) {
                    handoffFocus(rowIndex, target, "cell-left")
                    return true
                }
                // Before the window's first cell: page the axis BACK, the
                // mirror of `cell-right-page`. Until 2026-12-04 LEFT here went
                // straight to the channel column, so time behind the window was
                // unreachable with the D-pad at all - the field report's "it
                // won't let me scroll the cell back to before 7pm", where the
                // viewer retried LEFT (into the channel column) and UP (out to
                // the header) trying to get there.
                val back = window.paged(
                    direction = -1,
                    floorStartUtcMillis = GridWindow.pastFloor(nowMs),
                    maxEndUtcMillis = scheduleEndMs,
                )
                if (back != window) {
                    window = back
                    pagedByViewer = true
                    ownLandingForPress()
                    // Mirror of the right page: land on the LAST cell the new
                    // window produces, which is the continuation towards
                    // earlier time. Resolved after the rebuild, because the
                    // same programme has a different clipped id across a page.
                    pendingFocus = GridPendingFocus(
                        rowIndex,
                        cellId = null,
                        channelFocus = false,
                        landing = GridLanding.LAST,
                    )
                    GuideTrace.note("grid handoff cell-left-page row=$rowIndex landing=last")
                    return true
                }
                // The window is already at the guide's past edge: the channel
                // column is what LEFT means there (F1b).
                handoffFocus(rowIndex, null, "cell-left-to-channel")
                return true
            }
            Key.DirectionRight -> {
                val target = horizontalTarget(row.cells, cell.id, 1)
                if (target != null) {
                    handoffFocus(rowIndex, target, "cell-right")
                    return true
                }
                // Past the last cell: page the window and land on the first
                // program of the new one in this row (F3d).
                val next = window.paged(
                    direction = 1,
                    floorStartUtcMillis = GridWindow.pastFloor(nowMs),
                    maxEndUtcMillis = scheduleEndMs,
                )
                if (next == window) return true
                window = next
                // The viewer placed this window; the hour rollover must not
                // drag it back (2026-11-26).
                pagedByViewer = true
                ownLandingForPress()
                // Land on the CONTINUATION cell: the programme covering the new
                // page's own left edge (spec 2026-12-08, F3). `landing=FIRST`
                // was the row's first programme in the window, which for a
                // channel that starts later than the page edge is a different
                // time entirely - the press then read as a jump. Resolved after
                // the page is built, because a clipped cell has a different id
                // on the other side of a page.
                pendingFocus = GridPendingFocus(
                    rowIndex,
                    cellId = null,
                    channelFocus = false,
                    edgeUtcMillis = next.startUtcMillis,
                )
                GuideTrace.note(
                    "grid handoff cell-right-page row=$rowIndex landing=edge " +
                        "t=${next.startUtcMillis}"
                )
                return true
            }
            Key.DirectionUp, Key.DirectionDown -> {
                val direction = if (key == Key.DirectionUp) -1 else 1
                // Only the rows between here and the landing row are read:
                // the old `rows.map { it.cells }` allocated a list for every
                // loaded row on every Up/Down press.
                val target = verticalTargetAt(rows.size, { rows[it].cells }, rowIndex, cell, direction)
                if (target != null) {
                    handoffFocus(
                        target.rowIndex,
                        target.cell,
                        if (direction < 0) "cell-up" else "cell-down",
                    )
                } else if (direction < 0 && rowIndex == 0) {
                    // Up out of the FIRST ROW goes to the header (F3g; amended
                    // F1 restored display-only preview, so it is not a stop);
                    // Down at the bottom is a defined no-op.
                    //
                    // F2 (2026-11-12): `rowIndex == 0` is now the only condition,
                    // not merely the usual one. A row above that the search
                    // skipped used to leave the press with no target, and the
                    // ejection then carried focus to the top buttons from
                    // halfway down the grid - the field report's "up jumps to
                    // the header". With gap-only rows landing again (see
                    // [verticalTarget]) there is always a target above a row
                    // that is not the first.
                    //
                    // This is the ASKED-FOR header gain, so the reclaim stands
                    // down for it ([headerHandoff]). The ask retries on a miss
                    // (2026-12-06): the one-shot request this used to be went
                    // dead when the header was not attached yet, and the press
                    // was consumed regardless.
                    askHeaderFocus()
                }
                return true
            }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                activateCell(row.item, cell)
                return true
            }
            else -> return false
        }
    }

    fun onChannelKey(rowIndex: Int, key: Key): Boolean = when (key) {
        Key.DirectionLeft -> {
            // Batch F (2026-12-19): in the TV/ExoPlayer overlay Left from the
            // channel column is a defined NO-OP. The overlay opens with the
            // sidebar collapsed and the playing channel's group already chosen;
            // leaving focus on the channel column avoids stranding focus in a
            // sidebar that overlay mode deliberately hides. Standalone entry
            // and the rest of the grid keep the sidebar-return rule below.
            if (overlayMode) {
                // B4: inside the in-player guide LEFT opens the group door so
                // the viewer can switch category without leaving playback.
                onSidebarVisibleChange(true)
                pendingSidebarFocus = true
                GuideTrace.note("grid handoff channel-left overlay-sidebar row=$rowIndex")
                return true
            }
            // F1b: the sidebar comes back and takes focus, on the current group.
            //
            // GUIDE-LEFT F2: direct only when the row is ALREADY composed. A row
            // the sidebar is not composing - hidden a moment ago, or scrolled out
            // of its window - has a map entry but no attached node, so asking it
            // cannot land: that ask was the field's `direct=false`, one wasted
            // frame followed by a retry loop with no way to succeed. The effect
            // owns the first ask after the frame and the scroll instead.
            //
            // `sidebarVisible` is the composable's own parameter, so it still
            // holds the value this frame was composed with - false while focus
            // was in the grid, which is the state every reported LEFT press
            // arrived in.
            onSidebarVisibleChange(true)
            val index = groups.indexOf(selectedGroup).coerceAtLeast(0)
            val requester = sidebarRequesters[groups.getOrNull(index)]
            val rowOnScreen = sidebarVisible &&
                sidebarState.layoutInfo.visibleItemsInfo.any { it.index == index }
            val direct = rowOnScreen && requester != null &&
                runCatching { requester.requestFocus() }.getOrDefault(false)
            if (direct) {
                focusHome = GridFocusHome.SIDEBAR
            } else {
                pendingSidebarFocus = true
            }
            val guideLine = "grid handoff channel->sidebar row=$rowIndex group=$selectedGroup " +
                "requester=${requester != null} direct=$direct fallback=${!direct}"
            Log.i(
                "GUIDE",
                guideLine
            )
            GuideTrace.note(guideLine)
            true
        }
        Key.DirectionRight -> {
            // 2026-12-12: entering from the channel column hides the sidebar as
            // well. It is normally hidden already (the move that brought the
            // viewer here asked), and the field's first-entry case is exactly the
            // one where it was not.
            collapseSidebarForGrid("channel-right")
            val row = rows.getOrNull(rowIndex) ?: return true
            // F3 (2026-11-12): a row with NO programs still ENTERS the grid. It
            // used to return here, so RIGHT on an empty channel's name was a
            // dead press - the one path that could not reach the empty row the
            // viewer was looking at.
            //
            // Batch F (2026-12-19): Right from the channel column enters the
            // cell COVERING NOW, not the row's earliest program (which could be
            // hours stale). The gap cell under now is that cell when the row has
            // no program airing (empty-row rule); first non-gap is only the
            // fallback when nothing covers now, then the first cell (a channel
            // with no EPG has one gap covering the whole window). Same handler
            // for the standalone guide's channel column and the player overlay.
            val first = row.cells.firstOrNull {
                nowMs >= it.startUtcMillis && nowMs < it.endUtcMillis
            } ?: row.cells.firstOrNull { !it.isGap }
                ?: row.cells.firstOrNull()
                ?: return true
            handoffFocus(rowIndex, first, "channel-right")
            true
        }
        Key.DirectionUp -> {
            if (rowIndex == 0) {
                // Asked for, like the cell column's first row (see [askHeaderFocus]).
                askHeaderFocus()
            } else {
                handoffFocus(rowIndex - 1, null, "channel-up")
            }
            true
        }
        Key.DirectionDown -> {
            if (rowIndex < rows.lastIndex) handoffFocus(rowIndex + 1, null, "channel-down")
            true
        }
        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
            rows.getOrNull(rowIndex)?.let { activateChannel(it.item) }
            true
        }
        else -> false
    }

    fun onSidebarKey(index: Int, key: Key): Boolean = when (key) {
        Key.DirectionUp -> {
            if (index == 0) {
                askHeaderFocus()
            } else {
                val previous = groups.getOrNull(index - 1)
                if (previous != null) {
                    sidebarRequesters[previous]?.let { runCatching { it.requestFocus() } }
                }
            }
            true
        }
        Key.DirectionDown -> {
            val next = groups.getOrNull(index + 1)
            if (next != null) {
                sidebarRequesters[next]?.let { runCatching { it.requestFocus() } }
                true
            } else if (rows.isEmpty()) {
                // F1: the m14 rule the RIGHT arm follows, for the same reason -
                // with an empty guide there is no grid to enter, and this used
                // to swallow the press anyway: a dead Down on the only
                // focusable surface on screen. Not consuming it lets the press
                // fall through to whatever else can take it (Back included).
                false
            } else {
                // F1: DOWN on the LAST group row enters the grid on the row the
                // viewer was on - the same call RIGHT makes, not a second entry
                // path. Before this, the arm returned `true` here too and asked
                // for a group that does not exist: the press was consumed by a
                // request for nothing, so focus stayed on the last group with no
                // way down and no trace line saying why.
                val rowIndex = focusedRow.coerceIn(0, rows.lastIndex)
                // F2: the move is visible in a paste. `enterGrid` logs its own
                // `grid handoff sidebar->channel`, which says a handoff happened
                // but not what pressed it; this line says it was a DOWN.
                val guideLine = "grid sidebar-down last-row enterGrid row=$rowIndex"
                Log.i("GUIDE", guideLine)
                GuideTrace.note(guideLine)
                enterGrid(rowIndex)
                true
            }
        }
        Key.DirectionRight -> {
            // Into the grid on the row the viewer was on, and the sidebar
            // leaves the way (F1a, F-E).
            //
            // m14: with an empty guide there is no grid to enter, and this used
            // to swallow the press anyway - a dead Right on the only focusable
            // surface on screen. Not consuming it lets the press fall through to
            // whatever else can take it (Back included), which is the honest
            // answer when the thing it points at does not exist.
            //
            // Both arms are VALUES: this function is a `when` expression, so a
            // `return false` here would not compile (it did not - the first CI
            // run after this landed said so).
            if (rows.isEmpty()) {
                // Field 2026-12-12 (v0.9.870): on the FIRST entry, RIGHT from All
                // or Recent did nothing at all. This arm answered `false` while the
                // rows were still arriving, so the press fell through to whatever
                // else could take it and the sidebar stayed exactly as it was. The
                // press is the viewer's answer to "go into the grid": remember it
                // and honour it on the first rows that arrive, instead of dropping
                // it.
                //
                // F1.4 (spec 2026-12-17): the collapse does not wait for rows.
                // Right from the sidebar hides the groups bar immediately; the
                // deferred entry lands focus in the grid when rows paint.
                collapseSidebarForGrid("sidebar-right-early")
                pendingGridEntry = true
                GuideTrace.note("grid sidebar-right deferred rows=0")
                true
            } else {
                GuideTrace.note("grid sidebar-right rows=${rows.size} enter=true")
                enterGrid(focusedRow.coerceIn(0, rows.lastIndex))
                true
            }
        }
        Key.DirectionLeft -> true
        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
            val selected = groups.getOrNull(index) ?: return true
            onSelectGroup(selected)
            if (overlayMode) {
                pendingSidebarFocus = false
                pendingEntryChannelKey = overlayLandingChannelKey
                collapseSidebarForGrid("overlay-group")
                pendingGridEntry = true
            }
            true
        }
        else -> false
    }

    // Batch 2: top-band State-host isolation (Home hero pattern). The band
    // reads focusedRow/focusedCellId/nowMs through State objects inside its own
    // composable, so a D-pad step or clock tick no longer recomposes this root.
    // F13/F14/F1(amended): the top band - the preview in the left corner, the
    // focused program's block beside it. It is chrome, above both columns: no
    // grid cell sits under it (F13a). The preview is display-only (F13f restored
    // by amended F1): neither it nor the detail block is focusable (F14d).
    // Density spec F4: 4dp, down from the strip era's 12dp safe area. The strip
    // is gone, so this only keeps the last row off the screen edge.
    Column(modifier = modifier.fillMaxSize().padding(bottom = 4.dp)) {
        GuideTopBandHost(
            rows = rows,
            focusedRowState = focusedRowState,
            focusedCellIdState = focusedCellIdState,
            nowMsState = nowMsState,
            walkState = walkState,
            previewEnabled = previewEnabled,
            previewChannel = previewChannel,
            previewMuted = previewMuted,
            previewExplicit = previewExplicit,
            playerActive = playerActive,
        )

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // F1d: the sidebar slides away when focus enters the grid and slides
            // back on LEFT. Reduced motion is the grid's existing hard cut.
            AnimatedVisibility(
                visible = sidebarVisible,
                enter = if (reducedMotion) {
                    EnterTransition.None
                } else {
                    slideInHorizontally(initialOffsetX = { -it }) + fadeIn()
                },
                exit = if (reducedMotion) {
                    ExitTransition.None
                } else {
                    slideOutHorizontally(targetOffsetX = { -it }) + fadeOut()
                },
            ) {
                GroupsSidebar(
                    groups = groups,
                    selectedGroup = selectedGroup,
                    groupCount = groupCount,
                    state = sidebarState,
                    requesters = sidebarRequesters,
                    onKey = ::onSidebarKey,
                    onSelect = onSelectGroup,
                    onRowFocus = {
                        focusHome = GridFocusHome.SIDEBAR
                        gridOwnedFocus = true
                        // The header visit is over: the next gain there is not
                        // the walk (2026-12-07).
                        headerVisitHeld = false
                    },
                    groupLabel = groupLabel,
                )
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                // F5: the paste names the geometry it was drawn at, once per
                // process.
                LaunchedEffect(Unit) {
                    GuideGeometryTrace.note(::guideGeometryLine)
                }
                // The sticky time header: the same shared scroll state as every
                // row, so its labels cannot drift from the cells under them
                // (F2e).
                Row(modifier = Modifier.fillMaxWidth().height(GRID_TIME_HEADER_HEIGHT)) {
                    Spacer(modifier = Modifier.width(GuideGrid.CHANNEL_COLUMN_WIDTH_DP.dp))
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                        Row(
                            modifier = Modifier.horizontalScroll(timeScroll)
                                .height(GRID_TIME_HEADER_HEIGHT),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            hourMarks(window, rememberUse24HourClock()).forEach { mark ->
                                // Half-hour marks (2026-11-26): every mark is 30
                                // minutes wide now, so the hours and the :30s tile
                                // the window exactly as the hours alone used to -
                                // same total width, same shared timeScroll, so a
                                // :30 label still cannot drift from the cells
                                // under it.
                                // The ruler locks to the columns (2026-12-11, F2):
                                // a mark carries the SAME alternating shade as the
                                // half-hour column under it, so the label, its
                                // column and the cell edges below share one
                                // vertical line.
                                // The 2dp tick at the mark's left edge is gone
                                // (2026-12-12): Kenny does not want the ticks in
                                // the header. The shade alone carries the lock.
                                // The half-hour ticks INSIDE the cells stay.
                                Box(
                                    contentAlignment = Alignment.BottomStart,
                                    modifier = Modifier.width(
                                        (GRID_RULER_MARK_MINUTES * GRID_SCALE_DP_PER_MIN).dp
                                    )
                                        .fillMaxHeight()
                                        .background(
                                            if (halfHourStripeEven(
                                                    window.startUtcMillis +
                                                        mark.offsetMinutes * 60_000L
                                                )
                                            ) {
                                                KBSurface
                                            } else {
                                                KBSurfaceRaised
                                            }
                                        )
                                ) {
                                    // Header-clip F1a: the day rides on the hour's
                                    // OWN line - `Sun Nov 8 · 3 PM`, accent for the
                                    // day, plain for the hour. Stacking them needed
                                    // ~28-31dp of Inter in a 24dp strip, so the
                                    // boundary mark's hour was clipped at the bottom
                                    // edge; every other mark was one line and fit,
                                    // which is why only the first one was cut. The
                                    // phone has drawn this line all along.
                                    val line = hourMarkLine(mark)
                                    val day = mark.dayLabel
                                    Text(
                                        text = buildAnnotatedString {
                                            if (day != null) {
                                                withStyle(SpanStyle(color = KBAccentText)) {
                                                    append(day)
                                                }
                                                append(line.substring(day.length))
                                            } else {
                                                append(line)
                                            }
                                        },
                                        // The hours stay the primary marks: a :30
                                        // is the same type in the low tone. Weight
                                        // and colour already rank them - the 0.65
                                        // dim on top is what made the ruler
                                        // "really faint" (F2).
                                        color = if (mark.isHalfHour) {
                                            KBTextLo
                                        } else {
                                            KBTextHi
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (mark.isHalfHour) {
                                            FontWeight.Normal
                                        } else {
                                            FontWeight.SemiBold
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Round four F5: the next channels' logos, decoded before the
                // scroll reaches them. 20dp is what the mark is drawn at inside
                // its 28dp plate (see ChannelCell's 4dp inset) - warming the plate
                // would be a bitmap the cell never asks for.
                val logoDensity = LocalDensity.current
                WarmRowAhead(
                    state = rowListState,
                    count = rows.size,
                    sizePx = with(logoDensity) {
                        val side = 20.dp.roundToPx()
                        IntSize(side, side)
                    },
                    // Match the draw's `logoArt()` config: a warm decoded as
                    // RGB_565 is a different cache entry the cell never reads.
                    allowRgb565 = false
                ) { index ->
                    rows.getOrNull(index)?.let { row ->
                        com.kennyb1201.kbstream.data.iptv.ChannelLogos.bestLogoUrl(
                            row.item.channel.logoUrl,
                            row.item.epgChannel?.iconUrl
                        )
                    }
                }

                // Root callbacks take the row index/key as parameters and are
                // remembered so recomposing one row does not hand the lazy
                // column fresh lambdas for every other row (F5, 2026-12-16).
                val onChannelKeyState = rememberUpdatedState<(Int, Key) -> Boolean> { rowIndex, key ->
                    onChannelKey(rowIndex, key)
                }
                val stableOnChannelKey = remember {
                    { rowIndex: Int, key: Key -> onChannelKeyState.value(rowIndex, key) }
                }
                val onRowFocusState = rememberUpdatedState<(Int) -> Unit> { rowIndex ->
                    focusedRow = rowIndex
                    focusedCellId = null
                    focusHome = GridFocusHome.CHANNEL
                    gridOwnedFocus = true
                    headerVisitHeld = false
                    onChannelFocused?.let { notify ->
                        rows.getOrNull(rowIndex)?.item?.let(notify)
                    }
                }
                val stableOnRowFocus = remember {
                    { rowIndex: Int -> onRowFocusState.value(rowIndex) }
                }
                val onCellFocusState = rememberUpdatedState<(Int, GridCell) -> Unit> { rowIndex, cell ->
                    focusedRow = rowIndex
                    focusedCellId = cell.id
                    focusHome = GridFocusHome.CELL
                    // The grid has the D-pad: from here on, a header gain it did
                    // not ask for is a loss and is reclaimed (2026-12-05).
                    gridOwnedFocus = true
                    headerVisitHeld = false
                    onChannelFocused?.let { notify ->
                        rows.getOrNull(rowIndex)?.item?.let(notify)
                    }
                }
                val stableOnCellFocus = remember {
                    { rowIndex: Int, cell: GridCell -> onCellFocusState.value(rowIndex, cell) }
                }
                val onCellKeyState =
                    rememberUpdatedState<(Int, GridCell, Key) -> Boolean> { rowIndex, cell, key ->
                        onCellKey(rowIndex, cell, key)
                    }
                val stableOnCellKey = remember {
                    { rowIndex: Int, cell: GridCell, key: Key ->
                        onCellKeyState.value(rowIndex, cell, key)
                    }
                }

                LazyColumn(
                    state = rowListState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 6.dp)
                    // Rows sit adjacent: the 1dp bottom inset plus the cell border
                    // is the separator, in a 56dp row (2026-12-11, F2/F3). The
                    // focus ring is unchanged.
                ) {
                    itemsIndexed(items = rows, key = { _, row -> row.channelKey }) { index, row ->
                        val rowRequester = remember(row.channelKey) { FocusRequester() }
                        RegisterGridRequester(channelRequesters, row.channelKey, rowRequester)
                        // Per-row derived focus: reading focusedRow directly in
                        // the item lambda recomposed every visible row on every
                        // D-pad step. This boolean only flips on the old and new
                        // rows (F5, 2026-12-16).
                        val rowFocused by remember(row.channelKey, index) {
                            derivedStateOf { focusedRow == index }
                        }
                        val currentOnPlay by rememberUpdatedState(onPlay)
                        val onPlayRow = remember(row.channelKey) {
                            { currentOnPlay(row.item) }
                        }
                        val rowFocusedState = rememberUpdatedState(rowFocused)
                        val focusedCellIdProvider = remember(row.channelKey) {
                            { if (rowFocusedState.value) focusedCellIdState.value else null }
                        }
                        val pendingCellIdDerived = remember(row.channelKey, index) {
                            derivedStateOf {
                                if (pendingScrollRowStateRef.value == index) {
                                    pendingScrollCellIdState.value
                                } else {
                                    null
                                }
                            }
                        }
                        val pendingCellIdProvider = remember(row.channelKey, index) {
                            { pendingCellIdDerived.value }
                        }
                        Row(modifier = Modifier.fillMaxWidth().height(gridRowHeight)) {
                            ChannelCell(
                                row = row,
                                rowIndex = index,
                                isFocusedRow = rowFocused,
                                // An empty entry now means "read, and empty" on the
                                // shared map (F2a). TV reads it exactly as it read an
                                // absent one, so its rendering does not change (S5).
                                guidePending = row.item.channel.id !in resolvedGuideIds &&
                                    programsByChannel[row.item.channel.id].isNullOrEmpty(),
                                requester = rowRequester,
                                onKey = stableOnChannelKey,
                                onFocus = stableOnRowFocus,
                                onPlay = onPlayRow,
                                onShowActions = onShowActions?.let { show ->
                                    { show(row.item) }
                                }
                            )

                            ProgramRow(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                row = row,
                                rowIndex = index,
                                window = window,
                                nowMsState = nowMsState,
                                isFocusedRow = rowFocused,
                                // focusedCellId is read only inside the focused
                                // row; an unfocused row's lambda returns null
                                // without subscribing to it (F5, 2026-12-16).
                                focusedCellIdProvider = focusedCellIdProvider,
                                reminderKeys = reminderKeys,
                                scores = scores,
                                channelId = row.item.channel.id,
                                requesters = cellRequesters,
                                timeScroll = timeScroll,
                                pendingCellIdProvider = pendingCellIdProvider,
                                onCellFocus = stableOnCellFocus,
                                onKey = stableOnCellKey,
                                onToggleReminder = onToggleReminder,
                                onToggleFavorite = onToggleFavorite,
                                onCatchup = onCatchup,
                                onHideChannel = onHideChannel,
                                onShowActions = onShowActions,
                                onActivate = { item, cell -> activateCell(item, cell) },
                                rowHeight = gridRowHeight,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Files a guide focus requester under [key] for the life of the composable that
 * owns the node, and takes it back out when that composable leaves (2026-12-07).
 *
 * These maps used to be written during composition and never cleaned, so an
 * entry outlived the node that registered it: a cell dropped from a row's
 * composed slice, or a row recycled out of the grid's lazy column, left its
 * requester behind. Every reader treats "there is an entry" as "there is a node
 * to ask", and the TCL paste is what that costs - `grid handoff channel-right
 * ... onScreen=true requester=true direct=false`: the ask hit a dead requester,
 * returned false, and the press fell through to the pending landing it did not
 * need. Disposing the registration is what Home's card rail and Detail's rail
 * already do; the removal is conditional on the value still being THIS
 * requester, so a replacement filed under the same key survives the old node's
 * disposal.
 */
@Composable
private fun RegisterGridRequester(
    requesters: MutableMap<String, FocusRequester>,
    key: String,
    requester: FocusRequester,
) {
    DisposableEffect(key, requester) {
        requesters[key] = requester
        onDispose {
            if (requesters[key] === requester) requesters.remove(key)
        }
    }
}

/**
 * One channel's row: the lineup row and the cells the timeline draws for it.
 *
 * [cells] is built on FIRST READ, not with the row (2026-12-07). The rows list
 * covers the whole lineup - 18,463 channels on the Fire TV paste that found this,
 * where a screen composes about fifteen - and the list is rebuilt whenever the
 * window slides. Building every row's cells there meant the guide paid for the
 * whole lineup on entry AND on every page of the axis, on the main thread:
 * `guide.entry first-row=10986ms` with the four window-read stages summing to
 * 5,713ms says the rest was composition, and this was it. Only a composed row, or
 * the single row a handoff resolves against, reads [cells] now.
 *
 * [cellsBuilt] exists for the one effect that has to look at the cell ids the
 * grid holds: it must be able to ask "did this row build yet" without forcing the
 * build, which is the whole point.
 */
@Immutable
private class GridRowModel(
    val item: IptvChannelWithEpg,
    val channelKey: String,
    /** The cell inputs this model was built from - compared on a merge, never mutated. */
    val programs: List<GridProgram>,
    val window: GridWindow,
) {
    private val cellsLazy = lazy {
        GuideRowCellMemo.cells(
            channelKey = channelKey,
            programs = programs,
            window = window,
        )
    }

    val cells: List<GridCell> get() = cellsLazy.value

    /** Whether [cells] has been built yet (see the requester prune). */
    val cellsBuilt: Boolean get() = cellsLazy.isInitialized()
}

private data class GridPendingFocus(
    val rowIndex: Int,
    val cellId: String?,
    val channelFocus: Boolean,
    /**
     * A landing resolved against the rows the window produces AFTER the page,
     * for a press that paged the axis (2026-12-04).
     *
     * A cell id read from the pre-page rows is not the new window's: `rowCells`
     * clips every program to the window, so the same program has a different id
     * on the other side of a page. Asking for that id found no requester, the
     * retry gave up after eight frames, and the press ended with focus nowhere -
     * the header took the next key. The edge is resolved here instead. See
     * [GridLanding].
     */
    val landing: GridLanding? = null,

    /**
     * For a press that PAGED the axis: the time the new page starts at, whose
     * programme is the continuation cell to land on (spec 2026-12-08, F3).
     *
     * Resolved against the rows the new window produces, for the same reason
     * [landing] is: a clipped cell has a different id on each side of a page.
     * `landing = FIRST` was the row's first programme in the window, which for a
     * channel that has nothing at the page edge is minutes away - the press read
     * as a jump rather than a page.
     */
    val edgeUtcMillis: Long? = null,
)

/** Which cell of the row a paged press lands on, resolved after the page. */
private enum class GridLanding { FIRST, LAST }

/**
 * How long a press owns focus after it lands (spec 2026-12-08, F2).
 *
 * The reveal scroll and the re-compose it triggers settle inside a few frames;
 * a third of a second covers that on a TV box and ends long before the next
 * deliberate press (a held key repeats at ~2/s, which is 500 ms).
 */
private const val PRESS_OWN_MS = 320L

/**
 * Where focus was last: what the header's Down returns to (F1e). The sidebar
 * and the grid are different homes because a hidden sidebar must stay hidden
 * while the viewer is in the grid.
 */
private enum class GridFocusHome { SIDEBAR, CHANNEL, CELL }

/** The grid keys rows and cells by the playlist channel key the guide uses. */
private fun gridChannelKey(item: IptvChannelWithEpg): String =
    item.channel.id.ifBlank { item.channel.streamUrl }

/**
 * The groups sidebar (F2k): 220dp, name + visible count, selected row
 * highlighted, chain program -> channel -> sidebar -> channel.
 *
 * It shows while the viewer is choosing a group and slides away once focus
 * enters the grid (F1), the way TiviMate does it, so the channels get the full
 * width. LEFT from a channel column brings it back.
 *
 * It only DISPLAYS the order; reordering lives in the guide's Manage hidden
 * dialog (F2k-g), the one place that already lists every group.
 */
@Composable
private fun GroupsSidebar(
    groups: List<String>,
    selectedGroup: String,
    groupCount: (String) -> Int,
    state: LazyListState,
    requesters: MutableMap<String, FocusRequester>,
    onKey: (Int, Key) -> Boolean,
    onSelect: (String) -> Unit,
    onRowFocus: () -> Unit,
    groupLabel: (String) -> String = { it },
) {
    Column(
        modifier = Modifier
            .width(GuideGrid.SIDEBAR_WIDTH_DP.dp)
            .fillMaxHeight()
            .padding(end = 12.dp)
    ) {
        Text(
            text = stringResource(R.string.guide_groups),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 10.dp, top = 4.dp, bottom = 6.dp)
        )
        val indicatorMotionMs = rememberMotionMs(180)
        var selectedTop by remember { mutableStateOf<Float?>(null) }
        var selectedHeight by remember { mutableStateOf(0f) }
        val indicatorTop = remember { Animatable(0f) }
        val indicatorHeight = remember { Animatable(0f) }
        var indicatorSeeded by remember { mutableStateOf(false) }
        LaunchedEffect(selectedTop, selectedHeight, indicatorMotionMs) {
            val top = selectedTop ?: return@LaunchedEffect
            val height = selectedHeight
            if (!indicatorSeeded || indicatorMotionMs == 0) {
                indicatorTop.snapTo(top)
                indicatorHeight.snapTo(height)
                indicatorSeeded = true
            } else {
                launch {
                    indicatorTop.animateTo(
                        top,
                        tween(indicatorMotionMs, easing = KB_EASE)
                    )
                }
                launch {
                    indicatorHeight.animateTo(
                        height,
                        tween(indicatorMotionMs, easing = KB_EASE)
                    )
                }
            }
        }
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (indicatorSeeded) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, indicatorTop.value.roundToInt()) }
                        .fillMaxWidth()
                        .height(with(density) { indicatorHeight.value.toDp() })
                        .clip(KBShapePill)
                        .background(KBAccent.copy(alpha = 0.18f), KBShapePill)
                        .border(1.dp, KBAccent.copy(alpha = 0.35f), KBShapePill)
                )
            }
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().focusGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                itemsIndexed(items = groups, key = { _, label -> "sidebar-$label" }) { index, label ->
                    val selected = label == selectedGroup
                    val requester = remember(label) { FocusRequester() }
                    RegisterGridRequester(requesters, label, requester)
                    var focused by remember(label) { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coordinates ->
                                if (selected) {
                                    val bounds = coordinates.boundsInParent()
                                    selectedTop = bounds.top
                                    selectedHeight = bounds.height
                                }
                            }
                            .focusRequester(requester)
                            .onFocusChanged {
                                focused = it.isFocused
                                if (it.isFocused) onRowFocus()
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                if (isGuideActivateKey(event.key) &&
                                    event.nativeKeyEvent.repeatCount > 0
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                onKey(index, event.key)
                            }
                            // G1: one merged TalkBack stop, with selected state
                            // and a click action. The D-pad handler above stays
                            // the single activation path (no clickable added).
                            .semantics(mergeDescendants = true) {
                                role = Role.Button
                                this.selected = selected
                                onClick {
                                    onSelect(label)
                                    true
                                }
                            }
                            .focusable()
                            .clip(KBShapePill)
                            .background(
                                if (focused) KBAccent.copy(alpha = 0.18f) else Color.Transparent,
                                KBShapePill
                            )
                            .border(
                                width = if (focused) 2.dp else 0.dp,
                                color = if (focused) KBAccent else Color.Transparent,
                                shape = KBShapePill
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .background(KBAccent, CircleShape)
                            )
                        }
                        Text(
                            text = groupLabel(label),
                            color = when {
                                focused -> KBAccentText
                                selected -> KBAccentText
                                else -> KBTextHi
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = groupCount(label).toString(),
                            color = if (focused) KBAccentText else KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }
        }
        }
    }
}

/** The fixed channel column's cell: logo, name, number, and the live press. */
@Composable
private fun ChannelCell(
    row: GridRowModel,
    rowIndex: Int,
    isFocusedRow: Boolean,
    guidePending: Boolean,
    requester: FocusRequester,
    onKey: (Int, Key) -> Boolean,
    onFocus: (Int) -> Unit,
    onPlay: () -> Unit,
    onShowActions: (() -> Unit)? = null,
) {
    val item = row.item
    var focused by remember(row.channelKey) { mutableStateOf(false) }
    var longPressFired by remember(row.channelKey) { mutableStateOf(false) }
    val channelTitle = item.channel.displayName.ifBlank {
        stringResource(R.string.guide_grid_live_channel)
    }
    val number = item.channel.tvgChno?.trim()?.takeIf { it.isNotBlank() }
    val spoken = buildList {
        add(channelTitle)
        number?.let { add(it) }
        if (guidePending) add(stringResource(R.string.guide_loading_guide))
    }.joinToString(" · ")
    Box(
        modifier = Modifier
            .width(GuideGrid.CHANNEL_COLUMN_WIDTH_DP.dp)
            .fillMaxHeight()
            .padding(end = 4.dp)
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus(rowIndex)
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Menu &&
                    onShowActions != null
                ) {
                    onShowActions()
                    return@onPreviewKeyEvent true
                }
                if (event.type == KeyEventType.KeyUp &&
                    isGuideActivateKey(event.key) && longPressFired
                ) {
                    longPressFired = false
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (isGuideActivateKey(event.key)) {
                    val repeats = event.nativeKeyEvent.repeatCount
                    if (repeats == 0) longPressFired = false
                    if (repeats >= LONG_PRESS_REPEAT_COUNT) {
                        if (!longPressFired && onShowActions != null) {
                            longPressFired = true
                            onShowActions()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (repeats > 0) return@onPreviewKeyEvent true
                }
                onKey(rowIndex, event.key)
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                selected = focused
                contentDescription = spoken
                onClick {
                    onPlay()
                    true
                }
            }
            .kbCustomActions(
                actions = emptyList(),
                onMoreActions = onShowActions
            )
            .focusable()
            .clip(KBShapeChip)
            .background(if (focused) KBAccent.copy(alpha = 0.20f) else KBSurface)
            .border(
                width = 1.dp,
                color = if (focused) KBAccent else Color.Transparent,
                shape = KBShapeChip
            )
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val logoUrl = com.kennyb1201.kbstream.data.iptv.ChannelLogos.bestLogoUrl(
                item.channel.logoUrl,
                item.epgChannel?.iconUrl
            )
            val safeLogoUrl = com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy
                .autoFetchUrl(
                    logoUrl,
                    com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.Kind.LOGO
                )
            // One request per logo, sized to the 20dp the mark is drawn at
            // inside its 28dp plate. Rebuilding it per recomposition re-ran
            // Coil's request for every visible row on every focus move, and
            // no size meant a full-size logo decode for a 20dp mark.
            val logoContext = LocalContext.current
            val logoSizePx = with(LocalDensity.current) { 20.dp.roundToPx() }
            var failedLogo by remember(safeLogoUrl) { mutableStateOf<String?>(null) }
            Box(
                // F12b: 28dp, not 34 - the logo and the name line have to fit
                // 44dp of a 48dp row - a 56dp row now, so it has more room (F4:
                // the group line that used to sit under
                // the name is gone, so the second line is only the number or the
                // loading state).
                modifier = Modifier
                    .size(28.dp)
                    .clip(KBShapeChip)
                    .background(KBVoid.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                if (!safeLogoUrl.isNullOrBlank() && failedLogo != safeLogoUrl) {
                    AsyncImage(
                        model = remember(logoContext, safeLogoUrl, logoSizePx) {
                            ImageRequest.Builder(logoContext)
                                .data(safeLogoUrl)
                                .logoArt()
                                .size(logoSizePx, logoSizePx)
                                .build()
                        },
                        contentDescription = item.channel.displayName,
                        contentScale = ContentScale.Fit,
                        onError = { failedLogo = safeLogoUrl },
                        modifier = Modifier.fillMaxSize().padding(4.dp)
                    )
                } else {
                    // F5: no/broken logo means the NAME only - never a
                    // broken-image box (F2f), same initials rule everywhere.
                    Text(
                        text = com.kennyb1201.kbstream.data.iptv.ChannelLogos.initials(
                            item.channel.displayName
                        ),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Column(modifier = Modifier.padding(start = 8.dp)) {
                Text(
                    text = channelTitle,
                    color = if (focused || isFocusedRow) KBTextHi else KBTextLo,
                    // F12b: labelMedium, so the name and its number still fit
                    // the row without the second line being clipped (F4).
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isFocusedRow) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // The loading state, or nothing: channel numbers are no
                // longer printed under the name. The group title used to sit
                // here too and was removed for the same reason - the group is
                // still the sidebar row and the header title.
                Text(
                    text = when {
                        guidePending -> stringResource(R.string.guide_loading_guide)
                        else -> " "
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * One row of program cells, scrolled by the shared horizontal state.
 *
 * Cells are drawn at their real width and clipped to the window; the now-line
 * lives inside the scrolled content so it tracks the time axis, not the screen.
 */
@Composable
private fun ProgramRow(
    modifier: Modifier = Modifier,
    row: GridRowModel,
    rowIndex: Int,
    window: GridWindow,
    nowMsState: State<Long>,
    isFocusedRow: Boolean,
    /** Reads the focused cell id only when this row is the focused row (F5). */
    focusedCellIdProvider: () -> String?,
    reminderKeys: Set<String>,
    /** The pass's resolved games; each cell asks [scoreFor] what it draws (F3b). */
    scores: List<GuideScore>,
    channelId: String,
    requesters: MutableMap<String, FocusRequester>,
    timeScroll: ScrollState,
    /** The cell a handoff is scrolling towards, kept composed (F6b). */
    pendingCellIdProvider: () -> String?,
    onCellFocus: (Int, GridCell) -> Unit,
    onKey: (Int, GridCell, Key) -> Boolean,
    onToggleReminder: (IptvChannelWithEpg, GridCell) -> Unit,
    onToggleFavorite: ((IptvChannelWithEpg) -> Unit)? = null,
    onCatchup: ((IptvChannelWithEpg, GridCell) -> Unit)? = null,
    onHideChannel: ((IptvChannelWithEpg) -> Unit)? = null,
    onShowActions: ((IptvChannelWithEpg) -> Unit)? = null,
    onActivate: (IptvChannelWithEpg, GridCell) -> Unit,
    rowHeight: Dp = GRID_ROW_HEIGHT,
) {
    val focusedCellId = if (isFocusedRow) focusedCellIdProvider() else null
    val pendingCellId = pendingCellIdProvider()
    val currentFocusedCellId = rememberUpdatedState(focusedCellId)
    // A channel with no programmes in the window is one wide gap: its cell names
    // the channel instead of drawing a blank box (TiviMate parity, 2026-11-26).
    val gapOnlyRow = remember(row.cells) { isGapOnlyRow(row.cells) }

    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        // The row draws the viewport plus a screen of slack, not its whole span
        // (round four F6b). The scroll POSITION is sampled per viewport-width
        // rather than per pixel: a per-pixel read here would recompose every row
        // on every scroll frame, which is the cost this is meant to remove. The
        // scrolled content keeps its full width below, so the range, the hour
        // marks and the now-line are untouched - only what is COMPOSED changes.
        val density = LocalDensity.current
        // The scroll state is in PIXELS and the cells are measured in dp, so both
        // forms of the viewport are needed: the px one to turn a scroll offset
        // into a page, the dp one to hand the slice its geometry.
        val viewportPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val viewportDp = maxWidth.value.roundToInt().coerceAtLeast(1)
        val page by remember(viewportPx) { derivedStateOf { timeScroll.value / viewportPx } }
        val cellWidths = remember(row.cells) {
            row.cells.map { cellWidthDp(it.startUtcMillis, it.endUtcMillis) }
        }
        // Both the cell focus is on and the cell it is being handed to: a cell
        // that is not composed has no focus node, so the window is what gives.
        val anchors = remember(row.cells, focusedCellId, pendingCellId) {
            listOfNotNull(
                row.cells.indexOfFirst { it.id == focusedCellId }.takeIf { it >= 0 },
                row.cells.indexOfFirst { it.id == pendingCellId }.takeIf { it >= 0 }
            ).distinct()
        }
        val slice = remember(cellWidths, page, viewportDp, anchors) {
            guideRowSlice(
                cellWidths = cellWidths,
                scrollDp = page * viewportDp,
                viewportDp = viewportDp,
                anchors = anchors
            )
        }

        Row(modifier = Modifier.horizontalScroll(timeScroll).height(rowHeight)) {
            // The scrolled content is the WINDOW's width (F1b): 2160dp for the
            // six-hour span at 6dp a minute, and the cells are laid out at their
            // real widths inside it.
            Box(
                modifier = Modifier
                    .width(gridContentWidthDp(window).dp)
                    .height(rowHeight)
                    // F7.3: the now-line is drawn from the clock state in the
                    // draw phase, so a 30s tick does not recompose the row.
                    .drawBehind {
                        val now = nowMsState.value
                        if (now in window.startUtcMillis until window.endUtcMillis) {
                            val offsetDp = ((now - window.startUtcMillis) / 60_000L *
                                GRID_SCALE_DP_PER_MIN).toInt()
                            drawRect(
                                color = KBAccent.copy(alpha = 0.9f),
                                topLeft = Offset(offsetDp.dp.toPx(), 0f),
                                size = Size(2.dp.toPx(), size.height)
                            )
                        }
                    }
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // The cells before the slice are their real width, as a
                    // spacer: the row's geometry is unchanged, its composition is
                    // not.
                    if (slice.leadDp > 0) {
                        Spacer(modifier = Modifier.width(slice.leadDp.dp))
                    }
                    for (cellIndex in slice.from..slice.to) {
                        val cell = row.cells.getOrNull(cellIndex) ?: continue
                        key(cell.id) {
                            // The node is filed for as long as this cell is
                            // composed, and taken back out when the slice drops
                            // it (2026-12-07, see [RegisterGridRequester]).
                            val cellRequester = remember(cell.id) { FocusRequester() }
                            RegisterGridRequester(requesters, cell.id, cellRequester)
                            // Per-cell derived focus: only the old and new
                            // cells flip their boolean (F5, 2026-12-16).
                            val cellFocused by remember(cell.id) {
                                derivedStateOf { cell.id == currentFocusedCellId.value }
                            }
                            // F3b: ONE lookup for both surfaces - the phone cell
                            // calls the same function. F7.3: the clock is read
                            // inside the cell's own derived state, not the row.
                            ProgramCell(
                                cell = cell,
                                channelName = row.item.channel.displayName,
                                gapOnlyRow = gapOnlyRow,
                                isFocused = cellFocused,
                                nowMsState = nowMsState,
                                channelId = channelId,
                                scores = scores,
                                windowStartUtcMillis = window.startUtcMillis,
                                reminderKeys = reminderKeys,
                                requester = cellRequester,
                                onKey = { key -> onKey(rowIndex, cell, key) },
                                onFocus = { onCellFocus(rowIndex, cell) },
                                isFavorite = row.item.isFavorite,
                                hasCatchup = row.item.channel.catchupSource != null ||
                                    row.item.channel.catchup != null,
                                onToggleReminder = { onToggleReminder(row.item, cell) },
                                onToggleFavorite = onToggleFavorite?.let { { it(row.item) } },
                                onOpenCatchup = onCatchup?.let { { it(row.item, cell) } },
                                onHideChannel = onHideChannel?.let { { it(row.item) } },
                                onActivate = { onActivate(row.item, cell) },
                                onLongPress = onShowActions?.let { { it(row.item) } }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One program or gap cell. */
@Composable
internal fun ProgramCell(
    cell: GridCell,
    /** The row's channel: a gap-only row draws it in place of a blank title. */
    channelName: String,
    /** True when this row has no programme at all in the window. */
    gapOnlyRow: Boolean,
    isFocused: Boolean,
    nowMsState: State<Long>,
    channelId: String,
    scores: List<GuideScore>,
    /** The window's left edge, for the internal half-hour ticks (F2). */
    windowStartUtcMillis: Long,
    reminderKeys: Set<String>,
    requester: FocusRequester,
    onKey: (Key) -> Boolean,
    onFocus: () -> Unit,
    isFavorite: Boolean = false,
    hasCatchup: Boolean = false,
    onToggleReminder: (() -> Unit)? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onOpenCatchup: (() -> Unit)? = null,
    onHideChannel: (() -> Unit)? = null,
    onActivate: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null
) {
    var focused by remember(cell.id) { mutableStateOf(false) }
    var longPressFired by remember(cell.id) { mutableStateOf(false) }
    // B5: Guide item-level recomposition count, beside the root counter and
    // Detail's per-item ticks.
    val guideCellComposed = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    androidx.compose.runtime.SideEffect {
        com.kennyb1201.kbstream.data.reporting.RecompositionTrace.noteItem(
            com.kennyb1201.kbstream.data.reporting.RecompositionTrace.SURFACE_GUIDE,
            android.os.SystemClock.elapsedRealtime(),
            firstComposition = !guideCellComposed.getAndSet(true)
        )
    }
    val use24Hour = rememberUse24HourClock()
    val readableTitle = gridCellTitle(
        cell = cell,
        channelName = channelName,
        gapOnlyRow = gapOnlyRow,
        gapText = stringResource(R.string.guide_grid_no_program)
    )
    val widthDp = cellWidthDp(cell.startUtcMillis, cell.endUtcMillis)
    val width = widthDp.dp
    // F7.3: per-cell derived state - only a cell whose live/score status
    // actually changes recomposes on a clock tick.
    val isLive by remember(cell.id) {
        derivedStateOf {
            val now = nowMsState.value
            !cell.isGap && now >= cell.startUtcMillis && now < cell.endUtcMillis
        }
    }
    val score by remember(cell.id, channelId, scores) {
        derivedStateOf { scoreFor(channelId, cell, nowMsState.value, scores) }
    }
    val fillFraction by remember(cell.id) {
        derivedStateOf {
            val now = nowMsState.value
            if (!cell.isGap && now >= cell.startUtcMillis && now < cell.endUtcMillis) {
                liveFillFraction(cell, now)
            } else {
                0f
            }
        }
    }
    val reminderSet = score == null && !cell.isGap && reminderKeys.contains(
        ReminderRules.reminderKey(channelId, cell.startUtcMillis)
    )
    val spoken = buildList {
        if (channelName.isNotBlank()) add(channelName)
        add(readableTitle)
        add(formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour))
        if (isLive) add(stringResource(R.string.guide_on_now))
        if (reminderSet) add(stringResource(R.string.guide_grid_reminder_set))
    }.joinToString(" · ")
    // Batch 2: remember the live-only animation. A future or ended cell has no
    // fill to animate, so it no longer carries an Animatable for its lifetime.
    val animatedFill: Float = if (isLive) {
        val liveAnimatedFill by animateFloatAsState(
            targetValue = fillFraction,
            animationSpec = tween(durationMillis = 240),
            label = "gridCellFill"
        )
        liveAnimatedFill
    } else {
        0f
    }

    // The half-hour stripe (F2): the fill alternates with the parity of the
    // half-hour the cell STARTS in, so neighbouring columns differ even where
    // the border is missed. Focus always lifts to the raised fill - parity must
    // never make the focused cell the dim one - and the accent ring carries the
    // focus itself.
    val evenStripe = halfHourStripeEven(cell.startUtcMillis)
    // F3b: the second line is the score while a game is on (or reading Final
    // after it), and the reminder marker otherwise - the two never share it.
    // Its presence caps the title back to one line (see cellTitleMaxLines).
    val secondLine = score?.line ?: "REMINDER SET".takeIf { reminderSet }
    // A program that runs over the half-hour is ONE cell with a divider at each
    // boundary it crosses (F2), drawn under the text.
    val boundaryTicks = remember(cell.startUtcMillis, cell.endUtcMillis, windowStartUtcMillis) {
        halfHourBoundaryTicks(cell.startUtcMillis, cell.endUtcMillis, windowStartUtcMillis)
    }

    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            // The 1dp right/bottom inset is the gutter that makes a cell edge a
            // LINE rather than two nearly identical surfaces meeting (F2). The
            // row height absorbs the bottom one; focus draws inside it.
            .padding(end = 1.dp, bottom = 1.dp)
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Menu &&
                    onLongPress != null
                ) {
                    onLongPress()
                    return@onPreviewKeyEvent true
                }
                if (event.type == KeyEventType.KeyUp &&
                    isGuideActivateKey(event.key) && longPressFired
                ) {
                    longPressFired = false
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (isGuideActivateKey(event.key)) {
                    val repeats = event.nativeKeyEvent.repeatCount
                    if (repeats == 0) longPressFired = false
                    if (repeats >= LONG_PRESS_REPEAT_COUNT) {
                        if (!longPressFired && onLongPress != null) {
                            longPressFired = true
                            onLongPress()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (repeats > 0) return@onPreviewKeyEvent true
                }
                onKey(event.key)
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                selected = focused || isFocused
                contentDescription = spoken
                if (!cell.isGap && onActivate != null) {
                    onClick {
                        onActivate()
                        true
                    }
                }
            }
            .kbCustomActions(
                actions = if (cell.isGap) {
                    emptyList()
                } else {
                    buildList {
                        val future = cell.startUtcMillis > nowMsState.value
                        if (future && onToggleReminder != null) {
                            add(
                                KBCustomAction(
                                    label = if (reminderSet) {
                                        stringResource(R.string.guide_remove_reminder_2)
                                    } else {
                                        stringResource(
                                            R.string.guide_remind_me_title,
                                            cell.title?.takeIf { it.isNotBlank() }
                                                ?: stringResource(R.string.guide_next_program)
                                        )
                                    },
                                    onAction = onToggleReminder
                                )
                            )
                        }
                        if (onToggleFavorite != null) {
                            add(
                                KBCustomAction(
                                    label = if (isFavorite) {
                                        stringResource(R.string.guide_remove_from_favorites_2)
                                    } else {
                                        stringResource(R.string.guide_add_to_favorites_2)
                                    },
                                    onAction = onToggleFavorite
                                )
                            )
                        }
                        if (hasCatchup && onOpenCatchup != null) {
                            add(
                                KBCustomAction(
                                    label = stringResource(R.string.guide_catch_up_tv_2),
                                    onAction = onOpenCatchup
                                )
                            )
                        }
                        if (onHideChannel != null) {
                            add(
                                KBCustomAction(
                                    label = stringResource(R.string.guide_hide_this_channel),
                                    onAction = onHideChannel
                                )
                            )
                        }
                    }
                },
                onMoreActions = onLongPress
            )
            .focusable()
            .clip(KBShapeCard)
            .background(
                when {
                    cell.isGap -> KBVoid.copy(alpha = 0.35f)
                    focused || isFocused -> KBSurfaceRaised
                    evenStripe -> KBSurface
                    else -> KBSurfaceRaised
                }
            )
            // The live fill's gradient is drawn in drawBehind so the animated
            // fraction is read at draw time rather than recomposing the cell
            // on every animation frame (F5, 2026-12-16).
            .drawBehind {
                if (isLive && !cell.isGap) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to KBAccent.copy(alpha = 0.30f),
                            animatedFill to KBAccent.copy(alpha = 0.30f),
                            animatedFill to Color.Transparent,
                            1f to Color.Transparent
                        )
                    )
                }
            }
            .border(
                width = if (focused || isFocused) 2.dp else 1.dp,
                color = when {
                    focused || isFocused -> KBAccent
                    isLive -> KBAccent.copy(alpha = 0.45f)
                    // F2: a real edge, not two surfaces meeting. Gaps get it
                    // too, so a hole in the schedule still shows its column.
                    else -> KBTextLo.copy(alpha = 0.35f)
                },
                shape = KBShapeCard
            )
    ) {
        // Internal half-hour ticks, behind the text: an hour boundary stronger
        // than a :30, inside a cell that crosses one.
        boundaryTicks.forEach { tick ->
            Box(
                modifier = Modifier
                    .offset(x = tick.offsetDp.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(
                        if (tick.isHour) KBTextLo.copy(alpha = 0.35f)
                        else KBTextLo.copy(alpha = 0.18f)
                    )
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                // F12a: 4dp, not 6 - the text plus padding has to fit the row.
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                // A gap-only row names its channel; a hole in a populated row
                // stays blank, so the name does not read as a programme.
                text = gridCellTitle(cell, channelName, gapOnlyRow, gapText = ""),
                color = if (cell.isGap) KBTextLo else KBTextHi,
                // F3: two lines where the cell is a half-hour or wider, one
                // where it is not - one rule, in GuideGridRules.
                style = MaterialTheme.typography.labelMedium.copy(lineHeight = 15.sp),
                fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = cellTitleMaxLines(widthDp, secondLine != null),
                overflow = TextOverflow.Ellipsis
            )
            if (secondLine != null) {
                Text(
                    text = secondLine,
                    color = if (score?.live == false) KBTextLo else KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * The top band (F13/F14, round 3): the preview in the left corner, the focused
 * program's block beside it.
 *
 * The band is chrome above both columns, so nothing is drawn under it and no
 * cell moves when it changes (F13a). Its height is the preview's state, not the
 * content's: 135dp - exactly the preview's 16:9 box - while the preview is
 * drawn, and the block's own fixed text height when it is not (F14b/T8).
 */
/**
 * Batch 2: the top band's own state host. Focus and clock reads live here so
 * the whole guide root is not invalidated by every D-pad step or 30s tick.
 */
@Composable
private fun GuideTopBandHost(
    rows: List<GridRowModel>,
    focusedRowState: State<Int>,
    focusedCellIdState: State<String?>,
    nowMsState: State<Long>,
    walkState: State<Boolean>,
    previewEnabled: Boolean,
    previewChannel: IptvChannelWithEpg?,
    previewMuted: Boolean,
    previewExplicit: Boolean,
    playerActive: Boolean,
) {
    val focusedRow = focusedRowState.value
    val focusedCellId = focusedCellIdState.value
    val nowMs = nowMsState.value
    val focusedItem = rows.getOrNull(focusedRow)?.item
    val focusedRowCells = rows.getOrNull(focusedRow)?.cells.orEmpty()
    val focusedCell = remember(focusedRowCells, focusedCellId) {
        focusedRowCells.firstOrNull { it.id == focusedCellId }
    }
    // F14c: the block's cell is the focused one, or - for a gap, or before the
    // grid has focus at all - the focused row's live program, the same rule the
    // removed strip used.
    val detailCell = focusedCell?.takeUnless { it.isGap }
        ?: focusedRowCells.firstOrNull {
            !it.isGap && nowMs >= it.startUtcMillis && nowMs < it.endUtcMillis
        }
    GridTopBand(
        previewEnabled = previewEnabled,
        previewChannel = previewChannel,
        previewMuted = previewMuted,
        previewExplicit = previewExplicit,
        playerActive = playerActive,
        walkState = walkState,
        item = focusedItem,
        cell = detailCell,
        nowMs = nowMs,
        hasCatchup = focusedItem?.let {
            it.channel.catchupSource != null || it.channel.catchup != null
        } == true,
    )
}

@Composable
private fun GridTopBand(
    previewEnabled: Boolean,
    previewChannel: IptvChannelWithEpg?,
    previewMuted: Boolean = true,
    previewExplicit: Boolean = false,
    /** A fullscreen player is up: the preview pauses until it clears. */
    playerActive: Boolean,
    /** True while the viewer is walking/scrolling the grid: pause the preview. */
    walkState: State<Boolean>,
    item: IptvChannelWithEpg?,
    cell: GridCell?,
    nowMs: Long,
    hasCatchup: Boolean,
) {
    // F13c: no chosen preview channel means no preview at all - it never
    // autoplays a channel nobody chose. An explicit single-OK tune creates the
    // preview even when nothing has been watched yet (amended F1).
    val channel = previewChannel?.takeIf { previewEnabled }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (channel != null) GRID_BAND_WITH_PREVIEW else GRID_BAND_TEXT_HEIGHT),
        shape = KBShapePanel,
        colors = SurfaceDefaults.colors(
            containerColor = KBSurface.copy(alpha = 0.92f),
            contentColor = KBTextHi
        )
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (channel != null) {
                GridPreview(
                    channel = channel.channel,
                    muted = previewMuted,
                    explicit = previewExplicit,
                    playerActive = playerActive,
                    walkState = walkState,
                    modifier = Modifier
                        .width(GRID_PREVIEW_WIDTH)
                        .height(GRID_PREVIEW_HEIGHT)
                )
            }
            GridDetailBlock(
                item = item,
                cell = cell,
                nowMs = nowMs,
                hasCatchup = hasCatchup,
                showPreviewHint = previewEnabled,
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
    }
}

/**
 * F13: the last channel watched, playing in the band's left corner - with
 * audio, because hearing it while browsing is the point - and never following
 * focus (F13b: re-tuning on every arrow would rebuffer constantly).
 *
 * It is a PREVIEW, not a player (F13e): the channel's own stream URL and
 * headers, subtitles off the way live TV starts them, no controls, no seek.
 * F13f restored by amended F1 (2026-12-16): display-only - nothing here is
 * focusable or clickable, so the D-pad chain is unchanged and single/double OK
 * acts on the focused grid cell. A preview retune keys the player on the
 * channel's identity, URL and headers (PreviewSource) so headers are never
 * inherited from the previous channel.
 */
@Composable
private fun GridPreview(
    channel: IptvChannel,
    muted: Boolean = true,
    /** Batch D1: an explicit tune may reach a private/LAN stream; auto may not. */
    explicit: Boolean = false,
    /** A fullscreen player is up: the preview is not the audio any more. */
    playerActive: Boolean,
    /** True while the guide is being walked/scrolled: pause the decode. */
    walkState: State<Boolean>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val previewSource = remember(channel.id, channel.streamUrl, channel.headers) {
        PreviewSource(
            channelId = channel.id,
            streamUrl = channel.streamUrl,
            headers = channel.headers
        )
    }
    // Reset per channel source: an explicit tune to a new channel gets its own
    // one-attempt failure state (F13h bounds retries per tune).
    val autoPreviewAllowed = com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.allowsAutoFetch(
        channel.streamUrl,
        com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.Kind.STREAM
    )
    val streamAllowed = explicit &&
        com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.allowsStreamUrl(channel.streamUrl) ||
        autoPreviewAllowed
    var failed by remember(previewSource, explicit) {
        mutableStateOf(channel.streamUrl.isBlank() || !streamAllowed)
    }
    var buffering by remember(previewSource) { mutableStateOf(false) }

    // F13g/A1: created when the grid opens and released when it closes, when
    // the toggle turns it off and when full-screen playback starts. Keying on
    // playerActive makes that last case a real release: the composable stays
    // under the overlay, so pause-only kept the decoder, surface, buffer and
    // socket held during live playback. Returning to the guide builds a fresh
    // player and prepares it once.
    val previewLeaseHolder = remember(previewSource, explicit, playerActive) {
        arrayOfNulls<com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease>(1)
    }
    val previewPlayerHolder = remember(previewSource, explicit, playerActive) {
        arrayOfNulls<ExoPlayer>(1)
    }
    val previewSuperseded = remember(previewSource, explicit, playerActive) {
        java.util.concurrent.atomic.AtomicBoolean(false)
    }
    val previewPlayer = remember(previewSource, explicit, playerActive) {
        if (playerActive || channel.streamUrl.isBlank() || !streamAllowed) {
            // Fullscreen playback owns the box: never construct a preview
            // player while it is active (null, no ExoPlayer factory call).
            null
        } else {
            // B2: claim the host lease BEFORE constructing the player. A null
            // claim constructs nothing and starts no socket. A later preview or
            // tune supersedes this lease and stops the player's socket at once.
            val stopOnSupersede = {
                previewSuperseded.set(true)
                val active = previewPlayerHolder[0]
                if (active != null) {
                    val stop = Runnable { runCatching { active.stop() } }
                    if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                        stop.run()
                    } else {
                        android.os.Handler(android.os.Looper.getMainLooper()).post(stop)
                    }
                }
            }
            val gate = com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.shared
            val lease = gate.claimPreview(channel.streamUrl)
            if (lease == null) {
                null
            } else {
                gate.armSupersede(lease) { stopOnSupersede() }
                val built = runCatching {
                    // H4: preview uses the shared IPTV OkHttp client (manual
                    // redirect guard + stripped cross-host headers), not a fresh
                    // HttpURLConnection per channel.
                    val dataSource = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
                        com.kennyb1201.kbstream.data.iptv.IptvHttpClient.streamClient()
                    ).apply {
                        if (channel.headers.isNotEmpty()) {
                            setDefaultRequestProperties(channel.headers)
                        }
                    }
                    ExoPlayer.Builder(context.applicationContext)
                        .setLoadControl(
                            DefaultLoadControl.Builder()
                                .setBufferDurationsMs(
                                    PREVIEW_MIN_BUFFER_MS,
                                    PREVIEW_MAX_BUFFER_MS,
                                    PREVIEW_BUFFER_FOR_PLAYBACK_MS,
                                    PREVIEW_BUFFER_AFTER_REBUFFER_MS
                                )
                                .build()
                        )
                        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
                        .build()
                }.getOrNull()
                if (built == null) {
                    lease.release()
                    previewLeaseHolder[0] = null
                    null
                } else if (previewSuperseded.get() || !gate.isLeaseActive(lease)) {
                    // Superseded while the player was being built: never start
                    // its socket; release it and let the caller stay null.
                    runCatching { built.stop() }
                    runCatching { built.release() }
                    lease.release()
                    previewLeaseHolder[0] = null
                    previewPlayerHolder[0] = null
                    null
                } else {
                    previewLeaseHolder[0] = lease
                    previewPlayerHolder[0] = built
                    built
                }
            }
        }
    }

    // F13h: one attempt per tune. A dead feed leaves the still in place -
    // no toast, no retry loop - and the player is stopped so it is not
    // reconnecting behind the still. Changing source releases the old player
    // below before the new effect prepares, so only one preview is prepared.
    DisposableEffect(previewPlayer, previewSource) {
        val player = previewPlayer ?: return@DisposableEffect onDispose { }
        // H4: the lease was claimed before construction, so the preview socket
        // always holds it; the prefetcher skips this host and a tune supersedes it.
        val previewLease = previewLeaseHolder[0]
        if (previewLease != null) {
            com.kennyb1201.kbstream.data.reporting.LivePlaybackDiagnostics
                .notePreviewLeaseClaimed()
        }
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                failed = true
                buffering = false
                runCatching { player.stop() }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
            }
        }
        player.addListener(listener)
        // F1 (2026-11-12): the preview decodes what its BOX can show, not what
        // the stream offers. Without this ceiling a 1080p rendition was decoded
        // behind a 480x270 corner while the grid scrolled - the contention that
        // made both lag. Subtitles stay off the way live TV starts them.
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .setMaxVideoSize(PREVIEW_MAX_VIDEO_WIDTH_PX, PREVIEW_MAX_VIDEO_HEIGHT_PX)
            .setMaxVideoBitrate(PREVIEW_MAX_VIDEO_BITRATE)
            .build()
        player.setMediaItem(MediaItem.fromUri(channel.streamUrl))
        player.prepare()
        player.playWhenReady = true
        player.volume = 0f
        buffering = true
        onDispose {
            runCatching {
                player.removeListener(listener)
                player.stop()
                player.clearMediaItems()
                player.release()
            }
            previewLease?.release()
            previewLeaseHolder[0] = null
            previewPlayerHolder[0] = null
            if (previewLease != null) {
                com.kennyb1201.kbstream.data.reporting.LivePlaybackDiagnostics
                    .notePreviewLeaseReleased()
            }
        }
    }

    // F13g (2026-11-26): the preview plays only while it is the foreground
    // audio. Two states take that away, and neither disposes this composition:
    //
    //  - the app leaving the foreground (TV Home, an input switch) STOPS the
    //    activity with the composition retained, so the release above never ran
    //    and the audio kept playing over the launcher - the picture had no
    //    surface to survive, the audio did. This state still pauses rather than
    //    releasing, so returning from Home does not re-buffer;
    //  - a fullscreen player starting. It is an OVERLAY arm above the host, so
    //    the guide stays composed underneath it; playerActive now removes the
    //    preview player entirely (releasing decoder and socket), which fixes
    //    the reported double audio and the held resource.
    //
    // Backgrounding pauses rather than releases, so returning from Home does
    // not re-buffer; playerActive releases the player above. One gate covers
    // both: a failed preview stopped itself and is never restarted (F13h), and
    // a resume while the app is still in the background must not happen.
    val lifecycleOwner = LocalLifecycleOwner.current
    var inForeground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> inForeground = true
                Lifecycle.Event.ON_STOP -> inForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val gridWalking by walkState
    val canPlay = previewCanPlay(
        inForeground = inForeground,
        playerActive = playerActive,
        failed = failed,
    ) && !gridWalking
    LaunchedEffect(previewPlayer, canPlay, muted) {
        val player = previewPlayer ?: return@LaunchedEffect
        if (player.playWhenReady != canPlay) player.playWhenReady = canPlay
        val targetVolume = if (muted) 0f else 1f
        if (player.volume != targetVolume) player.volume = targetVolume
    }

    Box(
        modifier = modifier
            .clip(KBShapePanel)
            .background(KBVoid)
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePanel),
        contentAlignment = Alignment.Center
    ) {
        if (!failed && previewPlayer != null) {
            // F2 (2026-11-12): the view is built ONCE per player, in the
            // factory, with no `update` block - so a rendered frame never enters
            // a Compose snapshot. Keying on the player rebuilds the PlayerView
            // when an explicit tune swaps the source. PlayerView's default
            // output is a SurfaceView, composited outside Compose, and the
            // preview's own state (`failed`) is local to this composable:
            // nothing per-frame reaches the grid's recomposition scope.
            val attachedPlayer = previewPlayer
            key(attachedPlayer) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            player = attachedPlayer
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            // The channel's own still - logo over name - so a dead feed reads
            // as "this channel", not as a black box.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                val logoUrl = channel.logoUrl
                val safeLogoUrl = com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy
                    .autoFetchUrl(
                        logoUrl,
                        com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.Kind.LOGO
                    )
                val logoContext = LocalContext.current
                val logoSizePx = with(LocalDensity.current) { 64.dp.roundToPx() }
                var failedLogo by remember(safeLogoUrl) { mutableStateOf<String?>(null) }
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(KBShapeChip)
                        .background(KBVoid.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!safeLogoUrl.isNullOrBlank() && failedLogo != safeLogoUrl) {
                        AsyncImage(
                            model = remember(logoContext, safeLogoUrl, logoSizePx) {
                                ImageRequest.Builder(logoContext)
                                    .data(safeLogoUrl)
                                    .logoArt()
                                    .size(logoSizePx, logoSizePx)
                                    .build()
                            },
                            contentDescription = channel.displayName,
                            contentScale = ContentScale.Fit,
                            onError = { failedLogo = safeLogoUrl },
                            modifier = Modifier.fillMaxSize().padding(6.dp)
                        )
                    } else {
                        Text(
                            text = com.kennyb1201.kbstream.data.iptv.ChannelLogos.initials(
                                channel.displayName
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Text(
                    text = channel.displayName.ifBlank { "Live Channel" },
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
        // The playing preview names its channel without being a target
        // (amended F1 discoverability); the still already prints the name.
        if (!failed && previewPlayer != null) {
            Text(
                text = channel.displayName.ifBlank { "Live Channel" },
                color = KBTextHi,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(KBShapePill)
                    .background(KBVoid.copy(alpha = 0.72f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .widthIn(max = 190.dp)
            )
        }
        if (!failed && previewPlayer != null && buffering) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(KBShapePill)
                    .background(KBVoid.copy(alpha = 0.72f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                KBSpinner(size = 20.dp, strokeWidth = 2.dp)
                Text(
                    text = stringResource(R.string.guide_loading),
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * F14: the focused program, in a block at the top - title, meta line,
 * description and, while the program is live, its elapsed progress.
 *
 * Every element has a fixed number of lines (two, two, two), so the block is
 * the same height for a one-line description as for a three-line one and the
 * grid under it never jumps (F14b). The rules are the removed strip's own
 * (`focusedItem` + `focusedCell`, so a gap cell shows its row's live program,
 * F14c) and there is no rating badge: our guide data carries no rating and a
 * placeholder would say more than the data does.
 */
@Composable
private fun GridDetailBlock(
    item: IptvChannelWithEpg?,
    cell: GridCell?,
    nowMs: Long,
    hasCatchup: Boolean,
    showPreviewHint: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val channelName = item?.channel?.displayName?.ifBlank { "Live Channel" } ?: "Live Channel"
    val use24Hour = rememberUse24HourClock()
    val isLive = cell != null && !cell.isGap &&
        nowMs >= cell.startUtcMillis && nowMs < cell.endUtcMillis

    Column(modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = when {
                item == null -> "Choose a channel to see its programs."
                cell == null -> channelName
                else -> cell.title ?: "No program data"
            },
            color = if (item == null || cell == null) KBTextLo else KBTextHi,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            // F14b: two lines of room, always.
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    cell == null -> "Move right into the grid to pick a program."
                    else -> gridDetailMetaUi(channelName, cell, nowMs, use24Hour)
                },
                color = if (cell?.isGap == true || cell == null) KBTextLo else KBAccentText,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Amended F1 discoverability: a non-focusable line in the band
            // while the preview is on; no hint when preview is off.
            if (showPreviewHint) {
                Text(
                    text = stringResource(R.string.guide_ok_preview_ok_ok_watch),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        Text(
            text = when {
                item == null -> "Its programs and times are drawn across the grid."
                cell == null -> "Then its title, time and description land here."
                cell.isGap -> "Nothing scheduled in this span."
                !cell.description.isNullOrBlank() -> cell.description
                nowMs < cell.startUtcMillis -> "Press OK to set a reminder."
                nowMs >= cell.endUtcMillis && hasCatchup -> "Press OK for catch-up."
                nowMs >= cell.endUtcMillis -> "Ended · this channel has no catch-up."
                else -> "Press OK to watch."
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )
        if (isLive && cell != null) {
            // F14a: the live program's elapsed fraction. A future program says
            // "Starts in ..." on the meta line instead - a bar that never
            // moves would be a lie - and a past one gets no bar at all.
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(KBShapeChip)
                    .background(KBSurfaceRaised)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(liveFillFraction(cell, nowMs))
                        .fillMaxHeight()
                        .background(KBAccent)
                )
            }
        }
    }
}
