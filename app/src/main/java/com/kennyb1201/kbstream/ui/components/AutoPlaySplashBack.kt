package com.kennyb1201.kbstream.ui.components

/**
 * Whether Back belongs to the pre-playback "Finding sources" splash right now.
 *
 * The splash is not a destination: it is painted by MainActivity's `renderScreen`
 * whenever a hand-off is in flight, over whatever screen is showing. So a Back
 * press used to reach the screen UNDERNEATH it - on Detail, the drill-down
 * handler, which navigated away without touching the pending autoplay. The
 * splash stayed up over Home, the resolve kept running, and the viewer saw
 * nothing change: the field report was "hitting back on the load splash screen
 * loading a show or movie u have to hit back twice to exit it".
 *
 * [pending] is the `pendingAutoPlay` arm: the resolve this window started (the
 * detail page's Play press, an autoplay next episode). While it is painted, Back
 * cancels it and drops the splash, and the screen underneath is where the viewer
 * already was. Nothing navigates - the resolve is what they are cancelling.
 *
 * [detailAutoPlay] is the OTHER arm: a Continue Watching / Up Next Detail deep
 * link, which exists only to hand the player its art. It is derived from the
 * current screen, not from activity state, so popping Detail already clears it:
 * the press falls through to Detail's own handler and ONE press exits both the
 * splash and the screen (field-verified, spec 2026-12-01, V3). A handler here
 * would clear an already-null `pendingAutoPlay`, swallow the press, and strand
 * the viewer on a splash that never drops - so this predicate is false for it.
 *
 * With both false there is no splash at all, and Back belongs to the screen.
 *
 * Pure, and here rather than in MainActivity, because the two-false and
 * detail-arm cases are exactly the ones a device cannot cheaply re-check.
 */
internal fun splashBackConsumes(pending: Boolean, detailAutoPlay: Boolean): Boolean =
    // The `when` in renderScreen paints detailAutoPlay FIRST, so when both are
    // set the deep-link cover is what is on screen - and that arm keeps its
    // existing one-press fall-through.
    pending && !detailAutoPlay
