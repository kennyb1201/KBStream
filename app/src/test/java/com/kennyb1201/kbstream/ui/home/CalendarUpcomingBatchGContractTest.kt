package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch G — Calendar / Upcoming performance and diagnostics wiring. */
class CalendarUpcomingBatchGContractTest {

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
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `calendar caps before resolving and bounds its session details`() {
        val vm = source(CALENDAR_VM)
        val fold = vm.substringAfter("private suspend fun foldCalendarSpellings(")
            .substringBefore("/** One bounded detail lookup per spelling")
        assertTrue(
            "the pre-cap must run before the detail lookup",
            fold.indexOf("calendarCandidates(") in 0 until
                fold.indexOf("resolveCalendarTwinKeys(selected")
        )
        assertTrue(
            "only the selected set is resolved",
            fold.contains("resolveCalendarTwinKeys(selected, semaphore, generation)")
        )
        assertTrue(
            "the session detail map is bounded",
            vm.contains("MAX_DETAIL_ENTRIES = 1024") &&
                vm.contains("private fun cacheDetail(") &&
                vm.contains("while (details.size > MAX_DETAIL_ENTRIES)")
        )
        assertTrue(
            "calendar diagnostics report candidates, resolved and capped",
            vm.contains("candidates=\$calendarCandidatesCount resolved=\$calendarResolvedCount") &&
                vm.contains("capped=\$calendarCappedCount")
        )
    }

    @Test
    fun `calendar anime reads happen once inside the bounded leg`() {
        val vm = source(CALENDAR_VM)
        val reads = vm.substringAfter("val reads = coroutineScope {")
            .substringBefore("val historyRows = reads.history")
        assertTrue(reads.contains("calendarLeg(\"anime shows\", legs)"))
        assertTrue(reads.contains("loadCalendarAnimeReads(legs)"))
        assertFalse(
            "the old sequential anime candidate functions no longer read the service",
            vm.substringAfter("private suspend fun animeInProgressCandidates(")
                .substringBefore("private suspend fun loadCalendarAnimeReads(")
                .contains("readAniList(")
        )
        val loader = vm.substringAfter("private suspend fun loadCalendarAnimeReads(")
            .substringBefore("private suspend fun animeWatchedPairs(")
        assertTrue(loader.contains("AnimeTrackerLegs.readAniList("))
        assertTrue(loader.contains("AnimeTrackerLegs.readKitsu("))
        assertTrue(loader.contains("MalLegs.readMyList(getApplication())"))
        assertTrue(
            "the show-set build's reads are reused by the watched tint",
            vm.contains("calendarAnimeReads") &&
                vm.contains("calendarAnimeGeneration == calendarGeneration")
        )
    }

    @Test
    fun `upcoming Simkl leg is bounded and caps only dated candidates`() {
        val vm = source(HOME_VM)
        val leg = vm.substringAfter("private suspend fun loadCaughtUpUpcomingItems()")
            .substringBefore("private suspend fun loadLocalCaughtUpUpcomingItems()")
        assertTrue(leg.contains("Semaphore(SIMKL_CAUGHT_UP_CONCURRENCY)"))
        assertTrue(leg.contains("simklPermits.withPermit"))
        assertTrue(leg.contains("upcomingCardHasDatedNextEpisode(card, today)"))
        assertTrue(leg.contains("dated++"))
        assertFalse(
            "the raw cap must not be taken before cards are built",
            leg.contains("candidates\n                    .take(")
        )
    }

    @Test
    fun `cold-open local reads run together and title backfill runs in parallel`() {
        val vm = source(HOME_VM)
        val local = vm.substringAfter("private suspend fun loadLocalCaughtUpCandidates()")
            .substringBefore("// F2b/F3a: the union")
        assertTrue(local.contains("val rowsDeferred = async"))
        assertTrue(local.contains("val mdbDeferred = async"))
        assertTrue(local.contains("val traktDeferred = async"))
        assertTrue(local.indexOf("val bingecatDeferred = async") in 0 until local.indexOf("rowsDeferred.await()"))
        assertTrue(
            "local/MDBList/Trakt/BingeCat caps are spent on dated cards, not raw candidates",
            local.contains("max = Int.MAX_VALUE") &&
                vm.contains("upcomingLegCapForSource(") &&
                vm.contains("datedBySource[source]")
        )
        val builder = vm.substringAfter("private suspend fun buildUpcomingSchedule(")
            .substringBefore("private fun upcomingCardHasDatedNextEpisode(")
        assertTrue(builder.contains("val titleSeeds = rows.mapNotNull"))
        assertTrue(builder.contains("TITLE_BACKFILL_CONCURRENCY"))
        assertTrue(builder.contains("fallbackUpcomingEpisodeTitle("))
        assertTrue(
            "Upcoming diagnostics report candidates, resolved and capped",
            vm.contains("candidates=\${stats.candidates} resolved=\${stats.resolved}") &&
                vm.contains("capped=\${stats.capped}")
        )
    }

    private companion object {
        const val CALENDAR_VM =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt"
        const val HOME_VM = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
    }
}
