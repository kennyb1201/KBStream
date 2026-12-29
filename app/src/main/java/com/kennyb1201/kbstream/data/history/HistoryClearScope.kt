package com.kennyb1201.kbstream.data.history

/**
 * Batch D1: the ONE scoped clear surface. Each scope names exactly what it
 * removes; local scopes never write trackers, and every scope invalidates the
 * BingeCat snapshot and republishes the off-app surfaces.
 *
 * Copy debt carried into Batch G: the painted labels/descriptions must name
 * completed history, Stats, Year and ownership under EVERYTHING; name tracker
 * mirrors untouched + CW re-derive under local scopes; and name the per-leg
 * tracker write under EVERYTHING_AND_TRACKERS. Until G, existing localized
 * vocabulary paints (zero-new-strings batch).
 */
enum class HistoryClearScope(
    val clearsResume: Boolean,
    val clearsCompleted: Boolean,
    val clearsMarkers: Boolean,
    val clearsEverything: Boolean,
    val clearsTrackers: Boolean
) {
    RESUME_ONLY(
        clearsResume = true,
        clearsCompleted = false,
        clearsMarkers = false,
        clearsEverything = false,
        clearsTrackers = false
    ),
    MARKERS_ONLY(
        clearsResume = false,
        // Batch D1: completed history is named only under EVERYTHING; markers
        // only clears the watched/eye markers and manual overrides while
        // Stats/Year (history) stay intact.
        clearsCompleted = false,
        clearsMarkers = true,
        clearsEverything = false,
        clearsTrackers = false
    ),
    EVERYTHING(
        clearsResume = true,
        clearsCompleted = true,
        clearsMarkers = true,
        clearsEverything = true,
        clearsTrackers = false
    ),
    EVERYTHING_AND_TRACKERS(
        clearsResume = true,
        clearsCompleted = true,
        clearsMarkers = true,
        clearsEverything = true,
        clearsTrackers = true
    )
}

object HistoryClearRules {
    fun clearsResume(scope: HistoryClearScope): Boolean = scope.clearsResume
    fun clearsCompleted(scope: HistoryClearScope): Boolean = scope.clearsCompleted
    fun clearsMarkers(scope: HistoryClearScope): Boolean = scope.clearsMarkers
    fun clearsEverything(scope: HistoryClearScope): Boolean = scope.clearsEverything
    fun clearsTrackers(scope: HistoryClearScope): Boolean = scope.clearsTrackers

    /** Human-independent labels used by outcome painting and contract tests. */
    fun clearedSets(scope: HistoryClearScope): List<String> = buildList {
        if (scope.clearsResume) add("resume")
        if (scope.clearsCompleted) add("completed")
        if (scope.clearsMarkers) add("markers")
        if (scope.clearsEverything) add("ownership")
        if (scope.clearsTrackers) add("trackers")
    }

    fun retainedSets(scope: HistoryClearScope): List<String> = buildList {
        if (!scope.clearsResume) add("resume")
        if (!scope.clearsCompleted) add("completed")
        if (!scope.clearsMarkers) add("markers")
        if (!scope.clearsEverything) add("ownership")
        if (!scope.clearsTrackers) add("trackers")
    }
}

enum class HistoryClearStatus { CLEARED, PARTIAL, FAILED }

data class HistoryClearResult(
    val scope: HistoryClearScope,
    val status: HistoryClearStatus,
    val clearedRows: Int = 0,
    val clearedMarkers: Int = 0,
    val clearedOverrides: Int = 0,
    val cleared: List<String> = emptyList(),
    val retained: List<String> = emptyList(),
    /** Batch D2: per-leg tracker outcomes for +trackers, e.g. SIMKL:landed. */
    val trackerOutcomes: List<String> = emptyList(),
    val message: String = ""
) {
    val ok: Boolean get() = status == HistoryClearStatus.CLEARED
}
