package com.kennyb1201.kbstream.data.bingecat

/**
 * The profile's watched timeline, folded into what the Upcoming rail needs:
 * every show the feed lists watched episodes for, and WHICH episodes those were.
 *
 * The rail's caught-up test asks one question - is the show's last aired episode
 * in the evidence? (see `LocalSeriesProgress.isCaughtUpOnLastAired`) - so the
 * feed's rows, which are "one show's plays on one local day", are unioned per
 * show. That is the same shape Trakt's watched snapshot takes, which is what
 * lets the two trackers feed the same leg with no second rule.
 *
 * [shows] keeps the feed's own order (newest first), so a cap trims the shows
 * this account has not touched in the longest time.
 */
data class BingeCatWatchedSnapshot(
    val shows: List<BingeCatWatchedShow>
) {

    /**
     * The watched episodes of the show addressed by any of [showKeys].
     *
     * The sibling of Trakt's `watchedEpisodesFor`, and the reason the
     * Continue Watching leg can put BingeCat's plays into the per-show watched
     * union without a second paged read: the snapshot the leg already fetched
     * is asked here for one show's episodes.
     *
     * Matched on the whole key, so `tt123` can never pick up `tt1234`'s plays.
     * An empty set is both "the show is unknown" and "nothing is watched" -
     * the caller distinguishes "the feed did not answer" by holding a null
     * snapshot, not by reading this return value.
     */
    fun watchedEpisodesFor(showKeys: Collection<String>): Set<Pair<Int, Int>> {
        if (shows.isEmpty() || showKeys.isEmpty()) return emptySet()
        val wanted = showKeys.mapNotNull(::canonicalBingeCatShowKey).toSet()
        if (wanted.isEmpty()) return emptySet()
        return shows
            .asSequence()
            .filter { show -> show.parentId in wanted }
            .flatMap { show -> show.episodes.asSequence() }
            .toSet()
    }
}

/**
 * One id in the form [bingeCatShowKey] produces, or null when there is nothing
 * to compare: a bare numeric id is TMDB's, `imdb:` is the bare `tt…` value, and
 * a `tt…` id is already canonical.
 */
private fun canonicalBingeCatShowKey(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val lower = value.lowercase()
    return when {
        lower.startsWith("imdb:") -> canonicalBingeCatShowKey(value.substringAfter(':'))
        lower.startsWith("tt") -> lower.substringBefore(':')
        lower.startsWith("tmdb:") -> {
            val rest = value.substringAfter(':').trim()
            rest.toIntOrNull()?.let { "tmdb:$it" } ?: canonicalBingeCatShowKey(rest)
        }

        value.all(Char::isDigit) -> "tmdb:$value"
        else -> null
    }
}

/** One show in [BingeCatWatchedSnapshot], by an id the rest of the app uses. */
data class BingeCatWatchedShow(
    val parentId: String,
    val episodes: Set<Pair<Int, Int>>,
    /** Batch C4: latest play time on this show, for dismissal re-arm. */
    val lastWatchedAtMs: Long = 0L
)

/**
 * Folds a feed's rows into [BingeCatWatchedSnapshot].
 *
 * Three rules, each the same one the MDBList and Trakt halves already apply:
 *
 *  - **Only shows.** A movie row has no next episode to wait for, and its
 *    `episodes[]` is empty anyway.
 *  - **Identity is IMDb first, then `tmdb:<n>`.** Both are what local history's
 *    parent ids look like and what the other trackers are keyed by, so the same
 *    show arriving from two sources collapses into one card downstream
 *    (`selectUpcomingPerShow`). A row with neither id is skipped rather than
 *    guessed at - including the contract's `slug`-only and `bingecat`-id-only
 *    media, which this app has no page for.
 *  - **A row with no usable episode proves nothing.** An unplaceable play
 *    (null season or number) is dropped, and a show whose every play was
 *    unplaceable does not appear: "watched sometime" is not "watched the aired
 *    run", the same skip the other two tracker halves make.
 *
 * Pure and top-level so the fold is a unit test: the repository's job is only
 * the paged read.
 */
/**
 * The rows a folded snapshot came from, well enough to fold it back (2026-12-10, F5).
 *
 * The walk's held place has to survive a process, and what it holds is the pages
 * it landed. Those pages are stored folded - the prefix record is shows and
 * episode pairs, which is all the Upcoming rail reads - so a place restored from
 * disk is given rows rebuilt here instead of the feed's own rows. One row per
 * show is enough: the fold unions pairs per show and reads nothing else off a
 * row, so `bingeCatWatchedSnapshot(bingeCatHistoryItems(s))` is `s` again.
 *
 * Movies are not rebuilt because a movie row has no episodes and the fold drops
 * it; the prefix never held one.
 */
