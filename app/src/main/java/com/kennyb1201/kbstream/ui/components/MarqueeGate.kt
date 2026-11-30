package com.kennyb1201.kbstream.ui.components

/**
 * Whether a focus marquee may run (spec 2026-11-30).
 *
 * `basicMarquee` advances the text a fixed distance per frame, so its smoothness
 * IS the frame rate: at 16ms a title moves ~0.4dp per frame and reads as a
 * scroll, while the 133ms frames of a Home first paint make it jump ~3.2dp at a
 * time and read as a stutter. The fix is therefore not in the animation but in
 * WHEN it runs: a surface that is still loading tells the marquee it is
 * unsettled, and the line keeps the plain ellipsis - the same cut reduced motion
 * takes - until the load is done.
 *
 * Pure and separate from the modifier so the decision is executable in a test:
 * Compose animations are awkward to assert on, the gate is not.
 *
 * The three conditions are independent and all required:
 *  - [focused]: a marquee is how the viewer reads a truncated title, and only
 *    the focused tile is the one they are asking about;
 *  - [reducedMotion]: unchanged from before the gate - no motion at all;
 *  - [settled]: the surface is not still painting/decoding.
 */
internal fun marqueeApplies(
    focused: Boolean,
    reducedMotion: Boolean,
    settled: Boolean
): Boolean = focused && !reducedMotion && settled
