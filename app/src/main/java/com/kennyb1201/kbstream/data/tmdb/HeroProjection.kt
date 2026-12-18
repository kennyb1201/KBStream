package com.kennyb1201.kbstream.data.tmdb

/**
 * Hero row-lag fix (spec 2026-12-18, Batch A): the hero's TMDB-id leg reads
 * cache-first and only asks the network on a true miss.
 *
 * Layer order, first hit wins:
 *  1. full detail cache (memory)
 *  2. slim seed that carries every hero field
 *  3. memory hero-projection cache
 *  4. disk detail cache
 *  5. disk hero-projection cache
 *  6. coalesced in-flight fetches (a slim result only when complete)
 *  7. network, only on a true miss and never while reads are parked
 *
 * The resolver is pure so the order, the slim completeness fall-through and
 * the parked-no-network rule are pinned by JVM tests; the repository supplies
 * the cache and network lambdas.
 */

internal const val HERO_PROJECTION_SOURCE_FULL = "full"
internal const val HERO_PROJECTION_SOURCE_SLIM = "slim"
internal const val HERO_PROJECTION_SOURCE_PROJECTION = "projection"
internal const val HERO_PROJECTION_SOURCE_DISK = "disk"
internal const val HERO_PROJECTION_SOURCE_NETWORK = "network"
internal const val HERO_PROJECTION_SOURCE_PARKED = "parked-cache"

internal data class HeroProjectionAnswer(
    val detail: TmdbDetail?,
    val source: String
)

/**
 * A projection copy with the bulk Detail blocks removed. Used for every
 * cache-first answer; the caller keeps the full detail cache untouched.
 */
internal fun TmdbDetail.heroProjection(): TmdbDetail = copy(
    recommendations = null,
    reviews = null,
    keywords = null,
    awards = null
)

/**
 * Every field HomeHero paints: name, year/range, status, runtime, genres,
 * rating, overview, backdrop path and logo path. A slim seed missing one of
 * them is a miss, so the hero never paints a half-meta then re-paints.
 */
internal fun TmdbDetail.hasCompleteHeroFields(): Boolean {
    val hasName = !title.isNullOrBlank() || !name.isNullOrBlank()
    val hasDate = !releaseDate.isNullOrBlank() || !firstAirDate.isNullOrBlank()
    val hasRuntime = runtime != null || episodeRunTime.isNotEmpty()
    val hasBackdrop = !backdropPath.isNullOrBlank()
    val hasLogo = images?.logos.orEmpty().any { !it.filePath.isNullOrBlank() }
    return id > 0 &&
        hasName &&
        hasDate &&
        !status.isNullOrBlank() &&
        hasRuntime &&
        genres.isNotEmpty() &&
        voteAverage != null &&
        !overview.isNullOrBlank() &&
        hasBackdrop &&
        hasLogo
}

internal suspend fun resolveHeroProjection(
    fullMemory: () -> TmdbDetail?,
    slimSeed: () -> TmdbDetail?,
    projectionMemory: () -> TmdbDetail?,
    diskDetail: suspend () -> TmdbDetail?,
    diskProjection: suspend () -> TmdbDetail?,
    joinFullInFlight: suspend () -> TmdbDetail?,
    joinSlimInFlight: suspend () -> TmdbDetail?,
    parked: Boolean,
    network: suspend () -> TmdbDetail?
): HeroProjectionAnswer {
    fullMemory()?.let { detail ->
        return HeroProjectionAnswer(detail.heroProjection(), HERO_PROJECTION_SOURCE_FULL)
    }
    slimSeed()?.takeIf { it.hasCompleteHeroFields() }?.let { detail ->
        return HeroProjectionAnswer(detail.heroProjection(), HERO_PROJECTION_SOURCE_SLIM)
    }
    projectionMemory()?.let { detail ->
        return HeroProjectionAnswer(detail.heroProjection(), HERO_PROJECTION_SOURCE_PROJECTION)
    }
    diskDetail()?.let { detail ->
        return HeroProjectionAnswer(detail.heroProjection(), HERO_PROJECTION_SOURCE_DISK)
    }
    diskProjection()?.let { detail ->
        return HeroProjectionAnswer(detail.heroProjection(), HERO_PROJECTION_SOURCE_PROJECTION)
    }
    // Parked reads answer from cache/slim/preview only: no in-flight join and
    // no network call may happen on this path.
    if (parked) return HeroProjectionAnswer(null, HERO_PROJECTION_SOURCE_PARKED)

    joinFullInFlight()?.let { detail ->
        return HeroProjectionAnswer(detail.heroProjection(), HERO_PROJECTION_SOURCE_NETWORK)
    }
    joinSlimInFlight()?.takeIf { it.hasCompleteHeroFields() }?.let { detail ->
        return HeroProjectionAnswer(detail.heroProjection(), HERO_PROJECTION_SOURCE_SLIM)
    }
    return HeroProjectionAnswer(network()?.heroProjection(), HERO_PROJECTION_SOURCE_NETWORK)
}
