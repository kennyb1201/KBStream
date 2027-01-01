package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The kids profile's cold start (spec 2026-11-29).
 *
 * The field: Willow (strict PG) on a Fire Stick reported
 * `railsReady=21408ms`, `firstRail=15785ms`, `mutexWait=15780ms` with
 * `snapshotLoad=383ms` - the snapshot was ready in a third of a second and the
 * screen waited fifteen seconds behind a stale build's mutex - and
 * `pinnedTopToday=5223ms`, `catalogAwaitPinned=5058ms` for a batch that could
 * not be drawn until every one of its six rails had finished. TCL/Onn are 2-3x
 * that.
 *
 * Four things are pinned here, all of them wiring, because each one regresses
 * silently: the snapshot paint leaving the mutex, the stale build being
 * cancelled on a switch, the kids rails streaming (with their verdicts owed
 * behind), and the billboard's walk dealing after its first page. The last
 * section pins the trace line's build tag, which is what makes the next paste
 * readable at all.
 */
class HomeKidsColdStartContractTest {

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

    private val viewModel by lazy { source(VIEW_MODEL) }

    // ── F1: the snapshot paints before the mutex ─────────────────────────

    @Test
    fun `the pinned snapshot paints before the rail-build mutex is taken`() {
        val body = viewModel
            .substringAfter("private suspend fun loadRailsInternal(")
            .substringBefore("private suspend fun loadCatalogRail(")

        val lock = body.indexOf("railsRefreshMutex.withLock {")
        assertTrue("the build still takes the mutex", lock >= 0)
        val load = body.indexOf("HomePinnedSnapshot.load(")
        val paint = body.indexOf("pinnedRails = cachedPinnedRails")
        val firstRail = body.indexOf("\"home.firstRail\"")

        assertTrue("the snapshot is loaded somewhere in the build", load >= 0)
        assertTrue("and painted", paint >= 0)
        assertTrue(
            "the load has to happen before the lock, or the paint waits with it",
            load < lock
        )
        assertTrue(
            "the paint is what firstRail measures, and it must not wait for the lock",
            paint < lock
        )
        assertTrue(
            "so the first-rail record is before the lock too",
            firstRail < lock
        )
        assertTrue(
            "the lock still guards the fan-out that follows it",
            lock < body.indexOf("pinnedDeferred.await()")
        )
    }

    @Test
    fun `a profile switch cancels the stale build instead of waiting it out`() {
        val switch = viewModel
            .substringAfter("private fun beginProfileSwitchTurn(")
            .substringBefore("private fun observeProfileSwitches()")

        val bump = switch.indexOf("railBuildEpoch += 1")
        val cancel = switch.indexOf("cancelStaleRailBuild()")
        assertTrue("the switch bumps the epoch", bump >= 0)
        assertTrue("and then cancels the build still running for the old one", cancel > bump)

        val cancelBody = viewModel
            .substringAfter("private fun cancelStaleRailBuild()")
            .substringBefore("private suspend fun loadRailsInternal(")
        assertTrue(
            "by cancelling the build's own job - never a lock or a permit",
            cancelBody.contains("stale.cancel()")
        )
        assertTrue(
            "and the build registers that job when it claims the slot",
            viewModel.contains("val buildJob = currentCoroutineContext()[Job]") &&
                viewModel.contains("railBuildJob = buildJob")
        )
        assertTrue(
            "clearing it only when it is still this build's",
            viewModel.contains("if (railBuildJob === buildJob) railBuildJob = null")
        )
    }

    // ── F2: the kids rails stream, with the ceiling inline ───────────────

    @Test
    fun `each kids rail publishes as its own deepen loop finishes`() {
        val kids = viewModel
            .substringAfter("private suspend fun loadPinnedKidsRails(")
            .substringBefore("private enum class GuestRailSource")

        assertTrue(
            "the rail is handed over the moment it is built",
            kids.contains("onRailReady(rail)")
        )
        assertTrue(
            "and the caller re-merges the arrived rows as the head block",
            viewModel.contains("val streamedKidsRails =") &&
                viewModel.contains("pinnedRails = ordered")
        )
        assertTrue(
            "a cold kids profile with no snapshot records firstRail from that first rail",
            viewModel.contains("onRailReady = { rail ->")
        )
    }

