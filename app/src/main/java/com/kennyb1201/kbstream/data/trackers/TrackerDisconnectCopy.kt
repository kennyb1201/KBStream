package com.kennyb1201.kbstream.data.trackers

/**
 * What DISCONNECT actually does, per tracker (release blocker spec 2026-12-11,
 * F8).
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
 * the grant can really be ended.
 */
internal object TrackerDisconnectCopy {

    /**
     * MAL: OAuth2 tokens expire on their own and MAL documents no revocation
     * endpoint, so the only honest instruction is where to remove the app.
     */
    const val MAL =
        "Disconnects MyAnimeList in KBStream and removes it from your other devices. " +
            "MyAnimeList has no way to cancel a token, so the grant stays active at " +
            "MyAnimeList until it expires. To end it now, remove KBStream under " +
            "Account \u2192 Apps on myanimelist.net."

    /**
     * Kitsu: KBStream asks Kitsu to revoke the token. When that request does
     * not arrive (offline, refused, instance without revocation), the local
     * disconnect still stands and the grant expires on its own.
     */
    const val KITSU =
        "Disconnects Kitsu in KBStream and removes it from your other devices. " +
            "KBStream asks Kitsu to revoke the token too; if that request does not " +
            "reach Kitsu, the grant stays active there until it expires."

    /**
     * AniList: no refresh token and no revocation endpoint, and a token lives
     * about a year - the longest-lived grant the app holds, so it is named.
     */
    const val ANILIST =
        "Disconnects AniList in KBStream and removes it from your other devices. " +
            "AniList cannot cancel its token, and it stays valid for about a year, " +
            "so remove KBStream at anilist.co/settings/apps if you want the grant " +
            "ended now."
}
