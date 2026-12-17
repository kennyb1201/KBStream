package com.kennyb1201.kbstream.data.simkl

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import org.json.JSONObject

/**
 * Per-profile, durable hold/drop suppression for Continue Watching and
 * Upcoming (spec 2026-12-16, §3).
 *
 * Explicit hold/drop in KBStream hides the title locally across every leg
 * until revive, mark-watched or explicit Watching. It writes nothing to other
 * trackers. Simkl-only holds discovered on read do NOT create a record here:
 * they only stay out of the Simkl leg's own contribution.
 *
 * Stored in a profile-scoped prefs file as `key -> hold|dropped`. Keys are all
 * id flavours the card carries, so a rebuild from another leg still matches.
 */
object SimklStatusSuppression {

    private const val TAG = "SIMKL_SUPPRESS"
    private const val PREFS_BASE = "kbstream_simkl_status_suppression"
    private const val KEY_RECORDS = "simkl_status_suppression_v1"

    fun load(context: Context): Map<String, String> {
        val raw = prefs(context).getString(KEY_RECORDS, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key, "").trim().lowercase()
                    if (key.isNotBlank() && SimklStatusRules.reasonWord(value) != null) {
                        put(key, value)
                    }
                }
            }
        }.onFailure {
            Log.w(TAG, "suppression blob unreadable: ${it.message}")
        }.getOrDefault(emptyMap())
    }

    /**
     * Records [status] as a hold/dropped suppression for every key in [keys].
     * Written before the remote status write is sent (optimistic local truth).
     */
    @Synchronized
    fun suppress(
        context: Context,
        keys: Collection<String>,
        status: String
    ): Boolean {
        val word = SimklStatusRules.reasonWord(status) ?: return false
        val clean = keys.mapNotNull { it.trim().takeIf(String::isNotBlank) }.toSet()
        if (clean.isEmpty()) return false
        val records = load(context).toMutableMap()
        clean.forEach { records[it] = word }
        persist(context, records)
        return true
    }

    /** Clears the suppression for every key in [keys] (revive/mark-watched). */
    @Synchronized
    fun clear(context: Context, keys: Collection<String>): Boolean {
        if (keys.isEmpty()) return false
        val records = load(context).toMutableMap()
        var changed = false
        keys.forEach { key -> if (records.remove(key) != null) changed = true }
        if (changed) persist(context, records)
        return changed
    }

    fun clearAll(context: Context) {
        prefs(context).edit().remove(KEY_RECORDS).apply()
    }

    /** The suppression word for any of [keys], or null when not suppressed. */
    fun reasonFor(records: Map<String, String>, keys: Collection<String>): String? {
        keys.forEach { key ->
            records[key]?.let { if (SimklStatusRules.reasonWord(it) != null) return it }
        }
        return null
    }

    private fun persist(context: Context, records: Map<String, String>) {
        val json = JSONObject()
        records.forEach { (key, value) -> json.put(key, value) }
        prefs(context).edit().putString(KEY_RECORDS, json.toString()).apply()
    }

    private fun prefs(context: Context) =
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
        )
}
