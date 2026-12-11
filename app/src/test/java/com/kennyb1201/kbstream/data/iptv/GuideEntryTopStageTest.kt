package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The closed entry line must NAME its biggest stage (spec 2026-12-09, F1).
 *
 * The 11:34 paste on the 18k-channel lineup read `first-row=10045ms
 * stages[compose=100ms grid=3707ms zap=54ms request=4582ms snapshot=2982ms
 * warm=miss matchCache=7ms resolve=13ms query=2447ms]`. Eleven items, no owner:
 * a reader had to know that `request` is a span from the entry stamp while
 * `snapshot` is the repository's own, and then subtract to find the cost. These
 * pin the `top=` token that does the subtraction, and pin that a stage which
 * doubles becomes the named one - which is the regression this file exists to
 * catch.
 *
 * The line is built from marks only: [GuideEntryTrace] takes every stamp as a
 * parameter or through its `clockMs` seam, so none of this needs a device.
 */
class GuideEntryTopStageTest {

    @After
    fun reset() {
        GuideEntryTrace.clockMs = { android.os.SystemClock.elapsedRealtime() }
        // The trace is one object for the whole JVM: leaving an entry armed makes
        // the next class's "nothing recorded before the guide opens" case fail.
        GuideEntryTrace.markEntry(atMs = 0L)
        GuideTrace.reset()
        PerfTrace.reset()
    }

    /** The 11:34 stage list, in the order that paste recorded it. */
    private fun markEntryWithPasteStages(snapshotMs: Long = 2_982L) {
        GuideTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        // Under both pending budgets while the stages land (8 s stall, and the
        // 2 s interactive alert added 2026-12-10), so this test reads the closed
        // line only - the pended lines have their own class.
        GuideEntryTrace.clockMs = { 2_900L }
        GuideEntryTrace.markStage("compose", 100L)
        GuideEntryTrace.markStage("grid", 3_707L)
        GuideEntryTrace.markStage("zap", 54L)
        GuideEntryTrace.markStage("request", 4_582L)
        GuideEntryTrace.markStage("snapshot", snapshotMs)
        GuideEntryTrace.markFlag("warm=miss(stale)")
        GuideEntryTrace.markStage("matchCache", 7L)
        GuideEntryTrace.markStage("resolve", 13L)
        GuideEntryTrace.markStage("query", 2_447L)
    }

    @Test
    fun `the entry line names the stage that spent the most`() {
        markEntryWithPasteStages()

        GuideEntryTrace.onFirstRows(channels = 24, programs = 300, atMs = 11_045L)

        val line = GuideTrace.lines().single()
        assertTrue(
            "the paste's own biggest span is named, not left to subtraction",
            line.endsWith("top=request=4582ms")
        )
        assertTrue(
            "and the whole split is still there to read",
            line.contains("stages[compose=100ms grid=3707ms zap=54ms request=4582ms")
        )
    }

    @Test
    fun `a stage that doubles becomes the named one`() {
        // The spec's pin: on this lineup the snapshot is the stage most likely to
        // regress (a warm miss, a dropped cache). Doubling it must move `top=`.
        markEntryWithPasteStages(snapshotMs = 2_982L * 2)

        GuideEntryTrace.onFirstRows(channels = 24, programs = 300, atMs = 11_045L)

        val line = GuideTrace.lines().single()
        assertTrue(
            "the snapshot now owns the entry, and the line says so",
            line.endsWith("top=snapshot=5964ms")
        )
    }

    @Test
    fun `a flag never wins, and a new entry starts from its own spans`() {
        markEntryWithPasteStages()
        GuideEntryTrace.onFirstRows(channels = 24, programs = 300, atMs = 11_045L)

        // Second open: only flags recorded (the snapshot was a hit and no stage
        // finished before the row landed).
        GuideEntryTrace.markEntry(atMs = 20_000L)
        GuideEntryTrace.clockMs = { 20_400L }
        GuideEntryTrace.markFlag("warm=hit")
        GuideEntryTrace.onFirstRows(channels = 24, programs = 300, atMs = 20_400L)

        val line = GuideTrace.lines().last()
        assertEquals("one line per entry", 2, GuideTrace.lines().size)
        assertFalse(
            "the previous entry's 4.5 s request is not this entry's top cost",
            line.contains("top=")
        )
        assertTrue("and this entry is a fast one", line.contains("first-row=400ms"))
    }
}
