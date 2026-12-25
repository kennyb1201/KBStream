package com.kennyb1201.kbstream.data.trackers

import androidx.annotation.StringRes
import com.kennyb1201.kbstream.R

/**
 * What DISCONNECT actually does, per tracker (release blocker spec 2026-12-11,
 * F8; Trackers F: string resources, not hardcoded English).
 *
 * Simkl, Trakt and BingeCat revoke the grant server-side on disconnect, so
 * "disconnect" means what a viewer reads it as. The three later trackers do
 * not all offer that: MAL publishes no revocation endpoint, AniList issues a
 * long-lived token that cannot be cancelled, and Kitsu's Doorkeeper revocation
 * is best-effort. Saying "disconnected" in all three cases and stopping there
 * is the dishonest half - the grant would still be live at the provider, and
 * the viewer would have no reason to look.
 *
 * One sentence per tracker, written to be READ BEFORE the press (it sits under
 * the DISCONNECT button in each dialog) rather than as a toast afterwards. The
 * provider's own page is named where it exists, because that is the only place
 * the grant can really be ended. The sentences live in strings.xml so es/de/ja
 * carry the same promise.
 */
internal object TrackerDisconnectCopy {
    @StringRes val MAL: Int = R.string.tracker_disconnect_mal
    @StringRes val KITSU: Int = R.string.tracker_disconnect_kitsu
    @StringRes val ANILIST: Int = R.string.tracker_disconnect_anilist
}
