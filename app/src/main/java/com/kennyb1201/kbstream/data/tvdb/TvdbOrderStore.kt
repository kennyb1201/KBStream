package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * A show's chosen episode order, and the cached answers TVDB gave about it
 * (spec 2026-11-13, F1/F2).
 *
 * ## The choice is per profile and synced
 *
 * Kenny reversed the original device-local decision on 2026-12-16 (F4): the
 * chosen order follows the profile across devices. Only the choice travels -
 * per show `stableShowId` -> season type (or a tombstone when cleared back to
 * aired) plus its last-writer timestamp and device id - under the profile's
 * display-prefs key `episode_order_choices`. The built catalogue, season-type
 * lists, failure parks, episode gap cache, TVDB ids and artwork stay
 * device-local and rebuild lazily on the receiving device through the existing
 * TTL/failure paths, so a sync pull never starts a TVDB fetch storm.
 *
 * Choices are still stored under the active profile's own prefs file
 * (`<profileId>.kbstream_episode_order`), so one profile picking DVD order
 * cannot renumber another profile's screens; kids profiles sync their own
 * choices separately. The synced payload is merged per show (not whole-blob),
 * with tombstones so a stale device cannot resurrect an order cleared on
 * another device.
 *
 * ## What a choice stores
 *
 * Two things, both keyed by the same `stableShowId` the scheme store uses
 * (`tt...`, else `tmdb:<n>`):
 *
 *  - the chosen season type - the zero-state is "no entry", so a show that never
 *    had an order chosen reads exactly like every show did before this feature;
 *  - the built [TvdbCatalogue] for that type: the order's episodes joined to
 *    their TMDB identities. That join is what the read paths resolve through, and
 *    it is built once per choice (and per refresh) rather than per screen, so no
 *    Detail open, Continue Watching scan or add-on request ever waits on TVDB.
 *
 * ## TTLs
 *
 * The spec's: 24h in memory, 7d on disk for both the series' `seasonTypes` and
 * the chosen order's list, and a 1h failure entry so a dead TVDB is asked once an
 * hour rather than on every Detail open. A FAILED fetch never overwrites a good
 * cache - the previous catalogue stands until a newer one replaces it.
 */
internal object TvdbOrderStore {

    private const val TAG = "TvdbOrderStore"

    const val PREFS = "kbstream_episode_order"

    private const val KEY_ORDER_PREFIX = "order_"
    private const val KEY_CHOICE_TS_PREFIX = "choice_ts_"
    private const val KEY_CHOICE_BY_PREFIX = "choice_by_"
    private const val KEY_CHOICE_TOMBSTONE_PREFIX = "choice_tombstone_"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_CATALOGUE_PREFIX = "catalogue_"
    private const val KEY_TYPES_PREFIX = "types_"
    private const val KEY_FAILURE_PREFIX = "failure_"
    private const val KEY_EPISODES_PREFIX = "episodes_"
    private const val KEY_TVDB_ID_PREFIX = "tvdbid_"
    private const val KEY_ART_PREFIX = "art_"
    private const val KEY_UPDATES_CHECK = "updates_checked_at_ms"

    /** 24h in memory. */
    const val MEMORY_TTL_MS = 24L * 60L * 60L * 1000L

    /** 7d on disk. */
    const val DISK_TTL_MS = 7L * 24L * 60L * 60L * 1000L

    /**
     * How long a failed series read is left alone before it is asked again.
     *
     * Five minutes, not the hour this shipped with (spec 2026-12-14, F0). An
     * hour was chosen to keep a dead TVDB from being asked on every Detail open,
     * but it also meant ONE transient login or transport failure hid the picker
     * for the rest of the hour - and, because the park is per show and nothing
     * cleared it, the row could stay missing for a show the viewer kept
     * reopening. Five minutes still bounds the retries (one request per open, at
     * most) and a credential change clears every park outright.
     */
    const val FAILURE_TTL_MS = 5L * 60L * 1000L

