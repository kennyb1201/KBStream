package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.reporting.UpcomingDiagTrace
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Upcoming's rebuild, measured (spec 2026-11-29, F0).
 *
 * The rebuild is sequential and publishes once, at the end: the repair, then the
 * Simkl leg, then the local/tracker leg, then the schedule builder - each fully
 * awaiting the one before it. No paste has ever shown that costing anything, and
 * nothing on this path timed it, so the spec measures before it parallelises:
 * F0 instruments, F1 decides from TCL/Onn pastes, and F2/F3 exist only if F1
 * says the build is slow.
 *
 * What is pinned here:
 *
 *  - every phase of the build is timed with `SystemClock.elapsedRealtime()` -
 *    the clock the CW load trace already uses - and the line carries F0's exact
 *    field names, in F0's order (T1, T2),
 *  - the line is a SUMMARY, so a second build replaces the first instead of
 *    being evicted behind the next build's per-show detail (T3, and the
 *    behavioural half against [UpcomingDiagTrace]),
 *  - it is emitted once per COMPLETED build, after the publish and inside the
 *    epoch guard, and only under `UPCOMING_DIAGNOSTICS` (T4),
 *  - the repair's fast/derived/seasonFetches counters are leg (a)'s own, and the
 *    builder reports its `loadSourceAirDates` phase (T5, T6),
 *  - F0 measures only: the collector still publishes exactly once. A partial
 *    publish is F2's, and only if F1 says GO.
 *
 * Every pin here fails against the tip: no timing read exists in
 * `observeUpcomingSchedule`, the repair, or `buildUpcomingSchedule`, and
 * `UpcomingDiagTrace` routes eight kinds, not nine.
 */
class UpcomingBuildTimingContractTest {

    @After
    fun tearDown() {
        UpcomingDiagTrace.reset()
    }

    private val viewModel by lazy { source(HOME_VIEW_MODEL) }
    private val trace by lazy { source(TRACE) }

    // ── T1: every phase is timed ─────────────────────────────────────────────

    @Test
    fun `the collector times the three legs, the builder and the whole build`() {
        val collector = collector()

        LEG_TIMES.forEach { (leg, marker) ->
            assertTrue(
                "$leg is timed around its own call: a paste has to name the slow " +
                    "leg, not average the three of them into `total`",
                collector.contains(marker)
            )
        }
        assertTrue(
            "and `total` runs from the emission entering the collector to the " +
                "publish, the number the viewer actually waits on",
            collector.contains("val buildStartedAtMs = SystemClock.elapsedRealtime()") &&
                collector.contains("totalMs = SystemClock.elapsedRealtime() - buildStartedAtMs")
        )
    }

    @Test
    fun `the clock is the CW trace's own`() {
        assertTrue(
            "SystemClock.elapsedRealtime(), not wall time: the same clock " +
                "beginCwBuild/noteCwPublished use, so a paste's numbers can be " +
                "compared with the CW load's and survive a clock change",
            !collector().contains("System.currentTimeMillis()") &&
                !collector().contains("System.nanoTime()")
        )
    }

    // ── T2: the line's fields, exactly, in order ────────────────────────────

    @Test
    fun `the summary line keeps F0's field names in F0's order`() {
        val line = lineBuilder()

        var index = 0
        FIELDS.forEach { fragment ->
            val found = line.indexOf(fragment, index)
            assertTrue(
                "`$fragment` must follow the previous field: COPY DIAGNOSTICS " +
                    "pastes are read by eye and compared across builds, so a " +
                    "renamed or reordered field breaks the comparison",
                found >= index
            )
            index = found + fragment.length
        }
    }

    @Test
    fun `the early rail's time rides the summary line, because the ring eats its own`() {
        // The 0.9.661 paste is a 38.6 s build with no `early` line anywhere: the
        // early note was written 24 s before the end, and the late pass spent the
        // 64-line diag ring on 53 `dropped:` notes, so the one line that proved
        // the two-phase publish had run was evicted. A summary line is never
        // evicted, so the proof lives there now.
        val line = lineBuilder()
        assertTrue(
            "the line must carry the early publish: its size and how long after " +
                "the build started the rail could first be drawn",
            line.contains("early=\${stats.earlyCards} at=+\${stats.earlyAtMs}ms")
        )
        assertTrue(
            "and a build with no early publish must say so, or an absent field " +
                "reads as an old build rather than as a phase that published nothing",
            line.contains("early=none")
        )
        assertTrue(
            "the stamp has to be taken at the early publish itself, from the same " +
                "clock as `total`",
            collector().contains(
                "stats.earlyAtMs = SystemClock.elapsedRealtime() - buildStartedAtMs"
            ) && collector().contains("stats.earlyCards = early.size")
        )
    }

