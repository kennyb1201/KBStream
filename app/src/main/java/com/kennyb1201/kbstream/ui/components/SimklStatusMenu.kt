package com.kennyb1201.kbstream.ui.components

import android.content.Context
import com.kennyb1201.kbstream.data.library.LibraryMirror
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.simkl.SimklStatusRules
import com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
import com.kennyb1201.kbstream.data.simkl.setSimklStatus

/**
 * The Detail status section (spec 2026-12-16, F1): Watching / Plan to Watch /
 * On Hold / Dropped / Completed, with ✓ on the current known status. Movies get
 * no Hold row. Completed delegates to the existing history-push path; statuses
 * go through the queued `setSimklStatus` write with hold/drop suppression
 * written before the remote send.
 */
internal fun simklStatusActions(
    context: Context,
    target: LibraryAddTarget,
    knownStatus: String?,
    onPicked: (String) -> Unit,
    onCompleted: () -> Unit
): List<PosterContextAction> {
    if (!LibraryMirror.simklConnected(context)) return emptyList()
    val mediaType = target.mediaType
    val known = knownStatus?.trim()?.lowercase()
    return SimklStatusRules.statusOptions(mediaType).map { status ->
        val selected = known == status
        val description = when (status) {
            SimklStatusRules.WATCHING -> "Return to Continue Watching on Simkl"
            SimklStatusRules.PLANT_TO_WATCH -> "Save to your Simkl watchlist"
            SimklStatusRules.HOLD,
            SimklStatusRules.DROPPED -> "Progress stays saved on Simkl"
            SimklStatusRules.COMPLETED -> "Uses your watch history (keeps progress safe)"
            else -> null
        }
        PosterContextAction(
            label = SimklStatusRules.label(status),
            selected = selected,
            description = description
        ) {
            onPicked(status)
            if (status == SimklStatusRules.COMPLETED) {
                onCompleted()
            } else {
                val app = context.applicationContext
                LibraryAdds.runAdd({ _ -> }) {
                    val keys = SimklStatusRules.suppressionKeys(
                        mediaType = mediaType,
                        imdbId = target.imdbId,
                        tmdbId = target.tmdbId,
                        title = target.title
                    )
                    if (status == SimklStatusRules.HOLD || status == SimklStatusRules.DROPPED) {
                        SimklStatusSuppression.suppress(app, keys, status)
                    } else if (status == SimklStatusRules.WATCHING) {
                        SimklStatusSuppression.clear(app, keys)
                    }
                    SimklRepository.getInstance(context).setSimklStatus(
                        mediaType = mediaType,
                        imdbId = target.imdbId,
                        tmdbId = target.tmdbId,
                        simklId = null,
                        title = target.title,
                        year = target.year,
                        to = status
                    )
                }
            }
        }
    }
}
