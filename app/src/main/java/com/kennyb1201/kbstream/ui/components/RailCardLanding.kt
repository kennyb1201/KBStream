package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlin.math.abs

/**
 * How far a rail's ROW has to scroll to keep the focused card comfortably on
 * screen, in pixels - zero while the card is already there with room ahead of
 * it.
 *
 * This is the step half of a row's movement. A single D-pad press moves the
 * highlight one card; while that card is clear of both edges it does not ask
 * for the row to move (2026-12-05, the tap pass), which is what makes a tap
 * feel like a tap: the scale and the ring settle on a card that stays put.
 *
 * A press may NOT leave the highlight as the last card in view (2026-12-06, the
 * field report "i dont like the last card on screen being the focused one").
 * Landing a card flush against the trailing inset - which is what "scroll only
 * when it would leave the viewport" did - hides every card after it, so the
 * viewer walks a row one card at a time with nothing to read ahead, and from
 * that card on every press slides the row. So the trailing rule is charged for
 * [leadPx] as well: the card keeps that much of the row to its right, one more
 * card's worth by the callers' choice ([RailCardLandingSpec] passes the card's
 * own size). Short walks inside a row still move only the highlight; once the
 * walk reaches the last full card the row follows, a card per press, which is
 * the steady state the older pinned landing had without its every-press motion.
 *
 * The row's end is the one landing the lead cannot satisfy: the last card has
 * nothing after it, so the ask is clamped there and the card rests flush on the
 * row's own end padding. That is where the row ends anyway - the list clamps the
 * distance rather than over-scrolling - so what the lead costs at the end of a
 * rail is only the lookahead the last card never had.
 *
 * The alternative the tap pass replaced pinned the focused card's leading edge
 * to the row's start padding, or pulled it to a fixed line a third of the way
 * in, so EVERY press scrolled the row - and arriving in a row from above jumped
 * it sideways to the card that received focus. Both are motion the press did not
 * ask for, and the holds that used to share that cost no longer step focus at
 * all (`rememberHoldToGlide` scrolls under a stationary highlight), which left
 * a tap as the one gesture that slid a row it did not have to.
 *
 * The inset is the row's own `contentPadding` at each end. That is not a
 * coincidence: a rail's start padding is the room its first card at rest already
 * uses for its glow, and its end padding is the same number - so a card landed
 * on either edge sits exactly where the row's own content sits, and the row's
 * resting position is already "landed" (no nudge when focus arrives). A margin
 * larger than the row's end padding (the glow-plus-growth the sports hub can
 * afford, because its list has no end padding to spend) is instead a landing the
 * last card can never reach - which is the row's end and not a second rule.
 *
 * [deadzonePx] is the sports hub's other lesson: a card a dp or two inside an
 * edge must not ask for a scroll, or a remeasure that moves it by a fraction
 * makes the row re-request on every pass. Only shortfall past the deadzone is
 * paid.
 *
 * A card wider than the room the insets leave has no landing that keeps both
 * edges, so the LEADING edge wins from either direction: the title, the ring
 * and the card's own leading edge are what the viewer reads first.
 *
 * [leadPx] is the room kept past the card's trailing edge - one more card's
 * worth where a rail wants a lookahead, zero where it does not. It is clamped
 * to what one card can actually have: a lead can never push the focused card's
 * own leading edge past the start inset, and it can never be negative.
 *
 * The sign is the spec's own: a positive distance scrolls the content toward
 * its start (the card moves left), and zero means the request is satisfied and
 * the animation stops.
 */
internal fun railCardLandingDistance(
    offsetPx: Float,
    sizePx: Float,
    containerSizePx: Float,
    insetPx: Float,
    deadzonePx: Float,
    leadPx: Float = 0f
): Float {
    if (containerSizePx <= 0f || sizePx <= 0f) return 0f
    val size = abs(sizePx)
    // A margin can never eat the viewport: a card larger than the room two
    // margins leave still has to land somewhere the viewer can see.
    val inset = insetPx.coerceIn(0f, containerSizePx / 3f)
    val leading = offsetPx
    val trailing = offsetPx + size

    // Too wide for both margins: the leading edge is the landing, whichever
    // direction the card arrived from.
    if (size + 2f * inset > containerSizePx) {
        val distance = leading - inset
        return if (abs(distance) <= deadzonePx) 0f else distance
    }
    // The lead is bounded by the room a single card can be given: it may not
    // pull the focused card's own leading edge past the start inset (or the
    // landing would be a scroll the card could never sit at).
    val lead = leadPx.coerceIn(0f, (containerSizePx - 2f * inset - size).coerceAtLeast(0f))
    val trailingLanding = containerSizePx - inset - lead
    return when {
        // Off the leading edge (or clipped by it): scroll back to the inset.
        leading < inset - deadzonePx -> leading - inset
        // Too close to the trailing edge for the lookahead: scroll forward
        // until the card has its lead back (and, with lead = 0, until it clears
        // the inset).
        trailing > trailingLanding + deadzonePx -> trailing - trailingLanding
        // On screen with a card ahead and its ring and glow: the press moves
        // the highlight only.
        else -> 0f
    }
}