    private val memoryCatalogue = ConcurrentHashMap<String, Pair<Long, TvdbCatalogue>>()
    private val memoryTypes = ConcurrentHashMap<String, Pair<Long, List<TvdbSeasonType>>>()
    private val memoryEpisodes = ConcurrentHashMap<String, Pair<Long, List<TvdbEpisodeRecord>>>()
    private val memoryArt = ConcurrentHashMap<Int, Pair<Long, List<TvdbArtwork>>>()

    /**
     * Profile-safe memory key (spec 2026-12-14 invariant): the disk rows are
     * already profile-scoped, and the memory copy must not let one profile's
     * cached TVDB answer cross into another profile with different credentials.
     */
    private fun memKey(context: Context?, key: String): String =
        memKeyForProfile(context, null, key)

    // ── The choice ────────────────────────────────────────────────────────

    /** The chosen season type for [stableShowId], or null for the aired order. */
    fun chosen(context: Context?, stableShowId: String?): String? {
        val key = keyFor(stableShowId) ?: return null
        val store = prefs(context) ?: return null
        val tombstone = runCatching {
            store.getBoolean(KEY_CHOICE_TOMBSTONE_PREFIX + key, false)
        }.getOrDefault(false)
        if (tombstone) return null
        val raw = runCatching { store.getString(KEY_ORDER_PREFIX + key, null) }
            .getOrNull()
            ?.trim()
        return raw?.takeIf { it.isNotEmpty() && !TvdbOrders.isOfficial(it) }
    }

    /**
     * Stores the choice, replacing any catalogue built for the previous one.
     *
     * Clearing (the aired order) writes a tombstone rather than merely removing
     * the entry: the tombstone is what syncs, so a stale device cannot resurrect
     * the old order. The local choice and its timestamp are mirrored into the
     * profile's display-prefs blob immediately (spec 2026-12-16, F4).
     */
    fun setChosen(context: Context?, stableShowId: String?, seasonType: String?) {
        val key = keyFor(stableShowId) ?: return
        val normalised = TvdbOrders.normalise(seasonType)
        val store = prefs(context) ?: return
        val now = System.currentTimeMillis()
        val device = deviceId(context)
        runCatching {
            val edit = store.edit()
                .putLong(KEY_CHOICE_TS_PREFIX + key, now)
                .putString(KEY_CHOICE_BY_PREFIX + key, device)
            if (normalised == null) {
                edit.remove(KEY_ORDER_PREFIX + key)
                    .remove(KEY_CATALOGUE_PREFIX + key)
                    .putBoolean(KEY_CHOICE_TOMBSTONE_PREFIX + key, true)
            } else {
                edit.putString(KEY_ORDER_PREFIX + key, normalised)
                    .remove(KEY_CHOICE_TOMBSTONE_PREFIX + key)
            }
            edit.apply()
        }.onFailure { Log.w(TAG, "could not store order: ${it.javaClass.simpleName}") }
        if (normalised == null) memoryCatalogue.remove(memKey(context, key))
        if (context != null) {
            runCatching { AppPreferences.syncDisplayPrefsBlob(context) }
        }
    }

    // ── The built catalogue ───────────────────────────────────────────────

    /** The cached catalogue for [stableShowId], memory first then disk, both inside [DISK_TTL_MS]. */
    fun catalogue(
        context: Context?,
        stableShowId: String?,
        nowMs: Long = System.currentTimeMillis()
    ): TvdbCatalogue? {
        val key = keyFor(stableShowId) ?: return null
        val mem = memKey(context, key)
        memoryCatalogue[mem]?.let { (at, catalogue) ->
            if (nowMs - at < MEMORY_TTL_MS) return catalogue
            memoryCatalogue.remove(mem)
        }

        val raw = runCatching { prefs(context)?.getString(KEY_CATALOGUE_PREFIX + key, null) }
            .getOrNull()
            ?: return null
        val decoded = decodeCatalogue(raw) ?: return null
        if (nowMs - decoded.builtAtMs >= DISK_TTL_MS) return null
        // Only a catalogue that actually joins something is a cache entry: one
        // with no TMDB side would renumber nothing and must not shadow a later
        // successful build for a week.
        if (!decoded.mapsAnything) return null
        // Stamped with the BUILD time, not this read: the 24h memory TTL has to
        // be 24h from when the join was built, or a process that re-reads it
        // daily would keep serving a week-old catalogue without ever expiring.
        memoryCatalogue[mem] = decoded.builtAtMs to decoded
        return decoded
    }

