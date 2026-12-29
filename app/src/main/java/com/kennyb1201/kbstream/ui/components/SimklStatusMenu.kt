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
            val app = context.applicationContext
            val keys = SimklStatusRules.suppressionKeys(
                mediaType = mediaType,
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                title = target.title
            )
            // Batch B2: Plan to Watch / Completed from Detail clear stale hold
            // suppression at press; only Hold/Dropped write suppression.
            if (status == SimklStatusRules.HOLD || status == SimklStatusRules.DROPPED) {
                LibraryAdds.runAdd({ _ -> }) {
                    SimklStatusSuppression.suppress(app, keys, status)
                }
            } else {
                SimklStatusSuppression.clear(app, keys)
            }
            if (status == SimklStatusRules.COMPLETED) {
                onCompleted()
            } else {
                LibraryAdds.runAdd({ _ -> }) {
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
