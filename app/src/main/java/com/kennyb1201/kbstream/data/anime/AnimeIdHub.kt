package com.kennyb1201.kbstream.data.anime

import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.mal.MalApiClient
import com.kennyb1201.kbstream.data.memory.evictOldest
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * The anime ID hub (spec 2026-11-13, F1).
 *
 * One title in, every anime id out: the AniList id, the MyAnimeList id and the
 * Kitsu id, plus the two facts AniList carries for free (the community score and
 * the next airing episode). Cached by normalized title for the life of the
 * process, because every reader of it - the Themes tab, the intro-skip chain's
 * anime leg, the AniList/Kitsu tracker legs - asks about the same handful of
 * shows over and over, and each miss costs a network round trip on a 30-a-minute
 * budget.
 *
 * The chain, first hit per id, never mixing services inside one id:
 *
 *  0. **MyAnimeList by title** (spec 2026-11-13, F4). MAL is the authoritative
 *     MAL-id source: it returns its own `id`, and its search costs the app's
 *     client id rather than an account, so it answers for every user before
 *     anyone connects anything. The same detail call carries the score and rank
 *     the Detail header shows (`mean`, `rank`), which is why this step is first
 *     and not merely another fallback.
 *  1. **AniList by title.** The single most valuable call here: one `Media`
 *     query returns BOTH the AniList id and `idMal`. Accepted only when the
 *     result's title matches - `romaji` or `english` (or `native`) after
 *     normalization.
 *  2. **Kitsu by title**, then its mapping graph. Kitsu is the cross-reference
 *     service: one id fans out to MAL, AniList, AniDB and TVDB, so its mappings
 *     fill whichever of the two ids step 1 could not.
 *  3. **Jikan by title**, unchanged, and only when the MAL id is still missing.
 *     Before this hub existed this was the only step, which is why it stays: it
 *     is the last resort, not the first.
 *
 * Every step fails on its own - a timeout, a 429, an unreadable body, no match -
 * and contributes only what it found. A title no service knows resolves to an
 * empty [AnimeIdentity] and the anime features simply have nothing to show; no
 * error, no toast, nothing on the rail.
 *
 * Read-only: no token, no key, no write. The User-Agent names the app and build.
 */
internal object AnimeIdHub {

    /**
     * A title's answer, stamped only so the bounded map can drop the oldest.
     * A process-lifetime answer used to leave one entry for every title ever
     * opened; the cap keeps a long-running TV's heap from accumulating them.
     */
    private val identities = ConcurrentHashMap<String, Pair<Long, AnimeIdentity>>()

    private const val MAX_IDENTITIES = 2_000

    private const val JIKAN_TIMEOUT_MS = 8_000L

