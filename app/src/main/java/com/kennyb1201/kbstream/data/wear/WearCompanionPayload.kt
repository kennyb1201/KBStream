package com.kennyb1201.kbstream.data.wear

import com.kennyb1201.kbstream.data.widget.CwWidgetRow

/**
 * Wear companion payload (Batch Q): a read-only slice of the active profile's
 * Continue Watching / next-episode rows. The watch never shows another
 * profile's titles, and kids rows come only from the already kids-filtered
 * snapshot. Controls ride the Batch P media session, not a second session.
 */
data class WearCompanionState(
    val profileId: String?,
    val rows: List<WearCompanionRow>
)

data class WearCompanionRow(
    val parentId: String,
    val parentType: String,
    val title: String,
    val subtitle: String,
    val isResume: Boolean,
    val positionMs: Long
)

internal object WearCompanionRules {
    fun fromRows(profileId: String?, activeProfileId: String?, rows: List<CwWidgetRow>): WearCompanionState {
        // Isolation fence: a snapshot for another profile produces an empty tile.
        if (profileId != null && activeProfileId != null && profileId != activeProfileId) {
            return WearCompanionState(activeProfileId, emptyList())
        }
        return WearCompanionState(
            profileId = activeProfileId,
            rows = rows.map { row ->
                WearCompanionRow(
                    parentId = row.parentId,
                    parentType = row.parentType,
                    title = row.showTitle,
                    subtitle = row.episodeTitle ?: row.subtitle,
                    isResume = row.isResume,
                    positionMs = row.positionMs
                )
            }
        )
    }
}
