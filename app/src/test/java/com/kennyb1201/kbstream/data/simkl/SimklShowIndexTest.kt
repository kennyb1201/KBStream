package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The index must answer exactly what the walk answered (F4, spec 2026-12-08).
 *
 * A faster lookup that finds a different show is not a performance fix, it is a
 * wrong badge and a wrong watched set - so the equivalence test below runs the
 * old scan verbatim over generated libraries and compares object identity.
 */
class SimklShowIndexTest {

    @Test
    fun `an imdb id finds its item`() {
        val index = SimklShowIndex.of(listOf(item("tt1", 1), item("tt2", 2)))
        assertEquals("tt2", index.find("tt2", null)?.show?.ids?.imdb)
    }

    @Test
    fun `a tmdb id finds its item when no imdb id is known`() {
        val index = SimklShowIndex.of(listOf(item("tt1", 1), item("tt2", 2)))
        assertEquals(2, index.find(null, 2)?.show?.ids?.tmdb)
        assertEquals("tmdb beats a blank imdb", 1, index.find("", 1)?.show?.ids?.tmdb)
    }

    @Test
    fun `neither id present or known is a miss`() {
        val index = SimklShowIndex.of(listOf(item("tt1", 1)))
        assertNull(index.find("tt9", 9))
        assertNull(index.find(null, null))
        assertNull(SimklShowIndex.of(emptyList()).find("tt1", 1))
    }

    @Test
    fun `a duplicated id keeps the first occurrence`() {
        val first = item("tt1", 1)
        val second = item("tt1", 1)
        val index = SimklShowIndex.of(listOf(first, second))
        assertSame(first, index.find("tt1", null))
    }

    @Test
    fun `the earlier item in list order wins even when the ids disagree`() {
        // Item 0 matches only by TMDB, item 1 only by IMDb. The walk returned
        // item 0 (it was first and matched), so the index must too.
        val byTmdb = item("ttA", 42)
        val byImdb = item("ttB", 43)
        val index = SimklShowIndex.of(listOf(byTmdb, byImdb))
        assertSame(byTmdb, index.find("ttB", 42))
    }

    @Test
    fun `index and scan agree on every id in a generated library`() {
        val shows = ArrayList<SimklWatchingShowDetailedItem>()
        var seed = 7L
        repeat(400) { position ->
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val imdb = if (position % 7 == 0) null else "tt${(seed ushr 33) % 60}"
            val tmdb = if (position % 5 == 0) null else ((seed ushr 40) % 60).toInt()
            shows += item(imdb, tmdb)
        }
        val index = SimklShowIndex.of(shows)

        for (imdb in listOf(null, "", "tt0", "tt1", "tt13", "tt59", "tt999")) {
            for (tmdb in listOf(null, 0, 1, 12, 59, 999)) {
                assertEquals(
                    "imdb=$imdb tmdb=$tmdb",
                    scan(shows, imdb, tmdb),
                    index.find(imdb, tmdb)
                )
            }
        }
    }

    /** The lookup this index replaced, kept here as the reference. */
    private fun scan(
        shows: List<SimklWatchingShowDetailedItem>,
        imdbId: String?,
        tmdbId: Int?
    ): SimklWatchingShowDetailedItem? = shows.firstOrNull { item ->
        (!imdbId.isNullOrBlank() && item.show?.ids?.imdb == imdbId) ||
            (tmdbId != null && item.show?.ids?.tmdb == tmdbId)
    }

    private fun item(imdb: String?, tmdb: Int?): SimklWatchingShowDetailedItem =
        SimklWatchingShowDetailedItem(
            show = SimklWatchingShow(
                title = imdb ?: "tmdb:$tmdb",
                poster = null,
                year = null,
                runtime = null,
                ids = SimklPlaybackIds(
                    simkl = null,
                    slug = null,
                    imdb = imdb,
                    tmdb = tmdb,
                    tvdb = null,
                    tvdbSlug = null,
                    traktSlug = null
                )
            ),
            status = null,
            lastWatchedAt = null,
            nextToWatch = null,
            watchedEpisodesCount = null,
            totalEpisodesCount = null,
            notAiredEpisodesCount = null
        )
}
