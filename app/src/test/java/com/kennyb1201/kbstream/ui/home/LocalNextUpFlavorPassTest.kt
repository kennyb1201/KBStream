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
        // 2026-12-11 (F3 of the 6880 report): the pass now iterates the ids the
        // persisted map could NOT answer, so its width is what the network pays -
        // and the fan-out itself is unchanged.
        assertTrue(
            "every unresolved id is resolved in its own coroutine",
            flavorPass.contains("unresolvedFlavorIds") &&
                flavorPass.contains("rawId to seriesDetailLookup(rawId)") &&
                flavorPass.contains(".awaitAll()")
        )
        assertTrue(
            "and no serial loop is left beside it",
            !flavorPass.contains("flavorIds.forEach { rawId -> flavorTmdbIds[rawId] = seriesDetailLookup(rawId) }")
        )
        assertTrue(
            "a known id is answered from the map, so a restart does not re-pay " +
                "the whole history (F3)",
            home.contains("val persistedFlavors = LocalNextUpFlavorMap.load(") &&
                home.contains("if (known != null && known > 0) {") &&
                home.contains("flavorTmdbIds[rawId] = known")
        )
        assertTrue(
            "and the pass stands aside for the walk and the hero at its item " +
                "boundaries (F1/F2, 2026-12-11)",
            flavorPass.contains("awaitHeroIdle()") && flavorPass.contains("yieldToWalk()")
        )
        assertTrue(
            "the request count is still bounded by the shared TMDB lookup gate",
            home.contains("private suspend fun seriesDetailFor(") &&
                home.substringAfter("private suspend fun seriesDetailFor(")
                    .substringBefore("private suspend fun seriesDetailLookup(")
                    .contains("tmdbLookupGate.withPermit(TmdbLane.ON_SCREEN)")
        )
    }

    @Test
    fun `definitive no-title verdicts are cached but transient failures are not`() {
        assertTrue(
            "the pass keeps the miss kind so it can tell NotFound/Unresolvable from Transient",
            flavorPass.contains("rawId to seriesDetailLookup(rawId)") &&
                home.contains(
                    "if (lookup.namesNoTitle || lookup is TmdbDetailLookup.Transient) {" +
                        "\n                        resolvedUnresolvedIds += rawId"
                )
        )
        assertTrue(
            "a remembered negative answers the identity question without a request",
            home.contains("else if (rawId in knownUnresolved) {") &&
                home.contains("flavorTmdbIds[rawId] = null")
        )
        assertTrue(
            "the saved verdicts keep positives and negatives and refresh ages past half TTL",
            home.contains("val mergedFlavors = FlavorMapRules.merge(knownFlavors, resolvedFlavors)") &&
                home.contains("FlavorMapRules.mergeUnresolved(") &&
                home.contains("FlavorMapRules.needsRefresh(") &&
                home.contains("FlavorMapRules.NEGATIVE_TTL_MS")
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
