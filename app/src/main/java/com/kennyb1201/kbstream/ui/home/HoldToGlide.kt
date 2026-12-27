package com.kennyb1201.kbstream.ui.home

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import com.kennyb1201.kbstream.ui.components.PosterMenuModal
import com.kennyb1201.kbstream.ui.components.walkQuiet
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Hold to glide: a held D-pad direction glides the list instead of walking focus
 * card by card.
 *
 * The mechanism is a behavior port of the one the app this project descends from
 * shipped as "Focus Scrolling" (upstream commit `1ce5d23`, `ModernHomeContent.kt`
 * / `ModernHomeRows.kt`): the FIRST press (a KeyDown with `repeatCount == 0`) is
 * left entirely alone, so the focus system moves exactly one card / row and the
 * hero, the glow and the scale behave exactly as they always did. From the hold
 * onward the app takes the key over: a frame-driven coroutine scrolls the list at
 * a CONSTANT velocity and focus does not move at all, so a walk stops paying a
 * hero resolve, a focus-scale animation and a glow settle per step. On release the
 * scroll stops and focus lands once, on the item the list came to rest on - one
 * focus landing, so the hero resolves for it exactly as it would for a stepped
 * landing (and the Spotlight dwell-expand, which keys off a landing, works on it
 * unchanged).
 *
 * The numbers are [GlideRules]' (horizontal 1600 dp/s, vertical 2000 dp/s, a ramp
 * over the first ~130 ms, per-frame dt capped at 48 ms); they live in a
 * Compose-free file so a test can pin them.
 *
 * TRIGGERED ON THE WALL CLOCK, not on the platform's key repeats. KBCard's
 * long press documents the same field fact: plenty of TV
 * remotes, emulators and ADB-injected key streams never emit repeat KeyDown
 * events at all - one KeyDown, then KeyUp, however long the button was held. A
 * repeat-triggered glide would then be a glide on some hardware only. So a press
 * that is still down after [GlideHoldStartMs] starts gliding on its own, and a
 * platform that DOES send repeats just starts it a little sooner (repeats are
 * consumed, so a repeat can never move focus).
 *
 * A lost KeyUp is the one leak a wall-clock trigger has, because a remote that
 * sends no repeats has no further events to time. Two safety nets close it:
 * [GlideMaxMs] is an absolute ceiling on one glide, and when the platform HAS sent
 * repeats a gap with no event longer than its OWN cadence ends the glide (the last
 * repeat is the release we never saw - see [glideLostReleaseWindowMs] for why the
 * window follows the cadence rather than a fixed 160 ms). A repeat that arrives
 * AFTER the KeyUp is the reverse of that same signal - a tail, not a press - so it
 * owns nothing and starts nothing (see [glideRepeatStartsGlide]).
 */

/**
 * What the glide hook did on the last walk, in one line, for COPY DIAGNOSTICS.
 *
 * Added because the 12:39 paste could not say WHY a five-second hold glided
 * nothing: `walkSplit glide(none ons=0)` with `home: holdToGlide=true` is
 * consistent with five different failures, and they are fixed in five different
 * places - the switch never reached the hook, the hook is not on the focus path,
 * the key was Up (deliberately not a glide key), the platform sent a KeyUp per
 * repeat so the wall-clock timer never fired, or the list had no focus when the
 * timer did.
 *
 * So each link in that chain has its own counter, and the report prints them:
 * `ev` (key events this hook saw at all), `own` (events it owned - switch on and
 * a key of its axis), `d`/`r`/`u` (first presses, repeats, releases), `arm`
 * (hold timers that reached [GlideHoldStartMs] with the press still open), `st`
 * (glides that actually started) and `nf` (glides refused because no list had
 * focus). Two lanes per SURFACE, because the column and the rows own different
 * keys and because a second screen with a hook would otherwise blend its
 * counters into Home's (see [GlideProbe.SURFACES]).
 *
 * `st` alone could not say how one press still ended two glides (0.9.665), so
 * every way a glide ends without a release is counted too: `wd` (the lost-release
 * watchdog ended it), `fo` (focus left the list, so the glide stopped silently) and
 * `o` (a repeat that arrived with no press open, which may start nothing - see
 * [glideRepeatStartsGlide]). A release that ends a glide is the ordinary case and
 * is already `u`.
 *
 * Cumulative for the process on purpose: a paste is taken after the walk it is
 * about, and a line that only described the last gesture would be empty exactly
 * when the hook never fired.
 */
