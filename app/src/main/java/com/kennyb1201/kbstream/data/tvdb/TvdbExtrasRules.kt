package com.kennyb1201.kbstream.data.tvdb

import com.kennyb1201.kbstream.data.sync.KidsMode

/**
 * Pure gap-fill rules for F7-F21 (spec 2026-12-14, rounds 2 and 3).
 *
 * Every rule here is gap-fill only: an existing TMDB/BingeCat/Simkl value is
 * kept unless the TVDB value is stricter where the kids gate needs it (F7:
 * "strictest known wins"). The rules are pure Kotlin so the JVM tests can pin
 * them without a device.
 */

// ── F7: content ratings ──────────────────────────────────────────────────

/** One chosen rating and the source that supplied it. */
internal data class TvdbRatingFill(
    val rating: String,
    val source: String
)

/** Country preference order for the kids gate: US first, then UK, then the rest. */
private val TVDB_COUNTRY_PREFERENCE = listOf("usa", "us", "gbr", "gb")

/**
 * Picks the TVDB content rating used for the kids gate. US/UK come first (the
 * app's ceiling rules are US-based); a value that [KidsMode.ratingToAge] cannot
 * rank is skipped so a junk TVDB string cannot hide a real rating.
 */
internal fun pickTvdbContentRating(
    ratings: List<TvdbContentRating>,
    preferredCountries: List<String> = TVDB_COUNTRY_PREFERENCE
): TvdbContentRating? {
    if (ratings.isEmpty()) return null
    val usable = ratings.filter {
        it.rating.isNotBlank() && KidsMode.ratingToAge(it.rating) != null
    }
    if (usable.isEmpty()) return null
    preferredCountries.forEach { country ->
        usable.firstOrNull { it.country.trim().equals(country, ignoreCase = true) }
            ?.let { return it }
    }
    return usable.firstOrNull()
}

/**
 * The strictest known rating across TMDB and TVDB (F7).
 *
 * Returns null when neither source has a rankable rating. Equal ranks keep the
 * existing source: TVDB only breaks a tie/unknown, never loosens a known one.
 */
internal fun tvdbStrictestRating(
    tmdbRating: String?,
    tvdbRatings: List<TvdbContentRating>
): TvdbRatingFill? {
    val tmdbAge = KidsMode.ratingToAge(tmdbRating)
    val tvdb = pickTvdbContentRating(tvdbRatings)
    val tvdbAge = KidsMode.ratingToAge(tvdb?.rating)
    return when {
        tmdbAge != null && tvdbAge != null ->
            if (tvdbAge > tmdbAge) {
                TvdbRatingFill(tvdb!!.rating.trim(), "tvdb")
            } else {
                TvdbRatingFill(tmdbRating!!.trim(), "tmdb")
            }
        tmdbAge != null -> TvdbRatingFill(tmdbRating!!.trim(), "tmdb")
        tvdbAge != null -> TvdbRatingFill(tvdb!!.rating.trim(), "tvdb")
        else -> null
    }
}

/** The diagnostics line naming the rating source; never a credential. */
internal fun tvdbRatingTraceLine(
    tvdbId: Int?,
    rating: String?,
    source: String
): String = "tvdb.rating tvdbId=${tvdbId ?: "none"} source=$source rating=${rating ?: "none"}"

// ── F8: translations ─────────────────────────────────────────────────────

/** The fields TVDB may fill for a title when TMDB's translation is empty. */
internal data class TvdbTranslationFill(
    val name: String? = null,
    val overview: String? = null
) {
    val isEmpty: Boolean get() = name == null && overview == null
}

/** Picks the profile language, then English (`eng`), from TVDB translations. */
internal fun pickTvdbTranslation(
    translations: List<TvdbTranslation>,
    language: String?
): TvdbTranslation? {
    val wanted = language?.trim()?.lowercase().orEmpty()
    if (translations.isEmpty()) return null
    if (wanted.isNotEmpty()) {
        translations.firstOrNull { it.language.trim().equals(wanted, ignoreCase = true) }
            ?.let { return it }
    }
    return translations.firstOrNull { it.language.trim().equals("eng", ignoreCase = true) }
}

