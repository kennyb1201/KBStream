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

    /**
     * BingeCat rotates its pair on every refresh and the access token lasts
     * seven days, so a weekly "it disconnected by itself" report is this line:
     * a refresh that was refused (`invalid_grant`), transient, or recovered by
     * adopting a sibling's pair (2026-12-29).
     */
    const val BINGECAT = "bingecat"

    private const val PREFS = "kbstream_tracker_refresh_trace"

    private fun prefs(context: Context) = Prefs.file(context, PREFS)

    /** Records [tracker]'s latest refresh, replacing its previous line. */
    fun record(
        context: Context?,
        tracker: String,
        generation: Long,
        adopted: Boolean,
        outcome: String,
        generationBefore: Long? = null,
        recovery: String? = null,
        publishDeclined: String? = null,
        publish: String? = null,
        publishGeneration: Long? = null
    ) {
        val appContext = context ?: return
        val editor = prefs(appContext).edit()
            .putString(
                tracker,
                TrackerRefreshRules.line(
                    tracker = tracker,
                    generation = generation,
                    adopted = adopted,
                    outcome = outcome,
                    generationBefore = generationBefore,
                    recovery = recovery,
                    publishDeclined = publishDeclined,
                    publish = publish,
                    publishGeneration = publishGeneration
                )
            )
        if (publishDeclined == null) editor.remove("$tracker.publish")
        editor.apply()
    }

    /** Records why this device declined to publish its auth pair. */
    fun recordPublishDeclined(
        context: Context?,
        tracker: String,
        generation: Long,
        reason: String
    ) {
        val appContext = context ?: return
        prefs(appContext).edit()
            .putString(
                "$tracker.publish",
                "tracker.publish $tracker gen=$generation publish=declined:$reason"
            )
            .apply()
    }

    /** Clears a prior publish-declined line once a publish lands. */
    fun clearPublishDeclined(context: Context?, tracker: String) {
        val appContext = context ?: return
        prefs(appContext).edit().remove("$tracker.publish").apply()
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
