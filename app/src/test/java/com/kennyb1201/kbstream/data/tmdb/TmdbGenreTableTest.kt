package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.ui.search.BROWSE_GENRES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilldowns Batch B: one cross-media genre table, consumed by every
 * drilldown rail and by Search, plus the canonical chip merge.
 */
class TmdbGenreTableTest {

    @Test
    fun `paired tv spellings canonicalize onto the movie genre identity`() {
        assertEquals(28, canonicalGenreId(10759))
        assertEquals(12, canonicalGenreId(12))
        assertEquals(878, canonicalGenreId(10765))
        assertEquals(14, canonicalGenreId(14))
        assertEquals(10752, canonicalGenreId(10768))
        assertEquals(10762, canonicalGenreId(10762))
        assertEquals(35, canonicalGenreId(35))
        assertEquals(
            "a raw TV id from a series Detail and the canonical movie id are one genre",
            canonicalGenreId(28),
            canonicalGenreId(10759)
        )
    }

    @Test
    fun `every drilldown rail maps the selected genre to its per-media id`() {
        assertEquals(28, genreIdForMedia(28, isTv = false))
        assertEquals(10759, genreIdForMedia(28, isTv = true))
        assertEquals(10759, genreIdForMedia(10759, isTv = true))
        assertEquals(10765, genreIdForMedia(878, isTv = true))
        assertEquals(878, genreIdForMedia(878, isTv = false))
        assertEquals(10765, genreIdForMedia(14, isTv = true))
        assertEquals(10768, genreIdForMedia(10752, isTv = true))
        assertEquals(35, genreIdForMedia(35, isTv = true))

        assertEquals(
            "movie-only genres have no TV counterpart",
            null,
            genreIdForMedia(27, isTv = true)
        )
        assertEquals(27, genreIdForMedia(27, isTv = false))
        assertEquals(null, genreIdForMedia(10749, isTv = true))
        assertEquals(
            "TV-only genres have no movie counterpart",
            null,
            genreIdForMedia(10762, isTv = false)
        )
        assertEquals(10762, genreIdForMedia(10762, isTv = true))
        assertEquals(
            "an unknown id passes through rather than being dropped",
            9999,
            genreIdForMedia(9999, isTv = true)
        )
    }

    @Test
    fun `tag rail titles send the id valid for that rail's media type`() {
        assertEquals(28, genreRailMediaId(28, "MOVIES · RECENT"))
        assertEquals(28, genreRailMediaId(28, "MOVIES · POPULAR"))
        assertEquals(28, genreRailMediaId(28, "MOVIES · TOP RATED"))
        assertEquals(10759, genreRailMediaId(28, "SERIES · RECENT"))
        assertEquals(10759, genreRailMediaId(28, "SERIES · POPULAR"))
        assertEquals(10759, genreRailMediaId(28, "SERIES · TOP RATED"))

        assertEquals(null, genreRailMediaId(27, "SERIES · POPULAR"))
        assertEquals(27, genreRailMediaId(27, "MOVIES · TOP RATED"))
        assertEquals(null, genreRailMediaId(10762, "MOVIES · RECENT"))
        assertEquals(10762, genreRailMediaId(10762, "SERIES · RECENT"))
        assertEquals(null, genreRailMediaId(28, "ORIGINALS · SERIES · RECENT"))
    }

    @Test
    fun `cross-genre filters map per media and drop rails without a counterpart`() {
        val decade = CrossBase("decade", 1990)
        assertEquals("28", crossGenreWithGenres(decade, 28, isTv = false))
        assertEquals("10759", crossGenreWithGenres(decade, 28, isTv = true))
        assertEquals("27", crossGenreWithGenres(decade, 27, isTv = false))
        assertNull(
            "a TV rail for a movie-only genre drops instead of sending 27",
            crossGenreWithGenres(decade, 27, isTv = true)
        )
        assertNull(
            "a movie rail for a TV-only genre drops instead of sending 10762",
            crossGenreWithGenres(decade, 10762, isTv = false)
        )
        assertEquals("10762", crossGenreWithGenres(decade, 10762, isTv = true))

        val genreBase = CrossBase("genre", 28)
        assertEquals("28,12", crossGenreWithGenres(genreBase, 12, isTv = false))
        assertEquals(
            "two movie genres sharing one TV genre collapse to that single TV id",
            "10759",
            crossGenreWithGenres(genreBase, 12, isTv = true)
        )
        assertNull(
            "a movie-only base has no TV rail even when the chip is TV-only",
            crossGenreWithGenres(CrossBase("genre", 27), 10762, isTv = true)
        )
    }

