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
import com.kennyb1201.kbstream.data.update.AppUpdater
import com.kennyb1201.kbstream.data.update.UpdateIdleGate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * Fetches a newer release in the background, then installs it if the box is
 * idle (spec 2026-12-08, F2).
 *
 * WorkManager owns the parts a coroutine in the app process cannot promise: the
 * download survives the app being backgrounded or killed, the network
 * constraint is expressed rather than polled, and WorkManager's own retry policy
 * is bypassed deliberately - `Result.success()` on failure, because the attempt
 * budget in [AppUpdater] is the only retry this may ever spend (one per version
 * per day). A `Result.retry()` here would be a loop with a backoff attached.
 *
 * Nothing in this worker shows UI. The install either lands silently or leaves
 * the APK staged for the tap path; see [AppUpdater.installIfIdle].
 */
class UpdateDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        AppUpdater.runBackgroundDownload(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The attempt was already spent before the download started, so a retry
        // here would defeat the one-per-day rule; the next check tomorrow (or a
        // tap) is the recovery path.
        Log.e(TAG, "background update download failed: ${e.message}", e)
        Result.success()
    }

    companion object {
        private const val TAG = "UPDATE_WORKER"

        /** Test/field seam: the name is stable so a capture can name the job. */
        const val WORK_NAME = "update_download"

        /** One queue slot per version: a newer release replaces an older request. */
        private fun workName(versionCode: Long) = "update_download_$versionCode"

        /**
         * Queues the download for [versionCode].
         *
         * Any network: the metering rule (the data saver) is checked when the
         * worker runs, because a queued job can outlive the network it was
         * queued on - and because the setting can change between the two.
         * Unique per version with KEEP, so three page loads of Settings cannot
         * produce three downloads of the same release.
         */
        fun enqueue(context: Context, versionCode: Long) {
            val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(
                            if (com.kennyb1201.kbstream.data.settings.AppPreferences
                                    .getAllowMeteredUpdates(context)
                            ) {
                                NetworkType.CONNECTED
                            } else {
                                NetworkType.UNMETERED
                            }
                        )
                        .build()
                )
                .addTag(TAG)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(versionCode),
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        /**
         * Drops the queued download for [versionCode] (spec 2026-12-08: the
         * manual press owns the flow once it starts). A worker that is already
         * running is stopped as well - it writes the same staging path the
         * press is about to install, and two writers there are how a verified
         * APK turns into a hash mismatch.
         */
        fun cancel(context: Context, versionCode: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(versionCode))
        }
    }
}

/**
 * The single install attempt that follows the grace period (spec 2026-12-08,
 * F2).
 *
 * [AppUpdater.noteBackground] queues it when a release is already staged, and it
 * does nothing but ask [AppUpdater.installIfIdle] once, after the box has had
 * [UpdateIdleGate.GRACE_MS] away from the screen. Idempotent: if the viewer is
 * back, or a film is running, the gate refuses and the staged APK stays for the
 * tap path.
 */
class UpdateInstallWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        AppUpdater.installIfIdle(applicationContext)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "update_install_idle"

        /**
         * The grace plus a small margin: the attempt must not land inside the
         * window the gate is measuring, or every run would refuse itself.
         */
        private val DELAY_MS = TimeUnit.MILLISECONDS.toMillis(UpdateIdleGate.GRACE_MS + 30_000L)

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<UpdateInstallWorker>()
                .setInitialDelay(DELAY_MS, TimeUnit.MILLISECONDS)
                .addTag("UPDATE_WORKER")
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        /**
         * Drops the queued idle attempt. Called by the manual press: it installs
         * now, and the delayed worker would later ask for a second session on a
         * file that is already gone or already installing.
         */
        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
