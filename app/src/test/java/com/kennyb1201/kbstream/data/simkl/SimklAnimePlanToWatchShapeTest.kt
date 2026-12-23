package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Official Simkl schema fixture for GET /sync/all-items/anime/plantowatch. */
class SimklAnimePlanToWatchShapeTest {
    private val fixture = """
        {
          "anime": [
            {
              "status": "plantowatch",
              "anime_type": "tv",
              "show": {
                "title": "Example Anime",
                "poster": "00/exampleposter",
                "year": 2026,
                "ids": {
                  "simkl": 123456,
                  "slug": "example-anime",
                  "imdb": "tt1234567",
                  "tmdb": 123456
                }
              }
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `verified anime bucket parses with show identity`() {
        val rows = parseSimklAnimePlanToWatchBody(fixture)!!
        assertEquals(1, rows.size)
        assertEquals("series", rows[0].mediaType)
        assertEquals("Example Anime", rows[0].title)
        assertEquals(123456, rows[0].simklId)
        assertEquals(123456, rows[0].tmdbId)
        assertEquals("tt1234567", rows[0].imdbId)
    }

    @Test
    fun `empty object is a valid empty answer`() {
        assertTrue(parseSimklAnimePlanToWatchBody("{}")!!.isEmpty())
    }

    @Test
    fun `an unexpected bare array is rejected instead of guessed`() {
        assertNull(parseSimklAnimePlanToWatchBody("[]"))
    }

    @Test
    fun `a show wrapper is rejected for the anime shape gate`() {
        assertNull(parseSimklAnimePlanToWatchBody("""{"shows":[]}"""))
    }
}