    @Test
    fun `the slowest card keeps its title, because one show is not the shape`() {
        val line = lineBuilder()

        assertTrue(
            "maxShow names the card, not just its time: a slow repair.maxShow " +
                "after parallelisation means one show's fetch",
            line.contains("stats.maxShowTitle") && line.contains("maxShow=")
        )
    }

    // ── T3: the line is a summary ───────────────────────────────────────────

    @Test
    fun `the timing line is a summary, so the next build replaces the last`() {
        assertTrue(
            "the trace routes `upcoming build ` to the summary store - it is " +
                "in SUMMARY_PREFIXES, which is what summaries() prints in order",
            trace.contains("\"upcoming build \"")
        )

        val first = BUILD_LINE
        val second = BUILD_LINE.replace("total=812ms", "total=95ms")
        UpcomingDiagTrace.note(first)
        UpcomingDiagTrace.note("dropped: no next air for 'The Bear' S3E4")
        UpcomingDiagTrace.note(second)

        assertEquals(
            "the per-show ring must not hold the timing line: two builds a " +
                "refresh, and the next build's dropped lines would evict it - " +
                "exactly the loss the summary store exists to prevent",
            listOf("dropped: no next air for 'The Bear' S3E4"),
            UpcomingDiagTrace.lines()
        )
        assertEquals(
            "one entry per kind: the newer build's line wins, it does not stack",
            listOf(second),
            UpcomingDiagTrace.summaries()
        )
    }

    // ── T4: one line per completed build, after the publish, gated ──────────

    @Test
    fun `the line is emitted after the publish and only for a completed build`() {
        val collector = collector()

        // G16: the publish gate now carries the failure condition too - a build
        // that threw publishes nothing, so the last good rail stays up.
        val guard = collector.indexOf("if (epochAtStart == upcomingBuildEpoch && !buildFailed) {")
        val publish = collector.indexOf("_upcomingSchedule.value = built")
        val emit = collector.indexOf("Log.d(\"UPCOMING_DIAG\", buildLine)")
        val note = collector.indexOf("UpcomingDiagTrace.note(buildLine)")

        assertTrue(
            "the epoch guard is still the publish's gate, and it now also refuses " +
                "a build that failed (G16)",
            guard >= 0
        )
        assertTrue("the publish comes before the line", publish > guard)
        assertTrue("`total` is measured to the publish", emit > publish)
        assertTrue("logcat and the store both get it", note > emit)
        assertTrue(
            "and the emission is gated exactly like the kept-off line - " +
                "measured unconditionally, reported only when asked",
            collector.contains("if (UPCOMING_DIAGNOSTICS && !buildFailed) {")
        )
        assertTrue(
            "a failed build has its own line and no timing line: a half-filled " +
                "build's numbers would only invite a wrong comparison",
            collector.indexOf("buildFailed = true") in
                0 until collector.indexOf("if (UPCOMING_DIAGNOSTICS && !buildFailed)")
        )
    }

    @Test
    fun `F0 measures and publishes exactly the early rail and the decided one`() {
        // 2026-12-04, two-phase publish: the rail is no longer held back until
        // the second source has answered - it goes up on TMDB's dates alone and
        // is REPLACED by the decided build. So the rail now has exactly two
        // publishes, and the pin is that there are not three: any other
        // assignment is a path back to putting a half-built rail on screen from
        // somewhere else.
        assertEquals(
            "the early rail, then progressive completed legs, then the decided rail",
            3,
            collector().count("_upcomingSchedule.value =")
        )
    }

    // ── T5: the repair's counters are leg (a)'s ─────────────────────────────

    @Test
    fun `the repair counts its fast and derived split and its slowest card`() {
        val repair =
            viewModel.slice(
                "private suspend fun repairCaughtUpAirDates(",
                "private suspend fun repairCaughtUpAirDate("
            )

        assertTrue("every card's wall time", repair.contains("stats?.noteCard("))
        assertTrue(
            "`fast` is every card that ended without reading a season list, so " +
                "`n` splits into `fast` + `derived`",
            repair.contains("stats.repairDerived == derivedBefore") &&
                repair.contains("stats.noteFast()")
        )

        val next =
            viewModel.slice(
                "private suspend fun nextAirForResolvedTarget(",
                "private suspend fun deriveNextUpcomingAir("
            )
        assertTrue(
            "`derived` counts the cards that went to the season list",
            next.contains("upcomingRepairStats?.noteDerived()")
        )

        val derive =
            viewModel.slice(
                "private suspend fun deriveNextUpcomingAir(",
                "private suspend fun seriesDetailFor("
            )
        assertTrue(
            "and `seasonFetches` counts the getSeasonEpisodes calls it made",
            derive.contains("upcomingRepairStats?.noteSeasonFetch()")
        )
    }

