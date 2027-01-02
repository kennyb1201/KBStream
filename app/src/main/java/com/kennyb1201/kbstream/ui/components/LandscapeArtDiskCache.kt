package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.util.Locale

/**
 * The landscape-card memo's disk key, TTL, freshness rules and codec.
 *
 * `GlobalLandscapeArtCache` (see `GlobalLandscapeArt.kt`) used to be session-only,
 * so the first browse visit after a cold start resolved every card's TMDB art
 * again - one enriched-metadata call, parse and merge per card, all behind a
 * six-permit semaphore. Revisits in the same session were fast because the
 * memo answered; a cold start paid the whole queue again (field 2026-10-29).
 *
 * What is stored is the PRE-MERGE TMDB pair (`tmdbArt`), never the merged entry:
 * the add-on backdrop fallback and the `tmdbOnly` rule are merge-time inputs
 * (`landscapeArtEntry`), so a changed add-on background or flag can never be
 * served stale from disk. The disk key therefore carries neither of them - one
 * row serves every surface showing the title.
 *
 * The rules live here, free of Android types, so the key, the two TTLs and the
 * codec are pinnable from a JVM test (`LandscapeArtDiskCacheTest`) without
 * standing up a repository. `TmdbRepository` owns the disk table itself (the
 * shared JSON cache and its byte budget); `GlobalLandscapeArtCache` owns when
 * the layer is consulted and what is merged from it.
 */

/**
 * The disk-key prefix; bumping it drops every standing card entry at once.
 *
 * New generation: no row with this prefix has ever been written, so there is
 * nothing to migrate.
 */
internal const val LANDSCAPE_ART_DISK_PREFIX = "landscape_art_v6:"

/** Default language segment when no explicit artwork language is supplied. */
internal const val LANDSCAPE_ART_DEFAULT_LANGUAGE = TmdbLanguage.ENGLISH_IMAGE_LANGUAGE

/**
 * How long an entry WITH artwork is trusted: 30 days, the hero artwork cache's
 * span and for the same reason - a title's alternate backdrop or wordmark
 * changes about as often as TMDB gains an entry.
 */
internal const val LANDSCAPE_ART_DISK_TTL_MS = 30L * 24L * 60L * 60L * 1000L

/**
 * How long a both-null answer is trusted: 24 hours, the entity-logo pair's
 * negative TTL.
 *
 * "TMDB holds no alternate backdrop and no English wordmark" is a real answer -
 * the card must not re-ask on every visit - but a weaker one than artwork, so
 * it expires a day later and artwork uploaded in the meantime appears without a
 * reinstall.
 */
internal const val LANDSCAPE_ART_MISS_TTL_MS = 24L * 60L * 60L * 1000L

/**
 * One card's PRE-MERGE TMDB pair, as it sits on disk.
 *
 * Both halves are nullable and both absences are meaningful: a title TMDB has no
 * alternate backdrop for still has a wordmark, and the reverse. A both-null
 * entry is a real answer under the miss TTL, and it still merges to the
 * request's add-on fallback at read time.
 *
 * Defaults so a row missing a key (an older writer, a hand-edited row) decodes
 * to null rather than throwing - a miss, not a crash.
 */
@JsonClass(generateAdapter = true)
internal data class LandscapeArtDiskEntry(
    /** Clean (textless/null) TMDB backdrop URL, or a clean override. */
    val backdrop: String? = null,
    /** TMDB allowed wordmark URL (English first, then neutral). */
    val logo: String? = null,
    /** English/primary TMDB backdrop URL (baked fallback, corner suppressed). */
    val fallbackBackdrop: String? = null,
    /** Clean Fanart background URL (textless-first). */
    val fanartBackground: String? = null,
    /** Fanart allowed logo URL (English first, then neutral). */
    val fanartLogo: String? = null,
    /** Baked Fanart thumb URL (last-resort fallback). */
    val fanartThumb: String? = null,
    /** Baked Fanart banner URL (last-resort fallback). */
    val fanartBanner: String? = null,
    /** Origin of [logo]: [LandscapeLogoSource] name, for diagnostics. */
    val tmdbLogoSource: String? = null
) {

    /** Whether every consulted service answered nothing - takes the miss TTL. */
    val isEmpty: Boolean
        get() = backdrop.isNullOrBlank() && logo.isNullOrBlank() &&
            fallbackBackdrop.isNullOrBlank() && fanartBackground.isNullOrBlank() &&
            fanartLogo.isNullOrBlank() && fanartThumb.isNullOrBlank() &&
            fanartBanner.isNullOrBlank()

    /**
     * A2: only an entry that actually carries a logo is a long-lived answer.
     * A backdrop with no logo is the state that pinned the Harry fixture for
     * thirty days; it takes the 24-hour logo-miss TTL like the hero cache.
     */
    val hasLogo: Boolean
        get() = !logo.isNullOrBlank() || !fanartLogo.isNullOrBlank()

    /** Compatibility pair: clean backdrop (or fallback) and logo. */
    fun toPair(): Pair<String?, String?> = (backdrop ?: fallbackBackdrop) to (logo ?: fanartLogo)

    /** The raw candidate facts the house-style decision merges from. */
    fun toSources(): LandscapeArtSources = LandscapeArtSources(
        tmdbClean = backdrop,
        tmdbFallback = fallbackBackdrop,
        tmdbLogo = logo,
        fanartBackground = fanartBackground,
        fanartLogo = fanartLogo,
        fanartThumb = fanartThumb,
        fanartBanner = fanartBanner,
        tmdbLogoSource = LandscapeLogoSource.fromWire(tmdbLogoSource)
    )

    companion object {
        /** Compatibility row for an older pair-shaped answer. */
        fun of(tmdbArt: Pair<String?, String?>): LandscapeArtDiskEntry =
            LandscapeArtDiskEntry(backdrop = tmdbArt.first, logo = tmdbArt.second)

        /** The complete row for one resolve's raw candidate facts. */
        fun ofSources(sources: LandscapeArtSources): LandscapeArtDiskEntry =
            LandscapeArtDiskEntry(
                backdrop = sources.tmdbClean,
                logo = sources.tmdbLogo,
                fallbackBackdrop = sources.tmdbFallback,
                fanartBackground = sources.fanartBackground,
                fanartLogo = sources.fanartLogo,
                fanartThumb = sources.fanartThumb,
                fanartBanner = sources.fanartBanner,
                tmdbLogoSource = sources.tmdbLogoSource?.name
            )
    }
}

