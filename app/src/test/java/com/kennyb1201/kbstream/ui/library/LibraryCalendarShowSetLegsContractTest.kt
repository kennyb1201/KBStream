package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The show-set reads run together, and each is bounded (spec 2026-11-29, audit G17).
 *
 * The gap: `loadShowIds` read its five sources as straight-line suspends, so the
 * set cost the SUM of five network walks, and a leg that hung rather than threw
 * held it forever - four of the five transports have no `callTimeout` on purpose
 * (the shared client serves downloads too), so only MDBList bounded itself.
 *
 * The fix is wiring only - six children under one `coroutineScope`, each wrapped
 * in a per-leg timeout that surfaces as an empty leg - so the wiring is what is
 * pinned here. The union arithmetic it feeds is covered by [LibraryCalendarTest]
 * and is deliberately untouched.
 */
class LibraryCalendarShowSetLegsContractTest {

    private val viewModel by lazy { source(VIEW_MODEL) }

    /** The concurrent block, from the `coroutineScope` to the unpack below it. */
    private fun reads(): String = viewModel.slice(
        "val reads = coroutineScope {",
        "val historyRows = reads.history"
    )

    /** `loadShowIds` in full, up to the generation guard's stale-answer return. */
    private fun loadShowIds(): String = viewModel.slice(
        "private suspend fun loadShowIds(",
        "showsLoadedAt = System.currentTimeMillis()"
    )

    // ── the children ────────────────────────────────────────────────────────

    @Test
    fun `all eight reads are launched before any of them is awaited`() {
        val block = reads()

        val firstAwait = block.indexOf(".await()")
        val lastLaunch = block.lastIndexOf("async {")

        assertTrue("the block launches children", lastLaunch >= 0)
        assertTrue(
            "every `async` must come before the first `await` - a straight-line " +
                "`val x = async { }; x.await()` per leg is the sequential sum this " +
                "change exists to remove",
            lastLaunch < firstAwait
        )
        assertEquals(
            "eight children, one per network/Disk answer: history, the Simkl library " +
                "walk, the Simkl priority list, MDBList, Trakt, BingeCat, anime, watchlists",
            8,
            block.count("async {")
        )
    }

    @Test
    fun `each of the eight legs runs inside the bounded per-leg helper`() {
        val block = reads()

        LEGS.forEach { leg ->
            assertEquals(
                "the $leg leg must be wrapped in calendarLeg(...) - that wrapper is " +
                    "the only bound the set has",
                1,
                block.count("calendarLeg($leg")
            )
        }
        assertEquals(
            "and nothing in the block reads a leg outside one: eight legs, eight wrappers",
            8,
            block.count("calendarLeg(")
        )
    }

    @Test
    fun `the Simkl library walk stays one child with its four calls sequential`() {
        val block = reads()
        val simkl = block.slice(
            "val simkl = async {",
            "val simklPriority = async {"
        )

        SIMKL_CALLS.forEach { call ->
            assertTrue(
                "the $call call is still part of the same walk",
                simkl.contains(call)
            )
        }
        assertEquals(
            "one timeout for the walk, not one per page: the four calls are awaited " +
                "in the order they always were",
            1,
            simkl.count("calendarLeg(")
        )
        assertEquals(
            "and the walk is not split into further children - the one `async` in " +
                "this slice is the child's own declaration",
            1,
            simkl.count("async {")
        )
    }

    @Test
    fun `the Simkl priority list is its own bounded read, not part of the walk`() {
        val block = reads()
        val priority = block.slice(
            "val simklPriority = async {",
            "val mdbList = async {"
        )

        assertTrue(
            "Upcoming's caught-up list is a second Simkl call with its own budget, " +
                "so a slow library walk cannot also cost the priority set",
            priority.contains("calendarLeg(\"simkl priority shows\", legs)") &&
                priority.contains("getCaughtUpUnreleasedShows()")
        )
        assertTrue(
            "and it reports whether Simkl answered, instead of swallowing its own " +
                "failure into an empty list the all-failed count cannot see (spec " +
                "2026-11-30, audit L5)",
            priority.contains("simklPriorityShowsOrNull") &&
                !priority.contains("simklPriorityShows {")
        )
    }

    // ── the timeout shape ───────────────────────────────────────────────────

    @Test
    fun `the timeout sits OUTSIDE the catch, so a timeout is an empty leg`() {
        val helper = helper()

        val timeout = helper.indexOf("withTimeoutOrNull(CALENDAR_LEG_TIMEOUT_MS) {")
        val catch = helper.indexOf("runCatchingCancellable { read() }")

        assertTrue("the budget is a withTimeoutOrNull", timeout >= 0)
        assertTrue(
            "and the catch is INSIDE it: runCatchingCancellable rethrows " +
                "CancellationException, so a timeout raised inside it would escape as " +
                "a cancellation instead of emptying the leg",
            catch > timeout
        )
        assertFalse(
            "a plain `withTimeout` would throw and fail the whole set - and a bare " +
                "runCatching around a leg would swallow a real cancellation",
            helper.contains("withTimeout(") || helper.contains("runCatching {")
        )
        assertTrue(
            "a leg that answered NOTHING is not a timeout and must not be reported " +
                "as one",
            helper.contains("var answered = false") &&
                helper.contains(".also { answered = true }") &&
                helper.contains("if (!answered) {")
        )
        assertTrue(
            "and a timeout is logged, naming the leg and the budget (one line per " +
                "stalled leg, which is what tells a tracker's fault from the " +
                "calendar's)",
            helper.contains("Log.w(TAG, \"\$name timed out after \${CALENDAR_LEG_TIMEOUT_MS}ms\")")
        )
        assertTrue(
            "cancellation from ABOVE is not caught here: what this helper lets " +
                "through is a superseded load or a profile switch",
            helper.contains("runCatchingCancellable { read() }") &&
                !helper.contains("catch (")
        )
    }

