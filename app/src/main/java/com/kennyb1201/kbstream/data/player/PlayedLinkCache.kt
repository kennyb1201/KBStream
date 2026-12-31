package com.kennyb1201.kbstream.data.player

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.addon.StreamDrm
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Remembers the debrid link a title was last played from, so replaying it
 * within a few hours skips the addon "Finding sources" round-trip and starts
 * the same URL directly.
 *
 * Debrid download links live a few hours; a replay an afternoon later is
 * exactly the case that paid an unnecessary resolve. The window is deliberately
 * conservative — a link older than [TTL_MS] is treated as gone and resolved
 * fresh, because a stale link costs a failed launch while a fresh resolve costs
 * a couple of seconds.
 *
 * Keyed by the same `streamKey` the auto-play suppression uses, so it is one
 * entry per title/episode. Profile-scoped and never synced: the stored URL is a
 * short-lived host link that means nothing on another profile or device.
 *
 * The 3h window runs from the ORIGINAL play, never from a reuse — reading an
 * entry does not refresh its timestamp, or a title replayed every two hours
 * would pin one link forever and never re-resolve.
 *
 * A hit only ever SKIPS a resolve; a miss runs the exact path it did before.
 * Source order, ranking, auto-quality pick and binge-group logic are untouched.
 */
internal object PlayedLinkCache {

    internal const val TTL_MS = 3 * 60 * 60_000L

    private const val TAG = "PLAYED_LINK_CACHE"
    private const val PREFS_BASE = "kbstream_played_links"
    private const val KEY_ENTRIES = "played_links_v1"

    /** Bounded so a long-lived install cannot grow this file forever. */
    private const val MAX_ENTRIES = 30

    /**
     * Fallbacks worth carrying: the head of the ranked list is what
     * `tryNextSource` would actually walk, and ten is more than it reaches in
     * practice.
     */
    private const val MAX_SOURCES_PER_ENTRY = 10

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * Only what the player needs to start a link — not the whole addon stream.
     * The binge GROUP is deliberately dropped: the rebuilt stream carries no
     * `behaviorHints.bingeGroup`, so continuity is decided by the resolve path
     * (which a hit never takes). The release NAME is kept (spec 2026-12-14,
     * F3): it is the badge evidence, not a continuity claim.
     */
    @Serializable
    private data class CachedStream(
        val url: String,
        val audioUrl: String? = null,
        val name: String? = null,
        val title: String? = null,
        val description: String? = null,
        val infoHash: String? = null,
        val fileIdx: Int? = null,
        /**
         * The release name the add-on sent (spec 2026-12-14, F3).
         *
         * Kept per row for the same reason the chips are: a TorBox Instant row
         * has no release text of its own once its link is a CDN address, and a
         * replay that dropped this field handed the overlay's badge catch-up a
         * row the pack could not match. Absent reads as none, so older entries
         * still parse.
         */
        val filename: String? = null,
        val headers: Map<String, String> = emptyMap(),
        val drmLicenseUrl: String? = null,
        val drmHeaders: Map<String, String> = emptyMap(),
        /**
         * The add-on this row came from, so a replay can hand the player the
         * same picture the resolve did (see [CachedPlay.addons]).
         *
         * Stored per row rather than as a parallel array: the array rule is
         * "same length as the list", and a list rebuilt from a cache with one
         * undescribed row is exactly where that rule breaks.
         */
        val addon: String? = null,
        /**
         * The chips this row carried (spec 2026-12-11, overlay badges, F0).
         *
         * A replay used to rebuild every row with `badges = emptyList()`, so a
         * launch served from here could never show a chip - not even the Cached
         * one it had. The list is small and bounded (a handful of chips per
         * row), and absent reads as none, so older entries still parse.
         */
        val badges: List<CachedBadge> = emptyList()
    )

    /** One stored badge chip: the fields [StreamBadge] carries, including proof. */
    @Serializable
    private data class CachedBadge(
        val name: String,
        val imageURL: String = "",
        val tagColor: String = "",
        val tagStyle: String = "",
        val textColor: String = "",
        val borderColor: String = "",
        val proven: Boolean = false
    )

    @Serializable
    private data class Entry(
        val played: CachedStream,
        val sources: List<CachedStream> = emptyList(),
        val atMs: Long = 0L
    )

    @Serializable
    private data class Store(val entries: Map<String, Entry> = emptyMap())

