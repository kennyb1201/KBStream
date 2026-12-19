package com.kennyb1201.kbstream.data.tv

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.util.Log
import com.kennyb1201.kbstream.MainActivity
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Publishes KBStream's in-progress titles to the Android TV "Watch Next"
 * channel, which launchers surface as "Continue watching". The system-side
 * table is writable by any app — no manifest provider, permission, or
 * Google approval needed.
 *
 * One program per parent show/movie (the most recently active one) is kept,
 * mirroring the in-app Continue Watching rail. Each program is keyed by the
 * watch-history row id through COLUMN_INTERNAL_PROVIDER_ID, and the mapping
 * of historyId -> launcher row id is cached in SharedPreferences so updates
 * and removals can target the exact row without re-querying the provider.
 *
 * Every write is a no-op below API 26, where the Watch Next table does not
 * exist.
 *
 * Not every TV provider lets a third-party app write here. The TCL/Realtek
 * box this was debugged on refuses the insert outright — "requires
 * com.android.providers.tv.permission.WRITE_EPG_DATA, or grantUriPermission()"
 * — which the manifest now declares (see AndroidManifest), but a provider that
 * treats it as privileged will never grant it. Since the answer cannot change
 * within a session, the first denial disables publishing for the process
 * instead of failing the same write on every sync.
 */
object TvLauncherPublisher {

    private const val TAG = "TV_LAUNCHER"

    // Extras on the deep-link intent that launcher cards launch into
    // MainActivity.
    const val EXTRA_TYPE = "tv_watch_next_type"
    const val EXTRA_ID = "tv_watch_next_id"

    // Don't clutter the launcher rail with barely-started playback.
    private const val MIN_PUBLISH_POSITION_MS = 30_000L

    private const val PREFS = "kbstream_tv_launcher"
    private const val KEY_ROWS = "watch_next_rows_json"
    private const val KEY_FINGERPRINTS = "watch_next_fingerprints_json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val mutex = Mutex()

    /**
     * Set when the platform refuses a Watch Next write. Process-wide and
     * never cleared: a permission denial is a property of the device, so
     * every later sync in this session would repeat the identical failing
     * call (and its error log) for nothing.
     */
    @Volatile
    private var writesDenied = false