    fun putCatalogue(context: Context?, stableShowId: String?, catalogue: TvdbCatalogue?) {
        val key = keyFor(stableShowId) ?: return
        val store = prefs(context) ?: return
        val value = catalogue ?: return
        memoryCatalogue[memKey(context, key)] = value.builtAtMs to value
        runCatching {
            store.edit().putString(KEY_CATALOGUE_PREFIX + key, value.encode()).apply()
        }.onFailure { Log.w(TAG, "could not store catalogue: ${it.javaClass.simpleName}") }
    }

    /** Drops the built catalogue (the order changed, or its numbers must be re-derived). */
    fun dropCatalogue(context: Context?, stableShowId: String?) {
        val key = keyFor(stableShowId) ?: return
        memoryCatalogue.remove(memKey(context, key))
        runCatching {
            prefs(context)?.edit()?.remove(KEY_CATALOGUE_PREFIX + key)?.apply()
        }
    }

    // ── The series' own orders ────────────────────────────────────────────

    /** The series' `seasonTypes` as last read, or null when none is cached. */
    fun seasonTypes(
        context: Context?,
        stableShowId: String?,
        nowMs: Long = System.currentTimeMillis()
    ): List<TvdbSeasonType>? {
        val key = keyFor(stableShowId) ?: return null
        val mem = memKey(context, key)
        memoryTypes[mem]?.let { (at, types) ->
            if (nowMs - at < MEMORY_TTL_MS) return types
            memoryTypes.remove(mem)
        }

        val raw = runCatching { prefs(context)?.getString(KEY_TYPES_PREFIX + key, null) }
            .getOrNull()
            ?: return null
        val decoded = decodeTypes(raw) ?: return null
        val builtAt = runCatching { JSONObject(raw).optLong("at", 0L) }.getOrDefault(0L)
        if (nowMs - builtAt >= DISK_TTL_MS) return null
        memoryTypes[mem] = nowMs to decoded
        return decoded
    }

    fun putSeasonTypes(
        context: Context?,
        stableShowId: String?,
        types: List<TvdbSeasonType>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val key = keyFor(stableShowId) ?: return
        val store = prefs(context) ?: return
        memoryTypes[memKey(context, key)] = nowMs to types
        runCatching {
            val rows = JSONArray()
            types.forEach { type ->
                rows.put(
                    JSONObject()
                        .put("t", type.type)
                        .put("n", type.name)
                        .put("a", type.alternateName ?: "")
                )
            }
            store.edit()
                .putString(
                    KEY_TYPES_PREFIX + key,
                    JSONObject().put("at", nowMs).put("types", rows).toString()
                )
                .apply()
        }.onFailure { Log.w(TAG, "could not store season types: ${it.javaClass.simpleName}") }
    }

    // ── Failure park ──────────────────────────────────────────────────────

    /** True while a failed series read is still inside its hour. */
    fun recentlyFailed(
        context: Context?,
        stableShowId: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val key = keyFor(stableShowId) ?: return false
        val at = runCatching { prefs(context)?.getLong(KEY_FAILURE_PREFIX + key, 0L) }
            .getOrNull()
            ?: 0L
        return at > 0L && nowMs - at < FAILURE_TTL_MS
    }

    fun markFailed(
        context: Context?,
        stableShowId: String?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val key = keyFor(stableShowId) ?: return
        runCatching {
            prefs(context)?.edit()?.putLong(KEY_FAILURE_PREFIX + key, nowMs)?.apply()
        }
    }

