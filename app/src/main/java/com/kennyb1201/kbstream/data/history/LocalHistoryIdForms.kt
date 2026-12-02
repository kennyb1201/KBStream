package com.kennyb1201.kbstream.data.history

/**
 * The id flavors one title's local history has to be read under.
 *
 * The same show arrives under more than one id - TMDB search and the hardcoded
 * kids rails carry `tmdb:<n>`, add-on catalogs and Continue Watching carry
 * `tt...` - and playback history is written under whichever flavor started it.
 * A read that only asks for the route's own flavor sees half a title's rows.
 *
 * This is the rule the poster badges and the Detail page must share (field
 * report 2026-12-02: "shows that ive previously watched have the eye marker on
 * the posters but the details are missing watch markers on episodes"). The eye
 * resolves its twin from the offline `imdb_resolution_cache`, through
 * `ImdbResolutionDao.parentIdFlavors`, while Detail asked TMDB live and dropped
 * the twin whenever that answer failed or the cached one had aged out - so one
 * surface saw completed rows and the other saw none. The offline flavors are
 * therefore FIRST here, and the live answer only ever adds to them.
 *
 * The cache itself is GLOBAL (`WatchHistoryDatabase.resolutionCacheDao`); every
 * reader must take it from there, never from the profile-scoped database.
 */
object LocalHistoryIdForms {

    /**
     * @param routeId the id the screen was opened with.
     * @param cachedFlavors offline resolution-cache twins
     *   (`ImdbResolutionDao.parentIdFlavors`); blanks ignored.
     * @param tmdbId the resolved TMDB id, or null when it is unknown (a
     *   synthetic addon detail, a failed lookup) - never a `-1` sentinel.
     * @param liveImdbId the live lookup's answer; only an actual `tt...` id
     *   counts.
     */
    fun of(
        routeId: String,
        cachedFlavors: List<String>,
        tmdbId: Int?,
        liveImdbId: String?
    ): List<String> {
        val trimmedRoute = routeId.trim()
        if (trimmedRoute.isEmpty()) return emptyList()

        val forms = linkedSetOf(trimmedRoute)

        cachedFlavors.forEach { flavor ->
            flavor.trim().takeIf { it.isNotEmpty() }?.let { forms += it }
        }

        tmdbId
            ?.takeIf { it > 0 }
            ?.let { forms += "tmdb:$it" }

        liveImdbId
            ?.trim()
            ?.takeIf { it.startsWith("tt") }
            ?.let { forms += it }

        return forms.toList()
    }
}
