package com.kennyb1201.kbstream.work

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kennyb1201.kbstream.data.tvdb.TvdbConfig
import com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore
import com.kennyb1201.kbstream.data.tvdb.TvdbPrefetchRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbUpdatesRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * Daily TVDB updates round (spec 2026-12-14, F5).
 *
 * Runs at most once a day (the repository enforces the interval; the built-in
 * key's round is weekly and never launched from app start). Invalidates only
 * the changed tracked series' caches - no catalogue is re-read for untouched
 * shows.
 */
class TvdbUpdatesWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        when (WorkPolicies.playbackDeferDecision(
            com.kennyb1201.kbstream.data.update.PlaybackPresence.isActive,
            runAttemptCount
        )) {
            WorkPolicies.PlaybackDeferDecision.DEFER -> return Result.retry()
            WorkPolicies.PlaybackDeferDecision.SKIP -> return Result.success()
            WorkPolicies.PlaybackDeferDecision.RUN -> Unit
        }
        return try {
            TvdbUpdatesRepository.refreshIfDue(
                context = applicationContext,
                fromAppStart = false,
                background = true
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "tvdb updates round failed: ${e.javaClass.simpleName}")
            Result.success()
        }
    }

    companion object {
        private const val TAG = "TVDB_UPDATES_WORKER"
        const val PERIODIC_WORK_NAME = "tvdb_updates_daily"
        private const val START_WORK_NAME = "tvdb_updates_start"

        private fun constraints() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)
            .build()

        /**
         * Arms the daily periodic round (24h) only when TVDB is configured and
         * there is tracked work, and cancels it when the integration is removed.
         * No immediate run on app start.
         */
        fun schedule(context: Context) {
            val workManager = WorkManager.getInstance(context)
            val hasWork = TvdbConfig.isConfigured(context) && (
                TvdbOrderStore.trackedShows(context).isNotEmpty() ||
                    TvdbPrefetchRepository.prefetchEligible(context)
                )
            if (!hasWork) {
                workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
                workManager.cancelUniqueWork(START_WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<TvdbUpdatesWorker>(
                24,
                TimeUnit.HOURS,
                6,
                TimeUnit.HOURS
            )
                .setBackoffCriteria(
                    BackoffPolicy.LINEAR,
                    WorkPolicies.PLAYER_DEFER_BACKOFF_MINUTES,
                    TimeUnit.MINUTES
                )
                .setConstraints(constraints())
                .build()
            workManager.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        /**
         * User key only: may run on app start when a verified user key is ready
         * and the daily interval has passed. The built-in key never runs here
         * (conservative); its weekly round waits for the periodic worker.
         */
        fun enqueueOnStartIfUserKey(context: Context) {
            if (!TvdbPrefetchRepository.prefetchEligible(context)) return
            val creds = TvdbConfig.credentials(context)
            if (creds.leg != com.kennyb1201.kbstream.data.tvdb.TvdbKeyLeg.USER) return
            WorkManager.getInstance(context).enqueueUniqueWork(
                START_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<TvdbUpdatesWorker>()
                    .setConstraints(constraints())
                    .build()
            )
        }
    }
}
