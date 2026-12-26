package com.kennyb1201.kbstream.data.download

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Where downloaded bytes live on this phone (Batch D4).
 *
 * The old code chose external/filesDir on every call, so an unmounted SD card
 * at launch silently moved the cache to an empty internal directory and every
 * download looked missing. The choice is now persisted and only ever changes
 * when there is no saved choice yet; an unavailable saved location is reported
 * as [Resolution.Unavailable] so rows paint storage-unavailable and recover
 * when the same files return.
 */
object DownloadsFiles {

    private const val TAG = "DOWNLOADS"

    internal const val STORAGE_PREFS = "kbstream_download_storage"
    internal const val KEY_LOCATION = "location"
    private const val DIR_NAME = "downloads"
    private const val LOCATION_EXTERNAL = "external"
    private const val LOCATION_INTERNAL = "internal"

    enum class Location { EXTERNAL, INTERNAL }

    sealed interface Resolution {
        data class Available(
            val location: Location,
            val directory: File
        ) : Resolution

        data class Unavailable(
            val location: Location,
            /** The directory the location would use if its volume is mounted now. */
            val directory: File?
        ) : Resolution
    }

    /**
     * Saved location first. A fresh install prefers internal bytes left by an
     * old external-unavailable fallback, then external bytes, then external if
     * its volume exists, else internal. This is the legitimate-location
     * migration/dual-read rule: existing bytes are always preferred over an
     * empty new directory.
     */
    fun resolve(context: Context): Resolution {
        val app = context.applicationContext
        val externalBase = runCatching { app.getExternalFilesDir(null) }.getOrNull()
        val externalDir = externalBase?.let { File(it, DIR_NAME) }
        val internalDir = File(app.filesDir, DIR_NAME)

        val saved = readSavedLocation(app)
        if (saved != null) {
            return when (saved) {
                Location.EXTERNAL -> {
                    if (externalBase != null && externalDir != null &&
                        externalDir.isDirectory && externalDir.canWrite()
                    ) {
                        Resolution.Available(Location.EXTERNAL, externalDir)
                    } else {
                        Resolution.Unavailable(Location.EXTERNAL, externalDir)
                    }
                }
                Location.INTERNAL -> {
                    if (internalDir.isDirectory && internalDir.canWrite()) {
                        Resolution.Available(Location.INTERNAL, internalDir)
                    } else {
                        Resolution.Unavailable(Location.INTERNAL, internalDir)
                    }
                }
            }
        }

        val chosen = chooseInitialLocation(
            externalDir = externalDir,
            internalDir = internalDir,
            externalBaseAvailable = externalBase != null
        )
        val directory = if (chosen == Location.EXTERNAL) externalDir else internalDir
        val usable = ensureDirectory(directory)
        if (usable == null) {
            return Resolution.Unavailable(chosen, directory)
        }
        saveLocation(app, chosen)
        return Resolution.Available(chosen, usable)
    }

    internal fun chooseInitialLocation(
        externalDir: File?,
        internalDir: File,
        externalBaseAvailable: Boolean
    ): Location = when {
        hasContent(internalDir) -> Location.INTERNAL
        hasContent(externalDir) -> Location.EXTERNAL
        externalBaseAvailable -> Location.EXTERNAL
        else -> Location.INTERNAL
    }

    internal fun hasContent(dir: File?): Boolean {
        if (dir == null || !dir.isDirectory) return false
        return runCatching { dir.listFiles()?.isNotEmpty() == true }.getOrDefault(false)
    }

    /** The usable chosen directory, or null while storage is unavailable. */
    fun directory(context: Context): File? =
        (resolve(context) as? Resolution.Available)?.directory

    fun isAvailable(context: Context): Boolean = resolve(context) is Resolution.Available

    internal fun readSavedLocation(context: Context): Location? {
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(STORAGE_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LOCATION, null)
        }.getOrNull() ?: return null
        return when (raw) {
            LOCATION_EXTERNAL -> Location.EXTERNAL
            LOCATION_INTERNAL -> Location.INTERNAL
            else -> null
        }
    }

    private fun saveLocation(context: Context, location: Location) {
        val raw = if (location == Location.EXTERNAL) LOCATION_EXTERNAL else LOCATION_INTERNAL
        val ok = runCatching {
            context.applicationContext
                .getSharedPreferences(STORAGE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LOCATION, raw)
                .commit()
        }.getOrDefault(false)
        if (!ok) Log.w(TAG, "download storage choice not persisted")
    }

    private fun ensureDirectory(dir: File?): File? {
        if (dir == null) return null
        return runCatching {
            if (dir.isDirectory) dir
            else if (dir.mkdirs()) dir
            else null
        }.getOrNull()?.takeIf { it.isDirectory && it.canWrite() }
    }
}
