package com.kennyb1201.kbstream.data.badges

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Stream badge packs, KB-compatible: a pack is a JSON document with a
 * `filters` array; each filter pairs a regex [StreamBadgeFilter.pattern]
 * with the badge art/colors to show when the pattern matches a stream's
 * text (name, title, description, filename...). Packs are imported from a
 * URL in Settings, cached on disk, and applied to every fetched stream list.
 */
@JsonClass(generateAdapter = true)
data class StreamBadgePack(
    val filters: List<StreamBadgeFilter> = emptyList(),
    val groups: List<StreamBadgeGroup> = emptyList()
)

@JsonClass(generateAdapter = true)
data class StreamBadgeFilter(
    val id: String? = null,
    val name: String? = null,
    val pattern: String? = null,
    val imageURL: String? = null,
    val isEnabled: Boolean? = null,
    val tagColor: String? = null,
    val tagStyle: String? = null,
    val textColor: String? = null,
    val borderColor: String? = null
)

@JsonClass(generateAdapter = true)
data class StreamBadgeGroup(
    val id: String? = null,
    val name: String? = null,
    val color: String? = null
)

/**
 * A badge resolved onto a stream (a matched filter's display payload).
 *
 * Annotated like every other model in this file: it is nested inside the
 * generated `Stream` adapter, and being the only unannotated model here made it
 * the one adapted reflectively - the shape sweep 5 proved can throw under R8 on
 * its default-argument constructor. Add-on wire JSON never carries `badges`
 * today, so nothing exercises that path yet; this keeps the first Moshi stream
 * cache from inheriting the landmine.
 */
@JsonClass(generateAdapter = true)
// Compose stability by promise (2026-12-06): a badge chip is drawn from one of
// these and every field is a val, so an instance is never edited in place. The
// picker's rows take a Stream whose badges are these, and an unstable badge type
// is enough to make the row unskippable even though Stream itself is annotated.
@Immutable
data class StreamBadge(
    val name: String,
    val imageURL: String = "",
    val tagColor: String = "",
    val tagStyle: String = "",
    val textColor: String = "",
    val borderColor: String = "",
    /** SourcePicker Batch D2: true only on the proven TorBox Cached chip. */
    val proven: Boolean = false
)

object StreamBadgeEngine {

    private const val TAG = "StreamBadges"

    /** The pack's own store, profile-scoped like every per-profile setting. */
    internal const val PREFS_NAME = "kbstream_stream_badges"
    internal const val KEY_PACK_JSON = "badge_pack_json"
    internal const val KEY_PACK_URL = "badge_pack_url"

    /**
     * When this device's pack state last changed - a local import, a local
     * removal, or an adoption from a sibling.
     *
     * The same role `SYNCED_AT` plays for the home order and the pinned rails:
     * it is what lets a REMOVAL be compared against the pack it would undo. A
     * removal older than this device's own pack is the sibling not having seen
     * it yet, and must not win.
     */
    internal const val KEY_SYNCED_AT = "badge_pack_synced_at"

    /**
     * When the pack was removed, 0 while one is loaded.
     *
     * A removal used to be nothing but an empty store, which a payload cannot
     * tell apart from a device that never configured a pack - the blank guard's
     * whole reason for existing. This is the fact that separates the two.
     */
    internal const val KEY_CLEARED_AT = "badge_pack_cleared_at"

    /**
     * The compiled pack, keyed by profile + pack fingerprint (spec F2).
     *
     * Volatile immutable snapshot: concurrent merged/tab callers share one
     * compile, and a pack change invalidates it rather than being compared
     * field by field. The profile name is part of the key, so a profile switch
     * can never reuse another profile's filters.
     */
    @Volatile
    private var compiledPack: CachedPack? = null
    private val cacheLock = Any()

    /**
     * The last compiled count per profile's prefs file, for Settings.
     *
     * [filterCount] reads this instead of parsing the pack: a count read during
     * composition must never pay for a parse/compile (spec F1/F2). A cold entry
     * reads 0 and [filterCountAsync] fills it off Main.
     */
    private val lastCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private class CachedPack(
        val key: String,
        val filters: List<BadgeFilter>,
        val oversized: Boolean
    )

    private val client = BaseHttpClient.derived {
        connectTimeout(10, TimeUnit.SECONDS)
        readTimeout(20, TimeUnit.SECONDS)
    }

    // ------------------------------------------------------------------
    // Persistence + import
    // ------------------------------------------------------------------

    fun getPackUrl(context: Context): String =
        prefs(context).getString(KEY_PACK_URL, null).orEmpty()

    fun hasPack(context: Context): Boolean =
        prefs(context).getString(KEY_PACK_JSON, null)?.isNotBlank() == true

