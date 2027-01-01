package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import com.kennyb1201.kbstream.data.reporting.RailLandingTrace
import kotlin.math.abs

/**
 * How far a rail's ROW has to scroll to land a card on the row's leading edge,
 * in pixels - zero while the card is already there.
 *
 * The focused card stays on the row's LEFTMOST tile while the walk moves: each
 * press lands the card that receives focus on the row's start inset, so the
 * highlight does not move on screen and the row slides under it, one card per
 * press, with everything after the focused card - the whole rest of the row -
 * still in view ahead (2026-12-06, the field report "focus should stay on the
 * leftmost tile while scrolling, somehow it's on the rightmost tile").
 *
 * What it replaces, in this order: the 2026-12-05 tap pass answered only "would
 * this card leave the viewport", so a press that landed mid-row moved nothing
 * and the row stayed where it was; the 2026-12-06 lookahead kept one more card
 * of the row past the focused one, which fixed "i dont like the last card on
 * screen being the focused one" but landed the highlight NEXT TO the trailing
 * edge - one card in from the right, while the cards the viewer had already
 * walked past stayed on screen to its left. Pinning the leading edge answers
 * both at once: the focused card is the first one in view, and every card after
 * it is the lookahead. Nothing in a rail is ever to the left of the highlight,
 * which is what makes a row read the same way on every screen and every height
 * of card.
 *
 * The cost is that a press always moves the row - by exactly one card (plus the
 * row's gap, which the offset already carries), so a walk is uniform motion
 * rather than a highlight hopping over a still row. A card that is further
 * away than one press (a remembered focus restored several cards along, a fresh
 * page of cards) is caught up in a single ask rather than stepped there. The
 * row's END is the one landing the pin cannot reach: there is nothing to the
 * right of the last card, the list clamps the ask at its own end, and that card
 * rests where the row ends. That is where the row ends anyway, so the pin costs
 * the last card only the place it could never have had.
 *
 * The inset is the row's own `contentPadding` at each end. That is not a
 * coincidence: a rail's start padding is the room its first card at rest already
 * uses for its glow, and its end padding is the same number - so a card landed
 * on either edge sits exactly where the row's own content sits, and the row's
 * resting position is already "landed" (no nudge when focus arrives, and none
 * when the first card is focused). A margin larger than the row's end padding
 * (the glow-plus-growth the sports hub can afford, because its list has no end
 * padding to spend) is instead a landing the last card can never reach - which
 * is the row's end and not a second rule.
 *
 * [deadzonePx] is the sports hub's lesson: a card a dp or two off the inset must
 * not ask for a scroll, or a remeasure that moves it by a fraction makes the row
 * re-request on every pass - the oscillation that reads as a bounce under a
 * stationary focus. Only shortfall past the deadzone is paid.
 *
 * A card wider than the room the insets leave has no landing that keeps both
 * edges, and the LEADING edge is the one that wins: the title, the ring and the
 * card's own leading edge are what the viewer reads first. That is the same
 * arithmetic as every other card, which is why it is not a branch.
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
    // A card that has not measured yet (or a row that has not) has no landing:
    // asking now would scroll by whatever the zeros happened to work out to.
    if (containerSizePx <= 0f || sizePx <= 0f) return 0f
    // A margin can never eat the viewport: a card wider than the room two
    // margins leave still has to land somewhere the viewer can see.
    val inset = insetPx.coerceIn(0f, containerSizePx / 3f)
    val distance = offsetPx - inset
    return if (abs(distance) <= deadzonePx) 0f else distance
}

/**
 * A horizontal rail's row landing, built from the room its `contentPadding`
 * leaves at each end ([insetPx]).
 *
 * The behaviour is [railCardLandingDistance]'s; this is the BringIntoViewSpec
 * shape a screen installs around its `LazyRow`. It exists so the actor page's
 * filmography and the title page's episode rail answer a press the way Home's
 * rails do, rather than each carrying a copy of the arithmetic. Home spends the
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
/** Batch 5: bring-into-view motion for a composed rail target. */
internal const val RAIL_CARD_LANDING_MOTION_MS = 140

/**
 * Batch 5: land a rail target. A target that is already composed (visible in
 * the row's layout info) is tweened over 140 ms; one off-screen snaps so the
 * framework's spring only runs when the ROW changes, not on every D-pad repeat.
 */
internal suspend fun LazyListState.landComposedRailTarget(
    targetIndex: Int,
    landingDeltaPx: Float
) {
    val composed = layoutInfo.visibleItemsInfo.any { it.index == targetIndex }
    val startedNs = System.nanoTime()
    if (composed) {
        animateScrollBy(
            value = landingDeltaPx,
            animationSpec = tween(
                durationMillis = RAIL_CARD_LANDING_MOTION_MS,
                easing = FastOutSlowInEasing
            )
        )
    } else {
        scrollToItem(targetIndex)
    }
    RailLandingTrace.note(
        snap = !composed,
        durationMs = (System.nanoTime() - startedNs) / 1_000_000L
    )
}

internal class RailCardLandingSpec(private val insetPx: Float) : BringIntoViewSpec {

    // Batch 5: a composed rail change tweens over 140 ms instead of the
    // framework's long spring; the vertical row spec stays on spring so only
    // an actual row change uses it.
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        tween(durationMillis = RAIL_CARD_LANDING_MOTION_MS, easing = FastOutSlowInEasing)

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float
    ): Float = railCardLandingDistance(
        offsetPx = offset,
        sizePx = abs(size),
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
    state: LazyListState = rememberRailRowListState(),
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
            modifier = modifier.focusGroup(),
            horizontalArrangement = horizontalArrangement,
            content = content
        )
    }
}