    fun clearFailed(context: Context?, stableShowId: String?) {
        val key = keyFor(stableShowId) ?: return
        runCatching {
            prefs(context)?.edit()?.remove(KEY_FAILURE_PREFIX + key)?.apply()
        }
    }

    /**
     * Drops every show's failure park (spec 2026-12-14, F0).
     *
     * Called when the TVDB credentials change: a park recorded while the old key
     * or PIN was in force must not hide the picker from the new pair.
     */
    fun clearAllFailures(context: Context?) {
        val store = prefs(context) ?: return
        runCatching {
            val keys = store.all.keys.filter { it.startsWith(KEY_FAILURE_PREFIX) }
            if (keys.isEmpty()) return@runCatching
            val edit = store.edit()
            keys.forEach { edit.remove(it) }
            edit.apply()
        }
    }

    // ── Episode gap-fill cache (spec 2026-12-14, F2) ─────────────────────

    private fun episodeKey(stableShowId: String, seasonType: String): String =
        "$stableShowId|${seasonType.trim().lowercase().ifEmpty { "default" }}"

    /** The cached TVDB episode records for one show and order, inside the catalogue TTL. */
    fun episodes(
        context: Context?,
        stableShowId: String?,
        seasonType: String?,
        nowMs: Long = System.currentTimeMillis()
    ): List<TvdbEpisodeRecord>? {
        val key = keyFor(stableShowId) ?: return null
        val epKey = episodeKey(key, seasonType.orEmpty())
        val mem = memKey(context, KEY_EPISODES_PREFIX + epKey)
        memoryEpisodes[mem]?.let { (at, records) ->
            if (nowMs - at < MEMORY_TTL_MS) return records
            memoryEpisodes.remove(mem)
        }
        val raw = runCatching {
            prefs(context)?.getString(KEY_EPISODES_PREFIX + epKey, null)
        }.getOrNull() ?: return null
        val decoded = decodeTvdbEpisodeRecords(raw) ?: return null
        val builtAt = runCatching { JSONObject(raw).optLong("at", 0L) }.getOrDefault(0L)
        if (builtAt > 0L && nowMs - builtAt >= DISK_TTL_MS) return null
        memoryEpisodes[mem] = nowMs to decoded
        return decoded
    }

    fun putEpisodes(
        context: Context?,
        stableShowId: String?,
        seasonType: String?,
        records: List<TvdbEpisodeRecord>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val key = keyFor(stableShowId) ?: return
        val store = prefs(context) ?: return
        val epKey = episodeKey(key, seasonType.orEmpty())
        memoryEpisodes[memKey(context, KEY_EPISODES_PREFIX + epKey)] = nowMs to records
        runCatching {
            val json = JSONObject(encodeTvdbEpisodeRecords(records)).put("at", nowMs).toString()
            store.edit().putString(KEY_EPISODES_PREFIX + epKey, json).apply()
        }.onFailure { Log.w(TAG, "could not store episodes: ${it.javaClass.simpleName}") }
    }

    // ── Tracked shows for the updates round (spec 2026-12-14, F5) ─────────

    /** Remembers which TVDB id belongs to a show with cached orders/catalogue. */
    fun putTvdbId(context: Context?, stableShowId: String?, tvdbId: Int?) {
        val key = keyFor(stableShowId) ?: return
        val id = tvdbId?.takeIf { it > 0 } ?: return
        runCatching {
            prefs(context)?.edit()?.putInt(KEY_TVDB_ID_PREFIX + key, id)?.apply()
        }
    }

    /** The stored TVDB id for [stableShowId], or null when this profile has none. */
    fun tvdbId(context: Context?, stableShowId: String?): Int? {
        val key = keyFor(stableShowId) ?: return null
        val stored = runCatching {
            prefs(context)?.getInt(KEY_TVDB_ID_PREFIX + key, 0)
        }.getOrNull()
        return stored?.takeIf { it > 0 } ?: trackedShows(context)[key]
    }

