package com.kennyb1201.kbstream.data.simkl

/**
 * The account's all-shows body, turned into two id maps (F4, spec 2026-12-08).
 *
 * `matchShow` and `getDeclaredSeasonEpisodeCount` both answered "which item is
 * this title?" by walking the whole `shows` list, and both run on the Detail
 * open path and on every watched/scrobble reconciliation - so a large library
 * paid hundreds of full walks per session (the same shape the fork replaced
 * with indexes).
 *
 * The maps are the exact same answer, not a shortcut: an item is matched by
 * IMDb id or by TMDB id, and the linear scan returned the FIRST item that
 * matched EITHER. Two maps can disagree about which of two candidates comes
 * first, so each hit carries its list position and [find] takes the earlier
 * one. Duplicate ids keep their first occurrence, as the scan did.
 *
 * Built once per cached body and thrown away with it: there is no second
 * source of truth, nothing to invalidate by hand, and the entries are the same
 * objects the body holds - no copies, no new payload memory beyond the maps.
 */
internal class SimklShowIndex private constructor(
    private val byImdb: Map<String, Match>,
    private val byTmdb: Map<Int, Match>
) {

    /** One candidate: the item, and where it sat in `shows`. */
    private data class Match(val position: Int, val item: SimklWatchingShowDetailedItem)

    /**
     * The account's record for this title, or null when it has none.
     *
     * The same identity order as the scan it replaces: either id may answer,
     * and the earliest item in list order wins.
     */
    fun find(imdbId: String?, tmdbId: Int?): SimklWatchingShowDetailedItem? {
        val byImdbHit = imdbId?.takeIf { it.isNotBlank() }?.let { byImdb[it] }
        val byTmdbHit = tmdbId?.let { byTmdb[it] }
        return when {
            byImdbHit == null -> byTmdbHit?.item
            byTmdbHit == null -> byImdbHit.item
            byImdbHit.position <= byTmdbHit.position -> byImdbHit.item
            else -> byTmdbHit.item
        }
    }

    companion object {

        /**
         * Index [shows] in one pass.
         *
         * First occurrence wins for a duplicated id, because the linear scan
         * stopped at the first item whose ids matched at all.
         */
        fun of(shows: List<SimklWatchingShowDetailedItem>): SimklShowIndex {
            val byImdb = HashMap<String, Match>(shows.size)
            val byTmdb = HashMap<Int, Match>(shows.size)
            shows.forEachIndexed { position, item ->
                val ids = item.show?.ids
                val imdb = ids?.imdb
                if (ids?.imdb != null && !imdb.isNullOrBlank() && !byImdb.containsKey(imdb)) {
                    byImdb[imdb] = Match(position, item)
                }
                val tmdb = ids?.tmdb
                if (tmdb != null && !byTmdb.containsKey(tmdb)) {
                    byTmdb[tmdb] = Match(position, item)
                }
            }
            return SimklShowIndex(byImdb, byTmdb)
        }
    }
}
