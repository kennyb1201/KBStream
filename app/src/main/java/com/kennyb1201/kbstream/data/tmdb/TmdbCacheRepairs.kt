package com.kennyb1201.kbstream.data.tmdb

import android.content.Context
import com.kennyb1201.kbstream.data.settings.AppRegion

/**
 * Repairs for detail rows that were CACHED FROM WRONG UPSTREAM DATA
 * (spec 2026-11-30, F1).
 *
 * A wrong certification is cached wrong for up to 30 days on disk and, across a
 * TMDB park, however long the park lasts - a parked bucket answers from its
 * caches whatever their age, and `forceRefresh` does not help there. Correcting
 * the data on TMDB therefore needs this side too.
 *
 * Cert-aware rather than a one-shot flag, on purpose. The upstream correction is
 * made by a TMDB editor, not by this build, so the two orders have to both work:
 *
 *  - launched BEFORE the correction: the cached row still says the bad value, so
 *    it is dropped and refetched (still bad), and the next launch drops it
 *    again. One extra fetch per cold start for one title, while the data is
 *    wrong - and the moment it is fixed, that fetch lands corrected and the row
 *    stops matching.
 *  - launched AFTER the correction: the cached row is dropped once, refetched
 *    corrected, and never matches again.
 *
 * A persisted "done" marker cannot do this: it would be written by a launch that
 * ran while the data was still wrong, and then never repair the row again. The
 * known-bad value is what retires the entry.
 *
 * Read-only against the cache ([TmdbRepository.cachedDetailByTmdbId] issues no
 * request), so a launch with nothing cached does no work at all.
 */
internal object TmdbCacheRepairs {

    /** One cached row that must not survive carrying [badCertification]. */
    private data class PoisonedRow(
        val tmdbId: Int,
        val type: String,
        val badCertification: String
    )

    /**
     * 2190 / South Park: TMDB's US `content_ratings` entry says `TV-Y` - read
     * from the live API on 2026-11-30, in an array whose CA entry is `14+`, GB
     * is `U` and PR is `TV-MA`, for a show that is TV-MA everywhere else. The
     * kids gate read that string as rank 0 and admitted the title on a strict PG
     * profile.
     */
    private val POISONED = listOf(
        PoisonedRow(tmdbId = 2190, type = "series", badCertification = "TV-Y")
    )

    /**
     * Drops every poisoned row that is still holding its bad value. Safe on
     * every launch: no match, no work.
     */
    suspend fun run(context: Context) {
        val repository = TmdbRepository.getInstance(context)
        POISONED.forEach { row ->
            val cached = repository.cachedDetailByTmdbId(row.tmdbId, row.type) ?: return@forEach
            val isSeries = row.type.equals("series", ignoreCase = true) ||
                row.type.equals("tv", ignoreCase = true)
            val certification = cached.certificationUsOnly(
                isMovie = !isSeries,
                region = AppRegion.selected(context)
            )
            if (certification != row.badCertification) return@forEach
            repository.invalidateDetail(row.tmdbId, row.type)
        }
    }
}
