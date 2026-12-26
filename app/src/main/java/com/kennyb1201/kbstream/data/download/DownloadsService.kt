package com.kennyb1201.kbstream.data.download

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.kennyb1201.kbstream.R

/**
 * The foreground service that does the downloading, and the only thing that
 * ever writes to [DownloadsManager]'s manager.
 *
 * Media3 owns this shape: the service is started by the `DownloadService.send*`
 * helpers the manager calls, it keeps the process alive while a transfer runs,
 * and it posts the progress notification. Its body is mostly plumbing - the
 * decisions live in the manager.
 *
 * The progress notification is built here rather than by media3's
 * `DownloadNotificationHelper`, because that helper's copy is "Downloading" with
 * no action: the foreground-service declaration asks Play for a video where the
 * download is named and can be cancelled from the notification, so this one
 * names the title and carries a Cancel that removes the running transfers.
 *
 * ## Why a television never sees this notification
 *
 * A TV has no Download action anywhere, so nothing there ever calls
 * `sendAddDownload`, so this service is never started and no notification is
 * ever posted. The manager refuses [DownloadsManager.enqueue] on the TV form
 * factor as well, which is the second lock on the same door: an accidental call
 * site cannot produce the P0 regression the spec names (§8) even though it
 * would still have to get past `FormFactor` to do it.
 *
 * There is deliberately no [Scheduler]. A scheduler exists to re-arm the service
 * after a reboot through a JobScheduler/WorkManager job; this app already
 * resumes what is unfinished on every launch
 * ([DownloadsManager.start], called from MainApplication on a phone), and its
 * own background-work conventions live in `work/`. Adding a second scheduling
 * mechanism to re-post a notification after a reboot would be a new subsystem
 * for a case the launch path already covers.
 */