    /**
     * What the auto-play path needs to skip resolution.
     *
     * [addons] is the add-on name for each row of [sources], in that order, or
     * empty when none was recorded: the replay path used to hand the player an
     * empty array, so every replayed row was an unknown add-on - nothing was
     * skipped and nothing was demoted off a stale name (safe, but blind where
     * the resolve had known).
     */
    data class CachedPlay(
        val played: Stream,
        val sources: List<Stream>,
        val addons: List<String?> = emptyList()
    )

    /**
     * Records [played] and the ordered [sources] it came from. A blank key or a
     * blank URL is a no-op: there would be nothing to replay.
     */
    @Synchronized
    fun remember(
        context: Context,
        key: String,
        played: Stream,
        sources: List<Stream>,
        addons: List<String?> = emptyList()
    ) {
        if (key.isBlank() || played.url.isNullOrBlank()) return
        runCatching {
            val entries = LinkedHashMap(read(context).entries)
            entries[key] = Entry(
                played = played.toCached(addons.addonAt(sources.indexOfFirst { it === played })),
                sources = sources.take(MAX_SOURCES_PER_ENTRY).mapIndexed { index, stream ->
                    stream.toCached(addons.addonAt(index))
                },
                atMs = System.currentTimeMillis()
            )

            // Evict the oldest entries once past the cap.
            if (entries.size > MAX_ENTRIES) {
                entries.entries
                    .sortedBy { it.value.atMs }
                    .take(entries.size - MAX_ENTRIES)
                    .forEach { entries.remove(it.key) }
            }

            write(context, Store(entries))
        }.onFailure {
            Log.w(TAG, "remember played link failed: ${it.message}")
        }
    }

    /**
     * The cached link for [key], or null when there is nothing to reuse: not
     * stored, older than [TTL_MS], or carrying no URL.
     */
    fun get(
        context: Context,
        key: String,
        season: Int? = null,
        episode: Int? = null,
        runtimeMinutes: Int? = null,
        matchContext: EpisodeMatch.Context = EpisodeMatch.Context()
    ): CachedPlay? {
        if (key.isBlank()) return null
        val entry = runCatching { read(context).entries[key] }.getOrNull() ?: return null
        if (System.currentTimeMillis() - entry.atMs > TTL_MS) return null
        val played = entry.played.toStream() ?: return null
        if (played.url.isNullOrBlank()) return null
        // B1: replay applies the same identity verdict as a fresh pick. A
        // poisoned link cached under another episode is evicted, never handed
        // back as a shortcut around the episode and title rules.
        if (season != null && episode != null) {
            val effective = if (matchContext.runtimeMinutes == null && runtimeMinutes != null) {
                matchContext.copy(runtimeMinutes = runtimeMinutes)
            } else {
                matchContext
            }
            val verdict = EpisodeMatch.verdict(played, season, episode, effective)
            val pack = EpisodeMatch.isSeasonPack(played, runtimeMinutes ?: effective.runtimeMinutes)
            if (verdict == EpisodeMatch.Verdict.DIFFERENT || pack) {
                Log.i(
                    TAG,
                    "played-link cache entry evicted for S${season}E$episode " +
                        "(verdict=$verdict pack=$pack); resolving"
                )
                forget(context, key)
                return null
            }
        }
        // The names travel with the rows they describe, so a replay keeps the
        // picture the resolve had instead of an all-unknown list. Built as
        // pairs so the two lists cannot drift: a row with no URL is dropped
        // from both, which is what keeps a shorter list aligned.
        val pairs = entry.sources.mapNotNull { cached ->
            // Hash-only (P2P) rows are the reason this flag exists: a torrent
            // row can carry an infohash and no URL at all, and the strict
            // conversion below dropped it from the replay - so a replayed
            // session fed the player a shorter list than the resolve had, and
            // the row the viewer switched to last time was simply gone. The
            // row is kept for the SOURCES list, where the debrid resolver can
            // turn the hash into a link; the PLAYED row stays strict, because
            // there is nothing to start without a URL (spec C9).
            cached.toStream(allowHashOnly = true)?.let { stream -> stream to cached.addon }
        }
        return CachedPlay(played, pairs.map { it.first }, pairs.map { it.second })
    }

    @Synchronized
    fun forget(context: Context, key: String) {
        if (key.isBlank()) return
        runCatching {
            val entries = LinkedHashMap(read(context).entries)
            if (entries.remove(key) != null) write(context, Store(entries))
        }
    }