fun bingeCatHistoryItems(snapshot: BingeCatWatchedSnapshot): List<BingeCatHistoryItem> =
    snapshot.shows.map { show ->
        BingeCatHistoryItem(
            type = "show",
            show = BingeCatMedia(ids = bingeCatIdsFor(show.parentId)),
            episodes = show.episodes
                .sortedWith(compareBy({ it.first }, { it.second }))
                .map { (season, episode) ->
                    BingeCatHistoryEpisodeEntry(season = season, number = episode)
                }
        )
    }

/** The id pair that makes [bingeCatShowKey] answer [parentId] again. */
private fun bingeCatIdsFor(parentId: String): BingeCatIds =
    if (parentId.startsWith("tmdb:")) {
        BingeCatIds(tmdb = parentId.removePrefix("tmdb:").toIntOrNull())
    } else {
        BingeCatIds(imdb = parentId)
    }

fun bingeCatWatchedSnapshot(
    items: List<BingeCatHistoryItem>
): BingeCatWatchedSnapshot {
    val byParent = LinkedHashMap<String, MutableSet<Pair<Int, Int>>>()
    val latestByParent = HashMap<String, Long>()

    items.forEach { item ->
        if (item.type == "movie" || item.kind == "movie") return@forEach

        val media = item.show ?: return@forEach
        val parentId = bingeCatShowKey(media) ?: return@forEach

        val watched = byParent.getOrPut(parentId) { mutableSetOf() }
        val times = ArrayList<String?>(item.episodes.size + 1)
        times += item.watchedAt
        item.episodes.forEach { play ->
            times += play.watchedAt
            val season = play.season
            val episode = play.number
            if (season != null && season > 0 && episode != null && episode > 0) {
                watched += season to episode
            }
        }
        val latest = times.maxOfOrNull { raw ->
            runCatching {
                java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
            }.getOrDefault(0L)
        } ?: 0L
        if (latest > (latestByParent[parentId] ?: 0L)) {
            latestByParent[parentId] = latest
        }
    }

    return BingeCatWatchedSnapshot(
        shows = byParent
            .filterValues { watched -> watched.isNotEmpty() }
            .map { (parentId, watched) ->
                BingeCatWatchedShow(
                    parentId = parentId,
                    episodes = watched.toSet(),
                    lastWatchedAtMs = latestByParent[parentId] ?: 0L
                )
            }
    )
}

/**
 * The parent id this app knows a show by: its IMDb id when the feed carries
 * one, else `tmdb:<n>`. Null for a media object with neither.
 */
fun bingeCatShowKey(media: BingeCatMedia): String? {
    val imdb = media.ids?.imdb?.takeIf { it.isNotBlank() }
    if (imdb != null) return imdb

    val tmdb = media.ids?.tmdb?.takeIf { it > 0 }
    return tmdb?.let { "tmdb:$it" }
}

/**
 * The calendar candidate ids of the BingeCat watchlist and saved rows.
 *
 * Only shows belong on the calendar: a movie has no episodes. Identity is
 * IMDb first, else `tmdb:<n>` - the same parent-id form the watched fold uses,
 * so the calendar fold can merge the two spellings of one show. Rows with no
 * usable id are skipped, and duplicates are dropped in order before the leg
 * hands them to the cross-source fold.
 */
fun bingeCatWatchlistShowIds(snapshot: BingeCatSnapshot?): List<String> {
    if (snapshot == null) return emptyList()
    val ids = LinkedHashSet<String>()
    (snapshot.watchlist + snapshot.saved).forEach { row ->
        if (row.isMovie) return@forEach
        val imdb = row.imdbId?.trim()?.takeIf { it.isNotEmpty() }
        val parentId = imdb ?: row.tmdbId?.takeIf { it > 0 }?.let { tmdb -> "tmdb:$tmdb" }
            ?: return@forEach
        canonicalBingeCatShowKey(parentId)?.let(ids::add)
    }
    return ids.toList()
}

/**
 * The BingeCat calendar leg's candidate shows: watched shows plus the
 * watchlist/saved shows, deduped within the leg before `foldCalendarSpellings`.
 */
fun bingeCatCalendarShowIds(
    watched: BingeCatWatchedSnapshot?,
    snapshot: BingeCatSnapshot?
): List<String> {
    val ids = LinkedHashSet<String>()
    watched?.shows?.forEach { show ->
        canonicalBingeCatShowKey(show.parentId)?.let(ids::add)
    }
    ids += bingeCatWatchlistShowIds(snapshot)
    return ids.toList()
}
