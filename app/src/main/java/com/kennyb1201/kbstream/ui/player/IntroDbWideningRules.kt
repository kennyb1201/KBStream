package com.kennyb1201.kbstream.ui.player

import java.util.Locale

/**
 * The pure rules of the IntroDB skip-segment widening (spec 2026-12-16):
 * identity and numbering, cache keys/TTLs, candidate ranking and local
 * wrong-timing suppression. No Android, no network and no JSON parsing here -
 * the readers and the cache store live beside this file.
 */

/** Everything the chain needs to ask about one playback episode, or the movie. */
internal data class IntroDbIdentity(
    val parentId: String,
    val tmdbSeason: Int? = null,
    val tmdbEpisode: Int? = null,
    val tvdbId: Int? = null,
    /** The chosen non-official order type from TVDB's seasonTypes picker, or null for aired order. */
    val orderType: String? = null,
    /** This episode's (season, episode) in [orderType], from the local catalogue. */
    val orderSeason: Int? = null,
    val orderEpisode: Int? = null,
    /** TVDB aired-order numbers when the local catalogue/store can prove them. */
    val airedSeason: Int? = null,
    val airedEpisode: Int? = null,
    val durationMs: Long? = null,
    /** Running total episode number when an anime mapping supplies one. */
    val absoluteEpisode: Int? = null,
    /** Language component, so different audio languages do not share an entry. */
    val language: String? = null,
    /** Profile/kids component, so kids and adult entries never share an entry. */
    val profileKey: String? = null
) {
    val hasEpisode: Boolean get() = tmdbSeason != null && tmdbEpisode != null
    val hasPartialEpisode: Boolean get() = (tmdbSeason != null) != (tmdbEpisode != null)
}

/** Canonical parent identity used by cache keys and suppression matching. */
internal fun introDbCanonicalParentId(parentId: String): String {
    val raw = parentId.trim()
    if (isSkipDbImdbId(raw)) return raw.lowercase(Locale.ROOT)
    if (raw.startsWith("tvdb:", ignoreCase = true)) {
        val n = raw.substringAfter(':').trim().toIntOrNull()
        if (n != null && n > 0) return "tvdb:$n"
    }
    tmdbIdFromParentId(raw)?.let { return "tmdb:$it" }
    return raw.lowercase(Locale.ROOT)
}

internal fun introDbCanonicalTitleId(parentId: String, tvdbId: Int?): String =
    tvdbId?.takeIf { it > 0 }?.let { "tvdb:$it" } ?: introDbCanonicalParentId(parentId)

/** One unique air-date match; ambiguous days never pick the first episode. */
internal fun uniqueAirDateIndex(airDates: List<String?>, airDate: String?): Int? {
    val day = airDate?.take(10)?.trim().orEmpty()
    if (day.isEmpty()) return null
    val matches = airDates.indices.filter { airDates[it]?.take(10) == day }
    return matches.singleOrNull()
}

/** SkipDB `match` weighting: exact beats shifted beats agnostic; out-of-range is 0. */
internal fun skipDbMatchWeight(match: String?): Double? = when (match?.trim()?.lowercase(Locale.ROOT)) {
    "exact" -> 1.0
    "shifted" -> 0.75
    "agnostic" -> 0.6
    "out-of-range", "out_of_range", "outofrange" -> 0.0
    else -> null
}

internal fun skipDbConfidence(match: String?, stated: Double?): Double? {
    val weight = skipDbMatchWeight(match) ?: return stated
    return if (stated == null) weight else minOf(stated, weight)
}

/** One order spelling's translation into TheIntroDB v4's `mapping` vocabulary. */
internal data class IntroDbMappingResult(
    /** Null when no mapping is sent (blank/official/unknown). */
    val apiValue: String?,
    /** True for a non-blank stored type this app does not recognise. */
    val unmappedType: Boolean
)

/**
 * TVDB's `seasonTypes[].type` -> TheIntroDB's `mapping` spelling.
 *
 * The chosen type came from the series' own picker, so a recognised value is
 * proof the series carries that order. Unknown spellings fail soft: no mapping
 * is sent, TMDB numbers are queried, and diagnostics say `unmapped-type`.
 * Jellyfin-style spellings are accepted because TVDB and Jellyfin swap the same
 * small vocabulary; `order` suffixes and case are ignored. Values per the v4
 * API docs at theintrodb.org (default/official/dvd/alternate/absolute/regional
 * plus Jellyfin spellings).
 */
