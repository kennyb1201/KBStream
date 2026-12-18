package com.kennyb1201.kbstream.ui.mobile

/**
 * Batch N (fifth sweep): stated Expanded behavior for every mobile surface.
 *
 * Compact is deliberately unchanged (today's phone layout). Above 600dp the
 * surface gets a content cap, and lists with a natural detail pair get a
 * two-pane split on Expanded. These values are pure so the coverage table is
 * testable without a device.
 */
enum class MobileSurface(val capWidthDp: Int, val twoPane: Boolean) {
    Home(1200, false),
    Detail(0, true),
    Search(1200, false),
    Library(1200, true),
    Settings(1200, true),
    Guide(1440, false),
    Addons(1200, true),
    Downloads(1200, false),
    Profile(720, false)
}

internal object ExpandedSurfaceRules {
    fun spec(surface: MobileSurface, widthClass: MobileWidthClass): Pair<Int, Boolean> =
        if (widthClass == MobileWidthClass.Expanded) {
            surface.capWidthDp to surface.twoPane
        } else {
            0 to false
        }

    /**
     * Hinge-aware split check: a vertical hinge with enough room on each side
     * keeps the two-pane layout; when the hinge leaves too little room the
     * fallback is the single-column capped layout.
     */
    fun splitAtHinge(
        widthDp: Int,
        hingeWidthDp: Int,
        hingeIsVertical: Boolean,
        minPaneWidthDp: Int = 320
    ): Boolean {
        if (!hingeIsVertical || hingeWidthDp <= 0) return widthDp >= MobileAdaptiveRules.EXPANDED_MIN_WIDTH_DP
        val pane = (widthDp - hingeWidthDp) / 2
        return pane >= minPaneWidthDp
    }
}
