package com.kennyb1201.kbstream.data.watched

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F1 of the 2026-12-16 integrations spec: unmark durability.
 *
 * Every unmark path parks before send, whole-title removes are deliverable,
 * dismiss never deletes tracker history, parked removes and stamps mask the
 * consumers, and diagnostics name the owed work.
 */
class F1UnmarkDurabilityContractTest {

    private val watched = source("com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt")
    private val detail = source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
    private val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    private val drain = source("com/kennyb1201/kbstream/data/trackers/PendingTrackerRemovesDrain.kt")
    private val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    private val store = source("com/kennyb1201/kbstream/data/trackers/PendingTrackerRemovesStore.kt")

    @Test
    fun `detail unmark routes through the repository funnel and parks unconditionally`() {
        listOf("fun markSeasonUnwatched(", "private fun markSpecificEpisodesUnwatched(").forEach { fn ->
            val body = detail.substringAfter(fn).substringBefore("\n    /**")
            assertTrue("$fn calls the repository unmark", body.contains("markEpisodesUnwatchedLocal("))
            assertFalse("$fn has no hand-rolled Simkl remove", body.contains("removeWatchedSeason("))
            assertFalse("$fn has no hand-rolled Trakt remove", body.contains("trakt.removeWatchedEpisode("))
        }
        val unmark = watched.substringAfter("suspend fun markEpisodesUnwatchedLocal(")
            .substringBefore("\n    /**\n     * After PART")
        assertTrue("all four legs are parked", unmark.contains("TrackerRemoveLeg.SIMKL") &&
            unmark.contains("TrackerRemoveLeg.MDBLIST") &&
            unmark.contains("TrackerRemoveLeg.TRAKT") &&
            unmark.contains("TrackerRemoveLeg.BINGECAT"))
        assertTrue("park happens before the Simkl send",
            unmark.indexOf("parkEntry(TrackerRemoveLeg.SIMKL)") < unmark.indexOf("simklRepository.removeWatchedSeason("))
    }

    @Test
    fun `whole-title unmark parks all legs with media type and twin ids`() {
        val body = watched.substringAfter("suspend fun markUnwatchedLocal(")
            .substringBefore("suspend fun clearWatchedOverride(")
        listOf("SIMKL", "MDBLIST", "TRAKT", "BINGECAT").forEach { leg ->
            assertTrue("whole-title parks $leg", body.contains("parkWhole(") && body.contains("TrackerRemoveLeg.$leg)"))
        }
        assertTrue("whole-title entries carry mediaType and altIds",
            body.contains("mediaType = normalizedType") && body.contains("altIds = allForms"))
        assertTrue("whole-title unmark asks for a drain", body.contains("PendingTrackerRemovesDrain.requestDrain(context)"))
    }

    @Test
    fun `drain delivers whole-title removes and never treats empty Trakt episodes as landed`() {
        assertTrue("Simkl whole movie remove", drain.contains("repo.removeWatchedMovie("))
        assertTrue("Simkl whole show remove", drain.contains("repo.removeWatchedShow("))
        assertTrue("MDBList whole movie remove", drain.contains("MdbListClient.removeWatched("))
        assertTrue("MDBList whole show remove", drain.contains("MdbListClient.removeWatchedShow("))
        assertTrue("Trakt whole removes", drain.contains("repo.removeWatchedMovie(") && drain.contains("repo.removeWatchedShow("))
        assertTrue("BingeCat whole removes", drain.contains("repo.removeWatchedMovie(") && drain.contains("repo.removeWatchedShow("))
        assertFalse("empty episode list is not reported as landed",
            drain.contains("anyLanded || entry.episodes.isEmpty() -> TrackerRemoveOutcome.LANDED"))
        assertTrue("empty episode Trakt remove answers failed",
            drain.contains("entry.episodes.isEmpty() -> TrackerRemoveResult("))
        assertTrue(
            "every outcome logs",
            drain.contains("Log.w(TAG, \"failed:") &&
                drain.contains("Log.i(TAG, \"unresolved") &&
                drain.contains("Log.i(TAG, \"not configured"))
        assertTrue("the shared outcome type is consumed by the drain",
            drain.contains("TrackerRemoveOutcome.LANDED") &&
                drain.contains("TrackerRemoveOutcome.UNRESOLVED") &&
                drain.contains("TrackerRemoveOutcome.NOT_CONFIGURED") &&
                drain.contains("TrackerRemoveOutcome.REFUSED") &&
                drain.contains("TrackerRemoveOutcome.FAILED"))
    }

