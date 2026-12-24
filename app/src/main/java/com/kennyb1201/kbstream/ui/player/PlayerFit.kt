package com.kennyb1201.kbstream.ui.player

import android.view.View

/**
 * Batch E1: the player chrome on a narrow window (a 360dp portrait phone).
 *
 * The side panels in the XML have fixed widths (520dp INFO, 360dp settings
 * with a 24dp margin each side, 420dp picker) that are wider than a 360dp
 * window. The shared control bar scrolls sideways in the XML; these helpers
 * clamp the panels to the window so none of them runs off the edge.
 */
internal object PlayerFit {
    const val INFO_WIDTH_DP = 520
    const val INFO_MARGIN_DP = 16
    const val SETTINGS_WIDTH_DP = 360
    const val SETTINGS_MARGIN_DP = 24
    const val PICKER_WIDTH_DP = 420
    const val PICKER_MARGIN_DP = 16

    /**
     * The width a panel gets: its designed dp width, or the window minus the
     * margins when that is smaller. A zero/unknown window keeps the design width.
     */
    fun clampedWidthPx(desiredDp: Int, screenWidthPx: Int, marginDp: Int, density: Float): Int {
        val desired = (desiredDp * density).toInt()
        val available = (screenWidthPx - 2 * marginDp * density).toInt()
        return if (available > 0) minOf(desired, available) else desired
    }

    /** Applies [clampedWidthPx] to [view]'s layout params, if it has a width. */
    fun fit(view: View?, desiredDp: Int, marginDp: Int, screenWidthPx: Int, density: Float) {
        val params = view?.layoutParams ?: return
        val width = clampedWidthPx(desiredDp, screenWidthPx, marginDp, density)
        if (params.width != width) {
            params.width = width
            view.layoutParams = params
        }
    }

    /** Clamps the panels both players share. Null views are skipped. */
    fun fitPanels(
        infoPanel: View?,
        settingsPanel: View?,
        pickerPanel: View?,
        screenWidthPx: Int,
        density: Float
    ) {
        fit(infoPanel, INFO_WIDTH_DP, INFO_MARGIN_DP, screenWidthPx, density)
        fit(settingsPanel, SETTINGS_WIDTH_DP, SETTINGS_MARGIN_DP, screenWidthPx, density)
        fit(pickerPanel, PICKER_WIDTH_DP, PICKER_MARGIN_DP, screenWidthPx, density)
    }
}