    /**
     * Number of active filters as of the last compile, never a fresh parse.
     *
     * 0 while the cache is cold: Settings shows that placeholder and calls
     * [filterCountAsync], which warms the compiled pack off Main.
     */
    fun filterCount(context: Context): Int = lastCounts[prefsFile(context)] ?: 0

    /**
     * SourcePicker Batch C1: identity of the stored badge pack for the load
     * stamp. A pack imported, replaced or removed changes this value, so the
     * picker reopens with a fresh load instead of reusing old badge chips.
     */
    internal fun packIdentity(context: Context): String {
        val json = prefs(context).getString(KEY_PACK_JSON, null)
        return prefsFile(context) + ":" + fingerprint(json)
    }

    /** Compile (or read the cached) pack off Main and answer its count. */
    internal suspend fun filterCountAsync(context: Context): Int =
        session(context).filterCount()

    /**
     * One fetch's badge work: the compiled pack for this profile plus a
     * per-row resolution cache shared by the merged list and its tabs.
     *
     * Compiles on [Dispatchers.Default], and owns that hop so no caller - the
     * picker, auto-play, refresh, or a future one - can put pack parsing or
     * regex matching on Main (spec F1).
     */
    internal suspend fun session(context: Context): BadgeSession =
        withContext(Dispatchers.Default) {
            val prefsName = prefsFile(context)
            val json = prefs(context).getString(KEY_PACK_JSON, null)
            val key = prefsName + "#" + fingerprint(json)
            compiledPack?.takeIf { it.key == key }?.let { cached ->
                return@withContext BadgeSession(
                    filters = cached.filters,
                    oversizedPack = cached.oversized,
                    loadMs = 0L,
                    cacheHit = true,
                    packKey = key
                )
            }
            synchronized(cacheLock) {
                compiledPack?.takeIf { it.key == key }?.let { cached ->
                    return@synchronized BadgeSession(
                        filters = cached.filters,
                        oversizedPack = cached.oversized,
                        loadMs = 0L,
                        cacheHit = true,
                        packKey = key
                    )
                }
                val started = System.nanoTime()
                val compiled = BadgePackCompiler.compile(json)
                val loadMs = (System.nanoTime() - started) / 1_000_000L
                compiledPack = CachedPack(key, compiled.filters, compiled.oversized)
                lastCounts[prefsName] = compiled.filters.size
                BadgeSession(
                    filters = compiled.filters,
                    oversizedPack = compiled.oversized,
                    loadMs = loadMs,
                    cacheHit = false,
                    packKey = key
                )
            }
        }

    /** Store a fetched pack; returns false when parsing failed. */
    fun savePack(context: Context, url: String, json: String): Boolean {
        val normalized = normalizePack(json) ?: return false
        // F2 (release blocker spec 2026-12-11): this import IS the edit the
        // published blob is stamped with. Without it the bulk push has nothing
        // to say about the pack, and a fresh install cannot overwrite it.
        com.kennyb1201.kbstream.data.sync.SyncEditStamps.markEdited(
            context,
            com.kennyb1201.kbstream.data.sync.SyncEditStamps.BADGE_PACK
        )
        prefs(context).edit()
            .putString(KEY_PACK_URL, url.trim())
            .putString(KEY_PACK_JSON, normalized)
            // A pack exists again, so the removal record is spent: a stale
            // cleared_at left behind would let a sibling adopt a removal of a
            // pack that is back.
            .putLong(KEY_CLEARED_AT, 0L)
            .putLong(KEY_SYNCED_AT, System.currentTimeMillis())
            .apply()

        // Cross-device sync: share the imported badge pack.
        publish(context)
        notifyPackChanged()
        return true
    }

