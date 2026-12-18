package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wiring contracts for the kids built-in rails self-heal (spec 2026-12-18,
 * Batches A–D). The pure classification/retry/merge/format rules are pinned in
 * [KidsRailSelfHealTest]; this file pins that the production paths use them.
 */
class KidsRailSelfHealContractTest {

    private val root: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String = File(root, path).readText()

    private val home by lazy { source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt") }
    private val tmdb by lazy { source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt") }
    private val diagnostics by lazy { source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt") }
    private val homeScreen by lazy { source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt") }
    private val readPark by lazy { source("com/kennyb1201/kbstream/data/tmdb/TmdbReadPark.kt") }

    private fun body(from: String, to: String, src: String = home): String {
        val start = src.indexOf(from)
        assertTrue("missing $from", start >= 0)
        val end = src.indexOf(to, start + from.length)
        assertTrue("missing $to after $from", end > start)
        return src.substring(start, end)
    }

    @Test
    fun `pinned discover reports certFailed versus certUnknown and bounds each page`() {
        val pinned = body("suspend fun discoverKBPinnedPage(", "suspend fun onTheAir(", tmdb)
        assertTrue(pinned.contains("networkGate"))
        assertTrue(pinned.contains("withTimeout(pageTimeoutMs)"))
        assertTrue(pinned.contains("awaitTimeoutMs = pageTimeoutMs"))
        assertTrue(pinned.contains("certUnknown = detail != null && cert == null"))
        assertTrue(pinned.contains("certFailed = detail == null"))
        assertTrue(pinned.contains("parked = parkedAtStart"))
        assertTrue(pinned.contains("KidsMode.allowed("))
        assertTrue(pinned.contains("fetchFailed = true"))
        assertTrue(tmdb.contains("withTimeoutOrNull(awaitTimeoutMs)"))
    }

    @Test
    fun `deepen keeps failed pages in the loop and publishes first kept page in order`() {
        val deepen = body(
            "private suspend fun deepenPinnedRailOutcome(",
            "private suspend fun deepenPinnedRail("
        )
        assertTrue(deepen.contains("val deferred = pages.map { p ->"))
        assertTrue(deepen.contains("for (job in deferred) {"))
        assertTrue(deepen.contains("!answer.stats.fetchFailed"))
        assertTrue(deepen.contains("if (stop) deferred.forEach { it.cancel() }"))
        assertTrue(deepen.contains("earlyTarget > 0 &&"))
        assertTrue(deepen.contains("onPartial(kept.values.toList())"))
        val kids = body(
            "private suspend fun loadPinnedKidsRails(",
            "private enum class GuestRailSource"
        )
        assertTrue(kids.contains("earlyTarget = 1"))
        assertTrue(kids.contains("discoverKBPinnedPage("))
        assertTrue(kids.contains("TmdbLane.PINNED"))
        assertTrue(kids.contains("pageTimeoutMs = KIDS_PINNED_PAGE_TIMEOUT_MS"))
        assertTrue(kids.contains("onlyKeys != null && key !in onlyKeys"))
        assertTrue(kids.contains("outcomes: MutableList<KidsRailOutcome>? = null"))
        assertTrue(kids.contains("outcomes?.add(KidsRailOutcome.Hidden(key))"))
        assertTrue(kids.contains("KIDS_LEG_DEADLINE_MS"))
        assertTrue(kids.contains("KidsRailClassifier.classify("))
        assertFalse(kids.contains("earlyTarget = 40"))
    }

    @Test
    fun `kids leg has bounded deadline and a timed wait never strands a permit`() {
        assertTrue(home.contains("private const val KIDS_LEG_DEADLINE_MS ="))
        assertTrue(home.contains("withTimeoutOrNull(KIDS_LEG_DEADLINE_MS)"))
        val lane = source("com/kennyb1201/kbstream/data/network/PriorityLaneGate.kt")
        assertTrue(lane.contains("grantNextLocked()"))
        assertTrue(lane.contains("release()"))
    }

    @Test
    fun `retry scheduler is single-flight, park-aware, and targeted`() {
        assertTrue(home.contains("KidsRailRetryPolicy.delayMs("))
        assertTrue(home.contains("tmdbReadParkRemainingMs()"))
        assertTrue(readPark.contains("fun tmdbReadParkRemainingMs"))
        assertTrue(home.contains("KidsRailRetryPolicy.WATCHDOG_FIRST_MS"))
        assertTrue(home.contains("private fun launchKidsTargetedRefresh("))
        assertTrue(home.contains("refreshKidsBuiltinRails("))
        assertTrue(home.contains("kidsRetryJob?.cancel()"))
        assertTrue(home.contains("kidsWatchdogJob?.cancel()"))
        assertTrue(home.contains("onlyKeys = onlyKeys"))
        assertTrue(home.contains("private fun resetKidsSelfHeal()"))
        assertTrue(home.contains("resetKidsSelfHeal()"))
    }

    @Test
    fun `hold merge and snapshot merge are wired on both publish and defer paths`() {
        assertTrue(home.contains("composeKidsPinnedForPublish("))
        assertTrue(home.contains("cachedPinnedKeys - heldRailKeys"))
        assertTrue(home.contains("savePinnedSnapshotForLeg("))
        assertTrue(home.contains("KidsRailSnapshotMerge.merge("))
        assertTrue(home.contains("kidsOutcomes = outcomes"))
        assertTrue(home.contains("snapshotRails = snapshotFresh"))
        assertTrue(home.contains("publishKidsTargetedInPlace("))
        assertTrue(home.contains("publishKidsRailInPlace("))
        assertTrue(home.contains("private fun onKidsLegFinished("))
        assertTrue(home.contains("is KidsRailOutcome.FetchFailed ->"))
    }

    @Test
    fun `generation guard protects the build slot and targeted refresh slot`() {
        assertTrue(home.contains("private var railBuildGeneration: Long = 0L"))
        assertTrue(home.contains("val myRailBuildGeneration = ++railBuildGeneration"))
        assertTrue(home.contains("if (railBuildGeneration == myRailBuildGeneration)"))
        assertTrue(home.contains("if (kidsRefreshJob === currentCoroutineContext()[Job])"))
        assertTrue(home.contains("if (railBuildJob === buildJob) railBuildJob = null"))
    }

    @Test
    fun `watchdog is paused off Home and re-checks immediately on return`() {
        assertTrue(homeScreen.contains("viewModel.onHomePaused()"))
        assertTrue(homeScreen.contains("viewModel.onHomeForeground()"))
        assertTrue(home.contains("fun onHomePaused()"))
        assertTrue(home.contains("fun onHomeForeground()"))
        assertTrue(home.contains("maybeReaskMissingKidsRails()"))
        assertTrue(home.contains("homeForegroundForKids = false"))
        assertTrue(home.contains("kidsLegitEmptyAsked"))
    }

    @Test
    fun `diagnostics line is active on kids profiles only and has six-query bound`() {
        assertTrue(diagnostics.contains("KidsRailDiagStore.line()"))
        assertTrue(diagnostics.contains("ProfileManager.activeProfile.value?.kidsMaxAge != null"))
        assertTrue(home.contains("KidsRailDiagStore.record("))
        val format = source("com/kennyb1201/kbstream/ui/home/KidsRailSelfHeal.kt")
        assertTrue(format.contains("outcomes.take(6)"))
        assertTrue(format.contains("nextRetryIn="))
        assertTrue(format.contains("outcome=\${outcome.outcome}"))
    }

    @Test
    fun `hidden queries add a hidden outcome with no fetch`() {
        val kids = body(
            "private suspend fun loadPinnedKidsRails(",
            "private enum class GuestRailSource"
        )
        val hiddenCheck = kids.indexOf("key in hidden ->")
        assertTrue(hiddenCheck >= 0)
        assertTrue(kids.contains("outcomes?.add(KidsRailOutcome.Hidden(key))"))
        assertEquals(
            "the hidden outcome is added before the onlyKeys/visible filter",
            true,
            hiddenCheck < kids.indexOf("onlyKeys != null && key !in onlyKeys")
        )
    }
}
