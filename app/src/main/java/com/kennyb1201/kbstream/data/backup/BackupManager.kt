package com.kennyb1201.kbstream.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.looksLikeMarkedWatchedRow
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Export/import of everything that makes a reinstall painful: player
 * settings, installed add-ons, watched overrides, watch history, and the
 * watched-status cache. Simkl credentials are intentionally NOT included —
 * the user reconnects the account after restoring.
 *
 * Export/import operate on SAF URIs (storage-access-framework pickers) so
 * the user chooses where the file lives — USB drive, cloud, downloads.
 *
 * Both entry points hop to [Dispatchers.IO]: they read whole Room tables,
 * serialize them, and touch a SAF stream, none of which may run on the
 * caller's thread. The Settings screen launches them from its composition
 * scope, whose dispatcher is Main, so without the hop a large library
 * dropped frames and could ANR.
 */
object BackupManager {

    private const val APP_TAG = "kbstream"
    private const val BACKUP_VERSION = 1

    /**
     * Characters this importer will read from a chosen file (m26).
     *
     * A real backup - even a very large history - is a few MB; 64 million
     * characters is an order of magnitude of headroom and still refuses the
     * mislabeled video file that used to be read whole into a 192 MB heap.
     */
    private const val MAX_BACKUP_CHARS = 64 * 1024 * 1024

    private const val PLAYER_PREFS = "kbstream_player_prefs"
    private const val ADDON_PREFS = "kbstream_addons"
    private const val WATCHED_OVERRIDES_PREFS = "kbstream_watched_overrides"

