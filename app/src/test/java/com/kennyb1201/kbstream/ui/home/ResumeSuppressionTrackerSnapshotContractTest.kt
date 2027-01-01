package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tracker marks the Continue Watching rail consults to condemn a superseded
 * resume row must survive the refresh that clears the watched-state caches.
 *
 * dropSupersededResumeRows runs at the TOP of each up-next cycle, before the
 * enrichment pass refills the live tracker map (trackerWatchedEpisodesByShow).
 * A refresh cleared that map and only THEN triggered the cycle, so the read
 * found it empty on exactly the refresh that most needed the signal, and the
 * tracker's condemn-a-stale-resume-row path never fired. clearWatchedStateCaches
 * now snapshots the live map first and dropSupersededResumeRows reads the
 * snapshot, while a profile switch drops it (the marks belong to the profile
 * being left). Reading the live map here again would silently restore the empty
 * read, which no behavioural test can see without a TV, so the wiring is
 * asserted from the source.
 */
class ResumeSuppressionTrackerSnapshotContractTest {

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

    private val viewModel: String
        get() = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")

    @Test
    fun `the caches snapshot the tracker marks before clearing them`() {
        val vm = viewModel
        assertTrue(
            "the snapshot field must exist",
            vm.contains("private var resumeSuppressionTrackerMarks")
        )
        assertTrue(
            "an ordinary refresh must carry the live tracker map into the snapshot",
            vm.contains("trackerWatchedEpisodesByShow.toMap()")
        )
        assertTrue(
            "a profile switch must drop the snapshot, not the profile being left",
            vm.contains("resumeSuppressionTrackerMarks =\n                if (hard)")
        )
        assertTrue(
            "clearWatchedStateCaches must take the profile-switch flavor",
            vm.contains("private suspend fun clearWatchedStateCaches(hard: Boolean = false)")
        )
    }

    /**
     * The flicker fix (field, 2026-10-18): the snapshot must be a UNION with the
     * live map, not a copy of it. A show the suppression dropped is never
     * re-enriched, so copying alternates between having and missing the show and
     * the card disappears and reappears on every refresh.
     */
    @Test
    fun `an ordinary refresh unions the snapshot instead of replacing it`() {
        val vm = viewModel
        assertTrue(
            "the refresh must fold the live map into the snapshot",
            vm.contains("mergeSuppressionMarks(") &&
                vm.contains(
                    "resumeSuppressionTrackerMarks,\n" +
                        "                        trackerWatchedEpisodesByShow.toMap()"
                )
        )
        assertFalse(
            "a plain copy of the working map is the oscillating bug returning",
            vm.contains("else {\n\n                    trackerWatchedEpisodesByShow.toMap()")
        )
    }

    @Test
    fun `a profile switch still empties the snapshot`() {
        val vm = viewModel
        val start = vm.indexOf("private fun clearWatchedStateCachesImmediate(")
        assertTrue("the switch-turn clear must exist", start >= 0)
        val end = vm.indexOf("trackerWatchedEpisodesByShow.clear()", start)
        assertTrue("the snapshot assignment must precede the clear", end > start)
        val body = vm.substring(start, end)
        assertTrue(
            "the hard branch must empty the snapshot - the marks belong to the profile being left",
            body.contains("if (hard) {") &&
                body.contains("resumeSuppressionTrackerMarks = emptyMap()")
        )
        assertTrue(
            "the snapshot is emptied before the tracker map is cleared",
            body.indexOf("resumeSuppressionTrackerMarks = emptyMap()") >= 0
        )
    }

    @Test
    fun `profile switches hard-clear the caches`() {
        assertTrue(
            "the switch path must hard-clear the caches inside the atomic turn",
            viewModel.contains("clearWatchedStateCachesImmediate(hard = true)")
        )
    }

    @Test
    fun `resume suppression reads the snapshot, not the cleared live map`() {
        val vm = viewModel
        // The read happens inside dropSupersededResumeRows; isolate its body.
        val start = vm.indexOf("private suspend fun dropSupersededResumeRows(")
        assertTrue("dropSupersededResumeRows must exist", start >= 0)
        val end = vm.indexOf("private suspend fun nextUpNextRequestVersion", start)
        val body = vm.substring(start, if (end > start) end else vm.length)
        assertTrue(
            "the suppression read must use the snapshot",
            body.contains("resumeSuppressionTrackerMarks")
        )
        assertFalse(
            "reading the live map here is the empty-read bug returning",
            body.contains("trackerWatchedEpisodesByShow.toMap()")
        )
    }

