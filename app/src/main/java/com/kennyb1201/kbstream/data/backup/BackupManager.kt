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
import com.kennyb1201.kbstream.data.iptv.IptvText
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import java.io.File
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
    private const val PRE_RESTORE_SNAPSHOT = "kbstream_pre_restore_snapshot.json"
    private const val STAMPS_PREFS = "kbstream_sync_apply_stamps"
    private const val ROLLBACK_KEY = "_rollback"
    private const val PIN_PROFILE_PREFIX = "profile_pin:"

    private val prefsJson = Json { ignoreUnknownKeys = true }

    /** Test-only failure point invoked inside the restore transaction before commit. */
    @Volatile
    private var restoreFailureHookForTest: (() -> Unit)? = null

    /** A8 test-only failure point after the DB commit, before deferred effects. */
    @Volatile
    private var postCommitFailureHookForTest: (() -> Unit)? = null

    internal fun setRestoreFailureForTest(hook: (() -> Unit)?) {
        restoreFailureHookForTest = hook
    }

    internal fun setPostCommitFailureForTest(hook: (() -> Unit)?) {
        postCommitFailureHookForTest = hook
    }

    internal fun setRestorePostCommitFailureForTest(hook: (() -> Unit)?) =
        setPostCommitFailureForTest(hook)

    /**
     * Refuse to capture a pre-restore snapshot from an identity or PIN store
     * that has not decoded: an empty capture would later roll the device back
     * to a blank identity document.
     */
    private fun requireLoadedIdentityStores(context: Context) {
        val store = Prefs.file(context, ProfileManager.PREFS_NAME)
        val loaded = Prefs.isLoaded(context, ProfileManager.PREFS_NAME) &&
            (store !is com.kennyb1201.kbstream.data.settings.prefs.DataStorePrefs ||
                (store.isLoaded() && !store.lastLoadFailed()))
        val vaultReady = runCatching {
            com.kennyb1201.kbstream.data.security.PinVault.isReady(context)
        }.getOrDefault(false)
        if (!loaded || !vaultReady) {
            throw IllegalStateException(
                "Cannot restore a backup while the identity or PIN store is not loaded"
            )
        }
    }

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
        val summary: String,
        val householdNotes: List<String> = emptyList(),
        val changes: List<String> = emptyList()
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
                key !in BackupDocument.EXCLUDED_SECTIONS && key !in PREFS_MEMBERS &&
                    key in BackupDocument.ALLOWED_SECTIONS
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
                put(BackupDocument.DEVICE_PREFS_SCOPE_NOTE)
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
                        .all.forEach { (key, value) ->
                            if (key in BackupDocument.ALLOWED_PLAYER_PREFS) put(key, value)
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
        val householdNotes = ArrayList<String>()
        val scopedSections = sections.map { (key, payload) ->
            if (key != PrefsPayloadBuilder.KEY_PROFILES) {
                key to payload
            } else {
                val clean = sanitizeHouseholdSection(
                    context = context,
                    payload = payload,
                    exportedAt = parsed.exportedAt,
                    notes = householdNotes
                )
                key to clean
            }
        }.toMutableList()
        val changes = describeChanges(context, parsed, scopedSections)
        val baseSummary = importSummary(parsed, counts)
        val mergeCopy = " Restore merges settings by section and keeps newer keys this " +
            "device has that the file does not carry."
        val scopeCopy = if (householdNotes.isEmpty()) {
            ""
        } else {
            " " + householdNotes.joinToString(" ")
        }
        val summary = baseSummary + mergeCopy + scopeCopy
        Plan(
            parsed = parsed,
            history = history,
            watched = watched,
            sections = scopedSections,
            mismatch = mismatch,
            counts = counts,
            summary = summary,
            householdNotes = householdNotes,
            changes = changes
        )
    }

    /**
     * A5: name every household profile in the file, every tombstone that would
     * delete a local profile created since the backup, and every PIN/kids
     * ceiling change. A tombstone for a profile newer than the backup is removed
     * from the applied payload so an old file can never silently delete it.
     */
    private fun sanitizeHouseholdSection(
        context: Context,
        payload: JsonObject,
        exportedAt: Long,
        notes: MutableList<String>
    ): JsonObject {
        val raw = runCatching { JSONObject(payload.toString()) }.getOrNull() ?: return payload
        val profilesArr = raw.optJSONArray("profiles") ?: return payload
        val local = ProfileManager.profiles.value.associateBy { it.id }
        val names = ArrayList<String>()
        runCatching {
            for (i in 0 until profilesArr.length()) {
                val obj = profilesArr.optJSONObject(i) ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: "Profile"
                val id = obj.optString("id")
                val kids = obj.has("kidsMaxAge") && !obj.isNull("kidsMaxAge")
                names += if (kids) "$name (kids)" else name
                val mine = local[id]
                if (mine != null) {
                    val remotePin = obj.optString("pinHash").isNotBlank()
                    val localPin = !mine.pinHash.isNullOrBlank()
                    if (localPin && !remotePin) {
                        notes += "$name's parent PIN would be removed by this file."
                    }
                    val remoteKids = if (obj.has("kidsMaxAge") && !obj.isNull("kidsMaxAge")) {
                        KidsMode.normalize(obj.optInt("kidsMaxAge"))
                    } else {
                        null
                    }
                    if (mine.kidsMaxAge != remoteKids) {
                        notes += "$name's kids age ceiling would change."
                    }
                }
            }
            if (names.isNotEmpty()) {
                notes += "This file carries the household profiles: ${names.joinToString(", ")}."
            }
            val deleted = raw.optJSONArray("deletedProfiles")
            if (deleted != null) {
                val kept = org.json.JSONArray()
                for (i in 0 until deleted.length()) {
                    val id = deleted.optString(i)
                    val mine = local[id]
                    if (mine != null) {
                        val newerThanBackup = exportedAt > 0L && mine.createdAt > exportedAt
                        if (newerThanBackup) {
                            notes += "A tombstone for ${mine.name} was ignored because that " +
                                "profile was created after this backup was made."
                            continue
                        }
                        notes += "This file would delete the profile ${mine.name}."
                    }
                    if (id.isNotBlank()) kept.put(id)
                }
                raw.put("deletedProfiles", kept)
            }
            val otherIds = local.keys - local.keys.filter { id ->
                profilesArr.let { arr ->
                    (0 until arr.length()).any { arr.optJSONObject(it)?.optString("id") == id }
                }
            }
            otherIds.forEach { id ->
                local[id]?.let { p ->
                    notes += "${p.name} is not in this file and is restored as an empty shell."
                }
            }
        }
        return runCatching { prefsJson.parseToJsonElement(raw.toString()).jsonObject }
            .getOrDefault(payload)
    }

    /** A4: per-section counts of what the file will change, never values. */
    private fun describeChanges(
        context: Context,
        parsed: BackupDocument.Parsed,
        sections: List<Pair<String, JsonObject>>
    ): List<String> {
        val changes = ArrayList<String>()
        parsed.playerPrefs?.let { player ->
            val current = scopedPrefs(context, PLAYER_PREFS).all
            var changed = 0
            val keys = player.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (current[key] != player.get(key)) changed++
            }
            changes += "$changed player setting" + (if (changed == 1) "" else "s") + " change"
        }
        sections.forEach { (key, payload) ->
            changes += "$key: ${payload.entries.size} setting" +
                (if (payload.entries.size == 1) "" else "s")
        }
        if (parsed.historyRows.isNotEmpty() || parsed.watchedRows.isNotEmpty()) {
            changes += "${parsed.historyRows.size} titles and ${parsed.watchedRows.size} " +
                "watched markers restore"
        }
        if (parsed.addonsJson != null) {
            changes += "${addonCount(parsed.addonsJson)} add-on" +
                (if (addonCount(parsed.addonsJson) == 1) "" else "s") + " replace"
        }
        return changes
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
        return sentence + notCarried + " " + BackupDocument.DEVICE_PREFS_SCOPE_NOTE +
            iptvRestoreNote(parsed)
    }

    /**
     * A3: never claim a clean restore of an IPTV setup the file did not carry.
     *
     * A file with no `iptv_config` section leaves Live TV exactly as it was, and
     * an older IPTV section without the newer source fields leaves those fields
     * alone. Both are named in the restore summary instead of reading as a
     * silent success. The copy lives in the localized IPTV strings (Batch E).
     */
    private fun iptvRestoreNote(parsed: BackupDocument.Parsed): String {
        val iptv = parsed.sections.firstOrNull {
            it.first == PrefsPayloadBuilder.KEY_IPTV
        }?.second ?: return " " + IptvText.restoreNoIptv()
        val missingExtraPlaylists = !iptv.has("extra_playlist_urls")
        val missingExtraEpg = !iptv.has("extra_epg_urls")
        val missingStamp = iptv.optString("updatedAt", "").isBlank()
        return when {
            missingExtraPlaylists || missingExtraEpg || missingStamp ->
                " " + IptvText.restoreOlderIptv()
            else -> ""
        }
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
        // A7: never capture an unloaded identity/PIN store as the rollback
        // baseline; refuse before the first write or snapshot.
        requireLoadedIdentityStores(context)
        // A3: snapshot the current state before the first write. The file is a
        // recoverable slot if the process dies mid-restore; the in-memory copy
        // rolls back an exception. Nothing is deleted until the restore lands.
        val snapshotText = snapshotForRollback(context, exportDocument(context).text)
        val snapshotFile = snapshotFile(context)
        runCatching { snapshotFile.writeText(snapshotText) }
        var committed = false
        return@withContext try {
            applyRestoreWrites(context, plan) { committed = true }.also {
                runCatching { snapshotFile.delete() }
            }
        } catch (failure: Throwable) {
            // A8 rollback gate: once the DB transaction committed, a deferred
            // post-commit failure must surface and RETAIN the snapshot for
            // recoverInterruptedRestore; automatic pre-commit rollback would
            // also try to undo side effects that already left the process.
            if (committed) throw failure
            val recovery = runCatching { snapshotFile.readText() }.getOrNull() ?: snapshotText
            val rolledBack = runCatching { restoreSnapshot(context, recovery) }.isSuccess
            if (rolledBack) runCatching { snapshotFile.delete() }
            throw failure
        }
    }

    /** Restores an interrupted/failed restore's persisted snapshot. */
    suspend fun recoverInterruptedRestore(context: Context): Boolean = withContext(Dispatchers.IO) {
        val file = snapshotFile(context)
        if (!file.isFile) return@withContext false
        val text = runCatching { file.readText() }.getOrNull() ?: return@withContext false
        return@withContext try {
            restoreSnapshot(context, text)
            file.delete()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun snapshotFile(context: Context): File =
        File(context.noBackupFilesDir, PRE_RESTORE_SNAPSHOT)

    /** Restores prefs and rows from a snapshot without tombstones or enqueues. */
    private suspend fun restoreSnapshot(context: Context, text: String) {
        requireLoadedIdentityStores(context)
        val parsed = BackupDocument.parse(text)
        val rollback = runCatching {
            JSONObject(text.trim()).optJSONObject(ROLLBACK_KEY)
        }.getOrNull()
        val sections = parsed.sections.map { (key, payload) ->
            key to prefsJson.parseToJsonElement(payload.toString()).jsonObject
        }
        var firstFailure: Throwable? = null
        suspend fun attempt(block: suspend () -> Unit) {
            try {
                block()
            } catch (error: Throwable) {
                if (firstFailure == null) firstFailure = error
            }
        }
        if (rollback != null) {
            // A real rollback restores the exact identity document, tombstones,
            // apply stamps and vault PINs before anything reads the active
            // profile. Replaying the backup through the merge handler would
            // keep profiles/tombstones the failed restore added or removed.
            attempt {
                rollback.optJSONObject("profiles")?.let {
                    restoreExactPrefs(context, ProfileManager.PREFS_NAME, it)
                }
            }
            attempt {
                rollback.optJSONObject("stamps")?.let {
                    restoreExactPrefs(context, STAMPS_PREFS, it)
                }
            }
            attempt { restoreRollbackVaultPins(context, rollback.optJSONObject("pins")) }
            attempt { ProfileManager.init(context) }
            attempt {
                restorePrefsMap(context, PLAYER_PREFS, parsed.playerPrefs)
                restoreAddons(context, parsed.addonsJson)
                restoreWatchedOverrides(context, parsed.watchedOverrides)
            }
            attempt {
                PrefsPayloadApplier.applyRestore(
                    context,
                    sections,
                    recordStamps = false,
                    skipProfiles = true
                )
            }
        } else {
            attempt {
                restorePrefsMap(context, PLAYER_PREFS, parsed.playerPrefs)
                restoreAddons(context, parsed.addonsJson)
                restoreWatchedOverrides(context, parsed.watchedOverrides)
            }
            attempt { PrefsPayloadApplier.applyRestore(context, sections) }
        }
        // The DB restore runs even when a prefs step above reported a failure,
        // so the tracked rows are not left half-restored; the snapshot file is
        // retained by the caller whenever any rollback step failed.
        attempt {
            // A8: restore the rows into the exact history DB file the snapshot
            // captured. Resolving the active profile here could point at a
            // different file if recovery restored preferences first or an
            // interrupted restore changed the active profile.
            val snapshotDbName = rollback?.optString("historyDb")
                ?.takeIf { it.isNotBlank() }
            val db = if (snapshotDbName != null) {
                WatchHistoryDatabase.getInstanceNamed(context, snapshotDbName)
            } else {
                WatchHistoryDatabase.getInstanceScoped(context, parsed.profile.id)
            }
            val history = parsed.historyRows.map { it.toWatchHistoryEntity().copy(streamUrl = null) }
            val watched = parsed.watchedRows.map { it.toWatchedStatusEntity() }
            db.withTransaction {
                db.watchHistoryDao().clearAll()
                db.watchedStatusDao().clearAll()
                db.watchHistoryDao().upsertAllRaw(history)
                watched.chunked(150).forEach { chunk ->
                    db.watchedStatusDao().upsertAll(chunk)
                }
            }
            WatchedStatusRepository.invalidateAllCaches()
        }
        firstFailure?.let { throw it }
    }

    /** Adds the exact profile/stamp/PIN state to a pre-restore snapshot. */
    private fun snapshotForRollback(context: Context, document: String): String {
        val rollback = JSONObject()
        rollback.put(
            "profiles",
            encodeExactPrefs(Prefs.file(context, ProfileManager.PREFS_NAME))
        )
        rollback.put("stamps", encodeExactPrefs(Prefs.file(context, STAMPS_PREFS)))
        runCatching {
            rollback.put("historyDb", WatchHistoryDatabase.activeFileName(context))
        }
        val pins = JSONObject()
        runCatching {
            val prefs = com.kennyb1201.kbstream.data.security.SecureTokenStore
                .prefs(context, com.kennyb1201.kbstream.data.security.PinVault.STORE)
            prefs.all.forEach { (key, value) ->
                if (key.startsWith(PIN_PROFILE_PREFIX) && value is String && value.isNotBlank()) {
                    pins.put(key.removePrefix(PIN_PROFILE_PREFIX), value)
                }
            }
        }
        rollback.put("pins", pins)
        val trimmed = document.trim()
        if (!trimmed.endsWith("}")) return document
        return trimmed.dropLast(1) + ",\"$ROLLBACK_KEY\":" + rollback.toString() + "}"
    }

    private fun encodeExactPrefs(prefs: android.content.SharedPreferences): JSONObject {
        val out = JSONObject()
        prefs.all.forEach { (key, value) ->
            val wrapper = JSONObject()
            when (value) {
                is String -> wrapper.put("type", "string").put("value", value)
                is Int -> wrapper.put("type", "int").put("value", value)
                is Long -> wrapper.put("type", "long").put("value", value)
                is Float -> wrapper.put("type", "float").put("value", value.toDouble())
                is Boolean -> wrapper.put("type", "boolean").put("value", value)
                is Set<*> -> wrapper.put("type", "set").put(
                    "value",
                    JSONArray().apply { value.forEach { put(it.toString()) } }
                )
                else -> return@forEach
            }
            out.put(key, wrapper)
        }
        return out
    }

    /** Replaces a prefs store with the exact snapshot map (including removals). */
    private fun restoreExactPrefs(
        context: Context,
        prefsName: String,
        encoded: JSONObject
    ) {
        val editor = Prefs.file(context, prefsName).edit().clear()
        val keys = encoded.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val wrapper = encoded.optJSONObject(key) ?: continue
            when (wrapper.optString("type")) {
                "string" -> editor.putString(key, wrapper.optString("value"))
                "int" -> editor.putInt(key, wrapper.optInt("value"))
                "long" -> editor.putLong(key, wrapper.optLong("value"))
                "float" -> editor.putFloat(key, wrapper.optDouble("value").toFloat())
                "boolean" -> editor.putBoolean(key, wrapper.optBoolean("value"))
                "set" -> {
                    val arr = wrapper.optJSONArray("value") ?: JSONArray()
                    val values = LinkedHashSet<String>()
                    for (i in 0 until arr.length()) values.add(arr.optString(i))
                    editor.putStringSet(key, values)
                }
            }
        }
        if (!editor.commit()) {
            throw IllegalStateException("restore could not commit exact prefs $prefsName")
        }
    }

    /** Restores every profile PIN to its pre-restore vault state. */
    private fun restoreRollbackVaultPins(context: Context, pins: JSONObject?) {
        val wanted = HashMap<String, String?>()
        if (pins != null) {
            val keys = pins.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                wanted[id] = pins.optString(id).takeIf { it.isNotBlank() }
            }
        }
        // Every profile in the restored document and every profile currently
        // in the vault (including ones the failed restore created) is covered.
        runCatching {
            val raw = Prefs.file(context, ProfileManager.PREFS_NAME)
                .getString("profiles_json", null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                    if (id.isNotBlank() && id !in wanted) wanted[id] = null
                }
            }
        }
        runCatching {
            val prefs = com.kennyb1201.kbstream.data.security.SecureTokenStore
                .prefs(context, com.kennyb1201.kbstream.data.security.PinVault.STORE)
            prefs.all.keys.forEach { key ->
                if (key.startsWith(PIN_PROFILE_PREFIX)) {
                    val id = key.removePrefix(PIN_PROFILE_PREFIX)
                    if (id !in wanted) wanted[id] = null
                }
            }
        }
        var failed = false
        wanted.forEach { (id, old) ->
            val current = com.kennyb1201.kbstream.data.security.PinVault
                .profileHash(context, id)
            if (current == old) return@forEach
            val restored = if (old == null) {
                com.kennyb1201.kbstream.data.security.PinVault
                    .clearProfileHash(context, id)
            } else {
                com.kennyb1201.kbstream.data.security.PinVault
                    .setProfileHash(context, id, old)
            }
            if (!restored) failed = true
        }
        if (failed) {
            android.util.Log.w("BackupManager", "restore rollback could not restore every PIN")
            throw IllegalStateException("restore rollback PIN state could not be restored")
        }
    }

    private suspend fun applyRestoreWrites(
        context: Context,
        plan: Plan,
        onDbCommitted: () -> Unit
    ): String {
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
        restoreWatchedOverrides(context, plan.parsed.watchedOverrides)
        val deferredProfileDeletions = mutableListOf<ProfileManager.DeferredDeletions>()
        // A8: add-ons publish StateFlow listeners and enqueue sync, so neither
        // the legacy addons blob nor the addons section may run before commit.
        PrefsPayloadApplier.applyRestore(
            context,
            plan.sections,
            deferredProfileDeletions = deferredProfileDeletions,
            skipAddons = true
        )

        db.withTransaction {
            db.watchHistoryDao().clearAll()
            db.watchedStatusDao().clearAll()
            // upsertAllRaw, not upsertAll: the table was just cleared, so the
            // merge form's per-row read would miss every time.
            db.watchHistoryDao().upsertAllRaw(plan.history)
            plan.watched.chunked(150).forEach { chunk ->
                db.watchedStatusDao().upsertAll(chunk)
            }
            // A7 failure injection: runs inside the transaction so throwing
            // rolls back the actual DB write and exercises restore rollback.
            restoreFailureHookForTest?.invoke()
        }
        onDbCommitted()
        com.kennyb1201.kbstream.data.history.TitleProfileOwnership.clear(context)

        // The restore has committed. Only now run the destructive profile,
        // addon and sync side effects. A8: they are NOT swallowed - a failure
        // surfaces to apply(), which retains the snapshot because committed is
        // true, so recoverInterruptedRestore can restore the pre-restore state.
        postCommitFailureHookForTest?.invoke()
        restoreDeferredAddons(context, plan)
        ProfileManager.applyDeferredDeletions(context, deferredProfileDeletions)
        // F5: rows the restore removed are TOMBSTONED before the survivors are
        // enqueued. The local rows are already gone, so without this the next
        // pull (or a sibling's next push) puts them straight back.
        // Durable first (both awaits), then the survivors' enqueues.
        SupabaseSync.deleteHistoryRows(removedIds.toList(), profileId, requireDurable = true)
        SupabaseSync.supersedeWatchedMarkers(removedKeys.toList(), profileId, requireDurable = true)
        plan.history.forEach { SupabaseSync.enqueueHistory(it, profileId) }
        plan.watched.forEach { SupabaseSync.enqueueWatched(it, profileId) }

        WatchedStatusRepository.invalidateAllCaches()
        ContinueWatchingRefreshBus.requestRefresh()
        runCatching { TvLauncherPublisher.sync(context, plan.history) }

        val changeCopy = if (plan.changes.isEmpty()) {
            ""
        } else {
            " Changes: " + plan.changes.joinToString("; ") + "."
        }
        val base = plan.summary + changeCopy
        val summary = if (plan.parsed.droppedHistory > 0) {
            base + " (${plan.parsed.droppedHistory} unreadable skipped)"
        } else {
            base
        }
        return if (plan.parsed.addonsJson != null &&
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
        if (!editor.commit()) {
            throw IllegalStateException("restore could not commit $PLAYER_PREFS")
        }
    }

    private fun restoreAddons(context: Context, addonsJson: String?) {
        // Null is "this backup has nothing to say about the add-ons", not
        // "install none".
        if (addonsJson == null) return
        // Batch A: a kids destination never takes add-ons from a backup,
        // hidden or view-only alike.
        if (com.kennyb1201.kbstream.data.addon.AddonsGuard.isKids(
                ProfileManager.activeProfile.value
            )
        ) return
        // Batch D4: validate, reload the store, stamp and enqueue sync. An
        // empty array is a deliberate empty list, not a cue for defaults.
        val manager = com.kennyb1201.kbstream.data.addon.AddonManager.getInstance(context)
        // A malformed section is refused; never write it raw as a fallback.
        manager.restoreAddonsFromBackup(addonsJson.trim().ifEmpty { "[]" })
    }

    private fun restoreWatchedOverrides(context: Context, overrides: List<String>) {
        val committed = scopedPrefs(context, WATCHED_OVERRIDES_PREFS)
            .edit()
            .putStringSet("watched_overrides", overrides.toSet())
            .commit()
        if (!committed) {
            throw IllegalStateException("restore could not commit $WATCHED_OVERRIDES_PREFS")
        }
    }

    /**
     * A8: add-ons are applied only after the restore transaction commits. The
     * legacy prefs blob and the addons section used to land before commit,
     * publishing the restored list to StateFlow listeners and enqueueing a
     * sync publish even when the restore rolled back.
     */
    private suspend fun restoreDeferredAddons(context: Context, plan: Plan) {
        val hasLegacy = plan.parsed.addonsJson != null
        val addonsSection = plan.sections.firstOrNull {
            it.first == PrefsPayloadBuilder.KEY_ADDONS
        }
        if (!hasLegacy && addonsSection == null) return
        if (com.kennyb1201.kbstream.data.addon.AddonsGuard.isKids(
                ProfileManager.activeProfile.value
            )
        ) return
        if (hasLegacy) {
            restoreAddons(context, plan.parsed.addonsJson)
        }
        if (addonsSection != null) {
            PrefsPayloadApplier.applyRestore(
                context,
                listOf(addonsSection),
                skipProfiles = true
            )
        }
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
