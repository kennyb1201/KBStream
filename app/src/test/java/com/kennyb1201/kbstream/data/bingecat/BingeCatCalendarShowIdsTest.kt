package com.kennyb1201.kbstream.data.bingecat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The BingeCat calendar leg's candidate ids (spec 2026-12-16, F1).
 *
 * BingeCat-only profiles used to see only shows they had already watched,
 * because the calendar leg read the watched timeline alone. The saved snapshot
 * already carries the watchlist and saved rows under the existing `lists:read`
 * grant; these tests pin the pure mapping from those rows to the calendar's
 * parent ids without touching the network or a new scope.
 */
class BingeCatCalendarShowIdsTest {

    private fun row(
        title: String = "Show",
        imdb: String? = null,
        tmdb: Int? = null,
        isMovie: Boolean = false
    ) = BingeCatRow(
        title = title,
        year = 2026,
        tmdbId = tmdb,
        imdbId = imdb,
        isMovie = isMovie
    )

    private fun snapshot(
        watchlist: List<BingeCatRow> = emptyList(),
        saved: List<BingeCatRow> = emptyList()
    ) = BingeCatSnapshot(
        watchlist = watchlist,
        saved = saved,
        lists = emptyList(),
        watched = emptySet(),
        refreshedAtMs = 1L,
        profileId = "profile-1",
        mappedId = 7L
    )

    @Test
    fun `watchlisted and saved shows become calendar ids with imdb first`() {
        val saved = snapshot(
            watchlist = listOf(row("Unstarted", imdb = "tt101", tmdb = 101)),
            saved = listOf(row("Saved", tmdb = 202))
        )

        assertEquals(
            "IMDb wins when present, tmdb is the fallback",
            listOf("tt101", "tmdb:202"),
            bingeCatWatchlistShowIds(saved)
        )
        assertEquals(
            "the leg's source list carries both halves",
            listOf("tt101", "tmdb:202"),
            bingeCatCalendarShowIds(watched = null, snapshot = saved)
        )
    }

    @Test
    fun `movies, missing ids and duplicates contribute no extra candidate`() {
        val saved = snapshot(
            watchlist = listOf(
                row("Film", tmdb = 999, isMovie = true),
                row("No ids"),
                row("Show", tmdb = 42)
            ),
            saved = listOf(
                row("Film saved", imdb = "tt999", isMovie = true),
                row("Show again", tmdb = 42)
            )
        )

        assertEquals(
            "movies are excluded and repeated show ids collapse within the leg",
            listOf("tmdb:42"),
            bingeCatWatchlistShowIds(saved)
        )
        assertEquals(
            listOf("tmdb:42"),
            bingeCatCalendarShowIds(watched = null, snapshot = saved)
        )
    }

    @Test
    fun `watched shows keep their plays and an unstarted watchlisted show stays untinted`() {
        val watched = BingeCatWatchedSnapshot(
            listOf(
                BingeCatWatchedShow(parentId = "tt303", episodes = setOf(2 to 5)),
                BingeCatWatchedShow(parentId = "tmdb:202", episodes = setOf(1 to 1))
            )
        )
        val saved = snapshot(
            watchlist = listOf(row("Unstarted", tmdb = 404)),
            saved = listOf(row("Already watched", tmdb = 202))
        )

        assertEquals(
            "watched first, then watchlist/saved, with the shared show deduped",
            listOf("tt303", "tmdb:202", "tmdb:404"),
            bingeCatCalendarShowIds(watched = watched, snapshot = saved)
        )
        assertEquals(
            "the watched play is still available for tinting",
            setOf(2 to 5),
            watched.watchedEpisodesFor(listOf("tt303"))
        )
        assertTrue(
            "a watchlisted show with no plays has no tint",
            watched.watchedEpisodesFor(listOf("tmdb:404")).isEmpty()
        )
    }

    @Test
    fun `no snapshot and no watched timeline answer with no BingeCat candidates`() {
        assertTrue(bingeCatWatchlistShowIds(null).isEmpty())
        assertTrue(bingeCatCalendarShowIds(null, null).isEmpty())
        assertTrue(bingeCatCalendarShowIds(null, snapshot()).isEmpty())
    }
}