internal fun resolveIntroDbMapping(seasonType: String?): IntroDbMappingResult {
    val raw = seasonType?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (raw.isEmpty()) return IntroDbMappingResult(apiValue = null, unmappedType = false)
    val compact = raw
        .removePrefix("jellyfin-")
        .removePrefix("jellyfin_")
        .removePrefix("jellyfin ")
        .removeSuffix(" order")
        .trim()
    return when (compact) {
        "official", "default", "aired", "airing", "original", "tv" ->
            IntroDbMappingResult(apiValue = "official", unmappedType = false)
        "dvd" -> IntroDbMappingResult(apiValue = "dvd", unmappedType = false)
        "alternate", "alternative", "alt" ->
            IntroDbMappingResult(apiValue = "alternate", unmappedType = false)
        "absolute" -> IntroDbMappingResult(apiValue = "absolute", unmappedType = false)
        "regional" -> IntroDbMappingResult(apiValue = "regional", unmappedType = false)
        else -> IntroDbMappingResult(apiValue = null, unmappedType = true)
    }
}

/** TheTheIntroDB's `mapping` value, or null when none should be sent. */
internal fun introDbMappingSpelling(seasonType: String?): String? =
    resolveIntroDbMapping(seasonType).apiValue

/** The `mapping=` word the diagnostics line carries: none, a value, or unmapped-type. */
internal fun introDbMappingDiagnostic(identity: IntroDbIdentity): String {
    val resolved = resolveIntroDbMapping(identity.orderType)
    return when {
        resolved.unmappedType -> "unmapped-type"
        resolved.apiValue != null &&
            resolved.apiValue != "official" &&
            identity.orderSeason != null &&
            identity.orderEpisode != null -> resolved.apiValue
        else -> "none"
    }
}

/** A TMDB numeric id from `tmdb:<n>` or a bare numeric parent id. */
internal fun tmdbIdFromParentId(parentId: String): Int? {
    val id = parentId.trim()
    val numeric = when {
        id.startsWith("tmdb:", ignoreCase = true) -> id.substringAfter(':')
        id.all { it.isDigit() } -> id
        else -> return null
    }
    return numeric.toIntOrNull()?.takeIf { it > 0 }
}

/**
 * TheIntroDB's identity query. Canonical `tvdb_id` first (v4 keys its bodies by
 * it), then IMDb, then TMDB, matching v4's own resolution preference. The v4
 * `GET /media` read is keyless; anonymous reads have a 5,000/day per-IP budget.
 */
internal fun introDbMediaIdQuery(identity: IntroDbIdentity): String? {
    identity.tvdbId?.takeIf { it > 0 }?.let { return "tvdb_id=$it" }
    val parent = identity.parentId.trim()
    if (isSkipDbImdbId(parent)) return "imdb_id=${urlEncode(parent)}"
    tmdbIdFromParentId(parent)?.let { return "tmdb_id=$it" }
    return null
}

/**
 * TheIntroDB v4 query string, without the base URL.
 *
 * Sends `mapping=<order>` and the order S/E only for a known non-official order
 * whose catalogue row is known. Official/no order sends TMDB S/E unchanged.
 * `duration_ms` is sent whenever known so the service can separate cuts.
 */
internal fun introDbMediaQuery(
    identity: IntroDbIdentity,
    ignoreMapping: Boolean = false
): String? {
    if (identity.hasPartialEpisode) return null
    val idQuery = introDbMediaIdQuery(identity) ?: return null
    val resolved = resolveIntroDbMapping(identity.orderType)
    val orderKnown = identity.orderSeason != null && identity.orderEpisode != null
    val useMapping = !ignoreMapping &&
        resolved.apiValue != null &&
        resolved.apiValue != "official" &&
        orderKnown
    val season = if (useMapping) identity.orderSeason else identity.tmdbSeason
    val episode = if (useMapping) identity.orderEpisode else identity.tmdbEpisode
    val query = mutableListOf(idQuery)
    if (season != null && episode != null) {
        query += "season=$season"
        query += "episode=$episode"
    }
    if (useMapping) query += "mapping=${resolved.apiValue}"
    identity.durationMs?.takeIf { it > 0L }?.let { query += "duration_ms=$it" }
    return query.joinToString("&")
}

