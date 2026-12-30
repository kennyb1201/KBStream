package com.kennyb1201.kbstream.data.player

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
// Aliased: this object's stored blob is itself called `Prefs`, and a nested
// declaration wins over an import inside the object.
import com.kennyb1201.kbstream.data.settings.prefs.Prefs as PrefsStore

/**
 * Per-title playback preferences the user set *while watching*: audio
 * language, subtitle language, and the subtitle/audio delay offsets.
 *
 * Keyed per SHOW (not per episode) — unlike [PlayerTrackMemory], which keys a
 * sidecar subtitle file to one video. A language choice or an A/V delay is a
 * property of how the user wants *that series* to play, so episode 2 inherits
 * episode 1's choices while a one-off subtitle file deliberately does not.
 *
 * Profile-scoped and synced per profile (Batch I5): per-title OFF/offset and
 * language memory follow the viewer to a sibling device, merged per title by
 * the entry timestamp so one show's newer edit never hides another show's.
 */
internal object PlayerTitlePrefs {

    private const val TAG = "PLAYER_TITLE_PREFS"

    // Same prefs file as PlayerTrackMemory (it is already profile-scoped and
    // cleared with that memory); a distinct key keeps the blobs independent.
    private const val PREFS_BASE = "kbstream_player_memory"
    private const val KEY_ENTRIES = "title_prefs_v1"

    /** Bounded like the subtitle memory, so the file cannot grow forever. */
    private const val MAX_ENTRIES = 200

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    data class Prefs(
        val audioLang: String = "",
        val subtitleLang: String = "",
        /**
         * The viewer turned subtitles OFF for this show from the in-player
         * picker. Deliberately distinct from a blank [subtitleLang], which is
         * "Auto": Auto follows the global subtitle MODE (and its language),
         * while this is an explicit per-show refusal that no language pass may
         * re-arm - the picker's OFF used to last only until the next rebuffer,
         * when the ready-time language re-application put a track back.
         */
        val subtitleOff: Boolean = false,
        /**
         * One specific subtitle track in this show's files, as
         * `language|codecs|channels` (see PlayerTrackBridge.signatureOf), or
         * blank for "whichever track my language preference picks". Mirrors
         * [audioTrackSignature]: a hand-picked subtitle row (an SDH or forced
         * track) is not the first track in that language, and the language pass
         * would otherwise replace it on the next ready transition.
         */
        val subtitleTrackSignature: String = "",
        val subtitleOffsetMs: Int = 0,
        val audioDelayMs: Int = 0,
        /**
         * One specific audio track in this show's files, as
         * `language|codecs|channels|index|trackCount` (see
         * PlayerTrackBridge.signatureOf), or blank for "whichever track my
         * language preference picks".
         *
         * A signature first, not an index: the same episode on another source
         * (or a different episode) numbers its tracks differently, but "English
         * E-AC3 5.1" keeps meaning the same thing — which is exactly the track
         * a language-only preference picks wrong. The position is only ever a
         * last resort, for a hand-picked track whose tag says nothing about its
         * language (a dual-audio EN/RU release with untagged tracks), and it is
         * used only when the next file has the same number of audio tracks.
         * Signatures written before the position existed are three fields and
         * keep matching by language and channels without it.
         */
        val audioTrackSignature: String = "",
        /**
         * Audio downmix override for this show, or -1 for "follow the global
         * setting". A file whose only audio track is a quiet, badly mixed 5.1
         * can be fixed once here and inherited by every later episode, without
         * pushing the next show through a boost it does not need.
         */
        val audioDownmix: Int = -1,
        /** Dialogue/center lift override, or -1 for the global setting. */
        val audioDialogueBoost: Int = -1,
        /** Volume-boost override in dB, or -1 for the global setting. */
        val audioVolumeBoostDb: Int = -1,
        /**
         * Aspect/zoom override for this show, or -1 for "follow the global
         * setting". Set from either in-player aspect control so a show that
         * needs Fill or 16:9 keeps it across episodes, while Settings' aspect
         * row stays the default for everything without an override - the same
         * split the languages already use.
         */
        val aspectRatio: Int = -1,
    ) {
        /** True when nothing differs from the global defaults. */
        val isEmpty: Boolean
            get() = audioLang.isBlank() &&
                subtitleLang.isBlank() &&
                !subtitleOff &&
                subtitleTrackSignature.isBlank() &&
                subtitleOffsetMs == 0 &&
                audioDelayMs == 0 &&
                audioTrackSignature.isBlank() &&
                audioDownmix < 0 &&
                audioDialogueBoost < 0 &&
                audioVolumeBoostDb < 0 &&
                aspectRatio < 0
    }

