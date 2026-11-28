package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The persisted verdict row: what a Home build writes so the next one does not
 * re-derive 1,400 answers.
 *
 * Two clocks, one row. "Not available" is a statement about today - yesterday's
 * "not yet" is not an answer about today, and getting that wrong means showing a
 * title the filter exists to hide. "Available" is derived from a release date
 * already in the past; that cannot move back into the future, so it stays true
 * for the payload's own 30-day lifetime and saves every current-year title a
 * re-derive on the first launch of every day.
 */
class HomeAvailabilityVerdictTest {

    private val today = 20_700L

    @Test
    fun `a row decided today answers`() {
        assertEquals(true, HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(today, true), today))
        assertEquals(false, HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(today, false), today))
    }

    @Test
    fun `an available row is honoured inside the payload TTL`() {
        val oldest = today - HomeAvailabilityVerdict.AVAILABLE_MAX_AGE_DAYS
        assertEquals(
            "a digital date in the past cannot move back into the future",
            true,
            HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(oldest, true), today)
        )
        assertEquals(
            "yesterday's available answer is still an answer",
            true,
            HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(today - 1, true), today)
        )
        assertNull(
            "past the payload TTL the answer is re-derived, not trusted",
            HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(oldest - 1, true), today)
        )
    }

    @Test
    fun `a not-available row is strictly day-scoped`() {
        // Yesterday's "not available" is the one that would hide a title whose
        // window opened overnight.
        assertNull(
            HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(today - 1, false), today)
        )
    }

    @Test
    fun `a future row is unknown`() {
        assertNull(HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(today + 1, true), today))
        assertNull(HomeAvailabilityVerdict.decode(HomeAvailabilityVerdict.encode(today + 1, false), today))
    }

    @Test
    fun `a malformed row is unknown rather than a verdict`() {
        listOf(null, "", "  ", ":", "20700", "abc:1", "20700:", "20700:2", "20700:1:1")
            .forEach { row ->
                assertNull("row '$row' must not answer", HomeAvailabilityVerdict.decode(row, today))
            }
    }

    @Test
    fun `surrounding whitespace does not make a good row bad`() {
        assertEquals(true, HomeAvailabilityVerdict.decode(" 20700:1\n", today))
    }

    @Test
    fun `verdict rows live in their own namespace`() {
        val key = HomeAvailabilityVerdict.key("tt123")
        assertEquals("homeavail2:tt123", key)
        assertTrue(HomeAvailabilityVerdict.isVerdictKey(key))
        // The payload keys this cache also holds must not be mistaken for one.
        assertFalse(HomeAvailabilityVerdict.isVerdictKey("detail_en:tt123"))
        assertFalse(HomeAvailabilityVerdict.isVerdictKey("rail_en:tt123"))
    }

    /**
     * Case 11 (spec 2026-11-28, F3): the rows written before the release dates
     * were scoped US-first and before type 6 stopped counting are RETIRED, not
     * migrated.
     *
     * An "available" answer lives 30 days, so a row derived from a foreign TV
     * airing would keep that title on the rails the fix exists to clear for a
     * month. The namespace carries the rule's version: the reader asks for the
     * current key only, so the old row is unreachable by construction.
     */
    @Test
    fun `a row from the pre-fix namespace is never read`() {
        val id = "tmdb:1"
        assertEquals("homeavail2:$id", HomeAvailabilityVerdict.key(id))
        assertFalse(
            "the old key is not a verdict key any more, so nothing routes to it",
            HomeAvailabilityVerdict.isVerdictKey("homeavail:$id")
        )
        assertEquals(
            "the stale row itself still decodes - which is exactly why it must " +
                "not be read",
            true,
            HomeAvailabilityVerdict.decode("$today:1", today)
        )

        // Both halves of the cache go through key(), so a hardcoded old prefix
        // cannot slip back in and resurrect the rows.
        val repository = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        val reader = repository
            .substringAfter("private suspend fun knownHomeAvailabilityVerdict(")
            .substringBefore("private suspend fun rememberHomeAvailabilityVerdict(")
        val writer = repository
            .substringAfter("private suspend fun rememberHomeAvailabilityVerdict(")
            .substringBefore("private fun rememberVerdictInMemory(")
        assertTrue(
            "the reader resolves the current namespace",
            reader.contains("getByKey(HomeAvailabilityVerdict.key(key))")
        )
        assertTrue(
            "and so does the writer",
            writer.contains("key = HomeAvailabilityVerdict.key(key)")
        )
        assertFalse(
            "no caller may spell the prefix itself",
            repository.contains("\"homeavail:")
        )
    }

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