    /**
     * Backups are per-profile artifacts: every prefs path resolves through
     * ProfileStorage, so with an active profile the export contains that
     * profile's data and the import writes into that profile's stores. With
     * no profiles these resolve to the legacy/global names unchanged.
     */
    private fun scopedPrefs(context: Context, baseName: String) =
        Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(context, baseName))

    /** The document this class exports, and the two counts its summary reads. */
    data class Document(val text: String, val titles: Int, val markers: Int)

    /** Serializes current state and writes it to [uri]. Returns a summary. */
    suspend fun export(context: Context, uri: Uri): String =
        withContext(Dispatchers.IO) { exportBlocking(context, uri) }

    /**
     * The same document [export] writes, in memory (spec 2026-12-08, QR setup).
     *
     * The device-to-device transfer is a TRANSPORT, not a second backup
     * format: it seals exactly what the file holds, so a restored setup is the
     * same restore either way and an old backup file can still be read. Kept
     * here rather than duplicated in the setup package for that reason - one
     * serializer, two ways of moving its bytes.
     */
    suspend fun exportJson(context: Context): String =
        withContext(Dispatchers.IO) { exportDocument(context).text }

    private suspend fun exportBlocking(context: Context, uri: Uri): String {
        val document = exportDocument(context)
        val bytes = document.text.toByteArray(Charsets.UTF_8)
        val stream = context.contentResolver.openOutputStream(uri)
            ?: error("Could not open the chosen file for writing")
        stream.use { it.write(bytes) }

        return "Backup saved — " +
            "${document.titles} title${if (document.titles == 1) "" else "s"}, " +
            "${document.markers} watched marker${if (document.markers == 1) "" else "s"}"
    }

    private suspend fun exportDocument(context: Context): Document {
        val db = WatchHistoryDatabase.getInstanceScoped(context)
        // getAllRows(): completions are stored with positionMs = 0, so the
        // launcher-shaped getAll() left every finished title out of the
        // archive - and a restore (clear-all + import) therefore deleted the
        // history it was supposed to carry over.
        val history = db.watchHistoryDao().getAllRows()
        val watched = db.watchedStatusDao().getAll()

        val json = JSONObject().apply {
            put("app", APP_TAG)
            put("version", BACKUP_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("prefs", JSONObject().apply {
                put("player", JSONObject().apply {
                    scopedPrefs(context, PLAYER_PREFS)
                        .all.forEach { (key, value) ->
                            put(key, value)
                        }
                })
                put("addons", scopedPrefs(context, ADDON_PREFS)
                    .getString("installed_addons_json", null))
                put("watchedOverrides", JSONArray().apply {
                    scopedPrefs(context, WATCHED_OVERRIDES_PREFS)
                        .getStringSet("watched_overrides", emptySet())
                        .orEmpty()
                        .forEach { put(it) }
                })
            })
            put("watchHistory", JSONArray().apply {
                history.forEach { put(it.toJson()) }
            })
            put("watchedStatus", JSONArray().apply {
                watched.forEach { put(it.toJson()) }
            })
        }

        return Document(json.toString(), history.size, watched.size)
    }

    /** Reads [uri], validates it, and replaces local state with its contents. */
    suspend fun import(context: Context, uri: Uri): String =
        withContext(Dispatchers.IO) { importBlocking(context, uri) }

    private suspend fun importBlocking(context: Context, uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("Could not open the chosen file")
        // m26: read bounded. readText() materialized whatever the picker
        // returned - a mislabeled multi-GB file was fully in memory on a device
        // class with a 192 MB heap, before any parsing. The cap is far above a
        // real backup (a 50k-row history is a few MB) and is checked as the
        // bytes arrive, so the refusal happens before the allocation grows.
        val text = stream.bufferedReader().use { reader ->
            val buffer = CharArray(64 * 1024)
            val out = StringBuilder()
            var read = 0
            while (true) {
                val n = reader.read(buffer)
                if (n < 0) break
                read += n
                if (read > MAX_BACKUP_CHARS) {
                    error("That file is too large to be a KBStream backup and was not imported")
                }
                out.append(buffer, 0, n)
            }
            out.toString()
        }

        return importDocument(context, text)
    }

    /**
     * The import [import] performs, from a document already in memory.
     *
     * Same validation, same order, same single transaction as the file path:
     * the QR transfer hands its payload to this, so "it worked from a file" and
     * "it worked from a phone" cannot drift into two restores. Everything below
     * the read is the file importer's own body, moved, not rewritten.
     */
    suspend fun importJson(context: Context, text: String): String =
        withContext(Dispatchers.IO) { importDocument(context, text) }

    private suspend fun importDocument(context: Context, text: String): String {
        val json = runCatching { JSONObject(text) }
            .getOrElse { error("Not a valid backup file") }

        if (json.optString("app") != APP_TAG) {
            error("This file is not a KBStream backup")
        }

        // A file written by a NEWER app may carry fields and shapes this build
        // cannot read; refusing it is better than silently importing a partial
        // restore. A missing version is read as the current one (older exports
        // predate the field).
        val version = json.optInt("version", BACKUP_VERSION)
        if (version > BACKUP_VERSION) {
            error(
                "This backup was made by a newer version of KBStream " +
                    "(v$version). Update the app, then try again."
            )
        }

        // A backup WITHOUT the history array is a malformed one, not an empty
        // library: the restore clears both tables before upserting, so treating
        // a missing key as "no rows" would wipe the device and report "Backup
        // restored - 0 titles". The version gate above already rejects a newer
        // file; this is the same objection one level down.
        val historyArr = json.optJSONArray("watchHistory")
            ?: error("This backup file is missing its watch history and was not imported")
        // m26: a PRESENT-but-garbage array bypassed the guard above. Every row
        // mapper is default-filled and never null, so malformed objects became
        // rows with blank ids, passed the guard, wiped both tables and upserted
        // onto each other - while reporting "Backup restored". Validate BEFORE
        // anything is cleared: a row needs the two ids every later read joins
        // on, and a file whose rows mostly fail that is refused outright rather
        // than half-imported over the viewer's library.
        val parsedHistory = (0 until historyArr.length()).mapNotNull { i ->
            historyArr.optJSONObject(i)?.toWatchHistoryEntity()
        }
        val history = parsedHistory.filter { row ->
            row.id.isNotBlank() && row.parentId.isNotBlank()
        }
        val droppedHistory = parsedHistory.size - history.size
        if (parsedHistory.isEmpty() || history.isEmpty()) {
            error(
                "This backup's watch history is unreadable and nothing was " +
                    "imported. Your library is unchanged."
            )
        }
        if (droppedHistory > parsedHistory.size / 2) {
            error(
                "This backup's watch history is damaged (${droppedHistory} of " +
                    "${parsedHistory.size} entries unreadable) and nothing was " +
                    "imported. Your library is unchanged."
            )
        }

        val watched = json.optJSONArray("watchedStatus")
            ?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.toWatchedStatusEntity()
                }
            }
            .orEmpty()

        val prefs = json.optJSONObject("prefs")
        restorePrefsMap(context, PLAYER_PREFS, prefs?.optJSONObject("player"))
        // A backup that carries no add-on snapshot says NOTHING about this
        // device's add-ons, so the restore steps aside instead of handing the
        // empty string through (which wiped every installed add-on).
        restoreAddons(
            context,
            prefs?.let { if (it.has("addons")) it.optString("addons") else null }
        )
        restoreWatchedOverrides(context, prefs?.optJSONArray("watchedOverrides"))

        val db = WatchHistoryDatabase.getInstanceScoped(context)
        db.withTransaction {
            db.watchHistoryDao().clearAll()
            db.watchedStatusDao().clearAll()
            // upsertAllRaw, not upsertAll: the merge form reads each stored row
            // first so a partial caller cannot blank metadata, but the table
            // was just cleared above - every one of those reads would miss.
            // This keeps the whole restore in one transaction without a
            // per-row lookup on a large history.
            db.watchHistoryDao().upsertAllRaw(history)
            watched.chunked(150).forEach { chunk ->
                db.watchedStatusDao().upsertAll(chunk)
            }
        }
        // A restore REPLACES the history the ownership map was derived from, so
        // the map's claims are stale evidence (a title the backup does not hold
        // may be recorded as this profile's). Drop it; the next pull and the
        // next Home pass rebuild it from the restored rows (spec §5.3).
        com.kennyb1201.kbstream.data.history.TitleProfileOwnership.clear(context)

        // The restore is a LOCAL write only; push it to the account so the
        // restored rows reach the cloud and the other devices, instead of
        // sitting in this device's Room tables where the next pull could
        // overwrite them. It goes through the durable outbox, so an offline
        // import still lands on reconnect. No-op when signed out.
        history.forEach { SupabaseSync.enqueueHistory(it) }
        watched.forEach { SupabaseSync.enqueueWatched(it) }

        // Drop in-memory watched snapshots so restored markers appear
        // immediately, and rebuild the TV launcher rail from restored data.
        WatchedStatusRepository.invalidateAllCaches()
        // The restore replaced the whole history table in one shot, so the
        // Continue Watching rails have to re-read it: without this they kept
        // the pre-restore rows until the next unrelated refresh.
        ContinueWatchingRefreshBus.requestRefresh()
        TvLauncherPublisher.sync(context, history)

        return "Backup restored — " +
            "${history.size} title${if (history.size == 1) "" else "s"}, " +
            "${watched.size} watched marker${if (watched.size == 1) "" else "s"}" +
            // m26: a partial restore says so instead of reading as a clean one.
            if (droppedHistory > 0) ", $droppedHistory unreadable skipped" else ""
    }

    private fun restorePrefsMap(
        context: Context,
        prefsName: String,
        json: JSONObject?
    ) {
        if (json == null) return
        val editor = scopedPrefs(context, prefsName).edit()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = json.get(key)) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                else -> Unit
            }
        }
        editor.apply()
    }

    private fun restoreAddons(context: Context, addonsJson: String?) {
        // Null is "this backup has nothing to say about the add-ons", not
        // "install none": the writer above stores null for a device with no
        // add-ons, and the reader cannot tell the two apart - so only a backup
        // that actually carries the key may replace them.
        if (addonsJson == null) return
        // M11 (audit): a kids profile does not take add-ons from a file. The
        // import pane is reachable from the kids Settings, and an add-on is an
        // unfiltered catalog source - a crafted (or simply old, adult) backup
        // would install one behind the ceiling. The profile's own add-on list
        // is left exactly as it is; everything else in the backup still
        // restores.
        if (com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.kidsMaxAge != null) {
            return
        }
        scopedPrefs(context, ADDON_PREFS)
            .edit()
            .putString("installed_addons_json", addonsJson)
            .apply()
    }

    private fun restoreWatchedOverrides(
        context: Context,
        arr: JSONArray?
    ) {
        val set = mutableSetOf<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotBlank() }?.let { set.add(it) }
            }
        }
        scopedPrefs(context, WATCHED_OVERRIDES_PREFS)
            .edit()
            .putStringSet("watched_overrides", set)
            .apply()
    }

    // ── Serialization ──────────────────────────────────────────────

    private fun WatchHistoryEntity.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("parentId", parentId)
        put("type", type)
        put("name", name)
        put("episodeTitle", episodeTitle)
        put("overview", overview)
        put("clearLogo", clearLogo)
        put("backdropUrl", backdropUrl)
        put("totalEpisodesInSeason", totalEpisodesInSeason)
        put("poster", poster)
        put("streamUrl", streamUrl)
        put("season", season)
        put("episode", episode)
        put("episodeStreamId", episodeStreamId)
        put("positionMs", positionMs)
        put("durationMs", durationMs)
        put("updatedAt", updatedAt)
        put("isCompleted", isCompleted)
        put("completedAt", completedAt)
        // Carried so a restore does not turn every mark back into a "finished
        // episode" on the Viewing Stats screen.
        if (markedWatched) put("markedWatched", true)
    }

    private fun JSONObject.toWatchHistoryEntity(): WatchHistoryEntity =
        WatchHistoryEntity(
            id = optString("id"),
            parentId = optString("parentId"),
            type = optString("type"),
            name = optString("name"),
            episodeTitle = optNullableString("episodeTitle"),
            overview = optNullableString("overview"),
            clearLogo = optNullableString("clearLogo"),
            backdropUrl = optNullableString("backdropUrl"),
            totalEpisodesInSeason = optNullableInt("totalEpisodesInSeason"),
            poster = optNullableString("poster"),
            streamUrl = optNullableString("streamUrl"),
            season = optNullableInt("season"),
            episode = optNullableInt("episode"),
            episodeStreamId = optNullableString("episodeStreamId"),
            positionMs = optLong("positionMs"),
            durationMs = optLong("durationMs"),
            updatedAt = optLong("updatedAt"),
            isCompleted = optBoolean("isCompleted", false),
            completedAt = optNullableLong("completedAt"),
            // Absent in a backup written before v14: classify those from the
            // sentinel, exactly as the 13 -> 14 migration does.
            markedWatched = if (has("markedWatched")) {
                optBoolean("markedWatched", false)
            } else {
                looksLikeMarkedWatchedRow(
                    isCompleted = optBoolean("isCompleted", false),
                    durationMs = optLong("durationMs"),
                    positionMs = optLong("positionMs")
                )
            }
        )

    private fun WatchedStatusEntity.toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("imdbId", imdbId)
        put("mediaType", mediaType)
        put("isWatched", isWatched)
        // The eye flag rides along, or a restore would repaint every
        // started-but-unfinished show as un-watched until it re-resolves.
        put("isPartiallyWatched", isPartiallyWatched)
        put("updatedAt", updatedAt)
    }

    private fun JSONObject.toWatchedStatusEntity(): WatchedStatusEntity =
        WatchedStatusEntity(
            key = optString("key"),
            imdbId = optString("imdbId"),
            mediaType = optString("mediaType"),
            isWatched = optBoolean("isWatched", false),
            // Absent in backups taken before the eye badge existed: those
            // restore as not-partial, which is what they meant.
            isPartiallyWatched = optBoolean("isPartiallyWatched", false),
            updatedAt = optLong("updatedAt")
        )

    private fun JSONObject.optNullableString(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key) else null
}