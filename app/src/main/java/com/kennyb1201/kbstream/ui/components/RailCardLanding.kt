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
 * How far a rail's ROW has to scroll to keep the focused card on screen, in
 * pixels - zero while the card is already there.
 *
 * This is the step half of a row's movement (2026-12-05, the tap pass). A
 * single D-pad press moves the highlight one card; it does not ask for the row
 * to move, and the row only has to follow when the card it landed on would
 * leave the viewport. That is how the app's rails already land - the KB folder
 * rail's `CollectionBringIntoViewSpec`, the sports hub's
 * `SportsCardBringIntoViewSpec` and the default Compose spec all answer zero
 * while the focused tile is clear of both edges - and it is what makes a tap
 * feel like a tap: the scale and the ring settle on a card that stays put.
 *
 * The alternative this replaces pinned the focused card's leading edge to the
 * row's start padding, or pulled it to a fixed line a third of the way in, so
 * EVERY press scrolled the row - and arriving in a row from above jumped it
 * sideways to the card that received focus. Both are motion the press did not
 * ask for, and the holds that used to share that cost no longer step focus at
 * all (`rememberHoldToGlide` scrolls under a stationary highlight), which left
 * a tap as the one gesture that slid a row it did not have to.
 *
 * The inset is the row's own `contentPadding` at each end. That is not a
 * coincidence: a rail's start padding is the room its first card at rest already
 * uses for its glow, and its end padding is the same number - so a card landed
 * on either edge sits exactly where the row's own content sits, and the row's
 * resting position is already "landed" (no nudge when focus arrives). It also
 * makes every landing REACHABLE: a trailing margin larger than the row's end
 * padding (the glow-plus-growth the sports hub can afford, because its list has
 * no end padding to spend) is a request the last card can never satisfy, and an
 * unsatisfiable request is re-asked on every pass.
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
 * The sign is the spec's own: a positive distance scrolls the content toward
 * its start (the card moves left), and zero means the request is satisfied and
 * the animation stops.
 */
internal fun railCardLandingDistance(
    offsetPx: Float,
    sizePx: Float,
    containerSizePx: Float,
    insetPx: Float,
    deadzonePx: Float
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
    return when {
        // Off the leading edge (or clipped by it): scroll back to the inset.
        leading < inset - deadzonePx -> leading - inset
        // Off the trailing edge: scroll forward until the card clears the inset.
        trailing > containerSizePx - inset + deadzonePx ->
            trailing - (containerSizePx - inset)
        // On screen with its ring and glow: the press moves the highlight only.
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
        deadzonePx = insetPx / 4f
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
