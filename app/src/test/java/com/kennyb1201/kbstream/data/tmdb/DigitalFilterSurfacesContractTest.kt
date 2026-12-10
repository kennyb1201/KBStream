package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Settings digital-release switch reaches every surface that lists a
 * catalog or a TMDB row, not just Home's rails.
 *
 * Reported: an upcoming family movie ("Forgotten Island") showed on Home's kids
 * rails, and the same class of title could still appear in a KB folder or in
 * add-on search, because only some call sites ran the filter. The pieces are
 * silent when dropped - a loader that stops calling the filter still compiles
 * and still renders, it just shows a title with no home release - so this reads
 * the sources the way BrowseCatalogPublishContractTest does.
 */
class DigitalFilterSurfacesContractTest {

    private companion object {
        const val TMDB_REPOSITORY = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
        const val KB_CONTENT_LOADER = "com/kennyb1201/kbstream/data/kb/KBContentLoader.kt"
        const val HOME_VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val SEARCH_VIEW_MODEL = "com/kennyb1201/kbstream/ui/search/SearchViewModel.kt"

        const val SHARED_FILTER = "filterByHomeAvailabilityById("
        const val SWITCH = "isDigitalFilterEnabled()"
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

    /**
     * The rules themselves are not duplicated per surface (spec 2026-11-28,
     * F4). `isAvailableAtHome()` is where the US-first scoping and the
     * type-6 exclusion now live, so a surface that re-derived availability
     * from the payload would keep the old foreign-TV answer while Home showed
     * the fixed one - on KB folders, add-on search and the guest rails, with
     * nothing failing.
     */
    @Test
    fun `every surface decides through the one availability rule`() {
        val repository = source(TMDB_REPOSITORY)
        val shared = repository
            .substringAfter("suspend fun <T> filterByHomeAvailabilityById(")
            .substringBefore("private suspend fun knownHomeAvailabilityVerdict(")
        assertTrue(
            "the shared filter must ASK the title, not read its payload",
            shared.contains("isAvailableAtHome(today)")
        )
        assertFalse(
            "a second copy of the date rules here would keep the old " +
                "every-country, type-4/6 answer on the non-Home surfaces",
            shared.contains("releaseDates") || shared.contains("type == 6")
        )
        // Series are checked by the same shared filter (2026-12-07, F2). The
        // movie-only early return was the reason an unreleased show reached the
        // billboard, the KB folders and add-on search while the switch was on.
        assertTrue(
            "a series must be ASKED too, through its own verdict - a show has no " +
                "home release to be judged by",
            shared.contains("detail.isSeriesReleased(today)") &&
                shared.contains("isMovie -> detail.isAvailableAtHome(today)")
        )
        assertFalse(
            "and no surface may reintroduce the movie-only early return",
            shared.contains("if (!type(item).equals(\"movie\", ignoreCase = true)) {")
        )
        assertTrue(
            "the fetch asks for the item's OWN type: hard-coded \"movie\" was only " +
                "safe while series never reached it, and asking a show as a movie " +
                "answers a different question",
            shared.contains("type = normalized")
        )
    }

    @Test
    fun `the raw TMDB discover loader used by the kids rails and KB folders filters`() {
        val repository = source(TMDB_REPOSITORY)
        assertTrue(
            "discoverKB is the raw loader behind the kids Home rails and every " +
                "KB folder's TMDB discover source; it must apply the filter itself, " +
                "or those surfaces show un-released titles again",
            repository.contains("fun discoverKB(") &&
                repository.contains("filterByHomeAvailability")
        )
    }

    @Test
    fun `one shared implementation serves the non-Home surfaces`() {
        val repository = source(TMDB_REPOSITORY)
        assertTrue(
            "TmdbRepository must expose the id-keyed filter the other surfaces share",
            repository.contains("fun <T> filterByHomeAvailabilityById(")
        )
        assertTrue(
            "the shared filter must gate on the Settings switch itself, since its " +
                "callers are spread across the app",
            repository.contains(SWITCH)
        )
    }

    @Test
    fun `an answered verdict is remembered instead of derived twice`() {
        val repository = source(TMDB_REPOSITORY)

        val pass = repository
            .substringAfter("suspend fun <T> filterByHomeAvailabilityById(")
            .substringBefore("private fun rememberHomeAvailabilityVerdict(")

        val recall = pass.indexOf(
            "knownHomeAvailabilityVerdict(normalized, verdictId, today)"
        )
        // The stand-aside itself, whatever supplies it (2026-12-10, F3: a
        // callback, so Home routes it through the one walk gate).
        val yield = pass.indexOf("standAside?.invoke()")

        assertTrue(
            "the shared pass must answer a title it has already judged from the " +
                "session memo: the same show sits on several rows, and on 0.9.404 " +
                "that repetition was priced at `catalogFilter=11595ms` against " +
                "`detailSrc disk:845` - 845 reads of payloads the device had",
            recall >= 0
        )
        assertTrue(
            "a memo hit is not work, so it must be answered BEFORE the walk " +
                "yield sleeps - otherwise every remembered title still stalls a frame",
            yield > 0 && recall < yield
        )
        assertTrue(
            "only an ANSWER is remembered: a null is a read that failed, and filing " +
                "it as unavailable would hide a released title for the whole session",
            pass.contains("if (verdict != null) {") &&
                pass.contains("rememberHomeAvailabilityVerdict(normalized, resolvedId, verdict)")
        )
        assertTrue(
            "the memo alone dies with the process, which is why every rebuild re-read " +
                "the payloads (`detailSrc disk:962`): the recall must consult the day's " +
                "row as well",
            repository.contains("homeAvailabilityVerdicts[memoKey]?.let { return it }") &&
                repository.contains("HomeAvailabilityVerdict.decode(row, today.toEpochDay())") &&
                repository.contains("json = HomeAvailabilityVerdict.encode(")
        )
        assertTrue(
            "the memo is a memo: it is bounded so an endless scroll cannot grow it",
            repository.contains(
                "homeAvailabilityVerdicts.size >= HOME_AVAILABILITY_VERDICTS_MAX"
            )
        )
    }

    @Test
    fun `Home, the KB folders and add-on search all call the shared filter`() {
        assertTrue(
            "HomeViewModel must filter its rails through the shared helper",
            source(HOME_VIEW_MODEL).contains(SHARED_FILTER)
        )
        assertTrue(
            "a KB folder rail carries add-on and TMDB rows; the loader must filter them",
            source(KB_CONTENT_LOADER).contains(SHARED_FILTER)
        )
        assertTrue(
            "add-on search hits must be filtered like the TMDB search hits already are",
            source(SEARCH_VIEW_MODEL).contains(SHARED_FILTER)
        )
    }
}