    private val jikanClient = BaseHttpClient.derived {
        callTimeout(JIKAN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    internal const val USER_AGENT = "KBStream/" + BuildConfig.VERSION_NAME

    /**
     * Every anime id this title has, resolving once and remembering it after.
     *
     * [showTitle] is the TMDB title; a blank one resolves to nothing without a
     * request. A remembered answer is returned even when it is empty - "no
     * service knows this title" is an answer, and asking again costs three
     * requests to learn it again.
     */
    suspend fun resolve(
        showTitle: String?,
        season: Int = 1,
        seasonYear: Int? = null,
        seasonEpisodeCount: Int? = null,
        mediaType: String? = null,
        year: Int? = null
    ): AnimeIdentity {
        val normalized = normalizeAnimeTitle(showTitle)
        if (normalized.isEmpty()) return AnimeIdentity()
        // Specials (season 0) have no aired-order AniList entry; never borrow S1.
        if (season <= 0) return AnimeIdentity()
        val wantedSeason = season
        val identityYear = year ?: seasonYear
        val cacheKey = AnimeSeasonRules.cacheKey(
            normalizedTitle = normalized,
            season = wantedSeason,
            seasonYear = identityYear,
            seasonEpisodeCount = seasonEpisodeCount
        ) + "|" + mediaType.orEmpty().lowercase()

        identities[cacheKey]?.let { (_, cached) -> return cached }

        val identity = runCatching {
            if (wantedSeason <= 1) {
                resolveFresh(showTitle.orEmpty(), year = identityYear, mediaType = mediaType)
            } else {
                resolveSeasonFresh(
                    showTitle = showTitle.orEmpty(),
                    season = wantedSeason,
                    seasonYear = seasonYear,
                    seasonEpisodeCount = seasonEpisodeCount
                )
            }
        }.getOrElse {
            // A failure is NOT remembered: the next reader may succeed, and a
            // transient outage must not become this session's verdict (C6).
            return AnimeIdentity(resolutionFailed = true)
        }

        identities[cacheKey] = System.currentTimeMillis() to identity
        evictOldest(identities, { it.first }, MAX_IDENTITIES)
        return identity
    }

    /**
     * Season 2+ resolution (spec 2026-12-16, F2).
     *
     * Prefers the sequel relation chain from the season-1 AniList entry, then
     * title + season qualifier / year / episode-count candidate matching. An
     * ambiguous or unresolved season returns an EMPTY identity: no write for
     * that season, never a guess onto season 1.
     */
    private suspend fun resolveSeasonFresh(
        showTitle: String,
        season: Int,
        seasonYear: Int?,
        seasonEpisodeCount: Int?
    ): AnimeIdentity {
        val base = resolveFresh(showTitle)
        var anilistId: Int? = null
        var malId: Int? = null
        var kitsuId: String? = null
        var averageScore: Int? = null
        var episodes: Int? = null
        var seasonYearFound: Int? = null
        var malScore: Double? = null
        var malRank: Int? = null

        // 1. Sequel chain from the season-1 AniList entry.
        base.anilistId?.let { baseId ->
            val node = anilistSequelNode(baseId, season, seasonYear, seasonEpisodeCount)
            if (node != null) {
                anilistId = node.optInt("id", 0).takeIf { it > 0 }
                malId = node.optInt("idMal", 0).takeIf { it > 0 }
                averageScore = node.optInt("averageScore", 0).takeIf { it > 0 }
                episodes = node.optInt("episodes", 0).takeIf { it > 0 }
                seasonYearFound = node.optInt("seasonYear", 0).takeIf { it > 0 }
            }
        }

        // 2. AniList candidates by season-qualified title, when the chain had
        // no answer. Only an unambiguous match by title/season is accepted.
        if (anilistId == null) {
            val queries = listOf("$showTitle Season $season", "$showTitle $season")
            val candidates = LinkedHashMap<String, AnimeSeasonRules.SeasonCandidate>()
            val mediaById = LinkedHashMap<String, JSONObject>()
            queries.forEach { query ->
                AniListClient.searchMediaCandidates(query).forEach { media ->
                    val candidate = anilistSeasonCandidate(media)
                    candidates[candidate.id] = candidate
                    mediaById[candidate.id] = media
                }
            }
            val picked = AnimeSeasonRules.pickSeasonCandidate(
                candidates = candidates.values.toList(),
                baseTitle = showTitle,
                season = season,
                seasonYear = seasonYear,
                seasonEpisodeCount = seasonEpisodeCount
            )
            if (picked != null) {
                anilistId = picked.id.toIntOrNull()
                episodes = picked.episodes
                seasonYearFound = picked.seasonYear
                mediaById[picked.id]?.let { media ->
                    malId = media.optInt("idMal", 0).takeIf { it > 0 }
                    averageScore = media.optInt("averageScore", 0).takeIf { it > 0 }
                }
            }
        }

        // 3. MAL: the AniList entry's idMal first, then season-qualified title
        // candidates narrowed by episode count when known.
        if (malId == null) {
            val found = LinkedHashMap<Int, MalSeasonPick>()
            listOf("$showTitle Season $season", "$showTitle $season").forEach { query ->
                MalApiClient.resolveTitle(query)?.let { mal ->
                    if (seasonEpisodeCount == null || mal.numEpisodes == null || mal.numEpisodes == seasonEpisodeCount) {
                        found[mal.id] = MalSeasonPick(
                            id = mal.id,
                            mean = mal.mean,
                            rank = mal.rank,
                            numEpisodes = mal.numEpisodes
                        )
                    }
                }
            }
            val only = found.values.singleOrNull()
            if (only != null) {
                malId = only.id
                malScore = only.mean
                malRank = only.rank
                if (episodes == null) episodes = only.numEpisodes
            }
        }

        // 4. Kitsu: season-qualified candidates, narrowed by year/count.
        if (kitsuId == null) {
            val candidates = LinkedHashMap<String, AnimeSeasonRules.SeasonCandidate>()
            listOf("$showTitle Season $season", "$showTitle $season").forEach { query ->
                KitsuClient.searchAnimeCandidates(query).forEach { anime ->
                    val candidate = kitsuSeasonCandidate(anime)
                    candidates[candidate.id] = candidate
                }
            }
            val picked = AnimeSeasonRules.pickSeasonCandidate(
                candidates = candidates.values.toList(),
                baseTitle = showTitle,
                season = season,
                seasonYear = seasonYear,
                seasonEpisodeCount = seasonEpisodeCount
            )
            if (picked != null) kitsuId = picked.id
        }

        val resolved = AnimeIdentity(
            anilistId = anilistId,
            malId = malId,
            kitsuId = kitsuId,
            averageScore = averageScore,
            malScore = malScore,
            malRank = malRank,
            episodes = episodes ?: seasonEpisodeCount,
            seasonYear = seasonYearFound ?: seasonYear,
            season = season
        )
        if (!resolved.hasAnyId) {
            android.util.Log.i(
                "ANIME_ID_HUB",
                "season unresolved title=${showTitle.take(40)} s=$season year=${seasonYear ?: 0} " +
                    "eps=${seasonEpisodeCount ?: 0} - no write"
            )
        }
        return resolved
    }

    private fun anilistSeasonCandidate(media: JSONObject): AnimeSeasonRules.SeasonCandidate {
        val names = media.optJSONObject("title")
        return AnimeSeasonRules.SeasonCandidate(
            id = media.optInt("id", 0).toString(),
            titles = listOfNotNull(
                names?.optString("romaji"),
                names?.optString("english"),
                names?.optString("native")
            ),
            episodes = media.optInt("episodes", 0).takeIf { it > 0 },
            seasonYear = media.optInt("seasonYear", 0).takeIf { it > 0 },
            format = media.optString("format").takeIf { it.isNotBlank() }
        )
    }

    private data class MalSeasonPick(
        val id: Int,
        val mean: Double?,
        val rank: Int?,
        val numEpisodes: Int?
    )

    private fun kitsuSeasonCandidate(anime: JSONObject): AnimeSeasonRules.SeasonCandidate {
        val attributes = anime.optJSONObject("attributes")
        val titles = attributes?.optJSONObject("titles")
        val startDate = attributes?.optString("startDate").orEmpty()
        val year = startDate.take(4).toIntOrNull()?.takeIf { it > 1900 }
        return AnimeSeasonRules.SeasonCandidate(
            id = anime.optString("id"),
            titles = listOfNotNull(
                attributes?.optString("canonicalTitle"),
                titles?.optString("en"),
                titles?.optString("en_jp"),
                titles?.optString("ja_jp")
            ),
            episodes = attributes?.optInt("episodeCount", 0)?.takeIf { it > 0 },
            seasonYear = year,
            format = attributes?.optString("subtype")?.takeIf { it.isNotBlank() }
        )
    }

    private suspend fun anilistSequelNode(
        baseId: Int,
        season: Int,
        seasonYear: Int?,
        seasonEpisodeCount: Int?
    ): JSONObject? {
        var currentId = baseId
        var achieved = 1
        var last: JSONObject? = null
        var guard = 0
        while (achieved < season && guard < season + 4) {
            guard++
            val sequels = AniListClient.sequelNodes(currentId) ?: return null
            if (sequels.isEmpty()) return null
            val chosen = if (sequels.size == 1) {
                sequels.single()
            } else {
                var narrowed = sequels
                if (seasonEpisodeCount != null && seasonEpisodeCount > 0) {
                    val byCount = narrowed.filter { it.optInt("episodes", 0) == seasonEpisodeCount }
                    if (byCount.isNotEmpty()) narrowed = byCount
                }
                if (seasonYear != null && seasonYear > 0) {
                    val byYear = narrowed.filter { it.optInt("seasonYear", 0) == seasonYear }
                    if (byYear.isNotEmpty()) narrowed = byYear
                }
                narrowed.singleOrNull() ?: return null
            }
            val nextId = chosen.optInt("id", 0).takeIf { it > 0 } ?: return null
            currentId = nextId
            last = chosen
            achieved++
        }
        return last
    }

    /** Test hook: forget every remembered identity. */
    internal fun clearCacheForTest() {
        identities.clear()
    }

    private suspend fun resolveFresh(
        showTitle: String,
        year: Int? = null,
        mediaType: String? = null
    ): AnimeIdentity {
        var anilistId: Int? = null
        var malId: Int? = null
        var kitsuId: String? = null
        var averageScore: Int? = null
        var nextEpisode: Int? = null
        var nextAt: Long? = null
        var malScore: Double? = null
        var malRank: Int? = null

        var episodes: Int? = null
        var seasonYear: Int? = null

        // 0. MyAnimeList by title - the authoritative MAL id, plus the two facts
        // only MAL carries (F4). Public read: the app's client id, no account.
        MalApiClient.resolveTitle(showTitle)?.let { mal ->
            malId = mal.id
            malScore = mal.mean
            malRank = mal.rank
            episodes = mal.numEpisodes
        }

        // 1. AniList by title - the one call that can answer both ids.
        AniListClient.mediaByTitle(showTitle)?.let { media ->
            val names = media.optJSONObject("title")
            val matches =
                animeTitleMatches(
                    showTitle = showTitle,
                    title = names?.optString("romaji"),
                    titleEnglish = names?.optString("english"),
                    titles = listOf(names?.optString("native"))
                )
            if (matches) {
                anilistId = media.optInt("id", 0).takeIf { it > 0 }
                // MAL's own answer is authoritative: never null it because
                // AniList has no idMal for this entry (spec 2026-12-16, F2).
                if (malId == null) {
                    malId = media.optInt("idMal", 0).takeIf { it > 0 }
                }
                averageScore = media.optInt("averageScore", 0).takeIf { it > 0 }
                episodes = media.optInt("episodes", 0).takeIf { it > 0 } ?: episodes
                seasonYear = media.optInt("seasonYear", 0).takeIf { it > 0 }
                media.optJSONObject("nextAiringEpisode")?.let { next ->
                    nextEpisode = next.optInt("episode", 0).takeIf { it > 0 }
                    nextAt = next.optLong("airingAt", 0L).takeIf { it > 0L }
                }
            }
        }

        // 2. Kitsu by title, then its mappings for whatever is still missing.
        // It runs even when AniList answered: the Kitsu ID is one of the three
        // ids this hub exists to supply, and only Kitsu can name it.
        KitsuClient.searchAnime(showTitle)?.let { anime ->
            val attributes = anime.optJSONObject("attributes")
            val titles = attributes?.optJSONObject("titles")
            val matches =
                animeTitleMatches(
                    showTitle = showTitle,
                    title = attributes?.optString("canonicalTitle"),
                    titleEnglish = titles?.optString("en"),
                    titles = listOfNotNull(
                        titles?.optString("en_jp"),
                        titles?.optString("ja_jp")
                    )
                )
            if (matches) {
                kitsuId = anime.optString("id").takeIf { it.isNotBlank() }

                if (malId == null || anilistId == null) {
                    val mappings = KitsuClient.mappings(kitsuId.orEmpty())
                    if (malId == null) {
                        malId = mappings["myanimelist/anime"]?.toIntOrNull()?.takeIf { it > 0 }
                    }
                    if (anilistId == null) {
                        anilistId = mappings["anilist/anime"]?.toIntOrNull()?.takeIf { it > 0 }
                    }
                }
            }
        }

        // 3. Jikan by title - the existing resolution, last resort only.
        if (malId == null) {
            malId = resolveMalIdViaJikan(showTitle)
        }

        // C1: a year-bearing identity must not silently resolve to a different
        // year's title when the hub knows one; the caller gets no id instead of
        // a guess. Localized titles still resolve through the hub's own title
        // matcher (romaji/english/native + synonyms).
        val yearMismatch = year != null && seasonYear != null && year > 0 && year != seasonYear
        val isMovie = mediaType.equals("movie", ignoreCase = true)
        val typeMismatch = isMovie && mediaType != null && seasonYear == null && episodes != null && episodes > 1
        return AnimeIdentity(
            anilistId = if (yearMismatch || typeMismatch) null else anilistId,
            malId = if (yearMismatch || typeMismatch) null else malId,
            kitsuId = if (yearMismatch || typeMismatch) null else kitsuId,
            averageScore = averageScore,
            nextAiringEpisode = nextEpisode,
            nextAiringAtSeconds = nextAt,
            malScore = malScore,
            malRank = malRank,
            episodes = episodes,
            seasonYear = seasonYear,
            season = 1
        )
    }

    /**
     * Jikan's MAL id for [showTitle], gated on a title match.
     *
     * Kept exactly as the intro-skip chain had it (that leg is what used to own
     * this): every name the result carries is compared - `title`,
     * `title_english` and each `titles[].title` - because an anime's romanized
     * and English names are different fields and a TMDB title may be either.
     */
    private suspend fun resolveMalIdViaJikan(showTitle: String): Int? =
        withContext(Dispatchers.IO) {
            val request =
                Request.Builder()
                    .url(jikanAnimeSearchUrl(showTitle))
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()

            val body = runCatching {
                jikanClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    JSONObject(response.body?.string().orEmpty())
                }
            }.getOrNull() ?: return@withContext null

            readJikanMalId(body, showTitle)
        }

    /** The first Jikan result's MAL id, and only on a title match. */
    internal fun readJikanMalId(root: JSONObject, showTitle: String?): Int? {
        val first = root.optJSONArray("data")?.optJSONObject(0) ?: return null
        val malId = first.optInt("mal_id", 0).takeIf { it > 0 } ?: return null

        val titles = first.optJSONArray("titles")
        val names =
            if (titles == null) {
                emptyList()
            } else {
                (0 until titles.length()).mapNotNull { index ->
                    titles.optJSONObject(index)?.optString("title")
                }
            }

        val matches =
            animeTitleMatches(
                showTitle = showTitle,
                title = first.optString("title"),
                titleEnglish = first.optString("title_english"),
                titles = names
            )

        return if (matches) malId else null
    }
}
