package com.kennyb1201.kbstream.data.anime

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * Last progress value this profile wrote per anime entry id (spec 2026-12-16,
 * F2). Normal progress writes are max(high-water, incoming), so an out-of-order
 * playback report can never regress a tracker entry; an explicit unmark is the
 * one path allowed to lower it and overwrites the high-water mark.
 */
internal object AnimeProgressHighWater {

    private const val PREFS_NAME = "kbstream_anime_progress_hw"

    fun last(context: Context, key: String): Int =
        prefs(context)?.getInt(key, 0) ?: 0

    fun record(context: Context, key: String, progress: Int) {
        prefs(context)?.edit()?.putInt(key, progress.coerceAtLeast(0))?.apply()
    }

    private fun prefs(context: Context) =
        runCatching {
            val app = context.applicationContext
            Prefs.file(app, ProfileStorage.prefsName(app, PREFS_NAME))
        }.getOrNull()
}
