package com.kennyb1201.kbstream.data.sync

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * B1: browser-driven OAuth flows (AniList, MAL) can outlive a profile switch.
 * The pending state/verifier lives in the starting profile's token store, so the
 * starting profile id is also kept device-global until the callback finishes.
 */
object OAuthFlowPin {

    private const val PREFS_NAME = "kbstream_oauth_flow"

    data class Pinned(val profileId: String?)

    private fun prefs(context: Context) =
        Prefs.file(context.applicationContext, PREFS_NAME)

    fun save(context: Context, flow: String, profileId: String?) {
        prefs(context).edit()
            .putBoolean("${flow}_bound", true)
            .putString("${flow}_profile", profileId.orEmpty())
            .apply()
    }

    /** Null when no flow is pinned; a pinned legacy/null profile is still returned. */
    fun read(context: Context, flow: String): Pinned? {
        val p = prefs(context)
        if (!p.getBoolean("${flow}_bound", false)) return null
        val id = p.getString("${flow}_profile", "").orEmpty()
        return Pinned(id.takeIf { it.isNotBlank() })
    }

    fun clear(context: Context, flow: String) {
        prefs(context).edit()
            .remove("${flow}_bound")
            .remove("${flow}_profile")
            .apply()
    }
}
