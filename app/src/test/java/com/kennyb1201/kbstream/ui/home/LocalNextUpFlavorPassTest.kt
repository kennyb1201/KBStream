package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The local next-up walk's two costs (spec 2026-12-09, F3).
 *
 * The 11:34 paste read `localNextUp enrich=+5196ms walk=+36890ms
 * flavorMs=17806 buildMs=18127`: the flavor pass spent 17.8 seconds resolving
 * 101 distinct show ids one after another, on the walk's critical path, and the
 * build behind it waited for its slowest row. These pin the shape of both:
 *
 *  - the flavor pass fans out behind the same TMDB semaphore the build uses, so
 *    its cost is the slowest lookup rather than their sum;
 *  - the row pass keeps its per-row budget, and a row over it still lands with
 *    its seed card - the rule that keeps a slow show from holding the rail.
 *
 * The first is read from the source: [HomeViewModel] is Android-shaped and this
 * module cannot compose it. The second is already a runtime rule
 * ([UP_NEXT_ROW_ENRICH_TIMEOUT_MS]); the pin is that the flavor fix did not
 * remove it.
 */
class LocalNextUpFlavorPassTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")

    private val flavorPass: String = home
        .substringAfter("val flavorStartedMs = clockMs()")
        .substringBefore("val flavorMs = clockMs() - flavorStartedMs")

    @Test
    fun `the flavor pass fans out instead of running one lookup at a time`() {
        assertTrue(
            "every id is resolved in its own coroutine",
            flavorPass.contains("flavorIds") &&
                flavorPass.contains(".map { rawId -> async { rawId to seriesDetailFor(rawId) } }") &&
                flavorPass.contains(".awaitAll()")
        )
        assertTrue(
            "and no serial loop is left beside it",
            !flavorPass.contains("flavorIds.forEach { rawId -> flavorDetails[rawId] = seriesDetailFor(rawId) }")
        )
        assertTrue(
            "the request count is still bounded by the shared TMDB semaphore",
            home.contains("private suspend fun seriesDetailFor(") &&
                home.substringAfter("private suspend fun seriesDetailFor(")
                    .substringBefore("private suspend fun seriesDetailLookup(")
                    .contains("tmdbLookupSemaphore.withPermit {")
        )
    }

    @Test
    fun `a slow row still lands with its seed card inside the row budget`() {
        assertTrue(
            "the per-row budget exists and bounds the CW row pass",
            home.contains("withTimeoutOrNull(UP_NEXT_ROW_ENRICH_TIMEOUT_MS)") &&
                home.contains("UP_NEXT_ROW_ENRICH_TIMEOUT_MS")
        )
        assertTrue(
            "and a timed-out row is published from its seed, not dropped",
            home.contains("enriched ?: instantContinueWatchingItem(entry)")
        )
    }
}
