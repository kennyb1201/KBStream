package com.kennyb1201.kbstream.ui.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Merged-result segment cache (spec 2026-12-16, F2).
 *
 * Only the post-merge network stamps are stored here; chapter-derived stamps
 * belong to the file and are merged on top per playback. Memory is an
 * access-order LRU of 256 entries; disk is a versioned JSON envelope in the
 * app's cache directory, capped at ~2 MB with oldest-first eviction. A corrupt
 * or unreadable entry is a miss, never a crash.
 */
internal object IntroDbCache {

    private const val FILE_NAME = "introdb_segments_v1.json"
    private const val ENVELOPE_VERSION_KEY = "v"
    private const val ENVELOPE_CHAIN_KEY = "chain"
    private const val ENVELOPE_ENTRIES_KEY = "entries"

    private val lock = Any()

    /** Access-order (true) so the eldest entry is evicted first. */
    private val memory = object : LinkedHashMap<String, IntroDbCacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, IntroDbCacheEntry>?): Boolean =
            size > INTRO_DB_CACHE_MAX_ENTRIES
    }

    fun get(
        context: Context,
        key: String,
        nowMs: Long = System.currentTimeMillis()
    ): IntroDbCacheHit? = synchronized(lock) {
        memory[key]?.let { entry ->
            if (!entry.isExpired(nowMs)) return@synchronized hitFor(entry)
            memory.remove(key)
        }
        val entries = readDiskLocked(context)
        val raw = entries[key] ?: return@synchronized null
        if (raw.isExpired(nowMs)) {
            entries.remove(key)
            writeDiskLocked(context, entries)
            return@synchronized null
        }
        memory[key] = raw
        hitFor(raw)
    }

    fun put(
        context: Context,
        key: String,
        entry: IntroDbCacheEntry,
        nowMs: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        memory[key] = entry
        val entries = readDiskLocked(context)
        entries[key] = entry
        entries.entries.removeAll { (_, value) -> value.isExpired(nowMs) }
        writeDiskLocked(context, entries)
    }

    /** A prefetched entry is served once as `cache=prefetch`; later plays are `cache=hit`. */
    fun markPrefetchConsumed(
        context: Context,
        key: String,
        nowMs: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        val entry = memory[key] ?: return@synchronized
        if (!entry.prefetched) return@synchronized
        val updated = entry.copy(prefetched = false)
        memory[key] = updated
        val entries = readDiskLocked(context)
        if (entries.containsKey(key)) {
            entries[key] = updated
            writeDiskLocked(context, entries)
        }
    }

    /** Test/diagnostic hook: forget every cached answer. */
    fun clear(context: Context? = null) = synchronized(lock) {
        memory.clear()
        if (context != null) runCatching { diskFile(context).delete() }
        Unit
    }

    private fun hitFor(entry: IntroDbCacheEntry): IntroDbCacheHit = when {
        entry.stamps.isEmpty() -> IntroDbCacheHit(entry, "negative")
        entry.prefetched -> IntroDbCacheHit(entry, "prefetch")
        else -> IntroDbCacheHit(entry, "hit")
    }

    private fun diskFile(context: Context): File =
        File(context.applicationContext.cacheDir, FILE_NAME)

    private fun readDiskLocked(context: Context): LinkedHashMap<String, IntroDbCacheEntry> {
        val out = LinkedHashMap<String, IntroDbCacheEntry>()
        val raw = runCatching {
            val file = diskFile(context)
            if (!file.isFile) return@runCatching null
            file.readText(Charsets.UTF_8)
        }.getOrNull() ?: return out
        if (raw.isBlank()) return out
        runCatching {
            val root = JSONObject(raw)
            if (root.optInt(ENVELOPE_VERSION_KEY, -1) != INTRO_DB_CACHE_VERSION) return out
            if (root.optInt(ENVELOPE_CHAIN_KEY, -1) != INTRO_DB_CHAIN_VERSION) return out
            val entries = root.optJSONObject(ENVELOPE_ENTRIES_KEY) ?: return out
            val keys = entries.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = entries.optJSONObject(key) ?: continue
                decodeEntry(obj)?.let { out[key] = it }
            }
        }
        return out
    }

    private fun writeDiskLocked(
        context: Context,
        entries: LinkedHashMap<String, IntroDbCacheEntry>
    ) {
        runCatching {
            // Oldest-first eviction until the serialized blob fits the cap.
            val working = LinkedHashMap(entries)
            var encoded = encodeEnvelope(working)
            while (encoded.length > INTRO_DB_CACHE_MAX_BYTES && working.isNotEmpty()) {
                val oldest = working.entries.minByOrNull { it.value.createdAtMs } ?: break
                working.remove(oldest.key)
                encoded = encodeEnvelope(working)
            }
            if (encoded.toByteArray(Charsets.UTF_8).size > INTRO_DB_CACHE_MAX_BYTES) return@runCatching
            diskFile(context).writeText(encoded, Charsets.UTF_8)
        }
    }

    private fun encodeEnvelope(entries: Map<String, IntroDbCacheEntry>): String {
        val root = JSONObject()
        root.put(ENVELOPE_VERSION_KEY, INTRO_DB_CACHE_VERSION)
        root.put(ENVELOPE_CHAIN_KEY, INTRO_DB_CHAIN_VERSION)
        val jEntries = JSONObject()
        entries.forEach { (key, entry) ->
            jEntries.put(key, encodeEntry(entry))
        }
        root.put(ENVELOPE_ENTRIES_KEY, jEntries)
        return root.toString()
    }

    private fun encodeEntry(entry: IntroDbCacheEntry): JSONObject {
        val obj = JSONObject()
        obj.put("createdAtMs", entry.createdAtMs)
        obj.put("ttlMs", entry.ttlMs)
        obj.put("prefetched", entry.prefetched)
        val stamps = JSONArray()
        entry.stamps.forEach { stamp ->
            val row = JSONObject()
            row.put("startMs", stamp.startMs)
            if (stamp.endMs != null) row.put("endMs", stamp.endMs) else row.put("endMs", JSONObject.NULL)
            row.put("type", stamp.type.name)
            if (stamp.confidence != null) row.put("confidence", stamp.confidence) else row.put("confidence", JSONObject.NULL)
            row.put("source", stamp.source.name)
            if (stamp.skipId != null) row.put("skipId", stamp.skipId) else row.put("skipId", JSONObject.NULL)
            stamps.put(row)
        }
        obj.put("stamps", stamps)
        val filled = JSONArray()
        introDbFilledKinds(entry.stamps).forEach { (kind, source) ->
            val pair = JSONArray()
            pair.put(kind.name)
            pair.put(source.name)
            filled.put(pair)
        }
        obj.put("filled", filled)
        return obj
    }

    private fun decodeEntry(obj: JSONObject): IntroDbCacheEntry? {
        return runCatching {
            val createdAt = obj.optLong("createdAtMs", Long.MIN_VALUE)
            val ttlMs = obj.optLong("ttlMs", -1L)
            if (createdAt == Long.MIN_VALUE || ttlMs <= 0L) return@runCatching null
            val stampsArr = obj.optJSONArray("stamps") ?: return@runCatching null
            val stamps = ArrayList<IntroDbStamp>(stampsArr.length())
            for (i in 0 until stampsArr.length()) {
                val row = stampsArr.optJSONObject(i) ?: return@runCatching null
                val type = runCatching {
                    IntroDbMarkerType.valueOf(row.optString("type"))
                }.getOrNull() ?: return@runCatching null
                val source = runCatching {
                    IntroDbSource.valueOf(row.optString("source"))
                }.getOrNull() ?: return@runCatching null
                val startMs = row.optLong("startMs", Long.MIN_VALUE)
                if (startMs == Long.MIN_VALUE) return@runCatching null
                val endMs = if (row.isNull("endMs")) null else row.optLong("endMs")
                val confidence = if (row.isNull("confidence")) null else row.optDouble("confidence")
                val skipId = if (row.isNull("skipId")) null else row.optString("skipId").takeIf { it.isNotBlank() }
                stamps += IntroDbStamp(
                    startMs = startMs,
                    endMs = endMs,
                    type = type,
                    confidence = confidence,
                    source = source,
                    skipId = skipId
                )
            }
            IntroDbCacheEntry(
                createdAtMs = createdAt,
                ttlMs = ttlMs,
                stamps = stamps,
                prefetched = obj.optBoolean("prefetched", false)
            )
        }.getOrNull()
    }
}