/**
 * IntroDB.app's query string (after `/segments?`). It stores TVDB aired order
 * and has no mapping parameter, so it is asked with aired-order numbers when
 * known and TMDB numbers otherwise - NEVER the chosen alternate order numbers.
 * (api.introdb.app/submitting and /errors-and-limits: keyless reads, S/E follow
 * TVDB aired order.)
 */
internal fun introDbAppQuery(identity: IntroDbIdentity): String? {
    if (identity.hasPartialEpisode) return null
    val parent = introDbCanonicalParentId(identity.parentId)
    if (!isSkipDbImdbId(parent)) return null
    val encoded = urlEncode(parent)
    if (!identity.hasEpisode) return "imdb_id=$encoded&is_movie=true"
    val season = identity.airedSeason ?: identity.tmdbSeason
    val episode = identity.airedEpisode ?: identity.tmdbEpisode
    return "imdb_id=$encoded&season=$season&episode=$episode"
}

/** Full IntroDB.app URL, or null when this identity has no IMDb id. */
internal fun introDbAppSegmentsUrl(identity: IntroDbIdentity): String? =
    introDbAppQuery(identity)?.let { "https://api.introdb.app/segments?$it" }

/** Full TheIntroDB v4 URL, or null when no id flavor can be queried. */
internal fun introDbMediaUrl(
    identity: IntroDbIdentity,
    ignoreMapping: Boolean = false
): String? = introDbMediaQuery(identity, ignoreMapping)
    ?.let { "$INTRO_DB_MEDIA_URL?$it" }

// ── Cache key / TTL / diagnostics (F2) ────────────────────────────────────

/** Bumped when the shape or semantics of cached/network answers change. */
internal const val INTRO_DB_CHAIN_VERSION = 2

internal const val INTRO_DB_CACHE_VERSION = 1
internal const val INTRO_DB_CACHE_MAX_ENTRIES = 256
internal const val INTRO_DB_CACHE_MAX_BYTES = 2L * 1024L * 1024L
internal const val INTRO_DB_CACHE_POSITIVE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
internal const val INTRO_DB_CACHE_NEGATIVE_TTL_MS = 24L * 60L * 60L * 1000L

/** Rounds to the nearest whole minute; ±seconds of container padding share a bucket. */
internal fun introDbDurationBucketMs(durationMs: Long?): Long? {
    val ms = durationMs?.takeIf { it > 0L } ?: return null
    return ((ms + 30_000L) / 60_000L) * 60_000L
}

/**
 * Cache key: `parentId | tmdbSeason | tmdbEpisode | orderType-or-official |
 * durationBucket | animeSkipClientPresent`. A movie omits S/E; the title is
 * not part of the key (the ids already name the episode).
 */
internal fun introDbCacheKey(
    identity: IntroDbIdentity,
    animeSkipClientPresent: Boolean
): String {
    val parts = mutableListOf(introDbCanonicalTitleId(identity.parentId, identity.tvdbId))
    if (identity.hasEpisode) {
        parts += identity.tmdbSeason.toString()
        parts += identity.tmdbEpisode.toString()
    }
    val order = identity.orderType?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
        if (resolveIntroDbMapping(raw).apiValue == "official") "official"
        else raw.lowercase(Locale.ROOT)
    } ?: "official"
    val orderKey = if (order != "official" && identity.orderSeason != null && identity.orderEpisode != null) {
        "$order:${identity.orderSeason}:${identity.orderEpisode}"
    } else {
        order
    }
    parts += orderKey
    parts += introDbDurationBucketMs(identity.durationMs)?.toString() ?: "none"
    parts += if (animeSkipClientPresent) "1" else "0"
    parts += identity.language?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: "any"
    parts += identity.profileKey?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: "global"
    return parts.joinToString("|")
}

/**
 * Cache-write rule: only a full answer caches; a positive answer also needs a
 * known duration bucket so it can never sit under `none`.
 */
internal fun introDbCacheWritable(
    identity: IntroDbIdentity,
    fullAnswer: Boolean,
    hasStamps: Boolean
): Boolean = fullAnswer && (!hasStamps || introDbDurationBucketMs(identity.durationMs) != null)

/** Positive entries live 7 days; empty ("asked, answered nothing") entries 24 hours. */
internal fun introDbCacheTtlMs(hasStamps: Boolean): Long =
    if (hasStamps) INTRO_DB_CACHE_POSITIVE_TTL_MS else INTRO_DB_CACHE_NEGATIVE_TTL_MS