    // ── spec 2026-11-29 (G5): the snapshot is revalidated ─────────────────

    /**
     * The accepted cost this snapshot used to carry: a continuously dropped show
     * is never re-enriched, so a mark removed on another device keeps its card
     * hidden until process death or a profile switch. The fix is a bounded pass
     * over exactly the suppressed shows, reading the trackers' cached-only paths
     * and folding a positive answer in through [revalidatedSuppressionMarks].
     */
    @Test
    fun `an ordinary refresh revalidates the snapshot it just folded`() {
        val vm = viewModel

        assertTrue(
            "the snapshot must gain a revalidation path",
            vm.contains("private suspend fun maybeRevalidateSuppressionMarks()") &&
                vm.contains("revalidatedSuppressionMarks(")
        )
        assertTrue(
            "it runs after the fold, so the very next drop reads the lifted set",
            vm.contains("if (!hard) maybeRevalidateSuppressionMarks()")
        )
        assertTrue(
            "and the cadence is named and bounded, not every cycle",
            vm.contains("SUPPRESSION_REVALIDATION_INTERVAL_MS = 15 * 60 * 1000L") &&
                vm.contains("now - lastSuppressionRevalidationAtMs <") &&
                vm.contains("resumeSuppressionTrackerMarks.isEmpty()") &&
                vm.contains("if (!hasConfiguredWatchedTracker()) return")
        )
        assertTrue(
            "an explicit refresh of Home is due at once",
            vm.contains("fun refreshUpNext()") &&
                vm.contains("lastSuppressionRevalidationAtMs = 0L")
        )
    }

    @Test
    fun `the revalidation reads cached tracker state, never a fetch`() {
        val vm = viewModel
        val start = vm.indexOf("private suspend fun cachedTrackerMarksForSuppressedShow(")
        assertTrue("the per-show read must exist", start >= 0)
        val end = vm.indexOf("private fun suppressionTmdbId(", start)
        val body = vm.substring(start, if (end > start) end else vm.length)

        assertTrue(
            "the three cached-only paths the preload already uses",
            body.contains("getWatchedEpisodesForShowByImdbCachedOnly(") &&
                body.contains("MdbListClient.watchedEpisodesForShowCachedOnly(") &&
                body.contains("traktRepository.watchedEpisodesForShowCachedOnly(")
        )
        assertFalse(
            "a full tracker read here would put the 8s fetch on the refresh path",
            body.contains("getWatchedEpisodesForShowByImdb(") ||
                body.contains("watchedEpisodesForShow(") ||
                body.contains("watchedHistorySnapshot()")
        )
        assertTrue(
            "BingeCat is answered from the leg's snapshot, and 'not asked' is no answer",
            body.contains("bingecatRepository.isReady()") &&
                body.contains("suppressionBingeCatHistory") &&
                body.contains("failed = true")
        )
        assertTrue(
            "and the answer is positive only on a real read",
            body.contains("answered = !failed && sources.isNotEmpty()")
        )
    }

    @Test
    fun `a profile switch resets the revalidation clock with the marks`() {
        val vm = viewModel
        val start = vm.indexOf("if (hard) {")
        assertTrue("the hard branch must exist", start >= 0)
        val end = vm.indexOf("resumeSuppressionTrackerMarks =", start)
        assertTrue("the hard branch must precede the snapshot assignment", end > start)

        assertTrue(
            "a timer left over from the profile being left must not delay the next one",
            vm.substring(start, end).contains("lastSuppressionRevalidationAtMs = 0L")
        )
    }

    @Test
    fun `a failed BingeCat read is recorded as no answer`() {
        val vm = viewModel

        assertTrue(
            "a failed read must not leave an older snapshot standing in as today's",
            vm.contains("suppressionBingeCatHistory = BingeCatHistoryRead.Failed")
        )
        assertTrue(
            "and the leg's own successful read is what the pass reuses",
            vm.contains("val history = BingeCatHistoryRead.Read(snapshot)") &&
                vm.contains("suppressionBingeCatHistory = history")
        )
    }

    @Test
    fun `a profile switch still empties the snapshot, not only the clock`() {
        assertTrue(
            "the hard clear keeps its own emptyMap",
            viewModel.contains("resumeSuppressionTrackerMarks =\n                if (hard) {")
        )
    }
}
