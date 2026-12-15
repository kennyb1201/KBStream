package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap

/**
 * Cache for the extended TVDB records used by F7-F21 (spec 2026-12-14).
 *
 * Profile-scoped like every TVDB cache: a profile with different credentials
 * must not read another profile's TVDB answers. Same 24h memory / 7d disk TTL
 * as the order catalogue; raw JSON is stored so an old row still parses when a
 * field is added. Nothing here stores or logs a credential.
 */
internal object TvdbExtrasStore {

    private const val PREFS = "kbstream_tvdb_extras"

    private const val KEY_PREFIX = "extras_"
    private const val KEY_AT_PREFIX = "extras_at_"

    private val memory = ConcurrentHashMap<String, TvdbExtrasCacheEntry>()

    private fun prefs(context: Context) =
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, PREFS)
        )

    private fun memKey(context: Context, key: String): String =
        (ProfileStorage.activeProfileId(context) ?: "global") + "::" + key

    private fun now(): Long = System.currentTimeMillis()

    /** Reads a cached raw record, memory then disk, inside the order TTLs. */
    fun get(context: Context, key: String): String? {
        val now = now()
        val mem = memKey(context, key)
        memory[mem]?.let { entry ->
            if (now - entry.atMs < TvdbOrderStore.MEMORY_TTL_MS) return entry.raw
            memory.remove(mem)
        }
        val store = prefs(context)
        val raw = runCatching { store.getString(KEY_PREFIX + key, null) }.getOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val at = runCatching { store.getLong(KEY_AT_PREFIX + key, 0L) }.getOrDefault(0L)
        if (at <= 0L || now - at >= TvdbOrderStore.DISK_TTL_MS) return null
        memory[mem] = TvdbExtrasCacheEntry(raw, at)
        return raw
    }

    /** Stores a raw record in memory and on disk under this profile. */
    fun put(context: Context, key: String, raw: String) {
        if (raw.isBlank()) return
        val at = now()
        memory[memKey(context, key)] = TvdbExtrasCacheEntry(raw, at)
        runCatching {
            prefs(context).edit()
                .putString(KEY_PREFIX + key, raw)
                .putLong(KEY_AT_PREFIX + key, at)
                .apply()
        }
    }

    /** Drops one cached record (used by the updates refresh, F5). */
    fun remove(context: Context, key: String) {
        memory.remove(memKey(context, key))
        runCatching {
            prefs(context).edit()
                .remove(KEY_PREFIX + key)
                .remove(KEY_AT_PREFIX + key)
                .apply()
        }
    }

    /** Drops every memory entry (tests). */
    internal fun clearMemoryForTest() {
        memory.clear()
    }
}
