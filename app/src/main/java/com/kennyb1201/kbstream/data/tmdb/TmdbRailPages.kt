package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.data.runCatchingCancellable

/**
 * The "browse this dimension by rail" page loaders (genre / keyword / network /
 * company), split out of [TmdbRepository] — a class that had grown past the
 * size where a single file stayed editable.
 *
 * All four share the same shape: pick the discover endpoint for the rail's
 * title, drop duplicates, apply the digital-release filter when it is on, then
 * the active profile's kids ceiling. They only read the repository's API
 * client, vote floors and filters, so they live here and [TmdbRepository] keeps
 * thin members with the original names — every call site is unchanged.
 *
 * Each loader is now a thin wrapper: it resolves the English-only language
 * setting and hands the per-page fetch (`*PageItems`) to
 * [TmdbRepository.finishDeepRailPage], which also decides how many TMDB pages
 * a rail renders with (see `RAIL_DEPTH_TARGET_ITEMS`).
 *
 * A discovered request that FAILS answers null, not an empty list: an empty page
 * is a fact about the rail (it has no more rows) and a failure is a fact about
 * the network, and a browse screen needs the difference to decide whether it may
 * seal a rail. [TmdbRepository.finishDeepRailPage] turns that null into
 * [TagRailPage.failed]; the "else" branches below stay non-null because an
 * unknown rail title really has no rows.
 */
internal object TmdbRailPages {

    /**
     * Rail titles a NETWORK screen loads, in display order. MOVIES rails
     * exist only when the entry carries the brand's TMDB company id: network
     * discover is TV-only, and a rail titled "MOVIES · …" against a network
     * id returns nothing (see [networkPage]).
     */
    internal fun networkRailTitles(companyId: Int?): List<String> = buildList {
        add("SERIES · RECENT")
        add("SERIES · POPULAR")
        add("SERIES · TOP RATED")
        if (companyId != null) {
            add("MOVIES · RECENT")
            add("MOVIES · POPULAR")
            add("MOVIES · TOP RATED")
        }
    }

