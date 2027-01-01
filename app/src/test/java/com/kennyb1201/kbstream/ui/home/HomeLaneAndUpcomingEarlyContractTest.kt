package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three wirings the 6880 spec adds, where a pure test cannot reach them
 * (2026-12-11, F1/F3/F4).
 *
 * The rules are pinned in [HeroLaneTest], [FlavorMapRulesTest] and
 * [CwLoadBoundsContractTest]. What is left is the shape of the call sites: the
 * hero resolve holds the lane on every exit path, the bulk passes ask it, the
 * flavor map is loaded before the pass and written behind the walk, and
 * Upcoming publishes its carried cards BEFORE the local leg instead of after it.
 */
class HomeLaneAndUpcomingEarlyContractTest {

    private val home: String by lazy { source("ui/home/HomeViewModel.kt") }

    private fun slice(start: String, end: String): String {
        val from = home.indexOf(start)
        assertTrue("$start is missing", from >= 0)
        val to = home.indexOf(end, from)
        assertTrue("$end must follow $start", to > from)
        return home.substring(from, to)
    }

    @Test
    fun `the hero resolve holds the lane, and releases it from its finally`() {
        assertTrue(
            "the lane is taken when the resolve begins",
            home.contains("heroResolveJob = viewModelScope.launch {") &&
                home.contains("HeroLane.begin()")
        )
        val releaseAt = home.indexOf("HeroLane.end()")
        val finallyAt = home.lastIndexOf("} finally {", releaseAt)
        assertTrue(
            "and released on EVERY exit path - a focused-then-passed card must " +
                "not leave the bulk passes parked behind a lane nobody holds",
            finallyAt >= 0 && releaseAt - finallyAt < 400
        )
    }

    @Test
    fun `every TMDB bulk pass asks the lane at its item boundary`() {
        val flavor = slice("val flavorStartedMs = clockMs()", "val flavorMs = clockMs() - flavorStartedMs")
        assertTrue("the flavor stage stands aside", flavor.contains("awaitHeroIdle()"))

        val build = slice("val semaphore =\n            Semaphore(LOCAL_NEXT_UP_CONCURRENCY)", "onWalk(\n            LocalNextUpWalk(")
        assertTrue("the local next-up build stands aside", build.contains("awaitHeroIdle()"))

        val upcoming = slice("pending.map { candidate ->", "// ONE row per show")
        assertTrue("the Upcoming local leg stands aside", upcoming.contains("awaitHeroIdle()"))

        val repair = slice("private suspend fun repairItems(", "private suspend fun repairCaughtUpAirDate(")
        assertTrue("and the repair leg", repair.contains("awaitHeroIdle()"))

        assertTrue(
            "the background flavor/local passes keep their walk gates; the " +
                "Upcoming repair pass must not stand behind a walk before first paint",
            flavor.contains("yieldToWalk()") &&
                build.contains("yieldToWalk()") &&
                upcoming.contains("yieldToWalk()") &&
                !repair.contains("yieldToWalk()")
        )
    }

    @Test
    fun `the flavor map is read before the pass and written behind it`() {
        val load = home.indexOf("val persistedFlavors = LocalNextUpFlavorMap.load(")
        val pass = home.indexOf("val flavorStartedMs = clockMs()")
        val save = home.indexOf("LocalNextUpFlavorMap.save(")
        assertTrue("the map is read first", load in 0 until pass)
        assertTrue(
            "and written AFTER the walk, on a scope that cannot hold a card",
            save > pass && home.contains("viewModelScope.launch {\n                LocalNextUpFlavorMap.save(")
        )
        assertTrue(
            "only resolved ids are stored, so an id TMDB could not answer for is " +
                "asked again rather than remembered as broken",
            home.contains("tmdbId?.takeIf { it > 0 }?.let { id -> rawId to id }")
        )
        assertTrue(
            "and the CW rail is still uncapped - the cache may not change what " +
                "is listed",
            home.contains("max = Int.MAX_VALUE")
        )
    }

    @Test
    fun `Upcoming publishes its carried cards before the local leg runs`() {
        val early = home.indexOf("val early = buildUpcomingSchedule(")
        val earlyPublish = home.indexOf("_upcomingSchedule.value = early")
        val localLeg = home.indexOf("val localDeferred = async {")
        val localLoad = home.indexOf("loadLocalCaughtUpUpcomingItems()", localLeg)
        val late = home.indexOf("val builtSchedule = buildUpcomingSchedule(repaired + simkl + local + movies)")
        assertTrue("the early list is built first", early >= 0 && localLeg > 0)
        assertTrue(
            "the rail is published BEFORE the 15.5 s local leg, which is the " +
                "whole of F4: the two-phase publish existed and its first phase " +
                "waited on the slowest leg",
            early < earlyPublish && earlyPublish < localLeg
        )
        assertTrue("and the local answer still republishes", late > localLoad)
    }

    @Test
    fun `the carried Upcoming cards are this process's, then this profile's disk set`() {
        assertTrue(
            "the in-process answer first (it is a frame), then the persisted " +
                "profile+ceiling scoped one",
            home.contains("localCaughtUpUpcomingCache(upcomingProfileId)") &&
                home.contains(".ifEmpty {") &&
                home.contains("kind = upcomingSnapshotKind(")
        )
        assertTrue(
            "dismissals and the kids gate still run on a carried card",
            home.contains("applyContinueWatchingDismissals(\n                                    items =")
        )
        assertTrue(
            "and the answered leg is written for the next launch under the " +
                "same profile+ceiling key",
            home.contains("LocalNextUpSnapshot.save(") &&
                home.contains("kind = upcomingSnapshotKind(")
        )
        assertEquals(
            "one save site in the collector: a second would be a second answer",
            1,
            Regex("LocalNextUpSnapshot\\.save\\(").findAll(home.substring(home.indexOf("observeUpcomingSchedule()"), home.indexOf("private fun upcomingBuildLine("))).count()
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $relative")
    }
}
