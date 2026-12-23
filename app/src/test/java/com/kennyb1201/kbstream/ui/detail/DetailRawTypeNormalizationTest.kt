package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Detail routes can arrive with add-on and anime spellings. Both the TV and
 * phone pages and the view model must treat them as series or movie before
 * reminder, runtime, play label, ratings, and watched paths read the type.
 */
class DetailRawTypeNormalizationTest {

    @Test
    fun `series aliases normalize to series`() {
        listOf("series", "Series", "show", "SHOW", "tv", "TV", "anime", "anime.series")
            .forEach { raw ->
                assertEquals(raw, "series", TmdbRepository.normalizeMediaType(raw))
            }
    }

    @Test
    fun `movie aliases normalize to movie`() {
        listOf("movie", "Movie", "anime.movie", "ANIME.MOVIE")
            .forEach { raw ->
                assertEquals(raw, "movie", TmdbRepository.normalizeMediaType(raw))
            }
    }

    @Test
    fun `unknown types stay lowercased and trimmed`() {
        assertEquals("book", TmdbRepository.normalizeMediaType("  BOOK  "))
        assertEquals("", TmdbRepository.normalizeMediaType(""))
    }
}
