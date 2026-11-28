package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which dates the two at-home decisions are allowed to use.
 *
 * Both used to flatten EVERY country in TMDB's `release_dates` payload, and both
 * counted release type 6 (a television broadcast premiere) as a home release.
 * Two field shapes came out of that, in opposite directions (spec 2026-11-28):
 *
 *  - a title with no US digital or physical release but a past TV airing
 *    anywhere, or a digital release in some other country, read `available` and
 *    stayed on rails the filter exists to hide - including Latest Digital
 *    Releases - and its tag read "On Digital";
 *  - a title with a past US digital date could be decided from a foreign date
 *    instead, which is the same root cause pointing the other way.
 *
 * The rows below are the contract: a US block, when the payload has one, is the
 * only thing consulted; type 6 is never a home release; a payload with no US
 * block keeps the old all-countries behaviour (the data-gap tail). `today` is
 * the device's date for the tag (it has no clock parameter), so every fixture
 * date is expressed relative to it.
 */
class HomeAvailabilityScopeTest {

    private val today: LocalDate = LocalDate.now()

    private data class Release(val country: String, val type: Int, val date: LocalDate)

    private fun movie(status: String? = null, vararg releases: Release): TmdbDetail =
        TmdbDetail(
            id = 1,
            title = "Fixture",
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

    private fun daysAgo(days: Long): LocalDate = today.minusDays(days)

    // ── 1: the US digital date alone decides, and the tag follows it ───────

    @Test
    fun `a fresh US digital release is available and tagged On Digital`() {
        val detail = movie("Released", Release("US", 4, daysAgo(10)))
        assertEquals(true, detail.isAvailableAtHome(today))
        assertEquals("On Digital", detail.movieStatusTag())
    }

    @Test
    fun `an older US digital release is available and reads Streaming`() {
        val detail = movie("Released", Release("US", 4, daysAgo(120)))
        assertEquals(true, detail.isAvailableAtHome(today))
        assertEquals("Streaming", detail.movieStatusTag())
    }

    @Test
    fun `a US digital release landing today reads On Digital Today`() {
        val detail = movie("Released", Release("US", 4, today))
        assertEquals(true, detail.isAvailableAtHome(today))
        assertEquals("On Digital Today", detail.movieStatusTag())
    }

    // ── 2/3/4: the KEEP error, both halves of it ───────────────────────────

    @Test
    fun `a foreign digital release does not answer for the US`() {
        // The payload HAS a US block (a wide theatrical run ten days ago), so
        // the German date is not the US answer - it used to be read as one.
        val detail = movie(
            "Released",
            Release("US", 3, daysAgo(10)),
            Release("DE", 4, daysAgo(60))
        )
        assertEquals(false, detail.isAvailableAtHome(today))
        assertEquals("In Theaters", detail.movieStatusTag())
    }

    @Test
    fun `a foreign television airing is not a home release`() {
        val detail = movie(
            "Released",
            Release("US", 3, daysAgo(10)),
            Release("JP", 6, daysAgo(5))
        )
        assertEquals(false, detail.isAvailableAtHome(today))
        assertEquals("In Theaters", detail.movieStatusTag())
    }

    @Test
    fun `a US television airing is not a home release either`() {
        val detail = movie(
            "Released",
            Release("US", 6, daysAgo(5)),
            Release("US", 3, daysAgo(10))
        )
        assertEquals(false, detail.isAvailableAtHome(today))
        assertEquals("In Theaters", detail.movieStatusTag())
    }

    // ── 5/6: no US block keeps the old fallback, and still drops type 6 ────

    @Test
    fun `without a US block a foreign digital release still counts`() {
        val detail = movie("Released", Release("DE", 4, daysAgo(30)))
        assertEquals(true, detail.isAvailableAtHome(today))
        assertEquals("Streaming", detail.movieStatusTag())
    }

    @Test
    fun `without a US block a foreign television airing is still not availability`() {
        // Nothing but a past TV airing: after type 6 is dropped the payload
        // carries no home information at all, so the answer is UNKNOWN (null,
        // which callers keep) rather than a positive "not available". The
        // filter may only hide what it can prove.
        val detail = movie(null, Release("DE", 6, daysAgo(5)))
        assertNull(detail.isAvailableAtHome(today))
    }

    // ── 7: a foreign date can no longer hide a US home release ─────────────

    @Test
    fun `a recent foreign theatrical run does not hide a US digital release`() {
        val detail = movie(
            "Released",
            Release("US", 4, daysAgo(10)),
            Release("JP", 3, daysAgo(3))
        )
        assertEquals(true, detail.isAvailableAtHome(today))
        assertEquals("On Digital", detail.movieStatusTag())
    }

    // ── 8: physical is still a home release ────────────────────────────────

    @Test
    fun `a past US physical release is availability, and keeps On Physical`() {
        val detail = movie("Released", Release("US", 5, daysAgo(30)))
        assertEquals(true, detail.isAvailableAtHome(today))
        assertEquals("On Physical", detail.movieStatusTag())
    }

    // ── 9/10: the future, which is still not availability ──────────────────

    @Test
    fun `a future foreign television airing alone is unknown, not unavailable`() {
        val detail = movie(null, Release("DE", 6, today.plusDays(20)))
        assertNull(detail.isAvailableAtHome(today))
        // Not this fix's business, but pinned so it is not read as a new tag:
        // the tag still falls back to bestReleaseDate(), television or not.
        assertEquals("Coming Soon", detail.movieStatusTag())
    }

    @Test
    fun `a future US digital date is Coming Soon and not available`() {
        val detail = movie("Released", Release("US", 4, today.plusDays(20)))
        assertEquals(false, detail.isAvailableAtHome(today))
        assertEquals("Coming Soon", detail.movieStatusTag())
    }

    // ── 12: digital still outranks a recent theatrical run ─────────────────

    @Test
    fun `a US digital release outranks a US theatrical run still open`() {
        val detail = movie(
            "Released",
            Release("US", 4, daysAgo(12)),
            Release("US", 3, daysAgo(30))
        )
        assertEquals(true, detail.isAvailableAtHome(today))
        assertEquals("On Digital", detail.movieStatusTag())
    }

    // ── the rule itself, so a refactor cannot grow a second copy ───────────

    @Test
    fun `both decisions read the one scoped helper, and type 6 is dropped in it`() {
        val source = source("com/kennyb1201/kbstream/data/tmdb/TmdbModels.kt")
        val available = source.substringAfter("fun TmdbDetail.isAvailableAtHome(")
            .substringBefore("private data class MovieReleaseDateRef")
        val tag = source.substringAfter("fun TmdbDetail.movieStatusTag()")
            .substringBefore("fun TmdbDetail.isAvailableAtHome(")

        assertFalse(
            "the availability decision must not flatten the payload itself",
            available.contains("releaseDates?.results")
        )
        assertFalse(
            "nor the tag",
            tag.contains("releaseDates?.results")
        )
        assertEquals(
            "one scoped read each",
            1,
            available.windowOccurrences("scopedReleaseDates()")
        )
        assertEquals(1, tag.windowOccurrences("scopedReleaseDates()"))
        assertEquals(
            "type 6 is removed where the scoping happens, not at a check",
            1,
            source.windowOccurrences("entry.type == RELEASE_TYPE_TV")
        )
        assertFalse(
            "and no check may still name it",
            available.contains("it.type == 6") || tag.contains("it.type == 6")
        )
    }

    private fun String.windowOccurrences(needle: String): Int =
        (length - replace(needle, "").length) / needle.length

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found walking up from ${System.getProperty("user.dir")}")
    }
}
