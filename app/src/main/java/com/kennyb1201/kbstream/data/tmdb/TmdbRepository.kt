package com.kennyb1201.kbstream.data.tmdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.art.ArtAnswer
import com.kennyb1201.kbstream.data.art.ArtSourceAnswer
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.cache.ImdbResolutionEntity
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheMaintenance
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.memory.MemoryPressure
import com.kennyb1201.kbstream.data.memory.ReleaseTier
import com.kennyb1201.kbstream.data.memory.evictOldest
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.player.fileEpisodeStreamId
import com.kennyb1201.kbstream.data.reporting.KidsCertTrace
import com.kennyb1201.kbstream.data.reporting.kidsCertGateLine
import com.kennyb1201.kbstream.data.tvdb.TvdbCatalogue
import com.kennyb1201.kbstream.data.tvdb.TvdbEpisodeGapRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbExtrasRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbIdResolver
import com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore
import com.kennyb1201.kbstream.data.tvdb.withOrderNumbers
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.AppRegion
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import com.kennyb1201.kbstream.data.runCatchingCancellable

/**
 * Artwork for a Home Browse tile: a backdrop to draw as its cover, plus the
 * brand mark a service or a studio sits over it.
 *
 * There is deliberately no wordmark field for a genre, a keyword or a decade.
 * The only logo one of those could borrow is a spotlight title's, and drawing
 * that says the wrong thing: it put a Spider-Man wordmark on the Adventure tile
 * and across the hero while the viewer scrolled Genres or Decades. Those
 * shortcuts come back with no clearlogo at all, and their tiles and hero say
 * the chip's own name instead.
 *
 * Null / empty fields are the honest answer for a shortcut TMDB has no art for
 * (a keyword with no backdrop-carrying titles, a service whose brand mark is
 * not in the registry); the tile then falls back to its own name rather than
 * drawing a blank card.
 */
data class BrowseShortcutArt(
    val backdropUrl: String? = null,
    val clearlogoUrl: String? = null,
    /**
     * Every brand-mark candidate for a service or studio, best first. Empty for
     * a genre / keyword / decade / collection, none of which owns a mark.
     * [clearlogoUrl] is the first of these; the tile and the hero both walk the
     * list, so a brand whose top mark is undrawable still gets one of its own
     * instead of showing nothing.
     */
    val clearlogoUrls: List<String> = emptyList()
)

private typealias DetailNetworkGate = suspend (suspend () -> TmdbDetail?) -> TmdbDetail?

private typealias LookupNetworkGate = suspend (suspend () -> TmdbDetailLookup) -> TmdbDetailLookup?

/**
 * Batch B (2026-12-18 detail deadlock backstop): the longest any canonical
 * in-flight join may wait. A healthy owner finishes well inside this; a joiner
 * that reaches the cap returns its usual miss, records the timeout and drops
 * the unresponsive entry so the next caller fetches fresh.
 */
internal const val CANONICAL_JOIN_TIMEOUT_MS = 30_000L

/**
 * Awaits [pending] under the canonical join cap and unpoisons the map on a
 * timeout. The timed-out joiner never completes [pending] (a slow owner may
 * still finish for other joiners) and removes only its own identity-guarded
 * entry. A normal completion with null is not a timeout.
 */
internal suspend fun awaitCanonicalDetailJoin(
    map: ConcurrentHashMap<String, CompletableDeferred<TmdbDetail?>>,
    key: String,
    pending: CompletableDeferred<TmdbDetail?>,
    kind: String,
    timeoutMs: Long = CANONICAL_JOIN_TIMEOUT_MS,
    callerTimeoutMs: Long? = null
): TmdbDetail? {
    val cap = if (callerTimeoutMs != null) minOf(callerTimeoutMs, timeoutMs) else timeoutMs
    var completed = false
    val result = withTimeoutOrNull(cap) {
        val value = pending.await()
        completed = true
        value
    }
    if (!completed) {
        TmdbLegMeter.recordJoinTimeout(kind)
        map.remove(key, pending)
    }
    return result
}

data class StudioItem(val item: TmdbDiscoverItem, val mediaType: String)

/** TMDB discover/list pages return at most 20 rows; a full page means more may exist. */
internal const val TMDB_DISCOVER_PAGE_SIZE = 20

@androidx.compose.runtime.Immutable
data class StudioSection(
    val title: String,
    val items: List<StudioItem>,
    val nextPage: Int = 2,
    /** Whether the SOURCE said another page exists (never the filtered row count). */
    val hasMore: Boolean = items.isNotEmpty()
)

/**
 * One page of a TMDB title search, with the service's own totals beside it.
 *
 * [items] has already been through this repository's rules (the
 * digital-release filter on the movie side), so a caller pages over the same
 * results it would have seen on page 1 before paging existed.
 *
 * [totalResults] is TMDB's count of matches and [totalPages] its page count.
 * Both are the SERVICE's numbers: with the digital-release filter on, [items]
 * can be shorter than the page TMDB counted, so a "showing N of M" line built
 * from these is an upper bound, never an under-count.
 */
data class TmdbTitlePage(
    val items: List<TmdbSearchTitleResult>,
    val totalResults: Int,
    val totalPages: Int
)

/**
 * Whether a discover row is a real catalog entry - something a poster grid can
 * draw - rather than a TMDB placeholder (an announced announcement, a festival
 * stub, a merge target) that carries a title and nothing else.
 *
 * A missing poster is NOT on its own that test, which is the mistake the rail
 * gate used to make. TMDB routinely holds a real, already-airing entry with no
 * artwork for months: its Game Show Network pages for the 2025 `Bingo Blitz`
 * and `Tic Tac Dough` revivals have no poster, The CW's 2026 `The Great
 * American Road Rally: Celebrity Edition` has none, nor do The Weather
 * Channel's 2023 `Search Party with Brandon Jordan` or Rakuten Viki's 2025
 * `Business As Usual` - every one of them a substantive entry with a synopsis.
 * Dropping those on the artwork test alone pushed the RECENT rail's head back
 * a year or more (Game Show Network: 2025 -> 2024; The CW: 2026 -> 2025),
 * which is precisely the recency that rail exists to show.
 *
 * So an entry with no poster survives when TMDB has something behind it - a
 * synopsis, or any audience at all - and only the empty stubs are dropped. A
 * surviving entry without artwork renders as a titled card, which is
 * `PosterCard`'s documented fallback, so nothing draws blank.
 */
/**
 * The rail/resume projection of a TMDB detail response: everything a card, a
 * badge, a next-episode walk or a playback target reads, and none of the bulk.
 *
 * The five fields it blanks are the ones every consumer outside the Detail
 * screen, the Home/KB heroes and anime detection ignores. Measured against the
 * live API, this is 27-81 KB against 65-280 KB for the full row — a saving of
 * 35-58% on TV rows and 59-84% on movies, where the credits blob dominates.
 *
 * Blanking fields on the existing model rather than introducing a slim type
 * keeps `slim + bulk == full` structurally true and lets both rows share one
 * JSON adapter.
 *
 * Three field groups deliberately survive, and each has a caller that is easy
 * to miss because it reads a HELPER rather than a field:
 *
 *  - `images` — [bestLogoPath], [cardBackdropPath] and [alternatePosterPath]
 *    are all defined off it, and the rail landscape-art path (the per-card
 *    backdrop + clearlogo prefetch on Home and in KB folders) calls the first
 *    two. This is the one that nearly shipped as a bug: it reads as artwork
 *    enrichment rather than as the detail payload, so dropping it would have
 *    silently blanked every rail card's alternate backdrop and clearlogo.
 *  - `releaseDates`/`contentRatings` — the Kids Mode ceiling is enforced from
 *    [certification], which reads them, and that check runs over every rail
 *    page. A projection without them would fail OPEN, which is the wrong way
 *    for a parental control to fail.
 *
 * Top-level and pure on purpose: this is the rule the whole disk-budget story
 * rests on (a slim row must never be served to a surface that needs the bulk),
 * and as a testable function it can be asserted directly instead of through a
 * repository that needs a Context to build.
 */
/**
 * The client-side browse-language predicate (2026-12-25).
 *
 * Off (null language) passes everything. On, a title whose original language is
 * known to differ is dropped; a null (unknown) original is kept fail-open. This
 * is the rule the guest rails use and the one trending-day now applies too.
 */
internal fun browseLanguageAllowsOriginal(
    originalLanguage: String?,
    browseLanguage: String?
): Boolean =
    browseLanguage == null ||
        originalLanguage == null ||
        originalLanguage.equals(browseLanguage, ignoreCase = true)

/** Ceiling on one person-credit certification fetch (Actor Batch C1). */
internal const val PERSON_CREDIT_CERT_TIMEOUT_MS = 4_000L

/** Parallel person-credit certification permits (Actor Batch C1). */
private const val PERSON_CREDIT_CERT_PERMITS = 4

/**
 * A1 person-cache key: person id plus the exact metadata language sent as
 * `language=`. English/Auto (`null`) keeps the legacy bare id.
 */
internal fun personPayloadCacheKey(personId: Int, language: String?): String =
    if (language == null) personId.toString() else "$personId:language=$language"

/**
 * E4: localized biography always wins; an empty non-English biography borrows
 * the English one without changing any other field or the localized cache row.
 */
internal fun mergePersonBiographyFallback(
    localized: TmdbPersonDetail,
    english: TmdbPersonDetail?
): TmdbPersonDetail {
    if (!localized.biography.isNullOrBlank()) return localized
    val englishBio = english?.biography?.takeIf { it.isNotBlank() } ?: return localized
    return localized.copy(biography = englishBio)
}

/**
 * Actor Batch H4: one canonical media type for a person credit, parsed
 * case-insensitively. TMDB spells the two combined_credits types "movie" and
 * "tv"; historical fixtures/tests also use "series" for television. Any other
 * value is unknown and must be excluded at the person boundary, never painted
 * under a guessed media type.
 */
internal fun canonicalPersonCreditMediaType(raw: String?): String? =
    when (raw?.trim()?.lowercase(Locale.US)) {
        "movie" -> "movie"
        "tv", "series", "show" -> "tv"
        else -> null
    }

/** The shared one-card-per-title identity: canonical mediaType + TMDB id. */
internal fun TmdbPersonCredit.personCreditIdentityKey(): String =
    "${canonicalPersonCreditMediaType(mediaType) ?: mediaType?.trim()?.lowercase(Locale.US).orEmpty()}:$id"

/** Result of the person boundary check (Actor Batch H4). */
internal data class PersonPayloadBoundaryResult(
    val person: TmdbPersonDetail?,
    val idMismatch: Boolean,
    val excludedCredits: Int
)

/**
 * Actor Batch H4: validate a person payload against the id that was requested
 * and canonicalize/exclude malformed credits at parse. A mismatched payload is
 * rejected whole so it can never paint under the wrong identity; credits with
 * an unknown media type or a non-positive id are dropped and counted. The raw
 * cached payload is the sanitized copy, never mutated in place.
 */
internal fun sanitizePersonPayload(
    requestedPersonId: Int,
    payload: TmdbPersonDetail
): PersonPayloadBoundaryResult {
    if (payload.id != requestedPersonId) {
        return PersonPayloadBoundaryResult(null, idMismatch = true, excludedCredits = 0)
    }
    val credits = payload.combinedCredits
        ?: return PersonPayloadBoundaryResult(payload, idMismatch = false, excludedCredits = 0)
    var excluded = 0
    fun clean(list: List<TmdbPersonCredit>): List<TmdbPersonCredit> = list.mapNotNull { credit ->
        val canonical = canonicalPersonCreditMediaType(credit.mediaType)
        if (credit.id <= 0 || canonical == null) {
            excluded += 1
            null
        } else if (credit.mediaType == canonical) {
            credit
        } else {
            credit.copy(mediaType = canonical)
        }
    }
    val cast = clean(credits.cast)
    val crew = clean(credits.crew)
    val changed = excluded > 0 || cast != credits.cast || crew != credits.crew
    val cleaned = if (changed) {
        payload.copy(combinedCredits = TmdbCombinedCredits(cast = cast, crew = crew))
    } else {
        payload
    }
    return PersonPayloadBoundaryResult(cleaned, idMismatch = false, excludedCredits = excluded)
}

/** One credit's ceiling identity: mediaType + id, independent of job/role. */
internal fun personCreditCeilingKey(credit: TmdbPersonCredit): String? {
    val type = when (canonicalPersonCreditMediaType(credit.mediaType)) {
        "movie" -> "movie"
        "tv" -> "series"
        else -> return null
    }
    return "$type:${credit.id}"
}

/** Unknown media types stay fail-open only outside strict ceilings. */
internal fun personCreditKeptByCeiling(
    credit: TmdbPersonCredit,
    allowedKeys: Set<String>,
    keepUnknown: Boolean
): Boolean = personCreditCeilingKey(credit)?.let { it in allowedKeys } ?: keepUnknown

/** Progressive Actor load result: final person plus whether a cert timed out. */
internal data class PersonProgressiveResult(
    val person: TmdbPersonDetail?,
    val certificationTimedOut: Boolean
)

private sealed interface PersonCertOutcome {
    data class Resolved(val rating: String?) : PersonCertOutcome
    object Failed : PersonCertOutcome
}

private data class PersonCertificationOutcome(
    val allowedKeys: Set<String>,
    val timedOut: Boolean
)

internal fun TmdbDetail.railProjection(): TmdbDetail = copy(
    credits = null,
    videos = null,
    recommendations = null,
    reviews = null,
    keywords = null
)

internal fun hasSomethingToDraw(item: StudioItem): Boolean =
    !item.item.posterPath.isNullOrBlank() ||
        !item.item.overview.isNullOrBlank() ||
        (item.item.voteCount ?: 0) > 0

/**
 * The non-genre dimension a discover screen is already filtered by. Genre
 * chip rails compose this WITH a genre (KBFilters fields AND together), so
 * every screen can offer "browse this dimension by genre" without new
 * endpoints. kind: provider | company | network | keyword | decade.
 */
data class CrossBase(
    val kind: String,
    val id: Int,
    /**
     * For a `network` base: the brand's TMDB company id. Network discover is
     * TV-only, so a genre-filtered network screen's MOVIES rails run through
     * company discover instead (null = no movie rails on that screen).
     */
    val companyId: Int? = null
)

/**
 * One page of a browse rail.
 *
 * [nextPage] is the first TMDB page this rail has NOT merged yet. Page
 * deepening (see [TmdbRepository.finishDeepRailPage]) consumes several TMDB
 * pages before a rail first renders, so a later "load more" has to resume
 * after the last one instead of re-fetching pages that are already on screen
 * (which would return nothing new and look like a dead press).
 */
data class TagRailPage(
    val items: List<StudioItem>,
    val hasMore: Boolean,
    val nextPage: Int = 2,
    /**
     * True when the rail's page could not be FETCHED at all - an outage, a
     * timeout, a 429 - as opposed to an answer that genuinely had no rows.
     *
     * The two used to be one fact: every discover branch in [TmdbRailPages]
     * collapsed a failure to `emptyList()`, so a browse screen could not tell a
     * rail it does not have from a rail whose first request flaked. It reported
     * the failed one as "genuinely empty", the ordered publisher sealed it, and
     * the deepening pass that would have carried rows for it was dropped - so a
     * rail could only appear when the slowest rail on the page had finished,
     * which is precisely the case the two-stage publish exists for. Nothing
     * persists this flag: it is a statement about one attempt.
     */
    val failed: Boolean = false,
    /** A deepening page failed while page 1 answered; the rail stays open. */
    val partial: Boolean = false
)


/*
 * Persisted through the on-disk tmdb_json_cache (see seasonEpisodesJsonAdapter),
 * and the adapter is resolved reflectively when the model carries no
 * @JsonClass - which under R8 is exactly the shape sweep 5 proved can throw on
 * a default-argument call and be swallowed by the read's runCatching, leaving
 * the cache silently never hitting. Annotated so the generated adapter is the
 * one used, and pinned in MoshiCodegenTest.
 */
@JsonClass(generateAdapter = true)
data class ResolvedEpisode(
    val streamId: String,
    val episodeNumber: Int,
    val name: String?,
    val overview: String?,
    val thumbnail: String?,
    val runtimeMinutes: Int?,
    val airDate: String?,
    val voteAverage: Double?,
    /**
     * The season number in the show's CHOSEN alternate order, for display, or
     * null when the show has no order chosen or this episode has no counterpart
     * in it (see data/tvdb/TvdbOrders).
     *
     * A DISPLAY number, never an identity: [episodeNumber] and [streamId] stay
     * TMDB's, which is what watched marks, resume points and every tracker write
     * are keyed on. Added with a default so a season list cached by an earlier
     * build (the twelve-hour memory and seven-day disk entries) still parses, and
     * so a show with no order is byte-identical to before.
     */
    val displaySeason: Int? = null,
    /** The episode number in the chosen order, for display. Null = see [displaySeason]. */
    val displayEpisode: Int? = null,
    /**
     * F9: TVDB's finale marker ("Season finale" / "Series finale"), set where
     * TVDB flags the episode and TMDB did not. Null on every other card.
     */
    val finaleMarker: String? = null,
    /** F11: TVDB episode guest stars (names only), filled only when thin. */
    val guestStars: List<String> = emptyList(),
    /** F11: TVDB episode directors (names only), filled only when TMDB has none. */
    val directors: List<String> = emptyList(),
    /** TMDB finale marker from the season payload's episode_type; null otherwise. */
    val episodeType: String? = null,
    /** TMDB guest stars with photos and character names, in payload order. */
    val guestCast: List<TmdbCastMember> = emptyList(),
    /** TMDB Director/Writer credits for this episode, merged per person. */
    val episodeCrew: List<EpisodeCrewCredit> = emptyList(),
    /** TMDB vote count when the season payload carries one; null otherwise. */
    val voteCount: Int? = null,
    /** Panel-side widened crew (Director/Writer/Creator/Producer/EP/Composer). */
    val panelCrew: List<EpisodeCrewCredit> = emptyList()
)

/**
 * The season list with any episode a source never really named dropped.
 *
 * [TmdbRepository.getSeasonEpisodes] already refuses such a row while it
 * builds the list from TMDB, but both of that call's caches outlive the build
 * that filled them - a memory entry for twelve hours and a disk entry for a
 * week, the latter written into the app's own database. A list cached before
 * the rule existed therefore kept handing its "episode 0" row back: a season
 * browser of blank chips reading EPISODE 0, and a resume row numbered 0
 * matched onto that row, so the show resolved straight back to E00 instead of
 * the next episode TMDB actually knows about. That is why the report came
 * back after the rule itself had been fixed - the data outlived the fix.
 * Re-applying the filter on the way OUT is what makes the rule reach a season
 * list cached before it.
 *
 * Top level rather than a member so a test can reach it without standing up a
 * repository, the same way the rule it applies is pinned (see
 * EpisodeNumberingTest).
 */
internal fun List<ResolvedEpisode>.namedEpisodesOnly(): List<ResolvedEpisode> =
    filter { episode -> namedEpisodeNumber(episode.episodeNumber) != null }

/**
 * Whether a season's episode list may be treated as TMDB's ANSWER for that
 * (show, season).
 *
 * An empty list is not one. Continue Watching scans every season of a show to
 * find the next episode and to count watched/total, and the Detail screen
 * fetches the season the viewer is looking at - both through
 * [TmdbRepository.getSeasonEpisodes]. A lookup that never answered (a rate
 * limit, a dropped connection, an API key that had not loaded) and a season
 * TMDB genuinely has no episodes for both come out as an empty list, and both
 * were stored under the same twelve-hour memory / seven-day disk TTLs the real
 * ones get. One interrupted refresh therefore pinned "this show has no
 * episodes" for a week: the season browser read "No episodes found for this
 * season." on EVERY season of that show, and the Continue Watching walk could
 * not resolve a single episode - so the card for a show the viewer was
 * part-way through fell through to its last-ditch pair and read "S1 · E1".
 * Both are the same report.
 *
 * The rule is therefore: an empty answer is a MISS - never cached, never
 * served - and the lookup is retried, so a bad answer cannot outlive the
 * session that produced it. Top level and pure so a test can pin it without
 * standing up a repository (see NamedSeasonEpisodesTest).
 */
internal fun seasonEpisodesAreAnAnswer(
    episodes: List<ResolvedEpisode>?
): Boolean = !episodes.isNullOrEmpty()

/**
 * Why a season listing came back the way it did, so the Detail delivery gate
 * can name the shape instead of guessing from an empty list.
 *
 * `READ_PARKED` is the TMDB read-park bucket, `NEGATIVE_CACHE` the short
 * negative window that follows a failure or empty answer, and `ZERO_NAMED` a
 * fetched season whose rows were all unnamed or absent. `FAILED` is set by the
 * caller when the read threw.
 */
enum class SeasonEpisodesShape(val traceName: String) {
    ANSWERED("answered"),
    READ_PARKED("read-parked"),
    NEGATIVE_CACHE("negative-cache"),
    ZERO_NAMED("zero-named"),
    FAILED("failed")
}

/** A season listing paired with its typed answer shape. */
data class SeasonEpisodesAnswer(
    val episodes: List<ResolvedEpisode>,
    val shape: SeasonEpisodesShape,
    /** How long until a parked/negative answer may be re-asked, when known. */
    val retryAfterMs: Long? = null
)

/**
 * True when every episode in [episodes] has already aired, by [todayMs].
 *
 * The season list of a fully aired season cannot change (spec 2026-12-08, F3):
 * TMDB does not rewrite history, so a cached copy of it is as good tomorrow as
 * it is today. The 12h memory TTL was re-asking for those seasons - 5,645 season
 * calls in one session, `seasonSrc=mem:10881 disk:1957 net:5150` - and every
 * re-ask is a request queued behind a Home build.
 *
 * An episode with no air date counts as NOT aired: a date the feed did not give
 * is one this rule cannot vouch for, and the conservative answer keeps the TTL.
 * Pure, so the rule is testable without a repository.
 */
internal fun seasonFullyAired(
    episodes: List<ResolvedEpisode>?,
    todayMs: Long
): Boolean {
    if (episodes.isNullOrEmpty()) return false
    val today = java.time.Instant.ofEpochMilli(todayMs)
        .atZone(java.time.ZoneOffset.UTC)
        .toLocalDate()
    return episodes.all { episode ->
        val date = episode.airDate.orEmpty().trim()
        val aired = runCatching { java.time.LocalDate.parse(date) }.getOrNull()
        aired != null && !aired.isAfter(today)
    }
}

/**
 * How long a failed or empty season is remembered (spec 2026-12-08, F3).
 *
 * Empty seasons used to be a pure MISS, so a show with a season TMDB has no
 * episodes for was asked again by every walk in the session - the paste's
 * `season=5645` leg. The negative entry is deliberately short: it prevents a
 * re-ask inside the same build and the build after it, and it expires before it
 * can hide an episode that was merely late to air.
 */
internal const val SEASON_NEGATIVE_TTL_MS = 90L * 1000L

/** B4 (spec 2026-12-18): how long an unresolvable external id is remembered. */
internal const val RESOLUTION_NEGATIVE_TTL_MS = 6L * 60L * 60L * 1000L

/** True while a negative resolution stamped at [stampedAtMs] is still held. */
internal fun resolutionNegativeStillHeld(
    stampedAtMs: Long,
    nowMs: Long,
    ttlMs: Long = RESOLUTION_NEGATIVE_TTL_MS
): Boolean = stampedAtMs > 0L && nowMs - stampedAtMs < ttlMs

/** True while a negative entry stamped at [stampedAtMs] is still fresh. */
internal fun seasonNegativeStillHeld(stampedAtMs: Long, nowMs: Long): Boolean =
    stampedAtMs > 0L && nowMs - stampedAtMs < SEASON_NEGATIVE_TTL_MS

/** Partitions a season poster memo by language; an answered none is cached too. */
internal fun seasonPosterMemoKey(id: Int, number: Int, cacheTag: String): String =
    "$id:$number:$cacheTag"

/** Result of the addon catalog browse-language verdict, with its drop count. */
data class BrowseLanguageFilterResult(
    val metas: List<com.kennyb1201.kbstream.data.addon.MetaPreview>,
    val droppedForeign: Int
)

class TmdbRepository private constructor(context: Context) :
    MemoryPressure.Releasable {

    // Process-wide singleton (see [Companion.getInstance]): Retrofit +
    // Moshi(KotlinJsonAdapterFactory) are heavyweight reflection setups and
    // per-instance detail/episode/imdb caches fragmented across ~18 call
    // sites — the player alone used to build several instances per
    // session. One shared instance means one Retrofit stack and warm caches
    // for the whole process.
    //
    // Everything heavyweight below is `by lazy` on purpose. This singleton is
    // constructed on the MAIN thread — the first ViewModel that needs it is
    // built during the first composition — so building Retrofit and Moshi here
    // put their reflection on the first-frame path. Constructing the object now
    // costs only the cheap fields; warmUpReflectionStack() builds the rest on IO.
    private val moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    internal val api: TmdbApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            // NOT `.client(...)`: the factory is what refuses to build a call
            // while the read bucket is parked (F1, 2026-11-30), so every one of
            // this service's reads consults the guard before spending a request
            // - and `calls: tmdb=` stays flat through a park. It wraps the same
            // `TmdbHttpClient` the client would have set.
            .callFactory(tmdbCallFactory)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(TmdbApiService::class.java)
    }

    internal val apiKey = BuildConfig.TMDB_API_KEY
    private val appContext = context.applicationContext

    /** Active profile's Region setting (default US keeps legacy behaviour). */
    private fun selectedRegion(): String = AppRegion.selected(appContext)

    // Caps parallel TMDB availability lookups for the digital-release filter.
    private val availabilitySemaphore = Semaphore(permits = 6)

    /** B3/B5: gate for `/find` resolutions, aligned under the per-host limit. */
    private val resolutionSemaphore = Semaphore(permits = 6)

    /**
     * The same cap for the PINNED leg of that filter, with its own permits.
     *
     * The pinned rows are the ones whose answer is persisted - `Top ... Today`
     * owes [HomeAvailabilityFilter]'s result to the pinned snapshot, and the next
     * cold start paints from that snapshot. Sharing the catalogue's six permits
     * put the snapshot behind every catalog row's backlog: on the 0.9.422 pastes
     * `pinnedVerdicts=10944ms` was not the pinned leg's own cost, it was the queue
     * it inherited, and the artifact that makes the NEXT launch fast landed 11
     * seconds in because of the order it happened to join.
     *
     * Three, not six: this leg is a couple of rows against the catalogue's six, so
     * it does not need the width - it needs to not wait.
     */
    private val pinnedAvailabilitySemaphore = Semaphore(permits = 3)

    /**
     * The same cap for a SEARCH's leg of that filter, with its own permits.
     *
     * A search is the one caller whose latency is being watched while it runs.
     * Its six legs are fanned out together and the titles rail shows nothing
     * until the merge, so whatever this leg waits for IS the search - and the
     * leg that runs this filter is the one that pays for it. The 2026-12-07
     * paste (0.9.689, TCL) reads `movies=7189ms` beside `tv=548ms` on a session
     * that spent `detail=3125` TMDB calls on the catalogue's rows, in one
     * process that shares the six catalogue permits with this filter. The two
     * legs differ only by [filterByHomeAvailability]: the movie page is ~20
     * detail reads, the TV page is one search call.
     *
     * Six, like the catalogue, not fewer: this is a page of reads rather than a
     * couple of rows, and the reads are the filtered ones the viewer is waiting
     * on. What it must not do is inherit a catalogue backlog - which is the same
     * defect [pinnedAvailabilitySemaphore] was given its own permits for.
     */
    private val searchAvailabilitySemaphore = Semaphore(permits = 6)

    /**
     * How many of a keyword's titles the kids ceiling looks at (spec 2026-11-18,
     * F1) - see [kidsFilterKeywords]. Twelve, not a page of forty: the answer is
     * "does anything under this keyword pass?" and the popular end answers it,
     * while a full walk would hold this gate against the rails for no better
     * answer.
     */
    private val keywordTitleSample = 12

    // Vote floors per rail kind. RECENT is split by media type (spec
    // 2026-11-14, and [TmdbRailFloors] holds the numbers and the reasoning): a
    // movie RECENT rail needs 5 votes and a 40-minute runtime, a TV RECENT rail
    // needs neither. POPULAR keeps its low floor so smaller catalogs keep real
    // rows; TOP RATED has its own per-media-type floor so the rating sort cannot
    // be filled by obscure 12-vote shorts (Drilldowns F5 / Decision 1).
    internal val minVoteCount = TmdbRailFloors.POPULAR_VOTE_FLOOR

    /**
     * TOP RATED floor for [isTv]: a rating-sorted rail needs many votes before
     * a title may sit on it. Named per media type in [TmdbRailFloors].
     */
    internal fun minTopRatedVoteCount(isTv: Boolean): Int =
        TmdbRailFloors.topRatedVoteFloor(isTv)

    /** TV RECENT floor: none — a first episode belongs here the hour it airs. */
    internal val minRecentVoteCount = TmdbRailFloors.RECENT_TV_VOTE_FLOOR

    /** MOVIE RECENT floor: 5, the old value restored (see [TmdbRailFloors]). */
    internal val minRecentMovieVoteCount = TmdbRailFloors.RECENT_MOVIE_VOTE_FLOOR

    /** The feature/short line a movie RECENT rail cuts at, in minutes. */
    internal val minRecentMovieRuntimeMinutes =
        TmdbRailFloors.RECENT_MOVIE_MIN_RUNTIME_MINUTES

    /** The RECENT floor for a rail of [isTv]: shows none, movies five. */
    internal fun recentVoteFloor(isTv: Boolean): Int = TmdbRailFloors.recentVoteFloor(isTv)

    /** The runtime cut a RECENT rail sends: 40 for movies, null for TV - always. */
    internal fun recentRuntimeGte(isTv: Boolean): Int? =
        TmdbRailFloors.recentRuntimeGte(isTv)

    /**
     * Rail depth policy for the Search browse chips' screens (genre,
     * keyword, network, studio, service, decade, cross-genre). TMDB returns
     * 20 rows per discover page and the rail loaders used to render exactly
     * that first page — so after the artwork and availability filters a
     * chip's rails showed barely a dozen rows and read as a half-empty
     * catalog. Page 1 now keeps pulling until a rail reaches
     * [RAIL_DEPTH_TARGET_ITEMS] rows, capped at [RAIL_DEPTH_MAX_PAGE] so
     * opening one screen costs at most a few requests per rail.
     */
    internal val RAIL_DEPTH_TARGET_ITEMS = 140
    internal val RAIL_DEPTH_MAX_PAGE = 6

    internal val today: String
        get() = LocalDate.now().toString()

    // Lazy for the same reason, and in practice first touched by the prune
    // coroutines in init — which run on IO — rather than by whatever thread
    // happened to construct this object.
    private val database by lazy { WatchHistoryDatabase.getInstance(context) }
    private val imdbResolutionDao by lazy { database.imdbResolutionDao() }
    private val tmdbJsonCacheDao: TmdbJsonCacheDao by lazy { database.tmdbJsonCacheDao() }

    // ConcurrentHashMap: continue-watching lookups run several rows in
    // parallel, so these caches are written from multiple coroutines.
    private val detailCache = ConcurrentHashMap<String, CachedDetail>()

    // In-flight detail fetches, keyed like [detailCache]. Home's enrichment
    // pass and a focus-driven hero resolve routinely ask for the SAME title at
    // once; without this the second caller missed the cache (the first had not
    // filled it yet) and fired a duplicate request. A concurrent caller now
    // awaits the pending fetch instead.
    private val detailFetchInFlight =
        ConcurrentHashMap<String, CompletableDeferred<TmdbDetailLookup>>()

    /**
     * In-flight season payloads, keyed like [seasonEpisodesCache].
     *
     * Continue Watching, Upcoming, Detail and the players routinely ask for
     * the same (show, season) at once; without this each caller that missed the
     * cache fired its own `getSeasonDetail`, and the duplicate answers then
     * raced through the same mapping/cache writes.
     */
    private val seasonDetailInFlight =
        ConcurrentHashMap<String, CompletableDeferred<TmdbSeasonDetail>>()

    /**
     * In-flight ENRICHED fetches, keyed like [detailCache] - the same map as
     * [detailFetchInFlight] one level up.
     *
     * [fetchEnrichedMetaCached] is the busiest path in this class: every rail,
     * browse grid, KB folder and hero card resolves through it, and Home's
     * enrichment fans out over many rows at once. Two consumers of one title
     * (a rail card and the hero it sits under, or the same title on two rails)
     * therefore both missed the memory cache - the first had not filled it yet
     * - and fired a duplicate request each round. A concurrent caller awaits the
     * pending fetch instead. The fetch is the FULL response regardless of the
     * `full` flag (see the note on it), so a slim caller may share a full
     * caller's request: that is already what happens for the caller that
     * performs the fetch, which hands every caller the full object.
     */
    private val enrichedFetchInFlight =
        ConcurrentHashMap<String, CompletableDeferred<TmdbDetail?>>()

    /**
     * B1 (spec 2026-12-18): one canonical in-flight key space shared by the
     * enriched, detail-by-imdb and detail-by-tmdb paths. The key carries the
     * normalized type and the tmdb id once resolved; movie 123 and series 123
     * are different entries. In-flight only: removed as soon as it settles.
     *
     * Deadlock rule (2026-12-18): a fetch leg registered in this map must never
     * call a coalescing lookup (`lookupDetailByTmdbId`,
     * `lookupDetailByExternalId`, `fetchEnrichedMetaCached`) for its own
     * canonical identity. Legs use direct cache/network calls only. A lookup
     * here re-enters this map, joins its own deferred and hangs forever.
     */
    private val canonicalDetailInFlight =
        ConcurrentHashMap<String, CompletableDeferred<TmdbDetail?>>()

    /** B3: coalesced `resolveTmdbId` network lookups. */
    private val resolutionInFlight =
        ConcurrentHashMap<String, CompletableDeferred<Int?>>()

    /** B3: coalesced `resolveTvdbIdToTmdb` network lookups. */
    private val tvdbResolutionInFlight =
        ConcurrentHashMap<String, CompletableDeferred<Int?>>()

    /** B6: cross-rail single-flight for one verdict key. */
    private val homeAvailabilityInFlight =
        ConcurrentHashMap<String, CompletableDeferred<Boolean?>>()

    /** B2: slim rows seed a later full fetch; never served as a full detail. */
    private val slimSeedCache =
        ConcurrentHashMap<String, CachedDetail>()

    private val detailEvictions = AtomicInteger(0)
    private val detailCacheTtlMs = 12L * 60L * 60L * 1000L
    private val detailCacheDiskTtlMs = 30L * 24L * 60L * 60L * 1000L
    private val detailLogoMissDiskTtlMs = 24L * 60L * 60L * 1000L

    /**
     * A2: a detail row without an allowed logo (English or neutral) is re-asked
     * after a day rather than pinning a logo-absent answer for the full 30-day
     * artwork TTL.
     */
    private fun detailDiskRowFresh(summary: TmdbDetail, ageMs: Long, parked: Boolean): Boolean =
        parked || (ageMs >= 0 && ageMs < if (summary.bestLogoPath().isNullOrBlank()) {
            detailLogoMissDiskTtlMs
        } else {
            detailCacheDiskTtlMs
        })

    /**
     * Rail/resume projections, keyed exactly like [detailCache] but never
     * holding anything the Detail screen or a hero strip reads.
     *
     * A separate map rather than one map of mixed shapes, because the two
     * answer different questions: a slim entry that landed in [detailCache]
     * would be handed to DetailViewModel as the title's detail, and the cast
     * list, trailer and "More like this" rail would all quietly come back
     * empty. Keeping the slim path with nowhere to write that is what makes the
     * split safe without every call site having to know which one it wants.
     */
    private val railDetailCache = ConcurrentHashMap<String, CachedDetail>()

    /**
     * Hero row-lag fix (spec 2026-12-18, Batch A): bounded hero-projection
     * entries, keyed like [detailCache] and profile-independent. A projection
     * is never written into [detailCache] or the disk detail rows.
     */
    private val heroProjectionCache =
        ConcurrentHashMap<String, CachedDetail>()

    /**
     * Disk key for a cached detail response.
     *
     * Versioned (`_en`) because the detail request now restricts its appended
     * `images` to English/textless art (see [TmdbApiService.getMovie]). The
     * cache lives 30 days, so without a new prefix a device would keep serving
     * the foreign logos and title-burned backdrops it cached before the filter
     * existed - the fix would look like it did nothing. A key bump drops them
     * all at once instead; the orphaned `detail:` rows age out of the shared
     * cache through the same cleanup that trims every other stale entry.
     */
    /**
     * Canonical detail cache key: type + id + metadata language + region +
     * kids ceiling. Every lookup, store and invalidate path uses this shape.
     */
    private fun scopedDetailKey(base: String): String =
        "$base:lang=${TmdbLanguage.cacheTag()}:rlang=${TmdbLanguage.reviewLanguageCacheTag()}" +
            ":region=${selectedRegion()}:ceiling=${kidsMaxAge() ?: 0}"

    private fun canonicalDetailCacheKey(type: String, rawId: String): String =
        scopedDetailKey("${normalizeType(type)}:${rawId.trim()}")

    // A1: bumped from detail_v3 so detail rows cached before the explicit
    // review-language request (English omitted the parameter) are a miss.
    private fun detailDiskKey(key: String): String = "detail_v4:$key"

    /**
     * Parses a cached detail row OFF the caller's thread.
     *
     * The rows are the full enriched payload (cast, recommendations, videos):
     * 65-280 KB each, by the audit. The disk cache is read from ViewModel
     * coroutines that start on Main, so parsing inline put the JSON walk in the
     * same frame window as the screen that asked for the title. `Default` is the
     * CPU-bound dispatcher; the caller still receives the same nullable result.
     */
    private suspend fun parseDetailJson(json: String): TmdbDetail? =
        withContext(Dispatchers.Default) {
            runCatching { detailJsonAdapter.fromJson(json) }.getOrNull()
        }

    /**
     * Serializes a detail row OFF the caller's thread, the write-side twin of
     * [parseDetailJson]. The payload is the same 65-280 KB, and the write path
     * is reached from ViewModel coroutines that start on Main.
     */
    private suspend fun serializeDetailJson(detail: TmdbDetail): String =
        serializeOffMain(detailJsonAdapter, detail)

    /** Serializes any cache payload off the caller's thread. */
    private suspend fun <T> serializeOffMain(adapter: JsonAdapter<T>, value: T): String =
        withContext(Dispatchers.Default) {
            adapter.toJson(value)
        }

    /**
     * Parses any cache payload off the caller's thread (spec 2026-12-18, A1).
     *
     * Home's coroutines start on Main, so an inline Moshi decode puts the JSON
     * walk in the same frame window as the screen that asked for the title.
     */
    private suspend fun <T> parseJsonOffMain(adapter: JsonAdapter<T>, json: String): T? =
        withContext(Dispatchers.Default) {
            runCatching { adapter.fromJson(json) }.getOrNull()
        }

    /**
     * Disk key for the rail/resume projection of the same response.
     *
     * Versioned for the same reason as [detailDiskKey]: the projection is a
     * different payload behind the same title, and reusing the `detail_en`
     * prefix would make a slim row indistinguishable from a full one that
     * simply never had a cast list.
     */
    private fun railDetailKey(key: String): String = "railenrich_v4:$key"

    /** Disk key for a bounded hero-projection row (never the full detail key). */
    private fun heroProjectionDiskKey(key: String): String = "heroproj_v4:$key"

    /**
     * Drops one title's cached enriched detail - memory and disk, parked or not
     * (spec 2026-11-30, F1).
     *
     * For a row cached from WRONG upstream data. South Park's TMDB US
     * certification read `TV-Y` and every surface faithfully admitted it; a
     * fresh fetch would pull the same wrong answer, so fixing the data upstream
     * needs this side too. `forceRefresh` cannot do it: a parked bucket answers
     * from its caches however old they are, and this is exactly when the poison
     * outlives its TTL.
     *
     * Deliberately narrow: one (id, type) pair, both cache shapes, nothing else.
     * Not a cache-management API and not a wipe - the detail cache is shared
     * across profiles and surfaces, and dropping all of it would re-fetch the
     * working set.
     */
    suspend fun invalidateDetail(tmdbId: Int, type: String) {
        val key = canonicalDetailCacheKey(type, "tmdb:$tmdbId")
        detailCache.remove(key)
        railDetailCache.remove(key)
        heroProjectionCache.remove(key)
        // Disk both shapes: a full row in one and a slim one in the other are
        // both answers the next read could land on.
        runCatchingCancellable {
            tmdbJsonCacheDao.deleteByKeys(
                listOf(detailDiskKey(key), railDetailKey(key), heroProjectionDiskKey(key))
            )
        }
    }

    private val seasonEpisodesCache =
        ConcurrentHashMap<String, Pair<Long, List<ResolvedEpisode>>>()

    /**
     * One loading gate per show/season, so concurrent callers share the first
     * read instead of each firing `getSeasonDetail`.
     *
     * The detail and rail paths already coalesce with their own in-flight
     * maps; the season path did not, and it has the most overlapping callers
     * (CW walks, Upcoming, Detail and the players all ask while a season is
     * already loading). A second caller waits here, then reads the cache the
     * first one filled. Keys are tiny and bounded by the seasons this process
     * actually touches; they are deliberately not evicted, because removing a
     * lock while a waiter holds it would let a third caller start a duplicate
     * load against the same season.
     */
    private val seasonLoadLocks = ConcurrentHashMap<String, Mutex>()
    private val seasonEpisodesCacheTtlMs = 12L * 60L * 60L * 1000L
    private val seasonEpisodesDiskTtlMs = 7L * 24L * 60L * 60L * 1000L

    /**
     * Short-TTL memory cache for the browse rails' RAW per-page rows.
     *
     * Opening a browse screen (genre / network / studio / decade / tag)
     * fires six rails at once, and every rail deepens through up to
     * [RAIL_DEPTH_MAX_PAGE] TMDB pages - so each open was ~36 fresh requests,
     * and coming back to the screen you were just on (Detail and back, or a
     * genre chip toggled twice) cost exactly as much as the first visit. The
     * raw rows are reusable for a few minutes: these are the same lists for
     * every viewer, so a slightly stale popularity order is invisible.
     *
     * The RAW rows are cached rather than the finished page, on purpose:
     * [finishRailPage] applies the digital-release filter and the active
     * profile's kids ceiling, so caching a finished rail would keep serving
     * one profile's filtered page to the next.
     */
    private val railPageCache =
        ConcurrentHashMap<String, Pair<Long, List<StudioItem>>>()

    private val railPageTtlMs = 5L * 60L * 1000L

    /** Bound so a long browsing session cannot grow the map without end. */
    private val railPageCacheMaxEntries = 512

    /**
     * One raw rail page, served from [railPageCache] while it is fresh.
     *
     * Only non-empty pages are stored: an empty one is either the genuine end
     * of a short catalog (cheap to re-ask) or a failed request, and caching a
     * failure would blank that rail until the TTL expired.
     */
    /**
     * One rail page, cached when it answers and passed straight through when it
     * does not.
     *
     * The null is the changed part: a fetch that FAILED says so instead of
     * arriving as an empty page (see [TagRailPage.failed]), and a failure is
     * never cached - the next attempt is entitled to a real answer.
     */
    private suspend fun cachedRailPage(
        cacheKey: String?,
        page: Int,
        load: suspend (Int) -> List<StudioItem>?
    ): List<StudioItem>? {
        if (cacheKey == null) return load(page)

        val metadataLanguage = TmdbLanguage.railLanguageTag()
        val profileId = ProfileManager.activeProfile.value?.id
        val kidsCeiling = kidsMaxAge()
        val key = "$cacheKey|p=${profileId ?: "-"}|k=${kidsCeiling ?: "-"}" +
            (metadataLanguage?.let { "|lang=$it" } ?: "") +
            "|$page"
        val now = System.currentTimeMillis()
        // F1.2 (spec 2026-11-30): while TMDB has told us to wait, the stored
        // page answers however old it is - the alternative is a browse rail that
        // empties for the length of a park. A page with no stored row still
        // answers null, exactly as today's failure path does.
        val parked = tmdbReadParked(now)

        railPageCache[key]?.let { (storedAt, items) ->
            if (parked || now - storedAt < railPageTtlMs) return items
        }
        if (parked) return null

        val items = load(page) ?: return null

        if (items.isNotEmpty()) {
            if (railPageCache.size > railPageCacheMaxEntries) {
                // Evict the OLDEST pages, not the whole map. clear() threw away
                // up to 511 still-fresh pages because ONE overflowed the cap,
                // so the next rail the viewer opened - however recently it had
                // been loaded - paid the full round-trip again. Same oldest-first
                // trim as the season-episode cache (see HomeViewModel).
                railPageCache.entries
                    .sortedBy { it.value.first }
                    .take(railPageCache.size - railPageCacheMaxEntries)
                    .forEach { railPageCache.remove(it.key) }
            }
            railPageCache[key] = now to items
        }

        return items
    }

    /**
     * Short-TTL memory cache for the RAW `/collection/{id}` response.
     *
     * The Collection screen is opened from a title's "Belongs to collection"
     * row - and building that row has just fetched this exact payload. Without
     * a cache the screen paid a second identical round-trip for data already in
     * hand, holding its whole page behind a skeleton until it returned.
     *
     * The RAW detail is what is stored, not the finished result: [getCollection]
     * applies the active profile's kids ceiling and the digital-release filter
     * below it, so caching the filtered version would hand one profile's page to
     * the next. Everything that filters reads it back through
     * [cachedCollectionRaw] and applies its own rules.
     */
    private val collectionCache =
        ConcurrentHashMap<Int, ConcurrentHashMap<String, Pair<Long, TmdbCollectionDetail>>>()

    private val collectionCacheTtlMs = 10L * 60L * 1000L

    /** Bound so a long browse cannot grow the map without end. */
    private val collectionCacheMaxEntries = 64

    /**
     * Memory cache for a collection's RANKED card backdrop, keyed by collection
     * id.
     *
     * A collection has no detail response to hang this on: its images come from
     * their own endpoint (see [TmdbApiService.getCollectionImages]) and the
     * search rail asks for one per tile. A title's detail art lives for
     * [detailCacheTtlMs] (twelve hours), and this is artwork for the same
     * reason - what is cached is which IMAGE stands in for the key art, which
     * changes far more slowly than that.
     *
     * Only non-null answers are ever filed. A failed request and a collection
     * TMDB holds no alternate backdrop for both come out as null, and filing
     * that would park "keep drawing the key art" on the tile for half a day
     * after one bad round-trip; a miss simply resolves again - and the
     * app-wide memo in front of this (see GlobalLandscapeArtCache) already
     * bounds how often that can happen.
     */
    private val collectionArtCache =
        ConcurrentHashMap<Int, Pair<Long, CollectionBackdropChoice>>()

    /** Bound for the same reason as [collectionCacheMaxEntries]. */
    private val collectionArtCacheMaxEntries = 64

    /**
     * Memory cache for a collection's RANKED HEADER backdrop, keyed by
     * collection id.
     *
     * Separate from [collectionArtCache] on purpose: the two answer DIFFERENTLY
     * for the same collection. A card excludes the primary key art (it must not
     * repeat the surface behind it); a header IS the primary surface, so there
     * the primary simply competes on the ranking (see
     * [fetchCollectionHeaderBackdropCached]). Sharing one entry would hand one
     * surface the other's answer. Same TTL and size discipline as the card
     * pick's.
     */
    private val collectionHeaderArtCache = ConcurrentHashMap<Int, Pair<Long, String>>()

    /** Bound for the same reason as [collectionCacheMaxEntries]. */
    private val collectionHeaderArtCacheMaxEntries = 64

    private val detailJsonAdapter: JsonAdapter<TmdbDetail> by lazy {
        moshi.adapter(TmdbDetail::class.java)
    }

    private val reviewsJsonAdapter: JsonAdapter<TmdbReviews> by lazy {
        moshi.adapter(TmdbReviews::class.java)
    }

    private val seasonEpisodesJsonAdapter: JsonAdapter<List<ResolvedEpisode>> by lazy {
        moshi.adapter(
            Types.newParameterizedType(
                List::class.java,
                ResolvedEpisode::class.java
            )
        )
    }

    private val genresJsonAdapter: JsonAdapter<List<TmdbGenre>> by lazy {
        moshi.adapter(
            Types.newParameterizedType(
                List::class.java,
                TmdbGenre::class.java
            )
        )
    }

    // ── the header entity-logo cache (see EntityLogoCache.kt) ────────────────
    //
    // Guards the two maps below only - never the network call, the hero
    // artwork cache's discipline and for the same reason: holding it across a
    // fetch serializes every resolution in the process behind the slowest one.
    private val entityLogoMutex = Mutex()

    /**
     * Resolved brand marks for the session, `(fetchedAt, ranked urls)`.
     *
     * A ConcurrentHashMap like the caches above - not because the mutex is
     * skipped (it is not), but because [releaseCaches] drops it from a
     * memory-pressure callback that cannot suspend to take the lock.
     */
    private val entityLogoMemory = ConcurrentHashMap<String, Pair<Long, List<String>>>()

    /** Concurrent resolutions of one key share one fetch. */
    private val entityLogoInFlight = HashMap<String, CompletableDeferred<List<String>>>()

    private val entityLogoJsonAdapter: JsonAdapter<List<String>> by lazy {
        moshi.adapter(Types.newParameterizedType(List::class.java, String::class.java))
    }

    private val imdbResolutionMemoryCache =
        ConcurrentHashMap<String, Pair<Long, String?>>()

    /**
     * The whole `/external_ids` answer, so ONE request serves both twins.
     *
     * `/external_ids` returns `imdb_id` and `tvdb_id` together, and Continue
     * Watching now reads both (see [resolveTvdbId]): the first lookup used to
     * throw the TVDB half away, which made a `tvdb:<n>`-filed history row
     * invisible to the rail's watched-state read. Keeping the pair means the
     * second twin costs no request - [resolveImdbId] and [resolveTvdbId] both
     * fill and read this map, keyed like [imdbResolutionKey].
     *
     * A ConcurrentHashMap for the same reason as the caches above
     * ([releaseCaches] drops it from a memory-pressure callback).
     */
    private val externalIdsMemoryCache =
        ConcurrentHashMap<String, Pair<Long, TmdbExternalIds>>()

    private val externalIdsJsonAdapter: JsonAdapter<TmdbExternalIds> by lazy {
        moshi.adapter(TmdbExternalIds::class.java)
    }

    /** Reverse of [imdbResolutionMemoryCache]: the TMDB id for an IMDB id,
     *  keyed "<type>::<imdb>". Same TTL and persistence table. */
    private val tmdbResolutionMemoryCache =
        ConcurrentHashMap<String, Pair<Long, Int?>>()

    /**
     * The TMDB id for a TVDB id, keyed "<type>::tvdb:<tvdb>".
     *
     * Memory only, deliberately: the resolution table's `imdbId` column is
     * IMDb's, and [resolveImdbId] answers straight out of it for a TMDB id, so
     * filing `tvdb:<n>` there would hand a `tvdb:` string to callers that asked
     * for the IMDb twin. Same 30-day TTL as the other direction.
     */
    private val tmdbFromTvdbMemoryCache =
        ConcurrentHashMap<String, Pair<Long, Int?>>()

    /**
     * Per-page TMDB reviews for a title, keyed "<tmdbId>:<type>:<page>".
     *
     * Detail's enrichment probes page 2 and then pages 3..N on every open,
     * and reviews change on the order of days, so re-fetching them each visit
     * was pure latency. Hits only -- never a null (a failed probe must be
     * retried, not pinned). Bounded with the rest via [pruneMemoryCaches].
     */
    private val reviewsCache =
        ConcurrentHashMap<String, Pair<Long, TmdbReviews>>()
    private val reviewsCacheTtlMs = 12L * 60L * 60L * 1000L
    private val reviewsCacheDiskTtlMs = 7L * 24L * 60L * 60L * 1000L

    /**
     * Per-title watch availability, keyed `<type>:<tmdbId>:<requestedRegion>`,
     * storing ONLY the trimmed single-region answer. TTLs live in
     * [WatchProvidersRules]: 7 days positive, 24 hours negative.
     */
    private val watchProvidersCache =
        ConcurrentHashMap<String, Pair<Long, WatchProviders>>()
    private val watchProvidersCacheMaxEntries = 512
    private val watchProvidersJsonAdapter: JsonAdapter<WatchProviders> by lazy {
        moshi.adapter(WatchProviders::class.java)
    }

    private val imdbResolutionTtlMs = 30L * 24L * 60L * 60L * 1000L

    /**
     * How long a "TMDB has no mapping for this id" answer is trusted.
     *
     * Only HITS were cached, so an unresolvable id re-issued a `/find` or
     * `/external_ids` call on EVERY lookup - and the fail-open callers (TorBox
     * rounds, watched-twin expansion, stream-root verification) make that pure
     * quota and latency burn, worst on browse-heavy sessions with add-on-only
     * titles. Short, because a mapping that does not exist today may exist
     * later; in memory only, because the resolution table's rows are pairs.
     */
    private val resolutionMissTtlMs = RESOLUTION_NEGATIVE_TTL_MS

    private val resolutionMisses = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Records a negative resolution answer and keeps the map bounded.
     *
     * The misses were process-lifetime: every title that genuinely has no
     * mapping left a permanent entry, and the three key families (imdb, tvdb,
     * tmdb) never swept. Each value is a Long, so this is slow growth rather
     * than a heap risk, but a long-running box between process deaths touches
     * every title it has ever shown. Bounded like the other TMDB maps, pruned
     * only when an insert pushes it over the cap.
     */
    private fun recordResolutionMiss(key: String, now: Long) {
        resolutionMisses[key] = now
        if (resolutionMisses.size > MAX_RESOLUTION_MISS_ENTRIES) {
            // Drain to a low-water mark, not to the cap: pruning one entry at
            // a time re-sorts the whole map on every subsequent insert, which
            // is the cost this bound is meant to avoid. One sort per quarter
            // of the map amortizes over hundreds of misses.
            evictOldest(resolutionMisses, { it }, RESOLUTION_MISS_LOW_WATER)
        }
    }

    /** B4: negative cache read, memory then the shared persisted table. */
    private suspend fun resolutionNegativeHeld(key: String, now: Long): Boolean {
        resolutionMisses[key]?.let { missAt ->
            if (resolutionNegativeStillHeld(missAt, now)) {
                TmdbLegMeter.recordNegativeHit()
                return true
            }
            resolutionMisses.remove(key, missAt)
        }
        val row = readJsonCacheRow("negres:$key") ?: return false
        val at = row.first.trim().toLongOrNull() ?: return false
        if (!resolutionNegativeStillHeld(at, now)) return false
        resolutionMisses[key] = at
        TmdbLegMeter.recordNegativeHit()
        return true
    }

    /** B4: remember a definitive miss in memory and on disk for the short TTL. */
    private suspend fun recordResolutionMissPersisted(key: String, now: Long) {
        recordResolutionMiss(key, now)
        cacheJson("negres:$key", now.toString(), now)
    }

    private var movieGenresCache: List<TmdbGenre>? = null
    private var tvGenresCache: List<TmdbGenre>? = null

    private val cachePruned = AtomicBoolean(false)
    private val jsonCachePruned = AtomicBoolean(false)

    /** A4: last time [pruneMemoryCaches] actually ran a sweep. */
    @Volatile
    private var lastPruneAtMs = 0L

    /** Writes since the last JSON-cache budget check (see [cacheJson]). */
    private val jsonCacheWrites = AtomicInteger(0)

    /**
     * A3 (spec 2026-12-18, fourth round): JSON cache writes are fire-and-forget
     * and batched instead of awaited one SQLite round-trip per write. Callers
     * do not read their own write back synchronously (the object they just
     * fetched is already in memory); playback start and profile switch call
     * [flushJsonCacheWrites] on those process-death-sensitive boundaries.
     */
    private val pendingJsonWrites =
        java.util.concurrent.ConcurrentLinkedQueue<TmdbJsonCacheEntity>()
    private val jsonWriteDrainScheduled = AtomicBoolean(false)
    private val jsonWriteMutex = Mutex()

    init {
        TmdbLanguage.configure(appContext)
        pruneImdbCacheOnce()
        pruneJsonCacheOnce()
        // Registered so the system (or the player opening fullscreen) can take
        // these back the way it takes Coil's bitmaps and the guide's snapshots.
        MemoryPressure.register(this)
        // Constructing this object is now cheap; this is where the expensive
        // half actually gets built, and it does it off the main thread.
        warmUpReflectionStack()
    }

    /**
     * Builds the reflection-heavy half of this class on IO.
     *
     * The cost has to be paid somewhere. Paying it here is deliberate rather
     * than leaving it to first use, because "first use" is a `viewModelScope`
     * coroutine — `Dispatchers.Main.immediate` — so on-demand initialization
     * would move the same work to the main thread a few milliseconds later,
     * and delay the first real data instead of the first frame.
     *
     * Nothing here depends on user action, so building it speculatively is
     * free. A caller that does beat this coroutine waits on the lazy's lock for
     * whatever is left of the build — never more than it would have spent doing
     * the work itself. The database and its DAOs are absent because the prune
     * coroutines above already force them, on this same dispatcher.
     */
    private fun warmUpReflectionStack() {
        BackgroundWork.launch {
            runCatching {
                // Passing each lazy to listOf() is what forces it; the result is
                // discarded, which is why it is not assigned to anything.
                listOf(
                    moshi,
                    api,
                    detailJsonAdapter,
                    seasonEpisodesJsonAdapter,
                    genresJsonAdapter
                )
            }
        }
    }

    /**
     * Caps for the in-memory caches above.
     *
     * A long browse session opens hundreds of titles, and until now nothing
     * removed an entry before its TTL was *consulted* -- the maps only grew.
     * Each entry is small, but [detailCache] holds whole enriched responses
     * (cast, images, videos, recommendations) and this app has already died at
     * the heap limit with a browse session live (see MemoryPressure), so these
     * are bounded the way Coil's caches are. The TTLs still apply on top of the
     * cap: an entry evicted here is rebuilt from the JSON cache table on disk,
     * or from one request.
     */
    private val MAX_DETAIL_ENTRIES = 150

    /**
     * The live detail cap, sized from the account's show count (smoothness
     * round 2, F2.5). 150 was tuned for a small library; a 387-show account
     * evicted entries the same build still needed. The cap is the next power of
     * two at or above the show count, bounded by the default floor and a
     * memory ceiling for low-RAM devices.
     */
    @Volatile
    private var detailCap = MAX_DETAIL_ENTRIES

    /** The live season cap, sized with [detailCap]. */
    @Volatile
    private var seasonCap = 3000

    /**
     * Sizes the detail and season caps from the account's show count.
     *
     * Called when a Continue Watching build knows the account size. The cap is
     * the next power of two at or above the count, never below the old default
     * and never above the memory ceiling (half the ceiling on a low-RAM box).
     */
    fun sizeCapsForAccount(showCount: Int) {
        if (showCount <= 0) return
        var next = 1
        while (next < showCount && next < 1 shl 20) next = next shl 1
        val lowRam = runCatching {
            val am = appContext.getSystemService(android.content.Context.ACTIVITY_SERVICE)
                as? android.app.ActivityManager
            am?.isLowRamDevice == true
        }.getOrDefault(false)
        val detailCeiling = if (lowRam) 256 else 512
        detailCap = next.coerceIn(MAX_DETAIL_ENTRIES, detailCeiling)
        val seasonCeiling = if (lowRam) 6_000 else 12_000
        seasonCap = (next * 4).coerceIn(MAX_SEASON_ENTRIES, seasonCeiling)
    }

    /**
     * Season payloads, which are small (a list of episode stubs) and are the
     * busiest cache in the app: Detail's EPISODES section, Continue Watching's
     * finale walk and the Upcoming repair all resolve through it.
     *
     * 200 was a guess made for a 192 MB heap, and the 2026-12-03 16:39 paste
     * paid for it: `evicted=season:4962` and `seasonSrc mem:1624 disk:4571
     * net:2434` in a thirteen-minute session - almost three reads went to DISK
     * and more than one to the NETWORK for every one that hit memory, because
     * the working set (95 Continue Watching candidates over their seasons, plus
     * a 373-row Upcoming repair) is several times 200. Those disk reads are
     * JSON parses behind a rail card and behind every home rebuild, which is
     * what "moving through the app is laggy" looks like on this device.
     *
     * 800 is the measured alternative rather than a blind raise: the same paste
     * reads `memory: java=66/384MB (17%)`, so the headroom this costs - a few
     * MB at most, each season being a list of small episode objects - is not
     * competing with anything. The detail and rail caps are untouched: those
     * hold whole enriched responses (65-280 KB each by the audit), so the same
     * multiplier there would be tens of MB.
     *
     * 800 was still below the working set, and the 2026-12-04 09:31 paste is the
     * measurement of that: `season=776/800` - full, mid-walk - with
     * `evicted=season:606` and `seasonSrc=mem:16058 disk:208 net:4455`. One
     * season lookup in five went to the NETWORK because the season it wanted had
     * been evicted to make room for another, and each of those is a request
     * queued behind Detail's EPISODES section and Continue Watching: the same
     * paste reads `detail.episodes max=13184ms` and `cwload ... p95=8002ms
     * timeouts=2`. The library it is sizing against is 3182 shows (that paste's
     * own `watched-cache`), and the CW and Upcoming walks ask for one current
     * season per show, so 800 rows cannot hold the set the app asks about.
     *
     * 3000 is the library it walks, not a round number: at this paste's java
     * figure (`78/384MB`, 20%) the extra ~2200 episode-stub lists cost a few MB,
     * while the fetches they replace are 33 ms of decode-free work each on the
     * box's own network thread - before the wait they add in front of anything
     * else asking for a season.
     */
    private val MAX_SEASON_ENTRIES = 3000

    /**
     * Where this session's DETAIL lookups were answered from (spec 2026-11-15,
     * F1).
     *
     * The paste carries `detail.load total=2513ms` and `tmdb: detail=150/150`,
     * and those two numbers cannot say whether a slow open was a NETWORK fetch
     * (the title was never seen), a DISK row (it was seen, then evicted), or a
     * memory hit that simply had a slow tail behind it. Those three lead to
     * three different fixes, so they are counted separately and printed in
     * [cacheStats] beside the sizes.
     */
    private val detailMemoryHits = java.util.concurrent.atomic.AtomicInteger()
    private val detailDiskHits = java.util.concurrent.atomic.AtomicInteger()
    private val detailFetches = java.util.concurrent.atomic.AtomicInteger()

    /**
     * The same counts, per cache, for the two the rail/season spec owns (spec
     * 2026-11-15):
     *
     *  - `railSrc` counts answers that came from the RAIL projection of an
     *    enriched response ([railDetailCache], or its disk row). The counters
     *    above count every enriched answer whatever map served it, so with a
     *    cache full at 150/150 the paste could not say whether a rail card was
     *    costing a fetch or a memory read.
     *  - `seasonSrc` does the same for the season-episode lists behind Detail's
     *    EPISODES section and the Upcoming walk.
     *  - `evicted` counts ENTRIES dropped by [pruneMemoryCaches], which is the
     *    other half of the rate question: a cache at its cap that never drops
     *    anything is a working cap, and one that churns is a re-fetch factory.
     */
    private val railMemoryHits = java.util.concurrent.atomic.AtomicInteger()
    private val railDiskHits = java.util.concurrent.atomic.AtomicInteger()
    private val seasonMemoryHits = java.util.concurrent.atomic.AtomicInteger()
    private val seasonDiskHits = java.util.concurrent.atomic.AtomicInteger()
    private val seasonFetches = java.util.concurrent.atomic.AtomicInteger()

    /**
     * The same season counts by the LEG that asked (spec 2026-12-08, F3).
     *
     * `seasonSrc` said how many season lookups went to the network but not who
     * asked them, so `calls-tmdb-legs: season=5645` could not be attributed to
     * Continue Watching's walk, the Upcoming repair, Detail's episode list or a
     * player. One map per kind, keyed by the leg name the caller passes.
     */
    private val seasonLegHits =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private val seasonLegFetches =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()

    /**
     * Seasons that just answered nothing, or just failed: keyed like the season
     * cache, stamped when the refusal was recorded (spec 2026-12-08, F3).
     *
     * See [SEASON_NEGATIVE_TTL_MS]: it exists so one build cannot re-ask for the
     * season another leg just failed to get, not to remember a failure for long.
     */
    private val seasonNegative =
        java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val railEvictions = java.util.concurrent.atomic.AtomicInteger()
    private val seasonEvictions = java.util.concurrent.atomic.AtomicInteger()
    private val MAX_RESOLUTION_ENTRIES = 500
    private val MAX_REVIEW_ENTRIES = 300
    private val MAX_PERSON_ENTRIES = 32

    /**
     * Actor/director payloads, which were the one "detail" fetch with no cache
     * at all: every actor open and every KB PERSON rail rebuilt the full
     * combined-credits response. Person data changes on the order of weeks.
     */
    private val personCache =
        ConcurrentHashMap<String, Pair<Long, TmdbPersonDetail>>()
    private val personCacheTtlMs = 12L * 60L * 60L * 1000L
    private val personInFlight =
        ConcurrentHashMap<String, CompletableDeferred<TmdbPersonDetail?>>()
    private val personCertSemaphore = Semaphore(permits = PERSON_CREDIT_CERT_PERMITS)

    /**
     * Keeps all four in-memory caches bounded.
     *
     * Called from the lookup paths rather than from the dozen write sites:
     * growth can only happen through a lookup, and the size check makes this
     * free while a cache is under its cap. The eviction itself is [evictOldest]
     * (data.memory), shared with the trailer source cache so the sizing rule is
     * written once.
     */
    private fun pruneMemoryCaches() {
        // A4 (spec 2026-12-18, fourth round): at most once per
        // PRUNE_MIN_INTERVAL_MS, and only when some cache is actually over its
        // cap. Per-lookup pruning sorted full maps every time a cap sat full.
        val overCap =
            detailCache.size > detailCap ||
                railDetailCache.size > detailCap ||
                heroProjectionCache.size > detailCap ||
                seasonEpisodesCache.size > seasonCap ||
                imdbResolutionMemoryCache.size > MAX_RESOLUTION_ENTRIES ||
                tmdbResolutionMemoryCache.size > MAX_RESOLUTION_ENTRIES ||
                tmdbFromTvdbMemoryCache.size > MAX_RESOLUTION_ENTRIES ||
                externalIdsMemoryCache.size > MAX_RESOLUTION_ENTRIES ||
                reviewsCache.size > MAX_REVIEW_ENTRIES
        if (!overCap) return
        val now = System.currentTimeMillis()
        if (now - lastPruneAtMs < PRUNE_MIN_INTERVAL_MS) return
        lastPruneAtMs = now
        // Every map here keeps its timestamp in Pair.first, which is the stamp
        // evictOldest orders by. The returns are the three in-scope caches'
        // eviction counts, for the diagnostics rate (spec 2026-11-15).
        detailEvictions.addAndGet(pruneCache(detailCache, detailCap, now) { it.first })
        railEvictions.addAndGet(pruneCache(railDetailCache, detailCap, now) { it.first })
        pruneCache(heroProjectionCache, detailCap, now) { it.first }
        seasonEvictions.addAndGet(pruneCache(seasonEpisodesCache, seasonCap, now) { it.first })
        pruneCache(imdbResolutionMemoryCache, MAX_RESOLUTION_ENTRIES, now) { it.first }
        pruneCache(tmdbResolutionMemoryCache, MAX_RESOLUTION_ENTRIES, now) { it.first }
        pruneCache(tmdbFromTvdbMemoryCache, MAX_RESOLUTION_ENTRIES, now) { it.first }
        pruneCache(externalIdsMemoryCache, MAX_RESOLUTION_ENTRIES, now) { it.first }
        pruneCache(reviewsCache, MAX_REVIEW_ENTRIES, now) { it.first }
    }

    /**
     * Evicts only when a cache is OVER its cap, and then down to a low-water
     * mark rather than exactly the cap.
     *
     * The caches sit at their cap for most of a session (the paste showed
     * detail=150/150 and rail=150/150), so pruning on every lookup meant sorting
     * every full map on every lookup just to remove one entry, then sorting it
     * again on the next insert. Dropping an eighth of the cap in one pass makes
     * the sort run once per ~19 inserts at the default sizes. Under the cap this
     * is still one integer comparison.
     */
    private fun <V> pruneCache(
        cache: ConcurrentHashMap<String, V>,
        cap: Int,
        now: Long,
        stamp: (V) -> Long
    ): Int {
        if (cache.size <= cap) return 0
        val target = cap - cap / 8
        val over = cache.size - target
        if (over <= 0) return 0
        // Never evict an entry the in-flight build just touched: an entry
        // stamped inside the grace window is still in use by the walk that
        // asked for it (smoothness round 2, F2.5).
        val cutoff = now - IN_FLIGHT_GRACE_MS
        val candidates = cache.entries
            .filter { stamp(it.value) < cutoff }
            .sortedBy { stamp(it.value) }
            .take(over)
        candidates.forEach { cache.remove(it.key) }
        return candidates.size
    }

    /**
     * Drops every in-memory cache EXCEPT the season payloads. All of them are
     * rebuilt from the JSON cache table on disk (30-day TTL) or from one
     * request, so the worst case cost is a database read -- which is what makes
     * them worth giving back when the heap is tight, like the guide's snapshots.
     *
     * The season payloads are the one exemption, and the reason is the path the
     * viewer walks most: watch something, back out to Home, and the Continue
     * Watching rail rebuilds - resolving every card's season/finale status from
     * exactly these payloads. Dropping them here meant that rebuild re-read a
     * payload per card from disk, inside the local pass, on every return from
     * playback. Keeping them is not an unbounded commitment: the cache is
     * capped at [MAX_SEASON_ENTRIES] and every entry expires after
     * [seasonEpisodesCacheTtlMs], so it cannot grow past what browsing already
     * allowed it, and a cold process still falls back to the disk rows. What
     * this gives up is the last resort under real heap pressure - the entry cap
     * is what keeps that bounded, and the caches that dominate the heap
     * (artwork, detail responses) are still released here.
     */
    override fun releaseCaches() {
        releaseCaches(ReleaseTier.LOW_MEMORY)
    }

    /**
     * Drops TMDB caches by pressure tier (spec 2026-12-16, F6).
     *
     * CRITICAL is the foreground trim that fired four times in the baseline;
     * dropping every small identity map there rebuilt it on the next lookup
     * for no heap win. CRITICAL clears the large response caches (detail, rail,
     * reviews, providers, person) and keeps the small identity maps.
     * LOW_MEMORY clears all of them. The season cache is exempt at both tiers
     * (the Continue Watching rebuild reads it on every return from playback).
     */
    override fun releaseCaches(tier: ReleaseTier) {
        when (tier) {
            ReleaseTier.CRITICAL -> {
                detailCache.clear()
                railDetailCache.clear()
                heroProjectionCache.clear()
                reviewsCache.clear()
                watchProvidersCache.clear()
                personCache.clear()
            }
            ReleaseTier.LOW_MEMORY -> {
                detailCache.clear()
                                    railDetailCache.clear()
                    heroProjectionCache.clear()
                    slimSeedCache.clear()
                    imdbResolutionMemoryCache.clear()
                tmdbResolutionMemoryCache.clear()
                tmdbFromTvdbMemoryCache.clear()
                externalIdsMemoryCache.clear()
                reviewsCache.clear()
                watchProvidersCache.clear()
                personCache.clear()
                // Resolved brand marks are re-readable from the disk rows, so they
                // are part of what a tight heap may take back.
                entityLogoMemory.clear()
            }
        }
    }

    /**
     * Each cache against its own cap, for the diagnostics dump.
     *
     * The cap is printed next to the size on purpose: a cache that sits at its
     * ceiling all session is a working cap, while one that climbs past it means
     * [pruneMemoryCaches] is not being reached — and those two read identically
     * if only the size is shown.
     */
    override fun cacheStats(): String =
        "tmdb: detail=${detailCache.size}/$detailCap" +
            " rail=${railDetailCache.size}/$detailCap" +
            " heroProj=${heroProjectionCache.size}/$detailCap" +
            " season=${seasonEpisodesCache.size}/$seasonCap" +
            // Browse pages this session can re-enter without a reload (see
            // BrowseRailCache). Reported because it is a session-scoped cache
            // on the re-entry path, and "the page still felt slow" reads the
            // same whether the memo is full or empty.
            " browse=${BrowseRailCache.pageCount()}/${BrowseRailCache.MAX_CACHED_PAGES}" +
            " imdbRes=${imdbResolutionMemoryCache.size}/$MAX_RESOLUTION_ENTRIES" +
            " tmdbRes=${tmdbResolutionMemoryCache.size}/$MAX_RESOLUTION_ENTRIES" +
            " extIds=${externalIdsMemoryCache.size}/$MAX_RESOLUTION_ENTRIES" +
            " reviews=${reviewsCache.size}/$MAX_REVIEW_ENTRIES" +
            // Where this session's detail lookups came from - see the three
            // counters' own note. `net` climbing on a warm session is the
            // eviction signal F3 is about; `disk` alone means the title was
            // remembered and only its memory copy had been evicted.
            " detailSrc=mem:${detailMemoryHits.get()}" +
            " disk:${detailDiskHits.get()} net:${detailFetches.get()}" +
            // The two caches this spec owns, counted by the map that answered
            // (spec 2026-11-15, rail/season F1): `net` here is the re-fetch
            // rate the cap decision needs, and `evicted` is the churn that
            // causes it. Both are per session, so the next paste can compare
            // them with the sizes printed above.
            " railSrc=mem:${railMemoryHits.get()} disk:${railDiskHits.get()}" +
            " seasonSrc=mem:${seasonMemoryHits.get()}" +
            " disk:${seasonDiskHits.get()} net:${seasonFetches.get()}" +
            // Who asked (spec 2026-12-08, F3): net and hit per leg, so the next
            // season-volume report names the walk that made the calls.
            " seasonLegs=" + seasonLegsLine() +
            " evicted=detail:${detailEvictions.get()} rail:${railEvictions.get()} season:${seasonEvictions.get()}" +
            " negHits=${TmdbLegMeter.negativeHitCount()}"

    /**
     * One count per leg that asked for a season (spec 2026-12-08, F3).
     *
     * `net` is the number of lookups that reached the network, `hit` the ones a
     * cache answered - the pair says whether a leg's volume is a cache problem
     * or a walk asking too often.
     */
    private fun seasonLegsLine(): String {
        val legs = (seasonLegFetches.keys + seasonLegHits.keys).sorted()
        if (legs.isEmpty()) return "none"
        return legs.joinToString(",") { leg ->
            "$leg:net${seasonLegFetches[leg]?.get() ?: 0}/hit${seasonLegHits[leg]?.get() ?: 0}"
        }
    }

    /** Counts one season answer for [leg], fetched or served from a cache. */
    private fun countSeasonLeg(leg: String, fetched: Boolean) {
        val bucket =
            (if (fetched) seasonLegFetches else seasonLegHits)
                .getOrPut(leg) { java.util.concurrent.atomic.AtomicInteger() }
        bucket.incrementAndGet()
    }

    private fun pruneImdbCacheOnce() {
        if (cachePruned.compareAndSet(false, true)) {
            val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(90)
            BackgroundWork.launch {
                runCatchingCancellable {
                    imdbResolutionDao.deleteOlderThan(cutoff)
                }
            }
        }
    }

    /**
     * Ages the JSON cache and enforces its byte budget, once per process.
     *
     * The table used to be bounded by age alone, which is not a bound at all:
     * `updatedAt` is refreshed by every re-fetch, so the titles the user keeps
     * looking at never expired, and nothing capped the sum of the rest. It
     * reached gigabytes on real devices (see [TmdbJsonCacheMaintenance] for
     * the measurements and the third reason - a file that never gives pages
     * back). This is the launch-time pass; [cacheJson] keeps it bounded while
     * the app is up.
     */
    private fun pruneJsonCacheOnce() {
        if (jsonCachePruned.compareAndSet(false, true)) {
            BackgroundWork.launch {
                runCatchingCancellable { TmdbJsonCacheMaintenance.trim(tmdbJsonCacheDao) }
            }
        }
    }

    /**
     * The single write path for the JSON cache: stores one payload and, every
     * [JSON_CACHE_TRIM_EVERY_WRITES] writes, re-checks the table against its
     * budget.
     *
     * Every write in this class goes through here rather than calling the DAO
     * directly, because "which call sites remember to maintain the cache" is
     * not a property anyone can review - the budget has to be enforced by the
     * write path itself. Counting rather than trimming on every write is what
     * keeps that free: a trim reads the whole size index, and at the measured
     * 65-280 KB per row, one check per 32 writes leaves at most a few
     * megabytes of drift against a 64 MB budget.
     *
     * A failed write is swallowed exactly as the inline `runCatching` blocks
     * it replaces did: this is a cache, and the caller already holds the
     * object that was just fetched.
     */
    private suspend fun cacheJson(key: String, json: String, now: Long) {
        pendingJsonWrites.add(
            TmdbJsonCacheEntity(key = key, json = json, updatedAt = now)
        )
        scheduleJsonWriteDrain()
        if (jsonCacheWrites.incrementAndGet() >= JSON_CACHE_TRIM_EVERY_WRITES) {
            jsonCacheWrites.set(0)
            BackgroundWork.launch {
                runCatchingCancellable { TmdbJsonCacheMaintenance.trim(tmdbJsonCacheDao) }
            }
        }
    }

    /** Schedules one background drain; never awaited by the caller. */
    private fun scheduleJsonWriteDrain() {
        if (!jsonWriteDrainScheduled.compareAndSet(false, true)) return
        BackgroundWork.launch {
            try {
                drainPendingJsonWrites()
            } finally {
                jsonWriteDrainScheduled.set(false)
                if (pendingJsonWrites.isNotEmpty()) scheduleJsonWriteDrain()
            }
        }
    }

    /** Writes every queued row in chunks; one Room transaction per chunk. */
    private suspend fun drainPendingJsonWrites() {
        jsonWriteMutex.withLock { drainPendingJsonWritesLocked() }
    }

    private suspend fun drainPendingJsonWritesLocked() {
        while (true) {
            val batch = ArrayList<TmdbJsonCacheEntity>(JSON_CACHE_WRITE_BATCH)
            while (batch.size < JSON_CACHE_WRITE_BATCH) {
                val next = pendingJsonWrites.poll() ?: break
                batch.add(next)
            }
            if (batch.isEmpty()) return
            runCatchingCancellable { tmdbJsonCacheDao.upsertAll(batch) }
        }
    }

    /**
     * A3 boundary flush: lands every pending JSON-cache write before playback
     * start or a profile switch, where process death would otherwise lose it.
     */
    suspend fun flushJsonCacheWrites() {
        drainPendingJsonWrites()
    }

    /**
     * One raw row of the JSON cache, for a cache whose payload this class does
     * not own.
     *
     * The landscape-card memo (`GlobalLandscapeArtCache`) keeps its own key
     * generation, TTLs and codec beside the card vocabulary it serves (see
     * `ui/components/LandscapeArtDiskCache.kt`), but the table itself is this
     * class's: it reads and writes through here so every row on disk is still
     * one budget, one trim and one generation.
     *
     * Null when the row is absent or the read failed - a miss either way.
     */
    internal suspend fun readJsonCacheRow(key: String): Pair<String, Long>? =
        runCatchingCancellable { tmdbJsonCacheDao.getByKey(key) }
            .getOrNull()
            ?.let { it.json to it.updatedAt }

    /**
     * The write half of [readJsonCacheRow]; goes through [cacheJson], the single
     * path that keeps the shared table inside its byte budget.
     */
    internal suspend fun writeJsonCacheRow(key: String, json: String, now: Long) {
        cacheJson(key, json, now)
    }

    /** Rows currently filed under [prefix], for the diagnostics counters. */
    internal suspend fun countJsonCacheRowsByPrefix(prefix: String): Int =
        runCatchingCancellable { tmdbJsonCacheDao.countByPattern("$prefix%") }
            .getOrDefault(0)

    /**
     * Resolves raw Stremio-style ids to a full TMDB detail record.
     *
     * Catalogs don't just hand out Imdb ids: AIOStreams and search emit
     * "tmdb:12345", TVDB-sourced addons (AIOMetadata, BingeCat) emit
     * "tvdb:12345", some catalogs emit bare numeric ids, and history rows
     * can carry an episode suffix ("tt1234:1:2"). Only the show-level
     * id matters here, and each flavor is resolved accordingly:
     *  - tmdb:/bare-numeric -> fetch {tv|movie}/{id} directly
     *  - tvdb:             -> TMDB /find with external_source=tvdb_id
     *  - else (tt...)      -> TMDB /find with external_source=imdb_id
     *
     * [fallbackName] is only used by the wrong-type recovery in
     * [findAndFetchDetail]: a catalog id that TMDB resolves under the other type
     * is re-found by the title's name rather than by guessing from the wrong
     * record. It is null everywhere the name is not known.
     */
    suspend fun fetchEnrichedMeta(
        rawId: String,
        type: String,
        fallbackName: String? = null
    ): TmdbDetail? = fetchEnrichedMetaProjection(rawId, type, fallbackName, full = true)

    /**
     * [full] selects the appended blocks, not the return shape: a slim answer is
     * the same [TmdbDetail] with the five bulk fields absent. Only
     * [fetchEnrichedMetaCached] asks for a slim one, and only its rail
     * projection callers can receive it.
     */
    private suspend fun fetchEnrichedMetaProjection(
        rawId: String,
        type: String,
        fallbackName: String?,
        full: Boolean,
        forceRefresh: Boolean = false
    ): TmdbDetail? {
        if (apiKey.isBlank()) return null

        val normalizedType = normalizeType(type)
        val trimmed = rawId.trim()
        val lower = trimmed.lowercase()

        // Episode-suffixed ids only arrive from history rows; keep the prefix.
        val tmdbId = when {
            lower.startsWith("tmdb:") ->
                trimmed.substringAfter(':').substringBefore(':').trim().toIntOrNull()
            trimmed.all(Char::isDigit) -> trimmed.toIntOrNull()
            else -> null
        }
        if (tmdbId != null) {
            return fetchDetailByTmdbId(tmdbId, normalizedType, full)
        }

        return if (lower.startsWith("tvdb:")) {
            val tvdbId = trimmed.substringAfter(':').substringBefore(':').trim()
            if (tvdbId.isBlank()) {
                null
            } else {
                // F3: TMDB /find first, then TVDB's remote ids -> TMDB id.
                findAndFetch(tvdbId, "tvdb_id", normalizedType, fallbackName, full)
                    ?: runCatchingCancellable {
                        TvdbIdResolver.resolveTvdbIdToTmdb(appContext, tvdbId, normalizedType)
                    }.getOrNull()?.takeIf { it > 0 }?.let { resolved ->
                        fetchDetailByTmdbId(resolved, normalizedType, full)
                    }
            }
        } else {
            val imdbId = trimmed.substringBefore(':')
            if (imdbId.isBlank()) {
                null
            } else {
                // An IMDb -> TMDB mapping learned earlier (by this path, the
                // player's history repair, or a previous resolve) means the
                // `/find` half of this call is already answered. Go straight to
                // the detail request and only fall back to find when that misses
                // - a detail-cache miss used to re-pay `/find` on every tt-id
                // title, which was roughly a third of the session's TMDB calls.
                val knownTmdbId = cachedTmdbId(imdbId, normalizedType)
                if (knownTmdbId != null) {
                    // The TMDB-keyed cache may already hold this title (TMDB
                    // rails, Detail, CW). Asking through the cached lookup
                    // reuses that entry instead of fetching the same payload
                    // under the tt key, and its answer is written under BOTH
                    // keys so the next caller of either spelling is free.
                    //
                    // A slim caller may consume a full cached answer (it is a
                    // superset), but it must not go through the full-only
                    // lookup: that would fetch the bulk back and defeat the
                    // projection.
                    val cached = if (forceRefresh) {
                        null
                    } else {
                        cachedDetailByTmdbId(knownTmdbId, normalizedType)
                    }
                    if (full) {
                        cached
                            ?: fetchDetailByTmdbId(knownTmdbId, normalizedType, full = true)
                            ?: findAndFetch(
                                imdbId,
                                "imdb_id",
                                normalizedType,
                                fallbackName,
                                full = true
                            )
                    } else {
                        cached
                            ?: fetchDetailByTmdbId(knownTmdbId, normalizedType, full = false)
                            ?: findAndFetch(
                                imdbId,
                                "imdb_id",
                                normalizedType,
                                fallbackName,
                                full = false
                            )
                    }
                } else {
                    findAndFetch(imdbId, "imdb_id", normalizedType, fallbackName, full)
                        ?.also { detail ->
                            // Leave the same trail resolveTmdbId would, so the
                            // next open (and the player's id repair) is free.
                            if (detail.id > 0) {
                                recordResolution(imdbId, detail.id, normalizedType)
                            }
                        }
                }
            }
        }
    }

    /**
     * The IMDb -> TMDB mapping already on disk or in memory, WITHOUT asking
     * TMDB.
     *
     * [resolveTmdbId] is the full resolver: on a miss it performs `/find`. The
     * enriched-detail path needs the cache half only - a cache miss here has its
     * own `/find` in [findAndFetch], and calling the full resolver first would
     * make the miss pay two finds instead of one.
     */
    private suspend fun cachedTmdbId(imdbId: String, type: String): Int? {
        val trimmedId = imdbId.trim()
        if (!trimmedId.startsWith("tt")) return null

        val normalizedType = normalizeType(type)
        val now = System.currentTimeMillis()
        val cacheKey = "$normalizedType::$trimmedId"

        tmdbResolutionMemoryCache[cacheKey]?.let { (cachedAt, tmdbId) ->
            if (tmdbId != null && now - cachedAt < imdbResolutionTtlMs) return tmdbId
        }
        val diskCached = runCatchingCancellable {
            imdbResolutionDao.getByImdbId(trimmedId, normalizedType)
        }.getOrNull() ?: return null
        if (now - diskCached.updatedAt >= imdbResolutionTtlMs) return null

        tmdbResolutionMemoryCache[cacheKey] = diskCached.updatedAt to diskCached.tmdbId
        imdbResolutionMemoryCache[
            imdbResolutionKey(diskCached.tmdbId, normalizedType)
        ] = diskCached.updatedAt to diskCached.imdbId
        return diskCached.tmdbId
    }

    /**
     * B1 canonical identity base: `<type>:tmdb:<id>` once the TMDB id is
     * known, else the external id normalized under its type. Never resolves
     * over the network: a cached mapping is used when present, otherwise the
     * raw external form is the shared key for this in-flight fetch.
     */
    private suspend fun canonicalFetchBaseKey(rawId: String, normalizedType: String): String {
        val trimmed = rawId.trim()
        val lower = trimmed.lowercase()
        val tmdbId = when {
            lower.startsWith("tmdb:") ->
                trimmed.substringAfter(':').substringBefore(':').trim().toIntOrNull()
            trimmed.all(Char::isDigit) -> trimmed.toIntOrNull()
            else -> null
        }
        if (tmdbId != null && tmdbId > 0) return scopedDetailKey("$normalizedType:tmdb:$tmdbId")
        if (lower.startsWith("tvdb:")) {
            val tvdb = trimmed.substringAfter(':').substringBefore(':').trim()
            tmdbFromTvdbMemoryCache["$normalizedType::tvdb:$tvdb"]?.second?.let { known ->
                return scopedDetailKey("$normalizedType:tmdb:$known")
            }
            return scopedDetailKey("$normalizedType:tvdb:$tvdb")
        }
        val imdb = trimmed.substringBefore(':').trim()
        if (imdb.startsWith("tt", ignoreCase = true)) {
            cachedTmdbId(imdb, normalizedType)?.let { known ->
                return scopedDetailKey("$normalizedType:tmdb:$known")
            }
            return scopedDetailKey("$normalizedType:imdb:${imdb.lowercase()}")
        }
        return scopedDetailKey("$normalizedType:raw:${lower}")
    }

    private suspend fun findAndFetch(
        externalId: String,
        externalSource: String,
        normalizedType: String,
        fallbackName: String? = null,
        full: Boolean = true
    ): TmdbDetail? = findAndFetchDetail(
        api = api,
        apiKey = apiKey,
        externalId = externalId,
        externalSource = externalSource,
        normalizedType = normalizedType,
        fallbackName = fallbackName,
        full = full,
        slimSeed = if (full) {
            slimSeedCache["$normalizedType:$externalId"]?.second
        } else {
            null
        }
    )

    private suspend fun fetchDetailByTmdbId(
        tmdbId: Int,
        normalizedType: String,
        full: Boolean = true
    ): TmdbDetail? = fetchTmdbDetail(
        api = api,
        apiKey = apiKey,
        tmdbId = tmdbId,
        normalizedType = normalizedType,
        full = full,
        slimSeed = if (full) {
            slimSeedCache["$normalizedType:tmdb:$tmdbId"]?.second
        } else {
            null
        }
    )

    /**
     * The enriched TMDB detail for one raw id: in-memory cache, then the disk
     * cache, then the network.
     *
     * [full] picks WHICH projection is served and persisted. It is a parameter
     * rather than a second function because the callers differ in that one
     * thing only:
     *
     *  - the default (`full = false`) is the rail/resume/badge projection: see
     *    [railProjection] for what it keeps and drops, and for the helpers that
     *    nearly made this a bug. Rails, browse grids, KB folders, resume rows,
     *    next-episode walks and the Kids Mode ceiling all land here, and none
     *    of them read the bulk.
     *  - `full = true` is for the surfaces that DO read it: the Detail screen
     *    (cast, trailer, "More like this", keywords, reviews), the Home and
     *    KB-folder heroes (cast line + trailer) and anime detection (keywords).
     *    It reads and writes the full row exactly as before, so a slim row can
     *    never reach them.
     *
     * A fetch is always the FULL response — one API call serves both — so the
     * full in-memory cache is warmed either way. A slim request therefore keeps
     * the hero instant for the rest of the session, and only a process restart
     * pays the extra request when the user finally opens the title.
     */
    suspend fun fetchEnrichedMetaCached(
        imdbId: String,
        type: String,
        full: Boolean = false,
        /**
         * The title's name, for the one recovery that needs it: a catalog id
         * that TMDB knows under the OTHER type (see [findAndFetchDetail]).
         * Null by default, so every existing caller compiles unchanged and the
         * normal path makes no extra request.
         */
        fallbackName: String? = null,
        /**
         * Skip the caches for THIS call and ask TMDB again.
         *
         * For the one question a month-old disk row cannot answer (Slice B:
         * "did anything air since this detail was fetched?"), not a TTL change: a
         * shorter [detailCacheDiskTtlMs] would re-fetch every title's detail for
         * every surface on the same schedule. The fetch writes back through the
         * normal path, under the normal key, so the caller's own later reads (and
         * every other surface's) see the fresh row.
         *
         * A miss is still not cached, a transient failure still answers
         * `Transient`/null, and a concurrent fetch of the same key is still
         * shared rather than duplicated.
         */
        forceRefresh: Boolean = false,
        /**
         * Where the answer came from: "mem", "disk", "net" (a request this call
         * made) or "shared" (another caller's already-running request, see
         * [enrichedFetchInFlight]).
         *
         * For the diagnostics (spec 2026-11-15, Home art F1): a card's art
         * lookup is 493ms on average in the field, and the paste could not say
         * whether that was a network fetch, a disk parse after an eviction, or a
         * memory hit with a slow queue in front of it. Counted at the one place
         * that knows, rather than inferred from timings elsewhere.
         */
        onSource: ((String) -> Unit)? = null,
        /**
         * Wraps ONLY the network leg (smoothness round 2, F1.1): the memory
         * and disk checks above run before it, so a cached answer never waits
         * behind the caller's art semaphore. Null means no gate.
         */
        networkGate: DetailNetworkGate? = null,
        /**
         * Kids-pinned self-heal (spec 2026-12-18, B5): bound how long a
         * waiter can sit on a shared in-flight detail. A timeout returns null
         * (classified certFailed) without cancelling the owner fetch; null
         * keeps every existing caller unchanged.
         */
        awaitTimeoutMs: Long? = null,
        /** Batch A (spec 2026-12-18): the completeness of the answer returned. */
        onCompleteness: ((DetailCompleteness) -> Unit)? = null
    ): TmdbDetail? {
        val key = canonicalDetailCacheKey(type, imdbId)
        val now = System.currentTimeMillis()
        pruneMemoryCaches()
        // F1.2/F1.3 (spec 2026-11-30): a parked bucket answers from its caches
        // however old they are, and a FORCED read answers from them too - a
        // refresh during a park cannot fetch, and a blank screen is worse than
        // the row it wants replaced.
        val parked = tmdbReadParked(now)

        // In-memory TTL cache (fast path for the current session). The full
        // cache is consulted first by BOTH paths, because a full object answers
        // a slim question: a title the Detail screen already loaded serves its
        // own rail card with no extra work.
        if (!forceRefresh || parked) {
            val cached = detailCache[key]
            if (cached != null &&
                (parked || now - cached.first < detailCacheTtlMs) &&
                cachedDetailUsableFor(full, cached.completeness, parked)
            ) {
                // F3 (spec 2026-11-15): a HIT re-stamps the entry, so the cache
                // orders by when a title was last READ and not only by when it
                // was first fetched. [evictOldest] drops the lowest stamp, and
                // with insert-only stamps it dropped exactly the titles the
                // session opened early and then came back to - the ones the
                // viewer is most likely to reopen - while a title fetched once
                // during a browse and never looked at again stayed. Nothing
                // about the cap changes: the map holds the same number of
                // entries, they are just chosen by use. Restamping carries the
                // completeness tag unchanged.
                detailCache[key] = CachedDetail(now, cached.second, cached.completeness)
                detailMemoryHits.incrementAndGet()
                onSource?.invoke("mem")
                onCompleteness?.invoke(cached.completeness)
                return cached.second
            }
            if (!full) {
                val railCached = railDetailCache[key]
                if (railCached != null && (parked || now - railCached.first < detailCacheTtlMs)) {
                    railDetailCache[key] = CachedDetail(
                        now,
                        railCached.second,
                        railCached.completeness
                    )
                    detailMemoryHits.incrementAndGet()
                    railMemoryHits.incrementAndGet()
                    onSource?.invoke("mem")
                    onCompleteness?.invoke(railCached.completeness)
                    return railCached.second
                }
            }
        }

        // Disk cache so resolved metadata survives restarts. Full first, for the
        // same reason; the slim row is only consulted when there is no full one.
        // A forced call does not even read them: a row it must not use is a row
        // not worth the query.
        val diskKey = detailDiskKey(key)
        val diskCached = if (forceRefresh && !parked) {
            null
        } else {
            runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(diskKey)
            }.getOrNull()
        }
        if (diskCached != null && (parked || now - diskCached.updatedAt < detailCacheDiskTtlMs)) {
            val parsed = parseDetailJson(diskCached.json)
            if (parsed != null && detailDiskRowFresh(parsed, now - diskCached.updatedAt, parked)) {
                detailCache[key] = CachedDetail(now, parsed, DetailCompleteness.FULL)
                // File only the projection in the rail map (Batch A5): the
                // full object is not what a rail card reads.
                railDetailCache[key] = CachedDetail(
                    now,
                    parsed.railProjection(),
                    DetailCompleteness.RAIL
                )
                detailDiskHits.incrementAndGet()
                onSource?.invoke("disk")
                onCompleteness?.invoke(DetailCompleteness.FULL)
                return parsed
            }
        }
        if (!full && (!forceRefresh || parked)) {
            val railKey = railDetailKey(key)
            val railDiskCached = runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(railKey)
            }.getOrNull()
            if (railDiskCached != null && (parked || now - railDiskCached.updatedAt < detailCacheDiskTtlMs)) {
                val parsed = parseDetailJson(railDiskCached.json)
                if (parsed != null && detailDiskRowFresh(parsed, now - railDiskCached.updatedAt, parked)) {
                    // Only the rail map: this object has no cast, trailer or
                    // recommendations, and must never answer a `full` caller.
                    railDetailCache[key] = CachedDetail(
                        now,
                        parsed,
                        DetailCompleteness.RAIL
                    )
                    detailDiskHits.incrementAndGet()
                    railDiskHits.incrementAndGet()
                    onSource?.invoke("disk")
                    onCompleteness?.invoke(DetailCompleteness.RAIL)
                    return parsed
                }
            }
        }
        // A parked full caller never spends network to upgrade, but it may
        // still paint a cached projection it has - labelled RAIL/HERO, never
        // silently as full (Batch A4). No write to detailCache.
        if (full && parked) {
            val fallback =
                detailCache[key]
                    ?.takeIf {
                        it.second != null &&
                            (parked || now - it.first < detailCacheTtlMs)
                    }
                    ?.let { entry ->
                        entry.second!! to entry.completeness
                    }
                    ?: railDetailCache[key]
                        ?.takeIf { parked || now - it.first < detailCacheTtlMs }
                        ?.second
                        ?.let { it to DetailCompleteness.RAIL }
                    ?: heroProjectionCache[key]
                        ?.takeIf { parked || now - it.first < detailCacheTtlMs }
                        ?.second
                        ?.let { it to DetailCompleteness.HERO }
            if (fallback != null) {
                onSource?.invoke("mem")
                onCompleteness?.invoke(fallback.second)
                return fallback.first
            }
            val railRow = runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(railDetailKey(key))
            }.getOrNull()
            if (railRow != null && (parked || now - railRow.updatedAt < detailCacheDiskTtlMs)) {
                val parsed = parseDetailJson(railRow.json)
                if (parsed != null && detailDiskRowFresh(parsed, now - railRow.updatedAt, parked)) {
                    railDetailCache[key] = CachedDetail(
                        now,
                        parsed,
                        DetailCompleteness.RAIL
                    )
                    detailDiskHits.incrementAndGet()
                    railDiskHits.incrementAndGet()
                    onSource?.invoke("disk")
                    onCompleteness?.invoke(DetailCompleteness.RAIL)
                    return parsed
                }
            }
            return null
        }

        // Another caller is already fetching this key: share its result instead
        // of firing a duplicate request (see [enrichedFetchInFlight] -
        // putIfAbsent closes the window between the check and the registration,
        // so two callers that both missed the cache cannot both start a
        // fetch).
        // Said before the wait so the caller can report where the answer came
        // from; the `?.let` shape below is the coalescing rule itself.
        // A slim fetch and a full fetch are different requests, so they get
        // different in-flight keys: a full caller must never await a projection
        // that cannot answer it.
        val fetchKey = if (full) "$key|full" else "$key|slim"
        val canonicalKey =
            canonicalFetchBaseKey(imdbId, normalizeType(type)) +
                if (full) "|full" else "|slim"
        suspend fun awaitShared(pending: CompletableDeferred<TmdbDetail?>): TmdbDetail? =
            if (awaitTimeoutMs != null) {
                withTimeoutOrNull(awaitTimeoutMs) { pending.await() }
            } else {
                pending.await()
            }
        canonicalDetailInFlight[canonicalKey]?.let { pending ->
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("enriched")
            onCompleteness?.invoke(if (full) DetailCompleteness.FULL else DetailCompleteness.RAIL)
            return awaitCanonicalDetailJoin(
                map = canonicalDetailInFlight,
                key = canonicalKey,
                pending = pending,
                kind = "enriched",
                callerTimeoutMs = awaitTimeoutMs
            )
        }
        if (enrichedFetchInFlight[fetchKey] != null) onSource?.invoke("shared")
        enrichedFetchInFlight[fetchKey]?.let { pending ->
            onCompleteness?.invoke(if (full) DetailCompleteness.FULL else DetailCompleteness.RAIL)
            return awaitShared(pending)
        }

        val deferred = CompletableDeferred<TmdbDetail?>()
        enrichedFetchInFlight.putIfAbsent(fetchKey, deferred)?.let { pending ->
            onSource?.invoke("shared")
            onCompleteness?.invoke(if (full) DetailCompleteness.FULL else DetailCompleteness.RAIL)
            return awaitShared(pending)
        }
        val canonicalDeferred = CompletableDeferred<TmdbDetail?>()
        canonicalDetailInFlight.putIfAbsent(canonicalKey, canonicalDeferred)?.let { pending ->
            enrichedFetchInFlight.remove(fetchKey, deferred)
            val shared = awaitCanonicalDetailJoin(
                map = canonicalDetailInFlight,
                key = canonicalKey,
                pending = pending,
                kind = "enriched",
                callerTimeoutMs = awaitTimeoutMs
            )
            if (shared == null && awaitTimeoutMs != null) {
                deferred.complete(null)
            } else {
                deferred.complete(shared)
            }
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("enriched")
            onCompleteness?.invoke(if (full) DetailCompleteness.FULL else DetailCompleteness.RAIL)
            return shared
        }
        onSource?.invoke("net")

        try {
            val result = try {
                runCatchingCancellable {
                    val fetch: suspend () -> TmdbDetail? = {
                        if (forceRefresh) {
                            fetchEnrichedMetaProjection(
                                imdbId,
                                type,
                                fallbackName,
                                full,
                                forceRefresh = true
                            )
                        } else {
                            fetchEnrichedMetaProjection(imdbId, type, fallbackName, full)
                        }
                    }
                    if (networkGate != null) networkGate(fetch) else fetch()
                }.getOrNull()
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            }
            // A MISS is deliberately not cached. A transient TMDB failure (or an
            // add-on-only title with no TMDB record) used to pin a null in the 12h
            // memory cache, after which every caller - the Detail screen included -
            // got "no TMDB metadata" for the rest of the session and could never
            // retry. Only a real answer is remembered, in memory and on disk.
            detailFetches.incrementAndGet()
            if (result != null) {
                // Only a FULL response may enter the full map. A slim response is
                // already the projection; putting it in detailCache would let the
                // next Detail (or hero) caller reuse it as if it had the bulk.
                if (full) {
                    detailCache[key] = CachedDetail(now, result, DetailCompleteness.FULL)
                }
                // The slim memory entry holds the PROJECTION, not the response:
                // rails never read the bulk, and keeping a full copy in both maps
                // would double this class's retained heap for no gain. (The disk
                // row is already the projection in the slim case.)
                railDetailCache[key] = CachedDetail(
                    now,
                    result.railProjection(),
                    DetailCompleteness.RAIL
                )
                // A full answer fetched by IMDb id is also filed under its TMDB
                // key. The two id spaces used to miss each other, so the same title
                // fetched by an add-on row and then by a TMDB rail paid /find +
                // detail twice and wrote two disk rows. Only a FULL response may
                // take the TMDB key: the slim projection cannot answer a full
                // caller, and lookupDetailByTmdbId reads the rail map as a full
                // hit. The disk alias is written for the same reason - it survives
                // the memory entry being evicted.
                val tmdbAlias = if (full && result.id > 0) {
                    canonicalDetailCacheKey(type, "tmdb:${result.id}")
                } else {
                    null
                }
                if (tmdbAlias != null && tmdbAlias != key) {
                    detailCache[tmdbAlias] = CachedDetail(now, result, DetailCompleteness.FULL)
                }
                if (full) {
                    val fullJson = serializeDetailJson(result)
                    cacheJson(diskKey, fullJson, now)
                    if (tmdbAlias != null && tmdbAlias != key) {
                        cacheJson(detailDiskKey(tmdbAlias), fullJson, now)
                    }
                    slimSeedCache.remove(key)
                    tmdbAlias?.let { slimSeedCache.remove(it) }
                } else {
                    val projection = result.railProjection()
                    slimSeedCache[key] = CachedDetail(
                        now,
                        projection,
                        DetailCompleteness.RAIL
                    )
                    if (result.id > 0) {
                        slimSeedCache[canonicalDetailCacheKey(type, "tmdb:${result.id}")] =
                            CachedDetail(now, projection, DetailCompleteness.RAIL)
                    }
                    cacheJson(
                        railDetailKey(key),
                        serializeDetailJson(projection),
                        now
                    )
                }
                onCompleteness?.invoke(
                    if (full) DetailCompleteness.FULL else DetailCompleteness.RAIL
                )
            }
            // Complete before dropping the in-flight marker, so a caller that
            // arrives between the two sees the cache and never double-fetches.
            deferred.complete(result)
            canonicalDeferred.complete(result)
            return result
        } finally {
            // Batch B: every exit completes and removes the entry. Joiners get
            // the miss value, never a cancellation or a permanently dead entry.
            if (!deferred.isCompleted) deferred.complete(null)
            if (!canonicalDeferred.isCompleted) canonicalDeferred.complete(null)
            enrichedFetchInFlight.remove(fetchKey)
            canonicalDetailInFlight.remove(canonicalKey, canonicalDeferred)
        }
    }

    suspend fun resolveImdbId(tmdbId: Int, type: String): String? {
        if (apiKey.isBlank()) return null

        val normalizedType = normalizeType(type)
        val key = imdbResolutionKey(tmdbId, normalizedType)
        val now = System.currentTimeMillis()

        imdbResolutionMemoryCache[key]?.let { (cachedAt, imdbId) ->
            if (now - cachedAt < imdbResolutionTtlMs) {
                return imdbId
            }
        }
        // Negative IMDb resolution cache: memory then the persisted negative
        // row, so a process restart does not re-ask /external_ids for the same
        // proven-missing title (Drilldowns G4).
        if (resolutionNegativeHeld("i:$key", now)) return null

        val diskCached = runCatchingCancellable { imdbResolutionDao.getByKey(key) }.getOrNull()
        if (diskCached != null && now - diskCached.updatedAt < imdbResolutionTtlMs) {
            imdbResolutionMemoryCache[key] = diskCached.updatedAt to diskCached.imdbId
            return diskCached.imdbId
        }

        val lookup = runCatchingCancellable {
            val ext = fetchExternalIds(tmdbId, normalizedType)
            // One response, both twins: remember the PAIR, so the TVDB lookup
            // that runs next on the same preload costs no request.
            rememberExternalIds(key, ext, now)
            ext
        }
        val ext = lookup.getOrNull()
        val imdbId = ext?.imdbId?.takeIf { it.isNotBlank() }

        if (lookup.isSuccess && imdbId == null) {
            // A real "no mapping", not a failure: remember it briefly in
            // memory and on disk (Drilldowns G4).
            recordResolutionMissPersisted("i:$key", now)
        }

        if (!imdbId.isNullOrBlank()) {
            resolutionMisses.remove("i:$key")
            runCatchingCancellable {
                tmdbJsonCacheDao.deleteByKeys(listOf("negres:i:$key"))
            }
            imdbResolutionMemoryCache[key] = now to imdbId

            runCatchingCancellable {
                imdbResolutionDao.upsert(
                    ImdbResolutionEntity(
                        key = key,
                        tmdbId = tmdbId,
                        mediaType = normalizedType,
                        imdbId = imdbId,
                        updatedAt = now
                    )
                )
            }
        }

        return imdbId
    }

    /**
     * Whether TMDB has PROVEN there is no IMDb mapping for this id - a
     * successful blank answer still inside [resolutionMissTtlMs].
     *
     * [resolveImdbId] answers null for two very different facts: "TMDB says
     * this title has no IMDb id" (a successful blank `/external_ids`, which it
     * records in `resolutionMisses`) and "the lookup did not answer" (a
     * failure, which records nothing so it retries). Callers that BUILD a list
     * of id flavors from the answer need the distinction: one means the other
     * flavor is unnecessary, the other means the read may be blind. Continue
     * Watching's preload is such a caller (see `isImdbTwinUnknown`), and reads
     * this instead of guessing from a null.
     *
     * Deliberately read-only: no lookup, no cache write, no change to
     * [resolveImdbId]'s own contract - a proven answer that has aged out reads
     * as unknown again, which is what makes the next attempt re-issue.
     */
    internal fun hasProvenNoImdbMapping(tmdbId: Int, type: String): Boolean {
        if (tmdbId <= 0) return false
        val key = imdbResolutionKey(tmdbId, normalizeType(type))
        val missAt = resolutionMisses["i:$key"] ?: return false
        return System.currentTimeMillis() - missAt < resolutionMissTtlMs
    }

    /**
     * The TVDB twin of a title, off the SAME `/external_ids` call as
     * [resolveImdbId].
     *
     * Continue Watching's watched-state read enumerates the id flavors a show
     * is stored under and joins local history on them. TVDB-sourced add-ons
     * (AIOMetadata, BingeCat) file their rows under `tvdb:<n>`, and the app
     * discarded the `tvdb_id` TMDB hands back, so those rows were invisible -
     * a show watched entirely under that flavor read as unwatched and the rail
     * printed its finished episode as "next up".
     *
     * Shares [externalIdsMemoryCache] and the JSON table with [resolveImdbId],
     * the same 30-day TTL (external ids never change) and the same miss
     * discipline: a successful blank `tvdb_id` records a miss under `v:` so a
     * title TMDB has no TVDB record for is "proven absent" rather than
     * permanently unknown, while a FAILED request records nothing and is
     * retried. Read [hasProvenNoTvdbMapping] for the distinction.
     *
     * @return the TVDB id, or null when there is none or the lookup did not
     *   answer (the caller distinguishes those with [hasProvenNoTvdbMapping]).
     */
    suspend fun resolveTvdbId(tmdbId: Int, type: String): Int? {
        if (apiKey.isBlank()) return null

        val normalizedType = normalizeType(type)
        val key = imdbResolutionKey(tmdbId, normalizedType)
        val now = System.currentTimeMillis()

        resolutionMisses["v:$key"]?.let { missAt ->
            if (now - missAt < resolutionMissTtlMs) return null
        }

        // The pair the IMDb resolver just fetched, then the disk copy, then
        // one request. A blank answer is a real answer and is remembered.
        val ext =
            runCatchingCancellable { cachedExternalIds(key, now) }.getOrNull()
                ?: runCatchingCancellable {
                    val fetched = fetchExternalIds(tmdbId, normalizedType)
                    rememberExternalIds(key, fetched, now)
                    fetched
                }.getOrNull()

        // Nothing answered: unknown, and nothing is recorded. The next call
        // tries again rather than blinding the read for a whole TTL.
        if (ext == null) return null

        val tvdbId = ext.tvdbId?.takeIf { it > 0 }

        if (tvdbId == null) {
            recordResolutionMiss("v:$key", now)
        } else {
            resolutionMisses.remove("v:$key")
        }

        return tvdbId
    }

    /**
     * Whether TMDB has PROVEN there is no TVDB mapping for this id - the
     * mirror of [hasProvenNoImdbMapping], for the `tvdb:` half of the twin
     * list (`isTvdbTwinUnknown`).
     *
     * Read-only, deliberately: no lookup, no cache write.
     */
    internal fun hasProvenNoTvdbMapping(tmdbId: Int, type: String): Boolean {
        if (tmdbId <= 0) return false
        val key = imdbResolutionKey(tmdbId, normalizeType(type))
        val missAt = resolutionMisses["v:$key"] ?: return false
        return System.currentTimeMillis() - missAt < resolutionMissTtlMs
    }

    private suspend fun fetchExternalIds(tmdbId: Int, normalizedType: String): TmdbExternalIds =
        if (normalizedType == "series") {
            api.getTvExternalIds(tmdbId, apiKey)
        } else {
            api.getMovieExternalIds(tmdbId, apiKey)
        }

    /**
     * The remembered `/external_ids` pair for a title, from memory or the
     * shared JSON table, or null when neither holds a live answer.
     *
     * The row is stored under its own `extids:` prefix so it can never be
     * mistaken for a detail payload by the notice readers, and it is inside the
     * one budget and one trim (see [cacheJson]).
     */
    private suspend fun cachedExternalIds(key: String, now: Long): TmdbExternalIds? {
        externalIdsMemoryCache[key]?.let { (cachedAt, cached) ->
            if (now - cachedAt < imdbResolutionTtlMs) return cached
        }

        val (json, updatedAt) = readJsonCacheRow("extids:$key") ?: return null
        if (now - updatedAt >= imdbResolutionTtlMs) return null

        val parsed = parseJsonOffMain(externalIdsJsonAdapter, json)
            ?: return null

        externalIdsMemoryCache[key] = updatedAt to parsed

        return parsed
    }

    private suspend fun rememberExternalIds(key: String, ids: TmdbExternalIds, now: Long) {
        externalIdsMemoryCache[key] = now to ids
        writeJsonCacheRow("extids:$key", serializeOffMain(externalIdsJsonAdapter, ids), now)
    }

    /**
     * The root id a STREAM REQUEST for this title must name it by.
     *
     * The id the route arrived with is the catalog's, and a catalog's mapping
     * can be wrong or stale - see [preferredStreamRootId] for the field case
     * (a series catalog handing out another show's IMDB id, so every episode
     * requested that other title's streams). The verified TMDB id is the one
     * piece of the pair the app can trust, so its own external-ids mapping wins
     * and the route id is only the fallback.
     *
     * The lookup is [resolveImdbId] - TMDB's `/external_ids`, cached in memory
     * and in the resolution table with a long TTL because these mappings never
     * change. Every case where there is nothing to ask about answers the route
     * id, i.e. exactly the id every caller used before this existed: a title
     * with no TMDB record (a synthetic add-on-videos detail), a blank API key,
     * an offline device, or an API error.
     */
    suspend fun streamRootIdFor(
        routeId: String,
        tmdbId: Int?,
        type: String
    ): String {
        val verified = tmdbId?.takeIf { it > 0 } ?: return routeId
        val resolved = runCatchingCancellable { resolveImdbId(verified, type) }.getOrNull()
        return preferredStreamRootId(routeId, resolved)
    }

    /**
     * The stream id to actually play, with its root re-verified against TMDB.
     *
     * Continue Watching hands playback an id it did not build: the row's own
     * `episodeStreamId`, written when the row was filed, or one synced from
     * another device before this device had the fix. A row filed against a
     * catalog id that TMDB only knows under the other type carries that wrong
     * id, and playing it as-is asks the add-ons for the other title's streams -
     * which is exactly the PAW Patrol / Dino Movie break, one layer downstream
     * of where [findAndFetchDetail] can repair it.
     *
     * So the stored id's root is looked up the same way the Detail screen looks
     * it up, name included, and the id is rebuilt under the verified root. A
     * series id keeps its season/episode tail; a movie's bare root is replaced
     * whole. Anything that cannot be resolved - a blank key, no network, a
     * title TMDB has nothing for - keeps [streamId] exactly as it was, which is
     * today's behavior.
     */
    internal suspend fun verifiedEpisodeStreamId(
        streamId: String,
        showName: String?,
        type: String
    ): String {
        val wanted = normalizeType(type)
        val episode = if (wanted == "series") EpisodeMatch.requestedFrom(streamId) else null
        val root = if (episode != null) EpisodeMatch.seriesRootFrom(streamId) else streamId.trim()
        if (root.isNullOrBlank()) return streamId
        val detail = fetchEnrichedMetaCached(
            root,
            type,
            fallbackName = showName?.takeIf { it.isNotBlank() && it.trim() != root.trim() }
        ) ?: return streamId
        val tmdbId = detail.id.takeIf { it > 0 } ?: return streamId
        val verified = streamRootIdFor(root, tmdbId, type)
        return if (episode == null) verified else "$verified:${episode.first}:${episode.second}"
    }

    /**
     * Resolves the IMDB id of a title back to its TMDB id (the reverse of
     * [resolveImdbId]), caching both in memory and in the resolution table so
     * a later [resolveImdbId] is free too.
     *
     * Needed by callers that only ever hold the "tt..." form (playback
     * history, the watched-override twins) and still have to name the same
     * title's "tmdb:<n>" flavor.
     */
    suspend fun resolveTmdbId(
        imdbId: String,
        type: String,
        /** B4: manual refresh / Detail open bypasses the negative cache entry. */
        forceRefresh: Boolean = false
    ): Int? {
        val trimmedId = imdbId.trim()
        if (apiKey.isBlank() || !trimmedId.startsWith("tt")) return null

        val normalizedType = normalizeType(type)
        val cacheKey = "$normalizedType::$trimmedId"
        val now = System.currentTimeMillis()

        tmdbResolutionMemoryCache[cacheKey]?.let { (cachedAt, tmdbId) ->
            if (now - cachedAt < imdbResolutionTtlMs) {
                return tmdbId
            }
        }
        if (!forceRefresh && resolutionNegativeHeld("t:$cacheKey", now)) return null

        val diskCached = runCatchingCancellable { imdbResolutionDao.getByImdbId(trimmedId, normalizedType) }
            .getOrNull()
        if (diskCached != null && now - diskCached.updatedAt < imdbResolutionTtlMs) {
            tmdbResolutionMemoryCache[cacheKey] = diskCached.updatedAt to diskCached.tmdbId
            imdbResolutionMemoryCache[
                imdbResolutionKey(diskCached.tmdbId, normalizedType)
            ] = diskCached.updatedAt to diskCached.imdbId
            return diskCached.tmdbId
        }

        val inFlightKey = "t:$cacheKey"
        resolutionInFlight[inFlightKey]?.let { pending ->
            TmdbLegMeter.recordJoin("resolveTmdb")
            return pending.await()
        }
        val deferred = CompletableDeferred<Int?>()
        resolutionInFlight.putIfAbsent(inFlightKey, deferred)?.let { pending ->
            TmdbLegMeter.recordJoin("resolveTmdb")
            return pending.await()
        }

        val found: Result<Int?> = try {
            resolutionSemaphore.withPermit {
                runCatchingCancellable {
                    TmdbLegMeter.recordFindCaller("resolveTmdbId")
                    val response = api.find(trimmedId, apiKey, "imdb_id")
                    if (normalizedType == "series") {
                        response.tvResults.firstOrNull()?.id
                    } else {
                        response.movieResults.firstOrNull()?.id
                    }
                }
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            resolutionInFlight.remove(inFlightKey, deferred)
            deferred.complete(null)
            throw cancellation
        }
        val tmdbId = found.getOrNull()?.takeIf { it > 0 }
        if (tmdbId == null) {
            // Only a definitive answer is remembered - a failure above must not
            // hide the title for the miss TTL.
            if (found.isSuccess) recordResolutionMissPersisted("t:$cacheKey", now)
            deferred.complete(null)
            resolutionInFlight.remove(inFlightKey, deferred)
            return null
        }

        resolutionMisses.remove("t:$cacheKey")
        tmdbResolutionMemoryCache[cacheKey] = now to tmdbId
        imdbResolutionMemoryCache[
            imdbResolutionKey(tmdbId, normalizedType)
        ] = now to trimmedId

        runCatchingCancellable {
            imdbResolutionDao.upsert(
                ImdbResolutionEntity(
                    key = imdbResolutionKey(tmdbId, normalizedType),
                    tmdbId = tmdbId,
                    mediaType = normalizedType,
                    imdbId = trimmedId,
                    updatedAt = now
                )
            )
        }
        runCatchingCancellable {
            tmdbJsonCacheDao.deleteByKeys(listOf("negres:t:$cacheKey"))
        }
        deferred.complete(tmdbId)
        resolutionInFlight.remove(inFlightKey, deferred)
        return tmdbId
    }

    /**
     * Resolves a `tvdb:<n>` id to its TMDB id - the TVDB twin of
     * [resolveTmdbId], for KB folders whose addon catalogs key their rows that
     * way (spec 2026-11-30, F1.1).
     *
     * One `/find` with `external_source=tvdb_id`, the same 30-day TTL as the
     * IMDb direction and the same miss discipline: only a DEFINITIVE answer is
     * remembered, so a failed request is retried rather than blinding the read
     * for a whole TTL. [resolveTvdbId] is the other direction and is untouched -
     * this does not pay for a full detail fetch ([fetchEnrichedMetaCached]) to
     * answer a badge key.
     *
     * @return the TMDB id, or null when TVDB has no TMDB twin, the id is not a
     *   bare number, or the lookup did not answer (all fail-closed: the caller
     *   badges nothing rather than guessing).
     */
    suspend fun resolveTvdbIdToTmdb(
        tvdbId: String,
        type: String,
        /** B4: manual refresh bypasses the negative cache entry. */
        forceRefresh: Boolean = false
    ): Int? {
        val trimmedId = tvdbId.trim()
        if (apiKey.isBlank() || trimmedId.isEmpty() || !trimmedId.all { it.isDigit() }) return null

        val normalizedType = normalizeType(type)
        val cacheKey = "$normalizedType::tvdb:$trimmedId"
        val now = System.currentTimeMillis()

        tmdbFromTvdbMemoryCache[cacheKey]?.let { (cachedAt, tmdbId) ->
            if (now - cachedAt < imdbResolutionTtlMs) {
                return tmdbId
            }
        }
        if (!forceRefresh && resolutionNegativeHeld("tv:$cacheKey", now)) return null

        val inFlightKey = "tv:$cacheKey"
        tvdbResolutionInFlight[inFlightKey]?.let { pending ->
            TmdbLegMeter.recordJoin("resolveTvdb")
            return pending.await()
        }
        val deferred = CompletableDeferred<Int?>()
        tvdbResolutionInFlight.putIfAbsent(inFlightKey, deferred)?.let { pending ->
            TmdbLegMeter.recordJoin("resolveTvdb")
            return pending.await()
        }

        val found = try {
            resolutionSemaphore.withPermit {
                runCatchingCancellable {
                    TmdbLegMeter.recordFindCaller("resolveTvdbIdToTmdb")
                    val response = api.find(trimmedId, apiKey, "tvdb_id")
                    if (normalizedType == "series") {
                        response.tvResults.firstOrNull()?.id
                    } else {
                        response.movieResults.firstOrNull()?.id
                    }
                }
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            tvdbResolutionInFlight.remove(inFlightKey, deferred)
            deferred.complete(null)
            throw cancellation
        }
        // F3 (spec 2026-12-14): when TMDB's own /find has no twin, ask TVDB's
        // series record for its remote ids and bridge the IMDb id back through
        // the existing external-id lookup. Any failure keeps today's null.
        val tmdbId = found.getOrNull()?.takeIf { it > 0 }
            ?: runCatchingCancellable {
                TvdbIdResolver.resolveTvdbIdToTmdb(appContext, trimmedId, normalizedType)
            }.getOrNull()?.takeIf { it > 0 }
        if (tmdbId == null) {
            if (found.isSuccess) recordResolutionMissPersisted("tv:$cacheKey", now)
            deferred.complete(null)
            tvdbResolutionInFlight.remove(inFlightKey, deferred)
            return null
        }

        resolutionMisses.remove("tv:$cacheKey")
        tmdbFromTvdbMemoryCache[cacheKey] = now to tmdbId
        runCatchingCancellable {
            tmdbJsonCacheDao.deleteByKeys(listOf("negres:tv:$cacheKey"))
        }
        deferred.complete(tmdbId)
        tvdbResolutionInFlight.remove(inFlightKey, deferred)
        return tmdbId
    }

    /**
     * Records an already-known IMDB<->TMDB pair in the resolution cache, both
     * ways, exactly as a successful [resolveTmdbId] would.
     *
     * [resolveTmdbId] learns a pair by asking TMDB; this is the same
     * bookkeeping for a pair a caller ALREADY holds - so a later lookup in
     * either direction answers from memory or the disk table instead of the
     * network. Callers that resolve a "tt..." id through a cheaper path (the
     * enriched-meta cache) use this to leave the same trail behind them, which
     * is what lets a later "tmdb:<n>" route find the title's history offline
     * (see PlaybackHistoryIds).
     */
    suspend fun recordResolution(imdbId: String, tmdbId: Int, type: String) {
        val trimmedId = imdbId.trim()
        if (!trimmedId.startsWith("tt") || tmdbId <= 0) return

        val normalizedType = normalizeType(type)
        val now = System.currentTimeMillis()
        val key = imdbResolutionKey(tmdbId, normalizedType)

        tmdbResolutionMemoryCache["$normalizedType::$trimmedId"] = now to tmdbId
        imdbResolutionMemoryCache[key] = now to trimmedId

        runCatchingCancellable {
            imdbResolutionDao.upsert(
                ImdbResolutionEntity(
                    key = key,
                    tmdbId = tmdbId,
                    mediaType = normalizedType,
                    imdbId = trimmedId,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun getPerson(personId: Int): TmdbPersonDetail? {
        val loaded = fetchPersonPayload(personId) ?: return null
        // Kids Mode: trim the combined filmography to the active ceiling at
        // the source. One chokepoint covers every consumer — the actor
        // screen, detail person chips, and KB PERSON/DIRECTOR/WRITER
        // rails (which read combinedCredits straight off this payload).
        // Cast and crew certify together, deduped by mediaType+id, bounded
        // and time-limited (Actor Batch C1).
        val ceiling = kidsMaxAge()
        val credits = loaded.combinedCredits
        val afterCeiling =
            if (ceiling != null && credits != null) {
                val filtered = kidsFilterPersonCredits(credits)
                TmdbCombinedCredits(cast = filtered.cast, crew = filtered.crew)
            } else {
                credits
            }

        // Hide Unreleased Titles, at the same chokepoint (2026-12-07, F5).
        //
        // An actor's filmography was the one place with no release rule at all:
        // a credit names its own date, and nothing looked at it. This is a
        // positive-future test on that date only - no per-credit detail fetch,
        // no theatrical window (a movie already out in cinemas stays, which is
        // the actor page's own rule) - so it can hide what it can prove and
        // nothing else. Applied BEFORE ActorViewModel derives top work, drawn
        // credits and badges, so a hidden future credit cannot become the hero
        // backdrop, and it covers the KB PERSON/DIRECTOR/WRITER rails that read
        // combinedCredits off this same payload.
        //
        // A filtered COPY, never in place: the raw payload is what [personCache]
        // holds, so mutating it would make the switch one-way for the rest of the
        // session (and for a second profile). Identity is kept when nothing was
        // dropped, so the no-toggle path allocates nothing.
        val afterRelease = if (afterCeiling != null) {
            releasedPersonCredits(afterCeiling)
        } else {
            afterCeiling
        }

        return if (afterRelease === credits) {
            loaded
        } else {
            loaded.copy(combinedCredits = afterRelease)
        }
    }

    /**
     * Raw person payload, partitioned by metadata language and single-flighted
     * so two rapid opens coalesce into one network call (Actor Batch C4).
     * Never filtered in place: kids/unreleased copies are made at read time.
     */
    private suspend fun fetchPersonPayload(personId: Int): TmdbPersonDetail? {
        val language = TmdbLanguage.metadataLanguage()
        val loaded = fetchPersonPayloadForLanguage(personId, language) ?: return null
        if (language == null || !loaded.biography.isNullOrBlank()) return loaded
        // Batch E4: a non-English profile with no localized biography falls
        // back to English, fetched and cached under its own English key so the
        // A1 language partition is never poisoned.
        val english = runCatchingCancellable {
            fetchPersonPayloadForLanguage(personId, language = null)
        }.getOrNull() ?: return loaded
        return mergePersonBiographyFallback(loaded, english)
    }

    private suspend fun fetchPersonPayloadForLanguage(
        personId: Int,
        language: String?
    ): TmdbPersonDetail? {
        if (apiKey.isBlank()) return null
        val now = System.currentTimeMillis()
        val cacheKey = personPayloadCacheKey(personId, language)
        personCache[cacheKey]
            ?.takeIf { (cachedAt, _) -> now - cachedAt < personCacheTtlMs }
            ?.let { return it.second }
        personInFlight[cacheKey]?.let { pending -> return pending.await() }
        val deferred = CompletableDeferred<TmdbPersonDetail?>()
        personInFlight.putIfAbsent(cacheKey, deferred)?.let { pending -> return pending.await() }
        try {
            val fetched = api.getPerson(personId, apiKey, language = language)
            val boundary = sanitizePersonPayload(personId, fetched)
            if (boundary.idMismatch || boundary.excludedCredits > 0) {
                Log.w(
                    "ACTOR_PERSON_BOUNDARY",
                    "personId=$personId idMismatch=${if (boundary.idMismatch) 1 else 0} " +
                        "excludedCredits=${boundary.excludedCredits}"
                )
            }
            val loaded = boundary.person
            if (loaded != null) {
                personCache[cacheKey] = now to loaded
                evictOldest(personCache, { it.first }, MAX_PERSON_ENTRIES)
            }
            deferred.complete(loaded)
            return loaded
        } catch (e: Throwable) {
            deferred.complete(null)
            throw e
        } finally {
            personInFlight.remove(cacheKey, deferred)
        }
    }

    /**
     * Release-date copy shared by the normal and progressive person reads.
     * Kept next to [getPerson] so the existing source contract still sees the
     * same cast+crew release rule at this choke point.
     */
    private fun releasedPersonCredits(
        afterCeiling: TmdbCombinedCredits
    ): TmdbCombinedCredits =
        if (isDigitalFilterEnabled()) {
            val today = LocalDate.now()
            val cast = afterCeiling.cast.filterNot { it.isUnairedCredit(today) }
            val crew = afterCeiling.crew.filterNot { it.isUnairedCredit(today) }
            if (cast.size == afterCeiling.cast.size &&
                crew.size == afterCeiling.crew.size
            ) {
                afterCeiling
            } else {
                TmdbCombinedCredits(cast = cast, crew = crew)
            }
        } else {
            afterCeiling
        }

    /**
     * Actor page load (Actor Batch C1): emits progressively certified copies
     * as credits clear, certifies unique (mediaType,id) titles together,
     * bounds concurrency, and times out one hanging credit without blocking
     * the page or painting it before its verdict.
     */
    internal suspend fun getPersonForActor(
        personId: Int,
        onProgress: suspend (TmdbPersonDetail) -> Unit
    ): PersonProgressiveResult {
        val loaded = fetchPersonPayload(personId) ?: return PersonProgressiveResult(null, false)
        val rawCredits = loaded.combinedCredits
        val base = if (rawCredits != null) {
            val released = releasedPersonCredits(rawCredits)
            if (released === rawCredits) loaded else loaded.copy(combinedCredits = released)
        } else {
            loaded
        }
        val ceiling = kidsMaxAge()
        val credits = base.combinedCredits
        if (ceiling == null || credits == null ||
            (credits.cast.isEmpty() && credits.crew.isEmpty())
        ) {
            onProgress(base)
            return PersonProgressiveResult(base, false)
        }

        val keepUnknown = !isKidsModeStrict()
        val all = credits.cast + credits.crew
        val allowedKeys = ConcurrentHashMap.newKeySet<String>()
        val publishLock = Mutex()
        suspend fun publish() = publishLock.withLock {
            onProgress(personCreditsForCeiling(base, allowedKeys, keepUnknown))
        }

        // A credit with no usable media type needs no fetch; keep it only where
        // the known-unknown rule allows it, and paint it with the first copy.
        if (keepUnknown && all.any { personCreditCeilingKey(it) == null }) {
            publish()
        }

        val outcome = certifyPersonCredits(all, ceiling) { key, allowed ->
            if (allowed) {
                allowedKeys += key
                publish()
            }
        }
        val finalPerson = personCreditsForCeiling(base, allowedKeys, keepUnknown)
        publishLock.withLock { onProgress(finalPerson) }
        return PersonProgressiveResult(finalPerson, outcome.timedOut)
    }

    private fun personCreditsForCeiling(
        base: TmdbPersonDetail,
        allowedKeys: Set<String>,
        keepUnknown: Boolean
    ): TmdbPersonDetail {
        val credits = base.combinedCredits ?: return base
        val cast = credits.cast.filter {
            personCreditKeptByCeiling(it, allowedKeys, keepUnknown)
        }
        val crew = credits.crew.filter {
            personCreditKeptByCeiling(it, allowedKeys, keepUnknown)
        }
        return base.copy(combinedCredits = TmdbCombinedCredits(cast = cast, crew = crew))
    }

    private suspend fun certifyPersonCredits(
        credits: List<TmdbPersonCredit>,
        ceiling: Int,
        onKeyCertified: suspend (String, Boolean) -> Unit = { _, _ -> }
    ): PersonCertificationOutcome = coroutineScope {
        val keys = credits.mapNotNull { personCreditCeilingKey(it) }.distinct()
        if (keys.isEmpty()) return@coroutineScope PersonCertificationOutcome(emptySet(), false)
        val allowed = ConcurrentHashMap.newKeySet<String>()
        val timedOut = AtomicBoolean(false)
        keys.map { key ->
            async(Dispatchers.IO) {
                val mediaType = key.substringBefore(':')
                val tmdbId = key.substringAfter(':').toIntOrNull()
                val outcome = if (tmdbId == null) {
                    PersonCertOutcome.Failed
                } else {
                    personCertSemaphore.withPermit {
                        withTimeoutOrNull(PERSON_CREDIT_CERT_TIMEOUT_MS) {
                            runCatchingCancellable {
                                PersonCertOutcome.Resolved(
                                    usCertification(tmdbId, mediaType)
                                )
                            }.getOrElse { PersonCertOutcome.Failed }
                        }
                    }
                }
                val ok = when (outcome) {
                    null -> {
                        timedOut.set(true)
                        false
                    }
                    PersonCertOutcome.Failed -> false
                    is PersonCertOutcome.Resolved ->
                        KidsMode.allowed(ceiling, outcome.rating)
                }
                if (ok) {
                    allowed += key
                    onKeyCertified(key, true)
                }
            }
        }.awaitAll()
        PersonCertificationOutcome(allowed, timedOut.get())
    }

    /**
     * Person search, or null when the request could not be made at ALL: no
     * TMDB key, an outage, a body that would not parse.
     *
     * An empty list is a real answer - nothing matched - and the two must not
     * be folded together: the search screen's error card is what tells a
     * keyless or offline build apart from a search that genuinely found
     * nothing, and per-call swallowing made them identical. Same split as
     * [searchMoviesOrNull].
     */
    suspend fun searchPersonPageOrNull(
        query: String,
        page: Int = 1
    ): TmdbSearchPersonResponse? {
        if (apiKey.isBlank()) return null
        return runCatchingCancellable { api.searchPerson(query, apiKey, page = page) }.getOrNull()
    }

    suspend fun searchPersonOrNull(query: String): List<TmdbSearchPersonResult>? =
        searchPersonPageOrNull(query)?.results

    suspend fun searchPerson(query: String): List<TmdbSearchPersonResult> =
        searchPersonOrNull(query).orEmpty()

    /** [searchPersonOrNull] for studios/companies. */
    suspend fun searchCompanyPageOrNull(
        query: String,
        page: Int = 1
    ): TmdbSearchCompanyResponse? {
        if (apiKey.isBlank()) return null
        return runCatchingCancellable { api.searchCompany(query, apiKey, page = page) }.getOrNull()
    }

    suspend fun searchCompanyOrNull(query: String): List<TmdbSearchStudioResult>? =
        searchCompanyPageOrNull(query)?.results

    suspend fun searchCompany(query: String): List<TmdbSearchStudioResult> =
        searchCompanyOrNull(query).orEmpty()

    /*
     * TMDB-native title search. This is the primary title source for the
     * search screen so it works without any add-on installed (e.g. Cinemeta);
     * add-on catalog search is only a supplement layered on top by the
     * ViewModel. Split into movies/TV (not multi-search) so every result
     * carries a reliable type.
     */
    suspend fun searchMovies(query: String): List<TmdbSearchTitleResult> =
        searchMoviesOrNull(query).orEmpty()

    suspend fun searchTv(query: String): List<TmdbSearchTitleResult> =
        searchTvOrNull(query).orEmpty()

    /**
     * Page [page] of the movie search, or null when the request could not be
     * made at all - the same failure/emptiness split [searchMoviesOrNull]
     * documents, now per page: a page-2 outage must not read as "no more
     * results", or the rail would end early and silently.
     */
    suspend fun searchMoviesPage(query: String, page: Int = 1): TmdbTitlePage? {
        if (apiKey.isBlank()) return null
        val response =
            runCatchingCancellable { api.searchMovie(query, apiKey, page) }.getOrNull()
                ?: return null

        // Per page, exactly as page 1 always was: the filter decides one
        // result at a time, so applying it to a page and then appending is the
        // same rule the un-paged search applied to its only page.
        val items = if (!isDigitalFilterEnabled()) {
            response.results
        } else {
            filterByHomeAvailability(
                response.results,
                permits = searchAvailabilitySemaphore
            ) { it.id to "movie" }
        }

        return TmdbTitlePage(
            items = items,
            totalResults = response.totalResults,
            totalPages = response.totalPages
        )
    }

    /**
     * [searchMoviesPage] for television, filtered the same way per page.
     *
     * This was the one title-search path that applied NO availability filter
     * (2026-12-07, F4): an unreleased series was returned by a search whose
     * movie half was hiding future releases, so the same query answered
     * differently depending on the tab. It now hands the page to the same shared
     * filter, in the same search-only permit pool, and leaves `totalResults` /
     * `totalPages` as TMDB's raw metadata - filtering decides which rows of the
     * page are shown, not what TMDB says the result set contains (exactly the
     * movie rule). Toggle off returns the raw page unchanged.
     */
    suspend fun searchTvPage(query: String, page: Int = 1): TmdbTitlePage? {
        if (apiKey.isBlank()) return null
        val response =
            runCatchingCancellable { api.searchTv(query, apiKey, page) }.getOrNull()
                ?: return null

        val items = if (!isDigitalFilterEnabled()) {
            response.results
        } else {
            filterByHomeAvailability(
                response.results,
                permits = searchAvailabilitySemaphore
            ) { it.id to "series" }
        }

        return TmdbTitlePage(
            items = items,
            totalResults = response.totalResults,
            totalPages = response.totalPages
        )
    }

    /**
     * A movie search that keeps FAILURE distinct from an empty answer: null when
     * the request could not be made at all (no key, an outage, a bad body), the
     * matches otherwise - possibly none.
     *
     * The plain [searchMovies] folds both into `emptyList()` because every
     * screen says "nothing found" either way, which is the honest thing to
     * DISPLAY and the wrong thing to act on. The TorBox cloud sync gives up on a
     * title after a few empty searches and that record never expires, so a TMDB
     * outage read as "no match" drops torrents for good (sweep 7 M2). Only that
     * caller needs the difference, so it is here - one extra entry point -
     * rather than a change to the list-shaped API the whole app reads.
     *
     * The availability filter is not part of the distinction, deliberately: it
     * keeps an item whose verdict it could not learn (see
     * [filterByHomeAvailability]), so it can hide a title but never report one
     * as absent because the network failed.
     */
    suspend fun searchMoviesOrNull(query: String): List<TmdbSearchTitleResult>? =
        // Page 1, so the un-paged seam and the paged one cannot drift: the
        // filter and the failure split live in exactly one place.
        searchMoviesPage(query, page = 1)?.items

    /** [searchMoviesOrNull] for television: null on a failed request, not on an empty one. */
    suspend fun searchTvOrNull(query: String): List<TmdbSearchTitleResult>? =
        searchTvPage(query, page = 1)?.items

    /**
     * The RAW (unfiltered) collection detail for [collectionId], read through
     * the shared in-memory cache and filled from the API on a miss. Null when
     * there is no key or the request failed.
     *
     * Split out of [getCollection] because the kids ceiling decides differently
     * for a collection PAGE (which parts to show, see [getCollection]) and for
     * a collection in search results (whether it may appear at all, see
     * [kidsFilterCollections]) — but both must share one cache, and the cached
     * copy must be the unfiltered one, since the filters are per-profile.
     */
    private suspend fun cachedCollectionRaw(collectionId: Int): TmdbCollectionDetail? {
        if (apiKey.isBlank()) return null

        val now = System.currentTimeMillis()
        val language = TmdbLanguage.railLanguageTag()
        val profileId = ProfileManager.activeProfile.value?.id
        val kidsCeiling = kidsMaxAge()
        val languageKey = (language ?: "en") +
            "|p=${profileId ?: "-"}|k=${kidsCeiling ?: "-"}"

        return collectionCache[collectionId]
            ?.get(languageKey)
            ?.takeIf { (storedAt, _) -> now - storedAt < collectionCacheTtlMs }
            ?.second
            ?: runCatchingCancellable {
                api.getCollection(collectionId, apiKey, language = language)
            }
                .getOrNull()
                ?.also { fetched ->
                    if (collectionCache.size > collectionCacheMaxEntries) {
                        collectionCache.clear()
                    }
                    collectionCache
                        .getOrPut(collectionId) { ConcurrentHashMap() }
                        .also { if (it.size > collectionCacheMaxEntries) it.clear() }[languageKey] =
                        now to fetched
                }
    }

    suspend fun getCollection(collectionId: Int): TmdbCollectionDetail? {
        val detail = cachedCollectionRaw(collectionId) ?: return null
        // One part per TMDB movie id: a repeated part is the same Lazy key and
        // the same card identity twice, and the screen's keyed grid throws on
        // it (Drilldowns A6).
        val uniqueParts = detail.parts.distinctBy { it.id }

        // Kids Mode first: a kids profile never sees franchise pages whose
        // parts are rated above its ceiling (and the whole page drops when
        // no part survives).
        val kidsParts = if (kidsMaxAge() == null) {
            uniqueParts
        } else {
            kidsFilter(uniqueParts) { it.id to "movie" }
        }
        if (kidsParts.isEmpty() && uniqueParts.isNotEmpty()) {
            return detail.copy(parts = emptyList())
        }

        if (!isDigitalFilterEnabled()) {
            return detail.copy(parts = kidsParts)
        }

        val filteredParts =
            filterByHomeAvailability(kidsParts) {
                it.id to "movie"
            }

        return detail.copy(parts = filteredParts)
    }

    /**
     * The backdrop a collection CARD should draw: TMDB's best text-free (or
     * English) `/collection/{id}/images` entry that differs from
     * [primaryBackdropPath], at card size - or null, which leaves the caller its
     * own key art.
     *
     * The ranking is the one every title card's backdrop goes through
     * ([bestCardBackdropPath]), because the question is the same: which image
     * stands in for the key art without repeating it. [primaryBackdropPath] is
     * TMDB's `file_path` for the key art the tile already holds, so the ranking
     * keeps its "never the image already on screen" half; a null simply ranks
     * the list on its own. A ranking that can only offer that same primary image
     * back is reported as NO answer, not as the primary: the caller already has
     * the primary, and at the size the caller holds it.
     *
     * No clearlogo comes with it: TMDB publishes no logos for a collection (its
     * collection images are posters and backdrops only). The wordmark a
     * collection tile draws comes from fanart, one layer up in
     * `GlobalLandscapeArtCache` - this function is only ever the backdrop.
     */
    /** One collection card backdrop pick plus its clean/baked verdict. */
    internal data class CollectionBackdropChoice(val path: String, val clean: Boolean)

    /**
     * House-style collection card backdrop: the clean primary wins over an
     * English alternate, and the result carries whether the art is clean so
     * the card can apply the same verdict as every other landscape surface.
     */
    internal suspend fun fetchCollectionBackdropChoiceCached(
        collectionId: Int,
        primaryBackdropPath: String? = null
    ): CollectionBackdropChoice? {
        if (apiKey.isBlank()) return null

        val now = System.currentTimeMillis()
        collectionArtCache[collectionId]
            ?.takeIf { (storedAt, _) -> now - storedAt < detailCacheTtlMs }
            ?.let { return it.second }

        val images = runCatchingCancellable {
            api.getCollectionImages(collectionId, apiKey)
        }.getOrNull() ?: return null

        val primary = primaryBackdropPath?.takeIf { it.isNotBlank() }
        val choice = bestCardBackdropChoice(
            backdrops = images.backdrops,
            primaryPath = primary
        )
        val path = choice.path
            ?.takeIf { it != primary || choice.clean }
            ?: return null
        val ranked = CollectionBackdropChoice(path = path, clean = choice.clean)

        if (collectionArtCache.size > collectionArtCacheMaxEntries) {
            collectionArtCache.clear()
        }
        collectionArtCache[collectionId] = now to ranked

        return ranked
    }

    suspend fun fetchCollectionBackdropCached(
        collectionId: Int,
        primaryBackdropPath: String? = null
    ): String? = fetchCollectionBackdropChoiceCached(collectionId, primaryBackdropPath)
        ?.let { BACKDROP_BASE + it.path }

    /**
     * The backdrop a collection's HEADER should draw: TMDB's best text-free (or
     * English) `/collection/{id}/images` entry, at [BACKDROP_BASE].
     *
     * Same fetch and same ranking as [fetchCollectionBackdropCached]
     * ([bestCardBackdropPath]), with the one difference that matters: the card
     * pick is handed the primary path so a CARD never repeats the key art of the
     * surface it sits on, while a HEADER is that primary surface - so the primary
     * competes on the ranking alone and a text-free primary wins outright. That
     * is what keeps a collection whose TMDB key art has its own title burned in
     * (Moana's says "Moana Collection" in the corner) from drawing that title
     * beside the header's own name, while a collection whose key art is already
     * text-free renders exactly as it does today.
     *
     * Only non-null answers are filed, for [collectionArtCache]'s reason: a
     * failed request is a miss, not a verdict, and filing it would park the
     * baked-in art on the header for half a day after one bad round-trip. The
     * caller keeps its own primary art as the fallback either way.
     *
     * A collection whose ENTIRE backdrop set is text-baked still gets its art
     * back (the ranking has nothing better to offer) - the long-press image
     * override is the viewer's escape for those, as before.
     */
    suspend fun fetchCollectionHeaderBackdropCached(collectionId: Int): String? {
        if (apiKey.isBlank()) return null

        val now = System.currentTimeMillis()
        collectionHeaderArtCache[collectionId]
            ?.takeIf { (storedAt, _) -> now - storedAt < detailCacheTtlMs }
            ?.let { return it.second }

        val images = runCatchingCancellable {
            api.getCollectionImages(collectionId, apiKey)
        }.getOrNull() ?: return null

        // No exclusion: this IS the primary surface, so the collection's own key
        // art is a legitimate answer as long as it wins the ranking.
        val ranked = bestCardBackdropPath(
            backdrops = images.backdrops,
            primaryPath = null
        ) ?: return null

        if (collectionHeaderArtCache.size > collectionHeaderArtCacheMaxEntries) {
            collectionHeaderArtCache.clear()
        }
        collectionHeaderArtCache[collectionId] = now to ranked

        return BACKDROP_BASE + ranked
    }

    // ------------------------------------------------------------------
    // KB collections: raw TMDB source loaders (discover / list /
    // collection / company / network). A null return means the request
    // failed; an empty list means the query legitimately has no results.
    // ------------------------------------------------------------------

    /**
     * Raw /discover pages, by the exact query that asked for them (spec
     * 2026-11-15, Home cold start F2).
     *
     * The launch warm (`HomePinnedWarm`) asks for the pinned rails' first pages
     * through [discoverKB], and the rail build asks for the SAME pages a moment
     * later; without a cache the build simply re-requests them and the warm buys
     * nothing. Cache the RAW page and the build inherits it as a head start
     * rather than a second budget.
     *
     * RAW, not the finished list: [discoverKB] applies the kids ceiling and the
     * digital-release pass to what it returns, and those are per-profile (and
     * per-toggle) answers - caching the filtered page would hand one profile's
     * ceiling to the next, exactly the mistake [railPageCache] is documented to
     * avoid. Filtering therefore still runs on every call.
     */
    private val discoverPageCache =
        ConcurrentHashMap<DiscoverPageKey, Pair<Long, List<TmdbDiscoverItem>>>()

    /** Short: a discover page is a popularity ordering, not a fact. */
    private val discoverPageTtlMs = 10L * 60L * 1000L

    /** Disk copy lives longer; stale rows serve while revalidating (F4.3). */
    private val discoverPageDiskTtlMs = 30L * 60L * 1000L

    /** Bound, so a long browsing session cannot grow the map without end. */
    private val discoverPageCacheMaxEntries = 512

    /** The exact shape of a /discover ask: same key, same page. */
    data class DiscoverPageKey(
        val mediaType: String,
        val page: Int,
        val sortBy: String?,
        val filters: com.kennyb1201.kbstream.data.kb.KBFilters?,
        /** F4.3 (smoothness round 2): profile/kids-ceiling isolation. */
        val profileId: String? = null,
        val kidsCeiling: Int? = null,
        /** Browse metadata language; null = Auto/English (legacy key). */
        val languageTag: String? = null
    )

    private val discoverPageInFlight =
        ConcurrentHashMap<DiscoverPageKey, CompletableDeferred<List<TmdbDiscoverItem>?>>()

    private val discoverPageJsonAdapter: JsonAdapter<List<TmdbDiscoverItem>> by lazy {
        moshi.adapter(
            Types.newParameterizedType(List::class.java, TmdbDiscoverItem::class.java)
        )
    }

    private fun discoverPageDiskKey(key: DiscoverPageKey): String =
        "discover:${key.mediaType}:${key.page}:${key.sortBy}:${key.filters}:" +
            "${key.profileId}:${key.kidsCeiling}" +
            (key.languageTag?.let { ":$it" } ?: "")

    /**
     * One raw discover page, from [discoverPageCache] while it is fresh.
     *
     * F4.3 (smoothness round 2): memory + disk with stale-while-revalidate and
     * single-flight per rail query. The key carries the profile and kids ceiling
     * so a standard-profile page never serves a kids rail unfiltered.
     *
     * A failure is never cached - `null` means the request itself failed, and the
     * next attempt is entitled to a real answer - and neither is an empty page
     * (cheap to re-ask; caching it would blank the rail for the TTL if it was a
     * transient server-side empty).
     */
    private suspend fun cachedDiscoverPage(
        key: DiscoverPageKey,
        load: suspend () -> List<TmdbDiscoverItem>
    ): List<TmdbDiscoverItem>? {
        val now = System.currentTimeMillis()
        val parked = tmdbReadParked(now)
        val diskKey = discoverPageDiskKey(key)
        discoverPageCache[key]?.let { (storedAt, items) ->
            if (parked || now - storedAt < discoverPageTtlMs) return items
            if (!parked) {
                scheduleDiscoverPageRevalidation(key, load)
                return items
            }
        }
        if (!parked) {
            val diskRow = runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(diskKey)
            }.getOrNull()
            if (diskRow != null) {
                val parsed = parseJsonOffMain(discoverPageJsonAdapter, diskRow.json)
                if (!parsed.isNullOrEmpty()) {
                    discoverPageCache[key] = diskRow.updatedAt to parsed
                    if (now - diskRow.updatedAt < discoverPageDiskTtlMs) return parsed
                    scheduleDiscoverPageRevalidation(key, load)
                    return parsed
                }
            }
        }
        if (parked) return null
        return loadDiscoverPageSingleFlight(key, load, now)
    }

    private suspend fun loadDiscoverPageSingleFlight(
        key: DiscoverPageKey,
        load: suspend () -> List<TmdbDiscoverItem>,
        now: Long
    ): List<TmdbDiscoverItem>? {
        val deferred = CompletableDeferred<List<TmdbDiscoverItem>?>()
        val existing = discoverPageInFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()
        try {
            val fresh = runCatchingCancellable { load() }.getOrNull()
            if (fresh != null && fresh.isNotEmpty()) {
                if (discoverPageCache.size >= discoverPageCacheMaxEntries) {
                    discoverPageCache.clear()
                }
                discoverPageCache[key] = now to fresh
                cacheJson(
                    discoverPageDiskKey(key),
                    serializeOffMain(discoverPageJsonAdapter, fresh),
                    now
                )
            }
            deferred.complete(fresh)
            return fresh
        } catch (e: Throwable) {
            deferred.complete(null)
            throw e
        } finally {
            discoverPageInFlight.remove(key, deferred)
        }
    }

    private fun scheduleDiscoverPageRevalidation(
        key: DiscoverPageKey,
        load: suspend () -> List<TmdbDiscoverItem>
    ) {
        if (discoverPageInFlight.containsKey(key)) return
        BackgroundWork.launch {
            loadDiscoverPageSingleFlight(key, load, System.currentTimeMillis())
        }
    }

    /** Generic /discover with the full KB filter-builder parameter set. */
    suspend fun discoverKB(
        mediaType: String,
        page: Int = 1,
        sortBy: String? = null,
        filters: com.kennyb1201.kbstream.data.kb.KBFilters? = null,
        /** F4.2 (smoothness round 2): the behind pass owns the digital filter. */
        applyDigitalFilter: Boolean = true
    ): List<TmdbDiscoverItem>? {
        if (apiKey.isBlank()) return null
        val isTv = mediaType.lowercase() == "tv"
        val yearRange = filters?.yearRange()
        // Explicit date bounds (e.g. the rolling RECENT window) — only used
        // when no year range is set, so decade/decade-style year filters win.
        val dateGte = yearRange?.first ?: filters?.releaseDateGte
        val dateLte = yearRange?.second ?: filters?.releaseDateLte
        // Capture once so the cache key and the request can never disagree if
        // the App Language changes while this page is in flight.
        val language = TmdbLanguage.railLanguageTag()
        // with_release_type is read against a REGION, and the only country this
        // app ever asks about is the viewer's own - the same one the
        // watch-provider chips use. Sent only with a release type, so a catalog
        // that has none keeps asking exactly what it asked before.
        val releaseRegion = filters?.withReleaseType?.let { filters.watchRegion }
        // One request per distinct query per TTL, whoever asks it first - the
        // launch warm or the rail build (see discoverPageCache).
        val raw = cachedDiscoverPage(
            DiscoverPageKey(
                mediaType = mediaType.lowercase(),
                page = page,
                sortBy = sortBy,
                filters = filters,
                profileId = ProfileManager.activeProfile.value?.id,
                kidsCeiling = kidsMaxAge(),
                languageTag = language
            )
        ) {
            if (isTv) {
                api.discoverTvGeneric(
                    apiKey = apiKey,
                    page = page,
                    language = language,
                    sortBy = sortBy,
                    withGenres = filters?.withGenres,
                    withoutGenres = filters?.withoutGenres,
                    withKeywords = filters?.withKeywords,
                    withoutKeywords = filters?.withoutKeywords,
                    withCompanies = filters?.withCompanies,
                    withoutCompanies = filters?.withoutCompanies,
                    withNetworks = filters?.withNetworks,
                    withWatchProviders = filters?.withWatchProviders,
                    withoutWatchProviders = filters?.withoutWatchProviders,
                    watchRegion = filters?.watchRegion,
                    withOriginalLanguage = filters?.withOriginalLanguage,
                    withOriginCountry = filters?.withOriginCountry,
                    voteCountGte = filters?.voteCountGte,
                    voteAverageGte = filters?.voteAverageGte,
                    voteAverageLte = filters?.voteAverageLte,
                    firstAirDateGte = dateGte,
                    firstAirDateLte = dateLte,
                    // TV shape + episode runtime + certification. with_cast is
                    // deliberately absent: /discover/tv has no person filter.
                    withRuntimeGte = filters?.withRuntimeGte,
                    withRuntimeLte = filters?.withRuntimeLte,
                    certificationCountry = filters?.certificationCountry,
                    certification = filters?.certification,
                    certificationLte = filters?.certificationLte,
                    withStatus = filters?.withStatus,
                    withType = filters?.withType,
                    withoutNetworks = filters?.withoutNetworks
                )
            } else {
                api.discoverMovieGeneric(
                    apiKey = apiKey,
                    page = page,
                    language = language,
                    sortBy = sortBy,
                    withGenres = filters?.withGenres,
                    withoutGenres = filters?.withoutGenres,
                    withKeywords = filters?.withKeywords,
                    withoutKeywords = filters?.withoutKeywords,
                    withCompanies = filters?.withCompanies,
                    withoutCompanies = filters?.withoutCompanies,
                    withNetworks = filters?.withNetworks,
                    withWatchProviders = filters?.withWatchProviders,
                    withoutWatchProviders = filters?.withoutWatchProviders,
                    watchRegion = filters?.watchRegion,
                    withOriginalLanguage = filters?.withOriginalLanguage,
                    withOriginCountry = filters?.withOriginCountry,
                    voteCountGte = filters?.voteCountGte,
                    voteAverageGte = filters?.voteAverageGte,
                    voteAverageLte = filters?.voteAverageLte,
                    primaryReleaseDateGte = dateGte,
                    primaryReleaseDateLte = dateLte,
                    withRuntimeGte = filters?.withRuntimeGte,
                    withRuntimeLte = filters?.withRuntimeLte,
                    withCast = filters?.withCast,
                    certificationCountry = filters?.certificationCountry,
                    certification = filters?.certification,
                    certificationLte = filters?.certificationLte,
                    withReleaseType = filters?.withReleaseType,
                    region = releaseRegion
                )
            }.results
        }
        return raw?.let { items ->
            val ceiling = kidsMaxAge()
            val digital = applyDigitalFilter && isDigitalFilterEnabled()
            if (ceiling == null && !digital) return@let items
            val today = LocalDate.now()
            val mediaType = if (isTv) "series" else "movie"
            coroutineScope {
                items.map { item ->
                    async {
                        val verdictId = "tmdb:${item.id}"
                        val year = (item.firstAirDate ?: item.releaseDate)
                            ?.take(4)
                            ?.toIntOrNull()
                        if (digital) {
                            // A series dated later than this year has not started.
                            if (isTv && year != null && year > today.year) return@async null
                            if (ReleaseAgeGate.isDefinitelyReleased(year, today.year)) {
                                // Past the availability window: only the ceiling
                                // can still need a detail read.
                                if (ceiling == null) return@async item
                            }
                        }
                        val definitelyReleased =
                            digital && ReleaseAgeGate.isDefinitelyReleased(year, today.year)
                        val knownVerdict =
                            if (digital && !definitelyReleased) {
                                knownHomeAvailabilityVerdict(mediaType, verdictId, today)
                            } else {
                                null
                            }
                        val needsDetail =
                            ceiling != null || (digital && !definitelyReleased && knownVerdict == null)
                        val detail =
                            if (needsDetail) {
                                availabilitySemaphore.withPermit {
                                    runCatchingCancellable {
                                        fetchEnrichedMetaCached(
                                            imdbId = verdictId,
                                            type = mediaType
                                        )
                                    }.getOrNull()
                                }
                            } else {
                                null
                            }
                        // Ceiling check stays inline: nothing publishes before
                        // its cert verdict passes.
                        if (ceiling != null) {
                            val gate = gateCertification(verdictId, mediaType, isTv, detail)
                            val cert = if (gate.isNullOrBlank()) {
                                tvdbKidsRating(verdictId, mediaType, detail) ?: gate
                            } else {
                                gate
                            }
                            val allowed = KidsMode.allowed(ceiling, cert)
                            if (!allowed) return@async null
                        }
                        if (digital && !definitelyReleased) {
                            val verdict = knownVerdict ?: when {
                                detail == null -> null
                                !isTv -> detail.isAvailableAtHome(today)
                                else -> detail.isSeriesReleased(today)
                            }
                            if (verdict != null) {
                                rememberHomeAvailabilityVerdict(mediaType, verdictId, verdict)
                            }
                            if (verdict == false) return@async null
                        }
                        item
                    }
                }.awaitAll().filterNotNull()
            }
        }
    }

    /**
     * Kids pinned discover page with an outcome (spec 2026-12-18, A1).
     *
     * Same query/cache/fetch path as [discoverKB], with the kids ceiling kept
     * inline and a per-item outcome: detail-null is [KidsPageStats.certFailed],
     * while detail-present with no US cert is [KidsPageStats.certUnknown].
     * Only the kids pinned leg calls this; the existing [discoverKB] keeps its
     * exact signature and behaviour for every other caller.
     */
    suspend fun discoverKBPinnedPage(
        mediaType: String,
        page: Int = 1,
        sortBy: String? = null,
        filters: com.kennyb1201.kbstream.data.kb.KBFilters? = null,
        /** Wrap ONLY the network leg; cache hits never take a permit. */
        networkGate: (suspend (suspend () -> TmdbDetail?) -> TmdbDetail?)? = null,
        pageTimeoutMs: Long = KIDS_PINNED_PAGE_TIMEOUT_MS
    ): KidsPinnedPage {
        if (apiKey.isBlank()) {
            return KidsPinnedPage(
                stats = KidsPageStats(fetchFailed = true, pages = 1)
            )
        }
        val isTv = mediaType.lowercase() == "tv"
        val yearRange = filters?.yearRange()
        val dateGte = yearRange?.first ?: filters?.releaseDateGte
        val dateLte = yearRange?.second ?: filters?.releaseDateLte
        val releaseRegion = filters?.withReleaseType?.let { filters.watchRegion }
        val language = TmdbLanguage.railLanguageTag()
        val parkedAtStart = tmdbReadParked()
        val raw = cachedDiscoverPage(
            DiscoverPageKey(
                mediaType = mediaType.lowercase(),
                page = page,
                sortBy = sortBy,
                filters = filters,
                profileId = ProfileManager.activeProfile.value?.id,
                kidsCeiling = kidsMaxAge(),
                languageTag = language
            )
        ) {
            if (isTv) {
                api.discoverTvGeneric(
                    apiKey = apiKey,
                    page = page,
                    language = language,
                    sortBy = sortBy,
                    withGenres = filters?.withGenres,
                    withoutGenres = filters?.withoutGenres,
                    withKeywords = filters?.withKeywords,
                    withoutKeywords = filters?.withoutKeywords,
                    withCompanies = filters?.withCompanies,
                    withoutCompanies = filters?.withoutCompanies,
                    withNetworks = filters?.withNetworks,
                    withWatchProviders = filters?.withWatchProviders,
                    withoutWatchProviders = filters?.withoutWatchProviders,
                    watchRegion = filters?.watchRegion,
                    withOriginalLanguage = filters?.withOriginalLanguage,
                    withOriginCountry = filters?.withOriginCountry,
                    voteCountGte = filters?.voteCountGte,
                    voteAverageGte = filters?.voteAverageGte,
                    voteAverageLte = filters?.voteAverageLte,
                    firstAirDateGte = dateGte,
                    firstAirDateLte = dateLte,
                    withRuntimeGte = filters?.withRuntimeGte,
                    withRuntimeLte = filters?.withRuntimeLte,
                    certificationCountry = filters?.certificationCountry,
                    certification = filters?.certification,
                    certificationLte = filters?.certificationLte,
                    withStatus = filters?.withStatus,
                    withType = filters?.withType,
                    withoutNetworks = filters?.withoutNetworks
                )
            } else {
                api.discoverMovieGeneric(
                    apiKey = apiKey,
                    page = page,
                    language = language,
                    sortBy = sortBy,
                    withGenres = filters?.withGenres,
                    withoutGenres = filters?.withoutGenres,
                    withKeywords = filters?.withKeywords,
                    withoutKeywords = filters?.withoutKeywords,
                    withCompanies = filters?.withCompanies,
                    withoutCompanies = filters?.withoutCompanies,
                    withNetworks = filters?.withNetworks,
                    withWatchProviders = filters?.withWatchProviders,
                    withoutWatchProviders = filters?.withoutWatchProviders,
                    watchRegion = filters?.watchRegion,
                    withOriginalLanguage = filters?.withOriginalLanguage,
                    withOriginCountry = filters?.withOriginCountry,
                    voteCountGte = filters?.voteCountGte,
                    voteAverageGte = filters?.voteAverageGte,
                    voteAverageLte = filters?.voteAverageLte,
                    primaryReleaseDateGte = dateGte,
                    primaryReleaseDateLte = dateLte,
                    withRuntimeGte = filters?.withRuntimeGte,
                    withRuntimeLte = filters?.withRuntimeLte,
                    withCast = filters?.withCast,
                    certificationCountry = filters?.certificationCountry,
                    certification = filters?.certification,
                    certificationLte = filters?.certificationLte,
                    withReleaseType = filters?.withReleaseType,
                    region = releaseRegion
                )
            }.results
        }
        if (raw == null) {
            return KidsPinnedPage(
                stats = KidsPageStats(
                    parked = parkedAtStart,
                    fetchFailed = true,
                    pages = 1
                )
            )
        }
        val ceiling = kidsMaxAge()
        val detailType = if (isTv) "series" else "movie"
        val answers = coroutineScope {
            raw.map { item ->
                async {
                    val verdictId = "tmdb:${item.id}"
                    var timedOut = false
                    val detail = try {
                        withTimeout(pageTimeoutMs) {
                            runCatchingCancellable {
                                fetchEnrichedMetaCached(
                                    imdbId = verdictId,
                                    type = detailType,
                                    networkGate = networkGate,
                                    awaitTimeoutMs = pageTimeoutMs
                                )
                            }.getOrNull()
                        }
                    } catch (e: TimeoutCancellationException) {
                        timedOut = true
                        null
                    }
                    val gate = gateCertification(verdictId, detailType, isTv, detail)
                    val cert = if (gate.isNullOrBlank()) {
                        tvdbKidsRating(verdictId, detailType, detail) ?: gate
                    } else {
                        gate
                    }
                    val allowed = ceiling == null || KidsMode.allowed(ceiling, cert)
                    PinnedItemAnswer(
                        item = if (allowed) item else null,
                        certChecked = detail != null,
                        certUnknown = detail != null && cert == null,
                        certFailed = detail == null,
                        timedOut = timedOut
                    )
                }
            }.awaitAll()
        }
        val kept = answers.mapNotNull { it.item }
        return KidsPinnedPage(
            items = kept,
            stats = KidsPageStats(
                raw = raw.size,
                kept = kept.size,
                certChecked = answers.count { it.certChecked },
                certUnknown = answers.count { it.certUnknown },
                certFailed = answers.count { it.certFailed },
                parked = parkedAtStart,
                timedOut = answers.any { it.timedOut },
                pages = 1
            )
        )
    }

    /**
     * TMDB /tv/on_the_air: shows airing in the next seven days. The real
     * "airing now" feed - discover has no equivalent, which is why the built-in
     * guest rails leaned on a premiere-date window before this existed.
     */
    suspend fun onTheAir(page: Int = 1): List<TmdbDiscoverItem>? {
        if (apiKey.isBlank()) return null
        return runCatchingCancellable {
            api.getTvOnTheAir(apiKey, page).results
        }.getOrNull()
    }

    /**
     * TMDB /trending/{movie,tv}/week. [mediaType] is "movie" or "tv"; the
     * response carries the same item shape as a discover page.
     */
    suspend fun trendingWeek(mediaType: String, page: Int = 1): List<TmdbDiscoverItem>? {
        if (apiKey.isBlank()) return null
        val isTv = mediaType.lowercase() == "tv"
        return runCatchingCancellable {
            if (isTv) api.getTrendingTvDiscover(apiKey, page).results
            else api.getTrendingMoviesDiscover(apiKey, page).results
        }.getOrNull()
    }

    /**
     * TMDB /trending/{movie,tv}/day - the same shape as [trendingWeek].
     *
     * The phone Home billboard's default feed (see HomeViewModel's billboard
     * default): a hero that opens on "what is hot today" should not read the
     * weekly list, which is a different ranking and can be days old.
     *
     * Kids Mode note: this row is drawn as the full-screen hero at the TOP of a
     * kids profile's Home, so it takes the same ceiling every catalog rail does.
     * It was the last list in this class that shipped raw - every rail under the
     * billboard was filtered while the hero above them cycled whatever was
     * trending for adults, at full width with a wordmark. Same known-unknown rule
     * as [getKBListItems]: keep a title whose certification the ceiling allows,
     * and keep an unresolvable one only on the loosest (PG-13) ceiling.
     */
    suspend fun trendingDay(mediaType: String, page: Int = 1): List<TmdbDiscoverItem>? =
        trendingDayPage(mediaType, page)?.kept

    /**
     * One page of trending-day with its RAW count, for the billboard walk's trace
     * (spec 2026-11-16, F2).
     *
     * [trendingDay] answers only what survived the ceiling, which is all the walk
     * needs and all it could ever show - and that is exactly why an empty kids
     * hero could not be diagnosed: "TMDB returned nothing" and "the strict ceiling
     * dropped all forty" were the same answer. The page that failed to resolve a
     * certification is dropped silently (see `KidsMode`), so the trace needs both
     * numbers to say which one happened.
     */
    suspend fun trendingDayPage(mediaType: String, page: Int = 1): TrendingDayPage? {
        if (apiKey.isBlank()) return null
        val isTv = mediaType.lowercase() == "tv"
        val rows = runCatchingCancellable {
            if (isTv) api.getTrendingTvDayDiscover(apiKey, page).results
            else api.getTrendingMoviesDayDiscover(apiKey, page).results
        }.getOrNull() ?: return null
        // 2026-12-25: trending has no with_original_language parameter, so the
        // same client-side rule the guest rails use applies here: drop a title
        // that positively names a different original language, keep null
        // (unknown) originals fail-open. Off (null) returns the raw rows.
        val language = browseLanguage()
        val languageRows =
            if (language == null) {
                rows
            } else {
                rows.filter { row ->
                    browseLanguageAllowsOriginal(row.originalLanguage, language)
                }
            }
        val droppedForeign = rows.size - languageRows.size
        val kept =
            if (kidsMaxAge() == null) {
                languageRows
            } else {
                kidsFilter(languageRows) { row -> row.id to if (isTv) "tv" else "movie" }
            }
        return TrendingDayPage(
            fetched = rows.size,
            kept = kept,
            droppedForeign = droppedForeign
        )
    }

    /**
     * One trending-day page: what TMDB returned, what survived the ceiling and
     * language filter, and how many rows the language filter dropped alone.
     */
    data class TrendingDayPage(
        val fetched: Int,
        val kept: List<TmdbDiscoverItem>,
        val droppedForeign: Int = 0
    )

    /**
     * TMDB "LIST" source: items of a hosted TMDB list id. Kids Mode note:
     * /list items are heterogeneous (movies + series mixed), so the ceiling
     * check keys off each item's own media type — inferred the same way the
     * rail renderer does (first_air_date present => series) since /list
     * results carry no media_type field.
     */
    private data class KBListPageKey(
        val listId: Int,
        val page: Int,
        val profileId: String?,
        val kidsCeiling: Int?,
        val languageTag: String?
    )

    private val kbListPageCache =
        ConcurrentHashMap<KBListPageKey, Pair<Long, List<TmdbDiscoverItem>>>()

    suspend fun getKBListItems(listId: Int, page: Int = 1): List<TmdbDiscoverItem>? {
        if (apiKey.isBlank()) return null
        val language = TmdbLanguage.railLanguageTag()
        val key = KBListPageKey(
            listId = listId,
            page = page,
            profileId = ProfileManager.activeProfile.value?.id,
            kidsCeiling = kidsMaxAge(),
            languageTag = language
        )
        val now = System.currentTimeMillis()
        val cached = kbListPageCache[key]
            ?.takeIf { (storedAt, _) -> now - storedAt < discoverPageTtlMs }
            ?.second
        val raw = cached ?: runCatchingCancellable {
            api.getListItems(listId, apiKey, page, language = language).results
        }.getOrNull()
            ?.also { items ->
                if (items.isNotEmpty()) {
                    if (kbListPageCache.size >= discoverPageCacheMaxEntries) {
                        kbListPageCache.clear()
                    }
                    kbListPageCache[key] = now to items
                }
            }
            ?: return null
        return if (kidsMaxAge() == null) raw
        else kidsFilterItems(
            raw.map {
                StudioItem(it, if (it.firstAirDate != null) "series" else "movie")
            }
        ).map { it.item }
    }

    /** TMDB "COLLECTION" source: the collection's parts. */
    /**
     * Titles sharing a TMDB keyword ("heist", "space western", ...) via the
     * generic discover endpoint. Powers the "same vibe" tier of the player's
     * because-you-watched blend; sorted by TMDB's default relevance.
     */
    suspend fun getKeywordItems(
        keywordId: Int,
        type: String,
        page: Int = 1
    ): List<com.kennyb1201.kbstream.data.tmdb.TmdbKeywordDiscoverItem>? {
        if (apiKey.isBlank()) return null
        val isTv = normalizeType(type) == "series"
        return runCatchingCancellable {
            if (isTv) {
                api.discoverTvGeneric(
                    apiKey = apiKey,
                    page = page,
                    sortBy = "popularity.desc",
                    withKeywords = keywordId.toString()
                )
            } else {
                api.discoverMovieGeneric(
                    apiKey = apiKey,
                    page = page,
                    sortBy = "popularity.desc",
                    withKeywords = keywordId.toString()
                )
            }.results.map { item ->
                com.kennyb1201.kbstream.data.tmdb.TmdbKeywordDiscoverItem(
                    id = item.id,
                    title = item.title,
                    name = item.name,
                    posterPath = item.posterPath,
                    backdropPath = item.backdropPath,
                    overview = null,
                    originalLanguage = item.originalLanguage
                )
            }
        }.getOrNull()
    }

    /**
     * TMDB's `/similar` list for a title: the recommendation blend's fill-only
     * tier.
     *
     * Deliberately uncached: the blend asks for it only when its four other
     * tiers could not fill the row, which is rare, and TMDB's similarity list
     * rotates the same way its recommendations do - a cached copy would be a
     * stale answer to the one question the blend asks it. A failure (no key,
     * offline, an API error) reads as "no fill", never as an error surface.
     */
    suspend fun getSimilar(
        tmdbId: Int,
        type: String,
        // Page 2+ is for the screensaver's pool widening (spec 2026-11-30, F5);
        // the recommendation blend still asks for page 1 alone.
        page: Int = 1
    ): TmdbRecommendations? {
        if (apiKey.isBlank() || tmdbId <= 0 || page < 1) return null
        return runCatchingCancellable {
            if (normalizeType(type) == "series") {
                api.getTvSimilar(tmdbId, apiKey, page)
            } else {
                api.getMovieSimilar(tmdbId, apiKey, page)
            }
        }.getOrNull()
    }

    suspend fun getKBCollectionItems(collectionId: Int): List<TmdbCollectionPart>? {
        if (apiKey.isBlank()) return null
        return runCatchingCancellable {
            getCollection(collectionId)?.parts
        }.getOrNull()
    }

    /**
     * Per-title watch providers for one region (F1).
     *
     * Uses the dedicated `/{movie|tv}/{id}/watch/providers` endpoint, never the
     * Detail append: the appended block is all countries, and the toggle-off
     * path must cost zero provider requests. The all-countries blob is trimmed
     * to the chosen country before it is returned or cached.
     *
     * Region: the caller's (default: device locale country, fallback US). If
     * that country has no providers, the US entry is used and the returned
     * [WatchProviders.region] names US - the row's attribution follows it.
     *
     * Cache: 7 days positive / 24 hours empty, memory + disk. While TMDB's read
     * bucket is parked, a stale cached answer is served if present, else null.
     * A failed/empty answer returns null (the UI paints no row).
     */
    suspend fun watchProviders(
        mediaType: String,
        tmdbId: Int,
        region: String = selectedRegion()
    ): WatchProviders? {
        if (!AppPreferences.getWatchProvidersEnabled(appContext)) {
            WatchProvidersTelemetry.noteOff()
            return null
        }
        if (tmdbId <= 0 || apiKey.isBlank()) return null
        val normalized = normalizeType(mediaType)
        val requested = normalizeWatchRegion(region)
        val key = "$normalized:$tmdbId:$requested"
        val diskKey = "providers:$key"
        val now = System.currentTimeMillis()
        val parked = tmdbReadParked(now)
        var stale: WatchProviders? = null

        watchProvidersCache[key]?.let { (cachedAt, cached) ->
            val empty = cached.isEmpty()
            if (isWatchProvidersCacheFresh(cachedAt, now, empty, parked)) {
                WatchProvidersTelemetry.noteResult(cached, cached = true)
                return cached.takeIf { it.hasProviders() }
            }
            stale = cached
        }

        val diskRow = runCatchingCancellable { tmdbJsonCacheDao.getByKey(diskKey) }
            .getOrNull()
        if (diskRow != null) {
            val parsed = parseJsonOffMain(watchProvidersJsonAdapter, diskRow.json)
            if (parsed != null) {
                val empty = parsed.isEmpty()
                if (isWatchProvidersCacheFresh(diskRow.updatedAt, now, empty, parked)) {
                    if (watchProvidersCache.size >= watchProvidersCacheMaxEntries) {
                        evictOldest(watchProvidersCache, { it.first }, watchProvidersCacheMaxEntries / 2)
                    }
                    watchProvidersCache[key] = now to parsed
                    WatchProvidersTelemetry.noteResult(parsed, cached = true)
                    return parsed.takeIf { it.hasProviders() }
                }
                if (stale == null) stale = parsed
            }
        }

        if (parked) {
            val fallback = stale
            if (fallback != null && fallback.hasProviders()) {
                WatchProvidersTelemetry.noteResult(fallback, cached = true)
                return fallback
            }
            WatchProvidersTelemetry.noteNone(requested)
            return null
        }

        val answer = runCatchingCancellable {
            if (normalized == "series") {
                api.getTvWatchProviders(tmdbId, apiKey)
            } else {
                api.getMovieWatchProviders(tmdbId, apiKey)
            }
        }
        val response = answer.getOrNull()
        if (response == null) {
            val rateLimited = tmdbReadParked() ||
                (answer.exceptionOrNull() as? HttpException)?.code() == 429
            val fallback = stale
            if (rateLimited && fallback != null && fallback.hasProviders()) {
                WatchProvidersTelemetry.noteResult(fallback, cached = true)
                return fallback
            }
            WatchProvidersTelemetry.noteNone(requested)
            return null
        }

        val trimmed = trimWatchProviders(response, requested)
        if (watchProvidersCache.size >= watchProvidersCacheMaxEntries) {
            evictOldest(watchProvidersCache, { it.first }, watchProvidersCacheMaxEntries / 2)
        }
        watchProvidersCache[key] = now to trimmed
        cacheJson(diskKey, serializeOffMain(watchProvidersJsonAdapter, trimmed), now)
        WatchProvidersTelemetry.noteResult(trimmed, cached = false)
        return trimmed.takeIf { it.hasProviders() }
    }

    /**
     * One page of user reviews for a title via the standalone paginated
     * endpoint. The detail payload only bundles page 1; the Detail screen
     * uses this to pull in pages 2..N (bounded by totalPages from the
     * response) for review-heavy titles. Returns the full page object so
     * callers can read totalPages; fails soft (null) — reviews are
     * supplementary.
     */
    suspend fun getReviews(
        tmdbId: Int,
        type: String,
        page: Int,
        language: String? = null
    ): TmdbReviews? {
        if (apiKey.isBlank() || page < 1) return null
        val normalized = normalizeType(type)
        // A1: every page sends an explicit review language. Auto/English send
        // en-US; explicit non-English sends the app language (G2 fallback
        // callers still pass en-US explicitly).
        val lang = language?.trim()?.takeIf { it.isNotBlank() }
            ?: TmdbLanguage.reviewLanguage()
        val langTag = lang.lowercase(Locale.ROOT).replace('-', '_')
        // Versioned key: rows cached before the explicit language parameter
        // (keyed on metadata cacheTag and no language sent) never match.
        val key = "reviews_v2:$tmdbId:$normalized:$page:$langTag"
        val now = System.currentTimeMillis()
        reviewsCache[key]?.let { (cachedAt, cached) ->
            if (now - cachedAt < reviewsCacheTtlMs) return cached
        }
        // Disk cache so a reopen after a restart does not refetch every page.
        val diskKey = key
        val diskCached = runCatchingCancellable { tmdbJsonCacheDao.getByKey(diskKey) }.getOrNull()
        if (diskCached != null && now - diskCached.updatedAt < reviewsCacheDiskTtlMs) {
            val parsed = parseJsonOffMain(reviewsJsonAdapter, diskCached.json)
            if (parsed != null) {
                reviewsCache[key] = now to parsed
                pruneMemoryCaches()
                return parsed
            }
        }
        val result = runCatchingCancellable {
            // A1/G2: every page sends the explicit resolved language - app
            // language normally, en-US for English/Auto and the labelled
            // English fallback.
            if (normalized == "series") {
                api.getTvReviews(tmdbId, apiKey, page, lang)
            } else {
                api.getMovieReviews(tmdbId, apiKey, page, lang)
            }
        }.getOrNull()
        // A miss is not cached: Detail probes page 2 to discover the page
        // count, and a null there must not pin \"no reviews\" for the session.
        if (result != null) {
            pruneMemoryCaches()
            reviewsCache[key] = now to result
            cacheJson(diskKey, serializeOffMain(reviewsJsonAdapter, result), now)
        }
        return result
    }

    /**
     * One title's videos, for a caller that only needs to answer "is there a
     * trailer, and which one".
     *
     * Deliberately uncached and deliberately light: this exists for the browse
     * long-press menu, where one press is one call. The resolve that follows is
     * cached in [com.kennyb1201.kbstream.data.youtube.TrailerPlayerLauncher], and
     * a speculative pre-fetch when the menu opens was rejected - that would cost
     * a network call per long-press for a row most presses never take.
     *
     * The endpoint is chosen by the same normalizer every other TMDB call keys
     * on, so every series spelling the app has to understand ("tv", "show",
     * "anime", "anime.series") reaches the tv endpoint and everything else
     * reaches the movie one - the same split `isSeriesType` makes for the menu
     * labels, without the data layer importing a UI file.
     *
     * Empty on any failure (no key, offline, TMDB error): the caller answers
     * with its "no trailer" outcome, which is the same thing it does for a title
     * that genuinely has none.
     */
    suspend fun videosFor(tmdbId: Int, type: String?): List<TmdbVideo> {
        if (apiKey.isBlank()) return emptyList()
        return runCatchingCancellable {
            if (normalizeType(type.orEmpty()) == "series") {
                api.getTvVideos(tmdbId, apiKey).results
            } else {
                api.getMovieVideos(tmdbId, apiKey).results
            }
        }.getOrElse {
            Log.w("TmdbRepository", "videos lookup failed for tmdbId=$tmdbId type=$type", it)
            emptyList()
        }
    }

    // Season posters, the TMDB half of the resolution (see
    // data/fanart/FanartArtRepository.seasonPoster): fanart's seasonposter is
    // asked first, and this is what a show with no allowed fanart season art
    // answers. The season images endpoint is language-filtered and client-
    // checked, and the memo key includes the language partition so a profile
    // language switch re-picks immediately.
    private val seasonPosterMemo = ConcurrentHashMap<String, Pair<Long, String?>>()

    /**
     * The season's own allowed poster URL, or null when TMDB holds none.
     *
     * One `/tv/{id}/season/{n}/images` request, memoised for the session
     * (12h) with the profile language in the key. A failed call is UNANSWERED
     * and not memoised; an answered none is memoised. The season header then
     * draws no poster when null, which is what it did before this existed.
     */
    suspend fun seasonPosterPath(tvId: Int?, season: Int?): String? =
        seasonPosterAnswer(tvId, season).url

    /**
     * The same lookup as [seasonPosterPath], with "this season has no poster"
     * told apart from "the call did not answer" (spec 2026-11-14, F2).
     *
     * The Detail page's season poster may only be CLEARED on a NONE answer: a
     * call that failed (offline, a 5xx) has to leave the poster it already had,
     * which is exactly the erasure Kenny's scroll-back report was made of.
     */
    suspend fun seasonPosterAnswer(tvId: Int?, season: Int?): ArtAnswer {
        val id = tvId?.takeIf { it > 0 } ?: return ArtAnswer(null, ArtSourceAnswer.NO_KEY)
        val number = season?.takeIf { it >= 0 } ?: return ArtAnswer(null, ArtSourceAnswer.NO_KEY)
        if (apiKey.isBlank()) return ArtAnswer(null, ArtSourceAnswer.NO_KEY)

        val key = seasonPosterMemoKey(id, number, TmdbLanguage.cacheTag())
        seasonPosterMemo[key]?.let { (at, url) ->
            if (System.currentTimeMillis() - at < SEASON_POSTER_TTL_MS) {
                return if (url.isNullOrBlank()) {
                    ArtAnswer(null, ArtSourceAnswer.NONE)
                } else {
                    ArtAnswer("$POSTER_BASE$url", ArtSourceAnswer.FOUND)
                }
            }
            seasonPosterMemo.remove(key)
        }

        val fetched = runCatchingCancellable {
            bestSeasonPosterPath(
                api.getSeasonImages(id, number, apiKey).posters,
                TmdbLanguage.currentLanguageTag()
            )
        }
        if (fetched.isFailure) return ArtAnswer(null, ArtSourceAnswer.UNANSWERED)
        val path = fetched.getOrNull()

        // An answered none (including an empty allowed list) is remembered;
        // a failed call is not remembered at all, so the next open tries again.
        seasonPosterMemo[key] = System.currentTimeMillis() to path
        return if (path.isNullOrBlank()) {
            ArtAnswer(null, ArtSourceAnswer.NONE)
        } else {
            ArtAnswer("$POSTER_BASE$path", ArtSourceAnswer.FOUND)
        }
    }

    private val SEASON_POSTER_TTL_MS = 12L * 60L * 60L * 1000L

    suspend fun getSeasonEpisodes(
        tvId: Int,
        season: Int,
        imdbId: String,
        /**
         * Which leg is asking, for the `seasonLegs=` diagnostic (spec
         * 2026-12-08, F3). Defaulted so existing callers keep working; the Home
         * legs name themselves so a paste can attribute the volume.
         */
        leg: String = "ui"
    ): List<ResolvedEpisode> =
        getSeasonEpisodesAnswer(tvId, season, imdbId, leg).episodes

    /**
     * The same read as [getSeasonEpisodes], with the empty-answer shape kept
     * typed for the Detail delivery gate (CW empty-listing fix, Batch A2).
     */
    suspend fun getSeasonEpisodesAnswer(
        tvId: Int,
        season: Int,
        imdbId: String,
        leg: String = "ui",
        /** Explicit retry/order arrival: re-ask a season inside its negative window. */
        forceRefresh: Boolean = false
    ): SeasonEpisodesAnswer {
        // The coalescing key is the cache key (root + scheme included), not
        // just tvId:season:imdbId: two route ids resolving to the same show
        // must share one read, and two different shows must never share one.
        val streamRootId = streamRootIdFor(imdbId, tvId, "series")
        val coalesceKey =
            "$tvId:$season:$streamRootId:${episodeSchemeTag(streamRootId, tvId)}"
        val lock = seasonLoadLocks.getOrPut(coalesceKey) { Mutex() }
        return lock.withLock {
            if (forceRefresh) {
                loadSeasonEpisodes(tvId, season, imdbId, leg, forceRefresh = true)
            } else {
                loadSeasonEpisodes(tvId, season, imdbId, leg)
            }
        }
    }

    private suspend fun loadSeasonEpisodes(
        tvId: Int,
        season: Int,
        imdbId: String,
        leg: String,
        forceRefresh: Boolean = false
    ): SeasonEpisodesAnswer {
        if (apiKey.isBlank()) {
            throw IllegalStateException("TMDB API key is missing")
        }

        // The id every episode id in the list is rooted in, which is NOT
        // necessarily [imdbId]: this is the one place the series side of the app
        // turns a show plus a season into the ids the add-ons are asked for, so
        // resolving it here is what keeps every entry point (the season
        // browser, Continue Watching, Up Next, random episodes, the players' own
        // next-episode walk) on the same id. See [streamRootIdFor].
        val streamRootId = streamRootIdFor(imdbId, tvId, "series")

        // Continue-watching resolution scans many seasons per show (and does so
        // once per history/Simkl row), so cache each (show, season) lookup in
        // memory with a TTL instead of hitting TMDB every time.
        //
        // The show's detected episode scheme is PART of the key, because it is
        // part of every stream id in the list: keyed without it, a season
        // cached before the scheme was detected would keep naming the file the
        // old mapping chose - for up to a week, on disk - and the detail screen
        // would hand the player a file that does not hold the episode (see
        // EpisodeScheme). A scheme change is a new key, so the next lookup
        // rebuilds the list instead of aging out the old one. The resolved root
        // is part of the key for the same reason: it is in every id in the list,
        // and a season cached while the route id was all the app had must not
        // outlive the first successful lookup.
        val key = "$tvId:$season:$streamRootId:${episodeSchemeTag(streamRootId, tvId)}"
        val now = System.currentTimeMillis()
        // F1.2 (spec 2026-11-30): a parked bucket serves the season it already
        // has, however old - Continue Watching's walk must not lose every season
        // for the length of a park - and one it does not have answers an empty
        // list, which is this leg's "no answer" shape.
        val parked = tmdbReadParked(now)

        // The show's chosen alternate order, read once per call. It is a local
        // store read (memory-cached after the first) and it is deliberately NOT
        // part of the cache key: the caches below hold TMDB identity only, and
        // the display numbers are applied on the way out by
        // [seasonWithOrderNumbers], so switching the order never serves a list
        // that was numbered under the previous one.
        val orderCatalogue = TvdbOrderStore.catalogue(
            appContext,
            // Keyed on the RESOLVED root, the same key the add-on request is
            // translated under: a route id of `tmdb:<n>` and the `tt...` root it
            // resolves to must read the same show's choice.
            EpisodeSchemeStore.stableShowId(streamRootId, tvId)
        )
        pruneMemoryCaches()
        val cached = seasonEpisodesCache[key]

        // Neither cache may serve an empty list as an answer: see
        // [seasonEpisodesAreAnAnswer]. A cached failure is skipped, not
        // returned, so the lookup below runs and the real list replaces it.
        // A fully aired season cannot change, so its cached copy is served past
        // the TTL too (spec 2026-12-08, F3): the 12h re-ask of a season TMDB has
        // long finished was one of the 5,645 season calls in the paste.
        val cachedIsFinal = cached != null && seasonFullyAired(cached.second, now)
        if (cached != null && (parked || cachedIsFinal || now - cached.first < seasonEpisodesCacheTtlMs)) {
            var named = cached.second.namedEpisodesOnly()
            if (seasonEpisodesAreAnAnswer(named)) {
                // A hit re-stamps, exactly as the detail and rail caches do
                // (spec 2026-11-15, rail/season F2). [evictOldest] drops the
                // lowest stamp, so with insert-only stamps this cache evicted
                // by AGE OF FIRST FETCH: the show the viewer opens every
                // evening went first, while a show looked at once a week ago
                // and never again stayed. The cap does not move - the same 200
                // entries, chosen by when they were last READ.
                //
                // Not re-stamped when the list is not an answer: a cached
                // failure is skipped and re-fetched, and keeping it young would
                // be protecting the entry that is wrong.
                seasonEpisodesCache[key] = now to cached.second
                seasonMemoryHits.incrementAndGet()
                countSeasonLeg(leg, fetched = false)
                named = withCachedTvdbFill(named, season, streamRootId, tvId)
                return SeasonEpisodesAnswer(
                    seasonWithOrderNumbers(named, season, orderCatalogue),
                    SeasonEpisodesShape.ANSWERED
                )
            }
        }

        // Disk cache so the season scans also survive restarts.
        val diskKey = "season:$key"
        val diskCached = runCatchingCancellable {
            tmdbJsonCacheDao.getByKey(diskKey)
        }.getOrNull()
        if (diskCached != null && (parked || now - diskCached.updatedAt < seasonEpisodesDiskTtlMs)) {
            val parsed = parseJsonOffMain(seasonEpisodesJsonAdapter, diskCached.json)
            val parsedNamed = parsed?.namedEpisodesOnly()
            if (parsedNamed != null && seasonEpisodesAreAnAnswer(parsedNamed)) {
                var named = parsedNamed
                seasonEpisodesCache[key] = now to named
                seasonDiskHits.incrementAndGet()
                countSeasonLeg(leg, fetched = false)
                named = withCachedTvdbFill(named, season, streamRootId, tvId)
                return SeasonEpisodesAnswer(
                    seasonWithOrderNumbers(named, season, orderCatalogue),
                    SeasonEpisodesShape.ANSWERED
                )
            }
        }

        // Parked, and neither cache could answer: do not ask. The park is
        // sampled at the moment of the answer, not at the start of the call:
        // a park that expired while the request waited must not keep returning
        // READ_PARKED against a fresh clock.
        if (parked) {
            val publishNow = System.currentTimeMillis()
            val parkedRemaining = tmdbReadParkRemainingMs(publishNow)
            if (parkedRemaining > 0L) {
                return SeasonEpisodesAnswer(
                    emptyList(),
                    SeasonEpisodesShape.READ_PARKED,
                    retryAfterMs = parkedRemaining
                )
            }
        }

        // A season another leg just failed or found empty is not asked again
        // inside the negative window (spec 2026-12-08, F3): one build would
        // otherwise pay for the same hopeless lookup once per walk. An explicit
        // retry / order arrival bypasses this window so a transient failure can
        // recover before the 90s expiry.
        if (forceRefresh) {
            seasonNegative.remove(key)
        } else {
            val negativeAt = seasonNegative[key]
            if (negativeAt != null) {
                val negativeNow = System.currentTimeMillis()
                if (seasonNegativeStillHeld(negativeAt, negativeNow)) {
                    return SeasonEpisodesAnswer(
                        emptyList(),
                        SeasonEpisodesShape.NEGATIVE_CACHE,
                        retryAfterMs = (SEASON_NEGATIVE_TTL_MS - (negativeNow - negativeAt))
                            .coerceAtLeast(1L)
                    )
                }
                seasonNegative.remove(key, negativeAt)
            }
        }

        countSeasonLeg(leg, fetched = true)
        val seasonDetail = try {
            fetchSeasonDetailOnce(key, tvId, season)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            // Cancellation is not a failed lookup: it must never negative-stamp
            // the season and turn a cancelled request into a 90s empty answer.
            throw cancelled
        } catch (e: Throwable) {
            // Failed, not empty: remembered for the same short window so a
            // retry storm cannot grow out of one bad answer (spec 2026-12-08).
            currentCoroutineContext().ensureActive()
            seasonNegative[key] = System.currentTimeMillis()
            throw e
        }

        // TMDB files a "- Specials" row numbered 0 inside a regular
        // season from time to time. It is not an episode the season browser
        // can show: it has no name and no still, so it rendered as a blank
        // card reading EPISODE 0 (see EpisodeNumbering).
        var episodes = seasonDetail.episodes
            .filter { ep -> namedEpisodeNumber(ep.episodeNumber) != null }
            .map { ep ->
            ResolvedEpisode(
                // FILE numbering, not TMDB's: on a show whose files hold two
                // segments each, this is the file that HOLDS the episode (see
                // EpisodeScheme), which is what the addons resolve and what
                // the watch-history row is filed under. The episode number
                // itself stays TMDB's, on the field below.
                streamId = fileEpisodeStreamId(
                    context = appContext,
                    rootId = streamRootId,
                    tmdbId = tvId,
                    season = season,
                    tmdbEpisode = ep.episodeNumber
                ),
                episodeNumber = ep.episodeNumber,
                name = ep.name,
                overview = ep.overview,
                thumbnail = ep.stillPath?.let {
                    "https://image.tmdb.org/t/p/w780$it"
                },
                runtimeMinutes = ep.runtime,
                airDate = ep.airDate,
                voteAverage = ep.voteAverage,
                voteCount = ep.voteCount,
                episodeType = ep.episodeType?.trim()?.takeIf { it.isNotBlank() },
                guestCast = ep.normalizedEpisodeGuestStars(),
                episodeCrew = ep.normalizedEpisodeCrew(),
                panelCrew = ep.normalizedEpisodePanelCrew()
            )
        }

        // An empty list is a question, not an answer: remembering it is what
        // kept a transient failure on screen for a week.
        if (seasonEpisodesAreAnAnswer(episodes)) {
            seasonEpisodesCache[key] = now to episodes
            // F3.3 (smoothness round 2): a completed fetch caches even if the
            // collecting cycle was restarted while the write was pending.
            withContext(NonCancellable) {
                cacheJson(diskKey, serializeOffMain(seasonEpisodesJsonAdapter, episodes), now)
            }
        } else {
            // An empty answer is still a MISS, as [seasonEpisodesAreAnAnswer]
            // says - it is never cached - but it is not re-asked inside the
            // negative window (spec 2026-12-08, F3). A cancelled collector
            // must not stamp that window on its way out.
            currentCoroutineContext().ensureActive()
            seasonNegative[key] = System.currentTimeMillis()
        }
        // F2 cached TVDB gap-fill applies on the way out, so CW/Upcoming date
        // decisions see a known date without a TVDB request from this path.
        episodes = withCachedTvdbFill(episodes, season, streamRootId, tvId)
        return SeasonEpisodesAnswer(
            seasonWithOrderNumbers(episodes, season, orderCatalogue),
            if (episodes.isEmpty()) {
                SeasonEpisodesShape.ZERO_NAMED
            } else {
                SeasonEpisodesShape.ANSWERED
            }
        )
    }

    /** Cached-only TVDB gap-fill (F2); a no-op when no TVDB episode cache exists. */
    private fun withCachedTvdbFill(
        episodes: List<ResolvedEpisode>,
        season: Int,
        streamRootId: String,
        tvId: Int
    ): List<ResolvedEpisode> = TvdbEpisodeGapRepository.fillFromCache(
        appContext,
        EpisodeSchemeStore.stableShowId(streamRootId, tvId),
        season,
        episodes
    )

    /**
     * One season payload per cache key, shared by concurrent callers.
     *
     * The caller has already missed memory and disk, so this is the only place
     * a duplicate network request can still be removed. A waiter receives the
     * same response and runs its own (cheap) mapping/cache write; only the
     * request is shared.
     */
    private suspend fun fetchSeasonDetailOnce(
        key: String,
        tvId: Int,
        season: Int
    ): TmdbSeasonDetail {
        seasonDetailInFlight[key]?.let { pending -> return pending.await() }

        val deferred = CompletableDeferred<TmdbSeasonDetail>()
        seasonDetailInFlight.putIfAbsent(key, deferred)?.let { pending ->
            return pending.await()
        }
        seasonFetches.incrementAndGet()
        return try {
            val detail = api.getSeasonDetail(tvId, season, apiKey)
            deferred.complete(detail)
            detail
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            deferred.completeExceptionally(cancelled)
            throw cancelled
        } catch (failure: Throwable) {
            deferred.completeExceptionally(failure)
            throw failure
        } finally {
            seasonDetailInFlight.remove(key, deferred)
        }
    }

    /**
     * [episodes] with the show's chosen-order numbers stamped on, for display.
     *
     * Applied on every read path rather than stored, so the cached lists keep
     * TMDB identity only and a catalogue rebuilt for a new order is picked up by
     * the very next read instead of aging out (see [TvdbOrderStore]).
     */
    private fun seasonWithOrderNumbers(
        episodes: List<ResolvedEpisode>,
        season: Int,
        catalogue: TvdbCatalogue?
    ): List<ResolvedEpisode> = episodes.withOrderNumbers(catalogue, season)

    /**
     * The show's detected episode scheme as a cache-key part: `1:1` when there
     * is none, `sp2` / `fe3` otherwise (see [EpisodeSchemeStore.encode]).
     */
    private fun episodeSchemeTag(imdbId: String, tvId: Int): String {
        val stable = EpisodeSchemeStore.stableShowId(imdbId, tvId) ?: return "1:1"
        return EpisodeSchemeStore.get(appContext, stable).encode() ?: "1:1"
    }

    suspend fun getDetailByTmdbId(
        tmdbId: Int,
        type: String,
        /** See [fetchEnrichedMetaCached]'s parameter of the same name. */
        forceRefresh: Boolean = false
    ): TmdbDetail? =
        (lookupDetailByTmdbId(tmdbId, type, forceRefresh) as? TmdbDetailLookup.Found)?.detail

    /**
     * Hero row-lag fix (spec 2026-12-18, Batch A): cache-first projection.
     *
     * One entry point for TMDB-id and bare-numeric hero ids. It reads the full
     * detail memory cache, a complete slim seed, the bounded projection cache,
     * disk detail, disk projection, and coalesced in-flight fetches before it
     * reaches the network. A parked bucket makes no network call. Network and
     * disk answers write only the bounded hero-projection cache, never the full
     * detail cache, so Detail is not poisoned with partial data.
     */
    suspend fun getHeroProjectionByTmdbId(
        tmdbId: Int,
        type: String,
        onSource: ((String) -> Unit)? = null
    ): TmdbDetail? {
        if (apiKey.isBlank() || tmdbId <= 0) return null
        val normalized = normalizeType(type)
        val append = if (normalized == "series") TmdbAppend.TV_HERO else TmdbAppend.MOVIE_HERO
        val key = canonicalDetailCacheKey(type, "tmdb:$tmdbId")
        val now = System.currentTimeMillis()
        pruneMemoryCaches()
        val parked = tmdbReadParked(now)

        val answer = resolveHeroProjection(
            fullMemory = {
                detailCache[key]
                    ?.takeIf {
                        it.completeness == DetailCompleteness.FULL &&
                            (parked || now - it.first < detailCacheTtlMs)
                    }
                    ?.second
            },
            slimSeed = {
                railDetailCache[key]
                    ?.takeIf { parked || now - it.first < detailCacheTtlMs }
                    ?.second
                    ?: slimSeedCache[key]
                        ?.takeIf { parked || now - it.first < detailCacheTtlMs }
                        ?.second
            },
            projectionMemory = {
                heroProjectionCache[key]
                    ?.takeIf { parked || now - it.first < detailCacheTtlMs }
                    ?.second
            },
            diskDetail = {
                val row = runCatchingCancellable {
                    tmdbJsonCacheDao.getByKey(detailDiskKey(key))
                }.getOrNull()
                if (row != null && (parked || now - row.updatedAt < detailCacheDiskTtlMs)) {
                    parseDetailJson(row.json)?.takeIf {
                        detailDiskRowFresh(it, now - row.updatedAt, parked)
                    }
                } else {
                    null
                }
            },
            diskProjection = {
                val row = runCatchingCancellable {
                    tmdbJsonCacheDao.getByKey(heroProjectionDiskKey(key))
                }.getOrNull()
                if (row != null && (parked || now - row.updatedAt < detailCacheDiskTtlMs)) {
                    parseDetailJson(row.json)?.takeIf {
                        detailDiskRowFresh(it, now - row.updatedAt, parked)
                    }
                } else {
                    null
                }
            },
            joinFullInFlight = {
                detailFetchInFlight[key]?.let { pending ->
                    TmdbLegMeter.recordJoin("heroProjection")
                    (pending.await() as? TmdbDetailLookup.Found)?.detail
                } ?: run {
                    val fullKey = "$key|full"
                    val canonical = canonicalDetailInFlight[fullKey]
                    if (canonical != null) {
                        TmdbLegMeter.recordJoin("heroProjection")
                        val joined = awaitCanonicalDetailJoin(
                            map = canonicalDetailInFlight,
                            key = fullKey,
                            pending = canonical,
                            kind = "heroProjection"
                        )
                        if (!canonical.isCompleted) {
                            null
                        } else {
                            joined ?: enrichedFetchInFlight[fullKey]?.let { pending ->
                                TmdbLegMeter.recordJoin("heroProjection")
                                pending.await()
                            }
                        }
                    } else {
                        enrichedFetchInFlight[fullKey]?.let { pending ->
                            TmdbLegMeter.recordJoin("heroProjection")
                            pending.await()
                        }
                    }
                }
            },
            joinSlimInFlight = {
                val slimKey = "$key|slim"
                val canonical = canonicalDetailInFlight[slimKey]
                if (canonical != null) {
                    TmdbLegMeter.recordJoin("heroProjection")
                    val joined = awaitCanonicalDetailJoin(
                        map = canonicalDetailInFlight,
                        key = slimKey,
                        pending = canonical,
                        kind = "heroProjection"
                    )
                    if (!canonical.isCompleted) {
                        null
                    } else {
                        joined ?: enrichedFetchInFlight[slimKey]?.let { pending ->
                            TmdbLegMeter.recordJoin("heroProjection")
                            pending.await()
                        }
                    }
                } else {
                    enrichedFetchInFlight[slimKey]?.let { pending ->
                        TmdbLegMeter.recordJoin("heroProjection")
                        pending.await()
                    }
                }
            },
            parked = parked,
            network = {
                fetchHeroProjectionNetwork(tmdbId, normalized, append)
            }
        )

        answer.detail?.let { detail ->
            TmdbHeroArtworkRepository.seedFromDetail(normalized, tmdbId, detail.images)
            if (
                answer.source == HERO_PROJECTION_SOURCE_DISK ||
                answer.source == HERO_PROJECTION_SOURCE_NETWORK ||
                answer.source == HERO_PROJECTION_SOURCE_PROJECTION
            ) {
                val projection = detail.heroProjection()
                heroProjectionCache[key] = CachedDetail(
                    now,
                    projection,
                    DetailCompleteness.HERO
                )
                pruneMemoryCaches()
                if (answer.source == HERO_PROJECTION_SOURCE_NETWORK) {
                    cacheJson(
                        heroProjectionDiskKey(key),
                        serializeDetailJson(projection),
                        now
                    )
                }
            }
        }
        onSource?.invoke(answer.source)
        return answer.detail
    }

    /**
     * The only network call reachable from [getHeroProjectionByTmdbId]: a
     * true-miss leg, behind the TMDB read gate (the call factory also refuses
     * a parked request). Its answer is filed only as a hero projection.
     */
    private suspend fun fetchHeroProjectionNetwork(
        tmdbId: Int,
        normalizedType: String,
        append: String
    ): TmdbDetail? {
        if (tmdbReadParked()) return null
        return runCatchingCancellable {
            if (normalizedType == "series") {
                api.getTv(tmdbId, apiKey, append)
            } else {
                api.getMovie(tmdbId, apiKey, append)
            }
        }.getOrNull()
    }

    /**
     * [getDetailByTmdbId], with the MISS KIND kept (see [TmdbDetailLookup]).
     *
     * Same caches, same in-flight sharing, same "a miss is not cached" rule -
     * the only difference is that a 404 comes back as
     * [TmdbDetailLookup.NotFound] instead of null, so a caller that writes what
     * it decides (Continue Watching dropping a zombie card) can tell "this id
     * does not exist" from "we could not ask". Every other failure is
     * [TmdbDetailLookup.Transient].
     */
    suspend fun lookupDetailByTmdbId(
        tmdbId: Int,
        type: String,
        /**
         * Skip the caches for this call and ask TMDB again (see
         * [fetchEnrichedMetaCached]). The answer is written back under this
         * same key, so a later cached read sees it.
         */
        forceRefresh: Boolean = false,
        /**
         * Where the answer came from - `"mem"`, `"disk"`, `"shared"` or
         * `"net"` - for a caller that has to say why it was slow (spec
         * 2026-11-26, CW load F5b). Diagnostic only: no cache rule reads it,
         * and a null callback costs one branch.
         */
        onSource: ((String) -> Unit)? = null,
        /** Wraps only the network leg; see [fetchEnrichedMetaCached]. */
        networkGate: LookupNetworkGate? = null
    ): TmdbDetailLookup {
        if (apiKey.isBlank()) return TmdbDetailLookup.Transient

        val key = canonicalDetailCacheKey(type, "tmdb:$tmdbId")
        val now = System.currentTimeMillis()
        pruneMemoryCaches()
        // F1.2/F1.3 (spec 2026-11-30): a parked bucket answers from its caches
        // however old they are, and a FORCED read answers from them too.
        val parked = tmdbReadParked(now)

        // In-memory TTL cache (fast path for the current session). A full
        // lookup bypasses a non-FULL entry unless TMDB is parked; a parked
        // answer keeps the entry's tag so it is never mistaken for FULL.
        if (!forceRefresh || parked) {
            val cached = detailCache[key]
            if (cached != null &&
                (parked || now - cached.first < detailCacheTtlMs) &&
                cachedDetailUsableFor(full = true, completeness = cached.completeness, parked = parked)
            ) {
                cached.second?.let { detail ->
                    onSource?.invoke("mem")
                    return TmdbDetailLookup.Found(detail, cached.completeness)
                }
            }
        }

        // Disk cache so resolved metadata survives restarts. A forced call skips
        // the read entirely - the row is one it has decided not to trust.
        val diskKey = detailDiskKey(key)
        val diskCached = if (forceRefresh && !parked) {
            null
        } else {
            runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(diskKey)
            }.getOrNull()
        }
        if (diskCached != null && (parked || now - diskCached.updatedAt < detailCacheDiskTtlMs)) {
            val parsed = parseDetailJson(diskCached.json)
            if (parsed != null && detailDiskRowFresh(parsed, now - diskCached.updatedAt, parked)) {
                detailCache[key] = CachedDetail(now, parsed, DetailCompleteness.FULL)
                onSource?.invoke("disk")
                return TmdbDetailLookup.Found(parsed, DetailCompleteness.FULL)
            }
        }
        // A parked full lookup may still paint a cached projection, labelled
        // RAIL/HERO, without spending network to upgrade it (Batch A4).
        if (parked) {
            val legacyMemory = detailCache[key]
                ?.takeIf {
                    it.second != null && (parked || now - it.first < detailCacheTtlMs)
                }
                ?.let { it.second!! to it.completeness }
            val railFallback = railDetailCache[key]
                ?.takeIf { parked || now - it.first < detailCacheTtlMs }
                ?.second
                ?.let { it to DetailCompleteness.RAIL }
            val heroFallback = heroProjectionCache[key]
                ?.takeIf { parked || now - it.first < detailCacheTtlMs }
                ?.second
                ?.let { it to DetailCompleteness.HERO }
            val fallback = legacyMemory ?: railFallback ?: heroFallback
            if (fallback != null) {
                onSource?.invoke("mem")
                return TmdbDetailLookup.Found(fallback.first, fallback.second)
            }
            val railRow = runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(railDetailKey(key))
            }.getOrNull()
            if (railRow != null && (parked || now - railRow.updatedAt < detailCacheDiskTtlMs)) {
                val parsed = parseDetailJson(railRow.json)
                if (parsed != null && detailDiskRowFresh(parsed, now - railRow.updatedAt, parked)) {
                    railDetailCache[key] = CachedDetail(
                        now,
                        parsed,
                        DetailCompleteness.RAIL
                    )
                    onSource?.invoke("disk")
                    return TmdbDetailLookup.Found(parsed, DetailCompleteness.RAIL)
                }
            }
            return TmdbDetailLookup.Transient
        }

        // B1: another path (enriched / detail-by-imdb) may already be fetching
        // this same canonical identity. Join it; the key is type-scoped so a
        // movie and a series sharing a numeric id never collide.
        val canonicalKey = "$key|full"
        canonicalDetailInFlight[canonicalKey]?.let { pending ->
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("detailTmdb")
            val shared = awaitCanonicalDetailJoin(
                map = canonicalDetailInFlight,
                key = canonicalKey,
                pending = pending,
                kind = "detailTmdb"
            )
            return shared?.let { detail -> TmdbDetailLookup.Found(detail) }
                ?: TmdbDetailLookup.Transient
        }

        // Another caller is already fetching this key: share its result instead
        // of firing a duplicate request. putIfAbsent closes the window between
        // the check and the registration, so two callers that both missed the
        // cache cannot both start a fetch.
        detailFetchInFlight[key]?.let { pending ->
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("detailTmdb")
            return pending.await()
        }

        val deferred = CompletableDeferred<TmdbDetailLookup>()
        detailFetchInFlight.putIfAbsent(key, deferred)?.let { pending ->
            onSource?.invoke("shared")
            return pending.await()
        }
        val canonicalDeferred = CompletableDeferred<TmdbDetail?>()
        canonicalDetailInFlight.putIfAbsent(canonicalKey, canonicalDeferred)?.let { pending ->
            detailFetchInFlight.remove(key, deferred)
            val shared = awaitCanonicalDetailJoin(
                map = canonicalDetailInFlight,
                key = canonicalKey,
                pending = pending,
                kind = "detailTmdb"
            )
            val sharedLookup = shared?.let { detail -> TmdbDetailLookup.Found(detail) }
                ?: TmdbDetailLookup.Transient
            deferred.complete(sharedLookup)
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("detailTmdb")
            return sharedLookup
        }

        onSource?.invoke("net")
        try {
            val result =
                try {
                    val fetch: suspend () -> TmdbDetailLookup = {
                        runCatchingCancellable {
                            if (normalizeType(type) == "series") {
                                api.getTv(tmdbId, apiKey)
                            } else {
                                api.getMovie(tmdbId, apiKey)
                            }
                        }.fold(
                            onSuccess = { detail -> TmdbDetailLookup.Found(detail) },
                            onFailure = { error ->
                                if (isDefinitiveMiss(error)) {
                                    TmdbDetailLookup.NotFound
                                } else {
                                    TmdbDetailLookup.Transient
                                }
                            }
                        )
                    }
                    if (networkGate != null) {
                        networkGate(fetch) ?: TmdbDetailLookup.Transient
                    } else {
                        fetch()
                    }
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                }

            // A MISS is deliberately not cached, here exactly as in
            // fetchEnrichedMetaCached above: one transient failure (500 / 429 /
            // timeout) used to pin a null in the 12h memory cache, after which every
            // caller - Detail, Home, the watched-state preload - was told this title
            // has no metadata, with no way to retry inside the TTL. Only the disk
            // write was guarded; the memory map was not. The same rule now covers
            // the miss KIND: a cached NotFound would keep a card dropped after the
            // id was fixed, so only a record is stored.
            val detail = (result as? TmdbDetailLookup.Found)?.detail
            if (detail != null) {
                detailCache[key] = CachedDetail(now, detail, DetailCompleteness.FULL)
                TmdbHeroArtworkRepository.seedFromDetail(normalizeType(type), tmdbId, detail.images)
                slimSeedCache.remove(key)
                cacheJson(diskKey, serializeDetailJson(detail), now)
            }
            // Complete before dropping the in-flight marker, so a caller that
            // arrives between the two sees the cache and never double-fetches.
            deferred.complete(result)
            canonicalDeferred.complete(detail)
            return result
        } finally {
            // Batch B: every exit completes and removes the entry. Joiners get
            // Transient, never a cancellation or a permanently dead entry.
            if (!deferred.isCompleted) deferred.complete(TmdbDetailLookup.Transient)
            if (!canonicalDeferred.isCompleted) canonicalDeferred.complete(null)
            detailFetchInFlight.remove(key)
            canonicalDetailInFlight.remove(canonicalKey, canonicalDeferred)
        }
    }

    /**
     * The detail behind an IMDb id, with the MISS KIND kept.
     *
     * [fetchEnrichedMetaCached] answers a `tt...` id through TMDB's
     * `/find/{external_id}` endpoint, but it collapses every outcome into a
     * null: the add-on's own 404, a timeout and an empty result all look the
     * same. A caller that has to DECIDE something - Continue Watching dropping
     * a card whose row names no title - cannot decide on that, so this keeps the
     * verdict (see [TmdbDetailLookup]).
     *
     * The cache rule is the same one both existing lookups follow: a real answer
     * is remembered (memory + disk, and it answers [fetchEnrichedMetaCached]
     * too, because the key shape is that function's own), a miss never is.
     */
    suspend fun lookupDetailByImdbId(
        imdbId: String,
        type: String,
        /** See [fetchEnrichedMetaCached]'s parameter of the same name. */
        forceRefresh: Boolean = false,
        /** See [lookupDetailByTmdbId]'s parameter of the same name. */
        onSource: ((String) -> Unit)? = null
    ): TmdbDetailLookup =
        lookupDetailByExternalId(imdbId, "imdb_id", type, forceRefresh, onSource)

    /**
     * [lookupDetailByImdbId] for any external source TMDB's `/find` accepts
     * (`imdb_id`, `tvdb_id`).
     *
     * A 404 from `/find` is [TmdbDetailLookup.NotFound] - TMDB answered, and the
     * answer was "no title". An EMPTY result is the same fact: `/find` does not
     * 404 for an unknown external id, it answers with empty buckets, so those
     * are flattened into the same verdict. Anything else (IO, timeout, 429, 5xx,
     * an unparseable body, no API key) is [TmdbDetailLookup.Transient]: we could
     * not ask, which is not a verdict about the id.
     *
     * A result in the WRONG bucket is not a miss: `/find` holds the id, the
     * caller's type is what is wrong (a series request for an id that sits in
     * `movie_results`). The detail is then fetched by that id whichever bucket it
     * was in, which is exactly what [findAndFetchDetail] does with a fallback
     * name and without one it does not need.
     */
    suspend fun lookupDetailByExternalId(
        externalId: String,
        externalSource: String,
        type: String,
        /**
         * Skip the caches for this call and ask TMDB again (see
         * [fetchEnrichedMetaCached]).
         *
         * It has to exist on THIS path separately from the TMDB-id one: the two
         * file under different keys (`series:tt123` here, `series:tmdb:456`
         * there), and neither reads the other's - so a fresh detail fetched by
         * TMDB id does not answer an `tt`-filed read, and the write-back has to
         * land under the key the caller's own later read will use.
         */
        forceRefresh: Boolean = false,
        /** See [lookupDetailByTmdbId]'s parameter of the same name. */
        onSource: ((String) -> Unit)? = null
    ): TmdbDetailLookup {
        val id = externalId.trim().substringBefore(':').trim()
        if (id.isBlank()) return TmdbDetailLookup.Unresolvable
        if (apiKey.isBlank()) return TmdbDetailLookup.Transient

        val normalizedType = normalizeType(type)
        // The same key [fetchEnrichedMetaCached] files this id under, so a
        // detail this lookup resolves serves every later caller for free.
        val key = canonicalDetailCacheKey(type, id)
        val now = System.currentTimeMillis()
        pruneMemoryCaches()
        // F1.2/F1.3 (spec 2026-11-30): a parked bucket answers from its caches
        // however old they are, and a FORCED read answers from them too - the
        // `tt...` path is Continue Watching's, and a parked CW walk must still
        // resolve the cards it already resolved.
        val parked = tmdbReadParked(now)

        if (!forceRefresh || parked) {
            detailCache[key]?.let { entry ->
                val detail = entry.second
                if (detail != null && (parked || now - entry.first < detailCacheTtlMs)) {
                    onSource?.invoke("mem")
                    return TmdbDetailLookup.Found(detail, entry.completeness)
                }
            }
            railDetailCache[key]?.let { entry ->
                val detail = entry.second
                if (detail != null && (parked || now - entry.first < detailCacheTtlMs)) {
                    onSource?.invoke("mem")
                    return TmdbDetailLookup.Found(detail, entry.completeness)
                }
            }
        }

        // A forced call skips the disk reads too: a row it must not trust is a
        // row not worth the query.
        val diskKey = detailDiskKey(key)
        val diskCached = if (forceRefresh && !parked) {
            null
        } else {
            runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(diskKey)
            }.getOrNull()
        }
        if (diskCached != null && (parked || now - diskCached.updatedAt < detailCacheDiskTtlMs)) {
            val parsed = parseDetailJson(diskCached.json)
            if (parsed != null && detailDiskRowFresh(parsed, now - diskCached.updatedAt, parked)) {
                detailCache[key] = CachedDetail(now, parsed, DetailCompleteness.FULL)
                onSource?.invoke("disk")
                return TmdbDetailLookup.Found(parsed, DetailCompleteness.FULL)
            }
        }
        val railKey = railDetailKey(key)
        val railDiskCached = if (forceRefresh && !parked) {
            null
        } else {
            runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(railKey)
            }.getOrNull()
        }
        if (railDiskCached != null && (parked || now - railDiskCached.updatedAt < detailCacheDiskTtlMs)) {
            val parsed = parseDetailJson(railDiskCached.json)
            if (parsed != null && detailDiskRowFresh(parsed, now - railDiskCached.updatedAt, parked)) {
                // Batch A3: a rail disk row files into the rail cache only.
                // It must never enter detailCache, or a full caller would be
                // answered by a projection without keywords/cast/videos.
                railDetailCache[key] = CachedDetail(now, parsed, DetailCompleteness.RAIL)
                onSource?.invoke("disk")
                return TmdbDetailLookup.Found(parsed, DetailCompleteness.RAIL)
            }
        }

        // F5h (spec 2026-11-27): share one in-flight fetch for this id, exactly
        // as [lookupDetailByTmdbId] does for its key.
        //
        // This path had no such sharing, and it is the one Continue Watching's
        // `tt...` rows take - two sequential round-trips (`/find`, then the
        // detail) per miss. Two callers for one id each paid both, and on a cold
        // TV the same titles were being fetched by the rail's own lookups at the
        // same time (6419: `detailSrc=... net:984`, `slowStep=detail:5670ms`,
        // six of nine rows timed out). One fetch now answers every caller of the
        // key, and a shared answer is reported as `shared` - the label the row
        // summary counts as a cache hit.
        val canonicalBase =
            canonicalFetchBaseKey(
                if (externalSource == "tvdb_id") "tvdb:$id" else id,
                normalizedType
            )
        val canonicalKey = "$canonicalBase|full"
        canonicalDetailInFlight[canonicalKey]?.let { pending ->
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("detailExternal")
            val shared = awaitCanonicalDetailJoin(
                map = canonicalDetailInFlight,
                key = canonicalKey,
                pending = pending,
                kind = "detailExternal"
            )
            return shared?.let { detail -> TmdbDetailLookup.Found(detail) }
                ?: TmdbDetailLookup.Transient
        }
        detailFetchInFlight[key]?.let { pending ->
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("detailExternal")
            return pending.await()
        }

        val deferred = CompletableDeferred<TmdbDetailLookup>()
        detailFetchInFlight.putIfAbsent(key, deferred)?.let { pending ->
            onSource?.invoke("shared")
            return pending.await()
        }
        val canonicalDeferred = CompletableDeferred<TmdbDetail?>()
        canonicalDetailInFlight.putIfAbsent(canonicalKey, canonicalDeferred)?.let { pending ->
            detailFetchInFlight.remove(key, deferred)
            val shared = awaitCanonicalDetailJoin(
                map = canonicalDetailInFlight,
                key = canonicalKey,
                pending = pending,
                kind = "detailExternal"
            )
            val sharedLookup = shared?.let { detail -> TmdbDetailLookup.Found(detail) }
                ?: TmdbDetailLookup.Transient
            deferred.complete(sharedLookup)
            onSource?.invoke("shared")
            TmdbLegMeter.recordJoin("detailExternal")
            return sharedLookup
        }

        onSource?.invoke("net")
        try {
            val result =
                try {
                    fetchDetailByExternalId(id, externalSource, normalizedType)
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                }

            val detail = (result as? TmdbDetailLookup.Found)?.detail
            if (detail != null) {
                detailCache[key] = CachedDetail(now, detail, DetailCompleteness.FULL)
                railDetailCache[key] = CachedDetail(
                    now,
                    detail.railProjection(),
                    DetailCompleteness.RAIL
                )
                slimSeedCache.remove(key)
                cacheJson(diskKey, serializeDetailJson(detail), now)
            }
            // Complete before dropping the in-flight marker, so a caller that
            // arrives between the two sees the cache and never double-fetches.
            deferred.complete(result)
            canonicalDeferred.complete(detail)
            return result
        } finally {
            // Batch B: every exit completes and removes the entry. Joiners get
            // Transient, never a cancellation or a permanently dead entry.
            if (!deferred.isCompleted) deferred.complete(TmdbDetailLookup.Transient)
            if (!canonicalDeferred.isCompleted) canonicalDeferred.complete(null)
            detailFetchInFlight.remove(key)
            canonicalDetailInFlight.remove(canonicalKey, canonicalDeferred)
        }
    }

    /**
     * The two round-trips behind one external id: TMDB's `/find`, then the detail
     * for the id it names (spec 2026-11-27, CW load F5h).
     *
     * Split out so the caller owns the in-flight registration around it - the
     * sharing must span both requests, not only the detail one.
     */
    private suspend fun fetchDetailByExternalId(
        id: String,
        externalSource: String,
        normalizedType: String
    ): TmdbDetailLookup {
        TmdbLegMeter.recordFindCaller("detailExternal")
        val found =
            try {
                api.find(id, apiKey, externalSource)
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                return if (isDefinitiveMiss(error)) {
                    TmdbDetailLookup.NotFound
                } else {
                    TmdbDetailLookup.Transient
                }
            }

        if (found.tvResults.isEmpty() && found.movieResults.isEmpty()) {
            return TmdbDetailLookup.NotFound
        }

        val ordered =
            if (normalizedType == "movie") {
                found.movieResults + found.tvResults
            } else {
                found.tvResults + found.movieResults
            }
        val tmdbId = ordered.firstOrNull()?.id ?: return TmdbDetailLookup.NotFound

        // The id exists and is the right title, but its detail did not load: that
        // is us, not the id, so the card keeps (Transient).
        val detail = fetchTmdbDetail(api, apiKey, tmdbId, normalizedType)
            ?: return TmdbDetailLookup.Transient

        return TmdbDetailLookup.Found(detail)
    }

    /**
     * The verdict for a card's raw parent/navigation id, whichever flavor it is.
     *
     * Continue Watching rows and tracker sessions do not agree on one id shape:
     * `tmdb:<n>` (with an optional `:<season>:<episode>` tail), `tt...`, a
     * `tvdb:<id>`, or a bare number all reach the rail, and an add-on's own key
     * can reach it too. This is the single place that says which lookup each
     * shape takes, so no builder can quietly skip the verdict for one of them -
     * which is exactly how the first cut of the zombie fix left the `tt` and
     * unknown shapes undroppable.
     *
     * A shape none of them names is [TmdbDetailLookup.Unresolvable], not null:
     * the caller needs to know that no lookup will ever resolve this row, and
     * that is a droppable fact of the same kind as a 404.
     */
    /** Memory-only cached detail peek for synchronous CW snapshot validation. */
    internal fun peekCachedDetail(rawId: String, type: String): TmdbDetail? {
        val trimmed = rawId.trim()
        if (trimmed.isBlank()) return null
        val key = canonicalDetailCacheKey(type, trimmed)
        val now = System.currentTimeMillis()
        val parked = tmdbReadParked(now)
        detailCache[key]?.let { entry ->
            val detail = entry.second
            if (detail != null && (parked || now - entry.first < detailCacheTtlMs)) {
                return detail
            }
        }
        railDetailCache[key]?.let { entry ->
            val detail = entry.second
            if (detail != null && (parked || now - entry.first < detailCacheTtlMs)) {
                return detail
            }
        }
        return null
    }

    suspend fun lookupDetailForRawId(
        rawId: String,
        type: String,
        /**
         * Ask TMDB again for this id, whichever flavor it is (see
         * [fetchEnrichedMetaCached]). Threaded through the SAME branch the
         * caller's ordinary read takes, so the fresh answer is filed under the
         * key that read will use.
         */
        forceRefresh: Boolean = false,
        /** See [lookupDetailByTmdbId]'s parameter of the same name. */
        onSource: ((String) -> Unit)? = null
    ): TmdbDetailLookup {
        val trimmed = rawId.trim()
        if (trimmed.isBlank()) return TmdbDetailLookup.Unresolvable

        val lower = trimmed.lowercase()
        return when {
            lower.startsWith("tmdb:") || trimmed.all(Char::isDigit) -> {
                val tmdbId = trimmed
                    .substringAfter(':', trimmed)
                    .substringBefore(':')
                    .trim()
                    .toIntOrNull()
                    ?: return TmdbDetailLookup.Unresolvable
                lookupDetailByTmdbId(tmdbId, type, forceRefresh, onSource)
            }

            lower.startsWith("tt") ->
                lookupDetailByImdbId(trimmed.substringBefore(':'), type, forceRefresh, onSource)

            lower.startsWith("tvdb:") -> {
                val tvdbId = trimmed.substringAfter(':').substringBefore(':').trim()
                if (tvdbId.isBlank()) {
                    TmdbDetailLookup.Unresolvable
                } else {
                    // F3: TMDB /find first; when it has no twin, TVDB remote ids
                    // bridge to a TMDB id through the existing external-id path.
                    val direct = lookupDetailByExternalId(tvdbId, "tvdb_id", type, forceRefresh, onSource)
                    if (direct !is TmdbDetailLookup.NotFound) {
                        direct
                    } else {
                        val resolved = runCatchingCancellable {
                            TvdbIdResolver.resolveTvdbIdToTmdb(appContext, tvdbId, type)
                        }.getOrNull()?.takeIf { it > 0 }
                        if (resolved == null) {
                            direct
                        } else {
                            lookupDetailByTmdbId(resolved, type, forceRefresh, onSource)
                        }
                    }
                }
            }

            else -> TmdbDetailLookup.Unresolvable
        }
    }

    /**
     * The episodes one season holds, for the writer's identity check.
     *
     * [getSeasonEpisodes] is the app's season reader: it resolves a stream root,
     * maps every episode under it and keeps a long-lived cache of the list. This
     * answers a narrower question - "does this series have this season at all, and
     * which episodes are in it" - for a playback session whose episode root has no
     * TMDB twin, and it must never guess. So it is one plain request (the caller
     * bounds it), nothing is cached, and null means "we could not ask": no key, an
     * IO failure, a 404, a timeout. An empty list is a real answer - TMDB listing a
     * season with no episodes - and the caller decides what that is worth.
     */
    suspend fun lookupSeasonEpisodes(tvId: Int, season: Int): List<TmdbEpisode>? {
        if (apiKey.isBlank() || tvId <= 0 || season < 0) return null
        return runCatchingCancellable {
            api.getSeasonDetail(tvId, season, apiKey).episodes
        }.getOrNull()
    }

    /**
     * Whether [error] says the id does not exist, as opposed to "we could not
     * ask": the only verdict Continue Watching may act on.
     *
     * TMDB answers 404 for an id that names no title of the requested type, and
     * Retrofit surfaces that as an HttpException carrying the code. Anything
     * else - IO, timeout, 429 (real or the synthetic local-budget one), 5xx, a
     * parse failure - is a failure to ask, not an answer, and is checked by
     * walking the cause chain because HTTP layers wrap.
     */
    internal fun isDefinitiveMiss(error: Throwable): Boolean {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is retrofit2.HttpException) return cause.code() == 404
            cause = cause.cause
        }
        return false
    }

    /**
     * Cache-only variant of [getDetailByTmdbId]: memory + disk TTL caches, no
     * network. Used by the watched-state preload path, which runs for every
     * visible poster and must never issue a request per item. A miss returns
     * null, and the caller treats "unknown" the way it treats "not finished".
     */
    suspend fun cachedDetailByTmdbId(
        tmdbId: Int,
        type: String
    ): TmdbDetail? {
        val key = canonicalDetailCacheKey(type, "tmdb:$tmdbId")
        val now = System.currentTimeMillis()
        pruneMemoryCaches()

        val cached = detailCache[key]
        if (cached != null &&
            cached.completeness == DetailCompleteness.FULL &&
            now - cached.first < detailCacheTtlMs
        ) {
            return cached.second
        }

        val diskCached = runCatchingCancellable {
            tmdbJsonCacheDao.getByKey(detailDiskKey(key))
        }.getOrNull()
        if (diskCached != null && now - diskCached.updatedAt < detailCacheDiskTtlMs) {
            val parsed = parseDetailJson(diskCached.json)
            if (parsed != null && detailDiskRowFresh(parsed, now - diskCached.updatedAt, false)) {
                detailCache[key] = CachedDetail(now, parsed, DetailCompleteness.FULL)
                return parsed
            }
        }

        return null
    }

    suspend fun getByCompany(
        companyId: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> = getInitialCompanySections(companyId, onSection, onFailedRails)

    /**
     * Rail titles a genre / keyword / studio page loads, in display order —
     * the same six every one of those screens draws, which is also why they
     * share one list and one loader shape.
     */
    private val STANDARD_BROWSE_TITLES = listOf(
        "MOVIES · RECENT",
        "MOVIES · POPULAR",
        "MOVIES · TOP RATED",
        "SERIES · RECENT",
        "SERIES · POPULAR",
        "SERIES · TOP RATED"
    )

    // The six rail fetches used to run serially, making screen load time
    // the SUM of all round-trips. In parallel it is just the slowest one
    // (~6x faster wall clock). Sections keep the original render order and
    // a failed rail still drops out (listOfNotNull semantics kept).
    //
    // [onSection] is the screen watching the rails arrive as they are built
    // (see [streamBrowseSections]): rails reach it in display order and page 1
    // reaches it before the deepening, so the page draws its first rail
    // instead of waiting for its slowest.
    suspend fun getInitialGenreSections(
        genreId: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> = streamBrowseSections(STANDARD_BROWSE_TITLES, onSection, onFailedRails) { title, deepen ->
        getGenreRailPage(genreId, title, 1, deepen)
    }

    // Same parallelization as getInitialGenreSections.
    suspend fun getInitialKeywordSections(
        keywordId: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> = streamBrowseSections(STANDARD_BROWSE_TITLES, onSection, onFailedRails) { title, deepen ->
        getKeywordRailPage(keywordId, title, 1, deepen)
    }

    // Same parallelization as getInitialGenreSections.
    /**
     * A network's rails: its series, plus its movies when the browse entry
     * also carries the brand's TMDB company id ([companyId]) — network
     * discover is TV-only, so the movie rails go through company discover
     * (see [TmdbRailPages.networkPage]). Series stay first: they are what a
     * network page is for, and the movie rails are the bonus.
     */
    suspend fun getInitialNetworkSections(
        networkId: Int,
        companyId: Int? = null,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> = streamBrowseSections(
        TmdbRailPages.networkRailTitles(companyId),
        onSection,
        onFailedRails
    ) { title, deepen ->
        getNetworkRailPage(networkId, title, 1, companyId, deepen)
    }

    // Same parallelization as getInitialGenreSections.
    suspend fun getInitialCompanySections(
        companyId: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> = streamBrowseSections(STANDARD_BROWSE_TITLES, onSection, onFailedRails) { title, deepen ->
        getCompanyRailPage(companyId, title, 1, deepen)
    }

    // ------------------------------------------------------------------
    // Genre chip rails: compose a genre filter with whatever dimension a
    // discover screen already uses (provider, company, network, keyword,
    // or decade). Uses discoverKB so the genre ANDs with the base filter,
    // instead of adding new API endpoints per screen.
    // ------------------------------------------------------------------

    /**
     * Cached canonical union of TMDB movie + TV genre lists (Drilldowns B2:
     * paired movie/TV spellings collapse to one canonical chip id).
     */
    @Volatile
    private var browseGenreCache: List<TmdbGenre>? = null

    /** Localized genre-list cache, partitioned by explicit App language tag. */
    private val localizedBrowseGenreCache =
        ConcurrentHashMap<String, List<TmdbGenre>>()

    /**
     * Localized Browse genre names for an explicit App language. Returns null
     * when either TMDB genre-list leg fails, or when no explicit non-English
     * language is active, so callers keep the curated English literals as the
     * fallback instead of rendering blank chips. Results are cached per
     * language tag, so switching language never serves another language's
     * names.
     */
    suspend fun getLocalizedBrowseGenres(languageTag: String): List<TmdbGenre>? {
        val tag = languageTag.trim().lowercase()
        if (tag.isEmpty() || tag == "en") return null
        localizedBrowseGenreCache[tag]?.let { return it }
        val movie = runCatchingCancellable {
            api.getMovieGenreList(apiKey, language = tag).genres
        }.getOrNull()
        val tv = runCatchingCancellable {
            api.getTvGenreList(apiKey, language = tag).genres
        }.getOrNull()
        if (movie == null || tv == null) {
            Log.w(
                "TMDB_REPO",
                "localized browse genres ($tag): movie=${movie?.size ?: -1} " +
                    "tv=${tv?.size ?: -1}; keeping English fallback"
            )
            return null
        }
        val merged = mergeBrowseGenres(movie, tv)
        if (merged.isNotEmpty()) localizedBrowseGenreCache[tag] = merged
        return merged.ifEmpty { null }
    }

    suspend fun getBrowseGenres(): List<TmdbGenre> {
        browseGenreCache?.let { return it }
        // Each leg is checked on its OWN, and only a complete pair is cached.
        // Collapsing a failure to an empty list and caching the union meant one
        // transient movie-side failure left the Browse screens' movie genres
        // missing until the process died - the cache has no TTL and no key.
        val movie = runCatchingCancellable { api.getMovieGenreList(apiKey).genres }.getOrNull()
        val tv = runCatchingCancellable { api.getTvGenreList(apiKey).genres }.getOrNull()
        if (movie == null || tv == null) {
            Log.w(
                "TMDB_REPO",
                "browse genres: movie=${movie?.size ?: -1} tv=${tv?.size ?: -1}; " +
                    "not caching a partial answer"
            )
            return mergeBrowseGenres(movie.orEmpty(), tv.orEmpty())
        }
        val merged = mergeBrowseGenres(movie, tv)
        if (merged.isNotEmpty()) browseGenreCache = merged
        return merged
    }

    /**
     * Batch B (spec 2026-12-18): resolve a title's genre names into clickable
     * TMDB genre chips. Uses the cached union when present; when TMDB reads are
     * parked and the union is not cached it returns unresolved honest chips
     * with zero network spend.
     */
    suspend fun resolveDetailGenres(
        detailGenres: List<TmdbGenre>,
        metaGenres: List<String>
    ): DetailGenreResolution {
        DetailGenreResolver.positiveTags(detailGenres)?.let { tags ->
            return DetailGenreResolution(tags, "tmdb")
        }
        val input = DetailGenreResolver.inputs(detailGenres, metaGenres)
        if (input.names.isEmpty()) return DetailGenreResolution(emptyList(), "none")
        val vocabulary = browseGenreCache
            ?: if (tmdbReadParked()) {
                emptyList()
            } else {
                runCatchingCancellable { getBrowseGenres() }.getOrNull().orEmpty()
            }
        return DetailGenreResolution(
            DetailGenreResolver.resolveNames(
                input.names,
                canonicalGenreVocabulary(vocabulary)
            ),
            input.source
        )
    }

    /**
     * One page of one rail where a genre is ANDed onto the screen's base
     * dimension. Rail title parses exactly like the per-dimension rail
     * pages ("MOVIES · POPULAR", ...). A network base is TV-only; movie
     * rails against it return an empty page.
     */
    suspend fun getCrossGenreRailPage(
        base: CrossBase,
        genreId: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage {
        if (apiKey.isBlank()) return TagRailPage(emptyList(), false)

        val parts = title.split("\u00B7").map { it.trim() }
        val mediaType = when (parts.getOrNull(0)?.uppercase()) {
            "MOVIES" -> "movie"
            "SERIES" -> "tv"
            else -> return TagRailPage(emptyList(), false)
        }
        val isTv = mediaType == "tv"
        val mode = parts.getOrNull(1)?.uppercase()
        val sortBy = when (mode) {
            "RECENT" -> if (isTv) "first_air_date.desc" else "primary_release_date.desc"
            "POPULAR" -> "popularity.desc"
            // TOP RATED means top RATED: real rating order behind the named
            // vote floor, not a duplicate of Popular (Drilldowns F5).
            "TOP RATED" -> "vote_average.desc"
            else -> return TagRailPage(emptyList(), false)
        }
        // RECENT means something different per media type (spec 2026-11-14,
        // F1/F2): movies need votes and a feature runtime, shows need neither.
        val voteFloor = when (mode) {
            "RECENT" -> recentVoteFloor(isTv)
            "POPULAR" -> minVoteCount
            else -> minTopRatedVoteCount(isTv)
        }
        // A network base is TV-only in TMDB's discover (a network id is not
        // a company id), so its MOVIES rails run through the brand's company
        // id when the screen has one. Without it they stay empty, exactly as
        // before — never another brand's catalog.
        val networkMovieCompanyId = when {
            base.kind != "network" || isTv -> null
            base.companyId != null -> base.companyId
            else -> return TagRailPage(emptyList(), false)
        }
        // Batch B: map the canonical selected genre to the id valid for this
        // rail's media type. A genre with no counterpart drops this rail
        // honestly (successful empty page, not a failed request).
        val withGenres = crossGenreWithGenres(base, genreId, isTv)
            ?: return TagRailPage(emptyList(), false)

        val filters = com.kennyb1201.kbstream.data.kb.KBFilters(
            voteCountGte = voteFloor,
            // Shorts out of the movie RECENT rails, and only there: the gate
            // answers null for TV, whose runtime is per episode.
            withRuntimeGte = if (mode == "RECENT") recentRuntimeGte(isTv) else null,
            // English-only catalogs while that switch is on (see
            // [browseLanguage]) — this is the cross-genre and decade rails
            // behind the Search browse chips.
            withOriginalLanguage = browseLanguage(),
            // A genre-base screen (Tag on a genre) ANDs the chip genre via
            // TMDB's comma OR semantics within the same filter field, each
            // side mapped to this media type's id space.
            withGenres = withGenres,
            releaseDateLte = today,
            withWatchProviders = if (base.kind == "provider") base.id.toString() else null,
            watchRegion = if (base.kind == "provider") selectedRegion() else null,
            withCompanies = when {
                // The chip's primary id widens to the brand's full union, or
                // picking a genre on the DC page would re-narrow to 9993 and
                // hide every live-action film the unfiltered rails now show.
                base.kind == "company" -> resolveCompanyUnion(base.id)
                networkMovieCompanyId != null -> networkMovieCompanyId.toString()
                else -> null
            },
            withNetworks = if (base.kind == "network" && isTv) base.id.toString() else null,
            withKeywords = if (base.kind == "keyword") base.id.toString() else null,
            // Decade + genre filters the whole decade, exactly like the
            // unfiltered decade rail. Sending the bare start year silently
            // narrowed every chip to one year (Drilldowns A2).
            year = if (base.kind == "decade") decadeYearRange(base.id) else null
        )

        val rail = deepenDiscover(
            mediaType = if (isTv) "tv" else "movie",
            sortBy = sortBy,
            filters = filters,
            page = page,
            deepen = deepen
        )

        val filtered =
            if (isDigitalFilterEnabled()) {
                filterByHomeAvailability(rail.items) { it.item.id to it.mediaType }
            } else {
                rail.items
            }
        return kidsFilterPage(
            TagRailPage(
                filtered,
                rail.hasMore,
                nextPage = rail.nextPage,
                failed = rail.failed,
                partial = rail.partial
            )
        )
    }

    /**
     * Initial rail set for a genre-filtered discover screen. Rail titles
     * (and therefore section keys) match the unfiltered screens so the
     * ViewModels' paging code works unchanged.
     */
    suspend fun getInitialCrossGenreSections(
        base: CrossBase,
        genreId: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> {
        val titles = when (base.kind) {
            "decade" -> DECADE_RAIL_TITLES
            // Same rail set when a genre chip is active — the genre filter
            // must not silently drop the page's movie rails.
            "network" -> TmdbRailPages.networkRailTitles(base.companyId)
            else -> SERVICE_RAIL_TITLES
        }
        return streamBrowseSections(titles, onSection, onFailedRails) { title, deepen ->
            getCrossGenreRailPage(base, genreId, title, 1, deepen)
        }
    }

    /**
     * True when the Home digital-release filter is enabled in Settings.
     */
    fun isDigitalFilterEnabled(): Boolean =
        AppPreferences.getHomeRailHideUpcoming(appContext)

    /**
     * The `with_original_language` value every browse/discover rail should
     * filter with: Auto/English returns "en" while the browse-language switch
     * is on (the default), an explicit App language returns its code, and the
     * value is null when the switch is off.
     *
     * Deliberately not applied to free-text search — a search for a title by
     * name must still find it whatever its original language. This gates the
     * discover surfaces only: the Search browse chips (Genre / Keyword /
     * Service / Network / Studio / Decade) and the rails they open.
     */
    internal fun browseLanguage(): String? = AppLanguage.browseFilter(appContext)

    /**
     * App-wide availability filter (Hide Unreleased Titles). Given items keyed by
     * TMDB id + media type, drops:
     *
     *  - a MOVIE the shared TMDB cache says is not available at home yet (the
     *    theatrical-only window, an unreleased lifecycle status, or only future
     *    release dates);
     *  - a SERIES whose first episode has not aired yet
     *    ([TmdbDetail.isSeriesReleased]).
     *
     * Series used to be exempt here and in the id-keyed twin, which was the 2026-11-17
     * billboard rule (a show is episodically available once it has started) and
     * also let a show that had never started through. Kenny's 2026-12-07 report
     * - the Harry Potter series on the billboard six weeks before its premiere -
     * supersedes that half of the rule.
     *
     * Unknown types, unknown verdicts and id lookup failures keep the item: the
     * filter only hides what it can positively tell. Movies are still decided by
     * [TmdbDetail.isAvailableAtHome] alone and series by [TmdbDetail.isSeriesReleased]
     * alone - the two questions are different (a home release does not exist for
     * a show) and folding them together would change movie semantics.
     *
     * Verdicts reuse fetchEnrichedMetaCached (12h memory / 30d disk), throttled by
     * a semaphore, and are answered from [HomeAvailabilityVerdict] when a previous
     * row already knows the title - so a rebuild does not re-derive a show whose
     * verdict is on disk.
     */
    suspend fun <T> filterByHomeAvailability(
        items: List<T>,
        /**
         * Which queue this pass waits in (2026-12-07).
         *
         * The default is the catalogue's gate, which is what the rails, the
         * keyword legs and every rebuild of Home use. A caller whose latency is
         * on screen while it runs passes its own, so it cannot inherit that
         * backlog - see [searchAvailabilitySemaphore], and
         * [pinnedAvailabilitySemaphore] for the first leg that needed this.
         *
         * Same reads, same verdicts, same rule: only the queue differs.
         */
        permits: Semaphore = availabilitySemaphore,
        key: (T) -> Pair<Int, String>
    ): List<T> {

        if (items.isEmpty()) return items

        val today = LocalDate.now()

        // B6: one batched IN read per chunk populates the memo for every verdict
        // this rail already has on disk, instead of one Room read per item.
        preloadHomeAvailabilityVerdicts(
            items.mapNotNull { item ->
                val (tmdbId, mediaType) = key(item)
                val normalized = availabilityType(mediaType) ?: return@mapNotNull null
                if (tmdbId <= 0) null else normalized to "tmdb:$tmdbId"
            },
            today
        )

        return coroutineScope {

            items.map { item ->

                async {

                    val (tmdbId, mediaType) = key(item)

                    // Normalized once per item (2026-12-07): "movie" stays a
                    // movie, "series"/"tv"/"show" are a series, and anything
                    // else is a type this rule has no verdict for - kept without
                    // a lookup, as every unknown is.
                    val normalized = availabilityType(mediaType) ?: return@async item

                    // No id, no question: a row that carries a placeholder id
                    // cannot be asked about, and answering it would file the
                    // whole sentinel under one shared verdict row.
                    if (tmdbId <= 0) return@async item

                    val verdictId = "tmdb:$tmdbId"

                    // An answer a previous surface (or the id-keyed pass, which
                    // shares this type-scoped key space) already reached. Old
                    // series must not be re-fetched on every rebuild once a
                    // verdict exists, and the rail paths rebuild constantly.
                    knownHomeAvailabilityVerdict(normalized, verdictId, today)?.let { known ->
                        return@async if (known) item else null
                    }

                    // B6: two rails asking about the same title share one
                    // derivation rather than each paying a permit and fetch.
                    val verdictMemoKey = "$normalized:$verdictId"
                    homeAvailabilityInFlight[verdictMemoKey]?.let { pending ->
                        TmdbLegMeter.recordJoin("verdict")
                        val shared = pending.await()
                        return@async when (shared) {
                            false -> null
                            else -> item
                        }
                    }
                    val verdictDeferred = CompletableDeferred<Boolean?>()
                    homeAvailabilityInFlight.putIfAbsent(verdictMemoKey, verdictDeferred)
                        ?.let { pending ->
                            TmdbLegMeter.recordJoin("verdict")
                            val shared = pending.await()
                            return@async when (shared) {
                                false -> null
                                else -> item
                            }
                        }

                    val detail = permits.withPermit {

                        runCatchingCancellable {

                            // The ACTUAL type, not "movie": a series asked as a
                            // movie is the very shape that hid the exemption.
                            fetchEnrichedMetaCached(
                                imdbId = verdictId,
                                type = normalized
                            )

                        }.getOrNull()
                    }

                    val verdict = when {
                        detail == null -> null
                        normalized == "movie" -> detail.isAvailableAtHome(today)
                        else -> detail.isSeriesReleased(today)
                    }

                    if (verdict != null) {
                        rememberHomeAvailabilityVerdict(normalized, verdictId, verdict)
                    }
                    verdictDeferred.complete(verdict)
                    homeAvailabilityInFlight.remove(verdictMemoKey, verdictDeferred)

                    when (verdict) {
                        false -> null
                        else -> item
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * The normalized media type this filter has a verdict for, or null.
     *
     * Reuses [normalizeMediaType] - the one spelling rule the whole repository
     * already keys its caches by - and then narrows it to the two types that have
     * an availability question. "anime" and any add-on-only type normalize to
     * something else and are kept: the filter may only hide what it can prove.
     */
    private fun availabilityType(raw: String?): String? =
        when (val normalized = normalizeMediaType(raw.orEmpty())) {
            "movie", "series" -> normalized
            else -> null
        }

    /**
     * The home-availability verdict this process has already reached, by id.
     *
     * The pass is one enriched-detail read per movie, and the same movie is on
     * several rows at once - "Top Movies Today" and a Trending catalog share
     * half a page routinely - and every rebuild of Home (a resume, an add-on
     * refresh) asks the whole set again. The 12:36 paste on 0.9.404 priced that
     * repetition: `catalogFilter=11595ms` plus `pinnedVerdicts=9798ms` behind a
     * build that was itself on screen in 239 ms, against `detailSrc disk:845` -
     * 845 reads of payloads the device already had.
     *
     * A verdict is a pure function of (that payload, today), so inside one
     * process it cannot change: an ANSWER is remembered and the next row - or
     * the next build - reads it instead of deriving it again. Only an answer is
     * remembered. A null is a read that failed, and filing that as "not
     * available" would hide a released title for the rest of the session on one
     * bad request.
     */
    private val homeAvailabilityVerdicts =
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * [filterByHomeAvailability] for rows that carry their own RAW id rather
     * than a TMDB id: an add-on catalog page, a KB folder row, an add-on search
     * hit. The id may be "tmdb:<n>", an IMDb "tt..." id, a bare TMDB id or
     * anything else [fetchEnrichedMeta] resolves; a row whose id cannot be
     * resolved is kept.
     *
     * This is the single implementation the non-discover surfaces share, so an
     * un-released movie is hidden the same way on the KB folder, in add-on
     * search and on a Home rail. Gated on the Settings switch here (unlike
     * [filterByHomeAvailability], whose callers check it) because these callers
     * are spread across the app.
     *
     * Series are asked about too (2026-12-07, F2). They used to return before
     * any lookup - "series always pass", written for returning shows - and an
     * unreleased one therefore reached the billboard. A series is now dropped by
     * the same two cheap gates (a year later than this one, with no fetch) and
     * then by [TmdbDetail.isSeriesReleased] through the same enriched-detail
     * cache, permits and yield as a movie. The fetch asks for the item's OWN
     * type: hard-coding "movie" here was only safe while series never reached it.
     */
    suspend fun <T> filterByHomeAvailabilityById(
        items: List<T>,
        id: (T) -> String,
        type: (T) -> String,
        // The year the ROW already carries, when it has one. Callers that do
        // not (KB folders, an add-on search page) keep the default and behave
        // exactly as before: no gate, one fetch per movie, same verdict.
        releasedYear: (T) -> Int? = { null },
        /**
         * This pass answers for the PINNED rows, whose result is persisted.
         * Their lookups get their own permits rather than queueing behind every
         * catalog row (see [pinnedAvailabilitySemaphore]).
         */
        pinnedLeg: Boolean = false,
        // How this pass stands aside while the viewer is moving, at an item
        // boundary. Only the rows that publish BEFORE their verdicts pass this
        // (see HomeViewModel.filterCatalogRowBehind): they are already on
        // screen, so their verdicts are invisible work competing with the
        // viewer's own frames. Defaults to "never stand aside" so the blocking
        // callers (KB folders, add-on search) keep their latency.
        //
        // A CALLBACK, not a boolean plus a sleep of this file's own (2026-12-10,
        // F3). The pass used to poll its caller every 60 ms for up to a second
        // and start the read anyway, so during a held glide it landed a read per
        // tick inside the frames; and because that wait was the pass's own, the
        // paste's `walkQuiet: yields` never counted it - a paste that showed a
        // walk beside this pass read `yields=0`, which the audit is told to call
        // a finding. Home supplies [yieldToWalk], which waits the walk out
        // through the one gate every other bulk pass asks, and counts it there.
        standAside: (suspend () -> Unit)? = null,
        /*
         * What this pass actually did, once it is done ([AvailabilityPassStats]).
         *
         * Home's behind-the-row pass records only its total, which cannot tell
         * a count problem from a queue problem from a slow read - and those
         * want opposite fixes. Optional and defaulted so the blocking callers
         * (KB folders, add-on search) compile and behave unchanged, and cheap
         * when supplied: a handful of counters, added once per item.
         */
        onStats: ((AvailabilityPassStats) -> Unit)? = null
    ): List<T> {

        if (items.isEmpty() || !isDigitalFilterEnabled()) return items

        val today = LocalDate.now()
        val distinctIds = items.mapNotNull { item ->
            val normalized = availabilityType(type(item)) ?: return@mapNotNull null
            "$normalized:${id(item).trim()}"
        }.distinct().size

        // B6: one IN query per chunk for the persisted verdicts this row can
        // name without resolving anything (tmdb:<n>, bare numeric, or raw).
        preloadHomeAvailabilityVerdicts(
            items.mapNotNull { item ->
                val normalized = availabilityType(type(item)) ?: return@mapNotNull null
                val raw = id(item).trim()
                if (raw.isEmpty()) return@mapNotNull null
                val immediate = when {
                    raw.startsWith("tmdb:", ignoreCase = true) -> raw
                    raw.all(Char::isDigit) -> "tmdb:$raw"
                    else -> raw
                }
                normalized to immediate
            },
            today
        )

        // The pass's split, counted where the decisions are made (see
        // [AvailabilityPassStats]). Atomics rather than locals because every
        // item runs on its own coroutine, and LongAdder for the summed time
        // because that is what it is for - a cold Home can add a few hundred
        // of them at once and the counters must not become the cost.
        val movies = AtomicInteger(0)
        // Series are examined by this pass too (2026-12-07), so they are counted
        // rather than left to read as "movies" in a paste.
        val series = AtomicInteger(0)
        val yearSkipped = AtomicInteger(0)
        val storeAnswered = AtomicInteger(0)
        val fetched = AtomicInteger(0)
        val netFetches = AtomicInteger(0)
        val fetchTotalMs = LongAdder()
        val fetchMaxMs = AtomicLong(0L)

        return coroutineScope {

            val kept = items.map { item ->

                async {

                    // "movie" stays a movie; "series"/"tv"/"show" are series;
                    // anything else is a type this rule has no verdict for and is
                    // kept without a lookup. Before 2026-12-07 everything but a
                    // movie returned here, which is how an unreleased series
                    // reached the billboard.
                    val normalized = availabilityType(type(item)) ?: return@async item
                    val isMovie = normalized == "movie"
                    if (isMovie) movies.incrementAndGet() else series.incrementAndGet()

                    // The year answers it for most of a Home screen (see
                    // [ReleaseAgeGate]): a title from an earlier calendar year is
                    // past the window this verdict is about, so the fetch could
                    // only confirm what the row implies. This is the single change
                    // that takes the verdict pass off the 400-plus detail fetches
                    // a cold Home used to pay - the deferral behind the row did
                    // not, it only moved them into the pinned batch's window.
                    val year = releasedYear(item)

                    // A row dated LATER than this year is the one year-gate answer
                    // a series may be dropped on: a show whose first air date is
                    // next year has not started. Deliberately not applied to
                    // movies (the existing verdict has the last word there), and
                    // it does not keep the current year - Harry Potter's Dec 25
                    // premiere is exactly that case, which is why a year-only
                    // gate is not enough to answer a series.
                    if (!isMovie && year != null && year > today.year) {
                        yearSkipped.incrementAndGet()
                        return@async null
                    }

                    if (ReleaseAgeGate.isDefinitelyReleased(year, today.year)) {
                        yearSkipped.incrementAndGet()
                        return@async item
                    }

                    // One show is on several rows, and each row asked again.
                    // Answered already in this process: no read, no sleep. An
                    // answer this process has not seen is then read from the
                    // cache instead of re-derived - same question, same day
                    // ([HomeAvailabilityVerdict]).
                    //
                    // KEYED BY THE RESOLVED TMDB ID (spec 2026-11-21). The raw
                    // row id is a property of the surface that asked - a pinned
                    // add-on row says `tt...`, a catalog row says `tmdb:...` -
                    // so keying by it made the same movie derive and pay twice
                    // and share nothing. [canonicalVerdictKey] maps the shapes
                    // that can be resolved cheaply; anything else still asks
                    // with its raw id, and the answer is filed under the id the
                    // payload resolved to below. Raw-id rows written by older
                    // builds are simply never read again.
                    // TYPE-SCOPED (2026-12-07, F3): TMDB's movie and TV ids are
                    // separate namespaces that collide numerically, so a movie
                    // verdict must never answer for a series with the same number.
                    // The type rides on the memo key and on the persisted row.
                    val verdictId =
                        canonicalVerdictKey(id(item), normalized) ?: id(item)

                    knownHomeAvailabilityVerdict(normalized, verdictId, today)?.let { known ->
                        storeAnswered.incrementAndGet()
                        return@async if (known) item else null
                    }

                    // B6: two rails asking about the same title share one
                    // derivation rather than each paying a permit and fetch.
                    val verdictMemoKey = "$normalized:$verdictId"
                    homeAvailabilityInFlight[verdictMemoKey]?.let { pending ->
                        TmdbLegMeter.recordJoin("verdict")
                        val shared = pending.await()
                        return@async when (shared) {
                            false -> null
                            else -> item
                        }
                    }
                    val verdictDeferred = CompletableDeferred<Boolean?>()
                    homeAvailabilityInFlight.putIfAbsent(verdictMemoKey, verdictDeferred)
                        ?.let { pending ->
                            TmdbLegMeter.recordJoin("verdict")
                            val shared = pending.await()
                            return@async when (shared) {
                                false -> null
                                else -> item
                            }
                        }

                    var verdict: Boolean? = null
                    try {
                    // Stand aside for the viewer's own frames.
                    //
                    // This pass is invisible work: its caller already published
                    // the row (see [standAside]), so the only thing it can
                    // buy the viewer is a title disappearing later. The 07:26
                    // paste on the 0.9.399 build measured what not yielding cost:
                    // `catalogFilter=14491ms` of one-per-movie detail reads at six
                    // permits, running under the first walk, beside
                    // `artLookup p95=1247ms` (the posters waiting behind it) and a
                    // walk at `p50=83ms`. Giving way does not make the pass
                    // cheaper - it makes the walk's frames, decodes and art get
                    // the disk and the CPU first, and the verdicts land a little
                    // later on rows that are already drawn.
                    // Wait the walk OUT, not one step of it (0.9.425).
                    //
                    // A single sleep per item is a token: the pass takes its
                    // permit and starts the read anyway, so at six permits a
                    // walking viewer gets a steady stream of disk and network
                    // reads landing inside the frames. The 0.9.425
                    // cold-launch paste priced that: `frame: home-walk
                    // p50=33ms` beside `image: decode duringFrame=380` of 589
                    // and a slowest decode of 2026 ms for a 640x360 read from
                    // the disk cache - a decode waiting on disk and CPU, not
                    // on the decoder. A verdict nobody can see for another
                    // second should not be buying that wait.
                    //
                    // Bounded, though, because a viewer who keeps walking must
                    // still get verdicts: the gate caps ONE stand-aside at
                    // WALK_QUIET_MAX_WAIT_MS and then the item goes, so a long
                    // walk slows the pass instead of starving it. Called inside
                    // the item coroutine and before the permit, so the pass
                    // STANDS STILL (all six workers waiting, no TMDB traffic)
                    // rather than queueing reads behind one wait.
                    standAside?.invoke()

                    val permits =
                        if (pinnedLeg) pinnedAvailabilitySemaphore else availabilitySemaphore
                    // Monotonic, not wall-clock: these durations are read as "is
                    // the pass waiting on the queue", and an NTP step mid-pass
                    // would report a negative read.
                    val fetchStartedAtMs = android.os.SystemClock.elapsedRealtime()
                    val detail = permits.withPermit {

                        runCatchingCancellable {

                            fetchEnrichedMetaCached(
                                imdbId = id(item),
                                // The item's own type. This was hard-coded to
                                // "movie" while series returned above it.
                                type = normalized,
                                // "net"/"shared" are the reads that cost a
                                // request; "mem"/"disk" are the detail cache
                                // answering under the permit. That difference
                                // is the whole reason the leg is counted
                                // separately from the call total.
                                onSource = { source ->
                                    if (source == "net" || source == "shared") {
                                        netFetches.incrementAndGet()
                                    }
                                }
                            )

                        }.getOrNull()
                    }
                    val fetchMs = android.os.SystemClock.elapsedRealtime() - fetchStartedAtMs
                    fetched.incrementAndGet()
                    fetchTotalMs.add(fetchMs)
                    fetchMaxMs.accumulateAndGet(fetchMs) { seen, next -> maxOf(seen, next) }
                    // Two questions, two rules: a movie is asked about its
                    // HOME release, a series only about whether it has started
                    // airing. Asking a show about digital/physical dates would
                    // have no answer to give (and `isAvailableAtHome` reads a
                    // show's status as released).
                    verdict = when {
                        detail == null -> null
                        isMovie -> detail.isAvailableAtHome(today)
                        else -> detail.isSeriesReleased(today)
                    }

                    if (verdict != null) {
                        // File the answer under the id the payload actually
                        // resolved to, so the next surface that asks with a
                        // different id flavor reads this row instead of paying
                        // for the same detail again. The pre-fetch key covers
                        // the shapes that need no request; this covers every
                        // other one (a `tvdb:` id, an add-on id, a `tt...` row
                        // whose resolution table the fetch just filled).
                        val resolvedId =
                            detail?.id
                                ?.takeIf { tmdbId -> tmdbId > 0 }
                                ?.let { tmdbId -> "tmdb:$tmdbId" }
                                ?: verdictId
                        if (resolvedId != verdictId) {
                            // The session memo answers the raw id too, so a
                            // later row for the same title in THIS build does
                            // not ask again. Deliberately not persisted: only
                            // the canonical row is shared across launches.
                            rememberVerdictInMemory("$normalized:$verdictId", verdict)
                        }
                        rememberHomeAvailabilityVerdict(normalized, resolvedId, verdict)
                    }
                    } finally {
                        verdictDeferred.complete(verdict)
                        homeAvailabilityInFlight.remove(verdictMemoKey, verdictDeferred)
                    }

                    when (verdict) {
                        false -> null
                        else -> item
                    }
                }
            }.awaitAll().filterNotNull()

            // Reported once, after every item: the caller records it against
            // its own leg label (see HomeViewModel.recordVerdictPassStats).
            onStats?.invoke(
                AvailabilityPassStats(
                    movies = movies.get(),
                    series = series.get(),
                    yearSkipped = yearSkipped.get(),
                    storeAnswered = storeAnswered.get(),
                    fetched = fetched.get(),
                    netFetches = netFetches.get(),
                    fetchTotalMs = fetchTotalMs.sum(),
                    fetchMaxMs = fetchMaxMs.get(),
                    items = items.size,
                    distinct = distinctIds
                )
            )

            kept
        }
    }

    /**
     * The row id a verdict should share across surfaces: the title's TMDB id,
     * whichever flavor the caller holds.
     *
     * `tmdb:<n>` and bare numeric ids already are one. A `tt...` id is mapped
     * through the resolution table every detail fetch uses ([resolveTmdbId]),
     * so the mapping is a cache read once any surface has resolved the title -
     * and a catalog row with `tmdb:<n>` then reads the same row a pinned `tt...`
     * row wrote. Null when the shape cannot be mapped without guessing; the
     * caller then asks with its raw id and files the answer under the resolved
     * id after the fetch.
     *
     * [type] is the NORMALIZED media type and is passed on to the resolution -
     * an IMDb id resolves to a movie or a TV id, and the two namespaces collide
     * numerically, so resolving a show as a movie files its verdict on a
     * different title (2026-12-07, F3). The returned key still carries only the
     * id; the type is added by [knownHomeAvailabilityVerdict] and
     * [rememberHomeAvailabilityVerdict], which own the key space.
     */
    private suspend fun canonicalVerdictKey(rawId: String, type: String): String? {
        val id = rawId.trim()
        if (id.isEmpty()) return null
        val numeric = if (id.startsWith("tmdb:", ignoreCase = true)) {
            id.substringAfter(':').trim().toIntOrNull()
        } else {
            id.toIntOrNull()
        }
        if (numeric != null) {
            return numeric.takeIf { it > 0 }?.let { "tmdb:$it" }
        }
        if (id.startsWith("tt", ignoreCase = true)) {
            // B3: check the verdict store before resolving - use only the
            // cached mapping here, never a network `/find` ahead of a stored
            // verdict. `fetchEnrichedMetaCached` does the `/find` when a
            // verdict truly has to be derived.
            return cachedTmdbId(id, type)
                ?.takeIf { tmdbId -> tmdbId > 0 }
                ?.let { tmdbId -> "tmdb:$tmdbId" }
        }
        return null
    }

    /**
     * The verdict for [key] on [today], from this process's memo and then from
     * the row the last session left ([HomeAvailabilityVerdict]).
     *
     * Null means the title has not been answered yet, which is the caller's
     * signal to read its payload - the only correct thing to do when no answer
     * exists. A read that fails leaves no row, so a transient TMDB failure is
     * never filed as "not available" (the reason only an ANSWER is persisted).
     *
     * Both the memo and the row are keyed by ([type], [key]) together
     * (2026-12-07, F3): TMDB's movie and TV ids are separate namespaces, so a
     * movie's answer must never decide whether series `tmdb:123` has started
     * airing, or the reverse.
     */
    private suspend fun knownHomeAvailabilityVerdict(
        type: String,
        key: String,
        today: LocalDate
    ): Boolean? {
        val memoKey = "$type:$key"
        homeAvailabilityVerdicts[memoKey]?.let { return it }

        val row = runCatchingCancellable {
            tmdbJsonCacheDao.getByKey(HomeAvailabilityVerdict.key(type, key))
        }.getOrNull()?.json ?: return null

        val known = HomeAvailabilityVerdict.decode(row, today.toEpochDay()) ?: return null
        rememberVerdictInMemory(memoKey, known)
        return known
    }

    /**
     * Remembers one answered verdict: in the memo, and in the cache.
     *
     * The memo keeps this process cheap and the row keeps the NEXT one cheap -
     * which is the case that mattered, because a Home rebuild (resume, add-on
     * refresh) threw the memo away and re-derived every answer from the payloads.
     */
    private suspend fun rememberHomeAvailabilityVerdict(
        type: String,
        key: String,
        available: Boolean
    ) {
        rememberVerdictInMemory("$type:$key", available)
        cacheJson(
            key = HomeAvailabilityVerdict.key(type, key),
            json = HomeAvailabilityVerdict.encode(LocalDate.now().toEpochDay(), available),
            now = System.currentTimeMillis()
        )
    }

    /**
     * The memo half, kept a memo rather than a cache: it is dropped wholesale
     * once it is larger than any Home screen can need, so a session that scrolled
     * through thousands of titles does not hold them all.
     */
    private fun rememberVerdictInMemory(key: String, available: Boolean) {
        if (homeAvailabilityVerdicts.size >= HOME_AVAILABILITY_VERDICTS_MAX) {
            homeAvailabilityVerdicts.clear()
        }
        homeAvailabilityVerdicts[key] = available
    }

    /** B6: batch persisted verdict reads with one Room IN query per chunk. */
    private suspend fun preloadHomeAvailabilityVerdicts(
        candidates: List<Pair<String, String>>,
        today: LocalDate
    ) {
        val wanted = candidates
            .filter { (type, key) -> homeAvailabilityVerdicts["$type:$key"] == null }
            .distinct()
        if (wanted.isEmpty()) return
        wanted.chunked(VERDICT_READ_CHUNK).forEach { chunk ->
            val keyByRow = chunk.associate { (type, key) ->
                HomeAvailabilityVerdict.key(type, key) to (type to key)
            }
            val rows = runCatchingCancellable {
                tmdbJsonCacheDao.getByKeys(keyByRow.keys.toList())
            }.getOrDefault(emptyList())
            rows.forEach { row ->
                val (type, key) = keyByRow[row.key] ?: return@forEach
                val known = HomeAvailabilityVerdict.decode(row.json, today.toEpochDay())
                    ?: return@forEach
                rememberVerdictInMemory("$type:$key", known)
            }
        }
    }

    // ------------------------------------------------------------------
    // Kids Mode enforcement. Every discover-backed rail (genres, keywords,
    // studios, networks, services, decades, KB folders) funnels through
    // the *RailPage / *Section helpers below, so certifying each page once
    // here covers the whole browse surface for the ACTIVE profile. Titles
    // above the profile's rating ceiling are dropped; the check reuses the
    // shared detail cache, so it costs nothing once a title has been
    // enriched elsewhere (and each item is one cached TMDB detail fetch
    // the first time it appears on any kids profile).
    // ------------------------------------------------------------------

    /** Kids Mode ceiling of the ACTIVE profile (null = off). */
    fun currentRegion(): String = selectedRegion()

    fun kidsMaxAge(): Int? =
        ProfileManager.activeProfile.value?.kidsMaxAge

    /** True when kids mode is on and the ceiling is strict (PG/G). */
    /**
     * True when kids mode is on and the ceiling is strict (PG/G): strict
     * ceilings drop titles whose certification cannot be resolved, and
     * hide person credits that carry no media type at all.
     */
    fun isKidsModeStrict(): Boolean = kidsMaxAge() != null && kidsMaxAge() != KidsMode.CEIL_PG13

    /**
     * US certification for one (tmdbId, mediaType) pair, read from the same
     * cached detail the ceiling check uses, or null when it cannot be
     * resolved (a title with no US rating, a miss, a timeout).
     *
     * Null is deliberately not "allowed": every caller hands the answer to
     * [KidsMode.allowed], which owns the known-unknown rule (kept only on the
     * loosest ceiling).
     *
     * The detail appends `release_dates` for a film and `content_ratings` for
     * a series (see TmdbApiService), and [railProjection] keeps both on the slim
     * row - so this is cached exactly like every other detail read (12 h in
     * memory, 30 d on disk) and a repeat read issues no request at all. That is
     * what makes the player's credits-row gate free on a second view.
     *
     * [timeoutMs] bounds the fetch for callers that cannot wait (see
     * BecauseYouWatched); null is the unbounded form the rails use, where the
     * page is already parallel and a slow title must not read as "unrated"
     * earlier than the request would have failed anyway.
     */
    internal suspend fun usCertification(
        tmdbId: Int,
        mediaType: String,
        timeoutMs: Long? = null
    ): String? {
        val isSeries = mediaType.equals("series", ignoreCase = true) ||
            mediaType.equals("tv", ignoreCase = true)
        val fetch: suspend () -> TmdbDetail? = {
            availabilitySemaphore.withPermit {
                runCatchingCancellable {
                    fetchEnrichedMetaCached(
                        imdbId = "tmdb:$tmdbId",
                        type = if (isSeries) "series" else "movie"
                    )
                }.getOrNull()
            }
        }
        val detail = if (timeoutMs == null) fetch() else withTimeoutOrNull(timeoutMs) { fetch() }
        val gate = gateCertification("tmdb:$tmdbId", mediaType, isSeries, detail)
        if (!gate.isNullOrBlank()) return gate
        return tvdbKidsRating("tmdb:$tmdbId", mediaType, detail, timeoutMs) ?: gate
    }

    /**
     * The GATE's certification for a resolved detail, and the `kids.cert:` trace
     * line naming what it read (spec 2026-11-30, F2/F3).
     *
     * US-only by construction ([certificationUsOnly]): a foreign rating must not
     * decide a US ceiling. Display still reads [certification], foreign fallback
     * included - a title with no US entry shows a rating on Detail while the
     * ceiling treats it as unknown - so the trace names the fallback the display
     * would use whenever the gate had to answer "missing".
     *
     * Every decision goes into the paste's ring; logcat only hears the missing-US
     * case, which is the one a capture is usually chasing, so a page of fifty
     * correctly-rated titles does not flood the log.
     */
    private fun gateCertification(
        id: String,
        mediaType: String,
        isSeries: Boolean,
        detail: TmdbDetail?
    ): String? {
        val region = selectedRegion()
        val gate = detail?.certificationUsOnly(isMovie = !isSeries, region = region)
        val display = detail?.certification(isMovie = !isSeries, region = region)
        val line = kidsCertGateLine(id, mediaType, gate, display)
        KidsCertTrace.record(line)
        if (gate.isNullOrBlank()) Log.i(TAG, line)
        return gate
    }

    /**
     * Certification check for one (tmdbId, mediaType) pair under the active
     * ceiling. Internal so a caller that resolves a SINGLE id rather than
     * filtering a list - a tapped global-search suggestion's deep link - can
     * apply the same ceiling (see [kidsFilterMetas]).
     */
    internal suspend fun kidsAllowed(tmdbId: Int, mediaType: String): Boolean {
        val ceiling = kidsMaxAge() ?: return true
        val normalizedType = normalizeMediaType(mediaType)
        val cacheKey = "$ceiling|tmdb:$tmdbId|$normalizedType"
        kidsCertMemoTtlHit(cacheKey)?.let { return it }
        val allowed = KidsMode.allowed(ceiling, usCertification(tmdbId, normalizedType))
        kidsCertMemo[cacheKey] = KidsCertMemoEntry(allowed, System.currentTimeMillis())
        return allowed
    }

    /**
     * Certification check for one raw media id, the same id forms the catalog
     * and release gates use: an IMDb id resolves through TMDB /find and a
     * `tmdb:`/numeric id fetches directly.
     */
    internal suspend fun kidsAllowedById(rawId: String, mediaType: String): Boolean {
        val ceiling = kidsMaxAge() ?: return true
        val isSeries = mediaType.equals("series", ignoreCase = true) ||
            mediaType.equals("tv", ignoreCase = true)
        val normalizedType = if (isSeries) "series" else "movie"
        val cacheKey = "$ceiling|${rawId.trim()}|$normalizedType"
        kidsCertMemoTtlHit(cacheKey)?.let { return it }
        val detail = availabilitySemaphore.withPermit {
            runCatchingCancellable {
                fetchEnrichedMetaCached(
                    imdbId = rawId,
                    type = normalizedType
                )
            }.getOrNull()
        }
        val gate = gateCertification(rawId, normalizedType, isSeries, detail)
        val cert = if (gate.isNullOrBlank()) {
            tvdbKidsRating(rawId, normalizedType, detail) ?: gate
        } else {
            gate
        }
        val allowed = KidsMode.allowed(ceiling, cert)
        kidsCertMemo[cacheKey] = KidsCertMemoEntry(allowed, System.currentTimeMillis())
        return allowed
    }

    /**
     * TVDB's content-rating fill for the shared kids gate.
     *
     * Detail has asked TVDB when TMDB has no rating since F7; the shared gate
     * every rail, search list and Library watchlist row calls did not, so a
     * kid-safe series TMDB left unrated (many older animated shows) vanished
     * before Detail could be opened. Only strict ceilings need the lookup: the
     * loosest ceiling keeps unrated titles anyway. The TVDB fill never loosens
     * a known TMDB rating because callers only reach it when the TMDB read was
     * blank.
     */
    private suspend fun tvdbKidsRating(
        id: String,
        mediaType: String,
        detail: TmdbDetail?,
        timeoutMs: Long? = null
    ): String? {
        val ceiling = kidsMaxAge() ?: return null
        if (KidsMode.normalize(ceiling) == KidsMode.CEIL_PG13) return null
        val tmdbId = detail?.id?.takeIf { it > 0 }
            ?: id.removePrefix("tmdb:").toIntOrNull()?.takeIf { it > 0 }
            ?: return null
        val fetch: suspend () -> String? = {
            runCatchingCancellable {
                TvdbExtrasRepository.kidsRating(appContext, mediaType, tmdbId)
                    ?.rating
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }
        return if (timeoutMs == null) fetch() else withTimeoutOrNull(timeoutMs) { fetch() }
    }

    /**
     * Addon catalog language verdict (2026-12-25, Batch B).
     *
     * Addon previews carry no original language, so each meta's language is
     * resolved through the SAME enriched-detail cache the digital/kids verdicts
     * already use ([fetchEnrichedMetaCached], under the same availability
     * permits). Known non-matching originals are dropped; null/unresolvable
     * originals stay fail-open. Off (null browse language) returns the list
     * unchanged, so toggling the filter off is byte-identical.
     */
    suspend fun filterByBrowseLanguageMetas(
        metas: List<com.kennyb1201.kbstream.data.addon.MetaPreview>
    ): List<com.kennyb1201.kbstream.data.addon.MetaPreview> {
        if (metas.isEmpty()) return metas
        val language = browseLanguage() ?: return metas
        return filterByBrowseLanguageMetasFor(metas, language)
    }

    /**
     * Same verdict as [filterByBrowseLanguageMetas], with the count of titles
     * the language pass dropped, for the per-rail `droppedForeign=N`
     * diagnostics (2026-12-25, Batch C).
     */
    suspend fun filterByBrowseLanguageMetasWithCount(
        metas: List<com.kennyb1201.kbstream.data.addon.MetaPreview>
    ): BrowseLanguageFilterResult {
        if (metas.isEmpty()) return BrowseLanguageFilterResult(metas, 0)
        val language = browseLanguage() ?: return BrowseLanguageFilterResult(metas, 0)
        val kept = filterByBrowseLanguageMetasFor(metas, language)
        return BrowseLanguageFilterResult(kept, metas.size - kept.size)
    }

    private suspend fun filterByBrowseLanguageMetasFor(
        metas: List<com.kennyb1201.kbstream.data.addon.MetaPreview>,
        language: String
    ): List<com.kennyb1201.kbstream.data.addon.MetaPreview> = withContext(Dispatchers.IO) {
        // ANDROID-37: callers launch this from Main, and fetchEnrichedMetaCached
        // does blocking disk/DB reads and cache pruning. Inheriting Main made
        // the filter sort the TMDB caches on the UI thread and ANR the box.
        metas.map { meta ->
            async {
                val isSeries = meta.type.equals("series", ignoreCase = true) ||
                    meta.type.equals("tv", ignoreCase = true)
                val detail = availabilitySemaphore.withPermit {
                    runCatchingCancellable {
                        fetchEnrichedMetaCached(
                            imdbId = meta.id,
                            type = if (isSeries) "series" else "movie"
                        )
                    }.getOrNull()
                }
                val original = detail?.originalLanguage
                if (browseLanguageAllowsOriginal(original, language)) meta else null
            }
        }.awaitAll().filterNotNull()
    }

    /**
     * Drop every item above the active profile's rating ceiling. Returns
     * the list unchanged when kids mode is off, so non-kids profiles pay
     * a single null-check per page.
     */
    suspend fun <T> kidsFilter(
        items: List<T>,
        key: (T) -> Pair<Int, String>
    ): List<T> {
        if (items.isEmpty() || kidsMaxAge() == null) return items
        return coroutineScope {
            items.map { item ->
                async {
                    val (tmdbId, mediaType) = key(item)
                    if (kidsAllowed(tmdbId, mediaType)) item else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * Kids filter for rows that may carry either id form.
     *
     * A row with a TMDB id keeps the direct TMDB check. A row with only an
     * IMDb id resolves through the same raw-id path as catalog metas instead
     * of being treated as an unrated title and dropped on strict ceilings. A
     * row with neither id keeps the known-unknown rule.
     */
    suspend fun <T> kidsFilterByIdentity(
        items: List<T>,
        tmdbId: (T) -> Int?,
        imdbId: (T) -> String?,
        mediaType: (T) -> String
    ): List<T> {
        val ceiling = kidsMaxAge() ?: return items
        if (items.isEmpty()) return items
        return coroutineScope {
            items.map { item ->
                async {
                    val type = mediaType(item)
                    val tmdb = tmdbId(item)?.takeIf { it > 0 }
                    val imdb = imdbId(item)?.trim()?.takeIf { it.isNotBlank() }
                    val allowed = when {
                        tmdb != null -> kidsAllowed(tmdb, type)
                        imdb != null -> kidsAllowedById(imdb, type)
                        else -> KidsMode.allowed(ceiling, null)
                    }
                    if (allowed) item else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * Meta-level kids filter for Stremio catalog rails (Home, addon
     * results): keys by the meta's raw id — IMDB ids resolve through TMDB
     * /find, "tmdb:"/numeric ids fetch directly — via the same enriched-
     * detail cache every other surface uses. The generic [kidsFilter]
     * above only handles TMDB-id-keyed items, which catalog metas are not.
     */
    suspend fun kidsFilterMetas(metas: List<com.kennyb1201.kbstream.data.addon.MetaPreview>): List<com.kennyb1201.kbstream.data.addon.MetaPreview> {
        if (metas.isEmpty() || kidsMaxAge() == null) return metas
        return coroutineScope {
            metas.map { meta ->
                async {
                    val isSeries = meta.type.equals("series", ignoreCase = true) ||
                        meta.type.equals("tv", ignoreCase = true)
                    val ceiling = kidsMaxAge() ?: return@async meta
                    val normalizedType = if (isSeries) "series" else "movie"
                    val cacheKey = "$ceiling|${meta.id.trim()}|$normalizedType"
                    val memo = kidsCertMemoTtlHit(cacheKey)
                    if (memo != null) {
                        return@async if (memo) meta else null
                    }
                    val detail = availabilitySemaphore.withPermit {
                        runCatchingCancellable {
                            fetchEnrichedMetaCached(
                                imdbId = meta.id,
                                type = normalizedType
                            )
                        }.getOrNull()
                    }
                    // The same US-only gate as [usCertification]: a catalog
                    // meta whose US entry is missing is unknown, not its first
                    // foreign rating (spec 2026-11-30, F2).
                    val gate = gateCertification(meta.id, normalizedType, isSeries, detail)
                    val cert = if (gate.isNullOrBlank()) {
                        tvdbKidsRating(meta.id, normalizedType, detail) ?: gate
                    } else {
                        gate
                    }
                    val allowed = KidsMode.allowed(ceiling, cert)
                    kidsCertMemo[cacheKey] = KidsCertMemoEntry(allowed, System.currentTimeMillis())
                    if (allowed) meta else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * Kids ceiling for the search screen's Collections rail: keep a collection
     * when at least one of its movies passes the active ceiling (the franchise
     * detail page filters its own part list, see [getCollection], so this only
     * decides whether the franchise appears in the results at all). Returns the
     * list unchanged when kids mode is off, so a non-kids profile pays one
     * null-check.
     *
     * Each collection's parts come from the shared collection-detail cache
     * ([cachedCollectionRaw]) and each part's certification from the shared
     * enriched-detail cache, so repeat searches over the same query issue no
     * requests. A collection whose parts cannot be fetched is kept only on the
     * loosest ceiling (PG-13) and dropped on the strict ones, the same
     * known-unknown rule [kidsFilterMetas] applies to a title.
     *
     * The cap runs AFTER this filter (see the caller), so a strict profile
     * still sees a full page of allowed franchises.
     */
    suspend fun kidsFilterCollections(
        collections: List<TmdbSearchCollectionResult>
    ): List<TmdbSearchCollectionResult> {
        if (collections.isEmpty() || kidsMaxAge() == null) return collections
        return coroutineScope {
            collections.map { collection ->
                async {
                    val ceiling = kidsMaxAge()
                    // Fetch the collection's movies; keep the collection if any
                    // movie passes the ceiling.
                    val parts = availabilitySemaphore.withPermit {
                        runCatchingCancellable { cachedCollectionRaw(collection.id) }.getOrNull()
                    }?.parts ?: emptyList()
                    val allowed = if (parts.isEmpty()) {
                        // Cannot vet: fail closed under strict ceilings (G/PG),
                        // fail open under PG-13 (matches kidsFilterMetas).
                        ceiling == KidsMode.CEIL_PG13
                    } else {
                        kidsFilterMetas(parts.map { it.toMetaPreview() }).isNotEmpty()
                    }
                    if (allowed) collection else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * Kids ceiling for the search screen's Keywords rail (spec 2026-11-18, F1).
     *
     * A keyword is not a studio and not a person. A studio name and a person's
     * name are labels; a keyword is a CONTENT DESCRIPTOR, and its own spelling
     * can be adult - so a kids profile that published the rail put the words on
     * screen even though the Tag page behind a tap filters the titles under it.
     * The rail is therefore KEPT on a kids profile and each keyword is vetted by
     * its titles, exactly the way [kidsFilterCollections] vets a franchise by its
     * members: keep the keyword when at least one of its titles passes the
     * active ceiling.
     *
     * A keyword's titles span both media types, so both endpoints are asked
     * ([TmdbApiService.getKeywordMovies], [TmdbApiService.getKeywordTv]) and the
     * answers are checked together. TMDB's `search/keyword` takes no
     * `include_adult` (see [TmdbApiService.searchKeyword]), so this is the only
     * end of the problem where it can be solved.
     *
     * Titles are checked until ONE passes rather than all of them, and only the
     * keyword's popular end ([keywordTitleSample]) is looked at: the question
     * is yes/no, a hit usually answers it in a read or two, and this runs on the
     * search path behind the same 6-permit gate the rails need - certifying a
     * page of 40 titles per keyword would starve them for the same yes/no. The
     * rule per title is [kidsAllowed]'s, the known-unknown rule [kidsFilterMetas]
     * applies. Sampling can only DROP a keyword whose clean titles sit below the
     * sample, which is the safe direction: a missing chip is a rail of seven,
     * an adult name is the bug.
     *
     * Stated limit, shared with collections: this catches keywords whose titles
     * are ALL adult. An adult-named keyword attached to even one clean title
     * still shows - the name itself is not vetted, because a blocklist of
     * keyword names is unmaintainable and evadable by synonyms.
     *
     * The cap runs AFTER this filter (see the caller), so a strict profile still
     * sees a full page of allowed keywords.
     */
    suspend fun kidsFilterKeywords(
        keywords: List<TmdbSearchKeywordResult>
    ): List<TmdbSearchKeywordResult> {
        if (keywords.isEmpty() || kidsMaxAge() == null) return keywords
        return coroutineScope {
            keywords.map { keyword ->
                async {
                    val ceiling = kidsMaxAge()
                    // Fetch the keyword's titles; keep the keyword if any of
                    // them passes the ceiling.
                    val titles = availabilitySemaphore.withPermit {
                        runCatchingCancellable { keywordTitles(keyword.id) }.getOrNull()
                    }.orEmpty()
                    val sample = titles.take(keywordTitleSample)
                    val allowed = if (sample.isEmpty()) {
                        // Cannot vet: fail closed under strict ceilings (G/PG),
                        // fail open under PG-13 (matches kidsFilterMetas).
                        ceiling == KidsMode.CEIL_PG13
                    } else {
                        sample.any { (tmdbId, mediaType) -> kidsAllowed(tmdbId, mediaType) }
                    }
                    if (allowed) keyword else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * One keyword's titles as the ceiling keys them: (tmdbId, "movie"/"series").
     *
     * Both endpoints, in parallel, FIRST page each - a keyword's page is its most
     * popular titles, which is the sample a "does anything under this keyword
     * pass?" answer wants (and a keyword with thousands of titles cannot be
     * walked from a search box). A failed side is an empty list, so one dead
     * endpoint cannot make a keyword look vetted when it was not: the caller's
     * known-unknown rule decides.
     */
    private suspend fun keywordTitles(keywordId: Int): List<Pair<Int, String>> {
        if (apiKey.isBlank()) return emptyList()
        return coroutineScope {
            val movies = async {
                runCatchingCancellable { api.getKeywordMovies(keywordId, apiKey).results }
                    .getOrDefault(emptyList())
                    .map { result -> result.id to "movie" }
            }
            val series = async {
                runCatchingCancellable { api.getKeywordTv(keywordId, apiKey).results }
                    .getOrDefault(emptyList())
                    .map { result -> result.id to "series" }
            }
            movies.await() + series.await()
        }
    }

    /**
     * Kids filter for person combined-credits (cast or crew). Credits carry
     * media_type on /person/{id}?append_to_response=combined_credits; items
     * without one are dropped only under a strict ceiling (PG/G hides
     * unknowns), matching the known-unknown rule elsewhere.
     */
    suspend fun kidsFilterPersonCredits(credits: List<TmdbPersonCredit>): List<TmdbPersonCredit> {
        if (credits.isEmpty()) return credits
        val ceiling = kidsMaxAge() ?: return credits
        val keepUnknown = !isKidsModeStrict()
        val allowed = certifyPersonCredits(credits, ceiling).allowedKeys
        return credits.filter { personCreditKeptByCeiling(it, allowed, keepUnknown) }
    }

    /**
     * Cast+crew person filter as one pass (Actor Batch C1): dedupes by
     * (mediaType, id) before certifying, runs bounded and time-limited, and
     * filters on copies so the cached raw payload stays untouched.
     */
    internal suspend fun kidsFilterPersonCredits(
        credits: TmdbCombinedCredits
    ): TmdbCombinedCredits {
        val ceiling = kidsMaxAge() ?: return credits
        val all = credits.cast + credits.crew
        if (all.isEmpty()) return credits
        val keepUnknown = !isKidsModeStrict()
        val allowed = certifyPersonCredits(all, ceiling).allowedKeys
        val cast = credits.cast.filter { personCreditKeptByCeiling(it, allowed, keepUnknown) }
        val crew = credits.crew.filter { personCreditKeptByCeiling(it, allowed, keepUnknown) }
        if (cast.size == credits.cast.size && crew.size == credits.crew.size) return credits
        return TmdbCombinedCredits(cast = cast, crew = crew)
    }

    /** Kids filter keyed on the discover item itself. */
    private suspend fun kidsFilterItems(items: List<StudioItem>): List<StudioItem> {
        if (items.isEmpty() || kidsMaxAge() == null) return items
        return kidsFilter(items) { it.item.id to it.mediaType }
    }

    /** Kids filter for a rail page (shared return shape of every rail loader). */
    internal suspend fun kidsFilterPage(page: TagRailPage): TagRailPage {
        if (page.items.isEmpty() || kidsMaxAge() == null) return page
        return page.copy(items = kidsFilterItems(page.items))
    }

    /**
     * Entries with no artwork. TMDB carries placeholder entries (announced
     * announcements, festival stubs, merges) that have a title and nothing
     * else; a poster grid can only render them as an empty card, and the
     * RECENT rails no longer have a vote floor to keep them out.
     *
     * Artwork alone is not that test: a posterless but otherwise real entry is
     * kept, so a brand's newest show cannot sit hidden behind its missing art.
     * See [hasSomethingToDraw] for the exact rule and why.
     */
    private fun dropPosterless(items: List<StudioItem>): List<StudioItem> =
        items.filter { hasSomethingToDraw(it) }

    /**
     * Shared tail of every rail-page loader (see [TmdbRailPages]): drop
     * duplicates, drop artwork-less placeholders, apply the digital-release
     * filter when it is on, then the active profile's kids ceiling. `hasMore`
     * reflects the RAW result set, so filtering can never stop a rail from
     * paging.
     */
    internal suspend fun finishRailPage(
        results: List<StudioItem>,
        nextPage: Int = 2,
        // The SOURCE's answer: a full raw TMDB page means another page may
        // exist. Never use the filtered row count (a 1-item catalog must not
        // paint a phantom LOAD MORE).
        hasMore: Boolean = results.size >= TMDB_DISCOVER_PAGE_SIZE,
        partial: Boolean = false
    ): TagRailPage {
        val distinct = dropPosterless(
            results.distinctBy { "${it.mediaType.lowercase()}:${it.item.id}" }
        )

        val filtered =
            if (isDigitalFilterEnabled()) {
                filterByHomeAvailability(distinct) {
                    it.item.id to it.mediaType
                }
            } else {
                distinct
            }

        return kidsFilterPage(
            TagRailPage(
                items = filtered,
                hasMore = hasMore,
                nextPage = nextPage,
                partial = partial
            )
        )
    }

    /**
     * [finishRailPage] with depth: the four dimension rail loaders in
     * [TmdbRailPages] (genre / keyword / network / company) fetch page 1
     * through [load] and, while the rail is still under
     * [RAIL_DEPTH_TARGET_ITEMS], through the pages after it. A page is only
     * followed by another when it came back non-empty — a short catalog ends
     * the loop instead of asking TMDB for pages that cannot exist.
     *
     * Merged pages go through [finishRailPage] once, so the artwork and
     * availability filters still run a single time over the whole rail, and
     * the reported [TagRailPage.nextPage] is the first page not merged yet.
     * Paging past page 1 is untouched: a "load more" fetches exactly the page
     * it asked for.
     *
     * [deepen] = false is the same rail without the deepening: page 1, filtered
     * and finished exactly as the last page of a deepened rail would be. It is
     * what a streamed screen publishes first (see `streamBrowseSections`) so
     * the rail is on screen after one round-trip instead of three while the
     * deepening pass runs behind it. It reports `nextPage = 2` — the same value
     * a rail that needed no deepening reports — because the deepening pass
     * that follows starts from page 2, and only a paging request the user
     * actually makes moves past it.
     */
    internal suspend fun finishDeepRailPage(
        page: Int,
        /**
         * Identity of the request (dimension, id, rail title, language) so
         * [cachedRailPage] can reuse it; null disables caching.
         */
        cacheKey: String? = null,
        deepen: Boolean = true,
        load: suspend (Int) -> List<StudioItem>?
    ): TagRailPage = coroutineScope {
        val first = cachedRailPage(cacheKey, page, load)
            // A failed page is REPORTED as failed, not as an empty rail: the
            // caller decides what to do with that (a browse screen keeps the
            // rail unsealed so the retry behind it can still place it).
            ?: return@coroutineScope TagRailPage(emptyList(), false, failed = true)
        if (page != 1) {
            return@coroutineScope finishRailPage(
                first,
                nextPage = page + 1,
                hasMore = first.size >= TMDB_DISCOVER_PAGE_SIZE
            )
        }

        if (!deepen || first.size >= RAIL_DEPTH_TARGET_ITEMS) {
            return@coroutineScope finishRailPage(
                first,
                nextPage = 2,
                hasMore = first.size >= TMDB_DISCOVER_PAGE_SIZE
            )
        }

        // The deepening pages are independent of one another, so they go out
        // TOGETHER. As a serial loop this was one round-trip per page, and
        // that - not the number of requests - is what a screen open actually
        // waited on. They are still merged in order and still stop at the
        // first empty page, so the merged rails and the page a later "load
        // more" asks for are unchanged; the only difference is that a rail
        // whose page 2 is empty has already paid for page 3.
        val deeper = (2..RAIL_DEPTH_MAX_PAGE).map { p ->
            async { cachedRailPage(cacheKey, p, load) }
        }

        val merged = first.toMutableList()
        var next = 2
        var sourceHasMore = first.size >= TMDB_DISCOVER_PAGE_SIZE
        var depthFailed = false
        for (pending in deeper) {
            // A deepening page that failed ends the merge exactly as an empty
            // one does - page 1 answered, so this rail is a real rail with less
            // depth for now, not a failed rail. Keep hasMore from the last page
            // the source actually answered (a failure proves neither way).
            val more = pending.await()
            if (more == null) {
                depthFailed = true
                break
            }
            if (more.isEmpty()) {
                sourceHasMore = false
                break
            }
            merged += more
            sourceHasMore = more.size >= TMDB_DISCOVER_PAGE_SIZE
            next++
        }
        finishRailPage(
            merged,
            nextPage = next,
            hasMore = sourceHasMore,
            partial = depthFailed
        )
    }

    /**
     * One discover-backed rail's page: its rows, the page a later "load more"
     * should ask for, and whether page 1 could not be FETCHED at all (see
     * [TagRailPage.failed], which is the same flag on the other rail path).
     */
    private data class DiscoverRail(
        val items: List<StudioItem>,
        val nextPage: Int,
        /** Source-answer paging truth (a full raw page means more may exist). */
        val hasMore: Boolean = false,
        val failed: Boolean = false,
        val partial: Boolean = false
    )

    /**
     * The same deepening for the discover-backed rails (service, decade,
     * cross-genre), which build their own `KBFilters` instead of going through
     * [TmdbRailPages]. Returns the merged rows paired with the page a later
     * "load more" should ask for.
     */
    private suspend fun deepenDiscover(
        mediaType: String,
        sortBy: String,
        filters: com.kennyb1201.kbstream.data.kb.KBFilters,
        page: Int,
        deepen: Boolean = true
    ): DiscoverRail = coroutineScope {
        val itemType = if (mediaType.equals("tv", ignoreCase = true)) "series" else "movie"

        // Keyed off the REQUEST rather than off the screen: two screens that
        // ask the same discover question (a genre chip and a Tag screen over
        // the same genre, say) are entitled to the same answer, and [filters]
        // already carries every dimension that shapes it - the ids, the
        // language and the vote floor.
        val cacheKey = "discover|$mediaType|$sortBy|$filters"

        // null = the page could not be FETCHED (an outage, a timeout, a 429),
        // as opposed to a page that genuinely had no rows - the same contract
        // [finishDeepRailPage]'s loader has. Every failure used to collapse
        // into an empty list here, so a discover-backed rail (service, decade,
        // cross-genre) reported an outage as a rail it does not have, and a
        // browse page whose every rail failed handed its screen an empty page
        // that read exactly like a category with no titles (see
        // [BrowseRailsUnavailableException]).
        suspend fun load(p: Int): List<StudioItem>? =
            cachedRailPage(cacheKey, p) { requestedPage ->
                runCatchingCancellable {
                    discoverKB(
                        mediaType = mediaType,
                        page = requestedPage,
                        sortBy = sortBy,
                        filters = filters
                    )
                }.getOrNull()
                    ?.map { StudioItem(it, itemType) }
            }

        val first = load(page)
            ?: return@coroutineScope DiscoverRail(emptyList(), page + 1, failed = true)
        if (page != 1) {
            return@coroutineScope DiscoverRail(
                first.distinctBy { "${it.mediaType.lowercase()}:${it.item.id}" },
                page + 1,
                hasMore = first.size >= TMDB_DISCOVER_PAGE_SIZE
            )
        }

        if (!deepen || first.size >= RAIL_DEPTH_TARGET_ITEMS) {
            return@coroutineScope DiscoverRail(
                first.distinctBy { "${it.mediaType.lowercase()}:${it.item.id}" },
                2,
                hasMore = first.size >= TMDB_DISCOVER_PAGE_SIZE
            )
        }

        // Independent pages go out together, exactly as in
        // [finishDeepRailPage].
        val deeper = (2..RAIL_DEPTH_MAX_PAGE).map { p ->
            async { load(p) }
        }

        val merged = first.toMutableList()
        var next = 2
        var sourceHasMore = first.size >= TMDB_DISCOVER_PAGE_SIZE
        var depthFailed = false
        for (pending in deeper) {
            // A deepening page that failed ends the merge exactly as an empty
            // one does - page 1 answered, so this rail is a real rail with less
            // depth for now, not a failed rail (the rule
            // [finishDeepRailPage] applies to its own deepening pages).
            val more = pending.await()
            if (more == null) {
                depthFailed = true
                break
            }
            if (more.isEmpty()) {
                sourceHasMore = false
                break
            }
            merged += more
            sourceHasMore = more.size >= TMDB_DISCOVER_PAGE_SIZE
            next++
        }
        // Across pages, not just within one: a popularity-sorted discover
        // page shifts as items gain votes, so page 2 can repeat a row page 1
        // already had. Identity includes the media type, so a same-id
        // movie/series twin survives (Drilldowns F1).
        DiscoverRail(
            merged.distinctBy { "${it.mediaType.lowercase()}:${it.item.id}" },
            next,
            hasMore = sourceHasMore,
            partial = depthFailed
        )
    }

    suspend fun getGenreRailPage(
        genreId: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage =
        TmdbRailPages.genrePage(this, genreId, title, page, deepen)

    suspend fun getKeywordRailPage(
        keywordId: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage =
        TmdbRailPages.keywordPage(this, keywordId, title, page, deepen)

    suspend fun getNetworkRailPage(
        networkId: Int,
        title: String,
        page: Int,
        companyId: Int? = null,
        deepen: Boolean = true
    ): TagRailPage = TmdbRailPages.networkPage(this, networkId, title, page, companyId, deepen)

    suspend fun getCompanyRailPage(
        companyId: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage =
        TmdbRailPages.companyPage(this, companyId, title, page, deepen)

    /**
     * Keyword id lookup for the Search browse browser: TMDB's search/keyword
     * endpoint resolves a user-facing name ("Zombie", "Time Travel") to its
     * stable keyword id, which the Tag screen then discovers with. Cached in
     * the ViewModel so a name is resolved at most once per session.
     */
    suspend fun searchKeywords(query: String): List<TmdbSearchKeywordResult> =
        searchKeywordsOrNull(query).orEmpty()

    /** Pinned Browse keyword lookup by TMDB id (no English name search). */
    suspend fun getKeywordById(keywordId: Int): TmdbSearchKeywordResult? {
        if (apiKey.isBlank() || keywordId <= 0) return null
        return runCatchingCancellable { api.getKeyword(keywordId, apiKey) }.getOrNull()
    }

    /**
     * Pinned Browse collection lookup by TMDB id. The display name comes from
     * the response for [languageTag], so explicit App languages localize chips
     * while Auto/English keep the English name.
     */
    suspend fun getCollectionById(
        collectionId: Int,
        languageTag: String
    ): TmdbCollectionDetail? {
        if (apiKey.isBlank() || collectionId <= 0) return null
        val language = languageTag.trim().ifEmpty { "en" }
        return runCatchingCancellable {
            api.getCollection(collectionId, apiKey, language = language)
        }.getOrNull()
    }

    /** [searchPersonOrNull] for keywords: the search rail's sixth wave. */
    suspend fun searchKeywordsPageOrNull(
        query: String,
        page: Int = 1
    ): TmdbSearchKeywordResponse? {
        if (apiKey.isBlank()) return null
        return runCatchingCancellable { api.searchKeyword(query, apiKey, page = page) }.getOrNull()
    }

    suspend fun searchKeywordsOrNull(query: String): List<TmdbSearchKeywordResult>? =
        searchKeywordsPageOrNull(query)?.results


    /** The inclusive year window for a decade start (1990 -> "1990-1999"). */
    private fun decadeYearRange(decadeStart: Int): String =
        "$decadeStart-${decadeStart + 9}"

    /**
     * One decade rail, single media type — movies and series stay separate
     * like the genre/keyword screens. Decades reuse the KB filter
     * plumbing: year="1980-1989" becomes primary_release_date /
     * first_air_date bounds. [mediaType] is "movie" or "tv".
     */
    suspend fun getDecadeSectionPage(
        decadeStart: Int,
        mediaType: String,
        sortBy: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage {
        if (apiKey.isBlank()) return TagRailPage(emptyList(), false)
        val yearRange = decadeYearRange(decadeStart)
        val isTv = mediaType.equals("tv", ignoreCase = true)

        // TOP RATED sorts by actual rating (vote_average.desc) behind the
        // named per-media-type vote floor, high enough to keep 12-vote shorts
        // out; a thin catalog drops the rail honestly instead of re-sorting by
        // votes (Drilldowns F5 / Decision 1). Popular stays popularity.desc; a
        // date sort is RECENT and keeps its own floor/runtime cut.
        val isRecent = sortBy.startsWith("primary_release_date") ||
            sortBy.startsWith("first_air_date")
        val voteFloor = when {
            isRecent -> recentVoteFloor(isTv)
            sortBy.startsWith("vote_average") || sortBy.startsWith("vote_count") ->
                minTopRatedVoteCount(isTv)
            else -> minVoteCount
        }
        val filters = com.kennyb1201.kbstream.data.kb.KBFilters(
            year = yearRange,
            voteCountGte = voteFloor,
            withRuntimeGte = if (isRecent) recentRuntimeGte(isTv) else null,
            withOriginalLanguage = browseLanguage()
        )

        val rail = deepenDiscover(
            mediaType = if (isTv) "tv" else "movie",
            sortBy = sortBy,
            filters = filters,
            page = page,
            deepen = deepen
        )

        return kidsFilterPage(
            TagRailPage(
                rail.items,
                rail.hasMore,
                nextPage = rail.nextPage,
                failed = rail.failed,
                partial = rail.partial
            )
        )
    }

    /**
     * One rail of a streaming service's dedicated screen. [mediaType] picks
     * which single discover call runs, so a service always gets both movie
     * and series rails (each with full TMDB page depth, like the genre
     * screens). Modes:
     *  - "originals": what the service produced — network discover for
     *    series, company discover for movies ([networkOrCompanyId] required;
     *    a pure network id has no movie-discover equivalent, so its movie
     *    rail is simply empty).
     *  - "recent" / "popular" / "voted": everything on the service now via
     *    watch-provider discover (US watch region, [providerId] required).
     */
    suspend fun getProviderRailPage(
        mode: String,
        mediaType: String,
        providerId: Int?,
        networkOrCompanyId: Int?,
        networkIsCompany: Boolean,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage {
        if (apiKey.isBlank()) return TagRailPage(emptyList(), false)
        val isTv = mediaType.equals("tv", ignoreCase = true)

        // Recent sorts by release date, which differs per media type; a
        // vote floor keeps "recent" from surfacing announced-but-unreleased
        // entries (they have almost no votes yet). "voted" is TOP RATED and
        // sorts by actual rating behind the named per-media-type vote floor
        // (Drilldowns F5); Popular stays popularity.desc. RECENT has NO year
        // cap — newest first, whatever the service's catalog holds.
        val sortBy = when (mode) {
            "recent" -> if (isTv) "first_air_date.desc" else "primary_release_date.desc"
            "voted" -> "vote_average.desc"
            else -> "popularity.desc"
        }
        val voteFloor = when (mode) {
            "recent" -> recentVoteFloor(isTv)
            "popular" -> minVoteCount
            "voted" -> minTopRatedVoteCount(isTv)
            else -> minRecentVoteCount
        }

        val base = com.kennyb1201.kbstream.data.kb.KBFilters(
            voteCountGte = voteFloor,
            // Same movie-only gate as the cross-genre rails: a provider's movie
            // RECENT rail drops shorts, its series RECENT rail is untouched.
            withRuntimeGte = if (mode == "recent") recentRuntimeGte(isTv) else null,
            withOriginalLanguage = browseLanguage()
        )
        val filters = if (mode == "originals") {
            // A network id only makes sense for TV; a company id applies to
            // both discover endpoints. Mixing them returns wrong/empty results.
            base.copy(
                withNetworks = if (isTv && !networkIsCompany) {
                    networkOrCompanyId?.toString()
                } else {
                    null
                },
                withCompanies = if (networkIsCompany) {
                    networkOrCompanyId?.toString()
                } else {
                    null
                }
            )
        } else {
            base.copy(
                withWatchProviders = providerId?.toString(),
                watchRegion = selectedRegion(),
                // Same released-content cap as the genre/keyword/company rails:
                // a floor of 5 doesn't stop a heavily-anticipated unreleased
                // blockbuster (thousands of pre-release votes) from topping RECENT.
                releaseDateLte = today
            )
        }
        val rail = deepenDiscover(
            mediaType = if (isTv) "tv" else "movie",
            sortBy = sortBy,
            filters = filters,
            page = page,
            deepen = deepen
        )

        return kidsFilterPage(
            TagRailPage(
                rail.items,
                rail.hasMore,
                nextPage = rail.nextPage,
                failed = rail.failed,
                partial = rail.partial
            )
        )
    }

    // ------------------------------------------------------------------
    // Decade discover screens (Screen.Decade): same rail structure as the
    // genre/keyword screens, minus the RECENT rails — every decade is old
    // by definition, so "recent" adds nothing. Popular + Top Rated for
    // movies and series.
    // ------------------------------------------------------------------

    /** Rail titles a decade screen loads, in display order. */
    private val DECADE_RAIL_TITLES = listOf(
        "MOVIES · POPULAR",
        "MOVIES · TOP RATED",
        "SERIES · POPULAR",
        "SERIES · TOP RATED"
    )

    suspend fun getInitialDecadeSections(
        decadeStart: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> = streamBrowseSections(DECADE_RAIL_TITLES, onSection, onFailedRails) { title, deepen ->
        getDecadeRailPage(decadeStart, title, 1, deepen)
    }

    /**
     * One page of one decade rail, keyed off the rail title the same way
     * the genre/keyword rail pages are ("MOVIES · POPULAR", ...).
     */
    suspend fun getDecadeRailPage(
        decadeStart: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage {
        if (apiKey.isBlank()) return TagRailPage(emptyList(), false)

        val parts = title.split("·").map { it.trim() }
        val mediaType = when (parts.getOrNull(0)?.uppercase()) {
            "MOVIES" -> "movie"
            "SERIES" -> "tv"
            else -> return TagRailPage(emptyList(), false)
        }
        val sortBy = when (parts.getOrNull(1)?.uppercase()) {
            "POPULAR" -> "popularity.desc"
            "TOP RATED" -> "vote_average.desc"
            else -> return TagRailPage(emptyList(), false)
        }

        val result = getDecadeSectionPage(decadeStart, mediaType, sortBy, page, deepen)
        val filtered =
            if (isDigitalFilterEnabled()) {
                filterByHomeAvailability(result.items) { it.item.id to it.mediaType }
            } else {
                result.items
            }
        return kidsFilterPage(
            TagRailPage(
                filtered,
                result.hasMore,
                nextPage = result.nextPage,
                // A decade rail that could not be fetched is reported as failed,
                // not as a decade with nothing in it (see [TagRailPage.failed]).
                failed = result.failed,
                partial = result.partial
            )
        )
    }

    // ------------------------------------------------------------------
    // Streaming-service screens: the consolidated Services & Networks
    // submenu opens one screen per brand whose rails cover BOTH media
    // types via watch-provider discover (US region) — so opening Netflix
    // shows its movies and shows, not series-only like the old network
    // page. Plain network entries (no provider id) keep the old rails.
    // ------------------------------------------------------------------

    /** Rail titles a service screen loads, in display order. */
    private val SERVICE_RAIL_TITLES = listOf(
        "MOVIES · RECENT",
        "MOVIES · POPULAR",
        "MOVIES · TOP RATED",
        "SERIES · RECENT",
        "SERIES · POPULAR",
        "SERIES · TOP RATED"
    )

    /**
     * The brand's OWN catalog, in three orders per media type.
     *
     * A service whose watch-provider catalog is thin - ESPN+ is the reported
     * case, since TMDB lists almost none of its live sports as movies or
     * shows - would otherwise draw almost all of its screen from six provider
     * rails that have little to say. The three orders of what the brand
     * produced (its network/company discover: 30-for-30 films and ESPN
     * originals for that entry) are the dimensions that actually have depth.
     *
     * The third segment is the order and defaults to RECENT, so the original
     * two-segment titles ("ORIGINALS · SERIES") still parse to what they always
     * meant.
     */
    private val ORIGINALS_RAIL_TITLES = listOf(
        "ORIGINALS · SERIES · RECENT",
        "ORIGINALS · SERIES · POPULAR",
        "ORIGINALS · SERIES · TOP RATED",
        "ORIGINALS · MOVIES · RECENT",
        "ORIGINALS · MOVIES · POPULAR",
        "ORIGINALS · MOVIES · TOP RATED"
    )

    /**
     * Service-page rails. The six provider rails cover everything streaming
     * on the service NOW; the ORIGINALS rails (network + company discover)
     * add everything the brand PRODUCED — including titles that have since
     * left the service and co-productions TMDB tags with the company but
     * never listed under the provider. Originals sections are inserted
     * FIRST (they are the identity of the page); provider rails follow.
     *
     * Both originals ids are optional and independent:
     *  - [networkOrCompanyId] + [networkIsCompany=false] → TV-only originals
     *    (network discover; a network id has no movie equivalent).
     *  - [originalsCompanyId] → full originals (company discover: movies +
     *    TV). When the header id IS the company (niche streamers), the
     *    network rail would duplicate it, so only the company rail runs.
     */
    suspend fun getInitialServiceSections(
        providerId: Int?,
        networkOrCompanyId: Int? = null,
        networkIsCompany: Boolean = false,
        originalsCompanyId: Int? = null,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> {
        // Both ORIGINALS titles are listed whether or not this page can serve
        // them: a page without the id returns an empty rail, which drops out of
        // the list exactly as the old build-a-list-and-filter-the-empties
        // assembly did, and the rails behind it keep their positions.
        val titles = buildList {
            addAll(ORIGINALS_RAIL_TITLES)
            addAll(SERVICE_RAIL_TITLES)
        }

        // Every service rail swallows its own failure (as it always has): one
        // unreachable discover query means that rail is missing from the page,
        // not that the whole service screen fails.
        return streamBrowseSections(titles, onSection, onFailedRails) { title, deepen ->
            runCatchingCancellable {
                // Originals and provider rails both go through
                // [getServiceRailPage] - the same entry point
                // [StudioViewModel.loadMoreSection] uses for a rail's second
                // page - so a rail's first page and its later pages take one
                // identical path.
                if (title.startsWith("ORIGINALS")) {
                    getServiceRailPage(
                        providerId = providerId,
                        title = title,
                        page = 1,
                        networkOrCompanyId = networkOrCompanyId,
                        networkIsCompany = networkIsCompany,
                        originalsCompanyId = originalsCompanyId,
                        deepen = deepen
                    )
                } else {
                    providerId
                        ?.let { getServiceRailPage(it, title, 1, deepen = deepen) }
                        ?: TagRailPage(emptyList(), false)
                }
            }.getOrDefault(TagRailPage(emptyList(), false, failed = true))
        }
    }

    suspend fun getServiceRailPage(
        providerId: Int?,
        title: String,
        page: Int,
        networkOrCompanyId: Int? = null,
        networkIsCompany: Boolean = false,
        originalsCompanyId: Int? = null,
        deepen: Boolean = true
    ): TagRailPage {
        if (apiKey.isBlank()) return TagRailPage(emptyList(), false)

        val parts = title.split("·").map { it.trim() }

        // ORIGINALS rails carry their media type in the SECOND segment and the
        // order in the third. Parsing the first segment as MOVIES/SERIES here
        // rejected every ORIGINALS title before its branch could run
        // (Drilldowns A3).
        if (parts.getOrNull(0)?.uppercase() == "ORIGINALS") {
            val isMoviesRail = when (parts.getOrNull(1)?.uppercase()) {
                "MOVIES" -> true
                "SERIES" -> false
                else -> return TagRailPage(emptyList(), false)
            }
            // The third segment is the ORDER, and RECENT is the default: the
            // two-segment spelling this used to be called with still means the
            // newest-first originals rail. POPULAR and TOP RATED are the extra
            // dimensions a service with a thin provider catalog needs (see
            // [ORIGINALS_RAIL_TITLES]).
            val chart = when (parts.getOrNull(2)?.uppercase()) {
                "POPULAR" -> "POPULAR"
                "TOP RATED", "TOP_RATED" -> "TOP RATED"
                else -> "RECENT"
            }
            // A company id discovers movies AND TV; a network id is TV-only.
            val companyId = when {
                isMoviesRail -> originalsCompanyId ?: networkOrCompanyId?.takeIf { networkIsCompany }
                networkIsCompany -> networkOrCompanyId
                else -> originalsCompanyId
            }
            if (companyId != null) {
                val railTitle = (if (isMoviesRail) "MOVIES" else "SERIES") + " \u00B7 " + chart
                return getCompanyRailPage(companyId, railTitle, page, deepen)
            }
            // A network id only discovers series: a MOVIES originals rail drops
            // honestly rather than borrowing the network's series catalog.
            if (!isMoviesRail && !networkIsCompany && networkOrCompanyId != null) {
                return getNetworkRailPage(
                    networkOrCompanyId,
                    "SERIES \u00B7 " + chart,
                    page,
                    null,
                    deepen
                )
            }
            return TagRailPage(emptyList(), false)
        }

        val mediaType = when (parts.getOrNull(0)?.uppercase()) {
            "MOVIES" -> "movie"
            "SERIES" -> "tv"
            else -> return TagRailPage(emptyList(), false)
        }
        val mode = when (parts.getOrNull(1)?.uppercase()) {
            "RECENT" -> "recent"
            "POPULAR" -> "popular"
            "TOP RATED" -> "voted"
            else -> return TagRailPage(emptyList(), false)
        }

        val result = getProviderRailPage(
            mode = mode,
            mediaType = mediaType,
            providerId = providerId,
            networkOrCompanyId = null,
            networkIsCompany = false,
            page = page,
            deepen = deepen
        )
        val filtered =
            if (isDigitalFilterEnabled()) {
                filterByHomeAvailability(result.items) { it.item.id to it.mediaType }
            } else {
                result.items
            }
        return kidsFilterPage(
            TagRailPage(
                filtered,
                result.hasMore,
                nextPage = result.nextPage,
                // Same as the decade rails: a provider rail that could not be
                // fetched says so rather than reading as an empty rail.
                failed = result.failed,
                partial = result.partial
            )
        )
    }

    /** [searchPersonOrNull] for collections. */
    suspend fun searchCollectionPageOrNull(
        query: String,
        page: Int = 1
    ): TmdbSearchCollectionResponse? {
        if (apiKey.isBlank()) return null
        val language = browseLanguage()
        return runCatchingCancellable {
            api.searchCollection(query, apiKey, page = page).let { response ->
                if (language == null) {
                    response
                } else {
                    response.copy(
                        results = response.results.filter {
                            it.originalLanguage.isNullOrBlank() ||
                                it.originalLanguage.equals(language, ignoreCase = true)
                        }
                    )
                }
            }
        }.getOrNull()
    }

    suspend fun searchCollectionOrNull(query: String): List<TmdbSearchCollectionResult>? =
        searchCollectionPageOrNull(query)?.results

    suspend fun searchCollection(query: String): List<TmdbSearchCollectionResult> =
        searchCollectionOrNull(query).orEmpty()

    suspend fun getByGenre(
        genreId: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> =
        getInitialGenreSections(genreId, onSection, onFailedRails)

    suspend fun getByKeyword(
        keywordId: Int,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> =
        getInitialKeywordSections(keywordId, onSection, onFailedRails)

    suspend fun getByNetwork(
        networkId: Int,
        companyId: Int? = null,
        onSection: (suspend (Int, StudioSection) -> Unit)? = null,
        onFailedRails: ((Int) -> Unit)? = null
    ): List<StudioSection> =
        getInitialNetworkSections(networkId, companyId, onSection, onFailedRails)

    /**
     * Logo candidates, in id order, for a network or company page that has no
     * artwork of its own; see [watchProviderLogoUrl]. Null until the registry
     * is fetched successfully, which is once per process.
     */
    private val watchProviderLogosByRegion =
        ConcurrentHashMap<String, Map<Int, String>>()

    /**
     * Every transparent clear-logo the header may draw for a studio, network
     * or streaming service, best first.
     *
     * A LIST rather than one URL, because the best-ranked mark is not always
     * drawable: TMDB ships some networks only as a plate the header reads as
     * blank, or as a 1x1 stub, and the screen walks past those to the next
     * candidate (see BrandLogo). The candidates, in order:
     *
     *  1. the entity's own logos, in its own ID space (a network id is not a
     *     company id) - see [brandIdSpaces] for why the other space is offered
     *     second rather than not at all;
     *  2. the SAME BRAND's other entity, where the caller knows one. A service
     *     chip carries its brand's production company alongside its
     *     network/company id (see BrowseHomeShortcut), and that company entry
     *     is often the one TMDB gave a mark to;
     *  3. the same NUMBER in the other space, and only when the two entries
     *     really are one brand (see [entityNamesMatch]). The number alone
     *     means nothing - 41 is TNT as a network and Orion Pictures as a
     *     company, 76 is E! and Zentropa Entertainments - so an unverified
     *     twin is how an unrelated studio's mark ended up on a network whose
     *     own artwork the header rejects;
     *  4. for a service whose brand has no entity artwork at all (The Roku
     *     Channel, Plex, ALLBLK, fuboTV, Xumo Play), the logo TMDB holds for
     *     its WATCH PROVIDER - the only place that brand mark lives;
     *  5. failing all of that, the brand's own name looked up as a company
     *     page. TMDB carries one studio under several ids and the artwork
     *     often sits on a different one: the app's Dimension Films (147786)
     *     has nothing, while 7405 and 51166 hold the mark. This is the step
     *     the catalogue used to do by hand. An exact-or-contained name match
     *     is required, so a search result cannot put another brand's logo on
     *     the page.
     *
     * Every step is cheap before it is reached and only runs when the ones
     * above it came back empty, so a page whose own artwork is real pays for
     * nothing but that first read.
     */
    suspend fun getEntityLogoUrls(
        entityId: Int,
        isNetwork: Boolean,
        providerId: Int? = null,
        /** The brand's own name, for the twin check and the name search. */
        name: String? = null,
        /** The brand's production company, when the caller holds one. */
        originalsCompanyId: Int? = null
    ): List<String> {
        if (apiKey.isBlank()) return emptyList()

        // The RESOLVED list, cached at this boundary so both callers (the Studio
        // header and the Browse shortcut art) pay for one walk rather than one
        // each per screen load. Key, TTLs and the failure rule live in
        // EntityLogoCache.kt; this owns the layers.
        val key = entityLogoCacheKey(
            entityId = entityId,
            isNetwork = isNetwork,
            providerId = providerId,
            originalsCompanyId = originalsCompanyId,
            name = name
        )
        val now = System.currentTimeMillis()

        var sharedFetch: CompletableDeferred<List<String>>? = null
        var ownFetch: CompletableDeferred<List<String>>? = null

        entityLogoMutex.withLock {
            entityLogoMemory[key]?.let { (fetchedAt, urls) ->
                if (entityLogoMemoryEntryIsFresh(now - fetchedAt)) return urls
                entityLogoMemory.remove(key)
            }

            // The key already carries the versioned disk prefix (see
            // entityLogoCacheKey), so the memory key and the disk row key are the
            // same string - one spelling, bumped in one place.
            val diskCached = runCatchingCancellable {
                tmdbJsonCacheDao.getByKey(key)
            }.getOrNull()
            if (diskCached != null) {
                val parsed = parseJsonOffMain(entityLogoJsonAdapter, diskCached.json)
                if (
                    parsed != null &&
                    entityLogoDiskEntryIsFresh(now - diskCached.updatedAt, parsed)
                ) {
                    entityLogoMemory[key] = now to parsed
                    return parsed
                }
            }

            entityLogoInFlight[key]?.let { pending ->
                sharedFetch = pending
                return@withLock
            }

            // A walk that just FAILED answers nothing, and this is the marker
            // that stops it being re-walked on every screen load while the
            // network is bad. Short (one hour, see EntityLogoCache) and
            // separate from the success rows: it can suppress a repeat walk, it
            // can never be mistaken for a proven logo-less answer, and it never
            // extends itself. After the in-flight join so a caller that arrives
            // while a walk is running still shares its result.
            if (entityLogoFailureIsFresh(key, now)) return emptyList()

            val registered = CompletableDeferred<List<String>>()
            entityLogoInFlight[key] = registered
            ownFetch = registered
        }

        sharedFetch?.let { return it.await() }
        val deferred = ownFetch ?: return emptyList()

        // One attempt tracker for the whole resolution: the steps swallow their
        // own failures (that is the fail-soft contract), so the cache has to be
        // TOLD whether anything failed rather than infer it from an empty list.
        // A failed attempt caches nothing - the next screen load retries, as
        // today - while a genuine "TMDB has no artwork for this brand" caches
        // its empty answer under the short negative TTL.
        val attempt = EntityLogoAttempt()
        val resolved: List<String> = try {
            resolveEntityLogoUrls(
                entityId = entityId,
                isNetwork = isNetwork,
                providerId = providerId,
                name = name,
                originalsCompanyId = originalsCompanyId,
                attempt = attempt
            )
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            abandonEntityLogoFetch(key, deferred)
            throw cancellation
        } catch (error: Throwable) {
            attempt.failed = true
            emptyList()
        }

        val cacheable = !attempt.failed
        val fetchedAt = System.currentTimeMillis()
        try {
            entityLogoMutex.withLock {
                if (cacheable) {
                    entityLogoMemory[key] = fetchedAt to resolved
                    pruneEntityLogoMemory(fetchedAt)
                }
                deferred.complete(resolved)
                entityLogoInFlight.remove(key)
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            abandonEntityLogoFetch(key, deferred)
            throw cancellation
        }

        if (cacheable) {
            runCatchingCancellable {
                cacheJson(
                    key,
                    serializeOffMain(entityLogoJsonAdapter, resolved),
                    fetchedAt
                )
                // Artwork that arrived inside the marker's hour must not stay
                // hidden by a standing marker for the rest of it. A delete that
                // fails is swallowed: the marker expires on its own.
                tmdbJsonCacheDao.deleteByKeys(listOf(entityLogoFailureKey(key)))
            }
        } else {
            // The marker records THIS failure's answer - nothing - for an hour,
            // under a key of its own so the success rows stay empty rather than
            // holding an outage. Its value is the fetch time, for diagnostics;
            // freshness reads the row's `updatedAt`.
            runCatchingCancellable {
                cacheJson(
                    entityLogoFailureKey(key),
                    fetchedAt.toString(),
                    fetchedAt
                )
            }
        }

        return resolved
    }

    /**
     * Whether a failed walk for [key] was recorded inside [ENTITY_LOGO_FAILURE_TTL_MS].
     *
     * Absent, unreadable or expired counts as no marker: the brand walks, which
     * is what a brand that was never resolved does anyway.
     */
    private suspend fun entityLogoFailureIsFresh(key: String, now: Long): Boolean {
        val marker = runCatchingCancellable {
            tmdbJsonCacheDao.getByKey(entityLogoFailureKey(key))
        }.getOrNull() ?: return false
        return entityLogoFailureMarkerIsFresh(now - marker.updatedAt)
    }

    /**
     * One entity-logo resolution: the five fallback steps, unchanged.
     *
     * [attempt] records whether any step FAILED (as opposed to answered
     * nothing), which is the one thing [getEntityLogoUrls]' cache needs and the
     * return value cannot say.
     */
    private suspend fun resolveEntityLogoUrls(
        entityId: Int,
        isNetwork: Boolean,
        providerId: Int?,
        name: String?,
        originalsCompanyId: Int?,
        attempt: EntityLogoAttempt
    ): List<String> {
        val spaces = brandIdSpaces(isNetwork)
        val twinSpace = spaces.getOrNull(1)

        // The brand's name, read once and only if a step needs it: callers with
        // a route or chip label hand it over for free, and a caller without one
        // pays a single entity read - and only when a fallback got that far.
        var brandName = name?.takeIf { it.isNotBlank() }
        suspend fun brand(): String? {
            if (brandName == null) {
                val detail = getEntityDetail(entityId, isNetwork)
                // A detail read that answered nothing leaves the name steps
                // unproven, so the resolution may not be cached as "no artwork".
                if (detail == null) attempt.failed = true
                brandName = detail?.name
            }
            return brandName
        }

        val candidates = buildList {
            addAll(
                entityLogoUrls(entityId, company = spaces.first().isCompany, attempt = attempt)
            )

            if (originalsCompanyId != null && originalsCompanyId != entityId) {
                addAll(entityLogoUrls(originalsCompanyId, company = true, attempt = attempt))
            }

            if (twinSpace != null) {
                val twin = entityLogoUrls(
                    entityId,
                    company = twinSpace.isCompany,
                    attempt = attempt
                )
                if (twin.isNotEmpty()) {
                    val twinDetail = getEntityDetail(
                        entityId,
                        twinSpace == BrandIdSpace.NETWORK
                    )
                    if (twinDetail == null) attempt.failed = true
                    val twinName = twinDetail?.name
                    // Same brand or nothing: the two id spaces are numbered
                    // independently, so the number alone proves no relation.
                    if (entityNamesMatch(brand(), twinName)) addAll(twin)
                }
            }
        }.distinct()

        if (candidates.isNotEmpty()) return candidates

        providerId?.let { id ->
            val providerLogo = runCatchingCancellable {
                listOfNotNull(watchProviderLogoUrl(id, attempt))
            }
                .onFailure { attempt.failed = true }
                .getOrDefault(emptyList())
            if (providerLogo.isNotEmpty()) return providerLogo
        }

        val sibling = brand()?.let { label ->
            companyLogosByName(label, setOfNotNull(entityId, originalsCompanyId), attempt)
        }.orEmpty()
        return sibling
    }

    /**
     * Whether any step of ONE entity-logo resolution failed.
     *
     * The steps are fail-soft by contract - an outage contributes an empty list
     * and the next step is tried - so the RETURN value cannot distinguish "TMDB
     * holds no artwork for this brand" from "the images call failed". The cache
     * must: pinning an outage for the negative TTL is exactly the mistake the
     * hero cache's MobLand note records.
     */
    private class EntityLogoAttempt {
        @Volatile var failed = false
    }

    /**
     * Releases an abandoned resolution's slot, un-cancellably.
     *
     * The cleanup itself suspends on the same mutex, and this runs from a
     * CANCELLATION handler - where a plain withLock would throw at once and
     * leave the map entry and the deferred exactly as they were, so every later
     * caller for that key awaited it forever.
     */
    private suspend fun abandonEntityLogoFetch(
        key: String,
        deferred: CompletableDeferred<List<String>>
    ) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            entityLogoMutex.withLock { entityLogoInFlight.remove(key) }
            // Unblock anyone sharing this fetch with a miss rather than a
            // cancellation they did not ask for.
            deferred.complete(emptyList())
        }
    }

    /**
     * Keeps [entityLogoMemory] bounded: expired entries go first, then the
     * oldest-fetched remainder. Called with the mutex held.
     */
    private fun pruneEntityLogoMemory(now: Long) {
        if (entityLogoMemory.size <= ENTITY_LOGO_MEMORY_MAX_ENTRIES) return
        entityLogoMemory.entries.removeAll {
            now - it.value.first >= ENTITY_LOGO_MEMORY_TTL_MS
        }
        if (entityLogoMemory.size <= ENTITY_LOGO_MEMORY_MAX_ENTRIES) return
        entityLogoMemory.entries
            .sortedBy { it.value.first }
            .take(entityLogoMemory.size - ENTITY_LOGO_MEMORY_MAX_ENTRIES)
            .forEach { entityLogoMemory.remove(it.key) }
    }

    /**
     * The mark TMDB holds on a DIFFERENT company page for the same brand.
     *
     * TMDB's company ids are full of duplicates - one studio filed two or
     * three times, with the logo uploaded to whichever entry a contributor
     * happened to pick - so a brand with no artwork of its own can still have
     * a mark one search away. Only an exact or contained name match counts
     * (see [entityNamesMatch]), and the ids the caller already tried are left
     * out, so this can never hand back the page it was asked about.
     */
    private suspend fun companyLogosByName(
        brand: String,
        excludeIds: Set<Int>,
        attempt: EntityLogoAttempt
    ): List<String> {
        val query = brand.trim()
        if (query.isBlank()) return emptyList()

        val results = runCatchingCancellable {
            api.searchCompany(query, apiKey).results
        }
            .onFailure { attempt.failed = true }
            .getOrDefault(emptyList())

        // A handful of candidates, not the whole page: the duplicates TMDB
        // holds for one studio sit at the top of its own relevance ranking, and
        // a brand nobody uploaded artwork for must not cost twenty reads. The
        // search itself is one request; everything after it is guarded by the
        // name match.
        var checked = 0
        for (result in results) {
            if (result.id in excludeIds) continue
            if (!entityNamesMatch(brand, result.name)) continue
            if (checked++ >= MAX_BRAND_NAME_CANDIDATES) break
            val logos = entityLogoUrls(result.id, company = true, attempt = attempt)
            if (logos.isNotEmpty()) return logos
        }
        return emptyList()
    }

    /**
     * The top title of one browse dimension, for a tile's backdrop: a single
     * discover page, filtered by the dimension the shortcut names.
     *
     * One page on purpose. A tile is a shortcut, not a screen: the genre /
     * network / decade page behind it resolves its own rails when it opens,
     * and paying a screen's worth of discover calls here would put that work
     * in front of the first frame of Home. The popularity sort plus the same
     * vote floor the browse rails use keeps an audience-less stub off the
     * tile, and only a result that actually carries a backdrop is worth
     * returning - the tile draws it full-bleed.
     */
    private suspend fun browseSpotlightItem(
        categoryKey: String,
        entryId: Int,
        providerId: Int?,
        networkOrCompanyId: Int?,
        networkIsCompany: Boolean
    ): TmdbDiscoverItem? {
        if (apiKey.isBlank()) return null

        // Exactly ONE dimension filter is set: TMDB ANDs a discover's filters,
        // and a service that carries both a watch-provider id and a brand id
        // would then ask for titles on the service AND made by the brand,
        // which is a different (and much smaller) shelf than either. The
        // provider id wins where there is one, matching the screen's rails.
        val withCompanies =
            when {
                categoryKey == "studios" -> entryId.toString()

                categoryKey == "services" &&
                    providerId == null &&
                    networkIsCompany ->
                    (networkOrCompanyId ?: entryId).toString()

                else -> null
            }

        val withNetworks =
            if (
                categoryKey == "services" &&
                providerId == null &&
                !networkIsCompany
            ) {
                (networkOrCompanyId ?: entryId).toString()
            } else {
                null
            }

        return runCatchingCancellable {
            api.discoverMovieGeneric(
                apiKey = apiKey,
                page = 1,
                sortBy = "popularity.desc",
                voteCountGte = 50,
                withGenres =
                    entryId.toString().takeIf { categoryKey == "genres" },
                withKeywords =
                    entryId.toString().takeIf { categoryKey == "keywords" },
                withCompanies = withCompanies,
                withNetworks = withNetworks,
                withWatchProviders =
                    providerId?.toString().takeIf { categoryKey == "services" },
                watchRegion = selectedRegion().takeIf { categoryKey == "services" },
                primaryReleaseDateGte =
                    "$entryId-01-01".takeIf { categoryKey == "decades" },
                primaryReleaseDateLte =
                    "${entryId + 9}-12-31".takeIf { categoryKey == "decades" }
            ).results
                .firstOrNull { !it.backdropPath.isNullOrBlank() }
        }.getOrNull()
    }

    /**
     * The artwork a Home Browse shortcut's tile - and the hero above it -
     * should draw, resolved in the shortcut's OWN dimension.
     *
     * A browse chip carries no manifest and no curated art: the browse
     * browser's chips are text, and the destination screen resolves its own
     * header. So the tile is given what that screen shows first - one
     * spotlight title from the dimension itself (a genre's most popular, a
     * studio's, a decade's, a service's, a keyword's) - as its backdrop. A
     * service or a studio additionally draws its BRAND mark over that backdrop,
     * the same rule the studio screen's header follows (see
     * [getEntityLogoUrls]). A genre, a keyword or a decade draws nothing over it
     * and says its own name instead: the spotlight title's wordmark is not that
     * category's name, and standing it in for one put a Spider-Man logo on the
     * Adventure tile and across the hero while the viewer scrolled Genres or
     * Decades. A collection needs neither, because it has artwork of its own
     * (see [getCollection]).
     *
     * Failure-tolerant throughout: a shortcut TMDB has no art for comes back
     * with null fields (or as null), and the tile keeps the name it draws today
     * rather than showing a blank card.
     */
    suspend fun getBrowseShortcutArt(
        categoryKey: String,
        entryId: Int,
        providerId: Int? = null,
        networkOrCompanyId: Int? = null,
        networkIsCompany: Boolean = false,
        name: String? = null,
        originalsCompanyId: Int? = null
    ): BrowseShortcutArt? {
        if (apiKey.isBlank()) return null

        var backdropUrl: String? = null
        var clearlogoUrl: String? = null
        var clearlogoUrls: List<String> = emptyList()

        if (categoryKey == "collections") {
            val collection = getCollection(entryId)
            backdropUrl =
                collection?.backdropPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { BACKDROP_BASE + it }
                    ?: collection?.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { POSTER_BASE + it }
        } else {
            val spotlight = browseSpotlightItem(
                categoryKey = categoryKey,
                entryId = entryId,
                providerId = providerId,
                networkOrCompanyId = networkOrCompanyId,
                networkIsCompany = networkIsCompany
            )

            // The spotlight still is the tile's and the hero's backdrop - a
            // category does reach the catalog through titles, so one of its
            // popular ones is what the card has to show - and deliberately ONLY
            // the backdrop. The spotlight's wordmark used to be taken here as
            // the tile's clearlogo, which is what put a Spider-Man logo on the
            // Adventure tile: a category's identity is its name, not one
            // title's, so nothing title-shaped is borrowed here.
            if (spotlight != null) {
                backdropUrl =
                    spotlight.backdropPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { BACKDROP_BASE + it }
            }
        }

        // The only clearlogo a browse shortcut has: a service's or a studio's
        // own brand mark (see [getEntityLogoUrls]). Nothing else may lend a
        // title's wordmark to a category that owns no mark.
        if (categoryKey == "services" || categoryKey == "studios") {
            // The WHOLE ranked list, not just its head: the tile and the hero
            // walk it past marks that cannot be drawn on a dark surface
            // (BrandMarkLogo), and a service whose top mark is a blank plate
            // then still gets one of its own.
            val brandCandidates = runCatchingCancellable {
                getEntityLogoUrls(
                    entityId = networkOrCompanyId ?: entryId,
                    isNetwork = categoryKey == "services" && !networkIsCompany,
                    providerId = providerId,
                    // The chip's own label and production company: the name
                    // is what lets a twin be verified, and the company id is
                    // the brand's other entity TMDB may have given the mark
                    // to (see getEntityLogoUrls).
                    name = name,
                    originalsCompanyId = originalsCompanyId
                )
            }.getOrDefault(emptyList())

            if (brandCandidates.isNotEmpty()) {
                clearlogoUrls = brandCandidates
                clearlogoUrl = brandCandidates.first()
            }
        }

        if (backdropUrl == null && clearlogoUrl == null) return null

        return BrowseShortcutArt(
            backdropUrl = backdropUrl,
            clearlogoUrl = clearlogoUrl,
            clearlogoUrls = clearlogoUrls
        )
    }

    /**
     * One entity's ranked logo URLs (company or network space), best first,
     * with marks too small to draw filtered out.
     */
    private suspend fun entityLogoUrls(
        entityId: Int,
        company: Boolean,
        attempt: EntityLogoAttempt
    ): List<String> {
        val fetched = runCatchingCancellable {
            if (company) {
                api.getCompanyImages(entityId, apiKey).logos
            } else {
                api.getNetworkImages(entityId, apiKey).logos
            }
        }
            .onFailure { attempt.failed = true }
            .getOrDefault(emptyList())

        val ranked = fetched
            .filter { !it.filePath.isNullOrBlank() }
            // Junk stubs, which would otherwise win on their dimensions alone:
            // TNT's network entry is one 1x1 pixel. Dropping them is what lets
            // the entity's other marks - or its twin's - be offered at all.
            .filter {
                (it.width ?: 0) >= MIN_LOGO_PIXELS && (it.height ?: 0) >= MIN_LOGO_PIXELS
            }
            .sortedWith(
                compareByDescending<TmdbCompanyLogo> { it.iso6391 == "en" }
                    .thenByDescending { it.iso6391 == null }
                    .thenByDescending { it.voteAverage ?: 0.0 }
                    .thenByDescending { it.width ?: 0 }
            )
        if (ranked.isEmpty()) return emptyList()

        // An English logo first, then the highest-voted, widest one - except
        // that a solid filled badge (ABC's top-voted logo is a filled disc)
        // whitens into an anonymous circle, so when the top-ranked mark is one
        // and the entity offers a letterform too, the letterform goes first
        // and the badge is kept as the last resort.
        val ordered = if (ranked.first().filePath?.let { isSolidBadge(it) } == true) {
            ranked.drop(1) + ranked.first()
        } else {
            ranked
        }
        return preferWideWordmark(ordered).map { LOGO_BASE + it.filePath }
    }

    /**
     * Promotes a wide wordmark above a square-ish icon.
     *
     * A brand's mark is frequently filed twice - the ICON alone (Peacock's
     * colorful dots, a stand-alone glyph) and the wide wordmark lockup - and
     * the icon can win the ranking on its vote average. Drawn on a tile or in
     * the Home hero, the icon is a fragment of the logo: Peacock showed its
     * row of dots and no name. When the current head is clearly square and some
     * candidate is clearly wide, the wide one leads. Ties, single-candidate
     * lists, and lists already headed by a wide mark are returned untouched, so
     * the common case costs nothing and changes nothing.
     */
    private fun preferWideWordmark(
        ranked: List<TmdbCompanyLogo>
    ): List<TmdbCompanyLogo> {
        val head = ranked.firstOrNull() ?: return ranked
        if (markAspect(head) >= SQUARE_MARK_MAX_ASPECT) return ranked
        val wide = ranked.firstOrNull { markAspect(it) >= WIDE_MARK_MIN_ASPECT }
            ?: return ranked
        return listOf(wide) + ranked.filterNot { it === wide }
    }

    /** A mark's width/height, or 0 when TMDB reported no dimensions. */
    private fun markAspect(logo: TmdbCompanyLogo): Float {
        val width = logo.width ?: return 0f
        val height = logo.height ?: return 0f
        return if (height <= 0) 0f else width.toFloat() / height
    }

    /**
     * The logo TMDB holds for a US watch provider, or null when the registry
     * has none for it.
     *
     * The provider registry is what drives every "where to watch" row, and its
     * entry carries the brand's own mark - the only source for a streamer whose
     * company/network pages have no artwork at all. Both media types are read
     * because a service can be listed under one and not the other (fuboTV is
     * TV-only, ALLBLK movie-and-TV).
     *
     * Memoized for the session: this changes about as often as TMDB adds a
     * service. A failure is not cached, so it can be retried.
     */
    private suspend fun watchProviderLogoUrl(
        providerId: Int,
        attempt: EntityLogoAttempt? = null
    ): String? {
        val region = selectedRegion()
        watchProviderLogosByRegion[region]?.let { cached ->
            return cached[providerId]?.let { LOGO_BASE + it }
        }
        val byId = mutableMapOf<Int, String>()
        listOf(true, false).forEach { movie ->
            val results = runCatchingCancellable {
                if (movie) api.getWatchProvidersMovie(region, apiKey).results
                else api.getWatchProvidersTv(region, apiKey).results
            }
                .onFailure { attempt?.failed = true }
                .getOrDefault(emptyList())
            results.forEach { provider ->
                provider.logoPath?.takeIf { it.isNotBlank() }?.let { path ->
                    byId[provider.providerId] = path
                }
            }
        }
        if (byId.isNotEmpty()) watchProviderLogosByRegion[region] = byId
        return byId[providerId]?.let { LOGO_BASE + it }
    }

    /**
     * True when the logo is a solid filled badge - a near-square mark with most
     * of its bounding box opaque (ABC's top-voted logo is a filled disc).
     * White-tinted on the dark header these read as an anonymous circle, so the
     * ranking demotes them when a letterform option exists. Downloads a w185
     * thumbnail (a few KB) for the path it is asked about; any failure returns
     * false (keep the pick).
     */
    private suspend fun isSolidBadge(filePath: String): Boolean = runCatchingCancellable {
        // Network + decode must stay off the caller's (Main) dispatcher.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val request = okhttp3.Request.Builder()
                .url("https://image.tmdb.org/t/p/w185$filePath")
                .build()
            // One call the meter counts as `tmdb` but the gate never sees: this
            // is TMDB's IMAGE host, not the API, so there is no 429 park to
            // honour here (the park is the API's). Counted by hand so the leg
            // line still sums to `calls: tmdb=` instead of silently losing
            // this small slice (F0, spec 2026-11-30).
            TmdbLegMeter.record(TmdbLegMeter.OTHER)
            TmdbRepository.sharedOkHttpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                val bytes = response.body?.bytes() ?: return@withContext false
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size
                ) ?: return@withContext false
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                if (pixels.isEmpty()) return@withContext false
                var opaque = 0
                for (pixel in pixels) {
                    if (((pixel ushr 24) and 0xFF) > 200) opaque++
                }
                val coverage = opaque.toFloat() / pixels.size
                val aspect = bitmap.width.toFloat() / bitmap.height
                coverage > 0.80f && aspect in 0.70f..1.40f
            }
        }
    }.getOrDefault(false)

    /** Company/network metadata (description, headquarters, origin country). */
    suspend fun getEntityDetail(entityId: Int, isNetwork: Boolean): TmdbCompanyDetail? {
        if (apiKey.isBlank()) return null

        if (isNetwork) {
            // Identity includes the entity KIND: network 41 and company 41 are
            // different brands, so a missing network page returns null rather
            // than showing company 41's name/description (Drilldowns F4).
            val networkDetail = runCatchingCancellable {
                api.getNetworkDetail(entityId, apiKey)
            }.getOrNull()
            return networkDetail?.takeIf { !it.name.isNullOrBlank() }
        }
        return runCatchingCancellable { api.getCompanyDetail(entityId, apiKey) }.getOrNull()
    }

    /** Blank-key truth for drilldown screens: unconfigured is not "nothing found". */
    fun isTmdbConfigured(): Boolean = apiKey.isNotBlank()

    /**
     * The collection's TRUE total from the unfiltered raw payload, for the
     * header's total/filtered count (Drilldowns F4). Null when the read failed.
     */
    suspend fun getCollectionTotalCount(collectionId: Int): Int? =
        cachedCollectionRaw(collectionId)?.parts?.size

    private fun imdbResolutionKey(tmdbId: Int, type: String): String {
        return "${normalizeType(type)}::$tmdbId"
    }

    private fun normalizeType(type: String): String =
        normalizeMediaType(type)

    companion object {

        internal data class KidsCertMemoEntry(
            val allowed: Boolean,
            val atMs: Long
        )

        /** C1: process-wide cert memo keyed by ceiling + id + canonical type. */
        internal val kidsCertMemo = ConcurrentHashMap<String, KidsCertMemoEntry>()
        internal const val KIDS_CERT_MEMO_TTL_MS = 10 * 60 * 1000L

        internal fun kidsCertMemoTtlHit(key: String): Boolean? {
            val entry = kidsCertMemo[key] ?: return null
            return if (System.currentTimeMillis() - entry.atMs <= KIDS_CERT_MEMO_TTL_MS) {
                entry.allowed
            } else {
                kidsCertMemo.remove(key)
                null
            }
        }

        /**
         * How many answered verdicts the session memo holds before it is
         * dropped. Well past the couple of thousand titles a long session's
         * rows can contain, so the clear is a backstop against an endless
         * scroll, not a working limit.
         */
        private const val HOME_AVAILABILITY_VERDICTS_MAX = 4096

        /**
         * The media type every TMDB call - and every key derived from one - is
         * filed under.
         *
         * Shared rather than duplicated: the landscape artworks on Home and in
         * the KB folders key their entries on this, and a reader spelling it
         * differently from the writer finds nothing. That failure is silent and
         * shows up only for the titles an add-on happens to type oddly ("tv",
         * "anime.series"), which is exactly how two normalizers lived here long
         * enough to disagree.
         */
        internal fun normalizeMediaType(type: String): String {
            return when (type.lowercase().trim()) {
                "movie", "anime.movie" -> "movie"
                "series", "show", "tv", "anime", "anime.series" -> "series"
                else -> type.lowercase().trim()
            }
        }

        @Volatile
        private var instance: TmdbRepository? = null

        /**
         * Process-wide instance. Context is only used on first construction
         * (applicationContext is retained); afterwards it is ignored, so
         * passing an Activity context from any call site is leak-safe.
         */
        fun getInstance(context: Context): TmdbRepository =
            instance ?: synchronized(this) {
                instance ?: TmdbRepository(context).also { instance = it }
            }

        @Volatile
        private var sharedClient: OkHttpClient? = null

        /**
         * Lazily built, process-wide client for TMDB API traffic - the shared
         * base client itself, so TMDB reuses the sockets and threads every
         * other feature client in the process already holds open. Identical
         * configuration to a private builder (both are OkHttp defaults), just
         * one pool instead of two.
         */
        fun sharedOkHttpClient(): OkHttpClient =
            sharedClient ?: synchronized(this) {
                sharedClient ?: BaseHttpClient.get().also { sharedClient = it }
            }

        const val PROFILE_BASE = "https://image.tmdb.org/t/p/w185"
        const val BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280"
        const val BACKDROP_BASE_CARD = "https://image.tmdb.org/t/p/w780"
        const val POSTER_BASE = "https://image.tmdb.org/t/p/w500"
        const val POSTER_BASE_CARD = "https://image.tmdb.org/t/p/w342"
        /**
         * TMDB's master size for one still, for the few surfaces that draw a
         * backdrop across the whole frame - the player's loading splash, the
         * Detail hero, the Home hero. See [fullResBackdropUrl], which is how
         * they get here.
         *
         * Deliberately NOT the default: the Home and Detail heroes decode at
         * 1280x720 and use [backdropAtWidth] with [BACKDROP_BASE]; a rail card,
         * the BYW strip and the catalog grids draw at card size, where w1280
         * ([BACKDROP_BASE]) is already more pixels than the slot shows -
         * "original" there would be several times the bytes for detail nothing
         * draws.
         */
        const val BACKDROP_BASE_FULL = "https://image.tmdb.org/t/p/original"
        // w780, not original: company/network logo PNGs at "original" are
        // routinely 1500-2500px wide (hundreds of KB to a few MB). They
        // are drawn into a 360dp header slot and force-decoded in software
        // for the pixel analysis behind BrandLogo, so the original size
        // only made headers look logo-less for as long as the download
        // took.
        const val LOGO_BASE = "https://image.tmdb.org/t/p/w780"

        /** F7.7 (smoothness round 2): card-sized logo rung; hero/detail keep w780. */
        const val LOGO_CARD_BASE = "https://image.tmdb.org/t/p/w300"

        /**
         * [url] at full resolution, for a backdrop slot that fills the screen.
         *
         * Takes whatever a launch happens to carry, which is not one shape: a
         * bare TMDB path from an add-on meta or a history row, or an absolute
         * URL this app already resolved at some size - w1280 from a card's
         * backdrop, w780 from a still, w500 from a poster standing in for a
         * backdrop. Only the size segment changes, never the file, so the
         * caller does not have to know which of those it was handed.
         *
         * Anything that is not TMDB's own image host is returned untouched: a
         * fanart.tv or add-on CDN URL is not ours to resize, and rewriting its
         * host would turn working art into a 404. A blank or absent URL stays
         * null, the same as everywhere else an image URL is absent.
         */
        fun fullResBackdropUrl(url: String?): String? =
            backdropAtWidth(url, BACKDROP_BASE_FULL)

        /**
         * A TMDB backdrop at one of the size rungs, for the request that draws
         * it rather than for the URL that gets stored or handed on.
         *
         * The Home and Detail heroes decode at 1280x720, so downloading
         * `original` only spends bytes on pixels Coil immediately throws away.
         * The player's loading splash chooses its own rung from the device's
         * memory tier (see AutoPlayLoadSplash).
         */
        fun backdropAtWidth(url: String?, base: String = BACKDROP_BASE): String? =
            tmdbAtWidth(url, base)

        /**
         * A landscape card's backdrop at the w780 rung: the 210dp card is at
         * most 735px even on a phone, so w1280 spent bytes on pixels the card
         * never drew. Non-TMDB URLs pass through untouched.
         */
        fun cardBackdropUrl(url: String?): String? =
            tmdbAtWidth(url, BACKDROP_BASE_CARD)

        /**
         * A poster at the rung the request's pixel width needs: w342 is enough
         * for a TV's 248px poster slot, while a phone's 341-434px slot keeps
         * w500 so the decode is never upscaled. A zero/unknown width keeps the
         * safe w500 rung.
         */
        fun cardPosterUrl(url: String?, widthPx: Int = 0): String? =
            tmdbAtWidth(
                url,
                if (widthPx in 1..342) POSTER_BASE_CARD else POSTER_BASE
            )

        private fun tmdbAtWidth(url: String?, base: String): String? {
            val raw = url?.takeIf { it.isNotBlank() } ?: return null
            // A bare path: resolve it against the requested size.
            if (!raw.startsWith("http://") && !raw.startsWith("https://")) {
                return base + if (raw.startsWith("/")) raw else "/$raw"
            }
            // Already absolute, and ours: swap the size segment. Any other size
            // qualifies, not just w1280 - "original" on a URL that is already
            // at the target size rewrites to itself.
            return TMDB_IMAGE_SIZE.replaceFirst(raw, "$base/")
        }

        /**
         * The TMDB `file_path` inside [url], when [url] is one of TMDB's own
         * image URLs at some size: `"…/t/p/w780/abc.jpg"` -> `"/abc.jpg"`.
         *
         * The inverse of [fullResBackdropUrl]'s size rewrite, for a surface
         * that holds a URL rather than the `file_path` it was built from - a
         * search result's backdrop, an add-on's meta - and has to name that
         * image in a comparison against TMDB's own image list. The ranking a
         * card's backdrop is chosen by refuses to re-pick the image already on
         * screen (see [bestCardBackdropPath]), and that is a comparison of
         * paths: without this, a collection tile could be handed the very image
         * it is already drawing and read as "nothing better exists".
         *
         * Anything that is not TMDB's image host is null, and so is a URL with
         * nothing after its size segment. Both mean the caller has no path to
         * compare and must fall back to its own art rather than let an
         * unrelated image pass as "already on screen".
         */
        fun tmdbImagePath(url: String?): String? {
            val raw = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val size = TMDB_IMAGE_SIZE.find(raw) ?: return null
            val path = raw.substring(size.value.length)
            return path.takeIf { it.isNotBlank() }
                ?.let { if (it.startsWith("/")) it else "/$it" }
        }

        /** TMDB's image host plus its size segment - the part "original" replaces. */
        private val TMDB_IMAGE_SIZE = Regex("^https?://image\\.tmdb\\.org/t/p/[^/]+/")

        /**
         * The stub threshold, on both axes. TMDB carries a handful of
         * degenerate entries - TNT's network logo is one 1x1 pixel - that make
         * a brand look logo-less once the header has drawn them.
         *
         * Deliberately far below the size of a real mark: plenty of brands
         * publish nothing but a small, short-and-wide wordmark (REELZ at
         * 255x42, BET at 140x40, Angel Studios at 90x22) and they render
         * today, so a filter that removed them would be the bug. Only artwork
         * too small to be anything but a placeholder is dropped here; the
         * screen walks past an unreadable mark on its own.
         */
        private const val MIN_LOGO_PIXELS = 16

        /**
         * Aspect bounds for the icon-vs-wordmark choice in [preferWideWordmark].
         * A mark at or under the first is treated as an icon; a candidate at or
         * over the second is a wordmark. The gap is deliberate: only a clear
         * difference reorders the list.
         */
        private const val SQUARE_MARK_MAX_ASPECT = 1.25f
        private const val WIDE_MARK_MIN_ASPECT = 1.6f

        /** Company pages the brand-name fallback will read before giving up. */
        private const val MAX_BRAND_NAME_CANDIDATES = 5
        private const val MAX_IMDB_DISK_AGE_MS = 90L * 24L * 60L * 60L * 1000L
        private const val IN_FLIGHT_GRACE_MS = 30_000L

        private const val JSON_CACHE_WRITE_BATCH = 32
        private const val VERDICT_READ_CHUNK = 64

        /** A4: minimum spacing between memory-cache prune sweeps. */
        internal const val PRUNE_MIN_INTERVAL_MS = 5_000L
        private const val MAX_RESOLUTION_MISS_ENTRIES = 2_000
        private const val RESOLUTION_MISS_LOW_WATER = MAX_RESOLUTION_MISS_ENTRIES * 3 / 4

        /**
         * How many JSON-cache writes go by between budget checks. See
         * [TmdbRepository.cacheJson]: small enough that one session cannot
         * meaningfully overshoot the budget, large enough that the check
         * (which reads the table's whole size index) is invisible next to the
         * network fetches that produced those writes.
         */
        private const val JSON_CACHE_TRIM_EVERY_WRITES = 32
    }
}

/** Log tag for the lookup below. Ids and outcomes only - never the API key. */
private const val TAG = "TMDB_REPOSITORY"

/**
 * The find-then-detail hop, plus the one recovery a wrong catalog id needs.
 *
 * Why the recovery exists: a catalog can give a series the IMDb id of a movie -
 * PAW Patrol carried `tt3121722`, which is the Dino Movie's - and TMDB's
 * `/find?external_source=imdb_id` then answers with that movie in
 * `movie_results` and an empty `tv_results`. Taking only the requested type's
 * bucket therefore returned null on every open, deterministically, and the
 * catalog id got published as the "resolved" root. The right id (`57532`) is
 * undiscoverable from `tt3121722` by any amount of retrying or migration: the
 * only signal that can find it is the title's NAME.
 *
 * The recovery fires only on the wrong-type signal - the id exists on TMDB as
 * the OTHER type - and only with a name to search for. A truly unknown id is
 * left alone rather than guessed at, and an exact title match is required: a
 * fuzzy first result would be a new way to open the wrong title, which is the
 * bug this fixes. Misses are not cached by the caller, so a title TMDB has
 * under no type keeps today's behavior.
 *
 * It takes the api and key as parameters rather than reading them off the
 * repository so the JVM tests can drive every branch with a fake api; the
 * repository passes its own.
 */
internal suspend fun findAndFetchDetail(
    api: TmdbApiService,
    apiKey: String,
    externalId: String,
    externalSource: String,
    normalizedType: String,
    fallbackName: String? = null,
    full: Boolean = true,
    slimSeed: TmdbDetail? = null
): TmdbDetail? {
    TmdbLegMeter.recordFindCaller("enriched")
    val found =
        runCatchingCancellable { api.find(externalId, apiKey, externalSource) }.getOrNull()
            ?: return null
    val wanted = if (normalizedType == "series") found.tvResults else found.movieResults
    val other = if (normalizedType == "series") found.movieResults else found.tvResults
    wanted.firstOrNull()?.id?.let {
        return fetchTmdbDetail(api, apiKey, it, normalizedType, full, slimSeed)
    }

    // Wrong-type signal: the id exists on TMDB, but as the OTHER type - the
    // catalog id is wrong, not absent. (PAW Patrol: series request, tt3121722
    // sits in movie_results.) Recover by title instead of giving up.
    val name = fallbackName?.takeIf { it.isNotBlank() } ?: return null
    if (other.isEmpty()) return null // truly unknown, not wrong-typed: no guessing
    val results = runCatchingCancellable {
        if (normalizedType == "series") {
            api.searchTv(name, apiKey)
        } else {
            api.searchMovie(name, apiKey)
        }
    }.getOrNull()?.results ?: return null
    // Exact match only - never fuzzy. A miss keeps today's behavior.
    val match = results.firstOrNull {
        normalizeTitle(it.title ?: it.name) == normalizeTitle(name)
    } ?: return null
    Log.i(TAG, "wrong-type catalog id $externalId recovered by name as tmdb:${match.id}")
    return fetchTmdbDetail(api, apiKey, match.id, normalizedType, full, slimSeed)
}

/**
 * B2: merge the slim pieces a seeded full pass did not re-ask for. The seeded
 * record was never a full detail; only the missing-art fields come from it.
 */
internal fun TmdbDetail.mergeSlimSeed(seed: TmdbDetail): TmdbDetail = copy(
    images = images ?: seed.images,
    releaseDates = releaseDates ?: seed.releaseDates,
    contentRatings = contentRatings ?: seed.contentRatings
)

/**
 * The detail for one TMDB id.
 *
 * The unknown-type branch (anime, a custom collection, ...) tries series first
 * and then movie; both failures are silently swallowed because a missing detail
 * is a normal answer here, not an error.
 */
internal suspend fun fetchTmdbDetail(
    api: TmdbApiService,
    apiKey: String,
    tmdbId: Int,
    normalizedType: String,
    full: Boolean = true,
    slimSeed: TmdbDetail? = null
): TmdbDetail? {
    val tvAppend = if (full) TmdbAppend.TV_FULL else TmdbAppend.TV_SLIM
    val movieAppend = if (full) TmdbAppend.MOVIE_FULL else TmdbAppend.MOVIE_SLIM
    val tvAppendActual =
        if (full && slimSeed != null) TmdbAppend.TV_FULL_MINUS_SLIM else tvAppend
    val movieAppendActual =
        if (full && slimSeed != null) TmdbAppend.MOVIE_FULL_MINUS_SLIM else movieAppend
    val detail = if (normalizedType == "series") {
        runCatchingCancellable {
            api.getTv(tmdbId, apiKey, tvAppendActual)
        }.getOrNull()
    } else if (normalizedType == "movie") {
        runCatchingCancellable {
            api.getMovie(tmdbId, apiKey, movieAppendActual)
        }.getOrNull()
    } else {
        runCatchingCancellable {
            api.getTv(tmdbId, apiKey, tvAppendActual)
        }.getOrNull()
            ?: runCatchingCancellable {
                api.getMovie(tmdbId, apiKey, movieAppendActual)
            }.getOrNull()
    }
    val merged = if (full && slimSeed != null) detail?.mergeSlimSeed(slimSeed) else detail
    // Detail's `images` append already answers the hero's `/images` question.
    // Filing it here means a Home hero focused after Detail opens needs no
    // second request; the hero repository still owns the artwork pick and its
    // disk cache.
    merged?.let { TmdbHeroArtworkRepository.seedFromDetail(normalizedType, tmdbId, it.images) }
    return merged
}

/**
 * The title a name search is matched against: lowercase, trimmed, whitespace
 * collapsed. Conservative on purpose - "Spider-Man" and "Spider Man" are not
 * the same title, and an exact-match rule means a miss falls back to today's
 * behavior rather than to a different show.
 */
internal fun normalizeTitle(s: String?): String =
    s?.lowercase()?.trim()?.replace(Regex("\\s+"), " ") ?: ""
