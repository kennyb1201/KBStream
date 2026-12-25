package com.kennyb1201.kbstream.ui.simkl

import androidx.annotation.StringRes
import com.kennyb1201.kbstream.R

/**
 * What the Simkl disconnect confirmation SAYS, in one place for both surfaces
 * (spec 2026-11-16, phone dialog F2/F3; Trackers F: strings in resources).
 *
 * The body used to be one fixed paragraph, and it stated the V1 truth for every
 * session: "Simkl keeps this app in your connected apps until you remove it at
 * simkl.com — the app cannot revoke its own access there." That is exactly right
 * for a legacy (V1) grant, which never had a revoke. It is wrong for a V2
 * session: `clearAuth()` calls `revokeBlocking`, which POSTs `oauth2/revoke`, so
 * the app DOES end its own access. The dialog already knows which session it is
 * looking at (`isLegacySession`), so it can stop claiming otherwise.
 *
 * The titles live here too because the phone's heading is one line by design
 * (`KBPanelHeading`, shared by every phone dialog, ellipsizes rather than
 * wraps): "Disconnect from Simkl?" became "DISCONNECT FROM S…" on a narrow
 * panel. The phone gets the short title; the TV panel has the width for the
 * naming one, so it keeps it.
 */
internal object SimklDisconnectCopy {

    /** The phone panel's title: short enough to survive one line at any scale. */
    @StringRes val TITLE_PHONE: Int = R.string.simkl_disconnect_title_phone

    /** The TV panel's title: it names the app, and the panel is wide enough. */
    @StringRes val TITLE_TV: Int = R.string.simkl_disconnect_title_tv

    /**
     * The body for the session in front of the viewer.
     *
     * Both variants keep the fact this dialog exists to state (playback spec
     * C4/D1): the unlink drops the tracker session only, and this device's watch
     * history, resume rows and Continue Watching stay. Only the "and what
     * happens at Simkl" half differs, because only that half is version-specific.
     */
    @StringRes
    fun bodyRes(isLegacySession: Boolean): Int =
        if (isLegacySession) R.string.simkl_disconnect_body_legacy
        else R.string.simkl_disconnect_body_current
}