    /**
     * [forget] for a session pinned to its LAUNCH profile.
     *
     * The active profile can change mid-playback (a switch), and plain [forget]
     * then resolves the NEW profile's store: the launching profile's dead entry
     * survives and a replay of it loops until the TTL (SD-2). A null
     * [profileId] - the legacy no-profiles device - falls back to the active one.
     */
    @Synchronized
    fun forgetForProfile(context: Context, key: String, profileId: String?) {
        if (key.isBlank()) return
        if (profileId == null) return forget(context, key)
        runCatching {
            val store = prefsFor(context, profileId)
            val entries = LinkedHashMap(readFrom(store).entries)
            if (entries.remove(key) != null) writeTo(store, Store(entries))
        }
    }

    /** The name at [index], or null when the array is short or absent. */
    private fun List<String?>.addonAt(index: Int): String? =
        if (index >= 0) getOrNull(index) else null

    private fun Stream.toCached(addon: String? = null): CachedStream = CachedStream(
        url = url.orEmpty(),
        audioUrl = audioUrl,
        name = name,
        title = title,
        description = description,
        infoHash = infoHash,
        fileIdx = fileIdx,
        filename = behaviorHints?.filename,
        headers = requestHeaders,
        drmLicenseUrl = drm?.licenseUrl,
        drmHeaders = drm?.headers.orEmpty(),
        addon = addon,
        badges = badges.map { badge ->
            CachedBadge(
                name = badge.name,
                imageURL = badge.imageURL,
                tagColor = badge.tagColor,
                tagStyle = badge.tagStyle,
                textColor = badge.textColor,
                borderColor = badge.borderColor,
                proven = badge.proven
            )
        }
    )

    /**
     * Null for a cached row with nothing to play: no URL, and - unless
     * [allowHashOnly] - no infohash either.
     */
    private fun CachedStream.toStream(allowHashOnly: Boolean = false): Stream? {
        if (url.isBlank() && !(allowHashOnly && !infoHash.isNullOrBlank())) return null
        return Stream(
            name = name,
            title = title,
            description = description,
            url = url,
            audioUrl = audioUrl,
            infoHash = infoHash,
            fileIdx = fileIdx,
            // Still no bingeGroup: the rebuilt row's continuity is decided by
            // the resolve path, which a hit never takes (see the class's note
            // above). The filename is not continuity - it is the release name,
            // and it is what the overlay's badge catch-up matches the pack
            // against (spec 2026-12-14, F3), so it is carried.
            behaviorHints = filename?.let { StreamBehaviorHints(filename = it) },
            drm = drmLicenseUrl?.let { StreamDrm(licenseUrl = it, headers = drmHeaders) },
            headers = headers.takeIf { it.isNotEmpty() },
            // The chips the row had (spec 2026-12-11, overlay badges, F0): a
            // replay used to strip them here, which the overlay catch-up would
            // have had to repeat for every served link.
            badges = badges.map { badge ->
                StreamBadge(
                    name = badge.name,
                    imageURL = badge.imageURL,
                    tagColor = badge.tagColor,
                    tagStyle = badge.tagStyle,
                    textColor = badge.textColor,
                    borderColor = badge.borderColor,
                    proven = badge.proven
                )
            }
        )
    }

    private fun read(context: Context): Store = readFrom(prefs(context))

    private fun readFrom(prefs: SharedPreferences): Store {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return Store()
        return runCatching { json.decodeFromString(Store.serializer(), raw) }
            .getOrElse {
                // A corrupt blob must never break playback: drop and restart.
                Log.w(TAG, "played-link blob unreadable; resetting (${it.message})")
                Store()
            }
    }

    private fun write(context: Context, store: Store) = writeTo(prefs(context), store)

    private fun writeTo(prefs: SharedPreferences, store: Store) {
        // apply(), never commit(): this runs on the UI thread as playback starts.
        prefs.edit()
            .putString(KEY_ENTRIES, json.encodeToString(Store.serializer(), store))
            .apply()
    }

    private fun prefs(context: Context): SharedPreferences = prefsFor(context, null)

    /** The store of one profile, or the active profile's when [profileId] is null. */
    private fun prefsFor(context: Context, profileId: String?): SharedPreferences =
        Prefs.file(context.applicationContext, if (profileId == null) { ProfileStorage.prefsName(context.applicationContext, PREFS_BASE) } else { ProfileStorage.prefsName(profileId, PREFS_BASE) })
}