    @Test
    fun `movie and tv genre lists merge into one canonical chip per genre`() {
        val merged = mergeBrowseGenres(
            movieGenres = listOf(
                TmdbGenre(28, "Action"),
                TmdbGenre(878, "Science Fiction"),
                TmdbGenre(14, "Fantasy"),
                TmdbGenre(27, "Horror")
            ),
            tvGenres = listOf(
                TmdbGenre(10759, "Action & Adventure"),
                TmdbGenre(10765, "Sci-Fi & Fantasy"),
                TmdbGenre(10762, "Kids")
            )
        )

        assertEquals(
            listOf(28, 14, 27, 10762, 878),
            merged.map { it.id }
        )
        assertTrue(
            "the paired TV spellings did not survive as second chips",
            merged.none { it.id == 10759 || it.id == 10765 }
        )
        assertEquals("Action", merged.first { it.id == 28 }.name)
        assertEquals("Science Fiction", merged.first { it.id == 878 }.name)
        assertEquals("Kids", merged.first { it.id == 10762 }.name)
        assertEquals(
            "no two chips carry the same canonical identity",
            merged.map { canonicalGenreId(it.id) }.distinct().size,
            merged.size
        )
    }

    @Test
    fun `localized genre lists merge the same way using movie labels first`() {
        val merged = mergeBrowseGenres(
            movieGenres = listOf(
                TmdbGenre(28, "Acción"),
                TmdbGenre(878, "Ciencia ficción")
            ),
            tvGenres = listOf(
                TmdbGenre(10759, "Acción y aventura"),
                TmdbGenre(10765, "Ciencia ficción y fantasía"),
                TmdbGenre(10762, "Niños")
            )
        )

        assertEquals(
            mapOf(28 to "Acción", 878 to "Ciencia ficción", 10762 to "Niños"),
            merged.associate { it.id to it.name }
        )
    }

    @Test
    fun `browse genres are the canonical table without duplicate pairs`() {
        assertEquals(
            CROSS_MEDIA_GENRES.map { it.canonicalId },
            BROWSE_GENRES.map { it.id }
        )
        assertTrue(BROWSE_GENRES.all { canonicalGenreId(it.id) == it.id })
        assertFalse(
            "paired TV ids are not separate browse chips",
            BROWSE_GENRES.any { it.id in setOf(10759, 10765, 10768) }
        )
        assertTrue(
            "a TV-only genre keeps its own canonical chip",
            BROWSE_GENRES.any { it.id == 10762 }
        )
        assertEquals(
            BROWSE_GENRES.size,
            BROWSE_GENRES.map { canonicalGenreId(it.id) }.distinct().size
        )
    }

    @Test
    fun `detail vocabulary keeps both spellings pointing at canonical identity`() {
        val vocabulary = canonicalGenreVocabulary(
            listOf(
                TmdbGenre(28, "Action"),
                TmdbGenre(878, "Science Fiction"),
                TmdbGenre(10762, "Kids")
            )
        )

        assertEquals(28, vocabulary.first { it.name == "Action" }.id)
        assertEquals(28, vocabulary.first { it.name == "Action & Adventure" }.id)
        assertEquals(878, vocabulary.first { it.name == "Science Fiction" }.id)
        assertEquals(878, vocabulary.first { it.name == "Sci-Fi & Fantasy" }.id)
        assertEquals(10762, vocabulary.first { it.name == "Kids" }.id)
    }
}
