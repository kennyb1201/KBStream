package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C of the fourth-round spec (P1, spec 2026-12-18): CW season walk
 * volume and concurrent tracker legs.
 */
class BatchCFourthRoundContractTest {

    private val root: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(root, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `fully watched seasons skip using positive evidence only`() {
        val plan = cwSeasonSkipPlan(
            seasons = (1..4).toList(),
            episodeCountBySeason = mapOf(1 to 10, 2 to 8, 3 to 12, 4 to 6),
            watchedEpisodesBySeason = mapOf(
                1 to (1..10).toSet(),
                2 to (1..7).toSet(),
                3 to (1..12).toSet()
            ),
            watchedStateUnknown = false
        )
        assertEquals(listOf(2, 4), plan.fetch)
        assertEquals(CwSeasonSkipReason.FULLY_WATCHED, plan.skipped[1])
        assertEquals(CwSeasonSkipReason.FULLY_WATCHED, plan.skipped[3])
        assertEquals(mapOf(1 to 10, 3 to 12), plan.fullyWatchedCounts)
    }

    @Test
    fun `unknown state and missing counts always fetch`() {
        val unknown = cwSeasonSkipPlan(
            seasons = listOf(1, 2),
            episodeCountBySeason = mapOf(1 to 10, 2 to 10),
            watchedEpisodesBySeason = mapOf(1 to (1..10).toSet(), 2 to (1..10).toSet()),
            watchedStateUnknown = true
        )
        assertEquals(listOf(1, 2), unknown.fetch)
        assertTrue(unknown.skipped.isEmpty())

        val missingCount = cwSeasonSkipPlan(
            seasons = listOf(1),
            episodeCountBySeason = mapOf(1 to null),
            watchedEpisodesBySeason = mapOf(1 to (1..10).toSet()),
            watchedStateUnknown = false
        )
        assertEquals(listOf(1), missingCount.fetch)
    }

    @Test
    fun `unmark makes the season fetch eligible again`() {
        val before = cwSeasonSkipPlan(
            seasons = listOf(1, 2),
            episodeCountBySeason = mapOf(1 to 10, 2 to 10),
            watchedEpisodesBySeason = mapOf(
                1 to (1..10).toSet(),
                2 to (1..10).toSet()
            ),
            watchedStateUnknown = false
        )
        assertEquals(emptyList<Int>(), before.fetch)

        val afterUnmark = cwSeasonSkipPlan(
            seasons = listOf(1, 2),
            episodeCountBySeason = mapOf(1 to 10, 2 to 10),
            watchedEpisodesBySeason = mapOf(
                1 to (1..9).toSet(),
                2 to (1..10).toSet()
            ),
            watchedStateUnknown = false
        )
        assertEquals(listOf(1), afterUnmark.fetch)
        assertTrue(afterUnmark.skipped.containsKey(2))
        assertFalse(afterUnmark.skipped.containsKey(1))
    }

    @Test
    fun `segment bundle marking both segments counts as complete`() {
        // PAW-style season: 47 segments, every segment marked watched.
        val plan = cwSeasonSkipPlan(
            seasons = listOf(1),
            episodeCountBySeason = mapOf(1 to 47),
            watchedEpisodesBySeason = mapOf(1 to (1..47).toSet()),
            watchedStateUnknown = false
        )
        assertEquals(emptyList<Int>(), plan.fetch)

        // A half-hour bundle that marked only one segment must not read done.
        val partial = cwSeasonSkipPlan(
            seasons = listOf(1),
            episodeCountBySeason = mapOf(1 to 47),
            watchedEpisodesBySeason = mapOf(1 to (1..46).toSet()),
            watchedStateUnknown = false
        )
        assertEquals(listOf(1), partial.fetch)
    }

    @Test
    fun `ending complete labels every skipped season and unaired seasons are never invented`() {
        val ended = cwSeasonSkipPlan(
            seasons = listOf(1, 2),
            episodeCountBySeason = mapOf(1 to 10, 2 to 8),
            watchedEpisodesBySeason = mapOf(
                1 to (1..10).toSet(),
                2 to (1..8).toSet()
            ),
            watchedStateUnknown = false,
            seriesEnded = true
        )
        assertEquals(emptyList<Int>(), ended.fetch)
        assertEquals(CwSeasonSkipReason.ENDED_COMPLETE, ended.skipped[1])

        val unaired = cwSeasonSkipPlan(
            seasons = listOf(1, 2),
            episodeCountBySeason = mapOf(1 to 10, 2 to 0),
            watchedEpisodesBySeason = mapOf(1 to (1..10).toSet()),
            watchedStateUnknown = false
        )
        assertEquals(listOf(2), unaired.fetch)
    }

    @Test
    fun `tracker legs launch beside the local walk and publishes are gated`() {
        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val arrivals = source("com/kennyb1201/kbstream/ui/home/ContinueWatchingArrivals.kt")
        assertTrue(vm.contains("runTrackerUpNextLegs(arrivals, passProfileId, requestVersion)"))
        assertTrue(vm.contains("awaitSuppressionReady = { localSuppressionReady.await() }"))
        assertTrue(vm.contains("localSuppressionReady.complete(Unit)"))
        assertTrue(arrivals.contains("awaitSuppressionReady()"))
        assertTrue(vm.contains("home.cwTrackerLegLeadMs"))
        assertTrue(vm.contains("home.cwSeasonFetched"))
        assertTrue(vm.contains("home.cwSeasonSkipped.\$reason"))
        assertTrue(vm.contains("home.cwShowHeld"))
    }

    @Test
    fun `season walk skips only positive evidence and reuses the walked map`() {
        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        assertTrue(vm.contains("cwSeasonSkipPlan("))
        assertTrue(vm.contains("watchedStateUnknown = watchedStateIsIncomplete"))
        assertTrue(vm.contains("skippedSeasonReasons.containsKey(futureSeason)"))
        assertTrue(vm.contains("skippedFullyWatchedSeasons.containsKey(season)"))
        assertTrue(vm.contains("seasonEpisodesBySeason[season]?.takeIf { it.isNotEmpty() }"))
        assertTrue(vm.contains("skippedFullyWatchedSeasons"))
    }
}
