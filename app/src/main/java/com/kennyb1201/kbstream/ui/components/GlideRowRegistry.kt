package com.kennyb1201.kbstream.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester

/**
 * The rows a VERTICAL glide can land on, for a pane whose rows it cannot name
 * (2026-12-05, the all-screens pass).
 *
 * Every other screen glides a rail and lands by the key its cards registered
 * under: the rail knows its items and their order, so the item the list stopped
 * on is one lookup. Settings cannot say that. A pane is a `Column` of rows built
 * by a dozen different helpers - `ToggleRow`, `NavigationRow`, `SliderRow`, a
 * pill, an ad-hoc `KBCard` - with conditional rows appearing and disappearing as
 * the pane recomposes, so there is no index that means "the third row" in the
 * same way a rail's item index means "the third card".
 *
 * So the rows publish THEMSELVES. Each `KBCard` composed with this registry in the
 * CompositionLocal files its own node and its top edge whenever layout changes
 * (which, for a scrolling pane, is every frame of the glide), and the landing picks
 * the row nearest the top of the viewport - the row the viewer's eyes are on when
 * the hold ends. It works for the panes that scroll a `Column` (every child stays
 * composed, so every top is known) and for the ones that are themselves lazy (the
 * composed rows are the ones near the viewport, which is exactly the set a landing
 * can reach).
 *
 * Positions are WINDOW pixels, because the pane and the rows are measured against
 * different parents and a window is the one frame they share.
 */
internal class GlideRowRegistry {

    /** Row node -> its top edge in window px, as it last laid out. */
    private val tops = mutableMapOf<FocusRequester, Float>()

    /** The pane's own top and bottom, in window px (see [requesterAtTop]). */
    var viewportTopPx: Float = 0f
    var viewportBottomPx: Float = Float.MAX_VALUE

    /** Called by a row's layout when it (re)lays out, including while scrolling. */
    fun note(requester: FocusRequester, topPx: Float) {
        tops[requester] = topPx
    }

    /** Called when a row leaves the composition, so a dead node is never asked. */
    fun forget(requester: FocusRequester) {
        tops.remove(requester)
    }

    /**
     * The row to land on: the first one whose top is at or below the viewport's
     * top, so the landing is a row that is fully visible rather than one the top
     * edge has already cut in half. When every known row starts above the
     * viewport (the glide ended past the last row that had laid out), the lowest
     * one is the nearest thing to a landing and is used instead - a glide that
     * ends on nothing would leave the focus wherever it started, three screens up.
     */
    fun requesterAtTop(): FocusRequester? {
        if (tops.isEmpty()) return null
        val firstVisible = tops.entries
            .filter { it.value >= viewportTopPx }
            .minByOrNull { it.value }
        return (firstVisible ?: tops.entries.maxByOrNull { it.value })?.key
    }
}

/**
 * The registry the Settings panes publish to, or null anywhere else.
 *
 * A CompositionLocal rather than a parameter because the rows are the app's
 * shared card primitive: `KBCard` is on every screen, and threading an
 * optional landing target through 64 call sites in one pane (and every other
 * screen's) to reach the handful that can answer a glide is not a trade this
 * pass is worth. Null outside Settings, so no other screen composes the layout
 * callback at all.
 */
internal val LocalGlideRowRegistry = staticCompositionLocalOf<GlideRowRegistry?> { null }
