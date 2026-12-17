package com.kennyb1201.kbstream.data.trakt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktShelfReadRulesTest {

    private fun entry(
        isMovie: Boolean,
        id: Int,
        title: String,
        collectedAt: String? = null,
        rank: Int? = null
    ) = TraktListEntry(
        media = TraktMediaEntry(
            title = title,
            ids = TraktIds(trakt = id, imdb = "tt$id", tmdb = id)
        ),
        isMovie = isMovie,
        rank = rank,
        collectedAt = collectedAt
    )

    @Test
    fun `collection merges halves, dedupes and sorts newest collected first`() {
        val movies = listOf(
            entry(true, 1, "Old", "2024-01-01T00:00:00.000Z"),
            entry(true, 1, "Old duplicate", "2025-01-01T00:00:00.000Z"),
            entry(true, 2, "New", "2026-01-01T00:00:00.000Z")
        )
        val shows = listOf(
            entry(false, 3, "Show", "2025-06-01T00:00:00.000Z"),
            entry(false, 3, "Show duplicate", "2026-06-01T00:00:00.000Z")
        )

        val merged = mergeTraktCollectionEntries(movies, shows)

        assertEquals(listOf("New", "Show", "Old"), merged.map { it.media.title })
        assertEquals(3, merged.size)
    }

    @Test
    fun `favorites keep Trakt rank order rather than timestamp order`() {
        val movies = listOf(
            entry(true, 1, "Second", "2026-01-01T00:00:00.000Z", rank = 2),
            entry(true, 2, "Fourth", "2024-01-01T00:00:00.000Z", rank = 4)
        )
        val shows = listOf(
            entry(false, 3, "First", "2020-01-01T00:00:00.000Z", rank = 1),
            entry(false, 4, "Third", "2025-01-01T00:00:00.000Z", rank = 3)
        )

        val ordered = orderTraktFavoriteEntries(movies, shows)

        assertEquals(
            listOf("First", "Second", "Third", "Fourth"),
            ordered.map { it.media.title }
        )
    }

    @Test
    fun `failed half contributes nothing and both failed is a read failure`() {
        val good = TraktShelfHalfRead(
            entries = listOf(entry(true, 1, "Film")),
            answered = true,
            status = TraktShelfReadStatus.OK
        )
        val failed = TraktShelfHalfRead(
            entries = listOf(entry(true, 9, "Ignored")),
            answered = false,
            status = TraktShelfReadStatus.FAILED
        )

        val one = combineTraktShelfHalves(listOf(good, failed)) { halves ->
            mergeTraktCollectionEntries(*halves.toTypedArray())
        }
        assertTrue(one.answered)
        assertEquals(1, one.entries.size)

        val both = combineTraktShelfHalves(listOf(failed, failed)) { halves ->
            mergeTraktCollectionEntries(*halves.toTypedArray())
        }
        assertFalse(both.answered)
        assertEquals(TraktShelfReadStatus.FAILED, both.status)
        assertTrue(both.entries.isEmpty())
    }

    @Test
    fun `parked guard keeps partial pages and empty park is not answered`() {
        val partial = TraktShelfHalfRead(
            entries = listOf(entry(true, 1, "Film")),
            answered = true,
            status = TraktShelfReadStatus.PARKED
        )
        val emptyParked = TraktShelfHalfRead(
            entries = emptyList(),
            answered = false,
            status = TraktShelfReadStatus.PARKED
        )
        val ok = TraktShelfHalfRead(
            entries = emptyList(),
            answered = true,
            status = TraktShelfReadStatus.OK
        )

        val kept = combineTraktShelfHalves(listOf(partial, ok)) { halves ->
            mergeTraktCollectionEntries(*halves.toTypedArray())
        }
        assertEquals(1, kept.entries.size)
        assertTrue(kept.answered)
        assertEquals(TraktShelfReadStatus.PARKED, kept.status)

        val notAnswered = combineTraktShelfHalves(listOf(emptyParked, emptyParked)) {
            emptyList()
        }
        assertFalse(notAnswered.answered)
        assertEquals(TraktShelfReadStatus.PARKED, notAnswered.status)
    }

    @Test
    fun `collection and favorites write bodies carry ids only and refuse id-less titles`() {
        val movie = traktShelfWriteBody(true, "tt123", 123)
        assertEquals("tt123", movie?.movies?.single()?.ids?.imdb)
        assertEquals(123, movie?.movies?.single()?.ids?.tmdb)
        assertNull(movie?.movies?.single()?.title)
        assertNull(movie?.movies?.single()?.year)
        assertNull(movie?.shows)

        val show = traktShelfWriteBody(false, null, 456)
        assertEquals(456, show?.shows?.single()?.ids?.tmdb)
        assertNull(show?.movies)

        assertNull(traktShelfWriteBody(true, null, null))
        assertNull(traktShelfWriteBody(false, "bad", 0))
    }
}
