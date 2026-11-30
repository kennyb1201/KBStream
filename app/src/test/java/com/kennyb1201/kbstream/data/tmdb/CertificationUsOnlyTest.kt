package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.data.sync.KidsMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The kids gate reads the US certification ONLY, while display keeps the
 * foreign fallback (spec 2026-11-30).
 *
 * The field case: South Park (TMDB 2190) showed `TV-Y` on a strict PG kids
 * profile and passed the ceiling, while every real-world source says TV-MA.
 * `certification()` answers the first foreign rating when there is no US entry,
 * so a single foreign string could decide a US ceiling question. The gate now
 * reads [certificationUsOnly]: no US entry means unknown, and unknown is dropped
 * on a strict ceiling by [KidsMode.allowed] - the rule that already exists.
 *
 * These execute the read and the decision, not a description of them: the two
 * functions are pure over a payload.
 */
class CertificationUsOnlyTest {

    // ── series: content_ratings ─────────────────────────────────────────

    private fun series(vararg ratings: Pair<String, String?>): TmdbDetail =
        TmdbDetail(
            id = 2190,
            contentRatings = TmdbTvContentRatings(
                results = ratings.map { (country, rating) ->
                    TmdbTvContentRating(iso31661 = country, rating = rating)
                }
            )
        )

    @Test
    fun `a US entry is the gate's answer`() {
        val detail = series("US" to "TV-MA", "GB" to "15")
        assertEquals("TV-MA", detail.certificationUsOnly(isMovie = false))
        assertEquals("TV-MA", detail.certification(isMovie = false))
    }

    @Test
    fun `no US entry is unknown to the gate, whatever the foreign rating says`() {
        // The leak: a foreign TV-Y ranked 0 and passed a PG ceiling.
        val low = series("GB" to "TV-Y")
        assertNull(
            "a foreign rating must not decide a US ceiling - not even a low one",
            low.certificationUsOnly(isMovie = false)
        )
        // And the other direction: a foreign TV-MA must not ADMIT either; the
        // gate has to treat both as unknown and let the ceiling rule decide.
        val high = series("GB" to "TV-MA")
        assertNull(
            "a foreign rating must not decide a US ceiling - not even a high one",
            high.certificationUsOnly(isMovie = false)
        )
    }

    @Test
    fun `the display still shows the foreign rating the gate refused`() {
        val detail = series("GB" to "TV-Y")
        assertNull(detail.certificationUsOnly(isMovie = false))
        assertEquals(
            "Detail keeps the fallback on purpose: the gate and the meta row diverge",
            "TV-Y",
            detail.certification(isMovie = false)
        )
    }

    @Test
    fun `a blank US entry does not fall through to a foreign rating`() {
        val detail = series("US" to " ", "GB" to "TV-Y")
        assertNull(
            "the US entry exists and says nothing - that is unknown, not the next country's",
            detail.certificationUsOnly(isMovie = false)
        )
        assertEquals("TV-Y", detail.certification(isMovie = false))
    }

    @Test
    fun `an empty rating array and a missing payload are both unknown`() {
        assertNull(series().certificationUsOnly(isMovie = false))
        assertNull(TmdbDetail(id = 2190).certificationUsOnly(isMovie = false))
    }

    // ── films: release_dates ────────────────────────────────────────────

    private fun film(vararg countries: Pair<String, String?>): TmdbDetail =
        TmdbDetail(
            id = 2190,
            releaseDates = TmdbMovieReleaseDates(
                results = countries.map { (country, cert) ->
                    TmdbMovieReleaseDatesResult(
                        iso31661 = country,
                        releaseDates = listOf(TmdbMovieReleaseDateEntry(certification = cert))
                    )
                }
            )
        )

    @Test
    fun `a film's US certificate is read from its US release_dates entry`() {
        val detail = film("US" to "R", "GB" to "12A")
        assertEquals("R", detail.certificationUsOnly(isMovie = true))
    }

    @Test
    fun `a film with no US release_dates entry is unknown to the gate`() {
        assertNull(film("GB" to "PG").certificationUsOnly(isMovie = true))
        assertNull(film("GB" to "18").certificationUsOnly(isMovie = true))
    }

    @Test
    fun `a film whose US entry carries no certificate does not fall through`() {
        val detail = film("US" to null, "GB" to "PG")
        assertNull(detail.certificationUsOnly(isMovie = true))
        assertEquals("PG", detail.certification(isMovie = true))
    }

    // ── what the ceiling does with the answer ───────────────────────────

    @Test
    fun `the leak case is closed by the ceiling's own unknown rule`() {
        val southParkLike = series("GB" to "TV-Y")
        val strict = KidsMode.CEIL_PG

        // The old read: a foreign TV-Y ranked 0, so a strict PG profile admitted
        // the title - exactly the field report.
        assertTrue(
            "guard: the display read would have let this through the ceiling",
            KidsMode.allowed(strict, southParkLike.certification(isMovie = false))
        )
        assertFalse(
            "the gate's unknown is dropped on a strict ceiling",
            KidsMode.allowed(strict, southParkLike.certificationUsOnly(isMovie = false))
        )
        assertTrue(
            "and kept only on the loosest ceiling, as the known-unknown rule says",
            KidsMode.allowed(KidsMode.CEIL_PG13, southParkLike.certificationUsOnly(isMovie = false))
        )
    }
}
