package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The calendar's watched union carries the anime legs (spec 2026-11-29, audit
 * G12 F1/F2/F3).
 *
 * The audit finding these pin: `mergeWatched` merged five sources - local rows,
 * Simkl, MDBList, Trakt, BingeCat - and no anime leg. The anime SHOWS were on
 * screen (the caught-up and in-progress legs put them in the priority set), but
 * no episode of them ever tinted, so an AniList/Kitsu/MAL-only viewer had a
 * calendar in which nothing they had watched on that service looked watched.
 *
 * A `mergeWatched` with five reads again - or an anime read inside the per-show
 * loop - is the defect returning, which is what this test is for.
 */
class CalendarAnimeWatchedTintContractTest {

    private companion object {
        const val CALENDAR =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt"
        const val RAIL = "com/kennyb1201/kbstream/ui/home/AnimeTrackerRail.kt"
        const val RULES = "com/kennyb1201/kbstream/data/anime/AnimeTintRules.kt"
    }

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    private fun region(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("marker missing: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        assertTrue("marker missing after $start: $end", to >= 0)
        return text.substring(from, to)
    }

    private val calendar: String by lazy { source(CALENDAR) }

    private val merge: String by lazy {
        region(calendar, "private suspend fun mergeWatched(", "private suspend fun keysFor(")
    }

    private val anime: String by lazy {
        region(
            calendar,
            "private suspend fun loadCalendarAnimeReads(",
            "private val _uiState"
        )
    }

    @Test
    fun `the watched union reads the anime leg once, outside the per-show loop`() {
        assertEquals(
            "one anime read per pass, never one per show",
            1,
            occurrences(merge, "animeWatchedPairs()")
        )
        assertTrue(
            "the leg is read BEFORE the per-show loop, not inside it",
            merge.indexOf("animeWatchedPairs()") < merge.indexOf("for (showId in showIds)")
        )
        assertTrue(
            "and the loop consumes its answer",
            merge.contains("anime[showId.lowercase()]")
        )
    }

    @Test
    fun `all three anime legs are read, once each, at the impl level`() {
        assertTrue(anime.contains("AnimeTrackerLegs.readAniList("))
        assertTrue(anime.contains("AnimeTrackerLegs.readKitsu("))
        assertTrue(anime.contains("MalLegs.readMyList("))

        assertEquals(1, occurrences(anime, "readAniList("))
        assertEquals(1, occurrences(anime, "readKitsu("))
        assertEquals(1, occurrences(anime, "readMyList("))
    }

    @Test
    fun `every watched status tints, not just COMPLETED`() {
        assertTrue(
            "the tint filter is the progress rule, not the caught-up status gate",
            anime.contains("AnimeTintRules.watchedEntries(")
        )
        assertFalse(
            "a COMPLETED filter here would leave every IN_PROGRESS anime untinted",
            anime.contains("AnimeTrackerStatus.COMPLETED")
        )
        assertTrue(
            "the rule itself is progress-only - no status comparison anywhere in it",
            source(RULES).contains("entry.progress > 0") &&
                !source(RULES).contains("status ==") &&
                !source(RULES).contains("entry.status")
        )
    }

    @Test
    fun `the pairs come from the shared exact title join and season walk`() {
        assertTrue(
            "the same join the rails use - one TMDB identity, never a second matcher",
            anime.contains("AnimeTrackerRail.parentIdFor(")
        )
        assertTrue(
            "and the same absolute-progress season walk",
            anime.contains("AnimeTrackerRail.watchedPairs(")
        )
        assertTrue(
            "no exact TMDB match contributes nothing",
            anime.contains("?: return@withPermit null")
        )
    }

    @Test
    fun `each anime leg fails soft, like the other five`() {
        assertTrue(
            "only an Ok read contributes",
            anime.contains("as? AnimeTrackerRead.Ok")
        )
        assertTrue(
            "a failed read is logged and contributes nothing",
            anime.contains("CancellationException") && anime.contains("Log.w(")
        )
        assertTrue(
            "an empty leg set returns before any join",
            anime.contains("if (entries.isEmpty()) return emptyMap()")
        )
    }

    @Test
    fun `the in-progress show list reads MAL too`() {
        val inProgress = region(
            calendar,
            "private suspend fun animeInProgressCandidates(",
            "private suspend fun animeWatchedPairs("
        )
        assertTrue(
            "F3 (2026-11-30): a MAL watching show is airing, so the month carries its " +
                "next episode - the list reads the same account-gated read Home folds",
            inProgress.contains("\"anilist\" to suspend {") &&
                inProgress.contains("\"kitsu\" to suspend {") &&
                inProgress.contains("\"mal\" to suspend {") &&
                inProgress.contains("MalLegs.readMyList(getApplication())")
        )
        assertTrue(
            "read once, and every leg's entries go through the same generic fold",
            occurrences(inProgress, "readMyList(") == 1 &&
                inProgress.contains("source = source,")
        )
        assertFalse(
            "and no source is filtered out of the priority list any more",
            inProgress.contains("source != \"mal\"") || inProgress.contains("source == \"mal\"")
        )
    }

    @Test
    fun `the show set and the calendar's other rules are untouched`() {
        val caughtUp = region(calendar, "private suspend fun animeCaughtUpCandidates(", "private suspend fun animeInProgressCandidates(")
        assertFalse(
            "the show-set path keeps its COMPLETED-only caught-up candidates",
            caughtUp.contains("AnimeTintRules")
        )
        assertTrue(
            "the union's own doc names the sixth leg, so the next reader sees it",
            merge.contains("anime")
        )
        assertTrue(
            "the calendar still never writes local history",
            !calendar.contains("WatchedStatusRepository")
        )
        assertTrue(
            "the rail's caught-up filter is still the COMPLETED one",
            source(RAIL).contains("entry.status == AnimeTrackerStatus.COMPLETED && entry.progress > 0")
        )
    }
}