internal object GlideProbe {

    /**
     * The screens a glide hook can be installed on, in report order.
     *
     * PER SURFACE, not one shared pair of lanes. Home and the Library used to
     * share `V` and `H` (`0.9.669`'s paste still printed `home: glideHook on
     * V[ev=59 ...]`), which was correct while Home was the only surface with a
     * hook. The moment a second screen has one, the counters blend: a Home hold
     * and a Search skim both land in `V`, and a paste cannot say which screen an
     * `st=2` or a `wd=0` belongs to - exactly the kind of guess the walk
     * diagnostics exist to remove. Every hook names its surface and gets its own
     * pair of lanes, and the report prints one line per surface that has seen
     * anything at all.
     */
    private val SURFACES = arrayOf(
        "home",
        "library",
        "search",
        "detail",
        "studio",
        "decade",
        "tag",
        "actor",
        "collection",
        "settings",
        "streams"
    )

    // Not a const: the lane count is SURFACES' size, and an array's size is not a
    // compile-time constant.
    private val LANES = SURFACES.size * 2

    private fun surfaceIndex(surface: String): Int =
        SURFACES.indexOf(surface).takeIf { it >= 0 } ?: 0

    private val events = AtomicIntegerArray(LANES)
    private val owned = AtomicIntegerArray(LANES)
    private val downs = AtomicIntegerArray(LANES)
    private val repeats = AtomicIntegerArray(LANES)
    private val ups = AtomicIntegerArray(LANES)
    private val armed = AtomicIntegerArray(LANES)
    private val started = AtomicIntegerArray(LANES)
    private val noFocus = AtomicIntegerArray(LANES)
    private val watchdog = AtomicIntegerArray(LANES)
    private val focusLost = AtomicIntegerArray(LANES)
    private val orphans = AtomicIntegerArray(LANES)

    /**
     * The switch each surface's hook was last COMPOSED with - not what the prefs
     * say now. Keyed by surface, because the flip on the Settings pane can be
     * changed while another screen's hook is still composed.
     */
    private val enabledBySurface = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Whether any hook has been composed at all, so a report can stay quiet. */
    @Volatile
    var composed: Boolean = false

    private val lastBySurface = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun lane(surface: String, axis: GlideAxis): Int =
        surfaceIndex(surface) * 2 + if (axis == GlideAxis.Vertical) 0 else 1

    /** Records what one hook was composed with (see [enabledBySurface]). */
    fun noteComposed(surface: String, enabled: Boolean) {
        // Normalised, so a surface name this table does not know still files under
        // Home's lanes instead of disappearing from the report.
        enabledBySurface[SURFACES[surfaceIndex(surface)]] = enabled
        composed = true
    }

    fun sawEvent(surface: String, axis: GlideAxis) {
        events.incrementAndGet(lane(surface, axis))
    }

    fun ownedKey(surface: String, axis: GlideAxis, key: String) {
        owned.incrementAndGet(lane(surface, axis))
        lastBySurface[surface] = "${if (axis == GlideAxis.Vertical) "V" else "H"}:$key"
    }

    fun firstPress(surface: String, axis: GlideAxis) = downs.incrementAndGet(lane(surface, axis))

    fun repeatPress(surface: String, axis: GlideAxis) = repeats.incrementAndGet(lane(surface, axis))

    fun release(surface: String, axis: GlideAxis) = ups.incrementAndGet(lane(surface, axis))

    fun armed(surface: String, axis: GlideAxis) = armed.incrementAndGet(lane(surface, axis))

    fun glideStarted(surface: String, axis: GlideAxis) = started.incrementAndGet(lane(surface, axis))

    fun glideRefusedNoFocus(surface: String, axis: GlideAxis) =
        noFocus.incrementAndGet(lane(surface, axis))

    fun glideEndedByWatchdog(surface: String, axis: GlideAxis) =
        watchdog.incrementAndGet(lane(surface, axis))

    fun glideEndedFocusLeft(surface: String, axis: GlideAxis) =
        focusLost.incrementAndGet(lane(surface, axis))

