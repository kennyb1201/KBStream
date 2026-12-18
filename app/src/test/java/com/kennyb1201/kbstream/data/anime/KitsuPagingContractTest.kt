package com.kennyb1201.kbstream.data.anime

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kitsu paging happens BEFORE the status filter (spec 2026-11-29, audit G14).
 *
 * The audit gap: `readKitsu` walked two pages of 20 UNFILTERED rows and the
 * callers filtered afterwards, so a Kitsu library over 40 entries lost every
 * COMPLETED anime past position 40 from Upcoming/the calendar and every
 * IN_PROGRESS one from Continue Watching - while an AniList-only or Simkl-only
 * viewer kept theirs (the TRACKER-INDEPENDENCE principle). The twin
 * `AnimeLists.readKitsuGroups` cut Library anime lists at 40 the same way.
 *
 * [KitsuSliceRulesTest] covers the arithmetic; this covers what a JVM test
 * cannot run - the request, the two-phase read and the wiring - and the spec's
 * invariants: the 1s spacing and the 429 park stay, the AniList leg is untouched,
 * and the downstream `.take()` caps still bound the FILTERED result.
 */
class KitsuPagingContractTest {

    private val client by lazy { source(ANIME + "KitsuClient.kt") }
    private val legs by lazy { source(ANIME + "AnimeTrackerLegs.kt") }
    private val model by lazy { source(ANIME + "AnimeTrackerModel.kt") }
    private val lists by lazy { source(ANIME + "AnimeLists.kt") }
    private val rules by lazy { source(ANIME + "KitsuSliceRules.kt") }
    private val home by lazy { source(HOME + "HomeViewModel.kt") }
    private val upNext by lazy { source(HOME + "HomeUpNext.kt") }
    private val calendar by lazy { source(LIBRARY + "LibraryCalendarViewModel.kt") }

    // ── F1: the status filter rides the request ──────────────────────────

    @Test
    fun `the library request carries the status filter, server-side`() {
        assertTrue(
            "libraryEntries takes the Kitsu library-entries status filter",
            client.contains("status: String? = null") &&
                client.contains("&filter[status]=") &&
                client.contains("animeUrlEncode(it)")
        )
        assertTrue(
            "the filter is the caller's, so a read asks for one slice of the feed",
            legs.contains("KitsuClient.libraryEntries(") &&
                legs.contains("status = slice.wire") &&
                legs.contains("accessToken = authedToken")
        )
        assertTrue(
            "and the read never trusts it blindly: a row of another status is a FAILED read," +
                " not a truncated one served as complete",
            legs.contains("Kitsu ignored filter[status]=") &&
                legs.contains("entry.status != expected") &&
                legs.contains("AnimeTrackerRead.Failed(")
        )
        assertTrue(
            "the slices are the server vocabulary and the status each must return",
            rules.contains("COMPLETED(\"completed\", AnimeTrackerStatus.COMPLETED)") &&
                rules.contains("CURRENT(\"current\", AnimeTrackerStatus.IN_PROGRESS)") &&
                rules.contains("ALL(null, null)")
        )
    }

    // ── F2: a bounded walk, with the bound named ─────────────────────────

    @Test
    fun `each filtered slice is paged to exhaustion within a named budget`() {
        assertTrue(
            "the budget is the parameter, and it replaces the two-page constant",
            legs.contains("maxPages: Int = KitsuSliceRules.FAST_MAX_PAGES") &&
                !legs.contains("KITSU_MAX_PAGES")
        )
        assertTrue(
            "the walk stops on a short page, on the server's filtered count, or on the budget -" +
                " never on an unstated cut",
            legs.contains("KitsuSliceRules.isComplete(") &&
                legs.contains("while (page < maxPages.coerceAtLeast(1))") &&
                legs.contains("if (complete) break")
        )
        assertTrue(
            "no status filter is applied in code after the read: the leg reads the slice it wants",
            legs.contains("slice: KitsuSlice = KitsuSlice.ALL")
        )
        assertFalse(
            "the old constant must not survive anywhere as a bound",
            rules.contains("KITSU_MAX_PAGES") || lists.contains("KITSU_MAX_PAGES")
        )
    }