    /**
     * Whether the platform reports a permission/provider denial. The provider
     * throws SecurityException with the permission name; some TV providers
     * instead wrap it, so the message is checked too.
     *
     * Internal so the rule can be tested: a false positive here silently
     * disables the launcher's Continue watching rail for the whole session,
     * and a false negative re-attempts a write the device will always refuse.
     */
    internal fun isWriteDenial(e: Throwable): Boolean {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is SecurityException) return true
            if (cause.message?.contains("Permission Denial") == true) return true
            cause = cause.cause
        }
        return false
    }

    /**
     * Full reconciliation: reads every resume row and rebuilds the launcher
     * Watch Next rows to match (one program per parent, most recently active
     * one). Cheap (a handful of rows) and self-healing — finished or removed
     * titles disappear, and stale rows from previous sessions are dropped.
     */
    fun sync(
        context: Context,
        entries: List<WatchHistoryEntity>
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (writesDenied) return
        scope.launch {
            mutex.withLock {
                if (writesDenied) return@withLock
                runCatching {
                    syncLocked(context, entries)
                }.onFailure { e ->
                    if (isWriteDenial(e)) {
                        noteWriteDenied(e)
                    } else {
                        Log.e(TAG, "Watch Next sync failed: ${e.message}")
                    }
                }
            }
        }
    }

    /**
     * Records the first refusal and says exactly why nothing else will be
     * published this session. Without this the log carried four identical
     * permission failures per sync and no hint that the TV, not the app, was
     * refusing.
     */
    private fun noteWriteDenied(e: Throwable) {
        if (writesDenied) return
        writesDenied = true
        Log.w(
            TAG,
            "Watch Next writes denied by this TV's provider " +
                "(${e.message}) — launcher Continue watching disabled"
        )
    }

    /** Removes every Watch Next row this app published. */
    fun clear(context: Context) {
        sync(context, emptyList())
    }

    private fun syncLocked(
        context: Context,
        entries: List<WatchHistoryEntity>
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val resolver = context.contentResolver
        val prefs = Prefs.file(context, PREFS)
        val appContext = context.applicationContext

        // One program per parent — the most recently touched in-progress row,
        // matching the in-app Continue Watching rail query.
        val candidates = entries
            .filter { !it.isCompleted && it.positionMs >= MIN_PUBLISH_POSITION_MS }
            .sortedByDescending { it.updatedAt }
            .distinctBy { it.parentId }

        // 1. Upsert the current set FIRST, then prune what is no longer wanted.
        //
        // The order is deliberate. Deleting every row before inserting any (the
        // previous order) meant a process death - or a kill while backgrounded -
        // between the two steps left the launcher's Continue watching rail
        // EMPTY until the next sync. Writing the wanted rows first makes the
        // worst case a stale row that survives one sync, never an empty rail.
        val old = parseRows(prefs.getString(KEY_ROWS, null))
        val oldFingerprints = parseRows(prefs.getString(KEY_FINGERPRINTS, null))
        val next = JSONObject()
        val nextFingerprints = JSONObject()
        val wantedIds = candidates.mapTo(mutableSetOf()) { it.id }
        candidates.forEach { entry ->
            val existingRowId = old[entry.id]
            val values = entry.toWatchNextValues(appContext)
            val fingerprint = values.toString()
            if (existingRowId != null) {
                // Refresh in place: keeping the row id keeps the launcher card
                // itself (its position, and the deep link baked into it) stable
                // across the many position updates one episode produces.
                next.put(entry.id, existingRowId)
                nextFingerprints.put(entry.id, fingerprint)
                if (oldFingerprints[entry.id] == fingerprint) return@forEach
                val updated = runCatching {
                    resolver.update(
                        Uri.withAppendedPath(
                            TvContract.WatchNextPrograms.CONTENT_URI,
                            existingRowId
                        ),
                        values,
                        null,
                        null
                    )
                }.onFailure { e ->
                    nextFingerprints.remove(entry.id)
                    if (isWriteDenial(e)) {
                        noteWriteDenied(e)
                    } else {
                        Log.e(TAG, "Watch Next update failed for ${entry.id}: ${e.message}")
                    }
                }
                if (updated.getOrDefault(0) <= 0) nextFingerprints.remove(entry.id)
            } else {
                runCatching {
                    val uri = resolver.insert(
                        TvContract.WatchNextPrograms.CONTENT_URI,
                        values
                    )
                    if (uri != null) {
                        next.put(entry.id, uri.lastPathSegment)
                        nextFingerprints.put(entry.id, fingerprint)
                    }
                }.onFailure { e ->
                    if (isWriteDenial(e)) {
                        noteWriteDenied(e)
                    } else {
                        Log.e(TAG, "Watch Next insert failed for ${entry.id}: ${e.message}")
                    }
                }
            }
        }

        // 2. Prune only the rows whose history row is gone (a finished or
        // removed title), leaving every wanted row in place.
        old.forEach { (historyId, rowId) ->
            if (historyId in wantedIds) return@forEach
            runCatching {
                resolver.delete(
                    Uri.withAppendedPath(
                        TvContract.WatchNextPrograms.CONTENT_URI,
                        rowId.toString()
                    ),
                    null,
                    null
                )
            }
        }

        prefs.edit()
            .putString(KEY_ROWS, next.toString())
            .putString(KEY_FINGERPRINTS, nextFingerprints.toString())
            .apply()
    }

    private fun WatchHistoryEntity.toWatchNextValues(
        context: Context
    ): ContentValues {
        val isSeries = type == "series" || type == "show" || type == "tv"

        // A history row a source wrote as 0 is "no episode", not episode zero
        // (see EpisodeNumbering). This row is the launcher's own "Continue
        // watching" card, and the number goes into the card as the episode
        // display number, so a raw 0 published a real-looking episode 0 titled
        // with the show's name - the launcher rail saying what the in-app one
        // no longer does. Published without it, the same row reads as the
        // show's own continue card, which is the truthful thing to say.
        val namedEpisode = namedEpisodeNumber(episode)

        return ContentValues().apply {
            put(
                TvContract.WatchNextPrograms.COLUMN_TYPE,
                if (season != null && namedEpisode != null) {
                    TvContract.WatchNextPrograms.TYPE_TV_EPISODE
                } else if (isSeries) {
                    TvContract.WatchNextPrograms.TYPE_TV_SERIES
                } else {
                    TvContract.WatchNextPrograms.TYPE_MOVIE
                }
            )
            put(
                TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
                TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
            )
            put(
                TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
                updatedAt
            )
            put(
                TvContract.WatchNextPrograms.COLUMN_TITLE,
                episodeTitle?.takeIf { it.isNotBlank() } ?: name
            )
            put(
                TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION,
                buildString {
                    append(name)
                    if (season != null && namedEpisode != null) {
                        append(" · S")
                        append(season)
                        append("E")
                        append(namedEpisode)
                    }
                }
            )
            poster?.takeIf { it.isNotBlank() }?.let {
                put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, it)
            }
            put(
                TvContract.WatchNextPrograms.COLUMN_INTENT_URI,
                deepLinkIntent(context).toUri(Intent.URI_INTENT_SCHEME)
            )
            put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, id)
            season?.let {
                put(TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, it.toString())
            }
            namedEpisode?.let {
                put(TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, it.toString())
            }
        }
    }

    private fun WatchHistoryEntity.deepLinkIntent(
        context: Context
    ): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_TYPE, type)
        putExtra(EXTRA_ID, parentId)
    }

    private fun parseRows(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatchingCancellable {
            val obj = JSONObject(json)
            val result = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                result[key] = obj.getString(key)
            }
            result
        }.getOrDefault(emptyMap())
    }
}