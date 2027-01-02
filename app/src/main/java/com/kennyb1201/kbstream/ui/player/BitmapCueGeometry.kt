package com.kennyb1201.kbstream.ui.player

/**
 * What the bitmap subtitle path has to remember between two cue groups so a
 * MID-CUE size change can rescale the line already on screen: that a bitmap
 * frame is the thing on screen at all.
 *
 * It used to retain the authored bitmap height and the frame height, because
 * the scale was computed from them. It does not any more (spec 2026-11-30, F1):
 * [SubtitleOverlayStyle.bitmapScaleForSize] reads the size setting, the density
 * and the subtitle surface's height, and none of those come from the cue group.
 * Holding a height here would only be a second copy of a number the painter
 * already owns - and the one that made a rendition switch resize subtitles.
 *
 * What the handler still needs is the answer to "is this a bitmap frame right
 * now": `refreshStyle` runs with no cue group in hand, so it cannot look for
 * `Cue.bitmap`, and a text line must never inherit the picture's geometry.
 *
 * Pure (no Android types) so the state is JVM-testable.
 */
internal class BitmapCueGeometry {

    /** True while a bitmap group is what the handler last drew (see [clear]). */
    var shown: Boolean = false
        private set

    /** A bitmap group is being drawn: from here until [clear], a size change rescales it. */
    fun markBitmapShown() {
        shown = true
    }

    /**
     * Drops the state - the bitmap frame it belonged to is gone (a text group
     * arrived, the track changed, the player was rebuilt), so a later text line
     * must not be rescaled.
     */
    fun clear() {
        shown = false
    }

    /**
     * The scale for the bitmap on screen at [sizeIndex], or 1.0 when nothing
     * bitmap has been drawn. [viewHeightPx] is the subtitle surface's height,
     * the painter's parent - the space the cue's own fraction is drawn in.
     */
    fun scaleFor(
        sizeIndex: Int,
        scaledDensity: Float,
        viewHeightPx: Int,
        sizeIsDefault: Boolean = false
    ): Float {
        if (!shown) return 1f
        return SubtitleOverlayStyle.bitmapScaleForStyle(
            sizeIndex = sizeIndex,
            viewHeightPx = viewHeightPx,
            scaledDensity = scaledDensity,
            sizeIsDefault = sizeIsDefault
        )
    }
}
