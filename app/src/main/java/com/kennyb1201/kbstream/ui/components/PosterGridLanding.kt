package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import kotlin.math.abs

/**
 * The landing arithmetic for a vertical poster grid whose tile is a focusable
 * poster plus a caption block drawn BELOW it.
 *
 * The focused node Compose reports is the poster card, so the rect the default
 * bring-into-view sees ends at the poster. On a D-pad walk down to row 2+ the
 * framework scrolls the poster flush against the grid's bottom clip and the
 * title / year · rating (and any reason line) under it are sheared off. This
 * spec treats the drawn tile as the poster's layout rect expanded by its focus
 * growth, its glow AND [trailingExtraPx] - the measured height of the caption
 * block below it.
 *
 * When the whole tile fits the viewport it is landed with the margin when both
 * margins fit, and otherwise fully inside the viewport (the trailing caption
 * edge wins over the leading margin, never over the viewport itself). When the
 * tile is taller than the viewport the trailing edge is still kept visible, so
 * the title and meta line stay readable even if the poster top can no longer
 * fit - the failure the field report is about.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class PosterGridLandingSpec(
    private val insetPx: Float,
    private val glowPx: Float = 0f,
    private val focusedScale: Float = 1f,
    private val trailingExtraPx: Float = 0f
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float
    ): Float = posterTileLandingDistance(
        offsetPx = offset,
        sizePx = size,
        containerSizePx = containerSize,
        insetPx = insetPx,
        glowPx = glowPx,
        focusedScale = focusedScale,
        trailingExtraPx = trailingExtraPx
    )
}

internal fun posterTileLandingDistance(
    offsetPx: Float,
    sizePx: Float,
    containerSizePx: Float,
    insetPx: Float,
    glowPx: Float = 0f,
    focusedScale: Float = 1f,
    trailingExtraPx: Float = 0f,
    deadzonePx: Float = insetPx / 4f
): Float {
    if (containerSizePx <= 0f || sizePx <= 0f) return 0f
    val extent = abs(sizePx)
    val margin = insetPx.coerceIn(0f, containerSizePx / 3f)
    val overhang = glowPx.coerceAtLeast(0f) + (focusedScale - 1f) * extent / 2f
    val top = offsetPx - overhang
    val bottom = offsetPx + extent + overhang + trailingExtraPx.coerceAtLeast(0f)
    val height = bottom - top
    // A tile taller than the viewport cannot show every edge. The captions are
    // the part the viewer cannot reconstruct from the poster, so the trailing
    // edge is the one kept inside the clip.
    if (height > containerSizePx) return bottom - containerSizePx
    val preferred = when {
        bottom > containerSizePx - margin -> bottom - (containerSizePx - margin)
        top < margin -> top - margin
        else -> 0f
    }
    val deadzone = deadzonePx.coerceAtLeast(0f)
    val desired = if (
        abs(preferred) <= deadzone && top >= 0f && bottom <= containerSizePx
    ) {
        0f
    } else {
        preferred
    }
    // Keep the whole drawn tile inside the viewport: a full tile fits, so an
    // interval of scroll distances does not clip either edge. The margins are
    // a preference inside that interval, never a reason to cut an edge off.
    return desired.coerceIn(bottom - containerSizePx, top)
}
