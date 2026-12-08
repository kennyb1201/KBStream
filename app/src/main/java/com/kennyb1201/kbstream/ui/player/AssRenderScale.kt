package com.kennyb1201.kbstream.ui.player

/**
 * How much of the video's resolution an ASS frame is rendered at (spec
 * 2026-12-08, F6).
 *
 * libass lays text out against a pixel rectangle, so the overlay was rendered at
 * the video's own size up to 1080p: correct on a 4K panel fed a 2160p stream
 * (the overlay is composited over the picture, and half-resolution subtitle
 * edges are visible), but the same full-size buffer on a 1.7 GB Fire Stick whose
 * box has to rasterise every glyph at that size - the tier where a heavy styled
 * script already costs frames.
 *
 * A weak box therefore renders at 720p and lets the overlay scale up: subtitle
 * edges soften slightly on a 1080p panel, and the frame budget stops being the
 * thing that decides whether the picture is smooth. The tier comes from the
 * platform (`ActivityManager.isLowRamDevice`), not from a setting - the spec
 * makes the default correct per device and adds no row.
 */
internal object AssRenderScale {

    /** The cap for a low-RAM device: an HD script at 720p, scaled by the view. */
    val WEAK_TIER = 1280 to 720

    /** The cap for every other device: unchanged from before this rule. */
    val FULL_TIER = 1920 to 1080

    /** The render cap for a device, in pixels (width to height). */
    fun capFor(lowRamDevice: Boolean): Pair<Int, Int> =
        if (lowRamDevice) WEAK_TIER else FULL_TIER
}
