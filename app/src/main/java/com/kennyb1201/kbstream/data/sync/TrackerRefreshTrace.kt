package com.kennyb1201.kbstream.data.sync

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The last refresh outcome of each tracker, as a bounded line in the prefs store
 * (release blocker spec 2026-12-11, F6).
 *
 * A field report says "it disconnected by itself", and before this paste could
 * not tell a rotation race (another device minted first, this one adopted its
 * pair) from a genuinely refused grant. One line per tracker answers which:
 * the generation this device ended on, whether it adopted the sibling's pair,
 * and the outcome word.
 *
 * Never a token, a status body or an account name - the same rule every other
 * trace here follows.
 */
internal object TrackerRefreshTrace {

    const val TRAKT = "trakt"
    const val KITSU = "kitsu"
    const val MAL = "mal"

    private const val PREFS = "kbstream_tracker_refresh_trace"

    private fun prefs(context: Context) = Prefs.file(context, PREFS)

    /** Records [tracker]'s latest refresh, replacing its previous line. */
    fun record(
        context: Context?,
        tracker: String,
        generation: Long,
        adopted: Boolean,
        outcome: String
    ) {
        val appContext = context ?: return
        prefs(appContext).edit()
            .putString(tracker, TrackerRefreshRules.line(tracker, generation, adopted, outcome))
            .apply()
    }

    /**
     * Every tracker that has refreshed on this device, as the diagnostics line a
     * paste carries. Empty when none has.
     */
    fun line(context: Context): String {
        val values = prefs(context).all.values.filterIsInstance<String>()
        return values.sorted().joinToString("; ")
    }
}
