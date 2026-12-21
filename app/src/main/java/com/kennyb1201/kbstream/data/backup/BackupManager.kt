package com.kennyb1201.kbstream.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.kennyb1201.kbstream.data.backup.setup.SetupPairingRules
import com.kennyb1201.kbstream.data.cache.WatchedStatusDao
import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
import com.kennyb1201.kbstream.data.history.WatchHistoryDao
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.looksLikeMarkedWatchedRow
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject

/**
 * Export/import of everything that makes a reinstall painful (spec 2026-12-11:
 * backup document v2, encrypted export, empty restore, restore tombstones).
 *
 * The document is version 2. It names the profile it belongs to, carries every
 * section the sync builders can round-trip, and lists what it deliberately does
 * not carry: tracker sessions, API keys, PINs and the Supabase account. Those
 * are credentials, and a credential restored onto a new device is a grant the
 * viewer never gave - the summary names them as still to connect instead.
 *
 * Two properties shape the code below:
 *
 *  - VALIDATE EVERYTHING FIRST. [plan] parses and validates the whole document
 *    before [apply] is allowed to touch a pref or clear a table, so a refused
 *    import changes nothing at all.
 *  - A RESTORE IS A REPLACEMENT, NOT AN UPLOAD. Rows the backup does not hold
 *    are tombstoned through the existing durable outbox before the survivors
 *    are enqueued; otherwise the next pull (or a sibling's next push) would
 *    resurrect exactly what the restore removed.
 *
 * File writes are encrypted by default ([export]); plaintext survives only
 * behind the explicit [exportPlaintext] choice, and legacy plaintext files
 * still import.
 */
object BackupManager {

    private const val APP_TAG = BackupDocument.APP
    private const val BACKUP_VERSION = BackupDocument.VERSION

    /** Characters this importer will read from a chosen file (m26). */
    private const val MAX_BACKUP_CHARS = 64 * 1024 * 1024

    private const val PLAYER_PREFS = "kbstream_player_prefs"
    private const val ADDON_PREFS = "kbstream_addons"
    private const val WATCHED_OVERRIDES_PREFS = "kbstream_watched_overrides"

    private val prefsJson = Json { ignoreUnknownKeys = true }

    /** Sections carried in `prefs` rather than `sections`, so a v1 reader still works. */
    private val PREFS_MEMBERS = setOf(
        PrefsPayloadBuilder.KEY_ADDONS,
        PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES
    )


    /** The chosen file is encrypted and no passphrase (or a wrong one) was given. */
    class NeedsPassphrase : Exception("This backup is encrypted. Enter its passphrase to continue.")

    /**
     * The file belongs to a different profile. The caller shows [message] and,
     * on an explicit yes, retries with `acceptProfileMismatch = true`.
     */
    class ProfileConflict(override val message: String) : Exception(message)

    /**
     * A parsed, fully validated document. Nothing here may write; only [apply]
     * does, which is what makes a refusal a no-op.
     */
    internal data class Plan(
        val parsed: BackupDocument.Parsed,
        val history: List<WatchHistoryEntity>,
        val watched: List<WatchedStatusEntity>,
        val sections: List<Pair<String, JsonObject>>,
        val mismatch: String?,
        val counts: SetupPairingRules.Counts,
        val summary: String
    )

    /**
     * Backups are per-profile artifacts: every prefs path resolves through
     * ProfileStorage, so with an active profile the export contains that
     * profile's data and the import writes into that profile's stores. With
     * no profiles these resolve to the legacy/global names unchanged.
     */
    private fun scopedPrefs(context: Context, baseName: String) =
        Prefs.file(context, ProfileStorage.prefsName(context, baseName))

    /** Serializes current state. Returns a summary. */
    suspend fun export(context: Context, uri: Uri, passphrase: String): String =
        withContext(Dispatchers.IO) {
            val document = exportDocument(context)
            val sealed = BackupEncryption.encrypt(document.text, passphrase)
            writeText(context, uri, sealed)
            "Encrypted backup saved — ${document.titles} title${suffixes(document.titles)}, " +
                "${document.markers} watched marker${suffixes(document.markers)}. " +
                "You need this passphrase to import it."
        }