    @Serializable
    private data class Entry(
        val prefs: Prefs,
        val at: Long = 0L
    )

    @Serializable
    private data class Store(
        val entries: Map<String, Entry> = emptyMap()
    )

    /**
     * Legacy identity: the show's catalog id when there is one, else the
     * history row's own id. Kept for download identity and old callers; the
     * player's title memory now uses the media-typed [titleKeyFor] overload.
     */
    fun titleKeyFor(parentId: String?, mediaId: String?): String? =
        parentId?.takeIf { it.isNotBlank() }
            ?: mediaId?.takeIf { it.isNotBlank() }

    /** Movie/series normalize to two namespaces; other types keep their own. */
    fun normalizedMediaType(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "movie" -> "movie"
        "tv", "series", "show", "anime", "anime.series" -> "series"
        null, "" -> "unknown"
        else -> raw.trim().lowercase()
    }

    /**
     * One canonical spelling of an id: TMDB ids always spell `tmdb:<n>` (bare
     * numbers and `tmdb_<n>` normalize to it), IMDb ids keep their `tt...`
     * form. When a resolved TMDB id is handed in for an IMDb id, the TMDB form
     * wins so the two twins write the same key.
     */
    fun canonicalId(raw: String?, resolvedTmdbId: Int? = null): String? {
        val id = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (id.startsWith("tt", ignoreCase = true)) {
            if (resolvedTmdbId != null && resolvedTmdbId > 0) return "tmdb:$resolvedTmdbId"
            return id.lowercase()
        }
        val lower = id.lowercase()
        val digits = when {
            lower.startsWith("tmdb:") -> id.substringAfter(':').substringBefore(':').trim()
            lower.startsWith("tmdb_") -> id.substringAfter('_').trim()
            id.all { it.isDigit() } -> id
            else -> null
        }
        if (!digits.isNullOrEmpty() && digits.all { it.isDigit() }) {
            return "tmdb:${digits.trimStart('0').ifEmpty { "0" }}"
        }
        return id
    }

    /**
     * Identity of one title for playback memory: media type + canonical id.
     * A movie and a series sharing a TMDB number are different titles, while
     * one title's `tt...` / `tmdb:<n>` spellings collapse when the resolved
     * TMDB id proves they are the same record.
     */
    fun titleKeyFor(
        parentId: String?,
        mediaId: String?,
        mediaType: String?,
        resolvedTmdbId: Int? = null
    ): String? {
        val raw = parentId?.takeIf { it.isNotBlank() }
            ?: mediaId?.takeIf { it.isNotBlank() }
            ?: return null
        val id = canonicalId(raw, resolvedTmdbId) ?: return null
        return "${normalizedMediaType(mediaType)}::$id"
    }

    /**
     * Moves one pre-typed legacy entry onto its typed key, and only when the
     * canonical id matches. It MOVES (the old key is removed) so a bare
     * `tmdb:<n>` entry cannot widen onto both a movie and a series sharing
     * that number. An existing typed entry is never overwritten.
     */
    @Synchronized
    fun migrateLegacyTitleKey(context: Context, legacyKey: String?, typedKey: String?) {
        if (legacyKey.isNullOrBlank() || typedKey.isNullOrBlank()) return
        if (legacyKey == typedKey) return
        runCatching {
            val entries = LinkedHashMap(read(context).entries)
            val source = entries[legacyKey] ?: return
            if (typedKey in entries) return
            val typedId = typedKey.substringAfter("::", missingDelimiterValue = "")
            if (typedId.isBlank() || canonicalId(legacyKey) != typedId) return
            entries[typedKey] = source
            entries.remove(legacyKey)
            write(context, Store(entries))
        }.onFailure {
            Log.w(TAG, "legacy title prefs migration failed: ${it.message}")
        }
    }

