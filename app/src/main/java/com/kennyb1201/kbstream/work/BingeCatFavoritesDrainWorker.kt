package com.kennyb1201.kbstream.work

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import java.util.concurrent.TimeUnit

/**
 * The deferred re-drain the favorites queue could not do inside the drain itself
 * (spec 2026-11-29, audit G11).
 *
 * The queue's own backoff (1/5/30/120/720 minutes) and a 429 park are both waits a
 * coroutine cannot be trusted with: it dies with the process, and the field case
 * is a phone put back in a pocket for an hour. A one-shot WorkManager request
 * outlives the process, which is exactly what "the app is not running" needs.
 *
 * One request, not one per entry: the unique name and [ExistingWorkPolicy.REPLACE]
 * mean the SOONEST wake wins - a later schedule replaces an earlier one with its
 * own, earlier, delay - and at most one wake is ever pending. The shape is
 * [TasteRatingDrainWorker]'s, on purpose: the same three problems, the same three
 * answers.
 *
 * [doWork] does nothing but run the ordinary drain. Every rule that decides
 * whether anything is sent - ready, mapped, `lists:write`, park, profile, due,
 * spent - is re-checked inside it, so a wake that arrives after another trigger
 * already drained is a harmless no-op. It never asks for a retry: a failed drain
 * leaves its entries queued for the next trigger or the next scheduled wake,
 * while `Result.retry()` would loop straight back into a 429 that is still parked.
 */
class BingeCatFavoritesDrainWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            BingeCatRepository.getInstance(applicationContext).flushPendingFavorites()
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "deferred favorites drain failed: ${e.message}")
            Result.success()
        }
    }

    companion object {
        private const val TAG = "BINGECAT_FAVORITES_WORKER"

        /** Unique name, so the soonest pending wake is the only one. */
        const val WORK_NAME = "bingecat_favorites_drain"

        /**
         * Schedules one wake [delayMs] from now, replacing any pending wake.
         *
         * Network-gated: a drain with no network can only record failures, and
         * this queue's whole problem is waiting for a moment when BingeCat is
         * reachable. Safe from any thread.
         */
        fun enqueue(context: Context, delayMs: Long) {
            val request = OneTimeWorkRequestBuilder<BingeCatFavoritesDrainWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInitialDelay(delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