/**
 * The disk row key for the card filed under [key] (`landscapeArtKey`).
 *
 * The prefix is versioned and separate from every other cache generation, so a
 * bad generation of card art can be dropped without touching a title's detail
 * row or a brand's logo row.
 */
/**
 * The cache-language segment: stable, lowercase and key-safe. A language switch
 * yields a different row, so the old language's pair is never served.
 */
internal fun landscapeArtLanguageSegment(language: String?): String {
    val clean = language?.trim().orEmpty()
    if (clean.isEmpty()) return landscapeArtLanguageSegment(LANDSCAPE_ART_DEFAULT_LANGUAGE)
    return clean.lowercase(Locale.ROOT)
        .replace(',', '_')
        .replace('-', '_')
        .replace(' ', '_')
}

/**
 * The disk row key: versioned prefix + language segment + optional Top 10
 * partition + card key.
 *
 * `tmdbOnly` requests resolve a DIFFERENT raw candidate set (legacy ranking,
 * no Fanart), so they must never share a row with ordinary landscape cards.
 */
internal fun landscapeArtDiskKey(
    key: String,
    language: String = LANDSCAPE_ART_DEFAULT_LANGUAGE,
    tmdbOnly: Boolean = false
): String = LANDSCAPE_ART_DISK_PREFIX + landscapeArtLanguageSegment(language) +
    ":" + (if (tmdbOnly) "top10:" else "") + key

/** The in-memory memo key, carrying the same language + Top 10 partition. */
internal fun landscapeArtMemoKey(
    key: String,
    language: String = TmdbLanguage.imageLanguage(),
    tmdbOnly: Boolean = false
): String = landscapeArtDiskKey(key, language, tmdbOnly)

/** The disk TTL for an answer: a month with a logo, a day without one. */
internal fun landscapeArtDiskTtlMs(entry: LandscapeArtDiskEntry): Long =
    if (entry.hasLogo) LANDSCAPE_ART_DISK_TTL_MS else LANDSCAPE_ART_MISS_TTL_MS

/**
 * Whether a disk entry of [ageMs] may answer.
 *
 * A negative age is a clock that moved backwards, which is not evidence of
 * freshness - the same rule as the entity-logo and hero caches.
 */
internal fun landscapeArtDiskEntryIsFresh(ageMs: Long, entry: LandscapeArtDiskEntry): Boolean =
    ageMs >= 0 && ageMs < landscapeArtDiskTtlMs(entry)

/**
 * The one Moshi adapter this codec needs.
 *
 * The model is annotated, so KSP emits `LandscapeArtDiskEntryJsonAdapter` and
 * Moshi resolves it by name - no reflective factory, which is what
 * `MoshiCodegenTest` pins for the rest of the app. `app/proguard-rules.pro`
 * keeps `**JsonAdapter` and the annotated class's name, so the release build
 * resolves it too.
 */
private val landscapeArtDiskAdapter: JsonAdapter<LandscapeArtDiskEntry> by lazy {
    Moshi.Builder().build().adapter(LandscapeArtDiskEntry::class.java)
}

/** The row's JSON. Always writes both keys, so a null half round-trips as null. */
internal fun encodeLandscapeArtDiskEntry(entry: LandscapeArtDiskEntry): String =
    landscapeArtDiskAdapter.toJson(entry)

/**
 * The entry in [json], or null when the row cannot answer.
 *
 * A corrupt row (truncated write, a hand-edited value, a generation that no
 * longer parses) reads as a miss: the caller re-fetches and overwrites it. It
 * must never be a crash - this is a cache, and the answer behind it is always
 * obtainable.
 */
internal fun decodeLandscapeArtDiskEntry(json: String): LandscapeArtDiskEntry? =
    runCatching { landscapeArtDiskAdapter.fromJson(json) }.getOrNull()
