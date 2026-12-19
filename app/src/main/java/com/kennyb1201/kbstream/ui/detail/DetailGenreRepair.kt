package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.tmdb.DetailCompleteness
import java.util.concurrent.ConcurrentHashMap

/**
 * Batch B (spec 2026-12-18): a cached full detail that is missing its genres
 * self-repairs once per title per session. Fresh network rows, parked reads
 * and genre-less non-full objects never qualify.
 */
internal object DetailGenreRepairRules {

    fun qualifies(
        completeness: DetailCompleteness?,
        source: String,
        detailGenres: Int,
        metaGenres: Int,
        hasKeywords: Boolean,
        hasOverview: Boolean,
        parked: Boolean
    ): Boolean {
        if (completeness != DetailCompleteness.FULL) return false
        if (source != "mem" && source != "disk") return false
        if (detailGenres > 0 || metaGenres > 0) return false
        if (!hasKeywords && !hasOverview) return false
        return !parked
    }

    /**
     * Session key: media type + TMDB id when known, else the route id for a
     * canonical identity whose TMDB id is not known yet.
     */
    fun key(mediaType: String, tmdbId: Int, routeId: String): String =
        if (tmdbId > 0) "$mediaType:tmdb:$tmdbId" else "$mediaType:route:$routeId"
}

/** Process-wide one-attempt-per-title log for the repair leg. */
internal object DetailGenreRepairAttempts {

    private val attempted = ConcurrentHashMap.newKeySet<String>()

    /** True only for the first caller for [key]. */
    fun claim(key: String): Boolean = attempted.add(key)

    fun resetForTest() {
        attempted.clear()
    }
}