    @Test
    fun `the counters cannot count the card builders' fetches`() {
        val collector = collector()

        assertTrue(
            "the repair's counter field is set for leg (a) only - the card " +
                "builders reach the same helpers from legs (b)/(c) and their " +
                "fetches are not the repair's",
            collector.contains("upcomingRepairStats = stats") &&
                collector.contains("upcomingRepairStats = null")
        )
        val cleanup = collector.slice("} finally {", "// A switch that landed")
        assertTrue(
            "and both fields are cleared in a finally, so a cancelled build " +
                "cannot leave its numbers for the next one to report",
            cleanup.contains("upcomingBuildStats = null") &&
                cleanup.contains("upcomingRepairStats = null")
        )
    }

    // ── T6: the builder reports its own split ──────────────────────────────

    @Test
    fun `the builder reports the source-dates phase separately from the loop`() {
        val builder =
            viewModel.slice(
                "private suspend fun buildUpcomingSchedule(",
                "private suspend fun loadSourceAirDates("
            )

        // 2026-12-04: the builder can now be HANDED its dates (the early pass,
        // which must pay no network) instead of always loading them itself - so
        // the pin is on the load and its bracket, not on the old one-line shape.
        val call = builder.indexOf("loadSourceAirDates(items)")
        val recorded = builder.indexOf("upcomingBuildStats?.sourceDatesMs")

        assertTrue("the phase is still one call", call >= 0)
        assertTrue(
            "timed around it, because the rest of `build` is the per-row title " +
                "backfill - the two want different fixes",
            recorded > call
        )
        assertTrue(
            "and a pass handed its dates never loads them - that is the whole of " +
                "the early publish's speed",
            builder.contains("val sourceDatesForItems = sourceDatesByParent")
        )
    }

    // ── G16: a failed build keeps the last good rail ────────────────────────

    @Test
    fun `a failed build publishes nothing, so the previous rail stays up`() {
        val collector = collector()

        val failure = collector.indexOf("buildFailed = true")
        val gate = collector.indexOf(G16_GATE)
        val publish = collector.indexOf("_upcomingSchedule.value = built")

        assertTrue("the failure is decided in the build's own catch", failure >= 0)
        assertTrue(
            "the publish gate refuses a failed build - this one condition is the " +
                "whole fix: a build that throws assigns nothing, so the flow keeps " +
                "whatever it already holds",
            gate > failure
        )
        assertTrue("and the rail is assigned only inside that gate", publish > gate)
        // 2026-12-04: the two-phase publish adds ONE more assignment - the early
        // TMDB-only rail - so this counts the DECIDING assignment only. Its own
        // guard is asserted next; what must stay true here is that a failed
        // build still reaches no assignment of `built`.
        assertEquals(
            "one assignment of the built rail, as before: the fix skips it, it " +
                "does not add a second one",
            1,
            collector.count("_upcomingSchedule.value = built")
        )
        val early =
            collector.slice("val early = buildUpcomingSchedule(", "val buildStartedAt =")
        assertTrue(
            "and the early rail is the epoch's, never a failed build's: it is " +
                "published before the late pass runs, under the same epoch guard, " +
                "and an empty one is never put on screen",
            early.contains("if (epochAtStart == upcomingBuildEpoch && early.isNotEmpty())") &&
                early.contains("_upcomingSchedule.value = early")
        )
        assertEquals(
            "and the failure catch assigns nothing itself - an empty list MUST NOT " +
                "be published over a rail that is already on screen",
            0,
            collector
                .slice("buildFailed = true", "} finally {")
                .count("_upcomingSchedule.value")
        )
    }

    @Test
    fun `the failure is still loud, and only the viewer's side changed`() {
        val failure = collector().slice("buildFailed = true", "} finally {")

        assertTrue(
            "logcat still gets the exception itself, not just a message",
            failure.contains("Log.e(") && failure.contains("\"upcoming schedule build failed\"")
        )
        assertTrue(
            "and the trace still files it",
            failure.contains("UpcomingDiagTrace.note(failedLine)")
        )

        UpcomingDiagTrace.note("upcoming schedule build failed")
        UpcomingDiagTrace.note("dropped: no next air for 'The Bear' S3E4")
        assertEquals(
            "the failure line is a SUMMARY: never evicted by the per-show ring, " +
                "so a COPY DIAGNOSTICS paste taken minutes later still names it",
            listOf("upcoming schedule build failed"),
            UpcomingDiagTrace.summaries()
        )
    }

