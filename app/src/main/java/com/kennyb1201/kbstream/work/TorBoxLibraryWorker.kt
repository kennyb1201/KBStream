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
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudStore
import com.kennyb1201.kbstream.data.debrid.TorBoxLibrarySync
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteIdentity
import com.kennyb1201.kbstream.data.settings.AppPreferences
import androidx.work.Data
import java.util.concurrent.TimeUnit
import com.kennyb1201.kbstream.data.debrid.TorBoxRedaction
import kotlinx.coroutines.CancellationException

/**
 * Periodic "new TorBox cloud files → Library" round (see [TorBoxLibrarySync]).
 *
 * Only armed while the "Add TorBox Cloud to Library" toggle is on AND a TorBox
 * API key is set, so a device with neither never wakes for it. A round is
 * cheap once caught up: [com.kennyb1201.kbstream.data.debrid.TorBoxCloudStore]
 * means only torrents new since the last round cost a TMDB lookup.
 */
class TorBoxLibraryWorker(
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
            val inputProfile = inputData.getString(KEY_PROFILE_ID)
            val inputFingerprint = inputData.getString(KEY_KEY_FINGERPRINT)
            val identity = if (inputProfile != null && inputFingerprint != null) {
                TorBoxWriteIdentity(inputProfile, inputFingerprint)
            } else {
                null
            }
            val report = TorBoxLibrarySync.sync(applicationContext, identity)
            // Round cap continuation: the next batch runs immediately, carrying
            // the same pinned identity (or the live session's identity for a
            // periodic round), so a large account finishes without a Resync and
            // an interrupted round resumes where it stopped.
            val continuationIdentity =
                identity ?: TorBoxWriteIdentity.captureLive(applicationContext)
            if (continuationIdentity != null && report.remaining > 0 &&
                report.failure == "round-cap" && report.outcome == TorBoxLibrarySync.Outcome.COMPLETED
            ) {
                enqueueOneShot(applicationContext, continuationIdentity)
            }
            Result.success()
        } catch (e: CancellationException) {
            // The sync itself files the partial report before rethrowing.
            throw e
        } catch (e: Exception) {
            // A failed round is not worth a retry storm (the next periodic run
            // covers it), but it is worth a log line. H2: scrub links/hashes
            // and log only the error class; no exception message or trace.
            Log.e(TAG, "TorBox library sync failed: ${e.javaClass.simpleName} ${TorBoxRedaction.scrub(e.message)}")
            Result.success()
        }
    }

    companion object {
        private const val TAG = "TORBOX_LIBRARY_WORKER"

        /** Unique periodic work name (owned here so toggle and startup agree). */
        const val PERIODIC_WORK_NAME = "torbox_library_sync"

        private const val ONESHOT_WORK_NAME = "torbox_library_sync_now"
        private const val KEY_PROFILE_ID = "torbox_sync_profile_id"
        private const val KEY_KEY_FINGERPRINT = "torbox_sync_key_fingerprint"

        private fun enqueueOneShot(context: Context, identity: TorBoxWriteIdentity) {
            val data = Data.Builder()
                .putString(KEY_PROFILE_ID, identity.profileId)
                .putString(KEY_KEY_FINGERPRINT, identity.keyFingerprint)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONESHOT_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<TorBoxLibraryWorker>()
                    .setInputData(data)
                    .setConstraints(constraints())
                    .addTag(TAG)
                    .build()
            )
        }
        private const val INTERVAL_HOURS = 12L

        private fun constraints() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)
            .build()

        private fun periodicRequest() =
            PeriodicWorkRequestBuilder<TorBoxLibraryWorker>(
                INTERVAL_HOURS,
                TimeUnit.HOURS,
                4,
                TimeUnit.HOURS
            )
                .setBackoffCriteria(
                    BackoffPolicy.LINEAR,
                    WorkPolicies.PLAYER_DEFER_BACKOFF_MINUTES,
                    TimeUnit.MINUTES
                )
                .setConstraints(constraints())
                // Every request carries the tag, so turning the toggle off can
                // cancel the periodic round and any immediate one together.
                .addTag(TAG)
                .build()

        /**
         * Keeps the scheduled round in step with the toggle: on only when the
         * viewer enabled it AND a key is present. `runImmediate = true` is for
         * the settings toggle, so flipping it on produces rows without waiting
         * for the first periodic window.
         */
        /**
         * The Settings "Resync TorBox cloud" row's whole job: forget every mark
         * this device holds, then run a round now.
         *
         * Both panes call this rather than the two halves, so the TV and the
         * phone cannot end up clearing without firing (or firing without
         * clearing). REPLACE policy comes from [syncScheduleForPrefs], so
         * pressing it twice runs one round, not two racing ones.
         *
         * The clear is the point on a device that shows the field symptom: the
         * marks it holds were written by a build whose counting was wrong, and
         * only the one-time migration above is allowed to assume a mark is
         * trustworthy. It is also the escape for a parse-failure mark - if the
         * name parser learns a shape it refused, a Resync revisits that name.
         *
         * The ownership cleanup is re-armed in the same breath: its one-shot is
         * spent by the first round that ran with a live profile, however little
         * it removed, so without this the press could not reach the half of the
         * cure the viewer was pressing it for.
         */
        fun resyncNow(context: Context) {
            val store = TorBoxCloudStore(context)
            store.clearAllMarks()
            store.clearOwnershipRemediation()
            syncScheduleForPrefs(context, runImmediate = true)
        }

        fun syncScheduleForPrefs(context: Context, runImmediate: Boolean = false) {
            syncSchedule(
                context,
                enabled = AppPreferences.getTorboxLibrarySync(context) &&
                    AppPreferences.getTorboxApiKey(context).isNotBlank(),
                runImmediate = runImmediate
            )
        }

        /**
         * App-launch path: arm the periodic round, and enqueue an immediate one
         * only when the last recorded round is missing or older than the 12h
         * interval. Relaunching the app must not trigger a cloud scan when the
         * previous round is still fresh.
         */
        fun syncOnLaunch(context: Context) {
            val enabled = AppPreferences.getTorboxLibrarySync(context) &&
                AppPreferences.getTorboxApiKey(context).isNotBlank()
            val last = TorBoxCloudStore(context).lastRound()?.atMillis
            val stale = last == null ||
                System.currentTimeMillis() - last >= TimeUnit.HOURS.toMillis(INTERVAL_HOURS)
            syncSchedule(context, enabled = enabled, runImmediate = enabled && stale)
        }

        fun syncSchedule(context: Context, enabled: Boolean, runImmediate: Boolean = false) {
            val workManager = WorkManager.getInstance(context)
            if (!enabled) {
                workManager.cancelAllWorkByTag(TAG)
                return
            }
            workManager.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicRequest()
            )
            if (runImmediate) {
                // Batch A2: the worker input carries the identity captured at
                // enqueue time; a mismatch aborts cleanly in the round.
                val identity = TorBoxWriteIdentity.captureLive(context)
                val data = Data.Builder().apply {
                    if (identity != null) {
                        putString(KEY_PROFILE_ID, identity.profileId)
                        putString(KEY_KEY_FINGERPRINT, identity.keyFingerprint)
                    }
                }.build()
                workManager.enqueueUniqueWork(
                    ONESHOT_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<TorBoxLibraryWorker>()
                        .setInputData(data)
                        .setConstraints(constraints())
                        .addTag(TAG)
                        .build()
                )
            }
        }
    }
}
