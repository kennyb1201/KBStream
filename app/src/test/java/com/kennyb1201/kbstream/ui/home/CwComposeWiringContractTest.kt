package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 6898 fixes, pinned where a JVM test can see them (spec 2026-12-11).
 *
 * The pure rules are in [CwComposeTraceTest], [CwFilterMemoTest] and
 * [CwFeedCoalescingTest]. What is left is the wiring: the diagnostics block a
 * paste is read from, the position facts the screen hands the ViewModel, the
 * incremental filter, the bigger idle window for the rails column, and the
 * tracker seed store.
 */
class CwComposeWiringContractTest {

    private val viewModel: String by lazy { read(VIEW_MODEL) }
    private val home: String by lazy { read(HOME_SCREEN) }
    private val arrivals: String by lazy { read(ARRIVALS) }
    private val diagnostics: String by lazy { read(DIAGNOSTICS) }
    private val idleWindow: String by lazy { read(IDLE_WINDOW) }
    private val localBuild: String by lazy { read(CW_LOCAL_BUILD) }

    @Test
    fun `the diagnostics block prints the compose lines, protected`() {
        assertTrue(
            "a protected block: the clipboard trim must not take the lines that answer the report",
            diagnostics.contains("report.begin(\"cw-compose\", protected = true)")
        )
        assertTrue(
            "and it prints the trace's own lines, verbatim",
            diagnostics.contains("CwComposeTrace.lines().forEach { report.appendLine(it) }")
        )
    }

    @Test
    fun `the publish line names its position and its source`() {
        assertTrue(
            "every publish says which leg caused it (F3)",
            viewModel.contains("publish = { items, source ->") &&
                viewModel.contains("publishUpNext(items, passProfileId, source)")
        )
        assertTrue(
            "and where the rail was when it published (F1)",
            viewModel.contains("cwPositionSuffix(cwFacts)")
        )
        assertTrue(
            "the screen supplies those facts",
            home.contains("viewModel.noteCwComposeFacts(cwComposeFacts())") &&
                home.contains("composeFacts = cwComposeFacts")
        )
        assertTrue(
            "the facts are the rail's index, the column's length, the viewport and Home's state",
            home.contains("entry = cwEntryIndex") &&
                home.contains("total = mergedEntries.size") &&
                home.contains("firstVisible = railListState.firstVisibleItemIndex") &&
                home.contains("visible = railListState.layoutInfo.visibleItemsInfo") &&
                home.contains("foreground = homeForeground")
        )
    }

    @Test
    fun `a repeat paint is a repaint, not a second firstPaint`() {
        assertTrue(
            "the first paint is recorded once per process",
            viewModel.contains("cwEverPainted")
        )
        assertTrue(
            "and a later Home entry reports its own label",
            viewModel.contains("home.cwRepaint") &&
                viewModel.contains("event = \"repaint\"")
        )
        assertTrue(
            "the first paint line carries both spans",
            viewModel.contains("publishToComposeMs =") && viewModel.contains("composeToPaintMs =")
        )
    }

    @Test
    fun `the filter decision is remembered per card`() {
        assertTrue(
            "HomeScreen goes through the memo",
            home.contains("cwFilterMemo.pass(")
        )
        assertTrue(
            "with a version of its three inputs, so a change clears the cache",
            home.contains("val cwFilterVersion =") && home.contains("hashCode()")
        )
    }

    @Test
    fun `the rails column pre-composes one viewport ahead`() {
        assertTrue(
            "Home's own window, not the per-rail row's one, shrunk so it does not compose a flood of cards",
            idleWindow.contains("object HomeRailsCacheWindow") &&
                idleWindow.contains("calculateAheadWindow(viewport: Int): Int = viewport") &&
                !idleWindow.contains("calculateAheadWindow(viewport: Int): Int = viewport * 2")
        )
        assertTrue(
            "and Home takes its rails column state from it",
            home.contains("val railListState = rememberHomeRailsListState(")
        )
    }

    @Test
    fun `every feed arrival publishes once and names itself`() {
        assertTrue(
            "the window is a counter, and only the newest arrival publishes",
            arrivals.contains("private val arrivalSeq") &&
                arrivals.contains("if (seq != arrivalSeq.get()) return@withLock")
        )
        assertTrue(
            "the line names the feed, both ends and the change",
            arrivals.contains("cwFeedLine(") && arrivals.contains("CwCardFingerprint.change(previous, result)")
        )
        assertTrue(
            "the seed write happens for every answer, even a folded-in one",
            arrivals.contains("saveFeed(feed, slotForSeed)")
        )
        assertTrue(
            "a cold pass seeds each empty feed slot from the last process",
            arrivals.contains("feedSeeds.forEach")
        )
    }

    @Test
    fun `every feed that does not answer says so`() {
        assertTrue(
            "the arrivals class owns the line and keeps the slot",
            arrivals.contains("fun noteNotAnswered(") &&
                arrivals.contains("cwFeedFailedLine(") &&
                // The slot is not cleared: no answer is not an empty answer.
                !arrivals.substringAfter("fun noteNotAnswered(")
                    .substringBefore("private suspend fun snapshot")
                    .contains("feeds[")
        )
        // Whitespace-normalised: the pin is the CALL and its feed, not the
        // indentation a later edit is free to change.
        val flat = viewModel.replace(Regex("\\s+"), " ")
        val legs =
            listOf("SIMKL", "MDBLIST", "TRAKT", "BINGECAT", "ANILIST", "KITSU", "MAL")
        legs.forEach { leg ->
            assertTrue(
                "$leg's failure branch reports itself, or the paste cannot tell " +
                    "a failed leg from one that was still waiting",
                flat.contains("noteNotAnswered( TrackerFeed.$leg,")
            )
        }
    }

    @Test
    fun `the pass reads the tracker seeds and writes them back`() {
        assertTrue(
            "only the slots the rail carries nothing for",
            viewModel.contains("TrackerUpNextSeed.feedsNeedingSeed(seedCards)")
        )
        assertTrue(
            "and every answer is written back for the next launch",
            viewModel.contains("TrackerUpNextSeed.save(")
        )
        assertTrue(
            "profile isolation is the store's own key",
            read(SEED).contains("kindOf(feed: TrackerFeed)") &&
                read(SEED).contains("LocalNextUpSnapshot.load(")
        )
    }

    @Test
    fun `the season net is reported against its budget`() {
        assertTrue(
            "the build's net lookups have their own count",
            localBuild.contains("fun netLookups(): Int")
        )
        assertTrue(
            "a label for the paste's summary",
            viewModel.contains("PerfTrace.recordCount(\"home.cwSeasonNet\"")
        )
        assertTrue(
            "and a verdict line",
            viewModel.contains("cwSeasonLine(")
        )
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/$path")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $path")
    }

    private companion object {
        const val BASE = "com/kennyb1201/kbstream"
        const val VIEW_MODEL = "$BASE/ui/home/HomeViewModel.kt"
        const val HOME_SCREEN = "$BASE/ui/home/HomeScreen.kt"
        const val ARRIVALS = "$BASE/ui/home/ContinueWatchingArrivals.kt"
        const val SEED = "$BASE/ui/home/TrackerUpNextSeed.kt"
        const val CW_LOCAL_BUILD = "$BASE/ui/home/CwLocalBuild.kt"
        const val DIAGNOSTICS = "$BASE/data/reporting/Diagnostics.kt"
        const val IDLE_WINDOW = "$BASE/ui/components/IdleListCacheWindow.kt"
    }
}
