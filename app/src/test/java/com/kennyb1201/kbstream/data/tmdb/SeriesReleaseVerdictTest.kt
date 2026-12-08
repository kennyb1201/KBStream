package com.kennyb1201.kbstream.data.tmdb

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Has this series started airing yet?" - the series half of Hide Unreleased
 * Titles (2026-12-07, Kenny's billboard report).
 *
 * The switch exempted every non-movie before any lookup ("series always pass"),
 * which is how the Harry Potter series was dealt onto the billboard six weeks
 * before its premiere. The replacement rule has to be exactly as conservative as
 * the movie one - it hides a show only when a date PROVES it has not started -
 * while still letting a returning show through on the strength of the episodes
 * it has already aired.
 *
 * The rows below are the contract, in the four directions that matter:
 *
 *  - a first air date in the future is `false`, today or in the past is `true`;
 *  - no parseable date at all is `null`, and null keeps the title;
 *  - an ALREADY AIRED episode beats a contradicting first-air field, because a
 *    last episode cannot exist for a show that never aired;
 *  - a returning show's future NEXT episode is not evidence of anything.
 */
class SeriesReleaseVerdictTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 7)

    private fun series(
        firstAirDate: String? = null,
        lastAirDate: String? = null,
        nextAirDate: String? = null,
        status: String? = null
    ): TmdbDetail =
        TmdbDetail(
            id = 1,
            name = "Fixture",
            status = status,
            firstAirDate = firstAirDate,
            lastEpisodeToAir = lastAirDate?.let { TmdbEpisodeAirInfo(airDate = it) },
            nextEpisodeToAir = nextAirDate?.let { TmdbEpisodeAirInfo(airDate = it) }
        )

    // ── the date decides ──────────────────────────────────────────────────

    @Test
    fun `a series that premieres later is not released`() {
        // Kenny's case: the Harry Potter series, premiering Dec 25.
        assertEquals(false, series(firstAirDate = "2026-12-25").isSeriesReleased(today))
        assertEquals(false, series(firstAirDate = "2027-01-01").isSeriesReleased(today))
    }

    @Test
    fun `a series that premieres today is released`() {
        assertEquals(true, series(firstAirDate = "2026-12-07").isSeriesReleased(today))
    }

    @Test
    fun `a series that premiered in the past is released`() {
        assertEquals(true, series(firstAirDate = "2023-04-01").isSeriesReleased(today))
    }

    @Test
    fun `an unknown date keeps the show`() {
        // Blank, malformed and absent are all "no evidence", never "unreleased":
        // the filter may only hide what it can prove, exactly as the movie verdict
        // does with a payload that carries no dates.
        assertNull(series(firstAirDate = null).isSeriesReleased(today))
        assertNull(series(firstAirDate = "").isSeriesReleased(today))
        assertNull(series(firstAirDate = "   ").isSeriesReleased(today))
        assertNull(series(firstAirDate = "TBA").isSeriesReleased(today))
        assertNull(series(firstAirDate = "2026-13-45").isSeriesReleased(today))
        assertNull(series(firstAirDate = "not-a-date").isSeriesReleased(today))
    }

    // ── aired evidence beats a bad first-air field ────────────────────────

    @Test
    fun `an aired episode wins over a future first air date`() {
        assertEquals(
            "a last episode that has AIRED cannot belong to a show that has not " +
                "started; TMDB's first_air_date is the field that drifts",
            true,
            series(firstAirDate = "2026-12-25", lastAirDate = "2026-11-30")
                .isSeriesReleased(today)
        )
        assertEquals(
            "and an episode airing today has aired",
            true,
            series(firstAirDate = "2026-12-25", lastAirDate = "2026-12-07")
                .isSeriesReleased(today)
        )
    }

    @Test
    fun `a future last episode is not evidence that anything aired`() {
        // No first-air date at all and a scheduled episode: still unknown, so the
        // show is kept rather than hidden on a date that has not happened.
        assertNull(series(lastAirDate = "2026-12-25").isSeriesReleased(today))
    }

    @Test
    fun `a returning series with a future next episode is released`() {
        // Rule 3 of the spec: a next season in the future must never hide a show
        // that has already started.
        assertEquals(
            true,
            series(
                firstAirDate = "2019-06-01",
                lastAirDate = "2026-11-20",
                nextAirDate = "2027-03-01",
                status = "Returning Series"
            ).isSeriesReleased(today)
        )
        assertEquals(
            "and even the next episode alone, with a past first air date, is no " +
                "reason to hide it",
            true,
            series(firstAirDate = "2019-06-01", nextAirDate = "2027-03-01")
                .isSeriesReleased(today)
        )
    }

    // ── status is never the evidence ──────────────────────────────────────

    @Test
    fun `lifecycle status alone does not hide a series`() {
        // "Planned" / "In Production" lag reality and are also what a returning
        // production says between seasons. With no future date there is nothing
        // to prove, so the show is kept.
        listOf("Planned", "In Production", "Post Production", "Returning Series", "Ended")
            .forEach { status ->
                assertNull(
                    "'$status' with no first air date must not be hidden",
                    series(status = status).isSeriesReleased(today)
                )
            }

        assertEquals(
            "'Planned' does not rescue a show whose first air date is in the future " +
                "either - the date does the work, not the status",
            false,
            series(firstAirDate = "2026-12-25", status = "Planned").isSeriesReleased(today)
        )
    }

    // ── the movie verdict must not have moved ─────────────────────────────

    @Test
    fun `the series verdict does not change the movie answer`() {
        // A show with a future first air date is `false` here and would be `null`
        // through the movie rule (no release dates, no unreleased status): the two
        // questions are deliberately separate, and the movie one keeps its US-first
        // digital/physical semantics.
        val show = series(firstAirDate = "2026-12-25")

        assertEquals(false, show.isSeriesReleased(today))
        assertNull(
            "a series detail is not a movie with a home release",
            show.isAvailableAtHome(today)
        )
    }

    // ── actor credits (F5's positive-future test) ─────────────────────────

    private fun credit(
        mediaType: String?,
        releaseDate: String? = null,
        firstAirDate: String? = null
    ): TmdbPersonCredit =
        TmdbPersonCredit(
            id = 1,
            title = "Fixture",
            mediaType = mediaType,
            releaseDate = releaseDate,
            firstAirDate = firstAirDate
        )

    @Test
    fun `a future credit is unaired and a past or unknown one is not`() {
        assertTrue(credit("series", firstAirDate = "2026-12-25").isUnairedCredit(today))
        assertTrue(credit("tv", firstAirDate = "2026-12-25").isUnairedCredit(today))
        assertTrue(credit("show", firstAirDate = "2026-12-25").isUnairedCredit(today))
        assertTrue(credit("movie", releaseDate = "2026-12-25").isUnairedCredit(today))

        assertFalse(
            "a series credit that has started airing stays",
            credit("series", firstAirDate = "2026-12-07").isUnairedCredit(today)
        )
        assertFalse(
            "and so does a movie that is already out - filmography has no " +
                "theatrical-window rule (spec 2026-12-07, F5)",
            credit("movie", releaseDate = "2026-06-01").isUnairedCredit(today)
        )
        assertFalse(
            "blank and malformed dates stay",
            credit("series", firstAirDate = "TBA").isUnairedCredit(today) ||
                credit("movie", releaseDate = "").isUnairedCredit(today)
        )
        assertFalse(
            "an unknown media type stays: the rule only hides what it can prove",
            credit(null, releaseDate = "2026-12-25", firstAirDate = "2026-12-25")
                .isUnairedCredit(today) ||
                credit("anime", firstAirDate = "2026-12-25").isUnairedCredit(today)
        )
    }

    @Test
    fun `a series credit reads its FIRST AIR date, not a release date`() {
        // The two date fields describe different things, and a person payload can
        // carry either; reading the wrong one would hide a show that has aired.
        assertFalse(
            credit("series", releaseDate = "2027-01-01", firstAirDate = "2020-01-01")
                .isUnairedCredit(today)
        )
        assertFalse(
            credit("movie", releaseDate = "2020-01-01", firstAirDate = "2027-01-01")
                .isUnairedCredit(today)
        )
    }
}