    @Test
    fun `the budget is named in the rules, and the completion budget reaches past 40`() {
        assertTrue(
            "two named budgets: the paint and the completion",
            rules.contains("const val FAST_MAX_PAGES = 2") &&
                rules.contains("const val COMPLETE_MAX_PAGES = 10")
        )
        assertTrue(
            "the completion budget is 10 pages of PAGE_LIMIT, i.e. 200 entries of one status",
            rules.contains("KitsuClient.PAGE_LIMIT") && rules.contains("200")
        )
        assertTrue(
            "and the spacing/park that made the old cap necessary are untouched",
            client.contains("const val PAGE_LIMIT = 20") &&
                client.contains("awaitSlot()") &&
                client.contains("kitsuReadPark.parkedForMs()")
        )
    }

    // ── F3: fast paint, completed in the background ──────────────────────

    @Test
    fun `the answer says whether it is the whole slice`() {
        assertTrue(
            "Ok carries completeness, defaulting true for every leg that answers in one response",
            model.contains("val complete: Boolean = true") &&
                model.contains("data class Ok(")
        )
        assertTrue(
            "and the anime next-up result carries it too, so the caller can republish",
            upNext.contains("val complete: Boolean = true") &&
                home.contains("AnimeNextUpResult.Success(items, complete = answered.complete)")
        )
        assertTrue(
            "the COMPLETION answer is remembered briefly, so the republish does not re-crawl -" +
                " and only that one, so a fast read is always fresh",
            legs.contains("rememberKitsuSlice(") && legs.contains("cachedKitsuSlice(") &&
                legs.contains("maxPages > KitsuSliceRules.FAST_MAX_PAGES") &&
                legs.contains("KITSU_SLICE_TTL_MS")
        )
    }

    @Test
    fun `Continue Watching reads CURRENT, paints fast, then completes off the path`() {
        assertTrue(
            "the CW leg asks for the status its cards filter for",
            home.contains("AnimeTrackerLegs.readKitsu(") &&
                home.contains("KitsuSlice.CURRENT")
        )
        assertTrue(
            "the completion pass runs only for a truncated read, and only once per window",
            home.contains("!result.complete") &&
                home.contains("AnimeTrackerLegs.claimKitsuCompletion(") &&
                home.contains("KitsuSliceRules.COMPLETE_MAX_PAGES")
        )
        assertTrue(
            "and it republishes the leg's own slot, so one feed cannot erase another",
            // The fast success, the NotConfigured clear, and the completion's
            // own arrival - three publishes into the one KITSU slot.
            //
            // Five mentions of the slot, not three, since 2026-12-14: a failed
            // fast read and a failed completion each NAME the slot in a
            // noteNotAnswered, so a paste can tell "still waiting" from "did
            // not answer" (the 19:55 paste had no line either way).
            occurrences(home, "TrackerFeed.KITSU") == 10 &&
                home.contains("arrivals.arrive(TrackerFeed.KITSU, result.items)") &&
                home.contains("arrivals.arrive(TrackerFeed.KITSU, emptyList())") &&
                // the completion's own publish, which wraps onto its own lines
                home.contains("completed.items") &&
                occurrences(home, "arrivals.noteNotAnswered(") >= 2
        )
        assertTrue(
            "a failed pass leaves the fast-path cards standing",
            home.contains("preserving the fast-path cards")
        )
        assertTrue(
            "the fast pages still paint: the arrival is not gated on the completion",
            home.indexOf("arrivals.arrive(TrackerFeed.KITSU, result.items)") <
                home.indexOf("claimKitsuCompletion(")
        )
    }

