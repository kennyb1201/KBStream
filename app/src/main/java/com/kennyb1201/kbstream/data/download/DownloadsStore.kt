package com.kennyb1201.kbstream.data.download

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The download records, and the two download toggles, on this device only.
 *
 * ## Why this is its own prefs file, and not two keys in AppPreferences
 *
 * Three separate rules say the same thing from three directions, and one file
 * satisfies all three by construction:
 *
 *  - downloads are DEVICE state, so they must not sync (§2.5, §8). The sync
 *    payload is an allow-list of key names ([com.kennyb1201.kbstream.data.sync
 *    .PrefsPayloadBuilder.SYNCED_PREF_KEYS]), and none of these names is on it -
 *    and nothing here is in the player-prefs file that builder reads;
 *  - the toggles must not appear in any Supabase blob either (§8);
 *  - and neither the records nor the toggles may ride a PROFILE EXPORT.
 *    [com.kennyb1201.kbstream.data.backup.BackupManager] exports the whole
 *    `kbstream_player_prefs` file key-by-key - every key in it, without an
 *    allow-list - so a toggle stored there would be carried in every backup the
 *    viewer makes, with no further code change needed and nothing to notice it.
 *    This file is not one BackupManager knows about, which is what makes the
 *    exclusion structural instead of a promise.
 *
 * Scoping follows every other preference in the app: `ProfileStorage.prefsName`
 * puts this file's name behind the active profile, so a profile switch shows only
 * that profile's downloads, and a profile's records go away with the profile
 * (ProfileManager's wipe clears every preference namespace it owns). "Device
 * local" here means "not synced", exactly as it does for the device-local
 * display prefs beside it in Settings.
 *
 * ## Writes are locked and profile-captured
 *
 * Every public entry point resolves the owning profile ONCE at its start and
 * then reads, merges and writes only that profile's file under one lock per
 * store. A progress tick or a refresh that was started on one profile therefore
 * cannot overwrite the profile that became active while it was working, and two
 * concurrent read-modify-writes cannot lose each other's records. Durability
 * writes use [SharedPreferences.Editor.commit] and report refusal; callers that
 * care retry or surface it instead of ignoring a failed write.
 */
object DownloadsStore {

    /**
     * The preference file's base name. Public so the isolation test can assert it
     * is not one of the files a profile export carries, and that no key of it is
     * on the sync allow-list - the two rules that make a download impossible to
     * carry off this phone.
     */
    const val PREFS_NAME = "kbstream_downloads"

    internal const val KEY_RECORDS = "records_json"

    /**
     * Where the first blob this build could not read is kept, before a write
     * replaces it. See [preserveUnreadableBlob].
     */
    internal const val KEY_RECORDS_UNREADABLE = "records_json_unreadable"

    internal const val KEY_DOWNLOAD_OVER_CELLULAR = "download_over_cellular"
    internal const val KEY_DELETE_AFTER_FINISH = "delete_after_finish"

    /**
     * When the platform's `dataSync` budget last ran out, or 0 for never.
     *
     * Device-local and per-profile like every other download preference: it
     * describes one phone's system load, and it must never travel in a profile
     * export or a sync row. See [DownloadBudget] for what reads it.
     */
    internal const val KEY_BUDGET_EXHAUSTED_AT = "budget_exhausted_at"

    private const val TAG = "DOWNLOADS"

    private val json = Json {
        // A field a future build stops writing must not make an existing file
        // unreadable: the record is still worth listing and playing.
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val serializer = ListSerializer(DownloadRecord.serializer())

    /** One lock per preference file, so read-modify-write is atomic per profile. */
    private val locks = ConcurrentHashMap<String, Any>()

    private fun lockFor(prefsName: String): Any = locks.getOrPut(prefsName) { Any() }

    private fun prefsNameFor(profileId: String?): String =
        if (profileId.isNullOrBlank()) PREFS_NAME
        else ProfileStorage.prefsName(profileId, PREFS_NAME)

    private fun prefsFor(context: Context, profileId: String?): SharedPreferences =
        Prefs.file(context, prefsNameFor(profileId))

    /** Profile id encoded in a download-store preference name, or null for legacy. */
    private fun profileIdOfPrefsName(name: String): String? = when {
        name == PREFS_NAME -> null
        name.endsWith(".$PREFS_NAME") -> name.removeSuffix(".$PREFS_NAME").takeIf { it.isNotBlank() }
        else -> null
    }

    private fun isDownloadStoreName(name: String): Boolean =
        name == PREFS_NAME || name.endsWith(".$PREFS_NAME")

    /** A record together with the namespace that owns it. */
    data class LocatedDownload(
        /** The store's owning profile id; null is the legacy/global store. */
        val profileId: String?,
        val record: DownloadRecord
    )

    /** Every record for the active profile, newest enqueue first. */
    fun records(context: Context): List<DownloadRecord> {
        val profileId = ProfileStorage.activeProfileId(context)
        return recordsForProfile(context, profileId)
    }

    /**
     * Every record for ONE NAMED profile, whoever is active.
     *
     * Needed by exactly one caller: a profile being DELETED has to give up its
     * downloads whether or not it is the profile on screen, and the wipe that
     * follows cannot read a store whose records it is about to clear.
     */
    fun recordsFor(context: Context, profileId: String): List<DownloadRecord> {
        if (profileId.isBlank()) return emptyList()
        return recordsForProfile(context, profileId)
    }

    /** Every record for a captured profile namespace (null = legacy/global). */
    fun recordsForProfile(context: Context, profileId: String?): List<DownloadRecord> {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            read(Prefs.file(context, name))
        }
    }

    /**
     * Every record across every profile namespace.
     *
     * Used by the orphan sweep: ownership is profile-blind there, so a record in
     * ANY profile protects its bytes. The returned records are only used for ids
     * and never for a title in a log line.
     */
    fun allRecords(context: Context): List<DownloadRecord> =
        allLocated(context).map { it.record }

    /**
     * Same profile-blind scan as [allRecords], but each record also carries the
     * store namespace that owns it - the authority for cellular/budget rules,
     * even when a legacy record's own profileId field is null (Batch B).
     */
    fun allLocated(context: Context): List<LocatedDownload> {
        val out = LinkedHashMap<String, LocatedDownload>()
        val names = Prefs.names(context).filter(::isDownloadStoreName)
        names.forEach { name ->
            val owner = profileIdOfPrefsName(name)
            val records = synchronized(lockFor(name)) {
                read(Prefs.file(context, name))
            }
            records.forEach { record -> out.putIfAbsent(record.id, LocatedDownload(owner, record)) }
        }
        return out.values.toList()
    }

    /** Finds a record by its opaque id across every profile namespace. */
    fun locate(context: Context, id: String): LocatedDownload? {
        if (id.isBlank()) return null
        val names = Prefs.names(context).filter(::isDownloadStoreName)
        names.forEach { name ->
            val records = synchronized(lockFor(name)) {
                read(Prefs.file(context, name))
            }
            records.firstOrNull { it.id == id }?.let { record ->
                return LocatedDownload(profileIdOfPrefsName(name), record)
            }
        }
        return null
    }

    private fun read(prefs: SharedPreferences): List<DownloadRecord> {
        val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        runCatching { json.decodeFromString(serializer, raw) }
            .onSuccess { decoded -> return decoded.sortedByDescending { it.addedAt } }
        // The blob did not decode as a whole list. It used to become the same
        // empty list a fresh install has - and because EVERY download event
        // persists a merge (see [DownloadsManager.refresh]), the next pause,
        // completion or delete wrote that emptiness back, so one unreadable blob
        // meant the whole queue was gone for good (audit C1, 2026-10-27). What
        // it decodes to IN PIECES is now what it reads as: a blob truncated
        // mid-write - the shape `apply()` racing a process death leaves - loses
        // its tail instead of everything.
        val repaired = repairedRecords(prefs, raw)
        Log.w(
            TAG,
            "download records blob could not be read as a list; salvaged ${repaired.size}"
        )
        return repaired.sortedByDescending { it.addedAt }
    }

    /**
     * Everything this store can still say about its records when the live blob
     * is unreadable.
     *
     * Two sources, because a half-read blob is not the only thing a damaged
     * store holds:
     *
     *  1. what salvages out of the live blob; and
     *  2. the records the PRESERVED copy ([KEY_RECORDS_UNREADABLE]) still names
     *     and the live blob no longer does - the orphans an earlier build left
     *     when it wrote a salvaged subset straight back over the damage.
     *
     * The live blob wins a collision, since it is the newer of the two, and the
     * preserved copy is only consulted while the live blob is unreadable: once
     * it reads again the app's own list is the truth, or a download the viewer
     * deleted would come back on the next read.
     */
    internal fun repairedRecords(
        prefs: SharedPreferences,
        raw: String
    ): List<DownloadRecord> {
        val kept = LinkedHashMap<String, DownloadRecord>()
        salvageRecords(raw).forEach { kept[it.id] = it }
        val preserved = prefs.getString(KEY_RECORDS_UNREADABLE, null)
        if (!preserved.isNullOrBlank()) {
            salvageRecords(preserved).forEach { orphan -> kept.putIfAbsent(orphan.id, orphan) }
        }
        return kept.values.toList()
    }

    /**
     * Every record that still decodes out of a blob the LIST decoder rejected.
     *
     * Each top-level `{...}` group is offered to the record decoder on its own,
     * so a blob whose tail was cut off - or whose one bad record has a value no
     * build understands - gives up only what is actually unreadable. The brace
     * walk respects strings and escapes, because a record's own text (a title, a
     * description) contains both braces and quotes.
     */
    internal fun salvageRecords(raw: String): List<DownloadRecord> {
        val out = ArrayList<DownloadRecord>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        raw.forEachIndexed { index, character ->
            if (inString) {
                when {
                    escaped -> escaped = false
                    character == '\\' -> escaped = true
                    character == '"' -> inString = false
                }
                return@forEachIndexed
            }
            when (character) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = index
                    depth++
                }

                '}' -> {
                    if (depth > 0) depth--
                    if (depth == 0 && start >= 0) {
                        runCatching {
                            json.decodeFromString(
                                DownloadRecord.serializer(),
                                raw.substring(start, index + 1)
                            )
                        }.getOrNull()?.let(out::add)
                        start = -1
                    }
                }
            }
        }
        return out
    }

    /** Writes one record, replacing the record with the same id when there is one. */
    fun put(context: Context, record: DownloadRecord): Boolean {
        val profileId = ProfileStorage.activeProfileId(context)
        return putForProfile(context, profileId, record)
    }

    /** Writes one record into a captured profile namespace. */
    fun putForProfile(context: Context, profileId: String?, record: DownloadRecord): Boolean {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            val target = Prefs.file(context, name)
            val raw = target.getString(KEY_RECORDS, null)
            if (!raw.isNullOrBlank() &&
                runCatching { json.decodeFromString(serializer, raw) }.isFailure
            ) {
                // Do not replace an unreadable blob from a direct single-record
                // put; the guard below compares against what the caller intended,
                // not the repaired superset, so refuse the rewrite instead.
                return false
            }
            val current = read(target)
            val next = if (current.any { it.id == record.id }) {
                current.map { if (it.id == record.id) record else it }
            } else {
                current + record
            }
            writeLocked(target, next, emptySet())
        }
    }

    /**
     * Replaces the stored records, keeping an unreadable blob first.
     *
     * An unreadable blob does not stop the store working - a downloads store
     * that refused every write could not list a new download either, so the
     * feature would be dead until the viewer cleared app data - but it does stop
     * the store LOSING anything. Before a write replaces a blob this build could
     * not read, the records recoverable from it ([repairedRecords], which
     * includes the preserved copy) are compared with the list about to be
     * written; if any of them would disappear, nothing is written and the blob
     * stays exactly as it was, so the next read and the next attempt see the
     * same queue.
     *
     * [droppedIds] is the one thing a caller may lose on purpose: a delete
     * names the record it is removing, so an explicit delete still works on a
     * damaged store while an incidental merge overwrite cannot swallow a row.
     *
     * @return false when the write was refused, so a caller that cares can say
     *   so; the manager's refresh is written to a superset of what it read and
     *   therefore never trips this.
     */
    fun putAll(
        context: Context,
        records: List<DownloadRecord>,
        droppedIds: Set<String> = emptySet()
    ): Boolean {
        val profileId = ProfileStorage.activeProfileId(context)
        return putAllForProfile(context, profileId, records, droppedIds)
    }

    /** [putAll] for a captured profile namespace (null = legacy/global). */
    fun putAllForProfile(
        context: Context,
        profileId: String?,
        records: List<DownloadRecord>,
        droppedIds: Set<String> = emptySet()
    ): Boolean {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            writeLocked(Prefs.file(context, name), records, droppedIds)
        }
    }

    /**
     * Atomic read-modify-write of one profile's records under its store lock.
     *
     * The transform receives the CURRENT stored list, never a copy a caller
     * read earlier, which is what makes interleaved progress ticks and profile
     * switches unable to drop a record.
     */
    fun mutateForProfile(
        context: Context,
        profileId: String?,
        droppedIds: Set<String> = emptySet(),
        transform: (List<DownloadRecord>) -> List<DownloadRecord>
    ): Boolean {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            val target = Prefs.file(context, name)
            val current = read(target)
            val next = transform(current)
            if (next == current && droppedIds.isEmpty()) return true
            writeLocked(target, next, droppedIds)
        }
    }

    /**
     * The locked write behind [putAllForProfile] and [mutateForProfile].
     *
     * The loss guard runs under the same lock as the read that produced the
     * list, so a concurrent write cannot slip a record between check and write.
     * `commit()` is used because this is the durability boundary: a record that
     * only reached `apply()` can be lost if the process dies right after an
     * enqueue, leaving the downloader index without its owning record (an
     * orphan).
     */
    private fun writeLocked(
        target: SharedPreferences,
        records: List<DownloadRecord>,
        droppedIds: Set<String>
    ): Boolean {
        preserveUnreadableBlob(target)
        if (wouldLoseRecords(target, records, droppedIds)) return false
        val encoded = json.encodeToString(serializer, records)
        repeat(2) { attempt ->
            val ok = runCatching {
                target.edit().putString(KEY_RECORDS, encoded).commit()
            }.getOrDefault(false)
            if (ok) return true
            Log.w(TAG, "download records write refused (attempt ${attempt + 1})")
        }
        return false
    }

    /** The loss guard behind [writeLocked]. Kept separate so it can be tested directly. */
    internal fun wouldLoseRecords(
        prefs: SharedPreferences,
        records: List<DownloadRecord>,
        droppedIds: Set<String>
    ): Boolean {
        val raw = prefs.getString(KEY_RECORDS, null)
        if (raw.isNullOrBlank()) return false
        if (runCatching { json.decodeFromString(serializer, raw) }.isSuccess) return false
        val recoverable = repairedRecords(prefs, raw)
            .map { it.id }
            .filterNot { it in droppedIds }
            .toSet()
        val incoming = records.mapTo(HashSet()) { it.id }
        val lost = recoverable - incoming
        if (lost.isEmpty()) return false
        Log.w(
            TAG,
            "refused to write download records: ${lost.size} record(s) in the unreadable blob " +
                "would be lost (${lost.take(3).joinToString()})"
        )
        return true
    }

    /**
     * Keeps the FIRST blob this build could not read, before a write replaces it.
     *
     * One copy, and only the first: a later unreadable blob is the same data as
     * far as a repair is concerned, and overwriting the kept copy with it would
     * be the same silent loss one step removed.
     */
    private fun preserveUnreadableBlob(prefs: SharedPreferences) {
        val raw = prefs.getString(KEY_RECORDS, null)
        if (raw.isNullOrBlank()) return
        if (runCatching { json.decodeFromString(serializer, raw) }.isSuccess) return
        if (prefs.getString(KEY_RECORDS_UNREADABLE, null) != null) return
        val kept = runCatching {
            prefs.edit().putString(KEY_RECORDS_UNREADABLE, raw).commit()
        }.getOrDefault(false)
        if (!kept) Log.w(TAG, "could not keep the unreadable records blob")
    }

    /** Drops one record. A deleted download leaves no tombstone, see [DownloadState.DELETED]. */
    fun remove(context: Context, id: String): Boolean {
        val profileId = ProfileStorage.activeProfileId(context)
        return removeForProfile(context, profileId, id)
    }

    /** Drops one record from a captured profile namespace. */
    fun removeForProfile(context: Context, profileId: String?, id: String): Boolean {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            val target = Prefs.file(context, name)
            val current = read(target)
            if (current.none { it.id == id }) return true
            // Named as dropped, not merely missing: on a damaged store the guard
            // in [writeLocked] would otherwise read a delete as an accidental loss.
            writeLocked(target, current.filterNot { it.id == id }, droppedIds = setOf(id))
        }
    }

    /** Drops every record for the active profile. The bytes are the manager's business. */
    fun clear(context: Context) {
        val profileId = ProfileStorage.activeProfileId(context)
        clearForProfile(context, profileId)
    }

    /** Drops every record for a captured profile namespace. */
    fun clearForProfile(context: Context, profileId: String?) {
        val name = prefsNameFor(profileId)
        synchronized(lockFor(name)) {
            runCatching { Prefs.file(context, name).edit().remove(KEY_RECORDS).commit() }
        }
    }

    /**
     * Whether a download may use a metered connection. OFF by default: the app's
     * standing cellular caution is that a phone on a data plan is not asked to
     * spend it without being told to, and a download is the single largest thing
     * this app can start spending it on.
     */
    fun getDownloadOverCellular(context: Context): Boolean {
        val profileId = ProfileStorage.activeProfileId(context)
        return getDownloadOverCellularForProfile(context, profileId)
    }

    fun getDownloadOverCellularForProfile(context: Context, profileId: String?): Boolean {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            Prefs.file(context, name).getBoolean(KEY_DOWNLOAD_OVER_CELLULAR, false)
        }
    }

    fun setDownloadOverCellular(context: Context, enabled: Boolean) {
        val profileId = ProfileStorage.activeProfileId(context)
        setDownloadOverCellularForProfile(context, profileId, enabled)
    }

    fun setDownloadOverCellularForProfile(context: Context, profileId: String?, enabled: Boolean) {
        val name = prefsNameFor(profileId)
        synchronized(lockFor(name)) {
            val ok = runCatching {
                Prefs.file(context, name).edit()
                    .putBoolean(KEY_DOWNLOAD_OVER_CELLULAR, enabled).commit()
            }.getOrDefault(false)
            if (!ok) Log.w(TAG, "download cellular toggle write refused")
        }
    }

    /**
     * Whether a download is deleted once the title it holds is fully watched.
     *
     * OFF by default, and the deletion is deliberately not part of playback: the
     * player files the completion and the download goes afterwards, so a viewer
     * who finishes an episode and immediately wants it again still has it for
     * that moment (spec §4.5).
     */
    fun getDeleteAfterFinish(context: Context): Boolean {
        val profileId = ProfileStorage.activeProfileId(context)
        return getDeleteAfterFinishForProfile(context, profileId)
    }

    fun getDeleteAfterFinishForProfile(context: Context, profileId: String?): Boolean {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            Prefs.file(context, name).getBoolean(KEY_DELETE_AFTER_FINISH, false)
        }
    }

    fun setDeleteAfterFinish(context: Context, enabled: Boolean) {
        val profileId = ProfileStorage.activeProfileId(context)
        setDeleteAfterFinishForProfile(context, profileId, enabled)
    }

    fun setDeleteAfterFinishForProfile(context: Context, profileId: String?, enabled: Boolean) {
        val name = prefsNameFor(profileId)
        synchronized(lockFor(name)) {
            val ok = runCatching {
                Prefs.file(context, name).edit()
                    .putBoolean(KEY_DELETE_AFTER_FINISH, enabled).commit()
            }.getOrDefault(false)
            if (!ok) Log.w(TAG, "download delete-after-finish toggle write refused")
        }
    }

    /** When the platform's background budget last ran out; 0 for never. */
    fun budgetExhaustedAt(context: Context): Long {
        val profileId = ProfileStorage.activeProfileId(context)
        return budgetExhaustedAtForProfile(context, profileId)
    }

    fun budgetExhaustedAtForProfile(context: Context, profileId: String?): Long {
        val name = prefsNameFor(profileId)
        return synchronized(lockFor(name)) {
            runCatching {
                Prefs.file(context, name).getLong(KEY_BUDGET_EXHAUSTED_AT, 0L)
            }.getOrDefault(0L)
        }
    }

    /** Records that the platform stopped the service for the day. */
    fun markBudgetExhausted(context: Context, atMs: Long) {
        val profileId = ProfileStorage.activeProfileId(context)
        markBudgetExhaustedForProfile(context, profileId, atMs)
    }

    fun markBudgetExhaustedForProfile(context: Context, profileId: String?, atMs: Long) {
        val name = prefsNameFor(profileId)
        synchronized(lockFor(name)) {
            val ok = runCatching {
                Prefs.file(context, name).edit()
                    .putLong(KEY_BUDGET_EXHAUSTED_AT, atMs).commit()
            }.getOrDefault(false)
            if (!ok) Log.w(TAG, "budget exhausted stamp write refused")
        }
    }

    /**
     * Forgets the timeout stamp.
     *
     * Called when a viewer's own action (Resume, or a new download) shows intent
     * after a timeout, and on a launch that is allowed to resume again.
     */
    fun clearBudgetExhausted(context: Context) {
        val profileId = ProfileStorage.activeProfileId(context)
        clearBudgetExhaustedForProfile(context, profileId)
    }

    fun clearBudgetExhaustedForProfile(context: Context, profileId: String?) {
        val name = prefsNameFor(profileId)
        synchronized(lockFor(name)) {
            runCatching {
                Prefs.file(context, name).edit().remove(KEY_BUDGET_EXHAUSTED_AT).commit()
            }
        }
    }
}