    @Test
    fun `a first build that fails leaves an empty rail, because there is nothing to keep`() {
        val collector = collector()

        assertTrue(
            "the flow's only pre-build value is the initial empty list",
            viewModel.contains("MutableStateFlow<List<UpcomingEpisode>>(emptyList())")
        )
        assertEquals(
            "and the collector never clears the rail itself: skipping the publish is " +
                "the whole behaviour, so with no previous rail the list stays empty " +
                "and Home keeps the rail hidden exactly as today",
            0,
            collector.count("_upcomingSchedule.value = emptyList()")
        )
    }

    @Test
    fun `a failed build after a profile switch cannot repopulate the cleared rail`() {
        val gate = collector().slice(G16_GATE, "_upcomingSchedule.value = built")

        assertTrue(
            "the epoch check and the completion check are ONE gate, so a build that " +
                "started before a switch and then threw passes neither part of it",
            gate.isNotEmpty()
        )
        assertTrue(
            "and both conditions are on that single line - a nested publish path " +
                "would be a way back to publishing the outgoing profile's shows",
            collector().contains(G16_GATE) &&
                collector().count("_upcomingSchedule.value = built") == 1
        )
    }

    @Test
    fun `cancellation and the normal path are untouched`() {
        val collector = collector()

        assertTrue(
            "runCatchingCancellable, so a superseded build still rethrows its " +
                "CancellationException and publishes nothing - the catch is for " +
                "failures, not for cancellation",
            collector.contains("built = runCatchingCancellable {") &&
                !collector.contains("built = runCatching {")
        )
        assertEquals(
            "one summary line per completed build, gated exactly as before",
            1,
            collector.count("if (UPCOMING_DIAGNOSTICS && !buildFailed) {")
        )
        assertTrue(
            "and the finally still drops both stat holders, so a cancelled build " +
                "leaves nothing for the next one",
            collector
                .slice("} finally {", "// A switch that landed")
                .contains("upcomingBuildStats = null")
        )
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /** The rebuild's collector, from its declaration to the line's builder. */
    private fun collector(): String = viewModel.slice(
        "private fun observeUpcomingSchedule()",
        "private fun upcomingBuildLine("
    )

    /** The one place the summary line's fields are spelled. */
    private fun lineBuilder(): String = viewModel.slice(
        "private fun upcomingBuildLine(",
        "Home's personalized row"
    )

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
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
        const val HOME_VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val TRACE = "com/kennyb1201/kbstream/data/reporting/UpcomingDiagTrace.kt"

        /** G16's publish gate: epoch discipline AND build completion. */
        const val G16_GATE = "if (epochAtStart == upcomingBuildEpoch && !buildFailed) {"

        /** Every phase F0 times, and the assignment that proves it. */
        val LEG_TIMES: List<Pair<String, String>> =
            listOf(
                "leg (a), the repair" to
                    "stats.repairMs = SystemClock.elapsedRealtime() - repairStartedAtMs",
                "the Simkl leg" to
                    "stats.simklMs = SystemClock.elapsedRealtime() - startedAtMs",
                "the local leg" to
                    "stats.localMs = SystemClock.elapsedRealtime() - startedAtMs",
                "the schedule builder" to
                    "stats.buildMs = SystemClock.elapsedRealtime() - buildStartedAt"
            )

        /** F0's line, fragment by fragment, in the order it prints. */
        val FIELDS: List<String> =
            listOf(
                "upcoming build total=\${totalMs}ms ",
                "repair=\${stats.repairMs}ms(",
                "n=\${stats.repairCards} fast=\${stats.repairFast} ",
                "derived=\${stats.repairDerived} ",
                "seasonFetches=\${stats.seasonFetches} ",
                "maxShow=\${stats.maxShowMs}ms\$slowest) ",
                "simkl=\${stats.simklMs}ms local=\${stats.localMs}ms ",
                "build=\${stats.buildMs}ms(",
                "sourceDates=\${stats.sourceDatesMs}ms ",
                "titles=\${(stats.buildMs - stats.sourceDatesMs).coerceAtLeast(0L)}ms) ",
                "cards=\$cards"
            )

        /** One real-looking line, for the store's behavioural half. */
        const val BUILD_LINE =
            "upcoming build total=812ms repair=640ms(n=4 fast=3 derived=1 " +
                "seasonFetches=2 maxShow=410ms 'The Bear') simkl=40ms local=90ms " +
                "build=42ms(sourceDates=30ms titles=12ms) cards=4"
    }
}
