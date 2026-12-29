package com.kennyb1201.kbstream.ui.history

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.history.HistoryClearResult
import com.kennyb1201.kbstream.data.history.HistoryClearScope
import com.kennyb1201.kbstream.data.history.HistoryClearStatus
import com.kennyb1201.kbstream.data.settings.AppLanguage

/**
 * Batch G6: localized painted copy for the scoped clear surface and its
 * outcomes. The coordinator's `message` stays an English diagnostic; nothing
 * here paints it.
 */
@Composable
internal fun historyClearScopeLabel(scope: HistoryClearScope): String = stringResource(
    when (scope) {
        HistoryClearScope.RESUME_ONLY -> R.string.history_clear_scope_resume_label
        HistoryClearScope.MARKERS_ONLY -> R.string.history_clear_scope_markers_label
        HistoryClearScope.EVERYTHING -> R.string.history_clear_scope_everything_label
        HistoryClearScope.EVERYTHING_AND_TRACKERS -> R.string.history_clear_scope_trackers_label
    }
)

@Composable
internal fun historyClearScopeDescription(scope: HistoryClearScope): String = stringResource(
    when (scope) {
        HistoryClearScope.RESUME_ONLY -> R.string.history_clear_scope_resume_desc
        HistoryClearScope.MARKERS_ONLY -> R.string.history_clear_scope_markers_desc
        HistoryClearScope.EVERYTHING -> R.string.history_clear_scope_everything_desc
        HistoryClearScope.EVERYTHING_AND_TRACKERS -> R.string.history_clear_scope_trackers_desc
    }
)

internal object HistoryClearCopy {

    private fun localized(context: Context): Context {
        val app = context.applicationContext
        return runCatching { AppLanguage.localizedContext(app) }.getOrDefault(app)
    }

    fun failureOutcome(context: Context, result: HistoryClearResult?): String {
        val app = localized(context)
        if (result == null || result.status == HistoryClearStatus.FAILED) {
            return app.getString(R.string.history_clear_failed)
        }
        return outcome(context, result)
    }

    fun outcome(context: Context, result: HistoryClearResult): String {
        val app = localized(context)
        val cleared = result.cleared.ifEmpty { listOf("none") }
            .joinToString(", ") { setName(app, it) }
        val retained = result.retained.ifEmpty { listOf("none") }
            .joinToString(", ") { setName(app, it) }
        val base = when (result.status) {
            HistoryClearStatus.CLEARED ->
                app.getString(R.string.history_clear_success, cleared)
            HistoryClearStatus.PARTIAL ->
                app.getString(R.string.history_clear_partial, cleared, retained)
            HistoryClearStatus.FAILED ->
                app.getString(R.string.history_clear_failed)
        }
        val trackerText = trackerOutcomes(app, result.trackerOutcomes)
        return if (trackerText.isNullOrBlank()) base else "$base · $trackerText"
    }

    fun successOutcome(context: Context, result: HistoryClearResult): String {
        val app = localized(context)
        val cleared = result.cleared.ifEmpty { result.scope.let { historyClearedSets(it) } }
            .ifEmpty { listOf("none") }
            .joinToString(", ") { setName(app, it) }
        val base = app.getString(R.string.history_clear_success, cleared)
        val trackerText = trackerOutcomes(app, result.trackerOutcomes)
        return if (trackerText.isNullOrBlank()) base else "$base · $trackerText"
    }

    private fun historyClearedSets(scope: HistoryClearScope): List<String> = buildList {
        if (scope.clearsResume) add("resume")
        if (scope.clearsCompleted) add("completed")
        if (scope.clearsMarkers) add("markers")
        if (scope.clearsEverything) add("ownership")
        if (scope.clearsTrackers) add("trackers")
    }

    private fun setName(context: Context, token: String): String {
        val key = when (token) {
            "resume" -> R.string.history_clear_set_resume
            "completed" -> R.string.history_clear_set_completed
            "markers", "partial-markers" -> R.string.history_clear_set_markers
            "ownership" -> R.string.history_clear_set_ownership
            "trackers" -> R.string.history_clear_set_trackers
            "republish" -> R.string.history_clear_set_republish
            "none" -> R.string.history_clear_set_none
            else -> null
        }
        return if (key != null) context.getString(key) else token
    }

    /**
     * Batch H6: formats whole-title mark outcomes (leg + shared truth) with
     * the same localized vocabulary the clear surface uses.
     */
    fun markOutcomesText(
        context: Context,
        outcomes: List<com.kennyb1201.kbstream.data.trackers.PendingTrackerMarksDrain.MarkLegOutcome>
    ): String? {
        val app = localized(context)
        val formatted = outcomes.map { outcome ->
            val leg = outcome.leg.displayName
            val outcomeKey = when (outcome.outcome) {
                com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome.LANDED ->
                    R.string.history_tracker_outcome_landed
                com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome.UNRESOLVED ->
                    R.string.history_tracker_outcome_unresolved
                com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome.NOT_CONFIGURED ->
                    R.string.history_tracker_outcome_not_configured
                com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome.REFUSED ->
                    R.string.history_tracker_outcome_refused
                com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome.FAILED ->
                    R.string.history_tracker_outcome_failed
            }
            "$leg: ${app.getString(outcomeKey)}"
        }
        if (formatted.isEmpty()) return null
        return app.getString(R.string.history_tracker_outcomes, formatted.joinToString(", "))
    }

    private fun trackerOutcomes(context: Context, outcomes: List<String>): String? {
        if (outcomes.isEmpty()) return null
        val formatted = outcomes.mapNotNull { raw ->
            val split = raw.split(':', limit = 2)
            if (split.size != 2) return@mapNotNull null
            val leg = when (split[0].trim().uppercase()) {
                "SIMKL" -> "Simkl"
                "TRAKT" -> "Trakt"
                "MDBLIST" -> "MDBList"
                "BINGECAT" -> "BingeCat"
                "ANILIST" -> "AniList"
                "KITSU" -> "Kitsu"
                "MAL" -> "MyAnimeList"
                else -> split[0].trim()
            }
            val outcomeKey = when (split[1].trim().lowercase()) {
                "landed" -> R.string.history_tracker_outcome_landed
                "unresolved" -> R.string.history_tracker_outcome_unresolved
                "not_configured" -> R.string.history_tracker_outcome_not_configured
                "refused" -> R.string.history_tracker_outcome_refused
                "failed" -> R.string.history_tracker_outcome_failed
                else -> null
            }
            val outcome = if (outcomeKey != null) context.getString(outcomeKey) else split[1].trim()
            "$leg: $outcome"
        }
        if (formatted.isEmpty()) return null
        return context.getString(R.string.history_tracker_outcomes, formatted.joinToString(", "))
    }
}