/**
 * Fills only blank TMDB title/overview from the TVDB translation. English-first
 * profiles are unchanged unless TMDB's English text itself is missing.
 */
internal fun tvdbTranslationGap(
    tmdbName: String?,
    tmdbOverview: String?,
    translations: List<TvdbTranslation>,
    language: String?
): TvdbTranslationFill? {
    val picked = pickTvdbTranslation(translations, language) ?: return null
    val name = if (tmdbName.isNullOrBlank()) picked.name?.trim()?.takeIf { it.isNotEmpty() } else null
    val overview =
        if (tmdbOverview.isNullOrBlank()) picked.overview?.trim()?.takeIf { it.isNotEmpty() } else null
    val out = TvdbTranslationFill(name, overview)
    return out.takeIf { !it.isEmpty }
}

/** Maps an app BCP-47 tag to TVDB's 3-letter translation code. */
internal fun tvdbTranslationLanguage(contextLanguage: String?): String? =
    tvdbArtLanguage(contextLanguage)

// ── F9/F13/F14/F21: status, dates, chips, score, facts ───────────────────

/** TVDB fills a text field only when the existing source is blank. */
internal fun tvdbGapText(existing: String?, tvdb: String?): String? {
    val value = tvdb?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return if (existing.isNullOrBlank()) value else null
}

