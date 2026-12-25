package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Nothing to schedule - connect a tracker" must not be shown to a profile whose
 * trackers ARE connected and merely failed (spec 2026-11-30, audit L5).
 *
 * The show-set legs all fail soft, so an offline profile and an empty profile
 * both arrived as zero shows and the pane told both of them to connect a
 * tracker - with no way to ask again short of leaving and re-entering the tab.
 * The rule below is the distinction; the pins hold the two copies in their own
 * branches and keep the failure count wired to it.
 */
class LibraryCalendarShowSetFailureTest {

    // ── the rule ────────────────────────────────────────────────────────

    @Test
    fun `every attempted leg failing is an all-failed read`() {
        val legs = CalendarLegLedger()
        repeat(3) {
            legs.attempted()
            legs.failed()
        }

        assertTrue(
            "three legs asked, none answered: the set is empty because nothing " +
                "could be asked, not because nothing is tracked",
            legs.allAttemptedFailed()
        )
    }

    @Test
    fun `one answering leg means the read happened`() {
        val legs = CalendarLegLedger()
        legs.attempted()
        legs.failed()
        legs.attempted()

        assertFalse(
            "a tracker that answered (even with nothing) is an answer: the copy " +
                "must stay 'nothing to show', not claim the load failed",
            legs.allAttemptedFailed()
        )
    }

    @Test
    fun `a leg that was never attempted is not a failure`() {
        val legs = CalendarLegLedger()

        assertFalse(
            "an unconnected profile asks nothing of its trackers; a vacuous " +
                "'every leg failed' would put a load error on every new profile - " +
                "which is the copy this change exists to stop",
            legs.allAttemptedFailed()
        )

        // The local history leg is the one leg always asked: it answering empty
        // is an answer, so a profile with nothing connected still says "connect".
        legs.attempted()
        assertFalse(legs.allAttemptedFailed())
    }

    // ── the ViewModel ───────────────────────────────────────────────────

    @Test
    fun `the set's failure is computed from the legs and carried by every publish`() {
        val vm = source(VIEW_MODEL)

        assertTrue(
            "the flag is the empty set PLUS every attempted leg failing",
            vm.contains("showSetFailed = showIds.isEmpty() && legs.allAttemptedFailed()")
        )
        assertEquals(
            "and all three publish sites must carry it - plus the background " +
                "refresh's flag-only publish - or a late leg failure lands " +
                "mid-month-build and the pane keeps the wrong copy",
            4,
            Regex("showSetFailed = showSetFailed").findAll(vm).count()
        )
        assertTrue(
            "the state has the field the pane reads",
            vm.contains("val showSetFailed: Boolean = false")
        )
    }

    @Test
    fun `an unattempted BingeCat leg is excluded from the count`() {
        val vm = source(VIEW_MODEL)

        assertTrue(
            "a BingeCat that is not ready answers null exactly like one whose page " +
                "failed; only the readiness gate tells them apart",
            vm.contains("if (!bingeCatRepository.isReady()) return@async null") &&
                vm.contains("calendarLeg(\"bingecat shows\", legs)")
        )
    }

    @Test
    fun `every leg that can swallow its own failure counts it`() {
        val vm = source(VIEW_MODEL)

        assertTrue(
            "the Simkl walk swallowed its error into an empty list: without this " +
                "line the leg 'answers' nothing and the offline case is invisible",
            vm.contains("legs.failed()")
        )
        assertTrue(
            "and the Simkl priority read reports whether it answered instead of " +
                "collapsing inside the rules file",
            source(RULES).contains("internal suspend fun simklPriorityShowsOrNull(")
        )
        assertTrue(
            "MDBList's answer-or-null read is what the leg uses: getWatchedSnapshot " +
                "turns 'could not ask' into an empty snapshot, which is the conflation",
            vm.contains("MdbListClient.watchedSnapshotOrNull(appContext)")
        )
    }

    @Test
    fun `the retry is the re-entry path, not new loading machinery`() {
        val vm = source(VIEW_MODEL)

        assertTrue(
            "the notice re-reads the set and rebuilds the month through the " +
                "existing background refresh",
            vm.contains("fun retryShowSet()") &&
                vm.contains("retryShowSet()") &&
                vm.contains("refreshShowIdsInBackground()")
        )
    }

    @Test
    fun `a re-read that changes only the reason stays visible`() {
        val vm = source(VIEW_MODEL)

        assertTrue(
            "the set can stay empty while the flag flips (connectivity back, account " +
                "genuinely empty): the pane's copy must follow, or the failure notice " +
                "outlives the failure",
            vm.contains("val previousFailed = showSetFailed") &&
                vm.contains("_uiState.value.copy(showSetFailed = showSetFailed)")
        )
    }

    // ── the pane ────────────────────────────────────────────────────────

    @Test
    fun `the failed set and the empty set are two different branches`() {
        val pane = source(PANE)

        val failedBranch = pane.indexOf("state.showSetFailed")
        val connectCopy = pane.indexOf(
            "R.string.library_nothing_to_schedule_yet_watch_something_or"
        )

        assertTrue("the failure branch exists", failedBranch >= 0)
        assertTrue("the connect copy is still there", connectCopy >= 0)
        assertTrue(
            "the failure branch must come FIRST and return: the connect copy is the " +
                "answer for a profile with nothing connected, not for one whose " +
                "reads failed",
            failedBranch < connectCopy
        )
        assertTrue(
            "the failure state is the app's focus-grabbing card with a retry, not " +
                "a bare sentence",
            pane.contains("KBStatusMessage(") &&
                pane.contains("onRetry = if (state.retrying) null else onRetryShows")
        )
        assertTrue(
            "and the retry asks the ViewModel without leaving the tab",
            pane.contains("onRetryShows = viewModel::retryShowSet")
        )
    }

    // ── helpers ─────────────────────────────────────────────────────────

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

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

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt"
        const val PANE = "com/kennyb1201/kbstream/ui/library/LibraryCalendarPane.kt"
        const val RULES = "com/kennyb1201/kbstream/ui/library/LibraryCalendarRules.kt"
    }
}