    /**
     * [deepen] = false asks for page 1 alone: it is the fast path a screen's
     * first frame is built from (see `streamBrowseSections`), and the rows it
     * fetches are cached under the same request key the deepening pass then
     * reads, so asking twice costs one request.
     */
    suspend fun genrePage(
        repo: TmdbRepository,
        genreId: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage {
        if (repo.apiKey.isBlank()) return TagRailPage(emptyList(), false)

        // Settings' English-only switch (on by default) gates every rail on
        // this file's screens — see TmdbRepository.browseLanguage.
        val lang = repo.browseLanguage()
        // Canonical identity, so a genre opened under its movie id and the
        // same genre opened under its TV id share one cache entry.
        val canonicalId = canonicalGenreId(genreId)
        // No counterpart in this rail's media type: drop the rail honestly
        // without a request or a cache entry.
        genreRailMediaId(canonicalId, title) ?: return TagRailPage(emptyList(), false)

        return repo.finishDeepRailPage(
            page = page,
            cacheKey = "genre|$canonicalId|$title|$lang",
            deepen = deepen
        ) { p ->
            genrePageItems(repo, canonicalId, title, p, lang)
        }
    }

    /**
     * [genrePage]'s discover queries for ONE TMDB page, before the filters.
     * Deepening a rail past that single page is
     * [TmdbRepository.finishDeepRailPage]'s job.
     */
    private suspend fun genrePageItems(
        repo: TmdbRepository,
        genreId: Int,
        title: String,
        page: Int,
        lang: String?
    ): List<StudioItem>? {
        // Batch B: movie and TV discover are separate id spaces. Map the
        // canonical genre per rail media type; null (no counterpart) returns
        // an honest empty page so the rail drops out without a request.
        val mediaGenreId = genreRailMediaId(genreId, title) ?: return emptyList()
        val results = when (title) {
            // The movie RECENT rails carry the 5-vote floor and the 40-minute
            // feature cut (spec 2026-11-14, F1/F2); the SERIES · RECENT arm below
            // carries neither, and its API twin has no runtime parameter at all.
            "MOVIES · RECENT" -> runCatchingCancellable {
                repo.api.discoverMovieByGenre(
                    mediaGenreId,
                    repo.apiKey,
                    "primary_release_date.desc",
                    repo.minRecentMovieVoteCount,
                    releaseDateLte = repo.today,
                    withRuntimeGte = repo.minRecentMovieRuntimeMinutes,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "MOVIES · POPULAR" -> runCatchingCancellable {
                repo.api.discoverMovieByGenre(
                    mediaGenreId,
                    repo.apiKey,
                    "popularity.desc",
                    repo.minVoteCount,
                    releaseDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "MOVIES · TOP RATED" -> runCatchingCancellable {
                repo.api.discoverMovieByGenre(
                    mediaGenreId,
                    repo.apiKey,
                    "vote_average.desc",
                    repo.minTopRatedVoteCount(isTv = false),
                    releaseDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "SERIES · RECENT" -> runCatchingCancellable {
                repo.api.discoverTvByGenre(
                    mediaGenreId,
                    repo.apiKey,
                    "first_air_date.desc",
                    repo.minRecentVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · POPULAR" -> runCatchingCancellable {
                repo.api.discoverTvByGenre(
                    mediaGenreId,
                    repo.apiKey,
                    "popularity.desc",
                    repo.minVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · TOP RATED" -> runCatchingCancellable {
                repo.api.discoverTvByGenre(
                    mediaGenreId,
                    repo.apiKey,
                    "vote_average.desc",
                    repo.minTopRatedVoteCount(isTv = true),
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            else -> emptyList()
        }
        return results
    }

    suspend fun keywordPage(
        repo: TmdbRepository,
        keywordId: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage {
        if (repo.apiKey.isBlank()) return TagRailPage(emptyList(), false)

        // Settings' English-only switch (on by default) gates every rail on
        // this file's screens — see TmdbRepository.browseLanguage.
        val lang = repo.browseLanguage()

        return repo.finishDeepRailPage(
            page = page,
            cacheKey = "keyword|$keywordId|$title|$lang",
            deepen = deepen
        ) { p ->
            keywordPageItems(repo, keywordId, title, p, lang)
        }
    }

    /**
     * [keywordPage]'s discover queries for ONE TMDB page, before the filters.
     */
    private suspend fun keywordPageItems(
        repo: TmdbRepository,
        keywordId: Int,
        title: String,
        page: Int,
        lang: String?
    ): List<StudioItem>? {
        val results = when (title) {
            // Movie RECENT only, exactly as in [genrePageItems]: the floor and
            // the feature cut are Kenny's 2026-11-14 fix; series are untouched.
            "MOVIES · RECENT" -> runCatchingCancellable {
                repo.api.discoverMovieByKeyword(
                    keywordId,
                    repo.apiKey,
                    "primary_release_date.desc",
                    repo.minRecentMovieVoteCount,
                    releaseDateLte = repo.today,
                    withRuntimeGte = repo.minRecentMovieRuntimeMinutes,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "MOVIES · POPULAR" -> runCatchingCancellable {
                repo.api.discoverMovieByKeyword(
                    keywordId,
                    repo.apiKey,
                    "popularity.desc",
                    repo.minVoteCount,
                    releaseDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "MOVIES · TOP RATED" -> runCatchingCancellable {
                repo.api.discoverMovieByKeyword(
                    keywordId,
                    repo.apiKey,
                    "vote_average.desc",
                    repo.minTopRatedVoteCount(isTv = false),
                    releaseDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "SERIES · RECENT" -> runCatchingCancellable {
                repo.api.discoverTvByKeyword(
                    keywordId,
                    repo.apiKey,
                    "first_air_date.desc",
                    repo.minRecentVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · POPULAR" -> runCatchingCancellable {
                repo.api.discoverTvByKeyword(
                    keywordId,
                    repo.apiKey,
                    "popularity.desc",
                    repo.minVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · TOP RATED" -> runCatchingCancellable {
                repo.api.discoverTvByKeyword(
                    keywordId,
                    repo.apiKey,
                    "vote_average.desc",
                    repo.minTopRatedVoteCount(isTv = true),
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            else -> emptyList()
        }
        return results
    }

    /**
     * One rail of a TV network's screen.
     *
     * TMDB has no movies-by-network discover (a network id simply is not a
     * company id), so a network's MOVIES rails run through the brand's
     * production company when [companyId] is known — that is the only
     * mapping TMDB offers, and it is why a network page used to be
     * series-only. Without a [companyId] the movie rails are empty, not
     * wrong: they return nothing rather than pulling in another brand's
     * catalog.
     */
    suspend fun networkPage(
        repo: TmdbRepository,
        networkId: Int,
        title: String,
        page: Int,
        companyId: Int? = null,
        deepen: Boolean = true
    ): TagRailPage {
        if (repo.apiKey.isBlank()) return TagRailPage(emptyList(), false)

        // Settings' English-only switch (on by default) gates every rail on
        // this file's screens — see TmdbRepository.browseLanguage.
        val lang = repo.browseLanguage()

        if (title.startsWith("MOVIES")) {
            return companyId?.let { companyPage(repo, it, title, page, deepen) }
                ?: TagRailPage(emptyList(), false)
        }

        return repo.finishDeepRailPage(
            page = page,
            cacheKey = "network|$networkId|$title|$lang",
            deepen = deepen
        ) { p ->
            networkPageItems(repo, networkId, title, p, lang)
        }
    }

    /**
     * [networkPage]'s series discover queries for ONE TMDB page, before the
     * filters (see [genrePageItems]).
     */
    private suspend fun networkPageItems(
        repo: TmdbRepository,
        networkId: Int,
        title: String,
        page: Int,
        lang: String?
    ): List<StudioItem>? {
        val results = when (title) {
            "SERIES · RECENT" -> runCatchingCancellable {
                repo.api.discoverByNetwork(
                    networkId,
                    repo.apiKey,
                    "first_air_date.desc",
                    repo.minRecentVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · POPULAR" -> runCatchingCancellable {
                repo.api.discoverByNetwork(
                    networkId,
                    repo.apiKey,
                    "popularity.desc",
                    repo.minVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · TOP RATED" -> runCatchingCancellable {
                repo.api.discoverByNetwork(
                    networkId,
                    repo.apiKey,
                    "vote_average.desc",
                    repo.minTopRatedVoteCount(isTv = true),
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            else -> emptyList()
        }
        return results
    }

    /**
     * One rail of a studio's screen.
     *
     * [companyId] is the chip's PRIMARY id, and every rail here widens it to
     * the brand's full company union ([resolveCompanyUnion]) before querying:
     * a studio TMDB split at a rebrand (DC, 20th Century Fox, MGM) otherwise
     * stops its rails at the rebrand. The resolved string is computed once per
     * rail and also keys the cache, so a unioned page can never collide with a
     * single-id page fetched for the same rail. Header, logo and detail keep
     * the primary id — only the rails widen.
     */
    suspend fun companyPage(
        repo: TmdbRepository,
        companyId: Int,
        title: String,
        page: Int,
        deepen: Boolean = true
    ): TagRailPage {
        if (repo.apiKey.isBlank()) return TagRailPage(emptyList(), false)

        // Settings' English-only switch (on by default) gates every rail on
        // this file's screens — see TmdbRepository.browseLanguage.
        val lang = repo.browseLanguage()
        val companyIds = resolveCompanyUnion(companyId)

        return repo.finishDeepRailPage(
            page = page,
            cacheKey = "company|$companyIds|$title|$lang",
            deepen = deepen
        ) { p ->
            companyPageItems(repo, companyIds, title, p, lang)
        }
    }

    /**
     * [companyPage]'s discover queries for ONE TMDB page, before the filters
     * (see [genrePageItems]).
     */
    private suspend fun companyPageItems(
        repo: TmdbRepository,
        companyIds: String,
        title: String,
        page: Int,
        lang: String?
    ): List<StudioItem>? {
        val results = when (title) {
            // Movie RECENT only. This arm also serves a network's MOVIES rails
            // and the ORIGINALS · MOVIES rails (both route through a company id),
            // so the floor and the feature cut reach every movie RECENT rail on
            // the browse surfaces - and no series rail, ever.
            "MOVIES · RECENT" -> runCatchingCancellable {
                repo.api.discoverMovieByCompany(
                    companyIds = companyIds,
                    apiKey = repo.apiKey,
                    sortBy = "primary_release_date.desc",
                    voteCountGte = repo.minRecentMovieVoteCount,
                    releaseDateLte = repo.today,
                    withRuntimeGte = repo.minRecentMovieRuntimeMinutes,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "MOVIES · POPULAR" -> runCatchingCancellable {
                repo.api.discoverMovieByCompany(
                    companyIds = companyIds,
                    apiKey = repo.apiKey,
                    sortBy = "popularity.desc",
                    voteCountGte = repo.minVoteCount,
                    releaseDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "MOVIES · TOP RATED" -> runCatchingCancellable {
                repo.api.discoverMovieByCompany(
                    companyIds = companyIds,
                    apiKey = repo.apiKey,
                    sortBy = "vote_average.desc",
                    voteCountGte = repo.minTopRatedVoteCount(isTv = false),
                    releaseDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "movie") }

            "SERIES · RECENT" -> runCatchingCancellable {
                repo.api.discoverTvByCompany(
                    companyIds = companyIds,
                    apiKey = repo.apiKey,
                    sortBy = "first_air_date.desc",
                    voteCountGte = repo.minRecentVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · POPULAR" -> runCatchingCancellable {
                repo.api.discoverTvByCompany(
                    companyIds = companyIds,
                    apiKey = repo.apiKey,
                    sortBy = "popularity.desc",
                    voteCountGte = repo.minVoteCount,
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            "SERIES · TOP RATED" -> runCatchingCancellable {
                repo.api.discoverTvByCompany(
                    companyIds = companyIds,
                    apiKey = repo.apiKey,
                    sortBy = "vote_average.desc",
                    voteCountGte = repo.minTopRatedVoteCount(isTv = true),
                    firstAirDateLte = repo.today,
                    withOriginalLanguage = lang,
                    page = page
                ).results
            }.getOrNull()?.map { StudioItem(it, "series") }

            else -> emptyList()
        }
        return results
    }
}