class DownloadsService : DownloadService(
    FOREGROUND_NOTIFICATION_ID,
    // The default update interval: media3 throttles progress notifications to
    // this, so a fast transfer does not re-post once per byte.
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    NOTIFICATION_CHANNEL_ID,
    R.string.downloads_channel_name,
    R.string.downloads_channel_description
) {

    override fun onCreate() {
        // Batch D4: ensure-failure degrades to a painted error, never the old
        // error() crash path. Stop before super.onCreate(), which dereferences
        // the non-null getDownloadManager() and would otherwise build the
        // foreground notification around an unavailable cache.
        if (DownloadsManager.ensure(this) == null) {
            Log.w(TAG, "download storage unavailable; downloads service stopped")
            stopSelf()
            return
        }
        super.onCreate()
    }

    override fun getDownloadManager(): DownloadManager =
        DownloadsManager.ensure(this) ?: DownloadsManager.idleManager(this)

    /** No scheduler, see the class comment. */
    override fun getScheduler(): Scheduler? = null

    /**
     * The progress notification.
     *
     * `notMetRequirements` is what turns "Queued" into the honest reason why -
     * with the Wi-Fi-only rule in force, a download waiting for an unmetered
     * network says so instead of looking stalled.
     *
     * No content intent: a download's destination is the Downloads screen, which
     * is reached from Settings, and a notification that deep-links into a screen
     * this app cannot name from a service would be a second navigation path to
     * keep in step. Recorded here as the deliberate gap rather than as an
     * oversight.
     */
    override fun getForegroundNotification(
        downloads: List<Download>,
        notMetRequirements: Int
    ): Notification {
        // Media3's own progress notification says "Downloading" and nothing
        // else: no title, no way to stop it. A reviewer watching the declaration
        // video has to see the download named and cancelled from the
        // notification, so the title line names the first running download and
        // the action removes everything this service is doing (the screen's own
        // rows offer per-download control).
        val running = downloads.filter {
            it.state == Download.STATE_DOWNLOADING ||
                it.state == Download.STATE_RESTARTING ||
                it.state == Download.STATE_QUEUED
        }
        val owned = running.map { download ->
            val id = download.request.id
            id to DownloadsStore.locate(this, id)?.profileId
        }
        val firstId = running.firstOrNull()?.request?.id
        val firstLocated = firstId?.let { id -> DownloadsStore.locate(this, id) }
        val activeId = com.kennyb1201.kbstream.data.sync.ProfileStorage
            .activeProfileId(this)
        val activeProfile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
            ?: activeId?.let {
                com.kennyb1201.kbstream.data.sync.ProfileManager.profileFor(this, it)
            }
        // The one visibility gate decides whether the title may be painted:
        // a record above the active kids ceiling or owned by another profile
        // stays generic, exactly like the list and badge hide it (B4).
        val activeKidsCeiling = activeProfile?.kidsMaxAge
            ?: kidsCeilingForProfile(this, activeId)
        val activeIsKids = activeKidsCeiling != null
        val firstTitle = firstLocated?.let { located ->
            located.record.takeIf { record ->
                DownloadAccess.visibleForOwner(
                    record,
                    located.profileId,
                    activeId,
                    activeKidsCeiling
                )
            }?.title
        }
        val title = DownloadNotificationPolicy.title(
            runningCount = running.size,
            firstTitle = firstTitle,
            owningProfileId = firstLocated?.profileId,
            activeProfileId = activeId,
            activeProfileIsKids = activeIsKids
        )
        val percent = running.mapNotNull { it.percentDownloaded.takeIf { p -> p >= 0f } }
            .average()
            .takeIf { percent -> running.isNotEmpty() && percent.isFinite() && percent >= 0.0 }
            ?.toInt()
        val text = when {
            notMetRequirements != 0 -> WAITING_FOR_WIFI
            percent != null -> "$percent%"
            else -> "Starting…"
        }
        // Cancel is scoped to the notification's own owning profile: one
        // notification never deletes another profile's running downloads.
        val notificationOwner = owned.firstNotNullOfOrNull { it.second }
        val cancelIds = if (notificationOwner != null) {
            owned.filter { it.second == notificationOwner }.map { it.first }
        } else {
            owned.map { it.first }
        }
        val cancel = PendingIntent.getService(
            this,
            CANCEL_REQUEST_CODE,
            Intent(this, DownloadsService::class.java)
                .setAction(ACTION_CANCEL_ALL)
                .putExtra(EXTRA_CANCEL_PROFILE_ID, notificationOwner)
                .putExtra(EXTRA_CANCEL_DOWNLOAD_IDS, cancelIds.toTypedArray()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "Cancel", cancel)
            .build()
    }

    /**
     * The notification's Cancel action, and the only intent this service reads
     * itself.
     *
     * Cancel means cancel: every running transfer is removed with its partial
     * bytes, exactly as deleting a row on the Downloads screen does. Media3's
     * pause is a different thing and stays on the screen's own buttons.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (DownloadsManager.ensure(this) == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CANCEL_ALL) {
            val manager = runCatching { getDownloadManager() }.getOrNull()
            val owningProfile = intent.getStringExtra(EXTRA_CANCEL_PROFILE_ID)
            val scopedIds = intent.getStringArrayExtra(EXTRA_CANCEL_DOWNLOAD_IDS)?.toSet()
            val current = runCatching { manager?.currentDownloads.orEmpty() }
                .getOrDefault(emptyList())
            val running = if (scopedIds != null) {
                current.filter { it.request.id in scopedIds }
            } else {
                // An older pending intent carries no scope. Never fall back to
                // "every profile": only ids whose owning store is the named
                // profile may be removed.
                current.filter { download ->
                    owningProfile != null &&
                        DownloadsStore.locate(this, download.request.id)?.profileId == owningProfile
                }
            }
            running.forEach { download ->
                runCatching {
                    DownloadService.sendRemoveDownload(
                        this,
                        DownloadsService::class.java,
                        download.request.id,
                        false
                    )
                }.onFailure { Log.w(TAG, "cancel ${download.request.id} failed: ${it.message}") }
                DownloadsManager.purgeCancelledNotificationRecord(
                    this,
                    download.request.id,
                    owningProfile
                )
            }
            Log.i(TAG, "notification cancel removed ${running.size} downloads")
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /**
     * Android 15 and later: the `dataSync` budget ran out.
     *
     * The platform gives this service six hours of foreground time per 24 and
     * then calls this method, with a few seconds to leave the foreground before
     * it kills the process. Media3's own answer is `stopSelf()`; stopping alone
     * would leave every transfer looking like a plain pause with no reason, so
     * this pauses each one with [DownloadBudget.STOP_REASON] and the plain-words
     * reason first, says what happened in a notification, and then lets media3
     * stop (its `stopSelf()`), which removes the progress notification.
     *
     * A 4 GB download on a slow link is the field case: it must come back
     * resumable, not as a failure and not as a restart loop (see
     * [DownloadBudget.mayAutoResume]).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "platform background budget exhausted; pausing transfers")
        runCatching { DownloadsManager.onPlatformBudgetExhausted(this) }
            .onFailure { Log.w(TAG, "budget pause failed: ${it.message}") }
        postBudgetNotice()
        super.onTimeout(startId, fgsType)
    }

    /**
     * The one-time notice that the day's background time is spent.
     *
     * Plain, not a progress notification: the transfers are stopped, and the
     * sentence says what to do about it. Silent permission failure is fine - a
     * phone that refused notifications still shows the reason on the download
     * row itself.
     */
    private fun postBudgetNotice() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Downloads paused")
                .setContentText(DownloadBudget.REASON)
                .setStyle(NotificationCompat.BigTextStyle().bigText(DownloadBudget.REASON))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(this).notify(BUDGET_NOTIFICATION_ID, notification)
        }.onFailure { Log.w(TAG, "budget notice failed: ${it.message}") }
    }

    companion object {

        private const val TAG = "DOWNLOADS"

        /** The notification's Cancel action: removes this notification's own downloads. */
        private const val ACTION_CANCEL_ALL =
            "com.kennyb1201.kbstream.action.CANCEL_ALL_DOWNLOADS"

        private const val WAITING_FOR_WIFI = "Waiting for Wi-Fi"

        private const val CANCEL_REQUEST_CODE = 4302
        private const val EXTRA_CANCEL_PROFILE_ID = "cancel_profile_id"
        private const val EXTRA_CANCEL_DOWNLOAD_IDS = "cancel_download_ids"

        /**
         * The budget notice's own id, beside the progress notification's so the
         * two never replace each other.
         */
        const val BUDGET_NOTIFICATION_ID = 4301

        /**
         * The notification's own id. Above the app's other notification ids
         * (NotificationCenter's reminder ids are derived from rule hashes) so a
         * download's progress cannot collide with an alert and replace it.
         */
        const val FOREGROUND_NOTIFICATION_ID = 4300

        /** One channel for downloads, beside NotificationCenter's three. */
        const val NOTIFICATION_CHANNEL_ID = "downloads"
    }
}

/**
 * Pure notification-title policy for A5: a single running title is named only
 * while the active profile is the owning profile and is not a kids profile.
 * Multiple running downloads are counted, never titled; a single download whose
 * title must stay private is generic "Downloading".
 */
internal object DownloadNotificationPolicy {
    fun title(
        runningCount: Int,
        firstTitle: String?,
        owningProfileId: String?,
        activeProfileId: String?,
        activeProfileIsKids: Boolean
    ): String = when {
        runningCount > 1 -> "Downloading $runningCount items"
        runningCount == 1 &&
            firstTitle != null &&
            owningProfileId == activeProfileId &&
            !activeProfileIsKids -> "Downloading $firstTitle"
        runningCount == 1 -> "Downloading"
        else -> "Downloads"
    }
}
