package com.kennyb1201.kbstream.ui.components

/**
 * One measured top-bar item's horizontal bounds, in the pill's inner row
 * coordinates (px). Used by the sliding indicator layer.
 */
internal data class TopBarIndicatorBounds(
    val left: Float,
    val width: Float
)

/**
 * The indicator's target bounds: the focused item's, or HOME before the first
 * focus report arrives (so the first frame seeds under HOME, not at x=0).
 */
internal fun topBarIndicatorTarget(
    focusedKey: String?,
    itemBounds: Map<String, TopBarIndicatorBounds>
): TopBarIndicatorBounds? = itemBounds[focusedKey ?: TopBarDestination.HOME.name]

/**
 * True when the indicator must jump to its target instead of sliding: on the
 * first measured frame (seed under HOME with no slide-in from x=0), and under
 * reduced motion (hard cut).
 */
internal fun topBarIndicatorShouldSnap(seeded: Boolean, motionMs: Int): Boolean =
    !seeded || motionMs == 0