/** TVDB fills a list field only when the existing list is empty (deduped). */
internal fun tvdbGapList(existing: List<String>, tvdb: List<String>): List<String> {
    if (existing.isNotEmpty()) return existing
    return tvdb.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

/** The TVDB series/movie score, only when present and on the 0..10 scale. */
internal fun tvdbScoreValue(score: Double?): Double? =
    score?.takeIf { it > 0.0 && it <= 10.0 }

/** Status gap-fill: TVDB's Continuing/Ended only where TMDB has none. */
internal fun tvdbStatusFill(tmdbStatus: String?, tvdbStatus: String?): String? =
    tvdbGapText(tmdbStatus, tvdbStatus)

/** Next/last aired date gap-fill: existing source wins ties. */
internal fun tvdbAiredDateFill(tmdbDate: String?, tvdbDate: String?): String? =
    tvdbGapText(tmdbDate, tvdbDate)

/** A finale marker label from TVDB's `finaleType`, or null when not flagged. */
internal fun tvdbFinaleMarker(finaleType: String?): String? =
    when (finaleType?.trim()?.lowercase()) {
        "series" -> "Series finale"
        "season" -> "Season finale"
        "midseason" -> "Midseason finale"
        else -> null
    }

/** TVDB's finale marker applies only where TMDB did not flag a finale. */
internal fun tvdbFinaleFill(tmdbFinale: String?, tvdbFinaleType: String?): String? =
    if (!tmdbFinale.isNullOrBlank()) null else tvdbFinaleMarker(tvdbFinaleType)

/** Facts gap-fill result: only the missing fields are non-null. */
internal data class TvdbFactsFill(
    val country: String? = null,
    val language: String? = null,
    val firstAired: String? = null,
    val network: String? = null
) {
    val isEmpty: Boolean
        get() = country == null && language == null && firstAired == null && network == null
}

/**
 * F21 facts gap-fill: original country/language, first-aired date and network
 * from TVDB when the existing source has none.
 */
internal fun tvdbFactsGap(
    tmdbCountry: String?,
    tmdbLanguage: String?,
    tmdbFirstAired: String?,
    tmdbNetwork: String?,
    extras: TvdbSeriesExtras?
): TvdbFactsFill? {
    if (extras == null) return null
    val fill = TvdbFactsFill(
        country = tvdbGapText(tmdbCountry, extras.originalCountry),
        language = tvdbGapText(tmdbLanguage, extras.originalLanguage),
        firstAired = tvdbGapText(tmdbFirstAired, extras.firstAired ?: extras.year?.let { "$it" }),
        network = tvdbGapText(tmdbNetwork, extras.networks.firstOrNull())
    )
    return fill.takeIf { !it.isEmpty }
}

/** F13 chip names (genre/tag/network) with duplicate values removed. */
internal fun tvdbChipNames(values: List<String>): List<String> =
    values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

// ── F15: trailer fallback ─────────────────────────────────────────────────

/** Picks TVDB's best trailer, preferring the profile language then English. */
internal fun pickTvdbTrailer(
    trailers: List<TvdbTrailerLink>,
    language: String? = null
): TvdbTrailerLink? {
    val usable = trailers.filter { it.url.isNotBlank() }
    if (usable.isEmpty()) return null
    val wanted = language?.trim()?.lowercase().orEmpty()
    if (wanted.isNotEmpty()) {
        usable.firstOrNull { it.language?.trim()?.equals(wanted, ignoreCase = true) == true }
            ?.let { return it }
    }
    return usable.firstOrNull {
        it.language.isNullOrBlank() || it.language.trim().equals("eng", ignoreCase = true)
    } ?: usable.first()
}

/** Extracts the YouTube video key from a TVDB trailer URL, if it is YouTube. */
internal fun tvdbTrailerYoutubeKey(url: String): String? {
    val text = url.trim()
    if (text.isEmpty()) return null
    Regex("""(?:youtube\.com/(?:watch\?v=|embed/|shorts/)|youtu\.be/)([A-Za-z0-9_-]{6,})""")
        .find(text)?.groupValues?.getOrNull(1)?.let { return it }
    return null
}


// ── F11/F19: episode credits and person images ────────────────────────────

/** Episode credits TVDB may fill when TMDB's episode credits are thin/empty. */
internal data class TvdbEpisodeCreditsFill(
    val guestStars: List<String> = emptyList(),
    val directors: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = guestStars.isEmpty() && directors.isEmpty()
}

/** The threshold below which a TMDB episode cast counts as thin. */
internal const val TVDB_THIN_EPISODE_CAST = 2

/**
 * F11: names only, gap-fill only. TVDB characters fill guest stars when TMDB's
 * episode cast is empty/thin; TVDB crew names fill directors when TMDB has
 * none. No person pages are created here.
 */
internal fun tvdbEpisodeCreditsFill(
    tmdbCastNames: List<String>,
    tmdbDirectors: List<String>,
    characters: List<TvdbCharacterCredit>,
    crewNames: List<String> = emptyList()
): TvdbEpisodeCreditsFill? {
    val guestStars = if (tmdbCastNames.count { it.isNotBlank() } <= TVDB_THIN_EPISODE_CAST) {
        characters.mapNotNull { it.personName.trim().takeIf { name -> name.isNotEmpty() } }
            .distinct()
    } else {
        emptyList()
    }
    val directors = if (tmdbDirectors.none { it.isNotBlank() }) {
        crewNames.mapNotNull { it.trim().takeIf { name -> name.isNotEmpty() } }.distinct()
    } else {
        emptyList()
    }
    val out = TvdbEpisodeCreditsFill(guestStars, directors)
    return out.takeIf { !it.isEmpty }
}

/** F19: a TVDB person image fills only where the existing actor image is missing. */
internal fun tvdbPersonImageFill(tmdbImage: String?, tvdbImage: String?): String? =
    tvdbGapText(tmdbImage, tvdbImage)

/** F19: finds a TVDB character credit's person image by the actor name. */
internal fun tvdbPersonImageFor(
    personName: String,
    characters: List<TvdbCharacterCredit>
): String? {
    val target = personName.trim()
    if (target.isEmpty()) return null
    return characters.firstOrNull {
        it.personName.trim().equals(target, ignoreCase = true)
    }?.image?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * F11: one compact episode credits line (names only), or null when empty.
 * Limited to a few names so the line never overflows the episode card.
 */
internal fun tvdbEpisodeCreditLine(
    guestStars: List<String>,
    directors: List<String>
): String? {
    fun cleaned(values: List<String>): List<String> =
        values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val guests = cleaned(guestStars)
    val dirs = cleaned(directors)
    val parts = ArrayList<String>(2)
    if (guests.isNotEmpty()) {
        val shown = guests.take(3).joinToString(", ")
        val more = if (guests.size > 3) " +${guests.size - 3}" else ""
        parts += "Guest: $shown$more"
    }
    if (dirs.isNotEmpty()) {
        val shown = dirs.take(2).joinToString(", ")
        val more = if (dirs.size > 2) " +${dirs.size - 2}" else ""
        parts += "Director: $shown$more"
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

// ── F12: alternate-title search matching ──────────────────────────────────

/** True when [query] matches the canonical name or one of the aliases. */
internal fun tvdbAliasMatches(
    query: String,
    canonicalName: String?,
    aliases: List<TvdbAlias>
): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return false
    fun matches(name: String?): Boolean {
        val n = name?.trim()?.lowercase().orEmpty()
        if (n.isEmpty()) return false
        return n == q || n.contains(q) || q.contains(n)
    }
    if (matches(canonicalName)) return true
    return aliases.any { matches(it.name) }
}

/** The alias that matched, or null when only the canonical title matched. */
internal fun tvdbMatchedAlias(
    query: String,
    canonicalName: String?,
    aliases: List<TvdbAlias>
): String? {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return null
    if (canonicalName?.trim()?.lowercase()?.let { it == q || it.contains(q) || q.contains(it) } == true) {
        return null
    }
    return aliases.firstOrNull {
        val n = it.name.trim().lowercase()
        n.isNotEmpty() && (n == q || n.contains(q) || q.contains(n))
    }?.name
}

// ── F20: binge math ───────────────────────────────────────────────────────

/** One episode's runtime input: TMDB first, TVDB fill. */
internal data class TvdbBingeEpisode(
    val runtimeMinutes: Int?,
    val watched: Boolean
)

/** The binge-time estimate: labelled estimate, never a promise. */
internal data class TvdbBingeEstimate(
    val totalMinutes: Int,
    val unwatchedMinutes: Int,
    val episodeCount: Int,
    val unwatchedCount: Int
)

/** Runtime gap-fill: TMDB's positive runtime wins, TVDB fills blanks. */
internal fun tvdbRuntimeFill(tmdbRuntime: Int?, tvdbRuntime: Int?): Int? =
    tmdbRuntime?.takeIf { it > 0 } ?: tvdbRuntime?.takeIf { it > 0 }

/** Sums known episode runtimes; unknown runtimes contribute nothing. */
internal fun tvdbBingeEstimate(episodes: List<TvdbBingeEpisode>): TvdbBingeEstimate? {
    val known = episodes.filter { (it.runtimeMinutes ?: 0) > 0 }
    if (known.isEmpty()) return null
    val total = known.sumOf { it.runtimeMinutes ?: 0 }
    val unwatched = known.filter { !it.watched }
    return TvdbBingeEstimate(
        totalMinutes = total,
        unwatchedMinutes = unwatched.sumOf { it.runtimeMinutes ?: 0 },
        episodeCount = known.size,
        unwatchedCount = unwatched.size
    )
}

/** Formats the labelled estimate, e.g. "Est. 12h 30m total · 4h 10m left (12 left)". */
internal fun tvdbBingeEstimateLabel(estimate: TvdbBingeEstimate?): String? {
    if (estimate == null) return null
    fun hm(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }
    val total = hm(estimate.totalMinutes)
    return if (estimate.unwatchedCount == 0) {
        "Est. $total total"
    } else {
        "Est. $total total · ${hm(estimate.unwatchedMinutes)} left (${estimate.unwatchedCount} left)"
    }
}

/** True when the TVDB record has a flagged finale (used by the episode card). */
internal fun tvdbFinaleBadge(finaleType: String?): String? = tvdbFinaleMarker(finaleType)