    fun repeatWithNoPress(surface: String, axis: GlideAxis) =
        orphans.incrementAndGet(lane(surface, axis))

    /**
     * One `home: glideHook[<surface>] ...` line per surface that has seen a key -
     * or that is composed with the switch ON, so a hold that reached no hook at
     * all reads as `ev=0` instead of as a line that is simply missing. Null before
     * any hook has been composed.
     */
    fun lines(): List<String>? {
        if (!composed) return null
        fun laneOf(at: Int): String {
            val tag = if (at % 2 == 0) "V" else "H"
            return "$tag[ev=${events.get(at)} own=${owned.get(at)} d=${downs.get(at)} " +
                "r=${repeats.get(at)} u=${ups.get(at)} arm=${armed.get(at)} " +
                "st=${started.get(at)} wd=${watchdog.get(at)} " +
                "fo=${focusLost.get(at)} o=${orphans.get(at)} nf=${noFocus.get(at)}]"
        }

        return SURFACES.mapIndexedNotNull { index, surface ->
            val vertical = index * 2
            val on = enabledBySurface[surface] == true
            val seen = events.get(vertical) + events.get(vertical + 1) +
                owned.get(vertical) + owned.get(vertical + 1)
            // A composed hook with the switch on is reported even at ev=0: that
            // zero is the one reading the guide's version of this bug needed and
            // could not get - a screen whose switch reads on and whose glide does
            // nothing has to say whether the key arrived at all.
            if (seen == 0 && !on) {
                null
            } else {
                "home: glideHook[$surface] ${if (on) "on" else "off"} " +
                    "${laneOf(vertical)} ${laneOf(vertical + 1)} " +
                    "last=${lastBySurface[surface] ?: "-"}"
            }
        }
    }
}

/**
 * Which direction keys belong to an axis.
 *
 * UP IS DELIBERATELY NOT ONE OF THEM on the vertical axis. Up is the one key on
 * this screen that has to stay a plain step for a plain press: it is how the
 * viewer climbs the rails, and the rail drawn first also answers it with the top
 * bar. Gliding up would take the press over and stop focus from ever reaching
 * that rail. So Up keeps exactly today's behavior (a step up), and the glide
 * owns Down, Left and Right.
 */
internal fun glideAxisKeys(axis: GlideAxis): Set<Key> = when (axis) {
    GlideAxis.Horizontal -> setOf(Key.DirectionLeft, Key.DirectionRight)
    GlideAxis.Vertical -> setOf(Key.DirectionDown)
}

/**
 * The D-pad key's name, for the probe's `last=` field.
 *
 * [Key.toString] prints `Key code: 94489280512` for a key it has no name for,
 * which is what the 0.9.665 paste carried for a plain Right press - a diagnostic
 * field that costs a second to read should say the thing it saw.
 */
internal fun glideKeyName(key: Key): String = when (key) {
    Key.DirectionUp -> "Up"
    Key.DirectionDown -> "Down"
    Key.DirectionLeft -> "Left"
    Key.DirectionRight -> "Right"
    else -> key.toString().removePrefix("Key.")
}

/** Whether [key] scrolls the axis forward (Right / Down) rather than back. */
internal fun isGlideForwardKey(axis: GlideAxis, key: Key): Boolean = when (axis) {
    GlideAxis.Horizontal -> key == Key.DirectionRight
    GlideAxis.Vertical -> key == Key.DirectionDown
}

/** [glideLandingIndex] over a list's measured info, in layout coordinates. */
internal fun glideLandingIndex(info: LazyListLayoutInfo): Int? {
    val items = info.visibleItemsInfo
    if (items.isEmpty()) return null
    // An item's own `size` is its extent along the axis the list scrolls on, so
    // the arithmetic is the same for a row and for the column; only the viewport
    // has to be read on the right axis.
    val viewportSize = info.viewportSize
    val viewportEnd = if (info.orientation == Orientation.Vertical) {
        viewportSize.height
    } else {
        viewportSize.width
    }
    val visible = glideLandingIndex(
        offsets = items.map { it.offset },
        sizes = items.map { it.size },
        viewportStart = 0,
        viewportEnd = viewportEnd
    ) ?: return null
    return items[visible].index
}