    /** Every show this profile tracks for TVDB updates: show key -> TVDB id. */
    fun trackedShows(context: Context?): Map<String, Int> {
        val store = prefs(context) ?: return emptyMap()
        val out = LinkedHashMap<String, Int>()
        runCatching {
            store.all.forEach { (key, value) ->
                if (!key.startsWith(KEY_TVDB_ID_PREFIX)) return@forEach
                val id = (value as? Int)?.takeIf { it > 0 } ?: return@forEach
                out[key.removePrefix(KEY_TVDB_ID_PREFIX)] = id
            }
        }
        return out
    }

    /**
     * Invalidates one changed series' catalogue, seasonTypes and gap cache
     * (spec 2026-12-14, F5). The viewer's chosen order is kept: the next Detail
     * open rebuilds its join instead of forgetting the pick.
     */
    fun invalidateShow(context: Context?, stableShowId: String?) {
        val key = keyFor(stableShowId) ?: return
        val store = prefs(context) ?: return
        memoryCatalogue.remove(memKey(context, key))
        memoryTypes.remove(memKey(context, key))
        runCatching {
            val edit = store.edit()
                .remove(KEY_CATALOGUE_PREFIX + key)
                .remove(KEY_TYPES_PREFIX + key)
            store.all.keys
                .filter { it.startsWith(KEY_EPISODES_PREFIX + key + "|") }
                .forEach { epKey ->
                    edit.remove(epKey)
                    memoryEpisodes.remove(memKey(context, epKey))
                }
            edit.apply()
        }.onFailure { Log.w(TAG, "could not invalidate show: ${it.javaClass.simpleName}") }
    }

    // ── Artwork URL cache (spec 2026-12-14, F4) ──────────────────────────