    @Test
    fun `dismiss keeps tracker history intact`() {
        val body = home.substringAfter("fun removeFromContinueWatching(")
            .substringBefore("\n    /**")
        assertFalse("dismiss does not delete Simkl history", body.contains("simklRepository.removeWatched"))
        assertFalse("dismiss does not delete BingeCat history", body.contains("removeWatchedMovie(") || body.contains("removeWatchedShow("))
        assertTrue("dismiss still records the local dismissal", body.contains("dismissedContinueWatching[key] = dismissedAt"))
        assertTrue("dismiss still deletes resume rows (all id flavors)", body.contains("deleteResumeRowsForParentFlavors("))
    }

    @Test
    fun `consumers mask parked removes and stamps`() {
        val resolve = watched.substringAfter("private suspend fun resolveWithMergedRemoteSets(")
        assertTrue("resolver reads parked entries once", resolve.contains("PendingTrackerRemovesStore.entries(context)"))
        assertTrue("resolver masks remote tallies", resolve.contains("val unmarkActive = key in removedStampKeys || parkedForItem.isNotEmpty()"))
        assertTrue("poster movie ignores remote when unmark active", resolve.contains("!unmarkActive && (simklWatched || mdbListWatched || traktWatched)"))
        assertTrue("poster series ignores remote when unmark active", resolve.contains("!unmarkActive && ("))

        val publish = detail.substringAfter("private fun publishWatchedEpisodeKeys(")
        assertTrue("detail matches twin ids", publish.contains("parentId in entry.allShowIds"))
        assertTrue("detail handles whole-title pending", publish.contains("wholeTitleParked"))
        assertTrue("HOLD branch masks local slice", publish.contains("withoutParkedParked(_watchedEpisodeKeys.value + localSlice)"))
        assertTrue("replace branch masks built keys", publish.contains("val builtAfterParkedRemoves = withoutParkedParked(built)"))

        val caughtUp = home.substringAfter("private suspend fun caughtUpShowKeysFor(")
        assertTrue("CW caught-up consults parked queue", caughtUp.contains("PendingTrackerRemovesStore"))
        val preload = home.substringAfter("private suspend fun preloadWatchedEpisodeStateForShow(")
        assertTrue("preload consult s parked queue", preload.contains("PendingTrackerRemovesStore"))
    }

    @Test
    fun `stamp expires after legs land and re-mark clears it`() {
        assertTrue("drain clears stamp after landed removes settle", drain.contains("clearStampIfSettled(app, entry)"))
        assertTrue("stamp helper exists", watched.contains("fun clearExplicitUnmarkStamps("))
        assertTrue("re-mark clears stamp", watched.contains("clearRemovalStampsForKeys("))
        assertTrue("re-mark shrinks parked removes", watched.contains("PendingTrackerRemovesStore.clearCoveredEpisodes("))
    }

    @Test
    fun `diagnostics carry the tracker removes line`() {
        assertTrue("store renders the headline", store.contains("\"tracker-removes: parked=\${all.size} simkl=\${count(TrackerRemoveLeg.SIMKL)} \""))
        assertTrue("store caps entries", store.contains("MAX_DIAGNOSTIC_ENTRIES"))
        assertTrue("diagnostics appends the lines", diagnostics.contains("PendingTrackerRemovesStore\n            .statusLines(app, generatedAt)"))
    }

    @Test
    fun `partial unmark rewrite parks both halves`() {
        val rewrite = watched.substringAfter("private suspend fun rewriteTrackersAfterPartialUnmark(")
            .substringBefore("private fun normalizeType(")
        assertTrue("whole remove parked", rewrite.contains("KIND_REMOVE"))
        assertTrue("re-add parked per season", rewrite.contains("KIND_READD"))
        assertTrue("all four legs in rewrite", rewrite.contains("TrackerRemoveLeg.SIMKL") &&
            rewrite.contains("TrackerRemoveLeg.MDBLIST") &&
            rewrite.contains("TrackerRemoveLeg.TRAKT") &&
            rewrite.contains("TrackerRemoveLeg.BINGECAT"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