/**
 * The glide hook for one scrollable list.
 *
 * Applied to a Home RAIL ROW with [GlideAxis.Horizontal], and to the rails COLUMN
 * with [GlideAxis.Vertical]. Keys arrive here before the focus system sees them (a
 * preview key event travels down from the root), so this is where a hold is taken
 * over - and the first press is deliberately NOT consumed, which is what keeps a
 * single press byte-identical.
 *
 * [onGlideActiveChange] hides the focus chrome while the glide runs (see
 * `LocalGlideActive` and KBCard). [onLanded] puts focus back on the item the list
 * came to rest on; it is the only focus move of a hold.
 *
 * A glide scrolls the list under a focus that does not move, so the focused card
 * is exactly the item a lazy list disposes first - taking the key stream with it.
 * That is what `Modifier.keepComposedWhileFocused` (on the cards and on the rows)
 * exists for.
 */
@Composable
internal fun rememberHoldToGlide(
    state: LazyListState,
    axis: GlideAxis,
    enabled: Boolean,
    /** Which screen's hook this is, for [GlideProbe]'s per-surface lanes. */
    surface: String = "home",
    onGlideActiveChange: (Boolean) -> Unit,
    onLanded: (LazyListLayoutInfo) -> Unit
): Modifier = holdToGlide(
    axis = axis,
    enabled = enabled,
    surface = surface,
    onGlideActiveChange = onGlideActiveChange,
    scrollBy = { pixels -> state.scrollBy(pixels) },
    onLand = { onLanded(state.layoutInfo) }
)

/**
 * Hold to glide on a GRID (2026-12-05, the all-screens pass).
 *
 * A poster grid is the one surface whose glide cannot land the way a list's does
 * (`glideLandingIndex` reads a single item's leading edge): its cells are laid out in rows, so the
 * landing is the FIRST cell of the top row that is fully inside the viewport, not
 * the leading edge of one item. A cell half cut by the top edge is composed and
 * visible, but landing there leaves the viewer looking at half a poster for the
 * rest of the hold's landing, which is what a fast skim of a grid notices most.
 *
 * The caller owns the index -> focus mapping ([onLandedIndex]): the Library keys
 * its requesters by dedupe key, not by index, so a surface that guessed "the item
 * at this index is focusable" would land nowhere on exactly the screens that
 * reorder and remove cells under the viewer.
 */
/**
 * Hold to glide a plain scroll container (2026-12-05, the all-screens pass).
 *
 * A Settings pane scrolls a `Column` through a [ScrollState], not a lazy list: its
 * rows are all composed, so there is no item the glide could read an index from.
 * The caller does the landing, and lands by what it knows - Settings asks the row
 * registry for the row nearest the top of the viewport (see `GlideRowRegistry`).
 *
 * Only the scroll is shared with the other overloads: the hold timing, the
 * lost-release watchdog, the frame session and the per-surface counters are the
 * same code (see [holdToGlide]), because a pane that glided differently from a
 * rail would be a second gesture for the viewer to learn.
 */
@Composable
internal fun rememberHoldToGlide(
    scrollState: ScrollState,
    axis: GlideAxis,
    enabled: Boolean,
    /** Which screen's hook this is, for [GlideProbe]'s per-surface lanes. */
    surface: String = "home",
    onGlideActiveChange: (Boolean) -> Unit,
    onLanded: () -> Unit
): Modifier = holdToGlide(
    axis = axis,
    enabled = enabled,
    surface = surface,
    onGlideActiveChange = onGlideActiveChange,
    scrollBy = { pixels -> scrollState.scrollBy(pixels) },
    onLand = onLanded
)

@Composable
internal fun rememberHoldToGlide(
    gridState: LazyGridState,
    axis: GlideAxis,
    enabled: Boolean,
    /** Which screen's hook this is, for [GlideProbe]'s per-surface lanes. */
    surface: String = "home",
    onGlideActiveChange: (Boolean) -> Unit,
    onLandedIndex: (Int) -> Unit
): Modifier = holdToGlide(
    axis = axis,
    enabled = enabled,
    surface = surface,
    onGlideActiveChange = onGlideActiveChange,
    scrollBy = { pixels -> gridState.scrollBy(pixels) },
    onLand = {
        val info = gridState.layoutInfo
        // The first cell whose top edge is at or below the viewport's top: the
        // start of the top row that is not clipped.
        val first = info.visibleItemsInfo.firstOrNull { cell -> cell.offset.y >= 0 }
            ?: info.visibleItemsInfo.firstOrNull()
        if (first != null) onLandedIndex(first.index)
    }
)

