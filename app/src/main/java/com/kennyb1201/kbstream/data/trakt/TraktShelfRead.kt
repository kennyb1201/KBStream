package com.kennyb1201.kbstream.data.trakt

/** The answer state of one Trakt collection/favorites read. */
enum class TraktShelfReadStatus { OK, FAILED, PARKED }

/**
 * One Trakt collection/favorites read, with the distinction the Library rail
 * needs: a genuine empty answer is [answered], while a failed read is not.
 */
data class TraktShelfReadResult(
    val entries: List<TraktListEntry>,
    val status: TraktShelfReadStatus,
    val answered: Boolean
)

/** One paged half of a collection/favorites read, before merging. */
internal data class TraktShelfHalfRead(
    val entries: List<TraktListEntry>,
    val answered: Boolean,
    val status: TraktShelfReadStatus
)

/**
 * Combines the two halves: an answered half contributes, a failed half with no
 * rows contributes nothing, and a parked guard keeps partial rows when it has
 * them. Both halves unanswered is a read failure, never an empty answer.
 */
internal fun combineTraktShelfHalves(
    parts: List<TraktShelfHalfRead>,
    merge: (List<List<TraktListEntry>>) -> List<TraktListEntry>
): TraktShelfReadResult {
    val anyAnswered = parts.any { it.answered }
    val anyParked = parts.any { it.status == TraktShelfReadStatus.PARKED }
    val anyFailed = parts.any { it.status == TraktShelfReadStatus.FAILED }
    val status = when {
        !anyAnswered ->
            if (anyParked) TraktShelfReadStatus.PARKED else TraktShelfReadStatus.FAILED
        anyParked -> TraktShelfReadStatus.PARKED
        anyFailed -> TraktShelfReadStatus.FAILED
        else -> TraktShelfReadStatus.OK
    }
    return TraktShelfReadResult(
        entries = merge(parts.map { if (it.answered) it.entries else emptyList() }),
        status = status,
        answered = anyAnswered
    )
}

/** Stable identity for one collection/favorites entry across pages and halves. */
internal fun traktShelfEntryKey(entry: TraktListEntry): String {
    val ids = entry.media.ids
    val id = ids?.trakt?.toString()
        ?: ids?.imdb
        ?: ids?.tmdb?.toString()
        ?: ids?.slug
        ?: "${entry.media.title}:${entry.media.year}"
    return "${if (entry.isMovie) "movie" else "show"}:$id"
}

/**
 * Merges the collection's movie and show halves: one row per title, newest
 * `collected_at` / `last_collected_at` first. Ties keep the read order.
 */
internal fun mergeTraktCollectionEntries(
    vararg halves: List<TraktListEntry>
): List<TraktListEntry> = halves.asSequence()
    .flatten()
    .distinctBy(::traktShelfEntryKey)
    .sortedByDescending { it.collectedAt.orEmpty() }
    .toList()

/**
 * The ids-only add body the collection/favorites writes share. Null when no
 * addressable id exists, so no request is made for an id-less title.
 */
internal fun traktShelfWriteBody(
    isMovie: Boolean,
    imdbId: String?,
    tmdbId: Int?
): TraktSyncHistoryRequest? {
    val ids = TraktIds(
        imdb = imdbId?.trim()?.takeIf { it.startsWith("tt") },
        tmdb = tmdbId?.takeIf { it > 0 }
    )
    if (ids.imdb == null && ids.tmdb == null) return null
    return TraktSyncHistoryRequest(
        movies = if (isMovie) listOf(TraktMediaEntry(ids = ids)) else null,
        shows = if (isMovie) null else listOf(TraktShowHistoryEntry(ids = ids))
    )
}

/**
 * Merges the favorites movie and show halves and keeps Trakt's rank order as
 * the canonical order; entries without a rank keep their relative position.
 */
internal fun orderTraktFavoriteEntries(
    vararg halves: List<TraktListEntry>
): List<TraktListEntry> = halves.asSequence()
    .flatten()
    .distinctBy(::traktShelfEntryKey)
    .sortedWith(
        compareBy<TraktListEntry> { it.rank == null }.thenBy { it.rank ?: 0 }
    )
    .toList()
