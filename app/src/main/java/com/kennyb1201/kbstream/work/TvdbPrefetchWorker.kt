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
import com.kennyb1201.kbstream.data.tvdb.TvdbPrefetchRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbPrefetchRepository.prefetchContinueWatching
import kotlinx.coroutines.CancellationException

/**
 * User-key headroom prefetch (spec 2026-12-14, F6).
 *
 * Enqueued only when a verified user key is present; built-in key devices never
 * enqueue it. Runs as a cancellable background job, bounded to a few Continue
 * Watching shows, and yields to foreground TVDB work.
 */
class TvdbPrefetchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        prefetchContinueWatching(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "tvdb prefetch failed: ${e.javaClass.simpleName}")
        Result.success()
    }

    companion object {
        private const val TAG = "TVDB_PREFETCH_WORKER"
        const val WORK_NAME = "tvdb_prefetch_cw"

        fun enqueueForUserKey(context: Context) {
            if (!TvdbPrefetchRepository.prefetchEligible(context)) return
            val request = OneTimeWorkRequestBuilder<TvdbPrefetchWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