/**
 * A horizontal rail's row landing, built from the room its `contentPadding`
 * leaves at each end ([insetPx]).
 *
 * The behaviour is [railCardLandingDistance]'s; this is the BringIntoViewSpec
 * shape a screen installs around its `LazyRow`. It exists so the actor page's
 * filmography and the title page's episode rail answer a press the way Home's
 * rails do, rather than each carrying a copy of the arithmetic (the other two
 * were still pivoting a card to 30% of the row on every press). Home spends the
 * arithmetic directly - its spec is built inline beside the comment that
 * explains the inset it uses - so this is the one place the rule itself lives.
 *
 * The lookahead is the card's own size, so a rail of wide cards keeps a wide
 * card visible and a rail of posters keeps a poster: the shape the focused card
 * already states is the shape the row should show next to it (2026-12-06).
 *
 * The deadzone is a quarter of the inset, the same fraction the sports hub and
 * Home's rail use: large enough that a card remeasuring by a fraction of a dp
 * cannot cross it, small enough that only a sliver of the focus glow can ever
 * be left under the clip.
 *
 * Whether a rail belongs on this spec at all is decided by its cards' focus
 * treatment, not by the screen: rails whose landing already accounts for the
 * drawn cue (the sports hub's rows, the Library rail column, the KB folder rail)
 * keep their own spec and are not double-wrapped.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class RailCardLandingSpec(private val insetPx: Float) : BringIntoViewSpec {

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float
    ): Float = railCardLandingDistance(
        offsetPx = offset,
        sizePx = size,
        containerSizePx = containerSize,
        insetPx = insetPx,
        deadzonePx = insetPx / 4f,
        // One card of lookahead: the focused card is never the last one in
        // view (see [railCardLandingDistance]).
        leadPx = abs(size)
    )
}

/**
 * A rail's [LazyRow], with the app's landing installed around it.
 *
 * A rail with no landing of its own is this row, so the glow room a focused card
 * needs at the row's clip is not a per-screen decision: a rail left as a bare
 * `LazyRow` falls back to the framework's minimal reveal, which lands the
 * focused card FLUSH against the row's edge and shears its 2dp ring and its 12dp
 * glow flat there. The ends of the row were never the problem - `contentPadding`
 * leaves the first and last card their room - so the defect only showed on a
 * card the D-pad walked onto mid-row, which is every card a viewer actually
 * uses.
 *
 * The inset is read from [contentPadding]'s leading edge rather than passed a
 * second time. It has to be that number: the landing asks a card to rest exactly
 * where the row's own content already rests, so a second copy of it could drift
 * from the padding and re-nudge the row on every pass. Rails are symmetric
 * horizontally (start == end), which is what makes one inset answer for both
 * ends; a row with asymmetric padding would need its trailing edge answered too
 * (see the deadzone note in [railCardLandingDistance]).
 *
 * The signature carries the parameters rails actually use - a state, padding,
 * modifier and horizontal arrangement - so a rail keeps reading like a
 * `LazyRow` at its call site. A rail that needs something else should use
 * `LazyRow` and supply [RailCardLandingSpec] itself, the way Home's rail
 * column does.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RailRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyListScope.() -> Unit
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    // The row's own room at each end, so the landing and the content sit on the
    // same number by construction.
    val inset = contentPadding.calculateLeftPadding(layoutDirection)
    val spec = remember(density, inset) {
        RailCardLandingSpec(insetPx = with(density) { inset.toPx() })
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        LazyRow(
            state = state,
            contentPadding = contentPadding,
            modifier = modifier,
            horizontalArrangement = horizontalArrangement,
            content = content
        )
    }
}
