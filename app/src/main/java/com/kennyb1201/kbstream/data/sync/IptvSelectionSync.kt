package com.kennyb1201.kbstream.data.sync

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * H2: per-item merge for the IPTV selection sets (favorites, hidden channels,
 * hidden groups). A set is never one blob where a later push erases a sibling's
 * concurrent edit: every touched item carries its own edit time, removals keep
 * a timestamp as tombstones, and a pull chooses each item independently.
 */
object IptvSelectionSync {
    val SET_KEYS = listOf(
        "favorites",
        "hidden_channel_ids",
        "hidden_groups",
        // Batch C3: per-source enable/disable syncs per profile item-by-item.
        "disabled_source_urls"
    )

    /** Prefix of the SharedPreferences string that stores an item->time map. */
    const val META_PREFIX = "sync_item_times_"

    fun metaKey(setKey: String): String = META_PREFIX + setKey

    fun readTimes(prefs: SharedPreferences, setKey: String): Map<String, Long> {
        val raw = prefs.getString(metaKey(setKey), null) ?: return emptyMap()
        val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return emptyMap()
        return obj.mapNotNull { (key, value) ->
            value.jsonPrimitive.longOrNull?.let { key to it }
        }.toMap()
    }

    private fun writeTimes(prefs: SharedPreferences, setKey: String, times: Map<String, Long>) {
        val raw = buildJsonObject {
            times.toSortedMap().forEach { (key, value) -> put(key, JsonPrimitive(value)) }
        }.toString()
        prefs.edit().putString(metaKey(setKey), raw).apply()
    }

    /**
     * Record the touched items after a local edit. Added and removed ids both
     * get [now]; removed ids stay in the map as tombstones so a stale remote
     * list cannot bring them back.
     */
    fun recordEdit(
        prefs: SharedPreferences,
        setKey: String,
        before: Set<String>,
        after: Set<String>,
        now: Long = System.currentTimeMillis()
    ) {
        val touched = (before - after) + (after - before)
        if (touched.isEmpty()) return
        val times = readTimes(prefs, setKey).toMutableMap()
        touched.forEach { times[it] = now }
        writeTimes(prefs, setKey, times)
    }

    /** Record one item's edit time directly (for callers with a single delta). */
    fun recordItem(
        prefs: SharedPreferences,
        setKey: String,
        item: String,
        now: Long = System.currentTimeMillis()
    ) {
        val times = readTimes(prefs, setKey).toMutableMap()
        times[item] = now
        writeTimes(prefs, setKey, times)
    }

    /**
     * Merge local and remote sets item by item. [remoteStamp] is the payload's
     * `updatedAt`, used only for items an older sender did not timestamp.
     */
    fun mergeSet(
        localSet: Set<String>,
        localTimes: Map<String, Long>,
        remoteSet: Set<String>,
        remoteTimes: Map<String, Long>,
        remoteStamp: Long
    ): Set<String> {
        val ids = localSet + remoteSet + localTimes.keys + remoteTimes.keys
        val merged = mutableSetOf<String>()
        ids.forEach { id ->
            val localTime = localTimes[id] ?: 0L
            val remoteTime = remoteTimes[id]
                ?: if (id in remoteSet) remoteStamp else 0L
            val present = when {
                remoteTime > localTime -> id in remoteSet
                localTime > remoteTime -> id in localSet
                // Equal timestamps: keep the item if either side has it. A
                // deliberate removal always carries a newer tombstone time.
                else -> id in localSet || id in remoteSet
            }
            if (present) merged += id
        }
        return merged
    }

    /** Merge timestamps for both payload and local tombstones. */
    fun mergeTimes(
        localTimes: Map<String, Long>,
        remoteTimes: Map<String, Long>
    ): Map<String, Long> {
        val merged = localTimes.toMutableMap()
        remoteTimes.forEach { (id, time) ->
            val current = merged[id] ?: 0L
            if (time > current) merged[id] = time
        }
        return merged
    }

    fun newestTime(prefs: SharedPreferences, setKey: String): Long =
        readTimes(prefs, setKey).values.maxOrNull() ?: 0L

    fun encodeTimes(times: Map<String, Long>): String = buildJsonObject {
        times.toSortedMap().forEach { (key, value) -> put(key, JsonPrimitive(value)) }
    }.toString()

    fun decodeTimes(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return emptyMap()
        return obj.mapNotNull { (key, value) ->
            value.jsonPrimitive.contentOrNull?.toLongOrNull()?.let { key to it }
        }.toMap()
    }

    /** Write a merged set and its merged timestamp map in one commit. */
    fun writeMerged(
        prefs: SharedPreferences,
        setKey: String,
        set: Set<String>,
        times: Map<String, Long>
    ) {
        val raw = encodeTimes(times)
        prefs.edit()
            .putStringSet(setKey, set)
            .putString(metaKey(setKey), raw)
            .apply()
    }
}