@Composable
private fun holdToGlide(
    axis: GlideAxis,
    enabled: Boolean,
    surface: String,
    onGlideActiveChange: (Boolean) -> Unit,
    scrollBy: suspend (Float) -> Unit,
    onLand: () -> Unit
): Modifier {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val keys = remember(axis) { glideAxisKeys(axis) }

    // What the report reads (see [GlideProbe]): the switch THIS composition
    // gave the hook, which is the one thing the prefs line cannot tell it - and
    // the surface it belongs to, so one screen's lanes are not read as another's.
    GlideProbe.noteComposed(surface, enabled)

    // The keycode of the press this hook is timing, or 0 when none is open. The
    // sentinel matters for the same reason KBCard documents: a KeyUp that arrives
    // without its own KeyDown must not be read as a hold that began at the epoch.
    var pressCode by remember { mutableLongStateOf(0L) }
    var gliding by remember { mutableStateOf(false) }
    var sawRepeat by remember { mutableStateOf(false) }
    var lastEventNs by remember { mutableLongStateOf(0L) }
    // The remote's own repeat cadence, as the last two repeats of a press showed
    // it. Sticky across presses on purpose: a cadence belongs to the remote, and
    // the glued-together glide's watchdog has to know it before the first repeat
    // of the next hold can teach it again (see [glideLostReleaseWindowMs]).
    var lastRepeatNs by remember { mutableLongStateOf(0L) }
    var repeatGapMs by remember { mutableLongStateOf(0L) }
    var armJob by remember { mutableStateOf<Job?>(null) }
    var glideJob by remember { mutableStateOf<Job?>(null) }
    // Whether focus is anywhere inside this list. A glide must never run on a list
    // the viewer has left: a card that consumes the press itself (a head card's
    // Left, which summons the top bar) takes the focus out of the row on the SAME
    // press that armed this hook, and the release then arrives somewhere else.
    var listHasFocus by remember { mutableStateOf(false) }

    fun stopGlide(land: Boolean) {
        armJob?.cancel()
        armJob = null
        glideJob?.cancel()
        glideJob = null
        pressCode = 0L
        sawRepeat = false
        if (gliding) {
            gliding = false
            onGlideActiveChange(false)
            // A landing is only ours to make while the focus is still in here.
            if (land && listHasFocus) onLand()
        }
    }

    fun startGlide(forward: Boolean) {
        armJob?.cancel()
        armJob = null
        if (gliding) return
        if (!listHasFocus) {
            // The one refusal that looks exactly like "no hold" in the paste:
            // the timing was right and the key was ours, but the list the key
            // arrived on did not hold the focus, so the glide would have scrolled
            // a list the viewer is not on.
            GlideProbe.glideRefusedNoFocus(surface, axis)
            return
        }
        gliding = true
        sawRepeat = false
        GlideProbe.glideStarted(surface, axis)
        // A hold moves no focus, so [TrackFocusSteps] sees nothing for the whole
        // scroll: the glide's own frames are what keeps the app's bulk work
        // standing aside while it runs (2026-12-06).
        walkQuiet.noteMotion()
        onGlideActiveChange(true)
        glideJob = scope.launch {
            var last = withFrameNanos { it }
            val started = last
            val sign = if (forward) 1f else -1f
            // Whether the stop that ends this loop should also land the focus.
            var landAfterLoop = false
            while (isActive) {
                val now = withFrameNanos { it }
                // Every frame of the hold refreshes the quiet window, so a long
                // glide is one continuous stand-aside rather than a series of
                // 400ms ones (see [walkQuiet]).
                walkQuiet.noteMotion()
                val dt = (now - last) / 1_000_000_000f
                last = now
                val heldMs = (now - started) / 1_000_000L
                // scrollBy suspends, so the loop is paced by the frame it is
                // measuring instead of running back to back.
                scrollBy(sign * glideDpForFrame(axis, heldMs, dt) * density)
                // Focus left the list: whatever took it owns the press now, so
                // this stops silently rather than pulling focus back.
                if (!listHasFocus) {
                    GlideProbe.glideEndedFocusLeft(surface, axis)
                    break
                }
                if (heldMs >= GlideMaxMs) {
                    landAfterLoop = true
                    break
                }
                if (
                    sawRepeat &&
                    (now - lastEventNs) / 1_000_000L >=
                    glideLostReleaseWindowMs(repeatGapMs)
                ) {
                    GlideProbe.glideEndedByWatchdog(surface, axis)
                    landAfterLoop = true
                    break
                }
            }
            // Cancelled by a release: stopGlide already landed. Ran out on its
            // own (max duration, or a release we never saw): land here.
            if (isActive) {
                glideJob = null
                gliding = false
                onGlideActiveChange(false)
                if (landAfterLoop && listHasFocus) onLand()
            }
        }
    }

    return Modifier
        .onFocusChanged { listHasFocus = it.hasFocus }
        .onPreviewKeyEvent { event ->
        // A4: a modal poster menu is up - background presses must not arm or
        // land a glide behind its scrim. Cancel one already running.
        if (PosterMenuModal.isOpen) {
            stopGlide(land = false)
            return@onPreviewKeyEvent false
        }
        // Off is exactly today's hold: the key reaches the focus system and the
        // walk bounces card to card, as it always did.
        GlideProbe.sawEvent(surface, axis)
        if (!enabled || event.key !in keys) {
            false
        } else {
            GlideProbe.ownedKey(surface, axis, glideKeyName(event.key))
            val nowNs = System.nanoTime()
            when (event.type) {
                KeyEventType.KeyDown -> {
                    val repeat = event.nativeKeyEvent.repeatCount > 0
                    // A repeat that arrives after the KeyUp ends nothing but owns
                    // nothing too: it is the remote's tail, and starting a glide
                    // for it would scroll after the viewer let go (see
                    // [glideRepeatStartsGlide]). Swallowed, not passed on, so it
                    // cannot step the focus either.
                    if (repeat && !glideRepeatStartsGlide(pressCode != 0L)) {
                        GlideProbe.repeatWithNoPress(surface, axis)
                        return@onPreviewKeyEvent true
                    }
                    // Measured only between two repeats of this press: the gap
                    // from the first press to the first repeat is the platform's
                    // initial delay, which is longer than and not the cadence.
                    if (repeat && lastRepeatNs > 0L) {
                        val gapMs = (nowNs - lastRepeatNs) / 1_000_000L
                        if (gapMs > 0L) repeatGapMs = gapMs
                    }
                    lastRepeatNs = if (repeat) nowNs else 0L
                    lastEventNs = nowNs
                    val code = event.nativeKeyEvent.keyCode.toLong()
                    if (gliding) {
                        // Held: the glide owns the key, so focus never moves.
                        sawRepeat = sawRepeat || event.nativeKeyEvent.repeatCount > 0
                        true
                    } else if (event.nativeKeyEvent.repeatCount > 0) {
                        // A repeat with no glide yet means the press is already
                        // past the hold threshold (the platform just beat the
                        // wall clock to it).
                        GlideProbe.repeatPress(surface, axis)
                        sawRepeat = true
                        pressCode = code
                        startGlide(isGlideForwardKey(axis, event.key))
                        true
                    } else {
                        GlideProbe.firstPress(surface, axis)
                        pressCode = code
                        sawRepeat = false
                        val forward = isGlideForwardKey(axis, event.key)
                        armJob?.cancel()
                        armJob = scope.launch {
                            delay(GlideHoldStartMs)
                            if (pressCode == code) {
                                GlideProbe.armed(surface, axis)
                                startGlide(forward)
                            }
                        }
                        // The FIRST press is never consumed: the focus system
                        // moves exactly one item, which is today's behavior.
                        false
                    }
                }

                KeyEventType.KeyUp -> {
                    GlideProbe.release(surface, axis)
                    val wasGliding = gliding
                    lastRepeatNs = 0L
                    stopGlide(land = true)
                    // A release that ended a hold is swallowed whole: the press it
                    // belongs to was already spent on the glide, not on a step.
                    wasGliding
                }

                else -> false
            }
        }
    }
}
