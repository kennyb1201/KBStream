package com.kennyb1201.kbstream.ui.player

import android.view.KeyEvent

/**
 * How one key press moves the INFO readout (2026-12-10).
 *
 * The readout is a ScrollView with nothing focusable inside it, and on the main
 * player its own key listener answered every D-pad press with `true` - swallowed
 * so focus could not escape to the video surface behind the panel. The good half
 * of that (the chrome and the picture stay out of the way) came with a bad one:
 * most readouts are taller than a 720p screen once VIDEO, PLAYBACK, AUDIO and
 * SUBTITLE are filled, and the rows below the bottom edge could not be reached
 * at all. No press scrolled, and there is no focusable child for the focus
 * system to walk through instead.
 *
 * So the four keys below scroll it, through this one arithmetic, on both
 * engines: the MPV panel takes the same keys in its own key gate. UP/DOWN move a
 * couple of rows, PAGE UP/DOWN move most of a screen and keep one row of overlap
 * so nothing is skipped between pages. A readout that fits moves nowhere -
 * ScrollView clamps the delta at both ends.
 */
object InfoPanelScroll {

    /** Rows one UP/DOWN press moves, at the panel's own row height. */
    const val LINES_PER_PRESS = 2

    enum class Step { LINE_UP, LINE_DOWN, PAGE_UP, PAGE_DOWN }

    /**
     * The step a remote key asks for, or null for every other key. Callers
     * consume only what this names, so OK and Back keep their own meanings.
     */
    fun stepFor(keyCode: Int): Step? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> Step.LINE_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> Step.LINE_DOWN
        KeyEvent.KEYCODE_PAGE_UP -> Step.PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> Step.PAGE_DOWN
        else -> null
    }

    /**
     * Pixels to scroll for [step], negative toward the top.
     *
     * [lineHeightPx] and [pagePx] are read from the live views, because the two
     * panels do not share a row height and the device may be at any font scale.
     * Both are floored, so a panel that has not been laid out yet still moves by
     * a row instead of returning a no-op.
     */
    fun deltaPx(step: Step, lineHeightPx: Int, pagePx: Int): Int {
        val line = lineHeightPx.coerceAtLeast(1)
        val page = (pagePx - line).coerceAtLeast(line)
        return when (step) {
            Step.LINE_DOWN -> line * LINES_PER_PRESS
            Step.LINE_UP -> -line * LINES_PER_PRESS
            Step.PAGE_DOWN -> page
            Step.PAGE_UP -> -page
        }
    }
}