    /** Import from a URL: download, parse, persist. Returns an error message or null on success. */
    suspend fun importFromUrl(context: Context, rawUrl: String): String? =
        withContext(Dispatchers.IO) {
            val url = rawUrl.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                return@withContext "Enter an http(s) URL"
            }
            try {
                val request = Request.Builder().url(url).build()
                val body = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext "Download failed (HTTP ${response.code})"
                    }
                    // Read at most one byte past the cap, so an oversized
                    // response cannot be pulled whole into memory (spec F4).
                    val source = response.body?.source()
                        ?: return@withContext "Empty response"
                    val bytes = source.readByteArray(
                        BadgePackLimits.MAX_PACK_BYTES.toLong() + 1L
                    )
                    if (bytes.size > BadgePackLimits.MAX_PACK_BYTES) {
                        return@withContext "Badge pack is too large (max 512 KB)"
                    }
                    bytes.toString(Charsets.UTF_8)
                }
                if (!savePack(context, url, body)) {
                    return@withContext BadgePackCompiler.rejection(body)
                        ?: "Not a valid badge pack (no usable filters)"
                }
                null
            } catch (e: Exception) {
                Log.w(TAG, "badge import failed: ${e.message}")
                e.message ?: "Import failed"
            }
        }

    /**
     * Remove the pack - and record that this was a REMOVAL, not an empty store.
     *
     * The clear is unchanged (the pack URL and JSON go, nothing else in the
     * settings does). What is new is the stamp and the publish: without them the
     * removal only existed on this device until the next bulk push, which sent a
     * blank pack that the other side is right to ignore.
     */
    fun clearPack(context: Context) {
        val now = System.currentTimeMillis()
        // A removal is an EDIT (F2): it publishes with its own stamp and rides
        // the cleared-at tombstone, so removing the last pack still propagates.
        com.kennyb1201.kbstream.data.sync.SyncEditStamps.markEdited(
            context,
            com.kennyb1201.kbstream.data.sync.SyncEditStamps.BADGE_PACK
        )
        prefs(context).edit().clear().apply()
        prefs(context).edit()
            .putLong(KEY_CLEARED_AT, now)
            .putLong(KEY_SYNCED_AT, now)
            .apply()
        publish(context)
        notifyPackChanged()
    }

    /**
     * True when the last pack state was a removal, so Settings can say so.
     *
     * Reads the stamp rather than remembering the press: the line then survives
     * leaving and re-entering Settings, and says the same thing when the removal
     * arrived from the other device.
     */
    fun wasRemoved(context: Context): Boolean =
        !hasPack(context) && prefs(context).getLong(KEY_CLEARED_AT, 0L) > 0L

    /**
     * Ticks whenever the pack itself changes: a local import, a local removal, or
     * a payload adopted from a sibling (see [PrefsPayloadApplier]).
     *
     * The Settings field is `remember`ed state seeded from the store, so it has
     * no other way to learn that the store moved underneath it - which is why a
     * REMOVE left the old URL on screen until the screen was left and entered
     * again.
     */
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun notifyPackChanged() {
        _revision.value += 1
        // Invalidate the compiled snapshot as well as the Settings field: a
        // changed pack must never be matched with the previous filters, and
        // the fingerprint alone would only be checked on the next read.
        synchronized(cacheLock) { compiledPack = null }
    }

    /** Hand the pack to sync immediately: a removal the viewer just made must land now. */
    private fun publish(context: Context) {
        val appContext = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            ?: context.applicationContext
        com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
            appContext,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_BADGE_PACK,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildBadgePack(appContext)
        )
    }

    /** Parse + normalize a pack JSON: drops filters without name/pattern/valid regex. */
    fun normalizePack(json: String): String? = BadgePackCompiler.normalize(json)

    private fun prefsFile(context: Context): String =
        com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(context, PREFS_NAME)

    private fun prefs(context: Context) = Prefs.file(context, prefsFile(context))

    /**
     * The pack's identity for the compile cache: a hash of the stored JSON, so
     * a synced adoption with different content misses rather than serving the
     * previous filters.
     */
    private fun fingerprint(json: String?): String {
        if (json.isNullOrEmpty()) return "empty"
        val bytes = json.toByteArray(Charsets.UTF_8)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { byte ->
            val value = byte.toInt() and 0xff
            value.toString(16).padStart(2, '0')
        } + ":" + bytes.size
    }

    // ------------------------------------------------------------------
    // Matching
    // ------------------------------------------------------------------

    /**
     * One row's pack badges, resolved against the compiled pack (spec
     * 2026-12-11, overlay badges, F1).
     *
     * The player overlay's catch-up entry point: the press-of-Play resolve
     * does not await the pack, so the row that starts playing can carry only
     * the built-in Cached chip. This answers the played row alone, through the
     * SAME session, compile cache, prefilter, memo and budget the whole-list
     * pass uses - one row is milliseconds, and nothing here runs on Main.
     *
     * The pack replaces a badge list wholesale, so the incoming row's Cached
     * chip is re-attached afterwards (see [OverlayBadgeRules.mergeWithCached]):
     * pack chips first, one Cached last, exactly the order the picker shows.
     * With no pack loaded the incoming list is returned untouched.
     */
    suspend fun badgesFor(context: Context, stream: Stream): List<StreamBadge> =
        withContext(Dispatchers.Default) {
            val badgeSession = session(context)
            if (badgeSession.filterCount() == 0) return@withContext stream.badges
            val pack = badgeSession.apply(listOf(stream)).firstOrNull()?.badges.orEmpty()
            OverlayBadgeRules.mergeWithCached(pack, stream.badges)
        }

    // The match itself lives in [BadgeSession]: one resolve per row, the
    // group union built from those results, and a bounded matcher budget.
    // Its output semantics are the pre-fix ones (see BadgeSession.apply).
}
