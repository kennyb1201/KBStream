package com.kennyb1201.kbstream.work

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import java.util.concurrent.TimeUnit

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
        const val WORK_NAME = "simkl_periodic_sync"

        /**
         * Arms the twice-daily refresh only while Simkl is configured and this
         * profile holds a session, cancelling it on disconnect.
         */
        fun syncSchedule(context: Context) {
            val workManager = WorkManager.getInstance(context)
            val repository = SimklRepository.getInstance(context)
            if (!repository.isConfigured() || !repository.hasToken()) {
                workManager.cancelUniqueWork(WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SimklSyncWorker>(
                12,
                TimeUnit.HOURS,
                4,
                TimeUnit.HOURS
            )
                .setBackoffCriteria(
                    BackoffPolicy.LINEAR,
                    WorkPolicies.PLAYER_DEFER_BACKOFF_MINUTES,
                    TimeUnit.MINUTES
                )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)
                        .build()
                )
                .build()
            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