/** One cached network answer, never including chapter-derived stamps. */
internal data class IntroDbCacheEntry(
    val createdAtMs: Long,
    val ttlMs: Long,
    val stamps: List<IntroDbStamp>,
    val prefetched: Boolean = false,
    val filled: List<Pair<IntroDbMarkerType, IntroDbSource>> = introDbFilledKinds(stamps)
) {
    fun isExpired(nowMs: Long): Boolean =
        nowMs < createdAtMs || nowMs - createdAtMs >= ttlMs
}

/** One entry per kind: which source filled it, in chain precedence order. */
internal fun introDbFilledKinds(stamps: List<IntroDbStamp>): List<Pair<IntroDbMarkerType, IntroDbSource>> =
    stamps.map { it.type to it.source }.distinctBy { it.first }

/** A cached answer and how it was served, used only by the lookup wrapper. */
internal data class IntroDbCacheHit(
    val entry: IntroDbCacheEntry,
    val outcome: String
)

/** The chain's result, separating answered-empty from no-answer (all legs failed). */
internal enum class IntroDbLegWord(val word: String, val answered: Boolean) {
    ANSWERED("answered", true),
    EMPTY("empty", true),
    NOT_FOUND("404", true),
    TIMEOUT("timeout", false),
    RATE_LIMITED("429", false),
    SERVER_ERROR("error", false),
    ERROR("error", false)
}

internal data class IntroDbLegRecord(val leg: String, val word: IntroDbLegWord)

/** 404 is an answered-empty; timeout/429/5xx/unreadable are unanswered. */
internal fun classifyIntroDbHttp(code: Int?, hasBody: Boolean): IntroDbLegWord = when {
    code == null || code == 0 -> IntroDbLegWord.TIMEOUT
    code == 404 -> IntroDbLegWord.NOT_FOUND
    code == 429 -> IntroDbLegWord.RATE_LIMITED
    code in 200..299 -> if (hasBody) IntroDbLegWord.ANSWERED else IntroDbLegWord.EMPTY
    code in 500..599 -> IntroDbLegWord.SERVER_ERROR
    else -> IntroDbLegWord.ERROR
}

/** The chain's result, separating answered-empty from no-answer (all legs failed). */
internal data class IntroDbChainResult(
    val stamps: List<IntroDbStamp>,
    val legsAnswered: Int,
    val legsAsked: Int,
    val mappingDiagnostic: String,
    val allLegsFailed: Boolean,
    val elapsedMs: Long = 0L,
    val legOutcomes: List<IntroDbLegRecord> = emptyList()
) {
    val fullAnswer: Boolean get() = legsAsked > 0 && legsAnswered == legsAsked
}

/** Pure formatting for the one counts-only diagnostics line per playback lookup. */
internal fun formatIntroDbLookupDiagnostic(
    cache: String,
    legsAnswered: Int,
    legsAsked: Int,
    stamps: List<IntroDbStamp>,
    mapping: String,
    ms: Long,
    legOutcomes: List<IntroDbLegRecord> = emptyList(),
    write: String = ""
): String {
    val kinds = IntroDbMarkerType.entries.map { it.name.lowercase(Locale.ROOT) }
        .filter { name -> stamps.any { it.type.name.lowercase(Locale.ROOT) == name } }
        .ifEmpty { listOf("none") }
    val sources = IntroDbSource.entries.map { it.label }
        .filter { label -> stamps.any { it.source.label == label } }
        .ifEmpty { listOf("none") }
    val writeWord = write.ifEmpty {
        when {
            cache != "miss" -> "none"
            legsAsked > 0 && legsAnswered < legsAsked -> "partial-never-cached"
            stamps.isNotEmpty() -> "positive"
            else -> "negative"
        }
    }
    return buildString {
        append("intro.lookup cache=").append(cache)
        append(" write=").append(writeWord)
        append(" legs=").append(legsAnswered).append('/').append(legsAsked)
        append(" kinds=").append(kinds.joinToString(","))
        append(" sources=").append(sources.joinToString(","))
        append(" mapping=").append(mapping)
        append(" ms=").append(ms.coerceAtLeast(0L))
        legOutcomes.forEach { record ->
            append(' ').append(record.leg).append('=').append(record.word.word)
        }
    }
}

// ── Candidate choice (F3) ─────────────────────────────────────────────────

/** One source row before collapse, with the optional submission count of its JSON row. */
internal data class IntroDbCandidate(
    val stamp: IntroDbStamp,
    val submissionCount: Int? = null
)