    @Test
    fun `the budget is 15s, grounded in the bounds already in the app`() {
        assertTrue(
            "15s: 2.5x MDBList's own 6s call cap and half of one BaseHttpClient read " +
                "gap, so it cannot cut off a leg that is genuinely answering",
            viewModel.contains("const val CALENDAR_LEG_TIMEOUT_MS = 15_000L")
        )
    }

    // ── what must not change ────────────────────────────────────────────────

    @Test
    fun `the same values reach the same counting functions`() {
        val load = loadShowIds()

        assertTrue(
            "the reads are unpacked into the names the rest of the function already " +
                "used",
            load.contains("val historyRows = reads.history") &&
                load.contains("val simkl = reads.simkl") &&
                load.contains("val simklPriority = reads.simklPriority") &&
                load.contains("val mdbListSnapshot = reads.mdbList") &&
                load.contains("val traktSnapshot = reads.trakt") &&
                load.contains("val bingeCatSnapshot = reads.bingeCat")
        )
        assertTrue(
            "the generation guard still refuses a stale answer",
            load.contains("if (generation != showSetGeneration) return generation")
        )
        assertTrue(
            "the priority set is still counted the same way, from the same shows",
            load.contains("priorityIds = calendarPriorityIds(folded.priority)") &&
                load.contains("priority = simklPriority + caughtUp")
        )
        assertTrue(
            "and the tail is still the cap-bounded union of the five sources",
            load.contains("cap = MAX_CALENDAR_SHOWS,")
        )
        assertTrue(
            "the BingeCat snapshot is still held for the watched tinting",
            load.contains("this.bingeCatSnapshot = bingeCatSnapshot")
        )
    }

    @Test
    fun `the cap, the priority caps and the anime legs are untouched`() {
        val load = loadShowIds()

        assertTrue(
            "MAX_CALENDAR_SHOWS is still 300",
            viewModel.contains("const val MAX_CALENDAR_SHOWS = 300")
        )
        assertTrue(
            "the legs stay fail-soft - every read is null/empty tolerant, and the " +
                "all-failed case is reported to the pane rather than retried in a " +
                "loop here (spec 2026-11-30, audit L5)",
            load.contains(".orEmpty()") &&
                !load.contains("delay(") &&
                !load.contains("while (")
        )
        assertTrue(
            "Batch G2: the anime legs now run once inside the concurrent bounded " +
                "block, not three sequential reads after it",
            load.indexOf("loadCalendarAnimeReads(") < load.indexOf("val historyRows = reads.history") &&
                load.indexOf("calendarLeg(\"anime shows\"") in
                0 until load.indexOf("val historyRows = reads.history")
        )

        val caughtUp = source(CAUGHT_UP)
        PRIORITY_CAPS.forEach { cap ->
            assertTrue(
                "$cap keeps its per-leg cap: this spec changes WHEN the legs run, not " +
                    "how much each contributes",
                caughtUp.contains("const val $cap =\n    25")
            )
        }
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /** The per-leg helper, from its declaration to the folded-inputs holder. */
    private fun helper(): String = viewModel.slice(
        "private suspend fun <T> calendarLeg(",
        "/**\n     * This profile's watch history."
    )

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start + startMarker.length)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }

    private fun String.count(needle: String): Int {
        var total = 0
        var index = indexOf(needle)
        while (index >= 0) {
            total++
            index = indexOf(needle, index + needle.length)
        }
        return total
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
        const val VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt"
        const val CAUGHT_UP = "com/kennyb1201/kbstream/ui/home/UpcomingCaughtUp.kt"

        /** The eight children, by the name each reports on timeout. */
        val LEGS: List<String> = listOf(
            "\"local history shows\"",
            "\"simkl shows\"",
            "\"simkl priority shows\"",
            "\"mdblist shows\"",
            "\"trakt shows\"",
            "\"bingecat shows\"",
            "\"anime shows\"",
            "\"watchlist shows\""
        )

        /** The four Simkl library calls, sequential inside one child. */
        val SIMKL_CALLS: List<String> = listOf(
            "getCompletedShowImdbIds()",
            "getPartiallyWatchedShowImdbIds()",
            "getCompletedShowTmdbKeys()",
            "getPartiallyWatchedShowTmdbKeys()"
        )

        /** Upcoming's per-leg caught-up caps - 25 each, unchanged. */
        val PRIORITY_CAPS: List<String> = listOf(
            "MAX_LOCAL_CAUGHT_UP_UPCOMING_ITEMS",
            "MAX_MDBLIST_CAUGHT_UP_UPCOMING_ITEMS",
            "MAX_TRAKT_CAUGHT_UP_UPCOMING_ITEMS",
            "MAX_BINGECAT_CAUGHT_UP_UPCOMING_ITEMS"
        )
    }
}
