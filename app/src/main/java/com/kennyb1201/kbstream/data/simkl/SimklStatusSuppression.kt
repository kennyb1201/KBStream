package com.kennyb1201.kbstream.data.simkl

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import org.json.JSONObject

/**
 * Per-profile, durable hold/drop suppression for Continue Watching and
 * Upcoming (spec 2026-12-16, §3; Batch B1 sync).
 *
 * Active records are `key -> hold|dropped` with a per-key edit stamp; revives
 * leave a tombstone so a sibling's older active record cannot resurrect them.
 * The stored JSON remains backward-compatible with the old `key -> status`
 * string values.
 */
object SimklStatusSuppression {

    private const val TAG = "SIMKL_SUPPRESS"
    const val PREFS_BASE = "kbstream_simkl_status_suppression"
    private const val KEY_RECORDS = "simkl_status_suppression_v1"

    fun load(context: Context): Map<String, String> =
        SuppressionSyncRules.activeMap(loadRecords(context))

    fun load(context: Context, profileId: String?): Map<String, String> =
        SuppressionSyncRules.activeMap(loadRecords(context, profileId))

    fun loadRecords(context: Context): Map<String, SuppressionRecord> =
        loadRecords(context, null)

    fun loadRecords(
        context: Context,
        profileId: String?
    ): Map<String, SuppressionRecord> {
        val raw = prefs(context, profileId).getString(KEY_RECORDS, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key.isBlank()) continue
                    val value = json.opt(key)
                    when (value) {
                        is String -> {
                            val word = SimklStatusRules.reasonWord(value)
                            if (word != null) put(key, SuppressionRecord(status = word))
                        }
                        is JSONObject -> {
                            val removed = value.optBoolean("removed", false)
                            val status = value.optString("status", "")
                                .takeIf { it.isNotBlank() }
                            val stamp = value.optLong("stamp", 0L)
                            if (removed) {
                                put(key, SuppressionRecord(removed = true, stamp = stamp))
                            } else if (SimklStatusRules.reasonWord(status) != null) {
                                put(
                                    key,
                                    SuppressionRecord(
                                        status = SimklStatusRules.reasonWord(status),
                                        stamp = stamp
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }.onFailure {
            Log.w(TAG, "suppression blob unreadable: ${it.message}")
        }.getOrDefault(emptyMap()).filterValues { record ->
            !record.removed ||
                !com.kennyb1201.kbstream.data.sync.TombstoneHorizon.isExpired(record.stamp)
        }
    }

    /**
     * Records [status] as a hold/dropped suppression for every key in [keys].
     * Written before the remote status write is sent (optimistic local truth).
     */
    @Synchronized
    fun suppress(
        context: Context,
        keys: Collection<String>,
        status: String,
        atMs: Long = System.currentTimeMillis(),
        profileId: String? = null
    ): Boolean {
        val word = SimklStatusRules.reasonWord(status) ?: return false
        val clean = keys.mapNotNull { it.trim().takeIf(String::isNotBlank) }.toSet()
        if (clean.isEmpty()) return false
        val records = loadRecords(context, profileId).toMutableMap()
        clean.forEach { key ->
            records[key] = SuppressionRecord(status = word, stamp = atMs, removed = false)
        }
        persist(context, profileId, records)
        publish(context, profileId)
        return true
    }

    /** Clears the suppression for every key in [keys] (revive/mark-watched). */
    @Synchronized
    fun clear(
        context: Context,
        keys: Collection<String>,
        atMs: Long = System.currentTimeMillis(),
        profileId: String? = null
    ): Boolean {
        if (keys.isEmpty()) return false
        val records = loadRecords(context, profileId).toMutableMap()
        var changed = false
        keys.mapNotNull { it.trim().takeIf(String::isNotBlank) }.forEach { key ->
            val existing = records[key]
            if (existing != null && existing.isActive) {
                records[key] = SuppressionRecord(removed = true, stamp = atMs)
                changed = true
            }
        }
        if (changed) {
            persist(context, profileId, records)
            publish(context, profileId)
        }
        return changed
    }

    /** Batch B4: restore the exact pre-press suppression state for [keys]. */
    @Synchronized
    fun restore(
        context: Context,
        keys: Collection<String>,
        previous: Map<String, SuppressionRecord>,
        atMs: Long = System.currentTimeMillis(),
        profileId: String? = null
    ): Boolean {
        if (keys.isEmpty()) return false
        val records = loadRecords(context, profileId).toMutableMap()
        var changed = false
        keys.mapNotNull { it.trim().takeIf(String::isNotBlank) }.forEach { key ->
            val prior = previous[key]
            val restored = if (prior != null && !prior.removed &&
                SimklStatusRules.reasonWord(prior.status) != null
            ) {
                SuppressionRecord(status = prior.status, stamp = atMs, removed = false)
            } else {
                SuppressionRecord(removed = true, stamp = atMs)
            }
            if (records[key] != restored) {
                records[key] = restored
                changed = true
            }
        }
        if (changed) {
            persist(context, profileId, records)
            publish(context, profileId)
        }
        return changed
    }

    fun clearAll(context: Context, profileId: String? = null) {
        val records = loadRecords(context, profileId)
        if (records.isEmpty()) {
            prefs(context, profileId).edit().remove(KEY_RECORDS).apply()
            return
        }
        val now = System.currentTimeMillis()
        val tombstoned = records.mapValues { (_, record) ->
            if (record.isActive) SuppressionRecord(removed = true, stamp = now) else record
        }
        persist(context, profileId, tombstoned)
        publish(context, profileId)
    }

    /** Merge a sibling's per-key records; returns the number of changed keys. */
    @Synchronized
    fun mergeFromSync(
        context: Context,
        remote: Map<String, SuppressionRecord>,
        profileId: String? = null
    ): Int {
        if (remote.isEmpty()) return 0
        val local = loadRecords(context, profileId)
        val merged = SuppressionSyncRules.merge(local, remote)
        if (merged == local) return 0
        persist(context, profileId, merged)
        return merged.keys.count { key -> merged[key] != local[key] }
    }

    /** The suppression word for any of [keys], or null when not suppressed. */
    fun reasonFor(records: Map<String, String>, keys: Collection<String>): String? {
        keys.forEach { key ->
            records[key]?.let { if (SimklStatusRules.reasonWord(it) != null) return it }
        }
        return null
    }

    private fun persist(
        context: Context,
        profileId: String?,
        records: Map<String, SuppressionRecord>
    ) {
        val json = JSONObject()
        records.forEach { (key, record) ->
            if (record.removed && com.kennyb1201.kbstream.data.sync.TombstoneHorizon.isExpired(record.stamp)) {
                return@forEach
            }
            if (record.removed) {
                json.put(
                    key,
                    JSONObject()
                        .put("removed", true)
                        .put("stamp", record.stamp)
                )
            } else if (SimklStatusRules.reasonWord(record.status) != null) {
                json.put(
                    key,
                    JSONObject()
                        .put("status", SimklStatusRules.reasonWord(record.status))
                        .put("stamp", record.stamp)
                        .put("removed", false)
                )
            }
        }
        prefs(context, profileId).edit().putString(KEY_RECORDS, json.toString()).apply()
    }

    private fun publish(context: Context, profileId: String?) {
        val app = context.applicationContext
        runCatching {
            val payload = com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
                .buildStatusSuppression(app, profileId)
            SupabaseSync.enqueuePrefs(
                app,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_STATUS_SUPPRESSION,
                payload,
                profileId ?: ProfileStorage.activeProfileId(app)
            )
        }.onFailure { Log.w(TAG, "suppression sync enqueue failed: ${it.message}") }
    }

    private fun prefs(context: Context, profileId: String?) =
        Prefs.file(
            context.applicationContext,
            if (profileId != null) {
                ProfileStorage.prefsName(profileId, PREFS_BASE)
            } else {
                ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
            }
        )
}