/**
 * Highest confidence, then highest submission_count when present, then earliest
 * start. A below-floor confidence still wins when it is the only row.
 */
internal fun chooseIntroDbCandidate(candidates: List<IntroDbCandidate>): IntroDbStamp? =
    candidates.minWithOrNull(
        compareByDescending<IntroDbCandidate> {
            it.stamp.confidence ?: Double.NEGATIVE_INFINITY
        }
            .thenByDescending { it.submissionCount ?: -1 }
            .thenBy { it.stamp.startMs }
    )?.stamp

/** Collapse candidates to one row per kind, keeping first-seen kind order. */
internal fun collapseIntroDbCandidates(
    candidates: List<IntroDbCandidate>
): List<IntroDbStamp> {
    if (candidates.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<IntroDbMarkerType, MutableList<IntroDbCandidate>>()
    candidates.forEach { candidate ->
        grouped.getOrPut(candidate.stamp.type) { mutableListOf() } += candidate
    }
    return grouped.values.mapNotNull(::chooseIntroDbCandidate)
}

// ── Local suppression + AniSkip vote (F4) ────────────────────────────────

internal const val INTRO_DB_SUPPRESSION_KEY = "hidden_skip_segments"

/** F3: hidden segments expire after ninety days. */
internal const val INTRO_DB_SUPPRESSION_TTL_MS = 90L * 24L * 60L * 60L * 1000L

/** One per-profile, per-episode wrong-timing suppression. */
internal data class IntroDbSuppression(
    val parentId: String,
    val season: Int?,
    val episode: Int?,
    val kind: IntroDbMarkerType,
    val source: IntroDbSource,
    /** 0 means a legacy 5-part entry: kept non-expiring on decode. */
    val hiddenAtMs: Long = 0L
) {
    fun isExpired(nowMs: Long): Boolean =
        hiddenAtMs > 0L && nowMs >= hiddenAtMs + INTRO_DB_SUPPRESSION_TTL_MS

    fun encode(): String = listOf(
        introDbCanonicalParentId(parentId),
        season?.toString().orEmpty(),
        episode?.toString().orEmpty(),
        kind.name,
        source.name,
        hiddenAtMs.toString()
    ).joinToString("|")

    companion object {
        fun decode(raw: String): IntroDbSuppression? {
            val parts = raw.split('|')
            if (parts.size != 5 && parts.size != 6) return null
            val kind = runCatching { IntroDbMarkerType.valueOf(parts[3]) }.getOrNull() ?: return null
            val source = runCatching { IntroDbSource.valueOf(parts[4]) }.getOrNull() ?: return null
            return IntroDbSuppression(
                parentId = introDbCanonicalParentId(parts[0]),
                season = parts[1].takeIf { it.isNotEmpty() }?.toIntOrNull(),
                episode = parts[2].takeIf { it.isNotEmpty() }?.toIntOrNull(),
                kind = kind,
                source = source,
                hiddenAtMs = parts.getOrNull(5)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            )
        }
    }
}

internal fun encodeIntroDbSuppressions(values: Collection<IntroDbSuppression>): String =
    values.map { it.encode() }.filter { it.isNotBlank() }.distinct().sorted().joinToString("\n")

internal fun decodeIntroDbSuppressions(raw: String?): Set<IntroDbSuppression> =
    raw?.split('\n').orEmpty()
        .mapNotNull { line ->
            line.trim().takeIf { it.isNotEmpty() }?.let { IntroDbSuppression.decode(it) }
        }
        .toSet()

/** Filters a stamp list for the current episode; other kinds and sources survive. */
internal fun filterSuppressedIntroDbStamps(
    stamps: List<IntroDbStamp>,
    suppressed: Set<IntroDbSuppression>,
    parentId: String,
    season: Int?,
    episode: Int?,
    nowMs: Long = System.currentTimeMillis()
): List<IntroDbStamp> {
    val active = suppressed.filterNot { it.isExpired(nowMs) }
    if (stamps.isEmpty() || active.isEmpty()) return stamps
    val parent = introDbCanonicalParentId(parentId)
    return stamps.filterNot { stamp ->
        active.any { item ->
            introDbCanonicalParentId(item.parentId) == parent &&
                item.season == season &&
                item.episode == episode &&
                item.kind == stamp.type &&
                item.source == stamp.source
        }
    }
}

