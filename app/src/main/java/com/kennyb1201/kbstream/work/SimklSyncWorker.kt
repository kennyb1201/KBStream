package com.kennyb1201.kbstream.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository

class SimklSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.markReason("worker")
        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.noteWorkerWake(applicationContext, "SimklSyncWorker")
        when (WorkPolicies.playbackDeferDecision(
            com.kennyb1201.kbstream.data.update.PlaybackPresence.isActive,
            runAttemptCount
        )) {
            WorkPolicies.PlaybackDeferDecision.DEFER -> return Result.retry()
            WorkPolicies.PlaybackDeferDecision.SKIP -> return Result.success()
            WorkPolicies.PlaybackDeferDecision.RUN -> Unit
        }
        val watchedStatusRepository = WatchedStatusRepository(applicationContext)
        // Scoped: refresh targets are per-profile watched data. With no
        // profiles this resolves to the same legacy/global DB, so behavior
        // is unchanged there.
        val watchedStatusDao = WatchHistoryDatabase
            .getInstanceScoped(applicationContext)
            .watchedStatusDao()

        return try {
            val refreshTargets = watchedStatusDao.getRefreshTargets()
            val items = refreshTargets.map { it.imdbId to it.mediaType }

            if (items.isEmpty()) {
                Log.i(TAG, "No watched refresh targets found; skipping sync")
                return Result.success()
            }

            val refreshResult = watchedStatusRepository.refreshRemoteWatchStateIfNeeded(items)

            Log.e(
                TAG,
                "Periodic sync completed; attempted=${refreshResult.attempted} changed=${refreshResult.changed} refreshedCount=${refreshResult.refreshedCount} success=${refreshResult.success} error=${refreshResult.errorMessage}"
            )

            // Done (including "there was nothing to refresh") versus retry is
            // WorkPolicies' call. This round has no give-up ceiling: a failed
            // refresh is transient, and the next tick is hours away.
            if (WorkPolicies.simklSyncOutcome(refreshResult) == WorkPolicies.Outcome.Retry) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Periodic Simkl sync failed: ${e.message}", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "SIMKL_SYNC_WORKER"
    }
}
