package com.kennyb1201.kbstream.data.settings

/**
 * How the phone Home billboard treats trailers.
 *
 * The billboard's own choice, and its own pref: the trailer itself is played
 * by the app's one hero-trailer stack (the pooled ExoPlayer), but whether a
 * page offers one at all is the billboard's decision, not the TV hero's.
 * Someone who likes a trailer on the title they are browsing may not want one
 * on a page that swaps itself out every six seconds. Its delay and mute are
 * the billboard's own prefs too (spec 2026-12-17), edited beside this mode.
 *
 * Stored as an Int rather than an ordinal: an ordinal is the declaration
 * order's index, so inserting a mode later would silently rename every stored
 * value. Per-profile, like the rest of the billboard's prefs (see
 * `AppPreferences`'s billboard section).
 */
enum class BillboardTrailerMode(val storageValue: Int) {
    /** No trailers. Pages are backdrops with their copy (the default). */
    OFF(0),

    /** The current page's trailer starts on its own after the billboard trailer delay. */
    AUTO(1),

    /** No autoplay; the page carries a Trailer button that starts it on a press. */
    MANUAL(2);

    companion object {
        /**
         * A stored value as one of the modes.
         *
         * An unknown value is [OFF], not a crash and not a guess: OFF is the
         * mode that plays nothing, so a build that cannot read what an older
         * one wrote stays quiet rather than surprising the viewer with video.
         */
        fun fromStorage(raw: Int?): BillboardTrailerMode =
            entries.firstOrNull { it.storageValue == raw } ?: OFF
    }
}