    /**
     * Writes the backup in the clear. Only reachable behind the explicit
     * "Export unencrypted" confirmation, whose copy names the risk: add-on
     * URLs can embed config passwords and history rows can carry stream URLs.
     */
    suspend fun exportPlaintext(context: Context, uri: Uri): String =
        withContext(Dispatchers.IO) {
            val document = exportDocument(context)
            writeText(context, uri, document.text)
            "Unencrypted backup saved — ${document.titles} title${suffixes(document.titles)}, " +
                "${document.markers} watched marker${suffixes(document.markers)}. Anyone " +
                "with this file has your setup."
        }

    /**
     * The same document [export] writes, in memory (spec 2026-12-08, QR setup).
     *
     * The device-to-device transfer is a TRANSPORT, not a second backup
     * format: it seals exactly what the file holds.
     */
    suspend fun exportJson(context: Context): String =
        withContext(Dispatchers.IO) { exportDocument(context).text }

    private suspend fun writeText(context: Context, uri: Uri, text: String) {
        val stream = context.contentResolver.openOutputStream(uri)
            ?: error("Could not open the chosen file for writing")
        stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** The document this class exports, and the two counts its summary reads. */
    data class Document(val text: String, val titles: Int, val markers: Int)

    /**
     * Streams history rows straight into the JSON array: one page is retained
     * at a time and each page is written before the next page is requested.
     */
    private suspend fun appendHistoryJson(out: StringBuilder, dao: WatchHistoryDao): Int {
        var count = 0
        var offset = 0
        while (true) {
            val page = dao.getAllRowsPaged(DB_PAGE_SIZE, offset)
            page.forEach { entity ->
                if (count > 0) out.append(',')
                // F3: a stale signed stream URL is a credential with no restore
                // value; resume re-resolves. Export drops it, import sets null.
                out.append(entity.toJson().also { row -> row.remove("streamUrl") })
                count++
            }
            if (page.size < DB_PAGE_SIZE) break
            offset += DB_PAGE_SIZE
        }
        return count
    }

    /** Streams watched rows page by page into the JSON array. */
    private suspend fun appendWatchedJson(out: StringBuilder, dao: WatchedStatusDao): Int {
        var count = 0
        var offset = 0
        while (true) {
            val page = dao.getAllPaged(DB_PAGE_SIZE, offset)
            page.forEach { entity ->
                if (count > 0) out.append(',')
                out.append(entity.toJson())
                count++
            }
            if (page.size < DB_PAGE_SIZE) break
            offset += DB_PAGE_SIZE
        }
        return count
    }

    private suspend fun exportDocument(context: Context): Document {
        val db = WatchHistoryDatabase.getInstanceScoped(context)
        val sections = PrefsPayloadBuilder.buildAll(context)
            .filter { (key, _) ->
                key !in BackupDocument.EXCLUDED_SECTIONS && key !in PREFS_MEMBERS
            }

        val profile = ProfileManager.activeProfile.value
        val json = JSONObject().apply {
            put("app", APP_TAG)
            put("version", BACKUP_VERSION)
            put("exportedAt", System.currentTimeMillis())
            // "complete" is never claimed here: this export is one profile.
            put("scope", BackupDocument.SCOPE_PROFILE)
            if (profile != null) {
                put("profile", JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    if (profile.kidsMaxAge != null) put("kidsMaxAge", profile.kidsMaxAge)
                })
            }
            // 2026-12-12: profiles and API keys are CARRIED now (see
            // BackupDocument.EXCLUDED_SECTIONS) - a restore that stranded them
            // stranded the device, because the fields are masked and cannot be
            // copied off the old one. The tracker sessions still are not.
            put("excluded", JSONArray().apply {
                put("tracker sessions")
                put("the Supabase account")
            })
            put("sections", JSONArray().apply {
                sections.forEach { (key, payload) ->
                    put(JSONObject().apply {
                        put("key", key)
                        put("payload", JSONObject(payload.toString()))
                    })
                }
            })
            put("prefs", JSONObject().apply {
                put("player", JSONObject().apply {
                    scopedPrefs(context, PLAYER_PREFS)
                        .all.forEach { (key, value) -> put(key, value) }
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
        }
        val head = json.toString()
        val out = StringBuilder(head.length + 1024)
        out.append(head, 0, head.length - 1)
        out.append(",\"watchHistory\":[")
        val historyCount = appendHistoryJson(out, db.watchHistoryDao())
        out.append("],\"watchedStatus\":[")
        val watchedCount = appendWatchedJson(out, db.watchedStatusDao())
        out.append("]}")

        return Document(out.toString(), historyCount, watchedCount)
    }

    /** Reads [uri], validates it, and replaces local state with its contents. */
    suspend fun import(
        context: Context,
        uri: Uri,
        passphrase: String? = null,
        acceptProfileMismatch: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val text = readBounded(context, uri)
        val plain = if (BackupEncryption.isEncrypted(text)) {
            val secret = passphrase?.takeIf { it.isNotEmpty() }
                ?: throw NeedsPassphrase()
            try {
                BackupEncryption.decrypt(text, secret)
            } catch (wrong: BackupEncryption.WrongPassphrase) {
                throw NeedsPassphrase()
            }
        } else {
            text
        }
        importDocument(context, plain, acceptProfileMismatch)
    }

    /**
     * The import [import] performs, from a document already in memory.
     *
     * Same validation, same order, same single transaction as the file path:
     * the QR transfer hands its payload to [plan] and [apply], so "it worked
     * from a file" and "it worked from a phone" cannot drift into two restores.
     */
    suspend fun importJson(
        context: Context,
        text: String,
        acceptProfileMismatch: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        importDocument(context, text, acceptProfileMismatch)
    }

    private suspend fun importDocument(
        context: Context,
        text: String,
        acceptProfileMismatch: Boolean
    ): String {
        val plan = try {
            plan(context, text)
        } catch (malformed: BackupDocument.Malformed) {
            error(malformed.message ?: "This backup is unreadable and nothing was imported")
        }
        val mismatch = plan.mismatch
        if (mismatch != null && !acceptProfileMismatch) throw ProfileConflict(mismatch)
        return apply(context, plan)
    }

    /**
     * Parses and validates [text] without writing anything.
     *
     * Throws [BackupDocument.Malformed] for an unreadable or newer document;
     * the profile comparison is returned in [Plan.mismatch] so the caller can
     * ask the viewer before [apply] is reached.
     */
    internal suspend fun plan(context: Context, text: String): Plan = withContext(Dispatchers.IO) {
        val parsed = BackupDocument.parse(text)
        val history = parsed.historyRows.map { row ->
            // F3: import sets streamUrl null; a signed URL from another day
            // does not play and is a credential besides.
            row.toWatchHistoryEntity().copy(streamUrl = null)
        }
        val watched = parsed.watchedRows.map { row -> row.toWatchedStatusEntity() }
        val sections = parsed.sections.map { (key, payload) ->
            key to prefsJson.parseToJsonElement(payload.toString()).jsonObject
        }
        val profile = ProfileManager.activeProfile.value
        val mismatch = BackupDocument.mismatch(
            parsed = parsed,
            activeId = profile?.id,
            activeName = profile?.name,
            activeKids = profile?.kidsMaxAge != null
        )
        val counts = SetupPairingRules.Counts(
            addons = addonCount(parsed.addonsJson),
            settings = (parsed.playerPrefs?.length() ?: 0) + sections.size,
            titles = history.size,
            markers = watched.size
        )
        val summary = importSummary(parsed, counts)
        Plan(
            parsed = parsed,
            history = history,
            watched = watched,
            sections = sections,
            mismatch = mismatch,
            counts = counts,
            summary = summary
        )
    }

    private fun importSummary(parsed: BackupDocument.Parsed, counts: SetupPairingRules.Counts): String {
        val sentence = SetupPairingRules.summary(
            counts = counts,
            household = parsed.scope == BackupDocument.SCOPE_HOUSEHOLD
        )
        val carried = parsed.sections.map { it.first }.toSet()
        val notCarried = when {
            // A v2 file from before 2026-12-12 has no profiles or keys in it, and
            // the version number alone cannot tell the two apart.
            parsed.version < BackupDocument.VERSION ||
                "api_keys" !in carried || "profiles" !in carried ->
                " This backup carries no API keys or profile list: re-enter them here."
            else -> " Your API keys and profiles came with it; tracker logins and the " +
                "Supabase account did not."
        }
        return sentence + notCarried
    }

    private fun addonCount(addonsJson: String?): Int {
        if (addonsJson.isNullOrBlank()) return 0
        return runCatching { JSONArray(addonsJson).length() }.getOrDefault(0)
    }

    /**
     * Writes an already-validated [plan]. The only function here that changes
     * anything, so every refusal above is provably a no-op.
     */
    internal suspend fun apply(context: Context, plan: Plan): String = withContext(Dispatchers.IO) {
        val db = WatchHistoryDatabase.getInstanceScoped(context)
        val profileId = ProfileManager.activeProfile.value?.id
        // Working set: kept ids/keys from the import plan plus the ids/keys
        // removed from the local table (one string per removed row). No local
        // row entity outlives a page.
        val keptIds = plan.history.map { it.id }.toSet()
        val keptKeys = plan.watched.map { it.key }.toSet()
        val removedIds = LinkedHashSet<String>()
        var offset = 0
        while (true) {
            val page = db.watchHistoryDao().getAllRowsPaged(DB_PAGE_SIZE, offset)
            page.forEach { row -> if (row.id !in keptIds) removedIds.add(row.id) }
            if (page.size < DB_PAGE_SIZE) break
            offset += DB_PAGE_SIZE
        }
        val removedKeys = LinkedHashSet<String>()
        offset = 0
        while (true) {
            val page = db.watchedStatusDao().getAllPaged(DB_PAGE_SIZE, offset)
            page.forEach { row ->
                if ((row.isWatched || row.isPartiallyWatched) && row.key !in keptKeys) {
                    removedKeys.add(row.key)
                }
            }
            if (page.size < DB_PAGE_SIZE) break
            offset += DB_PAGE_SIZE
        }

        restorePrefsMap(context, PLAYER_PREFS, plan.parsed.playerPrefs)
        restoreAddons(context, plan.parsed.addonsJson)
        restoreWatchedOverrides(context, plan.parsed.watchedOverrides)
        PrefsPayloadApplier.applyRestore(context, plan.sections)

        db.withTransaction {
            db.watchHistoryDao().clearAll()
            db.watchedStatusDao().clearAll()
            // upsertAllRaw, not upsertAll: the table was just cleared, so the
            // merge form's per-row read would miss every time.
            db.watchHistoryDao().upsertAllRaw(plan.history)
            plan.watched.chunked(150).forEach { chunk ->
                db.watchedStatusDao().upsertAll(chunk)
            }
        }
        com.kennyb1201.kbstream.data.history.TitleProfileOwnership.clear(context)

        // F5: rows the restore removed are TOMBSTONED before the survivors are
        // enqueued. The local rows are already gone, so without this the next
        // pull (or a sibling's next push) puts them straight back.
        // Durable first (both awaits), then the survivors' enqueues.
        SupabaseSync.deleteHistoryRows(removedIds.toList(), profileId)
        SupabaseSync.supersedeWatchedMarkers(removedKeys.toList(), profileId)
        plan.history.forEach { SupabaseSync.enqueueHistory(it, profileId) }
        plan.watched.forEach { SupabaseSync.enqueueWatched(it, profileId) }

        WatchedStatusRepository.invalidateAllCaches()
        ContinueWatchingRefreshBus.requestRefresh()
        TvLauncherPublisher.sync(context, plan.history)

        val summary = if (plan.parsed.droppedHistory > 0) {
            plan.summary + " (${plan.parsed.droppedHistory} unreadable skipped)"
        } else {
            plan.summary
        }
        if (plan.parsed.addonsJson != null &&
            ProfileManager.activeProfile.value?.kidsMaxAge != null
        ) {
            summary + " Add-ons were not installed on a kids profile."
        } else {
            summary
        }
    }

    /** Reads [uri] bounded, so a mislabeled video file is never fully in memory. */
    private fun readBounded(context: Context, uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("Could not open the chosen file")
        return stream.bufferedReader().use { reader ->
            val buffer = CharArray(64 * 1024)
            val out = StringBuilder()
            var read = 0
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                read += count
                if (read > MAX_BACKUP_CHARS) {
                    error("That file is too large to be a KBStream backup and was not imported")
                }
                out.append(buffer, 0, count)
            }
            out.toString()
        }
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
        // "install none".
        if (addonsJson == null) return
        // M11 (audit): a kids profile does not take add-ons from a file. An
        // add-on is an unfiltered catalog source, and the profile's own list is
        // left exactly as it is; everything else still restores.
        if (ProfileManager.activeProfile.value?.kidsMaxAge != null) return
        scopedPrefs(context, ADDON_PREFS)
            .edit()
            .putString("installed_addons_json", addonsJson)
            .apply()
    }

    private fun restoreWatchedOverrides(context: Context, overrides: List<String>) {
        scopedPrefs(context, WATCHED_OVERRIDES_PREFS)
            .edit()
            .putStringSet("watched_overrides", overrides.toSet())
            .apply()
    }

    private fun suffixes(count: Int): String = if (count == 1) "" else "s"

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
