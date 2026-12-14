package com.kennyb1201.kbstream.ui.playback

/**
 * Which halves of a pre-playback splash's art it still has to fetch for itself
 * (spec 2026-12-14, F1).
 *
 * The splash reads the resolved-art maps, and those were filled only by
 * DetailScreen's own resolution - which sits behind that page's load. Field
 * report on 0.9.914: a Continue Watching press for a show that aired the night
 * before painted the plain title for 82-158 s, because BingeCat's watched leg
 * held Detail's load and the third press (by then the page had loaded) was the
 * first to show a clearlogo.
 *
 * So a splash resolves its own art, on its own fast path, from the cached meta
 * the title's page would read anyway. This rule is the "should it" half, kept
 * pure so the three answers that matter are testable off-device:
 *
 *  - a launch that CARRIES the art asks for nothing (carried always wins - the
 *    map is the fallback, never a replacement);
 *  - a map that already answers asks for nothing (Detail landed first, or an
 *    earlier splash did);
 *  - otherwise it asks, and only for the half that is missing.
 */
internal data class SplashArtNeed(
    val clearLogo: Boolean,
    val backdrop: Boolean
) {
    /** True when there is anything to fetch at all. */
    val any: Boolean get() = clearLogo || backdrop

    /** The paste's spelling of which halves were asked for. */
    fun label(): String = when {
        clearLogo && backdrop -> "logo+backdrop"
        clearLogo -> "logo"
        backdrop -> "backdrop"
        else -> "none"
    }
}

/**
 * Reads [clearLogos] and [backdrops] for [key] and says what has to be fetched.
 *
 * Blank counts as absent on both sides: a route that carried `logo = ""` used
 * to reach the image loader with an empty URL, and the same emptiness on this
 * path would mean a fetch that gains nothing.
 */
internal fun splashArtNeed(
    key: String,
    clearLogos: Map<String, String>,
    backdrops: Map<String, String>,
    carriedLogo: String?,
    carriedBackdrop: String?
): SplashArtNeed =
    SplashArtNeed(
        clearLogo = carriedLogo.isNullOrBlank() && clearLogos[key].isNullOrBlank(),
        backdrop = carriedBackdrop.isNullOrBlank() && backdrops[key].isNullOrBlank()
    )
