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
import com.kennyb1201.kbstream.data.notifications.AirReminderStore
import com.kennyb1201.kbstream.data.notifications.NewEpisodeChecker
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * Periodic "has a new episode aired?" round (see [NewEpisodeChecker]).
 *
 * Separate from [SimklSyncWorker] on purpose: the check needs no Simkl
 * account, only the shows the profile watches, so it keeps working for users
 * who never connected a tracker.
 */
class NewEpisodeWorker(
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
            NewEpisodeChecker(applicationContext).run()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "new episode check failed: ${e.message}", e)
            Result.success()
        }
    }

    companion object {
        private const val TAG = "NEW_EPISODE_WORKER"

        /** Unique periodic work name (owned here so the toggle and startup agree). */
        const val PERIODIC_WORK_NAME = "new_episode_periodic_check"

        private const val ONESHOT_WORK_NAME = "new_episode_immediate_check"
        private const val INTERVAL_HOURS = 12L

        private fun constraints() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        private fun periodicRequest() =
            PeriodicWorkRequestBuilder<NewEpisodeWorker>(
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
                // Every request carries the tag, so disabling the toggle can
                // cancel the periodic round and any immediate one together.
                .addTag(TAG)
                .build()

        /**
         * Keeps scheduled work in step with the user's "New Episode
         * Notifications" toggle — the pref alone isn't enough, or a disabled
         * device would still wake twice a day just to bail out.
         *
         * Pass `runImmediate = true` only from the settings toggle: startup
         * arms the periodic round alone, so launching the app never spends a
         * TMDB request per followed show.
         */
        /**
         * Arms the round from the current prefs: the global new-episode toggle
         * OR at least one flagged air reminder. Both kinds of follow are served
         * by the same round (see [NewEpisodeChecker]), so the work must stay
         * armed while either is present — keying only off the toggle would leave
         * a viewer who flagged a show, but muted "new episode" alerts, with no
         * scheduled check at all.
         */
        fun syncScheduleForPrefs(context: Context, runImmediate: Boolean = false) {
            val profiles = runCatching {
                com.kennyb1201.kbstream.data.sync.ProfileManager.profileIds(context)
            }.getOrDefault(emptyList())
            val anyProfileToggle = profiles.any { profileId ->
                AppPreferences.getNewEpisodeNotificationsForProfile(context, profileId)
            }
            syncSchedule(
                context,
                enabled = AppPreferences.getNewEpisodeNotifications(context) ||
                    anyProfileToggle ||
                    AirReminderStore.hasAny(context),
                runImmediate = runImmediate
            )
        }

        fun syncSchedule(
            context: Context,
            enabled: Boolean,
            runImmediate: Boolean = false
        ) {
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
                workManager.enqueueUniqueWork(
                    ONESHOT_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<NewEpisodeWorker>()
                        .setConstraints(constraints())
                        .addTag(TAG)
                        .build()
                )
            }
        }
    }
}