    fun artworks(
        context: Context?,
        tvdbId: Int?,
        nowMs: Long = System.currentTimeMillis()
    ): List<TvdbArtwork>? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        memoryArt[id]?.let { (at, art) ->
            if (nowMs - at < MEMORY_TTL_MS) return art
            memoryArt.remove(id)
        }
        val raw = runCatching {
            prefs(context)?.getString(KEY_ART_PREFIX + id, null)
        }.getOrNull() ?: return null
        val decoded = decodeTvdbArtworks(raw) ?: return null
        val builtAt = runCatching { JSONObject(raw).optLong("at", 0L) }.getOrDefault(0L)
        if (builtAt > 0L && nowMs - builtAt >= DISK_TTL_MS) return null
        memoryArt[id] = nowMs to decoded
        return decoded
    }

    fun putArtworks(
        context: Context?,
        tvdbId: Int?,
        artworks: List<TvdbArtwork>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val id = tvdbId?.takeIf { it > 0 } ?: return
        val store = prefs(context) ?: return
        memoryArt[id] = nowMs to artworks
        runCatching {
            val json = JSONObject(encodeTvdbArtworks(artworks)).put("at", nowMs).toString()
            store.edit().putString(KEY_ART_PREFIX + id, json).apply()
        }.onFailure { Log.w(TAG, "could not store artworks: ${it.javaClass.simpleName}") }
    }

    // ── Updates round bookkeeping (spec 2026-12-14, F5) ───────────────────

    fun lastUpdatesCheckMs(context: Context?): Long =
        runCatching { prefs(context)?.getLong(KEY_UPDATES_CHECK, 0L) }.getOrNull() ?: 0L

    fun setLastUpdatesCheckMs(context: Context?, nowMs: Long = System.currentTimeMillis()) {
        runCatching { prefs(context)?.edit()?.putLong(KEY_UPDATES_CHECK, nowMs)?.apply() }
    }

    /** Test hook: forgets the process's memory copies. */
    internal fun resetMemoryForTest() {
        memoryCatalogue.clear()
        memoryTypes.clear()
        memoryEpisodes.clear()
        memoryArt.clear()
    }

    // ── Plumbing ──────────────────────────────────────────────────────────

    private fun keyFor(stableShowId: String?): String? =
        stableShowId?.trim()?.takeIf { it.isNotBlank() }

    private fun prefs(context: Context?) = prefsFor(context, null)

    private fun prefsFor(context: Context?, profileId: String?): SharedPreferences? =
        context?.let { ctx ->
            val app = ctx.applicationContext
            val name = if (profileId == null) {
                ProfileStorage.prefsName(app, PREFS)
            } else {
                ProfileStorage.prefsName(profileId, PREFS)
            }
            Prefs.file(app, name)
        }

    private fun deviceId(context: Context?, profileId: String? = null): String {
        val store = prefsFor(context, profileId) ?: return "unknown"
        val existing = runCatching { store.getString(KEY_DEVICE_ID, null) }
            .getOrNull()
            ?.trim()
        if (!existing.isNullOrEmpty()) return existing
        val generated = UUID.randomUUID().toString()
        runCatching { store.edit().putString(KEY_DEVICE_ID, generated).apply() }
        return generated
    }

    /**
     * This profile's choices, including tombstones, for the synced payload.
     *
     * Pre-sync local choices have no timestamp: they are adopted with [nowMs]
     * and persisted, so the first pull cannot wipe a pick made before sync
     * existed and the timestamp does not move on every build.
     */
    internal fun localChoices(
        context: Context?,
        profileId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
        adoptMissingTimestamps: Boolean = true
    ): Map<String, TvdbOrderChoice> {
        val store = prefsFor(context, profileId) ?: return emptyMap()
        val device = deviceId(context, profileId)
        val all = runCatching { store.all }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, TvdbOrderChoice>()
        val edit = if (adoptMissingTimestamps) store.edit() else null
        var changed = false

        fun timestampFor(showId: String): Pair<Long, String> {
            val rawAt = (all[KEY_CHOICE_TS_PREFIX + showId] as? Number)?.toLong() ?: 0L
            val rawBy = (all[KEY_CHOICE_BY_PREFIX + showId] as? String)?.trim().orEmpty()
            val at = if (rawAt > 0L) rawAt else nowMs
            val by = rawBy.ifEmpty { device }
            if (rawAt <= 0L && edit != null) {
                edit.putLong(KEY_CHOICE_TS_PREFIX + showId, at)
                edit.putString(KEY_CHOICE_BY_PREFIX + showId, by)
                changed = true
            }
            return at to by
        }

        all.forEach { (prefKey, value) ->
            if (!prefKey.startsWith(KEY_ORDER_PREFIX)) return@forEach
            val showId = prefKey.removePrefix(KEY_ORDER_PREFIX)
            if (showId.isBlank()) return@forEach
            val type = TvdbOrders.normalise(value as? String) ?: return@forEach
            val (at, by) = timestampFor(showId)
            out[showId] = TvdbOrderChoice(showId, type, at, by)
        }
        all.forEach { (prefKey, value) ->
            if (!prefKey.startsWith(KEY_CHOICE_TOMBSTONE_PREFIX)) return@forEach
            if (value != true) return@forEach
            val showId = prefKey.removePrefix(KEY_CHOICE_TOMBSTONE_PREFIX)
            if (showId.isBlank()) return@forEach
            val (at, by) = timestampFor(showId)
            out[showId] = TvdbOrderChoice(showId, null, at, by)
        }
        if (changed) runCatching { edit?.apply() }
        return out
    }

    /** The JSON string the display-prefs blob carries, or null when empty. */
    fun syncedChoicesJson(
        context: Context?,
        profileId: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        val choices = localChoices(context, profileId, nowMs, adoptMissingTimestamps = true)
        return if (choices.isEmpty()) null else TvdbOrderSyncRules.encode(choices)
    }

    /**
     * Merges a pulled `episode_order_choices` payload into [profileId]'s store.
     *
     * Only the choice is applied; no catalogue is fetched here. A changed choice
     * drops that show's cached catalogue so the next Detail/CW/add-on read
     * rebuilds it lazily through the existing path.
     */
    fun mergeSyncedChoices(
        context: Context?,
        profileId: String?,
        remoteJson: String?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val store = prefsFor(context, profileId) ?: return
        val remote = TvdbOrderSyncRules.decode(remoteJson)
        if (remote.isEmpty()) return
        val local = localChoices(context, profileId, nowMs, adoptMissingTimestamps = true)
        val merged = TvdbOrderSyncRules.merge(local, remote)
        val changed = merged.filter { (showId, choice) -> local[showId] != choice }
        if (changed.isEmpty()) return
        runCatching {
            val edit = store.edit()
            changed.forEach { (showId, choice) ->
                val typeChanged = local[showId]?.seasonType != choice.seasonType
                if (choice.seasonType == null) {
                    edit.remove(KEY_ORDER_PREFIX + showId)
                        .remove(KEY_CATALOGUE_PREFIX + showId)
                        .putBoolean(KEY_CHOICE_TOMBSTONE_PREFIX + showId, true)
                } else {
                    edit.putString(KEY_ORDER_PREFIX + showId, choice.seasonType)
                        .remove(KEY_CHOICE_TOMBSTONE_PREFIX + showId)
                    if (typeChanged) edit.remove(KEY_CATALOGUE_PREFIX + showId)
                }
                edit.putLong(KEY_CHOICE_TS_PREFIX + showId, choice.updatedAtMs)
                edit.putString(KEY_CHOICE_BY_PREFIX + showId, choice.deviceId)
                if (typeChanged || choice.seasonType == null) {
                    memoryCatalogue.remove(memKeyForProfile(context, profileId, showId))
                }
            }
            edit.apply()
        }.onFailure { Log.w(TAG, "could not merge synced orders: ${it.javaClass.simpleName}") }
    }

    /** Counts-only stats for the `tvdb.orders synced=...` diagnostics line. */
    fun syncStats(context: Context?, profileId: String? = null): TvdbOrderSyncStats {
        val store = prefsFor(context, profileId) ?: return TvdbOrderSyncStats(0, 0)
        var synced = 0
        var tombstones = 0
        runCatching {
            store.all.forEach { (key, value) ->
                if (key.startsWith(KEY_ORDER_PREFIX)) {
                    val showId = key.removePrefix(KEY_ORDER_PREFIX)
                    if (showId.isNotBlank() && TvdbOrders.normalise(value as? String) != null) {
                        synced += 1
                    }
                } else if (key.startsWith(KEY_CHOICE_TOMBSTONE_PREFIX) && value == true) {
                    if (key.removePrefix(KEY_CHOICE_TOMBSTONE_PREFIX).isNotBlank()) {
                        tombstones += 1
                    }
                }
            }
        }
        return TvdbOrderSyncStats(synced, tombstones)
    }

    /** One counts-only line, no show ids (spec 2026-12-16, F4). */
    fun syncDiagnosticsLine(
        context: Context?,
        lastPullAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val stats = syncStats(context)
        val age = when {
            lastPullAtMs <= 0L -> "never"
            else -> {
                val ageMs = (nowMs - lastPullAtMs).coerceAtLeast(0L)
                when {
                    ageMs < 60_000L -> "${ageMs / 1000L}s"
                    ageMs < 3_600_000L -> "${ageMs / 60_000L}m"
                    ageMs < 86_400_000L -> "${ageMs / 3_600_000L}h"
                    else -> "${ageMs / 86_400_000L}d"
                }
            }
        }
        return "tvdb.orders synced=${stats.synced} tombstones=${stats.tombstones} lastPull=$age"
    }

    private fun memKeyForProfile(context: Context?, profileId: String?, key: String): String =
        (profileId ?: context?.let { ProfileStorage.activeProfileId(it) } ?: "global") +
            "::" + key

    private fun decodeTypes(raw: String): List<TvdbSeasonType>? = runCatching {
        val rows = JSONObject(raw).optJSONArray("types") ?: return null
        val out = ArrayList<TvdbSeasonType>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val type = row.optString("t").trim()
            if (type.isEmpty()) continue
            out += TvdbSeasonType(
                name = row.optString("n").trim().ifEmpty { type },
                type = type,
                alternateName = row.optString("a").trim().takeIf { it.isNotEmpty() }
            )
        }
        out
    }.getOrNull()
}
