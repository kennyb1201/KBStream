package com.kennyb1201.kbstream.data.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The trailer's display name (2026-12-07).
 *
 * Reported: the fullscreen player called every trailer "Trailer". The name is
 * composed from the title it belongs to and the TMDB video's own name, and the
 * four branches below are the whole rule - including the two that matter for
 * the field report: a TMDB name that already says the title is not repeated, and
 * a teaser/clip keeps its own name instead of being relabelled "Trailer".
 */
class TrailerDisplayNameTest {

    @Test
    fun `title and video name are both named`() {
        assertEquals(
            "Dune: Part Two — Official Trailer",
            TrailerDisplayName.of("Dune: Part Two", "Official Trailer")
        )
    }

    @Test
    fun `a video name that already contains the title is not repeated`() {
        assertEquals(
            "Dune: Part Two - Official Trailer",
            TrailerDisplayName.of("Dune: Part Two", "Dune: Part Two - Official Trailer")
        )
        // Case-insensitive: TMDB's casing does not match the title's.
        assertEquals(
            "DUNE: PART TWO | Trailer",
            TrailerDisplayName.of("Dune: Part Two", "DUNE: PART TWO | Trailer")
        )
    }

    @Test
    fun `title alone gets the trailer word`() {
        assertEquals("Dune: Part Two — Trailer", TrailerDisplayName.of("Dune: Part Two", null))
        assertEquals("Dune: Part Two — Trailer", TrailerDisplayName.of("Dune: Part Two", "   "))
    }

    @Test
    fun `video name alone is the name`() {
        assertEquals("Official Trailer 2", TrailerDisplayName.of(null, "Official Trailer 2"))
        assertEquals("Official Trailer 2", TrailerDisplayName.of("", "Official Trailer 2"))
    }

    @Test
    fun `neither known is the last-resort fallback`() {
        assertEquals("Trailer", TrailerDisplayName.of(null, null))
        assertEquals("Trailer", TrailerDisplayName.of("  ", "\t"))
    }

    @Test
    fun `a teaser, a clip and a featurette keep their own name`() {
        assertEquals("Teaser", TrailerDisplayName.of(null, "Teaser"))
        assertEquals("The Mandalorian — Clip: The Reunion", TrailerDisplayName.of("The Mandalorian", "Clip: The Reunion"))
        assertEquals("Featurette", TrailerDisplayName.of("", "Featurette"))
        // A title plus a teaser is still named by both, and never becomes
        // "… — Trailer".
        assertEquals(
            "The Mandalorian — Official Teaser",
            TrailerDisplayName.of("The Mandalorian", "Official Teaser")
        )
    }

    @Test
    fun `whitespace is trimmed on both inputs`() {
        assertEquals(
            "Dune: Part Two — Official Trailer",
            TrailerDisplayName.of("  Dune: Part Two  ", "  Official Trailer  ")
        )
    }
}
