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
import com.kennyb1201.kbstream.data.addon.AddonManager
import java.util.concurrent.TimeUnit

/**
 * Periodic add-on manifest refresh. WorkManager fires outside any activity,
 * so the manager resolves the ACTIVE profile's addon store at run time
 * (AddonManager.prefs goes through ProfileStorage on every access).
 *
 * The pass is AWAITED. It used to be fire-and-forget - the worker called the
 * manager, returned [Result.success] immediately, and the fetch it had just
 * started ran on a scope the system was free to reclaim the moment the worker
 * returned. A `CoroutineWorker`'s contract is the opposite: the work is done
 * when `doWork` returns, and WorkManager is entitled to stop the process then,
 * so that shape usually fetched nothing at all while still reporting success -
 * the addons quietly stayed at their install-time manifests.
 *
 * Offline / transient-failure safe: the pass skips addons whose fetch fails,
 * unchanged manifests are not re-saved, and the throttle it shares with the
 * other triggers means a run the launch or foreground hook already did is a
 * cheap no-op. Only a pass that reached NO add-on host asks for a retry.
 */
class AddonManifestRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.markReason("worker")
        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.noteWorkerWake(applicationContext, "AddonManifestRefreshWorker")
        when (WorkPolicies.playbackDeferDecision(
            com.kennyb1201.kbstream.data.update.PlaybackPresence.isActive,
            runAttemptCount
        )) {
            WorkPolicies.PlaybackDeferDecision.DEFER -> return Result.retry()
            WorkPolicies.PlaybackDeferDecision.SKIP -> return Result.success()
            WorkPolicies.PlaybackDeferDecision.RUN -> Unit
        }
        return try {
            // Same entry point as the launch / foreground triggers, so both
            // automatic paths share one interval and one timestamp instead of
            // fetching every manifest twice.
            val report =
                AddonManager.getInstance(applicationContext).refreshInstalledAddonsIfDue()

            when {
                // Not due: another trigger already refreshed inside the window.
                report == null -> {
                    Log.i(TAG, "manifest refresh skipped: not due")
                    Result.success()
                }

                // Reached no add-on at all - offline, or every host down. The
                // pass leaves the throttle stamp alone in that case, so a retry
                // is not competing with a window it just consumed.
                report.fetched == 0 && report.failed > 0 -> {
                    Log.w(TAG, "manifest refresh reached no addon (${report.failed} failed)")
                    Result.retry()
                }

                else -> {
                    Log.i(
                        TAG,
                        "manifest refresh done: fetched=${report.fetched} " +
                            "applied=${report.applied} failed=${report.failed}"
                    )
                    Result.success()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "manifest refresh failed: ${e.message}", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "ADDON_REFRESH_WORKER"
        const val WORK_NAME = "addon_manifest_refresh"

        /**
         * Arms the 24h manifest refresh only while at least one add-on is
         * installed, and cancels it when the last add-on is removed.
         */
        fun syncSchedule(context: Context) {
            val workManager = WorkManager.getInstance(context)
            if (AddonManager.getInstance(context).getInstalledAddons().isEmpty()) {
                workManager.cancelUniqueWork(WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<AddonManifestRefreshWorker>(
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
