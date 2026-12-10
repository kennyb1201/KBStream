package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDateEntry
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDates
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDatesResult
import com.kennyb1201.kbstream.data.tmdb.isAvailableAtHome
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Because You Watched passes the digital-release filter (spec 2026-12-09).
 *
 * Reported: Focker In-Law sat in the end-credits BYW row while Settings' digital
 * filter was on, with a digital release of 2026-12-29 and theatres only at the
 * time. The Home rails had already hidden it - they pass every row through the
 * app's availability verdict - so the row that suggests what to watch NEXT was
 * the one surface recommending a title nobody could watch yet.
 *
 * Two halves, both pinned here:
 *
 *  - the RULE the row now asks: a movie whose only home release is in the future
 *    is not available, and a title with no date at all is kept (the filter only
 *    hides what it can prove) - the same [isAvailableAtHome] Home reads;
 *  - the WIRING: the BYW builder hands its picks to
 *    [TmdbRepository.filterByHomeAvailability], the shared pass, keyed by the
 *    title's id and its own media type, and makes no second copy of the date
 *    rule. The pass answers the list unchanged when the switch is off, which is
 *    what keeps "absent with the filter on" and "present with it off" one path.
 */
class BywDigitalReleaseContractTest {

    private val today: LocalDate = LocalDate.now()

    private data class Release(val country: String, val type: Int, val date: LocalDate)

    private fun movie(status: String? = null, vararg releases: Release): TmdbDetail =
        TmdbDetail(
            id = 1,
            title = "Focker In-Law",
            status = status,
            releaseDates = TmdbMovieReleaseDates(
                results = releases.groupBy { it.country }.map { (country, rows) ->
                    TmdbMovieReleaseDatesResult(
                        iso31661 = country,
                        releaseDates = rows.map { row ->
                            TmdbMovieReleaseDateEntry(
                                releaseDate = row.date.toString(),
                                type = row.type
                            )
                        }
                    )
                }
            )
        )

    // ── 1. the verdict, on the reported title's own shape ───────────────────

    @Test
    fun `a movie in theatres now with a future digital date is not available`() {
        // The field row: a theatrical release 20 days ago (inside the theatrical
        // window) and a digital release 20 days from now.
        val focker = movie(
            status = "Released",
            Release("US", 3, today.minusDays(20)),
            Release("US", 4, today.plusDays(20))
        )
        assertEquals(false, focker.isAvailableAtHome(today))
    }

    @Test
    fun `a digital date that has landed is available again`() {
        val released = movie(
            status = "Released",
            Release("US", 3, today.minusDays(60)),
            Release("US", 4, today.minusDays(20))
        )
        assertEquals(true, released.isAvailableAtHome(today))
    }

    @Test
    fun `no date and no status is unknown, and an unknown title stays`() {
        assertNull(movie(null).isAvailableAtHome(today))
    }

    // ── 2. the BYW builder asks that verdict ────────────────────────────────

    @Test
    fun `the BYW row passes its picks through the shared availability pass`() {
        val byw = normalized(stripComments(source(BYW)))
        assertTrue(
            "the row's own builder hands its picks to the pass Home's rails use",
            byw.contains("repo.filterByHomeAvailability(") &&
                byw.contains("items = picks,")
        )
        assertTrue(
            "keyed by the title's id and its own media type, which is the " +
                "type-scoped key space the verdict cache is kept in",
            byw.contains("key = { pick -> pick.tmdbId to pick.type }")
        )
        val blend = byw.indexOf("buildRecommendationBlend(")
        val gate = byw.indexOf("repo.filterByHomeAvailability(")
        assertTrue("the blend is built", blend >= 0)
        assertTrue(
            "and the gate runs AFTER it, so the row's own watched/taste/kids " +
                "rules are untouched and only the availability filter can remove " +
                "a pick",
            gate > blend
        )
        assertTrue(
            "the watched rule is the surface's own: a completed title is still " +
                "DROPPED by the blend",
            byw.contains("watchedMode = BlendWatchedMode.DROP,")
        )
    }

    @Test
    fun `the switch is the pass's, not a second copy at the call site`() {
        val byw = normalized(stripComments(source(BYW)))
        assertFalse(
            "the BYW builder must not re-check the setting: two switches are two " +
                "rules that can drift, and the pass already answers the list " +
                "unchanged when the filter is off",
            byw.contains("isDigitalFilterEnabled()")
        )
        val repo = normalized(stripComments(source(REPO)))
        assertTrue(
            "the one switch is inside the pass",
            repo.contains("if (items.isEmpty() || !isDigitalFilterEnabled()) return items")
        )
        assertTrue(
            "and its verdict cache is keyed by the NORMALIZED type as well as the " +
                "id, so a movie and a series with the same TMDB id cannot answer " +
                "for each other and a Home rail's verdict is reused here",
            repo.contains("knownHomeAvailabilityVerdict(normalized, verdictId, today)") &&
                repo.contains("rememberHomeAvailabilityVerdict(normalized, verdictId, verdict)")
        )
        assertTrue(
            "the type is normalized by the one spelling rule the repository keys " +
                "its caches by, and a type it has no verdict for is kept",
            repo.contains("private fun availabilityType(raw: String?): String?") &&
                repo.contains("else -> null")
        )
    }

    @Test
    fun `the date rule is not re-implemented in the row`() {
        val byw = stripComments(source(BYW))
        assertFalse(
            "no second copy of the release-date rule: the row asks the pass",
            byw.contains("isAvailableAtHome") || byw.contains("isSeriesReleased")
        )
    }

    private fun source(relativePath: String): String =
        File(findMainSourceRoot(), relativePath).readText()

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    return candidate
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val BYW = "com/kennyb1201/kbstream/ui/player/BecauseYouWatched.kt"
        const val REPO = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
    }
}
