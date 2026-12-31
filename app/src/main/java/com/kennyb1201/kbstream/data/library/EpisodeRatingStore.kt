package com.kennyb1201.kbstream.data.library

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * H4: local half-star episode and season ratings (0.5 steps on the 1-10 scale).
 *
 * Deliberately separate from [TasteSignals]: rating an episode or a season
 * never edits the title's own rating or thumb. The file is profile-scoped, so
 * a kids profile (local-only by ruling) and the persistent Guest profile each
 * keep their own rows with full parity. No tracker leg in this app carries
 * per-episode or per-season scores today, so this store is the local source of
 * truth and fan-out stays closed until such a leg exists.
 */
object EpisodeRatingStore {

    const val MIN_RATING = 0.5
    const val MAX_RATING = 10.0
    const val STEP = 0.5

    private const val PREFS_BASE = "kbstream_episode_ratings"
    private const val KEY_ENTRIES = "entries_v1"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class Entry(
        val key: String = "",
        val rating: Double = 0.0,
        val updatedAt: Long = 0L
    )

    @Serializable
    private data class Store(
        val entries: List<Entry> = emptyList()
    )

    /** Clamps to the 0.5..10 half-star grid; null means invalid/clear. */
    fun normalizeRating(rating: Double?): Double? {
        if (rating == null || !rating.isFinite()) return null
        val steps = (rating / STEP).roundToInt()
        if (steps <= 0) return null
        val snapped = (steps * STEP).coerceIn(MIN_RATING, MAX_RATING)
        return (snapped * 2.0).roundToInt() / 2.0
    }

    /** Format one half-star value in the app number locale (e.g. 4,5 / 4.5). */
    fun formatRating(
        rating: Double,
        locale: java.util.Locale =
            com.kennyb1201.kbstream.data.settings.AppLanguage.currentDisplayLocale()
    ): String {
        val value = normalizeRating(rating) ?: rating
        return if (value == value.toLong().toDouble()) {
            value.toLong().toString()
        } else {
            String.format(locale, "%.1f", value)
        }
    }

    private fun titleKey(
        mediaType: String?,
        ids: List<String?>,
        title: String?,
        year: Int?
    ): String {
        val keys = TasteSignals.keysFor(mediaType, ids, title, year)
            .filter { it.isNotBlank() }
            .sorted()
        if (keys.isNotEmpty()) return keys.joinToString("|")
        return "${mediaType.orEmpty()}|${title.orEmpty().trim().lowercase()}|${year ?: "*"}"
    }

    private fun storageKey(
        mediaType: String?,
        ids: List<String?>,
        title: String?,
        year: Int?,
        season: Int,
        episode: Int?
    ): String = titleKey(mediaType, ids, title, year) +
        "|s$season|e${episode ?: 0}"

    private fun prefs(context: Context) = Prefs.file(
        context.applicationContext,
        ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
    )

    private fun readAll(context: Context): List<Entry>? {
        val raw = prefs(context).getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching { json.decodeFromString(Store.serializer(), raw).entries }.getOrNull()
    }

    fun ratingFor(
        context: Context,
        mediaType: String?,
        ids: List<String?>,
        title: String?,
        year: Int?,
        season: Int,
        episode: Int?
    ): Double? {
        val key = storageKey(mediaType, ids, title, year, season, episode)
        return readAll(context)?.firstOrNull { it.key == key }?.rating?.let(::normalizeRating)
    }

    /** Stores or clears one episode ([episode] non-null) or season score. */
    @Synchronized
    fun setRating(
        context: Context,
        mediaType: String?,
        ids: List<String?>,
        title: String?,
        year: Int?,
        season: Int,
        episode: Int?,
        rating: Double?
    ): Boolean {
        val key = storageKey(mediaType, ids, title, year, season, episode)
        if (key.isBlank()) return false
        val current = readAll(context) ?: return false
        val normalized = normalizeRating(rating)
        val next = if (normalized == null) {
            current.filterNot { it.key == key }
        } else {
            current.filterNot { it.key == key } + Entry(
                key = key,
                rating = normalized,
                updatedAt = System.currentTimeMillis()
            )
        }
        val encoded = json.encodeToString(Store.serializer(), Store(next))
        return runCatching {
            prefs(context).edit().putString(KEY_ENTRIES, encoded).apply()
            true
        }.getOrDefault(false)
    }
}