    @Test
    fun `Upcoming reads COMPLETED and republishes when the completion lands`() {
        assertTrue(
            "the caught-up leg asks for the status the rule filters for",
            home.contains("KitsuSlice.COMPLETED")
        )
        assertTrue(
            "the truncated slice triggers the one background pass",
            home.contains("source == \"kitsu\" && !read.complete") &&
                home.contains("requestKitsuCaughtUpCompletion()")
        )
        assertTrue(
            "the pass reads the completion budget, and a failure republishes nothing",
            home.contains("requestKitsuCaughtUpCompletion") &&
                home.contains("fast-path candidates stand")
        )
        assertTrue(
            "it republishes by rebuilding Upcoming - cheap, since the slice is cached",
            home.contains("_refreshTrigger.value += 1")
        )
        assertTrue(
            "the caught-up rule is untouched: COMPLETED with progress, then the max cap",
            source(HOME + "AnimeTrackerRail.kt").contains("AnimeTrackerStatus.COMPLETED") &&
                home.contains("AnimeTrackerRail.caughtUpCandidates(") &&
                home.contains("max = MAX_ANIME_CAUGHT_UP_CANDIDATES")
        )
    }

    @Test
    fun `the calendar carries the same slices, completed`() {
        assertTrue(
            "the calendar's caught-up/anime legs read the statuses they filter for, at the" +
                " completion budget (they run off the Home critical path)",
            calendar.contains("KitsuSlice.COMPLETED") &&
                calendar.contains("KitsuSlice.CURRENT") &&
                calendar.contains("KitsuSlice.ALL") &&
                calendar.contains("KitsuSliceRules.COMPLETE_MAX_PAGES")
        )
        assertTrue(
            "the tint leg reads every status, since progress is what it needs",
            calendar.contains("animeWatchedPairs") &&
                calendar.contains("KitsuSlice.ALL")
        )
    }

    // ── F4: the Library lists twin ───────────────────────────────────────

    @Test
    fun `Library Kitsu groups are not cut at 40 either`() {
        assertTrue(
            "the group read pages within the completion budget, not the old two pages",
            lists.contains("for (page in 0 until KitsuSliceRules.COMPLETE_MAX_PAGES)") &&
                lists.contains("KitsuSliceRules.isComplete(") &&
                lists.contains("if (complete) break")
        )
        assertTrue(
            "it stays unfiltered on purpose: all five buckets, and any status Kitsu adds later",
            lists.contains("KitsuClient.libraryEntries(") &&
                lists.contains("offset = offset") &&
                rules.contains("no filter: the Library list groups by the entry's own five")
        )
    }

    // ── invariants ───────────────────────────────────────────────────────

    @Test
    fun `the downstream caps and the other legs are untouched`() {
        assertTrue(
            "the rail still bounds what it SHOWS, after the filter",
            home.contains("AnimeTrackerStatus.IN_PROGRESS && entry.progress > 0") &&
                home.contains("max = MAX_ANIME_CAUGHT_UP_CANDIDATES") &&
                home.contains("max = MAX_ANIME_IN_PROGRESS_CANDIDATES")
        )
        assertFalse(
            "the AniList leg reads one response and must not learn about Kitsu slices",
            legs.substringAfter("suspend fun readAniList(")
                .substringBefore("return AnimeTrackerRead.Ok(entries)")
                .contains("KitsuSlice")
        )
        assertTrue(
            "and no new tracker requirement came with it: Kitsu is still read-only and optional",
            !legs.contains("requireKitsu") &&
                !legs.contains("KitsuSlice.REQUIRED") &&
                legs.contains("AnimeTrackerRead.NotConfigured")
        )
    }

    @Test
    fun `the read is still a read - no token, no write`() {
        assertTrue(
            "the leg is the read-only username leg it always was",
            client.contains(".get()") &&
                !client.contains(".post(") &&
                !client.contains(".put(") &&
                !legs.contains(".post(")
        )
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

    private companion object {
        const val ANIME = "app/src/main/java/com/kennyb1201/kbstream/data/anime/"
        const val HOME = "app/src/main/java/com/kennyb1201/kbstream/ui/home/"
        const val LIBRARY = "app/src/main/java/com/kennyb1201/kbstream/ui/library/"

        /**
         * Reads [path] from the repository root, wherever Gradle runs the test:
         * the module's working directory is `app/`, so a bare relative path
         * resolved against it and every read here threw FileNotFoundException.
         */
        fun source(path: String): String {
            var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
            while (dir != null) {
                val candidate = File(dir, path)
                if (candidate.isFile) return candidate.readText()
                dir = dir.parentFile
            }
            throw AssertionError("source missing: $path")
        }
    }
}