    @Test
    fun `the kids rails owe their digital verdicts behind, and keep the ceiling inline`() {
        val kids = viewModel
            .substringAfter("private suspend fun loadPinnedKidsRails(")
            .substringBefore("private enum class GuestRailSource")

        assertTrue(
            "the row owes its verdict pass once it is on screen",
            kids.contains("verdictsBehind += PinnedVerdictsBehind(")
        )
        assertFalse(
            "the redundant ceiling re-check is gone from the discoverKB-fed path",
            kids.contains("kidsFilterMetas(")
        )
        assertTrue(
            "because the ceiling is inline in the fetch itself",
            source(TMDB)
                .substringAfter("suspend fun discoverKB(")
                .substringBefore("suspend fun onTheAir(")
                .contains("KidsMode.allowed(")
        )
        assertTrue(
            "the caller hands the leg the batch's owed list",
            viewModel.contains("verdictsBehind = verdictsBehind,")
        )
        assertTrue(
            "and the snapshot write still waits for every owed answer",
            viewModel.contains("if (verdictsBehind.isEmpty()) {") &&
                viewModel
                    .substringAfter("private fun deferPinnedVerdicts(")
                    .substringBefore("private suspend fun deepenPinnedRail(")
                    .contains("if (owed.isEmpty()) return")
        )
    }

    @Test
    fun `the verdict pass is the year-gated, memoised ById path on the pinned leg's permits`() {
        val filter = viewModel
            .substringAfter("private suspend fun applyDigitalAvailabilityFilter(")
            .substringBefore("private val verdictPassTotals")

        assertTrue(
            "one implementation with the KB folders and add-on search",
            filter.contains("filterByHomeAvailabilityById(")
        )
        assertTrue(
            "an old movie is kept without a TMDB detail fetch",
            filter.contains("releasedYear = { meta -> meta.yearOrNull }")
        )
        assertTrue(
            "and the pinned leg's own permits are honoured",
            filter.contains("pinnedLeg = pinnedLeg")
        )
        assertTrue(
            "the behind pass is the leg that gets them, keyed on its own label",
            viewModel.contains("val pinnedLeg = label == \"home.pinnedVerdicts\"")
        )
    }

    // ── F3/F4: the billboard deals after page 1, and the hold lets go ────

    @Test
    fun `the trending walk publishes after every page it walks`() {
        val walk = viewModel
            .substringAfter("billboardTrendingJob = viewModelScope.launch {")
            .substringBefore("private fun billboardPreviewMeta(")

        val running = walk.indexOf("if (pages.isNotEmpty()) {")
        val ended = walk.indexOf("billboardWalkEnded")
        assertTrue("the walk still reports its end", ended >= 0)
        assertTrue(
            "the running pool is published inside the walk, not only at its end",
            running in 0 until ended
        )
        assertTrue(
            "the kids-rails rung is still what the ladder can fall back to",
            viewModel.contains("billboardKidsSafePool(filtered, walked, kidsRailsPool())")
        )
    }

    @Test
    fun `the entry hold releases on a dealt pool, not on the first settled page`() {
        val publish = viewModel
            .substringAfter("private fun publishBillboardPool(")
            .substringBefore("private fun rewalkEmptyBillboard(")

        assertTrue(
            "a deal with titles in it is an answer for the hold",
            publish.contains("_billboardReady.value = dealt.isNotEmpty()")
        )
        assertFalse(
            "and a new deal no longer marks the hold as unanswered",
            publish.contains("_billboardReady.value = false")
        )
        assertTrue(
            "the hold's one reader still releases on it",
            source(HOME_SCREEN)
                .substringAfter("if (!spotlightActive || entryHasRestoreTarget)")
                .substringBefore("SPOTLIGHT_ENTRY_HOLD_CAP_MS")
                .contains("viewModel.billboardReady.value")
        )
    }

    // ── F5: the homeload line names the build it describes ───────────────

    @Test
    fun `the homeload line is tagged with the build and starts clean each build`() {
        assertTrue(
            "the build stamps the line with its epoch and profile before any leg records",
            viewModel.contains("PerfTrace.startHomeBuild(buildEpochAtStart, profileIdAtStart)")
        )
        val perf = source(PERF_TRACE)
            .substringAfter("fun startHomeBuild(")
            .substringBefore("fun homeBuildTag()")
        assertTrue(
            "which drops the previous build's legs, so none can be read as this build's",
            perf.contains("homePinned.clear()")
        )
        assertTrue(
            "and names the build on screen",
            perf.contains("\"epoch=\$buildEpoch profile=\"")
        )
        assertTrue(
            "the report prints it",
            source(DIAGNOSTICS).contains("\"homeload\$homeBuild: \"")
        )
        assertTrue(
            "and a verdict pass for the profile the viewer has left is dropped, " +
                "not filed under this one",
            viewModel.contains(
                "if (buildEpoch != railBuildEpoch) return\n" +
                    "        val totals = synchronized(verdictPassTotals)"
            )
        )
    }

    private companion object {
        const val ROOT = "com/kennyb1201/kbstream/"
        const val VIEW_MODEL = "${ROOT}ui/home/HomeViewModel.kt"
        const val HOME_SCREEN = "${ROOT}ui/home/HomeScreen.kt"
        const val TMDB = "${ROOT}data/tmdb/TmdbRepository.kt"
        const val PERF_TRACE = "${ROOT}data/reporting/PerfTrace.kt"
        const val DIAGNOSTICS = "${ROOT}data/reporting/Diagnostics.kt"
    }
}
