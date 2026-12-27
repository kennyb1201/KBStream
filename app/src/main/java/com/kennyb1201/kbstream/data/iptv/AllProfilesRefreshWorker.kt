package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kennyb1201.kbstream.data.reporting.ProcessStartTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.coroutines.CancellationException

/**
 * Batch H1/H2: background refresh for EVERY profile, not only the active one.
 *
 * Playlists are refreshed conditionally (ETag / Last-Modified) for every
 * profile so a signed stream URL heals in the background without the Guide
 * being opened. Guide sources of non-active profiles are refreshed through the
 * same importer and stamps into their own database/prefs, so a kids profile
 * left on screen overnight never starves the adult profile's guide.
 *
 * The active profile's guide stays with [EpgRefreshWorker] (its full
 * resume/stop/catch-up pipeline); this worker does not duplicate that pass.
 */
class AllProfilesRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        ProcessStartTrace.noteWorkerWake(applicationContext, "AllProfilesRefreshWorker")
        val context = applicationContext
        val active = ProfileStorage.activeProfileId(context)
        val ids = ProfileManager.profileIds(context)
        if (ids.isEmpty()) {
            Result.success()
        } else {
            var failed = 0
            ids.forEach { profileId ->
                runCatchingCancellable {
                    ProfileRefreshSupport.refreshPlaylists(context, profileId)
                }.onSuccess { outcome ->
                    failed += outcome.playlistsFailed
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    failed++
                    Log.w(TAG, "PLAYLIST pass failed reason=${error.javaClass.simpleName}")
                }
                if (profileId != active) {
                    runCatchingCancellable {
                        ProfileRefreshSupport.refreshGuides(context, profileId)
                    }.onSuccess { outcome ->
                        failed += outcome.guidesFailed
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        failed++
                        Log.w(TAG, "GUIDE pass failed reason=${error.javaClass.simpleName}")
                    }
                }
            }
            if (failed > 0) Result.retry() else Result.success()
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    }

    private companion object {
        const val TAG = "AllProfilesRefresh"
    }
}
