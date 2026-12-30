package com.kennyb1201.kbstream.data.player

import android.content.Context
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * Batch E4: remembers that libmpv could not load on THIS install.
 *
 * Default ruling 7: a broken libmpv is auto-crossed to ExoPlayer once with an
 * honest notice, and the unavailable state is remembered both for this process
 * and in a device-store stamp keyed by the app version. An app update changes
 * the stamp's version, so the next launch re-probes libmpv instead of keeping
 * a dead engine barred forever.
 */
internal object MpvAvailability {

    /** Pure state check, pinned by JVM tests. */
    fun unavailable(failedVersion: Int?, currentVersion: Int, processFailed: Boolean = false): Boolean =
        processFailed || (failedVersion != null && failedVersion == currentVersion)

    /** True when the build still meets the engine's API floor and libmpv has not failed here. */
    fun isAvailable(context: Context? = null): Boolean {
        if (android.os.Build.VERSION.SDK_INT < PlayerEngine.MIN_SDK) return false
        if (processUnavailable) return false
        val app = context?.applicationContext ?: return true
        val failedVersion = AppPreferences.getMpvUnavailableVersion(app) ?: return true
        val currentVersion = BuildConfig.VERSION_CODE
        if (unavailable(failedVersion, currentVersion)) return false
        // App updated since the failure: re-probe and clear the old stamp.
        AppPreferences.clearMpvUnavailableVersion(app)
        return true
    }

    /** Records a native load/init failure: process-life plus a versioned device stamp. */
    fun recordUnavailable(context: Context?) {
        processUnavailable = true
        val app = context?.applicationContext ?: return
        AppPreferences.setMpvUnavailableVersion(app, BuildConfig.VERSION_CODE)
    }

    /** Records a successful initialize; clears any stamp left by an older version/failure. */
    fun recordAvailable(context: Context?) {
        val app = context?.applicationContext ?: return
        AppPreferences.clearMpvUnavailableVersion(app)
    }

    /** Test seam: clears the process-life half only. */
    internal fun resetProcessForTest() {
        processUnavailable = false
    }

    @Volatile
    private var processUnavailable = false
}