    /**
     * Merges the two provable id flavours for one title into the canonical
     * TMDB typed key. Callers pass an explicit (imdb, tmdb) pair from a
     * resolution lookup; without that proof nothing is merged.
     */
    @Synchronized
    fun migrateTwinTitleKeys(
        context: Context,
        mediaType: String?,
        imdbId: String?,
        tmdbId: Int?
    ) {
        val imdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) } ?: return
        val tmdb = tmdbId?.takeIf { it > 0 } ?: return
        val canonical = titleKeyFor(null, "tmdb:$tmdb", mediaType) ?: return
        val twin = titleKeyFor(null, imdb, mediaType) ?: return
        runCatching {
            val entries = LinkedHashMap(read(context).entries)
            val sources = listOf(canonical, twin, imdb, "tmdb:$tmdb").distinct()
            val found = sources.mapNotNull { key -> entries[key]?.let { key to it } }
            if (found.isEmpty()) return
            val latest = found.maxByOrNull { it.second.at }?.second ?: return
            sources.forEach { key -> if (key != canonical) entries.remove(key) }
            entries[canonical] = latest
            write(context, Store(entries))
        }.onFailure {
            Log.w(TAG, "twin title prefs migration failed: ${it.message}")
        }
    }

    fun remember(context: Context, key: String?, prefs: Prefs) {
        if (key.isNullOrBlank()) return
        runCatching {
            val entries = LinkedHashMap(read(context).entries)
            if (prefs.isEmpty) {
                // Nothing to remember: drop the row so we never resurrect a
                // stale choice after the user put everything back to Auto.
                if (entries.remove(key) != null) write(context, Store(entries))
                return
            }
            entries[key] = Entry(prefs = prefs, at = System.currentTimeMillis())

            if (entries.size > MAX_ENTRIES) {
                entries.entries
                    .sortedBy { it.value.at }
                    .take(entries.size - MAX_ENTRIES)
                    .forEach { entries.remove(it.key) }
            }

            write(context, Store(entries))
        }.onFailure {
            Log.w(TAG, "remember title prefs failed: ${it.message}")
        }
    }

    fun get(context: Context, key: String?): Prefs? {
        if (key.isNullOrBlank()) return null
        return runCatching {
            read(context).entries[key]?.prefs?.let { prefs ->
                // Clamp at read so a stale or hand-edited blob can never apply an
                // out-of-range mode; the -1 follow-global sentinel is preserved.
                prefs.copy(
                    aspectRatio = AspectRatioRules.clampStoredOverride(prefs.aspectRatio)
                )
            }
        }.getOrNull()
    }

    fun forget(context: Context, key: String?) {
        if (key.isNullOrBlank()) return
        runCatching {
            val entries = LinkedHashMap(read(context).entries)
            if (entries.remove(key) != null) write(context, Store(entries))
        }
    }

    fun clear(context: Context) {
        runCatching { prefs(context).edit().remove(KEY_ENTRIES).apply() }
    }

    private fun read(context: Context): Store {
        val raw = AppPreferences.getPlayerTitlePrefsJson(context)
            ?: prefs(context).getString(KEY_ENTRIES, null)
            ?: return Store()
        return runCatching { json.decodeFromString(Store.serializer(), raw) }
            .getOrElse {
                // A corrupt blob must never affect playback.
                Log.w(TAG, "title prefs blob unreadable; resetting (${it.message})")
                Store()
            }
    }

    private fun write(context: Context, store: Store) {
        val encoded = json.encodeToString(Store.serializer(), store)
        AppPreferences.setPlayerTitlePrefsJson(context, encoded)
        // Keep the old profile file in step for downgrade-safe local reads;
        // the synced display pref is the source of truth.
        prefs(context).edit().putString(KEY_ENTRIES, encoded).apply()
    }

    /**
     * Per-title merge for the synced blob: an incoming entry wins only when
     * its timestamp is newer than the local entry for that same canonical key;
     * untouched titles on either side survive.
     */
    fun mergeSyncedJson(localJson: String?, remoteJson: String): String {
        val local = runCatching {
            localJson?.let { json.decodeFromString(Store.serializer(), it) }
        }.getOrNull() ?: Store()
        val remote = runCatching {
            json.decodeFromString(Store.serializer(), remoteJson)
        }.getOrNull() ?: return localJson ?: remoteJson
        val merged = LinkedHashMap(local.entries)
        remote.entries.forEach { (key, incoming) ->
            val existing = merged[key]
            if (existing == null || incoming.at >= existing.at) merged[key] = incoming
        }
        if (merged.size > MAX_ENTRIES) {
            merged.entries
                .sortedBy { it.value.at }
                .take(merged.size - MAX_ENTRIES)
                .forEach { merged.remove(it.key) }
        }
        return json.encodeToString(Store.serializer(), Store(merged))
    }

    private fun prefs(context: Context) =
        PrefsStore.file(context.applicationContext, ProfileStorage.prefsName(context.applicationContext, PREFS_BASE))
}
